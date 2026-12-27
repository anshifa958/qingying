package dev.qingying.viewer;

import android.net.Uri;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.Future;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class FollowingView extends LinearLayout {
    final MainActivity a;final Page owner;final long creator;
    final PullScroll scroll;
    final LinearLayout body,people,cards;
    final TextView tail;
    View.OnScrollChangeListener headerScroll;
    final Set<String> ids=new HashSet<>();
    private final ArrayDeque<JSONObject> pendingCards=new ArrayDeque<>();
    private final Runnable appendCards=this::renderBatch;
    boolean busy,more=true;
    int batch=1,serial;
    String cursor="";final String type;final SeriesRail series;
    Future<?> task,frequent;
    FollowingView(Page page,long mid){this(page,mid,"all");}
    FollowingView(Page page,long mid,String filter){
        super(page.a);a=page.a;owner=page;creator=mid;type=filter;
        setOrientation(VERTICAL);setBackgroundColor(back);scroll=new PullScroll(a);
        body=col(a);scroll.setup(body,0,this::reload);scroll.addView(body);addView(scroll,weight(M,0));
        people=col(a);people.setBackgroundColor(paper);body.addView(people,lin(M,W));
        series=creator==0&&"video".equals(type)?new SeriesRail(page):null;
        if(series!=null)body.addView(series,marg(M,W,0,ux(19),0,0));
        cards=col(a);body.addView(cards,lin(M,W));tail=multi(label(a,"",13,muted),2);body.addView(tail,lin(M,dp(63)));
        scroll.keepVisibleRow(cards);
        click(tail,()->{if(!busy){if(more)fetch(false);else{scroll.scrollTo(0,0);reload();}}});
        scroll.setOnScrollChangeListener((v,x,y,old,prev)->{
            if(headerScroll!=null)headerScroll.onScrollChange(v,x,y,old,prev);
            if(y>prev&&more&&!busy&&y+v.getHeight()+dp(260)>=body.getHeight())fetch(false);
        });reload();
    }
    void stop(){
        removeCallbacks(appendCards);pendingCards.clear();
        serial++;if(task!=null)task.cancel(true);if(frequent!=null)frequent.cancel(true);
        if(series!=null)series.stop();
    }
    void reload(){
        stop();if(series!=null)series.reload();
        busy=false;fetch(true);int t=serial;
        if(creator==0)frequent=owner.request(()->{
            if("all".equals(type)){
                try{
                    JSONObject portal=Bili.get("/x/polymer/web-dynamic/v1/portal?up_list_more=1&web_location=333.1365").getJSONObject("data");
                    if(portal.has("up_list")||portal.has("live_users"))return portal;
                }catch(Exception unavailable){
                    if(Thread.currentThread().isInterrupted())throw unavailable;
                }
            }
            return Bili.get("/x/polymer/web-dynamic/v1/uplist?platform=web").getJSONObject("data");
        },data->{if(t==serial)drawPeople(data);},s->{});
    }
    private void drawPeople(JSONObject data){
        JSONObject regular=data.optJSONObject("up_list");
        JSONArray list=(regular==null?data:regular).optJSONArray("items");
        LiveFollows live=new LiveFollows("all".equals(type)?data.optJSONObject("live_users"):null,true);
        people.removeAllViews();
        if((list==null||list.length()==0)&&live.rooms.isEmpty())return;
        LinearLayout header=row(a);pad(header,12,0,12,0);
        header.addView(strong(text(a,"最常访问",14,ink)),lin(W,ux(39)));fill(header);
        if(series==null){
            if(live.count>0){
                TextView count=label(a,live.count+"人直播中",12,muted);
                click(count,()->a.push(new LiveFollowingPage(a)));header.addView(count,lin(W,M));
                header.addView(label(a," · ",12,muted),lin(W,M));
            }
            LinearLayout more=row(a);more.addView(label(a,"更多",12.25f,muted),lin(W,M));
            more.addView(icon(a,"next",muted,12),lin(ux(22),M));
            click(more,()->a.push(new FriendsPage(a,false)));header.addView(more,lin(W,M));
        }
        people.addView(header,lin(M,ux(63)));
        HorizontalScrollView strip=rail(a);LinearLayout slots=row(a);slots.setGravity(TOP);slots.setPadding(ux(16),0,ux(16),0);strip.addView(slots);
        Set<Long> shown=new HashSet<>();
        for(Clip room:live.rooms){
            shown.add(room.mid);
            LinearLayout slot=col(a);slot.setGravity(CENTER_HORIZONTAL);
            slot.addView(LiveBadge.portrait(a,room),lin(dp(55),dp(58)));
            slot.addView(label(a,room.author,12,sub),marg(M,ux(53),ux(7),ux(4),ux(7),0));
            click(slot,()->a.open(room));slots.addView(slot,lin(ux(139),W));
        }
        boolean separate=!live.rooms.isEmpty();
        for(int i=0;list!=null&&i<list.length();i++){
            JSONObject item=list.optJSONObject(i);if(item==null||item.optLong("mid")<=0)continue;
            long mid=item.optLong("mid");String name=Clip.field(item,"uname");
            if(!shown.add(mid))continue;
            if(separate){
                View rule=space(a);rule.setBackgroundColor(edge);
                slots.addView(rule,marg(1,dp(40),dp(3),dp(7),dp(3),0));separate=false;
            }
            LinearLayout slot=col(a);slot.setGravity(CENTER_HORIZONTAL);FrameLayout face=new FrameLayout(a);
            boolean unread=item.optBoolean("has_update")||item.optInt("has_update")>0;
            face.addView(new CreatorAvatar(a,Clip.field(item,"face"),unread?-1:CreatorAvatar.verification(item)),box(M,M));
            if(unread){
                View dot=space(a);dot.setBackground(outline(PINK,8,paper,1.5f));face.addView(dot,pos(ux(21),ux(21),RIGHT|BOTTOM,ux(4),0));
            }
            slot.addView(face,lin(ux(98),ux(98)));slot.addView(label(a,name,12,sub),marg(M,ux(53),ux(7),ux(15),ux(7),0));
            click(slot,()->a.push(new CreatorPage(a,mid,name)));slots.addView(slot,lin(ux(139),W));
        }
        people.addView(strip,marg(M,ux(183),0,ux(9),0,ux(7)));
    }
    private void fetch(boolean initial){
        if(busy||owner.ended)return;
        busy=true;tail.setText(initial?"正在刷新…":"正在加载…");
        if(initial&&cards.getChildCount()==0)cards.addView(Ui.busy(a),lin(M,dp(220)));
        int stamp=serial,page=initial?1:batch;String offset=initial?"":cursor;
        long mid=creator;
        String url="/x/polymer/web-dynamic/v1/feed/all?type="+type
            +"&timezone_offset=-480&features=itemOpusStyle&page="+page+"&offset="+Uri.encode(offset);
        task=owner.request(()->(mid==0?Bili.get(url):Bili.webGet("/x/polymer/web-dynamic/v1/feed/space",
            "host_mid",""+mid,"timezone_offset","-480","features","itemOpusStyle","page",""+page,
            "offset",offset,"web_location","333.1387")).getJSONObject("data"),d->{
            if(stamp!=serial)return;
            if(initial){cards.removeAllViews();ids.clear();}
            JSONArray list=d.optJSONArray("items");int count=ids.size();
            if(list!=null)for(int i=0;i<list.length();i++){
                JSONObject item=list.optJSONObject(i);if(item==null||!ids.add(item.optString("id_str",item.optString("id"))))continue;
                pendingCards.addLast(item);
            }
            cursor=Clip.field(d,"offset");batch=page+1;
            more=d.optBoolean("has_more")&&ids.size()>count&&!cursor.isEmpty()&&!cursor.equals(offset);
            if(ids.isEmpty()){cards.removeAllViews();cards.addView(state(a,"暂时没有动态","刷新",this::reload),lin(M,dp(245)));}
            renderBatch();
        },s->{
            if(stamp!=serial)return;busy=false;more=false;
            if(ids.isEmpty()){cards.removeAllViews();cards.addView(state(a,s,"重新加载",this::reload),lin(M,dp(265)));}
            tail.setText(s+" · 点按刷新");
        });
    }
    static JSONObject obj(JSONObject d,String name){JSONObject o=d==null?null:d.optJSONObject(name);return o==null?new JSONObject():o;}
    private void renderBatch(){
        if(owner.ended)return;
        // A page can contain many image grids and quoted posts. Leave time for
        // scrolling, layout and drawing even when the next page arrives mid-fling.
        long start=System.nanoTime();
        for(int i=0;i<2&&!pendingCards.isEmpty();i++){
            cards.addView(new PostCard(owner,pendingCards.removeFirst(),false),marg(M,W,0,ux(19),0,0));
            if(System.nanoTime()-start>=3_000_000L)break;
        }
        if(!pendingCards.isEmpty()){postOnAnimation(appendCards);return;}
        busy=false;
        tail.setText(more?"加载更多":"没有更多动态了 · 点按刷新");
    }
}
