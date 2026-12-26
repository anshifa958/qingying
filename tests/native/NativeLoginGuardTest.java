package dev.qingying.viewer;

import android.text.Editable;
import java.lang.reflect.Proxy;

/** Run with the compiled Android lab classes and SDK stubs. No Android runtime or network needed. */
public final class NativeLoginGuardTest {
    private static int blocked;
    private static final class NoTransport extends PassportForms {
        int calls;
        NoTransport(){super(new AppPassport.QingYing(null));}
        @Override okhttp3.Response exchange(okhttp3.Request request){
            calls++;throw new AssertionError("Missing configuration must not reach transport");
        }
    }
    private interface Operation {void run()throws Exception;}
    private static void check(Operation action)throws Exception{
        try{action.run();throw new AssertionError("Unexpected success");}
        catch(Bili.Problem error){
            if(!LoginPolicy.MISSING.equals(error.getMessage()))throw new AssertionError("Expected a local-only diagnostic");
            blocked++;
        }
    }
    public static void main(String[] args)throws Exception{
        NoTransport api=new NoTransport();
        Editable sample=(Editable)Proxy.newProxyInstance(Editable.class.getClassLoader(),new Class<?>[]{Editable.class},
            (proxy,method,in)->{
                if(method.getName().equals("length"))return 8;
                if(method.getName().equals("getChars")){java.util.Arrays.fill((char[])in[2],'x');return null;}
                throw new AssertionError("Unexpected form read");
            });
        check(()->api.send("86","13000000000",null));
        check(()->api.sms("86","13000000000","000042","test-only"));
        check(()->api.password("test@example.invalid",new PassportForms.Secret(sample),null));
        check(api::registration);
        check(()->api.info("test-only"));
        check(()->api.refresh("test-only","other-test-only"));
        check(()->api.confirm("test-only","other-test-only","314","test-only"));
        check(()->api.client.prepare(AppPassport.Action.SEND,new okhttp3.FormBody.Builder().build()));
        Passport.Recovery held=Passport.resume(new Session(),api);
        if(held.state!=LoginPolicy.Restore.NO_PROVIDER||held.user!=null||held.state.clearsSession())
            throw new AssertionError("Missing component must hold the saved session without activating it");
        if(api.calls!=0||blocked!=8)throw new AssertionError("Preflight did not block each operation");
        System.out.println("PASS "+blocked+" missing-provider guards and 1 paused restoration with zero transport calls.");
    }
}
