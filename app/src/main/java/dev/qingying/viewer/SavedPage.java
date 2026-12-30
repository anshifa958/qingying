package dev.qingying.viewer;

import android.app.*;
import org.json.*;
import android.content.*;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

final class SavedPage extends Page {
    private static final String[] TYPES={"全部","视频","直播","专栏"};
    private static final String[] SORT={"最近添加","最早添加","时长从长到短","时长从短到长"};
    final String key;
    final LinearLayout out,banner,body,main,search;
    final PullScroll scroll;
    final EditText filter;
    final TextView sync,playAll,folderTitle,sort;
    final List<Clip> cloud=new ArrayList<>();
    final ArrayList<Long> folders=new ArrayList<>();
    final ArrayList<String> folderNames=new ArrayList<>();
    final ArrayList<Integer> folderSizes=new ArrayList<>();
    private LinearLayout folderHandle,folderBar,beforeFolder,afterFolder;
    private Glyph folderArrow,folderMore;
    private FavoriteSubscriptions subscriptions;
    private LinearLayout subscriptionHeader;
    private TextView subscriptionCount;
    private Glyph subscriptionArrow;
    private boolean folded,restoreSearch,deferred;
    final ArrayList<TextView> labels=new ArrayList<>();
    private final MySeriesPage.Shelf[] series=new MySeriesPage.Shelf[2];
    boolean remote,busy,more;
    private WatchLater laterQuery;
    private java.util.concurrent.Future<?> laterJob;
    private final Runnable searchLater=()->{if(!ended&&remote&&a.account.logged)loadCloud();};
    int folder,serial,pg=1,group,order,limit=35,progressMode;
    String error="",account="";
    private final Map<Long,JSONObject> liveRooms=new HashMap<>();
    private int liveRevision;
    private View toolbar,historyGroups;
    private HistoryEditor editor;
    SavedPage(MainActivity a,String key,String title){
        this(a,key,title,true);
    }
    SavedPage(MainActivity a,String key,String title,boolean loadImmediately){
        super(a);this.key=key;account=lib.user;remote=capable()&&a.account.logged;
        body=col(a);addView(body,box(M,M));main=col(a);
        sync=multi(label(a,"",12,PINK),2);click(sync,this::cloud);
        playAll=label(a,"播放全部",12.75f,PINK);click(playAll,this::play);
        folderTitle=text(a,"选择收藏夹",16,ink);
        sort=label(a,SORT[0],12.75f,sub);click(sort,this::chooseOrder);
        header(title);
        if(star())starTabs();
        banner=col(a);banner.setGravity(CENTER);
        banner.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,new int[]{pinkTint,pale,dark?back:0xffe5f6ff}));
        banner.addView(strong(label(a,"登录后查看"+title,17,ink)),lin(M,ux(53)));
        banner.addView(label(a,"立即登录  ›",13,sub),lin(M,ux(39)));
        click(banner,()->a.account.prompt(true));body.addView(banner,lin(M,ux(175)));
        body.addView(main,weight(M,0));
        if(history())historyTabs();else if(later())laterTabs();
        search=row(a);pad(search,12,0,7,0);
        filter=new EditText(a);filter.setSingleLine(true);filter.setTextSize(14);filter.setTextColor(ink);
        filter.setHintTextColor(muted);filter.setHint("搜索记录");filter.setBackground(round(pale,20));pad(filter,14,0,14,0);
        filter.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        filter.setOnEditorActionListener((v,action,event)->{
            keyboard(v,false);
            if(later()&&remote&&laterQuery==null)loadCloud();
            return true;
        });
        search.addView(filter,weight(0,dp(35)));
        TextView close=label(a,"取消",14,sub);click(close,()->showSearch(false));
        search.addView(close,lin(dp(53),M));search.setVisibility(GONE);
        scroll=new PullScroll(a);LinearLayout wrap=col(a);out=col(a);scroll.addView(wrap);
        scroll.setup(wrap,0,this::refresh);
        if(star()){
            beforeFolder=col(a);afterFolder=col(a);
            wrap.addView(beforeFolder,lin(M,W));folderRow(wrap);
        }
        (star()?wrap:main).addView(search,lin(M,dp(52)));
        wrap.addView(out,lin(M,W));main.addView(scroll,weight(M,0));
        if(history())editor=new HistoryEditor(this,toolbar,historyGroups);
        if(star()){
            wrap.addView(afterFolder,lin(M,W));restoreFold();
            subscriptionHeader=row(a);subscriptionHeader.setPadding(ux(17),0,ux(28),0);
            subscriptionArrow=icon(a,"down",sub,16);
            subscriptionHeader.addView(subscriptionArrow,lin(ux(45),M));
            TextView name=text(a,FavoriteSubscriptions.TITLE,15,ink);pad(name,5,0,7,0);
            subscriptionHeader.addView(name,lin(W,M));
            subscriptionCount=text(a,"",12,muted);subscriptionHeader.addView(subscriptionCount,weight(0,M));
            wrap.addView(subscriptionHeader,lin(M,ux(90)));divider(wrap,12);
            subscriptions=new FavoriteSubscriptions(this,null);subscriptions.onCount=n->subscriptionCount.setText(n<0?"":"·  "+n);
            wrap.addView(subscriptions,lin(M,W));
            click(subscriptionHeader,()->{
                if(subscriptions.getVisibility()==VISIBLE)showSubscriptions(false);
                else openSubscriptions();
            });
            showSubscriptions(false);
        }
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int p,int c,int n){}
            public void onTextChanged(CharSequence s,int p,int b,int count){
                if(later()&&remote&&a.account.logged){
                    if(s.toString().trim().isEmpty()){loadCloud();return;}
                    cancelLater();resetList();busy=true;more=false;cloud.clear();error="";draw();
                    filter.postDelayed(searchLater,300);
                }else{resetList();draw();}
            }
            public void afterTextChanged(Editable s){}
        });
        if(loadImmediately){
            if(remote)loadCloud();else if(history()&&a.account.logged)a.history.read(true);
        }
        draw();
    }
    boolean history(){return Library.HISTORY.equals(key);}
    boolean star(){return Library.STAR.equals(key);}
    boolean later(){return Library.LATER.equals(key);}
    private void cancelLater(){
        filter.removeCallbacks(searchLater);
        if(laterJob!=null)laterJob.cancel(true);
        laterJob=null;laterQuery=null;serial++;
    }
    @Override void close(){if(later())cancelLater();super.close();}
    private void openSubscriptions(){
        if(!current()||!a.account.logged||!account.equals(lib.user))return;
        if(group!=0)switchGroup(0);
        // Keep the same visible rows when the previously selected folder collapses.
        int y=scroll.getScrollY();
        if(!folded)y-=out.getHeight()+(search.getVisibility()==VISIBLE?search.getHeight():0);
        if(!folded)toggleFolder();
        showSubscriptions(true);
        int anchor=Math.max(0,y);
        scroll.post(()->{
            if(!current()||subscriptions.getVisibility()!=VISIBLE)return;
            int top=subscriptionHeader.getTop();
            scroll.scrollTo(0,top<anchor||subscriptionHeader.getBottom()>anchor+scroll.getHeight()
                ?Math.max(0,top-ux(90)):anchor);
        });
    }
    private void showSubscriptions(boolean show){
        subscriptionArrow.setRotation(show?180:0);
        subscriptionHeader.setContentDescription((show?"收起":"展开")+FavoriteSubscriptions.TITLE);
        subscriptionHeader.setBackgroundColor(show?pale:paper);
        subscriptions.setVisibility(show?VISIBLE:GONE);
        if(show)subscriptions.refreshIfChanged();
    }
    boolean capable(){return star()||later();}
    private void header(String title){
        LinearLayout bar=row(a);bar.setBackgroundColor(paper);
        bar.addView(button(a,"back",sub,22,"返回",a::pop),lin(later()?ux(102):ux(90),M));
        if(later()){
            bar.addView(label(a,title,16,ink),weight(0,M));
            TextView manage=label(a,"管理",15,sub);click(manage,this::manage);
            bar.addView(manage,marg(ux(90),M,0,0,ux(12),0));
        }else{
            TextView heading=text(a,title,16,ink);
            heading.setPadding(ux(22),0,0,0);
            if(history())heading.setAutoSizeTextTypeUniformWithConfiguration(11,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            bar.addView(heading,history()?new LinearLayout.LayoutParams(0,M,2):weight(0,M));
            if(history()){
                bar.addView(sync,new LinearLayout.LayoutParams(0,M,3));
                bar.addView(button(a,"search",sub,20,"搜索历史记录",()->showSearch(true)),lin(ux(90),M));
            }
            if(star())bar.addView(button(a,"plus",sub,23,"新建收藏夹",this::createFolder),lin(ux(105),M));
            else bar.addView(button(a,"more",sub,20,"历史记录设置",this::manage),lin(ux(90),M));
        }
        toolbar=bar;body.addView(bar,lin(M,Math.max(ux(later()?87:105),history()?2*textRoom(a,12)+dp(4):textRoom(a,16))));
    }
    private TextView tab(String text,int i){
        TextView b=label(a,text,14,sub);labels.add(b);click(b,()->switchGroup(i));return b;
    }
    private void historyTabs(){
        LinearLayout r=row(a);r.setPadding(ux(23),0,ux(6),0);
        HorizontalScrollView sc=rail(a);LinearLayout types=row(a);sc.addView(types,box(W,M));
        for(int i=0;i<TYPES.length;i++){
            TextView type=tab(TYPES[i],i);type.setMinWidth(ux(78));pad(type,5,0,5,0);
            types.addView(type,marg(W,Math.max(ux(53),textRoom(a,14)+dp(4)),0,0,ux(16),0));
        }
        r.addView(sc,weight(0,M));
        r.addView(button(a,"filter",sub,19,"观看状态筛选",this::byProgress),lin(ux(73),M));
        historyGroups=r;main.addView(r,lin(M,Math.max(ux(84),textRoom(a,14)+dp(10))));
    }
    private void laterTabs(){
        LinearLayout r=row(a);r.setPadding(ux(17),0,ux(13),0);
        r.addView(tab("全部",0),lin(ux(90),M));r.addView(tab("未看完",1),marg(ux(102),M,ux(9),0,0,0));
        fill(r);r.addView(sort,lin(ux(129),M));Glyph arrow=icon(a,"down",sub,12);click(arrow,this::chooseOrder);
        r.addView(arrow,lin(ux(29),M));r.addView(playAll,marg(ux(116),M,ux(11),0,0,0));
        main.addView(r,lin(M,ux(90)));divider(main,0);
    }
    private void starTabs(){
        LinearLayout r=row(a);String[] names={"视频","追番","追剧"};
        for(int i=0;i<3;i++)r.addView(tab(names[i],i),lin(ux(102),M));
        body.addView(r,lin(M,ux(75)));
    }
    private void folderRow(LinearLayout wrap){
        LinearLayout r=folderBar=row(a);r.setBackgroundColor(pale);r.setPadding(0,0,ux(10),0);
        folderHandle=row(a);folderHandle.setPadding(ux(17),0,0,0);click(folderHandle,this::toggleFolder);
        folderArrow=icon(a,"down",sub,16);folderHandle.addView(folderArrow,lin(ux(45),M));
        pad(folderTitle,5,0,3,0);folderHandle.addView(folderTitle,weight(0,M));r.addView(folderHandle,weight(0,M));
        r.addView(playAll,lin(ux(139),M));
        r.addView(button(a,"search",sub,18,"搜索收藏夹",()->showSearch(true)),lin(ux(56),M));
        folderMore=button(a,"more",sub,18,"收藏夹操作",()->folderActions(folder));
        r.addView(folderMore,lin(ux(65),M));wrap.addView(r,lin(M,ux(90)+1));
    }
    private String foldedKey(){return "fav.folded."+lib.user;}
    private String currentKey(){return "fav.folder."+lib.user;}
    private void restoreFold(){
        folded=remote&&lib.yes(foldedKey(),false);restoreSearch=deferred=false;
        if(search.getVisibility()==VISIBLE)showSearch(false);
        updateFolder(false);
    }
    private void toggleFolder(){
        if(!remote||!a.account.logged||!account.equals(lib.user))return;
        folded=!folded;lib.option(foldedKey(),folded);
        if(!folded&&subscriptions.getVisibility()==VISIBLE)showSubscriptions(false);
        if(folded){
            restoreSearch=search.getVisibility()==VISIBLE;
            if(restoreSearch){keyboard(filter,false);filter.clearFocus();search.setVisibility(GONE);}
        }else if(restoreSearch){search.setVisibility(VISIBLE);restoreSearch=false;}
        updateFolder(true);
        if(!folded&&deferred&&remote&&!busy&&folder<folders.size()){
            deferred=false;fetchPage(serial,1);
        }
    }
    private void updateFolder(boolean animate){
        if(!star())return;
        folderArrow.animate().cancel();
        float angle=folded?-90:0;
        if(animate)folderArrow.animate().rotation(angle).setDuration(160).start();
        else folderArrow.setRotation(angle);
        folderHandle.setContentDescription(folded?"展开收藏夹":"收起收藏夹");
        if(android.os.Build.VERSION.SDK_INT>=30)folderHandle.setStateDescription(
            folderTitle.getText()+(folded?"，已收起":"，已展开"));
        folderMore.setVisibility(remote&&folder<folders.size()?VISIBLE:GONE);
        playAll.setVisibility(folded?GONE:VISIBLE);
        out.setVisibility(folded&&(!folders.isEmpty()||error.isEmpty())?GONE:VISIBLE);
        if(animate&&!folded)fade(out);
        beforeFolder.removeAllViews();afterFolder.removeAllViews();
        if(!remote)return;
        // Keep the active row at its server index, with only its contents expanding.
        for(int j=0;j<folderNames.size();j++){
            if(j==folder)continue;
            int index=j;
            LinearLayout r=row(a);r.setPadding(ux(17),0,ux(10),0);
            r.addView(icon(a,"next",sub,16),lin(ux(45),M));
            TextView name=text(a,folderNames.get(j),15,ink);pad(name,5,0,7,0);r.addView(name,weight(0,M));
            int size=folderSizes.get(j);
            if(size>=0)r.addView(label(a,String.valueOf(size),12,muted),lin(W,M));
            r.addView(button(a,"more",sub,18,folderNames.get(j)+"操作",()->folderActions(index)),lin(ux(65),M));
            LinearLayout group=j<folder?beforeFolder:afterFolder;
            r.setContentDescription("展开收藏夹，"+folderNames.get(j));
            click(r,()->selectFolder(index));
            group.addView(r,lin(M,ux(90)));divider(group,12);
        }
    }
    private void folderActions(int index){
        if(!current()||!star()||group!=0||!remote||!a.account.logged||!account.equals(lib.user)
            ||index<0||index>=folders.size())return;
        FavoriteFolder.menu(this,folders.get(index));
    }
    private void createFolder(){
        if(!current()||!star())return;
        if(!a.account.logged){a.login(this::createFolder);return;}
        if(Session.active==null||!account.equals(lib.user))return;
        a.push(new FavoriteFolder.Editor(this,FavoriteFolder.create(),Session.active));
    }
    void folderCreated(long id,String title){
        if(group!=0)switchGroup(0);
        if(id<=0||folders.isEmpty()){reloadFolders();return;}
        if(!folders.contains(id)){
            folders.add(id);folderNames.add(title);folderSizes.add(0);
        }
        // Keep the current selection, expansion, filter and loaded pages.
        updateFolder(false);
    }
    private void reloadFolders(){
        folder=0;folders.clear();folderNames.clear();folderSizes.clear();loadCloud();
    }
    void folderEdited(long id,String title){
        int index=folders.indexOf(id);
        if(index<0)return;
        folderNames.set(index,title);
        if(index==folder)folderTitle.setText(title);
        updateFolder(false);
    }
    void folderDeleted(long id){
        int index=folders.indexOf(id);
        if(index<0)return;
        folders.remove(index);folderNames.remove(index);folderSizes.remove(index);
        if(index==folder){
            folder=0;folded=true;restoreSearch=false;
            lib.p.edit().remove(currentKey()).putBoolean(foldedKey(),true).apply();
            if(search.getVisibility()==VISIBLE)showSearch(false);else filter.setText("");
            loadCloud();
        }else{
            if(index<folder)folder--;
            updateFolder(false);
        }
    }
    private void selectFolder(int index){
        if(!current()||!remote||index<0||index>=folders.size()||!account.equals(lib.user))return;
        if(index==folder){if(folded)toggleFolder();return;}
        if(subscriptions.getVisibility()==VISIBLE)showSubscriptions(false);
        int y=scroll.getScrollY();
        if(index>folder&&!folded)y-=out.getHeight()+(search.getVisibility()==VISIBLE?search.getHeight():0);
        int top=index*(ux(90)+1);
        y=Math.max(0,y);
        int anchor=top<y||top+ux(90)>y+scroll.getHeight()?Math.max(0,top-ux(90)):y;
        folded=restoreSearch=deferred=false;folder=index;
        lib.p.edit().putBoolean(foldedKey(),false).putLong(currentKey(),folders.get(index)).apply();
        if(!filter.getText().toString().isEmpty())filter.setText("");
        if(search.getVisibility()==VISIBLE)showSearch(false);
        loadCloud();
        scroll.post(()->{if(!ended&&folder==index)scroll.scrollTo(0,anchor);});
    }
    private void styleTabs(){
        for(int i=0;i<labels.size();i++){
            TextView t=labels.get(i);boolean on=i==group;t.setSelected(on);t.setTextColor(on?PINK:sub);
            if(history()){
                t.setTextSize(12.6f);t.setBackground(round(on?pinkTint:pale,18));
            }else{
                t.setTypeface(on?android.graphics.Typeface.DEFAULT_BOLD:android.graphics.Typeface.DEFAULT);
                t.setTextSize(later()?13.7f:on?15:14);
            }
        }
    }
    void switchGroup(int n){
        if(star()&&n>0&&!a.account.logged){a.account.prompt(true,()->{if(current())switchGroup(n);});return;}
        if(star()){
            if(search.getVisibility()==VISIBLE)showSearch(false);
            main.setVisibility(n==0?VISIBLE:GONE);
            for(int i=0;i<series.length;i++){
                if(n==i+1&&series[i]==null){
                    MySeriesPage.Shelf page=series[i]=new MySeriesPage.Shelf(this);
                    body.addView(page,weight(M,0));page.select(i);
                }
                if(series[i]!=null)series[i].setVisibility(n==i+1?VISIBLE:GONE);
            }
            group=n;styleTabs();return;
        }
        group=n;if(history()&&n==2)resetRooms();
        if(later()&&remote)loadCloud();else{resetList();draw();}
    }
    void showSearch(boolean show){
        if(show&&!a.account.logged){a.account.prompt(true);return;}
        if(star()&&group!=0)switchGroup(0);
        if(show&&star()&&folded)toggleFolder();
        search.setVisibility(show?VISIBLE:GONE);
        if(show)filter.post(()->{if(current())keyboard(filter,true);});
        else{filter.setText("");keyboard(filter,false);filter.clearFocus();}
    }
    @Override boolean back(){
        if(editor!=null&&editor.editing){editor.finish();return true;}
        if((history()||capable())&&search.getVisibility()==VISIBLE){showSearch(false);return true;}
        if(star()&&group!=0){switchGroup(0);return true;}
        return false;
    }
    private void chooseOrder(){Panels.options(a,"排序方式",SORT,order,i->{
        if(i==order)return;
        order=i;sort.setText(SORT[i]);
        if(later()&&remote)loadCloud();else{resetList();draw();}
    });}
    private void byProgress(){
        Panels.options(a,"观看状态",new String[]{"全部进度","未看完","已看完"},progressMode,i->{progressMode=i;resetList();draw();});
    }
    void resetList(){
        limit=35;
        if(!star())scroll.scrollTo(0,0);
        else if(search.getVisibility()==VISIBLE&&scroll.getScrollY()>folderBar.getTop())
            scroll.scrollTo(0,folderBar.getTop());
    }
    String query(){return filter.getText().toString().trim().toLowerCase(Locale.ROOT);}
    private List<Clip> displayed(){
        if(!a.account.logged||!account.equals(lib.user))return Collections.emptyList();
        List<Clip> source=history()?lib.list(key):cloud;String term=query();
        boolean localOnly=history()&&a.history.localOnly();
        Map<String,Clip> progress=new HashMap<>();
        if(later())for(Clip c:lib.list(Library.HISTORY))progress.put(Library.historyKey(c),c);
        List<Clip> result=new ArrayList<>();
        for(Clip record:source){
            if(laterQuery==null&&!term.isEmpty()&&!(record.title+record.bv+record.author+record.episode).toLowerCase(Locale.ROOT).contains(term))continue;
            Clip c=record;
            if(history()){
                if(localOnly&&!c.watchedHere)continue;
                if(!WatchRecords.matches(c,group))continue;
                if(progressMode==1&&WatchRecords.watched(c)||progressMode==2&&!WatchRecords.watched(c))continue;
            }else if(later()){
                c=Clip.decode(record.encode());WatchRecords.progress(c,record.position,progress.get(Library.historyKey(c)));
                if(group==1&&WatchRecords.watched(c))continue;
            }
            result.add(c);
        }
        if(later()&&laterQuery==null)WatchRecords.sort(result,order);
        return result;
    }
    private void play(){
        List<Clip> selection=displayed();
        long id=remote&&star()&&folder<folders.size()?folders.get(folder):0;
        VideoQueue queue=laterQuery!=null?VideoQueue.uploads(lib.user,selection,laterQuery,pg,more)
            :new VideoQueue(lib.user,selection,id,pg,id>0&&more&&query().isEmpty());
        if(queue.count()==0){toast(a,"当前列表没有可播放的视频");return;}
        a.openQueue(queue,false);
    }
    void refresh(){
        if(star())subscriptions.reload();
        if(history())resetRooms();
        if(history()&&a.account.logged)a.history.read(true);
        else if(star()&&remote)reloadFolders();
        else if(remote)loadCloud();else draw();
    }
    void cloud(){
        if(!a.account.logged){a.account.prompt(true);return;}
        if(history()&&!a.history.enabled()){a.push(new SettingsPage(a,"隐私设置"));return;}
        if(history()){a.history.read(true);return;}
        loadCloud();
    }
    void loadCloud(){
        if(!capable()||!a.account.logged)return;
        if(later()){
            cancelLater();
            laterQuery=new WatchLater(filter.getText().toString(),group==1,order);
        }
        resetList();remote=true;int mark=++serial;pg=1;busy=true;more=deferred=false;error="";cloud.clear();draw();
        String uid=a.account.mid;
        if(key.equals(Library.STAR)&&folders.isEmpty()){
            request(()->Interactions.folders(uid,0),list->{
                if(mark!=serial)return;
                for(int i=0;i<list.length();i++){
                    JSONObject f=list.optJSONObject(i);if(f==null||f.optLong("id")<=0)continue;
                    folders.add(f.optLong("id"));folderNames.add(Clip.or(Clip.field(f,"title"),"收藏夹"));
                    folderSizes.add(f.optInt("media_count",-1));
                }
                if(folders.isEmpty()){busy=false;draw();return;}
                folder=Math.max(0,folders.indexOf(lib.p.getLong(currentKey(),0)));
                if(folded){busy=false;deferred=true;draw();return;}
                fetchPage(mark,1);
            },s->fail(mark,s));
        }else if(star()&&folded){busy=false;deferred=true;draw();}
        else fetchPage(mark,1);
    }
    void fetchPage(int mark,int page){
        if(mark!=serial||ended)return;
        long id=star()?folders.get(folder):0;busy=true;error="";draw();
        WatchLater query=laterQuery;
        java.util.concurrent.Future<?> job=request(()->query==null?VideoQueue.read(id,page):query.read(page),data->{
            if(serial!=mark)return;
            Set<String> known=new HashSet<>();for(Clip c:cloud)known.add(c.key());
            int before=cloud.size();
            for(Clip c:data.items)if(known.add(c.key()))cloud.add(c);
            a.account.saved.apply(id,cloud,android.os.SystemClock.elapsedRealtime(),
                query==null||!query.unfinished&&query.keyword.isEmpty()&&query.order==0);
            pg=Math.max(page,data.through);busy=false;more=data.next&&cloud.size()>before;
            if(query!=null&&query.order<2)limit=Math.max(limit,cloud.size());
            draw();
        },s->fail(mark,s));
        if(query!=null)laterJob=job;
    }
    void fail(int mark,String msg){if(mark==serial){busy=false;error=msg;draw();}}
    void mediaChanged(long id,boolean added){
        if(!remote||!account.equals(lib.user)||!(id==SavedChanges.LATER?later():star()))return;
        if(later()&&(busy||added&&(order!=0||group!=0||!query().isEmpty()))){loadCloud();return;}
        if(star()){
            int index=folders.indexOf(id);
            if(index<0){reloadFolders();return;}
            int size=folderSizes.get(index);
            if(size>=0)folderSizes.set(index,Math.max(0,size+(added?1:-1)));
            if(index!=folder||deferred){updateFolder(false);return;}
        }
        int before=cloud.size();
        a.account.saved.apply(id,cloud,android.os.SystemClock.elapsedRealtime(),
            !later()||order==0&&group==0&&query().isEmpty());
        // Deleting moves the first unseen row onto the last loaded server page.
        if(!added&&more&&!busy&&cloud.size()<before)fetchPage(serial,pg);
        else draw();
    }
    private void removeFavorite(Clip clip){
        if(!current()||!star()||!remote||!account.equals(lib.user)||folder>=folders.size()||!cloud.contains(clip))return;
        Session actor=Session.active;
        long folderId=folders.get(folder);int mark=serial;
        String form=Interactions.removeFavoriteForm(clip,folderId);
        if(form.isEmpty()){toast(a,"未取得收藏信息，请刷新重试");return;}
        new AlertDialog.Builder(a).setTitle("取消收藏")
            .setMessage("从「"+folderNames.get(folder)+"」移除《"+clip.title+"》？其他收藏夹中的视频会保留。")
            .setNegativeButton("取消",null).setPositiveButton("取消收藏",(dialog,which)->{
                if(!current()||actor==null||actor!=Session.active||mark!=serial||!cloud.contains(clip))return;
                Interactions.submit(this,"/x/v3/fav/resource/batch-deal",form,()->{
                    SavedChanges.changed(a,folderId,clip.favoriteId,clip.favoriteType,null);
                    toast(a,"已取消收藏");
                });
            }).show();
    }
    void manage(){
        if(!a.account.logged){a.account.prompt(true);return;}
        if(history()){editor.settings();return;}
        if(later())Panels.options(a,"管理",new String[]{"搜索稍后再看","刷新列表"},-1,i->{
            if(i==0)showSearch(true);else refresh();
        });
    }
    private void resetRooms(){liveRevision++;liveRooms.clear();}
    private void liveBadges(List<Clip> list){
        List<Long> ids=new ArrayList<>();
        for(int i=0;i<Math.min(limit,list.size());i++){
            Clip c=list.get(i);if(!"live".equals(c.kind))continue;
            c.badge=WatchRecords.liveBadge(c,liveRooms.get(c.mid));
            if(c.mid>0&&!liveRooms.containsKey(c.mid)&&ids.size()<30){
                ids.add(c.mid);liveRooms.put(c.mid,null);
            }
        }
        if(!current()||ids.isEmpty()||!a.history.enabled())return;
        int rev=liveRevision;
        request(()->Bili.liveStatus(ids),data->{
            if(rev!=liveRevision||data==null||!a.history.enabled())return;
            for(long mid:ids)liveRooms.put(mid,data.optJSONObject(""+mid));
            if(current())draw();
        },ignored->{/* Retain the last history status on a network error. */});
    }
    @Override void onForeground(){
        if(star())subscriptions.refreshIfChanged();
        if(history()){resetRooms();a.history.refreshLiveIfVisible();}
        draw();
    }
    @Override void accountChanged(){
        if(!account.equals(lib.user)){
            if(editor!=null)editor.reset();
            if(later())cancelLater();
            resetRooms();
            account=lib.user;serial++;cloud.clear();folders.clear();folderNames.clear();folderSizes.clear();folder=0;busy=more=false;
            remote=capable()&&a.account.logged;error="";
            for(int i=0;i<series.length;i++)if(series[i]!=null){body.removeView(series[i]);series[i]=null;}
            group=0;progressMode=order=0;sort.setText(SORT[0]);
            if(search.getVisibility()==VISIBLE)showSearch(false);else filter.setText("");
            if(star()){restoreFold();showSubscriptions(false);subscriptions.reload();}
            if(capable()&&a.account.logged)loadCloud();
        }
        draw();
    }
    void refreshStatus(){if(!ended&&history())draw();}
    void draw(){
        int y=scroll.getScrollY();out.removeAllViews();styleTabs();
        String term=query();boolean history=history();int count=0;String last="";
        boolean disabled=history&&!a.history.enabled();
        banner.setVisibility(a.account.logged?GONE:VISIBLE);
        main.setVisibility(a.account.logged&&(!star()||group==0)?VISIBLE:GONE);
        if(history)sync.setText(a.account.logged?a.history.status():"");
        if(!a.account.logged)return;
        filter.setHint(history?"搜索历史记录":star()?"搜索收藏夹":"搜索稍后再看");
        boolean retryPage=later()&&more&&!error.isEmpty()&&!cloud.isEmpty();
        if(remote&&!error.isEmpty()&&!retryPage)out.addView(state(a,error,"重试",this::loadCloud),lin(M,dp(155)));
        List<Clip> list=displayed();playAll.setEnabled(!list.isEmpty());playAll.setAlpha(list.isEmpty()?.48f:1f);
        if(history){liveBadges(list);editor.startRows(list);}
        if(star()){
            folderTitle.setText(folder<folderNames.size()?folderNames.get(folder):busy?"加载中…":"我的收藏夹");
            updateFolder(false);
        }
        long now=System.currentTimeMillis()/1000;
        String today=date(now),yesterday=date(now-86400);
        for(Clip c:list){
            if(count>=limit)break;count++;
            if(history){
                String day=date(c.recorded);if(day.equals(today))day="今天";else if(day.equals(yesterday))day="昨天";
                if(!day.equals(last)){
                    TextView header=text(a,day,12.6f,ink);pad(header,12,0,0,0);out.addView(header,lin(M,ux(54)));last=day;
                }
                out.addView(editor.card(c,term),lin(M,W));
                continue;
            }
            Runnable remove=star()&&remote?()->removeFavorite(c):null;
            View v=Cards.horizontal(a,c,later()?Cards.LATER:star()?Cards.FAVORITE:Cards.RELATED,term,0,null,remove);
            if(remove==null)v.setOnLongClickListener(b->{
                if(later())Interactions.confirm(this,"从稍后再看中移除？","移除",()->Interactions.later(a,c,false));
                else Panels.share(a,c);
                return true;
            });out.addView(v,lin(M,W));
        }
        if(history)editor.endRows();
        if(count<list.size())PagingFooter.add(out,"加载更多",14,sub,52,()->{limit+=30;draw();});
        else if(busy||history&&a.history.working())out.addView(busy(a),lin(M,dp(65)));
        else if(retryPage)out.addView(state(a,error,"重试",()->fetchPage(serial,pg+1)),lin(M,dp(95)));
        else if(history&&!a.history.localOnly()&&a.history.next()||remote&&more){
            PagingFooter.add(out,count==0?"查看更早的记录":"加载更多",14,sub,52,()->{if(history)a.history.read(false);else fetchPage(serial,pg+1);});
        }else if(count==0&&(!remote||error.isEmpty())){
            String empty=!term.isEmpty()?"没有匹配的记录":history&&group>0?"暂时没有"+TYPES[group]+"记录":later()&&group==1?"没有未看完的视频":"这里还什么都没有呢～";
            if(history&&a.history.localOnly()&&term.isEmpty()&&group==0&&progressMode==0)
                out.addView(state(a,"暂无本机观看记录","查看全部记录",()->{a.history.localOnly(false);resetList();draw();}),lin(M,dp(245)));
            else if(disabled&&term.isEmpty()&&group==0&&progressMode==0)
                out.addView(state(a,"观看历史已关闭","前往隐私设置",this::cloud),lin(M,dp(245)));
            else out.addView(state(a,empty,"去首页",a::home),lin(M,dp(245)));
        }else if(count>0)out.addView(label(a,"没有更多了",12,muted),lin(M,dp(54)));
        if(y>0&&!star())scroll.post(()->{if(!ended&&scroll.getScrollY()==0)scroll.scrollTo(0,y);});
    }
}
