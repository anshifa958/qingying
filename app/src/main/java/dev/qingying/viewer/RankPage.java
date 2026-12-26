package dev.qingying.viewer;

import android.widget.*;
import android.view.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

final class RankPage extends Page{
    static final String[] NAMES={"全站","番剧","国创","动画","舞蹈","游戏","知识","科技","运动","汽车","美食","动物","鬼畜","时尚","娱乐","影视","纪录片","电影","剧集","综艺","音乐"};
    static final int[] IDS={0,-1,-4,1005,1004,1008,1010,1012,1018,1013,1020,1024,1007,1014,1002,1001,-3,-2,-5,-7,1003};
    final LinearLayout body;
    final HorizontalScrollView rail;
    final ScrollView list;
    final TabStrip strip;
    int version;
    RankPage(MainActivity a,boolean categories){this(a,categories,0);}
    RankPage(MainActivity a,boolean categories,int region){
        super(a);LinearLayout root=col(a);addView(root,box(M,M));
        LinearLayout head=row(a);
        head.addView(button(a,"back",sub,23,"返回",a::goBack),lin(ux(106),M));
        head.addView(text(a,categories?"分区排行榜":"全区排行榜",16,ink),weight(0,M));
        head.addView(button(a,"cache",sub,22,"离线缓存",()->a.push(new OfflinePage(a))),lin(ux(87),M));
        head.addView(button(a,"search",sub,22,"搜索",()->a.search("")),lin(ux(87),M));
        root.addView(head,lin(M,ux(105)));
        rail=rail(a);strip=new TabStrip(a,NAMES,0,false,98,this::load);rail.addView(strip,box(W,M));
        root.addView(rail,lin(M,ux(75)));rail.setElevation(dp(3));rail.setBackgroundColor(paper);
        list=scroll(a);body=col(a);list.addView(body);root.addView(list,weight(M,0));
        int initial=0;
        for(int i=0;i<IDS.length;i++)if(IDS[i]==region){initial=i;break;}
        load(initial);
    }
    void load(int i){
        int marker=++version;strip.select(i,true);
        rail.post(()->rail.smoothScrollTo(Math.max(0,(int)((i+.5f)*strip.itemWidth)-rail.getWidth()/2),0));
        body.removeAllViews();body.addView(busy(a),lin(M,dp(150)));list.scrollTo(0,0);
        String k="rank"+IDS[i];
        request(()->Bili.rank(IDS[i]),items->{
            if(version!=marker)return;
            body.removeAllViews();
            if(items.isEmpty()){unavailable(i,"此分区暂时没有榜单");return;}
            lib.saveFeed(k,items);render(items);fade(body);
        },s->{
            if(version!=marker)return;
            body.removeAllViews();List<Clip> old=lib.list(k);
            if(old.isEmpty())unavailable(i,s);
            else{
                TextView hint=label(a,"正在显示上次的榜单，点击重试",13,sub);click(hint,()->load(i));
                body.addView(hint,lin(M,dp(44)));render(old);
            }
        });
    }
    void unavailable(int i,String msg){
        body.addView(state(a,msg,"重新加载",()->load(i)),lin(M,dp(210)));
        TextView b=label(a,"查看全站排行",14,PINK);click(b,()->load(0));
        body.addView(b,lin(M,dp(44)));
    }
    void render(List<Clip> items){
        Map<Long,List<Clip>> grouped=new LinkedHashMap<>();
        for(Clip c:items)if(c.mid>0)grouped.computeIfAbsent(c.mid,k->new ArrayList<>()).add(c);
        Set<Long> seen=new HashSet<>();int n=0;
        for(Clip c:items){
            if(c.mid>0&&!seen.add(c.mid))continue;
            body.addView(Cards.horizontal(a,c,Cards.RANK,"",++n),lin(M,W));
            List<Clip> same=grouped.get(c.mid);
            if(same==null||same.size()<2)continue;
            LinearLayout extras=col(a);extras.setVisibility(GONE);
            TextView expand=label(a,"显示此UP主全部上榜视频  ﹀",12,muted);expand.setBackground(round(back,3));
            body.addView(expand,marg(M,ux(68),ux(21),0,ux(21),ux(18)));body.addView(extras,lin(M,W));
            click(expand,()->{
                if(extras.getChildCount()==0)for(int j=1;j<same.size();j++){
                    Clip other=same.get(j);extras.addView(Cards.horizontal(a,other,Cards.RELATED,"",0),lin(M,W));
                }
                boolean open=extras.getVisibility()!=VISIBLE;
                extras.setVisibility(open?VISIBLE:GONE);
                expand.setText(open?"收起  ︿":"显示此UP主全部上榜视频  ﹀");
                if(open)fade(extras);
            });
        }
    }
}
