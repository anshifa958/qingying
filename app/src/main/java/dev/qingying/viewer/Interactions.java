package dev.qingying.viewer;

import android.app.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;

/** All account changes originate in an explicit click in the native UI. No optimistic server status. */
final class Interactions {
    interface Change {void done();}
    static void submit(Page page,String path,String form,Change success){
        Session user=Session.active;
        if(!page.current()||user==null||!page.a.account.logged){toast(page.a,"请先登录");return;}
        page.request(()->Bili.post(path,form,user),r->{if(user==Session.active)success.done();},why->toast(page.a,why));
    }
    static void confirm(Page p,String title,String action,Runnable apply){
        if(!p.current())return;
        new AlertDialog.Builder(p.a).setTitle(title).setNegativeButton("取消",null)
            .setPositiveButton(action,(d,i)->{if(p.current())apply.run();}).show();
    }
    private static void signInToFollow(Page page,Clip clip,Runnable followed){
        MainActivity a=page.a;long mid=clip.mid;
        if(mid<=0||!page.current())return;
        a.account.prompt(true,()->{
            Session signed=Session.active;
            if(!page.current()||signed==null||!a.account.logged||a.account.mid.equals(String.valueOf(mid)))return;
            page.request(()->Bili.get("/x/relation?fid="+mid).getJSONObject("data").optInt("attribute",-1),current->{
                if(!page.current()||signed!=Session.active)return;
                if(current==2||current==6){followed.run();toast(a,"已关注该 UP 主");return;}
                if(current!=0){toast(a,"请到 UP 主空间确认关注状态");return;}
                confirm(page,"关注「"+clip.author+"」？","关注",()->{
                    if(signed!=Session.active)return;
                    submit(page,"/x/relation/modify","fid="+mid+"&act=1&re_src=11",()->{
                        a.account.relationChanged(mid,1);followed.run();toast(a,"已关注");
                    });
                });
            },s->{if(page.current()&&signed==Session.active)toast(a,"未能确认关注状态，请稍后重试");});
        });
    }
    // Login can replace the header while the confirmation dialog still refers to the same creator.
    static final class FollowControl {
        private final java.util.function.Consumer<Boolean> changed;
        FollowControl(){this(null);}
        FollowControl(java.util.function.Consumer<Boolean> changed){this.changed=changed;}
        private TextView current;
        private Clip bound;
        private long creator;
        private Session identity;
        private int version;
        private void update(long mid,boolean on){
            if(current==null||creator!=mid||identity!=Session.active)return;
            version++;setFollow(current,on);
            if(changed!=null)changed.accept(on);
        }
        void accountChanged(Page page,Clip clip){
            if(current!=null&&identity!=Session.active)bind(page,clip,current);
        }
        void relationChanged(Page page,long mid,int action){
            if(current!=null&&creator==mid&&identity==Session.active&&action!=7)
                bind(page,bound,current,action==5?128:action==1?2:0);
        }
        void bind(Page page,Clip clip,TextView button){
            bind(page,clip,button,null);
        }
        // A search page already has the relation attributes for the whole set of users.
        void bind(Page page,Clip clip,TextView button,Integer attribute){
            bind(page,clip,button,attribute,null);
        }
        // A profile can wait for the actual label instead of drawing a temporary grey button.
        void bind(Page page,Clip clip,TextView button,Integer attribute,Runnable onReady){
            MainActivity a=page.a;
            boolean refresh=current==button&&identity==Session.active&&creator==clip.mid;
            long mid=creator=clip.mid;
            Session actor=identity=Session.active;
            current=button;bound=clip;int stamp=++version;
            if(mid<=0||a.account.mid.equals(Long.toString(mid))){
                button.setVisibility(View.GONE);
                if(onReady!=null)onReady.run();
                return;
            }
            Runnable reveal=()->{
                button.setVisibility(View.VISIBLE);
                if(onReady!=null)onReady.run();
            };
            if(!a.account.logged||actor==null){
                setFollow(button,false);
                click(button,()->signInToFollow(page,clip,()->update(mid,true)));reveal.run();return;
            }
            if(!refresh){
                button.setVisibility(onReady==null?View.VISIBLE:View.INVISIBLE);
                button.setSelected(false);button.setText("…");button.setTextColor(muted);button.setBackground(round(chip,22));
            }
            button.setEnabled(false);
            Bili.Success<Integer> ready=value->{
                if(stamp!=version||actor!=Session.active)return;
                button.setEnabled(true);
                if(value==128){
                    button.setSelected(false);button.setText("已拉黑");button.setTextColor(muted);button.setBackground(round(chip,22));
                    click(button,()->ChatPage.block(page,clip,()->bind(page,clip,button)));
                    reveal.run();return;
                }
                setFollow(button,value==2||value==6);
                click(button,()->{
                    if(actor!=Session.active||current!=button)return;
                    boolean following=button.isSelected();
                    String action=following?"取消关注":"关注";
                    confirm(page,action+"「"+clip.author+"」？",action,()->{
                        if(actor!=Session.active||creator!=mid)return;
                        submit(page,"/x/relation/modify","fid="+mid+"&act="+(following?2:1)+"&re_src=11",
                            ()->{a.account.relationChanged(mid,following?2:1);update(mid,!following);toast(a,"已"+action);});
                    });
                });
                reveal.run();
            };
            Bili.Failure retry=s->{
                if(stamp!=version||actor!=Session.active)return;
                button.setEnabled(true);
                if("…".contentEquals(button.getText()))button.setText("重试");
                click(button,()->bind(page,clip,button));
                reveal.run();
            };
            Integer recent=a.account.relations.attribute(mid,android.os.SystemClock.elapsedRealtime());
            if(recent!=null)ready.accept(recent);
            else if(attribute==null)page.request(()->Bili.get("/x/relation?fid="+mid).getJSONObject("data").getInt("attribute"),ready,retry);
            else if(attribute<0)retry.fail("");
            else ready.accept(attribute);
        }
    }
    static void setFollow(TextView t,boolean yes){
        t.setEnabled(true);
        t.setText(yes?"已关注":"＋ 关注");t.setSelected(yes);t.setTextColor(yes?muted:WHITE);t.setBackground(round(yes?chip:accentFill,22));
    }
    static void selected(Glyph icon,TextView text,boolean active){
        icon.setSelected(active);icon.tint(active?PINK:sub);text.setTextColor(active?PINK:muted);
    }
    static void like(VideoPage page,Clip clip,Glyph icon,TextView text){
        Session actor=Session.active;
        View action=(View)icon.getParent();
        if(!page.current()||actor==null||!action.isEnabled()||clip.aid<1)return;
        boolean before=icon.isSelected();
        action.setEnabled(false);
        page.request(()->Bili.like(clip.aid,!before),result->{
            if(page.clip!=clip||actor!=Session.active)return;
            action.setEnabled(true);
            icon.setTag(Boolean.TRUE);
            selected(icon,text,!before);clip.likes=Math.max(0,clip.likes+(before?-1:1));
            text.setText(clip.likes>0||clip.episodeId>0?number(clip.likes):"点赞");icon.setScaleX(.72f);icon.setScaleY(.72f);
            icon.animate().scaleX(1).scaleY(1).setDuration(215).setInterpolator(new android.view.animation.OvershootInterpolator()).start();
        },why->{
            if(page.clip!=clip||actor!=Session.active)return;
            action.setEnabled(true);toast(page.a,why);
        });
    }
    static final class CoinControl {
        private final VideoPage page;
        private final Clip clip;
        private final View action;
        private final Glyph icon;
        private final TextView text;
        private final Session actor=Session.active;
        private final long aid;
        private int given;
        private boolean sending;
        CoinControl(VideoPage page,View action,Glyph icon,TextView text){
            this.page=page;this.clip=page.clip;this.aid=clip.aid;
            this.action=action;this.icon=icon;this.text=text;
            click(action,this::choose);
        }
        void loaded(int coins){
            if(valid()&&!sending&&coins>given)display(coins);
        }
        private boolean valid(){return actor==Session.active&&page.clip==clip&&page.clip.aid==aid&&!page.ended;}
        private void display(int n){
            given=n;selected(icon,text,n>0);
            action.setContentDescription(n>0?"已投 "+n+" 枚硬币":"投币");
        }
        private void choose(){
            if(!page.current()||sending)return;
            if(!page.a.account.logged||actor==null){page.a.login();return;}
            if(!valid()||aid<1){toast(page.a,"请重新打开视频");return;}
            if(given>=2){toast(page.a,"已为该视频投过 2 枚硬币");return;}
            String[] amounts=given==1?new String[]{"1 枚硬币"}:new String[]{"1 枚硬币","2 枚硬币"};
            Panels.options(page.a,"为 UP 主投币",amounts,-1,i->{
                int count=i+1;
                confirm(page,"确认向此视频投 "+count+" 枚硬币？","投币",()->send(count));
            });
        }
        private void send(int count){
            if(sending)return;
            if(!valid()||!page.current()||!page.a.account.logged){toast(page.a,"账号或视频已变化，请重新确认");return;}
            if(given+count>2){toast(page.a,"请重新选择投币数量");return;}
            sending=true;
            page.request(()->{Bili.coin(aid,count);return count;},n->{
                sending=false;
                if(!valid())return;
                display(given+n);clip.coins+=n;text.setText(number(clip.coins));
                toast(page.a,"投币成功");
            },why->{
                sending=false;
                if(valid())toast(page.a,why);
            });
        }
    }
    static JSONArray folders(String uid,long aid)throws Exception{
        JSONObject d=Bili.get("/x/v3/fav/folder/created/list-all?up_mid="+uid+(aid>0?"&type=2&rid="+aid:"")).getJSONObject("data");
        JSONArray list=d.optJSONArray("list");return list==null?new JSONArray():list;
    }
    static String removeFavoriteForm(Clip clip,long folderId){
        if(folderId<=0||clip.favoriteId<=0||clip.favoriteType<=0)return "";
        return "resources="+Uri.encode(clip.favoriteId+":"+clip.favoriteType)+"&add_media_ids=&del_media_ids="+folderId;
    }
    static void favorite(Page page,Clip clip,Glyph icon,TextView text){
        String uid=page.a.account.mid;long aid=clip.aid;Session actor=Session.active;
        if(actor==null||!page.a.account.logged||aid<=0){toast(page.a,"暂时无法取得收藏信息");return;}
        page.request(()->folders(uid,aid),list->{
            if(!page.current()||actor!=Session.active||icon!=null&&page instanceof VideoPage video&&video.clip!=clip)return;
            String[] titles=new String[list.length()];boolean[] prior=new boolean[list.length()],state=new boolean[list.length()];
            for(int i=0;i<titles.length;i++){
                JSONObject f=list.optJSONObject(i);if(f==null)continue;
                titles[i]=Clip.field(f,"title")+"  ·  "+f.optInt("media_count");
                prior[i]=state[i]=page.a.account.saved.contains(f.optLong("id"),aid,f.optInt("fav_state")==1);
            }
            if(list.length()==0){toast(page.a,"没有可用的收藏夹");return;}
            new AlertDialog.Builder(page.a).setTitle("添加到收藏夹")
                .setMultiChoiceItems(titles,state,(d,n,v)->state[n]=v).setNegativeButton("取消",null)
                .setPositiveButton("保存",(d,x)->{
                    StringJoiner add=new StringJoiner(","),del=new StringJoiner(",");
                    boolean chosen=false;Map<Long,Boolean> changes=new LinkedHashMap<>();
                    for(int i=0;i<titles.length;i++){
                        chosen|=state[i];if(prior[i]==state[i])continue;
                        long id=list.optJSONObject(i).optLong("id");if(id<=0)continue;
                        changes.put(id,state[i]);(state[i]?add:del).add(Long.toString(id));
                    }
                    if(add.length()+del.length()==0||actor!=Session.active)return;
                    boolean on=chosen;
                    submit(page,"/x/v3/fav/resource/deal","rid="+aid+"&type=2&add_media_ids="+Uri.encode(add.toString())+
                        "&del_media_ids="+Uri.encode(del.toString()),()->{
                            changes.forEach((id,added)->SavedChanges.changed(page.a,id,aid,2,added?clip:null));
                            if(icon!=null&&text!=null&&(!(page instanceof VideoPage video)||video.clip==clip)){
                                boolean before=false;for(boolean saved:prior)before|=saved;
                                icon.setTag(Boolean.TRUE);selected(icon,text,on);
                                if(clip.episodeId>0&&before!=on){
                                    clip.favs=Math.max(0,clip.favs+(on?1:-1));text.setText(number(clip.favs));
                                }
                            }
                            toast(page.a,"已更新收藏");
                        });
                }).show();
        },s->toast(page.a,s));
    }
    static void laterChoice(MainActivity a,Clip clip){
        Page page=a.current();Session actor=Session.active;
        if(page==null||actor==null||clip.aid<=0)return;
        page.request(()->WatchLater.contains(clip.aid),found->{
            if(!page.current()||actor!=Session.active)return;
            boolean exists=a.account.saved.contains(SavedChanges.LATER,clip.aid,found);
            String prompt=exists?"从账号的稍后再看中移除？":"添加到账号的稍后再看？";
            confirm(page,prompt,exists?"移除":"添加",()->{if(actor==Session.active)later(a,clip,!exists);});
        },reason->{if(page.current())toast(a,reason);});
    }
    static void later(MainActivity a,Clip clip,boolean add){
        Page page=a.current();if(page==null)return;
        String path=add?"/x/v2/history/toview/add":"/x/v2/history/toview/del";
        submit(page,path,"aid="+clip.aid,()->{
            toast(a,add?"已加入稍后再看":"已移出稍后再看");
            SavedChanges.changed(a,SavedChanges.LATER,clip.aid,2,add?clip:null);
        });
    }
    static void danmaku(VideoPage page){
        if(!page.current())return;
        if(!page.a.account.logged){page.a.login(()->danmaku(page));return;}
        if(page.clip.aid<1||page.clip.cid<1){toast(page.a,"视频信息尚未就绪");return;}
        compose(page,page,null,null);
    }
    static void reply(CommentsView list,ReplyTarget.Recipient parent){
        Page page=list.owner;
        if(!page.current())return;
        if(list.target().disabled||parent!=null&&parent.id.isEmpty()){
            toast(page.a,"当前内容暂时无法评论");return;
        }
        if(!page.a.account.logged){page.a.login(()->reply(list,parent));return;}
        compose(page,null,list,parent);
    }
    private static void compose(Page page,VideoPage video,CommentsView list,ReplyTarget.Recipient parent){
        boolean dm=video!=null;MainActivity a=page.a;Session actor=Session.active;
        ReplyTarget target=dm?null:list.target();
        long pos=dm?video.player.engine.getCurrentPosition():0,cid=dm?video.clip.cid:0;
        String bv=dm?video.clip.bv:"";
        Dialog d=Panels.discussion(a);
        ComposerInput input=new ComposerInput(a,d,dm);
        LinearLayout body;
        TextView send=pill(a,"发送",true,()->{});
        if(dm){
            send.setContentDescription("发送弹幕");
            input.setHint("发个友善的弹幕见证当下");
            body=input.danmakuBar(a,time((int)(pos/1000)),send);
            video.composing(true);
        }else{
            body=col(a);pad(body,14,5,14,16);
            GradientDrawable background=round(pale,0);
            float r=dp(13);
            background.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
            body.setBackground(background);
            String recipient=parent==null?"":parent.name;
            String title=parent==null?"发表评论":recipient.isEmpty()?"回复评论":"回复 @"+recipient;
            LinearLayout row=row(a);row.addView(strong(text(a,title,16,ink)),weight(0,M));
            row.addView(send,lin(W,dp(32)));body.addView(row,lin(M,dp(46)));
            input.setMinLines(3);input.setMaxLines(6);input.setTextSize(15);
            input.setHint(recipient.isEmpty()?"友善评论，真诚交流":"回复 @"+recipient);
            input.setBackground(round(surface,7));pad(input,12,10,12,10);body.addView(input,lin(M,W));
        }
        send.setEnabled(false);send.setAlpha(.48f);
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable e){
                boolean ready=!e.toString().trim().isEmpty();
                send.setEnabled(ready);send.setAlpha(ready?1f:.48f);
            }
        });
        click(send,()->{
            String content=input.getText().toString().trim();
            if(content.isEmpty()||input.closing()||!d.isShowing()||!page.current())return;
            if(actor==null||actor!=Session.active){toast(a,"账号已变化，请重新打开");input.close();return;}
            if(dm&&video.clip.cid!=cid){toast(a,"分集已切换，请重新选择发送时间");return;}
            if(!dm&&(list.target().disabled||!target.query().equals(list.target().query()))){toast(a,"评论区已变化，请重新打开");return;}
            String bodyText=dm?"type=1&oid="+cid+"&bvid="+Uri.encode(bv)+"&msg="+Uri.encode(content)+
                "&mode=1&pool=0&progress="+pos+"&color=16777215&fontsize=25&rnd="+System.currentTimeMillis()*1000:
                target.message(content,parent);
            send.setEnabled(false);input.close();
            String path=dm?"/x/v2/dm/post":"/x/v2/reply/add";
            // Closing the page after tapping Send must not discard the server receipt.
            Bili.load(()->Bili.post(path,bodyText,actor),response->{
                if(actor!=Session.active||!a.account.logged)return;
                JSONObject data=response.optJSONObject("data");
                if(dm){
                    DmPacket.Line line=a.account.sent.danmaku(cid,pos,content,data);
                    if(page.ended)return;
                    if(video.clip.cid==cid)video.player.barrage.sent(cid,line);
                    toast(a,video.player.comments?"弹幕已发送":"弹幕已发送，当前显示已关闭");
                }else{
                    String root=parent==null?"":parent.root;
                    JSONObject item=a.account.sent.comment(target.query(),root,content,data);
                    if(page.ended)return;
                    if(!list.target().disabled&&target.query().equals(list.target().query()))list.sent(root,item);
                    toast(a,Clip.or(Clip.field(data,"success_toast"),item==null?"评论已提交":"评论已发送"));
                }
            },why->{if(actor==Session.active&&!page.ended)toast(a,why);});
        });
        d.setOnDismissListener(v->{if(dm)video.composing(false);});
        input.open(body);
    }
    private Interactions(){}
}
