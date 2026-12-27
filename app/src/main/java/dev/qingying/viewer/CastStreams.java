package dev.qingying.viewer;

import android.net.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

/** Snapshot the already authorized DASH tracks on the UI thread. No second account lookup. */
final class CastStreams {
    private static final class Pair {
        final Streams.Track video,audio;
        Pair(Streams.Track video,Streams.Track audio){this.video=video;this.audio=audio;}
    }
    private final PlaybackRoutes videoRoutes=new PlaybackRoutes(),audioRoutes=new PlaybackRoutes();
    private static Pair tracks(NativePlayer p,Streams data,Streams.Track v){
        int audio=p.audio;
        if(data!=p.media&&data!=null&&p.media!=null&&p.audio>=0&&p.audio<p.media.audios.size()){
            int id=p.media.audios.get(p.audio).id;
            audio=-1;
            for(int n=0;n<data.audios.size();n++)if(data.audios.get(n).id==id){audio=n;break;}
        }
        if(data==null||p.local||data.local||data.live!=p.live||p.identity!=Session.active)return null;
        if(data.protectedPlayback&&(p.identity==null||p.item().episodeId<=0||data.live||data.progressive))return null;
        if(v==null||v.noRelay||v.urls.isEmpty())return null;
        if(p.live)return p.media!=null&&p.media.roomId==data.roomId&&"hls".equals(v.codec)?new Pair(v,null):null;
        if("mux".equals(v.codec))return data.protectedPlayback?null:new Pair(v,null);
        if(!CastHls.videoCodec(v.codec))return null;
        Streams.Track a=audioTrack(data,audio);
        return a==null?null:new Pair(v,a);
    }
    private static boolean usableAudio(Streams.Track track){
        return !track.noRelay&&!track.urls.isEmpty()&&track.codec.matches("mp4a[.0-9]{0,16}");
    }
    static Streams.Track audioTrack(Streams media,int preferred){
        if(preferred>=0&&preferred<media.audios.size()&&usableAudio(media.audios.get(preferred)))return media.audios.get(preferred);
        for(Streams.Track track:media.audios)if(usableAudio(track))return track;
        return null;
    }
    static SortedMap<Integer,String> qualityOptions(Streams media,List<Choice> planned,int current,boolean relaying){
        // The active route can differ from the first candidate after a receiver fallback.
        SortedMap<Integer,Boolean> routes=new TreeMap<>(Collections.reverseOrder());
        for(Choice choice:planned)routes.merge(choice.qn(),!choice.direct(),(a,b)->a&&b);
        // A receiver that refused direct playback is already on its working fallback.
        routes.put(current,relaying);
        if(media.live){
            for(int id:media.castTiers())routes.putIfAbsent(id,true);
            for(int id:media.advertised)routes.putIfAbsent(id,true);
        }else if(media.progressive&&!media.protectedPlayback){
            for(int id:media.advertised)if(!media.videos.containsKey(id))routes.putIfAbsent(id,true);
        }
        SortedMap<Integer,String> titles=new TreeMap<>(Collections.reverseOrder());
        routes.forEach((id,forward)->titles.put(id,media.label(id,false)+(forward?"  转发":"")));
        return titles;
    }
    record Choice(int qn,String key,String family,int rank,java.util.function.Supplier<CastRelay> factory){
        boolean direct(){return factory==null;}
    }
    static final String DIRECT="direct";
    static Choice direct(CastSource source){
        return new Choice(source.qn,DIRECT,source.codec,4,null);
    }
    static int rank(boolean live,Streams.Track track,boolean announced){
        return (announced?2:0)+(live&&"ts".equals(track.container)?1:0);
    }
    static void sort(List<Choice> entries,String preferred){
        // Never trade a higher tier for direct playback. At the same tier try direct
        // before relaying, even if the TV API didn't identify the MP4 codec.
        entries.sort(Comparator.comparingInt(Choice::qn)
            .thenComparing(Choice::direct)
            .thenComparingInt(c->Streams.Track.preference(c.family()))
            .thenComparingInt(c->c.key().equals(preferred)?5:c.rank()).reversed());
    }
    // A room can supply URLs for original and 2M but only advertise 4M. Fetch the
    // missing tier after the original fails, before attempting the existing 2M URL.
    static int nextLiveLookup(Streams data,int ceiling){
        if(!data.live)return -1;
        Set<Integer> actual=data.castTiers();
        for(int id:data.advertised)if(id>0&&id<ceiling&&!actual.contains(id))return id;
        return -1;
    }
    static Set<Integer> readyTiers(Streams data,int ceiling){
        Set<Integer> tiers=data.castTiers();
        int pending=nextLiveLookup(data,ceiling);
        tiers.removeIf(id->id>ceiling||id<pending);
        return tiers;
    }
    static String fileKey(int id){return id+"/file";}
    // One lazy lookup per negotiation. A lower result stays at its actual tier, behind
    // the normal candidates for that tier. Opening the quality menu makes no request.
    static final class CompatibleFile {
        private boolean tried;
        private Streams.Track file;
        Streams.Track at(int id,int duration,Bili.Job<Streams> request){
            if(!tried){
                tried=true;
                try{
                    Streams media=request.run();
                    if(!media.progressive||media.protectedPlayback||media.videos.size()!=1
                        ||media.duration<=0||PlaybackPolicy.truncated(duration*1000L,media.duration*1000L))return null;
                    Streams.Track candidate=media.videos.firstEntry().getValue();
                    if(candidate.id<=id&&"mux".equals(candidate.codec)&&!candidate.noRelay&&!candidate.urls.isEmpty())
                        file=candidate;
                }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
                catch(Exception unavailable){return null;}
            }
            return file!=null&&file.id==id?file:null;
        }
    }
    List<Choice> plan(NativePlayer p,Renderer tv,Streams data,CastSource source,int ceiling,Set<String> rejected,String preferred){
        List<Choice> list=new ArrayList<>();
        if(source.direct()&&source.qn<=ceiling&&!rejected.contains(DIRECT))
            list.add(direct(source));
        Session owner=p.identity;
        boolean tryFile=!data.live&&!data.local&&!data.progressive&&!data.protectedPlayback&&source.duration>0;
        CompatibleFile compatible=new CompatibleFile();
        Clip input=tryFile?Clip.decode(p.item().encode()):null;
        for(int id:readyTiers(data,ceiling)){
            boolean dash=false;
            for(Streams.Track track:data.choices(id)){
                if(!track.noRelay&&CastHls.videoCodec(track.codec))dash=true;
                if(rejected.contains(track.variant()))continue;
                Pair pair=tracks(p,data,track);
                if(pair==null||pair.audio!=null&&source.duration<=0)continue;
                int first=p.selected==id&&data==p.media&&track==data.videos.get(id)?p.mirror:0;
                int audioFirst=data==p.media?p.mirror:0;
                list.add(new Choice(id,track.variant(),track.family(),rank(data.live,track,tv.advertises(track.family())),
                    ()->create(p,tv,pair,source.duration,data.live,owner,first,audioFirst)));
            }
            if(tryFile&&dash&&!rejected.contains(fileKey(id))){
                list.add(new Choice(id,fileKey(id),"",-1,()->{
                    if(owner!=Session.active)return null;
                    Streams.Track file=compatible.at(id,source.duration,()->Bili.castFile(owner,input,id));
                    return file==null?null:create(p,tv,new Pair(file,null),source.duration,false,owner,0,0);
                }));
            }
        }
        sort(list,preferred);
        return list;
    }
    private static List<String> routes(Streams.Track t,int from,PlaybackRoutes retired){
        List<String> urls=new ArrayList<>(t.urls.subList(Math.max(0,Math.min(from,t.urls.size()-1)),t.urls.size()));
        synchronized(retired){retired.preferRemaining(urls);}
        return urls.subList(0,PlaybackStall.routes(urls.size(),0));
    }
    private CastRelay create(NativePlayer p,Renderer tv,Pair pair,int duration,boolean live,
                             Session session,int first,int audioFirst){
        if(session!=Session.active)return null;
        try{
            ConnectivityManager manager=p.a.getSystemService(ConnectivityManager.class);
            Network wifi=manager.getActiveNetwork();
            if(wifi==null||!CastSearch.accepts(manager.getNetworkCapabilities(wifi)))return null;
            LinkProperties props=manager.getLinkProperties(wifi);
            if(props==null)return null;
            InetAddress peer=InetAddress.getByName(tv.host);
            for(LinkAddress link:props.getLinkAddresses()){
                InetAddress local=link.getAddress();
                if(!Renderer.localPeer(local,link.getPrefixLength(),peer))continue;
                OkHttpClient client=p.castTransport().newBuilder().socketFactory(wifi.getSocketFactory())
                    .dns(host->CastLive.upstreamAddresses(wifi.getAllByName(host)))
                    .followRedirects(false).addInterceptor(CastUpstream::redirects)
                    .retryOnConnectionFailure(false).cookieJar(CookieJar.NO_COOKIES)
                    .connectTimeout(4,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).build();
                Headers headers=Headers.of(NativePlayer.streamHeaders(live,pair.audio!=null));
                List<String> urls=routes(pair.video,first,videoRoutes);
                if(live)return new CastRelay(local,peer,new CastLive(urls,client,headers,videoRoutes,
                    pair.video.width,pair.video.height),()->session==Session.active);
                CastUpstream source=new CastUpstream(client,headers,urls,
                    pair.audio==null?Collections.emptyList():routes(pair.audio,audioFirst,audioRoutes),videoRoutes,audioRoutes,
                    (url,offset)->new PlaybackProbe(client,headers,0,false,url,offset,null,0));
                if(pair.audio==null)return new CastRelay(local,peer,source.mp4(),()->session==Session.active);
                return new CastRelay(local,peer,source,()->session==Session.active,
                    pair.video.codec,pair.audio.codec,pair.video.width,pair.video.height,duration);
            }
        }catch(RuntimeException|UnknownHostException unavailable){}
        return null;
    }

}
