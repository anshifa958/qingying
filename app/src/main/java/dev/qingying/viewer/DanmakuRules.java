package dev.qingying.viewer;

import java.util.*;

/** Local presentation rules. Never remove filtered text from the saved segment. */
final class DanmakuRules {
    static final int REPEAT=1,TOP=2,SCROLL=4,BOTTOM=8,COLOR=16,ADVANCED=32;
    static final int MIN_ALPHA=20,MAX_ALPHA=100,MIN_SIZE=50,MAX_SIZE=200;
    final int types;
    final boolean fold;
    private final String[] words;
    DanmakuRules(int types,boolean fold,String list){
        this.types=types;this.fold=fold;
        words=terms(list).toLowerCase(Locale.ROOT).split("\n");
    }
    static String terms(String list){
        Map<String,String> result=new LinkedHashMap<>();
        for(String line:list.split("[\\r\\n]+")){
            String s=line.trim();
            if(!s.isEmpty())result.putIfAbsent(s.toLowerCase(Locale.ROOT),s);
        }
        return String.join("\n",result.values());
    }
    static int count(String terms){return terms.isEmpty()?0:terms.split("\n").length;}
    static boolean rolling(int mode){return mode>=1&&mode<=3||mode==6;}
    boolean blocked(DmPacket.Line line){
        int kind=rolling(line.mode)?SCROLL:line.mode==4?BOTTOM:line.mode==5?TOP:ADVANCED;
        if((types&kind)!=0||((types&COLOR)!=0&&(line.color&0xffffff)!=0xffffff))return true;
        if(words.length==0||words[0].isEmpty())return false;
        String text=line.text.toLowerCase(Locale.ROOT);
        for(String word:words)if(text.contains(word))return true;
        return false;
    }
    boolean compact(){return fold||(types&REPEAT)!=0;}
    // Local ranking, scoped to two seconds so quieter passages still get comments.
    // Keep repeated instances of an accepted line for the on-screen counter.
    List<DmPacket.Line> select(List<DmPacket.Line> raw,int mode){
        List<DmPacket.Line> visible=new ArrayList<>(raw.size());
        for(DmPacket.Line line:raw)if(!blocked(line))visible.add(line);
        if(mode<=0)return visible;
        int cap=mode==1?4:2;
        Comparator<DmPacket.Line> byScore=Comparator.comparingInt((DmPacket.Line l)->l.weight)
            .thenComparingLong(l->l.likes).reversed();
        List<DmPacket.Line> chosen=new ArrayList<>();
        for(int i=0;i<visible.size();){
            int end=i+1,window=visible.get(i).ms/2000;
            while(end<visible.size()&&visible.get(end).ms/2000==window)end++;
            List<DmPacket.Line> span=visible.subList(i,end);
            if(span.size()<=cap)chosen.addAll(span);
            else{
                List<DmPacket.Line> ranked=new ArrayList<>(span);ranked.sort(byScore);
                Set<String> accepted=new HashSet<>();
                for(DmPacket.Line l:ranked){
                    accepted.add(l.text);
                    if(accepted.size()==cap)break;
                }
                for(DmPacket.Line l:span)if(l.own||(fold?accepted.contains(l.text):accepted.remove(l.text)))chosen.add(l);
            }
            i=end;
        }
        return chosen;
    }
    static int clamp(int n,int min,int max){return Math.max(min,Math.min(max,n));}
    static int fontPixels(int percent,float density,boolean landscape){
        float baseDp=landscape?20f:16f;
        return Math.round(baseDp*density*clamp(percent,MIN_SIZE,MAX_SIZE)/100f);
    }
    static int alpha(int pct){return Math.round(clamp(pct,MIN_ALPHA,MAX_ALPHA)*2.55f);}
    static float fraction(int area){return Math.min(4,1+clamp(area,0,4))*.25f;}
}
