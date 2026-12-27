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
    private Future<?> lookup,loading,renewal;
    private Renderer device,pending;
    private Renderer.Control control;
    private CastSource source;
    private CastRecovery recovery;
    private PlaybackProbe backup;
    private String checking;
    private Session account;
    private Clip castingClip;
    private int revision;
    private volatile int connection,interaction;
    private boolean busy,paused,dragging,probing,released,replacing,exhausted;
    private long lastSaved;
    private int remoteTime,misses;
    private Progress progress;
    private Dialog dialog;
    private boolean side;
    private LinearLayout layout,list;
    private CastRemote overlay,full;
    private Dialog fullDialog,qualityDialog;
    private CastRelay relay;
    private volatile CastRelay preparing;
    private CastStreams castStreams;
    private Streams castMedia;
    private boolean refreshedRelay;
    private String selectedVariant="";
    private final java.util.Set<String> rejected=new java.util.HashSet<>();
    private int relayQuality,chosenQuality;
    private boolean changing;
    private volatile int itemToken;
    private EpisodeSkips.Mark skip;
    private long relaySince;
    private boolean advancing,qualityConfirmed;
    private ProgressBar spinning;
    private TextView hint;
    private final Runnable ticker=this::poll;
    CastController(NativePlayer player){p=player;a=player.a;}
    boolean active(){return device!=null;}
    private boolean monitor(){return p.owner.current()&&(p.foreground||CastService.owns(this));}
    void updateService(){
        if(!active()||!CastService.owns(this))return;
        boolean sequence=actions.sequence()&&!changing;
        CastService.update(this,!p.foreground&&!paused&&misses<4,paused,changing||misses>=3,
            castingClip.title,device.name,source.duration,remoteTime,
            sequence&&actions.canStep(-1),sequence&&actions.canStep(1));
    }
    void remotePlay(boolean play){if(play==paused)command(-1);}
    void remoteSeek(long ms){if(active())actions.seekTo((int)Math.min(Integer.MAX_VALUE,Math.max(0L,ms)/1000));}
    void remoteStep(int by){step(by);}
    void resume(){
        if(active()){
            if(!CastService.owns(this))CastService.attach(a,this);
            render();
        }
    }

    boolean changingItem(){return changing;}
    // The page still owns catalogue selection and detail loading. Retain the receiver, not
    // the previous item's permissions, URLs or skip marks, while the next page is resolved.
    void beginItem(){
        if(!active()){dismiss();return;}
        if(account!=Session.active||!p.owner.current()){end(true,false);return;}
        if(!changing)save(false);
        changing=true;busy=true;interaction++;itemToken++;
        skip=null;dragging=false;exhausted=false;
        Bili.MAIN.removeCallbacks(ticker);cancelBackup();
        if(renewal!=null){renewal.cancel(true);renewal=null;}
        if(preparing!=null){preparing.close();preparing=null;}
        dismiss();
        if(qualityDialog!=null)qualityDialog.dismiss();
        int token=connection;
        Renderer.Control link=control;
        commands.execute(()->{
            try{
                if(token==connection&&!link.taken()&&CastRecovery.playing(link.state()))link.pause();
            }catch(IOException|RuntimeException ignored){}
        });
        render();message("正在获取下一条投屏片源…");
    }
    void itemReady(){
        if(!changing||!active())return;
        if(!supported()||account!=Session.active){itemFailure("当前片源不支持投屏");return;}
        int id=itemToken,token=connection;
        Clip clip=Clip.decode(p.item().encode());
        final int quality=castCeiling();
        boolean relayOnly=p.media.protectedPlayback;
        loading=p.owner.playbackRequest(()->CastSource.prepare(clip,quality,clip.duration,relayOnly),data->{
            if(token!=connection||id!=itemToken||!changing)return;
            loading=null;
            if(!sameClip(clip)||!supported()){itemFailure("视频或账号已切换");return;}
            castStreams=new CastStreams();
            var choices=castStreams.plan(p,device,p.media,data,quality,java.util.Collections.emptySet(),"");
            Renderer.Control link=control;
            commands.execute(()->{
                Started result=startBest(link,data,clip.title,choices,0,false,
                    ()->token==connection&&id==itemToken);
                Bili.MAIN.post(()->{
                    if(token!=connection||id!=itemToken||!changing)return;
                    if(link.taken()){taken();return;}
                    if(result==null||!sameClip(clip)||account!=Session.active){itemFailure("这集未能开始投屏");return;}
                    boolean expand=fullDialog!=null;
                    removeRemote();preparing=null;
                    castingClip=clip;source=data;remoteTime=misses=0;
                    progress=new Progress();lastSaved=0;
                    changing=paused=busy=probing=replacing=refreshedRelay=false;
                    startSession(result,p.media);
                    banner();
                    if(expand&&p.foreground)expandRemote();
                    p.owner.playbackSettled();
                    Bili.MAIN.removeCallbacks(ticker);Bili.MAIN.postDelayed(ticker,700);
                });
            });
        },error->{if(id==itemToken&&token==connection&&changing)itemFailure(error);});
    }
    private void itemFailure(String error){
        end(true,false);toast(a,error);
    }
    private void step(int delta){
        if(!active()||busy||replacing||changing||account!=Session.active||!p.owner.current()||
            !p.owner.castSequence()||!(delta>0?p.owner.hasNext():p.owner.hasPrevious()))return;
        p.owner.step(delta);
    }
    private boolean advance(){
        if(!p.owner.castSequence()||!monitor()||!p.owner.hasNext())return false;
        if(p.sequence.end(PlaySequence.NONE,p.lib.yes("castAutoNext"),true,false,SystemClock.elapsedRealtime())
            !=PlaySequence.NEXT)return false;
        save(true);step(1);
        return changing;
    }
    private void updateSkip(Renderer.Position sample,String state){
        EpisodeSkips.Mark mark=sample.matches&&sample.seconds>=0&&source.duration>0&&!dragging&&!busy&&
            castingClip.episodeId>0&&!"预告".equals(castingClip.zone)&&
            ("PLAYING".equals(state)||state.startsWith("PAUSED"))
            ?castingClip.skips.at(sample.seconds*1000L,source.duration*1000L):null;
        int mode=mark==null?EpisodeSkips.OFF:p.jumps.behavior(mark,EpisodeSkips.mode(p.lib,mark.key()));
        if(mode==EpisodeSkips.AUTO&&!paused){jumpMark(mark);return;}
        mark=mode==EpisodeSkips.BUTTON?mark:null;
        if(skip!=mark){skip=mark;status();}
    }
    private void jumpMark(EpisodeSkips.Mark mark){
        if(mark==null||!active()||busy||dragging||!control.matched()||
            !mark.contains(remoteTime*1000L,source.duration*1000L))return;
        p.jumps.skipped(mark);skip=null;status();
        int end=(int)((mark.end+999)/1000);
        if(!mark.opening&&end>=source.duration&&!paused&&advance())return;
        command(Math.min(end,source.duration-1));
    }

    private int color(){return side?WHITE:ink;}
    private int mutedColor(){return side?0xffbfc1c7:sub;}
    private boolean current(int token){return revision==token&&p.owner.current()&&dialog!=null&&dialog.isShowing();}
    void show(){
        if(released||!p.owner.current()||p.inPip||a.isFinishing()||a.isDestroyed()||dialog!=null)return;
        if(active()){expandRemote();return;}
        picker();
    }
    private void picker(){
        if(dialog!=null||p.inPip||a.isFinishing()||a.isDestroyed())return;
        side=Panels.landscapePlayer(a);
        Dialog window=Panels.dialog(a,!side);dialog=window;
        layout=side?col(a):Panels.sheet(a);if(side)layout.setBackgroundColor(0xf21b1c22);
        LinearLayout top=row(a);pad(top,17,0,4,0);
        top.addView(strong(text(a,active()?"换设备":"投屏",16,color())),weight(0,M));
        if(supported())top.addView(button(a,"refresh",color(),18,"重新搜索",this::search),lin(dp(44),M));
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
        if(active()){search();return;}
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
            hint.setText(p.local?"本机视频可使用系统投屏。":"未取得可投屏的完整片源，请先确认视频能正常播放。");
        }else search();
    }
    private boolean supported(){
        return !p.local&&p.media!=null&&p.selected>0&&p.media.videos.containsKey(p.selected)
            &&p.identity==Session.active&&p.live==p.media.live&&(p.live?p.media.roomId>0:p.item().cid>0);
    }
    private void endSearch(){
        if(discovery!=null){discovery.close();discovery=null;}
        if(lookup!=null){lookup.cancel(true);lookup=null;}
    }
    private void clearPending(){
        if(pending!=null){pending=null;if(!active())disconnect(true);}
        if(loading!=null){loading.cancel(true);loading=null;}
    }
    private void disconnect(boolean stop){
        connection++;
        if(preparing!=null){preparing.close();preparing=null;}
        if(relay!=null){relay.close();relay=null;}
        cancelBackup();
        if(renewal!=null){renewal.cancel(true);renewal=null;}
        recovery=null;replacing=exhausted=false;
        Renderer.Control old=control;control=null;
        if(stop&&old!=null)commands.execute(old::stop);
    }
    private void detachDialog(){
        dialog=null;revision++;endSearch();clearPending();
        hint=null;list=null;layout=null;spinning=null;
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
                hint.setText(p.live?"选择电视后，由手机转发当前直播。":"按当前画质投屏，必要时由手机转发。");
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
        if(active()&&this.device.control.equals(tv.control)){
            line.setAlpha(.6f);((TextView)device.getChildAt(1)).setText("正在投屏");
        }else click(line,()->choose(tv));
        list.addView(line,marg(M,dp(62),0,dp(7),0,0));
    }
    private int castCeiling(){
        // A live quality selected on the TV can be absent from the phone's original manifest.
        if(p.live&&chosenQuality>0&&active()&&!changing)return chosenQuality;
        int limit=chosenQuality>0?chosenQuality:p.target;
        int desired=Quality.floor(limit,p.media.castTiers());
        if(chosenQuality>0)return desired>0?desired:chosenQuality;
        return Math.max(p.selected,desired);
    }
    private void choose(Renderer tv){
        if(released||!current(revision)||pending!=null||busy||replacing||!supported())return;
        endSearch();final int token=revision;
        pending=tv;spinning.setVisibility(View.VISIBLE);hint.setText("正在获取可投屏的完整片源");
        final Session identity=Session.active;
        Clip clip=Clip.decode(p.item().encode());int quality=castCeiling(),duration=p.live?0:p.duration();
        boolean relayOnly=(active()?castMedia:p.media).protectedPlayback;
        loading=p.owner.playbackRequest(()->{
            tv.readCapabilities();
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            return CastSource.prepare(clip,quality,duration,relayOnly);
        },data->{
            if(!current(token)||pending!=tv)return;
            if(identity!=Session.active||!sameClip(clip)||!supported()){failure("视频或账号已切换");return;}
            hint.setText("正在连接 "+tv.name+(data.direct()?"":"  ·  转发"));
            connect(tv,data,identity,quality,active()?castMedia:p.media);
        },error->{if(current(token)&&pending==tv)failure(error);});
    }
    private void failure(String why){
        clearPending();
        if(hint!=null){spinning.setVisibility(View.INVISIBLE);hint.setText(why);}
    }
    private void connect(Renderer tv,CastSource data,Session identity,int desired,Streams media){
        if(released||identity!=Session.active||!p.owner.current())return;
        boolean moving=active(),hold=moving&&paused;
        int from=p.live?0:moving?remoteTime:p.finished?0:p.position();
        if(moving){
            // The user has selected another TV and the new source is available.
            save(false);CastService.detach(this);disconnect(true);removeRemote();device=null;source=null;castingClip=null;
            busy=probing=dragging=paused=false;progress=null;account=null;
            Bili.MAIN.removeCallbacks(ticker);
            p.castReturned(from);
        }
        int token=++connection;pending=tv;
        Renderer.Control link=tv.new Control(data.url,()->connection==token&&identity==Session.active);
        control=link;
        Clip startClip=Clip.decode(p.item().encode());
        castStreams=new CastStreams();
        var choices=castStreams.plan(p,tv,media,data,desired,java.util.Collections.emptySet(),"");
        commands.execute(()->{
            Started result=startBest(link,data,startClip.title,choices,from,hold,()->token==connection);
            if(token!=connection)return;
            Bili.MAIN.post(()->{
                if(token!=connection)return;
                if(!p.owner.current()||identity!=Session.active||!sameClip(startClip)||dialog!=null&&!dialog.isShowing()){
                    clearPending();return;
                }
                if(link.taken()){failure("电视已切换到其他内容");return;}
                if(result==null){
                    int lower=CastStreams.nextLiveLookup(media,desired);
                    if(lower>0){
                        loading=p.owner.playbackRequest(()->media.castFallback(lower,Streams::castRoom),fresh->{
                            if(p.owner.current()&&pending==tv&&token==connection&&identity==Session.active&&sameClip(startClip))
                                connect(tv,data,identity,lower,fresh);
                        },error->{if(token==connection&&pending==tv)failure(error);});
                        return;
                    }
                    failure(media.protectedPlayback?"未能转发当前音视频轨道，手机可继续播放":"无法开始投屏，请检查电视是否支持当前格式或尝试系统投屏");
                    return;
                }
                boolean continued=result.continued;
                pending=null;loading=null;preparing=null;
                p.castStarted();
                account=identity;castingClip=startClip;device=tv;source=data;paused=hold;remoteTime=continued?from:0;
                startSession(result,media);
                progress=new Progress();misses=0;lastSaved=0;
                p.chrome.refresh();p.controls.update();
                dismiss();CastService.attach(a,this);banner();
                if(!continued)message("电视未接受续播进度，可手动拖动进度条");
                Bili.MAIN.removeCallbacks(ticker);Bili.MAIN.postDelayed(ticker,700);
            });
        });
    }
    private record Started(CastRelay relay,boolean continued,CastStreams.Choice choice,java.util.Set<String> failed){}
    // Attempt one representation at a time. Never open the lower tiers in the background.
    private Started startBest(Renderer.Control link,CastSource data,String title,java.util.List<CastStreams.Choice> choices,
                              int from,boolean hold,java.util.function.BooleanSupplier current){
        java.util.Set<String> failed=new java.util.HashSet<>();
        for(CastStreams.Choice choice:choices){
            if(!current.getAsBoolean()||link.taken()||Thread.currentThread().isInterrupted())break;
            CastRelay candidate=null;
            boolean keep=false;
            try{
                if(!choice.direct()){
                    candidate=choice.factory().get();
                    preparing=candidate;
                    if(!current.getAsBoolean())break;
                    if(candidate==null||!candidate.start()){failed.add(choice.key());continue;}
                }
                if(!current.getAsBoolean())break;
                boolean resumed=start(link,data,title,candidate,from,hold);
                if(!current.getAsBoolean())break;
                keep=true;
                return new Started(candidate,resumed,choice,failed);
            }catch(IOException|RuntimeException refused){
                failed.add(choice.key());
            }finally{
                if(!keep&&candidate!=null)candidate.close();
            }
        }
        return null;
    }
    private void startSession(Started result,Streams media){
        castMedia=media;refreshedRelay=false;
        rejected.clear();rejected.addAll(result.failed);
        selectedVariant=result.choice.key();
        activate(result.relay,result.choice.qn(),false);
    }
    private static boolean start(Renderer.Control link,CastSource data,String title,CastRelay session,int at,boolean hold)throws IOException{
        if(session==null&&!data.direct())throw new IOException("No direct source");
        link.select(data.url,title,session);
        link.play();
        boolean seeked=at<2;
        if(!seeked&&at<data.duration-2){
            try{link.seek(at);seeked=true;}catch(IOException ignored){}
        }
        if(hold)link.pause();
        if(link.taken())throw new IOException("TV switched");
        return seeked;
    }
    private void activate(CastRelay next,int qn,boolean confirmed){
        if(relay!=null&&relay!=next)relay.close();
        relay=next;relayQuality=next==null?0:qn;
        relaySince=SystemClock.elapsedRealtime();
        // Reset progress for this URL, but keep a previously working tier pinned
        // across automatic renewals until a new item, receiver or manual selection.
        advancing=false;qualityConfirmed=confirmed;exhausted=false;
        recovery=new CastRecovery(source.url);recovery.seeking(relaySince,remoteTime);
        cancelBackup();
    }
    private int actualQuality(){return relay!=null?relayQuality:source.qn;}
    private final CastRemote.Actions actions=new CastRemote.Actions(){
        public void toggle(){command(-1);}
        public void seekTo(int second){
            if(active()&&source.duration>1)command(Math.min(Math.max(0,second),source.duration-1));
        }
        public void tracking(boolean drag){
            dragging=drag;
            if(drag){interaction++;if(recovery!=null)recovery.gap();cancelBackup();}
        }
        public void jump(int by){seekTo(remoteTime+by);}
        public void item(int by){step(by);}
        public boolean live(){return p.live;}
        public boolean sequence(){return !p.live&&p.owner.castSequence();}
        public boolean canStep(int by){return by>0?p.owner.hasNext():p.owner.hasPrevious();}
        public boolean autoNext(){return p.lib.yes("castAutoNext");}
        public void toggleAuto(){p.lib.option("castAutoNext",!autoNext());render();}
        public void skipPart(){jumpMark(skip);}
        public void changeDevice(){if(active()&&!busy&&!replacing)picker();}
        public void quality(){qualityMenu();}
        public void expand(){show();}
        public void stopCast(){end(true,false);}
        public void retry(){
            if(!active()||!exhausted||busy||replacing)return;
            recovery.manualRetry();exhausted=false;status();
            rejected.clear();
            if(relay!=null){refreshedRelay=false;renewRelay();}
            else directUnavailable();
        }
    };
    private void banner(){
        overlay=new CastRemote(a,actions,castingClip.title,device.name,source.duration,null);
        p.chrome.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        p.addView(overlay,box(M,M));status();render();
    }
    private void expandRemote(){
        if(fullDialog!=null)return;
        Dialog d=CastRemote.full(a);fullDialog=d;
        full=new CastRemote(a,actions,castingClip.title,device.name,source.duration,d);
        d.setOnDismissListener(ignored->{
            if(fullDialog!=d)return;
            fullDialog=null;full=null;
            if(dragging){dragging=false;render();}
        });
        full.display(d);render();status();
    }
    private void removeRemote(){
        if(fullDialog!=null){fullDialog.dismiss();fullDialog=null;full=null;}
        if(qualityDialog!=null){qualityDialog.dismiss();qualityDialog=null;}
        if(overlay!=null){p.removeView(overlay);overlay=null;p.chrome.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);}
    }
    private void message(String text){
        if(overlay!=null)overlay.message(text,exhausted);
        if(full!=null)full.message(text,exhausted);
    }
    private void status(){
        if(skip!=null&&!exhausted){
            if(overlay!=null)overlay.skip(skip.name());
            if(full!=null)full.skip(skip.name());
        }else message(exhausted?"电视播放未恢复，点按重试":"");
    }
    private void render(){
        if(!active())return;
        updateService();
        String q=relay==null?source.quality:qualityLabel(relayQuality);
        if(overlay!=null)overlay.update(remoteTime,paused,busy,q);
        if(full!=null)full.update(remoteTime,paused,busy,q);
    }
    private String qualityLabel(int qn){return p.live?castMedia.label(qn,true):Quality.badge(qn);}
    private void qualityMenu(){
        if(!active()||busy||replacing||qualityDialog!=null||dialog!=null)return;
        if(p.live&&p.identity==null&&Session.active==null){
            Streams room=castMedia;
            watchQualityDialog(Panels.guestLive(p.owner,room,this::actualQuality,qn->{
                if(qn!=actualQuality())selectQuality(qn);
            },null,()->active()&&castMedia==room));
            return;
        }
        var planned=castStreams.plan(p,device,castMedia,source,Integer.MAX_VALUE,java.util.Collections.emptySet(),"");
        var options=CastStreams.qualityOptions(castMedia,planned,actualQuality(),relay!=null);
        var ids=new java.util.ArrayList<>(options.keySet());
        Dialog d=Panels.quality(a,p.live,options.values().toArray(new String[0]),()->ids.indexOf(actualQuality()),i->{
            int id=ids.get(i);
            if(active()&&id!=actualQuality())selectQuality(id);
        });
        watchQualityDialog(d);
    }
    private void watchQualityDialog(Dialog d){
        if(d==null)return;
        qualityDialog=d;
        d.setOnDismissListener(x->{if(qualityDialog==d)qualityDialog=null;});
    }
    private void selectQuality(int qn){
        if(!active()||busy||replacing||changing||renewal!=null)return;
        Streams previous=castMedia;
        // Progressive playback can list tiers that only have a URL after selection.
        if(!p.live&&(!previous.progressive||qn==source.qn||previous.videos.containsKey(qn))){
            changeQuality(qn,false,null);return;
        }
        int token=connection,item=itemToken;
        Clip clip=Clip.decode(castingClip.encode());
        busy=true;render();message("正在获取画质…");
        renewal=p.owner.playbackRequest(()->previous.live?previous.changeLiveQuality(qn,Streams::castRoom)
            :Streams.renewCastVideo(clip,qn,true),fresh->{
            if(token!=connection||item!=itemToken)return;
            renewal=null;busy=false;render();
            if(!fresh.castTiers().contains(qn)){message("未返回该画质，已保留原画质");return;}
            changeQuality(qn,false,fresh);
        },error->{
            if(token!=connection||item!=itemToken)return;
            renewal=null;busy=false;render();message("未能获取该画质，已保留原画质");
        });
    }
    private void directUnavailable(){
        if(relay==null)unavailable();
    }
    private void relayUnavailable(){
        if(relay!=null)unavailable();
    }
    private void unavailable(){
        if(!active()||changing||busy||paused||dragging||replacing||exhausted)return;
        rejected.add(selectedVariant);
        changeQuality(actualQuality(),true,castMedia);
    }
    private void nextLiveOrStop(int ceiling,Streams media){
        int lower=CastStreams.nextLiveLookup(media,ceiling);
        if(lower<=0){exhausted=true;render();status();return;}
        int token=connection,action=interaction;
        busy=true;
        renewal=p.owner.playbackRequest(()->media.castFallback(lower,Streams::castRoom),fresh->{
            if(token!=connection||changing)return;
            busy=false;renewal=null;
            if(paused||dragging||interaction!=action)return;
            changeQuality(lower,true,fresh);
        },error->{
            if(token!=connection||changing)return;
            busy=false;renewal=null;exhausted=true;render();status();
        });
    }
    private void changeQuality(int qn,boolean automatic,Streams refresh){
        if(!active()||busy||replacing||released||!automatic&&qn==actualQuality()&&refresh==null)return;
        if(account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
        CastSource direct=source;
        Streams media=refresh!=null?refresh:castMedia;
        if(media!=castMedia&&media.progressive&&castMedia.progressive)media.advertised.addAll(castMedia.advertised);
        boolean renewing=automatic&&refresh!=null&&refresh!=castMedia&&qn==actualQuality()&&!rejected.contains(selectedVariant);
        var choices=castStreams.plan(p,device,media,direct,qn,
            automatic?rejected:java.util.Collections.emptySet(),renewing?selectedVariant:"");
        // A stalled, previously playing connection gets alternate routes and codecs at the
        // confirmed tier. A transport timeout alone is not evidence of a decoder limitation.
        boolean pinned=automatic&&qualityConfirmed;
        if(pinned)choices.removeIf(c->c.qn()!=qn);
        if(!automatic&&actualQuality()<qn)choices.removeIf(c->c.qn()<=actualQuality());
        if(choices.isEmpty()){
            if(pinned){exhausted=true;render();status();}
            else if(automatic)nextLiveOrStop(qn,media);else message("此画质暂不可用");
            return;
        }
        if(renewal!=null){renewal.cancel(true);renewal=null;}
        cancelBackup();recovery.gap();
        interaction++;busy=true;render();
        if(!automatic)message("正在切换画质…");
        int token=connection,at=p.live?0:remoteTime,oldQuality=actualQuality(),item=itemToken;
        boolean hold=paused;
        Renderer.Control link=control;
        CastRelay previous=relay;
        String title=castingClip.title;
        commands.execute(()->{
            Started opened=null;
            boolean restored=true;
            int target=at;
            try{
                if(token!=connection||item!=itemToken)return;
                Renderer.Position current=link.position();
                if(link.taken())throw new IOException();
                if(current.matches&&current.seconds>0&&current.seconds<direct.duration)target=current.seconds;
                opened=startBest(link,direct,title,choices,target,hold,()->token==connection&&item==itemToken);
                if(opened==null&&!automatic&&!link.using(previous)&&!link.taken()&&token==connection&&item==itemToken){
                    try{start(link,direct,title,previous,target,hold);}
                    catch(IOException|RuntimeException restoreError){restored=false;}
                }
            }catch(IOException|RuntimeException ignored){}
            Started result=opened;
            boolean kept=restored;
            int point=target;
            Bili.MAIN.post(()->{
                if(token!=connection||item!=itemToken)return;
                if(link.taken()){taken();return;}
                if(!kept||account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
                preparing=null;busy=false;
                if(result!=null){
                    save(false);progress.gap();
                    remoteTime=result.continued?point:0;
                    if(!automatic){rejected.clear();chosenQuality=qn;}
                    if(!result.choice.key().equals(selectedVariant)||!automatic)refreshedRelay=false;
                    rejected.addAll(result.failed);selectedVariant=result.choice.key();
                    activate(result.relay,result.choice.qn(),pinned);castMedia=media;
                    if(result.continued||automatic)status();else message("电视未接受续播进度，可手动拖动进度条");
                }else if(pinned){exhausted=true;status();}
                else if(automatic)nextLiveOrStop(qn,media);
                else message("切换失败，仍为 "+qualityLabel(oldQuality));
                render();
                Bili.MAIN.removeCallbacks(ticker);Bili.MAIN.postDelayed(ticker,800);
            });
        });
    }
    private void renewRelay(){
        if(renewal!=null||busy||relay==null||dragging||paused)return;
        if(refreshedRelay){relayUnavailable();return;}
        refreshedRelay=true;
        int token=connection,quality=relayQuality,action=interaction;
        if(selectedVariant.equals(CastStreams.fileKey(quality))){
            changeQuality(quality,true,castMedia);
            return;
        }
        CastRelay old=relay;
        Clip clip=Clip.decode(castingClip.encode());
        Streams previous=castMedia;
        boolean progressive=previous.progressive||previous.videos.containsKey(quality)&&"mux".equals(previous.videos.get(quality).codec);
        renewal=p.owner.playbackRequest(()->previous.live?previous.renewLive(quality,Streams::castRoom):
            Streams.renewCastVideo(clip,quality,progressive),data->{
            if(token!=connection||old!=relay||changing)return;
            renewal=null;
            if(account!=Session.active||!sameClip(clip)){end(true,false);return;}
            if(action!=interaction||paused||dragging||!old.failed()&&old.transferring())return;
            changeQuality(quality,true,data);
        },err->{
            if(token!=connection||old!=relay)return;
            renewal=null;
            if(action==interaction&&!paused&&!dragging)relayUnavailable();
        });
    }
    private boolean sameClip(Clip first){
        Clip now=p.item();
        if(p.live)return "live".equals(first.kind)&&"live".equals(now.kind)&&now.aid==first.aid;
        return now.cid==first.cid&&now.bv.equals(first.bv)&&now.episodeId==first.episodeId;
    }
    private void command(int seconds){
        if(!active()||busy||released||changing)return;
        if(account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
        Renderer.Control link=control;int token=connection;
        interaction++;recovery.gap();cancelBackup();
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
                    message("电视没有响应此操作，请确认设备支持遥控");
                }else{
                    if(seconds>=0){remoteTime=seconds;recovery.seeking(SystemClock.elapsedRealtime(),seconds);}
                    else paused=!resume;
                    if(relay!=null)relaySince=SystemClock.elapsedRealtime();
                    status();
                }
                render();
                Bili.MAIN.removeCallbacks(ticker);Bili.MAIN.postDelayed(ticker,900);
            });
        });
    }
    private void taken(){end(false,false);if(p.owner.current())toast(a,"电视已切换到其他内容");}
    private void poll(){
        if(!active()||changing)return;
        if(account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
        if(monitor()&&!busy&&!probing&&!replacing){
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
                    if(busy||!monitor()||changing)return;
                    int at=sample.seconds;
                    long now=SystemClock.elapsedRealtime();
                    if(at>=0&&recovery.awaitingPosition(at,now)&&!"STOPPED".equals(state)
                        &&!"NO_MEDIA_PRESENT".equals(state)){progress.gap();return;}
                    boolean atEnd=progress.complete(source.duration)&&!paused&&!dragging;
                    if(!p.live)progress.observe(sample,state,source.duration,now);
                    if(at<0&&state.isEmpty()){
                        recovery.gap();cancelBackup();
                        if(++misses>=3)message("电视暂时没有响应，请检查网络连接");
                        updateService();
                        return;
                    }
                    if(misses>0)status();
                    misses=0;
                    boolean stopped="STOPPED".equals(state)||"NO_MEDIA_PRESENT".equals(state);
                    if(renewal!=null&&relay!=null)return;
                    if(relay==null&&!exhausted&&!dragging){
                        if(!advancing&&!paused&&stopped){
                            if(now-relaySince>=5000)directUnavailable();
                            return;
                        }
                        if(sample.matches&&at>remoteTime&&"PLAYING".equals(state))advancing=qualityConfirmed=true;
                    }
                    if(relay!=null&&!exhausted&&!dragging){
                        long elapsed=now-relaySince;
                        // Some TVs accept Play and then ignore fMP4 HLS. Do not abandon a slow
                        // but active transfer, an intentional pause or a remotely stopped session.
                        if(!advancing&&stopped&&elapsed<5000)return;
                        if(!paused&&!state.startsWith("PAUSED")){
                            if(relay.failed()){renewRelay();return;}
                            if(!advancing&&stopped||!relay.streaming()&&!relay.transferring()&&elapsed>=5000){
                                relayUnavailable();return;
                            }
                        }
                        if(!advancing&&relay.streaming()&&"PLAYING".equals(state)
                                &&(sample.matches&&at>remoteTime||p.live&&elapsed>=5000)){
                            advancing=qualityConfirmed=true;
                            if(p.live)p.liveOutput(true,true);
                        }
                    }
                    if(stopped){
                        if(exhausted)return;
                        if(atEnd&&advance())return;
                        end(false,progress.complete(source.duration));return;
                    }
                    if(state.startsWith("PAUSED"))paused=true;
                    else if("PLAYING".equals(state))paused=false;
                    if(exhausted&&sample.matches&&at>=0&&at!=remoteTime){exhausted=false;status();}
                    if(at>=0&&(source.duration<=0||at<=source.duration))remoteTime=at;
                    if(p.live){
                        render();
                        if(!paused&&!exhausted&&relay!=null&&relay.idleFor(25000)&&now-relaySince>=25000)renewRelay();
                        return;
                    }
                    updateSkip(sample,state);
                    if(changing||busy)return;
                    if(now-lastSaved>=10000)save(false);
                    render();
                    if(dragging||paused||exhausted){recovery.gap();cancelBackup();}
                    else{
                        boolean stalled=recovery.stalled(sample,state,source.duration,now);
                        if(relay!=null){
                            if(stalled&&!relay.transferring()&&now-relaySince>=10000)renewRelay();
                        }else if(recovery.checkBackup())recover(at,stalled);
                        else cancelBackup();
                    }
                });
            });
        }
        Bili.MAIN.postDelayed(ticker,CastRecovery.POLL_MS);
    }

    private void cancelBackup(){
        if(backup!=null)backup.cancel();
        backup=null;checking=null;
    }
    private void recover(int at,boolean stalled){
        if(renewal!=null||replacing||!control.matched())return;
        int token=connection;
        if(backup!=null&&backup.finished()&&!backup.verified()){
            // A recovered TV takes precedence over an inconclusive probe.
            if(!stalled)return;
            recovery.unavailable(checking);cancelBackup();
        }
        String next=recovery.next(source.urls);
        if(next==null){
            if(!stalled)return;
            if(!recovery.takeRenewal(source.qn)){directUnavailable();return;}
            // Continue polling the existing stream. A reply never forces a switch by itself.
            CastSource old=source;
            Clip clip=Clip.decode(castingClip.encode());
            renewal=p.owner.playbackRequest(()->old.renew(clip),fresh->{
                if(token!=connection)return;
                renewal=null;
                if(account!=Session.active||!sameClip(clip)){end(true,false);return;}
                // Keep the active source while the receiver might still recover. If the
                // refresh failed, the next confirmed stall goes to directUnavailable().
                if(fresh.direct())source=fresh;
            },error->{if(token==connection)renewal=null;});
            return;
        }
        // The handset does not fetch cleartext media. For HTTP the receiver opens the
        // address after the same progress, ownership and transport-state recheck.
        if(next.startsWith("https://")){
            if(!next.equals(checking)){
                cancelBackup();checking=next;backup=p.checkCastUrl(next);
            }
            if(!backup.verified())return;
        }
        if(!stalled)return;
        cancelBackup();
        Renderer.Control link=control;
        String title=castingClip.title;
        int action=interaction;
        replacing=true;
        commands.execute(()->{
            Renderer.Change outcome;
            try{outcome=link.replace(next,title,at,()->token==connection&&action==interaction);}
            catch(IOException|RuntimeException unavailable){outcome=null;}
            Renderer.Change result=outcome;
            Bili.MAIN.post(()->{
                if(token!=connection)return;
                replacing=false;
                if(link.taken()){taken();return;}
                if(account!=Session.active||!sameClip(castingClip)){end(true,false);return;}
                recovery.gap();
                if(result==Renderer.Change.SKIPPED)return;
                if(result==null){directUnavailable();return;}
                recovery.moved(next);recovery.seeking(SystemClock.elapsedRealtime(),at);progress.gap();
                if(result==Renderer.Change.SEEK_FAILED&&action==interaction)
                    message("电视未接受续播进度，可手动拖动进度条");
            });
        });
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
                // Some receivers briefly report TRANSITIONING before STOPPED at the end.
                if("TRANSITIONING".equals(state)&&complete(duration)&&(at==0||at>=duration-4))return;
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
        if(p.live||!active()||account==null||account!=Session.active||!control.matched()||progress.eligible<=0)return;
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
        boolean pendingItem=changing;
        changing=false;skip=null;chosenQuality=0;itemToken++;
        complete=complete&&control.matched()&&progress.complete(source.duration);
        save(complete);
        CastService.detach(this);disconnect(stop);device=null;source=null;account=null;
        Bili.MAIN.removeCallbacks(ticker);
        dismiss();removeRemote();
        busy=probing=dragging=paused=false;
        if(same){
            int resume=p.finished?0:p.position();
            if(progress.watched>=0){
                resume=complete?0:progress.watched;
                p.item().position=resume;
            }
            p.castReturned(resume);
        }
        else if(pendingItem&&p.identity==Session.active)p.castReturned(0);
        castingClip=null;progress=null;castStreams=null;castMedia=null;
        p.chrome.refresh();p.controls.update();
    }
    void suspend(){
        interaction++;updateService();
        if(active()){save(false);progress.gap();recovery.gap();cancelBackup();}
        if(qualityDialog!=null)qualityDialog.dismiss();
        if(fullDialog!=null)fullDialog.dismiss();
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
