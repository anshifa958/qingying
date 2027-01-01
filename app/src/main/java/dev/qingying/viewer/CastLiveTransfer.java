package dev.qingying.viewer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;

/** A live segment is buffered once, before any bytes are exposed to the renderer. */
final class CastLiveTransfer implements AutoCloseable {
    private static final int SAMPLE=4096;
    record Slice(long start,long size){}
    record Document(HttpUrl base,byte[] bytes){}
    interface Loader {Document playlist(HttpUrl url)throws IOException;}
    private static HttpUrl base(HttpUrl original,Response response){
        HttpUrl actual=response.request().url();
        return PlaybackPolicy.mediaReference(actual.toString())?actual:original;
    }
    // Resolve the matching object from the alternative's own playlist. A playlist-only check returns null.
    interface Lookup {HttpUrl find(int route,Loader loader)throws IOException;}
    private final ScheduledExecutorService timer=CastUpstream.monitor();
    private final ExecutorService workers=Executors.newFixedThreadPool(2,r->{
        Thread t=new Thread(r,"live-cast-probe");t.setDaemon(true);return t;
    });
    private final Set<Call> calls=ConcurrentHashMap.newKeySet();
    private final Call.Factory client;
    private final Headers headers;
    private volatile boolean closed;
    CastLiveTransfer(Call.Factory client,Headers headers){this.client=client;this.headers=headers;}

    static final class Partial implements CastRelay.Write {
        final okio.Buffer data=new okio.Buffer();
        private RandomAccessFile disk;
        private File path;
        long size;
        int first;
        long total;
        HttpUrl base;
        String tag;
        long offset(){
            // Signed links can point to independently packaged objects. A sequence number alone
            // cannot authorize splicing two byte streams, even for the same quality and codec.
            return tag!=null&&total>size?size:0;
        }
        public void close()throws IOException{
            size=0;data.clear();tag=null;
            try{if(disk!=null)disk.close();}
            finally{disk=null;if(path!=null)path.delete();path=null;}
        }
        void start(Response r)throws IOException{
            close();total=r.body().contentLength();
            String etag=r.header("ETag","");
            tag=etag.length()>2&&etag.startsWith("\"")&&etag.endsWith("\"")?etag:null;
        }
        // Spill large segments, retaining the validated prefix across CDN retries.
        void append(byte[] bytes,int n,boolean playlist)throws IOException{
            if(size==0)first=bytes[0]&255;
            if(!playlist&&disk==null&&size+n>1024*1024){
                path=File.createTempFile("qy-live-",".tmp");
                disk=new RandomAccessFile(path,"rw");
                disk.write(data.readByteArray());
            }
            if(disk==null)data.write(bytes,0,n);else disk.write(bytes,0,n);
            size+=n;
        }
        public void copy(long off,long len,OutputStream out)throws IOException{
            if(disk==null){data.copyTo(out,off,len);return;}
            disk.seek(off);
            byte[] buffer=new byte[65536];
            while(len>0){
                int n=(int)Math.min(buffer.length,len);
                disk.readFully(buffer,0,n);out.write(buffer,0,n);len-=n;
            }
        }
    }
    private Request.Builder request(HttpUrl url){
        return new Request.Builder().url(url).headers(headers).header("Accept-Encoding","identity");
    }
    private void checkOpen()throws InterruptedIOException{
        if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }
    private static boolean media(ResponseBody body){
        MediaType type=body.contentType();
        return type==null||!("text".equals(type.type())||type.subtype().contains("json")
            ||type.subtype().contains("xml")||type.subtype().contains("mpegurl"));
    }
    final class Attempt implements Loader {
        private final int route,count;
        private final Lookup lookup;
        int next;
        Attempt(int route,int count,Lookup lookup){
            this.route=route;this.count=count;this.lookup=lookup;next=route+1;
        }
        public Document playlist(HttpUrl url)throws IOException{
            Partial part=new Partial();
            read(url,part,true,null);
            return new Document(part.base,part.data.readByteArray());
        }
        void segment(HttpUrl url,Partial partial,Slice slice)throws IOException{
            // A 206 without a matching strong validator must never be appended. Retry the
            // same, already identified HLS object in full, at most once.
            if(!read(url,partial,false,slice)&&!read(url,partial,false,slice))
                throw new IOException("Invalid live range");
            if(partial.size<8||partial.first=='<'||partial.first=='{'||partial.first=='#')
                throw new IOException("Invalid live media");
        }
        private boolean read(HttpUrl url,Partial part,boolean playlist,Slice slice)throws IOException{
            checkOpen();
            long offset=part.offset();
            Request.Builder req=request(url);
            long start=slice==null?0:slice.start();
            if(slice!=null||offset>0)req.header("Range","bytes="+(start+offset)+"-"+(start+(slice==null?part.total:slice.size())-1));
            if(offset>0)req.header("If-Range",part.tag);
            Call call=client.newCall(req.build());
            call.timeout().timeout(playlist?6:15,TimeUnit.SECONDS);
            calls.add(call);
            try{
                checkOpen();
                CastUpstream.Watch watch=new CastUpstream.Watch(timer,call,count,route,start+offset,
                    (n,at)->new Probe(lookup,n,playlist?0:at));
                try(watch;Response r=call.execute()){
                    ResponseBody body=r.body();
                    if(body==null||(!playlist&&!media(body)))
                        throw new IOException("Invalid live response");
                    if(playlist)part.base=base(url,r);
                    if(slice!=null){
                        String prefix="bytes "+(start+offset)+"-"+(start+slice.size()-1)+"/";
                        if(r.code()!=206||!r.header("Content-Range","").startsWith(prefix)
                                ||body.contentLength()>=0&&body.contentLength()!=slice.size()-offset
                                ||offset>0&&!part.tag.equals(r.header("ETag"))){
                            if(offset==0)throw new IOException("Invalid live byte range");
                            part.close();return false;
                        }
                        if(offset==0){part.start(r);part.total=slice.size();}
                    }else if(r.code()==200)part.start(r);
                    else if(offset>0&&(r.code()==206||r.code()==416)){
                        String wanted="bytes "+offset+"-"+(part.total-1)+"/"+part.total;
                        if(r.code()!=206||!wanted.equals(r.header("Content-Range"))||!part.tag.equals(r.header("ETag"))
                                ||body.contentLength()>=0&&body.contentLength()!=part.total-offset){
                            part.close();return false;
                        }
                    }else throw new IOException("Unavailable live object");
                    byte[] buffer=new byte[16384];
                    InputStream in=body.byteStream();
                    for(int n;(n=in.read(buffer))!=-1;){
                        if(part.total>=0&&n>part.total-part.size)
                            throw new IOException("Excess live data");
                        watch.arrived(n);part.append(buffer,n,playlist);watch.resume();
                    }
                    if(part.size==0||part.total>=0&&part.size!=part.total)throw new EOFException();
                    return true;
                }finally{next=watch.next;}
            }catch(RejectedExecutionException stopped){throw new InterruptedIOException();}
            finally{calls.remove(call);}
        }
    }
    private final class Probe implements PlaybackStall.Probe,Loader {
        private final long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(PlaybackStall.PROBE_TIMEOUT_MS);
        private final Future<?> task;
        private volatile boolean canceled,ok;
        private volatile Call active;
        Probe(Lookup lookup,int route,long offset){
            task=workers.submit(()->{
                try{
                    HttpUrl object=lookup.find(route,this);
                    if(object!=null)sample(object,offset);
                    ok=!canceled&&System.nanoTime()<deadline;
                }catch(IOException|RuntimeException unavailable){
                    // A probe has no authority to change the selected CDN.
                }finally{active=null;}
            });
        }
        private Response open(Request.Builder req)throws IOException{
            Call call=client.newCall(req.build());
            active=call;
            long left=deadline-System.nanoTime();
            checkOpen();
            if(canceled||left<=0)throw new InterruptedIOException();
            call.timeout().timeout(left,TimeUnit.NANOSECONDS);
            return call.execute();
        }
        public Document playlist(HttpUrl url)throws IOException{
            try(Response r=open(request(url))){
                ResponseBody body=r.body();
                if(r.code()!=200||body==null)
                    throw new IOException("Invalid probe playlist");
                return new Document(base(url,r),body.bytes());
            }
        }
        private void sample(HttpUrl url,long offset)throws IOException{
            try(Response r=open(request(url).header("Range","bytes="+offset+"-"+(offset+SAMPLE-1)))){
                ResponseBody body=r.body();
                if(body==null||!media(body)||!(r.code()==200||r.code()==206
                        &&r.header("Content-Range","").startsWith("bytes "+offset+"-")))throw new IOException();
                long size=body.contentLength(),want=size<0?SAMPLE:Math.min(size,SAMPLE);
                if(want<1||!body.source().request(want))throw new EOFException();
                if(offset==0||r.code()==200){
                    String prefix=body.source().peek().readUtf8(Math.min(want,16)).trim();
                    if(want<8||prefix.startsWith("<")||prefix.startsWith("{")||prefix.startsWith("#"))throw new IOException();
                }
                if(size<0||size>want)active.cancel();
            }
        }
        public boolean verified(){return ok&&!canceled;}
        public boolean finished(){return task.isDone()||System.nanoTime()>=deadline;}
        public void cancel(){
            canceled=true;
            Call call=active;if(call!=null)call.cancel();
            task.cancel(true);
        }
    }
    public void close(){
        closed=true;timer.shutdownNow();workers.shutdownNow();
        for(Call call:calls)call.cancel();
    }
}
