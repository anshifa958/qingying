package dev.qingying.viewer;

import android.app.Dialog;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.Future;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Chat and the floating overlay share a single foreground subscription. */
final class LiveRoomPanel extends LinearLayout implements LiveChat.Listener {
    private static final int LIMIT=180;
    private final MainActivity a;
    private final VideoPage page;
    private final TextView state,empty,newer;
    private final CreatorAvatar face;
    private final TextView host;
    private final ListView list;
    private final Messages adapter=new Messages();
    private final ArrayList<CharSequence> messages=new ArrayList<>();
    private final ArrayDeque<CharSequence> pending=new ArrayDeque<>();
    private final Runnable drawBatch=this::flush;
    private LiveChat chat;
    private long room;
    private boolean active,closed,allowRecent=true;
    private Dialog composer;
    private Future<?> sending;
    private int sendGeneration;

    LiveRoomPanel(VideoPage page){
        super(page.a);this.page=page;a=page.a;
        setOrientation(VERTICAL);setBackgroundColor(paper);
        LinearLayout header=row(a);pad(header,14,0,4,0);
        face=new CreatorAvatar(a,page.clip.avatar,page.clip.verification);
        header.addView(face,lin(dp(34),dp(34)));
        LinearLayout meta=col(a);pad(meta,10,0,3,0);
        host=strong(text(a,Clip.or(page.clip.author,page.clip.title),14,ink));
        meta.addView(host,lin(M,dp(22)));
        state=text(a,"正在获取直播间信息",11.5f,sub);
        meta.addView(state,lin(M,dp(19)));header.addView(meta,weight(0,W));
        click(header,page::openHost);
        header.addView(button(a,"settings",sub,19,"直播弹幕设置",()->page.player.barrage.settings(page.player)),lin(dp(46),M));
        addView(header,lin(M,dp(58)));divider(this,14);
        FrameLayout region=new FrameLayout(a);region.setBackgroundColor(pale);
        list=new ListView(a);list.setDivider(null);list.setVerticalScrollBarEnabled(false);
        list.setAdapter(adapter);pad(list,0,7,0,14);list.setClipToPadding(false);
        region.addView(list,box(M,M));
        empty=multi(label(a,"正在连接直播间…",13,sub),3);
        pad(empty,22,0,22,0);region.addView(empty,box(M,M));list.setEmptyView(empty);
        newer=pill(a,"新弹幕  ↓",true,this::latest);newer.setVisibility(GONE);
        region.addView(newer,pos(W,dp(34),BOTTOM|CENTER_HORIZONTAL,0,dp(18)));
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView v,int s){}
            public void onScroll(AbsListView v,int first,int visible,int total){
                if(first+visible>=total)newer.setVisibility(GONE);
            }
        });
        addView(region,weight(M,0));
    }
    void hostChanged(boolean changed){
        if(changed)face.photo(page.clip.avatar);
        face.verify(page.clip.verification);
        host.setText(Clip.or(page.clip.author,page.clip.title));
    }
    void room(long id){
        if(closed||id<=0)return;
        if(room!=id){reset();room=id;}
        connect();
    }
    void resume(){
        if(closed)return;
        active=true;connect();
    }
    private void connect(){
        if(!active||closed||chat!=null||room<=0||!page.current())return;
        allowRecent=messages.isEmpty()&&pending.isEmpty();
        chat=new LiveChat(room,this);chat.start(allowRecent);
    }
    private void disconnect(){
        if(chat!=null){chat.close();chat=null;}
        page.player.barrage.jump();
    }
    void reconnect(){
        if(!active||closed||!page.current())return;
        disconnect();
        connect();
    }
    void pause(){
        active=false;
        sendGeneration++;
        disconnect();
        if(composer!=null){composer.dismiss();composer=null;}
        if(sending!=null){sending.cancel(true);sending=null;}
        removeCallbacks(drawBatch);pending.clear();
    }
    private void reset(){
        boolean wasActive=active;pause();active=wasActive;
        messages.clear();adapter.notifyDataSetChanged();newer.setVisibility(GONE);
    }
    void accountChanged(){reset();connect();}
    void close(){closed=true;pause();}
    @Override public void onState(String status){
        if(!active||closed)return;
        boolean ready="已连接".equals(status);
        state.setText(ready?"实时弹幕已连接":status);
        state.setTextColor(ready?accentText:sub);
        empty.setText(ready?"还没有弹幕，来聊聊吧":status);
    }
    @Override public void onRecent(String user,String message,int color){
        if(allowRecent)append(user,message,true);
    }
    @Override public void onMessage(String user,String message,int color){
        onMessage(new LiveChat.Text(user,message,color));
    }
    @Override public void onMessage(LiveChat.Text chat){
        if(!active||closed||!page.current())return;
        String user=chat.user,message=chat.text;
        allowRecent=false;append(user,message,false,chat.emotes);
        NativePlayer p=page.player;
        if(p.comments&&!p.inPip&&!p.listening&&p.engine.isPlaying()){
            String prefix=page.lib.yes("liveDmName")&&!user.isEmpty()?user+"  ":"";
            p.barrage.receive(prefix+message,chat.color,chat.emotes,chat.own);
        }
    }
    private void append(String user,String message,boolean recent){
        append(user,message,recent,null);
    }
    private static final class Rich {
        final java.util.Map<String,String> emotes;
        Rich(java.util.Map<String,String> emotes){this.emotes=emotes;}
    }
    private void append(String user,String message,boolean recent,java.util.Map<String,String> emotes){
        if(!active||closed||!page.current()||message.isEmpty())return;
        SpannableStringBuilder item=new SpannableStringBuilder();
        if(recent)item.append("近期  ",new ForegroundColorSpan(sub),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(!user.isEmpty())item.append(user+"  ",new ForegroundColorSpan(accentText),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        item.append(message,new Rich(emotes),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(pending.isEmpty())postDelayed(drawBatch,120);
        if(pending.size()>=LIMIT)pending.removeFirst();
        pending.addLast(item);
    }
    private void flush(){
        if(!active||closed||pending.isEmpty())return;
        boolean follow=messages.isEmpty()||list.getLastVisiblePosition()>=messages.size()-1;
        int first=list.getFirstVisiblePosition();
        int top=list.getChildCount()>0?list.getChildAt(0).getTop()-list.getPaddingTop():0;
        messages.addAll(pending);pending.clear();
        int removed=Math.max(0,messages.size()-LIMIT);
        if(removed>0)messages.subList(0,removed).clear();
        adapter.notifyDataSetChanged();
        if(follow)latest();
        else{
            if(removed>0)list.setSelectionFromTop(Math.max(0,first-removed),top);
            newer.setVisibility(VISIBLE);
        }
    }
    void latest(){
        newer.setVisibility(GONE);
        if(!messages.isEmpty())list.setSelection(messages.size()-1);
    }
    private final class Messages extends BaseAdapter {
        public int getCount(){return messages.size();}
        public CharSequence getItem(int i){return messages.get(i);}
        public long getItemId(int i){return i;}
        public boolean areAllItemsEnabled(){return false;}
        public boolean isEnabled(int i){return false;}
        public View getView(int i,View old,ViewGroup parent){
            TextView row;
            if(old==null){
                row=multi(text(a,"",14,ink),8);pad(row,15,6,15,6);
                row.setLayoutParams(new AbsListView.LayoutParams(M,W));
            }else row=(TextView)old;
            CharSequence item=getItem(i);row.setText(item);
            if(!(item instanceof Spanned value))return row;
            Rich[] spans=value.getSpans(0,value.length(),Rich.class);
            if(spans.length>0)Emotes.bind(row,value.getSpanStart(spans[0]),spans[0].emotes);
            return row;
        }
    }
    void compose(){
        if(!active||closed||!page.current()||composer!=null||sending!=null)return;
        if(!a.account.logged){
            if(page.player.full)page.player.fullscreen(false);
            a.login(this::compose);return;
        }
        if(room<=0){toast(a,"正在获取直播间信息");return;}
        final Session actor=Session.active;final long target=room;
        Dialog dialog=Panels.dialog(a,true);composer=dialog;
        dialog.setOnDismissListener(x->{if(composer==dialog)composer=null;});
        LinearLayout body=Panels.sheet(a);pad(body,14,0,14,16);
        LinearLayout bar=row(a);bar.addView(strong(text(a,"发送直播弹幕",16,ink)),weight(0,M));
        TextView send=pill(a,"发送",true,()->{});bar.addView(send,lin(W,dp(34)));
        body.addView(bar,lin(M,dp(50)));
        EditText input=new EditText(a);input.setSingleLine(true);input.setTextSize(15);
        input.setTextColor(ink);input.setHintTextColor(sub);input.setHint("发个弹幕聊聊吧");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        input.setBackground(round(surface,9));pad(input,12,11,12,11);body.addView(input,lin(M,W));
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        send.setEnabled(false);send.setAlpha(.45f);
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence value,int start,int count,int after){}
            public void onTextChanged(CharSequence value,int start,int before,int count){}
            public void afterTextChanged(Editable value){
                boolean ready=sending==null&&!value.toString().trim().isEmpty();
                send.setEnabled(ready);send.setAlpha(ready?1f:.45f);
            }
        });
        click(send,()->{
            String message=input.getText().toString().trim();
            if(!active||!page.current()||!dialog.isShowing()||message.isEmpty()||sending!=null)return;
            if(actor==null||actor!=Session.active||target!=room){dialog.dismiss();toast(a,"账号或直播间已变更");return;}
            send.setEnabled(false);input.setEnabled(false);send.setText("发送中");
            int attempt=++sendGeneration;
            sending=page.request(()->LiveMessage.send(actor,target,message),ok->{
                if(!active||attempt!=sendGeneration||target!=room||actor!=Session.active)return;
                sending=null;dialog.dismiss();toast(a,"弹幕已发送");
            },why->{
                if(!active||attempt!=sendGeneration||target!=room||actor!=Session.active)return;
                sending=null;input.setEnabled(true);send.setEnabled(true);send.setText("发送");toast(a,why);
            });
        });
        input.setOnEditorActionListener((v,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEND)return false;
            if(send.isEnabled())send.performClick();return true;
        });
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            |WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        Panels.show(dialog,body,Math.min(dp(520),a.getResources().getDisplayMetrics().widthPixels),W);
        input.requestFocus();
    }
}
