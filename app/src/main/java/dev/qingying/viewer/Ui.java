package dev.qingying.viewer;

import android.app.Activity;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
import static android.view.Gravity.*;
import static android.view.ViewGroup.LayoutParams.*;

final class Ui {
    static final int M = MATCH_PARENT, W = WRAP_CONTENT;
    static int PINK=0xffff6699,palette,headerTone,headerText,accentFill,accentText;
    static final int BLUE = 0xff23a4e7, WHITE = Color.WHITE, CLEAR = Color.TRANSPARENT;
    static final int LEVEL_SIX=0xffff473d;
    static int paper, back, surface, ink, sub, muted, edge, pale, faint, chip, link, commentLink, pinkTint;
    static float scale,unit;
    static boolean compact;
    static boolean dark;
    static void metrics(Activity a){
        scale=a.getResources().getDisplayMetrics().density;
        int narrow=a.getResources().getConfiguration().smallestScreenWidthDp;
        compact=narrow>0&&narrow<360;
        unit=scale*(compact?Math.max(.88f,narrow/360f):1f);
    }
    static void init(MainActivity a){
        metrics(a);
        dark=AppearancePage.night(a);
        palette=AppearancePage.chosen(a.lib);
        PINK=AppearancePage.accent(palette,dark);
        paper=dark ? 0xff191a20 : WHITE;
        surface=dark ? 0xff24262d : WHITE;
        back=dark ? 0xff111216 : 0xfff1f2f3;
        ink=dark ? 0xffe5e6e9 : 0xff18191c;
        sub=dark ? 0xffadb0ba : 0xff61666d;
        muted=dark ? 0xff9599a5 : 0xff9499a0;
        link=dark ? 0xffd5d8dd : 0xff484c53;
        commentLink=dark ? 0xff82b1d9 : 0xff00699d;
        edge=dark ? 0xff34363e : 0xffe3e5e7;
        pale=dark ? 0xff2f3037 : 0xfff6f7f8;
        faint=dark ? 0xff373a44 : 0xffe8eaed;
        chip=dark ? 0xff333943 : 0xfff4f4f4;
        accentFill=AppearancePage.filled(palette);
        accentText=dark?PINK:accentFill;
        pinkTint=AppearancePage.blend(surface,PINK,dark?.15f:.11f);
        headerTone=palette==0?paper:AppearancePage.blend(paper,PINK,dark?.10f:.08f);
        headerText=palette==0?sub:accentText;
    }
    static ColorStateList checkedTint(){
        return new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{PINK,muted});
    }
    static void styleSwitch(Switch view){
        int[][] states={{android.R.attr.state_checked},{}};
        view.setThumbTintList(new ColorStateList(states,new int[]{PINK,dark?0xffb2b6bf:WHITE}));
        view.setTrackTintList(new ColorStateList(states,new int[]{AppearancePage.blend(surface,PINK,.43f),dark?0xff51545e:0xffd7dae0}));
    }
    static GradientDrawable headerWash(){
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{headerTone,paper});
    }
    static int dp(float n){return Math.round(n*scale);}
    static int usableWidth(MainActivity a){
        View stack=a.stack;
        int width=stack==null?0:stack.getWidth()-stack.getPaddingLeft()-stack.getPaddingRight();
        if(width>0)return width;
        int configured=a.getResources().getConfiguration().screenWidthDp;
        return configured>0?dp(configured):a.getResources().getDisplayMetrics().widthPixels;
    }
    static int usableHeight(MainActivity a){
        View stack=a.stack;
        int height=stack==null?0:stack.getHeight()-stack.getPaddingTop()-stack.getPaddingBottom();
        return height>0?height:a.getResources().getDisplayMetrics().heightPixels;
    }
    static int textRoom(Context context,float sp){
        return Math.round(1.32f*TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                sp*(compact?.94f:1),context.getResources().getDisplayMetrics()));
    }
    static int ux(float pxAt300){return Math.round(pxAt300*unit/1.875f);}
    static void pad(View v,float l,float t,float r,float b){v.setPadding(dp(l),dp(t),dp(r),dp(b));}
    static LinearLayout row(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(CENTER_VERTICAL);return l;}
    static LinearLayout col(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
    static LinearLayout.LayoutParams lin(int w,int h){return new LinearLayout.LayoutParams(w,h);}
    static LinearLayout.LayoutParams weight(int w,int h){return new LinearLayout.LayoutParams(w,h,1);}
    static LinearLayout.LayoutParams marg(int w,int h,int left,int top,int right,int bottom){
        LinearLayout.LayoutParams p=lin(w,h);p.setMargins(left,top,right,bottom);return p;
    }
    static FrameLayout.LayoutParams pos(int w,int h,int gravity,int x,int y){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w,h,gravity);
        if((gravity&Gravity.HORIZONTAL_GRAVITY_MASK)==RIGHT)p.rightMargin=x;else p.leftMargin=x;
        if((gravity&Gravity.VERTICAL_GRAVITY_MASK)==BOTTOM)p.bottomMargin=y;else p.topMargin=y;
        return p;
    }
    static FrameLayout.LayoutParams box(int w,int h){return pos(w,h,TOP|LEFT,0,0);}
    static FrameLayout.LayoutParams xy(int w,int h,int x,int y){return pos(w,h,TOP|LEFT,x,y);}
    static View space(Context c){return new View(c);}
    static void gap(LinearLayout v,float h){v.addView(space(v.getContext()),lin(M,dp(h)));}
    static void fill(LinearLayout v){v.addView(space(v.getContext()),weight(0,1));}
    static void divider(LinearLayout v,int start){
        View line=space(v.getContext());line.setBackgroundColor(edge);
        v.addView(line,marg(M,1,dp(start),0,0,0));
    }
    static TextView text(Context c,CharSequence s,float size,int color){
        TextView t=new TextView(c);
        styleText(t,size,color);
        t.setText(s);
        return t;
    }
    static void styleText(TextView t,float size,int color){
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP,size*(compact?.94f:1));t.setTextColor(color);
        t.setIncludeFontPadding(false);t.setGravity(START|CENTER_VERTICAL);
        t.setMaxLines(1);t.setEllipsize(TextUtils.TruncateAt.END);
        if(Build.VERSION.SDK_INT>=28)t.setFallbackLineSpacing(true);
    }
    static TextView label(Context c,CharSequence s,float size,int color){
        TextView t=text(c,s,size,color);t.setGravity(CENTER);return t;
    }
    static TextView strong(TextView t){t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    static TextView multi(TextView t,int lines){t.setMaxLines(lines);t.setLineSpacing(dp(1.5f),1f);if(Build.VERSION.SDK_INT>=29)t.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);return t;}
    static GradientDrawable round(int color,float rad){return outline(color,rad,CLEAR,0);}
    static GradientDrawable outline(int color,float r,int stroke,float weight){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(scale*r);
        if(weight>0)d.setStroke(Math.max(1,dp(weight)),stroke);return d;
    }
    static void cut(View v,float r){
        v.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View view,Outline o){
            o.setRoundRect(0,0,view.getWidth(),view.getHeight(),r*scale);
        }});v.setClipToOutline(true);
    }
    static void click(View v,Runnable cb){
        v.setOnClickListener(ignored -> cb.run());
        v.setFocusable(false);
    }
    static TextView pill(Context c,String text,boolean accent,Runnable cb){
        TextView t=label(c,text,14,accent?WHITE:accentText);
        t.setBackground(outline(accent?accentFill:CLEAR,30,PINK,accent?0:.7f));pad(t,14,0,14,0);click(t,cb);cut(t,30);return t;
    }
    static ScrollView scroll(Context c){
        ScrollView s=new ScrollView(c);s.setVerticalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);s.setFillViewport(true);return s;
    }
    static HorizontalScrollView rail(Context c){
        HorizontalScrollView s=new HorizontalScrollView(c);s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);return s;
    }
    static Glyph icon(Context c,String id,int color,float size){return new Glyph(c,id,color,size);}
    static Glyph button(Context c,String id,int color,float size,String name,Runnable cb){
        Glyph g=icon(c,id,color,size);g.setContentDescription(name);click(g,cb);return g;
    }
    static FrameLayout bar(Context c,String name,Runnable backAction){
        FrameLayout b=new FrameLayout(c);b.setBackgroundColor(paper);
        b.addView(label(c,name,16,ink),pos(M,M,CENTER,0,0));
        b.addView(button(c,"back",sub,23,"返回",backAction),box(dp(54),M));return b;
    }
    static void keyboard(View v,boolean show){
        InputMethodManager im=(InputMethodManager)v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if(show){v.requestFocus();v.postDelayed(()->{if(v.isAttachedToWindow()&&v.isFocused())im.showSoftInput(v,InputMethodManager.SHOW_IMPLICIT);},140);}
        else im.hideSoftInputFromWindow(v.getWindowToken(),0);
    }
    static void toast(Context c,CharSequence message){Toast.makeText(c,message,Toast.LENGTH_SHORT).show();}
    static CharSequence mark(String title,String term,boolean bold){
        if(TextUtils.isEmpty(term)||TextUtils.isEmpty(title))return title;
        SpannableString s=new SpannableString(title);
        for(int i=0;i<=title.length()-term.length();i++){
            if(title.regionMatches(true,i,term,0,term.length())){
                s.setSpan(new ForegroundColorSpan(PINK),i,i+term.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if(bold)s.setSpan(new StyleSpan(Typeface.BOLD),i,i+term.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i+=term.length()-1;
            }
        }return s;
    }
    static String number(long n){
        if(n<0)return "—"; if(n<10000)return Long.toString(n);
        double size=n>=100000000?n/1e8:n/1e4;
        String v=String.format(Locale.ROOT,"%.1f",Math.floor(size*10.0+.00001)/10.0);
        return (v.endsWith(".0")?v.substring(0,v.length()-2):v)+(n>=100000000?"亿":"万");
    }
    static String time(int sec){
        int t=Math.max(sec,0);
        return t>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",t/3600,t/60%60,t%60):String.format(Locale.ROOT,"%02d:%02d",t/60,t%60);
    }
    static String date(long stamp){
        if(stamp<=0)return "";
        Calendar a=Calendar.getInstance(),b=Calendar.getInstance();b.setTimeInMillis(stamp*1000);
        boolean yr=b.get(Calendar.YEAR)==a.get(Calendar.YEAR);
        return new java.text.SimpleDateFormat(yr?"M月d日":"yyyy年M月d日",Locale.CHINA).format(b.getTime());
    }
    static void fade(View view){
        view.setAlpha(0f);view.animate().alpha(1).setDuration(175).start();
    }
    static View state(Context c,String message,String button,Runnable action){
        LinearLayout v=col(c);v.setGravity(CENTER);pad(v,20,22,20,24);
        v.addView(icon(c,"box",muted,42),lin(dp(58),dp(58)));
        TextView msg=multi(label(c,message,15,sub),6);v.addView(msg,marg(M,W,0,dp(6),0,dp(15)));
        if(action!=null)v.addView(pill(c,button,false,action),lin(W,dp(36)));
        return v;
    }
    static View busy(Context c){
        FrameLayout f=new FrameLayout(c);
        ProgressBar p=new ProgressBar(c);p.setIndeterminateTintList(ColorStateList.valueOf(PINK));
        f.addView(p,pos(dp(26),dp(26),CENTER,0,0));return f;
    }
    /** Wrap tags at their measured text width, including when the font scale changes. */
    static class TagFlow extends ViewGroup{
        TagFlow(Context context){super(context);}
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            int limit=MeasureSpec.makeMeasureSpec(width,MeasureSpec.AT_MOST);
            for(int i=0;i<getChildCount();i++)getChildAt(i).measure(limit,MeasureSpec.UNSPECIFIED);
            setMeasuredDimension(width,resolveSize(arrange(width,false),h));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){arrange(r-l,true);}
        private int arrange(int width,boolean place){
            int x=0,y=0,rowHeight=0,space=dp(8);
            for(int i=0;i<getChildCount();i++){
                View child=getChildAt(i);
                int w=child.getMeasuredWidth(),h=child.getMeasuredHeight();
                if(x>0&&x+w>width){y+=rowHeight+space;x=rowHeight=0;}
                if(place)child.layout(x,y,x+w,y+h);
                x+=w+space;rowHeight=Math.max(rowHeight,h);
            }
            return y+rowHeight;
        }
    }
    /** Reflow existing views when the parent changes size, without recreating click targets. */
    static final class TileGrid extends ViewGroup {
        private final java.util.function.IntUnaryOperator columns;
        private final int across,down;
        private int count,cell;
        TileGrid(Context c,int across,int down,java.util.function.IntUnaryOperator columns){
            super(c);this.across=across;this.down=down;this.columns=columns;
        }
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            count=Math.max(1,columns.applyAsInt(width));
            cell=Math.max(1,(width-across*(count-1))/count);
            int spec=MeasureSpec.makeMeasureSpec(cell,MeasureSpec.EXACTLY);
            for(int i=0;i<getChildCount();i++)getChildAt(i).measure(spec,MeasureSpec.UNSPECIFIED);
            setMeasuredDimension(width,resolveSize(arrange(false),h));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){arrange(true);}
        private int arrange(boolean place){
            int y=0;
            for(int i=0;i<getChildCount();i+=count){
                int rowHeight=0;
                if(i>0)y+=down;
                for(int j=0;j<count&&i+j<getChildCount();j++){
                    View child=getChildAt(i+j);
                    int x=j*(cell+across),height=child.getMeasuredHeight();
                    if(place)child.layout(x,y,x+cell,y+height);
                    rowHeight=Math.max(rowHeight,height);
                }
                y+=rowHeight;
            }
            return y;
        }
    }
    static class AutoHeight extends FrameLayout{
        final float ratio;final int extra;
        AutoHeight(Context c,float ratio,int extra){super(c);this.ratio=ratio;this.extra=extra;}
        @Override protected void onMeasure(int w,int h){
            int height=Math.round(MeasureSpec.getSize(w)/ratio)+extra;
            super.onMeasure(w,MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
        }
    }
}
