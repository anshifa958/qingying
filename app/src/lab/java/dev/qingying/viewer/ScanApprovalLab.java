package dev.qingying.viewer;

import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.Objects;
import okhttp3.*;
import org.json.*;
import dev.qingying.viewer.AppPassport.Action;
import static dev.qingying.viewer.AppPassport.Action.*;

/** Exercise the real QR flow with an in-memory session, a manual clock and no network transport. */
final class ScanApprovalLab {
    private static final String KEY="DO_NOT_SUBMIT_OFFLINE_FIXTURE_00";
    private static final String MARKER="PRIVATE_TEST_RESPONSE";
    private static final String DIGITS="000042", TICKET="offline-ticket";
    private static final String WEB="https://passport.bilibili.com/h5-app/passport/login/scan?qrcode_key=";
    private static final String TV="https://passport.bilibili.com/x/passport-tv-login/h5/qrcode/auth?auth_code=";
    private int scenarios;
    private interface Step { void run()throws Exception; }
    private static void require(boolean ok,String what){if(!ok)throw new AssertionError("Scan: "+what);}
    private static void rejects(Step step,String expected)throws Exception{
        try{step.run();throw new AssertionError("Scan: expected refusal");}
        catch(Bili.Problem e){
            String detail=e.getMessage();
            require(detail!=null&&detail.contains(expected),"unexpected refusal");
            require(!detail.contains(MARKER)&&!detail.contains(KEY)&&!detail.contains(DIGITS)
                &&!detail.contains(TICKET),"sensitive error text");
        }
    }
    private static JSONObject ok(JSONObject data)throws JSONException{
        return new JSONObject().put("code",0).put("data",data);
    }
    private static JSONObject scene()throws JSONException{
        return new JSONObject().put("app",new JSONObject().put("title","Test browser"))
            .put("location_diff",1).put("qrcode_location","测试地点");
    }
    private static JSONObject environments()throws JSONException{
        return scene().put("obtain_env",true).put("transient",true).put("env_show_list",new JSONArray()
            .put(new JSONObject().put("env_key","HOME_ENV").put("env_desc","个人设备"))
            .put(new JSONObject().put("env_key","PUBLIC_ENV").put("env_desc","公共设备")));
    }
    private static JSONObject challenge(String name)throws JSONException{
        return new JSONObject().put("recaptcha_token",name).put("gee_gt","offline-gt").put("gee_challenge","offline-first");
    }
    private static PassportForms.Proof proof(PassportForms.Challenge issued)throws Exception{
        return new PassportForms.Proof(issued,new JSONObject().put("geetest_challenge","offline-proof")
            .put("geetest_validate","offline-validate").put("geetest_seccode","offline-seccode"));
    }
    private static Session verified(AppGrantLab.Issuer issuer,long now)throws Exception{
        Session owner=new Session();
        owner.acceptApp(AppGrantLab.reply("314",3600),issuer,now);
        owner.inspect(issuer.api,now);
        owner.verified(issuer,now);
        return owner;
    }

    // A test must explicitly enqueue every expected request. Unexpected retries also fail here.
    private static final class Wire extends PassportForms {
        private interface Reply { Response respond(Request request)throws Exception; }
        private final ArrayDeque<Reply> queue=new ArrayDeque<>();
        int closes;
        Wire(AppGrantLab.Issuer issuer){super(issuer);}
        @Override synchronized void close(){closes++;super.close();}
        @Override Response exchange(Request r)throws Exception{
            require(closes==0&&!queue.isEmpty(),"unexpected exchange");
            return queue.remove().respond(r);
        }
        private static void field(Request request,String name,String value){
            if(request.body()==null){
                require(request.url().queryParameterValues(name).size()==(value==null?0:1)
                    &&Objects.equals(value,request.url().queryParameter(name)),"GET field "+name);
            }else{
                FormBody body=(FormBody)request.body();
                int hits=0;
                for(int i=0;i<body.size();i++)if(name.equals(body.name(i))){
                    hits++;require(Objects.equals(value,body.value(i)),"POST field "+name);
                }
                require(hits==(value==null?0:1),"POST field count "+name);
            }
        }
        void expect(Action action,Object result,String... fields){during(action,result,()->{},fields);}
        void during(Action action,Object result,Step inFlight,String... fields){
            queue.add(r->{
                boolean get=action==QR_CHECK||action==QR_SCENE||action==QR_VERIFY;
                require(r.url().isHttps()&&r.url().host().equals("passport.bilibili.com")&&r.url().port()==443
                    &&r.url().encodedPath().equals(action.path),"wrong destination "+action);
                require((get?"GET":"POST").equals(r.method())&&(get?r.body()==null:
                    r.body() instanceof FormBody&&r.url().query()==null),"wrong method "+action);
                require("no-store".equals(r.header("Cache-Control")),"cache control");
                field(r,"qrcode_key",action==QR_CHECK||action==QR_SCENE||action==QR_WEB?KEY:null);
                field(r,"auth_code",action==QR_TV?KEY:null);
                field(r,"refresh_token",null);
                for(int i=0;i<fields.length;i+=2)field(r,fields[i],fields[i+1]);
                inFlight.run();
                if(result instanceof InterruptedIOException timeout)throw timeout;
                int http=result instanceof Integer n?n:200;
                return new Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(http).message(MARKER)
                    .body(ResponseBody.create(String.valueOf(result),MediaType.get("application/json"))).build();
            });
        }
        void consumed(){require(queue.isEmpty(),"missing exchange");}
    }

    private final class Fixture implements AutoCloseable {
        final AppGrantLab.Issuer issuer=new AppGrantLab.Issuer();
        final Wire wire=new Wire(issuer);
        final ScanApproval flow;
        long tick=1000;
        Fixture(boolean tv)throws Exception{this(tv,AppGrant.now());}
        Fixture(boolean tv,long verifiedAt)throws Exception{
            require(Session.active==null,"fixture isolation");
            Session owner=verified(issuer,verifiedAt);
            ScanCode scan=ScanCode.parse((tv?TV:WEB)+KEY);
            require(scan!=null&&scan.television==tv,"fixture QR");
            flow=new ScanApproval(owner,scan,wire,()->tick);
            Session.active=owner;
        }
        ScanApproval.Scene preview(JSONObject data)throws Exception{
            wire.expect(QR_CHECK,ok(new JSONObject()));
            wire.expect(QR_SCENE,ok(data));
            ScanApproval.Scene result=flow.preview();
            wire.consumed();
            return result;
        }
        PassportForms.Proof register()throws Exception{
            wire.expect(QR_CAPTCHA,ok(challenge("first")));
            return proof(flow.registration());
        }
        void send(PassportForms.Proof proof)throws Exception{
            wire.expect(QR_SEND,ok(new JSONObject().put("captcha_key",TICKET)),
                "sms_type","loginTelCheck","recaptcha_token","first");
            require(flow.send(proof),"SMS ticket");
            wire.consumed();
        }
        void cannotRepeat()throws Exception{
            wire.consumed();
            require(wire.closes==1,"flow not closed");
            rejects(()->flow.confirm(-1,false,""),"取消");
            rejects(flow::preview,"取消");
        }
        @Override public void close(){
            try{
                flow.close();
                wire.consumed();
                require(wire.closes==1&&issuer.renewals==0,"close or refresh");
                scenarios++;
            }finally{Session.active=null;}
        }
    }

    private void manualApproval()throws Exception{
        for(boolean tv:new boolean[]{false,true}){
            try(Fixture f=new Fixture(tv)){
                rejects(()->f.flow.confirm(-1,false,""),"不可用");
                ScanApproval.Scene info=tv?f.flow.preview():f.preview(scene());
                require(info.tv==tv&&!info.sms&&info.labels.isEmpty(),"device type");
                if(!tv)require(info.different&&info.location.equals("测试地点")&&info.target.equals("Test browser"),"preview");
                rejects(f.flow::preview,"不可用");
                rejects(f.flow::registration,"无法核实");
                f.flow.close();
                f.cannotRepeat();
            }
            try(Fixture f=new Fixture(tv)){
                if(tv)f.flow.preview();else f.preview(scene());
                require(f.wire.closes==0,"closed before manual confirmation");
                f.wire.during(tv?QR_TV:QR_WEB,ok(new JSONObject().put("status",0)),
                    ()->rejects(()->f.flow.confirm(-1,false,""),"不可用"),
                    "transient",tv?null:"false","env_key",null,"verify_code",null);
                require(f.flow.confirm(-1,true,""),"manual confirmation");
                f.cannotRepeat();
            }
        }
    }

    private void environmentChoices()throws Exception{
        for(int i=0;i<3;i++)try(Fixture f=new Fixture(false)){
            ScanApproval.Scene s=f.preview(environments());
            require(s.publicIndex==1&&s.temporary&&s.labels.size()==2&&s.labels.get(1).equals("公共设备"),"environment UI");
            int choice=i==2?s.publicIndex:0;
            f.wire.expect(QR_WEB,ok(new JSONObject()),"env_key",choice==0?"HOME_ENV":"PUBLIC_ENV",
                "transient",i==0?"false":"true");
            require(f.flow.confirm(choice,i==1,""),"temporary login");
            f.cannotRepeat();
        }
        for(int index:new int[]{-1,2})try(Fixture f=new Fixture(false)){
            f.preview(environments());
            rejects(()->f.flow.confirm(index,false,""),"选择登录环境");
            f.cannotRepeat();
        }
        JSONObject duplicate=environments();
        duplicate.getJSONArray("env_show_list").getJSONObject(1).put("env_key","HOME_ENV");
        for(JSONObject bad:new JSONObject[]{new JSONObject(),duplicate,scene().put("verify_tel","true"),
                scene().put("qrcode_location","bad\u202Etext"),environments().put("env_show_list",new JSONArray())}){
            try(Fixture f=new Fixture(false)){
                rejects(()->f.preview(bad),"无法核实");
                f.cannotRepeat();
            }
        }
    }

    private void secondFactor()throws Exception{
        JSONObject sms=scene().put("verify_tel",true);
        try(Fixture f=new Fixture(false)){
            require(f.preview(sms).sms,"must show SMS UI");
            rejects(()->f.flow.confirm(-1,false,DIGITS),"获取并填写验证码");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(sms);
            PassportForms.Proof right=f.register();
            PassportForms.Proof other=proof(new PassportForms.Challenge(challenge("other")));
            rejects(()->f.flow.send(other),"人机验证");
            f.send(right);
            rejects(()->f.flow.send(right),"稍后再试");
            f.tick+=59_999;
            rejects(f.flow::registration,"稍后再试");
            f.tick++;
            rejects(()->f.flow.send(right),"人机验证");
            f.wire.expect(QR_VERIFY,ok(new JSONObject().put("status",0)),
                "sms_type","loginTelCheck","captcha_key",TICKET,"code",DIGITS);
            f.wire.expect(QR_WEB,ok(new JSONObject()),"verify_type","verify_tel",
                "verify_key",TICKET,"verify_code",DIGITS);
            require(f.flow.confirm(-1,false,DIGITS),"SMS confirmation");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(sms);
            PassportForms.Proof p=f.register();
            f.wire.expect(QR_SEND,ok(new JSONObject().put("captcha_key"," ")));
            rejects(()->f.flow.send(p),"未取得验证凭证");
            rejects(()->f.flow.confirm(-1,false,DIGITS),"获取并填写验证码");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(sms);f.send(f.register());
            rejects(()->f.flow.confirm(-1,false,"12a456"),"获取并填写验证码");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(sms);f.send(f.register());
            f.wire.expect(QR_VERIFY,ok(new JSONObject().put("status",1)));
            rejects(()->f.flow.confirm(-1,false,DIGITS),"未确认授权");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(sms);f.send(f.register());
            f.wire.expect(QR_VERIFY,new JSONObject().put("code",0).put("data",false));
            rejects(()->f.flow.confirm(-1,false,DIGITS),"无法核实");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(sms);f.send(f.register());
            f.wire.during(QR_VERIFY,ok(new JSONObject()),f.flow::close);
            rejects(()->f.flow.confirm(-1,false,DIGITS),"取消");
            f.cannotRepeat();
        }
    }

    private void sessionAndClock()throws Exception{
        try(Fixture f=new Fixture(true,AppGrant.now()-7200)){
            rejects(f.flow::preview,"重新登录");
        }
        try(Fixture f=new Fixture(true)){
            f.flow.preview();
            // A fresh session for the same user still cannot confirm the previous scan.
            Session.active=verified(f.issuer,AppGrant.now());
            rejects(()->f.flow.confirm(-1,false,""),"账号已变化");
        }
        try(Fixture f=new Fixture(false)){
            f.preview(scene());
            f.issuer.key="other.client";
            rejects(()->f.flow.confirm(-1,false,""),"重新登录");
        }
        try(Fixture f=new Fixture(false)){
            f.wire.during(QR_CHECK,ok(new JSONObject()),()->Session.active=null);
            rejects(f.flow::preview,"账号已变化");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(true)){
            f.flow.preview();
            f.wire.during(QR_TV,ok(new JSONObject()),()->Session.active=null);
            rejects(()->f.flow.confirm(-1,false,""),"账号已变化");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.wire.during(QR_CHECK,ok(new JSONObject()),f.flow::close);
            rejects(f.flow::preview,"取消");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            require(f.flow.remaining()==ScanApproval.VALID_MS,"initial validity");
            f.tick+=ScanApproval.VALID_MS-1;
            f.preview(scene());
            require(f.flow.remaining()==1,"preview extended validity");
            f.tick++;
            require(f.flow.remaining()==0,"expiration boundary");
            rejects(()->f.flow.confirm(-1,false,""),"已失效");
        }
        try(Fixture f=new Fixture(false)){
            f.wire.during(QR_CHECK,ok(new JSONObject()),()->f.tick+=ScanApproval.VALID_MS+1);
            rejects(f.flow::preview,"已失效");
            f.cannotRepeat();
        }
    }

    private void transportFailures()throws Exception{
        try(Fixture f=new Fixture(false)){
            f.wire.expect(QR_CHECK,new InterruptedIOException(MARKER));
            rejects(f.flow::preview,"核验超时");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.wire.expect(QR_CHECK,new JSONObject().put("code",86038).put("message",MARKER));
            rejects(f.flow::preview,"已失效");
            f.cannotRepeat();
        }
        for(boolean tv:new boolean[]{false,true})try(Fixture f=new Fixture(tv)){
            if(tv)f.flow.preview();else f.preview(scene());
            f.wire.expect(tv?QR_TV:QR_WEB,new InterruptedIOException(MARKER));
            rejects(()->f.flow.confirm(-1,false,""),"未收到确认结果");
            f.cannotRepeat();
        }
        for(Object bad:new Object[]{MARKER,new JSONObject().put("code","0"),new JSONObject().put("message",MARKER),
                new JSONObject().put("code",0).put("data",false),new JSONObject().put("code",0).put("data",MARKER),
                new JSONObject().put("code",0).put("data",new JSONArray())}){
            try(Fixture f=new Fixture(true)){
                f.flow.preview();f.wire.expect(QR_TV,bad);
                rejects(()->f.flow.confirm(-1,false,""),"未收到确认结果");
                f.cannotRepeat();
            }
        }
        try(Fixture f=new Fixture(false)){
            f.preview(scene());f.wire.expect(QR_WEB,new JSONObject().put("code",0).put("data",JSONObject.NULL));
            require(f.flow.confirm(-1,false,""),"empty success response");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(false)){
            f.preview(scene());f.wire.expect(QR_WEB,503);
            rejects(()->f.flow.confirm(-1,false,""),"HTTP 503");
            f.cannotRepeat();
        }
        try(Fixture f=new Fixture(true)){
            f.flow.preview();f.wire.expect(QR_TV,ok(new JSONObject().put("status",1)));
            rejects(()->f.flow.confirm(-1,false,""),"未确认授权");
            f.cannotRepeat();
        }
    }

    int exercise()throws Exception{
        manualApproval();
        environmentChoices();
        secondFactor();
        sessionAndClock();
        transportFailures();
        return scenarios;
    }
}
