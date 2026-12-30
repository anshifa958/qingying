package dev.qingying.viewer;

import android.app.*;
import org.json.*;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class SearchPage extends Page{
    final EditText input;
    final Glyph clear;
    final FrameLayout content;
    final LinearLayout body;
    final ScrollView sc;
    final LinearLayout nav;
    final TabStrip tabs;
    final Glyph filter;
    final String[] kinds={"综合","番剧","直播","用户","影视","专栏"};
    List<String> hot=new ArrayList<>();
    int version;
    boolean replacing,results,allHistory,loadingHot,hotFailed;
    String keyword="";
    private String account;

    Future<?> currentQuery,hotRequest;
    Runnable debounce;
    FrameLayout panel;
    int[] selected={0,0,0,0};
    static final String[] ORDER={"","pubdate","click","dm"};
    static final int[] ZONES={0,167,1,3,129,4,36,188,160,119,155,181,5,202,211,217};
    static final String[][] CHOICES={{"默认排序","新发布","播放多","弹幕多"},{"不限","最近一天","最近一周","最近半年"},{"不限","0–10分钟","10–30分钟","30–60分钟","60分钟+"},{"不限","国创","动画","音乐","舞蹈","游戏","知识","科技","生活","鬼畜","时尚","影视","娱乐","资讯","美食","动物"}};
    SearchPage(MainActivity a,String initial){
        super(a);account=lib.user;LinearLayout root=col(a);addView(root,box(M,M));
        LinearLayout top=row(a);
        top.addView(button(a,"prev",sub,20,"返回",a::goBack),lin(ux(71),M));
        LinearLayout field=row(a);field.setBackground(outline(paper,21,muted,1));pad(field,10,0,3,0);
        field.addView(icon(a,"search",sub,16),lin(ux(34),M));
        input=new EditText(a);input.setHint("搜索视频、番剧或up主");input.setHintTextColor(sub);input.setTextColor(ink);
        input.setTextSize(15);input.setBackground(null);input.setSingleLine(true);input.setIncludeFontPadding(false);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        pad(input,3,0,0,0);field.addView(input,weight(0,M));
        clear=button(a,"close",muted,14,"清空搜索",()->{input.setText("");keyboard(input,true);});
        clear.setVisibility(GONE);field.addView(clear,lin(ux(54),M));
        top.addView(field,weight(0,ux(64)));
        TextView send=label(a,"搜索",16,PINK);click(send,()->submit(input.getText().toString()));top.addView(send,lin(ux(120),M));
        root.addView(top,lin(M,ux(94)));
        nav=row(a);tabs=new TabStrip(a,kinds,0,false,0,this::category);
        nav.addView(tabs,weight(0,M));filter=button(a,"filter",sub,20,"筛选",this::showFilters);
        nav.addView(filter,lin(ux(88),M));nav.setVisibility(GONE);
        root.addView(nav,lin(M,ux(75)));
        content=new FrameLayout(a);root.addView(content,weight(M,0));
        sc=scroll(a);body=col(a);sc.addView(body);content.addView(sc,box(M,M));
        input.setOnEditorActionListener((v,action,event)->{
            if(action==EditorInfo.IME_ACTION_SEARCH||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){submit(input.getText().toString());return true;}return false;
        });
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){clear.setVisibility(s.length()==0?GONE:VISIBLE);if(!replacing)edit(s.toString().trim());}
        });
        input.setOnClickListener(v->{if(results)edit(input.getText().toString().trim());});
        if(initial!=null&&!initial.trim().isEmpty())submit(initial);
        else {home();post(()->{if(current())keyboard(input,true);});}
    }
    @Override void accountChanged(){
        if(account.equals(lib.user))return;
        account=lib.user;interrupt();
        if(hotRequest!=null)hotRequest.cancel(true);
        loadingHot=hotFailed=allHistory=false;
        hot=new ArrayList<>();clearResults();keyword="";
        Arrays.fill(selected,0);replacing=true;input.setText("");replacing=false;
        home();
    }
    void interrupt(){
        ++version;
        if(currentQuery!=null)currentQuery.cancel(true);
        if(debounce!=null)removeCallbacks(debounce);
        dismissPanel();
    }
    void reset(boolean showTabs){
        followButtons.clear();
        body.removeAllViews();sc.scrollTo(0,0);nav.setVisibility(showTabs?VISIBLE:GONE);
        if(!showTabs)sc.setBackgroundColor(paper);
        results=showTabs;
    }
    void edit(String term){
        interrupt();reset(false);
        if(term.isEmpty()){home();return;}
        int v=version;
        debounce=()->{
            if(ended||v!=version)return;
            if(!Clip.find(term).isEmpty()){suggestions(term,Arrays.asList(term));return;}
            currentQuery=request(()->Bili.suggest(term),words->{if(version==v)suggestions(term,words);},s->{if(version==v)suggestions(term,Collections.emptyList());});
        };
        postDelayed(debounce,230);
    }
    void suggestions(String term,List<String> items){
        body.removeAllViews();List<String> words=new ArrayList<>(items);
        if(words.isEmpty())words.add(term);
        for(String word:words){
            TextView t=text(a,mark(word,term,false),14,ink);pad(t,12,0,12,0);
            click(t,()->submit(word));body.addView(t,lin(M,ux(81)));divider(body,12);
        }
    }
    LinearLayout heading(String title){
        LinearLayout bar=row(a);pad(bar,12,0,8,0);bar.addView(strong(text(a,title,13.87f,ink)),weight(0,M));body.addView(bar,lin(M,ux(66)));return bar;
    }
    private void hotRows(){
        for(int i=0;i<hot.size();i+=2){
            LinearLayout line=row(a);
            for(int k=0;k<2;k++){
                if(k==1)line.addView(space(a),lin(ux(43),1));
                if(i+k>=hot.size()){line.addView(space(a),weight(0,1));continue;}
                String w=hot.get(i+k);TextView cell=text(a,w,13.87f,ink);
                click(cell,()->submit(w));
                line.addView(cell,weight(0,M));
            }
            body.addView(line,marg(M,ux(67),ux(23),0,ux(23),0));
        }
    }

    static final class HistoryTags extends TagFlow{
        HistoryTags(android.content.Context context){super(context);}
        void addWord(String word,Runnable search,Runnable remove){
            TextView tag=text(getContext(),word,13,ink);tag.setBackground(round(pale,4));
            pad(tag,8,0,8,0);tag.setMinHeight(dp(30));
            click(tag,search);
            tag.setOnLongClickListener(v->{remove.run();return true;});
            addView(tag,new LayoutParams(W,W));
        }
    }
    private void history(){
        List<String> recent=lib.terms();
        if(recent.isEmpty())return;
        gap(body,12);
        LinearLayout bar=heading("搜索历史");
        if(recent.size()>6)bar.addView(button(a,allHistory?"up":"down",muted,15,allHistory?"收起搜索历史":"展开搜索历史",
            ()->{allHistory=!allHistory;home();}),lin(dp(34),M));
        bar.addView(button(a,"trash",muted,16,"清空搜索历史",()->new AlertDialog.Builder(a).setTitle("确定清空搜索历史？")
            .setNegativeButton("取消",null).setPositiveButton("清空",(d,w)->{lib.clear("terms");allHistory=false;home();}).show()),lin(dp(34),M));
        HistoryTags tags=new HistoryTags(a);
        for(String word:recent.subList(0,allHistory?recent.size():Math.min(recent.size(),6)))
            tags.addWord(word,()->submit(word),()->{lib.remember(word,false);home();});
        body.addView(tags,marg(M,W,dp(12),dp(5),dp(12),dp(16)));
    }
    void home(){
        reset(false);
        LinearLayout bar=heading("bilibili热搜");
        bar.addView(button(a,"refresh",muted,15,"刷新热搜",this::refreshHot),lin(dp(36),M));
        if(!hot.isEmpty())hotRows();
        else if(hotFailed){
            TextView retry=label(a,"热搜暂不可用，点击重试",13,muted);
            click(retry,this::refreshHot);body.addView(retry,lin(M,dp(60)));
        }
        else{
            body.addView(busy(a),lin(M,dp(86)));
            if(!loadingHot){
                loadingHot=true;String owner=account;
                hotRequest=request(Bili::trends,items->showHot(owner,items),why->showHot(owner,Collections.emptyList()));
            }
        }
        history();
    }
    private void refreshHot(){hot=new ArrayList<>();hotFailed=false;home();}
    private void showHot(String owner,List<String> items){
        if(!account.equals(owner))return;
        loadingHot=false;hot=items;hotFailed=items.isEmpty();
        if(!results&&input.getText().toString().trim().isEmpty())home();
    }
    void submit(String s){
        String q=s.trim();if(q.isEmpty()){keyboard(input,true);return;}
        interrupt();keyboard(input,false);input.clearFocus();replacing=true;input.setText(q);input.setSelection(input.length());replacing=false;
        if(q.matches("https://b23\\.tv/[A-Za-z0-9]{1,32}")){a.resolve(q);return;}
        if(!q.equals(keyword)){Arrays.fill(selected,0);clearResults();}
        keyword=q;lib.remember(q,true);category(0);
    }
    final SearchResults[] first=new SearchResults[kinds.length];
    final Map<Long,Integer> relations=new HashMap<>();
    final Map<Long,Interactions.FollowControl> followButtons=new HashMap<>();
    @Override void relationChanged(long mid,int action){
        if(action==7)return;
        relations.put(mid,action==5?128:action==1?2:0);
        Interactions.FollowControl control=followButtons.get(mid);
        if(control!=null)control.relationChanged(this,mid,action);
    }
    final long[] fetched=new long[kinds.length];
    final Set<String> seen=new HashSet<>();
    List<String> refinements=Collections.emptyList();
    String extra="";
    void clearResults(){
        Arrays.fill(first,null);relations.clear();seen.clear();extra="";refinements=Collections.emptyList();
    }
    void category(int ix){
        interrupt();reset(true);tabs.select(ix,true);filter.setVisibility(ix==0?VISIBLE:GONE);keyboard(input,false);
        sc.setBackgroundColor(ix==2?back:paper);seen.clear();
        if(first[ix]!=null&&android.os.SystemClock.elapsedRealtime()-fetched[ix]<60000){
            display(first[ix],ix,1);return;
        }
        if(first[ix]!=null){first[ix]=null;relations.clear();}
        // Skip intermediate tabs when a quick sequence of taps changes the destination.
        int stamp=version;
        debounce=()->{if(!ended&&version==stamp)load(1);};
        postDelayed(debounce,100);
    }
    long since(long until){return selected[1]==0?0:until-86400L*new int[]{0,1,7,183}[selected[1]];}
    String params(){
        String filter="";
        if(selected[0]>0)filter+="&order="+ORDER[selected[0]];
        if(selected[2]>0)filter+="&duration="+selected[2];
        if(selected[3]>0)filter+="&rid="+ZONES[selected[3]];
        if(!extra.isEmpty())filter+="&extra_word="+Uri.encode(extra);
        if(selected[1]>0){long now=System.currentTimeMillis()/1000;filter+="&pubtime_begin_s="+since(now)+"&pubtime_end_s="+now;}
        return filter;
    }
    private void refine(){
        if(refinements.isEmpty())return;
        HorizontalScrollView strip=rail(a);LinearLayout line=row(a);strip.addView(line);pad(line,12,0,6,0);
        List<String> words=new ArrayList<>(refinements);words.add(0,"");
        for(String word:words){
            TextView tag=label(a,word.isEmpty()?"全部":word,12,word.equals(extra)?PINK:sub);
            tag.setBackground(round(pale,4));pad(tag,15,0,15,0);
            click(tag,()->{if(!extra.equals(word)){extra=word;first[0]=null;category(0);}});
            line.addView(tag,marg(W,dp(27),0,dp(6),dp(7),dp(6)));
            if(word.equals(extra)&&!word.isEmpty())strip.post(()->strip.scrollTo(Math.max(0,tag.getLeft()-dp(24)),0));
        }
        body.addView(strip,lin(M,W));
    }
    void load(int page){
        int stamp=version,kind=tabs.selected;String term=keyword;
        Clip direct=Clip.fromInput(term);
        if(kind==0&&direct!=null){
            View ring=busy(a);body.addView(ring,lin(M,dp(125)));
            String user=lib.user;
            currentQuery=request(()->direct.episodeId>0?SeasonPage.linkedEpisode(user,direct.episodeId).current():Bili.detail(direct.bv),c->{
                if(stamp!=version)return;body.removeView(ring);c.select(direct.page-1);c.explicitPage=direct.explicitPage;
                Cards.batch(a,body,Collections.singletonList(c),Cards.SEARCH,term,0);
            },s->{if(stamp==version){body.removeView(ring);offline(s,1);}});return;
        }
        View loading=busy(a);body.addView(loading,lin(M,dp(page==1?150:49)));
        String query=kind==0?params():"";
        currentQuery=request(()->Bili.search(term,kind,page,query),data->{
            if(stamp!=version)return;body.removeView(loading);
            if(page==1){
                first[kind]=data;fetched[kind]=android.os.SystemClock.elapsedRealtime();
                if(kind==0&&extra.isEmpty()&&!data.refinements.isEmpty())refinements=data.refinements;
            }
            display(data,kind,page);
        },why->{if(stamp==version){body.removeView(loading);offline(why,page);}});
    }
    void display(SearchResults result,int kind,int page){
        if(page==1){
            if(kind==0&&(!result.entries.isEmpty()||!extra.isEmpty()))refine();
            if(kind==2&&!result.entries.isEmpty()){
                String count=result.total>99?"99+":""+result.total;
                TextView title=text(a,"全部直播间"+(result.total>0?" ("+count+")":""),14,ink);
                pad(title,12,0,12,0);body.addView(title,lin(M,dp(42)));
            }
        }
        int before=seen.size();
        List<SearchResults.Entry> entries=new ArrayList<>(result.entries);
        boolean filtered=kind==0&&!Arrays.equals(selected,new int[4]);
        if(filtered){
            int length=selected[2];int[] limits={0,600,1800,3600,Integer.MAX_VALUE};
            long after=since(System.currentTimeMillis()/1000);
            entries.removeIf(e->!"video".equals(e.clip.kind)
                ||length>0&&(e.clip.duration<limits[length-1]||e.clip.duration>=limits[length])
                ||e.clip.published>0&&e.clip.published<after);
            if(selected[0]==1)entries.sort((x,y)->Long.compare(y.clip.published,x.clip.published));
            if(selected[0]==2)entries.sort((x,y)->Long.compare(y.clip.views,x.clip.views));
            if(selected[0]==3)entries.sort((x,y)->Long.compare(y.clip.dm,x.clip.dm));
        }
        SearchCards cards=new SearchCards(this);
        List<SearchResults.Entry> rooms=new ArrayList<>();
        boolean featured=kind==0&&page==1;
        for(SearchResults.Entry e:entries){
            if(!seen.add(e.key()))continue;
            switch(e.clip.kind){
                case "creator":cards.user(e,featured);featured=false;break;
                case "season":cards.season(e);break;
                case "live":
                    if(kind==2)rooms.add(e);else body.addView(cards.room(e),marg(M,W,dp(12),dp(8),dp(12),dp(8)));
                    break;
                case "article":cards.article(e);break;
                default:body.addView(Cards.horizontal(a,e.clip,Cards.SEARCH,keyword,0),lin(M,W));
            }
        }
        cards.rooms(rooms);cards.bindFollows();
        if(seen.size()==before){
            if(filtered&&page==1)body.addView(state(a,"本页没有符合筛选条件的视频","重置筛选",()->{
                Arrays.fill(selected,0);first[0]=null;category(0);
            }),lin(M,dp(185)));
            else if(page==1)body.addView(state(a,"未找到相关"+(kind==0?"内容":kinds[kind]),null,null),lin(M,dp(190)));
            if(!filtered||result.entries.isEmpty()){
                if(page>1)body.addView(label(a,"没有更多了",13,muted),lin(M,dp(55)));
                return;
            }
        }
        if(result.more)PagingFooter.add(body,"加载更多",14,sub,54,()->load(page+1));
    }
    void offline(String why,int page){
        int current=tabs.selected;
        if(page>1){TextView retry=label(a,why+" · 点按重试",13,sub);click(retry,()->{body.removeView(retry);load(page);});body.addView(retry,lin(M,dp(54)));return;}
        body.addView(state(a,why,"重试",()->category(current)),lin(M,dp(195)));
        if(current==3&&first[0]!=null){
            Set<Long> people=new LinkedHashSet<>();
            for(SearchResults.Entry e:first[0].entries){
                Clip c=e.clip;if(!"video".equals(c.kind)||c.mid<=0||!people.add(c.mid))continue;
                if(people.size()==1)heading("综合结果中的 UP 主");
                LinearLayout line=row(a);pad(line,12,0,12,0);ImageView avatar=Photos.make(a,c.avatar);cut(avatar,22);
                line.addView(avatar,lin(dp(41),dp(41)));TextView name=text(a,c.author,14,ink);pad(name,10,0,0,0);line.addView(name,weight(0,M));
                click(line,()->Personal.author(a,c));body.addView(line,lin(M,dp(62)));divider(body,64);
            }
        }
    }
    void showFilters(){
        if(panel!=null){dismissPanel();return;}
        keyboard(input,false);panel=new FrameLayout(a);panel.setBackgroundColor(0x88000000);
        panel.setOnClickListener(v->dismissPanel());content.addView(panel,box(M,M));
        ScrollView sc=new ScrollView(a){
            @Override protected void onMeasure(int w,int h){
                int limit=MeasureSpec.getSize(h)*4/5;
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(limit,MeasureSpec.AT_MOST));
            }
        };
        sc.setVerticalScrollBarEnabled(false);sc.setBackgroundColor(paper);sc.setClickable(true);
        LinearLayout list=col(a);pad(list,12,5,12,12);sc.addView(list);
        String[] headings={"排序方式","发布时间","内容时长","内容分区"};
        int gap=ux(12),minimum=dp(64);
        android.graphics.Paint paint=label(a,"",12.25f,sub).getPaint();
        for(String[] group:CHOICES)for(String option:group)
            minimum=Math.max(minimum,(int)Math.ceil(paint.measureText(option))+dp(6));
        int cell=minimum+gap;
        for(int i=0;i<CHOICES.length;i++){
            list.addView(text(a,headings[i],13,ink),lin(M,Math.max(ux(68),textRoom(a,13)+dp(6))));
            TileGrid choices=new TileGrid(a,gap,ux(18),w->Math.min(4,(w+gap)/cell));
            for(int j=0;j<CHOICES[i].length;j++){
                int x=i,y=j;
                TextView b=label(a,CHOICES[x][y],12.25f,selected[x]==y?PINK:sub);b.setBackground(round(pale,5));
                b.setMinHeight(Math.max(ux(50),textRoom(a,12.25f)+dp(6)));
                click(b,()->{selected[x]=y;first[0]=null;dismissPanel();category(0);});
                choices.addView(b);
            }
            list.addView(choices,marg(M,W,0,0,0,ux(18)));
        }
        panel.addView(sc,box(M,W));
        sc.setAlpha(.4f);sc.setTranslationY(-ux(32));sc.animate().translationY(0).alpha(1).setDuration(195).start();filter.tint(PINK);
    }
    void dismissPanel(){if(panel!=null){content.removeView(panel);panel=null;}filter.tint(Arrays.equals(selected,new int[4])?sub:PINK);}
    @Override boolean back(){
        if(panel!=null){dismissPanel();return true;}
        if(!results&&input.length()>0&&!keyword.isEmpty()){submit(keyword);return true;}
        if(results&&tabs.selected>0){category(0);return true;}
        if(results){keyword="";input.setText("");keyboard(input,true);return true;}
        return false;
    }
    @Override void close(){interrupt();super.close();}
}
