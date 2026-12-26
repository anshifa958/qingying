package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The compact list immediately below the player, backed by the actual playback queue. */
final class OfflinePlaylist extends ListView {
    private final VideoPage page;
    private final MainActivity a;
    private final VideoQueue queue;
    OfflinePlaylist(VideoPage page){
        super(page.a);this.page=page;a=page.a;queue=page.queue;
        setDivider(null);setBackgroundColor(paper);setVerticalScrollBarEnabled(false);
        setAdapter(new BaseAdapter(){
            public int getCount(){return queue==null?1:queue.count();}
            public Clip getItem(int pos){return queue==null?page.clip:queue.at(pos);}
            public long getItemId(int pos){return pos;}
            public View getView(int pos,View recycled,ViewGroup parent){
                return cell(getItem(pos),queue==null||pos==queue.index());
            }
        });
        setOnItemClickListener((parent,v,pos,id)->{
            if(!page.current())return;
            if(queue!=null&&pos!=queue.index())queue.jump(page,pos);
            else page.player.toggle();
        });
        if(queue!=null)setSelection(Math.max(0,queue.index()-1));
    }
    private View cell(Clip clip,boolean playing){
        LinearLayout root=col(a);
        LinearLayout cell=row(a);pad(cell,12,8,3,12);
        FrameLayout cover=new FrameLayout(a);cut(cover,5);
        cover.addView(Photos.make(a,clip.cover),box(M,M));
        TextView duration=label(a,time(clip.duration),11.5f,WHITE);
        duration.setBackground(round(0x88000000,3));pad(duration,4,0,4,0);
        cover.addView(duration,pos(W,dp(18),BOTTOM|END,dp(4),dp(3)));
        int width=Math.min(dp(159),Math.round(a.getResources().getDisplayMetrics().widthPixels*.36f));
        int height=Math.round(width*9f/16);
        cell.addView(cover,lin(width,height));
        LinearLayout meta=col(a);pad(meta,8,0,0,0);
        TextView title=multi(text(a,(playing?"▸  ":"")+clip.title,14.2f,playing?PINK:ink),2);
        if(playing)strong(title);
        meta.addView(title,weight(M,0));
        if(!clip.author.isEmpty()){
            LinearLayout author=row(a);
            TextView up=label(a,"UP",9,muted);up.setBackground(outline(CLEAR,3,muted,.8f));
            author.addView(up,lin(dp(16),dp(12)));
            author.addView(text(a," "+clip.author,12,muted),weight(0,M));
            meta.addView(author,lin(M,dp(18)));
        }
        LinearLayout bottom=row(a);
        bottom.addView(text(a,OfflineCache.size(a,clip),12,muted),weight(0,M));
        bottom.addView(button(a,"more",muted,16,"缓存视频操作",()->options(clip,playing)),lin(dp(32),M));
        meta.addView(bottom,lin(M,dp(21)));
        cell.addView(meta,weight(0,Math.max(height,dp(79))));
        root.addView(cell,lin(M,W));divider(root,12);
        return root;
    }
    private void options(Clip clip,boolean playing){
        String update=clip.cacheDanmaku<0?"补存弹幕":"更新弹幕";
        Panels.options(a,"离线缓存",new String[]{update,"管理缓存"},-1,i->{
            if(!page.current())return;
            if(i==1){
                OfflinePage.showAll(a);
                return;
            }
            if(OfflineCache.updating(clip)){toast(a,"正在更新弹幕");return;}
            toast(a,"正在缓存弹幕");
            OfflineCache.updateComments(a,clip,()->{
                if(playing&&page.current()){
                    page.clip.cacheDanmaku=clip.cacheDanmaku;
                    page.player.reloadOfflineDanmaku();
                }
            });
        });
    }
}
