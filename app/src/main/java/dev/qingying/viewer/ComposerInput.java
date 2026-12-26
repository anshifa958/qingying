package dev.qingying.viewer;

import android.app.Dialog;
import android.os.Build;
import android.text.InputFilter;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Editor shared by comment sheets and the single-line video / live chat bar. */
final class ComposerInput extends EditText {
    private final Dialog dialog;
    private final boolean wide;
    private boolean requested,hadKeyboard,closing;
    private final Runnable finish=this::dismiss;

    ComposerInput(MainActivity a,Dialog dialog,boolean singleLine){
        super(a);this.dialog=dialog;wide=Panels.landscapePlayer(a);
        setTextColor(ink);setHintTextColor(muted);
        if(singleLine)setSingleLine(true);
        setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_FULLSCREEN
                |(singleLine?EditorInfo.IME_ACTION_SEND:EditorInfo.IME_ACTION_NONE));
        setFilters(new InputFilter[]{new InputFilter.LengthFilter(singleLine?100:1000)});
    }
    LinearLayout danmakuBar(MainActivity a,String timestamp,View send){
        dialog.getWindow().setDimAmount(0);
        LinearLayout bar=row(a);bar.setMinimumHeight(dp(42));bar.setBackgroundColor(wide?0xff0d0d0d:paper);
        int side=wide?46:0;
        pad(bar,side,0,side,0);
        if(timestamp!=null){
            TextView clock=label(a,timestamp,12,wide?0xffc9ccd0:sub);
            clock.setContentDescription("弹幕发送时间 "+timestamp);
            bar.addView(clock,lin(dp(timestamp.length()>5?70:52),dp(42)));
        }else pad(bar,side+12,0,side,0);
        setTextSize(13);setGravity(START|CENTER_VERTICAL);setIncludeFontPadding(false);
        setBackground(round(pale,15));pad(this,12,0,12,0);
        bar.addView(this,weight(0,dp(30)));
        bar.addView(send,marg(W,dp(32),dp(8),0,dp(10),0));
        setOnEditorActionListener((v,action,event)->{
            if(action!=EditorInfo.IME_ACTION_SEND)return false;
            if(send.isEnabled())send.performClick();
            return true;
        });
        return bar;
    }
    void open(View body){
        Window window=dialog.getWindow();
        if(Build.VERSION.SDK_INT<30){
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    |WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            Panels.show(dialog,body,M,W);
            keyboard(this,true);return;
        }
        // The IME drives the only transition. A second floating-window slide would
        // move the editor to the bottom of the player before its exit starts.
        FrameLayout layer=new FrameLayout(getContext());
        layer.setBackgroundColor((int)(window.getAttributes().dimAmount*255)<<24);
        window.setDimAmount(0);
        body.setClickable(true);layer.addView(body,pos(M,W,BOTTOM,0,0));
        click(layer,this::close);
        layer.setAlpha(0);
        new KeyboardMotion(layer,body);
        Panels.show(dialog,layer,M,M);
        requestFocus();
        // Physical and floating keyboards may leave the bottom inset at zero.
        layer.postDelayed(()->{if(!hadKeyboard&&!closing)layer.setAlpha(1);},300);
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        // Show once the dialog owns input so its first frame participates in the IME animation.
        if(Build.VERSION.SDK_INT<30||!focused||closing||requested)return;
        requested=true;
        WindowInsetsController controller=getWindowInsetsController();
        if(controller==null){keyboard(this,true);return;}
        if(wide)controller.hide(WindowInsets.Type.statusBars());
        controller.show(WindowInsets.Type.ime());
    }
    @Override public boolean onKeyPreIme(int code,KeyEvent event){
        if(code!=KeyEvent.KEYCODE_BACK)return super.onKeyPreIme(code,event);
        if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled())close();
        return true;
    }
    boolean closing(){return closing;}
    void close(){
        if(closing)return;
        closing=true;
        if(!hadKeyboard){dismiss();return;}
        keyboard(this,false);
        postDelayed(finish,420);
    }
    private void dismiss(){
        if(dialog.isShowing())dialog.dismiss();
    }
    @Override protected void onDetachedFromWindow(){
        removeCallbacks(finish);
        super.onDetachedFromWindow();
    }
    @android.annotation.TargetApi(30)
    private final class KeyboardMotion extends WindowInsetsAnimation.Callback {
        private final View layer,body;
        private WindowInsetsAnimation motion;
        private int height;
        KeyboardMotion(View layer,View body){
            super(DISPATCH_MODE_STOP);this.layer=layer;this.body=body;
            layer.setWindowInsetsAnimationCallback(this);
            layer.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.displayCutout()|WindowInsets.Type.navigationBars());
                v.setPadding(safe.left,0,safe.right,0);
                if(motion==null)settle(insets);
                return insets;
            });
        }
        @Override public void onPrepare(WindowInsetsAnimation animation){
            if((animation.getTypeMask()&WindowInsets.Type.ime())!=0)motion=animation;
        }
        @Override public WindowInsetsAnimation.Bounds onStart(WindowInsetsAnimation animation,WindowInsetsAnimation.Bounds bounds){
            if(animation==motion)height=bounds.getUpperBound().bottom;
            return bounds;
        }
        @Override public WindowInsets onProgress(WindowInsets insets,java.util.List<WindowInsetsAnimation> running){
            if(motion!=null){
                int bottom=insets.getInsets(WindowInsets.Type.ime()).bottom;
                body.setTranslationY(-bottom);
                if(height>0)layer.setAlpha(Math.min(1,bottom/(height*.72f)));
            }
            return insets;
        }
        @Override public void onEnd(WindowInsetsAnimation animation){
            if(animation!=motion)return;
            motion=null;settle(layer.getRootWindowInsets());
        }
        private void settle(WindowInsets insets){
            if(insets==null)return;
            boolean visible=insets.isVisible(WindowInsets.Type.ime());
            if(!visible&&hadKeyboard&&(closing||isEnabled()&&hasWindowFocus())){
                closing=true;layer.setAlpha(0);post(finish);return;
            }
            int inset=insets.getInsets(WindowInsets.Type.ime()|WindowInsets.Type.navigationBars()).bottom;
            body.setTranslationY(-inset);
            if(visible)hadKeyboard=true;
            if(hadKeyboard)layer.setAlpha(1);
        }
    }
}
