package dev.qingying.viewer;

/** Center the hold-speed hint one tenth of the way into the visible picture. */
final class SpeedHintPosition {
    private SpeedHintPosition(){}

    static int top(int playerHeight,int videoTop,int videoBottom,int hintHeight,int cutoutTop){
        int start=Math.max(0,videoTop),end=Math.min(playerHeight,videoBottom);
        if(end<=start){start=0;end=playerHeight;}
        int target=start+Math.round((end-start)*.10f-hintHeight*.5f);
        int safeTop=cutoutTop>0?cutoutTop+hintHeight/6:0;
        return Math.max(safeTop,target);
    }
}
