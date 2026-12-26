package dev.qingying.viewer;

import org.json.*;
import okhttp3.FormBody;

/** Synthetic, in-memory authorization replies. This package has no Internet permission. */
final class AppGrantLab {
    private static final String EXAMPLE="fixture-app-access";
    private static final String RENEW="fixture-app-refresh";
    private static final long START=1700000000L;
    private static final String PATH="https://api.bilibili.com/x/tv/playurl?cid=123";
    private final Lab lab;
    AppGrantLab(Lab lab){this.lab=lab;}
    static final class Issuer implements AppPassport.Client {
        String key="qa.client";
        int renewals,uses;
        JSONObject refreshed;
        public String id(){return key;}
        public FormBody prepare(AppPassport.Action action,FormBody form){
            if(action==AppPassport.Action.CAST)uses++;
            return form;
        }
        final PassportForms api=new PassportForms(this){
            @Override JSONObject info(String access)throws Exception{
                if(!EXAMPLE.equals(access))throw new AssertionError("Wrong authorization material");
                return new JSONObject().put("mid",314).put("expires_in",3600);
            }
            @Override JSONObject refresh(String access,String refresh){
                if(!EXAMPLE.equals(access)||!RENEW.equals(refresh))throw new AssertionError("Wrong refresh material");
                renewals++;return refreshed;
            }
        };
    }
    private static JSONObject pair(String k,String v)throws JSONException{return new JSONObject().put("name",k).put("value",v);}
    static JSONObject reply(String uid,long ttl)throws JSONException{
        JSONArray jar=new JSONArray().put(pair("DedeUserID",uid)).put(pair("SESSDATA","offline-test"))
            .put(pair("bili_jct","offline-verify")).put(pair("ignored_cookie","ignored-value"));
        return new JSONObject().put("status",0).put("token_info",new JSONObject()
            .put("mid",Long.parseLong(uid)).put("access_token",EXAMPLE).put("refresh_token",RENEW).put("expires_in",ttl))
            .put("cookie_info",new JSONObject().put("cookies",jar));
    }
    static Session create(Issuer client,String uid,long ttl)throws Exception{
        Session fixture=new Session();fixture.acceptApp(reply(uid,ttl),client,START);return fixture;
    }
    private void invalid(JSONObject data)throws Exception{
        Session s=new Session();
        try{s.acceptApp(data,new Issuer(),START);throw new AssertionError("Invalid App authorization accepted");}
        catch(Bili.Problem rejected){lab.check(s.uid()==null,"Rejected grant modified cookie state");}
    }
    // Force the absent-provider case even when a local build has its own authorized component.
    private static final class RequestCheck extends PassportForms {
        RequestCheck(){super(new AppPassport.QingYing(null));}
        @Override okhttp3.Response exchange(okhttp3.Request req){
            throw new AssertionError("Attempted transport without login configuration");
        }
        void preflight(Lab lab)throws Exception{
            for(int i=0;i<4;i++){
                try{
                    switch(i){
                        case 0:registration();break;
                        case 1:send("86","13000000000",null);break;
                        case 2:sms("86","13000000000","000042","fixture-ticket");break;
                        case 3:password("fixture@example.invalid",new Secret(new android.text.SpannableStringBuilder("offline-only")),null);break;
                    }
                    throw new AssertionError("Missing component was not detected");
                }catch(Bili.Problem e){
                    lab.check(LoginPolicy.MISSING.equals(e.getMessage()),"Local configuration error before sending");
                }
            }
        }
    }
    void verify(){
        lab.check(lab.getPackageName().endsWith(".lab")&&Session.active==null&&!Session.stored(lab),"Synthetic grant isolation");
        try{
            new RequestCheck().preflight(lab);
            android.content.SharedPreferences old=lab.getSharedPreferences("account",0);
            old.edit().putString("box","old-web-only-fixture").apply();
            lab.check(!Session.stored(lab),"Legacy cookie-only session must not be recognized");
            Session.discardLegacy(lab);
            lab.check(!old.contains("box"),"Legacy login data removed");
            for(String field:new String[]{"mid","access_token","refresh_token","expires_in"}){
                JSONObject d=reply("314",3600);d.getJSONObject("token_info").remove(field);invalid(d);
            }
            for(Object bad:new Object[]{0,-1,Long.MAX_VALUE,"7200",JSONObject.NULL,true,4.5}){
                JSONObject d=reply("314",3600);d.getJSONObject("token_info").put("expires_in",bad);invalid(d);
            }
            for(Object bad:new Object[]{null,"","bad code","token&extra=true","test\nnewline",false,12345678}){
                JSONObject d=reply("314",3600);d.getJSONObject("token_info").put("access_token",bad);invalid(d);
            }
            for(Object status:new Object[]{null,1,2,3,4,"0",false})invalid(reply("314",3600).put("status",status));
            JSONObject d=reply("314",3600);d.getJSONObject("token_info").put("mid",315);invalid(d);
            d=reply("314",3600);d.getJSONObject("cookie_info").getJSONArray("cookies").put(pair("DedeUserID","315"));invalid(d);
            d=reply("314",3600);d.remove("cookie_info");invalid(d);
            d=reply("314",3600);d.remove("token_info");invalid(d.put("refresh_token",RENEW));
            Issuer client=new Issuer(),other=new Issuer();other.key="qa.other";
            Session account=create(client,"314",3600);
            lab.check(account.appActive(client,START)&&!account.appActive(other,START)&&!account.appActive(null,START),"Authorization issuer");
            lab.check(account.appActive(client,START+3599)&&!account.appActive(client,START+3600)&&!account.appActive(client,START-1),"Grant expiry");
            String header=account.cookies();
            lab.check(!header.contains(EXAMPLE)&&!header.contains(RENEW)&&!header.contains("ignored-value"),"Restricted cookie serialization");
            String packed=account.seal();
            lab.check(!packed.contains(RENEW)&&!packed.contains(EXAMPLE)&&!packed.contains("offline-test"),"Grant not in cleartext");
            account.remember(lab,packed);
            old.edit().putString("box","old-web-only-fixture").apply();
            Session.discardLegacy(lab);
            lab.check(!old.contains("box")&&Session.stored(lab),"Pruning old logins preserved App authorization");
            Session restored=Session.restore(lab);
            lab.check(restored.appActive(client,START+12),"Encrypted grant reload");
            lab.check(restored.cookies().equals(header),"Stable authenticated cookie header across restart");
            AppPassport.Action tv=AppPassport.Action.CAST;
            try{restored.authorizeApi(client,tv,PATH,START+1);throw new AssertionError("Unverified grant");}
            catch(Bili.Problem expected){lab.check(client.uses==0,"Cold start must validate before issuing grants");}
            try{restored.verified(client,START+1);throw new AssertionError("Uninspected session");}
            catch(Passport.Invalid expected){lab.check(!restored.checked(client,START+1),"Cookie and cached grant alone cannot activate a session");}
            restored.inspect(client.api,START+1);
            lab.check(!restored.checked(client,START+1),"Token alone cannot authorize a session");
            restored.verified(client,START+1);
            String signed=restored.authorizeApi(client,tv,PATH,START+1);
            lab.check(signed.startsWith(PATH+"&")&&signed.contains("access_key="+EXAMPLE)
                &&signed.contains("mobile_access_key="+EXAMPLE)&&!signed.contains(RENEW)&&client.uses==1,"App-authorized TV request");
            try{restored.authorizeApi(other,tv,PATH,START+1);throw new AssertionError("Wrong issuer");}
            catch(Bili.Problem expected){lab.check(other.uses==0,"Wrong issuer has no grant");}
            try{restored.authorizeApi(client,tv,PATH,START+3600);throw new AssertionError("Expired grant");}
            catch(Bili.Problem expected){lab.check(client.uses==1,"Expired TV grant was skipped");}
            for(String bad:new String[]{"/not-tv",PATH+"#fragment",PATH+"&cid=2",PATH+"&refresh_token=X",
                PATH.replace("api.bilibili.com","api.bilibili.com.example.invalid"),PATH.replace("https:","http:")}){
                try{restored.authorizeApi(client,tv,bad,START+1);throw new AssertionError("Wrong path");}
                catch(Bili.Problem expected){lab.check(client.uses==1,"No authorization for unrelated APIs");}
            }
            lab.check(restored.renewed(client.api,START+100)==null&&client.renewals==0,"Unneeded refresh");
            client.refreshed=reply("314",7200);
            Session renewed=restored.renewed(client.api,START+3500);
            lab.check(renewed!=null&&renewed.appActive(client,START+3700)&&"314".equals(renewed.uid()),"Same-account refresh candidate");
            lab.check(restored.renewed(client.api,START+3501)==null&&client.renewals==1,"Repeated renewals throttled");
            lab.check(!Session.restore(lab).appActive(client,START+3700)&&Session.active==null,"Unverified replacement not installed");
            client.refreshed=reply("315",7200);
            try{account.renewed(client.api,START+3600);throw new AssertionError("Refreshed as a different user");}
            catch(Bili.Problem expected){lab.check(account.cookies().equals(header),"Failed renewal preserved previous session");}
            client.refreshed=reply("314",7200);
            lab.check(create(client,"314",31*86400).renewed(client.api,START+26*86400L)!=null&&client.renewals==3,"Long-lived grant renewal window");
        }catch(Exception ex){throw new AssertionError("App authorization lab failed",ex);}
        finally{Session.forget(lab);}
    }
}
