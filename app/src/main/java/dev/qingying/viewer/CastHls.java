package dev.qingying.viewer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A read-only HLS view of two indexed fMP4 files. Offsets are in the original CDN file. */
final class CastHls {
    static final String MIME="application/vnd.apple.mpegurl";
    static final int MAX_HEADER=2*1024*1024;
    static final class More extends IOException {}
    record Segment(long offset,int size){}
    record Track(byte[] init,byte[] playlist,Segment[] segments,long millis,int peak){}
    private static long u32(ByteBuffer b){return b.getInt()&0xffffffffL;}
    private static void require(boolean ok)throws IOException{if(!ok)throw new IOException("Unsupported DASH index");}
    static Track parse(byte[] head,boolean video,int seconds)throws IOException{
        ByteBuffer b=ByteBuffer.wrap(head);
        int initEnd=0;
        while(b.remaining()>=8){
            int start=b.position();
            long length=u32(b);
            int type=b.getInt();
            if(length==1){
                if(b.remaining()<8)throw new More();
                length=b.getLong();
            }
            require(length>=b.position()-start&&length<=MAX_HEADER-start);
            int end=start+(int)length;
            if(end>head.length)throw new More();
            if(start==0)require(type==0x66747970); // ftyp
            require(type!=0x70737368&&type!=0x6d6f6f66&&type!=0x6d646174); // pssh, moof, mdat
            if(type==0x6d6f6f76){ // moov
                require(initEnd==0);
                initEnd=end;
                for(int i=start;i<=end-4;i++){
                    int box=b.getInt(i);
                    require(box!=0x70737368&&box!=0x656e6376&&box!=0x656e6361
                        &&box!=0x73696e66&&box!=0x74656e63); // pssh, encv, enca, sinf, tenc
                }
            }else if(type==0x73696478){ // sidx
                require(initEnd>0);
                b.limit(end);
                return index(b,Arrays.copyOf(head,initEnd),video,seconds);
            }
            b.position(end);
        }
        throw new More();
    }
    private static Track index(ByteBuffer b,byte[] init,boolean video,int seconds)throws IOException{
        require(b.remaining()>=24);
        int version=b.getInt()>>>24;
        require(version==0||version==1&&b.remaining()>=28);
        b.getInt(); // reference_ID
        long scale=u32(b);
        require(scale>0);
        if(version==0)b.getInt();else b.getLong(); // earliest presentation time
        long gap=version==0?u32(b):b.getLong();
        require(gap>=0&&gap<=Integer.MAX_VALUE);
        long offset=b.limit()+gap;
        b.getShort();
        int count=b.getShort()&65535;
        require(count>0&&b.remaining()==count*12);
        Segment[] segments=new Segment[count];
        String prefix=video?"v":"a";
        StringBuilder body=new StringBuilder(count*36);
        long ticks=0,max=0,peak=0;
        for(int i=0;i<count;i++){
            int size=b.getInt(); // Negative sizes denote nested indices.
            long duration=u32(b);
            b.getInt();
            require(size>0&&size<=128*1024*1024&&duration>0&&duration<=scale*120);
            segments[i]=new Segment(offset,size);
            offset+=size;ticks+=duration;max=Math.max(max,duration);
            peak=Math.max(peak,Math.round(8.0*size*scale/duration));
            long micros=(duration*1_000_000+scale/2)/scale;
            body.append("#EXTINF:").append(micros/1_000_000).append('.')
                .append(Long.toString(1_000_000+micros%1_000_000),1,7).append(",\n")
                .append(prefix).append(i).append(".m4s\n");
        }
        long millis=ticks*1000/scale;
        require(millis>0&&seconds>0&&Math.abs(millis-seconds*1000L)<=Math.max(5000,seconds*20L));
        String text="#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:"+((max+scale-1)/scale)+
            "\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-MAP:URI=\""+prefix+"-init.mp4\"\n"+
            body+"#EXT-X-ENDLIST\n";
        return new Track(init,text.getBytes(StandardCharsets.US_ASCII),segments,millis,(int)Math.min(1_000_000_000,peak));
    }
    static boolean videoCodec(String codec){
        return codec!=null&&codec.matches("(?:avc[13]|hev1|hvc1|av01|dvh1|dvhe)(?:[.][a-zA-Z0-9]{1,12}){0,12}");
    }
    static byte[] master(Track video,Track audio,String codec,String sound,int width,int height)throws IOException{
        require(Math.abs(video.millis-audio.millis)<4000&&videoCodec(codec)
            &&sound.matches("mp4a[.0-9]{0,16}"));
        String resolution=width>0&&height>0?",RESOLUTION="+width+"x"+height:"";
        String text="#EXTM3U\n#EXT-X-VERSION:7\n"+
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"Stereo\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n"+
            "#EXT-X-STREAM-INF:BANDWIDTH="+(video.peak+audio.peak)+resolution+
            ",CODECS=\""+codec+","+sound+"\",AUDIO=\"audio\"\nvideo.m3u8\n";
        return text.getBytes(StandardCharsets.US_ASCII);
    }
    private CastHls(){}
}
