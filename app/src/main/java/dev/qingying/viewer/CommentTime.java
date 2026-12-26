package dev.qingying.viewer;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Relative timestamps for comments and feed cards. Playback, history and schedules use their own clocks. */
final class CommentTime {
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA);
    private static final DateTimeFormatter SHORT=DateTimeFormatter.ofPattern("M月d日",Locale.CHINA);
    private static final DateTimeFormatter LONG=DateTimeFormatter.ofPattern("yyyy年M月d日",Locale.CHINA);
    final String text;
    final long next;
    private CommentTime(String text,long next){this.text=text;this.next=next;}

    // Some feeds send a text label instead of an epoch. Avoid printing raw numeric fields as dates.
    static String label(long seconds,String fallback){
        String text=fallback.trim();
        if(seconds<=0&&!text.isEmpty()&&Character.isDigit(text.charAt(0))){
            try{seconds=Long.parseLong(text);text="";}catch(NumberFormatException ignored){}
        }
        if(seconds>0&&seconds<253402300800L)
            return at(seconds,"",System.currentTimeMillis()/1000,ZoneId.systemDefault()).text;
        if(text.endsWith("发布"))text=text.substring(0,text.length()-2).trim();
        return text;
    }

    static CommentTime at(long created,String description,long now,ZoneId zone){
        String label=description.trim();
        if(label.endsWith("发布"))label=label.substring(0,label.length()-2).trim();
        if(created<=0)return new CommentTime(label,0);
        created=Math.min(now,created);
        long age=now-created;
        if(age<86400){
            long unit=age<3600?60:3600;
            // Local receipts may lack time_desc. Recalculate after the first display as it ages.
            if(!label.endsWith("分钟前")&&!label.endsWith("小时前"))
                label=age<60?"刚刚":age/unit+(unit==60?"分钟前":"小时前");
            return new CommentTime(label,created+(age/unit+1)*unit);
        }
        ZonedDateTime posted=Instant.ofEpochSecond(created).atZone(zone);
        LocalDate today=Instant.ofEpochSecond(now).atZone(zone).toLocalDate();
        long days=today.toEpochDay()-posted.toLocalDate().toEpochDay();
        if(days>=1&&days<=3){
            String day=days==1?"昨天 "+CLOCK.format(posted):days+"天前";
            return new CommentTime(day,today.plusDays(1).atStartOfDay(zone).toEpochSecond());
        }
        return new CommentTime((posted.getYear()==today.getYear()?SHORT:LONG).format(posted),0);
    }
}
