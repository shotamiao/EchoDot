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
    void save(String[] r){
        if(r.length!=10)throw new IllegalArgumentException();
        for(String s:r)if(s.indexOf(0)>=0 || !StandardCharsets.UTF_8.newEncoder().canEncode(s))throw new IllegalArgumentException();
        if(r[2].length()>96 || r[3].length()>8192 || r[2].trim().isEmpty())throw new IllegalArgumentException();
        db.execSQL(sql.get("save"),r);
    }
    // ED1 is a portable UTF-8 hex envelope. Never execute SQL from a backup.
    void backup(OutputStream out)throws IOException{
        BufferedWriter w=new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.US_ASCII));
        w.write("EchoDot-Life/1\n");
        int n=0;
        try(Cursor c=read("backup")){
            while(c.moveToNext()){
                w.write(String.join("\t",fields(c)));w.write('\n');n++;
            }
        }
        w.write("END "+n+"\n");w.flush();
    }
    private static String line(Reader r)throws IOException{
        StringBuilder b=new StringBuilder();int ch;
        while((ch=r.read())!=-1){
            if(ch=='\n')return b.toString();
            if(ch>127 || b.length()>=65536)throw new IOException();
            if(ch!='\r')b.append((char)ch);
        }
        throw new EOFException();
    }
    void restore(InputStream stream)throws IOException{
        BufferedReader r=new BufferedReader(new InputStreamReader(stream,StandardCharsets.US_ASCII));
        if(!line(r).equals("EchoDot-Life/1"))throw new IOException();
        db.beginTransaction();
        try{
            for(int i:new int[]{3,5,4,0,1,2,6})db.execSQL("DELETE FROM entries WHERE kind="+i);
            int n=0;
            for(;;){
                String s=line(r);
                if(n>0 && s.equals("END "+n) && r.read()==-1)break;
                String[] parts=s.split("\t",-1);
                if(parts.length!=10)throw new IOException();
                for(int j=0;j<10;j++){
                    String h=parts[j];if(h.length()%2!=0)throw new IOException();
                    byte[] b=new byte[h.length()/2];
                    for(int i=0;i<b.length;i++){
                        int a=Character.digit(h.charAt(i*2),16),d=Character.digit(h.charAt(i*2+1),16);
                        if(a<0 || d<0)throw new IOException();
                        b[i]=(byte)(a*16+d);
                    }
                    parts[j]=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();
                }
                save(parts);n++;
            }
            try(Cursor c=read("count")){if(!c.moveToFirst() || c.getInt(0)!=n)throw new IOException();}
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
}
