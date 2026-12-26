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
    private void manifests()throws Exception{
        String url="https://upos-test.solseed.cn/sample.mp4?x=abc%2B123&y=%3D";
        JSONObject part=new JSONObject().put("url",url).put("length",1218000);
        JSONObject full=new JSONObject().put("format","mp4").put("timelength",1218000)
            .put("quality",64).put("is_preview",0).put("is_drm",false).put("durl",new JSONArray().put(part))
            .put("accept_quality",new JSONArray().put(80).put(64).put(16))
            .put("last_play_cid",44559000000L).put("last_play_time",12000);
        Streams s=Streams.parseMp4(full,true,44559000000L);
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
        part.put("length",180000);
        try{Streams.parseMp4(full,true,1);throw new AssertionError("Partial episode");}
        catch(Bili.Problem denied){check(true,"Reject short preview segment");}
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
