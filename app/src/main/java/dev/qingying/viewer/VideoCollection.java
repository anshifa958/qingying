package dev.qingying.viewer;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** A creator's UGC collection. Its IDs are unrelated to bangumi or individual video parts. */
final class VideoCollection {
    final long id,views;
    final String title,description;
    final List<Clip> items=new ArrayList<>();

    private VideoCollection(JSONObject data,JSONObject season){
        id=season.optLong("id",data.optLong("season_id"));
        title=Clip.or(Clip.plain(Clip.field(season,"title")),"视频合集");
        description=Clip.plain(Clip.field(season,"intro"));
        JSONObject stat=season.optJSONObject("stat");
        views=stat==null?0:stat.optLong("view");
    }
    static VideoCollection parse(JSONObject data){
        JSONObject season=data.optJSONObject("ugc_season");
        JSONArray sections=season==null?null:season.optJSONArray("sections");
        if(sections==null)return null;
        VideoCollection out=new VideoCollection(data,season);
        Set<String> seen=new HashSet<>();
        for(int s=0;s<sections.length();s++){
            JSONObject section=sections.optJSONObject(s);
            JSONArray episodes=section==null?null:section.optJSONArray("episodes");
            if(episodes==null)continue;
            String group=sections.length()>1?Clip.field(section,"title"):"";
            for(int i=0;i<episodes.length();i++){
                JSONObject ep=episodes.optJSONObject(i);
                if(ep==null)continue;
                JSONObject arc=ep.optJSONObject("arc"),part=ep.optJSONObject("page");
                if(part==null)part=ep.optJSONObject("Page");
                if(arc==null)arc=ep;
                Clip c=new Clip();
                c.bv=Clip.find(Clip.or(Clip.field(ep,"bvid"),Clip.field(arc,"bvid")));
                c.aid=ep.optLong("aid",arc.optLong("aid"));
                if(c.bv.isEmpty())c.bv=FeedNumbers.bvid(c.aid);
                c.cid=ep.optLong("cid",part==null?0:part.optLong("cid"));
                c.title=Clip.plain(Clip.or(Clip.field(ep,"title"),Clip.field(arc,"title")));
                if(c.bv.isEmpty()||c.title.isEmpty()||!seen.add(c.bv+"."+c.cid))continue;
                c.cover=Clip.norm(Clip.or(Clip.field(arc,"pic"),Clip.field(ep,"cover")));
                c.duration=arc.optInt("duration",part==null?0:part.optInt("duration"));
                c.published=arc.optLong("pubdate");c.zone=group;
                String date=Clip.or(Clip.field(ep,"publish_time_text"),Clip.field(ep,"cover_right_text")).trim();
                // On the Android view endpoint this field carries "2天前" or "5月2日".
                // Other cards may put a duration in the same field.
                if(!date.contains(":")&&!date.contains("："))c.publishedText=date;
                JSONObject stat=arc.optJSONObject("stat");
                if(stat!=null){c.views=stat.optLong("view");c.dm=stat.optLong("danmaku");}
                c.page=part==null?1:Math.max(1,part.optInt("page"));
                c.explicitPage=true;
                out.items.add(c);
            }
        }
        return out.items.isEmpty()?null:out;
    }
    int index(Clip clip){
        int match=-1;
        for(int i=0;i<items.size();i++){
            Clip item=items.get(i);
            if(!item.bv.equals(clip.bv)&&!(item.aid>0&&item.aid==clip.aid))continue;
            if(item.cid==clip.cid)return i;
            if(match<0)match=i;
        }
        return match;
    }
    void follow(boolean enable,Session actor)throws Exception{
        if(id<=0)throw new Bili.Problem("未取得合集编号");
        Bili.post(enable?"/x/v3/fav/season/fav":"/x/v3/fav/season/unfav",
            "platform=web&season_id="+id,actor);
    }
}
