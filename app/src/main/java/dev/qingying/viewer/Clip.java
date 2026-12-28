package dev.qingying.viewer;

import android.net.Uri;
import android.text.Html;
import org.json.*;
import java.util.*;
import java.util.regex.*;

/** Metadata only. Media streams, account state and session tokens are never stored here. */
final class Clip {
    String bv="",title="",cover="",author="",avatar="",intro="",zone="",badge="",uri="",episode="",kind="video";
    long feedIndex; // In-memory App recommendation cursor, scoped to this list.
    String historyId="";
    boolean watchedHere;
    boolean explicitPage,noCast,noDownload;
    VideoCollection collection; // Only the open detail page needs the full catalogue.
    String publishedText=""; // Display text only, never persisted in history or feed caches.
    String publishedLabel(){return publishedText.isEmpty()?CommentTime.label(published,""):publishedText;}
    String creatorStats="";
    int verification=CreatorAvatar.UNKNOWN;
    boolean checkBroadcast;
    long favoriteId,favoriteAt;
    int favoriteType;
    String localAudio="";
    int cacheQuality,cacheDanmaku=-1;
    boolean offlineVideo(){return "local".equals(kind)&&cid>0&&uri.startsWith("file://");}
    long seasonId,episodeId;
    EpisodeSkips skips=EpisodeSkips.NONE;
    Chapters chapters=Chapters.NONE;
    long aid,cid,mid,views,dm,likes,coins,favs,shares,replies,published,recorded;
    int orientation,duration,position,page=1,parts=1;
    final List<Part> episodes=new ArrayList<>();
    static final Pattern BV=Pattern.compile("(?i)(?<![A-Za-z0-9])BV([A-Za-z0-9]{10})(?![A-Za-z0-9])");
    static final Pattern PNO=Pattern.compile("[?&]p=([1-9][0-9]{0,3})(?:[^0-9]|$)");
    static String find(String s){
        if(s==null)return "";Matcher m=BV.matcher(s);return m.find()?"BV"+m.group(1):"";
    }
    static Clip fromInput(String s){
        Clip c=new Clip();
        c.episodeId=PlaybackPolicy.episode(s);
        if(c.episodeId>0){
            c.uri=PlaybackPolicy.url(c.episodeId);c.title="剧集 ep"+c.episodeId;return c;
        }
        c.bv=find(s);if(c.bv.isEmpty())return null;
        Matcher m=PNO.matcher(s);if(m.find()){c.page=Integer.parseInt(m.group(1));c.explicitPage=true;}
        c.title=c.bv;return c;
    }
    String key(){return "local".equals(kind)?"local:"+uri:bv.isEmpty()?kind+":"+aid:bv;}
    String url(){return !uri.isEmpty()?uri:"https://www.bilibili.com/video/"+bv+"/"+(page>1?"?p="+page:"");}
    static String plain(String s){return s==null?"":Html.fromHtml(s,Html.FROM_HTML_MODE_LEGACY).toString().trim();}
    static String norm(String s){
        if(s==null||s.equals("null"))return "";
        if(s.startsWith("//"))return "https:"+s;
        return s.startsWith("http://")?"https://"+s.substring(7):s;
    }
    static String field(JSONObject j,String key){return j==null||j.isNull(key)?"":j.optString(key,"");}
    static String or(String a,String b){return a==null||a.isEmpty()?b:a;}
    private static long quantity(JSONObject j,String key){return j==null?0:Math.max(0,j.optLong(key));}
    static int length(String s){
        if(s==null)return 0;int v=0;try{for(String p:s.split(":"))v=v*60+Integer.parseInt(p.trim());return Math.max(0,v);}catch(Exception e){return 0;}
    }
    static int direction(JSONObject d){return d==null?0:BadgePolicy.orientation(d.optInt("width"),d.optInt("height"),d.optInt("rotate"));}
    static Clip parse(JSONObject o){
        if(o==null)return null;
        Clip v=new Clip();
        v.bv=find(o.optString("bvid"));if(v.bv.isEmpty())return null;
        if(o.has("goto")&&!"av".equals(o.optString("goto")))return null;
        v.aid=o.optLong("aid",o.optLong("id"));v.cid=o.optLong("cid");
        v.title=plain(field(o,"title"));if(v.title.length()==0)return null;
        v.intro=or(field(o,"desc"),field(o,"description"));
        v.cover=norm(or(field(o,"pic_4_3"),field(o,"pic")));
        v.published=quantity(o,"pubdate");
        v.duration=length(o.optString("duration","0"));
        v.parts=Math.max(1,o.optInt("videos",1));
        JSONObject owner=o.optJSONObject("owner"),stat=o.optJSONObject("stat"),dimension=o.optJSONObject("dimension");
        JSONObject extra=o.optJSONObject("owner_ext");
        v.verification=CreatorAvatar.verification(extra,owner);
        v.checkBroadcast=extra==null||extra.optJSONObject("live")!=null;
        if(extra!=null&&extra.has("fans")){
            String total=field(extra,"arc_count");
            if(extra.optLong("arc_count")>0)total=Ui.number(extra.optLong("arc_count"))+"视频";
            if(total.matches("[1-9][0-9.]*[万亿]?视频"))
                v.creatorStats=Ui.number(extra.optLong("fans"))+"粉丝    "+total;
        }
        v.noCast=CastSource.restricted(o.optJSONObject("rights"));
        v.noDownload=OfflineCache.restricted(o.optJSONObject("rights"));
        v.author=or(field(owner,"name"),o.opt("author") instanceof JSONObject?field(o.optJSONObject("author"),"name"):plain(field(o,"author")));
        v.avatar=norm(or(field(owner,"face"),field(o,"upic")));
        v.mid=owner==null?o.optLong("mid"):owner.optLong("mid");
        v.views=stat==null?quantity(o,"play"):quantity(stat,"view");
        v.dm=stat==null?quantity(o,"video_review"):quantity(stat,"danmaku");
        v.likes=quantity(stat,"like");v.coins=quantity(stat,"coin");v.favs=quantity(stat,"favorite");
        v.shares=quantity(stat,"share");v.replies=quantity(stat,"reply");
        v.zone=or(field(o,"tname"),field(o,"typename"));
        v.orientation=direction(dimension);
        JSONObject why=o.optJSONObject("rcmd_reason");
        v.badge=plain(or(field(why,"content"),field(why,"text")));
        if(v.badge.isEmpty())v.badge=plain(field(o.optJSONObject("rcmd_reason_style"),"text"));
        if(v.badge.isEmpty()&&o.optInt("is_followed")==1)v.badge="已关注";
        if(v.badge.contains("竖屏"))v.orientation=2;
        JSONArray arr=o.optJSONArray("pages");
        if(arr!=null)for(int i=0;i<arr.length();i++){
            JSONObject p=arr.optJSONObject(i);if(p!=null)v.episodes.add(new Part(p.optLong("cid"),p.optInt("page",i+1),p.optInt("duration"),field(p,"part")));
        }
        if(!v.episodes.isEmpty())v.parts=v.episodes.size();
        return v;
    }
    void select(int index){
        if(index<0||index>=episodes.size())return;
        Part p=episodes.get(index);page=index+1;cid=p.cid;episode=p.name;duration=p.duration;position=0;
        chapters=Chapters.NONE;
    }
    static Clip room(JSONObject o){
        long room=o==null?0:o.optLong("roomid",o.optLong("room_id",o.optLong("id")));
        if(room<=0)return null;
        Clip c=new Clip();c.kind="live";c.aid=room;c.mid=o.optLong("uid",o.optLong("mid",o.optLong("up_id")));
        c.verification=CreatorAvatar.verification(o);
        c.title=plain(field(o,"title"));c.cover=norm(or(field(o,"cover"),or(field(o,"user_cover"),field(o,"keyframe"))));c.author=plain(field(o,"uname"));
        c.avatar=norm(field(o,"face"));c.views=quantity(o,"online");c.zone=or(field(o,"area_v2_name"),field(o,"area_name"));
        c.badge=field(o.optJSONObject("watched_show"),"text_small");c.uri="https://live.bilibili.com/"+c.aid;return c;
    }
    static Clip season(JSONObject o){
        if(o==null||o.optLong("season_id")<1)return null;
        Clip c=new Clip();c.kind="season";c.aid=o.optLong("season_id");c.title=plain(field(o,"title"));
        c.cover=norm(or(field(o,"ss_horizontal_cover"),field(o,"cover")));
        c.badge=field(o,"badge");c.author=field(o.optJSONObject("new_ep"),"index_show");
        c.views=quantity(o.optJSONObject("stat"),"view");c.dm=quantity(o.optJSONObject("stat"),"danmaku");
        c.uri="https://www.bilibili.com/bangumi/play/ss"+c.aid;return c;
    }
    JSONObject encode(){
        JSONObject j=new JSONObject();
        try{j.put("bv",bv).put("title",title).put("cover",cover).put("author",author).put("avatar",avatar).put("zone",zone).put("badge",badge)
            .put("uri",uri).put("episode",episode).put("kind",kind).put("aid",aid).put("cid",cid).put("mid",mid).put("views",views).put("dm",dm)
            .put("stamp",published).put("recorded",recorded).put("duration",duration).put("position",position).put("page",page).put("parts",parts).put("likes",likes).put("orientation",orientation).put("ep",episodeId).put("ss",seasonId).put("noCast",noCast);
            if(verification!=CreatorAvatar.UNKNOWN)j.put("verification",verification);
            if(!historyId.isEmpty())j.put("historyId",historyId);
            if(watchedHere)j.put("watchedHere",true);
            if(noDownload)j.put("noDownload",true);
            if(episodeId>0)skips.write(j);
            if(offlineVideo())chapters.write(j);
            if(!localAudio.isEmpty())j.put("localAudio",localAudio);
            if(cacheQuality>0)j.put("cacheQuality",cacheQuality);
            if(cacheDanmaku>=0)j.put("cacheDanmaku",cacheDanmaku);
        }catch(JSONException e){throw new IllegalStateException(e);}
        return j;
    }
    static Clip decode(JSONObject j){
        Clip c=new Clip();c.noCast=j.optBoolean("noCast");c.bv=field(j,"bv");c.title=field(j,"title");c.cover=field(j,"cover");c.author=field(j,"author");c.avatar=field(j,"avatar");c.zone=field(j,"zone");c.badge=field(j,"badge");c.uri=field(j,"uri");c.episode=field(j,"episode");c.kind=or(field(j,"kind"),"video");
        c.aid=j.optLong("aid");c.cid=j.optLong("cid");c.mid=j.optLong("mid");c.views=j.optLong("views");c.dm=j.optLong("dm");c.published=j.optLong("stamp");c.recorded=j.optLong("recorded");
        c.duration=j.optInt("duration");c.page=Math.max(1,j.optInt("page"));c.parts=Math.max(1,j.optInt("parts"));
        c.position=j.optInt("position");c.likes=j.optLong("likes");c.orientation=j.optInt("orientation");c.episodeId=j.optLong("ep");c.seasonId=j.optLong("ss");
        c.verification=j.optInt("verification",CreatorAvatar.UNKNOWN);
        c.historyId=field(j,"historyId");
        c.watchedHere=j.optBoolean("watchedHere");
        c.noDownload=j.optBoolean("noDownload");c.localAudio=field(j,"localAudio");c.cacheQuality=j.optInt("cacheQuality");
        c.cacheDanmaku=j.optInt("cacheDanmaku",-1);
        if(c.episodeId>0)c.skips=EpisodeSkips.read(j);
        if(c.offlineVideo())c.chapters=Chapters.read(j);
        return c;
    }
    static final class Part{
        final long cid;final int page,duration;final String name;
        Part(long id,int index,int seconds,String title){cid=id;page=index;duration=seconds;name=title;}
    }
}
