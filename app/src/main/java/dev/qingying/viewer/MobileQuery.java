package dev.qingying.viewer;

import java.util.*;

/** Android metadata reads. No account credentials in these URLs. */
enum MobileQuery {
    PROFILE("app.bilibili.com","/x/v2/space"),
    ARCHIVE("app.bilibili.com","/x/v2/space/archive/cursor"),
    ARTICLES("app.bilibili.com","/x/v2/space/article"),
    SERIES("app.bilibili.com","/x/v2/space/series"),
    COLLECTION("app.bilibili.com","/x/v2/space/season/videos"),
    SUGGEST("app.bilibili.com","/x/v2/search/suggest3"),
    POPULAR("app.bilibili.com","/x/v2/show/popular"),
    RANK("app.bilibili.com","/x/v2/rank"),
    VIEW("app.bilibili.com","/x/v2/view"),
    SEASON("api.bilibili.com","/pgc/view/v2/app/season");

    final String endpoint;
    MobileQuery(String host,String path){endpoint="https://"+host+path;}
    String url(String... fields){
        SortedMap<String,String> p=new TreeMap<>();
        p.put("build","8430300");p.put("version","8.43.0");p.put("channel","master");
        p.put("platform","android");p.put("mobi_app","android");p.put("device","android");
        p.put("c_locale","zh_CN");p.put("s_locale","zh_CN");p.put("statistics",Constants.statisticsApp);
        p.put("https_url_req","1");p.put("ts",Long.toString(System.currentTimeMillis()/1000));p.put("appkey",Constants.appKey);
        for(int i=0;i<fields.length;i+=2)p.put(fields[i],fields[i+1]);
        String q=AppSign.canonical(p);return endpoint+"?"+q+"&sign="+AppSign.sign(q);
    }
}
