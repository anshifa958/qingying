package dev.qingying.viewer;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Public video identifiers and localized counts in mobile feed cards. */
final class FeedNumbers {
    private static final String DIGITS="FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf";
    private static final int[] POSITION={11,10,3,8,4,6,5,7,9};
    private static final Pattern COUNT=Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*([万亿]?)");
    private static final Pattern LIKES=Pattern.compile("([0-9]+(?:\\.[0-9]+)?\\s*[万亿]?)\\s*(?:人|个)?(?:点赞|赞)");
    // Encode the numeric video ID once, so opening, sharing and de-duplicating a card need no extra lookup.
    static String bvid(long id){
        if(id<=0||id>=(1L<<51))return "";
        char[] text="BV1000000000".toCharArray();
        long value=(id|(1L<<51))^23442827791579L;
        for(int position:POSITION){
            text[position]=DIGITS.charAt((int)(value%58));value/=58;
        }
        return new String(text);
    }
    static long count(String label){
        if(label==null||label.length()>64)return 0;
        Matcher parsed=COUNT.matcher(label.trim().replace(",","").replace("，",""));
        if(!parsed.lookingAt())return 0;
        int power="亿".equals(parsed.group(2))?8:"万".equals(parsed.group(2))?4:0;
        try{
            BigDecimal n=new BigDecimal(parsed.group(1)).movePointRight(power);
            return n.compareTo(BigDecimal.valueOf(Long.MAX_VALUE))>0?0:n.longValue();
        }catch(NumberFormatException ignored){return 0;}
    }
    static long likes(String reason){
        if(reason==null||reason.length()>256)return 0;
        Matcher parsed=LIKES.matcher(reason.replace(",","").replace("，",""));
        return parsed.find()?count(parsed.group(1)):0;
    }
    private FeedNumbers(){}
}
