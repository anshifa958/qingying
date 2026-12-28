package dev.qingying.viewer;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.qingying.viewer.Ui.*;
import static android.view.Gravity.*;

public final class MainActivity extends Activity{
    Library lib;
    Account account;
    HistorySync history;
    FrameLayout root,stack;
    MainPage main;
    final ArrayList<Page> pages=new ArrayList<>();
    boolean foreground,immersive;
    boolean restoring;
    private Runnable pendingRoute;
    private PageTransition transition;
    int top,bottom,keyboardHeight;
    @Override protected void onCreate(Bundle state){
        FeedSource.device(Build.MODEL,Build.VERSION.RELEASE);
        lib=new Library(this);
        if(AppearancePage.night(this))setTheme(R.style.QingYingDark);
        super.onCreate(state);Ui.init(this);
        OfflineCache.restore(this);
        String piliBuvid=lib.p.getString("pili.buvid","");
        if(!piliBuvid.matches("XY[0-9A-F]{35}")){
            piliBuvid=PiliSigner.generateBuvid();lib.p.edit().putString("pili.buvid",piliBuvid).apply();
        }
        PiliSigner.seedBuvid(piliBuvid);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        root=new FrameLayout(this);root.setBackgroundColor(paper);
        stack=new FrameLayout(this);root.addView(stack,box(M,M));
        root.setOnApplyWindowInsetsListener((v,w)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets sys=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                android.graphics.Insets ime=w.getInsets(WindowInsets.Type.ime());
                // A dialog manages its own IME. Resizing the page below it would
                // raise the inactive comment shortcut before the editor appears.
                View focus=stack.findFocus();
                top=sys.top;bottom=sys.bottom;
                keyboardHeight=focus!=null&&focus.onCheckIsTextEditor()?ime.bottom:0;
                stack.setPadding(immersive?0:sys.left,immersive?0:top,immersive?0:sys.right,immersive?0:Math.max(bottom,keyboardHeight));
            }
            return w;
        });
        setContentView(root);
        systemBars(false,false);
        history=new HistorySync(this);account=new Account(this);
        restoring=Session.stored(this);
        main=new MainPage(this,state==null?0:state.getInt("tab"));
        push(main,false);
        if(state==null)pendingRoute=()->route(getIntent());
        else if(state.getString("video")!=null){
            Clip clip=Clip.fromInput(state.getString("video"));if(clip!=null)pendingRoute=()->open(clip);
        }
        if(Build.VERSION.SDK_INT>=33){
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::goBack);
        }
    }
    void ready(){
        if(isDestroyed()||isFinishing())return;
        boolean wasRestoring=restoring;restoring=false;
        if(main!=null){if(wasRestoring)main.home.updateUser();main.home.refreshIfEmpty();}
        if(pendingRoute!=null&&foreground){
            Runnable go=pendingRoute;pendingRoute=null;
            go.run();
        }
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==ScanPage.CAMERA&&current() instanceof ScanPage scan)
            scan.cameraResult(checkSelfPermission(android.Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==ScanPage.PHOTO&&current() instanceof ScanPage scan)
            scan.photo(result==RESULT_OK&&data!=null?data.getData():null);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction())||current() instanceof LoginPage||current() instanceof ScanPage)return;
        pendingRoute=()->{home();route(intent);};
        if(!restoring&&foreground)ready();
    }
    void route(Intent i){
        if(i==null||!Intent.ACTION_SEND.equals(i.getAction()))return;
        CharSequence cs=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if(cs==null)return;
        String text=cs.toString().trim();
        Clip clip=Clip.fromInput(text);
        if(clip!=null){open(clip);return;}
        java.util.regex.Matcher shortUrl=java.util.regex.Pattern.compile("https://b23\\.tv/[A-Za-z0-9]+").matcher(text);
        if(shortUrl.find()){resolve(shortUrl.group());return;}
        search(text.substring(0,Math.min(text.length(),100)));
    }
    void systemBars(boolean fullscreen,boolean black){
        immersive=fullscreen;
        getWindow().setStatusBarColor(black||fullscreen?Color.BLACK:paper);
        getWindow().setNavigationBarColor(fullscreen?Color.BLACK:paper);
        root.setBackgroundColor(black||fullscreen?Color.BLACK:paper);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController bar=getWindow().getInsetsController();
            if(bar!=null){
                int st=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                int nav=WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                bar.setSystemBarsAppearance((dark||black?0:st)|(dark||fullscreen?0:nav),st|nav);
                if(fullscreen){bar.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);bar.hide(WindowInsets.Type.systemBars());}
                else bar.show(WindowInsets.Type.systemBars());
            }
        }else{
            int flags=fullscreen?View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION:0;
            if(!fullscreen&&!dark)flags|=View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR|(black?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
        root.requestApplyInsets();
    }
    Page current(){return pages.isEmpty()?null:pages.get(pages.size()-1);}
    void countsChanged(){for(Page page:pages)if(!page.ended)page.countsChanged();}
    void push(Page p){push(p,true);}
    private void push(Page p,boolean animate){push(p,animate,false);}
    private boolean canSlide(Page base,Page front){
        return foreground&&base!=null&&stack.getWidth()>0&&!immersive&&!isInPictureInPictureMode()
            &&!(front instanceof LoginPage||front instanceof PicturesPage||base instanceof PicturesPage)
            &&android.animation.ValueAnimator.areAnimatorsEnabled();
    }
    void finishTransition(){if(transition!=null)transition.finish();}
    private void push(Page p,boolean animate,boolean replace){
        finishTransition();
        Page old=current();
        boolean dialog=p instanceof LoginPage;
        boolean slide=animate&&canSlide(old,p)&&old.getVisibility()==View.VISIBLE;
        if(old!=null){
            keyboard(old,false);old.onBackground();
            if(dialog||slide)old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            else old.setVisibility(View.GONE);
            if(replace){pages.remove(pages.size()-1);retire(old,slide);}
        }
        pages.add(p);stack.addView(p,box(M,M));
        // A push from the player leaves its black status bar behind unless we reset it.
        if(old instanceof VideoPage&&!(p instanceof VideoPage))systemBars(false,false);
        if(foreground)p.onForeground();
        if(dialog){
            p.setAlpha(0f);p.animate().alpha(1).setDuration(165).start();
        }else if(slide){
            transition=new PageTransition(this,old,p);
            transition.start(false,()->{
                transition=null;
                if(replace)removeRetired(old);else old.setVisibility(View.GONE);
            });
        }
    }
    // Cancel requests and stop audio now. Keep the paused surface attached until it leaves the screen.
    private void retire(Page page,boolean slide){
        if(slide&&page instanceof VideoPage video)video.closeForSlide();
        else page.close();
        if(!slide)stack.removeView(page);
    }
    private void removeRetired(Page page){
        if(page instanceof VideoPage video)video.player.release();
        stack.removeView(page);
    }
    void pop(){
        if(pages.size()<2)return;
        Page p=current(),previous=pages.get(pages.size()-2);
        boolean slide=!pendingTheme&&canSlide(previous,p);
        boolean reverse=slide&&transition!=null&&transition.canReverse(previous,p);
        if(!reverse)finishTransition();
        pages.remove(pages.size()-1);
        keyboard(p,false);p.onBackground();retire(p,slide);
        if(pendingTheme)refreshTheme();
        Page now=current();now.setVisibility(View.VISIBLE);now.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        systemBars(false,now instanceof VideoPage);
        if(foreground)now.onForeground();
        if(slide){
            p.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            Runnable done=()->{transition=null;removeRetired(p);};
            if(reverse)transition.reverse(done);
            else{
                transition=new PageTransition(this,now,p);transition.start(true,done);
            }
        }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(transition!=null&&event.getActionMasked()==MotionEvent.ACTION_DOWN)return true;
        return super.dispatchTouchEvent(event);
    }
    void goBack(){
        Page p=current();
        if(p!=null&&p.back())return;
        if(pages.size()>1)pop();else moveTaskToBack(true);
    }
    @Override public void onBackPressed(){goBack();}
    void openQueue(VideoQueue queue,boolean keepFull){
        if(queue.count()==0||!queue.account.equals(lib.user))return;
        finishTransition();
        boolean audioHandoff=false;
        if(current() instanceof VideoPage){
            VideoPage old=(VideoPage)current();
            if(old.switchItem(queue))return;
            audioHandoff=old.queue==queue&&old.player.listening&&ListeningService.owns(old.player.controls)&&!foreground;
            old.player.passing=audioHandoff;
            old.onBackground();pages.remove(pages.size()-1);
            if(keepFull)old.player.full=false;
            old.close();stack.removeView(old);
        }
        VideoPage page=new VideoPage(this,queue.current(),queue);
        push(page,!keepFull);
        if(audioHandoff)page.player.continueListening();
        if(keepFull)page.player.fullscreen(true);
        if(isInPictureInPictureMode())page.player.pictureChanged(true);
    }
    void open(Clip clip){
        if(clip==null)return;
        if(clip.kind.equals("article")){push(new ArticlePage(this,clip.aid,clip.title,clip.intro));return;}
        if(clip.kind.equals("season")){push(new SeasonPage(this,clip));return;}
        if(clip.kind.equals("creator")){Personal.author(this,clip);return;}
        if(!clip.bv.isEmpty()||clip.kind.equals("local")||clip.kind.equals("live")||clip.episodeId>0){
            if(current() instanceof VideoPage previous&&!previous.plain&&"video".equals(clip.kind)
                    &&!clip.bv.isEmpty()&&!clip.bv.equals(previous.clip.bv)){
                previous.visitVideo(clip);
            }else push(new VideoPage(this,clip),true,current() instanceof VideoPage);
        }
    }
    void search(String query){push(new SearchPage(this,query));}
    void home(){
        finishTransition();
        // Drop the hidden pages without resuming their players or showing any intermediate page.
        while(pages.size()>2){
            Page hidden=pages.remove(pages.size()-2);
            hidden.close();stack.removeView(hidden);
        }
        if(main.index!=0)main.choose(0,false);
        if(pages.size()>1)pop();
    }
    void resolve(String link){
        Page page=current();
        page.request(()->Bili.resolveShort(link),c->{if(page.current())open(c);},why->{if(page.current())toast(this,why);});
    }
    void copy(String text){
        ClipboardManager clip=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        clip.setPrimaryClip(ClipData.newPlainText("视频链接",text));
        if(Build.VERSION.SDK_INT<33)toast(this,"链接已复制");
    }
    void login(){login(null);}
    void login(Runnable after){
        if(account.logged){if(after!=null)after.run();else main.choose(2,true);return;}
        if(current() instanceof LoginPage)return;
        push(new LoginPage(this,after));
    }
    @Override public void onPictureInPictureModeChanged(boolean pip,Configuration config){
        super.onPictureInPictureModeChanged(pip,config);
        if(current() instanceof VideoPage)((VideoPage)current()).player.pictureChanged(pip);
    }
    @Override public void onConfigurationChanged(Configuration config){
        finishTransition();super.onConfigurationChanged(config);Ui.metrics(this);
        if(AppearancePage.night(this)!=dark)refreshTheme();
        root.requestApplyInsets();
    }
    private boolean pendingTheme;
    void refreshTheme(){
        if(isFinishing()||isDestroyed()||main==null)return;
        finishTransition();
        // Never restart a player, sign-in flow or a camera to change the surrounding theme.
        for(Page p:pages)if(!(p instanceof MainPage||p instanceof SettingsPage||p instanceof AppearancePage)){
            pendingTheme=true;return;
        }
        pendingTheme=false;
        setTheme(AppearancePage.night(this)?R.style.QingYingDark:R.style.AppTheme);Ui.init(this);
        for(int i=0;i<pages.size();i++){
            Page old=pages.get(i);Page next;
            if(old==main){
                next=new MainPage(this,main.index,main.home);main=(MainPage)next;
            }else if(old instanceof AppearancePage appearance){
                AppearancePage replacement=new AppearancePage(this);
                int y=appearance.scroll.getScrollY();
                if(y>0)replacement.scroll.post(()->replacement.scroll.scrollTo(0,y));
                next=replacement;
            }else next=new SettingsPage(this,((SettingsPage)old).name);
            next.setVisibility(old.getVisibility());
            pages.set(i,next);int slot=stack.indexOfChild(old);
            old.close();stack.removeView(old);stack.addView(next,slot,box(M,M));
        }
        systemBars(false,false);
    }
    @Override protected void onUserLeaveHint(){
        super.onUserLeaveHint();
        if(Build.VERSION.SDK_INT<31&&current() instanceof VideoPage&&lib.yes("autoPip")){
            NativePlayer p=((VideoPage)current()).player;
            if(!p.backgroundEnabled()&&p.engine.isPlaying()&&!isInPictureInPictureMode())p.pip();
        }
    }
    @Override public boolean onKeyDown(int code,KeyEvent event){
        if(current() instanceof VideoPage){
            NativePlayer p=((VideoPage)current()).player;
            if(code==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE||code==KeyEvent.KEYCODE_SPACE){if(event.getRepeatCount()==0)p.toggle();return true;}
            if(code==KeyEvent.KEYCODE_MEDIA_PAUSE||code==KeyEvent.KEYCODE_MEDIA_PLAY){
                if(event.getRepeatCount()==0)p.play(code==KeyEvent.KEYCODE_MEDIA_PLAY);return true;
            }
            if(code==KeyEvent.KEYCODE_MEDIA_NEXT||code==KeyEvent.KEYCODE_MEDIA_PREVIOUS){
                if(!p.locked&&event.getRepeatCount()==0)p.owner.step(code==KeyEvent.KEYCODE_MEDIA_NEXT?1:-1);return true;
            }
            if(code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(!p.locked)p.seek(p.engine.getCurrentPosition()+(code==KeyEvent.KEYCODE_DPAD_RIGHT?10000:-10000));return true;
            }
        }
        return super.onKeyDown(code,event);
    }
    void notifyAccount(){
        for(Page p:new ArrayList<>(pages))if(!p.ended)p.accountChanged();
    }
    @Override protected void onResume(){super.onResume();foreground=true;if(current()!=null)current().onForeground();account.resume();if(!restoring)ready();}
    @Override protected void onPause(){finishTransition();foreground=false;if(current()!=null)current().onBackground();super.onPause();}
    @Override protected void onDestroy(){
        finishTransition();
        for(Page p:pages)p.close();pages.clear();
        if(account!=null)account.close();if(history!=null)history.close();
        super.onDestroy();
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=TRIM_MEMORY_RUNNING_LOW)Photos.lowMemory();}
    @Override protected void onSaveInstanceState(Bundle state){
        if(main!=null)state.putInt("tab",main.index);
        if(current() instanceof VideoPage&&((VideoPage)current()).clip.kind.equals("video"))state.putString("video",((VideoPage)current()).clip.url());
        super.onSaveInstanceState(state);
    }
}
