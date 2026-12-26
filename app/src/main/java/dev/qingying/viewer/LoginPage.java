package dev.qingying.viewer;

import static dev.qingying.viewer.Ui.*;

final class LoginPage extends Page {
    private final SignInPanel panel;
    LoginPage(MainActivity a,Runnable after){
        super(a);panel=new SignInPanel(a,a::pop,user->{
            if(!current()||!a.foreground)return;
            boolean accepted=a.account.accept(user);a.pop();
            if(!accepted){toast(a,"账号验证已失效，请重新登录");return;}
            toast(a,"登录成功");
            if(after!=null)after.run();
        });addView(panel,box(M,M));
    }
    @Override void onForeground(){panel.foreground();}
    @Override void onBackground(){panel.background();}
    @Override void close(){
        panel.close();
        super.close();
        if(a.foreground&&!a.isFinishing())a.root.post(()->{
            if(a.foreground&&!a.isDestroyed()&&a.current()!=this)a.account.resume();
        });
    }
}
