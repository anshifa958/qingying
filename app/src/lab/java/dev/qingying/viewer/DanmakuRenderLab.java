package dev.qingying.viewer;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.DanmakuRules.*;

/** Exercise the actual Android controls, layout and Canvas without changing the viewer's settings. */
final class DanmakuRenderLab {
    static String verify(NativePlayer player){
        MainActivity a=player.a;
        String name="qy_dm_test_"+UUID.randomUUID();
        SharedPreferences prefs=a.getSharedPreferences(name,Context.MODE_PRIVATE);
        Context fixture=new ContextWrapper(a){
            @Override public SharedPreferences getSharedPreferences(String key,int mode){
                if(!"qingying".equals(key))throw new AssertionError("Unexpected preferences");
                return prefs;
            }
        };
        // The reference screen measurements below were made at 80% size and 37% opacity.
        prefs.edit().putInt("dmFont",80).putInt("dmOpacity",37).apply();
        DanmakuRenderLab test=new DanmakuRenderLab(player,new Library(fixture));
        try{return test.run(player);}
        finally{test.layer.close();test.bitmap.recycle();a.deleteSharedPreferences(name);}
    }
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private final Library lib;
    private final DanmakuLayer layer;
    private final View controls;
    private final Bitmap bitmap;
    private final Trace trace;
    private static final class Trace extends Canvas {
        final List<String> labels=new ArrayList<>();
        final RectF frame=new RectF();
        float x,bottom,font;
        int alpha,frames,frameAlpha,backgroundAlpha;
        Trace(Bitmap image){super(image);}
        @Override public void drawRect(float l,float t,float r,float b,Paint paint){
            super.drawRect(l,t,r,b,paint);
            if(paint.getStyle()==Paint.Style.STROKE){
                frames++;frame.set(l,t,r,b);frameAlpha=paint.getAlpha();
                check((paint.getColor()&0xffffff)==0xffffff,"White border");
            }else backgroundAlpha=paint.getAlpha();
        }
        @Override public void drawText(String s,float left,float y,Paint paint){
            super.drawText(s,left,y,paint);
            if(paint.getStyle()==Paint.Style.FILL){
                labels.add(s);x=left;bottom=Math.max(bottom,y+paint.descent());alpha=paint.getAlpha();font=paint.getTextSize();
            }
        }
    }
    private DanmakuRenderLab(NativePlayer p,Library prefs){
        lib=prefs;layer=new DanmakuLayer(p.owner,lib);layer.bind(1,true);
        int w=Ui.dp(360),h=Ui.dp(205);
        layer.layout(0,0,w,h);bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        trace=new Trace(bitmap);
        controls=DanmakuSettings.preferences(p.a,prefs);
    }
    private static View find(View v,String label){
        if(label.equals(v.getTag())||android.text.TextUtils.equals(label,v.getContentDescription()))return v;
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            View found=find(group.getChildAt(i),label);if(found!=null)return found;
        }
        return null;
    }
    private void hit(String label){
        View view=find(controls,label);
        check(view!=null,"Missing control "+label);
        if(view instanceof Switch sw){
            boolean before=sw.isChecked();sw.performClick();
            check(sw.isChecked()!=before,"Switch failed "+label);
        }else check(view.performClick(),"Click failed "+label);
    }
    private void slider(String key,int n){
        SeekBar seek=(SeekBar)find(controls,key);
        check(seek!=null,"Missing "+key);
        seek.setProgress(n);check(lib.number(key)==n,"Setting not saved "+key);
    }
    private DmPacket.Line line(String text,int mode){
        DmPacket.Line l=new DmPacket.Line();l.text=text;l.mode=mode;return l;
    }
    private int draw(DmPacket.Line... input){
        layer.rulesChanged();layer.segment(1,Arrays.asList(input));layer.resetClock();layer.time(1000,false,1);
        trace.labels.clear();trace.bottom=0;bitmap.eraseColor(0);layer.draw(trace);return trace.labels.size();
    }
    private void verifyFont(){
        Configuration config=new Configuration(layer.getResources().getConfiguration());
        int before=config.orientation,w=layer.getWidth(),h=layer.getHeight();
        try{
            config.orientation=Configuration.ORIENTATION_PORTRAIT;
            layer.dispatchConfigurationChanged(config);
            check(draw(line("横竖屏测试",1))==1&&trace.font==Ui.dp(12.8f),"Portrait inline player");
            // Keep the same paused comment through portrait fullscreen and two rotations.
            layer.layout(0,0,w,Ui.dp(680));
            checkFont(12.8f,"Vertical fullscreen");
            config.orientation=Configuration.ORIENTATION_LANDSCAPE;
            layer.dispatchConfigurationChanged(config);
            layer.layout(0,0,Ui.dp(680),w);
            checkFont(16f,"Landscape fullscreen");
            config.orientation=Configuration.ORIENTATION_PORTRAIT;
            layer.dispatchConfigurationChanged(config);
            checkFont(12.8f,"Portrait before resize");
        }finally{
            config.orientation=before;
            layer.dispatchConfigurationChanged(config);
            layer.layout(0,0,w,h);
        }
    }
    private void checkFont(float dp,String label){
        trace.font=0;
        layer.draw(trace);
        check(trace.font==Ui.dp(dp)&&lib.number("dmFont")==80,label);
    }
    private String run(NativePlayer player){
        StringBuilder out=new StringBuilder();
        DmPacket.Line[] many=new DmPacket.Line[6];
        for(int i=0;i<many.length;i++){many[i]=line("行"+i,1);many[i].weight=i;}
        for(int i=0;i<3;i++){
            slider("dmPriority",i);int n=draw(many);out.append(" rank").append(i).append('=').append(n);
            check(n==6-2*i&&trace.labels.contains("行5"),"Priority "+i);
        }
        check(trace.alpha==94,"Opacity");
        check(trace.frames==0,"No frame on another viewer's danmaku");
        DmPacket.Line own=line("我的弹幕",1);own.id="71";own.own=true;
        layer.segment(1,Collections.singletonList(own));layer.resetClock();layer.time(0,false,1);
        trace.labels.clear();trace.bottom=0;layer.draw(trace);
        check(trace.labels.equals(Collections.singletonList(own.text))&&trace.x<layer.getWidth(),"Paused at time zero");
        check(trace.frames==1&&trace.frameAlpha==trace.alpha&&trace.backgroundAlpha>0&&trace.backgroundAlpha<trace.alpha,
            "Own frame respects opacity");
        check(trace.frame.left<trace.x&&trace.frame.right<=layer.getWidth()&&trace.frame.top>=0&&trace.frame.bottom>=trace.bottom,
            "Own frame fits first row");
        layer.sent(1,own);trace.labels.clear();layer.draw(trace);
        check(trace.labels.size()==1&&trace.frames==2,"Receipt and segment appear only once");
        layer.resetClock();layer.time(2200,false,1);trace.labels.clear();layer.draw(trace);
        check(trace.labels.size()==1,"Late delivery of own line");
        slider("dmPriority",0);
        DmPacket.Line another=line(own.text,1);
        trace.frames=0;
        check(draw(own,another)==2&&trace.frames==1,"Identical text from another sender stays unframed");
        for(int mode:new int[]{5,6,1}){
            own.mode=mode;trace.frames=0;
            check(draw(own)==1&&trace.frames==1&&trace.frame.left>=0&&trace.frame.right<=layer.getWidth(),
                "Own frame in mode "+mode);
        }
        verifyFont();
        DmPacket.Line r=line("合并",1);
        check(draw(r,r,r)==1&&trace.labels.get(0).endsWith("×3"),"Fold count");
        hit("折叠计数");check(draw(r,r)==1&&trace.labels.get(0).equals(r.text),"Repeat without counter");
        hit("已屏蔽重复弹幕");check(draw(r,r)==2,"Allow repeated text");
        hit("已屏蔽底部弹幕");
        String[] names={"顶部","滚动","底部","彩色","高级"};int[] modes={5,1,4,1,7};
        for(int i=0;i<names.length;i++){
            DmPacket.Line l=line("单条",modes[i]);if(i==3)l.color=0x11aacc;
            check(draw(l)==1,"Before "+names[i]);hit("屏蔽"+names[i]+"弹幕");
            check(draw(l)==0,"Block "+names[i]);hit("已屏蔽"+names[i]+"弹幕");
            check(draw(l)==1,"Unblock "+names[i]);
        }
        lib.p.edit().putString("dmTerms",terms("TeSt\n剧透")).apply();
        DmPacket.Line en=line("test case",1),cn=line("有剧透",1);
        check(draw(en,cn,r)==1&&trace.labels.contains("合并"),"Word filter");
        hit("启用屏蔽词");check(draw(en,cn,r)==3,"Disable word filter");
        out.append(" types=6 words=2 fold=3 speeds=");
        float normal=(layer.getWidth()+measure(r.text))/6.8f;
        for(int i=0;i<5;i++){
            slider("dmRate5",i);check(draw(r)==1,"Missing rolling text");
            float travel=layer.getWidth()-trace.x;
            out.append(Math.round(travel)).append(',');
            check(Math.abs(travel/normal-new float[]{.5f,.75f,1,1.5f,2}[i])<.02,"Speed "+i);
        }
        View caption=player.captions.getChildAt(0);
        int visibility=caption.getVisibility(),top=caption.getTop(),bottom=caption.getBottom(),limit=layer.getHeight()/2;
        try{
            caption.setVisibility(View.VISIBLE);caption.setTop(limit);caption.setBottom(limit+Ui.dp(32));
            check(player.captions.textTop()==limit,"Caption layout");
            DmPacket.Line low=line("靠下",4);
            check(draw(low)==1&&trace.bottom<=limit,"Caption protection");
            int offset=Ui.dp(28),height=layer.getHeight();
            layer.layout(0,offset,layer.getWidth(),height-offset);
            check(draw(low)==1&&trace.bottom+offset<=limit,"Letterboxed caption protection");
            layer.layout(0,0,layer.getWidth(),height);
            hit("避免遮挡字幕");check(draw(low)==1&&trace.bottom>limit,"Caption protection off");
            slider("dmArea",0);check(draw(low)==1&&trace.bottom<layer.getHeight()/4f,"Quarter screen");
            slider("dmArea",3);check(draw(low)==1&&trace.bottom>limit,"Full screen");
        }finally{caption.setTop(top);caption.setBottom(bottom);caption.setVisibility(visibility);}
        return out.append(" caption=pass region=pass").toString();
    }
    private float measure(String text){
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
        boolean landscape=layer.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize(Ui.dp(landscape?16f:12.8f));return paint.measureText(text);
    }
}
