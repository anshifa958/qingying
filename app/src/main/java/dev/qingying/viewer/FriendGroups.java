package dev.qingying.viewer;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.graphics.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static dev.qingying.viewer.FriendApi.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

/** Group filters, an editable drop-down and per-person membership sheets. */
final class FriendGroups {
    private final FriendsPage page;
    private final MainActivity a;
    final List<Group> all=new ArrayList<>();
    private FrameLayout overlay;
    private List<Group> draft;
    private String error="";
    private Dialog sheet;
    private AlertDialog prompt;
    private int revision;

    FriendGroups(FriendsPage page){this.page=page;a=page.a;}
    void clear(){
        revision++;collapse();all.clear();error="";
        if(sheet!=null)sheet.dismiss();
        if(prompt!=null)prompt.dismiss();
    }
    Group find(int id){for(Group g:all)if(g.id==id)return g;return null;}
    void set(List<Group> groups){
        all.clear();all.addAll(groups);error="";
        page.following.drawTags();if(overlay!=null&&draft==null)draw();
    }
    void failed(String message){
        error=message;
        if(overlay!=null&&draft==null)draw();
    }
    boolean collapse(){
        if(overlay==null)return false;
        page.following.body.removeView(overlay);
        overlay=null;draft=null;page.following.hideTags(false);return true;
    }
    void expand(){
        if(!page.current()||!page.signed()||overlay!=null)return;
        keyboard(page.following.search,false);page.following.search.clearFocus();
        page.following.hideTags(true);
        overlay=new FrameLayout(a);overlay.setBackgroundColor(0x55000000);
        click(overlay,this::collapse);
        page.following.body.addView(overlay,box(M,M));draw();
    }
    static List<Integer> order(List<Group> groups){
        List<Integer> ids=new ArrayList<>();
        for(Group g:groups)if(g.id>0)ids.add(g.id);
        return ids;
    }
    private void edit(){
        if(draft==null){draft=new ArrayList<>(all);draw();return;}
        List<Integer> ids=order(draft);
        if(order(all).equals(ids)){draft=null;draw();return;}
        page.save(actor->saveOrder(actor,ids),result->{
            List<Group> stored=new ArrayList<>();
            for(int id:ids){Group g=find(id);if(g!=null)stored.add(g);}
            int start=all.indexOf(find(SPECIAL))+1;
            all.removeIf(g->g.id>0);all.addAll(start,stored);
            draft=null;page.following.drawTags();if(overlay!=null)draw();toast(a,"已保存分组顺序");
        });
    }
    private void draw(){
        overlay.removeAllViews();
        LinearLayout card=col(a);card.setClickable(true);
        android.graphics.drawable.GradientDrawable bg=round(paper,0);
        float r=dp(14);bg.setCornerRadii(new float[]{0,0,0,0,r,r,r,r});card.setBackground(bg);
        LinearLayout head=row(a);pad(head,12,0,0,0);
        head.addView(text(a,"我的分组",14,ink),lin(W,M));
        TextView subtitle=text(a,draft!=null?"长按拖动排序":"",11,muted);pad(subtitle,6,0,0,0);
        head.addView(subtitle,weight(0,M));
        if(draft==null){
            TextView add=label(a,"＋ 新建分组",12.5f,sub);click(add,()->name(null,null));
            head.addView(add,lin(dp(86),M));
        }
        if(!all.isEmpty()){
            TextView edit=label(a,draft==null?"编辑":"完成",13.5f,PINK);click(edit,this::edit);
            head.addView(edit,lin(dp(43),M));
        }
        head.addView(button(a,"up",sub,17,"收起我的分组",this::collapse),lin(dp(40),M));
        card.addView(head,lin(M,dp(43)));
        LinearLayout rows=col(a);pad(rows,12,0,12,12);
        if(!error.isEmpty()){
            TextView retry=label(a,error+"，点按重试",13,sub);click(retry,()->{error="";draw();page.loadGroups();});
            rows.addView(retry,lin(M,dp(42)));
        }else if(all.isEmpty())rows.addView(busy(a),lin(M,dp(52)));
        LinearLayout line=null;
        int n=0;
        for(Group g:draft==null?all:draft){
            if(g.id==SPECIAL||draft!=null&&g.id==0)continue;
            if(n%3==0){line=row(a);rows.addView(line,lin(M,dp(45)));}
            line.addView(tile(g),weight(0,M));n++;
        }
        if(line!=null)for(int i=n;i%3!=0;i++)fill(line);
        if(draft!=null&&n==0)rows.addView(label(a,"暂无自建分组",13,muted),lin(M,dp(48)));
        ScrollView sc=scroll(a);sc.setFillViewport(false);sc.addView(rows);
        int limit=page.following.body.getHeight()-dp(60);
        card.addView(sc,lin(M,limit>0&&((n+2)/3)*dp(45)+dp(15)>limit?limit:W));
        overlay.addView(card,box(M,W));
    }
    private View tile(Group g){
        FrameLayout slot=new FrameLayout(a);
        LinearLayout tile=row(a);tile.setBackground(round(pale,5));tile.setGravity(CENTER);
        pad(tile,6,0,6,0);
        if(draft!=null)tile.addView(icon(a,"edit",sub,13),lin(dp(18),M));
        tile.addView(label(a,g.name,13,sub),lin(W,M));
        slot.addView(tile,pos(M,dp(35),CENTER_VERTICAL,0,0));
        ((FrameLayout.LayoutParams)tile.getLayoutParams()).rightMargin=dp(9);
        if(draft==null){click(tile,()->page.following.choose(g.id));return slot;}
        tile.setContentDescription("重命名分组 "+g.name);
        click(tile,()->name(g,null));
        tile.setOnLongClickListener(v->v.startDragAndDrop(ClipData.newPlainText("分组",""),
            new View.DragShadowBuilder(v),g,0));
        slot.setOnDragListener((v,event)->{
            if(draft==null||!(event.getLocalState() instanceof Group from)||!draft.contains(from))return false;
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_ENTERED:tile.setBackground(round(pinkTint,5));break;
                case DragEvent.ACTION_DRAG_EXITED:case DragEvent.ACTION_DRAG_ENDED:tile.setBackground(round(pale,5));break;
                case DragEvent.ACTION_DROP:
                    int target=draft.indexOf(g);
                    if(from!=g&&target>=0){draft.remove(from);draft.add(target,from);draw();}
                    break;
            }
            return true;
        });
        Glyph remove=button(a,"close",WHITE,10,"删除分组 "+g.name,()->delete(g));
        remove.setBackground(round(muted,9));slot.addView(remove,pos(dp(17),dp(17),RIGHT|TOP,dp(2),0));
        return slot;
    }
    private void delete(Group group){
        Session actor=Session.active;
        Interactions.confirm(page,"删除「"+group.name+"」分组？不会取消关注。","删除",()->{
            if(actor!=Session.active||!page.signed())return;
            page.save(s->changeGroup(s,group.id,null),result->{
                all.removeIf(g->g.id==group.id);if(draft!=null)draft.removeIf(g->g.id==group.id);
                page.following.groupsChanged();if(overlay!=null)draw();toast(a,"已删除分组");
            });
        });
    }
    private void name(Group group,Membership choosing){
        EditText input=new EditText(a);input.setSingleLine(true);input.setTextSize(15);
        input.setTextColor(ink);input.setHint("输入分组名称");input.setHintTextColor(muted);
        if(group!=null){input.setText(group.name);input.setSelection(input.length());}
        FrameLayout field=new FrameLayout(a);pad(field,19,8,19,4);field.addView(input,box(M,dp(46)));
        AlertDialog dialog=prompt=new AlertDialog.Builder(a)
            .setTitle(group==null?"新建分组":"重命名分组").setView(field)
            .setNegativeButton("取消",null).setPositiveButton(group==null?"新建":"保存",null).create();
        Session actor=Session.active;
        dialog.setOnShowListener(ignore->{
            click(dialog.getButton(AlertDialog.BUTTON_POSITIVE),()->{
                if(actor!=Session.active||!page.signed())return;
                String value=input.getText().toString().trim();
                if(value.isEmpty()){input.setError("请输入分组名称");return;}
                if(group!=null&&value.equals(group.name)){dialog.dismiss();return;}
                for(Group g:all)if(g.name.equals(value)){input.setError("该分组已存在");return;}
                page.save(s->changeGroup(s,group==null?0:group.id,value),result->{
                    dialog.dismiss();JSONObject data=result.optJSONObject("data");
                    int id=group!=null?group.id:data==null?0:data.optInt("tagid");
                    if(id<=0){page.loadGroups();toast(a,"已新建，正在刷新分组");return;}
                    Group updated=new Group(id,value,group==null?0:group.count);
                    if(group==null){
                        int pos=all.indexOf(find(0));all.add(pos<0?all.size():pos,updated);
                        if(choosing!=null){choosing.selected.add(id);choosing.draw();}
                    }else{
                        replace(all,group,updated);if(draft!=null)replace(draft,group,updated);
                    }
                    page.following.drawTags();if(overlay!=null)draw();
                });
            });
            keyboard(input,true);
        });
        dialog.show();
    }
    private static void replace(List<Group> list,Group group,Group updated){
        for(int i=0;i<list.size();i++)if(list.get(i).id==group.id){list.set(i,updated);break;}
    }
    private View action(String glyph,String title,Runnable run){
        LinearLayout line=row(a);pad(line,12,0,12,0);
        line.addView(icon(a,glyph,PINK,19),lin(dp(29),M));
        line.addView(text(a,title,15,ink),weight(0,M));click(line,run);return line;
    }
    void actions(Person user,boolean removeFan){
        if(!page.signed()||!page.current())return;
        Dialog dialog=sheet=Panels.dialog(a,true);LinearLayout body=col(a);body.setBackgroundColor(paper);
        if(!removeFan){
            body.addView(action("menu","设置分组",()->{dialog.dismiss();select(user);}),lin(M,dp(51)));
            divider(body,14);
        }
        body.addView(action("mine",removeFan?"移除粉丝":"取消关注",()->{
            dialog.dismiss();page.relation(user,removeFan?7:2);
        }),lin(M,dp(51)));
        View separator=space(a);separator.setBackgroundColor(pale);body.addView(separator,lin(M,dp(9)));
        TextView cancel=label(a,"取消",15,ink);click(cancel,dialog::dismiss);body.addView(cancel,lin(M,dp(51)));
        Panels.show(dialog,body,M,W);
    }
    private void select(Person user){
        int stamp=++revision;
        Dialog dialog=sheet=Panels.dialog(a,true);LinearLayout body=col(a);body.setBackgroundColor(paper);
        body.addView(busy(a),lin(M,dp(190)));Panels.show(dialog,body,M,W);
        page.request(()->{
            JSONObject relation=FriendApi.relation(user.mid);
            return new Membership(user,dialog,body,memberships(relation),FriendApi.groups());
        },choice->{
            if(stamp!=revision||!dialog.isShowing()||!page.signed())return;
            set(choice.available);choice.draw();
        },why->{
            if(stamp!=revision||!dialog.isShowing())return;
            body.removeAllViews();body.addView(state(a,why,"重试",()->{dialog.dismiss();select(user);}),lin(M,dp(210)));
        });
    }

    private final class Membership {
        final Person user;
        final Dialog dialog;
        final LinearLayout body;
        final List<Group> available;
        final Set<Integer> selected;
        Membership(Person user,Dialog dialog,LinearLayout body,Set<Integer> selected,List<Group> available){
            this.user=user;this.dialog=dialog;this.body=body;this.selected=selected;this.available=available;
        }
        void draw(){
            if(!dialog.isShowing())return;
            body.removeAllViews();LinearLayout header=row(a);pad(header,12,0,12,0);
            header.addView(icon(a,"menu",0xfff6aa19,17),lin(dp(24),M));
            header.addView(text(a,"设置分组",15,ink),weight(0,M));
            TextView add=label(a,"＋ 新建分组",13,sub);click(add,()->name(null,this));header.addView(add,lin(W,M));
            body.addView(header,lin(M,dp(51)));
            ScrollView scroll=scroll(a);LinearLayout content=col(a);scroll.addView(content);
            TextView save=label(a,"",15,PINK);
            for(Group g:all){
                if(g.id==0)continue;
                LinearLayout line=row(a);pad(line,12,0,12,0);
                LinearLayout column=col(a);
                column.addView(text(a,g.name,14,ink),lin(M,dp(24)));
                if(g.id==SPECIAL)column.addView(text(a,"第一时间收到该分组下用户更新稿件的通知",11,muted),lin(M,dp(20)));
                line.addView(column,weight(0,W));
                Glyph check=icon(a,"check",WHITE,14);line.addView(check,lin(dp(21),dp(21)));
                Runnable update=()->{
                    boolean on=selected.contains(g.id);line.setSelected(on);
                    check.setBackground(outline(on?PINK:paper,12,on?PINK:edge,1));
                    check.tint(on?WHITE:paper);save.setText(selected.isEmpty()?"保存至默认分组":"保存");
                };
                update.run();
                click(line,()->{if(!selected.remove(g.id))selected.add(g.id);update.run();});
                content.addView(line,lin(M,dp(g.id==SPECIAL?59:48)));
            }
            body.addView(scroll,weight(M,0));divider(body,0);body.addView(save,lin(M,dp(51)));
            click(save,()->{
                Set<Integer> result=new LinkedHashSet<>(selected);
                page.save(actor->saveGroups(actor,user.mid,result),reply->{
                    dialog.dismiss();page.loadGroups();page.following.groupsChanged();toast(a,"已保存分组");
                });
            });
            dialog.getWindow().setLayout(M,Math.min(dp(462),Math.round(a.getResources().getDisplayMetrics().heightPixels*.66f)));
        }
    }
}
