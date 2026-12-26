package dev.qingying.viewer;

import android.text.*;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.FriendApi.*;
import static android.view.Gravity.*;

/** Only the signed-in owner's lists offer account management. */
final class FriendsPage extends Page {
    final SwipeDeck deck;
    final TabStrip tabs;
    final Pane following,fans;
    final FriendGroups groups;
    private Session viewer;
    private boolean writing;
    private int groupRevision;

    FriendsPage(MainActivity a,boolean showFans){
        super(a);viewer=Session.active;
        LinearLayout root=col(a),title=row(a);addView(root,box(M,M));
        title.addView(button(a,"back",sub,22,"返回",a::goBack),lin(dp(50),M));
        title.addView(button(a,"close",sub,19,"关闭我的好友",()->{if(!saving())a.pop();}),lin(dp(35),M));
        title.addView(text(a,"我的好友",17,ink),marg(W,M,dp(10),0,0,0));
        root.addView(title,lin(M,dp(55)));divider(root,0);
        int first=showFans?1:0;
        deck=new SwipeDeck(a,first);
        tabs=new TabStrip(a,new String[]{"关注","粉丝"},first,false,250,i->{
            if(i==deck.active)pane(i).reload();else deck.go(i);
        });
        root.addView(tabs,lin(M,dp(41)));divider(root,0);
        following=new Pane(false);fans=new Pane(true);
        groups=new FriendGroups(this);
        deck.addView(following.root,box(M,M));deck.addView(fans.root,box(M,M));
        deck.cb=new SwipeDeck.Listener(){
            public void moving(float position){tabs.moving(position);}
            public void settled(int index){
                groups.collapse();
                keyboard(following.search,false);following.search.clearFocus();
                tabs.select(index,false);ensure(index);
            }
        };
        root.addView(deck,weight(M,0));
    }
    private Pane pane(int index){return index==1?fans:following;}
    private void ensure(int index){
        Pane p=pane(index);
        if(!p.loaded)p.reload();
    }
    boolean signed(){return viewer!=null&&viewer==Session.active&&a.account.logged&&viewer.uid().equals(lib.user);}
    @Override void onForeground(){accountChanged();ensure(deck.active);}
    @Override void accountChanged(){
        if(viewer==Session.active)return;
        viewer=Session.active;groupRevision++;writing=false;
        groups.clear();following.reset();fans.reset();
        if(current())ensure(deck.active);
    }
    private boolean saving(){if(writing)toast(a,"正在保存，请稍候");return writing;}
    @Override boolean back(){
        if(saving())return true;
        if(groups.collapse())return true;
        if(deck.active==0&&(following.search.hasFocus()||following.search.length()>0)){
            following.search.setText("");keyboard(following.search,false);following.search.clearFocus();return true;
        }
        return false;
    }
    @Override void close(){groups.clear();following.cancel();fans.cancel();super.close();}

    void loadGroups(){
        if(!signed())return;
        int stamp=++groupRevision;
        request(FriendApi::groups,data->{
            if(stamp!=groupRevision||!signed())return;
            groups.set(data);
        },s->{if(stamp==groupRevision&&signed())groups.failed(s);});
    }
    interface Mutation {JSONObject run(Session actor)throws Exception;}
    void save(Mutation task,Bili.Success<JSONObject> success){
        if(!signed()||!current())return;
        if(writing){toast(a,"正在保存，请稍候");return;}
        Session actor=viewer;writing=true;
        request(()->task.run(actor),result->{
            if(actor!=viewer||!signed())return;
            writing=false;success.accept(result);
        },why->{
            if(actor!=viewer||!signed())return;
            writing=false;toast(a,why);
        });
    }
    void relation(Person user,int act){
        String verb=act==7?"移除粉丝":act==2?"取消关注":"回关";
        Session actor=viewer;
        String ask=act==7?"将「"+user.name+"」从粉丝中移除？":verb+"「"+user.name+"」？";
        Interactions.confirm(this,ask,verb,()->{
            if(actor!=viewer||!signed())return;
            save(s->changeRelation(s,user.mid,act),result->{
                a.account.relationChanged(user.mid,act);
                toast(a,"已"+verb);
            });
        });
    }

    @Override void countsChanged(){
        following.heading();fans.heading();
    }
    @Override void relationChanged(long mid,int act){
        if(!signed())return;
        if(act==7){
            fans.removeConfirmed(mid);
            following.changeButton(mid,2);
            return;
        }
        following.complete=null;
        if(act==2){
            following.removeConfirmed(mid);
            if(following.loaded)loadGroups();
        }else following.invalidateList();
        if(act==1||act==2)fans.changeButton(mid,act==1?6:0);
        else fans.invalidateList();
        if(current())ensure(deck.active);
    }
    final class Pane {
        final boolean isFans;
        final LinearLayout root=col(a),items=col(a),chips=row(a);
        final FrameLayout body=new FrameLayout(a);
        final PullScroll scroll=new PullScroll(a);
        final TextView count=text(a,"",14,ink),sortLabel=text(a,"最近访问",14,sub);
        final Glyph order=icon(a,"sort",sub,15);
        final HorizontalScrollView rail=rail(a);
        final EditText search=new EditText(a);
        final Map<Long,View> displayed=new HashMap<>();
        private int version,tag=ALL;
        private boolean visits=true,loaded;
        private List<Person> complete;
        private Future<?> pending;
        private String query="";
        private final Runnable filter=()->{
            if(ended||!signed())return;
            String value=search.getText().toString().trim();
            if(!query.equals(value)){
                query=value;
                if(!query.isEmpty()){tag=ALL;drawTags();}
                load(1);
            }
        };
        Pane(boolean isFans){
            this.isFans=isFans;
            if(!isFans)searchBox();
            LinearLayout head=row(a);pad(head,12,0,12,0);
            head.addView(count,weight(0,M));
            if(!isFans){
                LinearLayout sort=row(a);
                sort.addView(order,lin(dp(22),M));sort.addView(sortLabel,lin(W,M));
                click(sort,()->{
                    visits=!visits;complete=null;
                    sortLabel.setText(visits?"最近访问":"最近关注");
                    order.style(visits?"sort":"sortup",sub);
                    load(1);
                });
                head.addView(sort,lin(W,M));
            }
            root.addView(head,lin(M,dp(isFans?40:39)));if(isFans)divider(root,0);
            LinearLayout list=col(a);
            if(!isFans){
                LinearLayout line=row(a);rail.addView(chips);
                line.addView(rail,weight(0,M));
                line.addView(button(a,"down",sub,17,"展开我的分组",()->groups.expand()),lin(dp(42),M));
                list.addView(line,lin(M,dp(46)));
            }
            LinearLayout wrap=col(a);scroll.addView(wrap);scroll.setup(wrap,0,this::reload);
            wrap.addView(items,lin(M,W));list.addView(scroll,weight(M,0));
            body.addView(list,box(M,M));root.addView(body,weight(M,0));heading();
        }
        private void searchBox(){
            LinearLayout field=row(a);pad(field,11,0,0,0);field.setBackground(round(chip,18));
            field.addView(icon(a,"search",muted,15),lin(dp(19),M));
            search.setSingleLine(true);search.setTextSize(13);search.setBackground(null);
            search.setHint("搜索我的关注");search.setHintTextColor(muted);search.setTextColor(ink);
            search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);pad(search,4,0,3,0);
            field.addView(search,weight(0,M));
            Glyph clear=button(a,"close",muted,15,"清空关注搜索",()->search.setText(""));
            clear.setVisibility(GONE);field.addView(clear,lin(dp(37),M));
            search.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int n,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(Editable value){
                    clear.setVisibility(value.length()>0?VISIBLE:GONE);
                    removeCallbacks(filter);postDelayed(filter,value.length()==0?0:280);
                }
            });
            search.setOnEditorActionListener((v,key,event)->{
                if(key!=EditorInfo.IME_ACTION_SEARCH)return false;
                removeCallbacks(filter);filter.run();keyboard(v,false);v.clearFocus();return true;
            });
            search.setOnFocusChangeListener((v,focused)->{if(focused)groups.collapse();});
            root.addView(field,marg(M,dp(30),dp(12),dp(8),dp(12),dp(6)));
        }
        void cancel(){version++;removeCallbacks(filter);if(pending!=null)pending.cancel(true);}
        void reset(){
            cancel();loaded=false;complete=null;tag=ALL;
            search.setText("");query="";items.removeAllViews();displayed.clear();chips.removeAllViews();heading();
        }
        void reload(){
            if(!isFans){
                groups.collapse();complete=null;loadGroups();drawTags();
            }
            load(1);
        }
        private void heading(){
            long n=a.account.counts==null?-1:a.account.counts[isFans?2:1];
            if(isFans)count.setText(n<0?"我的粉丝":"共 "+n+" 个粉丝");
            else count.setText(n<0?"我的关注":"我的关注 "+n+"人");
        }
        void drawTags(){
            chips.removeAllViews();pad(chips,12,0,0,0);
            addTab(ALL,"全部");
            for(Group g:groups.all)addTab(g.id,g.name);
        }
        private void addTab(int id,String title){
            boolean on=id==tag;
            TextView t=label(a,title,13,on?PINK:sub);pad(t,9,0,9,0);
            t.setSelected(on);
            if(on)t.setBackground(round(pinkTint,5));
            chips.addView(t,marg(W,dp(29),0,0,dp(7),0));click(t,()->choose(id));
            if(on)t.post(()->{if(t.getParent()==chips)t.requestRectangleOnScreen(new android.graphics.Rect(0,0,t.getWidth(),t.getHeight()),true);});
        }
        void choose(int id){
            groups.collapse();keyboard(search,false);search.clearFocus();
            if(search.length()>0)search.setText("");
            removeCallbacks(filter);query="";tag=id;drawTags();load(1);
        }
        void groupsChanged(){
            if(tag!=ALL&&groups.find(tag)==null)tag=ALL;
            drawTags();if(query.isEmpty())load(1);
        }
        void hideTags(boolean hide){
            ((View)rail.getParent()).setVisibility(hide?INVISIBLE:VISIBLE);
        }
        void load(int page){
            loaded=true;
            if(page==1){
                if(pending!=null)pending.cancel(true);
                version++;scroll.scrollTo(0,0);items.removeAllViews();displayed.clear();
            }
            if(!signed()){
                items.addView(state(a,"登录后查看我的好友","登录",()->a.account.prompt(true)),lin(M,dp(210)));return;
            }
            int saved=version;
            if(!query.isEmpty()&&complete!=null){
                List<Person> matched=new ArrayList<>();
                String key=query.toLowerCase(Locale.ROOT);
                for(Person u:complete)if(u.name.toLowerCase(Locale.ROOT).contains(key)||key.equals(""+u.mid))matched.add(u);
                render(matched,false,1);return;
            }
            View spinner=busy(a);items.addView(spinner,lin(M,dp(95)));
            String uid=viewer.uid(),term=query;int group=tag;boolean order=visits;
            Group selected=groups.find(group);
            int size=selected==null?-1:selected.count;
            pending=request(()->users(uid,isFans,order,group,size,term,page),result->{
                if(saved!=version||!signed())return;
                items.removeView(spinner);
                int total=a.account.relations.reconcile(result,isFans,SystemClock.elapsedRealtime());
                if(page==1&&group==ALL&&term.isEmpty()){
                    a.account.listTotal(isFans,total);
                    if(!isFans&&!result.more)complete=result.users;
                }
                render(result.users,result.more,page);
            },s->{
                if(saved!=version||!signed())return;
                items.removeView(spinner);
                View retry=state(a,s,"重试",()->{items.removeViewAt(items.getChildCount()-1);load(page);});
                items.addView(retry,lin(M,dp(210)));
            });
        }
        private void invalidateList(){
            version++;loaded=false;complete=null;
            if(pending!=null)pending.cancel(true);
        }
        private void changeButton(long mid,int attribute){
            View old=displayed.get(mid);
            if(old==null)return;
            Person u=(Person)old.getTag();
            if(u.attribute==attribute)return;
            u.attribute=attribute;
            int index=items.indexOfChild(old);items.removeView(old);
            View updated=person(u);items.addView(updated,index,lin(M,W));displayed.put(mid,updated);
        }
        private void removeConfirmed(long mid){
            View old=displayed.remove(mid);
            if(old!=null)items.removeView(old);
            if(displayed.isEmpty()&&old!=null){
                long n=a.account.counts==null?-1:a.account.counts[isFans?2:1];
                if(n>0)load(1);
                else{items.removeAllViews();empty();}
            }
        }
        private void empty(){
                String message=isFans?"还没有粉丝":!query.isEmpty()?"没有找到相关关注":tag==ALL?"还没有关注的人":"这个分组还没有人";
                items.addView(state(a,message,null,null),lin(M,dp(205)));
        }
        private void render(List<Person> rows,boolean more,int page){
            int before=displayed.size();
            for(Person u:rows)if(!displayed.containsKey(u.mid)){
                View v=person(u);displayed.put(u.mid,v);items.addView(v,lin(M,W));
            }
            if(displayed.isEmpty())empty();
            if(more&&displayed.size()>before)PagingFooter.add(items,"加载更多",14,muted,48,()->load(page+1));
        }
        private View person(Person user){
            LinearLayout row=row(a);pad(row,9,0,isFans?0:12,0);
            FrameLayout portrait=new FrameLayout(a);face(portrait,user);
            row.addView(portrait,lin(dp(55),dp(58)));
            LinearLayout who=col(a);who.setGravity(CENTER_VERTICAL);pad(who,9,0,8,0);
            who.addView(text(a,user.name,14,user.vip?PINK:ink),lin(M,dp(23)));
            if(!user.bio.isEmpty())who.addView(text(a,user.bio,12.5f,muted),lin(M,dp(20)));
            row.addView(who,weight(0,M));
            click(row,()->{if(signed())a.push(new CreatorPage(a,user.mid,user.name));});
            boolean following=!isFans||followed(user.attribute);
            if(following){
                LinearLayout action=row(a);action.setGravity(CENTER);action.setBackground(round(Ui.faint,18));
                action.addView(icon(a,"menu",muted,12),lin(dp(15),M));
                action.addView(label(a,user.attribute==6?"互相关注":"已关注",12.5f,muted),lin(W,M));
                click(action,()->groups.actions(user,false));
                row.addView(action,lin(dp(user.attribute==6?78:67),dp(26)));
            }else{
                TextView back=pill(a,"回关",false,()->relation(user,1));
                row.addView(back,lin(dp(72),dp(26)));
            }
            if(isFans)row.addView(button(a,"more",muted,16,"粉丝操作",()->groups.actions(user,true)),lin(dp(36),dp(44)));
            LinearLayout item=col(a);
            item.addView(row,lin(M,dp(77)));divider(item,73);
            item.setTag(user);return item;
        }
        private void face(FrameLayout slot,Person user){
            slot.removeAllViews();
            if(user.live!=null){slot.addView(LiveBadge.portrait(a,user.live),box(M,M));return;}
            slot.addView(new CreatorAvatar(a,user.face,user.verify),pos(dp(48),dp(48),CENTER,0,0));
        }
    }
}
