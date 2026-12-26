package dev.qingying.viewer;

import android.graphics.drawable.GradientDrawable;
import android.widget.*;
import android.view.*;
import java.util.*;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** One visible batch of results, including a single relation lookup for its creator rows. */
final class SearchCards {
    private final SearchPage page;
    private final MainActivity a;
    private final LinearLayout body;
    private final String term;
    private final int version;
    private final Map<Clip,TextView> follow=new LinkedHashMap<>();
    SearchCards(SearchPage page){
        this.page=page;a=page.a;body=page.body;term=page.keyword;version=page.version;
    }
    void user(SearchResults.Entry e,boolean featured){
        Clip c=e.clip;boolean live=e.broadcast!=null;
        LinearLayout group=col(a);pad(group,12,featured?10:12,12,featured?0:12);
        LinearLayout line=row(a);group.addView(line,lin(M,W));
        FrameLayout avatar=new FrameLayout(a);
        if(featured&&live)avatar=LiveBadge.portrait(a,e.broadcast);
        else{
            avatar.addView(new CreatorAvatar(a,c.avatar,c.verification),box(M,M));
            if(live)click(avatar,()->a.open(e.broadcast));
        }
        line.addView(avatar,lin(dp(featured?54:48),dp(featured?(live?57:54):48)));
        LinearLayout data=col(a);pad(data,featured?7:9,0,5,0);line.addView(data,weight(0,W));
        LinearLayout names=row(a);data.addView(names,lin(W,dp(19)));
        TextView name=text(a,featured?mark(c.author,term,false):c.author,13.5f,ink);
        LinearLayout meta=row(a);
        if(e.level>0){
            TextView level=strong(label(a,"LV"+e.level,8,WHITE));
            level.setBackground(round(e.level>=6?0xfffa3a40:e.level==5?0xffff7645:0xffffad68,2));
            meta.addView(level,marg(dp(20),dp(10),dp(5),0,0,0));
        }
        if(live&&!featured){
            TextView badge=label(a,"· 直播中",10,PINK);badge.setBackground(outline(CLEAR,8,PINK,.65f));
            click(badge,()->a.open(e.broadcast));meta.addView(badge,marg(dp(52),dp(15),dp(6),0,0,0));
        }
        // Reserve space for the live button even for long names on compact screens.
        names.addView(name,new LinearLayout.LayoutParams(W,M,1));names.addView(meta,lin(W,M));
        data.addView(text(a,e.info,12,muted),lin(M,dp(18)));
        if(!c.intro.isEmpty())data.addView(text(a,c.intro,12,muted),lin(M,dp(18)));
        TextView button=label(a,"…",12,muted);button.setBackground(round(chip,18));button.setEnabled(false);
        line.addView(button,lin(dp(68),dp(26)));follow.put(c,button);
        click(line,()->a.push(new CreatorPage(a,c.mid,c.author,CreatorPage.HOME)));
        body.addView(group,lin(M,W));
        if(featured&&e.uploads>0){
            LinearLayout videos=row(a);videos.setGravity(TOP);group.addView(videos,marg(M,W,0,dp(6),0,0));
            Runnable open=()->a.push(new CreatorPage(a,c.mid,c.author,CreatorPage.UPLOADS));
            TextView all=label(a,"查看全部"+e.uploads+"个视频 ›",12,ink);click(all,open);
            group.addView(all,lin(M,dp(38)));
            if(e.preview!=null)previews(videos,e.preview);
            else{
                videos.setMinimumHeight(dp(110));
                page.request(()->Bili.uploads(c.mid,3),list->{
                    e.preview=list;
                    if(version==page.version)previews(videos,list);
                },why->{if(version==page.version)videos.setVisibility(View.GONE);});
            }
        }else if(featured)gap(group,10);
        divider(body,12);
    }
    private void previews(LinearLayout row,List<Clip> list){
        row.setMinimumHeight(0);
        if(list.isEmpty()){row.setVisibility(View.GONE);return;}
        for(int i=0;i<3;i++){
            if(i>0)row.addView(space(a),lin(dp(7),1));
            if(i>=list.size()){row.addView(space(a),weight(0,1));continue;}
            Clip c=list.get(i);LinearLayout item=col(a);
            AutoHeight image=thumbnail(c.cover);
            LinearLayout stats=row(a);pad(stats,4,0,2,0);
            stats.addView(icon(a,"video",WHITE,13),lin(dp(16),M));
            stats.addView(text(a,number(c.views),10.5f,WHITE),lin(W,M));
            image.addView(stats,pos(M,dp(21),BOTTOM,0,0));item.addView(image,lin(M,W));
            TextView title=multi(text(a,c.title,12,ink),2);title.setGravity(START|TOP);
            item.addView(title,marg(M,dp(34),0,dp(4),0,0));
            item.addView(text(a,c.publishedLabel(),12,muted),lin(M,dp(18)));
            click(item,()->a.open(c));row.addView(item,weight(0,W));
        }
    }
    void bindFollows(){
        if(follow.isEmpty())return;
        List<String> ids=new ArrayList<>();
        for(Clip c:follow.keySet())if(!page.relations.containsKey(c.mid))ids.add(""+c.mid);
        if(ids.isEmpty()||!a.account.logged){relations(null);return;}
        page.request(()->{
            JSONObject data=Bili.get("/x/relation/relations?fids="+String.join(",",ids)).optJSONObject("data");
            return data==null?new JSONObject():data;
        },
            this::relations,why->relations(null));
    }
    private void relations(JSONObject data){
        if(version!=page.version)return;
        Map<Long,Integer> known=page.relations;
        for(Map.Entry<Clip,TextView> row:follow.entrySet()){
            Clip c=row.getKey();
            if(data!=null&&!known.containsKey(c.mid)){
                JSONObject relation=data.optJSONObject(""+c.mid);
                // The batch endpoint omits users without a relationship.
                known.put(c.mid,relation==null?0:relation.optInt("attribute",-1));
            }
            Interactions.FollowControl control=new Interactions.FollowControl(on->known.put(c.mid,on?2:0));
            page.followButtons.put(c.mid,control);
            control.bind(page,c,row.getValue(),known.getOrDefault(c.mid,-1));
        }
    }
    private AutoHeight thumbnail(String url){
        AutoHeight image=new AutoHeight(a,16f/9,0);cut(image,5);
        image.addView(Photos.make(a,url),box(M,M));
        View shade=space(a);shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{CLEAR,0x98000000}));
        image.addView(shade,pos(M,dp(32),BOTTOM,0,0));return image;
    }
    void rooms(List<SearchResults.Entry> entries){
        for(int i=0;i<entries.size();i+=2){
            LinearLayout line=row(a);line.setGravity(TOP);
            for(int j=0;j<2;j++){
                if(j>0)line.addView(space(a),lin(dp(15),1));
                line.addView(i+j<entries.size()?room(entries.get(i+j)):space(a),weight(0,W));
            }
            body.addView(line,marg(M,W,dp(12),0,dp(12),dp(16)));
        }
    }
    View room(SearchResults.Entry e){
        Clip c=e.clip;boolean live=e.broadcast!=null;
        LinearLayout card=col(a);card.setBackground(round(paper,5));cut(card,5);
        AutoHeight image=thumbnail(c.cover);
        TextView badge=label(a,live?"直播中":"未开播",10.5f,WHITE);
        badge.setBackground(round(live?PINK:0x88000000,3));
        image.addView(badge,pos(dp(43),dp(17),TOP|END,dp(4),dp(4)));
        LinearLayout stats=row(a);pad(stats,7,0,7,0);
        stats.addView(LiveHost.portrait(a,c,false),marg(dp(22),dp(22),0,0,dp(4),0));
        stats.addView(text(a,c.author,11,WHITE),weight(0,M));
        stats.addView(icon(a,"eye",WHITE,14),lin(dp(16),M));
        stats.addView(text(a,Clip.or(c.badge,number(c.views)),10.5f,WHITE),lin(W,M));
        image.addView(stats,pos(M,dp(24),BOTTOM,0,0));card.addView(image,lin(M,W));
        card.addView(text(a,c.title,13,ink),marg(M,dp(23),dp(8),dp(4),dp(8),0));
        card.addView(text(a,c.zone,11.5f,muted),marg(M,dp(20),dp(8),0,dp(8),dp(4)));
        if(live)click(card,()->a.open(c));
        else if(c.mid>0)click(card,()->a.push(new CreatorPage(a,c.mid,c.author,CreatorPage.HOME)));
        return card;
    }
    void season(SearchResults.Entry e){
        Clip c=e.clip;
        LinearLayout line=row(a);line.setGravity(TOP);pad(line,12,12,12,12);
        FrameLayout thumb=new FrameLayout(a);cut(thumb,4);thumb.addView(Photos.make(a,c.cover),box(M,M));
        if(!c.badge.isEmpty()){
            TextView flag=label(a,c.badge,10,WHITE);flag.setBackground(round(PINK,3));pad(flag,4,0,4,0);
            thumb.addView(flag,pos(W,dp(17),TOP|END,dp(4),dp(4)));
        }
        line.addView(thumb,lin(dp(81),dp(108)));
        LinearLayout info=col(a);pad(info,8,0,5,0);line.addView(info,weight(0,dp(108)));
        info.addView(multi(text(a,mark(c.title,term,false),14,ink),2),lin(M,W));
        info.addView(text(a,e.date.isEmpty()?c.author:c.author.isEmpty()?e.date:e.date+" · "+c.author,12,muted),lin(M,dp(21)));
        if(!c.intro.isEmpty())info.addView(multi(text(a,c.intro,12,muted),2),lin(M,W));
        if(!e.rating.isEmpty()){
            info.addView(space(a),weight(M,0));
            info.addView(strong(text(a,e.rating+" 分",14,0xffff781e)),lin(M,dp(22)));
        }
        TextView watch=label(a,"立即观看",12,WHITE);watch.setBackground(round(accentFill,16));
        line.addView(watch,lin(dp(70),dp(26)));click(line,()->a.open(c));
        body.addView(line,lin(M,W));divider(body,12);
    }
    void article(SearchResults.Entry e){
        Clip c=e.clip;
        LinearLayout line=row(a);pad(line,12,11,12,11);
        if(!c.cover.isEmpty()){
            ImageView image=Photos.make(a,c.cover);cut(image,4);line.addView(image,marg(dp(81),dp(81),0,0,dp(8),0));
        }
        LinearLayout info=col(a);line.addView(info,weight(0,W));
        info.addView(multi(text(a,mark(c.title,term,false),14,ink),2),lin(M,W));
        if(!c.intro.isEmpty())info.addView(multi(text(a,mark(c.intro,term,false),12,sub),2),marg(M,W,0,dp(3),0,dp(3)));
        LinearLayout byline=row(a);info.addView(byline,lin(M,dp(20)));
        byline.addView(icon(a,"upmark",muted,14),lin(dp(16),M));
        TextView author=text(a,c.author,11.5f,muted);author.setMaxWidth(dp(112));
        byline.addView(author,lin(W,M));
        byline.addView(icon(a,"commentLike",muted,13),marg(dp(15),M,dp(8),0,dp(3),0));
        byline.addView(text(a,number(c.likes)+(e.date.isEmpty()?"":" · "+e.date),11,muted),weight(0,M));
        click(line,()->a.push(new ArticlePage(a,c.aid,c.title,c.intro)));body.addView(line,lin(M,W));divider(body,12);
    }
}
