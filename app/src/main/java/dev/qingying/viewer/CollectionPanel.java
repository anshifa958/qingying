package dev.qingying.viewer;

import android.app.Dialog;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class CollectionPanel {
    private final VideoPage page;
    private final MainActivity a;
    private final VideoCollection collection;
    private int active;
    private final Dialog dialog;
    private final ListView list;
    private final TextView follow;
    private final Session actor=Session.active;
    private final boolean side;
    private boolean reversed;
    private final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return collection.items.size();}
        public long getItemId(int position){return reversed?getCount()-1-position:position;}
        public Clip getItem(int position){return collection.items.get((int)getItemId(position));}
        public View getView(int position,View old,ViewGroup parent){
            Entry row=old==null?new Entry():(Entry)old;
            row.bind(getItem(position),getItemId(position)==active);
            return row;
        }
    };
    private final class Entry extends LinearLayout {
        final ImageView image=Photos.make(a,"");
        final TextView length=label(a,"",11,WHITE),title=multi(text(a,"",14,ink),2);
        final TextView date=text(a,"",12,muted),views=text(a,"",12,muted),dm=text(a,"",12,muted);
        final Glyph playing=icon(a,"nowPlaying",PINK,13);
        final LinearLayout stats=row(a);
        Clip item;
        Entry(){
            super(a);setGravity(CENTER_VERTICAL);pad(this,12,side?12:9,12,side?12:9);
            FrameLayout cover=new FrameLayout(a);cut(cover,5);cover.addView(image,box(M,M));
            length.setBackground(round(0x99000000,3));pad(length,4,0,4,0);
            cover.addView(length,pos(W,dp(18),BOTTOM|END,dp(4),dp(4)));
            int w=side?Math.round(Panels.selectionWidth(a)*.42f):dp(123);
            addView(cover,lin(w,side?Math.round(w*9f/16):dp(71)));
            LinearLayout meta=col(a);pad(meta,9,0,0,0);
            FrameLayout line=new FrameLayout(a);
            line.addView(title,box(M,W));line.addView(playing,pos(dp(13),dp(17),TOP|LEFT,0,0));
            meta.addView(line,lin(M,W));meta.addView(date,lin(M,dp(20)));
            stats.addView(icon(a,"video",muted,14),lin(dp(16),M));stats.addView(views,weight(0,M));
            stats.addView(icon(a,"dm",muted,14),marg(dp(16),M,dp(4),0,0,0));stats.addView(dm,weight(0,M));
            meta.addView(stats,lin(M,dp(19)));
            addView(meta,weight(0,W));
        }
        void bind(Clip next,boolean on){
            item=next;
            if(!item.cover.equals(image.getTag()))Photos.bind(image,item.cover);
            length.setText(time(item.duration));length.setVisibility(item.duration>0?VISIBLE:GONE);
            String info=side?"":item.zone;
            String published=item.publishedText.isEmpty()?Ui.date(item.published):item.publishedText;
            if(!published.isEmpty())info+=(info.isEmpty()?"":" · ")+published;
            date.setText(info);date.setVisibility(info.isEmpty()?GONE:VISIBLE);
            stats.setVisibility(item.views>0||item.dm>0?VISIBLE:GONE);
            views.setText(" "+number(item.views));dm.setText(" "+number(item.dm));
            highlight(on);
        }
        void highlight(boolean on){
            CharSequence text=item.title;
            if(on){
                android.text.SpannableString marked=new android.text.SpannableString(text);
                marked.setSpan(new android.text.style.LeadingMarginSpan.Standard(dp(17),0),0,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text=marked;
            }
            playing.setVisibility(on?VISIBLE:GONE);title.setText(text);
            title.setTextColor(on?PINK:side?WHITE:ink);
            setContentDescription((on?"正在播放，":"")+item.title);
        }
    }
    CollectionPanel(VideoPage page,VideoCollection collection){
        this.page=page;this.collection=collection;a=page.a;active=collection.index(page.clip);
        reversed=page.queue!=null&&page.queue.collection==collection&&page.queue.reversed;
        side=Panels.landscapePlayer(a);
        dialog=Panels.dialog(a,!side);
        LinearLayout body=side?col(a):Panels.sheet(a);
        follow=label(a,"追更",14,WHITE);
        if(!side){body.setBackground(round(paper,13));portraitHeader(body);}
        LinearLayout controls=row(a);pad(controls,12,0,9,0);
        controls.addView(strong(text(a,"选集",side?14:15,side?WHITE:ink)),lin(W,M));
        if(side)controls.addView(text(a,"（共"+adapter.getCount()+"集）",12,0xffadb0ba),lin(W,M));
        fill(controls);
        LinearLayout sort=row(a);sort.setGravity(CENTER);
        Glyph direction=icon(a,reversed?"sortup":"sort",muted,14);
        if(side)sort.addView(direction,lin(dp(19),M));
        TextView order=label(a,reversed?"倒序":"正序",13,side?0xffadb0ba:sub);
        sort.addView(order,lin(W,M));controls.addView(sort,lin(dp(54),M));
        body.addView(controls,lin(M,dp(44)));
        if(!side)divider(body,0);
        list=new ListView(a);list.setSelector(new android.graphics.drawable.ColorDrawable(CLEAR));
        list.setVerticalScrollBarEnabled(false);
        if(side){
            list.setDivider(new android.graphics.drawable.InsetDrawable(new android.graphics.drawable.ColorDrawable(0x28ffffff),dp(12),0,0,0));
            TextView end=label(a,"内容到底啦",12,0xffc8c9cb);end.setHeight(dp(46));
            list.addFooterView(end,null,false);
        }
        list.setAdapter(adapter);list.setDividerHeight(1);
        click(sort,()->{
            reversed=!reversed;order.setText(reversed?"倒序":"正序");
            direction.style(reversed?"sortup":"sort",muted);
            if(page.queue!=null&&page.queue.collection==collection)page.queue.reversed=reversed;
            adapter.notifyDataSetChanged();locate();
        });
        list.setOnItemClickListener((parent,v,pos,id)->{
            if(!valid()||pos>=adapter.getCount())return;
            if(page.player.full)dialog.dismiss();
            int index=(int)adapter.getItemId(pos);
            if(index==active)return;
            if(page.queue!=null&&page.queue.collection==collection)page.queue.jump(page,index);
            else{
                VideoQueue target=VideoQueue.collection(page.lib.user,collection,index);
                target.reversed=reversed;a.openQueue(target,page.player.full);
            }
        });
        body.addView(list,weight(M,0));
        Panels.showSelection(page,dialog,body);
        locate();
        if(!side&&collection.id>0)readState();
    }
    private void portraitHeader(LinearLayout body){
        LinearLayout head=row(a);pad(head,13,0,3,0);
        head.addView(strong(text(a,collection.title,17,ink)),weight(0,M));
        head.addView(button(a,"close",sub,18,"关闭合集",dialog::dismiss),lin(dp(42),M));
        body.addView(head,lin(M,dp(46)));
        LinearLayout summary=row(a);pad(summary,13,0,13,0);
        LinearLayout details=col(a);pad(details,0,0,10,0);
        details.addView(text(a,"共"+adapter.getCount()+"集"+(collection.views>0?" · "+number(collection.views)+"播放":""),13,muted),lin(M,dp(22)));
        details.addView(multi(text(a,Clip.or(collection.description,"暂无简介"),12,muted),2),lin(M,W));
        summary.addView(details,weight(0,W));
        follow.setBackground(round(accentFill,22));
        if(collection.id>0)summary.addView(follow,lin(dp(70),dp(32)));
        body.addView(summary,lin(M,W));
    }
    void close(){dialog.dismiss();}
    void changed(int index){
        if(!valid())return;
        int previous=active;active=index;
        // Preserve the scroll position and decoded covers while moving the playing indicator.
        for(int i=0;i<list.getChildCount();i++){
            if(!(list.getChildAt(i) instanceof Entry row))continue;
            long id=adapter.getItemId(list.getFirstVisiblePosition()+i);
            if(id==previous||id==active)row.highlight(id==active);
        }
    }
    private boolean valid(){return dialog.isShowing()&&page.current()&&actor==Session.active;}
    private void locate(){
        if(active<0)return;
        int count=adapter.getCount(),position=reversed?count-1-active:active;
        list.setSelection(side&&position>=count-2&&a.getResources().getDisplayMetrics().heightPixels>=dp(330)
            ?count:Math.max(0,position-1));
    }
    private void readState(){
        if(actor==null||!a.account.logged){
            click(follow,()->{close();a.account.prompt(true,page::collectionMenu);});return;
        }
        Boolean recent=a.account.saved.subscriptions.state("21."+collection.id);
        if(recent!=null){render(recent);return;}
        pending("查询中");
        Clip target=page.clip;
        page.request(()->Bili.videoStatus(target).following,this::render,why->{
            if(!valid())return;
            follow.setText("重试");follow.setEnabled(true);click(follow,this::readState);
            toast(a,"追更状态获取失败，"+why);
        });
    }
    private void pending(String label){follow.setText(label);follow.setEnabled(false);}
    private void render(boolean on){
        if(!valid())return;
        follow.setEnabled(true);follow.setSelected(on);follow.setText(on?"已追更":"追更");
        follow.setTextColor(on?sub:WHITE);follow.setBackground(round(on?chip:accentFill,22));
        click(follow,()->{
            if(!valid())return;
            if(on)Interactions.confirm(page,"取消追更「"+collection.title+"」？","取消追更",()->change(false));
            else change(true);
        });
    }
    private void change(boolean enable){
        if(!valid()||!follow.isEnabled())return;
        pending("提交中");
        page.request(()->{collection.follow(enable,actor);return enable;},value->{
            if(actor==Session.active)a.account.saved.subscriptions.confirm(new FavoriteSubscriptions.Item(collection,page.clip),value);
            if(!valid())return;
            render(value);toast(a,value?"已追更合集":"已取消追更");
        },why->{if(valid()){toast(a,why);readState();}});
    }
}
