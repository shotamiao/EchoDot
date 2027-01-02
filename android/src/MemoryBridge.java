package me.echodot.presence;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.concurrent.*;
import org.json.*;
import static me.echodot.presence.PrivateActivity.*;

/** Memory requests share the journal's serialized local worker. URIs and parsed files
 * are never kept in instance state, Web storage, the chat vault or the export metadata. */
final class MemoryBridge {
    private static final int PICK=89;
    private final LifeActivity host;
    private final CompanionPane pane;
    private final MemoryShelf shelf;
    private final ExecutorService worker;
    private Job pending;
    MemoryBridge(CompanionPane pane,ChatVault vault,ExecutorService worker){
        this.pane=pane;this.host=pane.host;this.shelf=new MemoryShelf(host,vault);this.worker=worker;
    }
    private static final class Job {
        final String ticket,op,rid,body;
        final long revision;
        Job(String ticket,String op,String rid,String revision,String body){
            this.ticket=ticket;this.op=op;this.rid=rid;this.body=body;this.revision=Long.parseLong(revision);
        }
        boolean file(){return op.equals("import")||op.equals("export");}
        int mask(){return CHAT|MEMORY|(file()?ARCHIVE:0);}
    }
    void begin(String ticket,String op,String role,String revision,String body){
        if(ticket==null||!ticket.matches("[0-9]{1,9}")||op==null||!op.matches("view|apply|export|import")||
            role==null||!role.matches("[a-f0-9]{32}")||revision==null||!revision.matches("[0-9]{1,16}")||body==null)return;
        Job job=new Job(ticket,op,role,revision,body);
        if(body.length()>6000000){finish(job,"本次修改过大，请拆分处理。",null);return;}
        if(!host.accessible()||pending!=null){finish(job,"请稍后再试。",null);return;}
        pane.require(job.mask(),()->{
            if(!job.file()){execute(job,null);return;}
            boolean writing=op.equals("export");
            Intent intent=new Intent(writing?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(writing?"application/json":"*/*");
            if(writing)intent.putExtra(Intent.EXTRA_TITLE,"EchoDot-memory-"+LocalDate.now()+".json");
            intent.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
            pending=job;
            try{host.startActivityForResult(intent,PICK);}
            catch(RuntimeException unavailable){pending=null;finish(job,"没有可用的文件选择器。",null);}
        },()->finish(job,"模块仍已锁定。",null));
    }
    void result(int request,int status,Intent intent){
        if(request!=PICK)return;
        Job job=pending;pending=null;
        if(job==null)return;
        if(status!=Activity.RESULT_OK||intent==null||intent.getData()==null){finish(job,"已取消",null);return;}
        pane.require(job.mask(),()->execute(job,intent.getData()),()->finish(job,"模块仍已锁定。",null));
    }
    private void guard(Job job){
        if(!host.allowed(job.mask())||Thread.currentThread().isInterrupted())throw new RecordFiles.Changed();
    }
    private JSONObject perform(Job job,Uri uri)throws Exception{
        guard(job);
        JSONObject input=new JSONObject(job.body);
        try(LifeStore db=new LifeStore(host.getApplicationContext())){
            switch(job.op){
                case "view":return shelf.view(db,job.rid,job.revision);
                case "apply":return shelf.apply(db,job.rid,job.revision,input);
                case "import":{
                    RecordFiles.checkUri(uri);
                    String base=input.getString("base");
                    shelf.validate(db,job.rid,job.revision,base);
                    JSONArray items;
                    try(InputStream stream=host.getContentResolver().openInputStream(uri)){
                        items=MemoryFormat.read(stream);
                    }
                    guard(job);shelf.validate(db,job.rid,job.revision,base);
                    return new JSONObject().put("items",items);
                }
                case "export":{
                    String base=input.getString("base");
                    byte[] bytes=shelf.pack(db,job.rid,job.revision,input);
                    guard(job);
                    RecordFiles.writeCreated(host.getContentResolver(),uri,out->{
                        guard(job);out.write(bytes);
                        guard(job);
                        try{shelf.validate(db,job.rid,job.revision,base);}
                        catch(JSONException changed){throw new RecordFiles.Changed();}
                    });
                    return new JSONObject().put("count",input.getJSONArray("ids").length());
                }
                default:throw new RecordFiles.Changed();
            }
        }
    }
    private void execute(Job job,Uri uri){
        try{worker.execute(()->{
            try{finish(job,"",perform(job,uri));}
            catch(MemoryFormat.Invalid|RecordFiles.Problem e){finish(job,e.getMessage(),null);}
            catch(RecordFiles.Changed e){finish(job,"角色、记忆或权限已变化，请重新打开记忆中心核对。",null);}
            catch(Exception e){finish(job,job.op.equals("import")?"无法读取文件，请选择 UTF-8 编码的 EchoDot 记忆 JSON。":"记忆操作未完成，请检查文件和存储空间。",null);}
        });}catch(RejectedExecutionException ignored){}
    }
    private void finish(Job job,String why,JSONObject result){
        String payload=result==null?"":result.toString();
        host.runOnUiThread(()->{
            if(host.isFinishing()||host.isDestroyed())return;
            host.whenAccessible(()->{
                boolean permitted=host.allowed(job.mask());
                pane.memoryResult(job.ticket,permitted?why:"模块仍已锁定。",permitted?payload:"");
            });
        });
    }
}
