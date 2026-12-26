package dev.qingying.viewer;

import java.util.*;

public final class QualityTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(Quality.IDS.length==15&&Quality.TITLES.length==15);
        check(Quality.floor(80,Arrays.asList(16,112,32,64))==64);
        check(Quality.floor(116,Arrays.asList(120,80,112,100))==112);
        check(Quality.floor(112,Arrays.asList(116,64,80))==80);
        check(Quality.floor(64,Arrays.asList(80,120))==-1);
        check(Quality.floor(0,Arrays.asList(80,129,null,-1))==129);
        int[] ids=Quality.IDS;
        long n=0;
        for(int mask=0;mask<(1<<(ids.length-1));mask++){
            List<Integer> choices=new ArrayList<>();
            for(int i=1;i<ids.length;i++)if((mask&(1<<(i-1)))!=0)choices.add(ids[i]);
            for(int target:ids){
                int expected=-1;
                for(int q:choices)if(target==0||q<=target){expected=q;break;}
                check(expected==Quality.floor(target,choices));n++;
            }
        }
        System.out.println(n+" quality combinations passed.");
    }
}
