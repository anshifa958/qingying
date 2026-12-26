package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;

/** One independent channel per home lane. The recommendation setting is intentionally not a parameter. */
final class HomeShows {
    interface Source {Catalog.Result load(boolean anime,String cursor)throws Exception;}
    final MainActivity a;
    final HomePanel home;
    final HomePanel.Lane lane;
    final boolean anime;
    private final Source source;
    private final LinkedHashSet<String> used=new LinkedHashSet<>();
    private final Map<String,String> selected=new HashMap<>();
    private final List<Catalog.Item> additional=new ArrayList<>();
    private final Set<String> seen=new HashSet<>();
    private LinearLayout grid;
    private View notice;
    private int drawnWidth,shown;
    Catalog.Result first;
    String next="";
    HomeShows(HomePanel home,HomePanel.Lane lane,Source source){
        this.home=home;this.a=home.a;this.lane=lane;this.source=source;
        anime=lane.index==HomePanel.ANIMATION;
    }
    void clear(){
        first=null;used.clear();additional.clear();seen.clear();selected.clear();
        grid=null;notice=null;next="";drawnWidth=shown=0;
    }
    void copyFrom(HomeShows other){
        first=other.first;next=other.next;
        used.addAll(other.used);selected.putAll(other.selected);additional.addAll(other.additional);seen.addAll(other.seen);
        if(first!=null){draw();footer();}
    }
    void start(){
        Catalog.Result saved=Catalog.restore(a.lib.p.getString(lane.cache(),""));
        if(!saved.empty())replace(saved);
        load(true);
    }
    void load(boolean refresh){
        if(home.owner.ended||(!refresh&&(lane.loading||lane.finished||next.isEmpty())))return;
        if(refresh&&lane.loading)lane.cancel();
        int marker=++lane.generation;
        String account=home.ownerId,cursor=refresh?"":next;
        lane.loading=true;lane.info="";lane.failedRefresh=false;
        if(notice!=null){lane.items.removeView(notice);notice=null;}
        lane.tail.removeAllViews();
        if(first==null){
            lane.items.removeAllViews();lane.items.addView(shortcuts(),lin(M,ux(92)));
            lane.items.addView(busy(a),lin(M,dp(139)));
        }else if(refresh)lane.showSpinner();
        else lane.tail.addView(busy(a),lin(M,dp(60)));
        fetch(cursor,refresh,marker,account,0);
    }
    private void fetch(String cursor,boolean refresh,int marker,String uid,int retry){
        lane.task=home.owner.request(()->source.load(anime,cursor),incoming->{
            if(marker!=lane.generation||!uid.equals(home.ownerId))return;
            if(refresh){
                if(incoming.empty()){error(true,"频道暂时没有内容");return;}
                replace(incoming);
                String cache=incoming.snapshot();
                if(!cache.isEmpty()&&cache.length()<=500000)a.lib.p.edit().putString(lane.cache(),cache).apply();
            }else{
                used.add(cursor);int before=additional.size();
                for(Catalog.Item v:incoming.feed)if(seen.add(v.key()))additional.add(v);
                next=incoming.cursor;
                lane.finished=next.isEmpty()||used.contains(next);
                if(before==additional.size()&&!lane.finished&&retry<2){fetch(next,false,marker,uid,retry+1);return;}
                if(before==additional.size())lane.finished=true;
                else drawGrid();
            }
            lane.loading=false;
            lane.hideSpinner();footer();
        },why->{if(marker==lane.generation&&uid.equals(home.ownerId))error(refresh,why);});
    }
    private void replace(Catalog.Result fresh){
        first=fresh;additional.clear();seen.clear();used.clear();
        for(Catalog.Item v:fresh.feed)seen.add(v.key());
        next=fresh.cursor;lane.finished=next.isEmpty();draw();
    }
    private void error(boolean refresh,String why){
        lane.loading=false;lane.info=why;lane.failedRefresh=refresh;lane.hideSpinner();lane.tail.removeAllViews();
        if(first==null){
            lane.items.removeAllViews();lane.items.addView(shortcuts(),lin(M,ux(92)));
            lane.items.addView(state(a,why,"重新加载",()->load(true)),lin(M,dp(238)));
        }else if(refresh){
            notice=label(a,"已保留上次内容 · "+why+" · 点击重试",12,sub);
            click(notice,()->load(true));lane.items.addView(notice,1,lin(M,dp(40)));footer();
        }else footer();
    }
    private void footer(){
        lane.tail.removeAllViews();
        String text=!lane.info.isEmpty()&&!lane.failedRefresh?lane.info+" · 点按重试":lane.finished?"已经到底了 · 点击刷新":"加载更多";
        TextView t=label(a,text,13,muted);
        click(t,()->{if(lane.finished)home.reload();else load(false);});
        lane.tail.addView(t,lin(M,dp(52)));
    }
    private View shortcuts(){
        HorizontalScrollView rail=rail(a);LinearLayout line=row(a);rail.addView(line,box(W,M));
        line.setPadding(ux(23),ux(23),ux(23),0);
        String[] titles=anime?new String[]{"找番看","时间表","番剧","国创","UP动画","少儿","动画种草","我的追番","排行榜"}
            :new String[]{"找片看","片单","电影","电视剧","纪录片","综艺","我的追剧","排行榜"};
        for(String title:titles){
            TextView t=label(a,title,13,ink);t.setBackground(round(back,6));pad(t,12,0,12,0);cut(t,6);
            click(t,()->open(title));line.addView(t,marg(W,ux(69),0,0,ux(15),0));
        }
        return rail;
    }
    private void open(String title){
        switch(title){
            case "时间表":a.push(new SchedulePage(a));break;
            case "我的追番":case "我的追剧":a.login(()->a.push(new MySeriesPage(a,anime?0:1)));break;
            case "排行榜":ranks(null);break;
            case "UP动画":a.push(new RankPage(a,true,1005));break;
            case "动画种草":a.search("动画种草");break;
            case "片单":a.push(new PlaylistPage(a,first));break;
            default:a.push(new IndexPage(a,title));
        }
    }
    private void ranks(Catalog.Group group){a.push(new ShowRanks(a,anime,first,group));}
    void resized(int width){
        if(first!=null&&width>0&&drawnWidth!=width)draw();
    }
    private void draw(){
        lane.items.removeAllViews();
        drawnWidth=home.getWidth()>0?home.getWidth():ShowViews.width(a);
        lane.items.addView(shortcuts(),lin(M,ux(92)));
        if(notice!=null)lane.items.addView(notice,lin(M,dp(40)));
        for(Catalog.Section s:first.sections)add(s);
        grid=col(a);shown=0;lane.items.addView(grid,lin(M,W));drawGrid();
    }
    private int selectedChart(Catalog.Section section){
        String last=selected.get(section.title);
        for(int i=0;i<section.groups.size();i++)if(section.groups.get(i).title.equals(last))return i;
        return 0;
    }
    private void add(Catalog.Section s){
        boolean isRank=s.kind==Catalog.Kind.RANK;
        boolean timeline=s.kind==Catalog.Kind.COMING;
        int index=selectedChart(s);
        Runnable more=null;
        if(isRank||s.kind==Catalog.Kind.TOP)more=()->ranks(s.groups.get(selectedChart(s)));
        if(s.kind==Catalog.Kind.PLAYLIST)more=()->a.push(new CollectionPage(a,s.first()));
        if(timeline)more=()->a.push(new SchedulePage(a));
        int height=isRank?ux(79):ux(81);
        lane.items.addView(ShowViews.heading(a,s.title,isRank?"更多榜单":timeline?"时间表":"查看更多",more),lin(M,height));
        HorizontalScrollView row=rail(a);
        if(isRank){
            String[] names=new String[s.groups.size()];
            for(int i=0;i<names.length;i++)names[i]=s.groups.get(i).title;
            ShowViews.Strip tabs=new ShowViews.Strip(a,names,index,ShowViews.Mode.RANK,n->{
                selected.put(s.title,s.groups.get(n).title);
                ShowViews.railItems(a,row,s.groups.get(n).items,s.kind,drawnWidth);
                fade(row);
            });
            lane.items.addView(tabs,marg(M,ux(64),0,0,0,ux(15)));
        }
        ShowViews.railItems(a,row,s.groups.get(index).items,s.kind,drawnWidth);
        lane.items.addView(row,marg(M,W,0,0,0,ux(15)));
    }
    private void drawGrid(){
        if(grid==null)return;
        if(first.feed.isEmpty()&&additional.isEmpty())return;
        if(shown==0)grid.addView(ShowViews.heading(a,first.feedTitle,"",null),lin(M,ux(82)));
        ArrayList<Catalog.Item> all=new ArrayList<>(first.feed);all.addAll(additional);
        ShowViews.append(a,grid,all,false,shown);shown=all.size();
    }
}
