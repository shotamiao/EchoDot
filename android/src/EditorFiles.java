package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import static me.echodot.presence.RecordFiles.*;

/** A file draft belongs to exactly one record editor. Staging never edits the record. */
final class EditorFiles implements AutoCloseable {
    static final int PICK=82;
    private final LifeActivity a;
    private final LifeStore store;
    private final Glass g;
    private final String owner;
    final LinearLayout panel;
    private final List<Item> existing=new ArrayList<>(),added=new ArrayList<>();
    private final Set<String> detached=new HashSet<>();
    private List<Item> receiving;
    private AlertDialog progress;
    private Thread worker;
    private boolean closed,loaded,selecting;
    EditorFiles(LifeActivity host,LifeStore store,Glass g,String owner){
        a=host;this.g=g;this.store=store;this.owner=owner;
        panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(g.fill(g.soft,17,0));
        if((PrivateActivity.configured(a)&PrivateActivity.MEDIA)==0)open();
        else button("lock","解锁图片与附件",()->a.requireModules(PrivateActivity.MEDIA,this::open));
    }
    private void open(){
        if(closed||loaded)return;
        existing.addAll(list(store,owner,ALL));loaded=true;render();
    }
    boolean dirty(){return !added.isEmpty()||!detached.isEmpty();}
    private int count(){return existing.size()-detached.size()+added.size();}
    private void button(String icon,String label,Runnable click){
        TextView t=new TextView(a);t.setText(label);t.setTextSize(16);t.setTextColor(g.accent);
        t.setCompoundDrawablesWithIntrinsicBounds(g.icon(icon,21,g.accent),null,null,null);
        t.setCompoundDrawablePadding(g.dp(11));t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        t.setBackground(g.touch(0,14));t.setMinHeight(g.dp(50));
        t.setPadding(g.dp(14),g.dp(10),g.dp(14),g.dp(10));
        t.setOnClickListener(v->{if(!closed&&worker==null&&a.accessible())click.run();});
        panel.addView(t,-1,-2);
    }
    private void render(){
        panel.removeAllViews();
        for(Item f:existing){
            boolean removed=detached.contains(f.id);
            button(removed?"refresh":f.image()?"image":"file",removed?"撤回移除  ·  "+f.name:f.name+"  ·  "+size(f.bytes),()->{
                if(!removed){view(f,false);return;}
                if(count()>=MAX_COUNT){message("已有 16 个附件，请先移除一个再撤回");return;}
                detached.remove(f.id);render();
            });
        }
        for(Item f:added)button(f.image()?"image":"file",f.name+"  ·  待保存",()->view(f,true));
        if(count()<MAX_COUNT)button("attach","添加图片或文件",this::choose);
        TextView hint=new TextView(a);hint.setTextSize(13);hint.setTextColor(g.secondary);
        hint.setText(count()+" / "+MAX_COUNT+"  ·  单个最多 8 MB。仅保存本机副本，不同步、不传给 AI。");
        hint.setPadding(g.dp(14),0,g.dp(14),g.dp(13));panel.addView(hint,-1,-2);
    }
    private void choose(){
        if(selecting)return;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_LOCAL_ONLY,true).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{selecting=true;a.startActivityForResult(picker,PICK);}
        catch(ActivityNotFoundException|SecurityException e){selecting=false;message("请先启用系统文件选择器");}
    }
    private void message(String text){if(a.accessible()&&!closed)Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    void picked(int code,Intent data){
        if(!selecting||closed)return;
        selecting=false;
        if(code!=Activity.RESULT_OK||data==null||!a.allowed(PrivateActivity.MEDIA))return;
        Set<Uri> uris=new LinkedHashSet<>();ClipData clip=data.getClipData();
        if(data.getData()!=null)uris.add(data.getData());
        if(clip!=null)for(int i=0;i<clip.getItemCount()&&uris.size()<=MAX_COUNT;i++)uris.add(clip.getItemAt(i).getUri());
        copySelected(uris);
    }
    void receive(List<Uri> incoming){
        if(closed||!a.allowed(PrivateActivity.MEDIA)||!a.accessible())return;
        if(!loaded)open();
        copySelected(new LinkedHashSet<>(incoming));
    }
    String attachmentTitle(){
        if(added.isEmpty())return "";
        boolean photos=true;for(Item f:added)if(!f.image())photos=false;
        return photos?added.size()+" 张图片":added.size()+" 个附件";
    }
    private void copySelected(Set<Uri> uris){
        if(uris.isEmpty())return;
        if(count()+uris.size()>MAX_COUNT){message("每条记录最多 16 个附件，请减少选择");return;}
        Set<String> keys=new HashSet<>();int remaining=RecordExchange.MAX_BYTES;
        for(Item f:existing)if(!detached.contains(f.id))keys.add(f.key());
        for(Item f:added){keys.add(f.key());remaining-=f.bytes;}
        final int limit=remaining;
        job("正在复制到本机",()->{
            List<Item> copies=new ArrayList<>();boolean complete=false;
            try{
                ContentResolver resolver=a.getContentResolver();int left=limit;
                for(Uri uri:uris){
                    checkUri(uri);String name=title(resolver,uri);
                    try(InputStream stream=resolver.openInputStream(uri)){
                        if(stream==null)throw new IOException();
                        Item f=stage(a,stream,name,left);
                        if(!keys.add(f.key())){f.close();continue;}
                        copies.add(f);left-=f.bytes;
                    }
                }
                synchronized(this){
                    if(closed)throw new InterruptedIOException();
                    receiving=copies;
                }
                complete=true;return copies;
            }finally{if(!complete)for(Item f:copies)f.close();}
        },copies->{
            receiving=null;added.addAll(copies);render();
            if(copies.size()<uris.size())message("重复附件已跳过");
        },()->message("未添加附件，请检查所选文件和可用空间"));
    }
    private void view(Item f,boolean draft){
        if(!a.allowed(PrivateActivity.MEDIA))return;
        if(!f.image()){detail(f,draft,null);return;}
        job("正在读取图片",()->{
            try(LifeStore db=a.openStore()){return f.thumbnail(db);}
        },b->detail(f,draft,b),()->detail(f,draft,null));
    }
    private void detail(Item f,boolean draft,Bitmap image){
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(f.name)
            .setMessage(size(f.bytes)+(draft?"  ·  尚未保存，移除只会丢弃此草稿副本。":"  ·  保存记录后，移除的副本可在“附件与存储”重新关联。"))
            .setNegativeButton("关闭",null).setPositiveButton(draft?"移除副本":"移至未关联",(d,w)->{
                if(draft){added.remove(f);f.close();}else detached.add(f.id);
                render();
            });
        if(image!=null){
            ImageView picture=new ImageView(a);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);picture.setContentDescription(f.name);
            picture.setImageBitmap(image);picture.setAdjustViewBounds(true);picture.setMaxHeight(g.dp(320));b.setView(picture);
        }
        AlertDialog dialog=b.create();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    void save(String[] original,boolean exists,int originalFlags,String[] originalDetails,Consumer<LifeStore> update,Runnable done,Runnable failed){
        if(closed||worker!=null)return;
        if(!dirty()){
            try{store.atomic(()->update.accept(store));}
            catch(TaskPlan.Changed e){message(e.getMessage());return;}
            catch(RuntimeException e){failed.run();return;}
            done.run();return;
        }
        List<Item> toAdd=new ArrayList<>(added);
        job("正在保存记录和附件",()->{
            try(LifeStore db=a.openStore()){
                db.atomic(()->{
                    if(!a.allowed(PrivateActivity.MEDIA)||!Arrays.equals(exists?original:null,db.one(owner))||
                        db.flags(owner)!=originalFlags||!Arrays.equals(originalDetails,db.record("androidDetail",owner)))throw new Changed();
                    List<Item> current=list(db,owner,ALL);
                    if(current.size()!=existing.size())throw new Changed();
                    for(int i=0;i<current.size();i++)if(!current.get(i).id.equals(existing.get(i).id))throw new Changed();
                    update.accept(db);
                    for(String id:detached)db.execute("mobileUnlink",id);
                    for(Item item:toAdd){requireRoom(db,owner);item.insert(db,owner);}
                });return true;
            }
        },ok->done.run(),failed);
    }
    private interface Work<T>{T run()throws Exception;}
    private <T> void job(String label,Work<T> task,Consumer<T> result,Runnable failed){
        if(worker!=null||closed||!a.accessible())return;
        progress=new AlertDialog.Builder(a).setMessage(label).setCancelable(false).create();
        progress.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);progress.show();
        worker=new Thread(()->{
            T value=null;Exception issue=null;
            try{value=task.run();}catch(Exception e){issue=e;}
            T data=value;Exception error=issue;
            a.runOnUiThread(()->{
                if(closed||a.isDestroyed()||a.isFinishing())return;
                a.whenAccessible(()->{
                    if(closed)return;
                    worker=null;progress.dismiss();progress=null;
                    if(error==null)result.accept(data);
                    else if(error instanceof Problem||error instanceof TaskPlan.Changed)message(error.getMessage());
                    else if(error instanceof Changed)message("记录或附件已变更，未保存。请重新打开记录后再试。");
                    else if(error instanceof android.database.sqlite.SQLiteFullException)message("本机空间不足，未能保存");
                    else failed.run();
                });
            });
        },"EchoDot-record-files");worker.start();
    }
    public synchronized void close(){
        if(closed)return;
        closed=true;
        if(progress!=null)progress.dismiss();
        if(worker!=null)worker.interrupt();
        if(receiving!=null)for(Item f:receiving)f.close();
        for(Item f:added)f.close();
    }
}
