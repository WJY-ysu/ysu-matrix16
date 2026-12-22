package cn.ysu.matrix;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

final class Protocol {
    static final String DEVICE = "SMART_LOCK";
    static final String MOTTO = "燕山大学厚德博学求是";
    static final int LIMIT = 64;
    static final int[][] PRESETS = {{2000,120},{1000,60},{500,30}};
    final short[][] motto = new short[10][16];
    final HashMap<Character,short[]> pixels = new HashMap<>();
    final HashMap<Character,Integer> wire = new HashMap<>();

    Protocol(InputStream stream) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(stream))) {
            for (short[] glyph : motto) readRows(in,glyph);
            int n = in.readUnsignedShort();
            while(n-- > 0) {
                char c = in.readChar();
                wire.put(c,in.readUnsignedShort());
                short[] glyph = new short[16];
                readRows(in,glyph);
                pixels.put(c,glyph);
            }
            if (in.read()!=-1) throw new IOException("字库格式错误");
        }
    }

    private static void readRows(DataInputStream in, short[] glyph) throws IOException {
        for(int i=0;i<16;i++) glyph[i]=in.readShort();
    }

    String error(String text) {
        if(text.trim().replace("　","").isEmpty()) return "请输入文字";
        if(text.codePointCount(0,text.length())>LIMIT) return "每条最多 64 个字符";
        if(text.equals("#Q") || text.equals("#R") || text.startsWith("#S=")
                || text.startsWith("#B=") || text.startsWith("#M=")) return "这是控制指令，请使用下方控件";
        for(int i=0;i<text.length();i++){
            if(!wire.containsKey(text.charAt(i))){
                int cp=text.codePointAt(i);
                if (cp<32) return "请一次发送一行";
                return "字库不支持「"+new String(Character.toChars(cp))+"」，请替换";
            }
        }
        return null;
    }

    byte[] message(String text){
        String bad=error(text);
        if(bad!=null) throw new IllegalArgumentException(bad);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int i=0;i<text.length();i++){
            int code=wire.get(text.charAt(i));
            if(code>255) bytes.write(code>>8);
            bytes.write(code);
        }
        bytes.write(13); bytes.write(10);
        return bytes.toByteArray();
    }

    static byte[] line(String s) { return (s+"\r\n").getBytes(StandardCharsets.US_ASCII); }
    static boolean valid(int b,int s){return b>=100 && b<=10000 && s>=10 && s<=1000;}
    static byte[] speed(int b,int s){
        if(!valid(b,s)) throw new IllegalArgumentException();
        return line("#B="+b+"\r\n#S="+s);
    }
    static byte[] modes(int m){
        if(m<0 || m>7) throw new IllegalArgumentException();
        return line("#M="+m);
    }
    static int[] status(String line){
        if(!line.matches("@M[0-9A-F]{8}[0-7]")) return null;
        int b=Integer.parseInt(line.substring(2,6),16),s=Integer.parseInt(line.substring(6,10),16);
        return valid(b,s)? new int[]{b,s,line.charAt(10)-'0'}:null;
    }
}
