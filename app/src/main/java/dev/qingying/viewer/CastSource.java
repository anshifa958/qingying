package dev.qingying.viewer;

import org.json.*;
import java.util.Locale;

/** A receiver needs a complete, muxed representation. Never send cookies or a DASH video-only track. */
final class CastSource {
    final String url,quality;
    final int duration;
    private CastSource(String url,String quality,int duration){
        this.url=url;this.quality=quality;this.duration=duration;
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
    private static boolean denied(JSONObject data){
        return data!=null&&(restricted(data)||flag(data,"is_preview",false)||flag(data,"is_drm",false)
            ||data.optInt("error_code")!=0||!Clip.field(data,"v_voucher").isEmpty());
    }
    private static boolean blocked(JSONObject data){
        return denied(data)||data!=null&&denied(data.optJSONObject("rights"));
    }
    static boolean canFallback(JSONObject response){
        return response!=null&&response.optInt("code")==-400&&response.isNull("data")&&response.isNull("result")
            &&!blocked(response);
    }
    static String request(Clip c,int qn){
        boolean ep=c.episodeId>0;
        long id=ep?c.episodeId:c.aid;
        if(c.cid<=0||id<=0)throw new IllegalArgumentException();
        return "/x/tv/playurl?cid="+c.cid+"&object_id="+id+"&playurl_type="+(ep?2:1)+
            "&is_proj=1&platform=android&protocol=0&fourk=1&qn="+(qn>0?qn:80);
    }
    static CastSource resolve(Clip c,int qn,int length)throws Exception{
        if(c.noCast||c.cid<=0||c.episodeId<=0&&c.aid<=0)throw new Bili.Problem("当前片源不支持投屏");
        JSONObject result=Bili.television(c,qn);
        // Only a request-format incompatibility is eligible. Never retry a denial, preview or DRM flag.
        boolean fallback=canFallback(result);
        if(fallback){
            String path=c.episodeId>0?PlaybackPolicy.episodeRequest(c.episodeId,c.cid,qn,true):
                PlaybackPolicy.VIDEO+"?bvid="+android.net.Uri.encode(c.bv)+"&cid="+c.cid+"&fnver=0&fnval=1&platform=html5&qn="+qn;
            result=Bili.get(path);
        }else Bili.checked(result);
        if(blocked(result))throw new Bili.Problem("此视频未开放投屏");
        return parse(c,result.optJSONObject(fallback&&c.episodeId>0?"result":"data"),qn,length);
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
        if(qn>0&&quality>qn)throw new Bili.Problem("没有符合当前画质设置的投屏线路");
        String url=Clip.field(file,"url");
        JSONArray extra=file.optJSONArray("backup_url");
        for(int i=0;!Renderer.castable(url,c.episodeId>0);i++){
            if(extra==null||i>=extra.length()||i>=4)throw new Bili.Problem("没有可用的 HTTPS 投屏地址");
            url=extra.optString(i,"");
        }
        return new CastSource(url,quality>0?Quality.badge(quality):"原画",(int)Math.min(Integer.MAX_VALUE,
                (reported>0?reported:actual>0?actual:full)/1000));
    }
}
