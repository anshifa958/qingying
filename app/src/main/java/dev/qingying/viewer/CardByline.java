package dev.qingying.viewer;

import android.graphics.Rect;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;
import static dev.qingying.viewer.Ui.*;

/** Use feed dimensions first. Only visible cards with incomplete metadata need a lookup. */
final class CardByline extends LinearLayout implements ViewTreeObserver.OnPreDrawListener {
    private static final LruCache<String,Integer> known=new LruCache<>(768);
    private static final Map<String,ArrayList<WeakReference<CardByline>>> waiting=new LinkedHashMap<>();
    private static int active;
    private final Clip clip;
    private final String id;
    private final Rect bounds=new Rect();
    private boolean requested;
    private final ViewTreeObserver.OnScrollChangedListener deferredBadge=this::paintOffscreen;
    CardByline(MainActivity a,Clip v){
        super(a);clip=v;id=v.bv+"."+v.cid;
        setOrientation(HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);
        Integer cached=known.get(id);
        if(v.orientation==0&&cached!=null)v.orientation=cached;
        paint();
    }
    private void paint(){
        removeAllViews();setContentDescription(null);
        String tag=BadgePolicy.line(clip.orientation,clip.likes,clip.badge);
        if(tag.isEmpty())addView(icon(getContext(),"upmark",muted,15),lin(ux(29),M));
        else{
            TextView badge=label(getContext(),tag,11,WHITE);
            pad(badge,4,0,4,0);badge.setBackground(round(0xfffa9e60,2));
            badge.setMaxWidth(dp(125));addView(badge,lin(W,Math.max(ux(32),textRoom(getContext(),11))));
        }
        if(BadgePolicy.showAuthor(tag)){
            TextView author=text(getContext(),clip.author,12.25f,muted);
            pad(author,4,0,0,0);addView(author,weight(0,M));
        }else setContentDescription(tag+"，"+clip.author);
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        if(clip.orientation==0&&!requested&&!clip.bv.isEmpty()&&clip.kind.equals("video"))getViewTreeObserver().addOnPreDrawListener(this);
    }
    @Override protected void onDetachedFromWindow(){
        if(getViewTreeObserver().isAlive()){
            getViewTreeObserver().removeOnPreDrawListener(this);
            getViewTreeObserver().removeOnScrollChangedListener(deferredBadge);
        }
        super.onDetachedFromWindow();
    }
    private boolean exposed(){return isAttachedToWindow()&&isShown()&&getWidth()>0&&getGlobalVisibleRect(bounds);}
    private void resolved(int direction){
        clip.orientation=direction;
        if(direction!=2)return; // A landscape result never changes the text.
        // A late portrait tag can widen the likes label and displace the author. Apply it
        // offscreen or on the next bind, never while the user is reading this byline.
        if(exposed())getViewTreeObserver().addOnScrollChangedListener(deferredBadge);
        else paint();
    }
    private void paintOffscreen(){
        if(exposed())return;
        getViewTreeObserver().removeOnScrollChangedListener(deferredBadge);
        paint();
    }
    @Override public boolean onPreDraw(){
        if(!exposed()||requested)return true;
        requested=true;getViewTreeObserver().removeOnPreDrawListener(this);
        postDelayed(()->{
            if(!isAttachedToWindow())return;
            if(!exposed()){listenAgain();return;}
            Integer n=known.get(id);
            if(n!=null){resolved(n);return;}
            waiting.computeIfAbsent(id,k->new ArrayList<>()).add(new WeakReference<>(this));pump();
        },220);
        return true;
    }
    private void listenAgain(){
        requested=false;if(isAttachedToWindow())getViewTreeObserver().addOnPreDrawListener(this);
    }
    private static final Set<String> running=new HashSet<>();
    private static void pump(){
        if(active>=2)return;
        Iterator<Map.Entry<String,ArrayList<WeakReference<CardByline>>>> it=waiting.entrySet().iterator();
        while(it.hasNext()&&active<2){
            Map.Entry<String,ArrayList<WeakReference<CardByline>>> e=it.next();
            String key=e.getKey();if(running.contains(key))continue;
            Clip item=null;
            for(WeakReference<CardByline> ref:e.getValue()){
                CardByline v=ref.get();if(v!=null&&v.exposed()){item=v.clip;break;}
            }
            if(item==null){
                for(WeakReference<CardByline> ref:e.getValue()){
                    CardByline v=ref.get();if(v!=null)v.listenAgain();
                }
                it.remove();continue;
            }
            String bv=item.bv;long cid=item.cid;
            active++;running.add(key);
            Bili.load(()->Bili.orientation(bv,cid),n->done(key,n),s->done(key,0));
        }
    }
    private static void done(String key,int n){
        active--;running.remove(key);if(n>0)known.put(key,n);
        ArrayList<WeakReference<CardByline>> pending=waiting.remove(key);
        if(pending!=null&&n>0)for(WeakReference<CardByline> ref:pending){
            CardByline v=ref.get();
            if(v!=null&&v.isAttachedToWindow())v.resolved(n);
        }
        Bili.MAIN.postDelayed(CardByline::pump,180);
    }
}
