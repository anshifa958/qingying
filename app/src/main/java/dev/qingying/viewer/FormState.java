package dev.qingying.viewer;

/** UI-thread login state. Never owns a password, SMS code or saved account. */
final class FormState {
    static final int SMS=0,PASSWORD=1;
    static final String[] TABS={"验证码登录","密码登录"};
    private static final long COOLDOWN_MS=60000;
    private int mode=SMS,epoch;
    private boolean visible,working,complete,smsDispatched;
    private long retryAt,expires;
    private String number="",country="",ticket="";
    int mode(){return mode;}
    boolean visible(){return visible&&!complete;}
    boolean busy(){return working;}
    void foreground(){if(!complete)visible=true;}
    void background(){visible=false;invalidate();}
    boolean select(int tab){
        if(!visible()||tab<0||tab>=TABS.length||tab==mode)return false;
        invalidate();mode=tab;return true;
    }
    int begin(){
        if(!visible()||working)return -1;
        working=true;smsDispatched=false;return ++epoch;
    }
    boolean pending(int stamp){return visible()&&working&&stamp==epoch;}
    boolean finish(int stamp){
        if(!pending(stamp))return false;
        working=false;return true;
    }
    boolean accept(int stamp){
        if(!finish(stamp))return false;
        complete=true;forget();invalidate();return true;
    }
    void invalidate(){epoch++;working=false;}
    void forget(){number=country=ticket="";expires=0;}
    void close(){background();forget();complete=true;retryAt=0;}
    int remaining(long now){
        return (int)Math.min(60,Math.max(0,(retryAt-now+999)/1000));
    }
    boolean dispatchSms(int stamp,long now){
        if(mode!=SMS||!pending(stamp)||smsDispatched||remaining(now)>0)return false;
        // A challenge can keep this request pending. Only an accepted ticket starts the cooldown.
        forget();smsDispatched=true;return true;
    }
    boolean sent(int stamp,String prefix,String phone,String secret,long now){
        if(mode!=SMS||!pending(stamp)||!smsDispatched||!phone(prefix,phone)
            ||secret==null||secret.length()>2048||secret.trim().isEmpty())return false;
        country=prefix;number=phone;ticket=secret;expires=now+LoginPolicy.TICKET_MS;
        retryAt=now+COOLDOWN_MS;
        return finish(stamp);
    }
    boolean matches(String prefix,String phone){
        return !ticket.isEmpty()&&number.equals(phone)&&country.equals(prefix);
    }
    String ticket(String prefix,String phone,long now){
        if(expires<=now)forget();
        return matches(prefix,phone)?ticket:"";
    }
    static boolean phone(String prefix,String digits){
        if(prefix==null||digits==null||!prefix.matches("[1-9][0-9]{0,3}"))return false;
        if(prefix.equals("86"))return digits.matches("1[3-9][0-9]{9}");
        return digits.matches("[0-9]{4,14}")&&prefix.length()+digits.length()<=15;
    }
    static boolean code(String s){return s!=null&&s.matches("[0-9]{4,8}");}
    static boolean user(String s){
        if(s==null||s.trim().length()<3||s.length()>128)return false;
        for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i))||Character.isWhitespace(s.charAt(i)))return false;
        return true;
    }
}
