package dev.qingying.viewer;

import org.json.*;
import okhttp3.FormBody;
import okhttp3.HttpUrl;

/** First-party App login only. A Web cookie or a Web refresh token cannot establish this grant. */
final class AppGrant {
    private final String issuer,uid,access,refresh;
    private final long issued,expires;
    private AppGrant(String issuer,String uid,String access,String refresh,long issued,long expires){
        this.issuer=issuer;this.uid=uid;this.access=access;this.refresh=refresh;
        this.issued=issued;this.expires=expires;
    }
    static long now(){return System.currentTimeMillis()/1000L;}
    private static Bili.Problem incomplete(){return new Bili.Problem("未取得有效的 App 授权，请重新登录");}
    private static long integer(JSONObject object,String key)throws Bili.Problem{
        Object v=object.opt(key);
        if(v instanceof Long||v instanceof Integer)return ((Number)v).longValue();
        throw incomplete();
    }
    static String token(JSONObject data,String key)throws Bili.Problem{
        Object value=data.opt(key);
        if(!(value instanceof String)||!((String)value).matches("[a-zA-Z0-9._~+/=-]{8,4096}"))throw incomplete();
        return (String)value;
    }
    static AppGrant issued(String issuer,String uid,JSONObject info,long now)throws Bili.Problem{
        if(!AppPassport.validId(issuer)||!LoginState.validId(uid)||info==null||now<=0)throw incomplete();
        if(!uid.equals(info.optString("mid")))throw new Bili.Problem("授权账号与登录账号不一致，请重新登录");
        long ttl=integer(info,"expires_in");
        if(ttl<=0||ttl>Integer.MAX_VALUE||now>Long.MAX_VALUE-ttl)throw incomplete();
        return new AppGrant(issuer,uid,token(info,"access_token"),token(info,"refresh_token"),now,now+ttl);
    }
    JSONObject pack()throws JSONException{
        return new JSONObject().put("issuer",issuer).put("mid",uid).put("issued",issued)
            .put("expires_in",expires-issued).put("access_token",access).put("refresh_token",refresh);
    }
    static AppGrant unpack(JSONObject saved,String uid)throws Bili.Problem{
        return issued(saved.optString("issuer"),uid,saved,integer(saved,"issued"));
    }
    private boolean belongsTo(AppPassport.Client client,String user){
        return client!=null&&uid.equals(user)&&issuer.equals(client.id());
    }
    boolean valid(AppPassport.Client client,String user,long now){
        return LoginPolicy.active(uid,user,issuer,client==null?null:client.id(),issued,expires,now);
    }
    long renewalAt(){
        return expires-Math.min(5*86400L,(expires-issued)/5);
    }
    long retryDelay(long now){return now>=expires?60:Math.min(300,Math.max(1,(expires-now)/2));}
    boolean due(AppPassport.Client client,String user,long now){
        return belongsTo(client,user)&&now>=issued&&now>=renewalAt();
    }
    LoginPolicy.Restore beforeRestore(AppPassport.Client client,String user,long now){
        return LoginPolicy.beforeRestore(client!=null&&client.loginUnavailable().isEmpty(),
            belongsTo(client,user),issued,renewalAt(),now);
    }
    static long lifetime(JSONObject data,String uid)throws Bili.Problem{
        if(data==null||!LoginState.validId(data.optString("mid")))
            throw new Bili.Problem("App 令牌核验未返回账号，请稍后重试");
        if(!data.optString("mid").equals(uid))throw new Passport.Invalid("App 令牌与当前账号不一致");
        long seconds=integer(data,"expires_in");
        if(seconds<=0)throw new Passport.Invalid("App 令牌已过期，请重新登录");
        if(seconds>Integer.MAX_VALUE)throw incomplete();
        return seconds;
    }
    AppGrant inspect(PassportForms api,String user,long now)throws Exception{
        if(!valid(api.client,user,now))throw new Passport.Invalid("App 授权已过期，请重新登录");
        long ttl=lifetime(api.info(access),uid);
        // An online check may shorten an authorization, never silently extend it.
        return new AppGrant(issuer,uid,access,refresh,issued,Math.min(expires,now+ttl));
    }
    Session renew(PassportForms api,String user,long now)throws Exception{
        if(!due(api.client,user,now))return null;
        JSONObject data=api.refresh(access,refresh);
        Session fresh=new Session();
        api.stage(fresh,data,now);
        if(!uid.equals(fresh.uid()))throw incomplete();
        return fresh;
    }
    void confirm(PassportForms api,String user,String session)throws Exception{
        if(!belongsTo(api.client,user)||session==null||session.isEmpty())throw incomplete();
        api.confirm(access,refresh,uid,session);
    }
    // The scanner gets a request for a fixed passport action. It never receives a refresh token.
    AppPassport.Prepared scan(AppPassport.Client client,String user,AppPassport.Action action,
            FormBody fields,String csrf,AppPassport.Attempt attempt,long now)throws Exception{
        if(!action.scan()||!valid(client,user,now)||csrf==null||csrf.isEmpty())throw incomplete();
        FormBody.Builder form=new FormBody.Builder().add("access_key",access).add("csrf",csrf).add("disable_rcmd","0");
        for(int i=0;i<fields.size();i++){
            String name=fields.name(i);
            if(!name.matches("qrcode_key|auth_code|env_key|transient|sms_type|captcha_key|code|verify_type|verify_key|verify_code|recaptcha_token|gee_challenge|gee_validate|gee_seccode"))
                throw incomplete();
            form.add(name,fields.value(i));
        }
        return client.authorize(action,form.build(),attempt);
    }
    byte[] community(AppPassport.Client client,String user,CommunityRpc rpc,byte[] message,long now)throws java.io.IOException{
        if(!valid(client,user,now))throw new Passport.Invalid("请重新登录");
        return rpc.fetch(message,access);
    }
    // Each App API action is pinned to one origin and path.
    String apiQuery(AppPassport.Client client,String user,AppPassport.Action action,String url,long now)throws Exception{
        if(!valid(client,user,now))throw new Passport.Invalid("请重新登录");
        boolean tv=action==AppPassport.Action.CAST;
        String origin=switch(action){
            case CAST -> Bili.API;
            case FEED,COIN,LIKE -> Bili.APP;
            case LIVE_FEED,LIVE_AREA,LIVE_TAGS,SAVE_LIVE_TAGS -> Bili.LIVE;
            default -> throw incomplete();
        };
        if(!url.startsWith(origin+action.path+"?")||url.indexOf('#')>=0||url.length()>4096)throw incomplete();
        HttpUrl target=HttpUrl.get(url);
        FormBody.Builder request=new FormBody.Builder();
        for(String name:target.queryParameterNames()){
            if(!name.matches("[a-zA-Z0-9_]+")||target.queryParameterValues(name).size()!=1
                    ||name.equals("access_key")||name.equals("mobile_access_key")||name.equals("refresh_token")
                    ||name.equals("appkey")||name.equals("sign")||target.queryParameter(name)==null)throw incomplete();
            request.add(name,target.queryParameter(name));
        }
        request.add("access_key",access);
        if(tv)request.add("mobile_access_key",access).add("actionKey","appkey");
        FormBody signed=client.authorize(action,request.build(),new AppPassport.Attempt()).fields;
        HttpUrl result=AppPassport.query(target,signed);
        if(!access.equals(result.queryParameter("access_key"))||result.queryParameterValues("access_key").size()!=1
            ||result.queryParameter("refresh_token")!=null||result.toString().length()>16384)throw incomplete();
        return result.toString();
    }
}
