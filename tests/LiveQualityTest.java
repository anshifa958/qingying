package dev.qingying.viewer;

import java.util.*;

public final class LiveQualityTest {
    private static int count;
    private static void check(boolean value){
        if(!value)throw new AssertionError("Live quality assertion "+count);
        count++;
    }
    public static void main(String[] args){
        String mix="0123456789abcdef0123456789abcdef";
        String path=LiveQuality.request(17,0,mix,1700000000L);
        check(path.contains("room_id=17&")&&path.contains("&qn=10000&"));
        check(path.contains("&w_rid=")&&path.contains("&wts=1700000000"));
        check(path.contains("codec=0%2C1%2C2&")&&path.contains("format=0%2C1%2C2&")&&path.contains("platform=web&"));
        check(LiveQuality.request(17,250,mix,1700000000L).contains("&qn=250&"));
        check(LiveQuality.index(10000)==0);
        check(LiveQuality.index(250)==2);
        check(LiveQuality.index(12345)==0);
        check(LiveQuality.title(250).equals("超清"));
        check(LiveQuality.compatible("http_hls","avc"));
        check(LiveQuality.compatible("HLS","AVC1"));
        check(!LiveQuality.compatible("http_stream","avc"));
        check(LiveQuality.compatible("http_hls","hevc")&&LiveQuality.compatible("http_hls","av1"));
        check(!LiveQuality.compatible("http_hls","unknown"));
        check(!LiveQuality.prefer(300,350,2,4)&&LiveQuality.prefer(0,350,4,2));
        check(LiveQuality.prefer(700,300,4,3)&&!LiveQuality.prefer(300,700,2,3));
        check(LiveQuality.prefer(300,350,3,3)&&!LiveQuality.prefer(0,350,3,3));
        check(!LiveQuality.prefer(300,300,2,4)&&LiveQuality.prefer(0,0,4,2));
        check(!LiveQuality.compatible(null,"avc"));
        check(!LiveQuality.compatible("http_hls",null));
        Map<Integer,String> names=Map.of(10000,"  原画  ",400,"蓝光",250,"超清",150,"高清",80,"流畅",2,"null");
        check(LiveQuality.label(10000,names).equals("原画"));
        check(LiveQuality.label(10000,Map.of()).equals("原画"));
        check(LiveQuality.label(80,names).equals("流畅"));
        check(LiveQuality.label(80,Map.of()).equals("流畅"));
        check(LiveQuality.label(400,Map.of(400,"null")).equals("蓝光"));
        check(LiveQuality.label(25000,Map.of()).equals("4K 原画"));
        check(LiveQuality.label(30000,Map.of(30000,"杜比视界")).equals("杜比视界"));
        check(LiveQuality.withSize("原画",1600,1280).equals("1600×1280 原画"));
        check(LiveQuality.withSize("蓝光",1920,1080).equals("1080P 蓝光"));
        check(LiveQuality.withSize("超清",720,1280).equals("720P 超清"));
        check(LiveQuality.withSize("超清",0,720).equals("超清"));
        check(LiveQuality.withSize("蓝光 1080p 60帧",1920,1080).equals("蓝光 1080p 60帧"));
        check(LiveQuality.withSize("4K 原画",3840,2160).equals("4K 原画"));
        check(LiveQuality.withSize("原画 1920×1080",1920,1080).equals("原画 1920×1080"));
        check(LiveQuality.label(2,names).equals("画质 2"));
        NavigableSet<Integer> choices=new TreeSet<>(Collections.reverseOrder());
        check(!LiveQuality.addOptions(choices,0,new int[]{10000,400}));
        check(choices.isEmpty());
        check(!LiveQuality.addOptions(choices,10000,new int[]{}));
        check(choices.equals(Set.of(10000)));
        check(LiveQuality.addOptions(choices,10000,new int[]{-1,80,400,80,0,250}));
        check(LiveQuality.addOptions(choices,250,new int[]{400,150}));
        check(new ArrayList<>(choices).equals(List.of(10000,400,250,150,80)));
        check(LiveQuality.retry(400,List.of(10000),choices)==250);
        check(LiveQuality.retry(400,List.of(10000,400),choices)==-1);
        check(LiveQuality.retry(400,List.of(250),choices)==-1);
        check(LiveQuality.retry(80,List.of(10000),choices)==-1);
        check(LiveQuality.retry(1,List.of(10000),choices)==-1);
        check(LiveQuality.retry(0,List.of(10000),choices)==-1);
        check(LiveQuality.singleOption(List.of(10000),Set.of(10000),true)==10000);
        check(LiveQuality.singleOption(List.of(10000),Set.of(10000),false)==-1);
        check(LiveQuality.singleOption(List.of(10000),choices,true)==-1);
        check(LiveQuality.singleOption(List.of(10000),Set.of(400),true)==-1);
        check(LiveQuality.singleOption(List.of(),Set.of(),true)==-1);
        check(LiveQuality.remainingStartMs(1500,false)==0);
        check(LiveQuality.remainingStartMs(1500,true)==3000);
        check(LiveQuality.remainingStartMs(4499,true)==1);
        check(LiveQuality.remainingStartMs(4531,true)==0);
        int[] ids={10000,400,250,150,80};
        for(int live=1;live<32;live++)for(int menu=0;menu<32;menu++)for(int desired:ids){
            List<Integer> actual=new ArrayList<>(),offered=new ArrayList<>();
            for(int i=0;i<ids.length;i++){
                if((live&(1<<i))!=0)actual.add(ids[i]);
                if((menu&(1<<i))!=0)offered.add(ids[i]);
            }
            int expected=-1;
            if(actual.stream().noneMatch(q->q<=desired))
                for(int q:offered)if(q<desired){expected=q;break;}
            check(LiveQuality.retry(desired,actual,offered)==expected);
        }
        System.out.println(count+" live quality checks passed.");
    }
}
