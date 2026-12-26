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

public class LifeActivity extends Activity {
    private Glass g;
    private LifeStore store;
    private LocalDate day=LocalDate.now();
    private static final String[] TABS={"今天","收件箱","日记","备忘","待办","计划","日程"};
    private static final int[] KINDS={0,0,1,2,3,4,6};
    private int tab,offset;
    private String parent="",query="";
    private boolean transferring;
    private LinearLayout root,items;
    private ScrollView viewport;
    private int resumeY;
    private final JournalActivity.Session session=new JournalActivity.Session();
    private Dialog editor;
    LifeStore openStore(){return new LifeStore(this);}
    private void note(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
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
        if(g.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        try{store=openStore();}
        catch(RuntimeException e){
            note("无法读取本机资料，原文件已保留");
            if(isTaskRoot())startActivity(new Intent(this,MainActivity.class));
            finish();return;
        }
        try{LifeReminder.schedule(this,store);}catch(RuntimeException e){note("系统暂时无法安排提醒");}
        colors();root=box(false);root.setGravity(Gravity.TOP);root.setBackgroundColor(paper);
        root.setOnApplyWindowInsetsListener((v,i)->{
            int x=Math.max(0,(v.getWidth()-g.dp(620))/2);
            v.setPadding(x+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                x+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom()+g.dp(10));return i;
        });
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else root.setFitsSystemWindows(true);
        root.setPadding(0,0,0,g.dp(6));
        setContentView(root);
        if(state!=null){tab=state.getInt("tab");parent=state.getString("parent","");day=LocalDate.parse(state.getString("day",day.toString()));}
    }
    @Override protected void onSaveInstanceState(Bundle b){
        b.putInt("tab",tab);b.putString("day",day.toString());b.putString("parent",parent);super.onSaveInstanceState(b);
    }
    @Override protected void onDestroy(){
        if(editor!=null)editor.dismiss();
        if(store!=null)store.close();super.onDestroy();
    }
    private void select(int page){tab=page;offset=0;parent=query="";if(page==0)day=LocalDate.now();draw();}
    private void goBack(){
        if(!query.isEmpty()){query="";offset=0;draw();}
        else if(!parent.isEmpty()){
            String[] p=store.one(parent);parent=p==null?"":p[7];offset=0;draw();
        }else if(tab!=0 || !day.equals(LocalDate.now()))select(0);
        else finish();
    }
    @Override public void onBackPressed(){goBack();}
    private void pick(LocalDate d,java.util.function.Consumer<String> assign){
        DatePickerDialog dialog=new DatePickerDialog(this,(v,y,m,n)->assign.accept(LocalDate.of(y,m+1,n).toString()),
            d.getYear(),d.getMonthValue()-1,d.getDayOfMonth());
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    @Override protected void onResume(){
        super.onResume();visible=true;
        if(store!=null){
            queue(600);PrivateDevice.tick(this);
            if(getIntent().getBooleanExtra("space9",false)){getIntent().removeExtra("space9");account();}
        }
        if(store!=null && !transferring && (editor==null || !editor.isShowing())){
            Glass current=new Glass(this,getSharedPreferences("local_monitor",0).getInt("theme",0));
            if(current.dark!=g.dark){g=current;colors();root.setBackgroundColor(paper);}
            draw();
            ScrollView shown=viewport;
            int y=resumeY;
            shown.post(()->shown.scrollTo(0,y));
        }
    }
    private void search(){
        LinearLayout l=box(false);l.setPadding(g.dp(20),0,g.dp(20),0);
        EditText e=field(l,"标题或正文",query,96,false);
        show(new AlertDialog.Builder(this).setTitle("搜索本机记录").setView(l).setPositiveButton("搜索",(d,w)->{
            query=e.getText().toString().trim();offset=0;draw();
        }).setNegativeButton("取消",null));
    }
    // The journal has its own quiet paper palette. No image downloads or animation loop.
    private int paper,ink,muted,accent,wash,rule;
    private void colors(){
        paper=g.pick(0xfffffefa,0xff151e20);ink=g.pick(0xff213c38,0xffedf6f1);
        muted=g.pick(0xff5d716d,0xffaabeb8);accent=g.pick(0xff14695f,0xff8ae2ca);
        wash=g.pick(0xffe3f1eb,0xff233d39);rule=g.pick(0xffe7ece8,0xff31423f);
    }
    private int hue(int k){
        return k==1?g.pick(0xff9e542e,0xffffb389):k==2||k==6?g.pick(0xff625593,0xffc8bbff):
            k==0?g.pick(0xff355f91,0xffaecfff):accent;
    }
    private class Mark extends android.graphics.drawable.Drawable {
        String name;int color,size;
        Mark(String n,int c,int d){name=n;color=c;size=g.dp(d);}
        public int getIntrinsicWidth(){return size;}
        public int getIntrinsicHeight(){return size;}
        public void setAlpha(int a){}
        public void setColorFilter(ColorFilter f){}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        public void draw(Canvas c){
            Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(1.8f);p.setColor(color);p.setStyle(Paint.Style.STROKE);
            switch(name){
                case "back":c.drawLines(new float[]{15,5,8,12,8,12,15,19},p);break;
                case "next":c.drawLines(new float[]{9,5,16,12,16,12,9,19},p);break;
                case "more":p.setStyle(Paint.Style.FILL);for(int i=5;i<20;i+=7)c.drawCircle(i,12,1.6f,p);break;
                case "search":c.drawCircle(10,10,7,p);c.drawLine(15,15,21,21,p);break;
                case "plus":c.drawLine(4,12,20,12,p);c.drawLine(12,4,12,20,p);break;
                case "chat":c.drawRoundRect(3,4,21,18,6,6,p);
                    c.drawLine(10,18,6,21,p);c.drawLine(8,11,16,11,p);break;
                case "day":c.drawRoundRect(3,5,21,21,3,3,p);c.drawLines(new float[]{8,3,8,7,16,3,16,7,3,10,21,10,8,15,11,15},p);break;
                case "plan":c.drawCircle(12,12,9,p);c.drawCircle(12,12,5,p);c.drawLine(12,12,20,4,p);break;
                case "task":case "done":case "todo":
                    c.drawCircle(12,12,9,p);
                    if(!name.equals("todo"))c.drawLines(new float[]{8,12,11,15,11,15,16,9},p);break;
                case "clock":c.drawCircle(12,12,9,p);c.drawLines(new float[]{12,7,12,12,12,12,16,14},p);break;
                case "note":c.drawRoundRect(4,3,20,21,2,2,p);c.drawLines(new float[]{8,9,16,9,8,14,13,14},p);break;
                case "book":c.drawRoundRect(4,3,20,21,2,2,p);c.drawLines(new float[]{8,3,8,21,12,8,16,8},p);break;
                case "edit":Path q=new Path();q.moveTo(4,16);q.lineTo(16,4);q.quadTo(18,2,20,5);q.lineTo(21,7);q.lineTo(8,20);q.lineTo(3,21);q.close();c.drawPath(q,p);c.drawLine(14,6,18,10,p);break;
            }
            c.restore();
        }
    }
    private class Hills extends android.graphics.drawable.Drawable {
        public void setAlpha(int a){}
        public void setColorFilter(ColorFilter f){}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        public void draw(Canvas c){
            Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/360f,b.height()/144f);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(0,0,0,144,g.pick(0xffe3f2ef,0xff1c323d),g.pick(0xffffefd8,0xff4f4c58),Shader.TileMode.CLAMP));
            c.drawRect(0,0,360,144,p);p.setShader(null);p.setColor(g.pick(0xffffb474,0xffffdfad));c.drawCircle(269,69,19,p);
            Path path=new Path();
            for(int i=0;i<3;i++){
                path.reset();path.moveTo(0,144);path.lineTo(0,109+i*8);
                if(i==0){path.cubicTo(88,92,168,127,216,92);path.cubicTo(258,62,277,101,317,75);path.quadTo(339,62,360,65);}
                if(i==1){path.cubicTo(123,91,163,136,254,101);path.cubicTo(294,85,302,109,360,79);}
                if(i==2){path.cubicTo(75,124,110,98,193,129);path.cubicTo(256,145,323,95,360,104);}
                path.lineTo(360,144);path.close();
                p.setColor(i==0?g.pick(0xffc0dcd2,0xff446465):i==1?g.pick(0xff83b6ac,0xff28494d):g.pick(0xff437f79,0xff142e32));
                c.drawPath(path,p);
            }
            for(int x:new int[]{281,290,307,315,321,331,342,348,355}){
                int bottom=127-(x-280)/4,h=10+(x*23)%29;
                for(int j=0;j<3;j++){path.reset();path.moveTo(x,bottom-h+j*h/5);path.lineTo(x-h*.21f,bottom-h*.4f+j*h/5);path.lineTo(x+h*.21f,bottom-h*.4f+j*h/5);path.close();c.drawPath(path,p);}
                c.drawRect(x-1,bottom-2,x+1,bottom+8,p);
            }
            p.setColor(g.pick(0xff416761,0xffd6e5e2));p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.25f);
            for(int j=0;j<3;j++){
                int x=189+j*16,y=j==1?46:54+j;
                path.reset();path.moveTo(x,y);path.quadTo(x+4,y,x+6,y+4);path.quadTo(x+8,y,x+13,y);c.drawPath(path,p);
            }
            c.restore();
        }
    }
    private TextView icon(String n,String label,Runnable fn){
        TextView t=action("",false,fn);t.setContentDescription(label);
        t.setCompoundDrawablesWithIntrinsicBounds(new Mark(n,ink,21),null,null,null);
        t.setPadding(g.dp(12),0,g.dp(12),0);return t;
    }
    private void pad(View v,int x,int y){v.setPadding(g.dp(x),g.dp(y),g.dp(x),g.dp(y));}
    private void separator(LinearLayout into){
        View v=new View(this);v.setBackgroundColor(rule);into.addView(v,new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.7f))));
    }
    private void setDay(LocalDate d){day=d;offset=0;draw();}
    private void week(){
        LinearLayout week=add(items,box(true),-1,0,0);pad(week,12,10);
        LocalDate monday=day.minusDays(day.getDayOfWeek().getValue()-1);
        Set<String> active=new HashSet<>();
        try(Cursor c=store.read("week",monday.toString(),monday.plusDays(6).toString())){
            while(c.moveToNext())active.add(c.getString(0));
        }
        for(int i=0;i<7;i++){
            LocalDate d=monday.plusDays(i);boolean on=d.equals(day);
            LinearLayout col=add(week,box(false),0,1,0);col.setGravity(Gravity.CENTER);pad(col,0,6);
            col.setOnClickListener(v->setDay(d));col.setTag("day"+i);
            col.setContentDescription(d.toString()+(active.contains(d.toString())?" 有记录":""));
            col.setBackground(g.touch(on?accent:0,16));
            add(col,text("一二三四五六日".substring(i,i+1),12,on?paper:muted,false),-2,0,0);
            add(col,text(""+d.getDayOfMonth(),17,on?paper:d.equals(LocalDate.now())?accent:ink,true),-2,0,3);
            View point=add(col,new View(this),g.dp(4),0,3);point.getLayoutParams().height=g.dp(4);
            if(active.contains(d.toString()))point.setBackground(g.fill(on?paper:accent,4,0));
        }
        separator(items);
    }
    private void journal(boolean chat){
        Bundle args=new Bundle();
        args.putBinder("session",session);
        args.putBoolean("companion",chat);
        startActivityForResult(new Intent(this,JournalActivity.class).putExtras(args),80);
    }
    private void draw(){
        root.removeAllViews();
        ScrollView scroll=viewport=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        items=box(false);scroll.addView(items);
        boolean today=tab==0 && query.isEmpty();
        String[] p=parent.isEmpty()?null:store.one(parent);
        LinearLayout hero=add(items,box(false),-1,0,0);pad(hero,8,4);
        if(today){hero.setBackground(new Hills());hero.setMinimumHeight(g.dp(154));hero.setGravity(Gravity.TOP);}
        LinearLayout hdr=add(hero,box(true),-1,0,0);
        if(!today)add(hdr,icon("back","返回",this::goBack),-2,0,0);
        add(hdr,action("设备",false,()->startActivity(new Intent(this,MainActivity.class)
            .putExtra("fromToday",true))),-2,0,0).setContentDescription("设备、互联与设置");
        add(hdr,new View(this),0,1,0);
        syncBadge=add(hdr,action("",false,this::syncOptions),-2,0,0);syncBadge.setTextSize(12);pad(syncBadge,5,1);
        syncBadge.setMaxWidth(g.dp(74));syncBadge.setMaxLines(1);syncBadge.setEllipsize(TextUtils.TruncateAt.END);
        syncBadge.setTag("sync");badge();
        add(hdr,icon("search","搜索",this::search),-2,0,0).setTag("search");
        syncBadge.setContentDescription("同步、回收站与备份");
        TextView journal=add(hdr,action("手帐",false,()->journal(false)),-2,0,0);
        journal.setContentDescription("小铃手帐、日历、习惯和复盘");
        journal.setTextColor(accent);journal.setTextSize(13);pad(journal,9,2);journal.setBackground(g.touch(wash,14));
        if(today){
            TextView date=add(hero,text(day.format(DateTimeFormatter.ofPattern("M月d日",Locale.CHINA)),30,ink,true),-2,0,2);
            date.setPadding(g.dp(14),0,g.dp(8),0);date.setMinHeight(g.dp(45));date.setGravity(Gravity.CENTER_VERTICAL);
            date.setCompoundDrawablesWithIntrinsicBounds(null,null,new Mark("next",ink,18),null);date.setCompoundDrawablePadding(g.dp(7));
            date.setOnClickListener(v->pick(day,s->setDay(LocalDate.parse(s))));
            TextView hint=add(hero,text(day.format(DateTimeFormatter.ofPattern("yyyy 年   ·   EEEE",Locale.CHINA)),13,ink,false),-2,0,0);
            hint.setPadding(g.dp(16),0,0,g.dp(36));week();
            String clock=LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT));
            String[] event=day.isBefore(LocalDate.now())?null:store.record("homeNext",day.toString(),
                day.isEqual(LocalDate.now())?clock:"00:00");
            if(event!=null){
                boolean active=day.equals(LocalDate.now()) && event[2].compareTo(clock)<=0;
                LinearLayout focus=add(items,box(true),-1,0,3);
                pad(focus,18,4);focus.setMinimumHeight(g.dp(52));
                add(focus,text((active?"进行中  ":"下一项  ")+event[2],14,accent,true),-2,0,0);
                TextView title=add(focus,text(event[1],15,ink,true),0,1,0);pad(title,12,0);title.setMaxLines(2);
                Runnable open=()->{String[] data=store.one(event[0]);if(data!=null)edit(data,true);};
                focus.setOnClickListener(v->open.run());
                add(focus,icon("next","查看日程",open),-2,0,0);
                separator(items);
            }
        }else{
            TextView h=add(hero,text(!query.isEmpty()?"搜索结果":p==null?TABS[tab]:p[2],25,ink,true),-1,0,0);pad(h,13,8);h.setMaxLines(2);
            if(query.isEmpty() && tab!=5){
                LinearLayout group=add(hero,box(true),-1,0,4);pad(group,9,2);
                for(int ix:tab<=3?new int[]{2,3,1}:new int[]{4,6,5}){
                    TextView t=add(group,action(TABS[ix],false,()->select(ix)),-2,0,0);
                    t.setTextColor(ix==tab?accent:muted);t.setBackground(g.touch(ix==tab?wash:0,12));t.setTag("filter"+ix);
                }
            }
        }
        LinearLayout section=add(items,box(true),-1,0,7);pad(section,16,1);
        if(today){
            add(section,text(day.equals(LocalDate.now())?"今天":"当日记录",18,ink,true),0,1,0);
            if(day.equals(LocalDate.now()))add(section,action("新建待办",false,()->create(3)),-2,0,0);
            if(!day.equals(LocalDate.now()))add(section,action("回今天",false,()->select(0)),-2,0,0);
            add(section,icon("back","上周",()->setDay(day.minusWeeks(1))),-2,0,0);
            add(section,icon("next","下周",()->setDay(day.plusWeeks(1))),-2,0,0);
        }else if(!query.isEmpty()){
            add(section,text(query,15,muted,false),0,1,0).setMaxLines(1);add(section,action("清除",false,this::goBack),-2,0,0);
        }else if(tab==5){
            add(section,text(p==null?"目标":p[1].equals("4")?"里程碑":"关联待办",16,muted,true),0,1,0);
            if(p!=null)add(section,action("上一级",false,this::goBack),-2,0,0);
        }
        int count=0;
        String pos=""+offset;
        try(Cursor c=!query.isEmpty()?store.read("search",query,pos):tab==0?store.read("today",day.toString(),LocalDate.now().toString(),pos):
            tab==5?store.read("children",parent,pos):store.read("kind",""+KINDS[tab],pos)){
            while(c.moveToNext()){if(++count>40)break;card(LifeStore.fields(c));}
        }
        if(count==0){
            LinearLayout empty=add(items,box(false),-1,0,18);pad(empty,24,14);empty.setGravity(Gravity.CENTER);
            int k=p==null?KINDS[tab]:p[1].equals("4")?5:3;
            TextView t=add(empty,text(!query.isEmpty()?"没有找到相关记录":offset>0?"已到最后一页":today?"这一天，留一点给自己":"还没有"+LifeStore.TYPES[k],18,ink,true),-2,0,0);
            t.setGravity(Gravity.CENTER);t.setCompoundDrawablesWithIntrinsicBounds(null,new Mark("book",accent,32),null,null);t.setCompoundDrawablePadding(g.dp(14));
            if(query.isEmpty()&&offset==0)add(empty,action(today?"写一篇日记":"新建"+LifeStore.TYPES[k],false,()->create(today?1:k)),-2,0,10);
        }
        if(offset>0)add(items,action("上一页",false,()->{offset-=40;draw();}),-1,0,10);
        if(count>40)add(items,action("下一页",false,()->{offset+=40;draw();}),-1,0,10);
        separator(root);
        LinearLayout nav=add(root,box(true),-1,0,5);pad(nav,6,1);
        for(int ix:new int[]{0,2,-1,4,-2}){
            if(ix==-2){
                TextView chat=add(nav,action("陪伴",false,()->journal(true)),0,1,0);
                chat.setTextSize(12);chat.setTextColor(muted);pad(chat,0,5);chat.setTag("companion");
                chat.setCompoundDrawablesWithIntrinsicBounds(null,new Mark("chat",muted,21),null,null);
                chat.setCompoundDrawablePadding(g.dp(3));chat.setContentDescription("和小铃继续聊天");
                continue;
            }
            if(ix==-1){
                int kind=p==null?KINDS[tab]:p[1].equals("4")?5:3;
                TextView plus=add(nav,icon("plus","新建"+LifeStore.TYPES[kind],()->create(kind)),g.dp(50),0,0);
                plus.setMinHeight(g.dp(50));plus.setTag("create");plus.setBackground(g.touch(accent,20));
                plus.setCompoundDrawablesWithIntrinsicBounds(new Mark("plus",paper,26),null,null,null);
                plus.setOnLongClickListener(v->{chooseKind();return true;});
                continue;
            }
            boolean on=ix==tab||ix==2&&(tab==1||tab==3)||ix==4&&(tab==6||tab==5);
            String n=ix==0?"day":ix==2?"book":ix==4?"task":"plan";
            TextView t=add(nav,action(ix==2?"记录":ix==4?"计划":TABS[ix],false,()->select(ix)),0,1,0);
            t.setTag("nav"+ix);t.setTextSize(12);t.setTextColor(on?accent:muted);pad(t,0,5);
            t.setCompoundDrawablesWithIntrinsicBounds(null,new Mark(n,on?accent:muted,21),null,null);
            t.setCompoundDrawablePadding(g.dp(3));
        }
    }
    private void chooseKind(){
        show(new AlertDialog.Builder(this).setTitle("新建").setItems(LifeStore.TYPES,(d,k)->create(k)));
    }
    private void create(int kind){
        String date=tab==0?day.toString():kind<=1 || kind==6?LocalDate.now().toString():"";
        edit(LifeStore.fresh(kind,date,parent),false);
    }
    private void card(String[] r){
        int k=Integer.parseInt(r[1]);boolean task=k==3,done=r[8].equals("1"),tree=k==4||k==5;
        boolean late=task && !done && !r[4].isEmpty() && r[4].compareTo(LocalDate.now().toString())<0;
        LinearLayout line=add(items,box(true),-1,0,0);line.setGravity(Gravity.TOP);pad(line,10,8);
        Runnable open=()->edit(store.one(r[0]),true);
        line.setBackground(g.touch(0,14));line.setOnClickListener(v->open.run());
        TextView mark=add(line,icon("",task?(done?"撤销完成":"完成待办"):"打开"+LifeStore.TYPES[k],
            task?()->{store.change("toggle",r[0]);refresh();}:open),-2,0,0);
        String symbol=task?(done?"done":"todo"):new String[]{"edit","book","note","task","plan","plan","clock"}[k];
        mark.setCompoundDrawablesWithIntrinsicBounds(new Mark(symbol,hue(k),20),null,null,null);
        if(!task)mark.setBackground(g.touch((hue(k)&0xffffff)|0x19000000,16));
        LinearLayout body=add(line,box(false),0,1,0);body.setPadding(g.dp(12),0,g.dp(9),g.dp(6));
        LinearLayout top=add(body,box(true),-1,0,2);
        add(top,text(LifeStore.TYPES[k]+(done?"  ·  已完成":late?"  ·  逾期":""),13,late?g.warning:hue(k),true),0,1,0);
        String when=tab==0 && query.isEmpty() && !late?"":r[4]+" ";
        when+=r[5]+(r[6].isEmpty()?"":" – "+r[6]);
        if(tree)when=r[11]+" / "+r[10]+" 已完成";
        if(!when.trim().isEmpty())add(top,text(when.trim(),12,muted,false),-2,0,0);
        TextView title=add(body,text(r[2],17,done?muted:ink,true),-1,0,4);
        title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        if(done)title.setPaintFlags(title.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
        if(!r[3].isEmpty() && !r[3].equals(r[2]))add(body,text(r[3],14,muted,false),-1,0,4).setMaxLines(2);
        if(!r[9].isEmpty()&&!done)add(body,text("提醒  "+r[9],12,muted,false),-1,0,4);
        if(tree)add(line,icon("next","展开",()->{parent=r[0];query="";tab=5;offset=0;draw();}),-2,0,0);
        View div=new View(this);div.setBackgroundColor(rule);LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.65f)));
        params.leftMargin=g.dp(66);params.rightMargin=g.dp(18);items.addView(div,params);
    }
    private void refresh(){
        try{LifeReminder.schedule(this,store);}catch(RuntimeException ignored){note("已保存，系统暂时无法安排提醒");}
        offset=0;draw();queue(1800);
    }
    private void time(String current,java.util.function.Consumer<String> assign){
        LocalTime t=LocalTime.of(9,0);
        try{t=LocalTime.parse(current);}catch(Exception ignored){}
        TimePickerDialog dialog=new TimePickerDialog(this,(d,h,m)->assign.accept(String.format(Locale.ROOT,"%02d:%02d",h,m)),t.getHour(),t.getMinute(),true);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
    }
    private void edit(String[] r,boolean exists){
        LinearLayout page=box(false);page.setBackgroundColor(paper);pad(page,12,10);
        LinearLayout bar=add(page,box(true),-1,0,0);
        TextView close=add(bar,action("取消",false,()->{}),-2,0,0);
        Spinner kind=add(bar,new Spinner(this),0,1,0);
        kind.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,LifeStore.TYPES));
        kind.setSelection(Integer.parseInt(r[1]));
        TextView save=add(bar,action("保存",true,()->{}),-2,0,0);save.setTag("save");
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
        details.setBackground(g.fill(wash,16,0));pad(details,10,8);
        LinearLayout row=add(details,box(true),-1,0,4);
        EditText date=field(row,"日期",r[4],10,false);
        date.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        add(row,action("选日期",false,()->{
            LocalDate current=day;try{current=LocalDate.parse(date.getText());}catch(Exception ignored){}
            pick(current,date::setText);
        }),-2,0,0);
        LinearLayout times=add(details,box(true),-1,0,2);
        EditText start=field(times,"开始时间",r[5],5,false),end=field(times,"结束时间",r[6],5,false);
        for(EditText e:new EditText[]{start,end}){
            e.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            e.setOnClickListener(v->time(e.getText().toString(),e::setText));
        }
        LinearLayout reminders=add(details,box(true),-1,0,2);
        EditText alarm=field(reminders,"不提醒",r[9],16,false);alarm.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        add(reminders,action("设提醒",false,()->{
            LocalDate current=day;try{current=LocalDate.parse(date.getText());}catch(Exception ignored){}
            pick(current,d->time(start.getText().toString(),t->alarm.setText(d+" "+t)));
        }),-2,0,0);
        for(EditText e:new EditText[]{date,start,end,alarm}){e.setTextColor(ink);e.setHintTextColor(muted);e.setTextSize(14);}
        Runnable describe=()->{
            String d=date.getText().toString(),t=start.getText().toString();
            expand.setText(details.getVisibility()==View.VISIBLE?"收起日期与提醒":
                (d.isEmpty()?"日期与提醒":d)+(t.isEmpty()?"":"  "+t)+(alarm.length()>0?"  ·  有提醒":""));
            expand.setCompoundDrawablesWithIntrinsicBounds(new Mark("day",accent,17),null,new Mark("next",accent,16),null);
            expand.setCompoundDrawablePadding(g.dp(8));
        };
        details.setVisibility(r[1].equals("6")?View.VISIBLE:View.GONE);describe.run();
        expand.setTag("details");expand.setOnClickListener(v->{details.setVisibility(details.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);describe.run();});
        Spinner link=add(form,new Spinner(this),-1,0,6);ArrayList<String> ids=new ArrayList<>();
        form.removeView(link);form.addView(link,3);
        kind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> v){}
            public void onItemSelected(AdapterView<?> v,View item,int at,long id){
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
        if(exists && Integer.parseInt(r[1])<3)add(form,action("保留原文，另建待办",false,()->{
            String[] copy=LifeStore.fresh(3,LocalDate.now().toString(),"");
            copy[2]=title.getText().toString();copy[3]=body.getText().toString();editor.dismiss();edit(copy,false);
        }),-1,0,12);
        TextView delete=exists?add(form,action("删除记录",false,()->{}),-1,0,6):null;
        if(delete!=null)delete.setTextColor(g.warning);
        editor=new Dialog(this,g.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        editor.setCancelable(false);
        editor.setOnDismissListener(d->{if(again&&!isDestroyed())queue(750);});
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
        Runnable cancel=()->{
            if(title.getText().toString().equals(r[2])&&body.getText().toString().equals(r[3])&&
               date.getText().toString().equals(r[4])&&start.getText().toString().equals(r[5])&&end.getText().toString().equals(r[6])&&
               alarm.getText().toString().equals(r[9])&&kind.getSelectedItemPosition()==Integer.parseInt(r[1])&&
               (ids.isEmpty() || (link.getSelectedItemPosition()>=0&&ids.get(link.getSelectedItemPosition()).equals(r[7])))){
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
        if(exists)delete.setOnClickListener(v->show(new AlertDialog.Builder(this).setTitle("永久删除这条记录？")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{
                try{store.change("delete",r[0]);}catch(RuntimeException e){note("请先移走下级内容，再删除计划");return;}
                editor.dismiss();refresh();
            })));
        save.setOnClickListener(v->{
            int k=kind.getSelectedItemPosition();String[] a=r.clone();
            a[1]=""+k;a[2]=title.getText().toString().trim();a[3]=body.getText().toString();
            a[4]=date.getText().toString().trim();a[5]=start.getText().toString().trim();a[6]=end.getText().toString().trim();
            a[7]=(k==3||k==5)&&link.getSelectedItemPosition()>=0&&!ids.isEmpty()?ids.get(link.getSelectedItemPosition()):"";
            if(k!=3)a[8]="0";a[9]=alarm.getText().toString().trim();
            if(a[2].isEmpty() && !a[3].trim().isEmpty() && k<3){
                String first=a[3].trim().split("\\r?\\n",2)[0];
                a[2]=first.substring(0,first.offsetByCodePoints(0,Math.min(32,first.codePointCount(0,first.length()))));
            }
            if(a[2].isEmpty()){title.setError("请填写标题");return;}
            if(k==5 && a[7].isEmpty()){note("请先创建并选择一个目标");return;}
            if(k==6 && (a[5].isEmpty()||a[6].isEmpty())){note("日程需要日期和起止时间");return;}
            if(k<=1 && a[4].isEmpty())a[4]=LocalDate.now().toString();
            try{store.save(a);}catch(RuntimeException e){details.setVisibility(View.VISIBLE);describe.run();note("请检查日期、时间先后和计划层级");return;}
            editor.dismiss();refresh();
            if(!a[9].isEmpty() && Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},7);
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
    @Override protected void onPause(){
        if(viewport!=null)resumeY=viewport.getScrollY();
        visible=false;watch(false);syncHandler.removeCallbacksAndMessages(null);super.onPause();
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
                    if(b.pull){LifeReminder.schedule(this,store);draw();}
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
    private void account(){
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
        life.setText("同步本机已有 "+store.record("count")[0]+" 条及后续生活记录");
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
    private void activation(){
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
                show(new AlertDialog.Builder(this).setTitle("确认开启加密同步？").setMessage(w.host+"\n\n将加入本机已有 "+store.record("count")[0]+" 条及后续记录。初次连接后，请在一台设备上开启生活提醒。")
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
            if(item.equals("冲突与回收站")){bin();return;}
            if(item.equals("本机备份与恢复")){options();return;}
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
                ids.add(c.getString(0));labels.add((c.getString(1).equals("conflict")?"冲突 · ":"删除 · ")+c.getString(2));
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
                .setPositiveButton("恢复为副本",(a,j)->{store.execute("recover",id);refresh();})
                .setNeutralButton("清除副本",(a,j)->show(new AlertDialog.Builder(this).setTitle("永久清除本机副本？")
                    .setNegativeButton("取消",null).setPositiveButton("清除",(x,y)->{store.execute("purge",id);badge();})))
                .setNegativeButton("关闭",null));
        }));
    }
    private void options(){
        boolean locked=paired();
        show(new AlertDialog.Builder(this).setTitle("本机备份 · 含私人正文").setItems(new String[]{locked?"导出加密备份":"导出未加密备份","恢复加密备份","恢复旧版明文备份"},(d,i)->{
            boolean export=i==0;
            if(!export && !store.record("state")[0].isEmpty()){note("恢复前，请先暂停并解除资料库关联");return;}
            show(new AlertDialog.Builder(this).setTitle(export?"导出全部私人记录？":"用备份替换本机记录？")
                .setMessage(export?locked?"备份用资料库恢复密钥加密，请离线保管密钥。":"文件未加密。请选择可信的本机文件夹，勿保存到公共或云端目录。":"恢复会覆盖现有生活资料。请先另行备份，只选择自己的文件。")
                .setNegativeButton("取消",null).setPositiveButton("选文件",(dialog,w)->{
                    Intent intent=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(export?"application/octet-stream":"*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true);
                    if(export)intent.putExtra(Intent.EXTRA_TITLE,"EchoDot-"+LocalDate.now()+".edlife");
                    try{startActivityForResult(intent,export?(locked?74:71):i==1?73:72);}catch(ActivityNotFoundException e){note("无法打开系统文件选择器");}
                }));
        }));
    }
    @Override protected void onActivityResult(int req,int code,Intent data){
        super.onActivityResult(req,code,data);
        if(req==80){
            if(code==RESULT_OK&&data!=null){
                String id=data.getStringExtra("entry");
                if(id!=null&&!id.isEmpty()){String[] row=store.one(id);if(row!=null)edit(row,true);}
            }
            return;
        }
        if(req<71||req>74||code!=RESULT_OK||data==null||data.getData()==null||transferring)return;
        if(req==73){
            LinearLayout form=box(false);pad(form,20,8);
            EditText recovery=field(form,"64 位恢复密钥","",64,false);
            recovery.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            show(new AlertDialog.Builder(this).setTitle("解密本机备份").setView(form).setNegativeButton("取消",null)
                .setPositiveButton("解密并恢复",(d,i)->{
                    String key=recovery.getText().toString();recovery.setText("");
                    if(!key.matches("[a-f0-9]{64}")){note("恢复密钥格式错误");return;}
                    fileTransfer(req,data,new LifeWire(LifeWire.unhex(key)));
                }));
        }else fileTransfer(req,data,null);
    }
    private void fileTransfer(int req,Intent data,LifeWire recovery){
        transferring=true;
        AlertDialog busy=show(new AlertDialog.Builder(this).setMessage("正在处理本机资料…").setCancelable(false));
        Context app=getApplicationContext();
        new Thread(()->{
            boolean success=false;
            try(LifeStore local=new LifeStore(app)){
                if(req==71||req==74){
                    LifeWire lock=req==74?LifeSync.unlock(local.record("credential")[0]):null;
                    try(OutputStream out=app.getContentResolver().openOutputStream(data.getData(),"wt")){local.backup(out,lock);}
                }
                else{
                    try(InputStream in=app.getContentResolver().openInputStream(data.getData())){local.restore(in,recovery);}
                    try{LifeReminder.schedule(app,local);}catch(RuntimeException ignored){}
                }
                success=true;
            }catch(Exception ignored){}
            boolean ok=success;
            runOnUiThread(()->{
                transferring=false;if(isDestroyed())return;busy.dismiss();
                note(ok?(req==71||req==74)?"备份已导出":"已恢复":"操作失败，请检查文件和可用空间");
                if(ok&&(req==72||req==73))select(0);
            });
        },"local-backup").start();
    }
}
