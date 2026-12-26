package dev.qingying.viewer;

import android.app.*;
import android.content.*;
import android.text.*;
import android.text.style.ForegroundColorSpan;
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
    private Dialog threadDialog;
    private String threadRoot="",viewer="";
    private java.util.function.Consumer<JSONObject> threadUpdate;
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
        head.addView(icon(a,"sort",muted,15),lin(ux(32),M));order=label(a," 按热度",12.4f,muted);
        head.addView(order,lin(W,M));click(head,()->{hot=!hot;reload();});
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
        LinearLayout input=row(a);pad(input,12,0,8,0);
        compose=text(a,"尊重是评论打动人心的入场券",13,muted);compose.setBackground(round(back,24));pad(compose,12,0,10,0);
        input.addView(compose,weight(0,ux(58)));input.addView(icon(a,"dm",muted,21),lin(ux(72),M));
        click(input,this::write);addView(input,lin(M,ux(86)));
        if(post!=null&&post.target.disabled)input.setVisibility(GONE);
    }
    ReplyTarget target(){return post!=null?post.target:ReplyTarget.video(video.clip);}
    void write(){Interactions.reply(this,null);}
    void reply(JSONObject item,JSONObject root){
        if(!a.account.logged&&threadDialog!=null)threadDialog.dismiss();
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
            value.setText(" "+number(n));if(hate)toast(a,active?"已撤销":"已反馈");
        });
    }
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
        if(threadDialog!=null)threadDialog.dismiss();
        generation++;started=false;known.clear();authors.clear();previews.clear();
        body.removeAllViews();sc.scrollTo(0,0);
    }
    void reload(){
        if(threadDialog!=null)threadDialog.dismiss();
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
            if(threadDialog!=null&&threadDialog.isShowing()&&root.equals(threadRoot))threadUpdate.accept(item);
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
    void load(LinearLayout out,JSONObject root,int page,Set<String> seen,Dialog dialog){
        load(out,root,page,seen,dialog,"");
    }
    private void load(LinearLayout out,JSONObject root,int page,Set<String> seen,Dialog dialog,String offset){
        int mark=generation;boolean sorted=hot;ReplyTarget t=target();
        if(t.disabled)return;
        View busy=busy(a);out.addView(busy,lin(M,dp(page==1?122:52)));
        owner.request(()->Bili.replies(t,root,sorted,offset),data->{
            if(generation!=mark||dialog!=null&&!dialog.isShowing())return;
            out.removeView(busy);
            if(post!=null&&page==1&&root==null)post.loaded();
            if(page==1&&root==null){
                JSONArray pinned=data.optJSONArray("top_replies");
                for(int i=0;pinned!=null&&i<pinned.length();i++)add(out,pinned.optJSONObject(i),true,seen,dialog,null);
            }
            JSONArray arr=data.optJSONArray("replies");
            if(page==1){
                for(JSONObject row:a.account.sent.merge(t.query(),ReplyTarget.reply(root),arr,!sorted))
                    add(out,row,false,seen,dialog,root);
            }else if(arr!=null)for(int i=0;i<arr.length();i++)add(out,arr.optJSONObject(i),false,seen,dialog,root);
            JSONObject pageInfo=data.optJSONObject("page");
            if(video!=null&&page==1&&root==null&&pageInfo!=null)
                video.commentCount(Long.parseLong(t.oid),pageInfo.optLong("acount",pageInfo.optLong("count",-1)));
            if(seen.size()<=(root==null?0:1)&&page==1){
                TextView empty=label(a,"暂时没有可显示的评论",14,muted);empty.setTag(EMPTY);out.addView(empty,lin(M,dp(88)));
            }
            String next=Clip.field(pageInfo,"next_offset");
            if(!next.isEmpty()){
                PagingFooter.add(out,root==null?"加载更多评论":"加载更多回复",14,sub,48,()->load(out,root,page+1,seen,dialog,next));
            }else{
                TextView site=label(a,root==null?"写一条评论":"回复主评论",13,PINK);
                click(site,()->{if(root==null)write();else reply(root,null);});out.addView(site,lin(M,dp(52)));
            }
        },msg->{
            if(generation!=mark||dialog!=null&&!dialog.isShowing())return;out.removeView(busy);
            if(page==1)for(JSONObject row:a.account.sent.comments(t.query(),ReplyTarget.reply(root)))add(out,row,false,seen,dialog,root);
            LinearLayout errors=col(a);errors.addView(state(a,msg,"重试",()->{out.removeView(errors);load(out,root,page,seen,dialog,offset);}),lin(M,dp(208)));
            out.addView(errors,lin(M,W));if(post!=null&&page==1&&root==null)post.loaded();
        });
    }
    void add(LinearLayout out,JSONObject item,boolean pinned,Set<String> seen,Dialog dialog,JSONObject root){
        add(out,item,pinned,seen,dialog,root,-1);
    }
    private void add(LinearLayout out,JSONObject item,boolean pinned,Set<String> seen,Dialog dialog,JSONObject root,int index){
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
        long participant=ReplyTarget.uid(item);
        long uid=participant>0?participant:ReplyTarget.uid(member);
        boolean uploader=uid>0&&uid==target().author;
        LinearLayout wrapper=row(a);wrapper.setGravity(TOP);pad(wrapper,12,10,12,8);
        ImageView face=Photos.make(a,Clip.norm(member.optString("avatar","")));cut(face,20);
        wrapper.addView(face,lin(ux(55),ux(55)));LinearLayout inside=col(a);pad(inside,14,0,0,0);wrapper.addView(inside,weight(0,W));
        JSONObject vip=member.optJSONObject("vip"),level=member.optJSONObject("level_info");
        boolean premium=vip!=null&&vip.optInt("vipStatus")>0;
        LinearLayout names=row(a);TextView user=text(a,name,12.3f,uploader||premium?PINK:ink);
        user.setMaxWidth(dp(183));names.addView(user,lin(W,M));
        if(level!=null)badge(names,"LV"+level.optInt("current_level"),level.optInt("current_level")>=5?0xffff8159:0xff69bcdb);
        if(uploader)badge(names,"UP",PINK);
        if(SentPosts.mine(item,viewer))badge(names,"我",PINK);
        inside.addView(names,lin(M,ux(32)));
        if(uid>0){
            Runnable profile=()->{if(dialog!=null)dialog.dismiss();a.push(new CreatorPage(a,uid,name));};
            click(face,profile);click(names,profile);
        }
        inside.addView(new TimeLabel(a,item),lin(M,ux(34)));
        SpannableStringBuilder styled=new SpannableStringBuilder();
        if(pinned){styled.append("置顶  ");styled.setSpan(new ForegroundColorSpan(PINK),0,2,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
        int offset=styled.length();styled.append(msg);
        Runnable respond=()->reply(item,root);
        click(wrapper,respond);
        TextView text=multi(text(a,styled,14.3f,ink),10);text.setLineSpacing(dp(3),1);
        rich(text,item,offset,dialog,respond);
        text.setOnLongClickListener(v->{a.copy(msg);return true;});
        if(styled.length()>0)inside.addView(text,marg(M,W,0,dp(8),0,dp(5)));
        if(msg.length()>100||msg.indexOf('\n')>=0){
            TextView expand=text(a,"展开",13,BLUE);click(expand,()->{boolean open=text.getMaxLines()==10;text.setMaxLines(open?500:10);expand.setText(open?"收起":"展开");});
            inside.addView(expand,lin(M,dp(28)));
            text.post(()->{if(text.getLayout()!=null&&text.getLayout().getLineCount()>0&&text.getLayout().getEllipsisCount(text.getLayout().getLineCount()-1)==0&&text.getLineCount()<10)expand.setVisibility(GONE);});
        }
        PhotoGrid.attach(owner,inside,pictures,dialog,true);
        LinearLayout tools=row(a);Glyph like=icon(a,"commentLike",sub,16);tools.addView(like,lin(ux(32),M));
        TextView num=text(a," "+number(item.optLong("like")),11,sub);tools.addView(num,lin(W,M));
        Glyph dislike=icon(a,"commentDislike",sub,16);tools.addView(dislike,lin(ux(78),M));
        like.setContentDescription("点赞");dislike.setContentDescription("不喜欢");
        voteState(like,item.optInt("action")==1);voteState(dislike,item.optInt("action")==2);
        Runnable action=()->vote(item,like,dislike,num,false);click(like,action);click(num,action);
        click(dislike,()->vote(item,like,dislike,num,true));
        tools.addView(button(a,"commentShare",sub,17,post==null?"分享视频":"分享动态",()->{if(dialog!=null)dialog.dismiss();share();}),lin(ux(65),M));
        tools.addView(button(a,"commentReply",sub,16,"回复",respond),lin(ux(67),M));fill(tools);
        tools.addView(button(a,"more",muted,15,"更多操作",()->{
            if(dialog!=null)dialog.dismiss();
            Panels.options(a,"评论",new String[]{"复制文字","回复"},-1,i->{if(i==0)a.copy(msg);else respond.run();});
        }),lin(ux(42),M));inside.addView(tools,lin(M,ux(50)));
        if(dialog==null){
            LinearLayout host=col(a);inside.addView(host,lin(M,W));
            previews.put(rid,()->preview(host,item));preview(host,item);
        }
        LinearLayout row=col(a);row.setTag(pinned?Long.MAX_VALUE:item.optLong("ctime"));
        row.addView(wrapper,lin(M,W));divider(row,0);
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
    private void preview(LinearLayout host,JSONObject item){
        host.removeAllViews();
        List<JSONObject> nested=a.account.sent.merge(target().query(),ReplyTarget.reply(item),item.optJSONArray("replies"));
        int count=Math.max(item.optInt("rcount"),nested.size());
        if(count>0){
            Runnable openThread=()->thread(item);
            LinearLayout preview=col(a);preview.setBackground(round(pale,5));pad(preview,9,6,10,6);
            for(int k=0;k<Math.min(2,nested.size());k++){
                JSONObject reply=nested.get(k);
                String author=Clip.field(reply.optJSONObject("member"),"uname"),say=readable(Clip.field(reply.optJSONObject("content"),"message"));
                if(say.isEmpty())continue;
                SpannableString s=new SpannableString(author+"  "+say);s.setSpan(new ForegroundColorSpan(0xff3185b9),0,author.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                TextView quote=multi(text(a,s,13.2f,ink),2);pad(quote,0,3,0,3);preview.addView(quote,lin(M,W));
                rich(quote,reply,author.length()+2,null,openThread);
            }
            preview.addView(text(a,"共"+count+"条回复  ›",12,BLUE),lin(M,dp(26)));
            click(preview,openThread);host.addView(preview,marg(M,W,0,dp(4),0,dp(4)));
        }
    }
    private void remember(JSONObject user){
        if(user==null)return;
        long id=ReplyTarget.uid(user);String name=Clip.or(Clip.field(user,"uname"),Clip.field(user,"name"));
        if(id>0&&!name.isEmpty())authors.put(name,id);
    }
    private void rich(TextView view,JSONObject item,int offset,Dialog dialog,Runnable reply){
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
                @Override public void updateDrawState(TextPaint p){p.setColor(BLUE);p.setUnderlineText(false);}
                @Override public void onClick(View v){openMention(name,dialog);}
            },names.start(),names.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(text);
        if(video!=null)video.timeLinks(view,dialog,reply);
        else TimeLinks.bind(view,0,ignored->{},reply);
        Emotes.bind(view,offset,Emotes.read(content.optJSONObject("emote")));
    }
    private static final java.util.regex.Pattern MENTION=java.util.regex.Pattern.compile(
        "(?<![a-zA-Z0-9_.])@([\\p{L}\\p{N}_\\-·]{1,40})(?![\\p{L}\\p{N}_\\-·])");
    private void openMention(String name,Dialog dialog){
        if(!owner.current())return;
        Long id=authors.get(name);
        if(id!=null){if(dialog!=null)dialog.dismiss();a.push(new CreatorPage(a,id,name));return;}
        // Preview replies often include only the parent's name. Never open a fuzzy match.
        int mark=generation;
        owner.request(()->{
            for(SearchResults.Entry item:Bili.search(name,3,1,"").entries){
                if("creator".equals(item.clip.kind)&&name.equals(item.clip.author))return item.clip.mid;
            }
            return 0L;
        },found->{
            if(!owner.current()||generation!=mark||dialog!=null&&!dialog.isShowing())return;
            if(found<=0){toast(a,"未找到该用户");return;}
            authors.put(name,found);openMention(name,dialog);
        },s->{if(owner.current())toast(a,s);});
    }
    static String readable(String s){
        return s.replace("&amp;","&").replace("&quot;","\"").replace("&#39;","'").replace("&lt;","<").replace("&gt;",">");
    }
    void badge(LinearLayout row,String name,int color){
        TextView v=strong(label(a,name,8,WHITE));v.setBackground(round(color,2));pad(v,3,0,3,0);
        row.addView(v,marg(W,ux(20),ux(10),0,0,0));
    }
    void thread(JSONObject item){
        Dialog dialog=Panels.dialog(a,true);LinearLayout root=Panels.sheet(a);
        threadDialog=dialog;threadRoot=ReplyTarget.reply(item);
        dialog.setOnDismissListener(d->{if(threadDialog==dialog){threadDialog=null;threadRoot="";threadUpdate=null;}});
        FrameLayout bar=bar(a,"评论详情",dialog::dismiss);root.addView(bar,lin(M,dp(46)));
        ScrollView sc=scroll(a);LinearLayout list=col(a);sc.addView(list);root.addView(sc,weight(M,0));
        Set<String> seen=new HashSet<>();add(list,item,false,seen,dialog,null);
        threadUpdate=reply->{
            if(reply==null){
                list.removeAllViews();seen.clear();add(list,item,false,seen,dialog,null);
                load(list,item,1,seen,dialog);
            }else add(list,reply,false,seen,dialog,item,1);
            sc.scrollTo(0,0);
        };
        Panels.show(dialog,root,M,(int)(getResources().getDisplayMetrics().heightPixels*.73f));
        load(list,item,1,seen,dialog);
    }
}
