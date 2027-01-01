package dev.qingying.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** A forward-only protobuf cursor. Submessages are bounded slices of the original packet. */
final class Proto {
    private final byte[] data;
    private final int limit;
    private int at,begin;
    int field,wire;
    long number;
    Proto(byte[] bytes){this(bytes,0,bytes.length);}
    private Proto(byte[] bytes,int start,int end){data=bytes;at=start;limit=end;}
    private long var()throws IOException{
        long out=0;
        for(int shift=0;shift<64&&at<limit;shift+=7){
            int b=data[at++]&255;
            if(shift==63&&b>1)throw new IOException("Varint overflow");
            out|=(long)(b&127)<<shift;if(b<128)return out;
        }
        throw new IOException("Truncated protobuf field");
    }
    private void advance(long length)throws IOException{
        if(length<0||length>limit-at)throw new IOException("Invalid field size");
        begin=at;at+=(int)length;
    }
    boolean next()throws IOException{
        if(at==limit)return false;
        long tag=var();field=(int)(tag>>>3);wire=(int)tag&7;number=0;
        if(field<1||tag<0||tag>0xffffffffL)throw new IOException("Invalid field tag");
        switch(wire){
            case 0:number=var();break;
            case 1:
                advance(8);
                for(int i=0;i<8;i++)number|=(data[begin+i]&255L)<<(i*8);
                break;
            case 2:advance(var());break;
            case 5:advance(4);break;
            default:throw new IOException("Unknown wire type");
        }
        return true;
    }
    Proto child()throws IOException{
        if(wire!=2)throw new IOException("Expected submessage");
        return new Proto(data,begin,at);
    }
    String text()throws IOException{
        if(wire!=2)throw new IOException("Expected text");
        return new String(data,begin,at-begin,StandardCharsets.UTF_8);
    }
}
