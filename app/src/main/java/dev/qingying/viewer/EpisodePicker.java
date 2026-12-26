package dev.qingying.viewer;

import android.app.Dialog;
import android.view.*;
import android.widget.*;
import java.util.regex.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The rail, portrait grid and landscape list share a display order, independent of autoplay. */
final class EpisodePicker {
    private static final Pattern NUMBER=Pattern.compile("^第([0-9]+(?:[.][0-9]+)?)集$");
    private final VideoPage page;
    private final MainActivity a;
    private VideoQueue queue;
    private final String update;
    private final Rail rail;
    private final TextView order;
    private Dialog dialog;
    private BaseAdapter adapter;

    static String[] title(Clip item){
        String[] lines=Clip.or(item.episode,item.title).split("  +",2);
        Matcher number=NUMBER.matcher(lines[0]);
        if(number.matches())lines[0]="第 "+number.group(1)+" 话";
        return lines;
    }
    static TextView badge(MainActivity a){
        TextView b=label(a,"",10,WHITE);pad(b,4,0,4,0);return b;
    }
    static void bindBadge(TextView badge,Clip item){
        String name=item.zone;
        badge.setVisibility(name.isEmpty()?View.GONE:View.VISIBLE);
        badge.setText(name);
        int color="预告".equals(name)?BLUE:name.contains("限免")||name.equals("免费")?0xff008e85:PINK;
        badge.setBackground(round(color,3));
    }
    EpisodePicker(VideoPage page){
        this.page=page;a=page.a;queue=page.queue;
        update=queue.catalogue==null?"共 "+queue.count()+" 集":
            Clip.or(queue.catalogue.update,"共 "+queue.catalogue.clips.size()+" 集");
        LinearLayout title=row(a);pad(title,12,0,9,0);
        title.addView(text(a,"选集",14,ink),lin(W,M));
        order=sort();title.addView(order,lin(W,M));
        View line=space(a);line.setBackgroundColor(edge);title.addView(line,lin(dp(.7f),dp(12)));
        TextView meta=text(a,update,12,muted);pad(meta,11,0,4,0);
        title.addView(meta,weight(0,M));title.addView(icon(a,"next",muted,15),lin(dp(16),M));
        click(title,this::open);title.setContentDescription("展开选集，共 "+queue.episodeCount()+" 项");
        page.info.addView(title,lin(M,dp(43)));
        rail=new Rail();page.info.addView(rail,marg(M,dp(59),0,0,0,dp(12)));
        click(order,()->reverse(null,null));
    }
    private String orderName(){return queue.reversed?"倒序 ↓↑":"正序 ↑↓";}
    private TextView sort(){
        TextView t=label(a,orderName(),12.5f,sub);pad(t,12,0,12,0);return t;
    }
    private void reverse(TextView button,ListView list){
        queue.reversed=!queue.reversed;
        order.setText(orderName());rail.center();
        if(list!=null){
            button.setText(orderName());
            adapter.notifyDataSetChanged();position(list);
        }
    }
    private void pick(int index){
        if(page.player.full)close();
        queue.chooseEpisode(page,index);
    }
    void changed(){
        // The main episodes and the trailer have separate autoplay queues but the same picker.
        queue=page.queue;
        rail.changed();
        if(adapter!=null)adapter.notifyDataSetChanged();
    }
    void close(){if(dialog!=null)dialog.dismiss();}
    void open(){
        if(!page.current()||page.queue!=queue||dialog!=null)return;
        boolean side=Panels.landscapePlayer(a);
        dialog=Panels.dialog(a,!side);
        dialog.setOnDismissListener(d->{dialog=null;adapter=null;});
        LinearLayout body=col(a);body.setBackgroundColor(paper);
        ListView list=new ListView(a);list.setDivider(null);list.setVerticalScrollBarEnabled(false);
        list.setSelector(new android.graphics.drawable.ColorDrawable(CLEAR));
        LinearLayout header=row(a);pad(header,12,0,2,0);
        header.addView(text(a,"选集（"+queue.episodeCount()+"）",15,side?WHITE:ink),weight(0,M));
        TextView sort=sort();header.addView(sort,lin(W,M));
        if(side){
            // A scrolling header leaves the whole panel for episodes when deep in a long season.
            sort.setTextColor(0xffb8b9bd);header.setMinimumHeight(dp(44));pad(header,0,0,0,0);
            list.addHeaderView(header,null,false);
            pad(list,16,0,16,16);list.setClipToPadding(false);
            list.setDivider(new android.graphics.drawable.ColorDrawable(CLEAR));list.setDividerHeight(dp(9));
            adapter=new Landscape();
        }else{
            header.addView(button(a,"close",muted,18,"关闭选集",this::close),lin(dp(43),M));
            body.addView(header,lin(M,dp(46)));divider(body,0);
            TextView desc=text(a,update,12,muted);pad(desc,12,10,12,9);
            list.addHeaderView(desc,null,false);adapter=new Pairs();
        }
        list.setAdapter(adapter);
        click(sort,()->reverse(sort,list));
        body.addView(list,weight(M,0));
        Panels.showSelection(page,dialog,body);
        position(list);
    }
    private void position(ListView list){
        boolean side=adapter instanceof Landscape;
        int row=queue.displayPosition(queue.currentEpisode())/(side?1:2);
        int stride=dp(side?53:67);
        list.post(()->{
            if(!list.isAttachedToWindow())return;
            int offset=Math.max(0,(list.getHeight()-stride)/2);
            if(row*stride<offset)list.setSelection(0);
            else list.setSelectionFromTop(row+1,offset);
        });
    }
    private final class Landscape extends BaseAdapter {
        public int getCount(){return queue.episodeCount();}
        public Clip getItem(int pos){return queue.episodeAt(queue.displayPosition(pos));}
        public long getItemId(int pos){return queue.displayPosition(pos);}
        public View getView(int pos,View old,ViewGroup parent){
            SideCard card=old==null?new SideCard():(SideCard)old;
            card.bind(queue.displayPosition(pos));return card;
        }
    }
    private final class SideCard extends FrameLayout {
        final TextView label=text(a,"",14,WHITE),tag=badge(a);
        final Glyph playing=icon(a,"nowPlaying",PINK,13);
        int index;
        SideCard(){
            super(a);setLayoutParams(new AbsListView.LayoutParams(M,dp(44)));
            LinearLayout line=row(a);pad(line,12,0,11,0);
            line.addView(playing,marg(dp(13),M,0,0,dp(4),0));line.addView(label,weight(0,M));
            addView(line,box(M,M));addView(tag,pos(W,dp(16),TOP|RIGHT,0,0));
            click(this,()->pick(index));
        }
        void bind(int n){
            index=n;Clip item=queue.episodeAt(n);
            boolean on=n==queue.currentEpisode();
            String[] parts=title(item);
            String name=parts[0].replace("第 ","第").replace(" 话","话")+(parts.length==2?" "+parts[1]:"");
            label.setText(name);label.setTextColor(on?PINK:WHITE);
            playing.setVisibility(on?VISIBLE:GONE);
            bindBadge(tag,item);label.setPadding(0,0,item.zone.isEmpty()?0:dp(25),0);
            setBackground(outline(CLEAR,4,on?PINK:0xff35363b,on?1.35f:.85f));
            setSelected(on);setContentDescription((on?"正在播放，":"")+name+" "+item.zone);
        }
    }
    private final class Card extends FrameLayout{
        final TextView number,name,tag;
        final Glyph playing;
        int index=-1;
        Card(){
            super(a);setBackground(round(back,4));cut(this,4);
            LinearLayout lines=col(a);lines.setGravity(CENTER_VERTICAL);pad(lines,12,0,9,0);
            LinearLayout head=row(a);
            playing=icon(a,"nowPlaying",PINK,13);head.addView(playing,marg(dp(13),M,0,0,dp(4),0));
            number=text(a,"",13,ink);head.addView(number,weight(0,M));
            lines.addView(head,lin(M,dp(19)));name=text(a,"",13,ink);lines.addView(name,lin(M,dp(19)));
            addView(lines,box(M,M));
            tag=badge(a);addView(tag,pos(W,dp(15),TOP|RIGHT,0,0));
            click(this,()->pick(index));
        }
        void bind(int position){
            if(position>=queue.episodeCount()){setVisibility(INVISIBLE);return;}
            setVisibility(VISIBLE);index=queue.displayPosition(position);
            Clip c=queue.episodeAt(index);boolean on=index==queue.currentEpisode();
            String[] parts=title(c);int color=on?PINK:ink;
            number.setText(parts[0]);number.setTextColor(color);name.setTextColor(color);
            name.setText(parts.length==2?parts[1]:"");name.setVisibility(parts.length==2?VISIBLE:GONE);
            playing.setVisibility(on?VISIBLE:GONE);bindBadge(tag,c);
            number.setPadding(0,0,c.zone.isEmpty()?0:dp(20),0);
            setSelected(on);setContentDescription((on?"正在播放，":"")+c.episode+(c.zone.isEmpty()?"":"，"+c.zone));
        }
    }
    private final class Pairs extends BaseAdapter {
        public int getCount(){return (queue.episodeCount()+1)/2;}
        public Clip getItem(int n){return queue.episodeAt(queue.displayPosition(n*2));}
        public long getItemId(int n){return n;}
        public View getView(int n,View old,ViewGroup parent){
            LinearLayout line=(LinearLayout)old;
            if(line==null){
                line=row(a);pad(line,12,0,12,8);
                line.addView(new Card(),weight(0,dp(59)));line.addView(space(a),lin(dp(8),1));
                line.addView(new Card(),weight(0,dp(59)));
            }
            ((Card)line.getChildAt(0)).bind(n*2);((Card)line.getChildAt(2)).bind(n*2+1);
            return line;
        }
    }

    /** Keep only a viewport of cards for long-running series. */
    private final class Rail extends HorizontalScrollView {
        private final int stride=dp(136);
        private final Card[] pool;
        private int first=-1;
        Rail(){
            super(a);setHorizontalScrollBarEnabled(false);setOverScrollMode(OVER_SCROLL_NEVER);
            FrameLayout track=new FrameLayout(a);
            track.setMinimumWidth(queue.episodeCount()*stride+dp(16));addView(track,box(W,M));
            int width=a.getResources().getDisplayMetrics().widthPixels;
            pool=new Card[Math.min(queue.episodeCount(),width/stride+4)];
            for(int i=0;i<pool.length;i++){
                pool[i]=new Card();track.addView(pool[i],box(dp(128),M));
            }
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            if(changed||first<0)center();
        }
        void changed(){
            first=-1;bindWindow();
            if(isShown()&&getWidth()>0)smoothScrollTo(selectedOffset(),0);
            else scrollTo(selectedOffset(),0);
        }
        private int selectedOffset(){
            // Leave a glimpse of the preceding card and room for the following episode.
            int inset=Math.max(dp(12),Math.min(dp(60),getWidth()-dp(140)));
            return Math.max(0,dp(12)+queue.displayPosition(queue.currentEpisode())*stride-inset);
        }
        void center(){
            first=-1;
            scrollTo(selectedOffset(),0);
            bindWindow();
        }
        @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
            super.onScrollChanged(x,y,oldX,oldY);bindWindow();
        }
        private void bindWindow(){
            int base=Math.max(0,Math.min(queue.episodeCount()-pool.length,getScrollX()/stride-1));
            if(first==base)return;
            for(int i=base;i<base+pool.length;i++){
                Card card=pool[i%pool.length];
                if(first>=0&&card.index==queue.displayPosition(i))continue;
                card.setTranslationX(dp(12)+i*stride);card.bind(i);
            }
            first=base;
        }
    }
}
