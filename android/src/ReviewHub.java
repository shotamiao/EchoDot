package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.*;
import static me.echodot.presence.ReviewStore.*;

/** One date drives the calendar, private timeline and optional anniversaries. */
final class ReviewHub {
    final LibraryActivity a;
    final Glass g;
    final SharedPreferences prefs;
    final MoodCalendar mood;
    final ReviewMoments moments;
    LocalDate day;
    private int section,grain=1,offset,filter;
    private boolean showMemories;
    private Runnable previous,visible;
    private int returnPosition;
    ReviewHub(LibraryActivity host,String date){
        a=host;g=a.g;previous=a::finish;prefs=a.getSharedPreferences("personal_review",0);
        day=cap(parse(date));
        filter=prefs.getInt("kinds",63)&63;if(filter==0)filter=63;
        showMemories=prefs.getBoolean("on_this_day",true);
        mood=new MoodCalendar(this);moments=new ReviewMoments(this);
    }
    void open(){
        a.page("回顾",a::finish);a.mainAction("重新读取",true,this::reload);
        reload();
    }
    void reload(){
        if(section==0)mood.load();
        else if(section==1)timeline();
        else moments.load(false,0);
    }
    // Capture the source before drilling down. A nested page can change the date and filters.
    Runnable returnHere(){
        int scroll=a.readingPosition(),chosen=section,range=grain,pos=offset,kinds=filter;
        LocalDate date=day;Runnable source=previous;
        return ()->{
            section=chosen==2&&!showMemories?0:chosen;grain=range;offset=pos;day=date;
            previous=source;returnPosition=scroll;
            if(kinds!=filter){filter=kinds;prefs.edit().putInt("kinds",filter).apply();}
            reload();
        };
    }
    void readFailed(Runnable retry){
        a.page("回顾",visible==null?a::finish:visible);
        a.hint("没能读取所选内容。可以重试，或返回之前的页面。");
        a.mainAction("重试",true,retry);
    }
    void page(){
        a.page("回顾",previous);
        visible=returnHere();
        if(returnPosition>0){a.restorePosition(returnPosition);returnPosition=0;}
        if(section!=2)a.releaseModules();
        a.headerAction("回顾设置","settings",this::settings);
        a.segments(showMemories?new String[]{"心情","时间线","那年今日"}:new String[]{"心情","时间线"},section,i->{
            previous=a::finish;section=i;offset=0;reload();
        });
    }
    void select(LocalDate date){
        day=cap(date);offset=0;reload();
    }
    void openMood(LocalDate date){previous=returnHere();section=0;select(date);}
    void settings(){
        a.page("回顾设置",this::reload);
        LinearLayout sectionList=a.group();
        a.toggle(sectionList,"显示那年今日",showMemories,on->{
            showMemories=on;
            prefs.edit().putBoolean("on_this_day",on).apply();
            if(!on&&section==2)section=0;
            settings();
        });
        if(showMemories){
            a.row(sectionList,"clock","已隐藏的往事",null,()->moments.load(true,0));
            a.row(sectionList,"moon","管理共同回忆","为当前角色的记忆标注日期，或恢复显示",()->moments.memories(true,0,this::settings));
        }
        a.row(a.group(),"check","目标进度与实现日期",null,()->goals(0,this::settings));
        a.hint("心情打分、复盘与回顾设置只在这台手机保存，不参与生活同步和备份。");
    }
    void pick(LocalDate date,Consumer<LocalDate> result){
        LocalDate initial=cap(date);
        DatePickerDialog picker=new DatePickerDialog(a,(d,y,m,t)->{
            if(a.ready())result.accept(cap(LocalDate.of(y,m+1,t)));
        },initial.getYear(),initial.getMonthValue()-1,initial.getDayOfMonth());
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());
        a.secure(picker);
    }
    void dateBar(String label,LocalDate previous,LocalDate next,String unit){
        LinearLayout bar=a.add(a.body,a.box(true),8);
        arrow(bar,false,previous,"上"+unit);
        TextView title=a.flex(bar,a.action(label,()->pick(day,this::select)));a.pad(title,2,4);
        title.setTextColor(g.ink);title.setContentDescription(label+"，选择日期");
        arrow(bar,true,next,"下"+unit);
    }
    private void arrow(LinearLayout bar,boolean forward,LocalDate date,String description){
        TextView t=a.action("",()->select(date));bar.addView(t,-2,-2);
        boolean ok=!date.isBefore(MIN)&&!date.isAfter(LocalDate.now());
        t.setEnabled(ok);t.setContentDescription(description);
        t.setCompoundDrawablesWithIntrinsicBounds(g.icon(forward?"next":"back",22,ok?g.accent:g.secondary),null,null,null);
        if(!ok)t.setAlpha(.35f);
    }
    LinearLayout actions(){
        LinearLayout line=a.add(a.body,a.box(true),3);
        if(!day.equals(LocalDate.now()))line.addView(a.action("今天",()->select(LocalDate.now())),-2,-2);
        a.flex(line,new View(a));return line;
    }
    EditText field(LinearLayout group,String hint,String value,int max,int lines){
        return prepare(group,new EditText(a),hint,value,max,lines);
    }
    private EditText prepare(LinearLayout group,EditText edit,String hint,String value,int max,int lines){
        EditText e=a.add(group,edit,0);
        e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        e.setTextSize(17);e.setTextColor(g.ink);e.setHintTextColor(g.secondary);e.setHint(hint);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinLines(lines);e.setMinHeight(g.dp(52));e.setText(value);
        e.setGravity(Gravity.TOP|Gravity.START);e.setBackground(null);a.pad(e,15,14);
        return e;
    }
    void leave(boolean changed,Runnable previous){
        if(changed)a.confirm("放弃这次修改？","未保存的文字和选择会丢失。","放弃",previous);
        else previous.run();
    }
    void danger(String title,String message,String verb,Runnable done){
        TextView delete=a.add(a.body,a.action(title,()->a.confirm(title+"？",message,verb,done)),12);
        delete.setTextColor(g.warning);
    }
    void timeline(){
        Period span=new Period(grain,day);
        a.work("正在整理时间线",db->new Journal(db,span,filter,offset),this::render,()->readFailed(this::timeline));
    }
    private void render(Journal journal){
        page();
        Period span=journal.span;
        a.heading("回顾范围");
        a.segments(INTERVAL,grain,n->{grain=n;offset=0;timeline();});
        dateBar(span.label,span.start.minusDays(1),span.end.plusDays(1),INTERVAL[grain]);
        LinearLayout line=actions();
        line.addView(a.action(filter==63?"筛选":"已选 "+Integer.bitCount(filter)+" 类",this::filters),-2,-2);
        line.addView(a.action("复盘本",()->history(false,0,returnHere())),-2,-2);
        Runnable edit=()->write(span,journal.review,this::timeline);
        if(journal.review!=null){
            boolean saved="1".equals(journal.review[1]);
            a.row(a.group(),"file",saved?"已完成复盘":"复盘草稿",limited(journal.review[0],110),edit);
        }
        a.mainAction(journal.review==null?"写"+INTERVAL[grain]+"复盘":"0".equals(journal.review[1])?"继续写复盘":"查看与编辑复盘",true,edit);
        String last="";
        LinearLayout list=null;
        for(int i=0;i<Math.min(journal.days.size(),PAGE);i++){
            String[] r=journal.days.get(i);int kind=Integer.parseInt(r[1]);
            if(!last.equals(r[0])){
                last=r[0];a.heading(parse(last).format(SHORT));list=a.group();
            }
            if(kind==8){
                a.row(list,"sun","心情 "+r[3]+" 分",r[4],()->openMood(parse(r[0])));
            }else if(kind==7)a.row(list,"check",r[3],"习惯打卡",null);
            else{
                String detail=LifeStore.TYPES[kind];
                if(kind==3)detail+="  ·  "+("1".equals(r[5])?"已完成":"待完成");
                if(kind==4||kind==5)detail+="  ·  "+r[7]+"/"+r[6]+" 项完成";
                if(!r[8].isEmpty())detail+="  ·  "+r[8];
                if(kind<3&&!r[4].trim().isEmpty())detail+="\n"+limited(r[4],70);
                a.row(list,null,r[3],detail,()->a.finishWith(r[2]));
            }
        }
        if(list==null)a.hint(filter==63?"这段时间还没有带日期的生活记录。":"没有符合筛选的记录。");
        a.pages(offset,journal.days.size()>PAGE,PAGE,n->{offset=n;timeline();});
        if((filter&4)!=0)a.row(a.group(),"check","全部目标与进度","含没有日期的目标",()->goals(0));
    }
    private void filters(){
        boolean[] active=new boolean[FILTERS.length];
        for(int i=0;i<active.length;i++)active[i]=(filter&(1<<i))!=0;
        AlertDialog picker=a.show(new AlertDialog.Builder(a).setTitle("时间线内容")
            .setMultiChoiceItems(FILTERS,active,(d,n,checked)->active[n]=checked)
            .setNegativeButton("取消",null).setNeutralButton("全部",(d,w)->setFilter(63)).setPositiveButton("完成",null));
        picker.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            int mask=0;for(int i=0;i<active.length;i++)if(active[i])mask|=1<<i;
            if(mask==0){a.message("至少选择一项");return;}
            picker.dismiss();setFilter(mask);
        });
    }
    private void setFilter(int mask){
        filter=mask;prefs.edit().putInt("kinds",mask).apply();offset=0;timeline();
    }
    private void history(boolean drafts,int pos,Runnable parent){
        a.work("正在读取复盘",db->rows(db,"mobileReviewIndex",drafts?"draft":"all",""+pos),all->{
            a.page("复盘本",parent);
            if(returnPosition>0){a.restorePosition(returnPosition);returnPosition=0;}
            a.segments(new String[]{"全部","草稿"},drafts?1:0,i->history(i==1,0,parent));
            if(all.isEmpty())a.hint(drafts?"还没有未完成的复盘。":"在时间线上选一段日子，写下想留下的话。");
            else{
                LinearLayout group=a.group();
                for(int i=0;i<Math.min(PAGE,all.size());i++){
                    String[] r=all.get(i);int interval=Integer.parseInt(r[0]);
                    Period span=new Period(interval,parse(r[1]));
                    a.row(group,null,span.label+"  ·  "+("0".equals(r[3])?"草稿":INTERVAL[interval]+"复盘"),
                        limited(r[2],74),()->{
                            int scroll=a.readingPosition();
                            previous=()->{returnPosition=scroll;history(drafts,pos,parent);};
                            grain=interval;select(span.start);
                        });
                }
            }
            a.pages(pos,all.size()>PAGE,PAGE,n->history(drafts,n,parent));
        });
    }
    private void write(Period span,String[] old,Runnable previous){
        String initial=old==null?"":old[0];boolean finished=old!=null&&"1".equals(old[1]);
        EditText body=new EditText(a);
        a.page(INTERVAL[grain]+"复盘",()->leave(!initial.contentEquals(body.getText()),previous));
        a.heading(span.label);
        prepare(a.group(),body,"有什么想记住的？\n接下来想做什么？",initial,8192,9);
        Consumer<Boolean> save=complete->{
            String text=body.getText().toString();
            if(text.trim().isEmpty()||text.indexOf(0)>=0){body.setError("请写下一些文字");body.requestFocus();return;}
            body.setEnabled(false);
            a.work("正在保存复盘",db->{span.write(db,old,text,complete);return true;},ok->{
                a.message(complete?"复盘已保存":"草稿已保存到复盘本");previous.run();
            },()->body.setEnabled(true));
        };
        a.add(a.body,a.action(finished?"转为草稿":"存为草稿",()->save.accept(false)),8);
        if(old!=null)danger("删除这篇复盘","删除后不能恢复，原来的生活记录会保留。","删除",
            ()->a.work("正在删除复盘",db->{span.write(db,old,null,false);return true;},ok->previous.run()));
        a.mainAction(finished?"保存修改":"完成复盘",true,()->save.accept(true));
    }
    void goals(int pos){goals(pos,returnHere());}
    private void goals(int pos,Runnable parent){
        a.work("正在读取目标",db->rows(db,"mobileReviewGoals",""+pos),items->{
            a.page("目标进度",parent);
            if(items.isEmpty())a.hint("在计划里添加一个目标，再用里程碑和待办拆解它。");
            else{
                a.hint("在手机上完成最后一项待办时会记下首次实现日期。旧目标可手动补记。");
                LinearLayout group=a.group();
                for(int i=0;i<Math.min(items.size(),PAGE);i++){
                    String[] item=items.get(i);
                    String progress="0".equals(item[2])?"还没有待办":item[3]+"/"+item[2]+" 项完成";
                    a.row(group,null,item[1],progress+(item[4].isEmpty()?"":"  ·  "+item[4]+" 实现"),()->goal(item,pos,parent));
                }
            }
            a.pages(pos,items.size()>PAGE,PAGE,n->goals(n,parent));
        });
    }
    private void goal(String[] item,int pos,Runnable parent){
        String id=item[0],old=item[4];
        Consumer<String> change=date->a.work("正在保存实现日期",db->{
            db.atomic(()->{
                if(db.record("mobileReviewGoal",id)==null)throw new RecordFiles.Changed();
                String[] m=db.record("mobileMoment",id);
                if(!old.equals(m==null?"":m[0]))throw new RecordFiles.Changed();
                saveMoment(db,id,date,m!=null&&"1".equals(m[1]));db.execute("mobileTouch");
            });return true;
        },ok->goals(pos,parent));
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle(item[1]).setMessage(
            (old.isEmpty()?"手动补记已实现的目标":"首次实现于 "+old)+"。修改日期不改变待办状态。")
            .setNegativeButton("打开目标",(d,w)->a.finishWith(id))
            .setPositiveButton(old.isEmpty()?"补记日期":"修改日期",(d,w)->pick(old.isEmpty()?day:parse(old),date->change.accept(date.toString())));
        if(!old.isEmpty())dialog.setNeutralButton("清除日期",(d,w)->a.confirm("清除实现日期？","进度与待办会保留。","清除",()->change.accept("")));
        a.show(dialog);
    }
}
