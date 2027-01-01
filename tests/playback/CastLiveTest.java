package dev.qingying.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.*;
import com.sun.net.httpserver.HttpServer;
import okhttp3.*;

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
    interface Fixture {byte[] get(HttpUrl url)throws IOException;}
    static CastLive fixture(List<String> urls,Fixture source){
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{
            Request request=chain.request();
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(ResponseBody.create(source.get(request.url()),null)).build();
        }).build();
        return new CastLive(urls,client,Headers.of(),new PlaybackRoutes());
    }
    static void reject(String lines)throws Exception{
        CastLive live=fixture(List.of(ROOT),url->bytes(HEADER+lines));
        try{live.prepare();throw new AssertionError("Unsafe live playlist accepted");}
        catch(IOException expected){}
        finally{live.close();}
    }
    static void rolling()throws Exception{
        AtomicInteger reloads=new AtomicInteger(),miss=new AtomicInteger();
        CastLive live=fixture(List.of(ROOT.replace("fixture","backup-test"),ROOT),url->{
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
        CastLive live=fixture(List.of(ROOT),url->bytes(url.encodedPath().endsWith("index.m3u8")
            ?"#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=860000\nvideo.m3u8\n"
            :url.encodedPath().endsWith("video.m3u8")?HEADER+"#EXT-X-MAP:URI=\"init.mp4?foo=abc\"\n"+SEG+"segment?token=hidden\n"
            :"fake-fragment-data"));
        try{
            live.prepare();
            String first=playlist(live);
            check(first.contains("URI=\"l1.mp4\"")&&first.contains("l2.m4s")&&!first.contains("?"),"Local fMP4 mapping");
            check(first.equals(playlist(live)),"Reuse the same map and opaque segment names");
            check("video/mp4".equals(live.get("l2.m4s").mime()),"Fragment type");
        }finally{live.close();}
    }
    static void externalParts()throws Exception{
        String cdn="https://stream-test.smtcdns.net/live/";
        String variant=cdn+"video.m3u8?test=z%2Bx",map=cdn+"init.mp4?test=x%2By";
        String part="https://node.example.net/live/001.m4s?test=a%2Bb";
        CastLive live=fixture(List.of(ROOT),url->{
            if(url.toString().equals(ROOT))return bytes(HEADER+"#EXT-X-STREAM-INF:BANDWIDTH=860000\n"+variant+"\n");
            if(url.toString().equals(variant))return bytes(HEADER+"#EXT-X-MAP:URI=\"init.mp4?test=x%2By\"\n"+SEG+part+"\n");
            check(url.toString().equals(map)||url.toString().equals(part),"Retain original signed part parameters");
            return bytes("sample-fragment");
        });
        try{
            live.prepare();
            String text=playlist(live);
            check(text.contains("l1.mp4")&&text.contains("l2.m4s")&&!text.contains("?")&&!text.contains("smtcdns"),
                "Only relay paths in TV playlist");
            check(Arrays.equals(readFile(live,"l1.mp4"),bytes("sample-fragment"))&&readFile(live,"l2.m4s").length>0,
                "Read live init and fragment through relay");
        }finally{live.close();}
        check(!PlaybackPolicy.trustedMedia(part,false)&&!PlaybackPolicy.trustedCastMedia(part,true),"No new direct media source");
        CastLive root=fixture(List.of(variant),url->{throw new AssertionError("External root requested");});
        try{root.prepare();throw new AssertionError("External root accepted");}
        catch(IOException expected){}finally{root.close();}
        for(String bad:List.of(cdn+"x.ts?access_key=invalid",cdn+"x.m4s#other",
            "https://stream-test.smtcdns.net:8443/x.m4s","http://stream-test.smtcdns.net/x.m4s",
            "https://127.0.0.1/live","https://[::1]/live","https://router.local/live",
            "https://evil.test@stream-test.smtcdns.net/x.mp4")){
            reject(SEG+bad);reject("#EXT-X-STREAM-INF:BANDWIDTH=860000\n"+bad+"\n");
        }
        InetAddress publicIp=InetAddress.getByName("203.0.113.23");
        for(String addr:List.of("127.0.0.1","10.0.0.2","192.168.2.1","169.254.1.2","100.64.0.1","::1","fc00::7","fe80::5")){
            InetAddress local=InetAddress.getByName(addr);
            check(CastLive.upstreamAddresses(new InetAddress[]{local,publicIp}).equals(List.of(publicIp)),"Private DNS answer excluded");
            try{CastLive.upstreamAddresses(new InetAddress[]{local});throw new AssertionError("Local DNS target accepted");}
            catch(UnknownHostException expected){}
        }
    }
    static byte[] readFile(CastLive live,String name)throws IOException{
        CastRelay.File file=live.get(name);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        file.writer().copy(0,file.size(),out);
        return out.toByteArray();
    }
    static void splitRanges()throws Exception{
        String variant="#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080,CODECS=\"av01,mp4a\",AUDIO=\"g\"\n";
        String second="https://stream.example.net/show/pick.m3u8";
        AtomicInteger ranged=new AtomicInteger();
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(CastUpstream::redirects).addInterceptor(chain->{
            Request req=chain.request();
            String path=req.url().encodedPath();
            Response.Builder reply=new Response.Builder().protocol(Protocol.HTTP_1_1).request(req).message("OK").code(200);
            String body;
            switch(path){
                case "/live/index.m3u8":
                    return reply.code(302).header("Location",second).body(ResponseBody.create(new byte[0],null)).build();
                case "/show/pick.m3u8":
                    body=HEADER+"#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"g\",NAME=\"main\",DEFAULT=YES,URI=\"music.m3u8\"\n"+
                        variant.replace("1920x1080","3840x2160")+"above-cap.m3u8\n"+
                        "#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720,CODECS=\"av01\"\nwrong.m3u8\n"+
                        variant.replace("av01","avc1") +"wrong.m3u8\n"+variant+"nested.m3u8\n";break;
                case "/show/nested.m3u8":body=HEADER+"#EXT-X-STREAM-INF:BANDWIDTH=2000000\nhi.m3u8\n";break;
                case "/show/hi.m3u8":
                    body=HEADER+"#EXT-X-MAP:BYTERANGE=\"8@0\",URI=\"all.mp4\"\n"+
                        SEG+"#EXT-X-BYTERANGE:10@8\nall.mp4\n"+SEG+"#EXT-X-BYTERANGE:9\nall.mp4\n";break;
                case "/show/music.m3u8":body=HEADER+SEG+"voice.aac\n";break;
                case "/show/voice.aac":body="audio-data";break;
                case "/show/all.mp4":
                    String range=req.header("Range");
                    body=switch(range){
                        case "bytes=0-7"->"init-box";case "bytes=8-17"->"video-data";case "bytes=18-26"->"next-part";
                        default->throw new AssertionError("Wrong upstream byte range");};
                    reply.code(206).header("Content-Range",range.replace("bytes=","bytes ")+"/27");
                    ranged.incrementAndGet();break;
                default:throw new AssertionError("Unexpected variant or redirect base");
            }
            return reply.body(ResponseBody.create(bytes(body),null)).build();
        }).build();
        CastLive live=new CastLive(List.of(ROOT),client,Headers.of(),new PlaybackRoutes(),1920,1080);
        try{
            live.prepare();
            String top=playlist(live);
            check(live.separate()&&top.contains("audio.m3u8")&&top.contains("video.m3u8")&&!top.contains("https:"),"Split local master");
            String video=new String(readFile(live,"video.m3u8"),StandardCharsets.UTF_8);
            String sound=new String(readFile(live,"audio.m3u8"),StandardCharsets.UTF_8);
            check(video.contains("l1.mp4")&&video.contains("l2.m4s")&&video.contains("l3.m4s")
                &&!video.contains("BYTERANGE")&&sound.contains("l4.aac"),"Ranges split into local objects");
            check(Arrays.equals(readFile(live,"l1.mp4"),bytes("init-box"))
                &&Arrays.equals(readFile(live,"l2.m4s"),bytes("video-data"))
                &&Arrays.equals(readFile(live,"l3.m4s"),bytes("next-part"))&&ranged.get()==3,"Exact live byte slices");
            check(Arrays.equals(readFile(live,"l4.aac"),bytes("audio-data")),"Alternate audio delivered");
        }finally{live.close();}
        reject(SEG+"#EXT-X-BYTERANGE:40\nexample.mp4");
        reject(SEG+"#EXT-X-BYTERANGE:40@1\nfirst.mp4\n"+SEG+"#EXT-X-BYTERANGE:40\nsecond.mp4");
        reject(SEG+"#EXT-X-BYTERANGE:99@9223372036854775800\ninvalid.mp4");
        reject("#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"key\"\n"+variant+"other.m3u8");
        System.out.println("PASS split live audio, nested variants, CDN redirect and exact byte ranges");
    }
    static void mismatches()throws Exception{
        String other=ROOT.replace("fixture","other");
        String sequence="#EXT-X-MEDIA-SEQUENCE:76\n";
        for(String different:List.of("#EXT-X-MEDIA-SEQUENCE:77\n"+SEG+"one.ts",sequence+SEG+"other.ts",
                sequence+"#EXT-X-DISCONTINUITY\n"+SEG+"one.ts",sequence+"#EXTINF:2,\none.ts",
                sequence+"#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n"+SEG+"one.ts",sequence+SEG+"//example.org/one.ts")){
            AtomicInteger substituted=new AtomicInteger();
            CastLive live=fixture(List.of(ROOT,other),url->{
                if(url.host().startsWith("fixture")){
                    if(url.encodedPath().endsWith("m3u8"))return bytes(HEADER+sequence+SEG+"one.ts");
                    throw new EOFException();
                }
                if(url.encodedPath().endsWith("m3u8"))return bytes(HEADER+different);
                substituted.incrementAndGet();return bytes("unrelated");
            });
            try{
                playlist(live);
                try{live.get("l1.ts");throw new AssertionError("Unmatched live part accepted");}
                catch(IOException expected){check(substituted.get()==0,"Unsafe alternate part fetched");}
            }finally{live.close();}
        }
    }
    static void transfer(String mode)throws Exception{
        boolean blocked=mode.equals("blocked"),weak=mode.equals("weak"),changed=mode.equals("changed");
        boolean missing=mode.equals("no-validator"),ignored=mode.equals("ignored"),badRange=mode.equals("bad-range");
        boolean playlistBlocked=mode.equals("playlist-blocked");
        String second=ROOT.replace("fixture","spare");
        PlaybackRoutes retired=new PlaybackRoutes();
        AtomicInteger primary=new AtomicInteger(),probe=new AtomicInteger(),resume=new AtomicInteger(),
            full=new AtomicInteger(),invalid=new AtomicInteger(),alternativeLists=new AtomicInteger();
        byte[] body=new byte[90000];
        new Random(123).nextBytes(body);body[0]=0x47;
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        ExecutorService pool=Executors.newCachedThreadPool();
        server.setExecutor(pool);
        server.createContext("/",exchange->{
            String path=exchange.getRequestURI().getPath();
            boolean backup=path.startsWith("/spare/");
            try{
                if(path.endsWith("index.m3u8")){
                    if(backup)alternativeLists.incrementAndGet();
                    else if(playlistBlocked)Thread.sleep(8000);
                    String token=backup?"spare":"fixture";
                    // The same fragment appears at a different position, with a different signed URL.
                    String list=HEADER+"#EXT-X-MEDIA-SEQUENCE:"+(backup?"80":"79")+"\n"+
                        (backup?"":SEG+"79.ts\n")+SEG+"80.ts?from="+token+"\n"+SEG+"81.ts?from="+token+"\n";
                    byte[] b=bytes(list);exchange.sendResponseHeaders(200,b.length);exchange.getResponseBody().write(b);
                    return;
                }
                if(!("from="+(backup?"spare":"fixture")).equals(exchange.getRequestURI().getQuery()))invalid.incrementAndGet();
                int start=0,end=body.length-1;
                String range=exchange.getRequestHeaders().getFirst("Range");
                if(backup){
                    if(range==null)full.incrementAndGet();
                    else{
                        String[] bounds=range.substring(6).split("-");
                        start=Integer.parseInt(bounds[0]);end=Integer.parseInt(bounds[1]);
                        if(end-start==4095)probe.incrementAndGet();
                        else{
                            resume.incrementAndGet();
                            if(start!=30000||end!=body.length-1||!"\"file-a\"".equals(exchange.getRequestHeaders().getFirst("If-Range")))
                                invalid.incrementAndGet();
                            if(ignored)start=0;
                        }
                    }
                }else primary.incrementAndGet();
                if(!missing)exchange.getResponseHeaders().set("ETag",changed&&backup?"\"file-b\"":"\"file-a\"");
                boolean partial=range!=null&&!ignored;
                if(partial)exchange.getResponseHeaders().set("Content-Range","bytes "+(badRange?1:start)+"-"+end+"/"+body.length);
                exchange.sendResponseHeaders(partial?206:200,end-start+1);
                OutputStream out=exchange.getResponseBody();
                if(!backup&&path.endsWith("80.ts")){
                    out.write(body,0,30000);out.flush();
                    if(blocked||weak)Thread.sleep(blocked?8000:1400);
                    if(!weak)return;
                    start=30000;
                }
                out.write(body,start,end-start+1);
            }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
            catch(IOException canceled){}
            finally{exchange.close();}
        });
        server.start();
        OkHttpClient client=new OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).retryOnConnectionFailure(false)
            .addInterceptor(chain->{
                Request r=chain.request();HttpUrl url=r.url();
                String node=url.host().split("\\.")[0];
                HttpUrl local=url.newBuilder().scheme("http").host("127.0.0.1").port(server.getAddress().getPort())
                    .encodedPath("/"+node+url.encodedPath()).build();
                return chain.proceed(r.newBuilder().url(local).build());
            }).build();
        CastLive live=new CastLive(List.of(ROOT,second),client,Headers.of(),retired);
        try{
            long start=System.nanoTime();
            playlist(live);
            check(Arrays.equals(body,readFile(live,playlistBlocked?"l1.ts":"l2.ts")),mode+" missing or replayed bytes");
            long ms=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            check(Arrays.equals(body,readFile(live,playlistBlocked?"l2.ts":"l3.ts")),mode+" next part");
            check(primary.get()==(weak?2:playlistBlocked?0:1)&&retired.allows(ROOT)==weak,mode+" sticky CDN");
            check(alternativeLists.get()==1&&invalid.get()==0,mode+" signed playlist, offset or conditional");
            if(weak||blocked)check(probe.get()==1,mode+" expected probe");
            if(blocked||playlistBlocked)check(ms>=2850&&ms<5600,mode+" 3s verified replacement");
            if(weak)check(resume.get()==0&&full.get()==0,mode+" original recovered");
            else if(!playlistBlocked){
                check(resume.get()==(missing?0:1),mode+" range attempts");
                check(full.get()==(missing||changed||badRange?2:1),mode+" safe full retries");
            }
            System.out.println("PASS live "+mode+" "+ms+"ms, samples "+probe+", resumes "+resume);
        }finally{live.close();server.stop(0);pool.shutdownNow();client.connectionPool().evictAll();}
    }
    static void largeObjects()throws Exception{
        String body=HEADER+"#EXT-X-MEDIA-SEQUENCE:1\n#"+"x".repeat(1100000)+"\n"+SEG+"large.ts\n"+
            SEG+"#EXT-X-BYTERANGE:3100000000@0\nlarge.mp4\n"+(SEG+"small.ts\n").repeat(3000);
        byte[] payload=new byte[25*1024*1024];payload[0]=71;payload[payload.length-1]=97;
        CastLive live=fixture(List.of(ROOT),url->url.toString().equals(ROOT)?bytes(body):payload);
        try{
            live.prepare();
            check(playlist(live).contains("l1.ts"),"Retain first segment in large playlist");
            try(CastRelay.File file=live.get("l1.ts")){
                check(file.size()==payload.length,"Complete large segment");
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                file.writer().copy(file.size()-1,1,out);
                check(out.toByteArray()[0]==97,"Read final byte from disk");
            }
        }finally{live.close();}
    }
    public static void main(String[] args)throws Exception{
        largeObjects();
        rolling();fragmented();externalParts();splitRanges();
        mismatches();
        for(String mode:List.of("truncated","no-validator","ignored","changed","bad-range","weak","blocked","playlist-blocked"))
            transfer(mode);
        for(String bad:List.of("https://127.0.0.1/local","file:///tmp/a","//example.org/a.ts",
                "http://fixture.bilivideo.com/a.ts","1.ts?access_key=invalid"))reject(SEG+bad);
        reject("#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n"+SEG+"x.ts");
        reject("#EXT-X-BYTERANGE:120@0\n"+SEG+"x.ts");
        reject("#EXT-X-MAP:URI=\"//example.org/init.mp4\"\n"+SEG+"x.ts");
        reject(SEG);
        System.out.println("PASS live HLS rolling TS, fMP4, backup route, URL isolation and unsupported content");
    }
}
