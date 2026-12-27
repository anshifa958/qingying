package dev.qingying.viewer;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

/** Original 24-unit monochrome symbols, drawn at display density. */
final class Glyph extends View {
    private static final Map<String,String> DATA=new HashMap<>();
    private static final Map<String,Path> paths=new HashMap<>();
    static{
        set("dmFrame","M 10.1 20.4 L 6.6 20.4 Q 1.5 20.4 1.5 15.6 L 1.5 10.3 Q 1.5 5.5 6.5 5.5 L 15.4 5.5 Q 20.3 5.5 20.3 10.3 L 20.3 12.5");
        set("dmCheck","M 12.4 18.8 L 15.6 22 L 21.6 15.4");
        set("repeat","M 5 17 C 0 15 1 6 7 6 L 14 6 M 11 3 L 14 6 L 11 9 M 19 7 C 24 9 23 18 17 18 L 10 18 M 13 15 L 10 18 L 13 21");
        set("speed","M 3 6 Q 3 4 5 5 L 13 11 Q 14 12 13 13 L 5 19 Q 3 20 3 18 Z M 12 9 L 12 6 Q 12 4 14 5 L 22 11 Q 23 12 22 13 L 14 19 Q 12 20 12 18 L 12 15");
        set("ratio","M 4 5 L 20 5 Q 22 5 22 7 L 22 17 Q 22 19 20 19 L 4 19 Q 2 19 2 17 L 2 7 Q 2 5 4 5 Z M 6 12 L 6 9 L 10 9 M 14 15 L 18 15 L 18 12");
        set("cc","M 5 4 L 19 4 Q 22 4 22 7 L 22 17 Q 22 20 19 20 L 5 20 Q 2 20 2 17 L 2 7 Q 2 4 5 4 Z M 6 12 L 9 12 M 13 12 L 18 12 M 6 16 L 13 16 M 17 16 L 18 16");
        set("mirror","M 12 2 L 12 22 M 2 4 L 8 6 L 8 18 L 2 20 Z M 16 9 L 16 6 L 18 5 M 21 4 L 22 4 L 22 7 M 22 11 L 22 13 M 22 17 L 22 20 L 20 19 M 16 15 L 16 18 L 17 18");
        set("timer","M 9 4 C 0 6 0 19 11 21 M 15 4 C 18 5 20 7 21 10 M 12 2 L 12 11 M 17 15 L 17 17 L 19 18");
        set("info","M 12 10 L 12 17 M 12 6.4 L 12 6.8");
        set("castTV","M 6 18 L 3.5 18 Q 1 18 1 15 L 1 6 Q 1 3 4 3 L 20 3 Q 23 3 23 6 L 23 15 Q 23 18 20.5 18 L 18 18 M 12 16 L 17 21 L 7 21 Z M 6 7 L 11 7 M 8.5 7 L 8.5 13 M 13 7 L 15.5 13 L 18 7");
        set("window","M 10 19 L 6 19 Q 2 19 2 15 L 2 7 Q 2 3 6 3 L 16 3 Q 20 3 20 7 L 20 9 M 6 7 L 11 12 M 7 12 L 11 12 L 11 8 M 14 13 L 20 13 Q 22 13 22 15 L 22 19 Q 22 21 20 21 L 14 21 Q 12 21 12 19 L 12 15 Q 12 13 14 13 Z");
        set("levels","M 3 10 L 3 14 M 7 5 L 7 19 M 12 2 L 12 22 M 17 7 L 17 17 M 21 10 L 21 14");
        set("nowPlaying","M 4 7 L 4 20 M 12 13 L 12 20 M 20 4 L 20 20");
        set("home","M 2 10 L 12 2 L 22 10 M 4 9 L 4 17 Q 4 22 9 22 L 15 22 Q 20 22 20 17 L 20 9 M 9 17 L 15 17");
        set("homeOn","M 2 10 L 12 2 L 22 10 M 4 9 L 4 17 Q 4 22 9 22 L 15 22 Q 20 22 20 17 L 20 9 M 9 15 Q 12 20 15 15");
        set("follow","M 12 12 C 6 12 5 3 12 2 Z M 12 12 C 12 6 21 5 22 12 Z M 12 12 C 18 12 19 21 12 22 Z M 12 12 C 12 18 3 19 2 12 Z");
        set("mine","M 7 5 L 4 2 M 17 5 L 20 2 M 7 6 L 17 6 Q 22 6 22 11 L 22 16 Q 22 21 17 21 L 7 21 Q 2 21 2 16 L 2 11 Q 2 6 7 6 Z M 6 13 L 10 13 M 14 13 L 18 13");
        set("mineOn","M 7 5 L 4 2 M 17 5 L 20 2 M 7 6 L 17 6 Q 22 6 22 11 L 22 16 Q 22 21 17 21 L 7 21 Q 2 21 2 16 L 2 11 Q 2 6 7 6 Z M 8 12 L 8 15 M 16 12 L 16 15");
        set("search","M 16 16 L 21 21");
        set("eye","M 1.5 12 Q 5.5 4 12 4 Q 18.5 4 22.5 12 Q 18.5 20 12 20 Q 5.5 20 1.5 12 Z");
        set("scanCode","M 3 9 L 3 5 Q 3 3 5 3 L 9 3 M 15 3 L 19 3 Q 21 3 21 5 L 21 9 M 21 15 L 21 19 Q 21 21 19 21 L 15 21 M 9 21 L 5 21 Q 3 21 3 19 L 3 15 M 3 12 L 21 12");
        set("mail","M 2 7 Q 2 4 5 4 L 19 4 Q 22 4 22 7 L 22 17 Q 22 20 19 20 L 5 20 Q 2 20 2 17 Z M 3 7 L 12 13 L 21 7");
        set("menu","M 12 3 L 22 3 M 3 12 L 22 12 M 3 21 L 22 21");
        set("back","M 20 12 L 4 12 M 11 5 L 4 12 L 11 19");
        set("prev","M 15 5 L 8 12 L 15 19");
        set("next","M 9 5 L 16 12 L 9 19");
        set("down","M 5 9 L 12 16 L 19 9");
        set("downloadArrow","M 12 3 L 12 20 M 5 13 L 12 20 L 19 13");
        set("up","M 5 15 L 12 8 L 19 15");
        set("publish","M 12 2 C 5 2 2 5 2 12 C 2 19 5 22 12 22 C 19 22 22 19 22 12 C 22 5 19 2 12 2 Z M 7 12 L 17 12 M 12 7 L 12 17");
        set("filter","M 2 4 L 22 4 L 15 13 L 15 21 L 9 19 L 9 13 Z");
        set("close","M 5 5 L 19 19 M 19 5 L 5 19");
        set("plus","M 3 12 L 21 12 M 12 3 L 12 21");
        set("edit","M 12 4 L 5 4 Q 3 4 3 6 L 3 19 Q 3 21 5 21 L 18 21 Q 20 21 20 19 L 20 12 M 9 12 L 18 3 Q 19 2 20 3 L 21 4 Q 22 5 21 6 L 12 15 L 8 16 Z M 16 5 L 19 8");
        set("check","M 3 13 L 9 19 L 21 6");
        set("trash","M 3 6 L 21 6 M 8 6 L 9 3 L 15 3 L 16 6 M 5 7 L 6 21 L 18 21 L 19 7 M 10 10 L 10 17 M 14 10 L 14 17");
        set("cache","M 4 4 L 9 4 L 12 7 L 20 7 Q 22 7 22 9 L 22 19 Q 22 21 20 21 L 4 21 Q 2 21 2 19 L 2 6 Q 2 4 4 4 Z M 12 10 L 12 17 M 9 14 L 12 17 L 15 14 M 15 4 L 21 4");
        set("history","M 3 12 C 3 1 17 -1 21 8 C 25 19 12 27 5 19 M 0 9 L 3 13 L 6 9 M 12 6 L 12 12 L 17 12");
        set("later","M 21 12 C 21 1 7 -1 3 8 C -1 19 12 27 19 18 M 18 10 L 21 14 L 24 10 M 10 8 L 16 12 L 10 16 Z");
        set("star","M 12 1 L 15.4 8 L 22.9 9 L 17.4 14.3 L 18.7 22 L 12 18.5 L 5.3 22 L 6.6 14.3 L 1.1 9 L 8.6 8 Z");
        set("thumb","M 1 10 L 5 10 L 5 22 L 1 22 Z M 7 10 Q 11 8 12 2 Q 17 0 16 8 L 20 8 Q 23 8 22 12 L 20 20 Q 19 22 16 22 L 7 22 Z");
        set("share","M 21 10 L 12 2 L 12 7 C 4 8 2 14 2 21 C 6 16 8 14 12 15 L 12 19 Z");
        set("commentLike","M 5.5 10 L 9 7 Q 10.8 5.2 11.2 2.9 C 11.7 0.7 15 1.4 15.2 4.3 Q 15.4 6 14.7 8.7 L 19.6 8.7 Q 22.7 8.7 21.9 12.1 L 20.1 19.5 Q 19.5 21.7 17.2 21.7 L 4 21.7 Q 2 21.7 2 19.7 L 2 12 Q 2 10 4 10 Z M 6.2 10 L 6.2 21.6");
        set("commentShare","M 2.3 20.8 C 2.7 13.4 5.6 8.4 13.2 7.3 L 13.2 3.3 Q 13.2 2 14.3 3 L 22 10 Q 22.7 10.7 21.9 11.5 L 14.4 18.4 Q 13.2 19.4 13.2 18 L 13.2 14.3 C 8.7 14.6 5.1 16.8 2.3 20.8 Z");
        set("commentReply","M 7 3.5 L 17 3.5 Q 22 3.5 22 8.5 L 22 15 Q 22 20 17 20 L 7 20 Q 2 20 2 15 L 2 8.5 Q 2 3.5 7 3.5 Z M 7 9.5 L 17 9.5 M 7 14.2 L 13.6 14.2");
        set("coin","M 8 8 L 16 8 M 12 8 L 12 18 M 8 15 L 8 12 L 16 12 L 16 15");
        set("expand","M 3 9 L 3 3 L 9 3 M 15 3 L 21 3 L 21 9 M 3 15 L 3 21 L 9 21 M 15 21 L 21 21 L 21 15");
        set("refresh","M 20 10 C 19 -1 3 1 3 12 C 3 23 19 25 21 14 M 15 9 L 21 11 L 23 5");
        set("feedRefresh","M 4.6 17.9 C -1.6 9.8 6.2 -1 15.8 3.1 M 4.6 13.2 L 4.6 18 L 1 18 M 19.4 6.1 C 25.6 14.2 17.8 25 8.2 20.9 M 19.4 10.8 L 19.4 6 L 23 6");
        set("settings","M 7 3 L 17 3 L 22 12 L 17 21 L 7 21 L 2 12 Z");
        set("moon","M 10 2 C -3 6 2 24 15 21 Q 21 19 22 14 C 13 18 6 10 10 2 Z");
        set("wallet","M 21 9 L 21 6 Q 21 5 20 5 L 5 5 Q 2 5 2 8 L 2 18 Q 2 21 5 21 L 19 21 Q 21 21 21 19 L 21 16 M 4 5 L 16 2 L 17 5 M 21 10 L 16 10 Q 13 10 13 13 Q 13 16 16 16 L 22 16 L 22 10 Z M 16.5 13 L 17 13");
        set("headset","M 2 14 L 2 11 C 2 -1 22 -1 22 11 L 22 15 L 18 17 L 18 10 L 22 10 M 2 10 L 6 10 L 6 17 L 2 15 M 19 17 Q 18 22 11 21");
        set("book","M 3 3 L 11 3 L 12 5 L 14 3 L 21 3 L 21 19 L 14 19 L 12 21 L 10 19 L 3 19 Z M 12 5 L 12 20");
        set("play","M 6 3 L 21 12 L 6 21 Z");
        set("pause","M 7 4 L 7 20 M 17 4 L 17 20");
        set("castPower","M 12 2 L 12 12 M 6.5 4.5 C -1 10 3 21 12 21 C 21 21 25 10 17.5 4.5");
        set("skipNext","M 5 4 L 17 12 L 5 20 Z M 19 4 L 19 20");
        set("lock","M 5 11 L 19 11 L 19 21 L 5 21 Z M 8 11 L 8 7 C 8 1 16 1 16 7 L 16 11 M 12 15 L 12 17");
        set("unlock","M 5 11 L 19 11 L 19 21 L 5 21 Z M 8 11 L 8 7 C 8 1 16 1 16 7 M 12 15 L 12 17");
        set("pip","M 2 5 L 22 5 L 22 19 L 2 19 Z M 12 11 L 20 11 L 20 17 L 12 17 Z");
        set("exitFull","M 3 9 L 9 9 L 9 3 M 15 3 L 15 9 L 21 9 M 3 15 L 9 15 L 9 21 M 15 21 L 15 15 L 21 15");
        set("box","M 2 9 L 6 3 L 18 3 L 22 9 L 22 20 L 2 20 Z M 2 10 L 8 10 Q 12 16 16 10 L 22 10");
        set("link","M 9 6 L 12 3 C 18 -2 26 7 20 12 L 17 15 M 15 18 L 12 21 C 6 26 -2 17 4 12 L 7 9 M 8 16 L 16 8");
        set("mute","M 2 9 L 6 9 L 12 4 L 12 20 L 6 15 L 2 15 Z M 16 9 L 22 15 M 16 15 L 22 9");
        set("sound","M 2 9 L 6 9 L 12 4 L 12 20 L 6 15 L 2 15 Z M 16 9 Q 19 12 16 15 M 19 5 Q 25 12 19 19");
        set("sort","M 3 5 L 21 5 M 3 12 L 16 12 M 3 19 L 11 19");
        set("sortup","M 3 19 L 21 19 M 3 12 L 16 12 M 3 5 L 11 5");
        set("send","M 1 3 L 23 12 L 1 21 L 5 12 Z M 5 12 L 15 12");
        set("screen","M 3 14 L 3 4 L 21 4 L 21 19 L 16 19 M 3 19 L 3 19.2 M 3 15 Q 7 15 7 19 M 3 11 Q 11 11 11 19");
        set("live","M 2 8 Q 0 12 2 16 M 6 6 Q 2 12 6 18 M 18 6 Q 22 12 18 18 M 22 8 Q 24 12 22 16 M 10 8 L 15 12 L 10 16 Z");
    }
    static {
        set("chat","M 21.8 11 C 21.8 16.2 17.5 20.1 12 20.1 C 10.4 20.1 9.3 19.9 8 19.4 L 3.1 21 L 4.2 16.7 C 2.9 15.1 2.2 13.3 2.2 11 C 2.2 5.9 6.5 2 12 2 C 17.5 2 21.8 5.9 21.8 11 Z M 7.5 11 L 7.8 11 M 11.8 11 L 12.2 11 M 16.2 11 L 16.5 11");
    }
    private static void set(String id,String path){DATA.put(id,path);}
    static Path path(String id){
        if(paths.containsKey(id))return paths.get(id);
        String data=DATA.get(id);if(data==null)return null;
        String[] a=data.split(" ");int i=0;Path p=new Path();
        while(i<a.length){
            switch(a[i++]){
                case "M":p.moveTo(f(a[i++]),f(a[i++]));break;
                case "L":p.lineTo(f(a[i++]),f(a[i++]));break;
                case "Q":p.quadTo(f(a[i++]),f(a[i++]),f(a[i++]),f(a[i++]));break;
                case "C":p.cubicTo(f(a[i++]),f(a[i++]),f(a[i++]),f(a[i++]),f(a[i++]),f(a[i++]));break;
                case "Z":p.close();break;
                default:throw new IllegalArgumentException(id);
            }
        }
        paths.put(id,p);return p;
    }
    private static float f(String n){return Float.parseFloat(n);}
    private String id;private int color;private final float side;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Glyph(Context c,String id,int color,float size){super(c);this.id=id;this.color=color;side=Ui.scale*size;p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);}
    void style(String glyph,int tone){id=glyph;color=tone;invalidate();}
    void tint(int c){color=c;invalidate();}
    protected void onMeasure(int w,int h){setMeasuredDimension(resolveSize((int)Math.ceil(side),w),resolveSize((int)Math.ceil(side),h));}
    @Override protected void onDraw(Canvas c){
        float s=Math.min(side,Math.min(getWidth(),getHeight()));
        c.save();c.translate((getWidth()-s)/2,(getHeight()-s)/2);c.scale(s/24,s/24);
        p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.65f);
        String key=id;
        if(key.equals("castPrev")||key.equals("castNext")){
            boolean ahead=key.equals("castNext");
            c.save();
            if(ahead)c.scale(-1,1,12,12);
            p.setStrokeWidth(1.55f);
            c.drawArc(3,4,21,22,-90,310,false,p);
            c.drawLine(12,4,15,1.5f,p);c.drawLine(12,4,15,6.5f,p);
            c.restore();
            p.setStyle(Paint.Style.FILL);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(8.5f);c.drawText("10",12,16,p);c.restore();return;
        }
        if(id.equals("dislike")){c.rotate(180,12,12);key="thumb";}
        if(id.equals("commentDislike")){c.rotate(180,12,12);key="commentLike";}
        if(key.equals("commentLike")&&isSelected())p.setStyle(Paint.Style.FILL_AND_STROKE);
        if(key.endsWith("Solid")){key=key.substring(0,key.length()-5);p.setStyle(Paint.Style.FILL_AND_STROKE);}
        if(key.equals("play")||key.equals("thumb")||key.equals("share"))p.setStyle(Paint.Style.FILL_AND_STROKE);
        if(key.equals("sun")){
            c.drawCircle(12,12,7.6f,p);p.setStrokeWidth(2);
            for(int i=0;i<6;i++){c.drawPoint(23,12,p);c.rotate(60,12,12);}
        }
        if(key.equals("info"))c.drawCircle(12,12,10,p);
        if(key.equals("timer"))c.drawCircle(17,17,5,p);
        if(key.equals("search"))c.drawCircle(10,10,7.5f,p);
        if(key.equals("eye"))c.drawCircle(12,12,3.8f,p);
        if(key.equals("settings"))c.drawCircle(12,12,3.3f,p);
        if(key.equals("coinFill")){
            p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,10,p);p.setColor(Ui.paper);
            p.setStrokeWidth(1.75f);p.setStyle(Paint.Style.STROKE);c.drawPath(path("coin"),p);
        }
        if(key.equals("coin"))c.drawCircle(12,12,10,p);
        if(key.equals("dmOn")||key.equals("dmOff")){
            boolean on=key.equals("dmOn");
            p.setStrokeWidth(1.45f);c.drawPath(path("dmFrame"),p);
            p.setStrokeWidth(2.1f);c.drawLine(6.6f,2.4f,8.7f,5.3f,p);c.drawLine(14.9f,2.4f,12.8f,5.3f,p);
            p.setTextSize(11.4f);p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            c.save();
            if(!on)c.clipOutRect(11.8f,13.1f,24,24);
            c.drawText("弹",10.9f,16.9f,p);c.restore();
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);
            if(on){
                if(color!=Ui.WHITE)p.setColor(Ui.PINK);
                c.drawPath(path("dmCheck"),p);
            }else{
                c.drawCircle(17.5f,18,3.8f,p);
                c.drawLine(14.9f,15.4f,20.1f,20.6f,p);
            }
        }
        if(key.equals("pause"))p.setStrokeWidth(4.6f);
        if(key.equals("nowPlaying"))p.setStrokeWidth(3.4f);
        if(key.equals("menu"))p.setStrokeWidth(3.25f);
        if(key.equals("home")||key.equals("homeOn")||key.equals("mine")||key.equals("mineOn")||key.equals("follow"))p.setStrokeWidth(2.05f);
        Path geom=path(key);if(geom!=null)c.drawPath(geom,p);
        if(key.equals("more")){p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++)c.drawCircle(12,6+i*6,1.72f,p);}
        if(key.equals("video")||key.equals("dm")||key.equals("upmark")){
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);c.drawRoundRect(2,4,22,20,4,4,p);
            if(key.equals("dm")){c.drawLine(6,10,7,10,p);c.drawLine(11,10,18,10,p);c.drawLine(6,15,16,15,p);}
            else if(key.equals("video")){p.setStyle(Paint.Style.FILL);c.save();c.translate(7,7);c.scale(.4f,.4f);c.drawPath(path("play"),p);c.restore();}
            else {p.setStyle(Paint.Style.FILL);p.setTextSize(10);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextAlign(Paint.Align.CENTER);c.drawText("UP",12,15.5f,p);}
        }
        c.restore();
    }
}
