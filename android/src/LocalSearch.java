package me.echodot.presence;

import android.app.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.*;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

/** Transient search. Results never enter a web document, saved state, IPC or a second index. */
final class LocalSearch extends Dialog {
    private static final String[] TYPES={"全部","聊天","待办","日程","日记","备忘","收件箱","目标","里程碑"};
    private static final int[] KINDS={-1,-2,3,6,1,2,0,4,5};
    private static final int PAGE=12;
    private final LifeActivity host;
    private final Glass g;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final EditText input;
    private final LinearLayout results,types;
    private final TextView roleButton,dates;
    private final ScrollView scroll;
    private final Map<String,String> roles=new LinkedHashMap<>();
    private String role="",active="",from="",through="";
    private int type,version,lifeLimit=PAGE,chatLimit=PAGE;
    private boolean disposed;
    private Future<?> job;
    private Dialog picker;
    private static final class Hit {
        String title,body,meta,id,thread,turn,role;
        int position;
    }
    private static final class Found {
        final List<Hit> life=new ArrayList<>(),chats=new ArrayList<>();
        final Map<String,String> names=new LinkedHashMap<>();
        String active="",chosen="";
        boolean unavailable;
    }

    LocalSearch(LifeActivity activity,Glass glass){
        super(activity,glass.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        host=activity;g=glass;
        Window w=getWindow();w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        LinearLayout root=box(false);root.setBackgroundColor(g.base);
        root.setOnApplyWindowInsetsListener((v,i)->{
            int x=Math.max(g.dp(15),(v.getWidth()-g.dp(640))/2);
            int bottom=i.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=30)bottom=Math.max(bottom,i.getInsets(WindowInsets.Type.ime()).bottom);
            v.setPadding(x+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop()+g.dp(8),
                x+i.getSystemWindowInsetRight(),bottom+g.dp(8));return i;
        });
        if(Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(false);else root.setFitsSystemWindows(true);
        LinearLayout bar=box(true);root.addView(bar);
        input=new EditText(host);input.setSingleLine(true);input.setTextSize(16);
        input.setTextColor(g.ink);input.setHintTextColor(g.secondary);
        input.setHint("搜索聊天、待办与记录");input.setContentDescription("搜索本机内容");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(96)});
        input.setSaveEnabled(false);input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setBackground(g.fill(g.soft,16,0));pad(input,14,10);
        bar.addView(input,new LinearLayout.LayoutParams(0,g.dp(48),1));button(bar,"取消",this::dismiss);
        HorizontalScrollView strip=new HorizontalScrollView(host);strip.setHorizontalScrollBarEnabled(false);
        types=box(true);strip.addView(types);root.addView(strip);
        for(int i=0;i<TYPES.length;i++){
            final int index=i;
            int k=KINDS[i],scope=k==-2?PrivateActivity.CHAT:k>=0&&k<3?PrivateActivity.NOTES:0;
            button(types,TYPES[i],()->host.requireModules(scope,()->{if(!disposed){type=index;filters();restart();}}));
        }
        LinearLayout filters=box(true);root.addView(filters);
        dates=button(filters,"所有日期",this::dateMenu);
        roleButton=button(filters,"当前角色",()->{if(host.allowed(PrivateActivity.CHAT))roleMenu();else host.requireModules(PrivateActivity.CHAT,this::refresh);});
        roleButton.setSingleLine();roleButton.setEllipsize(TextUtils.TruncateAt.END);
        roleButton.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        scroll=new ScrollView(host);results=box(false);scroll.addView(results);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){restart();}
        });
        input.setOnEditorActionListener((v,a,e)->{
            if(a!=EditorInfo.IME_ACTION_SEARCH)return false;
            keyboardOff();restart();return true;
        });
        setContentView(root);filters();
        setOnDismissListener(d->{disposed=true;pause();worker.shutdownNow();host.releaseSearch(this);});
    }
    private void keyboardOff(){host.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);}
    private void pad(View v,int x,int y){v.setPadding(g.dp(x),g.dp(y),g.dp(x),g.dp(y));}
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(host);l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private TextView text(LinearLayout p,CharSequence s,int size,int color,boolean bold){
        TextView t=new TextView(host);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        p.addView(t,new LinearLayout.LayoutParams(p.getOrientation()==LinearLayout.HORIZONTAL?-2:-1,-2));return t;
    }
    private TextView button(LinearLayout p,String s,Runnable run){
        TextView t=text(p,s,15,g.accent,true);t.setMinHeight(g.dp(48));t.setGravity(Gravity.CENTER);
        pad(t,12,4);t.setBackground(g.touch(0,16));t.setOnClickListener(v->{if(host.accessible())run.run();});return t;
    }
    private void filters(){
        for(int i=0;i<types.getChildCount();i++){
            TextView t=(TextView)types.getChildAt(i);t.setSelected(i==type);
            t.setBackground(g.touch(i==type?g.quiet:0,16));t.setTextColor(i==type?g.accent:g.secondary);
        }
        roleButton.setVisibility(type<2?View.VISIBLE:View.GONE);
        roleButton.setText(host.allowed(PrivateActivity.CHAT)?"角色 · "+roles.getOrDefault(role,"当前")+"  ⌄":"解锁聊天");
    }
    private void popup(Dialog d){
        picker=d;d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }
    private void roleMenu(){
        if(roles.isEmpty())return;
        List<String> keys=new ArrayList<>(roles.keySet());
        String[] names=new String[keys.size()];
        for(int i=0;i<names.length;i++)names[i]=roles.get(keys.get(i))+(keys.get(i).equals(active)?" · 当前":"");
        popup(new AlertDialog.Builder(host).setTitle("只搜索一个角色的聊天")
            .setSingleChoiceItems(names,keys.indexOf(role),(d,i)->{d.dismiss();role=keys.get(i);filters();restart();})
            .setNegativeButton("取消",null).create());
    }
    private void dateMenu(){
        LocalDate now=LocalDate.now();
        String[] labels={"所有日期","今天","近 7 天","近 30 天","选择一天"};
        popup(new AlertDialog.Builder(host).setTitle("按安排日期或聊天日期筛选").setItems(labels,(d,i)->{
            if(i==4){
                popup(new DatePickerDialog(host,(v,y,m,n)->{
                    from=through=LocalDate.of(y,m+1,n).toString();dates.setText(from+"  ⌄");restart();
                },now.getYear(),now.getMonthValue()-1,now.getDayOfMonth()));return;
            }
            from=i==0?"":now.minusDays(i==3?29:i==2?6:0).toString();through=i==0?"":now.toString();
            dates.setText(labels[i]+"  ⌄");restart();
        }).create());
    }
    void open(){
        show();getWindow().setLayout(-1,-1);input.requestFocus();refresh();
    }
    void pause(){
        version++;ui.removeCallbacksAndMessages(null);
        if(job!=null)job.cancel(true);
        if(picker!=null){picker.dismiss();picker=null;}
        results.removeAllViews();roles.clear();
        if(isShowing())getWindow().getDecorView().setVisibility(View.INVISIBLE);
    }
    void refresh(){
        if(disposed||!isShowing()||!host.accessible())return;
        getWindow().getDecorView().setVisibility(View.VISIBLE);request(false);
    }
    private void restart(){lifeLimit=chatLimit=PAGE;request(true);}
    private void request(boolean reset){
        int token=++version;
        if(job!=null)job.cancel(true);
        ui.removeCallbacksAndMessages(null);
        String word=input.getText().toString().trim(),chosen=role,lo=from,hi=through;
        int kind=KINDS[type],life=lifeLimit,chat=chatLimit,y=reset?0:scroll.getScrollY();
        boolean notes=host.allowed(PrivateActivity.NOTES),chatOpen=host.allowed(PrivateActivity.CHAT);
        if(!chatOpen){roles.clear();role=active="";filters();}
        boolean blank=word.isEmpty()&&lo.isEmpty()&&kind==-1;
        results.removeAllViews();
        if(blank)text(results,"输入关键词或选择类型。聊天只搜索选中的角色。",14,g.secondary,false);
        // Keep only the latest query, like Now in Android's flatMapLatest.
        // Fast local matches do not need a loading flash on every keystroke.
        if(!blank)ui.postDelayed(()->{
            if(token==version&&host.accessible()&&results.getChildCount()==0)
                text(results,"正在查找…",14,g.secondary,false);
        },480);
        ui.postDelayed(()->{
            if(disposed||!host.accessible())return;
            job=worker.submit(()->{
                Found found=new Found();
                Pattern match=Pattern.compile(Pattern.quote(word),Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
                if(!blank&&kind!=-2){
                    try(LifeStore db=host.openStore();Cursor c=db.read(notes?"mobileNoteSearch":"plannerGlobalSearch",word,""+kind,lo,hi,""+(life+1))){
                        while(c.moveToNext()){
                            if(Thread.currentThread().isInterrupted())return;
                            Hit h=new Hit();h.id=c.getString(0);h.title=c.getString(2);
                            h.meta=LifeStore.TYPES[c.getInt(1)]+"  "+c.getString(4)+"  "+c.getString(5);
                            int mask=db.flags(h.id);
                            h.body=mask==0?excerpt(c.getString(3),match,h):LifeStore.label(mask)+" · 打开查看正文";
                            found.life.add(h);
                        }
                    }catch(RuntimeException e){found.unavailable=true;}
                }
                if(chatOpen&&kind<0&&!Thread.currentThread().isInterrupted()){
                    try{chats(found,chosen,lo,hi,match,blank,chat);}
                    catch(Exception e){found.unavailable=true;}
                }
                if(!Thread.currentThread().isInterrupted())ui.post(()->{
                    if(disposed||!isShowing()||version!=token||!host.accessible())return;
                    if(kind<0){
                        roles.clear();roles.putAll(found.names);role=found.chosen;active=found.active;filters();
                    }
                    if(blank){
                        if(!notes||!chatOpen)text(results,"锁定的内容不会出现在结果里，选择对应分类即可解锁。",14,g.secondary,false);
                        if(found.unavailable)text(results,"聊天资料暂时无法读取，生活记录仍可搜索。",14,g.warning,false);
                        return;
                    }
                    results.removeAllViews();
                    if(kind==-1&&(!notes||!chatOpen))button(results,"解锁后搜索全部",()->host.requireModules(PrivateActivity.NOTES|PrivateActivity.CHAT,this::refresh));
                    if(!found.life.isEmpty())section("生活记录",found.life,life,false,match);
                    if(!found.chats.isEmpty())section("聊天 · "+roles.get(role),found.chats,chat,true,match);
                    if(found.unavailable)text(results,"部分本机资料暂时无法读取。",14,g.warning,false);
                    else if(results.getChildCount()==0)text(results,"没有找到匹配内容，试试其他关键词或日期。",15,g.secondary,false);
                    scroll.post(()->{if(version==token)scroll.scrollTo(0,y);});
                });
            });
        },reset?220:0);
    }
    private void chats(Found out,String selected,String lo,String hi,Pattern match,boolean blank,int limit)throws Exception{
        ChatVault vault=new ChatVault(host.getApplicationContext());
        try{
            String raw=vault.visible("root",false);
            if(raw==null)throw new IllegalStateException();
            if(raw.isEmpty())return;
            JSONObject root=new JSONObject(raw);out.active=root.getString("active");
            out.chosen=selected.isEmpty()?out.active:selected;
            JSONArray all=root.getJSONArray("roles");JSONObject owner=null;
            for(int i=0;i<all.length();i++){
                JSONObject r=all.getJSONObject(i);if(r.optBoolean("archived"))continue;
                String id=r.getString("id");out.names.put(id,r.getString("name"));
                if(id.equals(out.chosen))owner=r;
            }
            if(owner==null){out.chosen=out.active;out.unavailable=true;return;}
            if(blank)return;
            JSONArray threads=owner.getJSONArray("sessions");
            List<JSONObject> sorted=new ArrayList<>();
            for(int i=0;i<threads.length();i++)sorted.add(threads.getJSONObject(i));
            sorted.sort((a,b)->Long.compare(b.optLong("at"),a.optLong("at")));
            for(JSONObject t:sorted){
                String sid=t.getString("id"),title=t.getString("title");
                JSONArray ids=t.getJSONArray("ids");
                boolean titleHit=match.matcher(title).find(),hasHit=false;
                for(int j=ids.length()-1;j>=0;j--){
                    if(Thread.currentThread().isInterrupted())return;
                    String id=ids.getString(j);
                    String json=vault.read("t:"+out.chosen+":"+sid+":"+id);
                    if(json==null||json.isEmpty()){out.unavailable=true;continue;}
                    JSONObject turn=new JSONObject(json);
                    String date=day(turn.getLong("at"));
                    if(!inside(date,lo,hi)||!id.equals(turn.getString("id")))continue;
                    String question=turn.optString("question"),reply=turn.optString("reply");
                    boolean asked=match.matcher(question).find();
                    if(!asked&&!match.matcher(reply).find())continue;
                    Hit h=new Hit();h.role=out.chosen;h.thread=sid;h.turn=id;h.title=title;
                    h.meta=date+(asked?"  ·  我":"  ·  回复");h.body=excerpt(asked?question:reply,match,h);
                    out.chats.add(h);hasHit=true;
                    if(out.chats.size()>limit)return;
                }
                if(titleHit&&!hasHit&&inside(day(t.getLong("at")),lo,hi)){
                    Hit h=new Hit();h.role=out.chosen;h.thread=sid;h.turn="";h.title=title;
                    h.meta=day(t.getLong("at"))+"  ·  会话";h.body="打开会话";out.chats.add(h);
                    if(out.chats.size()>limit)return;
                }
            }
        }finally{vault.close();}
    }
    private static String day(long ms){return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString();}
    private static boolean inside(String day,String lo,String hi){return lo.isEmpty()||day.compareTo(lo)>=0&&day.compareTo(hi)<=0;}
    private static String excerpt(String s,Pattern match,Hit hit){
        Matcher m=match.matcher(s);hit.position=m.find()?m.start():0;
        int left=Math.max(0,hit.position-22),right=Math.min(s.length(),left+130);
        return (left>0?"…":"")+s.substring(left,right).replace('\n',' ')+(right<s.length()?"…":"");
    }
    private CharSequence highlight(String s,Pattern match){
        SpannableString out=new SpannableString(s);Matcher m=match.matcher(s);
        while(m.find()&&m.start()!=m.end())out.setSpan(new ForegroundColorSpan(g.accent),m.start(),m.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return out;
    }
    private void section(String name,List<Hit> hits,int limit,boolean chat,Pattern match){
        TextView header=text(results,name,17,g.ink,true);pad(header,2,11);
        LinearLayout group=box(false);group.setBackground(g.fill(g.soft,18,0));results.addView(group);
        for(int i=0;i<Math.min(limit,hits.size());i++){
            Hit hit=hits.get(i);LinearLayout item=box(false);item.setBackground(g.touch(0,16));pad(item,15,12);
            text(item,hit.meta,12,g.secondary,false);
            text(item,highlight(hit.title,match),16,g.ink,true).setMaxLines(2);
            if(!hit.body.isEmpty())text(item,highlight(hit.body,match),14,g.secondary,false).setMaxLines(3);
            item.setOnClickListener(v->{
                if(!host.accessible())return;
                keyboardOff();
                if(!chat)host.openFoundEntry(hit.id,hit.position);
                else if(hit.role.equals(active))host.openFoundChat(hit.role,hit.thread,hit.turn);
                else popup(new AlertDialog.Builder(host).setTitle("切换到"+roles.get(hit.role)+"？")
                    .setMessage("打开这条消息会切换当前陪伴角色。")
                    .setNegativeButton("取消",null).setPositiveButton("切换并打开",(d,n)->host.openFoundChat(hit.role,hit.thread,hit.turn)).create());
            });
            group.addView(item);
            if(i+1<Math.min(limit,hits.size())){
                View line=new View(host);line.setBackgroundColor(g.rule);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.6f)));
                lp.leftMargin=g.dp(15);group.addView(line,lp);
            }
        }
        if(hits.size()>limit)button(group,chat?"更多聊天":"更多记录",()->{
            if(chat)chatLimit+=PAGE;else lifeLimit+=PAGE;request(false);
        });
    }
}
