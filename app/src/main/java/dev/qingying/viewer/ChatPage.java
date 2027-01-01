package dev.qingying.viewer;

import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

final class ChatPage extends Page {
    private final Clip peer;
    private final ChatApi api;
    private final LinearLayout messages,older;
    private final ScrollView scroll;
    private final EditText input;
    private final TextView send;
    private final Set<String> seen=new HashSet<>();
    private boolean sending;
    private int serial;
    ChatPage(MainActivity a,Clip peer){
        super(a);this.peer=peer;api=new ChatApi(peer.mid);
        LinearLayout root=col(a);addView(root,box(M,M));
        LinearLayout nav=row(a);root.addView(nav,lin(M,dp(52)));
        nav.addView(button(a,"back",sub,21,"返回",a::pop),lin(dp(50),M));
        TextView name=label(a,peer.author,16,ink);nav.addView(name,weight(0,M));
        nav.addView(button(a,"more",sub,19,"聊天设置",this::openSettings),lin(dp(50),M));
        PullScroll sc=new PullScroll(a);scroll=sc;sc.setBackgroundColor(back);
        LinearLayout content=col(a);sc.addView(content);sc.setup(content,0,()->load(0));
        older=col(a);messages=col(a);content.addView(older,lin(M,W));content.addView(messages,lin(M,W));
        root.addView(sc,weight(M,0));
        LinearLayout compose=row(a);pad(compose,12,8,9,8);
        input=new EditText(a);input.setBackground(round(pale,16));pad(input,12,7,12,7);input.setMinLines(1);input.setMaxLines(4);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("发消息");input.setHintTextColor(muted);input.setTextSize(15);input.setTextColor(ink);
        compose.addView(input,weight(0,W));
        send=pill(a,"发送",true,this::send);compose.addView(send,marg(W,dp(34),dp(9),0,0,0));
        root.addView(compose,lin(M,W));
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int count,int after){}
            public void onTextChanged(CharSequence s,int st,int before,int count){buttonState();}
            public void afterTextChanged(Editable e){}
        });
        buttonState();load(0);
    }
    private void openSettings(){
        if(!current()||!api.valid())return;
        keyboard(input,false);a.push(new Settings(a,peer,api));
    }
    private void buttonState(){
        boolean allowed=api.valid()&&!sending&&!input.getText().toString().trim().isEmpty();
        send.setEnabled(allowed);send.setAlpha(allowed?1:.45f);
    }
    private void send(){
        if(!api.valid()||!current()||sending)return;
        String text=input.getText().toString().trim();if(text.isEmpty())return;
        sending=true;input.setEnabled(false);buttonState();
        request(()->{api.send(text);return text;},sent->{
            if(!api.valid())return;
            sending=false;input.setEnabled(true);input.setText("");buttonState();load(0);
        },s->{sending=false;input.setEnabled(true);buttonState();toast(a,s);});
    }
    private void load(long before){
        if(!api.valid())return;
        int mark=++serial;
        older.removeAllViews();older.addView(busy(a),lin(M,dp(55)));
        request(()->api.history(before),data->{
            if(mark!=serial||!api.valid())return;
            int y=scroll.getScrollY(),height=messages.getHeight();
            older.removeAllViews();
            if(before==0){seen.clear();messages.removeAllViews();}
            JSONArray list=data.optJSONArray("messages");
            long first=Long.MAX_VALUE;int added=0;
            for(int i=0;list!=null&&i<list.length();i++){
                JSONObject m=list.optJSONObject(i);if(m==null)continue;
                String sender=Clip.field(m,"sender_uid");
                boolean mine=sender.equals(api.user.uid());
                if(!mine&&!sender.equals(Long.toString(peer.mid)))continue;
                if(mine&&m.optLong("receiver_id",peer.mid)!=peer.mid)continue;
                long seq=m.optLong("msg_seqno");
                String key=Clip.or(Clip.field(m,"msg_key"),Long.toString(seq));if(!seen.add(key))continue;
                if(seq>0)first=Math.min(first,seq);
                messages.addView(bubble(m,mine),0,lin(M,W));added++;
            }
            long next=first;
            if(first<Long.MAX_VALUE&&added>0&&(data.optInt("has_more")==1||data.optBoolean("has_more"))){
                TextView more=label(a,"查看更早的消息",13,sub);click(more,()->load(next));older.addView(more,lin(M,dp(42)));
            }else if(seen.isEmpty())older.addView(label(a,"暂无聊天记录",13,muted),lin(M,dp(96)));
            scroll.post(()->{if(mark==serial)scroll.scrollTo(0,before==0?messages.getHeight()+older.getHeight():y+messages.getHeight()-height);});
        },why->{
            if(mark!=serial||!api.valid())return;
            older.removeAllViews();older.addView(state(a,why,"重试",()->load(before)),lin(M,dp(176)));
        });
    }
    private static JSONObject payload(JSONObject item){
        JSONObject msg=item.optJSONObject("content");
        if(msg==null)try{msg=new JSONObject(Clip.field(item,"content"));}catch(JSONException ignored){}
        return msg;
    }
    static String textOf(JSONObject item){return textOf(item,payload(item));}
    static String pictureUrl(JSONObject content){
        for(String field:new String[]{"gif_url","url","image_url"}){
            String url=Clip.norm(Clip.field(content,field));
            if(!url.startsWith("https://"))continue;
            String host=android.net.Uri.parse(url).getHost();
            if(host!=null&&(host.endsWith(".hdslb.com")||host.endsWith(".biliimg.com")))return url;
        }
        return "";
    }
    private static String textOf(JSONObject item,JSONObject msg){
        String text=Clip.or(Clip.field(msg,"content"),Clip.or(Clip.field(msg,"text"),Clip.field(msg,"title")));
        if(!text.isEmpty())return text;
        return switch(item.optInt("msg_type")){
            case 1->msg==null?Clip.field(item,"content"):"[文字消息]";
            case 2->"[图片]";
            case 5->"[撤回了一条消息]";
            default->"[暂不支持的消息类型]";
        };
    }
    private View bubble(JSONObject msg,boolean mine){
        LinearLayout wrap=col(a);pad(wrap,13,8,13,8);
        long time=msg.optLong("timestamp");
        if(time>0)wrap.addView(label(a,date(time)+"  "+new java.text.SimpleDateFormat("HH:mm",Locale.CHINA).format(new Date(time*1000)),11,muted),lin(M,dp(26)));
        LinearLayout line=row(a);line.setGravity(TOP|(mine?END:START));wrap.addView(line,lin(M,W));
        if(!mine){
            ImageView face=Photos.make(a,peer.avatar);cut(face,20);
            line.addView(face,marg(dp(36),dp(36),0,0,dp(9),0));click(face,a::pop);
        }
        JSONObject content=payload(msg);
        String url=msg.optInt("msg_type")==2?pictureUrl(content):"";
        if(!url.isEmpty()){
            int w=content.optInt("width"),h=content.optInt("height");
            float ratio=w>0&&h>0?Math.max(.6f,Math.min(2.4f,(float)w/h)):1f;
            int width=Math.min(dp(180),getResources().getDisplayMetrics().widthPixels/2);
            GalleryImage.Tile photo=new GalleryImage.Tile(a,url,true);
            cut(photo,10);photo.setContentDescription("查看聊天图片");
            click(photo,()->{
                if(current()&&api.valid())a.push(new PicturesPage(a,Collections.singletonList(url),0,
                    src->Photos.chatPicture(a.getApplicationContext(),src,true)));
            });
            line.addView(photo,lin(width,Math.round(width/ratio)));
            return wrap;
        }
        TextView bubble=multi(text(a,textOf(msg,content),15,ink),80);bubble.setTextIsSelectable(true);
        bubble.setMaxWidth(Math.min(dp(340),(int)(getResources().getDisplayMetrics().widthPixels*.7f)));
        bubble.setBackground(round(mine?pinkTint:paper,11));pad(bubble,12,10,12,10);
        line.addView(bubble,lin(W,W));
        Emotes.bind(bubble,0,Emotes.read(content==null?null:content.optJSONObject("emote")));return wrap;
    }
    @Override void onForeground(){if(!api.valid())post(()->{if(current())a.pop();});}
    @Override void accountChanged(){
        if(api.valid())return;
        serial++;input.setText("");messages.removeAllViews();older.removeAllViews();
        if(current())a.pop();
    }
    @Override void close(){keyboard(input,false);super.close();}
    static void block(Page page,Clip peer,Runnable done){
        ChatApi api=new ChatApi(peer.mid);if(!page.current()||!api.valid())return;
        page.request(()->api.state(ChatApi.BLOCK),blocked->{
            if(!api.valid()||!page.current())return;
            String action=blocked?"移出黑名单":"加入黑名单";
            String title="确定将「"+peer.author+"」"+action+"？"+(blocked?"":"\n拉黑可能会取消现有关注。");
            Interactions.confirm(page,title,action,()->{
                if(!api.valid())return;
                page.request(()->{api.change(ChatApi.BLOCK,!blocked);return !blocked;},value->{
                    if(api.valid()){page.a.account.relationChanged(peer.mid,value?5:6);done.run();toast(page.a,"已"+action);}
                },s->toast(page.a,s));
            });
        },s->toast(page.a,s));
    }

    private static final class Settings extends Page {
        private static final String[] NAMES={"接收内容推送","置顶聊天","消息免打扰","加入黑名单"};
        private static final String[] HINTS={"关闭后不再接收该账号的群发内容，通知类消息不受影响。","","开启后将不再提醒。",""};
        private final ChatApi api;
        private final Clip peer;
        private final LinearLayout body;
        Settings(MainActivity a,Clip peer,ChatApi api){
            super(a);this.api=api;this.peer=peer;
            LinearLayout root=col(a);root.setBackgroundColor(back);addView(root,box(M,M));
            root.addView(bar(a,"聊天设置",a::pop),lin(M,dp(53)));
            ScrollView sc=scroll(a);body=col(a);sc.addView(body);root.addView(sc,weight(M,0));
            LinearLayout row=row(a);row.setBackgroundColor(paper);pad(row,15,12,12,12);
            ImageView face=Photos.make(a,peer.avatar);cut(face,30);row.addView(face,lin(dp(53),dp(53)));
            LinearLayout info=col(a);pad(info,12,0,12,0);
            info.addView(text(a,peer.author,15,PINK),lin(M,dp(24)));
            info.addView(text(a,"UID  "+peer.mid,12,sub),lin(M,dp(22)));
            if(!peer.intro.isEmpty())info.addView(text(a,peer.intro,12,muted),lin(M,dp(22)));
            row.addView(info,weight(0,W));row.addView(icon(a,"next",muted,15),lin(dp(20),M));
            click(row,()->{a.pop();if(a.current() instanceof ChatPage)a.pop();});
            body.addView(row,lin(M,W));
            for(int i=0;i<NAMES.length;i++){
                if(i==0||i==1||i==3)gap(body,9);
                setting(i);divider(body,15);
            }
            LinearLayout report=row(a);pad(report,15,0,12,0);report.setBackgroundColor(paper);
            report.addView(text(a,"举报",15,ink),weight(0,M));report.addView(icon(a,"next",muted,15),lin(dp(20),M));
            click(report,this::report);body.addView(report,lin(M,dp(58)));
        }
        private void setting(int id){
            LinearLayout line=row(a);line.setBackgroundColor(paper);pad(line,15,11,10,11);
            LinearLayout title=col(a);title.addView(text(a,NAMES[id],15,ink),lin(M,dp(28)));
            TextView desc=multi(text(a,HINTS[id],12,sub),3);title.addView(desc,lin(M,W));
            line.addView(title,weight(0,W));
            Switch control=new Switch(a);styleSwitch(control);control.setContentDescription(NAMES[id]);
            control.setFocusable(false);control.setClickable(false);line.addView(control,lin(dp(62),dp(39)));
            body.addView(line,lin(M,W));fetch(id,line,control,desc);
        }
        private void fetch(int id,View row,Switch control,TextView desc){
            control.setVisibility(INVISIBLE);desc.setText("正在读取…");desc.setVisibility(VISIBLE);row.setEnabled(false);
            request(()->api.state(id),enabled->{
                if(!api.valid())return;
                control.setChecked(enabled);control.setVisibility(VISIBLE);row.setEnabled(true);
                desc.setText(HINTS[id]);desc.setVisibility(HINTS[id].isEmpty()?GONE:VISIBLE);
                click(row,()->{
                    if(!api.valid()||!current())return;
                    if(id==ChatApi.BLOCK){block(this,peer,()->fetch(id,row,control,desc));return;}
                    row.setEnabled(false);control.setAlpha(.5f);
                    request(()->{api.change(id,!enabled);return !enabled;},ok->{
                        control.setAlpha(1);fetch(id,row,control,desc);
                    },why->{control.setAlpha(1);row.setEnabled(true);toast(a,why);});
                });
            },s->{
                row.setEnabled(true);desc.setText(s+"，点此重试");
                click(row,()->fetch(id,row,control,desc));
            });
        }
        private void report(){
            String[] choices={"头像违规","昵称违规","签名违规"};
            Panels.options(a,"举报 "+peer.author,choices,-1,i->Interactions.confirm(this,
                "以「"+choices[i]+"」为由举报「"+peer.author+"」？","提交举报",()->{
                    if(!api.valid())return;
                    request(()->{api.report(i+1);return true;},ok->toast(a,"已提交举报"),why->toast(a,why));
                }));
        }
        @Override void accountChanged(){if(!api.valid()&&current())a.pop();}
    }
}
