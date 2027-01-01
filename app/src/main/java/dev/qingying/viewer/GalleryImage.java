package dev.qingying.viewer;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.*;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import java.util.concurrent.Future;

/** Each visible picture has its own animation. Hidden pages and neighbors stay paused. */
class GalleryImage extends ImageView {
    private boolean visible;
    GalleryImage(Context c){super(c);}
    @Override public void setImageDrawable(Drawable next){
        if(getDrawable() instanceof Animatable old)old.stop();
        super.setImageDrawable(next);
        if(visible&&next instanceof Animatable animation)animation.start();
    }
    @Override public void onVisibilityAggregated(boolean shown){
        super.onVisibilityAggregated(shown);
        visible=shown;
        if(getDrawable() instanceof Animatable animation){
            if(shown)animation.start();else animation.stop();
        }
    }
    @Override protected void onDetachedFromWindow(){
        visible=false;
        if(getDrawable() instanceof Animatable animation)animation.stop();
        super.onDetachedFromWindow();
    }

    /** Scrolling outside a ScrollView's clip doesn't change aggregated visibility. */
    static final class Tile extends GalleryImage implements ViewTreeObserver.OnPreDrawListener {
        private final String url;
        private final boolean chat;
        private final Rect bounds=new Rect();
        private Future<?> request;
        private int version;
        Tile(Context c,String url){this(c,url,false);}
        Tile(Context c,String url,boolean chat){
            super(c);this.url=url;this.chat=chat;
            setScaleType(chat?ScaleType.FIT_CENTER:ScaleType.CENTER_CROP);setBackgroundColor(Ui.faint);
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            getViewTreeObserver().addOnPreDrawListener(this);
        }
        @Override protected void onDetachedFromWindow(){
            getViewTreeObserver().removeOnPreDrawListener(this);
            release();super.onDetachedFromWindow();
        }
        @Override public void onVisibilityAggregated(boolean shown){
            super.onVisibilityAggregated(shown);
            if(!shown)release();
        }
        private void release(){
            if(request==null)return;
            version++;request.cancel(true);request=null;setImageDrawable(null);
        }
        @Override public boolean onPreDraw(){
            if(!isShown()||!getGlobalVisibleRect(bounds))release();
            else if(request==null){
                int id=++version;
                request=Photos.thumbnail(getContext(),url,chat,image->{
                    if(id==version)setImageDrawable(image);
                });
            }
            return true;
        }
    }
}
