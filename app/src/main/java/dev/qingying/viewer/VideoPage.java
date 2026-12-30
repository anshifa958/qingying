package dev.qingying.viewer;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class VideoPage extends Page{
    final long openedAt=android.os.SystemClock.elapsedRealtime();
    Clip clip;VideoQueue queue;
    final NativePlayer player;
    final LinearLayout info,strip;
    final FrameLayout belowPlayer;
    private final View stripDivider;
    final SwipeDeck content;
    final CommentsView comments;
    final ScrollView overview;
    final TextView introTab,commentTab;
    private final DanmakuInput danmakuInput;
    LiveRoomPanel livePanel;
    private boolean hostLoading,openWhenReady;
    private final Interactions.FollowControl followControl=new Interactions.FollowControl();
    final View line;
    final LinearLayout related;
    TextView online;
    boolean detailed,expanded,plain;
    private Session viewer=Session.active;
    private boolean changingEpisode;
    private int resumeAfterVideo=-1;
    int detailGeneration;
    private int countRequest;
    // Give a fast response time to replace the previous numbers in a single frame.
    // Slow or failed requests must not leave another episode's totals on screen.
    private static final int COUNT_GRACE_MS=800;
    int activeTab;
    LinearLayout playlist;
    HorizontalScrollView episodes;
    private CollectionPanel collectionPanel;
    private CachePanel cachePanel;
    ChapterPanel chapterPanel;
    private EpisodePicker picker;
    private LinearLayout byline,parts;
    private Summary summary;
    private TextView bylineDetail,collectionIndex;
    private Clip shown;
    private VideoQueue shownQueue;
    private java.util.concurrent.Future<?> detailJob,recommendJob;
    private boolean recommendationsPending;
    private static Clip playbackCopy(Clip input){
        Clip copy=Clip.decode(input.encode());copy.intro=input.intro;copy.explicitPage=input.explicitPage;
        return copy;
    }
    VideoPage(MainActivity a,Clip input){this(a,input,null);}
    VideoPage(MainActivity a,Clip input,VideoQueue queue){
        super(a);this.queue=queue;
        clip=playbackCopy(input);plain=clip.kind.equals("live")||clip.kind.equals("local");
        if(!"local".equals(clip.kind))Bili.warmWeb();
        LinearLayout column=col(a);addView(column,box(M,M));
        player=new NativePlayer(this);column.addView(player,lin(M,videoHeight(usableWidth(a),usableHeight(a))));
        belowPlayer=new FrameLayout(a);column.addView(belowPlayer,weight(M,0));
        LinearLayout layout=col(a);belowPlayer.addView(layout,box(M,M));
        strip=row(a);strip.setBackgroundColor(paper);
        FrameLayout zone=new FrameLayout(a);
        LinearLayout tabs=new LinearLayout(a){
            @Override protected void onMeasure(int w,int h){
                int preferred=Math.max(ux(339),textRoom(a,12.8f)*8+ux(23));
                int width=Math.min(preferred,MeasureSpec.getSize(w));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),h);
            }
        };
        tabs.setPadding(ux(23),0,0,0);
        tabs.setWeightSum(316);zone.addView(tabs,box(W,M));
        boolean live="live".equals(clip.kind);
        introTab=label(a,live?"聊天":"简介",12.8f,PINK);
        click(introTab,()->tab(0));tabs.addView(introTab,new LinearLayout.LayoutParams(0,M,142));
        commentTab=plain?null:label(a,"评论",12.8f,sub);
        if(commentTab!=null){
            click(commentTab,()->tab(1));tabs.addView(commentTab,new LinearLayout.LayoutParams(0,M,174));
        }
        line=space(a);line.setBackground(round(PINK,1));
        zone.addView(line,pos(ux(48),ux(4),BOTTOM|LEFT,0,0));strip.addView(zone,weight(0,M));
        tabs.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->positionTabLine(activeTab));
        danmakuInput=new DanmakuInput(a);
        int inputHeight=Math.max(dp(30),textRoom(a,13)+dp(4));
        strip.addView(danmakuInput,marg(W,inputHeight,0,0,dp(12),0));
        layout.addView(strip,lin(M,Math.max(clip.offlineVideo()?dp(44):dp(38),inputHeight+dp(8))));
        stripDivider=space(a);stripDivider.setBackgroundColor(edge);layout.addView(stripDivider,lin(M,1));
        content=new SwipeDeck(a,0);layout.addView(content,weight(M,0));
        info=col(a);related=col(a);
        overview=scroll(a);comments=plain?null:new CommentsView(this);
        if(live){
            boolean missingHost=LiveHost.missing(clip);
            livePanel=new LiveRoomPanel(this);
            content.addView(livePanel,box(M,M));player.open();
            if(missingHost)resolveHost();
            return;
        }
        if(clip.offlineVideo()){
            strip.removeView(zone);
            LinearLayout name=row(a);pad(name,12,0,2,0);
            name.addView(strong(text(a,"离线缓存",15,ink)),lin(W,M));
            name.addView(text(a," ("+(queue==null?1:queue.count())+")",12,muted),weight(0,M));
            strip.addView(name,0,weight(0,M));
            content.addView(new OfflinePlaylist(this),box(M,M));
            player.open();return;
        }
        overview.addView(info);content.addView(overview,box(M,M));
        if(plain){strip.setVisibility(GONE);localPage();return;}
        content.addView(comments,box(M,M));
        // Keep the space reserved. Reveal the tabs and the first set of details together.
        strip.setVisibility(INVISIBLE);stripDivider.setVisibility(INVISIBLE);content.setVisibility(INVISIBLE);
        content.cb=new SwipeDeck.Listener(){
            public void moving(float pos){
                positionTabLine(pos);
            }
            public void settled(int pos){
                activeTab=pos;introTab.setTextColor(pos==0?PINK:sub);commentTab.setTextColor(pos==1?PINK:sub);
                if(pos==1)comments.start();
            }
        };
        details();
    }
    private void positionTabLine(float progress){
        float start=introTab.getLeft()+introTab.getWidth()*.5f;
        float end=commentTab==null?start:commentTab.getLeft()+commentTab.getWidth()*.5f;
        float scale=1f+.75f*progress;
        line.setPivotX(0);line.setScaleX(scale);
        line.setTranslationX(start+(end-start)*progress-line.getLayoutParams().width*scale*.5f);
    }
    void updateDanmaku(){danmakuInput.update(player.comments);}
    void composing(boolean editing){
        danmakuInput.hint.setText(editing?"弹幕输入中":"点我发弹幕");
        if(editing&&player.full)player.chrome.show(false);
    }

    // Slide the hint behind the fixed switch without remeasuring the page on each frame.
    private final class DanmakuInput extends FrameLayout {
        private final TextView hint;
        private final Glyph toggle;
        private final android.graphics.drawable.Drawable border=outline(CLEAR,15,edge,.6f);
        private boolean expanded;
        DanmakuInput(Context context){
            super(context);setBackgroundColor(pale);
            hint=label(context,"点我发弹幕",13,muted);pad(hint,0,0,4,0);
            click(hint,()->{if(livePanel!=null)livePanel.compose();else Interactions.danmaku(VideoPage.this);});
            hint.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            FrameLayout.LayoutParams field=box(M,M);field.rightMargin=ux(76);
            addView(hint,field);
            toggle=button(context,"dmOn",sub,22,"切换弹幕",player::toggleDanmaku);
            toggle.setOnLongClickListener(v->{player.barrage.settings(player);return true;});
            addView(toggle,pos(ux(76),M,RIGHT,0,0));
            setOutlineProvider(new ViewOutlineProvider(){
                public void getOutline(View v,Outline out){
                    out.setRoundRect(Math.round(hint.getTranslationX()),0,getWidth(),getHeight(),getHeight()/2f);
                }
            });
            setClipToOutline(true);
            update(player.comments);
        }
        @Override protected void onMeasure(int w,int h){
            int available=MeasureSpec.getSize(w);
            int width=Math.min(available,Math.min(ux(251),Math.max(ux(76)+dp(40),Math.round(available*.40f))));
            super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),h);
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            if(!changed)return;
            hint.animate().cancel();hint.setTranslationX(expanded?0:hint.getWidth());
            hint.setVisibility(expanded?VISIBLE:INVISIBLE);invalidateOutline();
        }
        @Override protected void dispatchDraw(Canvas c){
            super.dispatchDraw(c);
            border.setBounds(Math.round(hint.getTranslationX()),0,getWidth(),getHeight());
            border.draw(c);
        }
        void update(boolean on){
            // Live chat stays available even when its on-screen overlay is hidden.
            expanded=on||"live".equals(clip.kind);
            toggle.style(on?"dmOn":"dmOff",sub);toggle.setSelected(on);
            toggle.setContentDescription(on?"关闭弹幕":"开启弹幕");
            toggle.setBackgroundColor(expanded?surface:pale);
            hint.setClickable(expanded);
            hint.animate().cancel();
            int target=expanded?0:hint.getWidth();
            if(!isShown()||!isLaidOut()){
                hint.setTranslationX(target);hint.setVisibility(expanded?VISIBLE:INVISIBLE);
                invalidateOutline();invalidate();return;
            }
            hint.setVisibility(VISIBLE);
            hint.animate().translationX(target).setDuration(200)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .setUpdateListener(animation->{invalidateOutline();invalidate();})
                .withEndAction(()->hint.setVisibility(expanded?VISIBLE:INVISIBLE)).start();
        }
    }
    private void localPage(){
        info.setBackgroundColor(paper);
        TextView title=multi(strong(text(a,clip.title,17,ink)),3);pad(title,14,18,14,8);info.addView(title,lin(M,W));
        TextView desc=text(a,"本机视频  ·  仅在本机播放",13,muted);pad(desc,14,0,14,0);info.addView(desc,lin(M,dp(37)));
        if(queue!=null)queueStrip();
        Personal.service(info,"cache","本机视频列表",a::pop);
        player.open();
    }
    void openHost(){
        if(!current())return;
        if(clip.mid<=0){openWhenReady=true;resolveHost();return;}
        a.push(new CreatorPage(a,clip.mid,clip.author,CreatorPage.HOME));
    }
    private void resolveHost(){
        if(hostLoading)return;
        hostLoading=true;
        long roomId=clip.aid;
        request(()->LiveHost.fetch(roomId),host->{
            hostLoading=false;
            String before=clip.avatar;
            if(clip.aid!=roomId||!host.apply(clip)){hostFailed();return;}
            livePanel.hostChanged(!before.equals(clip.avatar));
            if(openWhenReady){openWhenReady=false;openHost();}
        },reason->hostFailed());
    }
    private void hostFailed(){
        hostLoading=false;
        if(openWhenReady&&current())toast(a,"暂时无法获取主播信息，请重试");
        openWhenReady=false;
    }
    boolean switchItem(VideoQueue target){
        if(plain||viewer!=Session.active||!current())return false;
        boolean collection=target.collection!=null&&target.collection==clip.collection;
        if(!collection&&!target.sameCatalogue(queue))return false;
        player.checkpoint(false);
        player.closeOptions();player.casting.beginItem();
        closeItemPanels();
        if(queue!=target)target.sequence.until=player.sequence.until;
        queue=target;player.sequence=target.sequence;player.auto=!player.casting.changingItem();
        clip=playbackCopy(queue.current());clip.collection=target.collection;
        comments.changeVideo();
        int requestId=++countRequest;
        commentTab.postDelayed(()->{
            if(!ended&&requestId==countRequest)commentTab.setText("评论");
        },COUNT_GRACE_MS);
        if(collection){
            if(collectionPanel!=null)collectionPanel.changed(target.index());
            if(collectionIndex!=null)collectionIndex.setText((target.index()+1)+"/"+target.count());
            player.awaitDetails();
        }else if(picker!=null)picker.changed();
        details(true);
        return true;
    }
    void details(){details(false);}
    private void revealDetails(){
        if(content.getVisibility()!=INVISIBLE||player.full||player.inPip)return;
        for(View v:new View[]{strip,stripDivider,content}){
            v.setVisibility(VISIBLE);v.setAlpha(0);v.animate().alpha(1).setDuration(105).start();
        }
    }
    private void details(boolean switching){
        if(changingEpisode){player.alert.setVisibility(GONE);player.busy.setVisibility(VISIBLE);}
        if(!switching&&content.getVisibility()!=INVISIBLE){info.removeAllViews();info.addView(busy(a),lin(M,dp(155)));}
        if(detailJob!=null)detailJob.cancel(true);
        if(recommendJob!=null)recommendJob.cancel(true);
        recommendationsPending=false;
        related.removeAllViews();
        detailed=false;
        int token=++detailGeneration;
        String bv=clip.bv;int requested=clip.page;
        if(clip.episodeId>0){
            if(clip.cid<=0||queue==null)loadEpisode(clip.episodeId,token);
            else showEpisode(false);
            return;
        }
        detailJob=playbackRequest(()->Bili.detail(bv),fresh->{
            if(ended||token!=detailGeneration)return;
            // A redirect still needs the episode catalogue. History cannot choose its destination.
            if(fresh.episodeId>0){
                loadEpisode(fresh.episodeId,token);return;
            }
            boolean choosePart=PlaybackStart.historySelectsPart(lib.yes("resume"),clip.explicitPage,
                requested,fresh.episodes.size());
            if(choosePart)a.history.afterRecent(()->showVideo(fresh,requested,token,true,switching));
            else showVideo(fresh,requested,token,false,switching);
        },why->{
            if(token!=detailGeneration)return;
            if(clip.title.equals(clip.bv))clip.title="视频 "+bv;
            player.open();drawInfo();
            if(activeTab==1)comments.start();
            related.removeAllViews();related.addView(state(a,why,"重新加载详情",this::details),lin(M,dp(188)));
        });
        if(clip.cid>0)player.startSourceLookup(clip);
    }
    private void showVideo(Clip fresh,int requested,int token,boolean choosePart,boolean switching){
        if(ended||token!=detailGeneration)return;
        Clip saved=choosePart&&lib.yes("resume")?lib.get(Library.HISTORY,clip):null;
        int index=saved!=null?saved.page:requested;
        if(queue!=null&&queue.collection!=null){
            fresh.collection=queue.collection;
            for(int i=0;i<fresh.episodes.size();i++)if(fresh.episodes.get(i).cid==queue.current().cid)index=i+1;
        }
        fresh.select(Math.min(fresh.episodes.size()-1,Math.max(0,index-1)));
        fresh.explicitPage=clip.explicitPage;
        clip=fresh;detailed=true;
        bindCollection();
        recommendationsPending=true;
        // Enqueue the play URL before creator, follow, stats, recommendations and other page requests.
        if(choosePart){restore(fresh,saved);player.open();}else openKnownClip();
        commentCount(fresh.aid,fresh.replies);
        drawInfo();if(activeTab==1)comments.start();
        if(!switching&&current()&&lib.yes("autoFull"))player.fullscreen(true);
    }
    private static void restore(Clip target,Clip saved){
        if(saved!=null&&PlaybackStart.matches(target.episodeId,target.cid,target.page,
                saved.episodeId,saved.cid,saved.page)){
            target.position=HistoryRules.resume(saved.position,target.duration);target.recorded=saved.recorded;
        }
    }
    private void openKnownClip(){
        if(!lib.yes("resume")){player.open();return;}
        Clip target=clip;
        player.openWithResume(()->{
            if(lib.yes("resume"))restore(target,lib.get(Library.HISTORY,target));
        });
    }
    private void loadEpisode(long episode,int token){
        String account=lib.user;
        detailJob=playbackRequest(()->SeasonPage.linkedEpisode(account,episode),episodes->{
            if(ended||token!=detailGeneration)return;
            if(!account.equals(lib.user)){details();return;}
            if(queue==null||!queue.series()||!queue.account.equals(account)){
                if(queue!=null&&!queue.series())dismissPanels();
                if(changingEpisode)episodes.sequence.until=player.sequence.until;
                queue=episodes;player.sequence=queue.sequence;
            }
            Clip chosen=episodes.current();
            clip=playbackCopy(chosen);
            showEpisode(true);
        },why->{
            if(ended||token!=detailGeneration)return;
            if(!changingEpisode&&clip.recorded>0&&clip.cid>0&&clip.episodeId==episode){
                showEpisode(false);return;
            }
            if(player.casting.changingItem())player.casting.reset();
            if(player.listening)player.stopListening();
            if(changingEpisode){
                player.busy.setVisibility(GONE);player.alert.setText("剧集加载失败，点按重试");
                click(player.alert,this::details);player.alert.setVisibility(VISIBLE);
            }
            info.removeAllViews();info.addView(state(a,why,"重新加载",this::details),lin(M,dp(170)));
            revealDetails();
        });
        if(clip.episodeId==episode){
            Clip hint=clip;
            if(clip.cid<=0&&lib.yes("resume")&&lib.yes("history"))hint=lib.get(Library.HISTORY,clip);
            player.startSourceLookup(hint);
        }
    }
    private void showEpisode(boolean waitForRecent){
        boolean resume=changingEpisode;
        changingEpisode=false;
        if(waitForRecent)openKnownClip();
        else{
            if(lib.yes("resume"))restore(clip,lib.get(Library.HISTORY,clip));
            player.open();
        }
        episodeComments();
        drawInfo();detailed=true;
        if(resume){
            player.chrome.setVisibility(player.inPip?GONE:VISIBLE);
            if(current()&&a.foreground)player.resume();
        }
    }
    private void episodeComments(){
        if(comments.target().disabled){commentTab.setText("评论");return;}
        if(activeTab==1)comments.start();
    }
    void commentCount(long aid,long total){
        if(aid!=clip.aid||total<0)return;
        countRequest++;clip.replies=total;commentTab.setText("评论 "+number(total));
    }
    void tab(int i){
        if(livePanel!=null){livePanel.latest();return;}
        if(activeTab==i){(i==0?overview:comments.sc).smoothScrollTo(0,0);return;}
        content.go(i);
    }
    void layoutPlayer(boolean full){
        if(chapterPanel!=null)chapterPanel.close();
        belowPlayer.setVisibility(full?GONE:VISIBLE);
        strip.setVisibility(full||plain&&livePanel==null&&!clip.offlineVideo()?GONE:VISIBLE);content.setVisibility(full?GONE:VISIBLE);
        stripDivider.setVisibility(full||clip.offlineVideo()?GONE:VISIBLE);
        player.setLayoutParams(lin(M,full?M:videoHeight(getWidth(),getHeight())));
    }
    int videoHeight(int w,int h){return WindowLayout.videoHeight(w,h,dp(154));}
    @Override protected void onSizeChanged(int w,int h,int priorW,int priorH){
        super.onSizeChanged(w,h,priorW,priorH);
        if(w>0&&!player.full&&!player.inPip&&(w!=priorW||h!=priorH))player.setLayoutParams(lin(M,videoHeight(w,h)));
    }
    void follow(TextView button){
        followControl.bind(this,clip,button);
    }
    @Override void relationChanged(long mid,int action){followControl.relationChanged(this,mid,action);}
    void timeLinks(TextView v,Runnable closeThread,Runnable reply){
        timeLinks(v,closeThread,reply,false);
    }
    void timeLinks(TextView v,Runnable closeThread,Runnable reply,boolean preview){
        TimeLinks.bind(v,clip.duration,seconds->{
            if(ended||!current())return;
            if(!player.preparedForTouch()){toast(a,"视频还在加载中");return;}
            if(seconds>=player.duration()){toast(a,"该时间点超出当前分集");return;}
            if(closeThread!=null)closeThread.run();
            if(player.seek(seconds*1000L)){
                player.chrome.show(true);player.note("已跳转至 "+time(seconds));
            }
        },reply,preview);
    }
    void drawInfo(){
        boolean reuse=summary!=null&&summary.getParent()==info&&queue!=null&&queue.sameCatalogue(shownQueue)
            &&(picker!=null||collectionIndex!=null);
        if(!reuse){
            if(picker!=null){picker.close();picker=null;}
            info.removeAllViews();collectionIndex=null;
            byline=col(a);info.addView(byline,lin(M,W));
            summary=new Summary();info.addView(summary,lin(M,W));
            if(clip.collection!=null)collectionRow();
            if(queue!=null&&queue.collection==null&&queue.hasList()){
                if(queue.series())picker=new EpisodePicker(this);else queueStrip();
            }
            parts=col(a);info.addView(parts,lin(M,W));
            divider(info,0);
            if(related.getParent()!=null)((ViewGroup)related.getParent()).removeView(related);
            info.addView(related,lin(M,W));
        }
        if(!reuse||shown.mid!=clip.mid||!shown.author.equals(clip.author)||!shown.avatar.equals(clip.avatar)){
            drawByline();
        }else if(clip.episodeId>0&&bylineDetail!=null)bylineDetail.setText(episodeLabel());
        shown=clip;shownQueue=queue;
        summary.bind();drawPartStrip();
        revealDetails();
    }
    private String episodeLabel(){return clip.zone.isEmpty()?"剧集详情":"剧集详情 · "+clip.zone;}
    private void drawByline(){
        byline.removeAllViews();bylineDetail=null;
        if(!clip.author.isEmpty()){
            LinearLayout up=row(a);pad(up,12,0,12,0);
            FrameLayout portrait=new FrameLayout(a);CreatorAvatar face=new CreatorAvatar(a,clip.avatar,clip.verification);
            portrait.addView(face,pos(ux(56),ux(56),CENTER,0,0));up.addView(portrait,lin(ux(56),dp(42)));
            LinearLayout name=col(a);pad(name,11,0,5,0);name.setGravity(CENTER_VERTICAL);
            TextView username=text(a,clip.author,12.8f,PINK);
            name.addView(username,lin(W,ux(35)));
            boolean episode=clip.episodeId>0;
            TextView counts=bylineDetail=text(a,episode?episodeLabel():
                    clip.zone.isEmpty()?"查看个人空间":clip.zone+"分区",11,muted);
            name.addView(counts,lin(M,ux(28)));
            Clip video=clip;
            if(!video.creatorStats.isEmpty())counts.setText(video.creatorStats);
            if(!episode&&video.mid>0&&(video.creatorStats.isEmpty()||video.checkBroadcast||video.verification==CreatorAvatar.UNKNOWN)){
                request(()->MobileData.profile(video.mid),profile->{
                    if(up.getParent()!=byline)return;
                    int verification=CreatorAvatar.verification(profile.optJSONObject("card"));
                    if(verification!=CreatorAvatar.UNKNOWN){video.verification=verification;face.verify(verification);}
                    if(profile.optLong("follower",-1)>=0&&profile.optLong("archive_count")>0)
                        counts.setText(number(profile.optLong("follower"))+"粉丝    "+number(profile.optLong("archive_count"))+"视频");
                    Clip room=MobileData.broadcast(profile,video);
                    if(room==null)return;
                    portrait.removeAllViews();portrait.addView(LiveBadge.portrait(a,room,this),box(M,M));
                    portrait.setLayoutParams(lin(dp(52),dp(42)));pad(name,6,0,5,0);
                },ignored->{});
            }
            up.addView(name,weight(0,M));
            if(!episode){
                Runnable profile=()->{
                    if(clip.mid>0)a.push(new CreatorPage(a,clip.mid,clip.author,CreatorPage.HOME));
                    else Personal.author(a,clip);
                };
                face.setContentDescription(clip.author+"，查看个人空间");
                click(face,profile);click(username,profile);
            }else click(up,()->{
                if(a.pages.size()>1&&a.pages.get(a.pages.size()-2) instanceof SeasonPage){a.pop();return;}
                if(clip.seasonId>0){
                    Clip show=new Clip();show.kind="season";show.aid=clip.seasonId;show.episodeId=clip.episodeId;show.explicitPage=true;
                    show.title=clip.author;show.cover=clip.avatar;show.uri="https://www.bilibili.com/bangumi/play/ss"+show.aid;
                    a.open(show);
                }
            });
            TextView follow=label(a,"",14,WHITE);follow(follow);
            up.addView(follow,lin(ux(135),ux(45)));byline.addView(up,lin(M,ux(104)));
        }
    }
    /** Keep the heading, expanded description, and action buttons mounted across episodes. */
    private final class Summary extends LinearLayout {
        final TextView title=multi(strong(text(a,"",16,ink)),expanded?20:1);
        final TextView date=text(a,"",12,muted),code=text(a,"",12,muted);
        final TextView description=multi(text(a,"",14,sub),300);
        final LinearLayout counts=row(a);
        final Glyph arrow=icon(a,"down",muted,15);
        private final ValueAnimator disclosure=ValueAnimator.ofFloat(0,1);
        private float fraction=expanded?1:0;
        // Measure the text at its full size and reveal it from the top. Only the visible
        // heights participate in layout, so the stats, actions and related videos move together.
        private final class Reveal extends LinearLayout {
            private int foldedHeight;
            Reveal(int orientation,int foldedHeight){
                super(VideoPage.this.a);setOrientation(orientation);setGravity(TOP|START);
                this.foldedHeight=foldedHeight;
            }
            @Override protected void onMeasure(int w,int h){
                super.onMeasure(w,h);
                if(getOrientation()==HORIZONTAL&&title.getMaxLines()==1)foldedHeight=getMeasuredHeight();
                int full=getMeasuredHeight(),from=Math.min(full,foldedHeight);
                setMeasuredDimension(getMeasuredWidth(),from+Math.round((full-from)*fraction));
            }
        }
        final String[] names={"点赞","不喜欢","投币","收藏","分享","缓存"};
        final TextView[] labels=new TextView[names.length];
        final Glyph[] icons=new Glyph[names.length];
        final int[] order=actionOrder(clip);
        final Map<Long,EpisodeStats> recent=new HashMap<>();
        java.util.concurrent.Future<?> totals,viewerStatus;
        int bindId;
        Summary(){
            super(VideoPage.this.a);setOrientation(VERTICAL);
            int lineHeight=title.getPaint().getFontMetricsInt(null);
            int inset=Math.max(0,(ux(52)-lineHeight)/2);
            title.setGravity(TOP|START);title.setPadding(0,inset,0,inset);
            Reveal heading=new Reveal(HORIZONTAL,Math.max(ux(52),lineHeight));
            heading.setBaselineAligned(false);pad(heading,12,0,7,0);
            heading.addView(title,weight(0,W));heading.addView(arrow,lin(ux(50),ux(52)));
            addView(heading,lin(M,W));
            LinearLayout stats=row(a);pad(stats,12,0,12,0);
            stats.addView(counts,lin(W,M));stats.addView(date,lin(W,M));
            online=text(a,"",12,muted);pad(online,6,0,0,0);stats.addView(online,weight(0,M));
            addView(stats,lin(M,ux(45)));
            Reveal extra=new Reveal(VERTICAL,0);
            pad(extra,12,8,12,7);click(code,()->a.copy(clip.bv));extra.addView(code,lin(M,dp(22)));
            description.setLineSpacing(dp(4),1);extra.addView(description,lin(M,W));
            addView(extra,lin(M,W));extra.setVisibility(expanded?VISIBLE:GONE);
            arrow.setRotation(180*fraction);
            arrow.setContentDescription(expanded?"收起简介":"展开简介");
            disclosure.setDuration(220);
            disclosure.addUpdateListener(animation->{
                fraction=(float)animation.getAnimatedValue();arrow.setRotation(180*fraction);
                heading.requestLayout();extra.requestLayout();
            });
            disclosure.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator animation){
                    if(!expanded){title.setMaxLines(1);extra.setVisibility(GONE);}
                }
            });
            Runnable change=()->{
                expanded=!expanded;
                arrow.setContentDescription(expanded?"收起简介":"展开简介");
                if(disclosure.isStarted()){disclosure.reverse();return;}
                if(expanded){title.setMaxLines(20);extra.setVisibility(VISIBLE);disclosure.start();}
                else disclosure.reverse();
            };
            click(heading,change);click(stats,change);
            String[] ids={"thumb","dislike","coinFill","starSolid","share","cache"};
            LinearLayout actions=row(a);pad(actions,12,5,12,0);
            for(int n:order){
                LinearLayout action=col(a);action.setGravity(CENTER);
                icons[n]=icon(a,ids[n],sub,24);action.addView(icons[n],lin(ux(56),ux(55)));
                labels[n]=label(a,n==1||n==5?names[n]:"—",10.3f,muted);action.addView(labels[n],lin(M,ux(31)));
                action.setContentDescription(names[n]);
                if(n!=2)click(action,()->act(n));
                if(n<4)action.setOnLongClickListener(v->{if(shown==clip)Panels.more(a,clip,null);return true;});
                actions.addView(action,weight(0,M));
            }
            addView(actions,lin(M,ux(127)));
        }
        @Override protected void onDetachedFromWindow(){
            if(disclosure.isStarted())disclosure.end();
            super.onDetachedFromWindow();
        }
        void bind(){
            boolean episode=clip.episodeId>0;
            title.setText(clip.title);code.setText(clip.bv);description.setText(clip.intro);timeLinks(description,null,null);
            counts.removeAllViews();
            if(!episode||clip.views>0){
                counts.addView(icon(a,"video",muted,15),lin(ux(30),M));counts.addView(text(a," "+number(clip.views),12,muted),lin(W,M));
            }
            if(!episode||clip.dm>0){
                counts.addView(icon(a,"dm",muted,15),marg(ux(30),M,ux(13),0,0,0));counts.addView(text(a," "+number(clip.dm),12,muted),lin(W,M));
            }
            date.setText(clip.published>0?"  "+new java.text.SimpleDateFormat(compact?"M月d日 HH:mm":"yyyy年M月d日 HH:mm",Locale.CHINA).format(new Date(1000L*clip.published)):"");
            if(episode)episodeStats(clip);
            viewers();
            long[] values={clip.likes,-1,clip.coins,clip.favs,clip.shares,-1};
            Interactions.CoinControl coin=null;
            for(int n:order){
                Glyph symbol=icons[n];TextView label=labels[n];
                symbol.animate().cancel();symbol.setScaleX(1);symbol.setScaleY(1);
                Interactions.selected(symbol,label,n==1&&a.main.home.disliked(clip));
                if(values[n]>=0&&!episode){
                    if(clip.collection!=null)label.setText(number(detailed?values[n]:-1));
                    else label.setText(values[n]>0?number(values[n]):names[n]);
                }
                symbol.setTag(null);
                if(n==0)((View)symbol.getParent()).setEnabled(true);
                if(n==2){
                    View action=(View)symbol.getParent();action.setContentDescription(names[n]);
                    coin=new Interactions.CoinControl(VideoPage.this,action,symbol,label);
                }
            }
            if(viewerStatus!=null)viewerStatus.cancel(true);
            int bind=++bindId;
            if(a.account.logged&&clip.aid>0)loadStatus(clip,coin,bind);
        }
        void loadStatus(Clip target,Interactions.CoinControl coin,int bind){
            Session actor=Session.active;
            viewerStatus=request(()->Bili.videoStatus(target),state->{
                if(summary!=this||clip!=target||actor!=Session.active||bind!=bindId)return;
                if(icons[0].getTag()==null)Interactions.selected(icons[0],labels[0],state.liked);
                if(icons[3].getTag()==null)Interactions.selected(icons[3],labels[3],state.favorite);
                if(coin!=null)coin.loaded(state.coins);
            },ignored->{});
        }
        void act(int n){
            if(shown!=clip)return;
            Glyph symbol=icons[n];TextView t=labels[n];
            if(n==5){cacheMenu();return;}
            if(n==4){Panels.share(a,clip);return;}
            if(n==0){if(a.account.logged)Interactions.like(VideoPage.this,clip,symbol,t);else a.account.prompt(true);return;}
            if(n==3){if(a.account.logged)Interactions.favorite(VideoPage.this,clip,symbol,t);else Panels.star(a,clip);return;}
            if(viewer!=Session.active||!lib.user.equals(a.main.home.ownerId))return;
            boolean yes=a.main.home.toggleDislike(clip);Interactions.selected(symbol,t,yes);
            symbol.setScaleX(.76f);symbol.setScaleY(.76f);symbol.animate().scaleX(1).scaleY(1).setDuration(220).setInterpolator(new android.view.animation.OvershootInterpolator()).start();
            toast(a,!yes?"已取消不喜欢":lib.user.isEmpty()?"本次浏览已隐藏":"已减少此类推荐");
        }
        void episodeStats(Clip item){
            long episode=item.episodeId,aid=item.aid,cid=item.cid;
            int requestId=countRequest;
            EpisodeStats cached=recent.get(episode);
            if(cached!=null)display(item,cached,0,0,0);
            Runnable clearPending=()->{
                if(ended||clip!=item||summary!=this||cached!=null)return;
                display(item,EpisodeStats.UNKNOWN,0,0,0);
            };
            if(cached==null)postDelayed(clearPending,COUNT_GRACE_MS);
            long like=item.likes,coin=item.coins,fav=item.favs;
            if(totals!=null)totals.cancel(true);
            totals=request(()->EpisodeStats.read(episode,aid,cid),stats->{
                removeCallbacks(clearPending);
                if(clip!=item||summary!=this)return;
                if(stats==null){clearPending.run();return;}
                recent.put(episode,stats);
                if(requestId==countRequest)commentCount(aid,stats.replies);
                // Keep reactions submitted while the new totals were loading.
                display(item,stats,item.likes-like,item.coins-coin,item.favs-fav);
            },ignored->{removeCallbacks(clearPending);clearPending.run();});
        }
        void display(Clip item,EpisodeStats stats,long likes,long coins,long favorites){
            item.likes=counter(0,stats.likes,likes,item.likes);
            item.coins=counter(2,stats.coins,coins,item.coins);
            item.favs=counter(3,stats.favorites,favorites,item.favs);
            item.shares=counter(4,stats.shares,0,item.shares);
        }
        long counter(int index,long value,long delta,long current){
            long count=EpisodeStats.resolve(value,delta,current);
            labels[index].setText(number(count));
            return Math.max(0,count);
        }
    }
    private void drawPartStrip(){
        parts.removeAllViews();episodes=null;playlist=null;
        if(clip.episodes.size()>1){
            FrameLayout wrapper=new FrameLayout(a);episodes=rail(a);playlist=row(a);pad(playlist,12,0,12,0);episodes.addView(playlist,box(W,M));
            FrameLayout.LayoutParams p=box(M,M);p.rightMargin=ux(56);wrapper.addView(episodes,p);
            wrapper.addView(button(a,"next",muted,16,"选集",this::allParts),pos(ux(56),M,TOP|RIGHT,0,0));
            parts.addView(wrapper,marg(M,ux(109),0,ux(7),0,ux(7)));drawParts();
        }
    }
    static int[] actionOrder(Clip item){
        return item.episodeId>0?new int[]{0,2,3,5,4}:new int[]{0,1,2,3,4};
    }
    int sheetHeight(){
        int screen=a.getResources().getDisplayMetrics().heightPixels;
        int below=getHeight()-player.getHeight();
        return Math.min(Math.round(screen*.79f),Math.max(dp(283),player.full?Math.round(screen*.67f):below));
    }
    void cacheMenu(){
        if(!current()||plain)return;
        if(clip.cid<=0){toast(a,"正在获取视频分集，请稍后重试");return;}
        cachePanel=new CachePanel(this);
    }
    private void bindCollection(){
        // Keep explicit playlists and a multi-part video's own navigation intact.
        if(queue!=null||clip.collection==null||clip.episodes.size()>1)return;
        int at=clip.collection.index(clip);
        if(at<0)return;
        queue=VideoQueue.collection(lib.user,clip.collection,at);
        queue.sequence.until=player.sequence.until;player.sequence=queue.sequence;
    }
    private void collectionRow(){
        VideoCollection group=clip.collection;
        LinearLayout row=row(a);pad(row,10,0,7,0);row.setBackground(round(pale,5));
        row.addView(text(a,"合集 · "+group.title,14,ink),weight(0,M));
        int at=group.index(clip);
        row.addView(icon(a,"levels",muted,14),lin(dp(22),M));
        collectionIndex=text(a,at<0?"共"+group.items.size()+"集":(at+1)+"/"+group.items.size(),13,muted);
        row.addView(collectionIndex,lin(W,M));
        row.addView(icon(a,"next",muted,14),lin(dp(19),M));
        click(row,this::collectionMenu);info.addView(row,marg(M,dp(40),dp(12),dp(3),dp(12),dp(6)));
    }
    void collectionMenu(){
        if(current()&&clip.collection!=null)collectionPanel=new CollectionPanel(this,clip.collection);
    }
    private void closeItemPanels(){
        if(chapterPanel!=null)chapterPanel.close();
        if(cachePanel!=null){cachePanel.close();cachePanel=null;}
    }
    private void dismissPanels(){
        closeItemPanels();
        if(picker!=null)picker.close();
        if(collectionPanel!=null){collectionPanel.close();collectionPanel=null;}
    }
    void drawParts(){
        if(playlist==null)return;
        playlist.removeAllViews();
        for(int i=0;i<clip.episodes.size();i++){
            boolean on=i==clip.page-1;int index=i;
            TextView t=multi(text(a,(on?"▸ ":"")+clip.episodes.get(i).name,12.4f,on?PINK:ink),2);
            if(on)strong(t);t.setBackground(round(pale,5));pad(t,12,0,12,0);
            click(t,()->part(index));playlist.addView(t,marg(ux(240),M,0,0,ux(15),0));
        }
        HorizontalScrollView target=episodes;
        target.post(()->{if(episodes==target)target.smoothScrollTo(ux(255)*(clip.page-1),0);});
    }
    private boolean useQueue(){return queue!=null&&queue.canChoose();}
    boolean castSequence(){
        return useQueue()?(queue.collection!=null||queue.series()&&!queue.trailer()):clip.episodes.size()>1;
    }
    boolean canChoose(){return !"live".equals(clip.kind)&&(useQueue()||clip.episodes.size()>1);}
    boolean hasNext(){return useQueue()?queue.hasNext():clip.page<clip.episodes.size();}
    boolean hasPrevious(){return useQueue()?queue.hasPrevious():clip.page>1;}
    void firstItem(){
        if(useQueue())queue.jump(this,0);else part(0);
    }
    void step(int delta){
        if(useQueue())queue.jump(this,queue.index()+delta);
        else part(clip.page-1+delta);
    }
    void listMenu(){
        if(!useQueue()){allParts();return;}
        if(picker!=null)picker.open();
        else if(queue.collection!=null&&clip.collection!=null)collectionMenu();
        else queue.menu(this);
    }
    private void queueStrip(){
        LinearLayout row=row(a);pad(row,12,0,7,0);
        row.setBackground(round(pale,5));
        row.addView(icon(a,"menu",PINK,17),lin(ux(42),M));
        String text=queue.title()+"  "+(queue.index()+1)+" / "+queue.count();
        row.addView(strong(text(a,text,13.3f,ink)),weight(0,M));
        if(hasPrevious())row.addView(button(a,"prev",sub,17,queue.series()?"上一集":"上一条",()->step(-1)),lin(ux(65),M));
        if(hasNext())row.addView(button(a,"skipNext",sub,17,queue.series()?"下一集":"下一条",()->step(1)),lin(ux(65),M));
        row.addView(icon(a,"next",muted,14),lin(ux(33),M));
        click(row,this::listMenu);info.addView(row,marg(M,ux(78),ux(23),ux(5),ux(23),ux(9)));
    }
    void part(int index){
        if(index<0||index>=clip.episodes.size()||pageGone())return;
        if(index==clip.page-1)return;
        player.checkpoint(false);player.casting.beginItem();
        clip.select(index);clip.recorded=0;clip.explicitPage=true;drawParts();
        player.auto=!player.casting.changingItem();player.open();
        if(!player.casting.changingItem())player.note("第 "+(index+1)+" 集");
        viewers();
    }
    private void viewers(){
        long cid=clip.cid;String bv=clip.bv;online.setText("");
        if(cid>0)request(()->Bili.online(bv,cid),v->{if(clip.cid==cid&&bv.equals(clip.bv))online.setText(v);},s->{});
    }
    private boolean pageGone(){return ended||!current();}
    void allParts(){
        String[] parts=new String[clip.episodes.size()];
        for(int n=0;n<parts.length;n++){
            String name=clip.episodes.get(n).name.trim();
            parts[n]=name.matches("^(?:第\\s*)?0*"+(n+1)+"(?:[\\s.、_：:集-].*)?$")?name:(n+1)+"   "+name;
        }
        Panels.options(a,"选集  "+clip.page+"/"+parts.length,parts,clip.page-1,this::part);
    }
    // Keep the related feed and its cover images off the network until playback is ready
    // or has failed. A retry, seek or rebuffer must not fetch the feed again.
    void playbackSettled(){
        if(!recommendationsPending||ended)return;
        recommendationsPending=false;
        recommend();
    }
    private void recommend(){
        String bv=clip.bv;int token=detailGeneration;
        if(related.getChildCount()==0){
            View progress=busy(a);progress.setVisibility(INVISIBLE);related.addView(progress,lin(M,dp(77)));
            progress.postDelayed(()->progress.setVisibility(VISIBLE),450);
        }
        recommendJob=request(()->Bili.related(bv),items->{
            if(token!=detailGeneration||!bv.equals(clip.bv)||clip.episodeId>0)return;
            related.removeAllViews();Cards.batch(a,related,items,Cards.RELATED,"",0);
        },s->{
            if(token!=detailGeneration||!bv.equals(clip.bv)||clip.episodeId>0)return;
            related.removeAllViews();TextView t=label(a,"相关视频暂时无法加载，点击重试",13,muted);
            click(t,this::recommend);related.addView(t,lin(M,dp(57)));
        });
    }
    @Override void accountChanged(){
        if(!ended&&livePanel!=null&&viewer!=Session.active){
            viewer=Session.active;livePanel.accountChanged();return;
        }
        if(!ended&&clip.offlineVideo()&&viewer!=Session.active){
            viewer=Session.active;player.reloadOfflineDanmaku();return;
        }
        if(ended||plain||viewer==Session.active)return;
        dismissPanels();
        viewer=Session.active;
        comments.accountChanged();
        if(clip.episodeId>0){
            // Neither an old account's queue nor its resume point may be used for the new viewer.
            if(!changingEpisode&&detailed)player.auto=player.keepPlaying&&!player.finished;
            changingEpisode=true;
            player.closeOptions();player.casting.reset();player.play(false);
            player.stopPending();player.generation++;player.engine.stop();player.engine.clearMediaItems();
            player.chrome.setVisibility(GONE);
            queue=null;clip.position=0;clip.recorded=0;
            details();return;
        }
        if(queue!=null&&!queue.account.equals(lib.user))queue=null;
        bindCollection();
        if(!detailed){details();return;}
        player.checkpoint(false);
        Clip saved=lib.yes("resume")?lib.get(Library.HISTORY,clip):null;
        boolean same=saved!=null&&saved.cid==clip.cid;
        clip.position=same?HistoryRules.resume(saved.position,clip.duration):0;
        clip.recorded=same?saved.recorded:0;
        player.auto=player.keepPlaying&&!player.finished;
        drawInfo();player.open();
    }
    @Override boolean back(){
        if(chapterPanel!=null){chapterPanel.close();return true;}
        if(player.locked){player.locked=false;player.chrome.refresh();player.chrome.show(true);return true;}
        if(player.full){player.fullscreen(false);return true;}
        return comments!=null&&comments.closeThread();
    }
    void visitBroadcast(Clip room){
        if(current()&&room.mid==clip.mid)visitVideo(room);
    }
    void visitVideo(Clip next){
        // Only the immediate parent needs a warm decoder for the back transition.
        int parent=a.pages.size()-2;
        if(parent>=0&&a.pages.get(parent) instanceof VideoPage older)older.player.park();
        // Remember playback intent before the next player takes audio focus.
        resumeAfterVideo=player.engine.getPlayWhenReady()&&!player.finished&&!player.casting.active()
            ?player.transportRevision:-1;
        a.push(new VideoPage(a,next));
    }
    @Override void onForeground(){
        if(resumeAfterVideo==player.transportRevision&&viewer==Session.active&&!player.finished&&!player.casting.active())
            player.keepPlaying=true;
        resumeAfterVideo=-1;
        a.systemBars(player.full,true);if(!changingEpisode)player.resume();
        if(livePanel!=null)livePanel.resume();
    }
    @Override void onBackground(){openWhenReady=false;if(livePanel!=null)livePanel.pause();player.suspend();}
    void closeForSlide(){dismissPanels();if(livePanel!=null)livePanel.close();super.close();player.retire();}
    @Override void close(){closeForSlide();player.release();}
}
