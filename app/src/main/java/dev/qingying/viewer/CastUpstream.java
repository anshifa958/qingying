package dev.qingying.viewer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;

/** Only the phone sees the platform URLs. Never forward TV headers or account state. */
final class CastUpstream implements CastRelay.Source {
    interface Prober { PlaybackStall.Probe test(String url,long offset); }
    private final Prober prober;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(r->{
        Thread thread=new Thread(r,"cast-monitor");thread.setDaemon(true);return thread;
    });
    private final Set<Call> calls=ConcurrentHashMap.newKeySet();
    private final Call.Factory client;
    private final Headers headers;
    private final List<String> video,audio;
    private final AtomicInteger picture=new AtomicInteger(),sound=new AtomicInteger();
    private volatile boolean closed;
    private final PlaybackRoutes retiredVideo,retiredAudio;
    CastUpstream(Call.Factory client,Headers headers,List<String> video,List<String> audio,
                 PlaybackRoutes retiredVideo,PlaybackRoutes retiredAudio,Prober prober){
        this.retiredVideo=retiredVideo;this.retiredAudio=retiredAudio;this.prober=prober;
        this.client=client;this.headers=headers;
        this.video=new ArrayList<>(video);this.audio=new ArrayList<>(audio);
    }
    private static long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}
    // Each TV request has its own byte clock. A blocked LAN write must not count as CDN silence.
    private final class Watch implements AutoCloseable,Runnable {
        final Call call;
        final List<String> urls;
        final PlaybackStall stall=new PlaybackStall();
        final ScheduledFuture<?> tick;
        PlaybackStall.Probe probe;
        volatile int next;
        private boolean reading=true,finished;
        private long lastCheck=-PlaybackStall.BOTH_SLOW_MS;
        Watch(Call call,List<String> urls,int route,long offset){
            this.call=call;this.urls=urls;next=route+1;
            stall.video.opening(offset);stall.restart(now(),0);
            tick=timer.scheduleWithFixedDelay(this,PlaybackStall.PROBE_AFTER_MS,150,TimeUnit.MILLISECONDS);
        }
        synchronized void arrived(int bytes){
            reading=false;stall.video.received(now(),bytes);
            if(probe!=null){probe.cancel();probe=null;}
        }
        synchronized void resume(){
            stall.restart(now(),0);reading=true;
        }
        public synchronized void run(){
            if(!reading||finished||closed)return;
            long t=now(),left=stall.remainingMs(t,0,false),idle=t-stall.activityAt();
            if(probe!=null&&probe.finished()&&!probe.verified()&&next+1<urls.size()){
                probe.cancel();probe=null;next++;lastCheck=t-PlaybackStall.BOTH_SLOW_MS;
            }
            if(probe==null&&next<urls.size()&&PlaybackStall.shouldProbe(idle,t-lastCheck,left)){
                probe=prober.test(urls.get(next),stall.video.offset());lastCheck=t;
            }
            switch(PlaybackStall.decide(left,idle,probe)){
                case WAIT:return;
                case RENEW:next=urls.size();break;
                case SWITCH:break;
            }
            finished=true;call.cancel();
        }
        public synchronized void close(){
            finished=true;tick.cancel(false);
            if(probe!=null)probe.cancel();
        }
    }
    // A muxed phone stream can be served as a single, seekable LAN MP4. Only fetch
    // one byte to learn the real length, then forward exactly the ranges the TV asks for.
    CastRelay.Resource mp4(){
        return new CastRelay.Resource(){
            private long size;
            public String entry(){return "stream.mp4";}
            public void prepare()throws IOException{
                for(int i=0;i<video.size()&&!closed;i++){
                    Call call=client.newCall(new Request.Builder().url(video.get(i)).headers(headers)
                        .header("Range","bytes=0-0").header("Accept-Encoding","identity").build());
                    calls.add(call);
                    try{
                        if(closed)throw new IOException();
                        try(Response r=call.execute()){
                            String range=r.header("Content-Range","");
                            if(r.code()!=206||!range.matches("bytes 0-0/[1-9][0-9]{0,14}"))continue;
                            size=Long.parseLong(range.substring(range.indexOf('/')+1));
                            picture.set(i);return;
                        }
                    }catch(IOException e){if(closed)throw e;}
                    finally{calls.remove(call);}
                }
                throw new IOException("No MP4 length");
            }
            public CastRelay.File get(String name){
                return entry().equals(name)?new CastRelay.File(size,true,"video/mp4",
                    (from,len,out)->copyRange(true,from,len,out)):null;
            }
            public void close(){CastUpstream.this.close();}
        };
    }
    public void copy(boolean isVideo,long offset,int length,OutputStream out)throws IOException{
        copyRange(isVideo,offset,length,out);
    }
    private void copyRange(boolean isVideo,long offset,long length,OutputStream out)throws IOException{
        List<String> urls=isVideo?video:audio;
        AtomicInteger selected=isVideo?picture:sound;
        long end=offset+length-1;
        byte[] buffer=new byte[32768];
        PlaybackRoutes retired=isVideo?retiredVideo:retiredAudio;
        for(int i=selected.get();i<urls.size()&&!closed;i=selected.get()){
            Request request=new Request.Builder().url(urls.get(i)).headers(headers)
                .header("Accept-Encoding","identity").header("Range","bytes="+offset+"-"+end).build();
            Call call=client.newCall(request);
            Watch watch=new Watch(call,urls,i,offset);
            calls.add(call);
            boolean sending=false;
            try(watch){
                if(closed)throw new IOException();
                try(Response reply=call.execute()){
                    String range=reply.header("Content-Range","");
                    if(reply.code()!=206||reply.body()==null||!range.startsWith("bytes "+offset+"-"+end+"/"))
                        throw new IOException("Invalid CDN range");
                    InputStream in=reply.body().byteStream();
                    while(offset<=end){
                        int read=in.read(buffer,0,(int)Math.min(buffer.length,end-offset+1));
                        if(read<0)throw new EOFException();
                        watch.arrived(read);sending=true;
                        out.write(buffer,0,read);
                        sending=false;
                        offset+=read;watch.resume();
                    }
                    return;
                }
            }catch(IOException failure){
                if(sending||closed||Thread.currentThread().isInterrupted())throw failure;
                if(offset>end)return;
                // Continue at the first missing byte of the same representation, never replay bytes.
                int next=watch.next;
                if(next>=urls.size())break;
                if(selected.compareAndSet(i,next)){
                    synchronized(retired){
                        for(int j=i;j<next;j++)retired.leave(urls.get(j),urls.get(next));
                    }
                }
            }finally{calls.remove(call);}
        }
        throw new CastRelay.UpstreamException();
    }
    public void close(){
        closed=true;timer.shutdownNow();
        for(Call call:calls)call.cancel();
    }
}
