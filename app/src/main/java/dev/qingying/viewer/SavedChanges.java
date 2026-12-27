package dev.qingying.viewer;

import android.os.SystemClock;
import java.util.*;

/** Confirmed writes shared by the open lists and their next, possibly delayed, responses. */
final class SavedChanges {
    static final long LATER=0;
    private final List<Edit> edits=new ArrayList<>();
    final FavoriteSubscriptions.Changes subscriptions=new FavoriteSubscriptions.Changes();
    private static final class Edit {
        final long folder,id,until;
        final int type;
        final Clip added;
        Edit(long folder,long id,int type,Clip video,long now){
            this.folder=folder;this.id=id;this.type=type;until=now+30000;
            added=video==null?null:Clip.decode(video.encode());
            if(added!=null&&folder!=LATER){
                added.favoriteId=id;added.favoriteType=type;added.favoriteAt=System.currentTimeMillis()/1000;
            }
        }
        boolean matches(Clip c){
            if(folder==LATER)return id==c.aid;
            return c.favoriteId>0?c.favoriteId==id&&c.favoriteType==type:type==2&&c.aid==id;
        }
    }
    void clear(){edits.clear();subscriptions.clear();}
    void record(long folder,long id,int type,Clip added,long now){
        edits.removeIf(e->e.until<=now||e.folder==folder&&e.id==id&&e.type==type);
        edits.add(new Edit(folder,id,type,added,now));
    }
    boolean contains(long folder,long aid,boolean fallback){
        long now=SystemClock.elapsedRealtime();
        for(Edit e:edits)if(e.folder==folder&&e.id==aid&&e.type==2&&now<e.until)return e.added!=null;
        return fallback;
    }
    void apply(long folder,List<Clip> list,long now){
        apply(folder,list,now,true);
    }
    void apply(long folder,List<Clip> list,long now,boolean includeAdditions){
        edits.removeIf(e->e.until<=now);
        for(Edit e:edits)if(e.folder==folder){
            if(e.added==null)list.removeIf(e::matches);
            else if(includeAdditions&&list.stream().noneMatch(e::matches))list.add(0,e.added);
        }
    }
    static void changed(MainActivity a,long folder,long id,int type,Clip added){
        if(!a.account.logged||folder<0||id<=0||type<=0)return;
        a.account.saved.record(folder,id,type,added,SystemClock.elapsedRealtime());
        for(Page page:a.pages)if(page instanceof SavedPage&&!page.ended)
            ((SavedPage)page).mediaChanged(folder,added!=null);
    }
}
