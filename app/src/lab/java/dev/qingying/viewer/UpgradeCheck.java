package dev.qingying.viewer;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

/** Separate offline package. Only seed may create the account. Next must read it after install -r. */
final class UpgradeCheck {
    static final String ID="dev.qingying.viewer.upgradecheck";
    private static void require(boolean ok){if(!ok)throw new AssertionError("Upgrade persistence check failed");}
    static void run(MainActivity a){
        require(ID.equals(a.getPackageName()));
        require(a.checkSelfPermission(android.Manifest.permission.INTERNET)==android.content.pm.PackageManager.PERMISSION_DENIED);
        SharedPreferences prefs=a.getSharedPreferences("lab_upgrade",Context.MODE_PRIVATE);
        try{
            if(BuildConfig.VERSION_NAME.endsWith("-lab-seed")){
                require(!Session.stored(a)&&!a.restoring);
                Passport.User user=new Passport.User();
                user.session=new Session();
                user.session.acceptApp(AppGrantLab.reply("314",86400L),AppPassport.installed,AppGrant.now());
                user.box=user.session.seal();user.install(a);
                require(prefs.edit().putInt("from",BuildConfig.VERSION_CODE).commit());
                require(Session.stored(a)&&"314".equals(Session.restore(a).uid()));
                Log.i("QYUpgrade","PASS seed");
            }else{
                require(BuildConfig.VERSION_NAME.endsWith("-lab-next"));
                require(a.restoring&&Session.stored(a)&&Session.active==null);
                require(prefs.getInt("from",-1)==BuildConfig.VERSION_CODE-1);
                Session restored=Session.restore(a);
                require("314".equals(restored.uid())&&"offline-verify".equals(restored.csrf())
                    &&restored.cookies().contains("SESSDATA=offline-test"));
                require(restored.appActive(AppPassport.installed,AppGrant.now()));
                LoginState state=new LoginState();
                require(state.due(true,false,1000)&&!state.logged);
                int check=state.begin();
                require(state.confirm(check,true,restored.uid(),"demo","",1000)&&state.stop(check));
                require(state.logged&&restored.uid().equals(state.mid));
                Log.i("QYUpgrade","PASS next");
            }
        }catch(Exception ignored){throw new AssertionError("Unable to seal or restore upgrade fixture");}
    }
    private UpgradeCheck(){}
}
