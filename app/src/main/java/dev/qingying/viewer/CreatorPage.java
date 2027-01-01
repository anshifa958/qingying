package dev.qingying.viewer;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

final class CreatorPage extends Page {
    static final int HOME=0,DYNAMIC=1,UPLOADS=2;
    final long mid;
    private final Clip creator=new Clip();
    private final LinearLayout root,head,items,controls,wrapper,sticky;
    private final FrameLayout content;
    private final View loading;
    private final TextView title,followButton;
    private final TabStrip tabs;
    private final PullScroll scroll;
    private final List<CreatorFeed.Section> sections=new ArrayList<>();
    private final List<Clip> videos=new ArrayList<>();
    private final Interactions.FollowControl follow=new Interactions.FollowControl();
    private FollowingView updates;
    private JSONObject profile;
    private final TextView[] metrics=new TextView[3];
    private boolean expanded,alternate,hasMore,collapsed,loadingProfile=true,waitingAvatar;
    private final Runnable revealAfterWait=this::reveal;
    private int category,stamp,page;
    private CreatorFeed source;
    private Future<?> pending;
    private CreatorCategories chips;
    CreatorPage(MainActivity a,long mid,String name){this(a,mid,name,UPLOADS);}
    CreatorPage(MainActivity a,long uid,String name,int initial){
        super(a);mid=uid;creator.mid=uid;creator.author=name;creator.kind="creator";
        root=col(a);root.setVisibility(GONE);addView(root,box(M,M));
        loading=busy(a);loading.setBackgroundColor(Ui.back);addView(loading,box(M,M));
        followButton=label(a,"",13,sub);followButton.setVisibility(INVISIBLE);
        LinearLayout toolbar=row(a);toolbar.setBackgroundColor(paper);root.addView(toolbar,lin(M,dp(52)));
        toolbar.addView(button(a,"back",sub,23,"返回",a::pop),lin(dp(52),M));
        title=text(a,"",16,ink);toolbar.addView(title,weight(0,M));
        if(!own())toolbar.addView(button(a,"chat",sub,21,"私信",this::chat),lin(dp(46),M));
        toolbar.addView(button(a,"search",sub,21,"搜索空间",()->a.push(new CreatorSearch(a,mid,creator.author))),lin(dp(46),M));
        toolbar.addView(button(a,"more",sub,18,"更多",this::more),lin(dp(50),M));
        head=col(a);head.setBackgroundColor(paper);
        sticky=col(a);sticky.setBackgroundColor(paper);
        sticky.setTranslationZ(1);sticky.setOutlineProvider(null);sticky.setClickable(true);
        tabs=new TabStrip(a,new String[]{"主页","动态","投稿"},initial,false,0,this::show);
        sticky.addView(tabs,lin(M,dp(41)));divider(sticky,0);
        content=new FrameLayout(a);root.addView(content,weight(M,0));
        controls=col(a);sticky.addView(controls,lin(M,W));scroll=new PullScroll(a);
        wrapper=col(a);items=col(a);scroll.addView(wrapper);
        scroll.setup(wrapper,0,()->show(tabs.selected));wrapper.addView(items,lin(M,W));
        content.addView(scroll,box(M,M));
        sticky.addOnLayoutChangeListener((v,l,t,r,b,pl,pt,pr,pb)->syncHeader());
        scroll.setOnScrollChangeListener((v,x,y,px,py)->{
            if(tabs.selected!=DYNAMIC)syncHeader();
        });
        // Profile, relation (onForeground) and posts load concurrently, behind one loading view.
        profile();show(initial);
    }
    private void reveal(){
        if(ended||root.getVisibility()==VISIBLE)return;
        removeCallbacks(revealAfterWait);
        loading.setVisibility(GONE);root.setVisibility(VISIBLE);
    }
    private void revealWhenReady(){
        if(!loadingProfile&&!waitingAvatar&&followButton.getVisibility()!=INVISIBLE)reveal();
    }
    private void profileReady(){
        header();loadingProfile=false;
        // The hidden portrait cannot start its normal on-screen image request yet.
        // Warm the same cache before the first draw, without waiting on a slow CDN indefinitely.
        waitingAvatar=!creator.avatar.isEmpty()&&Photos.cached(creator.avatar)==null;
        postDelayed(revealAfterWait,220);
        if(waitingAvatar)Photos.fetch(a,creator.avatar,bitmap->{
            if(ended)return;
            waitingAvatar=false;revealWhenReady();
        });
        revealWhenReady();
    }
    @Override void close(){removeCallbacks(revealAfterWait);super.close();}
    private boolean own(){return a.account.mid.equals(Long.toString(mid));}
    // The header is part of the scroll range. Only translate the tabs past the pin point.
    static int pinnedTranslation(int y,int top){return Math.max(0,y-top);}
    private void syncHeader(){
        int y=(tabs.selected==DYNAMIC?updates.scroll:scroll).getScrollY();
        int top=sticky.getTop();
        sticky.setTranslationY(pinnedTranslation(y,top));
        boolean pinned=top>0&&y>=top;
        if(pinned!=collapsed){collapsed=pinned;title.setText(pinned?creator.author:"");}
    }
    private void attachHeader(LinearLayout body){
        if(sticky.getParent()==body)return;
        if(sticky.getParent() instanceof LinearLayout previous){
            previous.removeView(sticky);previous.removeView(head);
        }
        // Keep PullScroll's refresh hint as the first child on both feeds.
        body.addView(head,1,lin(M,W));body.addView(sticky,2,lin(M,W));
        syncHeader();
    }
    private void profile(){
        request(()->MobileData.profile(mid),d->{
            profile=d;JSONObject user=d.optJSONObject("card");
            creator.avatar=Clip.norm(Clip.field(user,"face"));
            creator.author=Clip.or(Clip.field(user,"name"),creator.author);creator.intro=Clip.field(user,"sign");
            if(collapsed)title.setText(creator.author);
            profileReady();
            List<CreatorFeed.Section> embedded=CreatorFeed.Section.embedded(d);
            if(embedded!=null){sections.addAll(embedded);controls();}
            else loadSections();
        },why->{profileReady();if(current())toast(a,why);loadSections();});
    }
    private void loadSections(){
        request(()->CreatorFeed.Section.list(mid),s->{sections.clear();sections.addAll(s);controls();},why->{});
    }
    private void metric(LinearLayout row,String name,long value,int mode){
        LinearLayout cell=col(a);cell.setGravity(CENTER);
        cell.addView(metrics[mode]=text(a,value<0?"–":number(value),14,ink),lin(W,dp(22)));
        cell.addView(text(a,name,11.5f,muted),lin(W,dp(19)));
        if(mode!=0)click(cell,()->a.push(Long.toString(mid).equals(lib.user)
            ?new FriendsPage(a,mode==2):new BrowsePage(a,name,mode,0,0,mid)));
        row.addView(cell,weight(0,M));
    }
    static String verificationText(JSONObject user){
        if(CreatorAvatar.verification(user)<0)return "";
        JSONObject mobile=user.optJSONObject("official_verify"),web=user.optJSONObject("Official");
        String full=Clip.field(mobile,"splice_title");
        if(!full.trim().isEmpty())return full.trim();
        return Clip.or(Clip.field(mobile,"desc"),Clip.or(Clip.field(mobile,"title"),Clip.field(web,"title"))).trim();
    }
    private void header(){
        JSONObject data=profile==null?new JSONObject():profile,user=data.optJSONObject("card");
        LinearLayout area=row(a);area.setPadding(dp(18),dp(7),dp(11),0);
        int verification=CreatorAvatar.verification(user);
        area.addView(new CreatorAvatar(a,creator.avatar,verification),lin(dp(79),dp(79)));
        LinearLayout meta=col(a);pad(meta,22,0,0,0);area.addView(meta,weight(0,W));
        LinearLayout counts=row(a);meta.addView(counts,lin(M,dp(49)));
        metric(counts,"粉丝",data.optLong("follower",-1),2);
        metric(counts,"关注",user==null?-1:user.optLong("attention",user.optLong("friend",-1)),1);
        metric(counts,"获赞",data.optLong("like_num",-1),0);
        countsChanged();
        meta.addView(followButton,marg(M,dp(30),dp(5),dp(4),dp(5),0));
        head.addView(area,lin(M,W));
        LinearLayout names=row(a);pad(names,13,5,12,0);
        LinearLayout identity=row(a);
        TextView name=strong(text(a,Clip.or(creator.author,"UP 主"),17,PINK));identity.addView(name,weight(W,M));
        JSONObject level=user==null?null:user.optJSONObject("level_info");
        if(level!=null){
            TextView tag=strong(label(a,"LV"+level.optInt("current_level"),9,WHITE));
            tag.setBackground(round(level.optInt("current_level")>=6?LEVEL_SIX:0xfffa8754,3));tag.setMinWidth(dp(26));pad(tag,3,0,3,0);identity.addView(tag,marg(W,Math.max(dp(13),textRoom(a,9)),dp(7),0,0,0));
        }
        String official=verificationText(user);
        TextView detail=label(a,expanded?"收起":"详情",12,BLUE);
        FrameLayout available=new FrameLayout(a);available.addView(identity,box(W,M));
        names.addView(available,weight(0,M));
        if(official.isEmpty()){detail.setMinWidth(dp(42));names.addView(detail,lin(W,M));}
        head.addView(names,lin(M,Math.max(dp(39),textRoom(a,17)+dp(8))));
        TextView verify=multi(text(a,official,12.5f,sub),expanded?Integer.MAX_VALUE:1);
        if(!official.isEmpty()){
            LinearLayout line=row(a);line.setGravity(TOP);pad(line,12,0,7,0);
            line.addView(CreatorAvatar.mark(a,verification),marg(dp(17),dp(17),0,dp(4),dp(5),0));
            pad(verify,0,4,0,4);line.addView(verify,weight(0,W));
            line.addView(detail,lin(dp(39),dp(26)));
            click(verify,detail::performClick);head.addView(line,lin(M,W));
        }
        TextView intro=multi(text(a,creator.intro,12.5f,muted),expanded?12:1);
        if(!creator.intro.isEmpty()){
            pad(intro,13,5,13,5);
            click(intro,detail::performClick);head.addView(intro,lin(M,W));
        }
        TextView id=text(a,"UID  "+mid,12,muted);pad(id,13,0,13,0);
        id.setVisibility(expanded?VISIBLE:GONE);
        click(id,()->a.copy(""+mid));head.addView(id,lin(M,dp(28)));
        click(detail,()->{
            expanded=!expanded;
            detail.setText(expanded?"收起":"详情");
            verify.setMaxLines(expanded?Integer.MAX_VALUE:1);
            intro.setMaxLines(expanded?12:1);
            id.setVisibility(expanded?VISIBLE:GONE);
        });
        gap(head,5);
    }
    private void bindFollow(){
        follow.bind(this,creator,followButton,null,root.getVisibility()==VISIBLE?null:this::revealWhenReady);
    }
    private void chat(){
        if(!a.account.logged){a.login(()->{if(current())chat();});return;}
        if(!own())a.push(new ChatPage(a,creator));
    }
    private void more(){
        String url="https://space.bilibili.com/"+mid;
        Runnable share=()->{
            Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,creator.author+"的个人空间\n"+url);
            a.startActivity(Intent.createChooser(send,"分享个人空间"));
        };
        if(own()){Panels.options(a,"个人空间",new String[]{"分享","复制链接"},-1,i->{if(i==0)share.run();else a.copy(url);});return;}
        String label="已拉黑".contentEquals(followButton.getText())?"移出黑名单":"加入黑名单";
        Panels.options(a,creator.author,new String[]{"分享","复制链接",label},-1,i->{
            if(i==0)share.run();else if(i==1)a.copy(url);
            else if(!a.account.logged)a.login(this::more);
            else ChatPage.block(this,creator,this::bindFollow);
        });
    }
    @Override void countsChanged(){
        long[] counts=a.account.counts;
        if(own()&&counts!=null)for(int i=1;i<=2;i++)if(metrics[i]!=null&&counts[i]>=0)metrics[i].setText(number(counts[i]));
    }
    @Override void relationChanged(long peer,int action){
        follow.relationChanged(this,peer,action);
        if(peer!=mid||profile==null||(action!=1&&action!=2))return;
        long count=profile.optLong("follower",-1);
        if(count<0)return;
        count=Math.max(0,count+(action==1?1:-1));
        try{profile.put("follower",count);}catch(JSONException ignored){}
        if(metrics[2]!=null)metrics[2].setText(number(count));
    }
    @Override void onForeground(){bindFollow();}
    @Override void accountChanged(){
        bindFollow();countsChanged();
        if(updates!=null)updates.reload();
    }
    private void show(int tab){
        tabs.select(tab,true);
        if(tab==DYNAMIC&&updates==null){
            updates=new FollowingView(this,mid);content.addView(updates,box(M,M));
            updates.headerScroll=(v,x,y,px,py)->{
                if(tabs.selected==DYNAMIC)syncHeader();
            };
        }
        if(updates!=null)updates.setVisibility(tab==DYNAMIC?VISIBLE:GONE);
        scroll.setVisibility(tab==DYNAMIC?GONE:VISIBLE);
        attachHeader(tab==DYNAMIC?updates.body:wrapper);
        if(tab==DYNAMIC){controls.removeAllViews();return;}
        if(pending!=null)pending.cancel(true);
        stamp++;items.removeAllViews();scroll.scrollTo(0,0);videos.clear();hasMore=false;
        controls();
        if(tab==HOME){home();return;}
        if(category==1){articles(1);return;}
        source=new CreatorFeed(mid,creator.author,category>=2&&category-2<sections.size()?sections.get(category-2):null,alternate,"");
        load(1);
    }
    private void choose(int index){
        category=index;alternate=false;show(UPLOADS);
    }
    private void controls(){
        controls.removeAllViews();if(tabs.selected!=UPLOADS)return;
        chips=new CreatorCategories(a,sections,category,chips==null?0:chips.offset(),this::choose);
        controls.addView(chips,lin(M,dp(42)));
        if(category==1)return;
        LinearLayout actions=row(a);pad(actions,12,0,10,0);
        actions.addView(icon(a,"play",PINK,15),lin(dp(20),M));
        TextView all=text(a,"  播放全部",13,ink);actions.addView(all,weight(0,M));
        click(all,()->{
            if(videos.isEmpty()){toast(a,"暂无可播放的视频");return;}
            a.openQueue(VideoQueue.uploads(lib.user,videos,source,page,hasMore),false);
        });
        click(actions.getChildAt(0),all::performClick);
        String order=category==0?(alternate?"最多播放":"最新发布"):(alternate?"倒序":"默认");
        TextView sort=label(a,"☰  "+order,12,sub);click(sort,()->{alternate=!alternate;show(UPLOADS);});
        actions.addView(sort,lin(dp(86),M));controls.addView(actions,lin(M,dp(35)));
    }
    private void load(int n){
        int mark=stamp;View progress=busy(a);items.addView(progress,lin(M,dp(n==1?124:52)));
        CreatorFeed selected=source;
        pending=request(()->selected.read(n),batch->{
            if(mark!=stamp)return;items.removeView(progress);
            page=n;hasMore=batch.next;
            for(Clip c:batch.items){videos.add(c);items.addView(Cards.horizontal(a,c,Cards.RELATED,"",0),lin(M,W));}
            if(videos.isEmpty())empty(items,"暂无可见视频");
            else if(hasMore)PagingFooter.add(items,"加载更多",13,sub,52,()->load(n+1));
        },why->failed(mark,progress,why,()->load(n)));
    }
    private void empty(LinearLayout target,String msg){target.addView(label(a,msg,14,muted),lin(M,dp(88)));}
    private void failed(int mark,View progress,String why,Runnable retry){
        if(mark!=stamp)return;items.removeView(progress);
        View v=state(a,why,"重试",()->{items.removeViewAt(items.getChildCount()-1);retry.run();});
        items.addView(v,lin(M,dp(188)));
    }
    private void articles(int n){
        int mark=stamp;View loading=busy(a);items.addView(loading,lin(M,dp(76)));
        pending=request(()->CreatorFeed.articles(mid,n),data->{
            if(mark!=stamp)return;items.removeView(loading);
            JSONArray list=data.optJSONArray("articles");
            if(list==null||list.length()==0){if(n==1)empty(items,"暂无公开专栏");return;}
            articleRows(items,list,20);
            if(n*20<data.optInt("count"))PagingFooter.add(items,"加载更多",13,sub,52,()->articles(n+1));
        },why->failed(mark,loading,why,()->articles(n)));
    }
    private void articleRows(LinearLayout target,JSONArray list,int limit){
        for(int i=0;i<Math.min(limit,list.length());i++){
            JSONObject art=list.optJSONObject(i);if(art==null||art.optLong("id")<=0)continue;
            String title=Clip.plain(Clip.field(art,"title")),desc=Clip.plain(Clip.field(art,"summary"));
            LinearLayout card=col(a);pad(card,13,13,13,11);
            card.addView(multi(strong(text(a,title,15,ink)),2),lin(M,W));
            String pic=Clip.field(art,"banner_url");
            if(!pic.isEmpty()){ImageView image=Photos.make(a,pic);cut(image,5);card.addView(image,marg(M,dp(88),0,dp(8),0,0));}
            if(!desc.isEmpty())card.addView(multi(text(a,desc,13,sub),2),marg(M,W,0,dp(8),0,0));
            JSONObject stats=art.optJSONObject("stats");
            String when=Clip.field(art,"publish_time_text").trim();
            if(when.isEmpty())when=CommentTime.label(art.optLong("publish_time"),"");
            String meta=(when+(stats==null?"":"    "+number(stats.optLong("view"))+" 阅读    "+number(stats.optLong("reply"))+" 评论")).trim();
            card.addView(text(a,meta,12,muted),lin(M,dp(28)));
            click(card,()->a.push(new ArticlePage(a,art.optLong("id"),title,desc)));
            target.addView(card,lin(M,W));divider(target,13);
        }
    }
    private LinearLayout block(String label,int index){
        LinearLayout group=col(a),head=row(a);pad(head,13,0,12,0);
        head.addView(text(a,label,14,ink),weight(0,M));head.addView(text(a,"查看更多  ›",12,sub),lin(W,M));
        click(head,()->choose(index));group.addView(head,lin(M,dp(40)));items.addView(group,lin(M,W));return group;
    }
    private void home(){
        int mark=stamp;
        LinearLayout video=block("视频",0),article=block("专栏",1);
        article.setVisibility(GONE);
        request(()->Bili.uploads(mid,20),list->{
            if(mark!=stamp)return;
            article.setVisibility(VISIBLE);
            if(list.isEmpty()){empty(video,"暂无可见视频");return;}
            Cards.grid(a,video,list.subList(0,Math.min(list.size(),4)),false,null);
        },s->{if(mark==stamp){empty(video,s);article.setVisibility(VISIBLE);}});
        request(()->CreatorFeed.articles(mid,1),data->{
            if(mark!=stamp)return;
            JSONArray rows=data.optJSONArray("articles");
            if(rows==null||rows.length()==0)items.removeView(article);else articleRows(article,rows,2);
        },s->{if(mark==stamp)empty(article,s);});
    }
}

final class BrowsePage extends Page {
    final int mode;final LinearLayout items;final PullScroll scroll;
    int serial;
    final int liveParent,liveArea;
    private String account;
    private final long profileId;
    private java.util.concurrent.Future<?> relations;
    BrowsePage(MainActivity a,String title,int mode){
        this(a,title,mode,0,0);
    }
    BrowsePage(MainActivity a,String title,int mode,int parent,int areaId){
        this(a,title,mode,parent,areaId,0);
    }
    BrowsePage(MainActivity a,String title,int mode,int parent,int areaId,long profileId){
        super(a);this.mode=mode;account=lib.user;this.profileId=profileId;
        liveParent=parent;liveArea=areaId;
        LinearLayout root=col(a);addView(root,box(M,M));FrameLayout bar=bar(a,title,a::pop);
        bar.addView(button(a,"refresh",sub,19,"刷新",()->load(1)),pos(dp(48),M,RIGHT|TOP,0,0));root.addView(bar,lin(M,ux(100)));divider(root,0);
        scroll=new PullScroll(a);LinearLayout wrapper=col(a);scroll.addView(wrapper);items=col(a);
        scroll.setup(wrapper,0,()->load(1));
        if(mode==0)setBackgroundColor(Ui.back);
        wrapper.addView(items,lin(M,W));root.addView(scroll,weight(M,0));load(1);
    }
    @Override void accountChanged(){
        if(mode==0||account.equals(lib.user))return;
        account=lib.user;
        if(relations!=null)relations.cancel(true);
        load(1);
    }
    void load(int page){
        int stamp=++serial;
        if(page==1){scroll.scrollTo(0,0);items.removeAllViews();}
        if(mode!=0&&account.isEmpty()&&profileId<=0){
            items.addView(state(a,mode==1?"登录后查看我的关注":"登录后查看我的粉丝","登录",()->a.account.prompt(true)),lin(M,dp(235)));
            return;
        }
        View loading=busy(a);items.addView(loading,lin(M,dp(100)));
        Bili.Failure fail=s->{if(stamp!=serial)return;items.removeView(loading);items.addView(state(a,s,"重试",()->load(page)),lin(M,dp(235)));};
        if(mode==0){
            request(()->Bili.liveArea(liveParent,liveArea,page),l->{if(stamp==serial){items.removeView(loading);
                Cards.grid(a,items,l,true,null);if(l.isEmpty()&&page==1)empty();
                if(l.size()>=20)PagingFooter.add(items,"加载更多",14,muted,50,()->load(page+1));
            }},fail);return;
        }
        String url="/x/relation/"+(mode==1?"followings":"followers")+"?vmid="+(profileId>0?Long.toString(profileId):account)+"&pn="+page+"&ps=30";
        relations=request(()->Bili.get(url).getJSONObject("data"),d->{
            if(stamp!=serial)return;items.removeView(loading);
            JSONArray list=d.optJSONArray("list");if(list==null||list.length()==0){if(page==1)empty();return;}
            for(int i=0;i<list.length();i++){JSONObject u=list.optJSONObject(i);if(u!=null)addUser(a,items,u);}
            if(d.optInt("total")>page*30&&list.length()>=30){
                PagingFooter.add(items,"加载更多",14,muted,50,()->load(page+1));
            }
        },fail);
    }
    void empty(){items.addView(state(a,"这里暂时还没有内容","刷新",()->load(1)),lin(M,dp(250)));}
    static void addUser(MainActivity a,LinearLayout items,JSONObject u){
        long id=u.optLong("mid",u.optLong("uid"));String name=Clip.plain(Clip.or(Clip.field(u,"uname"),Clip.field(u,"name")));
        String icon=Clip.or(Clip.field(u,"face"),Clip.field(u,"upic"));
        String bio=Clip.or(Clip.field(u,"sign"),Clip.or(Clip.field(u,"usign"),u.has("fans")?number(u.optLong("fans"))+" 粉丝":""));
        LinearLayout row=row(a);pad(row,13,8,12,8);
        ImageView avatar=Photos.make(a,icon);cut(avatar,27);row.addView(avatar,lin(dp(49),dp(49)));
        LinearLayout who=col(a);pad(who,11,0,6,0);who.addView(text(a,name,15,ink),lin(M,dp(26)));
        if(!bio.isEmpty())who.addView(text(a,bio,12,muted),lin(M,dp(22)));row.addView(who,weight(0,W));
        row.addView(icon(a,"next",muted,15),lin(dp(23),dp(40)));
        click(row,()->{if(id>0)a.push(new CreatorPage(a,id,name));else a.search(name);});
        items.addView(row,lin(M,W));divider(items,73);
    }
}
