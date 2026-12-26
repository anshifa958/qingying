package dev.qingying.viewer;

import android.net.Uri;
import org.json.JSONObject;

/** Keep decimal identifiers intact. Android JSONObject.optLong can round values supplied as text. */
final class ReplyTarget {
    final int type;
    final String oid;
    final long author;
    final boolean disabled;
    private ReplyTarget(int type,String oid,long author,boolean off){
        this.type=type;this.oid=oid;this.author=author;
        disabled=off||type<1||type>999||oid.isEmpty();
    }
    static String id(JSONObject object,String... fields){
        if(object==null)return "";
        for(String field:fields){
            String value=Clip.field(object,field);
            if(value.matches("[1-9][0-9]{0,21}"))return value;
        }
        return "";
    }
    static long uid(JSONObject o){
        try{return Long.parseLong(id(o,"mid","uid"));}catch(NumberFormatException invalid){return 0;}
    }
    static String reply(JSONObject o){return id(o,"rpid_str","rpid");}
    static final class Recipient {
        final String id,root,name;
        Recipient(JSONObject item,JSONObject thread){
            id=reply(item);
            // Some preview replies omit root or expose a rounded numeric root.
            root=Clip.or(reply(thread),Clip.or(ReplyTarget.id(item,"root_str","root"),id));
            name=Clip.field(item.optJSONObject("member"),"uname");
        }
    }
    static ReplyTarget video(Clip c){
        return new ReplyTarget(1,c.aid>0?Long.toString(c.aid):"",c.mid,false);
    }
    static ReplyTarget post(JSONObject post){
        JSONObject basic=FollowingView.obj(post,"basic"),modules=FollowingView.obj(post,"modules");
        JSONObject author=modules.optJSONObject("module_author");
        JSONObject stat=FollowingView.obj(FollowingView.obj(modules,"module_stat"),"comment");
        boolean off=stat.optBoolean("forbidden")||stat.optInt("forbidden",0)==1;
        int kind=basic.optInt("comment_type",17);
        String key=id(basic,"comment_id_str","comment_id");
        if(key.isEmpty()&&!basic.has("comment_id_str")&&!basic.has("comment_id")){
            if(kind==17)key=id(post,"id_str","id");
            else if(kind==1){
                JSONObject major=FollowingView.obj(modules.optJSONObject("module_dynamic"),"major");
                key=id(major.optJSONObject("archive"),"aid","id");
            }
        }
        return new ReplyTarget(kind,key,uid(author),off);
    }
    String query(){
        if(disabled)throw new IllegalStateException("No comment target");
        return "type="+type+"&oid="+oid;
    }
    String message(String text,Recipient parent){
        String body=query()+"&message="+Uri.encode(text);
        if(parent==null)return body;
        if(parent.id.isEmpty()||parent.root.isEmpty())throw new IllegalArgumentException();
        return body+"&root="+parent.root+"&parent="+parent.id;
    }
}
