package dev.qingying.viewer;

import java.util.*;

public final class TimelineTest {
    private static int checks;
    private static void verify(boolean ok){
        if(!ok)throw new AssertionError("Timeline case "+(checks+1));checks++;
    }
    public static void main(String[] args){
        verify(Math.abs(Timeline.swipe(0,217000,.5f)-34530)<200);
        verify(Math.abs(Timeline.swipe(0,417000,.5f)-38950)<200);
        verify(Math.abs(Timeline.swipe(0,1048000,.5f)-48624)<200);
        verify(Timeline.swipe(210000,417000,-.5f)==210000-Timeline.swipe(0,417000,.5f));
        verify(Timeline.swipe(0,15000,.5f)==7500);
        verify(Timeline.swipe(3000,417000,-1)==0);
        verify(Timeline.swipe(400000,417000,1)==417000);
        verify(Timeline.swipe(0,14400000,1)==180000);
        verify(Timeline.swipe(7500,8000,0)==7500);
        verify(Timeline.swipe(0,0,1)==0);
        String text="片头00:00 第三段 1:06 结尾 01：09：07 然后 80:45";
        List<Timeline.Link> hits=Timeline.links(text,5400);
        verify(hits.size()==4);
        int i=0;
        for(int value:new int[]{0,66,4147,4845})verify(hits.get(i++).seconds==value);
        verify(text.substring(hits.get(2).start,hits.get(2).end).equals("01：09：07"));
        verify(Timeline.links("1:7 1:67 2:00 1234:23 1:2:03 10:89:00 01:020 1:22:55:01",120).isEmpty());
        verify(Timeline.links("0:00",0).isEmpty());
        verify(Timeline.links(null,300).isEmpty());
        verify(Timeline.links("0:01 ".repeat(1000),12).size()==1000);
        int[] times={0,0,7,13,21,25,70};
        verify(Timeline.frame(times,-1,100)==0);
        verify(Timeline.frame(times,0,100)==0);
        verify(Timeline.frame(times,6,100)==0);
        verify(Timeline.frame(times,7,100)==1);
        verify(Timeline.frame(times,26,100)==4);
        verify(Timeline.frame(times,300,100)==5);
        verify(Timeline.frame(times,300,4)==3);
        verify(Timeline.frame(new int[]{0,7,13},7,10)==1);
        verify(Timeline.frame(new int[]{0},15,1)==0);
        verify(Timeline.frame(times,10,0)==-1);
        verify(Timeline.frame(null,70,10)==-1);
        for(int total=1;total<126;total++){
            int[] array=new int[total+1];for(int n=1;n<=total;n++)array[n]=(n-1)*3;
            for(int t=0;t<=total*3;t++)verify(Timeline.frame(array,t,total)==Math.min(total-1,t/3));
        }
        System.out.println("PASS "+checks+" timestamp and preview cases.");
    }
}
