package dev.qingying.viewer;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.text.*;
import android.text.method.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Just the two local input forms. No account data goes to the challenge view. */
final class LoginFields extends LinearLayout {
    interface Actions{
        void region();
        void send();
        void submit();
        void info();
        void edited(boolean numberChanged);
    }
    private final LinearLayout sms,pass;
    private final TextView subtitle;
    final EditText phone,code,user,password;
    final TextView prefix,send,submit,status;
    final CheckBox consent;
    final Eye eye;
    private boolean signingWithPassword;
    LoginFields(Context c,Actions action){
        super(c);setOrientation(VERTICAL);setGravity(CENTER_HORIZONTAL);
        pad(this,compact?20:27,24,compact?20:27,18);
        ImageView logo=new ImageView(c);logo.setImageResource(R.drawable.app_icon);cut(logo,14);
        logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(logo,lin(dp(54),dp(54)));
        TextView heading=strong(label(c,"登录哔哩哔哩账号",19,ink));
        fit(heading,12,19);
        addView(heading,marg(M,dp(36),0,dp(9),0,0));
        subtitle=multi(label(c,"",13,sub),3);addView(subtitle,lin(M,W));gap(this,19);

        sms=col(c);addView(sms,lin(M,W));
        LinearLayout telephone=line(sms);
        prefix=label(c,"+86  ▾",16,ink);prefix.setContentDescription("选择国家或地区，当前中国大陆 +86");
        fit(prefix,12,16);click(prefix,action::region);telephone.addView(prefix,lin(dp(68),M));separator(telephone);
        phone=input(c,"请输入手机号",InputType.TYPE_CLASS_PHONE,15,false);
        phone.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
        telephone.addView(phone,weight(0,M));divider(sms,0);
        LinearLayout verification=line(sms);caption(verification,"验证码");
        code=input(c,"请输入验证码",InputType.TYPE_CLASS_NUMBER,8,true);
        code.setKeyListener(DigitsKeyListener.getInstance("0123456789"));
        verification.addView(code,weight(0,M));separator(verification);
        send=label(c,"获取验证码",14,PINK);fit(send,11,14);click(send,action::send);
        verification.addView(send,lin(dp(89),M));divider(sms,0);

        pass=col(c);addView(pass,lin(M,W));
        LinearLayout account=line(pass);caption(account,"账号");
        user=input(c,"手机号或邮箱",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,128,false);
        account.addView(user,weight(0,M));divider(pass,0);
        LinearLayout pw=line(pass);caption(pw,"密码");
        password=input(c,"请输入密码",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,128,true);
        password.setTransformationMethod(PasswordTransformationMethod.getInstance());pw.addView(password,weight(0,M));
        eye=new Eye(c);click(eye,()->reveal(!eye.showing));pw.addView(eye,lin(dp(48),M));divider(pass,0);
        status=multi(text(c,"",13,sub),4);
        status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);status.setMinHeight(dp(39));
        pad(status,2,5,2,5);addView(status,lin(M,W));

        submit=strong(label(c,"登录",16,WHITE));submit.setBackground(round(accentFill,25));cut(submit,25);
        click(submit,action::submit);addView(submit,lin(M,dp(48)));
        LinearLayout agreement=row(c);agreement.setGravity(CENTER);addView(agreement,marg(M,W,0,dp(5),0,0));
        consent=new CheckBox(c);consent.setText("我已阅读并同意");consent.setTextColor(sub);consent.setTextSize(13);
        consent.setMinHeight(dp(48));consent.setSaveEnabled(false);consent.setBackground(null);consent.setGravity(CENTER_VERTICAL);
        consent.setButtonTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{PINK,muted}));
        agreement.addView(consent,lin(W,W));
        TextView details=label(c,"《登录说明》",13,PINK);click(details,action::info);fit(details,11,13);
        agreement.addView(details,lin(dp(91),dp(48)));
        TextView note=multi(label(c,"轻映是独立客户端，登录会话加密保存在本机",12,muted),3);
        addView(note,marg(M,W,0,dp(11),0,0));
        for(EditText view:new EditText[]{phone,user,password,code}){
            view.addTextChangedListener(new TextWatcher(){
                @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                @Override public void onTextChanged(CharSequence s,int start,int before,int count){}
                @Override public void afterTextChanged(Editable value){action.edited(view==phone);}
            });
            view.setOnEditorActionListener((v,id,key)->{
                if(!v.isShown()||!v.isEnabled())return false;
                if(id==EditorInfo.IME_ACTION_NEXT){(view==phone?code:password).requestFocus();return true;}
                if(id==EditorInfo.IME_ACTION_DONE||(key!=null&&key.getKeyCode()==KeyEvent.KEYCODE_ENTER&&key.getAction()==KeyEvent.ACTION_UP)){
                    if(view==phone||view==user)(view==phone?code:password).requestFocus();
                    else action.submit();
                    return true;
                }
                return false;
            });
        }
        consent.setOnCheckedChangeListener((v,agreed)->action.edited(false));
        mode(false);
    }
    static void fit(TextView v,int min,int max){
        v.setAutoSizeTextTypeUniformWithConfiguration(min,max,1,TypedValue.COMPLEX_UNIT_SP);
    }
    private static EditText input(Context c,String hint,int type,int length,boolean last){
        EditText v=new EditText(c);v.setBackground(null);v.setSingleLine(true);v.setHint(hint);v.setTextColor(ink);
        v.setTextSize(compact?15:16);v.setHintTextColor(muted);v.setGravity(CENTER_VERTICAL|START);
        v.setInputType(type|((type&InputType.TYPE_MASK_CLASS)==InputType.TYPE_CLASS_TEXT?InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS:0));
        v.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        v.setSaveEnabled(false);v.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        v.setImeOptions((last?EditorInfo.IME_ACTION_DONE:EditorInfo.IME_ACTION_NEXT)
            |EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        pad(v,5,0,2,0);return v;
    }
    private static LinearLayout line(LinearLayout p){
        LinearLayout row=row(p.getContext());p.addView(row,lin(M,dp(59)));return row;
    }
    private static void caption(LinearLayout row,String label){
        TextView title=text(row.getContext(),label,15,ink);pad(title,2,0,0,0);fit(title,12,15);
        row.addView(title,lin(dp(63),M));
    }
    private static void separator(LinearLayout row){
        View line=new View(row.getContext());line.setBackgroundColor(edge);
        row.addView(line,marg(1,dp(18),dp(3),0,dp(5),0));
    }
    void mode(boolean passwordMode){
        signingWithPassword=passwordMode;
        showForm(sms,!passwordMode);showForm(pass,passwordMode);
        subtitle.setText(passwordMode?"使用绑定的手机号或邮箱登录":"未注册的手机号验证后可能自动注册");
        status.setText("");reveal(false);
    }
    private static void showForm(View form,boolean shown){
        form.setVisibility(shown?VISIBLE:GONE);
        form.setImportantForAccessibility(shown?IMPORTANT_FOR_ACCESSIBILITY_AUTO:IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }
    void update(boolean working,int seconds,String unavailable){
        boolean blocked=!unavailable.isEmpty();
        if(blocked)working=true;
        for(View v:new View[]{phone,code,prefix})v.setEnabled(!working&&!signingWithPassword);
        for(View v:new View[]{user,password,eye})v.setEnabled(!working&&signingWithPassword);
        consent.setEnabled(!working);submit.setEnabled(!working);
        send.setEnabled(!working&&!signingWithPassword&&seconds==0);
        send.setText(seconds==0?"获取验证码":seconds+"s 后重发");
        send.setTextColor(send.isEnabled()?PINK:muted);
        boolean ready=signingWithPassword?user.length()>0&&password.length()>0:phone.length()>0&&code.length()>0;
        submit.setAlpha(working?.55f:ready?1:.58f);submit.setText(blocked?"暂不能登录":working?"请稍候…":"登录");
        if(blocked)message(unavailable,true);
    }
    void message(String message,boolean error){
        status.setTextColor(error?(dark?0xffff8893:0xffc43a4c):sub);status.setText(message);
    }
    void clearPrivate(){
        reveal(false);password.setText("");code.setText("");
    }
    void reveal(boolean show){
        if(show==eye.showing)return;
        int caret=password.getSelectionEnd();
        password.setTransformationMethod(show?null:PasswordTransformationMethod.getInstance());
        if(caret>=0)password.setSelection(Math.min(password.length(),caret));
        eye.mode(show);
    }
    static final class Eye extends View{
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline=new Path();
        private boolean showing;
        Eye(Context c){super(c);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setStrokeCap(Paint.Cap.ROUND);mode(false);}
        void mode(boolean visible){showing=visible;setContentDescription(visible?"隐藏密码":"显示密码");invalidate();}
        @Override public CharSequence getAccessibilityClassName(){return "android.widget.Button";}
        @Override protected void onDraw(Canvas canvas){
            float x=getWidth()/2f,y=getHeight()/2f;
            paint.setColor(showing?PINK:sub);
            outline.reset();outline.moveTo(x-dp(10),y);
            outline.quadTo(x,y-dp(13),x+dp(10),y);outline.quadTo(x,y+dp(13),x-dp(10),y);
            canvas.drawPath(outline,paint);canvas.drawCircle(x,y,dp(3),paint);
            if(!showing)canvas.drawLine(x-dp(8),y+dp(8),x+dp(8),y-dp(8),paint);
        }
    }
}
