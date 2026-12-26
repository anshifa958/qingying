package dev.qingying.viewer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.SpannableStringBuilder;
import android.util.Base64;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.security.KeyPairGenerator;
import java.util.*;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.json.*;
import static dev.qingying.viewer.Ui.*;

/** Only present in the separate, offline APK. All responses and inputs are synthetic. */
final class LoginLab {
    private static final String PHONE="13000000000",USER="login-test@example.invalid",OTP="000042";
    private final Lab lab;
    private final MainActivity a;
    private final FakePassport service;
    private SignInPanel page;
    private LoginFields f;
    private int sessions;
    private Runnable complete;
    private Session active;

    LoginLab(Lab lab){this.lab=lab;a=lab.a;service=new FakePassport(new LabClient());}
    private void expect(boolean ok,String message){lab.check(ok,"[App login] "+message);}
    private void await(BooleanSupplier condition,Runnable action){lab.await(condition,action);}

    /** Keep only the operation name. No real provider, host credentials or request bodies are saved. */
    private static final class LabClient implements AppPassport.Client{
        private volatile AppPassport.Action pending;
        @Override public String id(){return "dev.qingying.viewer";}
        @Override public FormBody prepare(AppPassport.Action action,FormBody fields){
            if(pending!=null)throw new AssertionError("Previous App operation was not exchanged");
            for(int i=0;i<fields.size();i++){
                if("source".equals(fields.name(i))||"keep".equals(fields.name(i)))
                    throw new AssertionError("Unexpected parameter in App fields");
            }
            pending=action;
            return fields;
        }
        void exchanged(AppPassport.Action action){
            if(action!=pending)throw new AssertionError("App operation did not match the request");
            pending=null;
        }
    }
    private static final class FakePassport extends PassportForms{
        private static final String VERIFY_URL="https://passport.bilibili.com/verify"
            +"?recaptcha_token=lab-challenge-token&gee_gt=lab-only&gee_challenge=initial";
        private final LabClient client;
        FakePassport(LabClient client){super(client);this.client=client;}
        volatile boolean holdProof;
        volatile Runnable withheld;
        volatile int requests,proved,sends,byCode,byPassword,verified,keys,appPosts;
        volatile int initialSends,initialPasswords,canceledChecks;
        volatile String mode="";
        volatile boolean formOk=true;
        private String publicKey;
        private static JSONObject registrationData()throws JSONException{
            return new JSONObject().put("recaptcha_token","lab-challenge-token")
                .put("gee_gt","lab-only").put("gee_challenge","initial");
        }
        static Proof local(Challenge c)throws Exception{
            return new Proof(c,new JSONObject().put("geetest_challenge","checked")
                .put("geetest_validate","accepted").put("geetest_seccode","confirmation"));
        }
        @Override Verification verify(Activity activity,Challenge challenge,Bili.Success<Proof> ok,Bili.Failure failure){
            proved++;
            if(!"lab-challenge-token".equals(challenge.token)||!"lab-only".equals(challenge.gt)
                ||!"initial".equals(challenge.initial))throw new AssertionError("Incorrect App challenge parameters");
            Runnable done=()->{
                try{ok.accept(local(challenge));}catch(Exception e){throw new AssertionError("Bad lab callback",e);}
            };
            if(holdProof)withheld=done;
            else Bili.MAIN.post(done);
            return accepted->{if(!accepted)canceledChecks++;};
        }
        private static Map<String,String> form(Request req){
            FormBody body=(FormBody)req.body();
            Map<String,String> result=new HashMap<>();
            for(int i=0;i<body.size();i++)result.put(body.name(i),body.value(i));
            return result;
        }
        private static boolean proof(Map<String,String> fields){
            return "accepted".equals(fields.get("gee_validate"))&&"confirmation".equals(fields.get("gee_seccode"))&&
                "checked".equals(fields.get("gee_challenge"))&&"lab-challenge-token".equals(fields.get("recaptcha_token"));
        }
        private AppPassport.Action operation(String path){
            AppPassport.Action action=switch(path){
                case "/x/passport-login/sms/send" -> AppPassport.Action.SEND;
                case "/x/passport-login/login/sms" -> AppPassport.Action.SMS;
                case "/x/passport-login/oauth2/login" -> AppPassport.Action.PASSWORD;
                default -> throw new AssertionError("Unexpected App POST destination");
            };
            client.exchanged(action);appPosts++;return action;
        }
        @Override Response exchange(Request request)throws Exception{
            requests++;
            String path=request.url().encodedPath();
            formOk&=request.isHttps()&&"passport.bilibili.com".equals(request.url().host())
                &&request.header("Cookie")==null&&request.header("Authorization")==null
                &&"no-store".equals(request.header("Cache-Control"));
            Response.Builder response=new Response.Builder().code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").request(request);
            JSONObject data=new JSONObject();boolean login=false;int status=0;
            if("GET".equals(request.method())){
                formOk&=request.body()==null&&client.pending==null;
                switch(path){
                    case "/web/generic/country/list":
                        formOk&=request.url().query()==null;
                        data.put("common",new JSONArray().put(new JSONObject().put("country_id","86")
                            .put("id",1).put("cname","中国大陆")).put(new JSONObject().put("country_id","852").put("cname","中国香港")));
                        data.put("others",new JSONArray().put(new JSONObject().put("country_id","bad").put("cname","Bad")));break;
                    case "/x/passport-login/web/key":
                        formOk&=request.url().query()==null;
                        keys++;
                        if(publicKey==null){
                            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);
                            publicKey="-----BEGIN PUBLIC KEY-----\n"+Base64.encodeToString(generator.generateKeyPair().getPublic().getEncoded(),Base64.NO_WRAP)+"\n-----END PUBLIC KEY-----";
                        }
                        data.put("key",publicKey).put("hash","test-salt");break;
                    default:throw new AssertionError("Unexpected GET");
                }
            }else if("/x/safecenter/captcha/pre".equals(path)&&"register".equals(mode)){
                formOk&="POST".equals(request.method())&&request.url().query()==null&&client.pending==null
                    &&form(request).isEmpty()&&initialSends==1&&sends==0;
                data=registrationData();
            }else{
                formOk&="POST".equals(request.method())&&request.url().query()==null;
                Map<String,String> fields=form(request);
                formOk&=fields.size()==((FormBody)request.body()).size();
                switch(operation(path)){
                    case SEND:
                        formOk&="86".equals(fields.get("cid"))&&PHONE.equals(fields.get("tel"));
                        if(fields.size()==2){
                            initialSends++;
                            switch(mode){
                                case "invalidSend":status=-400;break;
                                case "register":status=-105;break;
                                case "foreign":data.put("recaptcha_url","https://example.invalid/verify");break;
                                case "duplicate":data.put("recaptcha_url",VERIFY_URL+"&gee_gt=extra");break;
                                case "direct":data.put("captcha_key","lab-ticket").put("recaptcha_url","");break;
                                default:data.put("recaptcha_url",VERIFY_URL);
                            }
                        }else{
                            sends++;
                            formOk&=fields.size()==6&&proof(fields);
                            if("repeat".equals(mode))data.put("recaptcha_url",VERIFY_URL);
                            else data.put("captcha_key","lab-ticket").put("recaptcha_url","");
                        }
                        break;
                    case SMS:
                        byCode++;login=true;
                        formOk&=fields.size()==4&&OTP.equals(fields.get("code"))&&"lab-ticket".equals(fields.get("captcha_key"))
                            &&"86".equals(fields.get("cid"))&&PHONE.equals(fields.get("tel"));
                        break;
                    case PASSWORD:
                        formOk&=USER.equals(fields.get("username"))
                            &&Base64.decode(fields.get("password"),Base64.NO_WRAP).length==256;
                        if(fields.size()==2){
                            initialPasswords++;
                            if("direct".equals(mode))login=true;
                            else{status=-105;data.put("url",VERIFY_URL);}
                        }else{
                            byPassword++;login=true;
                            formOk&=fields.size()==6&&proof(fields);
                        }
                        break;
                    default:throw new AssertionError("Unexpected POST");
                }
            }
            if(login){
                data=AppGrantLab.reply("202",3600L);
                switch(mode){
                    case "error":status=1006;break;
                    case "blocked":status=-352;break;
                    case "repeat":status=-105;data.put("url",VERIFY_URL);break;
                    case "risk":data.put("status",2).put("url","https://example.invalid/test");break;
                    case "incomplete":data.remove("status");break;
                    case "empty":data.remove("cookie_info");break;
                    case "cookiesOnly":data.remove("token_info");break;
                    case "headersOnly":data.remove("token_info");data.remove("cookie_info");break;
                    case "wrongtype":data.put("status","0");break;
                    case "redirect":response.code(307).addHeader("Location","https://example.invalid/ignored");break;
                    case "direct":case "":break;
                    default:throw new AssertionError("Unknown sign-in fixture");
                }
                if("headersOnly".equals(mode)||"cookiesOnly".equals(mode))
                    response.addHeader("Set-Cookie","SESSDATA=offline-test; Path=/")
                    .addHeader("Set-Cookie","DedeUserID=202; Path=/").addHeader("Set-Cookie","bili_jct=offline-only; Path=/")
                    .addHeader("Set-Cookie","ignored_key=untrusted; Path=/");
            }
            JSONObject envelope=new JSONObject().put("code",status).put("data",data).put("message","DO_NOT_DISPLAY");
            return response.body(ResponseBody.create(envelope.toString(),MediaType.get("application/json"))).build();
        }
        @Override JSONObject info(String access)throws Exception{
            return new JSONObject().put("mid",202).put("expires_in",3600);
        }
        @Override JSONObject profile(Session session)throws Exception{
            return new JSONObject().put("code",0).put("data",new JSONObject().put("isLogin",true).put("mid",202));
        }
        @Override Passport.User verified(Session session)throws Exception{
            String cookies=session.cookies();
            formOk&="202".equals(session.uid())&&!cookies.contains("ignored_key")&&!cookies.contains("ignored_cookie")
                &&"offline-verify".equals(session.csrf())&&session.appActive(client,AppGrant.now());
            Passport.User result=super.verified(session);verified++;return result;
        }
        private boolean safeMessage(Bili.Problem problem){
            String text=problem.getMessage();
            return text!=null&&!text.contains("DO_NOT_DISPLAY")&&!text.contains("example.invalid")
                &&(!("risk".equals(mode)||"blocked".equals(mode))||text.contains("额外验证"));
        }
        boolean challengeCases(Challenge challenge)throws Exception{
            mode="register";
            try{send("86",PHONE,null);return false;}
            catch(VerificationRequired required){
                if(required.challenge==null||!challenge.token.equals(required.challenge.token)
                    ||!challenge.gt.equals(required.challenge.gt)||!challenge.initial.equals(required.challenge.initial))return false;
            }
            if(requests!=2||appPosts!=1||initialSends!=1||sends!=0)return false;
            mode="direct";
            if(!"lab-ticket".equals(send("86",PHONE,null))||requests!=3||appPosts!=2)return false;
            for(String test:new String[]{"foreign","duplicate","repeat"}){
                mode=test;
                int before=requests,posts=appPosts;
                try{send("86",PHONE,"repeat".equals(mode)?local(challenge):null);return false;}
                catch(Bili.Problem expected){if(!safeMessage(expected))return false;}
                if(requests!=before+1||appPosts!=posts+1)return false;
            }
            try(Secret input=new Secret(new SpannableStringBuilder("lab-only-password"))){
                password(USER,input,local(challenge));return false;
            }catch(Bili.Problem expected){if(!safeMessage(expected))return false;}
            return requests==8&&appPosts==6&&initialSends==4&&sends==1&&byPassword==1&&keys==1
                &&client.pending==null&&verified==0&&formOk;
        }
        boolean rejectLogin(String fixture,Challenge challenge,Session original)throws Exception{
            mode="direct";beginLogin(false);
            String ticket=send("86",PHONE,null);
            mode=fixture;
            int before=requests,smsBefore=byCode,keysBefore=keys,passwordBefore=byPassword,postsBefore=appPosts;
            try{sms("86",PHONE,OTP,ticket);return false;}
            catch(Bili.Problem expected){if(!safeMessage(expected))return false;}
            if(requests!=before+1||byCode!=smsBefore+1||appPosts!=postsBefore+1||client.pending!=null
                ||verified!=0||Session.active!=original)return false;
            try(Secret input=new Secret(new SpannableStringBuilder("lab-only-password"))){
                password(USER,input,local(challenge));return false;
            }catch(Bili.Problem expected){if(!safeMessage(expected))return false;}
            return requests==before+3&&keys==keysBefore+1&&byPassword==passwordBefore+1&&appPosts==postsBefore+2
                &&verified==0&&Session.active==original&&client.pending==null&&formOk;
        }
    }

    void run(Runnable done){
        complete=done;active=Session.active;
        expect(active==null&&!Session.stored(lab),"Isolate sign-in fixtures from stored accounts");
        measure();
        Bili.load(()->{
            List<PassportForms.Region> places=service.regions();
            if(places.size()!=2||!"86".equals(places.get(0).prefix))return false;
            PassportForms.Challenge registration=new PassportForms.Challenge(FakePassport.registrationData());
            if(!new FakePassport(new LabClient()).challengeCases(registration))return false;
            try{new PassportForms.Proof(registration,new JSONObject());return false;}
            catch(Bili.Problem expected){}
            try{new PassportForms.Challenge(new JSONObject().put("type","unknown"));return false;}
            catch(Bili.Problem expected){}
            PassportForms.Secret destroyed=new PassportForms.Secret(new SpannableStringBuilder("offline-string"));
            destroyed.close();
            try{service.password(USER,destroyed,FakePassport.local(registration));return false;}
            catch(Bili.Problem expected){}
            if(service.initialPasswords!=0||service.byPassword!=0||service.verified!=0)return false;
            // Exercise failed account replacement against an in-memory synthetic identity.
            Session original=new Session();
            original.acceptApp(AppGrantLab.reply("101",3600L),service.client,AppGrant.now());
            Session.active=original;
            try{
                for(String test:new String[]{"risk","blocked","wrongtype","redirect","incomplete","empty","error","cookiesOnly","headersOnly"}){
                    if(!service.rejectLogin(test,registration,original)||!"101".equals(original.uid())
                        ||!original.appActive(service.client,AppGrant.now())||Session.stored(lab))return false;
                }
            }finally{
                Session.active=active;
                service.mode="";
            }
            return service.formOk&&service.verified==0;
        },pass->{
            expect(pass,"Reject redirects, missing credentials, risks and malformed responses without fallback");
            service.byCode=service.byPassword=service.requests=service.keys=service.appPosts=service.initialSends=0;
            open();await(()->page.isLaidOut(),this::guest);
        },msg->{throw new AssertionError("Offline login protocol test failure");});
    }
    private void measure(){
        SignInPanel screen=new SignInPanel(a,()->{},user->{},service,false);
        // Increase the same native auto-size range without changing system settings.
        for(float scale:new float[]{1,1.5f,2}){
            if(scale>1)for(TextView item:screen.tabs.tabs)
                item.setAutoSizeTextTypeUniformWithConfiguration(dp(10*scale),dp(16*scale),dp(scale),android.util.TypedValue.COMPLEX_UNIT_PX);
            for(int width:new int[]{280,320,384,600}){
                int w=dp(width),h=dp(586);
                screen.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                screen.layout(0,0,w,h);
                checkTabs(screen);
            }
        }
        screen.close();
    }
    private void checkTabs(SignInPanel panel){
        TextView[] tabs=panel.tabs.tabs;
        expect(tabs.length==2&&"验证码登录".contentEquals(tabs[0].getText())&&"密码登录".contentEquals(tabs[1].getText()),
            "SMS on left and password on right");
        expect(tabs[0].getLeft()==0&&tabs[0].getRight()==tabs[1].getLeft()&&tabs[1].getRight()==panel.tabs.getWidth(),
            "Two tabs occupy the entire row");
        int right=-1,top=tabs[0].getTop();
        for(int i=0;i<tabs.length;i++){
            TextView item=tabs[i];
            expect(FormState.TABS[i].contentEquals(item.getContentDescription())&&item.getTop()==top&&item.getLeft()>=right,
                "Accessible labels in order in one row");
            expect(item.getWidth()>0&&item.getLayout()!=null&&item.getLineCount()==1&&item.getLayout().getEllipsisCount(0)==0,"Single line login label");
            expect(item.getHeight()>=dp(48)&&Math.abs(tabs[0].getWidth()-item.getWidth())<=1,"Equal touch targets");
            right=item.getRight();
        }
    }
    private void open(){
        page=new SignInPanel(a,()->{},user->{
            expect("202".equals(user.session.uid())&&!user.box.isEmpty(),"Only verified credentials may succeed");
            sessions++;
        },service,false);f=page.fields;
        a.stack.addView(page,box(M,M));page.foreground();
    }
    private void close(){
        keyboard(page,false);page.background();page.close();a.stack.removeView(page);
        expect(f.phone.length()==0&&f.user.length()==0&&f.password.length()==0&&f.code.length()==0,"Secrets and identity cleared on close");
        expect(Session.active==active&&!Session.stored(lab),"Fixture login changed previous account");
    }
    private void tab(int mode){
        expect(page.tabs.tabs[mode].performClick(),"Tab click");
        expect(page.tabs.selected==mode&&page.tabs.tabs[mode].isSelected(),"Selection follows tab");
        boolean sms=mode==FormState.SMS;
        expect(f.isShown()&&f.phone.isShown()==sms&&f.code.isShown()==sms&&f.send.isShown()==sms
            &&f.user.isShown()!=sms&&f.password.isShown()!=sms&&f.eye.isShown()!=sms,"Only selected form visible");
        expect(f.phone.isEnabled()==sms&&f.code.isEnabled()==sms&&f.user.isEnabled()!=sms&&f.password.isEnabled()!=sms,
            "Hidden form fields are inactive");
        expect(!page.tabs.tabs[1-mode].isSelected(),"Only the active tab is selected");
    }
    /** A lab-only drawing of an empty form, before any synthetic inputs are entered. */
    private void preview(String name){
        if(!lab.getPackageName().endsWith(".lab")||!f.isShown()||f.phone.length()+f.code.length()+f.user.length()+f.password.length()!=0)
            throw new AssertionError("Refused nonempty preview");
        Bitmap empty=Bitmap.createBitmap(page.getWidth(),page.getHeight(),Bitmap.Config.ARGB_8888);
        page.draw(new Canvas(empty));
        try(FileOutputStream out=new FileOutputStream(new File(a.getCacheDir(),"preview-"+name+".png"))){
            empty.compress(Bitmap.CompressFormat.PNG,100,out);
        }catch(Exception e){throw new AssertionError("Preview failed",e);}
        finally{empty.recycle();}
    }
    private void guest(){
        checkTabs(page);
        expect(f.phone.isShown()&&f.send.isShown()&&page.tabs.selected==FormState.SMS&&f.code.isShown()
            &&!f.user.isShown()&&!f.password.isShown(),"Default to SMS only");
        expect(!f.consent.isChecked()&&!f.phone.isSaveEnabled()&&!f.code.isSaveEnabled()&&!f.password.isSaveEnabled()
            &&!f.user.isSaveEnabled()&&!f.consent.isSaveEnabled(),"Consent and sensitive state");
        expect(service.requests==0,"No request when form opens");
        preview("sms");
        tab(FormState.PASSWORD);
        await(()->f.isLaidOut()&&f.getAlpha()>.99f&&!f.isLayoutRequested(),()->{
            preview("password");
            expect(f.password.getTransformationMethod()!=null,"Masked password");
            f.user.setText(USER);f.password.setText("lab-private");
            tab(FormState.PASSWORD);
            expect(f.password.length()>0&&service.requests==0,"Retapping the same form leaves input intact");
            f.eye.performClick();expect(f.password.getTransformationMethod()==null,"Password reveal");
            f.submit.performClick();expect(service.requests==0&&!f.status.getText().toString().isEmpty(),"No password before consent");
            tab(FormState.SMS);
            expect(f.password.length()==0&&f.password.getTransformationMethod()!=null,"Clear and mask when leaving password");
            f.phone.setText("101");f.send.performClick();
            expect(service.requests==0,"Invalid phone must not begin verification");
            f.phone.setText(PHONE);f.send.performClick();
            expect(service.requests==0&&f.status.getText().toString().contains("同意"),"SMS before consent");
            f.consent.setChecked(true);f.code.setText(OTP);f.submit.performClick();
            expect(service.requests==0&&sessions==0,"No ticket, no login");
            service.mode="invalidSend";f.send.performClick();page.send();
            await(()->service.initialSends>0&&f.submit.isEnabled(),this::rejectedSend);
        });
    }
    private void rejectedSend(){
        String message=f.status.getText().toString();
        expect(service.formOk&&service.requests==1&&service.appPosts==1&&service.initialSends==1
            &&service.sends==0&&service.proved==0&&service.client.pending==null,
            "A rejected App SMS request makes no follow-up request");
        expect(message.contains("-400")&&!message.contains("DO_NOT_DISPLAY")&&f.phone.isEnabled()
            &&f.send.isEnabled()&&!f.send.getText().toString().contains("重发"),"Rejected SMS stays editable without a countdown");
        f.code.setText(OTP);f.submit.performClick();
        expect(service.byCode==0&&f.status.getText().toString().contains("先获取"),"A failed send cannot grant a ticket");
        service.mode="";service.holdProof=true;f.send.performClick();page.send();
        await(()->service.withheld!=null,this::lateProof);
    }
    private void lateProof(){
        expect(!f.send.isEnabled()&&!f.submit.isEnabled()&&service.proved==1&&service.initialSends==2
            &&service.appPosts==2&&service.sends==0,"Only initial App request before verification");
        Runnable stale=service.withheld;service.withheld=null;
        tab(FormState.PASSWORD);stale.run();
        expect(service.sends==0&&f.submit.isEnabled()&&sessions==0&&service.canceledChecks==1,"Late provider callback ignored");
        expect(f.code.length()==0,"Switch away from SMS clears private input");
        tab(FormState.SMS);expect(f.phone.getText().toString().equals(PHONE)&&f.send.isEnabled(),"Preserve number without cooldown");
        f.send.performClick();
        await(()->service.withheld!=null,this::backgroundSms);
    }
    private void backgroundSms(){
        Runnable stale=service.withheld;service.withheld=null;service.holdProof=false;
        page.background();page.foreground();stale.run();
        expect(service.initialSends==3&&service.appPosts==3&&service.sends==0&&service.canceledChecks==2
            &&f.send.isEnabled()&&f.submit.isEnabled()&&sessions==0,"Resuming cannot finish an abandoned SMS challenge");
        f.send.performClick();page.send();
        await(()->service.sends==1&&f.submit.isEnabled(),this::sent);
    }
    private void sent(){
        expect(service.proved==3&&service.initialSends==4&&service.requests==5&&service.appPosts==5
            &&service.formOk&&!f.send.isEnabled(),"Only one proof-bearing SMS request after successful verification");
        expect(f.send.getText().toString().contains("重发"),"Resend countdown");
        f.code.setText(OTP);tab(FormState.PASSWORD);tab(FormState.SMS);
        expect(f.code.length()==0&&!f.send.isEnabled()&&service.sends==1,"Switching clears code and keeps cooldown");
        f.code.setText(OTP);page.background();page.foreground();
        expect(f.code.length()==0&&!f.send.isEnabled(),"Resume clears code and keeps cooldown");
        service.mode="error";
        f.code.setText(OTP);f.submit.performClick();page.submit();
        await(()->service.byCode==1&&f.submit.isEnabled(),()->{
            expect(sessions==0&&f.status.getText().toString().contains("验证码有误"),"Wrong code does not complete or leak a server error");
            service.mode="";f.code.setText(OTP);f.submit.performClick();page.submit();
            await(()->sessions==1,()->{
                expect(service.byCode==2&&service.formOk,"Single SMS submit and retained leading zeroes");page.submit();
                expect(sessions==1,"Automatic completion only once");close();open();tab(FormState.PASSWORD);
                f.consent.setChecked(true);f.user.setText(USER);f.password.setText("合成数据-42");
                f.submit.performClick();page.submit();
                await(()->sessions==2,this::passwordDone);
            });
        });
    }
    private void passwordDone(){
        expect(service.formOk&&service.initialPasswords==1&&service.byPassword==1&&service.keys==2
            &&service.proved==4&&f.password.length()==0,"Fresh key and encrypted password for first attempt and proof retry");
        expect(sessions==2&&service.verified==2,"Each login method verified exactly once");
        expect(service.appPosts==9&&service.requests==11&&service.client.pending==null,"No extra verification or login requests");
        close();open();
        f.phone.setText(PHONE);f.consent.setChecked(true);f.send.performClick();
        await(()->service.sends==2&&f.submit.isEnabled(),()->{
            f.code.setText(OTP);f.phone.setText("13000000001");expect(f.code.length()==0,"Changing number clears code");
            f.phone.setText(PHONE);f.code.setText(OTP);f.submit.performClick();
            expect(service.byCode==2&&f.status.getText().toString().contains("先获取"),"Old ticket invalidated on number change");
            tab(FormState.PASSWORD);f.password.setText("offline-only");f.eye.performClick();page.background();page.foreground();
            expect(f.password.length()==0&&f.password.getTransformationMethod()!=null,"Background masks and clears");
            service.holdProof=true;f.user.setText(USER);f.password.setText("offline-only");
            f.submit.performClick();
            await(()->service.withheld!=null,this::cancelPassword);
        });
    }
    private void cancelPassword(){
        Runnable stale=service.withheld;service.withheld=null;
        tab(FormState.SMS);stale.run();
        expect(f.password.length()==0&&f.password.getTransformationMethod()!=null&&service.canceledChecks==3,
            "Switch during verification clears password");
        expect(service.initialSends==5&&service.sends==2&&service.initialPasswords==2&&service.byPassword==1
            &&service.keys==3&&service.appPosts==12,"Canceled password challenge cannot retry");
        tab(FormState.PASSWORD);f.user.setText(USER);f.password.setText("offline-only");f.submit.performClick();
        await(()->service.withheld!=null,this::backgroundPassword);
    }
    private void backgroundPassword(){
        Runnable stale=service.withheld;service.withheld=null;service.holdProof=false;
        page.background();page.foreground();stale.run();
        expect(f.password.length()==0&&f.password.getTransformationMethod()!=null&&f.submit.isEnabled()
            &&service.canceledChecks==4,"Background cancels the password challenge and clears input");
        expect(service.initialPasswords==3&&service.byPassword==1&&sessions==2&&service.formOk&&service.verified==2
            &&service.proved==7&&service.appPosts==13&&service.keys==4&&service.requests==17&&service.client.pending==null,
            "Canceled password challenge cannot submit on return");
        close();direct();
    }
    private void direct(){
        service.mode="direct";open();
        f.phone.setText(PHONE);f.consent.setChecked(true);f.send.performClick();page.send();
        await(()->service.initialSends==6&&f.submit.isEnabled(),()->{
            expect(!f.send.isEnabled()&&f.send.getText().toString().contains("重发")
                &&service.proved==7&&service.sends==2&&service.requests==18,
                "A first-attempt SMS ticket starts the cooldown without a verification prompt");
            f.code.setText(OTP);f.submit.performClick();page.submit();
            await(()->sessions==3,()->{
                expect(service.byCode==3&&service.verified==3&&service.requests==19&&service.formOk,
                    "Direct SMS login accepts exactly one ticket");
                close();open();tab(FormState.PASSWORD);
                f.consent.setChecked(true);f.user.setText(USER);f.password.setText("offline-only");
                f.submit.performClick();page.submit();
                await(()->sessions==4,()->{
                    expect(service.initialPasswords==4&&service.byPassword==1&&service.verified==4
                        &&service.proved==7&&service.keys==5&&service.appPosts==16&&service.requests==21
                        &&service.formOk&&service.client.pending==null&&f.password.length()==0,
                        "Direct password login uses one key and one App request without a verification prompt");
                    close();complete.run();
                });
            });
        });
    }
}
