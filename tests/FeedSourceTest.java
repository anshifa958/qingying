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
            check(keys.add(source.cache(uid)),"Per-account source keys");
            check(uid.isEmpty()||source.cache(uid).endsWith("."+uid),"Logout cleanup");
        }
        check(next(0)==1&&next(98)==99&&next(99999)==100000&&next(Integer.MAX_VALUE)==0,"Wrap safe");
        WebQuery noWeb=fields->{throw new AssertionError("App feed must not use WBI");};
        WebQuery fixture=fields->AppSign.canonical(fields)+"&wts=123&w_rid=fixture";
        Sequence phone=new Sequence(),browser=new Sequence();
        Request cold=phone.prepare(true,0,"wifi",2,10);
        URI appEndpoint=URI.create(APP.request(cold,noWeb));
        check(query(appEndpoint.toString()).get("flush").equals("0")&&"cold".equals(query(appEndpoint.toString()).get("open_event")),"Initial App load");
        phone.accept(cold);
        check("0".equals(query(appEndpoint.toString()).get("idx"))&&"true".equals(query(appEndpoint.toString()).get("pull")),"Cold App feed");
        check(appEndpoint.getHost().equals("app.bilibili.com")&&appEndpoint.getPath().equals("/x/v2/feed/index"),"App endpoint");
        check(WEB.request(browser.prepare(true,0,"",2,0),fixture).startsWith("/x/web-interface/wbi/index/top/feed/rcmd?"),"Web endpoint");
        check(agent().contains("BiliDroid/3.20.4 ")&&agent().contains("mobi_app/android_i build/8230800 ")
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
        // Two swaps, two scrolls, a swap and a scroll. Both actions share the page
        // sequence while their brush counters use different origins.
        boolean[] actions={true,true,false,false,true,false};
        int[] brushes={0,1,1,2,2,3};
        browser.visible(101);browser.visible(101);browser.visible(-5);browser.visible(202);
        device("Test Phone","17");
        for(int i=0;i<actions.length;i++){
            boolean refresh=actions[i];
            Request step=browser.prepare(refresh,0,"",2,i+1);
            Map<String,String> web=query(WEB.request(step,fixture));
            check(Integer.toString(i+1).equals(web.get("fresh_idx"))&&web.get("fresh_idx").equals(web.get("fresh_idx_1h"))
                &&Integer.toString(brushes[i]).equals(web.get("brush")),"Independent Web counters");
            check((refresh?"3":"4").equals(web.get("fresh_type"))&&(refresh?"10":"12").equals(web.get("ps"))
                &&(refresh?"5":"4").equals(web.get("y_num"))&&Integer.toString(refresh?1:1+3*brushes[i]).equals(web.get("fetch_row")),"Refresh and scroll layouts");
            check("123".equals(web.get("wts"))&&"fixture".equals(web.get("w_rid"))
                &&"V8".equals(web.get("feed_version"))&&"1".equals(web.get("homepage_ver"))&&!web.containsKey("idx"),"Web query signature");
            check((i==0?"av_101,av_202":i==1?"av_303":"").equals(web.get("last_showlist")),"Visible order and deduplication");
            check(step.equals(browser.prepare(refresh,0,"",2,i+1)),"Retry must not consume a counter");
            if(i==0)browser.visible(303);
            browser.accept(step);
            Map<String,String> headers=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            FeedSource.appHeaders(headers::put);
            check(known.equals(headers.get("buvid"))&&agent().equals(headers.get("User-Agent"))
                &&agent().contains("model/Test Phone ")&&agent().contains("osVer/17 ")
                &&"android_i".equals(headers.get("app-key")),"App feed device headers");
            Request appStep=phone.prepare(refresh,3200000000L,"mobile",2,i+12);
            Map<String,String> app=query(APP.request(appStep,noWeb));
            phone.accept(appStep);
            check(!app.containsKey("buvid")&&!web.containsKey("buvid")&&!web.containsKey("device_name"),"Device header stays out of URLs");
            check("3200000000".equals(app.get("idx"))&&(refresh?"6":"8").equals(app.get("flush"))
                &&Boolean.toString(refresh).equals(app.get("pull"))&&!app.containsKey("open_event")&&!app.containsKey("fresh_idx"),"App pull versus more");
            check("android_i".equals(app.get("mobi_app"))&&"8230800".equals(app.get("build"))
                &&"phone".equals(app.get("device"))&&"Test Phone".equals(app.get("device_name"))
                &&"mobile".equals(app.get("network"))&&"0".equals(app.get("recsys_mode")),"App home feed");
            check("master".equals(app.get("channel"))&&"0".equals(app.get("disable_rcmd"))
                &&STATISTICS.equals(app.get("statistics"))&&!web.containsKey("statistics"),"App metadata independent of Web");
        }
        Request later=browser.prepare(true,0,"",2,3600003);
        check(later.number()==7&&later.hour()==4&&later.brush()==3,"Expire only requests at least one hour old");
        Request restart=new Sequence().prepare(true,0,"",2,3600004);
        check(restart.number()==1&&restart.hour()==1&&restart.brush()==0&&restart.shown().isEmpty(),"Reload starts a clean session");
        device("bad\nmodel",null);
        check(agent().contains("model/android ")&&agent().contains("osVer/15 "),"Reject header control characters");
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
