package dev.qingying.viewer;

import android.content.res.Configuration;
import android.graphics.Color;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Display preferences are device-wide. Never send orders, coin requests or theme changes to the account. */
final class AppearancePage extends Page {
    static final String NIGHT="深色模式";
    static final String FOLLOW="followSystemDark",MANUAL="night",PALETTE="themeColor";
    // Keep the eight stored indices stable. Screens use a softer tint, controls use the accent.
    private static final int[] ACCENTS={0xfff65d90,0xffc93b69,0xff4e5868,0xffe36247,0xffb67614,0xff178c76,0xff3a7cda,0xff8560cf};
    private static final int[] ON_DARK={0xffff89ae,0xffff729a,0xffbdc6d4,0xffff957b,0xffffc55f,0xff5cd5b1,0xff78b5ff,0xffbb9bff};
    final ScrollView scroll;
    private final LinearLayout rows;

    static int chosen(Library lib){
        int n=lib.number(PALETTE);return n<0||n>=ACCENTS.length?0:n;
    }
    static boolean resolve(boolean follow,boolean night,int system){
        return follow?(system&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES:night;
    }
    static boolean night(MainActivity app){
        return resolve(app.lib.yes(FOLLOW),app.lib.yes(MANUAL),app.getResources().getConfiguration().uiMode);
    }
    static int accent(int i,boolean dark){return (dark?ON_DARK:ACCENTS)[i];}
    static int blend(int base,int color,float amount){
        return Color.rgb(Math.round(Color.red(base)*(1-amount)+Color.red(color)*amount),
            Math.round(Color.green(base)*(1-amount)+Color.green(color)*amount),
            Math.round(Color.blue(base)*(1-amount)+Color.blue(color)*amount));
    }
    // White text on pale gold or a night accent quickly becomes illegible.
    static int filled(int i){
        int color=ACCENTS[i];
        for(int n=0;n<12&&Color.luminance(color)>.182f;n++)color=blend(color,Color.BLACK,.055f);
        return color;
    }
    static void toggle(MainActivity app){
        if(app.lib.yes(FOLLOW)){
            new android.app.AlertDialog.Builder(app).setTitle("正在跟随系统")
                .setMessage("关闭跟随系统，并切换到"+(dark?"浅色":"深色")+"模式？")
                .setPositiveButton("切换",(d,w)->manual(app,!dark)).setNegativeButton("取消",null).show();
        }else manual(app,!dark);
    }
    static void manual(MainActivity app,boolean on){
        app.lib.p.edit().putBoolean(FOLLOW,false).putBoolean(MANUAL,on).apply();app.refreshTheme();
    }
    AppearancePage(MainActivity app){
        super(app);
        LinearLayout body=col(a);addView(body,box(M,M));body.setBackgroundColor(back);
        body.addView(bar(a,NIGHT,a::pop),lin(M,dp(52)));
        scroll=scroll(a);rows=col(a);
        FrameLayout center=new FrameLayout(a);
        int width=app.getResources().getConfiguration().screenWidthDp;
        center.addView(rows,pos(width>600?dp(560):M,W,TOP|CENTER_HORIZONTAL,0,0));
        scroll.addView(center);body.addView(scroll,weight(M,0));
        pad(rows,16,16,16,24);
        render();
    }
    private LinearLayout section(){
        LinearLayout group=col(a);group.setBackground(round(surface,16));cut(group,16);
        rows.addView(group,lin(M,W));return group;
    }
    private void modeSwitch(LinearLayout group,String name,String note,boolean enabled,boolean checked,Runnable action){
        LinearLayout line=row(a);pad(line,17,0,12,0);
        LinearLayout words=col(a);words.setGravity(CENTER_VERTICAL);
        words.addView(text(a,name,15.5f,enabled?ink:sub),lin(M,dp(23)));
        if(!note.isEmpty())words.addView(text(a,note,13,sub),lin(M,dp(21)));
        line.addView(words,weight(0,M));
        Switch sw=new Switch(a);sw.setChecked(checked);sw.setEnabled(enabled);sw.setFocusable(false);sw.setClickable(false);
        sw.setContentDescription(name);styleSwitch(sw);line.addView(sw,lin(W,M));line.setEnabled(enabled);
        if(enabled)click(line,action);else line.setAlpha(.55f);
        group.addView(line,lin(M,dp(note.isEmpty()?56:70)));
    }
    private void render(){
        rows.removeAllViews();
        boolean follow=lib.yes(FOLLOW);
        LinearLayout settings=section();
        modeSwitch(settings,"深色跟随系统","随系统外观自动切换",true,follow,()->{
            lib.p.edit().putBoolean(FOLLOW,!follow).putBoolean(MANUAL,dark).apply();
            if(dark!=night(a))a.refreshTheme();else render();
        });
        divider(settings,16);modeSwitch(settings,NIGHT,"",!follow,dark,()->manual(a,!dark));
    }
}
