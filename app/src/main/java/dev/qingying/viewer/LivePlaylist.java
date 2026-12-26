package dev.qingying.viewer;

import java.io.IOException;
import java.util.concurrent.*;
import okhttp3.*;
import okio.Timeout;

/** Only the initial HLS playlist may use a second CDN. Segments and reloads have one owner. */
final class LivePlaylist implements Call.Factory {
    private static final ScheduledThreadPoolExecutor TIMER=new ScheduledThreadPoolExecutor(1,r->{
        Thread t=new Thread(r,"live-playlist");t.setDaemon(true);return t;
    });
    static { TIMER.setRemoveOnCancelPolicy(true); }
    private final Call.Factory transport;
    private final HttpUrl primary,backup;
    private final long delayMs;
    private boolean opened;
    volatile boolean backupWon;
    volatile long elapsedMs=-1;

    LivePlaylist(Call.Factory transport,String primary,String backup,long delayMs){
        this.transport=transport;this.primary=HttpUrl.get(primary);this.backup=HttpUrl.get(backup);
        this.delayMs=delayMs;
    }
    @Override public synchronized Call newCall(Request request){
        if(!request.method().equals("GET")||!request.url().equals(primary))return transport.newCall(request);
        if(opened)return transport.newCall(backupWon?alternate(request):request);
        opened=true;
        return new Opening(request);
    }
    private Request alternate(Request request){return request.newBuilder().url(backup).build();}

    // Media3 enqueues asynchronously. Keep the winning response (including its real base URL)
    // intact so relative segment URLs resolve against the same CDN as the playlist.
    private final class Opening implements Call,Callback {
        private final Call first,second;
        private boolean executed,canceled,done,startedSecond;
        private int failures;
        private ScheduledFuture<?> pending;
        private Callback target;
        private long start;
        Opening(Request request){
            first=transport.newCall(request);second=transport.newCall(alternate(request));
        }
        @Override public Request request(){return first.request();}
        @Override public Timeout timeout(){return first.timeout();}
        @Override public Call clone(){return new Opening(request());}
        @Override public synchronized boolean isExecuted(){return executed;}
        @Override public synchronized boolean isCanceled(){return canceled;}
        private synchronized void begin(){
            if(executed)throw new IllegalStateException("Already Executed");
            executed=true;start=System.nanoTime();
        }
        @Override public Response execute() throws IOException {
            begin();return first.execute();
        }
        @Override public synchronized void enqueue(Callback callback){
            begin();target=callback;
            first.enqueue(this);
            if(!canceled&&!done&&!startedSecond)pending=TIMER.schedule(this::startSecond,delayMs,TimeUnit.MILLISECONDS);
        }
        private synchronized void startSecond(){
            if(done||canceled||startedSecond)return;
            startedSecond=true;
            second.enqueue(this);
        }
        private void stopTimer(){if(pending!=null)pending.cancel(false);}
        @Override public synchronized void cancel(){
            canceled=true;stopTimer();first.cancel();second.cancel();
        }
        @Override public void onFailure(Call call,IOException failure){
            synchronized(this){
                if(done)return;
                if(++failures==1&&!canceled){startSecond();return;}
                done=true;stopTimer();
            }
            target.onFailure(this,failure);
        }
        @Override public void onResponse(Call call,Response response)throws IOException{
            try{
                if(!response.isSuccessful()||response.body()==null||
                    !response.peekBody(16).string().trim().startsWith("#EXTM3U"))
                    throw new IOException("Invalid live playlist (HTTP "+response.code()+")");
            }catch(IOException e){
                response.close();onFailure(call,e);return;
            }
            boolean accepted;
            synchronized(this){
                accepted=!done&&!canceled;
                if(accepted){
                    done=true;stopTimer();backupWon=call==second;
                    elapsedMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
                }
            }
            if(!accepted){response.close();onFailure(call,new IOException("Canceled"));return;}
            (call==first?second:first).cancel();
            target.onResponse(this,response);
        }
    }
}
