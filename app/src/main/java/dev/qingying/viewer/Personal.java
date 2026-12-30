package dev.qingying.viewer;

import android.content.*;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class Personal {
    static void author(MainActivity a,Clip v){
        if(v.mid>0)a.push(new CreatorPage(a,v.mid,v.author));
        else if(!v.author.isEmpty())a.search(v.author);
    }
    static void counts(Account me,TextView[] views){
        for(int i=0;i<views.length;i++){
            TextView view=views[i];if(view==null)continue;
            boolean known=me.counts!=null&&me.counts[i]>=0;
            view.setText(!me.logged?"-":known?number(me.counts[i]):"查看");
            view.setTextSize(me.logged&&!known?13:16);
        }
    }
    static View mine(MainActivity a,TextView[] values){
        Account me=a.account;ScrollView sc=scroll(a);LinearLayout out=col(a);sc.addView(out);
        LinearLayout tools=row(a);fill(tools);
        tools.addView(button(a,"scanCode",sub,22,"扫一扫",
            ()->a.account.prompt(true,()->a.push(new ScanPage(a)))),lin(dp(42),M));
        tools.addView(button(a,dark?"sun":"moon",sub,22,dark?"切换浅色":"切换深色",()->AppearancePage.toggle(a)),lin(dp(42),M));
        out.addView(tools,lin(M,dp(42)));
        LinearLayout user=row(a);user.setPadding(ux(37),ux(39),ux(16),ux(40));
        if(me.logged){
            ImageView face=Photos.make(a,me.avatar);cut(face,36);user.addView(face,lin(ux(111),ux(111)));
        }else{
            FrameLayout face=new FrameLayout(a);face.setBackground(round(faint,40));
            face.addView(icon(a,"mine",muted,36),box(M,M));
            user.addView(face,lin(ux(111),ux(111)));
        }
        LinearLayout details=col(a);details.setGravity(CENTER_VERTICAL);
        details.addView(text(a,me.logged?me.name:me.paused()?"登录恢复已暂停":me.reconnecting?"恢复登录中":me.checking?"正在连接":"点击登录",18,ink),lin(M,Math.max(ux(52),textRoom(a,18))));
        if(me.logged)details.addView(text(a,(me.profile==null?"":"LV"+me.profile.level+"    ")+(me.profile!=null&&me.profile.vip?"大会员":"正式会员"),12,muted),lin(M,Math.max(ux(31),textRoom(a,12))));
        LinearLayout.LayoutParams pr=weight(0,W);pr.leftMargin=ux(37);pr.rightMargin=ux(14);user.addView(details,pr);
        user.addView(icon(a,"next",muted,15),lin(ux(42),ux(111)));
        click(user,()->{if(me.logged)a.push(new CreatorPage(a,Long.parseLong(me.mid),me.name));else a.account.prompt(true);});
        out.addView(user,lin(M,W));
        LinearLayout stats=row(a);
        int numberHeight=Math.max(ux(37),textRoom(a,16)),labelHeight=Math.max(ux(34),textRoom(a,12.25f));
        for(int i=0;i<3;i++){
            final int j=i;
            LinearLayout stat=col(a);stat.setGravity(CENTER);stat.setPadding(0,0,0,ux(16));
            stat.addView(values[i]=label(a,"",16,ink),lin(M,numberHeight));
            stat.addView(label(a,new String[]{"动态","关注","粉丝"}[i],12.25f,muted),lin(M,labelHeight));
            click(stat,()->{
                if(!me.logged)a.account.prompt(true);
                else if(j==0)a.push(new CreatorPage(a,Long.parseLong(me.mid),me.name,1));
                else a.push(new FriendsPage(a,j==2));
            });
            if(i>0){View div=space(a);div.setBackgroundColor(edge);stats.addView(div,lin(1,ux(38)));}
            stats.addView(stat,weight(0,M));
        }counts(me,values);out.addView(stats,lin(M,numberHeight+labelHeight+ux(27)));
        LinearLayout vip=row(a);vip.setBackground(round(pinkTint,8));pad(vip,12,0,10,0);
        TextView badge=strong(label(a,"大",17,WHITE));badge.setBackground(round(accentFill,20));vip.addView(badge,lin(dp(31),dp(31)));
        LinearLayout copy=col(a);copy.setGravity(CENTER_VERTICAL);pad(copy,6,0,0,0);
        copy.addView(text(a,"我的大会员",14,PINK),lin(M,ux(38)));copy.addView(text(a,me.profile!=null&&me.profile.vip?"会员权益已生效":"查看账号权益",12.25f,PINK),lin(M,ux(34)));
        vip.addView(copy,weight(0,M));vip.addView(label(a,"会员中心",14,PINK),lin(W,M));vip.addView(icon(a,"next",PINK,14),lin(ux(28),M));
        click(vip,()->{if(me.logged)a.push(new SettingsPage(a,"我的大会员"));else a.login(()->a.push(new SettingsPage(a,"我的大会员")));});
        out.addView(vip,marg(M,ux(101),ux(23),ux(5),ux(23),0));
        LinearLayout links=row(a);
        String[] icons={"cache","history","star","later"},names={"离线缓存","历史记录","我的收藏","稍后再看"};
        for(int i=0;i<4;i++){
            final int n=i;LinearLayout b=col(a);b.setGravity(CENTER_HORIZONTAL);
            b.addView(icon(a,icons[i],BLUE,24),lin(ux(58),ux(66)));
            b.addView(label(a,names[i],12.25f,link),marg(M,ux(34),0,ux(3),0,0));
            click(b,()->goList(a,n));
            links.addView(b,weight(0,M));
        }
        out.addView(links,marg(M,ux(121),0,ux(31),0,0));
        TextView title=strong(text(a,"更多服务",14,ink));pad(title,12,0,0,0);
        out.addView(title,lin(M,ux(74)));
        service(out,"wallet","我的钱包",()->a.account.prompt(true,()->a.push(new SettingsPage(a,"我的钱包"))));
        service(out,"headset","帮助中心",()->a.push(new SettingsPage(a,"帮助中心")));
        service(out,"settings","设置",()->a.push(new SettingsPage(a,"设置")));
        return sc;
    }
    static void goList(MainActivity a,int index){
        if(index==0){a.push(new OfflinePage(a));return;}
        String[] keys={"",Library.HISTORY,Library.STAR,Library.LATER},labels={"","历史记录","我的收藏","稍后再看"};
        a.account.prompt(true,()->a.push(new SavedPage(a,keys[index],labels[index])));
    }
    static void service(LinearLayout out,String glyph,String text,Runnable cb){
        Context c=out.getContext();LinearLayout row=row(c);pad(row,22,0,12,0);
        row.addView(icon(c,glyph,PINK,22),lin(dp(30),M));
        TextView t=text(c,text,14,link);row.addView(space(c),lin(ux(18),1));row.addView(t,weight(0,ux(39)));
        row.addView(icon(c,"next",muted,14),lin(dp(22),M));click(row,cb);out.addView(row,lin(M,dp(48)));
    }
    static View guestFollow(MainActivity a){
        LinearLayout body=col(a);
        body.addView(strong(label(a,"关注",17,ink)),lin(M,ux(105)));divider(body,0);
        LinearLayout guest=col(a);guest.setGravity(CENTER);pad(guest,22,0,22,48);
        guest.addView(strong(label(a,"你还未登录",16,ink)),lin(M,W));
        gap(guest,8);
        guest.addView(multi(label(a,"登录后查看你关注的 UP 主动态",14,sub),2),lin(M,W));
        TextView login=label(a,"登录",16,WHITE);login.setBackground(round(accentFill,4));
        click(login,()->a.account.prompt(true));
        guest.addView(login,marg(dp(218),dp(44),0,dp(20),0,0));
        body.addView(guest,weight(M,0));
        return body;
    }
}
