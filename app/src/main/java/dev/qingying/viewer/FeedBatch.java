package dev.qingying.viewer;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/** Collect one user action before publishing it, even when several responses are needed. */
final class FeedBatch<T> {
    static final int REFRESH_SIZE=10;
    private static final int MAX_PAGES=3;
    private final boolean recommend,refresh;
    private final Function<T,String> key;
    private final Predicate<T> hidden;
    private final Set<String> seen=new HashSet<>();
    private final List<T> fresh=new ArrayList<>();
    private int pages,visible;
    int lastPage;

    FeedBatch(boolean recommend,boolean refresh,List<T> current,Function<T,String> key,Predicate<T> hidden){
        this.recommend=recommend;this.refresh=refresh;this.key=key;this.hidden=hidden;
        if(recommend||!refresh)for(T item:current)seen.add(key.apply(item));
    }
    boolean collect(int page,List<T> result){
        lastPage=page;pages++;
        for(T item:result){
            if(!seen.add(key.apply(item)))continue;
            // Keep hidden cards available for undo, without counting them towards the ten.
            fresh.add(item);
            if(!hidden.test(item))visible++;
            if(recommend&&refresh&&visible==REFRESH_SIZE)break;
        }
        return recommend&&pages<MAX_PAGES&&visible<(refresh?REFRESH_SIZE:1);
    }
    T firstNew(){return fresh.isEmpty()?null:fresh.get(0);}
    boolean hasContent(){return visible>0;}
    // Includes hidden cards, so the boundary survives hide/undo and partial responses.
    int addedCount(){return fresh.size();}
    void applyTo(List<T> current){
        if(!hasContent())return;
        if(refresh){
            // Only the first ten visible cards survive a refresh. There is no permanent
            // exclusion list, so cards that have left the feed can be recommended again.
            int keep=0;
            if(recommend){
                int count=0;
                while(keep<current.size()&&count<REFRESH_SIZE){
                    if(!hidden.test(current.get(keep++)))count++;
                }
            }
            current.subList(keep,current.size()).clear();
        }
        current.addAll(refresh?0:current.size(),fresh);
    }
}
