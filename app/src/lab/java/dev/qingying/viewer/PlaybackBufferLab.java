package dev.qingying.viewer;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;

/** Exercise Media3's decisions on Android without opening any network or local media. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlaybackBufferLab {
    public static void main(String[] args)throws Exception{
        check("https://example.invalid/video",false,16000,1000,2000);
        check("https://example.invalid/live",true,50000,350,2000);
        check("file:///offline.mp4",false,50000,1000,1000);
        check("content://local/video",false,50000,1000,1000);
        System.out.println("PASS Media3 buffer boundaries");
        probes();
        System.out.println("PASS DASH probe offsets, bad audio and cancellation");
    }
    private static void probes()throws Exception{
        String root="https://fixture.invalid/";
        AtomicInteger calls=new AtomicInteger();
        CountDownLatch blocked=new CountDownLatch(1),stopped=new CountDownLatch(1);
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{
            calls.incrementAndGet();
            Request req=chain.request();
            String path=req.url().encodedPath();
            if(path.equals("/wait")){
                blocked.countDown();
                try{Thread.sleep(5000);}catch(InterruptedException ignored){}finally{stopped.countDown();}
            }
            String range=path.equals("/video")?"9000-13095":"3000-7095";
            if(!("bytes="+range).equals(req.header("Range")))throw new AssertionError("Wrong sample range");
            return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(206).message("partial")
                .header("Content-Range","bytes "+range+"/90000")
                .body(ResponseBody.create(MediaType.get(path.equals("/error")?"text/html":"application/octet-stream"),new byte[4096])).build();
        }).build();
        Headers headers=new Headers.Builder().build();
        for(String path:new String[]{"audio","error"}){
            PlaybackProbe probe=new PlaybackProbe(client,headers,1,false,root+"video",9000,root+path,3000);
            while(!probe.finished())Thread.sleep(10);
            if(probe.verified()!=path.equals("audio"))throw new AssertionError("DASH pair "+path);
            probe.cancel();
        }
        PlaybackProbe pending=new PlaybackProbe(client,headers,1,false,null,0,root+"wait",3000);
        if(!blocked.await(2,TimeUnit.SECONDS))throw new AssertionError("No background read");
        pending.cancel();
        if(!stopped.await(1,TimeUnit.SECONDS)||pending.verified()||calls.get()!=5)throw new AssertionError("Canceled probe reused");
    }
    private static void check(String uri,boolean live,int forward,int start,int resume){
        DefaultLoadControl control=NativePlayer.loadControl(live);
        SinglePeriodTimeline timeline=new SinglePeriodTimeline(120_000_000L,true,false,false,null,MediaItem.fromUri(uri));
        MediaSource.MediaPeriodId period=new MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0));
        PlayerId id=new PlayerId("buffer");
        control.onPrepared(id);
        try{
            for(int ms:new int[]{0,start-1,start,resume-1,resume,forward-1,forward}){
                LoadControl.Parameters normal=new LoadControl.Parameters(id,timeline,period,0,ms*1000L,1f,true,false,C.TIME_UNSET,C.TIME_UNSET);
                LoadControl.Parameters stalled=new LoadControl.Parameters(id,timeline,period,0,ms*1000L,1f,true,true,C.TIME_UNSET,C.TIME_UNSET);
                if(control.shouldContinueLoading(normal)!=(ms<forward)
                        ||control.shouldStartPlayback(normal)!=(ms>=start)
                        ||control.shouldStartPlayback(stalled)!=(ms>=resume))
                    throw new AssertionError(uri+" at "+ms+" ms");
            }
        }finally{control.onReleased(id);}
    }
}
