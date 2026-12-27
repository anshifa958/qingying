package dev.qingying.viewer;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadata;
import android.media.VolumeProvider;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;
import java.lang.ref.WeakReference;
import static android.media.session.PlaybackState.*;

/** Lives only for an explicitly selected TV. Never restores a cast on process restart. */
public final class CastService extends Service {
    private static final String CHANNEL="tv_cast";
    private static final int ID=149;
    private static WeakReference<CastController> owner=new WeakReference<>(null);
    private static CastService service;
    private PowerManager.WakeLock cpu;
    private MediaSession transport;
    private String lastTitle,lastDevice;
    private int lastDuration=-1;
    private long renewed;
    private static boolean starting;
    static void attach(MainActivity a,CastController cast){
        if(service!=null||starting){owner=new WeakReference<>(cast);return;}
        if(!a.foreground)return;
        owner=new WeakReference<>(cast);
        starting=true;
        try{a.startForegroundService(new Intent(a,CastService.class));}
        catch(RuntimeException unavailable){starting=false;owner.clear();}
    }
    static boolean owns(CastController cast){return owner.get()==cast&&service!=null;}
    static void update(CastController cast,boolean needed,boolean paused,boolean buffering,
                       String title,String device,int duration,int at,boolean previous,boolean next){
        if(!owns(cast))return;
        service.power(needed);
        service.publish(paused,buffering,title,device,duration,at,previous,next);
    }
    private void publish(boolean paused,boolean buffering,String title,String device,int duration,
                         int at,boolean previous,boolean next){
        if(!title.equals(lastTitle)||!device.equals(lastDevice)||lastDuration!=duration){
            transport.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE,title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,device)
                .putLong(MediaMetadata.METADATA_KEY_DURATION,duration>0?duration*1000L:-1).build());
            lastTitle=title;lastDevice=device;lastDuration=duration;
        }
        long actions=ACTION_PLAY|ACTION_PAUSE|ACTION_PLAY_PAUSE|ACTION_STOP;
        if(duration>1)actions|=ACTION_SEEK_TO;
        if(previous)actions|=ACTION_SKIP_TO_PREVIOUS;
        if(next)actions|=ACTION_SKIP_TO_NEXT;
        int state=buffering?STATE_BUFFERING:paused?STATE_PAUSED:STATE_PLAYING;
        transport.setPlaybackState(new PlaybackState.Builder().setActions(actions)
            .setState(state,at*1000L,state==STATE_PLAYING?1f:0f).build());
        if(!transport.isActive())transport.setActive(true);
    }
    private void power(boolean needed){
        if(cpu==null)return;
        if(!needed){
            if(cpu.isHeld())cpu.release();
            return;
        }
        long now=SystemClock.elapsedRealtime();
        if(!cpu.isHeld()||now-renewed>=60000){
            // A lost session must not leave an unbounded lock behind.
            cpu.acquire(120000);renewed=now;
        }
    }
    static void detach(CastController cast){
        if(owner.get()!=cast)return;
        owner.clear();
        if(service!=null){
            CastService old=service;service=null;
            old.power(false);old.transport.setActive(false);
            old.stopForeground(STOP_FOREGROUND_REMOVE);old.stopSelf();
        }
    }
    @Override public void onCreate(){
        super.onCreate();
        NotificationChannel ch=new NotificationChannel(CHANNEL,"电视投屏",NotificationManager.IMPORTANCE_LOW);
        ch.setSound(null,null);ch.enableVibration(false);ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        cpu=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"QingYing:Cast");
        cpu.setReferenceCounted(false);
        // This is remote playback. Do not claim audio focus or play sound on the phone.
        transport=new MediaSession(this,"QingYingCast");
        transport.setPlaybackToRemote(new VolumeProvider(VolumeProvider.VOLUME_CONTROL_FIXED,1,1){});
        transport.setCallback(new MediaSession.Callback(){
            private CastController current(){return service==CastService.this?owner.get():null;}
            @Override public void onPlay(){CastController c=current();if(c!=null)c.remotePlay(true);}
            @Override public void onPause(){CastController c=current();if(c!=null)c.remotePlay(false);}
            @Override public void onSeekTo(long ms){CastController c=current();if(c!=null)c.remoteSeek(ms);}
            @Override public void onSkipToPrevious(){CastController c=current();if(c!=null)c.remoteStep(-1);}
            @Override public void onSkipToNext(){CastController c=current();if(c!=null)c.remoteStep(1);}
            @Override public void onStop(){CastController c=current();if(c!=null)c.reset();}
        },Bili.MAIN);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        starting=false;
        CastController cast=owner.get();
        if(cast==null||!cast.active()){stopSelf(id);return START_NOT_STICKY;}
        if(intent!=null&&"stop".equals(intent.getAction())){
            cast.reset();stopSelf(id);return START_NOT_STICKY;
        }
        Intent open=new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int options=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent dashboard=PendingIntent.getActivity(this,ID,open,options);
        transport.setSessionActivity(dashboard);
        Notification status=new Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_listening).setContentTitle("正在投屏")
            .setContentText("轻映正在保持与电视的连接").setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(dashboard).setCategory(Notification.CATEGORY_TRANSPORT)
            .setStyle(new Notification.MediaStyle().setMediaSession(transport.getSessionToken()))
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"结束投屏",
                PendingIntent.getService(this,ID,new Intent(this,CastService.class).setAction("stop"),options)).build())
            .build();
        try{
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,status,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                |ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(ID,status);
        }catch(RuntimeException denied){owner.clear();stopSelf(id);return START_NOT_STICKY;}
        service=this;cast.updateService();
        return START_NOT_STICKY;
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){
        power(false);
        transport.setCallback(null);transport.release();
        if(service==this){service=null;owner.clear();}
        super.onDestroy();
    }
}
