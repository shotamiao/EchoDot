package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Pulse extends Service {
    static final String PAUSE = "me.echodot.presence.PAUSE";
    static final String TICK = "me.echodot.presence.TICK";
    static final String CHANGE = "me.echodot.presence.CHANGE";
    static final String LEAVE = "me.echodot.presence.LEAVE";
    static boolean active, stopping, privateOnly;
    static String status = "尚未连接";
    static String detail = "填入服务地址和手机密钥即可开始。";
    static Runnable listener;
    private static Pulse runningService;
    static void refreshPrivacy(){
        Pulse service=runningService;
        if(service!=null&&active&&!stopping)
            service.getSystemService(NotificationManager.class).notify(1,service.notification());
    }

    private static final String CHANNEL = "presence";
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    private static final long PERIOD = 300000L;
    private static final long ACTIVE_PERIOD = 60000L;
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private final Runnable timer = () -> send(false);
    private final Foreground foreground = new Foreground();
    private DevicePower power;
    private final Runnable changedPower=() -> { if (active && sharingPower()) requestUpdate(); };
    private boolean peers(){return prefs.getBoolean("peerPower",false);}
    private boolean needsBattery() {
        return peers() || prefs.getBoolean("power",false) || (DevicePower.fields(prefs)&Beacon.POWER)!=0;
    }
    private boolean needsAudio() {
        return (peers() || prefs.getBoolean("headset",false) || (DevicePower.fields(prefs)&Beacon.AUDIO)!=0)
            && DevicePower.allowed(this);
    }
    private boolean sharingPower() { return needsBattery() || needsAudio(); }
    private boolean sharingDisplay() {
        return prefs.getInt("away",0)>0 || (DevicePower.fields(prefs)&(Beacon.SCREEN|Beacon.LOCK))!=0;
    }
    private void powerEvent() {
        if (!active || !sharingPower()) return;
        main.removeCallbacks(changedPower);
        // Coalesce A2DP + HFP transitions and charging events into one sync.
        long delay=Math.max(2000L,10000L-(SystemClock.elapsedRealtime()-lastRun));
        main.postDelayed(changedPower,delay);
    }
    private final Runnable afterUnlock = () -> {
        if (active && (sharingDisplay() || ((prefs.getBoolean("share",false) || sharingPower()) && Foreground.unlocked(this))))requestUpdate();
    };
    private volatile int generation;
    private long darkSince=-1;
    private final Runnable restore=()->{if(active && !stopping)requestUpdate();};
    private final Runnable checkAway=()->{if(active)requestUpdate();};
    private boolean isAway(){
        int minutes=prefs.getInt("away",0);
        main.removeCallbacks(checkAway);
        if(minutes==0 || Foreground.unlocked(this)){darkSince=-1;return false;}
        long now=SystemClock.elapsedRealtime();
        if(darkSince<0)darkSince=now;
        if(AppPolicy.away(minutes,now-darkSince))return true;
        // A normal handler can be deferred during sleep. No new wake-up alarm.
        main.postDelayed(checkAway,minutes*60000L-(now-darkSince));
        return false;
    }
    private boolean pending, observingScreen;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            if (!active) return;
            main.removeCallbacks(afterUnlock);
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                if (!prefs.getBoolean("share",false) && !sharingDisplay()) return;
                generation++;
                requestUpdate();
            } else {
                main.postDelayed(afterUnlock,1300);
            }
        }
    };
    private final ConnectivityManager.NetworkCallback networks = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            main.post(() -> {
                if (active && (lastResult != 204 || SystemClock.elapsedRealtime() - lastRun > 15000)) send(false);
            });
        }
    };
    private PendingIntent alarm;
    private boolean busy, watching, destroyed, hiddenAck;
    private long lastRun;
    private int lastResult;
    private String base, key;

    private void requestUpdate() {
        if (!active || destroyed) return;
        if (busy) pending=true;
        else send(false);
    }

    private void watchScreen(boolean on) {
        if (on==observingScreen) return;
        if (on) {
            IntentFilter filter=new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT>=33) registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screen,filter);
        } else {
            main.removeCallbacks(afterUnlock);
            unregisterReceiver(screen);
        }
        observingScreen=on;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        runningService=this;
        prefs = getSharedPreferences("device", 0);
        power=new DevicePower(this,this::powerEvent);
        NotificationChannel channel = new NotificationChannel(CHANNEL,"在线同步",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        alarm = PendingIntent.getForegroundService(this, 2, new Intent(this, Pulse.class).setAction(TICK), FLAGS);
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), FLAGS);
        PendingIntent pause = PendingIntent.getService(this, 1, new Intent(this, Pulse.class).setAction(PAUSE), FLAGS);
        boolean quiet=PrivateActivity.concealPreviews(this);
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.status).setContentTitle(quiet?"EchoDot":"EchoDot · " + status)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentText(quiet?"后台服务运行中":detail).setContentIntent(open).setOngoing(true)
            .setShowWhen(false).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(
                this, android.R.drawable.ic_media_pause), "暂停同步", pause).build()).build();
    }

    private void report(String title, String message) {
        status = title;
        detail = message;
        if (listener != null) listener.run();
        if (active) getSystemService(NotificationManager.class).notify(1, notification());
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String action = intent == null ? null : intent.getAction();
        if (stopping) return START_NOT_STICKY;
        if (LEAVE.equals(action)) {
            if (!active) { stopSelf();return START_NOT_STICKY; }
            main.removeCallbacks(afterUnlock);
            main.postDelayed(afterUnlock,5500);
            return START_STICKY;
        }
        if (!active) {
            privateOnly=!prefs.getBoolean("enabled",false)&&Fleet.background(this);
            base = prefs.getString("url", "");
            key = privateOnly?"":PrivateDevice.load(prefs);
            status = "正在连接";
            detail = "正在确认网站能否收到心跳…";
            startForeground(1, notification());
        }
        if(privateOnly){
            if(PAUSE.equals(action)||!Fleet.background(this)){
                if(PAUSE.equals(action))Fleet.settings(this).edit().remove("background").apply();
                prefs.edit().remove("only9").apply();active=false;stopping=true;cancel();
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;
            }
            if(!active){
                LocalMonitor.get(this).attach(LocalMonitor.SYNC);
                if(LocalStandby.running)stopService(new Intent(this,LocalStandby.class));
                active=true;
                getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networks);
                watching=true;
            }
            requestUpdate();
            return START_STICKY;
        }
        if (PAUSE.equals(action) || !prefs.getBoolean("enabled", false)) {
            prefs.edit().putBoolean("enabled", false).apply();
            active = false;
            stopping = true;
            cancel();
            report("正在暂停", "正在通知网站这台设备已离线…");
            send(true);
            return START_NOT_STICKY;
        }
        if(!active) {
            LocalMonitor.get(this).attach(LocalMonitor.SYNC);
            if(LocalStandby.running)stopService(new Intent(this,LocalStandby.class));
        }
        active = true;
        watchScreen(prefs.getBoolean("share",false) || sharingPower() || sharingDisplay());
        power.watch(needsBattery(),needsAudio());
        if (!watching) {
            getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networks);
            watching = true;
            report(status, detail);
        }
        if (CHANGE.equals(action)) generation++;
        if (hiddenAck || !TICK.equals(action) || lastRun == 0 || SystemClock.elapsedRealtime() - lastRun >= 55000) requestUpdate();
        return START_STICKY;
    }

    private void cancel() {
        generation++;
        pending=false;
        watchScreen(false);
        main.removeCallbacks(restore);
        main.removeCallbacks(checkAway);
        power.watch(false,false);
        main.removeCallbacks(changedPower);
        main.removeCallbacks(timer);
        main.removeCallbacks(afterUnlock);
        getSystemService(AlarmManager.class).cancel(alarm);
        if (watching) {
            getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networks);
            watching = false;
        }
    }

    private void scheduleRestore(int mode,long remaining){
        main.removeCallbacks(timer);
        main.removeCallbacks(checkAway);
        main.removeCallbacks(restore);
        AlarmManager alarms=getSystemService(AlarmManager.class);
        alarms.cancel(alarm);
        if(mode!=3 && remaining>0){
            main.postDelayed(restore,remaining+100);
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime()+remaining+100,alarm);
        }
    }
    // Reuse the existing service and five-minute cadence without touching the
    // public host, application sensor, Bluetooth monitor or public device key.
    private void privateTick(){
        main.removeCallbacks(timer);
        AlarmManager alarms=getSystemService(AlarmManager.class);
        alarms.cancel(alarm);
        long remaining=prefs.getLong("invisibleUntil",0)-System.currentTimeMillis();
        if(prefs.getInt("mode",1)==3||remaining>0){
            report("已隐身","已暂停私人状态上报。");
            if(prefs.getInt("mode",1)!=3)scheduleRestore(1,remaining);
            return;
        }
        if(getSystemService(ConnectivityManager.class).getActiveNetwork()!=null){
            lastRun=SystemClock.elapsedRealtime();
            if(prefs.getBoolean("only9",false))PrivateDevice.tick(this);
            if(Fleet.settings(this).getBoolean("background",false))Fleet.tick(this);
            report("设备同步","正在更新设备状态，未开启公开上报。");
            main.postDelayed(timer,PERIOD);
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,lastRun+PERIOD,alarm);
        }else report("等待联网","联网后自动更新私人设备状态。");
    }
    private void send(boolean end) {
        if (!end && (busy || !active || destroyed)) return;
        if(privateOnly){if(!end)privateTick();return;}
        busy = true;
        pending = false;
        main.removeCallbacks(changedPower);
        int version=generation;
        boolean away=!end && isAway();
        boolean include=!end && peers();
        int mode=prefs.getInt("mode",1);
        long until=prefs.getLong("invisibleUntil",0);
        long remaining=until-System.currentTimeMillis();
        boolean invisible=mode==3 || remaining>0;
        main.removeCallbacks(restore);
        if(!end && remaining>0)main.postDelayed(restore,remaining+100);
        // An acknowledged offline transition needs no second heartbeat.
        // Keep only the expiry wake-up for a timed pause.
        if(!end && invisible && hiddenAck){
            scheduleRestore(mode,remaining);
            if(!"已隐身".equals(status))report("已隐身","已通知网站离线，暂停分享和互联。");
            return;
        }
        boolean alreadyHidden=hiddenAck;
        PowerManager.WakeLock lock = getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "echodot:beacon");
        lock.acquire(20000L);
        queue.execute(() -> {
            boolean activeSample=!end && !invisible && version==generation;
            boolean audio=include && DevicePower.allowed(this);
            Beacon.Reading data=power.sample(activeSample && (include || prefs.getBoolean("power",false)),
                activeSample && (audio || prefs.getBoolean("headset",false)),
                activeSample?DevicePower.fields(prefs)|(audio?Beacon.AUDIO:0):0);
            boolean share=prefs.getBoolean("share",false);
            String raw=foreground.sample(this,activeSample && share,version);
            String label=AppPolicy.decide(raw,foreground.localId(),mode,prefs.getString("rules",""));
            boolean hidden=!end && (invisible || label==null);
            if (end || hidden || away || version!=generation || !share ||
                (!label.isEmpty() && (!Foreground.unlocked(this) || !Foreground.allowed(this))))label="";
            if(version!=generation || end || hidden)data=new Beacon.Reading();
            if(activeSample && !hidden && version==generation){
                PrivateDevice.tick(this);
                if(Fleet.settings(this).getBoolean("background",false))Fleet.tick(this);
                if(include && peers())data.peer=data.peerReport(away);
                data.away=away;
                data.alertKey=ChargeAlerts.forHeartbeat(this,base);
            }
            int allowed=DevicePower.fields(prefs);
            data.fields=end?(allowed&Beacon.SYNC):data.fields&allowed;
            if(!DevicePower.allowed(this))data.fields&=~Beacon.AUDIO;
            data.sendPercent=data.sendPercent && prefs.getBoolean("power",false);
            if (!DevicePower.allowed(this) || !prefs.getBoolean("headset",false)) data.headset=Beacon.ABSENT;
            boolean skipped=hidden && alreadyHidden;
            int result=!end && version!=generation?0:skipped?204:Beacon.post(base,key,!end && !hidden,label,data);
            if (result==400 && !label.isEmpty() && version==generation) result=Beacon.post(base,key,true,"",data);
            if (result==400 && !end && !hidden && (data.fields!=0 || !data.summary().isEmpty()) && version==generation) {
                result=Beacon.post(base,key,true);
                data=new Beacon.Reading();
            }
            if(result==204 && !hidden && !end && version==generation && data.alertKey!=null)
                ChargeAlerts.receive(this,data.batteries);
            data.alertKey=null;
            String readings=data.summary();
            boolean sharingDetails=data.fields!=0;
            int code=result;
            main.post(() -> {
                try {
                    if (destroyed) return;
                    hiddenAck=hidden && code==204;
                    if(code==204 && !skipped && !end)Updater.daily(getApplicationContext());
                    if(code==204 && !skipped)prefs.edit().putLong("lastSuccess",System.currentTimeMillis()).apply();
                    busy = false;
                    if (end) {
                        report("已暂停", code == 204 ? "网站已收到手机离线通知。" : "离线通知未送达，网站会在心跳过期后更新。");
                        stopForeground(STOP_FOREGROUND_REMOVE);
                        stopSelf();
                        return;
                    }
                    if (!active) return;
                    if (pending) { requestUpdate(); return; }
                    lastRun = SystemClock.elapsedRealtime();
                    lastResult = code;
                    main.removeCallbacks(timer);
                    AlarmManager alarms = getSystemService(AlarmManager.class);
                    boolean sharing=prefs.getBoolean("share",false) && Foreground.allowed(this);
                    boolean fast=(sharing || sharingPower() || sharingDetails) && Foreground.unlocked(this);
                    // When offline the network callback will wake us. Don't keep waking the phone to poll.
                    if(hiddenAck && invisible){
                        lastRun=0;
                        scheduleRestore(mode,until-System.currentTimeMillis());
                        if(mode!=3 && until<=System.currentTimeMillis())main.post(restore);
                    }else if (code == 0 && getSystemService(ConnectivityManager.class).getActiveNetwork() == null) {
                        alarms.cancel(alarm);
                    } else {
                        // The shorter timer only runs while interactive. Do not
                        // schedule a minute-by-minute wakeup when the phone sleeps.
                        main.postDelayed(timer, fast ? ACTIVE_PERIOD : PERIOD);
                        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, lastRun + PERIOD, alarm);
                    }
                    if (code == 204) {
                        String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
                        if(hidden){report("已隐身","访客看不到当前状态，互联读数已停止。");return;}
                        if(away){report("暂离","仍在线，应用名已隐藏。");return;}
                        String text=sharing && fast ? "  ·  分享应用名" : "";
                        if (!readings.isEmpty()) text+="  ·  "+readings;
                        else if(sharingDetails)text+="  ·  设备详情已启用";
                        report("手机在线", "上次同步 " + time + (text.isEmpty() ? "  ·  仅分享在线状态" : text));
                    } else if (code == 401) {
                        report("密钥有误", "请暂停后检查分配给本机的密钥。");
                    } else if (code == 0) {
                        report("暂未连通", "请检查网络和地址。恢复联网后会自动重试。");
                    } else {
                        report("同步失败", "服务返回 " + code + "，请检查服务配置。");
                    }
                } finally {
                    if (lock.isHeld()) lock.release();
                }
            });
        });
    }

    @Override public void onDestroy() {
        if(runningService==this)runningService=null;
        destroyed = true;
        LocalMonitor.get(this).detach(LocalMonitor.SYNC);
        cancel();
        active = stopping = privateOnly = false;
        queue.shutdown();
        if (listener != null) listener.run();
        super.onDestroy();
    }
}
