package dev.qingying.viewer;

import java.net.URI;
import java.util.*;
import static dev.qingying.viewer.FeedSource.*;

public final class FeedSourceTest{
    private static int checks;
    private static void check(boolean condition,String message){
        checks++;if(!condition)throw new AssertionError(message);
    }
    private static Map<String,String> query(String url){
        Map<String,String> m=new HashMap<>();
        for(String s:URI.create(url).getQuery().split("&")){
            String[] pair=s.split("=",2);
            if(m.put(pair[0],pair[1])!=null)throw new AssertionError("Duplicate parameter");
        }
        return m;
    }
    public static void main(String[] args)throws Exception{
        check(Arrays.equals(values(),new FeedSource[]{APP,WEB}),"Only two feed sources");
        check(APP.label.equals("App 端")&&WEB.label.equals("Web 端"),"Visible labels");
        check(saved(null)==APP&&saved("unknown")==APP&&saved("web")==WEB&&saved("app")==APP,"Stable persisted values");
        check(WEB.cache("").equals("recommend")&&WEB.cache("14").equals("recommend.14"),"Legacy web cache");
        Set<String> keys=new HashSet<>();
        for(FeedSource source:values())for(String uid:Arrays.asList("","1","14")){
            check(keys.add(source.cache(uid))&&keys.add(source.cursor(uid)),"Per-account source keys");
            check(uid.isEmpty()||source.cache(uid).endsWith("."+uid)&&source.cursor(uid).endsWith("."+uid),"Logout cleanup");
        }
        check(APP.first(421)==0&&WEB.first(421)==421&&WEB.first(-1)==0&&WEB.first(100000)==100000,"Reset and continue");
        check(next(0)==1&&next(98)==99&&next(99999)==100000&&next(Integer.MAX_VALUE)==0,"Wrap safe");
        WebQuery noWeb=fields->{throw new AssertionError("App feed must not use WBI");};
        WebQuery fixture=fields->AppSign.canonical(fields)+"&wts=123&w_rid=fixture";
        URI appEndpoint=URI.create(APP.request(0,noWeb));
        check(appEndpoint.getHost().equals("app.bilibili.com")&&appEndpoint.getPath().equals("/x/v2/feed/index"),"App endpoint");
        check(WEB.request(0,fixture).startsWith("/x/web-interface/wbi/index/top/feed/rcmd?"),"Web endpoint");
        check(AGENT.contains("BiliDroid/8.43.0 ")&&AGENT.contains("mobi_app/android_i build/8430300 ")
            &&Constants.userAgentApp.contains("mobi_app/android build/8430300 "),"Client headers agree with the respective App queries");
        for(MobileQuery endpoint:MobileQuery.values()){
            String address=endpoint.url();
            Map<String,String> fields=query(address);
            check("android".equals(fields.get("mobi_app"))&&"8430300".equals(fields.get("build"))
                &&"8.43.0".equals(fields.get("version")),"App metadata profile for "+endpoint);
            check(MobileQuery.usesAndroidProfile(URI.create(address).toURL()),"BiliDroid header for "+endpoint);
        }
        String queryProfile="build=8430300&mobi_app=android";
        String search="https://app.bilibili.com/x/v2/search?";
        for(String url:List.of(search+queryProfile,search.replace("search?","search/type?")+"type=1&"+queryProfile,
                "https://api.live.bilibili.com/xlive/app-interface/v2/index/getAreaList?"+queryProfile))
            check(MobileQuery.usesAndroidProfile(URI.create(url).toURL()),"Android profile for hand-built App queries");
        for(String url:List.of(appEndpoint.toString(),search+queryProfile+"_i",search+"mobi_app=android&build=84303001",
                search+"keyword=mobi_app%3Dandroid%26build%3D8430300",search+"build=8430300",
                "https://api.bilibili.com/x/web-interface/wbi/index/top/feed/rcmd?"+queryProfile,
                "https://app.bilibili.com/x/v2/search/trending/ranking?limit=10"))
            check(!MobileQuery.usesAndroidProfile(URI.create(url).toURL()),"Preserve other client profiles");
        String known="XY"+"A".repeat(35);
        PiliSigner.seedBuvid(known);
        for(int page:new int[]{0,1,9,128,99999}){
            String n=Integer.toString(page);
            Map<String,String> app=query(APP.request(page,noWeb)),web=query(WEB.request(page,fixture));
            check("123".equals(web.get("wts"))&&"fixture".equals(web.get("w_rid"))
                &&"4".equals(web.get("fresh_type"))&&"1".equals(web.get("homepage_ver")),"Use the WBI query on every Web page");
            Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            FeedSource.appHeaders(headers::put);
            check(known.equals(headers.get("buvid"))&&AGENT.equals(headers.get("User-Agent"))
                &&"android_i".equals(headers.get("app-key")),"App feed reuses the saved device header");
            check(!app.containsKey("buvid")&&!web.containsKey("buvid")&&!web.containsKey("device_name"),
                "Device header stays out of URLs and Web feed stays independent");
            check(n.equals(app.get("idx"))&&Boolean.toString(page==0).equals(app.get("pull"))&&!app.containsKey("fresh_idx"),"App pull versus more");
            check("android_i".equals(app.get("mobi_app"))&&"8430300".equals(app.get("build"))
                &&"phone".equals(app.get("device"))&&"android".equals(app.get("device_name"))
                &&"0".equals(app.get("recsys_mode")),"App home feed");
            check("master".equals(app.get("channel"))&&"0".equals(app.get("disable_rcmd"))
                &&"{\"appId\":1,\"platform\":3,\"version\":\"8.43.0\",\"abtest\":\"\"}".equals(app.get("statistics")),
                "App feed metadata survives one URL decode on refresh and pagination");
            check(!web.containsKey("channel")&&!web.containsKey("disable_rcmd")&&!web.containsKey("statistics"),
                "App feed metadata stays out of Web requests");
            check("20".equals(web.get("ps"))&&"V8".equals(web.get("feed_version"))&&n.equals(web.get("brush"))&&n.equals(web.get("fresh_idx"))&&!web.containsKey("idx"),"Web parameters");
        }
        check(FeedNumbers.bvid(170001).equals("BV17x411w7KC"),"Public classic video identifier");
        check(FeedNumbers.bvid(117830464838332L).equals("BV1dSUyz4EfR"),"Large public video identifier");
        check(FeedNumbers.bvid(117840749271153L).equals("BV1SjSxzcErE"),"Large public video identifier 2");
        check(FeedNumbers.bvid(117828636116973L).equals("BV1yPUrzhEkS"),"Large public video identifier 3");
        check(FeedNumbers.bvid(0).isEmpty()&&FeedNumbers.bvid(-1).isEmpty()&&FeedNumbers.bvid(1L<<51).isEmpty(),"Malformed video IDs");
        check(FeedNumbers.count("59.5万")==595000&&FeedNumbers.count("1.02亿")==102000000,"Localized counters");
        check(FeedNumbers.count("7,449 条弹幕")==7449&&FeedNumbers.count("-")==0&&FeedNumbers.count(null)==0,"Missing metrics");
        check(FeedNumbers.likes("63万点赞 | 竖屏")==630000&&FeedNumbers.likes("2.3万次播放")==0&&FeedNumbers.likes("已关注")==0,"Likes are not views");
        System.out.println("PASS "+checks+" recommendation source, cursor, identifier and counter checks.");
    }
}
