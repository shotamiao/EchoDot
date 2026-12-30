package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import static me.echodot.presence.RecordFiles.*;

/** Attachment copies are managed separately from source documents and ordinary backups. */
final class FileLibrary {
    private static final int PAGE=30,SAVE_AS=93;
    private static final String[] FILTERS={"全部","图片","文件","未关联"},QUERIES={"all","images","other","detached"};
    private final LibraryActivity a;
    private final Glass g;
    private int mode,offset,targetOffset;
    private String keyword="",revision;
    private Item active,saving;
    private static final class Data {
        String revision;
        String[] stats;
        long cache,local;
        final List<String[]> rows=new ArrayList<>();
    }
    FileLibrary(LibraryActivity host){a=host;g=a.g;}
    private void current(LifeStore db){
        if(!db.revision().equals(revision)||!a.allowed(PrivateActivity.NOTES|PrivateActivity.ARCHIVE|PrivateActivity.MEDIA))throw new Changed();
    }
    void load(){
        a.page("附件与存储",a::finish);
        active=saving=null;
        a.work("正在整理本机附件",db->{
            Data d=new Data();
            d.revision=db.revision();d.stats=db.record("mobileStorage");
            d.cache=cacheSize(a,false);d.local=LifeStore.file(a).length();
            try(Cursor c=db.read("mobileFileList","",QUERIES[mode],""+offset)){
                while(c.moveToNext())d.rows.add(LifeStore.fields(c));
            }
            if(!d.revision.equals(db.revision()))throw new Changed();
            return d;
        },this::render,()->a.mainAction("重新读取",true,this::load));
    }
    private void render(Data d){
        revision=d.revision;
        if(d.rows.isEmpty()&&offset>0){offset=Math.max(0,offset-PAGE);load();return;}
        long images=Long.parseLong(d.stats[1]),files=Long.parseLong(d.stats[2]);
        TextView total=a.add(a.body,a.text(size(images+files),32,g.ink,true),4);a.pad(total,8,0);
        a.hint(d.stats[0]+" 个本机副本  ·  "+d.stats[3]+" 个未关联");
        if(images+files>0){
            LinearLayout track=a.add(a.body,a.box(true),12);
            if(images>0)bar(track,images,g.accent);
            if(files>0)bar(track,files,g.green);
        }
        LinearLayout pair=a.add(a.body,a.box(true),7);
        TextView photos=a.flex(pair,a.text("图片  "+size(images),14,g.accent,true));a.pad(photos,8,1);
        TextView docs=a.flex(pair,a.text("文件  "+size(files),14,g.green,true));a.pad(docs,8,1);
        a.hint("生活数据库共 "+size(d.local)+"，已包含以上副本。附件不参与设备同步或本机加密备份。");
        a.row(a.group(),"refresh","清理临时副本",d.cache==0?"暂无可清理缓存":"可清理 "+size(d.cache),
            d.cache==0?null:()->a.confirm("清理 "+size(d.cache)+" 缓存？","只移除中断导入或选取附件留下的临时副本。保留使用中的草稿、已保存和未关联的附件，以及原文件。","清理",()->
                a.work("正在清理临时副本",db->cacheSize(a,true),left->{a.message(left==0?"缓存已清理":"仍有 "+size(left)+" 无法清理");load();})));
        a.heading("浏览副本");
        a.segments(FILTERS,mode,n->{mode=n;offset=0;load();});
        if(d.rows.isEmpty()){
            a.hint(mode==3?"没有未关联的副本。":"这里还没有附件。在记录编辑页点“添加图片或文件”即可保存副本。");
        }else{
            LinearLayout rows=a.group();
            for(int i=0;i<Math.min(PAGE,d.rows.size());i++){
                String[] row=d.rows.get(i);Item f=new Item(row);
                String owner=f.linked&&row[7]!=null?row[7]:"未关联";
                a.row(rows,f.image()?"image":"file",f.name,size(f.bytes)+"  ·  "+owner,()->inspect(f));
            }
            a.pages(offset,d.rows.size()>PAGE,PAGE,n->{offset=n;load();});
        }
    }
    private void bar(LinearLayout track,long bytes,int color){
        View segment=new View(a);segment.setBackground(g.fill(color,4,0));
        track.addView(segment,new LinearLayout.LayoutParams(0,g.dp(9),(float)bytes));
    }
    private static final class Detail {
        String owner;
        boolean canExport;
        Bitmap preview;
    }
    private void inspect(Item f){
        a.work("正在读取附件",db->{
            current(db);Detail info=new Detail();
            if(f.linked){
                String[] owner=db.one(f.owner);
                if(owner!=null&&db.record("mobilePlainEntry",f.owner)!=null)info.owner=owner[2];
                info.canExport=db.record("mobileAllowedEntry",f.owner)!=null;
            }
            if(f.image())info.preview=f.thumbnail(db);
            current(db);return info;
        },info->{
            active=f;a.page("附件详情",this::load);
            if(info.preview!=null){
                ImageView picture=a.add(a.body,new ImageView(a),6);
                picture.setAdjustViewBounds(true);picture.setMaxHeight(g.dp(360));picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
                picture.setImageBitmap(info.preview);picture.setContentDescription(f.name);
            }
            a.add(a.body,a.text(f.name,21,g.ink,true),12);
            a.hint((f.image()?"图片":"文件")+"  ·  "+size(f.bytes)+"  ·  本机副本");
            if(f.linked){
                if(info.owner!=null)a.row(a.group(),"file","查看原记录",info.owner,()->a.finishWith(f.owner));
                if(info.canExport)a.row(a.group(),"file","另存一份","原文件可能带有位置等附加信息",()->saveAs(f));
                else a.hint("记录受限或不可用，不能将此附件另存到应用外。");
                a.row(a.group(),"attach","移至未关联","保留副本，稍后可重新关联",()->a.confirm("解除与记录的关联？",
                    "保留本机副本和原文件。解除后不会随记录导出。","解除关联",()->change(f,false)));
            }else{
                a.row(a.group(),"attach","重新关联记录","仅能关联到满足原隐私限制的记录",()->{keyword="";targetOffset=0;targets();});
                a.hint("未关联的副本不会被导出。如果原记录仍在回收站，恢复记录时会尝试一同恢复。");
            }
            TextView remove=a.add(a.body,a.action("删除本机副本",()->a.confirm("永久删除这个副本？",
                "将从回响移除“"+f.name+"”。这不会影响记录正文或手机原文件，删除后无法恢复副本。","删除副本",()->change(f,true))),20);
            remove.setTextColor(g.warning);
            a.mainAction("刷新列表",true,this::load);
        });
    }
    private void change(Item f,boolean delete){
        a.work(delete?"正在删除本机副本":"正在解除关联",db->{
            db.atomic(()->{current(db);db.execute(delete?"mobileRemoveFile":"mobileUnlink",f.id);});
            return delete?"已删除本机副本":"已移至未关联";
        },message->{a.setResult(Activity.RESULT_OK);a.message(message);load();});
    }
    private void targets(){
        Item file=active;
        a.work("正在查找可关联的记录",db->{
            current(db);List<String[]> list=new ArrayList<>();
            try(Cursor c=db.read("mobileFileTargets",keyword,""+targetOffset)){
                while(c.moveToNext())list.add(LifeStore.fields(c));
            }
            return list;
        },list->{
            a.page("重新关联",()->inspect(file));
            a.hint(file.name);
            EditText entry=a.add(a.body,new EditText(a),8);entry.setText(keyword);entry.setHint("按标题搜索记录");
            entry.setSingleLine();entry.setTextColor(g.ink);entry.setHintTextColor(g.secondary);entry.setMinHeight(g.dp(50));
            entry.setBackground(g.fill(g.soft,13,0));a.pad(entry,13,8);entry.setTextSize(17);
            entry.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            Runnable search=()->{keyword=entry.getText().toString().trim();targetOffset=0;targets();};
            entry.setOnEditorActionListener((v,code,event)->{if(code!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)return false;search.run();return true;});
            a.mainAction("搜索记录",true,search);
            if(list.isEmpty())a.hint("没有找到符合条件的记录。");
            else{
                LinearLayout group=a.group();
                for(int i=0;i<Math.min(PAGE,list.size());i++){
                    String[] r=list.get(i);
                    a.row(group,null,r[2],LifeStore.TYPES[Integer.parseInt(r[1])]+"  "+r[3],()->a.confirm("关联到这条记录？",
                        r[2]+"\n\n附件将继承目标的限制。若来源后来收紧权限，目标也会受到限制。","关联",()->
                        a.work("正在关联附件",db->{
                            current(db);
                            if((db.flags(file.owner)&~db.flags(r[0]))!=0)throw new Problem("这条记录的隐私限制比原记录宽松，请先收紧目标的权限。");
                            if(Integer.parseInt(db.record("mobileFileCount",r[0])[0])>=MAX_COUNT)throw new Problem("这条记录已有 16 个附件。");
                            if(!r[0].equals(file.owner)&&db.record("mobileFileCycle",r[0],file.owner)!=null)throw new Problem("与来源存在循环关联，请选择其他记录。");
                            reattach(db,file,r[0]);return r[2];
                        },title->{a.setResult(Activity.RESULT_OK);a.message("附件已关联");mode=offset=0;load();})));
                }
                a.pages(targetOffset,list.size()>PAGE,PAGE,n->{targetOffset=n;targets();});
            }
        });
    }
    private void saveAs(Item f){
        a.confirm("另存未加密的副本？","原始附件可能带有拍摄地点等信息。请选择可信的本机位置。","选择位置",()->{
            saving=f;
            a.pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(f.mime).putExtra(Intent.EXTRA_TITLE,f.name),SAVE_AS);
        });
    }
    void result(int request,int result,Intent data){
        Item f=saving;saving=null;
        if(request!=SAVE_AS||result!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        if(f==null){a.message("请重新选择附件");return;}
        Uri uri=data.getData();
        a.work("正在另存副本",db->{
            current(db);checkUri(uri);
            String[] row=db.record("mobileFile",f.id);
            if(row==null||!"1".equals(row[6])||!f.owner.equals(row[5])||db.record("mobileAllowedEntry",f.owner)==null)throw new Changed();
            writeCreated(a.getContentResolver(),uri,out->f.copy(db,out));
            return "已另存副本";
        },a::message);
    }
}
