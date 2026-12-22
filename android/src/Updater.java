package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import org.json.*;

final class Updater {
    static final String API="https://api.github.com/repos/shotamiao/EchoDot/releases/latest";
    private static final String REPO="https://github.com/shotamiao/EchoDot/releases/download/";
    static final String FILE="EchoDot.apk";
    private static boolean checking,downloading;
    final String tag,digest;
    final int size;
    Updater(String t,String sha,int n){tag=t;digest=sha;size=n;}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("updates6",0);}
    static void daily(Context c){
        SharedPreferences p=prefs(c);
        long now=System.currentTimeMillis(),last=p.getLong("last",0);
        if(p.getBoolean("daily",true) && (now<last || now-last>=86400000))check(c,null);
    }
    private static byte[] fetch(String url,int limit)throws IOException{
        for(int redirects=0;redirects<4;redirects++){
            HttpsURLConnection h=(HttpsURLConnection)new URL(url).openConnection();
            try{
                h.setConnectTimeout(7000);h.setReadTimeout(12000);h.setInstanceFollowRedirects(false);
                h.setRequestProperty("User-Agent","EchoDot-Update");h.setUseCaches(false);
                int code=h.getResponseCode();
                if(code>=300 && code<=399 && !API.equals(url)){
                    String to=h.getHeaderField("Location");
                    if(to==null || !to.startsWith("https://release-assets.githubusercontent.com/"))throw new IOException();
                    url=to;continue;
                }
                if(code!=200 || h.getContentLengthLong()>limit)throw new IOException();
                try(InputStream in=h.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;
                    while((n=in.read(buf))!=-1){
                        if(out.size()+n>limit)throw new IOException();
                        out.write(buf,0,n);
                    }
                    return out.toByteArray();
                }
            }finally{h.disconnect();}
        }
        throw new IOException();
    }
    static Updater parse(JSONObject r)throws Exception{
        String tag=r.getString("tag_name");
        if(r.getBoolean("draft") || r.getBoolean("prerelease") || !Portable.newer(tag))return null;
        JSONArray assets=r.getJSONArray("assets");
        for(int i=0;i<assets.length();i++){
            JSONObject a=assets.getJSONObject(i);
            if(!FILE.equals(a.getString("name")))continue;
            long size=a.getLong("size");String hash=a.getString("digest");
            if(!hash.matches("sha256:[0-9a-f]{64}") || size<=0 || size>8388608 ||
                !(REPO+tag+"/"+FILE).equals(a.getString("browser_download_url")))throw new IOException();
            return new Updater(tag,hash.substring(7),(int)size);
        }
        throw new IOException();
    }
    private static void say(Context c,String message){Toast.makeText(c,message,Toast.LENGTH_LONG).show();}
    private static boolean ready(Activity a){return a!=null && !a.isFinishing() && !a.isDestroyed() && !a.isChangingConfigurations();}
    static synchronized void check(Context ctx,Activity owner){
        Context c=ctx.getApplicationContext();
        if(checking){if(owner!=null)say(c,"正在检查更新，请稍后再试");return;}
        checking=true;
        prefs(c).edit().putLong("last",System.currentTimeMillis()).apply();
        if(owner!=null)say(c,"正在检查 GitHub 正式版…");
        new Thread(()->{
            Updater found=null;boolean ok=false;
            try{
                found=parse(new JSONObject(new String(fetch(API,262144),StandardCharsets.UTF_8)));
                ok=true;
            }catch(Exception ignored){}
            final Updater u=found;final boolean success=ok;
            new android.os.Handler(c.getMainLooper()).post(()->{
                synchronized(Updater.class){checking=false;}
                if(success)prefs(c).edit().putString("found",u==null?"":u.tag).apply();
                if(ready(owner)){
                    if(!success)say(c,"无法核实更新，请稍后再试");
                    else if(u==null)say(c,"当前已是最新版本");
                    else u.prompt(owner);
                }else if(u!=null && prefs(c).getBoolean("daily",true)){
                    NotificationManager m=c.getSystemService(NotificationManager.class);
                    m.createNotificationChannel(new NotificationChannel("updates","版本更新",NotificationManager.IMPORTANCE_DEFAULT));
                    Intent i=new Intent(c,MainActivity.class).setAction("me.echodot.UPDATE");
                    try{m.notify(63,new Notification.Builder(c,"updates").setSmallIcon(R.drawable.status)
                        .setContentTitle("EchoDot "+u.tag+" 可用").setContentText("点此检查并选择是否下载").setAutoCancel(true)
                        .setContentIntent(PendingIntent.getActivity(c,63,i,PendingIntent.FLAG_IMMUTABLE)).build());}
                    catch(SecurityException ignored){}
                }
            });
        },"EchoDot-update").start();
    }
    private void prompt(Activity a){
        new AlertDialog.Builder(a).setTitle("发现 EchoDot "+tag)
            .setMessage("从 GitHub 下载 "+((size+1023)/1024)+" KB 的安装包？校验通过后将再次询问是否安装。")
            .setNegativeButton("稍后",null).setPositiveButton("下载",(d,k)->download(a)).show();
    }
    private void download(Activity a){
        if(downloading)return;
        downloading=true;say(a,"正在下载并校验安装包");
        new Thread(()->{
            File file=new File(a.getCacheDir(),FILE);
            boolean valid=false;
            try{
                byte[] bytes=fetch(REPO+tag+"/"+FILE,size);
                StringBuilder sha=new StringBuilder();
                for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))sha.append(String.format(Locale.ROOT,"%02x",b&255));
                if(bytes.length!=size || !digest.contentEquals(sha))throw new IOException();
                try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}
                PackageManager pm=a.getPackageManager();
                PackageInfo other=pm.getPackageArchiveInfo(file.getPath(),PackageManager.GET_SIGNATURES);
                PackageInfo current=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
                valid=other!=null && current.packageName.equals(other.packageName) && other.versionCode>current.versionCode &&
                    tag.equals("v"+other.versionName) && current.signatures!=null && current.signatures.length>0 &&
                    java.util.Arrays.equals(current.signatures,other.signatures);
            }catch(Exception ignored){}
            final boolean passed=valid;
            if(!passed)file.delete();
            a.runOnUiThread(()->{
                downloading=false;
                if(!ready(a))return;
                if(!passed){say(a,"下载失败或签名、版本、校验值不匹配");return;}
                new AlertDialog.Builder(a).setTitle("安装 EchoDot "+tag+"？").setMessage("安装包已校验。系统将继续确认安装。")
                    .setNegativeButton("取消",(d,k)->file.delete()).setPositiveButton("继续安装",(d,k)->{
                        try{
                            if(!a.getPackageManager().canRequestPackageInstalls()){
                                say(a,"允许此来源后，请返回重新检查并确认安装");
                                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
                                return;
                            }
                            a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(
                                Uri.parse("content://"+a.getPackageName()+".update/"+FILE),"application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                        }catch(RuntimeException e){say(a,"系统无法打开安装程序");}
                    }).show();
            });
        },"EchoDot-download").start();
    }
}
