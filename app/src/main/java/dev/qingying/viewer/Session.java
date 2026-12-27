package dev.qingying.viewer;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

/** Only explicit first-party login responses may populate a fresh session. */
final class Session {
    private static final String ALIAS="qingying.account.v1";
    private static final String[] ALLOWED={"SESSDATA","bili_jct","DedeUserID","DedeUserID__ckMd5","sid"};
    static volatile Session active;
    final Wbi wbi=new Wbi();
    private final Map<String,String> jar=new LinkedHashMap<>();
    private static final String APP="app_grant_v1";
    private volatile AppGrant grant;
    private volatile long verifiedAt;
    private long firstCheckAt,inspectedAt;
    String uid(){return jar.get("DedeUserID");}
    boolean appActive(AppPassport.Client client,long now){
        return grant!=null&&grant.valid(client,uid(),now);
    }
    boolean checked(AppPassport.Client client,long now){
        return verifiedAt>0&&now>=verifiedAt&&client!=null&&client.loginUnavailable().isEmpty()&&appActive(client,now);
    }
    void inspect(PassportForms api,long now)throws Exception{
        inspectedAt=0;
        if(grant==null)throw new Passport.Invalid("缺少 App 授权，请重新登录");
        long first=firstCheckAt;firstCheckAt=0;
        if(first==0||now<first||now-first>15||!appActive(api.client,now))
            grant=grant.inspect(api,uid(),now);
        inspectedAt=now;
    }
    boolean inspected(AppPassport.Client client,long now){
        return inspectedAt>0&&now>=inspectedAt&&appActive(client,now);
    }
    void verified(AppPassport.Client client,long now)throws Passport.Invalid{
        if(!inspected(client,now))throw new Passport.Invalid("App 授权尚未核验或已过期，请重新登录");
        inspectedAt=0;verifiedAt=now;
    }
    private volatile long nextRenewal;
    long checkAt(){
        return grant==null?0:Math.max(nextRenewal,grant.renewalAt());
    }
    boolean mustRenew(AppPassport.Client client,long now){
        return grant!=null&&grant.due(client,uid(),now);
    }
    LoginPolicy.Restore beforeRestore(AppPassport.Client client,long now)throws Bili.Problem{
        if(grant==null)throw new Bili.Problem("无法读取本机 App 授权");
        return grant.beforeRestore(client,uid(),now);
    }
    synchronized Session renewed(PassportForms api,long now)throws Exception{
        if(!mustRenew(api.client,now))return null;
        if(nextRenewal>now){
            if(!appActive(api.client,now))throw new Bili.Problem("授权刷新稍后重试");
            return null;
        }
        nextRenewal=now+grant.retryDelay(now);
        return grant.renew(api,uid(),now);
    }
    void confirm(PassportForms api,Session replacement)throws Exception{
        if(replacement==null||!uid().equals(replacement.uid())||!replacement.checked(api.client,AppGrant.now()))
            throw new Bili.Problem("新会话尚未通过账号核验");
        grant.confirm(api,replacement.uid(),replacement.jar.get("SESSDATA"));
    }
    String authorizeApi(AppPassport.Client client,AppPassport.Action type,String url,long now)throws Exception{
        if(!checked(client,now))throw new Passport.Invalid("请先验证 App 登录状态");
        return grant.apiQuery(client,uid(),type,url,now);
    }
    byte[] community(CommunityRpc rpc,byte[] message)throws java.io.IOException{
        long now=AppGrant.now();
        if(this!=active||!checked(AppPassport.installed,now))throw new Passport.Invalid("请先验证 App 登录状态");
        byte[] result=grant.community(AppPassport.installed,uid(),rpc,message,now);
        if(this!=active)throw new Bili.Problem("登录状态已变化");
        return result;
    }
    AppPassport.Prepared authorizeScan(AppPassport.Client client,AppPassport.Action action,
            okhttp3.FormBody fields,AppPassport.Attempt attempt)throws Exception{
        long now=AppGrant.now();
        if(this!=active||!checked(client,now))throw new Passport.Invalid("请先验证 App 登录状态");
        return grant.scan(client,uid(),action,fields,csrf(),attempt,now);
    }
    // Only a successful App login or a confirmed refresh can supply both halves of a session.
    void acceptApp(JSONObject data,AppPassport.Client client,long now)throws Exception{
        acceptApp(data,client,now,null);
    }
    void acceptApp(JSONObject data,AppPassport.Client client,long now,PassportForms api)throws Exception{
        if(client==null||this==active||!jar.isEmpty()||grant!=null||data==null
            ||!Integer.valueOf(0).equals(data.opt("status")))throw new Bili.Problem("应用授权未完成");
        JSONObject jarInfo=data.optJSONObject("cookie_info");
        JSONArray list=jarInfo==null?null:jarInfo.optJSONArray("cookies");
        if(list==null||list.length()>128)throw new Bili.Problem("应用授权未返回有效会话");
        Session staged=new Session();
        for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);
            if(row==null||!(row.opt("name") instanceof String)||!(row.opt("value") instanceof String))continue;
            String name=row.getString("name"),value=row.getString("value");
            if(staged.jar.containsKey(name)&&!value.equals(staged.jar.get(name)))
                throw new Bili.Problem("登录信息不一致，请重试");
            staged.set(name,value);
        }
        staged.cookies();
        JSONObject info=data.optJSONObject("token_info");
        boolean needsLifetime=info!=null&&!info.has("expires_in")&&api!=null;
        if(needsLifetime){
            if(api.client!=client||!staged.uid().equals(info.optString("mid")))
                throw new Bili.Problem("授权账号与登录账号不一致，请重新登录");
            AppGrant.token(info,"refresh_token");
            JSONObject checked=api.info(AppGrant.token(info,"access_token"));
            info.put("expires_in",AppGrant.lifetime(checked,staged.uid()));
        }
        AppGrant accepted=AppGrant.issued(client.id(),staged.uid(),info,now);
        if(needsLifetime)firstCheckAt=now;
        jar.putAll(staged.jar);grant=accepted;
    }
    String csrf(){return jar.get("bili_jct");}
    private boolean valid(){
        return uid()!=null&&uid().matches("[1-9][0-9]{0,18}")&&jar.containsKey("SESSDATA")&&csrf()!=null;
    }
    private void set(String key,String value){
        for(String allowed:ALLOWED)if(key.equals(allowed)&&value!=null&&value.matches("[\\x21-\\x7e]{1,4096}")&&value.indexOf(';')<0)jar.put(key,value);
    }
    String cookies()throws Bili.Problem{
        if(!valid())throw new Bili.Problem("登录确认未返回有效会话，请重新登录");
        StringJoiner result=new StringJoiner("; ");
        for(String key:ALLOWED)if(jar.containsKey(key))result.add(key+"="+jar.get(key));
        return result.toString();
    }
    private static synchronized SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException();
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("account",0);}
    private static final String BOX="app_box_v1";
    static void discardLegacy(Context c){
        SharedPreferences p=prefs(c);
        if(p.contains("box"))p.edit().remove("box").apply();
    }
    static boolean stored(Context c){return prefs(c).contains(BOX);}
    static void forget(Context c){active=null;prefs(c).edit().clear().apply();}
    static Session restore(Context c)throws Exception{
        String[] box=prefs(c).getString(BOX,"").split("\\.");
        if(box.length!=2)throw new Bili.Problem("请重新登录");
        Cipher cp=Cipher.getInstance("AES/GCM/NoPadding");
        cp.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(box[0],Base64.NO_WRAP)));
        JSONObject obj=new JSONObject(new String(cp.doFinal(Base64.decode(box[1],Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8));
        Session session=new Session();
        for(String k:ALLOWED)session.set(k,obj.optString(k,""));
        session.cookies();
        session.grant=AppGrant.unpack(obj.getJSONObject(APP),session.uid());
        return session;
    }
    String seal()throws Exception{
        Cipher cp=Cipher.getInstance("AES/GCM/NoPadding");
        cp.init(Cipher.ENCRYPT_MODE,key(true));
        JSONObject state=new JSONObject(jar);
        if(grant==null)throw new Bili.Problem("缺少 App 授权");
        state.put(APP,grant.pack());
        byte[] data=cp.doFinal(state.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return Base64.encodeToString(cp.getIV(),Base64.NO_WRAP)+"."+Base64.encodeToString(data,Base64.NO_WRAP);
    }
    void remember(Context c,String box){
        if(grant==null||box==null||box.isEmpty())throw new IllegalStateException("Missing App grant");
        prefs(c).edit().remove("box").putString(BOX,box).apply();
    }
}
