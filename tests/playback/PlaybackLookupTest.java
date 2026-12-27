package dev.qingying.viewer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import okhttp3.Request;

/** Real HTTP reads over loopback, with synthetic data and no account or remote server. */
public final class PlaybackLookupTest {
    private static final OkHttpClient main=new OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .retryOnConnectionFailure(false).followRedirects(false).build();
    private static final OkHttpClient backup=main.newBuilder().connectionPool(new ConnectionPool()).build();
    private static final ExecutorService workers=Executors.newCachedThreadPool();
    private static final CountDownLatch release=new CountDownLatch(1);
    private static String base;
    private static int checks;
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);checks++;}
    private static long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}
    private static void serve(HttpExchange x)throws IOException{
        try(x){
            String test=x.getRequestURI().getPath().substring(1);
            if(test.equals("stall")){release.await(20,TimeUnit.SECONDS);return;}
            if(test.equals("drop"))return;
            if(test.equals("partial")){
                x.sendResponseHeaders(200,4096);
                x.getResponseBody().write(new byte[1024]);x.getResponseBody().flush();
                return;
            }
            if(test.equals("slow")||test.equals("trickle")||test.equals("midway")){
                x.sendResponseHeaders(200,0);
                // 30,000 bytes every 100 ms on average, with alternating gaps.
                byte[] data=new byte[test.equals("trickle")?8:30000];
                for(int i=0;i<(test.equals("trickle")?300:10);i++){
                    x.getResponseBody().write(data);x.getResponseBody().flush();
                    if(test.equals("midway")){release.await(20,TimeUnit.SECONDS);return;}
                    Thread.sleep(test.equals("trickle")?55:i%2==0?160:40);
                }
                return;
            }
            if(test.equals("late"))Thread.sleep(400);
            if(test.equals("later"))Thread.sleep(1100);
            x.sendResponseHeaders(test.equals("deny")?403:200,test.length());
            x.getResponseBody().write(test.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
    }
    private static final class Run {
        final AtomicInteger sent=new AtomicInteger();
        final CountDownLatch launched=new CountDownLatch(1);
        volatile Call first,second;
        final PlaybackLookup lookup;
        Run(int idle,int empty,int total){
            lookup=new PlaybackLookup(req->{
                first=main.newCall(req);launched.countDown();return first;
            },req->second=backup.newCall(req),idle,empty,total);
        }
        Run(){this(250,900,2200);}
        int read(String initial,String alternate)throws IOException{
            return lookup.get(()->{
                boolean retry=sent.incrementAndGet()>1;
                if(retry&&alternate.equals("signedOut"))throw new IOException("session changed");
                return new Request.Builder().url(base+(retry?alternate:initial)).build();
            },(code,stream)->{
                if(code!=200)throw new IOException("HTTP "+code);
                int n,count=0;
                byte[] bytes=new byte[8192];
                while((n=stream.read(bytes,0,bytes.length))!=-1)count+=n;
                return count;
            });
        }
    }
    private static long timeout(Run run,String path)throws Exception{
        long start=now();
        try{run.read(path,path);throw new AssertionError("missing deadline for "+path);}
        catch(SocketTimeoutException expected){return now()-start;}
    }
    private static void exercise()throws Exception{
        Run fast=new Run();
        check(fast.read("ok","backup")==2&&fast.sent.get()==1,"fast reply duplicated");
        Run hung=new Run(PlaybackLookup.QUIET_MS,PlaybackLookup.NO_DATA_MS,PlaybackLookup.TOTAL_MS);
        Run trickle=new Run(PlaybackLookup.QUIET_MS,PlaybackLookup.NO_DATA_MS,PlaybackLookup.TOTAL_MS);
        Future<Long> silentTime=workers.submit(()->timeout(hung,"stall"));
        Future<Long> partialTime=workers.submit(()->timeout(trickle,"trickle"));
        Run paced=new Run(320,650,2400);
        long then=now();
        check(paced.read("slow","backup")==300000&&paced.sent.get()==1,"continuous progress lost");
        System.out.println("Paced response: 300000 bytes in "+(now()-then)+" ms, 1 request");

        Run stall=new Run(PlaybackLookup.QUIET_MS,PlaybackLookup.NO_DATA_MS,PlaybackLookup.TOTAL_MS);
        then=now();
        check(stall.read("stall","backup")==6,"alternate did not win");
        long elapsed=now()-then;
        check(elapsed>=PlaybackLookup.QUIET_MS-2&&elapsed<PlaybackLookup.NO_DATA_MS,"wrong idle timer");
        check(stall.sent.get()==2&&stall.first.isCanceled()&&!stall.second.isCanceled(),"wrong call canceled");
        System.out.println("Silent connection: replacement won in "+elapsed+" ms, 2 requests");
        // A subsequent tier lookup for the same opening has no extra retry.
        try{stall.read("drop","drop");throw new AssertionError("dropped request succeeded");}
        catch(IOException expected){check(stall.sent.get()==3,"spare reused during fallback");}

        Run midway=new Run();
        check(midway.read("midway","backup")==6&&midway.first.isCanceled(),"stalled partial body won");
        Run late=new Run();
        check(late.read("late","later")==4&&late.sent.get()==2&&late.second.isCanceled(),"late first ignored");
        Run dropped=new Run(2000,3000,4000);
        then=now();
        check(dropped.read("drop","backup")==6&&now()-then<1900,"socket close should retry promptly");
        Run truncated=new Run();
        check(truncated.read("partial","backup")==6&&truncated.sent.get()==2,"partial body not recovered");
        Run denied=new Run();
        try{denied.read("deny","backup");throw new AssertionError("retried denial");}
        catch(IOException error){check(error.getMessage().equals("HTTP 403")&&denied.sent.get()==1,"HTTP rejection");}
        Run expired=new Run();
        try{expired.read("stall","signedOut");throw new AssertionError("retried after sign-out");}
        catch(IOException error){check(error.getMessage().equals("session changed")&&expired.second==null&&
            expired.first.isCanceled(),"session not rechecked");}
        long silent=silentTime.get(10,TimeUnit.SECONDS),partial=partialTime.get(7,TimeUnit.SECONDS);
        check(silent>=7999&&silent<9200,"deadlines accumulated");
        check(hung.sent.get()==2&&hung.first.isCanceled()&&hung.second.isCanceled(),"hung calls left running");
        check(partial>=11999&&partial<13200&&trickle.sent.get()==1,"trickle not bounded");
        System.out.println("No data: "+silent+" ms, incomplete stream with progress: "+partial+" ms");
        PlaybackLookup budget=new PlaybackLookup(main,backup,100,160,250);
        check(budget.keyWaitMillis()==160,"first key fetch bounded by no-data limit");
        Thread.sleep(175);
        check(budget.keyWaitMillis()<=75,"key fetch or signature refresh must share total deadline");
        Thread.sleep(80);
        check(budget.keyWaitMillis()<=0,"expired key lookup must not restart playback budget");
        Run stop=new Run();
        Future<Boolean> job=workers.submit(()->{
            try{stop.read("stall","backup");return false;}
            catch(InterruptedIOException canceled){return Thread.currentThread().isInterrupted();}
        });
        check(stop.launched.await(1,TimeUnit.SECONDS),"call not submitted");
        job.cancel(true);
        for(int i=0;i<100&&!stop.first.isCanceled();i++)Thread.sleep(10);
        check(stop.first.isCanceled()&&stop.sent.get()==1,"page cancellation leaked a lookup");
    }
    public static void main(String[] args)throws Exception{
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setExecutor(workers);server.createContext("/",PlaybackLookupTest::serve);server.start();
        base="http://127.0.0.1:"+server.getAddress().getPort()+"/";
        try{exercise();System.out.println("PASS "+checks+" playback lookup checks.");}
        finally{
            release.countDown();server.stop(0);workers.shutdownNow();
            main.dispatcher().executorService().shutdownNow();
            main.connectionPool().evictAll();backup.connectionPool().evictAll();
        }
    }
}
