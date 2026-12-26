package dev.qingying.viewer;

import java.util.*;
import static dev.qingying.viewer.DanmakuRules.*;

public final class DanmakuRulesTest {
    private static int n;
    static void check(boolean value,String what){n++;if(!value)throw new AssertionError(what);}
    public static void main(String[] args)throws Exception{
        DmPacket.Line l=new DmPacket.Line();l.text="Hello世界";
        check(alpha(37)==94&&alpha(0)==51&&alpha(120)==255,"opacity");
        check(fontPixels(80,3.25f,false)==42&&fontPixels(80,3.25f,true)==52,"80% at 520 dpi");
        check(fontPixels(100,3.25f,false)==52&&fontPixels(100,3.25f,true)==65,"100% at 520 dpi");
        check(fontPixels(80,2.5f,false)==32&&fontPixels(80,2.5f,true)==40,"scale with density");
        check(fontPixels(0,2,false)==16&&fontPixels(250,2,true)==80,"font slider limits");
        check(fraction(0)==.25f&&fraction(1)==.5f&&fraction(2)==.75f&&fraction(3)==1&&fraction(4)==1,"areas");
        check(terms("\n Hello \n hello\r\n 世界 \n").equals("Hello\n世界"),"normalize local words");
        check(count("")==0&&count("one\ntwo")==2,"count");
        check(new DanmakuRules(0,false,"HEllo").blocked(l),"case insensitive");
        check(new DanmakuRules(0,false,"世界").blocked(l),"contains");
        check(!new DanmakuRules(0,false,"").blocked(l),"unblock without rewriting source");
        check(!new DanmakuRules(0,false,".*").blocked(l),"literal rules");
        check(new DanmakuRules(REPEAT,false,"").compact()&&new DanmakuRules(0,true,"").compact(),"merge repeated text");
        check(!new DanmakuRules(COLOR,false,"").blocked(l),"white text");
        l.color=0xff3366;check(new DanmakuRules(COLOR,false,"").blocked(l),"tinted text");
        l.color=0xffffff;
        int[] target={0,SCROLL,SCROLL,SCROLL,BOTTOM,TOP,SCROLL,ADVANCED};
        for(int mode=1;mode<=7;mode++){
            l.mode=mode;
            for(int bit=1;bit<=ADVANCED;bit*=2)
                check(new DanmakuRules(bit,false,"").blocked(l)==(bit==target[mode]),"mode "+mode+" bit "+bit);
        }
        byte[] advanced={10,5,24,7,58,1,65};
        check(DmPacket.parse(advanced).isEmpty(),"no raw advanced data");
        List<DmPacket.Line> result=DmPacket.parse(advanced,raw->"plain text");
        check(result.size()==1&&result.get(0).text.equals("plain text"),"text fallback");
        advanced[3]=8;check(DmPacket.parse(advanced,raw->"text").isEmpty(),"never display script");
        DmPacket.Line withScore=DmPacket.parse(new byte[]{10,7,58,1,65,72,9,120,3}).get(0);
        check(withScore.weight==9&&withScore.likes==3,"source ranking fields");
        List<DmPacket.Line> raw=new ArrayList<>();
        for(int i=0;i<6;i++){
            DmPacket.Line line=new DmPacket.Line();line.ms=i*400;line.text="line"+i;
            line.weight=i==2?5:1;line.likes=i;raw.add(line);
        }
        DanmakuRules all=new DanmakuRules(0,true,"");
        check(all.select(raw,0).equals(raw),"basic keeps everything");
        check(all.select(raw,1).size()==5,"standard density");
        check(all.select(raw,2).equals(List.of(raw.get(2),raw.get(4),raw.get(5))),"rank then restore order and sparse passages");
        raw.get(0).own=true;
        check(all.select(raw,2).get(0)==raw.get(0),"keep viewer's line at t=0 even with strict ranking");
        check(!new DanmakuRules(0,true,"line0").select(raw,2).contains(raw.get(0)),"own line obeys keyword block");
        check(new DanmakuRules(SCROLL,true,"").select(raw,1).isEmpty(),"own line obeys type block");
        raw.get(0).own=false;
        check(new DanmakuRules(0,true,"LINE2").select(raw,2).equals(List.of(raw.get(3),raw.get(4),raw.get(5))),"filter before ranking");
        raw.get(0).text=raw.get(2).text;
        check(all.select(raw,2).size()==4,"foldable duplicates retained");
        System.out.println("PASS "+n+" danmaku settings and filtering checks.");
    }
}
