package dev.qingying.viewer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Binary frames for a read-only live room subscription, negotiated with zlib (version 2). */
final class LivePacket {
    static final int HEARTBEAT=2,PONG=3,EVENT=5,SUBSCRIBE=7,JOINED=8;
    static final int MAX_WIRE=2*1024*1024;
    private static final int HEADER=16,MAX_DEPTH=3,MAX_FRAMES=1024,MAX_EVENT=256*1024;
    static final class Frame {
        final int operation;
        final String body;
        Frame(int operation,String body){this.operation=operation;this.body=body;}
    }
    private final List<Frame> frames=new ArrayList<>();
    private int remaining=4*1024*1024,count;
    private LivePacket(){}

    static byte[] heartbeat(){return envelope(HEARTBEAT,new byte[0]);}
    static byte[] subscribe(String body){
        if(body==null||body.isEmpty()||body.length()>16_384)throw new IllegalArgumentException();
        return envelope(SUBSCRIBE,body.getBytes(StandardCharsets.UTF_8));
    }
    private static byte[] envelope(int operation,byte[] body){
        int size=HEADER+body.length;
        return ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN).putInt(size).putShort((short)HEADER)
            .putShort((short)1).putInt(operation).putInt(1).put(body).array();
    }

    static List<Frame> parse(byte[] data)throws IOException{
        if(data==null||data.length>MAX_WIRE)throw malformed();
        LivePacket reader=new LivePacket();
        reader.read(data,0);
        return reader.frames;
    }
    private void read(byte[] data,int depth)throws IOException{
        if(data.length<HEADER)throw malformed();
        ByteBuffer in=ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN);
        while(in.hasRemaining()){
            int start=in.position();
            if(++count>MAX_FRAMES||in.remaining()<HEADER)throw malformed();
            int length=in.getInt(),header=in.getShort()&0xffff,version=in.getShort()&0xffff;
            int op=in.getInt();in.getInt();
            if(header<HEADER||length<header||length>data.length-start)throw malformed();
            int offset=start+header,size=length-header;
            if(op==EVENT&&version==2){
                if(depth>=MAX_DEPTH)throw malformed();
                read(inflate(data,offset,size),depth+1);
            }else if(op==EVENT||op==JOINED){
                if(version>1||size<=0||size>MAX_EVENT)throw malformed();
                String body=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data,offset,size)).toString();
                if(boundedJson(body))frames.add(new Frame(op,body));
                else if(op==JOINED)throw malformed();
            }else if(op==PONG){
                if(size<4)throw malformed();
                frames.add(new Frame(PONG,""));
            }
            // Unknown operations do not contain displayable text.
            in.position(start+length);
        }
    }
    // Android's JSON reader is recursive. Limit container depth before handing it a remote object.
    static boolean boundedJson(String text){
        int depth=0;boolean quote=false;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(quote&&c=='\\'){i++;continue;}
            if(c=='"'){quote=!quote;continue;}
            if(quote)continue;
            if(c=='{'||c=='['){if(++depth>48)return false;}
            if(c=='}'||c==']'){if(--depth<0)return false;}
        }
        return depth==0&&!quote;
    }
    private byte[] inflate(byte[] data,int offset,int length)throws IOException{
        Inflater inflater=new Inflater();
        try{
            inflater.setInput(data,offset,length);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[8192];
            while(!inflater.finished()){
                int n=inflater.inflate(buffer);
                if(n>remaining||(n==0&&!inflater.finished()))throw malformed();
                remaining-=n;
                out.write(buffer,0,n);
            }
            if(inflater.getRemaining()!=0)throw malformed();
            return out.toByteArray();
        }catch(DataFormatException e){throw malformed();}
        finally{inflater.end();}
    }
    private static IOException malformed(){return new IOException("直播弹幕数据格式异常");}
}
