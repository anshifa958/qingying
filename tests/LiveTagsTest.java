package dev.qingying.viewer;

import java.util.*;
import static dev.qingying.viewer.LiveTags.*;

public final class LiveTagsTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    private static Tag child(int id){return new Tag(2,id,"分区"+id,"",false);}
    public static void main(String[] args){
        LiveTags tags=new LiveTags();
        Tag online=new Tag(2,0,"全部网游","",false),voice=new Tag(14,0,"全部聊天室","",false);
        Tag fresh=new Tag(2,86,"英雄联盟","",true);
        tags.add("推荐",List.of(fresh,child(35),fresh,child(-1)));
        tags.add("网游",List.of(online,fresh,child(89),child(1),child(2),child(3),child(4),child(5),child(6)));
        tags.add("聊天室",List.of(voice));
        tags.add("无效",List.of(new Tag(0,23,"其他","",false)));
        check(tags.groups.size()==3&&tags.groups.get(0).tags.size()==2);
        check(tags.groups.get(0).updates==1&&tags.groups.get(1).updates==1);
        check(voice.title().equals("聊天室")&&online.title().equals("网游"));
        check(tags.home(List.of()).get(0)==voice&&tags.home(List.of()).size()==9);
        List<Tag> draft=new ArrayList<>();
        check(!append(draft,voice)&&append(draft,child(308))&&append(draft,fresh));
        check(!append(draft,child(86))&&index(draft,86)==1);
        check(append(draft,child(2))&&append(draft,child(3))&&append(draft,child(4)));
        check(!append(draft,child(5))&&ids(draft).equals("308,86,2,3,4"));
        List<Tag> quick=tags.home(draft);
        check(quick.size()==9&&quick.subList(0,5).equals(draft)&&quick.get(5)==voice);
        check(quick.stream().filter(t->t.id==86).count()==1);
        draft.remove(1);check(ids(draft).equals("308,2,3,4")&&index(draft,86)==-1);
        check(ids(List.of()).isEmpty());
        LiveTags compact=new LiveTags();compact.add("推荐",List.of(fresh));
        check(compact.home(List.of()).size()==1&&compact.home(List.of(fresh)).size()==1);
        System.out.println("PASS live tag grouping, parent routing, home order, edit limit and deduplication.");
    }
}
