package dev.qingying.viewer;

import android.net.Uri;
import java.util.*;
import java.util.function.IntConsumer;

/** Snapshot of a single confirmation. Never expand a selection to other episodes of a show. */
final class HistoryDeletion {
    static final int BATCH_SIZE=50;
    static final class Batch {
        final List<String> ids=new ArrayList<>();
        final Set<String> keys=new LinkedHashSet<>();
        String form(){
            if(ids.isEmpty())throw new IllegalStateException("Empty history deletion");
            return "kid="+Uri.encode(String.join(",",ids))+"&jsonp=jsonp";
        }
    }
    final IntConsumer done;
    private final Map<String,Clip> selected=new LinkedHashMap<>();
    private final Deque<Batch> batches=new ArrayDeque<>();
    boolean planned;
    int removed;

    HistoryDeletion(Collection<Clip> items,IntConsumer done){
        for(Clip c:items)selected.put(Library.historyKey(c),c);
        this.done=done;
    }
    // A new playback after confirmation is new history, even in the same wall-clock second.
    void replayed(String key){selected.remove(key);}

    void plan(List<Clip> current){
        if(planned)return;
        planned=true;
        Map<String,Set<String>> byId=new LinkedHashMap<>();
        Set<String> seen=new HashSet<>();
        Batch local=new Batch();
        // History is newest first. Several local episode positions may share one server record.
        for(Clip c:current){
            String key=Library.historyKey(c);
            Clip original=selected.get(key);
            boolean chosen=original!=null&&c.recorded<=original.recorded;
            if(!chosen&&c.episodeId<=0&&!"season".equals(c.kind))continue;
            String id=WatchRecords.deletionId(c);
            if(id.isEmpty())continue;
            if(seen.add(id)&&chosen)byId.put(id,new LinkedHashSet<>());
            if(!chosen)continue;
            if(byId.containsKey(id))byId.get(id).add(key);
            else local.keys.add(key); // Only an older episode was selected. Keep the newer cloud row.
        }
        if(!local.keys.isEmpty())batches.add(local);
        Batch batch=null;
        for(Map.Entry<String,Set<String>> group:byId.entrySet()){
            if(batch==null||batch.ids.size()==BATCH_SIZE){batch=new Batch();batches.add(batch);}
            batch.ids.add(group.getKey());batch.keys.addAll(group.getValue());
        }
    }
    Batch next(){return batches.poll();}
    Set<String> accepted(Batch batch){
        batch.keys.retainAll(selected.keySet());
        removed+=batch.keys.size();
        return batch.keys;
    }
}
