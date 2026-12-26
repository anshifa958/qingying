package dev.qingying.viewer;

import org.json.*;

/** Only explicit per-episode opening and ending markers are eligible for a seek. */
final class EpisodeSkips {
    static final int AUTO=0,BUTTON=1,OFF=2;
    static final String[] MODES={"自动跳过","显示按钮","不跳过"};
    static final String OPEN="episodeOpening",END="episodeEnding";
    static final EpisodeSkips NONE=new EpisodeSkips(null,null);
    static final class Mark {
        final boolean opening;
        final long start,end;
        Mark(boolean opening,long start,long end){this.opening=opening;this.start=start;this.end=end;}
        boolean valid(long duration){
            return duration>0&&start<duration&&(opening?end<duration:start>0&&end<=duration+1000);
        }
        boolean contains(long ms,long duration){return valid(duration)&&ms>=start&&ms<end;}
        String name(){return opening?"片头":"片尾";}
        String key(){return opening?OPEN:END;}
        JSONObject json()throws JSONException{
            return new JSONObject().put("start",start/1000.0).put("end",end/1000.0);
        }
    }
    final Mark op,ed;
    private EpisodeSkips(Mark op,Mark ed){this.op=op;this.ed=ed;}
    private static Mark mark(JSONObject o,boolean opening){
        if(o==null)return null;
        double start=o.optDouble("start",-1),end=o.optDouble("end",-1);
        if(!Double.isFinite(start)||!Double.isFinite(end)||start<0||start>=end||end>Integer.MAX_VALUE/1000.0)return null;
        long from=Math.round(start*1000),to=Math.round(end*1000);
        return to>from?new Mark(opening,from,to):null;
    }
    private static EpisodeSkips of(Mark op,Mark ed){
        if(op==null&&ed==null||op!=null&&ed!=null&&op.end>ed.start)return NONE;
        return new EpisodeSkips(op,ed);
    }
    static EpisodeSkips read(JSONObject data){
        if(data==null)return NONE;
        JSONObject skip=data.optJSONObject("skip");
        Mark op=skip==null?null:mark(skip.optJSONObject("op"),true);
        Mark ed=skip==null?null:mark(skip.optJSONObject("ed"),false);
        JSONArray segments=data.optJSONArray("clip_info_list");
        for(int i=0;segments!=null&&i<segments.length();i++){
            JSONObject seg=segments.optJSONObject(i);if(seg==null)continue;
            String kind=seg.optString("clipType",seg.optString("clip_type",""));
            if("CLIP_TYPE_OP".equals(kind))op=mark(seg,true);
            if("CLIP_TYPE_ED".equals(kind))ed=mark(seg,false);
        }
        return of(op,ed);
    }
    EpisodeSkips fallback(EpisodeSkips other){
        if(other==NONE)return this;
        if(this==NONE)return other;
        return of(op==null?other.op:op,ed==null?other.ed:ed);
    }
    void write(JSONObject data)throws JSONException{
        if(this==NONE)return;
        JSONObject skip=new JSONObject();
        if(op!=null)skip.put("op",op.json());
        if(ed!=null)skip.put("ed",ed.json());
        data.put("skip",skip);
    }
    Mark at(long ms,long duration){
        if(op!=null&&op.contains(ms,duration))return op;
        if(ed!=null&&ed.contains(ms,duration))return ed;
        return null;
    }
    static int mode(Library lib,String key){
        int value=lib.number(key); // Missing preferences default to AUTO.
        return value>=AUTO&&value<=OFF?value:OFF;
    }
    /** A manual rewind after an automatic jump must allow watching the skipped part. */
    static final class Playback {
        private boolean opened,ended;
        void reset(){opened=ended=false;}
        void skipped(Mark mark){if(mark.opening)opened=true;else ended=true;}
        int behavior(Mark mark,int configured){
            if(mark==null||configured==OFF)return OFF;
            return configured==BUTTON||(mark.opening?opened:ended)?BUTTON:AUTO;
        }
    }
}
