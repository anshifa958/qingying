package dev.qingying.viewer;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

/** Run without presenting a test Activity or collecting UI content from the foreground app. */
public final class OfflinePassportTest extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle results=new Bundle();
        int result=Activity.RESULT_CANCELED;
        try{
            Lab lab=(Lab)getTargetContext().getApplicationContext();
            if(!"dev.qingying.viewer.lab".equals(lab.getPackageName())
                    ||lab.checkSelfPermission(android.Manifest.permission.INTERNET)!=android.content.pm.PackageManager.PERMISSION_DENIED)
                throw new AssertionError("Offline test package required");
            if(Session.active!=null||Session.stored(lab))throw new AssertionError("Expected empty synthetic test account");
            int count=new PassportProtocolLab(lab).exercise();
            int scans=new ScanApprovalLab().exercise();
            if(Session.active!=null||Session.stored(lab))throw new AssertionError("Synthetic account retained");
            results.putInt("scanChecks",scans);
            results.putString("result","PASS "+(count+scans)+" offline authentication scenarios");
            result=Activity.RESULT_OK;
        }catch(Throwable e){
            results.putString("result","FAIL "+e.getClass().getSimpleName()+" "+e.getStackTrace()[0]);
        }
        finish(result,results);
    }
}
