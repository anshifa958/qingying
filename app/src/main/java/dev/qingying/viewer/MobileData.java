package dev.qingying.viewer;

import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Clip.*;

/** Normalizes the Android metadata formats for existing views and queues. Never retries a write. */
final class MobileData {
    private MobileData(){}
    static JSONObject read(MobileQuery endpoint,String... params)throws Exception{
        return Bili.checked(Bili.playerResponse(endpoint.url(params)));
    }
    static JSONObject data(MobileQuery endpoint,String... params)throws Exception{
        JSONObject root=read(endpoint,params);
        return root.optJSONObject("data");
    }
    static Clip video(JSONObject o){
        if(o==null)return null;
        String type=field(o,"goto");
        if(!type.isEmpty()&&!type.equals("av")&&!type.equals("vertical_av"))return null;
        Clip c=new Clip();
        c.aid=o.optLong("param",o.optLong("aid"));c.bv=find(field(o,"bvid"));
        if(c.bv.isEmpty())c.bv=FeedNumbers.bvid(c.aid);
        c.title=plain(field(o,"title"));
        if(c.bv.isEmpty()||c.title.isEmpty())return null;
        c.cid=o.optLong("cid");if(c.cid<=0)c.cid=o.optLong("first_cid");
        c.parts=Math.max(1,o.optInt("videos",1));c.mid=o.optLong("mid");c.cover=norm(field(o,"cover"));
        c.author=plain(or(field(o,"author"),field(o,"name")));c.avatar=norm(field(o,"face"));
        c.views=o.optLong("play");c.dm=o.optLong("danmaku");c.replies=o.optLong("reply");c.likes=o.optLong("like");
        c.duration=length(or(field(o,"duration"),field(o,"length")));
        c.published=o.optLong("ptime",o.optLong("ctime",o.optLong("pub_date")));
        c.publishedText=field(o,"publish_time_text").trim();
        if(c.publishedText.isEmpty()&&c.published<=0)c.publishedText=CommentTime.label(0,field(o,"pub_time"));
        c.zone=or(field(o,"tname"),field(o,"rname"));
        if(type.equals("vertical_av"))c.orientation=2;
        return c;
    }
    static List<Clip> videos(JSONArray rows,long mid){
        List<Clip> clips=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(int i=0;rows!=null&&i<rows.length();i++){
            Clip c=video(rows.optJSONObject(i));if(c==null||!seen.add(c.bv))continue;
            if(c.mid==0)c.mid=mid;
            clips.add(c);
        }
        return clips;
    }
    static JSONObject profile(long mid)throws Exception{
        JSONObject raw=data(MobileQuery.PROFILE,"vmid",""+mid);
        JSONObject card=raw==null?null:raw.optJSONObject("card");
        if(card!=null&&card.optLong("mid")==mid){
            JSONObject stats=card.optJSONObject("likes"),archive=raw.optJSONObject("archive");
            JSONObject copy=new JSONObject().put("card",card).put("follower",card.optLong("fans",-1))
                .put("live",raw.optJSONObject("live"));
            if(stats!=null)copy.put("like_num",stats.optLong("like_num",-1));
            if(archive!=null)copy.put("archive_count",archive.optLong("count"));
            JSONObject verify=card.optJSONObject("official_verify");
            if(verify!=null&&!card.has("Official"))card.put("Official",new JSONObject()
                .put("title",field(verify,"desc")).put("type",verify.optInt("type",CreatorAvatar.UNKNOWN)));
            // Space only embeds a prefix of each collection list for large creators.
            for(String key:new String[]{"series","ugc_season"})copy.put(key,raw.optJSONObject(key));
            return copy;
        }
        throw new Bili.Problem("未取得该用户的空间资料");
    }
    static Clip broadcast(JSONObject profile,Clip video){
        JSONObject live=profile.optJSONObject("live");
        if(live==null||live.optInt("liveStatus",live.optInt("live_status"))!=1
            ||live.optLong("roomid",live.optLong("room_id"))<=0)return null;
        Clip room=Clip.room(live);
        if(room==null||room.mid>0&&room.mid!=video.mid)return null;
        room.mid=video.mid;room.avatar=video.avatar;room.author=video.author;
        if(video.verification!=CreatorAvatar.UNKNOWN)room.verification=video.verification;
        room.title=or(room.title,video.author+"的直播间");return room;
    }
    static JSONObject archives(long mid,long cursor,int size,boolean popular)throws Exception{
        return data(MobileQuery.ARCHIVE,"vmid",""+mid,"aid",""+cursor,"ps",""+size,
            "order",popular?"click":"pubdate","qn","80","include_cursor","false");
    }
    static JSONObject season(String key,long id)throws Exception{
        JSONObject root=read(MobileQuery.SEASON,key,""+id);
        JSONObject raw=root.optJSONObject("result");
        if(raw==null)raw=root.optJSONObject("data");
        if(raw!=null&&unpackSeason(raw))return raw;
        return Bili.get("/pgc/view/web/season?"+key+"="+id).getJSONObject("result");
    }
    static boolean unpackSeason(JSONObject data)throws JSONException{
        if(data.optLong("season_id")<=0)return false;
        JSONArray modules=data.optJSONArray("modules"),sections=new JSONArray(),main=new JSONArray();
        for(int i=0;modules!=null&&i<modules.length();i++){
            JSONObject m=modules.optJSONObject(i);if(m==null)continue;
            JSONObject block=m.optJSONObject("data");
            JSONArray episodes=block==null?null:block.optJSONArray("episodes");
            if(episodes==null)continue;
            String style=field(m,"style");
            if("positive".equals(style)){
                for(int j=0;j<episodes.length();j++)main.put(episodes.opt(j));
            }else if("section".equals(style)){
                sections.put(new JSONObject().put("title",field(m,"title")).put("episodes",episodes));
            }
        }
        if(main.length()==0)return false;
        data.put("episodes",main).put("section",sections);
        JSONArray styles=data.optJSONArray("styles");
        for(int i=0;styles!=null&&i<styles.length();i++){
            JSONObject item=styles.optJSONObject(i);
            if(item!=null)styles.put(i,field(item,"name"));
        }
        return true;
    }
}
