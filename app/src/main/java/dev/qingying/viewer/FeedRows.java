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
    private final Runnable onHide,onRefresh;
    private int columns,kind,boundary;
    private boolean scheduled;
    java.util.function.LongConsumer onVisible;
    private static final int LIVE=0,TILES=1,SINGLE=2,POPULAR=3;

    FeedRows(MainActivity a,PullScroll scroll,Runnable onHide,Runnable onRefresh){
        super(a);this.a=a;this.scroll=scroll;this.onHide=onHide;this.onRefresh=onRefresh;setOrientation(VERTICAL);
    }
    private View refreshMarker(){
        LinearLayout line=row(a);line.setGravity(Gravity.CENTER);
        line.addView(label(a,"刚刚看到这里，点击刷新",13,PINK),lin(W,M));
        line.addView(icon(a,"feedRefresh",PINK,17),marg(dp(17),M,dp(11),0,0,0));
        click(line,onRefresh);line.setFocusable(true);
        return line;
    }
    void bind(List<Clip> data,int lane,boolean single,int marker,int availableColumns,int headerHeight){
        int mode=lane==HomePanel.LIVE?LIVE:lane==HomePanel.HOT?POPULAR:single?SINGLE:TILES;
        int across=mode==LIVE||mode==TILES?availableColumns:1;
        int split=lane==HomePanel.RECOMMEND&&marker>0&&marker<data.size()?marker:0;
        if(columns!=across||kind!=mode||boundary!=split){
            columns=across;kind=mode;boundary=split;removeAllViews();
        }
        int edge=mode==LIVE?ux(16):mode==TILES?ux(9):0;
        int i=0;
        for(int first=0;first<data.size();){
            if(split>0&&first==split){
                if(i==getChildCount())addView(refreshMarker(),marg(M,dp(50),edge,edge,edge,0));
                i++;
            }
            // A partial row before the marker belongs entirely to the new batch.
            int end=Math.min(first<split?split:data.size(),first+columns);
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
            if(scroll.getScrollY()<=headerHeight&&i<4)slot.display(true);
            first=end;i++;
        }
        if(getChildCount()>i)removeViews(i,getChildCount()-i);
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
            if(!(getChildAt(i) instanceof Slot slot))continue;
            if(slot.getHeight()==0)continue;
            boolean visible=slot.getBottom()>=y-pad&&slot.getTop()<=y+h+pad;
            slot.display(visible);
            if(onVisible!=null&&isShown()&&slot.getBottom()>y&&slot.getTop()<y+h)
                for(Clip clip:slot.data)onVisible.accept(clip.aid);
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
            if(kind==SINGLE||kind==POPULAR)height=Cards.rowHeight(a,ux(176))+2*ux(19);
            else{
                boolean live=kind==LIVE;
                int space=MeasureSpec.getSize(w)-ux(live?15:10)*(columns-1);
                int width=Math.max(1,(space+columns-1)/columns);
                height=Math.round(width/(live?16f/9:4f/3))+Cards.foot(a,live);
            }
            super.onMeasure(w,MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }
        void display(boolean on){
            if(!on){if(getChildCount()>0)removeAllViews();return;}
            if(getChildCount()!=0||data==null)return;
            View view=(kind==LIVE||kind==TILES)?Cards.tileRow(a,data,columns,kind==LIVE,onHide):
                Cards.horizontal(a,data.get(0),kind==SINGLE?Cards.RECOMMEND:Cards.POPULAR,"",0,kind==SINGLE?onHide:null);
            addView(view,box(M,M));
        }
    }
}
