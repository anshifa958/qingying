package dev.qingying.viewer;

import android.content.res.ColorStateList;
import android.text.*;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** One overview, with separate screens for the pending queue and each season's local episodes. */
final class OfflinePage extends Page {
    private static final long QUEUE=-1;
    private final long folder;
    private final ListView list;
    private final LinearLayout normal,actions;
    private final EditText search;
    private final TextView selectAll,update,delete,storage;
    private final TextView manage;
    private final Runnable refresh=this::draw,progress=this::progress;
    private final Set<String> selected=new HashSet<>();
    private final Set<OfflineCache.Task> selectedJobs=new HashSet<>();
    private final List<OfflineCatalog.Group> visible=new ArrayList<>();
    private final List<Clip> files=new ArrayList<>();
    private List<OfflineCatalog.Group> groups=Collections.emptyList();
    private List<OfflineCache.Task> tasks=Collections.emptyList();
    private boolean editing,searching,loaded;
    private long stored,free,lastSpaceCheck;
    private int generation;
    private final int thumbWidth,thumbHeight;
    static void showAll(MainActivity a){
        if(a.current() instanceof VideoPage v&&v.clip.offlineVideo()&&a.pages.size()>1
                &&a.pages.get(a.pages.size()-2) instanceof OfflinePage)a.pop();
        if(a.current() instanceof OfflinePage p&&p.folder!=0&&a.pages.size()>1
                &&a.pages.get(a.pages.size()-2) instanceof OfflinePage)a.pop();
        if(a.current() instanceof OfflinePage p&&p.folder==0){
            if(p.searching)p.search(false);
            if(p.editing)p.edit(false);
            p.list.setSelection(0);
        }else a.push(new OfflinePage(a));
    }
    OfflinePage(MainActivity a){this(a,0,"离线缓存");}
    private OfflinePage(MainActivity a,long folder,String title){
        super(a);this.folder=folder;
        thumbWidth=Math.min(dp(128),Math.round(a.getResources().getDisplayMetrics().widthPixels*.34f));
        thumbHeight=Math.round(thumbWidth*9f/16);
        LinearLayout root=col(a);root.setBackgroundColor(pale);addView(root,box(M,M));
        LinearLayout bar=row(a);bar.setBackgroundColor(paper);
        bar.addView(button(a,"back",sub,23,"返回",()->{if(!back())a.pop();}),lin(dp(54),M));
        normal=row(a);normal.addView(text(a,title,16,ink),weight(0,M));
        if(folder!=QUEUE)normal.addView(button(a,"search",sub,22,"搜索缓存",()->search(true)),lin(dp(48),M));
        if(folder==0)normal.addView(button(a,"settings",sub,22,"离线设置",()->a.push(new SettingsPage(a,"离线设置"))),lin(dp(48),M));
        manage=label(a,"编辑",14.5f,sub);click(manage,()->edit(!editing));normal.addView(manage,lin(dp(53),M));
        bar.addView(normal,weight(0,M));
        search=new EditText(a);search.setSingleLine(true);search.setHint("搜索已缓存视频");
        search.setTextSize(15);search.setTextColor(ink);search.setHintTextColor(muted);
        search.setBackground(round(pale,18));pad(search,13,0,10,0);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,action,event)->{keyboard(search,false);return true;});
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){filter();list.setSelection(0);}
        });
        LinearLayout.LayoutParams searchParams=weight(0,dp(36));searchParams.rightMargin=dp(14);
        bar.addView(search,searchParams);search.setVisibility(GONE);
        root.addView(bar,lin(M,dp(56)));divider(root,0);
        list=new ListView(a);list.setDivider(null);list.setVerticalScrollBarEnabled(false);
        list.setAdapter(adapter);root.addView(list,weight(M,0));
        divider(root,0);
        storage=label(a,"",12,muted);root.addView(storage,lin(M,dp(30)));
        actions=row(a);actions.setBackgroundColor(paper);
        selectAll=label(a,"全选",15,sub);
        click(selectAll,()->{
            if(allSelected()){selected.clear();selectedJobs.clear();}
            else{
                for(Clip c:files)selected.add(c.uri);
                if(folder<=0)selectedJobs.addAll(tasks);
            }
            controls();
        });
        actions.addView(selectAll,weight(0,M));
        update=label(a,"更新弹幕",14.5f,accentText);click(update,this::updateSelected);
        actions.addView(update,weight(0,M));
        delete=label(a,"删除",15,PINK);click(delete,this::deleteSelected);
        actions.addView(delete,weight(0,M));root.addView(actions,lin(M,dp(52)));
        controls();
    }
    @Override boolean back(){
        if(searching){search(false);return true;}
        if(editing){edit(false);return true;}
        return false;
    }
    private void search(boolean on){
        if(editing)edit(false);
        searching=on;normal.setVisibility(on?GONE:VISIBLE);search.setVisibility(on?VISIBLE:GONE);
        if(search.length()!=0)search.setText("");else filter();
        keyboard(search,on);
    }
    private void edit(boolean on){
        editing=on;selected.clear();selectedJobs.clear();controls();
    }
    private boolean allSelected(){
        return selected.size()==files.size()&&(folder>0||selectedJobs.size()==tasks.size());
    }
    private void updateSelected(){
        List<Clip> picked=OfflineCatalog.selectedFiles(files,selected,true);
        if(picked.isEmpty())return;
        edit(false);
        OfflineCache.updateComments(a,picked,()->{});
    }
    private void deleteSelected(){
        List<Clip> picked=OfflineCatalog.selectedFiles(files,selected,false);
        List<OfflineCache.Task> pending=new ArrayList<>(selectedJobs);
        if(picked.isEmpty()&&pending.isEmpty())return;
        StringJoiner message=new StringJoiner("，并","确定要","？");
        if(!pending.isEmpty())message.add("取消 "+pending.size()+" 个缓存任务并删除已下载的部分");
        if(!picked.isEmpty())message.add("删除 "+picked.size()+" 个已缓存视频和对应弹幕");
        Interactions.confirm(this,message.toString(),"删除",()->{
            edit(false);
            if(!pending.isEmpty())OfflineCache.cancelTasks(pending);
            if(!picked.isEmpty())OfflineCache.remove(a,picked);
        });
    }
    private void controls(){
        boolean available=!groups.isEmpty()||folder<=0&&!tasks.isEmpty();
        manage.setEnabled(available);manage.setText(editing?"完成":"编辑");
        manage.setTextColor(!available?muted:editing?PINK:sub);
        actions.setVisibility(editing?VISIBLE:GONE);storage.setVisibility(editing?GONE:VISIBLE);
        selectAll.setText(allSelected()?"取消全选":"全选");
        int eligible=selected.isEmpty()?0:OfflineCatalog.selectedFiles(files,selected,true).size();
        update.setVisibility(folder==QUEUE||files.isEmpty()?GONE:VISIBLE);
        update.setEnabled(eligible>0);update.setTextColor(eligible>0?accentText:muted);
        update.setText(eligible==0?"更新弹幕":"更新弹幕 ("+eligible+")");
        int total=selected.size()+selectedJobs.size();
        delete.setEnabled(total>0);delete.setTextColor(total==0?muted:PINK);
        delete.setText("删除 ("+total+")");adapter.notifyDataSetChanged();
    }
    private void start(int index){
        VideoQueue queue=new VideoQueue(lib.user,files,0,1,false);
        if(queue.select(index))a.openQueue(queue,false);
    }
    @Override void onForeground(){OfflineCache.watch(refresh);OfflineCache.watchProgress(progress);draw();}
    @Override void onBackground(){generation++;OfflineCache.unwatch(refresh);OfflineCache.unwatchProgress(progress);}
    @Override void close(){onBackground();super.close();}
    @Override void accountChanged(){if(current())draw();}
    private void draw(){
        tasks=OfflineCache.tasks();lastSpaceCheck=0;
        int token=++generation;
        if(folder==QUEUE&&tasks.isEmpty()){post(()->{if(current()&&token==generation)a.pop();});return;}
        selectedJobs.retainAll(tasks);controls();
        request(()->{
            List<Clip> all=OfflineCache.list(a);
            List<OfflineCatalog.Group> result=OfflineCatalog.groups(all,folder);
            for(OfflineCatalog.Group group:result)for(Clip file:group.items)group.bytes+=OfflineCache.bytes(a,file);
            return result;
        },result->{
            if(!current()||token!=generation)return;
            loaded=true;groups=folder==QUEUE?Collections.emptyList():result;
            stored=0;for(OfflineCatalog.Group g:result)stored+=g.bytes;
            if(folder>0&&groups.isEmpty()){a.pop();return;}
            if(groups.isEmpty()&&tasks.isEmpty()){editing=false;selected.clear();selectedJobs.clear();}
            filter();spaceLabel();
        },error->{if(current()&&token==generation)toast(a,error);});
    }
    private void filter(){
        String term=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        visible.clear();files.clear();
        for(OfflineCatalog.Group group:groups)if(group.matches(term)){
            visible.add(group);files.addAll(group.items);
        }
        if(!selected.isEmpty()){
            Set<String> available=new HashSet<>();
            for(Clip c:files)available.add(c.uri);
            selected.retainAll(available);
        }
        controls();
    }
    private String size(long bytes){return Formatter.formatShortFileSize(a,bytes);}
    private void spaceLabel(){
        long now=android.os.SystemClock.elapsedRealtime();
        if(lastSpaceCheck==0||now-lastSpaceCheck>=1500){
            free=OfflineCache.directory(a).getParentFile().getUsableSpace();lastSpaceCheck=now;
        }
        long bytes=stored;
        if(folder<=0)for(OfflineCache.Task t:tasks)bytes+=t.bytes();
        storage.setText((folder>0?"本剧已用 ":"已用 ")+size(bytes)+" / 剩余 "+size(free));
    }
    private void progress(){
        for(int i=0;i<list.getChildCount();i++){
            View child=list.getChildAt(i);
            if(child instanceof JobRow job)job.status();
            else if(child instanceof Preview preview)preview.status();
        }
        spaceLabel();
    }
    private void queue(){if(current()&&!tasks.isEmpty())a.push(new OfflinePage(a,QUEUE,"正在缓存"));}
    private boolean showQueue(){return folder==0&&!tasks.isEmpty()&&!searching;}
    private LinearLayout header(String s){
        LinearLayout head=row(a);pad(head,12,0,12,0);head.addView(text(a,s,16,ink),weight(0,dp(44)));return head;
    }
    private View queueHeader(){
        LinearLayout head=header(folder==QUEUE?"待完成  "+tasks.size():"正在缓存");
        if(editing)return head;
        if(folder==0){
            head.addView(icon(a,"next",muted,14),lin(dp(16),M));click(head,this::queue);
        }else if(tasks.size()>1){
            boolean pause=tasks.stream().anyMatch(t->t.user.equals(lib.user)&&!t.paused()&&!t.failed()&&!t.stopping());
            TextView all=label(a,pause?"全部暂停":"全部继续",14,PINK);
            click(all,()->OfflineCache.pauseAll(pause));head.addView(all,lin(dp(72),M));
        }
        return head;
    }
    private View completedHeader(){
        LinearLayout bar=header(folder==0?"已缓存视频":"已缓存  "+files.size()+" 集");
        if(!editing&&files.size()>1){
            TextView all=label(a,"播放全部",13.5f,sub);click(all,()->start(0));bar.addView(all,lin(dp(64),M));
        }
        return bar;
    }
    private ProgressBar meter(){
        ProgressBar p=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        p.setProgressTintList(ColorStateList.valueOf(PINK));p.setProgressBackgroundTintList(ColorStateList.valueOf(edge));
        p.setMax(1000);return p;
    }
    private final class Preview extends LinearLayout{
        final TextView name,episode,speed,amount,badge;
        final ImageView image;
        final ProgressBar bar;
        OfflineCache.Task task;
        Preview(){
            super(a);setGravity(CENTER_VERTICAL);pad(this,12,1,12,14);
            FrameLayout stack=new FrameLayout(a);
            View shadow=space(a);shadow.setBackground(round(0x25000000,4));
            stack.addView(shadow,xy(thumbWidth-dp(20),dp(13),dp(10),0));
            View shadow2=space(a);shadow2.setBackground(round(0x44000000,4));
            stack.addView(shadow2,xy(thumbWidth-dp(10),dp(13),dp(5),dp(2)));
            FrameLayout thumb=new FrameLayout(a);cut(thumb,4);
            image=Photos.make(a,"");thumb.addView(image,box(M,M));
            if(android.os.Build.VERSION.SDK_INT>=31)image.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(6),dp(6),android.graphics.Shader.TileMode.CLAMP));
            badge=label(a,"",14,WHITE);badge.setBackgroundColor(0x7a000000);thumb.addView(badge,box(M,M));
            stack.addView(thumb,xy(thumbWidth,thumbHeight,0,dp(5)));
            addView(stack,lin(thumbWidth,thumbHeight+dp(5)));
            LinearLayout body=col(a);pad(body,10,0,0,0);
            name=text(a,"",14,ink);episode=text(a,"",14,ink);
            body.addView(name,lin(M,dp(20)));body.addView(episode,lin(M,dp(19)));
            fill(body);LinearLayout stat=row(a);
            speed=text(a,"",12,muted);amount=text(a,"",12,muted);
            stat.addView(speed,weight(0,M));stat.addView(amount,lin(W,M));
            body.addView(stat,lin(M,dp(21)));
            bar=meter();body.addView(bar,marg(M,dp(4),0,dp(3),0,0));
            addView(body,weight(0,Math.max(dp(72),thumbHeight+dp(5))));
            click(this,OfflinePage.this::queue);
        }
        void bind(){
            task=OfflineCache.lead();
            if(task==null)return;
            Clip c=task.clip;name.setText(OfflineCatalog.show(c));episode.setText(OfflineCatalog.episode(c));
            badge.setText(tasks.size()+"个内容");Photos.bind(image,c.cover);status();
        }
        void status(){
            if(task==null)return;
            String percent=task.percent();
            speed.setText(task.state()+(percent.isEmpty()?"":" · "+percent));
            amount.setText(size(task.bytes()));
            bar.setProgress(Math.max(0,task.fraction()));
        }
    }
    private final class JobRow extends LinearLayout{
        final CheckBox check;
        final TextView title,detail,action,cancel;
        final ProgressBar bar;
        OfflineCache.Task task;
        JobRow(){
            super(a);setGravity(CENTER_VERTICAL);pad(this,14,10,9,10);
            check=new CheckBox(a);check.setButtonTintList(checkedTint());check.setClickable(false);check.setFocusable(false);
            addView(check,lin(dp(34),dp(40)));
            click(this,()->{
                if(!editing)return;
                if(!selectedJobs.add(task))selectedJobs.remove(task);
                controls();
            });
            setOnLongClickListener(v->{if(!editing)edit(true);selectedJobs.add(task);controls();return true;});
            LinearLayout labels=col(a);
            title=multi(text(a,"",14,ink),2);labels.addView(title,lin(M,W));
            detail=multi(text(a,"",12,sub),2);labels.addView(detail,lin(M,W));
            bar=meter();labels.addView(bar,marg(M,dp(5),0,dp(4),dp(6),0));
            addView(labels,weight(0,W));
            action=label(a,"",14,PINK);addView(action,lin(dp(48),dp(42)));
            click(action,()->{if(task.paused()||task.failed())task.resume();else task.pause();});
            cancel=label(a,"取消",14,sub);addView(cancel,lin(dp(48),dp(42)));
            click(cancel,()->{
                OfflineCache.Task picked=task;
                Interactions.confirm(OfflinePage.this,"取消缓存「"+picked.clip.title+"」并删除已下载的部分？","删除任务",picked::cancel);
            });
        }
        void bind(OfflineCache.Task item){
            task=item;title.setText(task.clip.title);detail.setTextColor(task.failed()?PINK:sub);status();
            check.setVisibility(editing?VISIBLE:GONE);check.setChecked(selectedJobs.contains(item));
            action.setVisibility(editing?GONE:VISIBLE);cancel.setVisibility(editing?GONE:VISIBLE);
            action.setText(task.failed()?"重试":task.paused()?"继续":"暂停");
            action.setEnabled(!task.stopping());cancel.setEnabled(!task.stopping());
        }
        void status(){
            detail.setText(Quality.badge(task.quality)+" · "+task.status());
            int percent=task.fraction();
            bar.setVisibility(percent<0?GONE:VISIBLE);bar.setProgress(Math.max(0,percent));
        }
    }
    private final class CachedRow extends LinearLayout {
        final CheckBox check;
        final ImageView image;
        final LinearLayout count;
        final TextView name,tag,quantity,detail,amount;
        final Glyph more;
        OfflineCatalog.Group group;
        Clip file;
        CachedRow(){
            super(a);setGravity(CENTER_VERTICAL);pad(this,12,7,12,7);
            check=new CheckBox(a);check.setButtonTintList(checkedTint());check.setClickable(false);check.setFocusable(false);
            addView(check,lin(dp(32),dp(40)));
            FrameLayout cover=new FrameLayout(a);cut(cover,4);
            image=Photos.make(a,"");cover.addView(image,box(M,M));
            tag=label(a,"",10.5f,WHITE);tag.setBackground(round(PINK,3));pad(tag,4,0,4,0);
            cover.addView(tag,pos(W,dp(15),TOP|RIGHT,dp(3),dp(3)));
            count=row(a);count.setBackground(round(0x95000000,3));pad(count,4,0,4,0);
            count.addView(icon(a,"video",WHITE,12),lin(dp(13),dp(14)));
            quantity=text(a,"",11.5f,WHITE);count.addView(quantity,lin(W,M));
            cover.addView(count,pos(W,dp(17),BOTTOM|RIGHT,dp(4),dp(4)));
            addView(cover,lin(thumbWidth,thumbHeight));
            LinearLayout body=col(a);pad(body,10,0,0,0);
            name=multi(text(a,"",14,ink),2);body.addView(name,lin(M,W));
            body.addView(space(a),weight(1,0));
            detail=text(a,"",11.5f,muted);body.addView(detail,lin(M,dp(19)));
            amount=text(a,"",12,muted);body.addView(amount,lin(M,dp(18)));
            addView(body,weight(0,Math.max(dp(76),thumbHeight)));
            more=button(a,"more",sub,17,"管理缓存视频",this::options);addView(more,lin(dp(30),dp(52)));
            click(this,()->{
                if(editing){toggle();return;}
                if(group.season>0)a.push(new OfflinePage(a,group.season,group.name));
                else start(files.indexOf(file));
            });
            setOnLongClickListener(v->{
                if(searching)return false;
                if(!editing)edit(true);
                toggle();return true;
            });
        }
        private void toggle(){
            boolean remove=group.items.stream().allMatch(c->selected.contains(c.uri));
            for(Clip c:group.items)if(remove)selected.remove(c.uri);else selected.add(c.uri);
            controls();
        }
        void bind(OfflineCatalog.Group group){
            this.group=group;file=group.items.get(0);
            check.setVisibility(editing?VISIBLE:GONE);check.setChecked(editing&&group.items.stream().allMatch(c->selected.contains(c.uri)));
            boolean show=group.season>0;
            more.setVisibility(show||editing?GONE:VISIBLE);
            Photos.bind(image,Clip.or(file.cover,show?file.avatar:""));
            count.setVisibility(show?VISIBLE:GONE);quantity.setText("  "+group.items.size());
            tag.setVisibility(show?VISIBLE:GONE);tag.setText(Clip.or(file.badge,"剧集"));
            name.setText(show?group.name:folder>0?OfflineCatalog.episode(file):file.title);
            String size=size(group.bytes);
            if(show){
                int pending=0;
                for(Clip c:group.items)if(OfflineCache.updating(c))pending++;
                detail.setVisibility(pending==0?GONE:VISIBLE);
                if(pending>0)detail.setText("正在更新弹幕 · 剩余 "+pending+" 集");
                amount.setText(size);return;
            }
            detail.setVisibility(VISIBLE);
            int at=lib.localProgress(file.uri);
            String notes=OfflineCache.updating(file)?"正在更新弹幕":file.cacheDanmaku<0?"弹幕未缓存":"弹幕 "+file.cacheDanmaku+" 条";
            detail.setText(notes+(at>0?" · 看到 "+time(at):""));
            String meta=file.cacheQuality>0?Quality.badge(file.cacheQuality):"本机视频";
            amount.setText(meta+(file.duration>0?" · "+time(file.duration):"")+" · "+size);
        }
        private void options(){
            Clip selectedFile=file;
            Panels.options(a,"离线缓存",new String[]{selectedFile.cacheDanmaku<0?"补存弹幕":"更新弹幕","删除缓存"},-1,i->{
                if(!current())return;
                if(i==0)OfflineCache.updateComments(a,selectedFile,()->{});
                else Interactions.confirm(OfflinePage.this,"删除「"+selectedFile.title+"」的缓存和弹幕？","删除",
                    ()->OfflineCache.remove(a,Collections.singletonList(selectedFile)));
            });
        }
    }
    private final BaseAdapter adapter=new BaseAdapter(){
        private static final int HEADER=0,PREVIEW=1,JOB=2,FILE=3;
        private int start(){return !showQueue()?0:editing?tasks.size()+1:2;}
        public int getCount(){
            if(folder==QUEUE)return tasks.size()+1;
            return Math.max(1,start()+(visible.isEmpty()?0:visible.size()+1));
        }
        public Object getItem(int n){return n;}
        public long getItemId(int n){return n;}
        public int getViewTypeCount(){return 4;}
        public int getItemViewType(int n){
            if(folder==QUEUE)return n==0?HEADER:JOB;
            if(n<start())return n==0?HEADER:editing?JOB:PREVIEW;
            return n==start()?HEADER:FILE;
        }
        public View getView(int n,View old,ViewGroup parent){
            switch(getItemViewType(n)){
                case JOB:
                    JobRow row=old==null?new JobRow():(JobRow)old;
                    row.bind(tasks.get(n-1));return row;
                case PREVIEW:
                    Preview preview=old==null?new Preview():(Preview)old;
                    preview.bind();return preview;
                case FILE:
                    CachedRow cached=old==null?new CachedRow():(CachedRow)old;
                    cached.bind(visible.get(n-start()-1));return cached;
                default:
                    if(folder==QUEUE||n<start())return queueHeader();
                    if(!visible.isEmpty())return completedHeader();
                    if(!loaded)return space(a);
                    View empty=state(a,search.length()>0?"没有匹配的缓存":"还没有缓存视频\n在视频播放菜单的画质下方点“缓存”",null,null);
                    empty.setMinimumHeight(dp(396));return empty;
            }
        }
    };
}
