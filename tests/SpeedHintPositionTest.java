package dev.qingying.viewer;

public final class SpeedHintPositionTest {
    private static void check(int expected,int player,int top,int bottom,int hint,int cutout){
        int actual=SpeedHintPosition.top(player,top,bottom,hint,cutout);
        if(actual!=expected)throw new AssertionError("expected "+expected+", got "+actual);
    }
    public static void main(String[] args){
        check(236,1536,140,1396,60,0); // portrait, 140px bars; center rounds to 266
        check(45,360,30,330,30,0);     // letterboxed landscape
        check(18,240,10,230,28,0);     // embedded player
        check(21,360,0,360,30,0);      // full height or pillarboxed
        check(21,360,-100,460,30,0);   // zoomed and clipped
        check(39,360,0,360,30,34);     // cutout clearance
        check(0,120,0,120,30,0);       // very short window
        check(21,360,0,0,30,0);        // output pending
    }
}
