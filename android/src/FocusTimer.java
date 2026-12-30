package me.echodot.presence;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.*;

/** One active local session. No task title in preferences, wake lock or background service. */
final class FocusTimer {
    private final PrivateActivity host;
    private final SharedPreferences prefs,options;
    private final Consumer<String> complete;
    private AlertDialog panel;
    private final int boot;
    FocusTimer(PrivateActivity activity,Consumer<String> complete){
        host=activity;this.complete=complete;
        prefs=host.getSharedPreferences("life_focus",0);
        options=host.getSharedPreferences("focus_options",0);
        int bootCount;
        try{bootCount=Settings.Global.getInt(host.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
        catch(RuntimeException unavailable){bootCount=-1;}
        boot=bootCount;
    }
    boolean active(){return !task().isEmpty();}
    String task(){return prefs.getString("task","");}
    private long target(){return prefs.getLong("target",0);}
    private boolean rest(){return prefs.getBoolean("rest",false);}
    private long elapsed(){
        long since=prefs.getLong("since",0),sum=prefs.getLong("spent",0);
        if(since==0)return sum;
        long mono=prefs.getLong("monotonic",-1);
        long span=boot>=0&&prefs.getInt("boot",-2)==boot&&mono>=0?
            SystemClock.elapsedRealtime()-mono:System.currentTimeMillis()-since;
        return sum+Math.max(0,span);
    }
    private boolean finished(){return target()>0&&elapsed()>=target();}
    boolean running(){return prefs.getLong("since",0)!=0&&!finished();}
    private static String clock(long seconds){return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);}
    private String time(){return clock(target()==0?elapsed()/1000:Math.max(0,(target()-elapsed()+999)/1000));}
    String label(){
        String kind=rest()?"休息":"专注";
        return finished()?kind+"结束":(running()?kind+"中  ":kind+"暂停  ")+time();
    }
    void close(){if(panel!=null){panel.dismiss();panel=null;}}
    private void note(String text){if(host.accessible())Toast.makeText(host,text,Toast.LENGTH_LONG).show();}
    private AlertDialog open(AlertDialog.Builder builder){
        AlertDialog d=builder.create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();panel=d;return d;
    }
    void choose(String id,LifeStore db,Runnable refresh,Consumer<String> edit){
        if(active()){
            if(!task().equals(id))note("请先结束当前计时");
            show(db,refresh,edit);return;
        }
        TaskPlan plan=TaskPlan.read(db,id);
        if(plan.waiting||plan.blockers(Collections.emptySet())>0){
            open(new AlertDialog.Builder(host).setTitle("现在开始专注？").setMessage(plan.summary()+"\n不会自动更改等待状态或前置关系。")
                .setNegativeButton("返回",null).setPositiveButton("选择时长",(d,w)->duration(id,db,refresh,edit)));
        }else duration(id,db,refresh,edit);
    }
    private void duration(String id,LifeStore db,Runnable refresh,Consumer<String> edit){
        TaskPlan p=TaskPlan.read(db,id);
        int suggested=TaskPlan.suggestedMinutes(options.getInt("interval",25),p.estimate,TaskPlan.spent(db,id));
        List<Integer> minutes=new ArrayList<>();List<String> labels=new ArrayList<>();
        for(int n:new int[]{suggested,15,25,45,0,-1,-2}){
            if(minutes.contains(n))continue;
            minutes.add(n);
            labels.add(n==-2?"调整休息时长  ·  "+options.getInt("break",5)+" 分钟":n==-1?"自定义倒计时":n==0?"正计时":
                (n==suggested?"建议  ":"")+n+" 分钟");
        }
        open(new AlertDialog.Builder(host).setTitle("专注时长").setItems(labels.toArray(new String[0]),(d,i)->{
            int choice=minutes.get(i);
            if(choice==-2){
                number("休息时长（分钟）",options.getInt("break",5),0,90,n->{
                    options.edit().putInt("break",n).apply();duration(id,db,refresh,edit);
                });return;
            }
            if(choice==-1){
                number("自定义专注（分钟）",options.getInt("interval",25),1,240,n->{
                    options.edit().putInt("interval",n).apply();start(id,n,false,db,refresh,edit);
                });return;
            }
            start(id,choice,false,db,refresh,edit);
        }).setNegativeButton("取消",null));
    }
    private void number(String caption,int initial,int min,int max,IntConsumer next){
        EditText input=new EditText(host);input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        input.setText(""+initial);input.selectAll();input.setGravity(Gravity.CENTER);
        AlertDialog d=open(new AlertDialog.Builder(host).setTitle(caption).setView(input)
            .setNegativeButton("取消",null).setPositiveButton("确定",null));
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int n=-1;try{n=Integer.parseInt(input.getText().toString());}catch(NumberFormatException ignored){}
            if(n<min||n>max){input.setError("请输入 "+min+" 至 "+max+" 之间的分钟数");return;}
            d.dismiss();next.accept(n);
        });
    }
    private void start(String id,int minutes,boolean rest,LifeStore db,Runnable refresh,Consumer<String> edit){
        if(!host.accessible()||active())return;
        String[] row=db.one(id);
        if(row==null||!"3".equals(row[1])||!"0".equals(row[8])){
            note("请先选择未完成的待办");return;
        }
        resume(prefs.edit().clear().putString("task",id).putLong("target",minutes*60000L)
            .putString("session",RecordFiles.uid()).putBoolean("rest",rest));
        refresh.run();show(db,refresh,edit);
    }
    private void resume(SharedPreferences.Editor editor){
        editor.putLong("since",System.currentTimeMillis()).putLong("monotonic",SystemClock.elapsedRealtime())
            .putInt("boot",boot).apply();
    }
    private void pause(){
        long spent=elapsed();if(target()>0)spent=Math.min(spent,target());
        prefs.edit().putLong("spent",spent).remove("since").remove("monotonic").apply();
    }
    void show(LifeStore db,Runnable refresh,Consumer<String> edit){
        if(!active()||!host.accessible())return;
        String id=task();String[] row=db.one(id);
        TextView timer=new TextView(host);timer.setGravity(Gravity.CENTER);timer.setTextSize(42);
        timer.setTypeface(Typeface.MONOSPACE);timer.setPadding(8,42,8,42);
        String title=row==null||!row[1].equals("3")?"原待办已移除":row[2];
        AlertDialog d=open(new AlertDialog.Builder(host).setTitle(rest()?"休息  ·  "+title:title)
            .setView(timer).setNegativeButton("收起",null)
            .setNeutralButton(running()?"暂停":"继续",null)
            .setPositiveButton("结束",(dlg,i)->finish(db,id,refresh,edit)));
        Runnable tick=new Runnable(){
            public void run(){
                if(!d.isShowing())return;
                timer.setText(finished()?rest()?"休息结束":"专注结束":time());
                d.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!finished());
                if(running())timer.postDelayed(this,500);
            }
        };
        d.setOnDismissListener(dialog->timer.removeCallbacks(tick));
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(finished())return;
            if(running())pause();else resume(prefs.edit());
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setText(running()?"暂停":"继续");
            timer.removeCallbacks(tick);tick.run();refresh.run();
        });
        tick.run();
    }
    private static String durationText(long ms){
        long seconds=ms/1000;
        return String.format(Locale.ROOT,"%d 分 %02d 秒",seconds/60,seconds%60);
    }
    private void clear(Runnable refresh){prefs.edit().clear().apply();refresh.run();}
    private void finish(LifeStore db,String id,Runnable refresh,Consumer<String> edit){
        if(!active()||!id.equals(task()))return;
        pause();refresh.run();
        if(rest()){
            clear(refresh);
            open(new AlertDialog.Builder(host).setTitle("休息结束").setMessage("这段休息不会计入任务用时。")
                .setNegativeButton("关闭",null).setPositiveButton("继续专注",(d,w)->choose(id,db,refresh,edit)));return;
        }
        if(!prefs.contains("session"))prefs.edit().putString("session",RecordFiles.uid()).apply();
        review(db,id,elapsed(),refresh,edit);
    }
    private void review(LifeStore db,String id,long ms,Runnable refresh,Consumer<String> edit){
        if(!host.accessible()||!id.equals(task()))return;
        if(db.record("mobileHasTask",id)==null){
            open(new AlertDialog.Builder(host).setTitle("原待办已移除").setMessage("本次专注 "+durationText(ms)+"，无法写回原待办。")
                .setNegativeButton("保留计时",null).setPositiveButton("结束计时",(d,w)->clear(refresh)));return;
        }
        TaskPlan plan=TaskPlan.read(db,id);
        String goal=target()==0?"正计时":"本轮计划 "+target()/60000+" 分钟";
        long prior=TaskPlan.spent(db,id);
        String message=goal+"，实际 "+durationText(ms)+"。\n\n"+
            (plan.estimate>0?"任务预计 "+plan.estimate+" 分钟，":"")+"累计专注 "+durationText(prior+ms)+"。";
        if(plan.estimate>0){
            long delta=plan.estimate*60000L-prior-ms;
            message+=delta<0?"\n已超过预计 "+durationText(-delta):"\n预计还需 "+durationText(delta);
        }
        if(ms>=24L*3600000)message+="\n计时超过一天，请核对是否包含离席时间。";
        String session=prefs.getString("session","");
        open(new AlertDialog.Builder(host).setTitle("核对本次专注").setMessage(message)
            .setNeutralButton("校正用时",(d,w)->number("实际专注（分钟）",(int)Math.min(1440,(ms+30000)/60000),0,1440,
                n->review(db,id,n*60000L,refresh,edit)))
            .setNegativeButton("保留暂停",null)
            .setPositiveButton(ms==0?"结束不计时":"记录并结束",(d,w)->{
                if(!id.equals(task())||session.isEmpty()||!session.equals(prefs.getString("session","")))return;
                try{
                    db.atomic(()->{
                        if(db.record("mobileHasTask",id)==null)throw new TaskPlan.Changed();
                        if(ms>0){
                            db.execute("mobileAddWork",session,id,""+ms,""+System.currentTimeMillis());
                            db.execute("mobileTouch");
                        }
                    });
                }catch(RuntimeException failed){note("未能保存用时，已保留暂停状态");return;}
                clear(refresh);after(db,id,refresh,edit);
            }));
    }
    private void after(LifeStore db,String id,Runnable refresh,Consumer<String> edit){
        String[] row=db.one(id);
        if(row==null||!row[1].equals("3")||!"0".equals(row[8])){note("计时已结束");return;}
        int pause=options.getInt("break",5);
        List<String> choices=new ArrayList<>(Arrays.asList("完成待办","再来一轮","记下下一步","返回待办"));
        if(pause>0)choices.add("休息 "+pause+" 分钟");
        open(new AlertDialog.Builder(host).setTitle("接下来做什么？")
            .setItems(choices.toArray(new String[0]),(d,i)->{
                if(i==0)complete.accept(id);
                else if(i==1)choose(id,db,refresh,edit);
                else if(i==2)nextStep(db,id,refresh);
                else if(i==3)edit.accept(id);
                else start(id,pause,true,db,refresh,edit);
            }).setNegativeButton("稍后再说",null));
    }
    private void nextStep(LifeStore db,String id,Runnable refresh){
        EditText input=new EditText(host);input.setSingleLine();input.setHint("添加到原待办的子任务");
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        AlertDialog dialog=open(new AlertDialog.Builder(host).setTitle("下一步做什么？").setView(input)
            .setPositiveButton("保存",null).setNegativeButton("取消",null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=input.getText().toString().trim();
            if(value.isEmpty()){input.setError("请写下下一步");return;}
            try{
                db.atomic(()->{
                    String[] current=db.one(id);
                    if(current==null||!"3".equals(current[1])||!"0".equals(current[8]))throw new TaskPlan.Changed();
                    TaskPlan before=TaskPlan.read(db,id),plan=before.copy();
                    if(plan.steps.size()>=TaskPlan.MAX_STEPS)throw new TaskPlan.Changed("这项待办已有 60 个子任务");
                    plan.steps.add(new TaskPlan.Step(value,false));plan.save(db,id,before);
                });
            }catch(TaskPlan.Changed e){input.setError(e.getMessage());return;}
            catch(RuntimeException e){input.setError("未能保存，请稍后再试");return;}
            dialog.dismiss();refresh.run();note("已添加到原待办");
        });
    }
}
