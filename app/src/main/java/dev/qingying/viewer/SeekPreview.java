package dev.qingying.viewer;

import android.graphics.*;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Decodes at most one reduced storyboard at a time. The player never waits for preview images. */
final class SeekPreview extends LinearLayout {
    private final NativePlayer player;
    private final View frame;
    private final Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect tile=new Rect(),bounds=new Rect();
    private final TextView label;
    private final Runnable fetch=this::fetch;
    private int version,second=-1,total,loaded=-1,displayed=-1,loading=-1;
    private Future<?> job;
    private Story story;
    private Bitmap sheet;
    private boolean unavailable,requested;
    private final Set<Integer> failed=new HashSet<>();
    SeekPreview(NativePlayer p){
        super(p.a);player=p;setOrientation(VERTICAL);setGravity(CENTER);
        // Draw the selected tile straight from the decoded sheet, including during fast swipes.
        frame=new View(p.a){
            @Override protected void onDraw(Canvas c){
                if(sheet==null||displayed<0)return;
                bounds.set(0,0,getWidth(),getHeight());
                c.drawBitmap(sheet,tile,bounds,filter);
            }
        };
        frame.setContentDescription("进度预览画面");frame.setVisibility(GONE);cut(frame,4);
        frame.setForeground(outline(CLEAR,4,0xb3ffffff,.7f));
        addView(frame,lin(dp(100),dp(56)));
        label=label(p.a,"",14.5f,WHITE);
        label.setShadowLayer(dp(2),0,1,0xbe000000);
        addView(label,lin(W,W));
        presentation(false);
        setVisibility(GONE);
    }
    private void presentation(boolean picture){
        frame.setVisibility(picture?VISIBLE:GONE);
        setTranslationY(picture?dp(player.full?12:3):0);
        label.setBackground(picture?null:round(0xb3000000,4));
        label.setMinWidth(picture?0:dp(110));
        int side=picture?0:12;
        pad(label,side,0,side,0);
        label.setLayoutParams(marg(W,dp(picture?20:44),0,picture?dp(player.full?20:14):0,0,0));
        if(second>=0)timestamp();
    }
    private void timestamp(){
        String current=time(second),end=time(total);
        if(displayed<0){label.setText(current+"/"+end);return;}
        SpannableString text=new SpannableString(current+" / "+end);
        text.setSpan(new ForegroundColorSpan(0x99ffffff),current.length(),text.length(),0);
        label.setText(text);
    }
    void cancel(){
        setVisibility(GONE);removeCallbacks(fetch);
        second=-1;
        if(displayed>=0){displayed=-1;presentation(false);}
    }
    void reset(){
        ++version;cancel();if(job!=null)job.cancel(true);job=null;
        requested=unavailable=false;story=null;sheet=null;loaded=loading=-1;failed.clear();
    }
    void update(long position,long durationMs){
        int next=(int)Math.max(0,position/1000),end=(int)((durationMs+999)/1000);
        if(next==second&&total==end)return;
        second=next;total=end;timestamp();
        setVisibility(VISIBLE);
        Clip c=player.item();
        if(player.local||player.live||unavailable||c.cid<=0||c.bv.isEmpty()
                ||!player.lib.yes("seekPreview"))return;
        if(!requested){
            requested=true;int stamp=version;String bv=c.bv;long cid=c.cid;
            job=Bili.load(()->Story.load(bv,cid),s->{
                if(version!=stamp)return;story=s;
                if(story==null)unavailable=true;else drawFrame();
            },ignored->{if(version==stamp)unavailable=true;});
        }else drawFrame();
    }
    private void drawFrame(){
        if(getVisibility()!=VISIBLE||story==null)return;
        int target=story.at(second);
        if(target<0||target==displayed)return;
        int page=target/story.count;
        if(sheet==null||page!=loaded){
            if(displayed>=0){displayed=-1;presentation(false);}
            if(loading<0&&!failed.contains(page)){
                removeCallbacks(fetch);post(fetch);
            }
            return;
        }
        int within=target%story.count,x=within%story.columns,y=within/story.columns;
        int l=x*sheet.getWidth()/story.columns,r=(x+1)*sheet.getWidth()/story.columns;
        int t=y*sheet.getHeight()/story.rows,b=(y+1)*sheet.getHeight()/story.rows;
        if(r<=l||b<=t)return;
        tile.set(l,t,r,b);
        boolean first=displayed<0;
        displayed=target;
        if(first){
            int width=dp(player.full?168:100),height=dp(player.full?94:56);
            float ratio=sheet.getWidth()*(float)story.rows/(sheet.getHeight()*story.columns);
            if(width>height*ratio)width=Math.round(height*ratio);else height=Math.round(width/ratio);
            frame.setLayoutParams(lin(width,height));
            presentation(true);
        }
        frame.invalidate();
    }
    private void fetch(){
        if(getVisibility()!=VISIBLE||story==null||loading>=0)return;
        int index=story.at(second)/story.count;
        if(index==loaded||failed.contains(index))return;
        int stamp=version;Story source=story;loading=index;
        File dir=getContext().getCacheDir();
        job=Bili.load(()->source.decode(index,dir),bitmap->{
            if(stamp!=version)return;loading=-1;
            if(bitmap==null)failed.add(index);else{sheet=bitmap;loaded=index;}
            drawFrame();
        },ignored->{
            if(stamp!=version)return;loading=-1;failed.add(index);drawFrame();
        });
    }
    static final class Story {
        final int columns,rows,count;
        final int[] times;
        final String[] pages;
        private Story(int x,int y,int[] ticks,String[] urls){
            columns=x;rows=y;count=x*y;times=ticks;pages=urls;
        }
        int at(int seconds){return Timeline.frame(times,seconds,count*pages.length);}
        static Story load(String bv,long cid)throws Exception{
            JSONObject d=Bili.get("/x/player/videoshot?bvid="+bv+"&cid="+cid+"&index=1").optJSONObject("data");
            return parse(d);
        }
        static Story parse(JSONObject d){
            if(d==null)return null;
            int x=d.optInt("img_x_len"),y=d.optInt("img_y_len");
            JSONArray urls=d.optJSONArray("image"),idx=d.optJSONArray("index");
            if(x<1||y<1||x>30||y>30||urls==null||idx==null||idx.length()==0||urls.length()==0
                    ||urls.length()>250||idx.length()>80000)return null;
            int[] times=new int[idx.length()];
            String[] address=new String[urls.length()];
            for(int n=0;n<times.length;n++){
                times[n]=idx.optInt(n,-1);if(times[n]<0||n>0&&times[n]<times[n-1])return null;
            }
            for(int n=0;n<address.length;n++)address[n]=Clip.norm(urls.optString(n));
            return new Story(x,y,times,address);
        }
        Bitmap decode(int index,File dir)throws Exception{
            File tmp=File.createTempFile("story-",".tmp",dir);
            try{
                Bili.downloadImage(pages[index],tmp);
                return decode(tmp);
            }finally{tmp.delete();}
        }
        static Bitmap decode(File file){
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getPath(),o);
            if(o.outWidth<1||o.outHeight<1)return null;
            int sample=1;
            while((long)o.outWidth*o.outHeight/sample/sample>3350000L||
                    Math.max(o.outWidth,o.outHeight)/sample>20000)sample*=2;
            o.inJustDecodeBounds=false;o.inSampleSize=sample;o.inPreferredConfig=Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getPath(),o);
        }
    }
}
