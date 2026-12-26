package dev.qingying.viewer;

import java.util.Collection;

/** Ordered player quality IDs. A preference is an upper bound, not a request for entitlement. */
final class Quality {
    static final int BEST = 0;
    static final int[] IDS = {0,129,127,126,125,120,116,112,100,80,74,64,32,16,6};
    static final String[] TITLES = {"自动（可用最高）","HDR Vivid","8K 超高清","杜比视界","HDR 真彩",
        "4K 超高清","1080P 60帧","1080P 高码率","智能修复","1080P 高清","720P 60帧",
        "720P 准高清","480P 标清","360P 流畅","240P 极速"};
    private static final String[] BADGES = {"自动","HDR Vivid","8K","杜比","HDR","4K","1080P60",
        "1080P+","智能修复","1080P","720P60","720P","480P","360P","240P"};

    static int index(int id){
        for(int i=0;i<IDS.length;i++)if(IDS[i]==id)return i;
        return -1;
    }
    static String title(int id){int i=index(id);return i<0?"画质 "+id:TITLES[i];}
    static String badge(int id){int i=index(id);return i<0?String.valueOf(id):BADGES[i];}

    /** Only actual, playable representations participate. Never silently use a more expensive one. */
    static int floor(int target, Collection<Integer> available){
        int result=-1;
        for(Integer value:available){
            if(value==null||value<=0)continue;
            if((target==BEST||value<=target)&&value>result)result=value;
        }
        return result;
    }
    static int lowest(Collection<Integer> available){
        int result=-1;
        for(Integer value:available)if(value!=null&&value>0&&(result<0||value<result))result=value;
        return result;
    }
    private Quality(){}
}
