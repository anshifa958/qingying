package dev.qingying.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Rolling media and rejection cases use in-memory playlists, never an account or remote server. */
public final class CastLiveTest {
    static final String ROOT="https://fixture.bilivideo.com/live/index.m3u8?test=hidden";
    static final String HEADER="#EXTM3U\n#EXT-X-TARGETDURATION:4\n";
    static final String SEG="#EXTINF:3.50,ignored\n";
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static byte[] bytes(String value){return value.getBytes(StandardCharsets.UTF_8);}
    static String read(String url)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        c.setReadTimeout(2500);
        try(InputStream in=c.getInputStream()){return new String(in.readAllBytes(),StandardCharsets.UTF_8);}
        finally{c.disconnect();}
    }
    static String playlist(CastLive stream)throws IOException{
        CastRelay.File file=stream.get(stream.entry());
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        file.writer().copy(0,file.size(),out);
        return out.toString(StandardCharsets.UTF_8);
    }
    static void reject(String lines)throws Exception{
        CastLive live=new CastLive(List.of(ROOT),(url,limit)->bytes(HEADER+lines));
        try{live.prepare();throw new AssertionError("Unsafe live playlist accepted");}
        catch(IOException expected){}
        finally{live.close();}
    }
    static void rolling()throws Exception{
        AtomicInteger reloads=new AtomicInteger(),miss=new AtomicInteger();
        CastLive live=new CastLive(List.of(ROOT.replace("fixture","backup-test"),ROOT),(url,limit)->{
            if(url.host().startsWith("backup-test")){miss.incrementAndGet();throw new IOException();}
            if(url.encodedPath().endsWith("index.m3u8")){
                int n=reloads.incrementAndGet();
                return bytes(HEADER+"#EXT-X-MEDIA-SEQUENCE:"+n+"\n"+SEG+n+".ts?foo=a%2Bb\n"+SEG+(n+1)+".ts?foo=a%2Bb\n");
            }
            check(url.encodedPath().startsWith("/live/")&&"foo=a%2Bb".equals(url.encodedQuery()),"Preserve CDN query");
            return bytes("fake-transport-data");
        });
        InetAddress local=InetAddress.getByName("127.0.0.1");
        try(CastRelay relay=new CastRelay(local,local,live,()->true)){
            check(relay.start()&&relay.url().endsWith("/live.m3u8"),"Live endpoint");
            String first=read(relay.url()),second=read(relay.url());
            check(miss.get()==1&&reloads.get()==2,"Keep backup and reuse prepared playlist once");
            check(!first.contains("://")&&!first.contains("?")&&!first.contains("ignored"),"Keep input URLs private");
            check(first.contains("l1.ts")&&first.contains("l2.ts")&&second.contains("l2.ts")&&second.contains("l3.ts"),"Stable rolling window");
            check(!relay.streaming(),"Playlists are not playback");
            String base=relay.url().substring(0,relay.url().lastIndexOf('/')+1);
            check(read(base+"l1.ts").equals("fake-transport-data"),"Old segment still available");
            check(relay.streaming()&&!relay.failed(),"Live segment activity");
            check(live.get("unlisted.ts")==null,"Unknown segment");
        }
    }
    static void fragmented()throws Exception{
        CastLive live=new CastLive(List.of(ROOT),(url,limit)->bytes(url.encodedPath().endsWith("index.m3u8")
            ?"#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=860000\nvideo.m3u8\n"
            :HEADER+"#EXT-X-MAP:URI=\"init.mp4?foo=abc\"\n"+SEG+"segment?token=hidden\n"));
        try{
            live.prepare();
            String first=playlist(live);
            check(first.contains("URI=\"l1.mp4\"")&&first.contains("l2.m4s")&&!first.contains("?"),"Local fMP4 mapping");
            check(first.equals(playlist(live)),"Reuse the same map and opaque segment names");
            check("video/mp4".equals(live.get("l2.m4s").mime()),"Fragment type");
        }finally{live.close();}
    }
    public static void main(String[] args)throws Exception{
        rolling();fragmented();
        for(String bad:List.of("https://127.0.0.1/local","file:///tmp/a","//example.org/a.ts",
                "http://fixture.bilivideo.com/a.ts","1.ts?access_key=invalid"))reject(SEG+bad);
        reject("#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n"+SEG+"x.ts");
        reject("#EXT-X-BYTERANGE:120@0\n"+SEG+"x.ts");
        reject("#EXT-X-MAP:URI=\"//example.org/init.mp4\"\n"+SEG+"x.ts");
        reject(SEG);
        System.out.println("PASS live HLS rolling TS, fMP4, backup route, URL isolation and unsupported content");
    }
}
