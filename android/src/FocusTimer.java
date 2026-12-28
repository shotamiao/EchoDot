package me.echodot.presence;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.function.Consumer;

/** One local focus session. No task title, wake lock or background service. */
final class FocusTimer {
    private final Activity host;
    private final SharedPreferences prefs;
    private final Consumer<String> complete;
    private AlertDialog panel;
    FocusTimer(Activity activity,Consumer<String> complete){
        host=activity;this.complete=complete;
        prefs=host.getSharedPreferences("life_focus",0);
    }
    boolean active(){return !task().isEmpty();}
    String task(){return prefs.getString("task","");}
    private long target(){return prefs.getLong("target",0);}
    private long elapsed(){
        long since=prefs.getLong("since",0);
        return prefs.getLong("spent",0)+(since==0?0:Math.max(0,System.currentTimeMillis()-since));
    }
    private boolean finished(){return target()>0&&elapsed()>=target();}
    boolean running(){return prefs.getLong("since",0)!=0&&!finished();}
    private String time(){
        long seconds=target()==0?elapsed()/1000:Math.max(0,(target()-elapsed()+999)/1000);
        return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
    }
    String label(){return finished()?"专注结束":(running()?"专注中  ":"已暂停  ")+time();}
    void close(){if(panel!=null){panel.dismiss();panel=null;}}
    private AlertDialog open(AlertDialog.Builder builder){
        AlertDialog d=builder.create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();panel=d;return d;
    }
    void choose(String id,LifeStore db,Runnable refresh,Consumer<String> edit){
        if(active()){
            if(!task().equals(id))Toast.makeText(host,"请先结束当前专注",Toast.LENGTH_SHORT).show();
            show(db,refresh,edit);return;
        }
        open(new AlertDialog.Builder(host).setTitle("专注时长").setItems(
            new String[]{"15 分钟","25 分钟","45 分钟","正计时"},(d,i)->{
                String[] row=db.one(id);
                if(row==null||!"3".equals(row[1])||!"0".equals(row[8])){
                    Toast.makeText(host,"请先选择未完成的待办",Toast.LENGTH_SHORT).show();return;
                }
                int minutes=new int[]{15,25,45,0}[i];
                prefs.edit().clear().putString("task",id).putLong("target",minutes*60000L)
                    .putLong("since",System.currentTimeMillis()).apply();
                refresh.run();show(db,refresh,edit);
            }).setNegativeButton("取消",null));
    }
    void show(LifeStore db,Runnable refresh,Consumer<String> edit){
        if(!active())return;
        String id=task();String[] row=db.one(id);
        TextView clock=new TextView(host);clock.setGravity(Gravity.CENTER);clock.setTextSize(42);
        clock.setTypeface(Typeface.MONOSPACE);clock.setPadding(8,42,8,42);
        AlertDialog d=open(new AlertDialog.Builder(host).setTitle(row==null?"原待办已移除":row[2])
            .setView(clock).setNegativeButton("收起",null)
            .setNeutralButton(running()?"暂停":"继续",null)
            .setPositiveButton("结束",(dlg,i)->finish(db,id,refresh,edit)));
        Runnable tick=new Runnable(){
            public void run(){
                if(!d.isShowing())return;
                clock.setText(finished()?"已完成":time());
                d.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!finished());
                if(running())clock.postDelayed(this,500);
            }
        };
        d.setOnDismissListener(dialog->clock.removeCallbacks(tick));
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(finished())return;
            if(running())prefs.edit().putLong("spent",elapsed()).remove("since").apply();
            else prefs.edit().putLong("since",System.currentTimeMillis()).apply();
            d.getButton(AlertDialog.BUTTON_NEUTRAL).setText(running()?"暂停":"继续");
            clock.removeCallbacks(tick);tick.run();refresh.run();
        });
        tick.run();
    }
    private void finish(LifeStore db,String id,Runnable refresh,Consumer<String> edit){
        long ms=elapsed();
        if(target()>0)ms=Math.min(ms,target());
        String spent=String.format(Locale.ROOT,"%d 分 %02d 秒",ms/60000,ms/1000%60);
        String goal=target()==0?"正计时":"计划 "+target()/60000+" 分钟";
        prefs.edit().clear().apply();refresh.run();
        AlertDialog.Builder summary=new AlertDialog.Builder(host).setTitle("本次专注")
            .setMessage(goal+"，实际 "+spent).setNegativeButton("关闭",null);
        String[] row=db.one(id);
        if(row!=null&&row[1].equals("3")){
            summary.setPositiveButton("返回待办",(d,i)->edit.accept(id));
            if(row[8].equals("0")){
                summary.setNeutralButton("再来一轮",(d,i)->choose(id,db,refresh,edit));
                summary.setNegativeButton("完成待办",(d,i)->complete.accept(id));
            }
        }
        open(summary);
    }
}
