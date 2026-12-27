package dev.qingying.viewer;

import org.json.*;
import java.util.*;

/** The content identifier and the history-record identifier are different for several types. */
final class WatchRecords {
    private static final java.util.regex.Pattern RECORD_ID=java.util.regex.Pattern.compile(
        "(archive|pgc|live|article|article-list)_[1-9][0-9]{0,18}");
    private WatchRecords(){}
    static Clip read(JSONObject row){
        if(row==null)return null;
        JSONObject h=row.optJSONObject("history");if(h==null)return null;
        String business=Clip.field(h,"business");
        Clip c=new Clip();
        c.aid=h.optLong("oid");c.cid=h.optLong("cid");c.page=Math.max(1,h.optInt("page"));
        // Keep the server key before resolving an article collection or season to its playable item.
        long kid=row.optLong("kid");
        c.historyId=deletionId(business.isEmpty()?"archive":business,kid>0?kid:c.aid);
        c.episode=Clip.field(h,"part");c.title=Clip.field(row,"title");c.cover=Clip.norm(Clip.field(row,"cover"));
        JSONArray images=row.optJSONArray("covers");
        if(c.cover.isEmpty()&&images!=null)c.cover=Clip.norm(images.optString(0));
        c.author=Clip.field(row,"author_name");c.mid=row.optLong("author_mid");c.avatar=Clip.norm(Clip.field(row,"author_face"));
        c.recorded=row.optLong("view_at");c.duration=Math.max(0,row.optInt("duration"));c.parts=Math.max(1,row.optInt("videos"));
        c.position=row.optInt("progress");if(c.position<0)c.position=c.duration;
        if(c.recorded<=0||c.title.isEmpty())return null;
        if(business.contains("article")){
            long articleId="article-list".equals(business)?c.cid:c.aid;
            if(articleId<=0)return null;
            c.aid=articleId;c.kind="article";c.badge="专栏";c.position=c.duration=0;
            c.uri="https://www.bilibili.com/read/cv"+articleId;
        }else switch(business){
            case "live":
                if(c.aid<=0)return null;
                c.kind="live";c.badge=liveLabel(row.optInt("live_status",h.optInt("live_status")));
                c.verification=CreatorAvatar.verification(row,h);
                c.zone=Clip.field(row,"tag_name");c.position=c.duration=0;
                c.uri="https://live.bilibili.com/"+c.aid;
                break;
            case "pgc":
                c.episodeId=h.optLong("epid");c.seasonId=c.aid;
                c.bv=Clip.find(h.optString("bvid"));
                c.badge=Clip.or(Clip.field(row,"badge"),"剧集");
                if(c.episodeId>0&&c.cid>0)c.uri="https://www.bilibili.com/bangumi/play/ep"+c.episodeId;
                else if(c.aid>0){c.kind="season";c.uri="https://www.bilibili.com/bangumi/play/ss"+c.aid;}
                else return null;
                break;
            case "":case "archive":
                c.bv=Clip.find(h.optString("bvid"));if(c.bv.isEmpty())return null;
                break;
            default:return null;
        }
        return c;
    }
    private static String deletionId(String business,long id){
        if(id<=0)return "";
        return switch(business){
            case "archive","pgc","live","article","article-list" -> business+"_"+id;
            default -> "";
        };
    }
    static String deletionId(Clip c){
        if(!c.historyId.isEmpty()){
            return RECORD_ID.matcher(c.historyId).matches()?c.historyId:"";
        }
        // Old collection rows retained only the opened article number. Wait for a real collection id.
        if("article".equals(c.kind)&&c.cid>0&&c.cid==c.aid)return "";
        // Checkpoints made before the first pull have no server key.
        if(c.episodeId>0||"season".equals(c.kind))
            return deletionId("pgc",c.seasonId>0?c.seasonId:"season".equals(c.kind)?c.aid:0);
        return deletionId("video".equals(c.kind)?"archive":c.kind,c.aid);
    }
    private static String liveLabel(int status){return status==1?"直播中":"未开播";}
    static String liveBadge(Clip c,JSONObject room){
        if(room!=null&&room.optLong("uid",c.mid)==c.mid&&room.has("live_status")){
            long id=room.optLong("room_id",room.optLong("roomid"));
            if(id<=0||id==c.aid||room.optLong("short_id")==c.aid)return liveLabel(room.optInt("live_status"));
        }
        return "直播中".equals(c.badge)?"直播中":"未开播";
    }
    static boolean matches(Clip c,int group){
        if(group==0)return true;
        if(group==2)return c.kind.equals("live");
        if(group==3)return c.kind.equals("article");
        return c.kind.equals("video")||c.kind.equals("season");
    }
    static boolean watched(Clip c){return c.duration>0&&c.position>=c.duration;}
    static void progress(Clip c,int reported,Clip recent){
        c.position=reported<0?c.duration:Math.max(0,reported);
        if(recent!=null&&recent.recorded>0&&(recent.cid==0||recent.cid==c.cid||c.cid==0)){
            c.position=recent.position;
            if(c.duration<=0)c.duration=recent.duration;
        }
    }
    static void sort(List<Clip> rows,int order){
        switch(order){
            case 1:Collections.reverse(rows);break;
            case 2:rows.sort((x,y)->Integer.compare(y.duration,x.duration));break;
            case 3:rows.sort(Comparator.comparingInt(c->c.duration));break;
        }
    }
}
