package dev.qingying.viewer;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;
import okio.Timeout;

/** No network. Drive each callback explicitly, including after cancellation. */
final class LivePlaylistLab implements Call.Factory,Callback {
    private static final String FIRST="https://first.invalid/stream/index.m3u8";
    private static final String SECOND="https://second.invalid/stream/index.m3u8";
    private static final String M3U="#EXTM3U\n#EXTINF:4,\n1.ts\n";
    private static final Request REQUEST=new Request.Builder().url(FIRST).header("Origin","https://live.bilibili.com").build();
    private final List<Fake> calls=new ArrayList<>();
    private int deliveries,failures;
    private HttpUrl winner;
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}

    private static final class Fake implements Call {
        final Request request;
        final CountDownLatch sent=new CountDownLatch(1);
        volatile boolean canceled;
        Callback callback;
        Fake(Request r){request=r;}
        public Request request(){return request;}
        public Timeout timeout(){return Timeout.NONE;}
        public Call clone(){return new Fake(request);}
        public boolean isExecuted(){return callback!=null;}
        public boolean isCanceled(){return canceled;}
        public void cancel(){canceled=true;}
        public void enqueue(Callback cb){callback=cb;sent.countDown();}
        public Response execute(){throw new AssertionError("Unexpected blocking transport");}
        void respond(String body)throws IOException{
            callback.onResponse(this,new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(body,null)).build());
        }
        void fail(){callback.onFailure(this,new IOException("Test failure"));}
    }
    public Call newCall(Request request){Fake call=new Fake(request);calls.add(call);return call;}
    public void onFailure(Call call,IOException e){failures++;}
    public void onResponse(Call call,Response response)throws IOException{
        try(Response r=response){
            check(r.body().string().equals(M3U),"The winner must retain its body");
            winner=r.request().url();deliveries++;
        }
    }
    static void verify()throws Exception{
        LivePlaylistLab fast=new LivePlaylistLab();
        LivePlaylist route=new LivePlaylist(fast,FIRST,SECOND,5000);
        route.newCall(REQUEST).enqueue(fast);
        fast.calls.get(0).respond(M3U);
        check(!fast.calls.get(1).isExecuted()&&fast.deliveries==1&&!route.backupWon,"Fast primary");
        LivePlaylistLab slow=new LivePlaylistLab();
        route=new LivePlaylist(slow,FIRST,SECOND,5);
        route.newCall(REQUEST).enqueue(slow);
        Fake second=slow.calls.get(1);
        check(second.sent.await(2,TimeUnit.SECONDS)&&second.request.header("Origin").equals(REQUEST.header("Origin")),"Hedged GET");
        second.respond(M3U);slow.calls.get(0).respond(M3U);
        check(route.backupWon&&slow.deliveries==1&&slow.failures==0&&slow.calls.get(0).canceled,"Only one delivery");
        check(slow.winner.toString().equals(SECOND)&&route.newCall(REQUEST).request().url().equals(slow.winner),"CDN retained on reload");
        Request chunk=REQUEST.newBuilder().url(slow.winner.resolve("1.ts")).build();
        check(route.newCall(chunk).request()==chunk&&slow.calls.size()==4,"Segments are never raced");
        LivePlaylistLab bad=new LivePlaylistLab();
        route=new LivePlaylist(bad,FIRST,SECOND,5000);
        route.newCall(REQUEST).enqueue(bad);bad.calls.get(0).respond("<html>error</html>");
        check(bad.calls.get(1).isExecuted(),"Invalid playlist starts alternate immediately");
        bad.calls.get(1).respond(M3U);
        check(bad.deliveries==1&&bad.failures==0&&route.backupWon,"Invalid playlist discarded");
        LivePlaylistLab both=new LivePlaylistLab();
        route=new LivePlaylist(both,FIRST,SECOND,5000);
        route.newCall(REQUEST).enqueue(both);both.calls.get(0).fail();both.calls.get(1).fail();
        check(both.failures==1&&both.deliveries==0,"One failure on double error");
        LivePlaylistLab leave=new LivePlaylistLab();
        Call open=new LivePlaylist(leave,FIRST,SECOND,5000).newCall(REQUEST);
        open.enqueue(leave);open.cancel();leave.calls.get(0).fail();
        check(leave.failures==1&&!leave.calls.get(1).isExecuted()&&open.isCanceled(),"Exit cancels delayed request");
    }
}
