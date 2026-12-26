package dev.qingying.viewer;

/** Display time for on-demand comments. All timestamps are monotonic milliseconds. */
final class DanmakuClock {
    private static final int RAMP_MS=100;
    private static final float[] SCROLL_RATES={.5f,.75f,1f,1.5f,2f};
    static final int NORMAL=2;
    static int duration(int choice){return Math.round(6800/SCROLL_RATES[choice]);}
    static int fromFourSteps(int choice){return choice<0||choice>3?NORMAL:choice+1;}
    // Preserve the fraction already travelled when the user changes speed.
    static long retime(long now,long start,int previous,int next){
        return now-Math.round((now-start)*(double)next/previous);
    }
    private long base;
    private double anchor,scrollAnchor,from,trim;
    private float rate;
    private boolean running;

    boolean ready(){return rate>0;}
    boolean running(){return running;}
    void reset(){rate=0;running=false;anchor=scrollAnchor=from=trim=0;}
    void freeze(long stamp){
        anchor=position(stamp);scrollAnchor=scroll(stamp);base=stamp;running=false;
    }
    // Integrate a smoothstep curve so acceleration also eases to zero at both ends.
    // A release during the ramp starts from the current position and velocity.
    private double travel(long stamp){
        if(!running)return 0;
        long dt=Math.max(0,stamp-base),ramp=Math.min(dt,RAMP_MS);
        double t=ramp/(double)RAMP_MS;
        return rate*dt+(from-rate)*ramp*(1-t*t*(1-.5*t));
    }
    // Correct when new lines appear against the media clock. An audio buffer
    // draining at the old rate must never slow down text already on screen.
    double position(long stamp){
        return anchor+travel(stamp)+(running?trim*Math.max(0,stamp-base):0);
    }
    double scroll(long stamp){return scrollAnchor+travel(stamp);}
    double velocity(long stamp){
        if(!running)return 0;
        double fraction=Math.min(1,Math.max(0,stamp-base)/(double)RAMP_MS);
        return from+(rate-from)*fraction*fraction*(3-2*fraction);
    }
    /** Returns true only when the overlay must be rebuilt at a new media position. */
    boolean sample(long stamp,long mediaMs,boolean playing,float speed){
        double now=position(stamp),error=mediaMs-now;
        boolean reset=!ready()||Math.abs(error)>1800;
        boolean change=Math.abs(speed-rate)>.001f;
        // A periodic sample may arrive just after the gesture. Let that ramp finish.
        if(!reset&&!change&&playing&&running&&stamp-base<RAMP_MS)return false;
        double start=!reset&&running?velocity(stamp):speed;
        scrollAnchor=reset?mediaMs:scroll(stamp);
        anchor=reset?mediaMs:now;
        // A stale player sample at the transition must not pull the text backwards.
        // Bound the drift correction relative to playback speed, including at 0.5x.
        trim=reset||change||Math.abs(error)<4?0:Math.max(-.15*speed,Math.min(.15*speed,error/600));
        base=stamp;running=playing;rate=speed;from=start;
        return reset;
    }
    /** First whole millisecond the next line is due, or -1 while paused. */
    long delayUntil(long stamp,long mediaMs){
        if(!ready())return -1;
        if(position(stamp)>=mediaMs)return 0;
        if(!running)return -1;
        long left=Math.max(0,base+RAMP_MS-stamp);
        double remaining=mediaMs-position(stamp+left);
        if(remaining>0)return left+(long)Math.ceil(remaining/(rate+trim));
        // Only the short ramp is non-linear. Binary search within its 100 ms.
        long low=0;
        while(low+1<left){
            long mid=(low+left)/2;
            if(position(stamp+mid)<mediaMs)low=mid;else left=mid;
        }
        return left;
    }
}
