package dev.qingying.viewer;

import android.app.Dialog;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.os.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Player controls that stay open for related changes. Each row acts on the current player. */
final class PlayerOptions {
    private final NativePlayer p;
    private final MainActivity a;
    private final boolean side,night,small,pip;
    private final int tone,hint,rule,swatch,panelWidth,item;
    private final Dialog dialog;
    final LinearLayout sheet,body;
    private final ScrollView scroll;
    private final Deque<Panels.PlayerDialog> pages=new ArrayDeque<>();
    private boolean opening,closed;
    private int savedScroll;
    private final List<Runnable> updates=new ArrayList<>();
    private LinearLayout group;
    private TextView timer;
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(closed||p.options!=PlayerOptions.this||!currentPanel().isShowing())return;
            if(!p.owner.current()||side!=Panels.landscapePlayer(a)){close();return;}
            if(pages.isEmpty())refresh();
            sheet.postDelayed(this,1000);
        }
    };
    PlayerOptions(NativePlayer player){
        p=player;a=p.a;side=Panels.landscapePlayer(a);night=side||dark||p.full;
        DisplayMetrics m=a.getResources().getDisplayMetrics();
        int width=side?Math.min(dp(346),Math.max(dp(298),Math.round(m.widthPixels*.405f))):dp(520);
        panelWidth=Math.min(width,side?Math.round(m.widthPixels*.56f):m.widthPixels);
        small=panelWidth<dp(342)||a.getResources().getConfiguration().fontScale>1.16f;
        pip=a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        item=dp(side?46:51);
        tone=night?0xfff7f8fb:ink;
        hint=night?0xffc0c2ca:sub;
        rule=night?0x20ffffff:0xffe7e9ec;
        swatch=night?0x20ffffff:0xfff3f4f6;
        dialog=Panels.dialog(a,!side);
        sheet=col(a);sheet.setContentDescription("播放选项");
        sheet.setBackground(round(side?0xf016171c:night?0xff191a20:0xfff6f7f8,side?0:14));
        if(!side){
            View grip=space(a);grip.setBackground(round(night?0xff666870:0xffc9ccd0,3));
            LinearLayout.LayoutParams bar=marg(dp(30),dp(3),0,dp(8),0,dp(8));bar.gravity=CENTER_HORIZONTAL;
            sheet.addView(grip,bar);
        }
        scroll=scroll(a);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        body=col(a);scroll.addView(body);
        sheet.addView(scroll,weight(M,0));
        dialog.setOnDismissListener(d->finished());
        construct();
    }
    void show(){
        if(!p.owner.current())return;
        p.removeCallbacks(p.dismiss);
        if(side){
            p.chrome.show(false);
            sheet.setOnApplyWindowInsetsListener((v,in)->{
                int r=0,b=0,t=0;
                if(Build.VERSION.SDK_INT>=30){
                    android.graphics.Insets cut=in.getInsets(WindowInsets.Type.displayCutout()|WindowInsets.Type.mandatorySystemGestures());
                    r=cut.right;t=cut.top;b=cut.bottom;
                }else if(Build.VERSION.SDK_INT>=28&&in.getDisplayCutout()!=null)r=in.getDisplayCutout().getSafeInsetRight();
                v.setPadding(0,t,r,Math.max(0,b-dp(4)));return in;
            });
            Panels.side(a,dialog,sheet,panelWidth,.09f);
        }else{
            DisplayMetrics m=a.getResources().getDisplayMetrics();
            int[] point={0,0};p.getLocationOnScreen(point);
            int maxHeight=p.full?Math.round(m.heightPixels*.71f):m.heightPixels-point[1]-p.getHeight()-a.bottom;
            int limit=Math.min(Math.round(m.heightPixels*.85f),Math.max(dp(235),maxHeight));
            body.measure(View.MeasureSpec.makeMeasureSpec(panelWidth,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            int height=Math.min(limit,body.getMeasuredHeight()+dp(19));
            dialog.getWindow().setDimAmount(.33f);
            Panels.show(dialog,sheet,panelWidth,height);
        }
        tick.run();
    }
    /** A child scope lasts only while a settings callback is building its dialog. */
    static PlayerOptions openingPanel(MainActivity a){
        if(!(a.current() instanceof VideoPage video)||video.player==null)return null;
        PlayerOptions menu=video.player.options;
        return menu!=null&&menu.opening&&!menu.closed?menu:null;
    }
    Dialog currentPanel(){return pages.isEmpty()?dialog:pages.peekLast();}
    private void finished(){
        closed=true;sheet.removeCallbacks(tick);
        // Android posts the dismiss listener. A new panel may already own the player by then.
        if(p.options!=this)return;
        p.options=null;
        if(p.owner.current()&&!p.inPip){
            if(side&&!p.engine.isPlaying())p.chrome.show(true);
            p.showForMoment();
        }
    }
    void close(){
        if(closed)return;
        closed=true;
        while(!pages.isEmpty())pages.removeLast().dismiss();
        dialog.dismiss();finished();
    }
    private void child(Runnable action){
        if(closed||!currentPanel().isShowing()||!p.owner.current())return;
        boolean before=opening;opening=true;
        try{action.run();}finally{opening=before;}
    }
    void push(Panels.PlayerDialog page){
        if(closed||p.options!=this||!p.owner.current()){page.dismiss();return;}
        if(pages.isEmpty())savedScroll=scroll.getScrollY();
        currentPanel().hide();
        pages.addLast(page);
    }
    void pop(Panels.PlayerDialog page){
        boolean top=pages.peekLast()==page;
        if(!pages.remove(page)||!top||closed)return;
        if(p.options!=this||!p.owner.current()||p.inPip||a.isFinishing()||a.isDestroyed()
                ||side!=Panels.landscapePlayer(a)){close();return;}
        if(pages.isEmpty()){
            refresh();dialog.show();scroll.scrollTo(0,savedScroll);
        }else{
            Panels.PlayerDialog parent=pages.peekLast();
            parent.refresh();parent.show();
        }
    }
    void choose(Panels.PlayerDialog page,Runnable action){
        if(closed||currentPanel()!=page||!page.isShowing()||!p.owner.current())return;
        child(action);
        // A row opening another level keeps its own dialog and scroll position.
        if(currentPanel()==page)page.dismiss();
    }
    private void act(Runnable action){
        if(closed||!pages.isEmpty()||!dialog.isShowing()||!p.owner.current())return;
        close();action.run();
    }
    private void refresh(){for(Runnable r:updates)r.run();}
    private void bind(Runnable r){updates.add(r);r.run();}
    private void touch(View v,Runnable action){
        click(v,()->{
            if(closed||!pages.isEmpty()||!dialog.isShowing()||!p.owner.current())return;
            action.run();
        });
    }
    private TextView fitLabel(String name,float size,int color){
        TextView v=label(a,name,size,color);
        v.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(size),1,TypedValue.COMPLEX_UNIT_SP);
        return v;
    }
    private void quick(LinearLayout parent,String label,String glyph,int bg,Runnable onTap){
        LinearLayout cell=col(a);cell.setGravity(CENTER);cell.setContentDescription(label);
        int size=side?dp(30):dp(43);
        Glyph icon=icon(a,glyph,side||bg!=0?WHITE:hint,side?21:20);
        if(!side)icon.setBackground(round(bg==0?swatch:bg,24));
        cell.addView(icon,lin(size,size));gap(cell,side?2:5);
        cell.addView(fitLabel(label,12,side?tone:sub),lin(M,dp(18)));
        touch(cell,onTap);parent.addView(cell,weight(0,M));
    }
    private void panel(){
        group=col(a);
        if(side){
            if(body.getChildCount()>0)hairline(body,17);
            body.addView(group,lin(M,W));
        }else{
            group.setBackground(round(surfaceColor(),9));cut(group,9);
            body.addView(group,marg(M,W,dp(15),dp(14),dp(15),0));
        }
    }
    private int surfaceColor(){return night?0xff27282f:WHITE;}
    private void hairline(LinearLayout parent,int inset){
        View d=space(a);d.setBackgroundColor(rule);
        parent.addView(d,marg(M,1,dp(inset),0,side?dp(17):0,0));
    }
    private LinearLayout line(){
        if(!side&&group.getChildCount()>0)hairline(group,43);
        LinearLayout line=row(a);group.addView(line,lin(M,item));return line;
    }
    private LinearLayout start(LinearLayout row,String name,String glyph,boolean half){
        LinearLayout r=row(a);pad(r,side?14:small?11:15,0,side?13:small?11:14,0);
        r.addView(icon(a,glyph,tone,18),lin(dp(20),M));
        TextView title=text(a,name,side?13.5f:14.5f,tone);
        title.setAutoSizeTextTypeUniformWithConfiguration(11,side?14:15,1,TypedValue.COMPLEX_UNIT_SP);
        pad(title,small?5:8,0,3,0);
        r.addView(title,weight(0,M));row.addView(r,half?weight(0,M):lin(M,M));return r;
    }
    private TextView route(LinearLayout row,String name,String glyph,String value,boolean half,Runnable cb){
        LinearLayout area=start(row,name,glyph,half);
        TextView right=text(a,value,13,hint);right.setGravity(END|CENTER_VERTICAL);right.setMaxWidth(dp(half?55:160));pad(right,0,0,4,0);
        area.addView(right,lin(W,M));area.addView(icon(a,"next",night?0xff999ba4:muted,13),lin(dp(14),M));
        touch(area,cb);return right;
    }
    private void toggle(LinearLayout row,String name,String glyph,boolean half,java.util.function.BooleanSupplier get,Consumer<Boolean> set){
        LinearLayout area=start(row,name,glyph,half);
        Switch sw=new Switch(a);sw.setShowText(false);sw.setSwitchMinWidth(dp(33));sw.setSwitchPadding(0);
        GradientDrawable track=round(WHITE,11);track.setSize(dp(33),dp(20));
        GradientDrawable thumb=round(WHITE,10);thumb.setSize(dp(16),dp(16));
        sw.setTrackDrawable(track);sw.setThumbDrawable(new InsetDrawable(thumb,dp(2)));
        sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},
            new int[]{PINK,night?0xff575961:0xffdfe2e6}));
        sw.setThumbTintList(ColorStateList.valueOf(WHITE));
        sw.setClickable(false);sw.setFocusable(false);sw.setContentDescription(name);
        area.addView(sw,lin(W,dp(20)));bind(()->sw.setChecked(get.getAsBoolean()));
        touch(area,()->{set.accept(!get.getAsBoolean());refresh();});
    }
    private void choices(String title,String icon,String[] labels,java.util.function.IntSupplier active,Panels.IndexAction set,Runnable all){
        LinearLayout line=line(),head=row(a);
        pad(head,side?13:small?11:15,0,0,0);
        head.addView(icon(a,icon,tone,18),lin(dp(20),M));
        TextView tag=fitLabel(title,side?14:15,tone);tag.setGravity(START|CENTER_VERTICAL);
        pad(tag,small?5:8,0,0,0);head.addView(tag,weight(0,M));
        if(all!=null){
            head.addView(icon(a,"next",hint,11),lin(dp(12),M));
            touch(head,()->child(all));
        }
        line.addView(head,lin(dp((side?43:46)+(title.length()==2?38:62)),M));
        for(int i=0;i<labels.length;i++){
            if(i>0){View border=space(a);border.setBackgroundColor(rule);line.addView(border,lin(1,dp(12)));}
            final int which=i;
            TextView value=fitLabel(labels[i],side?12.5f:13,hint);
            bind(()->{
                boolean on=active.getAsInt()==which;
                value.setSelected(on);value.setTextColor(on?PINK:hint);
            });
            touch(value,()->{set.at(which);refresh();});
            line.addView(value,weight(0,M));
        }
        line.addView(space(a),lin(dp(7),1));
    }
    private void shortcuts(){
        LinearLayout quick=row(a);
        pad(quick,side?5:6,0,side?2:6,0);
        if(!p.local){
            quick(quick,"分享","share",PINK,()->act(()->Panels.share(a,p.item())));
            quick(quick,"复制链接","link",0xff33acde,()->act(()->a.copy(p.item().url())));
            if(!p.live){
                quick(quick,"稍后再看","later",0,()->act(()->Panels.later(a,p.item())));
                quick(quick,"收藏","star",0,()->act(()->Panels.star(a,p.item())));
            }
        }
        if(p.local||p.live||!side)quick(quick,"播放信息","info",0,()->child(p::details));
        if(p.local)quick(quick,"设置","settings",0,()->act(this::settings));
        if(side)quick.addView(button(a,"close",hint,18,"关闭",this::close),lin(dp(39),M));
        body.addView(quick,lin(M,dp(side?66:86)));
    }
    private void settings(){if(p.full)p.fullscreen(false);a.push(new SettingsPage(a,"播放设置"));}
    private void qualityRows(){
        TextView quality=route(line(),p.live?"直播画质":"画质","video",p.currentQuality(),false,()->child(p::quality));
        bind(()->quality.setText(p.currentQuality()));
        if(!p.live)route(line(),"缓存","cache",OfflineCache.status(a,p.item()),false,()->act(p.owner::cacheMenu));
    }
    private void construct(){
        shortcuts();panel();
        if(!p.live){
            float[] speeds={.5f,.75f,1,1.25f,1.5f,2};
            choices("倍速","speed",new String[]{"0.5","0.75","1.0","1.25","1.5","2.0"},
                ()->{for(int i=0;i<speeds.length;i++)if(speeds[i]==p.rate)return i;return -1;},
                i->p.setRate(speeds[i]),p::speed);
        }
        if(!side){
            if(!p.local)qualityRows();
            if(pip)route(line(),"小窗播放","window","",false,()->act(p::pip));
            panel();
        }
        boolean half=side&&panelWidth>=dp(296)&&a.getResources().getConfiguration().fontScale<1.3f;
        LinearLayout first=line();
        if(!p.live)toggle(first,"自动连播","skipNext",half,()->p.lib.yes("autoNext"),on->{
            if(!on&&p.repeat()==PlaySequence.LIST)p.repeat(PlaySequence.NONE);
            p.lib.option("autoNext",on);
        });
        if(!p.live){
            if(p.item().episodeId>0&&!"预告".equals(p.item().zone)){
                choices("片头","skipNext",EpisodeSkips.MODES,()->EpisodeSkips.mode(p.lib,EpisodeSkips.OPEN),
                    i->p.lib.p.edit().putInt(EpisodeSkips.OPEN,i).apply(),null);
                choices("片尾","skipNext",EpisodeSkips.MODES,()->EpisodeSkips.mode(p.lib,EpisodeSkips.END),
                    i->p.lib.p.edit().putInt(EpisodeSkips.END,i).apply(),null);
            }
            boolean list=p.owner.hasNext()||p.owner.hasPrevious();
            String[] options=list?new String[]{"单集循环","列表循环","不循环"}:new String[]{"单集循环","不循环"};
            choices("循环播放","repeat",options,()->p.repeat()==PlaySequence.NONE?options.length-1:p.repeat()-1,
                i->p.repeat(i==options.length-1?PlaySequence.NONE:i+1),null);
        }
        toggle(half||p.live?first:line(),"后台听视频","headset",half&&!p.live,p::backgroundEnabled,p::backgroundEnabled);
        LinearLayout pair=line();
        toggle(pair,"镜像翻转","mirror",half&&!p.live,()->p.flipped,on->p.flip());
        choices("画面尺寸","ratio",new String[]{"适应","填满","拉伸","16:9","4:3"},()->p.scaleMode,p::setScale,null);
        if(!p.live){
            timer=route(half?pair:line(),"定时关闭","timer",p.timerLeft(),half,()->child(this::timerDialog));
            bind(()->{timer.setText(half&&p.sequence.until==0?"":p.timerLeft());timer.setTextColor(p.sequence.until==0?hint:PINK);});
        }
        if(p.canDanmaku()){
            LinearLayout extras=line();
            TextView dm=route(extras,"弹幕设置","dm","",half&&!p.live&&!p.local,()->child(()->p.barrage.settings(p)));
            if(!half||p.live||p.local)bind(()->dm.setText(p.comments?"已开启":"已关闭"));
            if(!p.live&&!p.local){
                TextView subtitle=route(half?extras:line(),"字幕","cc","",half,()->child(p.captions::menu));
                bind(()->subtitle.setText(p.captions.status()));
            }
        }
        panel();
        if(side&&!p.local)qualityRows();
        if(!p.local&&!p.live&&p.media!=null&&p.media.audios.size()>1){
            TextView audio=route(line(),"音质","levels","",false,()->child(p::audioMenu));
            bind(()->audio.setText(p.media!=null&&p.audio>=0&&p.audio<p.media.audios.size()
                ?Math.round(p.media.audios.get(p.audio).bps/1000f)+" kbps":""));
        }
        VideoQueue queue=p.owner.queue;
        if(queue!=null&&queue.canChoose())
            route(line(),queue.title(),"sort",(queue.currentEpisode()+1)+" / "+queue.episodeCount(),false,()->act(p.owner::listMenu));
        if(p.item().collection!=null&&(queue==null||queue.collection==null))
            route(line(),"合集","sort",p.item().collection.title,false,()->act(p.owner::collectionMenu));
        if(!p.local&&!p.live&&p.item().episodes.size()>1)
            route(line(),queue==null?"选集":"视频分集","menu",p.item().page+" / "+p.item().episodes.size(),false,()->act(p.owner::allParts));
        if(side&&pip)route(line(),"小窗播放","window","",false,()->act(p::pip));
        if(!p.local)route(line(),"投屏","castTV","",false,()->act(p.casting::show));
        if(side&&!p.local&&!p.live)route(line(),"播放信息","info","",false,()->child(p::details));
        if(!p.local)route(line(),"更多播放设置","settings","",false,()->act(this::settings));
        gap(body,side?14:20);
    }
    private void timerDialog(){
        int[] modes={0,-1,15,30,60};
        String[] labels={"不开启","本集结束后","15 分钟","30 分钟","60 分钟","自定义"};
        Panels.options(a,"定时关闭",labels,()->{
            labels[0]=p.sequence.until>0?"取消定时  ·  剩余 "+p.timerLeft():"不开启";
            return p.sequence.until<=0?(p.sequence.until==0?0:1):-1;
        },i->{
            if(!p.owner.current())return;
            if(i<modes.length){p.timer(modes[i]);return;}
            customTimer();
        });
    }
    private void customTimer(){
        Dialog d=Panels.dialog(a,!side);LinearLayout box=col(a);box.setBackground(round(surfaceColor(),side?0:14));
        box.addView(strong(label(a,"自定义时长",16,tone)),lin(M,dp(49)));
        LinearLayout value=row(a);value.setGravity(CENTER);
        NumberPicker hour=picker(d,11,0),minute=picker(d,59,30);
        value.addView(hour,lin(dp(78),M));value.addView(text(a,"小时",14,tone),lin(W,M));
        value.addView(minute,lin(dp(78),M));value.addView(text(a,"分钟",14,tone),lin(W,M));
        box.addView(value,side?weight(M,0):lin(M,dp(151)));
        LinearLayout controls=row(a);
        TextView cancel=label(a,"取消",15,hint),ok=strong(label(a,"确定",15,PINK));
        click(cancel,d::dismiss);click(ok,()->{
            int minutes=hour.getValue()*60+minute.getValue();
            if(minutes==0){toast(a,"请选择至少 1 分钟");return;}
            if(p.owner.current())p.timer(minutes);d.dismiss();
        });controls.addView(cancel,weight(0,M));controls.addView(ok,weight(0,M));
        box.addView(controls,lin(M,dp(52)));
        if(side)Panels.side(a,d,box,panelWidth,.12f);
        else Panels.show(d,box,panelWidth,W);
    }
    private NumberPicker picker(Dialog d,int max,int current){
        android.content.Context c=night?new ContextThemeWrapper(a,android.R.style.Theme_Material):d.getContext();
        NumberPicker n=new NumberPicker(c);n.setMinValue(0);n.setMaxValue(max);n.setValue(current);
        n.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);n.setWrapSelectorWheel(true);return n;
    }
}
