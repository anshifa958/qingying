package dev.qingying.viewer;

import java.util.*;
import java.util.regex.*;

/** Position math shared by the scrub preview, comment links and chapter links. */
final class Timeline {
    private Timeline(){}
    // Approximate the measured half-screen swipes of 34.5s, 39s and 48.6s for
    // 217s, 417s and 1048s videos. Only the slider maps to the entire duration.
    static long swipe(long originMs,long durationMs,float screenFraction){
        if(durationMs<=0)return 0;
        double spanMs=Math.min(durationMs,Math.min(180000,45000+1620*Math.sqrt(durationMs/1000.0)));
        return Math.max(0,Math.min(durationMs,originMs+Math.round(screenFraction*spanMs)));
    }
    static final class Link {
        final int start,end,seconds;
        Link(int a,int b,int value){start=a;end=b;seconds=value;}
    }
    private static final Pattern CLOCK=Pattern.compile(
        "(?<![0-9:：])(?:([0-9]{1,2})[:：])?([0-9]{1,3})[:：]([0-9]{2})(?![0-9:：])");
    static List<Link> links(CharSequence text,int duration){
        if(text==null||duration<=0)return Collections.emptyList();
        Matcher matcher=CLOCK.matcher(text);
        List<Link> out=new ArrayList<>();
        while(matcher.find()){
            int h=matcher.group(1)==null?0:Integer.parseInt(matcher.group(1));
            int m=Integer.parseInt(matcher.group(2)),s=Integer.parseInt(matcher.group(3));
            if(s>=60||matcher.group(1)!=null&&(m>=60||matcher.group(2).length()!=2))continue;
            int value=h*3600+m*60+s;
            if(value<duration)out.add(new Link(matcher.start(),matcher.end(),value));
        }
        return out;
    }
    /** Some video-shot manifests start with an extra zero sentinel before the first actual tile. */
    static int frame(int[] times,int second,int capacity){
        if(times==null||times.length==0||capacity<=0)return -1;
        int low=0,high=times.length;
        while(low<high){
            int mid=(low+high)>>>1;
            if(times[mid]<=second)low=mid+1;else high=mid;
        }
        int offset=times.length>1&&times[0]==0&&times[1]==0?1:0;
        return Math.min(capacity-1,Math.max(0,low-1-offset));
    }
}
