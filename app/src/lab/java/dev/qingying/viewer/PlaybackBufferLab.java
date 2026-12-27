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
        adaptive();
        System.out.println("PASS adaptive VOD targets 16/30/45 s, resume 2/4/6 s, speed, timeout and reset");
        probes();
        System.out.println("PASS DASH probe offsets, bad audio and cancellation");
        decoders();
        liveSegment();
        System.out.println("PASS live segment recovery with a different signed playlist");
    }
    private static void decoders()throws Exception{
        org.json.JSONArray video=new org.json.JSONArray();
        for(String codec:new String[]{"av01.0.08M.08","hev1.1.6.L120","avc1.640028"}){
            video.put(new org.json.JSONObject().put("id",80).put("codecs",codec).put("width",1920)
                .put("height",1080).put("baseUrl","https://fixture.bilivideo.com/"+codec+".m4s"));
        }
        Streams s=Streams.parseTracks(new org.json.JSONObject().put("dash",new org.json.JSONObject().put("video",video)),false,1);
        s.from(Streams.Origin.VIDEO);
        java.util.Set<String> failed=new java.util.HashSet<>();
        java.util.List<String> codecs=new java.util.ArrayList<>();
        for(Streams.Track t=s.decoderChoice(80,failed,false,x->true);t!=null;t=s.decoderChoice(80,failed,false,x->true)){
            if(!failed.add(t.decoderKey())||t.id!=80)throw new AssertionError("Repeated codec or changed quality");
            s.videos.put(80,t);
            if(!s.lookupInfo(80).equals("实际接口    WBI\n/x/player/wbi/playurl\n回落顺序    未回落"))
                throw new AssertionError("Lookup changed after decoder selection");
            codecs.add(t.family());
        }
        java.util.List<String> expected=new java.util.ArrayList<>(java.util.Arrays.asList("av1","hevc","avc"));
        expected.retainAll(codecs);
        if(!codecs.contains("avc")||!expected.equals(codecs))throw new AssertionError("Unexpected decoder order "+codecs);
        System.out.println("PASS device decoder selection at 1080p "+codecs);
        if(android.os.Build.VERSION.SDK_INT>=29)hardwareCapabilities();
    }
    private static void hardwareCapabilities(){
        android.media.MediaCodecList list=new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
        for(android.media.MediaCodecInfo codec:list.getCodecInfos()){
            if(codec.isAlias()||codec.isEncoder()||!codec.isHardwareAccelerated())continue;
            for(String mime:codec.getSupportedTypes()){
                if(!mime.equals("video/avc")&&!mime.equals("video/hevc")&&!mime.equals("video/av01"))continue;
                android.media.MediaCodecInfo.VideoCapabilities video=codec.getCapabilitiesForType(mime).getVideoCapabilities();
                if(video!=null)System.out.println("HW "+codec.getName()+" 1080p60="+video.areSizeAndRateSupported(1920,1080,60)
                    +" 2160p60="+video.areSizeAndRateSupported(3840,2160,60));
            }
        }
    }
    private static void liveSegment()throws Exception{
        String primary="https://fixture.bilivideo.com/stream.m3u8",backup="https://spare.bilivideo.com/stream.m3u8";
        AtomicInteger calls=new AtomicInteger();
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{
            calls.incrementAndGet();
            Request r=chain.request();boolean spare=r.url().host().startsWith("spare.");
            Response.Builder response=new Response.Builder().request(r).message("test").protocol(Protocol.HTTP_1_1).code(200);
            if(r.url().encodedPath().endsWith("m3u8")){
                String playlist="#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:45\n#EXTINF:4,\n45.ts?route="+(spare?"b":"a")+"\n";
                return response.body(ResponseBody.create(null,playlist)).build();
            }
            response.header("ETag","\"same\"");
            if(!spare)return response.body(ResponseBody.create(null,16,new okio.Buffer().writeUtf8("abcdefgh"))).build();
            if(!"route=b".equals(r.url().encodedQuery())||!"bytes=8-15".equals(r.header("Range")))throw new AssertionError("Bad live resume");
            return response.code(206).header("Content-Range","bytes 8-15/16").body(ResponseBody.create(null,"ijklmnop")).build();
        }).build();
        PlaybackRoutes routes=new PlaybackRoutes();
        CastLive stream=new CastLive(java.util.Arrays.asList(primary,backup),client,new Headers.Builder().build(),routes);
        try{
            stream.prepare();
            CastRelay.File file=stream.get("l1.ts");
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            file.writer().copy(0,file.size(),out);
            if(!"abcdefghijklmnop".equals(out.toString("UTF-8"))||routes.allows(primary)||calls.get()!=4)
                throw new AssertionError("Inconsistent live bytes or winner");
        }finally{stream.close();}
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
    private static void adaptive(){
        PlaybackBuffer b=new PlaybackBuffer();
        DefaultLoadControl c=NativePlayer.loadControl(false,false,b);
        SinglePeriodTimeline timeline=new SinglePeriodTimeline(120_000_000L,true,false,false,null,
            MediaItem.fromUri("https://example.invalid/adaptive.mp4"));
        MediaSource.MediaPeriodId period=new MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0));
        PlayerId id=new PlayerId("adaptive");
        c.onPrepared(id);
        try{
            for(int i=0;i<4;i++){
                if(i==1||i==2){
                    b.sample(i*5000,100_000,400,4_000_000,1,true);
                    b.rebuffer(i*5000+300);
                }else if(i==3)b.reset();
                int forward=new int[]{16_000,30_000,45_000,16_000}[i];
                int resume=new int[]{2000,4000,6000,2000}[i];
                for(int speed:new int[]{1,2}){
                    for(int ms:new int[]{1000*speed-1,1000*speed,2000*speed,3000*speed,resume*speed-1,resume*speed,forward-1,forward}){
                        long now=android.os.SystemClock.elapsedRealtime();
                        var start=new LoadControl.Parameters(id,timeline,period,0,ms*1000L,speed,true,false,C.TIME_UNSET,C.TIME_UNSET);
                        var stall=new LoadControl.Parameters(id,timeline,period,0,ms*1000L,speed,true,true,C.TIME_UNSET,now);
                        var late=new LoadControl.Parameters(id,timeline,period,0,ms*1000L,speed,true,true,C.TIME_UNSET,now-12_001);
                        if(c.shouldContinueLoading(start)!=(ms<forward)||c.shouldStartPlayback(start)!=(ms>=1000*speed)
                                ||c.shouldStartPlayback(stall)!=(ms>=resume*speed)||c.shouldStartPlayback(late)!=(ms>=2000*speed))
                            throw new AssertionError("buffer "+i+" at "+ms+" ms, "+speed+"x");
                    }
                }
            }
        }finally{c.onReleased(id);}
    }
    private static void check(String uri,boolean live,int forward,int start,int resume){
        DefaultLoadControl control=NativePlayer.loadControl(live,!uri.startsWith("https:"),new PlaybackBuffer());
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
