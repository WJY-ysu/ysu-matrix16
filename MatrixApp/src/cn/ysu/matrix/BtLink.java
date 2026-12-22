package cn.ysu.matrix;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** All callbacks run on the UI thread. Closing the socket cancels connect/read. */
final class BtLink {
    interface Listener {
        void onConnection(boolean connected,String label);
        void onStatus(int[] values);
    }
    private static final UUID SPP=UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService writer=Executors.newSingleThreadExecutor();
    private final Listener listener;
    private volatile BluetoothSocket socket;
    private volatile int session;
    private boolean ready;
    private Runnable timeout;

    BtLink(Listener listener){this.listener=listener;}
    boolean ready(){return ready;}
    synchronized void stop(){
        session++;
        if(timeout!=null) ui.removeCallbacks(timeout);
        ready=false;
        BluetoothSocket old=socket;
        socket=null;
        close(old);
    }
    void release(){stop();writer.shutdownNow();}
    private static void close(BluetoothSocket s){
        if(s!=null) try{s.close();}catch(IOException ignored){}
    }
    private void fail(int token,String detail){
        ui.post(()->{
            if(token!=session)return;
            stop();
            listener.onConnection(false,detail);
        });
    }

    void connect(BluetoothAdapter adapter,BluetoothDevice target){
        stop();
        final int token=session;
        timeout=()->{
            if(token!=session || ready)return;
            stop();
            listener.onConnection(false,"连接超时，请检查模块供电，并断开占用模块的其他连接。");
        };
        ui.postDelayed(timeout,20000);
        new Thread(()->{
            BluetoothSocket s=null;
            boolean opened=false;
            try {
                if(token!=session)return;
                // Discovery competes with RFCOMM. SCAN may be denied independently of CONNECT.
                try { adapter.cancelDiscovery(); }
                catch(SecurityException denied){ /* Paired devices can still connect. */ }
                if(token!=session)return;
                s=target.createRfcommSocketToServiceRecord(SPP);
                synchronized(this){
                    if(token!=session) return;
                    socket=s;
                }
                s.connect();
                final InputStream in=s.getInputStream();
                opened=true;
                ui.post(()->{
                    if(token!=session) return;
                    ui.removeCallbacks(timeout);
                    ready=true;
                    listener.onConnection(true,"已连接");
                });
                StringBuilder line=new StringBuilder();
                while(token==session){
                    int c=in.read();
                    if(c<0) break;
                    if(c=='\n'){
                        final int[] v=Protocol.status(line.toString());
                        if(v!=null) ui.post(()->{if(session==token)listener.onStatus(v);});
                        line.setLength(0);
                    }else if(c!='\r'){
                        if(c=='@'||line.length()>=32)line.setLength(0);
                        line.append((char)c);
                    }
                }
                fail(token,"蓝牙连接已断开");
            } catch(SecurityException e){
                fail(token,"请在应用权限中允许访问附近设备，再重新连接。");
            } catch(IOException e){
                String message=opened?"蓝牙连接已断开。":"无法建立经典蓝牙串口连接。请确认选中的是 HC-05，关闭其他串口应用，必要时在系统中取消配对后重新配对。";
                fail(token,message+(e.getMessage()==null?"":"\n\n系统提示："+e.getMessage()));
            } finally {close(s);}
        },"HC05-SPP").start();
    }

    void write(byte[] payload,Runnable sent){
        final BluetoothSocket s=socket;
        final int token=session;
        if(!ready || s==null) return;
        writer.execute(()->{
            if(token!=session) return;
            try{
                OutputStream out=s.getOutputStream();
                out.write(payload);
                out.flush();
                if(sent!=null)ui.post(()->{if(token==session) sent.run();});
            }catch(IOException | SecurityException e){fail(token,"写入失败，请重新连接");}
        });
    }
}
