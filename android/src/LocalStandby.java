package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.os.*;

// Optional local-only recording. There is no URL, device token, alarm,
// Bluetooth access or HTTP client in this service.
public final class LocalStandby extends Service {
    private static final String STOP="me.echodot.presence.LOCAL_STOP";
    static boolean running;
    static Runnable changed;
    private static final String CHANNEL="local";
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null || STOP.equals(intent.getAction()) || !LocalMonitor.get(this).enabled() || Pulse.active){
            stopSelf();return START_NOT_STICKY;
        }
        NotificationChannel channel=new NotificationChannel(CHANNEL,"本机统计",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        int options=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,3,new Intent(this,MainActivity.class),options);
        PendingIntent stop=PendingIntent.getService(this,4,new Intent(this,LocalStandby.class).setAction(STOP),options);
        startForeground(2,new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.status)
            .setContentTitle("EchoDot").setContentText("本机统计服务运行中").setVisibility(Notification.VISIBILITY_SECRET)
            .setShowWhen(false).setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open)
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(
                this,android.R.drawable.ic_media_pause),"停止后台统计",stop).build()).build());
        LocalMonitor.get(this).attach(LocalMonitor.STANDBY);
        running=true;
        if(changed!=null)changed.run();
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){
        LocalMonitor.get(this).detach(LocalMonitor.STANDBY);
        running=false;
        if(changed!=null)changed.run();
        super.onDestroy();
    }
}
