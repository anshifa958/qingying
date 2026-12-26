package dev.qingying.viewer;

import java.util.*;

/** A parent landing page uses child id zero. The same child can appear in several tabs. */
final class LiveTags {
    static final int LIMIT=5, SHORTCUTS=9;
    static final class Tag {
        final int parent,id;
        final String name,pic;
        final boolean fresh;
        Tag(int parent,int id,String name,String pic,boolean fresh){
            this.parent=parent;this.id=id;this.name=name;this.pic=pic;this.fresh=fresh;
        }
        String title(){return id==0&&name.startsWith("全部")&&name.length()>2?name.substring(2):name;}
    }
    static final class Group {
        final String name;
        final List<Tag> tags=new ArrayList<>();
        int updates;
        Group(String name){this.name=name;}
    }
    final List<Group> groups=new ArrayList<>();
    private final Map<Integer,Tag> children=new LinkedHashMap<>(),parents=new LinkedHashMap<>();
    void add(String title,List<Tag> tags){
        Group group=new Group(title);
        Set<Integer> ids=new HashSet<>();
        for(Tag t:tags){
            if(t.parent<=0||t.id<0||t.name.isEmpty()||!ids.add(t.id==0?-t.parent:t.id))continue;
            group.tags.add(t);
            if(t.fresh)group.updates++;
            if(t.id==0)parents.put(t.parent,t);else children.putIfAbsent(t.id,t);
        }
        if(!group.tags.isEmpty())groups.add(group);
    }
    // The app feed can omit the entire area module. Fill slots with a mix of parent and child destinations.
    List<Tag> home(List<Tag> favorites){
        Map<Integer,Tag> slots=new LinkedHashMap<>();
        for(Tag t:favorites)if(t.id>0)slots.putIfAbsent(t.id,t);
        for(int code:new int[]{-14,145,-9,-1,86,35,-5,89,-15,-6}){
            Tag t=code<0?parents.get(-code):children.get(code);
            if(t!=null)slots.putIfAbsent(code,t);
        }
        for(Tag t:children.values()){
            if(slots.size()>=SHORTCUTS)break;
            slots.putIfAbsent(t.id,t);
        }
        return new ArrayList<>(slots.values()).subList(0,Math.min(SHORTCUTS,slots.size()));
    }
    static int index(List<Tag> tags,int id){
        for(int i=0;i<tags.size();i++)if(tags.get(i).id==id)return i;
        return -1;
    }
    static boolean append(List<Tag> tags,Tag tag){
        if(tag.id<=0||tag.parent<=0||tags.size()>=LIMIT||index(tags,tag.id)>=0)return false;
        tags.add(tag);return true;
    }
    static String ids(List<Tag> tags){
        StringJoiner s=new StringJoiner(",");
        for(Tag t:tags)s.add(Integer.toString(t.id));
        return s.toString();
    }
}
