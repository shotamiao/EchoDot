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
    private boolean ready,resumed,active,waiting,retry;
    private Bundle initial;
    private Dialog curtain;
    private TextView hint;
    private final ArrayDeque<Runnable> pending=new ArrayDeque<>();
    private enum Purpose { OPEN, ENABLE, DISABLE }
    private Purpose purpose;
    private CancellationSignal signal;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())&&enabled(c))lockNow();
        }
    };
    static boolean enabled(Context c){
        return c.getSharedPreferences("private_gate",0).getBoolean("enabled",false);
    }
    static boolean concealPreviews(Context c){
        return enabled(c)||c.getSharedPreferences("private_gate",0).getBoolean("quiet",false);
    }
    static void quiet(Context c,boolean quiet){
        c.getSharedPreferences("private_gate",0).edit().putBoolean("quiet",quiet).apply();
        refreshSurfaces(c);
    }
    private static void refreshSurfaces(Context c){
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
    protected final boolean accessible(){return active&&(!enabled(this)||granted);}
    protected final void whenAccessible(Runnable run){
        if(accessible())run.run();else pending.add(run);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        initial=state;
        if(!enabled(this)||granted)initialize();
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
        if(enabled(this)&&!granted)cover();
    }
    @Override protected final void onResume(){
        super.onResume();resumed=true;
        if(isFinishing())return;
        if(enabled(this)&&!granted){
            cover();
            if(!waiting&&!retry&&!getSystemService(KeyguardManager.class).isDeviceLocked())verify(Purpose.OPEN);
        }else reveal();
    }
    private void reveal(){
        if(!resumed||isFinishing()||isDestroyed()||(enabled(this)&&!granted))return;
        initialize();
        if(isFinishing())return;
        if(curtain!=null){curtain.dismiss();curtain=null;hint=null;}
        if(!active){active=true;resumePrivate();}
        while(accessible()&&!pending.isEmpty()&&!isFinishing())pending.remove().run();
    }
    @Override protected final void onPause(){
        resumed=false;
        if(active){active=false;pausePrivate();}
        if(enabled(this)&&!isFinishing())cover();
        super.onPause();
    }
    @Override protected void onStop(){
        unregisterReceiver(screenOff);
        started.remove(this);
        if(started.isEmpty()&&!isChangingConfigurations())granted=false;
        super.onStop();
    }
    @Override protected void onDestroy(){
        if(signal!=null)signal.cancel();
        waiting=false;pending.clear();
        if(curtain!=null)curtain.dismiss();
        super.onDestroy();
    }
    protected final void lockNow(){
        if(!enabled(this))return;
        granted=false;
        for(PrivateActivity activity:new java.util.ArrayList<>(started))activity.concealWindow();
    }
    private void concealWindow(){
        if(active){active=false;pausePrivate();}
        cover();
    }
    private void cover(){
        if(curtain!=null||isFinishing()||isDestroyed())return;
        Glass g=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
        curtain=new Dialog(this,g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        curtain.setCancelable(false);
        Window win=curtain.getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);layout.setBackgroundColor(g.base);
        int space=g.dp(28);layout.setPadding(space,space,space,space);
        TextView title=new TextView(this);title.setText("回响已锁定");title.setTextColor(g.ink);
        title.setTextSize(25);title.setTypeface(Typeface.DEFAULT_BOLD);title.setGravity(Gravity.CENTER);
        title.setCompoundDrawablesWithIntrinsicBounds(null,g.icon("lock",49,g.accent),null,null);
        title.setCompoundDrawablePadding(g.dp(18));layout.addView(title);
        hint=new TextView(this);hint.setText("使用手机的系统凭据继续");hint.setGravity(Gravity.CENTER);
        hint.setTextColor(g.secondary);hint.setPadding(0,g.dp(10),0,space);layout.addView(hint);
        Button unlock=new Button(this);unlock.setText("解锁");unlock.setTextColor(g.buttonText);
        unlock.setBackground(g.touch(g.button,25));unlock.setOnClickListener(v->verify(Purpose.OPEN));
        layout.addView(unlock,new LinearLayout.LayoutParams(g.dp(188),g.dp(50)));
        Button leave=new Button(this);leave.setText("返回桌面");leave.setTextColor(g.accent);
        leave.setBackground(g.touch(0,22));leave.setOnClickListener(v->moveTaskToBack(true));layout.addView(leave);
        curtain.setContentView(layout);curtain.show();win.setLayout(-1,-1);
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
        if(!km.isDeviceSecure()){notice("请先在系统设置中设置锁屏密码");return;}
        waiting=true;purpose=why;
        try{
            if(Build.VERSION.SDK_INT>=30)modern();
            else {
                Intent prompt=km.createConfirmDeviceCredentialIntent("回响 EchoDot","验证手机锁屏凭据");
                if(prompt==null){verified(false);return;}
                startActivityForResult(prompt,CONFIRM);
            }
        }catch(RuntimeException unavailable){verified(false);}
    }
    @android.annotation.TargetApi(30)
    private void modern(){
        CancellationSignal current=signal=new CancellationSignal();
        new android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle("回响 EchoDot").setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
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
        if(!ok){retry=true;notice("未通过验证，可重新尝试");return;}
        retry=false;
        if(purpose!=Purpose.OPEN){
            boolean enable=purpose==Purpose.ENABLE;
            getSharedPreferences("private_gate",0).edit().putBoolean("enabled",enable).apply();
            refreshSurfaces(this);notice(enable?"应用锁已开启":"应用锁已关闭");
        }
        granted=true;
        for(PrivateActivity activity:new java.util.ArrayList<>(started)){
            activity.reveal();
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
