package dev.qingying.viewer;

public final class PlaybackDiagnosticsTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static String screen(PlaybackDiagnostics d){
        StringBuilder out=new StringBuilder();d.append(out);return out.toString();
    }
    public static void main(String[] args){
        PlaybackDiagnostics d=new PlaybackDiagnostics();
        check(screen(d).isEmpty());
        PlaybackDiagnostics.Attempt first=d.begin(100,1,3,"av1",true);
        check(first.video.begin(105)&&!first.video.begin(195));
        first.video.connected(134);first.video.response(200);first.video.bytes(305);first.video.bytes(312);
        first.audio.begin(110);first.audio.connected(147);
        d.end(1600,"音频未收首包，备用已验证");
        d.switched();
        PlaybackDiagnostics.Attempt next=d.begin(1600,2,3,"hevc",true);
        first.frame(1601);next.decoder(1550,19);next.decoder(1810,21);next.frame(1910);next.frame(2910);
        check(next.video.begin(1610));next.video.connected(1620);next.video.response(206);next.video.bytes(1630);
        String info=screen(d);
        check(info.contains("首包 200 ms")&&info.contains("连接 37 ms")&&info.contains("音频未收首包"));
        check(info.contains("切线 1 次")&&info.contains("线路 2/3 · HEVC")&&info.contains("本次出画    310 ms"));
        check(info.contains("解码器就绪    210 ms")&&info.contains("HTTP 206")&&!info.contains("1501 ms"));
        d.renew();d.fail(3100);
        check(d.failed()&&d.until(4000)==3100&&screen(d).contains("刷新地址 1 次"));
        for(int i=0;i<5;i++)d.begin(5000+i,1,2,"unknown/raw/ignored",false);
        d.playlistBackup();
        String last=screen(d);
        check(!d.failed()&&d.until(5200)==5200&&!last.contains("第 3 次")&&last.contains("第 7 次 · 线路 2/2"));
        check(!last.contains("unknown")&&!last.contains("音频")&&last.contains("仅显示最近 4 次"));
        System.out.println("PASS first packet timings, recovery history, failed attempts and bounded retention");
    }
}
