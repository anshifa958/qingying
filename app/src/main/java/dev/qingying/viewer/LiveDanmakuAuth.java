package dev.qingying.viewer;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import org.json.JSONObject;

/** WBI-authenticated live danmaku ticket request. */
final class LiveDanmakuAuth {
    private static final String API="https://api.live.bilibili.com";
    private static final int[] ORDER={46,47,18,2,53,8,23,32,15,50,10,31,58,3,45,35,27,43,5,49,33,9,42,19,29,28,14,39,12,38,41,13};
    private LiveDanmakuAuth(){}

    static String mixinKey(JSONObject nav){
        JSONObject data=nav==null?null:nav.optJSONObject("data");
        JSONObject images=data==null?null:data.optJSONObject("wbi_img");
        return mixinKey(images==null?"":images.optString("img_url",""),images==null?"":images.optString("sub_url",""));
    }
    static String mixinKey(String imgUrl,String subUrl){
        String img=filename(imgUrl==null?"":imgUrl);
        String sub=filename(subUrl==null?"":subUrl);
        String keys=img+sub;
        if(keys.length()<64)throw new IllegalArgumentException("WBI keys unavailable");
        StringBuilder mix=new StringBuilder(32);
        for(int index:ORDER){if(index>=keys.length())throw new IllegalArgumentException("Invalid WBI keys");mix.append(keys.charAt(index));}
        return mix.toString();
    }
    private static String filename(String url){
        try{
            URI parsed=new URI(url);String full=parsed.getPath();
            if(!"https".equals(parsed.getScheme())||parsed.getHost()==null||full==null)throw new IllegalArgumentException("Invalid WBI image URL");
            int slash=full.lastIndexOf('/');String path=full.substring(slash+1);
            if(path.length()<2)throw new IllegalArgumentException("Invalid WBI image URL");
            int dot=path.lastIndexOf('.');return dot>0?path.substring(0,dot):path;
        }catch(java.net.URISyntaxException invalid){throw new IllegalArgumentException("Invalid WBI image URL",invalid);}
    }
    static String requestPath(long room,String mixin,long seconds){
        if(room<=0||mixin==null||mixin.length()!=32||seconds<=0)throw new IllegalArgumentException("Invalid live danmaku request");
        String query="id="+room+"&web_location=444.8&wts="+seconds;
        String digest=hex(md5((query+mixin).getBytes(StandardCharsets.UTF_8)));
        return "/xlive/web-room/v1/index/getDanmuInfo?"+query+"&w_rid="+digest;
    }
    static String ticketUrl(String path){
        if(path==null||!path.startsWith("/xlive/web-room/v1/index/getDanmuInfo?"))
            throw new IllegalArgumentException("Invalid live danmaku path");
        return API+path;
    }
    private static byte[] md5(byte[] input){
        try{return MessageDigest.getInstance("MD5").digest(input);}
        catch(Exception missing){throw new IllegalStateException("MD5 unavailable",missing);}
    }
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte value:bytes)out.append(String.format(Locale.ROOT,"%02x",value&255));
        return out.toString();
    }
}
