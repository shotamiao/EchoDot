package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.os.*;
import android.security.keystore.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.*;

final class Fleet {
    static final String ORIGIN="https://devices.shotamiao.online";
    private static final String ALIAS="EchoDot.device.group.1";
    private static final Map<Integer,Integer> low=new HashMap<>();
    static volatile List<FleetData> rows=Collections.emptyList();
    static volatile String status="";
    static volatile long sample;
    static volatile boolean busy;
    private static long next;
    static SharedPreferences settings(Context c){return c.getSharedPreferences("fleet1",0);}
    static boolean joined(Context c){return settings(c).contains("identity");}
    static boolean background(Context c){
        SharedPreferences p=c.getSharedPreferences("device",0);
        return (p.getBoolean("space9",false)&&p.getBoolean("only9",false))||
            (joined(c)&&settings(c).getBoolean("background",false));
    }
    static boolean hidden(Context c){
        SharedPreferences p=c.getSharedPreferences("device",0);
        return p.getInt("mode",1)==3||p.getLong("invisibleUntil",0)>System.currentTimeMillis();
    }
    private static Key key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return store.getKey(ALIAS,null);
        if(!create)throw new GeneralSecurityException();
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return gen.generateKey();
    }
    private static void save(Context ctx,String code)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        c.updateAAD(ORIGIN.getBytes(US_ASCII));
        String blob=LifeWire.hex(c.getIV())+LifeWire.hex(c.doFinal(code.getBytes(US_ASCII)));
        if(!settings(ctx).edit().putString("identity",blob).commit())throw new GeneralSecurityException();
    }
    private static LifeWire load(Context ctx)throws Exception{
        byte[] raw=LifeWire.unhex(settings(ctx).getString("identity",""));
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,raw,0,12));
        c.updateAAD(ORIGIN.getBytes(US_ASCII));byte[] clear=c.doFinal(raw,12,raw.length-12);
        try{
            LifeWire wire=new LifeWire(new String(clear,US_ASCII));
            if(!ORIGIN.equals(wire.host))throw new SecurityException();
            return wire;
        }finally{Arrays.fill(clear,(byte)0);}
    }
    static synchronized void tick(Context c){
        if(!joined(c)||busy||hidden(c)||SystemClock.elapsedRealtime()<next)return;
        request(c,null,null,null);
    }
    static synchronized boolean request(Context context,char[] pass,String action,Runnable finished){
        Context c=context.getApplicationContext();boolean leave="logout".equals(action);
        if(busy||(!leave&&hidden(c))||joined(c)==(pass!=null)){
            if(pass!=null)Arrays.fill(pass,'\0');return false;
        }
        busy=true;next=SystemClock.elapsedRealtime()+90000;
        new Thread(()->{
            try{
                LifeWire wire;
                if(leave){
                    try{wire=load(c);}finally{
                        List<FleetData> previous=rows;settings(c).edit().clear().commit();rows=Collections.emptyList();low.clear();
                        for(FleetData r:previous)c.getSystemService(NotificationManager.class).cancel("fleet",r.id);
                        LifeReminder.clearDevice(c,"fleet:");
                        if(Pulse.privateOnly&&!background(c))c.stopService(new Intent(c,Pulse.class));
                    }
                    wire.signed("logout");status="已退出同步";return;
                }
                if(pass!=null){
                    String kind=c.getResources().getConfiguration().smallestScreenWidthDp>=600?"tablet":"phone";
                    String code=Space.login(ORIGIN,pass,kind,false,true,PrivateDevice::request);
                    wire=new LifeWire(code);
                    try{save(c,code);}catch(Exception e){wire.signed("logout");throw e;}
                }else wire=load(c);
                if(hidden(c))return;
                String body=action==null?"fleet "+PrivateDevice.ping(c,wire).substring(5):action;
                List<FleetData> snapshot=FleetData.parse(wire.signed(body));
                sample=SystemClock.elapsedRealtime();rows=snapshot;status=action==null?"已同步":"提醒规则已同步";
                if(!hidden(c))alerts(c,snapshot);
            }catch(Exception e){
                rows=Collections.emptyList();
                status=leave?"本机已退出，远端未确认移除":e instanceof SecurityException?"请检查密码、设备数量或登录状态":"同步失败，请检查设备服务、网络和时间";
            }finally{
                if(pass!=null)Arrays.fill(pass,'\0');
                busy=false;
                if(finished!=null)new Handler(Looper.getMainLooper()).post(finished);
            }
        },"device-fleet").start();
        return true;
    }
    private static void alerts(Context c,List<FleetData> snapshot){
        if(!settings(c).getBoolean("notify",false)||c.getSystemService(KeyguardManager.class).isDeviceLocked())return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        for(FleetData r:snapshot){
            boolean known=low.containsKey(r.id);
            if(!r.trigger(low)){
                if(known&&!low.containsKey(r.id)){
                    nm.cancel("fleet",r.id);LifeReminder.clearDevice(c,"fleet:"+r.id);
                }
                continue;
            }
            if(!LifeReminder.device(c,"fleet:"+r.id)||!nm.areNotificationsEnabled())continue;
            NotificationChannel channel=new NotificationChannel("fleet1","多设备低电量",NotificationManager.IMPORTANCE_HIGH);
            channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            nm.createNotificationChannel(channel);
            PendingIntent open=PendingIntent.getActivity(c,65,new Intent(c,MainActivity.class).setAction("me.echodot.FLEET"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            try{
                synchronized(PrivateActivity.class){
                    boolean quiet=PrivateActivity.concealPreviews(c);
                    nm.notify("fleet",r.id,new Notification.Builder(c,"fleet1").setSmallIcon(R.drawable.status)
                        .setVisibility(Notification.VISIBILITY_SECRET).setAutoCancel(true).setContentIntent(open)
                        .setContentTitle(quiet?"EchoDot · 电量提醒":r.name+" · "+r.level+"%")
                        .setContentText(quiet?"打开回响查看设备状态":r.text.isEmpty()?"请及时充电":r.text).build());
                }
            }catch(SecurityException blocked){low.remove(r.id);}
        }
    }
}
