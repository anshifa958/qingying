package dev.qingying.viewer;

import java.util.*;
import org.json.*;

/** Immutable query shared by a creator's uploads and the play-all queue. */
final class CreatorFeed implements VideoQueue.Loader {
    static final int SIZE=20;
    static final class Section {
        final String name;
        final long id;
        final boolean season;
        Section(long id,String name){
            this.id=id;this.name=name;season=true;
        }
        Section(JSONObject meta,boolean season){
            this.season=season;id=meta.optLong(season?"season_id":"series_id");
            name=Clip.plain(Clip.or(Clip.field(meta,"title"),Clip.field(meta,"name")));
        }
        static List<Section> embedded(JSONObject profile){
            if(!profile.has("ugc_season")&&!profile.has("series"))return null;
            List<Section> sections=new ArrayList<>();
            for(String key:new String[]{"ugc_season","series"}){
                JSONObject group=profile.optJSONObject(key);if(group==null)continue;
                JSONArray rows=group.optJSONArray("item");
                int length=rows==null?0:rows.length();
                if(group.optInt("count")>length)return null;
                for(int i=0;i<length;i++){
                    JSONObject meta=rows.optJSONObject(i);if(meta==null)return null;
                    Section section=new Section(meta,key.equals("ugc_season"));
                    if(section.id<=0||section.name.isEmpty())return null;
                    sections.add(section);
                }
            }
            return sections;
        }
        static List<Section> list(long mid)throws Exception{
            ArrayList<Section> sections=new ArrayList<>();
            for(int p=1;;p++){
                JSONObject data=Bili.get("/x/polymer/web-space/seasons_series_list?mid="+mid+"&page_num="+p+"&page_size=20")
                    .getJSONObject("data").getJSONObject("items_lists");
                int before=sections.size();
                for(boolean season:new boolean[]{false,true}){
                    JSONArray entries=data.optJSONArray(season?"seasons_list":"series_list");
                    for(int i=0;entries!=null&&i<entries.length();i++){
                        JSONObject item=entries.optJSONObject(i);
                        JSONObject meta=item==null?null:item.optJSONObject("meta");if(meta==null)continue;
                        Section sec=new Section(meta,season);
                        if(sec.id>0&&!sec.name.isEmpty())sections.add(sec);
                    }
                }
                JSONObject page=data.optJSONObject("page");
                if(page==null||p*20>=page.optInt("total")||sections.size()==before||Thread.currentThread().isInterrupted())break;
            }
            return sections;
        }
    }
    final long mid;
    final String name,keyword;
    final Section section;
    final boolean alternate;
    private final Map<Integer,Long> cursors=new HashMap<>();
    private List<Clip> collection;
    CreatorFeed(long mid,String author,Section section,boolean alternate,String keyword){
        this.mid=mid;this.name=author;this.section=section;this.alternate=alternate;this.keyword=keyword;
    }
    static VideoQueue.Batch collectionPage(List<Clip> videos,int page){
        VideoQueue.Batch batch=new VideoQueue.Batch();
        int start=(int)Math.min(videos.size(),(page-1L)*SIZE),end=(int)Math.min(videos.size(),(long)page*SIZE);
        batch.items.addAll(videos.subList(start,end));batch.next=end<videos.size();
        return batch;
    }
    // The same loader is retained by "play all". Keep the cursor for each numbered
    // page, so an overlapping queue read cannot consume the visible list's cursor.
    public synchronized VideoQueue.Batch read(int page)throws Exception{
        if(page<1)throw new IllegalArgumentException();
        if(!keyword.isEmpty())return Bili.searchUploads(mid,name,keyword,page,SIZE);
        VideoQueue.Batch result;
        if(section!=null&&section.season){
            if(collection==null){
                JSONObject data=MobileData.data(MobileQuery.COLLECTION,"vmid",""+mid,"season_id",""+section.id,
                    "sort",alternate?"asc":"desc","pn","1","ps",""+SIZE);
                if(data==null)throw new Bili.Problem("未取得投稿列表");
                collection=MobileData.videos(data.optJSONArray("item"),mid);
            }
            result=collectionPage(collection,page);
        }else{
            result=new VideoQueue.Batch();
            if(page>1&&!cursors.containsKey(page))return result;
            long cursor=cursors.getOrDefault(page,0L);
            JSONObject data=section==null?MobileData.archives(mid,cursor,SIZE,alternate)
                :MobileData.data(MobileQuery.SERIES,"vmid",""+mid,"series_id",""+section.id,
                    "sort",alternate?"asc":"desc","next",""+cursor,"pn",""+page,"ps",""+SIZE);
            if(data==null)throw new Bili.Problem("未取得投稿列表");
            result.items.addAll(MobileData.videos(data.optJSONArray("item"),mid));
            long next=data.optLong(section==null?"next_cursor":"next");
            result.next=!result.items.isEmpty()&&next>0&&next!=cursor&&data.optBoolean("has_next",true);
            if(result.next)cursors.put(page+1,next);
        }
        for(Clip c:result.items)c.author=Clip.or(c.author,name);
        return result;
    }
    static JSONObject articles(long mid,int page)throws Exception{
        JSONObject mobile=MobileData.data(MobileQuery.ARTICLES,"vmid",""+mid,"pn",""+page,"ps","20");
        if(mobile==null)throw new Bili.Problem("未取得专栏列表");
        return mobile.put("articles",mobile.optJSONArray("item"));
    }
}
