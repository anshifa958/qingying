package dev.qingying.viewer;

public final class HistoryRulesTest {
    private static int checks;
    private static void check(boolean value){
        if(!value)throw new AssertionError("History rule "+(checks+1));
        checks++;
    }
    public static void main(String[] args){
        for(Boolean previous:new Boolean[]{null,true,false}){
            check(Boolean.TRUE.equals(HistoryRules.privacy(previous,true)));
            check(Boolean.FALSE.equals(HistoryRules.privacy(previous,false)));
            Boolean unknown=HistoryRules.privacy(previous,null);
            check(Boolean.TRUE.equals(previous)?Boolean.TRUE.equals(unknown):unknown==null);
            check(!HistoryRules.mayUpload(true,true,unknown,true));
        }
        for(String kind:new String[]{null,"local","live","season","article"})
            check(!HistoryRules.recordable(kind,"BV1",1,23,true));
        check(!HistoryRules.recordable("video",null,1,23,false));
        check(!HistoryRules.recordable("video","",1,23,true));
        check(!HistoryRules.recordable("video","BV1",0,23,false));
        check(!HistoryRules.recordable("video","BV1",1,0,false));
        check(HistoryRules.recordable("video","BV1",1,0,true));
        HistoryRules.LiveVisit live=new HistoryRules.LiveVisit();
        check(!live.begin(0,true,true));
        check(!live.begin(101,false,true));
        check(!live.begin(101,true,false));
        check(live.begin(101,true,true));
        check(!live.begin(101,false,false));
        check(!live.begin(101,true,true));
        check(!live.begin(101,true,true));
        check(new HistoryRules.LiveVisit().begin(101,true,true));
        check(HistoryRules.recordable("video","BV1",1,1,false));
        long t=3_000_000_000L;
        check(HistoryRules.remoteWins(t,t+1,true));
        check(!HistoryRules.remoteWins(t,t,true));
        check(!HistoryRules.remoteWins(t,t-1,false));
        check(!HistoryRules.sameProgress(42,42,t,t,2,1));
        check(!HistoryRules.sameProgress(42,43,t,t,1,1));
        check(HistoryRules.resume(1,120)==0&&HistoryRules.resume(2,120)==2);
        check(HistoryRules.resume(116,120)==116&&HistoryRules.resume(117,120)==0);
        check(HistoryRules.report(121,120)==-1&&HistoryRules.report(-1,120)==0);
        System.out.println("PASS "+checks+" privacy, eligibility and progress checks.");
    }
}
