package dev.qingying.viewer;

import java.util.*;
import org.json.*;

/** An immutable query can outlive the saved page when the user starts a play-all queue. */
final class WatchLater implements VideoQueue.Loader {
    private static final int SIZE=20;
    final String keyword;
    final boolean unfinished;
    final int order;
    WatchLater(String keyword,boolean unfinished,int order){
        this.keyword=keyword.trim();this.unfinished=unfinished;this.order=order;
    }
    interface Pages {JSONObject read(int page)throws Exception;}
    Map<String,String> fields(int pn){
        if(pn<1)throw new IllegalArgumentException("page");
        return Wbi.fields("pn",""+pn,"ps",""+SIZE,"viewed",unfinished?"2":"0","key",keyword,
            "asc",Boolean.toString(order==1),"need_split","true","web_location","333.881");
    }
    private JSONObject page(int pn)throws Exception{
        return Bili.webGet("/x/v2/history/toview/web",fields(pn)).getJSONObject("data");
    }
    @Override public VideoQueue.Batch read(int page)throws Exception{
        return read(page,this::page);
    }
    VideoQueue.Batch read(int page,Pages pages)throws Exception{
        VideoQueue.Batch result=new VideoQueue.Batch();
        if(order>=2){
            // The server can order by addition time only. Duration order covers all matches.
            collect(pages,0,result);
            WatchRecords.sort(result.items,order);
        }else scan(pages,page,0,result,true);
        return result;
    }
    static boolean contains(long aid)throws Exception{
        if(aid<=0)throw new IllegalArgumentException("aid");
        return collect(new WatchLater("",false,0)::page,aid,null);
    }
    static boolean collect(Pages pages,long wanted,VideoQueue.Batch out)throws Exception{
        return scan(pages,1,wanted,out,false);
    }
    private static boolean scan(Pages pages,int start,long wanted,VideoQueue.Batch out,boolean paged)throws Exception{
        Set<Long> seen=new HashSet<>();
        long consumed=(start-1L)*SIZE;
        for(int pn=start;;pn++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            JSONObject data=pages.read(pn);
            int count=data.optInt("count",-1);
            JSONArray list=data.optJSONArray("list");
            if(list==null||list.length()==0){
                if(count>consumed||list==null&&count<0)throw new Bili.Problem("稍后再看列表不完整，请刷新");
                return false;
            }
            int before=seen.size();
            if(out!=null)out.through=pn;
            for(int i=0;i<list.length();i++){
                JSONObject row=list.optJSONObject(i);
                long aid=row==null?0:row.optLong("aid");
                if(aid<=0||!seen.add(aid))continue;
                if(aid==wanted)return true;
                if(out!=null){
                    Clip c=Clip.parse(row);
                    if(c!=null){WatchRecords.progress(c,row.optInt("progress"),null);out.items.add(c);}
                }
            }
            consumed+=list.length();
            boolean next=count>=0?consumed<count:data.optBoolean("has_more",list.length()>=SIZE);
            if(!next)return false;
            if(seen.size()==before&&before>0)throw new Bili.Problem("稍后再看分页没有更新，请刷新");
            if(paged&&!out.items.isEmpty()){out.next=true;return false;}
            if(count<0&&seen.size()==before)throw new Bili.Problem("稍后再看分页没有更新，请刷新");
        }
    }
}
