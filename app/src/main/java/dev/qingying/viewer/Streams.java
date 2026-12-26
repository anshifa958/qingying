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
    final List<Track> audios=new ArrayList<>();
    final Map<Integer,String> liveDirect=new HashMap<>();
    final Map<Integer,String> labels=new HashMap<>();
    boolean live,local,progressive;
    long roomId;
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
    static final class Track {
        final int id,bps;
        final String codec;
        final List<String> urls=new ArrayList<>();
        Track(int id,int bps,String codec){this.id=id;this.bps=bps;this.codec=codec;}
        String at(int i){return urls.get(Math.min(i,urls.size()-1));}
        void add(String url){add(url,false);}
        void add(String url,boolean episode){
            if(PlaybackPolicy.trustedMedia(url,episode)&&!urls.contains(url))urls.add(url);
        }
        static Track parse(JSONObject o,boolean episode){
            Track t=new Track(o.optInt("id"),o.optInt("bandwidth"),o.optString("codecs",""));
            t.add(Clip.or(Clip.field(o,"baseUrl"),Clip.field(o,"base_url")),episode);
            JSONArray backup=o.optJSONArray("backupUrl");if(backup==null)backup=o.optJSONArray("backup_url");
            if(backup!=null)for(int i=0;i<backup.length()&&i<4;i++)t.add(backup.optString(i,""),episode);
            return t;
        }
        int preference(){return codec.startsWith("avc")?4:codec.startsWith("hvc")||codec.startsWith("hev")?3:codec.startsWith("av01")?2:1;}
    }
    String label(int id,boolean compact){
        if(local)return "本地";
        if(live)return LiveQuality.label(id,labels);
        if(Quality.index(id)>0)return compact?Quality.badge(id):Quality.title(id);
        return labels.getOrDefault(id,Quality.title(id));
    }
    static Streams resolve(Clip clip,int target)throws Exception{
        if(clip.kind.equals("live"))return room(clip.aid,target);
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
        boolean season=clip.episodeId>0;
        String url=season?PlaybackPolicy.episodeRequest(clip.episodeId,clip.cid,target,false):
            PlaybackPolicy.VIDEO+"?bvid="+Uri.encode(clip.bv)+"&cid="+clip.cid+"&qn="+(target==Quality.BEST?127:target)+"&fnver=0&fnval=4048&fourk=1";
        JSONObject root=Bili.get(url);
        JSONObject data=root.optJSONObject(season?"result":"data");
        checkAccess(data,season);
        clip.noCast|=CastSource.restrictedSource(root)||CastSource.restrictedSource(data);
        return parseTracks(data,season,clip.cid);
    }
    static Streams cache(Clip clip,int quality)throws Exception{
        if(clip.noDownload)throw new Bili.Problem("此视频未开放缓存");
        boolean episode=clip.episodeId>0;
        JSONObject nav=Bili.playerResponse("/x/web-interface/nav");
        String mix;
        try{mix=LiveDanmakuAuth.mixinKey(nav);}
        catch(IllegalArgumentException invalid){throw new Bili.Problem("未获取到缓存请求参数，请重试");}
        JSONObject root=Bili.get(CacheRequest.request(clip.bv,clip.aid,clip.cid,clip.episodeId,
            quality,System.currentTimeMillis()/1000,mix));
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
    static Streams parseTracks(JSONObject data,boolean season,long cid)throws Exception{
        Streams s=new Streams();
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
            JSONArray videos=dash.optJSONArray("video"),audio=dash.optJSONArray("audio");
            MediaCodecList codecs=new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            if(videos!=null)for(int i=0;i<videos.length();i++){
                JSONObject rep=videos.optJSONObject(i);if(rep==null||rep.optInt("id")<1)continue;
                Track t=Track.parse(rep,season);
                if(t.urls.isEmpty())continue;
                if(!supported(codecs,rep,t.codec)){s.unsupported.add(t.id);continue;}
                Track old=s.videos.get(t.id);
                if(old==null||t.preference()>old.preference()||t.preference()==old.preference()&&t.bps>old.bps)s.videos.put(t.id,t);
            }
            if(audio!=null)for(int i=0;i<audio.length();i++){
                JSONObject rep=audio.optJSONObject(i);if(rep==null)continue;
                Track t=Track.parse(rep,season);
                if(!t.urls.isEmpty()&&t.codec.startsWith("mp4a"))s.audios.add(t);
            }
            s.audios.sort((l,r)->Integer.compare(r.bps,l.bps));
            if(audio!=null&&audio.length()>0&&s.audios.isEmpty())throw new Bili.Problem("此音频格式暂不可用");
        }else{
            JSONArray flat=data.optJSONArray("durl");
            if(flat!=null&&flat.length()==1){
                JSONObject entry=flat.getJSONObject(0);
                Track t=new Track(data.optInt("quality",16),0,"mux");
                t.add(entry.optString("url"),season);JSONArray spare=entry.optJSONArray("backup_url");
                if(spare!=null)for(int i=0;i<spare.length();i++)t.add(spare.optString(i),season);
                if(!t.urls.isEmpty())s.videos.put(t.id,t);
            }
        }
        if(s.videos.isEmpty())throw new Bili.Problem(s.unsupported.isEmpty()?"暂无当前账号可播放的清晰度":"设备不支持此视频的编码");
        return s;
    }
    static void checkAccess(JSONObject data,boolean episode)throws Bili.Problem{
        if(data==null)throw new Bili.Problem("暂无可用播放源");
        if(data.optBoolean("is_drm")||data.optInt("is_drm")!=0)
            throw new Bili.Problem("当前客户端不支持此受保护的片源");
        if(data.optInt("is_preview")!=0||data.optBoolean("is_preview"))
            throw new Bili.Problem(episode?"此剧集需要相应的观看权益":"当前账号没有此视频的完整播放权限");
        if(data.optInt("code")!=0||data.optInt("error_code")!=0)
            throw new Bili.Problem("平台未授权播放当前内容");
    }
    /** Obtain the alternate format from the same account's player API. No CDN URL is rewritten. */
    static Streams mobile(Clip clip,int target)throws Exception{
        Streams ceiling=mp4(clip,127);
        int max=ceiling.videos.firstKey();
        if(target<=0||max<=target)return ceiling;
        int lower=Quality.floor(target,ceiling.advertised);
        Streams choice=mp4(clip,lower>0?lower:target);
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
        boolean episode=clip.episodeId>0;
        if(clip.cid<=0||!episode&&clip.bv.isEmpty())throw new Bili.Problem("当前视频不提供移动端播放格式");
        String path=episode?PlaybackPolicy.episodeRequest(clip.episodeId,clip.cid,q,true):
            PlaybackPolicy.VIDEO+"?bvid="+Uri.encode(clip.bv)+"&cid="+clip.cid+"&fnver=0&fnval=1&platform=html5&qn="+q;
        JSONObject response=Bili.get(path);
        JSONObject d=response.optJSONObject(episode?"result":"data");
        clip.noCast|=CastSource.restrictedSource(response)||CastSource.restrictedSource(d);
        return parseMp4(d,episode,clip.cid);
    }
    static Streams parseMp4(JSONObject d,boolean episode,long cid)throws Exception{
        if(episode&&d!=null&&(d.optInt("is_preview")!=0||d.optBoolean("is_preview")))
            throw new Bili.Problem("正片线路暂时无法读取，备用线路仅提供试看");
        checkAccess(d,episode);
        JSONArray list=d.optJSONArray("durl");
        if(list==null||list.length()!=1||!d.optString("format").startsWith("mp4"))throw new Bili.Problem("未提供兼容的移动端视频");
        JSONObject part=list.getJSONObject(0);
        Track track=new Track(d.optInt("quality",-1),0,"mux");
        if(episode&&PlaybackPolicy.truncated(d.optLong("timelength"),part.optLong("length")))
            throw new Bili.Problem("当前线路未提供完整正片");
        track.add(Clip.field(part,"url"),episode);
        JSONArray extra=part.optJSONArray("backup_url");
        if(extra!=null)for(int i=0;i<extra.length()&&i<4;i++)track.add(extra.optString(i),episode);
        if(track.id<1||track.urls.isEmpty())throw new Bili.Problem("没有可用的移动视频轨道");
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
        return parseRoom(room,Bili.get(LiveQuality.request(room,quality)).getJSONObject("data"));
    }
    static Streams room(long room,int desired)throws Exception{
        return room(room,desired,Streams::loadRoom);
    }
    static Streams room(long room,int desired,LiveSource source)throws Exception{
        return resolveLive(room,desired,source,null);
    }
    Streams changeLiveQuality(int desired,LiveSource source)throws Exception{
        if(!live||!advertised.contains(desired))throw new Bili.Problem("当前直播间未提供该画质");
        return resolveLive(roomId,desired,source,this);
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
    static Streams parseRoom(long room,JSONObject data)throws Bili.Problem{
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
                    s.addLiveCodec(g.optString("protocol_name"),format.optString("format_name"),codecs.optJSONObject(j));
            }
        }
        if(s.videos.isEmpty())throw new Bili.Problem("此直播间暂未提供兼容的 HTTPS 播放流");
        // Only use a direct stream when this response also supplies an HLS fallback at the same qn.
        s.liveDirect.keySet().retainAll(s.videos.keySet());
        return s;
    }
    private void addLiveCodec(String protocol,String format,JSONObject codec){
        if(codec==null)return;
        String name=codec.optString("codec_name");
        boolean direct="http_stream".equals(protocol)&&"flv".equals(format)&&"avc".equals(name);
        if(!direct&&!LiveQuality.compatible(protocol,name))return;
        int current=codec.optInt("current_qn");
        String base=codec.optString("base_url","");
        JSONArray hosts=codec.optJSONArray("url_info");
        if(current<=0||base.isEmpty()||hosts==null)return;
        Track track=new Track(current,0,direct?"flv":"hls");
        for(int i=0;i<hosts.length();i++){
            JSONObject entry=hosts.optJSONObject(i);if(entry==null)continue;
            track.add(entry.optString("host","")+base+entry.optString("extra",""));
        }
        if(track.urls.isEmpty())return;
        if(direct){liveDirect.putIfAbsent(current,track.at(0));return;}
        // accept_qn advertises choices. Only current_qn owns these short-lived HLS addresses.
        videos.putIfAbsent(current,track);
        JSONArray ids=codec.optJSONArray("accept_qn");
        int[] accepted=new int[ids==null?0:ids.length()];
        for(int i=0;i<accepted.length;i++)accepted[i]=ids.optInt(i);
        liveOptionsDeclared|=LiveQuality.addOptions(advertised,current,accepted);
    }
}
