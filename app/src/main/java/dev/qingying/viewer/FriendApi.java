package dev.qingying.viewer;

import android.net.Uri;
import org.json.*;
import java.util.*;

/** The account's own relations. Public profiles keep their read-only lists. */
final class FriendApi {
    static final int ALL=Integer.MIN_VALUE, SPECIAL=-10, UNGROUPED=0, SIZE=30;
    private static final String ROOT="/x/relation/";
    private static final String DEVICE="?x-bili-device-req-json="+Uri.encode(
        "{\"platform\":\"web\",\"device\":\"pc\",\"spmid\":\"333.1387\"}");
    private FriendApi(){}

    static final class Group {
        final int id,count;
        final String name;
        Group(int id,String name,int count){this.id=id;this.name=name;this.count=count;}
    }
    static List<Group> groups()throws Exception{
        return groups(Bili.get(ROOT+"tags").getJSONArray("data"));
    }
    static List<Group> groups(JSONArray data){
        Map<Integer,Group> groups=new LinkedHashMap<>();
        for(int i=0;i<data.length();i++){
            JSONObject o=data.optJSONObject(i);
            if(o==null)continue;
            int id=o.optInt("tagid",ALL);
            if(id<0&&id!=SPECIAL)continue;
            String name=id==SPECIAL?"特别关注":id==0?"未分组":Clip.plain(Clip.field(o,"name")).trim();
            if(!name.isEmpty())groups.put(id,new Group(id,name,o.optInt("count",-1)));
        }
        List<Group> ordered=new ArrayList<>();
        ordered.add(groups.getOrDefault(SPECIAL,new Group(SPECIAL,"特别关注",-1)));
        for(Group g:groups.values())if(g.id>0)ordered.add(g);
        ordered.add(groups.getOrDefault(UNGROUPED,new Group(UNGROUPED,"未分组",-1)));
        return ordered;
    }
    static Set<Integer> memberships(JSONObject relation){
        Set<Integer> ids=new LinkedHashSet<>();
        JSONArray tags=relation.optJSONArray("tag");
        if(tags!=null)for(int i=0;i<tags.length();i++){
            int id=tags.optInt(i);if(id>0||id==SPECIAL)ids.add(id);
        }
        if(relation.optInt("special")==1)ids.add(SPECIAL);
        return ids;
    }
    static boolean followed(int attribute){return attribute==2||attribute==6;}
    static final class Person {
        final long mid;
        final String name,face,bio;
        final boolean vip;
        final int verify;
        int attribute;
        Clip live;
        Person(JSONObject user,boolean fans){
            mid=user.optLong("mid",user.optLong("uid"));
            name=Clip.plain(Clip.or(Clip.field(user,"uname"),Clip.field(user,"name")));
            face=Clip.norm(Clip.field(user,"face"));bio=Clip.plain(Clip.field(user,"sign")).trim();
            JSONObject membership=user.optJSONObject("vip");
            vip=membership!=null&&membership.optInt("vipStatus",membership.optInt("status"))==1;
            verify=CreatorAvatar.verification(user);
            int attr=user.optInt("attribute",fans?0:2);
            // A follower's own subscription does not imply that we follow them.
            attribute=fans&&attr!=6?0:attr;
        }
        void room(JSONObject item){
            live=null;
            if(item==null||item.optLong("uid",mid)!=mid||item.optInt("live_status")!=1)return;
            Clip c=Clip.room(item);if(c==null)return;
            c.mid=mid;c.avatar=face;c.author=name;c.title=Clip.or(c.title,name+"的直播间");
            if(verify!=CreatorAvatar.UNKNOWN)c.verification=verify;
            live=c;
        }
    }
    static final class Batch {
        final List<Person> users=new ArrayList<>();
        final int total;
        final boolean more;
        Batch(JSONArray rows,int count,int page,boolean fans){
            int size=rows==null?0:rows.length();
            for(int i=0;i<size;i++){
                JSONObject o=rows.optJSONObject(i);if(o==null)continue;
                Person u=new Person(o,fans);
                if(u.mid>0&&!u.name.isEmpty())users.add(u);
            }
            int seen=(page-1)*SIZE+size;
            total=count<0&&size<SIZE?seen:count;
            more=size>0&&(count>=0?seen<count:size>=SIZE);
        }
        void broadcasts(JSONObject rooms,boolean pin){
            if(rooms==null)return;
            for(Person user:users)user.room(rooms.optJSONObject(""+user.mid));
            if(pin)users.sort(Comparator.comparing(u->u.live==null));
        }
    }
    /** Short-lived, account-local overrides for replies that predate an acknowledged change. */
    static final class Changes {
        private static final long GRACE=60000;
        private final Map<Long,Long> fanRemovals=new HashMap<>();
        // A positive expiry means followed, a negative expiry means unfollowed.
        private final Map<Long,Long> follows=new HashMap<>();
        private final long[] protectUntil=new long[3];

        void clear(){
            fanRemovals.clear();follows.clear();Arrays.fill(protectUntil,0);
        }
        void confirm(long mid,int action,long[] counts,long now){
            prune(now);
            if(action==7)fanRemovals.put(mid,now+GRACE);
            else if(action==1||action==2)follows.put(mid,action==1?now+GRACE:-(now+GRACE));
            else{
                follows.remove(mid);
                Arrays.fill(protectUntil,0);
                return;
            }
            int index=action==7?2:1;
            if(counts!=null&&counts[index]>=0){
                counts[index]=Math.max(0,counts[index]+(action==1?1:-1));
                protectUntil[index]=now+GRACE;
            }
        }
        private void prune(long now){
            fanRemovals.values().removeIf(expiry->expiry<=now);
            follows.values().removeIf(expiry->Math.abs(expiry)<=now);
        }
        long total(int index,long[] counts,long fresh,long now){
            return counts!=null&&counts[index]>=0&&now<protectUntil[index]?counts[index]:fresh;
        }
        Integer attribute(long mid,long now){
            Long until=follows.get(mid);
            return until==null||Math.abs(until)<=now?null:until>0?2:0;
        }
        int reconcile(Batch batch,boolean fans,long now){
            prune(now);
            int initial=batch.users.size();
            batch.users.removeIf(u->fans?fanRemovals.containsKey(u.mid):follows.getOrDefault(u.mid,0L)<0);
            for(Person u:batch.users){
                if(fans&&follows.containsKey(u.mid))u.attribute=follows.get(u.mid)>0?6:0;
                if(!fans&&fanRemovals.containsKey(u.mid)&&u.attribute==6)u.attribute=2;
            }
            return batch.total<0?-1:Math.max(0,batch.total-(initial-batch.users.size()));
        }
    }
    static Batch users(String mid,boolean fans,boolean visits,int tag,int count,String term,int page)throws Exception{
        String order=!fans&&visits?"attention":"";
        String suffix="&pn="+page+"&ps="+SIZE+"&order=desc&order_type="+order;
        Batch batch;
        if(!fans&&term.isEmpty()&&tag!=ALL){
            JSONObject r=Bili.get(ROOT+"tag?mid="+mid+"&tagid="+tag+suffix);
            batch=new Batch(r.optJSONArray("data"),count,page,false);
        }else{
            String path=ROOT+(fans?"followers":"followings")+"?vmid="+mid+suffix;
            JSONObject response;
            if(!fans&&!term.isEmpty()){
                TreeMap<String,String> args=new TreeMap<>();
                args.put("vmid",mid);args.put("pn",""+page);args.put("ps",""+SIZE);
                args.put("order","desc");args.put("order_type",order);args.put("name",term);
                args.put("gaia_source","main_web");args.put("web_location","333.999");
                response=Bili.webGet(ROOT+"followings/search",args);
            }else response=Bili.get(path);
            JSONObject data=response.getJSONObject("data");
            batch=new Batch(data.optJSONArray("list"),data.optInt("total",-1),page,fans);
        }
        if(!batch.users.isEmpty()&&!Thread.currentThread().isInterrupted()){
            List<Long> ids=new ArrayList<>();for(Person u:batch.users)ids.add(u.mid);
            try{batch.broadcasts(Bili.liveStatus(ids),!fans&&visits);}
            catch(Exception ignored){/* Live metadata is optional. Keep the list usable. */}
        }
        return batch;
    }
    static JSONObject relation(long id)throws Exception{
        JSONObject r=Bili.get("/x/relation?fid="+id).getJSONObject("data");
        if(r.optLong("mid",id)!=id||!followed(r.optInt("attribute")))throw new Bili.Problem("关注状态已变化，请刷新");
        return r;
    }
    static String ids(Collection<Integer> values){
        StringJoiner joined=new StringJoiner(",");
        for(int id:values)if(id>0||id==SPECIAL)joined.add(Integer.toString(id));
        return joined.length()==0?"0":joined.toString();
    }
    static JSONObject saveGroups(Session actor,long id,Set<Integer> groups)throws Exception{
        return Bili.post(ROOT+"tags/addUsers"+DEVICE,"fids="+id+"&tagids="+Uri.encode(ids(groups)),actor);
    }
    static JSONObject saveOrder(Session actor,List<Integer> order)throws Exception{
        if(order.size()<2||Collections.min(order)<=0)throw new Bili.Problem("分组顺序无效");
        return Bili.post(ROOT+"tags/update_sort"+DEVICE,"tagids="+Uri.encode(ids(order)),actor);
    }
    static JSONObject changeGroup(Session actor,int id,String name)throws Exception{
        if(id<0||id==0&&name==null)throw new Bili.Problem("不能修改默认分组");
        if(name==null)return Bili.post(ROOT+"tag/del"+DEVICE,"tagid="+id,actor);
        if(id==0)return Bili.post(ROOT+"tag/create"+DEVICE,"tag="+Uri.encode(name),actor);
        return Bili.post(ROOT+"tag/update"+DEVICE,"tagid="+id+"&name="+Uri.encode(name),actor);
    }
    static JSONObject changeRelation(Session actor,long id,int action)throws Exception{
        if(id<=0||action!=1&&action!=2&&action!=7)throw new Bili.Problem("操作无效");
        return Bili.post(ROOT+"modify","fid="+id+"&act="+action+"&re_src=11",actor);
    }
}
