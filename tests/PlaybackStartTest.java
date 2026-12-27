package dev.qingying.viewer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class PlaybackStartTest {
    private static int count;
    private static void check(boolean value){
        if(!value)throw new AssertionError("Startup check "+count);
        count++;
    }
    // Model the same seven workers as the page request pool. Hold the eight nonessential jobs.
    private static void queue(boolean mediaFirst)throws Exception{
        ExecutorService workers=Executors.newFixedThreadPool(7);
        CountDownLatch hold=new CountDownLatch(1),full=new CountDownLatch(7);
        try{
            Future<?> media=mediaFirst?workers.submit(()->{}):null;
            for(int n=0;n<8;n++)workers.submit(()->{
                full.countDown();
                try{hold.await();}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
            });
            if(!mediaFirst)media=workers.submit(()->{});
            check(full.await(5,TimeUnit.SECONDS));
            check(media.isDone()==mediaFirst);
            hold.countDown();
            media.get(5,TimeUnit.SECONDS);
        }finally{
            hold.countDown();workers.shutdownNow();
            check(workers.awaitTermination(5,TimeUnit.SECONDS));
        }
    }
    public static void main(String[] args)throws Exception{
        queue(false);queue(true);
        check(PlaybackStart.sameSource("BV1",0,17,"BV1",0,17));
        check(PlaybackStart.sameSource("",42,17,"BV1",42,17));
        check(!PlaybackStart.sameSource("BV1",0,17,"BV2",0,17));
        check(!PlaybackStart.sameSource("BV1",0,17,"BV1",0,18));
        check(!PlaybackStart.sameSource("BV1",0,17,"BV1",42,17));
        check(!PlaybackStart.sameSource("BV1",42,17,"BV1",43,17));
        check(!PlaybackStart.sameSource("BV1",0,0,"BV1",0,0));
        for(boolean resume:new boolean[]{false,true})for(boolean explicit:new boolean[]{false,true})
            for(int page:new int[]{1,2,99})for(int parts:new int[]{0,1,2,100}){
                boolean wait=PlaybackStart.historySelectsPart(resume,explicit,page,parts);
                check(wait==(resume&&!explicit&&page==1&&parts>1));
            }
        check(PlaybackStart.matches(0,12,1,0,12,1));
        check(PlaybackStart.matches(0,12,1,0,0,1));
        check(!PlaybackStart.matches(0,12,1,0,13,1));
        check(!PlaybackStart.matches(0,12,1,0,12,2));
        check(!PlaybackStart.matches(0,12,1,7,12,1));
        check(PlaybackStart.matches(7,12,1,7,12,2));
        check(!PlaybackStart.matches(7,12,1,8,12,1));
        check(!PlaybackStart.matches(7,12,1,7,0,1));
        // Both delivery orders, duplicate notifications and generation changes during an open.
        for(int history=0;history<=1100;history+=50)for(int media=0;media<=3000;media+=100){
            PlaybackStart attempt=new PlaybackStart(100,300);
            int[] launches={0},now={0},started={-1};
            Runnable launch=()->{launches[0]++;started[0]=now[0];};
            now[0]=Math.min(history,media);
            if(history<media)attempt.historyReady();else attempt.sourceReady(launch);
            check(launches[0]==0);
            now[0]=Math.max(history,media);
            if(history<media)attempt.sourceReady(launch);else attempt.historyReady();
            attempt.sourceReady(launch);attempt.historyReady();
            check(launches[0]==1&&started[0]==Math.max(history,media));
            check(started[0]<=history+media);
            check(!attempt.complete());
            attempt.firstFrame(300+started[0],550+started[0]);
            attempt.firstFrame(10000,10500);
            check(attempt.complete()&&attempt.totalMs()==450+started[0]);
            check(attempt.detailsMs()==200&&attempt.sourceMs()==started[0]&&attempt.playerMs()==250);
            check(attempt.totalMs()==attempt.detailsMs()+attempt.sourceMs()+attempt.playerMs());
        }
        PlaybackStart old=new PlaybackStart(1,2);
        old.firstFrame(335,718);
        check(old.totalMs()==717&&old.playMs()==-1);
        old.playing(52070);old.playing(71000);
        check(old.playMs()==52069&&old.totalMs()==717);
        int[] revision={1},calls={0};
        old.sourceReady(()->{if(revision[0]==1)calls[0]++;});
        revision[0]++;old.historyReady();
        check(calls[0]==0);
        System.out.println(count+" startup checks passed. The priority request ran before seven blocked workers.");
    }
}
