package dev.qingying.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import okhttp3.*;

/** A rolling, unencrypted HLS media playlist for one authorized live room and quality.
 * Never expose CDN URLs to the LAN, or accept a URL supplied by a receiver. */
final class CastLive implements CastRelay.Resource {
    private static final int MAX_PLAYLIST=256*1024,MAX_SEGMENT=12*1024*1024;
    private static final Pattern MAP=Pattern.compile("#EXT-X-MAP:URI=\"([^\"]+)\"");
    private static final Pattern TAG=Pattern.compile("#EXT(?:INF|-X-(?:VERSION|TARGETDURATION|MEDIA-SEQUENCE|DISCONTINUITY-SEQUENCE|PROGRAM-DATE-TIME)):[^\\r\\n]*");
    interface Fetch {
        byte[] get(HttpUrl url,int limit)throws IOException;
        default void close(){}
    }
    private static final class Network implements Fetch {
        private final Call.Factory client;
        private final Headers headers;
        private volatile boolean closed;
        private final Set<Call> calls=ConcurrentHashMap.newKeySet();
        Network(Call.Factory client,Headers headers){this.client=client;this.headers=headers;}
        public byte[] get(HttpUrl url,int limit)throws IOException{
            Call call=client.newCall(new Request.Builder().url(url).headers(headers)
                .header("Accept-Encoding","identity").build());
            calls.add(call);
            try{
                if(closed)throw new IOException();
                call.timeout().timeout(limit==MAX_PLAYLIST?4:15,TimeUnit.SECONDS);
                try(Response response=call.execute()){
                    ResponseBody body=response.body();
                    if(response.code()!=200||body==null||body.contentLength()>limit||
                        body.source().request(limit+1L))throw new IOException("Invalid live response");
                    byte[] bytes=body.bytes();
                    if(bytes.length==0)throw new IOException("Empty live response");
                    return bytes;
                }
            }finally{calls.remove(call);}
        }
        public void close(){closed=true;for(Call call:calls)call.cancel();}
    }
    private record Part(HttpUrl url,String mime){}
    private final Fetch fetch;
    private final List<String> urls;
    private final LinkedHashMap<String,Part> parts=new LinkedHashMap<>();
    private long serial;
    private int route;
    private volatile boolean closed;
    private byte[] initial;
    private long preparedAt;
    CastLive(List<String> urls,Call.Factory client,Headers headers){this(urls,new Network(client,headers));}
    CastLive(List<String> urls,Fetch fetch){this.urls=new ArrayList<>(urls);this.fetch=fetch;}
    public String entry(){return "live.m3u8";}
    public synchronized void prepare()throws IOException{
        initial=playlist();preparedAt=System.nanoTime();
    }
    private static HttpUrl resolve(HttpUrl origin,String name)throws IOException{
        HttpUrl url=origin==null?HttpUrl.parse(name):origin.resolve(name);
        if(url==null||!PlaybackPolicy.trustedMedia(url.toString(),false))throw new IOException("Untrusted live resource");
        return url;
    }
    private String register(HttpUrl url,boolean init,boolean fragmented,Map<String,Part> next){
        boolean mp4=init||fragmented||url.encodedPath().matches("(?i).*\\.(m4s|mp4|m4v|cmfv)$");
        Part p=new Part(url,mp4?"video/mp4":"video/mp2t");
        String name=null;
        for(Map.Entry<String,Part> e:parts.entrySet())if(p.equals(e.getValue())){name=e.getKey();break;}
        if(name==null)name="l"+(++serial)+(init?".mp4":mp4?".m4s":".ts");
        next.put(name,p);
        return name;
    }
    private byte[] playlist()throws IOException{
        while(route<urls.size()&&!closed){
            try{return parse(resolve(null,urls.get(route)),0);}
            catch(IOException error){if(route+1==urls.size())throw error;route++;}
        }
        throw new IOException("Live playlist unavailable");
    }
    private byte[] parse(HttpUrl url,int depth)throws IOException{
        String raw=new String(fetch.get(url,MAX_PLAYLIST),StandardCharsets.UTF_8).trim();
        String[] lines=raw.split("\\r?\\n");
        if(lines.length<3||!"#EXTM3U".equals(lines[0]))throw new IOException("Not HLS");
        StringBuilder result=new StringBuilder("#EXTM3U\n");
        Map<String,Part> next=new LinkedHashMap<>();
        boolean variant=false,pending=false,fragmented=false;
        int count=0;
        for(String line:lines){
            line=line.trim();
            if(line.isEmpty())continue;
            if(line.startsWith("#EXT-X-STREAM-INF:")){
                if(depth>0||line.contains("AUDIO="))throw new IOException("Unsupported variant");
                variant=true;continue;
            }
            if(line.startsWith("#EXT-X-KEY:")||line.startsWith("#EXT-X-SESSION-KEY:")){
                if(!line.equals("#EXT-X-KEY:METHOD=NONE"))throw new IOException("Protected live stream");
                continue;
            }
            if(line.startsWith("#EXT-X-BYTERANGE:"))throw new IOException("Unsupported live range");
            if(line.startsWith("#EXT-X-MAP:")){
                Matcher m=MAP.matcher(line);
                if(!m.matches())throw new IOException("Unsupported init");
                fragmented=true;
                result.append("#EXT-X-MAP:URI=\"").append(register(resolve(url,m.group(1)),true,true,next)).append("\"\n");
            }else if(line.startsWith("#EXTINF:")){
                String duration=line.substring(8).split(",",2)[0];
                if(!duration.matches("[0-9]{1,4}(?:\\.[0-9]{1,12})?"))throw new IOException("Bad segment duration");
                result.append("#EXTINF:").append(duration).append(",\n");pending=true;
            }else if(line.startsWith("#")){
                if((TAG.matcher(line).matches()&&!line.contains("://")&&!line.contains("URI="))
                    ||line.equals("#EXT-X-DISCONTINUITY")||line.equals("#EXT-X-INDEPENDENT-SEGMENTS")
                    ||line.equals("#EXT-X-ENDLIST"))result.append(line).append('\n');
            }else{
                if(variant)return parse(resolve(url,line),depth+1);
                if(!pending||++count>96)throw new IOException("Invalid media playlist");
                String name=register(resolve(url,line),false,fragmented,next);
                result.append(name).append('\n');pending=false;
            }
        }
        if(count==0||pending||next.size()>112)throw new IOException("Empty media playlist");
        // Retain a short window for requests from the previous playlist.
        for(Map.Entry<String,Part> e:next.entrySet()){parts.remove(e.getKey());parts.put(e.getKey(),e.getValue());}
        while(parts.size()>192)parts.remove(parts.keySet().iterator().next());
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }
    public CastRelay.File get(String name)throws IOException{
        Part part;
        synchronized(this){
            if(closed)throw new IOException();
            if(entry().equals(name)){
                byte[] data=initial;initial=null;
                if(data==null||System.nanoTime()-preparedAt>TimeUnit.SECONDS.toNanos(2))data=playlist();
                return CastRelay.File.bytes(data,CastHls.MIME);
            }
            part=parts.get(name);
        }
        if(part==null)return null;
        byte[] data=fetch.get(part.url,MAX_SEGMENT);
        if(data.length<8||data[0]=='<'||data[0]=='{')throw new IOException("Invalid media");
        return CastRelay.File.bytes(data,part.mime);
    }
    public void close(){closed=true;fetch.close();}
}
