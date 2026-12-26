package dev.qingying.viewer;

/** UI-thread state. The persistent marker is only a reason to re-check with the site. */
class LoginState {
    enum Result { UNKNOWN, GUEST, SIGNED_IN }
    enum Redirect { OPEN_LOGIN, EXPLAIN, RETRY_LATER }
    boolean logged,checking;
    String name="",avatar="",mid="";
    long[] counts;
    private long lastConfirmed;
    private int request;

    final boolean due(boolean marked,boolean pending,long now){
        return !checking&&(marked||pending)&&(lastConfirmed==0||now-lastConfirmed>=60000L);
    }
    final int begin(){
        if(!checking){checking=true;++request;}
        return request;
    }
    final boolean pending(int id){return checking&&id==request;}
    final void cancel(){checking=false;++request;}
    final boolean stop(int id){
        if(!pending(id))return false;
        checking=false;return true;
    }
    static boolean validId(String value){
        if(value==null||!value.matches("[1-9][0-9]{0,18}"))return false;
        try{return Long.parseLong(value)>0;}catch(NumberFormatException invalid){return false;}
    }
    static Result verdict(Object code,Object loggedIn){
        if(!(code instanceof Integer||code instanceof Long))return Result.UNKNOWN;
        long status=((Number)code).longValue();
        if(status==-101)return Result.GUEST;
        if(status!=0||!(loggedIn instanceof Boolean))return Result.UNKNOWN;
        return Boolean.TRUE.equals(loggedIn)?Result.SIGNED_IN:Result.GUEST;
    }
    final boolean confirm(int id,boolean signed,String uid,String label,String icon,long now){
        if(!pending(id)||signed&&!validId(uid))return false;
        if(!signed||!uid.equals(mid))counts=null;
        logged=signed;mid=signed?uid:"";name=signed?label:"";avatar=signed?icon:"";
        lastConfirmed=now;
        return true;
    }
    final boolean acceptCounts(String uid,long dynamic,long following,long followers){
        if(!logged||!mid.equals(uid)||dynamic<0||following<0||followers<0)return false;
        counts=new long[]{dynamic,following,followers};return true;
    }
    final void reset(){
        cancel();logged=false;name="";mid="";avatar="";counts=null;lastConfirmed=0;
    }
    static Redirect redirect(Result result){
        if(result==Result.GUEST)return Redirect.OPEN_LOGIN;
        if(result==Result.SIGNED_IN)return Redirect.EXPLAIN;
        return Redirect.RETRY_LATER;
    }
}
