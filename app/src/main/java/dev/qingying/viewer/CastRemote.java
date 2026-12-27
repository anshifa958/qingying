package dev.qingying.viewer;

import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Two views of the same controller. Neither owns playback or initiates a second cast. */
final class CastRemote extends FrameLayout {
    interface Actions {
        void toggle();
        void seekTo(int second);
        void tracking(boolean drag);
        void jump(int by);
        void item(int by);
        boolean live();
        boolean sequence();
        boolean canStep(int by);
        boolean autoNext();
        void toggleAuto();
        void skipPart();
        void changeDevice();
        void quality();
        void expand();
        void stopCast();
        void retry();
    }
    private static final int DIM=0xffacadb0;
    private final boolean expanded;
    private final int duration;
    private final Actions actions;
    private final TextView quality,now,notice;
    private TextView remaining,mode;
    private final View change;
    private View qualityCell,previous,next,prevItem,nextItem,autoCell;
    private final Transport play;
    private final SeekBar seek;
    private boolean dragging;
    CastRemote(MainActivity a,Actions actions,String title,String device,int seconds,Dialog full){
        super(a);this.actions=actions;duration=seconds;expanded=full!=null;
        setClickable(true);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            expanded?new int[]{0xff000000,0xff202123,0xff202123,0xff0c0d0f}:new int[]{0xff000000,0xff101316,0xff101316}));
        LinearLayout top=row(a);pad(top,3,0,3,0);
        Glyph back=button(a,"next",WHITE,23,expanded?"收起投屏控制":"返回",expanded?full::dismiss:a::goBack);
        back.setScaleX(-1);top.addView(back,lin(dp(46),M));
        TextView name=label(a,expanded?title:device,expanded?14:16,WHITE);
        if(expanded)name.setGravity(START|CENTER_VERTICAL);
        top.addView(name,weight(0,M));
        top.addView(button(a,"castPower",WHITE,expanded?23:19,"结束投屏",actions::stopCast),lin(dp(46),M));
        addView(top,pos(M,dp(44),TOP,0,0));
        play=new Transport(a,expanded);
        click(play,actions::toggle);
        quality=label(a,"",15,WHITE);
        change=label(a,"换设备",14,WHITE);click(change,actions::changeDevice);
        now=label(a,"",expanded?13:11,expanded?DIM:WHITE);
        notice=multi(label(a,"",12,0xffffb1ca),2);
        notice.setVisibility(INVISIBLE);
        seek=slider(a);
        if(expanded)fullLayout(a,device);
        else compactLayout(a);
    }
    private static GradientDrawable panel(int radius){
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff26282c,0xff1e2024});
        bg.setCornerRadius(dp(radius));bg.setStroke(1,0x13ffffff);
        return bg;
    }
    private void compactLayout(MainActivity a){
        LinearLayout pill=row(a);pill.setGravity(CENTER);pill.setBackground(panel(32));pill.setElevation(dp(3));
        pill.addView(change,weight(0,M));
        split(pill);
        pill.addView(quality,weight(0,M));qualityCell=quality;click(qualityCell,actions::quality);
        split(pill);
        TextView more=label(a,"更多设置",14,WHITE);click(more,actions::expand);
        pill.addView(more,weight(0,M));
        LinearLayout body=col(a);body.setGravity(CENTER_HORIZONTAL);
        FrameLayout.LayoutParams bounds=box(M,M);
        bounds.topMargin=dp(44);bounds.bottomMargin=dp(36);
        addView(body,bounds);
        spring(body,8);
        body.addView(pill,new LinearLayout.LayoutParams(dp(288),0,46));
        body.addView(notice,new LinearLayout.LayoutParams(M,0,25));
        LinearLayout controls=row(a);controls.setGravity(CENTER);
        if(actions.sequence())controls.addView(itemButton(a,-1),weight(0,M));
        controls.addView(play,weight(0,M));
        if(actions.sequence())controls.addView(itemButton(a,1),weight(0,M));
        body.addView(controls,new LinearLayout.LayoutParams(dp(actions.sequence()?240:80),0,52));
        if(actions.live()){
            addView(now,pos(M,dp(36),BOTTOM,0,0));
            return;
        }
        LinearLayout timeline=row(a);pad(timeline,16,0,16,2);
        timeline.addView(now,lin(W,M));
        LinearLayout.LayoutParams track=weight(0,M);
        track.leftMargin=track.rightMargin=dp(10);
        timeline.addView(seek,track);
        timeline.addView(label(a,duration>0?time(duration):"--:--",11,WHITE),lin(W,M));
        addView(timeline,pos(M,dp(36),BOTTOM,0,0));
    }
    private View itemButton(Context c,int by){
        Glyph arrow=button(c,expanded?"skipNext":"skipNextSolid",WHITE,25,by<0?"上一集":"下一集",()->actions.item(by));
        if(by<0){arrow.setScaleX(-1);prevItem=arrow;}else nextItem=arrow;
        return arrow;
    }
    private static void split(LinearLayout parent){
        View divider=space(parent.getContext());divider.setBackgroundColor(0xcc060609);
        parent.addView(divider,lin(Math.max(1,dp(.7f)),dp(42)));
    }
    private static void spring(LinearLayout parent,int weight){
        parent.addView(space(parent.getContext()),new LinearLayout.LayoutParams(1,0,weight));
    }
    private View setting(LinearLayout parent,String title,TextView value){
        LinearLayout cell=col(getContext());cell.setGravity(CENTER);
        cell.addView(label(getContext(),title,14,DIM),lin(M,dp(27)));
        cell.addView(value,lin(M,dp(29)));
        parent.addView(cell,weight(0,M));
        return cell;
    }
    private void fullLayout(MainActivity a,String device){
        ScrollView sc=scroll(a);
        LinearLayout body=col(a);body.setGravity(CENTER_HORIZONTAL);pad(body,16,0,16,0);
        spring(body,26);
        body.addView(label(a,device,16,WHITE),lin(M,dp(32)));
        gap(body,12);
        change.setBackground(panel(23));change.setElevation(dp(3));
        body.addView(change,lin(dp(104),dp(38)));
        body.addView(notice,lin(M,dp(39)));
        spring(body,23);
        LinearLayout strip=row(a);strip.setBackground(panel(40));strip.setElevation(dp(4));
        mode=label(a,"",15,WHITE);remaining=label(a,"",15,WHITE);
        if(actions.sequence()){
            autoCell=setting(strip,"自动连播",mode);
            click(autoCell,actions::toggleAuto);
        }else setting(strip,"播放状态",mode);
        split(strip);
        setting(strip,actions.live()?"投屏方式":"剩余时间",remaining);split(strip);
        qualityCell=setting(strip,"清晰度",quality);click(qualityCell,actions::quality);
        body.addView(strip,lin(M,dp(78)));
        spring(body,11);
        LinearLayout bar=row(a);pad(bar,28,0,28,0);
        previous=button(a,"castPrev",WHITE,30,"快退 10 秒",()->actions.jump(-10));
        next=button(a,"castNext",WHITE,30,"快进 10 秒",()->actions.jump(10));
        if(actions.sequence()){
            pad(bar,0,0,0,0);
            bar.addView(itemButton(a,-1),weight(0,M));
        }
        if(!actions.live())bar.addView(previous,weight(0,M));
        bar.addView(play,new LinearLayout.LayoutParams(0,M,actions.sequence()?1.25f:1f));
        if(!actions.live())bar.addView(next,weight(0,M));
        if(actions.sequence())bar.addView(itemButton(a,1),weight(0,M));
        body.addView(bar,lin(M,dp(76)));
        spring(body,8);
        if(actions.live()){
            body.addView(now,lin(M,dp(32)));
        }else{
            body.addView(seek,lin(M,dp(44)));
            LinearLayout times=row(a);times.addView(now,lin(W,M));fill(times);
            times.addView(label(a,duration>0?time(duration):"--:--",13,DIM),lin(W,M));
            body.addView(times,lin(M,dp(22)));
        }
        spring(body,32);
        sc.addView(body);
        addView(sc,pos(Math.min(dp(520),a.getResources().getDisplayMetrics().widthPixels),M,TOP|CENTER_HORIZONTAL,0,dp(44)));
    }
    static Dialog full(MainActivity a){
        Dialog d=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        Window w=d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        w.setStatusBarColor(Color.BLACK);w.setNavigationBarColor(0xff0c0d0f);
        if(Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(false);
        return d;
    }
    void display(Dialog dialog){
        if(Build.VERSION.SDK_INT>=30)setOnApplyWindowInsetsListener((v,insets)->{
            Insets sys=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            setPadding(sys.left,sys.top,sys.right,sys.bottom);return insets;
        });
        Panels.show(dialog,this,M,M);
        Window window=dialog.getWindow();
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController bars=window.getInsetsController();
            if(bars!=null)bars.setSystemBarsAppearance(0,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }else window.getDecorView().setSystemUiVisibility(0);
    }
    private SeekBar slider(Context a){
        SeekBar v=new SeekBar(a);
        v.setContentDescription("投屏进度");v.setMax(Math.max(1,duration));
        int h=dp(expanded?11:2);
        GradientDrawable rail=round(0xff48494b,8),used=round(0xffff6699,8);
        rail.setSize(-1,h);used.setSize(-1,h);
        LayerDrawable line=new LayerDrawable(new Drawable[]{rail,new ClipDrawable(used,LEFT,ClipDrawable.HORIZONTAL)});
        line.setId(0,android.R.id.background);line.setId(1,android.R.id.progress);
        for(int i=0;i<2;i++){line.setLayerGravity(i,FILL_HORIZONTAL|CENTER_VERTICAL);line.setLayerHeight(i,h);}
        v.setProgressTintList(null);v.setProgressBackgroundTintList(null);v.setThumbTintList(null);
        v.setProgressDrawable(line);v.setSplitTrack(false);
        int size=dp(expanded?22:17);
        v.setThumb(new TvThumb(size));v.setThumbOffset(size/2);
        int pad=size/2+dp(expanded?4:0);v.setPadding(pad,0,pad,0);
        v.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){dragging=true;actions.tracking(true);}
            public void onStopTrackingTouch(SeekBar s){
                dragging=false;actions.tracking(false);actions.seekTo(s.getProgress());
            }
            public void onProgressChanged(SeekBar s,int n,boolean user){if(user)clock(n);}
        });
        return v;
    }
    private void clock(int at){
        now.setText(time(at));
        if(expanded)remaining.setText(duration>0?time(duration-at):"--:--");
    }
    void update(int at,boolean paused,boolean busy,String q){
        play.setContentDescription(paused?"继续播放":"暂停");play.paused=paused;play.invalidate();
        play.setEnabled(!busy);
        change.setEnabled(!busy);qualityCell.setEnabled(!busy);
        if(!q.contentEquals(quality.getText()))quality.setText(q);
        qualityCell.setContentDescription("切换清晰度，当前 "+q);
        if(prevItem!=null){
            prevItem.setEnabled(!busy&&actions.canStep(-1));nextItem.setEnabled(!busy&&actions.canStep(1));
            prevItem.setAlpha(actions.canStep(-1)?1f:.28f);nextItem.setAlpha(actions.canStep(1)?1f:.28f);
        }
        if(expanded){
            if(autoCell!=null){
                mode.setText(actions.autoNext()?"开":"关");
                autoCell.setContentDescription("投屏自动下一集，"+(actions.autoNext()?"已开启":"已关闭"));
            }else mode.setText(paused?"已暂停":"播放中");
            previous.setEnabled(!busy&&at>0);
            next.setEnabled(!busy&&at+1<duration);
        }
        if(actions.live()){
            now.setText(paused?"直播已暂停":"直播中");
            if(expanded)remaining.setText("手机转发");
            return;
        }
        seek.setEnabled(!busy&&duration>1);
        if(!dragging){seek.setProgress(at);clock(at);}
    }
    void skip(String name){
        notice.setText("跳过"+name+"  ›");notice.setVisibility(VISIBLE);
        click(notice,actions::skipPart);
    }
    void message(String text,boolean retry){
        notice.setText(text);notice.setVisibility(text.isEmpty()?INVISIBLE:VISIBLE);
        notice.setOnClickListener(retry?v->actions.retry():null);notice.setClickable(retry);
    }
    private static final class Transport extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final boolean large;
        boolean paused;
        Transport(Context a,boolean large){super(a);this.large=large;paint.setColor(WHITE);}
        @Override protected void onDraw(Canvas c){
            c.save();c.translate(getWidth()/2f,getHeight()/2f);
            float factor=dp(large?36:23)/36f;c.scale(factor,factor);
            if(paused){
                paint.setStyle(Paint.Style.FILL_AND_STROKE);paint.setStrokeWidth(3);paint.setStrokeJoin(Paint.Join.ROUND);
                Path triangle=new Path();triangle.moveTo(-10,-15);triangle.lineTo(15,0);triangle.lineTo(-10,15);triangle.close();
                c.drawPath(triangle,paint);
            }else{
                paint.setStyle(Paint.Style.FILL);
                c.drawRoundRect(-14,-18,-6,18,4,4,paint);c.drawRoundRect(6,-18,14,18,4,4,paint);
            }
            c.restore();
        }
    }
    private static final class TvThumb extends Drawable {
        final int size;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        TvThumb(int size){this.size=size;}
        @Override public int getIntrinsicWidth(){return size;}
        @Override public int getIntrinsicHeight(){return size;}
        @Override public void draw(Canvas c){
            c.save();c.translate(getBounds().left,getBounds().top);c.scale(size/24f,size/24f);
            paint.setColor(0xff18191e);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(2);
            c.drawLine(7,2,10,6,paint);c.drawLine(17,2,14,6,paint);
            c.drawRoundRect(1,4,23,23,4,4,paint);
            paint.setColor(WHITE);c.drawRoundRect(3,6,21,21,3,3,paint);
            paint.setColor(0xff202123);c.drawLine(8,11,8,16,paint);c.drawLine(16,11,16,16,paint);
            c.restore();
        }
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
    }
}
