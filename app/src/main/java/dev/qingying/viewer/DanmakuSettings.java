package dev.qingying.viewer;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.DanmakuRules.*;

/** The settings page and the player edit the same local preferences. */
final class DanmakuSettings {
    static final String[] RATES={"很慢","较慢","适中","较快","很快"};
    private static final String[] PRIORITY={"基础","精选","超级"};
    private static final String[] TIPS={"展示更多弹幕","优先展示精选弹幕","展示少量精选弹幕"};
    static int priority(Library lib){return clamp(lib.number("dmPriority"),0,2);}
    static final String[] REGIONS={"1/4屏","半屏","3/4屏","不重叠","无限"};
    private static final String[] TYPES={"重复","顶部","滚动","底部","彩色","高级"};
    static int rate(Library lib){return clamp(lib.number("dmRate5"),0,4);}
    static int region(Library lib){return clamp(lib.number("dmArea"),0,4);}
    static int font(Library lib){return clamp(lib.number("dmFont"),MIN_SIZE,MAX_SIZE);}
    static int opacity(Library lib){return clamp(lib.number("dmOpacity"),MIN_ALPHA,MAX_ALPHA);}
    static DanmakuRules rules(Library lib){
        return new DanmakuRules(lib.number("dmBlockTypes"),lib.yes("dmFold"),
            lib.yes("dmBlockEnabled")?lib.setting("dmTerms"):"");
    }
    private final NativePlayer p;
    private final MainActivity a;
    private final Library lib;
    private final boolean side;
    private final int fg,secondary;
    private final LinearLayout controls;

    DanmakuSettings(NativePlayer player){this(player.a,player,player.lib);}
    private DanmakuSettings(MainActivity app,NativePlayer player,Library settings){
        p=player;a=app;lib=settings;side=p!=null&&Panels.landscapePlayer(a);
        fg=side?WHITE:ink;secondary=side?0xffc6c8d0:sub;
        controls=col(a);pad(controls,14,2,14,12);
    }
    static View preferences(MainActivity a){return preferences(a,a.lib);}
    static View preferences(MainActivity a,Library lib){
        DanmakuSettings settings=new DanmakuSettings(a,null,lib);
        settings.controls.setBackgroundColor(surface);
        settings.populate();return settings.controls;
    }
    Dialog show(){
        Dialog dialog=Panels.dialog(a,!side);
        boolean nested=dialog instanceof Panels.PlayerDialog;
        LinearLayout body=side?col(a):Panels.sheet(a);
        if(side)body.setBackgroundColor(0xe609090c);
        LinearLayout top=row(a);pad(top,nested?2:15,0,4,0);
        if(nested)top.addView(button(a,"back",fg,19,"返回",dialog::dismiss),lin(dp(44),M));
        top.addView(strong(text(a,"弹幕设置",16,fg)),weight(0,M));
        if(!nested)top.addView(button(a,"close",fg,18,"关闭",dialog::dismiss),lin(dp(44),M));
        body.addView(top,lin(M,dp(45)));
        populate();
        ScrollView scroll=scroll(a);scroll.addView(controls);
        DisplayMetrics metrics=a.getResources().getDisplayMetrics();
        if(side){
            body.addView(scroll,weight(M,0));
            Panels.side(a,dialog,body,Math.min(dp(350),Math.round(metrics.widthPixels*.72f)),.05f);
        }else{
            int height=Math.min(dp(498),Math.max(dp(190),p.owner.sheetHeight()-dp(66)));
            body.addView(scroll,lin(M,height));
            Panels.show(dialog,body,Math.min(dp(520),metrics.widthPixels),W);
        }
        return dialog;
    }
    private void populate(){
        if(p!=null)toggle("显示弹幕","",p.comments,p::toggleDanmaku);
        if(p==null||!p.live){
            section("弹幕优选");
            slider("优选模式","dmPriority",priority(lib),0,2,PRIORITY);
        }
        section("画面防挡");
        toggle("折叠计数","重复弹幕合并到顶部并显示次数",lib.yes("dmFold"),()->change("dmFold"));
        section("按类型屏蔽");types();
        section("弹幕设置");
        slider("不透明度","dmOpacity",opacity(lib),MIN_ALPHA,MAX_ALPHA,null);
        slider("显示区域","dmArea",region(lib),0,4,REGIONS);
        slider("字体大小","dmFont",font(lib),MIN_SIZE,MAX_SIZE,null);
        slider("弹幕速度","dmRate5",rate(lib),0,4,RATES);
        section("屏蔽词");
        toggle("启用屏蔽词","",lib.yes("dmBlockEnabled"),()->change("dmBlockEnabled"));
        LinearLayout manage=row(a);
        manage.addView(text(a,"管理屏蔽词",14,fg),weight(0,M));
        TextView count=label(a,wordCount(),13,secondary);
        manage.addView(count,lin(W,M));manage.addView(icon(a,"next",secondary,15),lin(dp(22),M));
        click(manage,()->words(count));controls.addView(manage,lin(M,dp(43)));
        section("其他");
        toggle("彩色弹幕","",lib.yes("colorDm"),()->change("colorDm"));
        if(p!=null&&p.live)toggle("弹幕显示昵称","",lib.yes("liveDmName"),()->change("liveDmName"));
        else toggle("避免遮挡字幕","",lib.yes("protectCaption"),()->change("protectCaption"));
    }
    private void section(String name){
        View split=space(a);split.setBackgroundColor(side?0x22ffffff:edge);
        controls.addView(split,lin(M,1));
        controls.addView(text(a,name,13,secondary),lin(M,dp(35)));
    }
    private void refresh(){if(p!=null)p.barrage.rulesChanged();}
    private void change(String key){lib.option(key,!lib.yes(key));refresh();}
    private void toggle(String name,String note,boolean enabled,Runnable change){
        LinearLayout line=row(a);LinearLayout labels=col(a);labels.setGravity(CENTER_VERTICAL);
        labels.addView(text(a,name,14,fg),lin(M,dp(22)));
        if(!note.isEmpty())labels.addView(text(a,note,11,secondary),lin(M,dp(19)));
        line.addView(labels,weight(0,M));
        Switch sw=new Switch(a);sw.setChecked(enabled);styleSwitch(sw);sw.setContentDescription(name);
        sw.setOnCheckedChangeListener((v,b)->change.run());
        line.addView(sw,lin(W,M));click(line,sw::toggle);controls.addView(line,lin(M,dp(note.isEmpty()?43:51)));
    }
    private String wordCount(){return count(lib.setting("dmTerms"))+" 个";}
    private void words(TextView summary){
        EditText field=new EditText(a);field.setHint("每行一个词，删除整行即可取消屏蔽");
        field.setText(lib.setting("dmTerms"));field.setTextSize(15);field.setMinLines(3);
        field.setMaxLines(7);field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        field.setGravity(Gravity.TOP|START);field.setContentDescription("本机屏蔽词");
        LinearLayout wrap=col(a);pad(wrap,20,8,20,0);wrap.addView(field,lin(M,W));
        new AlertDialog.Builder(a).setTitle("管理屏蔽词").setMessage("每行一个，包含该词的弹幕将隐藏。仅保存在本机。")
            .setView(wrap).setNegativeButton("取消",null).setPositiveButton("保存",(d,i)->{
                lib.p.edit().putString("dmTerms",terms(field.getText().toString())).apply();
                summary.setText(wordCount());refresh();
            }).show();
    }
    private void types(){
        LinearLayout strip=row(a);
        for(int i=0;i<TYPES.length;i++){
            int type=i,bit=1<<i;
            LinearLayout item=col(a);item.setGravity(CENTER);
            TextView title=label(a,TYPES[i],11,fg);
            View glyph=new View(a){
                final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas c){
                    c.save();c.scale(getWidth()/28f,getHeight()/28f);
                    pen.setColor(title.getCurrentTextColor());pen.setStrokeWidth(1.6f);
                    pen.setStrokeCap(Paint.Cap.ROUND);pen.setStyle(Paint.Style.STROKE);
                    c.drawRoundRect(3,4,25,23,5,5,pen);
                    if(type==4){
                        c.drawCircle(14,13,6,pen);pen.setStrokeWidth(2.5f);
                        c.drawPoint(11,13,pen);c.drawPoint(14,10,pen);c.drawPoint(17,13,pen);
                    }else{
                        int y=type==3?18:9;
                        c.drawLine(8,y,19,y,pen);
                        if(type==0||type==2||type==5)c.drawLine(8,14,type==2?14:18,14,pen);
                        if(type==0)c.drawLine(8,18,15,18,pen);
                        if(type==5)c.drawLine(10,7,10,11,pen);
                    }
                    if(item.isSelected()){
                        pen.setStyle(Paint.Style.FILL);pen.setColor(side?0xff101013:surface);c.drawCircle(21,20,7,pen);
                        pen.setStyle(Paint.Style.STROKE);pen.setColor(PINK);pen.setStrokeWidth(1.6f);
                        c.drawCircle(21,20,5.3f,pen);c.drawLine(17.5f,16.5f,24.5f,23.5f,pen);
                    }
                    c.restore();
                }
            };
            item.addView(glyph,lin(dp(27),dp(27)));item.addView(title,lin(M,dp(21)));
            Runnable update=()->{
                boolean blocked=(lib.number("dmBlockTypes")&bit)!=0;
                item.setSelected(blocked);item.setContentDescription((blocked?"已屏蔽":"屏蔽")+TYPES[type]+"弹幕");
                title.setTextColor(blocked?PINK:fg);glyph.invalidate();
            };
            update.run();click(item,()->{
                lib.p.edit().putInt("dmBlockTypes",lib.number("dmBlockTypes")^bit).apply();
                update.run();refresh();
            });
            strip.addView(item,weight(0,M));
        }
        controls.addView(strip,lin(M,dp(60)));
    }
    private void slider(String title,String key,int current,int min,int max,String[] labels){
        LinearLayout line=row(a);line.addView(text(a,title,13,fg),lin(dp(58),M));
        FrameLayout zone=new FrameLayout(a);
        TextView value=label(a,"",12,fg);
        TextView tip=labels==PRIORITY?text(a,"",11,secondary):null;
        SeekBar bar=new SeekBar(a);bar.setMin(min);bar.setMax(max);bar.setProgress(current);
        bar.setKeyProgressIncrement(1);bar.setTag(key);
        pad(bar,17,0,17,0);bar.setSplitTrack(false);
        bar.setProgressTintList(ColorStateList.valueOf(PINK));
        bar.setThumbTintList(ColorStateList.valueOf(PINK));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(side?0x66ffffff:edge));
        if(labels!=null){
            GradientDrawable tick=round(secondary,1);tick.setSize(dp(1.5f),dp(6));bar.setTickMark(tick);
            LinearLayout marks=row(a);
            for(int i=0;i<labels.length;i++){
                String caption=labels==RATES?new String[]{"慢","","适中","","快"}[i]:labels[i];
                TextView mark=label(a,caption,10,secondary);
                mark.setAutoSizeTextTypeUniformWithConfiguration(8,10,1,TypedValue.COMPLEX_UNIT_SP);
                mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                marks.addView(mark,lin(dp(34),M));if(i<labels.length-1)fill(marks);
            }
            zone.addView(marks,pos(M,dp(17),Gravity.BOTTOM,0,0));
        }
        zone.addView(bar,box(M,dp(labels==null?43:35)));
        line.addView(zone,weight(0,M));line.addView(value,lin(dp(42),M));
        Runnable display=()->{
            int n=bar.getProgress();String name=labels==null?n+"%":labels[n];
            value.setText(name);bar.setContentDescription(title+"，"+name);
            if(tip!=null)tip.setText(name+" · "+TIPS[n]);
        };
        display.run();
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar v){}
            public void onStopTrackingTouch(SeekBar v){}
            public void onProgressChanged(SeekBar v,int n,boolean user){
                lib.p.edit().putInt(key,n).apply();display.run();
                if(p==null)return;
                if(key.equals("dmPriority"))refresh();
                else if(key.equals("dmRate5"))p.barrage.speedChanged();
                else if(key.equals("dmOpacity"))p.barrage.invalidate();
                else p.barrage.relayout();
            }
        });
        controls.addView(line,lin(M,dp(labels==null?43:51)));
        if(tip!=null)controls.addView(tip,lin(M,dp(26)));
    }
}
