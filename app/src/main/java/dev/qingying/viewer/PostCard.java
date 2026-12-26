package dev.qingying.viewer;

import android.content.*;
import android.net.Uri;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.FollowingView.obj;

/** Same post layout for the feed, a creator's space and the native discussion screen. */
final class PostCard extends LinearLayout {
    final MainActivity a;
    final Page owner;
    final JSONObject item;
    private final boolean detail;
    private LinearLayout likeButton;
    private boolean liking;
    PostCard(Page page,JSONObject post,boolean detail){
        super(page.a);owner=page;a=page.a;item=post;this.detail=detail;
        setOrientation(VERTICAL);setBackgroundColor(paper);
        JSONObject modules=obj(item,"modules"),author=obj(modules,"module_author");
        String name=Clip.field(author,"name");long mid=ReplyTarget.uid(author);
        LinearLayout head=row(a);pad(head,12,0,0,0);
        head.addView(new CreatorAvatar(a,Clip.field(author,"face"),CreatorAvatar.verification(author)),lin(ux(78),ux(78)));
        LinearLayout meta=col(a);meta.setGravity(CENTER_VERTICAL);pad(meta,10,0,3,0);
        meta.addView(text(a,name,14,ink),lin(M,ux(43)));
        String date=posted(author);
        meta.addView(text(a,(date+"  "+Clip.field(author,"pub_action")).trim(),12,muted),lin(M,ux(36)));
        head.addView(meta,weight(0,M));if(mid>0)click(head,()->a.push(new CreatorPage(a,mid,name)));
        if(!detail)head.addView(button(a,"more",muted,17,"动态操作",()->options(name,mid)),lin(ux(76),M));
        addView(head,lin(M,ux(109)));
        content(this,item,false);
        JSONObject original=originalOf(item);
        if(original!=null){
            LinearLayout inset=col(a);inset.setBackgroundColor(pale);pad(inset,0,8,0,7);
            addView(inset,marg(M,W,0,dp(5),0,0));
            JSONObject source=obj(obj(original,"modules"),"module_author");
            quotedAuthor(inset,source);
            content(inset,original,true);
            if(unavailableOriginal(original))loadOriginal(inset,original);
        }
        actions(obj(modules,"module_stat"));
        if(!detail)click(this,()->open(item,false));
    }
    // "orig" is often JSON null even for an ordinary video. Only a forward
    // with a missing source needs an unavailable placeholder.
    static JSONObject originalOf(JSONObject entry){
        JSONObject original=entry.optJSONObject("orig");
        if(original!=null&&original.length()>0)return original;
        return "DYNAMIC_TYPE_FORWARD".equals(Clip.field(entry,"type"))?new JSONObject():null;
    }
    private static boolean unavailableOriginal(JSONObject entry){
        JSONObject major=obj(obj(obj(entry,"modules"),"module_dynamic"),"major");
        return "MAJOR_TYPE_NONE".equals(Clip.field(major,"type"));
    }
    static String posted(JSONObject author){
        return CommentTime.label(author.optLong("pub_ts"),Clip.field(author,"pub_time"));
    }
    private void quotedAuthor(LinearLayout inset,JSONObject author){
        String name=Clip.field(author,"name");long uid=ReplyTarget.uid(author);
        if(name.isEmpty())return;
        LinearLayout head=row(a);head.setGravity(CENTER_VERTICAL);pad(head,12,1,12,3);
        TextView who=strong(text(a,"@"+name,14,BLUE));head.addView(who,weight(0,M));
        String when=posted(author);
        if(!when.isEmpty())head.addView(text(a,when,12,muted),lin(W,M));
        if(uid>0)click(who,()->a.push(new CreatorPage(a,uid,name)));
        inset.addView(head,lin(M,dp(28)));
    }
    private void loadOriginal(LinearLayout inset,JSONObject original){
        String id=ReplyTarget.id(original,"id_str","id");
        if(id.isEmpty())return;
        TextView loading=label(a,"正在获取原动态…",12,muted);pad(loading,12,4,12,5);inset.addView(loading,lin(M,dp(28)));
        String url="/x/polymer/web-dynamic/v1/detail?timezone_offset=-480&id="+Uri.encode(id)
            +"&features=itemOpusStyle&gaia_source=Athena&web_location=333.1330"
            +"&x-bili-device-req-json="+Uri.encode("{\"platform\":\"web\",\"device\":\"pc\",\"spmid\":\"333.1330\"}");
        owner.request(()->{
            JSONObject data=Bili.get(url).optJSONObject("data");
            JSONObject item=data==null?null:data.optJSONObject("item");
            if(item==null)throw new Bili.Problem("原动态详情暂时无法获取");
            return item;
        },fresh->{
            if(!owner.current()||!inset.isAttachedToWindow())return;
            inset.removeAllViews();
            JSONObject author=obj(obj(fresh,"modules"),"module_author");
            quotedAuthor(inset,author);
            content(inset,fresh,true);
        },why->{
            if(!owner.current()||!inset.isAttachedToWindow())return;
            inset.removeAllViews();
            TextView retry=multi(label(a,"原动态加载失败，点按重试\n"+why,12,muted),3);
            pad(retry,12,5,12,5);click(retry,()->loadOriginal(inset,original));
            inset.addView(retry,lin(M,W));
        });
    }
    private void options(String name,long mid){
        String[] choices=mid>0?new String[]{"查看动态详情","分享动态","隐藏这条动态","查看个人空间"}:
            new String[]{"查看动态详情","分享动态","隐藏这条动态"};
        Panels.options(a,"动态",choices,-1,i->{
            if(!owner.current())return;
            if(i==0)open(item,false);
            if(i==1)share(a,item);
            if(i==2)setVisibility(GONE);
            if(i==3&&mid>0)a.push(new CreatorPage(a,mid,name));
        });
    }
    private void open(JSONObject entry,boolean comments){
        if(!owner.current())return;
        if(entry==item&&owner instanceof DiscussionPage){((DiscussionPage)owner).jumpToComments();return;}
        a.push(new DiscussionPage(a,entry,comments));
    }
    static String textContent(JSONObject entry){
        JSONObject dyn=obj(obj(entry,"modules"),"module_dynamic"),opus=obj(obj(dyn,"major"),"opus");
        String desc=Clip.or(Clip.field(obj(dyn,"desc"),"text"),Clip.field(obj(opus,"summary"),"text")).trim();
        String subject=Clip.field(opus,"title").trim();
        if(subject.isEmpty()||subject.equals(desc))return desc;
        return desc.isEmpty()?subject:subject+"\n"+desc;
    }
    static Clip video(JSONObject entry){
        JSONObject modules=obj(entry,"modules"),author=obj(modules,"module_author");
        JSONObject archive=obj(obj(obj(modules,"module_dynamic"),"major"),"archive");
        Clip c=Clip.parse(archive);if(c==null)return null;
        c.cover=Clip.norm(Clip.or(Clip.field(archive,"cover"),c.cover));
        c.author=Clip.field(author,"name");c.mid=ReplyTarget.uid(author);c.avatar=Clip.norm(Clip.field(author,"face"));
        if(archive.has("duration_text"))c.duration=Clip.length(Clip.field(archive,"duration_text"));
        return c;
    }
    private void content(LinearLayout card,JSONObject entry,boolean quoted){
        JSONObject modules=obj(entry,"modules"),dyn=obj(modules,"module_dynamic");
        JSONObject major=obj(dyn,"major"),opus=obj(major,"opus");
        boolean complete=detail&&!quoted;
        int before=card.getChildCount();
        String desc=textContent(entry);
        if(!desc.isEmpty()){
            TextView caption=multi(text(a,desc,quoted?14.2f:15,ink),complete?2000:5);
            caption.setLineSpacing(dp(2.5f),1);pad(caption,12,2,12,4);
            if(complete)caption.setTextIsSelectable(true);
            else click(caption,()->open(entry,false));
            JSONObject rich=obj(dyn,"desc");
            if(!rich.has("rich_text_nodes"))rich=obj(opus,"summary");
            Emotes.bind(caption,0,Emotes.nodes(rich.optJSONArray("rich_text_nodes")));
            card.addView(caption,lin(M,W));
            if(!complete&&desc.length()>40){
                TextView expand=text(a,"展开全文",13.5f,BLUE);pad(expand,12,0,12,0);
                expand.setVisibility(GONE);card.addView(expand,lin(M,dp(30)));
                caption.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                    android.text.Layout layout=caption.getLayout();
                    int last=layout==null?-1:layout.getLineCount()-1;
                    boolean clipped=last>=0&&layout.getEllipsisCount(last)>0;
                    expand.setVisibility(caption.getMaxLines()>5||clipped?VISIBLE:GONE);
                });
                click(expand,()->{
                    boolean more=caption.getMaxLines()==5;caption.setMaxLines(more?1000:5);
                    expand.setText(more?"收起":"展开全文");
                });
            }
        }
        JSONObject archive=obj(major,"archive");Clip c=video(entry);
        if(c!=null){
            AutoHeight video=new AutoHeight(a,16/9f,0);cut(video,5);video.addView(Photos.make(a,c.cover),box(M,M));
            LinearLayout metrics=row(a);pad(metrics,12,7,9,2);
            metrics.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0,0x9f000000}));
            metrics.addView(text(a,Clip.field(archive,"duration_text"),12,WHITE),marg(W,M,0,0,ux(13),0));
            metrics.addView(icon(a,"video",WHITE,14),lin(dp(18),M));
            metrics.addView(text(a,Clip.field(obj(archive,"stat"),"play"),12,WHITE),lin(W,M));
            metrics.addView(icon(a,"dm",WHITE,14),marg(dp(18),M,dp(9),0,0,0));
            metrics.addView(text(a,Clip.field(obj(archive,"stat"),"danmaku"),12,WHITE),lin(W,M));fill(metrics);
            video.addView(metrics,pos(M,dp(42),BOTTOM,0,0));
            Glyph play=icon(a,"play",WHITE,23);play.setBackground(round(0x66000000,24));video.addView(play,pos(ux(72),ux(72),BOTTOM|RIGHT,ux(18),ux(14)));
            click(video,()->a.open(c));card.addView(video,marg(M,W,ux(23),ux(10),ux(23),0));
            TextView nameView=multi(text(a,c.title,14.5f,ink),2);pad(nameView,12,4,12,3);nameView.setMinHeight(ux(53));
            click(nameView,()->a.open(c));card.addView(nameView,lin(M,W));
        }else{
            JSONArray pics=opus.optJSONArray("pics");if(pics==null)pics=obj(major,"draw").optJSONArray("items");
            PhotoGrid.attach(owner,card,pics,null,false);
            JSONObject article=obj(major,"article");
            if(article.length()>0){
                String subject=Clip.field(article,"title");
                TextView text=multi(strong(text(a,subject,16,link)),3);pad(text,12,9,12,9);
                click(text,()->a.push(new ArticlePage(a,article.optLong("id"),subject,Clip.field(article,"desc"))));
                card.addView(text,lin(M,W));
            }
            Clip series=Clip.season(major.optJSONObject("pgc"));
            if(series!=null&&!series.title.isEmpty())feature(card,series,"查看剧集");
            JSONObject room=major.optJSONObject("live");
            if(room==null)try{
                String data=Clip.field(major.optJSONObject("live_rcmd"),"content");
                if(!data.isEmpty())room=new JSONObject(data).optJSONObject("live_play_info");
            }catch(JSONException invalid){room=null;}
            Clip stream=Clip.room(room);
            if(stream!=null&&room.optInt("live_status",1)==1)feature(card,stream,"正在直播");
        }
        JSONObject nested=originalOf(entry);
        if(quoted&&nested!=null){
            LinearLayout inset=col(a);inset.setBackgroundColor(pale);pad(inset,0,7,0,6);
            JSONObject author=obj(obj(nested,"modules"),"module_author");
            quotedAuthor(inset,author);
            content(inset,nested,true);
            card.addView(inset,marg(M,W,0,dp(5),0,0));
        }
        if(before==card.getChildCount()&&nested==null){
            String unavailable=Clip.or(Clip.field(major.optJSONObject("none"),"tips"),quoted?"原动态暂不可查看":"暂时无法显示这条动态");
            TextView missing=multi(text(a,unavailable,14,muted),3);pad(missing,12,8,12,8);card.addView(missing,lin(M,W));
        }
    }
    private void feature(LinearLayout parent,Clip c,String badge){
        LinearLayout row=row(a);pad(row,12,6,12,6);
        ImageView image=Photos.make(a,c.cover);cut(image,5);row.addView(image,lin(dp(121),dp(70)));
        LinearLayout labels=col(a);pad(labels,10,0,0,0);
        labels.addView(multi(text(a,c.title,14,ink),2),lin(M,W));
        labels.addView(text(a,badge,12,PINK),lin(M,dp(23)));
        row.addView(labels,weight(0,W));click(row,()->a.open(c));parent.addView(row,lin(M,W));
    }
    private void actions(JSONObject stats){
        LinearLayout actions=row(a);pad(actions,12,0,12,0);
        String[] keys={"forward","comment","like"},icons={"commentShare","commentReply","commentLike"},names={"转发","评论","点赞"};
        for(int j=0;j<3;j++){
            int k=j;long count=obj(stats,keys[j]).optLong("count");
            LinearLayout tool=row(a);tool.setGravity(CENTER);tool.setContentDescription("动态"+names[j]);
            tool.addView(icon(a,icons[j],sub,18),lin(ux(40),M));
            tool.addView(text(a,"  "+(count>0?number(count):names[j]),12,sub),lin(W,M));
            if(j==2)likeButton=tool;
            click(tool,()->{
                if(k==0)share(a,item);else if(k==1)open(item,true);else like();
            });
            actions.addView(tool,weight(0,M));
        }
        addView(actions,lin(M,ux(90)));syncLike();
    }
    private JSONObject likes(){return obj(obj(obj(item,"modules"),"module_stat"),"like");}
    private void syncLike(){
        if(likeButton==null)return;
        JSONObject stat=likes();boolean active=stat.optBoolean("status");long count=stat.optLong("count");
        likeButton.setSelected(active);
        ((Glyph)likeButton.getChildAt(0)).tint(active?PINK:sub);
        TextView label=(TextView)likeButton.getChildAt(1);label.setTextColor(active?PINK:sub);
        label.setText(String.format(java.util.Locale.ROOT,"  %s",count>0?number(count):"点赞"));
    }
    @Override protected void onVisibilityChanged(View who,int visibility){
        super.onVisibilityChanged(who,visibility);
        if(visibility==VISIBLE)syncLike();
    }
    static void share(MainActivity a,JSONObject item){
        String id=ReplyTarget.id(item,"id_str","id");
        if(id.isEmpty()){toast(a,"这条动态暂时无法分享");return;}
        String url="https://t.bilibili.com/"+id;
        Panels.options(a,"分享动态",new String[]{"复制动态链接","系统分享"},-1,i->{
            if(i==0){a.copy(url);return;}
            Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url);
            a.startActivity(Intent.createChooser(send,"分享动态"));
        });
    }
    private void like(){
        if(!owner.current()||liking)return;
        if(!a.account.logged){a.login();return;}
        JSONObject stat=likes();
        boolean active=stat.optBoolean("status");String id=ReplyTarget.id(item,"id_str","id");
        if(id.isEmpty()||stat.length()==0||stat.optBoolean("forbidden")){toast(a,"这条动态暂时无法点赞");return;}
        String data="{\"dyn_id_str\":\""+id+"\",\"up\":"+(active?2:1)+"}";
        Session actor=Session.active;if(actor==null)return;
        liking=true;
        owner.request(()->Bili.post("/x/dynamic/feed/dyn/thumb",data,actor),reply->{
            liking=false;if(actor!=Session.active)return;
            long count=Math.max(0,stat.optLong("count")+(active?-1:1));
            try{stat.put("status",!active).put("count",count);}catch(JSONException ignored){}
            syncLike();
        },why->{liking=false;if(actor==Session.active)toast(a,why);});
    }
}
