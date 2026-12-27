package dev.qingying.viewer;

import okhttp3.FormBody;
import okhttp3.Request;
import org.json.JSONObject;

/** A deliberate send. Reconnecting the read-only subscription must never resend text. */
final class LiveMessage {
    static boolean send(Session actor,long room,String message)throws Exception{
        if(room<=0||message==null||message.trim().isEmpty()||message.length()>100)
            throw new Bili.Problem("请检查直播间和弹幕内容");
        if(actor==null||actor!=Session.active||!actor.checked(AppPassport.installed,AppGrant.now()))
            throw new Bili.Problem("请重新登录后发送");
        String csrf=actor.csrf();
        if(csrf==null||csrf.isEmpty())throw new Bili.Problem("请重新登录后发送");
        String url=Bili.webWriteUrl(actor,"https://api.live.bilibili.com/msg/send","web_location","444.8");
        FormBody body=new FormBody.Builder().add("roomid",Long.toString(room)).add("msg",message)
            .add("mode","1").add("color","16777215").add("fontsize","25").add("bubble","0")
            .add("rnd",Long.toString(System.currentTimeMillis()/1000)).add("room_type","0")
            .add("csrf",csrf).add("csrf_token",csrf).build();
        Request request=new Request.Builder().url(url).post(body).build();
        JSONObject result=LiveRoomPost.execute(actor,room,request);
        String tip=result.optString("message","").trim();
        if(!tip.isEmpty()&&!"0".equals(tip)&&!"ok".equalsIgnoreCase(tip)&&!"success".equalsIgnoreCase(tip)&&!"成功".equals(tip))
            throw new Bili.Problem("弹幕未获确认，请检查直播间发言限制");
        return true;
    }
}
