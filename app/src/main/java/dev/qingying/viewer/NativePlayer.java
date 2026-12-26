package dev.qingying.viewer;

import android.app.*;
import android.content.pm.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.datasource.*;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.*;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.flv.FlvExtractor;
import java.util.*;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

/** A single ExoPlayer owns the timeline across gestures, quality changes, rotation and PiP. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class NativePlayer extends FrameLayout implements Player.Listener {
    final MainActivity a;
    final Library lib;
    final VideoPage owner;
    final ExoPlayer engine;
    View output;
    PlaySequence sequence;
    PlayerOptions options;
    boolean flipped,listening,passing;
    final CastController casting;
    final PlaybackControls controls;
    final ImageView cover;
    final DanmakuLayer barrage;
    final CaptionLayer captions;
    final PlayerChrome chrome;
    final View busy;
    final TextView alert;
    private final TextView skipButton;
    private final EpisodeSkips.Playback jumps=new EpisodeSkips.Playback();
    final Runnable dismiss=this::hideControls;
    private void hideControls(){if(chromeReady())chrome.show(false);}
    boolean full,auto,comments,inPip,entered,foreground,waiting,ready,finished;
    boolean local,live;
    boolean keepPlaying,held,locked;
    int generation,selected,target,audio,mirror,scaleMode;
    long lastTick,lastMark=-1,lastPosition,seekWhenReady;
    float rate,ratio=16/9f;
    Streams media;
    Session identity;
    private Future<?> job;
    private int liveQualityRequest;
    private long nextLiveRefresh;
    private LivePlaylist livePlaylist;
    private LiveTransfer directLive;
    private final Runnable liveDeadline=this::fallbackIfStalled;
    private boolean disposed,released,prepared,firstFrame,actualPlayback;
    private long lastStart,firstPrepare;
    private PlaybackStart startup;
    private EarlySource early;
    private long seekStarted=-1,lastSeekMs=-1;
    private boolean requestedPlay,renewed;
    int transportRevision;
    private static long preferMobileUntil;
    private static String mobileOwner="";
    private String contentKey(){return lib.user+"."+item().bv+"."+item().cid;}
    private boolean mobileFirst(){
        return !local&&!live&&item().episodeId<=0&&mobileOwner.equals(contentKey())&&SystemClock.elapsedRealtime()<preferMobileUntil;
    }
    private String prefKey;
    private final Runnable tick=new Runnable(){public void run(){
        if(disposed||!canPlay())return;
        if(sequence.timedOut(SystemClock.elapsedRealtime())){halt.run();if(!canPlay())return;}
        updateSkip();
        int pos=position();
        chrome.tick(pos);
        if(engine.isPlaying()){
            actualPlayback=true;
            if(pos>=1&&SystemClock.elapsedRealtime()-lastTick>=5200)checkpoint(false);
        }
        if(!listening&&!waiting&&prepared&&!live&&canDanmaku()){
            if(comments)barrage.time(engine.getCurrentPosition(),engine.isPlaying(),engine.getPlaybackParameters().speed);
            if(!local)captions.time(engine.getCurrentPosition());
        }
        postDelayed(this,listening?1000:engine.isPlaying()?250:650);
    }};
    NativePlayer(VideoPage page){
        super(page.a);a=page.a;lib=page.lib;owner=page;
        sequence=owner.queue==null?new PlaySequence():owner.queue.sequence;
        casting=new CastController(this);
        setBackgroundColor(Color.BLACK);setClipChildren(true);
        comments=!lib.yes("rememberDm")||lib.yes("dm");auto=lib.yes("autoplay");
        if(page.queue!=null&&(!page.queue.series()||page.queue.sequence.continuing))auto=true;
        rate=lib.yes("rememberSpeed")?lib.speed("speed"):1f;scaleMode=lib.number("fit");
        if(lib.yes("texture"))output=new TextureView(a);
        else{
            SurfaceView surface=new SurfaceView(a);
            if(Build.VERSION.SDK_INT>=34)surface.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
            output=surface;
        }
        addView(output,pos(M,M,CENTER,0,0));
        cover=Photos.make(a,page.clip.cover);cover.setBackgroundColor(Color.BLACK);addView(cover,box(M,M));
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF);
        // Change the rate at the audio output, including samples already queued when the finger lifts.
        DefaultRenderersFactory renderers=new DefaultRenderersFactory(a)
            .setEnableAudioOutputPlaybackParameters(!"live".equals(page.clip.kind));
        ExoPlayer.Builder builder=new ExoPlayer.Builder(a,renderers);
        if("live".equals(page.clip.kind)){
            builder.setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMsForStreaming(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                350,DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS).build());
        }
        engine=builder
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true).build();
        if(output instanceof SurfaceView)engine.setVideoSurfaceView((SurfaceView)output);
        else engine.setVideoTextureView((TextureView)output);
        controls=new PlaybackControls(this);engine.addListener(this);
        barrage=new DanmakuLayer(page);addView(barrage,box(M,M));
        captions=new CaptionLayer(page);addView(captions,box(M,M));
        busy=Ui.busy(a);addView(busy,pos(dp(52),dp(52),CENTER,0,0));
        chrome=new PlayerChrome(this);addView(chrome,box(M,M));
        skipButton=label(a,"",13,WHITE);pad(skipButton,13,0,13,0);
        skipButton.setBackground(round(0xb3232328,19));skipButton.setVisibility(GONE);
        click(skipButton,()->{
            EpisodeSkips.Mark mark=currentMark();
            if(mark!=null&&EpisodeSkips.mode(lib,mark.key())!=EpisodeSkips.OFF)jumpMark(mark);
            else skipButton.setVisibility(GONE);
        });
        addView(skipButton,pos(W,dp(37),BOTTOM|RIGHT,dp(14),dp(62)));
        alert=multi(label(a,"",14,WHITE),4);pad(alert,14,9,14,9);alert.setMaxWidth(dp(304));alert.setBackground(round(0xc5222222,7));
        alert.setVisibility(GONE);addView(alert,pos(W,W,CENTER,0,0));
        if(auto&&!page.plain){
            cover.setVisibility(GONE);
            busy.setAlpha(0);busy.postDelayed(()->busy.setAlpha(1),450);
            chrome.show(false);
        }else chrome.show(true);
    }
    private EpisodeSkips.Mark currentMark(){
        if(disposed||live||!prepared||!ready||waiting||finished||item().episodeId<=0
                ||item().skips==EpisodeSkips.NONE||"预告".equals(item().zone)||casting.active()
                ||chrome.seeking()||!engine.isCurrentMediaItemSeekable())return null;
        return item().skips.at(engine.getCurrentPosition(),engine.getDuration());
    }
    private void updateSkip(){
        EpisodeSkips.Mark mark=currentMark();
        int behavior=mark==null?EpisodeSkips.OFF:jumps.behavior(mark,EpisodeSkips.mode(lib,mark.key()));
        if(behavior==EpisodeSkips.AUTO&&engine.isPlaying()){
            jumpMark(mark);return;
        }
        if(behavior!=EpisodeSkips.BUTTON||locked||inPip||listening||!foreground){
            skipButton.setVisibility(GONE);return;
        }
        if(skipButton.getTag()!=mark){
            skipButton.setTag(mark);skipButton.setText("跳过"+mark.name()+"  ›");
        }
        skipButton.setVisibility(VISIBLE);
    }
    private void jumpMark(EpisodeSkips.Mark mark){
        skipButton.setVisibility(GONE);
        if(seek(mark.end)){
            jumps.skipped(mark);
            if(!inPip&&!listening)note("已跳过"+mark.name());
        }
    }
    private boolean chromeReady(){return !disposed&&!held&&engine.isPlaying();}
    boolean preparedForTouch(){return prepared&&!disposed&&ready;}
    Clip item(){return owner.clip;}
    boolean canDanmaku(){return !local||item().offlineVideo();}
    void reloadOfflineDanmaku(){
        if(disposed||!item().offlineVideo())return;
        barrage.bind(item().cid,comments);syncBarrageClock();
    }
    int duration(){long d=engine.getDuration();return d>0?(int)(d/1000):Math.max(0,item().duration);}
    int position(){return Math.max(0,(int)(engine.getCurrentPosition()/1000));}
    // Only overlap requests for the item the viewer actually opened. Results and
    // callbacks are joined on the main thread, never by blocking a pool worker.
    private final class EarlySource {
        final Session session=Session.active;
        final Clip input;
        final int quality;
        final Future<?> task;
        Streams result;
        String error;
        Runnable deliver;
        EarlySource(Clip hint,int quality){
            input=Clip.decode(hint.encode());this.quality=quality;
            task=owner.request(()->Streams.resolve(input,quality),s->{result=s;dispatch();},s->{error=s;dispatch();});
        }
        void dispatch(){
            if(deliver!=null&&(result!=null||error!=null)){Runnable run=deliver;deliver=null;run.run();}
        }
        boolean matches(Clip clip,int qn){
            return session==Session.active&&quality==qn&&PlaybackStart.sameSource(
                input.bv,input.episodeId,input.cid,clip.bv,clip.episodeId,clip.cid);
        }
    }
    void startSourceLookup(Clip hint){
        if(early!=null){early.task.cancel(true);early=null;}
        if(disposed||mobileFirst()||hint==null||hint.cid<=0||hint.episodeId<=0&&hint.bv.isEmpty())return;
        early=new EarlySource(hint,Streams.setting(lib,Streams.VIDEO));
    }
    private void resetMedia(){
        startup=null;firstPrepare=-1;directLive=null;livePlaylist=null;
        closeOptions();casting.reset();armTimer();
        stopPending();removeCallbacks(liveDeadline);chrome.resetTouch();generation++;
        // stop() can invoke listeners immediately after the owner selected a different episode.
        ready=prepared=firstFrame=actualPlayback=finished=renewed=false;
        jumps.reset();skipButton.setVisibility(GONE);
        seekStarted=lastSeekMs=-1;
        if(held)longSpeed(false);
        engine.stop();engine.clearMediaItems();cover.setAlpha(1);
        lastTick=SystemClock.elapsedRealtime();lastMark=-1;lastPosition=0;mirror=0;audio=0;selected=-1;
        identity=Session.active;media=null;
        chrome.tick(0);
    }
    // A collection entry may need its CID resolved. Stop the old stream immediately
    // without releasing the surface, resetting the orientation or leaving the page.
    void awaitDetails(){
        resetMedia();
        barrage.bind(0,comments);captions.clear();
        busy.setVisibility(VISIBLE);alert.setVisibility(GONE);cover.setVisibility(GONE);
        waiting=true;keepPlaying=requestedPlay=auto;chrome.refresh();
    }
    void open(){openWithResume(null);}
    void openWithResume(Runnable restore){
        if(disposed)return;
        long opened=generation==0?owner.openedAt:SystemClock.elapsedRealtime();
        resetMedia();
        int current=generation;
        Clip c=item();local="local".equals(c.kind);live="live".equals(c.kind);
        prefKey=local?Streams.VIDEO:live?LiveQuality.DEFAULT:Streams.VIDEO;
        if(!local&&!live&&c.cid<=0){fail("未能取得视频信息",owner::details);return;}
        if(local)c.position=lib.localProgress(c.uri);
        target=local?0:live?Streams.liveSetting(lib):Streams.setting(lib,prefKey);
        if(!c.cover.isEmpty()&&!(current==1&&auto&&!owner.plain)){
            cover.setVisibility(VISIBLE);Photos.bind(cover,c.cover);
        }else cover.setVisibility(GONE);
        busy.setVisibility(VISIBLE);waiting=true;alert.setVisibility(GONE);chrome.refresh();
        keepPlaying=requestedPlay=auto;seekWhenReady=lib.yes("resume")?c.position*1000L:0L;
        if(live)barrage.bindLive(comments);else barrage.bind(canDanmaku()?c.cid:0,comments);
        Clip input=Clip.decode(c.encode());int qn=target;
        boolean mobile=mobileFirst();
        PlaybackStart attempt=new PlaybackStart(opened,SystemClock.elapsedRealtime());
        startup=attempt;
        Bili.Success<Streams> success=result->attempt.sourceReady(()->{
            if(current!=generation||disposed)return;
            if(identity!=Session.active){open();return;}
            media=result;waiting=false;c.noCast|=input.noCast;
            if(c.episodeId>0)c.skips=result.skips.fallback(c.skips);
            if(live&&owner.livePanel!=null)owner.livePanel.room(result.roomId);
            if(result.duration>0)c.duration=result.duration;
            if(lib.yes("resume")&&!c.explicitPage&&seekWhenReady==0&&c.recorded==0&&c.position==0&&result.resumeMs>2000
                    &&(c.duration<=0||result.resumeMs<(c.duration-4L)*1000))seekWhenReady=result.resumeMs;
            selected=Quality.floor(target,media.videos.keySet());
            if(live&&selected<0)selected=LiveQuality.singleOption(media.videos.keySet(),media.advertised,Streams.unmeteredWifi(a));
            if(selected<0){noneLower();return;}
            switchSource(seekWhenReady,keepPlaying);
        });
        Bili.Failure failure=s->{if(current==generation&&!disposed){if(mobile)preferMobileUntil=0;fail(s,()->openWithResume(restore));}};
        EarlySource lookup=early;early=null;
        if(!mobile&&lookup!=null&&lookup.matches(input,qn)){
            job=lookup.task;
            lookup.deliver=()->{
                if(lookup.error!=null)failure.fail(lookup.error);
                else{input.noCast|=lookup.input.noCast;success.accept(lookup.result);}
            };
            lookup.dispatch();
        }else{
            if(lookup!=null)lookup.task.cancel(true);
            job=owner.request(()->mobile?Streams.mobile(input,qn):Streams.resolve(input,qn),success,failure);
        }
        // The selected cid is fixed. Wait for history only before preparing media, not before fetching it.
        if(restore!=null)a.history.afterRecent(()->{
            if(current!=generation||disposed)return;
            if(identity!=Session.active){open();return;}
            restore.run();
            seekWhenReady=lib.yes("resume")?c.position*1000L:0L;
            attempt.historyReady();
        });
        else attempt.historyReady();
        captions.bind(c);
    }
    private void noneLower(){
        int min=Quality.lowest(media.videos.keySet());
        if(min<0){fail("暂无可播放的清晰度",this::open);return;}
        boolean wanted=keepPlaying;
        String preferred=live?LiveQuality.title(target):Quality.badge(target);
        fail("没有 "+preferred+" 或更低画质\n点按使用 "+media.label(min,true),()->{
            keepPlaying=wanted;
            if(live){selected=min;mirror=0;switchSource(0,wanted);}
            else chooseQuality(min,false);
        });
    }
    private MediaSource file(DataSource.Factory factory,String address){
        MediaItem item=MediaItem.fromUri(Uri.parse(address));
        if(directLive!=null)return new ProgressiveMediaSource.Factory(factory,()->new Extractor[]{new FlvExtractor()})
            .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(0)).createMediaSource(item);
        if(live)return new HlsMediaSource.Factory(factory).createMediaSource(item);
        return new ProgressiveMediaSource.Factory(factory).createMediaSource(item);
    }
    // Keep CDN connections across range requests, never attach the account cookie jar.
    private static final class MediaTransport {
        static final okhttp3.OkHttpClient client=new okhttp3.OkHttpClient.Builder()
            .cookieJar(okhttp3.CookieJar.NO_COOKIES).followSslRedirects(false)
            .connectTimeout(8500,TimeUnit.MILLISECONDS).readTimeout(12000,TimeUnit.MILLISECONDS).build();
    }
    // One listener per source, so bytes from a canceled stream cannot delay its replacement.
    private static final class LiveTransfer implements TransferListener {
        volatile boolean receiving;
        @Override public void onTransferInitializing(DataSource s,DataSpec spec,boolean network){}
        @Override public void onTransferStart(DataSource s,DataSpec spec,boolean network){}
        @Override public void onTransferEnd(DataSource s,DataSpec spec,boolean network){}
        @Override public void onBytesTransferred(DataSource s,DataSpec spec,boolean network,int bytes){
            if(!receiving&&bytes>0)receiving=true;
        }
    }
    private void fallbackIfStalled(){
        if(disposed||directLive==null||!prepared||firstFrame||waiting||!canPlay()||identity!=Session.active)return;
        long remaining=LiveQuality.remainingStartMs(SystemClock.elapsedRealtime()-lastStart,directLive.receiving);
        if(remaining>0)postDelayed(liveDeadline,remaining);
        else switchSource(0,intent(),false);
    }
    private void switchSource(long ms,boolean play){switchSource(ms,play,live&&mirror==0);}
    private void switchSource(long ms,boolean play,boolean tryDirect){
        if(disposed||media==null||!media.videos.containsKey(selected))return;
        removeCallbacks(liveDeadline);
        String direct=tryDirect?media.liveDirect.get(selected):null;
        directLive=direct!=null?new LiveTransfer():null;
        Streams.Track video=media.videos.get(selected);
        boolean webMedia=!live&&!local&&!media.progressive;
        String ref=live?"https://live.bilibili.com/":webMedia?PlaybackPolicy.WEB_ORIGIN:PlaybackPolicy.WEB_ORIGIN+"/";
        Map<String,String> headers=new HashMap<>();headers.put("Referer",ref);
        headers.put("Origin",live?"https://live.bilibili.com":PlaybackPolicy.WEB_ORIGIN);
        String client=webMedia?PlaybackPolicy.WEB_PLAYER+" QingYing/"+BuildConfig.VERSION_NAME:Bili.UA;
        // Only race URLs belonging to this exact quality and codec. If the backup wins,
        // the existing network-error retry should switch back to the first CDN.
        int route=live&&mirror==1&&livePlaylist!=null&&livePlaylist.backupWon?0:mirror;
        livePlaylist=live&&directLive==null&&mirror==0&&video.urls.size()>1
            ?new LivePlaylist(MediaTransport.client,video.at(0),video.at(1),150):null;
        DataSource.Factory factory=local?new DefaultDataSource.Factory(a):
            new OkHttpDataSource.Factory(livePlaylist!=null?livePlaylist:MediaTransport.client)
                .setUserAgent(client).setDefaultRequestProperties(headers).setTransferListener(directLive);
        MediaSource source=file(factory,direct!=null?direct:video.at(route));
        if(!media.audios.isEmpty()){
            Streams.Track sound=media.audios.get(audio);
            source=new MergingMediaSource(true,true,source,file(factory,sound.at(mirror)));
        }
        keepPlaying=requestedPlay=play;lastStart=SystemClock.elapsedRealtime();seekWhenReady=Math.max(0,ms);waiting=false;
        if(firstPrepare<0)firstPrepare=lastStart;
        alert.setVisibility(GONE);busy.setVisibility(VISIBLE);finished=false;
        prepared=true;ready=false;firstFrame=false;seekStarted=-1;
        if(!live&&canDanmaku())barrage.resetClock();
        engine.setMediaSource(source,live?C.TIME_UNSET:seekWhenReady);engine.setPlaybackSpeed(live?1f:rate);
        engine.setPlayWhenReady(keepPlaying&&canPlay());engine.prepare();
        if(directLive!=null)postDelayed(liveDeadline,LiveQuality.remainingStartMs(0,false));
        chrome.refresh();
        if(!play||generation!=1||owner.plain)chrome.show(true);
        keepScreen();
    }
    @Override public void onEvents(Player player,Player.Events events){if(!disposed)controls.update();}
    @Override public void onPlaybackStateChanged(int state){
        if(disposed)return;
        if(state==Player.STATE_BUFFERING){busy.setVisibility(VISIBLE);}
        if(state==Player.STATE_READY){
            ready=true;busy.setVisibility(GONE);
            if(listening&&!hasAudio())stopListening();
            if(duration()>0&&!live)item().duration=duration();
            if(!firstFrame&&!actualPlayback&&seekWhenReady>=2000&&!live)note("已继续播放至 "+time((int)(seekWhenReady/1000)));
            else if(!firstFrame&&!actualPlayback&&!local&&!live&&target>0&&selected<target)note("当前可用最高 "+media.label(selected,true));
            chrome.refresh();showForMoment();
        }
        if(state==Player.STATE_ENDED&&!finished){
            if(directLive!=null&&!firstFrame){switchSource(0,requestedPlay,false);return;}
            finished=true;busy.setVisibility(GONE);checkpoint(true);chrome.show(true);
            if(live){stopListening();}
            else if(owner.current()){
                int stamp=generation,action=transportRevision;
                int end=sequence.end(repeat(),lib.yes("autoNext"),owner.hasNext(),owner.hasPrevious(),SystemClock.elapsedRealtime());
                if(end==PlaySequence.STOP){keepPlaying=requestedPlay=false;engine.pause();leaveListening();}
                else post(()->{
                    if(disposed||stamp!=generation||action!=transportRevision||!owner.current()||!finished||!canPlay())return;
                    if(end==PlaySequence.REPLAY){play(true);}
                    else if(end==PlaySequence.FIRST)owner.firstItem();
                    else owner.step(1);
                });
            }
        }
        keepScreen();
    }
    @Override public void onIsPlayingChanged(boolean playing){
        if(disposed)return;
        if(!playing)barrage.freeze();
        else if(!listening)syncBarrageClock();
        if(playing){actualPlayback=true;keepPlaying=true;showForMoment();}
        else if(!engine.getPlayWhenReady()&&prepared&&!finished){checkpoint(false);if(foreground)chrome.show(true);}
        keepScreen();chrome.refresh();
    }
    @Override public void onPlayWhenReadyChanged(boolean p,int why){
        if(disposed)return;
        if(canPlay())keepPlaying=p;
        if(!p&&(why==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS||
                why==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY||
                why==Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE))keepPlaying=requestedPlay=false;
        chrome.refresh();keepScreen();
    }
    @Override public void onRenderedFirstFrame(){
        if(disposed||!prepared)return;
        if(directLive!=null)removeCallbacks(liveDeadline);
        long now=SystemClock.elapsedRealtime();
        if(!firstFrame&&startup!=null)startup.firstFrame(firstPrepare,now);
        if(seekStarted>=0){lastSeekMs=now-seekStarted;seekStarted=-1;}
        firstFrame=true;cover.setVisibility(GONE);
    }
    @Override public void onVideoSizeChanged(VideoSize v){
        if(v.height>0&&v.width>0){ratio=v.width*v.pixelWidthHeightRatio/v.height;fit();}
    }
    @Override public void onPlayerError(PlaybackException error){
        if(disposed||media==null)return;
        long ms=firstFrame?engine.getCurrentPosition():Math.max(engine.getCurrentPosition(),seekWhenReady);
        boolean play=requestedPlay||keepPlaying||engine.getPlayWhenReady();
        if(directLive!=null){switchSource(0,play,false);return;}
        int http=0;
        for(Throwable cause=error;cause!=null;cause=cause.getCause())
            if(cause instanceof HttpDataSource.InvalidResponseCodeException)http=((HttpDataSource.InvalidResponseCodeException)cause).responseCode;
        boolean episode=item().episodeId>0;
        if(!local&&!live&&identity!=Session.active){open();return;}
        if(!local&&episode&&!renewed&&(http==403||http==410)&&(actualPlayback||firstFrame)){
            renewed=true;
            note("正在更新播放地址");
            changeSource(selected,ms,play,true,!media.progressive);return;
        }
        Streams.Track v=media.videos.get(selected);
        int attempts=v==null?0:v.urls.size();
        if(!media.audios.isEmpty())attempts=Math.max(attempts,media.audios.get(audio).urls.size());
        if(!local&&mirror+1<Math.min(3,attempts)&&error.errorCode>=2000&&error.errorCode<3000){
            mirror++;note("正在切换备用线路");switchSource(ms,play);return;
        }
        if(!local&&!live&&PlaybackPolicy.compatibleFormat(episode,media.progressive,actualPlayback,http)){
            if(episode)note("正在切换正片线路");
            changeSource(target,ms,play,true,false);return;
        }
        if(!live&&!local&&error.errorCode>=4000&&error.errorCode<5000){
            int lower=Quality.floor(selected-1,media.videos.keySet());
            if(lower>0&&lower<selected){selected=lower;mirror=0;note("解码器已切换至 "+media.label(lower,true));switchSource(ms,play);return;}
        }
        checkpoint(false);item().position=(int)(ms/1000);
        String msg=http>0?"媒体服务返回 HTTP "+http:"播放失败（"+error.errorCode+"）";
        if(episode&&http==403)msg="正片线路拒绝了媒体请求（HTTP 403）";
        fail(local?"本机视频读取失败，点按重试":msg+"，点按重试",this::open);
    }
    private void changeSource(int quality,long ms,boolean play,boolean recover,boolean renewPrimary){
        stopPending();int stamp=++generation;Clip clip=Clip.decode(item().encode());
        waiting=true;busy.setVisibility(VISIBLE);alert.setVisibility(GONE);
        if(recover){prepared=ready=false;selected=-1;seekWhenReady=ms;keepPlaying=play;chrome.refresh();}
        job=owner.request(()->renewPrimary?Streams.resolve(clip,quality):
            recover?Streams.mobile(clip,quality):Streams.mp4(clip,quality),result->{
            if(stamp!=generation||disposed)return;
            if(identity!=Session.active){open();return;}
            item().noCast|=clip.noCast;
            boolean desired=recover?keepPlaying:intent();
            long start=recover?ms:playhead();
            int next=Quality.floor(quality,result.videos.keySet());
            if(!recover&&next<=0){busy.setVisibility(GONE);waiting=false;note("没有对应或更低的可用档位");return;}
            if(!recover&&media!=null&&media.progressive){
                result.advertised.clear();result.advertised.addAll(media.advertised);result.advertised.addAll(result.videos.keySet());
                if(next!=quality)result.advertised.remove(quality);
                for(Streams.Track track:media.videos.values())result.videos.putIfAbsent(track.id,track);
            }
            if(clip.episodeId<=0){mobileOwner=contentKey();preferMobileUntil=SystemClock.elapsedRealtime()+300000;}
            media=result;waiting=false;mirror=0;audio=0;selected=next;
            if(clip.episodeId>0)item().skips=result.skips.fallback(item().skips);
            if(selected<0){keepPlaying=desired;seekWhenReady=start;noneLower();return;}
            switchSource(start,desired);
            if(!recover)note(selected==quality?"已切换至 "+result.label(selected,true):"本次可用最高 "+result.label(selected,true));
        },s->{
            if(stamp!=generation||disposed)return;
            if(identity!=Session.active){open();return;}
            waiting=false;busy.setVisibility(GONE);
            if(recover){item().position=(int)(ms/1000);fail(s,this::open);}else note(s);
        });
    }
    private void fail(String s,Runnable retry){
        if(live&&media==null&&owner.livePanel!=null)owner.livePanel.room(item().aid);
        engine.pause();prepared=false;leaveListening();
        waiting=false;busy.setVisibility(GONE);cover.setAlpha(.38f);
        alert.setText(s.contains("点按")?s:s+"\n点按重试");alert.setVisibility(VISIBLE);
        click(alert,()->{alert.setVisibility(GONE);cover.setAlpha(1);retry.run();});
        chrome.show(true);setKeepScreenOn(false);
    }
    void keepScreen(){setKeepScreenOn((foreground||inPip)&&!finished&&engine.getPlayWhenReady()&&engine.getPlaybackState()!=Player.STATE_IDLE);}
    void play(boolean on){
        if(disposed||on&&!canPlay())return;
        if(on&&casting.active()){casting.show();return;}
        transportRevision++;
        if(on&&finished){finished=false;jumps.reset();engine.seekTo(0);resetBarrageClock();actualPlayback=false;lastMark=-1;}
        keepPlaying=requestedPlay=on;if(!prepared){if(!waiting&&on)alert.performClick();return;}
        if(on){engine.play();startTicker();showForMoment();}else{engine.pause();checkpoint(false);chrome.show(true);}
        chrome.refresh();
    }
    void toggle(){if(locked)return;play(finished||!engine.getPlayWhenReady());}
    boolean seek(long ms){
        if(live||!prepared||casting.active())return false;
        transportRevision++;
        if(!engine.isCurrentMediaItemSeekable()&&ready){note("当前视频不支持拖动");return false;}
        long d=engine.getDuration();finished=false;
        long safe=Math.max(0,d>0?Math.min(ms,d):ms);
        seekStarted=firstFrame&&safe!=engine.getCurrentPosition()&&!listening?SystemClock.elapsedRealtime():-1;
        engine.seekTo(safe);lastPosition=safe;
        resetBarrageClock();captions.time(safe);
        if(actualPlayback)checkpoint(false);
        showForMoment();return true;
    }
    void castReturned(int seconds){
        if(disposed||!prepared)return;
        actualPlayback=false;lastMark=-1;
        finished=false;long ms=Math.max(0,seconds)*1000L;
        if(engine.isCurrentMediaItemSeekable()){
            engine.seekTo(ms);lastPosition=ms;
            resetBarrageClock();captions.time(ms);
        }
        chrome.show(true);
    }
    void checkpoint(boolean complete){
        if(disposed||live||casting.active()||!actualPlayback||!prepared)return;
        int progress=complete?duration():position();
        if(progress<1||lastMark==progress&&!complete||finished&&!complete)return;
        lastMark=progress;lastTick=SystemClock.elapsedRealtime();lastPosition=progress*1000L;
        item().position=progress;item().recorded=System.currentTimeMillis()/1000;
        if(local){
            if(identity!=null&&identity==Session.active&&lib.user.equals(identity.uid())&&lib.yes("history"))
                lib.localProgress(item().uri,complete?0:HistoryRules.resume(progress,duration()));
        }else a.history.checkpoint(item(),complete,identity);
    }
    private long playhead(){return prepared?engine.getCurrentPosition():seekWhenReady;}
    private boolean intent(){return prepared?engine.getPlayWhenReady()&&!finished:keepPlaying;}
    String currentQuality(){
        if(local&&item().cacheQuality>0)return Quality.badge(item().cacheQuality);
        return media!=null&&selected>0?media.label(selected,true):"画质";
    }
    void quality(){
        if(media==null||local||waiting&&!prepared){note(local?"本机视频使用原始画质":"正在获取可用画质");return;}
        List<Integer> ids=new ArrayList<>(live||media.progressive?media.advertised:media.videos.keySet());
        String[] titles=new String[ids.size()+1];
        for(int i=0;i<ids.size();i++)titles[i]=media.label(ids.get(i),false);
        Panels.options(a,live?"直播画质":"选择画质",titles,()->{
            titles[ids.size()]=live?"默认画质  ·  "+LiveQuality.title(Streams.liveSetting(lib))+"  ›":
                "默认画质  ·  "+Quality.badge(Streams.setting(lib,prefKey))+"  ›";
            return ids.indexOf(selected);
        },i->{
            if(i==ids.size()){defaults();return;}
            chooseQuality(ids.get(i),lib.yes("rememberQuality"));
        });
    }
    private void defaults(){
        if(live){
            int current=Streams.liveSetting(lib);
            Panels.options(a,"直播默认画质",LiveQuality.TITLES,LiveQuality.index(current),i->{
                int wanted=LiveQuality.IDS[i];lib.p.edit().putInt(LiveQuality.DEFAULT,wanted).apply();target=wanted;
                int actual=Quality.floor(wanted,media.videos.keySet());
                if(actual<=0){note("已保存。当前直播没有对应或更低画质");return;}
                chooseLiveQuality(actual);
                if(actual!=wanted)note("默认 "+LiveQuality.title(wanted)+"，本次 "+media.label(actual,true));
            });
            return;
        }
        String key=Streams.VIDEO;
        Panels.options(a,"视频默认画质",Quality.TITLES,
            Quality.index(Streams.setting(lib,key)),i->{
                int wanted=Quality.IDS[i];lib.p.edit().putInt(key,wanted).apply();
                prefKey=key;target=wanted;
                int actual=Quality.floor(wanted,media.progressive?media.advertised:media.videos.keySet());
                if(actual<0){note("已保存。当前视频没有更低画质");return;}
                chooseQuality(actual,false);
                if(actual!=wanted&&wanted!=0)note("默认 "+Quality.badge(wanted)+"，本次 "+media.label(actual,true));
            });
    }
    private void chooseQuality(int quality,boolean remember){
        if(disposed||media==null||waiting&&!prepared)return;
        if(live){chooseLiveQuality(quality,remember);return;}
        if(waiting&&media.progressive){stopPending();generation++;waiting=false;busy.setVisibility(GONE);}
        if(media.progressive&&!media.videos.containsKey(quality)&&media.advertised.contains(quality)){
            if(remember)lib.p.edit().putInt(prefKey,quality).apply();
            changeSource(quality,playhead(),intent(),false,false);return;
        }
        if(!media.videos.containsKey(quality))return;
        if(remember&&!local&&!live)lib.p.edit().putInt(prefKey,quality).apply();
        if(selected==quality&&prepared){note("当前为 "+media.label(quality,true));return;}
        long ms=playhead();boolean play=intent();selected=quality;mirror=0;renewed=false;
        if(item().episodeId>0)target=quality;
        switchSource(ms,play);note("已切换至 "+media.label(selected,true));
    }
    private void chooseLiveQuality(int quality){chooseLiveQuality(quality,false);}
    private void chooseLiveQuality(int quality,boolean remember){
        if(!media.advertised.contains(quality))return;
        if(remember)lib.p.edit().putInt(LiveQuality.DEFAULT,quality).apply();
        requestLiveStream(quality,false);
    }
    void refreshLive(){
        if(!live||disposed||locked||!owner.current())return;
        long now=SystemClock.elapsedRealtime();
        if(waiting||now<nextLiveRefresh)return;
        nextLiveRefresh=now+1200;
        showForMoment();
        chrome.liveRefresh.setRotation(0);
        chrome.liveRefresh.animate().rotation(360).setDuration(600).start();
        if(owner.livePanel!=null)owner.livePanel.reconnect();
        if(media==null||selected<=0||identity!=Session.active){open();return;}
        requestLiveStream(selected,true);
    }
    private void requestLiveStream(int quality,boolean refresh){
        // Keep playing the current stream until the new room response has a usable track.
        int request=++liveQualityRequest,stamp=generation;
        if(waiting){stopPending();finishLiveRequest();}
        if(!refresh&&selected==quality&&prepared){note("当前为 "+currentQuality());return;}
        int action=transportRevision;
        boolean restart=refresh&&(finished||!prepared&&requestedPlay);
        Streams previous=media;
        waiting=true;busy.setVisibility(VISIBLE);
        job=owner.request(()->previous.changeLiveQuality(quality,Streams::loadRoom),result->{
            if(disposed||generation!=stamp||request!=liveQualityRequest)return;
            if(identity!=Session.active){open();return;}
            finishLiveRequest();
            int next=Quality.floor(quality,result.videos.keySet());
            if(next<=0){note("没有对应或更低的画质，已保留当前画质");return;}
            boolean play=canPlay()?intent():keepPlaying;
            if(restart&&action==transportRevision)play=true;
            media=result;target=quality;selected=next;mirror=0;
            switchSource(0,play);
            if(!refresh||next!=quality)note((next==quality?"已切换至 ":"本次可用最高 ")+currentQuality());
        },message->{
            if(disposed||generation!=stamp||request!=liveQualityRequest)return;
            if(identity!=Session.active){open();return;}
            finishLiveRequest();note(message);
        });
    }
    private void finishLiveRequest(){
        waiting=false;
        busy.setVisibility(engine.getPlaybackState()==Player.STATE_BUFFERING?VISIBLE:GONE);
    }
    void audioMenu(){
        if(media==null||media.audios.isEmpty()){note("当前音频不可单独切换");return;}
        String[] options=new String[media.audios.size()];
        for(int i=0;i<options.length;i++)options[i]="AAC  ·  "+Math.round(media.audios.get(i).bps/1000f)+" kbps";
        Panels.options(a,"音质",options,audio,i->{
            if(i==audio)return;
            long position=playhead();boolean play=intent();audio=i;mirror=0;switchSource(position,play);
        });
    }
    void speed(){
        if(live){note("直播不支持变速");return;}
        float[] speeds=PlaySequence.SPEEDS;
        String[] names=new String[speeds.length];int current=-1;
        for(int i=0;i<speeds.length;i++){
            names[i]=speeds[i]==1?"1.0×  正常":speeds[i]+"×";if(rate==speeds[i])current=i;
        }
        Panels.options(a,"播放倍速",names,current,i->setRate(speeds[i]));
    }
    void setRate(float speed){
        if(live||disposed||!owner.current()||speed<.5f||speed>3f)return;
        if(held)longSpeed(false);
        rate=speed;
        if(lib.yes("rememberSpeed"))lib.p.edit().putFloat("speed",rate).apply();
        engine.setPlaybackSpeed(rate);syncBarrageClock();chrome.refresh();note("播放倍速 "+rate+"×");
    }
    void longSpeed(boolean begin){
        if(disposed||begin==held)return;
        if(begin&&(live||locked||!prepared||!foreground||!engine.isPlaying()))return;
        held=begin;
        engine.setPlaybackSpeed(begin?lib.speed("holdSpeed"):rate);
        syncBarrageClock();
        chrome.fastForward(begin);
    }
    private void resetBarrageClock(){
        if(!live&&canDanmaku()){barrage.resetClock();syncBarrageClock();}
    }
    private void syncBarrageClock(){
        if(comments&&!live&&canDanmaku()&&prepared){
            long pos=engine.getCurrentPosition();
            float speed=engine.getPlaybackParameters().speed;
            barrage.time(pos,engine.isPlaying(),speed);
        }
    }
    void toggleDanmaku(){
        comments=!comments;
        if(lib.yes("rememberDm"))lib.option("dm",comments);
        barrage.enable(comments);syncBarrageClock();
        owner.updateDanmaku();
        chrome.refresh();
        if(comments&&item().offlineVideo()&&item().cacheDanmaku<0)note("可在视频右侧的更多菜单中补存弹幕");
        else note(comments?"弹幕已开启":"弹幕已关闭");
    }
    void setScale(int i){
        if(i<0||i>=PlaySequence.SIZES.length)return;
        scaleMode=i;lib.p.edit().putInt("fit",i).apply();fit();
    }
    void scaleOptions(){Panels.options(a,"画面尺寸",PlaySequence.SIZES,scaleMode,this::setScale);}
    int repeat(){
        int value=lib.number("repeatMode");
        if(value==PlaySequence.LIST&&(!owner.hasPrevious()&&!owner.hasNext()||!lib.yes("autoNext")))return PlaySequence.NONE;
        return value;
    }
    void repeat(int mode){
        if(mode<PlaySequence.NONE||mode>PlaySequence.LIST)return;
        if(mode==PlaySequence.LIST&&!owner.hasPrevious()&&!owner.hasNext())return;
        android.content.SharedPreferences.Editor editor=lib.p.edit().remove("loop").putInt("repeatMode",mode);
        if(mode==PlaySequence.LIST)editor.putBoolean("autoNext",true);
        editor.apply();
    }
    void flip(){
        if(disposed)return;
        if(output instanceof SurfaceView){
            // A TextureView can be mirrored independently of captions, controls and danmaku.
            View old=output;
            TextureView replacement=new TextureView(a);
            addView(replacement,0,pos(old.getWidth(),old.getHeight(),CENTER,0,0));
            engine.setVideoTextureView(replacement);output=replacement;removeView(old);fit();
        }
        flipped=!flipped;output.setScaleX(flipped?-1f:1f);
    }
    void more(){
        if(disposed||inPip||!owner.current()||a.isFinishing()||a.isDestroyed()||options!=null)return;
        options=new PlayerOptions(this);options.show();
    }
    void closeOptions(){if(options!=null)options.close();}
    void details(){
        if(disposed)return;
        Format v=engine.getVideoFormat(),sound=engine.getAudioFormat();
        StringBuilder text=new StringBuilder("Media3 ExoPlayer");
        if(media!=null)text.append("   ·   ").append(live?(directLive!=null?"FLV":"HLS"):local?"本地":media.progressive?"MP4":media.audios.isEmpty()?"渐进式":"DASH");
        text.append("\n\n当前画质    ").append(currentQuality());
        if(item().offlineVideo())text.append("\n离线弹幕    ").append(item().cacheDanmaku<0?"未缓存":item().cacheDanmaku+" 条");
        if(!local&&!live)text.append("\n默认画质    ").append(Quality.badge(Streams.setting(lib,prefKey)));
        if(v!=null){
            text.append("\n视频尺寸    ").append(v.width).append(" × ").append(v.height);
            if(v.frameRate>0)text.append("   ").append(Math.round(v.frameRate)).append(" fps");
            if(v.sampleMimeType!=null)text.append("\n视频编码    ").append(v.sampleMimeType.replace("video/","").toUpperCase(Locale.ROOT));
            if(v.bitrate>0)text.append("   ").append(v.bitrate/1000).append(" kbps");
        }
        if(sound!=null){
            text.append("\n音频编码    ").append(Clip.or(sound.sampleMimeType,"—").replace("audio/","").toUpperCase(Locale.ROOT));
            if(sound.sampleRate>0)text.append("   ").append(sound.sampleRate).append(" Hz");
            if(sound.channelCount>0)text.append("   ").append(sound.channelCount).append(" 声道");
        }
        androidx.media3.exoplayer.DecoderCounters counter=engine.getVideoDecoderCounters();
        if(counter!=null){counter.ensureUpdated();text.append("\n已渲染帧    ").append(counter.renderedOutputBufferCount).append("    丢帧 ").append(counter.droppedBufferCount);}
        text.append("\n显示方式    ").append(output instanceof SurfaceView?"SurfaceView":"TextureView");
        if(startup!=null&&startup.complete()){
            text.append("\n首帧耗时    ").append(startup.totalMs()).append(" ms");
            text.append("\n页面准备    ").append(startup.detailsMs()).append(" ms");
            text.append("\n片源与续播    ").append(startup.sourceMs()).append(" ms");
            text.append("\n播放器准备    ").append(startup.playerMs()).append(" ms");
            if(livePlaylist!=null&&livePlaylist.elapsedMs>=0)
                text.append("\n直播清单    ").append(livePlaylist.elapsedMs).append(" ms · ")
                    .append(livePlaylist.backupWon?"备用线路":"主线路");
        }
        if(lastSeekMs>=0)text.append("\n上次跳转首帧    ").append(lastSeekMs).append(" ms");
        text.append("\n已缓冲    ").append(Math.max(0,engine.getTotalBufferedDuration()/1000)).append(" 秒");
        boolean side=Panels.landscapePlayer(a);
        TextView desc=multi(text(a,text.toString(),14,side?WHITE:ink),28);desc.setLineSpacing(dp(5),1);pad(desc,20,12,20,16);
        Dialog sheet=Panels.dialog(a,!side);LinearLayout body=side?col(a):Panels.sheet(a);
        if(side)body.setBackgroundColor(0xf01b1b20);
        body.addView(strong(label(a,"播放信息",16,side?WHITE:ink)),lin(M,dp(43)));
        ScrollView sc=scroll(a);sc.addView(desc);body.addView(sc,side?weight(M,0):lin(M,Math.min(dp(340),a.getResources().getDisplayMetrics().heightPixels*2/3)));
        TextView done=label(a,"关闭",15,PINK);click(done,sheet::dismiss);body.addView(done,lin(M,dp(48)));
        if(side)Panels.side(a,sheet,body,true);else Panels.show(sheet,body,Math.min(dp(480),a.getResources().getDisplayMetrics().widthPixels),W);
    }
    private final Runnable halt=()->{
        if(disposed||sequence.until<=0)return;
        if(!sequence.timedOut(SystemClock.elapsedRealtime())){armTimer();return;}
        sequence.until=0;stopForTimer();note("已按时停止播放");
    };
    private void stopForTimer(){casting.reset();play(false);leaveListening();}
    private void armTimer(){
        removeCallbacks(halt);
        if(sequence.until>0)postDelayed(halt,Math.max(0,sequence.until-SystemClock.elapsedRealtime()));
    }
    void timer(int minutes){
        sequence.setMinutes(minutes,SystemClock.elapsedRealtime());armTimer();
        note(minutes<0?"本集结束后停止":minutes==0?"已取消定时关闭":minutes+" 分钟后停止");
    }
    String timerLeft(){
        if(sequence.until==PlaySequence.END_OF_ITEM)return "本集结束";
        if(sequence.until<=0)return "未开启";
        return time((int)Math.max(0,(sequence.until-SystemClock.elapsedRealtime()+999)/1000));
    }
    void showForMoment(){
        removeCallbacks(dismiss);
        if(engine.getPlayWhenReady()&&!finished)postDelayed(dismiss,lib.yes("longControls")?30000:5000);
    }
    void note(String message){chrome.notice(message,1750);}
    void fit(){
        int w=getWidth(),h=getHeight();if(w<=0||h<=0||ratio<=0)return;
        float r=scaleMode==3?16f/9:scaleMode==4?4f/3:ratio;
        int dw=w,dh=h;
        if(scaleMode!=2){
            boolean byWidth=w/(float)h<=r;
            if(scaleMode==1)byWidth=!byWidth;
            if(byWidth)dh=Math.max(1,Math.round(w/r));else dw=Math.max(1,Math.round(h*r));
        }
        ViewGroup.LayoutParams old=output.getLayoutParams();
        if(old.width!=dw||old.height!=dh)output.setLayoutParams(pos(dw,dh,CENTER,0,0));
        // Keep scrolling across the player, but exclude letterboxing above and below the image.
        int commentHeight=dh<h?dh:M;
        if(barrage.getLayoutParams().height!=commentHeight)
            barrage.setLayoutParams(pos(M,commentHeight,CENTER,0,0));
        if(output instanceof SurfaceView){
            int sx=Math.max(0,(dw-w)/2),sy=Math.max(0,(dh-h)/2);
            output.setClipBounds(dw>w||dh>h?new android.graphics.Rect(sx,sy,sx+Math.min(dw,w),sy+Math.min(dh,h)):null);
        }
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);if(output!=null)post(this::fit);
        if(chrome!=null)chrome.refresh();if(controls!=null)post(controls::update);
    }
    void fullscreen(boolean on){
        if(disposed)return;
        a.finishTransition();
        if(held)longSpeed(false);
        full=on;locked=false;owner.layoutPlayer(on||inPip);
        boolean vertical=(ready?ratio<1:item().orientation==2)&&lib.yes("verticalFull");
        a.setRequestedOrientation(on&&!vertical?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        a.systemBars(on||inPip,true);chrome.refresh();chrome.show(true);showForMoment();post(this::fit);
    }
    void pip(){
        if(!owner.current()||!prepared||!engine.isPlaying()){note("请在播放中使用画中画");return;}
        try{
            entered=true;
            if(!a.enterPictureInPictureMode(controls.manual())){
                entered=false;note("请允许使用画中画");
            }
        }catch(RuntimeException ex){entered=false;note("此设备暂不支持画中画");}
    }
    void pictureChanged(boolean on){
        entered=false;inPip=on;if(on){closeOptions();visualMode();}owner.layoutPlayer(on||full);a.systemBars(on||full,true);
        chrome.setVisibility(on?GONE:VISIBLE);barrage.setVisibility(on?GONE:VISIBLE);captions.setVisibility(on?GONE:VISIBLE);
        if(on){if(keepPlaying)engine.play();startTicker();controls.update();}
        else if(a.foreground)resume();else postDelayed(()->{if(!disposed&&!a.foreground&&!inPip)suspend();},300);
    }
    void resume(){
        if(disposed)return;
        foreground=true;visualMode();captions.resume();startTicker();
        if(sequence.timedOut(SystemClock.elapsedRealtime()))halt.run();
        if(prepared&&keepPlaying&&!finished&&!casting.active())engine.play();
        if(directLive!=null&&prepared&&!firstFrame){removeCallbacks(liveDeadline);post(liveDeadline);}
        if(prepared&&identity!=Session.active&&!local&&!live){
            boolean play=keepPlaying;checkpoint(false);auto=play;open();
        }
        chrome.refresh();showForMoment();keepScreen();controls.update();
    }
    private void startTicker(){removeCallbacks(tick);post(tick);}
    boolean canPlay(){return foreground||inPip||listening;}
    boolean hasAudio(){return !ready||engine.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO);}
    boolean backgroundEnabled(){return lib.yes("backgroundAudio");}
    void backgroundEnabled(boolean on){
        lib.option("backgroundAudio",on);
        if(on)lib.option("autoPip",false);
        chrome.refresh();
        if(!on)leaveListening();
        controls.update();
        note(on?"切到后台或锁屏后继续播放声音":"后台听视频已关闭");
    }
    void backgroundDenied(){
        lib.option("backgroundAudio",false);
        if(listening)stopListening();
        if(owner.current())note("系统未允许后台播放，请检查应用设置");
    }
    private void trackVideo(boolean on){
        if(disposed)return;
        engine.setTrackSelectionParameters(engine.getTrackSelectionParameters().buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,!on).build());
        engine.setWakeMode(on?C.WAKE_MODE_NONE:C.WAKE_MODE_LOCAL);
    }
    private void visualMode(){
        if(!listening)return;
        listening=false;trackVideo(true);
    }
    void continueListening(){
        if(disposed||!owner.current())return;
        ListeningService.handoff(controls);listening=true;auto=keepPlaying=requestedPlay=true;
        trackVideo(false);startTicker();controls.update();
    }
    void stopListening(){
        if(disposed)return;
        play(false);leaveListening();
        if(!foreground&&!inPip)auto=false;
    }
    private void leaveListening(){
        if(listening){
            visualMode();
            if(!foreground&&!inPip)removeCallbacks(tick);
        }
        if(!passing)ListeningService.detach(controls);
        controls.update();
    }
    void suspend(){
        if(disposed)return;
        if(held)longSpeed(false);
        foreground=false;casting.suspend();
        if(inPip||entered||a.isInPictureInPictureMode())return;
        checkpoint(false);
        if(prepared)keepPlaying=engine.getPlayWhenReady()&&!finished;
        removeCallbacks(tick);removeCallbacks(dismiss);
        barrage.freeze();chrome.resetTouch();chrome.resetBrightness();setKeepScreenOn(false);
        boolean home=!a.foreground&&owner.current()&&!a.isFinishing()&&!a.isDestroyed()&&!passing;
        if(home&&backgroundEnabled()&&prepared&&keepPlaying&&hasAudio()&&!casting.active()&&ListeningService.owns(controls)){
            listening=true;trackVideo(false);startTicker();
        }else{
            visualMode();engine.pause();
        }
        controls.update();
    }
    void stopPending(){if(job!=null)job.cancel(true);}
    void retire(){
        if(disposed)return;
        closeOptions();casting.release();removeCallbacks(liveDeadline);
        checkpoint(false);disposed=true;generation++;stopPending();removeCallbacks(halt);removeCallbacks(tick);removeCallbacks(dismiss);
        chrome.resetTouch();chrome.resetBrightness();
        controls.release();engine.removeListener(this);
        setKeepScreenOn(false);
    }
    void release(){
        if(released)return;
        retire();released=true;
        barrage.close();captions.clear();
        if(output instanceof SurfaceView)engine.clearVideoSurfaceView((SurfaceView)output);
        else engine.clearVideoTextureView((TextureView)output);
        engine.release();
        if(full&&!a.isFinishing())a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }
}
