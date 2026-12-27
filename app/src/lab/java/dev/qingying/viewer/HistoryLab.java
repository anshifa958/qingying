package dev.qingying.viewer;

import android.content.*;
import java.util.Collections;
import org.json.JSONObject;

/** A separate preference file exercises real opt-out migration without touching the lab's session. */
final class HistoryLab {
    private final Lab lab;
    HistoryLab(Lab lab){this.lab=lab;}
    /** Runs both from the lab app and the standalone Android protocol checks. */
    static void liveHistory(Lab lab)throws Exception{
        Lab.Fake api=new Lab.Fake();
        Session user=new Session();
        long room=4294967297L;
        lab.check(!HistorySync.reportVisit(api,room,null,()->true),"No guest visit");
        lab.check(!HistorySync.reportVisit(api,0,user,()->true),"No invalid room");
        lab.check(!HistorySync.reportVisit(api,room,user,()->false),"History disabled");
        api.paused=true;
        lab.check(!HistorySync.reportVisit(api,room,user,()->true),"Platform paused");
        api.paused=null;
        lab.check(!HistorySync.reportVisit(api,room,user,()->true),"Unknown history setting");
        api.paused=false;
        int[] checks={0};
        lab.check(!HistorySync.reportVisit(api,room,user,()->checks[0]++==0),"Account or preference changed during lookup");
        api.down=true;
        try{
            HistorySync.reportVisit(api,room,user,()->true);
            throw new AssertionError("Privacy lookup outage not detected");
        }catch(java.io.IOException expected){lab.check(api.visits.get()==0,"Privacy failures never post");}
        api.down=false;
        lab.check(HistorySync.reportVisit(api,room,user,()->true)&&api.visits.get()==1&&api.sent.get()==0,
            "Accepted live visit is independent of the progress outbox");
        okhttp3.Request post=LiveRoomPost.entryRequest(room,"offline-check");
        lab.check("POST".equals(post.method())&&"https://api.live.bilibili.com/xlive/web-room/v1/index/roomEntryAction?csrf=offline-check".equals(post.url().toString()),
            "Exact live room entry endpoint and CSRF placement");
        okio.Buffer data=new okio.Buffer();post.body().writeTo(data);
        JSONObject body=new JSONObject(data.readUtf8());
        lab.check(body.length()==2&&body.getLong("room_id")==room&&"pc".equals(body.getString("platform")),
            "Only the canonical room and platform are in the live entry body");
        try{LiveRoomPost.entryRequest(room,"");throw new AssertionError("Missing CSRF");}
        catch(Bili.Problem expected){lab.check(true,"Missing CSRF blocked");}
    }

    void verify(){
        lab.check("dev.qingying.viewer.lab".equals(lab.getPackageName()),"History fixture package");
        try{liveHistory(lab);}
        catch(Exception e){throw new AssertionError("Live history checks failed",e);}
        SharedPreferences fixture=lab.getSharedPreferences("history_migration_fixture",Context.MODE_PRIVATE);
        Context isolated=new ContextWrapper(lab){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){
                if(!"qingying".equals(name))throw new AssertionError("Unexpected history preference access");
                return fixture;
            }
        };
        Clip guest=Lab.item(271),first=Lab.item(272),second=Lab.item(273);
        String legacy=new org.json.JSONArray().put(guest.encode()).toString();
        String legacyTerms="[\"旧搜索\"]";
        try{
            Boolean[] flags={null,Boolean.FALSE,Boolean.TRUE};
            for(Boolean local:flags)for(Boolean cloud:flags){
                fixture.edit().clear().apply();
                Library before=new Library(isolated);
                fixture.edit().putString(Library.HISTORY,legacy).putString("terms",legacyTerms)
                    .putString(Library.STAR,legacy).putString(Library.LATER,legacy).apply();
                before.user="101";
                before.remember("第一个账号",true);
                before.put(Library.HISTORY,first,true);
                before.replace(Library.QUEUE,Collections.singleton(first),50);
                before.user="202";
                before.put(Library.HISTORY,second,true);
                before.replace(Library.QUEUE,Collections.singleton(second),50);
                SharedPreferences.Editor old=fixture.edit().putString("creators","legacy").putBoolean("night",true);
                if(local!=null)old.putBoolean("history",local);
                if(cloud!=null)old.putBoolean("sync",cloud);
                old.apply();
                boolean enabled=!Boolean.FALSE.equals(local)&&!Boolean.FALSE.equals(cloud);
                Library migrated=new Library(isolated);
                lab.check(!fixture.contains("sync")&&migrated.yes("history")==enabled,"Legacy opt-out lost");
                migrated.put(Library.HISTORY,first,true);
                migrated.replace(Library.QUEUE,Collections.singleton(first),50);
                migrated.remember("游客",true);migrated.clear("terms");
                lab.check(migrated.list(Library.HISTORY).isEmpty()&&migrated.terms().isEmpty()
                    &&migrated.list(Library.QUEUE).isEmpty()&&!fixture.contains(Library.QUEUE),"Guest activity persisted");
                lab.check(legacy.equals(fixture.getString(Library.HISTORY,""))&&legacyTerms.equals(fixture.getString("terms","")),
                    "Legacy guest activity changed");
                lab.check(migrated.list(Library.STAR).isEmpty()&&migrated.list(Library.LATER).isEmpty(),
                    "Guest local lists visible");
                migrated.user="101";
                lab.check(migrated.terms().equals(Collections.singletonList("第一个账号")),"Search history missing");
                lab.check(migrated.has(Library.HISTORY,first)&&!migrated.has(Library.HISTORY,second)
                    &&!migrated.has(Library.HISTORY,guest),"First account history isolation");
                lab.check(migrated.has(Library.QUEUE,first)==enabled,"Unexpected pending progress after upgrade");
                migrated.user="202";
                lab.check(migrated.terms().isEmpty(),"Search history crossed accounts");
                lab.check(migrated.has(Library.HISTORY,second)&&migrated.has(Library.QUEUE,second)==enabled,"Other account migration");
                migrated.historyEnabled(false);migrated.historyEnabled(true);
                Library reopened=new Library(isolated);
                reopened.user="101";
                lab.check(reopened.yes("history")&&reopened.list(Library.QUEUE).isEmpty()
                    &&reopened.has(Library.HISTORY,first),"Re-enable replayed old progress");
                reopened.user="202";
                lab.check(reopened.list(Library.QUEUE).isEmpty()&&reopened.has(Library.HISTORY,second),"Disabled account queue survived");
                lab.check(fixture.getBoolean("night",false)&&"legacy".equals(fixture.getString("creators","")),"Unrelated data changed");
            }
            Library shows=new Library(isolated);shows.user="101";
            Clip ep=Lab.item(280);ep.episodeId=501;ep.seasonId=54;
            shows.put(Library.HISTORY,ep,true);
            Clip cloud=Clip.decode(ep.encode());cloud.bv="";cloud.aid=ep.seasonId;
            lab.check(shows.has(Library.HISTORY,cloud),"Missing BV split a single episode");
            Clip other=Clip.decode(ep.encode());other.episodeId=502;other.cid++;
            shows.put(Library.HISTORY,other,true);
            lab.check(shows.get(Library.HISTORY,ep).cid==ep.cid&&shows.get(Library.HISTORY,other).cid==other.cid,
                "Shared BV overwrote a different episode");
            String uri="content://fixture/movie.101";
            fixture.edit().putString("local.media."+uri,"已选视频").putInt("local.progress."+uri,72).apply();
            lab.check(shows.localProgress(uri)==0,"Adopted unowned file progress");
            shows.localProgress(uri,22);
            shows.user="";
            shows.localProgress(uri,31);
            lab.check(shows.localProgress(uri)==0,"Guest file position retained");
            shows.user="202";
            lab.check(shows.localProgress(uri)==0,"File position crossed accounts");
            shows.localProgress(uri,45);
            shows.user="101";
            lab.check(shows.localProgress(uri)==22,"File progress overwritten by another account");
            shows.historyEnabled(false);shows.localProgress(uri,59);shows.historyEnabled(true);
            lab.check(shows.localProgress(uri)==22&&shows.list(Library.QUEUE).isEmpty(),"Disabled file progress persisted");
            shows.forgetAccount();
            lab.check(fixture.contains("local.media."+uri)&&fixture.getInt("local.progress."+uri,0)==72,
                "Signing out removed a selected file or unowned data");
            shows.user="202";
            lab.check(shows.localProgress(uri)==45,"Signing out damaged another identity");
            shows.localProgress(uri,0);
            lab.check(shows.localProgress(uri)==0,"Completed file still resumes");
        }finally{fixture.edit().clear().apply();}
    }
}
