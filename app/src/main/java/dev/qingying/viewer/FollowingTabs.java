package dev.qingying.viewer;

import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Two independent, lazily initialized streams. Each retains its cursor and scroll offset. */
final class FollowingTabs extends LinearLayout {
    private final MainPage parent;
    private final MainActivity a;
    private final SwipeDeck holder;
    private final FrameLayout[] panes=new FrameLayout[2];
    private boolean closed;
    private final FrameLayout[] select=new FrameLayout[2];
    private final TextView[] captions=new TextView[2];
    private final FollowingView[] streams=new FollowingView[2];
    private int active=-1;
    FollowingTabs(MainPage page){
        super(page.a);parent=page;a=page.a;setOrientation(VERTICAL);setBackgroundColor(paper);
        FrameLayout bar=new FrameLayout(a);LinearLayout tabs=row(a);tabs.setGravity(CENTER);
        for(int i=0;i<2;i++){
            int tab=i;
            if(i!=0)tabs.addView(space(a),lin(ux(26),1));
            FrameLayout cell=select[i]=new FrameLayout(a);
            TextView t=captions[i]=label(a,i==0?"视频":"综合",15,sub);
            cell.addView(t,pos(ux(56),ux(40),TOP|CENTER_HORIZONTAL,0,ux(30)));
            click(cell,()->choose(tab,true));
            tabs.addView(cell,lin(ux(116),M));
        }
        bar.addView(tabs,pos(W,M,CENTER,0,0));
        bar.addView(button(a,"publish",PINK,21.5f,"发布动态",this::compose),pos(ux(87),ux(76),RIGHT|TOP,0,ux(7)));
        addView(bar,lin(M,ux(83)));divider(this,0);
        holder=new SwipeDeck(a,1);
        for(int i=0;i<2;i++){
            panes[i]=new FrameLayout(a);panes[i].setBackgroundColor(back);holder.addView(panes[i],box(M,M));
        }
        holder.cb=new SwipeDeck.Listener(){
            public void moving(float pos){
                int other=1-active;
                if(active>=0&&Math.abs(pos-active)>.035f&&streams[other]==null)ensure(other);
            }
            public void settled(int target){selected(target);}
        };
        addView(holder,weight(M,0));selected(1);
    }
    private void compose(){
        if(!parent.current()||!a.account.logged)return;
        a.push(new PostPage(a,()->{
            if(parent.current()&&parent.following==this){
                boolean exists=streams[1]!=null;choose(1,false);if(exists)reload();
            }
        }));
    }
    private void ensure(int which){
        if(closed||streams[which]!=null)return;
        streams[which]=new FollowingView(parent,0,which==0?"video":"all");
        panes[which].addView(streams[which],box(M,M));
    }
    void choose(int which,boolean tap){
        if(closed)return;
        if(which==active){if(tap)reload();return;}
        ensure(which);holder.go(which);
    }
    private void selected(int which){
        if(closed||active==which)return;
        ensure(which);active=which;
        for(int i=0;i<2;i++){
            boolean on=i==which;FrameLayout cell=select[i];TextView text=captions[i];
            cell.setSelected(on);text.setSelected(on);text.setTextColor(on?PINK:sub);
            text.setTypeface(on?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);text.setTextSize(on?18:14.92f);
            cell.setLayoutParams(lin(ux(on?128:116),M));
            text.setLayoutParams(pos(ux(on?68:56),ux(on?49:40),TOP|CENTER_HORIZONTAL,0,ux(30)));
        }
    }
    void relationsChanged(){
        if(!closed)for(FollowingView stream:streams)if(stream!=null)stream.reload();
    }
    void reload(){
        if(closed||active<0)return;
        FollowingView v=streams[active];v.scroll.scrollTo(0,0);v.reload();
    }
    void close(){closed=true;holder.cb=null;for(FollowingView v:streams)if(v!=null)v.stop();}
}
