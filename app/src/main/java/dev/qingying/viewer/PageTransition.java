package dev.qingying.viewer;

import android.animation.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.view.animation.*;
import static dev.qingying.viewer.Ui.*;

/** One timeline for both pages. A back press during entry can run the same timeline backwards. */
final class PageTransition extends AnimatorListenerAdapter {
    private final MainActivity a;
    private final Page base,front;
    private final ValueAnimator animator=ValueAnimator.ofFloat(0,1);
    private final boolean video;
    private final ColorDrawable shade=new ColorDrawable(Color.BLACK);
    private final ColorDrawable status=new ColorDrawable(Color.BLACK);
    private final int width;
    private final ViewOutlineProvider outline;
    private final boolean clipped;
    private boolean returning;
    private Runnable complete;

    PageTransition(MainActivity a,Page base,Page front){
        this.a=a;this.base=base;this.front=front;
        outline=front.getOutlineProvider();clipped=front.getClipToOutline();
        width=a.stack.getWidth()-a.stack.getPaddingLeft()-a.stack.getPaddingRight();
        video=front instanceof VideoPage;
        if(video){
            animator.setDuration(210);
            animator.setInterpolator(new AccelerateDecelerateInterpolator());
        }else{
            animator.setDuration(320);
            animator.setInterpolator(new PathInterpolator(.18f,.72f,.26f,1));
            base.getOverlay().add(shade);
            front.setOutlineProvider(new ViewOutlineProvider(){
                @Override public void getOutline(View view,Outline edge){
                    int radius=Math.min(dp(22),Math.round(view.getTranslationX()*.4f));
                    edge.setRoundRect(0,0,view.getWidth()+radius,view.getHeight(),radius);
                }
            });
            front.setClipToOutline(true);
        }
        if(video||base instanceof VideoPage)a.root.setBackgroundColor(paper);
        a.root.getOverlay().add(status);
        animator.addUpdateListener(v->place((float)v.getAnimatedValue()));
        animator.addListener(this);
    }
    private void place(float progress){
        int x=Math.round(width*(1-progress));
        front.setTranslationX(x);
        if(video)base.setTranslationX(x-width);
        else{
            front.invalidateOutline();
            shade.setBounds(0,0,width,base.getHeight());shade.setAlpha(Math.round(72*progress));
            if(!(base instanceof VideoPage))status.setAlpha(shade.getAlpha());
        }
        int left=video&&!(base instanceof VideoPage)?x:0;
        status.setBounds(left,0,video?width:x,a.stack.getPaddingTop());
    }
    void start(boolean back,Runnable done){
        returning=back;complete=done;
        if(back&&!video){
            animator.setDuration(260);
            animator.setInterpolator(new PathInterpolator(.64f,0,.8f,.5f));
        }
        place(back?1:0);
        if(back)animator.reverse();else animator.start();
    }
    boolean canReverse(Page previous,Page current){
        return !returning&&previous==base&&current==front;
    }
    void reverse(Runnable done){
        returning=true;complete=done;
        if(video||base instanceof VideoPage)a.root.setBackgroundColor(paper);
        animator.reverse();
    }
    void finish(){animator.end();}
    @Override public void onAnimationEnd(Animator animation){
        front.setTranslationX(0);base.setTranslationX(0);
        if(!video){front.setOutlineProvider(outline);front.setClipToOutline(clipped);}
        base.getOverlay().remove(shade);a.root.getOverlay().remove(status);
        if(video||base instanceof VideoPage)a.root.setBackgroundColor(a.current() instanceof VideoPage?Color.BLACK:paper);
        complete.run();
    }
}
