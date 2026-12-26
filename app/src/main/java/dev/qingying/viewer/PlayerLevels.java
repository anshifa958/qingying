package dev.qingying.viewer;

import android.graphics.*;
import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;
import android.view.*;
import android.widget.FrameLayout;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The gesture starts from the current output device's media level or the activity's brightness. */
final class PlayerLevels extends FrameLayout {
    private static final int MUSIC=AudioManager.STREAM_MUSIC;
    private final MainActivity a;
    private final AudioManager audio;
    private final Glyph symbol;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float original=-2,level,previous,shown;
    private int low,high,requested;
    private boolean light,available;

    PlayerLevels(MainActivity a){
        super(a);this.a=a;audio=a.getSystemService(AudioManager.class);
        setBackground(round(0x55000000,8));setWillNotDraw(false);
        symbol=icon(a,"sound",WHITE,30);
        addView(symbol,pos(dp(34),dp(34),LEFT|CENTER_VERTICAL,dp(11),0));
        setVisibility(INVISIBLE);
    }
    void begin(boolean brightness){
        light=brightness;previous=0;available=true;
        if(light){
            float value=a.getWindow().getAttributes().screenBrightness;
            if(value<0)value=Settings.System.getInt(a.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,128)/255f;
            level=Math.max(0,Math.min(1,value));
        }else{
            if(audio==null||audio.isVolumeFixed()){available=false;return;}
            low=Build.VERSION.SDK_INT>=28?audio.getStreamMinVolume(MUSIC):0;
            high=audio.getStreamMaxVolume(MUSIC);
            if(high<=low){available=false;return;}
            requested=audio.getStreamVolume(MUSIC);
            level=(requested-low)/(float)(high-low);
        }
    }
    boolean slide(float distance){
        if(!available)return false;
        // Accumulate fractions between hardware steps. Reversing at a limit takes effect immediately.
        level=Math.max(0,Math.min(1,level+(distance-previous)*1.6f));
        previous=distance;
        if(light){
            WindowManager.LayoutParams lp=a.getWindow().getAttributes();
            if(original< -1)original=lp.screenBrightness;
            lp.screenBrightness=Math.max(.025f,level);a.getWindow().setAttributes(lp);
            shown=level;
        }else{
            int target=low+Math.round(level*(high-low));
            if(requested!=target){
                requested=target;
                try{audio.setStreamVolume(MUSIC,target,0);}
                catch(SecurityException denied){available=false;return false;}
            }
            shown=(audio.getStreamVolume(MUSIC)-low)/(float)(high-low);
        }
        symbol.style(light?"sun":shown<=0?"mute":"sound",WHITE);
        setVisibility(VISIBLE);invalidate();return true;
    }
    void restore(){
        if(original< -1)return;
        WindowManager.LayoutParams lp=a.getWindow().getAttributes();
        lp.screenBrightness=original;a.getWindow().setAttributes(lp);original=-2;
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float x=dp(72),w=getWidth()-x-dp(29),y=getHeight()*.5f,r=dp(1.25f);
        paint.setColor(0x44ffffff);c.drawRoundRect(x,y-r,x+w,y+r,r,r,paint);
        paint.setColor(PINK);c.drawRoundRect(x,y-r,x+w*shown,y+r,r,r,paint);
    }
}
