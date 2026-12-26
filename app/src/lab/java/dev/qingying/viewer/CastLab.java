package dev.qingying.viewer;

import org.json.*;

/** Synthetic TV and MP4 replies. Never invokes resolve(), the network or an account. */
final class CastLab {
    private static final String VIDEO="https://fixture.bilivideo.com/demo.mp4?x=a%2Bb&y=%3D";
    private static final String EPISODE="https://upos-test.solseed.cn/demo.mp4?x=1%2F2&y=3";
    private final Lab lab;
    CastLab(Lab lab){this.lab=lab;}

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
        JSONObject incompatible=new JSONObject().put("code",-400);
        lab.check(CastSource.canFallback(incompatible),"Only an unsupported request can use a compatible MP4");
        lab.check(CastSource.canFallback(incompatible.put("data",JSONObject.NULL)),"Null payload is absent");
        for(int code:new int[]{0,-101,-403,-412,-10403,6002003})
            lab.check(!CastSource.canFallback(new JSONObject().put("code",code)),"No fallback on success or denial");
        for(String key:new String[]{"data","result"})
            lab.check(!CastSource.canFallback(new JSONObject().put("code",-400).put(key,mp4(VIDEO))),"TV response already has a payload");
        for(String key:new String[]{"is_preview","is_drm","no_projection","no_cast","error_code","v_voucher"}){
            JSONObject denied=new JSONObject().put("code",-400).put(key,1);
            lab.check(!CastSource.canFallback(denied),"No alternate format on "+key);
        }
        incompatible.put("rights",new JSONObject().put("allow_cast",false));
        lab.check(!CastSource.canFallback(incompatible),"TV rights take precedence over -400");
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
    }
    private void addresses()throws Exception{
        Clip c=clip(false);
        for(String invalid:new String[]{"","http://fixture.bilivideo.com/file.mp4","https://fixture.invalid/file.mp4",
            "https://dummy@fixture.bilivideo.com/file.mp4",VIDEO+"#fragment",VIDEO+"&access_key=x",
            VIDEO+"&mobile_access_key=x",VIDEO+"&sEssDaTa=x",VIDEO+"&bili_jct=x",VIDEO+"&DedeUserID=x",
            VIDEO+"&%61ccess_key=x",VIDEO+";SESSDATA=x","https://fixture.bilivideo.com/clip.mp4?%44edeUserID=x"}){
            JSONObject unsafe=mp4(invalid);reject(c,unsafe,"private or untrusted URL");
            part(unsafe).put("backup_url",new JSONArray().put(VIDEO+"&%62ili_jct=x").put(VIDEO));
            lab.check(VIDEO.equals(CastSource.parse(c,unsafe,80,c.duration).url),"Skip rejected URLs and preserve safe backup");
        }
    }
    void verify(){
        try{requests();manifests(false);manifests(true);addresses();}
        catch(Exception error){throw new AssertionError(error);}
    }
}
