package dev.qingying.viewer;

/** Main-thread rendezvous for one selected video. No worker is blocked waiting for history. */
final class PlaybackStart {
    private final long opened,requested;
    private long preparing=-1,rendered=-1,started=-1;
    private boolean historyReady,submitted;
    private Runnable pending;

    PlaybackStart(long opened,long requested){
        this.opened=opened;
        this.requested=Math.max(opened,requested);
    }
    /** Only an implicit first part may move to another cid when recent history arrives. */
    static boolean historySelectsPart(boolean resume,boolean explicit,int requested,int parts){
        return resume&&!explicit&&requested==1&&parts>1;
    }
    static boolean sameSource(String bv,long episode,long cid,String selectedBv,long selectedEpisode,long selectedCid){
        if(cid<=0||cid!=selectedCid||episode!=selectedEpisode)return false;
        return episode>0||!bv.isEmpty()&&bv.equals(selectedBv);
    }
    static boolean matches(long episode,long cid,int page,long savedEpisode,long savedCid,int savedPage){
        if(episode>0)return episode==savedEpisode&&cid==savedCid;
        return savedEpisode==0&&page==savedPage&&(savedCid==0||cid==savedCid);
    }
    void historyReady(){
        historyReady=true;
        Runnable task=pending;
        pending=null;
        if(task!=null)task.run();
    }
    void sourceReady(Runnable start){
        if(submitted)return;
        submitted=true;
        if(historyReady)start.run();else pending=start;
    }
    /** Freeze the first successful frame, even when a later manual switch prepares another source. */
    void firstFrame(long prepareAt,long now){
        if(rendered>=0)return;
        preparing=Math.max(requested,prepareAt);
        rendered=Math.max(preparing,now);
    }
    boolean complete(){return rendered>=0;}
    void playing(long now){if(started<0)started=Math.max(opened,now);}
    long playMs(){return started<0?-1:started-opened;}
    long totalMs(){return rendered-opened;}
    long detailsMs(){return requested-opened;}
    long elapsedMs(long now){return Math.max(0,now-opened);}
    long waitingMs(long now){return Math.max(0,now-requested);}
    long sourceMs(){return preparing-requested;}
    long playerMs(){return rendered-preparing;}
}
