package dev.qingying.viewer;

/** Timing and end-of-item decisions for one standalone video or one playback queue. */
final class PlaySequence {
    static final int NONE=0, SINGLE=1, LIST=2;
    static final int STOP=0, REPLAY=1, NEXT=2, FIRST=3;
    static final long END_OF_ITEM=-1;
    static final float[] SPEEDS={.5f,.75f,1,1.25f,1.5f,1.75f,2,2.5f,3};
    static final String[] SIZES={"适应屏幕","填满屏幕","拉伸铺满","16:9","4:3"};
    long until;
    boolean continuing;
    boolean timedOut(long now){return until>0&&now>=until;}
    void setMinutes(int minutes,long now){
        if(minutes<-1||minutes>720)throw new IllegalArgumentException();
        until=minutes>0?now+60000L*minutes:minutes;
    }
    int end(int mode,boolean autoNext,boolean hasNext,boolean hasPrevious,long now){
        if(until==END_OF_ITEM||timedOut(now)){until=0;return STOP;}
        if(mode==SINGLE)return REPLAY;
        if(!autoNext)return STOP;
        if(hasNext)return NEXT;
        return hasPrevious&&mode==LIST?FIRST:STOP;
    }
}
