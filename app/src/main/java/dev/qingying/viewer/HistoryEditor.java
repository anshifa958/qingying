package dev.qingying.viewer;

import android.app.AlertDialog;
import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;
import static android.view.View.*;
import static dev.qingying.viewer.Ui.*;

/** Selection belongs to this filtered view. A confirmed deletion belongs to the signed-in session. */
final class HistoryEditor {
    private final SavedPage page;
    private final MainActivity a;
    private final View toolbar,groups;
    private final LinearLayout header,footer,all;
    private final TextView delete;
    private final Glyph allMark;
    private final Map<String,Clip> rows=new LinkedHashMap<>();
    private final Map<String,Glyph> marks=new HashMap<>();
    private final Selection selection=new Selection();
    private boolean restoreSearch;
    boolean editing;

    // In "all" mode remember only exceptions. Paging and redraws never change the selection.
    static final class Selection {
        private final Set<String> keys=new HashSet<>();
        private boolean all;
        void reset(){keys.clear();all=false;}
        boolean contains(String key){return all!=keys.contains(key);}
        void toggle(String key){if(!keys.add(key))keys.remove(key);}
        boolean full(){return all&&keys.isEmpty();}
        void toggleAll(){all=!full();keys.clear();}
        boolean clearAccount(int group,int progress,String query,boolean localOnly){
            return full()&&group==0&&progress==0&&query.isEmpty()&&!localOnly;
        }
    }
    HistoryEditor(SavedPage page,View toolbar,View groups){
        this.page=page;this.toolbar=toolbar;this.groups=groups;a=page.a;
        header=col(a);
        LinearLayout bar=row(a);pad(bar,5,0,0,0);
        bar.addView(text(a,"批量管理",16,ink),weight(0,M));
        TextView done=label(a,"完成",14,PINK);click(done,this::finish);
        bar.addView(done,lin(dp(64),M));
        header.addView(bar,lin(M,ux(105)-1));divider(header,0);
        header.setVisibility(GONE);page.body.addView(header,0,lin(M,W));

        footer=col(a);divider(footer,0);
        LinearLayout actions=row(a);all=row(a);allMark=icon(a,"check",CLEAR,14);
        all.addView(allMark,marg(ux(42),ux(42),ux(23),0,ux(20),0));
        all.addView(text(a,"全选",14,ink),lin(dp(53),M));
        click(all,this::toggleAll);actions.addView(all,lin(W,M));fill(actions);
        delete=label(a,"删除",14,PINK);
        click(delete,this::deleteSelected);
        actions.addView(delete,lin(dp(84),M));footer.addView(actions,lin(M,dp(48)));
        footer.setVisibility(GONE);page.main.addView(footer,lin(M,W));
    }
    private boolean available(){
        return page.current()&&a.account.logged&&page.account.equals(page.lib.user)&&!a.history.deleting();
    }
    void settings(){
        if(!available())return;
        Dialog dialog=Panels.dialog(a,true);
        LinearLayout sheet=Panels.sheet(a);pad(sheet,16,0,16,22);
        sheet.addView(strong(text(a,"历史记录设置",14,ink)),lin(M,dp(39)));
        LinearLayout prefs=col(a);prefs.setBackground(round(surface,9));
        setting(prefs,"记录浏览历史","在轻映记录并同步观看历史",a.history.enabled(),a.history::setEnabled);
        divider(prefs,16);
        setting(prefs,"仅看本机记录","只显示在本机用轻映看过的内容",a.history.localOnly(),on->{
            a.history.localOnly(on);page.resetList();page.draw();
        });
        sheet.addView(prefs,lin(M,W));
        LinearLayout batch=row(a);batch.setBackground(round(surface,9));pad(batch,16,0,16,0);
        batch.addView(text(a,"批量管理",14,ink),weight(0,M));
        batch.addView(icon(a,"next",muted,15),lin(dp(18),M));
        click(batch,()->{dialog.dismiss();begin(null);});
        sheet.addView(batch,marg(M,dp(47),0,dp(10),0,0));
        Panels.show(dialog,sheet,M,W);
    }
    private void setting(LinearLayout prefs,String title,String note,boolean checked,java.util.function.Consumer<Boolean> change){
        LinearLayout item=row(a);pad(item,16,0,16,0);
        LinearLayout labels=col(a);labels.setGravity(Gravity.CENTER_VERTICAL);
        labels.addView(text(a,title,14,ink),lin(M,dp(21)));
        labels.addView(text(a,note,11,muted),lin(M,dp(17)));
        item.addView(labels,weight(0,M));
        Switch toggle=new Switch(a);toggle.setContentDescription(title);toggle.setChecked(checked);styleSwitch(toggle);
        toggle.setFocusable(false);toggle.setClickable(false);
        item.addView(toggle,lin(W,M));
        click(item,()->{
            if(!available())return;
            toggle.toggle();change.accept(toggle.isChecked());
        });
        prefs.addView(item,lin(M,dp(60)));
    }
    void begin(Clip first){
        if(editing||!available())return;
        if(rows.isEmpty()){toast(a,"暂无可删除的历史记录");return;}
        editing=true;restoreSearch=page.search.getVisibility()==VISIBLE;
        if(restoreSearch){keyboard(page.filter,false);page.filter.clearFocus();page.search.setVisibility(GONE);}
        toolbar.setVisibility(GONE);groups.setVisibility(GONE);
        header.setVisibility(VISIBLE);footer.setVisibility(VISIBLE);
        if(first!=null)selection.toggle(Library.historyKey(first));
        page.draw();
    }
    void reset(){
        if(!editing)return;
        editing=false;selection.reset();marks.clear();
        header.setVisibility(GONE);footer.setVisibility(GONE);
        toolbar.setVisibility(VISIBLE);groups.setVisibility(VISIBLE);
        if(restoreSearch)page.search.setVisibility(VISIBLE);
    }
    void finish(){reset();page.draw();}
    void startRows(List<Clip> items){
        rows.clear();marks.clear();
        if(items.isEmpty())reset();
        for(Clip item:items)rows.put(Library.historyKey(item),item);
    }
    View card(Clip c,String term){
        String key=Library.historyKey(c);
        Glyph mark=editing?icon(a,"check",CLEAR,14):null;
        View view=Cards.horizontal(a,c,Cards.HISTORY,term,0,null,()->confirm(Collections.singletonList(c),false),mark);
        if(editing){
            marks.put(key,mark);
            click(view,()->toggle(key));
            view.setOnLongClickListener(v->{toggle(key);return true;});
        }else view.setOnLongClickListener(v->{begin(c);return true;});
        return view;
    }
    void endRows(){
        if(!editing)return;
        marks.forEach((key,mark)->check(mark,selection.contains(key)));
        updateActions();
    }
    private void toggle(String key){
        if(!editing||!available()||!rows.containsKey(key))return;
        selection.toggle(key);
        check(marks.get(key),selection.contains(key));updateActions();
    }
    private void toggleAll(){
        if(!editing||!available())return;
        selection.toggleAll();
        endRows();
    }
    private void check(Glyph mark,boolean on){
        mark.setSelected(on);mark.setContentDescription(on?"已选中":"未选中");
        mark.tint(on?WHITE:CLEAR);
        mark.setBackground(on?round(PINK,24):outline(CLEAR,24,dark?muted:0xffb2b7be,1));
    }
    private void updateActions(){
        check(allMark,selection.full());
        boolean pending=a.history.deleting();all.setEnabled(!pending);
        int count=0;for(String key:rows.keySet())if(selection.contains(key))count++;
        boolean more=selection.all&&!a.history.localOnly()&&a.history.incomplete();
        delete.setEnabled(!pending&&(count>0||more));delete.setAlpha(delete.isEnabled()?1f:.45f);
        delete.setText(pending?"删除中…":"删除");
        delete.setContentDescription(pending?"删除中":more?"删除跨页选中的历史记录":"删除已选的 "+count+" 条历史记录");
    }
    private void deleteSelected(){
        if(!editing||!available())return;
        boolean localOnly=a.history.localOnly();
        if(selection.clearAccount(page.group,page.progressMode,page.query(),localOnly)){
            confirm(new ArrayList<>(rows.values()),true);return;
        }
        if(!selection.all||localOnly||!a.history.incomplete()){confirmSelection();return;}
        // Resolve all matching rows before confirmation. A filter or exception always requires explicit ids.
        AlertDialog progress=new AlertDialog.Builder(a).setTitle("正在查找全部匹配记录…")
            .setMessage("正在核对其他页的历史记录，完成后会显示删除条数。")
            .setNegativeButton("取消",(d,w)->d.cancel()).show();
        java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean(true);
        progress.setOnDismissListener(d->running.set(false));
        a.history.readRemaining(running::get,success->{
            if(!progress.isShowing())return;
            progress.dismiss();
            if(!editing||!available())return;
            if(success)confirmSelection();
            else toast(a,"未能获取全部历史记录，本次未删除，请重试");
        });
    }
    private void confirmSelection(){
        List<Clip> items=new ArrayList<>();
        rows.forEach((key,clip)->{if(selection.contains(key))items.add(clip);});
        if(items.isEmpty()){toast(a,"未选中记录");return;}
        confirm(items,false);
    }
    private void confirm(List<Clip> items,boolean clearAccount){
        if(items.isEmpty()||!available())return;
        Session actor=Session.active;
        String title=clearAccount?"删除全部历史记录？":editing?"删除选中的 "+items.size()+" 条历史记录？":"删除这条历史记录？";
        String message=clearAccount?"将删除当前账号和本机的全部历史记录，包括尚未加载的记录。删除后无法恢复。"
            :"将同步删除当前账号和本机的观看记录，删除后无法恢复。";
        new AlertDialog.Builder(a).setTitle(title).setMessage(message)
            .setNegativeButton("取消",null)
            .setPositiveButton(clearAccount?"全部删除":"删除",(dialog,which)->{
                if(!available()||actor==null||actor!=Session.active)return;
                if(clearAccount){
                    if(!editing||!selection.clearAccount(page.group,page.progressMode,page.query(),a.history.localOnly()))return;
                    a.history.clearAll(success->{
                        if(!page.current()||actor!=Session.active)return;
                        if(success)reset();
                        toast(a,success?"已删除全部历史记录":"删除失败，记录已保留，请重试");
                    });
                    return;
                }
                a.history.delete(items,count->{
                    if(!page.current()||actor!=Session.active)return;
                    if(count==items.size()){
                        reset();toast(a,"已删除 "+count+" 条历史记录");
                    }else if(count==0)toast(a,"删除失败，记录已保留，请重试");
                    else toast(a,"已删除 "+count+" 条，剩余 "+(items.size()-count)+" 条请重试");
                });
            }).show();
    }
}
