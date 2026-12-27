package dev.qingying.viewer;

import android.os.SystemClock;
import android.net.Uri;
import java.util.*;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.*;

/** One bounded, coalescing outbox per signed-in account. Only real playback enqueues a change. */
final class HistorySync {
    final MainActivity a;
    private final Library lib;
    private Session owner;
    private String cursor="";
    private Boolean paused;
    private long lastRead,lastPrivacy,retryAt;
    private boolean hasNext,busy,uploading,closed;
    private volatile int epoch;
    private int failures;
    private boolean liveChanged;
    private Future<?> pull,push,removeJob;
    private HistoryDeletion removal;
    private Consumer<Boolean> clearing;
    private final Set<String> playedAfterClear=new HashSet<>();
    private int entering;
    private final Set<String> localViews=new HashSet<>();
    private final Map<String,Long> deletedThrough=new HashMap<>();
    private long deletedUntil,clearedThrough;
    String message="";
    private final Runnable retry=this::flush;
    interface Backend {
        Remote read(String cursor,boolean privacy)throws Exception;
        void send(Clip record,Session user)throws Exception;
        Boolean paused()throws Exception;
        void enter(long room,Session user)throws Exception;
        void delete(HistoryDeletion.Batch batch,Session user)throws Exception;
        void clear(Session user)throws Exception;
    }
    private final Backend backend;
    private final java.util.function.LongSupplier elapsed;
    HistorySync(MainActivity app){
        this(app,new Backend(){
            public Remote read(String cursor,boolean privacy)throws Exception{return load(cursor,privacy);}
            public void send(Clip record,Session user)throws Exception{
                Bili.post("/x/click-interface/web/heartbeat",form(record),user);
            }
            public Boolean paused()throws Exception{return platformPause();}
            public void enter(long room,Session user)throws Exception{
                LiveRoomPost.execute(user,room,LiveRoomPost.entryRequest(room,user.csrf()));
            }
            public void delete(HistoryDeletion.Batch batch,Session user)throws Exception{
                Bili.post("/x/v2/history/delete",batch.form(),user);
            }
            public void clear(Session user)throws Exception{
                Bili.post("/x/v2/history/clear","jsonp=jsonp",user);
            }
        });
    }
    HistorySync(MainActivity app,Backend remote){this(app,remote,SystemClock::elapsedRealtime);}
    HistorySync(MainActivity app,Backend remote,java.util.function.LongSupplier clock){
        a=app;lib=a.lib;backend=remote;elapsed=clock;
    }
    private boolean active(){return !closed&&owner!=null&&owner==Session.active&&!lib.user.isEmpty()&&lib.user.equals(owner.uid());}
    boolean enabled(){return lib.yes("history");}
    boolean localOnly(){return !lib.user.isEmpty()&&lib.yes("history.localOnly."+lib.user,false);}
    void localOnly(boolean on){
        if(active())lib.option("history.localOnly."+lib.user,on);
    }
    boolean next(){return hasNext&&!busy;}
    boolean incomplete(){return enabled()&&(hasNext||lastRead==0);}
    boolean deleting(){return removal!=null||clearing!=null;}
    boolean working(){return busy||uploading||deleting();}
    private final Set<Runnable> waitingForHistory=new LinkedHashSet<>();
    /** An incoming share may reach detail before the initial signed-in history pull finishes. */
    void afterRecent(Runnable show){
        if(!busy||!active()||!enabled()||lastRead>0||!lib.yes("resume")){show.run();return;}
        Runnable pending=new Runnable(){public void run(){
            if(waitingForHistory.remove(this)&&!closed)show.run();
        }};
        waitingForHistory.add(pending);
        Bili.MAIN.postDelayed(pending,1100);
    }
    private void resumePending(){
        for(Runnable pending:new ArrayList<>(waitingForHistory)){
            Bili.MAIN.removeCallbacks(pending);Bili.MAIN.post(pending);
        }
    }
    void signedIn(Session session){
        if(owner!=session){reset();owner=session;read(true);}
        else foreground();
    }
    void foreground(){
        if(!active()||!enabled())return;
        if(elapsed.getAsLong()-lastRead>45000||lastRead==0)read(true);
        else flush();
    }
    void setEnabled(boolean enabled){
        lib.historyEnabled(enabled);reset();
        if(enabled&&active())read(true);else notifyPage();
    }
    void signedOut(){reset();owner=null;}
    void close(){closed=true;reset();}
    private void reset(){
        epoch++;busy=false;uploading=false;liveChanged=false;lastRead=lastPrivacy=retryAt=0;failures=0;
        if(removeJob!=null)removeJob.cancel(true);
        removeJob=null;removal=null;entering=0;deletedThrough.clear();localViews.clear();
        clearing=null;playedAfterClear.clear();clearedThrough=deletedUntil=0;
        Bili.MAIN.removeCallbacks(retry);paused=null;cursor="";message="";hasNext=false;
        if(pull!=null)pull.cancel(true);if(push!=null)push.cancel(true);resumePending();
    }
    String status(){
        if(deleting())return "删除中…";
        if(!enabled())return "记录已关闭";
        if(!active())return "登录后同步";
        if(Boolean.TRUE.equals(paused))return "账号已暂停记录";
        if(!message.isEmpty())return message;
        if(working())return "同步中…";
        if(!lib.list(Library.QUEUE).isEmpty())return "等待同步";
        return lastRead==0?"等待同步":"已同步";
    }
    private void notifyPage(){
        if(a.current() instanceof SavedPage){
            SavedPage page=(SavedPage)a.current();if(Library.HISTORY.equals(page.key))page.refreshStatus();
        }
    }
    void delete(Collection<Clip> items,java.util.function.IntConsumer done){
        if(!active()||deleting()||items.isEmpty()){done.accept(0);return;}
        removal=new HistoryDeletion(items,done);
        notifyPage();advanceDeletion();
    }
    // This separate operation is reachable only from an explicit, unfiltered "delete all" confirmation.
    void clearAll(Consumer<Boolean> done){
        if(!active()||deleting()||localOnly()){done.accept(false);return;}
        clearing=done;playedAfterClear.clear();
        notifyPage();advanceDeletion();
    }
    private void finishClear(Consumer<Boolean> done,boolean success){
        if(clearing!=done||!active())return;
        removeJob=null;clearing=null;
        if(success){
            lib.keepHistory(playedAfterClear);
            hasNext=false;cursor="";lastRead=elapsed.getAsLong();
            clearedThrough=System.currentTimeMillis()/1000;deletedUntil=lastRead+60000;
            deletedThrough.clear();
            localViews.retainAll(playedAfterClear);
        }
        playedAfterClear.clear();
        done.accept(success);notifyPage();refreshLiveIfVisible();flush();
    }
    private void replayed(String key){
        deletedThrough.remove(key);
        if(clearing!=null)playedAfterClear.add(key);
        if(removal!=null)removal.replayed(key);
    }
    // Let earlier reads, heartbeats and room entries finish first. New uploads wait for the result.
    private void advanceDeletion(){
        if(!deleting()||!active()||busy||uploading||entering>0||removeJob!=null)return;
        Session actor=owner;
        if(clearing!=null){
            Consumer<Boolean> done=clearing;
            removeJob=Bili.load(()->{backend.clear(actor);return true;},
                ok->finishClear(done,true),error->finishClear(done,false));
            return;
        }
        HistoryDeletion job=removal;
        if(!job.planned)job.plan(lib.list(Library.HISTORY));
        HistoryDeletion.Batch batch=job.next();
        if(batch==null){finishDeletion(job);return;}
        if(batch.ids.isEmpty()){acceptDeletion(job,batch);return;}
        removeJob=Bili.load(()->{backend.delete(batch,actor);return true;},
            ok->acceptDeletion(job,batch),error->finishDeletion(job));
    }
    private void acceptDeletion(HistoryDeletion job,HistoryDeletion.Batch batch){
        if(removal!=job||!active())return;
        removeJob=null;
        Set<String> keys=job.accepted(batch);
        lib.removeHistory(keys);
        // A cursor page may briefly repeat a just-deleted record.
        long now=System.currentTimeMillis()/1000;
        deletedUntil=elapsed.getAsLong()+60000;
        for(String key:keys){deletedThrough.put(key,now);localViews.remove(key);}
        advanceDeletion();
    }
    private void finishDeletion(HistoryDeletion job){
        if(removal!=job||!active())return;
        removeJob=null;removal=null;
        job.done.accept(job.removed);
        notifyPage();refreshLiveIfVisible();flush();
    }
    static final class Remote {
        final List<Clip> clips=new ArrayList<>();
        String cursor="";boolean more;
        Boolean paused;
    }
    private static Boolean platformPause()throws Exception{
        Object value=Bili.get("/x/v2/history/shadow?jsonp=jsonp").opt("data");
        return value instanceof Boolean?(Boolean)value:null;
    }
    static Remote load(String cursor,boolean checkPrivacy)throws Exception{
        Remote r=new Remote();
        if(checkPrivacy)r.paused=platformPause();
        JSONObject d=Bili.get("/x/web-interface/history/cursor?ps=30&type=all"+
            (cursor.isEmpty()?"&max=0&view_at=0":cursor)).getJSONObject("data");
        append(r,d);
        // Videos can fill the entire first page.
        // Include live and article history on refresh.
        if(cursor.isEmpty())for(String type:new String[]{"live","article"}){
            try{
                JSONObject category=Bili.get("/x/web-interface/history/cursor?ps=30&type="+type+"&max=0&view_at=0").getJSONObject("data");
                append(r,category);
            }catch(Exception unavailable){/* Keep the all-history page usable when one category request is unavailable. */}
        }
        JSONObject next=d.optJSONObject("cursor");
        if(next!=null&&next.optLong("view_at")>0){
            JSONArray entries=d.optJSONArray("list");
            if(entries!=null&&entries.length()>0){
                r.cursor="&max="+next.optLong("max")+"&view_at="+next.optLong("view_at")+"&business="+Uri.encode(Clip.field(next,"business"));
                r.more=!r.cursor.equals(cursor);
            }
        }
        return r;
    }
    private static void append(Remote r,JSONObject d){
        JSONArray entries=d.optJSONArray("list");
        if(entries!=null)for(int i=0;i<entries.length();i++){
            Clip c=WatchRecords.read(entries.optJSONObject(i));if(c!=null)r.clips.add(c);
        }
    }
    static Remote collect(Backend backend,String page,boolean privacy,BooleanSupplier more)throws Exception{
        Remote result=backend.read(page,privacy);
        if(more==null)return result;
        Set<String> seen=new HashSet<>();seen.add(page);
        while(result.more&&more.getAsBoolean()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            if(result.cursor.isEmpty()||!seen.add(result.cursor))throw new java.io.IOException("Repeated history cursor");
            Remote next=backend.read(result.cursor,false);
            result.clips.addAll(next.clips);result.more=next.more;result.cursor=next.cursor;
        }
        return result;
    }
    void readRemaining(BooleanSupplier running,Consumer<Boolean> ready){
        if(!running.getAsBoolean())return;
        if(!active()||deleting()){ready.accept(false);return;}
        if(busy){
            int version=epoch;
            waitingForHistory.add(new Runnable(){public void run(){
                if(!waitingForHistory.remove(this))return;
                if(version==epoch)readRemaining(running,ready);else ready.accept(false);
            }});
        }else if(!incomplete())ready.accept(true);
        else read(lastRead==0,running,ready);
    }
    void read(boolean initial){read(initial,null,null);}
    private void read(boolean initial,BooleanSupplier running,Consumer<Boolean> ready){
        if(!active()||busy||deleting()||!enabled()||!initial&&!hasNext)return;
        if(initial)liveChanged=false;
        busy=true;message="";int version=epoch;String page=initial?"":cursor;
        boolean privacy=initial||paused==null||elapsed.getAsLong()-lastPrivacy>=60000;
        notifyPage();
        pull=Bili.load(()->collect(backend,page,privacy,running),data->{
            if(epoch!=version||!active())return;
            busy=false;
            boolean verified=!privacy||data.paused!=null;
            if(privacy){
                paused=HistoryRules.privacy(paused,data.paused);
                lastPrivacy=verified?elapsed.getAsLong():0;
            }
            if(!verified){message="未能确认隐私设置";schedule();}
            if(Boolean.TRUE.equals(paused))lib.clear(Library.QUEUE);
            lastRead=elapsed.getAsLong();hasNext=data.more;cursor=data.cursor;
            Map<String,Clip> merged=new HashMap<>(),unsent=new LinkedHashMap<>();
            for(Clip c:lib.list(Library.HISTORY))merged.put(Library.historyKey(c),c);
            for(Clip c:lib.list(Library.QUEUE)){
                if(HistoryRules.recordable(c.kind,c.bv,c.cid,c.position,false)){
                    String key=Library.historyKey(c);unsent.put(key,c);
                    Clip old=merged.get(key);if(old!=null)old.watchedHere=true;
                }
            }
            if(elapsed.getAsLong()>=deletedUntil){deletedThrough.clear();clearedThrough=0;}
            for(Clip cloud:data.clips){
                String key=Library.historyKey(cloud);
                if(cloud.recorded<=deletedThrough.getOrDefault(key,clearedThrough)&&!localViews.contains(key))continue;
                Clip old=merged.get(key),change=unsent.get(key);
                cloud.watchedHere=localViews.remove(key)||old!=null&&old.watchedHere;
                if(change!=null&&cloud.recorded>change.recorded)unsent.remove(key);
                if(old==null||HistoryRules.remoteWins(old.recorded,cloud.recorded,unsent.containsKey(key)))merged.put(key,cloud);
                else{
                    old.watchedHere=cloud.watchedHere;
                    if(!cloud.historyId.isEmpty())old.historyId=cloud.historyId;
                    if("live".equals(old.kind))old.badge=cloud.badge; // Status can change without a new view.
                }
            }
            List<Clip> sorted=new ArrayList<>(merged.values());sorted.sort((l,r)->Long.compare(r.recorded,l.recorded));
            lib.replace(Library.HISTORY,sorted,sorted.size());lib.replace(Library.QUEUE,unsent.values(),50);
            notifyPage();resumePending();advanceDeletion();if(verified)flush();
            if(ready!=null)ready.accept(!data.more);
            refreshLiveIfVisible();
        },reason->{
            if(epoch!=version||!active())return;
            busy=false;message="同步失败，点按重试";
            if(privacy){lastPrivacy=0;paused=HistoryRules.privacy(paused,null);}
            notifyPage();resumePending();schedule();advanceDeletion();
            if(ready!=null)ready.accept(false);
            refreshLiveIfVisible();
        });
    }
    // A room entry is a one-time event, never a video progress checkpoint.
    // Check the platform preference again even when an earlier video pull is still fresh.
    static boolean reportVisit(Backend api,long room,Session user,java.util.function.BooleanSupplier current)throws Exception{
        if(room<=0||user==null||!current.getAsBoolean())return false;
        Boolean paused=api.paused();
        if(!Boolean.FALSE.equals(paused)||!current.getAsBoolean())return false;
        api.enter(room,user);
        return true;
    }
    void liveStarted(long room,Session playingAs){
        if(!active()||!enabled()||playingAs!=owner||room<=0)return;
        if(deleting())replayed("live:"+room);
        int version=epoch;entering++;
        Bili.load(()->reportVisit(backend,room,playingAs,()->version==epoch&&playingAs==Session.active
            &&enabled()&&!Thread.currentThread().isInterrupted()),accepted->visitFinished(version,room,accepted),
            ignored->visitFinished(version,room,false));
    }
    private void visitFinished(int version,long room,boolean accepted){
        if(epoch!=version||!active())return;
        entering--;
        if(accepted){localViews.add("live:"+room);deletedThrough.remove("live:"+room);liveChanged=true;}
        advanceDeletion();refreshLiveIfVisible();
    }
    // Live and article history is created by the service. Only mark a row it actually returned.
    void viewedHere(String key,Session actor){
        if(!active()||actor!=owner||!enabled()||Boolean.TRUE.equals(paused))return;
        localViews.add(key);replayed(key);
    }
    // Use the server's history row and timestamp. Avoid a history pull while the stream starts.
    void refreshLiveIfVisible(){
        if(liveChanged&&!busy&&a.current() instanceof SavedPage page&&page.history())read(true);
    }
    void checkpoint(Clip clip,boolean complete,Session playingAs){
        if(!active()||!enabled()||playingAs!=owner)return;
        if(!HistoryRules.recordable(clip.kind,clip.bv,clip.cid,clip.position,complete))return;
        if(Boolean.TRUE.equals(paused)){flush();return;}
        Clip copy=Clip.decode(clip.encode());
        if(complete&&copy.duration>0)copy.position=copy.duration;
        copy.recorded=System.currentTimeMillis()/1000;copy.watchedHere=true;
        lib.put(Library.HISTORY,copy,true);
        ArrayList<Clip> pending=new ArrayList<>();pending.add(copy);
        String key=Library.historyKey(copy);
        replayed(key);
        for(Clip old:lib.list(Library.QUEUE))if(!Library.historyKey(old).equals(key))pending.add(old);
        lib.replace(Library.QUEUE,pending,50);flush();
    }
    private void schedule(){
        if(closed||!active()||!enabled()||!a.foreground)return;
        failures=Math.min(5,failures+1);
        long delay=3000L<<failures;retryAt=elapsed.getAsLong()+delay;
        Bili.MAIN.removeCallbacks(retry);Bili.MAIN.postDelayed(retry,delay);
    }
    static String form(Clip copy){
        return "bvid="+Uri.encode(copy.bv)+"&cid="+copy.cid+"&type="+(copy.episodeId>0?4:3)
            +"&played_time="+HistoryRules.report(copy.position,copy.duration)
            +(copy.episodeId>0?"&epid="+copy.episodeId+"&sid="+copy.seasonId:"");
    }
    private void flush(){
        if(!active()||working()||!enabled())return;
        long now=elapsed.getAsLong();
        if(now<retryAt){Bili.MAIN.removeCallbacks(retry);Bili.MAIN.postDelayed(retry,retryAt-now+25);return;}
        if(lastPrivacy==0||now-lastPrivacy>=60000){read(true);return;}
        if(Boolean.TRUE.equals(paused))return;
        List<Clip> changes=lib.list(Library.QUEUE);
        if(changes.isEmpty()||!HistoryRules.mayUpload(true,enabled(),paused,true))return;
        Clip sent=changes.get(changes.size()-1);Session session=owner;int version=epoch;
        uploading=true;notifyPage();
        push=Bili.load(()->{backend.send(sent,session);return true;},reply->{
            if(version!=epoch||!active())return;
            uploading=false;message="";failures=0;retryAt=0;
            Clip latest=lib.get(Library.QUEUE,sent);
            if(latest!=null&&HistoryRules.sameProgress(latest.cid,sent.cid,latest.recorded,sent.recorded,latest.position,sent.position))
                lib.put(Library.QUEUE,sent,false);
            notifyPage();advanceDeletion();flush();
        },error->{
            if(version!=epoch||!active())return;
            // On reconnect, compare against the latest cloud positions and privacy state before retrying.
            uploading=false;lastPrivacy=0;message="待联网后重试";notifyPage();schedule();advanceDeletion();
        });
    }
}
