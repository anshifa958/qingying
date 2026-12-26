package dev.qingying.viewer;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.IntSupplier;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

final class Panels {
    /** Only dialogs opened synchronously by a player settings action belong to its stack. */
    static final class PlayerDialog extends Dialog {
        private final PlayerOptions owner;
        private boolean attached;
        private Runnable update;
        PlayerDialog(MainActivity a,int theme,PlayerOptions owner){
            super(a,theme);this.owner=owner;
        }
        @Override public void show(){
            super.show();
            if(!attached){attached=true;owner.push(this);}
        }
        @Override public void dismiss(){
            boolean pop=attached;attached=false;
            super.dismiss();
            if(pop)owner.pop(this);
        }
        void refresh(){if(update!=null)update.run();}
    }
    static Dialog dialog(MainActivity a,boolean bottom){
        int theme=dark?android.R.style.Theme_Material_Dialog_NoActionBar:android.R.style.Theme_Material_Light_Dialog_NoActionBar;
        PlayerOptions owner=PlayerOptions.openingPanel(a);
        Dialog d=owner==null?new Dialog(a,theme):new PlayerDialog(a,theme,owner);
        d.setCanceledOnTouchOutside(true);Window w=d.getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setGravity(bottom?BOTTOM:CENTER);w.setDimAmount(.5f);
        if(bottom)w.setWindowAnimations(android.R.style.Animation_InputMethod);
        return d;
    }
    static void show(Dialog d,View v,int width,int height){
        d.setContentView(v);d.show();d.getWindow().setLayout(width,height);
    }
    static Dialog discussion(MainActivity a){
        if(android.os.Build.VERSION.SDK_INT<30)return dialog(a,true);
        Dialog d=new Dialog(a,R.style.DiscussionOverlay);
        d.setCanceledOnTouchOutside(true);
        Window window=d.getWindow();
        window.setGravity(BOTTOM);window.setDimAmount(.5f);
        window.setDecorFitsSystemWindows(false);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        return d;
    }
    static LinearLayout sheet(MainActivity a){
        LinearLayout body=col(a);body.setBackground(round(pale,13));
        View handle=space(a);handle.setBackground(round(dark?sub:0xffc9ccd0,3));
        LinearLayout.LayoutParams p=marg(dp(30),dp(3),0,dp(8),0,dp(7));p.gravity=CENTER_HORIZONTAL;
        body.addView(handle,p);return body;
    }
    static boolean landscapePlayer(MainActivity a){
        android.util.DisplayMetrics m=a.getResources().getDisplayMetrics();
        return a.current() instanceof VideoPage&&((VideoPage)a.current()).player.full&&m.widthPixels>m.heightPixels;
    }
    static int selectionWidth(MainActivity a){
        return Math.min(dp(320),Math.round(a.getResources().getDisplayMetrics().widthPixels*.65f));
    }
    static void showSelection(VideoPage page,Dialog dialog,View content){
        MainActivity a=page.a;
        dialog.getWindow().setDimAmount(0);
        if(!landscapePlayer(a)){
            show(dialog,content,M,page.sheetHeight());
            return;
        }
        page.player.chrome.show(false);
        content.setBackgroundColor(0xe6000000);
        side(a,dialog,content,selectionWidth(a),0);
    }
    static void side(MainActivity a,Dialog d,View v,boolean wide){
        android.util.DisplayMetrics metrics=a.getResources().getDisplayMetrics();
        int width=Math.min(dp(wide?394:318),Math.round(metrics.widthPixels*(wide?.68f:.58f)));
        side(a,d,v,width,.20f);
    }
    static void side(MainActivity a,Dialog d,View v,int width,float dim){
        Window window=d.getWindow();
        window.setGravity(END|CENTER_VERTICAL);window.setDimAmount(dim);
        window.setWindowAnimations(0);
        if(android.os.Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false);
            window.setNavigationBarColor(Color.TRANSPARENT);window.setStatusBarColor(Color.TRANSPARENT);
        }
        show(d,v,width,M);
        if(android.os.Build.VERSION.SDK_INT>=30){
            WindowInsetsController controller=window.getInsetsController();
            if(controller!=null){
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.systemBars());
            }
        }else window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        v.setTranslationX(width);v.animate().translationX(0).setDuration(195)
            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }
    static void options(MainActivity a,String title,String[] items,int selected,IndexAction action){
        options(a,title,items,()->selected,action);
    }
    static void options(MainActivity a,String title,String[] items,IntSupplier selection,IndexAction action){
        if(a.isFinishing()||a.isDestroyed()||items.length==0)return;
        boolean side=landscapePlayer(a),episodes=title.startsWith("选集");
        Dialog d=dialog(a,!side);LinearLayout body=side?col(a):sheet(a);
        boolean nested=d instanceof PlayerDialog;
        if(side){
            body.setBackgroundColor(0xf01b1b20);
            LinearLayout top=row(a);pad(top,nested?4:18,0,4,0);
            if(nested)top.addView(button(a,"back",WHITE,19,"返回",d::dismiss),lin(dp(45),M));
            top.addView(strong(text(a,title,16,WHITE)),weight(0,M));
            if(!nested)top.addView(button(a,"close",WHITE,19,"关闭",d::dismiss),lin(dp(45),M));
            body.addView(top,lin(M,dp(51)));
        }else body.addView(strong(label(a,title,16,ink)),lin(M,dp(44)));
        ListView list=new ListView(a);
        list.setVerticalScrollBarEnabled(false);list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setDivider(new ColorDrawable(side?0x15ffffff:edge));list.setDividerHeight(1);
        int rowHeight=dp(episodes&&side?56:side?47:50);
        class OptionsAdapter extends BaseAdapter {
            int selected=selection.getAsInt();
            public int getCount(){return items.length;}
            public String getItem(int position){return items[position];}
            public long getItemId(int position){return position;}
            public View getView(int position,View old,ViewGroup parent){
                TextView v;
                if(old==null){
                    v=Ui.text(a,"",episodes?14:15,ink);
                    v.setGravity((side||episodes?START:CENTER_HORIZONTAL)|CENTER_VERTICAL);
                    pad(v,side?19:15,0,side?16:15,0);
                    v.setMaxLines(episodes?2:1);
                    v.setLayoutParams(new AbsListView.LayoutParams(M,rowHeight));
                    v.setBackgroundColor(side?CLEAR:surface);
                }else v=(TextView)old;
                boolean chosen=selected==position;
                v.setText(items[position]+(chosen?"  ✓":""));
                v.setTextColor(chosen?PINK:side?WHITE:ink);
                v.setSelected(chosen);return v;
            }
        }
        OptionsAdapter adapter=new OptionsAdapter();
        list.setAdapter(adapter);
        if(d instanceof PlayerDialog page){
            page.update=()->{adapter.selected=selection.getAsInt();adapter.notifyDataSetChanged();};
        }
        list.setOnItemClickListener((parent,view,position,id)->{
            if(d instanceof PlayerDialog page)page.owner.choose(page,()->action.at(position));
            else{d.dismiss();action.at(position);}
        });
        if(side){
            body.addView(list,weight(M,0));side(a,d,body,episodes);
        }else{
            int usable=Math.min(a.getResources().getDisplayMetrics().heightPixels/2,(rowHeight+1)*items.length);
            body.addView(list,lin(M,usable));
            TextView cancel=label(a,nested?"返回":"取消",15,sub);click(cancel,d::dismiss);body.addView(cancel,lin(M,dp(54)));
            show(d,body,Math.min(a.getResources().getDisplayMetrics().widthPixels,dp(540)),W);
        }
        int selected=adapter.selected;
        if(selected>=0)list.post(()->{
            if(!d.isShowing()||selected>=items.length)return;
            int below=(list.getHeight()-rowHeight)/2;
            if(selected*(rowHeight+1)>below)list.setSelectionFromTop(selected,Math.max(0,below));
        });
    }
    interface IndexAction{void at(int i);}
    static void later(MainActivity a,Clip c){
        if(c.aid<=0||!c.kind.equals("video")){toast(a,"该内容不支持稍后再看");return;}
        a.account.prompt(true,()->Interactions.laterChoice(a,c));
    }
    static void star(MainActivity a,Clip c){
        if(c.aid<=0||!c.kind.equals("video")){toast(a,"该内容不支持收藏");return;}
        a.account.prompt(true,()->Interactions.favorite(a.current(),c,null,null));
    }
    static void more(MainActivity a,Clip c,Runnable hide){
        more(a,c,hide,null);
    }
    static void more(MainActivity a,Clip c,Runnable hide,Runnable removeFavorite){
        Dialog d=dialog(a,true);LinearLayout body=sheet(a);pad(body,16,0,16,22);
        LinearLayout later=row(a);later.setBackground(round(surface,6));pad(later,13,0,12,0);
        later.addView(icon(a,"later",ink,19),lin(dp(21),M));
        TextView l=strong(text(a,"稍后再看",14,ink));pad(l,8,0,0,0);later.addView(l,weight(0,M));
        click(later,()->{d.dismiss();later(a,c);});
        body.addView(later,lin(M,dp(45)));
        if(hide!=null){
            HomePanel home=a.main.home;String account=a.lib.user;
            LinearLayout title=row(a);title.addView(strong(text(a,"我不想看",14,ink)));
            title.addView(text(a,a.account.logged?"（仅影响轻映推荐）":"（仅本次有效）",12,muted));body.addView(title,lin(M,dp(53)));
            String[] choices={c.mid==0?"隐藏这条视频":"UP主："+c.author,c.zone.isEmpty()?"此类内容过多":"频道："+c.zone,"推荐过","这个内容"};
            for(int r=0;r<2;r++){
                LinearLayout pair=row(a);
                for(int j=0;j<2;j++){
                    final int k=2*r+j;
                    TextView reason=label(a,choices[k],14,ink);reason.setBackground(round(surface,6));pad(reason,6,0,6,0);
                    click(reason,()->{
                        d.dismiss();
                        if(home!=a.main.home||!account.equals(a.lib.user)||!account.equals(home.ownerId))return;
                        home.hideRecommendation(c,k);hide.run();
                        toast(a,account.isEmpty()?"本次浏览已隐藏":"已隐藏，可在推荐设置中重置");
                    });
                    if(j==1)pair.addView(space(a),lin(dp(8),1));
                    pair.addView(reason,weight(0,M));
                }
                body.addView(pair,marg(M,dp(45),0,0,0,dp(8)));
            }
        }else gap(body,8);
        LinearLayout pair=row(a);
        String[] labels={"收藏到收藏夹","复制链接"};
        for(int i=0;i<labels.length;i++){
            int n=i;TextView t=label(a,labels[i],14,ink);t.setBackground(round(surface,6));
            click(t,()->{d.dismiss();if(n==1)a.copy(c.url());else star(a,c);});
            if(n==1)pair.addView(space(a),lin(dp(8),1));pair.addView(t,weight(0,M));
        }
        body.addView(pair,lin(M,dp(45)));
        if(removeFavorite!=null){
            gap(body,8);
            TextView remove=label(a,"取消收藏",14,accentText);remove.setBackground(round(surface,6));
            click(remove,()->{d.dismiss();removeFavorite.run();});body.addView(remove,lin(M,dp(46)));
        }
        gap(body,19);
        show(d,body,M,W);
    }
    static void share(MainActivity a,Clip v){
        options(a,"分享",new String[]{"复制视频链接","系统分享",v.bv.isEmpty()?"复制标题":"复制 BV 号"},-1,i->{
            if(i==0)a.copy(v.url());
            if(i==1){Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,v.title+"\n"+v.url());a.startActivity(Intent.createChooser(send,"分享视频"));}
            if(i==2)a.copy(v.bv.isEmpty()?v.title:v.bv);
        });
    }
}
