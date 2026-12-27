package dev.qingying.viewer;

import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.GZIPInputStream;

/** Native API transport. Credentials are sent to a fixed set of first-party API hosts only. */
final class Bili {
    static final String LIVE="https://api.live.bilibili.com";
    static JSONObject liveStatus(Collection<Long> ids)throws Exception{
        StringJoiner query=new StringJoiner("&");
        for(long uid:ids)if(uid>0)query.add("uids%5B%5D="+uid);
        return query.length()==0?null:get(LIVE+"/room/v1/Room/get_status_info_by_uids?"+query).optJSONObject("data");
    }
    static final String APP="https://app.bilibili.com";
    static final String API="https://api.bilibili.com", UA="QingYing/"+BuildConfig.VERSION_NAME+" (Android; independent client)";
    static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL=Executors.newFixedThreadPool(7);
    // Do not queue playback behind feed and comment requests.
    private static final ExecutorService PLAYBACK=Executors.newFixedThreadPool(2);
    private static final ExecutorService WEB_KEYS=Executors.newFixedThreadPool(2);
    private static final Wbi GUEST_KEYS=new Wbi();
    interface Job<T>{T run()throws Exception;}
    interface Success<T>{void accept(T data);}
    interface Failure{void fail(String message);}
    private static final ThreadLocal<Session> bound=new ThreadLocal<>();
    // A cast is negotiated on a serial worker. Fetch a compatible file only after the
    // already resolved tracks fail, using the same account and queue as phone playback.
    static Streams castFile(Session owner,Clip clip,int qn)throws Exception{
        if(owner!=Session.active)throw new InterruptedIOException();
        Future<Streams> job=PLAYBACK.submit(()->{
            if(owner!=Session.active)throw new InterruptedIOException();
            if(owner!=null)bound.set(owner);
            try{return Streams.mp4(clip,qn);}
            finally{bound.remove();}
        });
        try{return job.get(6,TimeUnit.SECONDS);}
        finally{if(!job.isDone())job.cancel(true);}
    }
    static class Problem extends IOException{Problem(String m){super(m);}}
    interface Decoder<T>{T read(InputStream in)throws IOException;}
    static <T> Future<?> load(Job<T> job,Success<T> ok,Failure fail){
        return load(job,ok,fail,false);
    }
    static <T> Future<?> load(Job<T> job,Success<T> ok,Failure fail,boolean playback){
        Session owner=Session.active;
        return (playback?PLAYBACK:POOL).submit(()->{
            if(owner!=null)bound.set(owner);
            try{T r=job.run();if(!Thread.currentThread().isInterrupted())MAIN.post(()->ok.accept(r));}
            catch(Exception e){
                if(Thread.currentThread().isInterrupted())return;
                String why=e instanceof Problem?e.getMessage():e instanceof SocketTimeoutException?"连接超时，请稍后重试":e instanceof UnknownHostException?"网络不可用，请检查连接":e instanceof JSONException?"返回的数据格式已变化":"暂时无法加载，请稍后重试";
                MAIN.post(()->fail.fail(why));
            }finally{bound.remove();}
        });
    }
    private static boolean domain(String host,String parent){return host!=null&&(host.equals(parent)||host.endsWith("."+parent));}
    static byte[] imageBytes(String address)throws IOException{
        return transfer(address,true,"image/*",null,null,false,in->{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[16384];int n;
            while((n=in.read(buf))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(out.size()+n>6*1024*1024)throw new Problem("图片过大");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        });
    }
    static List<DmPacket.Line> danmaku(long cid,int segment)throws IOException{
        Session actor=bound.get();
        byte[] packet=CommunityRpc.danmaku(actor,cid,segment);
        return DmPacket.parse(packet,raw->{
            // Mode 7 may include paths, effects and other directives. Display plain text only.
            try{
                Object text=new JSONArray(raw).opt(4);
                if(text instanceof String s)return s.replace('\n',' ').replace('\r',' ').trim();
            }catch(JSONException ignored){}
            return "";
        },actor==null?"":actor.uid());
    }
    private static boolean apiHost(String host){
        return host.equals("api.bilibili.com")||host.equals("app.bilibili.com")||host.equals("api.live.bilibili.com")
          ||host.equals("api.vc.bilibili.com")||host.equals("message.bilibili.com");
    }
    static JSONObject caption(String address)throws IOException{return transfer(address,true,"application/json",null,null,false,ApiJson::read);}
    private static String playbackReferer(String address){
        String bv=Clip.find(address);
        String ep=Uri.parse(address).getQueryParameter("ep_id");
        return ep!=null&&ep.matches("[1-9][0-9]{0,17}")?PlaybackPolicy.url(Long.parseLong(ep)):
            bv.isEmpty()?"https://www.bilibili.com/":"https://www.bilibili.com/video/"+bv;
    }
    static final class PlaybackUnavailable extends Problem{
        PlaybackUnavailable(String message){super(message);}
    }
    private static void requireOk(int code)throws Problem{
        if(code==403||code==412||code==429)throw new Problem("平台暂时限制了本次请求，请稍后再试");
        if(code!=200)throw new Problem("服务暂不可用（"+code+"）");
    }
    private static JSONObject playbackResponse(String path,PlaybackLookup opening)throws Exception{
        if(opening==null)return playerResponse(path);
        if(!PlaybackPolicy.initialRequest(path))throw new Problem("无效的播放地址请求");
        boolean room=path.startsWith(LiveQuality.PLAY_INFO+"?");
        Session owner=bound.get();
        String address=room?path:API+path;
        try{
            JSONObject data=opening.get(()->{
                if(owner!=Session.active)throw new Problem("登录状态已变化");
                okhttp3.Request.Builder request=new okhttp3.Request.Builder().url(address)
                    .header("User-Agent",UA).header("Accept","application/json");
                if(!room)request.header("Origin",PlaybackPolicy.WEB_ORIGIN).header("Referer",playbackReferer(address));
                if(owner!=null){
                    if(!owner.checked(AppPassport.installed,AppGrant.now()))throw new Problem("请重新登录");
                    request.header("Cookie",owner.cookies());
                }
                return request.build();
            },(status,in)->{
                if(status==404||status>=500&&status<=504)throw new PlaybackUnavailable("播放服务暂不可用（"+status+"）");
                requireOk(status);
                return ApiJson.read(in);
            });
            if(owner!=Session.active)throw new Problem("登录状态已变化");
            return data;
        }catch(SocketTimeoutException timeout){throw new Problem("获取播放地址超时，请检查网络");}
    }
    private static <T> T transfer(String address,boolean asset,String accept,String body,Session auth,boolean appApi,Decoder<T> decoder)throws IOException{
        URL url=new URL(address);
        for(int round=0;round<3;round++){
            String host=url.getHost().toLowerCase(Locale.ROOT);
            if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null||url.getPort()!=-1||
               !(apiHost(host)||ChatApi.REPORT.equals(address)&&body!=null||(asset&&(domain(host,"hdslb.com")||domain(host,"biliimg.com")))))throw new Problem("不支持的资源地址");
            HttpURLConnection h=(HttpURLConnection)url.openConnection();
            try{
                h.setConnectTimeout(7500);h.setReadTimeout(10000);h.setInstanceFollowRedirects(false);
                if(!asset)h.setUseCaches(false);
                boolean phoneFeed=appApi&&"app.bilibili.com".equals(host)&&AppPassport.Action.FEED.path.equals(url.getPath())
                    &&FeedSource.MOBILE.equals(Uri.parse(address).getQueryParameter("mobi_app"));
                if(phoneFeed)FeedSource.appHeaders(h::setRequestProperty);
                else{
                    boolean androidClient=appApi||(!asset&&MobileQuery.usesAndroidProfile(url));
                    h.setRequestProperty("User-Agent",androidClient?Constants.userAgentApp:UA);
                }
                h.setRequestProperty("Accept",accept);
                h.setRequestProperty("Accept-Encoding","gzip");
                if(appApi){
                    h.setRequestProperty("env","prod");
                    if(!phoneFeed)h.setRequestProperty("app-key",Constants.APP_MOBILE);
                    if("api.live.bilibili.com".equals(host)&&AppPassport.Action.LIVE_FEED.path.equals(url.getPath()))
                        h.setRequestProperty("buvid",PiliSigner.buvid());
                    h.setRequestProperty("x-bili-trace-id",Constants.traceId);
                }
                if(PlaybackPolicy.playPath(url.getPath())){
                    h.setRequestProperty("Origin",PlaybackPolicy.WEB_ORIGIN);
                    h.setRequestProperty("Referer",playbackReferer(address));
                }
                if(auth!=null&&!asset&&(apiHost(host)||ChatApi.REPORT.equals(address))){
                    boolean profile=host.equals("api.bilibili.com")&&url.getPath().equals("/x/web-interface/nav")
                        &&body==null&&!appApi;
                    if(!profile&&auth!=Session.active)throw new Problem("登录状态已变化");
                    if(profile?!auth.appActive(AppPassport.installed,AppGrant.now()):
                        !auth.checked(AppPassport.installed,AppGrant.now()))throw new Problem("请重新登录");
                    if(!appApi)h.setRequestProperty("Cookie",auth.cookies());
                }
                if(body!=null){
                    boolean allowed=appApi
                        ?address.equals(LIVE+AppPassport.Action.SAVE_LIVE_TAGS.path)||address.equals(APP+AppPassport.Action.COIN.path)
                            ||address.equals(APP+AppPassport.Action.LIKE.path)
                        :host.equals("api.bilibili.com")||ChatApi.allowed(address);
                    if(auth==null||auth!=Session.active||!allowed)throw new Problem("请先登录");
                    boolean json=body.startsWith("{");
                    byte[] form=(json||appApi?body:body+"&csrf="+Uri.encode(auth.csrf())).getBytes(StandardCharsets.UTF_8);
                    h.setRequestMethod("POST");h.setDoOutput(true);
                    h.setRequestProperty("Content-Type",json?"application/json; charset=UTF-8":"application/x-www-form-urlencoded; charset=UTF-8");
                    h.setRequestProperty("Origin","https://www.bilibili.com");
                    h.setRequestProperty("Referer","https://www.bilibili.com/");
                    h.setFixedLengthStreamingMode(form.length);
                    try(OutputStream out=h.getOutputStream()){out.write(form);}
                }
                int code=h.getResponseCode();
                if(asset&&code>=300&&code<400&&h.getHeaderField("Location")!=null){
                    url=new URL(url,h.getHeaderField("Location"));continue;
                }
                requireOk(code);
                InputStream raw=h.getInputStream();
                try(InputStream in="gzip".equalsIgnoreCase(h.getContentEncoding())?new GZIPInputStream(raw):raw){
                    return decoder.read(in);
                }
            }finally{h.disconnect();}
        }throw new Problem("资源跳转次数过多");
    }
    static JSONObject raw(String url,Session session,String body)throws Exception{
        boolean catalogue=url.startsWith(MobileQuery.COLLECTION.endpoint+"?");
        return transfer(url.startsWith("/")?API+url:url,false,"application/json",body,session,false,in->ApiJson.read(in,catalogue));
    }
    static JSONObject television(Clip clip,int quality,PlaybackLookup lookup)throws Exception{
        Session owner=bound.get();
        if(owner!=Session.active)throw new Problem("登录状态已变化");
        String path=API+CastSource.request(clip,quality);
        String address=owner==null?path:owner.authorizeApi(AppPassport.installed,AppPassport.Action.CAST,path,AppGrant.now());
        if(!address.startsWith(API+AppPassport.Action.CAST.path+"?"))throw new Problem("无效的投屏请求");
        try{
            // Only the platform API gets the signed query. No cookies, redirects or TV commands here.
            JSONObject data=lookup.get(()->{
                if(owner!=Session.active)throw new Problem("登录状态已变化");
                if(owner!=null&&!owner.checked(AppPassport.installed,AppGrant.now()))throw new Problem("请重新登录");
                return new okhttp3.Request.Builder().url(address).header("User-Agent",Constants.userAgentApp)
                    .header("Accept","application/json").header("env","prod").header("app-key",Constants.APP_MOBILE)
                    .header("x-bili-trace-id",Constants.traceId).build();
            },(status,in)->{
                requireOk(status);
                return ApiJson.read(in);
            });
            if(owner!=Session.active)throw new Problem("登录状态已变化");
            return data;
        }catch(SocketTimeoutException timeout){throw new Problem("获取投屏地址超时，请检查网络");}
    }
    private static JSONObject appApi(AppPassport.Action type,String url)throws Exception{
        Session owner=bound.get();
        if(owner!=Session.active)throw new Problem("登录状态已变化");
        if(owner!=null)url=owner.authorizeApi(AppPassport.installed,type,url,AppGrant.now());
        if(owner!=Session.active)throw new Problem("登录状态已变化");
        String body=null;
        if(type==AppPassport.Action.SAVE_LIVE_TAGS||type==AppPassport.Action.COIN||type==AppPassport.Action.LIKE){
            if(owner==null)throw new Problem("请先登录");
            body=new URI(url).getRawQuery();
            url=(type==AppPassport.Action.SAVE_LIVE_TAGS?LIVE:APP)+type.path;
        }
        JSONObject data=transfer(url,false,"application/json",body,owner,true,ApiJson::read);
        if(owner!=Session.active)throw new Problem("登录状态已变化");
        return data;
    }
    static String likeRequest(long aid,boolean enable){
        if(aid<=0)throw new IllegalArgumentException();
        // The Android endpoint encodes like and cancel as 0 and 1.
        return APP+AppPassport.Action.LIKE.path+"?aid="+aid+"&like="+(enable?0:1);
    }
    static JSONObject like(long aid,boolean enable)throws Exception{
        return checked(appApi(AppPassport.Action.LIKE,likeRequest(aid,enable)));
    }
    static void coin(long aid,int count)throws Exception{
        if(aid<=0||count<1||count>2)throw new Problem("投币信息有误，请重新打开视频");
        AppPassport.Action action=AppPassport.Action.COIN;
        // One signed App POST per confirmation. Never retry a write via a different endpoint.
        JSONObject result=appApi(action,APP+action.path+"?aid="+aid+"&multiply="+count+"&select_like=0");
        int code=result.optInt("code",-1);
        if(code!=0){
            String reason=Clip.field(result,"message").trim();
            if(reason.isEmpty()||reason.length()>96||reason.equals("0"))reason="平台未接受投币请求";
            throw new Problem(reason+"（"+code+"）");
        }
    }
    static JSONObject playerResponse(String path)throws Exception{return raw(path,bound.get(),null);}
    static JSONObject get(String url)throws Exception{return checked(playerResponse(url));}
    static JSONObject replies(ReplyTarget target,JSONObject root,boolean hot,String offset)throws Exception{
        return MobileReplies.read(bound.get(),target,root,hot,offset);
    }
    static VideoQueue.Batch searchUploads(long mid,String name,String keyword,int page,int size)throws IOException{
        byte[] request=MobileArchive.request(mid,keyword,page,size);
        return MobileArchive.decode(CommunityRpc.SEARCH.read(bound.get(),request),mid,name,page,size);
    }
    static MobileVideo.Status videoStatus(Clip clip)throws IOException{
        return MobileVideo.status(bound.get(),clip.aid,clip.bv);
    }
    static JSONArray subtitles(long aid,long cid)throws Exception{
        return MobileVideo.subtitles(bound.get(),aid,cid);
    }
    static JSONObject playerInfo(String bv,long cid)throws Exception{
        return webGet("/x/player/wbi/v2","bvid",bv,"cid",""+cid).getJSONObject("data");
    }
    private static Wbi keys(Session owner){return owner==null?GUEST_KEYS:owner.wbi;}
    private static void current(Session owner)throws Problem{
        if(owner!=Session.active)throw new Problem("登录状态已变化");
    }
    private static String fetchKey(Session owner)throws Exception{
        current(owner);
        JSONObject nav=raw("/x/web-interface/nav",owner,null);
        current(owner);
        try{return LiveDanmakuAuth.mixinKey(nav);}
        catch(IllegalArgumentException missing){throw new PlaybackUnavailable("未获取到网页请求参数，请重试");}
    }
    static void warmWeb(){
        Session owner=Session.active;
        keys(owner).prepare(System.currentTimeMillis(),WEB_KEYS,()->fetchKey(owner));
    }
    private static <T> T signed(Session owner,PlaybackLookup opening,Wbi.Read<T> request,
                                java.util.function.Predicate<T> rejected)throws Exception{
        current(owner);
        try{
            return keys(owner).read(WEB_KEYS,()->fetchKey(owner),opening==null?()->12000L:opening::keyWaitMillis,
                (mix,seconds)->{
                    current(owner);
                    T result=request.get(mix,seconds);
                    current(owner);
                    return result;
                },rejected);
        }catch(SocketTimeoutException timeout){
            throw new Problem(opening!=null?"获取播放地址超时，请检查网络":"连接超时，请稍后重试");
        }
    }
    private static boolean rejected(JSONObject root){
        return Wbi.rejected(root.optInt("code",-1),Clip.or(Clip.field(root,"message"),Clip.field(root,"msg")));
    }
    static JSONObject webRead(Wbi.Read<String> path)throws Exception{
        Session owner=bound.get();
        return checked(signed(owner,null,(mix,now)->raw(path.get(mix,now),owner,null),Bili::rejected));
    }
    static JSONObject webGet(String endpoint,String... fields)throws Exception{
        return webGet(endpoint,Wbi.fields(fields));
    }
    static JSONObject webGet(String endpoint,Map<String,String> fields)throws Exception{
        return webRead((mix,now)->endpoint+"?"+Wbi.query(fields,mix,now));
    }
    static JSONObject webPlayback(PlaybackLookup opening,Wbi.Read<String> path)throws Exception{
        return checked(webPlaybackResponse(opening,path));
    }
    static JSONObject webPlaybackResponse(PlaybackLookup opening,Wbi.Read<String> path)throws Exception{
        return signed(bound.get(),opening,(mix,now)->playbackResponse(path.get(mix,now),opening),Bili::rejected);
    }
    // Sign the URL only. The caller performs exactly one POST, without retries.
    static String webWriteUrl(Session actor,String endpoint,String... fields)throws Exception{
        if(actor==null||actor!=bound.get())throw new Problem("请重新登录");
        return signed(actor,null,(mix,now)->endpoint+"?"+Wbi.query(Wbi.fields(fields),mix,now),unused->false);
    }
    static JSONObject post(String path,String body,Session auth)throws Exception{
        if(!path.startsWith("/")||auth==null||auth!=Session.active)throw new Problem("请先登录");
        return checked(raw(body.startsWith("{")?path+"?csrf="+Uri.encode(auth.csrf()):path,auth,body));
    }
    static JSONObject checked(JSONObject j)throws Problem{
        int code=j.optInt("code",-1);JSONObject d=j.optJSONObject("data");
        if((d!=null&&!Clip.field(d,"v_voucher").isEmpty())||code==-352||code==-412)throw new Problem("平台要求额外验证，本次请求未完成");
        if(code==-101)throw new Problem("登录已失效或尚未登录");
        if(code==-10403||code==-403||code==6002003)throw new Problem("当前账号或地区没有此内容的访问权限");
        if(code!=0)throw new Problem("此项暂不可用（"+code+"）");
        return j;
    }
    static List<Clip> clips(JSONArray items, int type){
        List<Clip> list=new ArrayList<>();
        if(items==null)return list;
        Set<String> ids=new HashSet<>();
        for(int i=0;i<items.length();i++){
            JSONObject o=items.optJSONObject(i);
            Clip c=type==1?Clip.room(o):type==2?Clip.season(o):Clip.parse(o);
            if(c!=null&&!c.title.isEmpty()&&ids.add(c.key()))list.add(c);
        }return list;
    }
    static List<Clip> feed(FeedSource source,int page)throws Exception{
        JSONObject response=source==FeedSource.APP?checked(appApi(AppPassport.Action.FEED,source.request(page,null)))
            :webRead((mix,now)->source.request(page,fields->Wbi.query(fields,mix,now)));
        return FeedCards.parse(source,response.optJSONObject("data"));
    }
    static List<Clip> popular(int pg)throws Exception{
        JSONObject response=MobileData.read(MobileQuery.POPULAR,"idx",""+(Math.max(0,pg-1)*10));
        return MobileData.videos(response.optJSONArray("data"),0);
    }
    static List<Clip> rank(int region)throws Exception{
        // The App chart ignores rid. Only use it for the global ranking.
        if(region==0){
            JSONObject response=MobileData.read(MobileQuery.RANK,"order","all","pn","1","ps","100");
            return MobileData.videos(response.optJSONArray("data"),0);
        }
        if(region>0)return clips(webGet("/x/web-interface/ranking/v2","rid",""+region,"type","all").getJSONObject("data").optJSONArray("list"),0);
        JSONObject j=webGet(region==-1?"/pgc/web/rank/list":"/pgc/season/rank/web/list","season_type",""+(-region),"day","3");
        return clips(j.getJSONObject(region==-1?"result":"data").optJSONArray("list"),2);
    }
    private static JSONObject liveList(int page,int parent,int area)throws Exception{
        if(page<1)throw new IllegalArgumentException("page");
        SortedMap<String,String> p=new TreeMap<>();
        p.put("actionKey","appkey");p.put("build",Constants.APP_BUILD);p.put("channel","master");
        p.put("c_locale","zh_CN");p.put("device","android");p.put("device_name","android");p.put("device_type","0");
        p.put("disable_rcmd","0");p.put("fnval","912");p.put("https_url_req","1");p.put("mobi_app",Constants.APP_MOBILE);
        p.put("network","wifi");p.put("page",Integer.toString(page));
        p.put("platform","android");p.put("s_locale","zh_CN");p.put("scale","2");p.put("statistics",Constants.statisticsApp);
        p.put("version",Constants.APP_VERSION);
        if(parent>=0){
            p.put("area_id",""+area);p.put("parent_area_id",""+parent);p.put("sort_type","online");
            p.put("module_select","0");p.put("page_size","20");p.put("qn","0");p.put("tag_version","1");
        }
        AppPassport.Action action=parent<0?AppPassport.Action.LIVE_FEED:AppPassport.Action.LIVE_AREA;
        String query;
        if(bound.get()!=null){
            if(parent<0)p.put("relation_page","1");
            query=AppSign.canonical(p);
        }else{
            p.put("appkey",Constants.appKey);p.put("ts",Long.toString(System.currentTimeMillis()/1000));
            query=AppSign.canonical(p);
            query+="&sign="+AppSign.sign(query);
        }
        return checked(appApi(action,LIVE+action.path+"?"+query)).getJSONObject("data");
    }
    static List<Clip> live(int page)throws Exception{
        JSONObject data=liveList(page,-1,0);
        JSONArray cards=data.optJSONArray("card_list");ArrayList<JSONObject> rooms=new ArrayList<>();
        if(cards!=null)for(int i=0;i<cards.length();i++){
            JSONObject card=cards.optJSONObject(i);if(card==null||!"small_card_v1".equals(card.optString("card_type")))continue;
            JSONObject body=card.optJSONObject("card_data");JSONObject room=body==null?null:body.optJSONObject("small_card_v1");if(room!=null)rooms.add(room);
        }
        return clips(new JSONArray(rooms),1);
    }
    private static final String LIVE_PROFILE="build="+Constants.APP_BUILD+"&version="+Constants.APP_VERSION
        +"&device=android&platform=android&mobi_app="+Constants.APP_MOBILE;
    private static LiveTags.Tag tag(JSONObject o,int parent){
        return new LiveTags.Tag(o.optInt("parent_id",parent),o.optInt("id",-1),Clip.plain(Clip.field(o,"name")),
            Clip.norm(Clip.field(o,"pic")),o.optBoolean("is_new")||o.optInt("is_new")==1);
    }
    static LiveTags parseTags(JSONArray groups)throws Problem{
        LiveTags out=new LiveTags();
        for(int i=0;groups!=null&&i<groups.length();i++){
            JSONObject group=groups.optJSONObject(i);if(group==null)continue;
            JSONArray list=group.optJSONArray("area_list");if(list==null)list=group.optJSONArray("list");
            String name=Clip.plain(Clip.field(group,"name"));int parent=group.optInt("id");
            if(list==null||name.isEmpty())continue;
            List<LiveTags.Tag> tags=new ArrayList<>();
            for(int j=0;j<list.length();j++){
                JSONObject o=list.optJSONObject(j);if(o!=null)tags.add(tag(o,parent));
            }
            out.add(name,tags);
        }
        if(out.groups.isEmpty())throw new Problem("暂时没有直播标签");
        return out;
    }
    static LiveTags liveTags()throws Exception{
        return parseTags(get(LIVE+"/xlive/app-interface/v2/index/getAreaList?"+LIVE_PROFILE).getJSONObject("data").optJSONArray("list"));
    }
    private static JSONObject liveTagApi(AppPassport.Action action,String extra)throws Exception{
        if(bound.get()==null)throw new Problem("请先登录");
        String params=LIVE_PROFILE+"&actionKey=appkey&channel=master&c_locale=zh_CN&s_locale=zh_CN&disable_rcmd=0&statistics="+Uri.encode(Constants.statisticsApp);
        return checked(appApi(action,LIVE+action.path+"?"+params+extra));
    }
    static List<LiveTags.Tag> liveFavorites()throws Exception{
        JSONObject data=liveTagApi(AppPassport.Action.LIVE_TAGS,"").getJSONObject("data");
        JSONArray rows=data.optJSONArray("tags");
        List<LiveTags.Tag> out=new ArrayList<>();
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject o=rows.optJSONObject(i);
            if(o==null||!LiveTags.append(out,tag(o,0)))throw new Problem("常用标签数据不完整，请重试");
        }
        return out;
    }
    static void saveLiveFavorites(String ids)throws Exception{
        if(!ids.isEmpty()&&!ids.matches("[1-9][0-9]{0,9}(,[1-9][0-9]{0,9}){0,4}"))throw new Problem("标签无效");
        liveTagApi(AppPassport.Action.SAVE_LIVE_TAGS,"&tags="+Uri.encode(ids));
    }
    static JSONObject liveFollowing(int page)throws Exception{
        return get(LIVE+"/xlive/web-ucenter/user/following?page="+page+"&page_size=20&ignoreRecord=1&hit_ab=true").getJSONObject("data");
    }
    static List<Clip> liveArea(int parent,int area,int page)throws Exception{
        if(parent<0||area<0||page<1)throw new IllegalArgumentException();
        try{
            JSONArray list=liveList(page,parent,area).optJSONArray("list");
            if(list!=null){
                List<Clip> rooms=clips(list,1);
                if(!rooms.isEmpty()||list.length()==0)return rooms;
            }
        }catch(Exception unavailable){
            if(Thread.currentThread().isInterrupted())throw unavailable;
        }
        String url="https://api.live.bilibili.com/room/v1/area/getRoomList?parent_area_id="+parent
            +"&area_id="+area+"&sort_type=online&page="+page+"&page_size=20";
        JSONArray rooms=get(url).optJSONArray("data");
        return clips(rooms,1);
    }
    static int orientation(String bv,long cid)throws IOException{
        return transfer(MobileQuery.VIEW.url("bvid",bv),false,"application/json",null,bound.get(),false,
            stream->ApiJson.orientation(stream,bv,cid));
    }
    static Clip detail(String bv)throws Exception{
        JSONObject data=MobileData.data(MobileQuery.VIEW,"bvid",bv);
        if(data==null||!bv.equalsIgnoreCase(Clip.field(data,"bvid")))throw new Problem("当前稿件详情不可用");
        // Some mobile details omit the collection itself. Only supplement that missing field.
        if(data.optLong("season_id")>0&&data.optJSONObject("ugc_season")==null){
            try{
                JSONObject extra=webGet("/x/web-interface/wbi/view","bvid",bv).getJSONObject("data");
                JSONObject season=extra.optJSONObject("ugc_season");
                if(bv.equalsIgnoreCase(Clip.field(extra,"bvid"))&&season!=null&&season.optLong("id")==data.optLong("season_id"))
                    data.put("ugc_season",season);
            }catch(IOException|JSONException unavailable){
                if(Thread.currentThread().isInterrupted())throw unavailable;
                // A missing optional catalogue should not prevent playing the mobile result.
            }
        }
        Clip c=Clip.parse(data);
        if(c==null)throw new Problem("当前稿件详情不可用");
        long ep=PlaybackPolicy.episode(Clip.field(data,"redirect_url"));
        if(ep>0){c.episodeId=ep;c.uri=PlaybackPolicy.url(ep);}
        else c.collection=VideoCollection.parse(data);
        return c;
    }
    static List<Clip> related(String bv)throws Exception{
        return clips(get("/x/web-interface/archive/related?bvid="+Uri.encode(bv)).optJSONArray("data"),0);
    }
    static List<String> trends()throws Exception{
        JSONObject d=get("https://app.bilibili.com/x/v2/search/trending/ranking?limit=10").getJSONObject("data");
        return words(d.optJSONArray("list"),"keyword");
    }
    static List<String> suggest(String term)throws Exception{
        JSONObject mobile=MobileData.data(MobileQuery.SUGGEST,"term",term,"keyword",term);
        return words(mobile==null?null:mobile.optJSONArray("list"),"keyword");
    }
    static List<String> words(JSONArray a,String key){
        List<String> r=new ArrayList<>();if(a!=null)for(int i=0;i<a.length();i++){
            String w=Clip.field(a.optJSONObject(i),key).trim();if(!w.isEmpty()&&!r.contains(w))r.add(w);
        }return r;
    }
    static SearchResults search(String term,int kind,int page,String filters)throws Exception{
        String path=kind==0?"/x/v2/search?":"/x/v2/search/type?type="+SearchResults.TYPES[kind]+"&";
        String url=APP+path+"keyword="+Uri.encode(term)+"&pn="+page+"&ps=20"
            +"&build="+Constants.APP_BUILD+"&mobi_app="+Constants.APP_MOBILE+"&platform=android&highlight=1"+filters;
        SearchResults out=SearchResults.parse(get(url).getJSONObject("data"),kind,page,term);
        if(kind==0&&page==1&&filters.isEmpty())out.prioritize(term);
        return out;
    }
    static List<Clip> uploads(long mid,int size)throws Exception{
        JSONObject app=MobileData.archives(mid,0,size,false);
        if(app==null)throw new Problem("未取得投稿列表");
        return MobileData.videos(app.optJSONArray("item"),mid);
    }
    static Clip resolveShort(String link)throws Exception{
        if(!link.matches("https://b23\\.tv/[A-Za-z0-9]{1,32}"))throw new Problem("短链接无效");
        HttpURLConnection h=(HttpURLConnection)new URL(link).openConnection();
        try{
            h.setInstanceFollowRedirects(false);h.setRequestMethod("HEAD");
            h.setConnectTimeout(6000);h.setReadTimeout(6000);int status=h.getResponseCode();
            if(status>=300&&status<400){
                String url=h.getHeaderField("Location");
                if(url!=null&&domain(Uri.parse(url).getHost(),"bilibili.com")){
                    Uri video=Uri.parse(url);
                    if("https".equals(video.getScheme())&&video.getUserInfo()==null&&video.getPort()==-1&&video.getPath()!=null
                            &&video.getPath().matches("/(?:video/BV[0-9A-Za-z]{10}|bangumi/play/ep[1-9][0-9]{0,17})/?")){
                        Clip c=Clip.fromInput(url);if(c!=null)return c;
                    }
                }
            }
            throw new Problem("短链接未指向有效视频");
        }finally{h.disconnect();}
    }
    static String online(String bv,long cid)throws Exception{
        String s=get("/x/player/online/total?bvid="+Uri.encode(bv)+"&cid="+cid).getJSONObject("data").optString("total","");
        return s.matches("[0-9.万亿+]{1,12}")?s+"人正在看":"";
    }
    static String topic(String bv)throws Exception{
        JSONArray items=get("/x/tag/archive/tags?bvid="+Uri.encode(bv)).getJSONArray("data");
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            if(item!=null&&item.optInt("type")==4)return Clip.field(item,"tag_name");
        }
        return "";
    }
}
