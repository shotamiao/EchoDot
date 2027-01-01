package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Native private pages. No grants, drafts or file data in saved state. */
public final class LibraryActivity extends PrivateActivity {
    Glass g;
    LinearLayout body;
    private LinearLayout head,foot,stack;
    private ScrollView scroll;
    private FrameLayout overlay;
    private TextView progress;
    private Runnable back,clockRefresh;
    private final Runnable clockTick=new Runnable(){
        @Override public void run(){
            if(clockRefresh==null||isFinishing()||isDestroyed())return;
            boolean visible=ready()&&hasWindowFocus();
            if(visible)clockRefresh.run();
            if(clockRefresh!=null&&!isFinishing()){
                body.removeCallbacks(this);
                body.postDelayed(this,visible?60050-System.currentTimeMillis()%60000:1500);
            }
        }
    };
    void watchClock(Runnable refresh){
        clockRefresh=refresh;body.removeCallbacks(clockTick);
        body.postDelayed(clockTick,60050-System.currentTimeMillis()%60000);
    }
    private boolean busy,started;
    private RecordTransfer transfer;
    private FileLibrary files;
    private ReviewHub review;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private AutoCloseable pendingResource;
    static int reviewMask(String page){return "ledger".equals(page)?FINANCE:NOTES;}
    @Override protected int initialModules(){
        return getIntent().getBooleanExtra("review",false)?reviewMask(getIntent().getStringExtra("page")):NOTES|ARCHIVE|MEDIA;
    }
    @Override protected void onCreate(Bundle state){
        g=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
        if(g.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);
    }
    @Override protected void createPrivate(Bundle state){
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(g.base);
        stack=box(false);
        root.addView(stack,-1,-1);
        int inset=g.dp(16);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                int x=Math.max(inset,(v.getWidth()-bars.left-bars.right-g.dp(620))/2);
                stack.setPadding(bars.left+x,bars.top,bars.right+x,bars.bottom+g.dp(8));return i;
            });
        }else{root.setFitsSystemWindows(true);stack.setPadding(inset,0,inset,g.dp(8));}
        head=add(stack,box(true),0);
        scroll=new ScrollView(this);scroll.setSaveEnabled(false);scroll.setVerticalScrollBarEnabled(false);
        stack.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=box(false);body.setPadding(0,g.dp(6),0,g.dp(24));scroll.addView(body);
        foot=add(stack,box(false),0);
        overlay=new FrameLayout(this);overlay.setBackgroundColor(g.base);
        overlay.setClickable(true);overlay.setFocusableInTouchMode(true);overlay.setVisibility(View.GONE);
        LinearLayout center=box(false);center.setGravity(Gravity.CENTER);
        center.addView(new ProgressBar(this),g.dp(36),g.dp(36));
        progress=add(center,text("",16,g.ink,false),12);progress.setGravity(Gravity.CENTER);
        progress.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        overlay.addView(center,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        root.addView(overlay,-1,-1);
        setContentView(root);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
        if(getIntent().getBooleanExtra("review",false))review=new ReviewHub(this,getIntent().getStringExtra("day"));
        else if(getIntent().getBooleanExtra("files",false))files=new FileLibrary(this);
        else transfer=new RecordTransfer(this);
    }
    @Override protected void resumePrivate(){
        if(started){if(clockRefresh!=null){body.removeCallbacks(clockTick);body.post(clockTick);}return;}
        started=true;
        if(review!=null)review.open();else if(files!=null)files.load();else transfer.start();
    }
    @Override protected void pausePrivate(){if(body!=null)body.removeCallbacks(clockTick);}
    @Override public void onBackPressed(){if(!busy&&accessible()&&back!=null)back.run();}
    @Override protected void resultPrivate(int request,int result,Intent data){
        if(busy)return;
        if(transfer!=null)transfer.result(request,result,data);
        else if(files!=null)files.result(request,result,data);
    }
    @Override protected void onDestroy(){
        clockRefresh=null;if(body!=null)body.removeCallbacks(clockTick);
        worker.shutdownNow();
        if(transfer!=null)transfer.close();
        closeQuietly(pendingResource);
        super.onDestroy();
    }
    private static void closeQuietly(AutoCloseable value){
        if(value!=null)try{value.close();}catch(Exception ignored){}
    }
    void finishWith(String owner){
        setResult(RESULT_OK,new Intent().putExtra("entry",owner));finish();
    }
    void message(String title){
        if(accessible())Toast.makeText(this,title,Toast.LENGTH_LONG).show();
    }
    AlertDialog show(AlertDialog.Builder builder){
        AlertDialog d=builder.create();secure(d);return d;
    }
    void secure(Dialog d){
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(accessible()&&!busy)d.show();
    }
    void confirm(String title,String message,String action,Runnable run){
        show(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("取消",null)
            .setPositiveButton(action,(d,w)->{if(accessible()&&!busy)run.run();}));
    }
    void choose(String name,String[] options,int selected,IntConsumer done){
        show(new AlertDialog.Builder(this).setTitle(name).setSingleChoiceItems(options,selected,(d,index)->{
            d.dismiss();if(accessible()&&!busy)done.accept(index);
        }).setNegativeButton("取消",null));
    }
    void pick(Intent intent,int code){
        if(!accessible()||busy)return;
        intent.addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        try{startActivityForResult(intent,code);}
        catch(ActivityNotFoundException|SecurityException e){message("请先启用系统文件选择器");}
    }
    interface Work<T>{T run(LifeStore db)throws Exception;}
    <T> void work(String label,Work<T> job,Consumer<T> ok){
        work(label,job,ok,()->{});
    }
    <T> void work(String label,Work<T> job,Consumer<T> ok,Runnable failed){
        if(busy||!accessible()||isFinishing())return;
        busy=true;progress.setText(label);
        Runnable showProgress=()->{
            if(!busy||isDestroyed()||isFinishing())return;
            overlay.setAlpha(1);overlay.setVisibility(View.VISIBLE);overlay.requestFocus();
        };
        if(review!=null){
            overlay.setAlpha(0);overlay.setVisibility(View.VISIBLE);
            overlay.postDelayed(showProgress,180);
        }
        else showProgress.run();
        stack.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        worker.execute(()->{
            T result=null;Exception error=null;
            try(LifeStore db=new LifeStore(getApplicationContext())){result=job.run(db);}
            catch(Exception ex){error=ex;}
            T value=result;Exception issue=error;
            runOnUiThread(()->{
                overlay.removeCallbacks(showProgress);
                AutoCloseable resource=value instanceof AutoCloseable?(AutoCloseable)value:null;
                if(isDestroyed()||isFinishing()){closeQuietly(resource);return;}
                pendingResource=resource;
                whenAccessible(()->{
                    pendingResource=null;busy=false;overlay.setVisibility(View.GONE);
                    stack.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                    if(issue==null){ok.accept(value);return;}
                    closeQuietly(resource);
                    failed.run();
                    String msg=issue instanceof RecordFiles.Problem?issue.getMessage():
                        issue instanceof RecordExchange.UndoChanged?"记录已改动、正在专注或有新关联。整批保留，未撤销。":
                        issue instanceof RecordFiles.Changed?"内容或访问权限已变更，请刷新后再试。":
                        issue instanceof android.database.sqlite.SQLiteFullException?"本机空间不足，无法保存。":
                        initialModules()==FINANCE?"请重新打开账本，检查本机可用空间和访问权限。":
                        review!=null?"请重新打开回顾，检查本机可用空间和访问权限。":
                        issue instanceof SecurityException?"无法访问所选的文件，请重新选择。":"操作未完成，请检查文件格式、可用空间和访问权限。";
                    if(!isFinishing())show(new AlertDialog.Builder(this).setTitle("未能完成操作").setMessage(msg).setPositiveButton("知道了",null));
                });
            });
        });
    }
    LinearLayout box(boolean horizontal){
        LinearLayout line=new LinearLayout(this);
        line.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal)line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }
    <T extends View>T add(LinearLayout into,T view,int margin){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=g.dp(margin);into.addView(view,p);return view;
    }
    <T extends View>T flex(LinearLayout into,T view){into.addView(view,new LinearLayout.LayoutParams(0,-2,1));return view;}
    void pad(View v,int x,int y){v.setPadding(g.dp(x),g.dp(y),g.dp(x),g.dp(y));}
    TextView text(String caption,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setTextSize(size);t.setTextColor(color);t.setText(caption);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);t.setLineSpacing(0,1.06f);
        return t;
    }
    private void tap(View v,Runnable action){
        if(action==null)return;
        v.setMinimumHeight(g.dp(48));v.setBackground(g.touch(0,13));
        v.setOnClickListener(x->{if(accessible()&&!busy)action.run();});v.setFocusable(true);
    }
    TextView action(String label,Runnable run){
        TextView a=text(label,16,g.accent,true);a.setGravity(Gravity.CENTER);a.setMinWidth(g.dp(48));
        tap(a,run);pad(a,10,9);return a;
    }
    boolean ready(){return accessible()&&!busy&&!isFinishing();}
    int readingPosition(){return scroll.getScrollY();}
    void restorePosition(int y){scroll.post(()->{if(ready())scroll.scrollTo(0,y);});}
    void page(String title,Runnable previous){
        clockRefresh=null;body.removeCallbacks(clockTick);
        back=previous;head.removeAllViews();body.removeAllViews();foot.removeAllViews();
        scroll.scrollTo(0,0);
        TextView nav=action("",previous);
        nav.setCompoundDrawablesWithIntrinsicBounds(g.icon("back",24,g.accent),null,null,null);
        nav.setContentDescription("返回");head.addView(nav,-2,-2);
        TextView name=flex(head,text(title,19,g.ink,true));name.setGravity(Gravity.CENTER);
        if(Build.VERSION.SDK_INT>=28)name.setAccessibilityHeading(true);
        head.addView(new android.widget.Space(this),g.dp(48),1);
    }
    void headerAction(String name,String icon,Runnable action){
        head.removeViewAt(head.getChildCount()-1);
        TextView button=action("",action);button.setContentDescription(name);
        button.setCompoundDrawablesWithIntrinsicBounds(g.icon(icon,23,g.accent),null,null,null);
        head.addView(button,-2,-2);
    }
    void mainAction(String caption,boolean enabled,Runnable run){
        foot.removeAllViews();
        if(caption==null)return;
        TextView btn=add(foot,action(caption,run),8);
        btn.setBackground(g.touch(enabled?g.button:g.edge,15));btn.setTextColor(enabled?g.buttonText:g.secondary);
        btn.setEnabled(enabled);pad(btn,14,14);
    }
    void segments(String[] options,int selected,IntConsumer change){
        LinearLayout track=add(body,box(true),2);track.setBackground(g.fill(g.dark?0xff303035:0xffe3e3e9,14,0));pad(track,3,3);
        for(int i=0;i<options.length;i++){
            final int n=i;
            TextView t=flex(track,action(options[i],()->{if(n!=selected)change.accept(n);}));
            t.setTextColor(i==selected?g.ink:g.secondary);pad(t,2,6);t.setSelected(i==selected);
            if(i==selected)t.setBackground(g.fill(g.soft,11,0));
        }
    }
    TextView heading(String s){
        TextView h=add(body,text(s,15,g.secondary,true),18);pad(h,10,1);
        if(Build.VERSION.SDK_INT>=28)h.setAccessibilityHeading(true);
        return h;
    }
    TextView hint(String s){TextView h=add(body,text(s,14,g.secondary,false),7);pad(h,10,1);return h;}
    LinearLayout group(){
        LinearLayout l=add(body,box(false),6);l.setBackground(g.fill(g.soft,17,0));return l;
    }
    void divide(LinearLayout into){
        if(into.getChildCount()==0)return;
        View separator=new View(this);separator.setBackgroundColor(g.rule);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.6f)));p.leftMargin=g.dp(15);into.addView(separator,p);
    }
    LinearLayout row(LinearLayout into,String icon,String title,String detail,Runnable click){
        return row(into,icon,title,detail,click,3);
    }
    LinearLayout row(LinearLayout into,String icon,String title,String detail,Runnable click,int lines){
        divide(into);
        LinearLayout line=add(into,box(true),0);
        if(icon!=null){
            ImageView image=new ImageView(this);image.setImageDrawable(g.icon(icon,22,g.accent));
            image.setPadding(0,0,g.dp(12),0);line.addView(image,-2,-2);
        }
        LinearLayout labels=flex(line,box(false));
        TextView name=add(labels,text(title,17,g.ink,false),0);if(lines>0){name.setMaxLines(lines);name.setEllipsize(TextUtils.TruncateAt.END);}
        if(detail!=null&&!detail.isEmpty())add(labels,text(detail,14,g.secondary,false),3);
        if(click!=null){
            ImageView chevron=new ImageView(this);chevron.setImageDrawable(g.icon("next",16,g.secondary));
            chevron.setPadding(g.dp(8),0,0,0);line.addView(chevron,-2,-2);
        }
        tap(line,click);pad(line,15,13);
        return line;
    }
    void toggle(LinearLayout into,String label,boolean checked,Consumer<Boolean> update){
        divide(into);
        Switch control=add(into,new Switch(this),0);control.setText(label);control.setTextColor(g.ink);
        control.setChecked(checked);control.setTextSize(17);control.setMinHeight(g.dp(52));
        control.setSwitchPadding(g.dp(8));pad(control,15,8);
        control.setOnCheckedChangeListener((v,b)->{if(!busy&&accessible())update.accept(b);});
    }
    void pages(int offset,boolean more,int step,IntConsumer change){
        if(offset==0&&!more)return;
        LinearLayout actions=add(body,box(true),8);
        flex(actions,action("上一页",()->change.accept(offset-step))).setEnabled(offset>0);
        TextView number=text("第 "+(1+offset/step)+" 页",14,g.secondary,false);actions.addView(number,-2,-2);
        flex(actions,action("下一页",()->change.accept(offset+step))).setEnabled(more);
        for(int i:new int[]{0,2})if(!actions.getChildAt(i).isEnabled())actions.getChildAt(i).setAlpha(.42f);
    }
}
