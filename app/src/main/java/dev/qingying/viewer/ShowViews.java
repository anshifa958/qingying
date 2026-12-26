package dev.qingying.viewer;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.List;

import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Shared native artwork, headings and filters for the channel, index and list pages. */
final class ShowViews {
    private ShowViews(){}
    static int width(MainActivity a){
        int w=a.stack==null?0:a.stack.getWidth();
        return w>0?w:a.getResources().getDisplayMetrics().widthPixels;
    }
    static int columns(MainActivity a){
        return Math.max(3,Math.min(7,(width(a)+dp(46))/dp(132)));
    }
    static FrameLayout title(MainActivity a,String name){
        FrameLayout h=bar(a,name,a::pop);
        h.addView(button(a,"search",sub,22,"搜索",()->a.search("")),pos(dp(52),M,RIGHT,0,0));
        return h;
    }
    static LinearLayout heading(MainActivity a,String name,String action,Runnable onClick){
        LinearLayout head=row(a);pad(head,12,0,12,0);
        head.addView(strong(text(a,name,16,ink)),weight(0,W));
        if(onClick!=null){
            LinearLayout target=row(a);pad(target,6,0,0,0);
            target.addView(text(a,action,13,muted),lin(W,M));
            target.addView(icon(a,"next",muted,15),lin(ux(30),M));
            click(target,onClick);head.addView(target,lin(W,M));
        }
        return head;
    }
    enum Mode { RANK, FILTER, TAB, PILL }
    static final class Strip extends HorizontalScrollView {
        final LinearLayout row;
        final TextView[] cells;
        final Mode mode;
        final Paint marker=new Paint(Paint.ANTI_ALIAS_FLAG);
        int selected=-1;
        Strip(MainActivity a,String[] labels,int index,Mode mode,Panels.IndexAction cb){
            super(a);this.mode=mode;setHorizontalScrollBarEnabled(false);setOverScrollMode(OVER_SCROLL_NEVER);
            row=row(a);pad(row,mode==Mode.TAB?6:12,0,12,0);addView(row,box(W,M));
            cells=new TextView[labels.length];
            for(int i=0;i<cells.length;i++){
                int n=i;
                TextView t=label(a,labels[i],mode==Mode.TAB?14:13,sub);cells[i]=t;
                int px=mode==Mode.RANK?16:mode==Mode.PILL?13:8;
                pad(t,px,0,px,0);
                int height=mode==Mode.TAB?M:mode==Mode.RANK?ux(55):ux(53);
                row.addView(t,marg(W,height,0,0,mode==Mode.RANK?0:ux(15),0));
                float rad=mode==Mode.FILTER?4:mode==Mode.TAB?0:22;cut(t,rad);
                click(t,()->{if(n!=selected){select(n,true);cb.at(n);}});
            }
            select(index,false);
        }
        void select(int i,boolean smooth){
            if(i<0||i>=cells.length)return;selected=i;
            for(int n=0;n<cells.length;n++){
                boolean on=n==i;TextView t=cells[n];t.setSelected(on);
                t.setTextColor(!on?sub:mode==Mode.RANK?ink:PINK);
                t.setTypeface(on&&mode!=Mode.TAB?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
                if(mode==Mode.TAB)t.setBackground(null);
                else t.setBackground(round(mode==Mode.RANK?(on?back:CLEAR):on?pinkTint:mode==Mode.PILL?back:CLEAR,mode==Mode.FILTER?4:22));
            }
            post(()->{
                if(i!=selected)return;
                View t=cells[i];int left=t.getLeft(),right=t.getRight(),x=getScrollX();
                if(left<x+dp(10)||right>x+getWidth()-dp(10)){
                    int dest=Math.max(0,left+(t.getWidth()-getWidth())/2);
                    if(smooth)smoothScrollTo(dest,0);else scrollTo(dest,0);
                }
            });
        }
        @Override protected void dispatchDraw(Canvas c){
            super.dispatchDraw(c);
            if(mode==Mode.TAB&&selected>=0){
                View v=cells[selected];float x=(v.getLeft()+v.getRight())/2f;
                marker.setColor(PINK);
                c.drawRoundRect(x-dp(14),getHeight()-dp(2.5f),x+dp(14),getHeight(),dp(2),dp(2),marker);
            }
        }
    }
    static LinearLayout railItems(MainActivity a,HorizontalScrollView rail,List<Catalog.Item> items,Catalog.Kind kind,int available){
        rail.removeAllViews();
        LinearLayout line=row(a);line.setGravity(TOP);pad(line,12,0,12,0);
        int w=Math.round((available-dp(24))/(kind==Catalog.Kind.HOT?2.32f:3.25f));
        w=Math.max(dp(84),Math.min(w,kind==Catalog.Kind.HOT?dp(184):dp(138)));
        int i=0;
        for(Catalog.Item card:items){
            i++;
            View tile=tile(a,card,kind,i,false);
            line.addView(tile,marg(w,W,0,0,i==items.size()?0:dp(8),0));
        }
        rail.addView(line,box(W,W));rail.scrollTo(0,0);return line;
    }
    static View tile(MainActivity a,Catalog.Item c,Catalog.Kind mode,int rank,boolean index){
        boolean hot=mode==Catalog.Kind.HOT,coming=mode==Catalog.Kind.COMING;
        boolean horizontal=!index&&mode==null;
        LinearLayout root=col(a);
        if(coming&&!c.date.isEmpty()){
            TextView date=label(a,c.date,12,sub);root.addView(date,lin(M,ux(59)));
        }
        root.addView(poster(a,c,mode,rank,index),lin(M,W));
        TextView name=text(a,c.clip.title,hot?15:horizontal?14:13.8f,ink);
        if(index||horizontal)multi(name,2);
        root.addView(name,marg(M,W,0,ux(11),0,0));
        if(hot||!c.subtitle.isEmpty()){
            LinearLayout byline=row(a);
            byline.addView(text(a,c.subtitle,hot?12.5f:12,muted),weight(0,W));
            if(hot)byline.addView(button(a,"more",muted,14,"更多操作",()->options(a,c)),lin(dp(23),M));
            root.addView(byline,lin(M,hot?dp(23):dp(18)));
        }
        click(root,()->c.open(a));
        root.setOnLongClickListener(v->{options(a,c);return true;});return root;
    }
    static AutoHeight poster(MainActivity a,Catalog.Item c,Catalog.Kind mode,int rank,boolean index){
        boolean hot=mode==Catalog.Kind.HOT,horizontal=!index&&mode==null;
        AutoHeight img=new AutoHeight(a,horizontal?16f/9:3f/4,0);cut(img,hot?8:6);
        img.setBackground(round(faint,6));img.addView(Photos.make(a,c.clip.cover),box(M,M));
        String lower=c.index;
        if(!lower.isEmpty()||index&&!c.score.isEmpty()||mode==Catalog.Kind.RANK){
            View tint=space(a);tint.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{CLEAR,0x25000000,0xae000000}));
            img.addView(tint,pos(M,ux(87),BOTTOM,0,0));
        }
        if(mode==Catalog.Kind.RANK||mode==Catalog.Kind.TOP){
            boolean large=mode==Catalog.Kind.RANK;
            TextView n=strong(label(a,String.valueOf(rank),large?41:13,WHITE));
            n.setTypeface(Typeface.DEFAULT,Typeface.BOLD_ITALIC);
            n.setShadowLayer(ux(4),0,ux(2),0x53000000);
            if(!large){
                int base=rank==1?0xffffad24:rank==2?0xff85b1dd:rank==3?0xffff8872:0xff77839d;
                GradientDrawable tag=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{rank<=3?0xfff5e9c7:base,base});
                float r=dp(7);tag.setCornerRadii(new float[]{0,0,0,0,r,r,0,0});n.setBackground(tag);
            }
            img.addView(n,large?pos(W,ux(98),LEFT|BOTTOM,ux(8),ux(17)):box(ux(48),ux(38)));
        }
        if(!lower.isEmpty()||index&&!c.score.isEmpty()){
            LinearLayout bottom=row(a);bottom.setGravity(BOTTOM);
            TextView info=text(a,lower,hot?12:10,WHITE);info.setGravity((index?LEFT:RIGHT)|BOTTOM);
            if(index)multi(info,2);
            info.setShadowLayer(3f,0,1,0x99000000);
            bottom.addView(info,weight(0,W));
            if(index&&!c.score.isEmpty()){
                TextView rate=strong(text(a,c.score,14,WHITE));pad(rate,3,0,0,0);
                bottom.addView(rate,lin(W,W));
            }
            pad(bottom,6,0,6,4);img.addView(bottom,pos(M,W,BOTTOM,0,0));
        }
        if(!c.clip.badge.isEmpty()&&(index||mode==Catalog.Kind.TOP||mode==Catalog.Kind.HOT)){
            TextView badge=label(a,c.clip.badge,10,WHITE);
            badge.setMaxWidth(dp(74));pad(badge,5,1,5,1);
            badge.setBackground(round(c.clip.badge.contains("会员")?accentFill:BLUE,5));
            img.addView(badge,pos(W,W,TOP|RIGHT,ux(4),ux(8)));
        }
        return img;
    }
    private static void options(MainActivity a,Catalog.Item item){
        Clip clip=item.clip;
        Panels.options(a,clip.title,new String[]{"season".equals(clip.kind)?"查看剧集详情":"打开视频","复制链接","分享"},-1,i->{
            if(i==0)item.open(a);else if(i==1)a.copy(clip.url());else Panels.share(a,clip);
        });
    }
    static void grid(MainActivity a,LinearLayout root,List<Catalog.Item> items,boolean index){
        append(a,root,items,index,0);
    }
    /** Keep complete rows and their image bindings stable across page requests. */
    static void append(MainActivity a,LinearLayout root,List<Catalog.Item> items,boolean index,int oldSize){
        int count=index?columns(a):Math.max(2,Math.min(5,width(a)/dp(176)));
        int start=oldSize-oldSize%count;
        if(start<oldSize&&root.getChildCount()>0)root.removeViewAt(root.getChildCount()-1);
        for(int i=start;i<items.size();i+=count){
            LinearLayout line=row(a);line.setGravity(TOP);pad(line,12,0,12,0);
            for(int j=0;j<count;j++){
                if(j!=0)line.addView(space(a),lin(dp(8),1));
                View v=i+j<items.size()?tile(a,items.get(i+j),null,0,index):space(a);
                line.addView(v,weight(0,W));
            }
            root.addView(line,marg(M,W,0,0,0,dp(14)));
        }
    }
}
