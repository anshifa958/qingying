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
    public static void main(String[] args){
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
        check(URI.create(APP.request(0)).getHost().equals("app.bilibili.com")&&URI.create(APP.request(0)).getPath().equals("/x/v2/feed/index"),"App endpoint");
        check(WEB.request(0).startsWith("/x/web-interface/wbi/index/top/feed/rcmd?"),"Web endpoint");
        for(int page:new int[]{0,1,9,128,99999}){
            String n=Integer.toString(page);
            Map<String,String> app=query(APP.request(page)),web=query(WEB.request(page));
            check(n.equals(app.get("idx"))&&Boolean.toString(page==0).equals(app.get("pull"))&&!app.containsKey("fresh_idx"),"App pull versus more");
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
