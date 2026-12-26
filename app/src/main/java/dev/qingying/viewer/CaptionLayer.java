package dev.qingying.viewer;

import android.view.Gravity;
import android.widget.*;
import static dev.qingying.viewer.Ui.*;
import org.json.*;
import java.util.*;

/** Native timed text. Use the same media clock for playback, seeking and changes of speed. */
final class CaptionLayer extends FrameLayout {
    static final String[] SIZES={"小","标准","大","特大"};
    static final String[] BACKGROUNDS={"透明","浅色阴影","深色阴影","黑色"};
    static final String[] POSITIONS={"靠下","稍高","居中偏下"};
    private static final int[] BACKDROP={0,0x55000000,0x99000000,0xe6000000};
    private final VideoPage owner;
    private final TextView line;
    private final List<String> labels=new ArrayList<>(),sources=new ArrayList<>();
    private List<Cue> cues=Collections.emptyList();
    private int selected,revision,requestId,shown=-1;
    private boolean loading,full,bars;
    private int safe,controlHeight,left,right;
    static final class Cue {long from,to;String text;}
    CaptionLayer(VideoPage page){
        super(page.a);owner=page;
        line=multi(label(page.a,"",15,WHITE),3);pad(line,6,2,6,2);
        line.setShadowLayer(dp(1.8f),0,dp(1),0xef000000);
        addView(line,pos(W,W,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,0,0));line.setVisibility(GONE);
        style();
    }
    private int option(String key,int len){return Math.max(0,Math.min(len-1,owner.lib.number(key)));}
    private void style(){
        int font=option("captionSize",SIZES.length),bg=option("captionBg",BACKGROUNDS.length);
        line.setTextSize((full?16:13)+font*2);
        line.setBackground(round(BACKDROP[bg],3));position();
    }
    private void position(){
        int level=option("captionPos",POSITIONS.length);
        int bottom=Math.max(safe+dp(full?22:13)+Math.round(getHeight()*level*.115f),safe+controlHeight+dp(bars?8:0));
        setPadding(left+dp(13),0,right+dp(13),bottom);
    }
    void controls(boolean full,boolean bars,int safe,int height,int left,int right){
        if(this.full==full&&this.bars==bars&&this.safe==safe&&controlHeight==height&&this.left==left&&this.right==right)return;
        boolean rescale=this.full!=full;
        this.full=full;this.bars=bars;this.safe=safe;controlHeight=height;this.left=left;this.right=right;
        if(rescale)style();else position();
    }
    @Override protected void onSizeChanged(int w,int h,int x,int y){
        super.onSizeChanged(w,h,x,y);position();
    }
    int textTop(){
        return line.getVisibility()==VISIBLE&&line.getHeight()>0?line.getTop():getHeight();
    }
    void resume(){style();}
    void clear(){
        revision++;requestId++;selected=0;shown=-1;loading=false;
        labels.clear();sources.clear();labels.add("关闭");sources.add("");
        cues=Collections.emptyList();line.setText("");line.setVisibility(GONE);
    }
    String status(){return loading?"加载中":labels.size()<=1?"暂无字幕":name();}
    String name(){return selected>0&&selected<labels.size()?labels.get(selected):"关闭";}
    void bind(Clip c){
        clear();if("local".equals(c.kind)||c.cid<=0||c.bv.isEmpty())return;
        int id=revision;long cid=c.cid;String bvid=c.bv;loading=true;
        owner.request(()->Bili.playerInfo(bvid,cid),data->{
            if(id!=revision||c.cid!=cid||owner.clip!=c)return;
            c.chapters=Chapters.read(data);
            owner.player.chrome.timeline();
            JSONObject d=data.optJSONObject("subtitle");
            JSONArray rows=d==null?null:d.optJSONArray("subtitles");
            if(rows==null||rows.length()==0)guestSubtitles(c,id,cid);
            else bindSources(rows);
        },why->{if(id==revision&&c.cid==cid&&owner.clip==c)guestSubtitles(c,id,cid);});
    }
    private void guestSubtitles(Clip c,int id,long cid){
        if(Session.active!=null||c.aid<=0){loading=false;return;}
        long aid=c.aid;
        owner.request(()->Bili.subtitles(aid,cid),rows->{
            if(id==revision&&c.cid==cid&&owner.clip==c)bindSources(rows);
        },why->{if(id==revision)loading=false;});
    }
    private void bindSources(JSONArray rows){
        loading=false;
        for(int i=0;i<rows.length();i++){
            JSONObject o=rows.optJSONObject(i);if(o==null)continue;
            String url=Clip.norm(Clip.field(o,"subtitle_url")),title=Clip.field(o,"lan_doc");
            if(!url.isEmpty()&&!title.isEmpty()){labels.add(title);sources.add(url);}
        }
        int preferred=labels.indexOf(owner.lib.setting("subtitleLang"));
        if(preferred>0)select(preferred);
    }
    void menu(){
        if(loading){toast(owner.a,"正在加载字幕");return;}
        if(labels.size()<=1){toast(owner.a,"当前视频没有可用字幕");return;}
        int id=revision;
        List<String> choices=new ArrayList<>(labels);choices.add("字幕样式  ›");
        Panels.options(owner.a,"字幕",choices.toArray(new String[0]),selected,index->{
            if(!owner.current()||id!=revision)return;
            if(index==labels.size())styles();else select(index);
        });
    }
    private void styles(){
        String[] titles={"字幕字号","字幕背景","字幕位置"};
        String[] keys={"captionSize","captionBg","captionPos"};
        String[][] values={SIZES,BACKGROUNDS,POSITIONS};
        String[] rows=new String[3];int[] current=new int[3];
        for(int n=0;n<3;n++){
            current[n]=option(keys[n],values[n].length);
            rows[n]=titles[n]+"     "+values[n][current[n]];
        }
        Panels.options(owner.a,"字幕样式",rows,-1,i->{
            if(!owner.current())return;
            Panels.options(owner.a,titles[i],values[i],current[i],j->{
                if(!owner.current())return;
                owner.lib.p.edit().putInt(keys[i],j).apply();style();
                current[i]=j;
                rows[i]=titles[i]+"     "+values[i][j];
            });
        });
    }
    void select(int i){
        if(i<0||i>=sources.size())return;
        int id=++requestId;selected=0;cues=Collections.emptyList();shown=-1;line.setVisibility(GONE);
        if(i==0){owner.lib.p.edit().putString("subtitleLang","").apply();return;}
        String src=sources.get(i);
        owner.request(()->decode(Bili.caption(src).getJSONArray("body")),
            v->{if(id==requestId){
                selected=i;display(v);owner.lib.p.edit().putString("subtitleLang",labels.get(i)).apply();
                time(owner.player.engine.getCurrentPosition());
            }},e->{if(id==requestId)toast(owner.a,"字幕暂时无法加载");});
    }
    static List<Cue> decode(JSONArray body){
        List<Cue> list=new ArrayList<>();
        for(int j=0;j<body.length();j++){
            JSONObject o=body.optJSONObject(j);if(o==null)continue;
            double start=o.optDouble("from"),end=o.optDouble("to");
            if(!Double.isFinite(start)||!Double.isFinite(end)||start<0||end<=start)continue;
            Cue cue=new Cue();cue.from=Math.round(start*1000);cue.to=Math.round(end*1000);cue.text=Clip.field(o,"content").trim();
            if(cue.to>cue.from&&!cue.text.isEmpty())list.add(cue);
        }
        list.sort(Comparator.comparingLong(v->v.from));return list;
    }
    void display(List<Cue> v){cues=v;shown=-1;line.setVisibility(GONE);}
    void time(long ms){
        int lo=0,hi=cues.size();
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            if(cues.get(mid).from<=ms)lo=mid+1;else hi=mid;
        }
        int result=lo-1;
        if(result>=0&&cues.get(result).to<=ms)result=-1;
        if(result==shown)return;shown=result;
        if(result<0)line.setVisibility(GONE);else{line.setText(cues.get(result).text);line.setVisibility(VISIBLE);}
    }
}
