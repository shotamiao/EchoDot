package me.echodot.presence;

import android.content.*;
import android.database.Cursor;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Private ED1 snapshots, independent of the live database and of portable recovery keys. */
final class LocalBackups {
    private static final String KEY="EchoDot.Life.LocalSnapshots.1";
    private static final Object ROTATION=new Object();
    private static final AtomicBoolean running=new AtomicBoolean();
    private static final long DAY=86400000L;
    private static File directory(Context c){return new File(c.getNoBackupFilesDir(),"life-snapshots");}
    static SharedPreferences preferences(Context c){return c.getSharedPreferences("local_backups",0);}
    static int interval(Context c){return preferences(c).getInt("days",0);}
    static int limit(Context c){return preferences(c).getInt("keep",5);}
    static File[] list(Context c){
        File[] files=directory(c).listFiles(f->f.isFile()&&f.getName().matches("(auto|manual|before)-[0-9]+-[a-f0-9-]+\\.edlife"));
        if(files==null)return new File[0];
        Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        return files;
    }
    static String label(File file){
        String type=file.getName().startsWith("auto-")?"自动":file.getName().startsWith("before-")?"恢复前":"手动";
        String time=Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm",Locale.ROOT));
        return time+"  ·  "+type+"  ·  "+Math.max(1,file.length()/1024)+" KB";
    }
    private static void trim(Context c,String type,int keep){
        // Never hold the UI behind a long Keystore operation. Only rotation serializes here.
        synchronized(ROTATION){
            if("auto".equals(type))keep=limit(c);
            for(File f:list(c))if(f.getName().startsWith(type+"-")&&--keep<0){
                if(!f.delete())preferences(c).edit().putBoolean("cleanup",true).apply();
            }
        }
    }
    static void configure(Context c,int days,int keep){
        preferences(c).edit().putInt("days",days).putInt("keep",keep).remove("retry").putBoolean("cleanup",false).apply();
        trim(c,"auto",keep);
    }
    static final class Empty extends IOException {}
    static final class Safety extends IOException {}
    static synchronized void save(Context c,LifeStore db,String type)throws Exception{
        String revision=db.revision();
        if("0".equals(db.record("mobileCount")[0]))throw new Empty();
        File dir=directory(c);
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File tmp=File.createTempFile("pending-",".tmp",dir);
        try{
            LifeWire wire=LifeWire.localBackup(JournalActivity.wrapper(KEY,true));
            try(FileOutputStream out=new FileOutputStream(tmp)){
                db.backup(out,wire);out.getFD().sync();
            }
            // Publish only snapshots which the same restore path can actually open.
            try(InputStream in=new FileInputStream(tmp);LifeStore copy=LifeStore.stage(c,in,wire)){
                if(!db.record("mobileCount")[0].equals(copy.record("count")[0]))throw new IOException();
            }
            if(!revision.equals(db.revision()))throw new LifeStore.Stale();
            long now=System.currentTimeMillis();
            File target=new File(dir,type+"-"+now+"-"+UUID.randomUUID()+".edlife");
            if(type.equals("auto")&&interval(c)==0)return;
            if(!tmp.renameTo(target))throw new IOException();
            if(type.equals("auto")){
                preferences(c).edit().putLong("last",now).remove("retry").putBoolean("failed",false).apply();
                trim(c,type,limit(c));
            }
        }finally{if(tmp.exists())tmp.delete();}
    }
    static void due(Context context){
        Context app=context.getApplicationContext();
        int days=interval(app);
        long now=System.currentTimeMillis(),last=preferences(app).getLong("last",0);
        if(days==0||now<preferences(app).getLong("retry",0)||(now>=last&&now-last<days*DAY)||
                !running.compareAndSet(false,true))return;
        new Thread(()->{
            try(LifeStore db=new LifeStore(app)){
                synchronized(LocalBackups.class){
                    if(interval(app)!=0)save(app,db,"auto");
                }
            }catch(Empty ignored){}
            catch(Exception e){preferences(app).edit().putBoolean("failed",true)
                .putLong("retry",System.currentTimeMillis()+3600000L).apply();}
            finally{running.set(false);}
        },"life-auto-backup").start();
    }
    static final class Preview implements AutoCloseable {
        final LifeStore staged;
        final String revision,description;
        private Preview(LifeStore staged,String revision,String description){
            this.staged=staged;this.revision=revision;this.description=description;
        }
        public void close(){staged.close();}
        void apply(Context app,LifeStore live)throws Exception{
            live.checkRestore(staged,revision);
            if(!"0".equals(live.record("mobileCount")[0])){
                try{save(app,live,"before");}
                catch(LifeStore.Stale e){throw e;}
                catch(Exception e){throw new Safety();}
            }
            live.commitRestore(staged,revision);
            try{trim(app,"before",3);}catch(RuntimeException ignored){preferences(app).edit().putBoolean("cleanup",true).apply();}
        }
    }
    static Preview preview(Context c,LifeStore live,InputStream in,LifeWire key)throws Exception{
        String revision=live.revision();
        LifeStore staged=LifeStore.stage(c,in,key);
        try{
            live.checkRestore(staged,revision);
            int incoming=Integer.parseInt(staged.record("count")[0]),shown=0;
            int ordinary=Integer.parseInt(live.record("mobileCount")[0]);
            int retained=Integer.parseInt(live.record("count")[0])-ordinary;
            StringBuilder info=new StringBuilder("备份共 ").append(incoming).append(" 条\n");
            try(Cursor cur=staged.read("mobilePreview")){
                while(cur.moveToNext()){
                    int count=cur.getInt(1);shown+=count;
                    info.append("\n").append(LifeStore.TYPES[cur.getInt(0)]).append("    ").append(count);
                }
            }
            if(incoming>shown)info.append("\n习惯、打卡和原始角色记忆    ").append(incoming-shown);
            info.append("\n\n替换本机 ").append(ordinary).append(" 条，保留受限记录 ").append(retained)
                .append(" 条。恢复后共 ").append(incoming+retained).append(" 条。")
                .append("\n\n先为被替换的记录创建加密副本，保留最近 3 份。聊天、模型和设备配置不变，不会开启生活同步。");
            return new Preview(staged,revision,info.toString());
        }catch(Exception e){staged.close();throw e;}
    }
    static Preview open(Context c,LifeStore db,File f)throws Exception{
        LifeWire key=LifeWire.localBackup(JournalActivity.wrapper(KEY,false));
        try(InputStream in=new FileInputStream(f)){return preview(c,db,in,key);}
    }
}
