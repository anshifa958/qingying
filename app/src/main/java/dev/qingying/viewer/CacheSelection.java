package dev.qingying.viewer;

import java.util.*;
import java.util.function.Predicate;

/** Selections are independent of the scrolling window, display order and shared BV IDs. */
final class CacheSelection {
    final List<Clip> items=new ArrayList<>();
    final BitSet eligible=new BitSet(),picked=new BitSet();
    final int current;
    CacheSelection(Clip clip,VideoQueue queue){
        if(queue!=null&&queue.series()&&!queue.trailer()){
            for(int i=0;i<queue.count();i++)items.add(queue.at(i));
            current=queue.index();
        }else if(clip.episodes.size()>1){
            for(int i=0;i<clip.episodes.size();i++){
                Clip.Part part=clip.episodes.get(i);
                Clip c=Clip.decode(clip.encode());c.page=i+1;c.cid=part.cid;c.duration=part.duration;
                c.episode=part.name;c.title="P"+(i+1)+"  "+Clip.or(c.episode,c.title);items.add(c);
            }
            current=Math.max(0,Math.min(clip.page-1,items.size()-1));
        }else{current=0;items.add(Clip.decode(clip.encode()));}
    }
    void update(Predicate<Clip> available){
        eligible.clear();
        for(int i=0;i<items.size();i++){
            Clip c=items.get(i);
            if(!c.noDownload&&c.cid>0&&"video".equals(c.kind)&&available.test(c))eligible.set(i);
        }
        picked.and(eligible);
    }
    boolean all(){return !eligible.isEmpty()&&eligible.equals(picked);}
    void toggleAll(){if(all())picked.clear();else picked.or(eligible);}
    void toggle(int index){if(eligible.get(index))picked.flip(index);}
    boolean canSubmit(int quality){return quality>0&&!picked.isEmpty();}
    List<Clip> selected(){
        List<Clip> result=new ArrayList<>();
        for(int i=picked.nextSetBit(0);i>=0;i=picked.nextSetBit(i+1))result.add(items.get(i));
        return result;
    }
}
