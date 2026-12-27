package dev.qingying.viewer;

import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.JSONObject;

/** One-shot writes to the live API. Never follow a redirect or replay an uncertain POST. */
final class LiveRoomPost {
    private static final String ORIGIN="https://live.bilibili.com";
    private static final String ENTRY=Bili.LIVE+"/xlive/web-room/v1/index/roomEntryAction";
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(12,TimeUnit.SECONDS).build();
    private LiveRoomPost(){}

    static Request entryRequest(long room,String csrf)throws Exception{
        if(room<=0||csrf==null||csrf.isEmpty())throw new Bili.Problem("直播间或账号无效");
        HttpUrl url=HttpUrl.get(ENTRY).newBuilder().addQueryParameter("csrf",csrf).build();
        String data=new JSONObject().put("room_id",room).put("platform","pc").toString();
        return new Request.Builder().url(url)
            .post(RequestBody.create(data,MediaType.get("application/json; charset=utf-8"))).build();
    }

    static JSONObject execute(Session actor,long room,Request post)throws Exception{
        if(actor==null||actor!=Session.active||!actor.checked(AppPassport.installed,AppGrant.now()))
            throw new Bili.Problem("请重新登录");
        HttpUrl url=post.url();
        if(!url.isHttps()||!url.host().equals("api.live.bilibili.com")||url.port()!=443||
           !(url.encodedPath().equals("/msg/send")||url.encodedPath().equals("/xlive/web-room/v1/index/roomEntryAction")))
            throw new Bili.Problem("直播请求地址无效");
        Request request=post.newBuilder().header("User-Agent",Bili.UA).header("Cookie",actor.cookies())
            .header("Origin",ORIGIN).header("Referer",ORIGIN+"/"+room).build();
        if(actor!=Session.active||Thread.currentThread().isInterrupted())throw new Bili.Problem("发送已取消");
        try(Response response=HTTP.newCall(request).execute()){
            if(response.code()!=200)throw new Bili.Problem("发送未成功（HTTP "+response.code()+"）");
            return Bili.checked(new JSONObject(response.peekBody(65536).string()));
        }
    }
}
