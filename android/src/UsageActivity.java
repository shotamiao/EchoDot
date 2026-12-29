package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static me.echodot.presence.UsageLedger.*;

public final class UsageActivity extends Activity {
    private Glass g;
    private LinearLayout body,list;
    private ScrollView scroll;
    private Report data;
    private Glass.Plot plot;
    private int age,range,request,expanded;
    private boolean grouped,visible,grantPending;
    private int filter=-1;
    private AlertDialog dialog;
    private final AppOpsManager.OnOpChangedListener permissions=(op,pkg)->runOnUiThread(()->{
        if(!Foreground.allowed(this)){
            UsageLedger.revoke(this);
            if(visible){conceal();load(Action.READ);}
        }
    });
    private int dp(int x){return g.dp(x);}
    private LinearLayout container(LinearLayout parent,boolean row,int gap){
        LinearLayout l=new LinearLayout(this);l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(gap);
        parent.addView(l,p);return l;
    }
    private LinearLayout card(){
        LinearLayout l=container(body,false,14);
        l.setPadding(dp(17),dp(13),dp(17),dp(13));l.setBackground(g.fill(g.soft,20,0));return l;
    }
    private TextView text(LinearLayout p,String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0,dp(3),0,dp(3));t.setGravity(Gravity.CENTER_VERTICAL);
        p.addView(t,new LinearLayout.LayoutParams(p.getOrientation()==LinearLayout.HORIZONTAL?-2:-1,-2));return t;
    }
    private void grow(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));}
    private TextView button(LinearLayout p,String caption,Runnable run){
        TextView t=text(p,caption,15,g.accent,true);t.setMinHeight(dp(48));t.setMinWidth(dp(48));
        t.setGravity(Gravity.CENTER);t.setPadding(dp(9),0,dp(9),0);t.setBackground(g.touch(0,16));
        t.setOnClickListener(v->run.run());return t;
    }
    private void segment(LinearLayout p,String caption,boolean selected,Runnable run){
        TextView t=button(p,caption,run);grow(t);t.setSelected(selected);
        t.setTextColor(selected?g.accent:g.secondary);t.setBackground(g.touch(selected?g.quiet:0,14));
    }
    private AlertDialog show(AlertDialog.Builder b){
        AlertDialog d=b.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();dialog=d;return d;
    }
    @Override protected void onCreate(Bundle state){
        g=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
        setTheme(g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        range=getSharedPreferences("local_monitor",0).getInt("range",7)==30?30:7;
        grantPending=state!=null&&state.getBoolean("pending");
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(g.base);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(b.left,b.top,b.right,b.bottom);return i;
            });
        }else root.setFitsSystemWindows(true);
        LinearLayout head=container(root,true,0);head.setPadding(dp(8),0,dp(8),0);
        button(head,"返回",this::finish);
        TextView title=text(head,"应用用量",18,g.ink,true);title.setGravity(Gravity.CENTER);grow(title);
        button(head,"刷新",()->load(Action.READ));
        scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body);
        int gap=Math.max(dp(16),(getResources().getDisplayMetrics().widthPixels-dp(600))/2);
        body.setPadding(gap,dp(6),gap,dp(32));setContentView(root);
        try{getSystemService(AppOpsManager.class).startWatchingMode(AppOpsManager.OPSTR_GET_USAGE_STATS,getPackageName(),permissions);}
        catch(RuntimeException ignored){} // Access is also checked before each read.
    }
    @Override protected void onSaveInstanceState(Bundle b){b.putBoolean("pending",grantPending);super.onSaveInstanceState(b);}
    @Override protected void onResume(){
        super.onResume();visible=true;
        boolean start=grantPending&&Foreground.allowed(this);grantPending=false;
        load(start?Action.START:Action.READ);
    }
    private void conceal(){
        request++;data=null;plot=null;list=null;body.removeAllViews();
        if(dialog!=null){dialog.dismiss();dialog=null;}
    }
    @Override protected void onPause(){visible=false;conceal();super.onPause();}
    @Override protected void onDestroy(){
        try{getSystemService(AppOpsManager.class).stopWatchingMode(permissions);}catch(RuntimeException ignored){}
        super.onDestroy();
    }
    private void load(Action action){load(action,"",0,0);}
    private void load(Action action,String id,int group,int limit){
        int seq=++request;
        if(data==null){body.removeAllViews();text(body,"正在读取本机记录…",15,g.secondary,false);}
        UsageLedger.run(this,action,id,group,limit,r->{
            if(!visible||request!=seq||isDestroyed())return;
            if(!Foreground.unlocked(this)){conceal();return;}
            data=r;
            if(action==Action.CLEAR){age=0;filter=-1;expanded=0;}
            draw();
        });
    }
    private void access(boolean start){
        grantPending=start;
        try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));}
        catch(RuntimeException missing){
            try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}
            catch(RuntimeException e){grantPending=false;Toast.makeText(this,"请在系统设置里查找使用情况访问权限",Toast.LENGTH_LONG).show();}
        }
    }
    private void optIn(){
        show(new AlertDialog.Builder(this).setTitle("开启本机应用用量？")
            .setMessage("从开启时开始，打开 EchoDot 时读取系统可用的前台事件。仅在本机保留近 30 天按应用汇总的时长，不保存页面内容。不会开启网站分享，也不会发给 AI。")
            .setNegativeButton("取消",null).setPositiveButton(Foreground.allowed(this)?"开启":"前往授权",(d,i)->{
                if(Foreground.allowed(this))load(Action.START);else access(true);
            }));
    }
    private void clear(){
        show(new AlertDialog.Builder(this).setTitle("清除本机应用用量？")
            .setMessage("删除用量、分组和预算。已开启时从现在重新累计，不回填之前的记录。系统原始数据保持不变。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,i)->load(Action.CLEAR)));
    }
    private String duration(long ms){return Glass.length((int)(ms/1000));}
    private void setRange(int n){
        range=n;age=Math.min(age,range-1);
        getSharedPreferences("local_monitor",0).edit().putInt("range",n).apply();draw();
    }
    private void draw(){
        body.removeAllViews();
        boolean allowed=Foreground.allowed(this);
        if(!data.warning.isEmpty())text(body,data.warning,14,g.warning,false);
        if(!allowed||!data.enabled){
            LinearLayout intro=card();
            text(intro,allowed?"本机统计已暂停":"查看时间花在哪里",22,g.ink,true);
            text(intro,allowed?"已保存的记录仍可查看。重新开启从当前时间开始。":"授权后可查看应用排行、使用趋势和每日预算。用量只保存在这台手机。",15,g.secondary,false);
            TextView b=button(intro,allowed?"开始统计":"授权并开启",this::optIn);b.setBackground(g.touch(g.quiet,18));
        }
        if(allowed){
            LinearLayout chart=card();
            LinearLayout bar=container(chart,true,0);
            segment(bar,"近 7 天",range==7,()->setRange(7));segment(bar,"近 30 天",range==30,()->setRange(30));
            TextView caption=text(chart,"",14,g.secondary,false);
            TextView total=text(chart,"",30,g.ink,true);
            plot=g.new Plot();plot.date=data.today;plot.range=range;
            for(int i=0;i<30;i++)plot.values[i]=(int)(data.total[i]/1000);
            chart.addView(plot,new LinearLayout.LayoutParams(-1,dp(145)));
            LinearLayout dates=container(chart,true,4);
            TextView prev=button(dates,"前一天",()->plot.choose(age+1));
            TextView date=text(dates,"",14,g.ink,true);grow(date);date.setGravity(Gravity.CENTER);
            TextView next=button(dates,"后一天",()->plot.choose(age-1));
            LinearLayout choices=container(body,true,14);
            segment(choices,"应用排行",!grouped,()->{grouped=false;filter=-1;expanded=0;draw();});
            segment(choices,"分组",grouped,()->{grouped=true;filter=-1;expanded=0;draw();});
            list=card();
            plot.selection=()->{
                if(age!=plot.selected)expanded=0;
                age=plot.selected;
                String day=Glass.date(data.today-age)+"  "+Glass.week(data.today-age);
                date.setText(day);caption.setText(age==0?"今天 · 前台使用":day+" · 前台使用");
                total.setText(duration(data.total[age]));plot.setContentDescription(day+"，使用 "+total.getText());
                prev.setEnabled(age<range-1);prev.setAlpha(prev.isEnabled()?1f:.35f);
                next.setEnabled(age>0);next.setAlpha(next.isEnabled()?1f:.35f);ranking();
            };
            plot.choose(age);
            text(body,"分屏时整机时长去重。系统记录可能不完整，统计结果仅供参考。",13,g.secondary,false);
            List<App> budgets=new ArrayList<>();
            for(App a:data.apps.values())if(a.limit>0)budgets.add(a);
            if(!budgets.isEmpty()){
                budgets.sort((a,b)->Long.compare(b.ms[0]*a.limit,a.ms[0]*b.limit));
                LinearLayout limits=card();text(limits,"今日预算",17,g.ink,true);
                for(App a:budgets){
                    long remaining=a.limit*60000L-a.ms[0];
                    TextView b=button(limits,a.name+"  ·  "+(remaining<=0?"已达预算":"剩余 "+duration(remaining)),()->edit(a));
                    b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                    if(remaining<=0)b.setTextColor(g.warning);
                }
            }
        }
        LinearLayout preferences=card();
        text(preferences,"本机与隐私",17,g.ink,true);
        if(data.enabled&&allowed)button(preferences,"暂停统计",()->load(Action.PAUSE));
        button(preferences,"系统使用情况权限",()->access(false));
        button(preferences,"清除用量与预算",this::clear).setTextColor(g.warning);
    }
    private void ranking(){
        list.removeAllViews();
        List<App> apps=new ArrayList<>();
        long[] amounts=new long[GROUPS.length];
        for(App a:data.apps.values()){
            if(a.ms[age]<=0)continue;
            amounts[a.group]+=a.ms[age];
            if(filter<0||filter==a.group)apps.add(a);
        }
        if(grouped){
            List<Integer> groups=new ArrayList<>();
            for(int i=0;i<amounts.length;i++)if(amounts[i]>0)groups.add(i);
            groups.sort((a,b)->Long.compare(amounts[b],amounts[a]));
            for(int index:groups)rank(GROUPS[index],amounts[index],amounts[groups.get(0)],"",false,()->{
                grouped=false;filter=index;expanded=0;draw();
            });
        }else{
            if(filter>=0)button(list,GROUPS[filter]+" · 查看全部",()->{filter=-1;ranking();});
            apps.sort((a,b)->Long.compare(b.ms[age],a.ms[age]));
            for(App app:apps.subList(0,Math.min(apps.size(),10+expanded))){
                boolean over=app.limit>0&&app.ms[age]>=app.limit*60000L;
                String info=GROUPS[app.group]+(app.limit>0?"  ·  "+(over?"已达到 ":"每日 ")+app.limit+" 分钟预算":"");
                rank(app.name,app.ms[age],apps.get(0).ms[age],info,over,()->edit(app));
            }
            if(apps.size()>10+expanded)button(list,"显示更多应用",()->{expanded+=20;ranking();});
        }
        if(apps.isEmpty())text(list,age==0?"还没有记录。使用其他应用后再回来看看。":"这一天暂无记录。",15,g.secondary,false);
    }
    private void rank(String name,long value,long max,String detail,boolean over,Runnable click){
        LinearLayout item=container(list,false,2);item.setPadding(0,dp(7),0,dp(7));
        item.setBackground(g.touch(0,10));item.setOnClickListener(v->click.run());
        LinearLayout line=container(item,true,0);
        TextView title=text(line,name,16,g.ink,true);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);grow(title);
        text(line,duration(value),14,over?g.warning:g.secondary,false);
        if(!detail.isEmpty())text(item,detail,13,over?g.warning:g.secondary,false);
        LinearLayout bar=container(item,true,5);bar.setBackground(g.fill(g.quiet,4,0));
        bar.setWeightSum(1f);View fill=new View(this);fill.setBackground(g.fill(over?g.warning:g.accent,4,0));
        bar.addView(fill,new LinearLayout.LayoutParams(0,dp(5),(float)value/max));
    }
    private void edit(App app){
        LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(22),dp(8),dp(22),dp(8));text(p,app.id,12,g.secondary,false);
        Glass.Plot trend=g.new Plot();trend.range=range;trend.date=data.today;
        for(int i=0;i<range;i++)trend.values[i]=(int)(app.ms[i]/1000);
        p.addView(trend,new LinearLayout.LayoutParams(-1,dp(114)));
        TextView label=text(p,"",14,g.secondary,false);
        trend.selection=()->label.setText(Glass.date(trend.date-trend.selected)+"  ·  "+duration(app.ms[trend.selected]));
        trend.choose(age);
        text(p,"应用分组",14,g.ink,true);
        Spinner group=new Spinner(this);group.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,GROUPS));
        group.setSelection(app.group);p.addView(group,new LinearLayout.LayoutParams(-1,dp(48)));
        text(p,"每日预算（分钟）",14,g.ink,true);
        EditText limit=new EditText(this);limit.setInputType(InputType.TYPE_CLASS_NUMBER);limit.setSaveEnabled(false);
        limit.setHint("留空关闭");if(app.limit>0)limit.setText(""+app.limit);p.addView(limit);
        text(p,"达到预算时在排行中标记，不会阻止使用。",13,g.secondary,false);
        ScrollView wrap=new ScrollView(this);wrap.addView(p);
        AlertDialog d=show(new AlertDialog.Builder(this).setTitle(app.name).setView(wrap).setNegativeButton("取消",null).setPositiveButton("保存",null));
        d.getButton(-1).setOnClickListener(v->{
            int minutes;
            try{minutes=limit.length()==0?0:Integer.parseInt(limit.getText().toString());}
            catch(NumberFormatException e){minutes=-1;}
            if(minutes<0||minutes>1440){limit.setError("请输入 0 至 1440 的整数");return;}
            d.dismiss();load(Action.CONFIGURE,app.id,group.getSelectedItemPosition(),minutes);
        });
    }
}
