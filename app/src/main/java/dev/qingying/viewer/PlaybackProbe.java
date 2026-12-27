package dev.qingying.viewer;

import android.net.Uri;
import android.os.SystemClock;
import androidx.media3.exoplayer.hls.playlist.*;
import java.io.*;
import java.util.concurrent.*;
import okhttp3.*;
import okio.BufferedSource;

/** A bounded check of one same-quality alternative. Only the player thread can commit a move. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlaybackProbe implements PlaybackStall.Probe {
    private static final int SAMPLE=4096,MAX_PLAYLIST=64*1024;
    static final long TIMEOUT_MS=PlaybackStall.PROBE_TIMEOUT_MS;
    private static final ExecutorService WORKERS=Executors.newFixedThreadPool(2,r->{
        Thread t=new Thread(r,"media-probe");t.setDaemon(true);return t;
    });
    final int route;
    final long started=SystemClock.elapsedRealtime();
    private final Call.Factory transport;
    private final Headers headers;
    private final Future<?> task;
    private volatile Call active;
    private volatile boolean canceled;
    private volatile boolean verified;

    PlaybackProbe(Call.Factory transport,Headers headers,int route,boolean live,
                  String video,long videoOffset,String audio,long audioOffset){
        this.transport=transport;this.headers=headers;this.route=route;
        task=WORKERS.submit(()->{
            try{
                if(live)checkPlaylist(HttpUrl.get(video),false);
                else{
                    if(video!=null)sample(HttpUrl.get(video),videoOffset,-1);
                    if(audio!=null)sample(HttpUrl.get(audio),audioOffset,-1);
                }
                verified=!canceled&&(video!=null||audio!=null)&&remaining()>0;
            }catch(IOException|RuntimeException ignored){
                // A failed check leaves the original transfer in charge.
            }finally{active=null;}
        });
    }
    private long remaining(){return TIMEOUT_MS-(SystemClock.elapsedRealtime()-started);}
    public boolean verified(){return !canceled&&verified;}
    public boolean finished(){return task.isDone()||remaining()<=0;}
    public void cancel(){
        canceled=true;
        Call call=active;if(call!=null)call.cancel();
        task.cancel(true);
    }
    private Response open(HttpUrl url,String range)throws IOException{
        Request.Builder request=new Request.Builder().url(url).headers(headers).header("Accept-Encoding","identity");
        if(range!=null)request.header("Range",range);
        Call call=transport.newCall(request.build());
        active=call;
        long left=remaining();
        if(canceled||left<=0)throw new InterruptedIOException();
        call.timeout().timeout(left,TimeUnit.MILLISECONDS);
        return call.execute();
    }
    private void sample(HttpUrl url,long offset,long length)throws IOException{
        int size=length>0?(int)Math.min(SAMPLE,length):SAMPLE;
        try(Response r=open(url,"bytes="+offset+"-"+(offset+size-1))){
            if(r.body()==null||!(r.code()==206||r.code()==200&&offset==0))throw new IOException();
            if(r.code()==206&&!r.header("Content-Range","").startsWith("bytes "+offset+"-"))throw new IOException();
            MediaType type=r.body().contentType();
            if(type!=null&&("text".equals(type.type())||type.subtype().contains("json")
                    ||type.subtype().contains("xml")||type.subtype().contains("mpegurl")))throw new IOException();
            long bytes=r.body().contentLength();
            if(bytes>=0)size=(int)Math.min(bytes,size);
            BufferedSource body=r.body().source();
            if(size<512||!body.request(size))throw new IOException();
            if(offset==0){
                String prefix=body.peek().readUtf8(16).trim();
                if(prefix.startsWith("<")||prefix.startsWith("{")||prefix.startsWith("#EXTM3U"))throw new IOException();
            }
            // A CDN may ignore Range. Do not drain an entire video or HLS segment on close.
            if(bytes<0||bytes>size)active.cancel();
        }
    }
    private static HttpUrl resolve(HttpUrl base,String part)throws IOException{
        HttpUrl url=base.resolve(part);
        if(url==null||!PlaybackPolicy.trustedMedia(url.toString(),false))throw new IOException();
        return url;
    }
    private void checkPlaylist(HttpUrl url,boolean nested)throws IOException{
        HlsPlaylist list;
        HttpUrl base;
        try(Response r=open(url,null)){
            if(!r.isSuccessful()||r.body()==null||r.body().contentLength()>MAX_PLAYLIST)throw new IOException();
            BufferedSource body=r.body().source();
            if(body.request(MAX_PLAYLIST+1)){active.cancel();throw new IOException();}
            base=r.request().url();
            list=new HlsPlaylistParser().parse(Uri.parse(base.toString()),new ByteArrayInputStream(body.readByteArray()));
        }
        if(!nested&&list instanceof HlsMultivariantPlaylist master&&!master.variants.isEmpty()){
            checkPlaylist(resolve(base,master.variants.get(0).url.toString()),true);return;
        }
        if(list instanceof HlsMediaPlaylist media){
            for(int i=media.segments.size()-1;i>=0;i--){
                HlsMediaPlaylist.Segment segment=media.segments.get(i);
                if(segment.hasGapTag)continue;
                sample(resolve(base,segment.url),segment.byteRangeOffset,segment.byteRangeLength);
                return;
            }
        }
        throw new IOException();
    }
}
