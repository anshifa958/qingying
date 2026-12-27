package dev.qingying.viewer;

/** Wall-clock stamps are in whole seconds. A newer remote watch supersedes an offline checkpoint. */
final class HistoryRules {
    /** A remote pause remains in effect until the service confirms that recording resumed. */
    static Boolean privacy(Boolean previous,Boolean current){
        return current==null&&Boolean.TRUE.equals(previous)?Boolean.TRUE:current;
    }
    static boolean recordable(String kind,String bv,long cid,int position,boolean complete){
        return "video".equals(kind)&&bv!=null&&!bv.isEmpty()&&cid>0&&(position>0||complete);
    }
    static boolean mayUpload(boolean logged,boolean enabled,Boolean paused,boolean recordedByUser){
        return logged&&enabled&&Boolean.FALSE.equals(paused)&&recordedByUser;
    }
    /** Owned by the live player page, not by its changing sources or chat connections. */
    static final class LiveVisit {
        private boolean started;
        boolean begin(long room,boolean playing,boolean output){
            if(started||room<=0||!playing||!output)return false;
            started=true;
            return true;
        }
    }
    static boolean remoteWins(long local,long cloud,boolean pending){
        return cloud>local||cloud==local&&!pending&&local==0;
    }
    static boolean sameProgress(long aCid,long bCid,long aStamp,long bStamp,int aSec,int bSec){
        return aCid==bCid&&aStamp==bStamp&&aSec==bSec;
    }
    static int resume(int position,int duration){
        return position>=2&&(duration<=0||position<duration-3)?position:0;
    }
    static int report(int position,int duration){return duration>0&&position>=duration?-1:Math.max(0,position);}
    private HistoryRules(){}
}
