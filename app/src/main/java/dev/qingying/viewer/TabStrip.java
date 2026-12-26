package dev.qingying.viewer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

final class TabStrip extends FrameLayout {
    final TextView[] tabs;
    final boolean primary;
    private float value;
    int selected;
    private ValueAnimator animator;
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final int itemWidth;
    TabStrip(Context c,String[] items,int initial,boolean home,int pixelsPerTab,Panels.IndexAction onChange){
        super(c);primary=home;selected=initial;value=initial;itemWidth=ux(pixelsPerTab);
        LinearLayout container=row(c);container.setGravity(CENTER);
        tabs=new TextView[items.length];
        for(int i=0;i<items.length;i++){
            final int ix=i;
            TextView t=label(c,items[i],14,sub);tabs[i]=t;
            t.setContentDescription(items[i]);click(t,()->onChange.at(ix));
            LinearLayout.LayoutParams p=itemWidth>0?lin(itemWidth,M):weight(0,M);
            container.addView(t,p);
        }
        addView(container,pos(itemWidth>0?W:M,M,CENTER,0,0));
        setWillNotDraw(false);pen.setColor(PINK);update();
    }
    void update(){
        for(int i=0;i<tabs.length;i++){
            boolean active=i==selected;
            tabs[i].setSelected(active);tabs[i].setTextColor(active?PINK:sub);
            tabs[i].setTextSize(primary?(active?16:14.93f):13.87f);
            tabs[i].setTypeface(active&&primary?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        }
        invalidate();
    }
    void moving(float position){if(animator!=null)animator.cancel();value=position;invalidate();}
    void select(int i,boolean animate){
        if(i<0||i>=tabs.length)return;
        if(animator!=null)animator.cancel();
        selected=i;update();
        if(animate){
            animator=ValueAnimator.ofFloat(value,i);animator.setDuration(235);
            animator.setInterpolator(new DecelerateInterpolator(1.45f));animator.addUpdateListener(v->{value=(float)v.getAnimatedValue();invalidate();});animator.start();
        }else moving(i);
    }
    @Override protected void dispatchDraw(Canvas cv){
        super.dispatchDraw(cv);
        float step=itemWidth>0?itemWidth:(float)getWidth()/tabs.length;
        float mid=(getWidth()-step*tabs.length)/2+(value+.5f)*step;
        float half=primary?ux(20):ux(26), y=getHeight()-ux(primary?12:13),h=ux(primary?6:4);
        cv.drawRoundRect(mid-half,y,mid+half,y+h,h/2,h/2,pen);
    }
}

final class SwipeDeck extends FrameLayout {
    interface Listener {void moving(float pos);void settled(int index);}
    Listener cb;
    int active;
    private final int slop;
    private float anchorX,anchorY,visual;
    private boolean dragging,childDrag;
    private ValueAnimator scroll;
    private VelocityTracker velocity;
    SwipeDeck(Context c,int pos){
        super(c);active=pos;visual=pos;slop=ViewConfiguration.get(c).getScaledTouchSlop();setClipChildren(true);
    }
    @Override protected void onLayout(boolean c,int l,int t,int r,int b){super.onLayout(c,l,t,r,b);reposition(visual);}
    private void reposition(float x){
        visual=x;
        for(int i=0;i<getChildCount();i++){
            View v=getChildAt(i);v.setTranslationX((i-x)*getWidth());
            v.setImportantForAccessibility(i==active?IMPORTANT_FOR_ACCESSIBILITY_AUTO:IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        if(cb!=null)cb.moving(x);
    }
    void restorePosition(int target){
        if(scroll!=null)scroll.cancel();
        active=Math.max(0,Math.min(getChildCount()-1,target));reposition(active);
    }
    void go(int target){
        if(scroll!=null)scroll.cancel();
        active=Math.max(0,Math.min(getChildCount()-1,target));if(cb!=null)cb.settled(active);
        scroll=ValueAnimator.ofFloat(visual,active);scroll.setDuration(Math.max(110,Math.min(300,(int)(255*Math.abs(active-visual)))));
        scroll.setInterpolator(new DecelerateInterpolator(1.6f));scroll.addUpdateListener(k->reposition((float)k.getAnimatedValue()));scroll.start();
    }
    @Override public boolean canScrollHorizontally(int direction){
        return direction<0?active>0:direction>0&&active+1<getChildCount();
    }
    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo n){
        super.onInitializeAccessibilityNodeInfo(n);
        n.setScrollable(getChildCount()>1);
        if(active>0)n.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if(active+1<getChildCount())n.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }
    @Override public boolean performAccessibilityAction(int action,android.os.Bundle args){
        if(action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&canScrollHorizontally(1)){go(active+1);return true;}
        if(action==android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD&&canScrollHorizontally(-1)){go(active-1);return true;}
        return super.performAccessibilityAction(action,args);
    }
    /** A nested episode list or creator rail takes the drag while it can move in that direction. */
    private boolean childCanScroll(View parent,float x,float y,int direction){
        if(parent instanceof ViewGroup){
            ViewGroup group=(ViewGroup)parent;
            for(int i=group.getChildCount()-1;i>=0;i--){
                View child=group.getChildAt(i);
                if(child.getVisibility()!=VISIBLE)continue;
                float px=x+group.getScrollX()-child.getX(),py=y+group.getScrollY()-child.getY();
                if(px>=0&&py>=0&&px<child.getWidth()&&py<child.getHeight()
                    &&childCanScroll(child,px,py,direction))return true;
            }
        }
        return parent!=this&&parent.canScrollHorizontally(direction);
    }
    @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                anchorX=e.getX();anchorY=e.getY();dragging=childDrag=false;
                if(velocity!=null)velocity.recycle();
                velocity=VelocityTracker.obtain();velocity.addMovement(e);break;
            case MotionEvent.ACTION_MOVE:
                if(childDrag||getChildCount()<2)return false;
                float dx=e.getX()-anchorX,dy=e.getY()-anchorY;
                if(!dragging&&Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){
                    childDrag=true;return false;
                }
                if(!dragging&&Math.abs(dx)>slop&&Math.abs(dx)>1.35f*Math.abs(dy)){
                    int dir=dx<0?1:-1;
                    if(childCanScroll(this,anchorX,anchorY,dir)||!canScrollHorizontally(dir)){
                        childDrag=true;return false;
                    }
                    dragging=true;if(scroll!=null)scroll.cancel();
                    getParent().requestDisallowInterceptTouchEvent(true);
                    if(velocity!=null)velocity.addMovement(e);
                    moveBy(-dx/Math.max(1,getWidth()));
                }
                return dragging;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:release();break;
        }
        return false;
    }
    private void moveBy(float delta){reposition(Math.max(0,Math.min(getChildCount()-1,active+delta)));}
    void release(){if(velocity!=null){velocity.recycle();velocity=null;}dragging=childDrag=false;}
    @Override protected void onDetachedFromWindow(){
        release();
        if(scroll!=null){scroll.cancel();scroll=null;}
        visual=active;super.onDetachedFromWindow();
    }
    // This view intercepts scroll gestures only. Taps go to child controls and actions above expose paging.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!dragging)return super.onTouchEvent(e);
        if(velocity!=null)velocity.addMovement(e);
        float delta=(anchorX-e.getX())/Math.max(1,getWidth());
        if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
            moveBy(delta);
        }else if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){
            float speed=0;if(velocity!=null){velocity.computeCurrentVelocity(1000);speed=-velocity.getXVelocity();}
            int target=active;
            if(e.getActionMasked()==MotionEvent.ACTION_UP&&(Math.abs(delta)>.23f||Math.abs(speed)>dp(490))){
                target+=Math.abs(speed)>dp(490)?(speed>0?1:-1):(delta>0?1:-1);
            }
            release();go(target);
        }return true;
    }
}
