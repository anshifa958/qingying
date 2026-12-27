package dev.qingying.viewer;

import java.util.*;

/** TV positions are whole seconds, not buffer or byte counts. Only consecutive,
 * confirmed readings of our own media may trigger an automatic replacement. */
final class CastRecovery {
    static final long POLL_MS=1500;
    private static final long STILL_MS=3000;
    private final PlaybackRoutes retired=new PlaybackRoutes();
    private final Set<String> tried=new HashSet<>();
    private String current;
    private int second=-1,samples;
    private String lastState="";
    private long since,previous;
    private long resumeUntil;
    private boolean renewed;

    CastRecovery(String first){current=first;tried.add(first);}
    static boolean playing(String state){
        return "PLAYING".equals(state)||"TRANSITIONING".equals(state);
    }
    void gap(){second=-1;samples=0;}
    void seeking(long now,int at){
        gap();
        resumeUntil=at>1?now+SEEK_GRACE_MS:0;
    }
    private static final long SEEK_GRACE_MS=4*POLL_MS;
    boolean awaitingPosition(int second,long now){
        if(second>0||now>=resumeUntil)resumeUntil=0;
        return resumeUntil>0;
    }
    boolean stalled(Renderer.Position sample,String state,int duration,long now){
        int at=sample.seconds;
        if(!sample.matches||!playing(state)||at<0||duration>0&&at>=duration-4){
            gap();return false;
        }
        if(second!=at||!state.equals(lastState)||now<=previous||now-previous>2*POLL_MS+500){
            second=at;since=now;samples=0;
        }
        lastState=state;previous=now;samples++;
        // A receiver explicitly reporting buffering gets more time on a weak connection.
        long limit="TRANSITIONING".equals(state)?STILL_MS*2:STILL_MS;
        return samples>=3&&now-since>=limit;
    }
    boolean checkBackup(){return samples>=2;}
    void unavailable(String url){tried.add(url);}
    String next(List<String> urls){
        for(String url:urls)if(!tried.contains(url)&&retired.allows(url))return url;
        return null;
    }
    void moved(String next){
        retired.leave(current,next);current=next;tried.add(next);gap();
    }
    boolean takeRenewal(int actualQuality){
        if(renewed||actualQuality<=0)return false;
        renewed=true;return true;
    }
    void manualRetry(){renewed=false;gap();}
}
