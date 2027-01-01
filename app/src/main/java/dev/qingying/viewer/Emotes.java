package dev.qingying.viewer;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.*;
import android.text.style.ReplacementSpan;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Only literal service-provided tokens are replaced. Keep the original text for copying and filtering. */
final class Emotes {
    private static final Pattern TOKEN=Pattern.compile("\\[[^\\[\\]\\r\\n]{1,50}\\]");
    private static final Map<String,EmoteSource> standard=new HashMap<>();
    private static final ArrayList<Runnable> waiting=new ArrayList<>();
    private static boolean loading;
    private static long retryAfter;
    private static String url(JSONObject obj){
        return url(obj,"url");
    }
    private static String url(JSONObject obj,String field){
        String s=Clip.norm(Clip.field(obj,field));
        return s.length()<512&&s.startsWith("https://")?s:"";
    }
    private static EmoteSource source(JSONObject entry){
        if(entry==null)return null;
        String still=url(entry),motion=animation(entry);
        return still.isEmpty()&&motion.isEmpty()?null:new EmoteSource(still,motion);
    }
    static Map<String,EmoteSource> read(JSONObject entries){
        if(entries==null)return Collections.emptyMap();
        Map<String,EmoteSource> result=new HashMap<>();
        Iterator<String> keys=entries.keys();
        for(int i=0;i<64&&keys.hasNext();i++){
            String key=keys.next();EmoteSource icon=source(entries.optJSONObject(key));
            if(icon!=null&&TOKEN.matcher(key).matches())result.put(key,icon);
        }
        return result;
    }
    static Map<String,EmoteSource> nodes(JSONArray nodes){
        if(nodes==null)return Collections.emptyMap();
        Map<String,EmoteSource> icons=new HashMap<>();
        for(int i=0;i<nodes.length()&&icons.size()<64;i++){
            JSONObject node=nodes.optJSONObject(i);
            JSONObject emoji=node==null?null:node.optJSONObject("emoji");
            if(emoji==null)continue;
            String token=Clip.or(Clip.field(emoji,"text"),Clip.field(node,"text"));
            EmoteSource icon=source(emoji);
            if(icon!=null&&TOKEN.matcher(token).matches())icons.put(token,icon);
        }
        return icons;
    }
    static Map<String,EmoteSource> live(String text,JSONArray style){
        if(style==null||text.indexOf('[')<0)return Collections.emptyMap();
        EmoteSource single=source(style.optJSONObject(13));
        if(single!=null&&TOKEN.matcher(text).matches())return Collections.singletonMap(text,single);
        JSONObject rich=style.optJSONObject(15);
        if(rich==null)return Collections.emptyMap();
        JSONObject extra=rich.optJSONObject("extra");
        if(extra==null){
            String raw=Clip.field(rich,"extra");
            if(raw.length()>16384||!raw.contains("emots"))return Collections.emptyMap();
            try{extra=new JSONObject(raw);}catch(JSONException ignored){return Collections.emptyMap();}
        }
        return read(extra.optJSONObject("emots"));
    }
    private static void ready(){
        loading=false;
        if(standard.isEmpty())retryAfter=android.os.SystemClock.uptimeMillis()+60000;
        ArrayList<Runnable> pending=new ArrayList<>(waiting);waiting.clear();
        for(Runnable task:pending)task.run();
    }
    private static void catalogue(Runnable finished){
        if(!standard.isEmpty()||android.os.SystemClock.uptimeMillis()<retryAfter){finished.run();return;}
        if(waiting.size()<256)waiting.add(finished);else{finished.run();return;}
        if(loading)return;
        loading=true;
        Bili.load(()->Bili.raw("/x/emote/package?business=reply&ids=1,2",null,null)
            .getJSONObject("data").getJSONArray("packages"),packs->{
            for(int p=0;p<packs.length();p++){
                JSONObject pack=packs.optJSONObject(p);if(pack==null)continue;
                JSONArray list=pack.optJSONArray("emote");
                for(int i=0;list!=null&&i<list.length()&&i<512;i++){
                    JSONObject entry=list.optJSONObject(i);String name=Clip.field(entry,"text");
                    EmoteSource icon=source(entry);
                    if(icon!=null&&TOKEN.matcher(name).matches())standard.put(name,icon);
                }
            }
            ready();
        },s->ready());
    }
    private static EmoteSource lookup(Map<String,EmoteSource> local,String token){
        EmoteSource entry=local==null?null:local.get(token),pack=standard.get(token);
        if(entry==null)return pack;
        // Identical names in unrelated packs must not inherit each other's artwork.
        if(entry.motion().isEmpty()&&pack!=null&&!pack.motion().isEmpty()&&
                TextUtils.equals(android.net.Uri.parse(entry.still()).getPath(),android.net.Uri.parse(pack.still()).getPath()))
            return pack;
        return entry;
    }
    static String animation(JSONObject entry){
        String gif=url(entry,"gif_url");
        if(!gif.isEmpty())return gif;
        String src=url(entry);
        String path=android.net.Uri.parse(src).getPath();
        if(path==null)return "";
        path=path.toLowerCase(Locale.ROOT);
        return path.endsWith(".gif")||path.endsWith(".webp")?src:"";
    }
    private static String motion(EmoteSource icon,Bitmap bitmap){
        if(Build.VERSION.SDK_INT<28)return "";
        if(!icon.motion().isEmpty())return icon.motion();
        return Photos.mayAnimate(bitmap)?icon.preview():"";
    }
    static void unbind(TextView view){
        if(view.getText() instanceof Spanned text)
            for(Sticker sticker:text.getSpans(0,text.length(),Sticker.class))
                if(sticker.player!=null)sticker.player.dispose();
    }
    static void bind(TextView view,int skip,Map<String,EmoteSource> local){
        CharSequence text=view.getText();
        if(skip>=text.length()||TextUtils.indexOf(text,'[',skip)<0)return;
        Matcher m=TOKEN.matcher(text).region(skip,text.length());
        HashMap<String,List<int[]>> ranges=new HashMap<>();
        for(int n=0;m.find()&&n<64;n++)ranges.computeIfAbsent(m.group(),key->new ArrayList<>()).add(new int[]{m.start(),m.end()});
        WeakReference<TextView> weak=new WeakReference<>(view);
        if(!(text instanceof Spannable))view.setText(text,TextView.BufferType.SPANNABLE);
        WeakReference<CharSequence> original=new WeakReference<>(view.getText());
        Context app=view.getContext().getApplicationContext();
        for(String token:ranges.keySet()){
            EmoteSource provided=lookup(local,token);
            Runnable load=()->{
                EmoteSource icon=lookup(local,token);
                if(icon==null)return;
                Photos.fetch(app,icon.preview(),bm->{
                    String motion=motion(icon,bm);
                    TextView target=weak.get();
                    if(target==null||bm==null&&motion.isEmpty()||original.get()!=target.getText())return;
                    // A late emoji must not reset an active selection or its handles.
                    if(!(target.getText() instanceof Spannable rich))return;
                    EmoteMotion player=motion.isEmpty()?null:new EmoteMotion(target,motion);
                    for(int[] range:ranges.get(token))rich.setSpan(new Sticker(bm,player),range[0],range[1],Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                });
            };
            // The built-in packs may supply a GIF even if the reply contained only the still URL.
            if(provided==null||provided.motion().isEmpty())catalogue(load);
            else load.run();
        }
    }
    private static final class Sticker extends ReplacementSpan {
        final Bitmap image;
        final EmoteMotion player;
        final RectF box=new RectF();
        Sticker(Bitmap b,EmoteMotion player){image=b;this.player=player;}
        private float extent(Paint p){return p.getTextSize()*(player==null?1.24f:1.5f);}
        @Override public int getSize(Paint p,CharSequence value,int start,int end,Paint.FontMetricsInt fm){
            int size=Math.round(extent(p));
            if(fm!=null){
                fm.ascent=Math.min(fm.ascent,Math.round(-size*.8f));fm.descent=Math.max(fm.descent,size+fm.ascent);
                fm.top=Math.min(fm.top,fm.ascent);fm.bottom=Math.max(fm.bottom,fm.descent);
            }
            return size;
        }
        @Override public void draw(Canvas c,CharSequence s,int first,int end,float x,int top,int y,int bottom,Paint p){
            float size=extent(p);
            Drawable frame=player==null?null:player.image;
            if(frame!=null){
                int state=c.save();
                c.translate(x,y-size*.8f);
                frame.setBounds(0,0,Math.round(size),Math.round(size));frame.draw(c);
                c.restoreToCount(state);
            }else if(image!=null){
                box.set(x,y-size*.8f,x+size,y+size*.2f);c.drawBitmap(image,null,box,p);
            }else{
                int state=c.save();
                c.translate(x,0);c.scale(size/Math.max(1,p.measureText(s,first,end)),1);
                c.drawText(s,first,end,0,y,p);c.restoreToCount(state);
            }
        }
    }
    static void preload(Context context,List<DmPacket.Line> lines){
        Set<String> tokens=new LinkedHashSet<>();
        for(DmPacket.Line line:lines){
            if(line.text.indexOf('[')<0)continue;
            Matcher m=TOKEN.matcher(line.text);
            while(m.find()&&tokens.size()<56)tokens.add(m.group());
            if(tokens.size()>=56)break;
        }
        if(tokens.isEmpty())return;
        Context app=context.getApplicationContext();
        catalogue(()->{
            for(String token:tokens){
                EmoteSource src=standard.get(token);if(src!=null)Photos.fetch(app,src.preview(),b->{});
            }
        });
    }

    /** Measure once at admission. An image arriving mid-flight never changes the lane or scroll speed. */
    static final class Run {
        final String text;
        final ArrayList<Icon> icons=new ArrayList<>();
        float width;
        private static final class Icon {
            int start,end;float x;
            final RectF rect=new RectF();
            Bitmap bitmap;
            String motion="";
            float slot;
            void load(Context app,EmoteSource src){
                motion=motion(src,null);
                Photos.fetch(app,src.preview(),b->{bitmap=b;motion=motion(src,b);});
            }
        }
        Run(Context context,String text,Paint pen,Map<String,EmoteSource> local,boolean offline){
            this.text=text;
            int pos=0;Matcher m=TOKEN.matcher(text);
            while(m.find()&&icons.size()<16){
                String token=m.group();
                EmoteSource src=lookup(local,token);
                boolean pending=!offline&&loading&&(src==null||src.motion().isEmpty());
                if(src==null&&!pending)continue;
                Bitmap bitmap=src==null?null:Photos.cached(src.preview());
                if(bitmap==null&&offline)continue;
                Icon icon=new Icon();icon.start=m.start();icon.end=m.end();
                width+=pen.measureText(text,pos,m.start());icon.x=width;pos=m.end();
                icon.slot=src==null?pen.measureText(token):pen.getTextSize()*1.18f;
                width+=icon.slot;icons.add(icon);
                if(offline){icon.bitmap=bitmap;continue;}
                Context app=context.getApplicationContext();
                if(pending)catalogue(()->{
                    EmoteSource resolved=lookup(local,token);
                    if(resolved!=null)icon.load(app,resolved);
                });
                else icon.load(app,src);
            }
            width+=pen.measureText(text,pos,text.length());
        }
        void draw(Canvas c,float x,float y,Paint paint,EmoteMotion.Lanes animations){
            float from=x,sz=paint.getTextSize()*1.18f;
            int at=0;
            for(int i=0;i<icons.size();i++){
                Icon icon=icons.get(i);float left=x+icon.x+(icon.slot-sz)*.5f;
                if(at<icon.start)c.drawText(text,at,icon.start,from,y,paint);
                Drawable frame=animations==null||icon.motion.isEmpty()||left+sz<0||left>c.getWidth()
                    ?null:animations.frame(icon.motion);
                if(frame!=null){
                    if(paint.getStyle()==Paint.Style.FILL){
                        int state=c.save();c.translate(left,y-sz*.78f);
                        frame.setAlpha(paint.getAlpha());frame.setBounds(0,0,Math.round(sz),Math.round(sz));
                        frame.draw(c);c.restoreToCount(state);
                    }
                }else if(icon.bitmap==null){
                    float scale=paint.getTextScaleX();
                    paint.setTextScaleX(scale*icon.slot/Math.max(1,paint.measureText(text,icon.start,icon.end)));
                    c.drawText(text,icon.start,icon.end,x+icon.x,y,paint);paint.setTextScaleX(scale);
                }else if(paint.getStyle()==Paint.Style.FILL){
                    icon.rect.set(left,y-sz*.78f,left+sz,y+sz*.22f);c.drawBitmap(icon.bitmap,null,icon.rect,paint);
                }
                at=icon.end;from=x+icon.x+icon.slot;
            }
            if(at<text.length())c.drawText(text,at,text.length(),from,y,paint);
        }
    }
}
