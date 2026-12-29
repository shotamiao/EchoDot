package me.echodot.presence;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.security.Key;
import java.util.Arrays;
import java.util.Iterator;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Private to the bundled journal. Never travels through LifeStore, exports or sync. */
final class ChatVault {
    private static final String ALIAS="EchoDot.Companion.Local.1";
    private final File file;
    private SQLiteDatabase db;
    private Key key;
    private boolean closed;
    ChatVault(Context context){
        file=new File(context.getNoBackupFilesDir(),"companion-v1.db");
    }
    private void open() throws Exception {
        if(closed)throw new IllegalStateException();
        if(db==null){
            SQLiteDatabase opened=SQLiteDatabase.openOrCreateDatabase(file,null);
            try{
                // secure_delete returns a result row, even when setting the value.
                try(Cursor c=opened.rawQuery("PRAGMA secure_delete=ON",null)){
                    if(!c.moveToFirst()||c.getInt(0)==0)throw new IllegalStateException();
                }
                opened.execSQL("CREATE TABLE IF NOT EXISTS docs(k TEXT PRIMARY KEY,revision INTEGER NOT NULL,body BLOB NOT NULL)");
                db=opened;
            }catch(RuntimeException e){opened.close();throw e;}
        }
        if(key==null)key=JournalActivity.wrapper(ALIAS,revision()==0);
    }
    private long revision(){
        try(Cursor c=db.rawQuery("SELECT revision FROM docs WHERE k='root'",null)){
            return c.moveToFirst()?c.getLong(0):0;
        }
    }
    private static byte[] binding(String id){
        if(!id.matches("root|[dt]:[0-9a-f]{32}:[0-9a-f]{32}(:[0-9a-f]{32})?"))throw new IllegalArgumentException();
        return (ALIAS+":"+id).getBytes(UTF_8);
    }
    // Role memories share the encrypted index with the chat list. Never expose the
    // arrays to a locked view, or replace them with empty lists when saving a draft.
    synchronized String visible(String id,boolean memory){
        String raw=read(id);
        if(memory||!"root".equals(id)||raw==null||raw.isEmpty())return raw;
        try{
            JSONObject root=new JSONObject(raw);
            org.json.JSONArray roles=root.getJSONArray("roles");
            for(int i=0;i<roles.length();i++)roles.getJSONObject(i).remove("memories");
            return root.toString();
        }catch(Exception invalid){return null;}
    }
    synchronized boolean saveVisible(String expected,String raw,boolean memory){
        try{
            if(raw==null||raw.length()>8000000)return false;
            JSONObject changes=new JSONObject(raw);
            org.json.JSONArray next=changes.getJSONObject("root").getJSONArray("roles");
            boolean merge=!memory;
            for(int i=0;i<next.length();i++)merge|=!next.getJSONObject(i).has("memories");
            if(!merge)return write(expected,raw);
            String original=read("root");
            if(original==null)return false;
            java.util.Map<String,org.json.JSONArray> prior=new java.util.HashMap<>();
            if(!original.isEmpty()){
                org.json.JSONArray before=new JSONObject(original).getJSONArray("roles");
                for(int i=0;i<before.length();i++){
                    JSONObject role=before.getJSONObject(i);
                    prior.put(role.getString("id"),role.getJSONArray("memories"));
                }
            }
            for(int i=0;i<next.length();i++){
                JSONObject role=next.getJSONObject(i);
                org.json.JSONArray saved=prior.remove(role.getString("id"));
                if(!memory||!role.has("memories"))
                    role.put("memories",saved==null?new org.json.JSONArray():saved);
            }
            if(!memory&&!prior.isEmpty())return false;
            return write(expected,changes.toString());
        }catch(Exception invalid){return false;}
    }
    synchronized String read(String id){
        try{
            open();
            byte[] aad=binding(id);
            try(Cursor c=db.rawQuery("SELECT body FROM docs WHERE k=?",new String[]{id})){
                if(!c.moveToFirst())return "";
                byte[] data=c.getBlob(0);
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,data,0,12));
                cipher.updateAAD(aad);
                return new String(cipher.doFinal(data,12,data.length-12),UTF_8);
            }
        }catch(Exception e){return null;}
    }
    // An old WebView cannot replace a newer activity's changes.
    synchronized boolean write(String expected,String raw){
        try{
            if(raw==null||raw.length()>8000000)return false;
            long before=Long.parseLong(expected);
            JSONObject changes=new JSONObject(raw);
            if(changes.getJSONObject("root").getLong("revision")!=before+1)return false;
            open();
            db.beginTransaction();
            try{
                if(revision()!=before)return false;
                for(Iterator<String> it=changes.keys();it.hasNext();){
                    String id=it.next();
                    byte[] aad=binding(id);
                    if(changes.isNull(id)){
                        db.delete("docs","k=?",new String[]{id});
                        continue;
                    }
                    byte[] plain=changes.getJSONObject(id).toString().getBytes(UTF_8);
                    if(plain.length>1000000)throw new IllegalArgumentException();
                    Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.ENCRYPT_MODE,key);
                    cipher.updateAAD(aad);
                    byte[] iv=cipher.getIV(),body=cipher.doFinal(plain);
                    if(iv.length!=12)throw new IllegalStateException();
                    byte[] data=Arrays.copyOf(iv,iv.length+body.length);
                    System.arraycopy(body,0,data,iv.length,body.length);
                    ContentValues row=new ContentValues();
                    row.put("k",id);row.put("revision",before+1);row.put("body",data);
                    if(db.replaceOrThrow("docs",null,row)<0)throw new IllegalStateException();
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            return true;
        }catch(Exception e){return false;}
    }
    synchronized void close(){
        closed=true;key=null;
        if(db!=null)db.close();
    }
}
