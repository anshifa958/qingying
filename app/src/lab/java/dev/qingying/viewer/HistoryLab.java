package dev.qingying.viewer;

import android.content.*;
import java.util.*;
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

    static void deletion(Lab lab)throws Exception{
        JSONObject history=new JSONObject().put("business","archive").put("oid",11).put("cid",52)
            .put("bvid","BV0000000001");
        JSONObject row=new JSONObject().put("history",history).put("view_at",88).put("title","fixture")
            .put("kid",117845598019399L);
        Clip video=Clip.decode(WatchRecords.read(row).encode());
        lab.check("archive_117845598019399".equals(WatchRecords.deletionId(video)),"Use the full server kid");
        row.remove("kid");history.put("business","live");
        Clip live=WatchRecords.read(row);
        history.put("business","article-list");
        Clip article=Clip.decode(WatchRecords.read(row).encode());
        lab.check(article.aid==52&&"article-list_11".equals(WatchRecords.deletionId(article)),"Keep collection id");
        history.put("business","pgc").put("epid",31);
        Clip show=WatchRecords.read(row);
        Clip older=Lab.item(22);older.episodeId=32;older.seasonId=11;
        older.recorded=show.recorded-1;
        List<Clip> mixed=Arrays.asList(video,live,article,show,older);
        HistoryDeletion job=new HistoryDeletion(mixed,n->{});
        job.plan(mixed);
        HistoryDeletion.Batch batch=job.next();
        lab.check(batch.form().equals("kid=archive_117845598019399%2Clive_11%2Carticle-list_11%2Cpgc_11&jsonp=jsonp")
            &&batch.keys.size()==5&&job.next()==null,"Delete mixed types once per server record");
        Lab.Fake api=new Lab.Fake();api.down=true;
        try{api.delete(batch,new Session());throw new AssertionError("Missing simulated outage");}
        catch(java.io.IOException expected){lab.check(job.removed==0&&api.deleted.isEmpty(),"No unacknowledged removal");}
        job.replayed(Library.historyKey(video));
        lab.check(!job.accepted(batch).contains(Library.historyKey(video))&&job.removed==4,"Keep later playback");
        job=new HistoryDeletion(Collections.singleton(older),n->{});
        job.plan(mixed);batch=job.next();
        lab.check(batch.ids.isEmpty()&&batch.keys.equals(Collections.singleton("ep:32")),"Preserve newer season entry");
        job=new HistoryDeletion(Collections.singleton(show),n->{});
        job.plan(mixed);batch=job.next();
        lab.check(batch.ids.equals(Collections.singletonList("pgc_11"))&&batch.keys.equals(Collections.singleton("ep:31")),
            "Never remove an unselected local episode");
        List<Clip> many=new ArrayList<>();
        for(int i=0;i<HistoryDeletion.BATCH_SIZE+2;i++)many.add(Lab.item(i));
        job=new HistoryDeletion(many,n->{});
        job.plan(many);
        api.down=false;batch=job.next();api.delete(batch,new Session());job.accepted(batch);
        lab.check(job.removed==HistoryDeletion.BATCH_SIZE&&api.deleted.size()==job.removed
            &&job.next().keys.size()==2&&job.next()==null,"Track only accepted batches");
        Clip bad=Lab.item(45);bad.historyId="archive_1,live_2";
        lab.check(WatchRecords.deletionId(bad).isEmpty(),"A stored key cannot expand a selection");
        Clip changed=Clip.decode(video.encode());changed.recorded++;
        job=new HistoryDeletion(Collections.singleton(video),n->{});
        job.plan(Collections.singletonList(changed));
        lab.check(job.next()==null,"A newer record must not follow a stale confirmation");
        HistoryEditor.Selection select=new HistoryEditor.Selection();
        select.toggle("one");lab.check(!select.contains("other")&&!select.full(),"Long press picked other rows");
        select.toggleAll();
        lab.check(select.contains("page 3")&&select.full()&&select.clearAccount(0,0,"",false),"All pages");
        lab.check(!select.clearAccount(2,0,"",false)&&!select.clearAccount(0,1,"",false)
            &&!select.clearAccount(0,0,"text",false)&&!select.clearAccount(0,0,"",true),"Filtered clear");
        select.toggle("one");
        lab.check(!select.contains("one")&&select.contains("last")&&!select.clearAccount(0,0,"",false),
            "Manual exclusion must disable account clear");
        for(int i=0;i<92;i++)api.pages.add(Lab.item(i));
        HistorySync.Remote all=HistorySync.collect(api,"",false,()->true);
        lab.check(!all.more&&all.clips.size()==92&&all.clips.get(91).aid==191,"Read through all cursors");
        select.toggle(Library.historyKey(all.clips.get(35)));
        List<Clip> checked=new ArrayList<>();
        for(Clip item:all.clips)if(select.contains(Library.historyKey(item)))checked.add(item);
        job=new HistoryDeletion(checked,n->{});job.plan(all.clips);
        Lab.Fake account=new Lab.Fake();
        while((batch=job.next())!=null){account.delete(batch,new Session());job.accepted(batch);}
        lab.check(job.removed==91&&account.clears==0&&!account.deleted.contains("archive_135")
            &&account.deleted.contains("archive_191"),"Cross-page exclusion must survive every batch");
        HistorySync.Remote stopped=HistorySync.collect(api,"30",false,()->false);
        lab.check(stopped.more&&stopped.clips.size()==30&&stopped.clips.get(0).aid==130,"Cancel remaining pages");
        select.toggleAll();select.toggleAll();
        lab.check(!select.contains("one")&&!select.contains("page 3"),"Deselect all");
    }

    /** Real sync coordinator with a synthetic signed-in user and a backend without network access. */
    void deletionFlow(Runnable next){
        Library lib=lab.lib;
        HistorySync sync=lab.sync;
        Lab.Fake api=lab.remote;
        Clip first=Lab.item(51),second=Lab.item(52),keep=Lab.item(7);
        lib.put(Library.HISTORY,first,true);lib.put(Library.HISTORY,second,true);
        lib.replace(Library.QUEUE,Collections.singleton(first),50);
        api.down=true;
        List<Clip> selection=Arrays.asList(first,second);
        sync.delete(selection,n->{
            lab.check(n==0&&lib.has(Library.HISTORY,first)&&lib.has(Library.HISTORY,second)
                &&lib.has(Library.QUEUE,first),"Rejected delete kept the originals");
            api.down=false;
            sync.delete(selection,removed->{
                lab.check(removed==2&&api.deleted.equals(Arrays.asList("archive_152","archive_151")),
                    "Batch deletion used wrong identifiers");
                lab.check(!lib.has(Library.HISTORY,first)&&!lib.has(Library.HISTORY,second)&&lib.has(Library.HISTORY,keep)
                    &&!lib.has(Library.QUEUE,first)&&api.attempts==0,"Removed progress sent or unrelated history lost");
                api.stored=first;
                sync.read(true);
                lab.await(()->!sync.working(),()->{
                    lab.check(!lib.has(Library.HISTORY,first),"Stale pull resurrected deletion");
                    clearFlow(keep,next);
                });
            });
        });
        lab.check(sync.deleting(),"Missing pending deletion");
    }

    private void clearFlow(Clip keep,Runnable next){
        Lab.Fake api=lab.remote;
        HistorySync sync=lab.sync;
        sync.localOnly(true);
        sync.clearAll(ok->lab.check(!ok&&api.clears==0,"Local filter allowed a global clear"));
        sync.localOnly(false);
        for(int i=0;i<124;i++)api.pages.add(Lab.item(500+i));
        sync.read(true);
        sync.readRemaining(()->true,ok->{
            lab.check(ok&&lab.lib.has(Library.HISTORY,Lab.item(623)),"Missing last page during a refresh");
            api.down=true;
            sync.clearAll(success->{
                lab.check(!success&&lab.lib.has(Library.HISTORY,keep),"Rejected clear lost history");
                api.down=false;
                sync.clearAll(done->{
                    lab.check(done&&api.clears==1&&lab.lib.list(Library.HISTORY).isEmpty(),"Account clear");
                    api.pages.clear();api.stored=keep;
                    lab.lib.put(Library.HISTORY,keep,true);
                    lab.main.post(next);
                });
            });
        });
    }

    void verify(){
        lab.check("dev.qingying.viewer.lab".equals(lab.getPackageName()),"History fixture package");
        try{liveHistory(lab);deletion(lab);}
        catch(Exception e){throw new AssertionError("History checks failed",e);}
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
            shows.replace(Library.QUEUE,Arrays.asList(ep,other),50);
            shows.user="202";shows.put(Library.HISTORY,ep,true);shows.user="101";
            shows.removeHistory(Collections.singleton(Library.historyKey(ep)));
            lab.check(!shows.has(Library.HISTORY,ep)&&!shows.has(Library.QUEUE,ep)
                &&shows.has(Library.HISTORY,other)&&shows.has(Library.QUEUE,other),"Only selected progress is removed");
            shows.user="202";lab.check(shows.has(Library.HISTORY,ep),"Delete crossed accounts");shows.user="101";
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
