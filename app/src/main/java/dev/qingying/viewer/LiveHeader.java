package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Five shortcuts per row. Index nine always opens the tag directory. */
final class LiveHeader extends LinearLayout {
    private final MainPage owner;
    private final MainActivity a;
    private final LinearLayout card,follow;
    private LiveFollows broadcasts;
    private int generation,favoriteRevision,followingRevision;
    LiveTags directory;
    List<LiveTags.Tag> favorites;

    LiveHeader(MainPage page){
        super(page.a);owner=page;a=page.a;setOrientation(VERTICAL);
        card=col(a);card.setBackground(round(surface,4));pad(card,0,8.5f,0,8.5f);
        addView(card,marg(M,W,dp(9),dp(9),dp(9),0));
        follow=col(a);follow.setBackground(round(surface,4));
        addView(follow,marg(M,W,dp(9),dp(9),dp(9),0));
        LinearLayout title=row(a);pad(title,9,12,0,0);
        ImageView tv=new ImageView(a);tv.setImageResource(R.drawable.live_recommend);
        title.addView(tv,lin(dp(18),dp(18)));
        title.addView(strong(text(a,"推荐直播",14,ink)),marg(W,W,dp(7),0,0,0));
        addView(title,lin(M,dp(35)));
        clear();
    }
    void clear(){
        generation++;favoriteRevision++;followingRevision++;directory=null;favorites=null;showFollow(null);
        follow.setVisibility(a.account.logged?VISIBLE:GONE);
        drawTags();
    }
    void copyFrom(LiveHeader old){
        directory=old.directory;favorites=old.favorites;showFollow(old.broadcasts);
        drawTags();if(directory==null||a.account.logged&&(favorites==null||broadcasts==null))load();
    }
    void load(){
        int marker=++generation,revision=++favoriteRevision;
        follow.setVisibility(a.account.logged?VISIBLE:GONE);
        owner.request(Bili::liveTags,tags->{if(marker==generation){directory=tags;drawTags();}},
            message->{if(marker==generation&&directory==null)unavailable();});
        if(!a.account.logged)return;
        owner.request(Bili::liveFavorites,list->{if(revision==favoriteRevision)favorites(list);},ignored->{});
        reloadFollowing();
    }
    void reloadFollowing(){
        int marker=++followingRevision;
        owner.request(()->new LiveFollows(Bili.liveFollowing(1),false),data->{
            if(marker==followingRevision)showFollow(data);
        },ignored->{if(marker==followingRevision)showFollow(null);});
    }
    private void showFollow(LiveFollows data){
        broadcasts=data;follow.removeAllViews();
        LinearLayout line=row(a);pad(line,10,0,7,0);
        line.addView(strong(text(a,"我的关注",14,ink)),lin(W,M));
        boolean active=data!=null&&data.count>0;
        if(active){
            String n=""+data.count;
            TextView count=text(a,mark(n+"人正在直播",n,false),12,muted);
            line.addView(count,marg(W,M,dp(8),0,dp(4),0));
            line.addView(icon(a,"levels",muted,13),lin(dp(14),M));
        }
        fill(line);line.addView(text(a,"查看全部",12,muted),lin(W,M));
        line.addView(icon(a,"next",muted,16),lin(dp(17),M));
        click(line,()->a.push(active||data==null?new LiveFollowingPage(a):new FriendsPage(a,false)));
        follow.addView(line,lin(M,dp(44)));
        if(!active||data.rooms.isEmpty())return;
        HorizontalScrollView scroll=rail(a);LinearLayout cards=row(a);pad(cards,10,0,2,10);scroll.addView(cards);
        int width=Math.min(dp(358),a.getResources().getDisplayMetrics().widthPixels-dp(data.rooms.size()>1?61:38));
        for(Clip room:data.rooms){
            LinearLayout card=row(a);card.setBackground(outline(surface,6,edge,.65f));cut(card,6);
            FrameLayout picture=new FrameLayout(a);picture.addView(Photos.make(a,room.cover),box(M,M));
            LinearLayout count=row(a);pad(count,4,0,5,0);count.setBackground(round(0x77000000,4));
            count.addView(icon(a,"eye",WHITE,13),lin(dp(15),M));
            count.addView(text(a,Clip.or(room.badge,number(room.views)),10.5f,WHITE),lin(W,M));
            picture.addView(count,pos(W,dp(17),BOTTOM|LEFT,dp(5),dp(5)));
            card.addView(picture,lin(Math.round(width*.42f),M));
            LinearLayout info=col(a);pad(info,9,7,7,6);
            LinearLayout host=row(a);CreatorAvatar face=LiveHost.portrait(a,room,false);
            host.addView(face,marg(dp(37),dp(37),0,0,dp(8),0));
            host.addView(text(a,room.author,13,ink),weight(0,M));info.addView(host,lin(M,dp(38)));
            info.addView(text(a,room.title,12,sub),marg(M,dp(21),0,dp(4),0,0));
            card.addView(info,weight(0,M));click(card,()->a.open(room));
            cards.addView(card,marg(width,dp(80),0,0,dp(8),0));
        }
        follow.addView(scroll,lin(M,W));
    }
    void favorites(List<LiveTags.Tag> updated){
        favoriteRevision++;favorites=new ArrayList<>(updated);
        if(directory!=null)drawTags();
    }
    private void unavailable(){
        card.removeAllViews();
        TextView retry=label(a,"标签加载失败，点击重试",13,sub);
        click(retry,()->{drawTags();load();});card.addView(retry,lin(M,dp(47)));
        TextView all=label(a,"全部标签  ›",13,accentText);
        click(all,this::all);card.addView(all,lin(M,dp(45)));
    }
    private void all(){a.push(new LiveTagsPage(a,this));}
    static void open(MainActivity a,LiveTags.Tag t){a.push(new BrowsePage(a,t.title(),0,t.parent,t.id));}
    static ImageView picture(MainActivity a,LiveTags.Tag tag){
        ImageView image=Photos.make(a,tag.pic);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(CLEAR);return image;
    }
    void drawTags(){
        card.removeAllViews();
        List<LiveTags.Tag> tags=directory==null?Collections.emptyList():
            directory.home(favorites==null?Collections.emptyList():favorites);
        for(int i=0;i<2;i++){
            LinearLayout line=row(a);card.addView(line,lin(M,dp(86)));
            for(int j=0;j<5;j++){
                int n=i*5+j;FrameLayout cell=new FrameLayout(a);line.addView(cell,weight(0,M));
                String title;ImageView pic;
                if(n==LiveTags.SHORTCUTS){
                    title="全部标签";pic=new ImageView(a);pic.setImageResource(R.drawable.live_tags);
                    click(cell,this::all);
                }else if(n<tags.size()){
                    LiveTags.Tag tag=tags.get(n);title=tag.title();pic=picture(a,tag);
                    click(cell,()->open(a,tag));
                }else{
                    if(directory==null){
                        View empty=space(a);empty.setBackground(round(pale,12));
                        cell.addView(empty,pos(dp(38),dp(38),TOP|CENTER_HORIZONTAL,0,dp(9)));
                    }
                    continue;
                }
                cell.addView(pic,pos(dp(48),dp(48),TOP|CENTER_HORIZONTAL,0,dp(3)));
                TextView name=label(a,title,12,ink);pad(name,4,0,4,0);
                cell.addView(name,xy(M,dp(17),0,dp(57.5f)));
            }
        }
    }
}

/** Playing rooms and the complete follow list are separate destinations. */
final class LiveFollowingPage extends Page {
    private final LinearLayout items;
    private final TextView heading;
    private final Set<Long> seen=new HashSet<>();
    private final String user;
    private int serial;
    LiveFollowingPage(MainActivity a){
        super(a);user=lib.user;
        LinearLayout root=col(a);addView(root,box(M,M));
        FrameLayout top=bar(a,"",a::pop);heading=(TextView)top.getChildAt(0);heading.setText("正在直播");
        TextView all=label(a,"全部关注",14,sub);click(all,()->a.push(new FriendsPage(a,false)));
        top.addView(all,pos(dp(80),M,RIGHT,dp(5),0));
        root.addView(top,lin(M,ux(105)));divider(root,0);
        PullScroll sc=new PullScroll(a);sc.setBackgroundColor(back);items=col(a);sc.addView(items);sc.setup(items,0,()->load(1));
        root.addView(sc,weight(M,0));load(1);
    }
    @Override void accountChanged(){if(!user.equals(lib.user)){serial++;items.removeAllViews();if(current())a.pop();}}
    @Override void relationChanged(long mid,int action){if(action!=7)load(1);}
    private void load(int page){
        if(!user.equals(lib.user))return;
        int requestId=++serial;if(page==1&&items.getChildCount()>1)items.removeViews(1,items.getChildCount()-1);
        View loading=busy(a);items.addView(loading,lin(M,dp(90)));
        request(()->Bili.liveFollowing(page),data->{
            if(serial!=requestId)return;items.removeView(loading);
            LiveFollows live=new LiveFollows(data,false);
            if(page==1)seen.clear();
            heading.setText(live.count+"人正在直播");
            live.rooms.removeIf(c->!seen.add(c.aid));
            Cards.grid(a,items,live.rooms,true,null);
            if(seen.size()<live.count&&page<data.optInt("totalPage")){
                PagingFooter.add(items,"加载更多",14,muted,50,()->load(page+1));
            }else if(seen.isEmpty()){
                items.addView(state(a,live.count>0?"暂时无法获取直播间":"关注的 UP 主暂未开播","刷新",()->load(1)),lin(M,dp(220)));
            }
        },msg->{
            if(serial!=requestId)return;items.removeView(loading);
            items.addView(state(a,msg,"重试",()->load(page)),lin(M,dp(190)));
        });
    }
}
