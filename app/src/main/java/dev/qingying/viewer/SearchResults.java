package dev.qingying.viewer;

import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Clip.*;

/** A mobile search page. Mixed cards and the full category lists have separate pagination. */
final class SearchResults {
    static final int[] TYPES={0,7,4,2,8,6};
    final List<Entry> entries=new ArrayList<>();
    final List<String> refinements=new ArrayList<>();
    int total;
    boolean more;

    static final class Entry {
        final Clip clip;
        Clip broadcast;
        int level;
        long uploads;
        String info="",date="",rating="";
        List<Clip> preview;
        Entry(Clip clip){this.clip=clip;}
        String key(){return "creator".equals(clip.kind)?"up:"+clip.mid:clip.key();}
    }

    static SearchResults parse(JSONObject data,int kind,int page,String term){
        SearchResults out=new SearchResults();
        out.total=data.optInt("total");
        JSONArray list=data.optJSONArray(kind==0?"item":"items");
        if(list==null)list=data.optJSONArray(kind==0?"items":"item");
        if(list==null||list.length()==0||data.optInt("result_is_recommend")==1||data.optBoolean("result_is_recommend"))return out;
        out.more=kind==0?data.optInt("next",page+1)>page:page<data.optInt("pages",page+1);
        String word=compact(term);
        boolean matched=false;
        JSONArray extras=data.optJSONArray("extra_word_list");
        if(kind==0&&page==1&&extras!=null)for(int i=0;i<extras.length();i++){
            String suggestion=extras.optString(i,"").trim();
            if(!suggestion.isEmpty()&&!suggestion.equals("全部")&&!out.refinements.contains(suggestion))out.refinements.add(suggestion);
        }
        for(int i=0;i<list.length();i++){
            JSONObject o=list.optJSONObject(i);if(o==null)continue;
            String type=field(o,"goto");
            if("hot_recommend".equals(type)||"recommend_tips".equals(type)){
                out.more=false;break;
            }
            if("live_room_title".equals(type)){out.total=o.optInt("total_count",out.total);continue;}
            Entry e=parseCard(o,type);
            if(e==null)continue;
            Clip c=e.clip;
            boolean relevant=compact(c.title).contains(word)||compact(c.author).contains(word)
                ||compact(c.intro).contains(word)||word.equals(""+c.mid)||word.equals("uid"+c.mid)
                ||kind!=3&&field(o,"title").contains("<em class=\"keyword\">");
            if(kind==3&&data.optInt("pages")==1&&!relevant)continue;
            matched|=relevant;
            out.entries.add(e);
        }
        // Some empty queries return a page of unmarked popular authors or videos.
        if(kind==0&&page==1&&!matched&&out.refinements.isEmpty()&&!word.isEmpty()){
            out.entries.clear();out.more=false;
        }
        if(out.entries.isEmpty()){out.more=false;out.refinements.clear();}
        return out;
    }
    private static String compact(String value){
        return value.toLowerCase(Locale.ROOT).replace(" ","").replace("　","").replace("\u200c","");
    }
    void prioritize(String term){
        // Prefer an exact title prefix in the first video slot, keeping ranked matches stable.
        String query=compact(term);
        int best=-1,score=0;
        for(int i=0;i<entries.size();i++){
            Clip c=entries.get(i).clip;if(!"video".equals(c.kind))continue;
            String title=compact(c.title);
            String literal=c.title.toLowerCase(Locale.ROOT);
            int rank=title.equals(query)?5:literal.startsWith(term.toLowerCase(Locale.ROOT)+" ")?4:
                title.startsWith(query)?3:title.contains(query)?2:1;
            if(rank>score){best=i;score=rank;}
        }
        if(best>0){
            for(int i=0;i<best;i++){
                String kind=entries.get(i).clip.kind;
                if(kind.equals("video")||kind.equals("creator")){entries.add(i,entries.remove(best));break;}
            }
        }
    }
    private static Entry parseCard(JSONObject o,String type){
        String title=plain(field(o,"title"));
        if(title.isEmpty())return null;
        if(type.equals("live_room")){
            Clip c=Clip.room(o);if(c==null)return null;
            c.author=plain(or(field(o,"name"),c.author));
            Entry entry=new Entry(c);if(o.optInt("live_status")==1)entry.broadcast=c;
            return entry;
        }
        if(o.optLong("season_id")>0&&!type.equals("av")){
            Clip c=Clip.season(o);if(c==null)return null;
            c.author=plain(or(field(o,"styles"),field(o,"style")));
            c.intro=plain(field(o,"label"));
            if(c.intro.equals("无")||c.intro.equals(c.author))c.intro="";
            c.badge=field(o,"season_type_name");
            Entry entry=new Entry(c);entry.rating=field(o,"rating");
            entry.date=CommentTime.label(o.optLong("ptime",o.optLong("pubtime")),field(o,"pub_time"));return entry;
        }
        Clip c=new Clip();Entry entry=new Entry(c);
        c.title=title;c.mid=o.optLong("mid");c.cover=norm(field(o,"cover"));
        switch(type){
            case "av":case "vertical_av":
                Clip video=MobileData.video(o);
                return video==null?null:new Entry(video);
            case "author":case "author_new":
                if(c.mid<=0)c.mid=o.optLong("param");
                if(c.mid<=0)return null;
                c.kind="creator";c.author=title;c.avatar=c.cover;c.verification=CreatorAvatar.verification(o);
                entry.level=o.optInt("level");entry.uploads=o.optLong("archives");
                JSONArray recent=o.optJSONArray("av_items");
                for(int i=0;recent!=null&&i<Math.min(3,recent.length());i++){
                    Clip item=MobileData.video(recent.optJSONObject(i));if(item==null)continue;
                    item.author=title;item.mid=c.mid;
                    if(entry.preview==null)entry.preview=new ArrayList<>();
                    entry.preview.add(item);
                }
                JSONArray lines=o.optJSONArray("user_card_info");
                entry.info=plain(or(field(o,"user_card_desc"),lines==null?"":lines.optString(0,"")));
                if(entry.info.isEmpty())entry.info=Ui.number(o.optLong("fans"))+"粉丝 · "+entry.uploads+"个视频";
                c.intro=plain(or(field(o.optJSONObject("official_verify"),"desc"),lines==null?"":lines.optString(1,"")));
                if(o.optInt("live_status")==1&&o.optLong("roomid",o.optLong("room_id"))>0){
                    Clip room=Clip.room(o);room.mid=c.mid;room.author=title;room.avatar=c.avatar;
                    room.cover=norm(field(o,"live_face"));entry.broadcast=room;
                }
                break;
            case "article":case "article_new":
                c.kind="article";c.aid=o.optLong("id",o.optLong("param"));if(c.aid<=0)return null;
                c.author=plain(or(field(o,"name"),field(o,"author")));c.intro=plain(field(o,"desc"));
                c.views=o.optLong("view");c.likes=o.optLong("like");
                entry.date=CommentTime.label(o.optLong("ptime",o.optLong("publish_time")),field(o,"pub_time"));
                JSONArray imgs=o.optJSONArray("image_urls");if(imgs!=null)c.cover=norm(imgs.optString(0,""));
                break;
            default:return null;
        }
        return entry;
    }
}
