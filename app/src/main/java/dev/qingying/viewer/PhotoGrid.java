package dev.qingying.viewer;

import android.app.Dialog;
import android.widget.*;
import org.json.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;

/** Shared gallery layout for posts and video comments. Full-resolution images are fetched on demand. */
final class PhotoGrid {
    private PhotoGrid(){}
    static void attach(Page owner,LinearLayout card,JSONArray pics,Dialog sheet,boolean compact){
        if(pics==null)return;
        MainActivity a=owner.a;
        float aspect=1.45f;
        List<String> sources=new ArrayList<>();
        for(int i=0;i<pics.length();i++){
            JSONObject p=pics.optJSONObject(i);if(p==null)continue;
            String src=Clip.norm(Clip.or(Clip.field(p,"url"),Clip.or(Clip.field(p,"src"),Clip.field(p,"img_src"))));
            if(src.isEmpty())continue;
            int width=p.optInt("width",p.optInt("img_width")),height=p.optInt("height",p.optInt("img_height"));
            if(sources.isEmpty()&&width>0&&height>0)aspect=Math.min(2.2f,Math.max(compact?.7f:.82f,width/(float)height));
            sources.add(src);
        }
        int total=sources.size(),n=Math.min(9,total),cols=n==1?1:n==2||n==4?2:3;
        for(int start=0;start<n;start+=cols){
            LinearLayout row=row(a);
            for(int j=0;j<cols;j++){
                if(j>0)row.addView(space(a),lin(dp(4),1));
                int index=start+j;
                if(index>=n){row.addView(space(a),weight(0,1));continue;}
                AutoHeight tile=new AutoHeight(a,n==1?aspect:1,0);cut(tile,5);
                tile.addView(Photos.make(a,sources.get(index)),box(M,M));
                if(index==n-1&&total>n){
                    TextView badge=label(a,"+"+(total-n),21,WHITE);badge.setBackgroundColor(0x80000000);tile.addView(badge,box(M,M));
                }
                tile.setContentDescription("查看图片 "+(index+1)+" / "+total);
                click(tile,()->{
                    if(!owner.current())return;
                    if(sheet!=null)sheet.dismiss();
                    a.push(new PicturesPage(a,sources,index));
                });
                row.addView(tile,weight(0,W));
            }
            int max=compact&&n==1?Math.min(dp(170),a.getResources().getDisplayMetrics().widthPixels/2):M;
            int inset=compact?0:dp(12);card.addView(row,marg(max,W,inset,dp(4),inset,compact?dp(6):0));
        }
    }
}
