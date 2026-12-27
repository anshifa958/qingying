package dev.qingying.viewer;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** Standalone offline integration test. Use a JVM org.json implementation ahead of android.jar. */
public final class LiveRoomManifestTest {
    private static int n;
    private static void check(boolean value){
        if(!value)throw new AssertionError("Room manifest assertion "+n);
        n++;
    }
    private interface Operation {void run()throws Exception;}
    private static void rejected(Operation operation)throws Exception{
        try{operation.run();}catch(Bili.Problem expected){n++;return;}
        throw new AssertionError("Expected rejection at "+n);
    }
    private static JSONObject codec(int current,int... offered)throws Exception{
        JSONArray ids=new JSONArray();
        for(int q:offered)ids.put(q);
        return new JSONObject().put("codec_name","avc").put("current_qn",current).put("accept_qn",ids)
            .put("base_url","/mock-"+current+".m3u8")
            .put("url_info",new JSONArray().put(new JSONObject().put("host","https://fixture.bilivideo.com")
                .put("extra","?variant="+current)).put(JSONObject.NULL));
    }
    private static JSONObject protocol(String name,JSONObject... entries)throws Exception{
        JSONArray items=new JSONArray().put(JSONObject.NULL);
        for(JSONObject entry:entries)items.put(entry);
        JSONObject format=new JSONObject().put("codec",items);
        return new JSONObject().put("protocol_name",name)
            .put("format",new JSONArray().put(JSONObject.NULL).put(format));
    }
    private static JSONObject data(JSONObject... protocols)throws Exception{
        JSONArray stream=new JSONArray().put(JSONObject.NULL);
        for(JSONObject p:protocols)stream.put(p);
        JSONArray labels=new JSONArray().put(JSONObject.NULL)
            .put(new JSONObject().put("qn",10000).put("desc","原画"))
            .put(new JSONObject().put("qn",250).put("desc","超清"))
            .put(new JSONObject().put("qn",80).put("desc","流畅"))
            .put(new JSONObject().put("qn",20000).put("desc","未提供的画质"));
        JSONObject play=new JSONObject().put("stream",stream).put("g_qn_desc",labels);
        return new JSONObject().put("live_status",1).put("room_id",987654L)
            .put("playurl_info",new JSONObject().put("playurl",play));
    }
    private static Streams offered(int current,int... ids)throws Exception{
        return Streams.parseRoom(987654,data(protocol("http_hls",codec(current,ids))));
    }
    public static void main(String[] args)throws Exception{
        JSONObject valid=codec(10000,10000,400,250,150,80,80,-1,0);
        JSONObject badHost=codec(20000,20000,999).put("url_info",
            new JSONArray().put(new JSONObject().put("host","https://invalid.example")));
        JSONObject response=data(protocol("http_stream",codec(50000,50000)),
            protocol("http_hls",codec(20000,20000).put("codec_name","hevc"),badHost,valid));
        Streams original=Streams.parseRoom(7,response);
        check(original.live&&!original.progressive);
        check(original.roomId==987654L);
        check(original.videos.keySet().equals(Set.of(10000)));
        check(new ArrayList<>(original.advertised).equals(List.of(10000,400,250,150,80)));
        check(original.label(80,true).equals("流畅"));
        check(original.videos.get(10000).urls.size()==1);
        check(original.videos.get(10000).at(0).endsWith("/mock-10000.m3u8?variant=10000"));
        JSONObject direct=protocol("http_stream",
            codec(400,400,80).put("base_url","/match.flv"),
            codec(10000,10000).put("base_url","/different-quality.flv"),
            codec(80,80).put("codec_name","hevc").put("base_url","/incompatible.flv"),
            badHost);
        direct.getJSONArray("format").getJSONObject(1).put("format_name","flv");
        JSONObject hls=protocol("http_hls",codec(400,400,80),codec(80,80),codec(20000,20000));
        Streams pair=Streams.parseRoom(7,data(direct,hls));
        check(pair.liveDirect.keySet().equals(Set.of(400)));
        check(pair.liveDirect.get(400).endsWith("/match.flv?variant=400"));
        check(pair.videos.get(400).at(0).endsWith("/mock-400.m3u8?variant=400"));
        check(!pair.advertised.contains(10000));
        check(Streams.parseRoom(7,data(hls,direct)).liveDirect.equals(pair.liveDirect));
        check(Streams.parseRoom(7,data(hls)).liveDirect.isEmpty());
        List<Integer> renewals=new ArrayList<>();
        Streams renewed=pair.renewLive(400,(room,qn)->{
            check(room==987654L);renewals.add(qn);return offered(qn);
        });
        check(renewals.equals(List.of(400))&&renewed.advertised.contains(80));
        check(renewed.liveDirect.isEmpty()&&renewed.videos.keySet().equals(Set.of(400)));
        rejected(()->pair.renewLive(400,(room,qn)->offered(250,250,80)));
        rejected(()->pair.renewLive(400,(room,qn)->Streams.parseRoom(7,data(hls).put("room_id",19))));
        List<Integer> startupCalls=new ArrayList<>();
        Streams startup=Streams.room(987654,400,(room,q)->{
            startupCalls.add(q);return q==400?offered(10000,10000,400,250,150,80):offered(250,250,150,80);
        });
        check(startupCalls.equals(List.of(400,250)));
        check(Quality.floor(400,startup.videos.keySet())==250);
        check(startup.advertised.containsAll(List.of(10000,400,250,150,80)));
        check(Streams.parseRoom(7,data(protocol("http_hls",valid)).put("room_id",0)).roomId==7L);
        check(offered(80).advertised.equals(Set.of(80)));
        rejected(()->Streams.parseRoom(1,data().put("live_status",0)));
        rejected(()->Streams.parseRoom(1,data().put("is_locked",true)));
        rejected(()->Streams.parseRoom(1,data().put("is_hidden",true)));
        rejected(()->Streams.parseRoom(1,data(protocol("http_hls",badHost))));
        rejected(()->Streams.parseRoom(1,data(protocol("http_stream",valid))));
        rejected(()->Streams.parseRoom(1,data(protocol("http_hls",codec(0,80)))));
        List<Integer> calls=new ArrayList<>();
        Streams chosen=original.changeLiveQuality(250,(room,quality)->{
            check(room==987654L);
            calls.add(quality);
            return offered(quality);
        });
        check(calls.equals(List.of(250)));
        check(chosen.videos.keySet().equals(Set.of(250)));
        check(chosen.videos.get(250).at(0).endsWith("mock-250.m3u8?variant=250"));
        check(chosen.advertised.equals(original.advertised));
        check(original.videos.keySet().equals(Set.of(10000)));
        calls.clear();
        Streams refreshed=chosen.changeLiveQuality(250,(room,q)->{
            check(room==987654L);
            calls.add(q);
            JSONObject current=codec(q).put("base_url","/fresh.m3u8");
            return Streams.parseRoom(room,data(protocol("http_hls",current)));
        });
        check(calls.equals(List.of(250)));
        check(refreshed.videos.get(250).at(0).endsWith("fresh.m3u8?variant=250"));
        check(refreshed.advertised.equals(chosen.advertised));
        check(chosen.videos.get(250).at(0).endsWith("mock-250.m3u8?variant=250"));
        calls.clear();
        Streams lower=original.changeLiveQuality(400,(room,q)->{
            calls.add(q);return offered(250,250,150,80);
        });
        check(calls.equals(List.of(400)));
        check(Quality.floor(400,lower.videos.keySet())==250);
        check(lower.advertised.equals(Set.of(250,150,80)));
        calls.clear();
        Streams retried=original.changeLiveQuality(400,(room,q)->{
            calls.add(q);return offered(q==400?10000:250);
        });
        check(calls.equals(List.of(400,250)));
        check(Quality.floor(400,retried.videos.keySet())==250);
        calls.clear();
        Streams partial=original.changeLiveQuality(400,(room,q)->{
            calls.add(q);return q==400?offered(10000,10000,400,250):offered(250,250,80);
        });
        check(calls.equals(List.of(400,250)));
        check(partial.advertised.equals(Set.of(10000,400,250,80)));
        check(partial.videos.keySet().equals(Set.of(250)));
        calls.clear();
        Streams tooHigh=original.changeLiveQuality(250,(room,q)->{
            calls.add(q);return offered(10000,10000,80);
        });
        check(calls.equals(List.of(250,80)));
        check(Quality.floor(250,tooHigh.videos.keySet())==-1);
        rejected(()->original.changeLiveQuality(20000,(room,q)->{throw new AssertionError();}));
        rejected(()->original.changeLiveQuality(250,(room,q)->{
            Streams another=offered(250);another.roomId=7;return another;
        }));
        calls.clear();
        rejected(()->original.changeLiveQuality(250,(room,q)->{
            calls.add(q);throw new Bili.Problem("mock access failure");
        }));
        check(calls.equals(List.of(250)));
        check(original.videos.keySet().equals(Set.of(10000)));
        System.out.println(n+" offline live room response and switch checks passed.");
    }
}
