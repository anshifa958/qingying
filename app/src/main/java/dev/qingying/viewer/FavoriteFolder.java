package dev.qingying.viewer;

import android.app.AlertDialog;
import android.app.Dialog;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** Own folders only. Use the full server record when editing, including fields absent from the list. */
final class FavoriteFolder {
    private static final String BASE="/x/v3/fav/folder/";
    final long id;
    final String title,intro,cover;
    final boolean fixed,isPublic;
    final int count;

    private FavoriteFolder(long id,String title,String intro,String cover,int attr,int count){
        this.id=id;this.title=title;this.intro=intro;this.cover=cover;
        fixed=id!=0&&(attr&2)==0;isPublic=(attr&1)==0;this.count=count;
    }
    static FavoriteFolder create(){return new FavoriteFolder(0,"","","",2,0);}
    static FavoriteFolder read(JSONObject data,long id,String owner)throws Bili.Problem{
        String uid=Clip.or(ReplyTarget.id(data,"mid"),ReplyTarget.id(data.optJSONObject("upper"),"mid"));
        int attr=data.optInt("attr",-1);
        String title=Clip.field(data,"title");
        if(id<=0||id!=data.optLong("id")||!owner.equals(uid)||attr<0||title.isEmpty())
            throw new Bili.Problem("无法确认收藏夹信息，请刷新后再试");
        return new FavoriteFolder(id,title,Clip.field(data,"intro"),Clip.field(data,"cover"),attr,data.optInt("media_count",-1));
    }
    String form(String name,String description,boolean visible)throws Bili.Problem{
        if(fixed){name=title;description=intro;}
        else {
            name=name.trim();
            if(name.isEmpty())throw new Bili.Problem("请填写收藏夹名称");
            if(!name.equals(title)&&name.codePointCount(0,name.length())>20)throw new Bili.Problem("收藏夹名称不能超过 20 个字");
            if(!description.equals(intro)&&description.codePointCount(0,description.length())>200)
                throw new Bili.Problem("简介不能超过 200 个字");
        }
        return "title="+Uri.encode(name)+"&intro="+Uri.encode(description)+"&privacy="+(visible?0:1)
            +"&cover="+Uri.encode(cover)+(id>0?"&media_id="+id:"");
    }
    String deleteForm()throws Bili.Problem{
        if(id<=0||fixed)throw new Bili.Problem("无法删除此收藏夹");
        return "media_ids="+id+"&platform=web";
    }
    private static boolean active(SavedPage page,Session actor,long id){
        return !page.ended&&actor!=null&&actor==Session.active&&page.a.account.logged
            &&actor.uid().equals(page.lib.user)&&(id==0||page.folders.contains(id));
    }
    static void menu(SavedPage page,long id){
        Session actor=Session.active;
        if(id<=0||!page.current()||!active(page,actor,id))return;
        MainActivity a=page.a;
        Dialog dialog=Panels.dialog(a,true);
        LinearLayout sheet=col(a);sheet.setBackgroundColor(back);
        LinearLayout options=col(a);options.setBackgroundColor(paper);
        sheet.addView(options,lin(M,W));
        options.addView(busy(a),lin(M,dp(55)));
        TextView cancel=label(a,"取消",15,ink);cancel.setBackgroundColor(paper);click(cancel,dialog::dismiss);
        sheet.addView(cancel,marg(M,dp(56),0,dp(6),0,0));
        Panels.show(dialog,sheet,M,W);
        page.request(()->read(Bili.get(BASE+"info?media_id="+id).getJSONObject("data"),id,actor.uid()),info->{
            if(!dialog.isShowing())return;
            if(!page.current()||!active(page,actor,id)){dialog.dismiss();return;}
            options.removeAllViews();
            option(a,options,"edit","编辑信息",info.isPublic?"公开":"私密",()->{
                dialog.dismiss();
                if(page.current()&&active(page,actor,id))a.push(new Editor(page,info,actor));
            });
            if(!info.fixed){
                divider(options,15);
                option(a,options,"trash","删除收藏夹","",()->{
                    dialog.dismiss();info.confirmDelete(page,actor);
                });
            }
        },why->{if(dialog.isShowing()){dialog.dismiss();toast(a,why);}});
    }
    private static void option(MainActivity a,LinearLayout sheet,String glyph,String name,String hint,Runnable action){
        LinearLayout line=row(a);pad(line,18,0,20,0);
        line.addView(icon(a,glyph,PINK,18),marg(dp(23),M,0,0,dp(18),0));
        line.addView(text(a,name,15,ink),weight(0,M));
        if(!hint.isEmpty())line.addView(text(a,hint,13,muted),lin(W,M));
        click(line,action);sheet.addView(line,lin(M,dp(51)));
    }
    private void confirmDelete(SavedPage page,Session actor){
        if(fixed||!page.current()||!active(page,actor,id))return;
        String detail=count>0?"其中的 "+count+" 条收藏记录也会移除。":"";
        new AlertDialog.Builder(page.a).setTitle("删除收藏夹「"+title+"」？")
            .setMessage(detail+"删除后无法恢复，其他收藏夹不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,which)->{
                if(!page.current()||!active(page,actor,id))return;
                page.request(()->Bili.post(BASE+"del",deleteForm(),actor),result->{
                    if(active(page,actor,id)){page.folderDeleted(id);toast(page.a,"已删除收藏夹");}
                },why->{if(active(page,actor,id))toast(page.a,why);});
            }).show();
    }

    static final class Editor extends Page {
        private final SavedPage parent;
        private final FavoriteFolder info;
        private final Session actor;
        private final EditText name,description;
        private final Switch visible;
        private final TextView done;
        private boolean saving;

        Editor(SavedPage parent,FavoriteFolder info,Session actor){
            super(parent.a);this.parent=parent;this.info=info;this.actor=actor;
            LinearLayout root=col(a);root.setBackgroundColor(back);addView(root,box(M,M));
            LinearLayout bar=row(a);bar.setBackgroundColor(paper);root.addView(bar,lin(M,dp(55)));
            bar.addView(button(a,"back",sub,22,"返回",a::goBack),lin(dp(50),M));
            bar.addView(text(a,info.id==0?"创建":"编辑信息",16,ink),weight(0,M));
            done=label(a,"完成",14,sub);click(done,this::save);bar.addView(done,lin(dp(60),M));
            ScrollView scroll=scroll(a);LinearLayout fields=col(a);scroll.addView(fields);root.addView(scroll,weight(M,0));
            name=field(fields,"名称",info.title,false);
            if(info.fixed){
                name.setEnabled(false);name.setTextColor(muted);description=null;
            }else description=field(fields,"简介",info.intro,true);
            LinearLayout privacy=row(a);privacy.setBackgroundColor(paper);pad(privacy,14,0,15,0);
            privacy.addView(text(a,"公开",14,ink),weight(0,M));
            visible=new Switch(a);styleSwitch(visible);visible.setChecked(info.isPublic);
            visible.setContentDescription("公开");privacy.addView(visible,lin(W,M));
            click(privacy,()->{if(!saving)visible.toggle();});
            fields.addView(privacy,marg(M,dp(51),0,dp(14),0,0));
        }
        private EditText field(LinearLayout fields,String label,String value,boolean multi){
            LinearLayout row=row(a);row.setBackgroundColor(paper);pad(row,14,0,14,0);
            TextView title=text(a,label,14,ink);
            if(!multi&&!info.fixed){
                android.text.SpannableString required=new android.text.SpannableString("* "+label);
                required.setSpan(new android.text.style.ForegroundColorSpan(PINK),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                title.setText(required);
            }
            if(multi){title.setGravity(START|TOP);pad(title,0,16,0,0);}
            row.addView(title,lin(dp(88),M));
            EditText edit=new EditText(a);edit.setBackground(null);edit.setTextColor(ink);edit.setHintTextColor(muted);
            edit.setTextSize(14);edit.setHint(multi?"可填写简介":"名称");edit.setSingleLine(!multi);
            if(multi){
                edit.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                edit.setGravity(START|TOP);pad(edit,0,16,0,12);
            }else pad(edit,0,0,0,0);
            edit.setText(value);row.addView(edit,weight(0,M));
            fields.addView(row,marg(M,dp(multi?135:50),0,dp(14),0,0));return edit;
        }
        private void lock(boolean value){
            saving=value;done.setEnabled(!value);done.setText(value?"保存中":"完成");
            name.setEnabled(!value&&!info.fixed);visible.setEnabled(!value);
            if(description!=null)description.setEnabled(!value);
        }
        private void save(){
            if(saving||!current()||!active(parent,actor,info.id))return;
            String label=info.fixed?info.title:name.getText().toString().trim();
            String intro=info.fixed?info.intro:description.getText().toString();
            boolean publish=visible.isChecked();
            if(info.id>0&&info.title.equals(label)&&info.intro.equals(intro)&&info.isPublic==publish){a.pop();return;}
            String form;
            try{form=info.form(label,intro,publish);}catch(Bili.Problem e){toast(a,e.getMessage());return;}
            lock(true);keyboard(name,false);
            request(()->Bili.post(BASE+(info.id==0?"add":"edit"),form,actor),result->{
                if(!current()||!active(parent,actor,info.id)){lock(false);return;}
                JSONObject data=result.optJSONObject("data");
                String title=Clip.or(Clip.field(data,"title"),label);
                if(info.id==0)parent.folderCreated(data==null?0:data.optLong("id",data.optLong("media_id")),title);
                else parent.folderEdited(info.id,title);
                a.pop();toast(a,info.id==0?"已创建收藏夹":"已保存");
            },why->{lock(false);if(current()&&actor==Session.active)toast(a,why);});
        }
        @Override boolean back(){return saving;}
        @Override void accountChanged(){if(current()&&!active(parent,actor,info.id))a.pop();}
    }
}
