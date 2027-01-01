package dev.qingying.viewer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Match only the current viewer while decoding. Do not retain sender identifiers. */
final class DmPacket {
    static final class Line{
        int ms,mode=1,size=25,color=0xffffff,weight;
        long likes;
        String text="",id="";
        boolean own;
        Map<String,EmoteSource> emotes;
    }
    private static Line read(Proto in,String viewer)throws IOException{
        Line line=new Line();
        while(in.next()){
            switch(in.field){
                case 1:if(in.number>0&&line.id.isEmpty())line.id=Long.toString(in.number);break;
                case 2:line.ms=(int)in.number;break;
                case 3:line.mode=(int)in.number;break;
                case 4:line.size=(int)in.number;break;
                case 5:line.color=(int)in.number;break;
                case 6:line.own=!viewer.isEmpty()&&viewer.equalsIgnoreCase(in.text());break;
                case 7:line.text=in.text().replace('\n',' ').trim();break;
                case 9:line.weight=(int)in.number;break;
                case 12:
                    String exact=in.text();
                    if(!exact.isEmpty())line.id=exact;
                    break;
                case 15:line.likes=in.number;break;
            }
        }
        return line;
    }
    static List<Line> parse(byte[] bytes)throws IOException{
        return parse(bytes,null);
    }
    static List<Line> parse(byte[] bytes,java.util.function.Function<String,String> advanced)throws IOException{
        return parse(bytes,advanced,"");
    }
    static List<Line> parse(byte[] bytes,java.util.function.Function<String,String> advanced,String uid)throws IOException{
        String viewer="";
        if(uid!=null&&!uid.isEmpty()){
            java.util.zip.CRC32 crc=new java.util.zip.CRC32();
            crc.update(uid.getBytes(StandardCharsets.US_ASCII));viewer=Long.toHexString(crc.getValue());
        }
        Proto reader=new Proto(bytes);List<Line> lines=new ArrayList<>();
        while(reader.next()){
            if(reader.field!=1)continue;
            if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
            Line line=read(reader.child(),viewer);
            if(line.mode==7&&advanced!=null)line.text=advanced.apply(line.text);
            else if(line.mode<1||line.mode>6)continue;
            if(line.ms>=0&&!line.text.isEmpty())lines.add(line);
        }
        lines.sort(Comparator.comparingInt(l->l.ms));return lines;
    }
}
