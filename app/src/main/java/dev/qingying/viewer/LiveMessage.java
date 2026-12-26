package dev.qingying.viewer;

import java.util.concurrent.TimeUnit;
import okhttp3.CookieJar;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONObject;

/** A deliberate send. Reconnecting the read-only subscription must never resend text. */
final class LiveMessage {
    private static final String ORIGIN="https://live.bilibili.com";
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(12,TimeUnit.SECONDS).build();

    static boolean send(Session actor,long room,String message)throws Exception{
        if(room<=0||message==null||message.trim().isEmpty()||message.length()>100)
            throw new Bili.Problem("请检查直播间和弹幕内容");
        if(actor==null||actor!=Session.active||!actor.checked(AppPassport.installed,AppGrant.now()))
            throw new Bili.Problem("请重新登录后发送");
        String csrf=actor.csrf();
        if(csrf==null||csrf.isEmpty())throw new Bili.Problem("请重新登录后发送");
        FormBody body=new FormBody.Builder().add("roomid",Long.toString(room)).add("msg",message)
            .add("mode","1").add("color","16777215").add("fontsize","25").add("bubble","0")
            .add("rnd",Long.toString(System.currentTimeMillis()/1000)).add("room_type","0")
            .add("csrf",csrf).add("csrf_token",csrf).build();
        Request request=new Request.Builder().url("https://api.live.bilibili.com/msg/send")
            .header("User-Agent",Bili.UA).header("Cookie",actor.cookies())
            .header("Origin",ORIGIN).header("Referer",ORIGIN+"/"+room).post(body).build();
        if(actor!=Session.active||Thread.currentThread().isInterrupted())throw new Bili.Problem("发送已取消");
        try(Response response=HTTP.newCall(request).execute()){
            if(response.code()!=200)throw new Bili.Problem("发送未成功（HTTP "+response.code()+"）");
            JSONObject result=Bili.checked(new JSONObject(response.peekBody(65536).string()));
            String tip=result.optString("message","").trim();
            if(!tip.isEmpty()&&!"0".equals(tip)&&!"ok".equalsIgnoreCase(tip)&&!"success".equalsIgnoreCase(tip)&&!"成功".equals(tip))
                throw new Bili.Problem("弹幕未获确认，请检查直播间发言限制");
            return true;
        }
    }
}
