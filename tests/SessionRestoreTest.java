package dev.qingying.viewer;

import static dev.qingying.viewer.LoginPolicy.*;
import static dev.qingying.viewer.LoginPolicy.Restore.*;

/** State transitions for an existing encrypted account across installs and transient failures. */
public final class SessionRestoreTest {
    private static int checks;
    private static void check(boolean ok,String message){
        checks++;if(!ok)throw new AssertionError(message);
    }
    public static void main(String[] args){
        long issued=100,renewAt=180;
        check(beforeRestore(false,false,issued,renewAt,130)==NO_PROVIDER,"unavailable provider before issuer match");
        check(beforeRestore(false,true,issued,renewAt,130)==NO_PROVIDER,"no provider with cached local identity");
        check(beforeRestore(true,false,issued,renewAt,130)==OTHER_PROVIDER,"different provider");
        check(beforeRestore(true,true,issued,renewAt,99)==CLOCK,"clock rollback");
        for(Restore paused:new Restore[]{NO_PROVIDER,OTHER_PROVIDER,CLOCK}){
            check(paused.paused()&&!paused.clearsSession()&&paused!=VERIFIED,"held sessions stay on disk, never logged in");
        }
        check(beforeRestore(true,true,issued,renewAt,130)==CHECK,"same config restored requires verification");
        check(beforeRestore(true,true,issued,renewAt,179)==CHECK,"pre-renewal");
        check(beforeRestore(true,true,issued,renewAt,180)==RENEW,"renewal boundary");
        check(beforeRestore(true,true,issued,renewAt,210)==RENEW,"expired access can still be refreshed");
        check(afterRenewalFailure(true,false)==CHECK,"transient renewal failure rechecks old live grant");
        check(afterRenewalFailure(true,true)==CHECK,"rejected refresh does not invalidate old live grant");
        check(afterRenewalFailure(false,false)==RETRY,"offline with expired grant preserves refresh material");
        check(afterRenewalFailure(false,true)==REJECTED,"explicit rejection with no live grant");
        for(Restore state:Restore.values()){
            check(state.clearsSession()==(state==REJECTED),"only definitive rejection clears persisted state");
        }
        System.out.println("PASS "+checks+" saved-session restoration checks.");
    }
}
