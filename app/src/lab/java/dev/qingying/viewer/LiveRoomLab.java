package dev.qingying.viewer;

import android.view.*;
import android.widget.*;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import java.util.Arrays;

/** The no-INTERNET lab drives the real player with its packaged silent test pattern. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class LiveRoomLab {
    private final Lab lab;
    LiveRoomLab(Lab lab){this.lab=lab;}
    private void check(boolean ok,String name){lab.check(ok,"Live chat: "+name);}
    private ListView list(View node){
        if(node instanceof ListView l)return l;
        if(node instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            ListView l=list(group.getChildAt(i));if(l!=null)return l;
        }
        return null;
    }
    void run(Runnable done){
        MainActivity a=lab.a;Clip clip=new Clip();clip.kind="live";clip.aid=42;
        clip.title="直播间 · 离线测试";clip.author="轻映测试直播间";
        VideoPage page=new VideoPage(a,clip);NativePlayer p=page.player;
        p.stopPending();p.generation++;p.waiting=false;
        Streams media=new Streams();media.live=true;media.roomId=42;
        media.advertised.addAll(Arrays.asList(10000,400,250,150,80));
        media.labels.put(10000,"原画");media.labels.put(400,"蓝光");media.labels.put(250,"超清");
        media.labels.put(150,"高清");media.labels.put(80,"流畅");
        p.media=media;p.selected=250;p.chrome.refresh();
        a.push(page);
        p.engine.setMediaItem(MediaItem.fromUri(LabVideos.BASE+"wide"));p.engine.setRepeatMode(Player.REPEAT_MODE_ONE);
        p.engine.prepare();p.engine.play();
        LiveRoomPanel chat=page.livePanel;
        check(p.live&&chat!=null&&page.content.getChildCount()==1&&page.content.getChildAt(0)==chat,"chat only");
        check("聊天".contentEquals(page.introTab.getText())&&page.commentTab==null,"no second tab");
        check(!page.content.canScrollHorizontally(1)&&!page.content.canScrollHorizontally(-1),"no hidden page");
        check(chat.getChildAt(0).isClickable(),"host opens from chat");
        ListView rows=list(chat);check(rows!=null&&rows.getCount()==0,"empty");
        lab.await(()->p.engine.isPlaying()&&chat.isShown()&&p.barrage.getWidth()>0,()->{
            chat.onState("已连接");chat.onRecent("小溪","刚刚开播吗",0xffffff);
            chat.onMessage("阿白","画面很清晰！",0xffcc66);chat.onRecent("迟到","旧消息",0xffffff);
            lab.await(()->rows.getCount()>=2,()->{
                check(rows.getCount()==2&&rows.getItemAtPosition(0).toString().startsWith("近期"),"history and real time");
                check(rows.getItemAtPosition(1).toString().endsWith("画面很清晰！"),"incoming");
                check(p.chrome.shortcuts.isShown()&&p.chrome.dm.isShown()&&!p.chrome.speed.isShown(),"live controls");
                check(p.chrome.liveRefresh.isShown()&&p.chrome.liveRefresh.isClickable(),"refresh control");
                chat.reconnect();
                check(rows.getCount()==2&&rows.getItemAtPosition(1).toString().endsWith("画面很清晰！"),"refresh keeps chat");
                check("超清".equals(p.currentQuality()),"current quality");
                if(!p.comments)p.toggleDanmaku();
                p.toggleDanmaku();chat.onMessage("小鱼","关闭飘屏后聊天继续",0xffffff);
                lab.await(()->rows.getCount()==3,()->{
                    check(!p.comments&&rows.getItemAtPosition(2).toString().contains("聊天继续"),"independent overlay");
                    p.toggleDanmaku();
                    if(done==null){chat.onState("离线测试 · 模拟弹幕");chat.onMessage("山风","晚上好",0xffffff);return;}
                    for(int i=0;i<260;i++)chat.onMessage("观众","消息 "+i,0xffffff);
                    lab.await(()->rows.getCount()>=180,()->{
                        check(rows.getCount()==180&&rows.getItemAtPosition(179).toString().endsWith("消息 259"),"bounded stream");
                        chat.pause();chat.onMessage("忽略","后台消息",0xffffff);chat.resume();
                        chat.onMessage("新消息","恢复",0xffffff);
                        lab.await(()->rows.getItemAtPosition(179).toString().endsWith("恢复"),()->{
                            check(rows.getItemAtPosition(178).toString().endsWith("消息 259"),"paused listener");
                            chat.accountChanged();check(rows.getCount()==0,"account isolation");
                            a.pop();check(page.ended&&a.current()==a.main,"release");
                            done.run();
                        });
                    });
                });
            });
        });
    }
}
