package dev.qingying.viewer;

import java.io.*;
import org.json.*;
import static dev.qingying.viewer.CommunityRpc.*;

final class MobileVideo {
    private MobileVideo(){}

    /** All four viewer flags come from the same video and the same verified session. */
    static final class Status {
        boolean liked,favorite,following;
        int coins;
    }
    static Status status(Session viewer,long aid,String bv)throws IOException{
        if(aid<=0)throw new IllegalArgumentException();
        ByteArrayOutputStream request=new ByteArrayOutputStream();
        if(bv.isEmpty())integer(request,1,aid);else string(request,2,bv);
        return decodeStatus(VIDEO_STATUS.read(viewer,request.toByteArray()),aid);
    }
    static Status decodeStatus(byte[] data,long aid)throws IOException{
        Status result=new Status();long received=0;boolean found=false;
        Proto in=new Proto(data);
        while(in.next()){
            if(in.field==2){
                Proto arc=in.child();
                while(arc.next())if(arc.field==1)received=arc.number;
            }else if(in.field==3){
                Proto user=in.child();found=true;
                while(user.next())switch(user.field){
                    case 1->result.favorite=user.number==1;
                    case 2->result.liked=user.number==1;
                    case 3->result.coins=(int)user.number;
                    case 4->result.following=user.number==1;
                }
            }else if(in.field==8&&in.number!=0)throw new Bili.Problem("无法查询当前视频的互动状态");
        }
        if(!found||received!=aid)throw new Bili.Problem("未取得当前视频的互动状态");
        return result;
    }

    static JSONArray subtitles(Session viewer,long aid,long cid)throws IOException,JSONException{
        ByteArrayOutputStream request=new ByteArrayOutputStream();
        integer(request,1,aid);integer(request,2,cid);integer(request,3,1);
        return decodeSubtitles(CAPTIONS.read(viewer,request.toByteArray()));
    }
    static JSONArray decodeSubtitles(byte[] data)throws IOException,JSONException{
        Proto reply=new Proto(data);JSONArray rows=new JSONArray();
        while(reply.next())if(reply.field==3){
            Proto subtitle=reply.child();
            while(subtitle.next())if(subtitle.field==3){
                String name="",url="";
                Proto item=subtitle.child();
                while(item.next()){
                    if(item.field==4)name=item.text();
                    if(item.field==5)url=Clip.norm(item.text());
                }
                if(!name.isEmpty()&&!url.isEmpty())
                    rows.put(new JSONObject().put("lan_doc",name).put("subtitle_url",url));
            }
        }
        return rows;
    }
}
