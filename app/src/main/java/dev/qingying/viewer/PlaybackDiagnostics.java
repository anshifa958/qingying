package dev.qingying.viewer;

import java.util.ArrayDeque;

/** A bounded in-memory trace for the current item. It never holds requests, URLs or error text. */
final class PlaybackDiagnostics {
    private static final int LIMIT=4;
    private final ArrayDeque<Attempt> attempts=new ArrayDeque<>();
    private int tries,switches,renewals;
    private long failedAt=-1;

    // One per media leg per preparation. Network callbacks may arrive after a route was abandoned.
    static final class Transfer {
        private volatile long started=-1,connected=-1,first=-1;
        private volatile int status;
        private volatile boolean failed;
        synchronized boolean begin(long now){
            if(started>=0)return false;
            started=now;return true;
        }
        void connected(long now){if(connected<0)connected=now;}
        void response(int code){status=code;}
        void failed(){failed=true;}
        void bytes(long now){if(first<0)first=now;}
        private void append(StringBuilder out,String label){
            out.append('\n').append(label).append("    ");
            if(started<0){out.append("未发起请求");return;}
            if(connected>=0)out.append("连接 ").append(connected-started).append(" ms · ");
            if(first>=0)out.append("首包 ").append(first-started).append(" ms");
            else out.append(failed?"请求失败":"未收到首包");
            if(status>0)out.append(" · HTTP ").append(status);
        }
    }
    static final class Attempt {
        final Transfer video=new Transfer(),audio;
        private final long start;
        private final int number,total;
        private int route;
        private final String codec;
        private long frame=-1,decoder=-1,decoderDuration,ended=-1;
        private String reason="";
        Attempt(long now,int number,int route,int total,String family,boolean separate){
            start=now;this.number=number;this.route=route;this.total=total;
            codec=switch(family){case "av1"->"AV1";case "hevc"->"HEVC";case "avc"->"AVC";default->"";};
            audio=separate?new Transfer():null;
        }
        void frame(long now){if(frame<0&&ended<0)frame=now;}
        void decoder(long now,long duration){
            if(now>=start&&decoder<0&&frame<0&&ended<0){decoder=now;decoderDuration=duration;}
        }
        void append(StringBuilder out){
            out.append("\n\n第 ").append(number).append(" 次 · 线路 ").append(route).append('/').append(total);
            if(!codec.isEmpty())out.append(" · ").append(codec);
            video.append(out,audio==null?"媒体":"视频");
            if(audio!=null)audio.append(out,"音频");
            if(decoder>=0)out.append("\n解码器就绪    ").append(decoder-start).append(" ms（初始化 ").append(decoderDuration).append(" ms）");
            if(frame>=0)out.append("\n本次出画    ").append(frame-start).append(" ms");
            if(!reason.isEmpty())out.append("\n").append(ended-start).append(" ms · ").append(reason);
        }
    }
    Attempt begin(long now,int route,int total,String family,boolean separate){
        if(attempts.size()==LIMIT)attempts.removeFirst();
        Attempt a=new Attempt(now,++tries,route,total,family,separate);
        attempts.addLast(a);failedAt=-1;return a;
    }
    Attempt current(){return attempts.peekLast();}
    void switched(){switches++;}
    void playlistBackup(){switched();if(current()!=null)current().route=2;}
    void renew(){renewals++;}
    void end(long now,String reason){
        Attempt a=current();
        if(a!=null&&a.ended<0){a.ended=now;a.reason=reason;}
    }
    void fail(long now){failedAt=now;end(now,"播放失败");}
    boolean failed(){return failedAt>=0;}
    long until(long now){return failed()?failedAt:now;}
    void append(StringBuilder out){
        if(attempts.isEmpty())return;
        out.append("\n\n取流记录    切线 ").append(switches).append(" 次 · 刷新地址 ").append(renewals).append(" 次");
        if(tries>LIMIT)out.append("\n仅显示最近 ").append(LIMIT).append(" 次");
        for(Attempt a:attempts)a.append(out);
    }
}
