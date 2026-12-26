package dev.qingying.viewer;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.function.Predicate;

/** Runs synchronously on the lab's paused local queue before the fullscreen exit check. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlayerMenuLab {
    private final Lab lab;
    private NativePlayer p;
    private View body;
    private Dialog root;
    PlayerMenuLab(Lab lab){this.lab=lab;}
    private void check(boolean ok,String what){lab.check(ok,"Player menu: "+what);}

    private static View find(View root,Predicate<View> matches){
        if(matches.test(root))return root;
        if(root instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            View result=find(group.getChildAt(i),matches);
            if(result!=null)return result;
        }
        return null;
    }
    private static View label(View root,String text){
        return find(root,v->v instanceof TextView t&&text.contentEquals(t.getText()));
    }
    private View entry(String name){
        View v=label(body,name);
        check(v!=null,"missing "+name);return v;
    }
    private void tap(String name){
        View v=entry(name);
        while(v!=body&&!v.isClickable())v=(View)v.getParent();
        check(v!=body&&v.isEnabled()&&v.performClick(),"cannot tap "+name);
    }
    private void toggle(String name,boolean expected){
        View sw=find(body,v->v instanceof Switch&&android.text.TextUtils.equals(name,v.getContentDescription()));
        check(sw!=null&&((Switch)sw).isChecked()==expected,"switch state "+name);
    }
    private void layout(VideoPage page){
        boolean side=Panels.landscapePlayer(p.a);
        check(!side||!p.chrome.showing,"side panel did not hide playback controls");
        check(p.options.sheet.getChildCount()==(side?1:2),"side sheet or bottom sheet handle");
        for(String title:new String[]{"播放信息","设置","倍速","自动连播","循环播放","后台听视频",
                "镜像翻转","画面尺寸","定时关闭",page.queue.title()})entry(title);
        for(String title:new String[]{"静音","画质","直播画质","弹幕设置","字幕","投屏","收藏","稍后再看","分享","复制链接"})
            check(label(body,title)==null,"unexpected local action "+title);
        boolean pip=p.a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        check((label(body,"小窗播放")!=null)==pip,"device-specific PiP entry");
        check((find(body,v->android.text.TextUtils.equals("关闭",v.getContentDescription()))!=null)==side,"side close button");
    }
    private void choices(){
        for(String name:new String[]{"0.5","0.75","1.0","1.25","1.5","2.0"}){
            tap(name);float rate=Float.parseFloat(name);
            check(p.rate==rate&&p.engine.getPlaybackParameters().speed==rate&&entry(name).isSelected(),"speed "+name);
        }
        String[] sizes={"适应","填满","拉伸","16:9","4:3"};
        for(int i=0;i<sizes.length;i++){
            tap(sizes[i]);
            check(p.scaleMode==i&&p.lib.p.getInt("fit",-1)==i&&entry(sizes[i]).isSelected(),"size "+sizes[i]);
        }
        tap("列表循环");toggle("自动连播",true);
        check(p.repeat()==PlaySequence.LIST&&entry("列表循环").isSelected(),"list repeat");
        tap("自动连播");toggle("自动连播",false);
        check(!p.lib.yes("autoNext")&&p.repeat()==PlaySequence.NONE&&entry("不循环").isSelected(),
            "turning off auto-next should clear list repeat");
        tap("单集循环");toggle("自动连播",false);
        check(p.repeat()==PlaySequence.SINGLE&&entry("单集循环").isSelected(),"single repeat without auto-next");
        tap("列表循环");toggle("自动连播",true);
        check(p.repeat()==PlaySequence.LIST&&p.lib.yes("autoNext"),"list repeat should enable auto-next");
        tap("不循环");toggle("自动连播",true);
        check(p.repeat()==PlaySequence.NONE&&entry("不循环").isSelected(),"no repeat with auto-next");
        if(p.backgroundEnabled())tap("后台听视频");
        p.lib.option("autoPip",true);
        for(boolean on:new boolean[]{true,false}){
            tap("后台听视频");toggle("后台听视频",on);
            check(p.backgroundEnabled()==on&&p.chrome.listen.isSelected()==on&&!p.listening&&!p.lib.yes("autoPip"),
                "background listening, PiP exclusion and toolbar state");
        }
        for(int i=0;i<2;i++){
            boolean expected=!p.flipped;
            tap("镜像翻转");toggle("镜像翻转",expected);
            check(p.flipped==expected&&p.output.getScaleX()==(expected?-1f:1f)&&p.chrome.getScaleX()==1f,
                "mirror video only");
        }
    }
    private void deadline(long start,int minutes){
        long base=p.sequence.until-minutes*60000L;
        check(start<=base&&base<=SystemClock.elapsedRealtime(),"timer length "+minutes);
    }
    private static View decor(Dialog d){return d.getWindow().getDecorView();}
    private void active(Dialog d,String title){
        check(p.options!=null&&p.options.currentPanel()==d&&d.isShowing()&&decor(d).getVisibility()==View.VISIBLE,
            "inactive "+title);
        if(d!=root)check(decor(root).getVisibility()!=View.VISIBLE,"parent visible under "+title);
    }
    private Dialog child(String title){
        check(p.options!=null,"lost parent opening "+title);
        Dialog page=p.options.currentPanel();
        check(page!=root&&label(decor(page),title)!=null,"missing "+title);
        active(page,title);
        return page;
    }
    private ListView list(Dialog d){
        View v=find(decor(d),item->item instanceof ListView);
        check(v!=null,"missing choices");return (ListView)v;
    }
    private void pick(ListView list,int index){
        check(list.performItemClick(list.getAdapter().getView(index,null,list),index,list.getItemIdAtPosition(index)),
            "select row "+index);
    }
    private void navigation(){
        // This lab runs before the first traversal. Size the real scroller to force a nonzero offset.
        ScrollView scroller=(ScrollView)body.getParent();
        int width=Ui.dp(300),height=Ui.dp(135);
        scroller.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        scroller.layout(0,0,width,height);
        scroller.scrollTo(0,Ui.dp(60));int before=scroller.getScrollY();
        check(before>0,"need a scrolled parent");
        tap("倍速");
        Dialog speed=child("播放倍速");ListView rates=list(speed);
        int index=-1;
        for(int i=0;i<rates.getCount();i++)if("1.25×".equals(rates.getItemAtPosition(i)))index=i;
        check(index>=0,"1.25x missing");pick(rates,index);
        active(root,"speed selection");
        check(!speed.isShowing()&&p.rate==1.25f&&entry("1.25").isSelected(),"speed state on return");
        check(scroller.getScrollY()==before,"scroll lost after selection");
        tap("倍速");Dialog again=child("播放倍速");
        again.onBackPressed();active(root,"back from speed");
        check(p.rate==1.25f&&scroller.getScrollY()==before,"back changed speed or scroll");
        tap("播放信息");Dialog details=child("播放信息");
        View done=label(decor(details),"关闭");
        check(done!=null&&done.performClick(),"close playback info");
        active(root,"close info");
        check(scroller.getScrollY()==before,"scroll lost after non-list child");
    }
    private void timer(){
        p.timer(-1);tap("1.0");
        check(p.sequence.until==PlaySequence.END_OF_ITEM&&label(body,"本集结束")!=null,"end-of-item timer label");
        long start=SystemClock.elapsedRealtime();p.timer(15);deadline(start,15);
        p.timer(0);check(p.sequence.until==0&&"未开启".equals(p.timerLeft()),"cancel timer");
        tap("定时关闭");
        Dialog timer=child("定时关闭");
        ListView list=list(timer);
        String[] items={"不开启","本集结束后","15 分钟","30 分钟","60 分钟","自定义"};
        check(list!=null&&list.getCount()==items.length,"timer choices");
        for(int i=0;i<items.length;i++)check(items[i].equals(list.getItemAtPosition(i)),"timer choice "+i);
        int index=items.length-1;
        pick(list,index);
        Dialog cancelled=child("自定义时长");
        check(decor(timer).getVisibility()!=View.VISIBLE,"timer visible behind custom picker");
        cancelled.onBackPressed();active(timer,"back from picker");
        check(p.sequence.until==0&&list(timer)==list,"cancel changed timer or rebuilt list");
        pick(list,index);
        Dialog picker=child("自定义时长");
        View custom=decor(picker);
        NumberPicker hours=(NumberPicker)find(custom,v->v instanceof NumberPicker n&&n.getMaxValue()==11);
        NumberPicker minutes=(NumberPicker)find(custom,v->v instanceof NumberPicker n&&n.getMaxValue()==59);
        check(hours!=null&&minutes!=null&&hours.getValue()==0&&minutes.getValue()==30,"custom timer pickers");
        hours.setValue(1);minutes.setValue(37);start=SystemClock.elapsedRealtime();
        View ok=label(custom,"确定");
        check(ok!=null&&ok.performClick(),"confirm custom timer");deadline(start,97);
        active(timer,"custom selection");
        check(!picker.isShowing()&&list(timer)==list&&list.getItemAtPosition(0).toString().startsWith("取消定时"),
            "timer label not refreshed");
        timer.onBackPressed();active(root,"back from timer");
        deadline(start,97);
        tap("定时关闭");pick(list(child("定时关闭")),0);
        active(root,"cancel timer");
        check(p.sequence.until==0,"cancel timer from reopened menu");
        tap("定时关闭");pick(list(child("定时关闭")),1);
        active(root,"end-of-item selection");
        check(p.sequence.until==PlaySequence.END_OF_ITEM&&label(body,"本集结束")!=null,"parent timer not refreshed");
    }
    private void closeStack(){
        tap("定时关闭");Dialog timer=child("定时关闭");
        pick(list(timer),5);Dialog custom=child("自定义时长");
        p.closeOptions();
        check(p.options==null&&!root.isShowing()&&!timer.isShowing()&&!custom.isShowing(),"parent teardown reopened a child");
    }
    private void adjust(Dialog dm,String key,int value){
        android.widget.SeekBar slider=decor(dm).findViewWithTag(key);
        check(slider!=null,"missing slider "+key);
        slider.setProgress(value);
        check(slider.getProgress()==value&&p.lib.p.getInt(key,-1)==value,"danmaku value "+key);
        active(dm,"continuous danmaku settings");
    }
    // Only substitute menu flags on the paused fixture. Never open an online source or room.
    private void danmaku(boolean live){
        boolean local=p.local,previous=p.live;
        try{
            p.local=false;p.live=live;
            p.lib.p.edit().putInt("dmFont",80).putInt("dmOpacity",37).putInt("dmArea",3).putInt("dmRate5",2).apply();
            p.more();check(p.options!=null,"open simulated online menu");
            body=p.options.body;root=p.options.currentPanel();
            entry(live?"直播画质":"画质");
            check((label(body,"字幕")!=null)==!live,"subtitle entry on wrong media type");
            tap("弹幕设置");Dialog dm=child("弹幕设置");
            check((label(decor(dm),"弹幕显示昵称")!=null)==live
                &&(label(decor(dm),"避免遮挡字幕")!=null)==!live,"wrong danmaku switches");
            adjust(dm,"dmFont",130);adjust(dm,"dmOpacity",50);
            adjust(dm,"dmArea",1);adjust(dm,"dmRate5",3);
            View back=find(decor(dm),v->android.text.TextUtils.equals("返回",v.getContentDescription()));
            check(back!=null&&back.performClick(),"danmaku panel back");
            active(root,"back from danmaku");
        }finally{
            p.closeOptions();p.local=local;p.live=previous;
        }
    }
    private SharedPreferences.Editor restorePreferences(){
        SharedPreferences prefs=p.lib.p;
        SharedPreferences.Editor before=prefs.edit();
        for(String key:new String[]{"dmFont","dmOpacity","dmArea","dmRate5"}){
            if(prefs.contains(key))before.putInt(key,prefs.getInt(key,0));else before.remove(key);
        }
        for(String key:new String[]{"speed","fit","autoNext","loop","repeatMode","backgroundAudio","autoPip"}){
            if(!prefs.contains(key))before.remove(key);
            else if(key.equals("speed"))before.putFloat(key,prefs.getFloat(key,1));
            else if(key.equals("fit")||key.equals("repeatMode"))before.putInt(key,prefs.getInt(key,0));
            else before.putBoolean(key,prefs.getBoolean(key,false));
        }
        return before;
    }
    void verify(VideoPage page){
        p=page.player;
        check(page.current()&&page.queue!=null&&page.hasNext()&&p.local&&p.full&&!p.engine.getPlayWhenReady()
            &&p.options==null&&p.sequence.until==0,"expected paused local queue with no timers");
        long position=p.engine.getCurrentPosition();
        int quality=p.selected,scale=p.scaleMode;
        float rate=p.rate,volume=p.engine.getVolume();
        boolean mirror=p.flipped,background=p.backgroundEnabled(),showing=p.chrome.showing;
        SharedPreferences.Editor restore=restorePreferences();
        try{
            DanmakuRenderLab.verify(p);
            danmaku(false);danmaku(true);
            check(p.chrome.more.performClick()&&p.options!=null,"open from toolbar");
            body=p.options.body;root=p.options.currentPanel();
            layout(page);choices();navigation();timer();closeStack();
        }finally{
            p.closeOptions();
            if(p.sequence.until!=0)p.timer(0);
            if(p.rate!=rate)p.setRate(rate);
            if(p.scaleMode!=scale)p.setScale(scale);
            if(p.flipped!=mirror)p.flip();
            if(p.backgroundEnabled()!=background)p.backgroundEnabled(background);
            restore.apply();
            p.chrome.refresh();p.chrome.show(showing);p.chrome.toast.setVisibility(View.GONE);
        }
        check(page.current()&&p.full&&!p.engine.getPlayWhenReady()&&p.engine.getCurrentPosition()==position,
            "menu changed paused position or fullscreen state");
        check(p.selected==quality&&p.engine.getVolume()==volume&&p.rate==rate&&p.scaleMode==scale
            &&p.flipped==mirror&&p.backgroundEnabled()==background&&p.sequence.until==0,"playback state not restored");
    }
}
