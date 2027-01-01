package dev.qingying.viewer;

import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import java.util.HashMap;
import java.util.concurrent.Future;

/** All occurrences of one token in a comment share one timeline. Only the file is shared across views. */
final class EmoteMotion implements View.OnAttachStateChangeListener,ViewTreeObserver.OnPreDrawListener,Drawable.Callback {
    private final View view;
    private final String url;
    private final Rect area=new Rect();
    private Future<?> job;
    private int version;
    private boolean used;
    Drawable image;

    EmoteMotion(TextView view,String url){
        this((View)view,url);
        view.addOnAttachStateChangeListener(this);
        if(view.isAttachedToWindow())onViewAttachedToWindow(view);
    }
    private EmoteMotion(View view,String url){this.view=view;this.url=url;}
    @Override public void onViewAttachedToWindow(View v){
        v.getViewTreeObserver().addOnPreDrawListener(this);
    }
    @Override public void onViewDetachedFromWindow(View v){
        v.getViewTreeObserver().removeOnPreDrawListener(this);
        release();
    }
    void dispose(){
        view.removeOnAttachStateChangeListener(this);
        if(view.isAttachedToWindow())view.getViewTreeObserver().removeOnPreDrawListener(this);
        release();
    }
    @Override public boolean onPreDraw(){
        if(!view.isShown()||view.getWindowVisibility()!=View.VISIBLE||!view.getGlobalVisibleRect(area)){
            release();
        }else start();
        return true;
    }
    private void start(){
        if(job!=null)return;
        int id=++version;
        job=Photos.thumbnail(view.getContext(),url,false,drawable->{
            if(id!=version||!(drawable instanceof Animatable animation))return;
            // Selectable TextView can reuse a cached hardware text block despite
            // Drawable invalidations. Only redraw this visible animated row in software.
            if(view instanceof TextView)view.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
            image=drawable;drawable.setCallback(this);animation.start();view.invalidate();
        });
    }
    private void release(){
        if(job==null)return;
        version++;job.cancel(true);job=null;
        if(image!=null){
            ((Animatable)image).stop();
            image.setCallback(null);image=null;
            Bili.MAIN.removeCallbacksAndMessages(this);
            if(view instanceof TextView)view.setLayerType(View.LAYER_TYPE_NONE,null);
            view.invalidate();
        }
    }
    @Override public void invalidateDrawable(Drawable d){if(d==image)view.invalidate();}
    @Override public void scheduleDrawable(Drawable d,Runnable r,long when){
        if(d==image)Bili.MAIN.postAtTime(r,this,when);
    }
    @Override public void unscheduleDrawable(Drawable d,Runnable r){Bili.MAIN.removeCallbacks(r,this);}

    /** Share each visible animation across all lanes. Measuring rejected lines never starts a decoder. */
    static final class Lanes {
        private final View view;
        private final HashMap<String,EmoteMotion> active=new HashMap<>();
        Lanes(View view){this.view=view;}
        Drawable frame(String url){
            EmoteMotion motion=active.computeIfAbsent(url,key->new EmoteMotion(view,key));
            motion.used=true;
            motion.start();
            return motion.image;
        }
        void finish(){
            if(active.isEmpty())return;
            active.values().removeIf(motion->{
                if(motion.used){motion.used=false;return false;}
                motion.release();return true;
            });
        }
        void clear(){
            for(EmoteMotion motion:active.values())motion.release();
            active.clear();
        }
    }
}
