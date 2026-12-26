package dev.qingying.viewer;

import android.os.SystemClock;
import java.io.InterruptedIOException;
import java.util.*;
import java.util.function.LongSupplier;
import okhttp3.*;
import org.json.*;
import static dev.qingying.viewer.AppPassport.Action.*;

/** One locally scanned request, bound to the verified session that opened the scanner. */
final class ScanApproval implements AutoCloseable {
    static final long VALID_MS=90_000;
    private static final String HOST="https://passport.bilibili.com";
    private static final String EXPIRED="二维码已失效，请刷新后重新扫描";
    private static final String UNKNOWN="未收到确认结果，请先检查目标设备的登录状态";
    private static final String INVALID="无法核实登录设备，请在目标设备上刷新二维码后重试";
    private static final String SMS_TYPE="loginTelCheck";
    private static final int LIMIT=128*1024;
    private final Session owner;
    private final PassportForms transport;
    private final AppPassport.Attempt attempt=new AppPassport.Attempt();
    private final boolean television;
    private final LongSupplier clock;
    private final long expires;
    private volatile boolean closed;
    private String key,ticket;
    private Scene scene;
    private PassportForms.Challenge challenge;
    private long nextSms;
    private boolean busy;

    ScanApproval(Session owner,ScanCode scan){
        this(owner,scan,new PassportForms(),SystemClock::elapsedRealtime);
    }
    ScanApproval(Session owner,ScanCode scan,PassportForms transport,LongSupplier clock){
        this.owner=Objects.requireNonNull(owner);
        this.key=scan.key;this.television=scan.television;
        this.transport=transport;this.clock=clock;expires=clock.getAsLong()+VALID_MS;
    }
    long remaining(){return Math.max(0,expires-clock.getAsLong());}
    private void check()throws Bili.Problem{
        if(closed)throw new Bili.Problem("已取消验证");
        if(remaining()==0)throw new Bili.Problem(EXPIRED);
        if(owner!=Session.active)throw new Bili.Problem("账号已变化，请重新扫描");
        if(!owner.checked(transport.client,AppGrant.now()))throw new Bili.Problem("请用验证码或密码重新登录轻映");
    }
    private synchronized void begin(boolean preview)throws Bili.Problem{
        check();
        if(busy||(scene==null)!=preview)throw new Bili.Problem("当前请求不可用，请重新扫描");
        busy=true;
    }
    private synchronized void done(){busy=false;}
    @Override public void close(){
        synchronized(this){
            if(closed)return;
            closed=true;key=null;ticket=null;scene=null;challenge=null;
        }
        transport.close();
    }

    /** Only short, validated labels are passed to the confirmation view. */
    static final class Scene {
        final boolean tv,different,temporary,sms;
        final String target,location;
        final List<String> labels;
        private final List<String> keys;
        final int publicIndex;
        private static String text(Object value,int limit){
            if(!(value instanceof String s)||s.length()>limit)return "";
            for(int i=0;i<s.length();i++){
                char c=s.charAt(i);
                if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT)return "";
            }
            return s.trim();
        }
        private static boolean flag(JSONObject data,String name)throws Bili.Problem{
            Object v=data.opt(name);
            if(v==null||v==JSONObject.NULL||Boolean.FALSE.equals(v)||Integer.valueOf(0).equals(v))return false;
            if(Boolean.TRUE.equals(v)||Integer.valueOf(1).equals(v))return true;
            throw new Bili.Problem(INVALID);
        }
        Scene(boolean television,JSONObject data)throws Bili.Problem{
            tv=television;
            if(!tv&&data.length()==0)throw new Bili.Problem(INVALID);
            JSONObject app=data.optJSONObject("app");
            target=app==null?"":text(app.opt("title"),60);
            location=text(data.opt("qrcode_location"),60);
            different=flag(data,"location_diff");
            if(different&&location.isEmpty())throw new Bili.Problem(INVALID);
            sms=flag(data,"verify_tel");temporary=flag(data,"transient");
            List<String> envKeys=new ArrayList<>(),names=new ArrayList<>();
            if(flag(data,"obtain_env")){
                JSONArray env=data.optJSONArray("env_show_list");
                if(env==null||env.length()==0||env.length()>8)throw new Bili.Problem(INVALID);
                for(int i=0;i<env.length();i++){
                    JSONObject row=env.optJSONObject(i);
                    if(row==null)throw new Bili.Problem(INVALID);
                    String key=text(row.opt("env_key"),60),label=text(row.opt("env_desc"),40);
                    if(key.isEmpty()||label.isEmpty()||envKeys.contains(key)||names.contains(label))
                        throw new Bili.Problem(INVALID);
                    envKeys.add(key);names.add(label);
                }
            }
            keys=Collections.unmodifiableList(envKeys);labels=Collections.unmodifiableList(names);
            publicIndex=keys.indexOf("PUBLIC_ENV");
        }
        String environment(int index)throws Bili.Problem{
            if(keys.isEmpty()&&index==-1)return "";
            if(index<0||index>=keys.size())throw new Bili.Problem("请选择登录环境");
            return keys.get(index);
        }
    }

    Scene preview()throws Exception{
        begin(true);
        try{
            JSONObject data=new JSONObject();
            if(!television){
                FormBody fields=new FormBody.Builder().add("qrcode_key",scanKey()).build();
                call(QR_CHECK,fields);
                data=call(QR_SCENE,fields);
            }
            Scene result=new Scene(television,data);
            synchronized(this){check();scene=result;}
            return result;
        }catch(Exception e){close();throw e;}
        finally{done();}
    }
    private synchronized String scanKey()throws Bili.Problem{check();return key;}
    private synchronized void checkSms()throws Bili.Problem{
        check();
        if(scene==null||!scene.sms||television)throw new Bili.Problem(INVALID);
        if(clock.getAsLong()<nextSms)throw new Bili.Problem("短信已请求，请稍后再试");
    }
    PassportForms.Challenge registration()throws Exception{
        begin(false);
        try{
            checkSms();
            PassportForms.Challenge c=new PassportForms.Challenge(call(QR_CAPTCHA,new FormBody.Builder().build()));
            synchronized(this){check();challenge=c;}
            return c;
        }finally{done();}
    }
    boolean send(PassportForms.Proof proof)throws Exception{
        begin(false);
        try{
            synchronized(this){
                checkSms();
                if(challenge==null||proof==null||!challenge.token.equals(proof.token))
                    throw new Bili.Problem("请重新完成人机验证");
                challenge=null;ticket=null;nextSms=clock.getAsLong()+60_000;
            }
            JSONObject response=call(QR_SEND,proof.form().add("sms_type",SMS_TYPE).build());
            Object k=response.opt("captcha_key");
            if(!(k instanceof String value)||value.trim().isEmpty()||value.length()>2048)
                throw new Bili.Problem("未取得验证凭证，请稍后重试");
            synchronized(this){check();ticket=value;}
            return true;
        }finally{done();}
    }

    /** Called only by the foreground confirmation button. Never retry an ambiguous result. */
    boolean confirm(int index,boolean temporary,String digits)throws Exception{
        begin(false);
        try{
            Scene preview;String smsKey,scanned;
            synchronized(this){check();preview=scene;smsKey=ticket;scanned=key;}
            if(television){
                call(QR_TV,new FormBody.Builder().add("auth_code",scanned).build());
            }else{
                String env=preview.environment(index);
                boolean transientLogin="PUBLIC_ENV".equals(env)||(preview.temporary&&temporary);
                FormBody.Builder fields=new FormBody.Builder().add("qrcode_key",scanned)
                    .add("transient",Boolean.toString(transientLogin));
                if(!env.isEmpty())fields.add("env_key",env);
                if(preview.sms){
                    if(smsKey==null||!FormState.code(digits))throw new Bili.Problem("请先获取并填写验证码");
                    call(QR_VERIFY,new FormBody.Builder().add("sms_type",SMS_TYPE)
                        .add("captcha_key",smsKey).add("code",digits).build());
                    fields.add("verify_type","verify_tel").add("verify_key",smsKey).add("verify_code",digits);
                }
                call(QR_WEB,fields.build());
            }
            return true;
        }finally{close();done();}
    }

    private JSONObject call(AppPassport.Action action,FormBody fields)throws Exception{
        check();
        if(!action.scan()||television!=(action==QR_TV))throw new Bili.Problem(INVALID);
        AppPassport.Prepared prepared=owner.authorizeScan(transport.client,action,fields,attempt);
        HttpUrl endpoint=HttpUrl.get(HOST+action.path);
        Request.Builder builder=new Request.Builder().url(endpoint).headers(prepared.headers)
            .header("Cookie",owner.cookies()).header("Accept","application/json")
            .header("Cache-Control","no-store");
        if(action==QR_CHECK||action==QR_SCENE||action==QR_VERIFY)
            builder.url(AppPassport.query(endpoint,prepared.fields));
        else builder.post(prepared.fields);
        Request request=builder.build();
        boolean approval=action==QR_WEB||action==QR_TV;
        check();
        try(Response response=transport.exchange(request)){
            check();
            if(response.code()!=200)throw new Bili.Problem("登录设备核验失败（HTTP "+response.code()+"）");
            ResponseBody body=response.body();
            if(body==null||body.contentLength()>LIMIT||body.source().request(LIMIT+1))
                throw new Bili.Problem(approval?UNKNOWN:INVALID);
            JSONObject envelope=new JSONObject(body.string());
            check();
            Object code=envelope.opt("code");
            if(!(code instanceof Integer n))throw new Bili.Problem(approval?UNKNOWN:INVALID);
            if(n!=0)throw new Bili.Problem(switch(n){
                case 86038 -> EXPIRED;
                case -101 -> "App 登录已过期，请重新登录轻映";
                case -105 -> "需要安全验证，请按平台提示操作";
                default -> "平台未接受本次请求（"+n+"）";
            });
            if(!envelope.isNull("data")&&!(envelope.opt("data") instanceof JSONObject))
                throw new Bili.Problem(approval?UNKNOWN:INVALID);
            JSONObject data=envelope.optJSONObject("data");
            if(data!=null&&(approval||action==QR_VERIFY)&&data.has("status")&&!Integer.valueOf(0).equals(data.opt("status")))
                throw new Bili.Problem("平台未确认授权，请检查目标设备");
            return data!=null?data:new JSONObject();
        }catch(Bili.Problem known){throw known;}
        catch(Exception error){
            if(approval)throw new Bili.Problem(UNKNOWN);
            if(error instanceof InterruptedIOException)throw new Bili.Problem("核验超时，请检查网络后重新扫描");
            throw new Bili.Problem("无法核验登录请求，请检查网络后重试");
        }finally{transport.release(request);}
    }
}
