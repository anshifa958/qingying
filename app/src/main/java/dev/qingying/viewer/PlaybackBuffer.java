package dev.qingying.viewer;

/** Per item. Only the application thread updates the samples. Media3 reads the published level. */
final class PlaybackBuffer {
    enum Level {
        NORMAL("常规",16_000,2_000),WEAK("弱网",30_000,4_000),POOR("弱网增强",45_000,6_000);
        final String label;
        final int forwardMs,resumeMs;
        Level(String label,int forwardMs,int resumeMs){
            this.label=label;this.forwardMs=forwardMs;this.resumeMs=resumeMs;
        }
    }
    private static final long WINDOW_MS=4_000,STABLE_MS=20_000,REPEAT_MS=60_000;
    static final long MAX_RECOVERY_MS=12_000;
    private volatile Level level=Level.NORMAL;
    private long sampleAt=-1,sampleBytes,sampleAhead,lastSample=-1;
    private long stableSince=-1,lastStall=-1;
    private float sampleSpeed;
    private boolean draining,playing;

    Level level(){return level;}
    void reset(){
        level=Level.NORMAL;lastStall=-1;interrupt();
    }
    // Discard a partial measurement at a seek, pause or source change. A new CDN
    // must not inherit the old CDN's counters, but should keep the buffering target.
    void interrupt(){
        sampleAt=lastSample=stableSince=-1;playing=draining=false;
    }
    void rebuffer(long now){
        if(!playing)return;
        interrupt();
        if(lastStall>=0&&now-lastStall<=REPEAT_MS)level=Level.POOR;
        else if(level==Level.NORMAL)level=Level.WEAK;
        lastStall=now;
    }
    void sample(long now,long bytes,long aheadMs,long bitrate,float speed,boolean loading){
        if(lastSample<0||now-lastSample>1500||speed!=sampleSpeed)interrupt();
        playing=true;lastSample=now;sampleSpeed=speed;
        // Recover one level at a time, only with a sustained playable reserve.
        if(level==Level.NORMAL||aheadMs<12_000*speed)stableSince=-1;
        else if(stableSince<0)stableSince=now;
        else if(now-stableSince>=STABLE_MS){
            level=level==Level.POOR?Level.WEAK:Level.NORMAL;
            stableSince=now;draining=false;
        }
        // Idle time at the high-water mark isn't a slow download.
        if(!loading||aheadMs>=level.forwardMs-500){
            sampleAt=-1;draining=false;return;
        }
        if(sampleAt>=0&&bytes>=sampleBytes){
            long elapsed=now-sampleAt;
            if(elapsed<WINDOW_MS)return;
            long delivered=(bytes-sampleBytes)*8000/elapsed;
            long growth=aheadMs-sampleAhead;
            double demand=bitrate*(double)speed;
            // A declining playable range also works for VBR and missing bitrate metadata.
            boolean falling=growth<=-Math.max(400,elapsed*speed*.10);
            boolean tight=demand>0&&delivered>0&&delivered<demand*1.15&&growth<elapsed*speed*.15;
            if(falling||tight){
                stableSince=-1;
                if(falling&&draining)level=Level.POOR;
                else if(level==Level.NORMAL)level=Level.WEAK;
            }
            draining=falling;
        }
        sampleAt=now;sampleBytes=bytes;sampleAhead=aheadMs;
    }
}
