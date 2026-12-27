package dev.qingying.viewer;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class WbiTest {
    private static final String KEY="0123456789abcdef0123456789abcdef";
    private static int tests;
    private static void ok(boolean valid){if(!valid)throw new AssertionError("WBI check "+(tests+1));tests++;}
    public static void main(String[] args)throws Exception{
        var fields=Wbi.fields("name","猫!(*') +/%","empty","","wts","1","w_rid","unused");
        String actual=Wbi.query(fields,KEY,1700000000L);
        String clean="empty=&name=%E7%8C%AB%20%2B%2F%25&wts=1700000000";
        ok(actual.equals("empty=&name=%E7%8C%AB!(*')%20%2B%2F%25&wts=1700000000&w_rid="+AppSign.sign(clean,KEY)));
        ok("unused".equals(fields.get("w_rid"))&&fields.get("wts").equals("1"));
        ok(!actual.equals(Wbi.query(fields,KEY,1700000001L)));
        ok(Wbi.rejected(-403,"invalid w_rid")&&Wbi.rejected(-400,"WBI签名已过期"));
        for(int code:new int[]{0,-101,-352,-412,-10403,6002003,429})ok(!Wbi.rejected(code,"签名错误"));
        ok(!Wbi.rejected(-403,"访问权限不足"));
        Wbi cache=new Wbi();
        AtomicInteger count=new AtomicInteger();
        Callable<String> load=()->{count.incrementAndGet();return KEY;};
        long now=1700000000000L;
        ok(cache.prepare(now,Runnable::run,load).get().equals(KEY));
        cache.prepare(now+1000,Runnable::run,load).get();
        ok(count.get()==1);
        cache.prepare(now+86400000,Runnable::run,load).get();
        ok(count.get()==2);
        Wbi signed=new Wbi();
        signed.seed(KEY);
        AtomicInteger sends=new AtomicInteger();
        ok(signed.read(Runnable::run,load,()->2000L,(key,ts)->sends.incrementAndGet(),value->value==1)==2);
        ok(count.get()==3&&sends.get()==2);
        signed.read(Runnable::run,load,()->2000L,(key,ts)->sends.incrementAndGet(),v->true);
        ok(count.get()==4&&sends.get()==4);
        try{signed.read(Runnable::run,load,()->0L,(key,ts)->true,v->false);throw new AssertionError();}
        catch(java.net.SocketTimeoutException expected){ok(count.get()==4);}
        Wbi failed=new Wbi();
        try{failed.read(Runnable::run,()->{throw new IOException();},()->1000L,(k,t)->k,v->false);throw new AssertionError();}
        catch(IOException expected){ok(failed.read(Runnable::run,load,()->1000L,(k,t)->k,v->false).equals(KEY));}
        Wbi shared=new Wbi();
        ExecutorService jobs=Executors.newFixedThreadPool(9);
        try{
            AtomicInteger created=new AtomicInteger();
            CountDownLatch start=new CountDownLatch(8),release=new CountDownLatch(1);
            Callable<String> cold=()->{created.incrementAndGet();release.await();return KEY;};
            List<Future<String>> results=new ArrayList<>();
            for(int i=0;i<8;i++)results.add(jobs.submit(()->{
                start.countDown();
                return shared.read(jobs,cold,()->3000L,(k,t)->k,v->false);
            }));
            ok(start.await(1,TimeUnit.SECONDS));
            try{shared.read(jobs,cold,()->25L,(k,t)->k,v->false);throw new AssertionError();}
            catch(java.net.SocketTimeoutException expected){ok(true);}
            results.get(0).cancel(true);
            release.countDown();
            for(int i=1;i<8;i++)ok(results.get(i).get(2,TimeUnit.SECONDS).equals(KEY));
            ok(created.get()==1);
        }finally{jobs.shutdownNow();}
        System.out.println("PASS "+tests+" WBI encoding, cache, concurrency, cancellation and retry checks.");
    }
}
