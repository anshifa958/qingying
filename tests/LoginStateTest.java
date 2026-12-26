package dev.qingying.viewer;

import java.util.Arrays;
import static dev.qingying.viewer.LoginState.Result;
import static dev.qingying.viewer.LoginState.Redirect;

/** Offline verification with no Android runtime, remote requests or user input. */
public final class LoginStateTest {
    private static int checks;
    static void expect(boolean ok,String scenario) {
        checks++;
        if(!ok)throw new AssertionError(scenario);
    }
    public static void main(String[] args) {
        LoginState s=new LoginState();
        expect(!s.logged&&!s.due(false,false,1000),"empty device starts as a guest");
        expect(s.due(true,false,1000)&&!s.logged,"cold marker only requests confirmation");
        expect(s.due(false,true,1000)&&!s.logged,"interrupted login is checked without signing anyone in");
        int id=s.begin();
        expect(id==s.begin()&&s.pending(id)&&!s.due(true,false,500),"single in-flight query");
        expect(!s.confirm(id,true,"0","x","",500),"invalid UID");
        expect(!s.confirm(id,true,null,"x","",500)&&!s.logged,"missing UID");
        expect(s.confirm(id,true,"42","演示甲","alpha",1000)&&s.stop(id),"site confirms user A");
        expect(s.logged&&s.name.equals("演示甲")&&s.mid.equals("42")&&s.avatar.equals("alpha"),"display model");
        expect(!s.stop(id)&&!s.confirm(id,false,"","","",1001)&&s.logged,"ignore duplicate response");
        expect(!s.due(true,false,60999)&&s.due(true,false,61000),"one minute foreground refresh");
        expect(s.acceptCounts("42",0,10,20),"accept counts for current account");
        expect(!s.acceptCounts("42",-1,10,20)&&Arrays.equals(s.counts,new long[]{0,10,20}),"reject malformed counts");
        int outage=s.begin();
        expect(s.stop(outage)&&s.logged&&s.due(true,false,61001),"network error keeps prior state and permits retry");
        expect(!s.confirm(outage,false,"","","",61002)&&s.logged,"late response after timeout");
        int fresh=s.begin();
        expect(s.confirm(fresh,true,"42","演示甲更新","alpha2",62000)&&s.stop(fresh)&&s.counts[1]==10,"same owner profile update");
        int change=s.begin();
        expect(s.confirm(change,true,"84","演示乙","beta",63000)&&s.stop(change)&&s.counts==null,"identity change resets statistics");
        expect(!s.acceptCounts("42",1,2,3)&&s.acceptCounts("84",4,5,6),"reject previous account statistics");
        int expired=s.begin();
        expect(s.confirm(expired,false,"84","stale","stale",64000)&&s.stop(expired),"server signs out");
        expect(!s.logged&&s.counts==null&&s.avatar.isEmpty()&&s.name.isEmpty()&&s.mid.isEmpty(),"expired profile cleared");
        expect(!s.acceptCounts("84",4,5,6),"no updates after expiry");
        int aborted=s.begin();
        s.cancel();
        int next=s.begin();
        expect(aborted!=next&&!s.confirm(aborted,true,"42","old","",65000),"canceled request cannot overwrite new request");
        expect(s.confirm(next,true,"84","演示乙","beta",65001)&&s.stop(next),"new sign-in succeeds");
        int stale=s.begin();
        s.reset();
        expect(!s.logged&&!s.checking&&!s.confirm(stale,true,"84","old","",66000),"logout invalidates pending callback");
        expect(s.counts==null&&s.name.isEmpty()&&s.avatar.isEmpty()&&s.mid.isEmpty(),"logout clears presentation data");
        expect(LoginState.redirect(Result.GUEST)==Redirect.OPEN_LOGIN,"expired session redirects to login");
        expect(LoginState.redirect(Result.SIGNED_IN)==Redirect.EXPLAIN,"confirmed profile never loops on protected redirect");
        expect(LoginState.redirect(Result.UNKNOWN)==Redirect.RETRY_LATER,"outage never fakes a login or logout");
        expect(LoginState.verdict(-101,null)==Result.GUEST,"explicit guest response");
        expect(LoginState.verdict(0,false)==Result.GUEST,"well-formed signed-out response");
        expect(LoginState.verdict(0,true)==Result.SIGNED_IN,"well-formed authenticated response");
        expect(LoginState.verdict(0,null)==Result.UNKNOWN,"missing login field is not logout");
        expect(LoginState.verdict(0,"false")==Result.UNKNOWN,"type change retained for retry");
        expect(LoginState.verdict(-412,false)==Result.UNKNOWN,"platform restriction keeps session");
        expect(LoginState.verdict(500,true)==Result.UNKNOWN,"transient error cannot confirm session");
        expect(LoginState.verdict(0L,true)==Result.SIGNED_IN,"valid long code");
        for(Object malformed:new Object[]{null,"0","-101",-101.1,0.1,0.0,4294967296L,4294967195L})
            expect(LoginState.verdict(malformed,true)==Result.UNKNOWN,"malformed status cannot sign in or clear a saved session");
        expect(LoginState.validId("9223372036854775807"),"largest profile id");
        expect(!LoginState.validId("9223372036854775808"),"unrepresentable id");
        System.out.println("PASS "+checks+" login lifecycle checks using synthetic profile data.");
    }
}
