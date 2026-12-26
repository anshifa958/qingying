package dev.qingying.viewer;

/** Auth rules shared by the native forms and the account transport. No Android dependencies. */
final class LoginPolicy {
    private LoginPolicy(){}
    static final long TICKET_MS=300_000;
    static final String MISSING="此版本未配置应用请求签名，暂不能登录。未发送账号信息。";
    static final String UNAVAILABLE="此版本的登录组件不可用。未发送账号信息。";
    static String unavailable(boolean missing,boolean validClient){
        return missing?MISSING:validClient?"":UNAVAILABLE;
    }
    enum Status { VERIFIED, EXPIRED, MISMATCH, UNKNOWN }
    /** The App authorization and the account profile are independently verified. */
    static Status profile(boolean appChecked,String owner,Object code,Object loggedIn,String profileId){
        if(!appChecked||!LoginState.validId(owner))return Status.EXPIRED;
        LoginState.Result result=LoginState.verdict(code,loggedIn);
        if(result==LoginState.Result.GUEST)return Status.EXPIRED;
        if(result!=LoginState.Result.SIGNED_IN||!LoginState.validId(profileId))return Status.UNKNOWN;
        return owner.equals(profileId)?Status.VERIFIED:Status.MISMATCH;
    }
    static boolean active(String owner,String user,String issuer,String client,long issued,long expires,long now){
        return owner!=null&&owner.equals(user)&&issuer!=null&&issuer.equals(client)&&issued>0&&issued<=now&&now<expires;
    }
    /** Configuration and device time are local facts. Only a platform decision can revoke a saved session. */
    enum Restore {
        CHECK, RENEW, VERIFIED, REJECTED, RETRY,
        NO_PROVIDER("登录组件暂不可用。已保留本机会话，恢复原登录组件后将重新核验。"),
        OTHER_PROVIDER("当前登录组件与原会话不匹配。已保留本机会话，恢复原组件后将重新核验。"),
        CLOCK("设备时间早于登录时间。已保留本机会话，请校准时间后重试。");
        final String message;
        Restore(){this("");}
        Restore(String message){this.message=message;}
        boolean paused(){return !message.isEmpty();}
        boolean clearsSession(){return this==REJECTED;}
    }
    static Restore beforeRestore(boolean available,boolean sameProvider,long issued,long renewalAt,long now){
        if(!available)return Restore.NO_PROVIDER;
        if(!sameProvider)return Restore.OTHER_PROVIDER;
        if(now<issued)return Restore.CLOCK;
        return now>=renewalAt?Restore.RENEW:Restore.CHECK;
    }
    static Restore afterRenewalFailure(boolean active,boolean refreshRejected){
        if(active)return Restore.CHECK;
        return refreshRejected?Restore.REJECTED:Restore.RETRY;
    }

    /** The opaque value is usable only for this recipient, issuing context and time window.
     * Claim once before sending. Only an explicit wrong-code response permits another try.
     * Discarding the object on cancel/resend also isolates delayed replies to older attempts. */
    static final class Ticket<T> {
        final T context;
        private final String recipient,value;
        private final long issued;
        private boolean claimed;
        Ticket(T context,String recipient,String value,long now){
            this.context=context;this.recipient=recipient;this.value=value;issued=now;
        }
        synchronized boolean available(String recipient,String value,long now){
            return !claimed&&now>=issued&&now-issued<TICKET_MS&&this.recipient.equals(recipient)
                &&this.value.equals(value);
        }
        synchronized boolean claim(String recipient,String value,long now){
            if(!available(recipient,value,now))return false;
            claimed=true;
            return true;
        }
        synchronized void wrongCode(){claimed=false;}
        synchronized boolean claimed(){return claimed;}
    }
}
