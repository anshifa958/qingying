package dev.qingying.viewer;

public final class PlaybackStallTest {
    private static int count;
    private static void expect(long actual,long expected){
        count++;
        if(actual!=expected)throw new AssertionError("stall #"+count+" expected "+expected+" got "+actual);
    }
    public static void main(String[] args){
        PlaybackRoutes routes=new PlaybackRoutes();
        String first="https://a.example/video?time=1",second="https://b.example/video?time=1";
        routes.leave(first,second);
        expect(routes.allows("https://A.example/new?time=2")?1:0,0);
        expect(routes.allows(second)?1:0,1);
        java.util.List<String> audio=new java.util.ArrayList<>(java.util.List.of(second,first));
        routes.preferRemaining(audio);expect(audio.equals(java.util.List.of(second))?1:0,1);
        routes.leave(second,"https://b.example/other");
        expect(routes.allows("https://b.example/video?time=3")?1:0,0);
        expect(routes.allows("https://b.example/other")?1:0,1);
        routes.clear();
        expect(routes.allows(first)&&routes.allows(second)?1:0,1);
        PlaybackStall.Track track=new PlaybackStall.Track();
        track.opening(90000);track.received(2000,3072);
        expect(track.offset(),93072);
        expect(track.blockedSince(1999)?1:0,0);
        expect(track.blockedSince(2000)?1:0,1);
        track.ended();expect(track.blockedSince(8000)?1:0,0);
        track.opening(6000);expect(track.offset(),6000);
        expect(PlaybackStall.routes(1,0),1);
        expect(PlaybackStall.routes(1,2),2);
        expect(PlaybackStall.routes(5,1),3);
        expect(PlaybackStall.routes(2,5),3);
        PlaybackStall s=new PlaybackStall();
        s.video.opening();
        // A rendered first frame alone doesn't mean playback has started.
        expect(s.remainingMs(0,0,false),3000);
        expect(s.remainingMs(2999,0,false),1);
        expect(s.remainingMs(3000,0,false),0);
        s.restart(4000,9000);
        expect(s.remainingMs(6999,9000,false),1);
        expect(s.remainingMs(7000,9000,false),0);
        // Slow, intermittent transfers may not have produced a whole sample yet.
        for(int ms=10000;ms<60000;ms+=2400){
            s.video.received(ms);
            expect(s.remainingMs(ms+2399,9000,false),601);
        }
        // Buffer growth postpones a switch even between transfer callbacks.
        expect(s.remainingMs(61000,9020,false),3000);
        expect(s.remainingMs(63500,9020,false),500);
        expect(s.remainingMs(64000,9010,false),0);
        // Pause, drag, backward seek and resume all get a fresh interval.
        s.reset();
        expect(s.remainingMs(120000,100,false),3000);
        s.restart(122999,25);
        expect(s.remainingMs(123000,25,false),2999);
        expect(s.remainingMs(125999,25,false),0);
        // One busy track cannot conceal the other hanging in open() or read().
        for(boolean videoSlow:new boolean[]{true,false}){
            s=new PlaybackStall();
            PlaybackStall.Track slow=videoSlow?s.video:s.audio,fast=videoSlow?s.audio:s.video;
            slow.opening();fast.opening();
            s.restart(0,0);
            for(int ms=0;ms<3000;ms+=200){
                fast.received(ms);
                expect(s.remainingMs(ms,0,false),3000-ms);
            }
            expect(s.remainingMs(3000,0,false),0);
            slow.received(3050);
            expect(s.remainingMs(3100,0,false),2700);
            slow.ended();
            fast.received(5500);
            expect(s.remainingMs(6100,0,false),2400);
        }
        s=new PlaybackStall();
        s.video.opening();s.audio.opening();s.restart(0,0);
        s.audio.received(5500);
        expect(s.remainingMs(5501,0,true),2999);
        expect(s.remainingMs(5501,0,false),0);
        PlaybackStall replacement=new PlaybackStall();
        replacement.restart(5600,0);
        s.audio.received(8599);
        expect(replacement.remainingMs(8600,0,false),0);
        // FLV has an early no-data deadline, then a bounded wait for the first keyframe.
        PlaybackStall flv=new PlaybackStall();
        flv.restart(100,0);
        expect(flv.flvFirstFrameMs(1599),1);
        expect(flv.flvFirstFrameMs(1600),0);
        flv.video.received(1450);
        expect(flv.flvFirstFrameMs(1600),3000);
        flv.video.received(4550);
        expect(flv.flvFirstFrameMs(4600),0);
        flv.reset();
        expect(flv.flvFirstFrameMs(11000),4500);
        // First image rendered, still buffering; use actual media activity until PLAYING.
        flv.restart(11100,100);
        expect(flv.remainingMs(14099,100,false),1);
        expect(flv.remainingMs(14100,100,false),0);
        flv.restart(20000,0);
        flv.video.received(24800);
        expect(flv.remainingMs(25100,0,false),2700);
        expect(flv.remainingMs(27800,0,false),0);
        System.out.println(count+" playback stall checks passed.");
    }
}
