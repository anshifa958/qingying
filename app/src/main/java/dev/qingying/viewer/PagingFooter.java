package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import static dev.qingying.viewer.Ui.*;

/** A normal tappable footer, also requested once on a downward scroll near the end of its list. */
final class PagingFooter implements View.OnAttachStateChangeListener,ViewTreeObserver.OnScrollChangedListener {
    private final LinearLayout list;
    private final TextView button;
    private final Runnable next;
    private ScrollView scroll;
    private boolean ready,pending;
    private int last;
    static void add(LinearLayout parent,String title,int size,int color,int height,Runnable next){
        new PagingFooter(parent,title,size,color,height,next);
    }
    private PagingFooter(LinearLayout parent,String title,int size,int color,int height,Runnable callback){
        list=parent;next=callback;
        button=label(parent.getContext(),title,size,color);
        click(button,this::load);button.addOnAttachStateChangeListener(this);
        parent.addView(button,lin(M,dp(height)));
    }
    @Override public void onViewAttachedToWindow(View v){
        for(ViewParent p=v.getParent();p!=null;p=p.getParent()){
            if(p instanceof ScrollView){scroll=(ScrollView)p;break;}
        }
        if(scroll==null)return;
        v.getViewTreeObserver().addOnScrollChangedListener(this);v.postOnAnimation(arm);
    }
    private final Runnable arm=()->{
        if(scroll!=null){last=scroll.getScrollY();ready=true;}
    };
    @Override public void onViewDetachedFromWindow(View v){
        if(v.getViewTreeObserver().isAlive())v.getViewTreeObserver().removeOnScrollChangedListener(this);
        v.removeCallbacks(arm);v.removeCallbacks(trigger);scroll=null;ready=pending=false;
    }
    private boolean nearEnd(){
        return scroll!=null&&button.isShown()&&button.hasWindowFocus()&&scroll.getHeight()>0
            &&scroll.getChildCount()>0&&scroll.getScrollY()+scroll.getHeight()+dp(155)>=scroll.getChildAt(0).getHeight();
    }
    @Override public void onScrollChanged(){
        if(!ready||scroll==null)return;
        int y=scroll.getScrollY();boolean down=y>last;last=y;
        if(!down||pending||!nearEnd())return;
        pending=true;button.postOnAnimation(trigger);
    }
    private final Runnable trigger=()->{pending=false;if(nearEnd())load();};
    private void load(){
        if(button.getParent()!=list)return;
        list.removeView(button);next.run();
    }
}
