package me.echodot.presence;

import android.content.*;
import android.os.*;
import android.security.keystore.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.*;

// The existing public status credential is independently sealed and bound to its origin.
final class PrivateDevice {
    private static final String ALIAS="EchoDot.status.9";
    private static Key key(boolean create)throws Exception{
        KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);
        if(k.containsAlias(ALIAS))return k.getKey(ALIAS,null);
        if(!create)throw new GeneralSecurityException();
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static String read(String url,String encoded)throws Exception{
        byte[] b=LifeWire.unhex(encoded);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,b,0,12));
        c.updateAAD(url.getBytes(UTF_8));byte[] v=c.doFinal(b,12,b.length-12);
        try{return new String(v,US_ASCII);}finally{Arrays.fill(v,(byte)0);}
    }
    static synchronized boolean save(SharedPreferences p,String url,String value){
        try{
            if(url.isEmpty()||!Beacon.validKey(value))return false;
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
            c.updateAAD(url.getBytes(UTF_8));
            String encoded=LifeWire.hex(c.getIV())+LifeWire.hex(c.doFinal(value.getBytes(US_ASCII)));
            if(!value.equals(read(url,encoded)))return false;
            return p.edit().putString("url",url).putString("statusCipher",encoded).remove("key").commit();
        }catch(Exception failed){return false;}
    }
    static synchronized String load(SharedPreferences p){
        String old=p.getString("key",""),host=p.getString("url","");
        if(!old.isEmpty())return save(p,host,old)?old:"";
        try{return read(host,p.getString("statusCipher",""));}catch(Exception failed){return "";}
    }
    static String ping(Context c,LifeWire w){
        if(w.power){
            BatteryManager b=c.getSystemService(BatteryManager.class);
            if(b!=null){
                int n=b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if(n>=0&&n<=100)return "ping "+n+(b.isCharging()?" 1":" 0");
            }
        }
        return "ping - -";
    }
    static String request(String url,String body)throws java.io.IOException{
        return LifeWire.post(url,body,null,null);
    }
    static void mark(Context ctx,boolean on){
        SharedPreferences.Editor e=ctx.getSharedPreferences("device",0).edit();
        if(on)e.putBoolean("space9",true).apply();
        else{
            e.remove("space9").remove("only9").apply();
            if(Pulse.privateOnly&&!Fleet.background(ctx))ctx.stopService(new Intent(ctx,Pulse.class));
        }
    }
    static String list(Context ctx,LifeWire w)throws Exception{
        SharedPreferences p=ctx.getSharedPreferences("device",0);
        if(p.getInt("mode",1)!=3&&p.getLong("invisibleUntil",0)<=System.currentTimeMillis())
            w.signed(ping(ctx,w));
        return Space.display(w.signed("list"));
    }
    private static long next;
    static synchronized void tick(Context ctx){
        Context c=ctx.getApplicationContext();
        SharedPreferences prefs=c.getSharedPreferences("device",0);
        if(!prefs.getBoolean("space9",false)||SystemClock.elapsedRealtime()<next||
                prefs.getInt("mode",1)==3||prefs.getLong("invisibleUntil",0)>System.currentTimeMillis())return;
        next=SystemClock.elapsedRealtime()+150000;
        new Thread(()->{
            try(LifeStore db=new LifeStore(c)){
                String[] r=db.record("spaceGet");if(r==null)return;
                LifeWire w=LifeSync.unlock(r[0]);
                if(prefs.getBoolean("space9",false)&&prefs.getInt("mode",1)!=3&&prefs.getLong("invisibleUntil",0)<=System.currentTimeMillis())w.signed(ping(c,w));
            }catch(Exception ignored){}
        },"private-status").start();
    }
}
