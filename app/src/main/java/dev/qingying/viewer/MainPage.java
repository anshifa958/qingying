package dev.qingying.viewer;

import android.content.*;
import android.os.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class MainPage extends Page {
    final FrameLayout area;
    final LinearLayout bottom;
    final Glyph[] icons=new Glyph[3];final TextView[] labels=new TextView[3];
    final HomePanel home;
    int index;FollowingTabs following;String followUid="";
    private final TextView[] mineCounts=new TextView[3];
    private final String[] names={"首页","关注","我的"}, symbols={"home","follow","mine"};
    MainPage(MainActivity a,int initial){this(a,initial,null);}
    MainPage(MainActivity a,int initial,HomePanel previous){
        super(a);
        LinearLayout body=col(a);addView(body,box(M,M));
        area=new FrameLayout(a);body.addView(area,weight(M,0));
        home=new HomePanel(this);area.addView(home,box(M,M));
        FrameLayout bar=new FrameLayout(a);bar.setBackgroundColor(paper);body.addView(bar,lin(M,Math.max(dp(48),ux(57)+textRoom(a,10))));
        bottom=row(a);bar.addView(bottom,box(M,M));View hair=space(a);hair.setBackgroundColor(edge);bar.addView(hair,box(M,1));
        for(int i=0;i<3;i++){
            int tab=i;LinearLayout bt=col(a);bt.setGravity(CENTER_HORIZONTAL);bt.setContentDescription(names[i]);
            icons[i]=icon(a,symbols[i],sub,20.5f);
            bt.addView(icons[i],marg(ux(39),ux(39),0,ux(8),0,ux(5)));
            labels[i]=label(a,names[i],10,sub);bt.addView(labels[i],lin(M,Math.max(ux(29),textRoom(a,10))));
            click(bt,()->choose(tab,true));bottom.addView(bt,weight(0,M));
        }
        index=-1;choose(initial,false);
        if(previous!=null)home.copyFrom(previous);
        if(!a.restoring)home.refreshIfEmpty();else home.pages[1].skeleton();
    }
    void choose(int target,boolean tap){
        if(target==index&&target==0){
            if(tap)home.reload();
            return;
        }
        if(target<0||target>2)return;
        if(target==1&&index==1&&following!=null&&a.account.logged&&followUid.equals(a.account.mid)&&area.getChildCount()>1&&area.getChildAt(1)==following){
            if(tap)following.reload();return;
        }
        int old=index;index=target;
        while(area.getChildCount()>1)area.removeViewAt(1);
        home.setVisibility(target==0?VISIBLE:GONE);
        if(target==0)home.showSearch();
        else{
            View content;
            if(target==1&&a.account.logged){
                if(following==null||!followUid.equals(a.account.mid)){following=new FollowingTabs(this);followUid=a.account.mid;}
                content=following;
            }else content=target==1?Personal.guestFollow(a):Personal.mine(a,mineCounts);
            area.addView(content,box(M,M));
            if(target==2)a.account.loadStats();
        }
        for(int i=0;i<3;i++){
            boolean selected=i==target;
            icons[i].style(symbols[i]+(selected&&i!=1?"On":""),selected?PINK:sub);
            labels[i].setTextColor(selected?PINK:sub);bottom.getChildAt(i).setSelected(selected);
        }
        if(tap&&old!=target){
            View page=area.getChildAt(area.getChildCount()-1);
            page.animate().cancel();page.setAlpha(.65f);
            page.animate().alpha(1).setDuration(140).setInterpolator(new DecelerateInterpolator()).start();
            Glyph icon=icons[target];icon.setTranslationY(ux(5));icon.setAlpha(.68f);
            icon.animate().translationY(0).alpha(1).setDuration(220).setInterpolator(new AccelerateDecelerateInterpolator()).start();
        }
    }
    @Override void countsChanged(){if(index==2)Personal.counts(a.account,mineCounts);}
    @Override void relationChanged(long mid,int action){
        if(action==7)return;
        if(following!=null)following.relationsChanged();
        HomePanel.Lane live=home.pages[HomePanel.LIVE];
        if(live.started)live.liveHeader.reloadFollowing();
    }
    @Override void close(){
        if(following!=null)following.close();
        home.deck.cb=null;
        super.close();
    }
    @Override void onForeground(){
        if(index==2&&area.getChildCount()>1){
            int y=area.getChildAt(1).getScrollY();
            choose(index,false);
            View mine=area.getChildAt(1);
            if(y>0)mine.addOnLayoutChangeListener(new OnLayoutChangeListener(){
                public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                    v.removeOnLayoutChangeListener(this);v.scrollTo(0,y);
                }
            });
        }else if(index!=0)choose(index,false);
        home.applyPreferences();home.updateUser();
    }
    @Override void onBackground(){
        // A pending refresh of cached recommendations must not replace the grid under the opened card.
        HomePanel.Lane lane=home.pages[HomePanel.RECOMMEND];
        if(index==0&&home.deck.active==HomePanel.RECOMMEND&&lane.loading&&lane.spinner!=null&&!lane.records.isEmpty()){
            lane.cancel();lane.draw();
        }
    }
    @Override void accountChanged(){home.updateUser();home.changeSession();if(!followUid.equals(a.account.mid)){if(following!=null)following.close();following=null;followUid="";}if(index>0)choose(index,false);}
    @Override boolean back(){
        if(index!=0){choose(0,false);return true;}
        if(home.deck.active!=1){home.deck.go(1);return true;}
        if(home.pages[1].scroll.getScrollY()>0){home.pages[1].scroll.smoothScrollTo(0,0);home.showSearch();return true;}
        return false;
    }
}

final class HomePanel extends FrameLayout{
    final MainPage owner;final MainActivity a;
    final FrameLayout bar,user;
    final LinearLayout top;
    private final int headerHeight,tabHeight;
    final TabStrip tabs;final SwipeDeck deck;
    static final int LIVE=0,RECOMMEND=1,ANIMATION=2,CINEMA=3,HOT=4;
    static final String[] NAMES={"直播","推荐","动画","影视","热门"};
    final Lane[] pages=new Lane[NAMES.length];
    interface Recommendations {List<Clip> load(FeedSource source,FeedSource.Request request)throws Exception;}
    private final Recommendations fetchFeed;
    private final HomeShows.Source fetchChannel;
    FeedSource source;
    int offset;
    boolean single;
    String ownerId="";
    private final Set<String> temporaryHides=new HashSet<>();
    int columns;
    // Recreate only the views for theme changes. Keep the selected tab, current feed and page cursor.
    void copyFrom(HomePanel previous){
        if(!ownerId.equals(previous.ownerId))return;
        if(ownerId.isEmpty())temporaryHides.addAll(previous.temporaryHides);
        int index=previous.deck.active;
        deck.restorePosition(index);tabs.select(index,false);offset(previous.offset);
        for(Lane lane:pages){
            Lane old=previous.pages[lane.index];
            if(!old.started||lane.index==RECOMMEND&&source!=previous.source)continue;
            if(old.records.isEmpty()&&(old.shows==null||old.shows.first==null))continue;
            lane.records.addAll(old.records);lane.info=old.info;
            lane.previousStart=old.previousStart;lane.previousEnd=old.previousEnd;
            if(lane.liveHeader!=null)lane.liveHeader.copyFrom(old.liveHeader);
            lane.feedSession=old.feedSession;
            lane.started=true;lane.page=old.page;lane.finished=old.finished;lane.failedRefresh=old.failedRefresh;
            if(lane.shows!=null)lane.shows.copyFrom(old.shows);else lane.draw();
            lane.restoreScroll(Math.max(old.scroll.getScrollY(),old.pendingY));
        }
    }
    void changeSession(){
        String now=a.account.mid;if(ownerId.equals(now))return;ownerId=now;
        temporaryHides.clear();
        for(Lane lane:pages)lane.clear();
        showSearch();refreshIfEmpty();
    }
    boolean disliked(Clip c){
        return ownerId.isEmpty()?temporaryHides.contains(c.key()):a.lib.has(Library.SKIP,c);
    }
    private void dislike(Clip c,boolean on){
        if(!ownerId.isEmpty())a.lib.put(Library.SKIP,c,on);
        else if(on)temporaryHides.add(c.key());
        else temporaryHides.remove(c.key());
    }
    boolean toggleDislike(Clip c){
        boolean on=!disliked(c);
        dislike(c,on);
        Lane lane=pages[RECOMMEND];
        if(!lane.records.isEmpty())lane.draw();
        return on;
    }
    void hideRecommendation(Clip c,int reason){
        String kind,value;
        if(reason==0&&c.mid>0){kind="mid";value=Long.toString(c.mid);}
        else if(reason==1&&!c.zone.isEmpty()){kind="zone";value=c.zone;}
        else{dislike(c,true);return;}
        if(ownerId.isEmpty())temporaryHides.add(kind+":"+value);
        else a.lib.hide(kind,value);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        int n=Cards.columnsForWidth(w);
        int oldColumns=columns;columns=n;
        if(oldColumns!=n)for(Lane p:pages)if(p!=null&&!p.records.isEmpty())p.draw();
        if(w!=oldW)for(Lane p:pages)if(p!=null&&p.shows!=null)p.shows.resized(w);
    }
    HomePanel(MainPage parent){this(parent,Bili::feed);}
    HomePanel(MainPage parent,Recommendations fetchFeed){this(parent,fetchFeed,Catalog::home);}
    HomePanel(MainPage parent,Recommendations fetchFeed,HomeShows.Source channel){
        super(parent.a);owner=parent;a=parent.a;single=a.lib.yes("single");
        this.fetchFeed=fetchFeed;this.fetchChannel=channel;source=a.lib.feedSource();ownerId=a.lib.user;
        setBackgroundColor(back);
        int searchHeight=Math.max(ux(63),textRoom(a,14)+dp(6));
        headerHeight=Math.max(ux(105),searchHeight+ux(42));
        tabHeight=Math.max(ux(67),textRoom(a,16)+dp(5));
        deck=new SwipeDeck(a,1);
        for(int i=0;i<pages.length;i++){pages[i]=new Lane(i);deck.addView(pages[i].scroll,box(M,M));}
        addView(deck,xy(M,M,0,tabHeight));
        top=row(a);top.setBackground(headerWash());
        user=new FrameLayout(a);top.addView(user,marg(ux(88),ux(75),ux(19),0,ux(26),0));updateUser();
        LinearLayout box=row(a);box.setBackground(outline(palette==0?pale:paper,20,edge,.7f));pad(box,9,0,8,0);
        box.addView(icon(a,"search",sub,16),lin(ux(34),M));
        TextView hint=text(a,"搜索视频、番剧或 UP 主",14,sub);pad(hint,5,0,0,0);
        box.addView(hint,weight(0,M));click(box,()->a.search(""));box.setContentDescription("搜索栏");
        LinearLayout.LayoutParams search=weight(0,searchHeight);search.rightMargin=ux(23);
        top.addView(box,search);
        top.addView(button(a,"mail",headerText,21,"消息",()->MessagePage.open(a)),lin(ux(87),M));
        addView(top,box(M,headerHeight));
        bar=new FrameLayout(a);bar.setBackgroundColor(paper);
        tabs=new TabStrip(a,NAMES,RECOMMEND,true,0,i->{
            if(i==deck.active){reload();return;}deck.go(i);
        });
        for(TextView t:tabs.tabs){
            t.setPadding(dp(1),0,dp(1),ux(3));
            t.setAutoSizeTextTypeUniformWithConfiguration(10,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        tabs.tabs[RECOMMEND].setOnLongClickListener(v->{chooseSource(true,null);return true;});
        describeSource();
        FrameLayout.LayoutParams tp=box(M,M);tp.rightMargin=ux(78);bar.addView(tabs,tp);
        bar.addView(button(a,"menu",sub,19,"分区",()->a.push(new RankPage(a,true))),pos(ux(78),M,TOP|RIGHT,0,0));
        View hair=space(a);hair.setBackgroundColor(edge);bar.addView(hair,pos(M,1,BOTTOM,0,0));
        addView(bar,xy(M,tabHeight,0,headerHeight));
        deck.cb=new SwipeDeck.Listener(){
            public void moving(float pos){tabs.moving(pos);}
            public void settled(int i){
                for(Lane p:pages)if(p.index!=i)p.hideSpinner();
                tabs.select(i,false);showSearch();pages[i].start();
            }
        };
    }
    void updateUser(){
        user.removeAllViews();
        if(a.account.logged){
            ImageView img=Photos.make(a,a.account.avatar);cut(img,30);user.addView(img,pos(ux(71),ux(71),CENTER,0,0));click(user,()->owner.choose(2,true));
        }else{
            TextView login=strong(label(a,a.account.paused()?"待恢复":a.account.reconnecting?"重试":a.restoring?"···":"登录",12,accentText));login.setBackground(round(pinkTint,24));
            user.addView(login,pos(ux(71),ux(71),CENTER,0,0));click(user,()->a.account.prompt(true));
        }
    }
    void refreshIfEmpty(){pages[deck.active].start();}
    private void describeSource(){
        TextView tab=tabs.tabs[RECOMMEND];
        if(Build.VERSION.SDK_INT>=30)tab.setStateDescription(source.label+"，长按切换来源");
        else tab.setContentDescription("推荐，"+source.label+"，长按切换来源");
    }
    void chooseSource(boolean goHome,Runnable after){
        FeedSource[] choices=FeedSource.values();
        String[] names=new String[choices.length];
        for(int i=0;i<choices.length;i++)names[i]=choices[i].label;
        Panels.options(a,"首页推荐来源",names,source.ordinal(),i->{
            if(owner.ended)return;
            FeedSource choice=choices[i];
            if(setSource(choice))toast(a,"已切换至"+choice.label);
            if(goHome&&deck.active!=RECOMMEND)deck.go(RECOMMEND);
            if(after!=null)after.run();
        });
    }
    boolean setSource(FeedSource choice){
        if(owner.ended||source==choice)return false;
        Lane lane=pages[RECOMMEND];lane.clear();
        source=choice;
        a.lib.p.edit().putString(FeedSource.PREFERENCE,choice.id).apply();
        describeSource();
        if(deck.active==RECOMMEND)showSearch();
        if(a.restoring)lane.skeleton();else lane.start();
        return true;
    }
    void applyPreferences(){
        if(source!=a.lib.feedSource())setSource(a.lib.feedSource());
        if(single!=a.lib.yes("single")){single=!single;pages[1].draw();}
        if(a.lib.yes("resetFeed",false)){a.lib.option("resetFeed",false);pages[1].draw();}
    }
    int columnCount(){return columns>0?columns:Cards.columns(a);}
    void offset(int value){
        offset=Math.max(0,Math.min(headerHeight,value));
        top.setTranslationY(-offset);bar.setTranslationY(-offset);
    }
    void showSearch(){offset(0);}
    void reload(){reload(false);}
    private void reload(boolean fromMarker){
        Lane p=pages[deck.active];
        int y=fromMarker?headerHeight:0;
        p.scroll.scrollTo(0,y);offset(y);
        if(!p.loading||p.spinner==null)p.load(true);
    }
    final class Lane{
        final int index;
        final PullScroll scroll;
        final LinearLayout content,items,tail;
        final FeedRows rows;
        final HomeShows shows;
        final LiveHeader liveHeader;
        final List<Clip> records=new ArrayList<>();
        int previousStart,previousEnd;
        boolean started,loading,finished;
        int page,pendingY;
        FeedSource.Sequence feedSession=new FeedSource.Sequence();
        void restoreScroll(int y){
            if(y<=0)return;
            pendingY=y;
            scroll.addOnLayoutChangeListener(new OnLayoutChangeListener(){
                @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                    if(b<=t)return;
                    scroll.removeOnLayoutChangeListener(this);
                    if(pendingY>0){scroll.scrollTo(0,pendingY);pendingY=0;}
                }
            });
        }
        String info="";
        java.util.concurrent.Future<?> task;
        int generation;
        boolean failedRefresh;
        void cancel(){
            generation++;if(task!=null)task.cancel(true);loading=false;hideSpinner();
        }
        void clear(){
            cancel();task=null;started=finished=failedRefresh=false;page=pendingY=0;info="";
            previousStart=previousEnd=0;feedSession=new FeedSource.Sequence();
            scroll.smoothScrollBy(0,0);scroll.scrollTo(0,0);
            if(shows!=null)shows.clear();
            if(liveHeader!=null)liveHeader.clear();
            records.clear();rows.removeAllViews();items.removeAllViews();tail.removeAllViews();
        }
        String cache(){
            if(index==RECOMMEND)return source.cache(ownerId);
            return ownerId.isEmpty()?key:key+"."+ownerId;
        }
        final String key;
        Lane(int i){
            index=i;key=i==RECOMMEND?"recommend":i==HOT?"popular":i==ANIMATION?"channel.animation":i==CINEMA?"channel.cinema":"live";
            shows=i==ANIMATION||i==CINEMA?new HomeShows(HomePanel.this,this,fetchChannel):null;
            scroll=new PullScroll(a);scroll.setFillViewport(false);
            scroll.setBackgroundColor(i==RECOMMEND||i==LIVE?back:paper);
            content=col(a);items=col(a);tail=col(a);rows=new FeedRows(a,scroll,this::draw,()->reload(true));
            if(index==RECOMMEND)rows.onVisible=aid->{
                if(source==FeedSource.WEB&&owner.current()&&deck.active==RECOMMEND)feedSession.visible(aid);
            };
            content.addView(space(a),lin(M,headerHeight));scroll.setup(content,1,()->{if(index==deck.active)reload();});
            scroll.indicator=this::pull;
            liveHeader=i==LIVE?new LiveHeader(owner):null;
            if(i==HOT){
                LinearLayout menu=row(a);pad(menu,12,0,12,0);
                menu.addView(text(a,"当前热门",12.25f,link),weight(0,M));
                TextView rank=label(a,"排行榜  ›",12.25f,PINK);rank.setBackground(round(pinkTint,14));
                click(rank,()->a.push(new RankPage(a,false)));menu.addView(rank,lin(dp(91),dp(26)));
                content.addView(menu,lin(M,ux(69)));
            }else if(liveHeader!=null)content.addView(liveHeader,lin(M,W));
            content.addView(items,lin(M,W));content.addView(tail,lin(M,W));scroll.addView(content);
            scroll.setOnScrollChangeListener((s,x,y,ox,oy)->{
                if(shows==null)rows.schedule();
                if(deck.active!=index||getVisibility()!=VISIBLE)return;
                if(y==0)offset(0);else if(y>oy)offset(offset+y-oy);else if(oy-y>2)offset(offset+y-oy);
                if(y>0&&y>oy&&y+scroll.getHeight()+dp(300)>content.getHeight()&&!loading&&!finished)load(false);
            });
        }
        void start(){
            if(started)return;started=true;
            if(shows!=null){shows.start();return;}
            records.addAll(a.lib.list(cache()));
            if(!records.isEmpty())draw();load(true);
        }
        void load(boolean refresh){
            if(shows!=null){shows.load(refresh);return;}
            if(owner.ended||(!refresh&&(loading||finished)))return;
            if(refresh){if(loading)cancel();finished=false;}
            int pg=refresh?1:page+1;
            if(index==RECOMMEND)pg=refresh?0:FeedSource.next(page);
            loading=true;info="";tail.removeAllViews();tail.addView(busy(a),lin(M,dp(70)));
            if(refresh&&records.isEmpty())skeleton();
            else if(refresh)showSpinner();
            Set<String> skip=new HashSet<>();
            if(index==RECOMMEND)for(Clip c:a.lib.list(Library.SKIP))skip.add(c.key());
            fetch(refresh,pg,new FeedBatch<>(index==RECOMMEND,refresh,records,Clip::key,c->hidden(c,skip)),++generation);
            if(refresh&&liveHeader!=null)liveHeader.load();
        }
        boolean hidden(Clip c,Set<String> skip){
            if(index!=RECOMMEND)return false;
            if(ownerId.isEmpty())return temporaryHides.contains(c.key())||temporaryHides.contains("mid:"+c.mid)
                ||!c.zone.isEmpty()&&temporaryHides.contains("zone:"+c.zone);
            return skip.contains(c.key())||a.lib.feedback("mid",Long.toString(c.mid))
                ||!c.zone.isEmpty()&&a.lib.feedback("zone",c.zone);
        }
        private String network(){
            android.net.ConnectivityManager manager=a.getSystemService(android.net.ConnectivityManager.class);
            if(manager==null)return "";
            try{
                android.net.NetworkCapabilities caps=manager.getNetworkCapabilities(manager.getActiveNetwork());
                if(caps!=null){
                    if(caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))return "wifi";
                    if(caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR))return "mobile";
                }
            }catch(SecurityException ignored){}
            return "";
        }
        void fetch(boolean refresh,int pg,FeedBatch<Clip> batch,int stamp){
            FeedSource requested=source;
            String account=ownerId;
            // The international feed uses the leading card's idx, independent of pull direction.
            Clip first=refresh?batch.firstNew():null;
            if(first==null&&!records.isEmpty())first=records.get(0);
            long anchor=requested==FeedSource.APP&&first!=null?first.feedIndex:0;
            // Web top-ups are swaps. The phone endpoint fills a short batch with a continuation.
            FeedSource.Request request=index==RECOMMEND?feedSession.prepare(
                refresh&&(requested==FeedSource.WEB||pg==0),anchor,requested==FeedSource.APP?network():"",
                single?1:columnCount(),SystemClock.elapsedRealtime()):null;
            task=owner.request(()->index==LIVE?Bili.live(pg):index==RECOMMEND?fetchFeed.load(requested,request):Bili.popular(pg),list->{
                if(stale(stamp,requested,account))return;
                if(request!=null)feedSession.accept(request);
                if(batch.collect(pg,list)){
                    fetch(refresh,FeedSource.next(pg),batch,stamp);return;
                }
                publish(refresh,batch);
            },message->{
                if(stale(stamp,requested,account))return;
                if(batch.hasContent()){publish(refresh,batch);return;}
                loading=false;hideSpinner();failedRefresh=refresh;
                info=index==RECOMMEND?requested.label+" · "+message:message;draw();
            });
        }
        private void publish(boolean refresh,FeedBatch<Clip> batch){
            loading=false;hideSpinner();
            page=batch.lastPage;
            failedRefresh=refresh&&!batch.hasContent();
            finished=index!=RECOMMEND&&!batch.hasContent();
            if(batch.hasContent()){
                batch.applyTo(records);
                if(index==RECOMMEND&&refresh){
                    previousStart=batch.addedCount();
                    previousEnd=records.size();
                }
                a.lib.saveFeed(cache(),records);
            }else{
                if(refresh||index==RECOMMEND)info=records.isEmpty()?"暂时没有内容":"暂时没有新内容";
            }
            draw();
        }
        private boolean stale(int stamp,FeedSource requested,String account){
            return stamp!=generation||!account.equals(ownerId)||(index==RECOMMEND&&requested!=source);
        }
        View spinner;
        private void attachSpinner(){
            if(spinner!=null)return;
            spinner=busy(a);spinner.setBackground(round(surface,22));spinner.setElevation(dp(3));
            spinner.setContentDescription("正在刷新");
            HomePanel.this.addView(spinner,pos(dp(40),dp(40),TOP|CENTER_HORIZONTAL,0,headerHeight+tabHeight-offset));
        }
        void pull(float fraction){
            if(index!=deck.active||loading)return;
            if(fraction<=0){hideSpinner();return;}
            attachSpinner();
            float progress=Math.min(1,fraction);
            spinner.setAlpha(progress);spinner.setScaleX(progress);spinner.setScaleY(progress);
            spinner.setTranslationY(dp(24)*Math.min(1.5f,fraction));
        }
        void showSpinner(){
            if(index!=deck.active)return;
            if(spinner==null){
                attachSpinner();spinner.setScaleX(.2f);spinner.setScaleY(.2f);spinner.setAlpha(0);
            }
            spinner.animate().scaleX(1).scaleY(1).alpha(1).translationY(dp(24))
                .setInterpolator(new DecelerateInterpolator()).setDuration(165).start();
        }
        void hideSpinner(){
            if(spinner==null)return;
            View old=spinner;spinner=null;
            old.animate().cancel();
            if(index!=deck.active||!isShown())HomePanel.this.removeView(old);
            else old.animate().scaleX(.1f).scaleY(.1f).alpha(0).setDuration(125)
                .withEndAction(()->HomePanel.this.removeView(old)).start();
        }
        void skeleton(){
            items.removeAllViews();for(int i=0;i<3;i++){
                LinearLayout line=row(a);
                for(int j=0;j<columnCount();j++){
                    View v=space(a);v.setBackground(round(faint,5));if(j>0)line.addView(space(a),lin(dp(5),1));line.addView(v,weight(0,Math.round(usableWidth(a)*.75f/columnCount())+Cards.foot(a,false)));
                }
                items.addView(line,marg(M,W,dp(5),dp(5),dp(5),0));
            }
        }
        void draw(){
            int lastScroll=scroll.getScrollY();
            if(rows.getParent()!=items)items.removeAllViews();
            else while(items.getChildCount()>1)items.removeViewAt(0);
            tail.removeAllViews();
            List<Clip> showing=new ArrayList<>();Set<String> skip=new HashSet<>();
            for(Clip c:a.lib.list(Library.SKIP))skip.add(c.key());
            int marker=-1;
            for(int i=0;i<records.size();i++){
                Clip c=records.get(i);
                if(hidden(c,skip))continue;
                if(marker<0&&i>=previousStart&&i<previousEnd)marker=showing.size();
                showing.add(c);
            }
            if(showing.isEmpty()){
                rows.removeAllViews();items.removeAllViews();
                items.addView(state(a,info.isEmpty()?"这里暂时没有内容":info,"再试一次",()->load(true)),lin(M,dp(278)));
                if(index==RECOMMEND){
                    TextView change=label(a,"切换推荐来源",14,PINK);click(change,()->chooseSource(true,null));
                    items.addView(change,lin(M,dp(48)));
                }
                return;
            }
            if(!info.isEmpty()&&failedRefresh){
                TextView msg=label(a,info+" · 点击重试",12.5f,sub);click(msg,()->load(true));items.addView(msg,0,lin(M,dp(44)));
            }
            if(rows.getParent()!=items)items.addView(rows,lin(M,W));
            rows.bind(showing,index,single,marker,columnCount(),headerHeight);
            TextView t=label(a,!info.isEmpty()&&!failedRefresh?info+" · 点按重试":finished?"没有更多了 · 点按刷新":"加载更多",13,muted);click(t,()->{if(finished)reload();else load(false);});tail.addView(t,lin(M,dp(53)));
            int stamp=generation;
            if(lastScroll>0)scroll.post(()->{if(stamp==generation&&scroll.getScrollY()==0)scroll.scrollTo(0,lastScroll);});
        }
    }
}
