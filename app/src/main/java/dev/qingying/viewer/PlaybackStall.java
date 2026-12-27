package dev.qingying.viewer;

/** Progress for one source. Loader threads publish media byte activity, the player owns the clock. */
final class PlaybackStall {
    private static final long NO_PROGRESS_MS=3000;
    static final long BOTH_SLOW_MS=NO_PROGRESS_MS*2;
    static final long PROBE_AFTER_MS=750;
    private static final long FIRST_PACKET_MS=1500;
    static final long PROBE_TIMEOUT_MS=2600;
    interface Probe {
        boolean verified();
        boolean finished();
        void cancel();
    }
    enum Decision { WAIT, SWITCH, RENEW }
    static Decision decide(long left,long idle,Probe spare){
        if(left>0)return Decision.WAIT;
        if(spare!=null&&spare.verified())return Decision.SWITCH;
        return spare!=null&&idle<BOTH_SLOW_MS?Decision.WAIT:Decision.RENEW;
    }
    static Decision buffering(long left,long idle,Probe spare,long pictureLeft){
        if(pictureLeft>0)return decide(left,idle,spare);
        return spare!=null&&spare.verified()?Decision.SWITCH:Decision.RENEW;
    }
    static boolean shouldProbe(long idle,long sinceLast,long left){
        return idle>=PROBE_AFTER_MS&&sinceLast>=NO_PROGRESS_MS||left<=0;
    }
    static int routes(int video,int audio){return Math.min(3,Math.max(video,audio));}

    // Only a verified replacement for every silent leg may shorten the initial wait.
    boolean replaceSilentStart(long idle,Probe spare,boolean newVideo,boolean newAudio){
        if(idle<FIRST_PACKET_MS||spare==null||!spare.verified())return false;
        boolean noVideo=video.awaitingFirstByte(),noAudio=audio.awaitingFirstByte();
        return (noVideo||noAudio)&&(!noVideo||newVideo)&&(!noAudio||newAudio);
    }

    /** Independent of byte activity. READY can mean audio is advancing behind a frozen cover. */
    static final class FirstFrame {
        private static final long READY_MS=4000,EMPTY_MS=8000,GROWING_MS=12000;
        private long start=-1,readyAt=-1,initialBuffer;
        void reset(){start=readyAt=-1;}
        long remainingMs(long now,boolean ready,long aheadMs){
            if(start<0){start=now;initialBuffer=aheadMs;}
            if(ready){
                if(readyAt<0)readyAt=now;
                return Math.max(0,Math.min(readyAt+READY_MS,start+GROWING_MS+READY_MS)-now);
            }
            readyAt=-1;
            long limit=aheadMs>initialBuffer?GROWING_MS:EMPTY_MS;
            return Math.max(0,start+limit-now);
        }
        boolean probeDue(long now){return start>=0&&now-start>=6000;}
    }
    final FirstFrame frame=new FirstFrame();

    static final class Track {
        private volatile boolean pending;
        private volatile long lastByte=-1,offset,bytes;
        void opening(){opening(0);}
        void opening(long position){offset=position;pending=true;}
        void received(long now){lastByte=now;}
        void received(long now,int count){offset+=count;bytes+=count;received(now);}
        long bytes(){return bytes;}
        void ended(){pending=false;}
        long offset(){return offset;}
        boolean awaitingFirstByte(){return pending&&lastByte<0;}
        boolean blockedSince(long time){return pending&&lastByte<=time;}
    }
    final Track video=new Track(), audio=new Track();
    private long progressAt=-1,bufferedUntil;
    private long activityAt;
    long activityAt(){return activityAt;}

    void reset(){progressAt=-1;frame.reset();}
    void restart(long now,long bufferedMs){progressAt=now;bufferedUntil=bufferedMs;}

    long flvFirstFrameMs(long now){
        if(progressAt<0)progressAt=now;
        activityAt=progressAt;
        return LiveQuality.remainingStartMs(now-progressAt,video.lastByte>=0);
    }

    /** The playable range is authoritative. While a sample is incomplete, also allow slow transfers.
     * A busy audio request must not hide a frozen video request, or vice versa. */
    long remainingMs(long now,long bufferedMs,boolean audioOnly){
        if(progressAt<0||bufferedMs>bufferedUntil)restart(now,bufferedMs);
        boolean v=!audioOnly&&video.pending,a=audio.pending;
        long last;
        if(v&&a)last=Math.min(video.lastByte,audio.lastByte);
        else if(v)last=video.lastByte;
        else if(a||audioOnly)last=audio.lastByte;
        else last=Math.max(video.lastByte,audio.lastByte);
        activityAt=Math.max(progressAt,last);
        long elapsed=Math.max(0,now-activityAt);
        return Math.max(0,NO_PROGRESS_MS-elapsed);
    }
}
