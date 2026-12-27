package dev.qingying.viewer;

/** Independent of the view so rotation and compact card rules can be tested on the JVM. */
final class BadgePolicy {
    static int orientation(int width,int height,int rotate){
        if(width<=0||height<=0)return 0;
        boolean turn=rotate==1||rotate==3||Math.abs(rotate)%180==90;
        return (turn?width>height:height>width)?2:1;
    }
    // App cards often put the video's dimensions only in the player link. Read metadata
    // for this part without ever retaining or opening the link itself.
    static int playerOrientation(String link,long aid,long cid){
        if(link==null||aid<=0||!link.startsWith("bilibili://video/"+aid+"?"))return 0;
        try{
            int width=0,height=0,rotate=0;
            String query=java.net.URI.create(link).getRawQuery();
            for(String field:query.split("&")){
                int eq=field.indexOf('=');
                if(eq<=0)continue;
                switch(field.substring(0,eq)){
                    case "cid" -> {if(cid>0&&Long.parseLong(field.substring(eq+1))!=cid)return 0;}
                    case "player_width" -> width=Integer.parseInt(field.substring(eq+1));
                    case "player_height" -> height=Integer.parseInt(field.substring(eq+1));
                    case "player_rotate" -> rotate=Integer.parseInt(field.substring(eq+1));
                }
            }
            return orientation(width,height,rotate);
        }catch(IllegalArgumentException malformed){return 0;}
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
