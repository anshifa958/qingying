package dev.qingying.viewer;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.TreeMap;
import java.util.function.BiConsumer;

/** Stable stored names, request parameters and cache ownership for the recommendation lane only. */
enum FeedSource {
    APP("app","App 端"),WEB("web","Web 端");

    static final String PREFERENCE="home.feed.source";
    // The phone feed has its own client profile, independent of the login client.
    static final String MOBILE="android_i", BUILD="8230800", VERSION="3.20.4";
    private static String model="android",os="15";
    static void device(String name,String release){
        model=name!=null&&name.matches("[ -~]{1,100}")?name:"android";
        os=release!=null&&release.matches("[a-zA-Z0-9._-]{1,32}")?release:"15";
    }
    static String agent(){return Constants.appAgent(MOBILE,BUILD,VERSION,model,os);}
    static final String STATISTICS=Constants.appStatistics(VERSION);
    // Shared by the direct connection and the signed request. Keep the installation ID out of URLs.
    static void appHeaders(BiConsumer<String,String> set){
        set.accept("User-Agent",agent());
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
    static int next(int page){return page<0||page==Integer.MAX_VALUE?0:page+1;}
    interface WebQuery {String sign(TreeMap<String,String> fields)throws Exception;}

    // A request is immutable while the network worker runs. Only the active lane
    // can advance its session, after a successful response and the stale check.
    record Request(int number,int hour,int brush,boolean refresh,long anchor,String network,int columns,
                   String shown,long started){}

    static final class Sequence {
        private int count,swaps,scrolls;
        private final ArrayDeque<Long> recent=new ArrayDeque<>();
        private final LinkedHashSet<String> shown=new LinkedHashSet<>();
        void visible(long aid){
            if(aid<=0)return;
            shown.add("av_"+aid);
            if(shown.size()>30)shown.remove(shown.iterator().next());
        }
        Request prepare(boolean refresh,long anchor,String network,int columns,long now){
            while(!recent.isEmpty()&&now-recent.peekFirst()>=3600000L)recent.removeFirst();
            return new Request(count+1,recent.size()+1,refresh?swaps:scrolls+1,refresh,
                Math.max(0,anchor),network,columns,String.join(",",shown),now);
        }
        void accept(Request request){
            count=request.number;
            if(request.refresh)swaps++;else scrolls++;
            recent.addLast(request.started);
            // Cards that became visible while a request was in flight belong to the next one.
            if(!request.shown.isEmpty())for(String item:request.shown.split(","))shown.remove(item);
        }
    }
    String request(Request req,WebQuery web)throws Exception{
        if(this==APP){
            boolean first=req.number==1;
            int flush=req.refresh?(first?0:6):8;
            return "https://app.bilibili.com/x/v2/feed/index?platform=android&device=phone&device_name="+AppSign.encode(model)
                +"&column="+req.columns+"&mobi_app="+MOBILE+"&build="+BUILD+"&device_type=0&recsys_mode=0&guidance=1"
                +"&channel=master&disable_rcmd=0&statistics="+AppSign.encode(STATISTICS)
                +"&idx="+req.anchor+"&pull="+req.refresh+"&force_host=2&https_url_req=1&c_locale=zh_CN&s_locale=zh_CN"
                +"&flush="+flush+"&login_event=0&interest_id=0&voice_balance=0"
                +(first?"&open_event=cold":"")+(req.network.isEmpty()?"":"&network="+AppSign.encode(req.network));
        }
        TreeMap<String,String> fields=new TreeMap<>();
        fields.put("feed_version","V8");fields.put("homepage_ver","1");fields.put("web_location","1430650");
        fields.put("ps",req.refresh?"10":"12");fields.put("fresh_type",req.refresh?"3":"4");
        fields.put("fresh_idx",Integer.toString(req.number));fields.put("fresh_idx_1h",Integer.toString(req.hour));
        fields.put("brush",Integer.toString(req.brush));
        fields.put("fetch_row",req.refresh?"1":Long.toString(1L+3L*req.brush));
        fields.put("y_num",req.refresh?"5":"4");fields.put("last_y_num","5");
        fields.put("domestic_zh_ps","10");fields.put("domestic_other_ps","10");
        fields.put("overseas_zh_ps","10");fields.put("overseas_other_ps","15");
        fields.put("last_showlist",req.shown);
        return "/x/web-interface/wbi/index/top/feed/rcmd?"+web.sign(fields);
    }
}
