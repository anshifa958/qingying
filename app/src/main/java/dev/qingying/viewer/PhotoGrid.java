package dev.qingying.viewer;

import android.widget.*;
import org.json.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;

/** Shared gallery layout for posts and video comments. Full-resolution images are fetched on demand. */
final class PhotoGrid {
    private PhotoGrid(){}
    static void attach(Page owner,LinearLayout card,JSONArray pics,Runnable closeThread,boolean compact){
        if(pics==null)return;
        MainActivity a=owner.a;
        float aspect=1.45f;
        List<String> sources=new ArrayList<>();
        for(int i=0;i<pics.length();i++){
            JSONObject p=pics.optJSONObject(i);if(p==null)continue;
            String src=Clip.norm(Clip.or(Clip.field(p,"gif_url"),Clip.or(Clip.field(p,"url"),Clip.or(Clip.field(p,"src"),Clip.field(p,"img_src")))));
            if(src.isEmpty())continue;
            int width=p.optInt("width",p.optInt("img_width")),height=p.optInt("height",p.optInt("img_height"));
            if(sources.isEmpty()&&width>0&&height>0)aspect=Math.min(2.2f,Math.max(compact?.7f:.82f,width/(float)height));
            sources.add(src);
        }
        int total=sources.size(),n=Math.min(9,total),cols=n==1?1:n==2||n==4?2:3;
        for(int start=0;start<n;start+=cols){
            LinearLayout row=row(a);
            boolean wideGif=false;
            for(int j=0;j<cols;j++){
                if(j>0)row.addView(space(a),lin(dp(4),1));
                int index=start+j;
                if(index>=n){row.addView(space(a),weight(0,1));continue;}
                AutoHeight tile=new AutoHeight(a,n==1?aspect:1,0);cut(tile,5);
                String url=sources.get(index);
                String path=android.net.Uri.parse(url).getPath();
                String name=path==null?"":path.toLowerCase(Locale.ROOT);
                // A CDN suffix is only a hint for the badge. Decode the original bytes for every tile.
                tile.addView(new GalleryImage.Tile(a,url),box(M,M));
                if(name.endsWith(".gif")){
                    wideGif=n==1&&aspect>1.5f;
                    TextView gif=label(a,"GIF",10,WHITE);gif.setBackground(round(0x99000000,4));
                    pad(gif,5,1,5,1);
                    tile.addView(gif,pos(W,W,android.view.Gravity.TOP|android.view.Gravity.RIGHT,dp(5),dp(5)));
                }
                if(index==n-1&&total>n){
                    TextView badge=label(a,"+"+(total-n),21,WHITE);badge.setBackgroundColor(0x80000000);tile.addView(badge,box(M,M));
                }
                tile.setContentDescription("查看图片 "+(index+1)+" / "+total);
                click(tile,()->{
                    if(!owner.current())return;
                    if(closeThread!=null)closeThread.run();
                    a.push(new PicturesPage(a,sources,index));
                });
                row.addView(tile,weight(0,W));
            }
            int max=compact&&n==1&&!wideGif?Math.min(dp(170),a.getResources().getDisplayMetrics().widthPixels/2):M;
            // Give a single landscape GIF 15/16 of the actual comment column.
            if(compact&&wideGif)row.setWeightSum(16f/15);
            int inset=compact?0:dp(12);card.addView(row,marg(max,W,inset,dp(4),inset,compact?dp(6):0));
        }
    }
}
