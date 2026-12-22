package me.echodot.presence;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.content.res.ColorStateList;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
import android.text.style.ForegroundColorSpan;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final String PROJECT = "https://github.com/shotamiao/EchoDot";
    private SharedPreferences prefs;
    private LocalMonitor local;
    private Glass g;
    private EditText url,key;
    private Button action,theme;
    private Switch share,power,headset,record,standby;
    private boolean waitingForAccess,visible;
    private int pendingParts,page,choice,range=7,selected;
    private static final int[] options={Beacon.UPTIME,Beacon.SCREEN,Beacon.LOCK,Beacon.SYNC,
        Beacon.CHARGE,Beacon.FAST,Beacon.LOW,Beacon.LEFT,Beacon.RIGHT,Beacon.CASE};
    private static final String[] labels={"开机时长","屏幕亮灭","锁屏状态","最近成功同步时间",
        "充电状态","快充估算（≥ 15 W）","低电量提示（≤ 20%）","左耳电量","右耳电量","充电盒电量"};
    private final Switch[] details=new Switch[options.length];
    private final Button[] nav=new Button[4];
    private final LinearLayout[] pages=new LinearLayout[4];
    private final String[] icons={"overview","shield","settings","screen"};
    private final String[] tabs={"本机","公开范围","设置","互联"};
    private ScrollView scroller;
    private TextView status,detail,privacy,network,today,heroLabel,syncLine,summary,notice,
        dateLabel,valueLabel,charge,uptime,screen,lock,audio,synced,standbyHint,visibleCount;
    private Button days7,days30,previous,next,gear,btGrant;
    private Glass.Plot graph;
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
        b.setThumbTintList(new ColorStateList(states,new int[]{g.button,g.pick(0xfffaffff,0xffadbed0)}));
        b.setTrackTintList(new ColorStateList(states,new int[]{g.pick(0xff94d7ed,0xff3376a2),g.pick(0xffa3b4c3,0xff52667e)}));
        b.setOnClickListener(listener);add(p,b,0);return b;
    }

    @Override protected void onCreate(Bundle state){
        prefs=getSharedPreferences("device",0);
        local=LocalMonitor.get(this);
        choice=local.prefs.getInt("theme",0);
        if(choice<0 || choice>2)choice=0;
        g=new Glass(this,choice);
        if(g.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);
        sensors=new DevicePower(getApplicationContext(),()->{});
        if(state!=null){
            page=state.getInt("page",0);
            pendingParts=state.getInt("requestedParts",0);
            waitingForAccess=state.getBoolean("waitingForAccess");
            selected=state.getInt("day",0);
        }
        range=local.prefs.getInt("range",7)==30?30:7;
        build(state!=null?state.getString("draft",""):prefs.getString("url",""),
            prefs.getString("key",""),state!=null?state.getInt("scroll",0):0);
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
        TextView logo=text("EchoDot",22,g.ink,true);symbol(logo,"brand",32,g.accent);grow(header,logo);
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
        }
        home(pages[0]);privacy(pages[1]);settings(pages[2],address,secret);interconnect(pages[3],address);
        LinearLayout dock=row(root,5);dock.setBackground(g.surface(Glass.DOCK));pad(dock,5,5);
        for(int i=0;i<4;i++){
            final int j=i;
            Button b=nav[i]=button("tab"+i,tabs[i],13,v->go(j,0));
            pad(b,3,7);grow(dock,b);
        }
        setContentView(root);
        root.requestFocus();
        go(page,offset);
    }

    private void go(int index,int offset){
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

    private void home(LinearLayout p){
        boolean large=getResources().getConfiguration().fontScale>1.25f;
        LinearLayout hero=card(p,0,Glass.HERO);
        hero.setPadding(dp(19),dp(15),dp(15),dp(3));
        LinearLayout r=row(hero,0);
        TextView identity=text("这台手机",15,g.ink,true);symbol(identity,"phone",20,g.accent);
        grow(r,identity);
        network=text("",13,g.green,true);network.setBackground(g.fill(g.soft,18,0));pad(network,9,5);
        put(r,network,-2,-2,0,0);
        heroLabel=label(hero,"今日在线",13,g.secondary,13);
        today=label(hero,"",35,g.ink,2);today.setTypeface(Typeface.DEFAULT_BOLD);
        today.setTag("today");
        rule(hero,13);
        r=row(hero,0);
        syncLine=text("",13,g.secondary,false);symbol(syncLine,"cloud",18,g.secondary);grow(r,syncLine);
        gear=button("connect","连接网站",13,v->go(2,0));
        gear.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,g.icon("next",15,g.accent),null);
        put(r,gear,-2,-2,0,0);

        LinearLayout stats=card(p,12,Glass.PANEL);
        stats.setPadding(dp(17),dp(9),dp(15),dp(6));
        r=row(stats,0);
        title(r,"在线统计");
        if(large)r=row(stats,5);
        LinearLayout pair=box(true);pair.setBackground(g.fill(g.quiet,23,0));
        put(r,pair,large?-1:-2,-2,0,0);
        days7=button("days7","7 天",13,v->setRange(7));
        days30=button("days30","30 天",13,v->setRange(30));
        if(large){grow(pair,days7);grow(pair,days30);}
        else{put(pair,days7,58,-2,0,0);put(pair,days30,58,-2,0,0);}
        summary=label(stats,"",16,g.ink,7);summary.setTypeface(Typeface.DEFAULT_BOLD);
        notice=label(stats,"",12,g.secondary,3);
        graph=g.new Plot();graph.setTag("plot");graph.selection=this::showDay;
        put(stats,graph,-1,130,0,11);
        rule(stats,6);
        r=row(stats,1);
        dateLabel=text("",13,g.secondary,false);
        valueLabel=text("",14,g.accent,true);
        if(large){
            LinearLayout captions=box(false);grow(r,captions);
            pad(captions,1,6);add(captions,dateLabel,0);add(captions,valueLabel,2);
        }else{grow(r,dateLabel);put(r,valueLabel,-2,-2,0,0);}
        previous=tool(r,"previous","back","前一天",v->graph.choose(selected+1));
        next=tool(r,"next","next","后一天",v->graph.choose(selected-1));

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
        audio=value(device,"蓝牙耳机","audio");
        btGrant=button("listen","允许读取已连接的耳机",14,v->{
            if(Build.VERSION.SDK_INT>=31)requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},4);
        });
        btGrant.setBackground(g.touch(g.quiet,15));add(device,btGrant,1);
        rule(device,7);synced=value(device,"最近成功同步","cloud");
    }

    private void privacy(LinearLayout p){
        LinearLayout overview=panel(p,"公开范围","shield",0);
        visibleCount=label(overview,"",15,g.accent,6);visibleCount.setTypeface(Typeface.DEFAULT_BOLD);
        label(overview,"同步后，访客可见在线状态、最后在线和 24 小时时间轴。选项随下次同步更新，本机统计始终留在手机上。",13,g.secondary,8);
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
        v.setBackground(g.touch(g.soft,14));pad(v,13,10);v.setMinHeight(dp(49));
        v.setText(value);add(parent,v,6);return v;
    }
    private void settings(LinearLayout p,String address,String secret){
        LinearLayout l=panel(p,"网站同步","cloud",0);
        status=label(l,"",15,g.accent,6);status.setTypeface(Typeface.DEFAULT_BOLD);
        detail=label(l,"",13,g.secondary,4);
        url=field(l,"服务地址","https://status.example.com",address,false);
        key=field(l,"本机密钥","粘贴 24 位手机密钥",secret,true);
        action=button("toggle","",15,v->toggle());add(l,action,13);
        Switch boot=option(l,"boot","开机解锁后恢复同步",
            v->prefs.edit().putBoolean("boot",((Switch)v).isChecked()).apply());
        boot.setChecked(prefs.getBoolean("boot",true));

        l=panel(p,"本机统计","clock",12);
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
                selected=0;local.clear();render();
                Toast.makeText(this,"已清除本机统计",Toast.LENGTH_SHORT).show();
            }).show());
        wipe.setTextColor(g.warning);add(l,wipe,2);
        Button project=button("project","EchoDot v0.5   ·   开发者 shotamiao   ·   GitHub ↗",13,v->{
            try{
                startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(PROJECT)));
            }catch(ActivityNotFoundException | SecurityException unavailable){
                TextView link=text(PROJECT,14,g.ink,false);link.setTextIsSelectable(true);pad(link,24,16);
                dialog().setTitle("EchoDot · 开发者 shotamiao").setView(link).setPositiveButton("关闭",null).show();
            }
        });
        add(p,project,8);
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
    private void interconnect(LinearLayout p,String base){
        LinearLayout l=panel(p,"我的设备","screen",0);
        peerMessage=label(l,"使用独立的互联只读密钥查看设备，离开此页即锁定。",13,g.secondary,6);
        peerUrl=field(l,"互联服务","https://status.example.com",base,false);
        peerUrl.setTag("peerUrl");
        peerKey=field(l,"互联只读密钥","粘贴 43 位密钥","",true);
        peerKey.setTag("peerKey");
        readPeers=button("readPeers","读取设备快照",15,v->requestPeers());
        readPeers.setTextColor(g.buttonText);readPeers.setBackground(g.touch(g.button,15));add(l,readPeers,12);
        Button close=button("forget","锁定并清空",14,v->lockPeers("已锁定"));add(l,close,1);
        peerList=box(false);add(p,peerList,0);
        l=panel(p,"这台手机","phone",12);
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
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);
    }

    private void setRange(int days){
        range=days;
        selected=Math.min(selected,range-1);
        local.prefs.edit().putInt("range",days).apply();
        chart();
    }
    private void segment(Button b,boolean on){
        b.setSelected(on);b.setTextColor(on?g.accent:g.secondary);
        b.setBackground(g.touch(on?g.soft:0,23));
    }
    private static CharSequence prominent(int seconds,int color){
        String s=Glass.length(seconds);
        SpannableString result=new SpannableString(s);
        for(int i=0;i<s.length();i++){
            if(Character.isDigit(s.charAt(i)))continue;
            result.setSpan(new RelativeSizeSpan(.48f),i,i+1,0);
            result.setSpan(new ForegroundColorSpan(color),i,i+1,0);
        }
        return result;
    }
    private void chart(){
        OnlineBook book=local.book;
        int day=(int)((System.currentTimeMillis()/1000+28800)/86400);
        int offset=book.day==0?30:day-book.day;
        int sum=0,n=0;
        for(int i=0;i<30;i++){
            int v=graph.values[i]=i>=offset && i-offset<30?book.seconds[i-offset]:-1;
            if(i<range && v>=0){sum+=v;n++;}
        }
        network.setText(local.state==1?"已联网"+(local.medium.isEmpty()?"":" · "+local.medium):
            local.state==0?"未联网":"网络未知");
        int tone=local.state==1?g.green:g.secondary;
        network.setTextColor(tone);symbol(network,"online",12,tone);
        heroLabel.setText(local.enabled()?"今日在线":"今日在线  ·  已暂停");
        today.setText(prominent(graph.values[0],g.secondary));
        boolean known=!prefs.getString("url","").isEmpty();
        syncLine.setText(Pulse.active || Pulse.stopping?Pulse.status:known?"已暂停网站同步":"仅在本机记录");
        if(!local.enabled() && !Pulse.active && !known)syncLine.setText("未连接网站");
        gear.setText(known?"管理同步":"连接网站");
        segment(days7,range==7);segment(days30,range==30);
        graph.range=range;graph.date=day;
        summary.setText(n==0?"暂无记录":"累计 "+Glass.length(sum));
        notice.setText(n==0?(local.enabled()?"联网后将开始累计":"可在设置中开启本机统计"):
            "日均 "+Glass.length(sum/n)+"   ·   已记录 "+n+" 天");
        graph.choose(selected);
    }
    private void showDay(){
        selected=graph.selected;
        int day=graph.date-selected;
        String date=Glass.date(day)+" "+(selected==0?"今天":Glass.week(day));
        String v=Glass.length(graph.values[selected]);
        dateLabel.setText(date);valueLabel.setText(v);
        graph.setContentDescription(date+"，"+v+"，左右滑动查看其他日期");
        previous.setEnabled(selected<range-1);next.setEnabled(selected>0);
        previous.setAlpha(previous.isEnabled()?1:.35f);next.setAlpha(next.isEnabled()?1:.35f);
    }
    private void readings(){
        Beacon.Reading r=sensors.sample(true,false,Beacon.ALL&~Beacon.AUDIO);
        int level=r.batteryPercent();String power=r.chargeState();
        String energy=r.fast?"快充估算":"charging".equals(power)?"充电中":"full".equals(power)?"已充满":
            "plugged".equals(power)?"已接电源":"battery".equals(power)?"使用电池":"";
        boolean low=level>=0 && level<=20;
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
    private void render(){
        if(page==0){
            chart();
            if(visible)readings();
            return;
        }
        if(page==3){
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
        boolean running=Pulse.active || Pulse.stopping;
        status.setText(Pulse.status);
        detail.setText(!running && prefs.getString("url","").isEmpty()?"可选。留空也能查看本机数据。":Pulse.detail);
        url.setEnabled(!running);key.setEnabled(!running);
        action.setEnabled(!Pulse.stopping);
        action.setText(Pulse.stopping?"正在暂停…":running?"暂停同步":"保存并开始同步");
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
        state.putInt("page",page);
        state.putInt("day",selected);
        state.putInt("scroll",scroller.getScrollY());
        state.putString("draft",url.getText().toString());
        state.putBoolean("waitingForAccess",waitingForAccess);
        state.putInt("requestedParts",pendingParts);
    }

    @Override protected void onResume() {
        super.onResume();
        visible=true;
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

    @Override protected void onPause() {
        visible=false;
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
        super.onPause();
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
        if (!Beacon.validKey(token)) { key.setError("请仅粘贴等号后的 24 位手机密钥"); key.requestFocus(); return; }
        url.setText(base);
        key.setText(token);
        SharedPreferences.Editor update=prefs.edit();
        if(!base.equals(prefs.getString("url","")) || !token.equals(prefs.getString("key","")))
            update.remove("lastSuccess");
        update.putString("url",base).putString("key",token).putBoolean("enabled",true).apply();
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
