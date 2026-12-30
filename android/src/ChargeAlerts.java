package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class ChargeAlerts {
    private static final String ALIAS="EchoDot.alerts.6",CHANNEL="echodot.charge";
    private static final Map<String,int[]> states=new HashMap<>();
    private static long next;
    private static volatile String status="";
    static String note(Context c){
        if(!enabled(c))return "低电量 ≤ 20% 或充满时提醒。仅开启后加密保存互联密钥。";
        if(!c.getSystemService(NotificationManager.class).areNotificationsEnabled())return "系统通知已关闭，请在手机设置中允许通知。";
        return status.isEmpty()?"随下次同步检查其他设备电量。":status;
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("alerts6",0);}
    static boolean enabled(Context c){return prefs(c).contains("blob");}
    private static KeyStore store() throws Exception{
        KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;
    }
    static synchronized void forget(Context c){
        prefs(c).edit().clear().apply();
        try{store().deleteEntry(ALIAS);}catch(Exception ignored){}
        c.getSystemService(NotificationManager.class).cancel(61);
        LifeReminder.clearDevice(c,"charge");
        states.clear();next=0;status="";
    }
    static synchronized boolean save(Context c,String host,String token){
        if(host.isEmpty() || !host.equals(Beacon.normalize(host)) || !token.matches("[A-Za-z0-9_-]{43}"))return false;
        try{
            forget(c);
            KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,gen.generateKey());
            cipher.updateAAD(host.getBytes(StandardCharsets.UTF_8));
            byte[] bytes=cipher.doFinal(token.getBytes(StandardCharsets.US_ASCII));
            return prefs(c).edit().putString("host",host).putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .putString("blob",Base64.encodeToString(bytes,Base64.NO_WRAP)).commit();
        }catch(Exception e){forget(c);return false;}
    }
    static synchronized String forHeartbeat(Context c,String host){
        long now=android.os.SystemClock.elapsedRealtime();
        if(!enabled(c) || now<next)return null;
        SharedPreferences p=prefs(c);
        if(!host.equals(p.getString("host",""))){forget(c);return null;}
        next=now+240000;
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,store().getKey(ALIAS,null),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),0)));
            cipher.updateAAD(host.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(Base64.decode(p.getString("blob",""),0)),StandardCharsets.US_ASCII);
        }catch(Exception e){forget(c);return null;}
    }
    static synchronized void receive(Context c,String data){
        if(!enabled(c))return;
        if(data==null || data.length()>7900 || !(data.equals("ED6") || data.startsWith("ED6;"))){
            status="未收到提醒数据，请核对服务版本和互联密钥。";return;
        }
        status=data.equals("ED6")?"暂时没有其他设备的有效电量。":"已检查其他设备。低电量或充满时提醒。";
        if(data.equals("ED6"))return;
        ArrayList<String> messages=new ArrayList<>();
        for(String row:data.substring(4).split(";")){
            String[] f=row.split(",",-1);
            if(f.length!=4 || !f[0].matches("[a-z][a-z0-9_-]{0,31}") || !f[1].matches("100|[0-9]{1,2}") ||
                !f[2].matches("[0-3]") || !f[3].matches("([a-f0-9]{2}){1,96}"))continue;
            byte[] b=new byte[f[3].length()/2];
            for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(f[3].substring(i*2,i*2+2),16);
            String name=new String(b,StandardCharsets.UTF_8);
            if(!name.matches("[\\p{L}\\p{M}\\p{N} ._+()（）·-]{1,24}"))continue;
            if(!states.containsKey(f[0]) && states.size()>=32)states.clear();
            int type=Portable.event(states.computeIfAbsent(f[0],k->new int[1]),Integer.parseInt(f[1]),Integer.parseInt(f[2]));
            if(type!=0)messages.add(name+(type==1?" 电量仅剩 "+f[1]+"%":" 已充满"));
        }
        if(messages.isEmpty()||!LifeReminder.device(c,"charge"))return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"跨设备电量",NotificationManager.IMPORTANCE_DEFAULT);
        channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(channel);
        Notification.InboxStyle style=new Notification.InboxStyle();
        for(String msg:messages)style.addLine(msg);
        PendingIntent open=PendingIntent.getActivity(c,64,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        try{
            Notification.Builder builder=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.status).setAutoCancel(true)
                .setContentTitle("EchoDot · 电量提醒").setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(open);
            synchronized(PrivateActivity.class){
                if(PrivateActivity.concealPreviews(c))builder.setContentText("打开回响查看设备状态");
                else builder.setContentText(messages.get(0)).setStyle(style);
                nm.notify(61,builder.build());
            }
        }catch(SecurityException ignored){}
    }
}
