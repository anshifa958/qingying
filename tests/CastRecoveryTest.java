package dev.qingying.viewer;

import java.util.List;

public final class CastRecoveryTest {
    private static int count;
    private static void check(boolean ok){if(!ok)throw new AssertionError("DLNA recovery case "+count);count++;}
    public static void main(String[] args){
        String first="https://a.bilivideo.com/item.mp4?a=1",second="https://b.bilivideo.com/item.mp4?b=1";
        String third="https://c.bilivideo.com/item.mp4?c=3";
        CastRecovery r=new CastRecovery(first);
        r.seeking(10,124);
        check(r.awaitingPosition(0,5010));
        check(!r.awaitingPosition(119,5200));
        check(!r.awaitingPosition(0,5500));
        r.seeking(1000,100);
        check(!r.awaitingPosition(0,7000));
        r.seeking(7200,0);
        check(!r.awaitingPosition(0,7250));
        Renderer.Position at=new Renderer.Position(11,true);
        for(int i=0;i<20;i++)check(!r.stalled(new Renderer.Position(i,true),"PLAYING",60,1500*i));
        r.gap();
        for(String state:new String[]{"PLAYING","TRANSITIONING"}){
            int delay=state.equals("PLAYING")?3000:6000;
            r.gap();
            for(int ms=0;ms<delay;ms+=500)check(!r.stalled(at,state,60,ms));
            check(r.stalled(at,state,60,delay));
        }
        for(String state:new String[]{"PAUSED_PLAYBACK","STOPPED","NO_MEDIA_PRESENT",""}){
            check(!r.stalled(at,state,60,9000));
            check(!r.stalled(at,"PLAYING",60,10500));
            check(!r.stalled(at,"PLAYING",60,12000));
        }
        r.gap();
        check(!r.stalled(at,"PLAYING",60,0));check(!r.stalled(at,"PLAYING",60,1500));
        check(!r.stalled(at,"PLAYING",60,30000));
        check(!r.stalled(at,"PLAYING",60,31500));check(r.stalled(at,"PLAYING",60,33000));
        for(Renderer.Position sample:new Renderer.Position[]{Renderer.Position.UNKNOWN,Renderer.Position.OTHER,
                new Renderer.Position(4,false),new Renderer.Position(-1,true),new Renderer.Position(56,true)}){
            for(int i=0;i<8;i++)check(!r.stalled(sample,"PLAYING",60,33000+i*1500));
        }
        check(second.equals(r.next(List.of(first,second,third))));
        CastRecovery verifying=new CastRecovery(first);
        check(!verifying.stalled(at,"TRANSITIONING",60,0)&&!verifying.checkBackup());
        check(!verifying.stalled(at,"TRANSITIONING",60,1500)&&verifying.checkBackup());
        check(!verifying.stalled(at,"PLAYING",60,3000)&&!verifying.checkBackup());
        verifying.unavailable(second);
        check(third.equals(verifying.next(List.of(first,second,third))));
        r.moved(second);
        check(r.next(List.of(first,first+"new",second))==null);
        check(!r.takeRenewal(0));check(r.takeRenewal(80));check(!r.takeRenewal(80));
        check(third.equals(r.next(List.of(first+"new",second,third))));
        r.moved(third);
        r.manualRetry();check(r.takeRenewal(80));
        check(r.next(List.of(first+"new",second+"new",third))==null);
        System.out.println("PASS "+count+" TV stall, renewal and route checks.");
    }
}
