package dev.qingying.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import org.json.*;
import static dev.qingying.viewer.CommunityRpc.*;

/** MainList and DetailList share ReplyInfo. Pagination uses an opaque server cursor. */
final class MobileReplies {
    private MobileReplies(){}
    static JSONObject read(Session actor,ReplyTarget t,JSONObject root,boolean hot,String offset)throws IOException,JSONException{
        boolean detail=root!=null;
        ByteArrayOutputStream request=new ByteArrayOutputStream();
        integer(request,1,Long.parseLong(t.oid));integer(request,2,t.type);
        if(detail)integer(request,3,Long.parseLong(ReplyTarget.reply(root)));
        integer(request,detail?7:9,hot?3:2);
        if(!offset.isEmpty()){
            ByteArrayOutputStream pagination=new ByteArrayOutputStream();
            bytes(pagination,2,offset.getBytes(StandardCharsets.UTF_8));
            bytes(request,detail?8:10,pagination.toByteArray());
        }
        byte[] data=(detail?THREAD:COMMENTS).read(actor,request.toByteArray());
        return decode(data,detail,offset);
    }
    static JSONObject decode(byte[] data,boolean detail,String offset)throws IOException,JSONException{
        Proto in=new Proto(data);
        JSONArray rows=new JSONArray(),pinned=new JSONArray();
        String next="";long count=-1;boolean end=false,valid=false;
        while(in.next()){
            int k=in.field;
            if(k==1){
                Proto cursor=in.child();valid=true;
                while(cursor.next())if(cursor.field==4)end=cursor.number!=0;
            }else if(!detail&&k==2){
                rows.put(item(in.child(),true));valid=true;
            }else if(!detail&&k==3){
                Proto subject=in.child();valid=true;
                while(subject.next())if(subject.field==16)count=subject.number;
            }else if(!detail&&(k==4||k==5||k==6||k==14)){
                pinned.put(item(in.child(),true));
            }else if(detail&&k==3){
                Proto parent=in.child();valid=true;
                while(parent.next()){
                    if(parent.field==1)rows.put(item(parent.child(),false));
                    else if(parent.field==11)count=parent.number;
                }
            }else if(k==(detail?8:20)){
                Proto cursor=in.child();
                while(cursor.next())if(cursor.field==1)next=cursor.text();
            }
        }
        if(!valid)throw new IOException("Missing reply list");
        JSONObject page=new JSONObject().put("next_offset",end||next.equals(offset)?"":next);
        if(count>=0)page.put(detail?"rcount":"acount",count);
        return new JSONObject().put("page",page).put("top_replies",pinned).put("replies",rows);
    }
    // DetailList may return a fresh offset even after the last child. Count only
    // distinct server replies, excluding the parent and locally inserted posts.
    static final class ThreadPages {
        private final HashSet<String> received=new HashSet<>();
        private long total;
        ThreadPages(JSONObject root){total=root.optLong("rcount",-1);}
        String next(JSONObject data){
            JSONObject page=data.optJSONObject("page");
            if(page==null)return "";
            total=page.optLong("rcount",total);
            int before=received.size();
            JSONArray rows=data.optJSONArray("replies");
            for(int i=0;rows!=null&&i<rows.length();i++){
                String id=ReplyTarget.reply(rows.optJSONObject(i));
                if(!id.isEmpty())received.add(id);
            }
            if(received.size()==before||total>=0&&received.size()>=total)return "";
            return Clip.field(page,"next_offset");
        }
    }
    private static JSONObject item(Proto in,boolean children)throws IOException,JSONException{
        JSONObject row=new JSONObject();JSONArray nested=new JSONArray();
        while(in.next()){
            switch(in.field){
                case 1:if(children)nested.put(item(in.child(),false));break;
                case 2:row.put("rpid_str",Long.toString(in.number));break;
                case 5:row.put("mid",Long.toString(in.number));break;
                case 6:row.put("root_str",Long.toString(in.number));break;
                case 7:row.put("parent_str",Long.toString(in.number));break;
                case 9:row.put("like",in.number);break;
                case 10:row.put("ctime",in.number);break;
                case 11:row.put("rcount",in.number);break;
                case 12:row.put("content",content(in.child()));break;
                case 13:row.put("member",member(in.child()));break;
                case 14:
                    Proto control=in.child();
                    JSONObject display=new JSONObject();
                    while(control.next()){
                        if(control.field==1)row.put("action",control.number);
                        if(control.field==23)display.put("time_desc",control.text());
                        if(control.field==25)display.put("location",control.text());
                    }
                    if(display.length()>0)row.put("reply_control",display);
                    break;
                case 18:row.put("parent_reply_member",member(in.child()));break;
            }
        }
        if(nested.length()>0)row.put("replies",nested);
        return row;
    }
    private static JSONObject member(Proto in)throws IOException,JSONException{
        JSONObject result=new JSONObject();
        // Member.official_verify_type is a proto3 int64. Personal verification (0)
        // can be omitted on the wire. Unverified members explicitly send -1.
        long verification=0;
        while(in.next()){
            switch(in.field){
                case 1:result.put("mid",Long.toString(in.number));break;
                case 2:result.put("uname",in.text());break;
                case 4:result.put("avatar",in.text());break;
                case 5:result.put("level_info",new JSONObject().put("current_level",in.number));break;
                case 6:verification=in.wire==0?in.number:CreatorAvatar.UNKNOWN;break;
                case 8:result.put("vip",new JSONObject().put("vipStatus",in.number));break;
            }
        }
        if(verification>=-1&&verification<=1&&ReplyTarget.uid(result)>0&&!result.optString("uname").isEmpty())
            result.put("official_verify",new JSONObject().put("type",(int)verification));
        return result;
    }
    private static JSONObject content(Proto in)throws IOException,JSONException{
        JSONObject result=new JSONObject(),at=new JSONObject(),emotes=new JSONObject();
        JSONArray members=new JSONArray(),pictures=new JSONArray();
        while(in.next()){
            if(in.field==1)result.put("message",in.text());
            else if(in.field==2||in.field==3||in.field==7){
                Proto pair=in.child();String key="",value="",gif="";
                while(pair.next()){
                    if(pair.field==1)key=pair.text();
                    else if(pair.field==2){
                        if(in.field==2)members.put(member(pair.child()));
                        else if(in.field==7)value=Long.toString(pair.number);
                        else{
                            Proto emoji=pair.child();
                            while(emoji.next()){
                                if(emoji.field==2)value=emoji.text();
                                else if(emoji.field==7)gif=emoji.text();
                            }
                        }
                    }
                }
                if(!key.isEmpty()){
                    if(in.field==7&&!value.isEmpty())at.put(key,value);
                    else if(in.field==3&&(!value.isEmpty()||!gif.isEmpty()))
                        emotes.put(key,new JSONObject().put("url",value).put("gif_url",gif));
                }
            }else if(in.field==9){
                Proto picture=in.child();JSONObject image=new JSONObject();
                while(picture.next()){
                    if(picture.field==1)image.put("img_src",picture.text());
                    else if((picture.field==2||picture.field==3)&&picture.wire==1){
                        int size=(int)Double.longBitsToDouble(picture.number);
                        if(size>0)image.put(picture.field==2?"img_width":"img_height",size);
                    }
                }
                if(image.has("img_src"))pictures.put(image);
            }
        }
        if(at.length()>0)result.put("at_name_to_mid",at);
        if(members.length()>0)result.put("members",members);
        if(emotes.length()>0)result.put("emote",emotes);
        if(pictures.length()>0)result.put("pictures",pictures);
        return result;
    }
}
