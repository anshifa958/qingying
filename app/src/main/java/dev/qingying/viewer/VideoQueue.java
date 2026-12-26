package dev.qingying.viewer;

import android.widget.*;
import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Ui.*;

/** A play-all session has its own snapshot. Loading another favorite page never edits the folder. */
final class VideoQueue {
    interface Loader {Batch read(int page)throws Exception;}
    static final class Batch {
        final List<Clip> items=new ArrayList<>();
        boolean next;
    }
    static Batch read(long folder,int page)throws Exception{
        boolean favorite=folder>0;
        String api=favorite?"/x/v3/fav/resource/list?media_id="+folder+"&pn="+page+"&ps=20&order=mtime":"/x/v2/history/toview";
        JSONObject data=Bili.get(api).getJSONObject("data");
        return parse(data,favorite);
    }
    static Batch parse(JSONObject data,boolean favorite){
        Batch out=new Batch();
        JSONArray list=data.optJSONArray(favorite?"medias":"list");
        if(list==null)return out;
        for(int i=0;i<list.length();i++){
            JSONObject r=list.optJSONObject(i);if(r==null)continue;
            Clip c=Clip.parse(r);if(c==null)continue;
            if(favorite){
                c.favoriteId=r.optLong("id",c.aid);c.favoriteType=r.optInt("type",2);
                c.favoriteAt=r.optLong("fav_time");
                if(c.published<=0)c.published=r.optLong("pubtime");
                JSONObject up=r.optJSONObject("upper");c.author=Clip.field(up,"name");c.mid=up==null?0:up.optLong("mid");
                c.avatar=Clip.norm(Clip.field(up,"face"));c.cover=Clip.norm(Clip.field(r,"cover"));
                JSONObject count=r.optJSONObject("cnt_info");if(count!=null){c.views=count.optLong("play");c.dm=count.optLong("danmaku",count.optLong("danmu"));}
            }else WatchRecords.progress(c,r.optInt("progress"),null);
            out.items.add(c);
        }
        out.next=favorite&&data.optBoolean("has_more")&&list.length()>0;
        return out;
    }
    final PlaySequence sequence=new PlaySequence();
    VideoCollection collection;
    SeasonPage.Info catalogue;
    boolean reversed;
    final String account;
    private final List<Clip> items=new ArrayList<>();
    private final Set<String> ids=new HashSet<>();
    private final long folder;
    private Loader loader;
    private boolean more,busy;
    private int index,page;

    VideoQueue(String account,List<Clip> selected,long folder,int page,boolean more){
        this.account=account;this.folder=folder;this.page=page;this.more=more&&folder>0;
        add(selected);
    }
    static VideoQueue uploads(String account,List<Clip> selected,Loader source,int page,boolean more){
        VideoQueue result=new VideoQueue(account,selected,0,page,false);
        result.loader=source;result.more=more;return result;
    }
    // Episodes can share a BV identifier. Keep the catalogue order and select by episode, not by BV.
    static VideoQueue season(String account,List<Clip> episodes,int initial){
        VideoQueue sequence=new VideoQueue(account,Collections.emptyList(),0,0,false);
        sequence.items.addAll(episodes);
        if(!sequence.select(initial))throw new IllegalArgumentException("Invalid episode");
        return sequence;
    }
    // The picker includes the trailer, but auto-next, repeat and previous stay in their own queue.
    static VideoQueue season(String account,SeasonPage.Info catalogue,int index){
        boolean preview=index==catalogue.clips.size()&&catalogue.trailer!=null;
        VideoQueue q=preview?season(account,Collections.singletonList(catalogue.trailer),0)
            :season(account,catalogue.clips,index);
        q.catalogue=catalogue;
        return q;
    }
    int episodeCount(){return catalogue==null?count():catalogue.clips.size()+(catalogue.trailer==null?0:1);}
    int currentEpisode(){return catalogue!=null&&trailer()?catalogue.clips.size():index;}
    int displayPosition(int n){return reversed?episodeCount()-1-n:n;}
    Clip episodeAt(int n){
        if(catalogue==null)return at(n);
        return n<catalogue.clips.size()?catalogue.clips.get(n):catalogue.trailer;
    }
    boolean hasList(){return !trailer()||episodeCount()>1;}
    boolean canChoose(){return episodeCount()>1||more;}
    // Only a selection within this catalogue can keep the existing page and picker.
    boolean sameCatalogue(VideoQueue other){
        return other!=null&&account.equals(other.account)
            &&(series()&&(this==other||catalogue!=null&&catalogue==other.catalogue)
                ||collection!=null&&collection==other.collection);
    }
    void chooseEpisode(VideoPage owner,int n){
        if(!owner.current()||owner.queue!=this||!account.equals(owner.lib.user)
            ||n<0||n>=episodeCount()||n==currentEpisode())return;
        if(catalogue==null||!trailer()&&n<count()){jump(owner,n);return;}
        VideoQueue target=season(account,catalogue,n);
        target.reversed=reversed;target.sequence.until=sequence.until;target.sequence.continuing=true;
        owner.a.openQueue(target,owner.player.full);
    }
    static VideoQueue collection(String account,VideoCollection source,int initial){
        VideoQueue q=new VideoQueue(account,Collections.emptyList(),0,0,false);
        q.collection=source;
        q.items.addAll(source.items);
        if(!q.select(initial))throw new IllegalArgumentException("Invalid collection index");
        return q;
    }
    boolean series(){return !items.isEmpty()&&!"local".equals(items.get(0).kind)&&items.get(0).episodeId>0;}
    boolean trailer(){return series()&&items.size()==1&&"预告".equals(items.get(0).zone);}
    String title(){return collection!=null?"合集":series()?"选集":"播放列表";}
    private void add(List<Clip> input){
        for(Clip clip:input){
            boolean local="local".equals(clip.kind)&&(clip.uri.startsWith("content://")||clip.uri.startsWith("file://"));
            boolean video="video".equals(clip.kind)&&!clip.bv.isEmpty();
            if(!(local||video)||!ids.add(clip.key()))continue;
            items.add(Clip.decode(clip.encode()));
        }
    }
    int count(){return items.size();}
    int index(){return index;}
    boolean hasNext(){return index+1<count()||more;}
    boolean hasPrevious(){return index>0;}
    Clip current(){return items.get(index);}
    Clip at(int at){return items.get(at);}
    boolean select(int target){
        if(target<0||target>=count())return false;
        index=target;return true;
    }
    private void fetch(VideoPage owner,Runnable ready){
        if(busy||!more||!owner.current()||!account.equals(owner.lib.user))return;
        busy=true;int wanted=page+1,oldSize=count(),action=owner.player.transportRevision;
        boolean onEnd=owner.player.finished;
        owner.player.note("正在加载播放列表");
        owner.request(()->loader!=null?loader.read(wanted):read(folder,wanted),data->{
            busy=false;
            if(!account.equals(owner.lib.user)){
                if(owner.current()&&owner.player.finished&&owner.player.listening)owner.player.stopListening();
                return;
            }
            add(data.items);page=wanted;more=data.next&&count()>oldSize;
            if(owner.current()){
                if(action!=owner.player.transportRevision||onEnd&&(!owner.player.finished||!owner.player.canPlay()))return;
                if(count()>oldSize)ready.run();
                else if(owner.player.finished&&owner.player.repeat()==PlaySequence.LIST&&index>0&&owner.lib.yes("autoNext"))jump(owner,0);
                else stopAtEnd(owner,"列表已播放完毕");
            }
        },problem->{busy=false;if(owner.current())stopAtEnd(owner,problem);});
    }
    private void stopAtEnd(VideoPage owner,String reason){
        if(owner.player.finished&&owner.player.listening)owner.player.stopListening();
        owner.player.note(reason);
    }
    void jump(VideoPage owner,int target){
        if(!owner.current()||target==index||target<0||busy)return;
        if(!account.equals(owner.lib.user)){stopAtEnd(owner,"账号已变化，请重新打开列表");return;}
        if(target==count()&&more){fetch(owner,()->jump(owner,target));return;}
        if(select(target)){
            sequence.continuing=true;
            owner.a.openQueue(this,owner.player.full);
        }
    }
    void menu(VideoPage owner){
        if(!owner.current())return;
        String[] titles=new String[count()+(more?1:0)];
        for(int n=0;n<count();n++){
            Clip item=items.get(n);
            titles[n]=series()?Clip.or(item.episode,item.title):(n+1)+"   "+item.title;
        }
        if(more)titles[count()]="加载更多";
        Panels.options(owner.a,title()+"  "+(index+1)+"/"+count(),titles,index,n->{
            if(n==count()&&more)fetch(owner,()->menu(owner));else jump(owner,n);
        });
    }
}
