package dev.qingying.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.List;
import java.util.concurrent.Future;
import okhttp3.HttpUrl;
import org.json.JSONObject;
import static dev.qingying.viewer.Ui.*;

/** The server can ask the owner to confirm a login on their bound phone. No web navigation. */
final class SafetyCheck {
    static final class Required extends Exception {
        final Step step;
        Required(Step step){this.step=step;}
    }
    static final class Step {
        final String temporary,requestId,source,referer;
        private final long deadline=SystemClock.elapsedRealtime()+10*60_000L;
        private Step(HttpUrl url)throws Bili.Problem{
            temporary=one(url,"tmp_token");requestId=one(url,"request_id");source=one(url,"source");
            if(!"risk".equals(source))throw unsupported();
            // Never copy arbitrary query parameters or fragments into headers.
            referer=url.newBuilder().query(null).addQueryParameter("tmp_token",temporary)
                .addQueryParameter("request_id",requestId).addQueryParameter("source",source).build().toString();
        }
        private static String one(HttpUrl url,String key)throws Bili.Problem{
            List<String> values=url.queryParameterValues(key);
            if(values.size()!=1||values.get(0)==null||!values.get(0).matches("[a-zA-Z0-9._~-]{1,512}"))
                throw unsupported();
            return values.get(0);
        }
        static Step parse(String link)throws Bili.Problem{
            HttpUrl url=link!=null&&link.length()<=4096?HttpUrl.parse(link):null;
            if(url==null||!url.isHttps()||url.port()!=443||!url.username().isEmpty()||!url.password().isEmpty()
                ||url.fragment()!=null||!"passport.bilibili.com".equals(url.host())
                ||!"/h5-app/passport/risk/verify".equals(url.encodedPath()))throw unsupported();
            return new Step(url);
        }
        void check()throws Bili.Problem{
            if(SystemClock.elapsedRealtime()>=deadline)throw new Bili.Problem("安全验证已超时，请重新登录");
        }
    }
    static final class Target {
        final Step step;
        final String uid,phone;
        private Target(Step step,String uid,String phone){this.step=step;this.uid=uid;this.phone=phone;}
        static Target parse(Step step,JSONObject info)throws Bili.Problem{
            if(info==null||!Boolean.TRUE.equals(info.opt("tel_verify"))||!LoginState.validId(info.optString("mid")))
                throw unsupported();
            String phone=info.optString("hide_tel","");
            if(!phone.matches("[+0-9 -]{0,7}\\*{2,12}[0-9]{1,4}"))phone="绑定的手机号";
            return new Target(step,info.optString("mid"),phone);
        }
    }
    private static Bili.Problem unsupported(){return new Bili.Problem("请在哔哩哔哩完成额外验证后重试");}

    private final Activity activity;
    private final PassportForms api;
    private final Bili.Success<Passport.User> success;
    private final Bili.Failure cancel;
    private final Target target;
    private final AlertDialog dialog;
    final EditText code;
    final TextView send,confirm,status;
    private Future<?> task;
    private PassportForms.Verification challenge;
    private String ticket="";
    private long sentAt;
    private boolean busy,closed;
    private final Runnable tick=this::update;
    private final Runnable expired=()->stop("安全验证已超时，请重新登录");

    SafetyCheck(Activity a,PassportForms api,Target target,Bili.Success<Passport.User> success,Bili.Failure cancel){
        this.activity=a;this.api=api;this.target=target;this.success=success;this.cancel=cancel;
        LinearLayout body=col(a);body.setGravity(Gravity.CENTER_HORIZONTAL);pad(body,22,22,22,10);
        body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if(android.os.Build.VERSION.SDK_INT>=30)body.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        body.addView(strong(label(a,"安全验证",18,ink)),lin(M,dp(32)));
        body.addView(multi(label(a,"请用 "+target.phone+" 确认本次登录",14,sub),3),lin(M,W));
        gap(body,12);
        LinearLayout row=row(a);row.setGravity(Gravity.CENTER_VERTICAL);
        code=new EditText(a);code.setTextColor(ink);code.setHintTextColor(muted);code.setHint("短信验证码");
        code.setTextSize(15);code.setSingleLine(true);code.setBackground(null);code.setSaveEnabled(false);
        code.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        code.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE|android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        code.setOnEditorActionListener((v,id,e)->{if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;submit();return true;});
        row.addView(code,weight(0,M));send=label(a,"获取验证码",14,PINK);LoginFields.fit(send,11,14);
        row.addView(send,lin(dp(96),M));click(send,this::send);
        body.addView(row,lin(M,dp(50)));divider(body,0);
        status=multi(text(a,"",13,sub),3);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setMinHeight(dp(40));body.addView(status,lin(M,W));
        confirm=strong(label(a,"验证并登录",15,WHITE));confirm.setBackground(round(accentFill,24));
        body.addView(confirm,lin(M,dp(46)));click(confirm,this::submit);
        TextView back=label(a,"取消",14,sub);body.addView(back,lin(M,dp(46)));click(back,()->stop("已取消安全验证"));
        ScrollView scroller=scroll(a);
        scroller.addView(body,new ScrollView.LayoutParams(M,W));
        dialog=new AlertDialog.Builder(a).setView(scroller).setOnCancelListener(d->stop("已取消安全验证")).create();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawable(round(paper,18));
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }
    void show(){
        dialog.show();update();
        Bili.MAIN.postDelayed(expired,Math.max(0,target.step.deadline-SystemClock.elapsedRealtime()));
    }
    private void update(){
        Bili.MAIN.removeCallbacks(tick);
        if(closed)return;
        long since=SystemClock.elapsedRealtime()-sentAt;
        if(!ticket.isEmpty()&&since>=LoginPolicy.TICKET_MS){ticket="";code.setText("");message("验证码已过期，请重新获取",true);}
        int left=sentAt==0?0:(int)Math.max(0,(60_000L-since+999)/1000);
        send.setText(left>0?left+" 秒后重发":"获取验证码");
        send.setEnabled(!busy&&left==0);send.setTextColor(send.isEnabled()?PINK:muted);
        confirm.setEnabled(!busy&&!ticket.isEmpty());confirm.setAlpha(confirm.isEnabled()?1f:.55f);
        code.setEnabled(!busy);
        if(left>0||!ticket.isEmpty())Bili.MAIN.postDelayed(tick,left>0?1000:Math.max(1,LoginPolicy.TICKET_MS-since));
    }
    private void message(String text,boolean error){
        status.setText(text);status.setTextColor(error?PINK:sub);
    }
    private void finishChallenge(boolean accepted){
        PassportForms.Verification old=challenge;challenge=null;
        if(old!=null)old.finish(accepted);
    }
    private void failed(String why){
        if(closed)return;
        if(!api.hasSafety(target,ticket))ticket="";
        task=null;busy=false;finishChallenge(false);code.setText("");message(why,true);update();
    }
    private void send(){
        if(closed||busy||!send.isEnabled())return;
        busy=true;ticket="";code.setText("");update();message("请完成人机验证",false);
        task=Bili.load(api::registration,issued->{
            if(closed)return;
            task=null;
            try{
                challenge=api.verify(activity,issued,proof->{
                    if(closed||!busy||task!=null)return;
                    message("正在发送验证码…",false);
                    task=Bili.load(()->api.safetySend(target,proof),value->{
                        if(closed)return;
                        finishChallenge(true);task=null;busy=false;ticket=value;sentAt=SystemClock.elapsedRealtime();
                        message("验证码已发送，请在 5 分钟内输入",false);update();keyboard(code,true);
                    },this::failed);
                },this::failed);
            }catch(RuntimeException|LinkageError e){failed("人机验证暂时不可用");}
        },this::failed);
    }
    private void submit(){
        if(closed||busy)return;
        update();
        String digits=code.getText().toString();
        if(ticket.isEmpty()||!FormState.code(digits)){message("请先获取并填写安全验证码",true);return;}
        busy=true;keyboard(code,false);code.setText("");message("正在核验账号…",false);update();
        String pending=ticket;
        task=Bili.load(()->api.safetySubmit(target,pending,digits),user->{
            if(closed)return;
            task=null;close();success.accept(user);
        },this::failed);
    }
    private void stop(String message){if(!closed){close();cancel.fail(message);}}
    void close(){
        if(closed)return;
        closed=true;Bili.MAIN.removeCallbacks(tick);Bili.MAIN.removeCallbacks(expired);
        if(task!=null)task.cancel(true);
        api.cancel();finishChallenge(false);ticket="";code.setText("");dialog.dismiss();
    }
}
