package dev.qingying.viewer;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.session.MediaSession;
import android.os.*;
import java.lang.ref.WeakReference;

/** Optional, user-visible playback service. No autoplay, URL, network requests or account data here. */
public final class ListeningService extends Service {
    private static final int ID=147;
    private static final String CHANNEL="audio_playback";
    private static WeakReference<PlaybackControls> target=new WeakReference<>(null);
    private static ListeningService instance;
    private static boolean starting;
    private String last="";
    private final Runnable expiry=()->{
        PlaybackControls c=target.get();
        if(c!=null&&!c.p.engine.getPlayWhenReady())c.p.stopListening();
    };
    static boolean owns(PlaybackControls c){return target.get()==c&&(starting||instance!=null);}
    static void update(PlaybackControls c,boolean enabled){
        if(!enabled){detach(c);return;}
        if(instance==null&&!starting){
            if(!c.p.a.foreground||!c.p.foreground)return;
            target=new WeakReference<>(c);
            starting=true;
            try{
                c.a.startForegroundService(new Intent(c.a,ListeningService.class));
            }catch(RuntimeException e){
                starting=false;target.clear();c.p.backgroundDenied();
            }
        }else{
            target=new WeakReference<>(c);
            if(instance!=null)instance.refresh(c);
        }
    }
    static void handoff(PlaybackControls c){
        if(instance!=null||starting)target=new WeakReference<>(c);
    }
    static void detach(PlaybackControls c){
        if(target.get()!=c)return;
        target.clear();
        if(instance!=null){
            ListeningService old=instance;
            instance=null;old.last="";old.stopForeground(STOP_FOREGROUND_REMOVE);old.stopSelf();
        }
    }
    private PendingIntent command(String action,int id){
        return PendingIntent.getService(this,id,new Intent(this,ListeningService.class).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    @Override public void onCreate(){
        super.onCreate();
        NotificationChannel channel=new NotificationChannel(CHANNEL,"后台听视频",NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null,null);channel.setShowBadge(false);channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        starting=false;
        PlaybackControls c=target.get();
        if(c==null){stopSelf(startId);return START_NOT_STICKY;}
        instance=this;
        String action=intent==null?null:intent.getAction();
        if("stop".equals(action)){c.p.stopListening();return START_NOT_STICKY;}
        if("resume".equals(action))c.p.play(true);
        if("pause".equals(action))c.p.play(false);
        if(target.get()==c)refresh(c);
        return START_NOT_STICKY;
    }
    private void refresh(PlaybackControls c){
        MediaSession.Token token=c.token();
        if(token==null)return;
        boolean on=c.p.engine.getPlayWhenReady();
        String title=Clip.or(c.p.item().title,"轻映");
        String state=c.hashCode()+"|"+on+"|"+title;
        if(state.equals(last))return;
        last=state;Bili.MAIN.removeCallbacks(expiry);
        if(!on)Bili.MAIN.postDelayed(expiry,5*60000L);
        Intent open=new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Notification n=new Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_listening).setContentTitle(title)
            .setContentText(on?"后台听视频":"已暂停").setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_TRANSPORT).setShowWhen(false).setOngoing(on)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT))
            .setDeleteIntent(command("stop",4))
            .addAction(new Notification.Action.Builder(on?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,
                on?"暂停":"播放",command(on?"pause":"resume",on?2:3)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"停止",command("stop",4)).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(token).setShowActionsInCompactView(0,1)).build();
        try{
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(ID,n);
        }catch(RuntimeException e){
            detach(c);c.p.backgroundDenied();
        }
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){
        Bili.MAIN.removeCallbacks(expiry);
        if(instance==this){
            instance=null;
            PlaybackControls c=target.get();target.clear();
            if(c!=null&&c.p.listening)c.p.stopListening();
        }
        super.onDestroy();
    }
}
