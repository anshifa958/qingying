package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.Future;
import org.json.*;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.Clip.*;
import static android.view.Gravity.*;

/** All labels and published/upcoming states use the service's calendar, including the current day. */
final class SchedulePage extends Page {
    private static final String[] LABELS={"全部","番剧","国创"},TYPES={"1,4","1","4"};
    private final TextView filter;
    private final HorizontalScrollView days;
    private final PullScroll list;
    private final LinearLayout dates,items;
    private List<Day> schedule=Collections.emptyList();
    private final List<TextView> weekdays=new ArrayList<>();
    private String preferred="";
    private int mode,stamp;
    private Future<?> running;
    static final class Event {
        final Catalog.Item item;
        final String time,episode,picture;
        final boolean released,late;
        Event(Catalog.Item item,JSONObject e){
            this.item=item;
            time=field(e,"pub_time");
            released=e.optInt("published")==1;
            late=e.optInt("delay")!=0;
            episode=late?or(field(e,"delay_reason"),"延期更新"):or(field(e,"pub_index"),released?"已更新":"即将更新");
            picture=Clip.norm(or(field(e,"square_cover"),item.clip.cover));
        }
    }
    static final class Day {
        final String date,week;
        final boolean today;
        final List<Event> events=new ArrayList<>();
        Day(JSONObject d){
            date=field(d,"date");today=d.optInt("is_today")==1;
            int which=d.optInt("day_of_week");
            week=which<1||which>7?"":String.valueOf("一二三四五六日".charAt(which-1));
        }
    }
    static List<Day> parse(JSONArray days){
        ArrayList<Day> out=new ArrayList<>();
        if(days==null)return out;
        for(int i=0;i<days.length();i++){
            JSONObject d=days.optJSONObject(i);if(d==null)continue;
            Day day=new Day(d);if(day.date.isEmpty())continue;
            JSONArray episodes=d.optJSONArray("episodes");
            if(episodes!=null)for(int j=0;j<episodes.length();j++){
                JSONObject ep=episodes.optJSONObject(j);Catalog.Item c=Catalog.item(ep,false);
                if(c!=null)day.events.add(new Event(c,ep));
            }
            out.add(day);
        }
        return out;
    }
    SchedulePage(MainActivity a){
        super(a);LinearLayout body=col(a);addView(body,box(M,M));
        LinearLayout top=row(a);top.addView(button(a,"back",sub,23,"返回",a::pop),lin(ux(107),M));
        top.addView(text(a,"时间表",16,ink),weight(0,M));
        LinearLayout pick=row(a);pad(pick,12,0,12,0);filter=text(a,LABELS[0],14,ink);
        pick.addView(filter);pick.addView(icon(a,"filter",sub,18),lin(dp(23),M));
        click(pick,()->Panels.options(a,"筛选时间表",LABELS,mode,n->{
            if(n==mode)return;mode=n;filter.setText(LABELS[n]);load();
        }));
        top.addView(pick,lin(W,M));body.addView(top,lin(M,ux(88)));
        days=rail(a);dates=row(a);days.addView(dates,box(W,M));body.addView(days,lin(M,ux(112)));
        divider(body,0);
        list=new PullScroll(a);LinearLayout content=col(a);list.setup(content,0,this::load);
        items=col(a);content.addView(items,lin(M,W));list.addView(content);
        body.addView(list,weight(M,0));load();
    }
    private void load(){
        int marker=++stamp;
        if(running!=null)running.cancel(true);
        dates.removeAllViews();weekdays.clear();items.removeAllViews();items.addView(busy(a),lin(M,dp(190)));
        String url="/pgc/web/timeline?types="+TYPES[mode]+"&before=7&after=7";
        running=request(()->{
            List<Day> data=parse(Bili.get(url).optJSONArray("result"));
            if(data.isEmpty())throw new Bili.Problem("暂无排期");
            return data;
        },data->{
            if(marker!=stamp)return;
            schedule=data;int current=0,previous=-1;
            for(int i=0;i<data.size();i++){
                int index=i;Day d=data.get(i);if(d.today)current=i;if(preferred.equals(d.date))previous=i;
                LinearLayout cell=col(a);cell.setGravity(CENTER_HORIZONTAL);
                View dot=space(a);dot.setBackground(round(d.today?PINK:CLEAR,3));cell.addView(dot,lin(dp(4),dp(4)));
                cell.addView(label(a,d.date,12,ink),lin(M,ux(45)));
                TextView day=label(a,d.week,13,ink);weekdays.add(day);cell.addView(day,lin(ux(54),ux(54)));
                click(cell,()->show(index,true));dates.addView(cell,lin(ux(90),M));
            }
            show(previous>=0?previous:current,false);
        },s->{if(marker==stamp){items.removeAllViews();items.addView(state(a,s,"重试",this::load),lin(M,dp(240)));}});
    }
    private void show(int index,boolean animate){
        Day d=schedule.get(index);preferred=d.date;
        for(int i=0;i<weekdays.size();i++){
            TextView t=weekdays.get(i);t.setBackground(round(i==index?PINK:CLEAR,24));t.setTextColor(i==index?WHITE:ink);
            dates.getChildAt(i).setSelected(i==index);
        }
        days.post(()->{
            if(ended||index>=dates.getChildCount()||!d.date.equals(preferred))return;
            View target=dates.getChildAt(index);int x=target.getLeft()+(target.getWidth()-days.getWidth())/2;
            if(animate)days.smoothScrollTo(x,0);else days.scrollTo(x,0);
        });
        list.scrollTo(0,0);items.removeAllViews();
        if(d.events.isEmpty()){items.addView(label(a,"这一天暂无更新",14,muted),lin(M,dp(188)));return;}
        String last="";boolean divider=false;gap(items,6);
        for(Event e:d.events){
            if(d.today&&!e.released&&!divider){
                divider=true;LinearLayout line=row(a);pad(line,12,10,12,12);
                for(int i=0;i<2;i++){
                    if(i==1){TextView t=label(a,"即将更新",12,PINK);pad(t,9,0,9,0);line.addView(t);}
                    View hair=space(a);hair.setBackgroundColor(PINK);line.addView(hair,weight(0,1));
                }
                items.addView(line,lin(M,W));
            }
            LinearLayout line=row(a);line.setGravity(TOP);pad(line,12,6,12,6);
            line.addView(text(a,last.equals(e.time)?"":e.time,11.5f,e.released?muted:ink),lin(ux(78),ux(36)));
            last=e.time;
            ImageView pic=Photos.make(a,e.picture);cut(pic,5);line.addView(pic,lin(ux(113),ux(113)));
            LinearLayout col=col(a);pad(col,12,0,0,0);
            col.addView(multi(text(a,e.item.clip.title,14,ink),2),lin(M,W));gap(col,6);
            col.addView(multi(text(a,e.episode,12.5f,e.released&&!e.late?PINK:muted),2),lin(M,W));
            line.addView(col,weight(0,W));click(line,()->e.item.open(a));items.addView(line,lin(M,W));
        }
    }
}
