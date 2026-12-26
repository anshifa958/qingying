package dev.qingying.viewer;

import android.app.AlertDialog;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import org.json.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Drafts and requests are owned by the active account. Publishing always needs a separate confirmation. */
final class PostPage extends Page {
    private static final int LIMIT=1000;
    private final String uid,key;
    private final Session session;
    private final Runnable posted;
    private final EditText edit;
    private final TextView send,count,state;
    private final String original;
    private boolean submitting;
    private String lastBody="",lastId="";

    PostPage(MainActivity app,Runnable posted){
        super(app);this.posted=posted;
        session=Session.active;uid=lib.user;key="dynamicDraft."+uid;
        original=uid.isEmpty()?"":lib.p.getString(key,"");
        LinearLayout layout=col(a);addView(layout,box(M,M));
        LinearLayout header=row(a);pad(header,7,0,14,0);
        TextView cancel=label(a,"取消",16,sub);click(cancel,a::goBack);header.addView(cancel,lin(dp(56),M));
        header.addView(strong(label(a,"发布动态",16,ink)),weight(0,M));
        send=label(a,"发布",14,WHITE);send.setBackground(round(accentFill,19));click(send,this::review);
        header.addView(send,lin(dp(58),dp(31)));layout.addView(header,lin(M,ux(103)));divider(layout,0);
        edit=new EditText(a);edit.setBackground(null);edit.setGravity(TOP|LEFT);edit.setTextSize(16);
        edit.setHint("分享你的想法…");edit.setHintTextColor(muted);edit.setTextColor(ink);edit.setLineSpacing(dp(4),1);
        edit.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        edit.setMaxLines(Integer.MAX_VALUE);edit.setHorizontallyScrolling(false);pad(edit,16,17,16,10);
        layout.addView(edit,weight(M,0));
        state=multi(text(a,"",13,sub),3);pad(state,16,6,14,6);state.setVisibility(GONE);
        layout.addView(state,lin(M,W));divider(layout,12);
        LinearLayout info=row(a);pad(info,15,0,14,0);info.addView(icon(a,"mine",sub,16),lin(dp(23),M));
        info.addView(text(a,"  公开动态",14,sub),weight(0,M));
        count=text(a,"",13,sub);info.addView(count,lin(W,M));layout.addView(info,lin(M,dp(48)));
        edit.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable value){update();}
        });
        edit.setText(original);edit.setSelection(edit.length());update();
    }
    private boolean authorized(){
        return !uid.isEmpty()&&session!=null&&session==Session.active&&a.account.logged&&uid.equals(lib.user)&&uid.equals(session.uid());
    }
    private void update(){
        int length=Character.codePointCount(edit.getText(),0,edit.length());
        count.setText(length+" / "+LIMIT);count.setTextColor(length>LIMIT?PINK:muted);
        boolean enabled=authorized()&&!submitting&&length<=LIMIT&&!edit.getText().toString().trim().isEmpty();
        send.setEnabled(enabled);send.setAlpha(enabled?1f:.47f);
        send.setText(submitting?"发布中":"发布");
    }
    private void review(){
        if(!current()||!authorized()||submitting||!send.isEnabled())return;
        String body=edit.getText().toString().trim();
        new AlertDialog.Builder(a).setTitle("确认公开发布这条动态？")
            .setMessage(body.length()>360?body.substring(0,body.offsetByCodePoints(0,Math.min(180,body.codePointCount(0,body.length()))))+"…":body)
            .setNegativeButton("继续编辑",null).setPositiveButton("确认发布",(d,i)->submit(body)).show();
    }
    static String payload(String text,String id)throws JSONException{
        if(text==null||text.trim().isEmpty()||text.codePointCount(0,text.length())>LIMIT)throw new JSONException("Invalid post");
        JSONObject piece=new JSONObject().put("type",1).put("raw_text",text).put("biz_id","");
        JSONObject content=new JSONObject().put("contents",new JSONArray().put(piece));
        JSONObject request=new JSONObject().put("scene",1).put("content",content).put("upload_id",id);
        return new JSONObject().put("dyn_req",request).toString();
    }
    private void submit(String body){
        if(!current()||!authorized()||submitting||!body.equals(edit.getText().toString().trim()))return;
        if(!body.equals(lastBody)){
            lastBody=body;lastId=String.format(Locale.ROOT,"%s_%d_%d",uid,System.currentTimeMillis()/1000,ThreadLocalRandom.current().nextInt(1000,10000));
        }
        String id=lastId;submitting=true;edit.setEnabled(false);state.setVisibility(GONE);update();keyboard(edit,false);
        request(()->Bili.post("/x/dynamic/feed/create/dyn",payload(body,id),session),result->{
            if(!authorized()||!current())return;
            lib.p.edit().remove(key).apply();submitting=false;
            a.pop();toast(a,"动态已提交");posted.run();
        },reason->{
            if(!authorized())return;
            submitting=false;edit.setEnabled(true);state.setVisibility(VISIBLE);
            state.setText(reason+"。请先到个人空间确认发布结果，避免重复提交。");update();
        });
    }
    @Override boolean back(){
        if(submitting){toast(a,"正在等待发布结果");return true;}
        if(!authorized())return false;
        String text=edit.getText().toString();
        if(text.equals(original))return false;
        if(text.trim().isEmpty()){lib.p.edit().remove(key).apply();return false;}
        new AlertDialog.Builder(a).setTitle("保留这条动态草稿？")
            .setMessage("草稿只保存在这台设备的当前账号下。")
            .setNegativeButton("放弃",(d,i)->{if(current()&&authorized()){lib.p.edit().remove(key).apply();a.pop();}})
            .setNeutralButton("继续编辑",null)
            .setPositiveButton("保留草稿",(d,i)->{if(current()&&authorized()){lib.p.edit().putString(key,text).apply();a.pop();}}).show();
        return true;
    }
    @Override void onForeground(){edit.post(()->{if(current()&&authorized()&&!submitting){edit.requestFocus();keyboard(edit,true);}});}
    @Override void accountChanged(){if(current()&&!authorized()){edit.setText("");a.pop();}}
}
