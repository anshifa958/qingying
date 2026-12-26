package dev.qingying.viewer;

import android.content.Context;
import android.graphics.*;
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
    private static final Map<String,String> standard=new HashMap<>();
    private static final ArrayList<Runnable> waiting=new ArrayList<>();
    private static boolean loading;
    private static long retryAfter;
    private static String url(JSONObject obj){
        String s=Clip.norm(Clip.field(obj,"url"));
        return s.length()<512&&s.startsWith("https://")?s:"";
    }
    static Map<String,String> read(JSONObject entries){
        if(entries==null)return Collections.emptyMap();
        Map<String,String> result=new HashMap<>();
        Iterator<String> keys=entries.keys();
        for(int i=0;i<64&&keys.hasNext();i++){
            String key=keys.next(),src=url(entries.optJSONObject(key));
            if(!src.isEmpty()&&TOKEN.matcher(key).matches())result.put(key,src);
        }
        return result;
    }
    static Map<String,String> nodes(JSONArray nodes){
        if(nodes==null)return Collections.emptyMap();
        Map<String,String> icons=new HashMap<>();
        for(int i=0;i<nodes.length()&&icons.size()<64;i++){
            JSONObject node=nodes.optJSONObject(i);
            JSONObject emoji=node==null?null:node.optJSONObject("emoji");
            if(emoji==null)continue;
            String token=Clip.or(Clip.field(emoji,"text"),Clip.field(node,"text")),src=url(emoji);
            if(!src.isEmpty()&&TOKEN.matcher(token).matches())icons.put(token,src);
        }
        return icons;
    }
    static Map<String,String> live(String text,JSONArray style){
        if(style==null||text.indexOf('[')<0)return Collections.emptyMap();
        String single=url(style.optJSONObject(13));
        if(!single.isEmpty()&&TOKEN.matcher(text).matches())return Collections.singletonMap(text,single);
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
        if(waiting.size()<256)waiting.add(finished);
        if(loading)return;
        loading=true;
        Bili.load(()->Bili.raw("/x/emote/package?business=reply&ids=1,2",null,null)
            .getJSONObject("data").getJSONArray("packages"),packs->{
            for(int p=0;p<packs.length();p++){
                JSONObject pack=packs.optJSONObject(p);if(pack==null)continue;
                JSONArray list=pack.optJSONArray("emote");
                for(int i=0;list!=null&&i<list.length()&&i<512;i++){
                    JSONObject entry=list.optJSONObject(i);String name=Clip.field(entry,"text"),src=url(entry);
                    if(!src.isEmpty()&&TOKEN.matcher(name).matches())standard.put(name,src);
                }
            }
            ready();
        },s->ready());
    }
    private static String lookup(Map<String,String> local,String token){
        String src=local==null?null:local.get(token);return src==null?standard.get(token):src;
    }
    static void bind(TextView view,int skip,Map<String,String> local){
        CharSequence text=view.getText();
        if(skip>=text.length()||TextUtils.indexOf(text,'[',skip)<0)return;
        Matcher m=TOKEN.matcher(text).region(skip,text.length());
        HashMap<String,List<int[]>> ranges=new HashMap<>();
        for(int n=0;m.find()&&n<64;n++)ranges.computeIfAbsent(m.group(),key->new ArrayList<>()).add(new int[]{m.start(),m.end()});
        WeakReference<TextView> weak=new WeakReference<>(view);
        String original=text.toString();
        Context app=view.getContext().getApplicationContext();
        for(String token:ranges.keySet()){
            Runnable load=()->{
                String src=lookup(local,token);if(src==null)return;
                Photos.fetch(app,src,bm->{
                    TextView target=weak.get();
                    if(target==null||bm==null||!original.contentEquals(target.getText()))return;
                    // A late emoji must not reset an active selection or its handles.
                    CharSequence current=target.getText();
                    Spannable rich=current instanceof Spannable s?s:new SpannableString(current);
                    for(int[] range:ranges.get(token))rich.setSpan(new Sticker(bm),range[0],range[1],Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if(rich!=current)target.setText(rich,TextView.BufferType.SPANNABLE);
                });
            };
            if(lookup(local,token)!=null)load.run();else catalogue(load);
        }
    }
    private static final class Sticker extends ReplacementSpan {
        final Bitmap image;
        final RectF box=new RectF();
        Sticker(Bitmap b){image=b;}
        @Override public int getSize(Paint p,CharSequence value,int start,int end,Paint.FontMetricsInt fm){
            int size=Math.round(p.getTextSize()*1.24f);
            if(fm!=null){
                fm.ascent=Math.min(fm.ascent,Math.round(-size*.8f));fm.descent=Math.max(fm.descent,size+fm.ascent);
                fm.top=Math.min(fm.top,fm.ascent);fm.bottom=Math.max(fm.bottom,fm.descent);
            }
            return size;
        }
        @Override public void draw(Canvas c,CharSequence s,int first,int end,float x,int top,int y,int bottom,Paint p){
            float size=p.getTextSize()*1.24f;
            box.set(x,y-size*.8f,x+size,y+size*.2f);c.drawBitmap(image,null,box,p);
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
                String src=standard.get(token);if(src!=null)Photos.fetch(app,src,b->{});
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
        }
        Run(Context context,String text,Paint pen,Map<String,String> local,boolean offline){
            this.text=text;
            int pos=0;Matcher m=TOKEN.matcher(text);
            while(m.find()&&icons.size()<16){
                String src=lookup(local,m.group());
                if(src==null)continue;
                Bitmap bitmap=Photos.cached(src);
                if(bitmap==null&&offline)continue;
                Icon icon=new Icon();icon.start=m.start();icon.end=m.end();
                width+=pen.measureText(text,pos,m.start());icon.x=width;pos=m.end();
                width+=pen.getTextSize()*1.18f;icons.add(icon);
                if(bitmap!=null)icon.bitmap=bitmap;
                else Photos.fetch(context,src,b->icon.bitmap=b);
            }
            width+=pen.measureText(text,pos,text.length());
        }
        void draw(Canvas c,float x,float y,Paint paint){
            float from=x,sz=paint.getTextSize()*1.18f;
            int at=0;
            for(int i=0;i<icons.size();i++){
                Icon icon=icons.get(i);float left=x+icon.x;
                if(at<icon.start)c.drawText(text,at,icon.start,from,y,paint);
                if(icon.bitmap==null){
                    float scale=paint.getTextScaleX();
                    paint.setTextScaleX(scale*sz/Math.max(1,paint.measureText(text,icon.start,icon.end)));
                    c.drawText(text,icon.start,icon.end,left,y,paint);paint.setTextScaleX(scale);
                }else if(paint.getStyle()==Paint.Style.FILL){
                    icon.rect.set(left,y-sz*.78f,left+sz,y+sz*.22f);c.drawBitmap(icon.bitmap,null,icon.rect,paint);
                }
                at=icon.end;from=left+sz;
            }
            if(at<text.length())c.drawText(text,at,text.length(),from,y,paint);
        }
    }
}
