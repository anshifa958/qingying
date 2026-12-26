package dev.qingying.viewer;

import java.util.*;
import org.json.*;

/** Platform chapter starts, in milliseconds. A chapter is never an automatic skip. */
final class Chapters {
    static final Chapters NONE=new Chapters(new TreeMap<>());
    final long[] starts,ends;
    final String[] titles,covers;
    private Chapters(SortedMap<Long,JSONObject> points){
        int size=points.size();
        starts=new long[size];ends=new long[size];titles=new String[size];covers=new String[size];
        int i=0;
        for(Map.Entry<Long,JSONObject> entry:points.entrySet()){
            JSONObject row=entry.getValue();
            starts[i]=entry.getKey();
            ends[i]=Math.round(row.optDouble("to",0)*1000);
            String label=Clip.field(row,"content").replace('\n',' ').replace('\r',' ').trim();
            titles[i]=Clip.or(label.substring(0,Math.min(120,label.length())),"第 "+(i+1)+" 段");
            covers[i]=Clip.norm(Clip.or(Clip.field(row,"imgUrl"),Clip.field(row,"img_url")));
            i++;
        }
    }
    static Chapters read(JSONObject data){
        JSONArray rows=data==null?null:data.optJSONArray("view_points");
        if(rows==null||rows.length()==0)return NONE;
        TreeMap<Long,JSONObject> points=new TreeMap<>();
        for(int n=0;n<rows.length();n++){
            JSONObject row=rows.optJSONObject(n);if(row==null)continue;
            double from=row.optDouble("from",-1),to=row.optDouble("to",Double.POSITIVE_INFINITY);
            if(!Double.isFinite(from)||from<0||from>Integer.MAX_VALUE/1000.0||to<=from)continue;
            points.putIfAbsent(Math.round(from*1000),row);
        }
        return points.isEmpty()?NONE:new Chapters(points);
    }
    void write(JSONObject data)throws JSONException{
        if(starts.length==0)return;
        JSONArray entries=new JSONArray();
        for(int i=0;i<starts.length;i++){
            JSONObject row=new JSONObject().put("from",starts[i]/1000.0).put("content",titles[i]);
            if(ends[i]>starts[i])row.put("to",ends[i]/1000.0);
            if(!covers[i].isEmpty())row.put("imgUrl",covers[i]);
            entries.put(row);
        }
        data.put("view_points",entries);
    }
    int index(long position){
        int i=Arrays.binarySearch(starts,position);
        return i>=0?i:-i-2;
    }
    int count(long duration){return duration<=0?0:index(duration-1)+1;}
    long end(int i,long duration){
        long limit=i+1<starts.length?Math.min(duration,starts[i+1]):duration;
        return ends[i]>starts[i]?Math.min(ends[i],limit):limit;
    }
    // Rebuilt only when metadata or media duration changes, never per rendered frame.
    long[] nodes(EpisodeSkips skips,long duration){
        int count=count(duration);
        if(skips==EpisodeSkips.NONE&&count==0)return NONE.starts;
        TreeSet<Long> result=new TreeSet<>();
        for(int i=0;i<count;i++)if(starts[i]>0)result.add(starts[i]);
        for(EpisodeSkips.Mark mark:new EpisodeSkips.Mark[]{skips.op,skips.ed}){
            if(mark==null||!mark.valid(duration))continue;
            result.add(mark.start);result.add(Math.min(duration,mark.end));
        }
        long[] out=new long[result.size()];
        int i=0;for(long time:result)out[i++]=time;
        return out;
    }
}
