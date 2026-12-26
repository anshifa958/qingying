package dev.qingying.viewer;

import android.app.Dialog;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Keep the player usable above the portrait chapter list. Full-screen uses a side sheet. */
final class ChapterPanel extends LinearLayout {
    private final VideoPage page;
    private final MainActivity a;
    private final Chapters source;
    private final long duration;
    private final boolean side;
    private final int width,thumbWidth,thumbHeight,count;
    private final ListView list;
    private Dialog dialog;
    private int current;
    ChapterPanel(VideoPage page,Chapters source,long duration){
        super(page.a);this.page=page;a=page.a;this.source=source;this.duration=duration;
        current=source.index(page.player.engine.getCurrentPosition());count=source.count(duration);
        side=Panels.landscapePlayer(a);
        int screen=a.getResources().getDisplayMetrics().widthPixels;
        width=side?Math.min(dp(346),Math.max(dp(286),Math.round(screen*.39f))):screen;
        thumbWidth=Math.min(dp(128),Math.round(width*.40f));thumbHeight=Math.round(thumbWidth*9f/16);
        setOrientation(VERTICAL);setBackgroundColor(side?0xe0000000:paper);setClickable(true);
        LinearLayout head=row(a);pad(head,12,side?8:0,0,0);
        head.addView(text(a,"章节",14.5f,side?0xccffffff:ink),weight(0,M));
        if(!side)head.addView(button(a,"close",sub,20,"关闭章节",this::close),lin(dp(46),M));
        addView(head,lin(M,dp(45)));if(!side)divider(this,0);
        list=new ListView(a);list.setDivider(null);list.setVerticalScrollBarEnabled(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,index,id)->{
            close();
            if(page.current()&&page.clip.chapters==source){
                page.player.seek(source.starts[index]);
                page.player.chrome.show(true);page.player.showForMoment();
            }
        });
        addView(list,weight(M,0));
    }
    void open(){
        page.chapterPanel=this;
        if(!page.player.full){
            page.addView(this,xy(M,M,0,page.player.getBottom()));
        }else{
            dialog=Panels.dialog(a,!side);
            dialog.setOnDismissListener(d->{if(page.chapterPanel==this)page.chapterPanel=null;});
            if(side)Panels.side(a,dialog,this,width,0);
            else Panels.show(dialog,this,M,page.sheetHeight());
        }
        if(side&&current>0)list.post(()->list.setSelectionFromTop(current,Math.max(0,(list.getHeight()-thumbHeight-dp(20))/2)));
    }
    void close(){
        if(page.chapterPanel==this)page.chapterPanel=null;
        if(dialog!=null)dialog.dismiss();else page.removeView(this);
    }
    void update(long ms){
        if(page.clip.chapters!=source){close();return;}
        int now=source.index(ms);
        if(now==current)return;
        current=now;adapter.notifyDataSetChanged();
    }
    private final class Row extends LinearLayout {
        final ImageView image;
        final TextView title,range;
        final Glyph playing;
        Row(){
            super(a);setGravity(CENTER_VERTICAL);pad(this,12,10,10,10);
            image=Photos.make(a,"");cut(image,4);
            addView(image,lin(thumbWidth,thumbHeight));
            LinearLayout body=col(a);pad(body,10,0,0,0);
            LinearLayout name=row(a);
            playing=icon(a,"levels",PINK,13);
            name.addView(playing,marg(dp(13),dp(18),0,0,dp(4),0));
            title=multi(text(a,"",14,ink),2);name.addView(title,weight(0,W));
            body.addView(name,lin(M,W));
            range=text(a,"",12.5f,side?0xffabadb2:muted);body.addView(range,lin(M,dp(19)));
            addView(body,weight(0,W));
        }
        void bind(int i){
            String src=Clip.or(source.covers[i],page.clip.cover);
            if(!src.equals(image.getTag()))Photos.bind(image,src);
            playing.setVisibility(i==current?VISIBLE:GONE);
            title.setText(source.titles[i]);title.setTextColor(i==current?PINK:side?WHITE:ink);
            range.setText(time((int)(source.starts[i]/1000))+" - "+time((int)((source.end(i,duration)+999)/1000)));
        }
    }
    private final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return count;}
        public String getItem(int pos){return source.titles[pos];}
        public long getItemId(int pos){return source.starts[pos];}
        public View getView(int pos,View old,ViewGroup parent){
            Row v=old instanceof Row row?row:new Row();v.bind(pos);return v;
        }
    };
}
