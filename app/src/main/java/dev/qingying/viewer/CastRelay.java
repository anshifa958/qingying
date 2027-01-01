package dev.qingying.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** One random directory on the selected LAN interface, served only to the chosen renderer.
 * The receiver can select a known file and a range within it, never an upstream URL. */
final class CastRelay implements AutoCloseable {
    interface Source {
        void copy(boolean video,long offset,int length,OutputStream out)throws IOException;
        void close();
    }
    private final Source source;
    interface Resource {
        default boolean separate(){return false;}
        String entry();
        void prepare()throws IOException;
        File get(String name)throws IOException;
        void close();
    }
    interface Write extends Closeable {
        void copy(long from,long count,OutputStream out)throws IOException;
        default void close()throws IOException{}
    }
    private final Resource resource;
    private final InetAddress local,peer;
    private final BooleanSupplier allowed;
    private final String path="/qy/"+UUID.randomUUID()+"/";
    private final String codec,sound;
    private final int width,height,seconds;
    private final Set<Socket> clients=ConcurrentHashMap.newKeySet();
    private final ExecutorService workers=Executors.newFixedThreadPool(5);
    private final AtomicBoolean closed=new AtomicBoolean();
    private volatile ServerSocket server;
    private CastHls.Track video,audio;
    private byte[] master;
    private String base;
    private volatile long lastVideo,lastAudio;
    private final AtomicInteger reading=new AtomicInteger();
    private volatile boolean failed;
    CastRelay(InetAddress local,InetAddress peer,Source source,BooleanSupplier allowed,
              String codec,String sound,int width,int height,int seconds){
        this.local=local;this.peer=peer;this.source=source;this.resource=null;this.allowed=allowed;
        this.codec=codec;this.sound=sound;this.width=width;this.height=height;this.seconds=seconds;
    }
    CastRelay(InetAddress local,InetAddress peer,Resource resource,BooleanSupplier allowed){
        this.local=local;this.peer=peer;this.source=null;this.resource=resource;this.allowed=allowed;
        codec=sound="";width=height=seconds=0;
    }
    private boolean live(){return !closed.get()&&allowed.getAsBoolean();}
    private CastHls.Track index(boolean picture)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        for(int size=32768;live();size=(int)Math.min(Integer.MAX_VALUE,size*2L)){
            source.copy(picture,data.size(),size-data.size(),data);
            try{return CastHls.parse(data.toByteArray(),picture,seconds);}
            catch(CastHls.More incomplete){if(data.size()<size||size==Integer.MAX_VALUE)break;}
        }
        throw new IOException("Missing media index");
    }
    boolean start(){
        try{
            if(!live())throw new IOException();
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(PlaybackStall.BOTH_SLOW_MS+1000);
            if(resource!=null){
                workers.submit(()->{resource.prepare();return true;}).get(deadline-System.nanoTime(),TimeUnit.NANOSECONDS);
            }else{
                Future<CastHls.Track> v=workers.submit(()->index(true)),a=workers.submit(()->index(false));
                video=v.get(deadline-System.nanoTime(),TimeUnit.NANOSECONDS);
                audio=a.get(deadline-System.nanoTime(),TimeUnit.NANOSECONDS);
                master=CastHls.master(video,audio,codec,sound,width,height);
            }
            synchronized(this){
                if(!live())throw new IOException();
                server=new ServerSocket(0,6,local);
                base="http://"+local.getHostAddress()+":"+server.getLocalPort()+path;
                workers.execute(this::accept);
            }
            return true;
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(IOException|ExecutionException|TimeoutException|RuntimeException unavailable){}
        close();return false;
    }
    String url(){return base+(resource==null?"master.m3u8":resource.entry());}
    String mime(){return resource!=null&&resource.entry().endsWith(".mp4")?"video/mp4":CastHls.MIME;}
    boolean serves(String host){return live()&&base!=null&&peer.getHostAddress().equals(host);}
    boolean owns(String uri){
        return base!=null&&(url().equals(uri)||(resource==null||resource.separate())&&((base+"video.m3u8").equals(uri)||(base+"audio.m3u8").equals(uri)));
    }
    boolean streaming(){return lastVideo!=0&&(resource!=null&&!resource.separate()||lastAudio!=0);}
    boolean transferring(){
        long last=Math.max(lastVideo,lastAudio);
        return reading.get()>0||last!=0&&System.nanoTime()-last<TimeUnit.SECONDS.toNanos(4);
    }
    boolean failed(){return failed||!live();}
    boolean idleFor(long millis){
        long last=lastVideo;
        return reading.get()==0&&last!=0&&System.nanoTime()-last>=TimeUnit.MILLISECONDS.toNanos(millis);
    }
    private void accept(){
        try{
            while(live()){
                Socket s=server.accept();
                if(!s.getInetAddress().equals(peer)||clients.size()>=8||!live()){s.close();continue;}
                clients.add(s);
                try{workers.execute(()->serve(s));}
                catch(RejectedExecutionException stop){s.close();clients.remove(s);break;}
            }
        }catch(IOException e){if(live())failed=true;}
        finally{close();}
    }
    @Override public synchronized void close(){
        if(!closed.compareAndSet(false,true))return;
        if(server!=null)try{server.close();}catch(IOException ignored){}
        for(Socket socket:clients)try{socket.close();}catch(IOException ignored){}
        if(resource!=null)resource.close();else source.close();
        workers.shutdownNow();
    }
    record File(long size,boolean video,String mime,Write writer,boolean media) implements Closeable {
        public void close()throws IOException{writer.close();}
        File(long size,boolean video,String mime,Write writer){this(size,video,mime,writer,true);}
        static File bytes(byte[] data,String mime){
            return new File(data.length,true,mime,(off,len,out)->out.write(data,(int)off,(int)len),false);
        }
    }
    private File segment(CastHls.Segment s,boolean picture){
        return new File(s.size(),picture,picture?"video/mp4":"audio/mp4",
            (off,len,out)->source.copy(picture,s.offset()+off,(int)len,out));
    }
    private File file(String name)throws IOException{
        if(resource!=null)return resource.get(name);
        switch(name){
            case "master.m3u8":return File.bytes(master,CastHls.MIME);
            case "video.m3u8":return File.bytes(video.playlist(),CastHls.MIME);
            case "audio.m3u8":return File.bytes(audio.playlist(),CastHls.MIME);
            case "v-init.mp4":return File.bytes(video.init(),"video/mp4");
            case "a-init.mp4":return File.bytes(audio.init(),"audio/mp4");
        }
        if(!name.matches("[va][0-9]{1,5}\\.m4s"))return null;
        boolean picture=name.charAt(0)=='v';
        int n=Integer.parseInt(name.substring(1,name.length()-4));
        CastHls.Segment[] segments=(picture?video:audio).segments();
        return n<segments.length?segment(segments[n],picture):null;
    }
    private static void header(OutputStream out,String status,String fields)throws IOException{
        out.write(("HTTP/1.1 "+status+"\r\nConnection: close\r\nCache-Control: no-store\r\n"+
            fields+"\r\n").getBytes(StandardCharsets.US_ASCII));
    }
    private static String request(Socket socket)throws IOException{
        BufferedInputStream in=new BufferedInputStream(socket.getInputStream());
        StringBuilder head=new StringBuilder();
        int tail=0;
        while(head.length()<8192){
            int c=in.read();
            if(c<0)break;
            head.append((char)c);
            tail=(tail<<8)|c;
            if(tail==0x0d0a0d0a)return head.toString();
        }
        throw new IOException("Malformed request");
    }
    private void serve(Socket socket){
        File f=null;
        try(socket){
            socket.setSoTimeout(4500);
            String[] lines=request(socket).split("\r\n");
            String[] first=lines[0].split(" ");
            OutputStream out=socket.getOutputStream();
            boolean head=first.length==3&&first[0].equals("HEAD");
            if(live()&&first.length==3&&(head||first[0].equals("GET"))&&first[1].startsWith(path)){
                reading.incrementAndGet();
                try{f=file(first[1].substring(path.length()));}
                catch(IOException upstream){
                    failed=true;header(out,"502 Bad Gateway","Content-Length: 0\r\n");return;
                }finally{reading.decrementAndGet();}
            }
            if(f==null||!live()){header(out,"404 Not Found","Content-Length: 0\r\n");return;}
            long size=f.size;
            long start=0,end=size-1;
            boolean partial=false;
            for(String line:lines)if(line.regionMatches(true,0,"Range:",0,6)){
                String range=line.substring(6).trim();
                if(partial||!range.matches("bytes=(?:\\d{1,15}-\\d{0,15}|-\\d{1,15})")){
                    start=size;break;
                }
                partial=true;
                String[] p=range.substring(6).split("-",2);
                if(p[0].isEmpty())start=Math.max(0,size-Long.parseLong(p[1]));
                else{
                    start=Long.parseLong(p[0]);
                    if(!p[1].isEmpty())end=Math.min(end,Long.parseLong(p[1]));
                }
            }
            if(start>end){header(out,"416 Range Not Satisfiable","Content-Range: bytes */"+size+"\r\nContent-Length: 0\r\n");return;}
            long count=end-start+1;
            header(out,partial?"206 Partial Content":"200 OK","Content-Type: "+f.mime+
                "\r\nContent-Length: "+count+"\r\nAccept-Ranges: bytes\r\n"+
                (partial?"Content-Range: bytes "+start+"-"+end+"/"+size+"\r\n":""));
            if(head)return;
            // Playlists and initialization boxes alone do not prove that playback started.
            if(!f.media){f.writer.copy(start,count,out);return;}
            boolean picture=f.video;
            OutputStream stream=new OutputStream(){
                @Override public void write(int b)throws IOException{throw new IOException();}
                @Override public void write(byte[] data,int off,int len)throws IOException{
                    if(!live())throw new IOException();
                    out.write(data,off,len);
                    if(picture)lastVideo=System.nanoTime();else lastAudio=System.nanoTime();
                }
            };
            reading.incrementAndGet();
            try{f.writer.copy(start,count,stream);}
            finally{reading.decrementAndGet();}
        }catch(UpstreamException unavailable){failed=true;}
        catch(IOException|RuntimeException closedByTV){/* A seek can abandon in-flight reads. */}
        finally{
            if(f!=null)try{f.close();}catch(IOException ignored){}
            clients.remove(socket);
        }
    }
    static final class UpstreamException extends IOException{}
}
