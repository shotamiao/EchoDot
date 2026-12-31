package me.echodot.presence;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import java.util.function.*;
import static me.echodot.presence.CourseStore.*;
import static me.echodot.presence.ReviewStore.*;
import static me.echodot.presence.PersonalForms.value;

/** Weekly timetable and term management inside the locked life library. */
final class CoursePlanner {
    final ReviewHub hub;
    final LibraryActivity a;
    final PersonalForms form;
    Book book;
    Term term;
    LocalDate focus;
    private int section;
    private final CourseWork work;
    private int workOffset;
    private boolean history;
    void workPage(int offset,boolean past){section=2;workOffset=offset;history=past;home();}
    void updated(boolean past){section=2;workOffset=0;history=past;open();}
    private String selected;
    private static final String[] REPEAT={"每周","单周","双周"};
    private static final String[] REMIND={"不提醒","开始时","提前 5 分钟","提前 10 分钟","提前 15 分钟","提前 30 分钟","提前 1 小时"};
    private static final int[] LEADS={-1,0,5,10,15,30,60};
    CoursePlanner(ReviewHub hub){
        this.hub=hub;a=hub.a;form=new PersonalForms(hub);work=new CourseWork(this);
        focus=parse(a.getIntent().getStringExtra("day"));selected=hub.prefs.getString("study_term","");
    }
    void open(){
        a.page("课程表",a::finish);a.mainAction("重新读取",true,this::open);
        String choice=selected;LocalDate date=focus;
        a.work("读取本机课程",db->new Book(db,choice,date),result->{
            book=result;term=result.term;
            if(term!=null){selected=term.id;focus=term.includes(date)?date:term.start(term.near(date));}
            home();
        });
    }
    private void select(String id,LocalDate date){
        selected=id;focus=date;section=0;hub.prefs.edit().putString("study_term",id).apply();open();
    }
    void home(){
        a.page("课程表",a::finish);
        if(term==null){
            a.heading("第一学期");
            a.row(a.group(),"clock","从开学那一周开始","选好开学日期和周数，再添加每周或隔周的课程。",null);
            a.hint("课程保存到本机日历，可以提前提醒。默认禁止 AI 读取。");
            a.mainAction("新建学期",true,()->newTerm(this::home));return;
        }
        a.headerAction("管理学期","settings",this::terms);
        a.segments(new String[]{"周课表","课程","作业考试"},section,n->{section=n;workOffset=0;history=false;home();});
        if(section!=1)work.watch(book.items,this::home);
        if(section==0)weekly();else if(section==1)courses();else work.list(workOffset,history);
        if(term.archived)a.mainAction("管理已归档学期",true,this::terms);
        else if(section!=2)a.mainAction("添加课程",true,()->add(null,this::home));
    }
    private void weekly(){
        int w=term.near(focus);LocalDate first=term.start(w);
        form.switcher("第 "+w+" 周  ·  "+(w%2==0?"双周":"单周"),w>1,w<term.weeks,"周",delta->{
            focus=first.plusWeeks(delta);home();
        },()->a.choose("前往教学周",weeks(),w-1,index->{focus=term.start(index+1);home();}));
        LinearLayout meta=a.add(a.body,a.box(true),0);
        TextView name=a.flex(meta,a.action(term.name+(term.archived?" · 已归档":""),this::terms));
        name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        LocalDate now=LocalDate.now();
        if(term.includes(now)&&term.week(now)!=w)
            meta.addView(a.action("回到本周",()->{focus=now;home();}),-2,-2);
        a.hint(first.format(LONG)+" – "+first.plusDays(6).format(SHORT));
        List<List<Lesson>> days=split(book.items,first);int seen=0;
        for(int i=0;i<7;i++){
            LocalDate date=first.plusDays(i);
            if(days.get(i).isEmpty())continue;
            TextView title=a.heading((now.equals(date)?"今天  ·  ":"")+DAYS[i]+"  "+date.format(SHORT));
            if(now.equals(date))title.setTextColor(a.g.accent);
            LinearLayout group=a.group();
            for(Lesson l:days.get(i)){
                lessonRow(group,l,false,this::home);seen++;
            }
        }
        if(seen==0)a.row(a.group(),"clock","这一周没有课程",book.courses.isEmpty()?"添加课程后，课次会按上课日期排列。":"可点上方周数切换日期。",null);
    }
    private void courses(){
        a.row(a.group(),"clock",term.name+(term.archived?" · 已归档":""),term.label(),this::terms);
        if(book.courses.isEmpty()){a.hint("还没有课程。添加后可以在这里查看所有课次。");return;}
        a.heading("全部课程");LinearLayout group=a.group();
        for(Course c:book.courses.values()){
            int count=0;
            for(Lesson l:book.items)if(l.course==c&&l.style==CLASS)count++;
            a.row(group,null,c.name,count+" 节课"+(c.detail().isEmpty()?"":"  ·  "+c.detail()),()->course(c,0));
        }
    }
    void course(Course c,int page){
        a.page(c.name,this::home);
        if(!c.detail().isEmpty())a.hint(c.detail());
        Runnable parent=()->course(c,page);
        if(!term.archived)a.row(a.group(),"clock","作业与考试","新建或关联已有待办、日程",()->work.options(c,parent));
        List<Lesson> all=book.forCourse(c);
        work.watch(all,parent);
        a.heading("本学期  ·  "+all.size()+" 项");
        if(all.isEmpty())a.hint("没有安排。删除的课次可以从回收站恢复。");
        else{
            LinearLayout group=a.group();
            for(int i=page;i<Math.min(page+PAGE,all.size());i++)lessonRow(group,all.get(i),true,parent);
            a.pages(page,page+PAGE<all.size(),PAGE,at->course(c,at));
        }
        if(!term.archived)a.mainAction("继续排课",true,()->add(c,parent));
    }
    private void lessonRow(LinearLayout group,Lesson l,boolean showDay,Runnable parent){
        if(l.style!=CLASS){work.row(group,l,showDay,parent);return;}
        String stamp=showDay?l.day.format(SHORT)+"  "+DAYS[l.day.getDayOfWeek().getValue()-1]+"  ":"";
        String detail=l.row[3].isEmpty()?"":"\n"+limited(l.row[3],60);
        a.row(group,l.row[9].isEmpty()?null:"clock",l.row[2]+(l.moved()?"  ·  已调课":""),stamp+l.time()+detail,()->lesson(l,parent));
    }
    private void lesson(Lesson l,Runnable parent){
        a.page("课次详情",parent);
        LinearLayout group=a.group();
        a.row(group,null,l.row[2],l.row[3],null);
        a.row(group,"clock",l.day.format(LONG)+"  "+DAYS[l.day.getDayOfWeek().getValue()-1],l.time(),null);
        if(l.moved())a.row(group,null,"原定时间",l.original(),null);
        a.row(group,null,"提醒",l.row[9].isEmpty()?"未设置":l.row[9],null);
        a.row(a.group(),"overview","打开日历中的这节课","修改单次地点、备注或提醒",()->a.finishWith(l.row[0]));
        if(term.archived)return;
        TextView cancel=a.add(a.body,a.action("取消这节课",()->a.show(new AlertDialog.Builder(a)
            .setTitle("取消这节课？").setMessage("仅 "+l.row[4]+" "+l.time()+" 这一节会移入回收站，其他课次保持原样。")
            .setNegativeButton("保留这节课",null).setPositiveButton("移到回收站",(dialog,which)->{
                if(a.ready())form.save("取消这节课",true,db->update(db,term,l,null),this::open);
            }))),12);
        cancel.setTextColor(a.g.warning);
        a.mainAction("单次调课",true,()->move(l,()->lesson(l,parent)));
    }
    private void move(Lesson l,Runnable parent){
        PersonalForms.Editor editor=form.new Editor("单次调课",parent);
        a.heading(l.row[2]);LinearLayout fields=a.group();
        PersonalForms.DateField day=form.new DateField(fields,"上课日期",l.day,false);
        PersonalForms.TimeField start=form.new TimeField(fields,"开始",AgendaMath.minutes(l.row[5]));
        PersonalForms.TimeField end=form.new TimeField(fields,"结束",AgendaMath.minutes(l.row[6]));
        editor.dirty=()->!day.date.equals(l.day)||start.minutes!=AgendaMath.minutes(l.row[5])||end.minutes!=AgendaMath.minutes(l.row[6]);
        if(l.moved())a.add(a.body,a.action("用回原定时间",()->{
            day.set(parse(l.link[3]));start.set(AgendaMath.minutes(l.link[4]));end.set(AgendaMath.minutes(l.link[5]));
        }),6);
        a.hint("只改这一次。提醒会按原提前量移动，已过期的提醒不再发送。");
        a.mainAction("查看调整",true,()->{
            LocalDate d=day.date;int s=start.minutes,e=end.minutes;
            if(e<=s){a.message("结束时间要晚于开始时间。");return;}
            if(d.equals(l.day)&&s==AgendaMath.minutes(l.row[5])&&e==AgendaMath.minutes(l.row[6])){a.message("时间还没有变化。");return;}
            a.work("检查日历",db->CourseStore.move(db,l,d,s,e),draft->{
                if(draft.duplicate){a.message("目标时段已排过这门课，请选其他时间。");return;}
                String[] r=draft.row;
                String body=l.row[2]+"\n从 "+l.row[4]+"  "+l.time()+"\n改到 "+r[4]+"  "+r[5]+" – "+r[6]+
                    "\n"+(r[9].isEmpty()?"不提醒":"提醒  "+r[9])+
                    (term.includes(d)?"":"\n超出学期范围，可在「课程」查看。")+
                    (draft.conflict.isEmpty()?"":"\n\n"+draft.conflict);
                a.confirm("确认调课？",body,draft.conflict.isEmpty()?"调课":"仍要调课",()->
                    form.save("更新日历",true,db->update(db,term,l,draft),()->form.afterReminder(!r[9].isEmpty(),()->{focus=d;section=term.includes(d)?0:1;open();})));
            });
        });
    }
    private void terms(){
        a.page("管理学期",this::home);
        for(int flag:new int[]{0,1}){
            LinearLayout group=null;
            for(Term t:book.terms)if(t.archived==(flag==1)){
                if(group==null){a.heading(flag==0?"学期":"已归档");group=a.group();}
                a.row(group,t==term?"check":null,t.name,t.label(),()->select(t.id,LocalDate.now()));
            }
        }
        a.heading("当前选择  ·  "+term.name);
        a.row(a.group(),"overview",term.archived?"恢复学期":"归档学期","保留所有课程、日历和提醒。",()->
            a.confirm(term.archived?"恢复这个学期？":"归档这个学期？","日历、关联内容和现有提醒会保留。",term.archived?"恢复":"归档",
                ()->form.save("更新学期",false,term::archive,()->select(term.archived?term.id:"",LocalDate.now()))));
        if(!book.linked)hub.danger("删除空学期","会一并移除该学期的空课程名称，无法撤销。","删除",
            ()->form.save("删除空学期",false,term::remove,()->select("",LocalDate.now())));
        else a.hint("学期仍关联日历或回收站记录，可以归档以保留历史。");
        a.mainAction("新建学期",true,()->newTerm(this::terms));
    }
    private void newTerm(Runnable parent){
        PersonalForms.Editor editor=form.new Editor("新建学期",parent);
        LinearLayout fields=a.group();
        EditText title=form.line(fields,"学期名称","例如 2027 年春季学期","",48);
        PersonalForms.DateField start=form.new DateField(fields,"第一周周一",monday(focus),true);
        EditText count=form.number(fields,"教学周数","1 到 52","18",2,false);
        editor.dirty=()->!value(title).isEmpty()||!"18".equals(value(count))||!start.date.equals(monday(focus));
        a.hint("选择开学所在的任意一天，会自动对齐到当周周一。第一周算单周。");
        a.mainAction("保存学期",true,()->{
            String name=value(title);LocalDate first=start.date;int weeks=0;
            try{weeks=Integer.parseInt(value(count));}catch(NumberFormatException ignored){}
            if(name.isEmpty()){a.message("请填写学期名称。");return;}
            if(weeks<1||weeks>52){a.message("请填写 1 到 52 周。");return;}
            for(Term t:book.terms)if(t.name.equals(name)&&first.equals(t.first)){a.message("这个学期已经存在，可直接切换。");return;}
            String key=id(),duration=""+weeks;
            form.save("保存学期",false,db->db.execute("mobileStudyNewTerm",key,name,first.toString(),duration),()->select(key,first));
        });
    }
    private String[] weeks(){
        String[] result=new String[term.weeks];
        for(int i=0;i<result.length;i++)result[i]="第 "+(i+1)+" 周  ·  "+term.start(i+1).format(SHORT);
        return result;
    }
    void add(Course existing,Runnable parent){
        PersonalForms.Editor editor=form.new Editor(existing==null?"添加课程":"继续排课",parent);
        LinearLayout info=a.group();
        EditText name=form.line(info,"课程名称","例如 高等数学",existing==null?"":existing.name,80);
        EditText room=form.line(info,"教室","可选",existing==null?"":existing.room,64);
        EditText teacher=form.line(info,"教师","可选",existing==null?"":existing.teacher,48);
        if(existing!=null)a.hint("改动名称、教室或教师后，会按新的课程资料单独归组。");
        a.heading("教学周  ·  "+term.name);
        LinearLayout range=a.group();String[] weeks=weeks();
        PersonalForms.Choice from=form.new Choice(range,"开始",weeks,0);
        PersonalForms.Choice to=form.new Choice(range,"结束",weeks,term.weeks-1);
        PersonalForms.Choice repeat=form.new Choice(range,"频率",REPEAT,0);
        from.changed=at->{if(at>to.index)to.set(at);};
        to.changed=at->{if(at<from.index)from.set(at);};
        a.heading("上课日  ·  可多选");
        LinearLayout week=a.group();
        boolean[] picked=new boolean[7];picked[focus.getDayOfWeek().getValue()-1]=true;
        // Split into two rows so weekday buttons retain full touch targets on small screens.
        for(int i=0;i<7;){
            LinearLayout line=a.add(week,a.box(true),0);a.pad(line,5,4);
            for(int j=0;j<4&&i<7;j++,i++){
                final int at=i;
                TextView[] button=new TextView[1];
                button[0]=a.flex(line,a.action(DAYS[i],()->{picked[at]=!picked[at];paint(button[0],picked[at]);}));
                paint(button[0],picked[i]);
            }
        }
        a.heading("时间和提醒");
        LinearLayout times=a.group();
        PersonalForms.TimeField start=form.new TimeField(times,"开始",480);
        PersonalForms.TimeField end=form.new TimeField(times,"结束",570);
        PersonalForms.Choice lead=form.new Choice(times,"提醒",REMIND,0);
        boolean[] initial=picked.clone();
        editor.dirty=()->!value(name).equals(existing==null?"":existing.name)||!value(room).equals(existing==null?"":existing.room)
            ||!value(teacher).equals(existing==null?"":existing.teacher)||from.index!=0||to.index!=term.weeks-1||repeat.index!=0
            ||!Arrays.equals(picked,initial)||start.minutes!=480||end.minutes!=570||lead.index!=0;
        a.hint("课程默认仅保存在本机，并禁止 AI 读取。提醒遵循手机通知权限和免打扰设置。");
        a.mainAction("预览排课",true,()->{
            String title=value(name),place=value(room),tutor=value(teacher);
            int s=start.minutes,e=end.minutes,before=LEADS[lead.index];
            if(title.isEmpty()){a.message("请先填写课程名称。");return;}
            if(e<=s){a.message("结束时间要晚于开始时间。");return;}
            List<LocalDate> dates=new ArrayList<>();
            for(int n=from.index+1;n<=to.index+1;n++){
                if((repeat.index==1&&n%2==0)||(repeat.index==2&&n%2!=0))continue;
                for(int day=0;day<7;day++)if(picked[day])dates.add(term.start(n).plusDays(day));
            }
            if(dates.isEmpty()){a.message("这个范围没有匹配的课次，请检查教学周和上课日。");return;}
            a.work("检查重复和时间冲突",db->new Batch(db,book,title,place,tutor,dates,s,e,before),
                batch->preview(batch,REMIND[lead.index]));
        });
    }
    private void paint(TextView button,boolean selected){
        button.setSelected(selected);button.setTextColor(selected?a.g.buttonText:a.g.accent);
        button.setBackground(a.g.touch(selected?a.g.button:0,13));a.pad(button,2,7);
    }
    private void preview(Batch batch,String reminder){
        StringBuilder detail=new StringBuilder(batch.course.name);
        if(!batch.course.detail().isEmpty())detail.append("  ·  ").append(batch.course.detail());
        String[] first=batch.drafts.get(0).row;
        detail.append("\n").append(first[5]).append(" – ").append(first[6]).append("  ·  ").append(reminder);
        if(!"不提醒".equals(reminder))detail.append("\n将添加 ").append(batch.alarms).append(" 个提醒，跳过已过期的时间。");
        if(batch.skipped>0)detail.append("\n跳过重复课次 ").append(batch.skipped).append(" 节，含已调课的原时段。");
        if(batch.overlaps>0)detail.append("\n").append(batch.overlaps).append(" 节有时间冲突，确认后保留双方。");
        detail.append("\n");
        for(int pass:new int[]{1,0}){
            for(Draft d:batch.drafts){
                if(d.conflict.isEmpty()!=(pass==0))continue;
                LocalDate date=parse(d.row[4]);
                detail.append("\n").append(date.format(SHORT)).append("  ").append(DAYS[date.getDayOfWeek().getValue()-1])
                    .append("  ·  第 ").append(term.week(date)).append(" 周");
                if(d.duplicate)detail.append("  ·  跳过");
                if(!d.conflict.isEmpty())detail.append("\n").append(d.conflict).append("\n");
            }
        }
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle(batch.count()==0?"课次已存在":"将加入 "+batch.count()+" 节课")
            .setMessage(detail).setNegativeButton("返回修改",null);
        if(batch.count()>0)dialog.setPositiveButton(batch.overlaps==0?"确认加入":"仍要加入",(d,w)->{
            if(!a.ready())return;
            form.save("写入本机日历",true,batch::save,()->{
                LocalDate firstAdded=null;
                for(Draft draft:batch.drafts)if(!draft.duplicate){
                    LocalDate date=parse(draft.row[4]);if(firstAdded==null)firstAdded=date;
                    if(term.week(date)==term.week(focus)){firstAdded=date;break;}
                }
                focus=firstAdded;section=0;form.afterReminder(batch.alarms>0,this::open);
            });
        });
        a.show(dialog);
    }
}
