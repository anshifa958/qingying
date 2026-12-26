package dev.qingying.viewer;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

/** One process-wide queue. Leaving a video page never cancels an explicit download. */
final class OfflineCache {
    private static final String PREFIX="offline.cache.";
    private static final String PENDING="offline.pending.";
    private static boolean restored;
    private static long lastOrder;
    private static final Map<String,Task> jobs=new LinkedHashMap<>();
    private static final Set<String> updating=new HashSet<>();
    private static final Set<Runnable> listeners=new HashSet<>();
    private static final Set<Runnable> progressListeners=new HashSet<>();
    private static Task active;
    private static final class Transport {
        static final OkHttpClient client=new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .connectTimeout(12,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS).build();
    }
    private OfflineCache(){}

    static boolean restricted(JSONObject rights){
        if(rights==null)return false;
        for(String name:new String[]{"download","allow_download"})
            if(!rights.isNull(name)&&!rights.optBoolean(name,rights.optInt(name,1)!=0))return true;
        return rights.optBoolean("no_download",rights.optInt("no_download")!=0);
    }
    static File directory(Context context){
        File base=context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if(base==null)base=new File(context.getFilesDir(),"movies");
        return new File(base,"QingYing");
    }
    static String key(Clip c){return PREFIX+(c.episodeId>0?"ep"+c.episodeId:"av"+c.aid)+"."+c.cid;}
    private static String stem(Clip c){return (c.episodeId>0?"ep"+c.episodeId:"av"+c.aid)+"_"+c.cid;}
    static File comments(Context context,Clip c){return new File(directory(context),stem(c)+".dm");}
    static String size(Context context,Clip c){
        long bytes=bytes(context,c);
        return bytes<=0?"":android.text.format.Formatter.formatShortFileSize(context,bytes);
    }
    static long bytes(Context context,Clip c){
        try{
            long bytes=owned(context,c.uri).length()+comments(context,c).length();
            if(!c.localAudio.isEmpty())bytes+=owned(context,c.localAudio).length();
            return bytes;
        }catch(IOException ignored){return 0;}
    }
    private static File owned(Context context,String address)throws IOException{
        Uri uri=Uri.parse(address);
        if(!"file".equals(uri.getScheme())||uri.getPath()==null)throw new IOException();
        File file=new File(uri.getPath()).getCanonicalFile();
        if(!directory(context).getCanonicalFile().equals(file.getParentFile()))throw new IOException();
        return file;
    }
    private static Clip saved(MainActivity a,String key){
        String json=a.lib.p.getString(key,null);
        if(json==null)return null;
        try{
            Clip c=Clip.decode(new JSONObject(json));
            if(!"local".equals(c.kind)||!key(c).equals(key)||owned(a,c.uri).length()<=0)return null;
            if(!c.localAudio.isEmpty()&&owned(a,c.localAudio).length()<=0)return null;
            if(!comments(a,c).isFile())c.cacheDanmaku=-1;
            return c;
        }catch(Exception invalid){return null;}
    }
    static List<Clip> list(MainActivity a){
        List<Clip> out=new ArrayList<>();
        for(String key:a.lib.p.getAll().keySet())if(key.startsWith(PREFIX)){
            Clip item=saved(a,key);if(item!=null)out.add(item);
        }
        out.sort((x,y)->Long.compare(y.recorded,x.recorded));return out;
    }
    static void remove(MainActivity a,List<Clip> clips){
        int deleted=0;
        SharedPreferences.Editor edit=a.lib.p.edit();
        for(Clip c:clips){
            try{
                if(updating.contains(key(c))||jobs.containsKey(key(c)))continue;
                File video=owned(a,c.uri),audio=c.localAudio.isEmpty()?null:owned(a,c.localAudio);
                for(File file:new File[]{comments(a,c),audio,video}){
                    if(file!=null&&file.exists()&&!file.delete())throw new IOException();
                }
                edit.remove(key(c));a.lib.localProgress(c.uri,0);deleted++;
            }catch(IOException ignored){}
        }
        edit.apply();changed();
        Ui.toast(a,deleted==clips.size()?"已删除 "+deleted+" 个缓存":"已删除 "+deleted+" 个，部分文件正在使用或无法删除");
    }
    static boolean updating(Clip clip){return updating.contains(key(clip));}
    static void updateComments(MainActivity a,Clip clip,Runnable done){
        updateComments(a,Collections.singletonList(clip),done);
    }
    static void updateComments(MainActivity a,List<Clip> clips,Runnable done){
        // Reserve only completed entries. Never join, resume or cancel a video download here.
        ArrayDeque<Clip> pending=new ArrayDeque<>();
        for(Clip clip:clips){
            String id=key(clip);
            if(clip.offlineVideo()&&a.lib.p.contains(id)&&!jobs.containsKey(id)&&updating.add(id))pending.add(clip);
        }
        if(pending.isEmpty()){Ui.toast(a,"没有可更新的弹幕");return;}
        int total=pending.size();
        Session actor=Session.active;
        class Batch {
            int success,lines;
            void next(){
                if(actor!=Session.active||a.isDestroyed()){
                    for(Clip c:pending)updating.remove(key(c));
                    changed();return;
                }
                if(pending.isEmpty()){
                    String result=success==0?"弹幕暂时无法更新，请稍后重试"
                            :total==1?(lines==0?"此视频暂无弹幕":"已缓存 "+lines+" 条弹幕")
                            :"已更新 "+success+" 个视频的弹幕"+(success<total?"，"+(total-success)+" 个失败":"");
                    Ui.toast(a,result);
                    if(success>0)done.run();
                    return;
                }
                Clip clip=pending.removeFirst();
                File out=comments(a,clip),temp=new File(out.getPath()+".part");
                Bili.load(()->DanmakuFile.write(temp,clip.duration,actor==null?"":actor.uid(),n->{
                    if(actor!=Session.active)throw new InterruptedIOException();
                    return Bili.danmaku(clip.cid,n);
                }),count->finish(clip,temp,out,count),why->finish(clip,temp,out,-1));
            }
            void finish(Clip clip,File temp,File out,int count){
                String id=key(clip);
                if(count>=0&&actor==Session.active&&a.lib.p.contains(id)&&temp.renameTo(out)){
                    clip.cacheDanmaku=count;
                    a.lib.p.edit().putString(id,clip.encode().toString()).apply();
                    success++;lines+=count;
                }else temp.delete();
                updating.remove(id);
                changed();next();
            }
        }
        changed();new Batch().next();
    }
    static String status(MainActivity a,Clip clip){
        Task task=jobs.get(key(clip));
        if(task!=null)return task.status();
        Clip file=saved(a,key(clip));
        return file==null?"":file.cacheQuality>0?"已缓存 · "+Quality.badge(file.cacheQuality):"已缓存";
    }
    private static String pendingKey(Clip c){return PENDING+stem(c);}
    private static String owner(){Session s=Session.active;return s==null?"":Clip.or(s.uid(),"");}
    // Persist only metadata. Restored jobs wait for an explicit resume on the original account.
    static void restore(MainActivity a){
        if(restored)return;
        restored=true;
        List<Task> entries=new ArrayList<>();
        for(Map.Entry<String,?> entry:a.lib.p.getAll().entrySet()){
            if(!entry.getKey().startsWith(PENDING))continue;
            try{
                JSONObject data=new JSONObject((String)entry.getValue());
                Clip clip=Clip.decode(data);int quality=data.getInt("downloadQuality");
                if(!pendingKey(clip).equals(entry.getKey())||clip.cid<=0||quality<=0||clip.noDownload
                        ||!"video".equals(clip.kind)||saved(a,key(clip))!=null)continue;
                Task task=new Task(a,clip,quality,data.getString("owner"),data.optLong("order"));
                task.expected=data.optLong("expectedBytes",-1);task.received=-1;
                task.commentsDone=data.optInt("commentsDone");task.commentCount=data.optInt("commentCount",1);
                lastOrder=Math.max(lastOrder,task.order);task.paused=true;task.actor=null;
                entries.add(task);
            }catch(Exception ignored){/* A malformed task cannot be resumed. */}
        }
        entries.sort(Comparator.comparingLong(t->t.order));
        for(Task task:entries)jobs.put(key(task.clip),task);
    }
    static final class Contents {
        final Map<String,Integer> qualities=new HashMap<>();
        long bytes;
        Contents(MainActivity a){
            for(Clip clip:list(a)){
                qualities.put(key(clip),clip.cacheQuality);
                bytes+=OfflineCache.bytes(a,clip);
            }
        }
    }
    static Task task(Clip c){return jobs.get(key(c));}
    static List<Task> tasks(){return new ArrayList<>(jobs.values());}
    static Task lead(){return active!=null?active:jobs.isEmpty()?null:jobs.values().iterator().next();}
    static void cancelTasks(List<Task> selected){
        if(selected.isEmpty())return;
        SharedPreferences.Editor edit=selected.get(0).preferences.edit();
        for(Task task:selected){
            if(jobs.get(key(task.clip))!=task||task.cancelled)continue;
            task.cancelled=true;
            edit.remove(pendingKey(task.clip));
            if(active==task){
                Call call=task.current;if(call!=null)call.cancel();
            }else{
                jobs.remove(key(task.clip));task.clearParts();
            }
        }
        edit.apply();next();changed();
    }
    static void watch(Runnable refresh){listeners.add(refresh);}
    static void unwatch(Runnable refresh){listeners.remove(refresh);}
    private static void changed(){for(Runnable refresh:new ArrayList<>(listeners))refresh.run();}
    static void watchProgress(Runnable r){progressListeners.add(r);}
    static void unwatchProgress(Runnable r){progressListeners.remove(r);}
    private static void progressChanged(){for(Runnable r:new ArrayList<>(progressListeners))r.run();}
    static void pauseAll(boolean pause){
        for(Task t:jobs.values()){
            if(t.stopping()||!t.user.equals(owner()))continue;
            if(pause)t.pauseJob();else t.queueJob();
        }
        next();changed();
    }
    static void add(MainActivity a,List<Clip> clips,int quality){
        restore(a);
        int count=0;
        SharedPreferences.Editor edit=a.lib.p.edit();
        for(Clip c:clips){
            if(quality<=0||c.cid<=0||!"video".equals(c.kind)||c.noDownload)continue;
            String key=key(c);
            if(jobs.containsKey(key)||saved(a,key)!=null)continue;
            Task task=new Task(a,c,quality,owner(),++lastOrder);
            edit.remove(key).putString(pendingKey(c),task.encode());jobs.put(key,task);count++;
        }
        edit.apply();
        Ui.toast(a,count==0?"没有可添加的分集":count==1?"已加入缓存队列":count+" 个分集已加入缓存队列");
        next();changed();
    }
    private static void next(){
        if(active!=null)return;
        for(Task task:jobs.values()){
            if(task.failed()||task.paused||task.cancelled)continue;
            if(task.actor!=Session.active){task.paused=true;task.actor=null;continue;}
            active=task;
            Bili.load(task::download,local->finish(task,local,""),why->finish(task,null,why));
            break;
        }
    }
    private static void finish(Task task,Clip local,String error){
        active=null;
        boolean discard=task.cancelled;
        if(task.actor!=Session.active)task.paused=true;
        task.actor=null;
        // Pause or sign-out can arrive between the worker's final rename and this UI callback.
        if(local!=null&&task.paused&&!discard){
            try{
                owned(task.context,local.uri).renameTo(task.part("video"));
                if(!local.localAudio.isEmpty())owned(task.context,local.localAudio).renameTo(task.part("audio"));
                comments(task.context,local).delete();
            }catch(IOException ignored){}
            local=null;
        }
        if(discard||local!=null){
            jobs.remove(key(task.clip));task.clearParts();
        }
        if(local!=null){
            if(discard){
                try{
                    owned(task.context,local.uri).delete();
                    if(!local.localAudio.isEmpty())owned(task.context,local.localAudio).delete();
                    comments(task.context,local).delete();
                }catch(IOException ignored){}
            }else{
                task.preferences.edit().remove(pendingKey(task.clip)).putString(key(local),local.encode().toString()).apply();
                Ui.toast(task.context,"缓存完成 · "+Quality.badge(local.cacheQuality)
                    +(local.cacheDanmaku<0?"，弹幕可稍后补存":""));
            }
        }else if(!discard&&!task.paused){
            task.error=error;Ui.toast(task.context,"缓存失败，"+error);
        }
        if(!discard&&local==null)task.received=-1;
        next();changed();
    }
    static final class Task {
        final Clip clip;
        final int quality;
        final String user;
        final long order;
        private final Context context;
        private final SharedPreferences preferences;
        private Session actor;
        private String error="";
        private volatile Call current;
        private volatile boolean cancelled,paused;
        private volatile String progress="准备中";
        private volatile long received,expected=-1;
        private volatile int commentsDone,commentCount=1;
        private volatile long speed;
        private long lastUpdate,lastBytes;

        Task(MainActivity a,Clip c,int q,String user,long order){
            clip=Clip.decode(c.encode());quality=q;context=a.getApplicationContext();
            this.user=user;this.order=order;preferences=a.lib.p;actor=Session.active;
        }
        String encode(){
            try{return clip.encode().put("downloadQuality",quality).put("owner",user).put("order",order)
                    .put("expectedBytes",expected).put("commentsDone",commentsDone).put("commentCount",commentCount).toString();}
            catch(org.json.JSONException invalid){throw new IllegalStateException(invalid);}
        }
        boolean failed(){return !error.isEmpty();}
        boolean paused(){return paused;}
        boolean stopping(){return cancelled||paused&&active==this;}
        long bytes(){
            if(received<0&&(paused||failed()))received=part("video").length()+part("audio").length();
            return Math.max(0,received);
        }
        int fraction(){return CacheFile.progress(bytes(),expected,commentsDone,commentCount);}
        String percent(){
            int n=fraction();
            return n<0?"":n/10+(n>990?"."+n%10:"")+"%";
        }
        String state(){
            if(cancelled)return "正在取消";
            if(stopping())return "正在暂停";
            if(failed())return "缓存失败";
            if(paused)return "已暂停";
            if(active!=this)return "等待缓存";
            return speed>0?android.text.format.Formatter.formatShortFileSize(context,speed)+"/s":progress;
        }
        String status(){
            String value=percent();
            String size=received>0&&(paused||failed()||value.isEmpty())?
                " · 已存 "+android.text.format.Formatter.formatShortFileSize(context,received):"";
            return (value.isEmpty()?"":value+" · ")+(failed()?error:state())+size;
        }
        // Save the total when it becomes known, never write preferences for individual buffers.
        private void measure(long bytes,long total){
            received=bytes;
            if(expected==total)return;
            expected=total;
            checkpoint();
        }
        private void checkpoint(){
            Bili.MAIN.post(()->{
                if(!cancelled&&jobs.get(key(clip))==this)
                    preferences.edit().putString(pendingKey(clip),encode()).apply();
            });
        }
        void pause(){
            pauseJob();changed();
        }
        private void pauseJob(){
            if(jobs.get(key(clip))!=this||cancelled||paused||failed())return;
            paused=true;
            if(active==this){Call call=current;if(call!=null)call.cancel();}
            else actor=null;
        }
        void resume(){
            if(!user.equals(owner())){Ui.toast(context,"请切回添加任务时的账号");return;}
            queueJob();
            next();changed();
        }
        private void queueJob(){
            if(jobs.get(key(clip))!=this||active==this||cancelled||!paused&&!failed())return;
            bytes();actor=Session.active;paused=false;error="";progress="正在恢复缓存";lastUpdate=0;speed=0;
        }
        private File part(String name){return new File(directory(context),stem(clip)+"."+name+".part");}
        private void clearParts(){
            DanmakuFile.clearSegments(part("dm"));
            for(String name:new String[]{"video","audio","dm"}){
                File file=part(name);file.delete();CacheFile.Partial.metadata(file).delete();
            }
        }
        void cancel(){
            cancelTasks(Collections.singletonList(this));
        }
        private void check()throws IOException{
            if(cancelled||paused||actor!=Session.active||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        }
        private Clip download()throws Exception{
            check();
            Streams manifest=Streams.cache(clip,quality);
            Streams.Track video=manifest.videos.get(quality);
            if(video==null)throw new Bili.Problem("当前分集没有 "+Quality.title(quality)+"，请重新选择画质");
            Streams.Track audio=manifest.audios.isEmpty()?null:manifest.audios.get(0);
            File dir=directory(context);
            if(!dir.isDirectory()&&!dir.mkdirs())throw new Bili.Problem("无法创建缓存目录");
            String stem=stem(clip);
            File picture=new File(dir,stem+".mp4"),sound=new File(dir,stem+".m4a");
            File tempVideo=part("video"),tempAudio=part("audio");
            File dm=comments(context,clip),tempDm=part("dm");
            boolean videoSaved=false,audioSaved=false,complete=false;
            try{
                CacheFile.Partial soundPart=audio==null?null:partial(audio,tempAudio,false);
                long audioSize=audio==null?0:soundPart.length()>0?soundPart.length():probe(audio);
                fetch(video,tempVideo,"视频",manifest.progressive,audioSize,soundPart==null?0:soundPart.offset);
                if(audio!=null)fetch(audio,tempAudio,"音频",false,tempVideo.length(),tempVideo.length());
                long bytes=tempVideo.length()+(audio==null?0:tempAudio.length());
                measure(bytes,bytes);speed=0;progress="缓存中";
                int seconds=manifest.duration>0?manifest.duration:clip.duration;
                commentCount=DanmakuFile.segments(seconds);
                int count=-1;
                try{
                    count=DanmakuFile.resume(tempDm,seconds,user,n->{
                        check();return Bili.danmaku(clip.cid,n);
                    },n->{
                        if(n<=commentsDone)return;
                        commentsDone=n;Bili.MAIN.post(OfflineCache::progressChanged);
                    });
                }catch(IOException unavailable){check();} // The media still plays if comments are unavailable.
                Chapters chapters=Chapters.NONE;
                if(clip.episodeId<=0&&!clip.bv.isEmpty()){
                    check();
                    try{chapters=Chapters.read(Bili.playerInfo(clip.bv,clip.cid));}
                    catch(Exception unavailable){check();} // Optional metadata must not invalidate completed media.
                }
                check();
                videoSaved=tempVideo.renameTo(picture);
                if(videoSaved&&audio!=null)audioSaved=tempAudio.renameTo(sound);
                if(!videoSaved||audio!=null&&!audioSaved)
                    throw new Bili.Problem("无法保存缓存文件");
                Clip file=Clip.decode(clip.encode());
                file.chapters=chapters;
                file.skips=manifest.skips.fallback(file.skips);
                file.kind="local";file.uri=Uri.fromFile(picture).toString();
                file.localAudio=audio==null?"":Uri.fromFile(sound).toString();
                file.position=0;file.recorded=System.currentTimeMillis()/1000;file.cacheQuality=quality;
                file.duration=seconds;
                if(count>=0&&tempDm.renameTo(dm))file.cacheDanmaku=count;
                complete=true;return file;
            }finally{
                tempDm.delete();
                if(!complete){
                    if(videoSaved)picture.renameTo(tempVideo);if(audioSaved)sound.renameTo(tempAudio);
                    if(commentsDone>0)checkpoint();
                }
            }
        }
        private Request.Builder request(String address,boolean progressive)throws IOException{
            if(!PlaybackPolicy.trustedMedia(address,clip.episodeId>0))throw new Bili.Problem("缓存地址不受支持");
            return new Request.Builder().url(address)
                .header("User-Agent",progressive?Bili.UA:PlaybackPolicy.WEB_PLAYER+" QingYing/"+BuildConfig.VERSION_NAME)
                .header("Origin",PlaybackPolicy.WEB_ORIGIN)
                .header("Referer",PlaybackPolicy.WEB_ORIGIN+"/")
                .header("Accept-Encoding","identity");
        }
        private long probe(Streams.Track audio)throws IOException{
            check();
            current=Transport.client.newCall(request(audio.at(0),false).header("Range","bytes=0-0").build());
            current.timeout().timeout(2,TimeUnit.SECONDS);
            check();
            try(Response r=current.execute()){
                return CacheFile.probeLength(r.code(),r.header("Content-Range"),r.body()==null?-1:r.body().contentLength());
            }catch(IOException unavailable){check();return -1;}
            finally{current=null;}
        }
        private CacheFile.Partial partial(Streams.Track track,File output,boolean progressive){
            String rendition=quality+":"+progressive+":"+track.id+":"+track.codec+":"+track.bps;
            return new CacheFile.Partial(output,rendition);
        }
        private void fetch(Streams.Track track,File output,String label,boolean progressive,long otherSize,long otherSaved)throws IOException{
            IOException last=null;
            for(String address:track.urls){
                check();
                CacheFile.Partial part=partial(track,output,progressive);
                if(part.complete())return;
                try{transfer(address,part,label,progressive,otherSize,otherSaved);return;}
                catch(IOException failure){check();last=failure;}
                finally{current=null;}
            }
            if(last instanceof Bili.Problem)throw last;
            throw new Bili.Problem(label+"下载中断，请重试");
        }
        private void transfer(String address,CacheFile.Partial part,String label,boolean progressive,long otherSize,long otherSaved)throws IOException{
            boolean ranged=part.start()>0;
            for(int hop=0;hop<4;){
                check();
                Request.Builder builder=request(address,progressive);
                if(ranged){
                    builder.header("Range","bytes="+part.start()+"-");
                    if(!part.validator().isEmpty())builder.header("If-Range",part.validator());
                }
                Request request=builder.build();
                current=Transport.client.newCall(request);check();
                try(Response response=current.execute()){
                    if(response.isRedirect()&&response.header("Location")!=null){
                        HttpUrl next=request.url().resolve(response.header("Location"));
                        if(next==null)throw new Bili.Problem("缓存地址跳转无效");
                        address=next.toString();hop++;continue;
                    }
                    check();
                    int code=response.code();ResponseBody body=response.body();
                    if(ranged&&(code==416||code==412)){ranged=false;continue;}
                    if(body==null||code!=200&&!(ranged&&code==206))
                        throw new Bili.Problem(label+"下载失败（HTTP "+code+"）");
                    String etag=response.header("ETag","");
                    if(!etag.startsWith("\"")||!etag.endsWith("\"")||etag.length()>512)etag="";
                    InputStream input=body.byteStream();
                    // Never append an ignored range, an inconsistent Content-Range, or a new entity.
                    if(code==206&&!part.matches(response.header("Content-Range"),body.contentLength(),etag,input)){
                        ranged=false;continue;
                    }
                    long offset=code==206?part.offset:0;
                    long length=offset>0?part.length():body.contentLength();
                    File output=part.file;
                    if(length-offset>output.getParentFile().getUsableSpace()+(offset==0?output.length():0))
                        throw new Bili.Problem("手机可用空间不足");
                    check();
                    if(offset>0&&output.length()!=offset)throw new IOException("Partial size changed");
                    try(FileOutputStream file=new FileOutputStream(output,offset>0)){
                        if(offset==0)part.save(length,etag);
                        measure(otherSaved+offset,CacheFile.combined(length,otherSize));
                        progress=offset>0?"续传中":"缓存中";
                        speed=0;lastUpdate=android.os.SystemClock.elapsedRealtime();lastBytes=offset;
                        Bili.MAIN.post(OfflineCache::progressChanged);
                        CacheFile.copy(input,file,offset,length,bytes->{
                            check();
                            received=otherSaved+bytes;
                            long now=android.os.SystemClock.elapsedRealtime();
                            if(now-lastUpdate>=350){
                                speed=(bytes-lastBytes)*1000/(now-lastUpdate);lastUpdate=now;lastBytes=bytes;
                                Bili.MAIN.post(OfflineCache::progressChanged);
                            }
                        });
                        file.getFD().sync();
                    }
                    if(length<0)part.save(output.length(),etag);
                    return;
                }
            }
            throw new Bili.Problem("缓存地址跳转次数过多");
        }
    }
}
