package dev.qingying.viewer;

import android.content.Context;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.net.*;
import org.json.*;
import java.util.*;

/** Short-lived manifest of the streams actually returned for the current user and device. */
final class Streams {
    static final String VIDEO="quality_video", WIFI="quality_wifi", MOBILE="quality_mobile";
    final NavigableMap<Integer,Track> videos=new TreeMap<>(Collections.reverseOrder());
    // Preserve alternatives per actual tier. A receiver can support codecs the phone cannot.
    final NavigableMap<Integer,List<Track>> variants=new TreeMap<>(Collections.reverseOrder());
    // Only tracks accepted by the phone's decoder check participate in local recovery.
    private final Map<Integer,List<Track>> decodable=new HashMap<>();
    final List<Track> audios=new ArrayList<>();
    final Map<Integer,String> liveDirect=new HashMap<>();
    final Map<Integer,String> labels=new HashMap<>();
    boolean live,local,progressive,protectedPlayback;
    long roomId;
    private int requestedLiveTier;
    boolean liveOptionsDeclared;
    final NavigableSet<Integer> advertised=new TreeSet<>(Collections.reverseOrder());
    long resumeMs;
    EpisodeSkips skips=EpisodeSkips.NONE;
    int duration;
    final Set<Integer> unsupported=new HashSet<>();

    static boolean cellular(Context c){
        ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if(cm==null)return false;
        try{
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return n!=null&&(n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                 ||(!n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&cm.isActiveNetworkMetered()));
        }catch(SecurityException denied){return true;}
    }
    static int setting(Library lib,String key){
        if(!lib.p.contains(VIDEO)&&(lib.p.contains(WIFI)||lib.p.contains(MOBILE))){
            String legacy=lib.p.contains(WIFI)?WIFI:MOBILE;
            lib.p.edit().putInt(VIDEO,lib.p.getInt(legacy,lib.number(VIDEO))).apply();
        }
        return lib.number(VIDEO);
    }
    static int liveSetting(Library lib){return lib.number(LiveQuality.DEFAULT);}
    static String network(Context c){return cellular(c)?MOBILE:WIFI;}
    static boolean unmeteredWifi(Context c){
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        if(cm==null)return false;
        try{
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return n!=null&&n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                &&!n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                &&n.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        }catch(SecurityException denied){return false;}
    }
    // Keep the lookup on the returned tracks. A speculative or abandoned request must
    // never replace the information for the source that is actually playing.
    record Origin(String path,String order){
        static final Origin VIDEO=new Origin(PlaybackPolicy.VIDEO,"");
        static final Origin LIVE=new Origin(java.net.URI.create(LiveQuality.PLAY_INFO).getPath(),"");
        String describe(){
            return "实际接口    WBI\n"+path+"\n回落顺序    "+(order.isEmpty()?"未回落":order);
        }
    }
    Streams from(Origin origin){
        for(Track t:videos.values())t.origin=origin;
        for(List<Track> group:decodable.values())for(Track t:group)t.origin=origin;
        for(List<Track> group:variants.values())for(Track t:group)t.origin=origin;
        return this;
    }
    String lookupInfo(int quality){
        Track t=videos.get(quality);
        return t==null||t.origin==null?"":t.origin.describe();
    }
    static final class Track {
        private Origin origin;
        final int id,bps;
        int width,height;
        boolean noRelay;
        final String codec;
        String encoding="",container="";
        long liveBandwidth;
        final List<String> urls=new ArrayList<>();
        Track(int id,int bps,String codec){this.id=id;this.bps=bps;this.codec=codec;}
        String at(int i){return urls.get(Math.min(i,urls.size()-1));}
        void add(String url){add(url,false);}
        void add(String url,boolean episode){
            if(PlaybackPolicy.trustedMedia(url,episode)&&!urls.contains(url))urls.add(url);
        }
        private void addDash(String url,boolean episode){
            if(PlaybackPolicy.trustedDash(url,episode)&&!urls.contains(url))urls.add(url);
        }
        static Track parse(JSONObject o,boolean episode){
            Track t=new Track(o.optInt("id"),o.optInt("bandwidth"),o.optString("codecs",""));
            t.width=o.optInt("width");t.height=o.optInt("height");
            t.noRelay=CastSource.unplayable(o);
            t.addDash(Clip.or(Clip.field(o,"baseUrl"),Clip.field(o,"base_url")),episode);
            JSONArray backup=o.optJSONArray("backupUrl");if(backup==null)backup=o.optJSONArray("backup_url");
            if(backup!=null)for(int i=0;i<backup.length()&&i<4;i++)t.addDash(backup.optString(i,""),episode);
            return t;
        }
        String family(){
            if(!encoding.isEmpty())return encoding;
            if(codec.startsWith("avc")||codec.equals("hls"))return "avc";
            if(codec.startsWith("hvc")||codec.startsWith("hev"))return "hevc";
            if(codec.startsWith("av01"))return "av1";
            return codec;
        }
        static int preference(String family){return switch(family){case "av1"->4;case "hevc"->3;case "avc"->2;default->1;};}
        int preference(){return preference(family());}
        static String muxFamily(JSONObject data,JSONObject file){
            int code=file.optInt("video_codecid",file.optInt("codecid",data.optInt("video_codecid")));
            return switch(code){case 13->"av1";case 12->"hevc";case 7->"avc";default->"";};
        }
        String decoderKey(){return id+"/"+family();}
        String variant(){return id+"/"+family()+"/"+container;}
    }
    void rememberDecodable(Track t){
        decodable.computeIfAbsent(t.id,k->new ArrayList<>()).add(t);
        Track old=videos.get(t.id);
        if(old==null||preferred(t,old))videos.put(t.id,t);
    }
    private static boolean preferred(Track t,Track old){
        if("hls".equals(t.codec))return LiveQuality.prefer(t.liveBandwidth,old.liveBandwidth,t.preference(),old.preference())
            ||t.family().equals("hevc")&&t.family().equals(old.family())&&t.container.equals("fmp4")
                &&!old.container.equals("fmp4")&&t.liveBandwidth==old.liveBandwidth;
        return t.preference()>old.preference()||t.preference()==old.preference()&&t.bps>old.bps;
    }
    Track decoderChoice(int qn,Set<String> failed,boolean allowLower,java.util.function.Predicate<Track> usable){
        // videos is ordered by descending actual quality. A fresh manifest may reorder its codecs.
        for(Track current:videos.values()){
            if(current.id>qn||current.id<qn&&!allowLower)continue;
            Track best=null;
            for(Track t:decodable.getOrDefault(current.id,Collections.singletonList(current))){
                if(failed.contains(t.decoderKey())||!usable.test(t))continue;
                if(best==null||preferred(t,best))best=t;
            }
            if(best!=null)return best;
        }
        return null;
    }
    private void remember(Track t){
        List<Track> group=variants.computeIfAbsent(t.id,k->new ArrayList<>());
        for(int i=0;i<group.size();i++){
            Track old=group.get(i);
            if(old.variant().equals(t.variant())){
                if(old.noRelay&&!t.noRelay||old.noRelay==t.noRelay&&t.bps>old.bps)group.set(i,t);
                return;
            }
        }
        group.add(t);
    }
    List<Track> choices(int qn){
        List<Track> all=variants.get(qn);
        if(all!=null)return all;
        Track only=videos.get(qn);
        return only==null?Collections.emptyList():Collections.singletonList(only);
    }
    Set<Integer> castTiers(){
        TreeSet<Integer> tiers=new TreeSet<>(Collections.reverseOrder());
        tiers.addAll(videos.keySet());tiers.addAll(variants.keySet());
        return tiers;
    }
    String label(int id,boolean compact){
        if(local)return "本地";
        if(live){
            String name=LiveQuality.label(id,labels);
            if(compact)return name;
            // accept_qn alone does not tell us the dimensions of a different tier.
            Track size=null;
            for(Track t:choices(id)){
                if(t.width<=0||t.height<=0)return name;
                if(size!=null&&(size.width!=t.width||size.height!=t.height))return name;
                size=t;
            }
            return size==null?name:LiveQuality.withSize(name,size.width,size.height);
        }
        if(Quality.index(id)>0)return compact?Quality.badge(id):Quality.title(id);
        return labels.getOrDefault(id,Quality.title(id));
    }
    static Streams resolve(Clip clip,int target)throws Exception{
        return resolve(clip,target,new PlaybackLookup());
    }
    private static Streams resolve(Clip clip,int target,PlaybackLookup opening)throws Exception{
        if(clip.kind.equals("live"))return room(clip.aid,target,(id,qn)->loadRoom(id,qn,opening));
        if(clip.kind.equals("local")){
            String scheme=Uri.parse(clip.uri).getScheme();
            if(!"content".equals(scheme)&&!"file".equals(scheme))throw new Bili.Problem("本机视频授权无效");
            Streams s=new Streams();s.local=true;
            Track track=new Track(1,0,"local");track.urls.add(clip.uri);s.videos.put(1,track);
            if(!clip.localAudio.isEmpty()){
                if(!"file".equals(scheme)||!"file".equals(Uri.parse(clip.localAudio).getScheme()))
                    throw new Bili.Problem("缓存音轨无效");
                Track audio=new Track(1,0,"local");audio.urls.add(clip.localAudio);s.audios.add(audio);
            }
            return s;
        }
        if(clip.cid<=0||clip.bv.isEmpty()&&clip.episodeId<=0)throw new Bili.Problem("未获取到视频分集，请重试");
        if(clip.episodeId>0)return EpisodePlayback.load(clip,target,false,opening);
        JSONObject root=playUrl(clip,target,false,opening);
        JSONObject data=root.optJSONObject("data");
        boolean protectedPlayback=onlineAccess(data,false,Session.active!=null);
        clip.noCast|=CastSource.restrictedSource(root)||CastSource.restrictedSource(data);
        return parseTracks(data,false,clip.cid,protectedPlayback).from(Origin.VIDEO);
    }
    private static JSONObject playUrl(Clip clip,int qn,boolean mp4,PlaybackLookup opening)throws Exception{
        return Bili.webPlayback(opening,(mix,now)->PlaybackPolicy.videoRequest(clip.bv,clip.cid,qn,mp4,mix,now));
    }
    static Streams cache(Clip clip,int quality)throws Exception{
        if(clip.noDownload)throw new Bili.Problem("此视频未开放缓存");
        boolean episode=clip.episodeId>0;
        JSONObject root=Bili.webRead((mix,now)->CacheRequest.request(clip.bv,clip.aid,clip.cid,clip.episodeId,
            quality,now,mix));
        JSONObject data=root.optJSONObject(episode?"result":"data");
        checkAccess(data,episode);
        if(OfflineCache.restricted(data.optJSONObject("rights")))throw new Bili.Problem("此视频未开放缓存");
        EpisodeSkips markers=episode?EpisodeSkips.read(data):EpisodeSkips.NONE;
        if(episode&&data.optJSONObject("video_info")!=null)data=data.optJSONObject("video_info");
        checkAccess(data,episode);
        if(OfflineCache.restricted(data.optJSONObject("rights"))||OfflineCache.restricted(data))
            throw new Bili.Problem("此视频未开放缓存");
        if(PlaybackPolicy.truncated(clip.duration*1000L,data.optLong("timelength")))
            throw new Bili.Problem("此线路仅提供视频片段，无法缓存");
        if(data.optJSONObject("dash")==null){
            Streams file=parseMp4(data,episode,clip.cid);
            if(PlaybackPolicy.truncated(clip.duration*1000L,data.getJSONArray("durl").getJSONObject(0).optLong("length")))
                throw new Bili.Problem("此线路仅提供视频片段，无法缓存");
            file.skips=file.skips.fallback(markers);return file;
        }
        Streams file=parseTracks(data,episode,clip.cid);
        file.skips=file.skips.fallback(markers);return file;
    }
    // A broken or unsupported track list can use a compatible episode API. Entitlement,
    // preview and license failures are deliberately separate.
    static final class IncompatibleTracks extends Bili.Problem{
        IncompatibleTracks(String reason){super(reason);}
    }
    static Streams parseTracks(JSONObject data,boolean season,long cid)throws Exception{
        return parseTracks(data,season,cid,false);
    }
    static Streams parseTracks(JSONObject data,boolean season,long cid,boolean protectedPlayback)throws Exception{
        Streams s=new Streams();
        s.protectedPlayback=protectedPlayback;
        if(season)s.skips=EpisodeSkips.read(data);
        if(data.optLong("last_play_cid")==cid)s.resumeMs=Math.max(0L,data.optLong("last_play_time"));
        s.duration=(int)(data.optLong("timelength")/1000L);
        JSONArray formats=data.optJSONArray("support_formats");
        if(formats!=null)for(int i=0;i<formats.length();i++){
            JSONObject f=formats.optJSONObject(i);if(f==null)continue;
            String name=Clip.or(Clip.field(f,"new_description"),Clip.field(f,"display_desc"));
            if(!name.isEmpty())s.labels.put(f.optInt("quality"),name);
        }
        JSONObject dash=data.optJSONObject("dash");
        if(dash!=null){
            // An authenticated episode can contain several independent representations.
            // Preserve per-track restrictions. CastHls also checks both original initialization
            // segments before starting a server and rejects encrypted tracks.
            boolean noRelay=CastSource.unplayable(dash)||CastSource.unplayable(data.optJSONObject("rights"))
                ||(!protectedPlayback&&CastSource.unplayable(data));
            JSONArray videos=dash.optJSONArray("video"),audio=dash.optJSONArray("audio");
            MediaCodecList codecs=new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            if(videos!=null)for(int i=0;i<videos.length();i++){
                JSONObject rep=videos.optJSONObject(i);if(rep==null||rep.optInt("id")<1)continue;
                Track t=Track.parse(rep,season);t.noRelay|=noRelay;
                if(t.urls.isEmpty())continue;
                if(CastHls.videoCodec(t.codec))s.remember(t);
                if(!supported(codecs,rep,t.codec)){s.unsupported.add(t.id);continue;}
                s.rememberDecodable(t);
            }
            if(audio!=null)for(int i=0;i<audio.length();i++){
                JSONObject rep=audio.optJSONObject(i);if(rep==null)continue;
                Track t=Track.parse(rep,season);t.noRelay|=noRelay;
                if(!t.urls.isEmpty()&&t.codec.startsWith("mp4a"))s.audios.add(t);
            }
            s.audios.sort((l,r)->Integer.compare(r.bps,l.bps));
            if(audio!=null&&audio.length()>0&&s.audios.isEmpty())throw new IncompatibleTracks("此音频格式暂不可用");
        }else{
            JSONArray flat=data.optJSONArray("durl");
            if(flat!=null&&flat.length()==1){
                JSONObject entry=flat.getJSONObject(0);
                Track t=new Track(data.optInt("quality",16),0,"mux");
                t.encoding=Track.muxFamily(data,entry);
                t.noRelay=CastSource.unplayable(data)||CastSource.unplayable(entry);
                t.add(entry.optString("url"),season);JSONArray spare=entry.optJSONArray("backup_url");
                if(spare!=null)for(int i=0;i<spare.length();i++)t.add(spare.optString(i),season);
                if(!t.urls.isEmpty())s.videos.put(t.id,t);
            }
        }
        if(s.videos.isEmpty())throw new IncompatibleTracks(s.unsupported.isEmpty()?"暂无当前账号可播放的清晰度":"设备不支持此视频的编码");
        return s;
    }
    static void checkEntitlement(JSONObject data,boolean episode)throws Bili.Problem{
        if(data==null)throw new Bili.Problem("暂无可用播放源");
        if(data.optInt("is_preview")!=0||data.optBoolean("is_preview"))
            throw new Bili.Problem(episode?"此剧集需要相应的观看权益":"当前账号没有此视频的完整播放权限");
        if(data.optInt("code")!=0||data.optInt("error_code")!=0||!Clip.field(data,"v_voucher").isEmpty())
            throw new Bili.Problem("平台未授权播放当前内容");
    }
    static boolean drm(JSONObject data){
        return data!=null&&(data.optBoolean("is_drm")||data.optInt("is_drm")!=0);
    }
    // Only an authorized, signed-in online episode can use the platform DRM session.
    // Direct MP4 and downloads stay strict. Relay checks the original tracks separately.
    static boolean onlineAccess(JSONObject data,boolean episode,boolean loggedIn)throws Bili.Problem{
        checkEntitlement(data,episode);
        JSONObject dash=data.optJSONObject("dash"),rights=data.optJSONObject("rights");
        if(rights!=null)checkEntitlement(rights,episode);
        if(dash!=null)checkEntitlement(dash,episode);
        if(!drm(data)&&!drm(dash)&&!drm(rights))return false;
        if(!episode||!loggedIn||dash==null||dash.optJSONArray("video")==null||dash.optJSONArray("video").length()==0)
            throw new Bili.Problem("当前客户端不支持此受保护的片源");
        return true;
    }
    static void checkAccess(JSONObject data,boolean episode)throws Bili.Problem{
        checkEntitlement(data,episode);
        if(drm(data)||drm(data.optJSONObject("rights"))||drm(data.optJSONObject("dash")))
            throw new Bili.Problem("当前客户端不支持此受保护的片源");
    }
    interface VideoSource {Streams load(Clip clip,int quality,boolean progressive)throws Exception;}
    static Streams loadVideo(Clip clip,int quality,boolean progressive)throws Exception{
        return progressive?mp4(clip,quality):resolve(clip,quality,null);
    }
    // A renewal uses one request for the actual track. A menu entry alone has no playable URL.
    static Streams renewVideo(Clip clip,int selected,boolean progressive,VideoSource source)throws Exception{
        Streams fresh=source.load(clip,selected,progressive);
        Track track=fresh.videos.get(selected);
        if(track==null||track.urls.isEmpty())throw new Bili.Problem("当前视频画质暂不可用");
        return fresh;
    }
    static Streams renewCastVideo(Clip clip,int selected,boolean progressive)throws Exception{
        Streams fresh=loadVideo(clip,selected,progressive);
        for(Track track:fresh.choices(selected))if(!track.noRelay&&!track.urls.isEmpty())return fresh;
        throw new Bili.Problem("当前投屏画质暂不可用");
    }
    /** Obtain the alternate format from the same account's player API. No CDN URL is rewritten. */
    static Streams mobile(Clip clip,int target)throws Exception{
        PlaybackLookup opening=new PlaybackLookup();
        Streams ceiling=mp4(clip,127,opening);
        int max=ceiling.videos.firstKey();
        if(target<=0||max<=target)return ceiling;
        int lower=Quality.floor(target,ceiling.advertised);
        Streams choice=mp4(clip,lower>0?lower:target,opening);
        if(choice.videos.firstKey()<=target){
            ceiling.videos.putAll(choice.videos);
            ceiling.advertised.addAll(choice.videos.keySet());
            if(ceiling.resumeMs==0)ceiling.resumeMs=choice.resumeMs;
        }else{
            // Neither request produced a stream at or below the cap. Ask before using a higher one.
            ceiling.videos.putAll(choice.videos);
            ceiling.advertised.removeIf(q->q<=target);
            ceiling.advertised.addAll(choice.videos.keySet());
        }
        return ceiling;
    }
    static Streams mp4(Clip clip,int q)throws Exception{
        return mp4(clip,q,null);
    }
    private static Streams mp4(Clip clip,int q,PlaybackLookup opening)throws Exception{
        boolean episode=clip.episodeId>0;
        if(clip.cid<=0||!episode&&clip.bv.isEmpty())throw new Bili.Problem("当前视频不提供移动端播放格式");
        if(episode)return EpisodePlayback.load(clip,q,true,opening);
        JSONObject response=playUrl(clip,q,true,opening);
        JSONObject d=response.optJSONObject("data");
        clip.noCast|=CastSource.restrictedSource(response)||CastSource.restrictedSource(d);
        return parseMp4(d,episode,clip.cid).from(Origin.VIDEO);
    }
    static Streams parseMp4(JSONObject d,boolean episode,long cid)throws Exception{
        if(episode&&d!=null&&(d.optInt("is_preview")!=0||d.optBoolean("is_preview")))
            throw new Bili.Problem("正片线路暂时无法读取，备用线路仅提供试看");
        checkAccess(d,episode);
        JSONArray list=d.optJSONArray("durl");
        if(list==null||list.length()!=1||!d.optString("format").startsWith("mp4"))throw new IncompatibleTracks("未提供兼容的移动端视频");
        JSONObject part=list.getJSONObject(0);
        Track track=new Track(d.optInt("quality",-1),0,"mux");
        track.encoding=Track.muxFamily(d,part);
        track.noRelay=CastSource.unplayable(d)||CastSource.unplayable(part);
        if(episode&&PlaybackPolicy.truncated(d.optLong("timelength"),part.optLong("length")))
            throw new Bili.Problem("当前线路未提供完整正片");
        track.add(Clip.field(part,"url"),episode);
        JSONArray extra=part.optJSONArray("backup_url");
        if(extra!=null)for(int i=0;i<extra.length()&&i<4;i++)track.add(extra.optString(i),episode);
        if(track.id<1||track.urls.isEmpty())throw new IncompatibleTracks("没有可用的移动视频轨道");
        Streams s=new Streams();s.progressive=true;s.videos.put(track.id,track);s.advertised.add(track.id);
        if(episode)s.skips=EpisodeSkips.read(d);
        s.duration=(int)(d.optLong("timelength")/1000);
        JSONArray ids=d.optJSONArray("accept_quality");
        if(ids!=null)for(int i=0;i<ids.length();i++){
            int id=ids.optInt(i);
            if(id>0&&id<=track.id)s.advertised.add(id);
        }
        if(d.optLong("last_play_cid")==cid)s.resumeMs=d.optLong("last_play_time");
        return s;
    }
    private static boolean supported(MediaCodecList list,JSONObject data,String codec){
        String mime=codec.startsWith("avc")?"video/avc":codec.startsWith("hvc")||codec.startsWith("hev")?"video/hevc":
            codec.startsWith("av01")?"video/av01":codec.startsWith("dv")?"video/dolby-vision":null;
        if(mime==null)return false;
        int w=data.optInt("width"),h=data.optInt("height");
        try{
            MediaFormat f=w>0&&h>0?MediaFormat.createVideoFormat(mime,w,h):new MediaFormat();
            f.setString(MediaFormat.KEY_MIME,mime);return list.findDecoderForFormat(f)!=null;
        }catch(RuntimeException ignored){return "video/avc".equals(mime);}
    }
    interface LiveSource {Streams load(long room,int quality)throws Exception;}
    static Streams loadRoom(long room,int quality)throws Exception{
        return loadRoom(room,quality,null);
    }
    private static Streams loadRoom(long room,int quality,PlaybackLookup opening)throws Exception{
        return loadRoom(room,quality,opening,false);
    }
    static Streams castRoom(long room,int quality)throws Exception{
        return loadRoom(room,quality,new PlaybackLookup(),true);
    }
    private static Streams loadRoom(long room,int quality,PlaybackLookup opening,boolean cast)throws Exception{
        JSONObject data=Bili.webPlayback(opening,(mix,now)->LiveQuality.request(room,quality,mix,now)).getJSONObject("data");
        Streams result=cast?parseRoom(room,data,(name,width,height)->true):parseRoom(room,data);
        result.requestedLiveTier=quality;
        return result.from(Origin.LIVE);
    }
    // Snapshot menu data on the UI thread. Do not retain short-lived addresses returned
    // while checking another tier, or modify active playback or the recovery ladder.
    record LiveMenu(long room,boolean cast,SortedMap<Integer,String> available,List<Integer> missing){
        SortedMap<Integer,String> verify(){
            PlaybackLookup budget=PlaybackLookup.menu();
            return verify((id,qn)->loadRoom(id,qn,budget,cast));
        }
        SortedMap<Integer,String> verify(LiveSource source){
            SortedMap<Integer,String> result=new TreeMap<>(available);
            for(int id:missing){
                if(Thread.currentThread().isInterrupted())break;
                if(result.containsKey(id))continue;
                try{
                    Streams fresh=source.load(room,id);
                    if(!fresh.live||fresh.roomId!=room)break;
                    for(int tier:missing)if(fresh.liveTrack(tier,cast))result.put(tier,fresh.label(tier,false));
                }catch(Exception failed){
                    if(failed instanceof InterruptedException)Thread.currentThread().interrupt();
                    break;
                }
            }
            return result;
        }
    }
    private boolean liveTrack(int id,boolean cast){
        if(!cast)return videos.containsKey(id)&&!videos.get(id).urls.isEmpty();
        for(Track t:choices(id))if(!t.noRelay&&!t.urls.isEmpty()&&"hls".equals(t.codec))return true;
        return false;
    }
    LiveMenu liveMenu(boolean cast,int current){
        SortedMap<Integer,String> available=new TreeMap<>(Collections.reverseOrder());
        List<Integer> missing=new ArrayList<>();
        available.put(current,label(current,false));
        for(int id:cast?castTiers():videos.keySet())if(liveTrack(id,cast))available.put(id,label(id,false));
        for(int id:advertised)if(id!=requestedLiveTier&&!available.containsKey(id))missing.add(id);
        return new LiveMenu(roomId,cast,available,missing);
    }
    static Streams room(long room,int desired,LiveSource source)throws Exception{
        return resolveLive(room,desired,source,null);
    }
    Streams changeLiveQuality(int desired,LiveSource source)throws Exception{
        if(!live||!advertised.contains(desired))throw new Bili.Problem("当前直播间未提供该画质");
        return resolveLive(roomId,desired,source,this);
    }
    // Fetch just the missing tier. The cast controller advances the ceiling, so
    // retrying an advertised tier here would skip or duplicate its next attempt.
    Streams castFallback(int desired,LiveSource source)throws Exception{
        if(!live||!advertised.contains(desired))throw new Bili.Problem("当前直播间未提供该画质");
        Streams fresh;
        try{fresh=source.load(roomId,desired);}
        catch(java.io.IOException error){
            if(error instanceof Bili.Problem||Thread.currentThread().isInterrupted()
                ||Quality.floor(desired,castTiers())<=0)throw error;
            return this;
        }
        fresh.inheritLiveOptions(this);
        return fresh;
    }
    /** One lookup for the current room and tier. Automatic recovery must not change quality. */
    Streams renewLive(int selected,LiveSource source)throws Exception{
        Streams fresh=source.load(roomId,selected);
        fresh.inheritLiveOptions(this);
        if(!fresh.videos.containsKey(selected))throw new Bili.Problem("当前直播画质暂不可用");
        return fresh;
    }
    private static Streams resolveLive(long room,int desired,LiveSource source,Streams previous)throws Exception{
        Streams first=source.load(room,desired);
        if(previous!=null)first.inheritLiveOptions(previous);
        int lower=LiveQuality.retry(desired,first.videos.keySet(),first.advertised);
        if(lower<=0||Thread.currentThread().isInterrupted())return first;
        Streams fallback=source.load(room,lower);
        fallback.inheritLiveOptions(first);
        // A lower-tier response can list only its own tier and below. Keep the menu
        // from this same lookup, but never reuse its HLS addresses for another tier.
        fallback.advertised.addAll(first.advertised);
        return fallback;
    }
    private void inheritLiveOptions(Streams previous)throws Bili.Problem{
        if(!live||previous.roomId!=roomId)throw new Bili.Problem("直播间已变更，请重新进入");
        if(!liveOptionsDeclared){
            advertised.addAll(previous.advertised);
            liveOptionsDeclared=previous.liveOptionsDeclared;
        }
        for(Map.Entry<Integer,String> entry:previous.labels.entrySet())labels.putIfAbsent(entry.getKey(),entry.getValue());
    }
    interface Decoder {boolean supports(String codec,int width,int height);}
    private static boolean accelerated(String name,int width,int height){
        String mime="av1".equals(name)?"video/av01":"video/hevc";
        try{
            for(android.media.MediaCodecInfo info:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
                if(info.isEncoder())continue;
                if(android.os.Build.VERSION.SDK_INT>=29){
                    if(!info.isHardwareAccelerated())continue;
                }else{
                    String id=info.getName().toLowerCase(Locale.ROOT);
                    if(!id.startsWith("omx.")||id.startsWith("omx.google.")||id.contains(".sw."))continue;
                }
                for(String type:info.getSupportedTypes())if(type.equalsIgnoreCase(mime)){
                    android.media.MediaCodecInfo.VideoCapabilities caps=info.getCapabilitiesForType(type).getVideoCapabilities();
                    if(caps!=null&&(width<=0||height<=0||caps.isSizeSupported(width,height)))return true;
                }
            }
        }catch(RuntimeException ignored){}
        return false;
    }
    static Streams parseRoom(long room,JSONObject data)throws Bili.Problem{
        return parseRoom(room,data,Streams::accelerated);
    }
    static Streams parseRoom(long room,JSONObject data,Decoder decoder)throws Bili.Problem{
        if(data.optInt("live_status")!=1)throw new Bili.Problem("主播暂未开播");
        JSONObject info=data.optJSONObject("playurl_info");
        JSONObject result=info==null?null:info.optJSONObject("playurl");
        if(data.optBoolean("is_locked")||data.optBoolean("is_hidden")||result==null)
            throw new Bili.Problem("当前无法进入此直播间");
        Streams s=new Streams();s.live=true;
        s.roomId=data.optLong("room_id");
        if(s.roomId<=0)s.roomId=room;
        JSONArray qs=result.optJSONArray("g_qn_desc");
        if(qs!=null)for(int i=0;i<qs.length();i++){
            JSONObject q=qs.optJSONObject(i);if(q==null||q.optInt("qn")<=0)continue;
            String desc=q.optString("desc","").trim();
            if(!desc.isEmpty()&&!"null".equalsIgnoreCase(desc))s.labels.put(q.optInt("qn"),desc);
        }
        JSONArray stream=result.optJSONArray("stream");
        if(stream!=null)for(int i=0;i<stream.length();i++){
            JSONObject g=stream.optJSONObject(i);if(g==null)continue;
            JSONArray formats=g.optJSONArray("format");
            if(formats!=null)for(int k=0;k<formats.length();k++){
                JSONObject format=formats.optJSONObject(k);if(format==null)continue;
                JSONArray codecs=format.optJSONArray("codec");
                if(codecs!=null)for(int j=0;j<codecs.length();j++)
                    s.addLiveCodec(g.optString("protocol_name"),format.optString("format_name"),codecs.optJSONObject(j),decoder);
            }
        }
        if(s.videos.isEmpty())throw new Bili.Problem("此直播间暂未提供兼容的 HTTPS 播放流");
        if(CastSource.unplayable(data)||CastSource.unplayable(info)||CastSource.unplayable(result))
            for(List<Track> group:s.variants.values())for(Track t:group)t.noRelay=true;
        // Only use a direct stream when this response also supplies an HLS fallback at the same qn.
        s.liveDirect.keySet().retainAll(s.videos.keySet());
        return s;
    }
    private void addLiveCodec(String protocol,String format,JSONObject codec,Decoder decoder){
        if(codec==null)return;
        String name=codec.optString("codec_name");
        boolean direct="http_stream".equals(protocol)&&"flv".equals(format)&&"avc".equals(name);
        if(!direct&&!LiveQuality.compatible(protocol,name))return;
        if(!"avc".equals(name)&&!"fmp4".equals(format)&&!("hevc".equals(name)&&"ts".equals(format)))return;
        if(codec.optInt("drm")!=0||codec.optBoolean("drm")||drm(codec))return;
        int current=codec.optInt("current_qn");
        String base=codec.optString("base_url","");
        JSONArray hosts=codec.optJSONArray("url_info");
        if(current<=0||base.isEmpty()||hosts==null)return;
        Track track=new Track(current,0,direct?"flv":"hls");
        track.encoding=name;track.container=format;
        JSONObject meta=codec.optJSONObject("media_info");
        if(meta!=null){
            track.width=meta.optInt("width");track.height=meta.optInt("height");
            track.liveBandwidth=meta.optLong("realtime_avg_bw");
        }
        track.noRelay=CastSource.unplayable(codec);
        for(int i=0;i<hosts.length();i++){
            JSONObject entry=hosts.optJSONObject(i);if(entry==null)continue;
            track.add(entry.optString("host","")+base+entry.optString("extra",""));
        }
        if(track.urls.isEmpty())return;
        if(direct){liveDirect.putIfAbsent(current,track.at(0));return;}
        remember(track);
        if(!name.startsWith("avc")&&!decoder.supports(name,track.width,track.height))return;
        // accept_qn advertises choices. Only current_qn owns these short-lived HLS addresses.
        rememberDecodable(track);
        JSONArray ids=codec.optJSONArray("accept_qn");
        int[] accepted=new int[ids==null?0:ids.length()];
        for(int i=0;i<accepted.length;i++)accepted[i]=ids.optInt(i);
        liveOptionsDeclared|=LiveQuality.addOptions(advertised,current,accepted);
    }
}
