package dev.qingying.viewer;

import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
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
        bind(v,duration,jump,reply,false);
    }
    static void bind(TextView v,int duration,IntConsumer jump,Runnable reply,boolean preview){
        CharSequence content=v.getText();
        List<Timeline.Link> links=Timeline.links(content,duration);
        v.setTextIsSelectable(true);
        if(reply!=null){
            // Keep Android's selection movement method. LinkMovementMethod would
            // select an entire span on DOWN and follow it on UP after a long press.
            v.setLinksClickable(false);
            v.setOnTouchListener(new CommentTap(v,reply,preview));
        }
        if(links.isEmpty()&&(!(content instanceof Spanned s)||s.getSpans(0,s.length(),ClickableSpan.class).length==0))return;
        SpannableString text=new SpannableString(content);
        for(Timeline.Link marker:links){
            if(text.getSpans(marker.start,marker.end,ClickableSpan.class).length>0)continue;
            text.setSpan(new ClickableSpan(){
                @Override public void updateDrawState(TextPaint p){p.setColor(reply==null?Ui.BLUE:Ui.commentLink);p.setUnderlineText(false);}
                @Override public void onClick(View view){jump.accept(marker.seconds);}
            },marker.start,marker.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        v.setText(text,TextView.BufferType.SPANNABLE);
        if(reply==null)v.setMovementMethod(LinkMovementMethod.getInstance());
    }
    private static final class CommentTap implements View.OnTouchListener {
        private final Runnable reply;
        private final int slop;
        private float x,y;
        private final boolean preview;
        private boolean tap,startedOnText;
        CommentTap(TextView view,Runnable reply,boolean preview){
            this.preview=preview;
            this.reply=reply;
            slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        }
        @Override public boolean onTouch(View view,MotionEvent event){
            TextView text=(TextView)view;
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                View focused=view.getRootView().findFocus();
                tap=!(focused instanceof TextView other&&other.hasSelection());
                x=event.getX();y=event.getY();
                startedOnText=onText(text,x,y);
                tap=tap&&(preview||startedOnText);
            }else if(tap){
                float dx=event.getX()-x,dy=event.getY()-y;
                if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN||
                    dx*dx+dy*dy>slop*slop||text.hasSelection()||
                    event.getEventTime()-event.getDownTime()>=ViewConfiguration.getLongPressTimeout())tap=false;
                if(tap&&action==MotionEvent.ACTION_UP){
                    tap=false;
                    // The first tap also focuses the selectable text. Let TextView
                    // finish that gesture before opening a composer or another page.
                    float upX=event.getX(),upY=event.getY();
                    boolean fromText=startedOnText;
                    text.post(()->activate(text,upX,upY,fromText));
                }
            }
            return false;
        }
        // getOffsetForPosition clamps taps in empty space to the nearest character.
        // Check the actual touched line first, including short lines inside a long comment.
        private boolean onText(TextView view,float x,float y){
            Layout layout=view.getLayout();
            if(layout==null)return false;
            float horizontal=x-view.getTotalPaddingLeft()+view.getScrollX();
            float vertical=y-view.getTotalPaddingTop()+view.getScrollY();
            if(vertical<0||vertical>=layout.getHeight())return false;
            int line=layout.getLineForVertical((int)vertical);
            return horizontal>=layout.getLineLeft(line)&&horizontal<layout.getLineRight(line);
        }
        private void activate(TextView view,float x,float y,boolean fromText){
            if(!view.isShown()||!view.hasWindowFocus()||view.hasSelection())return;
            // A tap in preview whitespace opens the thread, never the nearest link.
            if(!fromText||!onText(view,x,y)){
                if(preview)reply.run();
                return;
            }
            int offset=view.getOffsetForPosition(x,y);
            if(offset>=0&&view.getText() instanceof Spanned text){
                ClickableSpan[] links=text.getSpans(offset,offset,ClickableSpan.class);
                if(links.length>0){links[0].onClick(view);return;}
            }
            reply.run();
        }
    }
}
