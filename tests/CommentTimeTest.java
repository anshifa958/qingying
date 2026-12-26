package dev.qingying.viewer;

import java.time.*;

public final class CommentTimeTest {
    private static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private static long seconds(String value){return LocalDateTime.parse(value).atZone(ZONE).toEpochSecond();}
    private static final long NOW=seconds("2026-12-26T18:56:00");
    private static void check(long age,String expected){
        String actual=CommentTime.at(NOW-age,"",NOW,ZONE).text;
        if(!expected.equals(actual))throw new AssertionError(age+"s: expected "+expected+", got "+actual);
    }
    private static void check(String posted,String description,String expected,String next){
        CommentTime value=CommentTime.at(seconds(posted),description,NOW,ZONE);
        if(!expected.equals(value.text)||value.next!=(next.isEmpty()?0:seconds(next)))
            throw new AssertionError(posted+" => "+value.text+" next "+value.next);
    }
    public static void main(String[] args){
        check(-2,"刚刚");
        check(0,"刚刚");
        check(59,"刚刚");
        check(60,"1分钟前");
        check(12*60+59,"12分钟前");
        check(3599,"59分钟前");
        check(3600,"1小时前");
        check(86399,"23小时前");
        check(86400,"昨天 18:56");
        check(NOW,"");
        check(NOW+1,"");
        check("2026-12-26T18:54:44","76秒前发布","1分钟前","2026-12-26T18:56:44");
        check("2026-12-26T18:44:10","11分钟前发布","11分钟前","2026-12-26T18:56:10");
        check("2026-12-25T19:01:12","23小时前发布","23小时前","2026-12-26T19:01:12");
        check("2026-12-25T17:50:50","1天前发布","昨天 17:50","2026-12-27T00:00");
        check("2026-12-24T22:12:56","1天前发布","2天前","2026-12-27T00:00");
        check("2026-12-23T21:10","2天前发布","3天前","2026-12-27T00:00");
        check("2026-12-22T23:01","3天前发布","12月22日","");
        check("2024-12-24T13:23:59","732天前发布","2024年12月24日","");
        if(!CommentTime.at(0,"12分钟前发布",NOW,ZONE).text.equals("12分钟前"))throw new AssertionError("Missing timestamp");
        if(!CommentTime.at(seconds("2025-12-31T23:59"),"",seconds("2026-01-01T00:05"),ZONE).text.equals("6分钟前"))
            throw new AssertionError("New Year");
        System.out.println("PASS comment time boundaries.");
    }
}
