package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.io.File;

/** Device-bound snapshots and portable files are intentionally separate actions. */
final class BackupCenter extends Dialog {
    private final LifeActivity host;
    private final Glass g;
    private final LinearLayout list;
    private final boolean linked;
    private final int ordinary,retained;
    BackupCenter(LifeActivity host,Glass g,LifeStore db){
        super(host,g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        this.host=host;this.g=g;linked=!db.record("state")[0].isEmpty();
        ordinary=Integer.parseInt(db.record("mobileCount")[0]);
        retained=Integer.parseInt(db.record("count")[0])-ordinary;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=box();root.setBackgroundColor(g.base);
        root.setOnApplyWindowInsetsListener((v,i)->{
            int x=Math.max(g.dp(16),(v.getWidth()-g.dp(620))/2);
            v.setPadding(x+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop()+g.dp(8),
                x+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else root.setFitsSystemWindows(true);
        LinearLayout head=box();head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("备份与恢复",27,g.ink,true),new LinearLayout.LayoutParams(0,-2,1));
        action(head,"完成",this::dismiss);root.addView(head);
        ScrollView scroll=new ScrollView(host);list=box();scroll.addView(list);
        list.setPadding(0,g.dp(8),0,g.dp(28));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);render();
    }
    private LinearLayout box(){
        LinearLayout b=new LinearLayout(host);b.setOrientation(LinearLayout.VERTICAL);return b;
    }
    private TextView text(String label,int size,int color,boolean bold){
        TextView t=new TextView(host);t.setText(label);t.setTextColor(color);t.setTextSize(size);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(g.dp(8),g.dp(6),g.dp(8),g.dp(6));return t;
    }
    private void action(LinearLayout group,String name,Runnable fn){
        TextView row=text(name,16,g.accent,false);row.setMinHeight(g.dp(48));row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(g.touch(0,10));row.setOnClickListener(v->{if(host.accessible())fn.run();});
        group.addView(row);
    }
    private LinearLayout group(String title){
        list.addView(text(title,14,g.secondary,true));
        LinearLayout b=box();b.setBackground(g.fill(g.soft,18,0));b.setPadding(g.dp(8),g.dp(6),g.dp(8),g.dp(6));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=g.dp(14);list.addView(b,p);return b;
    }
    private void prompt(AlertDialog.Builder b){
        AlertDialog dialog=b.create();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private void render(){
        list.removeAllViews();
        LinearLayout local=group("仅在这台手机");
        local.addView(text(ordinary+" 条可备份",22,g.ink,true));
        local.addView(text("包括生活记录、习惯和原始角色记忆。跳过 "+retained+" 条受限记录。聊天、附件、设备及模型设置不在范围内。",14,g.secondary,false));
        action(local,"立即创建加密副本",()->{dismiss();host.snapshot();});
        local.addView(text("使用手机系统密钥。卸载或清空数据后无法恢复。换机请使用便携文件。",13,g.secondary,false));
        int days=LocalBackups.interval(host),keep=LocalBackups.limit(host);
        LinearLayout automatic=group("自动备份");
        String[] choices={"关闭","每天","每周"};
        int selected=days==0?0:days==1?1:2;
        action(automatic,"频率      "+choices[selected]+"  ›",()->prompt(new AlertDialog.Builder(host).setTitle("自动备份")
            .setSingleChoiceItems(choices,selected,(d,i)->{
                d.dismiss();if(!host.accessible())return;
                LocalBackups.configure(host,new int[]{0,1,7}[i],keep);render();LocalBackups.due(host);
            })));
        action(automatic,"保留最近 "+keep+" 份自动副本  ›",()->prompt(new AlertDialog.Builder(host)
            .setTitle("超出份数的旧自动副本会被清理").setItems(new String[]{"3 份","5 份","10 份","20 份"},(d,i)->{
                if(!host.accessible())return;
                LocalBackups.configure(host,days,new int[]{3,5,10,20}[i]);render();
            })));
        automatic.addView(text("打开生活空间时检查是否到期。手动副本由你清理，恢复前副本单独保留 3 份。",13,g.secondary,false));
        SharedPreferences p=LocalBackups.preferences(host);
        if(p.getBoolean("failed",false))automatic.addView(text("上次自动备份失败，请检查存储空间和系统密钥。",14,g.warning,false));
        if(p.getBoolean("cleanup",false))automatic.addView(text("有旧副本未能清理，请手动检查。",14,g.warning,false));
        LinearLayout files=group("迁移到其他设备");
        action(files,"导出或打开便携文件  ›",()->{dismiss();host.portable();});
        if(linked)files.addView(text("恢复前需先暂停同步并解除资料库关联。",14,g.warning,false));
        File[] copies=LocalBackups.list(host);LinearLayout history=group("本机副本  ·  "+copies.length);
        if(copies.length==0)history.addView(text("还没有副本",15,g.secondary,false));
        for(File f:copies)action(history,LocalBackups.label(f)+"  ›",()->prompt(new AlertDialog.Builder(host)
            .setTitle(LocalBackups.label(f)).setItems(new String[]{"核对并预览","删除副本"},(d,i)->{
                if(!host.accessible())return;
                if(i==0){dismiss();host.previewSnapshot(f);return;}
                prompt(new AlertDialog.Builder(host).setTitle("永久删除这份副本？").setNegativeButton("取消",null)
                    .setPositiveButton("删除",(dlg,j)->{
                        if(!host.accessible())return;
                        if(!f.delete())Toast.makeText(host,"副本未删除，可能已被清理",Toast.LENGTH_SHORT).show();
                        render();
                    }));
            })));
    }
}
