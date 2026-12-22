package me.echodot.presence;

import android.app.*;
import android.content.*;
import java.time.*;
import java.time.format.DateTimeFormatter;

public final class LifeReminder extends BroadcastReceiver {
    private static final String CHANNEL="personal_reminders";
    static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm",java.util.Locale.ROOT);
    static void schedule(Context c){
        if(!LifeStore.file(c).exists())return;
        try(LifeStore store=new LifeStore(c)){schedule(c,store);}catch(RuntimeException ignored){}
    }
    static void schedule(Context c,LifeStore store){
        AlarmManager manager=c.getSystemService(AlarmManager.class);
        PendingIntent intent=PendingIntent.getBroadcast(c,707,new Intent(c,LifeReminder.class),PendingIntent.FLAG_IMMUTABLE);
        String next=store.next();
        if(next==null){manager.cancel(intent);return;}
        long at=LocalDateTime.parse(next,FORMAT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,intent);
    }
    public void onReceive(Context c,Intent intent){
        if(!LifeStore.file(c).exists())return;
        try(LifeStore store=new LifeStore(c)){
            String now=LocalDateTime.now().format(FORMAT),next=store.next();
            if(next!=null && next.compareTo(now)<=0){
                NotificationManager m=c.getSystemService(NotificationManager.class);
                m.createNotificationChannel(new NotificationChannel(CHANNEL,"生活提醒",NotificationManager.IMPORTANCE_DEFAULT));
                PendingIntent open=PendingIntent.getActivity(c,707,new Intent(c,LifeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
                if(m.areNotificationsEnabled())m.notify(707,new Notification.Builder(c,CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("EchoDot · 生活空间")
                    .setContentText("你有待查看的提醒").setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setAutoCancel(true).setContentIntent(open).build());
                store.change("fire",now);
            }
            schedule(c,store);
        }catch(RuntimeException ignored){}
    }
}
