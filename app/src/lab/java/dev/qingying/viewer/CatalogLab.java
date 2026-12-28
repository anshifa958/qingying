package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Ui.*;

final class CatalogLab {
    private final Lab lab;
    private final MainActivity a;
    private final List<String> paths=Collections.synchronizedList(new ArrayList<>());
    private final HomePanel home;
    private final HomePanel.Lane anime,film;
    private volatile boolean offline;

    CatalogLab(Lab lab){
        this.lab=lab;a=lab.a;
        home=new HomePanel(a.main,(source,request)->Collections.singletonList(Lab.item(802)),this::load);
        anime=home.pages[HomePanel.ANIMATION];film=home.pages[HomePanel.CINEMA];
    }
    private void check(boolean pass,String name){lab.check(pass,name);}
    static JSONObject record(int n)throws JSONException{
        return new JSONObject().put("season_id",n).put("title","合成作品"+n)
            .put("new_ep",new JSONObject().put("index_show","更新至第7集"))
            .put("sub_title","合成副标题"+n).put("badge","独播")
            .put("report",new JSONObject().put("action_id","ignored-tracking"));
    }
    static JSONObject group(String name,int rank,int start)throws JSONException{
        return new JSONObject().put("title",name).put("url","bilibili://pgc/new_rank_list_page?index_id=101&rank_id="+rank)
            .put("sub_items",new JSONArray().put(record(start)).put(record(start)).put(record(start+1)));
    }
    static JSONObject block(String type,String name,JSONArray items)throws JSONException{
        return new JSONObject().put("type",type).put("title",name).put("module_data",new JSONObject().put("items",items));
    }
    static Catalog.Result result(boolean anime,boolean second)throws JSONException{
        JSONArray blocks=new JSONArray();
        if(!second){
            blocks.put(block("BANNER","禁用宣传",new JSONArray().put(record(905).put("cover","https://invalid.example/unused.jpg"))));
            blocks.put(block("SPOT_SCREENING","活动",new JSONArray().put(record(1001))));
            if(!anime)blocks.put(block("CARD_V","正在热播",new JSONArray().put(record(845))));
            blocks.put(block("RANK","热门排行榜",new JSONArray().put(group(anime?"番剧榜":"免费榜",118,701))
                .put(group(anime?"国创榜":"电影榜",119,706))));
            if(anime){
                blocks.put(block("RANK_CARD","校园榜",new JSONArray().put(record(101))));
                blocks.put(block("MIX_TIMELINE","",new JSONArray().put(group("即将上线",333,801))));
            }else blocks.put(block("COMMON_PLAYLIST","频道精选",new JSONArray().put(record(102))));
        }
        blocks.put(block(anime?"DOUBLE_FEED":"INLINE","猜你喜欢",new JSONArray().put(record(120)).put(record(second?130:120))));
        return Catalog.parse(new JSONObject().put("modules",blocks).put("has_next",1).put("next_cursor",anime?"16":"8"));
    }
    private Catalog.Result load(boolean anime,String cursor)throws Exception{
        paths.add(Catalog.path(anime,cursor));
        if(offline)throw new Bili.Problem("频道合成断网");
        return result(anime,!cursor.isEmpty());
    }
    private TextView find(View root,String name){
        if(root instanceof TextView&&name.contentEquals(((TextView)root).getText()))return (TextView)root;
        if(root instanceof ViewGroup){
            ViewGroup container=(ViewGroup)root;
            for(int i=0;i<container.getChildCount();i++){
                TextView response=find(container.getChildAt(i),name);if(response!=null)return response;
            }
        }
        return null;
    }
    void run(Runnable done){
        parse();
        check(!anime.cache().equals(film.cache())&&!anime.cache().equals("live")&&!film.cache().equals("popular"),"Distinct channel storage");
        a.lib.p.edit().remove(anime.cache()).remove(film.cache()).apply();
        a.stack.addView(home,box(M,M));home.deck.go(HomePanel.ANIMATION);
        lab.await(()->!anime.loading&&home.isLaidOut(),()->{
            check(anime.shows.first!=null&&anime.items.getChildCount()>4,"Animation loaded");
            check(anime.items.getChildAt(0) instanceof HorizontalScrollView&&find(anime.items.getChildAt(0),"时间表")!=null,"Shortcuts are first");
            check(find(anime.items,"禁用宣传")==null&&find(anime.items,"合成作品905")==null,"No banner");
            check(find(anime.items,"合成作品701")!=null&&find(anime.items,"合成作品706")==null,"First chart");
            find(anime.items,"国创榜").performClick();
            check(find(anime.items,"合成作品706")!=null&&find(anime.items,"合成作品701")==null,"Swap chart locally");
            check(paths.size()==1,"No additional chart request");
            anime.load(false);
            lab.await(()->!anime.loading,()->{
                check(anime.finished&&find(anime.items,"合成作品130")!=null,"Deduplicated append and repeated cursor stop");
                home.deck.go(HomePanel.CINEMA);
                lab.await(()->!film.loading,()->film(done));
            });
        });
    }
    private void film(Runnable done){
        check(find(film.items.getChildAt(0),"找片看")!=null&&find(film.items,"正在热播")!=null,"Cinema shortcuts and popular shows");
        check(find(film.items,"合成作品905")==null&&find(film.items,"频道精选")!=null,"Safe cinema sections");
        check(film.shows.next.equals("8")&&anime.shows.next.equals("16"),"Independent channel cursors");
        String cache=a.lib.p.getString(film.cache(),"");
        check(!cache.contains("ignored-tracking")&&!cache.contains("invalid.example"),"Channel cache contains metadata only");
        check(paths.equals(Arrays.asList("/ogv/page/v2/bangumi","/ogv/page/v2/bangumi?cursor=16","/ogv/page/v2/cinema")),"Channels never fell through to popular");
        FeedSource old=home.source;
        home.setSource(old==FeedSource.APP?FeedSource.WEB:FeedSource.APP);
        check(find(film.items,"正在热播")!=null&&home.deck.active==HomePanel.CINEMA,"Changing the recommendation endpoint leaves film lane intact");
        offline=true;home.reload();
        lab.await(()->!film.loading,()->{
            check(film.failedRefresh&&find(film.items,"合成作品845")!=null,"Refresh failure retains cinema content");
            film.clear();film.start();
            check(find(film.items,"合成作品845")!=null,"Cinema cache restored before response");
            lab.await(()->!film.loading,()->{
                check(!film.loading&&film.failedRefresh&&film.shows.first!=null,"Offline cache kept");
                for(HomePanel.Lane lane:home.pages)lane.clear();
                a.stack.removeView(home);
                a.lib.p.edit().putString(FeedSource.PREFERENCE,old.id).apply();
                done.run();
            });
        });
    }
    private void parse(){
        try{
            Catalog.Result r=result(true,false);
            check(r.sections.size()==3&&r.sections.get(0).kind==Catalog.Kind.RANK,"Only supported modules");
            Catalog.Group group=r.sections.get(0).first();
            check(group.rank==118&&group.items.size()==2,"Numeric rank and unique items");
            check(group.items.get(0).clip.kind.equals("season")&&group.items.get(0).clip.aid==701,"Native season route");
            check(group.items.get(0).index.equals("更新至第7集")&&group.items.get(0).subtitle.equals("合成副标题701"),"Episode and subtitle");
            check(r.sections.get(2).kind==Catalog.Kind.COMING&&r.sections.get(2).title.equals("即将上线"),"Calendar section");
            check(r.feed.size()==1&&Catalog.restore(r.snapshot()).sections.size()==3,"Unique feed and round trip");
            check(Catalog.restore("broken").empty(),"Damaged snapshot handled");
            check(Catalog.cursor("2&other=1").isEmpty()&&Catalog.cursor("-1").isEmpty()&&Catalog.cursor("18").equals("18"),"Safe cursor");
            JSONObject u=new JSONObject().put("type","UGC").put("oid",170001).put("title","测试资讯");
            check(Catalog.item(u,false).clip.bv.equals("BV17x411w7KC"),"Ranked video identifier");
            check(Catalog.item(new JSONObject().put("url","https://example.org").put("title","external"),false)==null,"No URL-only destination");
            check(IndexPage.query("找番看").equals("type=0&index_type=1")&&IndexPage.query("全部").endsWith("102"),"Animation and film indexes");
            check(IndexPage.query("番剧").endsWith("type=1")&&IndexPage.query("国创").endsWith("type=4"),"Separate animation categories");
            JSONObject order=new JSONObject().put("field","8").put("name","综合排序");
            JSONArray options=new JSONArray().put(new JSONObject().put("name","全部风格").put("keyword","-1"))
                .put(new JSONObject().put("name","少儿").put("keyword","10027"));
            JSONObject rules=new JSONObject().put("order",new JSONArray().put(order))
                .put("filter",new JSONArray().put(new JSONObject().put("field","style_id").put("values",options))
                .put(new JSONObject().put("field","other").put("values",options)));
            IndexPage.Filters filters=IndexPage.Filters.parse(IndexPage.query("少儿"),rules,true);
            check(filters.rows.size()==2&&filters.path(2).contains("style_id=10027")&&filters.path(2).contains("page=2"),"Filter allowlist and pagination");
            filters.rows.get(1).active=0;check(!filters.path(1).contains("style_id="),"Default filter omitted");
            JSONObject day=new JSONObject().put("is_today",1).put("day_of_week",7).put("date","12-27")
                .put("episodes",new JSONArray().put(record(820).put("pub_time","15:00").put("published",1).put("pub_index","第9集")));
            SchedulePage.Day d=SchedulePage.parse(new JSONArray().put(day)).get(0);
            check(d.week.equals("日")&&d.today&&d.events.size()==1&&d.events.get(0).released,"Schedule by service day");
            check(d.events.get(0).episode.equals("第9集")&&d.events.get(0).time.equals("15:00"),"Schedule episode and time");
            JSONObject tab=new JSONObject().put("rank_id",119).put("rank_title","国创榜").put("oid","{season_type:4}");
            List<ShowRanks.Tab> tabs=ShowRanks.parse(new JSONArray().put(tab).put(tab));
            check(tabs.size()==1&&tabs.get(0).path(101).endsWith("oid=%7Bseason_type%3A4%7D"),"Rank navigation data");
            Clip series=group.items.get(0).clip;
            JSONArray episodes=new JSONArray();
            for(int k=1;k<=1284;k++){
                episodes.put(new JSONObject().put("id",32000+k).put("cid",11000+k).put("aid",170001)
                    .put("title",String.valueOf(k)).put("long_title","合成集名").put("duration",91000));
            }
            episodes.put(episodes.get(0));episodes.put(new JSONObject().put("id",999));
            JSONObject info=new JSONObject().put("episodes",episodes).put("user_status",new JSONObject()
                .put("progress",new JSONObject().put("last_ep_id",32034).put("last_time",19)));
            SeasonPage.Info page=SeasonPage.Info.parse(series,info);
            check(page.clips.size()==1284&&page.last==32034,"Large season and duplicate/incomplete episode filtering");
            check(page.clips.get(33).position==19&&page.clips.get(34).position==0,"Resume applies to the correct episode only");
            check(page.clips.get(1).title.contains("第2集")&&page.clips.get(1).seasonId==701,"Episode title and season route");
            VideoQueue sequence=VideoQueue.season(a.lib.user,page.clips,33);
            check(sequence.series()&&sequence.title().equals("选集")&&sequence.current().cid==11034,"Series selection");
            check(sequence.count()==1284&&sequence.hasPrevious()&&sequence.hasNext(),"Episodes sharing a public video ID are distinct");
            check(sequence.select(1283)&&!sequence.hasNext()&&sequence.current().episodeId==33284,"Last episode boundary");
            check(sequence.select(0)&&!sequence.hasPrevious()&&sequence.current().episodeId==32001,"First episode boundary");
            check(SeasonPage.Info.parse(series,new JSONObject().put("publish",new JSONObject().put("is_started",0))).upcoming,"Upcoming programme state");
        }catch(JSONException e){throw new AssertionError(e);}
    }
}
