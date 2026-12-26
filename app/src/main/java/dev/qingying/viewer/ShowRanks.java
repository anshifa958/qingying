package dev.qingying.viewer;

import android.net.Uri;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.Future;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.Clip.*;
import static android.view.Gravity.*;

/** Native rank tabs. If the extended chart is unavailable, keep the corresponding home preview. */
final class ShowRanks extends Page {
    static final class Tab {
        final int id;final String name,oid;
        Catalog.Group preview;
        Tab(int id,String name,String oid){this.id=id;this.name=name;this.oid=oid;}
        String path(int index){
            return "/pgc/season/rank/v2/list?index_id="+index+"&rank_id="+id+"&oid="+Uri.encode(oid);
        }
    }
    static List<Tab> parse(JSONArray list){
        ArrayList<Tab> tabs=new ArrayList<>();Set<Integer> ids=new HashSet<>();
        if(list==null)return tabs;
        for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);
            String name=field(row,"rank_title"),oid=field(row,"oid");
            if(row==null||name.isEmpty()||name.length()>24||oid.isEmpty()||oid.length()>260)continue;
            int id=row.optInt("rank_id");if(id>0&&ids.add(id))tabs.add(new Tab(id,name,oid));
        }
        return tabs;
    }
    private final LinearLayout chips,content,rows;
    private final TextView note;
    private final PullScroll scroll;
    private final int indexId;
    private final LinkedHashMap<String,Catalog.Group> local=new LinkedHashMap<>();
    private final ArrayList<Tab> tabs=new ArrayList<>();
    private final Catalog.Group initial;
    private final TextView loadMore;
    private List<Catalog.Item> entries=Collections.emptyList();
    private int version,rendered;
    private Tab selected;
    private Future<?> task;
    ShowRanks(MainActivity a,boolean anime,Catalog.Result home,Catalog.Group initial){
        super(a);this.initial=initial;indexId=anime?101:105;
        if(home!=null)for(Catalog.Section s:home.sections)if(s.kind==Catalog.Kind.RANK||s.kind==Catalog.Kind.TOP)
            for(Catalog.Group g:s.groups)local.putIfAbsent(g.title,g);
        LinearLayout body=col(a);addView(body,box(M,M));
        body.addView(ShowViews.title(a,"热门榜单"),lin(M,ux(94)));
        chips=col(a);body.addView(chips,lin(M,W));divider(body,0);
        scroll=new PullScroll(a);body.addView(scroll,weight(M,0));
        content=col(a);scroll.addView(content);scroll.setup(content,0,()->{if(selected!=null)select(selected);else load();});
        note=label(a,"",12,muted);content.addView(note,lin(M,dp(34)));
        rows=col(a);content.addView(rows,lin(M,W));
        loadMore=label(a,"加载更多",13,muted);click(loadMore,this::append);content.addView(loadMore,lin(M,dp(54)));
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{
            if(y>oy&&y+scroll.getHeight()+dp(240)>=content.getHeight()&&rendered<entries.size())append();
        });
        load();
    }
    private void load(){
        int mark=++version;if(task!=null)task.cancel(true);
        reset();tabs.clear();selected=null;chips.removeAllViews();
        task=request(()->{
            JSONObject j=Bili.get("/pgc/season/rank/tabs?index_id="+indexId);
            return parse(j.has("result")?j.optJSONArray("result"):j.optJSONArray("data"));
        },items->{if(mark==version)setup(items);},err->{if(mark==version)setup(Collections.emptyList());});
    }
    private void setup(List<Tab> remote){
        tabs.addAll(remote);
        Set<String> seen=new HashSet<>();
        for(Tab tab:tabs){tab.preview=local.get(tab.name);seen.add(tab.name);}
        for(Catalog.Group group:local.values())if(seen.add(group.title)){
            Tab t=new Tab(group.rank,group.title,"");t.preview=group;tabs.add(t);
        }
        if(tabs.isEmpty()){
            rows.removeAllViews();rows.addView(state(a,"暂时无法获取榜单","重试",this::load),lin(M,dp(235)));return;
        }
        String[] names=new String[tabs.size()];int pos=0;
        for(int i=0;i<tabs.size();i++){
            Tab t=tabs.get(i);names[i]=t.name;
            if(initial!=null&&(t.name.equals(initial.title)||t.id>0&&t.id==initial.rank))pos=i;
        }
        chips.addView(new ShowViews.Strip(a,names,pos,ShowViews.Mode.TAB,n->select(tabs.get(n))),lin(M,ux(79)));
        select(tabs.get(pos));
    }
    private void reset(){
        entries=Collections.emptyList();rendered=0;scroll.scrollTo(0,0);
        note.setText("");rows.removeAllViews();rows.addView(busy(a),lin(M,dp(143)));loadMore.setVisibility(GONE);
    }
    private void select(Tab t){
        int mark=++version;selected=t;
        if(task!=null)task.cancel(true);
        reset();
        if(t.oid.isEmpty()){fallback(t,"暂无完整榜单");return;}
        task=request(()->Catalog.data(Bili.get(t.path(indexId))),result->{
            if(mark!=version)return;
            List<Catalog.Item> list=Catalog.items(result.optJSONArray("season_vo_list"),false);
            if(list.isEmpty()){fallback(t,"暂无完整榜单");return;}
            show(list,field(result,"note"));
        },s->{if(mark==version)fallback(t,s);});
    }
    private void fallback(Tab tab,String why){
        if(tab.preview!=null){show(tab.preview.items,"当前展示首页榜单 · 下拉重试");return;}
        rows.removeAllViews();rows.addView(state(a,why,"重新加载",()->select(tab)),lin(M,dp(222)));
    }
    private void show(List<Catalog.Item> list,String info){
        rows.removeAllViews();entries=list;rendered=0;note.setText(info);append();
    }
    private void append(){
        int limit=Math.min(entries.size(),rendered+18);
        while(rendered<limit){
            Catalog.Item item=entries.get(rendered);int position=++rendered;
            LinearLayout line=row(a);pad(line,12,7,12,7);
            int w=dp(95);
            line.addView(ShowViews.poster(this.a,item,Catalog.Kind.TOP,position,false),lin(w,W));
            LinearLayout details=col(a);pad(details,12,0,0,0);
            details.addView(multi(strong(text(a,item.clip.title,15,ink)),2),lin(M,W));
            LinearLayout meta=row(a);
            if(!item.score.isEmpty())meta.addView(strong(text(a,item.score+" 分  ",13,0xffff9252)));
            meta.addView(text(a,or(item.style,item.index),12,sub),weight(0,W));
            details.addView(meta,lin(M,dp(24)));
            String summary=or(item.summary,item.subtitle);
            if(!summary.isEmpty())details.addView(multi(text(a,summary,12,muted),2),lin(M,W));
            TextView play=label(a,"season".equals(item.clip.kind)?"看正片":"看视频",12,PINK);
            play.setBackground(round(pinkTint,5));click(play,()->item.open(a));
            details.addView(play,marg(dp(73),dp(27),0,dp(8),0,0));
            line.addView(details,weight(0,W));click(line,()->item.open(a));
            rows.addView(line,lin(M,W));
        }
        loadMore.setVisibility(rendered<entries.size()?VISIBLE:GONE);
    }
}
