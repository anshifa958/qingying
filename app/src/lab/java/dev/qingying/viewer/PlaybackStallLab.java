package dev.qingying.viewer;

import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import java.io.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import okio.*;

/** Offline Media3 exercise, launched in the lab app with --ez testStall true.
 * The interceptor serves only the bundled silent test pattern. No real CDN or account is involved. */
final class PlaybackStallLab {
    private final Lab lab;
    private final MainActivity a;
    private byte[] data;
    private NativePlayer p;
    private VideoPage page;
    private long start;
    private boolean rendered;
    private volatile boolean backup,fresh,mp4,third,returned;
    private volatile long probedAt;
    private volatile int probeOffset;
    private final AtomicInteger samples=new AtomicInteger();
    private volatile int requested;
    private final AtomicInteger lookups=new AtomicInteger();
    private CountDownLatch hold;
    private enum Case {
        START, SLOW, PAUSE_SEEK, PAUSED_ERROR, REBUFFER, PLAYING_SEEK,
        RENEW(1), RENEW_SEEK(1), EXHAUST(1), MISMATCH(2), LOOKUP_ERROR(1), RECOVERED(1), FRESH_BACKUP(1),
        PRIMARY_WINS, BOTH_SLOW, SKIP_BAD, STICKY(1);
        final int lookups;
        Case(){this(0);}
        Case(int lookups){this.lookups=lookups;}
    }
    PlaybackStallLab(Lab lab){this.lab=lab;a=lab.a;}
    void run(){
        lab.check("dev.qingying.viewer.lab".equals(a.getPackageName()),"Lab package required");
        try(InputStream stream=a.getResources().openRawResource(R.raw.testpattern_320x180)){
            Buffer buffer=new Buffer();buffer.readFrom(stream);data=buffer.readByteArray();
        }catch(IOException e){throw new AssertionError(e);}
        Clip clip=new Clip();clip.kind="local";clip.uri=LabVideos.BASE+"wide";clip.title="离线播放线路测试";
        page=new VideoPage(a,clip);page.player.release();
        // The fixture opens locally, but the player under test reads a simulated HTTPS stream.
        page.clip.kind="video";
        begin(Case.START);
    }
    private Response respond(Request req,Case test){
        boolean spare=req.url().encodedPath().equals("/backup");
        boolean replacement=req.url().encodedPath().equals("/fresh");
        String range=req.header("Range");
        int offset=range==null?0:Integer.parseInt(range.substring(6,range.indexOf('-')));
        boolean sample=range!=null&&!range.endsWith("-");
        boolean last=req.url().encodedPath().equals("/third");
        int length=sample?Math.min(data.length-offset,Integer.parseInt(range.substring(range.indexOf('-')+1))+1-offset):data.length-offset;
        if(sample){
            if(samples.incrementAndGet()==1){probedAt=SystemClock.elapsedRealtime();probeOffset=offset;}
            if(length>4096||!"identity".equals(req.header("Accept-Encoding"))||req.header("Cookie")!=null)
                throw new AssertionError("Unsafe or oversized media probe");
        }else{
            if(spare)backup=true;
            if(replacement)fresh=true;
            if(last)third=true;
            if(backup&&req.url().encodedPath().equals("/main"))returned=true;
        }
        boolean reject=sample&&spare&&test==Case.SKIP_BAD;
        Source bytes=new ForwardingSource(new Buffer().write(data,offset,length)){
            int at=offset;
            boolean resumed;
            @Override public long read(Buffer sink,long count)throws IOException{
                if(replacement?test==Case.EXHAUST||test==Case.FRESH_BACKUP:!spare&&!last||test==Case.RENEW||test==Case.BOTH_SLOW){
                    int limit=test==Case.REBUFFER||test==Case.PLAYING_SEEK||test==Case.RENEW_SEEK||test==Case.MISMATCH?42000:7300;
                    try{
                        if(test==Case.SLOW){Thread.sleep(700);count=Math.min(count,2048);}
                        else if(test==Case.RECOVERED){if(at==0)Thread.sleep(3500);}
                        else if(at>=limit&&!spare&&(test==Case.PRIMARY_WINS||test==Case.BOTH_SLOW)){
                            if(!resumed){Thread.sleep(test==Case.PRIMARY_WINS?1700:4100);resumed=true;}
                        }else if(at>=limit){Thread.sleep(15000);throw new IOException("stalled");}
                        else count=Math.min(count,limit-at);
                    }catch(InterruptedException e){throw new InterruptedIOException();}
                }
                long n=super.read(sink,count);if(n>0)at+=n;return n;
            }
        };
        Response.Builder response=new Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
            .code(range==null?200:206).message("OK").header("Content-Length",""+length);
        if(range!=null)response.header("Content-Range","bytes "+offset+"-"+(offset+length-1)+"/"+data.length);
        return response.body(ResponseBody.create(MediaType.get(reject?"text/html":"video/mp4"),length,Okio.buffer(bytes))).build();
    }
    private Streams renew(Case test,int quality,boolean progressive)throws Exception{
        requested=quality;mp4=progressive;
        int attempt=lookups.incrementAndGet();
        if(!hold.await(5,TimeUnit.SECONDS))throw new IOException("Lookup not released");
        if(test==Case.LOOKUP_ERROR||test==Case.RECOVERED)throw new Bili.Problem("测试地址失效");
        Streams result=new Streams();result.progressive=progressive;
        result.advertised.add(80);
        for(int q:new int[]{120,80,64}){
            if(test==Case.MISMATCH&&attempt==1&&q!=64)continue;
            Streams.Track v=new Streams.Track(q,96000,"avc1");
            if(test==Case.STICKY)v.urls.add("https://example.invalid/main?new=1");
            v.urls.add("https://example.invalid/fresh");
            if(test==Case.FRESH_BACKUP)v.urls.add("https://example.invalid/backup");
            result.videos.put(q,v);
        }
        return result;
    }
    private void begin(Case test){
        backup=rendered=fresh=mp4=third=returned=false;lookups.set(0);requested=probeOffset=0;probedAt=0;samples.set(0);
        hold=new CountDownLatch(test==Case.RENEW_SEEK||test==Case.RECOVERED?1:0);
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->respond(chain.request(),test)).build();
        p=new NativePlayer(page,client,Streams::loadRoom,(clip,quality,progressive)->renew(test,quality,progressive));
        a.root.addView(p,Ui.box(Ui.M,Ui.dp(190)));
        p.engine.addListener(new Player.Listener(){
            @Override public void onRenderedFirstFrame(){if(p.mirror==0)rendered=true;}
        });
        p.media=new Streams();p.identity=Session.active;p.selected=p.target=80;
        Streams.Track video=new Streams.Track(80,96000,"avc1");
        video.urls.add("https://example.invalid/main");
        if(test.lookups==0||test==Case.RENEW||test==Case.STICKY)video.urls.add("https://example.invalid/backup");
        if(test==Case.SKIP_BAD)video.urls.add("https://example.invalid/third");
        if(test==Case.RENEW)p.target=Quality.BEST;
        if(test==Case.MISMATCH)p.media.progressive=true;
        p.media.videos.put(80,video);p.rate=1.25f;
        p.resume();start=SystemClock.elapsedRealtime();p.switchSource(0,true);
        if(test==Case.START)awaitRecovery(test,3000,0);
        if(test==Case.SLOW)lab.await(()->p.engine.isPlaying(),()->{
            lab.check(!backup&&p.mirror==0&&elapsed()>3000,"Slow primary replaced while receiving bytes");
            done(test);
        });
        if(test==Case.PAUSE_SEEK)lab.await(()->rendered,()->{
            p.play(false);
            lab.main.postDelayed(()->{
                lab.check(!backup&&p.mirror==0,"Switched while paused");
                p.play(true);
                lab.main.postDelayed(()->{
                    lab.check(p.seek(2000)&&!backup,"Seek while buffering");start=SystemClock.elapsedRealtime();
                    awaitRecovery(test,3000,2000);
                },1700);
            },3400);
        });
        if(test==Case.PAUSED_ERROR)lab.await(()->rendered,()->{
            p.play(false);
            p.onPlayerError(new PlaybackException("offline timeout",null,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));
            lab.main.postDelayed(()->{
                lab.check(!backup&&p.mirror==0&&!p.engine.isPlaying(),"Error changed paused source");
                start=SystemClock.elapsedRealtime();p.play(true);
                awaitRecovery(test,0,0);
            },500);
        });
        if(test==Case.REBUFFER)lab.await(()->p.engine.isPlaying(),()->
            lab.await(()->p.engine.getPlaybackState()==Player.STATE_BUFFERING,()->{
                start=SystemClock.elapsedRealtime();
                long pos=p.engine.getCurrentPosition();
                lab.check(pos>2000,"Fixture didn't reach mid-playback");
                awaitRecovery(test,3000,pos);
            }));
        if(test==Case.PLAYING_SEEK)lab.await(()->p.engine.isPlaying()&&p.engine.getCurrentPosition()>250,()->{
            p.chrome.scrubbing=true;
            lab.await(()->p.engine.getPlaybackState()==Player.STATE_BUFFERING,()->
                lab.main.postDelayed(()->{
                    lab.check(!backup&&p.mirror==0,"Switched during active scrub");
                    p.chrome.scrubbing=false;
                    lab.check(p.seek(6000),"Forward seek to unbuffered position");
                    start=SystemClock.elapsedRealtime();awaitRecovery(test,3000,6000);
                },3300));
        });
        if(test==Case.RENEW)lab.await(()->fresh&&p.engine.isPlaying(),()->{
            lab.check(!backup&&samples.get()==1&&elapsed()>=5800&&elapsed()<8100,"Blind switch or premature renewal");
            lab.check(p.target==Quality.BEST&&p.mirror==0,"Renewal changed preference or used old mirror");
            done(test);
        });
        if(test==Case.RENEW_SEEK||test==Case.MISMATCH)lab.await(()->p.engine.isPlaying(),()->{
            p.target=120;start=SystemClock.elapsedRealtime();
            lab.check(p.seek(6000),"Seek before renewal");
            if(test==Case.MISMATCH){
                timeout();
                lab.await(()->p.alert.getVisibility()==View.VISIBLE,()->{
                    checkRetry();
                    lab.check(mp4&&!fresh&&p.selected==80,"720P or a menu item was accepted instead of 1080P");
                    p.alert.performClick();
                    lab.await(()->fresh&&p.engine.isPlaying(),()->{
                        lab.check(p.engine.getCurrentPosition()>=5900&&p.engine.getCurrentPosition()<6600,"Manual retry lost seek");
                        done(test);
                    });
                });
            }else lab.await(()->lookups.get()>0,()->{
                lab.check(elapsed()>=2900&&!backup,"Single route timeout");
                timeout(); // The old connection may also report an error during the lookup.
                p.play(false);lab.check(p.seek(5000),"Seek during lookup");hold.countDown();
                lab.await(()->fresh&&!p.waiting,()->{
                    lab.check(!p.engine.getPlayWhenReady(),"Lookup overrode pause");
                    p.play(true);
                    lab.await(()->p.engine.isPlaying(),()->{
                        lab.check(p.engine.getCurrentPosition()>=4900&&p.engine.getCurrentPosition()<5600,"Stale seek restored");
                        done(test);
                    });
                });
            });
        });
        if(test==Case.EXHAUST||test==Case.LOOKUP_ERROR){
            if(test==Case.LOOKUP_ERROR)timeout();
            lab.await(()->p.alert.getVisibility()==View.VISIBLE,()->{
                checkRetry();
                lab.check(test==Case.EXHAUST?fresh&&elapsed()>=5800&&elapsed()<8200:!fresh,"Unexpected final route");
                done(test);
            });
        }
        if(test==Case.RECOVERED)lab.await(()->p.engine.isPlaying()&&lookups.get()==1,()->{
            hold.countDown();
            lab.await(()->!p.waiting,()->{
                lab.check(!fresh&&p.engine.isPlaying()&&p.alert.getVisibility()!=View.VISIBLE,"Late error stopped working stream");
                timeout();
                lab.await(()->p.alert.getVisibility()==View.VISIBLE,()->{checkRetry();done(test);});
            });
        });
        if(test==Case.FRESH_BACKUP){
            timeout();
            lab.await(()->p.engine.isPlaying()&&backup,()->{
                lab.check(fresh&&p.mirror==1&&elapsed()>=2900,"Renewed backups were skipped");
                done(test);
            });
        }
        if(test==Case.PRIMARY_WINS||test==Case.BOTH_SLOW)lab.await(()->p.engine.isPlaying(),()->{
            lab.check(samples.get()==1&&probedAt-start<1600&&!backup&&p.mirror==0,"Did not preserve recovering primary");
            lab.check(test!=Case.BOTH_SLOW||elapsed()>4000,"Both-slow case did not stall");
            done(test);
        });
        if(test==Case.SKIP_BAD)lab.await(()->third&&p.engine.isPlaying(),()->{
            lab.check(samples.get()==2&&!backup&&p.mirror==2&&elapsed()>=2900,"Invalid response accepted as media");
            done(test);
        });
        if(test==Case.STICKY)lab.await(()->backup&&p.engine.isPlaying(),()->{
            lab.check(p.mirror==1&&!returned,"Did not move to backup");
            p.engine.stop();timeout();
            lab.await(()->fresh&&p.engine.isPlaying(),()->{
                lab.check(!returned&&p.mirror==1,"Reused abandoned CDN after address renewal");done(test);
            });
        });
    }
    private void timeout(){
        p.onPlayerError(new PlaybackException("offline timeout",null,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));
    }
    private void checkRetry(){
        lab.check(lookups.get()==1&&requested==80&&!p.waiting&&p.busy.getVisibility()!=View.VISIBLE,"Wrong automatic renewal");
        lab.check(p.alert.getText().toString().contains("点按重试"),"No manual retry");
    }
    private long elapsed(){return SystemClock.elapsedRealtime()-start;}
    private void awaitRecovery(Case test,int timeout,long position){
        lab.await(()->p.mirror>0&&p.engine.isPlaying(),()->{
            long ms=elapsed(),resumed=p.engine.getCurrentPosition();
            lab.check(rendered&&backup&&p.mirror==1,"Expected first rendered frame and one switch");
            lab.check(ms>=timeout-100&&ms<timeout+2000,"Unexpected recovery time "+ms);
            if(test==Case.REBUFFER){
                lab.check(probedAt-start<700&&probedAt-start>=-200,"Probe not parallel with rebuffer");
                lab.check(probeOffset==42000&&samples.get()==1,"Unexpected sample position or count "+probeOffset);
            }
            lab.check(resumed>=position-100&&resumed<position+650,"Position changed "+position+" to "+resumed);
            lab.check(p.selected==80&&p.engine.getPlaybackParameters().speed==1.25f,"Quality or speed changed");
            done(test);
        });
    }
    private void done(Case test){
        lab.check(lookups.get()==test.lookups&&(test.lookups==0||requested==80),"Wrong lookup count or requested quality");
        lab.check(p.selected==80&&p.engine.getPlaybackParameters().speed==1.25f,"Quality or speed changed");
        lab.check(p.chrome.toast.length()==0,"Automatic video recovery displayed a notice");
        Log.i("QYStall",test+" elapsedMs="+elapsed()+" resumeMs="+p.engine.getCurrentPosition()+" mirror="+p.mirror+
            " lookups="+lookups+" qn="+requested+" selected="+p.selected+" probes="+samples+
            " probeMs="+(probedAt>0?probedAt-start:-1)+" offset="+probeOffset);
        p.release();a.root.removeView(p);
        int next=test.ordinal()+1;
        if(next<Case.values().length)begin(Case.values()[next]);
        else{page.close();Log.i("QYStall","PASS "+lab.assertions+" checks");a.finish();}
    }
}
