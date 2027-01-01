package dev.qingying.viewer;

import android.content.res.Configuration;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import java.util.*;
import java.util.concurrent.Future;
import static dev.qingying.viewer.Ui.*;

final class DanmakuLayer extends View {
    private final VideoPage owner;
    private final Library lib;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint frame=new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<DmPacket.Line> raw=Collections.emptyList(),lines=Collections.emptyList();
    private final List<Flying> flying=new ArrayList<>();
    private final EmoteMotion.Lanes animations=new EmoteMotion.Lanes(this);
    private final ArrayDeque<DmPacket.Line> liveQueue=new ArrayDeque<>();
    private final ArrayDeque<DmPacket.Line> echoes=new ArrayDeque<>();
    private boolean live,landscape;
    private long origin;
    private android.app.Dialog preferences;
    private final DanmakuClock clock=new DanmakuClock();
    private DanmakuRules rules;
    private int overflow;
    private final Runnable wake=this::invalidate;
    private long cid;
    private int part,loadId,next;
    private boolean enabled;
    private Future<?> net;
    private static final class Flying{
        Emotes.Run rich;
        DmPacket.Line line;String display;float width,y,size,inset;int duration,row,count=1;long start;
        boolean rolling(){return count==1&&DanmakuRules.rolling(line.mode);}
    }
    DanmakuLayer(VideoPage owner){this(owner,owner.lib);}
    DanmakuLayer(VideoPage owner,Library lib){
        super(owner.a);this.owner=owner;this.lib=lib;rules=DanmakuSettings.rules(lib);
        landscape=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;
        pen.setTypeface(Typeface.DEFAULT_BOLD);
        pen.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void bind(long id,boolean active){close();cid=id;enabled=active;invalidate();}
    void bindLive(boolean active){
        bind(0,active);live=true;origin=SystemClock.uptimeMillis();
    }
    // HLS timestamps can jump at each manifest refresh. Schedule chat by local arrival time.
    void receive(String message,int color,Map<String,EmoteSource> emotes,boolean own){
        if(!live||!enabled||message==null||message.isEmpty()||!isShown())return;
        DmPacket.Line line=new DmPacket.Line();
        line.ms=(int)(SystemClock.uptimeMillis()-origin);line.color=color;line.text=message;
        line.emotes=emotes;line.own=own;
        if(message.indexOf('[')>=0)Emotes.preload(getContext(),Collections.singletonList(line));
        while(liveQueue.size()>=24)liveQueue.removeFirst();
        liveQueue.addLast(line);postInvalidateOnAnimation();
    }
    void enable(boolean yes){enabled=yes;resetClock();}
    void resetClock(){clock.reset();jump();}
    void jump(){removeCallbacks(wake);animations.clear();flying.clear();liveQueue.clear();echoes.clear();next=0;invalidate();}
    void close(){
        if(preferences!=null){preferences.dismiss();preferences=null;}
        live=false;
        if(net!=null)net.cancel(true);
        loadId++;part=0;raw=lines=Collections.emptyList();resetClock();
    }
    void time(long ms,boolean playing,float speed){
        if(!enabled||cid<=0)return;
        long stamp=SystemClock.uptimeMillis();
        if(clock.sample(stamp,ms,playing,speed))jump();
        int n=(int)(clock.position(stamp)/360000)+1;
        if(n!=part){
            if(net!=null)net.cancel(true);
            part=n;int current=++loadId;long id=cid;
            raw=Collections.emptyList();lines=selected();jump();
            Clip clip=owner.clip;
            String viewer=owner.a.account.mid;
            net=owner.request(()->clip.offlineVideo()?DanmakuFile.read(OfflineCache.comments(owner.a,clip),n,viewer):Bili.danmaku(id,n),
                list->{if(loadId==current)segment(n,list);},
                s->{if(loadId==current)invalidate();});
        }
        if(!flying.isEmpty())invalidate();else scheduleNext(stamp);
    }
    void segment(int n,List<DmPacket.Line> list){
        part=n;raw=list;lines=selected();next=0;invalidate();
        if(!owner.clip.offlineVideo())Emotes.preload(getContext(),lines);
    }
    private List<DmPacket.Line> selected(){
        List<DmPacket.Line> source=owner.clip.offlineVideo()?raw:owner.a.account.sent.segment(cid,part,raw);
        return rules.select(source,DanmakuSettings.priority(lib));
    }
    // Composition may take several seconds. Show the receipt now, but keep its original
    // playback time for a seek or a later visit to this video.
    void sent(long id,DmPacket.Line line){
        if(live||id!=cid||line==null||owner.clip.offlineVideo())return;
        lines=selected();next=0;
        long now=(long)clock.position(SystemClock.uptimeMillis());
        while(next<lines.size()&&lines.get(next).ms<=now)next++;
        if(enabled&&!rules.blocked(line)){echoes.addLast(line);invalidate();}
    }
    // No frame loop on an empty screen. Recompute the deadline on speed changes.
    private void scheduleNext(long stamp){
        removeCallbacks(wake);
        if(next>=lines.size()||!isShown())return;
        long delay=clock.delayUntil(stamp,lines.get(next).ms);
        if(delay==0)invalidate();
        else if(delay>0)postDelayed(wake,delay);
    }
    void freeze(){
        if(live){jump();return;}
        clock.freeze(SystemClock.uptimeMillis());removeCallbacks(wake);animations.clear();
    }
    @Override protected void onDetachedFromWindow(){removeCallbacks(wake);animations.clear();super.onDetachedFromWindow();}
    @Override public void onVisibilityAggregated(boolean shown){
        super.onVisibilityAggregated(shown);
        if(!shown)animations.clear();
    }
    void settings(NativePlayer p){
        if(!owner.current()||!p.canDanmaku()||p.inPip||preferences!=null&&preferences.isShowing())return;
        preferences=new DanmakuSettings(p).show();
    }
    void rulesChanged(){
        rules=DanmakuSettings.rules(lib);
        if(!live){
            lines=selected();next=0;
            long now=(long)clock.position(SystemClock.uptimeMillis());
            while(next<lines.size()&&lines.get(next).ms<=now)next++;
            flying.removeIf(f->!lines.contains(f.line));
        }
        flying.removeIf(f->rules.blocked(f.line)||!rules.fold&&f.count>1);
        invalidate();
    }
    private float fontSize(){
        return DanmakuRules.fontPixels(DanmakuSettings.font(lib),getResources().getDisplayMetrics().density,landscape);
    }
    private float baseline(int row,float font){return dp(3)+font*.92f+row*Math.round(font*1.42f);}
    private void measureLine(Flying f,float font){
        f.y=baseline(f.row,font);
        f.size=font*(f.line.size<24?.8f:f.line.size>26?1.16f:1);
        f.inset=f.line.own?f.size*.2f:0;
        pen.setTextSize(f.size);
        String suffix=f.count>1?"  ×"+f.count:"";
        f.display=f.line.text+suffix;
        measureDisplay(f);
        // Truncate fixed text instead of shrinking the selected size to fit.
        if(!f.rolling()&&f.width>getWidth()-dp(12)&&getWidth()>dp(12)){
            float available=getWidth()-dp(12)-2*f.inset-pen.measureText("…"+suffix);
            int n=pen.breakText(f.line.text,true,Math.max(0,available),null);
            if(n>0&&Character.isHighSurrogate(f.line.text.charAt(n-1)))n--;
            f.display=f.line.text.substring(0,n)+"…"+suffix;
            measureDisplay(f);
        }
    }
    private void measureDisplay(Flying f){
        f.rich=f.display.indexOf('[')<0?null:new Emotes.Run(getContext(),f.display,pen,f.line.emotes,owner.clip.offlineVideo());
        // Lane spacing and the starting position include the entire frame, even at time zero.
        f.width=(f.rich==null?pen.measureText(f.display):f.rich.width)+2*f.inset;
    }
    private void drawFrame(Canvas canvas,Flying f,float x,float font,int safe,int alpha){
        float stroke=Math.max(1,f.size*.035f);
        float center=f.y-.36f*f.size;
        float radius=Math.min(f.size*.75f,Math.round(font*1.42f)*.5f);
        float left=x+stroke/2,right=x+f.width-stroke/2;
        float top=Math.max(0,center-radius)+stroke/2,bottom=Math.min(safe,center+radius)-stroke/2;
        frame.setStyle(Paint.Style.FILL);frame.setColor(Color.BLACK);frame.setAlpha(alpha/4);
        canvas.drawRect(left,top,right,bottom,frame);
        frame.setStyle(Paint.Style.STROKE);frame.setStrokeWidth(stroke);
        frame.setColor(WHITE);frame.setAlpha(alpha);
        canvas.drawRect(left,top,right,bottom,frame);
    }
    private void drawLine(Canvas canvas,Flying f,float x){
        if(f.rich==null)canvas.drawText(f.display,x,f.y,pen);
        else f.rich.draw(canvas,x,f.y,pen,live||clock.running()?animations:null);
    }
    void relayout(){
        float font=fontSize();
        for(Flying f:flying)measureLine(f,font);
        invalidate();
    }
    private int scrollDuration(){return DanmakuClock.duration(DanmakuSettings.rate(lib));}
    void speedChanged(){
        long stamp=SystemClock.uptimeMillis();
        long travel=live?stamp-origin:(long)clock.scroll(stamp);
        int duration=scrollDuration();
        for(Flying f:flying){
            if(!f.rolling()||f.duration==duration)continue;
            f.start=DanmakuClock.retime(travel,f.start,f.duration,duration);
            f.duration=duration;
        }
        invalidate();
    }
    private boolean add(DmPacket.Line line,long now,long travel,float size,int rows,boolean unlimited){
        if(rows==0||live&&rules.blocked(line))return true;
        if(line.own){
            for(Flying old:flying)if(SentPosts.same(old.line,line))return true;
        }else if(rules.compact()){
            for(Flying old:flying){
                if(old.line.own||!old.line.text.equals(line.text))continue;
                if(rules.fold&&(rules.types&DanmakuRules.TOP)==0){
                    if(old.count==1){
                        // Promote a burst once. Reserve a free row so normal scrolling
                        // lines never pass through the counter in non-overlap mode.
                        for(int i=0;i<rows;i++){
                            boolean free=true;
                            for(Flying other:flying)if(other!=old&&other.row==i){free=false;break;}
                            if(free||unlimited){old.row=i;break;}
                            if(i==rows-1)return true;
                        }
                    }
                    old.count++;
                    old.start=now;old.duration=3500;measureLine(old,size);
                }
                return true;
            }
        }
        if(flying.size()>=256&&!line.own)return true;
        Flying f=new Flying();f.line=line;measureLine(f,size);
        f.duration=f.rolling()?scrollDuration():4300;
        float velocity=(getWidth()+f.width)/f.duration;
        int slot=-1;
        for(int j=0;j<rows;j++){
            int row=line.mode==4?rows-1-j:j;boolean free=true;
            for(Flying active:flying){
                if(active.row!=row)continue;
                if(line.own||!f.rolling()||!active.rolling()||(line.mode==6)!=(active.line.mode==6)){free=false;break;}
                float elapsed=travel-active.start;
                float end=getWidth()-(getWidth()+active.width)*elapsed/active.duration+active.width;
                if(end>getWidth()-dp(15)||velocity*(active.duration-elapsed)>getWidth()-dp(15)){free=false;break;}
            }
            if(free){slot=row;break;}
        }
        if(slot==-1&&line.own){
            // At capacity, reserve a lane without stacking text over another line.
            for(int i=0;i<rows;i++){
                final int row=i;
                boolean reserved=false;
                for(Flying old:flying)if(old.row==i&&old.line.own){reserved=true;break;}
                if(reserved)continue;
                flying.removeIf(old->old.row==row);slot=row;break;
            }
        }
        if(slot==-1){
            if(!unlimited)return false;
            slot=overflow++%rows;
        }
        f.row=slot;f.y=baseline(slot,size);
        long elapsed=live?0:now-line.ms;
        if(line.own){
            // At t=0 (including paused playback) the usual start coordinate is fully off screen.
            elapsed=f.rolling()?Math.round(Math.min(getWidth()*.85f,f.width+dp(12))/velocity):0;
        }
        f.start=(f.rolling()?travel:now)-elapsed;
        flying.add(f);return true;
    }
    @Override protected void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        // A 16:9 player is also wide on a portrait detail page. Use the window orientation.
        boolean wide=config.orientation==Configuration.ORIENTATION_LANDSCAPE;
        if(landscape!=wide){
            landscape=wide;
            relayout();
        }
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        if(w>0&&h>0)relayout();
    }
    @Override protected void onDraw(Canvas c){
        if(!enabled||!live&&(cid==0||!clock.ready())||getWidth()==0)return;
        // Use the frame timestamp even when the UI thread starts drawing late.
        long stamp=isAttachedToWindow()?getDrawingTime():SystemClock.uptimeMillis();
        long now=live?stamp-origin:(long)clock.position(stamp);
        long travel=live?now:(long)clock.scroll(stamp);
        float px=fontSize();
        int safe=getHeight();
        if(lib.yes("protectCaption")){
            // Caption positions are relative to the entire player, including the black bars.
            safe=DanmakuRules.clamp(owner.player.captions.textTop()-getTop(),0,safe);
        }
        int region=DanmakuSettings.region(lib);
        float usable=Math.min(getHeight()*DanmakuRules.fraction(region),Math.max(0,safe-dp(6)));
        int rows=Math.max(0,(int)(usable/(px*1.42f)));
        if(rows==0&&safe>=px*1.65f)rows=1;
        int alpha=DanmakuRules.alpha(DanmakuSettings.opacity(lib));
        boolean color=lib.yes("colorDm");
        flying.removeIf(x->(x.rolling()?travel:now)-x.start>x.duration);
        while(live&&!liveQueue.isEmpty()){
            DmPacket.Line line=liveQueue.peekFirst();
            if(now-line.ms>1600||rows==0){liveQueue.removeFirst();continue;}
            if(!add(line,now,travel,px,rows,region==4))break;
            liveQueue.removeFirst();
        }
        while(!echoes.isEmpty()){
            DmPacket.Line mine=echoes.removeFirst();
            if(!rules.blocked(mine))add(mine,now,travel,px,rows,region==4);
        }
        while(next<lines.size()&&lines.get(next).ms<=now){
            DmPacket.Line l=lines.get(next++);
            if(now-l.ms<=(l.own?6000:1100))add(l,now,travel,px,rows,region==4);
        }
        for(Flying f:flying){
            if(f.row>=rows||f.y+f.size*.3f>safe)continue;
            float x=!f.rolling()?(getWidth()-f.width)/2:getWidth()-(getWidth()+f.width)*(travel-f.start)/f.duration;
            if(f.line.mode==6&&f.rolling())x=getWidth()-f.width-x;
            if(f.line.own){drawFrame(c,f,x,px,safe,alpha);x+=f.inset;}
            pen.setTextSize(f.size);pen.setStrokeWidth(Math.max(1,f.size*.065f));pen.setStyle(Paint.Style.STROKE);
            pen.setColor(0xff151515);pen.setAlpha(alpha);drawLine(c,f,x);
            pen.setStyle(Paint.Style.FILL);pen.setColor(color?0xff000000|f.line.color:WHITE);pen.setAlpha(alpha);drawLine(c,f,x);
        }
        animations.finish();
        if(!flying.isEmpty()){
            if(live||clock.running())postInvalidateOnAnimation();
        }else if(!live)scheduleNext(stamp);
    }
}
