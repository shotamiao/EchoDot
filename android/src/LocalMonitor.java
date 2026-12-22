package me.echodot.presence;

import android.content.*;
import android.net.*;
import android.os.*;

// Owned by the main thread. A single monitor serves every visible screen
// and service, without granting the network transport access to the log.
final class LocalMonitor {
    static final int ACTIVITY=1, SYNC=2, STANDBY=4;
    private static LocalMonitor singleton;
    static LocalMonitor get(Context c) {
        if(singleton==null)singleton=new LocalMonitor(c.getApplicationContext());
        return singleton;
    }
    final OnlineBook book=new OnlineBook();
    final SharedPreferences prefs;
    private final Context app;
    private final ConnectivityManager network;
    private final Handler main=new Handler(Looper.getMainLooper());
    private int owners;
    int state=-1;
    String medium="";
    private boolean watching;
    private long lastSave;
    Runnable changed;
    private final Runnable timer=()->poll(false);
    private final Runnable signal=()->{if(owners!=0)poll(true);};
    private final ConnectivityManager.NetworkCallback callbacks=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network n){schedule();}
        @Override public void onLost(Network n){schedule();}
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){schedule();}
        private void schedule(){main.removeCallbacks(signal);main.postDelayed(signal,200);}
    };

    private LocalMonitor(Context context){
        app=context;
        prefs=context.getSharedPreferences("local_monitor",0);
        network=context.getSystemService(ConnectivityManager.class);
        book.restore(prefs.getString("daily",null),System.currentTimeMillis()/1000);
    }
    boolean enabled(){return prefs.getBoolean("record",true);}
    void enable(boolean on){
        if(enabled()==on)return;
        if(!on)closeSample();
        prefs.edit().putBoolean("record",on).apply();
        poll(true);
    }
    void clear(){
        book.reset();
        prefs.edit().remove("daily").apply();
        poll(true);
    }
    void attach(int owner){
        owners|=owner;
        if(!watching && network!=null)try{
            network.registerDefaultNetworkCallback(callbacks);
            watching=true;
        }catch(RuntimeException unavailable){ /* periodic check remains */ }
        poll(false);
    }
    void detach(int owner){
        owners&=~owner;
        if(owners!=0)return;
        main.removeCallbacks(timer);
        main.removeCallbacks(signal);
        closeSample();
        if(watching){
            try{network.unregisterNetworkCallback(callbacks);}catch(RuntimeException ignored){}
            watching=false;
        }
    }
    private void closeSample(){
        if(!enabled())return;
        book.observe(System.currentTimeMillis()/1000,SystemClock.elapsedRealtime()/1000,-1);
        save();
    }
    private void save(){
        lastSave=SystemClock.elapsedRealtime();
        if(book.day!=0)prefs.edit().putString("daily",book.encode()).apply();
    }
    void poll(boolean refresh){
        main.removeCallbacks(timer);
        if(owners==0)return;
        int old=state;
        String previous=medium;
        state=-1;
        medium="";
        try{
            Network n=network.getActiveNetwork();
            NetworkCapabilities c=n==null?null:network.getNetworkCapabilities(n);
            state=c!=null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?1:0;
            if(c!=null)medium=c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?"VPN":
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?"移动网络":
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)?"以太网":"";
        }catch(RuntimeException ignored){}
        if(enabled() || book.day!=(int)((System.currentTimeMillis()/1000+28800)/86400)){
            long now=SystemClock.elapsedRealtime();
            int day=book.day;
            book.observe(System.currentTimeMillis()/1000,now/1000,enabled()?state:-1);
            if(now-lastSave>=60000 || old!=state || day!=book.day)save();
        }
        // No alarm or wake lock. The operating system can defer this in sleep.
        if(enabled() || (owners&ACTIVITY)!=0)main.postDelayed(timer,(owners&ACTIVITY)!=0?10000:60000);
        DeskWidget.refresh(app,old!=state);
        if(state==1)Updater.daily(app);
        if(changed!=null && (refresh || old!=state || !medium.equals(previous)))changed.run();
    }
}
