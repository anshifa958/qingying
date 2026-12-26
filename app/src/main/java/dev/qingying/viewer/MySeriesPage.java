package dev.qingying.viewer;

import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Account-owned subscriptions. Only season metadata is loaded until an episode is selected. */
final class MySeriesPage extends Page {
    static final int PAGE_SIZE=15;
    static final class Results {
        final ArrayList<Clip> shows=new ArrayList<>();
        int total;
    }
    static Results list(String uid,int type,int page)throws Exception{
        if(!uid.matches("[1-9][0-9]{0,18}")||type<1||type>2||page<1)throw new Bili.Problem("请先登录");
        JSONObject object=Bili.get("/x/space/bangumi/follow/list?vmid="+uid+"&type="+type+"&pn="+page+"&ps="+PAGE_SIZE);
        return parse(object.getJSONObject("data"));
    }
    static Results parse(JSONObject data){
        Results out=new Results();JSONArray list=data.optJSONArray("list");
        if(list==null)return out;
        out.total=Math.max(list.length(),data.optInt("total"));
        for(int i=0;i<list.length();i++){
            JSONObject record=list.optJSONObject(i);Clip show=Clip.season(record);
            if(show==null||show.title.isEmpty())continue;
            JSONObject ep=record.optJSONObject("new_ep");
            if(ep!=null){
                String image=Clip.norm(Clip.field(ep,"cover"));if(!image.isEmpty())show.cover=image;
                show.author=Clip.or(show.author,Clip.field(ep,"index_show"));
                show.published=ep.optLong("pub_time");
            }
            show.zone=Clip.field(record,"renewal_time");
            if("null".equals(show.zone))show.zone="";
            show.intro=Clip.field(record.optJSONObject("progress"),"index_show");
            if(show.author.isEmpty())show.author=Clip.or(show.zone,show.badge);
            out.shows.add(show);
        }
        return out;
    }
    private final Shelf shelf;
    private final TabStrip tabs;
    MySeriesPage(MainActivity a){this(a,0);}
    MySeriesPage(MainActivity a,int initial){
        super(a);
        LinearLayout layout=col(a);addView(layout,box(M,M));
        layout.addView(bar(a,"我的追番·追剧",a::pop),lin(M,ux(98)));
        shelf=new Shelf(this);
        tabs=new TabStrip(a,new String[]{"追番","追剧"},initial,true,138,this::select);
        layout.addView(tabs,lin(M,ux(79)));divider(layout,0);
        layout.addView(shelf,weight(M,0));select(initial);
    }
    private void select(int pos){tabs.select(pos,true);shelf.select(pos);}
    @Override void accountChanged(){if(current()&&!shelf.owner.equals(lib.user))a.pop();}

    static final class Shelf extends FrameLayout {
        private final Page pageOwner;
        private final MainActivity a;
        private final Library lib;
        private final ScrollView scroll;
        private final LinearLayout content;
        private final Set<Long> seen=new HashSet<>();
        final String owner;
        private int generation,active;
        private Future<?> job;
        Shelf(Page host){
            super(host.a);a=host.a;lib=host.lib;owner=lib.user;pageOwner=host;
            scroll=scroll(a);content=col(a);scroll.addView(content);addView(scroll,box(M,M));
        }
        void select(int pos){
            if(job!=null)job.cancel(true);generation++;active=pos;
            seen.clear();content.removeAllViews();scroll.scrollTo(0,0);load(1);
        }
        private void load(int page){
            int token=generation,type=active+1;
            View spinner=busy(a);content.addView(spinner,lin(M,dp(page==1?180:52)));
            job=pageOwner.request(()->list(owner,type,page),result->{
                if(token!=generation||!owner.equals(lib.user))return;
                content.removeView(spinner);int previous=seen.size();
                for(Clip show:result.shows){
                    if(!seen.add(show.aid))continue;
                    LinearLayout r=row(a);pad(r,12,9,12,9);ImageView pic=Photos.make(a,show.cover);cut(pic,5);
                    r.addView(pic,lin(dp(115),dp(72)));
                    LinearLayout desc=col(a);pad(desc,11,0,0,0);
                    desc.addView(multi(text(a,show.title,15,ink),2),lin(M,W));
                    if(!show.author.isEmpty())desc.addView(text(a,show.author,12,sub),lin(M,dp(22)));
                    if(!show.intro.isEmpty())desc.addView(text(a,show.intro,12,PINK),lin(M,dp(20)));
                    r.addView(desc,weight(0,W));click(r,()->a.open(show));content.addView(r,lin(M,W));divider(content,12);
                }
                if(seen.isEmpty())content.addView(state(a,active==0?"还没有追番":"还没有追剧","刷新",()->select(active)),lin(M,dp(255)));
                else if(seen.size()>previous&&seen.size()<result.total)
                    PagingFooter.add(content,"加载更多",14,sub,52,()->load(page+1));
                else content.addView(label(a,"没有更多了",12,muted),lin(M,dp(52)));
            },why->{
                if(token!=generation)return;
                content.removeView(spinner);
                LinearLayout error=col(a);content.addView(error,lin(M,W));
                error.addView(state(a,why,"重试",()->{content.removeView(error);load(page);}),lin(M,dp(197)));
            });
        }
    
    }
}

/** A compact rail appears only when the signed-in user has subscriptions. */
final class SeriesRail extends LinearLayout {
    private final Page parent;
    private final MainActivity a;
    private final String uid;
    private final List<Future<?>> jobs=new ArrayList<>();
    private final List<Clip> combined=new ArrayList<>();
    private int stamp,waiting;
    private boolean success;
    SeriesRail(Page page){
        super(page.a);parent=page;a=page.a;uid=page.lib.user;
        setOrientation(VERTICAL);setBackgroundColor(paper);setVisibility(GONE);
    }
    void stop(){stamp++;for(Future<?> job:jobs)job.cancel(true);jobs.clear();}
    void reload(){
        stop();if(uid.isEmpty()||!uid.equals(parent.lib.user))return;
        combined.clear();waiting=2;success=false;
        int id=stamp;
        for(int k=1;k<=2;k++){
            int type=k;
            jobs.add(parent.request(()->MySeriesPage.list(uid,type,1),r->{
                if(id!=stamp||!uid.equals(parent.lib.user))return;
                success=true;combined.addAll(r.shows);if(--waiting==0)render();
            },reason->{if(id==stamp&&uid.equals(parent.lib.user)&&--waiting==0)render();}));
        }
    }
    void render(){
        removeAllViews();
        if(combined.isEmpty()&&success){setVisibility(GONE);return;}
        setVisibility(VISIBLE);
        LinearLayout h=row(a);pad(h,12,0,0,0);
        h.addView(strong(text(a,"我的追番·追剧",14,ink)),weight(0,M));
        h.addView(label(a,"全部",12.5f,muted),lin(ux(99),M));
        click(h,()->a.push(new MySeriesPage(a)));addView(h,lin(M,ux(81)));
        if(combined.isEmpty()){
            TextView retry=label(a,"暂时无法获取追番列表，点击重试",13,sub);click(retry,this::reload);
            addView(retry,lin(M,ux(68)));return;
        }
        combined.sort((x,y)->Long.compare(y.published,x.published));
        HorizontalScrollView sc=rail(a);LinearLayout row=row(a);pad(row,12,0,6,0);sc.addView(row);
        Set<Long> seen=new HashSet<>();
        for(Clip c:combined){
            if(!seen.add(c.aid))continue;
            LinearLayout cell=col(a);FrameLayout picture=new FrameLayout(a);cut(picture,5);
            picture.addView(Photos.make(a,c.cover),box(M,M));
            if(!c.author.isEmpty()){
                TextView ep=text(a,c.author,11.5f,WHITE);pad(ep,6,4,6,1);
                ep.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0,0xb0000000}));
                picture.addView(ep,pos(M,ux(53),BOTTOM,0,0));
            }
            cell.addView(picture,lin(M,ux(131)));
            cell.addView(text(a,c.title,13,ink),marg(M,ux(39),0,ux(11),0,0));
            click(cell,()->a.open(c));row.addView(cell,marg(ux(212),W,0,0,ux(12),0));
        }
        addView(sc,marg(M,ux(181),0,0,0,ux(26)));
    }
}
