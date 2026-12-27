package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.Future;
import static dev.qingying.viewer.Ui.*;
import static dev.qingying.viewer.Clip.*;

final class SeasonPage extends Page {
    static final int WINDOW=30;
    final Clip show;
    final LinearLayout out;
    final ScrollView scroll;
    private LinearLayout parts,selector,pinned;
    private Info info;
    private int generation,anchor=-1,visibleRange;
    private boolean reverse,opened,firstVisit=true;
    private Future<?> request;

    /** Parse the full catalogue off the UI thread. Only one batch of episode rows is attached at a time. */
    static final class Info {
        final List<Clip> clips=new ArrayList<>();
        Clip trailer;
        private final Map<Long,Integer> numbers=new HashMap<>();
        private final Set<Long> mainIds=new HashSet<>();
        private boolean numbered;
        private long trailerTime;
        String name,poster,description,meta,rating,status,update;
        boolean upcoming;
        long last;
        boolean finished;
        static Info parse(Clip source,JSONObject data){
            Info i=new Info();
            i.name=or(field(data,"title"),source.title);
            i.poster=norm(or(field(data,"cover"),source.cover));
            i.description=field(data,"evaluate");
            JSONObject newest=data.optJSONObject("new_ep"),publish=data.optJSONObject("publish");
            i.status=or(field(newest,"desc"),or(field(newest,"index_show"),source.author));
            i.update=or(field(publish,"update_info_desc"),i.status);
            i.upcoming=publish!=null&&publish.optInt("is_started",1)==0;
            i.rating=field(data.optJSONObject("rating"),"score");
            ArrayList<String> tags=new ArrayList<>();
            JSONArray areas=data.optJSONArray("areas"),styles=data.optJSONArray("styles");
            if(areas!=null&&areas.length()>0){
                String area=field(areas.optJSONObject(0),"name");if(!area.isEmpty())tags.add(area);
            }
            if(styles!=null)for(int k=0;k<styles.length()&&k<3;k++){
                String t=styles.optString(k,"");if(!t.isEmpty())tags.add(t);
            }
            i.meta=String.join(" · ",tags);
            JSONObject user=data.optJSONObject("user_status");
            JSONObject progress=user==null?null:user.optJSONObject("progress");
            i.last=progress==null?0:progress.optLong("last_ep_id");
            int resume=progress==null?0:progress.optInt("last_time");
            long season=data.optLong("season_id",source.aid);
            JSONArray eps=data.optJSONArray("episodes");
            i.collect(eps,season,resume,null);
            // Some programmes interleave trailers with episodes. Other catalogues place them in
            // a separate section mixed with interviews or highlights. Only expose one real trailer.
            JSONArray groups=data.optJSONArray("section");
            if(groups!=null)for(int k=0;k<groups.length();k++){
                JSONObject section=groups.optJSONObject(k);if(section==null)continue;
                String label=field(section,"title");
                if(section.optInt("type")==1||label.contains("预告")||label.contains("預告"))
                    i.collect(section.optJSONArray("episodes"),season,resume,label);
            }
            if(i.trailer!=null&&i.mainIds.contains(i.trailer.episodeId))i.trailer=null;
            String category=switch(data.optInt("type",data.optInt("season_type"))){
                case 1->"番剧";case 2->"电影";case 3->"纪录片";case 4->"国创";case 5->"剧集";case 7->"综艺";
                default->or(field(data,"season_type_name"),"剧集");
            };
            for(Clip c:i.clips)c.badge=category;
            if(i.trailer!=null)i.trailer.badge=category;
            if(OfflineCache.restricted(data.optJSONObject("rights"))){
                for(Clip c:i.clips)c.noDownload=true;
                if(i.trailer!=null)i.trailer.noDownload=true;
            }
            if(CastSource.restricted(data.optJSONObject("rights"))){
                for(Clip c:i.clips)c.noCast=true;
                if(i.trailer!=null)i.trailer.noCast=true;
            }
            i.numbered=!i.clips.isEmpty()&&i.numbers.size()==i.clips.size()
                &&new HashSet<>(i.numbers.values()).size()==i.clips.size();
            if(i.numbered)i.clips.sort(Comparator.comparingInt(c->i.numbers.get(c.episodeId)));
            i.progress(i.last,resume,0);
            return i;
        }
        private static boolean marked(String text){
            return text.contains("预告")||text.contains("預告")||text.equalsIgnoreCase("trailer");
        }
        private void collect(JSONArray eps,long season,int resume,String section){
            if(eps==null)return;
            for(int j=0;j<eps.length();j++){
                JSONObject ep=eps.optJSONObject(j);if(ep==null)continue;
                long id=ep.optLong("id",ep.optLong("ep_id"));
                if(id<=0||ep.optLong("cid")<=0||mainIds.contains(id))continue;
                String raw=field(ep,"title").trim(),label=field(ep,"long_title").trim();
                String badge=or(field(ep,"badge").trim(),field(ep.optJSONObject("badge_info"),"text").trim());
                int type=ep.optInt("section_type");
                boolean preview=marked(badge)||ep.optInt("pv")==1||ep.optBoolean("pv")
                    ||marked(field(ep.optJSONObject("badge_info"),"text"))
                    ||(section!=null||type!=0||!ep.has("section_type"))&&(marked(raw)||marked(label))
                    ||"预告".equals(section)||"預告".equals(section);
                if(!preview&&(section!=null||type!=0))continue;
                long time=ep.optLong("pub_time");
                if(preview&&trailer!=null&&(time<trailerTime||time==trailerTime&&id<=trailer.episodeId))continue;
                Clip v=new Clip();v.episodeId=id;v.seasonId=season;v.aid=ep.optLong("aid");v.cid=ep.optLong("cid");
                v.bv=find(field(ep,"bvid"));if(v.bv.isEmpty())v.bv=FeedNumbers.bvid(v.aid);
                String number=raw.matches("[0-9]+([.][0-9]+)?")?"第"+raw+"集":raw;
                v.episode=(number+(label.isEmpty()||label.equals(number)||label.equals(raw)?"":"  "+label)).trim();
                if(v.episode.isEmpty())v.episode=preview?"预告":"第"+(clips.size()+1)+"集";
                v.title=name+"  "+v.episode+(preview&&!marked(v.episode)?"  预告":"");v.author=name;v.intro=description;
                v.duration=(int)Math.max(0,ep.optLong("duration")/1000);v.cover=norm(field(ep,"cover"));
                v.zone=preview?"预告":badge;v.avatar=poster;v.published=time;
                v.noCast=CastSource.restricted(ep.optJSONObject("rights"));
                v.noDownload=OfflineCache.restricted(ep.optJSONObject("rights"));
                v.uri=PlaybackPolicy.url(id);
                if(last==id)v.position=HistoryRules.resume(resume,v.duration);
                if(preview){trailer=v;trailerTime=time;continue;}
                v.skips=EpisodeSkips.read(ep);
                if(raw.matches("[0-9]{1,5}"))numbers.put(id,Integer.parseInt(raw));
                mainIds.add(id);clips.add(v);
            }
        }
        int numberAt(int n){return numbered?numbers.get(clips.get(n).episodeId):n+1;}
        String range(int page,boolean reverse){
            int count=clips.size(),first=page*WINDOW,lastIndex=Math.min(count,first+WINDOW)-1;
            int from=numberAt(reverse?count-first-1:first),to=numberAt(reverse?count-lastIndex-1:lastIndex);
            return from==to?String.valueOf(from):from+"–"+to;
        }
        int indexOf(long id){
            if(id>0)for(int j=0;j<clips.size();j++)if(clips.get(j).episodeId==id)return j;
            return -1;
        }
        void progress(long episode,int seconds,int duration){
            int index=indexOf(episode);
            last=index<0?0:episode;
            if(index>=0&&duration<=0)duration=clips.get(index).duration;
            finished=index>=0&&(seconds==-1||duration>0&&seconds>=duration);
        }
        int nextAfterFinish(){
            if(!finished)return -1;
            int i=indexOf(last);
            return i>=0&&i+1<clips.size()?i+1:-1;
        }
        int resumeIndex(boolean resume){
            if(!resume)return -1;
            int next=nextAfterFinish();
            return next>=0?next:indexOf(last);
        }
        int anchorFor(Clip source,boolean resume){
            // A catalogue card may carry the newest EP. Only a link from the player
            // explicitly requests this episode over the user's watch history.
            int current=source.explicitPage?indexOf(source.episodeId):-1;
            return current>=0?current:resumeIndex(resume);
        }
        boolean startNext(Clip source,int target,boolean autoplay){
            return autoplay&&!source.explicitPage&&target>=0&&target==nextAfterFinish();
        }
        int group(int index,boolean reverse){
            if(index<0||index>=clips.size())return 0;
            return (reverse?clips.size()-index-1:index)/WINDOW;
        }
        VideoQueue sequence(String account,long id)throws Bili.Problem{
            int index=indexOf(id);
            if(index>=0)return VideoQueue.season(account,this,index);
            if(trailer!=null&&id==trailer.episodeId)return VideoQueue.season(account,this,clips.size());
            throw new Bili.Problem("该集不在当前正片或最新预告中");
        }
    }
    static VideoQueue linkedEpisode(String account,long id)throws Exception{
        if(id<=0)throw new Bili.Problem("剧集链接无效");
        JSONObject data=MobileData.season("ep_id",id);
        Clip season=Clip.season(data);
        if(season==null)throw new Bili.Problem("暂未取得剧集信息");
        return Info.parse(season,data).sequence(account,id);
    }
    SeasonPage(MainActivity a,Clip clip){
        super(a);show=clip;LinearLayout root=col(a);addView(root,box(M,M));
        FrameLayout h=bar(a,"剧集详情",a::pop);
        h.addView(button(a,"share",sub,20,"分享剧集",()->Panels.share(a,show)),pos(dp(52),M,Gravity.RIGHT,0,0));
        root.addView(h,lin(M,ux(94)));divider(root,0);
        scroll=scroll(a);out=col(a);scroll.addView(out);root.addView(scroll,weight(M,0));
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->pin());
        load();
    }
    void load(){
        int mark=++generation;if(request!=null)request.cancel(true);
        out.removeAllViews();info=null;pinned=null;reverse=opened=false;anchor=-1;scroll.scrollTo(0,0);
        out.addView(busy(a),lin(M,dp(188)));
        request=request(()->Info.parse(show,MobileData.season("season_id",show.aid)),data->{
            if(mark!=generation)return;
            a.history.afterRecent(()->{
                if(ended||mark!=generation)return;
                info=data;
                Clip latest=recent();
                if(latest!=null)info.progress(latest.episodeId,latest.position,latest.duration);
                if(!lib.yes("history")||lib.user.isEmpty())info.progress(0,0,0);
                anchor=info.anchorFor(show,lib.yes("resume"));
                boolean playNext=firstVisit&&a.foreground&&current()&&info.startNext(show,anchor,lib.yes("autoplay"));
                firstVisit=false;
                render();
                if(playNext)play(anchor);
            });
        },s->{
            if(mark!=generation)return;
            out.removeAllViews();TextView title=multi(strong(text(a,show.title,17,ink)),3);pad(title,14,16,14,0);
            out.addView(title,lin(M,W));out.addView(state(a,s,"重新加载",this::load),lin(M,dp(205)));
        });
    }
    @Override void accountChanged(){firstVisit=false;if(!ended)load();}
    private Clip recent(){
        return lib.yes("history")&&!lib.user.isEmpty()&&!info.clips.isEmpty()?lib.latestEpisode(info.mainIds):null;
    }
    private void play(int index){
        if(!current())return;
        opened=true;
        a.openQueue(VideoQueue.season(lib.user,info,index),false);
    }
    @Override void onForeground(){
        if(!opened||info==null)return;
        opened=false;
        Clip latest=recent();
        if(latest==null)return;
        long previous=info.last;boolean wasFinished=info.finished;
        info.progress(latest.episodeId,latest.position,latest.duration);
        if(previous==info.last&&info.finished==wasFinished)return;
        anchor=info.resumeIndex(lib.yes("resume"));
        if(anchor>=0)ranges(info.group(anchor,reverse),anchor);
        else list(visibleRange,-1);
    }
    private void pin(){
        if(pinned!=null)pinned.setTranslationY(Math.max(0,scroll.getScrollY()-pinned.getTop()));
    }
    private void render(){
        out.removeAllViews();
        LinearLayout header=row(a);pad(header,12,14,12,12);header.setGravity(Gravity.TOP);
        ImageView poster=Photos.make(a,info.poster);cut(poster,7);
        header.addView(poster,lin(dp(103),dp(137)));
        LinearLayout details=col(a);pad(details,12,1,0,0);
        details.addView(multi(strong(text(a,info.name,17,ink)),3),lin(M,W));
        if(!info.rating.isEmpty()){
            gap(details,6);details.addView(strong(text(a,info.rating+" 分",14,0xffff9252)),lin(M,W));
        }
        if(!info.meta.isEmpty()){gap(details,6);details.addView(multi(text(a,info.meta,12,sub),2),lin(M,W));}
        if(!info.status.isEmpty()){gap(details,6);details.addView(multi(text(a,info.status,12.5f,muted),2),lin(M,W));}
        header.addView(details,weight(0,W));out.addView(header,lin(M,W));
        if(!info.description.isEmpty()){
            TextView intro=multi(text(a,info.description,14,sub),3);pad(intro,12,0,12,12);
            intro.setLineSpacing(dp(3),1);click(intro,()->intro.setMaxLines(intro.getMaxLines()==3?Integer.MAX_VALUE:3));
            out.addView(intro,lin(M,W));
        }
        divider(out,12);
        int count=info.clips.size();
        LinearLayout title=row(a);pad(title,12,0,7,0);
        title.addView(strong(text(a,count>0?"选集  "+count:"暂无正片",16,ink)),weight(0,M));
        if(info.trailer!=null){
            Clip trailer=info.trailer;
            String no=trailer.episode.split(" ",2)[0];
            String name="最新预告"+(no.matches("第[0-9]{1,5}集")?" · "+no:"");
            TextView entry=label(a,name,12.5f,PINK);pad(entry,10,0,10,0);entry.setBackground(round(pinkTint,16));
            entry.setContentDescription("播放最新预告 "+trailer.episode);
            click(entry,()->{if(current())a.openQueue(VideoQueue.season(lib.user,info,count),false);});
            title.addView(entry,lin(W,dp(30)));
        }
        if(count>1){
            TextView sort=label(a,"倒序",13,sub);pad(sort,9,0,9,0);
            click(sort,()->{
                int keep=anchor>=0&&info.group(anchor,reverse)==visibleRange?anchor:-1;
                reverse=!reverse;sort.setText(reverse?"正序":"倒序");
                ranges(info.group(keep,reverse),keep);
            });
            title.addView(sort,lin(W,M));
        }
        pinned=col(a);pinned.setBackgroundColor(paper);pinned.setClickable(true);
        pinned.setTranslationZ(1);pinned.setOutlineProvider(null);
        pinned.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->pin());
        out.addView(pinned,lin(M,W));pinned.addView(title,lin(M,dp(43)));
        if(count==0){
            String why=info.upcoming?or(info.status,"暂未开播"):"当前地区或账号暂无可查看的正片";
            out.addView(state(a,why,"刷新",this::load),lin(M,dp(174)));return;
        }
        selector=col(a);pinned.addView(selector,lin(M,W));parts=col(a);out.addView(parts,lin(M,W));
        ranges(info.group(anchor>=0?anchor:info.indexOf(show.episodeId),reverse),anchor);
    }
    private void ranges(int range,int target){
        selector.removeAllViews();int count=info.clips.size();
        if(count>WINDOW){
            String[] names=new String[(count+WINDOW-1)/WINDOW];
            for(int i=0;i<names.length;i++)names[i]=info.range(i,reverse);
            selector.addView(new ShowViews.Strip(a,names,range,ShowViews.Mode.PILL,n->list(n,-1)),lin(M,dp(38)));
        }
        list(range,target);
    }
    private void list(int range,int target){
        visibleRange=range;
        if(target<0&&scroll.getScrollY()>pinned.getTop())scroll.scrollTo(0,pinned.getTop());
        parts.removeAllViews();
        int total=info.clips.size(),first=range*WINDOW;
        for(int i=first;i<Math.min(total,first+WINDOW);i++){
            int index=reverse?total-1-i:i;
            Clip v=info.clips.get(index);
            LinearLayout row=row(a);pad(row,12,8,12,8);
            AutoHeight frame=new AutoHeight(a,16/9f,0);cut(frame,5);
            frame.addView(Photos.make(a,v.cover),box(M,M));
            if(!v.zone.isEmpty()){
                TextView tag=EpisodePicker.badge(a);EpisodePicker.bindBadge(tag,v);
                frame.addView(tag,pos(W,dp(16),Gravity.TOP|Gravity.RIGHT,dp(3),dp(3)));
            }
            if(v.duration>0){
                TextView duration=label(a,time(v.duration),10.5f,WHITE);duration.setBackground(round(0x7f000000,3));pad(duration,3,0,3,0);
                frame.addView(duration,pos(W,dp(17),Gravity.BOTTOM|Gravity.RIGHT,dp(3),dp(3)));
            }
            row.addView(frame,lin(dp(115),W));
            LinearLayout col=col(a);pad(col,10,0,0,0);
            boolean selected=anchor>=0?index==anchor:v.episodeId==show.episodeId;
            col.addView(multi(text(a,v.episode,14,selected?PINK:ink),2),lin(M,W));
            boolean next=index==anchor&&index==info.nextAfterFinish();
            String hint=next?"接着看":v.episodeId==info.last?(info.finished?"已看完":"上次看到这里"):"";
            if(!hint.isEmpty()){gap(col,4);col.addView(text(a,hint,12,PINK),lin(M,W));}
            row.addView(col,weight(0,W));
            click(row,()->play(index));
            if(index==target)locate(row);
            parts.addView(row,lin(M,W));divider(parts,12);
        }
    }
    // Titles can wrap. Use actual row bounds once, never re-center on image loads or manual scroll.
    private void locate(View row){
        row.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
            @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int oldRight,int ob){
                v.removeOnLayoutChangeListener(this);
                if(v.getParent()!=parts)return;
                int height=scroll.getHeight(),top=parts.getTop()+t;
                int center=top-(height+pinned.getHeight()-v.getHeight())/2;
                scroll.scrollTo(0,parts.getTop()+b<=height?0:Math.max(0,center));
                pin();
            }
        });
    }
}

final class ArticlePage extends Page {
    final long id;final String title,summary;final LinearLayout body;
    ArticlePage(MainActivity a,long id,String title,String summary){
        super(a);this.id=id;this.title=title;this.summary=summary;
        LinearLayout root=col(a);addView(root,box(M,M));root.addView(bar(a,"专栏",a::pop),lin(M,ux(95)));divider(root,0);
        ScrollView sc=scroll(a);root.addView(sc,weight(M,0));body=col(a);sc.addView(body);pad(body,16,20,16,30);load();
    }
    void load(){
        body.removeAllViews();body.addView(multi(strong(text(a,title,21,ink)),6),lin(M,W));gap(body,20);
        if(id<=0){error("暂未提供专栏正文");return;}
        Session reader=Session.active;
        request(()->Bili.webGet("/x/article/view","id",""+id,"gaia_source","main_web").getJSONObject("data"),d->{
            String content=Clip.field(d,"content");if(content.isEmpty()){error("暂未提供专栏正文");return;}
            try{
                JSONArray nodes=new JSONArray(content);
                for(int i=0;i<nodes.length();i++){
                    JSONObject item=nodes.optJSONObject(i);if(item==null)continue;
                    if(item.opt("insert") instanceof String)paragraph(Clip.field(item,"insert"));
                    else{
                        JSONObject insert=item.optJSONObject("insert");if(insert==null)continue;
                        String url=Clip.field(insert.optJSONObject("imageUpload"),"url");
                        if(!url.isEmpty()){
                            ImageView photo=Photos.make(a,url);photo.setAdjustViewBounds(true);photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            body.addView(photo,lin(M,W));
                        }
                    }
                }
                if(body.getChildCount()<=2){error("本篇使用的排版暂不支持");return;}
            }catch(JSONException e){paragraph(Clip.plain(content));}
            if(body.getChildCount()>2)a.history.viewedHere("article:"+id,reader);
        },this::error);
    }
    void paragraph(String text){
        if(text.trim().isEmpty())return;TextView t=multi(text(a,text.trim(),16.5f,ink),10000);
        t.setLineSpacing(dp(6),1);t.setTextIsSelectable(true);body.addView(t,marg(M,W,0,0,0,dp(10)));
    }
    void error(String message){if(!summary.isEmpty())paragraph(summary);body.addView(state(a,message,"重试",this::load),lin(M,dp(235)));}
}
