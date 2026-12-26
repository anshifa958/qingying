package dev.qingying.viewer;

import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.Clip.*;

/** The labels and available filters belong to the selected catalogue, including the film "全部" grouping. */
final class IndexPage extends Page {
    static final String[] FILMS={"全部","电影","电视剧","纪录片","综艺"};
    static final int[] TYPES={102,2,5,3,7};
    static final Set<String> FIELDS=new HashSet<>(Arrays.asList("area","style_id","season_version","season_status",
        "spoken_language_type","copyright","is_finish","year","season_month","release_date","producer_id","payment"));
    static final class Rule {
        final String field;
        final List<String> labels=new ArrayList<>(),values=new ArrayList<>();
        int active;
        Rule(String field){this.field=field;}
        String value(){return values.get(active);}
    }
    static final class Filters {
        final String query;
        final List<Rule> rows=new ArrayList<>();
        boolean expanded;
        Filters(String query){this.query=query;}
        String path(int page){
            if(page<1)throw new IllegalArgumentException();
            StringBuilder p=new StringBuilder("/pgc/season/index/result?").append(query);
            for(Rule r:rows)if(!r.value().equals("-1"))p.append('&').append(r.field).append('=').append(Uri.encode(r.value()));
            return p.append("&sort=0&page=").append(page).append("&pagesize=21").toString();
        }
        static Filters parse(String query,JSONObject data,boolean kids){
            Filters f=new Filters(query);
            Rule order=new Rule("order");
            JSONArray opts=data.optJSONArray("order");
            if(opts!=null)for(int i=0;i<opts.length();i++){
                JSONObject opt=opts.optJSONObject(i);
                String value=field(opt,"field"),name=field(opt,"name");
                if(!value.matches("[0-9]{1,3}")||name.isEmpty())continue;
                order.values.add(value);order.labels.add(name);
            }
            if(!order.values.isEmpty())f.rows.add(order);
            JSONArray groups=data.optJSONArray("filter");Set<String> fields=new HashSet<>();
            if(groups!=null)for(int i=0;i<groups.length();i++){
                JSONObject group=groups.optJSONObject(i);
                String key=field(group,"field"),label=field(group,"name");
                if(!FIELDS.contains(key)||!fields.add(key))continue;
                JSONArray vals=group.optJSONArray("values");if(vals==null)continue;
                Rule r=new Rule(key);
                for(int n=0;n<vals.length();n++){
                    JSONObject pair=vals.optJSONObject(n);
                    String v=field(pair,"keyword"),display=field(pair,"name");
                    if(v.isEmpty()||v.length()>350||display.isEmpty()||display.length()>36||r.values.contains(v))continue;
                    if(display.equals("全部")&&!label.isEmpty())display+=label;
                    if(kids&&key.equals("style_id")&&"少儿".equals(display))r.active=r.values.size();
                    r.values.add(v);r.labels.add(display);
                }
                if(!r.values.isEmpty())f.rows.add(r);
            }
            return f;
        }
    }
    static String query(String name){
        if(name.equals("番剧")||name.equals("国创"))return "type=1&season_type="+(name.equals("番剧")?1:4);
        for(int i=0;i<FILMS.length;i++)if(FILMS[i].equals(name))return "type=0&index_type="+TYPES[i];
        return "type=0&index_type=1";
    }
    final Map<String,Filters> choices=new HashMap<>();
    final PullScroll scroll;
    final LinearLayout content,controls,grid,tail;
    final ArrayList<Catalog.Item> entries=new ArrayList<>();
    final Set<String> seen=new HashSet<>();
    Filters current;
    int version,page;
    boolean loading,more;
    String category;
    Future<?> job;

    IndexPage(MainActivity a,String name){
        super(a);
        int selected=Arrays.asList(FILMS).indexOf(name);
        boolean film=selected>=0||name.equals("找片看");
        LinearLayout body=col(a);addView(body,box(M,M));
        body.addView(ShowViews.title(a,film?"全部内容":name.equals("找番看")?"索引":name),lin(M,ux(94)));
        if(film)body.addView(new ShowViews.Strip(a,FILMS,Math.max(selected,0),ShowViews.Mode.TAB,i->select(FILMS[i])),lin(M,ux(70)));
        divider(body,0);
        scroll=new PullScroll(a);body.addView(scroll,weight(M,0));
        content=col(a);scroll.addView(content);
        controls=col(a);grid=col(a);tail=col(a);
        scroll.setup(content,0,()->select(category));
        content.addView(controls,lin(M,W));content.addView(grid,lin(M,W));content.addView(tail,lin(M,W));
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(y>oldY&&y+scroll.getHeight()+dp(290)>content.getHeight()&&!loading&&more)load(false);
        });
        select(film?FILMS[Math.max(selected,0)]:name);
    }
    private int cancel(){
        if(job!=null)job.cancel(true);
        return ++version;
    }
    private void select(String name){
        int mark=cancel();category=name;page=0;more=false;loading=true;
        scroll.scrollTo(0,0);entries.clear();seen.clear();
        controls.removeAllViews();grid.removeAllViews();tail.removeAllViews();tail.addView(busy(a),lin(M,dp(148)));
        current=choices.get(name);
        if(current!=null){drawControls();load(true);return;}
        String which=query(name);
        job=request(()->{
            JSONObject data=Catalog.data(Bili.get("/pgc/season/index/condition?"+which));
            Filters f=Filters.parse(which,data,name.equals("少儿"));
            if(f.rows.isEmpty())throw new Bili.Problem("暂未获取到筛选条件");
            return f;
        },filters->{
            if(mark!=version)return;
            current=filters;choices.put(name,filters);drawControls();load(true);
        },s->{
            if(mark!=version)return;
            loading=false;tail.removeAllViews();
            tail.addView(state(a,s,"重新加载",()->select(category)),lin(M,dp(264)));
        });
    }
    private void drawControls(){
        controls.removeAllViews();gap(controls,6);
        for(int i=0;i<current.rows.size();i++){
            if(i>=5&&!current.expanded)break;
            Rule r=current.rows.get(i);
            ShowViews.Strip chips=new ShowViews.Strip(a,r.labels.toArray(new String[0]),r.active,ShowViews.Mode.FILTER,n->{
                r.active=n;load(true);
            });
            controls.addView(chips,lin(M,ux(75)));
        }
        if(current.rows.size()>5){
            LinearLayout b=row(a);b.setGravity(Gravity.CENTER);
            b.addView(label(a,current.expanded?"收起筛选":"更多筛选",13,sub));
            b.addView(icon(a,current.expanded?"up":"down",sub,14),lin(dp(20),M));
            click(b,()->{current.expanded=!current.expanded;drawControls();});
            controls.addView(b,lin(M,ux(70)));divider(controls,0);
        }
        gap(controls,10);
    }
    static List<Catalog.Item> parseItems(JSONObject data){
        JSONArray list=data.optJSONArray("list");
        ArrayList<Catalog.Item> results=new ArrayList<>();
        if(list!=null)for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);Catalog.Item item=Catalog.item(row,false);
            if(item==null)continue;
            String detail=field(row,"order");
            if(!detail.isEmpty()&&!detail.equals(item.score))item.index=detail;
            results.add(item);
        }
        return results;
    }
    private void load(boolean fresh){
        if(current==null||!fresh&&(loading||!more))return;
        int mark=cancel();loading=true;
        if(fresh){scroll.scrollTo(0,0);page=0;entries.clear();seen.clear();grid.removeAllViews();}
        int target=page+1;String path=current.path(target);
        tail.removeAllViews();tail.addView(busy(a),lin(M,dp(94)));
        job=request(()->Catalog.data(Bili.get(path)),d->{
            if(mark!=version)return;
            loading=false;int count=entries.size();
            for(Catalog.Item item:parseItems(d))if(seen.add(item.key()))entries.add(item);
            page=target;more=Catalog.hasNext(d)&&entries.size()>count;
            tail.removeAllViews();
            if(entries.isEmpty()){
                tail.addView(state(a,"没有符合条件的作品","重置筛选",()->{choices.remove(category);select(category);}),lin(M,dp(205)));
                return;
            }
            if(count!=entries.size())ShowViews.append(a,grid,entries,true,count);
            TextView footer=label(a,more?"加载更多":"没有更多了",13,muted);
            if(more)click(footer,()->load(false));tail.addView(footer,lin(M,dp(51)));
        },s->{
            if(mark!=version)return;
            loading=false;tail.removeAllViews();tail.addView(state(a,s,"重试",()->load(fresh)),lin(M,dp(168)));
        });
    }
    private void drawGrid(){grid.removeAllViews();ShowViews.grid(a,grid,entries,true);}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        if(w!=oldW&&oldW>0&&!entries.isEmpty())post(()->{if(!ended)drawGrid();});
    }
}
