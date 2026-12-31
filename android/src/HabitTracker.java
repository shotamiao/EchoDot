package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import static me.echodot.presence.ReviewStore.*;
import static me.echodot.presence.HabitSchedule.*;

/** The life screen, journal and timeline all enter this same native tracker. */
final class HabitTracker {
    final ReviewHub hub;
    private final LibraryActivity a;
    private final Glass g;
    private final Runnable parent;
    private LocalDate day;
    private String selected;
    private boolean direct;
    private int tab,pos,y,listTab,listPage,listPosition;
    private LocalDate listDay;
    private HabitSchedule data;
    HabitTracker(ReviewHub hub,Runnable back){this(hub,back,hub.day);}
    HabitTracker(ReviewHub hub,Runnable back,LocalDate date){
        this.hub=hub;a=hub.a;g=a.g;parent=back;day=cap(date);
    }
    void open(String id){direct=id!=null;selected=id;load();}
    private void showHabit(Habit habit){
        direct=false;listTab=tab;listDay=day;listPage=pos;listPosition=a.readingPosition();
        selected=habit.id;load();
    }
    private void backToList(){
        if(direct){parent.run();return;}
        selected=null;
        if(listDay!=null){
            tab=listTab;pos=listPage;day=listDay;y=listPosition;listDay=null;
        }
        load();
    }
    private void load(){
        YearMonth month=YearMonth.from(day);
        a.work("正在读取习惯",db->new HabitSchedule(db,month.atDay(1),month.atEndOfMonth()),snapshot->{
            data=snapshot;
            Habit h=selected==null?null:data.items.get(selected);
            if(h!=null)detail(h);
            else{
                if(selected!=null){selected=null;a.message("这项习惯已移除");}
                list();
            }
            if(y>0){a.restorePosition(y);y=0;}
        },()->{
            a.page("习惯打卡",parent);a.mainAction("重新读取",true,this::load);
        });
    }
    private void date(LocalDate d){day=cap(d);pos=y=0;load();}
    private void list(){
        a.page("习惯打卡",parent);
        a.segments(new String[]{"当日","全部","归档"},tab,n->{tab=n;pos=y=0;list();});
        List<Habit> active=new ArrayList<>();int done=0,skipped=0,total=0;
        if(tab==0)hub.dateBar(day.equals(data.today)?"今天  "+day.format(SHORT):day.format(LONG),
            day,day.minusDays(1),day.plusDays(1),"日",this::date);
        for(Habit h:data.items.values()){
            if(h.archived!=(tab==2))continue;
            int state=h.state(day);
            if(state<=SKIPPED){
                total++;if(state==DONE)done++;else if(state==SKIPPED)skipped++;
            }
            if(tab==0&&state>SKIPPED)continue;
            active.add(h);
        }
        if(tab==0){
            LinearLayout summary=a.add(a.body,a.box(true),3);a.pad(summary,9,0);
            TextView count=a.flex(summary,a.text(total==0?"当天没有安排":"已完成 "+done+" / "+total+(skipped==0?"":"，跳过 "+skipped+" 项"),17,g.ink,true));
            count.setMinHeight(g.dp(44));
            if(!day.equals(data.today))summary.addView(a.action("今天",()->date(LocalDate.now())),-2,-2);
        }
        if(active.isEmpty()){
            a.hint(tab==2?"归档后，之前的打卡依然保留。":tab==0&&!data.items.isEmpty()?"可以在「全部」查看休息或暂停的习惯。":"可以从一件每天想做的小事开始。");
        }else{
            if(pos>=active.size())pos=(active.size()-1)/PAGE*PAGE;
            LinearLayout group=a.group();
            for(int i=pos;i<Math.min(active.size(),pos+PAGE);i++){
                Habit habit=active.get(i);int state=habit.state(day);
                Rule rule=habit.rule(tab==0?day:data.today);
                if(tab!=0){
                    String info=rule.label();
                    if(!habit.archived&&rule.pause==1)info+="  ·  已暂停";
                    a.row(group,null,habit.name,info,()->showHabit(habit));continue;
                }
                a.divide(group);
                LinearLayout line=a.add(group,a.box(true),0);
                TextView name=a.flex(line,a.action(habit.name,()->showHabit(habit)));
                name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);name.setTextColor(g.ink);name.setTextSize(17);
                name.setMaxLines(3);name.setEllipsize(TextUtils.TruncateAt.END);a.pad(name,15,12);
                name.setContentDescription(habit.name+"，"+rule.label()+"，查看打卡日历和设置");
                TextView mark=a.action(state==DUE?(day.equals(data.today)?"打卡":"补签"):LABEL[state],
                    ()->{if(state==DUE)mark(habit,day,DONE);else options(habit,day);});
                if(state==DONE)mark.setTextColor(g.green);
                if(state==SKIPPED)mark.setTextColor(g.secondary);
                mark.setContentDescription(habit.name+"，"+mark.getText()+"，长按更多选项");
                mark.setOnLongClickListener(v->{if(a.ready())options(habit,day);return true;});
                line.addView(mark,-2,-2);
                TextView more=a.action("",()->options(habit,day));
                more.setCompoundDrawablesWithIntrinsicBounds(g.icon("next",18,g.secondary),null,null,null);
                more.setContentDescription(habit.name+"，打卡选项");line.addView(more,-2,-2);
            }
            a.pages(pos,active.size()>pos+PAGE,PAGE,n->{pos=n;list();});
        }
        if(tab!=2)a.mainAction("新建习惯",true,()->new HabitForm(this,null).open());
    }
    private void changed(){
        a.setResult(Activity.RESULT_OK);
        load();
    }
    void saved(String id){
        selected=id;tab=1;pos=0;day=LocalDate.now();changed();
    }
    void cancel(){if(selected==null)list();else detail(data.items.get(selected));}
    private void mark(Habit habit,LocalDate d,int state){
        y=a.readingPosition();
        a.work("正在保存打卡",db->{data.mark(db,habit,d,state);return true;},ok->{
            a.message(state==DUE?"已清除当日记录":state==SKIPPED?"已标记为跳过":d.equals(data.today)?"已打卡":"已补签");
            changed();
        },this::failed);
    }
    private void options(Habit habit,LocalDate d){
        int current=habit.state(d);
        if(habit.archived||current>SKIPPED){
            a.message(habit.archived?"恢复习惯后可以修改打卡":LABEL[current]);return;
        }
        List<String> choices=new ArrayList<>();
        List<Integer> values=new ArrayList<>();
        for(int n:new int[]{DONE,SKIPPED,DUE}){
            if(n==current)continue;
            choices.add(n==DONE?d.equals(data.today)?"完成打卡":"补签这一天":n==SKIPPED?"跳过这一天":"清除当天记录");
            values.add(n);
        }
        a.show(new AlertDialog.Builder(a).setTitle(d.format(SHORT)+"  ·  "+habit.name)
            .setItems(choices.toArray(new String[0]),(dialog,index)->mark(habit,d,values.get(index)))
            .setNegativeButton("取消",null));
    }
    private void detail(Habit h){
        a.page("打卡日历",this::backToList);
        TextView title=a.add(a.body,a.text(h.name,23,g.ink,true),5);a.pad(title,10,4);
        Rule rule=h.rule(data.today);
        a.hint(rule.label()+"  ·  "+h.start+" 开始"+(h.archived?"  ·  已归档":rule.pause==1?"  ·  已暂停":""));
        YearMonth month=YearMonth.from(day);
        hub.dateBar(month.getYear()+"年"+month.getMonthValue()+"月",day,month.minusMonths(1).atEndOfMonth(),
            month.plusMonths(1).atDay(1),"个月",this::date);
        heatmap(h,month);
        LinearLayout actions=a.add(a.body,a.box(true),0);
        if(!month.equals(YearMonth.now()))actions.addView(a.action("本月",()->date(LocalDate.now())),-2,-2);
        a.flex(actions,new View(a));
        actions.addView(a.action("按日查看",()->dateList(h,month)),-2,-2);
        if(h.archived){
            a.hint("归档的习惯保留历史记录，恢复后可继续打卡。");
            a.mainAction("恢复习惯",true,()->status(h,0));return;
        }
        LinearLayout management=a.group();
        a.row(management,"settings","名称与频率",rule.label(),()->new HabitForm(this,h).open());
        boolean paused=rule.pause==1;
        a.row(management,"clock",paused?"恢复打卡":"暂停打卡",paused?"从今天继续原有频率":"从今天暂停，之前的打卡会保留",
            ()->status(h,paused?0:1));
        a.row(management,"file","归档习惯","其他设备也会收到已同步习惯的归档状态",()->a.confirm(
            "归档这项习惯？","历史打卡会保留，可在归档中恢复。","归档",()->status(h,2)));
        int state=h.state(day);
        if(state<=SKIPPED){
            String label=day.equals(data.today)?"今天":day.format(SHORT);
            a.mainAction(label+"  ·  "+(state==DUE?(day.equals(data.today)?"打卡":"补签"):LABEL[state]),true,
                ()->{if(state==DUE)mark(h,day,DONE);else options(h,day);});
        }
    }
    private void status(Habit h,int state){
        a.work("正在更新习惯",db->{
            data.edit(db,h,h.name,h.rule(data.today).pause(state));return true;
        },ok->{
            if(state==2){selected=null;tab=2;listDay=null;}
            else tab=1;
            pos=0;day=LocalDate.now();a.setResult(Activity.RESULT_OK);
            if(state==2&&direct)parent.run();else load();
        },this::failed);
    }
    private void failed(){
        a.page("习惯打卡",parent);
        a.hint("这次没有保存。重新读取后可以继续。");
        a.mainAction("重新读取",true,this::load);
    }
    private void dateList(Habit h,YearMonth month){
        List<String> labels=new ArrayList<>();List<LocalDate> days=new ArrayList<>();
        for(int i=1;i<=month.lengthOfMonth();i++){
            LocalDate date=month.atDay(i);int state=h.state(date);
            if(state==OUTSIDE)continue;
            labels.add(date.format(SHORT)+"  ·  "+LABEL[state]);days.add(date);
        }
        if(labels.isEmpty()){a.message("这一个月还没有开始打卡");return;}
        a.show(new AlertDialog.Builder(a).setTitle("每日状态").setItems(labels.toArray(new String[0]),(d,i)->{
            day=days.get(i);detail(h);if(!h.archived&&h.state(day)<=SKIPPED)options(h,day);
        }).setNegativeButton("关闭",null));
    }
    private void heatmap(Habit h,YearMonth month){
        boolean narrow=a.getResources().getConfiguration().screenWidthDp<378;
        LinearLayout sheet=a.group();a.pad(sheet,5,10);
        LinearLayout week=a.add(sheet,a.box(true),0);
        for(char d:WEEK.toCharArray()){
            TextView name=a.flex(week,a.text(""+d,13,g.secondary,false));
            name.setGravity(Gravity.CENTER);a.pad(name,0,3);
        }
        int done=0,due=0,skipped=0;
        for(LocalDate[] dates:weeks(month.atDay(1),month.atEndOfMonth())){
            LinearLayout line=a.add(sheet,a.box(true),2);
            for(LocalDate date:dates){
                if(date==null){a.flex(line,new View(a));continue;}
                int state=h.state(date);
                if(state==DONE)done++;else if(state==DUE)due++;else if(state==SKIPPED)skipped++;
                boolean on=date.equals(day);
                String sign=state==DONE?"✓":state==SKIPPED?"–":state==DUE?"○":state==PAUSED?"Ⅱ":"";
                int ink=state==DONE?g.buttonText:state==DUE?g.ink:g.secondary;
                int bg=state==DONE?g.button:state==SKIPPED?g.edge:state==DUE?g.quiet:0;
                LinearLayout cell=a.flex(line,a.box(false));cell.setMinimumHeight(g.dp(48));cell.setGravity(Gravity.CENTER);
                TextView num=a.add(cell,a.text(""+date.getDayOfMonth(),15,ink,on),0);
                num.setGravity(Gravity.CENTER);num.setMaxLines(1);
                TextView icon=a.add(cell,a.text(sign,13,ink,true),0);icon.setGravity(Gravity.CENTER);
                cell.setSelected(on);cell.setBackground(g.touch(bg,10));
                if(on)num.setPaintFlags(num.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                cell.setContentDescription(date.format(LONG)+"，"+LABEL[state]);
                num.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                if(state==OUTSIDE){cell.setAlpha(.32f);continue;}
                if(!narrow&&!h.archived&&state<=SKIPPED){
                    cell.setFocusable(true);
                    cell.setOnClickListener(v->{
                        if(!a.ready())return;
                        day=date;detail(h);options(h,date);
                    });
                }
            }
        }
        a.hint("✓ 完成 "+done+" 天   – 跳过 "+skipped+" 天   ○ 未记录 "+due+" 天");
        if(narrow&&!h.archived)a.hint("点「按日查看」选择需要补签或修改的日期。");
    }
    HabitSchedule snapshot(){return data;}
}
