package dev.qingying.viewer;

import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Native transport controls and touch arbitration. Screen brightness is scoped to this window. */
final class PlayerChrome extends FrameLayout {
    final NativePlayer p;
    final MainActivity a;
    final LinearLayout top,lower,buttons,shortcuts,progressRow;
    private final LinearLayout chapterLink;
    private final TextView chapterName;
    private final TextClock systemClock;
    final Glyph back,home,pip,more,toggle,expand,next,lock,dm,dmSettings,listen,cast,liveRefresh;
    final TextView title,clock,toast,quality,speed,episodes,live,composer,skipButton;
    final SeekBar slider;
    final SeekPreview storyboard;
    private final View seekShade;
    final ProgressBar trace;
    private final Paint markPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private EpisodeSkips marks=EpisodeSkips.NONE;
    private Chapters chapters=Chapters.NONE;
    private long[] nodes=Chapters.NONE.starts;
    private long timelineMs;
    final GestureDetector detector;
    boolean showing=true,scrubbing;
    private int layoutWidth,safeL,safeT,safeR,safeB;
    private boolean twoRows;
    private static final int IGNORE_DRAG=-1, SEEK=1, BRIGHTNESS=2, VOLUME=3;
    private int drag;
    private long at,preview;
    private final PlayerLevels levels;
    private final LinearLayout fast;
    private final int slop;
    private float downX,downY;
    private boolean cancelledTap,cancelledSlider;
    private final Runnable hold=this::startHold;
    private final Runnable clear=this::clearNote;
    private void clearNote(){toast.setVisibility(GONE);}
    PlayerChrome(NativePlayer player){
        super(player.a);p=player;a=p.a;setClickable(true);setFocusable(true);
        top=row(a);pad(top,3,0,0,0);
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x7c000000,0x00000000}));
        back=button(a,"back",WHITE,22,"返回",a::goBack);top.addView(back,lin(dp(45),M));
        home=button(a,"home",WHITE,21,"返回首页",()->{if(p.full)p.fullscreen(false);a.home();});top.addView(home,lin(dp(41),M));
        title=text(a,"",14,WHITE);pad(title,4,0,5,0);title.setShadowLayer(3,0,1,0xb0000000);top.addView(title,weight(0,M));
        systemClock=new TextClock(a);
        styleText(systemClock,13,WHITE);pad(systemClock,4,0,6,0);
        systemClock.setShadowLayer(3,0,1,0xb0000000);
        systemClock.setVisibility(GONE);
        top.addView(systemClock,lin(W,M));
        listen=button(a,"headset",WHITE,19,"后台听视频",()->p.backgroundEnabled(!p.backgroundEnabled()));
        top.addView(listen,lin(dp(41),M));
        cast=button(a,"castTV",WHITE,22,"投屏",p.casting::show);
        top.addView(cast,lin(dp(41),M));
        pip=button(a,"pip",WHITE,21,"画中画",p::pip);top.addView(pip,lin(dp(40),M));
        more=button(a,"more",WHITE,22,"播放选项",p::more);top.addView(more,lin(dp(41),M));
        addView(top,pos(M,dp(55),TOP,0,0));
        seekShade=new View(a);
        seekShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x85000000,0}));
        seekShade.setVisibility(GONE);addView(seekShade,pos(M,dp(108),TOP,0,0));
        lower=col(a);lower.setGravity(BOTTOM);
        lower.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0,0xa3000000}));
        chapterLink=row(a);chapterLink.setVisibility(GONE);
        chapterName=text(a,"",12.25f,WHITE);chapterName.setShadowLayer(dp(1.7f),0,1,0xe6000000);
        chapterLink.addView(chapterName,lin(W,M));
        chapterLink.addView(icon(a,"next",WHITE,13),lin(dp(18),M));
        click(chapterLink,this::chooseChapter);
        lower.addView(chapterLink,lin(W,dp(26)));
        buttons=row(a);pad(buttons,2,0,2,0);
        toggle=button(a,"play",WHITE,19,"播放",p::toggle);buttons.addView(toggle,lin(dp(42),M));
        next=button(a,"skipNextSolid",WHITE,19,"下一集",()->p.owner.step(1));buttons.addView(next,lin(dp(41),M));
        slider=new SeekBar(a){
            @Override public boolean onTouchEvent(MotionEvent event){
                cancelledSlider=event.getActionMasked()==MotionEvent.ACTION_CANCEL;
                return super.onTouchEvent(event);
            }
            @Override protected synchronized void onDraw(Canvas canvas){
                float start=getPaddingLeft(),width=getWidth()-start-getPaddingRight();
                float center=(getHeight()+getPaddingTop()-getPaddingBottom())*.5f;
                float half=dp(seeking()?4:2)*.5f;
                markPaint.setColor(0x4dffffff);
                canvas.drawRect(start,center-half,start+width,center+half,markPaint);
                markPaint.setColor(0x70ffffff);
                canvas.drawRect(start,center-half,start+width*getSecondaryProgress()/getMax(),center+half,markPaint);
                markPaint.setColor(PINK);
                canvas.drawRect(start,center-half,start+width*getProgress()/getMax(),center+half,markPaint);
                super.onDraw(canvas);drawMarks(canvas,this,true);
            }
        };
        slider.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        slider.setMax(10000);slider.setSplitTrack(false);slider.setKeyProgressIncrement(200);
        slider.setBackground(null);slider.setProgressDrawable(new ColorDrawable(CLEAR));slider.setThumb(new Handle());
        slider.setThumbTintList(null);slider.setContentDescription("播放进度");pad(slider,9,0,9,0);
        buttons.addView(slider,weight(0,M));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar seek,int value,boolean user){
                if(!user||p.duration()<=0)return;
                preview=Math.round(durationMs()*(double)value/seek.getMax());
                if(scrubbing)seekHint();else p.seek(preview);
            }
            public void onStartTrackingTouch(SeekBar v){
                scrubbing=true;preview=p.engine.getCurrentPosition();
                seekHint();
            }
            public void onStopTrackingTouch(SeekBar v){
                if(scrubbing)finishSeek(!cancelledSlider);
            }
        });
        clock=label(a,"00:00/00:00",10,WHITE);pad(clock,3,0,5,0);clock.setShadowLayer(2,0,1,0x99000000);buttons.addView(clock,lin(W,M));
        click(clock,this::chooseChapter);clock.setClickable(false);
        liveRefresh=button(a,"refresh",WHITE,20,"刷新直播间",p::refreshLive);
        buttons.addView(liveRefresh,lin(dp(42),M));
        live=text(a,"直播中",12,WHITE);pad(live,8,0,6,0);buttons.addView(live,weight(0,M));
        click(live,()->{if(p.live&&p.owner.livePanel!=null)p.owner.livePanel.compose();});
        shortcuts=row(a);shortcuts.setGravity(CENTER);
        dm=button(a,"dm",WHITE,20,"切换弹幕",p::toggleDanmaku);shortcuts.addView(dm,lin(dp(41),M));
        dm.setOnLongClickListener(v->{p.barrage.settings(p);return true;});
        dmSettings=button(a,"settings",WHITE,18,"弹幕设置",()->p.barrage.settings(p));shortcuts.addView(dmSettings,lin(dp(41),M));
        composer=label(a,"发个友善的弹幕见证当下",13,0xff484c53);composer.setSingleLine(true);
        composer.setEllipsize(android.text.TextUtils.TruncateAt.END);composer.setGravity(CENTER_VERTICAL|LEFT);
        composer.setBackground(round(0xccffffff,15));pad(composer,12,0,12,0);
        composer.setContentDescription("发送弹幕");click(composer,()->{
            if(p.live){if(p.owner.livePanel!=null)p.owner.livePanel.compose();}
            else Interactions.danmaku(p.owner);
        });shortcuts.addView(composer,weight(0,dp(30)));
        episodes=action("选集",p.owner::listMenu);shortcuts.addView(episodes,lin(W,M));
        speed=action("倍速",p::speed);shortcuts.addView(speed,lin(W,M));
        quality=action("画质",p::quality);shortcuts.addView(quality,lin(W,M));
        buttons.addView(shortcuts,lin(W,M));
        expand=button(a,"expand",WHITE,19,"全屏",()->p.fullscreen(!p.full));buttons.addView(expand,lin(dp(43),M));
        progressRow=col(a);progressRow.setGravity(BOTTOM|LEFT);progressRow.setVisibility(GONE);
        lower.addView(buttons,lin(M,dp(44)));addView(lower,pos(M,dp(60),BOTTOM,0,0));
        trace=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal){
            @Override protected synchronized void onDraw(Canvas canvas){
                super.onDraw(canvas);drawMarks(canvas,this,false);
            }
        };
        trace.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        trace.setMax(10000);trace.setProgressDrawable(new android.graphics.drawable.ClipDrawable(new ColorDrawable(PINK),LEFT,ClipDrawable.HORIZONTAL));
        trace.setBackgroundColor(0x3affffff);trace.setVisibility(GONE);addView(trace,pos(M,Math.max(2,dp(1.3f)),BOTTOM,0,0));
        lock=button(a,"unlock",WHITE,20,"锁定屏幕",()->{
            p.locked=!p.locked;show(true);refresh();if(p.locked)notice("已锁定屏幕",1000);p.showForMoment();
        });
        lock.setBackground(round(0x6e000000,22));cut(lock,22);addView(lock,pos(dp(40),dp(40),LEFT|CENTER_VERTICAL,dp(16),0));
        toast=multi(label(a,"",13,WHITE),2);toast.setVisibility(GONE);toast.setBackground(round(0xb3000000,6));pad(toast,12,7,12,7);
        addView(toast,pos(W,W,CENTER,0,0));
        storyboard=new SeekPreview(p);addView(storyboard,pos(W,W,CENTER,0,0));
        levels=new PlayerLevels(a);addView(levels,pos(dp(188),dp(56),CENTER,0,0));
        fast=row(a);fast.setBackground(round(0x66000000,16));pad(fast,11,0,11,0);
        fast.addView(new FastArrows(a),lin(dp(40),M));
        fast.addView(label(a,"倍速播放中",12.5f,WHITE),lin(W,M));
        fast.setVisibility(INVISIBLE);addView(fast,pos(W,dp(30),TOP|CENTER_HORIZONTAL,0,0));
        skipButton=label(a,"",13,WHITE);pad(skipButton,13,0,13,0);
        skipButton.setBackground(round(0xb3232328,19));skipButton.setVisibility(GONE);
        addView(skipButton,pos(W,dp(37),BOTTOM|RIGHT,dp(14),0));
        slop=ViewConfiguration.get(a).getScaledTouchSlop();
        detector=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){
                drag=0;at=p.engine.getCurrentPosition();return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e){
                if(p.owner.current()&&isShown()&&!p.inPip)performClick();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){removeCallbacks(hold);if(!p.locked){p.toggle();show(true);}return true;}
            @Override public boolean onScroll(MotionEvent first,MotionEvent e,float x,float y){
                if(first==null||p.locked||p.held||!p.preparedForTouch()||!p.lib.yes("playerGestures"))return false;
                float dx=e.getX()-first.getX(),dy=first.getY()-e.getY();
                if(drag==0){
                    if(Math.max(Math.abs(dx),Math.abs(dy))<dp(11))return false;
                    if(Math.abs(dx)>Math.abs(dy)){
                        if(p.live||durationMs()<=0)return false;
                        drag=SEEK;
                    }else{
                        drag=verticalDrag(first.getX(),first.getY());
                        if(drag!=IGNORE_DRAG){clearNote();levels.begin(drag==BRIGHTNESS);}
                    }
                }
                // Keep an ignored vertical swipe ignored even if it drifts sideways.
                if(drag==IGNORE_DRAG)return true;
                if(drag==SEEK){
                    preview=Timeline.swipe(at,durationMs(),dx/Math.max(1,getWidth()));
                    seekHint();
                }else if(!levels.slide(dy/Math.max(1,getHeight()))){
                    levels.setVisibility(INVISIBLE);notice("系统暂不允许调节媒体音量",900);
                }
                return true;
            }
        });
        detector.setIsLongpressEnabled(false);
        refresh();
    }
    private int verticalDrag(float x,float y){
        int width=getWidth(),height=getHeight();
        // Use the player's own bounds in both embedded and fullscreen layouts.
        float edge=height/6f;
        if(y<=edge||height-y<=edge)return IGNORE_DRAG;
        if(x<width/3f)return BRIGHTNESS;
        if(x>=2*width/3f)return VOLUME;
        return IGNORE_DRAG;
    }
    private TextView action(String text,Runnable run){
        TextView v=label(a,text,13.5f,WHITE);pad(v,11,0,11,0);click(v,run);return v;
    }
    void resetBrightness(){levels.restore();}
    private void startHold(){
        if(drag!=0||p.locked||p.inPip||!p.owner.current()||!isShown())return;
        p.longSpeed(true);
        if(!p.held)return;
        cancelledTap=true;
        long now=android.os.SystemClock.uptimeMillis();
        MotionEvent cancel=MotionEvent.obtain(now,now,MotionEvent.ACTION_CANCEL,downX,downY,0);
        detector.onTouchEvent(cancel);cancel.recycle();
    }
    void fastForward(boolean on){
        if(on){clearNote();show(false);}
        fast.setVisibility(on?VISIBLE:INVISIBLE);
    }
    private static final class FastArrows extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path triangle=new Path();
        FastArrows(MainActivity a){
            super(a);paint.setColor(WHITE);paint.setStyle(Paint.Style.FILL_AND_STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);paint.setStrokeWidth(dp(1.5f));
            triangle.moveTo(0,-dp(5));triangle.lineTo(dp(8),0);triangle.lineTo(0,dp(5));triangle.close();
        }
        @Override protected void onDraw(Canvas c){
            double cycle=(getDrawingTime()%900)/900.0;
            c.translate(dp(1),getHeight()/2f);
            for(int i=0;i<3;i++){
                paint.setAlpha((int)(140+85*Math.cos(2*Math.PI*(cycle-i*.19))));
                c.drawPath(triangle,paint);c.translate(dp(11),0);
            }
            postInvalidateOnAnimation();
        }
    }
    private void seekHint(){
        if(storyboard.getVisibility()!=VISIBLE){
            clearNote();p.removeCallbacks(p.dismiss);
            requestDisallowInterceptTouchEvent(true);
            show(showing);slider.invalidate();
        }
        long duration=durationMs();
        if(!scrubbing&&duration>0)slider.setProgress((int)(preview*slider.getMax()/duration));
        storyboard.update(preview,duration);
    }
    private void finishSeek(boolean commit){
        drag=0;scrubbing=false;
        requestDisallowInterceptTouchEvent(false);
        storyboard.cancel();slider.invalidate();
        if(commit)p.seek(preview);
        tick(p.position());show(showing);p.showForMoment();
    }
    boolean seeking(){return scrubbing||drag==SEEK;}
    void resetTouch(){
        removeCallbacks(hold);levels.setVisibility(INVISIBLE);fastForward(false);
        if(seeking()){
            drag=0;scrubbing=false;requestDisallowInterceptTouchEvent(false);
            slider.invalidate();show(showing);
        }
        drag=0;storyboard.reset();clearNote();
    }
    // A single tap is confirmed by GestureDetector and calls performClick after the double-tap timeout.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            cancelledTap=false;downX=e.getX();downY=e.getY();
            postDelayed(hold,300);
        }else if(action!=MotionEvent.ACTION_MOVE||Math.abs(e.getX()-downX)>slop||Math.abs(e.getY()-downY)>slop){
            removeCallbacks(hold);
        }
        if(!cancelledTap)detector.onTouchEvent(e);
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            if(p.held)p.longSpeed(false);
            levels.setVisibility(INVISIBLE);
            if(drag==SEEK)finishSeek(action==MotionEvent.ACTION_UP);
            drag=0;
        }
        return true;
    }
    @Override public boolean performClick(){
        super.performClick();show(!showing);if(showing)p.showForMoment();return true;
    }
    void notice(String msg,int delay){toast.setText(msg);toast.setVisibility(VISIBLE);removeCallbacks(clear);postDelayed(clear,delay);}
    void show(boolean on){
        // A swipe temporarily reveals the transport, without changing the user's controls state.
        boolean seek=seeking();
        if(seek)on=showing;
        boolean changed=showing!=on;showing=on;
        boolean bars=(showing&&!p.locked)||seek;
        setContentDescription(bars?"隐藏播放控件":p.locked?"显示解锁按钮":"显示播放控件");
        int margin=lower.getPaddingBottom();
        int controls=(twoRows?88:44)+(chapterLink.getVisibility()!=GONE?26:0);
        p.captions.controls(p.full,bars,margin,bars?dp(controls):0,p.full?safeL:0,p.full?safeR:0);
        setPanel(top,bars&&!seek,changed,-1);setPanel(lower,bars,changed,1);
        seekShade.setVisibility(seek&&p.full?VISIBLE:GONE);
        buttons.setVisibility(seek&&slider.getParent()==progressRow?INVISIBLE:VISIBLE);
        if(twoRows)shortcuts.setVisibility(seek?INVISIBLE:VISIBLE);
        if(!p.live)clock.setVisibility(seek&&p.full?INVISIBLE:VISIBLE);
        if(chapterLink.getVisibility()!=GONE)chapterLink.setVisibility(seek?INVISIBLE:VISIBLE);
        lock.setVisibility(!seek&&showing&&p.full?VISIBLE:GONE);
        trace.setVisibility(!seek&&!on&&!p.live&&p.lib.yes("bottomProgress")?VISIBLE:GONE);
    }
    private void setPanel(View v,boolean on,boolean animate,int side){
        v.animate().cancel();
        if(!animate){v.setAlpha(1f);v.setTranslationY(0);v.setVisibility(on?VISIBLE:GONE);return;}
        if(on){v.setVisibility(VISIBLE);v.setAlpha(0);v.setTranslationY(dp(7)*side);}
        v.animate().alpha(on?1:0).translationY(on?0:dp(7)*side).setDuration(155)
          .setInterpolator(new DecelerateInterpolator()).withEndAction(()->{if(!on)v.setVisibility(GONE);}).start();
    }
    private long durationMs(){
        long ms=p.engine.getDuration();
        return ms>0?ms:p.duration()*1000L;
    }
    void timeline(){
        Clip item=p.item();
        EpisodeSkips next=p.live||item.episodeId<=0||"预告".equals(item.zone)?EpisodeSkips.NONE:item.skips;
        Chapters sections=p.live?Chapters.NONE:item.chapters;
        long duration=durationMs();
        if(marks==next&&chapters==sections&&duration==timelineMs)return;
        boolean relayout=chapters!=sections||chapters.count(timelineMs)!=sections.count(duration);
        marks=next;chapters=sections;timelineMs=duration;
        nodes=chapters.nodes(marks,duration);
        if(relayout){layoutWidth=0;requestLayout();}
        slider.invalidate();trace.invalidate();
    }
    private void chooseChapter(){
        if(chapters.count(timelineMs)==0||!p.owner.current()||p.locked)return;
        if(p.owner.chapterPanel!=null){p.owner.chapterPanel.close();return;}
        new ChapterPanel(p.owner,chapters,timelineMs).open();
    }
    private void drawMarks(Canvas c,ProgressBar bar,boolean detailed){
        if(nodes.length==0||timelineMs<=0)return;
        float left=bar.getPaddingLeft(),width=bar.getWidth()-bar.getPaddingRight()-left;
        if(width<=0)return;
        float y=(bar.getHeight()+bar.getPaddingTop()-bar.getPaddingBottom())*.5f;
        float handle=left+width*bar.getProgress()/bar.getMax();
        float radius=detailed?dp(1.65f):y;
        for(long ms:nodes){
            float x=left+width*ms/timelineMs;
            if(detailed&&Math.abs(x-handle)<dp(9))continue;
            markPaint.setColor(0x8a000000);c.drawCircle(x,y,radius+dp(.55f),markPaint);
            markPaint.setColor(WHITE);c.drawCircle(x,y,radius,markPaint);
        }
    }
    void tick(int seconds){
        timeline();
        if(scrubbing||drag==SEEK)return;
        long ms=Math.max(0,p.engine.getCurrentPosition());
        if(p.owner.chapterPanel!=null)p.owner.chapterPanel.update(ms);
        int fraction=timelineMs<=0?0:(int)Math.min(10000,ms*10000/timelineMs);
        slider.setProgress(fraction);trace.setProgress(fraction);
        slider.setSecondaryProgress(timelineMs<=0?0:(int)Math.min(10000,p.engine.getBufferedPosition()*10000/timelineMs));
        updateTime(seconds,ms);
    }
    private void updateTime(int seconds,long ms){
        String s=time(seconds)+"/"+time((int)((timelineMs+999)/1000));
        if(chapters.count(timelineMs)>0){
            int chapter=chapters.index(ms);
            String title=chapter>=0?chapters.titles[chapter]:"章节";
            if(clock.getParent()==progressRow){
                float available=clock.getMaxWidth()-clock.getPaddingLeft()-clock.getPaddingRight()
                        -clock.getPaint().measureText(s+"    ›");
                s+="   "+android.text.TextUtils.ellipsize(title,clock.getPaint(),Math.max(0,available),android.text.TextUtils.TruncateAt.END)+" ›";
            }else{
                String link=chapter<0?"章节":"章节 · "+title;
                if(!link.contentEquals(chapterName.getText()))chapterName.setText(link);
            }
        }
        if(!s.contentEquals(clock.getText()))clock.setText(s);
    }
    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets){
        int l=0,r=0,b=0,t=0;
        if(android.os.Build.VERSION.SDK_INT>=30){
            android.graphics.Insets gesture=insets.getInsets(WindowInsets.Type.mandatorySystemGestures());
            android.graphics.Insets cutout=insets.getInsets(WindowInsets.Type.displayCutout());
            l=Math.max(cutout.left,gesture.left);r=Math.max(cutout.right,gesture.right);
            b=Math.max(cutout.bottom,gesture.bottom);t=cutout.top;
        }else if(android.os.Build.VERSION.SDK_INT>=28){
            DisplayCutout cutout=insets.getDisplayCutout();
            if(cutout!=null){
                l=cutout.getSafeInsetLeft();r=cutout.getSafeInsetRight();
                t=cutout.getSafeInsetTop();b=cutout.getSafeInsetBottom();
            }
        }
        if(safeL!=l||safeR!=r||safeB!=b||safeT!=t){
            safeL=l;safeR=r;safeB=b;safeT=t;layoutWidth=0;requestLayout();
        }
        return insets;
    }
    /** Keep a usable progress bar and full-size actions in narrow full-screen windows. */
    private void arrangeShortcuts(boolean stacked){
        if(stacked==twoRows)return;
        twoRows=stacked;
        ((ViewGroup)shortcuts.getParent()).removeView(shortcuts);
        if(stacked)lower.addView(shortcuts,lin(M,dp(44)));
        else buttons.addView(shortcuts,buttons.indexOfChild(expand),lin(W,M));
        for(TextView label:new TextView[]{quality,speed,episodes}){
            label.setLayoutParams(stacked?weight(0,M):lin(W,M));
            pad(label,stacked?3:11,0,stacked?3:11,0);
        }
        dm.setLayoutParams(stacked?weight(0,M):lin(dp(41),M));
    }
    private void safeControls(boolean wide){
        int extra=p.full?Math.max(dp(wide?2:13),safeB):0,upper=p.full?safeT:0;
        int left=p.full?safeL:0,right=p.full?safeR:0;
        ViewGroup.LayoutParams bottomParams=lower.getLayoutParams(),topParams=top.getLayoutParams();
        boolean fullWide=p.full&&wide;
        boolean splitProgress=fullWide&&!p.live;
        boolean hasChapters=chapters.count(timelineMs)>0;
        boolean showLink=hasChapters&&!splitProgress;
        clock.setClickable(hasChapters&&splitProgress);
        chapterLink.setVisibility(showLink?VISIBLE:GONE);
        chapterLink.setPadding(left+dp(12),0,dp(10),0);
        chapterName.setMaxWidth(Math.max(dp(70),layoutWidth-left-right-dp(82)));
        int height=dp((splitProgress?112:twoRows?104:60)+(showLink?26:0))+extra;
        if(bottomParams.height!=height){
            bottomParams.height=height;lower.setLayoutParams(bottomParams);
        }
        lower.setPadding(0,0,0,extra);
        if(twoRows)shortcuts.setPadding(dp(8)+left,0,dp(8)+right,0);
        else shortcuts.setPadding(0,0,0,0);
        if(topParams.height!=dp(55)+upper){
            topParams.height=dp(55)+upper;top.setLayoutParams(topParams);
        }
        buttons.setPadding((wide?0:dp(2))+left,0,(wide?dp(16):dp(2))+right,0);
        toggle.setLayoutParams(lin(dp(fullWide?44:42),M));
        next.setLayoutParams(lin(dp(fullWide?48:41),M));
        if(!twoRows)dm.setLayoutParams(lin(dp(fullWide?48:41),M));
        dmSettings.setLayoutParams(twoRows?weight(0,M):lin(dp(fullWide?48:41),M));
        LinearLayout.LayoutParams input=weight(0,dp(30));
        input.leftMargin=fullWide?dp(10):0;
        composer.setLayoutParams(input);
        for(TextView action:new TextView[]{episodes,speed,quality})action.setMinWidth(fullWide?dp(58):0);
        if(shortcuts.getParent()==buttons)shortcuts.setLayoutParams(fullWide?weight(0,M):lin(W,M));
        if(splitProgress){
            if(slider.getParent()!=progressRow){
                if(slider.getParent() instanceof ViewGroup)((ViewGroup)slider.getParent()).removeView(slider);
                if(clock.getParent() instanceof ViewGroup)((ViewGroup)clock.getParent()).removeView(clock);
                clock.setGravity(LEFT|CENTER_VERTICAL);progressRow.addView(clock,lin(W,dp(26)));
                progressRow.addView(slider,lin(M,dp(27)));
            }
            progressRow.setPadding(Math.max(0,left-dp(5)),0,dp(12)+right,0);
            if(progressRow.getParent()!=lower)lower.addView(progressRow,0,lin(M,dp(58)));
            progressRow.setVisibility(VISIBLE);
        }else{
            progressRow.setVisibility(GONE);
            if(slider.getParent()!=buttons){
                if(slider.getParent() instanceof ViewGroup)((ViewGroup)slider.getParent()).removeView(slider);
                if(clock.getParent() instanceof ViewGroup)((ViewGroup)clock.getParent()).removeView(clock);
                buttons.addView(slider,2,weight(0,M));buttons.addView(clock,3,lin(W,M));
            }
            if(progressRow.getParent()==lower)lower.removeView(progressRow);
        }
        top.setPadding((wide?dp(12):dp(3))+left,upper,(wide?dp(12):0)+right,0);
        FrameLayout.LayoutParams lockParams=(FrameLayout.LayoutParams)lock.getLayoutParams();
        if(lockParams.leftMargin!=dp(16)+left){lockParams.leftMargin=dp(16)+left;lock.setLayoutParams(lockParams);}
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        super.onLayout(changed,left,top,right,bottom);
        int height=getHeight();
        // Center the hint at 10% of the player in every orientation and window size.
        int hintTop=Math.round(height*.10f-fast.getHeight()*.5f);
        int safeTop=p.full&&safeT>0?safeT+fast.getHeight()/6:0;
        fast.offsetTopAndBottom(Math.max(safeTop,hintTop)-fast.getTop());

        if(skipButton.getVisibility()==VISIBLE){
            // Keep the actual panel clear through its fade, including chapters and bottom insets.
            int occupied=lower.getVisibility()==GONE?(p.full?safeB:0):height-lower.getTop();
            int gap=Math.max(dp(62),occupied+dp(8));
            skipButton.offsetTopAndBottom(height-gap-skipButton.getBottom());
            if(p.full)skipButton.offsetLeftAndRight(-safeR);
        }
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=MeasureSpec.getSize(widthSpec);
        if(width!=layoutWidth&&width>0){
            layoutWidth=width;
            if(toggle!=null)refresh();
        }
        super.onMeasure(widthSpec,heightSpec);
    }
    void refresh(){
        timeline();
        int available=layoutWidth-safeL-safeR;
        float font=Math.max(1f,getResources().getConfiguration().fontScale);
        boolean wide=p.full&&available>=dp(605+Math.min(200,240*(font-1)));
        boolean play=p.engine.getPlayWhenReady()&&!p.finished;
        arrangeShortcuts(p.full&&!wide&&!p.live);
        shortcuts.setVisibility(p.full||p.live?VISIBLE:GONE);
        toggle.style(play?"pause":"play",WHITE);toggle.setContentDescription(play?"暂停":p.finished?"重播":"播放");
        title.setText(p.full?Clip.or(p.item().episode,p.item().title):"");
        systemClock.setVisibility(p.full?VISIBLE:GONE);
        home.setVisibility(p.full?GONE:VISIBLE);
        listen.setVisibility(p.full?GONE:VISIBLE);
        listen.tint(p.backgroundEnabled()?PINK:WHITE);listen.setSelected(p.backgroundEnabled());
        listen.setContentDescription(p.backgroundEnabled()?"关闭后台听视频":"开启后台听视频");
        cast.tint(p.casting.active()?PINK:WHITE);
        cast.setContentDescription(p.casting.active()?"正在投屏":"投屏");
        pip.setVisibility(p.full&&a.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)?VISIBLE:GONE);
        expand.style(p.full?"exitFull":"expand",WHITE);expand.setContentDescription(p.full?"退出全屏":"全屏");
        expand.setVisibility(p.full&&wide?GONE:VISIBLE);
        lock.style(p.locked?"lock":"unlock",WHITE);lock.setContentDescription(p.locked?"解除锁定":"锁定屏幕");
        slider.setVisibility(p.live?GONE:VISIBLE);clock.setVisibility(p.live?GONE:VISIBLE);live.setVisibility(p.live&&!p.full?VISIBLE:GONE);
        liveRefresh.setVisibility(p.live?VISIBLE:GONE);
        if(p.live){
            live.setText(p.full?"发个弹幕聊聊…":"直播中");
            live.setContentDescription("发送直播弹幕");
        }
        boolean canChoose=p.owner.canChoose();
        next.setVisibility(p.full&&available>=dp(310)&&canChoose&&p.owner.hasNext()?VISIBLE:GONE);
        boolean series=p.owner.queue==null||!p.owner.queue.canChoose()||p.owner.queue.series()||p.owner.queue.collection!=null;
        next.setContentDescription(series?"下一集":"下一条");
        episodes.setText(series?"选集":"列表");
        quality.setVisibility(!p.local?VISIBLE:GONE);quality.setText(p.currentQuality());
        quality.setContentDescription("画质 "+p.currentQuality());
        episodes.setVisibility(p.full&&canChoose?VISIBLE:GONE);
        speed.setVisibility(!p.live?VISIBLE:GONE);speed.setText(p.rate==1?"倍速":p.rate+"×");
        speed.setContentDescription("播放倍速 "+p.rate+" 倍");
        dm.setVisibility(p.canDanmaku()?VISIBLE:GONE);
        dmSettings.setVisibility(p.full&&p.canDanmaku()?VISIBLE:GONE);
        composer.setVisibility(p.full&&!p.local?VISIBLE:GONE);
        dm.style(p.comments?"dmOn":"dmOff",p.comments?WHITE:0xb3ffffff);
        dm.setSelected(p.comments);
        clock.setTextSize(wide?12:10.25f);
        int timeWidth=dp(p.item().duration>=3600?106:79);
        clock.setMaxWidth(wide?Math.max(timeWidth,available-dp(38)):timeWidth);
        clock.setMinWidth(timeWidth);
        safeControls(wide);
        updateTime(p.position(),p.engine.getCurrentPosition());
        show(showing);
    }
    static final class Handle extends Drawable {
        final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        public int getIntrinsicWidth(){return dp(17);}
        public int getIntrinsicHeight(){return dp(17);}
        @Override public void draw(Canvas c){
            Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/18f,b.height()/18f);
            ink.setColor(Color.BLACK);ink.setStyle(Paint.Style.STROKE);ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeWidth(1.6f);
            c.drawLine(5,1,8,4,ink);c.drawLine(13,1,10,4,ink);
            ink.setStyle(Paint.Style.FILL);c.drawRoundRect(0,3,18,17,4,4,ink);
            ink.setColor(WHITE);c.drawRoundRect(1.6f,4.6f,16.4f,15.4f,2.6f,2.6f,ink);
            ink.setColor(Color.BLACK);c.drawRoundRect(5,8,7,12,1,1,ink);c.drawRoundRect(11,8,13,12,1,1,ink);c.restore();
        }
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(ColorFilter filter){}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
