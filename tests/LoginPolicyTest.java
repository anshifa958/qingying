package dev.qingying.viewer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import static dev.qingying.viewer.LoginPolicy.*;
import static dev.qingying.viewer.LoginPolicy.Status.*;

/** Runs on a plain JVM. All identities and opaque tickets are synthetic. */
public final class LoginPolicyTest {
    private static int checks;
    private static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        check(MISSING.equals(unavailable(true,true)),"valid package alone cannot authorize login");
        check(!unavailable(true,false).isEmpty()&&!unavailable(false,false).isEmpty(),"missing or invalid client");
        check(unavailable(false,true).isEmpty(),"configured client");
        String phone="86:13000000000";
        Object owner=new Object();
        Ticket<Object> first=new Ticket<>(owner,phone,"synthetic-A",100);
        check(!first.claim(phone,"synthetic-A",99),"clock rollback");
        check(!first.claim("1:13000000000","synthetic-A",101),"wrong region");
        check(!first.claim("86:13000000001","synthetic-A",101),"wrong recipient");
        check(!first.claim(phone,"synthetic-B",101),"wrong ticket");
        check(first.context==owner&&first.claim(phone,"synthetic-A",101),"original context");
        check(!first.claim(phone,"synthetic-A",102),"duplicate submit");
        first.wrongCode();
        check(first.claim(phone,"synthetic-A",103),"explicit typo retry");
        check(!first.available(phone,"synthetic-A",104),"cannot replay after acceptance or escalation");
        Ticket<Object> second=new Ticket<>(new Object(),phone,"synthetic-B",105);
        first.wrongCode();
        check(!second.available(phone,"synthetic-A",106),"stale callback isolated");
        check(second.available(phone,"synthetic-B",104+TICKET_MS),"last millisecond");
        check(!second.claim(phone,"synthetic-B",105+TICKET_MS),"exact expiry");
        Ticket<Object> safety=new Ticket<>(owner,"314","synthetic-C",200);
        AtomicInteger claimed=new AtomicInteger();
        CountDownLatch start=new CountDownLatch(1);
        Thread[] pool=new Thread[8];
        for(int i=0;i<pool.length;i++){
            pool[i]=new Thread(()->{
                try{start.await();}catch(InterruptedException e){throw new AssertionError(e);}
                if(safety.claim("314","synthetic-C",205))claimed.incrementAndGet();
            });pool[i].start();
        }
        start.countDown();for(Thread worker:pool)worker.join();
        check(claimed.get()==1,"safety ticket has exactly one claimant");
        check(profile(false,"314",0,true,"314")==EXPIRED,"cookies alone never count");
        check(profile(true,"314",0,true,"315")==MISMATCH,"profile belongs to another user");
        check(profile(true,"314",0,true,"314")==VERIFIED,"both checks agree");
        check(profile(true,"314",0,false,"314")==EXPIRED,"signed-out profile");
        check(profile(true,"314",-101,null,null)==EXPIRED,"explicit rejection");
        check(profile(true,"314",-412,false,null)==UNKNOWN,"transient rejection preserves current account");
        check(profile(true,"314",0,true,null)==UNKNOWN,"profile missing ID");
        check(profile(true,"314","0",true,"314")==UNKNOWN,"malformed success");
        check(!active("314","314","issuer","other",100,120,110),"issuer mismatch");
        check(!active("314","315","issuer","issuer",100,120,110),"token UID mismatch");
        check(!active("314","314","issuer","issuer",100,120,99),"before issuance");
        check(active("314","314","issuer","issuer",100,120,119),"last valid second");
        check(!active("314","314","issuer","issuer",100,120,120),"expired before confirmation");
        System.out.println("PASS "+checks+" native App login policy checks.");
    }
}
