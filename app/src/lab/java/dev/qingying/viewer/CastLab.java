package dev.qingying.viewer;

import org.json.*;

/** Synthetic TV and MP4 replies. No network or account access. */
final class CastLab {
    private static final String VIDEO="https://fixture.bilivideo.com/demo.mp4?x=a%2Bb&y=%3D";
    private static final String EPISODE="https://upos-test.solseed.cn/demo.mp4?x=1%2F2&y=3";
    private final Lab lab;
    CastLab(Lab lab){this.lab=lab;}

    // Can run these Android JSON and XML checks without installing the lab or opening an Activity.
    public static void main(String[] args)throws Exception{
        if(android.os.Looper.getMainLooper()==null)android.os.Looper.prepareMainLooper();
        Lab lab=new Lab();
        new PlaybackLab(lab).manifests();
        new CastLab(lab).codecOrder();
        new CastLab(lab).qualityMenu();
        HistoryLab.liveHistory(lab);
        HistoryLab.deletion(lab);
        new CastLab(lab).verify();
        new CastControlLab(lab).verify();
        System.out.println("PASS "+lab.assertions+" Android playback, TV routing and controller checks");
    }

    private static Clip clip(boolean episode){
        Clip c=new Clip();c.cid=44000000001L;c.aid=33000000002L;c.episodeId=episode?55000000003L:0;
        c.duration=1200;return c;
    }
    private static JSONObject mp4(String url)throws JSONException{
        JSONObject part=new JSONObject().put("url",url).put("length",1200000);
        return new JSONObject().put("format","mp4").put("quality",64).put("timelength",1200000)
            .put("is_drm",false).put("is_preview",0).put("durl",new JSONArray().put(part));
    }
    private static JSONObject part(JSONObject data)throws JSONException{return data.getJSONArray("durl").getJSONObject(0);}
    private void codecOrder()throws Exception{
        java.util.List<CastStreams.Choice> list=new java.util.ArrayList<>();
        for(int id:new int[]{32,64,80})for(String codec:new String[]{"avc1","hvc1","av01"}){
            if(id==80&&!codec.equals("avc1"))continue;
            Streams.Track track=new Streams.Track(id,1,codec);
            list.add(new CastStreams.Choice(id,track.variant(),track.family(),CastStreams.rank(false,track,codec.equals("avc1")),()->null));
        }
        for(int code:new int[]{0,7,12,13}){
            CastSource source=CastSource.parse(clip(false),mp4(VIDEO).put("video_codecid",code),80,1200);
            CastStreams.Choice direct=CastStreams.direct(source);
            list.add(direct);
            CastStreams.sort(list,"");
            lab.check(list.get(0).qn()==80&&list.get(0).family().equals("avc"),"1080p AVC ahead of 720p AV1");
            lab.check(list.get(1)==direct&&list.get(2).family().equals("av1")
                &&list.get(3).family().equals("hevc")&&list.get(4).family().equals("avc"),
                "Same tier prefers direct, then AV1, HEVC and AVC "+code);
            CastStreams.sort(list,"64/av1/");
            lab.check(list.get(1)==direct,"Relay hint never hides a direct route");
            CastStreams.sort(list,"32/av1/");
            lab.check(list.get(0).qn()==80,"Renewal preference cannot change quality order");
            list.remove(direct);
        }
    }
    private void qualityMenu()throws Exception{
        Streams media=new Streams();
        Streams.Track skip=new Streams.Track(1,10,"mp4a.40.2"),backup=new Streams.Track(2,8,"mp4a.40.2");
        skip.noRelay=true;skip.add(VIDEO);backup.add(VIDEO);
        media.audios.add(skip);media.audios.add(backup);
        lab.check(CastStreams.audioTrack(media,0)==backup&&CastStreams.audioTrack(media,-1)==backup,
            "Use an available AAC track if the selected track is missing or cannot be relayed");
        backup.noRelay=true;
        lab.check(CastStreams.audioTrack(media,-1)==null,"Never choose restricted audio");
        var direct=CastStreams.direct(CastSource.parse(clip(false),mp4(VIDEO),80,1200));
        var hd=new CastStreams.Choice(112,"hd","av1",0,()->null);
        var alt=new CastStreams.Choice(64,"alt","avc",0,()->null);
        var routes=java.util.List.of(hd,direct,alt);
        var menu=CastStreams.qualityOptions(media,routes,112,true);
        lab.check(new java.util.ArrayList<>(menu.keySet()).equals(java.util.List.of(112,64)),"One item per tier, best first");
        lab.check(menu.get(112).equals(media.label(112,false)+"  转发")&&menu.get(64).equals(media.label(64,false)),
            "Full phone titles, relay suffix only on relayed tier");
        lab.check(CastStreams.qualityOptions(media,java.util.List.of(hd,alt,direct),112,true).equals(menu),
            "A later direct entry replaces a relay label even when the list is unsorted");
        var episode=CastStreams.direct(CastSource.parse(clip(true),mp4(VIDEO).put("video_codecid",7),80,1200));
        var episodeChoices=new java.util.ArrayList<>(java.util.List.of(hd,alt,episode));
        CastStreams.sort(episodeChoices,"");
        lab.check(episodeChoices.get(0)==hd&&episodeChoices.get(1)==episode
            &&CastStreams.qualityOptions(media,episodeChoices,112,true).equals(menu),
            "Film and animation episodes prefer direct within their actual tier");
        lab.check(CastStreams.qualityOptions(media,routes,64,true).get(64).equals("720P 准高清  转发"),
            "Playing relay overrides planned direct route");
        lab.check(CastStreams.qualityOptions(media,java.util.List.of(alt,direct),64,false).get(64).equals("720P 准高清"),
            "Playing direct route overrides planned relay");
        Streams live=new Streams();live.live=true;live.advertised.add(400);live.labels.put(400,"蓝光 4M");
        lab.check(CastStreams.qualityOptions(live,java.util.List.of(),10000,true).get(400).equals("蓝光 4M  转发"),
            "Live menu preserves phone labels for tiers fetched on demand");
        Streams mp4=Streams.parseMp4(mp4(VIDEO).put("accept_quality",new JSONArray().put(64).put(32)),false,1);
        CastStreams.CompatibleFile file=new CastStreams.CompatibleFile();
        lab.check(file.at(112,1200,()->mp4)==null,"Never advertise a lower compatible MP4 as HD");
        lab.check(file.at(64,1200,()->{throw new AssertionError("Second file lookup");})==mp4.videos.get(64),
            "Retry complete MP4 only at its actual quality");
        lab.check(new CastStreams.CompatibleFile().at(64,1800,()->mp4)==null,"Reject clipped compatible MP4");
        lab.check(new CastStreams.CompatibleFile().at(64,1200,()->{mp4.protectedPlayback=true;return mp4;})==null,
            "Do not relay a protected file");
        mp4.protectedPlayback=false;
        lab.check(CastStreams.qualityOptions(mp4,java.util.List.of(direct),64,false).get(32).equals("480P 标清  转发"),
            "Advertised MP4 quality can be selected before fetching its URL");
    }
    private void reject(Clip c,JSONObject data,String test)throws Exception{
        try{CastSource.parse(c,data,80,c.duration);}
        catch(Bili.Problem denied){lab.check(true,test);return;}
        throw new AssertionError("Cast accepted "+test);
    }
    private void requests()throws Exception{
        Clip video=clip(false),episode=clip(true);
        String path="/x/tv/playurl?cid=44000000001&object_id=";
        String options="&is_proj=1&platform=android&protocol=0&fourk=1&qn=";
        lab.check(CastSource.request(video,80).equals(path+"33000000002&playurl_type=1"+options+"80"),"TV request uses AID");
        lab.check(CastSource.request(episode,64).equals(path+"55000000003&playurl_type=2"+options+"64"),"Episode request uses EP ID");
        lab.check(!CastSource.request(episode,Quality.BEST).endsWith("qn=0"),"Automatic TV quality resolves to a usable ID");
        video.aid=0;episode.cid=0;
        for(Clip invalid:new Clip[]{video,episode}){
            try{CastSource.request(invalid,64);throw new AssertionError("Cast request missing identifiers");}
            catch(IllegalArgumentException ok){lab.check(true,"Invalid TV request rejected locally");}
        }
    }
    private void relay(Clip c,CastSource.TvRequest reply,String why)throws Exception{
        int[] calls={0};
        CastSource result=CastSource.lookup(c,80,c.duration,false,()->{calls[0]++;return reply.read();});
        lab.check(calls[0]==1&&!result.direct()&&result.url.isEmpty()&&result.qn==0&&result.duration==c.duration,
            "Use independent phone stream on "+why);
    }
    private void routing(boolean episode)throws Exception{
        Clip c=clip(episode);
        String url=episode?EPISODE:VIDEO;
        JSONObject good=new JSONObject().put("code",0).put("data",mp4(url));
        lab.check(CastSource.lookup(c,80,c.duration,false,()->good).url.equals(url),"Valid direct source retained");
        for(int code:new int[]{-400,-404,-101,-403,-412,-10403,6002000,6002003}){
            relay(c,()->new JSONObject().put("code",code),"TV response "+code);
            relay(c,()->new JSONObject().put("code",code).put("data",mp4(url)),"invalid status with URL "+code);
        }
        for(String key:new String[]{"is_preview","is_drm","no_projection","no_cast","error_code","v_voucher"}){
            relay(c,()->new JSONObject(good.toString()).put(key,1),"TV root "+key);
            relay(c,()->new JSONObject().put("code",0).put("data",mp4(url).put(key,1)),"TV data "+key);
        }
        relay(c,JSONObject::new,"missing status");
        relay(c,()->new JSONObject().put("code",0).put("data",JSONObject.NULL),"missing data");
        relay(c,()->new JSONObject().put("code",0).put("data",mp4("")),"empty URL");
        relay(c,()->new JSONObject().put("code",0).put("data",mp4("https://fixture.invalid/file.mp4")),"untrusted URL");
        relay(c,()->new JSONObject().put("code",0).put("data",mp4(url).put("quality",0)),"missing quality");
        relay(c,()->new JSONObject().put("code",0).put("data",mp4(url).put("timelength",30000)),"preview duration");
        relay(c,()->{throw new java.net.SocketTimeoutException();},"timeout");
        relay(c,()->{throw new java.io.IOException();},"connection failure");
        relay(c,()->{throw new JSONException("invalid");},"malformed response");
        CastSource.TvRequest skip=()->{throw new AssertionError("Unexpected TV lookup");};
        lab.check(!CastSource.lookup(c,80,c.duration,true,skip).direct(),"Protected phone playback skips TV endpoint");
        lab.check(!CastSource.relayOnly(c.duration).renew(c).direct(),"No direct renewal without a TV source");
        Clip live=clip(episode);live.kind="live";
        lab.check(!CastSource.lookup(live,80,c.duration,false,skip).direct(),"Live streams skip the TV file endpoint");
        try{
            CastSource.lookup(c,80,c.duration,false,()->{throw new InterruptedException();});
            throw new AssertionError("Cancelled selection was forwarded");
        }catch(InterruptedException expected){lab.check(true,"Cancellation respected");}
        c.noCast=true;
        lab.check(!CastSource.lookup(c,80,c.duration,false,skip).direct(),"No direct URL when TV feature is unavailable");
    }
    private void manifests(boolean episode)throws Exception{
        Clip c=clip(episode);String url=episode?EPISODE:VIDEO;
        JSONObject complete=mp4(url).put("no_cast",false).put("allow_project",true);
        CastSource full=CastSource.parse(c,complete,80,c.duration);
        lab.check(full.url.equals(url)&&full.duration==1200&&full.quality.equals("720P"),"Complete, muxed MP4 with exact URL and lower quality");
        JSONObject fromPart=mp4(url);fromPart.remove("timelength");
        lab.check(CastSource.parse(c,fromPart,64,0).duration==1200,"Duration from the muxed part");
        reject(c,null,"missing manifest");
        reject(c,new JSONObject().put("dash",new JSONObject().put("video",new JSONArray().put(url))),"DASH video without muxed audio");
        reject(c,mp4(url).put("format","flv"),"unsupported format");
        reject(c,mp4(url).put("quality",120),"above requested quality");
        reject(c,mp4(url).put("durl",new JSONArray()),"empty durl");
        JSONObject split=mp4(url);split.getJSONArray("durl").put(part(mp4(url)));
        reject(c,split,"multi-file video");
        JSONObject shortPart=mp4(url);part(shortPart).put("length",30000);
        reject(c,shortPart,"truncated segment");
        reject(c,mp4(url).put("timelength",30000),"truncated manifest");
        if(episode){
            part(fromPart).remove("length");reject(c,fromPart,"episode without any duration");
        }else reject(c,mp4(EPISODE),"episode CDN used for non-episode media");
        for(String key:new String[]{"is_preview","is_drm","no_cast","no_projection","allow_project","allow_projection","allow_cast"}){
            boolean allow=key.startsWith("allow_");
            for(Object flag:new Object[]{!allow,allow?0:1,allow?"0":"1",allow?"false":"true"}){
                reject(c,mp4(url).put(key,flag),key);
                reject(c,mp4(url).put("rights",new JSONObject().put(key,flag)),"rights."+key);
            }
        }
        reject(c,mp4(url).put("code",-403),"denied status");
        reject(c,mp4(url).put("error_code",1),"denied stream");
        JSONObject deniedPart=mp4(url);part(deniedPart).put("no_projection",true);
        reject(c,deniedPart,"file disallows projection");
        lab.check(CastSource.restrictedSource(deniedPart),"Restriction from the selected MP4");
        lab.check(CastSource.restrictedSource(mp4(url).put("rights",new JSONObject().put("allow_project",false))),"Restriction in rights");
        lab.check(!CastSource.restrictedSource(complete),"Unrestricted representation");
        if(episode){
            JSONObject web=mp4(url).put("format","mp4720").put("timelength",1218282);
            part(web).put("length",1218282);
            lab.check(CastSource.parse(c,web,120,1219).duration==1218,"Episode duration versus rounded catalogue seconds");
            part(web).put("length",180160);
            reject(c,web,"Episode trailer must not be passed to a receiver");
        }
        c.noCast=true;
        reject(Clip.decode(c.encode()),complete,"clip restriction preserved on restore");
        CastSource fallback=CastSource.prepare(c,80,c.duration,false);
        lab.check(!fallback.direct()&&fallback.duration==c.duration,"Direct denial leaves the phone source independent");
        lab.check(!CastSource.unplayable(new JSONObject().put("no_cast",1)),"No direct cast is not a phone playback error");
        for(String key:new String[]{"is_drm","is_preview","error_code"}){
            JSONObject rights=new JSONObject().put(key,1);
            lab.check(CastSource.unplayable(rights)&&CastSource.unplayable(new JSONObject().put("rights",rights)),
                "Do not relay unavailable phone content: "+key);
        }
    }
    private void addresses()throws Exception{
        Clip c=clip(false);
        String http=VIDEO.replace("https:","http:");
        JSONObject original=mp4(http);
        lab.check(CastSource.parse(c,original,80,c.duration).url.equals(http),"Preserve TV HTTP address");
        String spare=VIDEO.replace("fixture.","spare.");
        part(original).put("backupUrl",new JSONArray().put(spare).put(spare));
        CastSource cast=CastSource.parse(c,original,80,c.duration);
        lab.check(cast.url.equals(http)&&cast.urls.size()==2&&cast.urls.get(1).equals(spare)&&cast.qn==64,
            "Keep mixed-scheme backup and original CDN order");
        for(String invalid:new String[]{"","http://fixture.bilivideo.com:0/file.mp4","https://fixture.invalid/file.mp4",
            "https://dummy@fixture.bilivideo.com/file.mp4",VIDEO+"#fragment",VIDEO+"&access_key=x",
            VIDEO+"&mobile_access_key=x",VIDEO+"&sEssDaTa=x",VIDEO+"&bili_jct=x",VIDEO+"&DedeUserID=x",
            VIDEO+"&%61ccess_key=x",VIDEO+";SESSDATA=x","https://fixture.bilivideo.com/clip.mp4?%44edeUserID=x"}){
            JSONObject unsafe=mp4(invalid);reject(c,unsafe,"private or untrusted URL");
            part(unsafe).put("backup_url",new JSONArray().put(VIDEO+"&%62ili_jct=x").put(VIDEO));
            lab.check(VIDEO.equals(CastSource.parse(c,unsafe,80,c.duration).url),"Skip rejected URLs and preserve safe backup");
        }
    }
    void verify(){
        try{requests();routing(false);routing(true);manifests(false);manifests(true);addresses();}
        catch(Exception error){throw new AssertionError(error);}
    }
}
