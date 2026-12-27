package dev.qingying.viewer;

import android.app.Activity;
import android.util.Base64;
import java.io.*;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import javax.net.ssl.SSLException;
import okhttp3.*;
import org.json.*;

/** Login has its own fixed-origin transport. It never inherits the active user's session. */
class PassportForms {
    private static final String HOST="https://passport.bilibili.com";
    private static final int LIMIT=128*1024;
    static final String CODE_EXPIRED="验证码已过期，请重新获取（1007）";
    final AppPassport.Client client;
    private volatile AppPassport.Attempt attempt=new AppPassport.Attempt();
    private LoginPolicy.Ticket<AppPassport.Attempt> smsTicket;
    private LoginPolicy.Ticket<SafetyCheck.Target> safetyTicket;
    private static long elapsed(){return android.os.SystemClock.elapsedRealtime();}
    private static final class WrongCode extends Bili.Problem {
        WrongCode(){super("验证码有误，请重新输入（1006）");}
    }
    synchronized void beginLogin(boolean password){
        attempt=new AppPassport.Attempt();
        safetyTicket=null;
        if(!password)forgetSms();
    }
    synchronized void forgetSms(){smsTicket=null;}
    synchronized boolean hasSms(String prefix,String phone,String value){
        return smsTicket!=null&&smsTicket.available(prefix+":"+phone,value,elapsed());
    }
    synchronized boolean hasSafety(SafetyCheck.Target target,String value){
        return safetyTicket!=null&&safetyTicket.context==target&&safetyTicket.available(target.uid,value,elapsed());
    }
    PassportForms(){this(AppPassport.installed);}
    PassportForms(AppPassport.Client client){this.client=Objects.requireNonNull(client);}
    private enum Route {
        REGIONS("/web/generic/country/list"),
        REGISTER("/x/safecenter/captcha/pre"),
        KEY("/x/passport-login/web/key"),
        SMS_KEY("/x/passport-login/web/key"),
        SAFETY("/x/safecenter/user/info"),
        SEND(AppPassport.Action.SEND),SMS(AppPassport.Action.SMS),PASSWORD(AppPassport.Action.PASSWORD),
        VERIFY_SEND(AppPassport.Action.VERIFY_SEND),VERIFY_CODE(AppPassport.Action.VERIFY_CODE),
        EXCHANGE(AppPassport.Action.EXCHANGE),INFO(AppPassport.Action.INFO),
        REFRESH(AppPassport.Action.REFRESH),CONFIRM(AppPassport.Action.CONFIRM);
        final String path;
        final AppPassport.Action action;
        Route(String path){this.path=path;action=null;}
        Route(AppPassport.Action action){this.action=action;path=action.path;}
        String task(){
            switch(this){
                case REGIONS:return "加载国家和地区";
                case REGISTER:return "请求人机验证";
                case KEY:return "获取密码登录公钥";
                case SMS_KEY:return "获取短信登录公钥";
                case SEND:return "发送短信";
                case SMS:return "验证短信验证码";
                case PASSWORD:return "密码登录";
                case SAFETY:return "获取安全验证信息";
                case VERIFY_SEND:return "发送安全验证码";
                case VERIFY_CODE:return "核验安全验证码";
                case EXCHANGE:return "完成安全验证";
                case INFO:return "核验 App 令牌";
                case REFRESH:return "刷新 App 授权";
                case CONFIRM:return "确认新授权";
                default:throw new AssertionError();
            }
        }
    }
    static final class Region {
        static final Region CHINA=new Region("中国大陆","86");
        final String name,prefix;
        Region(String name,String prefix){this.name=name;this.prefix=prefix;}
        @Override public String toString(){return name+"   +"+prefix;}
    }
    static final class Challenge {
        final String token,gt,initial;
        Challenge(JSONObject data)throws Bili.Problem{
            token=field(data,"recaptcha_token",2048);
            gt=field(data,"gee_gt",256);
            initial=field(data,"gee_challenge",512);
        }
        // Only parse first-party registration parameters. Never visit, cache or display this URL.
        static Challenge fromLink(String link)throws Exception{
            if(link==null||link.isEmpty())return null;
            HttpUrl url=link.length()<=8192?HttpUrl.parse(link):null;
            if(url==null||!url.isHttps()||url.port()!=443||!url.username().isEmpty()||!url.password().isEmpty()
                ||!(url.host().equals("passport.bilibili.com")||url.host().equals("www.bilibili.com")))
                throw new Bili.Problem("平台返回的验证地址无效，请重新登录");
            JSONObject values=new JSONObject();
            for(String name:new String[]{"recaptcha_token","gee_gt","gee_challenge"}){
                List<String> fields=url.queryParameterValues(name);
                if(fields.size()>1)throw new Bili.Problem("平台返回的验证参数重复，请重新登录");
                if(fields.isEmpty()||fields.get(0)==null||fields.get(0).trim().isEmpty())continue;
                values.put(name,fields.get(0));
            }
            return values.length()==3?new Challenge(values):null;
        }
    }
    // No account, password or untrusted response body is carried back to the UI on this branch.
    static final class VerificationRequired extends Exception {
        final Challenge challenge;
        VerificationRequired(Challenge registration){challenge=registration;}
    }
    static final class Attempt<T> {
        final T value;
        final Challenge challenge;
        final SafetyCheck.Step safety;
        private Attempt(T value,Challenge challenge,SafetyCheck.Step safety){
            this.value=value;this.challenge=challenge;this.safety=safety;
        }
        static <T> Attempt<T> run(Bili.Job<T> job)throws Exception{
            try{return new Attempt<>(job.run(),null,null);}
            catch(VerificationRequired required){return new Attempt<>(null,required.challenge,null);}
            catch(SafetyCheck.Required required){return new Attempt<>(null,null,required.step);}
        }
    }
    static final class Proof {
        final String token,challenge,validate,seccode;
        Proof(Challenge issued,JSONObject response)throws Bili.Problem{
            token=issued.token;
            challenge=field(response,"geetest_challenge",1024);
            validate=field(response,"geetest_validate",2048);
            seccode=field(response,"geetest_seccode",2048);
        }
        FormBody.Builder form(){
            return new FormBody.Builder().add("recaptcha_token",token).add("gee_challenge",challenge)
                .add("gee_validate",validate).add("gee_seccode",seccode);
        }
    }
    /** Clear a cancelled password even when its queued job was cancelled before starting. */
    static final class Secret implements AutoCloseable {
        private char[] value;
        Secret(android.text.Editable input){
            value=new char[input.length()];input.getChars(0,value.length,value,0);
        }
        private synchronized char[] take()throws Bili.Problem{
            char[] local=value;value=null;
            if(local==null||local.length==0)throw new Bili.Problem("请重新输入密码");
            return local;
        }
        @Override public synchronized void close(){
            if(value!=null)Arrays.fill(value,'\0');
            value=null;
        }
    }
    interface Verification {void finish(boolean accepted);}
    Verification verify(Activity a,Challenge challenge,Bili.Success<Proof> ok,Bili.Failure fail){
        return new HumanCheck(a,challenge,ok,fail);
    }
    Passport.User verified(Session fresh)throws Exception{return Passport.finish(fresh,this);}
    JSONObject profile(Session session)throws Exception{
        JSONObject nav=Bili.raw("/x/web-interface/nav",session,null);
        if(nav.optInt("code",-1)==0){
            try{session.wbi.seed(LiveDanmakuAuth.mixinKey(nav));}
            catch(IllegalArgumentException missing){/* Profile verification is independent of WBI. */}
        }
        return nav;
    }

    private static String field(JSONObject object,String key,int max)throws Bili.Problem{
        Object raw=object.opt(key);
        if(!(raw instanceof String)||((String)raw).trim().isEmpty()||((String)raw).length()>max)
            throw new Bili.Problem("平台返回的验证信息不完整，请重试");
        return (String)raw;
    }
    private static final class Transport {
        static final OkHttpClient HTTP=new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).connectTimeout(8,TimeUnit.SECONDS)
            .readTimeout(12,TimeUnit.SECONDS).callTimeout(18,TimeUnit.SECONDS).build();
    }
    private Call inFlight;
    private volatile boolean closed;
    synchronized void close(){closed=true;cancel();forgetSms();}
    synchronized void cancel(){
        attempt=new AppPassport.Attempt();safetyTicket=null;
        if(smsTicket!=null&&smsTicket.claimed())forgetSms();
        if(inFlight!=null)inFlight.cancel();
    }
    void checkOpen()throws InterruptedIOException{
        if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    Response exchange(Request request)throws Exception{
        Call c=Transport.HTTP.newCall(request);
        synchronized(this){
            checkOpen();
            inFlight=c;
        }
        return c.execute();
    }
    final synchronized void release(Request request){
        if(inFlight!=null&&inFlight.request()==request)inFlight=null;
    }
    private JSONObject request(Route route,FormBody form,Session fresh)throws Exception{
        return request(route,form,fresh,false);
    }
    private JSONObject request(Route route,FormBody form,Session fresh,boolean mayVerify)throws Exception{
        return request(route,form,fresh,mayVerify,null);
    }
    private JSONObject request(Route route,FormBody form,Session fresh,boolean mayVerify,SafetyCheck.Step safety)throws Exception{
        checkOpen();
        if(route!=Route.REGIONS)requireLogin();
        boolean login=route==Route.SMS||route==Route.PASSWORD||route==Route.EXCHANGE;
        boolean query=route==Route.INFO||route==Route.REFRESH||route==Route.CONFIRM||route==Route.SAFETY;
        if(login!=(fresh!=null)||(form!=null)!=(route.action!=null||route==Route.REGISTER||route==Route.SAFETY))
            throw new IllegalArgumentException();
        Request.Builder builder=new Request.Builder().url(HOST+route.path)
            .header("Accept","application/json").header("User-Agent",Bili.UA)
            .header("Cache-Control","no-store");
        if(route.action!=null){
            AppPassport.Prepared prepared=client.authorize(route.action,form,attempt);
            form=prepared.fields;
            for(int i=0;i<prepared.headers.size();i++)builder.header(prepared.headers.name(i),prepared.headers.value(i));
        }
        if(safety!=null&&(route==Route.VERIFY_SEND||route==Route.VERIFY_CODE))builder.header("Referer",safety.referer);
        if(query){
            builder.url(AppPassport.query(HttpUrl.get(HOST+route.path),form));
            if(route==Route.REFRESH||route==Route.CONFIRM)builder.post(new FormBody.Builder().build());
        }else if(form!=null)builder.post(form);
        Request request=builder.build();
        checkOpen();
        JSONObject data;
        try(Response res=exchange(request)){
            int http=res.code();
            if(http!=200)throw new Bili.Problem(route.task()+"失败（HTTP "+http+"）");
            ResponseBody body=res.body();
            if(body==null)throw new Bili.Problem(route.task()+"未收到响应内容");
            if(body.contentLength()>LIMIT||body.source().request(LIMIT+1))
                throw new Bili.Problem(route.task()+"收到的响应过大");
            JSONObject envelope=new JSONObject(body.string());
            Object code=envelope.opt("code");
            if(!(code instanceof Integer)&&!(code instanceof Long))throw new Bili.Problem(route.task()+"未收到有效的业务码");
            long result=((Number)code).longValue();
            if(result<Integer.MIN_VALUE||result>Integer.MAX_VALUE)throw new Bili.Problem(route.task()+"收到的业务码超出范围");
            data=envelope.optJSONObject("data");
            if(route==Route.SEND||route==Route.PASSWORD){
                String key=route==Route.SEND?"recaptcha_url":"url";
                Object link=data==null?null:data.opt(key);
                boolean needsProof=result==-105||route==Route.SEND&&result==0&&link!=null&&link!=JSONObject.NULL&&!"".equals(link);
                if(needsProof){
                    if(!mayVerify)throw new Bili.Problem(route.task()+"的人机验证未通过"+(result==-105?"（-105）":""));
                    if(link!=null&&link!=JSONObject.NULL&&!(link instanceof String))
                        throw new Bili.Problem("平台返回的验证地址格式有误");
                    Challenge registration=Challenge.fromLink(link instanceof String?(String)link:null);
                    if(registration==null&&route!=Route.SEND)throw new Bili.Problem("密码登录未取得有效的人机验证信息");
                    throw new VerificationRequired(registration);
                }
            }
            if(result==-101&&(route==Route.INFO||route==Route.REFRESH||route==Route.CONFIRM))
                throw new Passport.Invalid(route.task()+"失败，授权已失效",route==Route.REFRESH);
            if(result!=0)throw error(route,(int)result);
            if(route==Route.CONFIRM){
                if(data!=null&&data.has("status")&&!Integer.valueOf(0).equals(data.opt("status")))
                    throw new Bili.Problem("未能确认新授权");
                return new JSONObject();
            }
            if(data==null)throw new Bili.Problem(route.task()+"未收到有效数据");
            if(login){
                if(!Integer.valueOf(0).equals(data.opt("status"))){
                    if(route!=Route.EXCHANGE&&Integer.valueOf(2).equals(data.opt("status")))
                        throw new SafetyCheck.Required(SafetyCheck.Step.parse(data.optString("url","")));
                    if(Integer.valueOf(2).equals(data.opt("status"))||Integer.valueOf(3).equals(data.opt("status")))throw error(route,-2100);
                    throw new Bili.Problem(route.task()+"未返回有效授权状态");
                }
            }
        }catch(Bili.Problem failure){throw failure;}
        catch(IOException e){throw networkError(route,e);}
        catch(JSONException e){throw new Bili.Problem(route.task()+"返回的数据格式有误");}
        finally{release(request);}
        if(login)stage(fresh,data,AppGrant.now());
        return data;
    }
    void stage(Session fresh,JSONObject data,long now)throws Exception{
        fresh.acceptApp(data,client,now,this);
    }
    JSONObject info(String access)throws Exception{
        return request(Route.INFO,new FormBody.Builder().add("access_key",access).build(),null);
    }
    JSONObject refresh(String access,String refresh)throws Exception{
        return request(Route.REFRESH,new FormBody.Builder().add("access_key",access)
            .add("refresh_token",refresh).build(),null);
    }
    void confirm(String access,String refresh,String uid,String session)throws Exception{
        request(Route.CONFIRM,new FormBody.Builder().add("access_key",access).add("refresh_token",refresh)
            .add("mid",uid).add("session",session).build(),null);
    }
    // Do not display exception messages, hostnames, query strings or server-provided text.
    private static Bili.Problem networkError(Route route,IOException e){
        String reason;
        if(e instanceof UnknownHostException)reason="无法解析服务地址，请检查网络";
        else if(e instanceof SSLException)reason="安全连接失败，请检查系统时间和网络";
        else if(e instanceof InterruptedIOException)reason="请求超时";
        else if(e instanceof ConnectException||e instanceof NoRouteToHostException)reason="无法连接到账号服务";
        else reason="网络连接中断";
        if((route==Route.SEND||route==Route.VERIFY_SEND)&&e instanceof InterruptedIOException)
            reason+="，请先确认是否收到短信，勿连续请求";
        return new Bili.Problem(route.task()+"失败，"+reason);
    }
    private void requireLogin()throws Bili.Problem{
        String message=client.loginUnavailable();
        if(!message.isEmpty())throw new Bili.Problem(message);
    }
    private Bili.Problem error(Route route,int code){
        String suffix="（"+code+"）";
        if(code==-400||code==-1||code==-2||code==-3){
            return new Bili.Problem(route.task()+"失败"+suffix+"，平台未接受请求");
        }
        switch(code){
            case -629:case -653:return new Bili.Problem("账号或密码有误，请检查后重试"+suffix);
            case -105:case -662:case 2400:case 2406:return new Bili.Problem("人机验证已失效，请重新验证"+suffix);
            case -352:return new Bili.Problem("请在哔哩哔哩完成额外验证后重试"+suffix);
            case -2100:return new Bili.Problem("请在哔哩哔哩完成额外验证后重试");
            case 1002:return new Bili.Problem("手机号格式有误，请检查区号和号码"+suffix);
            case 1003:return new Bili.Problem("验证码已发送，请稍后再试"+suffix);
            case 1006:return new WrongCode();
            case 1007:return new Bili.Problem(CODE_EXPIRED);
            case -412:case 86203:return new Bili.Problem(route.task()+"请求过于频繁，请稍后再试"+suffix);
            case 86000:return new Bili.Problem("登录密钥已失效，请重试"+suffix);
            default:return new Bili.Problem(route.task()+"失败（"+code+"），请稍后重试");
        }
    }
    List<Region> regions()throws Exception{
        JSONObject data=request(Route.REGIONS,null,null);
        Map<String,Region> rows=new LinkedHashMap<>();
        for(String group:new String[]{"common","others"}){
            JSONArray list=data.optJSONArray(group);if(list==null)continue;
            for(int i=0;i<list.length();i++){
                JSONObject row=list.optJSONObject(i);if(row==null)continue;
                String name=row.optString("cname","").trim(),prefix=row.optString("country_id","");
                if(name.isEmpty()||name.length()>64||!prefix.matches("[1-9][0-9]{0,3}"))continue;
                rows.put(name+":"+prefix,new Region(name,prefix));
            }
        }
        if(rows.isEmpty())throw new Bili.Problem("暂时无法获取区号，请重试");
        return new ArrayList<>(rows.values());
    }
    private static FormBody.Builder fields(Proof p){return p==null?new FormBody.Builder():p.form();}
    Challenge registration()throws Exception{
        return new Challenge(request(Route.REGISTER,new FormBody.Builder().build(),null));
    }
    String send(String prefix,String phone,Proof p)throws Exception{
        requireLogin();
        if(!FormState.phone(prefix,phone))throw new Bili.Problem("请检查手机号");
        AppPassport.Attempt owner;
        synchronized(this){owner=attempt;forgetSms();}
        FormBody body=fields(p).add("cid",prefix).add("tel",phone).build();
        try{
            JSONObject data=request(Route.SEND,body,null,p==null);
            String ticket=field(data,"captcha_key",2048);
            synchronized(this){
                checkOpen();
                if(owner!=attempt)throw new InterruptedIOException();
                smsTicket=new LoginPolicy.Ticket<>(owner,prefix+":"+phone,ticket,elapsed());
            }
            return ticket;
        }catch(VerificationRequired required){
            // Only an explicit verification request can lead here. No second SMS is sent.
            if(required.challenge!=null)throw required;
            throw new VerificationRequired(registration());
        }
    }
    SafetyCheck.Target safetyTarget(SafetyCheck.Step step)throws Exception{
        step.check();
        JSONObject response=request(Route.SAFETY,new FormBody.Builder().add("tmp_code",step.temporary).build(),null);
        return SafetyCheck.Target.parse(step,response.optJSONObject("account_info"));
    }
    String safetySend(SafetyCheck.Target target,Proof proof)throws Exception{
        target.step.check();
        if(proof==null)throw new Bili.Problem("请完成人机验证");
        AppPassport.Attempt owner;
        synchronized(this){owner=attempt;safetyTicket=null;}
        FormBody form=proof.form().add("tmp_code",target.step.temporary)
            .add("sms_type","loginTelCheck").add("disable_rcmd","0").build();
        JSONObject result=request(Route.VERIFY_SEND,form,null,false,target.step);
        String ticket=field(result,"captcha_key",2048);
        synchronized(this){
            checkOpen();target.step.check();
            if(owner!=attempt)throw new InterruptedIOException();
            safetyTicket=new LoginPolicy.Ticket<>(target,target.uid,ticket,elapsed());
        }
        return ticket;
    }
    Passport.User safetySubmit(SafetyCheck.Target target,String ticket,String digits)throws Exception{
        SafetyCheck.Step step=target.step;
        step.check();
        if(!FormState.code(digits)||ticket==null||ticket.isEmpty())throw new Bili.Problem("请先获取并填写安全验证码");
        FormBody form=new FormBody.Builder().add("type","loginTelCheck").add("code",digits)
            .add("tmp_code",step.temporary).add("request_id",step.requestId)
            .add("source",step.source).add("captcha_key",ticket).build();
        LoginPolicy.Ticket<SafetyCheck.Target> issued;
        synchronized(this){
            issued=safetyTicket;
            if(issued==null||issued.context!=target||!issued.claim(target.uid,ticket,elapsed()))
                throw new Bili.Problem("请重新获取安全验证码");
        }
        JSONObject result;
        try{result=request(Route.VERIFY_CODE,form,null,false,step);}
        catch(WrongCode retry){issued.wrongCode();throw retry;}
        finally{synchronized(this){if(safetyTicket==issued&&issued.claimed())safetyTicket=null;}}
        String code=field(result,"code",4096);
        step.check();
        Session fresh=new Session();
        request(Route.EXCHANGE,new FormBody.Builder().add("code",code).add("grant_type","authorization_code").build(),fresh);
        if(!target.uid.equals(fresh.uid()))throw new Bili.Problem("二次验证账号不一致");
        return verified(fresh);
    }
    Passport.User sms(String prefix,String phone,String code,String ticket)throws Exception{
        requireLogin();
        if(!FormState.phone(prefix,phone)||!FormState.code(code)||ticket==null||ticket.isEmpty())
            throw new Bili.Problem("请检查手机号和验证码");
        LoginPolicy.Ticket<AppPassport.Attempt> issued;
        synchronized(this){
            issued=smsTicket;
            if(issued==null||!issued.claim(prefix+":"+phone,ticket,elapsed()))
                throw new Bili.Problem("请重新获取当前手机号的验证码");
            attempt=issued.context;
        }
        Session fresh=new Session();
        try{
            FormBody.Builder body=new FormBody.Builder().add("cid",prefix).add("tel",phone).add("code",code).add("captcha_key",ticket);
            if(client.encryptedNonce())body.add("dt",nonce(request(Route.SMS_KEY,null,null)));
            try{request(Route.SMS,body.build(),fresh);}
            catch(WrongCode retry){issued.wrongCode();throw retry;}
        }finally{synchronized(this){if(smsTicket==issued&&issued.claimed())forgetSms();}}
        return verified(fresh);
    }
    Passport.User password(String username,Secret password,Proof p)throws Exception{
        String encrypted;
        JSONObject key;
        try(Secret secret=password){
            requireLogin();
            if(!FormState.user(username))throw new Bili.Problem("请检查账号");
            key=request(Route.KEY,null,null);
            encrypted=encrypt(key,secret);
        }
        Session fresh=new Session();
        FormBody.Builder body=fields(p).add("username",username).add("password",encrypted);
        if(client.encryptedNonce())body.add("dt",nonce(key));
        request(Route.PASSWORD,body.build(),fresh,p==null);
        return verified(fresh);
    }
    /** Server-specified public-key encoding, in addition to the normal HTTPS connection. */
    private static Cipher cipher(JSONObject server)throws Exception{
        String pem=field(server,"key",8192).trim();
        String begin="-----BEGIN PUBLIC KEY-----",end="-----END PUBLIC KEY-----";
        if(!pem.startsWith(begin)||!pem.endsWith(end))throw new Bili.Problem("未取得有效登录公钥");
        byte[] key=Base64.decode(pem.substring(begin.length(),pem.length()-end.length()),Base64.DEFAULT);
        Cipher cipher=Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE,KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key)));
        return cipher;
    }
    private String nonce(JSONObject key)throws Exception{
        byte[] bytes=UUID.randomUUID().toString().replace("-","").substring(0,16).getBytes(StandardCharsets.US_ASCII);
        String encoded;
        try{encoded=Base64.encodeToString(cipher(key).doFinal(bytes),Base64.NO_WRAP);}
        finally{Arrays.fill(bytes,(byte)0);}
        return client.preEncodeFields()?AppSign.encode(encoded):encoded;
    }
    private static String encrypt(JSONObject server,Secret secret)throws Exception{
        byte[] salt=field(server,"hash",512).getBytes(StandardCharsets.UTF_8);
        Cipher cipher=cipher(server);
        char[] chars=secret.take();ByteBuffer data=null;byte[] payload=null;
        try{
            data=StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(chars));
            payload=Arrays.copyOf(salt,salt.length+data.remaining());
            data.get(payload,salt.length,data.remaining());
            return Base64.encodeToString(cipher.doFinal(payload),Base64.NO_WRAP);
        }catch(IllegalBlockSizeException tooLong){throw new Bili.Problem("密码过长，请检查后重试");}
        finally{
            Arrays.fill(chars,'\0');
            if(data!=null&&data.hasArray())Arrays.fill(data.array(),(byte)0);
            if(payload!=null)Arrays.fill(payload,(byte)0);
        }
    }
}
