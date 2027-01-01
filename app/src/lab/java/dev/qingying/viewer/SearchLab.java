package dev.qingying.viewer;

import org.json.JSONArray;
import org.json.JSONObject;

/** Deterministic HTTP payload checks. No network, accounts or stored search history. */
final class SearchLab {
    private static int checks;
    private static void check(boolean success,String label){
        if(!success)throw new AssertionError(label);checks++;
    }
    private static JSONObject card(String type,String title)throws Exception{
        return new JSONObject().put("goto",type).put("title",title);
    }
    static int verify()throws Exception{
        checks=0;
        sentPosts();
        mobileReplies();
        mobileEndpoints();
        longCatalogues();
        String catalogue="{\"code\":0,\"data\":{\"item\":[{\"param\":\"12\",\"title\":\"示例\",\"promo\":\""
            +"a".repeat(4200000)+"\"},{\"param\":\"13\",\"title\":\"末条\"}]}}";
        JSONObject parsed=ApiJson.read(new java.io.ByteArrayInputStream(catalogue.getBytes(java.nio.charset.StandardCharsets.UTF_8)),true);
        JSONArray cards=parsed.getJSONObject("data").getJSONArray("item");
        check(parsed.get("code") instanceof Integer&&cards.length()==2&&cards.getJSONObject(1).getString("title").equals("末条")
            &&!cards.getJSONObject(0).has("promo"),"Stream a large collection, discarding only irrelevant fields");
        LivePlaylistLab.verify();
        JSONObject host=card("author_new","<em>示例</em>频道").put("mid",77).put("roomid",51)
            .put("live_status",1).put("archives",12).put("fans",15200).put("cover","//i0.hdslb.com/a");
        JSONObject video=card("av","示例 第1期").put("param","170001").put("duration","02:20").put("play",117);
        host.put("av_items",new JSONArray().put(video));
        JSONObject all=new JSONObject().put("item",new JSONArray().put(host).put(card("av","不相关").put("param",123)).put(video))
            .put("next","2").put("extra_word_list",new JSONArray().put("全部").put("电视").put("电视"));
        SearchResults out=SearchResults.parse(all,0,1,"示例");out.prioritize("示例");
        check(out.entries.size()==3&&out.entries.get(0).clip.bv.equals("BV17x411w7KC"),"First video / identity");
        check(out.entries.get(0).clip.duration==140&&out.entries.get(0).clip.views==117,"Mobile duration and views");
        SearchResults.Entry user=out.entries.get(1);
        check(user.clip.author.equals("示例频道")&&user.broadcast.aid==51&&user.clip.mid==77,"Creator and live room");
        check(user.preview.size()==1&&user.preview.get(0).mid==77,"Preview credit");
        check(out.more&&out.refinements.size()==1,"Next page and unique refinements");
        for(int status:new int[]{0,2}){
            host.put("live_status",status);
            JSONObject users=new JSONObject().put("items",new JSONArray().put(host)).put("pages",1);
            check(SearchResults.parse(users,3,1,"示例").entries.get(0).broadcast==null,"Offline or replay shown live");
            check(SearchResults.parse(users,3,1,"zz999未匹配").entries.isEmpty(),"Suggested users when query did not match");
        }
        host.put("live_status",1).remove("roomid");
        check(SearchResults.parse(all,0,1,"示例").entries.get(0).broadcast==null,"Invalid room clickable");
        for(String marker:new String[]{"recommend_tips","hot_recommend"}){
            JSONObject recommended=new JSONObject().put("items",new JSONArray().put(card(marker,"无匹配")).put(card("bangumi","推荐").put("season_id",22)));
            SearchResults empty=SearchResults.parse(recommended,1,1,"示例");
            check(empty.entries.isEmpty()&&!empty.more,"Recommendations leaked");
        }
        JSONObject fallback=new JSONObject().put("item",new JSONArray().put(video)).put("next",2);
        check(SearchResults.parse(fallback,0,1,"找不到这个名字").entries.isEmpty(),"Unmarked recommendations");
        check(SearchResults.parse(fallback.put("result_is_recommend",1),0,1,"示例").entries.isEmpty(),"Recommendation flag");
        JSONObject online=card("live_room","直播示例").put("roomid",23).put("mid",91).put("live_status",1).put("name","甲");
        JSONObject replay=card("live_room","回放示例").put("roomid",15).put("mid",33).put("live_status",2);
        JSONArray rows=new JSONArray().put(replay).put(online);
        SearchResults rooms=SearchResults.parse(new JSONObject().put("items",rows).put("pages",2),2,1,"示例");
        check(rooms.entries.get(0).broadcast==null&&rooms.entries.get(1).broadcast.aid==23&&rooms.more,"Room state");
        rows.put(online);
        LiveFollows live=new LiveFollows(new JSONObject().put("list",rows).put("live_count",1),false);
        check(live.count==1&&live.rooms.size()==1&&live.rooms.get(0).mid==91,"Live first, ignore duplicate and offline");
        JSONObject portal=new JSONObject().put("items",new JSONArray().put(new JSONObject().put("room_id",13).put("mid",34)));
        check(new LiveFollows(portal,true).rooms.size()==1,"Portal uses room_id");
        JSONObject main=new JSONObject().put("season_id",3).put("title","示例").put("styles",new JSONArray().put(new JSONObject().put("name","动画")));
        JSONObject episode=new JSONObject().put("cid",123).put("aid",170001).put("id",9).put("title","205").put("duration",150000);
        JSONObject block=new JSONObject().put("episodes",new JSONArray().put(episode));
        main.put("modules",new JSONArray().put(new JSONObject().put("style","positive").put("data",block))
            .put(new JSONObject().put("style","pugv").put("data",block)));
        check(MobileData.unpackSeason(main)&&main.getJSONArray("episodes").length()==1,"Episode module returned twice");
        SeasonPage.Info series=SeasonPage.Info.parse(Clip.season(main),main);
        check(series.meta.equals("动画")&&series.clips.size()==1&&series.clips.get(0).duration==150&&series.numberAt(0)==205,"Episode metadata");
        JSONArray episodes=new JSONArray();
        for(int i=213;i>0;i--)episodes.put(new JSONObject().put("cid",100+i).put("aid",170001)
            .put("id",5000+i).put("title",""+i).put("duration",120000));
        episodes.put(new JSONObject().put("id",8000).put("cid",9000).put("badge","预告"));
        episodes.getJSONObject(0).put("badge_info",new JSONObject().put("text","限免"));
        episodes.getJSONObject(1).put("badge","会员");
        JSONObject status=new JSONObject().put("progress",new JSONObject().put("last_ep_id",5205).put("last_time",19));
        JSONObject season=new JSONObject().put("season_id",42).put("title","示例").put("user_status",status).put("episodes",episodes);
        Clip card=Clip.season(season);card.episodeId=5213;
        SeasonPage.Info show=SeasonPage.Info.parse(card,season);
        check(show.anchorFor(card,true)==204&&show.clips.get(204).position==19,"Last watch outranks latest release, shared BV");
        check("限免".equals(show.clips.get(212).zone)&&"会员".equals(show.clips.get(211).zone)&&show.clips.get(210).zone.isEmpty(),"Badges from both API formats, no inferred access labels");
        check(show.group(204,false)==6&&show.group(204,true)==0,"Window around episode 205, both orders");
        VideoQueue picker=show.sequence("",5205);
        check(picker.count()==213&&picker.episodeCount()==214&&picker.currentEpisode()==204,"Main queue and preview card");
        picker.reversed=true;
        check(picker.displayPosition(204)==9&&picker.episodeAt(picker.displayPosition(0)).episodeId==8000
            &&picker.current().episodeId==5205,"Reverse without moving playback");
        check(EpisodePicker.title(picker.current())[0].equals("第 205 话"),"Episode number on the card");
        CacheSelection picks=new CacheSelection(picker.current(),picker);
        picks.update(c->true);
        check(!picks.canSubmit(80)&&picks.selected().isEmpty(),"No implicit download when opening the picker");
        picks.toggle(0);picks.toggle(204);
        check(picks.current==204&&picks.selected().size()==2,"Selections across episode groups");
        check(picks.canSubmit(80)&&!picks.canSubmit(0),"Selection requires a supported quality");
        picks.toggleAll();
        check(picks.all()&&picks.selected().size()==213&&picks.selected().get(212).episodeId==5213,"All main episodes without preview");
        picks.update(c->c.episodeId!=5205);
        check(picks.all()&&picks.selected().size()==212&&!picks.picked.get(204),"Skip queued or saved episode");
        picks.toggleAll();picks.toggle(204);
        check(picks.selected().isEmpty(),"Clear all, disabled entry");
        check(!picks.canSubmit(80)&&picks.eligible.cardinality()==212,"Clearing selection disables submission even with available episodes");
        picks.toggle(0);
        picks.update(c->false);
        check(!picks.canSubmit(80)&&picks.selected().isEmpty(),"Queue changes invalidate selection and disable submission");
        CacheSelection single=new CacheSelection(picker.current(),null);
        single.update(c->true);
        check(!single.canSubmit(80),"Single video also starts unselected");
        single.toggle(0);
        check(single.canSubmit(80)&&single.selected().size()==1,"Single selection enables explicit submission");
        single.toggle(0);
        check(!single.canSubmit(80)&&single.selected().isEmpty(),"Single deselection cannot submit");
        VideoQueue previewList=show.sequence("",8000);
        check(previewList.trailer()&&previewList.hasList()&&previewList.count()==1&&previewList.currentEpisode()==213,"Preview never auto-plays a main episode");
        check(picker.sameCatalogue(previewList)&&previewList.sameCatalogue(picker),"Preview and main episodes share the open picker");
        check(!picker.sameCatalogue(show.sequence("other",5205))&&!picker.sameCatalogue(null),"Do not reuse across accounts or standalone play");
        check(!picker.sameCatalogue(SeasonPage.Info.parse(card,season).sequence("",5205)),"Independent catalogues do not share selection");
        check(previewList.canChoose()&&!previewList.hasNext(),"Trailer can return to main list without a next shortcut");
        VideoQueue singleEpisode=VideoQueue.season("",java.util.Collections.singletonList(picker.current()),0);
        check(!singleEpisode.canChoose()&&!singleEpisode.hasNext(),"No controls for a one-episode queue");
        VideoQueue lastEpisode=show.sequence("",5213);
        check(lastEpisode.canChoose()&&!lastEpisode.hasNext()&&lastEpisode.hasPrevious(),"At last episode, keep selection but hide next");
        check(picker.canChoose()&&picker.hasNext(),"Middle episode has both shortcuts");
        JSONArray ugcEpisodes=new JSONArray()
            .put(new JSONObject().put("title","一").put("bvid","BV17x411w7KC").put("cid",99).put("cover_right_text","2天前"))
            .put(new JSONObject().put("title","二").put("bvid","BV17x411w7KC").put("cid",100).put("cover_right_text","04:34")
                .put("arc",new JSONObject().put("pubdate",1234567890L)));
        JSONObject ugc=new JSONObject().put("ugc_season",new JSONObject().put("id",8)
            .put("sections",new JSONArray().put(new JSONObject().put("episodes",ugcEpisodes))));
        VideoCollection collection=VideoCollection.parse(ugc);
        VideoQueue firstVideo=VideoQueue.collection("",collection,0),lastVideo=VideoQueue.collection("",collection,1);
        check(firstVideo.sameCatalogue(lastVideo)&&!firstVideo.sameCatalogue(picker),"Only reuse this video collection");
        check(firstVideo.canChoose()&&firstVideo.hasNext()&&lastVideo.canChoose()&&!lastVideo.hasNext(),"Collection shortcuts on first and last");
        check(collection.index(lastVideo.current())==1,"Collection videos with identical BV IDs retain their individual parts");
        check("2天前".equals(firstVideo.current().publishedText)&&lastVideo.current().publishedText.isEmpty()
            &&lastVideo.current().published==1234567890L,"Use mobile relative dates or a timestamp and never duplicate the duration");
        check(!firstVideo.sameCatalogue(VideoQueue.collection("other",collection,0)),"No reuse of collection across accounts");
        Clip partsClip=new Clip();partsClip.page=2;
        partsClip.episodes.add(new Clip.Part(10,1,45,"上"));partsClip.episodes.add(new Clip.Part(11,2,46,"下"));
        CacheSelection multi=new CacheSelection(partsClip,null);
        multi.update(c->true);multi.toggleAll();
        check(multi.current==1&&multi.selected().size()==2&&multi.selected().get(1).cid==11,"Select all ordinary video parts");
        Clip older=Clip.decode(picker.at(9).encode()),earlier=Clip.decode(picker.at(1).encode());
        Clip sameTitle=Clip.decode(older.encode());sameTitle.seasonId=52;
        java.util.List<Clip> downloaded=java.util.Arrays.asList(older,sameTitle,partsClip,earlier);
        java.util.List<OfflineCatalog.Group> folders=OfflineCatalog.groups(downloaded,0);
        check(folders.size()==3&&folders.get(0).items.get(0)==earlier&&folders.get(0).items.get(1)==older,"Season folders, numeric episode order");
        check(folders.get(0).matches("第2话")&&folders.get(1).season==52&&folders.get(2).season==0,"Season search and independent uploads");
        check(OfflineCatalog.groups(downloaded,42).size()==2&&OfflineCatalog.groups(downloaded,52).size()==1,"Play only the selected season");
        Clip savedA=Clip.decode(older.encode()),savedB=Clip.decode(earlier.encode());
        savedA.kind=savedB.kind="local";savedA.uri="file:///a.mp4";savedB.uri="file:///b.mp4";
        java.util.List<Clip> cached=java.util.Arrays.asList(savedA,savedB,partsClip);
        java.util.Set<String> checked=new java.util.HashSet<>(java.util.Arrays.asList(savedA.uri,savedB.uri,partsClip.uri));
        check(OfflineCatalog.selectedFiles(cached,checked,true).equals(cached.subList(0,2)),"Batch refresh updates only completed videos, including missing comments");
        checked.remove(savedA.uri);
        check(OfflineCatalog.selectedFiles(cached,checked,true).equals(java.util.Collections.singletonList(savedB)),"Refresh checked episodes only");
        checked.clear();
        check(OfflineCatalog.selectedFiles(cached,checked,true).isEmpty(),"No refresh without selected videos");
        check(java.util.Arrays.equals(VideoPage.actionOrder(older),new int[]{0,2,3,5,4})&&VideoPage.actionOrder(partsClip)[1]==1,"Episode download after favourite");
        JSONObject counts=new JSONObject().put("like",99).put("coin",20).put("favorite",10).put("share",0);
        JSONObject statInfo=new JSONObject().put("aid",10).put("cid",20).put("redirect_url",PlaybackPolicy.url(5010)).put("stat",counts.put("reply",42));
        EpisodeStats stats=EpisodeStats.parse(statInfo,5010,10,20);
        check(stats.likes==99&&stats.coins==20&&stats.favorites==10&&stats.shares==0,"Four episode counters including zero");
        check(EpisodeStats.resolve(0,0,0)==0&&EpisodeStats.resolve(-1,0,0)==-1,"Reported zero is different from an unavailable total");
        check(EpisodeStats.resolve(20,1,1)==21&&EpisodeStats.resolve(-1,0,1)==1,"Keep a successful reaction while counts load");
        check(EpisodeStats.parse(statInfo,5011,10,20)==null,"Ignore another episode's counters");
        check(stats.replies==42&&EpisodeStats.parse(statInfo,5010,10,21)==null,"Mobile view matches archive and part and supplies reply count");
        JSONObject op=new JSONObject().put("start",15).put("end",141).put("clipType","CLIP_TYPE_OP");
        JSONObject ed=new JSONObject().put("start",1146).put("end",1235).put("clipType","CLIP_TYPE_ED");
        JSONObject timing=new JSONObject().put("clip_info_list",new JSONArray().put(op).put(ed));
        EpisodeSkips marks=EpisodeSkips.read(timing);
        check(marks.at(14999,1261290)==null&&marks.at(15000,1261290).end==141000&&marks.at(141000,1261290)==null,"Opening boundaries preserve cold open");
        long[] nodes=Chapters.NONE.nodes(marks,1261290);
        check(java.util.Arrays.equals(nodes,new long[]{15000,141000,1146000,1235000}),"Opening and ending markers preserve bonus scene");
        check(Chapters.NONE.count(1261290)==0,"Opening and ending are dots only, never chapters");
        check(!marks.op.valid(141000)&&!marks.ed.valid(1150000)&&!marks.ed.valid(0)&&marks.ed.valid(1234500)
                &&Chapters.NONE.nodes(marks,1234500)[3]==1234500,"Hide impossible ranges and clamp rounding differences at the track edge");
        JSONArray segments=new JSONArray()
            .put(new JSONObject().put("from",67).put("to",124).put("content","第二段").put("imgUrl","//i0.hdslb.com/cover.jpg"))
            .put(new JSONObject().put("from",0).put("to",67).put("content","第一段"))
            .put(new JSONObject().put("from",67).put("to",130))
            .put(new JSONObject().put("from",130.5).put("to",120))
            .put(new JSONObject().put("from",1235))
            .put(new JSONObject().put("from",2000));
        Chapters cuts=Chapters.read(new JSONObject().put("view_points",segments));
        check(cuts.count(1261290)==3&&cuts.index(66999)==0&&cuts.index(67000)==1&&cuts.end(1,1261290)==124000,"Ordered, unique chapter times");
        check(cuts.titles[1].equals("第二段")&&cuts.covers[1].equals("https://i0.hdslb.com/cover.jpg"),"Chapter titles and covers");
        check(java.util.Arrays.equals(cuts.nodes(marks,1261290),new long[]{15000,67000,141000,1146000,1235000}),"Merge shared dots without adding chapters");
        check(cuts.index(67001)==1&&cuts.starts[1]==67000&&cuts.end(2,1261290)==1261290,"Chapter entry and final time bounded by media duration");
        Clip disk=Clip.decode(savedA.encode());disk.chapters=cuts;
        check(Clip.decode(disk.encode()).chapters.end(1,1261290)==124000,"Offline chapter data stays in existing metadata");
        check(marks.at(1146000,1261290).end==1235000&&marks.at(1235000,1261290)==null,"Do not skip ending bonus scene");
        check(marks.at(1146000,1150000)==null&&marks.at(15000,-1)==null,"No wrong-duration seeks");
        EpisodeSkips.Playback seen=new EpisodeSkips.Playback();
        check(seen.behavior(marks.op,EpisodeSkips.AUTO)==EpisodeSkips.AUTO&&seen.behavior(marks.ed,EpisodeSkips.OFF)==EpisodeSkips.OFF,"Independent defaults and overrides");
        seen.skipped(marks.op);
        check(seen.behavior(marks.op,EpisodeSkips.AUTO)==EpisodeSkips.BUTTON&&seen.behavior(marks.ed,EpisodeSkips.AUTO)==EpisodeSkips.AUTO,"Allow rewind after automatic opening jump");
        seen.reset();
        check(seen.behavior(marks.op,EpisodeSkips.AUTO)==EpisodeSkips.AUTO&&seen.behavior(marks.ed,EpisodeSkips.BUTTON)==EpisodeSkips.BUTTON,"Replay re-arms automatic mode");
        Clip offline=Clip.decode(older.encode());offline.kind="local";offline.skips=marks;
        check(Clip.decode(offline.encode()).skips.at(20000,1261290).end==141000,"Offline metadata round-trip");
        check(EpisodeSkips.read(new JSONObject().put("skip",new JSONObject().put("ed",ed))).fallback(marks).op==marks.op,"Season fallback for missing opening");
        check(EpisodeSkips.read(new JSONObject().put("skip",new JSONObject().put("ed",op).put("op",ed)))==EpisodeSkips.NONE,"Overlapping or reversed sections rejected");
        check(EpisodeSkips.read(new JSONObject().put("skip",new JSONObject().put("op",new JSONObject().put("start",1).put("end",0))))==EpisodeSkips.NONE,"Invalid range ignored");
        check(EpisodeSkips.read(new JSONObject().put("clip_info_list",new JSONArray().put(new JSONObject().put("start",0).put("end",10))))==EpisodeSkips.NONE,"Unknown segment never triggers a jump");
        check(show.anchorFor(card,false)==-1,"No jump with resume disabled");
        show.progress(5030,119,120);
        check(show.anchorFor(card,true)==29&&show.nextAfterFinish()==-1,"Near end is still unfinished");
        show.progress(5030,120,120);
        check(show.anchorFor(card,true)==30&&show.group(30,false)==1&&show.group(30,true)==6,"Advance across window boundary");
        int nextIndex=show.anchorFor(card,true);
        check(show.startNext(card,nextIndex,true)&&VideoQueue.season("",show.clips,nextIndex).current().episodeId==5031,
            "Automatic playback queue starts from following episode");
        check(!show.startNext(card,nextIndex,false)&&!show.startNext(card,show.anchorFor(card,false),true),
            "Autoplay off only locates, resume off does neither");
        card.explicitPage=true;
        check(!show.startNext(card,nextIndex,true),"No autoplay when going back from player");
        check(show.anchorFor(card,true)==212,"Opening from player preserves selection");
        card.explicitPage=false;show.progress(5205,-1,0);
        check(show.nextAfterFinish()==205&&show.clips.get(205).episodeId==5206,"Cloud completion advances one main episode");
        show.progress(5213,-1,0);
        check(show.anchorFor(card,true)==212&&show.nextAfterFinish()==-1,"Final episode never advances to a trailer");
        check(!show.startNext(card,show.anchorFor(card,true),true),"Final episode is not reopened");
        show.progress(8000,30,30);
        check(show.anchorFor(card,true)==-1,"Trailer excluded from resume");
        show.progress(9600,-1,0);
        check(show.anchorFor(card,true)==-1,"Another season does not select a row");
        check(!MobileData.unpackSeason(new JSONObject().put("season_id",3)),"Missing episodes must use old format");
        JSONObject raw=new JSONObject().put("title","示例").put("bvid","BV17x411w7KC")
            .put("owner",new JSONObject().put("mid",91).put("name","甲"))
            .put("owner_ext",new JSONObject().put("fans",102).put("arc_count","98视频")
                .put("live",new JSONObject().put("roomid",23)));
        Clip source=Clip.parse(raw);
        check(source.checkBroadcast&&source.creatorStats.endsWith("98视频"),"Formatted upload count");
        JSONObject broadcast=new JSONObject().put("roomid",23).put("liveStatus",1);
        JSONObject profile=new JSONObject().put("live",broadcast);
        check(MobileData.broadcast(profile,source).aid==23,"Video links to the live room");
        broadcast.put("liveStatus",2);
        check(MobileData.broadcast(profile,source)==null,"A room number alone is not live");
        broadcast.put("liveStatus",1).put("mid",92);
        check(MobileData.broadcast(profile,source)==null,"Wrong creator in room");
        friends();
        savedChanges();
        liveHistory();
        hostAndScroll();
        check(CreatorCategories.reveal(32,60,165,300,9)==32,"Visible category does not jump");
        check(CreatorCategories.reveal(900,9,55,300,9)==0,"Return to first category");
        int x=CreatorCategories.reveal(0,1880,1980,315,9);
        check(x<1880&&x+315>1980,"Far selected category becomes visible");
        check(CreatorCategories.reveal(0,800,1500,300,9)==791,"Long category shows its beginning");
        return checks;
    }
    private static void longCatalogues()throws Exception{
        JSONArray rows=new JSONArray();
        for(int i=0;i<650;i++)rows.put(new JSONObject().put("season_id",i+1)
            .put("title","作品"+i).put("from",i).put("to",i+1));
        JSONObject data=new JSONObject().put("list",rows).put("view_points",rows);
        check(IndexPage.parseItems(data).size()==650,"No index list truncation");
        check(Chapters.read(data).count(650000)==650,"No chapter count truncation");
        String json="{\"data\":{\"id\":7645334502091238765,\"count\":1,\"time\":1.25,\"flag\":true,\"status\":null}}";
        JSONObject values=ApiJson.read(new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))).getJSONObject("data");
        check(values.get("id") instanceof Long&&values.getLong("id")==7645334502091238765L&&values.get("count") instanceof Integer
            &&values.getDouble("time")==1.25&&values.getBoolean("flag")&&values.has("status")&&values.isNull("status"),"Streamed JSON scalar types");
    }
    private static byte[] message(Object... fields){
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        for(int i=0;i<fields.length;i+=2){
            int field=(int)fields[i];Object v=fields[i+1];
            if(v instanceof Number number)CommunityRpc.integer(out,field,number.longValue());
            else CommunityRpc.bytes(out,field,v instanceof String text?text.getBytes(java.nio.charset.StandardCharsets.UTF_8):(byte[])v);
        }
        return out.toByteArray();
    }
    private static void mobileEndpoints()throws Exception{
        long now=System.currentTimeMillis()/1000,posted=now-12*60,peer=9876543210L;
        byte[] query=MobileArchive.request(peer,"示例",2,20);
        check(java.util.Arrays.equals(query,message(1,"示例",2,peer,3,2,4,20)),"Mobile archive page and user");
        byte[] arc=message(1,170001,7,"<em>示例</em>",8,posted,16,81,22,message(1,peer),
            23,message(2,100,3,6),26,23456789101L);
        byte[] item=message(1,arc,8,"11分钟前");
        VideoQueue.Batch batch=MobileArchive.decode(message(1,item,1,item,2,21),peer,"作者",1,20);
        check(batch.next&&batch.items.size()==1,"Deduplicate the archive without dropping pagination");
        Clip clip=batch.items.get(0);
        JSONObject vertical=new JSONObject().put("width",720).put("height",1280);
        JSONArray pages=new JSONArray().put(new JSONObject().put("cid",9).put("dimension",vertical))
            .put(new JSONObject().put("cid",10).put("dimension",new JSONObject(vertical.toString()).put("rotate",90)));
        JSONObject view=new JSONObject().put("pages",pages).put("ugc_season",new JSONObject().put("unused",new JSONArray().put(7)))
            .put("bvid",clip.bv);
        byte[] json=new JSONObject().put("data",view).put("code",0).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        check(ApiJson.orientation(new java.io.ByteArrayInputStream(json),clip.bv,9)==2
            &&ApiJson.orientation(new java.io.ByteArrayInputStream(json),clip.bv,10)==1
            &&ApiJson.orientation(new java.io.ByteArrayInputStream(json),clip.bv,11)==0
            &&ApiJson.orientation(new java.io.ByteArrayInputStream(json),"BV0000000000",10)==0,"Orientation matches the requested video and part");
        check("BV17x411w7KC".equals(clip.bv)&&clip.mid==peer&&"作者".equals(clip.author)
            &&clip.cid==23456789101L&&"示例".equals(clip.title)&&clip.views==100&&clip.dm==6,"Mobile archive metadata");
        check(!MobileArchive.decode(message(1,item,2,21),peer,"作者",2,20).next
            &&MobileArchive.decode(message(2,0),peer,"作者",1,20).items.isEmpty(),"Last and empty archive pages");
        JSONArray items=new JSONArray();
        for(int i=0;i<21;i++)items.put(new JSONObject().put("param",""+(170001+i)).put("title","投稿"+i)
            .put("first_cid",17000000000L+i).put("publish_time_text","1小时前").put("videos",2));
        java.util.List<Clip> videos=MobileData.videos(items,peer);
        VideoQueue.Batch last=CreatorFeed.collectionPage(videos,2);
        check(CreatorFeed.collectionPage(videos,1).next&&!last.next&&last.items.size()==1&&last.items.get(0).mid==peer
            &&last.items.get(0).cid==17000000020L&&last.items.get(0).parts==2
            &&"1小时前".equals(Cards.listTime(last.items.get(0),Cards.SUBSCRIPTION)),"Subscribed archive paging, first CID and publish label");
        clip.favoriteAt=now-7200;
        check("11分钟前".equals(Cards.listTime(clip,Cards.SEARCH))&&"2小时前".equals(Cards.listTime(clip,Cards.FAVORITE))
            &&"11分钟前".equals(Cards.listTime(clip,Cards.SUBSCRIPTION)),"Keep display label, favorite and publish dates distinct");
        clip.publishedText="";
        check("12分钟前".equals(Cards.listTime(clip,Cards.RELATED))&&Cards.listTime(clip,Cards.LATER).isEmpty()
            &&Cards.listTime(clip,Cards.HISTORY).isEmpty(),"Only convert dated lists");
        JSONObject feed=new JSONObject().put("pub_ts",posted).put("pub_time","12-26");
        check("12分钟前".equals(PostCard.posted(feed))&&"3小时前".equals(PostCard.posted(new JSONObject().put("pub_time","3小时前发布")))
            &&"12分钟前".equals(CommentTime.label(0,""+posted)),"Dynamic timestamps and text-only fallback");
        JSONObject notice=new JSONObject().put("reply_time",posted).put("like_time",now-7200).put("at_time",now-5)
            .put("time_at","2026-12-25 09:10:11");
        check("12分钟前".equals(InboxPage.sentAt(0,notice))&&"刚刚".equals(InboxPage.sentAt(1,notice))
            &&"2小时前".equals(InboxPage.sentAt(2,notice))&&"2026-12-25 09:10:11".equals(InboxPage.sentAt(3,notice)),
            "Each notification category must use its own field");
        byte[] state=message(2,message(1,clip.aid),3,message(1,1,2,1,3,2,4,1));
        MobileVideo.Status status=MobileVideo.decodeStatus(state,clip.aid);
        check(status.favorite&&status.following&&status.liked&&status.coins==2,"All viewer flags for this video");
        try{MobileVideo.decodeStatus(state,clip.aid+1);throw new AssertionError("Accepted another video");}
        catch(java.io.IOException expected){checks++;}
        check(Bili.likeRequest(clip.aid,true).endsWith("/x/v2/view/like?aid=170001&like=0")
            &&Bili.likeRequest(clip.aid,false).endsWith("&like=1"),"App like and undo use different action values");
        JSONArray subs=MobileVideo.decodeSubtitles(message(3,message(3,message(4,"中文",5,"//example.org/sub.json"),3,message(4,"无地址"))));
        check(subs.length()==1&&"https://example.org/sub.json".equals(subs.getJSONObject(0).getString("subtitle_url")),
            "Only expose complete mobile subtitle tracks");
        check(java.util.Arrays.equals(MobileChat.history(peer,99),message(1,peer,2,1,3,99,5,20,7,"1")),"Chat cursor");
        JSONObject history=MobileChat.messages(message(1,message(1,peer,2,1,5,1,6,"text",7,99,8,posted,11,Long.MAX_VALUE),
            1,message(1,peer,2,1,5,1,6,"withdrawn",12,1),1,message(2,2),2,1));
        JSONArray rows=history.getJSONArray("messages");
        check(history.getBoolean("has_more")&&rows.length()==2&&rows.getJSONObject(0).getLong("sender_uid")==peer
            &&Long.toString(Long.MAX_VALUE).equals(rows.getJSONObject(0).getString("msg_key"))
            &&rows.getJSONObject(1).getInt("msg_type")==5&&!rows.getJSONObject(1).has("content"),"Private chat pages and retraction");
        check(MobileChat.pinned(message(1,message(1,message(1,message(1,peer)),6,1)),peer)
            &&!MobileChat.pinned(new byte[0],peer),"Chat pin state");
        MobileChat.receipt(message(1,123));MobileChat.checkPin(new byte[0]);
        try{MobileChat.receipt(new byte[0]);throw new AssertionError("Unconfirmed send");}
        catch(java.io.IOException expected){checks++;}
        try{MobileChat.checkPin(message(2,1));throw new AssertionError("Unconfirmed pin");}
        catch(java.io.IOException expected){checks++;}
    }
    private static void mobileReplies()throws Exception{
        JSONObject event=new JSONObject().put("cmd","DANMU_MSG").put("info",
            new JSONArray().put(new JSONArray()).put("666").put(new JSONArray().put(42).put("同名")));
        check(LiveChat.Text.event(event,"42").own&&!LiveChat.Text.event(event,"41").own
            &&!LiveChat.Text.event(event,"").own,"Live ownership requires the sender account");
        byte[] creator=message(1,100,2,"示例",4,"//i.example.com/face",5,6,8,1);
        byte[] content=message(1,"@朋友 [表情]",7,message(1,"朋友",2,201),
            3,message(1,"[表情]",2,message(7,"//i.example.com/moving.gif",2,"https://i.example.com/img")),
            3,message(1,"[自定义]",2,message(7,"//i.example.com/custom.gif")),
            3,message(1,"[普通]",2,message(2,"//i.example.com/still.png")),9,message(1,"//i.example.com/pic"));
        byte[] org=message(1,101,2,"机构",4,"//i.example.com/org",6,1);
        byte[] child=message(2,81,5,101,6,78,7,78,12,content,13,org,14,message(23,"12分钟前发布"));
        byte[] root=message(1,child,2,78,5,100,9,8,10,31,11,1,12,content,13,creator,14,message(1,1,23,"1小时前发布",25,"位置"));
        byte[] page=message(1,message(4,0),2,root,3,message(16,99),4,root,14,root,20,message(1,"cursor"));
        JSONObject data=MobileReplies.decode(page,false,"");
        JSONObject row=data.getJSONArray("replies").getJSONObject(0);
        JSONObject icons=row.getJSONObject("content").getJSONObject("emote");
        check(Emotes.animation(icons.getJSONObject("[表情]")).equals("https://i.example.com/moving.gif")
            &&Emotes.read(icons).get("[表情]").still().equals("https://i.example.com/img"),"Animated and still URLs remain distinct");
        check(Emotes.animation(icons.getJSONObject("[自定义]")).endsWith("/custom.gif")
            &&Emotes.animation(icons.getJSONObject("[普通]")).isEmpty(),"Custom GIF and static-only emote");
        check(Emotes.animation(new JSONObject().put("gif_url","file:///bad")).isEmpty(),"Reject local emote");
        JSONObject face=icons.getJSONObject("[表情]");
        EmoteSource expectedFace=Emotes.read(icons).get("[表情]");
        JSONArray nodes=new JSONArray().put(new JSONObject().put("text","[表情]").put("emoji",face));
        check(expectedFace.equals(Emotes.nodes(nodes).get("[表情]")),"Post preserves both emote sources");
        JSONArray style=new JSONArray().put(13,face).put(15,new JSONObject()
            .put("extra",new JSONObject().put("emots",icons).toString()));
        check(expectedFace.equals(Emotes.live("[表情]",style).get("[表情]")),"Full live emote animation");
        check(expectedFace.equals(Emotes.live("弹幕[表情]",style).get("[表情]")),"Inline live emote animation");
        check(Emotes.animation(new JSONObject().put("url","//i0.hdslb.com/icon.WEBP?v=2"))
            .equals("https://i0.hdslb.com/icon.WEBP?v=2"),"Direct WebP with query string");
        JSONObject picture=new JSONObject().put("url","//i0.hdslb.com/a.png").put("gif_url","//i0.hdslb.com/b.gif");
        check(ChatPage.pictureUrl(picture).equals("https://i0.hdslb.com/b.gif"),"Chat prefers moving image");
        check(ChatPage.pictureUrl(picture.put("gif_url","file:///bad")).equals("https://i0.hdslb.com/a.png")
            &&ChatPage.pictureUrl(picture.put("url","https://hdslb.com.example.net/a")).isEmpty(),"Chat image fallback and host");
        check(CommentsView.isUploader(100,100)&&!CommentsView.isUploader(101,100)&&!CommentsView.isUploader(0,0),
            "Only a matching nonzero account gets an UP badge");
        check(CreatorAvatar.verification(row.getJSONObject("member"))==0,"Personal badge with proto3 default");
        check(CreatorAvatar.verification(row.getJSONArray("replies").getJSONObject(0).getJSONObject("member"))==1,
            "Organization badge in reply preview");
        byte[] plain=java.util.Arrays.copyOf(creator,creator.length+11);
        plain[creator.length]=6<<3;
        java.util.Arrays.fill(plain,creator.length+1,plain.length-1,(byte)0xff);
        plain[plain.length-1]=1; // int64 -1
        JSONArray other=MobileReplies.decode(message(2,message(13,plain),
            2,message(13,message(1,102,2,"未知",6,3)),2,message(13,message(1,103))),false,"").getJSONArray("replies");
        check(CreatorAvatar.verification(other.getJSONObject(0).getJSONObject("member"))==-1,
            "Unverified VIP has no badge");
        for(int i=1;i<other.length();i++)check(CreatorAvatar.verification(other.getJSONObject(i).getJSONObject("member"))
            ==CreatorAvatar.UNKNOWN,"Unknown verification or incomplete member has no badge");
        check(ReplyTarget.reply(row).equals("78")&&row.getJSONObject("member").getString("uname").equals("示例"),"Mobile author and exact id");
        check(row.getLong("like")==8&&row.getInt("action")==1&&row.getJSONObject("reply_control").has("location"),"Interaction state");
        check(row.getJSONObject("reply_control").getString("time_desc").equals("1小时前发布")
            &&row.getJSONArray("replies").getJSONObject(0).getJSONObject("reply_control").getString("time_desc").equals("12分钟前发布"),"Reply and nested time labels");
        check(row.getJSONObject("content").getJSONObject("at_name_to_mid").getString("朋友").equals("201")
            &&row.getJSONObject("content").getJSONObject("emote").has("[表情]")&&row.getJSONObject("content").getJSONArray("pictures").length()==1,
            "Mobile replies preserve mentions, emoji and pictures");
        check(data.getJSONObject("page").getLong("acount")==99&&data.getJSONObject("page").getString("next_offset").equals("cursor"),"Mobile pagination");
        check(MobileReplies.decode(page,false,"cursor").getJSONObject("page").getString("next_offset").isEmpty(),"Repeated cursor");
        JSONObject thread=MobileReplies.decode(message(1,message(4,1),3,root,8,message(1,"ignored")),true,"");
        JSONObject nested=thread.getJSONArray("replies").getJSONObject(0);
        check(Emotes.animation(nested.getJSONObject("content").getJSONObject("emote").getJSONObject("[表情]"))
            .equals("https://i.example.com/moving.gif"),"Animated thread emote");
        check(CreatorAvatar.verification(nested.getJSONObject("member"))==1,"Organization badge in thread");
        check(thread.getJSONObject("page").getString("next_offset").isEmpty()&&new ReplyTarget.Recipient(nested,row).root.equals("78")
            &&ReplyTarget.reply(nested).equals("81"),"DetailList end and recipient");
        JSONObject single=MobileReplies.decode(message(3,root,8,message(1,"extra")),true,"");
        check(new MobileReplies.ThreadPages(row).next(single).isEmpty(),"Complete thread ignores a trailing offset");
        JSONObject partial=MobileReplies.decode(message(3,message(1,child,11,2),8,message(1,"more")),true,"");
        MobileReplies.ThreadPages pages=new MobileReplies.ThreadPages(row);
        check("more".equals(pages.next(partial)),"Newer DetailList count keeps a real second page");
        JSONObject last=MobileReplies.decode(message(3,message(1,message(2,82)),8,message(1,"extra")),true,"more");
        check(pages.next(last).isEmpty(),"Stop once both distinct children arrived across pages");
        pages=new MobileReplies.ThreadPages(row);
        pages.next(partial);
        check(pages.next(partial).isEmpty(),"Repeated children do not keep a thread open");
        check(new MobileReplies.ThreadPages(row).next(MobileReplies.decode(
            message(3,message(11,5),8,message(1,"extra")),true,"")).isEmpty(),"Empty detail page stops");
        check(new MobileReplies.ThreadPages(row).next(last).isEmpty(),"Fallback to count in the parent preview");
        java.io.ByteArrayOutputStream compressed=new java.io.ByteArrayOutputStream();
        try(java.util.zip.GZIPOutputStream gzip=new java.util.zip.GZIPOutputStream(compressed)){gzip.write(page);}
        java.io.ByteArrayOutputStream wire=new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out=new java.io.DataOutputStream(wire);
        out.writeByte(1);out.writeInt(compressed.size());out.write(compressed.toByteArray());
        check(java.util.Arrays.equals(CommunityRpc.unframe(new java.io.ByteArrayInputStream(wire.toByteArray())),page),"Compressed gRPC");
        boolean rejected=false;
        try{CommunityRpc.unframe(new java.io.ByteArrayInputStream(new byte[]{0,127,-1,-1,-1}));}
        catch(java.io.EOFException expected){rejected=true;}
        check(rejected,"Reject a forged frame length without preallocation");
    }
    private static void sentPosts()throws Exception{
        LoginState account=new LoginState();
        account.confirm(account.begin(),true,"123","示例用户","",1);
        java.util.Map<String,String> disk=new java.util.HashMap<>();
        SentPosts recent=new SentPosts(account,k->disk.getOrDefault(k,"[]"),disk::put);
        String key="type=1&oid=15",id="7645334502091238765";
        JSONObject post=recent.comment(key,"","甲",new JSONObject().put("rpid_str",id));
        check(SentPosts.mine(post,"123")&&ReplyTarget.reply(post).equals(id),"Exact id on minimal reply receipt");
        check(recent.comment(key,"","乙",new JSONObject())==null,"No unconfirmed row");
        JSONObject server=new JSONObject().put("rpid_str",id).put("member",new JSONObject().put("mid","123"))
            .put("content",new JSONObject().put("message","甲")).put("like",4);
        JSONObject child=new JSONObject().put("rpid",89).put("content",new JSONObject().put("message","回复"));
        recent.comment(key,id,"乙",new JSONObject().put("reply",child));
        recent.reset();
        check(recent.comments(key,"").size()==1&&recent.comments(key,id).size()==1,"Reopen with isolated thread");
        check(recent.comments(key+"0","").isEmpty(),"Other episode");
        check(recent.merge(key,"",new JSONArray().put(server)).equals(java.util.List.of(server)),"Keep enriched remote reply once");
        check(recent.merge(key,id,new JSONArray().put(child)).size()==1,"Nested deduplication");
        DmPacket.Line first=recent.danmaku(21,0,"弹幕",new JSONObject().put("dmid_str",id));
        recent.danmaku(21,360000,"下一段",new JSONObject().put("dmid",2));
        recent.reset();
        var start=recent.segment(21,1,java.util.Collections.emptyList());
        check(start.size()==1&&start.get(0).ms==0&&start.get(0).own&&SentPosts.same(first,start.get(0)),"Zero-time replay");
        check(recent.segment(21,2,java.util.Collections.emptyList()).size()==1,"Adjacent segments");
        check(recent.segment(22,1,java.util.Collections.emptyList()).isEmpty(),"Different CID");
        DmPacket.Line remote=new DmPacket.Line();remote.id=id;remote.text="弹幕";
        check(recent.segment(21,1,java.util.List.of(remote)).size()==1&&remote.own,"Server id supersedes echo");
        remote.own=false;remote.id="";
        check(!SentPosts.same(remote,first),"Identical anonymous text cannot claim authorship");
        account.confirm(account.begin(),true,"456","另一用户","",1);
        check(recent.comments(key,"").isEmpty()&&recent.segment(21,1,java.util.Collections.emptyList()).isEmpty(),"Scoped per account");
        account.reset();
        check(recent.comment(key,"","甲",server)==null&&recent.danmaku(21,0,"弹幕",null)==null,"Guest has no receipts");
        account.confirm(account.begin(),true,"123","示例用户","",1);
        String k="recent.posts.123";JSONArray rows=new JSONArray(disk.get(k));
        for(int i=0;i<rows.length();i++)rows.getJSONObject(i).put("time",1);
        disk.put(k,rows.toString());
        check(recent.comments(key,"").isEmpty()&&disk.get(k)==null,"Expired receipts purged");
    }
    private static void hostAndScroll()throws Exception{
        JSONObject row=new JSONObject().put("id",77).put("uid",10).put("official_verify",0);
        Clip room=Clip.room(row);
        check(room.verification==0&&Clip.decode(room.encode()).verification==0,"Keep personal live badge on open");
        check(Clip.room(row.put("official_verify","1")).verification==1,"Numeric organization badge");
        check(Clip.room(row.put("official_verify",-1)).verification==-1,"No lightning on unverified host");
        check(Clip.room(row.put("official_verify",3)).verification==CreatorAvatar.UNKNOWN,"Ignore unknown types");
        JSONObject official=new JSONObject().put("role",1);
        JSONObject base=new JSONObject().put("uname","主播").put("official_info",official);
        JSONObject data=new JSONObject().put("room_info",new JSONObject().put("uid",42))
            .put("anchor_info",new JSONObject().put("base_info",base));
        LiveHost host=LiveHost.parse(data);
        check(host!=null&&!host.apply(room)&&room.mid==10&&room.verification==0,"Do not borrow another host's badge");
        Clip incomplete=Clip.room(new JSONObject().put("room_id",78));
        check(host.apply(incomplete)&&incomplete.mid==42&&incomplete.verification==1&&"主播".equals(incomplete.author),
            "Room-only link resolves the broadcaster and badge");
        check(LiveHost.parse(data.put("room_info",new JSONObject()))==null,"Never use room ID as creator UID");
        int top=615,previous=top;boolean smooth=true;
        for(int step=0;step<=1600;step++){
            int y=800-Math.abs(step-800),screen=top+CreatorPage.pinnedTranslation(y,top)-y;
            smooth&=screen==Math.max(0,top-y)&&Math.abs(previous-screen)<=1;
            previous=screen;
        }
        check(smooth&&previous==top,"Tabs pin and return without jumping during a continuous drag");
    }
    private static void friends()throws Exception{
        JSONArray tags=new JSONArray("[{\"tagid\":0},{\"tagid\":8,\"name\":\"音乐\"},{\"tagid\":-10,\"count\":3},{\"tagid\":6,\"name\":\"摄影\"},{\"tagid\":-2},{\"tagid\":8,\"name\":\"音乐\"}]");
        java.util.List<FriendApi.Group> groups=FriendApi.groups(tags);
        check(groups.size()==4&&groups.get(0).id==-10&&groups.get(0).count==3&&groups.get(3).id==0,"System groups and duplicates");
        check(FriendApi.ids(FriendGroups.order(groups)).equals("8,6"),"Only custom groups can be sorted");
        java.util.Collections.swap(groups,1,2);
        check(FriendApi.ids(FriendGroups.order(groups)).equals("6,8"),"Reordered tags");
        JSONObject relation=new JSONObject().put("tag",new JSONArray("[0,6,6,-2,8]")).put("special",1);
        check(FriendApi.ids(FriendApi.memberships(relation)).equals("6,8,-10"),"Special and multiple groups");
        check(FriendApi.ids(FriendApi.memberships(new JSONObject())).equals("0"),"Default group");
        JSONObject raw=new JSONObject().put("mid",11).put("uname","甲").put("attribute",2);
        check(CreatorAvatar.verification(raw.put("vip",new JSONObject().put("status",1)))==CreatorAvatar.UNKNOWN,"VIP alone is not verified");
        JSONObject verification=new JSONObject().put("type",0);
        raw.put("official_verify",verification);
        check(new FriendApi.Person(raw,false).verify==0,"Personal verification");
        check(CreatorAvatar.verification(new JSONObject().put("Official",new JSONObject().put("type",1)))==1,"Organization verification");
        check(CreatorAvatar.verification(raw.put("official_verify",new JSONObject().put("type",-1)))==-1,"Explicit non-verified user");
        JSONObject mobile=new JSONObject().put("type",0).put("desc","讲师").put("splice_title","bilibili UP主认证：讲师");
        JSONObject creator=new JSONObject().put("official_verify",mobile);
        check("bilibili UP主认证：讲师".equals(CreatorPage.verificationText(creator)),"Use full platform verification label");
        mobile.put("type",1).put("splice_title","bilibili机构认证-企业：示例");
        check("bilibili机构认证-企业：示例".equals(CreatorPage.verificationText(creator)),"Organization category preserved");
        check(CreatorPage.verificationText(new JSONObject().put("Official",new JSONObject().put("type",1)
            .put("title","机构说明"))).equals("机构说明"),"Web profile fallback");
        mobile.put("type",-1);
        check(CreatorPage.verificationText(creator).isEmpty()&&CreatorPage.verificationText(null).isEmpty(),"No stale verification row");
        Clip detail=Clip.parse(new JSONObject().put("title","Test").put("bvid","BV1xx411c7mD")
            .put("owner_ext",new JSONObject().put("official_verify",verification)));
        check(detail!=null&&Clip.decode(detail.encode()).verification==0,"Owner verification survives opening the video");
        FriendApi.Person fan=new FriendApi.Person(raw,true);
        check(!FriendApi.followed(fan.attribute),"Non-mutual fan can be followed back");
        check(FriendApi.followed(new FriendApi.Person(raw,false).attribute),"Already following");
        check(new FriendApi.Person(raw.put("attribute",6),true).attribute==6,"Mutual fan");
        JSONObject room=new JSONObject().put("uid",18).put("live_status",1).put("room_id",99);
        fan.room(room);check(fan.live==null,"Reject a different user's room");
        fan.room(room.put("uid",11).put("live_status",2));check(fan.live==null,"No live label for replay");
        fan.room(room.put("live_status",1));check(fan.live!=null&&fan.live.mid==11&&fan.live.aid==99,"Match room to fan");
        JSONArray list=new JSONArray();
        for(int i=0;i<30;i++)list.put(raw);
        check(new FriendApi.Batch(list,31,1,false).more,"Second page required");
        check(!new FriendApi.Batch(list,30,1,false).more,"Full final page");
        check(!new FriendApi.Batch(null,-1,1,false).more,"Empty group");
        JSONArray pair=new JSONArray().put(raw).put(new JSONObject().put("mid",12).put("uname","乙"));
        FriendApi.Batch recent=new FriendApi.Batch(pair,2,1,false);
        JSONObject rooms=new JSONObject().put("12",room.put("uid",12));
        recent.broadcasts(rooms,false);
        check(recent.users.get(0).mid==11,"Follow date order stays stable");
        recent.broadcasts(rooms,true);
        check(recent.users.get(0).mid==12&&recent.users.get(0).live!=null,"Live room pinned in visits");
        recent.broadcasts(new JSONObject(),true);
        check(recent.users.get(0).live==null,"No stale live badge");
        FriendApi.Changes changes=new FriendApi.Changes();
        long[] counts={5,19,2};
        changes.confirm(11,7,counts,100);
        check(counts[2]==1&&counts[1]==19&&counts[0]==5,"Confirmed removal changes only fans");
        FriendApi.Batch stale=new FriendApi.Batch(pair,2,1,true);
        check(changes.reconcile(stale,true,110)==1&&stale.users.size()==1&&stale.users.get(0).mid==12,"Remove fan from late reply");
        check(changes.total(2,counts,2,111)==1&&changes.total(1,counts,20,111)==20,"Ignore only stale affected counter");
        check(changes.reconcile(new FriendApi.Batch(new JSONArray().put(pair.get(1)),1,1,true),true,112)==1,"No double decrement");
        changes.reconcile(recent,false,113);
        check(recent.users.size()==2&&recent.users.get(1).attribute==2,"Removing mutual does not unfollow");
        changes.confirm(12,1,counts,120);
        changes.reconcile(stale,true,121);
        check(counts[1]==20&&counts[2]==1&&stale.users.get(0).attribute==6,"Follow back updates mutual status and total");
        changes.confirm(12,2,counts,130);
        changes.reconcile(stale,true,131);
        check(counts[1]==19&&stale.users.get(0).attribute==0&&changes.attribute(12,132)==0,"Unfollow returns follow-back action");
        check(changes.reconcile(new FriendApi.Batch(pair,2,1,false),false,133)==1,"Stale following list");
        check(changes.reconcile(new FriendApi.Batch(pair,2,1,true),true,61000)==2
            &&changes.total(2,counts,2,61000)==2&&changes.attribute(12,61000)==null,"New follow after grace period");
        changes.confirm(11,7,counts,62000);changes.clear();
        check(changes.reconcile(new FriendApi.Batch(pair,2,1,true),true,62100)==2,"Account switch clears pending changes");
    }
    private static void liveHistory()throws Exception{
        JSONObject record=new JSONObject().put("history",new JSONObject().put("oid",30).put("business","live"))
            .put("title","直播间").put("view_at",1000).put("author_mid",55);
        Clip room=WatchRecords.read(record.put("live_status",0));
        check(room!=null&&"未开播".equals(room.badge),"Offline live history");
        check("未开播".equals(WatchRecords.read(record.put("live_status",2)).badge),"Replay is not live");
        check("直播中".equals(WatchRecords.read(record.put("live_status",1)).badge),"Live history");
        JSONObject online=new JSONObject().put("uid",55).put("room_id",30).put("live_status",1);
        check("直播中".equals(WatchRecords.liveBadge(room,online)),"Live status supersedes stored status");
        check("未开播".equals(WatchRecords.liveBadge(room,online.put("uid",42))),"Ignore another streamer");
        room.badge="直播";
        check("未开播".equals(WatchRecords.liveBadge(room,null)),"Normalize legacy text");
        room.badge="直播中";
        check("未开播".equals(WatchRecords.liveBadge(room,online.put("uid",55).put("live_status",0))),"Refresh when room goes offline");
    }
    private static void savedChanges()throws Exception{
        SavedChanges changes=new SavedChanges();
        Clip first=new Clip();first.aid=21;first.title="一";
        Clip second=new Clip();second.aid=22;second.title="二";
        java.util.List<Clip> items=new java.util.ArrayList<>();items.add(first);
        changes.record(10,22,2,second,100);
        changes.apply(10,items,101);changes.apply(10,items,102);
        check(items.size()==2&&items.get(0).favoriteId==22&&second.favoriteId==0,"Favorite added once without mutating the player");
        changes.record(10,22,2,null,110);
        changes.apply(10,items,111);
        check(items.size()==1&&items.get(0)==first,"Remove in same folder");
        items.add(second);changes.apply(11,items,112);
        check(items.size()==2,"Other folders are not affected");
        changes.apply(10,items,113);
        check(items.size()==1,"Old response cannot restore a removed favorite");
        changes.record(SavedChanges.LATER,21,2,null,120);
        changes.apply(SavedChanges.LATER,items,121);
        check(items.isEmpty(),"Remove from watch later");
        changes.record(SavedChanges.LATER,21,2,first,122);
        changes.apply(SavedChanges.LATER,items,123);
        check(items.size()==1&&items.get(0).favoriteId==0,"Re-add to watch later");
        items.clear();changes.apply(SavedChanges.LATER,items,40000);
        check(items.isEmpty(),"Temporary overrides expire");
        FavoriteSubscriptions.Item series=new FavoriteSubscriptions.Item(new JSONObject().put("type",21).put("id",101));
        FavoriteSubscriptions.Item folder=new FavoriteSubscriptions.Item(new JSONObject().put("type",11).put("id",101));
        java.util.List<FavoriteSubscriptions.Item> subs=new java.util.ArrayList<>();subs.add(folder);
        changes.subscriptions.confirm(series,true);changes.subscriptions.apply(subs,true);changes.subscriptions.apply(subs,true);
        check(subs.size()==2&&subs.get(0)==series,"Add subscription once");
        changes.subscriptions.confirm(series,false);changes.subscriptions.apply(subs,true);
        check(subs.size()==1&&subs.get(0)==folder,"Unsubscribing leaves same-ID folder intact");
        changes.clear();check(changes.subscriptions.state(series.key())==null,"Subscription state cleared on logout");
    }
}
