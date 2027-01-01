package dev.qingying.viewer;

import android.app.*;
import android.os.*;
import android.util.Log;
import java.util.*;
import org.json.JSONObject;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** The lab variant is a separately installed app without INTERNET. This source is excluded from release. */
public final class Lab extends Application implements Application.ActivityLifecycleCallbacks {
    final Handler main=new Handler(Looper.getMainLooper());
    boolean started;
    int assertions;
    long elapsedOffset;
    MainActivity a;
    HistorySync sync;
    Library lib;
    Session user;
    final Fake remote=new Fake();
    static final class Fake implements HistorySync.Backend{
        volatile Boolean paused=false;
        volatile boolean down;
        volatile Clip stored;
        final List<Clip> pages=new ArrayList<>();
        volatile CountDownLatch delay;
        final AtomicInteger sent=new AtomicInteger();
        volatile int attempts;
        final AtomicInteger visits=new AtomicInteger();
        public Boolean paused()throws Exception{
            if(down)throw new java.io.IOException("Synthetic outage");
            return paused;
        }
        public void enter(long room,Session owner){visits.incrementAndGet();}
        final List<String> deleted=new ArrayList<>();
        int clears;
        public void clear(Session owner)throws Exception{
            if(down)throw new java.io.IOException("Synthetic outage");
            clears++;stored=null;
        }
        public void delete(HistoryDeletion.Batch batch,Session owner)throws Exception{
            if(down)throw new java.io.IOException("Synthetic outage");
            deleted.addAll(batch.ids);
            if(stored!=null&&batch.ids.contains(WatchRecords.deletionId(stored)))stored=null;
        }
        String last="";
        public HistorySync.Remote read(String cursor,boolean privacy){
            HistorySync.Remote data=new HistorySync.Remote();data.paused=paused;
            if(!pages.isEmpty()){
                int offset=cursor.isEmpty()?0:Integer.parseInt(cursor);
                int next=Math.min(offset+30,pages.size());
                data.clips.addAll(pages.subList(offset,next));
                data.more=next<pages.size();data.cursor=""+next;
                return data;
            }
            if(stored!=null)data.clips.add(Clip.decode(stored.encode()));
            return data;
        }
        public void send(Clip record,Session owner)throws Exception{
            attempts++;CountDownLatch block=delay;if(block!=null)block.await(4,java.util.concurrent.TimeUnit.SECONDS);
            if(down)throw new java.io.IOException("Synthetic outage");
            last=HistorySync.form(record);stored=Clip.decode(record.encode());sent.incrementAndGet();
        }
    }
    static Clip item(int n){
        Clip c=new Clip();c.bv="BV"+String.format(Locale.ROOT,"%010d",n);c.aid=100+n;c.cid=200+n;
        c.mid=300+n;c.title="第 "+n+" 课  ·  移动端界面布局与交互";
        c.author="示例创作者";c.views=85000L*n;c.duration=660;c.position=18;c.dm=127;c.orientation=n%2==0?2:1;
        c.likes=n%3==0?631234:863;c.recorded=System.currentTimeMillis()/1000-80;return c;
    }
    @Override public void onCreate(){super.onCreate();registerActivityLifecycleCallbacks(this);}
    @Override public void onActivityResumed(Activity activity){
        if(started||!(activity instanceof MainActivity))return;
        started=true;a=(MainActivity)activity;
        // Do not race a saved fixture left by an interrupted run with the injected backend.
        a.account.close();
        if(UpgradeCheck.ID.equals(getPackageName())){a.root.postOnAnimation(()->UpgradeCheck.run(a));return;}
        if(a.getIntent().getBooleanExtra("testStall",false)){a.root.post(()->new PlaybackStallLab(this).run());return;}
        if(a.getIntent().getBooleanExtra("testLiveStall",false)){a.root.post(()->new LiveStallLab(this).run());return;}
        // A cold emulator can briefly put a system dialog in front of this activity.
        await(()->a.hasWindowFocus()&&a.root.isLaidOut(),this::begin);
    }
    void check(boolean flag,String msg){assertions++;if(!flag)throw new AssertionError(msg);}
    void await(BooleanSupplier condition,Runnable action){
        long start=SystemClock.elapsedRealtime();
        main.post(new Runnable(){public void run(){
            if(condition.getAsBoolean())action.run();
            else if(SystemClock.elapsedRealtime()-start>12000)throw new AssertionError("wait after check "+assertions+", attempts="+remote.attempts+", sent="+remote.sent.get());
            else main.postDelayed(this,40);
        }});
    }
    void begin(){
        check(getPackageName().equals("dev.qingying.viewer.lab"),"Wrong package");
        check(checkSelfPermission(android.Manifest.permission.INTERNET)==android.content.pm.PackageManager.PERMISSION_DENIED,"Unexpected network permission");
        SettingsLab.verify(a);
        lib=a.lib;lib.p.edit().clear().apply();Session.forget(this);lib.user="";a.restoring=false;
        a.history.close();sync=new HistorySync(a,remote,()->SystemClock.elapsedRealtime()+elapsedOffset);a.history=sync;
        HomePanel.Lane feed=a.main.home.pages[1];feed.cancel();feed.info="";feed.records.clear();
        for(int i=1;i<=14;i++)feed.records.add(item(i));feed.draw();
        Clip guest=item(25);sync.checkpoint(guest,false,null);
        check(!lib.has(Library.HISTORY,guest),"Guest playback was persisted");
        new AppGrantLab(this).verify();
        try{
            user=new Session();user.acceptApp(AppGrantLab.reply("101",7200L),AppPassport.installed,AppGrant.now());
            String packed=user.seal();user.remember(this,packed);
            check(Session.stored(this),"Session marker missing");
            Session copy=Session.restore(this);
            check("101".equals(copy.uid())&&"offline-verify".equals(copy.csrf())&&copy.appActive(AppPassport.installed,AppGrant.now()),"Could not restore synthetic session");
            user=copy;
        }catch(Exception failure){throw new AssertionError("Failed to persist lab identity",failure);}
        lib.user=user.uid();Session.active=user;
        check(!lib.has(Library.HISTORY,guest),"Guest history crossed identity");
        remote.stored=item(7);sync.signedIn(user);
        boolean[] ready={false};
        sync.afterRecent(()->{check(lib.has(Library.HISTORY,item(7)),"Route ran before recent history");ready[0]=true;});
        check(!ready[0],"History gate did not wait");
        await(()->!sync.working()&&ready[0],()->new HistoryLab(this).deletionFlow(this::coalesce));
    }
    void coalesce(){
        check(lib.has(Library.HISTORY,item(7)),"Automatic initial pull");
        check(remote.sent.get()==0,"Uploaded guest history");
        remote.delay=new CountDownLatch(1);
        Clip c=item(1);sync.checkpoint(c,false,user);
        await(()->remote.attempts>=1,()->{
            c.position=42;sync.checkpoint(c,false,user);
            c.position=65;sync.checkpoint(c,false,user);
            check(lib.list(Library.QUEUE).size()==1,"Duplicate offline rows");
            check(lib.get(Library.QUEUE,c).position==65,"Newest progress lost");
            remote.delay.countDown();
            await(()->!sync.working()&&remote.sent.get()==2,this::outage);
        });
    }
    void outage(){
        check(remote.stored.position==65&&remote.last.contains("played_time=65"),"In-flight response clobbered a newer write");
        check(lib.list(Library.QUEUE).isEmpty(),"Queue did not drain");
        remote.down=true;Clip c=item(2);c.position=45;sync.checkpoint(c,false,user);
        await(()->!sync.working()&&remote.attempts==3,()->{
            check(lib.has(Library.QUEUE,c),"Failed progress was discarded");
            sync.close();remote.down=false;sync=new HistorySync(a,remote,()->SystemClock.elapsedRealtime()+elapsedOffset);a.history=sync;sync.signedIn(user);
            await(()->remote.sent.get()==3&&!sync.working(),()->{
                check(remote.stored.position==45,"Retry after restart failed");
                sync.checkpoint(c,true,user);
                await(()->remote.sent.get()==4&&!sync.working(),this::privacy);
            });
        });
    }
    void privacy(){
        check(remote.last.contains("played_time=-1"),"Missing completion marker");
        remote.paused=true;sync.read(true);
        await(()->!sync.working(),()->{
            Clip c=item(8);sync.checkpoint(c,false,user);
            check(!sync.working()&&lib.list(Library.QUEUE).isEmpty(),"Server pause not respected");
            remote.paused=false;elapsedOffset+=61000;
            sync.checkpoint(c,false,user);
            await(()->!sync.working(),()->{
                check("已同步".equals(sync.status())&&remote.sent.get()==4&&lib.list(Library.QUEUE).isEmpty(),"Missed remote resume or uploaded paused time");
                c.position=47;sync.checkpoint(c,false,user);
                await(()->!sync.working(),()->{
                    check(remote.sent.get()==5&&remote.stored.position==47,"New progress after resume was not sent");
                    optOut();
                });
            });
        });
    }
    void optOut(){
            sync.setEnabled(false);sync.checkpoint(item(9),false,user);
            check(!sync.working()&&remote.sent.get()==5,"Opt-out not respected");
            remote.paused=null;sync.setEnabled(true);
            await(()->!sync.working(),()->{
                int before=remote.attempts;
                sync.checkpoint(item(12),false,user);
                check(remote.attempts==before&&!sync.working(),"Unknown privacy allowed upload");
                check(lib.has(Library.QUEUE,item(12)),"Unknown privacy lost checkpoint");
                sync.setEnabled(false);
                check(lib.list(Library.QUEUE).isEmpty(),"Pending writes survived opt-out");
                remote.paused=false;sync.setEnabled(true);await(()->!sync.working(),this::identity);
            });
    }
    void identity(){
        int before=remote.attempts,confirmed=remote.sent.get();Clip c=item(10);remote.down=true;sync.checkpoint(c,false,user);
        await(()->!sync.working()&&remote.attempts==before+1,()->{
            check(lib.has(Library.QUEUE,c),"No pending checkpoint");
            remote.stored=item(10);remote.stored.position=140;remote.stored.recorded=System.currentTimeMillis()/1000+20;
            remote.down=false;sync.read(true);
            await(()->!sync.working(),()->{
                check(lib.get(Library.HISTORY,c).position==140&&lib.list(Library.QUEUE).isEmpty(),"Stale local checkpoint won");
                sync.signedOut();lib.forgetAccount();Session.forget(this);
                check(!Session.stored(this)&&Session.active==null,"Local sign-out failed");
                sync.checkpoint(item(4),false,user);
                check(!lib.has(Library.HISTORY,item(4)),"Playback crossed the logout boundary");
                check(!lib.has(Library.HISTORY,item(25)),"Guest history should remain hidden after logout");
                check(remote.sent.get()==confirmed,"Unexpected network side effect");
                verifyWindow();
            });
        });
    }
    void verifyWindow(){
        HomePanel.Lane feed=a.main.home.pages[1];
        feed.finished=true;feed.info="";feed.loading=false;
        ArrayList<Clip> all=new ArrayList<>();for(int i=1;i<=160;i++)all.add(item(i));
        feed.records.clear();feed.records.addAll(all);feed.draw();
        FeedRows rows=feed.rows;
        await(()->rows.getHeight()>feed.scroll.getHeight()*5&&liveRows(rows)>0,()->{
            check(liveRows(rows)<rows.getChildCount()/2,"Mounted every grid row");
            int generation=feed.generation;
            lib.option("refreshAuto",true); // A previous version explicitly enabled automatic refresh.
            a.main.onForeground();a.main.home.refreshIfEmpty();
            check(feed.generation==generation&&!feed.loading&&feed.records.size()==160,"Restoring the main page refreshed recommendations");
            lib.p.edit().remove("refreshAuto").apply();
            android.view.View first=((android.view.ViewGroup)rows.getChildAt(0)).getChildAt(0);
            check(first!=null,"Top of grid not populated");
            feed.records.add(item(161));feed.draw();
            check(((android.view.ViewGroup)rows.getChildAt(0)).getChildAt(0)==first,"Append rebuilt the first row");
            feed.scroll.postDelayed(()->{
                feed.scroll.scrollTo(0,feed.content.getHeight());
                await(()->mounted(rows,rows.getChildCount()-1)&&!mounted(rows,0),()->{
                    check(liveRows(rows)<rows.getChildCount()/2,"Retained distant rows after scrolling");
                    int previousY=feed.scroll.getScrollY();a.main.onForeground();
                    check(feed.generation==generation&&previousY>0&&previousY==feed.scroll.getScrollY(),"Returning to recommendations lost scroll position");
                    feed.scroll.scrollTo(0,0);
                    await(()->mounted(rows,0)&&!mounted(rows,rows.getChildCount()-1),()->{
                        check(liveRows(rows)>0,"Did not recover upper grid");
                        a.main.home.single=true;feed.draw();
                        await(()->rows.getChildCount()==161&&liveRows(rows)>4,()->{
                            check(liveRows(rows)<40,"Single-column rows not bounded");
                            a.main.home.single=false;feed.draw();
                            rows.postDelayed(this::testGallery,300);
                        });
                    });
                });
            },180);
        });
    }
    private static boolean mounted(FeedRows rows,int index){
        return ((android.view.ViewGroup)rows.getChildAt(index)).getChildCount()>0;
    }
    private static int liveRows(FeedRows rows){
        int count=0;for(int i=0;i<rows.getChildCount();i++)if(mounted(rows,i))count++;return count;
    }
    PicturesPage gallery;
    private void testGallery(){
        gallery=new PicturesPage(a,Arrays.asList("1","2","3"),0,s->{
            int i=Integer.parseInt(s);
            android.graphics.Bitmap bm=android.graphics.Bitmap.createBitmap(i==2?140:280,i==2?360:190,android.graphics.Bitmap.Config.ARGB_8888);
            bm.eraseColor(0xff007600+i);return new android.graphics.drawable.BitmapDrawable(getResources(),bm);
        });
        a.push(gallery);
        await(()->visiblePic()!=null&&gallery.getWidth()>0,()->main.postDelayed(()->{
            check(color()==1,"Initial image not rendered");
            gesture(.82f,.6f,.16f,.6f);
            await(()->color()==2&&!gallery.transitioning(),()->{
                check(visiblePic().getImageAlpha()==255&&visiblePic().getAlpha()==1f,"Swiped image must be fully opaque");
                main.postDelayed(this::zoom,340);
            });
        },350));
    }
    private android.widget.ImageView visiblePic(){
        for(int i=0;i<2;i++){
            android.widget.ImageView v=(android.widget.ImageView)gallery.getChildAt(i);
            if(v.getVisibility()==android.view.View.VISIBLE&&(Math.abs(v.getTranslationX())<1||v.getScaleX()>1.01f)&&v.getDrawable()!=null)return v;
        }
        return null;
    }
    private int color(){
        android.widget.ImageView v=visiblePic();
        if(v==null)return -1;
        return ((android.graphics.drawable.BitmapDrawable)v.getDrawable()).getBitmap().getPixel(0,0)&255;
    }
    private void point(long t,int delta,int action,float x,float y){
        android.view.MotionEvent m=android.view.MotionEvent.obtain(t,t+delta,action,x*gallery.getWidth(),y*gallery.getHeight(),0);
        m.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);gallery.dispatchTouchEvent(m);m.recycle();
    }
    private void gesture(float x,float y,float endX,float endY){
        long t=SystemClock.uptimeMillis()-200;point(t,0,0,x,y);
        for(int i=1;i<=5;i++)point(t,i*35,2,x+(endX-x)*i/5,y+(endY-y)*i/5);
        point(t,193,1,endX,endY);
    }
    private void pair(long t,int time,int action,float spread){
        android.view.MotionEvent.PointerProperties[] fingers=new android.view.MotionEvent.PointerProperties[2];
        android.view.MotionEvent.PointerCoords[] coords=new android.view.MotionEvent.PointerCoords[2];
        for(int i=0;i<2;i++){
            fingers[i]=new android.view.MotionEvent.PointerProperties();fingers[i].id=i;fingers[i].toolType=android.view.MotionEvent.TOOL_TYPE_FINGER;
            coords[i]=new android.view.MotionEvent.PointerCoords();coords[i].x=(.5f+spread*(i==0?-1:1))*gallery.getWidth();
            coords[i].y=gallery.getHeight()*.55f;coords[i].pressure=1;coords[i].size=.2f;
        }
        android.view.MotionEvent m=android.view.MotionEvent.obtain(t,t+time,action,2,fingers,coords,0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        gallery.dispatchTouchEvent(m);m.recycle();
    }
    private void zoom(){
        check(color()==2,"Horizontal swipe did not show second image");
        long t=SystemClock.uptimeMillis()-162;
        point(t,0,0,.48f,.6f);point(t,24,1,.48f,.6f);point(t+133,0,0,.48f,.6f);point(t+133,23,1,.48f,.6f);
        await(()->!gallery.transitioning()&&visiblePic()!=null&&visiblePic().getScaleX()>2,()->{
            check(a.current()==gallery&&visiblePic().getScaleX()>2,"Double tap failed "+scales());
            a.goBack();
            await(()->!gallery.transitioning()&&visiblePic()!=null&&visiblePic().getScaleX()==1f,()->main.postDelayed(this::pinch,330));
        });
    }
    private String scales(){
        return "current="+(a.current()==gallery)+" scale="+gallery.getChildAt(0).getScaleX()+","+gallery.getChildAt(1).getScaleX()+" tx="+gallery.getChildAt(0).getTranslationX()+","+gallery.getChildAt(1).getTranslationX();
    }
    private void pinch(){
        check(a.current()==gallery&&visiblePic()!=null&&visiblePic().getScaleX()==1,"Back did not first reset zoom");
        long t=SystemClock.uptimeMillis()-290;
        point(t,0,0,.40f,.55f);
        pair(t,42,android.view.MotionEvent.ACTION_POINTER_DOWN|(1<<8),.1f);
        for(int i=0;i<6;i++)pair(t,60+30*i,2,.1f+.05f*i);
        String atEnd=scales();
        pair(t,240,android.view.MotionEvent.ACTION_POINTER_UP|(1<<8),.35f);point(t,277,1,.15f,.55f);
        main.postDelayed(()->{
            check(a.current()==gallery&&visiblePic()!=null&&visiblePic().getScaleX()>1.1f,"Pinch did not enlarge photo "+atEnd+" -> "+scales());
            a.goBack();
            await(()->!gallery.transitioning()&&visiblePic()!=null&&visiblePic().getScaleX()==1f,()->{
                gesture(.5f,.38f,.5f,.85f);
                check(a.current()==a.main&&gallery.ended,"Drag-down to close "+scales());
                check(a.main.home.pages[1].records.size()==161,"Gallery lost feed state");
                main.postDelayed(this::verifyPreview,300);
            });
        },320);
    }
    private void verifyPreview(){
        try{
            org.json.JSONObject d=new org.json.JSONObject()
              .put("img_x_len",2).put("img_y_len",2)
              .put("image",new org.json.JSONArray().put("https://example.invalid/a").put("https://example.invalid/b"))
              .put("index",new org.json.JSONArray("[0,0,6,12,18,24,30,36,42]"));
            SeekPreview.Story grid=SeekPreview.Story.parse(d);
            check(grid!=null&&grid.count==4&&grid.at(42)==7&&grid.at(23)==3&&grid.at(24)==4,"Storyboard page boundary");
            d.put("index",new org.json.JSONArray("[0,7,4]"));
            check(SeekPreview.Story.parse(d)==null,"Backwards preview index accepted");
            d.put("img_y_len",0);
            check(SeekPreview.Story.parse(d)==null,"Zero-size storyboard accepted");
            android.graphics.Bitmap source=android.graphics.Bitmap.createBitmap(2560,1440,android.graphics.Bitmap.Config.RGB_565);
            source.eraseColor(android.graphics.Color.GREEN);
            java.io.File sprite=java.io.File.createTempFile("test-",".tmp",getCacheDir());
            try{
                check(SeekPreview.Story.decode(sprite)==null,"Bad sprite should leave only the time visible");
                try(java.io.FileOutputStream out=new java.io.FileOutputStream(sprite)){
                    source.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                }
                android.graphics.Bitmap load=SeekPreview.Story.decode(sprite);
                check(load!=null&&load.getWidth()==1280&&load.getHeight()==720,"Storyboard sample ratio");
                load.recycle();
            }finally{sprite.delete();source.recycle();}
            android.widget.LinearLayout pictures=Ui.col(a);
            org.json.JSONArray array=new org.json.JSONArray();
            for(int i=1;i<=10;i++)array.put(new org.json.JSONObject().put("img_src","https://example.invalid/image"+i));
            PhotoGrid.attach(a.main,pictures,array,null,true);
            check(pictures.getChildCount()==3,"Comments photo grouping");
            android.widget.LinearLayout last=(android.widget.LinearLayout)pictures.getChildAt(2);
            check("查看图片 9 / 10".contentEquals(last.getChildAt(4).getContentDescription()),"Gallery truncated hidden pictures");
        }catch(Exception problem){throw new AssertionError("Invalid synthetic fixture",problem);}
        android.widget.TextView sample=Ui.text(a,"阶段 00:07  01:08  无效 35:20",15,Ui.ink);
        int[] last={-1};TimeLinks.bind(sample,90,v->last[0]=v);
        a.root.addView(sample,Ui.box(Ui.M,Ui.dp(70)));
        sample.post(()->{
            android.text.Spanned text=(android.text.Spanned)sample.getText();
            android.text.style.ClickableSpan[] spans=text.getSpans(0,text.length(),android.text.style.ClickableSpan.class);
            check(spans.length==2,"An invalid timestamp was clickable");
            android.text.Layout layout=sample.getLayout();
            int at=text.toString().indexOf("01:08")+1;
            float x=layout.getPrimaryHorizontal(at)+sample.getTotalPaddingLeft();
            float y=(layout.getLineBottom(0)+layout.getLineTop(0))/2f+sample.getTotalPaddingTop();
            long now=SystemClock.uptimeMillis();
            for(int step=0;step<2;step++){
                android.view.MotionEvent event=android.view.MotionEvent.obtain(now,now+step*60,step,x,y,0);
                sample.dispatchTouchEvent(event);event.recycle();
            }
            main.postDelayed(()->{
                check(last[0]==68,"Tapping the second timecode missed its target");
                a.root.removeView(sample);verifyPaging();
            },150);
        });
    }
    private void verifyPaging(){
        android.widget.ScrollView sc=Ui.scroll(a);
        android.widget.LinearLayout list=Ui.col(a);sc.addView(list);
        a.root.addView(sc,Ui.box(Ui.M,Ui.dp(260)));
        int[] calls={0};
        for(int i=0;i<38;i++)list.addView(Photos.make(a,""),Ui.lin(Ui.M,Ui.dp(100)));
        PagingFooter.add(list,"加载更多",14,Ui.sub,48,()->calls[0]++);
        main.postDelayed(()->{
            check(calls[0]==0&&list.getChildCount()==39,"Paging fired without scroll");
            for(int i=0;i<38;i++){
                android.widget.ImageView iv=(android.widget.ImageView)list.getChildAt(i);
                Photos.bind(iv,"");iv.setImageDrawable(new android.graphics.drawable.ColorDrawable(0xff55dec7));
            }
            int remaining=0;
            for(int i=0;i<38;i++)if(((android.widget.ImageView)list.getChildAt(i)).getDrawable()!=null)remaining++;
            check(remaining<24&&remaining>=3,"Image views retained an entire offscreen list");
            check(((android.widget.ImageView)list.getChildAt(0)).getDrawable()!=null,"Visible picture was released");
            sc.scrollTo(0,Ui.dp(320));
            main.postDelayed(()->{
                check(calls[0]==0,"A short drag requested a distant page");
                sc.scrollTo(0,list.getHeight());
                await(()->calls[0]>0,()->{
                    check(calls[0]==1&&list.getChildCount()==38,"Automatic paging failed or duplicated");
                    PagingFooter.add(list,"加载更多",14,Ui.sub,48,()->calls[0]++);
                    android.view.View next=list.getChildAt(38);
                    next.performClick();next.performClick();
                    check(calls[0]==2&&list.getChildCount()==38,"Tap and second tap loaded more than one page");
                    a.root.removeView(sc);followingFixtures();
                });
            },180);
        },260);
    }
    private void followingFixtures(){
        try{
            org.json.JSONObject record=new org.json.JSONObject().put("season_id",911).put("title","合成追剧")
                .put("cover","//example.invalid/poster").put("new_ep",new org.json.JSONObject()
                    .put("cover","//example.invalid/episode").put("pub_time",991).put("index_show","更新至第 5 集"))
                .put("progress",new org.json.JSONObject().put("index_show","看到第 3 集"));
            org.json.JSONArray list=new org.json.JSONArray().put(record).put(new org.json.JSONObject());
            MySeriesPage.Results result=MySeriesPage.parse(new org.json.JSONObject().put("list",list).put("total",30));
            check(result.total==30&&result.shows.size()==1,"Invalid series entries not skipped");
            Clip show=result.shows.get(0);
            check(show.aid==911&&show.kind.equals("season")&&show.published==991,"Season identity lost");
            check(show.author.equals("更新至第 5 集")&&show.intro.equals("看到第 3 集")&&show.cover.endsWith("/episode"),"Series progress/cover lost");
            String text="本机测试\n“引号”和 😀 表情，不联网。";
            org.json.JSONObject payload=new org.json.JSONObject(PostPage.payload(text,"offline")).getJSONObject("dyn_req");
            org.json.JSONObject piece=payload.getJSONObject("content").getJSONArray("contents").getJSONObject(0);
            check(payload.getInt("scene")==1&&piece.getInt("type")==1&&piece.getString("raw_text").equals(text),"Plain text draft serialization");
            boolean empty=false,longText=false;
            try{PostPage.payload("   ","offline");}catch(org.json.JSONException expected){empty=true;}
            StringBuilder tooLong=new StringBuilder();for(int i=0;i<1001;i++)tooLong.append('文');
            try{PostPage.payload(tooLong.toString(),"offline");}catch(org.json.JSONException expected){longText=true;}
            check(empty&&longText,"Empty or too-long draft accepted");
            lib.user="222";lib.p.edit().putString("dynamicDraft.222","x").putString("dynamicDraft.333","y").apply();
            lib.forgetAccount();check(!lib.p.contains("dynamicDraft.222")&&lib.p.contains("dynamicDraft.333"),"Draft leaked between profiles");
            lib.p.edit().remove("dynamicDraft.333").apply();
            SearchLab.verify();
        }catch(Exception problem){throw new AssertionError("Synthetic follow and search fixtures",problem);}
        discussionFixtures();testDeck();verifyQueue();
    }
    private void discussionFixtures(){
        try{
            String dy="1234567890123456789",rid="987654321012345679",root="987654321012345677";
            JSONObject stat=new JSONObject().put("like",new JSONObject().put("status",true).put("count",7))
                    .put("comment",new JSONObject().put("count",3));
            JSONObject from=new JSONObject().put("mid","7654321").put("name","原作者");
            JSONObject author=new JSONObject().put("mid","1234567").put("name","转发人");
            JSONObject opus=new JSONObject().put("summary",new JSONObject().put("text","原文摘要")).put("title","原文标题");
            JSONObject raw=new JSONObject().put("id_str","1234567890123456711").put("modules",new JSONObject()
                .put("module_author",from).put("module_dynamic",new JSONObject().put("major",new JSONObject().put("opus",opus))));
            JSONObject post=new JSONObject().put("id_str",dy).put("orig",raw)
                .put("modules",new JSONObject().put("module_author",author).put("module_stat",stat)
                  .put("module_dynamic",new JSONObject().put("desc",new JSONObject().put("text","转发文字"))))
                .put("basic",new JSONObject().put("comment_type",17).put("comment_id_str",dy));
            ReplyTarget target=ReplyTarget.post(post);
            check(target.oid.equals(dy)&&target.author==1234567&&!target.disabled,"Dynamic decimal identifier changed");
            check(target.query().equals("type=17&oid="+dy),"Wrong dynamic comment target");
            check(target.query().equals("type=17&oid="+dy),"Dynamic comment target");
            Log.i("QYLab","Synthetic 19 digit optLong lost precision = "+(post.optLong("id_str")!=Long.parseLong(dy)));
            JSONObject parent=new JSONObject().put("rpid_str",rid).put("root_str",root);
            check(ReplyTarget.reply(parent).equals(rid),"Thread ID precision");
            check(target.message("a&b",new ReplyTarget.Recipient(parent,null)).equals(target.query()+"&message=a%26b&root="+root+"&parent="+rid),"Nested reply root/parent mixed");
            parent.remove("root_str");
            check(target.message("a",new ReplyTarget.Recipient(parent,null)).endsWith("&root="+rid+"&parent="+rid),"Top level reply route");
            JSONObject thread=new JSONObject().put("rpid_str",root);
            parent.put("member",new JSONObject().put("uname","示例作者"));
            ReplyTarget.Recipient preview=new ReplyTarget.Recipient(parent,thread);
            check("示例作者".equals(preview.name)&&target.message("a",preview).endsWith("&root="+root+"&parent="+rid),"Preview without root");
            parent.put("root",123);
            check(target.message("b",new ReplyTarget.Recipient(parent,thread)).endsWith("&root="+root+"&parent="+rid),"Prefer actual thread ID");
            check(target.message("a",null).equals(target.query()+"&message=a"),"Standalone reply unexpectedly nested");
            check(ReplyTarget.video(item(14)).query().equals("type=1&oid=114"),"Video comment target changed");
            check(PostCard.textContent(post).equals("转发文字")&&PostCard.textContent(raw).equals("原文标题\n原文摘要"),"Original text joined to repost");
            PostCard card=new PostCard(a.main,post,false);
            ArrayList<android.view.View> hits=new ArrayList<>();
            card.findViewsWithText(hits,"动态点赞",android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            check(hits.size()==1&&hits.get(0).isSelected(),"Feed dropped existing like state");
            check(card.getChildCount()>=4,"Quoted post layout incomplete");
            JSONObject video=new JSONObject().put("bvid","BV0000000001").put("aid",98).put("title","示例视频").put("duration_text","3:21");
            raw.getJSONObject("modules").getJSONObject("module_dynamic").getJSONObject("major").put("archive",video);
            Clip shared=PostCard.video(raw);
            check(shared!=null&&shared.mid==7654321&&shared.duration==201&&PostCard.video(post)==null,"Reposted video attributed to the wrong author");
            JSONObject basic=post.getJSONObject("basic");
            basic.put("comment_id_str","123&oid=43");check(ReplyTarget.post(post).disabled,"Malformed comment identifier accepted");
            basic.put("comment_id_str",dy);stat.getJSONObject("comment").put("forbidden",true);
            check(ReplyTarget.post(post).disabled,"Disabled discussion enabled");
            DiscussionPage closed=new DiscussionPage(a,post,false);
            check(closed.comments.body.getChildCount()==1&&closed.comments.compose.getParent()!=null,"Disabled reply placeholder missing");
            check(((android.view.View)closed.comments.compose.getParent()).getVisibility()==android.view.View.GONE,"Disabled composer visible");
            closed.close();
        }catch(Exception failure){throw new AssertionError("Offline post and reply fixtures",failure);}
    }
    private void testDeck(){
        SwipeDeck deck=new SwipeDeck(a,0);
        android.widget.FrameLayout page=new android.widget.FrameLayout(a);
        android.widget.HorizontalScrollView rail=Ui.rail(a);
        android.view.View longStrip=Ui.space(a);
        longStrip.setMinimumWidth(1860);longStrip.setMinimumHeight(160);
        rail.addView(longStrip,Ui.box(Ui.W,160));page.addView(rail,Ui.box(620,160));
        deck.addView(page,Ui.box(Ui.M,Ui.M));deck.addView(Ui.space(a),Ui.box(Ui.M,Ui.M));
        android.widget.FrameLayout host=new android.widget.FrameLayout(a);host.addView(deck,Ui.box(Ui.M,Ui.M));
        int mode=android.view.View.MeasureSpec.EXACTLY;
        host.measure(android.view.View.MeasureSpec.makeMeasureSpec(620,mode),android.view.View.MeasureSpec.makeMeasureSpec(880,mode));
        host.layout(0,0,620,880);
        int forward=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        int back=android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        check(deck.canScrollHorizontally(1)&&!deck.canScrollHorizontally(-1),"Wrong first page actions");
        check(rail.canScrollHorizontally(1),"Horizontal strip did not measure "+rail.getWidth()+" / "+longStrip.getWidth());
        check(!attemptDrag(deck,90),"Nested rail gesture switched tabs");
        rail.scrollTo(1600,0);
        check(!rail.canScrollHorizontally(1)&&attemptDrag(deck,90),"At the end of the rail the page should take over");
        deck.release();
        check(attemptDrag(deck,515),"Swipe in content did not change the page");deck.release();
        check(deck.performAccessibilityAction(forward,null)&&deck.active==1,"Accessibility forward unavailable");
        check(deck.performAccessibilityAction(back,null)&&deck.active==0,"Accessibility back unavailable");
        deck.release();
    }
    private boolean attemptDrag(SwipeDeck d,int y){
        long t=SystemClock.uptimeMillis();
        android.view.MotionEvent down=android.view.MotionEvent.obtain(t,t,android.view.MotionEvent.ACTION_DOWN,540,y,0);
        android.view.MotionEvent move=android.view.MotionEvent.obtain(t,t+130,android.view.MotionEvent.ACTION_MOVE,290,y+3,0);
        try{
            d.onInterceptTouchEvent(down);return d.onInterceptTouchEvent(move);
        }finally{down.recycle();move.recycle();}
    }
    private void testTallControls(VideoPage tall,NativePlayer p,Runnable done){
        PlayerChrome c=p.chrome;
        CaptionLayer captions=p.captions;
        android.widget.TextView text=(android.widget.TextView)captions.getChildAt(0);
        float normal=text.getTextSize();
        try{
            org.json.JSONArray data=new org.json.JSONArray();
            data.put(new org.json.JSONObject().put("from",1.0).put("to",3.5).put("content","第二句"));
            data.put(new org.json.JSONObject().put("from",0).put("to",1).put("content","第一句"));
            data.put(new org.json.JSONObject().put("from",-1).put("to",10).put("content","无效"));
            data.put(new org.json.JSONObject().put("to",10).put("content","无效"));
            data.put(new org.json.JSONObject().put("from",0).put("to",10).put("content","  "));
            java.util.List<CaptionLayer.Cue> decoded=CaptionLayer.decode(data);
            check(decoded.size()==2&&decoded.get(0).from==0,"Malformed captions or incorrect time order");
            captions.display(decoded);captions.time(1000);
            check(text.getText().toString().equals("第二句"),"Caption boundary should select the next cue");
            captions.time(3500);check(text.getVisibility()==android.view.View.GONE,"Caption did not disappear at its end");
            captions.time(124);check(text.getText().toString().equals("第一句"),"Backward seek left stale text");
        }catch(Exception problem){throw new AssertionError("Local caption fixtures",problem);}
        lib.p.edit().putInt("captionSize",3).putInt("captionPos",0).apply();captions.resume();
        check(text.getTextSize()>normal,"Subtitle style did not take effect");
        await(()->c.speed.isShown()&&c.episodes.isShown()&&c.slider.getWidth()>0&&text.getHeight()>0&&
            c.getHeight()>Ui.dp(300)&&!c.isLayoutRequested()&&!captions.isLayoutRequested(),()->{
            check(c.speed.getWidth()>Ui.dp(28)&&c.episodes.getWidth()>Ui.dp(28),"Missing speed or list shortcut");
            check(c.slider.getWidth()>Ui.dp(70),"Progress bar collapsed in vertical full screen");
            check(!c.quality.isShown()&&!c.dm.isShown(),"Local playback exposed unsupported online actions");
            if(c.getWidth()<Ui.dp(600))check(c.shortcuts.getParent()==c.lower&&c.shortcuts.getTop()>=c.buttons.getBottom(),"Compact player options should not cover the progress bar");
            check(captions.textTop()==text.getTop()&&text.getBottom()<=c.lower.getTop()+c.buttons.getTop(),"Captions covered transport controls");
            int visibleLine=text.getBottom();
            check(c.lock.performClick()&&p.locked&&c.top.getVisibility()==android.view.View.GONE,"Lock failed to hide controls");
            await(()->text.getBottom()>visibleLine,()->{
                check(captions.textTop()>0&&text.getBottom()<p.getHeight(),"Subtitle outside safe area");
                a.goBack();check(!p.locked&&p.full,"Back should unlock first");
                a.goBack();check(!p.full&&a.current()==tall,"Back should then leave fullscreen");
                check(!c.shortcuts.isShown(),"Fullscreen-only controls left in detail");
                lib.p.edit().remove("captionSize").remove("captionPos").apply();
                captions.clear();done.run();
            });
        });
    }
    private void verifyQueue(){
        try{
            org.json.JSONObject row=new org.json.JSONObject().put("title","合成视频").put("view_at",200).put("duration",60)
                .put("progress",-1).put("history",new org.json.JSONObject().put("oid",81).put("cid",303)
                    .put("bvid","BV0000000031").put("business","archive"));
            Clip video=WatchRecords.read(row);
            check(video!=null&&video.cid==303&&video.position==60&&WatchRecords.watched(video),"Completion display");
            row.getJSONObject("history").put("business","live").put("bvid","");
            Clip live=WatchRecords.read(row);check(live!=null&&live.kind.equals("live")&&live.duration==0&&!WatchRecords.watched(live),"Room misclassified as video");
            row.getJSONObject("history").put("business","article");
            Clip article=WatchRecords.read(row);check(article!=null&&article.kind.equals("article")&&article.aid==81,"Article record lost");
            row.getJSONObject("history").put("business","article-list").put("cid",82);
            Clip articleList=WatchRecords.read(row);check(articleList!=null&&articleList.kind.equals("article")&&articleList.aid==82
                &&articleList.uri.endsWith("cv82"),"Article-list record lost");
            row.getJSONObject("history").put("business","pgc").put("epid",557);
            Clip series=WatchRecords.read(row);check(series!=null&&series.episodeId==557&&series.uri.endsWith("ep557"),"Native episode link");
            check(WatchRecords.matches(live,0)&&WatchRecords.matches(article,3)&&WatchRecords.matches(series,1)
                &&WatchRecords.matches(live,2)&&!WatchRecords.matches(article,1)&&!WatchRecords.matches(video,2),"History category filter");
            row.getJSONObject("history").put("business","unsupported");
            check(WatchRecords.read(row)==null,"Unknown history row accepted");
            VideoQueue q=new VideoQueue("",Arrays.asList(live,item(1),item(2),article,item(1),item(3)),0,1,false);
            check(q.count()==3&&q.index()==0&&q.hasNext()&&!q.hasPrevious(),"Duplicate or non-video included");
            check(q.select(1)&&q.current().cid==202&&q.hasPrevious()&&q.hasNext(),"Queue did not advance");
            check(q.select(2)&&q.current().cid==203&&!q.hasNext()&&!q.select(3)&&q.index()==2,"Advanced past last video");
            check(!q.select(-1)&&q.select(0)&&q.current().cid==201,"Invalid/previous queue index");
            VideoQueue partial=new VideoQueue("672",Arrays.asList(item(2)),123L,1,true);
            check(partial.hasNext()&&!partial.hasPrevious()&&partial.count()==1,"Next favorites page not recognized");
            Clip c=item(13);WatchRecords.progress(c,-1,null);check(WatchRecords.watched(c),"Later list missing completion");
            Clip progress=item(13);progress.position=11;WatchRecords.progress(c,120,progress);
            check(!WatchRecords.watched(c)&&c.position==11,"Resume list not updated");
            Clip other=item(14);other.position=80;WatchRecords.progress(c,12,other);
            check(c.position==12,"Unrelated episode overwrote position");
            ArrayList<Clip> entries=new ArrayList<>(Arrays.asList(item(1),item(2),item(3)));
            entries.get(0).duration=100;entries.get(1).duration=30;entries.get(2).duration=60;
            WatchRecords.sort(entries,1);check(entries.get(0).duration==60,"Reverse added order");
            WatchRecords.sort(entries,2);check(entries.get(0).duration==100,"Longest first");
            WatchRecords.sort(entries,3);check(entries.get(0).duration==30,"Shortest first");
            org.json.JSONObject data=new org.json.JSONObject().put("has_more",true);
            org.json.JSONObject r=new org.json.JSONObject().put("id",312).put("type",2).put("bvid","BV0000000012").put("title","示例").put("duration",20)
                .put("upper",new org.json.JSONObject().put("name","合成名称")).put("cnt_info",new org.json.JSONObject().put("play",20));
            data.put("medias",new org.json.JSONArray().put(r));
            VideoQueue.Batch batch=VideoQueue.favorites(data);
            check(batch.next&&batch.items.size()==1&&batch.items.get(0).views==20&&batch.items.get(0).author.equals("合成名称"),"Favorites row metadata");
            check(batch.items.get(0).favoriteId==312&&batch.items.get(0).favoriteType==2,"Missing favorite resource identity");
            check(Interactions.removeFavoriteForm(batch.items.get(0),901).equals("resources=312%3A2&add_media_ids=&del_media_ids=901"),"Remove from current folder only");
            check(Interactions.removeFavoriteForm(batch.items.get(0),0).isEmpty()&&Interactions.removeFavoriteForm(new Clip(),901).isEmpty(),"No removal without resource and folder");
            org.json.JSONObject info=new org.json.JSONObject().put("id",86).put("type",21).put("media_count",21)
                .put("upper",new org.json.JSONObject().put("mid",99).put("name","合集作者"));
            FavoriteSubscriptions.Item collection=new FavoriteSubscriptions.Item(info);
            CreatorFeed feed=collection.collection();
            check(feed.mid==99&&feed.name.equals("合集作者")&&feed.section.id==86&&feed.section.season,"Subscribed season and owner");
            VideoQueue.Batch first=CreatorFeed.collectionPage(entries,1);
            check(!first.next&&first.items.size()==3,"Short subscription");
            check(collection.label().equals("合集")&&new FavoriteSubscriptions.Item(info.put("type",11)).label().equals("收藏夹"),"Mixed subscription types");
            JSONObject faces=new JSONObject().put("[星星眼]",new JSONObject().put("url","//i0.hdslb.com/bfs/emote/fixture.png"));
            check(Emotes.read(faces).get("[星星眼]").still().startsWith("https://"),"Normalize emote URL");
            check(Emotes.read(new JSONObject().put("[测试]",new JSONObject().put("url","file:///tmp/bad"))).isEmpty(),"Skip non-web emotes");
            org.json.JSONArray style=new org.json.JSONArray().put(15,new JSONObject().put("extra",new JSONObject().put("emots",faces).toString()));
            check(Emotes.live("好[星星眼]",style).containsKey("[星星眼]"),"Inline live emote");
            style.put(13,new JSONObject().put("url","https://i0.hdslb.com/bfs/emote/one.png"));
            check(Emotes.live("[干杯]",style).containsKey("[干杯]"),"Full live emote");
            check(Emotes.live("123",style).isEmpty(),"Plain live message");
            org.json.JSONArray nodes=new org.json.JSONArray().put(new JSONObject().put("text","[星星眼]").put("emoji",faces.getJSONObject("[星星眼]")));
            check(Emotes.nodes(nodes).equals(Emotes.read(faces)),"Dynamic rich-text emote");
            check(ChatPage.textOf(new JSONObject().put("msg_type",1).put("content",new JSONObject().put("content","你好[星星眼]").toString())).equals("你好[星星眼]"),"Message text");
            Proto envelope=new Proto(MobileChat.message(12,34,"fixture",123,"a&b + 你"));
            check(envelope.next()&&envelope.field==1,"One message envelope");
            Proto msg=envelope.child();long from=0,to=0;String body="";
            while(msg.next()){
                if(msg.field==1)from=msg.number;
                if(msg.field==3)to=msg.number;
                if(msg.field==6)body=msg.text();
            }
            check(from==12&&to==34,"Private message recipient and sender");
            check("a&b + 你".equals(new JSONObject(body).getString("content")),"Escaped private message body");
            check(!ChatApi.allowed("https://untrusted.invalid/web_im/v1/web_im/send_msg")&&!ChatApi.allowed("https://api.vc.bilibili.com/other"),"Only configured chat writes");
            check(new CreatorFeed.Section(new JSONObject().put("series_id",123).put("name","系列"),false).id==123,"Series route");
            check(new CreatorFeed.Section(new JSONObject().put("season_id",456).put("title","视频合集"),true).id==456,"Season route");
            JSONObject owned=new JSONObject().put("id",112L).put("title","默认收藏夹").put("attr",1)
                .put("upper",new JSONObject().put("mid",31)).put("intro","原简介").put("cover","https://i0.hdslb.com/a.jpg");
            FavoriteFolder systemFolder=FavoriteFolder.read(owned,112,"31");
            check(systemFolder.fixed&&!systemFolder.isPublic,"Default private folder");
            android.net.Uri changed=android.net.Uri.parse("https://fixture.invalid/?"+systemFolder.form("不可改","忽略",true));
            check("默认收藏夹".equals(changed.getQueryParameter("title"))&&"原简介".equals(changed.getQueryParameter("intro"))
                &&"0".equals(changed.getQueryParameter("privacy")),"Default folder only changes visibility");
            try{systemFolder.deleteForm();throw new AssertionError("Deleted default folder");}catch(Bili.Problem expected){check(true,"Protected default");}
            try{FavoriteFolder.read(owned,112,"32");throw new AssertionError("Wrong owner");}catch(Bili.Problem expected){check(true,"Wrong owner rejected");}
            try{FavoriteFolder.read(owned,113,"31");throw new AssertionError("Wrong id");}catch(Bili.Problem expected){check(true,"Wrong id rejected");}
            FavoriteFolder custom=FavoriteFolder.read(owned.put("attr",2).put("title","原名"),112,"31");
            check(!custom.fixed&&custom.isPublic&&custom.deleteForm().equals("media_ids=112&platform=web"),"Delete only the selected custom folder");
            android.net.Uri edited=android.net.Uri.parse("https://fixture.invalid/?"+custom.form("新名 & 1","说明+?",false));
            check("新名 & 1".equals(edited.getQueryParameter("title"))&&"说明+?".equals(edited.getQueryParameter("intro"))
                &&"112".equals(edited.getQueryParameter("media_id"))&&"1".equals(edited.getQueryParameter("privacy"))
                &&custom.cover.equals(edited.getQueryParameter("cover")),"Folder edit preserves cover and escapes fields");
            FavoriteFolder blank=FavoriteFolder.create();
            check(!blank.fixed&&blank.isPublic&&!blank.form("测试","",true).contains("media_id="),"New folder uses add");
            try{blank.form("  ","",true);throw new AssertionError("Missing title");}catch(Bili.Problem expected){check(true,"Reject blank");}
            try{blank.deleteForm();throw new AssertionError("Deleted blank folder");}catch(Bili.Problem expected){check(true,"New folder has no ID");}
        }catch(Exception problem){throw new AssertionError("Synthetic watch history and queues",problem);}
        verifyPlayback();
    }
    private Clip file(String name){
        Clip c=new Clip();c.kind="local";c.uri=LabVideos.BASE+name;c.title="测试视频 "+name;return c;
    }
    private boolean playing(VideoQueue q,int index,int width){
        if(!(a.current() instanceof VideoPage))return false;
        VideoPage v=(VideoPage)a.current();NativePlayer p=v.player;
        if(p.alert.getVisibility()==android.view.View.VISIBLE)throw new AssertionError("Lab media source error: "+p.alert.getText());
        return v.queue==q&&q.index()==index&&p.engine.isPlaying()&&p.engine.getVideoSize().width==width
                &&p.engine.getCurrentPosition()>90;
    }
    private void verifyPlayback(){
        lib.option("autoplay",false);lib.option("autoNext",true);
        lib.option("history",true);lib.option("resume",true);lib.option("verticalFull",true);
        int sent=remote.sent.get();int initial=lib.list(Library.HISTORY).size();
        Clip first=file("wide"),last=file("tall");
        VideoQueue q=new VideoQueue(lib.user,Arrays.asList(first,last,first),0,1,false);
        check(q.count()==2,"Local content URIs should have separate identities");
        a.openQueue(q,false);
        await(()->playing(q,0,320),()->{
            VideoPage wide=(VideoPage)a.current();NativePlayer p=wide.player;
            check(p.local&&p.preparedForTouch()&&p.duration()>=7&&p.engine.getVideoSize().height==180,"Landscape test video did not play");
            check(p.engine.getVolume()==1f,"New video should follow system media volume");
            p.play(false);p.seek(2600);
            await(()->p.engine.getPlaybackState()==androidx.media3.common.Player.STATE_READY&&!p.engine.isPlaying(),()->{
                check(p.position()==2,"Paused seek was not retained");
                check(lib.user.isEmpty()&&lib.localProgress(first.uri)==0&&!lib.p.contains("local.progress."+first.uri),"Signed-out playback stored a file position");
                wide.step(-1);check(a.current()==wide,"Went before the first item");
                p.seek(7540);p.play(true);
                await(()->playing(q,1,180),()->{
                    VideoPage tall=(VideoPage)a.current();NativePlayer next=tall.player;
                    next.play(false);
                    check(wide.ended&&q.index()==1&&next.engine.getVideoSize().height==320,"No automatic next item");
                    check(lib.localProgress(first.uri)==0&&!lib.p.contains("local.progress."+first.uri),"Completed item should restart");
                    check(tall.hasPrevious()&&!tall.hasNext(),"Second item navigation state");
                    next.fullscreen(true);
                    check(next.full&&a.getRequestedOrientation()==android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,"Vertical media forced sideways");
                    testTallControls(tall,next,()->{
                        tall.step(1);check(a.current()==tall,"Went beyond queue end");
                        tall.step(-1);
                        await(()->playing(q,0,320),()->{
                            VideoPage returned=(VideoPage)a.current();returned.player.play(false);
                            check(tall.ended&&q.index()==0,"Previous video not restored");
                            verifyWidePlayer(returned,sent,initial);
                        });
                    });
                });
            });
        });
    }
    private void verifyWidePlayer(VideoPage page,int sent,int initial){
        NativePlayer player=page.player;
        PlayerChrome chrome=player.chrome;
        player.seek(2250);player.fullscreen(true);
        boolean tablet=a.getResources().getConfiguration().smallestScreenWidthDp>=600;
        await(()->player.full&&chrome.speed.isShown()&&chrome.episodes.isShown()&&
            chrome.slider.getWidth()>0&&!chrome.isLayoutRequested()&&(tablet||player.getWidth()>player.getHeight())&&
            player.engine.getPlaybackState()==androidx.media3.common.Player.STATE_READY,()->{
            check(!player.engine.isPlaying()&&player.position()==2,"Landscape entry lost paused position");
            check(chrome.next.isShown(),"No queue shortcut");
            check(chrome.slider.getWidth()>=Ui.dp(74),"Wide timeline collapsed");
            check(chrome.speed.getWidth()>=Ui.dp(33)&&chrome.episodes.getWidth()>=Ui.dp(33),"Wide controls clipped");
            if(chrome.getWidth()>=Ui.dp(820)&&getResources().getConfiguration().fontScale<=1.1f)
                check(chrome.shortcuts.getParent()==chrome.buttons,"Landscape player should use a single transport row");
            check(chrome.episodes.getRight()<=chrome.speed.getLeft(),"Queue selector overlaps speed");
            if(chrome.shortcuts.getParent()==chrome.buttons){
                check(!chrome.expand.isShown(),"Wide player should use the top back button");
                check(chrome.clock.getParent()==chrome.progressRow&&chrome.progressRow.getBottom()<=chrome.buttons.getTop(),
                    "Timeline overlaps the wide control bar");
            }
            check(chrome.performClick()&&!chrome.showing,"Single tap should hide controls");
            check(chrome.performClick()&&chrome.showing,"Second single tap should restore controls");
            new PlayerMenuLab(this).verify(page);
            if(chrome.expand.isShown())chrome.expand.performClick();else a.goBack();
            check(!player.full,"Landscape exit did not leave fullscreen");
            await(()->!chrome.isLayoutRequested()&&!chrome.shortcuts.isShown()&&(tablet||a.root.getHeight()>a.root.getWidth()),()->{
                check(page.current()&&!player.engine.isPlaying()&&player.position()==2,"Portrait return lost paused position");
                check(remote.sent.get()==sent&&initial==lib.list(Library.HISTORY).size(),"Local media affected network history");
                a.goBack();check(a.current()==a.main&&page.ended,"Player did not release");
                new LoginLab(this).run(()->new PassportProtocolLab(this).run(
                    ()->new FeedLab(this).run(()->new CatalogLab(this).run(this::finish))));
            });
        });
    }
    private void finish(){
        new PlaybackLab(this).verify();
        new HistoryLab(this).verify();
        new FeedbackLab(this).verify();
        new AppearanceLab(this).verify();
        new CastLab(this).verify();
        new CastControlLab(this).verify();
        new LiveRoomLab(this).run(this::complete);
    }
    private void complete(){
        Log.i("QYLab","PASS "+assertions+" native checks (SMS and password sign-in, history, account, App/Web feed, channel tabs, indexes, timetable, gallery, preview, timestamps, paging, recycling, shows, drafts, list sorting, posts, reply identifiers, nested scrolling, captions, history isolation, native menus, theme changes, DLNA, queue and Media3 rotation), no network access.");
    }
    @Override public void onActivityCreated(Activity a,Bundle state){}
    @Override public void onActivityStarted(Activity a){}
    @Override public void onActivityPaused(Activity a){}
    @Override public void onActivityStopped(Activity a){}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle state){}
    @Override public void onActivityDestroyed(Activity a){}
}
