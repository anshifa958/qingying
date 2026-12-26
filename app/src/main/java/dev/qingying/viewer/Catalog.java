package dev.qingying.viewer;

import android.net.Uri;
import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Clip.*;

/** Read-only channel data. Only known native destinations and display fields cross this boundary. */
final class Catalog {
    enum Kind { RANK, TOP, HOT, COMING, PLAYLIST }
    static final class Item {
        final Clip clip;
        String subtitle="",index="",score="",date="",style="",summary="",wide="";
        Item(Clip c){clip=c;}
        String key(){return clip.key();}
        void open(MainActivity a){a.open(clip);}
        JSONObject saved()throws JSONException{
            JSONObject o=new JSONObject();
            if("season".equals(clip.kind))o.put("season_id",clip.aid).put("ep_id",clip.episodeId);
            else o.put("type","UGC").put("oid",clip.aid);
            return o.put("title",clip.title).put("cover",clip.cover).put("badge",clip.badge)
                .put("sub_title",subtitle).put("index_show",index).put("score",score).put("online_text",date);
        }
    }
    static final class Group {
        final String title;
        final int rank;
        final List<Item> items;
        Group(String title,int rank,List<Item> entries){this.title=title;this.rank=rank;items=entries;}
    }
    static final class Section {
        final Kind kind;
        final String title;
        final List<Group> groups=new ArrayList<>();
        Section(Kind k,String t){kind=k;title=t;}
        void add(String name,int rank,List<Item> items){
            if(!items.isEmpty())groups.add(new Group(name,rank,items));
        }
        Group first(){return groups.get(0);}
    }
    static final class Result {
        final List<Section> sections=new ArrayList<>();
        final List<Item> feed=new ArrayList<>();
        String cursor="",feedTitle="猜你喜欢";
        boolean empty(){return sections.isEmpty()&&feed.isEmpty();}
        // Do not persist the source JSON. It also contains promotions and per-request reporting fields.
        String snapshot(){
            try{
                JSONArray blocks=new JSONArray();
                for(Section s:sections){
                    JSONArray groups=new JSONArray();
                    for(Group g:s.groups)groups.put(new JSONObject().put("title",g.title).put("rank",g.rank).put("items",saved(g.items)));
                    blocks.put(new JSONObject().put("kind",s.kind.name()).put("title",s.title).put("groups",groups));
                }
                return new JSONObject().put("blocks",blocks).put("feed",saved(feed)).put("name",feedTitle)
                    .put("next",cursor).toString();
            }catch(JSONException bad){return "";}
        }
        private JSONArray saved(List<Item> items)throws JSONException{
            JSONArray arr=new JSONArray();
            for(Item i:items)arr.put(i.saved());
            return arr;
        }
    }
    static Result restore(String content){
        Result r=new Result();
        if(content==null||content.isEmpty()||content.length()>500000)return r;
        try {
            JSONObject data=new JSONObject(content);
            JSONArray blocks=data.getJSONArray("blocks");
            for(int i=0;i<blocks.length();i++){
                JSONObject block=blocks.getJSONObject(i);
                Section s=new Section(Kind.valueOf(block.getString("kind")),field(block,"title"));
                JSONArray groups=block.getJSONArray("groups");
                for(int j=0;j<groups.length();j++){
                    JSONObject g=groups.getJSONObject(j);
                    s.add(field(g,"title"),g.optInt("rank"),items(g.optJSONArray("items"),false));
                }
                if(!s.groups.isEmpty())r.sections.add(s);
            }
            r.feed.addAll(items(data.optJSONArray("feed"),false));
            r.feedTitle=or(field(data,"name"),r.feedTitle);r.cursor=cursor(field(data,"next"));
        }catch(JSONException|IllegalArgumentException bad){return new Result();}
        return r;
    }
    static String cursor(String s){return s!=null&&s.matches("[1-9][0-9]{0,12}")?s:"";}
    static String path(boolean anime,String cursor){
        String page=cursor(cursor);
        return "/ogv/page/v2/"+(anime?"bangumi":"cinema")+(page.isEmpty()?"":"?cursor="+page);
    }
    static JSONObject data(JSONObject reply)throws JSONException{
        JSONObject d=reply.optJSONObject("data");
        return d!=null?d:reply.getJSONObject("result");
    }
    static Result home(boolean anime,String cursor)throws Exception{
        JSONObject d=data(Bili.get(path(anime,cursor)));
        Result r=parse(d);
        if(cursor.isEmpty()&&r.empty())throw new Bili.Problem("频道暂时没有内容");
        return r;
    }

    static Result parse(JSONObject data){
        Result result=new Result();
        JSONArray modules=data.optJSONArray("modules");
        if(modules==null)return result;
        if(hasNext(data))result.cursor=cursor(field(data,"next_cursor"));
        Set<String> seen=new HashSet<>();
        for(int i=0;i<modules.length();i++){
            JSONObject m=modules.optJSONObject(i);if(m==null)continue;
            JSONObject body=m.optJSONObject("module_data");if(body==null)continue;
            JSONArray rows=body.optJSONArray("items");if(rows==null)continue;
            String title=field(m,"title").trim();
            Section s;
            switch(field(m,"type")){
                case "RANK":case "MIX_TIMELINE":
                    boolean rank="RANK".equals(field(m,"type"));
                    s=new Section(rank?Kind.RANK:Kind.COMING,or(title,rank?"热门排行榜":"即将上线"));
                    for(int k=0;k<rows.length();k++){
                        JSONObject group=rows.optJSONObject(k);if(group==null)continue;
                        String name=field(group,"title");
                        if(rank&&name.isEmpty())continue;
                        s.add(name,rank?rankId(field(group,"url")):0,items(group.optJSONArray("sub_items"),false));
                    }
                    break;
                case "RANK_CARD":
                    s=new Section(Kind.TOP,or(title,"热门榜单"));
                    JSONObject delivery=body.optJSONObject("delivery_module_report");
                    s.add(s.title,delivery==null?0:delivery.optInt("rank_id"),items(rows,false));break;
                case "CARD_V":
                    s=new Section(Kind.HOT,or(title,"正在热播"));
                    s.add(s.title,0,items(rows,false));break;
                case "SELECT_PLAYLIST":case "COMMON_PLAYLIST":
                    s=new Section(Kind.PLAYLIST,or(title,"精选片单"));
                    s.add(s.title,0,items(rows,false));break;
                case "FALL_FEED":case "INLINE":case "DOUBLE_FEED":
                    if(!title.isEmpty()&&result.feed.isEmpty())result.feedTitle=title;
                    for(Item item:items(rows,true))if(seen.add(item.key()))result.feed.add(item);
                    continue;
                // This excludes BANNER, activity promotions and remote actions, including all of their image URLs.
                default: continue;
            }
            if(!s.groups.isEmpty())result.sections.add(s);
        }
        return result;
    }
    private static int rankId(String link){
        if(!link.startsWith("bilibili://pgc/new_rank_list_page?"))return 0;
        String id=Uri.parse(link).getQueryParameter("rank_id");
        return id!=null&&id.matches("[1-9][0-9]{0,6}")?Integer.parseInt(id):0;
    }
    static List<Item> items(JSONArray rows,boolean wide){
        ArrayList<Item> list=new ArrayList<>();if(rows==null)return list;
        Set<String> seen=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            Item item=item(rows.optJSONObject(i),wide);
            if(item!=null&&seen.add(item.key()))list.add(item);
        }
        return list;
    }
    static Item item(JSONObject json,boolean wide){
        if(json==null)return null;
        String title=field(json,"title").trim();if(title.isEmpty())return null;
        Clip c=new Clip();
        long season=json.optLong("season_id");
        if(season>0){
            c.kind="season";c.aid=season;c.seasonId=season;
            c.episodeId=Math.max(0,json.optLong("ep_id",json.optLong("episode_id")));
            c.uri="https://www.bilibili.com/bangumi/play/ss"+season;
        }else if("UGC".equals(field(json,"type"))){
            c.aid=json.optLong("oid");c.bv=FeedNumbers.bvid(c.aid);if(c.bv.isEmpty())return null;
            JSONObject up=json.optJSONObject("upper");
            if(up!=null){c.author=field(up,"up_name");c.mid=up.optLong("mid");}
        }else return null;
        c.title=title;c.cover=norm(field(json,"cover"));
        c.badge=or(field(json,"badge"),field(json.optJSONObject("badge_info"),"text"));
        Item item=new Item(c);
        item.subtitle=or(field(json,"sub_title"),or(field(json,"subTitle"),or(field(json,"subtitle"),c.author)));
        item.index=or(field(json.optJSONObject("new_ep"),"index_show"),field(json,"index_show"));
        item.date=field(json,"online_text");
        item.style=field(json,"season_style");
        item.summary=field(json,"names");
        String score=or(field(json,"score"),field(json,"rating"));
        if(score.matches("(?:[1-9]|10)(?:[.][0-9])?"))item.score=score;
        item.wide=wide?c.cover:norm(or(field(json,"ss_horizontal_cover"),field(json.optJSONObject("first_ep"),"cover")));
        if(c.cover.isEmpty())c.cover=item.wide;
        if("season".equals(c.kind))c.author=item.index;
        return item;
    }
    static boolean hasNext(JSONObject object){
        return object.optInt("has_next")==1||object.optBoolean("has_next");
    }
}
