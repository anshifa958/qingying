package dev.qingying.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import static dev.qingying.viewer.CommunityRpc.*;

/** One-to-one messages and session pins. Listing messages must not acknowledge them. */
final class MobileChat {
    private MobileChat(){}

    static byte[] history(long peer,long before){
        if(peer<=0||before<0)throw new IllegalArgumentException();
        ByteArrayOutputStream req=new ByteArrayOutputStream();
        integer(req,1,peer);integer(req,2,1);
        if(before>0)integer(req,3,before);
        integer(req,5,20);string(req,7,"1");
        return req.toByteArray();
    }
    static JSONObject messages(byte[] data)throws IOException,JSONException{
        Proto packet=new Proto(data);
        JSONArray rows=new JSONArray();boolean more=false;
        while(packet.next()){
            if(packet.field==2){more=packet.number==1;continue;}
            if(packet.field!=1)continue;
            JSONObject row=new JSONObject();Proto msg=packet.child();
            while(msg.next()){
                switch(msg.field){
                    case 1->row.put("sender_uid",msg.number);
                    case 2->row.put("receiver_type",msg.number);
                    case 3->row.put("receiver_id",msg.number);
                    case 5->row.put("msg_type",msg.number);
                    case 6->row.put("content",msg.text());
                    case 7->row.put("msg_seqno",msg.number);
                    case 8->row.put("timestamp",msg.number);
                    case 11->row.put("msg_key",Long.toUnsignedString(msg.number));
                    case 12->row.put("msg_status",msg.number);
                }
            }
            if(row.optInt("receiver_type",1)!=1)continue;
            if(row.optInt("msg_status")==1)row.put("msg_type",5).remove("content");
            rows.put(row);
        }
        return new JSONObject().put("messages",rows).put("has_more",more);
    }
    static byte[] message(long sender,long peer,String device,long seconds,String text)throws Exception{
        if(sender<=0||peer<=0||sender==peer||seconds<=0)throw new IllegalArgumentException();
        String content=new JSONObject().put("content",text).toString();
        if(text.trim().isEmpty()||content.getBytes(StandardCharsets.UTF_8).length>2000)
            throw new Bili.Problem("消息为空或过长");
        ByteArrayOutputStream msg=new ByteArrayOutputStream(),req=new ByteArrayOutputStream();
        integer(msg,1,sender);integer(msg,2,1);integer(msg,3,peer);integer(msg,5,1);
        string(msg,6,content);integer(msg,8,seconds);integer(msg,12,0);integer(msg,16,1);
        bytes(req,1,msg.toByteArray());string(req,5,device);
        return req.toByteArray();
    }
    static void receipt(byte[] data)throws IOException{
        Proto in=new Proto(data);
        while(in.next())if((in.field==1||in.field==6)&&in.number!=0)return;
        throw new Bili.Problem("发送结果未确认，请刷新聊天记录核对");
    }
    // SessionUpdate, PinSession and UnpinSession share the same nested private session ID.
    static byte[] session(long peer){
        if(peer<=0)throw new IllegalArgumentException();
        ByteArrayOutputStream id=new ByteArrayOutputStream(),session=new ByteArrayOutputStream(),req=new ByteArrayOutputStream();
        integer(id,1,peer);bytes(session,1,id.toByteArray());bytes(req,1,session.toByteArray());
        return req.toByteArray();
    }
    static boolean pinned(byte[] data,long peer)throws IOException{
        Proto in=new Proto(data);
        while(in.next())if(in.field==1){
            Proto session=in.child();boolean on=false;long found=0;
            while(session.next()){
                if(session.field==6)on=session.number==1;
                if(session.field!=1)continue;
                Proto id=session.child();
                while(id.next())if(id.field==1){
                    Proto person=id.child();
                    while(person.next())if(person.field==1)found=person.number;
                }
            }
            if(found!=0&&found!=peer)throw new IOException("Unexpected chat");
            return on;
        }
        // A first conversation need not have a stored session yet.
        return false;
    }
    static void checkPin(byte[] data)throws IOException{
        Proto in=new Proto(data);
        while(in.next())if(in.field==2&&in.number!=0)throw new Bili.Problem("置顶失败，请检查置顶数量后重试");
    }
}
