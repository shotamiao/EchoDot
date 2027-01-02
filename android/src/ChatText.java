package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static me.echodot.presence.PrivateActivity.*;

/** The bundled page passes only operation, revision and local IDs. No clear text or
 * URI is stored in saved state. Re-check the live vault after the document picker. */
final class ChatText {
    private static final int REQUEST=88,MAX=4*1024*1024;
    private final PrivateActivity a;
    private final ChatVault vault;
    private final ExecutorService io;
    private Job pending;
    private boolean busy;
    ChatText(PrivateActivity a,ChatVault vault,ExecutorService io){this.a=a;this.vault=vault;this.io=io;}
    private static final class Job {
        final String op,role,session,turn,version;
        final boolean copy;
        Job(String op,String role,String session,String turn,String version){
            this.op=op;this.role=role;this.session=session;this.turn=turn;this.version=version;
            copy="question".equals(op)||"reply".equals(op);
        }
        boolean valid(){
            return op!=null&&op.matches("thread|stars|single|question|reply")&&role!=null&&role.matches("[0-9a-f]{32}")&&
                session!=null&&session.matches("[0-9a-f]{32}")&&turn!=null&&
                (copy||"single".equals(op)?turn.matches("[0-9a-f]{32}"):turn.isEmpty())&&
                version!=null&&version.matches("[0-9]{1,19}");
        }
        int scope(){return copy?CHAT:CHAT|ARCHIVE;}
    }
    private static final class Text {
        int count,skipped;
        String clip;
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        void add(String value)throws IOException{
            byte[] raw=value.getBytes(UTF_8);
            if(bytes.size()+raw.length>MAX)throw new RecordFiles.Problem("导出超过 4 MB，请改为导出收藏或单轮问答。");
            bytes.write(raw);
        }
    }
    void begin(String op,String role,String session,String turn,String version){
        if(!a.accessible()||busy||pending!=null)return;
        Job job=new Job(op,role,session,turn,version);if(!job.valid())return;
        a.requireModules(job.scope(),()->run(job,null));
    }
    void result(int request,int result,Intent data){
        if(request!=REQUEST)return;
        Job job=pending;pending=null;
        if(result!=Activity.RESULT_OK||job==null||data==null||data.getData()==null)return;
        a.requireModules(job.scope(),()->run(job,data.getData()));
    }
    private void toast(String message){Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
    private void validate(Job job)throws Exception{
        if(!a.allowed(job.scope())||Thread.currentThread().isInterrupted())throw new RecordFiles.Changed();
        String raw=vault.visible("root",false);
        if(raw==null||raw.isEmpty())throw new RecordFiles.Changed();
        JSONObject root=new JSONObject(raw);
        if(!job.version.equals(Long.toString(root.getLong("revision")))||!job.role.equals(root.getString("active")))throw new RecordFiles.Changed();
    }
    private static JSONObject find(JSONArray items,String id)throws Exception{
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i);
            if(id.equals(item.getString("id")))return item;
        }
        throw new RecordFiles.Changed();
    }
    private Text collect(Job job)throws Exception{
        validate(job);
        JSONObject root=new JSONObject(vault.visible("root",false));
        JSONObject role=find(root.getJSONArray("roles"),job.role);
        if(role.optBoolean("archived")||!job.session.equals(role.getString("current")))throw new RecordFiles.Changed();
        JSONObject session=find(role.getJSONArray("sessions"),job.session);
        JSONArray ids=session.getJSONArray("ids");
        Text text=new Text();
        if(!job.copy)text.add("EchoDot · "+role.getString("name")+"\n\n");
        DateTimeFormatter format=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        for(int i=0;i<ids.length();i++){
            String id=ids.getString(i);
            if(!job.turn.isEmpty()&&!job.turn.equals(id))continue;
            if(!a.allowed(job.scope())||Thread.currentThread().isInterrupted())throw new RecordFiles.Changed();
            JSONObject turn=new JSONObject(vault.read("t:"+job.role+":"+job.session+":"+id));
            if(!id.equals(turn.getString("id")))throw new RecordFiles.Changed();
            if("stars".equals(job.op)&&!turn.optBoolean("star"))continue;
            JSONArray refs=turn.optJSONArray("sources");
            if(!"talk".equals(turn.getString("kind"))||turn.optBoolean("privateContext")||
                turn.has("sources")&&(refs==null||refs.length()>0)){
                text.skipped++;continue;
            }
            if(job.copy){
                text.clip=turn.getString(job.op);
                if(text.clip.length()>80000)throw new RecordFiles.Problem("文字过长，请使用单轮导出。");
            }else{
                String date=Instant.ofEpochMilli(turn.getLong("at")).atZone(ZoneId.systemDefault()).format(format);
                text.add(date+"\n我\n"+turn.getString("question")+"\n\n"+role.getString("name")+"\n"+turn.getString("reply")+"\n\n");
            }
            text.count++;
        }
        validate(job);
        if(text.count==0)throw new RecordFiles.Problem("没有符合条件的普通问答。");
        return text;
    }
    private void run(Job job,Uri uri){
        if(busy||!a.accessible())return;
        busy=true;
        io.execute(()->{
            try{
                Text text=collect(job);
                if(uri!=null)RecordFiles.writeCreated(a.getContentResolver(),uri,out->{
                    if(!a.allowed(job.scope()))throw new RecordFiles.Changed();
                    text.bytes.writeTo(out);
                    try{validate(job);}catch(Exception changed){throw new RecordFiles.Changed();}
                });
                final int count=text.count,skipped=text.skipped;
                final String clip=text.clip;
                finish(()->{
                    if(!a.allowed(job.scope()))return;
                    if(job.copy)copy(clip);
                    else if(uri==null)confirm(job,count,skipped);
                    else toast("已保存 "+count+" 轮问答");
                });
            }catch(Exception error){
                String tip=error instanceof RecordFiles.Problem?error.getMessage():
                    error instanceof RecordFiles.Changed?"会话或权限已变化，请重新选择。":"无法读取问答或保存文件。";
                finish(()->toast(tip));
            }
        });
    }
    private void finish(Runnable done){
        a.runOnUiThread(()->{
            if(a.isDestroyed()||a.isFinishing())return;
            a.whenAccessible(()->{busy=false;done.run();});
        });
    }
    private void copy(String text){
        try{
            ClipData data=ClipData.newPlainText("EchoDot",text);
            PersistableBundle info=new PersistableBundle();
            info.putBoolean("android.content.extra.IS_SENSITIVE",true);
            data.getDescription().setExtras(info);
            a.getSystemService(ClipboardManager.class).setPrimaryClip(data);
            if(Build.VERSION.SDK_INT<33)toast("已复制到系统剪贴板");
        }catch(RuntimeException denied){toast("无法写入剪贴板");}
    }
    private void confirm(Job job,int count,int skipped){
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("导出 "+count+" 轮问答？").setMessage(
            (skipped>0?"已跳过 "+skipped+" 轮工具或受限问答。":"")+
            "TXT 文件没有加密。问答可能包含个人信息，旧消息可能没有隐私标记。请保存在私密位置。")
            .setNegativeButton("取消",null).setPositiveButton("选择位置",(d,w)->{
                if(!a.accessible()||pending!=null)return;
                Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                    .putExtra(Intent.EXTRA_TITLE,"EchoDot-"+LocalDate.now()+".txt");
                try{pending=job;a.startActivityForResult(pick,REQUEST);}
                catch(RuntimeException e){pending=null;toast("请先启用系统文件选择器");}
            }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
}
