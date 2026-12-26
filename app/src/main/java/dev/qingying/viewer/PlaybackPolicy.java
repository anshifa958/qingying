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
    static final String SEASON="/pgc/player/web/playurl", VIDEO="/x/player/playurl";
    static boolean playPath(String path){return SEASON.equals(path)||VIDEO.equals(path)
        ||CacheRequest.VIDEO.equals(path)||CacheRequest.EPISODE.equals(path);}
    // DASH and the complete muxed MP4 are representations of the same authorized web title.
    // The mobile HTML5 endpoint can return a three-minute trailer even for an entitled viewer.
    static String episodeRequest(long ep,long cid,int qn,boolean progressive){
        if(ep<=0||cid<=0||qn<0)throw new IllegalArgumentException();
        return SEASON+"?ep_id="+ep+"&cid="+cid+"&qn="+(qn==Quality.BEST?127:qn)
            +"&fnver=0&fnval="+(progressive?1:4048)+"&fourk=1";
    }
    // A stream's CDN signature is opaque. Reject account credentials even when a response
    // embeds a URL-encoded query. Do not decode and reconstruct the actual playback URL.
    private static final Pattern PRIVATE_QUERY=Pattern.compile(
        "(?:^|[?&;])(?:(?:mobile[_-]?)?access[_-]?(?:key|token)|refresh[_-]?token|"+
        "sessdata|bili_jct|dedeuserid(?:__ckmd5)?|sid|cookie|csrf(?:[_-]?token)?|authorization)=",
        Pattern.CASE_INSENSITIVE);
    /** Only accept the HTTPS media endpoints returned by the service. Never attach session headers. */
    static boolean trustedMedia(String address,boolean episode){
        if(address==null||address.isEmpty()||address.length()>16384)return false;
        try{
            URI uri=URI.create(address);
            String h=uri.getHost();
            String query=uri.getQuery();
            if(query!=null&&PRIVATE_QUERY.matcher(query).find())return false;
            if(h==null||!"https".equals(uri.getScheme())||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null
                ||uri.getRawAuthority().endsWith(":")||uri.getRawPath().length()<2)return false;
            h=h.toLowerCase(Locale.ROOT);
            int port=uri.getPort();
            if(port==0||port>65535)return false;
            if(h.endsWith(".bilivideo.com")||h.endsWith(".bilivideo.cn")||h.endsWith(".bilibili.com")
                ||h.endsWith(".bilivideo.net")||h.endsWith(".biliapi.net")||h.endsWith(".hdslb.com"))return true;
            if(!episode)return false;
            if(port==4483)return h.matches("[a-z0-9-]+\\.edge\\.mountaintoys\\.cn");
            return (port==-1||port==443)&&h.matches("upos-[a-z0-9-]+\\.solseed\\.cn");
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
