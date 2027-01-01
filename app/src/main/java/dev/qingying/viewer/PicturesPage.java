package dev.qingying.viewer;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

/** Full-screen native viewer. Only the current picture and a dragged-in neighbor are retained. */
final class PicturesPage extends Page {
    interface Source {Drawable read(String src)throws Exception;}
    private final List<String> urls;
    private final Source source;
    private final TextView count,retry;
    private final Glyph previous,next;
    private final View progress;
    private final GestureDetector detector;
    private final int slop;
    private Picture active,adjacent;
    private int index,pointer=-1,axis,pendingStep;
    private boolean movingPinch,settling;
    private float x,y,dx,dy,baseX,baseY,zoom=1,tx,ty;
    private float lastFocusX,lastFocusY,lastSpan;
    private ValueAnimator tween;
    private VelocityTracker tracker;
    private final DecelerateInterpolator ease=new DecelerateInterpolator(1.7f);

    PicturesPage(MainActivity a,List<String> urls,int start){
        this(a,urls,start,s->Photos.picture(a.getApplicationContext(),s,true));
    }
    PicturesPage(MainActivity a,List<String> urls,int start,Source source){
        super(a);this.source=source;this.urls=new ArrayList<>(urls);
        if(urls.isEmpty())throw new IllegalArgumentException("Empty gallery");
        setBackgroundColor(Color.BLACK);setFocusableInTouchMode(true);
        slop=ViewConfiguration.get(a).getScaledTouchSlop();
        active=new Picture();adjacent=new Picture();
        addView(adjacent,box(M,M));addView(active,box(M,M));adjacent.setVisibility(INVISIBLE);
        progress=busy(a);addView(progress,pos(dp(46),dp(46),CENTER,0,0));
        retry=label(a,"图片暂时无法显示，点按重试",14,WHITE);
        retry.setBackground(round(0xb5323237,9));pad(retry,12,0,12,0);
        click(retry,()->{
            if(pendingStep==0)show(index,false);
            else move(pendingStep);
        });
        addView(retry,pos(W,dp(48),CENTER,0,0));
        FrameLayout top=new FrameLayout(a);top.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xb0000000,0}));
        top.addView(button(a,"close",WHITE,20,"关闭图片",a::pop),pos(dp(52),dp(48),LEFT|TOP,dp(8),dp(8)));
        count=label(a,"",15,WHITE);top.addView(count,pos(W,dp(48),TOP|CENTER_HORIZONTAL,0,dp(8)));
        addView(top,pos(M,dp(75),TOP,0,0));
        previous=button(a,"prev",WHITE,19,"上一张",()->move(-1));
        next=button(a,"next",WHITE,19,"下一张",()->move(1));
        for(Glyph g:new Glyph[]{previous,next}){
            g.setBackground(round(0x57000000,24));
            addView(g,pos(dp(42),dp(42),(g==previous?LEFT:RIGHT)|CENTER_VERTICAL,dp(10),0));
        }
        // Keep the photo edge to edge. Only the interactive overlay avoids the cutout.
        setOnApplyWindowInsetsListener((view,insets)->{
            int left,right,above;
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()
                        |WindowInsets.Type.displayCutout()|WindowInsets.Type.mandatorySystemGestures());
                left=safe.left;right=safe.right;above=safe.top;
            }else{
                left=insets.getSystemWindowInsetLeft();right=insets.getSystemWindowInsetRight();
                above=insets.getSystemWindowInsetTop();
                if(android.os.Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null){
                    DisplayCutout cutout=insets.getDisplayCutout();
                    left=Math.max(left,cutout.getSafeInsetLeft());right=Math.max(right,cutout.getSafeInsetRight());
                    above=Math.max(above,cutout.getSafeInsetTop());
                }
            }
            top.setPadding(left,above,right,0);
            top.setLayoutParams(pos(M,dp(75)+above,TOP,0,0));
            previous.setLayoutParams(pos(dp(42),dp(42),LEFT|CENTER_VERTICAL,dp(10)+left,0));
            next.setLayoutParams(pos(dp(42),dp(42),RIGHT|CENTER_VERTICAL,dp(10)+right,0));
            return insets;
        });
        detector=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){if(!movingPinch&&!settling&&current())performClick();return true;}
            @Override public boolean onDoubleTap(MotionEvent e){
                if(active.getDrawable()==null||settling)return true;
                zoomAt(zoom>1.05f?1:2.6f,e.getX(),e.getY());return true;
            }
        });
        detector.setIsLongpressEnabled(false);
        show(Math.max(0,Math.min(start,urls.size()-1)),false);
    }
    private void fingers(MotionEvent e,int action){
        if(action==MotionEvent.ACTION_POINTER_UP||e.getPointerCount()<2){
            lastSpan=0;return;
        }
        float span=(float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));
        float focusX=(e.getX(0)+e.getX(1))*.5f,focusY=(e.getY(0)+e.getY(1))*.5f;
        if(active.getDrawable()!=null&&lastSpan>=dp(5)&&span>=dp(5)&&action==MotionEvent.ACTION_MOVE){
            float z=clamp(zoom*span/lastSpan,1,5),factor=z/zoom;
            float cx=getWidth()*.5f,cy=getHeight()*.5f;
            tx=focusX-cx-(lastFocusX-cx-tx)*factor;
            ty=focusY-cy-(lastFocusY-cy-ty)*factor;
            zoom=z;confine();paintPicture();
            previous.setVisibility(INVISIBLE);next.setVisibility(INVISIBLE);
        }
        lastSpan=span;lastFocusX=focusX;lastFocusY=focusY;
    }
    // A request belongs to the image view, so a slide can promote it without restarting the download.
    private final class Picture extends GalleryImage {
        private Future<?> job;
        private int position=-1,version;
        Picture(){
            super(PicturesPage.this.a);setScaleType(ScaleType.FIT_CENTER);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void load(int i){
            if(position==i&&(job!=null||getDrawable()!=null))return;
            if(job!=null)job.cancel(true);
            position=i;int id=++version;
            String src=urls.get(i);
            Bitmap preview=Photos.cached(Clip.norm(src));
            setImageDrawable(preview==null?null:new BitmapDrawable(getResources(),preview));
            job=request(()->source.read(src),image->loaded(id,image),why->loaded(id,null));
        }
        private void loaded(int id,Drawable image){
            if(id!=version)return;
            job=null;
            if(image!=null)setImageDrawable(image);
            if(this==adjacent&&pendingStep!=0&&image!=null)move(pendingStep);
            else loadingState();
        }
    }
    private void loadingState(){
        Picture target=pendingStep==0?active:adjacent;
        boolean missing=target.getDrawable()==null;
        progress.setVisibility(missing&&target.job!=null?VISIBLE:GONE);
        retry.setVisibility(missing&&target.job==null?VISIBLE:GONE);
    }
    private void show(int i,boolean reuse){
        if(ended)return;
        index=i;
        if(reuse&&adjacent.position==i){
            Picture old=active;active=adjacent;adjacent=old;
        }else active.load(i);
        loadingState();
        active.setVisibility(VISIBLE);adjacent.setVisibility(INVISIBLE);
        tx=ty=dx=dy=0;zoom=1;axis=0;settling=false;paintPicture();
        count.setText((index+1)+" / "+urls.size());count.setContentDescription("第 "+(index+1)+" 张，共 "+urls.size()+" 张");
    }
    private void neighbor(int n){
        if(n<0||n>=urls.size()){adjacent.setVisibility(INVISIBLE);return;}
        if(adjacent.position==n&&adjacent.getVisibility()==VISIBLE)return;
        adjacent.load(n);
        adjacent.setScaleX(1);adjacent.setScaleY(1);
        adjacent.setImageAlpha(255);
        adjacent.setTranslationY(0);adjacent.setVisibility(VISIBLE);
    }
    private static float clamp(float v,float floor,float cap){return Math.min(cap,Math.max(floor,v));}
    private void confine(){
        if(active.getDrawable()==null){tx=ty=0;return;}
        int w=active.getDrawable().getIntrinsicWidth(),h=active.getDrawable().getIntrinsicHeight();
        if(w<=0||h<=0)return;
        float f=Math.min(getWidth()/(float)w,getHeight()/(float)h)*zoom;
        float mx=Math.max(0,(w*f-getWidth())*.5f),my=Math.max(0,(h*f-getHeight())*.5f);
        tx=clamp(tx,-mx,mx);ty=clamp(ty,-my,my);
    }
    private void paintPicture(){
        active.setTranslationX(tx);active.setTranslationY(ty);active.setScaleX(zoom);active.setScaleY(zoom);
        boolean buttons=zoom<1.05f&&!settling&&axis==0&&pendingStep==0;
        previous.setVisibility(buttons&&index>0?VISIBLE:INVISIBLE);
        next.setVisibility(buttons&&index+1<urls.size()?VISIBLE:INVISIBLE);
    }
    private void zoomAt(float end,float x,float y){
        float initial=zoom,fromX=tx,fromY=ty,cx=x-getWidth()*.5f,cy=y-getHeight()*.5f;
        transition(210,f->{
            zoom=initial+(end-initial)*f;tx=cx-(cx-fromX)*zoom/initial;ty=cy-(cy-fromY)*zoom/initial;
            confine();paintPicture();
        },()->{zoom=end;confine();paintPicture();});
    }
    interface Step{void at(float f);}
    private void transition(long ms,Step step,Runnable end){
        if(tween!=null)tween.cancel();
        settling=true;
        tween=ValueAnimator.ofFloat(0,1);tween.setDuration(ms);tween.setInterpolator(ease);
        tween.addUpdateListener(anim->step.at((float)anim.getAnimatedValue()));
        tween.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator anim){
                if(!ended&&tween==anim){tween=null;settling=false;end.run();}
            }
        });tween.start();
    }
    private void slide(float offset,int dir){
        tx=offset;paintPicture();
        adjacent.setTranslationX(tx+dir*(getWidth()+dp(9)));
    }
    private void move(int step){
        if(settling||ended)return;
        if(index+step<0||index+step>=urls.size())step=0;
        int by=step,dir=step!=0?step:tx<0?1:-1;
        float from=tx,to=-step*(getWidth()+dp(9));
        if(step!=0){
            neighbor(index+step);
            // Outside the thumbnail grid there may be no preview. Keep this photo
            // visible until the next one can actually slide into view.
            if(adjacent.getDrawable()==null){
                pendingStep=step;axis=0;tx=0;adjacent.setVisibility(INVISIBLE);
                paintPicture();loadingState();return;
            }
            pendingStep=0;progress.setVisibility(GONE);retry.setVisibility(GONE);
        }
        axis=1;
        transition(205,v->slide(from+(to-from)*v,dir),()->{
            if(by!=0)show(index+by,true);
            else{axis=0;tx=0;adjacent.setVisibility(INVISIBLE);paintPicture();}
        });
    }
    private void resetDrag(){
        float from=ty,scale=zoom;
        transition(175,f->{ty=from*(1-f);zoom=scale+(1-scale)*f;paintPicture();},()->{
            ty=0;zoom=1;axis=0;paintPicture();
        });
    }
    @Override public boolean performClick(){super.performClick();if(current())a.pop();return true;}
    // GestureDetector calls performClick from onSingleTapConfirmed after excluding pinches and zooms.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(settling&&action==MotionEvent.ACTION_DOWN&&axis==0&&tween!=null){ValueAnimator prior=tween;tween=null;settling=false;prior.cancel();}
        if(ended||settling)return true;
        if(action==MotionEvent.ACTION_DOWN){
            if(pendingStep!=0){pendingStep=0;loadingState();paintPicture();}
            axis=0;lastSpan=0;movingPinch=false;pointer=e.getPointerId(0);
            x=e.getX();y=e.getY();baseX=tx;baseY=ty;dx=dy=0;
            if(tracker!=null)tracker.recycle();
            tracker=VelocityTracker.obtain();
        }
        if(tracker!=null)tracker.addMovement(e);
        if(action==MotionEvent.ACTION_POINTER_DOWN){
            movingPinch=true;
            if(axis==1||axis==2){axis=0;tx=ty=0;zoom=1;adjacent.setVisibility(INVISIBLE);paintPicture();}
        }
        if(movingPinch)fingers(e,action);
        detector.onTouchEvent(e);
        if(settling)return true;
        if(action==MotionEvent.ACTION_MOVE&&!movingPinch){
            int i=e.findPointerIndex(pointer);if(i<0)return true;
            dx=e.getX(i)-x;dy=e.getY(i)-y;
            if(axis==0&&Math.max(Math.abs(dx),Math.abs(dy))>slop)
                axis=zoom>1.01f?3:Math.abs(dx)>Math.abs(dy)?1:2;
            if(axis==3){tx=baseX+dx;ty=baseY+dy;confine();paintPicture();}
            if(axis==1){
                int dir=dx<0?1:-1;
                neighbor(index+dir);
                slide(adjacent.getVisibility()==VISIBLE&&adjacent.getDrawable()!=null?dx:dx*.23f,dir);
            }
            if(axis==2){ty=dy>0?dy:dy*.19f;zoom=1-Math.min(.24f,Math.abs(ty)/Math.max(1,getHeight()));paintPicture();}
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            float vx=0,vy=0;
            if(tracker!=null){tracker.computeCurrentVelocity(1000);vx=tracker.getXVelocity();vy=tracker.getYVelocity();tracker.recycle();tracker=null;}
            boolean done=action==MotionEvent.ACTION_UP;
            if(movingPinch){if(zoom<1.04f)zoomAt(1,getWidth()*.5f,getHeight()*.5f);else{axis=0;paintPicture();}}
            else if(axis==1)move(done&&(Math.abs(dx)>getWidth()*.21f||Math.abs(vx)>dp(680)&&vx*dx>0)?(dx>0?-1:1):0);
            else if(axis==2){
                if(done&&dy>0&&(dy>getHeight()*.15f||vy>dp(930)))a.pop();else resetDrag();
            }else{axis=0;paintPicture();}
        }
        return true;
    }
    @Override void onForeground(){a.systemBars(true,true);}
    boolean transitioning(){return settling||tween!=null||pendingStep!=0&&adjacent.job!=null;}
    @Override boolean back(){
        if(transitioning()&&zoom>1.01f)return true;
        if(zoom>1.01f){zoomAt(1,getWidth()*.5f,getHeight()*.5f);return true;}
        return false;
    }
    @Override void close(){
        super.close();
        if(tween!=null)tween.cancel();
        if(tracker!=null){tracker.recycle();tracker=null;}
        active.setImageDrawable(null);adjacent.setImageDrawable(null);
    }
}
