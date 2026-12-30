package dev.qingying.viewer;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import static android.view.Gravity.*;
import static dev.qingying.viewer.Ui.*;

/** One scan can create only one foreground confirmation, bound to the current primary account. */
final class ScanPage extends Page implements TextureView.SurfaceTextureListener {
    static final int CAMERA=7321,PHOTO=7322;
    private final Session owner=Session.active;
    private final TextureView preview;
    private final View finder,shade,curtain;
    private final LinearLayout overlay,controls,feedback,actions;
    private final TextView reminder;
    private final TextView message,torch,permission;
    private ScanReader camera;
    private Uri selected;
    private boolean foreground,requested,lit,waiting,submitting,openedPicker,failed;
    private long lastInvalid;
    private static final String HINT="扫描网页版或电视端的哔哩哔哩登录二维码";
    private Runnable deadline;
    private final Runnable clearHint=()->{if(scanning())normalHint();};
    private final Runnable cameraTimeout=()->{
        if(scanning()&&camera!=null)problem("未收到相机画面，请重试或从相册选择");
    };
    private int generation;
    private ScanApproval pending;
    private PassportForms.Verification human;
    private boolean smsSent;
    private LinearLayout card;
    private EditText code;
    private ButtonState choices;
    private final Runnable expire=()->{
        if(!submitting&&pending!=null)problem("二维码已过期，请刷新二维码后重试");
    };
    private static final class ButtonState {
        int environment=-1;
        boolean temporary;
    }

    ScanPage(MainActivity a){
        super(a);setBackgroundColor(Color.BLACK);
        preview=new TextureView(a);preview.setSurfaceTextureListener(this);addView(preview,box(M,M));
        curtain=space(a);curtain.setBackgroundColor(Color.BLACK);addView(curtain,box(M,M));
        finder=new View(a){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                int w=getWidth(),h=getHeight(),start=dp(56),end=controls.getTop()-dp(4);
                int s=WindowLayout.finderSize(w,h,end-start,dp(300));
                if(s<dp(12))return;
                int x=(w-s)/2,y=Math.max(start,Math.min(end-s,(int)(h*.43f)-s/2));
                int corner=Math.min(dp(22),s/3);
                p.setStyle(Paint.Style.FILL);p.setColor(0x80000000);
                c.drawRect(0,0,w,y,p);c.drawRect(0,y+s,w,h,p);
                c.drawRect(0,y,x,y+s,p);c.drawRect(x+s,y,w,y+s,p);
                p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(dp(3));p.setColor(PINK);
                for(int i:new int[]{1,-1})for(int j:new int[]{1,-1}){
                    int l=i>0?x:x+s,t=j>0?y:y+s;
                    c.drawLine(l,t,l+corner*i,t,p);c.drawLine(l,t,l,t+corner*j,p);
                }
            }
        };
        addView(finder,box(M,M));
        FrameLayout top=new FrameLayout(a);
        top.addView(label(a,"扫一扫",17,WHITE),box(M,M));
        top.addView(button(a,"back",WHITE,23,"返回",a::goBack),box(dp(54),M));
        addView(top,box(M,dp(52)));
        controls=col(a);controls.setGravity(CENTER_HORIZONTAL);pad(controls,20,4,20,20);
        message=multi(label(a,HINT,14,WHITE),3);
        message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        controls.addView(message,lin(M,Math.max(dp(60),2*textRoom(a,14))));
        actions=row(a);actions.setGravity(CENTER);
        permission=action("启用相机",this::askCamera);
        torch=action("打开手电筒",()->{if(camera!=null){lit=!lit;camera.torch(lit);torchText();}});
        torch.setVisibility(GONE);
        actions.addView(permission,marg(W,dp(44),dp(6),0,dp(6),0));
        actions.addView(torch,marg(W,dp(44),dp(6),0,dp(6),0));
        actions.addView(action("从相册选择",this::album),marg(W,dp(44),dp(6),0,dp(6),0));
        controls.addView(actions,lin(M,dp(62)));
        reminder=label(a,"仅授权你正在使用的设备",12,0xffc1c3cb);controls.addView(reminder,lin(M,dp(34)));
        addView(controls,pos(M,W,BOTTOM|CENTER_HORIZONTAL,0,dp(12)));
        feedback=col(a);feedback.setGravity(CENTER_HORIZONTAL);pad(feedback,18,22,18,16);
        feedback.setBackground(round(0xff25262c,18));
        feedback.setVisibility(GONE);addView(feedback,pos(dp(272),W,CENTER,0,0));
        shade=space(a);shade.setBackgroundColor(paper);addView(shade,box(M,M));
        overlay=col(a);overlay.setGravity(CENTER_HORIZONTAL);
        addView(overlay,box(M,M));
        shade.setVisibility(GONE);overlay.setVisibility(GONE);
    }
    @Override protected void onMeasure(int w,int h){
        int width=MeasureSpec.getSize(w),height=MeasureSpec.getSize(h);
        feedback.getLayoutParams().width=Math.max(1,Math.min(dp(272),width-dp(24)));
        boolean shortWindow=height<dp(420);
        int inset=width<dp(340)?dp(4):dp(20);
        controls.setPadding(inset,dp(4),inset,shortWindow?0:dp(20));
        message.getLayoutParams().height=shortWindow?Math.max(dp(34),textRoom(a,14)+dp(4)):Math.max(dp(60),2*textRoom(a,14));
        actions.getLayoutParams().height=shortWindow?dp(46):dp(62);
        reminder.getLayoutParams().height=shortWindow?Math.max(dp(22),textRoom(a,12)):dp(34);
        super.onMeasure(w,h);
    }
    private TextView action(String name,Runnable callback){
        TextView t=label(a,name,14,WHITE);pad(t,15,0,15,0);t.setBackground(round(0x403f414c,22));cut(t,22);
        t.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        click(t,callback);return t;
    }
    private void torchText(){torch.setText(lit?"关闭手电筒":"打开手电筒");}
    private boolean valid(){return !ended&&current()&&owner!=null&&Session.active==owner&&a.account.logged&&owner.uid().equals(a.account.mid);}
    private boolean scanning(){return valid()&&foreground&&!waiting&&!failed&&card==null&&!openedPicker;}
    private void normalHint(){message.setText(HINT);message.setTextColor(WHITE);}
    private void disarm(){
        if(deadline!=null){removeCallbacks(deadline);deadline=null;}
    }
    private void arm(int stamp,int millis,String why){
        disarm();
        deadline=()->{
            if(!ended&&current()&&generation==stamp&&(waiting||submitting))problem(why);
        };
        postDelayed(deadline,millis);
    }
    private void feedback(String text,boolean running){
        removeCallbacks(clearHint);curtain.setVisibility(VISIBLE);
        controls.setVisibility(GONE);finder.setVisibility(GONE);
        feedback.removeAllViews();feedback.setVisibility(VISIBLE);
        if(running){feedback.addView(busy(a),lin(dp(36),dp(36)));gap(feedback,12);}
        TextView label=multi(label(a,text,16,WHITE),4);
        label.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.addView(label,lin(M,W));gap(feedback,16);
        TextView retry=action(running?"取消":"重新扫描",()->reset(true));
        if(!running)retry.setBackground(round(accentFill,22));
        feedback.addView(retry,lin(M,dp(44)));
        if(!running){
            gap(feedback,10);
            feedback.addView(action("从相册选择",()->{reset(false);album();}),lin(M,dp(44)));
        }
    }
    private void hideFeedback(){
        feedback.setVisibility(GONE);feedback.removeAllViews();
    }
    private boolean allowed(){return a.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;}
    private void askCamera(){
        if(!scanning())return;
        if(allowed()){start();return;}
        if(requested&&!a.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)){
            try{a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.getPackageName())));}
            catch(RuntimeException e){message.setText("请在系统设置中允许相机权限");}
            return;
        }
        requested=true;a.requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);
    }
    void cameraResult(boolean granted){
        if(!valid())return;
        if(granted)start();else message.setText("未开启相机权限，可以从相册选择二维码");
    }
    private void start(){
        if(!scanning()||camera!=null)return;
        if(!allowed()){permission.setVisibility(VISIBLE);return;}
        if(!preview.isAvailable())return;
        permission.setVisibility(GONE);normalHint();
        camera=new ScanReader(a,preview,new ScanReader.Listener(){
            public void found(String value){if(scanning())read(value);}
            public void failed(String reason){if(scanning())problem(reason);}
            public void ready(boolean flash){if(scanning())torch.setVisibility(flash?VISIBLE:GONE);}
        });
        camera.start();postDelayed(cameraTimeout,9000);
    }
    private void stop(){
        removeCallbacks(cameraTimeout);removeCallbacks(clearHint);curtain.setVisibility(VISIBLE);
        if(camera!=null){camera.close();camera=null;}
        lit=false;torchText();torch.setVisibility(GONE);
    }
    private void album(){
        if(!scanning())return;
        stop();openedPicker=true;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{a.startActivityForResult(picker,PHOTO);}
        catch(ActivityNotFoundException e){openedPicker=false;problem("未找到系统图片选择器");}
    }
    void photo(Uri uri){
        if(!openedPicker)return;
        openedPicker=false;selected=uri;
        if(foreground)resumeCamera();
    }
    private void resumeCamera(){
        if(!scanning())return;
        Uri image=selected;selected=null;
        if(image==null){start();return;}
        int stamp=++generation;waiting=true;feedback("正在识别二维码…",true);
        arm(stamp,12000,"图片读取超时，请重新选择");
        request(()->ScanReader.readImage(a,image),value->{
            if(stamp==generation&&valid()){disarm();waiting=false;read(value);}
        },why->{if(stamp==generation&&valid())problem("未识别到二维码，请换一张清晰的图片");});
    }
    private void read(String raw){
        if(!scanning())return;
        ScanCode scan=ScanCode.parse(raw);
        if(scan==null){
            String why=raw.isEmpty()?"请只保留一个登录二维码":"仅支持哔哩哔哩网页和电视登录二维码";
            if(camera==null){problem(why);return;}
            // A QR in the background must not freeze the viewfinder or end this scan.
            long now=android.os.SystemClock.elapsedRealtime();
            if(lastInvalid==0||now-lastInvalid>1500){
                lastInvalid=now;message.setTextColor(0xffffbfcf);message.setText(why);
                removeCallbacks(clearHint);postDelayed(clearHint,2600);
            }
            return;
        }
        stop();
        waiting=true;int stamp=++generation;
        feedback("正在核验登录请求…",true);
        arm(stamp,18000,"核验超时，请检查网络后重新扫描");
        ScanApproval flow=pending=new ScanApproval(owner,scan);
        request(flow::preview,r->{
            if(stamp!=generation||!valid()||!foreground)return;
            disarm();waiting=false;
            hideFeedback();showConfirmation(r);
            postDelayed(expire,flow.remaining());
        },why->{if(stamp==generation&&valid()&&foreground)problem(why);});
    }
    private void problem(String why){
        stop();reset(false);failed=true;feedback(why,false);
    }
    private void showConfirmation(ScanApproval.Scene result){
        overlay.setVisibility(VISIBLE);shade.setVisibility(VISIBLE);
        controls.setVisibility(GONE);finder.setVisibility(GONE);
        overlay.addView(bar(a,"确认登录",()->{if(!submitting)reset(true);}),lin(M,dp(52)));
        ScrollView outer=scroll(a);overlay.addView(outer,weight(M,0));
        card=col(a);card.setGravity(CENTER_HORIZONTAL);pad(card,24,22,24,20);
        outer.addView(card,new ScrollView.LayoutParams(M,W));
        ImageView avatar=Photos.make(a,a.account.avatar);cut(avatar,36);
        card.addView(avatar,lin(dp(72),dp(72)));
        card.addView(strong(label(a,a.account.name,16,ink)),lin(M,dp(46)));
        card.addView(strong(label(a,result.tv?"登录哔哩哔哩电视端":"登录哔哩哔哩网页端",20,ink)),lin(M,dp(48)));
        if(!result.target.isEmpty())card.addView(label(a,result.target,14,sub),lin(M,dp(30)));
        if(!result.location.isEmpty())
            card.addView(label(a,"登录地点  "+result.location,14,result.different?0xffdd663a:sub),lin(M,dp(30)));
        TextView warn=multi(label(a,"确认后，对方设备将可以使用你的账号。请核对登录设备，勿扫描陌生人发来的二维码。",14,sub),4);
        pad(warn,5,8,5,14);card.addView(warn,lin(M,W));
        choices=new ButtonState();
        int publicIndex=result.publicIndex;
        boolean supportsTemporary=result.temporary;
        CheckBox temporary=new CheckBox(a);
        temporary.setButtonTintList(checkedTint());
        temporary.setText("临时登录");temporary.setTextColor(ink);temporary.setChecked(true);
        temporary.setVisibility(supportsTemporary?VISIBLE:GONE);
        if(!result.labels.isEmpty()){
            RadioGroup environments=new RadioGroup(a);
            for(int i=0;i<result.labels.size();i++){
                RadioButton button=new RadioButton(a);button.setId(View.generateViewId());button.setText(result.labels.get(i));
                button.setButtonTintList(checkedTint());
                button.setTextColor(ink);button.setTextSize(14);
                int idx=i;button.setOnCheckedChangeListener((v,on)->{
                    if(!on||choices==null)return;
                    choices.environment=idx;
                    temporary.setVisibility(supportsTemporary||idx==publicIndex?VISIBLE:GONE);
                    temporary.setEnabled(idx!=publicIndex);
                    if(idx==publicIndex)temporary.setChecked(true);
                });
                environments.addView(button,new RadioGroup.LayoutParams(M,dp(46)));
            }
            card.addView(environments,lin(M,W));
        }
        if(supportsTemporary||publicIndex>=0){
            choices.temporary=true;temporary.setOnCheckedChangeListener((v,on)->{if(choices!=null)choices.temporary=on;});
            card.addView(temporary,lin(M,dp(48)));
        }
        if(result.sms)sms();
        gap(card,18);
        TextView confirm=strong(label(a,"确认登录",16,WHITE));confirm.setBackground(round(accentFill,24));cut(confirm,24);
        confirm.setFilterTouchesWhenObscured(true);click(confirm,()->submit(confirm,result));card.addView(confirm,lin(M,dp(48)));
        TextView cancel=label(a,"取消登录",15,sub);click(cancel,()->{if(!submitting)reset(true);});
        card.addView(cancel,lin(M,dp(55)));
    }
    private void sms(){
        LinearLayout line=row(a);
        code=new EditText(a);code.setSingleLine();code.setHint("请输入验证码");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);code.setSaveEnabled(false);code.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        code.setTextColor(ink);code.setHintTextColor(muted);
        line.addView(code,weight(0,M));
        TextView send=label(a,"获取验证码",14,PINK);line.addView(send,lin(dp(98),M));
        click(send,()->{
            if(waiting||submitting||!valid()||!foreground||pending==null)return;
            int stamp=generation;waiting=true;send.setEnabled(false);send.setText("验证中…");
            ScanApproval flow=pending;
            Bili.Failure fail=why->{
                if(!valid()||stamp!=generation)return;
                finishHuman(false);waiting=false;send.setEnabled(true);send.setText("重新获取");toast(a,why);
            };
            request(flow::registration,challenge->{
                if(!valid()||!foreground||stamp!=generation)return;
                try{
                    human=new HumanCheck(a,challenge,proof->{
                        if(!valid()||!foreground||stamp!=generation)return;
                        smsSent=false;send.setText("发送中…");
                        request(()->flow.send(proof),ok->{
                            if(!valid()||!foreground||stamp!=generation)return;
                            finishHuman(true);waiting=false;smsSent=true;send.setText("已发送");
                            send.postDelayed(()->{if(valid()&&stamp==generation){send.setEnabled(true);send.setText("重新获取");}},60000);
                        },fail);
                    },fail);
                }catch(RuntimeException|LinkageError e){fail.fail("无法加载人机验证，请重试");}
            },fail);
        });
        card.addView(line,lin(M,dp(56)));
    }
    private void finishHuman(boolean ok){
        PassportForms.Verification check=human;human=null;
        if(check!=null)check.finish(ok);
    }
    private void submit(TextView confirm,ScanApproval.Scene result){
        if(!foreground||!valid()||submitting||waiting||pending==null)return;
        if(!result.labels.isEmpty()&&choices.environment<0){toast(a,"请选择登录环境");return;}
        String digits=code==null?null:code.getText().toString();
        if(code!=null&&(!smsSent||!FormState.code(digits))){toast(a,"请先获取并填写验证码");return;}
        if(code!=null){keyboard(code,false);code.setText("");}
        ScanApproval flow=pending;int env=choices.environment;boolean temporary=choices.temporary;
        int stamp=generation;submitting=true;confirm.setEnabled(false);confirm.setText("正在确认…");
        arm(stamp,30000,"未收到确认结果，请先检查目标设备的登录状态");
        request(()->flow.confirm(env,temporary,digits),ok->{
            if(!valid()||stamp!=generation)return;
            disarm();submitting=false;
            a.pop();toast(a,"已确认登录");
        },why->{if(valid()&&stamp==generation)problem(why);});
    }
    private void reset(boolean restart){
        generation++;removeCallbacks(expire);removeCallbacks(clearHint);disarm();hideFeedback();
        finishHuman(false);smsSent=false;
        if(pending!=null)pending.close();
        if(code!=null){keyboard(code,false);code.setText("");code=null;}
        pending=null;choices=null;card=null;waiting=false;submitting=false;failed=false;lastInvalid=0;
        overlay.removeAllViews();overlay.setVisibility(GONE);shade.setVisibility(GONE);
        controls.setVisibility(VISIBLE);finder.setVisibility(VISIBLE);
        normalHint();
        if(restart)start();
    }
    @Override boolean back(){
        if(submitting)return true;
        if(card!=null||waiting||failed){reset(true);return true;}
        return false;
    }
    @Override void onForeground(){
        foreground=true;
        a.systemBars(false,true);
        if(!valid()){post(()->{if(current())a.pop();});return;}
        if(!requested&&selected==null&&!allowed()&&!openedPicker){post(this::askCamera);return;}
        resumeCamera();
    }
    @Override void onBackground(){
        foreground=false;stop();
        if(!openedPicker&&(waiting||card!=null)){
            boolean uncertain=submitting;
            reset(false);
            if(uncertain){failed=true;feedback("请先检查目标设备的登录状态",false);}
            else message.setText("请重新扫描登录二维码");
        }
    }
    @Override void close(){
        stop();reset(false);super.close();
    }
    @Override void accountChanged(){if(!valid()&&current())a.pop();}
    @Override public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){start();}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t){stop();return true;}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t){
        if(camera!=null&&scanning()&&curtain.getVisibility()==VISIBLE){
            removeCallbacks(cameraTimeout);curtain.setVisibility(GONE);
        }
    }
}
