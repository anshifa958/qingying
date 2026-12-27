package dev.qingying.viewer;

import java.io.*;
import java.util.StringJoiner;
import org.json.*;

/** Only a missing or incompatible manifest can advance to another player API.
 * The three requests share the opening's deadline, session and single spare connection. */
final class EpisodePlayback {
    enum Api {
        WEB(PlaybackPolicy.SEASON,"Web"), OGV(PlaybackPolicy.OGV,"OGV"), V2(CacheRequest.EPISODE,"Web v2");
        final String path,label;
        Api(String path,String label){this.path=path;this.label=label;}
    }
    interface Request { JSONObject get(Api api)throws Exception; }
    private EpisodePlayback(){}

    static Streams load(Clip clip,int quality,boolean mp4,PlaybackLookup opening)throws Exception{
        PlaybackLookup budget=opening==null?PlaybackLookup.single():opening;
        return resolve(clip,mp4,api->Bili.webPlaybackResponse(budget,(key,now)->PlaybackPolicy.signedEpisode(
            api.path,clip.episodeId,clip.cid,clip.seasonId,clip.aid,clip.bv,quality,mp4,key,now)));
    }
    static Streams resolve(Clip clip,boolean mp4,Request request)throws Exception{
        Api[] order=Api.values();
        StringJoiner attempts=new StringJoiner(" → ");
        for(int i=0;i<order.length;i++){
            Api api=order[i];
            boolean hasNext=i+1<order.length;
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            JSONObject root;
            attempts.add(api.label);
            try{root=request.get(api);}
            catch(Bili.PlaybackUnavailable|JSONException|java.net.SocketException|EOFException unavailable){
                if(!hasNext)throw unavailable;
                continue;
            }
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            int code=root.optInt("code",-1);
            if(code==0)guard(root);
            JSONObject outer=root.optJSONObject(api==Api.OGV?"data":"result");
            if(outer!=null)guard(outer);
            JSONObject business=child(outer,"play_view_business_info");
            JSONObject arc=child(outer,"arc");
            JSONObject media=child(outer,"video_info");
            if(media==null&&outer!=null&&(outer.has("dash")||outer.has("durl")))media=outer;
            if(business!=null)guard(business);
            if(arc!=null)guard(arc);
            if(media!=null)guard(media);
            if(hasNext&&(code==-404||code==-400||code==-500||code==-502||code==-503)
                    &&Clip.field(root,"v_voucher").isEmpty()&&Clip.field(root.optJSONObject("data"),"v_voucher").isEmpty())continue;
            Bili.checked(root);
            if(!matches(outer,clip)||!matches(arc,clip)||!matches(media,clip))
                throw new Bili.Problem("播放信息与当前剧集不符");
            clip.noCast|=CastSource.restrictedSource(root)||CastSource.restrictedSource(outer)
                ||CastSource.restrictedSource(media)||CastSource.restrictedSource(arc)||CastSource.restrictedSource(business);
            JSONObject dash=child(media,"dash");
            if(dash!=null)guard(dash);
            boolean protectedTitle=protectedTitle(outer)||protectedTitle(arc)||protectedTitle(business);
            if(media!=null&&protectedTitle)media.put("is_drm",true);
            JSONArray videos=dash==null?null:dash.optJSONArray("video");
            JSONArray flat=media==null?null:media.optJSONArray("durl");
            boolean hasDash=videos!=null&&videos.length()>0;
            boolean hasFile=flat!=null&&flat.length()==1;
            if(!hasFile&&(mp4||!hasDash)){
                if(hasNext)continue;
                throw new Bili.Problem("此剧集暂未返回完整的播放地址");
            }
            boolean protectedPlayback=Streams.onlineAccess(media,true,Session.active!=null);
            Streams result;
            try{
                result=mp4?Streams.parseMp4(media,true,clip.cid)
                    :Streams.parseTracks(media,true,clip.cid,protectedPlayback);
            }catch(Streams.IncompatibleTracks incompatible){
                if(!hasNext||protectedPlayback)throw incompatible;
                continue;
            }
            result.skips=result.skips.fallback(EpisodeSkips.read(outer)).fallback(EpisodeSkips.read(business));
            JSONObject progress=child(outer,"watch_progress");
            if(progress==null)progress=child(child(business,"user_status"),"watch_progress");
            if(progress!=null&&matches(progress,clip)){
                long at=progress.optLong("current_watch_progress",progress.optLong("current_progress",-1));
                if(at>=0)result.resumeMs=at;
            }
            return result.from(new Streams.Origin(api.path,i==0?"":attempts.toString()));
        }
        throw new Bili.Problem("未能获取剧集播放地址");
    }
    private static JSONObject child(JSONObject data,String key){return data==null?null:data.optJSONObject(key);}
    private static boolean matches(JSONObject info,Clip clip){
        if(info==null)return true;
        long cid=info.optLong("cid"),episode=info.optLong("ep_id",info.optLong("episode_id"));
        return (cid<=0||cid==clip.cid)&&(episode<=0||episode==clip.episodeId);
    }
    private static boolean protectedTitle(JSONObject data){
        return Streams.drm(data)||Streams.drm(child(data,"rights"));
    }
    private static void guard(JSONObject part)throws Bili.Problem{
        Streams.checkEntitlement(part,true);
        JSONObject rights=part.optJSONObject("rights");
        if(rights!=null)Streams.checkEntitlement(rights,true);
        JSONObject reason=part.optJSONObject("not_playable_reason");
        if(reason!=null&&(reason.optInt("code")!=0||!Clip.field(reason,"message").isEmpty()))
            throw new Bili.Problem("平台未授权播放当前剧集");
    }
}
