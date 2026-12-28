package dev.qingying.viewer;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.FeedSource.*;

final class FeedLab {
    private final Lab lab;
    private final MainActivity a;
    private final Library storage;
    private final CountDownLatch release=new CountDownLatch(1);
    private final List<String> requests=Collections.synchronizedList(new ArrayList<>());
    private final HomePanel panel;
    private final HomePanel.Lane lane;
    private final String previous;
    private volatile boolean late,fail;
    private int appRequests;

    FeedLab(Lab lab){
        this.lab=lab;a=lab.a;storage=lab.lib;
        previous=storage.p.getString(FeedSource.PREFERENCE,null);
        storage.p.edit().putString(FeedSource.PREFERENCE,APP.id).apply();
        panel=new HomePanel(a.main,this::load);
        lane=panel.pages[HomePanel.RECOMMEND];
    }
    private void check(boolean ok,String what){lab.check(ok,what);}
    private List<Clip> load(FeedSource source,FeedSource.Request request)throws Exception{
        int pg=request.number()-1;
        requests.add(source.id+":"+pg);
        if(source==APP&&appRequests++==0){
            // Reproduce a delayed response already in flight during two changes of source.
            try{release.await(6,TimeUnit.SECONDS);}catch(InterruptedException ignored){release.await(6,TimeUnit.SECONDS);}
            late=true;return Collections.singletonList(Lab.item(811));
        }
        if(fail)throw new Bili.Problem("合成连接错误");
        List<Clip> result=new ArrayList<>();
        if(source==WEB&&pg==2)result.add(Lab.item(400));
        for(int i=0;i<12;i++)result.add(Lab.item((source==APP?300:400)+pg+i*1000));
        return result;
    }
    private boolean item(int index,int number){
        return index<lane.records.size()&&Lab.item(number).key().equals(lane.records.get(index).key());
    }
    private int markerRow(){
        for(int i=0;i<lane.rows.getChildCount();i++)if(lane.rows.getChildAt(i).isClickable())return i;
        return -1;
    }
    void run(Runnable done){
        parse();
        check(Arrays.equals(HomePanel.NAMES,new String[]{"直播","推荐","动画","影视","热门"}),"Five home labels");
        check(panel.deck.active==1&&panel.tabs.tabs[1].isLongClickable(),"Default recommendation and shortcut");
        check(panel.tabs.tabs.length==5&&panel.pages.length==5,"All five pages");
        check(panel.pages[HomePanel.HOT].key.equals("popular"),"Popular survives tab insertion");
        a.stack.addView(panel,box(M,M));panel.refreshIfEmpty();
        lab.await(()->!requests.isEmpty()&&panel.isLaidOut(),()->{
            int x=-1;
            for(android.widget.TextView tab:panel.tabs.tabs){
                check(tab.getLeft()>=x&&tab.getLineCount()==1&&tab.getLayout().getEllipsisCount(0)==0,"Truncated or overlapping tabs");
                x=tab.getRight();
            }
            check(requests.get(0).equals("app:0")&&panel.source==APP,"App initial request");
            check(!panel.setSource(APP)&&requests.size()==1,"Selecting the same source is a no-op");
            check(panel.setSource(WEB)&&storage.feedSource()==WEB,"Immediate, persisted web switch");
            lab.await(()->!lane.loading,()->{
                check(lane.records.size()==10&&item(0,400)&&lane.page==0,"Ten initial web recommendations");
                check(lane.feedSession.prepare(true,0,"",2,0).number()==2,"Web sequence advanced");
                lane.load(false);
                lab.await(()->!lane.loading,()->{
                    check(lane.records.size()==22&&item(10,401)&&lane.page==1,"Web append");
                    check(markerRow()<0,"No previous batch marker on initial load or append");
                    panel.reload();
                    lab.await(()->!lane.loading,()->{
                        check(lane.records.size()==20&&item(0,402)&&item(10,400)&&item(19,9400)&&lane.page==0,
                            "Refresh keeps only the previous ten behind ten unique videos");
                        int columns=panel.single?1:Cards.columns(a);
                        check(markerRow()==(10+columns-1)/columns,"Full-width refresh marker after the new batch");
                        panel.toggleDislike(lane.records.get(0));
                        check(markerRow()==(9+columns-1)/columns,"Hidden new cards never mix with old cards");
                        panel.toggleDislike(lane.records.get(0));
                        panel.setSource(APP);
                        lab.await(()->!lane.loading,()->{
                            check(lane.records.size()==10&&item(0,300)&&lane.page==0&&markerRow()<0,"Fresh mobile page after switch");
                            release.countDown();lab.await(()->late,()->lab.main.postDelayed(()->mobile(done),160));
                        });
                    });
                });
            });
        });
    }
    private void mobile(Runnable done){
        check(item(0,300)&&lane.records.size()==10,"A stale result replaced a newer source");
        check(storage.recommendations().size()==10&&storage.recommendations().get(0).key().equals(Lab.item(300).key()),"Current cache");
        check(storage.list(WEB.cache(storage.user)).get(0).key().equals(Lab.item(402).key()),"Independent stored web data");
        lane.load(false);
        lab.await(()->!lane.loading,()->{
            check(item(0,300)&&item(10,301)&&lane.page==1,"App append");
            fail=true;panel.setSource(WEB);
            check(item(0,402)&&item(10,400)&&lane.records.size()==20&&panel.source==WEB,"Loading target cache, no data from previous source");
            lab.await(()->!lane.loading,()->{
                check(item(0,402)&&lane.info.contains("Web 端")&&lane.failedRefresh,"Failure keeps target feed and says which source failed");
                check(lane.feedSession.prepare(true,0,"",2,0).number()==1,"New Web session, no advance on failure");
                fail=false;panel.reload();
                lab.await(()->!lane.loading,()->{
                    check(item(0,400+10000)&&item(10,402)&&lane.records.size()==20&&lane.page==1,"Retry with a fresh cursor and refill duplicates");
                    check(requests.equals(Arrays.asList("app:0","web:0","web:1","web:2","app:0","app:1","web:0","web:0","web:1")),"Unexpected fallback or duplicate fetch");
                    for(HomePanel.Lane section:panel.pages)section.clear();
                    a.stack.removeView(panel);
                    storage.p.edit().putString(FeedSource.PREFERENCE,previous).apply();
                    done.run();
                });
            });
        });
    }
    private void parse(){
        try{
            JSONObject card=new JSONObject().put("card_type","small_cover_v2").put("card_goto","av").put("can_play",1)
                .put("idx",3200000000L).put("title","移动端视频").put("cover","//example.invalid/image").put("param","170001")
                .put("args",new JSONObject().put("up_name","演示").put("up_id",26).put("tname","动画"))
                .put("player_args",new JSONObject().put("cid",863).put("duration",85))
                .put("cover_left_text_1","15.1万").put("cover_left_text_2","7,449")
                .put("rcmd_reason","63万点赞 | 竖屏");
            JSONArray apps=new JSONArray().put(card).put(card).put(JSONObject.NULL)
                .put(new JSONObject(card.toString()).put("param","170002").put("can_play",0))
                .put(new JSONObject(card.toString()).put("param","170003").put("ad_info",new JSONObject()))
                .put(new JSONObject(card.toString()).put("param","170004").put("card_goto","ad_web_s"));
            List<Clip> data=FeedCards.parse(APP,new JSONObject().put("items",apps));
            check(data.size()==1,"Reject duplicates, promotions and unplayable entries");
            Clip clip=data.get(0);
            check(clip.feedIndex==3200000000L&&clip.bv.equals("BV17x411w7KC")&&clip.cid==863&&clip.duration==85,"Mobile playback identifiers");
            check(clip.mid==26&&"演示".equals(clip.author)&&"动画".equals(clip.zone),"Mobile owner and zone");
            check(clip.views==151000&&clip.dm==7449&&clip.likes==630000&&clip.orientation==2,"Mobile tags and counters");
            check(clip.cover.equals("https://example.invalid/image")&&clip.url().contains(clip.bv),"HTTPS cover and canonical share");
            JSONObject portrait=new JSONObject(card.toString()).put("rcmd_reason","63万点赞")
                .put("uri","bilibili://video/170001?cid=863&player_height=1920&player_rotate=0&player_width=1080");
            Clip ready=FeedCards.parse(APP,new JSONObject().put("items",new JSONArray().put(portrait))).get(0);
            check(ready.orientation==2&&"63万点赞 | 竖屏".equals(BadgePolicy.line(ready.orientation,ready.likes,ready.badge))
                &&ready.uri.isEmpty(),"Display both labels on first bind without retaining a player link");
            JSONObject web=new JSONObject().put("goto","av").put("bvid",clip.bv).put("title","网页端视频").put("id",170001);
            check(FeedCards.parse(WEB,new JSONObject().put("item",new JSONArray().put(web))).get(0).key().equals(clip.key()),"Common key across feeds");
            try{FeedCards.parse(WEB,new JSONObject().put("items",apps));check(false,"Wrong response shape accepted");}
            catch(Bili.Problem expected){check(true,"Wrong shape rejected");}
        }catch(Exception e){throw new AssertionError("Feed fixture failure",e);}
    }
}
