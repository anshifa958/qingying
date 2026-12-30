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
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback;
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
    private final PlaybackBuffer buffer=new PlaybackBuffer();
    private long streamBitrate;
    final MainActivity a;
    final Library lib;
    final VideoPage owner;
    final ExoPlayer engine;
    private final okhttp3.Call.Factory transport;
    private final Streams.LiveSource liveSource;
    private final Streams.VideoSource videoSource;
    View output;
    private boolean secureSurface;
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
    final EpisodeSkips.Playback jumps=new EpisodeSkips.Playback();
    private boolean deferredCast,liveAfterCast;
    final Runnable dismiss=this::hideControls;
    private void hideControls(){if(chromeReady())chrome.show(false);}
    boolean full,auto,comments,inPip,entered,foreground,waiting,ready,finished;
    boolean local,live;
    boolean keepPlaying,held,locked;
    private boolean parked;
    int generation,selected,target,audio,mirror,scaleMode;
    long lastTick,lastMark=-1,lastPosition,seekWhenReady;
    float rate,ratio=16/9f;
    Streams media;
    Session identity;
    private Future<?> job;
    private int liveQualityRequest;
    private long nextLiveRefresh,playingSince;
    private LivePlaylist livePlaylist;
    private boolean directLive;
    private final HistoryRules.LiveVisit liveVisit=new HistoryRules.LiveVisit();
    private PlaybackStall stall;
    private PlaybackProbe probe;
    private long lastProbeAt;
    private okhttp3.Headers mediaHeaders;
    private final PlaybackRoutes videoRoutes=new PlaybackRoutes(),audioRoutes=new PlaybackRoutes();
    private final Set<String> failedDecoders=new HashSet<>();
    private boolean probeImmediately,stayHls,automaticSource;
    private boolean backupPending;
    private boolean disposed,released,prepared,firstFrame,actualPlayback;
    private long firstPrepare;
    private PlaybackStart startup;
    private PlaybackDiagnostics diagnostics=new PlaybackDiagnostics();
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
            sampleBuffer();
            // A short burst of playback between failures must not start an endless renewal loop.
            if(renewed&&(firstFrame||listening)&&SystemClock.elapsedRealtime()-playingSince>=30000)renewed=false;
            if(pos>=1&&SystemClock.elapsedRealtime()-lastTick>=5200)checkpoint(false);
        }
        if(!listening&&!waiting&&prepared&&!live&&canDanmaku()){
            if(comments)barrage.time(engine.getCurrentPosition(),engine.isPlaying(),engine.getPlaybackParameters().speed);
            if(!local)captions.time(engine.getCurrentPosition());
        }
        long interval=listening?1000:engine.isPlaying()?250:650;
        postDelayed(this,checkBuffering(interval));
    }};
    private void sampleBuffer(){
        if(local||live||!prepared||stall==null||waiting||listening||held||casting.active()||chrome.seeking()){
            buffer.interrupt();return;
        }
        buffer.sample(SystemClock.elapsedRealtime(),stall.video.bytes()+stall.audio.bytes(),
            engine.getTotalBufferedDuration(),streamBitrate,engine.getPlaybackParameters().speed,engine.isLoading());
    }
    static DefaultLoadControl loadControl(boolean live,boolean local,PlaybackBuffer buffer){
        if(local)return new DefaultLoadControl();
        if(!live)return new VodLoadControl(buffer);
        return new DefaultLoadControl.Builder().setBufferDurationsMsForStreaming(
            DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,350,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS).build();
    }
    NativePlayer(VideoPage page){this(page,request->MediaTransport.client.newCall(request),Streams::loadRoom);}
    NativePlayer(VideoPage page,okhttp3.Call.Factory transport,Streams.LiveSource liveSource){
        this(page,transport,liveSource,Streams::loadVideo);
    }
    NativePlayer(VideoPage page,okhttp3.Call.Factory transport,Streams.LiveSource liveSource,Streams.VideoSource videoSource){
        super(page.a);a=page.a;lib=page.lib;owner=page;
        this.transport=transport;
        this.liveSource=liveSource;
        this.videoSource=videoSource;
        sequence=owner.queue==null?new PlaySequence():owner.queue.sequence;
        casting=new CastController(this);
        setBackgroundColor(Color.BLACK);setClipChildren(true);
        comments=!lib.yes("rememberDm")||lib.yes("dm");auto=lib.yes("autoplay");
        if(page.queue!=null&&(!page.queue.series()||page.queue.sequence.continuing))auto=true;
        rate=lib.yes("rememberSpeed")?lib.speed("speed"):1f;scaleMode=lib.number("fit");
        output=createOutput(false);
        addView(output,pos(M,M,CENTER,0,0));
        cover=Photos.make(a,page.clip.cover);cover.setBackgroundColor(Color.BLACK);addView(cover,box(M,M));
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF);
        // Let Media3 process speed changes without switching the AudioTrack playback rate.
        boolean livePlayer="live".equals(page.clip.kind);
        DefaultRenderersFactory renderers=new DefaultRenderersFactory(a)
            .setEnableAudioOutputPlaybackParameters(false);
        engine=new ExoPlayer.Builder(a,renderers)
            .setLoadControl(loadControl(livePlayer,"local".equals(page.clip.kind),buffer))
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true).build();
        if(output instanceof SurfaceView)engine.setVideoSurfaceView((SurfaceView)output);
        else engine.setVideoTextureView((TextureView)output);
        controls=new PlaybackControls(this);engine.addListener(this);
        engine.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener(){
            @Override public void onVideoDecoderInitialized(EventTime event,String name,long timestamp,long durationMs){
                PlaybackDiagnostics.Attempt attempt=diagnostics.current();
                if(!disposed&&attempt!=null)attempt.decoder(timestamp,durationMs);
            }
        });
        barrage=new DanmakuLayer(page);addView(barrage,box(M,M));
        captions=new CaptionLayer(page);addView(captions,box(M,M));
        busy=Ui.busy(a);addView(busy,pos(dp(52),dp(52),CENTER,0,0));
        chrome=new PlayerChrome(this);addView(chrome,box(M,M));
        click(chrome.skipButton,()->{
            EpisodeSkips.Mark mark=currentMark();
            if(mark!=null&&EpisodeSkips.mode(lib,mark.key())!=EpisodeSkips.OFF)jumpMark(mark);
            else chrome.skipButton.setVisibility(GONE);
        });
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
            chrome.skipButton.setVisibility(GONE);return;
        }
        if(chrome.skipButton.getTag()!=mark){
            chrome.skipButton.setTag(mark);chrome.skipButton.setText("跳过"+mark.name()+"  ›");
        }
        chrome.skipButton.setVisibility(VISIBLE);
    }
    private void jumpMark(EpisodeSkips.Mark mark){
        chrome.skipButton.setVisibility(GONE);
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
            task=owner.playbackRequest(()->Streams.resolve(input,quality),s->{result=s;dispatch();},s->{error=s;dispatch();});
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
        parked=false;
        buffer.reset();
        cancelProbe();videoRoutes.clear();audioRoutes.clear();failedDecoders.clear();stayHls=automaticSource=false;
        startup=null;firstPrepare=-1;directLive=false;livePlaylist=null;stall=null;backupPending=false;
        diagnostics=new PlaybackDiagnostics();
        closeOptions();if(!casting.changingItem())casting.reset();armTimer();
        deferredCast=liveAfterCast=false;
        stopPending();chrome.resetTouch();generation++;
        // stop() can invoke listeners immediately after the owner selected a different episode.
        ready=prepared=firstFrame=actualPlayback=finished=renewed=false;
        jumps.reset();chrome.skipButton.setVisibility(GONE);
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
            if(selected<0&&casting.changingItem()){fail("下一集没有符合当前设置的播放画质",this::open);return;}
            if(selected<0){noneLower();return;}
            if(casting.changingItem()){
                // The new episode is for the TV. Do not start a second download in the phone player.
                keepPlaying=requestedPlay=false;deferredCast=true;busy.setVisibility(GONE);
                casting.itemReady();return;
            }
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
            job=owner.playbackRequest(()->mobile?Streams.mobile(input,qn):Streams.resolve(input,qn),success,failure);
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
    private View createOutput(boolean secure){
        if(!secure&&lib.yes("texture"))return new TextureView(a);
        SurfaceView surface=new SurfaceView(a);
        if(secure)surface.setSecure(true);
        if(Build.VERSION.SDK_INT>=34)surface.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
        return surface;
    }
    private void protectOutput(boolean secure){
        if(secureSurface==secure)return;
        View old=output;
        output=createOutput(secure);
        secureSurface=secure;flipped=false;
        addView(output,0,pos(M,M,CENTER,0,0));
        if(output instanceof SurfaceView s)engine.setVideoSurfaceView(s);
        else engine.setVideoTextureView((TextureView)output);
        removeView(old);fit();
    }
    private MediaSource file(Map<String,String> headers,String address,PlaybackStall.Track track,PlaybackDiagnostics.Transfer timing){
        MediaItem item=MediaItem.fromUri(Uri.parse(address));
        okhttp3.Call.Factory calls=livePlaylist!=null?livePlaylist:transport;
        DataSource.Factory data=local?new DefaultDataSource.Factory(a):
            observe(new OkHttpDataSource.Factory(request->{
                if(timing.begin(SystemClock.elapsedRealtime()))
                    request=request.newBuilder().tag(PlaybackDiagnostics.Transfer.class,timing).build();
                return calls.newCall(request);
            }).setDefaultRequestProperties(headers),track,timing);
        if(media.protectedPlayback){
            // Media3 and Android MediaDrm own license acquisition and protected decoding.
            // Use only the license server supplied by the platform, with no account cookies.
            MediaItem protectedItem=item.buildUpon().setDrmConfiguration(
                new MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID).build()).build();
            return new ProgressiveMediaSource.Factory(data).setDrmSessionManagerProvider(ignored->
                new DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID,FrameworkMediaDrm.DEFAULT_PROVIDER)
                    .build(new HttpMediaDrmCallback(null,new OkHttpDataSource.Factory(MediaTransport.drm))))
                .createMediaSource(protectedItem);
        }
        if(directLive)return new ProgressiveMediaSource.Factory(data,()->new Extractor[]{new FlvExtractor()})
            .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(0)).createMediaSource(item);
        // A live playlist can keep refreshing even when its media CDN has stopped responding.
        if(live){
            // Playlist traffic is separate from the first media bytes.
            DataSource.Factory playlist=new OkHttpDataSource.Factory(calls).setDefaultRequestProperties(headers);
            return new HlsMediaSource.Factory(type->
                (type==C.DATA_TYPE_MEDIA||type==C.DATA_TYPE_MEDIA_INITIALIZATION?data:playlist).createDataSource())
                .createMediaSource(item);
        }
        return new ProgressiveMediaSource.Factory(data).createMediaSource(item);
    }
    // Keep CDN connections across range requests, never attach the account cookie jar.
    private static final class MediaTransport {
        static final okhttp3.OkHttpClient client=new okhttp3.OkHttpClient.Builder()
            .cookieJar(okhttp3.CookieJar.NO_COOKIES).followSslRedirects(false)
            .eventListenerFactory(call->{
                PlaybackDiagnostics.Transfer timing=call.request().tag(PlaybackDiagnostics.Transfer.class);
                if(timing==null)return okhttp3.EventListener.NONE;
                return new okhttp3.EventListener(){
                    @Override public void connectionAcquired(okhttp3.Call call,okhttp3.Connection c){
                        timing.connected(SystemClock.elapsedRealtime());
                    }
                    @Override public void responseHeadersEnd(okhttp3.Call call,okhttp3.Response response){
                        timing.response(response.code());
                    }
                    @Override public void callFailed(okhttp3.Call call,java.io.IOException e){
                        if(!call.isCanceled())timing.failed();
                    }
                };
            })
            .connectTimeout(8500,TimeUnit.MILLISECONDS).readTimeout(12000,TimeUnit.MILLISECONDS).build();
        static final okhttp3.OkHttpClient drm=client.newBuilder().followRedirects(false)
            .addInterceptor(chain->{
                okhttp3.HttpUrl url=chain.request().url();
                String host=url.host();
                if(!url.isHttps()||url.port()!=443||!url.username().isEmpty()||!url.password().isEmpty()
                    ||!(host.endsWith(".bilibili.com")||host.equals("www.googleapis.com")
                        ||host.equals("android.googleapis.com")||host.equals("content.googleapis.com")))
                    throw new java.io.IOException("Unsupported DRM service");
                return chain.proceed(chain.request());
            }).build();
    }
    okhttp3.OkHttpClient castTransport(){return MediaTransport.client;}
    static Map<String,String> streamHeaders(boolean live,boolean webMedia){
        String origin=live?"https://live.bilibili.com":PlaybackPolicy.WEB_ORIGIN;
        Map<String,String> headers=new HashMap<>();
        headers.put("Origin",origin);
        headers.put("Referer",webMedia?origin:origin+"/");
        headers.put("User-Agent",webMedia?PlaybackPolicy.WEB_PLAYER+" QingYing/"+BuildConfig.VERSION_NAME:Bili.UA);
        return headers;
    }
    // One listener per source, so bytes from a canceled stream cannot delay its replacement.
    private static DataSource.Factory observe(DataSource.Factory factory,PlaybackStall.Track track,PlaybackDiagnostics.Transfer timing){
        TransferListener listener=new TransferListener(){
            @Override public void onTransferInitializing(DataSource s,DataSpec spec,boolean network){track.opening(spec.position);}
            @Override public void onTransferStart(DataSource s,DataSpec spec,boolean network){}
            @Override public void onTransferEnd(DataSource s,DataSpec spec,boolean network){track.ended();}
            @Override public void onBytesTransferred(DataSource s,DataSpec spec,boolean network,int bytes){
                if(bytes>0){
                    long now=SystemClock.elapsedRealtime();
                    track.received(now,bytes);timing.bytes(now);
                }
            }
        };
        return ()->{DataSource source=factory.createDataSource();source.addTransferListener(listener);return source;};
    }
    private int routes(){
        Streams.Track video=media==null?null:media.videos.get(selected);
        if(video==null)return 0;
        return PlaybackStall.routes(video.urls.size(),media.audios.isEmpty()?0:media.audios.get(audio).urls.size());
    }
    // Live window positions move as old segments expire. Only count media ahead of the playhead.
    private long bufferedMs(){return live?engine.getTotalBufferedDuration():engine.getBufferedPosition();}
    private void restartBufferClock(){
        cancelProbe();lastProbeAt=0;
        if(stall!=null)stall.restart(SystemClock.elapsedRealtime(),bufferedMs());
    }
    private void cancelProbe(){
        probeImmediately=false;
        if(probe!=null){probe.cancel();probe=null;}
    }
    PlaybackProbe checkCastUrl(String url){
        // Probe a small MP4 range with no login headers. The receiver will stream it directly.
        return new PlaybackProbe(transport,new okhttp3.Headers.Builder().build(),0,false,url,0,null,0);
    }
    private int availableRoute(int from){
        Streams.Track sound=media.audios.isEmpty()?null:media.audios.get(audio);
        return availableRoute(media.videos.get(selected),sound,from);
    }
    private int availableRoute(Streams.Track video,Streams.Track sound,int from){
        int size=PlaybackStall.routes(video.urls.size(),sound==null?0:sound.urls.size());
        for(int i=from;i<size;i++){
            if(videoRoutes.allows(video.at(i))&&(sound==null||audioRoutes.allows(sound.at(i))))return i;
        }
        return -1;
    }
    // The first HLS playlist can already have committed to its second CDN.
    private void recordPlaylistWinner(){
        if(livePlaylist==null||!livePlaylist.backupWon||mirror!=0)return;
        cancelProbe();
        Streams.Track video=media.videos.get(selected);
        videoRoutes.leave(video.at(0),video.at(1));mirror=1;stayHls=true;
        diagnostics.playlistBackup();
    }
    private PlaybackProbe probeRoute(int from,boolean audioOnly){
        Streams.Track video=media.videos.get(selected);
        Streams.Track sound=media.audios.isEmpty()?null:media.audios.get(audio);
        for(int i=availableRoute(from);i>=0;i=availableRoute(i+1)){
            String v=video.at(i),s=sound==null?null:sound.at(i);
            if(audioOnly||!directLive&&v.equals(video.at(mirror)))v=null;
            if(s!=null&&s.equals(sound.at(mirror)))s=null;
            // A healthy audio backup says nothing about an unchanged, stalled video URL.
            if(v==null&&!audioOnly&&stall.video.blockedSince(stall.activityAt()))continue;
            if(s==null&&sound!=null&&stall.audio.blockedSince(stall.activityAt()))continue;
            if(v!=null||s!=null)return new PlaybackProbe(transport,mediaHeaders,i,live,
                v,stall.video.offset(),s,stall.audio.offset());
        }
        return null;
    }
    // A first frame can precede STATE_READY. Watch buffering through startup, seeks and stalls.
    private long checkBuffering(long normalDelay){
        if(stall==null)return normalDelay;
        recordPlaylistWinner();
        int state=engine.getPlaybackState();
        boolean waitingForKeyframe=(directLive||advancedLive()&&state==Player.STATE_READY)
            &&!firstFrame&&!listening;
        boolean waitingForPicture=!live&&!firstFrame&&!listening;
        if((state!=Player.STATE_BUFFERING&&!waitingForKeyframe&&!(waitingForPicture&&state==Player.STATE_READY))||!engine.getPlayWhenReady()
                ||!prepared||waiting||finished||identity!=Session.active||casting.active()||chrome.seeking()
                ||engine.getPlaybackSuppressionReason()!=Player.PLAYBACK_SUPPRESSION_REASON_NONE){
            cancelProbe();stall.reset();return normalDelay;
        }
        long now=SystemClock.elapsedRealtime();
        long pictureLeft=Long.MAX_VALUE;
        if(waitingForPicture){
            pictureLeft=stall.frame.remainingMs(now,state==Player.STATE_READY,engine.getTotalBufferedDuration());
            if(state==Player.STATE_READY){
                // Media is ready. Changing the host of the identical bitstream cannot fix a decoder.
                if(pictureLeft==0){
                    diagnostics.end(now,"就绪后未出画");
                    if(!replaceDecoder(true,false))routesExhausted();
                }
                return 250;
            }
        }else stall.frame.reset();
        boolean probePicture=waitingForPicture&&stall.frame.probeDue(now);
        boolean audioOnly=listening&&!media.audios.isEmpty();
        long left=waitingForKeyframe?stall.flvFirstFrameMs(now):
                stall.remainingMs(now,bufferedMs(),audioOnly);
        long idle=now-stall.activityAt();
        if(waitingForKeyframe&&left<=0&&fallbackLiveDecoder(true))return 250;
        if(probe!=null&&!probePicture&&stall.activityAt()>probe.started)cancelProbe();
        // Start alongside a rebuffer. Avoid probing on every ordinary open or quick seek.
        if(probe==null&&(probeImmediately||probePicture||PlaybackStall.shouldProbe(idle,now-lastProbeAt,left))){
            probeImmediately=false;
            probe=probeRoute(directLive?0:mirror+1,audioOnly);
            if(probe!=null)lastProbeAt=now;
        }
        if(probe!=null&&probe.finished()&&!probe.verified()&&probe.route+1<routes()){
            PlaybackProbe next=probeRoute(probe.route+1,audioOnly);
            if(next!=null){probe.cancel();probe=next;}
        }
        PlaybackStall.Decision action=PlaybackStall.buffering(left,idle,probe,pictureLeft);
        if(action==PlaybackStall.Decision.WAIT&&waitingForPicture&&!actualPlayback&&seekStarted<0
                &&probe!=null&&probe.verified()){
            Streams.Track v=media.videos.get(selected),s=media.audios.isEmpty()?null:media.audios.get(audio);
            if(stall.replaceSilentStart(idle,probe,!v.at(probe.route).equals(v.at(mirror)),
                    s!=null&&!s.at(probe.route).equals(s.at(mirror))))action=PlaybackStall.Decision.SWITCH;
        }
        if(action!=PlaybackStall.Decision.WAIT){
            boolean v=stall.video.awaitingFirstByte(),s=stall.audio.awaitingFirstByte();
            String reason=v&&s?"音视频未收首包":v?"视频未收首包":s?"音频未收首包":
                pictureLeft<=0?"首帧等待超时":"缓冲无进展";
            diagnostics.end(now,reason+(action==PlaybackStall.Decision.SWITCH?"，备用已验证":""));
        }
        switch(action){
            case WAIT: return left>0?Math.min(250,left):150;
            case SWITCH: moveToRoute(probe.route);break;
            case RENEW: routesExhausted();break;
        }
        return 250;
    }
    private long recoveryPosition(){
        long current=engine.getCurrentPosition();
        return firstFrame||listening||live?current:seekWhenReady;
    }
    private void moveToRoute(int next){
        diagnostics.switched();
        Streams.Track video=media.videos.get(selected);
        Streams.Track sound=media.audios.isEmpty()?null:media.audios.get(audio);
        for(int i=directLive?0:mirror;i<next;i++){
            videoRoutes.leave(video.at(i),video.at(next));
            if(sound!=null)audioRoutes.leave(sound.at(i),sound.at(next));
        }
        if(live)stayHls=true;
        mirror=next;
        switchSource(live?0:recoveryPosition(),true,true);
    }
    // A terminal player error cannot recover on the existing connection.
    private void switchToBackup(){
        recordPlaylistWinner();
        int from=directLive?0:mirror+1;
        if(probe!=null)from=probe.route+(probe.finished()&&!probe.verified()?1:0);
        int next=availableRoute(from);
        if(next>=0)moveToRoute(next);
        else routesExhausted();
    }
    private void routesExhausted(){
        cancelProbe();
        if(live){
            if(renewed){if(!fallbackLiveDecoder(requestedPlay))liveUnavailable("直播线路暂时无法播放");}
            else requestLiveStream(selected,LiveUpdate.RECOVER);
            return;
        }
        int http=httpStatus(engine.getPlayerError());
        boolean episode=item().episodeId>0;
        if(renewed){
            videoUnavailable(http>0?"媒体服务返回 HTTP "+http:"视频线路暂时无法播放");
            return;
        }
        boolean expired=episode&&(http==403||http==410)&&(actualPlayback||firstFrame);
        boolean compatible=!media.protectedPlayback&&!expired&&PlaybackPolicy.compatibleFormat(episode,media.progressive,actualPlayback,http);
        requestVideoStream(selected,compatible?VideoUpdate.COMPATIBLE:VideoUpdate.RENEW);
    }
    private void recoverWhenPlaying(boolean play){
        if(!play||!canPlay()||casting.active()){
            cancelProbe();backupPending=true;stall=null;busy.setVisibility(GONE);return;
        }
        switchToBackup();
    }
    private void resumeEngine(){
        if(backupPending){backupPending=false;switchToBackup();}
        else engine.play();
    }
    void switchSource(long ms,boolean play){switchSource(ms,play,false);}
    private void switchSource(long ms,boolean play,boolean automatic){
        if(disposed||media==null||!media.videos.containsKey(selected))return;
        if(media.protectedPlayback&&(identity==null||identity!=Session.active)){open();return;}
        protectOutput(media.protectedPlayback);
        cancelProbe();automaticSource=automatic;
        int route=availableRoute(mirror);
        if(route<0){
            if(live)liveUnavailable("直播线路暂时无法播放");
            else videoUnavailable("视频线路暂时无法播放");
            return;
        }
        mirror=route;
        String direct=live&&!stayHls&&!advancedLive()&&mirror==0?media.liveDirect.get(selected):null;
        directLive=direct!=null;
        Streams.Track video=media.videos.get(selected);
        if(automatic)buffer.interrupt();else buffer.reset();
        streamBitrate=Math.max(0,video.bps);
        if(streamBitrate>0&&!media.audios.isEmpty())streamBitrate+=Math.max(0,media.audios.get(audio).bps);
        Map<String,String> headers=streamHeaders(live,!live&&!local&&!media.progressive);
        mediaHeaders=okhttp3.Headers.of(headers);
        livePlaylist=live&&!directLive&&!stayHls&&mirror==0&&video.urls.size()>1
            ?new LivePlaylist(transport,video.at(0),video.at(1),150):null;
        backupPending=false;
        // The final route also needs a deadline, including a single-URL stream after renewal.
        stall=local?null:new PlaybackStall();
        long now=SystemClock.elapsedRealtime();
        if(firstPrepare<0)firstPrepare=now;
        PlaybackDiagnostics.Attempt attempt=local?null:diagnostics.begin(now,route+1,routes(),video.family(),!media.audios.isEmpty());
        MediaSource source=file(headers,direct!=null?direct:video.at(route),stall==null?null:stall.video,
            attempt==null?null:attempt.video);
        if(!media.audios.isEmpty()){
            Streams.Track sound=media.audios.get(audio);
            source=new MergingMediaSource(true,true,source,file(headers,sound.at(mirror),stall.audio,attempt.audio));
        }
        keepPlaying=requestedPlay=play;seekWhenReady=Math.max(0,ms);waiting=false;
        alert.setVisibility(GONE);busy.setVisibility(VISIBLE);finished=false;
        prepared=true;ready=false;firstFrame=false;seekStarted=-1;
        if(!live&&canDanmaku())barrage.resetClock();
        engine.setMediaSource(source,live?C.TIME_UNSET:seekWhenReady);engine.setPlaybackSpeed(live?1f:rate);
        engine.setPlayWhenReady(keepPlaying&&canPlay());engine.prepare();
        restartBufferClock();
        chrome.refresh();
        if(!automatic&&(!play||generation!=1||owner.plain))chrome.show(true);
        keepScreen();
    }
    @Override public void onEvents(Player player,Player.Events events){if(!disposed)controls.update();}
    @Override public void onPlaybackStateChanged(int state){
        if(disposed)return;
        if(state==Player.STATE_BUFFERING){
            busy.setVisibility(VISIBLE);restartBufferClock();
            probeImmediately=ready&&actualPlayback&&seekStarted<0;
            if(probeImmediately&&!live&&!local&&prepared&&!waiting&&!listening&&!held&&!chrome.seeking()
                    &&!casting.active()&&engine.getPlayWhenReady()
                    &&engine.getPlaybackSuppressionReason()==Player.PLAYBACK_SUPPRESSION_REASON_NONE)
                buffer.rebuffer(SystemClock.elapsedRealtime());
        }else cancelProbe();
        if(state==Player.STATE_READY){
            recordPlaylistWinner();
            ready=true;busy.setVisibility(!live&&!local&&!listening&&!firstFrame&&engine.getPlayWhenReady()?VISIBLE:GONE);
            owner.playbackSettled();
            if(listening&&!hasAudio())stopListening();
            if(duration()>0&&!live)item().duration=duration();
            if(!automaticSource&&!firstFrame&&!actualPlayback&&!live){
                if(seekWhenReady>=2000)note("已继续播放至 "+time((int)(seekWhenReady/1000)));
                else if(!local&&target>0&&selected<target)note("当前可用最高 "+media.label(selected,true));
            }
            chrome.refresh();showForMoment();
        }
        if(state==Player.STATE_ENDED&&!finished){
            if(live&&(!ready||!actualPlayback||directLive&&!firstFrame&&!listening)){
                if(!waiting)recoverWhenPlaying(requestedPlay);
                return;
            }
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
    void liveOutput(boolean playing,boolean output){
        if(disposed||!live||media==null||!media.live)return;
        if(liveVisit.begin(media.roomId,playing,output))a.history.liveStarted(media.roomId,identity);
    }
    @Override public void onIsPlayingChanged(boolean playing){
        if(disposed)return;
        if(!playing)barrage.freeze();
        else if(!listening)syncBarrageClock();
        if(playing){
            sampleBuffer();
            if(startup!=null)startup.playing(SystemClock.elapsedRealtime());
            playingSince=SystemClock.elapsedRealtime();
            actualPlayback=true;keepPlaying=true;showForMoment();
            if(live)liveOutput(true,firstFrame||listening);
        }
        else if(!engine.getPlayWhenReady()&&prepared&&!finished){checkpoint(false);if(foreground)chrome.show(true);}
        keepScreen();chrome.refresh();
    }
    @Override public void onPlayWhenReadyChanged(boolean p,int why){
        if(disposed)return;
        if(!p)buffer.interrupt();
        if(!waiting&&!live&&!local&&!listening&&!firstFrame&&engine.getPlaybackState()==Player.STATE_READY)
            busy.setVisibility(p?VISIBLE:GONE);
        if(stall!=null)stall.frame.reset();
        restartBufferClock();
        if(canPlay())keepPlaying=p;
        if(!p&&(why==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS||
                why==Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY||
                why==Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE))keepPlaying=requestedPlay=false;
        chrome.refresh();keepScreen();
    }
    @Override public void onRenderedFirstFrame(){
        if(disposed||!prepared)return;
        if(!firstFrame){
            if(live)restartBufferClock();
            else if(stall!=null){stall.frame.reset();cancelProbe();}
        }
        long now=SystemClock.elapsedRealtime();
        if(!firstFrame&&startup!=null)startup.firstFrame(firstPrepare,now);
        if(!firstFrame&&diagnostics.current()!=null)diagnostics.current().frame(now);
        if(seekStarted>=0){lastSeekMs=now-seekStarted;seekStarted=-1;}
        firstFrame=true;cover.setVisibility(GONE);
        if(!waiting&&engine.getPlaybackState()==Player.STATE_READY)busy.setVisibility(GONE);
        if(live)liveOutput(engine.isPlaying(),true);
    }
    @Override public void onVideoSizeChanged(VideoSize v){
        if(v.height>0&&v.width>0){ratio=v.width*v.pixelWidthHeightRatio/v.height;fit();}
    }
    private static int httpStatus(PlaybackException error){
        for(Throwable cause=error;cause!=null;cause=cause.getCause())
            if(cause instanceof HttpDataSource.InvalidResponseCodeException)return ((HttpDataSource.InvalidResponseCodeException)cause).responseCode;
        return 0;
    }
    private boolean advancedLive(){
        if(!live||media==null)return false;
        Streams.Track t=media.videos.get(selected);
        return t!=null&&!"avc".equals(t.family());
    }
    // Same tier first. A room can return a different current_qn for each codec.
    private boolean fallbackLiveDecoder(boolean play){
        // A direct FLV failure still has its own same-tier HLS fallback.
        if(!advancedLive()||waiting||casting.active())return false;
        return replaceDecoder(play,true);
    }
    private boolean replaceDecoder(boolean play,boolean allowLower){
        Streams.Track previous=media.videos.get(selected);
        if(previous==null)return false;
        Streams.Track sound=media.audios.isEmpty()?null:media.audios.get(audio);
        failedDecoders.add(previous.decoderKey());
        Streams.Track next=media.decoderChoice(selected,failedDecoders,allowLower,t->availableRoute(t,sound,0)>=0);
        if(next==null){
            // A missing image alone doesn't prove the last decoder failed. Allow one fresh URL.
            if(!allowLower)failedDecoders.remove(previous.decoderKey());
            return false;
        }
        long ms=live?0:recoveryPosition();
        if(live)stayHls=true;
        media.videos.put(next.id,next);
        selected=next.id;mirror=0;switchSource(ms,play,true);
        return true;
    }
    @Override public void onPlayerError(PlaybackException error){
        if(disposed||media==null)return;
        if(!local&&identity!=Session.active){open();return;}
        int status=httpStatus(error);
        diagnostics.end(SystemClock.elapsedRealtime(),status>0?"HTTP "+status:"播放器错误 "+error.errorCode);
        if(media.protectedPlayback&&error.errorCode>=6000&&error.errorCode<7000){
            stall=null;cancelProbe();engine.stop();
            fail("未能取得此影片的受保护播放许可",this::open);return;
        }
        long ms=recoveryPosition();
        boolean play=requestedPlay||keepPlaying||engine.getPlayWhenReady();
        boolean io=error.errorCode>=2000&&error.errorCode<3000;
        if(live&&error.errorCode>=3000&&error.errorCode<5000&&fallbackLiveDecoder(play))return;
        if(!local&&!live&&(!prepared||waiting&&renewed))return;
        if(!local&&(io||live&&(directLive||error.errorCode>=3000&&error.errorCode<4000
                ||error.errorCode==PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW))){
            if(prepared&&!waiting)recoverWhenPlaying(play);
            return;
        }
        boolean audioFailure=error instanceof ExoPlaybackException ex&&ex.rendererFormat!=null
            &&MimeTypes.isAudio(ex.rendererFormat.sampleMimeType);
        if(!live&&!local&&!waiting&&!listening&&!audioFailure&&error.errorCode>=4000&&error.errorCode<5000
                &&replaceDecoder(play,true))return;
        int http=httpStatus(error);
        String msg=http>0?"媒体服务返回 HTTP "+http:"播放失败（"+error.errorCode+"）";
        if(!local&&!live&&renewed){videoUnavailable(msg);return;}
        checkpoint(false);item().position=(int)(ms/1000);
        fail(local?"本机视频读取失败，点按重试":msg+"，点按重试",this::open);
    }
    private void videoUnavailable(String reason){
        long ms=prepared?recoveryPosition():seekWhenReady;
        checkpoint(false);item().position=(int)(ms/1000);seekWhenReady=ms;
        stall=null;backupPending=false;prepared=ready=false;
        engine.stop();
        fail(reason,()->{
            if(identity!=Session.active){open();return;}
            keepPlaying=requestedPlay=true;
            failedDecoders.clear();
            requestVideoStream(selected,VideoUpdate.RENEW);
        });
    }
    private enum VideoUpdate { QUALITY, RENEW, COMPATIBLE }
    private void requestVideoStream(int quality,VideoUpdate update){
        boolean recover=update!=VideoUpdate.QUALITY,mp4=media.progressive||update==VideoUpdate.COMPATIBLE;
        stopPending();int stamp=++generation;Clip clip=Clip.decode(item().encode());
        // Count the lookup even if the old source recovers before the reply arrives.
        if(recover){renewed=true;diagnostics.renew();}
        waiting=true;busy.setVisibility(VISIBLE);alert.setVisibility(GONE);
        job=owner.playbackRequest(()->recover?Streams.renewVideo(clip,quality,mp4,videoSource):Streams.mp4(clip,quality),result->{
            if(stamp!=generation||disposed)return;
            if(identity!=Session.active){open();return;}
            if(!finishVideoRequest(recover))return;
            item().noCast|=clip.noCast;
            boolean desired=recover?requestedPlay:intent();
            long start=recover&&prepared?recoveryPosition():playhead();
            int next=recover?quality:Quality.floor(quality,result.videos.keySet());
            if(next<=0){note("没有对应或更低的可用档位");return;}
            if(media.progressive){
                result.advertised.addAll(media.advertised);
                if(!recover){
                    if(next!=quality)result.advertised.remove(quality);
                    for(Streams.Track track:media.videos.values())result.videos.putIfAbsent(track.id,track);
                }
            }
            if(clip.episodeId<=0&&result.progressive){
                mobileOwner=contentKey();preferMobileUntil=SystemClock.elapsedRealtime()+300000;
            }
            int track=0;
            if(recover&&!media.audios.isEmpty()){
                int id=media.audios.get(audio).id;
                for(int i=0;i<result.audios.size();i++)if(result.audios.get(i).id==id){track=i;break;}
                for(Streams.Track sound:result.audios)audioRoutes.preferRemaining(sound.urls);
            }
            if(recover&&!failedDecoders.isEmpty()){
                Streams.Track sound=result.audios.isEmpty()?null:result.audios.get(track);
                Streams.Track choice=result.decoderChoice(next,failedDecoders,false,t->availableRoute(t,sound,0)>=0);
                if(choice==null){videoUnavailable("当前画质没有可用的编码");return;}
                result.videos.put(next,choice);
            }
            media=result;mirror=0;audio=track;selected=next;
            if(!recover)renewed=false;
            if(clip.episodeId>0)item().skips=result.skips.fallback(item().skips);
            switchSource(start,desired,recover);
            if(!recover)note(selected==quality?"已切换至 "+result.label(selected,true):"本次可用最高 "+result.label(selected,true));
        },s->{
            if(stamp!=generation||disposed)return;
            if(identity!=Session.active){open();return;}
            if(!finishVideoRequest(recover))return;
            if(recover)videoUnavailable(s);else note(s);
        });
    }
    private boolean finishVideoRequest(boolean recover){
        waiting=false;
        busy.setVisibility(engine.getPlaybackState()==Player.STATE_BUFFERING?VISIBLE:GONE);
        // A slow original stream can resume while the replacement URL is being fetched.
        return !recover||!prepared||(!finished&&!casting.active()
            &&(engine.getPlaybackState()!=Player.STATE_READY||!firstFrame&&!listening));
    }
    private void fail(String s,Runnable retry){
        diagnostics.fail(SystemClock.elapsedRealtime());
        if(casting.changingItem())casting.reset();
        cancelProbe();
        if(live&&media==null&&owner.livePanel!=null)owner.livePanel.room(item().aid);
        engine.pause();prepared=false;leaveListening();
        waiting=false;busy.setVisibility(GONE);cover.setAlpha(.38f);
        alert.setText(s.contains("点按")?s:s+"\n点按重试");alert.setVisibility(VISIBLE);
        click(alert,()->{
            if(startup!=null&&!startup.complete()){
                long now=SystemClock.elapsedRealtime();
                startup=new PlaybackStart(now,now);firstPrepare=-1;
            }
            alert.setVisibility(GONE);cover.setAlpha(1);retry.run();
        });
        chrome.show(true);setKeepScreenOn(false);
        owner.playbackSettled();
    }
    void keepScreen(){setKeepScreenOn((foreground||inPip)&&!finished&&engine.getPlayWhenReady()&&engine.getPlaybackState()!=Player.STATE_IDLE);}
    void play(boolean on){
        if(disposed||on&&!canPlay())return;
        if(on&&casting.active()){casting.show();return;}
        if(on&&live&&liveAfterCast){auto=true;open();return;}
        transportRevision++;
        if(on&&finished){finished=false;jumps.reset();buffer.reset();engine.seekTo(0);resetBarrageClock();actualPlayback=false;lastMark=-1;}
        keepPlaying=requestedPlay=on;if(!prepared){if(!waiting&&on)alert.performClick();return;}
        if(on){resumeEngine();startTicker();showForMoment();}else{engine.pause();checkpoint(false);chrome.show(true);}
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
        buffer.interrupt();
        if(stall!=null)stall.frame.reset();
        engine.seekTo(safe);lastPosition=seekWhenReady=safe;restartBufferClock();
        resetBarrageClock();captions.time(safe);
        if(actualPlayback)checkpoint(false);
        showForMoment();return true;
    }
    void castStarted(){
        buffer.reset();
        play(false);
        if(live){
            stopPending();liveQualityRequest++;waiting=false;busy.setVisibility(GONE);
            keepPlaying=requestedPlay=false;engine.stop();
        }
    }
    void castReturned(int seconds){
        if(live){
            // Live playlists expire while the TV is playing. Reload the live edge on
            // the next local play, never seek the handset to the TV's elapsed time.
            liveAfterCast=true;
            return;
        }
        if(deferredCast&&!disposed&&media!=null&&identity==Session.active){
            deferredCast=false;switchSource(Math.max(0,seconds)*1000L,false);return;
        }
        if(disposed||!prepared)return;
        actualPlayback=false;lastMark=-1;
        finished=false;long ms=Math.max(0,seconds)*1000L;
        if(engine.isCurrentMediaItemSeekable()){
            engine.seekTo(ms);lastPosition=seekWhenReady=ms;restartBufferClock();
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
        if(live&&identity==null&&Session.active==null&&selected>0){
            Streams room=media;
            Panels.guestLive(owner,room,()->selected,qn->chooseLiveQuality(qn,lib.yes("rememberQuality")),
                this::defaults,()->!disposed&&media==room&&owner.current()&&!casting.active());
            return;
        }
        List<Integer> ids=new ArrayList<>(live||media.progressive?media.advertised:media.videos.keySet());
        String[] titles=new String[ids.size()+1];
        for(int i=0;i<ids.size();i++)titles[i]=media.label(ids.get(i),false);
        Panels.quality(a,live,titles,()->{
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
        if(waiting&&renewed&&selected==quality)return;
        if(waiting){stopPending();generation++;waiting=false;busy.setVisibility(GONE);}
        if(media.progressive&&!media.videos.containsKey(quality)&&media.advertised.contains(quality)){
            if(remember)lib.p.edit().putInt(prefKey,quality).apply();
            requestVideoStream(quality,VideoUpdate.QUALITY);return;
        }
        if(!media.videos.containsKey(quality))return;
        if(remember&&!local&&!live)lib.p.edit().putInt(prefKey,quality).apply();
        target=quality;
        if(selected==quality&&prepared){note("当前为 "+media.label(quality,true));return;}
        long ms=playhead();boolean play=intent();selected=quality;mirror=0;renewed=false;
        switchSource(ms,play);note("已切换至 "+media.label(selected,true));
    }
    private void chooseLiveQuality(int quality){chooseLiveQuality(quality,false);}
    private void chooseLiveQuality(int quality,boolean remember){
        if(!media.advertised.contains(quality))return;
        if(remember)lib.p.edit().putInt(LiveQuality.DEFAULT,quality).apply();
        requestLiveStream(quality,LiveUpdate.QUALITY);
    }
    void refreshLive(){
        if(!live||disposed||locked||!owner.current()||casting.active())return;
        long now=SystemClock.elapsedRealtime();
        if(waiting||now<nextLiveRefresh)return;
        nextLiveRefresh=now+1200;
        showForMoment();
        chrome.liveRefresh.setRotation(0);
        chrome.liveRefresh.animate().rotation(360).setDuration(600).start();
        if(owner.livePanel!=null)owner.livePanel.reconnect();
        if(media==null||selected<=0||identity!=Session.active){open();return;}
        requestLiveStream(selected,LiveUpdate.REFRESH);
    }
    private enum LiveUpdate { QUALITY, REFRESH, RECOVER }
    private void liveUnavailable(String reason){
        stall=null;backupPending=false;prepared=false;
        engine.stop();
        fail(reason,()->{auto=true;open();});
    }
    private boolean stillNeedsRecovery(){
        if(engine.isPlaying())return false;
        if(requestedPlay&&canPlay()&&!casting.active())return true;
        // A pause or background transition during the lookup takes precedence over the reply.
        backupPending=engine.getPlaybackState()==Player.STATE_IDLE||engine.getPlaybackState()==Player.STATE_ENDED;
        return false;
    }
    private void requestLiveStream(int quality,LiveUpdate update){
        // Keep playing the current stream until the new room response has a usable track.
        recordPlaylistWinner();cancelProbe();
        boolean refresh=update!=LiveUpdate.QUALITY,recover=update==LiveUpdate.RECOVER;
        if(refresh)diagnostics.renew();
        int request=++liveQualityRequest,stamp=generation;
        if(waiting){stopPending();finishLiveRequest();}
        if(!refresh&&selected==quality&&prepared){target=quality;note("当前为 "+currentQuality());return;}
        int action=transportRevision;
        boolean restart=refresh&&(finished||!prepared&&requestedPlay);
        Streams previous=media;
        waiting=true;busy.setVisibility(VISIBLE);
        job=owner.playbackRequest(()->recover?previous.renewLive(quality,liveSource):previous.changeLiveQuality(quality,liveSource),result->{
            if(disposed||generation!=stamp||request!=liveQualityRequest)return;
            if(identity!=Session.active){open();return;}
            finishLiveRequest();
            if(recover&&!stillNeedsRecovery())return;
            int next=Quality.floor(quality,result.videos.keySet());
            if(next<=0){
                if(engine.getPlaybackState()==Player.STATE_IDLE||engine.getPlaybackState()==Player.STATE_ENDED)
                    liveUnavailable("当前直播画质暂不可用");
                else note("没有对应或更低的画质，已保留当前画质");
                return;
            }
            boolean play=recover||(canPlay()?intent():keepPlaying);
            if(restart&&action==transportRevision)play=true;
            if(!failedDecoders.isEmpty()){
                Streams.Track choice=result.decoderChoice(next,failedDecoders,false,t->availableRoute(t,null,0)>=0);
                if(choice==null){
                    if(recover)liveUnavailable("该档直播暂未提供兼容编码");else note("已保留当前画质");
                    return;
                }
                result.videos.put(next,choice);
            }
            media=result;target=quality;selected=next;mirror=0;renewed=recover;
            liveAfterCast=false;
            switchSource(0,play,recover);
            if(!recover&&(!refresh||next!=quality))note((next==quality?"已切换至 ":"本次可用最高 ")+currentQuality());
        },message->{
            if(disposed||generation!=stamp||request!=liveQualityRequest)return;
            if(identity!=Session.active){open();return;}
            finishLiveRequest();
            if(recover){if(stillNeedsRecovery()&&!fallbackLiveDecoder(requestedPlay))liveUnavailable(message);}
            else if(engine.getPlaybackState()==Player.STATE_IDLE||engine.getPlaybackState()==Player.STATE_ENDED)
                liveUnavailable(message);
            else note(message);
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
            if(waiting){stopPending();generation++;waiting=false;}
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
        if(secureSurface){note("受保护的影片不支持画面镜像");return;}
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
        if(media!=null)text.append("   ·   ").append(live?(directLive?"FLV":"HLS"):local?"本地":media.progressive?"MP4":media.audios.isEmpty()?"渐进式":"DASH");
        text.append("\n\n当前画质    ").append(currentQuality());
        if(item().offlineVideo())text.append("\n离线弹幕    ").append(item().cacheDanmaku<0?"未缓存":item().cacheDanmaku+" 条");
        if(!local&&!live)text.append("\n默认画质    ").append(Quality.badge(Streams.setting(lib,prefKey)));
        if(!local&&media!=null){
            String lookup=media.lookupInfo(selected);
            if(!lookup.isEmpty())text.append('\n').append(lookup);
        }
        if(v!=null){
            text.append("\n视频尺寸    ").append(v.width).append(" × ").append(v.height);
            if(v.frameRate>0)text.append("   ").append(Math.round(v.frameRate)).append(" fps");
            if(v.sampleMimeType!=null)text.append("\n视频编码    ").append(MimeTypes.VIDEO_AV1.equals(v.sampleMimeType)
                ?"AV1":v.sampleMimeType.replace("video/","").toUpperCase(Locale.ROOT));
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
        int count=routes();
        if(!local&&count>0){
            text.append("\n当前线路    ").append(mirror+1).append(" / ").append(count);
            if(!media.audios.isEmpty()){
                text.append("\n可用地址    视频 ").append(media.videos.get(selected).urls.size())
                    .append(" 条 · 音频 ").append(media.audios.get(audio).urls.size()).append(" 条");
            }
        }
        if(startup!=null&&startup.playMs()>=0)text.append("\n打开至起播    ").append(startup.playMs()).append(" ms");
        if(startup!=null&&startup.complete()){
            text.append("\n首帧耗时    ").append(startup.totalMs()).append(" ms");
            text.append("\n页面准备    ").append(startup.detailsMs()).append(" ms");
            text.append("\n片源与续播    ").append(startup.sourceMs()).append(" ms");
            text.append("\n播放器准备    ").append(startup.playerMs()).append(" ms");
            if(livePlaylist!=null&&livePlaylist.elapsedMs>=0)
                text.append("\n直播清单    ").append(livePlaylist.elapsedMs).append(" ms · ")
                    .append(livePlaylist.backupWon?"备用线路":"主线路");
        }else if(startup!=null&&!listening&&!local){
            long end=diagnostics.until(SystemClock.elapsedRealtime());
            text.append("\n首帧状态    ").append(diagnostics.failed()?"失败":!prepared?"等待片源":engine.getPlayWhenReady()?"等待出画":"未播放");
            text.append("\n已用时间    ").append(startup.elapsedMs(end)).append(" ms");
            text.append("\n页面准备    ").append(startup.detailsMs()).append(" ms");
            text.append("\n片源与续播    ").append(startup.waitingMs(firstPrepare<0?end:firstPrepare)).append(" ms");
            if(firstPrepare>=0)text.append("\n播放器准备    ").append(end-firstPrepare).append(" ms");
        }
        if(lastSeekMs>=0)text.append("\n上次跳转首帧    ").append(lastSeekMs).append(" ms");
        text.append("\n已缓冲    ").append(Math.max(0,engine.getTotalBufferedDuration()/1000)).append(" 秒");
        if(!live&&!local&&media!=null){
            PlaybackBuffer.Level level=buffer.level();
            text.append("\n缓冲策略    ").append(level.label).append(" · 目标 ").append(level.forwardMs/1000).append(" 秒");
            text.append("\n卡顿后恢复    缓冲 ").append(level.resumeMs/1000).append(" 秒");
        }
        diagnostics.append(text);
        boolean side=Panels.landscapePlayer(a);
        TextView desc=multi(text(a,text.toString(),14,side?WHITE:ink),Integer.MAX_VALUE);
        desc.setEllipsize(null);desc.setLineSpacing(dp(5),1);pad(desc,20,12,20,16);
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
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        super.onLayout(changed,left,top,right,bottom);
        // A new video size or zoom mode can relayout just the output, not the controls.
        chrome.positionSpeedHint(output.getTop(),output.getBottom());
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
        if(on){if(keepPlaying)resumeEngine();startTicker();controls.update();}
        else if(a.foreground)resume();else postDelayed(()->{if(!disposed&&!a.foreground&&!inPip)suspend();},300);
    }
    // stop() frees the decoder and buffer but keeps the media and its exact position.
    void park(){
        if(disposed||parked||canPlay()||!prepared||finished||casting.active()||backupPending)return;
        parked=true;engine.stop();
    }
    void resume(){
        if(disposed)return;
        if(parked){
            parked=false;
            if(prepared&&identity==Session.active)engine.prepare();
        }
        foreground=true;casting.resume();visualMode();captions.resume();startTicker();
        if(sequence.timedOut(SystemClock.elapsedRealtime()))halt.run();
        if(prepared&&keepPlaying&&!finished&&!casting.active())resumeEngine();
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
        buffer.reset();
        engine.setTrackSelectionParameters(engine.getTrackSelectionParameters().buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,!on).build());
        engine.setWakeMode(on?C.WAKE_MODE_NONE:C.WAKE_MODE_LOCAL);
    }
    private void visualMode(){
        if(!listening)return;
        if(!firstFrame&&prepared)seekWhenReady=engine.getCurrentPosition();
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
        cancelProbe();removeCallbacks(tick);removeCallbacks(dismiss);
        barrage.freeze();chrome.resetTouch();chrome.resetBrightness();setKeepScreenOn(false);
        boolean home=!a.foreground&&owner.current()&&!a.isFinishing()&&!a.isDestroyed()&&!passing;
        if(home&&backgroundEnabled()&&prepared&&keepPlaying&&hasAudio()&&!casting.active()&&ListeningService.owns(controls)){
            listening=true;trackVideo(false);startTicker();
        }else{
            visualMode();engine.pause();
        }
        controls.update();
    }
    void stopPending(){cancelProbe();if(job!=null)job.cancel(true);}
    void retire(){
        if(disposed)return;
        closeOptions();casting.release();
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
