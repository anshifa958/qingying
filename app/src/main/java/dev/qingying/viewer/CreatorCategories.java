package dev.qingying.viewer;

import android.app.Dialog;
import android.view.*;
import android.widget.*;
import java.util.List;
import java.util.function.IntConsumer;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The inline strip and the grouped picker always select the same upload index. */
final class CreatorCategories extends LinearLayout {
    private final MainActivity a;
    private final List<CreatorFeed.Section> sections;
    private final int selected,previousX;
    private final IntConsumer choose;
    private final LinearLayout names;
    private final HorizontalScrollView strip;
    private final View more;
    private int viewport=-1;

    CreatorCategories(MainActivity a,List<CreatorFeed.Section> sections,int selected,int previousX,IntConsumer choose){
        super(a);this.a=a;this.sections=sections;this.selected=selected;this.previousX=previousX;this.choose=choose;
        setGravity(CENTER_VERTICAL);strip=rail(a);names=row(a);pad(names,9,0,0,0);strip.addView(names);
        for(int i=0;i<sections.size()+2;i++){
            int index=i;
            TextView tag=chip(index,false);
            click(tag,()->choose.accept(index));
            names.addView(tag,marg(W,dp(28),0,0,dp(9),0));
        }
        addView(strip,weight(0,M));
        LinearLayout end=row(a);
        View line=space(a);line.setBackgroundColor(edge);end.addView(line,lin(1,dp(18)));
        end.addView(button(a,"down",sub,17,"展开投稿分类",this::expand),lin(dp(39),M));
        more=end;addView(more,lin(W,M));
    }
    int offset(){return strip.getScrollX();}
    private TextView chip(int index,boolean expanded){
        boolean active=index==selected;
        String name=index==0?"视频":index==1?"专栏":sections.get(index-2).name;
        TextView t=label(a,name,13,active?accentText:sub);t.setSelected(active);
        if(expanded){t.setMinHeight(dp(34));multi(t,2);pad(t,12,5,12,5);}
        else pad(t,10,0,10,0);
        t.setBackground(active?round(pinkTint,5):expanded?round(pale,5):outline(paper,5,edge,.7f));
        return t;
    }
    @Override protected void onMeasure(int width,int height){
        names.measure(MeasureSpec.UNSPECIFIED,height);
        more.setVisibility(names.getMeasuredWidth()>MeasureSpec.getSize(width)?VISIBLE:GONE);
        super.onMeasure(width,height);
    }
    static int reveal(int previous,int left,int right,int width,int margin){
        if(left>=previous+margin&&right<=previous+width-margin)return previous;
        int free=Math.max(0,width-(right-left));
        return Math.max(0,left-Math.max(margin,free/2));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);
        int width=strip.getWidth();
        if(width==viewport||width<=0)return;
        viewport=width;
        View tag=names.getChildAt(selected);
        if(tag!=null)strip.scrollTo(reveal(previousX,tag.getLeft(),tag.getRight(),width,dp(9)),0);
    }
    private void expand(){
        if(a.isFinishing()||a.isDestroyed())return;
        Dialog sheet=Panels.dialog(a,true);
        LinearLayout panel=Panels.sheet(a);
        LinearLayout title=row(a);pad(title,16,0,0,0);
        title.addView(strong(text(a,"投稿分类",16,ink)),weight(0,M));
        title.addView(button(a,"close",sub,18,"收起投稿分类",sheet::dismiss),lin(dp(48),M));
        panel.addView(title,lin(M,dp(43)));
        ScrollView sc=new ScrollView(a){
            @Override protected void onMeasure(int w,int h){
                int max=Math.round(a.getResources().getDisplayMetrics().heightPixels*.68f);
                if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED)max=Math.min(max,MeasureSpec.getSize(h));
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST));
            }
        };
        LinearLayout body=col(a);body.setBackgroundColor(paper);pad(body,14,13,14,18);sc.addView(body);
        TagFlow basic=new TagFlow(a),series=new TagFlow(a),collections=new TagFlow(a);
        for(int i=0;i<names.getChildCount();i++){
            int index=i;
            TagFlow group=i<2?basic:sections.get(i-2).season?collections:series;
            TextView tag=chip(i,true);
            click(tag,()->{sheet.dismiss();if(selected!=index&&isAttachedToWindow())choose.accept(index);});
            group.addView(tag,new ViewGroup.LayoutParams(W,W));
        }
        body.addView(basic,lin(M,W));
        group(body,"系列",series);group(body,"合集",collections);
        panel.addView(sc,lin(M,W));
        Panels.show(sheet,panel,M,W);
    }
    private void group(LinearLayout body,String title,TagFlow group){
        if(group.getChildCount()==0)return;
        LinearLayout line=row(a);
        line.addView(strong(text(a,title,14,ink)),lin(W,M));
        line.addView(text(a,"  "+group.getChildCount(),12,muted),lin(W,M));
        body.addView(line,marg(M,dp(37),0,dp(6),0,0));
        body.addView(group,lin(M,W));
    }
}
