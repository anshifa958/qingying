package dev.qingying.viewer;

import java.io.*;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.regex.Pattern;

/** A single in-memory key per login session. Never cache query strings or responses. */
final class Wbi {
    private static final Pattern OMIT=Pattern.compile("[!'()*]");
    static TreeMap<String,String> fields(String... pairs){
        TreeMap<String,String> out=new TreeMap<>();
        for(int i=0;i<pairs.length;i+=2){
            if(out.put(pairs[i],pairs[i+1])!=null)throw new IllegalArgumentException("Duplicate WBI field");
        }
        return out;
    }
    static String query(Map<String,String> fields,String mix,long seconds){
        if(mix==null||mix.length()!=32||seconds<=0)throw new IllegalArgumentException("WBI inputs");
        TreeMap<String,String> original=new TreeMap<>(fields);
        original.remove("w_rid");
        original.put("wts",Long.toString(seconds));
        // Keep the actual search term intact. PiliPlus filters the signing input only.
        TreeMap<String,String> canonical=new TreeMap<>();
        original.forEach((name,value)->canonical.put(name,OMIT.matcher(value).replaceAll("")));
        String unsigned=AppSign.canonical(original);
        return unsigned+"&w_rid="+AppSign.sign(original.equals(canonical)?unsigned:AppSign.canonical(canonical),mix);
    }
    static boolean rejected(int code,String detail){
        // A permission, challenge or rate-limit response alone never warrants replay.
        if(code!=-400&&code!=-403&&code!=-3)return false;
        String msg=detail.toLowerCase(Locale.ROOT);
        if(msg.contains("签名错误")||msg.contains("签名已过期")||msg.contains("签名验证失败"))return true;
        return (msg.contains("w_rid")||msg.contains("wbi"))&&(msg.contains("invalid")||msg.contains("expired")
            ||msg.contains("错误")||msg.contains("失效")||msg.contains("过期")||msg.contains("失败"));
    }

    private long day;
    private FutureTask<String> current;
    private static long day(long millis){return (millis+8*3600000L)/86400000L;}
    synchronized void seed(String mix){
        if(mix==null||mix.length()!=32)return;
        day=day(System.currentTimeMillis());
        current=new FutureTask<>(()->mix);
        current.run();
    }
    // Loading runs outside the playback pool. Cancelling a page must not cancel another
    // reader's key fetch. Failed loads can be retried by the next independent request.
    synchronized FutureTask<String> prepare(long now,Executor executor,Callable<String> load){
        if(current!=null&&day==day(now))return current;
        day=day(now);
        FutureTask<String> task=new FutureTask<String>(()->{
            String value=load.call();
            if(value==null||value.length()!=32)throw new IOException("WBI unavailable");
            return value;
        }){
            @Override protected void done(){
                try{get();}
                catch(InterruptedException error){Thread.currentThread().interrupt();}
                catch(ExecutionException|CancellationException failed){discard(this);}
            }
        };
        current=task;
        try{executor.execute(task);}
        catch(RuntimeException failure){discard(task);throw failure;}
        return task;
    }
    private synchronized void discard(FutureTask<String> old){if(old==current)current=null;}
    interface Read<T>{T get(String mix,long seconds)throws Exception;}
    <T> T read(Executor executor,Callable<String> load,LongSupplier wait,Read<T> request,Predicate<T> expired)throws Exception{
        for(int pass=0;;pass++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            long budget=wait.getAsLong();
            if(budget<=0)throw new SocketTimeoutException();
            FutureTask<String> task=prepare(System.currentTimeMillis(),executor,load);
            String mix;
            try{mix=task.get(budget,TimeUnit.MILLISECONDS);}
            catch(InterruptedException cancelled){Thread.currentThread().interrupt();throw cancelled;}
            catch(TimeoutException e){throw new SocketTimeoutException();}
            catch(ExecutionException e){
                discard(task);
                if(e.getCause() instanceof Exception failure)throw failure;
                throw e;
            }
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            T response=request.get(mix,System.currentTimeMillis()/1000);
            if(!expired.test(response))return response;
            discard(task);
            if(pass>0)return response;
        }
    }
}
