package dev.qingying.viewer;

import android.graphics.Rect;
import android.os.SystemClock;
import android.util.LruCache;
import java.lang.ref.WeakReference;
import java.util.*;
import org.json.JSONObject;

/** Metadata only. Room lists that already include official_verify need no extra requests. */
final class LiveHost {
    final long uid;
    final String name,face;
    final int verification;
    private final long fetched=SystemClock.elapsedRealtime();
    private static final LruCache<Long,LiveHost> cache=new LruCache<>(160);

    private LiveHost(long uid,String name,String face,int verification){
        this.uid=uid;this.name=name;this.face=face;this.verification=verification;
    }
    static LiveHost parse(JSONObject data){
        JSONObject room=data==null?null:data.optJSONObject("room_info");
        JSONObject anchor=data==null?null:data.optJSONObject("anchor_info");
        JSONObject base=anchor==null?null:anchor.optJSONObject("base_info");
        long uid=room==null?0:room.optLong("uid");
        if(uid<=0||base!=null&&base.optLong("uid",uid)!=uid)return null;
        JSONObject official=base==null?null:base.optJSONObject("official_info");
        int role=official==null?CreatorAvatar.UNKNOWN:official.optInt("role",CreatorAvatar.UNKNOWN);
        return new LiveHost(uid,Clip.field(base,"uname"),Clip.norm(Clip.field(base,"face")),
            role>=-1&&role<=1?role:CreatorAvatar.verification(base));
    }
    static LiveHost fetch(long id)throws Exception{
        JSONObject data=Bili.get(Bili.LIVE+"/xlive/web-room/v1/index/getH5InfoByRoom?room_id="+id).optJSONObject("data");
        LiveHost host=parse(data);
        if(host==null)throw new Bili.Problem("暂时无法获取主播信息");
        cache.put(id,host);return host;
    }
    boolean apply(Clip room){
        if(room.mid>0&&room.mid!=uid)return false;
        room.mid=uid;room.avatar=Clip.or(room.avatar,face);room.author=Clip.or(room.author,name);
        if(verification!=CreatorAvatar.UNKNOWN)room.verification=verification;
        return true;
    }
    static boolean missing(Clip room){
        if(room.mid>0&&room.verification!=CreatorAvatar.UNKNOWN&&!room.avatar.isEmpty()&&!room.author.isEmpty())return false;
        LiveHost known=cache.get(room.aid);
        return known==null||SystemClock.elapsedRealtime()-known.fetched>300_000L||!known.apply(room);
    }
    static CreatorAvatar portrait(MainActivity a,Clip room,boolean label){
        boolean needed=missing(room);
        CreatorAvatar avatar=new CreatorAvatar(a,room.avatar,room.verification,label);
        if(needed&&room.aid>0)avatar.whenVisible(()->queue(room,avatar));
        return avatar;
    }
    // Coalesce cards referring to the same room and leave the player/network pool free.
    private static final Map<Long,List<Target>> targets=new HashMap<>();
    private static final ArrayDeque<Long> waiting=new ArrayDeque<>();
    private static int active;
    private static final class Target {
        final Clip room;final WeakReference<CreatorAvatar> ref;
        Target(Clip room,CreatorAvatar avatar){this.room=room;ref=new WeakReference<>(avatar);}
        boolean visible(){
            CreatorAvatar view=ref.get();
            return view!=null&&view.isShown()&&view.getGlobalVisibleRect(new Rect());
        }
        void update(LiveHost host){
            CreatorAvatar view=ref.get();if(view==null)return;
            String old=room.avatar;
            if(!host.apply(room))return;
            if(!room.avatar.equals(old))view.photo(room.avatar);
            view.verify(room.verification);
        }
    }
    private static void queue(Clip room,CreatorAvatar avatar){
        List<Target> list=targets.get(room.aid);
        if(list==null){list=new ArrayList<>();targets.put(room.aid,list);waiting.addLast(room.aid);}
        list.add(new Target(room,avatar));pump();
    }
    private static void pump(){
        while(active<2&&!waiting.isEmpty()){
            long id=waiting.removeFirst();
            if(targets.get(id).stream().noneMatch(Target::visible)){
                for(Target target:targets.remove(id)){
                    CreatorAvatar view=target.ref.get();
                    if(view!=null)view.whenVisible(()->queue(target.room,view));
                }
                continue;
            }
            active++;
            Bili.load(()->fetch(id),host->done(id,host),why->done(id,null));
        }
    }
    private static void done(long id,LiveHost host){
        active--;
        List<Target> list=targets.remove(id);
        if(host!=null)for(Target target:list)target.update(host);
        pump();
    }
}
