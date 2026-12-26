package dev.qingying.viewer;

import org.json.JSONObject;
import dev.qingying.viewer.LoginPolicy.Restore;

/** A successful form submission only becomes active after independent account verification. */
final class Passport {
    // Only an explicit rejection or a proved account mismatch invalidates saved credentials.
    static final class Invalid extends Bili.Problem {
        final boolean refreshRejected;
        Invalid(String message){this(message,false);}
        Invalid(String message,boolean refreshRejected){super(message);this.refreshRejected=refreshRejected;}
    }
    static final class Recovery {
        final Restore state;
        final User user;
        private Recovery(Restore state,User user){this.state=state;this.user=user;}
        private Recovery(User user){this(Restore.VERIFIED,user);}
        private Recovery(Restore state){this(state,null);}
    }
    static final class User{
        Session session;
        String name="",face="",box="",member="";
        int level;
        long coins;
        boolean vip;
        boolean ready(AppPassport.Client client){
            return session!=null&&LoginState.validId(session.uid())&&session.checked(client,AppGrant.now());
        }
        void install(android.content.Context context){
            if(!box.isEmpty())session.remember(context,box);
            Session.active=session;
        }
    }
    static User finish(Session result,PassportForms api)throws Exception{
        User user=verify(result,api);
        user.box=result.seal();
        return user;
    }
    static Recovery resume(Session current,PassportForms api)throws Exception{
        api.checkOpen();
        if(!api.client.loginUnavailable().isEmpty())return new Recovery(Restore.NO_PROVIDER);
        if(current==null)return new Recovery(Restore.RETRY);
        long now=AppGrant.now();
        Restore step=current.beforeRestore(api.client,now);
        if(step.paused())return new Recovery(step);
        if(step==Restore.RENEW){
            try{
                Session replacement=current.renewed(api,now);
                if(replacement!=null){
                    User user=finish(replacement,api);
                    api.checkOpen();
                    current.confirm(api,replacement);
                    return new Recovery(user);
                }
            }catch(InterruptedException interrupted){
                Thread.currentThread().interrupt();throw interrupted;
            }catch(Exception unavailable){
                api.checkOpen();
                // A failed candidate never replaces a good session. Expired + offline is
                // retryable, so don't erase the encrypted refresh material in that case.
                Restore result=LoginPolicy.afterRenewalFailure(current.appActive(api.client,AppGrant.now()),
                    unavailable instanceof Invalid&&((Invalid)unavailable).refreshRejected);
                if(result!=Restore.CHECK)return new Recovery(result);
            }
        }
        if(!current.appActive(api.client,AppGrant.now()))return new Recovery(Restore.RETRY);
        try{return new Recovery(verify(current,api));}
        catch(Invalid invalid){
            // A local deadline can pass while the profile request is pending. Retry renewal.
            return new Recovery(current.appActive(api.client,AppGrant.now())?Restore.REJECTED:Restore.RETRY);
        }
    }
    static User verify(Session session,PassportForms api)throws Exception{
        api.checkOpen();
        session.inspect(api,AppGrant.now());
        api.checkOpen();
        JSONObject response;
        try{response=api.profile(session);}
        catch(java.io.IOException|org.json.JSONException e){throw new Bili.Problem("账号资料核验失败，请稍后重试");}
        JSONObject d=response.optJSONObject("data");
        LoginPolicy.Status result=LoginPolicy.profile(session.inspected(api.client,AppGrant.now()),session.uid(),
            response.opt("code"),d==null?null:d.opt("isLogin"),d==null?null:d.optString("mid"));
        if(result==LoginPolicy.Status.EXPIRED)throw new Invalid("账号会话已失效，请重新登录");
        if(result==LoginPolicy.Status.MISMATCH)throw new Invalid("App 令牌与账号资料不一致，请重新登录");
        if(result!=LoginPolicy.Status.VERIFIED)throw new Bili.Problem("账号状态暂时无法确认，请稍后重试");
        Bili.checked(response);
        api.checkOpen();
        session.verified(api.client,AppGrant.now());
        User user=new User();user.session=session;user.name=Clip.field(d,"uname");user.face=Clip.norm(Clip.field(d,"face"));
        user.vip=d.optInt("vipStatus")==1;user.coins=d.optLong("money");
        JSONObject vip=d.optJSONObject("vip_label");user.member=Clip.field(vip,"text");
        JSONObject level=d.optJSONObject("level_info");user.level=level==null?0:level.optInt("current_level");
        return user;
    }
    private Passport(){}
}
