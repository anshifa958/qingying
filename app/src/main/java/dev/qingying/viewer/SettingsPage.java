package dev.qingying.viewer;

import android.app.*;
import android.content.*;
import android.widget.*;
import android.view.*;
import java.util.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class SettingsPage extends Page{
    final String name;
    final LinearLayout rows;
    SettingsPage(MainActivity a,String title){
        super(a);name=title;
        LinearLayout root=col(a);addView(root,box(M,M));root.addView(bar(a,name,a::pop),lin(M,ux(105)));divider(root,0);
        ScrollView scroll=scroll(a);scroll.setBackgroundColor(back);rows=col(a);scroll.addView(rows);root.addView(scroll,weight(M,0));render();
    }
    @Override void onForeground(){render();}
    @Override void accountChanged(){render();}
    void open(String s){a.push(new SettingsPage(a,s));}
    void group(String heading){
        if(heading.isEmpty())gap(rows,16);
        else{
            TextView t=text(a,heading,12.5f,muted);pad(t,12,0,0,0);rows.addView(t,lin(M,dp(45)));
        }
    }
    void pref(String title,String value,View trailing,Runnable cb){
        LinearLayout r=row(a);pad(r,12,0,11,0);r.setBackgroundColor(surface);
        LinearLayout column=col(a);column.setGravity(CENTER_VERTICAL);
        column.addView(text(a,title,16,dark?ink:0xff2f3238),lin(M,ux(44)));
        if(!value.isEmpty())column.addView(text(a,value,12.8f,muted),lin(M,ux(35)));
        r.addView(column,weight(0,M));
        if(trailing!=null)r.addView(trailing,lin(W,M));else if(cb!=null)r.addView(icon(a,"next",muted,14),lin(dp(18),M));
        if(cb!=null)click(r,cb);
        rows.addView(r,lin(M,ux(value.isEmpty()?89:124)));divider(rows,12);
    }
    void route(String title,String value,Runnable cb){pref(title,value,null,cb);}
    void toggle(String label,String note,String id){
        Switch sw=new Switch(a);sw.setChecked(lib.yes(id));sw.setClickable(false);sw.setFocusable(false);sw.setContentDescription(label);
        styleSwitch(sw);
        pref(label,note,sw,()->{
            sw.toggle();if(id.equals("history"))a.history.setEnabled(sw.isChecked());else lib.option(id,sw.isChecked());
            if(id.equals("autoNext")&&!sw.isChecked()&&lib.number("repeatMode")==PlaySequence.LIST)
                lib.p.edit().putInt("repeatMode",PlaySequence.NONE).apply();
            if((id.equals("autoPip")||id.equals("backgroundAudio"))&&sw.isChecked()){
                lib.option(id.equals("autoPip")?"backgroundAudio":"autoPip",false);render();
            }
        });
    }
    void booleanChoice(String label,String id,boolean yes){
        boolean on=lib.yes(id)==yes;
        Glyph g=icon(a,"check",on?PINK:CLEAR,17);
        pref(label,"",g,()->{lib.option(id,yes);render();});
    }
    void chooseQuality(String key,String title){
        int selected=Streams.setting(lib,key);
        Panels.options(a,title,Quality.TITLES,Quality.index(selected),i->{
            lib.p.edit().putInt(key,Quality.IDS[i]).apply();render();
        });
    }
    void chooseLiveQuality(){
        int selected=Streams.liveSetting(lib);
        Panels.options(a,"直播默认画质",LiveQuality.TITLES,LiveQuality.index(selected),i->{
            lib.p.edit().putInt(LiveQuality.DEFAULT,LiveQuality.IDS[i]).apply();render();
        });
    }
    void note(String message){
        TextView body=multi(text(a,message,14,sub),60);body.setLineSpacing(dp(4),1);
        pad(body,14,13,14,14);body.setBackgroundColor(surface);rows.addView(body,lin(M,W));
    }
    void choice(String title,String id,String[] values){
        int n=Math.max(0,Math.min(values.length-1,lib.number(id)));
        route(title,values[n],()->Panels.options(a,title,values,n,i->{lib.p.edit().putInt(id,i).apply();render();}));
    }
    void render(){
        // 帮助内容不依赖登录状态，从设置返回时保留已展开的答案和阅读位置。
        if("帮助中心".equals(name)&&rows.getChildCount()>0)return;
        rows.removeAllViews();
        switch(name){
            case "设置":
                group("");
                if(a.account.logged)route("账号资料","",()->open("账号资料"));
                else route(a.account.paused()?"登录恢复已暂停":a.account.reconnecting?"重试登录":"登录哔哩哔哩",Session.stored(a)?"本机已保存会话":"验证码或密码登录",()->a.account.prompt(true));
                route("隐私设置","",()->open("隐私设置"));
                route("消息设置","",()->open("消息设置"));
                group("");
                route("首页推荐设置",lib.feedSource().label+" · "+(lib.yes("single")?"单列":"双列"),()->open("首页推荐设置"));
                route("播放设置","",()->open("播放设置"));
                route("离线设置","",()->open("离线设置"));
                group("");
                route("清理存储空间",String.format(Locale.CHINA,"封面缓存 %.1f MB",Photos.used(a)/1048576.0),()->open("清理存储空间"));
                group("");
                route("深色设置",lib.yes(AppearancePage.FOLLOW)?"跟随系统":dark?"深色模式":"浅色模式",()->a.push(new AppearancePage(a)));
                route("帮助中心","",()->open("帮助中心"));
                pref("关于轻映",BuildConfig.VERSION_NAME,null,null);
                if(a.account.logged||Session.stored(a)){
                    group("");route("退出登录",a.account.name,a.account::logout);
                }
                break;
            case "账号资料":
                group("");
                if(!a.account.logged){route("登录哔哩哔哩","",()->a.account.prompt(true));break;}
                Account me=a.account;
                LinearLayout user=row(a);user.setBackgroundColor(surface);pad(user,12,0,12,0);
                ImageView avatar=Photos.make(a,me.avatar);cut(avatar,31);
                user.addView(avatar,lin(dp(55),dp(55)));LinearLayout summary=col(a);pad(summary,13,0,10,0);
                summary.addView(strong(text(a,me.name,17,ink)),lin(M,dp(28)));
                summary.addView(text(a,"UID  "+me.mid,13,muted),lin(M,dp(23)));
                user.addView(summary,weight(0,W));user.addView(icon(a,"next",muted,15),lin(dp(22),M));
                click(user,()->{if(me.logged)a.push(new CreatorPage(a,Long.parseLong(me.mid),me.name));});
                rows.addView(user,lin(M,dp(91)));divider(rows,12);
                if(me.profile!=null)pref("账号等级","LV"+me.profile.level,null,null);
                if(Session.active!=null)route("登录授权",Session.active.checked(AppPassport.installed,AppGrant.now())
                    ?"App 端已验证 · 重新核验":"待核验",()->me.refresh(true));
                route("我的大会员","",()->open("我的大会员"));
                route("我的钱包","",()->open("我的钱包"));
                group("本机登录");
                route("切换账号","验证码或密码登录",()->{
                    if(current()&&me.logged)a.push(new LoginPage(a,()->{a.home();a.main.choose(2,false);}));
                });
                route("退出登录","只在这台设备上退出轻映",me::logout);
                break;
            case "我的钱包":
                group("账号资产");
                if(a.account.profile==null){route("登录后查看硬币","",()->a.account.prompt(true));break;}
                LinearLayout coins=col(a);coins.setGravity(CENTER);coins.setBackgroundColor(surface);
                coins.addView(icon(a,"coin",0xffffa145,32),lin(dp(46),dp(53)));
                coins.addView(strong(label(a,Long.toString(a.account.profile.coins),30,ink)),lin(M,dp(50)));
                coins.addView(label(a,"硬币余额",14,sub),lin(M,dp(29)));
                rows.addView(coins,lin(M,dp(164)));
                note("显示最近一次账号验证返回的硬币数量。轻映不提供充值、提现或支付服务。");
                break;
            case "隐私设置":
                group("历史记录");
                toggle("记录观看历史","登录后自动同步，遵循账号暂停设置","history");
                toggle("记录搜索历史","搜索词仅保存在这台设备上","searchHistory");
                note("游客浏览不保存观看和搜索历史。关闭观看历史后，轻映会停止记录和同步，保留已有历史。");
                break;
            case "消息设置":
                group("消息中心");
                toggle("显示消息预览","关闭后只显示标题，点开后查看内容","messagePreview");
                toggle("记住上次分类","下次打开消息中心时保留分类位置","messageCategory");
                note("打开消息中心自动加载当前分类，点按分类可刷新。轻映不会在后台推送消息。");
                break;
            case "离线设置":
                group("视频与弹幕");
                route("离线缓存","查看和管理缓存视频",()->a.push(new OfflinePage(a)));
                note("动画和影视可直接点收藏旁的“缓存”。多选时每集独立排队。进度包含音视频和弹幕，重启后请在“正在缓存”中手动继续。");
                route("清理存储空间","查看封面占用",()->open("清理存储空间"));
                break;
            case "清理存储空间":
                group("本机缓存");
                route("清理封面缓存",String.format(Locale.CHINA,"%.1f MB",Photos.used(a)/1048576.0),()->{
                    new AlertDialog.Builder(a).setTitle("清理本机封面缓存？").setMessage("历史、收藏、离线视频和弹幕会保留。").setNegativeButton("取消",null)
                        .setPositiveButton("清理",(d,i)->{Photos.clear(a);render();toast(a,"已清理封面缓存");}).show();
                });
                route("清空搜索历史",lib.terms().size()+" 条本机记录",()->Interactions.confirm(this,"清空当前身份的搜索历史？","清空",()->{lib.clear("terms");render();}));
                route("管理观看记录","",()->Personal.goList(a,1));
                route("管理离线缓存","",()->a.push(new OfflinePage(a)));
                break;
            case "首页推荐设置":
                group("推荐来源");
                route("首页推荐来源",lib.feedSource().label,()->a.main.home.chooseSource(false,this::render));
                TextView sourceTip=multi(text(a,"长按首页的「推荐」也可以切换，选中后立即刷新。",12.5f,muted),3);
                pad(sourceTip,12,9,12,0);rows.addView(sourceTip,lin(M,W));
                group("首页单双列切换");
                booleanChoice("双列模式","single",false);
                booleanChoice("单列模式","single",true);
                if(a.account.logged){
                    group("推荐内容");
                    route("重置推荐反馈","恢复被隐藏的视频、分区和 UP 主",()->{
                        lib.clearFeedback();toast(a,"已恢复显示");
                    });
                }
                break;
            case "播放设置":
                group("");route("自动播放设置","",()->open("自动播放设置"));
                route("弹幕设置","",()->open("弹幕设置"));
                group("默认画质");
                route("视频画质",Quality.title(Streams.setting(lib,Streams.VIDEO)),()->chooseQuality(Streams.VIDEO,"视频默认画质"));
                route("直播画质",LiveQuality.title(Streams.liveSetting(lib)),()->chooseLiveQuality());
                toggle("记住手动选择的画质","更新视频默认画质，也更新直播默认画质","rememberQuality");
                note("优先播放所选画质。没有该档位时，自动选择不高于它的最高可用画质。实际档位由片源、账号权益和设备解码能力决定。");
                group("播放器");toggle("继续上次观看","从上次的分集和进度继续播放","resume");
                choice("动画影视片头",EpisodeSkips.OPEN,EpisodeSkips.MODES);
                choice("动画影视片尾",EpisodeSkips.END,EpisodeSkips.MODES);
                note("只跳过平台标注的片头、片尾，保留片尾后的剧情。未标注的分集正常播放。");
                toggle("播放器手势","左右调进度，左侧亮度，右侧系统媒体音量","playerGestures");
                toggle("进度预览画面","拖动时显示片源提供的缩略图","seekPreview");
                toggle("记住播放倍速","下次打开视频时继续使用","rememberSpeed");
                float speed=lib.speed("holdSpeed");
                route("长按倍速",speed+"×",()->Panels.options(a,"长按倍速",new String[]{"1.5×","2.0×","2.5×","3.0×"},(int)(speed*2-3),i->{
                    lib.p.edit().putFloat("holdSpeed",1.5f+i*.5f).apply();render();
                }));
                toggle("底部常驻进度条","隐藏播放控件后继续显示进度","bottomProgress");
                toggle("竖屏视频竖向全屏","按照视频方向进入全屏","verticalFull");
                toggle("后台听视频","锁屏或切到后台时继续播放声音","backgroundAudio");
                toggle("自动画中画","回到桌面时使用小窗，和后台听视频二选一","autoPip");
                toggle("长时间显示控制栏","开启后控制栏保留 30 秒","longControls");
                toggle("兼容显示模式","遇到黑屏或画面异常时开启，下次打开视频生效","texture");
                group("字幕");route("字幕样式","字号、背景、位置",()->open("字幕样式"));
                break;
            case "字幕样式":
                group("");choice("字幕字号","captionSize",CaptionLayer.SIZES);
                choice("字幕背景","captionBg",CaptionLayer.BACKGROUNDS);
                choice("字幕位置","captionPos",CaptionLayer.POSITIONS);
                toggle("弹幕避让字幕","有字幕时为文字预留空间","protectCaption");
                note("播放时可在「播放选项」中选择视频提供的字幕语言。播放器会避开底部的进度条和操作按钮。");
                break;
            case "自动播放设置":
                group("");toggle("视频详情页直接播放","进入视频详情页后自动播放视频","autoplay");
                toggle("视频详情页直接全屏","进入视频详情页后自动全屏播放视频","autoFull");
                toggle("自动播放下一集","当前分集播放完成后继续","autoNext");
                toggle("投屏自动下一集","投屏时按合集、剧集或分 P 顺序继续播放","castAutoNext");
                break;
            case "弹幕设置":
                group("");toggle("记忆弹幕开关状态","关闭记忆后，新视频会显示弹幕","rememberDm");
                rows.addView(DanmakuSettings.preferences(a),lin(M,W));
                break;
            case "我的大会员":
                group("我的权益");
                Passport.User profile=a.account.profile;
                if(profile==null)route("登录后查看会员信息","",a::login);
                else{
                    pref("会员状态",profile.vip?Clip.or(profile.member,"大会员已生效"):"当前账号未启用大会员",null,null);
                    pref("账号等级","LV"+profile.level,null,null);
                    pref("硬币余额",Long.toString(profile.coins),null,null);
                    note("高清画质需同时满足账号权益、视频源和设备条件。轻映暂不提供购买或续费服务。");
                }
                break;
            case "帮助中心":
                new HelpCenter(this).show();
                break;
            case "关于轻映":
                note(BuildConfig.VERSION_NAME);
                break;
            case "第三方组件声明":case "Apache License 2.0":
                int resource=name.equals("第三方组件声明")?R.raw.notices:R.raw.apache_2;
                StringBuilder terms=new StringBuilder();
                try(java.io.BufferedReader source=new java.io.BufferedReader(new java.io.InputStreamReader(
                        a.getResources().openRawResource(resource),java.nio.charset.StandardCharsets.UTF_8))){
                    String line;while((line=source.readLine())!=null)terms.append(line).append('\n');
                }catch(java.io.IOException missing){terms.append("无法读取内置说明");}
                TextView body=multi(text(a,terms.toString(),13,ink),1800);
                pad(body,14,15,14,22);body.setTextIsSelectable(true);body.setLineSpacing(dp(3),1);
                body.setBackgroundColor(surface);rows.addView(body,lin(M,W));
                break;
        }
        gap(rows,26);
    }
}
