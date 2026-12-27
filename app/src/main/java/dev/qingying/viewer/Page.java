package dev.qingying.viewer;

import android.widget.FrameLayout;
import android.view.View;
import java.util.*;
import java.util.concurrent.Future;

abstract class Page extends FrameLayout{
    final MainActivity a;
    final Library lib;
    private final List<Future<?>> tasks=new ArrayList<>();
    boolean ended;
    Page(MainActivity app){super(app);a=app;lib=a.lib;setBackgroundColor(Ui.paper);setClickable(true);}
    <T> Future<?> request(Bili.Job<T> task,Bili.Success<T> ok,Bili.Failure fail){
        return submit(task,ok,fail,false);
    }
    <T> Future<?> playbackRequest(Bili.Job<T> task,Bili.Success<T> ok,Bili.Failure fail){
        return submit(task,ok,fail,true);
    }
    private <T> Future<?> submit(Bili.Job<T> task,Bili.Success<T> ok,Bili.Failure fail,boolean playback){
        tasks.removeIf(Future::isDone);
        Future<?> job=Bili.load(task,v->{if(!ended)ok.accept(v);},s->{if(!ended)fail.fail(s);},playback);
        tasks.add(job);return job;
    }
    boolean current(){return !ended&&a.current()==this;}
    boolean back(){return false;}
    void onForeground(){}
    void onBackground(){}
    void accountChanged(){}
    void countsChanged(){}
    void relationChanged(long mid,int action){}
    void close(){ended=true;for(Future<?> t:tasks)t.cancel(true);tasks.clear();}
}
