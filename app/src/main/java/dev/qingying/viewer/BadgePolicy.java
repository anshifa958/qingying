package dev.qingying.viewer;

/** Independent of the view so rotation and compact card rules can be tested on the JVM. */
final class BadgePolicy {
    static int orientation(int width,int height,int rotate){
        if(width<=0||height<=0)return 0;
        boolean turn=rotate==1||rotate==3||Math.abs(rotate)%180==90;
        return (turn?width>height:height>width)?2:1;
    }
    static String line(int orientation,long likes,String reason){
        String r=reason==null?"":reason.replace('｜','|').trim();
        boolean vertical=orientation==2||r.contains("竖屏");
        String hint=r.replace("竖屏","").replaceAll("^[ |]+|[ |]+$","").trim();
        if(hint.isEmpty()&&likes>=10000)hint=(likes/10000)+"万点赞";
        if(!vertical)return hint;
        return hint.isEmpty()?"竖屏":hint+" | 竖屏";
    }
    static boolean showAuthor(String text){return !text.contains(" | ");}
    private BadgePolicy(){}
}
