package dev.qingying.viewer;

import org.json.*;
import java.util.*;

/** A receiver needs a complete, muxed representation. Never send cookies or a DASH video-only track. */
final class CastSource {
    final String url,quality,codec;
    final List<String> urls;
    final int duration,qn;
    private CastSource(List<String> urls,int qn,int duration,String codec){
        this.codec=codec;
        this.urls=Collections.unmodifiableList(urls);url=urls.isEmpty()?"":urls.get(0);
        this.qn=qn;quality=qn>0?Quality.badge(qn):"原画";this.duration=duration;
    }
    boolean direct(){return !urls.isEmpty();}
    static CastSource relayOnly(int duration){return new CastSource(Collections.emptyList(),0,Math.max(0,duration),"");}
    // A failed TV lookup says nothing about the independently opened phone stream.
    // No URL, token or quality from the rejected response is ever used for forwarding.
    static CastSource prepare(Clip c,int qn,int duration,boolean phoneOnly)throws Exception{
        return lookup(c,qn,duration,phoneOnly,()->Bili.television(c,qn,new PlaybackLookup()));
    }
    CastSource renew(Clip c)throws Exception{
        CastSource fresh=lookup(c,qn,duration,qn<=0,()->Bili.television(c,qn,PlaybackLookup.single()));
        return fresh.qn==qn?fresh:relayOnly(duration);
    }
    interface TvRequest {JSONObject read()throws Exception;}
    static CastSource lookup(Clip c,int qn,int duration,boolean phoneOnly,TvRequest request)throws Exception{
        if("live".equals(c.kind))return relayOnly(0);
        if(phoneOnly||c.noCast||c.cid<=0||c.episodeId<=0&&c.aid<=0)return relayOnly(duration);
        try{
            JSONObject result=Bili.checked(request.read());
            if(!blocked(result))return parse(c,result.optJSONObject("data"),qn,duration);
        }catch(Exception unavailable){
            // A cancelled selection must never start a relay. A TV timeout, on the other
            // hand, does not invalidate the current account's independently opened stream.
            if(unavailable instanceof InterruptedException||unavailable instanceof java.util.concurrent.CancellationException
                ||Thread.currentThread().isInterrupted())throw unavailable;
        }
        return relayOnly(duration);
    }
    private static boolean flag(JSONObject data,String key,boolean fallback){
        return data.optBoolean(key,data.optInt(key,fallback?1:0)!=0);
    }
    static boolean restricted(JSONObject data){
        return data!=null&&(flag(data,"no_cast",false)||flag(data,"no_projection",false)
            ||!flag(data,"allow_cast",true)||!flag(data,"allow_projection",true)||!flag(data,"allow_project",true));
    }
    static boolean restrictedSource(JSONObject data){
        if(data==null)return false;
        if(restricted(data)||restricted(data.optJSONObject("rights")))return true;
        JSONArray files=data.optJSONArray("durl");
        if(files!=null)for(int i=0;i<files.length();i++){
            JSONObject file=files.optJSONObject(i);
            if(file!=null&&(restricted(file)||restricted(file.optJSONObject("rights"))))return true;
        }
        return false;
    }
    private static boolean protectedMedia(JSONObject data){
        return data!=null&&(flag(data,"is_preview",false)||flag(data,"is_drm",false)
            ||data.optInt("error_code")!=0||!Clip.field(data,"v_voucher").isEmpty());
    }
    static boolean unplayable(JSONObject data){
        return data!=null&&(protectedMedia(data)||protectedMedia(data.optJSONObject("rights")));
    }
    static boolean blocked(JSONObject data){
        return unplayable(data)||data!=null&&(restricted(data)||restricted(data.optJSONObject("rights")));
    }
    static String request(Clip c,int qn){
        boolean ep=c.episodeId>0;
        long id=ep?c.episodeId:c.aid;
        if(c.cid<=0||id<=0)throw new IllegalArgumentException();
        return "/x/tv/playurl?cid="+c.cid+"&object_id="+id+"&playurl_type="+(ep?2:1)+
            "&is_proj=1&platform=android&protocol=0&fourk=1&qn="+(qn>0?qn:80);
    }
    static CastSource parse(Clip c,JSONObject data,int qn,int length)throws Exception{
        if(data!=null&&flag(data,"is_preview",false))
            throw new Bili.Problem("投屏线路只提供试看，无法直投完整视频");
        Streams.checkAccess(data,c.episodeId>0);
        if(c.noCast||blocked(data))throw new Bili.Problem("此视频未开放投屏");
        JSONArray list=data.optJSONArray("durl");
        JSONObject file=list!=null&&list.length()==1?list.optJSONObject(0):null;
        String format=Clip.field(data,"format").toLowerCase(Locale.ROOT);
        if(file==null||!format.startsWith("mp4"))throw new Bili.Problem("当前清晰度没有适合电视的完整音视频");
        if(blocked(file))throw new Bili.Problem("此视频未开放投屏");
        long full=length*1000L,actual=file.optLong("length"),reported=data.optLong("timelength");
        if(PlaybackPolicy.truncated(full,reported)||PlaybackPolicy.truncated(Math.max(reported,full),actual)
            ||c.episodeId>0&&(actual<=0&&reported<=0))throw new Bili.Problem("当前线路只提供片段，无法投屏整集");
        int quality=data.optInt("quality");
        if(quality<=0||qn>0&&quality>qn)throw new Bili.Problem("没有符合当前画质设置的投屏线路");
        List<String> urls=new ArrayList<>();
        String primary=Clip.or(Clip.field(file,"url"),Clip.or(Clip.field(file,"base_url"),Clip.field(file,"baseUrl")));
        JSONArray extra=file.optJSONArray("backup_url");
        if(extra==null)extra=file.optJSONArray("backupUrl");
        int count=extra==null?0:Math.min(4,extra.length());
        for(int i=-1;i<count&&urls.size()<3;i++){
            String raw=i<0?primary:extra.optString(i,"");
            String safe=PlaybackPolicy.castAddress(raw,c.episodeId>0);
            if(!safe.isEmpty()&&!urls.contains(safe))urls.add(safe);
        }
        if(urls.isEmpty())throw new Bili.Problem("没有可用的直投地址");
        return new CastSource(urls,quality,(int)Math.min(Integer.MAX_VALUE,
                (reported>0?reported:actual>0?actual:full)/1000),Streams.Track.muxFamily(data,file));
    }
}
