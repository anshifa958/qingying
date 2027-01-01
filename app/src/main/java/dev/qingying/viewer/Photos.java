package dev.qingying.viewer;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.util.LruCache;
import android.widget.ImageView;
import android.view.ViewTreeObserver;
import java.io.*;
import java.lang.ref.WeakReference;
import java.security.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** Bounded, per-URL coalesced cover cache. Never caches playback. */
final class Photos {
    private static final ExecutorService queue=Executors.newFixedThreadPool(5);
    private static final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(Math.min((int)(Runtime.getRuntime().maxMemory()/8),36*1024*1024)){
        protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    private static final Map<String,List<Consumer<Bitmap>>> listeners=new HashMap<>();
    // The first-frame bitmap alone loses the file type, and CDN paths may omit the extension.
    private static final Set<Bitmap> motionCandidates=Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    static boolean mayAnimate(Bitmap preview){return preview!=null&&motionCandidates.contains(preview);}
    private static final Object[] locks=new Object[64];
    static {for(int i=0;i<locks.length;i++)locks[i]=new Object();}
    private static final java.util.concurrent.atomic.AtomicInteger writes=new java.util.concurrent.atomic.AtomicInteger();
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
            try{made=read(app,key,file->bitmap(file,false));}catch(Exception ignored){}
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
    private interface Reader<T>{T decode(File file)throws IOException;}
    // Share the encoded file across sizes. Each view owns its decoder and animation timeline.
    private static <T> T read(Context c,String key,Reader<T> reader)throws Exception{
        int current=generation;
        synchronized(locks[key.hashCode()&(locks.length-1)]){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            File dir=dir(c),dest=new File(dir,digest(key)+".bin");
            if(dest.isFile()){
                try{
                    T local=reader.decode(dest);
                    if(local!=null)return local;
                }catch(IOException corrupt){/* replace unreadable cache entries */}
                dest.delete();
            }
            if(!dir.isDirectory())dir.mkdirs();
            File tmp=File.createTempFile("photo-",".tmp",dir);
            try{
                Bili.downloadImage(key,tmp);
                T result=reader.decode(tmp);
                if(result!=null&&current==generation&&tmp.renameTo(dest)){
                    if(writes.incrementAndGet()%24==0||dest.length()>1024*1024)trim(dir);
                }
                return result;
            }finally{tmp.delete();}
        }
    }
    static Drawable picture(Context c,String src,boolean full)throws Exception{
        return read(c,Clip.norm(src),file->decode(c,file,full));
    }
    // Private messages do not populate the shared thumbnail or disk cache.
    static Drawable chatPicture(Context c,String src,boolean full)throws Exception{
        File tmp=File.createTempFile("chat-",".tmp",c.getCacheDir());
        try{
            Bili.downloadImage(src,tmp);
            return decode(c,tmp,full);
        }finally{tmp.delete();}
    }
    private static Drawable decode(Context c,File file,boolean full)throws IOException{
        if(Build.VERSION.SDK_INT>=28)return modern(file,full);
        Bitmap image=bitmap(file,full);
        return image==null?null:new BitmapDrawable(c.getResources(),image);
    }
    static Future<?> thumbnail(Context context,String url,boolean chat,Consumer<Drawable> result){
        Context app=context.getApplicationContext();
        int current=generation;
        return queue.submit(()->{
            Drawable image;
            try{image=chat?chatPicture(app,url,false):picture(app,url,false);}
            catch(Exception ignored){image=null;}
            Drawable ready=image;
            if(!Thread.currentThread().isInterrupted())
                Bili.MAIN.post(()->result.accept(current==generation?ready:null));
        });
    }
    @android.annotation.TargetApi(28)
    private static Drawable modern(File file,boolean full)throws IOException{
        Drawable image=ImageDecoder.decodeDrawable(ImageDecoder.createSource(file),(decoder,info,source)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            decoder.setTargetSampleSize(sample(w,h,full));
        });
        if(image instanceof AnimatedImageDrawable animation)
            animation.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
        return image;
    }
    private static int sample(int w,int h,boolean full){
        if(w<=0||h<=0)throw new IllegalArgumentException("Invalid image dimensions");
        int size=1,max=full?3000:Math.min(1050,Math.max(600,Ui.dp(325)));
        while(Math.max(h,w)/size>max||(long)w*h/size/size>(full?3000000L:1000000L))size*=2;
        return size;
    }
    private static Bitmap bitmap(File f,boolean full){
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(f.getPath(),o);
        if(o.outWidth<1||o.outHeight<1)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=sample(o.outWidth,o.outHeight,full);
        Bitmap preview=BitmapFactory.decodeFile(f.getPath(),o);
        if(preview!=null&&("image/gif".equals(o.outMimeType)||"image/webp".equals(o.outMimeType)))
            motionCandidates.add(preview);
        return preview;
    }
    static String digest(String s)throws Exception{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
        StringBuilder b=new StringBuilder();for(byte x:hash)b.append(Integer.toHexString((x&255)+256).substring(1));return b.toString();
    }
    static File dir(Context c){return new File(c.getCacheDir(),"thumbnails");}
    private static void trim(File dir){
        File[] fs=dir.listFiles((d,name)->name.endsWith(".bin"));if(fs==null)return;
        Arrays.sort(fs,Comparator.comparingLong(File::lastModified));long len=0;
        for(File f:fs)len+=f.length();
        for(File f:fs){if(len<80L*1024*1024)break;long n=f.length();if(f.delete())len-=n;}
    }
    static long used(Context c){long n=0;File[] fs=dir(c).listFiles();if(fs!=null)for(File f:fs)n+=f.length();return n;}
    static void clear(Context c){generation++;cache.evictAll();File[] fs=dir(c).listFiles();if(fs!=null)for(File f:fs)if(f.getName().endsWith(".bin"))f.delete();}
    static void lowMemory(){cache.evictAll();}
}
