package dev.qingying.viewer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import android.view.View;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** The guest can view this page without immediately having to authenticate. */
final class MessagePage extends Page {
    static void open(MainActivity a){
        if(a.account.logged)a.push(new InboxPage(a));
        else a.push(new MessagePage(a));
    }
    private final TextView headline,action,description;
    private MessagePage(MainActivity a){
        super(a);
        LinearLayout body=col(a);body.setBackgroundColor(back);addView(body,box(M,M));
        LinearLayout bar=row(a);bar.setBackgroundColor(paper);
        bar.addView(button(a,"back",sub,22,"返回",a::pop),lin(ux(105),M));
        TextView name=text(a,"消息",16,ink);pad(name,4,0,0,0);
        bar.addView(name,weight(0,M));bar.setElevation(dp(1.5f));body.addView(bar,lin(M,ux(105)));
        ScrollView scroll=scroll(a);LinearLayout center=col(a);center.setGravity(CENTER_HORIZONTAL);
        scroll.addView(center);body.addView(scroll,weight(M,0));
        FrameLayout banner=new FrameLayout(a);
        banner.addView(new LetterArt(a),box(M,M));
        headline=strong(label(a,"登录后有新天地",21,ink));headline.setShadowLayer(dp(2),0,0,paper);
        LinearLayout prompt=col(a);prompt.setGravity(CENTER_HORIZONTAL);prompt.setPadding(0,ux(9),0,ux(22));
        banner.addView(prompt,box(M,W));
        headline.setMinHeight(ux(67));multi(headline,2);prompt.addView(headline,lin(M,W));
        action=label(a,"登录",12,WHITE);action.setBackground(round(accentFill,18));
        action.setMinWidth(ux(194));action.setMinHeight(ux(60));pad(action,12,3,12,3);
        prompt.addView(action,marg(W,W,0,ux(40),0,0));
        click(banner,this::enter);
        center.addView(banner,marg(M,W,ux(30),0,ux(30),ux(13)));
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int inset=Math.min(ux(92),Math.max(0,(b-t-banner.getMeasuredHeight()-ux(106))/4));
            if(center.getPaddingTop()!=inset)center.setPadding(0,inset,0,0);
        });
        description=multi(label(a,"",15,muted),3);description.setLineSpacing(dp(2),1);
        click(description,this::enter);description.setMinHeight(ux(93));center.addView(description,lin(M,W));
        accountChanged();
    }
    private void enter(){
        if(a.account.logged)showMessages();
        else a.account.prompt(true,this::showMessages);
    }
    private void showMessages(){
        if(!current()||!a.account.logged)return;
        a.pop();a.push(new InboxPage(a));
    }
    @Override void accountChanged(){
        boolean logged=a.account.logged;
        headline.setText(logged?"消息中心":"登录后有新天地");
        action.setText(logged?"查看消息":"登录");
        description.setText(logged?"点击查看账号消息":"未登录无法查看消息哦\n点击登录，与小伙伴愉快交流吧");
        description.setContentDescription(logged?"查看消息":"点击登录");
    }
    private static final class LetterArt extends View {
        private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline=new Path(),tail=new Path();
        LetterArt(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        private void color(int color){pen.setColor(color);pen.setStyle(Paint.Style.FILL);}
        private void path(Canvas c,int stroke,float width,float... points){
            pen.setColor(stroke);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(width);
            pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
            outline.reset();outline.moveTo(points[0],points[1]);
            for(int i=2;i<points.length;i+=2)outline.lineTo(points[i],points[i+1]);
            c.drawPath(outline,pen);
        }
        @Override protected void onDraw(Canvas c){
            float k=Math.min(getWidth()/640f,getHeight()/198f);
            c.save();c.translate((getWidth()-640*k)/2f,(getHeight()-198*k)/2f);c.scale(k,k);
            color(dark?0xff273b56:0xffd9eff9);c.drawRoundRect(20,64,620,161,52,52,pen);
            c.drawCircle(121,88,45,pen);c.drawCircle(507,84,52,pen);
            color(dark?0xff324b65:0xffe6f6ff);c.drawCircle(173,101,64,pen);c.drawCircle(450,96,57,pen);
            color(back);for(int x=30;x<=635;x+=64)c.drawCircle(x,184+(x%17),41,pen);
            c.save();c.rotate(-14,108,121);
            color(0xff489ad1);c.drawRoundRect(52,79,161,163,14,14,pen);
            color(0xff78c6f8);c.drawRoundRect(52,76,161,157,14,14,pen);
            path(c,WHITE,5,59,88,106,126,154,88);
            path(c,WHITE,4,61,147,92,117);path(c,WHITE,4,123,117,153,147);c.restore();
            c.save();c.rotate(13,520,109);
            color(0xffff8cac);c.drawRoundRect(468,58,577,137,26,26,pen);
            tail.reset();tail.moveTo(497,124);tail.lineTo(494,155);tail.lineTo(530,124);tail.close();c.drawPath(tail,pen);
            color(WHITE);for(int x=497;x<=548;x+=25)c.drawCircle(x,98,6,pen);c.restore();
            path(c,0xffffb146,6,55,42,55,63);path(c,0xffffb146,6,45,52,65,52);
            path(c,0xff5fb8f2,6,591,132,591,154);path(c,0xff5fb8f2,6,580,143,602,143);
            c.restore();
        }
    }
}


final class InboxPage extends Page {
    static String sentAt(int category,org.json.JSONObject row){
        String key=switch(category){case 0->"reply_time";case 1->"at_time";case 2->"like_time";default->"";};
        String fallback=Clip.field(row,"time_at");
        return key.isEmpty()?fallback:CommentTime.label(row.optLong(key),fallback);
    }
    final LinearLayout list;
    final TabStrip group;
    int token;
    InboxPage(MainActivity a){
        super(a);LinearLayout main=col(a);addView(main,box(M,M));main.addView(bar(a,"消息",a::pop),lin(M,ux(102)));
        int initial=lib.yes("messageCategory")?Math.max(0,Math.min(3,lib.number("msgTab"))):0;
        group=new TabStrip(a,new String[]{"回复我的","@我的","收到的赞","系统通知"},initial,false,0,this::load);
        main.addView(group,lin(M,dp(43)));divider(main,0);
        ScrollView scroll=scroll(a);list=col(a);scroll.addView(list);main.addView(scroll,weight(M,0));
        load(initial);
    }
    void load(int i){
        if(lib.yes("messageCategory"))lib.p.edit().putInt("msgTab",i).apply();
        group.select(i,group.selected!=i);int version=++token;list.removeAllViews();list.addView(busy(a),lin(M,dp(120)));
        String path=i==3?"https://message.bilibili.com/x/sys-msg/query_notify_list?page_size=20&mobi_app=web&build=0&web_location=333.40164":"/x/msgfeed/"+new String[]{"reply","at","like"}[i]+"?platform=web&mobi_app=web";
        request(()->Bili.get(path),j->{
            if(token!=version)return;list.removeAllViews();
            org.json.JSONObject d=j.optJSONObject("data");org.json.JSONArray entries=j.optJSONArray("data");
            if(d!=null){
                if(i==2&&d.optJSONObject("total")!=null)d=d.optJSONObject("total");
                entries=d.optJSONArray("items");if(entries==null)entries=d.optJSONArray("list");
            }
            if(entries==null||entries.length()==0){empty(i,"暂时没有消息");return;}
            for(int k=0;k<entries.length();k++){
                org.json.JSONObject row=entries.optJSONObject(k);if(row==null)continue;
                org.json.JSONObject user=row.optJSONObject("user"),item=row.optJSONObject("item");
                if(user==null&&row.optJSONArray("users")!=null)user=row.optJSONArray("users").optJSONObject(0);
                String name=Clip.or(Clip.field(user,"nickname"),Clip.or(Clip.field(row,"title"),i==3?"系统消息":"互动通知"));
                String body=Clip.or(Clip.field(item,"source_content"),Clip.or(Clip.field(item,"title"),Clip.or(Clip.field(item,"desc"),Clip.field(row,"content"))));
                if(i==3&&body.trim().startsWith("{")){
                    try{body=Clip.or(Clip.field(new org.json.JSONObject(body),"web"),body);}
                    catch(org.json.JSONException ignored){}
                }
                LinearLayout cell=col(a);pad(cell,16,13,16,14);
                cell.addView(strong(text(a,name,15,ink)),lin(M,dp(29)));
                String sent=sentAt(i,row);
                if(!sent.isEmpty())cell.addView(text(a,sent,12,muted),lin(M,dp(22)));
                TextView t=multi(text(a,Clip.plain(body),14,sub),4);t.setLineSpacing(dp(3),1);t.setVisibility(lib.yes("messagePreview")?VISIBLE:GONE);cell.addView(t,lin(M,W));
                Clip video=Clip.fromInput(Clip.field(item,"uri"));
                click(cell,()->{if(t.getVisibility()!=VISIBLE)t.setVisibility(VISIBLE);else if(video!=null)a.open(video);else if(!lib.yes("messagePreview"))t.setVisibility(GONE);else t.setMaxLines(t.getMaxLines()==4?100:4);});
                list.addView(cell,lin(M,W));divider(list,14);
            }
        },s->{if(version==token){list.removeAllViews();empty(i,s);}});
    }
    void empty(int i,String s){list.addView(state(a,s,"刷新",()->load(i)),lin(M,dp(215)));}
}
