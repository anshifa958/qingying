package dev.qingying.viewer;

import android.app.PictureInPictureParams;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.util.Rational;
import androidx.media3.common.Player;
import static android.media.session.PlaybackState.*;

/** One media session controls the visible player and optional background audio. */
final class PlaybackControls {
    final NativePlayer p;
    final MainActivity a;
    private final boolean pipAvailable;
    private MediaSession session;
    private String lastTitle="";
    private long lastDuration=-1;
    private boolean closed,armed;
    private final Rect lastRect=new Rect();
    private int lastWidth;

    PlaybackControls(NativePlayer p){
        this.p=p;a=p.a;
        pipAvailable=a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }
    private boolean visible(){return !closed&&p.owner.current()&&(p.canPlay()||p.entered);}
    MediaSession.Token token(){return session==null?null:session.getSessionToken();}
    private void connect(){
        if(session!=null||closed)return;
        session=new MediaSession(a,"QingYing");
        session.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){if(visible())p.play(true);}
            @Override public void onPause(){if(visible())p.play(false);}
            @Override public void onStop(){if(visible())p.stopListening();}
            @Override public void onSeekTo(long ms){if(visible()&&!p.live)p.seek(ms);}
            @Override public void onSkipToNext(){if(visible())p.owner.step(1);}
            @Override public void onSkipToPrevious(){if(visible())p.owner.step(-1);}
            @Override public void onFastForward(){if(visible())p.seek(p.engine.getCurrentPosition()+10000);}
            @Override public void onRewind(){if(visible())p.seek(p.engine.getCurrentPosition()-10000);}
        },Bili.MAIN);
    }
    void update(){
        if(closed||p.passing)return;
        boolean enabled=visible()&&p.engine.getPlaybackState()!=Player.STATE_IDLE&&!p.casting.active();
        if(!enabled){
            if(session!=null&&session.isActive())session.setActive(false);
            if(!p.listening)ListeningService.detach(this);
            auto(false);return;
        }
        connect();
        String title=Clip.or(p.item().episode,p.item().title);
        long duration=p.live?-1:p.duration()*1000L;
        if(!title.equals(lastTitle)||duration!=lastDuration){
            session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,title)
                .putLong(MediaMetadata.METADATA_KEY_DURATION,duration).build());
            lastTitle=title;lastDuration=duration;
        }
        boolean playing=p.engine.isPlaying();
        int status=playing?STATE_PLAYING:p.engine.getPlaybackState()==Player.STATE_BUFFERING?STATE_BUFFERING:STATE_PAUSED;
        long actions=ACTION_PAUSE|ACTION_PLAY|ACTION_PLAY_PAUSE|ACTION_STOP;
        if(!p.live)actions|=ACTION_SEEK_TO|ACTION_FAST_FORWARD|ACTION_REWIND;
        if(p.owner.hasPrevious())actions|=ACTION_SKIP_TO_PREVIOUS;
        if(p.owner.hasNext())actions|=ACTION_SKIP_TO_NEXT;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
            .setState(status,p.engine.getCurrentPosition(),playing?p.engine.getPlaybackParameters().speed:0).build());
        if(!session.isActive())session.setActive(true);
        boolean background=p.backgroundEnabled()&&p.hasAudio()&&(p.listening||p.foreground&&p.engine.getPlayWhenReady()&&!p.finished);
        ListeningService.update(this,background);
        auto(playing&&!background&&p.lib.yes("autoPip")&&p.foreground&&!p.entered);
    }
    private int width(){return Math.max(430,Math.min(2300,Math.round(p.ratio*1000)));}
    private PictureInPictureParams.Builder params(Rect rect){
        PictureInPictureParams.Builder builder=new PictureInPictureParams.Builder().setAspectRatio(new Rational(width(),1000));
        if(!rect.isEmpty())builder.setSourceRectHint(rect);
        if(Build.VERSION.SDK_INT>=31)builder.setSeamlessResizeEnabled(true);
        return builder;
    }
    PictureInPictureParams manual(){
        Rect source=new Rect();p.output.getGlobalVisibleRect(source);
        return params(source).build();
    }
    private void auto(boolean enable){
        if(!pipAvailable||Build.VERSION.SDK_INT<31||p.inPip||a.isInPictureInPictureMode())return;
        if(!enable&&!armed)return;
        Rect rect=new Rect();
        if(enable&&!p.output.getGlobalVisibleRect(rect))return;
        if(armed==enable&&width()==lastWidth&&lastRect.equals(rect))return;
        try{
            a.setPictureInPictureParams(params(rect).setAutoEnterEnabled(enable).build());
            armed=enable;lastRect.set(rect);lastWidth=width();
        }catch(RuntimeException ignored){armed=false;}
    }
    void release(){
        auto(false);closed=true;if(!p.passing)ListeningService.detach(this);
        if(session!=null){session.setActive(false);session.setCallback(null);session.release();session=null;}
    }
}
