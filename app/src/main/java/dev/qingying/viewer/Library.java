package dev.qingying.viewer;

import android.content.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Library {
    static final String HISTORY="recent",STAR="stars",LATER="later",LIKED="hearts",SKIP="hidden";
    final SharedPreferences p;
    private final JSONObject defaults;
    String user="";
    static final String QUEUE="history_changes";
    // Preserve old guest preferences on disk, but never read them back or add new guest activity.
    private boolean unavailable(String key){
        return STAR.equals(key)||LATER.equals(key)||user.isEmpty()&&
            (HISTORY.equals(key)||QUEUE.equals(key)||"terms".equals(key)||LIKED.equals(key)||SKIP.equals(key));
    }
    private String scoped(String k){
        if(user.isEmpty())return k;
        switch(k){
            case HISTORY:case QUEUE:case LIKED:case SKIP:case "terms":return k+"."+user;
            default:return k;
        }
    }
    private String feedbackKey(String kind,String value){return "feedback."+kind+"."+value+"."+user;}
    boolean feedback(String kind,String value){return !user.isEmpty()&&yes(feedbackKey(kind,value),false);}
    void hide(String kind,String value){if(!user.isEmpty())option(feedbackKey(kind,value),true);}
    void clearFeedback(){
        if(user.isEmpty())return;
        SharedPreferences.Editor edit=p.edit();
        for(String key:p.getAll().keySet())if(key.startsWith("feedback.")&&key.endsWith("."+user))edit.remove(key);
        edit.remove(scoped(SKIP)).putBoolean("resetFeed",true).apply();
    }
    void forgetAccount(){
        if(!user.isEmpty()){
            SharedPreferences.Editor edit=p.edit();
            for(String name:p.getAll().keySet()){
                // A picked document's URI can itself end in a numeric account suffix.
                if(name.startsWith("local.media.")||name.startsWith("local.progress.")||name.startsWith("offline.cache.")||name.startsWith("offline.pending."))continue;
                if(name.endsWith("."+user)||name.endsWith("."+user+".time"))edit.remove(name);
            }
            edit.apply();
        }
        user="";
    }
    // Keep selected files available across accounts, but never attribute old, unowned positions.
    private String progressKey(String uri){return "file.progress."+uri+"."+user;}
    int localProgress(String uri){
        return user.isEmpty()?0:p.getInt(progressKey(uri),0);
    }
    void localProgress(String uri,int seconds){
        if(user.isEmpty())return;
        String key=progressKey(uri);
        if(seconds<=0)p.edit().remove(key).apply();
        else if(yes("history"))p.edit().putInt(key,seconds).apply();
    }
    void replace(String key,Collection<Clip> source,int max){
        if(unavailable(key))return;
        JSONArray list=new JSONArray();for(Clip c:source){if(list.length()>=max)break;list.put(c.encode());}
        p.edit().putString(scoped(key),list.toString()).apply();
    }
    Library(Context c){
        // Read-only fallbacks. Never write the snapshot over user choices or legacy keys.
        try(BufferedReader in=new BufferedReader(new InputStreamReader(
                c.getResources().openRawResource(R.raw.settings_defaults),StandardCharsets.UTF_8))){
            StringBuilder json=new StringBuilder();
            for(String line;(line=in.readLine())!=null;)json.append(line);
            defaults=new JSONObject(json.toString());
        }catch(IOException|JSONException e){throw new IllegalStateException("Invalid settings_defaults.json",e);}
        p=c.getSharedPreferences("qingying",Context.MODE_PRIVATE);
        if(!p.contains("repeatMode")&&p.contains("loop"))
            p.edit().putInt("repeatMode",yes("loop",false)?PlaySequence.SINGLE:PlaySequence.NONE).remove("loop").apply();
        if(!p.contains("dmRate5")&&p.contains("dmRate"))
            p.edit().putInt("dmRate5",DanmakuClock.fromFourSteps(p.getInt("dmRate",1))).apply();
        if(!p.contains("dmOpacity")&&p.contains("dmAlpha"))
            p.edit().putInt("dmOpacity",25*(1+p.getInt("dmAlpha",3))).apply();
        if(!p.contains("dmFont")&&p.contains("dmSize"))
            p.edit().putInt("dmFont",100+(p.getInt("dmSize",1)-1)*14).apply();
        // Keep a previous opt-out in either location when merging the old preferences.
        // The old cloud switch defaulted to on and may have no stored value at all.
        if(p.contains("sync")||!yes("history")){
            boolean allow=yes("history")&&yes("sync",true);
            SharedPreferences.Editor e=p.edit().putBoolean("history",allow).remove("sync");
            if(!allow)discardPendingHistory(e);
            e.apply();
        }
    }
    void historyEnabled(boolean on){
        SharedPreferences.Editor e=p.edit().putBoolean("history",on);
        if(!on)discardPendingHistory(e);
        e.apply();
    }
    private void discardPendingHistory(SharedPreferences.Editor e){
        for(String key:p.getAll().keySet())if(key.equals(QUEUE)||key.startsWith(QUEUE+"."))e.remove(key);
    }
    boolean yes(String k){return p.getBoolean(k,defaults.optBoolean(k));}
    int number(String k){return p.getInt(k,defaults.optInt(k));}
    float speed(String k){return p.getFloat(k,(float)defaults.optDouble(k,1));}
    String setting(String k){return p.getString(k,defaults.optString(k));}
    boolean yes(String k,boolean def){return p.getBoolean(k,def);}
    void option(String k,boolean value){p.edit().putBoolean(k,value).apply();}
    private JSONArray array(String k){
        if(unavailable(k))return new JSONArray();
        try{return new JSONArray(p.getString(scoped(k),"[]"));}catch(JSONException ex){return new JSONArray();}
    }
    List<Clip> list(String k){
        List<Clip> r=new ArrayList<>();JSONArray arr=array(k);
        for(int i=0;i<arr.length();i++){JSONObject o=arr.optJSONObject(i);if(o!=null)r.add(Clip.decode(o));}
        return r;
    }
    // History is already newest first. One scan, even for shows with hundreds of episodes.
    Clip latestEpisode(Set<Long> ids){
        JSONArray saved=array(HISTORY);
        for(int i=0;i<saved.length();i++){
            JSONObject row=saved.optJSONObject(i);
            if(row!=null&&ids.contains(row.optLong("ep")))return Clip.decode(row);
        }
        return null;
    }
    // A cloud episode can omit the BV number. Multiple episodes may also share one BV number.
    static String historyKey(Clip c){return c.episodeId>0?"ep:"+c.episodeId:c.key();}
    void removeHistory(Set<String> keys){
        if(!keys.isEmpty())filterHistory(keys,false);
    }
    void keepHistory(Set<String> keys){filterHistory(keys,true);}
    private void filterHistory(Set<String> keys,boolean keep){
        if(user.isEmpty())return;
        SharedPreferences.Editor edit=p.edit();
        for(String name:new String[]{HISTORY,QUEUE}){
            if(keep&&keys.isEmpty()){edit.remove(scoped(name));continue;}
            JSONArray source=array(name),kept=new JSONArray();
            for(int i=0;i<source.length();i++){
                JSONObject row=source.optJSONObject(i);
                if(row==null||keys.contains(historyKey(Clip.decode(row)))==keep)kept.put(source.opt(i));
            }
            if(kept.length()!=source.length())edit.putString(scoped(name),kept.toString());
        }
        edit.apply();
    }
    private String id(String k,Clip c){return HISTORY.equals(k)||QUEUE.equals(k)?historyKey(c):c.key();}
    Clip get(String k,Clip c){
        String wanted=id(k,c);JSONArray saved=array(k);
        for(int i=0;i<saved.length();i++){
            JSONObject row=saved.optJSONObject(i);if(row==null)continue;
            Clip item=Clip.decode(row);if(id(k,item).equals(wanted))return item;
        }
        return null;
    }
    boolean has(String k,Clip c){return get(k,c)!=null;}
    boolean toggle(String k,Clip c){if(unavailable(k))return false;boolean add=!has(k,c);put(k,c,add);return add;}
    void put(String k,Clip c,boolean include){
        if(unavailable(k))return;
        JSONArray arr=new JSONArray();if(include)arr.put(c.encode());
        String wanted=id(k,c);
        for(Clip item:list(k)){
            if(!id(k,item).equals(wanted))arr.put(item.encode());
        }
        p.edit().putString(scoped(k),arr.toString()).apply();
    }
    FeedSource feedSource(){return FeedSource.saved(setting(FeedSource.PREFERENCE));}
    List<Clip> recommendations(){return list(feedSource().cache(user));}
    void saveFeed(String k,List<Clip> list){saveFeed(k,list,null,0);}
    void saveFeed(String k,List<Clip> list,String cursor,int next){
        JSONArray arr=new JSONArray();int count=0;
        for(Clip c:list){if(count++>=32)break;arr.put(c.encode());}
        SharedPreferences.Editor edit=p.edit().putString(k,arr.toString()).putLong(k+".time",System.currentTimeMillis());
        if(cursor!=null)edit.putInt(cursor,next);
        edit.apply();
    }
    void clear(String k){if(!unavailable(k))p.edit().remove(scoped(k)).apply();}
    List<String> terms(){List<String> lines=new ArrayList<>();JSONArray words=array("terms");
        for(int i=0;i<words.length();i++)if(!words.optString(i).isEmpty())lines.add(words.optString(i));
        return lines;
    }
    void remember(String s,boolean insert){
        if(user.isEmpty()||insert&&!yes("searchHistory"))return;
        List<String> lines=terms();lines.remove(s);if(insert)lines.add(0,s);
        p.edit().putString(scoped("terms"),new JSONArray(lines).toString()).apply();
    }
    List<Clip> localSearch(String word){
        String q=word.toLowerCase(Locale.ROOT);Set<String> ids=new HashSet<>();List<Clip> r=new ArrayList<>();
        for(String key:new String[]{HISTORY,feedSource().cache(user),user.isEmpty()?"popular":"popular."+user,"rank0"}){
            for(Clip v:list(key)){
                if((v.title+" "+v.author+" "+v.bv).toLowerCase(Locale.ROOT).contains(q)&&ids.add(v.key()))r.add(v);
            }
        }return r;
    }
}
