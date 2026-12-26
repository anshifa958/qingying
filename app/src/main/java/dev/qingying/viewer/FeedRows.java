package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;

/**
 * Preserve ScrollView's stable scroll range and the existing pull-to-refresh gesture while
 * only materializing the nearby card rows. An appended page reuses the preceding complete rows.
 */
final class FeedRows extends LinearLayout {
    private final MainActivity a;
    private final PullScroll scroll;
    private final Runnable onHide;
    private int columns,kind;
    private boolean scheduled;
    private static final int LIVE=0,TILES=1,SINGLE=2,POPULAR=3;

    FeedRows(MainActivity a,PullScroll scroll,Runnable onHide){
        super(a);this.a=a;this.scroll=scroll;this.onHide=onHide;setOrientation(VERTICAL);
    }
    void bind(List<Clip> data,int lane,boolean single){
        int mode=lane==HomePanel.LIVE?LIVE:lane==HomePanel.HOT?POPULAR:single?SINGLE:TILES;
        int across=mode==LIVE||mode==TILES?Cards.columns(a):1;
        if(columns!=across||kind!=mode){columns=across;kind=mode;removeAllViews();}
        int n=(data.size()+columns-1)/columns;
        int edge=mode==LIVE?ux(16):mode==TILES?ux(9):0;
        for(int i=0;i<n;i++){
            int first=i*columns,end=Math.min(data.size(),first+columns);
            Slot slot;
            if(i<getChildCount())slot=(Slot)getChildAt(i);
            else{
                slot=new Slot();
                addView(slot,marg(M,W,edge,edge,edge,0));
            }
            List<Clip> part=data.subList(first,end);
            if(slot.data==null||!part.equals(slot.data)){
                slot.removeAllViews();slot.data=new ArrayList<>(part);
            }
            if(scroll.getScrollY()==0&&i<4)slot.display(true);
        }
        if(getChildCount()>n)removeViews(n,getChildCount()-n);
        schedule();
    }
    void schedule(){
        if(scheduled||!isAttachedToWindow())return;
        scheduled=true;postOnAnimation(window);
    }
    private final Runnable window=new Runnable(){public void run(){
        scheduled=false;
        if(!isAttachedToWindow()||isLayoutRequested()||!(getParent() instanceof View))return;
        int h=scroll.getHeight();
        if(h<1||getHeight()==0)return;
        int y=scroll.getScrollY()-((View)getParent()).getTop()-getTop();
        int pad=Math.max(dp(280),h*2/3);
        for(int i=0;i<getChildCount();i++){
            Slot slot=(Slot)getChildAt(i);
            if(slot.getHeight()==0)continue;
            boolean visible=slot.getBottom()>=y-pad&&slot.getTop()<=y+h+pad;
            slot.display(visible);
        }
    }};
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();schedule();}
    @Override protected void onDetachedFromWindow(){removeCallbacks(window);scheduled=false;super.onDetachedFromWindow();}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);schedule();
    }
    private final class Slot extends FrameLayout {
        List<Clip> data;
        Slot(){super(FeedRows.this.a);}
        @Override protected void onMeasure(int w,int h){
            int height;
            if(kind==SINGLE||kind==POPULAR)height=ux(176)+2*ux(19);
            else{
                boolean live=kind==LIVE;
                int space=MeasureSpec.getSize(w)-ux(live?15:10)*(columns-1);
                int width=Math.max(1,(space+columns-1)/columns);
                height=Math.round(width/(live?16f/9:4f/3))+Cards.foot(live);
            }
            super.onMeasure(w,MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }
        void display(boolean on){
            if(!on){if(getChildCount()>0)removeAllViews();return;}
            if(getChildCount()!=0||data==null)return;
            View view=columns>1?Cards.tileRow(a,data,columns,kind==LIVE,onHide):
                Cards.horizontal(a,data.get(0),kind==SINGLE?Cards.RECOMMEND:Cards.POPULAR,"",0,kind==SINGLE?onHide:null);
            addView(view,box(M,M));
        }
    }
}
