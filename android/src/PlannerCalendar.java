package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.*;
import static me.echodot.presence.AgendaMath.*;

/** A native calendar mounted inside Plan. Drag state never crosses an app boundary. */
final class PlannerCalendar {
    static final int DAY=0,WEEK=1,MONTH=2,YEAR=3,LIST=4;
    private static final String[] LEVELS={"日","周","月","年","列表"};
    private static final String[] DAYS={"一","二","三","四","五","六","日"};
    private final LifeActivity a;
    private final LifeStore db;
    private final Glass g;
    private final LinearLayout body;
    private final LocalDate day,today,monday;
    private final YearMonth month;
    private final int mode;
    private final Map<LocalDate,int[]> counts=new HashMap<>();
    private final SharedPreferences prefs;
    private final int from,to;
    private final ScheduleActions changes;
    PlannerCalendar(LifeActivity host,LifeStore db,Glass g,LinearLayout list,LocalDate selected,int mode){
        a=host;this.db=db;this.g=g;day=selected;this.mode=mode;today=LocalDate.now();
        monday=day.minusDays(day.getDayOfWeek().getValue()-1);month=YearMonth.from(day);
        prefs=a.getSharedPreferences("calendar_window",0);from=prefs.getInt("from",540);to=prefs.getInt("to",1260);
        body=box(false);body.setPadding(g.dp(14),0,g.dp(14),g.dp(20));list.addView(body,-1,-2);
        changes=new ScheduleActions(a,db);
    }
    private LinearLayout box(boolean across){
        LinearLayout b=new LinearLayout(a);b.setOrientation(across?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(across)b.setGravity(Gravity.CENTER_VERTICAL);return b;
    }
    private <T extends View>T add(LinearLayout parent,T v,int margin){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=g.dp(margin);parent.addView(v,p);return v;
    }
    private <T extends View>T flex(LinearLayout parent,T v){parent.addView(v,new LinearLayout.LayoutParams(0,-2,1));return v;}
    private void pad(View v,int x,int y){v.setPadding(g.dp(x),g.dp(y),g.dp(x),g.dp(y));}
    private TextView text(String label,int size,int color,boolean bold){
        TextView t=new TextView(a);t.setText(label);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);t.setLineSpacing(0,1.04f);return t;
    }
    private void tap(View v,Runnable click){
        v.setMinimumHeight(g.dp(48));v.setBackground(g.touch(0,12));v.setFocusable(true);
        v.setOnClickListener(x->{if(a.accessible())click.run();});
    }
    private TextView button(String s,Runnable action){
        TextView b=text(s,16,g.accent,true);b.setGravity(Gravity.CENTER);tap(b,action);b.setMinWidth(g.dp(48));pad(b,5,6);return b;
    }
    private TextView heading(String s){
        TextView t=add(body,text(s,19,g.ink,true),16);pad(t,4,2);
        if(android.os.Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(true);return t;
    }
    private TextView hint(String s){TextView t=add(body,text(s,14,g.secondary,false),6);pad(t,4,0);return t;}
    private LinearLayout group(){
        LinearLayout group=add(body,box(false),8);group.setBackground(g.fill(g.soft,17,0));return group;
    }
    private void split(LinearLayout group){
        if(group.getChildCount()==0)return;View line=new View(a);line.setBackgroundColor(g.rule);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.65f)));p.setMarginStart(g.dp(14));group.addView(line,p);
    }
    private void note(String message){if(a.accessible())Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
    private AlertDialog show(AlertDialog.Builder b){
        AlertDialog d=b.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    private void navigate(LocalDate d,int view){
        if(d.getYear()<1||d.getYear()>9999){note("超出日期范围");return;}
        a.calendarAt(d,view);
    }
    private void step(int n){
        navigate(mode==DAY?day.plusDays(n):mode==WEEK?day.plusWeeks(n):mode==MONTH?day.plusMonths(n):day.plusYears(n),mode);
    }
    void render(){
        LinearLayout tabs=add(body,box(true),0);tabs.setBackground(g.fill(g.dark?0xff29292f:0xffe3e3e9,14,0));pad(tabs,3,3);
        for(int i=0;i<LEVELS.length;i++){
            int index=i;TextView item=flex(tabs,button(LEVELS[i],()->navigate(day,index)));
            item.setSelected(i==mode);item.setTextColor(i==mode?g.ink:g.secondary);pad(item,0,5);
            if(i==mode)item.setBackground(g.fill(g.soft,11,0));
        }
        if(mode==LIST)return;
        LinearLayout nav=add(body,box(true),5);
        String name=mode==YEAR?day.getYear()+" 年":day.format(DateTimeFormatter.ofPattern(mode==DAY?"yyyy年 M月d日":"yyyy年 M月",Locale.CHINA));
        TextView current=flex(nav,button(name,()->a.pick(day,s->navigate(LocalDate.parse(s),mode==YEAR?MONTH:mode))));
        current.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);current.setTextSize(18);current.setTextColor(g.ink);
        nav.addView(button("今天",()->navigate(today,mode==YEAR?MONTH:mode)),-2,-2);
        for(int delta:new int[]{-1,1}){
            TextView arrow=button("",()->step(delta));arrow.setContentDescription((delta<0?"上一":"下一")+LEVELS[mode]);
            arrow.setCompoundDrawablesWithIntrinsicBounds(g.icon(delta<0?"back":"next",21,g.accent),null,null,null);pad(arrow,12,0);
            nav.addView(arrow,-2,-2);
        }
        if(mode==YEAR){
            marks(day.withDayOfYear(1),day.withDayOfYear(day.lengthOfYear()));year();return;
        }
        if(mode==MONTH||mode==WEEK){
            List<LocalDate> dates=mode==MONTH?grid(month,false):new ArrayList<>();
            if(mode==WEEK)for(int i=0;i<7;i++)dates.add(monday.plusDays(i));
            marks(dates.get(0),dates.get(dates.size()-1));dates(dates);
        }
        Day summary=new Day(db,day,from,to,LocalDateTime.now());
        if(mode==DAY||mode==WEEK)budget(summary);
        agenda(summary);
        if(mode==DAY&&!day.isBefore(today))gaps(summary);
        if(mode==WEEK)week();
        LinearLayout add=add(body,box(true),8);
        flex(add,button("添加待办",()->a.newSlot(3,day,"","")));
        flex(add,button("添加日程",()->a.newSlot(6,day,"","")));
    }
    private void marks(LocalDate first,LocalDate last){
        LocalDate lo=first.getYear()<1?LocalDate.of(1,1,1):first;
        LocalDate hi=last.getYear()>9999?LocalDate.of(9999,12,31):last;
        try(Cursor c=db.read("mobilePlanMarks",lo.toString(),hi.toString())){
            while(c.moveToNext()){
                LocalDate key=LocalDate.parse(c.getString(0));
                int[] totals=counts.computeIfAbsent(key,k->new int[2]);
                totals[c.getInt(1)==6?0:1]+=c.getInt(2);
            }
        }
    }
    private int[] count(LocalDate d){return counts.getOrDefault(d,new int[2]);}
    private String totals(LocalDate d){
        int[] n=count(d);return n[0]+n[1]==0?"暂无安排":n[0]+" 项日程  ·  "+n[1]+" 项待办";
    }
    private void dates(List<LocalDate> dates){
        LinearLayout calendar=group();pad(calendar,3,6);
        LinearLayout labels=add(calendar,box(true),0);
        for(String s:DAYS){TextView t=flex(labels,text(s,13,g.secondary,false));t.setGravity(Gravity.CENTER);pad(t,0,4);}
        LinearLayout line=null;
        for(int i=0;i<dates.size();i++){
            if(i%7==0)line=add(calendar,box(true),0);
            LocalDate date=dates.get(i);
            if(date.getYear()<1||date.getYear()>9999){flex(line,new View(a));continue;}
            boolean on=date.equals(day),now=date.equals(today),near=mode==WEEK||YearMonth.from(date).equals(month);
            LinearLayout cell=flex(line,box(false));cell.setGravity(Gravity.CENTER);cell.setSelected(on);
            tap(cell,()->navigate(date,on?DAY:mode));
            cell.setBackground(g.touch(on?g.button:now?g.quiet:0,14));pad(cell,0,5);
            TextView value=text(""+date.getDayOfMonth(),16,on?g.buttonText:now?g.accent:near?g.ink:g.secondary,on||now);
            value.setGravity(Gravity.CENTER);value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);cell.addView(value,-1,-2);
            int[] flags=count(date);
            LinearLayout dots=box(true);dots.setGravity(Gravity.CENTER);cell.addView(dots,-1,g.dp(9));
            for(int j=0;j<2;j++)if(flags[j]>0){
                View dot=new View(a);dot.setBackground(g.fill(on?g.buttonText:j==0?g.accent:g.green,3,0));
                LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(g.dp(5),g.dp(5));p.leftMargin=p.rightMargin=g.dp(1.5f);dots.addView(dot,p);
            }
            cell.setContentDescription((now?"今天，":"")+date+"，"+totals(date));drop(cell,date,null);
        }
    }
    private void year(){
        LinearLayout line=null;
        for(int n=1;n<=12;n++){
            YearMonth m=YearMonth.of(day.getYear(),n);
            if((n-1)%3==0)line=add(body,box(true),5);
            LinearLayout cell=flex(line,box(false));cell.setGravity(Gravity.CENTER);pad(cell,4,6);
            boolean now=m.equals(YearMonth.from(today));int active=0;
            for(int i=1;i<=m.lengthOfMonth();i++)if(counts.containsKey(m.atDay(i)))active++;
            TextView label=text(n+" 月",16,now?g.accent:g.ink,true);label.setGravity(Gravity.CENTER);cell.addView(label,-1,-2);
            cell.addView(new MonthMap(a,g,m,counts),-1,g.dp(80));
            TextView amount=text(active==0?"空闲":active+" 天有安排",12,g.secondary,false);amount.setGravity(Gravity.CENTER);cell.addView(amount,-1,-2);
            cell.setContentDescription(m+"，"+amount.getText());tap(cell,()->navigate(m.atDay(Math.min(day.getDayOfMonth(),m.lengthOfMonth())),MONTH));
        }
        hint("蓝色表示日程，绿色表示待办。点月份查看详情。");
    }
    static final class MonthMap extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final YearMonth month;final Glass g;
        final List<LocalDate> dates;final Map<LocalDate,int[]> marks;
        MonthMap(Context c,Glass g,YearMonth month,Map<LocalDate,int[]> marks){
            super(c);this.g=g;this.month=month;this.marks=marks;dates=grid(month,true);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas){
            float x=getWidth()/7f,y=getHeight()/6f,r=Math.min(x,y)*.28f;
            for(int i=0;i<dates.size();i++){
                LocalDate date=dates.get(i);if(!YearMonth.from(date).equals(month))continue;
                int[] marker=marks.get(date);paint.setColor(marker==null?g.edge:marker[0]>0?g.accent:g.green);
                canvas.drawCircle((i%7+.5f)*x,(i/7+.5f)*y,r,paint);
            }
        }
    }
    private void budget(Day summary){
        LinearLayout top=add(body,box(true),9);
        TextView headline=flex(top,text(day.equals(today)?"今天的空档":"可用时间",17,g.ink,true));pad(headline,4,0);
        top.addView(button(hhmm(from)+" – "+hhmm(to),this::window),-2,-2);
        LinearLayout bar=add(body,box(true),0);
        int reserved=summary.until-summary.begin-summary.free;
        if(reserved>0)piece(bar,reserved,g.secondary);
        if(summary.free>0)piece(bar,summary.free,g.green);
        if(summary.begin==summary.until)piece(bar,1,g.edge);
        String notice="空闲 "+length(summary.free)+"  ·  待安排 "+length(summary.needed);
        TextView label=hint(notice);
        if(summary.needed>summary.free){
            label.setTextColor(g.warning);label.setText(notice+"\n还差 "+length(summary.needed-summary.free)+"，可把部分任务改期。");
        }
        if(summary.unestimated>0)hint(summary.unestimated+" 项没有估时，未计入待安排时间。");
        if(mode==WEEK)add(body,button("查看空档并排期",()->navigate(day,DAY)),3);
    }
    private void piece(LinearLayout bar,int weight,int color){
        View v=new View(a);v.setBackground(g.fill(color,5,0));
        bar.addView(v,new LinearLayout.LayoutParams(0,g.dp(8),weight));
    }
    private void window(){
        show(new AlertDialog.Builder(a).setTitle("计算空档的时间范围")
            .setMessage("只计算这个时段内的空闲时间。今天从当前时刻算起。重叠时段只扣一次，截止日和跟进日不占时。")
            .setNegativeButton("取消",null).setNeutralButton("恢复默认",(d,w)->saveWindow(540,1260))
            .setPositiveButton("选择时段",(d,w)->a.time(hhmm(from),s->a.time(hhmm(to),e->saveWindow(minutes(s),minutes(e))))));
    }
    private void saveWindow(int start,int end){
        if(start>=end){note("结束时间需要晚于开始时间");return;}
        prefs.edit().putInt("from",start).putInt("to",end).apply();navigate(day,mode);
    }
    private void agenda(Day summary){
        String name=day.format(DateTimeFormatter.ofPattern("M月d日 E",Locale.CHINA));
        heading(name);
        if(summary.rows.isEmpty()){hint("这一天还没有安排。");return;}
        if(mode!=DAY)hint("长按一项拖到日期上改期，也可以点右侧的更多按钮。");
        LinearLayout rows=group();
        for(String[] row:summary.rows){
            String id=row[0],title=row[2];
            boolean assigned=day.toString().equals(row[4]),done=row[8].equals("1"),task=row[1].equals("3");
            boolean due=day.toString().equals(row[10]),follow=row[11].equals("1")&&day.toString().equals(row[12]);
            boolean collision=summary.conflicts.contains(id);
            split(rows);
            LinearLayout line=add(rows,box(true),0);line.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout open=flex(line,box(true));tap(open,()->a.openFoundEntry(id,0));pad(open,12,12);
            View stroke=new View(a);stroke.setBackground(g.fill(done?g.secondary:collision?g.warning:task?g.green:g.accent,4,0));
            open.addView(stroke,g.dp(4),g.dp(40));
            LinearLayout info=flex(open,box(false));info.setPadding(g.dp(12),0,0,0);
            String time=assigned&&!row[5].isEmpty()?row[5]+(row[6].isEmpty()?"":" – "+row[6]):assigned?"未定时间":"";
            List<String> badges=new ArrayList<>();
            if(!time.isEmpty())badges.add(time);
            if(task)badges.add(done?"已完成":"待办");
            if(due)badges.add(day.equals(today)?"今天截止":"当日截止");
            if(db.record("mobileSeries",id)!=null)badges.add("重复");
            if(follow)badges.add("需要跟进");
            if(assigned&&!"0".equals(row[15]))badges.add("等待前置");
            if(collision)badges.add("时段冲突");
            TextView when=add(info,text(String.join("  ·  ",badges),14,collision?g.warning:g.secondary,false),0);
            when.setMaxLines(3);
            TextView caption=add(info,text(title,17,done?g.secondary:g.ink,true),3);
            caption.setMaxLines(2);caption.setEllipsize(TextUtils.TruncateAt.END);
            if(done)caption.setPaintFlags(caption.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
            TextView more=button("•••",()->changes.options(id,day));
            more.setContentDescription("调整 "+title+" 的安排");line.addView(more,-2,-2);
            if(!done)drag(open,id);
        }
    }
    private void week(){
        heading("本周概览");LinearLayout week=group();
        for(int i=0;i<7;i++){
            LocalDate d=monday.plusDays(i);if(d.getYear()<1||d.getYear()>9999)continue;
            split(week);LinearLayout row=add(week,box(true),0);
            tap(row,()->navigate(d,DAY));pad(row,14,10);
            flex(row,text("周"+DAYS[i]+"  "+d.getMonthValue()+"/"+d.getDayOfMonth(),16,d.equals(day)?g.accent:g.ink,d.equals(day)));
            row.addView(text(totals(d),14,g.secondary,false),-2,-2);
            drop(row,d,null);
        }
    }
    private void gaps(Day summary){
        heading("空档");
        if(summary.gaps.isEmpty()){hint("所选时段没有剩余空档，可以更改计算范围或调整安排。");return;}
        hint("点空档添加安排，或长按上方的待办、日程拖到空档内。");
        LinearLayout list=group();
        for(Slot slot:summary.gaps){
            split(list);LinearLayout row=add(list,box(true),0);tap(row,()->slot(slot));pad(row,14,12);
            flex(row,text(slot.label(),17,g.ink,true));row.addView(text(length(slot.duration()),14,g.green,false),-2,-2);
            drop(row,day,slot);
        }
    }
    private void slot(Slot old){
        Slot slot=AgendaMath.recheck(a,db,day,old);
        if(slot==null){note("空档已变化，请重新选择");a.refresh();return;}
        show(new AlertDialog.Builder(a).setTitle(slot.label()).setItems(new String[]{
            "安排未排期待办","新建待办","新建日程"},(d,n)->{
                if(n==0){unscheduled(slot,0);return;}
                Slot now=AgendaMath.recheck(a,db,day,slot);
                if(now==null){note("空档已变化，请重新选择");a.refresh();return;}
                int end=Math.min(now.end,now.start+(n==1?25:60));
                a.newSlot(n==1?3:6,day,hhmm(now.start),hhmm(end));
            }).setNegativeButton("取消",null));
    }
    private void unscheduled(Slot slot,int offset){
        List<String[]> rows=new ArrayList<>();List<String> labels=new ArrayList<>();
        try(Cursor c=db.read("mobileUnscheduled",""+offset)){
            while(c.moveToNext()&&rows.size()<31){
                String[] row=LifeStore.fields(c);rows.add(row);
                if(rows.size()<=30)labels.add(row[1]+(!"0".equals(row[2])?"  ·  预计 "+row[2]+" 分钟":"")+
                    (row[3].isEmpty()?"":"  ·  截止 "+row[3]));
            }
        }
        if(rows.isEmpty()){note("没有可直接安排的未排期待办");return;}
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("安排到 "+slot.label()).setItems(labels.toArray(new String[0]),
            (d,n)->changes.move(rows.get(n)[0],day,slot)).setNegativeButton("取消",null);
        if(offset>0)b.setNeutralButton("上一页",(d,w)->unscheduled(slot,offset-30));
        if(rows.size()>30)b.setPositiveButton("下一页",(d,w)->unscheduled(slot,offset+30));
        show(b);
    }
    static final class EdgeScroll extends ScrollView {
        private final int reach,step;
        private int direction;
        EdgeScroll(Context context){
            super(context);
            float density=getResources().getDisplayMetrics().density;
            reach=Math.round(64*density);step=Math.max(1,Math.round(6*density));
        }
        private final Runnable slide=new Runnable(){
            public void run(){
                if(direction==0||!isShown()||!hasWindowFocus()||!canScrollVertically(direction))return;
                scrollBy(0,step*direction);postOnAnimation(this);
            }
        };
        @Override public boolean dispatchDragEvent(DragEvent event){
            if(event.getLocalState() instanceof Drag){
                int action=event.getAction();
                if(action==DragEvent.ACTION_DRAG_LOCATION){
                    float y=event.getY();int edge=Math.min(reach,getHeight()/4);
                    direction=y<edge?-1:y>getHeight()-edge?1:0;
                    removeCallbacks(slide);if(direction!=0)postOnAnimation(slide);
                }else if(action==DragEvent.ACTION_DRAG_EXITED||action==DragEvent.ACTION_DROP||action==DragEvent.ACTION_DRAG_ENDED){
                    direction=0;removeCallbacks(slide);
                }
            }
            return super.dispatchDragEvent(event);
        }
        @Override protected void onDetachedFromWindow(){direction=0;removeCallbacks(slide);super.onDetachedFromWindow();}
    }
    private static final class Drag {
        final String id;final String revision;
        Drag(String id,String revision){this.id=id;this.revision=revision;}
    }
    private void drag(View v,String id){
        v.setOnLongClickListener(x->{
            if(!a.accessible())return false;
            return x.startDragAndDrop(ClipData.newPlainText("EchoDot",""),new View.DragShadowBuilder(x),new Drag(id,db.revision()),0);
        });
    }
    private void drop(View v,LocalDate date,Slot slot){
        v.setOnDragListener((item,event)->{
            if(!(event.getLocalState() instanceof Drag))return false;
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_STARTED:return a.accessible();
                case DragEvent.ACTION_DRAG_ENTERED:item.setPressed(true);break;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:item.setPressed(false);break;
                case DragEvent.ACTION_DROP:
                    item.setPressed(false);
                    if(!a.accessible())return false;
                    Drag drag=(Drag)event.getLocalState();
                    if(!drag.revision.equals(db.revision())){note("内容已更新，请重新拖动");return false;}
                    changes.move(drag.id,date,slot);break;
            }
            return true;
        });
    }
}
