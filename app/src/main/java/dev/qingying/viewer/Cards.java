package dev.qingying.viewer;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class Cards {
    static final int POPULAR=0, SEARCH=1, RELATED=2, HISTORY=3, RANK=4, RECOMMEND=5, LATER=6, FAVORITE=7, SUBSCRIPTION=8;
    static String listTime(Clip clip,int mode){
        if(mode==FAVORITE)return CommentTime.label(clip.favoriteAt,"");
        if(mode==LATER||mode==HISTORY||!"video".equals(clip.kind))return "";
        return clip.publishedLabel();
    }
    static TextView metric(Context a,LinearLayout row,String icon,long value){
        row.addView(Ui.icon(a,icon,WHITE,15),lin(ux(29),M));
        TextView t=text(a,value>0?number(value):"-",10.5f,WHITE);t.setShadowLayer(2,0,1,0x55000000);pad(t,2,0,4,0);row.addView(t,lin(W,M));return t;
    }
    static int foot(boolean live){return ux(live?94:161);}
    static View tile(MainActivity a,Clip v,Runnable hide){
        boolean live="live".equals(v.kind);
        AutoHeight card=new AutoHeight(a,live?16/9f:4/3f,foot(live));
        card.setBackgroundColor(surface);cut(card,4);
        LinearLayout parts=col(a);card.addView(parts,box(M,M));
        FrameLayout img=new FrameLayout(a);parts.addView(img,weight(M,0));
        ImageView pic=Photos.make(a,v.cover);img.addView(pic,box(M,M));
        View shade=space(a);shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0x96000000}));
        img.addView(shade,pos(M,dp(34),BOTTOM,0,0));
        LinearLayout stats=row(a);
        if(live){
            stats.addView(icon(a,"eye",WHITE,15),lin(dp(16),M));
            stats.addView(text(a,Clip.or(v.badge,number(v.views)),10.5f,WHITE),lin(W,M));
            TextView area=text(a,v.zone,10.5f,WHITE);area.setGravity(END|CENTER_VERTICAL);pad(area,5,0,0,0);
            stats.addView(area,weight(0,M));
        }else{
            metric(a,stats,"video",v.views);stats.addView(space(a),lin(ux(10),1));metric(a,stats,"dm",v.dm);
            fill(stats);
            String t=time(v.duration);if(t.length()==5&&t.startsWith("0"))t=t.substring(1);
            TextView duration=text(a,v.duration==0?"":t,10,WHITE);duration.setShadowLayer(2,0,1,0x66000000);
            stats.addView(duration,lin(W,M));
        }
        FrameLayout.LayoutParams sp=pos(M,ux(30),BOTTOM,0,ux(8));sp.leftMargin=sp.rightMargin=ux(15);img.addView(stats,sp);
        FrameLayout foot=new FrameLayout(a);parts.addView(foot,lin(M,foot(live)));
        if(live){
            CreatorAvatar avatar=LiveHost.portrait(a,v,false);
            foot.addView(avatar,xy(ux(56),ux(56),ux(15),ux(18)));
            TextView t=text(a,v.title,14,ink);
            FrameLayout.LayoutParams p=xy(M,ux(38),ux(84),ux(10));p.rightMargin=ux(10);foot.addView(t,p);
            TextView who=text(a,v.author,12,muted);p=xy(M,ux(36),ux(84),ux(47));p.rightMargin=ux(40);foot.addView(who,p);
            foot.addView(button(a,"more",muted,15,"更多",()->{
                String[] actions=v.mid>0?new String[]{"主播主页","复制直播间链接"}:new String[]{"复制直播间链接"};
                Panels.options(a,v.author,actions,-1,i->{
                    if(v.mid>0&&i==0)a.push(new CreatorPage(a,v.mid,v.author));else a.copy(v.uri);
                });
            }),pos(ux(40),ux(51),BOTTOM|RIGHT,0,ux(4)));
        }else{
            TextView t=multi(text(a,v.title,14,ink),2);t.setLineSpacing(0,1);t.setGravity(TOP|START);
            FrameLayout.LayoutParams f=xy(M,ux(84),ux(15),ux(16));f.rightMargin=ux(15);foot.addView(t,f);
            LinearLayout author=new CardByline(a,v);
            f=xy(M,ux(38),ux(15),ux(108));f.rightMargin=ux(45);foot.addView(author,f);
            foot.addView(button(a,"more",muted,16,"更多",()->Panels.more(a,v,hide)),pos(ux(47),ux(56),BOTTOM|RIGHT,0,ux(4)));
        }
        click(card,()->a.open(v));
        if(!live)card.setOnLongClickListener(x->{Panels.more(a,v,hide);return true;});
        return card;
    }
    static int columns(MainActivity a){
        int w=a.getResources().getConfiguration().screenWidthDp;
        return Math.min(5,Math.max(2,w/190));
    }
    static void grid(MainActivity a,LinearLayout root,List<Clip> items,boolean live,Runnable hide){
        int edgeGap=ux(live?16:9);
        int cols=columns(a);
        for(int i=0;i<items.size();i+=cols){
            View v=tileRow(a,items.subList(i,Math.min(i+cols,items.size())),cols,live,hide);
            root.addView(v,marg(M,W,edgeGap,edgeGap,edgeGap,0));
        }
    }
    static View tileRow(MainActivity a,List<Clip> items,int cols,boolean live,Runnable hide){
        LinearLayout row=Ui.row(a);row.setGravity(TOP);
        for(int i=0;i<cols;i++){
            if(i>0)row.addView(space(a),lin(ux(live?15:10),2));
            row.addView(i<items.size()?tile(a,items.get(i),hide):space(a),weight(0,W));
        }
        return row;
    }
    static View horizontal(MainActivity a,Clip v,int mode,String term,int rank){return horizontal(a,v,mode,term,rank,null);}
    static View horizontal(MainActivity a,Clip v,int mode,String term,int rank,Runnable hide){
        return horizontal(a,v,mode,term,rank,hide,null);
    }
    static View horizontal(MainActivity a,Clip v,int mode,String term,int rank,Runnable hide,Runnable removeFavorite){
        return horizontal(a,v,mode,term,rank,hide,removeFavorite,null);
    }
    static View horizontal(MainActivity a,Clip v,int mode,String term,int rank,Runnable hide,Runnable remove,Glyph choice){
        boolean later=mode==LATER,saved=later||mode==FAVORITE||mode==SUBSCRIPTION;
        boolean small=mode==RELATED||saved,hist=mode==HISTORY,search=mode==SEARCH,chart=mode==RANK;
        int coverW=small?240:hist?255:search?323:chart?281:313;
        int coverH=small?135:hist?143:search?182:chart?(v.kind.equals("season")?183:175):176;
        int in=search||hist||later?23:19,step=coverH+2*in;
        int width=Math.min(ux(coverW),Math.round(a.getResources().getDisplayMetrics().widthPixels*.45f)),height=ux(coverH);
        LinearLayout root=col(a);root.setBackgroundColor(paper);
        LinearLayout row=row(a);row.setGravity(TOP);
        root.addView(row,marg(M,height,ux(23),ux(in),ux(23),ux(in)-1+(mode==FAVORITE?ux(9):0)));
        if(choice!=null)row.addView(choice,marg(ux(42),ux(42),0,(height-ux(42))/2,ux(15),0));
        FrameLayout thumb=new FrameLayout(a);thumb.setBackgroundColor(faint);cut(thumb,4);
        thumb.addView(Photos.make(a,v.cover),box(M,M));
        if(v.duration>0){
            String end=time(v.duration);
            if((hist||later)&&WatchRecords.watched(v))end="已看完";
            else if(hist||later&&v.position>0)end=time(v.position)+" / "+end;else if(search&&v.parts>1)end="共"+v.parts+"集 "+end;
            TextView t=label(a,end,10,WHITE);pad(t,3,0,3,0);t.setBackground(round(0x87000000,3));
            thumb.addView(t,pos(W,ux(30),BOTTOM|RIGHT,ux(7),ux(7)));
        }
        if(hist&&v.duration==0&&!v.badge.isEmpty()){
            TextView flag=label(a,v.badge,11,WHITE);pad(flag,4,0,4,0);flag.setBackground(round(0x99000000,3));
            thumb.addView(flag,pos(W,ux(33),BOTTOM|RIGHT,ux(7),ux(7)));
        }
        if((hist||later)&&v.duration>0){
            View track=space(a);track.setBackgroundColor(PINK);
            thumb.addView(track,pos(Math.min(width,Math.round(width*(float)v.position/v.duration)),ux(4),BOTTOM|LEFT,0,0));
        }
        if(chart){
            TextView n=label(a,""+rank,12,WHITE);n.setTypeface(Typeface.DEFAULT,Typeface.BOLD_ITALIC);
            n.setBackgroundColor(rank==1?0xffff815f:rank==2?0xfff0a054:rank==3?0xffc29575:0x99000000);
            thumb.addView(n,box(ux(57),ux(37)));
            if(!v.badge.isEmpty()){TextView b=label(a,v.badge,10,WHITE);pad(b,4,0,4,0);b.setBackground(round(accentFill,3));thumb.addView(b,pos(W,ux(30),TOP|RIGHT,dp(3),dp(3)));}
        }
        row.addView(thumb,lin(width,height));
        row.addView(space(a),lin(ux(saved?19:search||hist||small?15:19),1));
        FrameLayout info=new FrameLayout(a);row.addView(info,weight(0,M));
        LinearLayout stack=col(a);info.addView(stack,box(M,M));
        TextView title=multi(text(a,mark(v.title,term,false),13.87f,search&&!dark?0xff333333:ink),2);
        title.setGravity(TOP|START);title.setLineSpacing(0,1);
        if(hist&&v.parts>1&&!v.episode.isEmpty())title.setText(mark(v.title+" · "+v.episode,term,false));
        stack.addView(title,lin(M,hist?ux(72):saved?ux(67):W));
        stack.addView(space(a),weight(M,0));
        String when=mode==RECOMMEND&&a.lib.feedSource()!=FeedSource.WEB?"":listTime(v,mode);
        boolean byline=mode==RECOMMEND||mode==POPULAR&&v.orientation==2;
        if(byline)stack.addView(new CardByline(a,v),lin(M,dp(20)));
        else {LinearLayout who=row(a);
        if("live".equals(v.kind))who.addView(LiveHost.portrait(a,v,false),lin(ux(36),ux(36)));
        else who.addView(icon(a,"upmark",muted,15),lin(ux(29),M));
        String author=search||when.isEmpty()?v.author:(when+"  "+v.author).trim();
        TextView name=text(a,author,12.25f,muted);pad(name,3,0,0,0);who.addView(name,weight(0,M));stack.addView(who,lin(M,ux(36)));}
        LinearLayout stats=row(a);pad(stats,0,0,hist?(choice==null?28:0):14,0);
        if(hist){
            String stamp=v.recorded>0?date(v.recorded)+" "+new java.text.SimpleDateFormat("HH:mm",Locale.CHINA).format(new Date(v.recorded*1000)):date(v.published);
            stats.addView(icon(a,"history",muted,14),lin(ux(30),M));
            stats.addView(text(a," "+stamp,11.6f,muted),weight(0,M));
        }else{
            stats.addView(icon(a,"video",muted,15),lin(ux(29),M));
            TextView count=text(a," "+number(v.views)+(search&&!when.isEmpty()?" · "+when:""),12.2f,muted);
            stats.addView(count,search?weight(0,M):lin(W,M));
            if(!search){
                stats.addView(icon(a,"dm",muted,15),marg(ux(29),M,ux(17),0,0,0));
                stats.addView(text(a," "+number(v.dm),12.2f,muted),weight(0,M));
                if(byline&&!when.isEmpty())stats.addView(text(a,when,11.5f,muted),lin(W,M));
            }
        }
        stack.addView(stats,lin(M,ux(36)));
        if(choice!=null){divider(root,42);return root;}
        Runnable menu=()->{
            if(hist)Panels.historyMore(a,v,remove);else Panels.more(a,v,hide,remove);
        };
        if(hist||v.kind.equals("video"))info.addView(button(a,"more",muted,16,hist?"历史记录操作":"视频操作",menu),
            pos(ux(hist?55:remove!=null?49:39),ux(remove!=null?53:49),BOTTOM|RIGHT,0,0));
        divider(root,12);
        click(root,()->a.open(v));if(!hist&&v.kind.equals("video"))root.setOnLongClickListener(x->{menu.run();return true;});
        return root;
    }
    static void batch(MainActivity a,LinearLayout out,List<Clip> clips,int mode,String keyword,int start){
        int end=Math.min(start+20,clips.size());
        for(int i=start;i<end;i++)out.addView(horizontal(a,clips.get(i),mode,keyword,i+1),lin(M,W));
        if(end<clips.size()){
            TextView more=label(a,"加载更多",14,sub);click(more,()->{out.removeView(more);batch(a,out,clips,mode,keyword,end);});out.addView(more,lin(M,dp(50)));
        }
    }
}
