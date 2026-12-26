package dev.qingying.viewer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.*;
import android.widget.*;
import static dev.qingying.viewer.Ui.*;

/** Observe gestures before clickable descendants. A horizontal swipe still belongs to the deck. */
final class PullScroll extends ScrollView {
    final int slop;
    float x,y,dy;
    boolean candidate,pulling;
    Runnable onRefresh;
    interface PullIndicator {void move(float fraction);}
    PullIndicator indicator;
    TextView hint;
    private LinearLayout body;
    private LinearLayout anchoredRows;
    private int distance;
    PullScroll(Context c){
        super(c);setVerticalScrollBarEnabled(false);setOverScrollMode(OVER_SCROLL_NEVER);
        slop=ViewConfiguration.get(c).getScaledTouchSlop();
    }
    void setup(LinearLayout content,int index,Runnable refresh){
        body=content;
        onRefresh=refresh;hint=label(getContext(),"下拉刷新",12.5f,sub);
        hint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        content.addView(hint,index,lin(M,0));
    }
    void keepVisibleRow(LinearLayout rows){anchoredRows=rows;}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        // An asynchronously resolved quote or a late creator rail above the
        // viewport must not displace the post currently being read.
        View anchor=null;int oldTop=0,y=getScrollY();
        if(anchoredRows!=null&&y>0&&y>=anchoredRows.getTop()){
            int local=y-anchoredRows.getTop();
            for(int i=0;i<anchoredRows.getChildCount();i++){
                View child=anchoredRows.getChildAt(i);
                if(child.getBottom()>local){
                    anchor=child;oldTop=anchoredRows.getTop()+child.getTop();break;
                }
            }
        }
        super.onLayout(changed,l,t,r,b);
        if(anchor!=null&&anchor.getParent()==anchoredRows){
            int delta=anchoredRows.getTop()+anchor.getTop()-oldTop;
            if(delta!=0)scrollTo(0,y+delta);
        }
    }
    // Move the existing display list. Changing the height of the first child on each
    // touch or animation frame would measure every row and change the scroll range.
    void stretch(int height){
        if(body==null||height==distance)return;
        distance=height;body.setTranslationY(distance);invalidate();
    }
    @Override protected void dispatchDraw(Canvas canvas){
        super.dispatchDraw(canvas);
        if(distance==0)return;
        int top=hint.getTop(),state=canvas.save();
        canvas.clipRect(0,top,getWidth(),top+distance);
        Paint paint=hint.getPaint();int color=paint.getColor();
        boolean ready=pulling&&dy>=dp(84);
        paint.setColor(ready?PINK:muted);
        String text=ready?"松开刷新":"下拉刷新";
        canvas.drawText(text,(getWidth()-paint.measureText(text))/2,
            top+(distance-paint.ascent()-paint.descent())/2f,paint);
        paint.setColor(color);canvas.restoreToCount(state);
    }
    android.animation.ValueAnimator animator;
    void reset(){
        if(animator!=null)animator.cancel();
        int h=distance;if(h<=0)return;
        animator=android.animation.ValueAnimator.ofInt(h,0);
        animator.addUpdateListener(f->stretch((int)f.getAnimatedValue()));
        animator.setDuration(175);animator.start();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(animator!=null)animator.cancel();stretch(0);
            candidate=hint!=null&&!canScrollVertically(-1);pulling=false;
            x=e.getX();y=e.getY();dy=0;
        }else if(action==MotionEvent.ACTION_MOVE&&candidate){
            float dx=Math.abs(e.getX()-x);dy=e.getY()-y;
            if(!pulling&&(dx>slop&&dx>Math.abs(dy)||dy< -slop||canScrollVertically(-1)))candidate=false;
            if(candidate&&!pulling&&dy>slop&&dy>dx*1.25f){
                pulling=true;getParent().requestDisallowInterceptTouchEvent(true);
                MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);cancel.recycle();
            }
            if(pulling){
                if(indicator!=null)indicator.move(Math.max(0,dy)/dp(84));
                else stretch(Math.min(dp(82),Math.round(Math.max(0,dy-slop)*.51f)));
                return true;
            }
        }else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            candidate=false;
            if(pulling){
                pulling=false;getParent().requestDisallowInterceptTouchEvent(false);
                if(action==MotionEvent.ACTION_UP&&dy>=dp(84)&&onRefresh!=null)onRefresh.run();
                if(indicator!=null)indicator.move(0);
                reset();return true;
            }
        }
        return super.dispatchTouchEvent(e);
    }
}
