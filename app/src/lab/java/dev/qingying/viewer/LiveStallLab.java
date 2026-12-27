package dev.qingying.viewer;

import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okio.*;

/** Offline FLV/HLS transport for the real player. Use tests/live_stall.py on the lab emulator. */
final class LiveStallLab {
    private enum Case { NO_DATA, NO_KEY, FIRST_FRAME, REJECTED, HLS, SLOW, PAUSE, MID, RENEW, EXHAUST, DEAD_SEGMENT, STICKY }
    private final Lab lab;
    private final MainActivity a;
    private VideoPage page;
    private byte[] flv,segment;
    private static final String ORIGIN="https://fixture.bilivideo.com/";
    LiveStallLab(Lab lab){this.lab=lab;a=lab.a;}
    private byte[] fixture(String name)throws IOException{
        try(InputStream input=new FileInputStream(new File(a.getDataDir(),name))){
            Buffer b=new Buffer();b.readFrom(input);return b.readByteArray();
        }
    }
    void run(){
        lab.check("dev.qingying.viewer.lab".equals(a.getPackageName()),"Offline package only");
        try{
            LivePlaylistLab.verify();
            flv=fixture("sample.flv");segment=fixture("sample.ts");
        }catch(Exception e){throw new AssertionError(e);}
        Clip clip=new Clip();clip.kind="live";clip.aid=42;clip.title="离线直播线路测试";
        page=new VideoPage(a,clip);page.player.release();
        new Run(Case.NO_DATA).begin();
    }
    private final class Run {
        final Case test;
        final AtomicInteger lookups=new AtomicInteger(),playlists=new AtomicInteger(),chunks=new AtomicInteger();
        NativePlayer p;
        long start;
        volatile boolean alternate;
        volatile long probeAt;
        volatile boolean blindSwitch;
        volatile boolean returned,freshData;
        boolean rendered;
        Run(Case test){this.test=test;}
        boolean direct(){return test==Case.NO_DATA||test==Case.NO_KEY||test==Case.FIRST_FRAME||test==Case.REJECTED;}
        Streams room(boolean fresh){
            Streams room=new Streams();room.live=true;room.roomId=42;room.advertised.add(400);
            Streams.Track video=new Streams.Track(400,0,"hls");
            if(direct())room.liveDirect.put(400,ORIGIN+"stream.flv");
            if(fresh&&test==Case.STICKY){
                video.urls.add(ORIGIN+"first/stream.m3u8?renewed=1");video.urls.add(ORIGIN+"fresh/stream.m3u8");
            }else{
                video.urls.add(ORIGIN+(fresh?"fresh":"first")+"/stream.m3u8");
                if(!direct()&&test!=Case.RENEW&&test!=Case.EXHAUST)video.urls.add(ORIGIN+"backup/stream.m3u8");
            }
            room.videos.put(400,video);return room;
        }
        Response serve(Request request){
            String path=request.url().encodedPath();
            boolean other=path.startsWith("/backup/")||path.startsWith("/fresh/");
            boolean playlist=path.endsWith(".m3u8"),isFlv=path.endsWith(".flv");
            boolean probe=request.header("Range")!=null&&!request.header("Range").endsWith("-");
            if(test==Case.STICKY&&path.startsWith("/first/")&&lookups.get()>0)returned=true;
            if(path.startsWith("/fresh/")&&!playlist&&!probe)freshData=true;
            if(probe&&!playlist)probeAt=SystemClock.elapsedRealtime();
            if(other&&!playlist&&!probe){
                alternate=true;
                if(test==Case.DEAD_SEGMENT&&path.startsWith("/backup/"))blindSwitch=true;
            }
            byte[] content;
            int limit=Integer.MAX_VALUE;
            if(playlist){
                // Keep adding playlist entries even when every media read is stuck.
                int size=other||direct()?12:5+playlists.getAndIncrement();
                StringBuilder list=new StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n");
                for(int i=0;i<size;i++){
                    if(i>0)list.append("#EXT-X-DISCONTINUITY\n");
                    list.append("#EXTINF:1.0,\n").append(i).append(".ts\n");
                }
                content=list.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }else if(isFlv&&test==Case.REJECTED){
                content=new byte[0];
            }else if(isFlv){
                content=flv;limit=test==Case.NO_DATA?0:test==Case.NO_KEY?100:flv.length-100;
            }else{
                content=segment;
                if(!direct()&&test!=Case.SLOW&&(!other||test==Case.EXHAUST)
                        &&(test!=Case.MID||chunks.getAndIncrement()>0))limit=0;
                if(test==Case.DEAD_SEGMENT&&path.startsWith("/backup/"))limit=0;
            }
            int stop=limit;
            Source body=new ForwardingSource(new Buffer().write(content)){
                int sent;
                @Override public long read(Buffer sink,long count)throws IOException{
                    try{
                        if(sent>=stop){Thread.sleep(16000);throw new IOException("Synthetic outage");}
                        if(test==Case.SLOW&&!playlist&&!other){Thread.sleep(550);count=Math.min(count,1400);}
                    }catch(InterruptedException e){throw new InterruptedIOException();}
                    long n=super.read(sink,Math.min(count,stop-sent));if(n>0)sent+=n;return n;
                }
            };
            String mime=playlist?"application/vnd.apple.mpegurl":isFlv?"video/x-flv":"video/mp2t";
            boolean denied=isFlv&&test==Case.REJECTED||
                test==Case.STICKY&&playlist&&!other&&lookups.get()==0;
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(denied?403:200).message(denied?"Forbidden":"OK")
                .header("Content-Length",""+content.length)
                .body(ResponseBody.create(MediaType.get(mime),content.length,Okio.buffer(body))).build();
        }
        void begin(){
            OkHttpClient http=new OkHttpClient.Builder().addInterceptor(chain->serve(chain.request())).build();
            p=new NativePlayer(page,http,(room,qn)->{
                if(room!=42||qn!=400||lookups.incrementAndGet()>1)throw new IOException("Wrong live renewal");
                return room(true);
            });
            a.root.addView(p,Ui.box(Ui.M,Ui.dp(190)));
            p.engine.addListener(new Player.Listener(){
                @Override public void onRenderedFirstFrame(){rendered=true;}
            });
            p.live=true;p.media=room(false);p.identity=Session.active;p.selected=p.target=400;
            p.resume();start=SystemClock.elapsedRealtime();p.switchSource(0,true);
            if(test==Case.STICKY)lab.await(()->p.engine.isPlaying(),()->{
                lab.check(p.mirror==1&&alternate,"Backup playlist did not win");
                p.engine.stop();
                p.onPlayerError(new PlaybackException("offline",null,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));
                lab.await(()->freshData&&p.engine.isPlaying(),()->{
                    lab.check(!returned&&p.mirror==1&&lookups.get()==1,"Live renewal returned to previous CDN");done();
                });
            });
            else if(test==Case.MID)lab.await(()->p.engine.isPlaying(),()->
                lab.await(()->p.engine.getPlaybackState()==Player.STATE_BUFFERING,()->{
                    start=SystemClock.elapsedRealtime();untilPlaying(3000);
                }));
            else if(test==Case.PAUSE){
                p.play(false);
                lab.main.postDelayed(()->{
                    lab.check(p.mirror==0&&!alternate,"Switched during pause");
                    start=SystemClock.elapsedRealtime();p.play(true);untilPlaying(3000);
                },3300);
            }else if(test==Case.EXHAUST)lab.await(()->p.alert.getVisibility()==View.VISIBLE,()->{
                lab.check(lookups.get()==1&&!p.waiting&&p.busy.getVisibility()!=View.VISIBLE,"Unbounded retry");done();
            });
            else if(test==Case.FIRST_FRAME)lab.await(()->rendered,()->{
                lab.check(elapsed()<2000&&!p.engine.isPlaying(),"Need first frame without playback at "+elapsed());untilPlaying(3000);
            });
            else untilPlaying(test==Case.REJECTED?0:test==Case.NO_DATA?1500:test==Case.NO_KEY?4500:test==Case.DEAD_SEGMENT?6000:3000);
        }
        long elapsed(){return SystemClock.elapsedRealtime()-start;}
        void untilPlaying(int timeout){
            lab.await(()->p.engine.isPlaying()&&(test!=Case.MID||alternate),()->{
                lab.check(p.selected==400&&elapsed()>=timeout-120,"Wrong quality or early failover "+test+" "+elapsed());
                lab.check(lookups.get()==(test==Case.RENEW||test==Case.DEAD_SEGMENT?1:0),"Unexpected room lookup");
                if(test==Case.MID)lab.check(probeAt-start<700&&probeAt-start>=-180,"Late live probe");
                if(test==Case.DEAD_SEGMENT)lab.check(!blindSwitch&&probeAt!=0,"Playlist alone accepted as healthy");
                if(test==Case.SLOW)lab.check(!alternate&&p.mirror==0,"Slow HLS moved");
                else{
                    lab.check(elapsed()<timeout+2300,"Late recovery "+test);
                    lab.check(p.engine.getCurrentPosition()>6500,"Did not start in fresh live window");
                    if(!direct())lab.check(alternate&&playlists.get()>1,"Missing HLS fallback or manifest reload");
                }
                done();
            });
        }
        void done(){
            lab.check(p.chrome.toast.length()==0,"Automatic live recovery displayed a notice");
            Log.i("QYLiveStall",test+" elapsedMs="+elapsed()+" posMs="+p.engine.getCurrentPosition()+
                " mirror="+p.mirror+" lookups="+lookups+" playlists="+playlists+" probeMs="+(probeAt==0?-1:probeAt-start));
            p.release();a.root.removeView(p);
            int next=test.ordinal()+1;
            if(next<Case.values().length)new Run(Case.values()[next]).begin();
            else{page.close();Log.i("QYLiveStall","PASS "+lab.assertions+" checks");a.finish();}
        }
    }
}
