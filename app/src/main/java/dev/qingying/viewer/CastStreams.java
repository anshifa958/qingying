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
        if(audio<0||audio>=data.audios.size())return null;
        Streams.Track a=data.audios.get(audio);
        if(a.noRelay||a.urls.isEmpty()||!a.codec.startsWith("mp4a")||!CastHls.videoCodec(v.codec))return null;
        return new Pair(v,a);
    }
    static List<Integer> choices(NativePlayer player,Streams media,int direct){
        Set<Integer> result=new TreeSet<>(Collections.reverseOrder());
        if(direct>0)result.add(direct);
        if(media!=null)for(int id:media.castTiers())for(Streams.Track track:media.choices(id))
            if(tracks(player,media,track)!=null){result.add(id);break;}
        return new ArrayList<>(result);
    }
    record Choice(int qn,String key,int rank,java.util.function.Supplier<CastRelay> factory){
        boolean direct(){return factory==null;}
    }
    static final String DIRECT="direct";
    static int rank(boolean live,Streams.Track track,boolean announced){
        // The codec is a tie-breaker within a tier. TS is the widely supported HLS container.
        return (announced?100:0)+track.preference()*10+(live&&"ts".equals(track.container)?1:0);
    }
    static void sort(List<Choice> entries,String preferred){
        entries.sort(Comparator.comparingInt(Choice::qn)
            .thenComparingInt(c->c.key().equals(preferred)?1000:c.rank()).reversed());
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
    List<Choice> plan(NativePlayer p,Renderer tv,Streams data,CastSource source,int ceiling,Set<String> rejected,String preferred){
        List<Choice> list=new ArrayList<>();
        if(source.direct()&&source.qn<=ceiling&&!rejected.contains(DIRECT))
            list.add(new Choice(source.qn,DIRECT,200,null));
        for(int id:readyTiers(data,ceiling)){
            for(Streams.Track track:data.choices(id)){
                if(rejected.contains(track.variant()))continue;
                Pair pair=tracks(p,data,track);
                if(pair==null||pair.audio!=null&&source.duration<=0)continue;
                Session owner=p.identity;
                int first=p.selected==id&&data==p.media&&track==data.videos.get(id)?p.mirror:0;
                int audioFirst=data==p.media?p.mirror:0;
                list.add(new Choice(id,track.variant(),rank(data.live,track,tv.advertises(track.family())),
                    ()->create(p,tv,pair,source.duration,data.live,owner,first,audioFirst)));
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
                    .dns(host->Arrays.asList(wifi.getAllByName(host))).followRedirects(false)
                    .retryOnConnectionFailure(false).cookieJar(CookieJar.NO_COOKIES)
                    .connectTimeout(4,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).build();
                String origin=live?"https://live.bilibili.com":PlaybackPolicy.WEB_ORIGIN;
                Headers headers=new Headers.Builder().add("Referer",pair.audio==null?origin+"/":origin)
                    .add("Origin",origin)
                    .add("User-Agent",pair.audio==null?Bili.UA:PlaybackPolicy.WEB_PLAYER+" QingYing/"+BuildConfig.VERSION_NAME).build();
                List<String> urls=routes(pair.video,first,videoRoutes);
                if(live)return new CastRelay(local,peer,new CastLive(urls,client,headers),()->session==Session.active);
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
