package dev.qingying.viewer;

import android.app.AlertDialog;
import android.os.SystemClock;
import java.util.concurrent.Future;
import dev.qingying.viewer.LoginPolicy.Restore;
import static dev.qingying.viewer.Ui.*;

final class Account extends LoginState {
    final MainActivity a;
    final FriendApi.Changes relations=new FriendApi.Changes();
    final SavedChanges saved=new SavedChanges();
    final SentPosts sent;
    private int statsRevision;
    Passport.User profile;
    private Future<?> verification,stats;
    private PassportForms checkingApi;
    private boolean disposed;
    boolean reconnecting;
    private Restore paused;
    boolean paused(){return paused!=null;}
    private int attempts;
    private final Runnable retry=()->{if(!disposed&&aIsReady())refresh(false);};
    private final Runnable renew=()->{if(!disposed&&aIsReady())refresh(false);};
    private void schedule(Session session){
        Bili.MAIN.removeCallbacks(renew);
        if(session==null||disposed||!aIsReady())return;
        long wait=Math.max(5L,session.checkAt()-AppGrant.now());
        Bili.MAIN.postDelayed(renew,wait*1000L);
    }
    private boolean aIsReady(){return a.foreground&&!a.isFinishing()&&!a.isDestroyed();}
    private void cancelRetry(){Bili.MAIN.removeCallbacks(retry);Bili.MAIN.removeCallbacks(renew);attempts=0;reconnecting=false;}
    private void stopVerification(){
        if(checkingApi!=null){checkingApi.close();checkingApi=null;}
        if(verification!=null){verification.cancel(true);verification=null;}
    }
    /** Drop only live references. Do not discard the encrypted session or the user's history queue. */
    private void detach(){
        cancelStats();relations.clear();saved.clear();sent.reset();
        a.history.signedOut();Session.active=null;profile=null;a.lib.user="";reset();
    }
    private void pause(Restore reason){
        cancelRetry();stopVerification();detach();paused=reason;a.notifyAccount();
        if(a.restoring)a.ready();
    }
    private void interrupted(){
        paused=null;
        Session active=Session.active;
        if(!logged||active==null||!active.checked(AppPassport.installed,AppGrant.now())){
            detach();
            if(!Session.stored(a)){cancelRetry();a.notifyAccount();return;}
            if(!reconnecting&&a.current()==a.main)toast(a,"暂时无法确认账号，已保留本机登录状态");
            reconnecting=true;a.notifyAccount();
        }
        Bili.MAIN.removeCallbacks(retry);
        if(a.foreground)Bili.MAIN.postDelayed(retry,Math.min(60000L,4000L<<Math.min(4,attempts++)));
    }
    Account(MainActivity a){
        this.a=a;
        sent=new SentPosts(this,a.lib.p);
        Session.discardLegacy(a);
        a.lib.p.edit().remove("pendingAuth").remove("webSession").apply();
    }
    void resume(){
        if(disposed||a.current() instanceof LoginPage)return;
        // The installed provider is fixed for the lifetime of the process.
        if(paused==Restore.NO_PROVIDER||paused==Restore.OTHER_PROVIDER)return;
        Session session=Session.active;
        if(!due(Session.stored(a),session!=null,SystemClock.elapsedRealtime())
                &&(session==null||session.checkAt()>AppGrant.now())){
            if(logged){a.history.foreground();schedule(session);}
            return;
        }
        refresh(false);
    }
    void refresh(boolean manual){
        if(disposed||checking||a.current() instanceof LoginPage)return;
        Session owner=Session.active;
        if(owner==null&&!Session.stored(a))return;
        if(!AppPassport.installed.loginUnavailable().isEmpty()){
            pause(Restore.NO_PROVIDER);
            if(manual)toast(a,Restore.NO_PROVIDER.message);
            return;
        }
        Bili.MAIN.removeCallbacks(renew);Bili.MAIN.removeCallbacks(retry);
        stopVerification();
        PassportForms api=checkingApi=new PassportForms();
        int token=begin();
        verification=Bili.load(()->Passport.resume(owner==null?Session.restore(a):owner,api),result->{
            if(!pending(token)||disposed||checkingApi!=api)return;
            if(owner!=Session.active){stop(token);stopVerification();return;}
            stopVerification();
            if(result.state.paused()){pause(result.state);if(manual)toast(a,result.state.message);return;}
            if(result.state.clearsSession()){clear();toast(a,"登录授权已失效，请重新登录");return;}
            if(result.state!=Restore.VERIFIED){
                interrupted();if(a.restoring)a.ready();
                if(manual)toast(a,"授权暂时无法续期，已保留本机会话");
                return;
            }
            if(accept(result.user)&&manual)toast(a,"App 令牌与账号资料均已验证");
        },error->{
            if(checkingApi!=api||!stop(token)||disposed)return;
            stopVerification();
            if(manual)toast(a,"暂时无法验证，已保留当前账号");
            interrupted();
            if(a.restoring)a.ready();
        });
    }
    boolean accept(Passport.User user){
        if(user==null||!user.ready(AppPassport.installed)){
            cancel();interrupted();
            if(a.restoring)a.ready();
            return false;
        }
        paused=null;stopVerification();cancelRetry();cancel();int id=begin();String uid=user.session.uid();
        boolean changed=!uid.equals(mid);
        if(!confirm(id,true,uid,user.name,user.face,SystemClock.elapsedRealtime())){stop(id);return false;}
        cancelStats();if(changed){relations.clear();saved.clear();sent.reset();}
        stop(id);profile=user;user.install(a);schedule(user.session);
        a.lib.user=mid;a.history.signedIn(user.session);a.notifyAccount();if(a.restoring)a.ready();
        loadStats();
        return true;
    }
    private void cancelStats(){
        statsRevision++;
        if(stats!=null)stats.cancel(true);
        stats=null;
    }
    void loadStats(){
        if(disposed||!logged||stats!=null)return;
        String uid=mid;int revision=++statsRevision;
        stats=Bili.load(()->Bili.get("/x/web-interface/nav/stat").getJSONObject("data"),d->{
            if(disposed||revision!=statsRevision)return;
            stats=null;
            long now=SystemClock.elapsedRealtime();
            long following=relations.total(1,counts,d.optLong("following",-1),now);
            long fans=relations.total(2,counts,d.optLong("follower",-1),now);
            if(acceptCounts(uid,d.optLong("dynamic_count",-1),following,fans))a.countsChanged();
        },s->{if(revision==statsRevision)stats=null;});
    }
    // Only an unfiltered first page provides an account-wide total.
    int listTotal(boolean fans,int value){
        int index=fans?2:1;
        long fresh=relations.total(index,counts,value,SystemClock.elapsedRealtime());
        if(logged&&fresh>=0){
            if(counts==null)counts=new long[]{-1,-1,-1};
            if(counts[index]!=fresh){counts[index]=fresh;a.countsChanged();}
        }
        return (int)fresh;
    }
    void relationChanged(long peer,int action){
        if(!logged||disposed)return;
        cancelStats();
        relations.confirm(peer,action,counts,SystemClock.elapsedRealtime());
        a.countsChanged();
        for(Page page:new java.util.ArrayList<>(a.pages))if(!page.ended)page.relationChanged(peer,action);
        loadStats();
    }
    void logout(){
        new AlertDialog.Builder(a).setTitle("退出登录？")
            .setMessage("将清除轻映保存的登录信息和本机的账号缓存。云端内容及其他客户端不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("退出登录",(d,w)->clear()).show();
    }
    private void clear(){
        paused=null;
        cancelRetry();
        stopVerification();
        cancelStats();relations.clear();saved.clear();sent.reset();
        a.history.signedOut();a.lib.forgetAccount();Session.forget(a);profile=null;reset();a.notifyAccount();if(a.restoring)a.ready();
    }
    void close(){disposed=true;cancelRetry();cancel();stopVerification();cancelStats();}
    void prompt(boolean bottom){prompt(bottom,null);}
    void prompt(boolean bottom,Runnable after){
        if(logged){if(after!=null)after.run();else a.main.choose(2,true);return;}
        if(checking){toast(a,"正在恢复登录，请稍候");return;}
        if(paused()){
            AlertDialog.Builder notice=new AlertDialog.Builder(a).setTitle("登录恢复已暂停")
                .setMessage(paused.message).setNegativeButton("知道了",null)
                .setNeutralButton("退出登录",(d,w)->logout());
            if(paused==Restore.CLOCK)notice.setPositiveButton("重新核验",(d,w)->refresh(true));
            else if(paused==Restore.OTHER_PROVIDER)notice.setPositiveButton("重新登录",(d,w)->a.login(after));
            notice.show();return;
        }
        if(reconnecting){
            new AlertDialog.Builder(a).setTitle("正在恢复登录")
                .setMessage("本机已保存登录状态。可以重试连接，或使用其他方式登录。")
                .setNegativeButton("取消",null).setNeutralButton("重新登录",(d,w)->a.login(after))
                .setPositiveButton("重试连接",(d,w)->resume()).show();return;
        }
        a.login(after);
    }
}
