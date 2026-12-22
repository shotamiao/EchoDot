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
    LifeStore(Context c,String source){
        try(BufferedReader in=new BufferedReader(source==null?
            new InputStreamReader(c.getResources().openRawResource(R.raw.life),StandardCharsets.UTF_8):new StringReader(source))){
            String s;
            while((s=in.readLine())!=null)if(s.startsWith("/*")){
                int i=s.indexOf("*/");sql.put(s.substring(2,i),s.substring(i+2));
            }
        }catch(IOException e){throw new IllegalStateException();}
        // Do not silently delete the user's diary on a corruption error.
        db=SQLiteDatabase.openDatabase(file(c).getPath(),null,SQLiteDatabase.CREATE_IF_NECESSARY|SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            damaged->{throw new IllegalStateException("Cannot read local store");});
        try {
            db.execSQL("PRAGMA temp_store=MEMORY");
            try(Cursor cur=db.rawQuery("PRAGMA secure_delete=ON",null)){cur.moveToFirst();}
            for(String k:sql.keySet())if(k.startsWith("init"))db.execSQL(sql.get(k));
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
    String next(){try(Cursor c=read("next")){return c.moveToFirst()?c.getString(0):null;}}
    void change(String key,String id){db.execSQL(sql.get(key),new String[]{id});}
    String[] record(String name,String... args){
        try(Cursor c=read(name,args)){return c.moveToFirst()?fields(c):null;}
    }
    void execute(String name,String... r){db.execSQL(sql.get(name),r);}
    void atomic(Runnable change){
        db.beginTransaction();
        try{change.run();db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    void save(String[] r){
        validate(r);execute("save",r);
    }
    private void validate(String[] r){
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
            execute("receiveDelete",id);return;
        }
        String[] a=unpack(line);validate(a);execute("receive",a);
    }
    static String[] unpack(String s)throws IOException{
        String[] parts=s.split("\\t",-1);
        if(parts.length!=10)throw new IOException();
        for(int i=0;i<parts.length;i++)parts[i]=StandardCharsets.UTF_8.newDecoder().decode(
            ByteBuffer.wrap(LifeWire.unhex(parts[i]))).toString();
        return parts;
    }
    void restore(InputStream stream)throws IOException{restore(stream,null);}
    void restore(InputStream stream,LifeWire wire)throws IOException{
        if(!record("state")[0].isEmpty())throw new IOException();
        BufferedReader r=new BufferedReader(new InputStreamReader(stream,StandardCharsets.US_ASCII));
        String header=line(r);
        if(wire==null?!header.equals("EchoDot-Life/1"):!header.matches("EchoDot-Locked/1 [a-f0-9]{32}"))throw new IOException();
        String file=wire==null?"":header.substring(header.lastIndexOf(' ')+1);
        db.beginTransaction();
        try{
            execute("mute");
            for(int i:new int[]{3,5,4,0,1,2,6})db.execSQL("DELETE FROM entries WHERE kind="+i);
            int n=0;
            for(;;){
                String s=lockedLine(wire,file,n,line(r),false);
                if(n>0 && s.equals("END "+n) && r.read()==-1)break;
                save(unpack(s));n++;
            }
            try(Cursor c=read("count")){if(!c.moveToFirst() || c.getInt(0)!=n)throw new IOException();}
            execute("unmute");
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
}
