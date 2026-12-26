package dev.qingying.viewer;

import java.util.*;
import static dev.qingying.viewer.PlaybackPolicy.*;

public final class PlaybackPolicyTest {
    private static int checks;
    private static void test(boolean pass,String what){
        checks++;
        if(!pass)throw new AssertionError(what);
    }
    public static void main(String[] args){
        long id=123456;
        String link=url(id);
        for(String valid:new String[]{link,link+"?from=share",link+"#t=10",link+"/","标题 "+link+"。","EP123456","https://m.bilibili.com/bangumi/play/ep123456"})
            test(episode(valid)==id,"episode link");
        for(String bad:new String[]{null,"","ep0","ep-1","ep9999999999999999999999999",link+"a",
            "https://evil.test/ep123456","https://www.bilibili.com.evil.test/bangumi/play/ep123456",
            "https://evil.test/?q="+link,"https://notbilibili.com/bangumi/play/ep123456","BV1abcdefghj","https://www.bilibili.com/bangumi/play/ss123456"})
            test(episode(bad)==0,"invalid link");
        for(int q:Quality.IDS){
            String primary=episodeRequest(id,44565007785L,q,false),progressive=episodeRequest(id,44565007785L,q,true);
            for(String path:new String[]{primary,progressive}){
                test(playPath(path.split("\\?")[0]),"api header scope");
                test(path.contains("ep_id=123456&cid=44565007785&qn="+(q==0?127:q)+"&"),"ids or quality");
            }
            test(primary.contains("fnval=4048")&&!primary.contains("html5"),"primary");
            test(progressive.startsWith("/pgc/player/web/playurl?")&&progressive.contains("&fnval=1&")
                &&progressive.endsWith("fourk=1")&&!progressive.contains("html5"),"complete episode MP4");
            test(progressive.equals(primary.replace("&fnval=4048&","&fnval=1&")),"same episode and credentials scope");
        }
        test(!playPath("/pgc/player/web/playurl/html5"),"no trailer endpoint");
        test(!playPath("/pgc/player/web/playurl/html5/anything"),"unrelated url");
        for(String key:new String[]{"access_key","mobile_access_key","access_token","refresh_token","sEsSdaTa",
                "%44edeUserID","bili_jct","cookie","authorization","csrf_token","session%3Faccess_key"}){
            String addr="https://upos-test.bilivideo.cn/v.mp4?deadline=321&"+key+"=fixture";
            test(!trustedMedia(addr,true)&&!trustedMedia(addr,false),"no account material in media URL");
        }
        test(trustedMedia("https://upos-test.bilivideo.cn/v.mp4?deadline=321&auth_key=cdn&sign=X%2BY&token=stream",true),
            "retain playback-only CDN parameters");
        for(String host:new String[]{"upos-test.solseed.cn","upos-x.solseed.cn:443","abc-1.edge.mountaintoys.cn:4483"}){
            String addr="https://"+host+"/switch.mp4?type=a%2Bb&x=A%3D";
            test(trustedMedia(addr,true),"episode origin");test(!trustedMedia(addr,false),"no broader scope");
        }
        for(String bad:new String[]{null,"","https://example.com/path","https://foo.bilivideo.com.evil.test/path",
            "https://a.bilivideo.com@evil.test/path","https://evil.test@a.bilivideo.com/path","https://evil.test\\@a.bilivideo.com/path",
            "http://a.bilivideo.cn/file","https://999.0.0.1/x","https://a.solseed.cn/file","https://upos-test.solseed.cn:444/a",
            "https://abc.other.mountaintoys.cn:4483/f","https://edge.mountaintoys.cn:4483/path","https://example.mountaintoys.cn/x",
            "https://upos-1.solseed.cn.evil.test/s","https://a.bilivideo.com:65536/f","https://a.bilivideo.com/f#not-requested",
            "https://a.bilivideo.com/a%ZZ","https://x.bilivideo.com/x\r\nInjected: foo","https://x.bilivideo.com/"+"x".repeat(16400)})
            test(!trustedMedia(bad,true)&&!trustedMedia(bad,false),"non-media input");
        for(String host:new String[]{"media.bilivideo.com","cn.bilivideo.cn","a.bilibili.com","cdn.bilivideo.net","h.biliapi.net","vid.hdslb.com"}){
            String ok="https://"+host+"/audio.m4s?value=12%2B34%3D";
            test(trustedMedia(ok,true)&&trustedMedia(ok,false),"existing media origins");
        }
        for(int status:new int[]{0,200,401,403,404,410,412,429,500,502}){
            for(boolean begun:new boolean[]{true,false}){
                test(!compatibleFormat(true,true,begun,status),"no MP4 loop");
                test(compatibleFormat(true,false,begun,status)==Set.of(403,404,410).contains(status),"only media error");
            }
        }
        test(compatibleFormat(false,false,false,403)&&!compatibleFormat(false,false,true,403),"ordinary media");
        test(truncated(1218282,180160)&&!truncated(1218282,1219000)&&!truncated(1218282,1218000),"incomplete media");
        System.out.println("PASS "+checks+" playback URL, quality, endpoint and recovery checks.");
    }
}
