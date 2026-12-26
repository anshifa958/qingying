package dev.qingying.viewer;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.CookieJar;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One read-only subscription per live player. All state transitions and UI callbacks run on main. */
final class LiveChat implements AutoCloseable {
    interface Listener {
        void onMessage(String user,String text,int color);
        default void onMessage(Text item){onMessage(item.user,item.text,item.color);}
        void onState(String status);
        default void onRecent(String user,String text,int color){}
    }
    private static final String API="https://api.live.bilibili.com/xlive/web-room/v1/";
    private static final String ORIGIN="https://live.bilibili.com";
    private static final String DENIED="实时弹幕需要平台验证";
    private static final long PING=25_000,PONG_TIMEOUT=65_000;
    private static final int MAX_RETRIES=5;
    private static final class Transport {
        static final OkHttpClient HTTP=new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).connectTimeout(10,TimeUnit.SECONDS).build();
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final long roomId;
    private Listener listener;
    private Session owner;
    private Future<?> lookup,recent;
    private WebSocket socket;
    private boolean started,joined,received;
    private volatile boolean closed;
    private int failures;
    private long lastPong;
    private final Runnable deadline=()->retry("连接超时");
    private final Runnable beat=this::heartbeat;
    private final Runnable reconnect=this::connect;

    LiveChat(long roomId,Listener listener){
        this.roomId=roomId;this.listener=listener;
    }
    void start(boolean fetchRecent){
        if(Looper.myLooper()!=main.getLooper()){main.post(()->start(fetchRecent));return;}
        if(started||closed)return;
        started=true;owner=Session.active;
        if(roomId<=0){state("直播间信息无效");return;}
        // History is just a one-time panel preview. Never replay it as live overlay text.
        if(fetchRecent)recent=Bili.load(this::loadRecent,items->{
            recent=null;
            if(!current()||received)return;
            for(Text item:items){
                if(closed)return;
                listener.onRecent(item.user,item.text,item.color);
            }
        },why->recent=null);
        connect();
    }
    private List<Text> loadRecent()throws Exception{
        JSONObject data=Bili.get(API+"dM/gethistory?roomid="+roomId).getJSONObject("data");
        JSONArray room=data.optJSONArray("room");
        List<Text> items=new ArrayList<>();
        if(room!=null)for(int i=Math.max(0,room.length()-10);i<room.length();i++){
            JSONObject row=room.optJSONObject(i);
            if(row==null)continue;
            Text item=Text.from(row.opt("nickname"),row.opt("text"),null);
            if(item!=null)items.add(item);
        }
        return items;
    }
    private void state(String status){if(!closed)listener.onState(status);}
    private boolean current(){
        if(closed)return false;
        if(owner==Session.active)return true;
        state("账号已变化，请重新进入直播间");close();return false;
    }
    private void connect(){
        if(!current())return;
        state(failures==0?"连接中":"正在重连");
        if(closed)return;
        final int index=failures;
        lookup=Bili.load(()->{
            try{
                // The current endpoint requires WBI signing even for a read-only guest request.
                JSONObject nav=Bili.raw("/x/web-interface/nav",owner,null);
                String mixin=LiveDanmakuAuth.mixinKey(nav);
                String path=LiveDanmakuAuth.requestPath(roomId,mixin,System.currentTimeMillis()/1000);
                JSONObject response=Bili.raw(LiveDanmakuAuth.ticketUrl(path),owner,null);
                return Entry.read(response.optJSONObject("data"),index);
            }catch(Bili.Problem rejected){return new Entry(null,0,null,rejected.getMessage());}
        },entry->{
            lookup=null;
            if(!current())return;
            if(entry.error!=null){stop(entry.error);return;}
            try{
                long uid=0;
                if(owner!=null){
                    if(!LoginState.validId(owner.uid())){stop("登录状态待核验");return;}
                    uid=Long.parseLong(owner.uid());
                }
                JSONObject join=new JSONObject().put("uid",uid).put("roomid",roomId)
                    .put("protover",2).put("platform","web").put("type",2).put("key",entry.token);
                Request request=new Request.Builder().url(websocketUrl(entry.host,entry.port))
                    .header("User-Agent",Bili.UA).header("Origin",ORIGIN)
                    .header("Referer",ORIGIN+"/"+roomId).build();
                socket=Transport.HTTP.newWebSocket(request,new Channel(LivePacket.subscribe(join.toString())));
                main.postDelayed(deadline,15_000);
            }catch(JSONException|IllegalArgumentException e){stop("直播弹幕连接信息无效");}
        },why->{lookup=null;if(current())retry("网络暂时不可用");});
    }
    private static final class Entry {
        final String host,token,error;
        final int port;
        Entry(String host,int port,String token,String error){this.host=host;this.port=port;this.token=token;this.error=error;}
        static Entry read(JSONObject data,int index){
            Object ticket=data==null?null:data.opt("token");
            JSONArray hosts=data==null?null:data.optJSONArray("host_list");
            if(!(ticket instanceof String)||((String)ticket).trim().isEmpty()||((String)ticket).length()>8192)
                return new Entry(null,0,null,"实时弹幕暂未获得授权");
            if(hosts!=null)for(int i=0;i<Math.min(32,hosts.length());i++){
                JSONObject endpoint=hosts.optJSONObject((i+index)%hosts.length());
                if(endpoint==null)continue;
                String host=endpoint.optString("host","").toLowerCase(Locale.ROOT);
                int port=endpoint.optInt("wss_port",0);
                if(allowed(host,port))return new Entry(host,port,(String)ticket,null);
            }
            return new Entry(null,0,null,"实时弹幕暂无可用线路");
        }
    }
    static String websocketUrl(String host,int port){
        if(!allowed(host,port))throw new IllegalArgumentException("Untrusted live endpoint");
        return "wss://"+host+(port==443?"":":"+port)+"/sub";
    }
    static boolean allowed(String host,int port){
        return (port==443||port==2245)&&host!=null&&host.length()<=253&&host.endsWith(".chat.bilibili.com")
            &&host.matches("[a-z0-9][a-z0-9-]{0,62}(\\.[a-z0-9][a-z0-9-]{0,62})+");
    }
    static final class Text {
        final String user,text;
        boolean own;
        java.util.Map<String,String> emotes=java.util.Collections.emptyMap();
        final int color;
        Text(String user,String text,int color){this.user=user;this.text=text;this.color=color;}
        static Text from(Object user,Object message,Object rgb){
            String text=clean(message,180);
            if(text.isEmpty())return null;
            return new Text(clean(user,42),text,opaque(rgb));
        }
        static boolean chatEvent(String kind){
            return kind!=null&&(kind.equals("DANMU_MSG")||kind.startsWith("DANMU_MSG:"));
        }
        static Text event(JSONObject data,String viewer){
            if(!chatEvent(data.optString("cmd","")))return null;
            JSONArray info=data.optJSONArray("info");
            if(info==null)return null;
            JSONArray style=info.optJSONArray(0),sender=info.optJSONArray(2);
            Text item=from(sender==null?null:sender.opt(1),info.opt(1),style==null?null:style.opt(3));
            if(item!=null){
                item.emotes=Emotes.live(item.text,style);
                item.own=sender!=null&&viewer!=null&&!viewer.isEmpty()&&viewer.equals(sender.optString(0,""));
            }
            return item;
        }
    }
    static int opaque(Object value){
        if(!(value instanceof Integer||value instanceof Long))return 0xffffffff;
        long rgb=((Number)value).longValue();
        return rgb>=0&&rgb<=0xffffff?0xff000000|(int)rgb:0xffffffff;
    }
    static String clean(Object value,int max){
        if(!(value instanceof String))return "";
        String input=(String)value;
        StringBuilder output=new StringBuilder();
        for(int i=0,n=0;i<input.length()&&n<max;){
            int cp=input.codePointAt(i);i+=Character.charCount(cp);
            if(cp>=0x202a&&cp<=0x202e||cp>=0x2066&&cp<=0x2069||cp>=0xd800&&cp<=0xdfff)continue;
            if(Character.isISOControl(cp)||cp==0x2028||cp==0x2029)cp=' ';
            output.appendCodePoint(cp);n++;
        }
        return output.toString().trim();
    }
    private static final class Batch {
        boolean accepted,denied,pong;
        final List<Text> messages=new ArrayList<>();
        static Batch decode(ByteString bytes,String viewer)throws IOException{
            if(bytes.size()>LivePacket.MAX_WIRE)throw new IOException();
            Batch batch=new Batch();
            for(LivePacket.Frame frame:LivePacket.parse(bytes.toByteArray())){
                if(frame.operation==LivePacket.PONG){batch.pong=true;continue;}
                try{
                    if(frame.operation==LivePacket.JOINED){
                        Object code=new JSONObject(frame.body).opt("code");
                        if(!Integer.valueOf(0).equals(code)&&!Long.valueOf(0L).equals(code)){batch.denied=true;break;}
                        batch.accepted=true;
                    }else if(batch.messages.size()<128){
                        Text item=Text.event(new JSONObject(frame.body),viewer);
                        if(item!=null)batch.messages.add(item);
                    }
                }catch(JSONException bad){if(frame.operation==LivePacket.JOINED)throw new IOException();}
            }
            return batch;
        }
    }
    private final class Channel extends WebSocketListener {
        private byte[] join;
        private final AtomicInteger queued=new AtomicInteger();
        Channel(byte[] join){this.join=join;}
        private boolean active(WebSocket ws){return ws==socket&&current();}
        @Override public void onOpen(WebSocket ws,Response response){
            main.post(()->{
                if(!active(ws))return;
                byte[] packet=join;join=null;
                if(packet==null||!ws.send(ByteString.of(packet)))retry("连接中断");
            });
        }
        @Override public void onMessage(WebSocket ws,ByteString bytes){
            if(closed)return;
            // Decode on the WebSocket reader; bound outstanding work for very busy rooms.
            Batch batch;
            try{batch=Batch.decode(bytes,owner==null?"":owner.uid());}
            catch(IOException|RuntimeException invalid){
                main.post(()->{if(active(ws))stop("直播弹幕格式暂不支持");});return;
            }
            if(!batch.accepted&&!batch.denied&&!batch.pong&&(batch.messages.isEmpty()||queued.get()>=6))return;
            queued.incrementAndGet();
            main.post(()->{
                queued.decrementAndGet();
                if(!active(ws))return;
                if(batch.denied){stop(DENIED);return;}
                if(batch.accepted&&!joined){
                    joined=true;lastPong=SystemClock.elapsedRealtime();
                    main.removeCallbacks(deadline);state("已连接");heartbeat();
                }
                if(!joined||closed)return;
                if(batch.pong){lastPong=SystemClock.elapsedRealtime();failures=0;}
                for(Text item:batch.messages){
                    if(!active(ws))break;
                    received=true;listener.onMessage(item);
                }
            });
        }
        @Override public void onClosing(WebSocket ws,int code,String reason){
            ws.close(1000,null);
            main.post(()->{
                if(!active(ws))return;
                if(code==1008||code>=4000)stop(DENIED);else retry("连接已关闭");
            });
        }
        @Override public void onClosed(WebSocket ws,int code,String reason){
            main.post(()->{if(active(ws))retry("连接已关闭");});
        }
        @Override public void onFailure(WebSocket ws,Throwable error,Response response){
            int code=response==null?0:response.code();
            main.post(()->{
                if(!active(ws))return;
                if(code>=300&&code<500)stop(code==401||code==403||code==412||code==429?DENIED:"实时弹幕连接被拒绝");
                else retry("网络暂时不可用");
            });
        }
    }
    private void heartbeat(){
        if(!joined||socket==null||!current())return;
        if(SystemClock.elapsedRealtime()-lastPong>PONG_TIMEOUT||!socket.send(ByteString.of(LivePacket.heartbeat()))){
            retry("心跳超时");return;
        }
        main.postDelayed(beat,PING);
    }
    private void releaseSocket(){
        main.removeCallbacks(beat);main.removeCallbacks(deadline);main.removeCallbacks(reconnect);
        WebSocket old=socket;socket=null;joined=false;
        if(old!=null)old.cancel();
    }
    private void stop(String reason){releaseSocket();state(reason);}
    private void retry(String reason){
        if(!current())return;
        releaseSocket();
        if(failures>=MAX_RETRIES){state("实时弹幕已断开，"+reason);return;}
        long delay=1000L<<failures++;
        state("正在重连");if(!closed)main.postDelayed(reconnect,delay);
    }
    @Override public void close(){
        closed=true;
        if(Looper.myLooper()==main.getLooper())dispose();else main.post(this::dispose);
    }
    private void dispose(){
        main.removeCallbacksAndMessages(null);
        if(lookup!=null){lookup.cancel(true);lookup=null;}
        if(recent!=null){recent.cancel(true);recent=null;}
        releaseSocket();listener=null;owner=null;
    }
}
