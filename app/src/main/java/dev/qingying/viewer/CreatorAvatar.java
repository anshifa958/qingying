package dev.qingying.viewer;

import android.graphics.*;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import static dev.qingying.viewer.Ui.*;

/** Only explicit official verification is a badge. VIP, level and follower count are unrelated. */
final class CreatorAvatar extends FrameLayout {
    static final int UNKNOWN=-2;
    private static final Path BOLT=new Path();
    static{
        BOLT.moveTo(.63f,.17f);BOLT.lineTo(.26f,.53f);BOLT.lineTo(.46f,.53f);
        BOLT.lineTo(.37f,.84f);BOLT.lineTo(.75f,.44f);BOLT.lineTo(.54f,.44f);BOLT.close();
    }
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ImageView image;
    private final boolean aboveLabel;
    private int type=UNKNOWN;

    static int verification(JSONObject... sources){
        for(JSONObject source:sources){
            if(source==null)continue;
            for(String key:new String[]{"official_verify","Official","official","OfficialVerify"}){
                JSONObject info=source.optJSONObject(key);
                // Mobile live cards return an integer instead of the account card object.
                int type=info!=null?info.optInt("type",UNKNOWN):
                    "official_verify".equals(key)?source.optInt(key,UNKNOWN):UNKNOWN;
                if(type==-1||type==0||type==1)return type;
            }
        }
        return UNKNOWN;
    }
    CreatorAvatar(MainActivity a,String url,int verification){
        this(a,url,verification,false);
    }
    CreatorAvatar(MainActivity a,String url,int verification,boolean aboveLabel){
        super(a);this.aboveLabel=aboveLabel;
        image=Photos.make(a,url);cut(image,64);addView(image,box(M,M));
        verify(verification);
    }
    void photo(String url){Photos.bind(image,url);}
    void whenVisible(Runnable callback){Photos.whenVisible(image,callback);}
    void verify(int value){
        if(type==value)return;
        type=value;
        setContentDescription(type==0?"个人认证":type==1?"机构认证":null);
        invalidate();
    }
    static View mark(MainActivity a,int type){
        return new View(a){
            private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas){
                drawBadge(canvas,pen,type,0,0,Math.min(getWidth(),getHeight()));
            }
        };
    }
    @Override protected void dispatchDraw(Canvas canvas){
        super.dispatchDraw(canvas);
        if(type!=0&&type!=1)return;
        float size=Math.min(dp(25),Math.min(getWidth(),getHeight())*.365f);
        drawBadge(canvas,paint,type,getWidth()-size,aboveLabel?0:getHeight()-size,size);
    }
    private static void drawBadge(Canvas canvas,Paint paint,int type,float x,float y,float size){
        if(size<=0)return;
        int state=canvas.save();
        canvas.translate(x,y);canvas.scale(size,size);
        paint.setColor(paper);canvas.drawCircle(.5f,.5f,.5f,paint);
        paint.setColor(type==0?0xffffbf19:0xff00aeec);canvas.drawCircle(.5f,.5f,.415f,paint);
        paint.setColor(WHITE);canvas.drawPath(BOLT,paint);
        canvas.restoreToCount(state);
    }
}
