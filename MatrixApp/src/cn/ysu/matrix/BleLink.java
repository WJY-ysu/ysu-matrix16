package cn.ysu.matrix;

import android.bluetooth.*;
import android.content.Context;
import android.os.*;
import java.util.*;
import static android.bluetooth.BluetoothGattCharacteristic.*;

/** A single BLE session. Serialize all GATT operations and state on the main looper. */
@SuppressWarnings("deprecation")
final class BleLink extends BluetoothGattCallback {
    interface Picker { void choose(String[] labels); }
    private static final UUID CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private final BtLink.Listener listener;
    private final Picker picker;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final List<Channel> channels=new ArrayList<>();
    private final Queue<Packet> queue=new ArrayDeque<>();
    private final StringBuilder line=new StringBuilder();
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic tx,rx;
    private BluetoothGattDescriptor subscribing;
    private boolean ready,writing;
    private String phase;
    private final Runnable timeout=()->fail(phase+"超时，请断开其他蓝牙调试器后重试。");

    BleLink(BtLink.Listener listener,Picker picker){
        this.listener=listener;
        this.picker=picker;
    }
    boolean ready(){return ready;}
    private void watch(String what,int ms){
        phase=what;
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout,ms);
    }
    void connect(Context context,BluetoothAdapter adapter,BluetoothDevice device){
        watch("BLE 连接",20000);
        try{
            try{adapter.cancelDiscovery();}catch(SecurityException ignored){}
            gatt=device.connectGatt(context,false,this,BluetoothDevice.TRANSPORT_LE);
            if(gatt==null)fail("手机未能启动 BLE 连接，请重新打开蓝牙。");
        }catch(RuntimeException e){fail("BLE 连接失败，"+e.getMessage());}
    }
    void stop(){
        BluetoothGatt old=gatt;
        gatt=null;
        ready=writing=false;
        queue.clear();
        ui.removeCallbacksAndMessages(null);
        if(old!=null){
            try{old.disconnect();}catch(SecurityException ignored){}
            try{old.close();}catch(SecurityException ignored){}
        }
    }
    private void fail(String reason){
        stop();
        listener.onConnection(false,reason);
    }
    private void dispatch(BluetoothGatt source,Runnable work){
        ui.post(()->{
            if(source!=gatt)return;
            try{work.run();}
            catch(RuntimeException e){fail("BLE 操作失败，"+e.getMessage());}
        });
    }
    @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){
        dispatch(g,()->{
            if(status!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){
                fail("BLE 连接断开（GATT "+status+"）。请断开调试器后重试。");
            }else if(state==BluetoothProfile.STATE_CONNECTED){
                watch("BLE 服务发现",12000);
                if(!g.discoverServices())fail("无法开始 BLE 服务发现。");
            }
        });
    }
    private static String id(UUID uuid){
        String s=uuid.toString().toUpperCase(Locale.ROOT);
        return s.startsWith("0000")&&s.endsWith("-0000-1000-8000-00805F9B34FB")?s.substring(4,8):s;
    }
    private static final class Channel{
        final String service;
        final BluetoothGattCharacteristic send,receive;
        Channel(String service,BluetoothGattCharacteristic send,BluetoothGattCharacteristic receive){
            this.service=service;this.send=send;this.receive=receive;
        }
        String label(){
            return "服务 "+service+"\n写入 "+id(send.getUuid())+"\n通知 "+(receive==null?"无":id(receive.getUuid()));
        }
        boolean standard(){
            if(receive==null)return false;
            return service.equals("FFE0") && id(send.getUuid()).equals("FFE1") && send==receive;
        }
    }
    @Override public void onServicesDiscovered(BluetoothGatt g,int status){
        dispatch(g,()->{
            if(status!=0){fail("BLE 服务发现失败（GATT "+status+"）");return;}
            ui.removeCallbacks(timeout);
            for(BluetoothGattService service:g.getServices()){
                String sid=id(service.getUuid());
                // Standard 0x18xx services (battery, HID, etc.) are not serial ports.
                if(sid.length()==4 && sid.startsWith("18"))continue;
                List<BluetoothGattCharacteristic> reads=new ArrayList<>();
                for(BluetoothGattCharacteristic ch:service.getCharacteristics()){
                    if((ch.getProperties()&(PROPERTY_NOTIFY|PROPERTY_INDICATE))!=0)reads.add(ch);
                }
                if(reads.isEmpty())reads.add(null);
                for(BluetoothGattCharacteristic ch:service.getCharacteristics()){
                    if((ch.getProperties()&(PROPERTY_WRITE|PROPERTY_WRITE_NO_RESPONSE))==0)continue;
                    for(BluetoothGattCharacteristic notify:reads)
                        channels.add(new Channel(sid,ch,notify));
                }
            }
            if(channels.isEmpty()){fail("已连接 BLE，但没有找到可写的自定义服务。请核对调试器中的通道 UUID。");return;}
            String[] labels=new String[channels.size()];
            for(int i=0;i<labels.length;i++){
                Channel c=channels.get(i);
                if(c.standard()){select(i);return;}
                labels[i]=c.label();
            }
            picker.choose(labels);
        });
    }
    void select(int i){
        if(gatt==null || tx!=null)return;
        Channel channel=channels.get(i);
        tx=channel.send;rx=channel.receive;
        try{
            if(rx==null||!gatt.setCharacteristicNotification(rx,true)){connected(false);return;}
            subscribing=rx.getDescriptor(CCCD);
            if(subscribing==null){connected(true);return;}
            byte[] value=(rx.getProperties()&PROPERTY_NOTIFY)!=0?
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE:BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
            boolean accepted;
            if(Build.VERSION.SDK_INT>=33)accepted=gatt.writeDescriptor(subscribing,value)==0;
            else accepted=subscribing.setValue(value)&&gatt.writeDescriptor(subscribing);
            if(accepted)watch("BLE 通知订阅",7000);
            else connected(false);
        }catch(RuntimeException e){fail("BLE 通知配置失败，"+e.getMessage());}
    }
    @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor descriptor,int status){
        dispatch(g,()->{if(descriptor==subscribing&&!ready)connected(status==0);});
    }
    private void connected(boolean notify){
        ui.removeCallbacks(timeout);
        subscribing=null;
        ready=true;
        listener.onConnection(true,notify?"BLE 已连接":"BLE 仅发送");
    }
    private static final class Packet{
        final byte[] bytes;
        final Runnable sent;
        Packet(byte[] bytes,Runnable sent){this.bytes=bytes;this.sent=sent;}
    }
    void write(byte[] data,Runnable sent){
        if(!ready)return;
        // 23-byte ATT MTU minus the 3-byte write header. Keep two-byte GBK glyphs intact.
        for(int pos=0;pos<data.length;){
            int end=pos;
            while(end<data.length){
                int size=data[end]<0?2:1;
                if(end-pos+size>20)break;
                end=Math.min(data.length,end+size);
            }
            queue.add(new Packet(Arrays.copyOfRange(data,pos,end),end==data.length?sent:null));
            pos=end;
        }
        pump();
    }
    private void pump(){
        if(writing||!ready||queue.isEmpty())return;
        writing=true;
        int type=(tx.getProperties()&PROPERTY_WRITE_NO_RESPONSE)!=0?WRITE_TYPE_NO_RESPONSE:WRITE_TYPE_DEFAULT;
        byte[] bytes=queue.element().bytes;
        try{
            boolean accepted;
            if(Build.VERSION.SDK_INT>=33)accepted=gatt.writeCharacteristic(tx,bytes,type)==0;
            else{
                tx.setWriteType(type);
                accepted=tx.setValue(bytes)&&gatt.writeCharacteristic(tx);
            }
            if(!accepted){fail("BLE 拒绝写入 "+id(tx.getUuid())+"，请重连并核对通道。");return;}
            watch("BLE 写入",5000);
        }catch(RuntimeException e){fail("BLE 写入失败，"+e.getMessage());}
    }
    @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic ch,int status){
        dispatch(g,()->{
            if(ch!=tx||!writing)return;
            if(status!=0){fail("BLE 写入 "+id(tx.getUuid())+" 失败（GATT "+status+"）");return;}
            ui.removeCallbacks(timeout);
            writing=false;
            Packet done=queue.remove();
            if(done.sent!=null)done.sent.run();
            pump();
        });
    }
    @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic ch){
        byte[] value=ch.getValue();
        if(value!=null)receive(g,ch,value.clone());
    }
    @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value){
        receive(g,ch,value);
    }
    private void receive(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] data){
        dispatch(g,()->{
            if(ch!=rx)return;
            for(byte b:data){
                if(b=='\n'){
                    int[] result=Protocol.status(line.toString());
                    line.setLength(0);
                    if(result!=null)listener.onStatus(result);
                }else if(b!='\r'){
                    if(b=='@'||line.length()>=32)line.setLength(0);
                    line.append((char)(b&255));
                }
            }
        });
    }
}
