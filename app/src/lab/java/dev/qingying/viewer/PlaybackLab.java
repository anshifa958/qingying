package dev.qingying.viewer;

import android.view.*;
import java.util.*;
import org.json.*;

/** Offline, synthetic metadata. This package has no network access. */
final class PlaybackLab {
    private final Lab lab;
    PlaybackLab(Lab lab){this.lab=lab;}
    private void check(boolean ok,String name){lab.check(ok,name);}
    private JSONObject episode(int id,String title,String badge,int section,long time)throws JSONException{
        return new JSONObject().put("id",id).put("cid",44000000000L+id).put("aid",id+400)
            .put("title",title).put("long_title","样本").put("duration",section==0?1230000:34000)
            .put("section_type",section).put("pub_time",time).put("badge",badge);
    }
    private void selection()throws Exception{
        JSONArray rows=new JSONArray();
        for(int i=1;i<=76;i++)rows.put(episode(i,""+i,"",0,i));
        for(int i=77;i<=124;i++)rows.put(episode(500+i,""+i,"预告",1,i));
        for(int i=77;i<=128;i++)rows.put(episode(i,""+i,"限免",0,i));
        for(int i=129;i<=176;i++)rows.put(episode(500+i,""+i,"预告",1,i));
        for(int i=129;i<=180;i++)rows.put(episode(i,""+i,"会员",0,i));
        for(int i=181;i<=205;i++)rows.put(episode(500+i,""+i,"预告",1,i));
        for(int i=181;i<=205;i++)rows.put(episode(i,""+i,"会员",0,i));
        rows.put(episode(706,"206","预告",1,206));
        check(rows.length()==327&&rows.getJSONObject(300).optInt("id")==705,"Reproduce mixed manifest");
        JSONArray separate=new JSONArray().put(episode(777,"定档预告","",1,30))
            .put(episode(778,"拍摄花絮","",1,300));
        Clip show=Lab.item(1);show.aid=100;
        JSONObject example=new JSONObject().put("episodes",rows).put("section",new JSONArray().put(
            new JSONObject().put("title","预告与花絮").put("type",1).put("episodes",separate)));
        SeasonPage.Info parsed=SeasonPage.Info.parse(show,example);
        check(parsed.clips.size()==205,"Trailer does not count");
        check(parsed.trailer!=null&&parsed.trailer.episodeId==706,"Latest actual trailer, not most recent bonus or largest ID");
        check(parsed.range(6,false).equals("181–205")&&parsed.range(0,true).equals("205–176"),"Main episode ranges");
        for(int n=1;n<=205;n++)check(parsed.clips.get(n-1).episodeId==n,"Regular episode order "+n);
        VideoQueue q=parsed.sequence("",205);
        check(q.index()==204&&q.count()==205&&!q.hasNext()&&q.hasPrevious(),"Full episode boundary");
        check(q.select(203)&&q.current().episodeId==204,"Previous full episode");
        VideoQueue preview=parsed.sequence("",706);
        check(preview.count()==1&&!preview.hasNext()&&!preview.hasPrevious(),"No trailer continuation");
        try{parsed.sequence("",705);throw new AssertionError("Older trailer in queue");}catch(Bili.Problem correct){check(true,"Old trailer omitted");}
        JSONArray mixed=new JSONArray().put(episode(2,"2","",0,2)).put(episode(1,"1","",0,1))
            .put(episode(3,"3","预告",0,3)).put(episode(4,"专访","",2,4));
        SeasonPage.Info sorted=SeasonPage.Info.parse(show,new JSONObject().put("episodes",mixed));
        check(sorted.clips.size()==2&&sorted.clips.get(0).episodeId==1&&sorted.trailer.episodeId==3,"Numeric order, badge-only preview and no interviews");
        JSONArray named=new JSONArray().put(episode(11,"第1期（上）","会员",0,2)).put(episode(12,"第1期（下）","",0,1));
        SeasonPage.Info variety=SeasonPage.Info.parse(show,new JSONObject().put("episodes",named));
        check(variety.clips.size()==2&&variety.clips.get(0).episode.startsWith("第1期（上）")&&variety.trailer==null,"Keep split programme order");
        JSONArray film=new JSONArray().put(episode(14,"片名","",0,3));
        SeasonPage.Info movie=SeasonPage.Info.parse(show,new JSONObject().put("episodes",film));
        check(movie.clips.size()==1&&movie.clips.get(0).episode.startsWith("片名"),"Movie name");
        check(Clip.fromInput("https://www.bilibili.com/bangumi/play/ep12345").episodeId==12345,"Direct PGC episode");
        check(Clip.fromInput("BV17x411w7KC?p=2").page==2,"Ordinary BV part");
    }
    void manifests()throws Exception{
        laterPages();
        String url="https://upos-test.solseed.cn/sample.mp4?x=abc%2B123&y=%3D";
        JSONObject part=new JSONObject().put("url",url).put("length",1218000);
        JSONObject full=new JSONObject().put("format","mp4").put("timelength",1218000)
            .put("quality",64).put("is_preview",0).put("is_drm",false).put("durl",new JSONArray().put(part))
            .put("accept_quality",new JSONArray().put(80).put(64).put(16))
            .put("last_play_cid",44559000000L).put("last_play_time",12000);
        Streams s=Streams.parseMp4(full,true,44559000000L);
        episodeLookups(full);
        videoDecoders();
        liveVariants();
        check(s.progressive&&s.videos.get(64).at(0).equals(url),"Provider media URL kept intact");
        check(s.advertised.size()==2&&s.advertised.contains(16)&&!s.advertised.contains(80),"Only advertised levels under granted cap");
        check(s.resumeMs==12000&&Streams.parseMp4(full,true,44559000001L).resumeMs==0,"Resume follows CID");
        for(String key:new String[]{"is_preview","is_drm","error_code","code"}){
            for(Object flag:new Object[]{1,"1",true}){
                if(flag instanceof Boolean&&key.endsWith("code"))continue;
                try{Streams.parseMp4(new JSONObject(full.toString()).put(key,flag),true,1);throw new AssertionError("Protected media allowed");}
                catch(Bili.Problem denied){check(true,"Rejected "+key);}
            }
        }
        JSONObject dash=new JSONObject().put("video",new JSONArray().put(new JSONObject()));
        JSONObject protectedEpisode=new JSONObject().put("is_drm",true).put("dash",dash);
        check(Streams.onlineAccess(protectedEpisode,true,true),"Online DRM goes to platform playback");
        check(!Streams.onlineAccess(full,true,true),"Ordinary video keeps its original player");
        for(int i=0;i<8;i++){
            try{
                switch(i){
                    case 0->Streams.checkAccess(protectedEpisode,true);
                    case 1->Streams.onlineAccess(protectedEpisode,true,false);
                    case 2->Streams.onlineAccess(new JSONObject(protectedEpisode.toString()).put("is_preview",1),true,true);
                    case 3->Streams.onlineAccess(new JSONObject(protectedEpisode.toString()).put("error_code",1),true,true);
                    case 4->Streams.onlineAccess(new JSONObject().put("is_drm",true),true,true);
                    case 5->Streams.onlineAccess(new JSONObject(protectedEpisode.toString()).put("rights",new JSONObject().put("is_preview",true)),true,true);
                    case 6->Streams.onlineAccess(new JSONObject().put("dash",new JSONObject().put("error_code",1)),true,true);
                    case 7->Streams.onlineAccess(new JSONObject().put("is_drm",true).put("dash",new JSONObject().put("video",new JSONArray())),true,true);
                }
                throw new AssertionError("Unexpected protected access "+i);
            }catch(Bili.Problem denied){check(true,"Protected playback guard "+i);}
        }
        part.put("length",180000);
        try{Streams.parseMp4(full,true,1);throw new AssertionError("Partial episode");}
        catch(Bili.Problem denied){check(true,"Reject short preview segment");}
    }
    private void videoDecoders(){
        Streams s=new Streams();
        Streams.Track avc=new Streams.Track(80,800,"avc1"),hevc=new Streams.Track(80,700,"hev1"),
            av1=new Streams.Track(80,600,"av01"),lower=new Streams.Track(64,900,"avc1");
        for(Streams.Track t:List.of(lower,av1,hevc,avc,new Streams.Track(80,500,"avc3"),
                new Streams.Track(80,500,"hvc1"),new Streams.Track(116,1200,"avc1")))s.rememberDecodable(t);
        s.variants.put(80,List.of(new Streams.Track(80,1000,"dvhe")));
        check(s.videos.get(80)==av1,"Phone starts with AV1 within the requested quality");
        Set<String> failed=new HashSet<>();
        check(s.decoderChoice(116,failed,true,t->true).id==116,"Higher quality AVC beats lower quality AV1");
        failed.add(av1.decoderKey());
        check(s.decoderChoice(80,failed,true,t->true)==hevc,"Same tier HEVC before cheaper AVC");
        check(s.decoderChoice(80,failed,false,t->t!=hevc&&!t.codec.equals("hvc1"))==avc,"Skip retired CDN");
        failed.add(hevc.decoderKey());
        check(s.decoderChoice(80,failed,true,t->true)==avc,"Skip both HEVC profiles after a failed decoder");
        failed.add(avc.decoderKey());
        check(s.decoderChoice(80,failed,false,t->true)==null,"No upgrade, downgrade or TV-only codec during renewal");
        check(s.decoderChoice(80,failed,true,t->true)==lower,"Lower actual quality after exhausting decoders");
        failed.add(lower.decoderKey());
        check(s.decoderChoice(80,failed,true,t->true)==null,"No decoder loop");
    }
    private void episodeLookups(JSONObject full)throws Exception{
        Clip clip=new Clip();clip.episodeId=12;clip.cid=44559000000L;
        int[] calls={0};
        JSONObject progress=new JSONObject().put("current_watch_progress",23500);
        JSONObject markers=new JSONObject().put("skip",new JSONObject().put("op",new JSONObject().put("start",0).put("end",12)));
        JSONObject ogv=new JSONObject().put("code",0).put("data",markers.put("video_info",full).put("watch_progress",progress));
        JSONObject business=new JSONObject().put("user_status",new JSONObject().put("watch_progress",progress));
        JSONObject second=new JSONObject().put("code",0).put("result",new JSONObject().put("video_info",full)
            .put("play_view_business_info",business));
        Streams first=EpisodePlayback.resolve(clip,true,api->{
            calls[0]++;check(api==EpisodePlayback.Api.WEB,"Web playurl first");
            return new JSONObject().put("code",0).put("result",full);
        });
        check(calls[0]==1&&first.resumeMs==12000,"Flat web manifest and single request");
        check(first.lookupInfo(64).equals("实际接口    WBI\n/pgc/player/web/playurl\n回落顺序    未回落"),"Only the winning path, no signed URL");
        calls[0]=0;
        Streams fallback=EpisodePlayback.resolve(clip,true,api->{
            calls[0]++;
            return api==EpisodePlayback.Api.WEB?new JSONObject().put("code",0).put("result",new JSONObject()):ogv;
        });
        check(calls[0]==2&&fallback.resumeMs==23500&&fallback.skips.op.end==12000,"OGV resume and opening");
        check(fallback.lookupInfo(64).equals("实际接口    WBI\n/ogv/player/playview\n回落顺序    Web → OGV"),"Real two-step lookup");
        calls[0]=0;
        Streams last=EpisodePlayback.resolve(clip,true,api->{
            calls[0]++;
            if(api==EpisodePlayback.Api.WEB)throw new Bili.PlaybackUnavailable("offline");
            if(api==EpisodePlayback.Api.OGV)return new JSONObject().put("code",-400);
            check(api==EpisodePlayback.Api.V2,"V2 last");
            return second;
        });
        check(calls[0]==3&&last.resumeMs==23500,"V2 normalized progress on incompatible OGV response");
        check(last.lookupInfo(64).equals("实际接口    WBI\n/pgc/player/web/v2/playurl\n回落顺序    Web → OGV → Web v2"),"Three-step lookup");
        check(first.lookupInfo(64).endsWith("未回落")&&last.lookupInfo(80).isEmpty(),"Independent openings and unreturned tiers");
        calls[0]=0;
        JSONObject broken=new JSONObject(full.toString()).put("format","unsupported");
        EpisodePlayback.resolve(clip,true,api->{
            calls[0]++;
            return api==EpisodePlayback.Api.WEB?new JSONObject().put("code",0).put("result",broken):ogv;
        });
        check(calls[0]==2,"Incompatible web format may use OGV");
        for(JSONObject error:new JSONObject[]{
            new JSONObject().put("code",-10403),new JSONObject().put("code",-101),new JSONObject().put("code",-352),
            new JSONObject().put("code",0).put("v_voucher","test"),
            new JSONObject().put("code",0).put("result",new JSONObject().put("cid",123)),
            new JSONObject().put("code",0).put("result",new JSONObject().put("episode_id",20)),
            new JSONObject().put("code",0).put("result",new JSONObject().put("not_playable_reason",new JSONObject().put("code",12))),
            new JSONObject().put("code",0).put("result",new JSONObject().put("video_info",new JSONObject().put("is_preview",1))),
            new JSONObject().put("code",0).put("result",new JSONObject().put("rights",new JSONObject().put("v_voucher","test")))}){
            calls[0]=0;
            try{EpisodePlayback.resolve(clip,false,api->{calls[0]++;return error;});throw new AssertionError("Expected refusal");}
            catch(Bili.Problem refused){check(calls[0]==1,"No replay on playback denial");}
        }
    }
    private static JSONObject variant(String type,int qn,int bandwidth)throws Exception{
        return new JSONObject().put("codec_name",type).put("current_qn",qn)
            .put("media_info",new JSONObject().put("width",1920).put("height",1080).put("realtime_avg_bw",bandwidth))
            .put("base_url","/test-"+type+".m3u8")
            .put("url_info",new JSONArray().put(new JSONObject().put("host","https://fixture.bilivideo.com").put("extra","")));
    }
    private void liveVariants()throws Exception{
        JSONArray entries=new JSONArray().put(variant("avc",400,400)).put(variant("hevc",400,600))
            .put(variant("av1",400,900)).put(variant("avc",250,200)).put(variant("av1",10000,1200));
        JSONObject format=new JSONObject().put("format_name","fmp4").put("codec",entries);
        JSONObject stream=new JSONObject().put("protocol_name","http_hls").put("format",new JSONArray().put(format));
        JSONObject room=new JSONObject().put("live_status",1).put("room_id",1).put("playurl_info",
            new JSONObject().put("playurl",new JSONObject().put("stream",new JSONArray().put(stream))));
        Streams phone=Streams.parseRoom(1,room,(codec,w,h)->w==1920&&h==1080);
        Streams guest=Streams.parseRoom(1,room,(codec,w,h)->false);
        guest.advertised.add(10000);
        Streams.LiveMenu guestMenu=guest.liveMenu(false,400);
        check(guestMenu.available().keySet().equals(Set.of(400,250))&&guestMenu.missing().equals(java.util.List.of(10000)),
            "Guest menu starts with decodable tracks only");
        check(guestMenu.verify((id,qn)->guest).equals(guestMenu.available()),"Missing original falls back without a duplicate label");
        check(guestMenu.verify((id,qn)->{throw new java.net.SocketTimeoutException();}).equals(guestMenu.available()),
            "A failed guest lookup leaves the active stream available");
        check(guestMenu.verify((id,qn)->phone).firstKey()==10000&&!guest.videos.containsKey(10000),
            "A newly confirmed original appears without replacing any playing URL");
        check(guest.liveMenu(true,400).available().containsKey(10000),"Guest casting can use a TV-only codec");
        phone.roomId=2;
        check(guestMenu.verify((id,qn)->phone).equals(guestMenu.available()),"Ignore other rooms");
        phone.roomId=1;
        Streams.Track av1=phone.videos.get(400);
        check(phone.label(400,true).equals("蓝光")&&phone.label(400,false).equals("1080P 蓝光"),
            "Only the menu expands a live tier with its actual dimensions");
        check(CastStreams.qualityOptions(phone,java.util.List.of(),400,true).get(400).equals("1080P 蓝光  转发"),
            "Cast adds only the relay suffix to the phone's full label");
        av1.height=720;
        check(phone.label(400,false).equals("蓝光"),"Do not claim one resolution when codecs disagree");
        av1.height=1080;
        check("av1".equals(av1.family()),"Live AV1 wins even at higher bandwidth");
        Set<String> failed=new HashSet<>();
        failed.add(av1.decoderKey());
        Streams.Track hevc=phone.decoderChoice(400,failed,true,t->true);
        check(hevc.id==400&&"hevc".equals(hevc.family()),"Live AV1 falls back to same tier HEVC");
        failed.add(hevc.decoderKey());
        Streams.Track avc=phone.decoderChoice(400,failed,true,t->true);
        check(avc.id==400&&"avc".equals(avc.family()),"Live HEVC falls back to same tier AVC");
        failed.add(avc.decoderKey());
        check(phone.decoderChoice(400,failed,true,t->true).id==250,"Drop only after all three codecs fail");
        check("hevc".equals(Streams.parseRoom(1,room,(codec,w,h)->"hevc".equals(codec)).videos.get(400).family()),"HEVC decoder only");
        Streams restricted=Streams.parseRoom(1,room,(codec,w,h)->false);
        check(!restricted.videos.containsKey(10000)&&restricted.castTiers().contains(10000)&&restricted.choices(400).size()==3,
            "TV retains codecs when phone has no decoder");
        java.util.List<CastStreams.Choice> options=new java.util.ArrayList<>();
        for(int id:restricted.castTiers())for(Streams.Track t:restricted.choices(id))
            options.add(new CastStreams.Choice(id,t.variant(),t.family(),CastStreams.rank(true,t,"hevc".equals(t.family())),()->null));
        CastStreams.sort(options,"");
        check(options.get(0).qn()==10000&&options.get(1).family().equals("av1")&&options.get(2).family().equals("hevc")
            &&options.get(3).family().equals("avc"),"Quality then codecs before device hints");
        options.remove(0);options.remove(0);
        check(options.get(0).qn()==400&&options.get(1).qn()==400&&options.get(2).qn()==250,"Use remaining same-quality codecs before downgrade");
        check(CastStreams.nextLiveLookup(restricted,10000)<0&&CastStreams.readyTiers(restricted,400).size()==2,
            "No live lookup when URLs for every lower tier are present");
        restricted.variants.remove(400);restricted.videos.remove(400);
        check(CastStreams.readyTiers(restricted,10000).equals(java.util.Collections.singleton(10000))
            &&CastStreams.nextLiveLookup(restricted,10000)==400,"Defer 2M until advertised 4M has been tried");
        int[] calls={0};
        Streams middle=restricted.castFallback(400,(id,qn)->{
            calls[0]++;check(id==1&&qn==400,"Fetch just the missing live tier");return phone;
        });
        check(calls[0]==1&&CastStreams.readyTiers(middle,400).iterator().next()==400,
            "Resume at 4M without retrying original");
        Streams timeout=restricted.castFallback(400,(id,qn)->{throw new java.net.SocketTimeoutException();});
        check(CastStreams.nextLiveLookup(timeout,400)<0&&CastStreams.readyTiers(timeout,400).contains(250),
            "A missing tier timing out still permits the existing lower stream");
        try{
            restricted.castFallback(400,(id,qn)->{throw new Bili.Problem("denied");});
            throw new AssertionError("Rejected live lookup continued");
        }catch(Bili.Problem denied){check(true,"Do not reuse a stale URL on authorization denial");}
    }
    private void laterPages()throws Exception{
        int[] reads={0};
        WatchLater.Pages pages=n->{
            reads[0]++;
            JSONArray rows=new JSONArray();
            for(int i=20*(n-1)+1;i<=Math.min(n*20,43);i++){
                Clip c=Lab.item(i);
                rows.put(new JSONObject().put("bvid",c.bv).put("aid",c.aid).put("title",c.title)
                    .put("duration",c.duration).put("progress",i==43?-1:12));
            }
            return new JSONObject().put("list",rows).put("count",43);
        };
        WatchLater query=new WatchLater("  示例  ",true,1);
        check("2".equals(query.fields(1).get("viewed"))&&"true".equals(query.fields(1).get("asc"))
            &&"示例".equals(query.fields(1).get("key")),"Remote watch-later query");
        VideoQueue.Batch first=query.read(1,pages);
        check(reads[0]==1&&first.items.size()==20&&first.next&&first.through==1,"Show first watch-later page immediately");
        VideoQueue.Batch end=query.read(3,pages);
        check(reads[0]==2&&end.items.size()==3&&!end.next&&end.through==3,"Last watch-later page");
        VideoQueue.Batch sorted=new WatchLater("",false,2).read(1,pages);
        check(reads[0]==5&&sorted.items.size()==43&&!sorted.next,"Duration sort loads all matches on demand");
        reads[0]=0;
        VideoQueue.Batch out=new VideoQueue.Batch();
        WatchLater.collect(pages,0,out);
        check(reads[0]==3&&out.items.size()==43&&!out.next,"All watch-later pages for local filters and queue");
        check(out.items.get(0).position==12&&out.items.get(42).position==660,"Completed and partial progress");
        reads[0]=0;
        check(WatchLater.collect(pages,Lab.item(21).aid,null)&&reads[0]==2,"Membership on page two");
        reads[0]=0;
        check(!WatchLater.collect(pages,Lab.item(44).aid,null)&&reads[0]==3,"Negative membership needs the entire list");
        check(!WatchLater.collect(p->new JSONObject().put("count",0).put("list",JSONObject.NULL),101,null),"Empty watch-later");
        try{
            WatchLater.collect(n->pages.read(1),999,null);
            throw new AssertionError("Repeated a page indefinitely");
        }catch(Bili.Problem stopped){check(true,"Watch-later stopped on repeated pages");}
    }
    private void folders(){
        MainActivity a=lab.a;
        boolean logged=a.account.logged;String user=a.lib.user,key="fav.folded.900001";
        boolean existed=a.lib.p.contains(key),old=a.lib.yes(key,false);
        a.account.logged=true;a.lib.user="900001";a.lib.option(key,false);
        SavedPage p=new SavedPage(a,Library.STAR,"我的收藏",false);
        try{
            View handle=(View)p.folderTitle.getParent();
            check(p.scroll.getVisibility()==View.VISIBLE&&handle.isClickable(),"Folder clickable");
            int stamp=p.serial;
            p.filter.setText("课");handle.performClick();
            check(p.out.getVisibility()==View.GONE&&a.lib.yes(key,false),"Tap folds");
            check(p.playAll.getVisibility()==View.GONE&&"展开收藏夹".contentEquals(handle.getContentDescription()),"Folded state announced");
            p.onForeground();
            check(p.out.getVisibility()==View.GONE,"Redraw does not open");
            SavedPage reopened=new SavedPage(a,Library.STAR,"我的收藏",false);
            check(reopened.out.getVisibility()==View.GONE,"Remember folded state");
            reopened.close();
            handle.performClick();
            check(p.out.getVisibility()==View.VISIBLE&&p.serial==stamp,"Unfold without refetch");
            check(p.filter.getText().toString().equals("课"),"Query survives fold");
            p.folders.addAll(Arrays.asList(11L,12L));
            p.folderNames.addAll(Arrays.asList("第一组","第二组"));p.folderSizes.addAll(Arrays.asList(2,9));
            p.folder=1;p.cloud.add(Lab.item(5));p.pg=3;p.more=true;p.draw();
            handle.performClick();p.draw();handle.performClick();
            check(p.pg==3&&p.more&&p.folder==1&&p.cloud.size()==1&&p.serial==stamp,"Cloud state survives collapse");
            check("第二组".contentEquals(p.folderTitle.getText()),"Folder selection preserved");
            a.account.logged=false;a.lib.user="";p.accountChanged();
            check(p.cloud.isEmpty()&&p.folders.isEmpty()&&p.filter.length()==0,"Account data survived sign-out");
            check(p.banner.getVisibility()==View.VISIBLE&&p.main.getVisibility()==View.GONE,"Local favorites visible to guest");
            SavedPage later=new SavedPage(a,Library.LATER,"稍后再看",false);
            try{
                check(later.banner.getVisibility()==View.VISIBLE&&later.main.getVisibility()==View.GONE,"Local watch later visible to guest");
            }finally{later.close();}
        }finally{
            p.close();a.account.logged=logged;a.lib.user=user;
            if(existed)a.lib.option(key,old);else a.lib.p.edit().remove(key).apply();
        }
    }
    void verify(){
        try{selection();manifests();folders();}catch(Exception e){throw new AssertionError(e);}
    }
}
