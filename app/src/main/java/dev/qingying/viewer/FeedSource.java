package dev.qingying.viewer;

/** Stable stored names, request parameters and cache ownership for the recommendation lane only. */
enum FeedSource {
    APP("app","App 端"),WEB("web","Web 端");

    static final String PREFERENCE="home.feed.source";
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
    String request(int page){
        if(page<0)throw new IllegalArgumentException("Invalid recommendation page");
        if(this==APP)return "https://app.bilibili.com/x/v2/feed/index?platform=android&device=phone&column=2"
            +"&idx="+page+"&pull="+(page==0)+"&force_host=2&https_url_req=1&c_locale=zh_CN&s_locale=zh_CN&flush=8";
        return "/x/web-interface/wbi/index/top/feed/rcmd?version=1&feed_version=V8&homepage_ver=1&ps=20"
            +"&fresh_idx="+page+"&brush="+page+"&fresh_type=4";
    }
}
