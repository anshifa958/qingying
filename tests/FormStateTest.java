package dev.qingying.viewer;

import java.util.Arrays;
import java.util.Random;
import static dev.qingying.viewer.FormState.*;

public final class FormStateTest {
    private static int count;
    private static void check(boolean b,String reason){count++;if(!b)throw new AssertionError(reason);}
    public static void main(String[] args) {
        FormState s=new FormState();
        String n="13000000000";
        check(Arrays.equals(TABS,new String[]{"验证码登录","密码登录"})&&SMS==0&&PASSWORD==1,"two methods in order");
        check(!s.visible()&&s.mode()==SMS&&s.begin()<0&&!s.select(PASSWORD),"unattached guest");
        s.foreground();
        int first=s.begin();
        check(s.pending(first)&&s.begin()<0,"only one request");
        check(!s.select(SMS)&&!s.select(-1)&&!s.select(2)&&s.pending(first),"invalid/no-op tab");
        check(s.select(PASSWORD)&&!s.pending(first)&&!s.accept(first),"late response");
        int pass=s.begin();
        check(!s.dispatchSms(pass,0)&&!s.sent(pass,"86",n,"x",0),"wrong mode");
        check(s.select(SMS)&&!s.accept(pass)&&!s.busy(),"switch back to SMS cancels password submission");
        int interrupted=s.begin();s.background();
        check(!s.visible()&&!s.select(PASSWORD)&&s.begin()<0,"background blocks switching and requests");
        s.foreground();
        check(!s.accept(interrupted)&&s.mode()==SMS&&s.visible(),"pause invalidates SMS request");
        int sms=s.begin();long start=90000;
        check(!s.sent(sms,"86",n,"unsolicited",start)&&s.pending(sms)&&s.remaining(start)==0,"no ticket without dispatch");
        check(s.dispatchSms(sms,start)&&!s.dispatchSms(sms,start),"send only once");
        check(s.remaining(start)==0&&s.pending(sms)&&!s.matches("86",n),"dispatch is not delivery");
        check(!s.dispatchSms(sms,start+70000)&&s.pending(sms),"challenge stays on the same dispatch");
        start+=71000;
        check(s.sent(sms,"86",n,"abc",start),"valid ticket after challenge");
        check(!s.sent(sms,"86",n,"duplicate",start+5000),"duplicate delivery cannot restart the timer");
        check(!s.finish(sms)&&!s.accept(sms),"send cannot sign in");
        check(s.remaining(start)==60&&s.remaining(start+59999)==1&&s.remaining(start+60000)==0,"resend edge");
        check(s.ticket("86",n,start+1).equals("abc"),"ticket delivered");
        check(s.ticket("86","13000000001",start+1).isEmpty()&&s.ticket("1",n,start+1).isEmpty(),"bound to prefix and number");
        check(s.select(PASSWORD)&&s.select(SMS),"return to the SMS form");s.background();s.foreground();
        check(s.remaining(start+13000)==47&&s.ticket("86",n,start+14000).equals("abc"),"timer survives tab and app switches");
        int blocked=s.begin();
        check(!s.dispatchSms(blocked,start+29000)&&!s.sent(blocked,"86",n,"blocked",start+29000)
            &&s.finish(blocked)&&s.ticket("86",n,start+29000).equals("abc"),"blocked dispatch cannot replace the ticket");
        check(!s.ticket("86",n,start+299999).isEmpty()&&s.ticket("86",n,start+300000).isEmpty(),"expiry boundary");
        int cancel=s.begin();check(s.dispatchSms(cancel,start+400000),"resend enabled");
        s.select(PASSWORD);
        check(!s.sent(cancel,"86",n,"expired",start+403000)&&s.remaining(start+403000)==0,"tab cancellation has no cooldown");
        int accepted=s.begin();
        check(s.accept(accepted)&&!s.accept(accepted)&&!s.visible()&&!s.busy(),"success once");
        s.foreground();check(!s.visible()&&!s.select(SMS)&&s.begin()<0,"cannot reopen completed page");
        s.close();check(s.remaining(1)==0&&!s.matches("86",n),"destroy clears ticket and timer");
        FormState resend=new FormState();resend.foreground();
        int initial=resend.begin();
        check(resend.dispatchSms(initial,0)&&resend.sent(initial,"86",n,"first",1),"first code sent");
        int next=resend.begin();
        check(resend.dispatchSms(next,60001)&&resend.ticket("86",n,60001).isEmpty(),"new dispatch retires previous ticket");
        resend.background();resend.foreground();
        check(!resend.sent(next,"86",n,"stale",60002)&&resend.remaining(60002)==0,"background cancellation has no cooldown");
        int rejected=resend.begin();
        check(resend.dispatchSms(rejected,60002)&&resend.finish(rejected)&&resend.remaining(60003)==0,"failure permits immediate retry");
        for(String invalid:new String[]{null,"","  \t","x".repeat(2049)}){
            int attempt=resend.begin();
            check(resend.dispatchSms(attempt,60003)&&!resend.sent(attempt,"86",n,invalid,60004)
                &&resend.finish(attempt)&&resend.remaining(60004)==0&&!resend.matches("86",n),"invalid ticket cannot start timer");
        }
        int retry=resend.begin();
        check(!resend.sent(retry,"86",n,"early",60005)&&resend.dispatchSms(retry,60005),"new stamp requires its own dispatch");
        check(!resend.sent(rejected,"86",n,"old",60006)&&resend.pending(retry)&&resend.remaining(60006)==0,"stale success ignored");
        check(resend.sent(retry,"86",n,"updated",60007)&&resend.remaining(60007)==60&&resend.ticket("86",n,60007).equals("updated"),"retry succeeds");
        check(phone("86",n)&&phone("852","51234567")&&phone("1","2125550100"),"valid numbers");
        check(!phone("86","1300")&&!phone("86","01234567890")&&!phone("+86",n)&&!phone("1","1234 5678"),"invalid numbers");
        check(!phone("012",n)&&!phone("9999","123456789012")&&!phone(null,null),"prefix and E164 bound");
        check(code("0000")&&code("012345")&&code("12345678")&&!code("123")&&!code("12AB")&&!code("123456789"),"code constraints and leading zeros");
        check(user(n)&&user("hello+test@example.org")&&!user(" \n")&&!user("A\nAB")&&!user(null),"account input");
        Random random=new Random(64);
        for(int round=0;round<120;round++){
            FormState mix=new FormState();mix.foreground();int previous=-1;boolean complete=false;
            for(int i=0;i<120;i++){
                int nTab=random.nextInt(TABS.length);
                switch(random.nextInt(6)){
                    case 0:mix.select(nTab);break;
                    case 1:mix.background();break;
                    case 2:mix.foreground();break;
                    case 3:if(!mix.busy())previous=mix.begin();break;
                    case 4:mix.finish(previous);break;
                    case 5:if(mix.accept(previous)){if(complete)throw new AssertionError("duplicate");complete=true;}break;
                }
                if((!mix.visible()&&mix.busy())||complete&&mix.visible()||mix.pending(previous)!=mix.busy())
                    throw new AssertionError("invalid lifecycle");
            }
        }
        System.out.println("PASS "+count+" sign-in checks and 14400 deterministic lifecycle transitions.");
    }
}
