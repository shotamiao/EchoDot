package me.echodot.presence;

import android.widget.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static me.echodot.presence.CourseStore.*;
import static me.echodot.presence.ReviewStore.*;
import static me.echodot.presence.PersonalForms.value;

/** Homework and exam dates are projections of the same tasks and events used by Today. */
final class CourseWork {
    private final CoursePlanner planner;
    private final LibraryActivity a;
    private final PersonalForms form;
    private final ReviewHub hub;
    private static final String[] LEAD_LABELS={"不提醒","到时","提前 15 分钟","提前 1 小时","提前 1 天","提前 3 天"};
    private static final int[] LEADS={-1,0,15,60,1440,4320};
    CourseWork(CoursePlanner owner){planner=owner;hub=owner.hub;a=owner.a;form=owner.form;}
    private static boolean done(Lesson l){return l.style==HOMEWORK&&"1".equals(l.row[8]);}
    private static boolean ended(Lesson l,LocalDateTime now){
        return done(l)||(l.style==EXAM&&!l.day.atTime(LocalTime.parse(l.row[6])).isAfter(now));
    }
    private static String kind(int style){return style==EXAM?"考试":"作业";}
    private static String remaining(Lesson l,LocalDateTime now){
        if(done(l))return "已完成";
        if(l.day==null)return "未排期";
        long days=ChronoUnit.DAYS.between(now.toLocalDate(),l.day);
        if(l.style==EXAM){
            if(ended(l,now))return "已结束";
            if(!l.day.atTime(LocalTime.parse(l.row[5])).isAfter(now))return "考试中";
        }
        if(days<0)return l.due.isEmpty()?"计划日已过":"逾期 "+(-days)+" 天";
        String suffix=l.style==EXAM?"开考":l.due.isEmpty()?"计划":"截止";
        if(days==0)return "今天"+suffix;
        if(days==1)return "明天"+suffix;
        return "还有 "+days+" 天";
    }
    private static String timing(Lesson l){
        if(l.day==null)return "未设置日期";
        if(l.style==HOMEWORK){
            String due=l.due.isEmpty()?"":"截止日  "+l.day.format(LONG);
            String plan=l.row[4].isEmpty()?"":"计划  "+l.row[4]+(l.row[5].isEmpty()?"":"  "+l.row[5]);
            return due+(due.isEmpty()||plan.isEmpty()?"":"\n")+plan;
        }
        String time=l.day.toString().equals(l.row[4])&&!l.row[5].isEmpty()?"  "+l.row[5]+(l.row[6].isEmpty()?"":" – "+l.row[6]):"";
        return l.day.format(LONG)+time;
    }
    void watch(Collection<Lesson> visible,Runnable render){
        LocalDateTime at=LocalDateTime.now();
        a.watchClock(()->{
            LocalDateTime now=LocalDateTime.now();
            boolean change=!now.toLocalDate().equals(at.toLocalDate());
            if(!change)for(Lesson l:visible)if(l.style==EXAM&&!remaining(l,at).equals(remaining(l,now))){change=true;break;}
            if(change){int y=a.readingPosition();render.run();a.restorePosition(y);}
        });
    }
    void list(int page,boolean past){
        LocalDateTime now=LocalDateTime.now();
        List<Lesson> active=new ArrayList<>();int exams=0,homework=0;
        for(Lesson l:planner.book.items)if(l.style!=CLASS&&ended(l,now)==past){
            active.add(l);
            if(l.style==EXAM)exams++;else homework++;
        }
        active.sort(Comparator.comparing((Lesson l)->l.day,Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(l->l.row[5]));
        if(past)Collections.reverse(active);
        int pos=Math.min(page,(Math.max(0,active.size()-1)/PAGE)*PAGE);
        Runnable parent=()->planner.workPage(pos,past);
        a.heading(planner.term.name+(planner.term.archived?"  ·  已归档":""));
        LinearLayout bar=a.add(a.body,a.box(true),4);
        a.flex(bar,a.text((past?"已结束  ·  ":"")+homework+" 项作业  ·  "+exams+" 场考试",15,a.g.secondary,false));
        bar.addView(a.action(past?"看待办":"看历史",()->planner.workPage(0,!past)),-2,-2);
        if(active.isEmpty())a.hint(past?"还没有已完成的作业或结束的考试。":"没有未完成的作业或考试。可以关联已有待办和日程。");
        else{
            LinearLayout group=a.group();
            for(int i=pos;i<Math.min(pos+PAGE,active.size());i++)row(group,active.get(i),true,parent);
            a.pages(pos,pos+PAGE<active.size(),PAGE,index->planner.workPage(index,past));
        }
        if(!planner.term.archived)a.mainAction(planner.book.courses.isEmpty()?"先添加课程":"添加作业或考试",true,()->{
            if(planner.book.courses.isEmpty()){planner.add(null,parent);return;}
            List<Course> courses=new ArrayList<>(planner.book.courses.values());
            if(courses.size()==1){options(courses.get(0),parent);return;}
            String[] names=new String[courses.size()];
            for(int i=0;i<courses.size();i++){
                Course c=courses.get(i);names[i]=c.name+(c.detail().isEmpty()?"":"\n"+c.detail());
            }
            a.choose("选择课程",names,-1,i->options(courses.get(i),parent));
        });
    }
    void row(LinearLayout group,Lesson l,boolean date,Runnable parent){
        String detail=remaining(l,LocalDateTime.now())+"  ·  "+l.course.name;
        if(date)detail+="\n"+timing(l);
        else if(l.style==EXAM)detail+="  ·  "+l.time();
        a.row(group,done(l)?"check":l.style==EXAM?"clock":null,kind(l.style)+"  ·  "+l.row[2],detail,()->details(l,parent));
    }
    void options(Course c,Runnable parent){
        a.choose(c.name,new String[]{"新建作业","新建考试","关联已有待办","关联已有日程"},-1,i->{
            int style=i%2==0?HOMEWORK:EXAM;
            if(i<2)create(c,style,parent);
            else search(c,style,parent,"",0);
        });
    }
    private void details(Lesson l,Runnable parent){
        boolean homework=l.style==HOMEWORK;
        a.page(kind(l.style)+"详情",parent);
        watch(Collections.singletonList(l),()->details(l,parent));
        a.heading(l.course.name);
        LinearLayout info=a.group();
        a.row(info,done(l)?"check":"clock",l.row[2],remaining(l,LocalDateTime.now())+"\n"+timing(l),null,0);
        if(!l.row[3].isEmpty())a.row(info,null,"备注",l.row[3],null);
        if(!l.row[9].isEmpty())a.row(info,null,"提醒",l.row[9],null);
        a.row(a.group(),"overview",homework?"打开原待办":"打开原日程","修改时间、内容与提醒",()->a.finishWith(l.row[0]));
        if(planner.term.archived)return;
        hub.danger("解除课程关联","保留原"+(homework?"待办":"日程")+"、完成状态和提醒。","解除",()->
            form.save("解除关联",false,db->db.atomic(()->{
                planner.term.check(db);l.check(db);db.execute("mobileStudyUnlink",l.row[0]);db.execute("mobileTouch");
            }),()->planner.updated(false)));
        if(homework)a.mainAction(done(l)?"重新打开作业":"标记完成",true,()->toggle(l));
    }
    private void toggle(Lesson l){
        String id=l.row[0];boolean finish=!done(l);
        a.work("检查作业",db->{l.check(db);return TaskPlan.read(db,id);},plan->{
            String issues=finish?TaskPlan.completionNotice(plan,Collections.emptySet()):"";
            if(finish&&id.equals(a.getSharedPreferences("life_focus",0).getString("task","")))
                issues+=(issues.isEmpty()?"":"，")+"专注计时仍在继续";
            Runnable run=()->form.save("更新作业",true,db->db.atomic(()->{
                planner.term.check(db);l.check(db);
                if(!plan.same(TaskPlan.read(db,id)))throw new RecordFiles.Changed();
                db.change("toggle",id);if(finish)ReviewStore.taskFinished(db,id);
            }),()->{a.message(finish?"作业已完成，可在历史中重新打开。":"作业已恢复。");planner.updated(false);});
            if(issues.isEmpty())run.run();
            else a.confirm("仍然完成这项作业？",issues+"。只更新这项作业，保留子任务和关联。","仍然完成",run);
        });
    }
    private void create(Course c,int style,Runnable parent){
        boolean exam=style==EXAM;
        PersonalForms.Editor editor=form.new Editor("新建"+kind(style),parent);
        a.heading(c.name);
        LinearLayout info=a.group();
        EditText name=form.line(info,exam?"考试名称":"作业内容",exam?"例如 期末考试":"例如 交实验报告","",96);
        EditText detail=form.line(info,exam?"考场":"备注","可选",exam?c.room:"",160);
        LocalDate initial=planner.focus.isAfter(LocalDate.now())?planner.focus:LocalDate.now();
        LinearLayout when=a.group();
        PersonalForms.DateField day=form.new DateField(when,exam?"考试日期":"截止日期",initial,false);
        int defaultStart=exam?540:1200;
        PersonalForms.TimeField start=form.new TimeField(when,exam?"开考":"计划时间",defaultStart);
        PersonalForms.TimeField end=exam?form.new TimeField(when,"结束",660):null;
        PersonalForms.Choice lead=form.new Choice(when,"提醒",LEAD_LABELS,0);
        editor.dirty=()->!value(name).isEmpty()||!value(detail).equals(exam?c.room:"")||!day.date.equals(initial)||
            start.minutes!=defaultStart||(exam&&end.minutes!=660)||lead.index!=0;
        a.hint((exam?"考试会加入日历。":"作业会加入待办，初始安排在截止日。")+"新记录仅本机保存并禁止 AI 读取。");
        a.mainAction("查看并确认",true,()->{
            String title=value(name),notes=value(detail);
            if(title.isEmpty()){a.message("请填写"+(exam?"考试名称":"作业内容")+"。");return;}
            if(exam&&end.minutes<=start.minutes){a.message("结束时间要晚于开考时间。");return;}
            String[] r=LifeStore.fresh(exam?6:3,day.date.toString(),"");
            r[2]=title;r[3]=c.name+(notes.isEmpty()?"":"\n"+notes);r[5]=AgendaMath.hhmm(start.minutes);
            if(exam)r[6]=AgendaMath.hhmm(end.minutes);
            r[9]=alarm(day.date,start.minutes,LEADS[lead.index]);
            if(lead.index>0&&r[9].isEmpty()){a.message("提醒时间已经过去，请调整时间或改为不提醒。");return;}
            a.work("核对安排",db->{checkNew(db,c,style,r);return new Draft(db,c,r,style);},draft->{
                String preview=title+"\n"+r[3]+"\n"+r[4]+"  "+r[5]+(exam?" – "+r[6]:"")+"\n"+
                    (r[9].isEmpty()?"不提醒":"提醒  "+r[9])+(draft.conflict.isEmpty()?"":"\n\n"+draft.conflict);
                a.confirm(exam?"加入考试日程？":"保存为待办？",preview,draft.conflict.isEmpty()?"确认保存":"仍要保存",()->
                    form.save("保存"+kind(style),true,db->db.atomic(()->{
                        planner.term.check(db);c.check(db);
                        if(db.record("mobileStudyDuplicate",c.id,""+style,r[2],r[4],r[5],r[6])!=null)throw new RecordFiles.Changed();
                        draft.check(db,c,style);insert(db,planner.term,c,r,style);
                    }),()->form.afterReminder(!r[9].isEmpty(),()->planner.updated(exam&&pastExam(r)))));
            });
        });
    }
    private static boolean pastExam(String[] r){
        return !LocalDateTime.parse(r[4]+"T"+r[6]).isAfter(LocalDateTime.now());
    }
    private static void checkNew(LifeStore db,Course c,int style,String[] r)throws RecordFiles.Problem{
        if(db.record("mobileStudyDuplicate",c.id,""+style,r[2],r[4],r[5],r[6])!=null)
            throw new RecordFiles.Problem("这门课已经有相同时间和名称的"+kind(style)+"。");
    }
    private void search(Course c,int style,Runnable parent,String query,int pos){
        boolean exam=style==EXAM;
        a.work("查找已有记录",db->rows(db,"mobileStudyAvailable",exam?"6":"3",query,LocalDate.now().toString(),""+pos),rows->{
            a.page(exam?"关联考试日程":"关联作业待办",parent);
            a.heading(c.name);
            EditText title=form.line(a.group(),"按标题查找","输入关键词",query,96);
            a.add(a.body,a.action("查找",()->search(c,style,parent,value(title),0)),4);
            a.hint("只列出未关联课程的记录。关联保存在本机，原记录的权限不变。");
            if(rows.isEmpty())a.hint(query.isEmpty()?"没有可关联的记录。":"没有匹配的标题。");
            else{
                LinearLayout group=a.group();
                for(int i=0;i<Math.min(rows.size(),PAGE);i++){
                    String[] choice=rows.get(i);boolean complete="1".equals(choice[8]);
                    String stamp=choice[4].isEmpty()?"未排期":choice[4]+(choice[5].isEmpty()?"":"  "+choice[5]);
                    if(exam)stamp+=" – "+choice[6];
                    else if(!choice[10].isEmpty())stamp+="\n截止  "+choice[10];
                    String summary=stamp+(complete?"  ·  已完成":"");
                    a.row(group,complete?"check":null,choice[2],summary,()->a.confirm("关联到「"+c.name+"」？",
                        choice[2]+"\n"+summary+"\n只添加课程关联。","关联",()->attach(c,style,choice)));
                }
            }
            a.pages(pos,rows.size()>PAGE,PAGE,index->search(c,style,parent,query,index));
        });
    }
    private void attach(Course c,int style,String[] choice){
        String[] row=Arrays.copyOf(choice,10);
        form.save("关联"+kind(style),false,db->db.atomic(()->{
            planner.term.check(db);c.check(db);verify(row,db.one(row[0]));
            if(!choice[10].equals(deadline(db,row[0]))||db.record("mobileStudySlot",row[0])!=null)throw new RecordFiles.Changed();
            link(db,planner.term,c,row,style);db.execute("mobileTouch");
        }),()->planner.updated(style==EXAM?pastExam(row):"1".equals(row[8])));
    }
}
