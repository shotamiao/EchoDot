package me.echodot.presence;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

// Deliberately independent of preferences, presence and the settings transfer format.
final class LifeStore implements AutoCloseable {
    private final SQLiteDatabase db;
    private final Map<String,String> sql=new LinkedHashMap<>();
    static final String[] TYPES={"收件箱","日记","备忘","待办","目标","里程碑","日程"};
    static File file(Context c){return new File(c.getNoBackupFilesDir(),"life-v1.db");}
    LifeStore(Context c){this(c,null);}
    LifeStore(Context c,String source){this(c,source,false);}
    private LifeStore(Context c,String source,boolean scratch){
        try(BufferedReader in=new BufferedReader(source==null?
            new InputStreamReader(c.getResources().openRawResource(R.raw.life),StandardCharsets.UTF_8):new StringReader(source))){
            String s;
            while((s=in.readLine())!=null)if(s.startsWith("/*")){
                int i=s.indexOf("*/");sql.put(s.substring(2,i),s.substring(i+2));
            }
        }catch(IOException e){throw new IllegalStateException();}
        // Do not silently delete the user's diary on a corruption error.
        db=scratch?SQLiteDatabase.create(null):SQLiteDatabase.openDatabase(file(c).getPath(),null,SQLiteDatabase.CREATE_IF_NECESSARY|SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            damaged->{throw new IllegalStateException("Cannot read local store");});
        try {
            if(scratch)db.setMaximumSize(32L*1024*1024);
            db.execSQL("PRAGMA temp_store=MEMORY");
            try(Cursor cur=db.rawQuery("PRAGMA secure_delete=ON",null)){cur.moveToFirst();}
            for(String k:sql.keySet())if(k.startsWith("init")||k.equals("androidDetails")||k.startsWith("mobileInit"))db.execSQL(sql.get(k));
            // Keep Windows' SQL and wire format unchanged. Only the native editor sees all rows.
            for(String k:Arrays.asList("backup","studioGoals","studioMemory","studioHabits","studioTicks",
                    "studioEntry","studioNotes","studioMonth","studioDay")){
                String query=sql.get(k);
                if(query!=null)sql.put(k,query.replace("FROM entries","FROM readable_entries")
                    .replace("JOIN entries","JOIN readable_entries").replace("FROM studio_cards","FROM readable_cards"));
            }
            // An ID parked in a draft must remain an ordinary record, even after a restore.
            sql.put("studioEntry",sql.get("studioEntry")+" AND id IN (SELECT id FROM readable_cards)");
        }catch(RuntimeException e){close();throw e;}
    }
    public void close(){db.close();}
    static String[] fresh(int kind,String day,String parent){
        return new String[]{UUID.randomUUID().toString().replace("-",""),""+kind,"","",day,"","",parent,"0",""};
    }
    Cursor read(String key,String... args){return db.rawQuery(sql.get(key),args);}
    static String[] fields(Cursor c){
        String[] r=new String[c.getColumnCount()];
        for(int i=0;i<r.length;i++)r[i]=c.getString(i);
        return r;
    }
    String[] one(String id){
        try(Cursor c=read("one",id)){return c.moveToFirst()?fields(c):null;}
    }
    int flags(String id){
        if(id==null||id.isEmpty())return 0;
        String[] data=record("mobileFlags",id);
        return data==null?0:Integer.parseInt(data[0]);
    }
    static String label(int flags){
        return flags==3?"仅本机 · 禁止 AI":flags==1?"仅本机":flags==2?"禁止 AI":"";
    }
    int inherited(String[] row,String source){
        int mask=flags(source)|flags(row[7]);
        try(Cursor c=read("mobileOrigins",row[0])){while(c.moveToNext())mask|=c.getInt(0);}
        return mask;
    }
    void link(String id,String source){
        if(source.isEmpty())return;
        if(!source.matches("[0-9a-f]{32}")||flags(source)!=0||one(source)==null)throw new LifeAssistant.Changed();
        execute("mobileLink",source,id);
    }
    // Caller holds the same transaction as the save. Tightening propagates to existing
    // derivatives. Relaxing a source never publishes its children automatically.
    void protect(String[] row,String source,int chosen){
        if(!source.isEmpty())execute("mobileLink",source,row[0]);
        int mask=chosen|inherited(row,source);
        if(mask==0){execute("mobilePublic",row[0]);return;}
        ArrayDeque<String> pending=new ArrayDeque<>();
        Set<String> seen=new HashSet<>();
        pending.add(row[0]);
        while(!pending.isEmpty()){
            String id=pending.remove();
            if(!seen.add(id))continue;
            execute("mobilePrivate",id,""+(id.equals(row[0])?mask:mask|flags(id)));
            try(Cursor cur=read("mobileDerived",id)){
                while(cur.moveToNext())pending.add(cur.getString(0));
            }
        }
    }
    void recover(String ticket){
        atomic(()->{
            String[] a=record("mobileRecover",ticket);
            if(a==null)return;
            String old=a[0];a[0]=fresh(0,"","")[0];
            String[] parent=one(a[7]),meta=record("mobileRecoverDetail",ticket);
            if(meta==null)meta=record("androidDetail",old); // before ticket snapshots
            else if(meta[0]==null)meta=null;
            if(parent==null||!parent[1].equals(a[1].equals("3")?"5":"4")){
                a[7]="";if(a[1].equals("5"))a[1]="4";
            }
            execute("mobileCopyLinks",a[0],old);
            protect(a,meta==null?"":meta[0],flags(old));
            save(a);
            if(meta!=null)execute("androidDetailSave",a[0],meta[0],meta[1],meta[2],meta[3],meta[4]);
            execute("mobileRecoverFiles",a[0],old,ticket);
            execute("mobileTagsRestore",a[0],"bin:"+ticket);
            execute("mobileMoodRestore",a[0],"bin:"+ticket);
            execute("mobileReviewRestore",a[0],"bin:"+ticket);
            execute("mobileMemoryRestore",a[0],"bin:"+ticket);
            execute("mobileClassRestore",a[0],"bin:"+ticket);
            execute("mobileHabitRuleRestore",a[0],"bin:"+ticket);
            execute("mobileHabitSkipRestore",a[0],"bin:"+ticket);
            execute("mobileGoalRestore",a[0],"bin:"+ticket);
            if("3".equals(a[1]))TaskPlan.restore(this,ticket,a[0]);
            if("3".equals(a[1])||"6".equals(a[1]))execute("mobileSeriesRestore",a[0],"bin:"+ticket);
            execute("purge",ticket);
        });
    }
    void change(String key,String id){db.execSQL(sql.get(key),new String[]{id});}
    String[] record(String name,String... args){
        try(Cursor c=read(name,args)){return c.moveToFirst()?fields(c):null;}
    }
    void execute(String name,String... r){db.execSQL(sql.get(name),r);}
    void filePart(String id,int seq,byte[] data){db.execSQL(sql.get("mobileAddPart"),new Object[]{id,seq,data});}
    boolean hasNoteInfo(String id){return record("mobileHasNoteInfo",id)!=null;}
    boolean hasFiles(String id){return !"0".equals(record("mobileFileCount",id)[0]);}
    void insertOnly(String[] row){validate(row);execute("mobileInsertOnly",row);}
    void atomic(Runnable change){
        db.beginTransaction();
        try{change.run();db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    void save(String[] r){
        validate(r);execute("save",r);
    }
    static void validate(String[] r){
        if(r.length!=10)throw new IllegalArgumentException();
        for(String s:r)if(s.indexOf(0)>=0 || !StandardCharsets.UTF_8.newEncoder().canEncode(s))throw new IllegalArgumentException();
        if(r[2].length()>96 || r[3].length()>8192 || r[2].trim().isEmpty())throw new IllegalArgumentException();

    }
    // ED1 is a portable UTF-8 hex envelope. Never execute SQL from a backup.
    void backup(OutputStream out)throws IOException{backup(out,null);}
    private static String lockedLine(LifeWire wire,String file,int index,String text,boolean seal)throws IOException{
        if(wire==null)return text;
        try{return seal?wire.seal(index,"backup:"+file,text):wire.open(index,"backup:"+file,text);}
        catch(Exception e){throw new IOException();}
    }
    void backup(OutputStream out,LifeWire wire)throws IOException{
        BufferedWriter w=new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.US_ASCII));
        String file=UUID.randomUUID().toString().replace("-","");
        w.write(wire==null?"EchoDot-Life/1\n":"EchoDot-Locked/1 "+file+"\n");
        int n=0;
        try(Cursor c=read("backup")){
            while(c.moveToNext()){
                w.write(lockedLine(wire,file,n,String.join("\t",fields(c)),true));w.write('\n');n++;
            }
        }
        w.write(lockedLine(wire,file,n,"END "+n,true)+"\n");w.flush();
    }
    private static String line(Reader r)throws IOException{
        StringBuilder b=new StringBuilder();int ch;
        while((ch=r.read())!=-1){
            if(ch=='\n')return b.toString();
            if(ch>127 || b.length()>=131128)throw new IOException();
            if(ch!='\r')b.append((char)ch);
        }
        throw new EOFException();
    }
    void receive(String line)throws IOException{
        if(line.length()==64){
            String id=new String(LifeWire.unhex(line),StandardCharsets.US_ASCII);
            if(!id.matches("[0-9a-f]{32}"))throw new IOException();
            if(flags(id)==0&&record("mobileChildren",id)==null)execute("receiveDelete",id);
            return;
        }
        String[] a=unpack(line);validate(a);
        if(flags(a[0])!=0||flags(a[7])!=0||record("mobileBlockedParent",a[7])!=null)return;
        String[] old=one(a[0]);
        if(old!=null&&!a[1].equals(old[1])&&record("mobileChildren",a[0])!=null)return;
        if(old!=null&&("3".equals(old[1])||"6".equals(old[1]))&&!a[1].equals(old[1])&&TaskPlan.annotated(this,a[0]))
            execute("mobileKeepTask",a[0]);
        execute("receive",a);
    }
    static String[] unpack(String s)throws IOException{
        String[] parts=s.split("\\t",-1);
        if(parts.length!=10)throw new IOException();
        for(int i=0;i<parts.length;i++)parts[i]=StandardCharsets.UTF_8.newDecoder().decode(
            ByteBuffer.wrap(LifeWire.unhex(parts[i]))).toString();
        return parts;
    }
    static LifeStore stage(Context c,InputStream stream,LifeWire wire)throws IOException{
        LifeStore sandbox=new LifeStore(c,null,true);
        try{sandbox.restore(stream,wire);return sandbox;}
        catch(IOException|RuntimeException e){sandbox.close();throw e;}
    }
    String revision(){return record("mobileRevision")[0];}
    static final class Conflict extends IOException {}
    static final class Linked extends IOException {}
    static final class Stale extends IOException {}
    void checkRestore(LifeStore sandbox,String expected)throws IOException{
        if(!record("state")[0].isEmpty())throw new Linked();
        if(!expected.equals(revision()))throw new Stale();
        try(Cursor c=sandbox.read("mobileIncoming")){
            while(c.moveToNext())if(flags(c.getString(0))!=0)throw new Conflict();
        }
        try(Cursor c=read("mobilePrivateRows")){
            while(c.moveToNext()){
                String parent=c.getString(1);
                if(parent.isEmpty()||flags(parent)!=0)continue;
                String[] p=sandbox.one(parent);
                if(p==null||!p[1].equals(c.getInt(2)==3?"5":"4"))throw new Conflict();
            }
        }
        if(!expected.equals(revision()))throw new Stale();
    }
    void commitRestore(LifeStore sandbox,String expected)throws IOException{
        db.beginTransaction();
        try{
            checkRestore(sandbox,expected);
            replace(()->{
                int n=0;
                try(Cursor c=sandbox.read("mobileIncoming")){
                    while(c.moveToNext()){save(fields(c));n++;}
                }
                return n;
            });
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private interface Importer {int load()throws IOException;}
    void restore(InputStream stream)throws IOException{restore(stream,null);}
    void restore(InputStream stream,LifeWire wire)throws IOException{
        if(!record("state")[0].isEmpty())throw new IOException();
        BufferedReader r=new BufferedReader(new InputStreamReader(stream,StandardCharsets.US_ASCII));
        String header=line(r);
        if(wire==null?!header.equals("EchoDot-Life/1"):!header.matches("EchoDot-Locked/1 [a-f0-9]{32}"))throw new IOException();
        String file=wire==null?"":header.substring(header.lastIndexOf(' ')+1);
        replace(()->{
            int n=0;
            for(;;){
                String s=lockedLine(wire,file,n,line(r),false);
                if(n>0 && s.equals("END "+n) && r.read()==-1)break;
                String[] a=unpack(s);
                if(flags(a[0])!=0||flags(a[7])!=0)throw new IOException();
                save(a);n++;
            }
            return n;
        });
    }
    private void replace(Importer importer)throws IOException{
        db.beginTransaction();
        try{
            if(!record("state")[0].isEmpty())throw new Linked();
            execute("mute");
            execute("mobileCareForgetEvents");
            // Restoring an older or unrelated record with a reused ID must not attach a local file.
            db.execSQL("CREATE TEMP TABLE saved_owners AS SELECT id,kind,title,body FROM entries WHERE id IN (SELECT owner FROM mobile_assets WHERE linked=1)");
            db.execSQL("CREATE UNIQUE INDEX saved_owners_key ON saved_owners(id)");
            // Keep local-only task details with their original record if an ED1 restore changes the owner.
            db.execSQL("CREATE TEMP TABLE saved_tasks AS SELECT * FROM entries WHERE id IN ("+sql.get("mobilePlanVersion")+" UNION SELECT id FROM mobile_series UNION SELECT owner FROM mobile_tags UNION "+sql.get("mobileReviewVersion")+" UNION "+sql.get("mobileHabitVersion")+" UNION "+sql.get("mobileClassVersion")+")");
            // Preserve excluded rows in memory and check their parent links against the new hierarchy.
            db.execSQL("CREATE TEMP TABLE retained AS SELECT * FROM entries WHERE id IN (SELECT id FROM entry_privacy)");
            db.execSQL("CREATE TEMP TABLE retained_notices AS SELECT * FROM mobile_notices WHERE id IN (SELECT id FROM retained)");
            db.execSQL("CREATE TEMP TABLE retained_silent AS SELECT * FROM mobile_silent WHERE id IN (SELECT id FROM retained)");
            for(int i:new int[]{3,5,4,0,1,2,6})db.execSQL("DELETE FROM entries WHERE kind="+i);
            int n=importer.load();
            try(Cursor c=read("count")){if(n<1||!c.moveToFirst()||c.getInt(0)!=n)throw new IOException();}
            try(Cursor cur=db.rawQuery("SELECT * FROM retained ORDER BY CASE kind WHEN 4 THEN 0 WHEN 5 THEN 1 ELSE 2 END",null)){
                while(cur.moveToNext()){
                    String[] a=fields(cur);
                    if(!a[7].isEmpty()){
                        String[] parent=one(a[7]);
                        if(parent==null||!parent[1].equals(a[1].equals("3")?"5":"4"))throw new IOException();
                    }
                    save(a);
                }
            }
            db.execSQL("INSERT INTO mobile_notices SELECT * FROM retained_notices");
            db.execSQL("INSERT INTO mobile_silent SELECT * FROM retained_silent");
            db.execSQL("DROP TABLE retained_notices");
            db.execSQL("DROP TABLE retained_silent");
            db.execSQL("DROP TABLE retained");
            db.execSQL("INSERT INTO recycle(reason,id,kind,title,body,day,start,end,parent,done,alarm) SELECT 'task-details',t.* FROM saved_tasks t WHERE NOT EXISTS(SELECT 1 FROM entries e WHERE e.id=t.id AND e.kind=t.kind AND e.title=t.title AND (e.body=t.body OR (e.kind=2 AND e.day=t.day AND e.body IN ('#ED10:habit','#ED10:archive') AND t.body IN ('#ED10:habit','#ED10:archive'))))");
            db.execSQL("DROP TABLE saved_tasks");
            execute("mobileDetachMissing");
            db.execSQL("DROP TABLE saved_owners");
            execute("mobileForgetImport");
            execute("unmute");
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
}
