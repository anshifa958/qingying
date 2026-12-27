package dev.qingying.viewer;

import static dev.qingying.viewer.PlaybackBuffer.Level.*;

public final class PlaybackBufferTest {
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    private static PlaybackBuffer full(){
        PlaybackBuffer b=new PlaybackBuffer();
        b.sample(0,0,16_000,4_000_000,1,false);
        return b;
    }
    public static void main(String[] args){
        PlaybackBuffer b=full();
        for(int t=1;t<=20;t++)b.sample(t*1000L,0,16_000,4_000_000,1,false);
        check(b.level()==NORMAL,"buffer full, no download needed");
        for(int t=21;t<=32;t++)b.sample(t*1000L,t*300_000L,600+(t-21)*500,1_600_000,1,true);
        check(b.level()==NORMAL,"300 KB/s sufficient for 1.6 Mbps");
        for(int t=33;t<=43;t++)b.sample(t*1000L,t*300_000L,7000-(t-33)*500,1_600_000,2,true);
        check(b.level()==POOR,"2x changes the required throughput");
        b.reset();
        for(int t=0;t<=8;t++){
            b.sample(t*1000L,t*300_000L,14_000-t*400,4_000_000,1,true);
            check(b.level()==(t<4?NORMAL:t<8?WEAK:POOR),"4 Mbps steady deficit at "+t);
        }
        b.interrupt();
        for(int t=9;t<=49;t++){
            b.sample(t*1000L,t*900_000L,21_000,4_000_000,1,false);
            check(b.level()==(t<29?POOR:t<49?WEAK:NORMAL),"smooth recovery at "+t);
        }
        b.reset();
        for(int t=0;t<=4;t++)b.sample(t*1000L,t*300_000L,8000-t*500,0,1,true);
        check(b.level()==WEAK,"falling reserve without bitrate metadata");
        b.reset();
        for(int t=0;t<=4;t++)b.sample(t*1000L,t*300_000L,4200,2_300_000,1,true);
        check(b.level()==WEAK,"little headroom");
        b.reset();b.rebuffer(500);
        check(b.level()==NORMAL,"initial buffering is not an interruption");
        b.sample(1000,8192,2000,0,1,true);b.interrupt();b.rebuffer(1050);
        check(b.level()==NORMAL,"seek or pause");
        b.sample(1200,12000,500,0,1,true);b.rebuffer(1800);b.rebuffer(1900);
        check(b.level()==WEAK,"one stall counted once");
        b.sample(2400,17000,2500,0,1,true);b.rebuffer(61800);
        check(b.level()==POOR,"two stalls within 60s");
        b.interrupt();check(b.level()==POOR,"automatic route retains the target");
        b.reset();check(b.level()==NORMAL,"different item or explicit quality");
        b=full();b.rebuffer(1200);b.sample(61100,8000,500,0,1,true);b.rebuffer(61201);
        check(b.level()==WEAK,"unrelated stalls");
        PlaybackStall.Track track=new PlaybackStall.Track();
        track.opening(10000);track.received(0,100);track.ended();track.opening(500);track.received(99,200);
        check(track.offset()==700&&track.bytes()==300,"range offsets aren't downloaded bytes");
        for(boolean variable:new boolean[]{false,true}){
            int before=simulate(false,variable),after=simulate(true,variable);
            check(after<before,"fewer interruptions");
            System.out.println("PASS 4 Mbps simulation "+(variable?"variable":"300 KB/s")+" stalls "+before+" -> "+after);
        }
    }

    // Time in ms, 4 Mbps = 500 bytes per ms of media. Start with the same 1 s reserve.
    private static int simulate(boolean dynamic,boolean variable){
        PlaybackBuffer b=new PlaybackBuffer();
        long total=0,ahead=1000,waitingSince=-1,played=0;
        int stalls=0;
        for(int t=0;t<120_000;t+=100){
            long kbps=variable?(t<6000?2000:t<19_000?300:t<32_000?2000:t<58_000?75:1000):300;
            boolean loading=ahead<b.level().forwardMs;
            if(loading){
                long count=Math.min(100*kbps,(b.level().forwardMs-ahead)*500L);
                total+=count;ahead+=count/500;
            }
            if(waitingSince>=0){
                if(ahead<b.level().resumeMs&&(ahead<2000||t-waitingSince<PlaybackBuffer.MAX_RECOVERY_MS))continue;
                waitingSince=-1;
            }
            if(dynamic)b.sample(t,total,ahead,4_000_000,1,loading);
            long progress=Math.min(100,ahead);ahead-=progress;played+=progress;
            if(ahead==0){
                stalls++;waitingSince=t;
                if(dynamic)b.rebuffer(t);
            }
        }
        check(played>=(variable?105_000:66_000),"no indefinite waiting");
        return stalls;
    }
}
