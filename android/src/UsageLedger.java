package me.echodot.presence;

import android.app.usage.UsageEvents;
import android.app.AppOpsManager;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Device-only daily aggregates. Nothing in LifeStore, the journal bridge or device transport. */
final class UsageLedger {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final Handler UI=new Handler(Looper.getMainLooper());
    private static AppOpsManager.OnOpChangedListener watcher;
    static final String[] GROUPS={"其他","效率","社交","影音","游戏","阅读","出行","工具"};
    static final class App {
        final String id,name;
        int group,limit;
        final long[] ms=new long[30];
        App(Context c,String id){
            this.id=id;
            String title=id;
            try{
                PackageManager pm=c.getPackageManager();
                ApplicationInfo info=pm.getApplicationInfo(id,0);
                title=info.loadLabel(pm).toString().replace('\n',' ').trim();
                switch(info.category){
                    case ApplicationInfo.CATEGORY_PRODUCTIVITY:group=1;break;
                    case ApplicationInfo.CATEGORY_SOCIAL:group=2;break;
                    case ApplicationInfo.CATEGORY_AUDIO:case ApplicationInfo.CATEGORY_VIDEO:
                    case ApplicationInfo.CATEGORY_IMAGE:group=3;break;
                    case ApplicationInfo.CATEGORY_GAME:group=4;break;
                    case ApplicationInfo.CATEGORY_NEWS:group=5;break;
                    case ApplicationInfo.CATEGORY_MAPS:group=6;break;
                }
            }catch(PackageManager.NameNotFoundException|RuntimeException ignored){}
            name=title.isEmpty()?id:title;
        }
    }
    static final class Report {
        int today=(int)LocalDate.now().toEpochDay();
        final Map<String,App> apps=new HashMap<>();
        final long[] total=new long[30];
        boolean enabled;
        String warning="";
    }
    private static File file(Context c){return new File(c.getNoBackupFilesDir(),"usage-days.db");}
    private static SQLiteDatabase open(Context c){
        SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(file(c),null);
        try{
            db.execSQL("PRAGMA secure_delete=ON");
            db.execSQL("CREATE TABLE IF NOT EXISTS gate(singleton INTEGER PRIMARY KEY,enabled INTEGER,since INTEGER,cursor INTEGER)");
            db.execSQL("INSERT OR IGNORE INTO gate VALUES(1,0,0,0)");
            db.execSQL("CREATE TABLE IF NOT EXISTS daily(day INTEGER,pkg TEXT,ms INTEGER,PRIMARY KEY(day,pkg))");
            db.execSQL("CREATE TABLE IF NOT EXISTS prefs(pkg TEXT PRIMARY KEY,category INTEGER,minutes INTEGER)");
            return db;
        }catch(RuntimeException e){db.close();throw e;}
    }
    private static void stop(SQLiteDatabase db){
        db.execSQL("UPDATE gate SET enabled=0,since=0,cursor=0");
    }
    private static synchronized void observe(Context app){
        if(watcher!=null)return;
        watcher=(op,pkg)->{
            if(!Foreground.allowed(app))revoke(app);
        };
        try{
            app.getSystemService(AppOpsManager.class).startWatchingMode(
                AppOpsManager.OPSTR_GET_USAGE_STATS,app.getPackageName(),watcher);
        }catch(RuntimeException unavailable){watcher=null;}
    }
    static void refreshIfEnabled(Context context){
        Context c=context.getApplicationContext();
        IO.execute(()->{
            if(!file(c).exists())return;
            observe(c);
            try(SQLiteDatabase db=open(c)){update(c,db);}
            catch(RuntimeException ignored){} // The next visit to the report can retry.
        });
    }
    static void revoke(Context context){
        Context c=context.getApplicationContext();
        IO.execute(()->{
            if(!file(c).exists())return;
            try(SQLiteDatabase db=open(c)){stop(db);}catch(RuntimeException ignored){}
        });
    }
    enum Action { READ, START, PAUSE, CLEAR, CONFIGURE }
    static void run(Context context,Action action,String id,int category,int minutes,Consumer<Report> callback){
        Context c=context.getApplicationContext();
        long requested=System.currentTimeMillis();
        IO.execute(()->{
            Report result=new Report();
            observe(c);
            try(SQLiteDatabase db=open(c)){
                if(action==Action.CLEAR){
                    db.beginTransaction();
                    try{
                        db.execSQL("DELETE FROM daily");db.execSQL("DELETE FROM prefs");
                        db.execSQL("UPDATE gate SET since=?,cursor=?",new Object[]{requested,requested});
                        db.setTransactionSuccessful();
                    }finally{db.endTransaction();}
                }
                if(action==Action.PAUSE||!Foreground.allowed(c))stop(db);
                else if(action==Action.START){
                    db.execSQL("UPDATE gate SET enabled=1,since=?,cursor=? WHERE enabled=0",new Object[]{requested,requested});
                }else if(action==Action.CONFIGURE){
                    db.execSQL("INSERT OR REPLACE INTO prefs VALUES(?,?,?)",new Object[]{id,category,minutes});
                }
                if(action==Action.READ||action==Action.START){
                    try{update(c,db);}catch(RuntimeException e){result.warning="系统用量暂不可用，已保留本机记录。";}
                }
                read(c,db,result);
            }catch(RuntimeException e){result.warning="未能读取或保存用量，请稍后重试。";}
            UI.post(()->callback.accept(result));
        });
    }
    private static void read(Context c,SQLiteDatabase db,Report report){
        if(!Foreground.allowed(c)||!Foreground.unlocked(c))return;
        db.execSQL("DELETE FROM daily WHERE day<?",new Object[]{report.today-29});
        try(Cursor cur=db.rawQuery("SELECT enabled FROM gate",null)){
            report.enabled=cur.moveToFirst()&&cur.getInt(0)==1;
        }
        try(Cursor cur=db.rawQuery("SELECT day,pkg,ms FROM daily WHERE day BETWEEN ? AND ?",
                new String[]{""+(report.today-29),""+report.today})){
            while(cur.moveToNext()){
                int age=report.today-cur.getInt(0);
                String id=cur.getString(1);
                if(id.isEmpty())report.total[age]=cur.getLong(2);
                else report.apps.computeIfAbsent(id,key->new App(c,key)).ms[age]=cur.getLong(2);
            }
        }
        try(Cursor cur=db.rawQuery("SELECT pkg,category,minutes FROM prefs",null)){
            while(cur.moveToNext()){
                App app=report.apps.computeIfAbsent(cur.getString(0),key->new App(c,key));
                app.group=cur.getInt(1);app.limit=cur.getInt(2);
            }
        }
    }
    private static long midnight(LocalDate day,ZoneId zone){return day.atStartOfDay(zone).toInstant().toEpochMilli();}
    private static void update(Context c,SQLiteDatabase db){
        if(!Foreground.allowed(c)){stop(db);return;}
        if(!Foreground.unlocked(c))return;
        long since,last;
        try(Cursor cur=db.rawQuery("SELECT enabled,since,cursor FROM gate",null)){
            if(!cur.moveToFirst()||cur.getInt(0)==0)return;
            since=cur.getLong(1);last=cur.getLong(2);
        }
        long now=System.currentTimeMillis();
        ZoneId zone=ZoneId.systemDefault();
        LocalDate today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        long start=Math.max(last,midnight(today.minusDays(29),zone));
        if(start>=now)return;
        // A short lookback recovers a still-open activity at the last refresh.
        // No event before consent, a clear, or a resume can contribute.
        UsageEvents events=c.getSystemService(UsageStatsManager.class).queryEvents(Math.max(since,start-86400000L),now);
        if(events==null)throw new IllegalStateException();
        Map<String,Long> open=new HashMap<>();
        Map<String,List<UsageSpan>> spans=new HashMap<>();
        UsageEvents.Event e=new UsageEvents.Event();
        while(events.hasNextEvent()&&events.getNextEvent(e)){
            String pkg=e.getPackageName();
            long at=Math.min(now,e.getTimeStamp());
            switch(e.getEventType()){
                case UsageEvents.Event.ACTIVITY_RESUMED:
                    if(pkg!=null&&!pkg.isEmpty())open.putIfAbsent(pkg,at);
                    break;
                case UsageEvents.Event.ACTIVITY_PAUSED:
                    close(open,spans,pkg,start,at);break;
                case UsageEvents.Event.SCREEN_NON_INTERACTIVE:case UsageEvents.Event.KEYGUARD_SHOWN:
                case UsageEvents.Event.DEVICE_SHUTDOWN:
                    for(String key:new ArrayList<>(open.keySet()))close(open,spans,key,start,at);
                    break;
                case UsageEvents.Event.DEVICE_STARTUP:open.clear();break;
            }
        }
        for(String key:new ArrayList<>(open.keySet()))close(open,spans,key,start,now);
        if(!Foreground.allowed(c)){stop(db);return;}
        if(!Foreground.unlocked(c))return;
        db.beginTransaction();
        try{
            List<UsageSpan> all=new ArrayList<>();
            for(Map.Entry<String,List<UsageSpan>> entry:spans.entrySet()){
                List<UsageSpan> merged=UsageSpan.merge(entry.getValue());
                add(db,zone,entry.getKey(),merged);all.addAll(merged);
            }
            // Concurrent windows count once for the phone and individually for each app.
            add(db,zone,"",UsageSpan.merge(all));
            db.execSQL("DELETE FROM daily WHERE day<?",new Object[]{today.toEpochDay()-29});
            db.execSQL("UPDATE gate SET cursor=?",new Object[]{now});
            if(Foreground.allowed(c)&&Foreground.unlocked(c))db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private static void close(Map<String,Long> open,Map<String,List<UsageSpan>> spans,String pkg,long floor,long at){
        Long began=open.remove(pkg);
        if(began==null||at<=Math.max(floor,began))return;
        spans.computeIfAbsent(pkg,k->new ArrayList<>()).add(new UsageSpan(Math.max(floor,began),at));
    }
    private static void add(SQLiteDatabase db,ZoneId zone,String pkg,List<UsageSpan> spans){
        Map<Long,Long> sums=new HashMap<>();
        for(UsageSpan span:spans){
            long t=span.start;
            while(t<span.end){
                LocalDate d=Instant.ofEpochMilli(t).atZone(zone).toLocalDate();
                long limit=Math.min(span.end,midnight(d.plusDays(1),zone));
                sums.merge(d.toEpochDay(),limit-t,Long::sum);t=limit;
            }
        }
        for(Map.Entry<Long,Long> row:sums.entrySet()){
            db.execSQL("INSERT OR IGNORE INTO daily VALUES(?,?,0)",new Object[]{row.getKey(),pkg});
            db.execSQL("UPDATE daily SET ms=ms+? WHERE day=? AND pkg=?",new Object[]{row.getValue(),row.getKey(),pkg});
        }
    }
}
