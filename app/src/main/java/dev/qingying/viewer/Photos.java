package dev.qingying.viewer;

import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.widget.ImageView;
import android.view.ViewTreeObserver;
import java.io.*;
import java.lang.ref.WeakReference;
import java.security.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/** Bounded, per-URL coalesced cover cache. Never caches playback. */
final class Photos {
    private static final ExecutorService queue=Executors.newFixedThreadPool(5);
    private static final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(Math.min((int)(Runtime.getRuntime().maxMemory()/8),36*1024*1024)){
        protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    private static final Map<String,List<Consumer<Bitmap>>> listeners=new HashMap<>();
    private static int writes;
    private static volatile int generation;
    /** Views in a long discussion can stay attached for many screens. Drop offscreen image
     * references separately from the byte-limited shared cache. Only the UI thread owns this set. */
    private static final Set<Cover> loaded=Collections.newSetFromMap(new WeakHashMap<>());
    private static int checks;
    private static void track(Cover cover){
        loaded.add(cover);
        if(loaded.size()<22||++checks%5!=0)return;
        for(Iterator<Cover> it=loaded.iterator();it.hasNext();){
            Cover candidate=it.next();
            if(candidate==cover||candidate.isShown()&&candidate.getGlobalVisibleRect(candidate.area))continue;
            it.remove();candidate.drop();
        }
    }
    static ImageView make(Context c,String url){return new Cover(c,url);}
    static void whenVisible(ImageView image,Runnable callback){
        Cover cover=(Cover)image;cover.visible=callback;cover.watch();
    }
    /** Delay network work until the view first reaches a visible part of its scroll container. */
    private static final class Cover extends ImageView implements ViewTreeObserver.OnPreDrawListener {
        private String src;
        private final Rect area=new Rect();
        private boolean requested,observing;
        private Runnable visible;
        Cover(Context c,String s){
            super(c);src=s;setScaleType(ScaleType.CENTER_CROP);setBackgroundColor(Ui.faint);
        }
        private void watch(){
            if(!isAttachedToWindow()||observing||!isShown())return;
            if(visible==null&&(requested||src==null||src.isEmpty()))return;
            getViewTreeObserver().addOnPreDrawListener(this);observing=true;
        }
        private void unwatch(){
            if(observing&&getViewTreeObserver().isAlive())getViewTreeObserver().removeOnPreDrawListener(this);
            observing=false;
        }
        private void drop(){
            requested=false;setTag(null);animate().cancel();setImageDrawable(null);watch();
        }
        private void received(String source){
            src=source;requested=true;if(visible==null)unwatch();track(this);
        }
        @Override public void onVisibilityAggregated(boolean shown){
            super.onVisibilityAggregated(shown);
            if(shown)watch();else unwatch();
        }
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();watch();}
        @Override protected void onDetachedFromWindow(){
            unwatch();loaded.remove(this);requested=false;setTag(null);setImageDrawable(null);
            super.onDetachedFromWindow();
        }
        @Override public boolean onPreDraw(){
            if(getWidth()<1||getHeight()<1||!getGlobalVisibleRect(area)||!isShown())return true;
            Runnable callback=visible;visible=null;unwatch();
            if(!requested&&src!=null&&!src.isEmpty())bind(this,src);
            if(callback!=null)callback.run();
            return true;
        }
    }
    static void bind(ImageView v,String src){
        String key=Clip.norm(src);
        if(v instanceof Cover)((Cover)v).received(key);
        v.setTag(key);v.animate().cancel();v.setAlpha(1f);v.setImageAlpha(255);v.setImageDrawable(null);
        if(key.isEmpty())return;
        Bitmap bm=cache.get(key);if(bm!=null){v.setImageBitmap(bm);return;}
        WeakReference<ImageView> target=new WeakReference<>(v);
        fetch(v.getContext(),key,bitmap->{
            ImageView iv=target.get();
            if(bitmap!=null&&iv!=null&&key.equals(iv.getTag())){
                iv.setImageBitmap(bitmap);if(iv.isShown())Ui.fade(iv);
            }
        });
    }
    static Bitmap cached(String key){return cache.get(key);}
    static void fetch(Context context,String key,Consumer<Bitmap> result){
        Bitmap cached=cache.get(key);if(cached!=null){result.accept(cached);return;}
        if(listeners.containsKey(key)){listeners.get(key).add(result);return;}
        ArrayList<Consumer<Bitmap>> wait=new ArrayList<>();wait.add(result);listeners.put(key,wait);
        Context app=context.getApplicationContext();int current=generation;
        queue.submit(()->{
            Bitmap made=null;
            try{
                File dir=dir(app);
                if(!dir.isDirectory())dir.mkdirs();
                File dest=new File(dir,digest(key)+".bin");
                if(dest.isFile())made=decode(dest,null);
                if(made==null){
                    byte[] b=Bili.imageBytes(key);made=decode(null,b);
                    if(made!=null&&current==generation){
                        try(FileOutputStream f=new FileOutputStream(dest)){f.write(b);}
                        if(++writes%24==0)trim(dir);
                    }
                }
            }catch(Exception ignored){}
            final Bitmap ready=made;
            Bili.MAIN.post(()->{
                List<Consumer<Bitmap>> all=listeners.remove(key);
                if(all==null)return;
                Bitmap bitmap=current==generation?ready:null;
                if(bitmap!=null)cache.put(key,bitmap);
                for(Consumer<Bitmap> callback:all)callback.accept(bitmap);
            });
        });
    }
    static Bitmap full(Context c,String src)throws Exception{
        String key=Clip.norm(src);File file=new File(dir(c),digest(key)+".bin");
        if(file.isFile()){
            Bitmap local=decode(file,null,true);if(local!=null)return local;
        }
        return decode(null,Bili.imageBytes(key),true);
    }
    static Bitmap decode(File f,byte[] content){return decode(f,content,false);}
    private static Bitmap decode(File f,byte[] content,boolean full){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        if(f==null)BitmapFactory.decodeByteArray(content,0,content.length,o);else BitmapFactory.decodeFile(f.toString(),o);
        if(o.outWidth<=0||o.outHeight<=0||o.outWidth>16000||o.outHeight>16000)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        int max=full?3000:Math.min(1050,Math.max(600,Ui.dp(325)));
        while(Math.max(o.outHeight,o.outWidth)/o.inSampleSize>max||
              (long)o.outWidth*o.outHeight/o.inSampleSize/o.inSampleSize>(full?3000000L:1000000L))o.inSampleSize*=2;
        return f==null?BitmapFactory.decodeByteArray(content,0,content.length,o):BitmapFactory.decodeFile(f.toString(),o);
    }
    static String digest(String s)throws Exception{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
        StringBuilder b=new StringBuilder();for(byte x:hash)b.append(Integer.toHexString((x&255)+256).substring(1));return b.toString();
    }
    static File dir(Context c){return new File(c.getCacheDir(),"thumbnails");}
    private static void trim(File dir){
        File[] fs=dir.listFiles();if(fs==null)return;
        Arrays.sort(fs,Comparator.comparingLong(File::lastModified));long len=0;
        for(File f:fs)len+=f.length();
        for(File f:fs){if(len<80L*1024*1024)break;long n=f.length();if(f.delete())len-=n;}
    }
    static long used(Context c){long n=0;File[] fs=dir(c).listFiles();if(fs!=null)for(File f:fs)n+=f.length();return n;}
    static void clear(Context c){generation++;cache.evictAll();File[] fs=dir(c).listFiles();if(fs!=null)for(File f:fs)if(f.getName().endsWith(".bin"))f.delete();}
    static void lowMemory(){cache.evictAll();}
}
