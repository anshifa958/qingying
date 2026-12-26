package dev.qingying.viewer;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import static dev.qingying.viewer.Ui.*;

/** Download quality is deliberately independent of the playback preference. */
final class CachePanel {
    private final VideoPage page;
    private final MainActivity a;
    private final Session actor=Session.active;
    private final Dialog dialog;
    private final TextView quality,all,submit,storage,badge,summary;
    private final CacheSelection choice;
    private final List<Clip> parts;
    private final ListView list;
    private final Runnable refresh=this::refresh;
    private final Runnable progress=this::progress;
    private final boolean multiple,series;
    private Future<?> pending,scan;
    private OfflineCache.Contents contents;
    private int revision;
    private int chosen;
    private Streams available;
    private final class Entry extends LinearLayout{
        final Glyph status;
        final LinearLayout cell;
        final TextView title,detail,tag;
        Entry(){
            super(a);pad(this,12,4,12,4);
            FrameLayout frame=new FrameLayout(a);
            cell=row(a);pad(cell,10,8,10,8);cell.setMinimumHeight(dp(44));
            LinearLayout name=col(a);
            title=multi(text(a,"",13.5f,ink),2);name.addView(title,lin(M,W));
            detail=text(a,"",11.5f,sub);name.addView(detail,lin(M,dp(20)));
            cell.addView(name,weight(0,W));
            frame.addView(cell,box(M,W));
            tag=EpisodePicker.badge(a);frame.addView(tag,pos(W,dp(15),Gravity.TOP|Gravity.RIGHT,0,0));
            status=icon(a,"check",WHITE,11);
            frame.addView(status,pos(dp(15),dp(15),Gravity.BOTTOM|Gravity.RIGHT,0,0));
            addView(frame,lin(M,W));
        }
        void bind(int i){
            Clip c=parts.get(i);
            boolean on=choice.picked.get(i),enabled=choice.eligible.get(i);
            String name=series?OfflineCatalog.episode(c):c.title;
            OfflineCache.Task task=OfflineCache.task(c);
            Integer saved=contents==null?null:contents.qualities.get(OfflineCache.key(c));
            String state=saved!=null?"已缓存"+(saved>0?" · "+Quality.badge(saved):"")
                    :task!=null?task.status():c.noDownload?"暂不支持缓存":"";
            if(state.isEmpty()&&multiple&&i==choice.current)state="当前播放";
            status.setVisibility(on||saved!=null||task!=null?VISIBLE:GONE);
            status.style(task!=null?"downloadArrow":"check",WHITE);
            status.setBackground(round(saved!=null?0xff59c681:on?PINK:0xffabaeb4,8));
            title.setText(name);title.setTextColor(c.noDownload?muted:on?PINK:ink);
            title.setPadding(0,0,series&&!c.zone.isEmpty()?dp(26):dp(9),0);
            detail.setText(state);detail.setVisibility(state.isEmpty()||saved!=null&&multiple?GONE:VISIBLE);
            detail.setTextColor(enabled&&i==choice.current?PINK:sub);
            if(series)EpisodePicker.bindBadge(tag,c);else tag.setVisibility(GONE);
            cell.setBackground(outline(paper,3,on?PINK:dark?edge:0xffd0d1d4,.8f));
            setSelected(on);
            setContentDescription(name+" "+(on?"已选 ":"")+state);
        }
    }
    private final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return parts.size();}
        public Clip getItem(int position){return parts.get(position);}
        public long getItemId(int position){return position;}
        public View getView(int position,View old,ViewGroup parent){
            Entry line=old==null?new Entry():(Entry)old;
            line.bind(position);return line;
        }
    };
    CachePanel(VideoPage page){
        this.page=page;a=page.a;
        choice=new CacheSelection(page.clip,page.queue);parts=choice.items;
        multiple=parts.size()>1;series=page.clip.episodeId>0;
        boolean side=Panels.landscapePlayer(a);
        dialog=Panels.dialog(a,!side);
        LinearLayout body=col(a);body.setBackgroundColor(paper);
        LinearLayout head=row(a);pad(head,13,0,3,0);
        head.addView(strong(text(a,"离线缓存",16,ink)),lin(W,M));
        summary=text(a,"",12,muted);pad(summary,9,0,0,0);
        head.addView(summary,weight(0,M));
        head.addView(button(a,"close",muted,18,"关闭缓存",dialog::dismiss),lin(dp(42),M));
        body.addView(head,lin(M,dp(45)));divider(body,0);
        LinearLayout settings=row(a);pad(settings,13,0,13,0);
        quality=multi(text(a,"",13.5f,ink),2);settings.addView(quality,weight(0,M));
        all=label(a,"全选",14,sub);
        click(all,()->{choice.toggleAll();buttons();adapter.notifyDataSetChanged();});
        if(multiple)settings.addView(all,lin(dp(65),M));
        body.addView(settings,lin(M,dp(47)));
        list=new ListView(a);list.setDivider(null);list.setSelector(new ColorDrawable(CLEAR));list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,pos,id)->{
            if(!valid()||contents==null)return;
            if(!choice.eligible.get(pos)){
                if(!parts.get(pos).noDownload)viewDownloads();return;
            }
            choice.toggle(pos);buttons();adapter.notifyDataSetChanged();
        });
        body.addView(list,weight(M,0));divider(body,0);
        LinearLayout footer=row(a);
        submit=label(a,"缓存所选",15,muted);
        click(submit,this::submit);
        footer.addView(submit,weight(0,M));
        View split=space(a);split.setBackgroundColor(edge);footer.addView(split,lin(dp(1),dp(20)));
        LinearLayout view=row(a);view.setGravity(Gravity.CENTER);
        view.addView(label(a,"查看缓存",15,ink),lin(W,M));
        badge=label(a,"",10.5f,WHITE);pad(badge,4,0,4,0);badge.setMinWidth(dp(16));
        badge.setBackground(round(0xffff5252,9));badge.setVisibility(View.GONE);
        view.addView(badge,marg(W,dp(16),dp(5),0,0,0));
        click(view,this::viewDownloads);footer.addView(view,weight(0,M));
        body.addView(footer,lin(M,dp(45)));
        storage=label(a,"",11,sub);storage.setBackgroundColor(pale);body.addView(storage,lin(M,dp(26)));
        dialog.setOnDismissListener(d->{
            if(pending!=null)pending.cancel(true);
            if(scan!=null)scan.cancel(true);
            available=null;
            OfflineCache.unwatch(refresh);
            OfflineCache.unwatchProgress(progress);
        });
        if(side)Panels.side(a,dialog,body,true);
        else Panels.show(dialog,body,M,multiple?page.sheetHeight():Math.min(page.sheetHeight(),dp(366)));
        dialog.getWindow().setDimAmount(0);
        list.post(()->list.setSelectionFromTop(choice.current,Math.max(0,(list.getHeight()-dp(60))/2)));
        buttons();OfflineCache.watch(refresh);OfflineCache.watchProgress(progress);refresh();
    }
    private void submit(){
        if(!valid()||!choice.canSubmit(chosen))return;
        List<Clip> selected=choice.selected();
        int id=chosen;
        if(selected.size()==1){OfflineCache.add(a,selected,id);return;}
        Interactions.confirm(page,"按 "+available.label(id,false)+" 缓存选中的 "+selected.size()+" 集？","开始缓存",
            ()->{if(valid())OfflineCache.add(a,selected,id);});
    }
    private void buttons(){
        all.setText(choice.all()?"取消全选":"全选");all.setEnabled(!choice.eligible.isEmpty());
        all.setTextColor(choice.eligible.isEmpty()?muted:choice.all()?PINK:sub);
        if(multiple){
            int count=choice.picked.cardinality();
            summary.setText((series?"正片 ":"分集 ")+parts.size()+(count>0?" · 已选 "+count:""));
        }
        boolean enabled=choice.canSubmit(chosen);
        submit.setEnabled(enabled);submit.setTextColor(enabled?PINK:muted);
    }
    private boolean valid(){return dialog.isShowing()&&page.current()&&Session.active==actor;}
    void close(){dialog.dismiss();}
    private void viewDownloads(){
        if(!valid())return;
        close();if(page.player.full)page.player.fullscreen(false);
        OfflinePage.showAll(a);
    }
    private void refresh(){
        if(!valid())return;
        if(scan!=null)scan.cancel(true);
        int token=++revision;
        scan=page.request(()->new OfflineCache.Contents(a),snapshot->{
            if(!valid()||token!=revision)return;
            contents=snapshot;
            choice.update(c->OfflineCache.task(c)==null&&!snapshot.qualities.containsKey(OfflineCache.key(c)));
            int total=snapshot.qualities.size()+OfflineCache.tasks().size();
            badge.setVisibility(total>0?View.VISIBLE:View.GONE);badge.setText(total>99?"99+":String.valueOf(total));
            progress();buttons();
            if(available==null&&pending==null){
                if(choice.eligible.isEmpty())quality.setText("暂无可添加的分集");else load();
            }
        },why->{if(valid()&&token==revision){quality.setText("点按重新加载缓存");click(quality,this::refresh);}});
    }
    private void progress(){
        adapter.notifyDataSetChanged();
        long used=contents==null?0:contents.bytes;
        for(OfflineCache.Task t:OfflineCache.tasks())used+=t.bytes();
        storage.setText("已使用 "+Formatter.formatShortFileSize(a,used)+"，可用空间 "
                +Formatter.formatShortFileSize(a,OfflineCache.directory(a).getParentFile().getUsableSpace()));
    }
    private void load(){
        quality.setText("正在获取可缓存画质…");quality.setEnabled(false);
        int at=choice.picked.nextSetBit(0);
        if(at<0)at=choice.eligible.get(choice.current)?choice.current:choice.eligible.nextSetBit(0);
        if(at<0){quality.setText("暂无可添加的分集");return;}
        Clip clip=parts.get(at);
        pending=page.request(()->Streams.cache(clip,Quality.BEST),streams->{
            if(!valid())return;
            available=streams;
            List<Integer> ids=new ArrayList<>(streams.videos.keySet());
            int target=page.player.selected>0?page.player.selected:Streams.setting(page.lib,Streams.VIDEO);
            int initial=Quality.floor(target,ids);
            choose(initial>0?initial:Quality.lowest(ids));
            String[] titles=new String[ids.size()];
            for(int i=0;i<titles.length;i++)titles[i]=streams.label(ids.get(i),false);
            quality.setEnabled(true);click(quality,()->{
                if(valid())Panels.options(a,"缓存画质",titles,ids.indexOf(chosen),n->{if(valid())choose(ids.get(n));});
            });
        },why->{
            if(!valid())return;
            quality.setText(why+"，点按重试");quality.setEnabled(true);click(quality,this::load);
        });
    }
    private void choose(int id){
        chosen=id;quality.setText("当前画质  "+available.label(id,false)+"  ﹀");buttons();
    }
}
