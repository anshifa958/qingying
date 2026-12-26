package dev.qingying.viewer;

import java.util.TreeMap;

/** Web player request shared by the cache picker and queued downloads. */
final class CacheRequest {
    private CacheRequest(){}
    static final String VIDEO="/x/player/wbi/playurl", EPISODE="/pgc/player/web/v2/playurl";

    static String request(String bv,long aid,long cid,long episode,int quality,long seconds,String mix){
        if(cid<=0||quality<0||seconds<=0||mix==null||mix.length()!=32||
                episode<=0&&!bv.matches("BV[A-Za-z0-9]{10}"))throw new IllegalArgumentException();
        TreeMap<String,String> params=new TreeMap<>();
        if(episode>0)params.put("ep_id",Long.toString(episode));
        if(aid>0)params.put("avid",Long.toString(aid));
        if(!bv.isEmpty())params.put("bvid",bv);
        params.put("cid",Long.toString(cid));
        params.put("qn",Integer.toString(quality==Quality.BEST?127:quality));
        params.put("fnver","0");params.put("fnval","4048");params.put("fourk","1");
        params.put("voice_balance","1");params.put("web_location","1315873");
        params.put("wts",Long.toString(seconds));
        String query=AppSign.canonical(params);
        return (episode>0?EPISODE:VIDEO)+"?"+query+"&w_rid="+AppSign.sign(query,mix);
    }
}
