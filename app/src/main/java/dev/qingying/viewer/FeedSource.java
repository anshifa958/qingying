package dev.qingying.viewer;

import java.util.TreeMap;
import java.util.function.BiConsumer;

/** Stable stored names, request parameters and cache ownership for the recommendation lane only. */
enum FeedSource {
    APP("app","App 端"),WEB("web","Web 端");

    static final String PREFERENCE="home.feed.source";
    // The phone feed has its own client profile, independent of the login client.
    static final String MOBILE="android_i";
    static final String AGENT=Constants.appAgent(MOBILE);
    // Shared by the direct connection and the signed request. Keep the installation ID out of URLs.
    static void appHeaders(BiConsumer<String,String> set){
        set.accept("User-Agent",AGENT);
        set.accept("app-key",MOBILE);
        set.accept("buvid",PiliSigner.buvid());
    }
    final String id,label;
    FeedSource(String id,String label){this.id=id;this.label=label;}
    static FeedSource saved(String id){
        for(FeedSource s:values())if(s.id.equals(id))return s;
        return APP;
    }
    String cache(String account){
        // Existing 0.2.1 recommendations were exclusively from the web endpoint.
        String base=this==APP?"recommend.app":"recommend";
        return account.isEmpty()?base:base+"."+account;
    }
    String cursor(String account){
        return "feed.next."+id+(account.isEmpty()?"":"."+account);
    }
    int first(int savedNext){
        if(this==APP||savedNext<0)return 0;
        return savedNext;
    }
    static int next(int page){return page<0||page==Integer.MAX_VALUE?0:page+1;}
    interface WebQuery {String sign(TreeMap<String,String> fields)throws Exception;}
    String request(int page,WebQuery web)throws Exception{
        if(page<0)throw new IllegalArgumentException("Invalid recommendation page");
        if(this==APP)return "https://app.bilibili.com/x/v2/feed/index?platform=android&device=phone&device_name=android&column=2"
            +"&mobi_app="+MOBILE+"&build="+Constants.APP_BUILD+"&device_type=0&recsys_mode=0&guidance=1"
            +"&channel=master&disable_rcmd=0&statistics="+AppSign.encode(Constants.statisticsApp)
            +"&idx="+page+"&pull="+(page==0)+"&force_host=2&https_url_req=1&c_locale=zh_CN&s_locale=zh_CN&flush=8";
        TreeMap<String,String> fields=new TreeMap<>();
        fields.put("version","1");fields.put("feed_version","V8");fields.put("homepage_ver","1");
        fields.put("ps","20");fields.put("fresh_type","4");
        fields.put("fresh_idx",Integer.toString(page));fields.put("brush",Integer.toString(page));
        return "/x/web-interface/wbi/index/top/feed/rcmd?"+web.sign(fields);
    }
}
