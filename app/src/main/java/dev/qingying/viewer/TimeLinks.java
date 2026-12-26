package dev.qingying.viewer;

import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.TextView;
import java.util.List;
import java.util.function.IntConsumer;

/** Timestamps seek independently of taps on the surrounding comment. */
final class TimeLinks {
    private TimeLinks(){}
    static void bind(TextView v,int duration,IntConsumer jump){
        bind(v,duration,jump,null);
    }
    static void bind(TextView v,int duration,IntConsumer jump,Runnable reply){
        CharSequence content=v.getText();
        List<Timeline.Link> links=Timeline.links(content,duration);
        // A selectable TextView uses the first tap to take focus, swallowing direct replies.
        if(reply==null)v.setTextIsSelectable(true);
        if(links.isEmpty()&&(!(content instanceof Spanned s)||s.getSpans(0,s.length(),ClickableSpan.class).length==0)){
            if(reply!=null)Ui.click(v,reply);
            return;
        }
        SpannableString text=new SpannableString(content);
        for(Timeline.Link marker:links){
            if(text.getSpans(marker.start,marker.end,ClickableSpan.class).length>0)continue;
            text.setSpan(new ClickableSpan(){
                @Override public void updateDrawState(TextPaint p){p.setColor(Ui.BLUE);p.setUnderlineText(false);}
                @Override public void onClick(View view){jump.accept(marker.seconds);}
            },marker.start,marker.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if(reply!=null){
            int end;
            for(int start=0;start<text.length();start=end){
                end=text.nextSpanTransition(start,text.length(),ClickableSpan.class);
                if(text.getSpans(start,end,ClickableSpan.class).length==0)plain(text,start,end,reply);
            }
        }
        v.setText(text,TextView.BufferType.SPANNABLE);v.setMovementMethod(LinkMovementMethod.getInstance());
        if(reply!=null){
            // A reply opens a dialog above the same text. Do not leave a paragraph selected underneath it.
            v.setHighlightColor(android.graphics.Color.TRANSPARENT);
            v.setFocusableInTouchMode(false);
        }
    }
    private static void plain(SpannableString text,int from,int to,Runnable reply){
        if(reply==null||from>=to)return;
        text.setSpan(new ClickableSpan(){
            @Override public void updateDrawState(TextPaint p){}
            @Override public void onClick(View view){reply.run();}
        },from,to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
