package dev.qingying.viewer;

import java.util.*;
import java.util.regex.*;

/** Groups are views over existing files. Distinct seasons with identical names stay separate. */
final class OfflineCatalog {
    private static final Pattern NUMBER=Pattern.compile("^第\\s*([0-9]+(?:\\.[0-9]+)?)\\s*[集话]");
    static final class Group {
        final long season;
        final String name;
        final List<Clip> items=new ArrayList<>();
        long bytes;
        Group(Clip c,long season){
            this.season=season;name=season>0?show(c):c.title;
        }
        boolean matches(String query){
            if(query.isEmpty()||name.toLowerCase(Locale.ROOT).contains(query))return true;
            for(Clip c:items)if((c.title+" "+c.author+" "+episode(c)).toLowerCase(Locale.ROOT).contains(query))return true;
            return false;
        }
    }
    static String show(Clip clip){
        if(clip.episodeId<=0)return clip.title;
        return Clip.or(clip.author,clip.title.split("  +",2)[0]);
    }
    static String episode(Clip clip){
        if(clip.episodeId<=0)return clip.author;
        return String.join(" ",EpisodePicker.title(clip)).replaceFirst("^第 ([0-9.]+) 话","第$1话");
    }
    static List<Clip> selectedFiles(List<Clip> files,Set<String> selected,boolean forComments){
        List<Clip> picked=new ArrayList<>();
        for(Clip c:files)if(selected.contains(c.uri)
                &&(!forComments||c.offlineVideo()&&!OfflineCache.updating(c)))picked.add(c);
        return picked;
    }
    static List<Group> groups(List<Clip> newest,long folder){
        List<Group> out=new ArrayList<>();
        Map<Long,Group> shows=new HashMap<>();
        for(Clip c:newest){
            long season=c.episodeId>0?c.seasonId:0;
            if(folder>0&&season!=folder)continue;
            boolean grouped=folder==0&&season>0;
            Group group=grouped?shows.get(season):null;
            if(group==null){
                group=new Group(c,grouped?season:0);out.add(group);
                if(grouped)shows.put(season,group);
            }
            group.items.add(c);
        }
        if(folder>0)out.sort((a,b)->ORDER.compare(a.items.get(0),b.items.get(0)));
        else for(Group g:out)if(g.season>0)g.items.sort(ORDER);
        return out;
    }
    private static double number(Clip c){
        Matcher m=NUMBER.matcher(c.episode);
        return m.find()?Double.parseDouble(m.group(1)):Double.MAX_VALUE;
    }
    private static final Comparator<Clip> ORDER=Comparator.comparingInt((Clip c)->"预告".equals(c.zone)?1:0)
        .thenComparingDouble(OfflineCatalog::number).thenComparingLong(c->c.published).thenComparingLong(c->c.episodeId);
}
