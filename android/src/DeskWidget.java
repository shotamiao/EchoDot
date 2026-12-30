package me.echodot.presence;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.widget.RemoteViews;
import java.util.*;

public final class DeskWidget extends AppWidgetProvider {
    private static long last;
    private static final String REFRESH="me.echodot.widget.REFRESH";
    static RemoteViews views(Context c){
        RemoteViews v=new RemoteViews(c.getPackageName(),R.layout.echodot_widget);
        boolean hidden=PrivateActivity.concealPreviews(c),shield=PrivateActivity.shielding(c);
        v.setViewVisibility(R.id.widget_icon,shield?android.view.View.GONE:android.view.View.VISIBLE);
        if(hidden)v.setImageViewResource(R.id.widget_icon,R.drawable.echo_suzu);
        else v.setImageViewBitmap(R.id.widget_icon,AppPortrait.rounded(AppPortrait.read(c),80));
        String label="状态未知";
        try{
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities cap=cm.getNetworkCapabilities(cm.getActiveNetwork());
            label=cap!=null && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?"已联网":"未联网";
        }catch(RuntimeException ignored){}
        v.setTextViewText(R.id.widget_net,hidden?"回响":label);
        Intent b=c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int n=b==null?-1:b.getIntExtra("level",-1),total=b==null?0:b.getIntExtra("scale",0);
        boolean charging=b!=null && b.getIntExtra("status",0)==BatteryManager.BATTERY_STATUS_CHARGING;
        v.setTextViewText(R.id.widget_power,shield?"隐私模式":hidden?"已隐藏":total>0 && n>=0 && n<=total?(charging?"⚡":"")+(int)(100L*n/total)+"%":"—");
        v.setTextViewText(R.id.widget_refresh,hidden?"点此打开回响":String.format(Locale.ROOT,"%tR 更新   ·   点此刷新",new Date()));
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        v.setOnClickPendingIntent(R.id.widget_open,PendingIntent.getActivity(c,61,new Intent(c,MainActivity.class),flags));
        v.setOnClickPendingIntent(R.id.widget_refresh,hidden?PendingIntent.getActivity(c,61,new Intent(c,MainActivity.class),flags):
            PendingIntent.getBroadcast(c,62,new Intent(c,DeskWidget.class).setAction(REFRESH),flags));
        return v;
    }
    static synchronized void refresh(Context c,boolean force){
        long now=SystemClock.elapsedRealtime();
        if(!force && last>0 && now-last<60000)return;
        last=now;
        try{
            AppWidgetManager manager=AppWidgetManager.getInstance(c);
            int[] ids=manager.getAppWidgetIds(new ComponentName(c,DeskWidget.class));
            if(ids.length>0)manager.updateAppWidget(ids,views(c));
        }catch(RuntimeException ignored){}
    }
    @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){synchronized(DeskWidget.class){m.updateAppWidget(ids,views(c));}}
    @Override public void onReceive(Context c,Intent i){
        if(REFRESH.equals(i.getAction()))refresh(c,true);
        else super.onReceive(c,i);
    }
}
