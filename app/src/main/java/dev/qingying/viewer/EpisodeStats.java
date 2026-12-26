package dev.qingying.viewer;

import org.json.JSONObject;

/** Action counts belong to the current episode. Season-wide favourites are subscriptions. */
final class EpisodeStats {
    static final EpisodeStats UNKNOWN=new EpisodeStats(new JSONObject());
    final long likes,coins,favorites,shares,replies;
    static long resolve(long value,long delta,long current){
        if(value>=0)return Math.max(0,value+delta);
        return current>0?current:-1;
    }
    private EpisodeStats(JSONObject stat){
        replies=stat.optLong("reply",-1);
        likes=stat.optLong("like",-1);coins=stat.optLong("coin",-1);
        favorites=stat.optLong("favorite",-1);shares=stat.optLong("share",-1);
    }
    static EpisodeStats parse(JSONObject data,long episode,long aid,long cid){
        if(data==null||aid<=0||data.optLong("aid")!=aid)return null;
        long linked=PlaybackPolicy.episode(Clip.field(data,"redirect_url"));
        if(linked>0&&linked!=episode||data.optLong("cid",cid)!=cid)return null;
        JSONObject stat=data.optJSONObject("stat");
        if(stat==null||stat.optLong("aid",aid)!=aid)return null;
        EpisodeStats counts=new EpisodeStats(stat);
        return counts.likes<0&&counts.coins<0&&counts.favorites<0&&counts.shares<0&&counts.replies<0?null:counts;
    }
    static EpisodeStats read(long episode,long aid,long cid)throws Exception{
        return aid<=0?null:parse(MobileData.data(MobileQuery.VIEW,"aid",Long.toString(aid)),episode,aid,cid);
    }
}
