package dev.qingying.viewer;

import java.io.*;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.*;

/** One opening on a playback worker. Even if the platform requires a second quality
 * lookup, these read-only requests share one spare and one overall deadline.
 * Media transfers never use this path. A cast renewal gets a deadline but no spare. */
final class PlaybackLookup {
    static final int QUIET_MS=2000,NO_DATA_MS=8000,TOTAL_MS=12000;
    private static final OkHttpClient PRIMARY=new OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(6,TimeUnit.SECONDS)
        // The shared deadline below owns the timeout and the error reported to the viewer.
        .callTimeout(TOTAL_MS+1000,TimeUnit.MILLISECONDS).build();
    // A stalled connection must not carry both attempts, even with HTTP/2.
    private static final OkHttpClient SPARE=PRIMARY.newBuilder().connectionPool(new ConnectionPool()).build();
    interface RequestSource { Request create()throws IOException; }
    interface Decode<T> { T read(int status,InputStream in)throws IOException; }
    private record Reply<T>(Call call,T value,IOException error){}
    private final Call.Factory primary,spare;
    private final int quietMs,noDataMs,totalMs;
    private boolean usedSpare;
    private long expires=Long.MIN_VALUE;
    PlaybackLookup(){this(PRIMARY,SPARE,QUIET_MS,NO_DATA_MS,TOTAL_MS);}
    static PlaybackLookup single(){
        PlaybackLookup lookup=new PlaybackLookup();
        lookup.usedSpare=true;
        return lookup;
    }
    static PlaybackLookup menu(){
        // Optional menu lookups share one short deadline and never start a spare request.
        PlaybackLookup lookup=new PlaybackLookup(PRIMARY,SPARE,QUIET_MS,2000,2500);
        lookup.usedSpare=true;
        return lookup;
    }
    PlaybackLookup(Call.Factory primary,Call.Factory spare,int quietMs,int noDataMs,int totalMs){
        this.primary=primary;this.spare=spare;
        this.quietMs=quietMs;this.noDataMs=noDataMs;this.totalMs=totalMs;
    }
    private static long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}
    // A cold WBI key lookup counts towards this opening's existing overall deadline.
    long keyWaitMillis(){
        long now=now();
        if(expires==Long.MIN_VALUE)expires=now+totalMs;
        return Math.min(noDataMs,expires-now);
    }
    private static boolean transientFailure(IOException e){
        return e instanceof SocketException||e instanceof SocketTimeoutException||
            e instanceof UnknownHostException||e instanceof EOFException||e.getCause() instanceof EOFException;
    }
    <T> T get(RequestSource source,Decode<T> decode)throws IOException{
        BlockingQueue<Reply<T>> replies=new ArrayBlockingQueue<>(2);
        AtomicLong progress=new AtomicLong(Long.MIN_VALUE);
        Callback callback=new Callback(){
            @Override public void onFailure(Call call,IOException failure){replies.offer(new Reply<>(call,null,failure));}
            @Override public void onResponse(Call call,Response response){
                T value;
                try(response){
                    if(response.body()==null)throw new EOFException();
                    InputStream stream=new FilterInputStream(response.body().byteStream()){
                        @Override public int read()throws IOException{
                            int b=in.read();if(b>=0)progress.set(now());return b;
                        }
                        @Override public int read(byte[] bytes,int off,int len)throws IOException{
                            int n=in.read(bytes,off,len);if(n>0)progress.set(now());return n;
                        }
                    };
                    value=decode.read(response.code(),stream);
                }catch(ProtocolException truncated){
                    // OkHttp reports a short Content-Length body as a protocol error after
                    // headers. Never treat a rejected HTTP status or a bad handshake this way.
                    EOFException eof=new EOFException();
                    eof.initCause(truncated);onFailure(call,eof);return;
                }catch(IOException error){onFailure(call,error);return;}
                catch(RuntimeException error){onFailure(call,new IOException("Invalid playurl response",error));return;}
                replies.offer(new Reply<>(call,value,null));
            }
        };
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        long start=now();
        if(expires==Long.MIN_VALUE)expires=start+totalMs;
        if(start>=expires)throw new SocketTimeoutException();
        Call first=primary.newCall(source.create()),second=null,winner=null;
        try{
            first.enqueue(callback);
            int pending=1;
            for(;;){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                long time=now(),last=progress.get();
                long deadline=last==Long.MIN_VALUE?Math.min(expires,start+noDataMs):expires;
                if(time>=deadline)throw new SocketTimeoutException();
                if(!usedSpare&&replies.isEmpty()&&(pending==0||time-Math.max(start,last)>=quietMs)){
                    usedSpare=true;
                    second=spare.newCall(source.create());second.enqueue(callback);pending++;
                }
                long wake=usedSpare?deadline:Math.min(deadline,Math.max(start,last)+quietMs);
                Reply<T> reply=replies.poll(wake-time,TimeUnit.MILLISECONDS);
                if(reply==null)continue;
                pending--;
                if(reply.error==null){winner=reply.call;return reply.value;}
                IOException e=reply.error;
                // Authorization, API status, certificate and parsing failures are terminal.
                if(!transientFailure(e)||pending==0&&usedSpare)throw e;
            }
        }catch(InterruptedException stop){
            Thread.currentThread().interrupt();throw new InterruptedIOException();
        }finally{
            if(first!=winner)first.cancel();
            if(second!=null&&second!=winner)second.cancel();
        }
    }
}
