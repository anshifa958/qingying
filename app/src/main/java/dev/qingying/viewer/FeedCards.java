package dev.qingying.viewer;

import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Clip.*;

/** Adapt both response shapes without ever interpreting a card as an external navigation URL. */
final class FeedCards {
    static List<Clip> parse(FeedSource source,JSONObject data)throws Bili.Problem{
        JSONArray rows=data==null?null:data.optJSONArray(source==FeedSource.APP?"items":"item");
        if(rows==null)throw new Bili.Problem("推荐列表格式有变化，请重试或切换来源");
        ArrayList<Clip> list=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row==null||!row.isNull("ad_info")||row.optInt("is_ad")==1)continue;
            Clip clip=source==FeedSource.APP?mobile(row):Clip.parse(row);
            if(clip!=null&&!clip.title.isEmpty()&&seen.add(clip.key()))list.add(clip);
        }
        return list;
    }
    private static String reason(JSONObject row){
        Object reason=row.opt("rcmd_reason");
        if(reason instanceof String)return plain((String)reason);
        if(reason instanceof JSONObject){
            JSONObject tag=(JSONObject)reason;
            return plain(or(field(tag,"content"),field(tag,"text")));
        }
        return "";
    }
    private static Clip mobile(JSONObject row){
        String type=or(field(row,"card_goto"),field(row,"goto"));
        if(!"av".equals(type)&&!"vertical_av".equals(type))return null;
        if(row.optInt("can_play")!=1)return null;
        JSONObject video=row.optJSONObject("player_args"),args=row.optJSONObject("args"),stat=row.optJSONObject("stat");
        Clip c=new Clip();
        c.feedIndex=Math.max(0,row.optLong("idx"));
        c.aid=video==null?0:video.optLong("aid");
        if(c.aid<=0&&args!=null)c.aid=args.optLong("aid");
        if(c.aid<=0)c.aid=row.optLong("param",row.optLong("aid"));
        c.bv=find(or(field(row,"bvid"),field(video,"bvid")));
        if(c.bv.isEmpty())c.bv=FeedNumbers.bvid(c.aid);
        if(c.bv.isEmpty())return null;
        c.title=plain(field(row,"title"));if(c.title.isEmpty())return null;
        c.cover=norm(or(field(row,"cover"),field(row,"pic")));
        c.cid=video==null?0:video.optLong("cid");
        if(c.cid<=0)c.cid=Math.max(0,row.optLong("cid"));
        c.duration=video==null?0:video.optInt("duration");
        if(c.duration<=0)c.duration=Math.max(0,length(or(field(row,"cover_right_text"),field(row,"duration"))));
        c.mid=args==null?0:args.optLong("up_id");
        c.author=plain(or(field(args,"up_name"),field(row.optJSONObject("desc_button"),"text")));
        c.zone=or(field(args,"tname"),field(row,"tname"));
        c.published=Math.max(0,row.optLong("pubdate"));
        c.views=FeedNumbers.count(field(row,"cover_left_text_1"));
        c.dm=FeedNumbers.count(field(row,"cover_left_text_2"));
        if(stat!=null){
            if(stat.optLong("view")>0)c.views=stat.optLong("view");
            if(stat.optLong("danmaku")>0)c.dm=stat.optLong("danmaku");
            c.likes=Math.max(0,stat.optLong("like"));
        }
        c.badge=or(reason(row),plain(field(row.optJSONObject("rcmd_reason_style"),"text")));
        if(c.badge.isEmpty())c.badge=plain(or(field(row,"bottom_rcmd_reason"),field(row,"top_rcmd_reason")));
        if(c.badge.isEmpty()&&row.optInt("is_followed")==1)c.badge="已关注";
        if(c.likes==0)c.likes=FeedNumbers.likes(c.badge);
        c.orientation=direction(row.optJSONObject("dimension"));
        if(c.orientation==0&&video!=null)c.orientation=direction(video.optJSONObject("dimension"));
        if(c.orientation==0)c.orientation=BadgePolicy.playerOrientation(field(row,"uri"),c.aid,c.cid);
        if(c.badge.contains("竖屏")||"vertical_av".equals(type))c.orientation=2;
        return c;
    }
    private FeedCards(){}
}
