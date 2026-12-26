package dev.qingying.viewer;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.concurrent.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Only an explicit device selection may send a media address to a receiver. */
final class CastController {
    private final NativePlayer p;
    private final MainActivity a;
    private final ExecutorService commands=Executors.newSingleThreadExecutor();
    private CastSearch discovery;
    private Future<?> lookup,loading;
    private Renderer device,pending;
    private Renderer.Control control;
    private CastSource source;
    private Session account;
    private Clip castingClip;
    private int revision;
    private volatile int connection;
    private boolean busy,paused,dragging,probing,released;
    private long lastSaved;
    private int remoteTime,misses;
    private Progress progress;
    private Dialog dialog;
    private boolean side;
    private LinearLayout layout,list,overlay;
    private ProgressBar spinning;
    private TextView hint,position,transport;
    private SeekBar seek;
    private final Runnable ticker=this::poll;
    CastController(NativePlayer player){p=player;a=player.a;}
    boolean active(){return device!=null;}
    private int color(){return side?WHITE:ink;}
    private int mutedColor(){return side?0xffbfc1c7:sub;}
    private boolean current(int token){return revision==token&&p.owner.current()&&dialog!=null&&dialog.isShowing();}
    void show(){
        if(released||!p.owner.current()||p.inPip||a.isFinishing()||a.isDestroyed()||dialog!=null)return;
        side=Panels.landscapePlayer(a);
        Dialog window=Panels.dialog(a,!side);dialog=window;
        layout=side?col(a):Panels.sheet(a);if(side)layout.setBackgroundColor(0xf21b1c22);
        LinearLayout top=row(a);pad(top,17,0,4,0);
        top.addView(strong(text(a,active()?"投屏控制":"投屏",16,color())),weight(0,M));
        if(!active()&&supported())top.addView(button(a,"refresh",color(),18,"重新搜索",this::search),lin(dp(44),M));
        top.addView(button(a,"close",color(),18,"关闭",window::dismiss),lin(dp(44),M));
        layout.addView(top,lin(M,dp(48)));
        spinning=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        spinning.setIndeterminate(true);spinning.setIndeterminateTintList(ColorStateList.valueOf(PINK));
        spinning.setVisibility(View.INVISIBLE);layout.addView(spinning,lin(M,dp(3)));
        ScrollView sc=scroll(a);list=col(a);pad(list,16,3,16,9);sc.addView(list);
        layout.addView(sc,weight(M,0));
        hint=multi(text(a,"",13,mutedColor()),4);pad(hint,0,7,0,8);
        window.setOnDismissListener(d->{if(dialog==window)detachDialog();});
        if(side)Panels.side(a,window,layout,false);
        else Panels.show(window,layout,Math.min(a.getResources().getDisplayMetrics().widthPixels,dp(495)),
            Math.min(dp(366),Math.round(a.getResources().getDisplayMetrics().heightPixels*.65f)));
        if(active()){remoteUi();return;}
        TextView system=label(a,"使用系统投屏",14,side?WHITE:link);
        click(system,()->{
            window.dismiss();
            try{a.startActivity(new Intent(Settings.ACTION_CAST_SETTINGS));}
            catch(RuntimeException unavailable){
                try{a.startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));}
                catch(RuntimeException noSettings){toast(a,"系统没有提供投屏入口");}
            }
        });
        layout.addView(system,lin(M,dp(47)));
        if(!supported()){
            list.addView(hint,lin(M,W));
            hint.setText(p.local||p.live?"本机视频和直播可使用系统投屏。":
                p.item().noCast?"当前内容未开放直投。":"未取得可投屏的完整片源，请先确认视频能正常播放。");
        }else search();
    }
    private boolean supported(){
        return !p.local&&!p.live&&!p.item().noCast&&p.media!=null&&p.selected>0&&p.item().cid>0&&
            (p.item().aid>0||p.item().episodeId>0)&&p.identity==Session.active;
    }
    private void endSearch(){
        if(discovery!=null){discovery.close();discovery=null;}
        if(lookup!=null){lookup.cancel(true);lookup=null;}
    }
    private void clearPending(){
        if(pending!=null){pending=null;disconnect(true);}
        if(loading!=null){loading.cancel(true);loading=null;}
    }
    private void disconnect(boolean stop){
        connection++;
        Renderer.Control old=control;control=null;
        if(stop&&old!=null)commands.execute(old::stop);
    }
    private void detachDialog(){
        dialog=null;revision++;endSearch();clearPending();
        seek=null;position=null;transport=null;dragging=false;hint=null;list=null;layout=null;spinning=null;
    }
    private void dismiss(){
        Dialog old=dialog;detachDialog();
        if(old!=null)old.dismiss();
    }
    private void search(){
        if(dialog==null||pending!=null||!supported())return;
        endSearch();int token=++revision;
        list.removeAllViews();list.addView(hint,lin(M,W));
        spinning.setVisibility(View.VISIBLE);hint.setText("正在查找电视，请确认两台设备连接同一个 Wi-Fi");
        CastSearch search=new CastSearch(a);discovery=search;
        lookup=p.owner.request(()->{
            search.discover(device->Bili.MAIN.post(()->{
                if(!current(token)||discovery!=search||pending!=null)return;
                hint.setText(p.item().episodeId>0?"选择电视直接播放。若电视无法读取正片，可尝试系统投屏。":"选择电视后，将在电视上直接播放");
                addDevice(device);
            }));return true;
        },done->{
            if(!current(token)||discovery!=search)return;
            spinning.setVisibility(View.INVISIBLE);
            if(list.getChildCount()==1)empty("没有发现电视。请在电视上打开无线投屏或 DLNA 接收。");
        },err->{if(current(token)&&discovery==search)empty(err);});
    }
    private void empty(String message){
        spinning.setVisibility(View.INVISIBLE);
        hint.setText(message);TextView retry=label(a,"重新搜索",14,PINK);click(retry,this::search);
        list.addView(retry,lin(M,dp(50)));
    }
    private void addDevice(Renderer tv){
        LinearLayout line=row(a);pad(line,12,0,10,0);line.setBackground(round(side?0x17ffffff:surface,9));
        line.addView(icon(a,"castTV",side?WHITE:ink,22),lin(dp(27),M));
        LinearLayout device=col(a);device.setGravity(CENTER_VERTICAL);pad(device,10,0,5,0);
        device.addView(text(a,tv.name,15,color()),lin(M,dp(24)));
        device.addView(text(a,tv.host,12,mutedColor()),lin(M,dp(18)));
        line.addView(device,weight(0,M));line.addView(icon(a,"next",mutedColor(),14),lin(dp(15),M));
        click(line,()->choose(tv));list.addView(line,marg(M,dp(62),0,dp(7),0,0));
    }
    private void choose(Renderer tv){
        if(released||!current(revision)||pending!=null||active()||!supported())return;
        endSearch();final int token=revision;
        pending=tv;spinning.setVisibility(View.VISIBLE);hint.setText("正在获取可投屏的完整片源");
        final Session identity=Session.active;
        Clip clip=Clip.decode(p.item().encode());int quality=p.selected,duration=p.duration();
        loading=p.owner.request(()->CastSource.resolve(clip,quality,duration),data->{
            if(!current(token)||pending!=tv)return;
            if(identity!=Session.active||!sameClip(clip)||!supported()){failure("视频或账号已切换");return;}
            hint.setText("正在连接 "+tv.name+"  ·  "+data.quality);
            connect(tv,data,identity);
        },error->{if(current(token)&&pending==tv)failure(error);});
    }
    private void failure(String why){
        clearPending();
        if(hint!=null){spinning.setVisibility(View.INVISIBLE);hint.setText(why);}
    }
    void connect(Renderer tv,CastSource data,Session identity){
        if(released||control!=null||identity!=Session.active||!p.owner.current())return;
        int token=++connection;pending=tv;
        Renderer.Control link=tv.new Control(data.url,()->connection==token&&identity==Session.active);
        control=link;
        Clip startClip=Clip.decode(p.item().encode());String title=startClip.title;int from=p.finished?0:p.position();
        commands.execute(()->{
            boolean start=false,seeked=from<2;
            try{
                link.open(title);
                link.play();start=true;
                if(!seeked&&from<data.duration-2&&token==connection&&identity==Session.active){
                    try{link.seek(from);seeked=true;}catch(IOException ignored){}
                }
            }catch(IOException|RuntimeException cannotStart){start=false;}
            if(token!=connection)return;
            boolean ready=start,continued=seeked;
            Bili.MAIN.post(()->{
                if(token!=connection)return;
                if(!p.owner.current()||identity!=Session.active||!sameClip(startClip)||dialog!=null&&!dialog.isShowing()){
                    clearPending();return;
                }
                if(link.taken()){failure("电视已切换到其他内容");return;}
                if(!ready){failure("电视未能开始播放，可尝试系统投屏");return;}
                pending=null;loading=null;
                p.play(false);
                account=identity;castingClip=startClip;device=tv;source=data;paused=false;remoteTime=continued?from:0;
                progress=new Progress();misses=0;lastSaved=0;
                p.chrome.refresh();p.controls.update();
                dismiss();
                banner();show();
                if(!continued&&hint!=null)hint.setText("电视未接受续播进度，可手动拖动进度条");
                Bili.MAIN.removeCallbacks(ticker);Bili.MAIN.postDelayed(ticker,1600);
            });
        });
    }

    private void banner(){
        overlay=col(a);overlay.setGravity(CENTER);overlay.setBackgroundColor(0xe512141b);
        overlay.setClickable(true);
        overlay.addView(icon(a,"castTV",WHITE,31),lin(dp(52),dp(42)));
        TextView receiver=label(a,"正在投屏至 "+device.name,15,WHITE);
        pad(receiver,14,0,14,0);overlay.addView(receiver,lin(M,dp(37)));
        LinearLayout buttons=row(a);buttons.setGravity(CENTER);
        TextView control=label(a,"投屏控制",14,WHITE);control.setBackground(round(accentFill,22));click(control,this::show);
        buttons.addView(control,lin(dp(108),dp(41)));
        TextView stop=label(a,"结束投屏",14,WHITE);stop.setBackground(round(0x28ffffff,22));click(stop,()->end(true,false));
        buttons.addView(stop,marg(dp(108),dp(41),dp(12),0,0,0));
        overlay.addView(buttons,lin(M,dp(58)));p.addView(overlay,box(M,M));
    }
    private void remoteUi(){
        list.addView(hint,lin(M,W));
        hint.setText("正在投屏至 "+device.name+"  ·  "+source.quality);
        position=label(a,"",19,color());list.addView(position,lin(M,dp(39)));
        seek=new SeekBar(a);seek.setProgressTintList(ColorStateList.valueOf(PINK));seek.setThumbTintList(ColorStateList.valueOf(PINK));
        seek.setMax(Math.max(1,source.duration));seek.setEnabled(source.duration>1);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar v){dragging=true;}
            public void onStopTrackingTouch(SeekBar v){
                dragging=false;if(active())command(Math.min(v.getProgress(),Math.max(0,source.duration-1)));
            }
            public void onProgressChanged(SeekBar v,int progress,boolean user){
                if(user&&active()&&position!=null)position.setText(time(progress)+" / "+time(source.duration));
            }
        });
        list.addView(seek,lin(M,dp(45)));
        LinearLayout buttons=row(a);buttons.setGravity(CENTER);
        transport=label(a,"",15,WHITE);transport.setBackground(round(accentFill,24));click(transport,()->command(-1));
        buttons.addView(transport,weight(0,dp(45)));
        buttons.addView(new View(a),lin(dp(12),M));
        TextView stop=label(a,"结束投屏",15,color());stop.setBackground(round(side?0x20ffffff:surface,24));click(stop,()->end(true,false));
        buttons.addView(stop,weight(0,dp(45)));
        list.addView(buttons,lin(M,dp(65)));render();
    }
    private void render(){
        if(!active()||transport==null)return;
        transport.setText(paused?"继续播放":"暂停");transport.setEnabled(!busy);
        seek.setEnabled(!busy&&source.duration>1);
        if(!dragging){seek.setProgress(remoteTime);position.setText(time(remoteTime)+" / "+time(source.duration));}
        spinning.setVisibility(busy?View.VISIBLE:View.INVISIBLE);
    }
    private boolean sameClip(Clip first){
        Clip now=p.item();
        return now.cid==first.cid&&now.bv.equals(first.bv)&&now.episodeId==first.episodeId;
    }
    private void command(int seconds){
        if(!active()||busy||released)return;
        if(account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
        Renderer.Control link=control;int token=connection;
        boolean resume=paused;busy=true;render();
        commands.execute(()->{
            if(connection!=token)return;
            boolean ok=false;
            try{
                if(seconds>=0)link.seek(seconds);
                else if(resume)link.play();else link.pause();
                ok=true;
            }catch(IOException|RuntimeException unavailable){}
            boolean sent=ok;
            Bili.MAIN.post(()->{
                if(connection!=token)return;
                busy=false;
                if(link.taken()){taken();return;}
                if(account!=Session.active){end(true,false);return;}
                if(link.matched())save(false);
                progress.gap();
                if(!sent){
                    if(hint!=null)hint.setText("电视没有响应此操作，请确认设备支持遥控");
                }else if(seconds>=0)remoteTime=seconds;
                else paused=!resume;
                render();
                Bili.MAIN.removeCallbacks(ticker);Bili.MAIN.postDelayed(ticker,900);
            });
        });
    }
    private void taken(){end(false,false);if(p.owner.current())toast(a,"电视已切换到其他内容");}
    private void poll(){
        if(!active())return;
        if(account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
        if(p.foreground&&p.owner.current()&&!busy&&!probing){
            Renderer.Control link=control;int token=connection;
            probing=true;
            commands.execute(()->{
                if(connection!=token)return;
                Renderer.Position position=Renderer.Position.UNKNOWN;
                String transportState="";
                try{
                    position=link.position();
                    if(!link.taken())transportState=link.state();
                }catch(IOException|RuntimeException ignored){}
                Renderer.Position sample=position;String state=transportState;
                Bili.MAIN.post(()->{
                    if(connection!=token)return;
                    probing=false;
                    if(link.taken()){taken();return;}
                    if(account!=Session.active){end(true,false);return;}
                    if(busy||!p.foreground||!p.owner.current())return;
                    int at=sample.seconds;
                    long now=SystemClock.elapsedRealtime();
                    progress.observe(sample,state,source.duration,now);
                    if(at<0&&state.isEmpty()){
                        if(++misses>=3&&hint!=null)hint.setText("电视暂时没有响应，请检查网络连接");
                        return;
                    }
                    if(misses>0&&hint!=null)hint.setText("正在投屏至 "+device.name+"  ·  "+source.quality);
                    misses=0;
                    if("STOPPED".equals(state)||"NO_MEDIA_PRESENT".equals(state)){
                        end(false,progress.complete(source.duration));return;
                    }
                    if(state.startsWith("PAUSED"))paused=true;
                    else if("PLAYING".equals(state))paused=false;
                    if(at>=0&&(source.duration<=0||at<=source.duration))remoteTime=at;
                    if(now-lastSaved>=10000)save(false);
                    render();
                });
            });
        }
        Bili.MAIN.postDelayed(ticker,3000);
    }

    /** The slider can move without playback. Only consecutive matching PLAYING samples earn history. */
    static final class Progress {
        private long previousAt;
        private int previous=-1;
        int watched=-1,eligible=-1,sent=-1;
        void gap(){previous=eligible=-1;}
        void observe(Renderer.Position sample,String state,int duration,long now){
            int at=sample.seconds;
            if(!sample.matches||at<0||duration>0&&at>duration){gap();return;}
            if(!"PLAYING".equals(state)){
                previous=-1;
                if(!state.startsWith("PAUSED")&&!"STOPPED".equals(state)&&!"NO_MEDIA_PRESENT".equals(state))gap();
                return;
            }
            if(previous>=0&&at!=previous){
                // Reject discontinuities, including a jump made with the TV's own remote.
                long elapsed=now-previousAt;
                if(at>previous&&elapsed>0&&at-previous<=2+elapsed/500)watched=eligible=at;
                else eligible=-1;
            }
            previous=at;previousAt=now;
        }
        boolean complete(int duration){return duration>0&&eligible>0&&eligible>=duration-4;}
    }
    private void save(boolean complete){
        if(!active()||account==null||account!=Session.active||!control.matched()||progress.eligible<=0)return;
        if(!complete&&progress.sent==progress.eligible)return;
        Clip clip=Clip.decode(castingClip.encode());
        clip.position=complete?source.duration:progress.eligible;
        if(clip.duration<=0)clip.duration=source.duration;
        a.history.checkpoint(clip,complete,account);
        lastSaved=SystemClock.elapsedRealtime();progress.sent=progress.eligible;
    }
    private void end(boolean stop,boolean complete){
        if(!active())return;
        boolean same=account==Session.active&&sameClip(castingClip);
        complete=complete&&control.matched()&&progress.complete(source.duration);
        save(complete);
        disconnect(stop);device=null;source=null;account=null;
        Bili.MAIN.removeCallbacks(ticker);
        dismiss();
        if(overlay!=null){p.removeView(overlay);overlay=null;}
        busy=probing=dragging=paused=false;
        if(same){
            int resume=p.finished?0:p.position();
            if(progress.watched>=0){
                resume=complete?0:progress.watched;
                p.item().position=resume;
            }
            p.castReturned(resume);
        }
        castingClip=null;progress=null;
        p.chrome.refresh();p.controls.update();
    }
    void suspend(){
        if(active()){save(false);progress.gap();}
        dismiss();
    }
    void reset(){
        if(active())end(true,false);else dismiss();
    }
    void release(){
        if(released)return;
        released=true;reset();commands.shutdown();
    }
}
