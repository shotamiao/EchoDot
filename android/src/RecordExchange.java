package me.echodot.presence;

import android.database.Cursor;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** An additive transfer. All incoming IDs are file-local references, never database keys. */
final class RecordExchange {
    static final int MAX_ROWS=2000, MAX_FILES=256, MAX_BYTES=48*RecordFiles.MIB, MAX_TEXT=8*RecordFiles.MIB;
    static final String[] KINDS={"inbox","diary","memo","task","goal","milestone","event"};
    static final class Scope {
        final boolean[] types={true,true,true,true,true,true,true};
        String from="",to="";
        boolean undated=true;
        int files=RecordFiles.NONE;
        boolean includes(int kind,String day){
            if(!types[kind])return false;
            if(day.isEmpty())return undated;
            return (from.isEmpty()||from.compareTo(day)<=0)&&(to.isEmpty()||to.compareTo(day)>=0);
        }
    }
    static final class Entry {
        final String[] row;
        final String ref;
        final String[] meta;
        final List<RecordFiles.Item> files;
        Entry parent,alias;
        String local="",blocked="",comparison="";
        boolean conflict,duplicate,checked;
        int omitted;
        Entry(String ref,String[] row,String[] meta,List<RecordFiles.Item> files){
            this.ref=ref;this.row=row;this.meta=meta;this.files=files;
        }
        int kind(){return Integer.parseInt(row[1]);}
        int rank(){return kind()==4?0:kind()==5?1:2;}
        String destination(){return alias!=null?alias.destination():local.isEmpty()?row[0]:local;}
        String parentId(){return parent==null?"":parent.destination();}
        boolean available(){
            if(!blocked.isEmpty())return false;
            if(!local.isEmpty())return true;
            if(alias!=null)return alias.available();
            return selected();
        }
        boolean depends(){return parent!=null&&!parent.available();}
        boolean selectable(){return blocked.isEmpty()&&local.isEmpty()&&alias==null;}
        boolean selected(){return selectable()&&checked&&!depends();}
        long bytes(){long sum=0;for(RecordFiles.Item f:files)sum+=f.bytes;return sum;}
        String reason(boolean incoming){
            if(!blocked.isEmpty())return blocked;
            if(depends())return "上级未选";
            if(duplicate)return incoming?"重复，跳过":"内容相同";
            if(conflict)return incoming?(checked?"保留两份":"同名，待选择"):"同名不同内容";
            if(!checked)return "未选择";
            return incoming?"新增":"已选择";
        }
    }
    static final class Book implements AutoCloseable {
        final List<Entry> rows=new ArrayList<>();
        int invalid;
        public void close(){for(Entry e:rows)for(RecordFiles.Item f:e.files)f.close();rows.clear();}
    }
    static final class Count {
        int selected,duplicates,conflicts,skipped,files,omitted;
        long bytes;
        Count(Batch batch){
            skipped=batch.hidden+batch.invalid+batch.filtered;
            for(Entry e:batch.rows){
                if(e.conflict)conflicts++;
                if(e.duplicate)duplicates++;
                if(e.selected()){selected++;files+=e.files.size();bytes+=e.bytes();omitted+=e.omitted;}
                else skipped++;
            }
        }
        boolean fits(){return bytes<=MAX_BYTES&&files<=MAX_FILES;}
    }
    static final class Batch {
        final boolean incoming;
        final String revision;
        final int mode;
        final List<Entry> rows=new ArrayList<>();
        int hidden,invalid,filtered;
        Batch(boolean incoming,String revision,int mode){
            this.incoming=incoming;this.revision=revision;this.mode=mode;
        }
        List<Entry> selected(){
            List<Entry> out=new ArrayList<>();
            for(Entry e:rows)if(e.selected())out.add(e);
            return out;
        }
        void requireCurrent(LifeStore db){
            if(!revision.equals(db.revision()))throw new RecordFiles.Changed();
        }
        void add(LifeStore db,boolean onlyHere){
            Count count=new Count(this);
            if(!incoming||count.selected==0||!count.fits())throw new RecordFiles.Changed();
            String stamp=LocalDateTime.now().format(LifeReminder.FORMAT);
            db.atomic(()->{
                requireCurrent(db);
                db.execute("mobileForgetImport");
                for(Entry e:rows)if(e.selected()){
                    if(Thread.currentThread().isInterrupted())throw new RecordFiles.Changed();
                    String[] a=e.row.clone();a[7]=e.parentId();
                    if(db.one(a[0])!=null||db.flags(a[0])!=0)throw new RecordFiles.Changed();
                    db.protect(a,"",onlyHere?1:0);
                    db.insertOnly(a);
                    db.execute("androidDetailSave",a[0],"","0",e.meta[0],e.meta[1],e.meta[2]);
                    for(RecordFiles.Item f:e.files)f.insert(db,a[0]);
                    db.execute("mobileRememberImport",a[0],signature(db,a[0]),stamp);
                }
            });
        }
    }
    static final class UndoChanged extends IllegalStateException {}
    private static String signature(LifeStore db,String id){
        String[] a=db.one(id),details=db.record("androidDetail",id);
        if(a==null||details==null)throw new UndoChanged();
        StringBuilder b=new StringBuilder(String.join("\0",a)).append('\0').append(String.join("\0",details))
            .append('\0').append(db.flags(id));
        for(RecordFiles.Item f:RecordFiles.list(db,id,RecordFiles.ALL))b.append('\0').append(f.id).append(f.sha);
        return LifeWire.hex(RecordFiles.digest().digest(b.toString().getBytes(StandardCharsets.UTF_8)));
    }
    static void undo(LifeStore db,String expected,String focused){
        db.atomic(()->{
            if(!db.revision().equals(expected))throw new RecordFiles.Changed();
            List<String> ids=new ArrayList<>();
            try(Cursor c=db.read("mobileImported")){
                while(c.moveToNext()){
                    String id=c.getString(0);
                    if(id.equals(focused)||db.hasNoteInfo(id)||TaskPlan.annotated(db,id)||db.record("mobileNewDescendants",id)!=null||
                        !signature(db,id).equals(c.getString(1)))throw new UndoChanged();
                    ids.add(id);
                }
            }
            if(ids.isEmpty())throw new UndoChanged();
            for(String id:ids)db.execute("delete",id);
            db.execute("mobileForgetImport");
        });
    }
    private static String[] metadata(LifeStore db,String id,int kind){
        String[] d=db.record("androidDetail",id);
        return d==null?new String[]{"","0",""}:new String[]{kind==3?d[2]:"",kind<3?d[3]:"0",kind<3?d[4]:""};
    }
    private static Entry local(LifeStore db,String id,int mode){
        String[] r=db.one(id);
        if(r==null||db.flags(id)!=0)throw new RecordFiles.Changed();
        r[9]=""; // Regular exports do not transfer or arm reminders.
        return new Entry(id,r,metadata(db,id,Integer.parseInt(r[1])),RecordFiles.list(db,id,mode));
    }
    private static void validateTime(String s){
        if(!s.isEmpty()&&(!s.matches("[0-2][0-9]:[0-5][0-9]")||!LocalTime.parse(s).toString().equals(s)))
            throw new IllegalArgumentException();
    }
    private static void validateDay(String s){
        if(!s.isEmpty()&&(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")||!LocalDate.parse(s).toString().equals(s)))
            throw new IllegalArgumentException();
    }
    static boolean valid(Entry e){
        try{
            String[] r=e.row;int k=e.kind();
            if(k<0||k>=KINDS.length||!e.ref.matches("[a-zA-Z0-9_-]{1,64}")||!r[7].matches("[a-zA-Z0-9_-]{0,64}"))return false;
            LifeStore.validate(r);validateDay(r[4]);validateDay(e.meta[0]);validateTime(r[5]);validateTime(r[6]);
            if(r[4].isEmpty()&&(k<=1||k==6||!r[5].isEmpty()))return false;
            if(k==6&&(r[5].isEmpty()||r[6].isEmpty()))return false;
            if(!r[6].isEmpty()&&(r[5].isEmpty()||r[6].compareTo(r[5])<=0))return false;
            if(!r[7].isEmpty()&&k!=3&&k!=5||k==5&&r[7].isEmpty()||!r[9].isEmpty())return false;
            if(!r[8].equals("0")&&(k!=3||!r[8].equals("1")))return false;
            if(k==2&&(r[3].startsWith("#ED10:memory\n")||r[3].equals("#ED10:habit")||r[3].equals("#ED10:archive")||
               r[3].startsWith("#ED10:check:")&&r[3].codePointCount(0,r[3].length())==44))return false;
            if(k!=3&&!e.meta[0].isEmpty()||k>=3&&(!e.meta[1].equals("0")||!e.meta[2].isEmpty()))return false;
            return e.meta[1].matches("[01]")&&e.meta[2].matches("|开心|平静|疲惫|焦虑|难过");
        }catch(RuntimeException invalid){return false;}
    }
    static Batch plan(LifeStore db,Scope scope,Book input)throws IOException{
        Batch b=new Batch(input!=null,db.revision(),scope.files);
        int chars=0;
        if(input==null){
            try(Cursor c=db.read("mobileCandidates")){
                while(c.moveToNext()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(!scope.includes(c.getInt(1),c.getString(2))){b.filtered++;continue;}
                    if(!c.isNull(3)){b.hidden++;continue;}
                    Entry e=local(db,c.getString(0),scope.files);
                    e.omitted=c.getInt(4)-e.files.size();
                    if(!valid(e)){b.invalid++;continue;}
                    chars+=e.row[2].length()+e.row[3].length();
                    if(b.rows.size()>=MAX_ROWS||chars>MAX_TEXT)throw new RecordFiles.Problem("范围太大，请缩小日期或类型。每次最多 2000 条。");
                    b.rows.add(e);
                }
            }
        }else{
            b.invalid=input.invalid;
            for(Entry e:input.rows){
                if(!scope.includes(e.kind(),e.row[4])){b.filtered++;continue;}
                List<RecordFiles.Item> files=new ArrayList<>();
                for(RecordFiles.Item f:e.files)if(f.in(scope.files))files.add(f);
                Entry row=new Entry(e.ref,e.row,e.meta,files);
                row.omitted=e.files.size()-files.size();b.rows.add(row);
            }
        }
        b.rows.sort(Comparator.comparingInt(Entry::rank));
        Map<String,Entry> byRef=new HashMap<>(),byContent=new HashMap<>(),byTitle=new HashMap<>();
        for(Entry e:b.rows){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(byRef.put(e.ref,e)!=null)throw new RecordFiles.Problem("文件中有重复的记录编号，请检查文件");
            if(!e.row[7].isEmpty()){
                e.parent=byRef.get(e.row[7]);
                if(e.parent==null||e.parent.kind()!=(e.kind()==3?5:4)||!e.parent.blocked.isEmpty()){
                    e.blocked="缺少上级";continue;
                }
            }
            if(b.incoming)match(db,e,scope.files);
            if(!e.blocked.isEmpty())continue;
            String title=key(e,e.parentId()),content=content(e,e.parentId());
            Entry same=byContent.get(content),similar=byTitle.get(title);
            if(same!=null){
                e.duplicate=true;e.conflict=false;
                if(b.incoming&&e.local.isEmpty())e.alias=same;
            }else if(similar!=null&&!e.duplicate){
                e.conflict=true;
                if(e.comparison.isEmpty())e.comparison="文件中还有同名记录";
            }
            if(same==null)byContent.put(content,e);
            if(similar==null)byTitle.put(title,e);
            e.checked=!b.incoming||!e.duplicate&&!e.conflict;
        }
        b.requireCurrent(db);return b;
    }
    private static String key(Entry e,String parent){
        return e.row[1]+'\0'+e.row[4]+'\0'+e.row[2].trim().toLowerCase(Locale.ROOT)+'\0'+parent;
    }
    private static String content(Entry e,String parent){
        List<String> files=new ArrayList<>();
        for(RecordFiles.Item f:e.files)files.add(f.key());
        Collections.sort(files);
        String text=String.join("\0",Arrays.copyOfRange(e.row,1,7))+'\0'+parent+'\0'+e.row[8]+'\0'+
            String.join("\0",e.meta)+'\0'+String.join("\0",files);
        return LifeWire.hex(RecordFiles.digest().digest(text.getBytes(StandardCharsets.UTF_8)));
    }
    private static void match(LifeStore db,Entry e,int mode){
        String fingerprint=content(e,e.parentId());int count=0;
        try(Cursor c=db.read("mobileCompare",e.row[1],e.row[4],e.row[2])){
            while(c.moveToNext()){
                if(!c.isNull(1)||++count>100){
                    e.blocked="本机存在受限项或过多同名项";e.comparison="";e.local="";e.duplicate=e.conflict=false;return;
                }
                String id=c.getString(0);
                Entry candidate=local(db,id,mode);
                if(!candidate.row[7].equals(e.parentId()))continue;
                if(content(candidate,candidate.row[7]).equals(fingerprint)){
                    e.local=id;e.duplicate=true;e.conflict=false;e.comparison="";
                }else if(!e.duplicate){
                    e.conflict=true;
                    if(e.comparison.isEmpty()){
                        String body=candidate.row[3];int end=body.offsetByCodePoints(0,Math.min(160,body.codePointCount(0,body.length())));
                        e.comparison="本机同名记录\n"+candidate.row[2]+"\n"+body.substring(0,end)+(end<body.length()?"…":"");
                    }
                }
            }
        }
    }
}
