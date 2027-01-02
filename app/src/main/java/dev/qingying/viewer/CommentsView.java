package dev.qingying.viewer;

import android.content.*;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.*;
import android.text.style.ReplacementSpan;
import android.text.style.ClickableSpan;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Native discussion list, reply sheet and composer. */
final class CommentsView extends LinearLayout{
    final Page owner;
    final VideoPage video;
    final DiscussionPage post;
    final LinearLayout head;
    final MainActivity a;
    final LinearLayout body;
    private final Map<String,Long> authors=new HashMap<>();
    final ScrollView sc;
    final TextView order,heading,compose;
    boolean hot=true,started;
    private ReplyThread activeThread;
    private String viewer="";
    private final Map<String,Runnable> previews=new HashMap<>();
    private static final Object EMPTY=new Object();
    int generation;
    final Set<String> known=new HashSet<>();
    CommentsView(VideoPage page){this(page,null,page);}
    CommentsView(DiscussionPage page){this(null,page,page);}
    private CommentsView(VideoPage v,DiscussionPage d,Page page){
        super(page.a);video=v;post=d;a=page.a;owner=page;setOrientation(VERTICAL);
        head=row(a);pad(head,12,0,12,0);
        heading=text(a,"热门评论",12.6f,ink);head.addView(heading,weight(0,M));
        order=label(a," 按热度",12.4f,muted);
        addSortButton(head,order,15,ux(32),()->{hot=!hot;reload();});
        sc=scroll(a);body=col(a);
        if(post==null){
            addView(head,lin(M,ux(64)));sc.addView(body);
        }else{
            LinearLayout channel=col(a);
            channel.addView(post.card(),lin(M,W));divider(channel,0);
            channel.addView(head,lin(M,ux(78)));channel.addView(body,lin(M,W));
            sc.addView(channel);head.setVisibility(post.target.disabled?GONE:VISIBLE);
            // Keep the discussion header reachable while replacing a long list with the loading view.
            if(!post.target.disabled)sc.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
                int room=Math.max(0,b-t-ux(78));
                if(body.getMinimumHeight()!=room)body.setMinimumHeight(room);
            });
        }
        addView(sc,weight(M,0));divider(this,0);
        compose=text(a,"尊重是评论打动人心的入场券",13,muted);
        LinearLayout input=inputBar(compose,this::write);addView(input,lin(M,ux(86)));
        if(post!=null&&post.target.disabled)input.setVisibility(GONE);
    }
    private void addSortButton(LinearLayout header,TextView label,int iconSize,int iconWidth,Runnable toggle){
        LinearLayout button=row(a);
        button.addView(icon(a,"sort",muted,iconSize),lin(iconWidth,M));
        button.addView(label,lin(W,M));
        click(button,toggle);
        header.addView(button,lin(W,M));
    }
    private LinearLayout inputBar(TextView hint,Runnable open){
        LinearLayout input=row(a);pad(input,12,0,8,0);
        hint.setBackground(round(back,24));pad(hint,12,0,10,0);
        input.addView(hint,weight(0,ux(58)));click(hint,open);
        input.addView(button(a,"dm",muted,21,"写评论",open),lin(ux(72),M));
        return input;
    }
    ReplyTarget target(){return post!=null?post.target:ReplyTarget.video(video.clip);}
    void write(){Interactions.reply(this,null);}
    void reply(JSONObject item,JSONObject root){
        if(!a.account.logged&&activeThread!=null)activeThread.dismiss();
        Interactions.reply(this,new ReplyTarget.Recipient(item,root));
    }
    void share(){if(video!=null)Panels.share(a,video.clip);else post.share();}
    void vote(JSONObject item,Glyph like,Glyph dislike,TextView value,boolean hate){
        if(!a.account.logged){a.login();return;}
        boolean active=hate?item.optInt("action")==2:like.isSelected();
        ReplyTarget t=target();String rid=ReplyTarget.reply(item);if(t.disabled||rid.isEmpty())return;
        Interactions.submit(owner,hate?"/x/v2/reply/hate":"/x/v2/reply/action",t.query()+
            "&rpid="+rid+"&action="+(active?0:1),()->{
            boolean liked=!hate&&!active;long n=Math.max(0,item.optLong("like")+(liked?1:0)-(like.isSelected()?1:0));
            try{item.put("like",n).put("action",active?0:hate?2:1);}catch(JSONException ignored){}
            voteState(like,liked);voteState(dislike,hate&&!active);
            value.setText(likeCount(n));if(hate)toast(a,active?"已撤销":"已反馈");
        });
    }
    private static String likeCount(long count){return count>0?" "+number(count):"";}
    private static void voteState(Glyph button,boolean active){
        button.setSelected(active);button.tint(active?PINK:sub);
    }
    void start(){if(!started&&(post!=null||!target().disabled))reload();}
    void accountChanged(){
        if(started&&!viewer.equals(a.account.mid)){
            changeVideo();
            if(post!=null||video.activeTab==1)start();
        }
    }
    void changeVideo(){
        if(activeThread!=null)activeThread.dismiss();
        generation++;started=false;known.clear();authors.clear();previews.clear();
        body.removeAllViews();sc.scrollTo(0,0);
    }
    void reload(){
        if(activeThread!=null)activeThread.dismiss();
        boolean returning=started;
        started=true;generation++;known.clear();authors.clear();previews.clear();viewer=a.account.mid;
        if(post==null)sc.scrollTo(0,0);
        else if(returning&&!post.target.disabled)post.jumpToComments();
        body.removeAllViews();
        if(target().disabled){
            body.addView(label(a,post==null?"视频信息尚未就绪":"这条动态暂时无法评论",14,muted),lin(M,dp(84)));return;
        }
        order.setText(hot?" 按热度":" 按时间");heading.setText(hot?"热门评论":"最新评论");load(body,null,1,known,null);
    }
    void sent(String root,JSONObject item){
        if(!started)return;
        if(item!=null&&video!=null&&video.clip.replies>=0)video.commentCount(video.clip.aid,video.clip.replies+1);
        if(root.isEmpty()){
            if(item==null){latest();return;}
            add(body,item,false,known,null,null,0);
            if(post!=null)sc.post(post::jumpToComments);else sc.scrollTo(0,0);
        }else{
            Runnable refresh=previews.get(root);if(refresh!=null)refresh.run();
            if(activeThread!=null&&root.equals(ReplyTarget.reply(activeThread.parent)))activeThread.sent(item);
        }
    }
    // If the write succeeded without a usable ID, only display confirmed account rows.
    private void latest(){
        int mark=generation;String uid=viewer;ReplyTarget t=target();
        if(uid.isEmpty()||t.disabled)return;
        owner.request(()->Bili.replies(t,null,false,"").optJSONArray("replies"),arr->{
            if(generation!=mark||!uid.equals(a.account.mid)||arr==null)return;
            for(int i=arr.length()-1;i>=0;i--){
                JSONObject item=arr.optJSONObject(i);
                if(SentPosts.mine(item,uid))add(body,item,false,known,null,null,0);
            }
        },ignored->{});
    }
    private void load(LinearLayout out,JSONObject root,int page,Set<String> seen,ReplyThread detail){
        load(out,root,page,seen,detail,"",root==null?null:new MobileReplies.ThreadPages(root));
    }
    private void load(LinearLayout out,JSONObject root,int page,Set<String> seen,ReplyThread detail,String offset,MobileReplies.ThreadPages thread){
        int mark=generation;boolean sorted=detail==null?hot:detail.byHeat;ReplyTarget t=target();
        if(t.disabled)return;
        View busy=busy(a);out.addView(busy,lin(M,dp(page==1?122:52)));
        owner.request(()->Bili.replies(t,root,sorted,offset),data->{
            if(generation!=mark||detail!=null&&!detail.accepts(seen))return;
            out.removeView(busy);
            if(post!=null&&page==1&&root==null)post.loaded();
            if(page==1&&root==null){
                JSONArray pinned=data.optJSONArray("top_replies");
                for(int i=0;pinned!=null&&i<pinned.length();i++)add(out,pinned.optJSONObject(i),true,seen,detail,null);
            }
            JSONArray arr=data.optJSONArray("replies");
            if(page==1){
                for(JSONObject row:a.account.sent.merge(t.query(),ReplyTarget.reply(root),arr,!sorted))
                    add(out,row,false,seen,detail,root);
            }else if(arr!=null)for(int i=0;i<arr.length();i++)add(out,arr.optJSONObject(i),false,seen,detail,root);
            JSONObject pageInfo=data.optJSONObject("page");
            if(detail!=null&&pageInfo!=null)detail.total(pageInfo.optLong("rcount",-1));
            if(video!=null&&page==1&&root==null&&pageInfo!=null)
                video.commentCount(Long.parseLong(t.oid),pageInfo.optLong("acount",pageInfo.optLong("count",-1)));
            if(seen.size()<=(root==null?0:1)&&page==1){
                TextView empty=label(a,"暂时没有可显示的评论",14,muted);empty.setTag(EMPTY);out.addView(empty,lin(M,dp(88)));
            }
            String next=thread==null?Clip.field(pageInfo,"next_offset"):thread.next(data);
            if(!next.isEmpty()){
                PagingFooter.add(out,root==null?"加载更多评论":"加载更多回复",14,sub,48,()->load(out,root,page+1,seen,detail,next,thread));
            }else if(root==null){
                TextView site=label(a,"写一条评论",13,PINK);
                click(site,this::write);out.addView(site,lin(M,dp(52)));
            }
        },msg->{
            if(generation!=mark||detail!=null&&!detail.accepts(seen))return;out.removeView(busy);
            if(page==1)for(JSONObject row:a.account.sent.comments(t.query(),ReplyTarget.reply(root)))add(out,row,false,seen,detail,root);
            LinearLayout errors=col(a);errors.addView(state(a,msg,"重试",()->{out.removeView(errors);load(out,root,page,seen,detail,offset,thread);}),lin(M,dp(208)));
            out.addView(errors,lin(M,W));if(post!=null&&page==1&&root==null)post.loaded();
        });
    }
    private void add(LinearLayout out,JSONObject item,boolean pinned,Set<String> seen,ReplyThread detail,JSONObject root){
        add(out,item,pinned,seen,detail,root,-1);
    }
    private void add(LinearLayout out,JSONObject item,boolean pinned,Set<String> seen,ReplyThread detail,JSONObject root,int index){
        String rid=ReplyTarget.reply(item);if(rid.isEmpty())return;
        JSONObject member=item.optJSONObject("member"),content=item.optJSONObject("content");
        if(member==null||content==null||!seen.add(rid))return;
        if(index>=0){View empty=out.findViewWithTag(EMPTY);if(empty!=null)out.removeView(empty);}
        remember(member);
        JSONArray children=item.optJSONArray("replies");
        for(int i=0;children!=null&&i<children.length();i++){
            JSONObject child=children.optJSONObject(i);if(child!=null)remember(child.optJSONObject("member"));
        }
        String name=member.optString("uname","用户"),message=content.optString("message","");
        JSONArray pictures=content.optJSONArray("pictures");
        final String msg=readable(message);
        long uid=authorId(item);
        boolean uploader=isUploader(uid,target().author);
        boolean inThread=detail!=null;
        LinearLayout wrapper=row(a);wrapper.setGravity(TOP);pad(wrapper,inThread?10:12,10,12,inThread?0:8);
        CreatorAvatar face=new CreatorAvatar(a,Clip.norm(member.optString("avatar","")),CreatorAvatar.verification(member));
        int avatar=inThread?dp(36):ux(55);
        wrapper.addView(face,lin(avatar,avatar));LinearLayout inside=col(a);pad(inside,inThread?12:14,0,0,0);wrapper.addView(inside,weight(0,W));
        JSONObject vip=member.optJSONObject("vip"),level=member.optJSONObject("level_info");
        boolean premium=vip!=null&&vip.optInt("vipStatus")>0;
        LinearLayout names=row(a);TextView user=text(a,name,12.3f,uploader||premium?PINK:ink);
        names.addView(user,weight(W,M));
        if(uploader)badge(names,"UP",PINK);
        if(level!=null){
            int rank=level.optInt("current_level");
            badge(names,"LV"+rank,rank>=6?LEVEL_SIX:rank==5?0xffff8159:0xff69bcdb);
        }
        if(SentPosts.mine(item,viewer))badge(names,"我",PINK);
        inside.addView(names,lin(W,Math.max(inThread?dp(20):ux(32),textRoom(a,12.3f))));
        if(uid>0){
            Runnable profile=()->{if(detail!=null)detail.dismiss();a.push(new CreatorPage(a,uid,name,CreatorPage.HOME));};
            click(face,profile);click(user,profile);
        }
        inside.addView(new TimeLabel(a,item),lin(M,Math.max(inThread?dp(16):ux(34),textRoom(a,11))));
        SpannableStringBuilder styled=new SpannableStringBuilder();
        if(pinned)styled.append("置顶 ",new PinnedBadge(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int offset=styled.length();styled.append(msg);
        Runnable respond=()->reply(item,root);
        TextView text=multi(text(a,styled,inThread?15:14.3f,ink),10);text.setLineSpacing(dp(3),1);
        if(inThread)text.setMinHeight(dp(21.5f));
        rich(text,item,offset,detail,respond,false);
        if(styled.length()>0)inside.addView(text,marg(M,W,0,dp(inThread?12:8),0,inThread?0:dp(5)));
        if(msg.length()>100||msg.indexOf('\n')>=0){
            TextView expand=text(a,"展开",13,commentLink);click(expand,()->{boolean open=text.getMaxLines()==10;text.setMaxLines(open?500:10);expand.setText(open?"收起":"展开");});
            inside.addView(expand,lin(M,dp(28)));
            text.post(()->{if(text.getLayout()!=null&&text.getLayout().getLineCount()>0&&text.getLayout().getEllipsisCount(text.getLayout().getLineCount()-1)==0&&text.getLineCount()<10)expand.setVisibility(GONE);});
        }
        PhotoGrid.attach(owner,inside,pictures,detail==null?null:detail::dismiss,true);
        int actionWidth=inThread?dp(36):ux(65);
        LinearLayout tools=row(a);Glyph like=icon(a,"commentLike",sub,16);tools.addView(like,lin(inThread?dp(16):ux(32),M));
        TextView num=text(a,likeCount(item.optLong("like")),11,sub);tools.addView(num,lin(W,M));
        if(inThread)pad(num,0,0,10,0);else num.setMinWidth(dp(9));
        Glyph dislike=icon(a,"commentDislike",sub,16);tools.addView(dislike,lin(inThread?actionWidth:ux(78),M));
        like.setContentDescription("点赞");dislike.setContentDescription("不喜欢");
        voteState(like,item.optInt("action")==1);voteState(dislike,item.optInt("action")==2);
        Runnable action=()->vote(item,like,dislike,num,false);click(like,action);click(num,action);
        click(dislike,()->vote(item,like,dislike,num,true));
        tools.addView(button(a,"commentShare",sub,17,post==null?"分享视频":"分享动态",()->{if(detail!=null)detail.dismiss();share();}),lin(actionWidth,M));
        tools.addView(button(a,"commentReply",sub,16,"回复",respond),lin(inThread?actionWidth:ux(67),M));fill(tools);
        tools.addView(button(a,"more",muted,15,"更多操作",()->{
            if(detail!=null)detail.dismiss();
            Panels.options(a,"评论",new String[]{"复制文字","回复"},-1,i->{if(i==0)a.copy(msg);else respond.run();});
        }),lin(inThread?dp(26):ux(42),M));inside.addView(tools,lin(M,inThread?dp(36):ux(50)));
        if(detail==null){
            LinearLayout host=col(a);inside.addView(host,lin(M,W));
            previews.put(rid,()->preview(host,item));preview(host,item);
        }
        LinearLayout row=col(a);row.setTag(pinned?Long.MAX_VALUE:item.optLong("ctime"));
        row.addView(wrapper,lin(M,W));
        if(!inThread||root!=null)divider(row,0);
        out.addView(row,index,lin(M,W));
    }
    /** Change just the timestamp at its next boundary, without reloading or reordering comments. */
    private static final class TimeLabel extends TextView implements Runnable {
        private final long created;
        private final String location;
        private String description;
        TimeLabel(Context context,JSONObject item){
            super(context);
            styleText(this,11.5f,muted);
            created=item.optLong("ctime");
            JSONObject control=item.optJSONObject("reply_control");
            location=Clip.field(control,"location");
            description=Clip.field(control,"time_desc");
        }
        @Override public void onVisibilityAggregated(boolean visible){
            super.onVisibilityAggregated(visible);
            removeCallbacks(this);
            if(visible)run();
        }
        @Override protected void onDetachedFromWindow(){
            removeCallbacks(this);
            super.onDetachedFromWindow();
        }
        @Override public void run(){
            long now=System.currentTimeMillis();
            CommentTime time=CommentTime.at(created,description,now/1000,java.time.ZoneId.systemDefault());
            if(created>0)description="";
            String label=time.text.isEmpty()?location:location.isEmpty()?time.text:time.text+"  "+location;
            if(!TextUtils.equals(label,getText()))setText(label);
            if(time.next>0)postDelayed(this,time.next*1000-now);
        }
    }
    private static long authorId(JSONObject reply){
        long uid=ReplyTarget.uid(reply);
        return uid>0?uid:ReplyTarget.uid(reply.optJSONObject("member"));
    }
    static boolean isUploader(long uid,long author){return uid>0&&uid==author;}
    private static final class PinnedBadge extends ReplacementSpan {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        PinnedBadge(){pen.setTextAlign(Paint.Align.CENTER);}
        @Override public int getSize(Paint p,CharSequence text,int start,int end,Paint.FontMetricsInt fm){
            float em=p.getTextSize();
            if(fm!=null){
                float mid=(p.ascent()+p.descent())*.5f;
                fm.ascent=Math.min(fm.ascent,(int)Math.floor(mid-em*.7f));
                fm.descent=Math.max(fm.descent,(int)Math.ceil(mid+em*.7f));
                fm.top=Math.min(fm.top,fm.ascent);fm.bottom=Math.max(fm.bottom,fm.descent);
            }
            return Math.round(em*2.38f);
        }
        @Override public void draw(Canvas c,CharSequence text,int start,int end,float x,int top,int baseline,int bottom,Paint p){
            float em=p.getTextSize(),mid=baseline+(p.ascent()+p.descent())*.5f;
            float center=x+em*1.19f,stroke=em*.07f,radius=em*.19f;
            float halfWidth=em*1.12f-stroke/2,halfHeight=em*.7f-stroke/2;
            pen.setColor(PINK);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(stroke);
            c.drawRoundRect(center-halfWidth,mid-halfHeight,center+halfWidth,mid+halfHeight,radius,radius,pen);
            pen.setStyle(Paint.Style.FILL);pen.setTextSize(em*.84f);
            c.drawText("置顶",center,mid-(pen.ascent()+pen.descent())*.5f,pen);
        }
    }
    /** Draw the badge inline so wrapping, selection and the nickname link keep their offsets. */
    private static final class UpBadge extends ReplacementSpan {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        UpBadge(){pen.setTypeface(Typeface.DEFAULT_BOLD);pen.setTextAlign(Paint.Align.CENTER);}
        @Override public int getSize(Paint p,CharSequence text,int start,int end,Paint.FontMetricsInt fm){
            return Math.round(p.getTextSize()*1.34f);
        }
        @Override public void draw(Canvas c,CharSequence text,int start,int end,float x,int top,int baseline,int bottom,Paint p){
            float em=p.getTextSize(),mid=baseline+(p.ascent()+p.descent())*.5f;
            float left=x+em*.18f,right=x+em*1.21f;
            pen.setColor(PINK);
            c.drawRoundRect(left,mid-em*.35f,right,mid+em*.35f,em*.12f,em*.12f,pen);
            pen.setTextSize(em*.58f);pen.setColor(WHITE);
            c.drawText("UP",(left+right)/2,mid-(pen.ascent()+pen.descent())/2,pen);
        }
    }
    private void preview(LinearLayout host,JSONObject item){
        host.removeAllViews();
        List<JSONObject> nested=a.account.sent.merge(target().query(),ReplyTarget.reply(item),item.optJSONArray("replies"));
        int count=Math.max(item.optInt("rcount"),nested.size());
        if(count>0){
            Runnable openThread=()->thread(item);
            LinearLayout preview=col(a);preview.setBackground(round(pale,5));pad(preview,12,6,10,6);
            click(preview,openThread);
            for(int k=0;k<Math.min(2,nested.size());k++){
                JSONObject reply=nested.get(k);
                String author=Clip.field(reply.optJSONObject("member"),"uname"),say=readable(Clip.field(reply.optJSONObject("content"),"message"));
                if(say.isEmpty())continue;
                long uid=authorId(reply);
                boolean uploader=!author.isEmpty()&&isUploader(uid,target().author);
                String prefix=author.isEmpty()?"":author+(uploader?" UP":"")+": ";
                SpannableString s=new SpannableString(prefix+say);
                if(!author.isEmpty()){
                    if(uploader)s.setSpan(new UpBadge(),author.length(),prefix.length()-2,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    s.setSpan(new ClickableSpan(){
                        @Override public void updateDrawState(TextPaint p){p.setColor(commentLink);p.setUnderlineText(false);}
                        @Override public void onClick(View v){
                            if(!owner.current())return;
                            if(uid>0)a.push(new CreatorPage(a,uid,author,CreatorPage.HOME));
                            else openMention(author,null,CreatorPage.HOME);
                        }
                    },0,author.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                TextView quote=multi(text(a,s,14,ink),2);pad(quote,0,3,0,3);preview.addView(quote,lin(M,W));
                rich(quote,reply,prefix.length(),null,openThread,true);
            }
            TextView more=text(a,"共"+count+"条回复  ›",13,commentLink);
            click(more,openThread);preview.addView(more,lin(M,dp(26)));
            host.addView(preview,marg(M,W,0,dp(4),0,dp(4)));
        }
    }
    private void remember(JSONObject user){
        if(user==null)return;
        long id=ReplyTarget.uid(user);String name=Clip.or(Clip.field(user,"uname"),Clip.field(user,"name"));
        if(id>0&&!name.isEmpty())authors.put(name,id);
    }
    private void rich(TextView view,JSONObject item,int offset,ReplyThread detail,Runnable reply,boolean preview){
        JSONObject content=item.optJSONObject("content");if(content==null)return;
        JSONArray members=content.optJSONArray("members");
        for(int i=0;members!=null&&i<members.length();i++)remember(members.optJSONObject(i));
        remember(item.optJSONObject("parent_reply_member"));
        SpannableString text=new SpannableString(view.getText());
        String message=text.toString();
        JSONObject at=content.optJSONObject("at_name_to_mid");
        java.util.regex.Matcher names=MENTION.matcher(message).region(offset,text.length());
        while(names.find()){
            String name=names.group(1);long mid=at==null?0:at.optLong(name);
            if(mid>0)authors.put(name,mid);
            text.setSpan(new ClickableSpan(){
                @Override public void updateDrawState(TextPaint p){p.setColor(commentLink);p.setUnderlineText(false);}
                @Override public void onClick(View v){openMention(name,detail);}
            },names.start(),names.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(text);
        if(video!=null)video.timeLinks(view,detail==null?null:detail::dismiss,reply,preview);
        else TimeLinks.bind(view,0,ignored->{},reply,preview);
        Emotes.bind(view,offset,Emotes.read(content.optJSONObject("emote")));
    }
    private static final java.util.regex.Pattern MENTION=java.util.regex.Pattern.compile(
        "(?<![a-zA-Z0-9_.])@([\\p{L}\\p{N}_\\-·]{1,40})(?![\\p{L}\\p{N}_\\-·])");
    private void openMention(String name,ReplyThread detail){
        openMention(name,detail,CreatorPage.UPLOADS);
    }
    private void openMention(String name,ReplyThread detail,int initial){
        if(!owner.current())return;
        Long id=authors.get(name);
        if(id!=null){if(detail!=null)detail.dismiss();a.push(new CreatorPage(a,id,name,initial));return;}
        // Preview replies often include only the parent's name. Never open a fuzzy match.
        int mark=generation;
        owner.request(()->{
            for(SearchResults.Entry item:Bili.search(name,3,1,"").entries){
                if("creator".equals(item.clip.kind)&&name.equals(item.clip.author))return item.clip.mid;
            }
            return 0L;
        },found->{
            if(!owner.current()||generation!=mark||detail!=null&&activeThread!=detail)return;
            if(found<=0){toast(a,"未找到该用户");return;}
            authors.put(name,found);openMention(name,detail,initial);
        },s->{if(owner.current())toast(a,s);});
    }
    static String readable(String s){
        return s.replace("&amp;","&").replace("&quot;","\"").replace("&#39;","'").replace("&lt;","<").replace("&gt;",">");
    }
    void badge(LinearLayout row,String name,int color){
        TextView v=strong(label(a,name,8,WHITE));v.setBackground(round(color,2));pad(v,3,0,3,0);
        row.addView(v,marg(W,Math.max(ux(20),textRoom(a,8)),ux(10),0,0,0));
    }
    private void thread(JSONObject item){
        if(activeThread!=null||!owner.current())return;
        activeThread=new ReplyThread(item);
        activeThread.show();
    }
    boolean closeThread(){
        if(activeThread==null)return false;
        activeThread.close();return true;
    }
    // Use the same viewport as the tabs. Scrolling, reordering replies and
    // opening the editor must all leave the player and the outer list in place.
    private final class ReplyThread {
        final JSONObject parent;
        final FrameLayout host=video==null?post:video.belowPlayer;
        final LinearLayout panel=col(a),replies=col(a);
        final ScrollView scroll=scroll(a);
        final TextView count=text(a,"相关回复",12,muted),sort=text(a,"",12,muted);
        Set<String> seen;
        boolean byHeat,closing;
        long size;
        ReplyThread(JSONObject item){
            parent=item;panel.setBackgroundColor(paper);panel.setClickable(true);
            LinearLayout header=row(a);pad(header,12,0,0,0);
            header.addView(text(a,"评论详情",14,ink),weight(0,M));
            header.addView(button(a,"close",muted,21,"关闭评论详情",this::close),lin(dp(30),dp(30)));
            panel.addView(header,lin(M,dp(40)));divider(panel,0);
            LinearLayout list=col(a);scroll.addView(list);panel.addView(scroll,weight(M,0));
            add(list,parent,false,new HashSet<>(),this,null);
            View gap=space(a);gap.setBackgroundColor(back);list.addView(gap,lin(M,dp(10)));
            LinearLayout section=row(a);pad(section,12,3,12,0);
            section.addView(count,weight(0,M));total(parent.optLong("rcount",-1));
            addSortButton(section,sort,14,dp(16),()->{byHeat=!byHeat;reload();});
            list.addView(section,lin(M,dp(31)));
            list.addView(replies,lin(M,W));
            panel.addView(inputBar(text(a,"友善评论，真诚交流",13,muted),()->reply(parent,null)),lin(M,ux(86)));
        }
        void show(){
            host.getChildAt(0).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            panel.setTranslationY(host.getHeight());host.addView(panel,box(M,M));
            panel.animate().translationY(0).setDuration(195)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
            reload();
        }
        void reload(){
            sort.setText(byHeat?" 按热度":" 按时间");
            replies.removeAllViews();scroll.scrollTo(0,0);
            seen=new HashSet<>();seen.add(ReplyTarget.reply(parent));
            load(replies,parent,1,seen,this);
        }
        boolean accepts(Set<String> request){
            return activeThread==this&&!closing&&request==seen;
        }
        void total(long value){
            if(value<0)return;
            size=value;count.setText("相关回复共"+value+"条");
        }
        void sent(JSONObject item){
            if(item==null){reload();return;}
            if(!seen.contains(ReplyTarget.reply(item)))total(size+1);
            add(replies,item,false,seen,this,parent,0);
            scroll.scrollTo(0,0);
        }
        void close(){
            if(closing)return;
            closing=true;
            panel.animate().translationY(host.getHeight()).setDuration(165)
                .setInterpolator(new android.view.animation.AccelerateInterpolator()).withEndAction(this::dismiss).start();
        }
        void dismiss(){
            if(activeThread!=this)return;
            activeThread=null;panel.animate().cancel();host.removeView(panel);
            host.getChildAt(0).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
    }
}
