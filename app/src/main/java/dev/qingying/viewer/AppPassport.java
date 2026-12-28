package dev.qingying.viewer;

import android.os.Build;
import java.nio.charset.StandardCharsets;
import java.util.*;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.HttpUrl;

/** The transport owns the destination. Neither SDK nor response can redirect a request. */
final class AppPassport {
    enum Action {
        SEND("/x/passport-login/sms/send"),
        SMS("/x/passport-login/login/sms"),
        PASSWORD("/x/passport-login/oauth2/login"),
        VERIFY_SEND("/x/safecenter/common/sms/send"),
        VERIFY_CODE("/x/safecenter/login/tel/verify"),
        EXCHANGE("/x/passport-login/oauth2/access_token"),
        INFO("/x/passport-login/oauth2/info"),
        REFRESH("/x/passport-login/oauth2/refresh_token"),
        CONFIRM("/x/passport-login/confirm/refresh"),
        FEED("/x/v2/feed/index"),
        COIN("/x/v2/view/coin/add"),
        LIKE("/x/v2/view/like"),
        LIVE_FEED("/xlive/app-interface/v2/index/feed"),
        LIVE_AREA("/xlive/app-interface/v2/second/getList"),
        LIVE_TAGS("/xlive/app-interface/v2/second/get_fav_tag"),
        SAVE_LIVE_TAGS("/xlive/app-interface/v2/second/set_fav_tag"),
        CAST("/x/tv/playurl"),
        QR_CHECK("/x/passport-login/web/qrcode/check"),
        QR_SCENE("/x/passport-login/web/qrcode/scene"),
        QR_CAPTCHA("/x/safecenter/captcha/pre"),
        QR_SEND("/x/safecenter/common/sms/send"),
        QR_VERIFY("/x/safecenter/common/sms/check"),
        QR_WEB("/x/passport-login/web/qrcode/confirm"),
        QR_TV("/x/passport-tv-login/h5/qrcode/confirm");
        final String path;
        Action(String path){this.path=path;}
        boolean scan(){
            return switch(this){
                case QR_CHECK,QR_SCENE,QR_CAPTCHA,QR_SEND,QR_VERIFY,QR_WEB,QR_TV -> true;
                default -> false;
            };
        }
        boolean login(){return this==SEND||this==SMS||this==PASSWORD||this==EXCHANGE;}
    }
    static final class Attempt {
        // Random and scoped to this process. No hardware identifiers or account-specific seed.
        static final String device=random();
        static final String deviceId=PiliSigner.genDeviceId();
        final String id=random();
        final String session=PiliSigner.loginSessionId(PiliSigner.buvid(),System.currentTimeMillis());
        private static String random(){return UUID.randomUUID().toString().replace("-","");}
    }
    static final class Prepared {
        final FormBody fields;
        final Headers headers;
        Prepared(FormBody fields,Headers headers)throws Bili.Problem{
            if(fields==null||fields.size()==0||headers==null)throw unavailable();
            for(int i=0;i<headers.size();i++){
                String name=headers.name(i).toLowerCase(Locale.ROOT);
                if(!name.equals("user-agent")&&!name.equals("accept-language")&&!name.equals("buvid")
                        &&!name.equals("app-key")&&!name.equals("x-request-id")
                        &&!name.equals("env")&&!name.equals("x-bili-trace-id")
                        &&!name.equals("x-bili-aurora-eid")&&!name.equals("x-bili-aurora-zone")
                        &&!name.equals("bili-http-engine"))throw unavailable();
                if(headers.values(name).size()!=1||headers.value(i).length()>256)throw unavailable();
            }
            this.fields=fields;this.headers=headers;
        }
    }
    interface Client {
        String id();
        FormBody prepare(Action action,FormBody fields)throws Exception;
        default Prepared authorize(Action action,FormBody fields,Attempt attempt)throws Exception{
            return new Prepared(prepare(action,fields),new Headers.Builder().build());
        }
        default boolean encryptedNonce(){return false;}
        /** Encode dt and from_url before the outer form encoding. */
        default boolean preEncodeFields(){return false;}
        default boolean missingSigner(){return false;}
        default String loginUnavailable(){return LoginPolicy.unavailable(missingSigner(),validId(id()));}
    }
    static final class QingYing implements Client {
        private final PassportSigner sdk;
        private final String key,mobile;
        private final boolean pili;
        QingYing(PassportSigner sdk){
            this.sdk=sdk;
            pili=sdk instanceof PiliSigner;
            key=sdk==null?"":sdk.clientId();
            mobile=sdk==null?"qingying":sdk.mobileApp();
            if(!validId(mobile)||(sdk!=null&&!validId(key)))throw new IllegalArgumentException();
        }
        public String id(){return sdk==null?"dev.qingying.viewer":"qy."+key;}
        public boolean encryptedNonce(){return true;}
        public boolean preEncodeFields(){return pili;}
        public boolean missingSigner(){return sdk==null;}
        public FormBody prepare(Action action,FormBody fields)throws Exception{
            return authorize(action,fields,new Attempt()).fields;
        }
        public Prepared authorize(Action action,FormBody fields,Attempt attempt)throws Exception{
            if(missingSigner())throw new Bili.Problem(LoginPolicy.MISSING);
            TreeMap<String,String> values=new TreeMap<>();
            for(int i=0;i<fields.size();i++){
                String name=fields.name(i);
                if(!name.matches("[A-Za-z0-9_]{1,64}")||values.put(name,fields.value(i))!=null
                    ||name.equals("sign")||name.equals("appkey"))throw unavailable();
            }
            Headers.Builder headers;
            if(pili){
                // The built-in client uses a different request profile for token operations.
                boolean tokenOp=action==Action.INFO||action==Action.REFRESH||action==Action.CONFIRM;
                boolean feed=action==Action.FEED;
                boolean content=feed||action==Action.CAST||action==Action.LIVE_FEED||action==Action.LIVE_AREA
                    ||action==Action.LIVE_TAGS||action==Action.SAVE_LIVE_TAGS;
                String app=feed?FeedSource.MOBILE:content?Constants.APP_MOBILE:mobile;
                if(action.scan()){
                    // Scan authorization requires build and statistics only.
                    values.put("build","2001100");
                    values.put("statistics",Constants.statistics);
                }else if(!tokenOp&&action!=Action.COIN&&action!=Action.LIKE){
                    values.put("mobi_app",app);
                    values.put("platform","android");
                    values.put("build",feed?FeedSource.BUILD:content?Constants.APP_BUILD:"2001100");
                }
                values.put("ts",Long.toString(AppGrant.now()));
                headers=new Headers.Builder().add("env","prod")
                    .add("x-bili-trace-id",Constants.traceId)
                    .add("x-bili-aurora-eid","").add("x-bili-aurora-zone","")
                    .add("bili-http-engine","cronet");
                if(feed)FeedSource.appHeaders(headers::add);
                else headers.add("User-Agent",content?Constants.userAgentApp:Constants.userAgent).add("app-key",app);
                if(action==Action.LIVE_FEED)headers.add("buvid",PiliSigner.buvid());
                if(action.login()){
                    String buvid=PiliSigner.buvid();
                    values.put("buvid",buvid);values.put("local_id",buvid);
                    values.put("disable_rcmd","0");
                    headers.add("buvid",buvid);
                    if(action==Action.SEND||action==Action.SMS||action==Action.PASSWORD){
                        values.put("channel","master");
                        values.put("c_locale","zh_CN");values.put("s_locale","zh_CN");
                        values.put("statistics",Constants.statistics);
                        if(action==Action.SEND)values.put("login_session_id",attempt.session);
                        if(action==Action.SMS||action==Action.PASSWORD){
                            values.put("bili_local_id",Attempt.deviceId);
                            values.put("device","phone");
                            values.put("device_id",Attempt.deviceId);
                            String model=Build.MODEL,release=Build.VERSION.RELEASE;
                            if(model==null||model.trim().isEmpty())model="android";
                            if(release==null||release.trim().isEmpty())release="15";
                            values.put("device_name",model);
                            values.put("device_platform","Android"+release);
                            if(action==Action.SMS){
                                values.put("from_pv","main.my-information.my-login.0.click");
                                values.put("from_url",AppSign.encode("bilibili://user_center/mine"));
                            }else{
                                values.put("from_pv","main.homepage.avatar-nologin.all.click");
                                values.put("from_url",AppSign.encode("bilibili://pegasus/promo"));
                                values.put("permission","ALL");
                            }
                        }
                    }
                }
            }else{
                values.put("mobi_app",mobile);
                values.put("platform","android");
                values.put("build",Integer.toString(BuildConfig.VERSION_CODE));
                values.put("ts",Long.toString(AppGrant.now()));
                headers=new Headers.Builder().add("User-Agent","QingYing/"+BuildConfig.VERSION_NAME+" (Android; independent client)");
                if(action.login()){
                    String locale="auto".equals(BuildConfig.QY_LOCALE)?Locale.getDefault().toString():BuildConfig.QY_LOCALE;
                    if(!locale.matches("[A-Za-z_0-9-]{1,32}"))locale="zh_CN";
                    values.put("channel",BuildConfig.QY_CHANNEL);
                    values.put("c_locale",locale);values.put("s_locale",locale);
                    values.put("buvid",Attempt.device);values.put("local_id",Attempt.device);
                    values.put("login_session_id",attempt.id);
                    values.put("disable_rcmd","0");
                    headers.add("buvid",Attempt.device).add("app-key",mobile)
                        .add("Accept-Language",locale.replace('_','-')).add("X-Request-ID",attempt.id);
                    if(action==Action.SMS||action==Action.PASSWORD){
                        values.put("device","phone");values.put("device_id",Attempt.device);
                        values.put("device_name",Build.MODEL);
                        values.put("device_platform","Android "+Build.VERSION.RELEASE);
                    }
                }
            }
            if(sdk!=null){
                values.put("appkey",pili?Constants.appKey:key);
                byte[] input=AppSign.canonical(values).getBytes(StandardCharsets.UTF_8);
                try{
                    String sign=sdk.sign(action.name(),input);
                    if(sign==null||!sign.matches("[a-zA-Z0-9._~+/=-]{16,1024}"))throw unavailable();
                    values.put("sign",sign);
                }catch(Exception|LinkageError e){throw unavailable();}
                finally{Arrays.fill(input,(byte)0);}
            }
            FormBody.Builder body=new FormBody.Builder();
            for(Map.Entry<String,String> entry:values.entrySet())body.add(entry.getKey(),entry.getValue());
            return new Prepared(body.build(),headers.build());
        }
    }
    static HttpUrl query(HttpUrl base,FormBody fields){
        HttpUrl.Builder url=base.newBuilder().query(null);
        for(int i=0;i<fields.size();i++)url.addQueryParameter(fields.name(i),fields.value(i));
        return url.build();
    }
    private static Client discover(){
        try{
            Iterator<PassportSigner> providers=ServiceLoader.load(PassportSigner.class,AppPassport.class.getClassLoader()).iterator();
            PassportSigner signer=providers.hasNext()?providers.next():null;
            if(!providers.hasNext()&&(!BuildConfig.REQUIRE_PASSPORT_SIGNER||signer!=null)){
                Client client=new QingYing(signer!=null?signer:new PiliSigner());
                if(validId(client.id()))return client;
            }
        }catch(ServiceConfigurationError|LinkageError|RuntimeException broken){
            // A misconfigured SDK must never silently downgrade to a different identity.
        }
        return new Client(){
            public String id(){return "";}
            public FormBody prepare(Action action,FormBody fields)throws Bili.Problem{throw unavailable();}
        };
    }
    static Bili.Problem unavailable(){return new Bili.Problem("应用请求授权不可用，请检查安装版本");}
    static final Client installed=discover();
    static boolean validId(String value){
        return value!=null&&value.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}");
    }
    private AppPassport(){}
}
