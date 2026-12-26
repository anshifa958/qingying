package dev.qingying.viewer;

import android.widget.*;
import android.view.View;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The ring and label are static, so an avatar never flashes while scrolling. */
final class LiveBadge {
    static FrameLayout portrait(MainActivity a,Clip live){
        return portrait(a,live,null);
    }
    static FrameLayout portrait(MainActivity a,Clip live,VideoPage source){
        boolean inVideo=source!=null;
        FrameLayout frame=new FrameLayout(a);
        FrameLayout ring=new FrameLayout(a);ring.setBackground(outline(paper,32,PINK,1));
        int inset=inVideo?1:3;
        pad(ring,inset,inset,inset,inset);
        ring.addView(LiveHost.portrait(a,live,true),box(M,M));
        int diameter=dp(inVideo?30:54);
        if(inVideo){
            View outer=space(a);outer.setBackground(outline(CLEAR,20,PINK,.6f));
            frame.addView(outer,pos(dp(35),dp(35),TOP|CENTER_HORIZONTAL,0,0));
        }
        frame.addView(ring,pos(diameter,diameter,TOP|CENTER_HORIZONTAL,0,inVideo?dp(2.5f):0));
        LinearLayout badge=row(a);badge.setGravity(CENTER);
        badge.setBackground(outline(PINK,10,paper,1));
        badge.addView(icon(a,"levels",WHITE,11),lin(dp(12),M));
        badge.addView(strong(label(a,"直播中",10,WHITE)),lin(W,M));
        frame.addView(badge,pos(dp(inVideo?52:54),dp(16),BOTTOM|CENTER_HORIZONTAL,0,0));
        frame.setContentDescription(live.author+"，直播中，进入直播间");
        click(frame,()->{
            if(inVideo)source.visitBroadcast(live);
            else a.open(live);
        });return frame;
    }
    private LiveBadge(){}
}
