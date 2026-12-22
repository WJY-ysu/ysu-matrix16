package cn.ysu.matrix;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.*;
public class Check {
    public static void main(String[] argv) throws Exception {
        List<DeviceChoice<Integer>> choices=new ArrayList<>();
        choices.add(new DeviceChoice<>(1,"SMART_LOCK",null,"A2",false,"B1"));
        choices.add(new DeviceChoice<>(2,"SMART_LOCK",null,"A1",false,"B1"));
        choices.add(new DeviceChoice<>(3,"HC-05","我的点阵","B1",false,"B1"));
        choices.add(new DeviceChoice<>(4,null,null,"C1",false,"B1"));
        choices.add(new DeviceChoice<>(5,"SMART_LOCK",null,"AA:BB:CC:DD:EE:FF",true,"B1"));
        Collections.sort(choices);
        for(int i=0;i<5;i++){
            if(choices.get(i).target!=new int[]{3,5,2,1,4}[i]) throw new AssertionError("Wrong target");
        }
        if(!choices.get(0).name.equals("我的点阵")||!choices.get(0).previous||
           !choices.get(4).name.equals("未命名设备")||!choices.get(1).bleOnly||
           !choices.get(1).subtitle().equals("AA:BB:CC:DD:EE:FF  ·  BLE"))throw new AssertionError();
        System.out.println("Paired device selection: aliases, duplicate names, last device, unnamed, BLE PASS");
        try(ZipFile apk=new ZipFile(argv[0])){
            Protocol p=new Protocol(apk.getInputStream(apk.getEntry("assets/led.bin")));
            int n=0;
            for(char c:p.wire.keySet()){
                String text="A"+c+"1";
                int code=p.wire.get(c);
                String normalized=(c>127 && code<128)? "A"+(char)code+"1":text;
                if(!Arrays.equals(p.message(text),(normalized+"\r\n").getBytes("GBK")))throw new AssertionError("Bad "+c);
                n++;
            }
            for(String bad:new String[]{"#R","#M=1","#Q","\r\n","🌞",new String(new char[65]).replace('\0','A')}) if(p.error(bad)==null)throw new AssertionError();
            if(!Arrays.equals(new int[]{500,30,7}, Protocol.status("@M01F4001E7")))throw new AssertionError();
            if(!Arrays.equals(Protocol.speed(2000,120),"#B=2000\r\n#S=120\r\n".getBytes(StandardCharsets.US_ASCII))||
               !Arrays.equals(Protocol.modes(6),"#M=6\r\n".getBytes(StandardCharsets.US_ASCII))||
               !Arrays.equals(Protocol.modes(7),"#M=7\r\n".getBytes(StandardCharsets.US_ASCII))||
               !Arrays.equals(Protocol.line("#Q"),"#Q\r\n".getBytes(StandardCharsets.US_ASCII))||
               !Arrays.equals(new int[]{2000,120,7},Protocol.status("@M07D000787")))throw new AssertionError();
            System.out.println("Android speed, breath off/on and query match firmware test frames PASS");
            System.out.println("GBK checked: "+n+" entries incl aliases, invalid text + status PASS");
        }
    }
}
