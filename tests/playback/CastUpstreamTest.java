package dev.qingying.viewer;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import okhttp3.*;

public final class CastUpstreamTest {
    static final AtomicInteger primary=new AtomicInteger(),secondary=new AtomicInteger(),probes=new AtomicInteger();
    static final byte[] media=new byte[1_200_000];
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static long now(){return System.nanoTime()/1_000_000;}
    static void run(String mode,String prefix,OkHttpClient client)throws Exception{
        primary.set(0);secondary.set(0);probes.set(0);
        String first=prefix+mode,spare=prefix+"spare";
        boolean slow=mode.equals("slow"),blocked=mode.equals("blocked");
        int length=slow?media.length:90000;
        PlaybackRoutes seen=new PlaybackRoutes();
        CastUpstream src=new CastUpstream(client,Headers.of(),List.of(first,spare),List.of(first),seen,new PlaybackRoutes(),
            (url,offset)->{
                check(offset>0&&url.equals(spare),"Probe missing position");
                probes.incrementAndGet();
                return new PlaybackStall.Probe(){
                    public boolean verified(){return true;}
                    public boolean finished(){return true;}
                    public void cancel(){}
                };
            });
        try{
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            long start=now();src.copy(true,0,length,data);long elapsed=now()-start;
            check(Arrays.equals(Arrays.copyOf(media,length),data.toByteArray()),"Missing or replayed bytes");
            System.out.println(mode+" "+length+" bytes, "+elapsed+" ms, "+probes+" probe(s), "+secondary+" backup request(s)");
            if(slow){
                check(elapsed>4000&&secondary.get()==0&&probes.get()>0,"Weak network caused a switch");return;
            }
            if(blocked)check(elapsed>=2900&&elapsed<5500&&probes.get()>0,"Stall did not use verified route");
            check(primary.get()==1&&secondary.get()==1&&!seen.allows(first),"Expected one replacement");
            src.copy(true,300,1000,new ByteArrayOutputStream());
            check(primary.get()==1&&secondary.get()==2,"Retired route selected again");
        }finally{src.close();}
    }
    private static void muxed(String url,OkHttpClient client)throws Exception{
        CastUpstream source=new CastUpstream(client,Headers.of(),List.of(url+"spare"),List.of(),
            new PlaybackRoutes(),new PlaybackRoutes(),(s,n)->null);
        InetAddress local=InetAddress.getByName("127.0.0.1");
        try(CastRelay relay=new CastRelay(local,local,source.mp4(),()->true)){
            check(relay.start()&&relay.url().endsWith("/stream.mp4"),"Expected LAN MP4");
            check("video/mp4".equals(relay.mime()),"MP4 MIME");
            Request req=new Request.Builder().url(relay.url()).header("Range","bytes=300-32999").build();
            try(Response r=client.newCall(req).execute()){
                check(r.code()==206&&("bytes 300-32999/"+media.length).equals(r.header("Content-Range")),"MP4 range");
                check(Arrays.equals(Arrays.copyOfRange(media,300,33000),r.body().bytes()),"MP4 seek changes position");
            }
            check(relay.streaming()&&!relay.failed(),"MP4 activity");
        }
        System.out.println("PASS single-file MP4 relay and seek");
    }
    static void originRanges(String prefix,OkHttpClient client)throws Exception{
        for(String mode:List.of("short","whole")){
            CastUpstream src=new CastUpstream(client,Headers.of(),List.of(prefix+mode),List.of(),
                new PlaybackRoutes(),new PlaybackRoutes(),(url,at)->null);
            try{
                CastRelay.Resource mp4=src.mp4();mp4.prepare();
                CastRelay.File file=mp4.get("stream.mp4");
                check(file.size()==media.length,"Correct complete MP4 length");
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                file.writer().copy(2732,64000,bytes);
                check(Arrays.equals(bytes.toByteArray(),Arrays.copyOfRange(media,2732,66732)),"Whole or clipped range mismatch");
            }finally{src.close();}
        }
        System.out.println("PASS bounded MP4 reads for full and clipped CDN responses");
    }
    public static void main(String[] args)throws Exception{
        new Random(7).nextBytes(media);
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        ExecutorService handlers=Executors.newCachedThreadPool();
        server.setExecutor(handlers);
        server.createContext("/",e->{
            String name=e.getRequestURI().getPath().substring(1);
            boolean spare=name.equals("spare");
            (spare?secondary:primary).incrementAndGet();
            try{
                String[] s=e.getRequestHeaders().getFirst("Range").substring(6).split("-");
                int a=Integer.parseInt(s[0]),b=Integer.parseInt(s[1]);
                if(name.equals("whole")){
                    e.sendResponseHeaders(200,media.length);e.getResponseBody().write(media);return;
                }
                if(name.equals("short"))b=Math.min(b,a+10000);
                e.getResponseHeaders().set("Content-Range","bytes "+a+"-"+b+"/"+media.length);
                e.sendResponseHeaders(206,b-a+1);
                OutputStream out=e.getResponseBody();
                for(int i=a;i<=b;i+=30000){
                    out.write(media,i,Math.min(30000,b+1-i));out.flush();
                    if(spare||name.equals("short"))continue;
                    if(name.equals("truncated"))break;
                    if(name.equals("blocked"))Thread.sleep(9000);
                    else Thread.sleep(i==300000?1250:100);
                }
            }catch(InterruptedException stop){Thread.currentThread().interrupt();}
            catch(IOException cancelled){}
            finally{e.close();}
        });
        server.start();
        OkHttpClient client=new OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).retryOnConnectionFailure(false).build();
        try{
            String url="http://127.0.0.1:"+server.getAddress().getPort()+"/";
            muxed(url,client);
            originRanges(url,client);
            for(String mode:List.of("slow","blocked","truncated"))run(mode,url,client);
            System.out.println("PASS HLS paced, interrupted and truncated byte transfers");
        }finally{server.stop(0);handlers.shutdownNow();client.connectionPool().evictAll();}
    }
}
