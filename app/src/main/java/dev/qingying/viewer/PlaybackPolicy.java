package dev.qingying.viewer;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decisions about public episode links and server-provided playback formats. No user data here. */
final class PlaybackPolicy {
    private PlaybackPolicy(){}
    // Desktop media profile for the Web playurl contract.
    // The player appends the real application name and version. No account tokens go to a CDN.
    static final String WEB_ORIGIN="https://www.bilibili.com";
    static final String WEB_PLAYER="Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.2 Safari/605.1.15";
    private static final Pattern EPISODE=Pattern.compile(
        "(?i)(?:^|[\\s（(【<])https://(?:(?:www|m)\\.)?bilibili\\.com/bangumi/play/ep([1-9][0-9]{0,17})(?=$|[/#?\\s）)】>，。])");
    static long episode(String text){
        if(text==null||text.isEmpty())return 0;
        if(text.matches("(?i)ep[1-9][0-9]{0,17}"))return Long.parseLong(text.substring(2));
        Matcher match=EPISODE.matcher(text);
        return match.find()?Long.parseLong(match.group(1)):0;
    }
    static String url(long episode){return "https://www.bilibili.com/bangumi/play/ep"+episode;}
    static final String SEASON="/pgc/player/web/playurl", VIDEO="/x/player/wbi/playurl", OGV="/ogv/player/playview";
    static String videoRequest(String bv,long cid,int qn,boolean mp4,String mix,long now){
        if(bv==null||bv.isEmpty()||cid<=0||qn<0)throw new IllegalArgumentException();
        var fields=Wbi.fields("bvid",bv,"cid",""+cid,"qn",""+(qn==Quality.BEST?127:qn),
            "fnver","0","fnval",mp4?"1":"4048","web_location","1315873");
        if(mp4)fields.put("platform","html5");else fields.put("fourk","1");
        return VIDEO+"?"+Wbi.query(fields,mix,now);
    }
    static String signedEpisode(String path,long ep,long cid,long sid,long aid,String bv,int quality,
                                boolean mp4,String mix,long now){
        if(!SEASON.equals(path)&&!CacheRequest.EPISODE.equals(path)&&!OGV.equals(path))throw new IllegalArgumentException();
        if(ep<=0||cid<=0||quality<0)throw new IllegalArgumentException();
        var fields=Wbi.fields("ep_id",""+ep,"cid",""+cid,"qn",""+(quality==Quality.BEST?127:quality),
            "fnver","0","fnval",mp4?"1":"4048","fourk","1","web_location","1315873");
        if(sid>0)fields.put("season_id",""+sid);
        if(aid>0)fields.put("avid",""+aid);
        if(bv!=null&&bv.matches("BV[A-Za-z0-9]{10}"))fields.put("bvid",bv);
        if(OGV.equals(path))fields.putAll(Wbi.fields("biz_type","ogv","scene","normal","from_client","BROWSER","app_id","100",
            "drm_tech_type","0","voice_balance","0"));
        return path+"?"+Wbi.query(fields,mix,now);
    }
    // Only the exact playback endpoints may carry the session on a second connection.
    static boolean initialRequest(String path){
        return path!=null&&(path.startsWith(VIDEO+"?")||path.startsWith(SEASON+"?")||
            path.startsWith(OGV+"?")||path.startsWith(CacheRequest.EPISODE+"?")||
            path.startsWith(LiveQuality.PLAY_INFO+"?"));
    }
    static boolean playPath(String path){return SEASON.equals(path)||VIDEO.equals(path)||OGV.equals(path)||CacheRequest.EPISODE.equals(path);}
    // A stream's CDN signature is opaque. Reject account credentials even when a response
    // embeds a URL-encoded query. Do not decode and reconstruct the actual playback URL.
    private static final Pattern PRIVATE_QUERY=Pattern.compile(
        "(?:^|[?&;])(?:(?:mobile[_-]?)?access[_-]?(?:key|token)|refresh[_-]?token|"+
        "sessdata|bili_jct|dedeuserid(?:__ckmd5)?|sid|cookie|csrf(?:[_-]?token)?|authorization)=",
        Pattern.CASE_INSENSITIVE);
    /** Preserve explicit HTTP and HTTPS schemes and the signed query for the TV.
     * A protocol-relative URL needs a scheme before it can be sent to a renderer. */
    static String castAddress(String value,boolean episode){
        if(value==null)return "";
        String address=value.trim();
        if(address.startsWith("//"))address="https:"+address;
        return trustedCastMedia(address,episode)?address:"";
    }
    static boolean trustedCastMedia(String address,boolean episode){
        return trustedMedia(address,episode,MediaUse.TV);
    }
    /** Phone playback and downloads remain HTTPS-only. */
    static boolean trustedMedia(String address,boolean episode){
        return trustedMedia(address,episode,MediaUse.PLAYER);
    }
    // Both UGC and episode DASH manifests contain video and audio from the same edge nodes.
    static boolean trustedDash(String address,boolean episode){
        return trustedMedia(address,episode,MediaUse.DASH);
    }
    private enum MediaUse { PLAYER, DASH, TV, MEDIA_REFERENCE }
    // Only after an approved media entry: HLS references or CDN redirects.
    static boolean mediaReference(String address){
        return trustedMedia(address,false,MediaUse.MEDIA_REFERENCE);
    }
    private static boolean trustedMedia(String address,boolean episode,MediaUse use){
        if(address==null||address.isEmpty()||address.length()>16384)return false;
        try{
            URI uri=URI.create(address);
            String h=uri.getHost();
            String query=uri.getQuery();
            if(query!=null&&PRIVATE_QUERY.matcher(query).find())return false;
            boolean secure="https".equals(uri.getScheme());
            if(h==null||!(secure||use==MediaUse.TV&&"http".equals(uri.getScheme()))||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null
                ||uri.getRawAuthority().endsWith(":")||uri.getRawPath().length()<2)return false;
            h=h.toLowerCase(Locale.ROOT);
            int port=uri.getPort();
            if(port==0||port>65535)return false;
            if(h.endsWith(".bilivideo.com")||h.endsWith(".bilivideo.cn")||h.endsWith(".bilibili.com")
                ||h.endsWith(".bilivideo.net")||h.endsWith(".biliapi.net")||h.endsWith(".hdslb.com"))return true;
            if(use==MediaUse.MEDIA_REFERENCE)return (port==-1||port==443)&&h.indexOf('.')>0
                &&h.indexOf(':')<0&&!h.matches("[0-9.]+")&&!h.endsWith(".localhost")&&!h.endsWith(".local");
            if(episode&&port==4483||use==MediaUse.DASH&&(port==4483||port==8082))
                return h.matches("[a-z0-9-]+\\.edge\\.mountaintoys\\.cn");
            if(!episode)return false;
            return (port==-1||port==(secure?443:80))&&h.matches("upos-[a-z0-9-]+\\.solseed\\.cn");
        }catch(IllegalArgumentException ex){return false;}
    }
    /** An access decision, including previews, is handled before ExoPlayer sees a source. */
    static boolean compatibleFormat(boolean episode,boolean mobile,boolean playing,int http){
        if(mobile||http<=0)return false;
        if(!episode)return !playing;
        return http==403||http==404||http==410;
    }
    static boolean truncated(long expected,long segment){
        return expected>0&&segment>0&&expected-segment>Math.max(5000L,expected/50);
    }
}
