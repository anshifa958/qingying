package dev.qingying.viewer;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Live qn values and names are independent of the on-demand quality table. */
final class LiveQuality {
    private static final int ORIGINAL=10000;
    static final String DEFAULT="quality_live";
    static final String PLAY_INFO="https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo";
    static final int[] IDS={10000,400,250,150,80};
    static final String[] TITLES={"原画","蓝光","超清","高清","流畅"};
    private static final java.util.regex.Pattern RESOLUTION=java.util.regex.Pattern.compile(
        "(?i)\\d{3,5}\\s*(?:p|[x×]\\s*\\d{3,5})|\\d+\\s*k(?!bps)");
    private LiveQuality(){}

    static String request(long room,int desired,String mix,long now){
        if(room<=0||desired<0)throw new IllegalArgumentException();
        return PLAY_INFO+"?"+Wbi.query(Wbi.fields("room_id",""+room,"protocol","0,1","format","0,1,2",
            "codec","0,1,2","qn",""+(desired==Quality.BEST?ORIGINAL:desired),"platform","web","web_location","444.8",
            "ptype","8","dolby","5","panorama","1"),mix,now);
    }
    static boolean compatible(String protocol,String codec){
        if(protocol==null||codec==null||!protocol.toLowerCase(Locale.ROOT).contains("hls"))return false;
        return codec.toLowerCase(Locale.ROOT).startsWith("avc")||"hevc".equals(codec)||"av1".equals(codec);
    }
    // Bandwidth only distinguishes two representations of the same codec at the same qn.
    static boolean prefer(long candidate,long current,int candidatePreference,int currentPreference){
        if(candidatePreference!=currentPreference)return candidatePreference>currentPreference;
        if(candidate>0&&current>0&&candidate!=current)return candidate<current;
        return candidate>0&&current<=0;
    }
    static String label(int qn,Map<Integer,String> labels){
        String desc=labels.get(qn);
        if(desc!=null&&!desc.trim().isEmpty()&&!"null".equalsIgnoreCase(desc.trim()))return desc.trim();
        return title(qn);
    }
    static int index(int qn){for(int i=0;i<IDS.length;i++)if(IDS[i]==qn)return i;return 0;}
    static String title(int qn){
        int i=index(qn);
        if(IDS[i]==qn)return TITLES[i];
        return switch(qn){
            case 15000->"2K";case 20000->"4K";case 25000->"4K 原画";case 30000->"杜比";
            default->"画质 "+qn;
        };
    }
    static String withSize(String name,int width,int height){
        if(width<=0||height<=0||RESOLUTION.matcher(name).find())return name;
        int shortSide=Math.min(width,height);
        String size=switch(shortSide){
            case 240,360,480,540,720,1080,1440,2160,4320->shortSide+"P";
            default->width+"×"+height;
        };
        return size+" "+name;
    }
    /** The preferred qn is a ceiling on metered connections, even for original-only broadcasts. */
    static int singleOption(Collection<Integer> actual,Set<Integer> offered,boolean unmeteredWifi){
        if(!unmeteredWifi||actual.size()!=1||offered.size()!=1)return -1;
        int only=actual.iterator().next();
        return only>0&&offered.contains(only)?only:-1;
    }
    // FLV can arrive in the middle of a GOP. Give a flowing stream time for its next key frame.
    static long remainingStartMs(long elapsed,boolean receiving){
        return Math.max(0,(receiving?4500L:1500L)-Math.max(0,elapsed));
    }

    /** Only called for a compatible codec with at least one usable endpoint. */
    static boolean addOptions(Set<Integer> options,int current,int[] accepted){
        if(current<=0)return false;
        options.add(current);
        boolean declared=false;
        for(int q:accepted)if(q>0){options.add(q);declared=true;}
        return declared;
    }
    /** A server may return original quality for a stale qn. Retry one advertised lower tier at most. */
    static int retry(int requested,Collection<Integer> actual,Collection<Integer> advertised){
        if(requested<=1||Quality.floor(requested,actual)>0)return -1;
        return Quality.floor(requested-1,advertised);
    }
}
