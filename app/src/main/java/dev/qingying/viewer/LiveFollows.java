package dev.qingying.viewer;

import java.util.*;
import org.json.*;

/** Only active, addressable rooms can appear in the live rail or open a player. */
final class LiveFollows {
    final List<Clip> rooms=new ArrayList<>();
    final int count;
    LiveFollows(JSONObject data,boolean portal){
        JSONArray list=data==null?null:data.optJSONArray(portal?"items":"list");
        Set<Long> hosts=new HashSet<>(),ids=new HashSet<>();
        for(int i=0;list!=null&&i<list.length();i++){
            JSONObject item=list.optJSONObject(i);
            if(item==null||item.optInt("live_status",portal?1:0)!=1||item.optBoolean("is_reserve_recall")
                ||item.optInt("is_reserve_recall")==1||item.optLong("roomid",item.optLong("room_id"))<=0)continue;
            Clip room=Clip.room(item);
            if(room==null||!ids.add(room.aid)||room.mid>0&&!hosts.add(room.mid))continue;
            room.cover=Clip.or(room.cover,Clip.norm(Clip.field(item,"room_cover")));
            room.badge=Clip.or(Clip.field(item,"text_small"),room.badge);
            rooms.add(room);
        }
        count=Math.max(rooms.size(),data==null?0:data.optInt(portal?"count":"live_count"));
    }
}
