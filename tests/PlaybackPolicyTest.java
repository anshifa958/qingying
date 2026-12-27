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
        String media="//fixture.bilivideo.com/file.mp4?a=3%2Btest&sign=a+b";
        for(String prefix:new String[]{"http:","https:"})
            test(castAddress(prefix+media,false).equals(prefix+media),"keep signed URL scheme and query for casting");
        test(castAddress(media,false).equals("https:"+media),"supply missing scheme");
        test(!trustedMedia("http:"+media,false)&&trustedCastMedia("http:"+media,false),"HTTP permitted only for TV");
        test(trustedCastMedia("http://fixture.bilivideo.com:80/test.mp4",false),"explicit port");
        for(String unsafe:new String[]{"http:"+media+"&access_key=fake",media+"&%63ookie=secret",
                "ftp://fixture.bilivideo.com/test.mp4","//example.com/video.mp4","http://user@fixture.bilivideo.com/video.mp4"})
            test(castAddress(unsafe,false).isEmpty(),"untrusted cast address");
        String mix="0123456789abcdef0123456789abcdef";
        String dash=videoRequest("BV1abcdefghj",123,0,false,mix,1700000000L);
        String mp4=videoRequest("BV1abcdefghj",123,64,true,mix,1700000000L);
        test(dash.startsWith("/x/player/wbi/playurl?")&&initialRequest(dash)&&dash.contains("&w_rid=")
            &&dash.contains("fnval=4048")&&dash.contains("fourk=1")&&dash.contains("qn=127"),"signed ordinary lookup");
        test(initialRequest(mp4)&&mp4.contains("&w_rid=")&&mp4.contains("&fnval=1&")
            &&mp4.contains("platform=html5")&&mp4.contains("qn=64"),"signed compatibility MP4");
        for(int qn:LiveQuality.IDS){
            String live=LiveQuality.request(15,qn,mix,1700000000L);
            test(initialRequest(live)&&live.contains("&qn="+qn+"&"),"use configured live tier");
        }
        for(String api:new String[]{SEASON,CacheRequest.EPISODE,OGV}){
            String url=signedEpisode(api,123,456,789,555,"BV1abcdefghj",80,false,mix,1700000000L);
            test(initialRequest(url)&&playPath(api)&&url.startsWith(api+"?"),"episode route");
            test(url.contains("ep_id=123&")&&url.contains("cid=456&")&&url.contains("season_id=789&")
                &&url.contains("w_rid=")&&url.contains("wts=1700000000&")&&url.contains("qn=80&")&&url.contains("biz_type=ogv")==api.equals(OGV),"signed episode");
        }
        for(String denied:new String[]{null,VIDEO,VIDEO+"/extra?q=1","//other.test"+VIDEO+"?cid=123",
                LiveQuality.PLAY_INFO.replace(".com/",".com.other.test/")+"?room_id=1",
                LiveQuality.PLAY_INFO.replace("https:","http:")+"?room_id=1",
                "/x/web-interface/archive/like?aid=1","/x/player/playurl?cid=123",
                OGV+"/extra?ep_id=123",CacheRequest.EPISODE+"x?ep_id=123","https://video.example.test/stream.m4s?x=1"})
            test(!initialRequest(denied),"no second connection outside playback API");
        long id=123456;
        String link=url(id);
        for(String valid:new String[]{link,link+"?from=share",link+"#t=10",link+"/","标题 "+link+"。","EP123456","https://m.bilibili.com/bangumi/play/ep123456"})
            test(episode(valid)==id,"episode link");
        for(String bad:new String[]{null,"","ep0","ep-1","ep9999999999999999999999999",link+"a",
            "https://evil.test/ep123456","https://www.bilibili.com.evil.test/bangumi/play/ep123456",
            "https://evil.test/?q="+link,"https://notbilibili.com/bangumi/play/ep123456","BV1abcdefghj","https://www.bilibili.com/bangumi/play/ss123456"})
            test(episode(bad)==0,"invalid link");
        for(int q:Quality.IDS){
            String primary=signedEpisode(SEASON,id,44565007785L,0,0,"",q,false,mix,1700000000L);
            String progressive=signedEpisode(SEASON,id,44565007785L,0,0,"",q,true,mix,1700000000L);
            for(String path:new String[]{primary,progressive}){
                test(initialRequest(path),"episode lookup");
                test(playPath(path.split("\\?")[0]),"api header scope");
                test(path.contains("ep_id=123456&")&&path.contains("cid=44565007785&")&&path.contains("qn="+(q==0?127:q)+"&"),"ids or quality");
            }
            test(primary.contains("fnval=4048")&&!primary.contains("html5"),"primary");
            test(progressive.startsWith("/pgc/player/web/playurl?")&&progressive.contains("&fnval=1&")
                &&progressive.contains("&fourk=1&")&&!progressive.contains("html5"),"complete episode MP4");
            test(!progressive.split("&w_rid=")[1].equals(primary.split("&w_rid=")[1]),"format is included in episode signature");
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
        for(int port:new int[]{4483,8082}){
            String addr="https://xy-8.edge.mountaintoys.cn:"+port+"/clip.m4s?deadline=123";
            test(trustedDash(addr,false)&&trustedDash(addr,true),"DASH primary or backup edge");
            test(!trustedMedia(addr,false)&&!trustedCastMedia(addr,false),"limited to DASH tracks");
            for(String bad:new String[]{addr.replace("https:","http:"),addr+"&access_key=fake",
                    addr.replace(".edge.",".other."),addr.replace(".cn:",".cn.test:"),
                    addr.replace(":"+port,":8081"),addr.replace("xy-8.",""),addr+"#bad"})
                test(!trustedDash(bad,false)&&!trustedDash(bad,true),"invalid DASH edge");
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
