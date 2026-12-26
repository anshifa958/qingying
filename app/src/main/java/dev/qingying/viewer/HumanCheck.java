package dev.qingying.viewer;

import android.app.Activity;
import android.app.Dialog;
import com.geetest.sdk.GT3ConfigBean;
import com.geetest.sdk.GT3ErrorBean;
import com.geetest.sdk.GT3GeetestUtils;
import com.geetest.sdk.GT3Listener;
import com.geetest.sdk.utils.GT3Protocol;
import org.json.JSONObject;

/** Only the challenge received from Passport is handed to the human verification SDK. */
final class HumanCheck implements PassportForms.Verification {
    private final GT3GeetestUtils sdk;
    private final GT3ConfigBean config=new GT3ConfigBean();
    private final PassportForms.Challenge issued;
    private final Bili.Success<PassportForms.Proof> result;
    private final Bili.Failure failure;
    private boolean opened,delivered,disposed;
    private final Runnable timeout=()->fail("验证超时，请重新验证");
    HumanCheck(Activity activity,PassportForms.Challenge challenge,Bili.Success<PassportForms.Proof> ok,Bili.Failure fail){
        issued=challenge;result=ok;failure=fail;sdk=new GT3GeetestUtils(activity);
        config.setPattern(1);config.setReleaseLog(false);config.setGetRequestProtocol(GT3Protocol.HTTPS);
        config.setLang("zh-cn");config.setTimeout(12000);config.setWebviewTimeout(15000);
        config.setCanceledOnTouchOutside(true);
        config.setListener(new GT3Listener(){
            @Override public void onButtonClick(){Bili.MAIN.post(HumanCheck.this::open);}
            @Override public void actionBeforeDialogShow(Dialog d){}
            @Override public void onDialogResult(String json){Bili.MAIN.post(()->receive(json));}
            @Override public void onClosed(int why){Bili.MAIN.post(()->fail("已取消验证"));}
            @Override public void onFailed(GT3ErrorBean error){
                Bili.MAIN.post(()->fail("人机验证未完成，请重试"));
            }
            @Override public void onSuccess(String ignored){}
            @Override public void onReceiveCaptchaCode(int code){}
            @Override public void onStatistics(String ignored){}
        });
        try{
            sdk.init(config);Bili.MAIN.postDelayed(timeout,150000);sdk.startCustomFlow();
        }catch(RuntimeException|LinkageError error){finish(false);throw error;}
    }
    private void open(){
        if(disposed||opened||delivered)return;
        opened=true;
        try{
            // Passport already returned a successful provider registration for this one attempt.
            JSONObject api1=new JSONObject().put("success",1).put("new_captcha",true)
                .put("gt",issued.gt).put("challenge",issued.initial);
            config.setApi1Json(api1);sdk.getGeetest();
        }catch(Exception|LinkageError e){fail("无法加载人机验证，请检查网络后重试");}
    }
    private void receive(String json){
        if(disposed||delivered||!opened)return;
        PassportForms.Proof proof;
        try{
            if(json==null||json.length()>16384)throw new IllegalArgumentException();
            proof=new PassportForms.Proof(issued,new JSONObject(json));
        }catch(Exception invalid){fail("未取得完整验证结果，请重试");return;}
        delivered=true;Bili.MAIN.removeCallbacks(timeout);result.accept(proof);
    }
    private void fail(String message){
        if(disposed||delivered)return;
        delivered=true;failure.fail(message);
    }
    @Override public void finish(boolean accepted){
        if(disposed)return;disposed=true;Bili.MAIN.removeCallbacks(timeout);
        try{
            if(accepted)sdk.showSuccessDialog();
            else if(delivered&&opened)sdk.showFailedDialog();
        }catch(RuntimeException|LinkageError ignored){}
        try{sdk.dismissGeetestDialog();}catch(RuntimeException|LinkageError ignored){}
        try{sdk.destory();}catch(RuntimeException|LinkageError ignored){}
    }
}
