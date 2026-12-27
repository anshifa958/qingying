package dev.qingying.viewer;

import java.util.*;
import java.util.stream.IntStream;

public final class FeedBatchTest {
    private static int checks;
    private static void check(boolean ok,String message){
        checks++;if(!ok)throw new AssertionError(message);
    }
    private static List<Integer> range(int from,int to){
        return new ArrayList<>(IntStream.range(from,to).boxed().toList());
    }
    private static FeedBatch<Integer> refresh(List<Integer> current){
        return new FeedBatch<>(true,true,current,Object::toString,n->n<0);
    }
    public static void main(String[] args){
        List<Integer> feed=new ArrayList<>();
        FeedBatch<Integer> first=refresh(feed);
        check(!first.collect(0,range(10,32)),"One response supplies ten");
        first.applyTo(feed);
        check(feed.equals(range(10,20)),"Cold start capped at ten");

        FeedBatch<Integer> append=new FeedBatch<>(true,false,feed,Object::toString,n->false);
        check(!append.collect(1,range(15,43)),"Pagination needs no top-up");
        append.applyTo(feed);
        check(feed.equals(range(10,43)),"Append unique items without refresh cap");

        FeedBatch<Integer> second=refresh(feed);
        check(second.collect(2,List.of(11,42,0,1,1,2,-1,3,4)),"Duplicates and hidden videos do not fill the batch");
        check(feed.equals(range(10,43)),"Do not publish a half-collected batch");
        check(!second.collect(3,range(3,19))&&second.lastPage==3,"Second response fills the batch");
        second.applyTo(feed);
        check(feed.stream().filter(n->n>=0).toList().equals(range(0,20)),"Ten new, ten old, no paginated tail");
        check(feed.contains(-1),"Keep hidden entries for undo");
        check(second.addedCount()==11&&feed.get(second.addedCount())==10,"Boundary before first old item even with hidden cards");

        FeedBatch<Integer> third=refresh(feed);
        check(!third.collect(4,range(10,30)),"Older dropped items become eligible again");
        third.applyTo(feed);
        List<Integer> expected=range(20,30);expected.addAll(range(0,10));
        check(feed.stream().filter(n->n>=0).toList().equals(expected),"Previous ten stay in their original order");

        List<Integer> before=List.copyOf(feed);
        FeedBatch<Integer> empty=refresh(feed);
        check(empty.collect(5,before)&&empty.collect(6,List.of())&&!empty.collect(7,before),"Retries are bounded");
        empty.applyTo(feed);
        check(!empty.hasContent()&&feed.equals(before),"No new videos leaves list intact");
        FeedBatch<Integer> partial=refresh(feed);
        check(partial.collect(8,List.of(99,99))&&partial.hasContent(),"Retain useful results if top-up fails");
        partial.applyTo(feed);
        check(feed.size()==11&&feed.get(0)==99&&feed.subList(1,11).equals(range(20,30)),"Partial page cannot displace previous ten");
        check(partial.addedCount()==1,"Boundary follows a partial response");

        FeedBatch<Integer> hot=new FeedBatch<>(false,true,feed,Object::toString,n->false);
        check(!hot.collect(1,range(10,40)),"Other lanes do not refill");
        hot.applyTo(feed);
        check(feed.equals(range(10,40)),"Other lanes still replace their entire list");
        System.out.println("PASS "+checks+" recommendation refresh and pagination checks.");
    }
}
