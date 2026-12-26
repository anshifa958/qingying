package dev.qingying.viewer;

import android.content.res.Configuration;
import android.text.TextUtils;
import android.view.*;
import android.widget.TextView;
import static dev.qingying.viewer.AppearancePage.*;

/** Real native settings views with an isolated in-memory recommendations fixture. */
final class AppearanceLab {
    private final Lab lab;
    private final MainActivity a;
    AppearanceLab(Lab lab){this.lab=lab;a=lab.a;}
    private View find(View v,String title){
        if(TextUtils.equals(title,v.getContentDescription())||v instanceof TextView t&&TextUtils.equals(title,t.getText()))return v;
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            View child=find(group.getChildAt(i),title);if(child!=null)return child;
        }
        return null;
    }
    private void choose(String label){
        View item=find(a.current(),label);
        while(item!=null&&!item.isClickable()&&item.getParent() instanceof View parent)item=parent;
        lab.check(item!=null&&item.isEnabled()&&item.performClick(),"Cannot select "+label);
    }
    void verify(){
        int yes=Configuration.UI_MODE_NIGHT_YES,no=Configuration.UI_MODE_NIGHT_NO;
        for(int k=0;k<4;k++){
            boolean system=k%2==1,night=k>=2;
            lab.check(resolve(true,night,system?yes:no)==system,"Follow system ignored");
            lab.check(resolve(false,night,system?yes:no)==night,"Manual mode ignored");
        }
        lab.check(a.current()==a.main,"Expected home");
        Library lib=a.lib;
        boolean single=lib.yes("single");
        int before=chosen(lib);
        boolean follow=lib.yes(FOLLOW),dark=Ui.dark;
        lib.option(FOLLOW,false);
        MainPage first=a.main;
        HomePanel.Lane lane=first.home.pages[HomePanel.RECOMMEND];
        lane.started=true;lane.page=23;lane.finished=true;lane.records.clear();lane.records.add(Lab.item(701));
        first.choose(2,false);
        lab.check(find(a.main,"输入视频链接")==null&&find(a.main,"扫一扫")!=null,"Missing scan entry");
        lab.check(a.checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_DENIED,"Camera requested before invoking scanner");
        lab.check(find(a.main,"主题颜色")==null,"Unexpected toolbar theme action");
        choose("设置");
        lab.check(find(a.current(),"主题颜色")==null,"Unexpected theme settings");
        for(int i=0;i<8;i++){
            lab.check(android.graphics.Color.luminance(filled(i))<=.1834f,"White button contrast "+i);
            lab.check(android.graphics.Color.luminance(accent(i,true))>.31f,"Dark theme accent "+i);
            for(int j=0;j<i;j++)lab.check(accent(i,false)!=accent(j,false),"Duplicate light theme");
        }
        choose("首页推荐设置");
        choose(single?"双列模式":"单列模式");lab.check(lib.yes("single")!=single,"Column setting lost");
        choose(single?"单列模式":"双列模式");lab.check(lib.yes("single")==single,"Column restore");
        a.pop();
        lab.check(Ui.palette==before,"Changed palette");
        choose("深色设置");
        lab.check(a.current() instanceof AppearancePage,"Theme mode page missing");
        lab.check(find(a.current(),"深色跟随系统")!=null,"Missing system option");
        a.pop();a.pop();
        choose(dark?"切换浅色":"切换深色");
        lab.check(Ui.dark!=dark&&a.main.index==2,"Toolbar toggle");
        choose(dark?"切换深色":"切换浅色");
        lab.check(Ui.dark==dark&&a.main.index==2,"Toolbar restore");
        HomePanel.Lane result=a.main.home.pages[HomePanel.RECOMMEND];
        lab.check(!result.loading&&result.page==23&&result.records.size()==1&&result.records.get(0).key().equals(Lab.item(701).key()),
            "Theme change refetched recommendations");
        lib.option(FOLLOW,follow);a.main.choose(0,false);
    }
}
