package dev.qingying.viewer;

/** All lengths in a calculation use the same units, normally measured window pixels. */
final class WindowLayout {
    private WindowLayout(){}
    static int columns(int width,int compactLimit,int target,int minimum,int maximum){
        if(width<compactLimit)return Math.max(1,minimum-1);
        return Math.max(minimum,Math.min(maximum,width/target));
    }
    static int videoHeight(int width,int height,int preferredMin){
        int limit=Math.round(height*.56f);
        return Math.min(limit,Math.max(preferredMin,Math.round(width*9/16f)));
    }
    static int finderSize(int width,int height,int available,int maximum){
        return Math.max(0,Math.min(Math.min((int)(width*.71f),(int)(height*.45f)),Math.min(available,maximum)));
    }
}
