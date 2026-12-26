package dev.qingying.viewer;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The edit draft belongs to this page. Navigation and normal browsing never submit it. */
final class LiveTagsPage extends Page {
    private final LiveHeader home;
    private final TextView edit,counter;
    private final LinearLayout pins;
    private final FrameLayout body;
    private final List<LiveTags.Tag> draft=new ArrayList<>();
    private final List<TagGrid> grids=new ArrayList<>();
    private String user,original="",error="";
    private int stamp;
    private boolean editing,saving,loaded;

    LiveTagsPage(MainActivity a,LiveHeader home){
        super(a);this.home=home;
        LinearLayout root=col(a);addView(root,box(M,M));
        LinearLayout head=row(a);head.setBackgroundColor(paper);head.setElevation(dp(2));
        head.addView(button(a,"back",sub,22,"返回",a::goBack),lin(dp(56),M));
        TextView name=text(a,"全部标签",16,ink);pad(name,4,0,0,0);head.addView(name,weight(0,M));
        edit=label(a,"编辑",13,sub);click(edit,this::toggle);head.addView(edit,lin(dp(48),M));
        root.addView(head,lin(M,ux(105)));
        counter=text(a,"",14,ink);pad(counter,12,0,0,0);root.addView(counter,lin(M,dp(44)));
        pins=row(a);root.addView(pins,lin(M,dp(84)));
        View gap=space(a);gap.setBackgroundColor(Ui.back);root.addView(gap,lin(M,dp(8)));
        body=new FrameLayout(a);root.addView(body,weight(M,0));
        accountChanged();
        if(home.directory==null)load();else show(home.directory);
    }
    @Override void accountChanged(){
        if(lib.user.equals(user))return;
        user=lib.user;editing=saving=loaded=false;original=error="";draft.clear();stamp++;
        if(!user.isEmpty()){
            if(home.favorites!=null)received(home.favorites);
            else readFavorites();
        }
        render();
    }
    private void readFavorites(){
        int id=++stamp;error="";render();
        request(Bili::liveFavorites,list->{
            if(id!=stamp)return;
            home.favorites(list);received(list);render();
        },why->{if(id==stamp){error=why;render();}});
    }
    private void received(List<LiveTags.Tag> list){
        draft.clear();draft.addAll(list);loaded=true;original=LiveTags.ids(draft);
    }
    private void load(){
        body.removeAllViews();body.addView(busy(a),box(M,dp(135)));
        request(Bili::liveTags,tags->{home.directory=tags;home.drawTags();show(tags);},why->{
            body.removeAllViews();body.addView(state(a,why,"重试",this::load),box(M,dp(210)));
        });
    }
    private void show(LiveTags catalog){
        body.removeAllViews();grids.clear();
        LinearLayout content=col(a);body.addView(content,box(M,M));
        HorizontalScrollView rail=rail(a);
        SwipeDeck deck=new SwipeDeck(a,0);
        String[] names=new String[catalog.groups.size()];
        for(int i=0;i<names.length;i++){
            LiveTags.Group group=catalog.groups.get(i);names[i]=group.name;
            TagGrid grid=new TagGrid(group.tags);grids.add(grid);
            GridView view=new GridView(a);view.setNumColumns(4);view.setVerticalScrollBarEnabled(false);
            view.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);pad(view,0,8,0,8);view.setClipToPadding(false);
            view.setOnItemClickListener((parent,cell,pos,id)->choose(grid.getItem(pos)));
            grid.view=view;deck.addView(view,box(M,M));
        }
        TabStrip tabs=new TabStrip(a,names,0,false,108,deck::go);
        for(int i=0;i<names.length;i++){
            TextView tab=tabs.tabs[i];tab.setPadding(0,0,0,ux(9));tab.setTextSize(14);
            int n=catalog.groups.get(i).updates;
            if(n>0){
                TextView badge=label(a,n>9?"9+":Integer.toString(n),9,WHITE);
                badge.setBackground(round(PINK,8));
                tabs.addView(badge,xy(dp(n>9?16:12),dp(12),i*tabs.itemWidth+tabs.itemWidth-dp(19),dp(4)));
            }
        }
        rail.addView(tabs,box(W,dp(40)+ux(9)));
        content.addView(rail,lin(M,dp(40)));divider(content,0);
        content.addView(deck,weight(M,0));
        deck.cb=new SwipeDeck.Listener(){
            public void moving(float v){tabs.moving(v);}
            public void settled(int index){
                tabs.select(index,false);
                rail.smoothScrollTo(Math.max(0,(int)((index+.5f)*tabs.itemWidth)-rail.getWidth()/2),0);
                for(int j=Math.max(0,index-1);j<=Math.min(index+1,grids.size()-1);j++){
                    TagGrid grid=grids.get(j);
                    if(grid.view.getAdapter()==null)grid.view.setAdapter(grid);
                }
            }
        };
        deck.cb.settled(0);
    }
    private final class TagGrid extends BaseAdapter {
        final List<LiveTags.Tag> tags;GridView view;
        TagGrid(List<LiveTags.Tag> tags){this.tags=tags;}
        public int getCount(){return tags.size();}
        public LiveTags.Tag getItem(int i){return tags.get(i);}
        public long getItemId(int i){return tags.get(i).id;}
        public View getView(int i,View recycled,ViewGroup parent){
            LiveTags.Tag tag=getItem(i);
            int state=!editing?0:chosen(tag)?2:1;
            if(recycled!=null&&recycled.getTag()==tag&&recycled.getTag(R.drawable.live_tags).equals(state))return recycled;
            FrameLayout cell=tile(tag,false);cell.setTag(tag);cell.setTag(R.drawable.live_tags,state);
            cell.setLayoutParams(new AbsListView.LayoutParams(M,dp(84)));
            return cell;
        }
    }
    private boolean chosen(LiveTags.Tag tag){return LiveTags.index(draft,tag.id)>=0;}
    private FrameLayout tile(LiveTags.Tag tag,boolean pinned){
        FrameLayout cell=new FrameLayout(a);
        cell.addView(LiveHeader.picture(a,tag),pos(dp(48),dp(48),TOP|CENTER_HORIZONTAL,0,dp(pinned?5:9)));
        TextView name=label(a,tag.name,12,dark?sub:0xff505050);
        cell.addView(name,xy(M,dp(16),0,dp(pinned?54:61)));
        if(editing&&tag.id>0){
            boolean selected=chosen(tag);
            Glyph mark=icon(a,pinned?"close":selected?"check":"plus",WHITE,10);
            mark.setBackground(round(pinned||selected?0xffc8c8c8:PINK,9));
            cell.addView(mark,pos(dp(15),dp(15),TOP|CENTER_HORIZONTAL,0,0));
            mark.setTranslationX(dp(pinned?15:23));
            cell.setContentDescription((pinned?"移除":selected?"已添加":"添加")+tag.name);
        }
        return cell;
    }
    private void render(){
        counter.setText("我的常用标签（"+draft.size()+"/"+LiveTags.LIMIT+"）");
        edit.setText(saving?"保存中":editing?"完成":"编辑");edit.setEnabled(!saving);
        pins.removeAllViews();
        if(!editing&&draft.isEmpty()){
            String msg=user.isEmpty()?"登录后设置常用标签":loaded?"点击编辑添加常用标签":error.isEmpty()?"正在加载…":error+"，点击重试";
            TextView empty=label(a,msg,13,muted);click(empty,this::toggle);
            pins.addView(empty,lin(M,M));
        }else for(int i=0;i<LiveTags.LIMIT;i++){
            FrameLayout slot=new FrameLayout(a);pins.addView(slot,weight(0,M));
            if(i<draft.size()){
                LiveTags.Tag tag=draft.get(i);FrameLayout cell=tile(tag,true);
                click(cell,()->{
                    if(saving)return;
                    if(editing){draft.remove(tag);render();}else LiveHeader.open(a,tag);
                });
                slot.addView(cell,box(M,M));
            }else if(editing){
                GradientDrawable box=round(CLEAR,4);box.setStroke(Math.max(1,dp(1)),dark?muted:0xffcccccc,dp(4),dp(4));
                View hole=space(a);hole.setBackground(box);slot.addView(hole,pos(dp(32),dp(32),TOP|CENTER_HORIZONTAL,0,dp(22)));
            }
        }
        for(TagGrid grid:grids)if(grid.view.getAdapter()!=null)grid.notifyDataSetChanged();
    }
    private void choose(LiveTags.Tag tag){
        if(saving)return;
        if(!editing){LiveHeader.open(a,tag);return;}
        if(tag.id==0){toast(a,"请选择具体标签");return;}
        if(chosen(tag)){toast(a,"该标签已添加");return;}
        if(!LiveTags.append(draft,tag)){toast(a,"最多添加 5 个常用标签");return;}
        render();
    }
    private void toggle(){
        if(saving)return;
        if(user.isEmpty()){a.login();return;}
        if(!loaded){if(!error.isEmpty())readFavorites();return;}
        if(!editing){editing=true;render();return;}
        save(false);
    }
    private void save(boolean leave){
        String ids=LiveTags.ids(draft);
        if(original.equals(ids)){editing=false;render();if(leave)a.pop();return;}
        if(!user.equals(lib.user)||!loaded||saving)return;
        saving=true;render();int id=++stamp;
        request(()->{Bili.saveLiveFavorites(ids);return ids;},saved->{
            if(id!=stamp)return;
            original=saved;saving=editing=false;home.favorites(draft);render();
            if(leave&&current())a.pop();
        },why->{if(id==stamp){saving=false;render();toast(a,"保存失败，"+why);}});
    }
    @Override boolean back(){
        if(saving)return true;
        if(!editing||original.equals(LiveTags.ids(draft)))return false;
        new AlertDialog.Builder(a).setMessage("当前设置还未保存，确定要离开吗？")
            .setNegativeButton("取消",null).setNeutralButton("不保存",(d,w)->a.pop())
            .setPositiveButton("保存并离开",(d,w)->save(true)).show();
        return true;
    }
}
