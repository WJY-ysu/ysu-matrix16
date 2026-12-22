package cn.ysu.matrix;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class MainActivity extends Activity implements BtLink.Listener {
    static final int INK=0xff18312e, MUTED=0xff526964, GREEN=0xff00695d, SOFT=0xffe4f2ed,
        PAPER=0xfff3f5f2, WHITE=0xffffffff, DARK=0xff142724, LIGHT=0xffb2cbc3, ERROR=0xffaf3621;
    static final int MATCH=-1,WRAP=-2;
    final Handler ui=new Handler(Looper.getMainLooper());
    final BtLink bt=new BtLink(this);
    BleLink ble;
    AlertDialog channels;
    Protocol proto;
    SharedPreferences pref;
    DeviceChoice<BluetoothDevice> selected;
    String cacheKey;
    LinearLayout page;
    TextView connect,state,sync,position,previewLabel,info,send,reading;
    TextView[] presets=new TextView[3];
    Switch[] toggles=new Switch[3];
    EditText input;
    LedView led;
    int breath,scroll,mask,at;
    boolean updating,busy,waiting;
    long ignoreUntil;
    final Runnable missing=()->{
        waiting=false;
        sync.setText("未收到回读 · 当前显示手机记录");
    };
    final Runnable query=()->{
        if(!isReady())return;
        waiting=true;
        sync.setText("正在读取设备设置…");
        write(Protocol.line("#Q"),null);
        ui.removeCallbacks(missing);ui.postDelayed(missing,1800);
    };

    @Override protected void onCreate(Bundle bundle){
        super.onCreate(bundle);
        try{proto=new Protocol(getAssets().open("led.bin"));}
        catch(IOException e){toast("无法读取字库");finish();return;}
        pref=getSharedPreferences("local",MODE_PRIVATE);
        loadSettings(pref.getString("last",""));
        ScrollView scroller=new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setClipToPadding(false);
        scroller.setBackgroundColor(PAPER);
        if(Build.VERSION.SDK_INT>=35){
            scroller.setOnApplyWindowInsetsListener((v,ins)->{
                android.graphics.Insets pad=ins.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(pad.left,pad.top,pad.right,pad.bottom);return ins;
            });
        }
        page=column();page.setPadding(dp(17),dp(18),dp(17),dp(28));
        scroller.addView(page,new ScrollView.LayoutParams(MATCH,WRAP));
        setContentView(scroller);
        LinearLayout header=row();
        LinearLayout brand=column();
        add(brand,label("燕山点阵",25,INK,true),MATCH,WRAP,0);
        state=label("请选择已配对的蓝牙设备",12,MUTED,false);
        state.setMaxLines(3);state.setEllipsize(TextUtils.TruncateAt.END);
        add(brand,state,MATCH,WRAP,3);
        flex(header,brand,0);
        connect=button("选择蓝牙",GREEN,WHITE,v->connectTap());
        add(header,connect,dp(104),dp(46),0);
        add(page,header,MATCH,WRAP,0);

        LinearLayout hero=row();
        hero.setBackground(bg(DARK,22));pad(hero,16,14);
        int size=Math.max(108,Math.min(152,(int)(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density*.37f)));
        led=new LedView(this);
        add(hero,led,dp(size),dp(size),0);
        LinearLayout meta=column();meta.setGravity(Gravity.CENTER);
        previewLabel=label("校训预览",16,WHITE,true);
        position=label("",13,LIGHT,false);
        add(meta,previewLabel,WRAP,WRAP,0);
        add(meta,position,WRAP,WRAP,6);
        LinearLayout nav=row();
        TextView back=button("←",0xff2a4440,WHITE,v->move(-1));
        TextView next=button("→",0xff2a4440,WHITE,v->move(1));
        back.setTextSize(20);next.setTextSize(20);
        back.setContentDescription("上一字");next.setContentDescription("下一字");
        add(nav,back,dp(45),dp(44),0);gap(nav,8);add(nav,next,dp(45),dp(44),0);
        add(meta,nav,WRAP,WRAP,12);
        flex(hero,meta,6);
        add(page,hero,MATCH,WRAP,18);

        LinearLayout message=card();
        LinearLayout title=row();
        flex(title,label("发送文字",17,INK,true),0);
        add(title,label("GBK  ·  16 × 16",12,MUTED,false),WRAP,WRAP,0);
        add(message,title,MATCH,WRAP,0);
        input=new EditText(this);
        input.setHint("输入中文、英文或数字");
        input.setHintTextColor(0xff71847f);
        input.setTextColor(INK);input.setTextSize(16);
        input.setBackground(bg(PAPER,12));pad(input,13,12);
        input.setSingleLine(true);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        add(message,input,MATCH,dp(54),12);
        LinearLayout lower=row();
        info=label("",12,MUTED,false);
        flex(lower,info,0);
        send=button("发送到点阵",GREEN,WHITE,v->sendText());
        gap(lower,8);add(lower,send,dp(112),dp(46),0);
        add(message,lower,MATCH,WRAP,10);
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence c,int s,int r,int n){}
            public void onTextChanged(CharSequence c,int s,int r,int n){at=0;preview();}
            public void afterTextChanged(Editable e){}
        });

        LinearLayout controls=card();
        LinearLayout controlHead=row();
        flex(controlHead,label("显示方式",17,INK,true),0);
        add(controlHead,button("读取设置",SOFT,GREEN,v->{if(connected()) requestStatus(0);}),dp(92),dp(41),0);
        add(controls,controlHead,MATCH,WRAP,0);
        sync=label("连接后读取设备设置",12,MUTED,false);
        add(controls,sync,MATCH,WRAP,3);
        String[] names={"逐字呼吸","向左滚动","向下滚动"};
        String[] icons={"◉","←","↓"};
        for(int i=0;i<3;i++){
            final int bit=1<<i;
            LinearLayout r=row();
            TextView arrow=label(icons[i],19,GREEN,true);
            arrow.setGravity(Gravity.CENTER);arrow.setBackground(bg(SOFT,10));
            add(r,arrow,dp(33),dp(33),0);
            flex(r,label(names[i],15,INK,false),12);
            Switch sw=new Switch(this);
            sw.setContentDescription(names[i]);
            sw.setOnCheckedChangeListener((view,on)->{
                if(updating)return;
                if(!connected()){render();return;}
                mask=on?mask|bit:mask&~bit;
                apply(Protocol.modes(mask));
                if(mask==0)toast("已发送熄屏指令，打开任一模式可恢复");
            });
            toggles[i]=sw;
            add(r,sw,WRAP,dp(50),0);
            r.setOnClickListener(v->sw.toggle());
            add(controls,r,MATCH,WRAP,i==0?5:0);
        }
        LinearLayout timing=card();
        LinearLayout speedHead=row();
        flex(speedHead,label("播放速度",17,INK,true),0);
        add(speedHead,button("自定义",SOFT,GREEN,v->custom()),dp(82),dp(41),0);
        add(timing,speedHead,MATCH,WRAP,0);
        reading=label("",13,MUTED,false);add(timing,reading,MATCH,WRAP,8);
        LinearLayout options=row();
        for(int i=0;i<3;i++){
            final int ix=i;
            int[] pair=Protocol.PRESETS[i];
            TextView p=button(new String[]{"舒缓","标准","快速"}[i],SOFT,GREEN,
                v->{if(connected()) setSpeed(Protocol.PRESETS[ix][0],Protocol.PRESETS[ix][1]);});
            p.setContentDescription(p.getText()+"，呼吸"+pair[0]+"毫秒，滚动"+pair[1]+"毫秒");
            presets[i]=p;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);
            if(i>0)lp.leftMargin=dp(8);
            options.addView(p,lp);
        }
        add(timing,options,MATCH,WRAP,14);
        TextView foot=label("设备自动保存速度和模式，操作后请等待 1 秒再断电。",12,MUTED,false);
        add(page,foot,MATCH,WRAP,16);
        add(page,button("蓝牙配对与使用说明",0x00000000,GREEN,v->help()),MATCH,dp(46),3);
        page.setFocusableInTouchMode(true);page.requestFocus();
        render();preview();
    }

    void preview(){
        String t=input.getText().toString();
        boolean idle=t.isEmpty();
        if(idle)t=Protocol.MOTTO;
        int len=t.codePointCount(0,t.length());
        at=(at+len)%len;
        int cp=t.codePointAt(t.offsetByCodePoints(0,at));
        short[] data=idle?proto.motto[at]:(cp>65535?null:proto.pixels.get((char)cp));
        led.show(data);
        led.setContentDescription("第 "+(at+1)+" 个字 "+new String(Character.toChars(cp)));
        position.setText((at+1)+"  /  "+len);
        previewLabel.setText(idle?"校训预览":data==null?"缺少字形":"文字预览");
        String bad=idle?null:proto.error(t);
        info.setTextColor(bad==null?MUTED:ERROR);
        info.setText(bad==null?(idle?0:len)+" / 64 字":bad);
        send.setAlpha(idle||bad!=null?.48f:1f);
        send.setEnabled(!idle && bad==null);
    }
    void move(int by){at+=by;preview();}
    void sendText(){
        if(!connected())return;
        if(mask==0){toast("请先打开一种显示方式");return;}
        String text=input.getText().toString();
        String error=proto.error(text);
        if(error!=null){toast(error);return;}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);
        write(proto.message(text),()->toast("已发往蓝牙 · "+text.length()+" 字"));
    }
    void render(){
        updating=true;
        for(int i=0;i<3;i++){
            toggles[i].setChecked((mask&(1<<i))!=0);
            int[] pair=Protocol.PRESETS[i];
            boolean chosen=pair[0]==breath && pair[1]==scroll;
            skin(presets[i],chosen?GREEN:SOFT,chosen?WHITE:GREEN);
        }
        reading.setText("呼吸 "+breath+" ms / 字    ·    滚动 "+scroll+" ms / 像素");
        updating=false;
    }
    void setSpeed(int b,int s){
        breath=b;scroll=s;
        apply(Protocol.speed(b,s));
    }
    void loadSettings(String address){
        cacheKey=address.isEmpty()?"":address+"/";
        breath=pref.getInt(cacheKey+"b",1000);
        scroll=pref.getInt(cacheKey+"s",60);
        mask=pref.getInt(cacheKey+"m",7);
    }
    void remember(){
        pref.edit().putInt(cacheKey+"b",breath).putInt(cacheKey+"s",scroll).putInt(cacheKey+"m",mask).apply();
    }
    void apply(byte[] command){
        render();
        sync.setText("正在发送设置…");
        waiting=false;
        ui.removeCallbacks(query);ui.removeCallbacks(missing);
        ignoreUntil=SystemClock.elapsedRealtime()+160;
        write(command,()->{
            remember();
            sync.setText("已发往蓝牙 · 等待回读");
            requestStatus(200);
        });
    }
    void requestStatus(int ms){
        ui.removeCallbacks(query);ui.removeCallbacks(missing);
        ui.postDelayed(query,ms);
    }
    @Override public void onStatus(int[] values){
        if(!waiting || SystemClock.elapsedRealtime()<ignoreUntil)return;
        waiting=false;
        ui.removeCallbacks(missing);
        breath=values[0];scroll=values[1];mask=values[2];
        remember();render();
        sync.setText(mask==0?"设备已熄屏 · 开启任一模式恢复":"设置已与设备同步");
    }
    void custom(){
        LinearLayout box=column();pad(box,22,10);
        EditText b=number(box,"呼吸周期  ·  100–10000 ms",breath);
        EditText s=number(box,"滚动间隔  ·  10–1000 ms",scroll);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("自定义速度").setView(box)
            .setNegativeButton("取消",null).setPositiveButton("发送设置",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            int bv=numberValue(b),sv=numberValue(s);
            if(!Protocol.valid(bv,sv)){
                if(bv<100||bv>10000)b.setError("请输入 100 至 10000");
                if(sv<10||sv>1000)s.setError("请输入 10 至 1000");
                return;
            }
            if(connected()){setSpeed(bv,sv);dialog.dismiss();}
        });
    }
    EditText number(LinearLayout box,String title,int value){
        add(box,label(title,14,MUTED,false),MATCH,WRAP,12);
        EditText field=new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(""+value);
        field.setSelectAllOnFocus(true);add(box,field,MATCH,WRAP,3);
        return field;
    }
    int numberValue(EditText v){
        try{return Integer.parseInt(v.getText().toString());}
        catch(NumberFormatException e){return -1;}
    }

    boolean isReady(){return ble!=null?ble.ready():bt.ready();}
    void write(byte[] data,Runnable sent){
        if(ble!=null)ble.write(data,sent);
        else bt.write(data,sent);
    }
    void stopLink(){
        if(ble!=null){ble.stop();ble=null;}
        bt.stop();
        if(channels!=null){channels.dismiss();channels=null;}
    }
    boolean connected(){
        if(isReady())return true;
        toast("请先选择并连接点阵蓝牙模块");return false;
    }
    void connectTap(){
        if(isReady()||busy){stopLink();onConnection(false,"未连接");return;}
        if(Build.VERSION.SDK_INT>=31 && (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED)){
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN},31);return;
        }
        findDevice();
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results){
        super.onRequestPermissionsResult(request,names,results);
        if(request!=31)return;
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED)findDevice();
        else new AlertDialog.Builder(this).setTitle("需要附近设备权限")
            .setMessage("请在应用权限中允许访问附近设备，才能连接已配对的蓝牙模块。")
            .setNegativeButton("取消",null).setPositiveButton("应用设置",(d,i)->startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())))).show();
    }
    void findDevice(){
        try {
            BluetoothManager manager=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
            BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            if(adapter==null){toast("此设备没有可用的蓝牙适配器");return;}
            if(!adapter.isEnabled()){pairingHint("蓝牙尚未开启");return;}
            String last=pref.getString("last","");
            List<DeviceChoice<BluetoothDevice>> devices=new ArrayList<>();
            for(BluetoothDevice device:adapter.getBondedDevices()){
                String alias=Build.VERSION.SDK_INT>=30?device.getAlias():null;
                devices.add(new DeviceChoice<>(device,device.getName(),alias,device.getAddress(),
                    device.getType()==BluetoothDevice.DEVICE_TYPE_LE,last));
            }
            if(devices.isEmpty()){pairingHint("没有已配对的设备");return;}
            Collections.sort(devices);
            ArrayAdapter<DeviceChoice<BluetoothDevice>> rows=new ArrayAdapter<DeviceChoice<BluetoothDevice>>(
                this,android.R.layout.simple_list_item_2,android.R.id.text1,devices){
                @Override public View getView(int i,View recycled,ViewGroup parent){
                    View row=super.getView(i,recycled,parent);
                    DeviceChoice<BluetoothDevice> item=getItem(i);
                    TextView name=row.findViewById(android.R.id.text1);
                    TextView address=row.findViewById(android.R.id.text2);
                    name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
                    name.setText(item.name);name.setTextColor(item.previous?GREEN:INK);
                    address.setText(item.subtitle());address.setTextColor(MUTED);
                    return row;
                }
            };
            new AlertDialog.Builder(this).setTitle("选择已配对的蓝牙设备")
                .setAdapter(rows,(d,i)->begin(adapter,devices.get(i)))
                .setNeutralButton("蓝牙设置",(d,i)->bluetoothSettings())
                .setNegativeButton("取消",null).show();
        } catch(SecurityException ex){toast("请允许附近设备权限");}
    }
    void bluetoothSettings(){
        try{startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));}
        catch(ActivityNotFoundException e){toast("请从系统设置打开蓝牙");}
    }
    void pairingHint(String title){
        new AlertDialog.Builder(this).setTitle(title)
            .setMessage("请先在系统蓝牙设置中开启蓝牙并配对 HC-05（通常名为 SMART_LOCK）。返回后再点“选择蓝牙”刷新列表。")
            .setNegativeButton("取消",null).setPositiveButton("蓝牙设置",(d,i)->bluetoothSettings()).show();
    }
    void begin(BluetoothAdapter adapter,DeviceChoice<BluetoothDevice> device){
        selected=device;
        busy=true;connect.setText("取消连接");
        state.setText("连接中 · "+selected.name);
        if(device.bleOnly){
            ble=new BleLink(this,this::chooseChannels);
            ble.connect(getApplicationContext(),adapter,device.target);
        }else bt.connect(adapter,device.target);
    }
    void chooseChannels(String[] labels){
        channels=new AlertDialog.Builder(this).setTitle("选择 BLE 透传通道")
            .setItems(labels,(d,i)->{if(ble!=null)ble.select(i);})
            .setNegativeButton("取消",(d,i)->connectTap())
            .setOnCancelListener(d->connectTap()).show();
    }
    @Override public void onConnection(boolean ok,String detail){
        busy=false;
        boolean failed=!ok && !detail.equals("未连接");
        if(!ok)stopLink();
        state.setText((ok?detail:"未连接")+" · "+selected.name);
        state.setTextColor(ok?GREEN:MUTED);
        connect.setText(ok?"断开连接":"选择蓝牙");
        skin(connect,ok?SOFT:GREEN,ok?GREEN:WHITE);
        waiting=false;
        ui.removeCallbacks(query);ui.removeCallbacks(missing);
        if(ok){
            pref.edit().putString("last",selected.address).apply();
            loadSettings(selected.address);render();
            ignoreUntil=0;requestStatus(120);
        }
        else{
            sync.setText("未连接 · 显示手机记录");
            if(failed && !isFinishing() && !isDestroyed()){
                new AlertDialog.Builder(this).setTitle("蓝牙未连接")
                    .setMessage(selected.name+"\n"+selected.address+"\n\n"+detail)
                    .setNeutralButton("蓝牙设置",(d,i)->bluetoothSettings())
                    .setNegativeButton("关闭",null).setPositiveButton("重新选择",(d,i)->connectTap()).show();
            }
        }
    }
    void help(){
        new AlertDialog.Builder(this).setTitle("连接燕山点阵")
            .setMessage("1. 在系统蓝牙设置中配对点阵模块，断开其他调试软件的连接。\n\n2. 点击“选择蓝牙”，选择 SMART_LOCK。标记 BLE 的设备使用低功耗蓝牙，其余使用经典串口 SPP。若弹出通道列表，请对照蓝牙调试器的服务、写入和通知 UUID 选择。\n\n3. 输入文字后可用箭头逐字预览。设备使用 GBK，每条最多 64 字。\n\n4. 三种模式都关闭时熄屏。无法回读时，开关以本机记录为准。速度和模式由点阵板保存。")
            .setNegativeButton("关闭",null).setPositiveButton("蓝牙设置",(d,i)->bluetoothSettings()).show();
    }
    @Override protected void onDestroy(){
        ui.removeCallbacksAndMessages(null);stopLink();bt.release();super.onDestroy();
    }
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    GradientDrawable bg(int color,int round){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(round));return g;
    }
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    LinearLayout card(){
        LinearLayout c=column();c.setBackground(bg(WHITE,19));pad(c,16,15);add(page,c,MATCH,WRAP,13);return c;
    }
    TextView label(String text,float size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        v.setIncludeFontPadding(false);return v;
    }
    TextView button(String text,int color,int ink,View.OnClickListener click){
        Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setTextSize(14);
        b.setStateListAnimator(null);b.setElevation(0);b.setMinHeight(0);b.setMinimumHeight(0);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setBackgroundTintList(null);skin(b,color,ink);b.setOnClickListener(click);return b;
    }
    void skin(TextView b,int color,int ink){
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x29008072),bg(color,14),bg(WHITE,14)));
        pad(b,3,0);b.setTextColor(ink);
    }
    void add(LinearLayout parent,View v,int w,int h,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(w,h);
        lp.topMargin=dp(top);parent.addView(v,lp);
    }
    void flex(LinearLayout parent,View v,int left){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,WRAP,1);
        lp.leftMargin=dp(left);parent.addView(v,lp);
    }
    void gap(LinearLayout parent,int n){add(parent,new Space(this),dp(n),1,0);}
}
