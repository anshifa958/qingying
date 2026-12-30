package dev.qingying.viewer;

public final class WindowLayoutTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        for(int scale:new int[]{1,2,3,4}){
            int last=0;
            for(int w=180;w<=1920;w++){
                int count=WindowLayout.columns(w*scale,300*scale,190*scale,2,5);
                check(count>=last&&count<=5);
                if(w<300)check(count==1);
                if(w>=300&&w<570)check(count==2);
                if(w==600)check(count==3);
                if(w==800)check(count==4);
                if(w>=950)check(count==5);
                last=count;
            }
        }
        check(WindowLayout.columns(326,346,132,3,7)==2);
        check(WindowLayout.columns(406,346,132,3,7)==3);
        check(WindowLayout.videoHeight(360,800,154)==203);
        check(WindowLayout.videoHeight(760,200,154)==112);
        check(WindowLayout.finderSize(360,800,520,300)==255);
        check(WindowLayout.finderSize(800,320,68,300)==68);
        check(WindowLayout.finderSize(800,200,-16,300)==0);
    }
}
