package me.echodot.presence;

import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Copies only. No provider URIs, original paths or secrets are stored or sent to the model. */
final class RecordFiles {
    static final int MIB=1024*1024,MAX_FILE=8*MIB,MAX_COUNT=16;
    static final int NONE=0,IMAGES=1,ALL=2;
    static final String[] MODES={"仅文字","文字和图片","文字和全部附件"};
    static final class Problem extends IOException {Problem(String text){super(text);}}
    static final class Changed extends IllegalStateException {}
    static String uid(){return UUID.randomUUID().toString().replace("-","");}
    static MessageDigest digest(){
        try{return MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new IllegalStateException(e);}
    }
    static String size(long n){
        if(n<MIB)return n<1024?n+" B":((n+1023)/1024)+" KB";
        return String.format(Locale.ROOT,"%.1f MB",n/(double)MIB);
    }
    static String safeName(String raw){
        if(raw==null)return "附件";
        String s=raw.replaceAll("[\\p{Cntrl}\\p{Cf}\\\\/:*?\"<>|]","_").trim();
        if(s.isEmpty()||s.equals(".")||s.equals(".."))return "附件";
        if(s.codePointCount(0,s.length())>120)s=s.substring(0,s.offsetByCodePoints(0,120));
        return s;
    }
    static void checkUri(Uri uri)throws Problem{
        if(uri==null||!"content".equals(uri.getScheme()))throw new Problem("请通过系统文件选择器选取本机文件");
    }
    interface Writer {void write(OutputStream stream)throws IOException;}
    private static long providerSize(ContentResolver cr,Uri uri){
        try(Cursor cursor=cr.query(uri,new String[]{OpenableColumns.SIZE},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()&&!cursor.isNull(0))return cursor.getLong(0);
        }catch(RuntimeException ignored){}
        return -1;
    }
    // Only accepts a newly created, verifiably empty document. Never delete a provider URI.
    static void writeCreated(ContentResolver cr,Uri uri,Writer writer)throws IOException{
        checkUri(uri);
        if(providerSize(cr,uri)!=0)throw new Problem("请在本机新建一个空文件。所选文件已有内容或无法确认大小，未写入。");
        boolean opened=false;
        try(OutputStream out=cr.openOutputStream(uri,"wt")){
            if(out==null)throw new IOException();
            opened=true;writer.write(out);
        }catch(IOException|RuntimeException error){
            if(!opened)throw error;
            // A provider can leave a partial document on close. Truncate only our own new output.
            try(OutputStream discard=cr.openOutputStream(uri,"wt")){
                if(discard!=null)discard.flush();
            }catch(IOException|RuntimeException ignored){}
            if(providerSize(cr,uri)==0)throw new Problem("导出中断，已清空本次写入的内容。请重新预览并另存。");
            throw new Problem("导出中断，保存位置可能有不完整的明文文件。请检查并移除该文件，再重新导出。");
        }
    }
    static String title(ContentResolver cr,Uri uri){
        try(Cursor c=cr.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())return safeName(c.getString(0));
        }catch(RuntimeException ignored){}
        return "附件";
    }
    // Only app-generated files in this directory can be removed by cache cleanup.
    private static File cache(Context app){return new File(app.getCacheDir(),"record-stage");}
    private static final Set<File> busy=new HashSet<>();
    private static synchronized File temporary(Context app)throws IOException{
        File dir=cache(app);
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File f=File.createTempFile("copy-",".bin",dir);
        busy.add(f);return f;
    }
    private static synchronized void release(File file){
        if(file!=null){busy.remove(file);file.delete();}
    }
    static synchronized long cacheSize(Context app,boolean remove){
        File[] list=cache(app).listFiles();
        long n=0;
        if(list!=null)for(File f:list){
            if(!f.getName().matches("copy-[0-9-]+\\.bin")||busy.contains(f)||!f.isFile())continue;
            if(!remove||!f.delete())n+=f.length();
        }
        return n;
    }
    static final class Item implements AutoCloseable {
        final String id,name,mime,sha,owner;
        final int bytes;
        final boolean linked;
        private final File staged;
        Item(String[] a){
            id=a[0];name=a[1];mime=a[2];bytes=Integer.parseInt(a[3]);sha=a[4];owner=a[5];linked="1".equals(a[6]);staged=null;
        }
        Item(String name,String mime,int bytes,String sha,File file){
            id=uid();this.name=name;this.mime=mime;this.bytes=bytes;this.sha=sha;owner="";linked=false;staged=file;
        }
        public void close(){release(staged);}
        boolean image(){return mime.startsWith("image/");}
        boolean in(int mode){return mode==ALL||mode==IMAGES&&image();}
        String key(){return sha+" "+name;}
        void insert(LifeStore db,String destination){
            if(staged==null||!staged.isFile()||db.record("mobilePlainEntry",destination)==null)throw new Changed();
            db.execute("mobileAddFile",id,destination,name,mime,""+bytes,sha);
            try(InputStream in=new BufferedInputStream(new FileInputStream(staged))){
                byte[] buf=new byte[65536];int n,part=0,total=0;
                MessageDigest md=digest();
                while((n=in.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted()||(total+=n)>bytes)throw new Changed();
                    md.update(buf,0,n);
                    db.filePart(id,part++,n==buf.length?buf:Arrays.copyOf(buf,n));
                }
                if(total!=bytes||!sha.equals(LifeWire.hex(md.digest())))throw new Changed();
            }catch(IOException e){throw new Changed();}
        }
        void copy(LifeStore db,OutputStream out)throws IOException{
            MessageDigest md=digest();int total=0;
            try(Cursor c=db.read("mobileFileParts",id)){
                while(c.moveToNext()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    byte[] part=c.getBlob(0);
                    if((total+=part.length)>bytes)throw new Changed();
                    md.update(part);out.write(part);
                }
            }
            if(total!=bytes||!sha.equals(LifeWire.hex(md.digest())))throw new Changed();
        }
        Bitmap thumbnail(LifeStore db)throws IOException{
            if(!image())return null;
            ByteArrayOutputStream out=new ByteArrayOutputStream(bytes);
            if(staged==null)copy(db,out);
            else try(InputStream in=new FileInputStream(staged)){
                byte[] block=new byte[32768];int n;
                while((n=in.read(block))!=-1){
                    if(out.size()+n>bytes)throw new Changed();
                    out.write(block,0,n);
                }
                if(out.size()!=bytes)throw new Changed();
            }
            byte[] body=out.toByteArray();
            BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(body,0,body.length,options);
            int longest=Math.max(options.outWidth,options.outHeight);
            options.inSampleSize=1;
            while(longest/options.inSampleSize>1400)options.inSampleSize*=2;
            options.inJustDecodeBounds=false;
            return BitmapFactory.decodeByteArray(body,0,body.length,options);
        }
    }
    static Item stage(Context app,InputStream in,String name,int max)throws IOException{
        File tmp=temporary(app);boolean ok=false;
        try{
            MessageDigest md=digest();int total=0;
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){
                byte[] buf=new byte[65536];int n;
                while((n=in.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if((total+=n)>Math.min(MAX_FILE,max))throw new Problem("文件超出限制。每个附件最多 8 MB，单次传输合计最多 48 MB。");
                    md.update(buf,0,n);out.write(buf,0,n);
                }
            }
            if(total==0)throw new Problem("所选附件为空，请重新选择");
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(tmp.getPath(),bounds);
            String mime="application/octet-stream";
            if(bounds.outMimeType!=null&&bounds.outMimeType.matches("image/(jpeg|png|webp|gif|heif|avif)")&&
                    bounds.outWidth>0&&bounds.outHeight>0&&bounds.outWidth<=32768&&bounds.outHeight<=32768)mime=bounds.outMimeType;
            Item item=new Item(safeName(name),mime,total,LifeWire.hex(md.digest()),tmp);
            ok=true;return item;
        }finally{if(!ok)release(tmp);}
    }
    static List<Item> list(LifeStore db,String id,int mode){
        List<Item> result=new ArrayList<>();
        if(mode!=NONE)try(Cursor c=db.read("mobileFiles",id)){
            while(c.moveToNext()){
                Item item=new Item(LifeStore.fields(c));
                if(item.in(mode))result.add(item);
            }
        }
        return result;
    }
    static void requireRoom(LifeStore db,String owner){
        if(db.record("mobilePlainEntry",owner)==null||Integer.parseInt(db.record("mobileFileCount",owner)[0])>=MAX_COUNT)
            throw new Changed();
    }
    static void reattach(LifeStore db,Item item,String owner){
        db.atomic(()->{
            String[] latest=db.record("mobileFile",item.id);
            if(latest==null||!item.owner.equals(latest[5])||"1".equals(latest[6]))throw new Changed();
            requireRoom(db,owner);
            // A detached copy cannot relax the old record's restrictions.
            if((db.flags(item.owner)&~db.flags(owner))!=0)throw new Changed();
            if(!item.owner.equals(owner)){
                if(db.record("mobileFileCycle",owner,item.owner)!=null)throw new Changed();
                db.execute("mobileLink",item.owner,owner);
            }
            db.execute("mobileReattach",owner,item.id);
        });
    }
}
