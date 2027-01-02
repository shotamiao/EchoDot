package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.time.*;

/** A local inbox. Notification intents never carry record IDs, titles or chat content. */
final class NoticeCenter extends Dialog {
    private final LifeActivity host;
    private final LifeStore db;
    private final Glass g;
    private final SharedPreferences prefs;
    private final ScrollView scroll;
    private final TextView[] segments=new TextView[NoticeCenter.TABS.length];
    private int tab,offset;
    private final LinearLayout list;
    private static final String[] TABS={"已到期","接下来","设置"};

    NoticeCenter(LifeActivity host,LifeStore db,Glass g){
        super(host,g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        this.host=host;this.db=db;this.g=g;prefs=LifeReminder.prefs(host);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=box(false);root.setBackgroundColor(g.base);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else root.setFitsSystemWindows(true);
        root.setOnApplyWindowInsetsListener((v,i)->{
            int x=Math.max(g.dp(16),(v.getWidth()-g.dp(620))/2);
            v.setPadding(x+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop()+g.dp(8),
                x+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        scroll=new ScrollView(host);
        LinearLayout bar=box(true);root.addView(bar);
        flex(bar,text("通知中心",28,g.ink,true));bar.addView(button("完成",this::dismiss));
        LinearLayout tabs=box(true);tabs.setBackground(g.fill(g.rule,15,0));
        int gap=g.dp(3);tabs.setPadding(gap,gap,gap,gap);root.addView(tabs);
        for(int i=0;i<TABS.length;i++){
            final int n=i;
            TextView label=segments[i]=button(TABS[i],()->{tab=n;offset=0;scroll.scrollTo(0,0);render();});
            flex(tabs,label);
        }
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        list=box(false);list.setPadding(0,g.dp(8),0,g.dp(24));scroll.addView(list);
        setContentView(root);
    }
    private LinearLayout box(boolean row){
        LinearLayout b=new LinearLayout(host);b.setOrientation(row?0:1);
        if(row)b.setGravity(Gravity.CENTER_VERTICAL);
        return b;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(host);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(g.dp(4),g.dp(5),g.dp(4),g.dp(5));return t;
    }
    private TextView button(String label,Runnable action){
        TextView t=text(label,15,g.accent,true);t.setGravity(Gravity.CENTER);t.setMinHeight(g.dp(48));
        t.setMinWidth(g.dp(52));t.setBackground(g.touch(0,12));
        t.setOnClickListener(v->{if(host.accessible())action.run();});return t;
    }
    private void flex(LinearLayout b,View v){b.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private LinearLayout group(){
        LinearLayout b=box(false);b.setBackground(g.fill(g.soft,18,0));
        b.setPadding(g.dp(12),g.dp(8),g.dp(12),g.dp(6));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=g.dp(10);
        list.addView(b,p);return b;
    }
    void showSettings(){tab=2;offset=0;scroll.scrollTo(0,0);render();}
    void render(){
        if(!host.accessible())return;
        for(int i=0;i<segments.length;i++){
            boolean active=tab==i;
            segments[i].setTextColor(active?g.ink:g.secondary);
            segments[i].setSelected(active);segments[i].setBackground(g.touch(active?g.soft:0,13));
        }
        list.removeAllViews();
        if(tab==2){settings();return;}
        int count=0;
        try(Cursor c=db.read("mobileList",""+tab,""+offset)){
            while(c.moveToNext()&&++count<=40)item(LifeStore.fields(c));
        }
        if(count==0&&offset>0){offset=0;render();return;}
        if(count==0){
            LinearLayout b=group();
            b.addView(text(tab==0?"暂时没有到期提醒":"没有待触发的提醒",18,g.ink,true));
            b.addView(text(tab==0?"稍后的提醒可以在「接下来」查看。":"打开待办或日程，在「日期与提醒」里选择时间。",15,g.secondary,false));
        }
        if(offset>0)list.addView(button("上一页",()->{offset-=40;render();}));
        if(count>40)list.addView(button("下一页",()->{offset+=40;render();}));
        if(count>0&&tab==0)list.addView(button("清空已到期提醒",()->confirm("清空所有已到期提醒？","保留原记录和稍后的提醒。",()->{
            db.execute("mobileClear");cancelDevices();offset=0;changed();
        })));
    }
    private void changed(){
        host.refresh();
        if(isShowing())render();
    }
    private void showPrivate(AlertDialog.Builder builder){
        AlertDialog d=builder.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }
    private void confirm(String title,String message,Runnable commit){
        showPrivate(new AlertDialog.Builder(host).setTitle(title).setMessage(message).setNegativeButton("取消",null)
            .setPositiveButton("确定",(d,i)->{if(host.accessible())commit.run();}));
    }
    private void cancelDevices(){
        NotificationManager nm=host.getSystemService(NotificationManager.class);
        for(FleetData device:Fleet.rows)nm.cancel("fleet",device.id);
        nm.cancel(61);
    }
    private void dismissItem(String id){
        db.execute("mobileDismiss",id);cancelDevice(id);
    }
    private void cancelDevice(String id){
        NotificationManager nm=host.getSystemService(NotificationManager.class);
        if(id.startsWith("fleet:"))nm.cancel("fleet",Integer.parseInt(id.substring(6)));
        if(id.equals("charge"))nm.cancel(61);
    }
    private void item(String[] r){
        String id=r[0];boolean extra=r[2]==null,checkIn=id.startsWith(CareClock.PREFIX),care=checkIn||id.equals("care"),silent="1".equals(r[4]);
        if(!extra&&Integer.parseInt(r[2])<3&&!host.allowed(PrivateActivity.NOTES)){
            LinearLayout locked=group();
            locked.addView(button("记录已锁定 · 验证后查看",()->host.requireModules(PrivateActivity.NOTES,this::render)));
            return;
        }
        String kind=extra?(care?"陪伴":"设备"):LifeStore.TYPES[Integer.parseInt(r[2])];
        String title=checkIn?"约好的问候":extra?(care?"今天过得怎么样？":"查看设备电量"):r[3];
        if(id.startsWith("fleet:"))for(FleetData device:Fleet.rows)
            if(id.equals("fleet:"+device.id))title=device.name+" · 低电量";
        LocalDateTime at=LocalDateTime.parse(r[1],LifeReminder.FORMAT);
        LocalDate today=LocalDate.now(),date=at.toLocalDate();
        String time=(date.equals(today)?"今天":date.equals(today.plusDays(1))?"明天":date.toString())+"  "+r[1].substring(11);
        LinearLayout b=group(),head=box(true);b.addView(head);
        flex(head,text(kind+(silent?" · 静音":"")+(r[5]!=null?" · 受限":""),13,g.accent,true));
        head.addView(text(time,13,g.secondary,false));
        TextView open=text(title+"  ›",18,g.ink,true);open.setMinHeight(g.dp(46));open.setGravity(Gravity.CENTER_VERTICAL);
        open.setBackground(g.touch(0,10));b.addView(open);
        open.setOnClickListener(v->{
            if(!host.accessible())return;
            if(checkIn){dismiss();host.openCheckIn(id);return;}
            if(extra){dismissItem(id);changed();}
            dismiss();
            if(care)host.openChat();else if(extra)host.devices();else host.openFoundEntry(id,0);
        });
        LinearLayout actions=box(true);b.addView(actions);
        if("3".equals(r[2]))flex(actions,button("完成",()->{
            host.changeTaskCompletion(id,true,this::changed);
        }));
        if(tab==0){
            if(!checkIn)flex(actions,button("稍后",()->showPrivate(new AlertDialog.Builder(host).setTitle("稍后提醒")
                .setItems(new String[]{"10 分钟后","1 小时后","明早 9 点"},(d,n)->{
                    if(!host.accessible())return;
                    LocalDateTime now=LocalDateTime.now();
                    LocalDateTime later=n==2?now.toLocalDate().plusDays(1).atTime(9,0):now.plusMinutes(n==0?10:60);
                    db.execute("mobileSnooze",later.format(LifeReminder.FORMAT),id);cancelDevice(id);changed();
                }))));
            flex(actions,button("忽略",()->{dismissItem(id);changed();}));
        }else flex(actions,button("取消提醒",()->confirm("取消这条提醒？","保留原记录。",()->{
            db.atomic(()->{
                String[] a=db.one(id);
                if(a!=null&&a[9].equals(r[1])){a[9]="";db.save(a);}
                else db.execute("mobileDismiss",id);
            });changed();
        })));
        if(!extra)flex(actions,button(silent?"取消静音":"静音",()->{
            db.execute(silent?"mobileUnmute":"mobileMute",id);changed();
        }));
    }
    private void option(LinearLayout b,String name,boolean value,java.util.function.Consumer<Boolean> save){
        Switch s=new Switch(host);s.setText(name);s.setChecked(value);s.setTextColor(g.ink);s.setTextSize(16);
        s.setMinHeight(g.dp(50));s.setPadding(g.dp(4),0,g.dp(4),0);b.addView(s);
        s.setOnCheckedChangeListener((v,on)->{if(host.accessible()){save.accept(on);changed();}});
    }
    private void time(LinearLayout b,String name,String key,String def){
        String value=prefs.getString(key,def);
        TextView t=button(name+"     "+value+"  ›",()->host.time(value,s->{
            if(!host.accessible())return;
            if((key.equals("from")&&s.equals(prefs.getString("to","08:00")))||
               (key.equals("to")&&s.equals(prefs.getString("from","22:00")))){
                Toast.makeText(host,"开始和结束时间需不同",Toast.LENGTH_SHORT).show();return;
            }
            prefs.edit().putString(key,s).apply();changed();
        }));
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);b.addView(t);
    }
    private void settings(){
        LinearLayout general=group();
        option(general,"生活与陪伴通知",prefs.getBoolean("push",true),on->prefs.edit().putBoolean("push",on).apply());
        option(general,"设备提醒弹窗",prefs.getBoolean("devices",true),on->{
            prefs.edit().putBoolean("devices",on).apply();
            if(!on){cancelDevices();db.execute("mobileQuietDevices");}
        });
        general.addView(text("关闭弹窗或单条静音后，提醒仍会出现在这里。低电量阈值和文案可在设备页设置。",13,g.secondary,false));
        if(!host.getSystemService(NotificationManager.class).areNotificationsEnabled())
            general.addView(text("系统通知已关闭",14,g.warning,true));
        general.addView(button("系统通知权限",()->host.startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,host.getPackageName()))));
        String[] state=db.record("state");
        if(!state[0].isEmpty()){
            LinearLayout sync=group();
            option(sync,"本机接收同步提醒",state[2].equals("1"),on->db.execute("alarmRole",on?"1":"0"));
            sync.addView(text("请只在一台设备开启。受限记录始终由本机提醒。",13,g.secondary,false));
        }
        LinearLayout quiet=group();
        option(quiet,"定时免打扰",prefs.getBoolean("quiet",false),on->prefs.edit().putBoolean("quiet",on).apply());
        if(prefs.getBoolean("quiet",false)){
            time(quiet,"开始","from","22:00");time(quiet,"结束","to","08:00");
            quiet.addView(text("可跨午夜。期间只收进通知中心，结束时合并提示尚未处理的提醒。",13,g.secondary,false));
        }
        LinearLayout care=group();
        option(care,"每日陪伴入口提醒",prefs.getBoolean("care",false),on->prefs.edit().putBoolean("care",on).apply());
        if(prefs.getBoolean("care",false))time(care,"每天","visit","20:00");
        care.addView(text("这里只提醒你打开陪伴。约定某个角色的问候，请在陪伴页打开「主动关心」。",13,g.secondary,false));
    }
}
