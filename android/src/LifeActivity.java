package me.echodot.presence;

import android.app.*;
import android.graphics.*;
import android.content.*;
import android.database.Cursor;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static me.echodot.presence.HomeShell.*;

abstract class LifeActivity extends PrivateActivity {
    private Glass g;
    private LifeStore store;
    private LocalDate day=LocalDate.now();
    private static final String[] TABS={"今天","收件箱","日记","备忘","待办","计划","日程"};
    private static final int[] KINDS={0,0,1,2,3,4,6};
    private int tab,offset,calendarMode=PlannerCalendar.WEEK;
    private String parent="";
    private LocalSearch searchPanel;
    private NoticeCenter center;
    private TextView inboxBell;
    private final Runnable updateInbox=()->{
        if(!accessible()||store==null||isDestroyed())return;
        updateBell();
        if(center!=null&&center.isShowing())center.render();
    };
    private void updateBell(){
        if(inboxBell==null)return;
        String pending=store.record("mobileBadge")[0];
        inboxBell.setContentDescription("通知中心，"+pending+" 条到期");
        inboxBell.setCompoundDrawablesWithIntrinsicBounds(g.icon("0".equals(pending)?"bell":"ring",21,ink),null,null,null);
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==7&&store!=null&&accessible()){
            try{LifeReminder.schedule(this,store);}catch(RuntimeException ignored){}
            updateInbox.run();
        }
    }
    private void notices(){
        if(!accessible()||store==null||transferring||preview!=null||
            (backups!=null&&backups.isShowing())||(editor!=null&&editor.isShowing()))return;
        if(LifeReminder.OPEN.equals(getIntent().getAction()))getIntent().setAction(null);
        try{LifeReminder.schedule(this,store);}catch(RuntimeException e){note("系统暂时无法安排提醒");}
        if(center==null){
            center=new NoticeCenter(this,store,g);
            center.setOnDismissListener(d->{center=null;if(!isDestroyed()&&accessible()){releaseHome();draw();}});
        }
        center.render();if(!center.isShowing())center.show();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(!shielding(this)&&LifeReminder.OPEN.equals(intent.getAction())){
            getIntent().setAction(LifeReminder.OPEN);
            whenAccessible(this::notices);
        }
    }
    private boolean transferring;
    private LocalBackups.Preview preview;
    private BackupCenter backups;
    private AlertDialog transferDialog;
    private LinearLayout items;
    private ScrollView viewport;
    private Dialog editor;
    private EditorFiles editorFiles;
    private boolean sharingFiles;
    private String quickDraft="";
    private boolean quickTask;
    private List<String[]> lastCapture;
    private String taskFilter="all",noteFilter="all",noteTag="";
    private FocusTimer timer;
    private TaskBatch lastTasks;
    private int surface;
    LifeStore openStore(){return new LifeStore(this);}
    private void note(String s){if(!shielding(this))Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(this);l.setOrientation(row?0:1);l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private <V extends View> V add(LinearLayout l,V v,int w,float weight,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,-2,weight);p.topMargin=g.dp(gap);l.addView(v,p);return v;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);return t;
    }
    private TextView action(String s,boolean on,Runnable fn){
        TextView t=text(s,14,on?paper:accent,true);
        t.setGravity(Gravity.CENTER);t.setMinHeight(g.dp(48));t.setMinWidth(g.dp(48));
        t.setPadding(g.dp(11),g.dp(4),g.dp(11),g.dp(4));t.setBackground(g.touch(on?accent:0,15));
        t.setOnClickListener(v->fn.run());return t;
    }
    private EditText field(LinearLayout l,String hint,String value,int limit,boolean multi){
        EditText e=new EditText(this);e.setTextColor(g.ink);e.setHintTextColor(g.secondary);e.setTextSize(15);
        e.setSingleLine(!multi);if(multi){e.setMinLines(3);e.setMaxLines(8);}
        e.setImeOptions(e.getImeOptions()|android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);e.setSaveEnabled(false);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});e.setHint(hint);e.setText(value);e.setContentDescription(hint);
        return add(l,e,-1,0,3);
    }
    private AlertDialog show(AlertDialog.Builder b){
        AlertDialog d=b.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    @Override public void onCreate(Bundle state){
        g=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
        setTheme(g.dark?R.style.ShellDark:R.style.ShellLight);
        boolean expiredShare=state!=null&&getIntent().hasExtra("sharedFiles");
        super.onCreate(state);
        if(expiredShare)finish();
    }
    @Override protected void createPrivate(Bundle state){
        try{store=openStore();timer=new FocusTimer(this,this::completeFocus);}
        catch(RuntimeException e){
            note("无法读取本机资料，原文件已保留");
            finish();return;
        }
        if(state!=null){
            calendarMode=state.getInt("calendar",PlannerCalendar.WEEK);
            day=LocalDate.parse(state.getString("day",day.toString()));
        }
        todayDay=day;colors();
        // A file handoff is a short-lived editor, never another bottom navigation.
        if(getIntent().hasExtra("sharedFiles"))return;
        shell=new HomeShell(this,g,this::selectTop);
        todayPage=new HomeShell.Page(this,shell.page(TODAY));
        lifePage=new HomeShell.Page(this,shell.page(LIFE));
        mePage=new HomeShell.Page(this,shell.page(ME));
        deviceFrame=new FrameLayout(this);
        deviceFrame.setVisibility(View.GONE);
        shell.page(ME).addView(deviceFrame,new FrameLayout.LayoutParams(-1,-1));
        companion=new CompanionPane(this,shell.page(COMPANION));
        headers();
        setContentView(shell);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
    }
    @Override protected void onSaveInstanceState(Bundle b){
        b.putInt("calendar",calendarMode);b.putString("day",day.toString());
        super.onSaveInstanceState(b);
    }
    @Override protected void onDestroy(){
        if(searchPanel!=null)searchPanel.dismiss();
        if(companion!=null)companion.destroy();
        if(timer!=null)timer.close();
        if(backups!=null)backups.dismiss();
        if(transferDialog!=null)transferDialog.dismiss();
        clearPreview();
        if(center!=null){center.setOnDismissListener(null);center.dismiss();}
        if(editorFiles!=null)editorFiles.close();
        if(editor!=null)editor.dismiss();
        if(store!=null)store.close();super.onDestroy();
    }
    private final int[] positions=new int[TABS.length],pages=new int[TABS.length];
    private int recordsPage=1,plansPage=4,lifeSection,previous=TODAY;
    private HomeShell shell;
    private HomeShell.Page todayPage,lifePage,mePage;
    private CompanionPane companion;
    private FrameLayout deviceFrame;
    private TextView dateTitle,quickButton;
    private final TextView[] sections=new TextView[3];
    private boolean deviceDetail;
    private String treeParent="";
    private LocalDate planDay=LocalDate.now(),todayDay=LocalDate.now();
    final Glass shellGlass(){return g;}
    final FrameLayout deviceContainer(){return deviceFrame;}
    final boolean inDeviceDetail(){return deviceDetail&&shell!=null&&shell.current()==ME;}
    abstract void showDevice(int index,String focus);
    abstract void stopDevice();
    abstract void deviceTheme(Glass palette);

    private void rememberPosition(){
        if(shell.current()!=TODAY&&shell.current()!=LIFE)return;
        if(shell.current()==TODAY)todayDay=day;
        else{
            planDay=day;
            if(lifeSection==2)return;
            if(tab==5)treeParent=parent;
        }
        if(viewport!=null&&parent.isEmpty()){
            positions[tab]=viewport.getScrollY();pages[tab]=offset;
        }
    }
    private void activate(int destination){
        if(shell.current()==destination)return;
        rememberPosition();
        if(shell.current()==COMPANION)companion.hide();
        if(inDeviceDetail())closeDevice();
        shell.show(destination);
        releaseHome();
    }
    private void selectTop(int target){
        if(!accessible()||shell==null)return;
        if(shell.current()==target){
            if(inDeviceDetail())backToMe();
            return;
        }
        if(target==COMPANION){openCompanion("","");return;}
        if(target==ME){activate(ME);drawMe();return;}
        if(target==LIFE&&lifeSection==2){showTools();return;}
        // Restoring the last records view must not put the whole Life tab behind its lock.
        if(target==TODAY){select(0);return;}
        select(lifeSection==1&&allowed(NOTES)?recordsPage:plansPage);
    }
    private void select(int page){
        if(page>=1&&page<=3)requireModules(NOTES,()->navigate(page));
        else navigate(page);
    }
    private void navigate(int page){
        int top=page==0?TODAY:LIFE;
        boolean change=top!=shell.current();
        if(change)activate(top);else rememberPosition();
        if(change)day=page==0?todayDay:planDay;
        if(page>0&&page<=3){recordsPage=page;lifeSection=1;}
        if(page>=4){plansPage=page;lifeSection=0;}
        tab=page;offset=pages[page];parent=page==5?treeParent:"";
        releaseHome();draw();
        if(parent.isEmpty()){
            ScrollView scroller=viewport;
            int position=positions[page];
            scroller.post(()->{
                if(viewport==scroller&&tab==page&&shell.current()==top&&(page==0||lifeSection!=2))
                    scroller.scrollTo(0,position);
            });
        }
    }
    private void showTools(){
        if(shell.current()==LIFE)rememberPosition();else activate(LIFE);
        lifeSection=2;parent="";day=planDay;
        releaseHome();draw();viewport.scrollTo(0,0);
    }
    private void goBack(){
        if(shell==null){finish();return;}
        if(shell.current()==COMPANION){companion.back();return;}
        if(inDeviceDetail()){backToMe();return;}
        if(shell.current()==LIFE&&!parent.isEmpty()){
            String[] p=store.one(parent);parent=p==null?"":p[7];offset=0;draw();
        }else if(shell.current()!=TODAY)selectTop(TODAY);
        else if(!day.equals(LocalDate.now()))setDay(LocalDate.now());
        else finish();
    }
    @Override public void onBackPressed(){if(accessible())goBack();}
    private void openCompanion(String kind,String target){
        if(!accessible()||companion==null)return;
        int mask=companion.scope()|CompanionPane.reviewMask(target);
        requireModules(mask,()->{
            if(searchPanel!=null)searchPanel.dismiss();
            if(center!=null)center.dismiss();
            if(shell.current()!=COMPANION)previous=shell.current();
            activate(COMPANION);
            companion.select(kind,target);
        });
    }
    void openChat(){openCompanion("","");}
    void leaveCompanion(String entry){
        if(!accessible()||shell.current()!=COMPANION)return;
        selectTop(previous);
        if(entry!=null&&!entry.isEmpty())openFoundEntry(entry,0);
    }
    void companionChanged(){
        if(store==null||isDestroyed())return;
        try{LifeReminder.schedule(this,store);}catch(RuntimeException ignored){}
        if(visible){queue(1800);if(shell.current()!=COMPANION)draw();}
    }
    void devices(){openDevice(0);}
    private void openDevice(int page){openDevice(page,null);}
    private void openDevice(int page,String focus){
        if(!accessible()||shell==null)return;
        activate(ME);
        mePage.setVisibility(View.GONE);deviceFrame.setVisibility(View.VISIBLE);
        deviceDetail=true;showDevice(page,focus);
    }
    final void routeDevice(int page){openDevice(page);}
    private void closeDevice(){
        stopDevice();deviceDetail=false;
        deviceFrame.setVisibility(View.GONE);mePage.setVisibility(View.VISIBLE);
    }
    final void backToMe(){
        if(!inDeviceDetail())return;
        closeDevice();releaseHome();drawMe();
    }
    void pick(LocalDate d,java.util.function.Consumer<String> assign){
        DatePickerDialog dialog=new DatePickerDialog(this,(v,y,m,n)->assign.accept(LocalDate.of(y,m+1,n).toString()),
            d.getYear(),d.getMonthValue()-1,d.getDayOfMonth());
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    @Override protected int initialModules(){
        if(sharingFiles||getIntent()!=null&&getIntent().hasExtra("sharedFiles"))return NOTES|MEDIA;
        if(shell==null)return 0;
        if(shell.current()==COMPANION)return companion.scope();
        return shell.current()==LIFE&&lifeSection==1?NOTES:0;
    }
    @SuppressWarnings("deprecation")
    private void reviewSharedFiles(){
        Intent source=getIntent();
        ArrayList<android.net.Uri> files=Build.VERSION.SDK_INT>=34?
            source.getParcelableArrayListExtra("sharedFiles",android.net.Uri.class):source.getParcelableArrayListExtra("sharedFiles");
        if(files==null||files.isEmpty()){finish();return;}
        String[] row=LifeStore.fresh(0,LocalDate.now().toString(),"");
        row[2]=source.getStringExtra("sharedSubject");row[3]=source.getStringExtra("sharedCaption");
        requireModules(NOTES|MEDIA,()->{
            setIntent(new Intent(this,MainActivity.class));
            sharingFiles=true;showEditor(row,false,"",0);
            if(editorFiles!=null)editorFiles.receive(files);
        },this::finish);
    }
    @Override protected void resumePrivate(){
        if(store==null)return;
        if(shell==null){
            if(getIntent().hasExtra("sharedFiles"))reviewSharedFiles();
            return;
        }
        visible=true;LifeReminder.listen(updateInbox);
        if(searchPanel!=null)searchPanel.refresh();
        UsageLedger.refreshIfEnabled(this);
        if(!transferring&&preview==null)LocalBackups.due(this);
        queue(600);PrivateDevice.tick(this);
        if(LifeReminder.OPEN.equals(getIntent().getAction())||center!=null)notices();
        else try{LifeReminder.schedule(this,store);}catch(RuntimeException e){note("系统暂时无法安排提醒");}
        refreshTheme();
        if(shell.current()==COMPANION)companion.resume();
        else if(!transferring&&(editor==null||!editor.isShowing()))draw();
        if(getIntent().hasExtra("quickText")){
            String value=getIntent().getStringExtra("quickText");
            getIntent().removeExtra("quickText");sharedText(value);
        }
    }
    final void sharedText(String value){
        if(shell==null||!accessible()||value==null)return;
        if(editor!=null&&editor.isShowing()){note("请先完成当前编辑");return;}
        quickDraft=value;quickCapture();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        if(shell==null)return;
        shell.requestApplyInsets();
        if(accessible())refreshTheme();
    }
    final void refreshTheme(){
        Glass next=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
        if(shell==null||next.dark==g.dark)return;
        g=next;setTheme(g.dark?R.style.ShellDark:R.style.ShellLight);colors();shell.style(g);
        companion.themeChanged();deviceTheme(g);styleHeaders();draw();
    }
    @Override protected void privacyChanged(){
        if(shell!=null&&accessible())draw();
    }
    private void search(){
        if(!accessible()||searchPanel!=null&&searchPanel.isShowing())return;
        searchPanel=new LocalSearch(this,g);searchPanel.open();
    }
    private void releaseHome(){
        if(searchPanel==null&&center==null&&(editor==null||!editor.isShowing())
                &&!transferring&&preview==null&&(backups==null||!backups.isShowing()))releaseModules();
    }
    void releaseSearch(LocalSearch panel){if(panel==searchPanel){searchPanel=null;releaseHome();}}
    void openFoundEntry(String id,int position){
        if(!accessible())return;
        String[] found=store.one(id);
        if(found==null){note("原记录已移除");if(searchPanel!=null)searchPanel.refresh();return;}
        edit(found,true,"",position);
    }
    void openFoundChat(String role,String session,String turn){
        if(!accessible())return;
        String link=role+":"+session+":"+turn;
        if(link.matches("[0-9a-f]{32}:[0-9a-f]{32}:([0-9a-f]{32})?"))openCompanion("target",link);
    }
    private int paper,ink,muted,accent,wash,rule;
    private void colors(){
        paper=g.base;surface=g.soft;ink=g.ink;muted=g.secondary;
        accent=g.accent;wash=g.quiet;rule=g.rule;
    }
    private TextView icon(String n,String label,Runnable fn){
        TextView t=action("",false,fn);t.setContentDescription(label);
        t.setCompoundDrawablesWithIntrinsicBounds(g.icon(n,21,ink),null,null,null);
        t.setPadding(g.dp(12),0,g.dp(12),0);return t;
    }
    private void pad(View v,int x,int y){v.setPadding(g.dp(x),g.dp(y),g.dp(x),g.dp(y));}
    private void separator(LinearLayout into){
        View v=new View(this);v.setBackgroundColor(rule);into.addView(v,new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.7f))));
    }
    void calendarAt(LocalDate d,int mode){
        calendarMode=mode;pages[6]=positions[6]=0;
        if(shell.current()!=LIFE||tab!=6||lifeSection!=0)select(6);
        day=d;offset=0;draw();
    }
    void scheduleMoved(LocalDate target){
        if(tab==6)day=target;
        refresh();note("已更新安排");
    }
    void newSlot(int kind,LocalDate date,String start,String end){
        String[] row=LifeStore.fresh(kind,date.toString(),"");row[5]=start;row[6]=end;edit(row,false);
    }
    private void setDay(LocalDate d){day=d;offset=0;draw();}
    private void week(){
        LinearLayout week=add(items,box(true),-1,0,0);pad(week,8,2);
        LocalDate monday=day.minusDays(day.getDayOfWeek().getValue()-1);
        Set<String> active=new HashSet<>();
        try(Cursor c=store.read("mobileCalendar",monday.toString(),monday.plusDays(6).toString(),allowed(NOTES)?"1":"0")){
            while(c.moveToNext())active.add(c.getString(0));
        }
        for(int i=0;i<7;i++){
            LocalDate d=monday.plusDays(i);boolean on=d.equals(day);
            LinearLayout col=add(week,box(false),0,1,0);col.setGravity(Gravity.CENTER);pad(col,0,6);
            col.setOnClickListener(v->setDay(d));col.setTag("day"+i);col.setSelected(on);
            col.setContentDescription(d.toString()+(active.contains(d.toString())?" 有记录":""));
            col.setBackground(g.touch(on?accent:0,22));
            add(col,text("一二三四五六日".substring(i,i+1),12,on?paper:muted,false),-2,0,0);
            add(col,text(""+d.getDayOfMonth(),17,on?paper:d.equals(LocalDate.now())?accent:ink,true),-2,0,3);
            View point=add(col,new View(this),g.dp(4),0,3);point.getLayoutParams().height=g.dp(4);
            if(active.contains(d.toString()))point.setBackground(g.fill(on?paper:accent,4,0));
        }
    }
    void openCheckIn(String id){
        if(id!=null&&id.matches("checkin:[0-9a-f]{32}"))openCompanion("checkIn",id);
    }
    private void headers(){
        LinearLayout header=todayPage.header;pad(header,12,6);
        dateTitle=add(header,text("",27,ink,true),0,1,0);
        dateTitle.setSingleLine(true);dateTitle.setEllipsize(TextUtils.TruncateAt.END);
        pad(dateTitle,6,6);dateTitle.setMinHeight(g.dp(48));
        dateTitle.setOnClickListener(v->pick(day,s->setDay(LocalDate.parse(s))));
        add(header,icon("search","搜索",this::search),-2,0,0).setTag("search");
        inboxBell=add(header,icon("bell","通知中心",this::notices),-2,0,0);
        quickButton=icon("plus","快记，长按选择新建类型",this::quickCapture);
        quickButton.setTag("create");quickButton.setOnLongClickListener(v->{chooseKind();return true;});
        FrameLayout.LayoutParams fab=new FrameLayout.LayoutParams(g.dp(56),g.dp(56),Gravity.END|Gravity.BOTTOM);
        fab.setMarginEnd(g.dp(20));fab.bottomMargin=g.dp(16);
        quickButton.setElevation(g.dp(4));todayPage.body.addView(quickButton,fab);
        todayPage.rows.setPadding(0,0,0,g.dp(88));
        lifePage.rows.setPadding(0,0,0,g.dp(24));
        pad(lifePage.header,16,10);
        String[] names={"计划","记录","工具"};
        for(int i=0;i<names.length;i++){
            final int section=i;
            TextView segment=sections[i]=add(lifePage.header,action(names[i],false,()->{
                if(section==2)showTools();else select(section==0?plansPage:recordsPage);
            }),0,1,0);
            segment.setTextSize(16);
        }
        pad(mePage.header,18,10);
        add(mePage.header,text("我的",28,ink,true),0,1,0);
        add(mePage.header,icon("search","搜索",this::search),-2,0,0);
        mePage.rows.setPadding(g.dp(16),0,g.dp(16),g.dp(32));
        styleHeaders();
    }
    private void styleHeaders(){
        dateTitle.setTextColor(ink);dateTitle.setBackground(g.touch(0,12));
        ((TextView)mePage.header.getChildAt(0)).setTextColor(ink);
        for(LinearLayout header:new LinearLayout[]{todayPage.header,mePage.header}){
            TextView search=(TextView)header.getChildAt(1);
            search.setBackground(g.touch(0,16));
            search.setCompoundDrawablesWithIntrinsicBounds(g.icon("search",21,ink),null,null,null);
        }
        inboxBell.setBackground(g.touch(0,16));updateBell();
        quickButton.setBackground(g.touch(accent,28));quickButton.setPadding(g.dp(15),0,g.dp(15),0);
        quickButton.setCompoundDrawablesWithIntrinsicBounds(g.icon("plus",26,g.buttonText),null,null,null);
    }
    private void draw(){
        if(shell==null||!accessible()||isDestroyed())return;
        if(shell.current()==COMPANION)return;
        if(shell.current()==ME){if(!deviceDetail)drawMe();return;}
        boolean today=shell.current()==TODAY;
        HomeShell.Page page=today?todayPage:lifePage;
        items=page.rows;viewport=page.scroll;
        items.removeAllViews();page.receipt.removeAllViews();
        if(today){
            String date=day.format(DateTimeFormatter.ofPattern("M月d日",Locale.CHINA));
            dateTitle.setText(date+(day.equals(LocalDate.now())?"  今天":""));
            dateTitle.setContentDescription(day+"，选择日期");updateBell();
        }else{
            for(int i=0;i<sections.length;i++){
                boolean on=lifeSection==i;
                sections[i].setSelected(on);sections[i].setTextColor(on?accent:muted);
                sections[i].setBackground(g.touch(on?surface:0,16));
            }
            if(lifeSection==2){drawTools();return;}
        }
        String[] p=parent.isEmpty()?null:store.one(parent);
        if(today){
            LinearLayout picker=add(items,box(true),-1,0,0);pad(picker,9,0);
            add(picker,icon("back","上周",()->setDay(day.minusWeeks(1))),-2,0,0);
            TextView range=add(picker,action(day.equals(LocalDate.now())?"本周":"回到今天",false,()->setDay(LocalDate.now())),0,1,0);
            range.setTextColor(day.equals(LocalDate.now())?muted:accent);
            add(picker,icon("next","下周",()->setDay(day.plusWeeks(1))),-2,0,0);
            week();
            if(timer.active())focusStrip();else if(offset==0)focusCard();
            LinearLayout section=add(items,box(true),-1,0,8);pad(section,18,0);
            String[] totals=store.record("mobileTaskTotals",day.toString(),LocalDate.now().toString());
            add(section,text(allowed(NOTES)?"安排与记录":"今日安排",18,ink,true),0,1,0);
            if(!totals[0].equals("0"))add(section,text("待办 "+totals[1]+"/"+totals[0],13,muted,false),-2,0,0);
            add(section,icon("plus","新建待办",()->create(3)),-2,0,0);
        }else{
            if(timer.active())focusStrip();
            LinearLayout group=add(items,box(true),-1,0,0);pad(group,16,6);
            group.setBackground(g.fill(paper,0,0));
            for(int ix:tab<=3?new int[]{1,2,3}:new int[]{4,6,5}){
                TextView t=add(group,action(ix==5?"目标":TABS[ix],false,()->select(ix)),0,1,0);
                pad(t,2,2);t.setSelected(ix==tab);t.setTextColor(ix==tab?accent:muted);
                t.setBackground(g.touch(ix==tab?surface:0,12));t.setTag("filter"+ix);
            }
            if(tab<=3)add(group,action("回顾",false,this::review),0,1,0);
            if(p!=null)pad(add(items,text(p[2],19,ink,true),-1,0,2),18,4);
            LinearLayout section=add(items,box(true),-1,0,2);pad(section,16,0);
            if(p!=null)add(section,action("上一级",false,this::goBack),-2,0,0);
            if(tab==4||tab<=3){
                TextView filter=add(section,action(filterName(),false,this::pickFilter),0,1,0);
                filter.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                filter.setSingleLine(true);filter.setEllipsize(TextUtils.TruncateAt.END);
            }
            if(tab>4)add(section,new View(this),0,1,0);
            int k=p==null?KINDS[tab]:p[1].equals("4")?5:3;
            if(tab==6&&calendarMode!=PlannerCalendar.LIST)
                add(section,icon("plus","在所选日期新建日程",()->newSlot(6,day,"","")),-2,0,0);
            else if(tab==6)add(section,action("返回本周",false,()->calendarAt(LocalDate.now(),PlannerCalendar.WEEK)),-2,0,0);
            if(tab==5&&parent.isEmpty())add(section,action("进度与归档",false,()->reviewPage("goals")),-2,0,0);
            if(tab==4)add(section,action("多选",false,()->batch().choose(taskFilter,offset)),-2,0,0);
            if(tab==1)add(section,action("批量排期",false,this::scheduleInbox),-2,0,0);
            if(tab!=6||calendarMode==PlannerCalendar.LIST)add(section,icon("plus","新建"+LifeStore.TYPES[k],()->create(k)),-2,0,0);
        }
        if(tab==6)new PlannerCalendar(this,store,g,items,day,calendarMode).render();
        if(tab!=6||calendarMode==PlannerCalendar.LIST){
            int count=0;
            LinearLayout cards=null;
            String pos=""+offset;
            try(Cursor c=tab==0?store.read("mobileAgenda",day.toString(),LocalDate.now().toString(),pos,allowed(NOTES)?"1":"0"):
                tab==4?store.read("mobileTaskPage",taskFilter,LocalDate.now().toString(),pos):
                tab<=3?store.read("mobileNotePage",""+KINDS[tab],noteFilter,pos,noteTag):
                tab==5?store.read("mobileGoalList",parent,pos):store.read("kind",""+KINDS[tab],pos)){
                while(c.moveToNext()){
                    if(++count>40)break;
                    if(cards==null){
                        LinearLayout inset=add(items,box(false),-1,0,0);pad(inset,16,0);
                        cards=add(inset,box(false),-1,0,0);cards.setBackground(g.fill(surface,16,0));
                        cards.setClipToOutline(true);
                    }
                    card(cards,LifeStore.fields(c));
                }
            }
            if(count==0){
                LinearLayout empty=add(items,box(false),-1,0,18);pad(empty,24,14);empty.setGravity(Gravity.CENTER);
                int k=p==null?KINDS[tab]:p[1].equals("4")?5:3;
                TextView t=add(empty,text(offset>0?"已到最后一页":today?"这一天，留一点给自己":"还没有"+LifeStore.TYPES[k],18,ink,true),-2,0,0);
                t.setGravity(Gravity.CENTER);t.setCompoundDrawablesWithIntrinsicBounds(null,g.icon("book",32,accent),null,null);t.setCompoundDrawablePadding(g.dp(14));
                if(offset==0)add(empty,action(today?"写一篇日记":"新建"+LifeStore.TYPES[k],false,()->create(today?1:k)),-2,0,10);
            }
            if(today&&offset==0&&!day.isAfter(LocalDate.now())&&(configured(this)&NOTES)==0)habitSummary();
            if(offset>0)add(items,action("上一页",false,()->{offset-=40;draw();}),-1,0,10);
            if(count>40)add(items,action("下一页",false,()->{offset+=40;draw();}),-1,0,10);
        }
        if(lastTasks!=null&&(tab==0||tab==4||tab==5)){
            LinearLayout undo=add(page.receipt,box(true),-1,0,0);pad(undo,14,0);undo.setBackground(g.fill(wash,0,0));
            add(undo,text(lastTasks.receipt(),14,ink,true),0,1,0);
            add(undo,action("撤销",false,()->{
                if(lastTasks!=null&&lastTasks.undo()){lastTasks=null;refresh();}
            }),-2,0,0);
            add(undo,action("关闭",false,()->{lastTasks=null;draw();}),-2,0,0);
        }else if(lastCapture!=null&&allowed(NOTES)){
            LinearLayout undo=add(page.receipt,box(true),-1,0,0);pad(undo,16,0);undo.setBackground(g.fill(wash,0,0));
            add(undo,text("已存入"+(lastCapture.get(0)[1].equals("3")?"待办":"收件箱")+" · "+lastCapture.size()+" 条",14,ink,true),0,1,0);
            add(undo,action("撤销",false,this::undoQuick),-2,0,0);
            add(undo,action("关闭",false,()->{lastCapture=null;page.receipt.removeView(undo);}),-2,0,0);
        }
    }
    private LinearLayout group(LinearLayout into,String name){
        TextView title=add(into,text(name,14,muted,true),-1,0,18);pad(title,6,0);
        return menuGroup(into);
    }
    private void drawTools(){
        LinearLayout area=add(items,box(false),-1,0,0);pad(area,16,0);
        LinearLayout tools=menuGroup(area);
        menuItem(tools,"clock","课程表",()->reviewPage("courses"));
        menuItem(tools,"overview","账本",()->reviewPage("ledger"));
        menuItem(tools,"done","习惯打卡",()->reviewPage("habits"));
    }
    private void drawMe(){
        LinearLayout content=mePage.rows;
        content.removeAllViews();
        LinearLayout status=group(content,"状态与设备");
        menuItem(status,"screen","本机状态",this::devices);
        menuItem(status,"cloud","设备组",()->openDevice(3));
        menuItem(status,"overview","应用用量与预算",()->startActivity(new Intent(this,UsageActivity.class)));
        LinearLayout privacy=group(content,"隐私与安全");
        menuItem(privacy,"lock","应用锁与模块锁",()->openDevice(2,"appLock"));
        menuItem(privacy,"shield","设备分享权限",()->openDevice(1));
        menuItem(privacy,"shield","开启隐私模式",this::enterShield);
        if(anyLock(this))menuItem(privacy,"lock","立即锁定",()->{
            releaseModules();lockNow();
            if(!enabled(this))note("私人模块已锁定");
        });
        LinearLayout data=group(content,"数据与备份");
        menuItem(data,"exchange","记录导入与导出",()->library(false));
        menuItem(data,"attach","附件与存储",()->library(true));
        menuItem(data,"storage","同步、备份与回收站",this::syncOptions);
        syncBadge=add(content,text("",13,muted,false),-1,0,5);pad(syncBadge,12,0);badge();
        LinearLayout prefs=group(content,"模型与偏好");
        menuItem(prefs,"chat","模型连接",()->openCompanion("models",""));
        menuItem(prefs,"bell","通知与免打扰",this::notices);
        menuItem(prefs,"settings","设置与外观",()->openDevice(2));
    }
    private void habitSummary(){
        String[] counts=store.record("mobileHabitSummary",day.toString(),""+(day.getDayOfWeek().getValue()-1));
        if(counts==null||"0".equals(counts[0]))return;
        LinearLayout row=add(items,box(true),-1,0,12);pad(row,15,2);row.setMinimumHeight(g.dp(54));
        row.setBackground(g.touch(surface,15));row.setFocusable(true);
        row.setOnClickListener(v->{if(accessible())reviewPage("habits");});
        add(row,text("习惯打卡",17,ink,true),0,1,0);
        TextView summary=add(row,text(counts[1]+" / "+counts[0]+" 已完成"+("0".equals(counts[2])?"":"  ·  跳过 "+counts[2]),14,muted,false),-2,0,0);
        summary.setCompoundDrawablePadding(g.dp(8));
        summary.setCompoundDrawablesWithIntrinsicBounds(null,null,g.icon("next",16,muted),null);
    }
    private void review(){reviewPage("review");}
    private void reviewPage(String page){
        launchModule(LibraryActivity.reviewMask(page),()->startActivityForResult(new Intent(this,LibraryActivity.class)
            .putExtra("review",true).putExtra("page",page).putExtra("day",day.toString()),81));
    }
    private void library(boolean files){
        launchModule(NOTES|ARCHIVE|MEDIA,()->startActivityForResult(
            new Intent(this,LibraryActivity.class).putExtra("files",files),81));
    }
    private LinearLayout menuGroup(LinearLayout into){
        LinearLayout rows=add(into,box(false),-1,0,12);
        rows.setBackground(g.fill(surface,16,0));return rows;
    }
    private void menuItem(LinearLayout rows,String name,String caption,Runnable start){
        if(rows.getChildCount()!=0){
            View separator=new View(this);separator.setBackgroundColor(rule);
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.6f)));
            line.leftMargin=g.dp(50);rows.addView(separator,line);
        }
        TextView row=add(rows,text(caption,16,ink,false),-1,0,0);
        row.setMinHeight(g.dp(52));row.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);pad(row,14,10);
        row.setCompoundDrawablePadding(g.dp(14));row.setBackground(g.touch(0,14));
        boolean local=name.equals("shield")||name.equals("lock");
        android.graphics.drawable.Drawable glyph=g.icon(name,22,accent);
        row.setCompoundDrawablesWithIntrinsicBounds(glyph,null,local?null:g.icon("next",15,muted),null);
        row.setOnClickListener(v->{if(accessible())start.run();});
    }
    private void focusCard(){
        LocalDate now=LocalDate.now();
        String clock=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT));
        String[] event=day.isBefore(now)?null:store.record("homeNext",day.toString(),day.equals(now)?clock:"00:00");
        String[] task=event==null?store.record("mobileNextTask",day.toString(),now.toString()):null;
        String hint,title,info;
        if(event!=null){
            hint=day.equals(now)&&event[2].compareTo(clock)<=0?"进行中":"下一项日程";
            title=event[1];info=event[2]+" – "+event[3];
        }else if(task!=null){
            String due=task[7];
            boolean following=task[4].equals("1");
            hint=following?"需要跟进":task[6].equals("3")?"高优先级待办":"待办";
            title=task[1];info=following?"跟进日  "+task[5]:!due.isEmpty()?(due.compareTo(now.toString())<0?"逾期 · ":"截止 ")+due:
                task[2].isEmpty()?"未排期":task[2].compareTo(now.toString())<0?"逾期 · "+task[2]:
                task[3].isEmpty()?"查看详情":task[3];
        }else{hint="陪伴";title="想聊点什么？";info="继续上次的对话";}
        LinearLayout margin=add(items,box(false),-1,0,13);pad(margin,16,0);
        LinearLayout panel=add(margin,box(true),-1,0,0);panel.setBackground(g.touch(surface,16));pad(panel,16,16);
        int color=accent;
        LinearLayout content=add(panel,box(false),0,1,0);
        add(content,text(hint,13,color,true),-1,0,0);
        TextView name=add(content,text(title,21,ink,true),-1,0,3);
        name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        add(content,text(info,14,muted,false),-1,0,3);
        ImageView arrow=add(panel,new ImageView(this),g.dp(20),0,0);arrow.setImageDrawable(g.icon("next",18,muted));
        panel.setOnClickListener(v->{
            if(event==null&&task==null){openChat();return;}
            String[] row=store.one(event!=null?event[0]:task[0]);
            if(row!=null)edit(row,true);else draw();
        });
    }
    private static final String[] TASK_KEYS={"all","today","ready","high","follow","waiting","blocked","upcoming","unscheduled","late","done"};
    private static final String[] TASK_NAMES={"全部待办","今天","可执行","高优先级","需要跟进","等待中","前置未完成","即将到来","未排期","已逾期","已完成"};
    private static final String[] NOTE_KEYS={"all","pinned","mood","tag"};
    private static final String[] NOTE_NAMES={"全部记录","已置顶","有心情","按标签筛选"};
    private String filterName(){
        if(tab!=4&&noteFilter.equals("tag"))return "#"+noteTag+"  ⌄";
        int i=Arrays.asList(tab==4?TASK_KEYS:NOTE_KEYS).indexOf(tab==4?taskFilter:noteFilter);
        return (tab==4?TASK_NAMES:NOTE_NAMES)[Math.max(0,i)]+"  ⌄";
    }
    private void pickFilter(){
        boolean tasks=tab==4;
        show(new AlertDialog.Builder(this).setTitle("选择列表").setItems(tasks?TASK_NAMES:NOTE_NAMES,(d,i)->{
            if(!tasks&&NOTE_KEYS[i].equals("tag")){pickTag();return;}
            if(tasks)taskFilter=TASK_KEYS[i];else noteFilter=NOTE_KEYS[i];
            offset=pages[tab]=positions[tab]=0;draw();
        }));
    }
    private void pickTag(){
        if(!allowed(NOTES))return;
        List<String> choices=new ArrayList<>(),labels=new ArrayList<>();
        try(Cursor c=store.read("mobileAllTags")){
            while(c.moveToNext()){
                choices.add(c.getString(0));labels.add("#"+c.getString(0)+"  ·  "+c.getString(1)+" 条");
            }
        }
        if(choices.isEmpty()){note("还没有标签，可在记录编辑页添加");return;}
        show(new AlertDialog.Builder(this).setTitle("常用标签").setItems(labels.toArray(new String[0]),(d,i)->{
            noteFilter="tag";noteTag=choices.get(i);offset=pages[tab]=positions[tab]=0;draw();
        }).setNegativeButton("取消",null).setNeutralButton("全部记录",(d,w)->{noteFilter="all";offset=0;draw();}));
    }
    private void scheduleInbox(){
        List<String[]> rows=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        try(Cursor c=store.read("mobileNotePage","0",noteFilter,""+offset,noteTag)){
            while(rows.size()<40&&c.moveToNext()){
                String[] row=store.one(c.getString(0));
                if(row==null||!"0".equals(row[1]))continue;
                rows.add(row);labels.add(row[2]+"\n"+row[4]);
            }
        }
        if(rows.isEmpty()){note("当前页没有可排期的记录");return;}
        boolean[] checked=new boolean[rows.size()];
        AlertDialog sheet=show(new AlertDialog.Builder(this).setTitle("转为待办 · 当前页")
            .setMultiChoiceItems(labels.toArray(new String[0]),checked,(d,i,on)->checked[i]=on)
            .setNegativeButton("取消",null).setPositiveButton("选日期",null));
        sheet.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            List<String[]> chosen=new ArrayList<>();
            for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(rows.get(i));
            if(chosen.isEmpty()){note("请选择要排期的记录");return;}
            pick(LocalDate.now(),date->{
                List<String[]> changes=new ArrayList<>();
                for(String[] old:chosen){
                    String[] next=old.clone();next[1]="3";next[4]=date;
                    if(!old[9].isEmpty()){
                        long days=java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(old[4]),LocalDate.parse(date));
                        next[9]=LocalDate.parse(old[9].substring(0,10)).plusDays(days)+old[9].substring(10);
                    }
                    changes.add(next);
                }
                show(new AlertDialog.Builder(this).setTitle("安排在 "+date+"？")
                    .setMessage("把 "+changes.size()+" 条收件箱记录转为待办，保留原有文字，已有提醒一起移动。")
                    .setNegativeButton("返回",null).setPositiveButton("确认排期",(d,i)->{
                        try{store.atomic(()->{
                            for(int j=0;j<changes.size();j++){
                                String[] next=changes.get(j);
                                if(!Arrays.equals(store.one(next[0]),chosen.get(j)))throw new IllegalStateException();
                                store.save(next);
                            }
                        });}catch(RuntimeException e){sheet.dismiss();draw();note("未排期，请核对记录和提醒后重试");return;}
                        sheet.dismiss();
                        if(lastCapture!=null)for(String[] old:lastCapture)
                            if(changes.stream().anyMatch(row->row[0].equals(old[0]))){lastCapture=null;break;}
                        savedToday(LocalDate.parse(date));
                        note("已安排 "+changes.size()+" 项待办");
                    }));
            });
        });
    }
    private void completeFocus(String id){
        changeTaskCompletion(id,true,()->{refresh();note("已完成待办");});
    }
    void changeTaskCompletion(String id,boolean done,Runnable after){
        if(!accessible())return;
        String[] row=store.one(id);
        if(row==null||!"3".equals(row[1])){note("待办已变更");draw();return;}
        if(row[8].equals(done?"1":"0")){after.run();return;}
        String version=store.revision();
        TaskPlan plan=TaskPlan.read(store,id);
        Runnable apply=()->{
            if(!accessible())return;
            try{store.atomic(()->{
                if(!version.equals(store.revision())||!Arrays.equals(store.one(id),row))throw new TaskPlan.Changed();
                store.change("toggle",id);
                if(done)ReviewStore.taskFinished(store,id);
            });}catch(RuntimeException e){note("待办已有变化，请重新打开");draw();return;}
            after.run();
        };
        String issues=done?TaskPlan.completionNotice(plan,Collections.emptySet()):"";
        if(done&&id.equals(timer.task()))issues+=(issues.isEmpty()?"":"，")+"专注计时仍在继续";
        if(issues.isEmpty()){apply.run();return;}
        show(new AlertDialog.Builder(this).setTitle("仍然完成这项待办？")
            .setMessage(issues+"。仅更新这项待办，保留原有的子任务和关联。")
            .setNegativeButton("返回",null).setPositiveButton("仍然完成",(d,i)->apply.run()));
    }
    private void focusStrip(){
        String[] task=store.one(timer.task());
        LinearLayout strip=add(items,box(true),-1,0,0);pad(strip,16,4);
        strip.setBackground(g.touch(wash,16));
        TextView name=add(strip,text(task==null||!"3".equals(task[1])?"专注":task[2],15,accent,true),0,1,0);
        name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);
        Runnable open=()->timer.show(store,this::draw,this::openFocusedTask);
        TextView countdown=add(strip,action(timer.label(),false,open),-2,0,0);
        strip.setOnClickListener(v->open.run());
        countdown.post(new Runnable(){
            public void run(){
                if(!visible||!countdown.isShown()||!timer.active())return;
                countdown.setText(timer.label());
                if(timer.running())countdown.postDelayed(this,1000);
            }
        });
    }
    private void openFocusedTask(String id){
        String[] row=store.one(id);
        if(row!=null&&row[1].equals("3"))edit(row,true);
        else note("这项待办已移除");
    }
    private TaskBatch batch(){
        return new TaskBatch(this,store,timer::task,batch->{lastTasks=batch;refresh();});
    }
    private void taskMenu(String id){
        String[] row=store.one(id);
        if(row==null||!"3".equals(row[1])){draw();return;}
        show(new AlertDialog.Builder(this).setTitle(row[2]).setItems(
          new String[]{"开始专注","移到今天","移到明天","选择日期","编辑待办","设置优先级","等待与跟进","日历与重复安排"},(d,i)->{
            if(i==0){timer.choose(id,store,this::draw,this::openFocusedTask);return;}
            if(i==4){edit(row,true);return;}
            if(i==7){new ScheduleActions(this,store).options(id,day);return;}
            if(i>=5){batch().optionsFor(row,i-5);return;}
            if(i==3)pick(row[4].isEmpty()?LocalDate.now():LocalDate.parse(row[4]),date->reschedule(row,date));
            else reschedule(row,LocalDate.now().plusDays(i-1).toString());
        }));
    }
    private void reschedule(String[] old,String date){
        new ScheduleActions(this,store).move(old[0],LocalDate.parse(date),null);
    }
    private void quickCapture(){requireModules(NOTES,this::openCapture);}
    private void openCapture(){
        if(editor!=null&&editor.isShowing())return;
        Dialog sheet=new Dialog(this,g.dark?android.R.style.Theme_Material_Dialog_NoActionBar:
            android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        editor=sheet;
        Window w=sheet.getWindow();w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        w.setGravity(Gravity.BOTTOM);w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        ScrollView scroll=new ScrollView(this);scroll.setBackground(g.fill(paper,23,0));
        LinearLayout form=box(false);pad(form,20,16);scroll.addView(form);
        LinearLayout header=add(form,box(true),-1,0,0);
        add(header,text("快记",21,ink,true),0,1,0);
        add(header,action("收起",false,sheet::dismiss),-2,0,0);
        EditText input=field(form,"写下想法，或每行一件事",quickDraft,8192,true);
        input.setSelection(input.length());input.setGravity(Gravity.TOP);input.setTextColor(ink);
        input.setHintTextColor(muted);input.setTextSize(17);input.setMinLines(2);input.setMaxLines(5);
        input.setBackground(g.fill(wash,14,0));pad(input,14,12);
        LinearLayout targets=add(form,box(true),-1,0,8);
        TextView inbox=add(targets,action("收件箱",false,()->{}),0,1,0);
        TextView task=add(targets,action("今日待办",false,()->{}),0,1,0);
        Runnable tint=()->{
            inbox.setSelected(!quickTask);task.setSelected(quickTask);
            inbox.setBackground(g.touch(quickTask?0:wash,14));task.setBackground(g.touch(quickTask?wash:0,14));
            inbox.setTextColor(quickTask?muted:accent);task.setTextColor(quickTask?accent:muted);
        };
        inbox.setOnClickListener(v->{quickTask=false;tint.run();});
        task.setOnClickListener(v->{quickTask=true;tint.run();});tint.run();
        add(form,text("多行可逐条勾选，段落间有空行时合为一条。",13,muted,false),-1,0,8);
        add(form,action("保存快记",true,()->{
            List<String> lines=QuickCapture.lines(input.getText().toString());
            if(lines.isEmpty()){input.setError("请先写下内容");return;}
            if(lines.size()>50){input.setError("每次最多 50 条");return;}
            boolean[] keep=new boolean[lines.size()];Arrays.fill(keep,true);
            Runnable save=()->{
                List<String[]> rows=new ArrayList<>();List<String> left=new ArrayList<>();
                for(int i=0;i<lines.size();i++){
                    String content=lines.get(i);
                    if(!keep[i]){left.add(content);continue;}
                    String[] row=LifeStore.fresh(quickTask?3:0,LocalDate.now().toString(),"");
                    row[2]=QuickCapture.title(content);
                    if(!content.equals(row[2]))row[3]=content;
                    rows.add(row);
                }
                if(rows.isEmpty()){note("请至少选中一条");return;}
                try{store.atomic(()->{for(String[] r:rows)store.save(r);});}
                catch(RuntimeException ex){note("未保存，请检查存储空间后重试");return;}
                lastCapture=rows;input.setText(String.join("\n",left));sheet.dismiss();
                quickTask=false;savedToday(LocalDate.now());
                if(!left.isEmpty())note("未选内容留在快记中");
            };
            if(lines.size()==1)save.run();
            else show(new AlertDialog.Builder(this).setTitle("选择要保存的内容")
                .setMultiChoiceItems(lines.toArray(new String[0]),keep,(d,i,on)->keep[i]=on)
                .setNegativeButton("返回编辑",null).setPositiveButton("确认保存",(d,i)->save.run()));
        }),-1,0,12);
        add(form,action("其他类型",false,()->{sheet.dismiss();chooseKind();}),-1,0,2);
        sheet.setOnDismissListener(d->{releaseHome();quickDraft=input.getText().toString();if(again&&!isDestroyed())queue(750);});
        sheet.setContentView(scroll);sheet.show();w.setLayout(Math.min(g.dp(620),getResources().getDisplayMetrics().widthPixels),-2);
        input.requestFocus();
    }
    private void undoQuick(){requireModules(NOTES,this::undoCapture);}
    private void undoCapture(){
        List<String[]> rows=lastCapture;
        if(rows==null)return;
        try{
            store.atomic(()->{
                for(String[] row:rows)if(!Arrays.equals(row,store.one(row[0]))||
                    store.flags(row[0])!=0||store.hasFiles(row[0])||store.hasNoteInfo(row[0])||TaskPlan.annotated(store,row[0])||store.record("androidAnnotated",row[0])!=null||row[0].equals(timer.task()))throw new IllegalStateException();
                for(String[] row:rows)store.execute("delete",row[0]);
            });
        }catch(RuntimeException ex){note("无法撤销，请检查记录是否已修改");return;}
        lastCapture=null;refresh();note("已撤销本次快记");
    }
    private void chooseKind(){
        show(new AlertDialog.Builder(this).setTitle("新建").setItems(LifeStore.TYPES,(d,k)->create(k)));
    }
    private void create(int kind){
        String date=tab==0||tab==6&&(kind==6||kind==3)?day.toString():kind<=1 || kind==6?LocalDate.now().toString():"";
        edit(LifeStore.fresh(kind,date,parent),false);
    }
    private void card(LinearLayout cards,String[] r){
        int k=Integer.parseInt(r[1]);boolean task=k==3,done=r[8].equals("1"),tree=k==4||k==5;
        boolean late=task && !done && !r[4].isEmpty() && r[4].compareTo(LocalDate.now().toString())<0;
        String[] extra=task||k<3?store.record("androidDetail",r[0]):null;
        if(extra!=null&&!extra[2].isEmpty())late=task&&!done&&extra[2].compareTo(LocalDate.now().toString())<0;
        if(cards.getChildCount()>0){
            View divider=new View(this);divider.setBackgroundColor(rule);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.5f)));
            lp.leftMargin=g.dp(62);lp.rightMargin=g.dp(16);cards.addView(divider,lp);
        }
        LinearLayout line=add(cards,box(true),-1,0,0);line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(g.dp(6),g.dp(8),g.dp(4),g.dp(8));line.setMinimumHeight(g.dp(68));
        Runnable open=()->{String[] current=store.one(r[0]);if(current!=null)edit(current,true);else draw();};
        line.setBackground(g.touch(surface,0));line.setOnClickListener(v->open.run());
        TextView mark=add(line,icon("",task?(done?"撤销完成":"完成待办"):"打开"+LifeStore.TYPES[k],
            task?()->changeTaskCompletion(r[0],!done,this::refresh):open),-2,0,0);
        String symbol=task?(done?"done":"todo"):new String[]{"edit","book","note","task","plan","plan","clock"}[k];
        mark.setCompoundDrawablesWithIntrinsicBounds(g.icon(symbol,20,accent),null,null,null);
        if(!task)mark.setBackground(g.touch(0,16));
        LinearLayout body=add(line,box(false),0,1,0);body.setPadding(g.dp(8),0,g.dp(6),g.dp(6));
        TextView title=add(body,text(r[2],17,done?muted:ink,!task),-1,0,4);
        title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        if(done)title.setPaintFlags(title.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
        String when=tab==0 && !late?"":r[4]+" ";
        when+=r[5]+(r[6].isEmpty()?"":" – "+r[6]);
        if(tree)when=r[11]+" / "+r[10]+" 已完成";
        String meta=(tab==0?LifeStore.TYPES[k]+"  ":"")+when.trim();
        if(late)meta+="  逾期";
        if(extra!=null&&task&&!extra[2].isEmpty())meta+="  截止 "+extra[2];
        if(task){
            String[] plan=store.record("mobileTaskSummary",r[0]);
            if(plan!=null){
                if(!"0".equals(plan[0]))meta+="  "+TaskPlan.PRIORITIES[Integer.parseInt(plan[0])];
                if(!done&&"1".equals(plan[1]))meta+=plan[2].isEmpty()?"  等待中":"  "+plan[2]+" 跟进";
                if(!done&&!"0".equals(plan[7]))meta+="  "+plan[7]+" 项前置未完成";
                if(!"0".equals(plan[5]))meta+="  子任务 "+plan[6]+"/"+plan[5];
                if(!"0".equals(plan[3]))meta+="  预计 "+plan[3]+" 分钟";
            }
        }
        if(extra!=null&&k<3)meta+=(extra[3].equals("1")?"  已置顶":"")+"  "+extra[4];
        if(k<3&&allowed(NOTES)){
            List<String> tags=NoteTools.labels(store,r[0]);
            if(!tags.isEmpty())meta+="  #"+String.join("  #",tags.subList(0,Math.min(3,tags.size())))+(tags.size()>3?"  …":"");
        }
        int privacy=store.flags(r[0]);
        if(privacy!=0)meta+="  "+LifeStore.label(privacy);
        if((configured(this)&MEDIA)==0){
            String count=store.record("mobileFileCount",r[0])[0];
            if(!count.equals("0"))meta+="  "+count+" 个附件";
        }
        if(!meta.trim().isEmpty())add(body,text(meta.trim(),13,late?g.warning:muted,false),-1,0,2);
        if(!r[3].isEmpty() && !r[3].equals(r[2]))add(body,text(r[3],14,muted,false),-1,0,4).setMaxLines(2);
        if(!r[9].isEmpty()&&!done)add(body,text("提醒  "+r[9],12,muted,false),-1,0,4);
        if((k==3||k==6)&&store.record("mobileSeries",r[0])!=null)add(body,text("重复安排",13,accent,false),-1,0,2);
        if(k==6)add(line,icon("more","调整日程和重复安排",()->new ScheduleActions(this,store).options(r[0],day)),-2,0,0);
        if(tree)add(line,icon("next","展开",()->{if(tab!=5)select(5);parent=r[0];offset=0;draw();viewport.scrollTo(0,0);}),-2,0,0);
        if(task&&!done)add(line,icon("more","专注、改期和任务安排",()->taskMenu(r[0])),-2,0,0);
        if(k<3)add(line,icon("more","整理记录",()->noteActions(r[0])),-2,0,0);
    }
    private void savedToday(LocalDate date){
        if(shell.current()!=TODAY)activate(TODAY);
        tab=0;parent="";day=date;refresh();
    }
    void refresh(){
        try{LifeReminder.schedule(this,store);}catch(RuntimeException ignored){note("已保存，系统暂时无法安排提醒");}
        offset=0;draw();queue(1800);
    }
    void time(String current,java.util.function.Consumer<String> assign){
        LocalTime t=LocalTime.of(9,0);
        try{t=LocalTime.parse(current);}catch(Exception ignored){}
        TimePickerDialog dialog=new TimePickerDialog(this,(d,h,m)->assign.accept(String.format(Locale.ROOT,"%02d:%02d",h,m)),t.getHour(),t.getMinute(),true);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private String[] metadata(String id){
        String[] detail=store.record("androidDetail",id);
        return detail==null?new String[]{"","0","","0",""}:detail;
    }
    private void writeMetadata(String id,String[] info){
        store.execute("androidDetailSave",id,info[0],info[1],info[2],info[3],info[4]);
    }
    private void noteActions(String id){
        String[] row=store.one(id);
        if(row==null)return;
        String[] info=metadata(id);
        show(new AlertDialog.Builder(this).setTitle(row[2]).setItems(
            new String[]{info[3].equals("1")?"取消置顶":"置顶","标记心情","从原文创建待办"},(d,i)->{
                if(i==0){info[3]=info[3].equals("1")?"0":"1";writeMetadata(id,info);draw();}
                else if(i==1){
                    String[] moods={"开心","平静","疲惫","焦虑","难过","清除心情"};
                    show(new AlertDialog.Builder(this).setTitle("此刻的心情").setItems(moods,(m,n)->{
                        info[4]=n==5?"":moods[n];writeMetadata(id,info);draw();
                    }));
                }else fromNote(row,row[3],0,false);
            }));
    }
    private void fromNote(String[] source,String content,int pos,boolean selection){
        String[] task=LifeStore.fresh(3,LocalDate.now().toString(),"");
        task[2]=selection?QuickCapture.title(content.trim().replace('\n',' ')):source[2];
        task[3]=content;
        edit(task,false,source[0],pos);
    }
    private void edit(String[] r,boolean exists){
        edit(r,exists,"",0);
    }
    private void edit(String[] r,boolean exists,String source,int sourcePosition){
        if(r!=null&&(Integer.parseInt(r[1])<3||!source.isEmpty())){
            requireModules(NOTES,()->showEditor(r,exists,source,sourcePosition));return;
        }
        showEditor(r,exists,source,sourcePosition);
    }
    private void showEditor(String[] r,boolean exists,String source,int sourcePosition){
        if(r==null){note("原记录已不存在");return;}
        String[] info=metadata(r[0]);
        if(!source.isEmpty()){info[0]=source;info[1]=""+sourcePosition;}
        LinearLayout page=box(false);page.setBackgroundColor(paper);pad(page,12,10);
        LinearLayout bar=add(page,box(true),-1,0,0);
        TextView close=add(bar,action("取消",false,()->{}),-2,0,0);
        Spinner kind=add(bar,new Spinner(this),0,1,0);
        kind.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,LifeStore.TYPES));
        kind.setSelection(Integer.parseInt(r[1]));
        TextView save=add(bar,action("完成",true,()->{}),-2,0,0);save.setTag("save");save.setBackground(g.touch(accent,24));
        separator(page);
        ScrollView scroll=new ScrollView(this);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout form=box(false);scroll.addView(form);pad(form,10,10);
        EditText title=field(form,"标题",r[2],96,false),body=field(form,"写下此刻的想法…",r[3],8192,true);
        title.setTag("title");body.setTag("body");
        for(EditText e:new EditText[]{title,body}){e.setBackground(null);pad(e,1,7);e.setTextColor(ink);e.setHintTextColor(muted);}
        title.setTextSize(24);title.setTypeface(Typeface.DEFAULT_BOLD);body.setTextSize(17);body.setLineSpacing(0,1.35f);
        body.setMinLines(5);body.setMaxLines(Integer.MAX_VALUE);body.setGravity(Gravity.TOP|Gravity.START);
        LinearLayout details=add(form,box(false),-1,0,0);
        TextView expand=action("日期与提醒",false,()->{});
        form.addView(expand,1,new LinearLayout.LayoutParams(-1,-2));expand.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);pad(expand,0,0);
        form.removeView(details);form.addView(details,2);
        details.setBackground(g.fill(surface,18,0));pad(details,12,10);
        TextView due=add(details,action("",false,()->{}),-1,0,0);
        Runnable showDue=()->due.setText(info[2].isEmpty()?"添加截止日":"截止日   "+info[2]);
        showDue.run();
        due.setOnClickListener(v->show(new AlertDialog.Builder(this).setTitle("截止日 · 仅本机")
            .setItems(new String[]{"选择截止日","清除截止日"},(dialog,i)->{
                if(i==1){info[2]="";showDue.run();}
                else pick(info[2].isEmpty()?LocalDate.now():LocalDate.parse(info[2]),s->{info[2]=s;showDue.run();});
            })));
        LinearLayout row=add(details,box(true),-1,0,4);
        EditText date=field(row,"日期",r[4],10,false);
        date.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout times=add(details,box(true),-1,0,2);
        EditText start=field(times,"开始时间",r[5],5,false),end=field(times,"结束时间",r[6],5,false);
        for(EditText e:new EditText[]{start,end}){
            e.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            e.setOnClickListener(v->time(e.getText().toString(),e::setText));
        }
        LinearLayout reminders=add(details,box(true),-1,0,2);
        EditText alarm=field(reminders,"不提醒",r[9],16,false);alarm.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        add(row,action("选日期",false,()->{
            LocalDate current=day;try{current=LocalDate.parse(date.getText());}catch(Exception ignored){}
            LocalDate before=current;
            pick(current,s->{
                String previous=date.getText().toString().trim(),oldAlarm=alarm.getText().toString().trim();
                date.setText(s);
                if(!oldAlarm.isEmpty()&&before.toString().equals(previous)&&!s.equals(previous)){
                    try{
                        long delta=java.time.temporal.ChronoUnit.DAYS.between(before,LocalDate.parse(s));
                        String shifted=LocalDate.parse(oldAlarm.substring(0,10)).plusDays(delta)+oldAlarm.substring(10);
                        show(new AlertDialog.Builder(this).setTitle("同步调整提醒？").setMessage(shifted)
                            .setNegativeButton("保持原时间",null).setPositiveButton("一起调整",(d,i)->alarm.setText(shifted)));
                    }catch(RuntimeException invalid){note("请核对提醒格式");}
                }
            });
        }),-2,0,0);
        add(reminders,action("设提醒",false,()->{
            LocalDate current=day;try{current=LocalDate.parse(date.getText());}catch(Exception ignored){}
            pick(current,d->time(start.getText().toString(),t->alarm.setText(d+" "+t)));
        }),-2,0,0);
        for(EditText e:new EditText[]{date,start,end,alarm}){e.setTextColor(ink);e.setHintTextColor(muted);e.setTextSize(14);}
        Runnable describe=()->{
            String d=date.getText().toString(),t=start.getText().toString();
            expand.setText(details.getVisibility()==View.VISIBLE?"收起日期与提醒":
                (d.isEmpty()?"日期与提醒":d)+(t.isEmpty()?"":"  "+t)+(alarm.length()>0?"  ·  有提醒":""));
            expand.setCompoundDrawablesWithIntrinsicBounds(g.icon("day",17,accent),null,g.icon("next",16,accent),null);
            expand.setCompoundDrawablePadding(g.dp(8));
        };
        details.setVisibility(r[1].equals("6")?View.VISIBLE:View.GONE);describe.run();
        expand.setTag("details");expand.setOnClickListener(v->{details.setVisibility(details.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);describe.run();});
        Spinner link=add(form,new Spinner(this),-1,0,6);ArrayList<String> ids=new ArrayList<>();
        form.removeView(link);form.addView(link,3);
        NoteTools writing=new NoteTools(this,store,g,r[0],title,body,date);
        add(form,writing.panel,-1,0,8);writing.visible(Integer.parseInt(r[1])<3);
        TaskEditor taskPlan=new TaskEditor(this,store,g,r[0],r[1].equals("3"));
        add(form,taskPlan.panel,-1,0,12);
        kind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> v){}
            public void onItemSelected(AdapterView<?> v,View item,int at,long id){
                due.setVisibility(at==3?View.VISIBLE:View.GONE);
                taskPlan.panel.setVisibility(at==3?View.VISIBLE:View.GONE);writing.visible(at<3);
                if(at==6){details.setVisibility(View.VISIBLE);describe.run();}
                title.setHint(at<3?"标题（选填）":LifeStore.TYPES[at]+"名称");
                ids.clear();link.setVisibility(at==3||at==5?View.VISIBLE:View.GONE);
                if(at!=3 && at!=5)return;
                List<String> names=new ArrayList<>();ids.add("");names.add(at==3?"独立待办 · 可关联里程碑":"请选择所属目标");
                try(Cursor c=store.read("parents",at==3?"5":"4",r[7])){
                    while(c.moveToNext()){ids.add(c.getString(0));names.add(c.getString(1));}
                }
                link.setAdapter(new ArrayAdapter<>(LifeActivity.this,android.R.layout.simple_spinner_dropdown_item,names));
                link.setSelection(Math.max(0,ids.indexOf(r[7])));
            }
        });
        int originalFlags=store.flags(r[0]),inherited=store.inherited(r,info[0]);
        int initial=originalFlags|inherited|(sharingFiles?1:0);
        LinearLayout privacy=add(form,box(false),-1,0,12);
        privacy.setBackground(g.fill(surface,18,0));pad(privacy,14,5);
        TextView scope=add(privacy,action("",false,()->{}),-1,0,0);
        scope.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);pad(scope,0,0);
        LinearLayout choices=add(privacy,box(false),-1,0,0);
        choices.setVisibility(View.GONE);
        Switch local=add(choices,new Switch(this),-1,0,0),noAI=add(choices,new Switch(this),-1,0,0);
        local.setText("仅本机");noAI.setText("禁止 AI 读取");
        local.setChecked((initial&1)!=0);noAI.setChecked((initial&2)!=0);
        local.setEnabled((inherited&1)==0);noAI.setEnabled((inherited&2)==0);
        java.util.function.IntSupplier mask=()->(local.isChecked()?1:0)|(noAI.isChecked()?2:0);
        Runnable describePrivacy=()->scope.setText("隐私    "+(mask.getAsInt()==0?"默认":LifeStore.label(mask.getAsInt()))+"  ›");
        for(Switch option:new Switch[]{local,noAI}){
            option.setTextColor(ink);option.setMinHeight(g.dp(48));
            option.setOnCheckedChangeListener((b,checked)->describePrivacy.run());
        }
        add(choices,text("启用任一限制后，不再同步、导出或提供给 AI。派生待办和下级计划继承限制。已发送和传输中的副本无法收回。"+
            (inherited!=0?" 灰色选项由来源或上级决定。":""),13,muted,false),-1,0,6);
        scope.setOnClickListener(v->choices.setVisibility(choices.getVisibility()==View.GONE?View.VISIBLE:View.GONE));
        describePrivacy.run();
        String[] originalDetails=store.record("androidDetail",r[0]);
        EditorFiles files=new EditorFiles(this,store,g,r[0]);editorFiles=files;
        add(form,files.panel,-1,0,12);
        java.util.function.BooleanSupplier unchanged=()->!files.dirty()&&!taskPlan.dirty()&&!writing.dirty()&&mask.getAsInt()==initial&&
            title.getText().toString().equals(r[2])&&body.getText().toString().equals(r[3])&&info[2].equals(metadata(r[0])[2])&&
               date.getText().toString().equals(r[4])&&start.getText().toString().equals(r[5])&&end.getText().toString().equals(r[6])&&
               alarm.getText().toString().equals(r[9])&&kind.getSelectedItemPosition()==Integer.parseInt(r[1])&&
               (ids.isEmpty() || (link.getSelectedItemPosition()>=0&&ids.get(link.getSelectedItemPosition()).equals(r[7])));
        if(exists && Integer.parseInt(r[1])<3){
            Runnable convert=()->{
                if(!unchanged.getAsBoolean()){
                    note("请先保存原文的修改");return;
                }
                int a=Math.min(body.getSelectionStart(),body.getSelectionEnd());
                int b=Math.max(body.getSelectionStart(),body.getSelectionEnd());
                boolean selected=a>=0&&b>a;
                String content=selected?r[3].substring(a,b):r[3];
                editor.dismiss();fromNote(r,content,selected?a:0,selected);
            };
            body.setCustomSelectionActionModeCallback(new ActionMode.Callback(){
                public boolean onCreateActionMode(ActionMode mode,Menu menu){menu.add(0,9467,0,"转为待办");return true;}
                public boolean onPrepareActionMode(ActionMode mode,Menu menu){return false;}
                public boolean onActionItemClicked(ActionMode mode,MenuItem item){
                    if(item.getItemId()!=9467)return false;
                    convert.run();mode.finish();return true;
                }
                public void onDestroyActionMode(ActionMode mode){}
            });
            add(form,action("保留原文，另建待办",false,convert),-1,0,12);
        }
        if(exists&&r[1].equals("3")&&r[8].equals("0")){
            add(form,action(timer.active()?"查看当前专注":"开始专注",false,()->{
                if(!unchanged.getAsBoolean()){note("请先保存当前修改");return;}
                editor.dismiss();timer.choose(r[0],store,this::draw,this::openFocusedTask);
            }),-1,0,8);
        }
        TextView delete=exists?add(form,action("移到回收站",false,()->{}),-1,0,6):null;
        if(delete!=null)delete.setTextColor(g.warning);
        editor=new Dialog(this,g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        editor.setCancelable(false);
        editor.setOnDismissListener(d->{
            files.close();if(editorFiles==files)editorFiles=null;
            if(sharingFiles){sharingFiles=false;if(!isFinishing()&&!isDestroyed())finish();return;}
            releaseHome();
            if(again&&!isDestroyed())queue(750);
            if(!isDestroyed()&&LifeReminder.OPEN.equals(getIntent().getAction())&&shell!=null)shell.post(this::notices);
            if(searchPanel!=null&&!isDestroyed())searchPanel.refresh();
        });
        Window win=editor.getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(paper));
        if(Build.VERSION.SDK_INT>=30){
            win.setDecorFitsSystemWindows(false);
            page.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                int gutter=Math.max(g.dp(12),(v.getWidth()-g.dp(640))/2);
                v.setPadding(in.left+gutter,in.top+g.dp(8),in.right+gutter,in.bottom+g.dp(10));return i;
            });
        }
        editor.setContentView(page);editor.show();win.setLayout(-1,-1);
        if(exists&&r[1].equals("3")&&!info[0].isEmpty())add(form,action("查看原文",false,()->{
            if(!unchanged.getAsBoolean()){note("请先保存当前修改");return;}
            String[] original=store.one(info[0]);
            if(original==null||Integer.parseInt(original[1])>2){note("原文已移除");return;}
            editor.dismiss();edit(original,true,"",Integer.parseInt(info[1]));
        }),-1,0,0);
        if(exists&&sourcePosition>0)body.post(()->{
            int position=Math.min(sourcePosition,body.length());
            body.requestFocus();body.setSelection(position);
            if(body.getLayout()!=null)scroll.smoothScrollTo(0,body.getTop()+body.getLayout().getLineTop(body.getLayout().getLineForOffset(position)));
        });
        Runnable cancel=()->{
            if(!sharingFiles&&unchanged.getAsBoolean()){
                editor.dismiss();return;
            }
            show(new AlertDialog.Builder(this).setTitle("放弃未保存的更改？").setNegativeButton("继续写",null)
                .setPositiveButton("放弃",(d,w)->editor.dismiss()));
        };
        close.setTag("cancel");close.setOnClickListener(v->cancel.run());
        if(Build.VERSION.SDK_INT>=33)win.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cancel::run);
        editor.setOnKeyListener((d,key,e)->{
            if(key!=KeyEvent.KEYCODE_BACK)return false;
            if(e.getAction()==KeyEvent.ACTION_UP)cancel.run();return true;
        });
        if(!exists){
            EditText first=Integer.parseInt(r[1])<3?body:title;first.requestFocus();
            first.post(()->getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(first,0));
        }
        if(exists&&ScheduleActions.supports(r)){
            if(!r[4].isEmpty()&&("0".equals(r[8])||store.record("mobileSeries",r[0])!=null))
                add(form,action(store.record("mobileSeries",r[0])==null?"设为重复事项":"管理重复系列",false,()->{
                    if(!unchanged.getAsBoolean()){note("请先保存本次修改");return;}
                    editor.dismiss();new RepeatSeries(new ScheduleActions(this,store)).menu(r);
                }),-1,0,8);
            delete.setOnClickListener(v->new ScheduleActions(this,store).remove(r,false,()->{editor.dismiss();refresh();}));
        }else if(exists)delete.setOnClickListener(v->show(new AlertDialog.Builder(this).setTitle("将这条记录移到回收站？")
            .setNegativeButton("取消",null).setPositiveButton("移到回收站",(d,w)->{
                try{store.change("delete",r[0]);}catch(RuntimeException e){note("请先移走下级内容，再删除计划");return;}
                editor.dismiss();refresh();
            })));
        Runnable commitEdit=()->{
            int k=kind.getSelectedItemPosition();String[] a=r.clone();
            a[1]=""+k;a[2]=title.getText().toString().trim();a[3]=body.getText().toString();
            a[4]=date.getText().toString().trim();a[5]=start.getText().toString().trim();a[6]=end.getText().toString().trim();
            a[7]=(k==3||k==5)&&link.getSelectedItemPosition()>=0&&!ids.isEmpty()?ids.get(link.getSelectedItemPosition()):"";
            if(k!=3)a[8]="0";a[9]=alarm.getText().toString().trim();
            if(a[2].isEmpty() && !a[3].trim().isEmpty() && k<3){
                String first=a[3].trim().split("\\r?\\n",2)[0];
                a[2]=first.substring(0,first.offsetByCodePoints(0,Math.min(32,first.codePointCount(0,first.length()))));
            }
            if(a[2].isEmpty()&&k<3)a[2]=files.attachmentTitle();
            if(a[2].isEmpty()){title.setError("请填写标题");return;}
            if(k==5 && a[7].isEmpty()){note("请先创建并选择一个目标");return;}
            if(k==6 && (a[5].isEmpty()||a[6].isEmpty())){note("日程需要日期和起止时间");return;}
            if(k<=1 && a[4].isEmpty())a[4]=LocalDate.now().toString();
            if(k>=3&&writing.dirty()){note("有未保存的标签，请先按记录类型保存");return;}
            if(k!=3&&taskPlan.dirty()){note("有未保存的任务安排，请切回待办保存");return;}
            String[] meta=info.clone();int chosen=mask.getAsInt();
            if(k!=3){meta[0]="";meta[1]="0";meta[2]="";}
            if(k>=3){meta[3]="0";meta[4]="";}
            new ScheduleActions(this,store).reviewEditor(r,a,exists,meta[2],applySchedule->
                files.save(r,exists,originalFlags,originalDetails,db->{
                applySchedule.accept(db);
                if(exists&&!Arrays.equals(r,db.one(r[0])))throw new TaskPlan.Changed("内容已经变更，请重新打开记录");
                if(!r[1].equals(a[1])&&ScheduleActions.supports(r)&&TaskPlan.annotated(db,r[0]))db.execute("mobileKeepTask",r[0]);
                db.protect(a,info[0],chosen);
                db.save(a);
                db.execute("androidDetailSave",a[0],meta[0],meta[1],meta[2],meta[3],meta[4]);
                if(k==3)taskPlan.save(db);
                if(k<3)writing.save(db);
            },()->{
                if(sharingFiles){setResult(RESULT_OK);note("已保存到"+LifeStore.TYPES[k]);}
                editor.dismiss();refresh();
                if(!a[9].isEmpty()&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},7);
            },()->{details.setVisibility(View.VISIBLE);describe.run();note("请检查日期、时间先后、计划层级和可用空间");}));
        };
        Runnable verifyEdit=()->{
            if((originalFlags!=0||sharingFiles)&&mask.getAsInt()==0)show(new AlertDialog.Builder(this).setTitle("移除这条记录的限制？")
                .setMessage("保存后，这条记录可以参与同步、备份和 AI 引用。下级记录保留原限制。")
                .setNegativeButton("取消",null).setPositiveButton("移除并保存",(d,i)->requireModules(kind.getSelectedItemPosition()<3?NOTES:0,commitEdit)));
            else if(kind.getSelectedItemPosition()<3)requireModules(NOTES,commitEdit);
            else commitEdit.run();
        };
        save.setOnClickListener(v->{
            if(ScheduleActions.supports(r)&&kind.getSelectedItemPosition()!=Integer.parseInt(r[1])&&TaskPlan.annotated(store,r[0])){
                show(new AlertDialog.Builder(this).setTitle("将安排改为其他类型？")
                    .setMessage("原安排、本机任务详情和课程关联会作为副本保留在回收站。新类型不再关联原课程和重复系列。需要原待办的事项会显示前置项已移除。")
                    .setNegativeButton("取消",null).setPositiveButton("保留副本并继续",(d,i)->verifyEdit.run()));
            }else verifyEdit.run();
        });
    }
    private final Handler syncHandler=new Handler(Looper.getMainLooper());
    private boolean syncing,again,visible,watching;
    private String syncMessage="";
    private TextView syncBadge;
    private final Runnable scheduled=()->syncPage(32);
    private final android.net.ConnectivityManager.NetworkCallback network=new android.net.ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(android.net.Network n){syncHandler.post(()->{if(visible && !isDestroyed())queue(1400);});}
    };
    private boolean paired(){return store.record("credential")!=null;}
    private void badge(){
        if(syncBadge==null)return;
        String[] s=store.record("state");
        String label=s[0].isEmpty()?"仅本机":!paired()?"已暂停":syncing?"同步中":!s[4].equals("0")?"需处理":
            !s[3].equals("0")?"待同步":syncMessage.isEmpty()?"已同步":syncMessage;
        syncBadge.setText(label);
    }
    private void watch(boolean on){
        if(watching==on)return;
        try{
            android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
            if(on)cm.registerDefaultNetworkCallback(network);else cm.unregisterNetworkCallback(network);
            watching=on;
        }catch(RuntimeException ignored){}
    }
    private void queue(int delay){
        syncHandler.removeCallbacks(scheduled);
        if(visible && paired()){
            watch(true);syncHandler.postDelayed(scheduled,delay);
        }
    }
    @Override protected void pausePrivate(){
        if(searchPanel!=null)searchPanel.pause();
        if(companion!=null)companion.pause();
        LifeReminder.unlisten(updateInbox);
        visible=false;watch(false);syncHandler.removeCallbacksAndMessages(null);
    }
    private void syncPage(int left){
        if(!visible||transferring||!paired())return;
        if(syncing || editor!=null&&editor.isShowing()){again=true;return;}
        if(left<1){syncMessage="待继续";badge();return;}
        String sealed=store.record("credential")[0];
        syncing=true;again=false;badge();
        Context app=getApplicationContext();
        new Thread(()->{
            LifeSync.Batch batch=null;String message="";
            try(LifeStore local=new LifeStore(app)){batch=LifeSync.send(local,sealed);}
            catch(SecurityException e){message="检查授权";}
            catch(java.security.GeneralSecurityException e){message="密钥异常";}
            catch(Exception e){message="待重试";}
            final String status=message;final LifeSync.Batch b=batch;
            runOnUiThread(()->{
                syncing=false;
                if(isDestroyed()||isFinishing())return;
                if(!paired()||!sealed.equals(store.record("credential")[0])){badge();return;}
                syncMessage=status;
                if(b==null){badge();return;}
                if(transferring || editor!=null&&editor.isShowing()){again=true;badge();return;}
                try{
                    b.apply(store);
                    if(b.pull){
                        LifeReminder.schedule(this,store);draw();
                        if(center!=null)center.render();
                        if(searchPanel!=null&&accessible())searchPanel.refresh();
                    }
                    badge();
                    if(visible && (again||b.pull||!store.record("state")[3].equals("0")))
                        syncHandler.postDelayed(()->syncPage(left-1),150);
                }catch(RuntimeException e){syncMessage="需检查";badge();}
            });
        },"life-sync").start();
    }
    private void passwordTool(){
        LinearLayout form=box(false);pad(form,22,6);
        add(form,text("仅供设置或更换密码。请保存到密码管理器，另一台设备登录沿用已有密码。生成不会修改账户。",14,muted,false),-1,0,0);
        Spinner size=new Spinner(this);
        size.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"24 位","32 位","48 位"}));
        size.setSelection(1);add(form,size,-1,0,5);
        EditText value=field(form,"随机密码","",48,false);
        value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        value.setKeyListener(null);value.setTextIsSelectable(true);
        add(form,text("显示 15 秒后隐藏，2 分钟后清空。手动复制可能留下剪贴板历史。",13,muted,false),-1,0,8);
        Handler h=new Handler(Looper.getMainLooper());
        Runnable mask=()->value.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        Runnable generate=()->{
            h.removeCallbacksAndMessages(null);mask.run();value.setText(Space.generate(new int[]{24,32,48}[size.getSelectedItemPosition()]));
            h.postDelayed(()->value.setText(""),120000);
        };
        AlertDialog d=show(new AlertDialog.Builder(this).setTitle("本机密码工具").setView(form)
            .setNeutralButton("重新生成",null).setPositiveButton("显示 / 隐藏",null).setNegativeButton("关闭",null));
        d.getButton(-3).setOnClickListener(v->generate.run());
        d.getButton(-1).setOnClickListener(v->{
            h.removeCallbacks(mask);
            if(value.getTransformationMethod()==null)mask.run();
            else{value.setTransformationMethod(null);h.postDelayed(mask,15000);}
        });
        d.setOnDismissListener(v->{h.removeCallbacksAndMessages(null);value.setText("");});
        generate.run();
    }
    final void account(){requireModules(NOTES|MEMORY,this::openAccount);}
    private void openAccount(){
        if(store.record("spaceGet")!=null){deviceList();return;}
        if(paired()){note("请先暂停旧版同步，再登录私人空间");return;}
        LinearLayout form=box(false);pad(form,22,4);
        add(form,text("在各台设备上使用同一个密码。登录后记住本机并向私人服务报告在线时间。",14,muted,false),-1,0,0);
        EditText host=field(form,"私人服务网址","",238,false);
        host.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        EditText password=field(form,"已有个人密码","",256,false);
        password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        password.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        Spinner kind=new Spinner(this);kind.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Android 手机","Android 平板"}));
        kind.setSelection(getResources().getConfiguration().smallestScreenWidthDp>=600?1:0);
        add(form,kind,-1,0,6);
        CheckBox life=new CheckBox(this),power=new CheckBox(this);
        life.setText("同步本机已有 "+store.record("mobileCount")[0]+" 条及后续非受限生活记录");
        power.setText("允许我的其他设备查看电量和充电状态");
        add(form,life,-1,0,3);add(form,power,-1,0,0);
        add(form,text("生活同步默认关闭。开启后请仅在一台设备上打开提醒。",13,muted,false),-1,0,3);
        ScrollView page=new ScrollView(this);page.addView(form);
        AlertDialog d=show(new AlertDialog.Builder(this).setTitle("登录私人空间").setView(page)
            .setNeutralButton("密码工具",null).setNegativeButton("取消",null).setPositiveButton("登录并记住",null));
        d.getButton(-3).setOnClickListener(v->passwordTool());
        d.setOnDismissListener(v->password.setText(""));
        d.getButton(-1).setOnClickListener(v->{
            String origin=Beacon.normalize(host.getText().toString()).toLowerCase(Locale.ROOT);
            if(origin.isEmpty()){host.setError("请填写自己的 HTTPS 私人服务根地址");return;}
            int count=Character.codePointCount(password.getText(),0,password.length());
            if(count<20||count>128){password.setError("请输入 20 至 128 字符的个人密码");return;}
            boolean sync=life.isChecked(),battery=power.isChecked();
            String type=Space.TYPES[kind.getSelectedItemPosition()];
            char[] pass=new char[password.length()];password.getText().getChars(0,pass.length,pass,0);
            password.setText("");d.dismiss();
            AlertDialog busy=show(new AlertDialog.Builder(this).setMessage("正在验证设备…").setCancelable(false));
            new Thread(()->{
                String code=null,error="请检查私人服务地址、网络和设备时间";
                try{
                    code=Space.login(origin,pass,type,sync,battery,PrivateDevice::request);
                }catch(SecurityException e){error="请检查密码、设备授权或已登录设备数量";}
                catch(Exception e){if("rate".equals(e.getMessage()))error="尝试次数过多，请稍后再试";}
                final String result=code,notice=error;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()){discard(result);return;}
                    busy.dismiss();
                    if(result==null){note(notice);return;}
                    try{
                        LifeSync.pair(store,result,sync);
                    }catch(Exception e){discard(result);note("未保存，请检查系统安全存储和原资料库关联");return;}
                    PrivateDevice.mark(this,true);
                    syncMessage="";badge();
                    if(sync){LifeReminder.schedule(this,store);queue(0);}
                    deviceList();
                });
            },"space-login").start();
        });
    }
    private void discard(String code){
        if(code!=null)new Thread(()->{try{new LifeWire(code).signed("logout");}catch(Exception ignored){}},"space-cancel").start();
    }
    private void deviceList(){
        String[] row=store.record("spaceGet");if(row==null)return;
        AlertDialog d=show(new AlertDialog.Builder(this).setTitle("我的设备").setMessage("正在读取私人快照…")
            .setNeutralButton("退出登录",(v,i)->exitSpace()).setNegativeButton("关闭",null).setPositiveButton("刷新",(v,i)->deviceList()));
        new Thread(()->{
            String list;
            try{
                LifeWire w=LifeSync.unlock(row[0]);
                list=PrivateDevice.list(this,w);
            }catch(SecurityException e){list="授权已过期或被撤销，请检查系统时间或重新登录。";}
            catch(Exception e){list="暂时无法连接，未更改本地数据。";}
            final String msg=list;
            runOnUiThread(()->{if(!isDestroyed()&&d.isShowing())d.setMessage(msg);});
        },"space-list").start();
    }
    private void exitSpace(){
        show(new AlertDialog.Builder(this).setTitle("退出私人空间？").setMessage("保留本地资料和待传记录，移除本机登录。已发送的请求可能完成。离线退出后可在管理端撤销旧设备。")
            .setNegativeButton("取消",null).setPositiveButton("退出登录",(v,i)->{
                String[] saved=store.record("spaceGet");
                LifeWire old=null;
                try{if(saved!=null)old=LifeSync.unlock(saved[0]);}catch(Exception ignored){}
                PrivateDevice.mark(this,false);
                watch(false);LifeSync.disconnect(store,false);syncMessage="";badge();
                final LifeWire w=old;
                if(w!=null)new Thread(()->{try{w.signed("logout");}catch(Exception ignored){}},"space-logout").start();
            }));
    }
    private void activation(){requireModules(NOTES|MEMORY,this::pairDevice);}
    private void pairDevice(){
        LinearLayout form=box(false);pad(form,22,8);
        add(form,text("确认后，已有及新增生活记录将加密同步至配对串中的私人服务。设备状态网站不参与。请仅使用自己的配对串。",14,muted,false),-1,0,0);
        EditText code=field(form,"粘贴本设备配对串","",368,false);
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        AlertDialog d=show(new AlertDialog.Builder(this).setTitle("连接私人资料库").setView(form)
            .setNegativeButton("取消",null).setPositiveButton("核对地址",null));
        d.getButton(-1).setOnClickListener(v->{
            String value=code.getText().toString().trim();
            try{
                LifeWire w=new LifeWire(value);if(w.deviceKey!=null)throw new IllegalArgumentException();
                show(new AlertDialog.Builder(this).setTitle("确认开启加密同步？").setMessage(w.host+"\n\n将加入本机已有 "+store.record("mobileCount")[0]+" 条及后续非受限记录。初次连接后，请在一台设备上开启生活提醒。")
                    .setNegativeButton("取消",null).setPositiveButton("确认开启",(a,i)->{
                        try{
                            LifeSync.pair(store,value);code.setText("");d.dismiss();
                            syncMessage="等待同步";LifeReminder.schedule(this,store);badge();queue(0);
                        }catch(Exception e){note("无法配对。请检查恢复密钥和系统安全存储。");}
                    }));
            }catch(Exception e){code.setError("需要包含 HTTPS 地址的完整配对串");}
        });
    }
    private void syncOptions(){
        String[] s=store.record("state");boolean linked=paired(),bound=!s[0].isEmpty(),primary=s[2].equals("1");
        ArrayList<String> actions=new ArrayList<>();
        boolean logged=store.record("spaceGet")!=null;
        if(logged)actions.add("我的设备");
        if(linked){actions.add("立即同步");if(!logged)actions.add("暂停并移除本机凭据");}
        else if(!logged){actions.add("登录私人空间");actions.add("旧版配对设备");}
        actions.add("密码工具");
        if(bound)actions.add(primary?"关闭本机生活提醒":"在本机接收生活提醒");
        actions.add("冲突与回收站");actions.add("本机备份与恢复");
        if(bound&&!linked&&!logged)actions.add("解除资料库关联");
        String title=bound?"待传 "+s[3]+" · 冲突 "+s[4]+(syncMessage.isEmpty()?"":" · "+syncMessage):"仅本机保存";
        show(new AlertDialog.Builder(this).setTitle(title).setItems(actions.toArray(new String[0]),(d,i)->{
            String item=actions.get(i);
            if(item.equals("立即同步")){queue(0);return;}
            if(item.equals("我的设备")||item.equals("登录私人空间")){account();return;}
            if(item.equals("密码工具")){passwordTool();return;}
            if(item.equals("旧版配对设备")){activation();return;}
            if(item.equals("冲突与回收站")){requireModules(ARCHIVE|NOTES|MEMORY,this::bin);return;}
            if(item.equals("本机备份与恢复")){requireModules(ARCHIVE|NOTES|MEMORY,this::options);return;}
            if(item.endsWith("生活提醒")){
                store.execute("alarmRole",primary?"0":"1");LifeReminder.schedule(this,store);
                if(!primary&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},7);
                note(primary?"已关闭本机提醒":"请关闭其他设备的提醒，避免重复");return;
            }
            boolean reset=item.equals("解除资料库关联");
            show(new AlertDialog.Builder(this).setTitle(item+"？")
                .setMessage(reset?"清除本机同步进度和待传队列，保留现有记录。重连会重新下载，可能产生冲突。":"保留记录和待传队列。已发出的请求可能完成，恢复需要重新输入配对串。要撤销访问权限请在管理端撤销设备。")
                .setPositiveButton("确认",(x,j)->{watch(false);LifeSync.disconnect(store,reset);syncMessage="";LifeReminder.schedule(this,store);badge();})
                .setNegativeButton("取消",null));
        }));
    }
    private void bin(){
        ArrayList<String> labels=new ArrayList<>(),ids=new ArrayList<>();
        try(Cursor c=store.read("bin")){
            while(c.moveToNext()){
                ids.add(c.getString(0));labels.add((c.getString(1).equals("conflict")?"冲突 · ":c.getString(1).equals("task-details")?"安排副本 · ":c.getString(1).equals("skipped")?"跳过 · ":"删除 · ")+c.getString(2));
            }
        }
        if(ids.isEmpty()){note("没有冲突或已删除记录");return;}
        show(new AlertDialog.Builder(this).setTitle("冲突与回收站 · 最近 60 条").setItems(labels.toArray(new String[0]),(d,i)->{
            String id=ids.get(i);String[] r=store.record("compare",id);if(r==null)return;
            StringBuilder message=new StringBuilder();
            for(int j:new int[]{0,7}){
                message.append(j==0?"本机保留的副本\n":"\n\n当前内容\n");
                if(r[j]==null){message.append("已删除");continue;}
                message.append(r[j]).append("\n").append(r[j+2]).append(" ").append(r[j+3]).append(" ").append(r[j+4]);
                if(!r[j+5].isEmpty())message.append("\n提醒 ").append(r[j+5]);
                if("1".equals(r[j+6]))message.append(" · 已完成");
                message.append("\n").append(r[j+1]);
            }
            show(new AlertDialog.Builder(this).setTitle("对比记录").setMessage(message)
                .setPositiveButton("恢复为副本",(a,j)->{store.recover(id);refresh();})
                .setNeutralButton("清除副本",(a,j)->show(new AlertDialog.Builder(this).setTitle("永久清除本机副本？")
                    .setNegativeButton("取消",null).setPositiveButton("清除",(x,y)->{store.execute("purge",id);badge();})))
                .setNegativeButton("关闭",null));
        }));
    }
    private void options(){
        if(transferring||backups!=null&&backups.isShowing())return;
        backups=new BackupCenter(this,g,store);
        backups.setOnDismissListener(d->{if(d==backups)backups=null;});
        backups.show();backups.getWindow().setLayout(-1,-1);
    }
    void portable(){
        boolean locked=paired();
        show(new AlertDialog.Builder(this).setTitle("便携文件 · 含私人正文").setItems(new String[]{locked?"导出加密备份":"导出未加密备份","预览加密备份","预览明文备份"},(d,i)->{
            boolean export=i==0;
            if(export&&"0".equals(store.record("mobileCount")[0])){note("没有可导出的非受限记录");return;}
            if(!export && !store.record("state")[0].isEmpty()){note("恢复前，请先暂停并解除资料库关联");return;}
            show(new AlertDialog.Builder(this).setTitle(export?"导出非受限记录？":"打开备份预览？")
                .setMessage("受限记录不导出，恢复时保留。若编号冲突或缺少上级，整次恢复将取消。\n\n"+(export?locked?"备份用资料库恢复密钥加密，请离线保管密钥。":"文件未加密。请选择可信的本机文件夹，勿保存到公共或云端目录。":"先校验文件和条目数量，确认后才会写入。请选择自己的文件。"))
                .setNegativeButton("取消",null).setPositiveButton("选文件",(dialog,w)->{
                    Intent intent=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(export?"application/octet-stream":"*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true);
                    if(export)intent.putExtra(Intent.EXTRA_TITLE,"EchoDot-"+LocalDate.now()+".edlife");
                    try{startActivityForResult(intent,export?(locked?74:71):i==1?73:72);}catch(ActivityNotFoundException e){note("无法打开系统文件选择器");}
                }));
        }));
    }
    @Override protected void resultPrivate(int req,int code,Intent data){
        if((req==88||req==89)&&companion!=null){companion.result(req,code,data);return;}
        if(req==EditorFiles.PICK){
            if(editorFiles!=null)editorFiles.picked(code,data);
            else if(code==RESULT_OK)note("编辑已结束，请重新选取附件");
            return;
        }
        if(req==81){
            if(code==RESULT_OK)refresh();
            if(code==RESULT_OK&&data!=null){
                if(data.getBooleanExtra("noticeSettings",false)){
                    notices();if(center!=null)center.showSettings();return;
                }
                String review=data.getStringExtra("reviewTarget");
                if(CompanionPane.reviewMask(review)!=0){openCompanion("review",review);return;}
                String id=data.getStringExtra("entry");
                if(id!=null&&!id.isEmpty()){String[] row=store.one(id);if(row!=null)edit(row,true);}
            }
            return;
        }
        if(req<71||req>74||code!=RESULT_OK||data==null||data.getData()==null||transferring)return;
        requireModules(ARCHIVE|NOTES|MEMORY,()->readPortable(req,data));
    }
    private void readPortable(int req,Intent data){
        if(req==73){
            LinearLayout form=box(false);pad(form,20,8);
            EditText recovery=field(form,"64 位恢复密钥","",64,false);
            recovery.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            show(new AlertDialog.Builder(this).setTitle("解密本机备份").setView(form).setNegativeButton("取消",null)
                .setPositiveButton("解密并预览",(d,i)->{
                    String key=recovery.getText().toString();recovery.setText("");
                    if(!key.matches("[a-f0-9]{64}")){note("恢复密钥格式错误");return;}
                    fileTransfer(req,data,new LifeWire(LifeWire.unhex(key)));
                }));
        }else fileTransfer(req,data,null);
    }
    void snapshot(){
        transfer("正在创建加密副本…","已创建本机副本",(app,local)->{
            LocalBackups.save(app,local,"manual");return null;
        },false);
    }
    void previewSnapshot(File file){
        if(!store.record("state")[0].isEmpty()){note("请先暂停同步并解除资料库关联");return;}
        transfer("正在校验本机副本…","",(app,local)->LocalBackups.open(app,local,file),false);
    }
    private void fileTransfer(int req,Intent data,LifeWire recovery){
        boolean export=req==71||req==74;
        transfer(export?"正在导出…":"正在校验备份…",export?"已导出便携文件":"",(app,local)->{
            if(export){
                LifeWire lock=req==74?LifeSync.unlock(local.record("credential")[0]):null;
                try(OutputStream out=app.getContentResolver().openOutputStream(data.getData(),"wt")){local.backup(out,lock);}
                return null;
            }
            try(InputStream in=app.getContentResolver().openInputStream(data.getData())){
                return LocalBackups.preview(app,local,in,recovery);
            }
        },false);
    }
    private void clearPreview(){
        if(preview!=null){preview.close();preview=null;}
    }
    private void reviewRestore(){
        LocalBackups.Preview exact=preview;
        if(exact==null)return;
        AlertDialog review=show(new AlertDialog.Builder(this).setTitle("核对恢复范围").setMessage(exact.description)
            .setNegativeButton("取消",null).setPositiveButton("确认替换",(d,i)->{
                if(!accessible()||transferring||preview!=exact||!allowed(ARCHIVE|NOTES|MEMORY))return;
                preview=null;
                transfer("正在保留当前副本并恢复…","已恢复生活记录",(app,local)->{
                    try{exact.apply(app,local);}finally{exact.close();}
                    try{LifeReminder.schedule(app,local);}catch(RuntimeException ignored){}
                    return null;
                },true);
            }));
        review.setOnDismissListener(d->{if(preview==exact){clearPreview();releaseHome();}});
    }
    private interface Transfer {LocalBackups.Preview run(Context app,LifeStore local)throws Exception;}
    private void transfer(String title,String success,Transfer work,boolean applying){
        if(transferring||!accessible())return;
        transferring=true;
        AlertDialog busy=transferDialog=show(new AlertDialog.Builder(this).setMessage(title).setCancelable(false));
        Context app=getApplicationContext();
        new Thread(()->{
            LocalBackups.Preview loaded=null;
            String error=null;
            try(LifeStore local=new LifeStore(app)){loaded=work.run(app,local);}
            catch(LifeStore.Linked e){error="请先暂停同步并解除资料库关联";}
            catch(LifeStore.Conflict e){error="备份与受限记录冲突或缺少上级，已取消恢复";}
            catch(LifeStore.Stale e){error="本机内容已变化，请重新核对";}
            catch(LocalBackups.Empty e){error="没有可备份的非受限记录";}
            catch(LocalBackups.Safety e){error="无法保留恢复前副本，未替换记录";}
            catch(Exception e){error="操作失败，请检查文件、密钥和可用空间。原记录已保留。";}
            LocalBackups.Preview result=loaded;
            String failure=error;
            runOnUiThread(()->{
                transferring=false;
                if(isDestroyed()||isFinishing()){if(result!=null)result.close();return;}
                busy.dismiss();transferDialog=null;
                preview=result;
                whenAccessible(()->{
                    if(failure!=null){clearPreview();releaseHome();note(failure);return;}
                    if(result!=null){reviewRestore();return;}
                    if(applying){
                        lastCapture=null;treeParent="";savedToday(LocalDate.now());
                    }
                    releaseHome();note(success);
                    if(!applying&&paired())queue(1500);
                });
            });
        },"local-backup").start();
    }
}
