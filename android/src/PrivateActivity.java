package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;

/** One in-memory grant for visible EchoDot screens. No PIN, token or grant in saved state. */
abstract class PrivateActivity extends Activity {
    private static final int CONFIRM=3062;
    private static final java.util.Set<PrivateActivity> started=new java.util.HashSet<>();
    private static boolean granted;
    static final int CHAT=1,NOTES=2,MEMORY=4,ARCHIVE=8,MEDIA=16,FINANCE=32;
    static final int ALL=CHAT|NOTES|MEMORY|ARCHIVE|MEDIA|FINANCE;
    private static volatile int grants;
    private volatile int exposed;
    private int requested,configuration;
    private Runnable approved,declined;
    static int configured(Context c){return c.getSharedPreferences("private_gate",0).getInt("modules",0)&ALL;}
    static boolean shielding(Context c){return c.getSharedPreferences("private_gate",0).getBoolean("shield",false);}
    static boolean anyLock(Context c){return shielding(c)||enabled(c)||configured(c)!=0;}
    protected int initialModules(){return 0;}
    protected final boolean allowed(int mask){return !shielding(this)&&(configured(this)&mask&~grants)==0;}
    private int required(){return initialModules()|exposed;}
    private boolean locked(){return enabled(this)&&!granted||!allowed(required());}
    protected final void releaseModules(){exposed=0;}
    protected final void launchModule(int mask,Runnable launch){
        int prior=exposed;
        requireModules(mask,()->{exposed=prior;launch.run();});
    }
    protected final void requireModules(int mask,Runnable action){requireModules(mask,action,()->{});}
    protected final void requireModules(int mask,Runnable action,Runnable cancel){
        if(!accessible()||waiting||approved!=null){cancel.run();return;}
        if(allowed(mask)){exposed|=mask;action.run();return;}
        requested=mask;approved=action;declined=cancel;
        verify(Purpose.MODULE);
    }
    private static final String[] LABELS={"聊天与角色","日记、备忘与收件箱","角色记忆","备份与回收站","图片与附件","财务与账本"};
    private static String names(int mask){
        java.util.ArrayList<String> result=new java.util.ArrayList<>();
        for(int i=0;i<LABELS.length;i++)if((mask&(1<<i))!=0)result.add(LABELS[i]);
        return String.join("、",result);
    }
    protected final void moduleSettings(){
        if(!accessible()||waiting)return;
        int original=configured(this);
        configuration=original;
        boolean[] selected=new boolean[LABELS.length];
        for(int i=0;i<selected.length;i++)selected[i]=(original&(1<<i))!=0;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("单独锁定")
            .setMultiChoiceItems(LABELS,selected,(dialog,index,on)->{
                if(on)configuration|=1<<index;else configuration&=~(1<<index);
            }).setNegativeButton("取消",null).setPositiveButton("验证并保存",(dialog,i)->{
                if(original!=configuration&&accessible())verify(Purpose.SETTINGS);
            }).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }
    private boolean ready,resumed,active,waiting,retry;
    private Bundle initial;
    private Dialog curtain;
    private boolean shieldCurtain;
    private TextView hint;
    private final ArrayDeque<Runnable> pending=new ArrayDeque<>();
    private enum Purpose { OPEN, ENABLE, DISABLE, MODULE, SETTINGS, LEAVE_SHIELD }
    private Purpose purpose;
    private CancellationSignal signal;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())&&anyLock(c))lockNow();
        }
    };
    static boolean enabled(Context c){
        return c.getSharedPreferences("private_gate",0).getBoolean("enabled",false);
    }
    static boolean concealPreviews(Context c){
        return anyLock(c)||c.getSharedPreferences("private_gate",0).getBoolean("quiet",false);
    }
    static void quiet(Context c,boolean quiet){
        c.getSharedPreferences("private_gate",0).edit().putBoolean("quiet",quiet).apply();
        refreshSurfaces(c);
    }
    private static synchronized void refreshSurfaces(Context c){
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(concealPreviews(c)){
                nm.cancel(61);
                for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
                    if("fleet".equals(n.getTag()))nm.cancel(n.getTag(),n.getId());
            }
            Pulse.refreshPrivacy();
        }catch(RuntimeException unavailable){
            Toast.makeText(c,"通知更新失败，请检查系统通知设置",Toast.LENGTH_LONG).show();
        }
        DeskWidget.refresh(c,true);
    }
    protected abstract void createPrivate(Bundle state);
    protected void resumePrivate(){}
    protected void pausePrivate(){}
    protected void resultPrivate(int request,int result,Intent data){}
    protected final boolean accessible(){return active&&!locked();}
    protected final void whenAccessible(Runnable run){
        if(accessible())run.run();else pending.add(run);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        initial=state;
        if(!locked())initialize();
    }
    private void initialize(){
        if(ready)return;
        ready=true;createPrivate(initial);initial=null;
    }
    @Override protected void onStart(){
        super.onStart();started.add(this);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,filter);
        if(locked())cover();
    }
    @Override protected final void onResume(){
        super.onResume();resumed=true;
        if(isFinishing())return;
        if(locked()){
            cover();
            if(!shielding(this)&&!waiting&&!retry&&!getSystemService(KeyguardManager.class).isDeviceLocked())verify(Purpose.OPEN);
        }else reveal();
    }
    private void reveal(){
        if(!resumed||isFinishing()||isDestroyed()||locked())return;
        initialize();
        if(isFinishing())return;
        if(!active){active=true;resumePrivate();}
        if(curtain!=null){curtain.dismiss();curtain=null;hint=null;}
        while(accessible()&&!pending.isEmpty()&&!isFinishing())pending.remove().run();
    }
    @Override protected final void onPause(){
        resumed=false;
        if(active){active=false;pausePrivate();}
        if(anyLock(this)&&!isFinishing())cover();
        super.onPause();
    }
    @Override protected void onStop(){
        unregisterReceiver(screenOff);
        started.remove(this);
        if(started.isEmpty()&&!isChangingConfigurations()){granted=false;grants=0;}
        super.onStop();
    }
    @Override protected void onDestroy(){
        if(signal!=null)signal.cancel();
        waiting=false;approved=declined=null;pending.clear();
        if(curtain!=null)curtain.dismiss();
        super.onDestroy();
    }
    // Never repurpose an app or module grant as permission to leave privacy mode.
    // Keep the state across process death, without changing the user's lock and sync preferences.
    protected final void enterShield(){
        if(!accessible()||waiting||isFinishing())return;
        if(!getSystemService(KeyguardManager.class).isDeviceSecure()){
            notice("请先设置手机锁屏密码，退出隐私模式时需要验证");return;
        }
        boolean persisted=getSharedPreferences("private_gate",0).edit().putBoolean("shield",true).commit();
        lockNow();
        refreshSurfaces(this);
        if(!persisted)notice("隐私模式未能写入存储，请勿借出设备");
    }
    protected final void lockNow(){
        if(!anyLock(this))return;
        granted=false;grants=0;
        for(PrivateActivity a:new java.util.ArrayList<>(started)){
            CancellationSignal old=a.signal;
            a.signal=null;a.waiting=false;
            if(old!=null)old.cancel();
            if(a.declined!=null)a.declined.run();
            a.approved=a.declined=null;
        }
        for(PrivateActivity activity:new java.util.ArrayList<>(started))activity.concealWindow();
    }
    private void concealWindow(){
        if(active){active=false;pausePrivate();}
        cover();
        if(!locked()&&resumed)reveal();
    }
    private void cover(){
        if(isFinishing()||isDestroyed())return;
        boolean shield=shielding(this);
        if(curtain!=null&&shieldCurtain==shield)return;
        Dialog prior=curtain;
        shieldCurtain=shield;
        Glass g=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
        curtain=new Dialog(this,g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        curtain.setCancelable(false);
        Window win=curtain.getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(g.base));
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);layout.setBackgroundColor(g.base);
        int space=g.dp(28);layout.setPadding(space,space,space,space);
        if(shield){
            ImageView badge=new ImageView(this);badge.setImageDrawable(g.icon("shield",44,g.accent));
            badge.setBackground(g.fill(g.quiet,42,0));badge.setScaleType(ImageView.ScaleType.CENTER);
            layout.addView(badge,new LinearLayout.LayoutParams(g.dp(84),g.dp(84)));
        }
        TextView title=new TextView(this);
        title.setText(shield?"隐私模式已开启":!enabled(this)&&required()!=0?"私人内容已锁定":"回响已锁定");title.setTextColor(g.ink);
        title.setTextSize(25);title.setTypeface(Typeface.DEFAULT_BOLD);title.setGravity(Gravity.CENTER);
        if(shield)title.setPadding(0,g.dp(22),0,0);
        else title.setCompoundDrawablesWithIntrinsicBounds(null,g.icon("lock",49,g.accent),null,null);
        title.setCompoundDrawablePadding(g.dp(18));layout.addView(title);
        hint=new TextView(this);
        hint.setText(shield?"内容、通知详情和桌面组件已隐藏。\n退出时需要验证手机锁屏凭据。":"使用手机的系统凭据继续");
        hint.setGravity(Gravity.CENTER);hint.setLineSpacing(g.dp(3),1);
        hint.setTextColor(g.secondary);hint.setPadding(0,g.dp(10),0,space);layout.addView(hint);
        Button unlock=new Button(this);unlock.setText(shield?"验证并退出隐私模式":"解锁");unlock.setTextColor(g.buttonText);
        unlock.setBackground(g.touch(g.button,25));
        unlock.setOnClickListener(v->verify(shielding(this)?Purpose.LEAVE_SHIELD:Purpose.OPEN));
        unlock.setMinHeight(g.dp(52));unlock.setPadding(g.dp(22),g.dp(8),g.dp(22),g.dp(8));
        layout.addView(unlock,new LinearLayout.LayoutParams(-2,-2));
        Button leave=new Button(this);leave.setText("返回桌面");leave.setTextColor(g.accent);
        leave.setBackground(g.touch(0,22));leave.setOnClickListener(v->moveTaskToBack(true));layout.addView(leave);
        ScrollView screen=new ScrollView(this);screen.setFillViewport(true);screen.addView(layout);
        curtain.setContentView(screen);curtain.show();win.setLayout(-1,-1);
        if(prior!=null)prior.dismiss();
    }
    protected final void changeLock(){
        if(!accessible())return;
        boolean disable=enabled(this);
        new AlertDialog.Builder(this).setTitle(disable?"关闭应用锁？":"开启应用锁？")
            .setMessage(disable?"验证后，重新打开回响将不再要求解锁。":
                "使用系统锁屏凭据。离开应用或熄屏后重新验证。开启期间，电量通知和桌面组件隐藏详情。请保留手机锁屏凭据。")
            .setNegativeButton("取消",null).setPositiveButton("验证身份",(d,i)->verify(disable?Purpose.DISABLE:Purpose.ENABLE)).show();
    }
    private void verify(Purpose why){
        if(waiting||!resumed||isFinishing())return;
        KeyguardManager km=getSystemService(KeyguardManager.class);
        waiting=true;purpose=why;
        if(!km.isDeviceSecure()){verified(false);notice("请先在系统设置中设置锁屏密码");return;}
        try{
            if(Build.VERSION.SDK_INT>=30)modern();
            else {
                Intent prompt=km.createConfirmDeviceCredentialIntent("回响 EchoDot",reason());
                if(prompt==null){verified(false);return;}
                startActivityForResult(prompt,CONFIRM);
            }
        }catch(RuntimeException unavailable){verified(false);}
    }
    private String reason(){
        if(purpose==Purpose.LEAVE_SHIELD)return "退出回响隐私模式";
        if(purpose==Purpose.SETTINGS)return "修改模块锁";
        int missing=(required()|(purpose==Purpose.MODULE?requested:0))&configured(this)&~grants;
        return missing==0?"验证手机锁屏凭据":"解锁"+names(missing);
    }
    @android.annotation.TargetApi(30)
    private void modern(){
        CancellationSignal current=signal=new CancellationSignal();
        new android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle("回响 EchoDot").setSubtitle(reason()).setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build().authenticate(current,getMainExecutor(),new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
                @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult r){
                    if(signal==current)verified(true);
                }
                @Override public void onAuthenticationError(int code,CharSequence message){
                    if(signal==current)verified(false);
                }
            });
    }
    private void notice(String s){
        if(hint!=null)hint.setText(s);else Toast.makeText(this,s,Toast.LENGTH_SHORT).show();
    }
    private void verified(boolean ok){
        if(!waiting||isDestroyed()||isFinishing())return;
        waiting=false;signal=null;
        Runnable next=approved,cancel=declined;approved=declined=null;
        if(!ok){
            retry=locked();
            if(cancel!=null)cancel.run();
            notice("未通过验证，可重新尝试");return;
        }
        retry=false;
        if(shielding(this)&&purpose!=Purpose.LEAVE_SHIELD)return;
        if(purpose==Purpose.LEAVE_SHIELD){
            SharedPreferences preferences=getSharedPreferences("private_gate",0);
            if(!preferences.edit().putBoolean("shield",false).commit()){
                preferences.edit().putBoolean("shield",true).apply();
                notice("无法保存设置，隐私模式仍然开启");return;
            }
            grants=required()&configured(this);
            refreshSurfaces(this);
        }else if(purpose==Purpose.SETTINGS){
            getSharedPreferences("private_gate",0).edit().putInt("modules",configuration).apply();
            grants=0;refreshSurfaces(this);notice("模块锁已更新");
            for(PrivateActivity a:new java.util.ArrayList<>(started))
                if(a!=this&&a.locked())a.concealWindow();
        }else if(purpose==Purpose.MODULE){
            exposed|=requested;
            grants|=required()&configured(this);
            if(next!=null){
                int mask=requested;
                pending.add(()->{if(allowed(mask))next.run();else if(cancel!=null)cancel.run();});
            }
        }else if(purpose==Purpose.OPEN){
            grants|=required()&configured(this);
        }else{
            boolean enable=purpose==Purpose.ENABLE;
            getSharedPreferences("private_gate",0).edit().putBoolean("enabled",enable).apply();
            refreshSurfaces(this);notice(enable?"应用锁已开启":"应用锁已关闭");
        }
        granted=true;
        for(PrivateActivity activity:new java.util.ArrayList<>(started)){
            if(activity.locked())activity.cover();
            else activity.reveal();
            if(activity.accessible())activity.privacyChanged();
        }
    }
    protected void privacyChanged(){}
    @Override protected final void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==CONFIRM){
            if(Build.VERSION.SDK_INT<30&&waiting)verified(result==RESULT_OK);
            return;
        }
        whenAccessible(()->resultPrivate(request,result,data));
    }
}
