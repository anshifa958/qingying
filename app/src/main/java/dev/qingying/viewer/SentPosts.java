package dev.qingying.viewer;

import java.util.*;
import java.util.function.*;
import org.json.*;

/** Account-scoped receipts bridge delayed feeds. Never store drafts or retry a write. */
final class SentPosts {
    private static final long LIFETIME=60*60*1000L;
    private final LoginState account;
    private final Function<String,String> read;
    private final BiConsumer<String,String> write;
    private final ArrayList<JSONObject> recent=new ArrayList<>();
    private String uid="";
    SentPosts(LoginState account,android.content.SharedPreferences prefs){
        this(account,k->prefs.getString(k,"[]"),(k,v)->prefs.edit().putString(k,v).apply());
    }
    SentPosts(LoginState account,Function<String,String> read,BiConsumer<String,String> write){
        this.account=account;this.read=read;this.write=write;
    }
    private String key(){return "recent.posts."+uid;}
    void reset(){recent.clear();uid="";}
    private boolean ready(){
        if(!account.logged||account.mid.isEmpty()){reset();return false;}
        if(!account.mid.equals(uid)){
            reset();uid=account.mid;
            try{
                JSONArray stored=new JSONArray(read.apply(key()));
                for(int i=0;i<stored.length();i++){
                    JSONObject item=stored.optJSONObject(i);
                    if(item!=null)recent.add(item);
                }
            }catch(JSONException invalid){write.accept(key(),null);}
        }
        long now=System.currentTimeMillis();
        if(recent.removeIf(r->r.optLong("time")<=now-LIFETIME||r.optLong("time")>now))save();
        return true;
    }
    private void save(){
        write.accept(key(),recent.isEmpty()?null:new JSONArray(recent).toString());
    }
    private void record(String key,String id,JSONObject entry)throws JSONException{
        if(!id.isEmpty())recent.removeIf(r->key.equals(r.optString("key"))&&id.equals(r.optString("id")));
        recent.add(0,entry.put("key",key).put("id",id).put("time",System.currentTimeMillis()));
        save();
    }
    private static DmPacket.Line line(JSONObject entry){
        DmPacket.Line l=new DmPacket.Line();l.own=true;l.id=entry.optString("id");
        l.text=entry.optString("text");l.ms=entry.optInt("ms");return l;
    }
    DmPacket.Line danmaku(long cid,long pos,String text,JSONObject data){
        if(!ready()||cid<=0||pos<0||pos>Integer.MAX_VALUE)return null;
        String id=ReplyTarget.id(data,"dmid_str","dmid","id_str","id");
        try{
            JSONObject entry=new JSONObject().put("text",text.replace('\n',' ').replace('\r',' ')).put("ms",pos);
            record("dm."+cid,id,entry);return line(entry);
        }catch(JSONException invalid){return null;}
    }
    List<DmPacket.Line> segment(long cid,int part,List<DmPacket.Line> server){
        if(!ready()||recent.isEmpty())return server;
        String key="dm."+cid;
        List<DmPacket.Line> merged=null;
        for(JSONObject entry:recent){
            if(!key.equals(entry.optString("key"))||entry.optInt("ms")/360000+1!=part)continue;
            DmPacket.Line sent=line(entry);
            boolean found=false;
            for(DmPacket.Line remote:server){
                if(same(sent,remote)){remote.own=true;found=true;break;}
            }
            if(found)continue;
            if(merged==null)merged=new ArrayList<>(server);
            merged.add(sent);
        }
        if(merged==null)return server;
        merged.sort(Comparator.comparingInt(l->l.ms));return merged;
    }
    static boolean same(DmPacket.Line a,DmPacket.Line b){
        if(a==b)return true;
        if(!a.id.isEmpty()&&!b.id.isEmpty())return a.id.equals(b.id);
        return a.own&&b.own&&a.ms==b.ms&&a.text.equals(b.text);
    }
    JSONObject comment(String query,String root,String text,JSONObject data){
        if(!ready()||data==null)return null;
        JSONObject item=data.optJSONObject("reply");
        String id=Clip.or(ReplyTarget.reply(item),ReplyTarget.reply(data));
        if(id.isEmpty())return null;
        try{
            String message=Clip.or(Clip.field(item==null?null:item.optJSONObject("content"),"message"),text);
            JSONObject entry=new JSONObject().put("text",message).put("root",root);
            record(query,id,entry);
            return hydrate(entry,item);
        }catch(JSONException invalid){return null;}
    }
    private JSONObject hydrate(JSONObject entry,JSONObject source)throws JSONException{
        JSONObject item=source==null?new JSONObject():source;
        JSONObject member=item.optJSONObject("member"),content=item.optJSONObject("content");
        if(member==null)member=new JSONObject();
        if(content==null)content=new JSONObject();
        if(Clip.field(member,"uname").isEmpty())member.put("uname",account.name);
        if(Clip.field(member,"avatar").isEmpty())member.put("avatar",account.avatar);
        if(Clip.field(content,"message").isEmpty())content.put("message",entry.optString("text"));
        if(item.optLong("ctime")<=0)item.put("ctime",entry.optLong("time")/1000);
        return item.put("member",member.put("mid",uid)).put("content",content).put("mid",uid)
            .put("rpid_str",entry.optString("id")).put("root_str",entry.optString("root"));
    }
    List<JSONObject> comments(String query,String root){
        if(!ready()||recent.isEmpty())return Collections.emptyList();
        List<JSONObject> rows=new ArrayList<>();
        for(JSONObject r:recent){
            if(!query.equals(r.optString("key"))||!root.equals(r.optString("root")))continue;
            try{rows.add(hydrate(r,null));}catch(JSONException ignored){}
        }
        return rows;
    }
    // Keep new receipts visible on page one, replacing them with richer server rows by ID.
    List<JSONObject> merge(String query,String root,JSONArray server){
        return merge(query,root,server,false);
    }
    List<JSONObject> merge(String query,String root,JSONArray server,boolean chronological){
        Map<String,JSONObject> byId=new LinkedHashMap<>();
        for(JSONObject item:comments(query,root))byId.put(ReplyTarget.reply(item),item);
        for(int i=0;server!=null&&i<server.length();i++){
            JSONObject item=server.optJSONObject(i);
            String id=ReplyTarget.reply(item);
            if(!id.isEmpty()&&item.optJSONObject("content")!=null&&item.optJSONObject("member")!=null)
                byId.put(id,item);
        }
        List<JSONObject> result=new ArrayList<>(byId.values());
        if(chronological)result.sort((a,b)->Long.compare(b.optLong("ctime"),a.optLong("ctime")));
        return result;
    }
    static boolean mine(JSONObject item,String uid){
        return item!=null&&!uid.isEmpty()&&uid.equals(Clip.or(ReplyTarget.id(item,"mid"),ReplyTarget.id(item.optJSONObject("member"),"mid")));
    }
}
