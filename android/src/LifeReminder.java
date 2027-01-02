package me.echodot.presence;

import android.app.*;
import android.content.*;
import java.time.*;
import java.time.format.DateTimeFormatter;

public final class LifeReminder extends BroadcastReceiver {
    private static final String CHANNEL="personal_reminders";
    static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm",java.util.Locale.ROOT);
    private static volatile java.lang.ref.WeakReference<Runnable> listener=new java.lang.ref.WeakReference<>(null);
    static void listen(Runnable action){listener=new java.lang.ref.WeakReference<>(action);}
    static void unlisten(Runnable action){if(listener.get()==action)listener.clear();}
    private static volatile java.lang.ref.WeakReference<Runnable> careListener=new java.lang.ref.WeakReference<>(null);
    static void listenCare(Runnable action){careListener=new java.lang.ref.WeakReference<>(action);}
    static void unlistenCare(Runnable action){if(careListener.get()==action)careListener.clear();}
    private static void changed(){
        Runnable action=listener.get();
        android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
        if(action!=null)main.post(action);
        Runnable refresh=careListener.get();
        if(refresh!=null)main.post(refresh);
    }
    static final String OPEN="me.echodot.REMINDERS";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("reminders",0);}
    static LocalDateTime quietUntil(Context c,LocalDateTime now){
        SharedPreferences p=prefs(c);
        if(!p.getBoolean("quiet",false))return null;
        LocalTime start=LocalTime.parse(p.getString("from","22:00")),end=LocalTime.parse(p.getString("to","08:00"));
        LocalTime t=now.toLocalTime();
        if(start.equals(end))return null;
        boolean quiet=start.isBefore(end)?!t.isBefore(start)&&t.isBefore(end):!t.isBefore(start)||t.isBefore(end);
        return quiet?now.toLocalDate().plusDays(t.isBefore(end)?0:1).atTime(end):null;
    }
    static boolean notificationsEnabled(Context c){
        if(!prefs(c).getBoolean("push",true))return false;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(nm==null||!nm.areNotificationsEnabled())return false;
        NotificationChannel channel=nm.getNotificationChannel(CHANNEL);
        return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static void schedule(Context c){
        if(!LifeStore.file(c).exists())return;
        try(LifeStore store=new LifeStore(c)){schedule(c,store);}catch(RuntimeException ignored){}
    }
    private static boolean has(LifeStore db,String name){return !"0".equals(db.record(name)[0]);}
    static synchronized void schedule(Context c,LifeStore db){
        LocalDateTime now=LocalDateTime.now();
        String stamp=now.format(FORMAT),day=now.toLocalDate().toString();
        SharedPreferences p=prefs(c);
        boolean care=p.getBoolean("care",false);
        LocalDateTime visit=now.toLocalDate().atTime(LocalTime.parse(p.getString("visit","20:00")));
        db.atomic(()->{
            if("0".equals(db.record("state")[2]))db.execute("mobileSecondary");
            db.execute("mobileArrive",stamp);
            db.execute("mobileWake",stamp);
            if(!care)db.execute("mobileRemove","care");
            else if(!visit.isAfter(now)){
                String[] last=db.record("mobileExtraDay","care");
                if(last==null||!day.equals(last[0]))db.execute("mobileExtra","care",visit.format(FORMAT),CareClock.quiet()||PrivateActivity.shielding(c)?"3":"1",day);
            }
            db.execute("mobileQuietItems");
            if(!p.getBoolean("devices",true))db.execute("mobileQuietDevices");
        });
        LocalDateTime checkIn=null;
        try{checkIn=CareClock.schedule(c,db,now);}catch(RuntimeException ignored){} // Never block a life alarm.
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        LocalDateTime until=quietUntil(c,now);
        boolean pending=has(db,"mobilePending");
        if(!has(db,"mobileVisible")||until!=null||!p.getBoolean("push",true))nm.cancel(707);
        if(pending&&until==null&&p.getBoolean("push",true)&&nm.areNotificationsEnabled()){
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"生活提醒",NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open=PendingIntent.getActivity(c,707,new Intent(c,MainActivity.class).setAction(OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
            try{
                if(nm.getNotificationChannel(CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_NONE){
                    nm.notify(707,new Notification.Builder(c,CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("EchoDot · 通知中心")
                        .setContentText("有新的提醒，轻触查看").setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setAutoCancel(true).setContentIntent(open).build());
                    db.execute("mobileSent");
                }
            }catch(SecurityException ignored){} // Still available in the center.
        }
        String next=db.record("mobileNext")[0];
        LocalDateTime wake=next==null?null:LocalDateTime.parse(next,FORMAT);
        if(care){
            LocalDateTime daily=visit.isAfter(now)?visit:visit.plusDays(1);
            if(wake==null||daily.isBefore(wake))wake=daily;
        }
        if(pending&&until!=null&&(wake==null||until.isBefore(wake)))wake=until;
        if(checkIn!=null&&(wake==null||checkIn.isBefore(wake)))wake=checkIn;
        AlarmManager manager=c.getSystemService(AlarmManager.class);
        PendingIntent intent=PendingIntent.getBroadcast(c,707,new Intent(c,LifeReminder.class),PendingIntent.FLAG_IMMUTABLE);
        if(wake==null){manager.cancel(intent);return;}
        long at=wake.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,intent);
    }
    // The device channel retains its own thresholds and text. Only opaque IDs enter the life database.
    static boolean device(Context c,String key){
        LocalDateTime now=LocalDateTime.now();
        boolean push=prefs(c).getBoolean("devices",true),quiet=quietUntil(c,now)!=null;
        try(LifeStore db=new LifeStore(c)){
            db.execute("mobileExtra",key,now.format(FORMAT),push&&quiet?"1":"4","");
            schedule(c,db);
        }catch(RuntimeException ignored){}
        changed();return push&&!quiet;
    }
    static void clearDevice(Context c,String key){
        if(!LifeStore.file(c).exists())return;
        try(LifeStore db=new LifeStore(c)){
            if("fleet:".equals(key))db.execute("mobileRemoveGroup");else db.execute("mobileRemove",key);
            schedule(c,db);changed();
        }catch(RuntimeException ignored){}
    }
    public void onReceive(Context c,Intent intent){schedule(c);changed();}
}
