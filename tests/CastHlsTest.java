package dev.qingying.viewer;

import java.net.*;
import java.util.*;
import java.nio.*;
import java.io.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

public final class CastHlsTest {
    private static int checks;
    private static void ok(boolean v){if(!v)throw new AssertionError("cast check "+(checks+1));checks++;}
    private static byte[] sample(int version){
        ByteBuffer b=ByteBuffer.allocate(32768);
        b.putInt(12).putInt(0x66747970).putInt(0);
        b.putInt(16).putInt(0x6d6f6f76).putLong(0);
        b.putInt(56+8*version).putInt(0x73696478).putInt(version<<24).putInt(1).putInt(1000);
        if(version==1)b.putLong(0).putLong(7);else b.putInt(0).putInt(7);
        b.putInt(2);
        b.putInt(17).putInt(2030).putInt(0).putInt(12).putInt(1970).putInt(0);
        b.position(b.position()+7);
        for(int i=0;i<29;i++)b.put((byte)(i+1));
        return b.array();
    }
    private static void rejects(byte[] b,int duration){
        try{CastHls.parse(b,true,duration);throw new AssertionError("accepted malformed input");}
        catch(IOException expected){checks++;}
    }
    private static byte[] get(String url,String method,String range,int expected)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(1000);c.setReadTimeout(2000);
        try{
            c.setRequestMethod(method);
            if(range!=null)c.setRequestProperty("Range",range);
            ok(c.getResponseCode()==expected);
            if(expected>=400)return new byte[0];
            try(InputStream stream=c.getInputStream()){return stream.readAllBytes();}
        }finally{c.disconnect();}
    }
    public static void main(String[] args)throws Exception{
        for(int version:new int[]{0,1}){
            byte[] data=sample(version);
            CastHls.Track v=CastHls.parse(data,true,4);
            ok(v.segments()[0].offset()==91+8*version);
            ok(v.segments()[1].offset()==108+8*version&&v.segments()[1].size()==12);
            ok(v.init().length==28&&v.millis()==4000);
            byte[] large=data.clone();
            ByteBuffer.wrap(large).putInt(60+version*8,150*1024*1024);
            ok(CastHls.parse(large,true,4).segments()[0].size()==150*1024*1024);
            for(String name:new String[]{"avc1.640028","hev1.1.6.L153.B0","av01.0.12M.08","dvh1.05.06","dvhe.08.07"}){
                String master=new String(CastHls.master(v,v,name,"mp4a.40.2",1920,1080),US_ASCII);
                ok(master.contains("CODECS=\""+name+",mp4a.40.2\""));
            }
            for(String bad:new String[]{"","av01.\n","avc1\",","encv","mp4a.40.2","avc1bad"})ok(!CastHls.videoCodec(bad));
            String list=new String(v.playlist(),US_ASCII);
            ok(list.contains("#EXT-X-TARGETDURATION:3")&&list.contains("#EXTINF:2.030000,\nv0.m4s")&&list.endsWith("#EXT-X-ENDLIST\n"));
            rejects(Arrays.copyOf(data,39),4);
            rejects(data,1000);
            for(int[] item:new int[][]{{0,0},{16,0x70737368},{20,0x656e6376},{20,0x656e6361},
                {20,0x73696e66},{20,0x74656e63},{32,0x6d646174},
                {44,0},{36,3<<24},{60+version*8,-1},{56+version*8,12},{64+version*8,0}}){
                byte[] bad=data.clone();ByteBuffer.wrap(bad).putInt(item[0],item[1]);rejects(bad,4);
            }
        }
        InetAddress host=InetAddress.getByName("127.0.0.1");
        final class Fake implements CastRelay.Source {
            boolean closed;
            public void copy(boolean video,long offset,int size,OutputStream out)throws IOException{
                out.write(sample(video?0:1),(int)offset,size);
            }
            public void close(){closed=true;}
        }
        Fake source=new Fake();
        String entry;
        try(CastRelay r=new CastRelay(host,host,source,()->true,"avc1.640028","mp4a.40.2",1920,1080,4)){
            ok(r.start());entry=r.url();
            ok(r.serves("127.0.0.1")&&!r.serves("127.0.0.2"));
            ok(r.owns(entry)&&!r.owns(entry+"?another"));
            String dir=entry.substring(0,entry.lastIndexOf('/')+1);
            String master=new String(get(entry,"GET",null,200),US_ASCII);
            ok(master.contains("1920x1080")&&master.contains("mp4a.40.2")&&!master.contains("http"));
            ok(get(dir+"audio.m3u8","GET",null,200).length>10);
            ok(get(dir+"a-init.mp4","GET",null,200).length==28);
            ok(get(dir+"v-init.mp4","GET",null,200).length>0&&!r.streaming());
            ok(get(dir+"v0.m4s","HEAD",null,200).length==0&&!r.streaming());
            ok(Arrays.equals(get(dir+"v1.m4s","GET","bytes=2-4",206),new byte[]{20,21,22}));
            ok(!r.streaming());
            ok(Arrays.equals(get(dir+"a0.m4s","GET","bytes=-2",206),new byte[]{16,17}));
            ok(r.streaming()&&r.transferring());
            get(dir+"v0.m4s","GET","bytes=17-",416);
            get(dir+"v0.m4s","GET","bytes=3-1",416);
            get(dir+"v0.m4s","GET","bytes=1-2,4-5",416);
            get(dir+"v3.m4s","GET",null,404);
            get(dir+"master.m3u8?url=x","GET",null,404);
            get(entry.replace("/qy/","/other/"),"GET",null,404);
            get(entry,"POST",null,404);
        }
        ok(source.closed);
        try{get(entry,"GET",null,200);throw new AssertionError("server still active");}
        catch(IOException expected){checks++;}
        System.out.println("PASS "+checks+" cast fMP4, HLS, seek, LAN URL and cleanup checks.");
    }
}
