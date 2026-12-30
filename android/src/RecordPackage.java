package me.echodot.presence;

import android.content.Context;
import android.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** A public, versioned format, deliberately unrelated to the ED1 backup and sync payloads. */
final class RecordPackage {
    private static final String FORMAT="EchoDot-Records/1",MANIFEST="records.json";
    private static final String[] FIELDS={"ref","kind","title","body","date","start","end","parent","done","due","pinned","mood"};
    private static RecordFiles.Problem invalid(){return new RecordFiles.Problem("文件格式不正确或附件不完整。请选择回响导出的普通记录 JSON 或 ZIP。");}
    private static final class Part {
        final String name,sha;final int size;
        final List<RecordFiles.Item> target;
        Part(String name,String sha,int size,List<RecordFiles.Item> target){
            this.name=name;this.sha=sha;this.size=size;this.target=target;
        }
    }
    static final class Export {
        private final RecordExchange.Batch batch;
        private final byte[] json;
        private final Map<String,RecordFiles.Item> payload=new LinkedHashMap<>();
        boolean zip(){return !payload.isEmpty();}
        Export(LifeStore db,RecordExchange.Batch batch)throws IOException{
            this.batch=batch;batch.requireCurrent(db);
            RecordExchange.Count count=new RecordExchange.Count(batch);
            if(batch.incoming||count.selected==0||!count.fits())throw invalid();
            List<RecordExchange.Entry> chosen=batch.selected();
            Map<String,String> refs=new HashMap<>();
            for(RecordExchange.Entry e:chosen)refs.put(e.ref,"r"+(refs.size()+1));
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(JsonWriter writer=new JsonWriter(new OutputStreamWriter(out,StandardCharsets.UTF_8))){
                writer.setIndent("  ");
                writer.beginObject().name("format").value(FORMAT).name("records").beginArray();
                for(RecordExchange.Entry e:chosen){
                    String[] r=e.row;
                    if(db.record("mobileAllowedEntry",r[0])==null)throw new RecordFiles.Changed();
                    String[] values={refs.get(e.ref),RecordExchange.KINDS[e.kind()],r[2],r[3],r[4],r[5],r[6],
                        e.parent==null?"":refs.get(e.parent.ref),r[8],e.meta[0],e.meta[1],e.meta[2]};
                    writer.beginObject();
                    for(int i=0;i<FIELDS.length;i++){
                        if(values[i]==null)throw invalid();
                        writer.name(FIELDS[i]).value(values[i]);
                    }
                    writer.name("files").beginArray();
                    for(RecordFiles.Item item:e.files){
                        String key="files/"+(payload.size()+1);
                        payload.put(key,item);
                        writer.beginObject().name("key").value(key).name("name").value(item.name)
                            .name("bytes").value(item.bytes).name("sha256").value(item.sha).endObject();
                    }
                    writer.endArray().endObject();writer.flush();
                    if(out.size()>RecordExchange.MAX_TEXT-20)throw new RecordFiles.Problem("文字超过 8 MB，请减少选择的条目");
                }
                writer.endArray().endObject();
            }
            json=out.toByteArray();
            batch.requireCurrent(db);
        }
        void write(LifeStore db,OutputStream out)throws IOException{
            batch.requireCurrent(db);
            if(!zip()){out.write(json);out.flush();return;}
            try(ZipOutputStream archive=new ZipOutputStream(new BufferedOutputStream(out))){
                archive.putNextEntry(new ZipEntry(MANIFEST));archive.write(json);archive.closeEntry();
                for(Map.Entry<String,RecordFiles.Item> part:payload.entrySet()){
                    RecordFiles.Item item=part.getValue();
                    if(db.record("mobileAllowedEntry",item.owner)==null)throw new RecordFiles.Changed();
                    archive.putNextEntry(new ZipEntry(part.getKey()));item.copy(db,archive);archive.closeEntry();
                }
            }
        }
    }
    static RecordExchange.Book read(Context app,InputStream stream)throws IOException{
        if(stream==null)throw invalid();
        BufferedInputStream src=new BufferedInputStream(stream);
        src.mark(4);int first=src.read(),second=src.read();src.reset();
        RecordExchange.Book book=new RecordExchange.Book();
        Map<String,Part> pending=new LinkedHashMap<>();
        boolean complete=false;
        try{
            if(first=='P'&&second=='K'){
                try(ZipInputStream archive=new ZipInputStream(src)){
                    ZipEntry header=archive.getNextEntry();
                    if(header==null||!MANIFEST.equals(header.getName()))throw invalid();
                    manifest(archive,book,pending);
                    ZipEntry part;int bytes=0;
                    while((part=archive.getNextEntry())!=null){
                        // Never use a ZIP path as a destination. Stage each verified payload once.
                        Part spec=pending.remove(part.getName());
                        if(spec==null||part.isDirectory())throw invalid();
                        RecordFiles.Item item=RecordFiles.stage(app,archive,spec.name,RecordExchange.MAX_BYTES-bytes);
                        if(item.bytes!=spec.size||!item.sha.equals(spec.sha)){item.close();throw invalid();}
                        bytes+=item.bytes;
                        if(spec.target==null)item.close();else spec.target.add(item);
                    }
                }
            }else manifest(src,book,pending);
            if(!pending.isEmpty()||book.rows.isEmpty()&&book.invalid==0)throw invalid();
            complete=true;return book;
        }catch(IllegalArgumentException|IllegalStateException|ZipException|MalformedJsonException e){
            throw invalid();
        }finally{if(!complete)book.close();}
    }
    private static void manifest(InputStream src,RecordExchange.Book book,Map<String,Part> pending)throws IOException{
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        byte[] chunk=new byte[16384];int n;
        while((n=src.read(chunk))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(raw.size()+n>RecordExchange.MAX_TEXT)throw new RecordFiles.Problem("记录清单超过 8 MB，请拆成较小的文件");
            raw.write(chunk,0,n);
        }
        Set<String> refs=new HashSet<>(),fields=new HashSet<>();
        try(JsonReader in=new JsonReader(new InputStreamReader(new ByteArrayInputStream(raw.toByteArray()),StandardCharsets.UTF_8.newDecoder()))){
            in.setLenient(false);in.beginObject();
            while(in.hasNext()){
                String field=in.nextName();
                if(!fields.add(field))throw invalid();
                if(field.equals("format")){
                    if(!FORMAT.equals(string(in)))throw invalid();
                }else if(field.equals("records")){
                    in.beginArray();
                    while(in.hasNext()){
                        if(book.rows.size()+book.invalid>=RecordExchange.MAX_ROWS)throw new RecordFiles.Problem("单个文件最多 2000 条记录");
                        entry(in,book,refs,pending);
                    }
                    in.endArray();
                }else throw invalid();
            }
            in.endObject();
            if(fields.size()!=2||in.peek()!=JsonToken.END_DOCUMENT)throw invalid();
        }
    }
    private static String string(JsonReader in)throws IOException{
        if(in.peek()!=JsonToken.STRING)throw invalid();
        return in.nextString();
    }
    private static void entry(JsonReader in,RecordExchange.Book book,Set<String> refs,Map<String,Part> pending)throws IOException{
        Map<String,String> values=new HashMap<>();
        List<String> keys=new ArrayList<>();
        List<RecordFiles.Item> items=new ArrayList<>();
        in.beginObject();
        while(in.hasNext()){
            String field=in.nextName();
            if(values.containsKey(field))throw invalid();
            if("files".equals(field)){
                values.put(field,"");in.beginArray();
                while(in.hasNext()){
                    if(keys.size()>=RecordFiles.MAX_COUNT||pending.size()>=RecordExchange.MAX_FILES)
                        throw new RecordFiles.Problem("每条记录最多 16 个附件，单次最多 256 个");
                    String key=null,name=null,sha=null;int bytes=0;
                    Set<String> seen=new HashSet<>();
                    in.beginObject();
                    while(in.hasNext()){
                        String k=in.nextName();if(!seen.add(k))throw invalid();
                        switch(k){
                            case "key":key=string(in);break;
                            case "name":name=string(in);break;
                            case "sha256":sha=string(in);break;
                            case "bytes":if(in.peek()!=JsonToken.NUMBER)throw invalid();bytes=in.nextInt();break;
                            default:throw invalid();
                        }
                    }
                    in.endObject();
                    if(key==null||!key.matches("files/[1-9][0-9]{0,2}")||name==null||!RecordFiles.safeName(name).equals(name)||
                        sha==null||!sha.matches("[0-9a-f]{64}")||bytes<=0||bytes>RecordFiles.MAX_FILE||pending.containsKey(key))
                        throw invalid();
                    pending.put(key,new Part(name,sha,bytes,items));keys.add(key);
                }
                in.endArray();
            }else if(Arrays.asList(FIELDS).contains(field))values.put(field,string(in));
            else throw invalid();
        }
        in.endObject();
        String ref=values.getOrDefault("ref","");
        if(!refs.add(ref))throw invalid();
        int kind=Arrays.asList(RecordExchange.KINDS).indexOf(values.get("kind"));
        String[] row=LifeStore.fresh(kind,values.getOrDefault("date",""),values.getOrDefault("parent",""));
        row[2]=values.getOrDefault("title","");row[3]=values.getOrDefault("body","");
        row[5]=values.getOrDefault("start","");row[6]=values.getOrDefault("end","");row[8]=values.getOrDefault("done","0");
        String[] meta={values.getOrDefault("due",""),values.getOrDefault("pinned","0"),values.getOrDefault("mood","")};
        RecordExchange.Entry e=new RecordExchange.Entry(ref,row,meta,items);
        if(RecordExchange.valid(e))book.rows.add(e);
        else{
            book.invalid++;
            for(String key:keys){
                Part p=pending.get(key);pending.put(key,new Part(p.name,p.sha,p.size,null));
            }
        }
    }
}
