package dev.qingying.viewer;

import android.text.SpannableStringBuilder;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.*;
import okhttp3.*;
import org.json.*;

/** Exercise the production request builder and session verifier with synthetic Passport responses. */
final class PassportProtocolLab {
    private static final String ACCOUNT="314";
    private static final String SAFE_URL="https://passport.bilibili.com/h5-app/passport/risk/verify"
        +"?tmp_token=local-only&request_id=fixture-request&source=risk";
    private final Lab lab;
    private final Signer signer=new Signer();
    private final Fake api=new Fake();
    private static void require(boolean ok,String what){if(!ok)throw new AssertionError("Passport: "+what);}
    private static final class Signer implements PassportSigner {
        boolean fail;
        int calls;
        byte[] buffer;
        public String clientId(){return "qy-test-issuer";}
        public String mobileApp(){return "qingying";}
        public String sign(String action,byte[] fields){
            calls++;buffer=fields;
            String[] parts=new String(fields,StandardCharsets.UTF_8).split("&");
            String previous="";
            for(String entry:parts){
                String field=entry.split("=",2)[0];
                require(field.compareTo(previous)>0&&!field.equals("sign"),"canonical ordering");
                previous=field;
            }
            if(fail)throw new IllegalStateException("PRIVATE_SDK_FAILURE");
            return "offline-test-signature";
        }
    }
    private static JSONObject pair(String key,Object value)throws Exception{return new JSONObject().put(key,value);}
    private static PassportForms.Proof proof(PassportForms.Challenge issued)throws Exception{
        return new PassportForms.Proof(issued,pair("geetest_challenge","proof-1").put("geetest_validate","proof-2")
            .put("geetest_seccode","proof-3"));
    }
    private final class Fake extends PassportForms {
        int checks,profiles,renewals,confirms,keys,sends,verifySends,exchanges;
        String mode="",publicKey,attemptId;
        Fake(){super(new AppPassport.QingYing(signer));}
        @Override JSONObject profile(Session session)throws Exception{
            profiles++;
            require(!session.cookies().contains("fixture-app-"),"profile request contains no App authorization");
            if(mode.equals("profileOffline"))throw new java.io.IOException("PRIVATE_FAILURE");
            return pair("code",0).put("data",pair("mid",mode.equals("otherProfile")?315:314)
                .put("isLogin",!mode.equals("profileExpired")).put("uname","本地核验"));
        }
        @Override Verification verify(android.app.Activity a,Challenge issued,Bili.Success<Proof> ok,Bili.Failure fail){
            boolean[] closed={false};
            Bili.MAIN.post(()->{
                if(closed[0])return;
                try{ok.accept(proof(issued));}catch(Exception e){throw new AssertionError(e);}
            });
            return accepted->closed[0]=true;
        }
        @Override Response exchange(Request r)throws Exception{
            require(r.isHttps()&&r.url().host().equals("passport.bilibili.com")&&r.header("Cookie")==null
                &&r.header("Authorization")==null&&"no-store".equals(r.header("Cache-Control")),"origin or headers");
            String path=r.url().encodedPath();
            Map<String,String> q=new HashMap<>();
            if(r.body() instanceof FormBody){
                FormBody b=(FormBody)r.body();
                for(int i=0;i<b.size();i++)require(q.put(b.name(i),b.value(i))==null,"duplicate form");
            }
            for(String key:r.url().queryParameterNames())require(q.put(key,r.url().queryParameter(key))==null,"duplicate query");
            if(!path.equals("/x/passport-login/web/key")&&!path.startsWith("/x/safecenter/user/")
                    &&!path.equals("/x/safecenter/captcha/pre")){
                require("offline-test-signature".equals(q.get("sign"))&&"qy-test-issuer".equals(q.get("appkey")),"signed request");
                require("qingying".equals(q.get("mobi_app"))&&"android".equals(q.get("platform")),"identity");
                require(q.get("ts")!=null&&Math.abs(Long.parseLong(q.get("ts"))-AppGrant.now())<15,
                    "runtime timestamp is in seconds");
                require(Integer.toString(BuildConfig.VERSION_CODE).equals(q.get("build")),"version follows this APK");
                for(AppPassport.Action action:AppPassport.Action.values()){
                    if(!action.login()||!action.path.equals(path))continue;
                    String locale=q.get("c_locale");
                    require(locale!=null&&locale.equals(q.get("s_locale"))&&!locale.isEmpty(),"consistent locale");
                    require("auto".equals(BuildConfig.QY_LOCALE)||BuildConfig.QY_LOCALE.equals(locale),"configured locale");
                    require(BuildConfig.QY_CHANNEL.equals(q.get("channel")),"configured distribution channel");
                    require(!q.containsKey("access_key"),"no previous account on initial sign-in");
                }
                for(byte b:signer.buffer)require(b==0,"signer buffer not cleared");
            }
            int code=0;
            JSONObject data=new JSONObject();
            switch(path){
                case "/x/passport-login/web/key":
                    keys++;require(r.method().equals("GET")&&q.isEmpty(),"key request isolation");
                    if(publicKey==null){
                        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048);
                        publicKey="-----BEGIN PUBLIC KEY-----\n"+Base64.encodeToString(gen.generateKeyPair().getPublic().getEncoded(),Base64.NO_WRAP)+"\n-----END PUBLIC KEY-----";
                    }
                    data.put("key",publicKey).put("hash","test-salt");break;
                case "/x/passport-login/sms/send":
                    sends++;
                    require(r.method().equals("POST")&&r.url().query()==null
                        &&q.get("buvid").equals(r.header("buvid"))&&q.get("login_session_id").equals(r.header("X-Request-ID")),
                        "SMS context");
                    attemptId=q.get("login_session_id");
                    data.put("captcha_key","fixture-ticket").put("recaptcha_url","");break;
                case "/x/passport-login/login/sms":
                case "/x/passport-login/oauth2/login":
                    require(r.method().equals("POST")&&r.url().query()==null&&q.get("device_id").equals(q.get("buvid"))
                        &&Base64.decode(q.get("dt"),Base64.NO_WRAP).length==256,"native login nonce");
                    if(path.endsWith("sms")){
                        require(q.get("login_session_id").equals(attemptId)&&"fixture-ticket".equals(q.get("captcha_key")),"login continuity");
                    }else require(Base64.decode(q.get("password"),Base64.NO_WRAP).length==256,"password envelope");
                    if(mode.equals("risk"))data=pair("status",2).put("url",SAFE_URL);
                    else{
                        data=AppGrantLab.reply(ACCOUNT,3600);
                        if(mode.equals("missingTtl"))data.getJSONObject("token_info").remove("expires_in");
                    }
                    break;
                case "/x/passport-login/oauth2/info":
                    checks++;
                    require(r.method().equals("GET")&&r.body()==null
                        &&q.get("access_key").startsWith("fixture-app-")&&!q.containsKey("refresh_token")&&!q.containsKey("session"),
                        "independent App verification");
                    if(mode.equals("noAccess"))code=-101;
                    if(mode.equals("offline"))throw new java.io.IOException("PRIVATE_FAILURE");
                    if(mode.equals("rate"))code=-412;
                    data.put("mid",mode.equals("otherToken")?315:314).put("expires_in",mode.equals("expired")?0:7200);
                    if(mode.equals("malformed"))data.remove("mid");
                    break;
                case "/x/passport-login/oauth2/refresh_token":
                    renewals++;
                    require(r.method().equals("POST")&&"fixture-app-refresh".equals(q.get("refresh_token"))
                        &&"fixture-app-access".equals(q.get("access_key"))&&!q.containsKey("session"),"refresh source");
                    if(mode.equals("refreshOffline"))throw new java.io.IOException("PRIVATE_FAILURE");
                    if(mode.equals("revoked"))code=-101;
                    data=AppGrantLab.reply(mode.equals("otherRenew")?"315":ACCOUNT,7200);
                    data.getJSONObject("token_info").put("access_token","fixture-app-new");
                    data.getJSONObject("cookie_info").getJSONArray("cookies").getJSONObject(1).put("value","fixture-new-cookie");
                    break;
                case "/x/passport-login/confirm/refresh":
                    confirms++;
                    require(r.method().equals("POST")&&"fixture-app-refresh".equals(q.get("refresh_token"))
                        &&"fixture-app-access".equals(q.get("access_key"))&&ACCOUNT.equals(q.get("mid"))
                        &&"fixture-new-cookie".equals(q.get("session")),"old owner confirms checked replacement");
                    if(mode.equals("confirmFailed"))code=-400;
                    data=null;break;
                case "/x/safecenter/user/info":
                    require(r.method().equals("GET")&&"local-only".equals(q.get("tmp_code")),"safety target");
                    data.put("account_info",pair("mid",314).put("hide_tel","131****1212").put("tel_verify",true));break;
                case "/x/safecenter/captcha/pre":
                    data.put("recaptcha_token","local-recaptcha").put("gee_gt","local-gt").put("gee_challenge","local-initial");break;
                case "/x/safecenter/common/sms/send":
                    verifySends++;
                    require("proof-2".equals(q.get("gee_validate"))&&"local-only".equals(q.get("tmp_code"))
                        &&SAFE_URL.equals(r.header("Referer")),"safety send binds proof");
                    data.put("captcha_key","safety-ticket");break;
                case "/x/safecenter/login/tel/verify":
                    require("000042".equals(q.get("code"))&&"safety-ticket".equals(q.get("captcha_key"))
                        &&"fixture-request".equals(q.get("request_id"))&&"risk".equals(q.get("source"))
                        &&SAFE_URL.equals(r.header("Referer")),"safety submission");
                    data.put("code","local-oauth-code");break;
                case "/x/passport-login/oauth2/access_token":
                    exchanges++;
                    require("authorization_code".equals(q.get("grant_type"))&&"local-oauth-code".equals(q.get("code"))
                        &&r.header("Referer")==null&&!q.containsKey("tmp_code"),"one-time verification");
                    data=AppGrantLab.reply(ACCOUNT,3600);break;
                default:throw new AssertionError("Unexpected Passport destination");
            }
            JSONObject body=pair("code",code).put("message","PRIVATE_SERVER_DETAIL").put("data",data);
            return new Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(ResponseBody.create(body.toString(),MediaType.get("application/json"))).build();
        }
    }
    PassportProtocolLab(Lab lab){this.lab=lab;}
    private Session candidate(long age)throws Exception{
        Session session=new Session();session.acceptApp(AppGrantLab.reply(ACCOUNT,3600),api.client,AppGrant.now()-age);
        return session;
    }
    private void rejects(Bili.Job<?> action,String name)throws Exception{
        try{action.run();throw new AssertionError("Expected rejection: "+name);}
        catch(Bili.Problem expected){
            require(!expected.getMessage().contains("PRIVATE")&&!expected.getMessage().contains("fixture"),"no sensitive errors");
        }
    }
    /** Each synthetic failure must be distinguishable, sanitized and handled in one round trip. */
    private static final class SendProbe extends PassportForms {
        final Object outcome;
        int requests;
        SendProbe(boolean signed,PassportSigner signer,Object outcome){
            super(new AppPassport.QingYing(signed?signer:null));this.outcome=outcome;
        }
        @Override Response exchange(Request r)throws Exception{
            require(++requests==1&&r.url().encodedPath().equals(AppPassport.Action.SEND.path),"no retry or fallback");
            if(outcome instanceof java.io.IOException)throw (java.io.IOException)outcome;
            int http=outcome instanceof Integer?(Integer)outcome:200;
            return new Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(http).message("PRIVATE_HTTP")
                .body(ResponseBody.create(String.valueOf(outcome),MediaType.get("application/json"))).build();
        }
        void verifyFailure(String expected,boolean blocked)throws Exception{
            try{send("86","13000000000",null);throw new AssertionError("Failure issued an SMS ticket");}
            catch(Bili.Problem rejected){
                String hint=rejected.getMessage();
                if(blocked)require(LoginPolicy.MISSING.equals(hint)&&requests==0,"missing configuration blocks transport");
                else require(hint.contains("发送短信")&&hint.contains(expected)&&requests==1,"accurate rejection context");
                require(!hint.contains("PRIVATE")&&!hint.contains("13000000000")&&!hint.contains("fixture"),"private diagnostic");
            }
        }
    }
    private int exerciseErrors()throws Exception{
        int n=0;
        for(int error:new int[]{-400,-1,-2,-3,-412,81234}){
            String reply=pair("code",error).put("message","PRIVATE_SERVER_DETAIL").toString();
            for(boolean signed:new boolean[]{false,true}){
                new SendProbe(signed,signer,reply).verifyFailure("（"+error+"）",!signed);n++;
            }
        }
        Object[][] failures={
            {400,"HTTP 400"},{403,"HTTP 403"},{429,"HTTP 429"},
            {new java.net.UnknownHostException("PRIVATE_HOST"),"解析"},
            {new java.net.ConnectException("PRIVATE_ADDRESS"),"连接到账号服务"},
            {new java.net.NoRouteToHostException("PRIVATE_HOST"),"连接到账号服务"},
            {new java.net.SocketTimeoutException("PRIVATE_TIMEOUT"),"勿连续请求"},
            {new javax.net.ssl.SSLHandshakeException("PRIVATE_SERVER"),"安全连接"},
            {new java.io.IOException("PRIVATE_FAILURE"),"网络连接中断"},
            {"PRIVATE_INVALID_JSON","格式有误"},
            {pair("code","-400"),"有效的业务码"},
            {pair("code",Long.MAX_VALUE),"超出范围"},
            {pair("code",0),"有效数据"}
        };
        for(Object[] fault:failures){
            new SendProbe(true,signer,fault[0]).verifyFailure((String)fault[1],false);n++;
        }
        JSONObject data=pair("recaptcha_url",JSONObject.NULL).put("captcha_key","fixture-ticket");
        SendProbe valid=new SendProbe(true,signer,pair("code",0).put("data",data));
        require("fixture-ticket".equals(valid.send("86","13000000000",null))&&valid.requests==1,"present ticket and null challenge");n++;
        return n;
    }
    int exercise()throws Exception{
        int checks=0;
        require(Session.active==null&&!Session.stored(lab),"test isolation");
        api.beginLogin(false);
        String ticket=api.send("86","13000000000",null);
        Passport.User signed=api.sms("86","13000000000","000042",ticket);
        require(signed.session.checked(api.client,AppGrant.now())&&api.checks==1&&api.profiles==1&&api.keys==1,"SMS confirmation");checks++;
        String previous=api.attemptId;
        rejects(()->api.sms("86","13000000000","000042",ticket),"used SMS ticket");
        api.beginLogin(false);String next=api.send("86","13000000000",null);
        rejects(()->api.sms("86","13000000001","000042",next),"recipient mismatch");
        require(api.keys==1,"replay and other number blocked before key request");checks++;
        require(!previous.equals(api.attemptId),"new attempt identifier");checks++;
        api.beginLogin(true);
        api.mode="missingTtl";
        Passport.User password=api.password("lab@example.invalid",new PassportForms.Secret(new SpannableStringBuilder("offline-only")),null);
        require(password.session.checked(api.client,AppGrant.now())&&api.keys==2&&api.profiles==2&&api.checks==2,
            "password with a single lifetime lookup");checks++;
        api.mode="";api.sms("86","13000000000","000042",next);checks++;
        for(String failure:new String[]{"otherProfile","otherToken","expired","noAccess","profileExpired","malformed","profileOffline","offline","rate"}){
            api.mode=failure;
            int before=api.profiles;
            rejects(()->Passport.finish(candidate(0),api),failure);
            if(!failure.contains("Profile")&&!failure.startsWith("profile"))require(before==api.profiles,"Cookie cannot mask App failure");
            require(!Session.stored(lab)&&Session.active==null,"failed session must not be installed");checks++;
        }
        api.mode="";
        Session old=candidate(3500);
        Passport.User changed=Passport.resume(old,api).user;
        require(changed.session!=old&&api.renewals==1&&api.confirms==1&&changed.session.cookies().contains("fixture-new-cookie")
            &&!old.cookies().contains("fixture-new-cookie")&&!changed.box.isEmpty(),"confirmed renewal");checks++;
        String feed=changed.session.authorizeApi(api.client,AppPassport.Action.FEED,FeedSource.APP.request(new FeedSource.Sequence().prepare(true,0,"wifi",2,1),fields->{throw new AssertionError("WBI on App feed");}),AppGrant.now());
        require(feed.contains("access_key=fixture-app-new")&&feed.contains("sign=offline-test-signature")
            &&!feed.contains("refresh")&&!feed.contains("cookie")&&!feed.contains("mobile_access_key"),"route-specific access");checks++;
        for(String failure:new String[]{"confirmFailed","otherRenew","refreshOffline"}){
            api.mode=failure;
            Session live=candidate(3500);
            require(Passport.resume(live,api).user.session==live,"preserve usable session after "+failure);checks++;
        }
        require(api.confirms==2,"never confirm a different user");checks++;
        api.mode="refreshOffline";Session expired=candidate(3700);
        require(Passport.resume(expired,api).state==LoginPolicy.Restore.RETRY,"offline renewal");
        require(Passport.resume(expired,api).state==LoginPolicy.Restore.RETRY,"throttled renewal");checks++;
        api.mode="revoked";require(Passport.resume(candidate(3700),api).state==LoginPolicy.Restore.REJECTED,"explicit expiry");checks++;
        api.mode="noAccess";require(Passport.resume(candidate(0),api).state==LoginPolicy.Restore.REJECTED,"rejection with valid cookie");checks++;
        api.mode="otherToken";
        require(Passport.resume(candidate(3700),api).state==LoginPolicy.Restore.RETRY,
            "rejection of a replacement alone must not discard the saved session");checks++;
        api.mode="";
        Session saved=candidate(0);
        PassportForms absent=new PassportForms(new AppPassport.QingYing(null)){
            @Override Response exchange(Request r){throw new AssertionError("Network with provider absent");}
        };
        PassportForms changedClient=new PassportForms(new AppGrantLab.Issuer()){
            @Override Response exchange(Request r){throw new AssertionError("Network with unrelated client");}
        };
        require(Passport.resume(saved,absent).state==LoginPolicy.Restore.NO_PROVIDER,"missing provider preserves session");
        require(Passport.resume(saved,changedClient).state==LoginPolicy.Restore.OTHER_PROVIDER,"different provider preserves session");
        require(!saved.checked(api.client,AppGrant.now()),"held session is not a login");
        require(Passport.resume(saved,api).user.session==saved,"matching provider must verify saved session");checks++;
        api.mode="";signer.fail=true;int sent=api.sends;
        rejects(()->api.send("86","13000000000",null),"signer unavailable");
        require(sent==api.sends,"signer failure must not downgrade");signer.fail=false;checks++;
        for(String url:new String[]{SAFE_URL.replace("https","http"),SAFE_URL+"&source=risk",SAFE_URL+"#fragment",
                SAFE_URL.replace("passport.bilibili.com","other.invalid"),SAFE_URL.replace("/risk/","/other/"),SAFE_URL.replace("tmp_token","other")}){
            rejects(()->SafetyCheck.Step.parse(url),"invalid safety URL");checks++;
        }
        api.mode="risk";
        PassportForms.Attempt<Passport.User> step=PassportForms.Attempt.run(()->api.password("lab@example.invalid",
            new PassportForms.Secret(new SpannableStringBuilder("offline-only")),null));
        require(step.safety!=null&&step.value==null,"additional verification required");
        SafetyCheck.Target target=api.safetyTarget(step.safety);
        require("131****1212".equals(target.phone)&&api.verifySends==0,"no automatic SMS");
        SafetyCheck.Target masked=SafetyCheck.Target.parse(step.safety,pair("mid",314).put("hide_tel","13000000000").put("tel_verify",true));
        require(!masked.phone.contains("130"),"unmasked phone hidden");checks++;
        String extra=api.safetySend(target,proof(api.registration()));
        rejects(()->api.safetySubmit(masked,extra,"000042"),"wrong safety challenge");
        Passport.User actual=api.safetySubmit(target,extra,"000042");
        rejects(()->api.safetySubmit(target,extra,"000042"),"used safety ticket");
        require(actual.session.checked(api.client,AppGrant.now())&&api.exchanges==1,"second factor login");checks++;
        api.beginLogin(false);
        String pending=api.send("86","13000000000",null);
        PassportForms.Attempt<Passport.User> smsStep=PassportForms.Attempt.run(()->api.sms("86","13000000000","000042",pending));
        require(smsStep.safety!=null&&!api.hasSms("86","13000000000",pending),"entering safety retires first ticket");
        api.cancel();
        rejects(()->api.sms("86","13000000000","000042",pending),"cancelled safety cannot reuse first ticket");checks++;
        api.verifySends=api.exchanges=0;
        Fake cancelled=new Fake();
        cancelled.close();
        try{Passport.finish(candidate(0),cancelled);throw new AssertionError("late verify");}
        catch(java.io.InterruptedIOException expected){
            require(cancelled.profiles==0&&cancelled.checks==0,"closed operation restarted");
        }
        checks++;
        checks+=exerciseErrors();
        require(checks>=58,"test cases");
        return checks;
    }
    void run(Runnable next){
        Bili.load(this::exercise,passed->{
            lab.check(passed>=58,"App login wire protocol");
            open(next,false);
        },reason->{throw new AssertionError("Passport integration failed: "+reason);});
    }
    private SignInPanel panel;
    private int signedIn;
    private void open(Runnable next,boolean finish){
        panel=new SignInPanel(lab.a,()->{},user->{
            require(user.session.checked(api.client,AppGrant.now()),"verified callback");
            signedIn++;
        },api,false);
        lab.a.root.addView(panel,Ui.box(Ui.M,Ui.M));panel.foreground();
        panel.tabs.tabs[FormState.PASSWORD].performClick();
        panel.fields.user.setText("lab@example.invalid");
        panel.fields.password.setText("offline-password");
        panel.fields.consent.setChecked(true);panel.fields.submit.performClick();
        lab.await(()->panel.safety!=null,()->{
            SafetyCheck check=panel.safety;
            lab.check(panel.fields.password.length()==0&&api.verifySends==0&&signedIn==0,"Owner initiates extra check");
            if(!finish){
                panel.background();
                lab.check(panel.safety==null&&api.exchanges==0,"Background cancels extra verification");
                dispose();open(next,true);return;
            }
            check.send.performClick();check.send.performClick();
            lab.await(()->check.confirm.isEnabled(),()->{
                lab.check(api.verifySends==1&&!check.send.isEnabled(),"No duplicate safety code");
                check.code.setText("000042");check.confirm.performClick();check.confirm.performClick();
                lab.await(()->signedIn==1,()->{
                    lab.check(api.exchanges==1&&panel.safety==null&&Session.active==null&&!Session.stored(lab),
                        "Second factor completes once without installing a fixture");
                    dispose();next.run();
                });
            });
        });
    }
    private void dispose(){panel.close();lab.a.root.removeView(panel);}
}
