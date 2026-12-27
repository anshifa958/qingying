package dev.qingying.viewer;

import android.content.*;
import android.view.View;
import android.widget.TextView;
import static dev.qingying.viewer.Ui.dp;

/** Use a separate preference file to exercise a new installation and two upgrade paths. */
final class SettingsLab {
    private static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }
    static void verify(Context context){
        String name="qy_settings_test_"+java.util.UUID.randomUUID();
        SharedPreferences prefs=context.getSharedPreferences(name,Context.MODE_PRIVATE);
        Context isolated=new ContextWrapper(context){
            @Override public SharedPreferences getSharedPreferences(String key,int mode){
                if(!"qingying".equals(key))throw new AssertionError("Unexpected preferences");
                return prefs;
            }
        };
        try{
            Library lib=new Library(isolated);
            check(lib.yes("messageCategory")&&lib.number("msgTab")==0,"Initial message tab");
            check(lib.feedSource()==FeedSource.WEB&&!lib.yes("single"),"Home defaults");
            check(Streams.setting(lib,Streams.VIDEO)==116&&Streams.liveSetting(lib)==400,"Quality defaults");
            check(!lib.yes("rememberQuality")&&lib.speed("holdSpeed")==3f&&lib.speed("speed")==1f,"Playback defaults");
            check(!lib.yes("bottomProgress")&&!lib.yes("autoNext")&&lib.yes("autoplay"),"Playback switches");
            check(DanmakuSettings.rules(lib).types==(DanmakuRules.REPEAT|DanmakuRules.BOTTOM)
                &&DanmakuSettings.opacity(lib)==50&&DanmakuSettings.font(lib)==90
                &&DanmakuSettings.region(lib)==3&&DanmakuSettings.rate(lib)==DanmakuClock.NORMAL
                &&DanmakuSettings.priority(lib)==0,"Danmaku defaults");
            check(prefs.getAll().isEmpty(),"Default reads must not save overrides");
            prefs.edit().putInt(Streams.MOBILE,32).putBoolean("loop",true).putInt("dmSize",2)
                .putBoolean("autoNext",true).putFloat("holdSpeed",1.5f).putBoolean("rememberQuality",false).apply();
            Library old=new Library(isolated);
            check(Streams.setting(old,Streams.VIDEO)==32&&old.number("repeatMode")==PlaySequence.SINGLE
                &&DanmakuSettings.font(old)==114,"Preserve legacy settings");
            prefs.edit().putInt(Streams.VIDEO,64).putInt(Streams.WIFI,80).putInt("dmFont",95)
                .putInt("dmBlockTypes",0).putInt("msgTab",3).putString(FeedSource.PREFERENCE,"app").apply();
            Library saved=new Library(isolated);
            check(Streams.setting(saved,Streams.VIDEO)==64&&saved.number("msgTab")==3&&saved.feedSource()==FeedSource.APP
                &&saved.yes("autoNext")&&!saved.yes("rememberQuality")&&saved.speed("holdSpeed")==1.5f
                &&DanmakuSettings.font(saved)==95&&DanmakuSettings.rules(saved).types==0,"Preserve explicit settings");
            prefs.edit().putBoolean("rememberQuality",true).apply();
            check(new Library(isolated).yes("rememberQuality"),"Preserve explicit quality memory opt-in");
        }finally{context.deleteSharedPreferences(name);}
        verifyTags(context);
    }
    private static void verifyTags(Context context){
        SearchPage.HistoryTags tags=new SearchPage.HistoryTags(context);
        int[] actions={0,0};
        for(String term:new String[]{"11","分p","测试非常长的搜索历史记录需要自动换行并在超过屏幕宽度的时候显示省略号","短"})
            tags.addWord(term,()->actions[0]++,()->actions[1]++);
        for(int width:new int[]{dp(240),dp(180),dp(300)}){
            tags.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED);
            tags.layout(0,0,width,tags.getMeasuredHeight());
            View first=tags.getChildAt(0),next=tags.getChildAt(1),last=tags.getChildAt(3);
            TextView wide=(TextView)tags.getChildAt(2);
            check(first.getWidth()<width/2&&next.getTop()==0&&next.getLeft()==first.getRight()+dp(8),"Short history tags");
            check(wide.getTop()>first.getBottom()&&wide.getWidth()==width&&wide.getLayout().getEllipsisCount(0)>0,"Long term overflow");
            check(last.getLeft()==0&&last.getTop()>wide.getBottom()&&last.getBottom()==tags.getHeight(),"Wrap after long term");
        }
        tags.getChildAt(0).performClick();tags.getChildAt(1).performLongClick();
        check(actions[0]==1&&actions[1]==1,"Search and remove actions");
    }
}
