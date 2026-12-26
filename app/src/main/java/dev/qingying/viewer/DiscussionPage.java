package dev.qingying.viewer;

import android.widget.*;
import org.json.*;
import static dev.qingying.viewer.Ui.*;

/** Render the post and its own discussion in one native scroll surface. */
final class DiscussionPage extends Page {
    final JSONObject item;
    final ReplyTarget target;
    final CommentsView comments;
    private boolean toComments;
    DiscussionPage(MainActivity a,JSONObject item,boolean jump){
        super(a);this.item=item;target=ReplyTarget.post(item);toComments=jump;
        LinearLayout root=col(a);addView(root,box(M,M));
        FrameLayout header=bar(a,"动态详情",a::pop);
        header.addView(button(a,"share",sub,19,"分享动态",this::share),pos(ux(83),M,android.view.Gravity.END,0,0));
        root.addView(header,lin(M,ux(96)));divider(root,0);
        comments=new CommentsView(this);root.addView(comments,weight(M,0));
        comments.start();
    }
    // Wait until the reply list has height before jumping from a feed comment button.
    void loaded(){
        if(toComments&&!target.disabled){toComments=false;comments.sc.post(this::jumpToComments);}
    }
    PostCard card(){return new PostCard(this,item,true);}
    @Override void accountChanged(){comments.accountChanged();}
    @Override boolean back(){return comments.closeThread();}
    void jumpToComments(){
        if(!current()||target.disabled)return;
        int top=comments.head.getTop();
        if(top>0)comments.sc.scrollTo(0,top);
    }
    void share(){PostCard.share(a,item);}
}
