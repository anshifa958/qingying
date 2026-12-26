package dev.qingying.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The SMS and password forms share one secure page and a single success callback. */
final class SignInPanel extends LinearLayout implements LoginFields.Actions {
    private final Activity activity;
    private final Bili.Success<Passport.User> success;
    private final PassportForms service;
    private final FormState state=new FormState();
    private final ScrollView scroller;
    final LoginFields fields;
    final TabStrip tabs;
    private PassportForms.Region region=PassportForms.Region.CHINA;
    private List<PassportForms.Region> regions;
    private AlertDialog dialog;
    private Future<?> task;
    private PassportForms.Verification verification;
    SafetyCheck safety;
    private PassportForms.Secret secret;
    private final Runnable tick=this::update;

    SignInPanel(Activity a,Runnable back,Bili.Success<Passport.User> ok){
        this(a,back,ok,new PassportForms(),Session.active!=null);
    }
    SignInPanel(Activity a,Runnable back,Bili.Success<Passport.User> ok,PassportForms service,boolean switching){
        super(a);activity=a;success=ok;this.service=service;
        setOrientation(VERTICAL);setGravity(CENTER_HORIZONTAL);setBackgroundColor(paper);
        setFocusableInTouchMode(true);setSaveEnabled(false);setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if(android.os.Build.VERSION.SDK_INT>=30)setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        FrameLayout top=bar(a,switching?"切换账号":"登录轻映",back);
        TextView help=label(a,"说明",14,sub);help.setContentDescription("查看登录说明");click(help,this::info);
        top.addView(help,pos(dp(62),M,END|CENTER_VERTICAL,0,0));addView(top,lin(M,dp(52)));
        tabs=new TabStrip(a,FormState.TABS,FormState.SMS,true,0,this::select);
        tabs.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        for(TextView tab:tabs.tabs){tab.setPadding(dp(2),0,dp(2),dp(3));LoginFields.fit(tab,10,16);}
        addView(tabs,lin(M,dp(50)));divider(this,0);
        scroller=scroll(a);addView(scroller,weight(M,0));
        LinearLayout body=col(a);body.setGravity(CENTER_HORIZONTAL);
        scroller.addView(body,new ScrollView.LayoutParams(M,W));
        if(switching){
            TextView notice=multi(label(a,"新账号登录成功后才会替换当前账号",12,sub),3);
            pad(notice,12,9,12,9);notice.setBackgroundColor(pale);
            body.addView(notice,lin(M,W));
        }
        fields=new LoginFields(a,this);body.addView(fields,lin(M,W));
        update();
    }
    @Override protected void onMeasure(int w,int h){
        int width=Math.min(dp(490),MeasureSpec.getSize(w));
        if(width>0){
            tabs.getLayoutParams().width=width;
            scroller.getLayoutParams().width=width;
        }
        super.onMeasure(w,h);
    }
    private static long now(){return SystemClock.elapsedRealtime();}
    void foreground(){
        if(state.visible())return;
        state.foreground();
        if(!state.visible())return;
        update();
    }
    void background(){
        state.background();cancelPending();
        fields.clearPrivate();fields.message("",false);update();
    }
    void close(){
        state.close();cancelPending();service.forgetSms();
        fields.clearPrivate();fields.phone.setText("");fields.user.setText("");fields.consent.setChecked(false);
    }
    private void select(int mode){
        if(!state.select(mode))return;
        keyboard(this,false);requestFocus();cancelPending();
        fields.clearPrivate();fields.mode(mode==FormState.PASSWORD);
        if(mode==FormState.PASSWORD&&fields.user.length()==0&&!number().isEmpty())fields.user.setText(number());
        tabs.select(mode,true);
        scroller.scrollTo(0,0);
        fade(fields);hint();update();
    }
    private String number(){return fields.phone.getText().toString().trim();}
    private void hint(){
        if(state.mode()==FormState.SMS&&!state.ticket(region.prefix,number(),now()).isEmpty())
            fields.message("验证码已发送，请在 5 分钟内输入",false);
        else fields.message("",false);
    }
    private void update(){
        removeCallbacks(tick);
        int left=state.remaining(now());fields.update(state.busy(),left,service.client.loginUnavailable());
        if(state.visible()&&state.mode()==FormState.SMS&&left>0)postDelayed(tick,1000);
    }
    private void doneChecking(boolean accepted){
        PassportForms.Verification v=verification;verification=null;
        if(v!=null)v.finish(accepted);
        if(secret!=null){secret.close();secret=null;}
    }
    private void cancelPending(){
        removeCallbacks(tick);
        if(task!=null){task.cancel(true);task=null;}
        if(safety!=null){safety.close();safety=null;}
        service.cancel();doneChecking(false);discardInvalidSms();
        if(dialog!=null){dialog.dismiss();dialog=null;}
    }
    private void discardInvalidSms(){
        String prefix=region.prefix,phone=number();
        if(state.matches(prefix,phone)&&!service.hasSms(prefix,phone,state.ticket(prefix,phone,now()))){
            state.forget();service.forgetSms();fields.code.setText("");
        }
    }
    @Override public void edited(boolean numberChanged){
        if(fields==null||state.busy())return;
        if(numberChanged&&!state.matches(region.prefix,number())){
            state.forget();service.forgetSms();if(fields.code.length()!=0)fields.code.setText("");
        }
        fields.message("",false);update();
    }
    private boolean idle(){return state.visible()&&!state.busy()&&service.client.loginUnavailable().isEmpty();}
    private int start(String note){
        int stamp=state.begin();
        if(stamp>=0){
            keyboard(this,false);requestFocus();fields.reveal(false);update();fields.message(note,false);
        }
        return stamp;
    }
    private void failed(int stamp,String why){
        if(!state.finish(stamp))return;
        task=null;doneChecking(false);
        if(state.mode()==FormState.PASSWORD)fields.password.setText("");
        if(state.mode()==FormState.SMS)discardInvalidSms();
        update();fields.message(why,true);
    }
    private void accept(int stamp,Passport.User user){
        if(!state.pending(stamp))return;
        if(user==null||!user.ready(service.client)||user.box==null||user.box.isEmpty()){
            failed(stamp,"未能确认账号，请重新登录");return;
        }
        if(!state.accept(stamp))return;
        task=null;doneChecking(true);removeCallbacks(tick);fields.clearPrivate();
        success.accept(user);
    }
    private boolean consent(){
        if(fields.consent.isChecked())return true;
        fields.message("请先阅读并同意《登录说明》",true);return false;
    }
    private boolean validNumber(){
        if(FormState.phone(region.prefix,number()))return true;
        fields.message("请输入正确的手机号，并检查区号",true);keyboard(fields.phone,true);return false;
    }
    @Override public void send(){
        if(!idle()||state.mode()!=FormState.SMS||state.remaining(now())>0||!validNumber()||!consent())return;
        beginAttempt(false);
    }
    @Override public void submit(){
        if(!idle())return;
        if(state.mode()==FormState.PASSWORD){
            if(!FormState.user(fields.user.getText().toString().trim())){
                fields.message("请输入手机号或邮箱",true);keyboard(fields.user,true);return;
            }
            if(fields.password.length()==0){fields.message("请输入密码",true);keyboard(fields.password,true);return;}
            if(consent())beginAttempt(true);
            return;
        }
        if(!validNumber())return;
        String phone=number(),prefix=region.prefix;
        String ticket=state.ticket(prefix,phone,now()),code=fields.code.getText().toString();
        if(ticket.isEmpty()){fields.message("请先获取当前手机号的验证码",true);return;}
        if(!FormState.code(code)){fields.message("请输入短信验证码",true);keyboard(fields.code,true);return;}
        if(!consent())return;
        int stamp=start("正在核验验证码…");if(stamp<0)return;
        task=Bili.load(()->PassportForms.Attempt.run(()->service.sms(prefix,phone,code,ticket)),
            result->complete(stamp,result),why->failed(stamp,why));
    }
    private void complete(int stamp,PassportForms.Attempt<Passport.User> result){
        if(!state.pending(stamp))return;
        if(result.safety==null){accept(stamp,result.value);return;}
        if(state.mode()==FormState.SMS){state.forget();service.forgetSms();}
        fields.clearPrivate();doneChecking(true);fields.message("请完成安全验证",false);
        task=Bili.load(()->service.safetyTarget(result.safety),target->{
            if(!state.pending(stamp))return;
            task=null;
            safety=new SafetyCheck(activity,service,target,user->{
                safety=null;accept(stamp,user);
            },message->{safety=null;failed(stamp,message);});
            safety.show();
        },why->failed(stamp,why));
    }
    private void beginAttempt(boolean password){
        int stamp=start(password?"正在核验账号…":"正在请求短信验证码…");
        if(stamp<0)return;
        if(!password){
            if(!state.dispatchSms(stamp,now())){failed(stamp,"请稍后再发送验证码");return;}
            fields.code.setText("");
        }
        service.beginLogin(password);
        submitAttempt(stamp,password,null);
    }
    private void challenge(int stamp,boolean password,PassportForms.Challenge issued){
        if(!state.pending(stamp))return;
        task=null;
        if(secret!=null){secret.close();secret=null;}
        if(verification!=null){failed(stamp,"人机验证未通过，请重新操作");return;}
        fields.message("请完成人机验证",false);
        try{
            verification=service.verify(activity,issued,proof->{
                if(!state.pending(stamp)||task!=null)return;
                if(proof==null){failed(stamp,"未取得验证结果");return;}
                submitAttempt(stamp,password,proof);
            },why->failed(stamp,why));
        }catch(RuntimeException|LinkageError unavailable){failed(stamp,"人机验证暂时不可用，请稍后重试");}
    }
    private void submitAttempt(int stamp,boolean password,PassportForms.Proof proof){
        if(!state.pending(stamp))return;
        if(!fields.consent.isChecked()){failed(stamp,"请先同意登录说明");return;}
        if(password){
            String username=fields.user.getText().toString().trim();
            PassportForms.Secret input=new PassportForms.Secret(fields.password.getText());secret=input;
            // There can be one interactive continuation. Mask the input until it is cleared on
            // failure, completion, changing tabs or leaving the foreground.
            if(proof!=null)fields.password.setText("");
            fields.message("正在核验账号…",false);
            task=Bili.load(()->PassportForms.Attempt.run(()->service.password(username,input,proof)),result->{
                if(result.challenge!=null)challenge(stamp,true,result.challenge);
                else complete(stamp,result);
            },why->failed(stamp,why));
        }else{
            String phone=number(),prefix=region.prefix;
            fields.message("正在请求短信验证码…",false);
            task=Bili.load(()->PassportForms.Attempt.run(()->service.send(prefix,phone,proof)),result->{
                if(!state.pending(stamp))return;
                if(result.challenge!=null){challenge(stamp,false,result.challenge);return;}
                if(!state.sent(stamp,prefix,phone,result.value,now())){failed(stamp,"发送失败，请稍后再试");return;}
                task=null;doneChecking(true);update();hint();keyboard(fields.code,true);
            },why->failed(stamp,why));
        }
    }
    @Override public void region(){
        if(!idle()||state.mode()!=FormState.SMS)return;
        if(regions!=null){chooseRegion();return;}
        int stamp=start("正在获取国家和地区…");if(stamp<0)return;
        task=Bili.load(service::regions,items->{
            if(!state.finish(stamp))return;
            task=null;regions=items;update();hint();chooseRegion();
        },why->failed(stamp,why));
    }
    private void chooseRegion(){
        keyboard(this,false);
        LinearLayout box=col(activity);pad(box,18,6,18,4);
        EditText query=new EditText(activity);query.setSingleLine();query.setTextSize(15);
        query.setHint("搜索地区或区号");query.setSaveEnabled(false);box.addView(query,lin(M,dp(51)));
        ListView list=new ListView(activity);
        ArrayAdapter<PassportForms.Region> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_list_item_1,new ArrayList<>(regions));
        list.setAdapter(adapter);box.addView(list,lin(M,Math.min(dp(336),getResources().getDisplayMetrics().heightPixels/2)));
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable input){
                String key=input.toString().trim().replace("+","");
                adapter.setNotifyOnChange(false);adapter.clear();
                for(PassportForms.Region r:regions)if(r.name.contains(key)||r.prefix.startsWith(key))adapter.add(r);
                adapter.notifyDataSetChanged();list.setSelection(0);
            }
        });
        AlertDialog d=new AlertDialog.Builder(activity).setTitle("选择国家或地区").setView(box).setNegativeButton("取消",null).create();
        list.setOnItemClickListener((p,v,i,id)->{
            if(!idle()||state.mode()!=FormState.SMS)return;
            PassportForms.Region selected=adapter.getItem(i);
            if(selected!=null){
                if(!region.prefix.equals(selected.prefix)){state.forget();service.forgetSms();fields.code.setText("");}
                region=selected;fields.prefix.setText(String.format(Locale.ROOT,"+%s  ▾",region.prefix));
                fields.prefix.setContentDescription("选择国家或地区，当前"+region.name+" +"+region.prefix);
                hint();update();
            }
            d.dismiss();
        });
        showDialog(d);
    }
    @Override public void info(){
        if(!state.visible()||state.busy())return;
        keyboard(this,false);
        String note="轻映是独立客户端。验证码和密码登录使用哔哩哔哩账号服务。请只使用自己的账号，未注册的手机号验证后可能自动注册。"
            +(service.client.loginUnavailable().isEmpty()?"":"\n\n"+service.client.loginUnavailable())
            +"\n\n登录时会向哔哩哔哩发送应用版本、设备型号、系统版本和随机标识。平台可能要求你再用绑定手机验证。App 令牌与账号资料均核验成功后自动返回。"
            +"\n\n仅在哔哩哔哩要求人机验证时调用极验，极验会使用设备和网络信息完成验证。手机号、验证码及加密后的密码直接提交给哔哩哔哩，不交给极验。"
            +"\n\n切换登录方式或离开页面会清空密码和短信验证码。登录成功后，轻映在本机加密保存会话，可在设置中退出。"
            +"\n\n开启「记录观看历史」后，轻映会在登录后自动同步观看进度，并遵循账号的暂停记录设置。";
        showDialog(new AlertDialog.Builder(activity).setTitle("轻映登录说明").setMessage(note)
            .setPositiveButton("知道了",null).create());
    }
    private void showDialog(AlertDialog d){
        if(dialog!=null)dialog.dismiss();dialog=d;
        d.setOnDismissListener(v->{if(dialog==d)dialog=null;});d.show();
    }
}
