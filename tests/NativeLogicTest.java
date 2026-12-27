package dev.qingying.viewer;
public final class NativeLogicTest {
    static int n;
    static void check(boolean ok){n++;if(!ok)throw new AssertionError("failed check "+n);}
    public static void main(String[] args){
        check(BadgePolicy.orientation(1920,1080,0)==1);
        check(BadgePolicy.orientation(1080,1920,0)==2);
        check(BadgePolicy.orientation(1920,1080,90)==2);
        check(BadgePolicy.orientation(1920,1080,1)==2);
        check(BadgePolicy.orientation(0,0,0)==0);
        String player="bilibili://video/170001?cid=863&player_height=1920&player_rotate=0&player_width=1080";
        check(BadgePolicy.playerOrientation(player,170001,863)==2);
        check(BadgePolicy.playerOrientation(player.replace("rotate=0","rotate=90"),170001,863)==1);
        check(BadgePolicy.playerOrientation(player,170001,864)==0);
        check(BadgePolicy.playerOrientation(player,170002,863)==0);
        check(BadgePolicy.playerOrientation(player.replace("1080","bad"),170001,863)==0);
        check(BadgePolicy.playerOrientation(player.replace("player_width","cover_width"),170001,863)==0);
        check(BadgePolicy.playerOrientation("https://example.invalid/?player_height=1280&player_width=720",170001,863)==0);
        check(BadgePolicy.line(BadgePolicy.playerOrientation(player,170001,863),639999,"").equals("63万点赞 | 竖屏"));
        check(BadgePolicy.line(0,0,"").isEmpty());
        check(BadgePolicy.line(1,9999,"").isEmpty());
        check(BadgePolicy.line(2,0,"").equals("竖屏"));
        check(BadgePolicy.line(2,639999,"").equals("63万点赞 | 竖屏"));
        check(BadgePolicy.line(2,639999,"已关注").equals("已关注 | 竖屏"));
        check(BadgePolicy.line(2,639999,"63万点赞｜竖屏").equals("63万点赞 | 竖屏"));
        check(BadgePolicy.showAuthor("竖屏")&&!BadgePolicy.showAuthor("63万点赞 | 竖屏"));
        for(Boolean paused:new Boolean[]{true,false,null})for(int mask=0;mask<8;mask++)
            check(HistoryRules.mayUpload((mask&1)>0,(mask&2)>0,paused,(mask&4)>0)==(Boolean.FALSE.equals(paused)&&mask==7));
        check(!HistoryRules.remoteWins(1000,999,true));
        check(HistoryRules.remoteWins(1000,1010,true));
        check(!HistoryRules.remoteWins(1000,1000,true));
        check(HistoryRules.sameProgress(1,1,6000,6000,10,10));
        check(!HistoryRules.sameProgress(1,2,6000,6000,10,10));
        check(!HistoryRules.sameProgress(1,1,6000,6000,10,25));
        check(!HistoryRules.sameProgress(1,1,6000,6001,10,10));
        check(HistoryRules.resume(120,200)==120&&HistoryRules.resume(199,200)==0);
        check(HistoryRules.resume(0,201)==0&&HistoryRules.resume(15,0)==15);
        check(HistoryRules.report(60,60)==-1&&HistoryRules.report(30,60)==30);
        System.out.println("PASS "+n+" orientation, badge and history cases.");
    }
}
