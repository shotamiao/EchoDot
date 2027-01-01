package me.echodot.presence;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.content.res.ColorStateList;
import android.app.NotificationManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public final class MainActivity extends PrivateActivity {
    private static final String PROJECT = "https://github.com/shotamiao/EchoDot";
    private SharedPreferences prefs;
    private LocalMonitor local;
    private Glass g;
    private EditText url,key;
    private Button action,theme;
    private TextView brandTitle,iconName;
    private ImageView portrait;
    private final Button[] faces=new Button[AppPortrait.NAMES.length];
    private Button restoreIcon;
    private Switch share,power,headset,record,standby;
    private boolean waitingForAccess,visible;
    private int pendingParts,page,choice,range=7;
    private final int[] positions=new int[4];
    private TextView notificationStatus,usageStatus,fleetSummary;
    private Button lockAction,lockShortcut,moduleAction;
    private Switch quietAlerts;
    private ProgressBar chargeBar;
    private LinearLayout legacy;
    private static final int[] options={Beacon.UPTIME,Beacon.SCREEN,Beacon.LOCK,Beacon.SYNC,
        Beacon.CHARGE,Beacon.FAST,Beacon.LOW,Beacon.LEFT,Beacon.RIGHT,Beacon.CASE};
    private static final String[] labels={"开机时长","屏幕亮灭","锁屏状态","最近成功同步时间",
        "充电状态","快充估算（≥ 15 W）","低电量提示（≤ 20%）","左耳电量","右耳电量","充电盒电量"};
    private final Switch[] details=new Switch[options.length];
    private final Button[] nav=new Button[4];
    private final LinearLayout[] pages=new LinearLayout[4];
    private final String[] icons={"overview","shield","settings","screen"};
    private final String[] tabs={"本机","隐私","设置","设备组"};
    private ScrollView scroller;
    private TextView status,detail,privacy,network,today,heroLabel,syncLine,
        charge,uptime,screen,lock,audio,synced,standbyHint,visibleCount;
    private Button gear,btGrant;
    private DevicePower sensors;
    private final ExecutorService audioWorker=Executors.newSingleThreadExecutor();
    private boolean reading;
    private long lastAudio;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable timer=new Runnable(){
        @Override public void run(){
            if(!visible || page!=0)return;
            local.poll(true);
            main.postDelayed(this,10000);
        }
    };

    private int dp(float n){return g.dp(n);}
    private void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    private LinearLayout box(boolean horizontal){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal)l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private void put(LinearLayout p,View v,int w,int h,float weight,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(w>0?dp(w):w,h>0?dp(h):h,weight);
        lp.topMargin=dp(margin);
        p.addView(v,lp);
    }
    private void add(LinearLayout p,View v,int margin){put(p,v,-1,-2,0,margin);}
    private void grow(LinearLayout p,View v){put(p,v,0,-2,1,0);}
    private LinearLayout row(LinearLayout p,int margin){
        LinearLayout r=box(true);add(p,r,margin);return r;
    }
    private TextView style(TextView t,String s,int size,int color,boolean bold){
        t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }
    private TextView text(String s,int size,int color,boolean bold){
        return style(new TextView(this),s,size,color,bold);
    }
    private TextView label(LinearLayout p,String s,int size,int color,int margin){
        TextView t=text(s,size,color,false);add(p,t,margin);
        t.setLineSpacing(dp(2),1);return t;
    }
    private TextView title(LinearLayout p,String s){
        TextView t=text(s,17,g.ink,true);t.setMinHeight(dp(34));grow(p,t);return t;
    }
    private void symbol(TextView t,String icon,int size,int color){
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(g.icon(icon,size,color),null,null,null);
        t.setCompoundDrawablePadding(dp(7));
    }
    private Button button(String tag,String caption,int size,View.OnClickListener fn){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setTag(tag);b.setAllCaps(false);b.setSaveEnabled(false);
        style(b,caption,size,g.accent,true);b.setGravity(Gravity.CENTER);
        b.setBackground(g.touch(0,18));b.setStateListAnimator(null);
        pad(b,6,5);b.setMinWidth(dp(48));b.setMinimumWidth(dp(48));b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));
        b.setOnClickListener(fn);return b;
    }
    private Button tool(LinearLayout p,String tag,String icon,String desc,View.OnClickListener fn){
        Button b=button(tag,"",14,fn);
        b.setContentDescription(desc);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(g.icon(icon,21,g.accent),null,null,null);
        b.setPadding(dp(13),0,0,0);put(p,b,48,48,0,0);return b;
    }
    private void rule(LinearLayout p,int top){
        View v=new View(this);v.setBackgroundColor(g.rule);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,dp(.7f)));
        lp.topMargin=dp(top);p.addView(v,lp);
    }
    private LinearLayout card(LinearLayout parent,int margin,int kind){
        LinearLayout l=box(false);l.setBackground(g.surface(kind));
        pad(l,18,12);add(parent,l,margin);return l;
    }
    private LinearLayout panel(LinearLayout parent,String header,String icon,int margin){
        LinearLayout l=card(parent,margin,Glass.PANEL);
        TextView h=title(row(l,0),header);symbol(h,icon,21,g.accent);
        return l;
    }
    private TextView value(LinearLayout p,String name,String icon){
        LinearLayout r=row(p,0);r.setMinimumHeight(dp(45));pad(r,0,5);
        TextView t=text(name,14,g.secondary,false);symbol(t,icon,19,g.secondary);
        put(r,t,-2,-2,0,0);
        TextView v=text("",14,g.ink,true);
        v.setPadding(dp(9),0,0,0);v.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        grow(r,v);return v;
    }
    private Switch option(LinearLayout p,String tag,String caption,View.OnClickListener listener){
        Switch b=new Switch(this);b.setTag(tag);
        style(b,caption,15,g.ink,false);
        b.setSwitchPadding(dp(12));b.setMinHeight(dp(50));b.setSwitchMinWidth(dp(47));
        b.setSaveEnabled(false);b.setBackground(g.touch(0,12));
        int[][] states={{android.R.attr.state_checked},{}};
        b.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        b.setTrackTintList(new ColorStateList(states,new int[]{g.pick(0xff239f52,0xff30b956),g.pick(0xffc5c5cc,0xff55555c)}));
        b.setOnClickListener(listener);add(p,b,0);return b;
    }

    @Override protected void onCreate(Bundle state){
        prefs=getSharedPreferences("device",0);
        local=LocalMonitor.get(this);
        choice=local.prefs.getInt("theme",0);
        if(choice<0 || choice>2)choice=0;
        g=new Glass(this,choice);
        if(g.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        if(shielding(this)&&Intent.ACTION_SEND.equals(getIntent().getAction()))
            setIntent(new Intent(this,MainActivity.class).setAction(Intent.ACTION_MAIN));
        super.onCreate(state);
    }
    @Override protected void createPrivate(Bundle state){
        if(prefs.contains("key"))PrivateDevice.load(prefs);
        if(state!=null&&!state.containsKey("page"))state=null;
        if(state==null&&openSharedText(getIntent())){finish();return;}
        // Keep notification and update intents on the original device routes.
        if(state==null && Intent.ACTION_MAIN.equals(getIntent().getAction())){
            startActivity(new Intent(this,LifeActivity.class));
            finish();
            return;
        }
        sensors=new DevicePower(getApplicationContext(),()->{});
        if(state!=null){
            page=state.getInt("page",0);
            pendingParts=state.getInt("requestedParts",0);
            waitingForAccess=state.getBoolean("waitingForAccess");
        }
        range=local.prefs.getInt("range",7)==30?30:7;
        build(state!=null?state.getString("draft",""):prefs.getString("url",""),
            "",state!=null?state.getInt("scroll",0):0);
    }

    private void build(String address,String secret,int offset){
        if(peerKey!=null)lockPeers("已锁定");
        Window win=getWindow();
        win.setStatusBarColor(Build.VERSION.SDK_INT>=30?0:g.base);
        win.setNavigationBarColor(Build.VERSION.SDK_INT>=30?0:g.base);
        if(Build.VERSION.SDK_INT>=29)win.setNavigationBarContrastEnforced(false);
        int flags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if(Build.VERSION.SDK_INT<30)win.getDecorView().setSystemUiVisibility(g.dark?0:flags);
        else {
            win.setDecorFitsSystemWindows(false);
            WindowInsetsController c=win.getDecorView().getWindowInsetsController();
            int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if(c!=null)c.setSystemBarsAppearance(g.dark?0:mask,mask);
        }
        LinearLayout root=box(false);
        root.setBackground(g.surface(Glass.SKY));
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            int left=0,right=0,top=0,bottom=0;
            if(Build.VERSION.SDK_INT>=30){
                Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                left=i.left;right=i.right;top=i.top;bottom=i.bottom;
            }
            int w=v.getWidth()>0?v.getWidth():getResources().getDisplayMetrics().widthPixels;
            int h=Math.max(dp(14),(w-left-right-dp(552))/2);
            v.setPadding(left+h,top+dp(3),right+h,bottom+dp(9));
            return insets;
        });
        int gutter=Math.max(dp(14),(getResources().getDisplayMetrics().widthPixels-dp(552))/2);
        root.setPadding(gutter,dp(3),gutter,dp(9));
        LinearLayout header=row(root,0);pad(header,3,5);
        brandTitle=text("EchoDot",22,g.ink,true);
        brandTitle.setTag("brandTitle");brandTitle.setContentDescription("EchoDot，选择本机图标");
        brandTitle.setMinHeight(dp(48));brandTitle.setOnClickListener(v->choosePortrait());
        grow(header,brandTitle);
        Button life=button("life","今天",14,v->{
            if(getIntent().getBooleanExtra("fromToday",false))finish();
            else startActivity(new Intent(this,LifeActivity.class));
        });
        pad(life,13,5);life.setBackground(g.touch(g.soft,24));put(header,life,-2,-2,0,0);
        put(header,new View(this),dp(6),1,0,0);
        String[] modes={"自动","浅色","深色"};
        theme=button("theme",modes[choice],13,v->{
            choice=(choice+1)%3;local.prefs.edit().putInt("theme",choice).apply();
            g=new Glass(this,choice);
            build(url.getText().toString(),key.getText().toString(),scroller.getScrollY());
        });
        symbol(theme,new String[]{"auto","sun","moon"}[choice],18,g.accent);
        theme.setContentDescription("主题"+modes[choice]+"，切换至"+modes[(choice+1)%3]);
        pad(theme,12,5);theme.setBackground(g.touch(g.soft,25));
        put(header,theme,-2,-2,0,0);
        scroller=new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);scroller.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        put(root,scroller,-1,0,1,0);
        LinearLayout stack=box(false);
        scroller.addView(stack,new ScrollView.LayoutParams(-1,-2));
        for(int i=0;i<4;i++){
            pages[i]=box(false);pages[i].setPadding(0,dp(4),0,dp(5));add(stack,pages[i],0);
            label(pages[i],new String[]{"这台手机","隐私与分享","设置","我的设备"}[i],30,g.ink,0).setTypeface(Typeface.DEFAULT_BOLD);
        }
        home(pages[0]);privacy(pages[1]);settings(pages[2],address,secret);interconnect(pages[3],address);
        LinearLayout dock=row(root,5);dock.setBackground(g.surface(Glass.DOCK));pad(dock,5,5);
        for(int i:new int[]{0,3,1,2}){
            final int j=i;
            Button b=nav[i]=button("tab"+i,tabs[i],13,v->go(j,j==page?0:positions[j]));
            pad(b,3,7);grow(dock,b);
        }
        setContentView(root);
        root.requestFocus();
        go(page,offset);
    }

    private void go(int index,int offset){
        if(page!=index)positions[page]=scroller.getScrollY();
        if(page==3 && index!=3)lockPeers("已锁定");
        page=index;
        if(index==3 && peerUrl.getText().length()==0)peerUrl.setText(url.getText());
        if(page!=2 && key!=null){
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(key.getWindowToken(),0);
            url.clearFocus();key.clearFocus();
        }
        for(int i=0;i<4;i++){
            boolean active=page==i;
            pages[i].setVisibility(active?View.VISIBLE:View.GONE);
            Button b=nav[i];int color=active?g.accent:g.secondary;
            b.setSelected(active);b.setTextColor(color);b.setBackground(g.touch(active?g.quiet:0,25));
            b.setCompoundDrawablesRelativeWithIntrinsicBounds(null,g.icon(icons[i],20,color),null,null);
            b.setCompoundDrawablePadding(dp(2));
        }
        main.removeCallbacks(timer);
        if(visible && page==0)timer.run();else render();
        scroller.post(()->{if(page==index)scroller.scrollTo(0,offset);});
    }

    private void usage(){startActivity(new Intent(this,UsageActivity.class));}
    private Button shortcut(LinearLayout p,String tag,String name,String icon,Runnable run){
        Button b=button(tag,name,16,v->run.run());b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        b.setTypeface(Typeface.DEFAULT);b.setTextColor(g.ink);pad(b,1,8);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(g.icon(icon,21,g.accent),null,g.icon("next",16,g.secondary),null);
        b.setCompoundDrawablePadding(dp(10));add(p,b,0);return b;
    }
    private void systemSettings(String action){
        Intent intent=new Intent(action);
        if(Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(action))
            intent.setData(android.net.Uri.fromParts("package",getPackageName(),null));
        else intent.putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
        try{startActivity(intent);}catch(RuntimeException e){message("请在系统设置中打开 EchoDot 的应用信息");}
    }
    private void notifications(){
        if(Build.VERSION.SDK_INT>=33&&!getSystemService(NotificationManager.class).areNotificationsEnabled()
            &&!prefs.getBoolean("askedNotifications",false)){askNotifications();return;}
        systemSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
    }
    private void jump(int index,String tag){
        go(index,0);
        scroller.post(()->{
            if(index!=page)return;
            View target=pages[index].findViewWithTag(tag);
            if(target==null||!target.isShown())return;
            Rect bounds=new Rect();target.getDrawingRect(bounds);
            scroller.offsetDescendantRectToMyCoords(target,bounds);
            scroller.scrollTo(0,Math.max(0,bounds.top-dp(74)));
            target.setPressed(true);target.postDelayed(()->target.setPressed(false),350);
        });
    }
    private void searchOptions(){
        // Index fixed destinations only. Never index private names, values, keys or messages.
        String[][] destinations={
            {"应用锁与立即锁定","2","appLock"},{"模块锁、聊天、日记、记忆、备份、图片与附件、财务与账本","2","moduleLock"},{"隐私模式、借出手机","2","privacyMode"},{"隐藏通知与桌面组件预览","2","quietAlerts"},
            {"应用用量、排行与每日预算","0","usage"},{"蓝牙耳机与电量","0","headsetState"},
            {"设备组、同步密码与低电提醒","3","fleetPanel"},{"私人空间与后台在线","3","space9"},
            {"旧版互联与只读密钥","3","legacy"},{"隐身与自动暂离","1","invisible"},
            {"当前应用与网站分享","1","share"},{"应用规则与访客预览","1","rules"},
            {"公开电量与充电状态","1","power"},{"关闭所有可选分享","1","unshare"},
            {"通知权限与弹窗","2","notifications"},{"系统应用权限","2","appSettings"},
            {"个人网站、服务地址与同步","2","address"},{"本机联网统计与清除","2","record"},
            {"外观、浅色与深色主题","2","appearance"},{"应用图标与桌面快捷方式","2","portrait"},
            {"检查更新与安装","2","daily"},{"配置导入与导出","2","exportPrefs"}
        };
        LinearLayout box=box(false);pad(box,18,8);
        EditText query=field(box,"搜索设置","例如 低电、预算、隐身","",false);
        query.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        ScrollView view=new ScrollView(this);LinearLayout results=box(false);view.addView(results);
        put(box,view,-1,Math.min(370,getResources().getConfiguration().screenHeightDp/2),0,4);
        AlertDialog d=dialog().setView(box).setNegativeButton("关闭",null).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Runnable filter=()->{
            String word=query.getText().toString().trim();
            results.removeAllViews();
            for(String[] item:destinations){
                if(!item[0].contains(word))continue;
                int index=Integer.parseInt(item[1]);
                shortcut(results,"to_"+item[2],item[0],icons[index],()->{
                    d.dismiss();
                    if("usage".equals(item[2]))usage();else jump(index,item[2]);
                });
            }
            if(results.getChildCount()==0)label(results,"没有匹配的设置",15,g.secondary,14);
            view.scrollTo(0,0);
        };
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){filter.run();}
        });
        filter.run();d.show();
        Window w=d.getWindow();w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.setLayout(Math.min(dp(560),getResources().getDisplayMetrics().widthPixels),-2);
        query.requestFocus();
    }
    private void home(LinearLayout p){
        LinearLayout hero=card(p,0,Glass.HERO);
        hero.setPadding(dp(19),dp(15),dp(15),dp(3));
        LinearLayout r=row(hero,0);
        TextView identity=text(Build.MODEL,15,g.ink,true);identity.setSingleLine(true);
        identity.setEllipsize(android.text.TextUtils.TruncateAt.END);symbol(identity,"phone",20,g.accent);
        grow(r,identity);
        network=text("",13,g.green,true);network.setBackground(g.fill(g.soft,18,0));pad(network,9,5);
        put(r,network,-2,-2,0,0);
        heroLabel=label(hero,"电池电量",14,g.secondary,12);
        today=label(hero,"",40,g.ink,1);today.setTypeface(Typeface.DEFAULT_BOLD);today.setTag("today");
        chargeBar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        chargeBar.setMax(100);chargeBar.setProgressBackgroundTintList(ColorStateList.valueOf(g.rule));
        put(hero,chargeBar,-1,12,0,7);
        rule(hero,13);
        r=row(hero,0);
        syncLine=text("",13,g.secondary,false);symbol(syncLine,"cloud",18,g.secondary);grow(r,syncLine);
        gear=button("connect","连接网站",13,v->jump(2,"address"));
        gear.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,g.icon("next",15,g.accent),null);
        put(r,gear,-2,-2,0,0);

        LinearLayout shortcuts=card(p,12,Glass.PANEL);
        shortcut(shortcuts,"usage","应用用量与预算","clock",this::usage);
        rule(shortcuts,0);
        fleetSummary=shortcut(shortcuts,"fleetShortcut","我的设备","screen",()->go(3,0));
        rule(shortcuts,0);
        shortcut(shortcuts,"privacyShortcut","网站公开范围","shield",()->go(1,0));

        LinearLayout device=card(p,12,Glass.PANEL);
        device.setPadding(dp(18),dp(5),dp(15),dp(12));
        r=row(device,0);title(r,"设备详情");
        tool(r,"refresh","refresh","刷新设备详情",v->{
            lastAudio=0;local.poll(true);
            Toast.makeText(this,"已刷新本机数据",Toast.LENGTH_SHORT).show();
        });
        charge=value(device,"手机电量","battery");rule(device,0);
        uptime=value(device,"开机时长","clock");rule(device,0);
        screen=value(device,"屏幕状态","screen");rule(device,0);
        lock=value(device,"锁屏状态","lock");rule(device,0);
        audio=value(device,"蓝牙耳机","audio");audio.setTag("headsetState");
        btGrant=button("listen","允许读取已连接的耳机",14,v->{
            if(Build.VERSION.SDK_INT>=31)requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},4);
        });
        btGrant.setBackground(g.touch(g.quiet,15));add(device,btGrant,1);
        rule(device,7);synced=value(device,"最近成功同步","cloud");
    }

    private void privacy(LinearLayout p){
        LinearLayout overview=panel(p,"网站公开范围","shield",9);
        visibleCount=label(overview,"",15,g.accent,6);visibleCount.setTypeface(Typeface.DEFAULT_BOLD);
        label(overview,"网站可显示在线状态、最后在线和时间轴。下方开关只控制网站可选内容。应用用量与预算仅在本机保存。",13,g.secondary,8);
        shortcut(overview,"usagePrivacy","本机用量与授权","clock",this::usage);
        smartPanel(p);
        LinearLayout sys=panel(p,"使用状态","phone",12);
        share=option(sys,"share","当前应用名",v->changeShare());
        privacy=label(sys,"",13,g.secondary,0);
        rule(sys,10);
        for(int i=0;i<4;i++)detailSwitch(sys,i);
        LinearLayout battery=panel(p,"手机电池","battery",12);
        power=option(battery,"power","电量百分比",v->saveChoice("power",power.isChecked()));
        for(int i=4;i<7;i++)detailSwitch(battery,i);
        LinearLayout phones=panel(p,"蓝牙耳机","audio",12);
        headset=option(phones,"headset","连接状态与总电量",v->{
            if(!headset.isChecked() || DevicePower.allowed(this)){
                saveChoice("headset",headset.isChecked());return;
            }
            headset.setChecked(false);
            if(Build.VERSION.SDK_INT>=31)requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},2);
        });
        for(int i=7;i<options.length;i++)detailSwitch(phones,i);
        label(phones,"仅在硬件提供相应读数时显示。不会上传耳机名称或地址。",13,g.secondary,5);
        Button close=button("unshare","关闭所有可选分享",14,v->dialog()
            .setTitle("关闭全部可选分享？").setMessage("同时停止私有互联读数。保留基础在线状态和已有的在线记录。")
            .setNegativeButton("取消",null).setPositiveButton("关闭分享",(d,k)->{
                prefs.edit().putBoolean("power",false).putBoolean("share",false).putBoolean("headset",false).putBoolean("peerPower",false).putInt("away",0).apply();
                saveFields(0);
            }).show());
        add(p,close,8);
    }
    private void detailSwitch(LinearLayout p,int index){
        int bit=options[index];
        details[index]=option(p,"detail_"+bit,labels[index],v->{
            int flags=DevicePower.fields(prefs);
            if(!details[index].isChecked()){saveFields(flags&~bit);return;}
            if((bit&Beacon.AUDIO)!=0 && !DevicePower.allowed(this) && Build.VERSION.SDK_INT>=31){
                details[index].setChecked(false);pendingParts=bit;
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},3);
            }else saveFields(flags|bit);
        });
    }
    private AlertDialog.Builder dialog(){
        return new AlertDialog.Builder(this,g.dark?android.R.style.Theme_Material_Dialog_Alert:
            android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private EditText field(LinearLayout parent,String caption,String hint,String value,boolean secret){
        TextView l=label(parent,caption,14,g.ink,15);
        EditText v=new EditText(this);
        v.setTag(secret?"key":"address");v.setId(View.generateViewId());l.setLabelFor(v.getId());
        v.setHint(hint);v.setHintTextColor(g.secondary);v.setTextColor(g.ink);v.setTextSize(15);
        v.setSingleLine(true);
        v.setInputType(InputType.TYPE_CLASS_TEXT | (secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:
            InputType.TYPE_TEXT_VARIATION_URI) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        v.setSaveEnabled(false);
        v.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|
            (secret?android.view.inputmethod.EditorInfo.IME_ACTION_DONE:android.view.inputmethod.EditorInfo.IME_ACTION_NEXT));
        v.setBackground(g.touch(g.base,14));pad(v,13,10);v.setMinHeight(dp(49));
        v.setText(value);add(parent,v,6);return v;
    }
    private void settings(LinearLayout p,String address,String secret){
        Button search=button("searchOptions","搜索设置、提醒或权限",15,v->searchOptions());
        search.setGravity(Gravity.CENTER_VERTICAL);search.setTextColor(g.secondary);
        search.setBackground(g.touch(g.soft,15));pad(search,14,8);add(p,search,9);
        LinearLayout appearance=panel(p,"外观","sun",14);
        LinearLayout modes=row(appearance,4);modes.setTag("appearance");
        String[] names={"跟随系统","浅色","深色"};
        for(int i=0;i<names.length;i++){
            final int index=i;
            Button option=button("appearance"+i,names[i],14,v->{
                if(index==choice)return;
                choice=index;local.prefs.edit().putInt("theme",choice).apply();g=new Glass(this,choice);
                build(url.getText().toString(),key.getText().toString(),scroller.getScrollY());
            });
            option.setSelected(i==choice);option.setBackground(g.touch(i==choice?g.quiet:0,14));grow(modes,option);
        }
        LinearLayout security=panel(p,"私人空间","lock",14);
        shortcut(security,"privacyMode","开启隐私模式","shield",this::enterShield);
        label(security,"借出手机时隐藏回响和通知详情。退出需验证手机锁屏密码，原有同步与分享设置不变。",13,g.secondary,0);
        rule(security,6);
        lockAction=shortcut(security,"appLock","应用锁","lock",this::changeLock);
        moduleAction=shortcut(security,"moduleLock","单独锁定","lock",this::moduleSettings);
        lockShortcut=shortcut(security,"lockNow","立即锁定","shield",this::lockNow);
        rule(security,0);
        quietAlerts=option(security,"quietAlerts","隐藏通知和组件详情",v->{
            quiet(this,quietAlerts.isChecked());privacyChanged();
        });
        label(security,"离开应用或熄屏后重新验证。启用任一锁后隐藏通知与组件详情。模块锁只限制本机访问，不会停止同步。",13,g.secondary,4);
        privacyChanged();
        LinearLayout controls=panel(p,"通知与权限","shield",14);
        notificationStatus=shortcut(controls,"notifications","通知", "settings",this::notifications);
        rule(controls,0);
        usageStatus=shortcut(controls,"access","应用用量","clock",this::usage);
        rule(controls,0);
        shortcut(controls,"appSettings","系统应用权限","lock",()->systemSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
        LinearLayout l=panel(p,"个人网站同步","cloud",12);
        status=label(l,"",15,g.accent,6);status.setTypeface(Typeface.DEFAULT_BOLD);
        detail=label(l,"",13,g.secondary,4);
        url=field(l,"服务地址","https://status.example.com",address,false);
        key=field(l,"本机密钥",prefs.contains("statusCipher")?"已加密保存 · 留空沿用":"粘贴 24 位手机密钥",secret,true);
        action=button("toggle","",15,v->toggle());add(l,action,13);
        Switch boot=option(l,"boot","开机解锁后恢复同步",
            v->prefs.edit().putBoolean("boot",((Switch)v).isChecked()).apply());
        boot.setChecked(prefs.getBoolean("boot",true));

        l=panel(p,"本机联网统计","clock",12);
        record=option(l,"record","记录本机联网时长",v->{
            boolean on=record.isChecked();
            if(!on)stopService(new Intent(this,LocalStandby.class));
            local.enable(on);render();
        });
        standby=option(l,"standby","仅本机后台统计",v->{
            Intent i=new Intent(this,LocalStandby.class);
            if(standby.isChecked()){
                try{
                    startForegroundService(i);
                    askNotifications();
                }catch(IllegalStateException | SecurityException denied){
                    Toast.makeText(this,"系统不允许启动，请检查后台运行限制。",Toast.LENGTH_LONG).show();
                }
            }else stopService(i);
            render();
        });
        standbyHint=label(l,"",13,g.secondary,2);
        label(l,"按北京时间保存最近 30 天的每日联网秒数，不保留应用历史。未运行、长时间休眠或网络状态未知时不补算。",13,g.secondary,8);
        rule(l,12);
        Button wipe=button("clear","清除本机统计",14,v->dialog().setTitle("清除本机统计？")
            .setMessage("删除这台手机上的每日联网时长，无法撤销。网站记录和同步设置不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("确认清除",(d,k)->{
                local.clear();render();
                Toast.makeText(this,"已清除本机统计",Toast.LENGTH_SHORT).show();
            }).show());
        wipe.setTextColor(g.warning);add(l,wipe,2);
        l=card(p,12,Glass.PANEL);
        LinearLayout face=row(l,2);
        portrait=new ImageView(this);portrait.setContentDescription("当前图标");portrait.setTag("portrait");
        put(face,portrait,68,68,0,0);
        LinearLayout nameBox=box(false);pad(nameBox,14,0);grow(face,nameBox);
        iconName=text("",17,g.ink,true);add(nameBox,iconName,0);
        label(nameBox,"应用内与桌面组件",13,g.secondary,4);
        LinearLayout gallery=row(l,12);
        int tile=getResources().getConfiguration().screenWidthDp<360?40:46;
        for(int i=0;i<faces.length;i++){
            final int index=i;
            Button b=button("face"+i,AppPortrait.NAMES[i],12,v->confirmFace(index));
            android.graphics.drawable.BitmapDrawable icon=new android.graphics.drawable.BitmapDrawable(
                getResources(),AppPortrait.rounded(AppPortrait.face(this,i),dp(tile)));
            icon.setBounds(0,0,dp(tile),dp(tile));
            b.setCompoundDrawablesRelative(null,icon,null,null);
            b.setCompoundDrawablePadding(dp(5));pad(b,1,8);
            b.setContentDescription("预览"+AppPortrait.NAMES[i]+"图标");
            faces[i]=b;grow(gallery,b);
        }
        LinearLayout actions=row(l,10);
        Button choose=button("pickIcon","选择图片",14,v->choosePortrait());
        choose.setBackground(g.touch(g.quiet,15));grow(actions,choose);
        restoreIcon=button("restoreIcon","恢复默认",14,v->confirmPortrait(null));
        grow(actions,restoreIcon);
        selector(l,"pinIcon",v->{
            if(!AppPortrait.pin(this))message("当前桌面不支持添加快捷方式");
        }).setText("添加到桌面");
        label(l,"点图标预览。应用列表保留小铃，桌面快捷方式可用所选图标。",13,g.secondary,8);
        refreshPortrait();
        l=panel(p,"更新与迁移","settings",12);
        Switch daily=option(l,"daily","每天检查 GitHub 正式版",v->{
            boolean on=((Switch)v).isChecked();
            Updater.prefs(this).edit().putBoolean("daily",on).apply();
            if(on){askNotifications();Updater.daily(getApplicationContext());}
        });
        daily.setChecked(Updater.prefs(this).getBoolean("daily",true));
        label(l,"下载和安装分别确认。配置文件只包含主题、统计范围、应用级别与规则。",13,g.secondary,6);
        updateAction=selector(l,"checkUpdate",v->Updater.check(this,this));
        selector(l,"exportPrefs",v->dialog().setTitle("导出通用配置？")
            .setMessage("规则可能含有应用名称。请将文件保存在可信位置。不会导出服务地址、密钥或在线记录。")
            .setPositiveButton("选取位置",(d,k)->chooseSettings(true)).setNegativeButton("取消",null).show()).setText("导出配置");
        selector(l,"importPrefs",v->chooseSettings(false)).setText("导入配置");
        label(l,"桌面长按空白处，选择小组件 → EchoDot，即可添加本机状态。",13,g.secondary,10);
        Button project=button("project","EchoDot v0.15   ·   开发者 shotamiao   ·   GitHub ↗",13,v->{
            try{
                startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(PROJECT)));
            }catch(ActivityNotFoundException | SecurityException unavailable){
                TextView link=text(PROJECT,14,g.ink,false);link.setTextIsSelectable(true);pad(link,24,16);
                dialog().setTitle("EchoDot · 开发者 shotamiao").setView(link).setPositiveButton("关闭",null).show();
            }
        });
        add(p,project,8);
    }

    private void refreshPortrait(){
        Bitmap image=AppPortrait.read(this);
        android.graphics.drawable.BitmapDrawable mark=new android.graphics.drawable.BitmapDrawable(
            getResources(),AppPortrait.rounded(image,dp(37)));
        mark.setBounds(0,0,dp(37),dp(37));
        brandTitle.setCompoundDrawablesRelative(mark,null,null,null);brandTitle.setCompoundDrawablePadding(dp(9));
        portrait.setImageBitmap(AppPortrait.rounded(image,dp(68)));
        int index=AppPortrait.selected(this);
        iconName.setText(index<0?"自定义图标":AppPortrait.NAMES[index]+(index==0?"  ·  默认图标":"  ·  内置图标"));
        for(int i=0;i<faces.length;i++){
            Button b=faces[i];
            b.setSelected(i==index);
            b.setBackground(i==index?g.fill(g.quiet,16,g.accent):g.touch(0,16));
            b.setTextColor(i==index?g.accent:g.secondary);
        }
        restoreIcon.setEnabled(index!=0);restoreIcon.setAlpha(index!=0?1f:.55f);
    }
    private static final int PICK_PORTRAIT=603;
    private void choosePortrait(){
        Intent open=new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
            .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/png","image/jpeg"})
            .putExtra(Intent.EXTRA_LOCAL_ONLY,true).addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(open,PICK_PORTRAIT);}
        catch(RuntimeException denied){message("无法打开图片选择器");}
    }
    private void confirmFace(int id){confirmChoice(AppPortrait.face(this,id),id);}
    private void confirmPortrait(Bitmap candidate){
        if(candidate==null)confirmFace(0);
        else confirmChoice(candidate,-1);
    }
    private void confirmChoice(Bitmap candidate,int id){
        if(isFinishing() || isDestroyed())return;
        ImageView sample=new ImageView(this);sample.setAdjustViewBounds(true);sample.setPadding(0,dp(18),0,dp(6));
        sample.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        sample.setImageBitmap(AppPortrait.rounded(candidate,dp(116)));
        String note=id<0?"已居中裁方。只保存缩略图，不上传或导出。":
            AppPortrait.custom(this)?"应用后将删除本机保存的自选缩略图。":"同步更换应用内图标与桌面组件。";
        dialog().setTitle(id<0?"使用这张图标？":"使用「"+AppPortrait.NAMES[id]+"」？")
            .setMessage(note)
            .setView(sample).setNegativeButton("取消",null)
            .setPositiveButton(id==0?"恢复默认":"应用",(d,k)->{
                boolean ok=id<0?AppPortrait.save(this,candidate):AppPortrait.choose(this,id);
                if(!ok){message("保存失败，原图标已保留");return;}
                refreshPortrait();AppPortrait.refresh(this);
            }).show();
    }
    private Button updateAction;
    private Switch alertSwitch,spaceBackground;
    private TextView alertStatus;
    private void chooseSettings(boolean save){
        Intent i=new Intent(save?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(save?"text/plain":"*/*");
        if(save)i.putExtra(Intent.EXTRA_TITLE,"EchoDot-settings.txt");
        try{startActivityForResult(i,save?601:602);}catch(RuntimeException e){message("无法打开系统文件选择器");}
    }
    private void message(String s){if(!shielding(this))Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void resultPrivate(int code,int result,Intent intent){
        if(code==PICK_PORTRAIT){
            if(result!=RESULT_OK || intent==null || intent.getData()==null)return;
            android.net.Uri target=intent.getData();
            audioWorker.execute(()->{
                try{
                    Bitmap image=AppPortrait.decode(this,target);
                    runOnUiThread(()->confirmPortrait(image));
                }catch(java.io.IOException|RuntimeException e){
                    runOnUiThread(()->message("无法读取图片，请选择较小的 PNG 或 JPG"));
                }
            });
            return;
        }
        if((code!=601 && code!=602) || result!=RESULT_OK || intent==null || intent.getData()==null)return;
        android.net.Uri target=intent.getData();
        if(!"content".equals(target.getScheme())){message("请选择系统文档");return;}
        Portable p=new Portable(choice,local.prefs.getInt("range",7)==30?30:7,prefs.getInt("mode",1),prefs.getString("rules",""));
        audioWorker.execute(()->{
            try{
                if(code==601){
                    if(Portable.decode(p.encode())==null)throw new java.io.IOException();
                    try(java.io.OutputStream out=getContentResolver().openOutputStream(target,"wt")){
                        out.write(p.encode().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    runOnUiThread(()->message("已导出通用配置"));return;
                }
                byte[] buf=new byte[8193];int n=0;
                try(java.io.InputStream in=getContentResolver().openInputStream(target)){
                    int len;
                    while(n<buf.length && (len=in.read(buf,n,buf.length-n))>0)n+=len;
                }
                if(n==buf.length)throw new java.io.IOException();
                String body=java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(buf,0,n)).toString();
                Portable x=Portable.decode(body);
                if(x==null)throw new java.io.IOException();
                runOnUiThread(()->previewSettings(x));
            }catch(Exception e){runOnUiThread(()->message("无法读写配置或格式不正确，原设置已保留"));}
        });
    }
    private void previewSettings(Portable x){
        if(isFinishing() || isDestroyed())return;
        if(Pulse.active || prefs.getBoolean("enabled",false)){message("请暂停网站同步后再导入");return;}
        dialog().setTitle("确认覆盖通用配置？")
            .setMessage(new String[]{"自动","浅色","深色"}[x.theme]+"主题  ·  "+x.range+" 天  ·  "+MODES[x.mode]+
                "\n导入后应用分享保持关闭。服务地址、密钥、暂离设置与本机记录保留。\n\n"+(x.rules.isEmpty()?"无应用规则":x.rules))
            .setNegativeButton("取消",null).setPositiveButton("导入",(d,k)->{
                if(Pulse.active || prefs.getBoolean("enabled",false))return;
                prefs.edit().putBoolean("share",false).putInt("mode",x.mode).putString("rules",x.rules).apply();
                choice=x.theme;range=x.range;
                local.prefs.edit().putInt("theme",choice).putInt("range",range).apply();
                g=new Glass(this,choice);build(url.getText().toString(),key.getText().toString(),0);message("配置已导入");
            }).show();
    }
    private static final String[] MODES={"原名","智能分类","仅白名单","始终隐身"};
    private static final int[] AFTER={0,1,5,10,15,30};
    private static final String[] AWAY={"不公开暂离","1 分钟","5 分钟","10 分钟","15 分钟","30 分钟"};
    private Button modeButton,awayButton,hideButton;
    private EditText peerKey,peerUrl;
    private Switch peerSwitch;
    private TextView peerMessage;
    private LinearLayout peerList;
    private Button readPeers;
    private int peerGeneration;
    private final Runnable expirePeers=()->lockPeers("快照已过期，请重新读取");
    private final Runnable refreshPolicy=()->{if(visible)render();};
    private void policyChanged(){
        if(Pulse.active && !Pulse.stopping)startService(new Intent(this,Pulse.class).setAction(Pulse.CHANGE));
        render();
    }
    private Button selector(LinearLayout p,String tag,View.OnClickListener fn){
        Button b=button(tag,"",14,fn);
        b.setBackground(g.touch(g.quiet,16));
        b.setGravity(Gravity.CENTER_VERTICAL);
        pad(b,13,8);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,g.icon("next",18,g.accent),null);
        add(p,b,7);return b;
    }
    private void smartPanel(LinearLayout p){
        LinearLayout smart=panel(p,"智能状态","shield",12);
        modeButton=selector(smart,"mode",v->dialog().setTitle("默认应用规则")
            .setItems(MODES,(d,i)->{
                prefs.edit().putInt("mode",i).apply();policyChanged();
            }).show());
        selector(smart,"rules",v->editRules()).setText("应用规则与访客预览");
        label(smart,"开启下方“当前应用名”后生效。分类不明、银行和密码类应用默认隐藏。始终隐身会停止公开本机和互联读数。",13,g.secondary,8);
        awayButton=selector(smart,"away",v->dialog().setTitle("锁屏或熄屏多久后公开暂离")
            .setItems(AWAY,(d,i)->{prefs.edit().putInt("away",AFTER[i]).apply();policyChanged();}).show());
        hideButton=selector(smart,"invisible",v->{
            if(prefs.getLong("invisibleUntil",0)>System.currentTimeMillis()){
                prefs.edit().remove("invisibleUntil").apply();policyChanged();return;
            }
            dialog().setTitle("本机临时隐身").setItems(new String[]{"15 分钟","1 小时","3 小时"},(d,i)->{
                long until=System.currentTimeMillis()+new int[]{15,60,180}[i]*60000L;
                prefs.edit().putLong("invisibleUntil",until).apply();policyChanged();
            }).show();
        });
    }
    private void editRules(){
        LinearLayout content=box(false);
        content.setBackgroundColor(g.base);pad(content,18,14);
        label(content,"一行一条，按应用全名匹配。支持原名、分类、隐藏、隐身或以“正在”开头的短句。",13,g.secondary,0);
        EditText input=field(content,"本机规则","微信=隐藏\nChrome=分类\n网易云音乐=正在休息",prefs.getString("rules",""),false);
        input.setTag("policyText");
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(false);input.setMinLines(4);input.setMaxLines(7);input.setGravity(Gravity.TOP);
        EditText sample=field(content,"试一试（不会保存）","输入应用名，例如 Chrome","",false);
        sample.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        sample.setTag("sample");
        TextView result=label(content,"",14,g.accent,6);
        Button preview=button("tryRule","预览规则",14,v->{
            String name=sample.getText().toString().trim();
            String rules=input.getText().toString();
            if(AppPolicy.parse(rules)==null){result.setText("请检查重复名称或不支持的规则");return;}
            if(name.isEmpty()){result.setText("请先填写一个应用名");return;}
            String shown=AppPolicy.decide(name,"",prefs.getInt("mode",1),rules);
            result.setText(shown==null?"隐身":shown.isEmpty()?"仅显示在线状态":shown);
        });add(content,preview,0);
        ScrollView pane=new ScrollView(this);pane.addView(content);
        AlertDialog d=dialog().setTitle("应用规则").setView(pane).setNegativeButton("取消",null)
            .setPositiveButton("保存",null).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String rules=input.getText().toString();
            if(AppPolicy.parse(rules)==null){input.setError("请检查格式或重名，最多 40 行，每条自定义短句最多 20 字。");return;}
            prefs.edit().putString("rules",rules).apply();d.dismiss();policyChanged();
        });
    }
    private LinearLayout fleetPanel;
    private final Runnable fleetClock=new Runnable(){
        @Override public void run(){
            if(!visible)return;
            Fleet.tick(MainActivity.this);
            if(page==3)drawFleet();
            main.postDelayed(this,Fleet.busy?1500:30000);
        }
    };
    private void fleetSend(char[] pass,String command){
        if(!Fleet.request(this,pass,command,()->{
            if(!isDestroyed()&&!isFinishing()){render();message(Fleet.status);}
        }))message("正在更新或处于隐身状态，请稍后再试");
        drawFleet();
    }
    private void fleetLogin(){
        LinearLayout l=box(false);pad(l,20,12);
        label(l,"电脑和手机使用同一个设备密码。仅同步在线状态、电量、供电和提醒规则。",14,g.secondary,0);
        EditText key=field(l,"设备同步密码","20 至 128 位","",true);
        label(l,"devices.shotamiao.online",13,g.secondary,8);
        AlertDialog d=dialog().setTitle("加入多设备同步").setView(l).setNegativeButton("取消",null).setPositiveButton("加入同步",null).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.setOnDismissListener(x->key.setText(""));d.show();
        d.getButton(-1).setOnClickListener(v->{
            int n=Character.codePointCount(key.getText(),0,key.length());
            if(n<20||n>128){key.setError("请输入服务端设置的设备密码");return;}
            char[] pass=new char[key.length()];key.getText().getChars(0,key.length(),pass,0);
            d.dismiss();fleetSend(pass,null);
        });
    }
    private void fleetRule(FleetData r){
        LinearLayout l=box(false);pad(l,20,10);
        label(l,r.label(Math.max(0,(SystemClock.elapsedRealtime()-Fleet.sample)/1000)),14,g.secondary,4);
        EditText threshold=field(l,"电量低于多少时提醒（%）","1 到 100，0 为关闭",String.valueOf(r.limit),false);
        threshold.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout presets=row(l,4);
        for(int n:new int[]{0,10,20,30}){
            Button b=button("limit"+n,n==0?"关闭":n+"%",14,v->{threshold.setText(""+n);threshold.setSelection(threshold.length());});
            grow(presets,b);
        }
        EditText text=field(l,"弹窗内容","请及时充电",r.text,false);
        text.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);text.setSingleLine(true);
        TextView preview=label(l,"",14,g.ink,10);
        preview.setBackground(g.fill(g.quiet,16,0));pad(preview,14,10);
        android.text.TextWatcher update=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){
                String n=threshold.getText().toString(),message=text.getText().toString().trim();
                preview.setText(!n.matches("100|[1-9][0-9]?")?"提醒已关闭或阈值无效":
                    r.name+"  ·  低于 "+n+"%\n"+(message.isEmpty()?"请及时充电":message));
            }
        };
        threshold.addTextChangedListener(update);text.addTextChangedListener(update);update.afterTextChanged(null);
        label(l,"设为 0 关闭提醒。规则同步给同组设备，充电或离线时不提醒。",13,g.secondary,8);
        ScrollView pane=new ScrollView(this);pane.addView(l);
        AlertDialog d=dialog().setTitle("低电量提醒").setView(pane).setPositiveButton("保存规则",null).setNegativeButton("取消",null).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
        d.getButton(-1).setOnClickListener(v->{
            if(Fleet.busy||Fleet.hidden(this)){message("请等同步完成或退出隐身后再保存");return;}
            FleetData current=null;
            for(FleetData row:Fleet.rows)if(row.id==r.id)current=row;
            if(current==null||current.limit!=r.limit||!current.text.equals(r.text)){
                message("设备或规则已变动，请刷新后重新打开");return;
            }
            String n=threshold.getText().toString(),s=text.getText().toString().trim();
            if(!n.matches("100|[1-9]?\\d")){threshold.setError("请输入 0 至 100 的整数");return;}
            if(s.length()>80||s.matches("(?s).*[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}].*")){text.setError("请输入 80 字以内的单行文字");return;}
            d.dismiss();fleetSend(null,"rule "+r.id+" "+n+" "+(s.isEmpty()?"-":LifeWire.hex(s.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        });
    }
    private void deviceRow(LinearLayout parent,FleetData r,long elapsed){
        boolean fresh=r.online&&r.age+elapsed<r.ttl;
        boolean low=fresh&&!r.charging&&r.level>=0&&r.level<r.limit;
        int tone=low?g.warning:fresh?g.green:g.secondary;
        LinearLayout item=box(false);add(parent,item,2);pad(item,2,11);
        item.setTag("fleet"+r.id);item.setBackground(g.touch(0,12));
        item.setContentDescription(r.label(elapsed)+"，编辑低电量提醒");
        item.setOnClickListener(v->fleetRule(r));
        LinearLayout header=row(item,0);
        TextView name=text(r.name+(r.own?" · 本机":""),16,g.ink,true);grow(header,name);
        TextView value=text(!fresh?"离线":r.level<0?"在线":r.level+"%",17,tone,true);
        symbol(value,"online",12,tone);put(header,value,-2,-2,0,0);
        if(fresh&&r.level>=0){
            ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(g.rule));
            bar.setProgressTintList(ColorStateList.valueOf(tone));bar.setProgress(r.level);put(item,bar,-1,9,0,5);
        }
        String power=!fresh?"":r.charging?"已接电源 · ":"在线 · ";
        TextView detail=label(item,power+(r.limit==0?"未开启提醒":"低于 "+r.limit+"% 提醒"),13,g.secondary,5);
        detail.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,g.icon("next",15,g.secondary),null);
        rule(parent,1);
    }
    private void drawFleet(){
        if(fleetPanel==null)return;
        LinearLayout l=fleetPanel;l.removeAllViews();
        boolean joined=Fleet.joined(this);
        if(!joined)label(l,"同一个密码连接手机、平板和电脑，不需要公开状态密钥。",14,g.secondary,0);
        if(Fleet.busy||!Fleet.status.isEmpty())label(l,Fleet.busy?"正在同步…":Fleet.status,13,g.secondary,4);
        if(!joined){
            Button b=button("fleetLogin","加入多设备同步",15,v->fleetLogin());b.setEnabled(!Fleet.busy);add(l,b,5);return;
        }
        SharedPreferences group=Fleet.settings(this);
        if(!Fleet.hidden(this)){
            long elapsed=(SystemClock.elapsedRealtime()-Fleet.sample)/1000;
            java.util.List<FleetData> devices=new java.util.ArrayList<>(Fleet.rows);
            devices.sort(java.util.Comparator.comparingInt(r->r.own?0:r.online&&r.age+elapsed<r.ttl?1:2));
            for(FleetData r:devices)deviceRow(l,r,elapsed);
            if(!devices.isEmpty())label(l,"点设备单独设置提醒阈值和文案",13,g.secondary,7);
        }else label(l,"隐身时暂停上报",14,g.secondary,6);
        Switch notify=option(l,"fleetNotify","接收其他设备的低电量弹窗",v->{
            boolean on=((Switch)v).isChecked();group.edit().putBoolean("notify",on).apply();
            if(on){askNotifications();if(!Fleet.busy)fleetSend(null,null);}
            else{
                NotificationManager nm=getSystemService(NotificationManager.class);
                for(FleetData device:Fleet.rows)nm.cancel("fleet",device.id);
                LifeReminder.clearDevice(this,"fleet:");
                drawFleet();
            }
        });notify.setChecked(group.getBoolean("notify",false));
        NotificationManager nm=getSystemService(NotificationManager.class);
        android.app.NotificationChannel channel=nm.getNotificationChannel("fleet1");
        if(notify.isChecked()&&!nm.areNotificationsEnabled())
            shortcut(l,"fleetPermission","通知未允许 · 去设置","settings",this::notifications);
        else if(notify.isChecked()&&channel!=null&&channel.getImportance()<NotificationManager.IMPORTANCE_HIGH)
            shortcut(l,"fleetChannel","检查低电弹窗的通知级别","settings",()->{
                try{startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,"fleet1"));}
                catch(RuntimeException e){notifications();}
            });
        Switch bg=option(l,"fleetBackground","后台保持设备同步",v->{
            boolean on=((Switch)v).isChecked();group.edit().putBoolean("background",on).apply();
            try{
                if(on){askNotifications();if(!Pulse.active)startForegroundService(new Intent(this,Pulse.class));}
                else if(Pulse.privateOnly&&!Fleet.background(this))stopService(new Intent(this,Pulse.class));
            }catch(RuntimeException e){group.edit().remove("background").apply();message("系统未允许后台运行");drawFleet();}
        });bg.setChecked(group.getBoolean("background",false));
        add(l,button("fleetRefresh","立即刷新",14,v->fleetSend(null,null)),2);
        add(l,button("fleetLogout","退出设备同步",14,v->dialog().setTitle("退出设备同步？").setMessage("将移除本机设备身份，停止上报。")
            .setNegativeButton("取消",null).setPositiveButton("确认退出",(d,i)->fleetSend(null,"logout")).show()),1);
    }
    private void interconnect(LinearLayout p,String base){
        LinearLayout first=panel(p,"多设备同步","screen",0);
        fleetPanel=box(false);fleetPanel.setTag("fleetPanel");add(first,fleetPanel,4);
        LinearLayout l=panel(p,"私人空间","shield",12);
        Button privateSpace=button("space9","私人空间  ·  登录与设备列表",15,v->startActivity(new Intent(this,LifeActivity.class).putExtra("space9",true)));
        privateSpace.setBackground(g.touch(g.soft,18));add(l,privateSpace,8);
        spaceBackground=option(l,"space-background","仅在私人空间保持后台在线",v->{
            if(Pulse.active&&!Pulse.privateOnly){render();return;}
            boolean on=spaceBackground.isChecked();
            prefs.edit().putBoolean("only9",on).apply();
            try{
                Intent i=new Intent(this,Pulse.class);
                if(on){startForegroundService(i);askNotifications();}
                else if(Pulse.privateOnly&&!Fleet.background(this))startService(i.setAction(Pulse.PAUSE));
            }catch(RuntimeException e){prefs.edit().remove("only9").apply();message("系统未允许后台运行");render();}
        });
        label(l,"登录后可开启。公开同步运行时会复用定时更新，隐身期间暂停。",13,g.secondary,5);
        Button more=button("legacy","展开旧版互联",14,v->{
            boolean show=legacy.getVisibility()!=View.VISIBLE;
            if(!show)lockPeers("已锁定");
            legacy.setVisibility(show?View.VISIBLE:View.GONE);
            ((Button)v).setText(show?"收起旧版互联":"展开旧版互联");
        });
        add(p,more,6);
        legacy=box(false);add(p,legacy,0);legacy.setVisibility(View.GONE);
        l=panel(legacy,"旧版互联","screen",0);
        peerMessage=label(l,"旧服务只读密钥 · 离开后锁定",13,g.secondary,12);
        peerUrl=field(l,"互联服务","https://status.example.com",base,false);
        peerUrl.setTag("peerUrl");
        peerKey=field(l,"互联只读密钥","粘贴 43 位密钥","",true);
        peerKey.setTag("peerKey");
        readPeers=button("readPeers","读取设备快照",15,v->requestPeers());
        readPeers.setTextColor(g.buttonText);readPeers.setBackground(g.touch(g.button,15));add(l,readPeers,12);
        Button close=button("forget","锁定并清空",14,v->lockPeers("已锁定"));add(l,close,1);
        alertSwitch=option(l,"alerts","跨设备电量提醒",v->{
            if(!alertSwitch.isChecked()){ChargeAlerts.forget(this);render();message("已关闭并清除提醒密钥");return;}
            alertSwitch.setChecked(false);
            String host=prefs.getString("url","");
            String token=peerKey.getText().toString().trim();
            if(!Pulse.active || Pulse.privateOnly || Pulse.stopping || host.isEmpty() || !host.equals(Beacon.normalize(peerUrl.getText().toString()))){
                message("请先开启同步，并使用与同步相同的服务地址");return;
            }
            if(!token.matches("[A-Za-z0-9_-]{43}")){peerKey.setError("请先填写互联只读密钥");return;}
            lockPeers("等待确认");
            dialog().setTitle("开启跨设备电量提醒？")
                .setMessage("将使用系统密钥库加密保存互联密钥，随同步发送给\n"+host+
                    "\n其他设备电量不高于 20% 或充满时提醒。关闭后删除密钥。")
                .setNegativeButton("取消",null).setPositiveButton("允许",(d,k)->{
                    if(!ChargeAlerts.save(this,host,token)){message("系统加密存储不可用，未开启提醒");return;}
                    askNotifications();policyChanged();message("提醒已开启，请确认系统允许通知");
                }).show();
        });
        alertStatus=label(l,"",13,g.secondary,4);
        peerList=box(false);add(legacy,peerList,0);
        l=panel(legacy,"这台手机","phone",12);
        peerSwitch=option(l,"peerPower","向私有设备页提供读数",v->{
            boolean yes=peerSwitch.isChecked();
            if(!yes){saveChoice("peerPower",false);return;}
            peerSwitch.setChecked(false);
            dialog().setTitle("允许互联？").setMessage("随网站同步发送电量、供电、暂离及有权限的耳机电量。仅持有互联只读密钥的人可查看。请先确认同步服务由你管理。")
                .setNegativeButton("取消",null).setPositiveButton("允许",(d,k)->saveChoice("peerPower",true)).show();
        });
        label(l,"使用“设置”中的同步服务，需先启动同步。这里的开关不改变访客权限，隐身时暂停发送。",13,g.secondary,4);
    }
    private void lockPeers(String message){
        peerGeneration++;main.removeCallbacks(expirePeers);
        if(peerKey==null)return;
        peerKey.setText("");peerList.removeAllViews();peerMessage.setText(message);
        readPeers.setEnabled(true);peerUrl.setEnabled(true);peerKey.setEnabled(true);
    }
    private void requestPeers(){
        final String address=Beacon.normalize(peerUrl.getText().toString());
        final String key=peerKey.getText().toString().trim();
        if(address.isEmpty()){peerUrl.setError("请输入自己的 HTTPS 根地址");return;}
        if(!key.matches("[A-Za-z0-9_-]{43}")){peerKey.setError("需要独立的 43 位互联只读密钥");return;}
        lockPeers("正在读取…");readPeers.setEnabled(false);peerUrl.setEnabled(false);peerKey.setEnabled(false);
        int seq=peerGeneration;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(peerKey.getWindowToken(),0);
        audioWorker.execute(()->{
            String response=PeerReader.fetch(address,key);
            main.post(()->{
                if(seq!=peerGeneration || !visible || page!=3)return;
                showPeers(response);
            });
        });
    }
    private void showPeers(String response){
        lockPeers("已读取");
        if(!PeerReader.valid(response)){peerMessage.setText(response);return;}
        String[] rows=response.split("\n");
        int ttl=60,connected=0;
        for(int i=1;i<rows.length;i++){
            String[] f=rows[i].split("\t");
            boolean on=!f[2].equals("未连接");
            LinearLayout item=panel(peerList,f[0],"android".equals(f[1])?"phone":"screen",10);
            label(item,f[2]+"   ·   "+f[3],14,on?g.green:g.secondary,6);
            if(on){connected++;ttl=Math.min(ttl,Integer.parseInt(f[4]));}
        }
        peerMessage.setText(connected+" / "+(rows.length-1)+" 台已连接，"+ttl+" 秒后清除快照");
        main.postDelayed(expirePeers,ttl*1000L);
    }

    private void askNotifications(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            prefs.edit().putBoolean("askedNotifications",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);
        }
    }

    private void currentState(){
        network.setText(local.state==1?"已联网"+(local.medium.isEmpty()?"":" · "+local.medium):
            local.state==0?"未联网":"网络未知");
        int tone=local.state==1?g.green:g.secondary;
        network.setTextColor(tone);symbol(network,"online",12,tone);
        fleetSummary.setText(!Fleet.joined(this)?"加入多设备同步":Fleet.hidden(this)?"我的设备  ·  隐身中":"我的设备与低电提醒");
        boolean known=!prefs.getString("url","").isEmpty();
        syncLine.setText(Pulse.active||Pulse.stopping?Pulse.status:known?"网站同步已暂停":"未连接网站");
        gear.setText(known?"管理同步":"连接网站");
    }
    private void readings(){
        Beacon.Reading r=sensors.sample(true,false,Beacon.ALL&~Beacon.AUDIO);
        int level=r.batteryPercent();String power=r.chargeState();
        String energy=r.fast?"快充估算":"charging".equals(power)?"充电中":"full".equals(power)?"已充满":
            "plugged".equals(power)?"已接电源":"battery".equals(power)?"使用电池":"";
        boolean low=level>=0 && level<=20;
        today.setText(level<0?"—":level+"%");
        heroLabel.setText(energy.isEmpty()?"电池电量":energy);
        chargeBar.setProgress(Math.max(0,level));
        chargeBar.setProgressTintList(ColorStateList.valueOf(low?g.warning:g.green));
        charge.setTextColor(low?g.warning:g.ink);
        charge.setText(level<0?"无读数":level+"%"+(low?" · 低电量":"")+(energy.isEmpty()?"":" · "+energy));
        uptime.setText(Glass.length((int)r.uptime));
        screen.setText("on".equals(r.screen)?"亮屏":"off".equals(r.screen)?"熄屏":"dim".equals(r.screen)?"息屏显示":"未知");
        lock.setText(r.locked<0?"未知":r.locked==0?"已解锁":"已锁定");
        long last=prefs.getLong("lastSuccess",0);
        synced.setText(last==0?"暂无记录":new java.text.SimpleDateFormat("MM/dd HH:mm:ss",java.util.Locale.CHINA)
            .format(new java.util.Date(last)));
        boolean allowed=DevicePower.allowed(this);
        btGrant.setVisibility(!allowed && Build.VERSION.SDK_INT>=31?View.VISIBLE:View.GONE);
        if(!allowed){audio.setText("未授权");lastAudio=0;return;}
        if(audio.getText().length()==0 || lastAudio==0)audio.setText("正在读取…");
        long now=SystemClock.elapsedRealtime();
        if(!reading && (lastAudio==0 || now-lastAudio>=60000)){
            reading=true;
            audioWorker.execute(()->{
                Beacon.Reading headsetData=sensors.sample(false,true,Beacon.AUDIO);
                main.post(()->{
                    reading=false;
                    if(!visible || page!=0 || !DevicePower.allowed(this))return;
                    lastAudio=SystemClock.elapsedRealtime();
                    String info=headsetData.headset>=0?headsetData.headset+"%":
                        headsetData.headset==Beacon.CONNECTED?"已连接":"未检测到";
                    String[] names={"左","右","盒"};
                    for(int i=0;i<3;i++)if(headsetData.parts[i]>=0)
                        info+=" · "+names[i]+" "+headsetData.parts[i]+"%";
                    audio.setText(info);
                });
            });
        }
    }
    @Override protected void privacyChanged(){
        if(lockAction==null)return;
        boolean on=enabled(this);
        lockAction.setText(on?"应用锁  ·  已开启":"应用锁  ·  未开启");
        moduleAction.setText("单独锁定  ·  "+(configured(this)==0?"未开启":Integer.bitCount(configured(this))+" 项"));
        on=anyLock(this);
        lockShortcut.setVisibility(on?View.VISIBLE:View.GONE);
        quietAlerts.setChecked(concealPreviews(this));quietAlerts.setEnabled(!on);
    }
    private void render(){
        if(page==0){
            currentState();
            if(visible)readings();
            return;
        }
        if(page==3){
            drawFleet();
            spaceBackground.setChecked(prefs.getBoolean("only9",false));
            spaceBackground.setEnabled(prefs.getBoolean("space9",false)&&!Pulse.stopping&&(Pulse.privateOnly||(!Pulse.active&&!prefs.getBoolean("enabled",false))));
            alertSwitch.setChecked(ChargeAlerts.enabled(this));
            alertStatus.setText(ChargeAlerts.note(this));
            peerSwitch.setChecked(prefs.getBoolean("peerPower",false));
            return;
        }
        if(page==1){
            int mode=prefs.getInt("mode",1);
            long left=prefs.getLong("invisibleUntil",0)-System.currentTimeMillis();
            modeButton.setText("默认规则   ·   "+MODES[mode]);
            int after=prefs.getInt("away",0);
            awayButton.setText(after>0?"锁屏暂离   ·   "+after+" 分钟":"自动暂离   ·   已关闭");
            hideButton.setText(left>0?"结束临时隐身   ·   剩余 "+((left+59999)/60000)+" 分钟":"临时隐身");
            main.removeCallbacks(refreshPolicy);
            if(left>0 && visible)main.postDelayed(refreshPolicy,Math.min(left+100,60000));
            for(Switch b:new Switch[]{share,headset,power})b.setEnabled(!Pulse.stopping);
            share.setChecked(prefs.getBoolean("share",false));
            power.setChecked(prefs.getBoolean("power",false));
            headset.setChecked(prefs.getBoolean("headset",false) && DevicePower.allowed(this));
            int flags=DevicePower.fields(prefs);
            for(int i=0;i<options.length;i++){
                details[i].setEnabled(!Pulse.stopping);
                details[i].setChecked((flags&options[i])!=0);
            }
            int count=Integer.bitCount(flags)+(share.isChecked()?1:0)+(power.isChecked()?1:0)+(headset.isChecked()?1:0);
            if(after>0)count++;
            visibleCount.setText(mode==3||left>0?"本机隐身中":count==0?"仅公开基础在线状态":"已选择 "+count+" / "+(4+options.length)+" 项");
            privacy.setText(share.isChecked()?"锁屏后隐藏，不记录应用历史。":"需允许使用情况访问。按规则分享，不读取页面内容。");
            return;
        }
        privacyChanged();
        notificationStatus.setText(getSystemService(NotificationManager.class).areNotificationsEnabled()?"通知  ·  已允许":"通知  ·  未允许");
        usageStatus.setText(Foreground.allowed(this)?"使用情况访问  ·  已授权":"使用情况访问  ·  未授权");
        String found=Updater.prefs(this).getString("found","");
        updateAction.setText(Portable.newer(found)?"检查可用更新  ·  "+found:"检查更新  ·  v0.15");
        boolean running=Pulse.active || Pulse.stopping;
        status.setText(Pulse.status);
        detail.setText(!running && prefs.getString("url","").isEmpty()?"可选。留空也能查看本机数据。":Pulse.detail);
        url.setEnabled(!running);key.setEnabled(!running);
        action.setEnabled(!Pulse.stopping);
        action.setText(Pulse.stopping?"正在暂停…":Pulse.privateOnly?"暂停私人后台":running?"暂停同步":"保存并开始同步");
        action.setTextColor(running?g.accent:g.buttonText);
        action.setBackground(g.touch(running?g.quiet:g.button,16));
        record.setChecked(local.enabled());
        standby.setEnabled(!running && local.enabled());standby.setAlpha(standby.isEnabled()?1:.55f);
        standby.setChecked(LocalStandby.running && !running && local.enabled());
        standbyHint.setText(!local.enabled()?"已暂停记录，已有统计仍可查看。":
            running?"网站同步服务运行时会同时记录本机时长。":
            LocalStandby.running?"正在后台统计，可从通知栏停止。":"默认仅在使用客户端时统计。开启后保持常驻通知，无需网站密钥。");
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if(scroller==null)return;
        state.putInt("page",page);
        state.putInt("scroll",scroller.getScrollY());
        state.putString("draft",url.getText().toString());
        state.putBoolean("waitingForAccess",waitingForAccess);
        state.putInt("requestedParts",pendingParts);
    }

    private boolean openSharedText(Intent intent){
        if(!Intent.ACTION_SEND.equals(intent.getAction())||!"text/plain".equals(intent.getType()))return false;
        // Forward only bounded text. Never forward attachments, grants or caller extras.
        CharSequence value;
        try{value=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);}catch(RuntimeException bad){value=null;}
        if(value==null||value.length()>8192||value.toString().trim().isEmpty()||value.toString().indexOf(0)>=0){
            android.widget.Toast.makeText(this,"请分享 1 到 8192 字的文字或链接",android.widget.Toast.LENGTH_SHORT).show();
        }else startActivity(new Intent(this,LifeActivity.class).putExtra("quickText",value.toString()));
        return true;
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(shielding(this))return;
        if(Intent.ACTION_SEND.equals(intent.getAction()))whenAccessible(()->openSharedText(intent));
        else setIntent(intent);
    }
    @Override protected void resumePrivate() {
        if(isFinishing())return;
        if(!Foreground.allowed(this))UsageLedger.revoke(this);
        visible=true;
        if("me.echodot.FLEET".equals(getIntent().getAction())){
            getIntent().setAction(null);go(3,0);
        }
        if("me.echodot.UPDATE".equals(getIntent().getAction())){
            getIntent().setAction(null);go(2,0);
            scroller.post(()->scroller.scrollTo(0,scroller.getChildAt(0).getHeight()));
        }
        PrivateDevice.tick(this);
        main.removeCallbacks(fleetClock);fleetClock.run();
        local.attach(LocalMonitor.ACTIVITY);
        local.changed=this::render;
        LocalStandby.changed=this::render;
        Pulse.listener=this::render;
        if (waitingForAccess) {
            waitingForAccess=false;
            boolean granted=Foreground.allowed(this);
            saveShare(granted);
            if (!granted) Toast.makeText(this,"未获得权限，应用名分享已关闭。",Toast.LENGTH_LONG).show();
        } else if (prefs.getBoolean("share",false) && !Foreground.allowed(this)) {
            saveShare(false);
        }
        if (prefs.getBoolean("headset",false) && !DevicePower.allowed(this)) saveChoice("headset",false);
        int flags=DevicePower.fields(prefs);
        if ((flags&Beacon.AUDIO)!=0 && !DevicePower.allowed(this))saveFields(flags&~Beacon.AUDIO);
        main.removeCallbacks(timer);
        if(page==0)timer.run();else render();
    }

    @Override protected void pausePrivate() {
        visible=false;
        main.removeCallbacks(fleetClock);
        main.removeCallbacks(refreshPolicy);
        if(page==3)lockPeers("已锁定");
        main.removeCallbacks(timer);
        local.changed=null;
        local.detach(LocalMonitor.ACTIVITY);
        LocalStandby.changed=null;
        Pulse.listener=null;
        if (Pulse.active && !Pulse.stopping && prefs.getBoolean("share",false)) {
            try { startService(new Intent(this,Pulse.class).setAction(Pulse.LEAVE)); }
            catch (IllegalStateException ignored) { /* The periodic update still runs. */ }
        }
    }

    @Override protected void onDestroy(){
        audioWorker.shutdownNow();
        super.onDestroy();
    }

    private void saveFields(int flags) {
        SharedPreferences.Editor e=prefs.edit();
        for(int bit:options)e.putBoolean("detail_"+bit,(bit&flags)!=0);
        e.apply();
        if(Pulse.active && !Pulse.stopping)startService(new Intent(this,Pulse.class).setAction(Pulse.CHANGE));
        render();
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        whenAccessible(()->permissionResult(request,results));
    }
    private void permissionResult(int request,int[] results){
        if(request==1){render();return;}
        if(request==4){
            lastAudio=0;
            if(!DevicePower.allowed(this))Toast.makeText(this,"未获授权，无法显示耳机电量。",Toast.LENGTH_SHORT).show();
            render();return;
        }
        if (request!=2 && request!=3) return;
        boolean granted=results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED && DevicePower.allowed(this);
        if(request==2)saveChoice("headset",granted);
        else {
            int parts=granted?pendingParts&Beacon.AUDIO:0;
            pendingParts=0;
            saveFields(granted?DevicePower.fields(prefs)|parts:DevicePower.fields(prefs)&~Beacon.AUDIO);
        }
        if (!granted) Toast.makeText(this,"未获得附近设备权限，已关闭耳机分享。",Toast.LENGTH_LONG).show();
    }

    private void saveShare(boolean enabled) { saveChoice("share",enabled); }

    private void saveChoice(String setting,boolean enabled) {
        prefs.edit().putBoolean(setting,enabled).apply();
        if (Pulse.active && !Pulse.stopping) {
            startService(new Intent(this,Pulse.class).setAction(Pulse.CHANGE));
        }
        render();
    }

    private void changeShare() {
        if (!share.isChecked()) { saveShare(false);return; }
        share.setChecked(false);
        boolean allowed=Foreground.allowed(this);
        dialog()
            .setTitle("公开当前应用名")
            .setMessage("将按本机规则分享应用名或分类。分类不能识别时隐藏名称。不会上传聊天内容、网址或页面标题。锁屏时隐藏应用名，时间轴只记录在线时段。"+
                (allowed ? "" : "\n\n请在系统的使用情况访问设置中找到「EchoDot」并允许访问，然后返回。"))
            .setNegativeButton("取消",null)
            .setPositiveButton(allowed ? "开启分享" : "前往设置",(dialog,which)->{
                if (Foreground.allowed(this)) {saveShare(true);return;}
                waitingForAccess=true;
                try {
                    startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,
                        android.net.Uri.fromParts("package",getPackageName(),null)));
                } catch (ActivityNotFoundException | SecurityException e) {
                    try { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
                    catch (ActivityNotFoundException | SecurityException missing) {
                        waitingForAccess=false;
                        Toast.makeText(this,"请在系统设置中手动允许「EchoDot」访问使用情况。",Toast.LENGTH_LONG).show();
                    }
                }
            }).show();
    }

    private void toggle() {
        if (Pulse.stopping) return;
        Intent i = new Intent(this, Pulse.class);
        if (Pulse.active) {
            startService(i.setAction(Pulse.PAUSE));
            action.setEnabled(false);
            return;
        }
        String base = Beacon.normalize(url.getText().toString());
        String token = key.getText().toString().trim();
        if (base.isEmpty()) { url.setError("请填写自己部署的 HTTPS 根地址，不能使用示例域名、端口或路径"); url.requestFocus(); return; }
        String old=PrivateDevice.load(prefs),previous=prefs.getString("url","");
        if(token.isEmpty()&&base.equals(previous))token=old;
        if (!Beacon.validKey(token)) { key.setError("请仅粘贴等号后的 24 位手机密钥"); key.requestFocus(); return; }
        url.setText(base);
        key.setText("");
        SharedPreferences.Editor update=prefs.edit();
        if(!base.equals(prefs.getString("url","")) || !token.equals(old))
            update.remove("lastSuccess");
        if(!base.equals(prefs.getString("url","")) && ChargeAlerts.enabled(this))ChargeAlerts.forget(this);
        if(!PrivateDevice.save(prefs,base,token)){message("无法使用系统安全存储，请检查锁屏设置");return;}
        key.setHint("已加密保存 · 留空沿用");
        update.putBoolean("enabled",true).apply();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(key.getWindowToken(),0);
        action.setEnabled(false);
        try{
            startForegroundService(i);
            askNotifications();
        }catch(IllegalStateException | SecurityException denied){
            prefs.edit().putBoolean("enabled",false).apply();
            render();
            Toast.makeText(this,"无法启动同步，请检查系统后台运行限制。",Toast.LENGTH_LONG).show();
        }
    }
}
