package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

/** Channel-provided collections only. A collection opens locally and never follows a remote web link. */
final class PlaylistPage extends Page {
    private final LinearLayout controls,grid;
    private final PullScroll scroll;
    private final List<Catalog.Group> collections=new ArrayList<>(),charts=new ArrayList<>();
    private int selected,version;
    PlaylistPage(MainActivity a,Catalog.Result home){
        super(a);
        LinearLayout body=col(a);body.addView(ShowViews.title(a,"片单广场"),lin(M,ux(94)));addView(body,box(M,M));
        controls=col(a);body.addView(controls,lin(M,W));
        scroll=new PullScroll(a);body.addView(scroll,weight(M,0));
        LinearLayout content=col(a);scroll.setup(content,0,this::reload);scroll.addView(content);
        grid=col(a);content.addView(grid,lin(M,W));
        if(home!=null)show(home);else reload();
    }
    private void reload(){
        int marker=++version;
        if(collections.isEmpty()&&charts.isEmpty()){grid.removeAllViews();grid.addView(busy(a),lin(M,dp(185)));}
        request(()->Catalog.home(false,""),d->{if(version==marker)show(d);},reason->{
            if(version!=marker)return;
            if(!collections.isEmpty()||!charts.isEmpty()){toast(a,reason);return;}
            grid.removeAllViews();grid.addView(state(a,reason,"重试",this::reload),lin(M,dp(224)));
        });
    }
    private void show(Catalog.Result home){
        collections.clear();charts.clear();controls.removeAllViews();
        Set<String> titles=new HashSet<>();
        for(Catalog.Section section:home.sections){
            if(section.kind==Catalog.Kind.PLAYLIST){
                for(Catalog.Group group:section.groups)if(titles.add(group.title))collections.add(group);
            }else if(section.kind==Catalog.Kind.RANK)charts.addAll(section.groups);
        }
        if(charts.isEmpty())selected=0;else if(collections.isEmpty())selected=1;
        if(!collections.isEmpty()&&!charts.isEmpty()){
            controls.addView(new ShowViews.Strip(a,new String[]{"推荐","热门排行榜"},selected,ShowViews.Mode.PILL,i->{
                selected=i;draw();
            }),lin(M,ux(83)));
        }
        draw();
    }
    private void draw(){draw(true);}
    private void draw(boolean reset){
        if(reset)scroll.scrollTo(0,0);
        grid.removeAllViews();gap(grid,6);
        List<Catalog.Group> list=selected==0?collections:charts;
        if(list.isEmpty()){grid.addView(state(a,"暂时没有可用片单","刷新",this::reload),lin(M,dp(225)));return;}
        int count=WindowLayout.columns(ShowViews.width(a),dp(300),dp(174),2,4);
        Set<Long> seen=new HashSet<>();for(Clip c:lib.list(Library.HISTORY))if(c.seasonId>0)seen.add(c.seasonId);
        for(int i=0;i<list.size();i+=count){
            LinearLayout line=row(a);line.setGravity(TOP);pad(line,12,0,12,0);
            for(int j=0;j<count;j++){
                if(j>0)line.addView(space(a),lin(dp(10),1));
                line.addView(i+j<list.size()?card(list.get(i+j),seen):space(a),weight(0,W));
            }
            grid.addView(line,marg(M,W,0,0,0,dp(11)));
        }
    }
    private View card(Catalog.Group group,Set<Long> seen){
        LinearLayout root=col(a);root.setBackground(round(back,12));pad(root,10,10,10,11);cut(root,12);
        AutoHeight art=new AutoHeight(a,1.49f,0);cut(art,6);
        int n=Math.min(3,group.items.size());
        for(int i=n-1;i>=0;i--){
            ImageView pic=Photos.make(a,group.items.get(i).clip.cover);cut(pic,5);
            pic.setColorFilter(i==2?0x90000000:i==1?0x65000000:CLEAR,android.graphics.PorterDuff.Mode.SRC_ATOP);
            LinearLayout stripe=row(a);
            if(i>0)stripe.addView(space(a),new LinearLayout.LayoutParams(0,1,i));
            stripe.addView(pic,new LinearLayout.LayoutParams(0,M,2));
            if(i+1<n)stripe.addView(space(a),new LinearLayout.LayoutParams(0,1,n-i-1));
            art.addView(stripe,box(M,M));
        }
        root.addView(art,lin(M,W));gap(root,9);
        root.addView(text(a,group.title,14,ink),lin(M,W));
        int count=0;for(Catalog.Item item:group.items)if(seen.contains(item.clip.aid))count++;
        String info=count>0?"本机看过 "+count+"/"+group.items.size()+" 部":"共 "+group.items.size()+" 部";
        root.addView(text(a,info,12,muted),lin(M,dp(22)));
        click(root,()->a.push(new CollectionPage(a,group)));
        return root;
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);
        if(w!=ow&&ow>0&&(!collections.isEmpty()||!charts.isEmpty()))post(()->{if(!ended)draw(false);});
    }
}

final class CollectionPage extends Page {
    final LinearLayout items;
    final Catalog.Group group;
    CollectionPage(MainActivity a,Catalog.Group group){
        super(a);this.group=group;
        LinearLayout body=col(a);addView(body,box(M,M));FrameLayout header=bar(a,"片单详情",a::pop);
        body.addView(header,lin(M,ux(93)));divider(body,0);
        ScrollView scroll=scroll(a);body.addView(scroll,weight(M,0));items=col(a);scroll.addView(items);draw();
    }
    private void draw(){
        items.removeAllViews();
        TextView title=multi(strong(text(a,group.title,18,ink)),3);pad(title,12,13,12,14);items.addView(title,lin(M,W));
        ShowViews.grid(a,items,group.items,true);
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){
        super.onSizeChanged(w,h,ow,oh);
        if(w!=ow&&ow>0)post(()->{if(!ended)draw();});
    }
}
