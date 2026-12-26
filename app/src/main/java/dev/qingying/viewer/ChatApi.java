package dev.qingying.viewer;

import android.net.Uri;
import static dev.qingying.viewer.CommunityRpc.*;
import java.util.*;
import org.json.*;

/** A one-to-one conversation. Reads never acknowledge, send or change a preference. */
final class ChatApi {
    private static final String VC="https://api.vc.bilibili.com";
    private static final String SETTING=VC+"/link_setting/v1/link_setting/";
    static final String REPORT="https://space.bilibili.com/ajax/report/add";
    static final int PUSH=0,TOP=1,MUTE=2,BLOCK=3;
    final long peer;
    final Session user;
    ChatApi(long peer){this.peer=peer;user=Session.active;}
    boolean valid(){return peer>0&&user!=null&&user==Session.active&&!Long.toString(peer).equals(user.uid());}
    private void check()throws Bili.Problem{if(!valid())throw new Bili.Problem("请重新登录后打开私信");}
    static boolean allowed(String url){
        return (SETTING+"set_push_ss").equals(url)
            ||(SETTING+"set_msg_dnd").equals(url)||REPORT.equals(url);
    }
    private JSONObject read(String url)throws Exception{
        check();
        JSONObject response=Bili.raw(url,user,null);check();
        if(response.optInt("code")==1000004)return new JSONObject();
        return Bili.checked(response).getJSONObject("data");
    }
    private void write(String endpoint,String form)throws Exception{
        check();
        if(!allowed(endpoint))throw new Bili.Problem("不支持此操作");
        JSONObject result=Bili.raw(endpoint,user,form);check();
        if(REPORT.equals(endpoint)&&result.has("status")){
            if(!result.optBoolean("status"))throw new Bili.Problem("未能提交举报，请稍后再试");
            return;
        }
        if(result.optInt("code",-1)!=0){
            String reason=Clip.field(result,"message");
            if(!reason.isEmpty()&&reason.length()<=96&&!"0".equals(reason))throw new Bili.Problem(reason);
            Bili.checked(result);
        }
    }
    private String common(){return "&build=0&mobi_app=web&csrf_token="+Uri.encode(user.csrf());}
    JSONObject history(long before)throws Exception{
        check();
        return MobileChat.messages(MESSAGES.read(user,MobileChat.history(peer,before)));
    }
    void send(String text)throws Exception{
        check();
        byte[] msg=MobileChat.message(Long.parseLong(user.uid()),peer,UUID.randomUUID().toString(),System.currentTimeMillis()/1000,text);
        MobileChat.receipt(SEND.submit(user,msg));
    }
    boolean state(int id)throws Exception{
        check();
        switch(id){
            case BLOCK:return read("/x/relation?fid="+peer).getInt("attribute")==128;
            case TOP:return MobileChat.pinned(SESSION.read(user,MobileChat.session(peer)),peer);
            case PUSH:return read(SETTING+"get_session_ss?talker_uid="+peer+common()).getInt("push_setting")==0;
            case MUTE:
                JSONArray list=read(SETTING+"get_msg_dnd?own_uid="+user.uid()+"&uids_str="+peer+common()).optJSONArray("uid_settings");
                for(int i=0;list!=null&&i<list.length();i++){
                    JSONObject item=list.optJSONObject(i);
                    if(item!=null&&item.optLong("uid",peer)==peer)return item.optInt("setting")==1;
                }
                return false;
            default:throw new IllegalArgumentException();
        }
    }
    void change(int id,boolean enable)throws Exception{
        check();
        switch(id){
            case BLOCK:Bili.post("/x/relation/modify","fid="+peer+"&act="+(enable?5:6)+"&re_src=11",user);break;
            case PUSH:write(SETTING+"set_push_ss","talker_uid="+peer+"&setting="+(enable?0:1)+common());break;
            case TOP:
                byte[] response=(enable?PIN:UNPIN).submit(user,MobileChat.session(peer));
                if(enable)MobileChat.checkPin(response);
                break;
            case MUTE:write(SETTING+"set_msg_dnd","uid="+user.uid()+"&dnd_uid="+peer+"&setting="+(enable?1:0)+common());break;
            default:throw new IllegalArgumentException();
        }
    }
    void report(int reason)throws Exception{
        if(reason<1||reason>3)throw new IllegalArgumentException();
        write(REPORT,"mid="+peer+"&reason="+reason);
    }
}
