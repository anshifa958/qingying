package dev.qingying.viewer;

public final class DanmakuClockTest {
    private static int checks;
    private static void check(boolean value,String what){
        checks++;
        if(!value)throw new AssertionError(what);
    }
    private static void near(double actual,double expected,String what){
        check(Math.abs(actual-expected)<1e-6,what+" expected "+expected+", got "+actual);
    }
    private static void holdAndRelease(){
        DanmakuClock c=new DanmakuClock();
        check(c.sample(0,1000,true,1),"first sample");
        check(!c.sample(500,1470,true,2),"old sample at long press");
        near(c.position(500),1500,"position continuous");
        near(c.velocity(500),1,"initial velocity");
        near(c.velocity(550),1.5,"ramp midpoint");
        near(c.position(550),1559.375,"integrated position");
        c.sample(550,1600,true,2);
        near(c.velocity(600),2,"periodic sample does not restart ramp");
        near(c.position(600),1650,"ramp end");
        c.sample(700,1900,true,1);
        near(c.velocity(700),2,"release continuous");
        near(c.velocity(750),1.5,"release midpoint");
        near(c.velocity(800),1,"restored");
        near(c.position(800),2000,"no accumulated drift");
        c.sample(1000,2200,true,3);
        c.sample(1025,2275,true,1);
        near(c.velocity(1025),1.3125,"quick release continues instantaneous speed");
        near(c.position(1025),2227.734375,"quick release continues instantaneous position");
        near(c.velocity(1125),1,"quick release restored");
    }
    private static void rateOptions(){
        DanmakuClock gesture=new DanmakuClock();
        gesture.sample(0,0,true,1);gesture.sample(1500,1500,true,3);
        near(gesture.scroll(1600)-gesture.scroll(1500),200,"transition to 3x");
        near(gesture.scroll(3600)-gesture.scroll(1600),6000,"3x hold");
        gesture.sample(3600,7800,true,1);
        near(gesture.scroll(3700)-gesture.scroll(3600),200,"release from 3x");
        near(gesture.scroll(4700)-gesture.scroll(3700),1000,"resume 1x");
        double[] scales={.5,.75,1,1.5,2};
        for(int i=0;i<4;i++)check(DanmakuClock.fromFourSteps(i)==i+1,"legacy preference");
        for(int i=0;i<5;i++){
            int a=DanmakuClock.duration(i);
            check(Math.abs(6800.0/a-scales[i])<.001,"rate "+i);
            for(int j=0;j<5;j++){
                int b=DanmakuClock.duration(j);
                for(int offset=0;offset<a;offset+=137){
                    long start=DanmakuClock.retime(85000,85000-offset,a,b);
                    check(Math.abs((85000-start)/(double)b-offset/(double)a)<.00015,"preserve line position");
                }
            }
        }
    }
    private static void releaseFrames(){
        for(float normal:new float[]{.5f,1f,1.5f,2f}){
            DanmakuClock c=new DanmakuClock();
            c.sample(0,0,true,normal);
            c.sample(100,Math.round(normal*100),true,3);
            double last=c.scroll(900);
            c.sample(900,Math.round(last)-180,true,normal);
            near(c.scroll(900),last,"release preserves the last rendered position");
            double velocity=3;
            for(int frame=1;frame<=20;frame++){
                int time=900+Math.round(frame*1000/120f);
                if(frame==4)c.sample(time,Math.round(last)-100,true,normal);
                check(c.scroll(time)>last,"rolling text never reverses on release");
                check(c.velocity(time)<=velocity&&c.velocity(time)>=normal,"smooth deceleration without undershoot");
                velocity=c.velocity(time);last=c.scroll(time);
            }
            near(velocity,normal,"restore the viewer's selected speed");
        }
    }
    private static void audioLag(){
        DanmakuClock c=new DanmakuClock();
        c.sample(0,0,true,1);
        c.sample(500,500,true,2);
        near(c.scroll(600),650,"first 100ms ramp");
        for(int t=750;t<=3500;t+=250){
            c.sample(t,2L*t-750,true,2);
            near(c.scroll(t+250)-c.scroll(t),500,"old audio samples must not slow moving lines");
            near(c.velocity(t+100),2,"steady long press");
        }
        check(Math.abs(c.position(3500)-6250)<10,"schedule follows lagging audio");
        c.sample(3750,6750,true,1);
        near(c.scroll(3850)-c.scroll(3750),150,"release ramp");
        for(int t=4000;t<=7000;t+=250){
            c.sample(t,t+3250,true,1);
            near(c.scroll(t+250)-c.scroll(t),250,"catch-up must not speed up visible text");
        }
        check(Math.abs(c.position(7000)-10250)<10,"release recovers schedule");
        double last=c.scroll(7100);
        c.freeze(7100);
        near(c.scroll(7800),last,"freeze both clocks");
        c.sample(7900,10350,true,1);
        near(c.scroll(7900),last,"continuous on resume");
        c.sample(8000,30000,true,1);
        near(c.scroll(8000),30000,"seek resets both clocks");
    }
    private static void slowAndPause(){
        DanmakuClock c=new DanmakuClock();
        c.sample(0,1000,true,3);
        c.sample(200,1600,true,.5f);
        c.sample(450,1550,true,.5f);
        for(long t=450;t<750;t++){
            check(c.position(t+1)>c.position(t),"0.5x moved backwards");
            check(c.velocity(t)>=.425-1e-6,"excessive negative correction");
        }
        double before=c.position(750);
        c.freeze(750);
        c.sample(900,1800,false,1);
        near(c.position(2300),before,"pause/buffering holds exact position");
        near(c.velocity(2300),0,"paused velocity");
        check(!c.running()&&c.delayUntil(2300,5000)==-1,"pause stops wakeups");
        c.sample(2300,1800,true,1);
        near(c.position(2300),before,"resume position");
        check(c.position(2350)>before,"resumes running");
        check(c.sample(2500,22000,true,1),"discontinuity");
        near(c.position(2500),22000,"seek location");
        c.reset();
        check(!c.ready()&&!c.running()&&c.delayUntil(2700,1)==-1,"source reset");
        c.sample(2700,21700,false,2);
        near(c.position(3100),21700,"short seek while paused");
        c.sample(3100,21700,true,2);
        near(c.velocity(3100),2,"new source does not inherit old ramp");
    }
    private static void wakeups(){
        DanmakuClock c=new DanmakuClock();
        c.sample(0,0,true,1);
        check(c.delayUntil(50,1050)==1000,"one wakeup after long gap");
        c.sample(200,200,true,3);
        check(c.delayUntil(200,1050)==317,"recalculate wakeup at 3x");
        for(float speed:new float[]{3,.5f}){
            c.reset();
            c.sample(0,300,true,1);
            c.sample(400,700,true,speed);
            for(int t=400;t<=550;t+=7){
                long here=(long)c.position(t);
                check(c.delayUntil(t,here)==0,"already due");
                for(int offset:new int[]{1,15,65,123,299,1000,19999}){
                    long due=here+offset,delay=c.delayUntil(t,due);
                    check(delay>0&&c.position(t+delay)>=due-1e-7,"early wake");
                    check(c.position(t+delay-1)<due+1e-7,"late wake");
                }
            }
        }
    }
    public static void main(String[] args){
        holdAndRelease();rateOptions();releaseFrames();audioLag();slowAndPause();wakeups();
        System.out.println("PASS "+checks+" danmaku clock checks.");
    }
}
