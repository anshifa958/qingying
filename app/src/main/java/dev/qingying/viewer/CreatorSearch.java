package dev.qingying.viewer;

import android.net.Uri;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.Future;
import static dev.qingying.viewer.Ui.*;

/** Space search is scoped to this author. It does not add anything to the global search history. */
final class CreatorSearch extends Page {
    private final long mid;
    private final String name;
    private final EditText input;
    private final TabStrip tabs;
    private final ScrollView scroll;
    private final LinearLayout results;
    private final Set<String> seen=new HashSet<>();
    private Future<?> pending;
    private CreatorFeed videos;
    private String query="",offset="";
    private int stamp;
    CreatorSearch(MainActivity a,long mid,String name){
        super(a);this.mid=mid;this.name=name;
        LinearLayout body=col(a);addView(body,box(M,M));
        LinearLayout bar=row(a);body.addView(bar,lin(M,dp(53)));
        bar.addView(button(a,"back",sub,21,"返回",a::pop),lin(dp(49),M));
        input=new EditText(a);input.setSingleLine(true);input.setTextColor(ink);
        input.setHint("搜索"+name+"的视频、动态");input.setHintTextColor(muted);
        input.setTextSize(14);input.setBackground(round(pale,23));pad(input,15,0,13,0);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((v,action,event)->{run();return true;});
        bar.addView(input,weight(0,dp(36)));
        TextView find=label(a,"搜索",14,accentText);click(find,this::run);bar.addView(find,lin(dp(60),M));
        tabs=new TabStrip(a,new String[]{"视频","动态"},0,false,0,this::select);
        body.addView(tabs,lin(M,dp(40)));divider(body,0);
        scroll=scroll(a);results=col(a);scroll.addView(results);body.addView(scroll,weight(M,0));
        clear();input.post(()->{if(current())keyboard(input,true);});
    }
    private void clear(){
        results.removeAllViews();scroll.scrollTo(0,0);
        results.addView(multi(label(a,"搜索"+name+"的视频、动态",14,muted),2),lin(M,dp(225)));
    }
    private void select(int i){tabs.select(i,true);run();}
    private void run(){
        if(pending!=null)pending.cancel(true);
        query=input.getText().toString().trim();stamp++;offset="";seen.clear();clear();
        if(query.isEmpty())return;
        keyboard(input,false);input.clearFocus();results.removeAllViews();
        videos=new CreatorFeed(mid,name,null,false,query);load(1);
    }
    private void load(int page){
        int mark=stamp;View wait=busy(a);results.addView(wait,lin(M,dp(78)));
        Bili.Failure fail=s->{
            if(mark!=stamp)return;results.removeView(wait);
            LinearLayout retry=col(a);results.addView(retry,lin(M,W));
            retry.addView(state(a,s,"重试",()->{results.removeView(retry);load(page);}),lin(M,dp(182)));
        };
        int before=seen.size();
        if(tabs.selected==0){
            CreatorFeed selected=videos;
            pending=request(()->selected.read(page),batch->{
                if(mark!=stamp)return;results.removeView(wait);
                for(Clip c:batch.items)if(seen.add(c.key()))
                    results.addView(Cards.horizontal(a,c,Cards.RELATED,query,0),lin(M,W));
                finish(page,batch.next&&seen.size()>before);
            },fail);
        }else{
            String path="/x/polymer/web-dynamic/v1/feed/space/search?host_mid="+mid+"&keyword="+Uri.encode(query)
                +"&page="+page+"&offset="+Uri.encode(offset);
            pending=request(()->Bili.get(path).getJSONObject("data"),data->{
                if(mark!=stamp)return;results.removeView(wait);
                JSONArray list=data.optJSONArray("items");
                for(int i=0;list!=null&&i<list.length();i++){
                    JSONObject item=list.optJSONObject(i);
                    if(item!=null&&seen.add(Clip.field(item,"id_str")))results.addView(new PostCard(this,item,false),lin(M,W));
                }
                offset=Clip.field(data,"offset");finish(page,data.optBoolean("has_more")&&seen.size()>before);
            },fail);
        }
    }
    private void finish(int page,boolean more){
        if(more)PagingFooter.add(results,"加载更多",13,sub,52,()->load(page+1));
        else results.addView(label(a,seen.isEmpty()?"没有找到相关内容":"没有更多了",13,muted),lin(M,dp(90)));
    }
    @Override void close(){keyboard(input,false);super.close();}
}
