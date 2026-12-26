package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Subscribed UGC collections and other people's folders are read-only video lists. */
final class FavoriteSubscriptions extends LinearLayout {
    static final String TITLE="我的收藏与订阅";
    java.util.function.IntConsumer onCount=n->{};
    private static final int SIZE=20;

    static final class Item {
        final long id,mid,views;
        final int type,count;
        final boolean invalid;
        final String title,owner,cover;
        Item(JSONObject item){
            id=item.optLong("id");type=item.optInt("type");count=item.optInt("media_count",-1);
            invalid=item.optInt("state")==1;
            JSONObject stats=item.optJSONObject("cnt_info");
            views=item.optLong("view_count",stats==null?0:stats.optLong("play"));
            JSONObject upper=item.optJSONObject("upper");
            mid=upper==null?item.optLong("mid"):upper.optLong("mid",item.optLong("mid"));
            owner=Clip.field(upper,"name");cover=Clip.norm(Clip.field(item,"cover"));
            title=Clip.or(Clip.plain(Clip.field(item,"title")),label());
        }
        Item(VideoCollection series,Clip source){
            id=series.id;type=21;count=series.items.size();views=series.views;invalid=false;
            title=series.title;owner=source.author;mid=source.mid;
            cover=series.items.isEmpty()?source.cover:Clip.or(series.items.get(0).cover,source.cover);
        }
        String key(){return type+"."+id;}
        String label(){return type==21?"合集":"收藏夹";}
        CreatorFeed collection(){
            return new CreatorFeed(mid,owner,new CreatorFeed.Section(id,title),false,"");
        }
    }
    static final class Changes {
        private final Map<String,Item> pending=new LinkedHashMap<>();
        private final Map<String,Long> until=new HashMap<>();
        private int revision;
        void clear(){pending.clear();until.clear();revision++;}
        void confirm(Item item,boolean add){
            pending.remove(item.key());pending.put(item.key(),add?item:null);
            until.put(item.key(),android.os.SystemClock.elapsedRealtime()+30000);
            revision++;
        }
        Boolean state(String key){
            if(until.getOrDefault(key,0L)<=android.os.SystemClock.elapsedRealtime())return null;
            return pending.get(key)!=null;
        }
        void apply(List<Item> rows,boolean first){
            long now=android.os.SystemClock.elapsedRealtime();
            until.values().removeIf(time->time<=now);pending.keySet().retainAll(until.keySet());
            pending.forEach((key,item)->{
                if(item==null)rows.removeIf(i->i.key().equals(key));
                else if(first&&rows.stream().noneMatch(i->i.key().equals(key)))rows.add(0,item);
            });
        }
    }
    private static boolean next(JSONObject data,JSONArray list,int total,int page){
        if(list==null||list.length()==0)return false;
        return data.optBoolean("has_more",total>=0?page*SIZE<total:list.length()>=SIZE);
    }

    private final Page parent;
    private final MainActivity a;
    private final Item selected;
    private CreatorFeed collection;
    private final Set<String> seen=new HashSet<>();
    private final LinearLayout list,footer;
    private int generation,revision=-1;
    FavoriteSubscriptions(Page page,Item item){
        super(page.a);parent=page;a=page.a;selected=item;setOrientation(VERTICAL);
        list=col(a);footer=col(a);
        addView(list,lin(M,W));addView(footer,lin(M,W));
    }
    void refreshIfChanged(){if(revision!=a.account.saved.subscriptions.revision)reload();}
    void reload(){
        generation++;revision=a.account.saved.subscriptions.revision;
        collection=selected!=null&&selected.type==21?selected.collection():null;
        list.removeAllViews();footer.removeAllViews();seen.clear();
        onCount.accept(-1);
        if(a.account.logged&&(selected==null||getVisibility()==VISIBLE)&&!parent.ended)load(1);
    }
    private void load(int page){
        final int mark=generation;
        String uid=a.account.mid;
        footer.removeAllViews();footer.addView(busy(a),lin(M,dp(60)));
        Bili.Failure fail=why->{
            if(mark!=generation||!uid.equals(a.account.mid))return;
            footer.removeAllViews();
            footer.addView(state(a,why,"重试",()->load(page)),lin(M,dp(166)));
        };
        int before=seen.size();
        if(selected==null){
            parent.request(()->Bili.get("/x/v3/fav/folder/collected/list?up_mid="+uid+"&platform=web&ps="+SIZE+"&pn="+page)
                .getJSONObject("data"),data->{
                if(mark!=generation||!uid.equals(a.account.mid))return;
                JSONArray rows=data.optJSONArray("list");
                List<Item> batch=new ArrayList<>();
                for(int i=0;rows!=null&&i<rows.length();i++){
                    JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                    Item item=new Item(row);
                    if(item.id>0&&(item.type==11||item.type==21))batch.add(item);
                }
                int size=batch.size();
                a.account.saved.subscriptions.apply(batch,page==1);
                for(Item item:batch)if(seen.add(item.key()))addItem(item);
                boolean more=next(data,rows,data.optInt("count",-1),page);
                if(!more)onCount.accept(seen.size());
                else if(page==1)onCount.accept(Math.max(0,data.optInt("count",size)+batch.size()-size));
                finish(page,more&&size>0);
            },fail);
        }else{
            CreatorFeed feed=collection;
            parent.request(()->feed==null?VideoQueue.read(selected.id,page):feed.read(page),batch->{
                if(mark!=generation||!uid.equals(a.account.mid))return;
                int mode=selected.type==21?Cards.SUBSCRIPTION:Cards.FAVORITE;
                for(Clip c:batch.items)if(seen.add(c.key()))list.addView(Cards.horizontal(a,c,mode,"",0),lin(M,W));
                finish(page,seen.size()>before&&batch.next);
            },fail);
        }
    }
    private void finish(int page,boolean more){
        footer.removeAllViews();
        if(more)PagingFooter.add(footer,"加载更多",14,sub,52,()->load(page+1));
        else if(seen.isEmpty())footer.addView(label(a,selected==null?"暂无收藏和订阅":"暂无可播放的视频",14,muted),lin(M,dp(104)));
        else footer.addView(label(a,"没有更多了",12,muted),lin(M,dp(52)));
    }
    private void addItem(Item item){
        LinearLayout r=row(a);pad(r,12,10,12,10);
        FrameLayout cover=new FrameLayout(a);cut(cover,5);cover.addView(Photos.make(a,item.cover),box(M,M));
        if(item.count>=0){
            TextView tag=label(a,item.count+" 个视频",10.5f,WHITE);pad(tag,5,1,5,1);tag.setBackground(round(0x88000000,3));
            cover.addView(tag,pos(W,dp(19),BOTTOM|RIGHT,dp(3),dp(3)));
        }
        r.addView(cover,lin(ux(239),ux(135)));
        LinearLayout info=col(a);pad(info,10,0,3,0);r.addView(info,weight(0,ux(135)));
        TextView title=multi(text(a,item.title,14,ink),2);title.setGravity(TOP|START);
        info.addView(title,weight(M,0));
        if(!item.owner.isEmpty())info.addView(text(a,"创建者  "+item.owner,12,muted),lin(M,ux(31)));
        String summary=item.label()+(item.invalid?" · 已失效":item.views>0?" · "+number(item.views)+"播放":"");
        info.addView(text(a,summary,12,muted),lin(M,ux(32)));
        r.addView(button(a,"more",muted,16,"订阅操作",()->unsubscribe(item)),lin(dp(32),M));
        if(item.invalid)r.setAlpha(.58f);
        else click(r,()->{if(parent.current())a.push(new Detail(a,item));});
        list.addView(r,lin(M,W));divider(list,12);
    }
    private void unsubscribe(Item item){
        if(!parent.current())return;
        int mark=generation;Session user=Session.active;
        Panels.options(a,item.title,new String[]{"取消收藏"},-1,i->{
            if(mark!=generation||user!=Session.active)return;
            String action=item.type==21?"取消追更合集":"取消收藏公开收藏夹";
            Interactions.confirm(parent,action+"「"+item.title+"」？","取消收藏",()->{
                if(mark!=generation||user!=Session.active)return;
                Interactions.submit(parent,item.type==21?"/x/v3/fav/season/unfav":"/x/v3/fav/folder/unfav",
                    item.type==21?"platform=web&season_id="+item.id:"media_id="+item.id,()->{
                        a.account.saved.subscriptions.confirm(item,false);
                        reload();toast(a,"已取消收藏");
                    });
            });
        });
    }

    private static final class Detail extends Page {
        final FavoriteSubscriptions videos;
        final String account;
        Detail(MainActivity a,Item item){
            super(a);account=lib.user;
            LinearLayout body=col(a);addView(body,box(M,M));
            FrameLayout title=bar(a,item.title,a::pop);pad(title.getChildAt(0),54,0,54,0);
            body.addView(title,lin(M,ux(105)));divider(body,0);
            PullScroll scroll=new PullScroll(a);body.addView(scroll,weight(M,0));
            videos=new FavoriteSubscriptions(this,item);scroll.addView(videos);
            scroll.setup(videos,0,videos::reload);videos.reload();
        }
        @Override void accountChanged(){
            if(account.equals(lib.user))return;
            videos.setVisibility(GONE);videos.reload();if(current())a.pop();
        }
        @Override void onForeground(){if(videos.getVisibility()==GONE)post(()->{if(current())a.pop();});}
    }
}
