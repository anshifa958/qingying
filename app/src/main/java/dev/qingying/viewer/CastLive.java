package dev.qingying.viewer;

import java.io.*;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import okhttp3.*;
import dev.qingying.viewer.CastLiveTransfer.Slice;

/** A rolling, unencrypted HLS media playlist for one authorized live room and quality.
 * Never expose CDN URLs to the LAN, or accept a URL supplied by a receiver. */
final class CastLive implements CastRelay.Resource {
    private static final Pattern ATTR=Pattern.compile("(?:^|,)\\s*([A-Z0-9-]+)=(?:\"([^\"]*)\"|([^,]*))");
    private static final Pattern RANGE=Pattern.compile("([0-9]+)(?:@([0-9]+))?");
    private static final Pattern TAG=Pattern.compile("#EXT(?:INF|-X-(?:VERSION|TARGETDURATION|MEDIA-SEQUENCE|DISCONTINUITY-SEQUENCE|PROGRAM-DATE-TIME)):[^\\r\\n]*");
    // Match across rolling windows by media identity, never by list position or a host substitution.
    private record Key(long sequence,long discontinuity,String name,String duration,String map,
                       boolean init,boolean mp4,boolean audio,Slice range){}
    private record Part(int route,HttpUrl url,Key key){}
    private static final class Playlist {
        Playlist audio;
        long bandwidth;
        final List<String> lines=new ArrayList<>();
        final Map<Integer,Part> objects=new LinkedHashMap<>();
        void add(Part part){
            objects.put(lines.size(),part);
            lines.add(""); // LAN name is allocated only when this manifest is published.
        }
        Part match(Key key)throws IOException{
            if(key.audio&&audio!=null)return audio.match(key);
            Part found=null;
            for(Part part:objects.values())if(part.key.equals(key)){
                if(found!=null&&!found.url.equals(part.url))throw new IOException("Ambiguous live object");
                found=part;
            }
            if(found==null)throw new IOException("Live object outside alternative window");
            return found;
        }
    }
    private final CastLiveTransfer fetch;
    private final List<String> urls;
    private final PlaybackRoutes retired;
    private final long maxPixels;
    private final Object playlists=new Object();
    private final LinkedHashMap<String,Part> parts=new LinkedHashMap<>();
    private long serial;
    private volatile int route;
    private Playlist latest;
    private volatile boolean closed;
    private byte[] initial;
    private byte[] picture,sound;
    private long splitAt;
    private volatile boolean split;
    public boolean separate(){return split;}
    private long preparedAt;
    CastLive(List<String> urls,Call.Factory client,Headers headers,PlaybackRoutes retired){
        this(urls,client,headers,retired,0,0);
    }
    CastLive(List<String> urls,Call.Factory client,Headers headers,PlaybackRoutes retired,int width,int height){
        maxPixels=width>0&&height>0?(long)width*height:0;
        this.urls=new ArrayList<>(urls);this.retired=retired;
        synchronized(retired){this.urls.removeIf(url->!retired.allows(url));}
        fetch=new CastLiveTransfer(client,headers);
    }
    public String entry(){return "live.m3u8";}
    public void prepare()throws IOException{
        synchronized(playlists){initial=playlist();preparedAt=System.nanoTime();}
    }
    // Resolve once on the chosen Wi-Fi network. Only return routable destinations to OkHttp.
    static List<InetAddress> upstreamAddresses(InetAddress[] resolved)throws UnknownHostException{
        List<InetAddress> usable=new ArrayList<>();
        for(InetAddress ip:resolved){
            if(ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isSiteLocalAddress()
                ||ip.isLinkLocalAddress()||ip.isMulticastAddress())continue;
            byte[] bytes=ip.getAddress();
            int first=bytes[0]&255,second=bytes[1]&255;
            if(bytes.length==4?(first==0||first>=224||first==100&&second>=64&&second<=127)
                :(first&0xfe)==0xfc)continue;
            usable.add(ip);
        }
        if(usable.isEmpty())throw new UnknownHostException("No public live upstream");
        return usable;
    }
    private static HttpUrl resolve(HttpUrl origin,String name)throws IOException{
        HttpUrl url=origin==null?HttpUrl.parse(name):origin.resolve(name);
        if(url==null)throw new IOException("Untrusted live resource");
        // The account API supplies the entry. Its HLS manifest can name a different CDN
        // for the variant, init or media. Require explicit HTTPS for a new external host.
        boolean reference=origin!=null&&(origin.host().equals(url.host())||name.regionMatches(true,0,"https://",0,8));
        boolean allowed=reference?PlaybackPolicy.mediaReference(url.toString()):PlaybackPolicy.trustedMedia(url.toString(),false);
        if(!allowed)throw new IOException("Untrusted live resource");
        return url;
    }
    private static String name(HttpUrl url,long sequence){
        String path=url.encodedPath();
        return sequence<0?path:path.substring(path.lastIndexOf('/')+1);
    }
    private static long number(String line)throws IOException{
        String n=line.substring(line.indexOf(':')+1);
        if(!n.matches("[0-9]{1,18}"))throw new IOException("Invalid live sequence");
        return Long.parseLong(n);
    }
    private static Map<String,String> attributes(String line){
        Matcher m=ATTR.matcher(line.substring(line.indexOf(':')+1));
        Map<String,String> result=new HashMap<>();
        while(m.find())result.put(m.group(1),m.group(2)!=null?m.group(2):m.group(3).trim());
        return result;
    }
    private static Slice slice(String description,long implicit)throws IOException{
        if(description==null)return null;
        Matcher m=RANGE.matcher(description);
        if(!m.matches())throw new IOException("Invalid live range");
        try{
            long size=Long.parseLong(m.group(1));
            long start=m.group(2)==null?implicit:Long.parseLong(m.group(2));
            if(start<0||size<=0||start>Long.MAX_VALUE-size)throw new IOException("Invalid live range");
            return new Slice(start,size);
        }catch(NumberFormatException e){throw new IOException("Invalid live range",e);}
    }
    private record Variant(String uri,String audio,long pixels,int codec,long bandwidth){}
    private static Variant variant(String uri,Map<String,String> attrs){
        String size=attrs.getOrDefault("RESOLUTION",""),rate=attrs.getOrDefault("BANDWIDTH","");
        long pixels=0;
        if(size.matches("[0-9]{1,5}x[0-9]{1,5}")){
            String[] wh=size.split("x");pixels=Long.parseLong(wh[0])*Long.parseLong(wh[1]);
        }
        String codecs=attrs.getOrDefault("CODECS","").toLowerCase(Locale.ROOT);
        int rank=codecs.contains("av01")?3:codecs.contains("hvc1")||codecs.contains("hev1")?2:codecs.contains("avc")?1:0;
        return new Variant(uri,attrs.get("AUDIO"),pixels,rank,rate.matches("[0-9]{1,12}")?Long.parseLong(rate):1_000_000L);
    }
    private Playlist master(int index,CastLiveTransfer.Loader loader,HttpUrl url,int depth,boolean audio,String[] lines)throws IOException{
        if(depth>=3)throw new IOException("Too many HLS levels");
        Map<String,Map<String,String>> groups=new HashMap<>();
        Map<String,String> pending=null;
        List<Variant> variants=new ArrayList<>();
        for(String item:lines){
            String line=item.trim();
            if(line.startsWith("#EXT-X-MEDIA:")){
                Map<String,String> attrs=attributes(line);
                if(!"AUDIO".equals(attrs.get("TYPE")))continue;
                String group=attrs.get("GROUP-ID");
                if(group!=null&&(!groups.containsKey(group)||"YES".equals(attrs.get("DEFAULT"))))groups.put(group,attrs);
            }else if(line.startsWith("#EXT-X-STREAM-INF:"))pending=attributes(line);
            else if(!line.isEmpty()&&!line.startsWith("#")&&pending!=null){
                variants.add(variant(line,pending));pending=null;
            }
        }
        variants.sort(Comparator.comparingLong(Variant::pixels).thenComparingInt(Variant::codec)
            .thenComparingLong(Variant::bandwidth).reversed());
        int tried=0;
        for(Variant v:variants){
            if(!audio&&maxPixels>0&&v.pixels>maxPixels)continue;
            if(++tried>6)break;
            if(Thread.currentThread().isInterrupted()||closed)throw new InterruptedIOException();
            try{
                Playlist result=parse(index,loader,resolve(url,v.uri),depth+1,audio);
                if(v.audio!=null){
                    Map<String,String> group=groups.get(v.audio);
                    if(group==null||audio)continue;
                    if(group.containsKey("URI")){
                        result.audio=parse(index,loader,resolve(url,group.get("URI")),depth+1,true);
                        result.bandwidth=v.bandwidth;
                    }
                }
                return result;
            }catch(IOException unavailable){
                if(variants.size()==1)throw unavailable;
            }
        }
        throw new IOException("No usable HLS variant");
    }
    private Playlist parse(int index,CastLiveTransfer.Loader loader,HttpUrl url,int depth,boolean audio)throws IOException{
        CastLiveTransfer.Document document=loader.playlist(url);
        url=document.base();
        String raw=new String(document.bytes(),StandardCharsets.UTF_8).trim();
        if(raw.startsWith("\ufeff"))raw=raw.substring(1);
        String[] lines=raw.split("\\r?\\n");
        if(lines.length<3||!"#EXTM3U".equals(lines[0]))throw new IOException("Not HLS");
        boolean master=false;
        for(String item:lines){
            String line=item.trim();
            if((line.startsWith("#EXT-X-KEY:")||line.startsWith("#EXT-X-SESSION-KEY:"))
                    &&!line.equals("#EXT-X-KEY:METHOD=NONE"))throw new IOException("Protected live stream");
            if(line.startsWith("#EXT-X-STREAM-INF:"))master=true;
        }
        if(master)return master(index,loader,url,depth,audio,lines);
        Playlist list=new Playlist();
        list.lines.add("#EXTM3U");
        String duration=null,map="",range=null;
        HttpUrl previous=null;
        long nextStart=-1;
        long sequence=-1,discontinuity=0;
        int count=0;
        for(String line:lines){
            line=line.trim();
            if(line.isEmpty())continue;
            if(line.startsWith("#EXT-X-BYTERANGE:")){
                if(duration==null||range!=null)throw new IOException("Misplaced live range");
                range=line.substring(line.indexOf(':')+1).trim();
                continue;
            }
            if(line.startsWith("#EXT-X-MAP:")){
                Map<String,String> attrs=attributes(line);
                String uri=attrs.get("URI");
                if(uri==null||uri.isEmpty())throw new IOException("Missing init");
                HttpUrl init=resolve(url,uri);
                Slice bytes=slice(attrs.get("BYTERANGE"),0);
                map=init.encodedPath()+(bytes==null?"":"@"+bytes.start()+":"+bytes.size());
                list.add(new Part(index,init,new Key(-1,discontinuity,map,"",map,true,true,audio,bytes)));
            }else if(line.startsWith("#EXTINF:")){
                if(duration!=null)throw new IOException("Missing live segment");
                duration=line.substring(8).split(",",2)[0];
                if(!duration.matches("[0-9]{1,4}(?:\\.[0-9]{1,12})?"))throw new IOException("Bad segment duration");
                list.lines.add("#EXTINF:"+duration+",");
            }else if(line.startsWith("#")){
                if(line.startsWith("#EXT-X-MEDIA-SEQUENCE:"))sequence=number(line);
                if(line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:"))discontinuity=number(line);
                if(line.equals("#EXT-X-DISCONTINUITY"))discontinuity++;
                if((TAG.matcher(line).matches()&&!line.contains("://")&&!line.contains("URI="))
                    ||line.equals("#EXT-X-DISCONTINUITY")||line.equals("#EXT-X-INDEPENDENT-SEGMENTS")
                    ||line.equals("#EXT-X-ENDLIST"))list.lines.add(line);
            }else{
                if(duration==null)throw new IOException("Invalid media playlist");
                count++;
                HttpUrl segment=resolve(url,line);
                Slice bytes=slice(range,segment.equals(previous)?nextStart:-1);
                previous=segment;nextStart=bytes==null?-1:bytes.start()+bytes.size();range=null;
                boolean mp4=!map.isEmpty()||segment.encodedPath().matches("(?i).*\\.(m4s|mp4|m4v|m4a|cmfv|cmfa)$");
                list.add(new Part(index,segment,new Key(sequence,discontinuity,name(segment,sequence),duration,map,false,mp4,audio,bytes)));
                if(sequence>=0)sequence++;
                duration=null;
            }
        }
        if(count==0||duration!=null)throw new IOException("Empty media playlist");
        return list;
    }
    private String register(Part part){
        return "l"+(++serial)+(part.key.init?".mp4":part.key.mp4?".m4s":
            part.key.audio&&part.key.name.endsWith(".aac")?".aac":".ts");
    }
    private byte[] publish(Playlist list){
        Map<Object,String> names=new HashMap<>();
        parts.forEach((name,p)->names.put(p.key.sequence>=0?p.key:p,name));
        for(Map.Entry<Integer,Part> e:list.objects.entrySet()){
            Part p=e.getValue();
            String name=names.computeIfAbsent(p.key.sequence>=0?p.key:p,k->register(p));
            parts.remove(name);parts.put(name,p);
            list.lines.set(e.getKey(),p.key.init?"#EXT-X-MAP:URI=\""+name+"\"":name);
        }
        return (String.join("\n",list.lines)+"\n").getBytes(StandardCharsets.UTF_8);
    }
    private void trimParts(Playlist list){
        long active=list.objects.size()+(list.audio==null?0L:list.audio.objects.size());
        Iterator<String> old=parts.keySet().iterator();
        while(parts.size()>Math.max(2560L,active*2)){old.next();old.remove();}
    }
    // A probe only builds a private snapshot. Commit after the playlist or the requested
    // segment has actually succeeded. A late concurrent request cannot demote the winner.
    private synchronized void commit(int index,Playlist list){
        if(closed||index<route)return;
        if(index>route){
            synchronized(retired){
                for(int i=route;i<index;i++)retired.leave(urls.get(i),urls.get(index));
            }
            route=index;
        }
        if(list!=null)latest=list;
    }
    private Playlist load(int index,CastLiveTransfer.Loader loader)throws IOException{
        return parse(index,loader,resolve(null,urls.get(index)),0,false);
    }
    private byte[] playlist()throws IOException{
        Map<Integer,Playlist> candidates=new ConcurrentHashMap<>();
        int index=route;
        while(index<urls.size()&&!closed){
            CastLiveTransfer.Attempt attempt=fetch.new Attempt(index,urls.size(),(i,loader)->{
                candidates.put(i,load(i,loader));return null;
            });
            try{
                Playlist list=candidates.get(index);
                if(list==null)list=load(index,attempt);
                synchronized(this){
                    if(index<route){index=route;continue;}
                    commit(index,list);
                    if(list.audio==null){
                        if(split)throw new IOException("Missing HLS audio");
                        byte[] data=publish(list);trimParts(list);return data;
                    }
                    picture=publish(list);sound=publish(list.audio);trimParts(list);splitAt=System.nanoTime();split=true;
                    return ("#EXTM3U\n#EXT-X-VERSION:7\n"+
                        "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Audio\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n"+
                        "#EXT-X-STREAM-INF:BANDWIDTH="+list.bandwidth+",AUDIO=\"a\"\nvideo.m3u8\n").getBytes(StandardCharsets.UTF_8);
                }
            }catch(IOException error){
                if(Thread.currentThread().isInterrupted())throw error;
                index=Math.max(route,attempt.next);
            }
        }
        throw new IOException("Live playlist unavailable");
    }
    private void segment(Part requested,CastLiveTransfer.Partial bytes)throws IOException{
        Map<Integer,Playlist> candidates=new ConcurrentHashMap<>();
        int index;
        synchronized(this){
            index=route;
            if(index!=requested.route&&latest!=null)candidates.put(index,latest);
        }
        while(index<urls.size()&&!closed){
            CastLiveTransfer.Attempt attempt=fetch.new Attempt(index,urls.size(),(i,loader)->{
                Playlist list=load(i,loader);
                Part match=list.match(requested.key);
                candidates.put(i,list);
                return match.url;
            });
            try{
                Part part=requested;
                Playlist list=candidates.get(index);
                if(index!=requested.route){
                    if(list==null)list=load(index,attempt);
                    part=list.match(requested.key);
                }
                attempt.segment(part.url,bytes,part.key.range);
                if(index>route)commit(index,list);
                return;
            }catch(IOException error){
                if(Thread.currentThread().isInterrupted())throw error;
                index=Math.max(route,attempt.next);
            }
        }
        throw new IOException("Live segment unavailable");
    }
    public CastRelay.File get(String name)throws IOException{
        if(closed)throw new IOException();
        if(split&&("video.m3u8".equals(name)||"audio.m3u8".equals(name))){
            synchronized(playlists){
                if(System.nanoTime()-splitAt>=TimeUnit.MILLISECONDS.toNanos(450))playlist();
                return CastRelay.File.bytes("video.m3u8".equals(name)?picture:sound,CastHls.MIME);
            }
        }
        if(entry().equals(name)){
            synchronized(playlists){
                byte[] data=initial;initial=null;
                if(data==null||System.nanoTime()-preparedAt>TimeUnit.SECONDS.toNanos(2))data=playlist();
                return CastRelay.File.bytes(data,CastHls.MIME);
            }
        }
        Part part;
        synchronized(this){part=parts.get(name);}
        if(part==null)return null;
        CastLiveTransfer.Partial data=new CastLiveTransfer.Partial();
        try{segment(part,data);}
        catch(IOException|RuntimeException failure){data.close();throw failure;}
        boolean audio=part.key.audio;
        String mime=part.key.mp4?(audio?"audio/mp4":"video/mp4"):(name.endsWith(".aac")?"audio/aac":"video/mp2t");
        return new CastRelay.File(data.size,!audio,mime,data,!part.key.init);
    }
    public void close(){closed=true;fetch.close();}
}
