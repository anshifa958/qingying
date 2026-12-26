package dev.qingying.viewer;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Decodes at most one reduced storyboard at a time. The player never waits for preview images. */
final class SeekPreview extends LinearLayout {
    private final NativePlayer player;
    private final ImageView frame;
    private final TextView label;
    private final Runnable fetch=this::fetch;
    private int version,second,loaded=-1,displayed=-1,loading=-1;
    private Future<?> job;
    private Story story;
    private Bitmap sheet;
    private boolean unavailable,requested;
    private final Set<Integer> failed=new HashSet<>();
    SeekPreview(NativePlayer p){
        super(p.a);player=p;setOrientation(VERTICAL);setGravity(CENTER);
        setBackground(round(0xd71a1b1f,7));pad(this,5,5,5,3);
        frame=new ImageView(p.a);frame.setScaleType(ImageView.ScaleType.FIT_CENTER);
        frame.setContentDescription("进度预览画面");frame.setVisibility(GONE);cut(frame,4);
        addView(frame,lin(dp(116),dp(65)));
        label=label(p.a,"",13,WHITE);pad(label,5,0,5,0);addView(label,lin(W,dp(24)));
        setVisibility(GONE);
    }
    void cancel(){
        setVisibility(GONE);removeCallbacks(fetch);
        frame.setImageDrawable(null);frame.setVisibility(GONE);displayed=-1;
    }
    void reset(){
        ++version;cancel();if(job!=null)job.cancel(true);job=null;
        requested=unavailable=false;story=null;sheet=null;loaded=loading=-1;failed.clear();
    }
    void update(long position){
        second=(int)Math.max(0,position/1000);
        label.setText(time(second)+"  /  "+time(player.duration()));
        setVisibility(VISIBLE);
        Clip c=player.item();
        if(player.local||player.live||unavailable||c.episodeId>0||c.cid<=0||c.bv.isEmpty()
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
            if(displayed>=0){frame.setImageDrawable(null);frame.setVisibility(GONE);displayed=-1;}
            if(loading<0&&!failed.contains(page)){
                removeCallbacks(fetch);post(fetch);
            }
            return;
        }
        int within=target%story.count,x=within%story.columns,y=within/story.columns;
        int l=x*sheet.getWidth()/story.columns,r=(x+1)*sheet.getWidth()/story.columns;
        int t=y*sheet.getHeight()/story.rows,b=(y+1)*sheet.getHeight()/story.rows;
        if(r<=l||b<=t)return;
        Bitmap picture=Bitmap.createBitmap(sheet,l,t,r-l,b-t);
        int width=dp(player.full?158:116),height=dp(player.full?95:65);
        float ratio=picture.getWidth()/(float)picture.getHeight();
        if(ratio>1)height=Math.min(height,Math.round(width/ratio));else width=Math.min(width,Math.round(height*ratio));
        if(frame.getLayoutParams().width!=width||frame.getLayoutParams().height!=height)
            frame.setLayoutParams(lin(width,height));
        displayed=target;frame.setImageBitmap(picture);frame.setVisibility(VISIBLE);
    }
    private void fetch(){
        if(getVisibility()!=VISIBLE||story==null||loading>=0)return;
        int index=story.at(second)/story.count;
        if(index==loaded||failed.contains(index))return;
        int stamp=version;Story source=story;loading=index;
        job=Bili.load(()->source.decode(index),bitmap->{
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
        Bitmap decode(int index)throws Exception{
            byte[] data=Bili.imageBytes(pages[index]);
            return decode(data);
        }
        static Bitmap decode(byte[] data){
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,o);
            if(o.outWidth<1||o.outHeight<1||o.outWidth>20000||o.outHeight>20000)return null;
            int sample=1;
            while((long)o.outWidth*o.outHeight/sample/sample>3350000L)sample*=2;
            o.inJustDecodeBounds=false;o.inSampleSize=sample;o.inPreferredConfig=Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(data,0,data.length,o);
        }
    }
}
