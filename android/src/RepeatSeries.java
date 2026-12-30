package me.echodot.presence;

import android.app.AlertDialog;
import android.database.Cursor;
import android.text.*;
import android.widget.EditText;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Finite, reviewed occurrences. Other clients still see ordinary rows and ordinary reminders. */
final class RepeatSeries {
    private static final String[] RULES={"每天","工作日（周一至周五）","每周","每月"};
    private static final int MAX=120;
    private final ScheduleActions ui;
    private final LifeActivity a;
    private final LifeStore db;
    RepeatSeries(ScheduleActions ui){this.ui=ui;a=ui.a;db=ui.db;}
    void menu(String[] row){
        if(!a.accessible()||!ScheduleActions.supports(row)||!Arrays.equals(row,db.one(row[0]))){ui.note("请重新打开这项安排");return;}
        String[] current=db.record("mobileSeries",row[0]);
        if(current!=null){manage(row,current);return;}
        if(row[4].isEmpty()||"1".equals(row[8])){ui.note("请先为未完成的事项安排日期");return;}
        ui.show(new AlertDialog.Builder(a).setTitle("重复频率").setItems(RULES,(d,rule)->{
            ui.show(new AlertDialog.Builder(a).setTitle("重复到什么时候？")
                .setItems(new String[]{"共 4 次","共 7 次","共 12 次","共 30 次","自定次数","选择结束日期"},(b,i)->{
                    if(i==5){
                        LocalDate start=LocalDate.parse(row[4]);
                        a.pick(start.plusMonths(1),s->build(row,rule,MAX,LocalDate.parse(s)));
                    }else if(i==4)custom(row,rule);
                    else build(row,rule,new int[]{4,7,12,30}[i],null);
                }).setNegativeButton("取消",null));
        }).setNegativeButton("取消",null));
    }
    private void custom(String[] row,int rule){
        EditText count=new EditText(a);count.setHint("含当前项，2 至 "+MAX+" 次");count.setInputType(InputType.TYPE_CLASS_NUMBER);
        count.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        AlertDialog d=ui.show(new AlertDialog.Builder(a).setTitle("重复次数").setView(count)
            .setNegativeButton("取消",null).setPositiveButton("预览",null));
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int times=0;try{times=Integer.parseInt(count.getText().toString());}catch(NumberFormatException ignored){}
            if(times<2||times>MAX){count.setError("请输入 2 至 "+MAX+" 之间的次数");return;}
            d.dismiss();build(row,rule,times,null);
        });
    }
    static LocalDate next(LocalDate original,LocalDate previous,int index,int rule){
        if(rule==3)return original.plusMonths(index);
        if(rule==2)return original.plusWeeks(index);
        LocalDate result=previous.plusDays(1);
        if(rule==1)while(result.getDayOfWeek().getValue()>5)result=result.plusDays(1);
        return result;
    }
    private void build(String[] row,int rule,int count,LocalDate through){
        if(!a.accessible())return;
        String revision=db.revision();
        if(!Arrays.equals(db.one(row[0]),row)||db.record("mobileSeries",row[0])!=null){ui.note("原安排已变更，请重新选择");return;}
        int flags=db.flags(row[0]);
        List<String[]> copies=new ArrayList<>();List<String> due=new ArrayList<>(),dates=new ArrayList<>();
        String[] details=db.record("androidDetail",row[0]);String deadline=details==null?"":details[2];
        LocalDate start=LocalDate.parse(row[4]),previous=start;int warnings=0;
        dates.add(ScheduleActions.describe(row)+"  ·  原安排");
        try{
            for(int i=1;i<count||through!=null;i++){
                LocalDate day=next(start,previous,i,rule);previous=day;
                if(through!=null&&day.isAfter(through))break;
                if(i>=MAX){ui.note("所选范围超过 120 次，请缩短结束日期");return;}
                if(day.getYear()>9999)throw new DateTimeException("range");
                String[] copy=row.clone();copy[0]=RecordFiles.uid();copy[4]=day.toString();copy[9]=TaskPlan.moveReminder(row,copy[4]);
                String target=deadline.isEmpty()?"":LocalDate.parse(deadline).plusDays(ChronoUnit.DAYS.between(start,day)).toString();
                if(target.length()>10)throw new DateTimeException("range");
                copies.add(copy);due.add(target);
                String warning=AgendaMath.conflicts(db,copy,Collections.emptySet());if(!warning.isEmpty())warnings++;
                dates.add(ScheduleActions.describe(copy)+(copy[9].isEmpty()?"":"\n提醒 "+copy[9])+
                    (target.isEmpty()?"":"\n截止 "+target)+(warning.isEmpty()?"":"\n"+warning));
            }
        }catch(DateTimeException|TaskPlan.Changed badDate){ui.note("日期或提醒超出范围，请缩短重复区间");return;}
        if(copies.isEmpty()){ui.note("该结束日期前没有新的重复日期");return;}
        String scope=flags==0?"每次都会生成普通记录，按当前同步设置处理。":"每次都继承原记录的限制。";
        String intro=RULES[rule]+"，共 "+(copies.size()+1)+" 次，含原安排。"+(warnings>0?"有 "+warnings+" 项时段冲突。":"")+
            "\n"+scope+"\n复制正文、计划时段、相对提醒和截止日。子任务重新开始。附件、前置关系、等待和专注用时不复制。"+
            (rule==3?"\n短月按当月最后一天安排，后续按起始日计算。":"");
        ui.show(new AlertDialog.Builder(a).setTitle("新增 "+copies.size()+" 项安排？")
            .setMessage(intro+"\n\n"+String.join("\n\n",dates)).setNegativeButton("取消",null)
            .setPositiveButton(warnings==0?"确认新增":"仍然新增",(d,w)->{
                if(!a.accessible())return;
                try{
                    db.atomic(()->{
                        if(!revision.equals(db.revision())||!Arrays.equals(row,db.one(row[0]))||db.record("mobileSeries",row[0])!=null)
                            throw new TaskPlan.Changed();
                        String group=RecordFiles.uid();
                        db.execute("mobileAddMember",row[0],group,"0",""+rule);
                        TaskPlan template=TaskPlan.read(db,row[0]),plan=new TaskPlan();
                        plan.estimate=template.estimate;plan.priority=template.priority;
                        for(TaskPlan.Step step:template.steps)plan.steps.add(new TaskPlan.Step(step.text,false));
                        for(int i=0;i<copies.size();i++){
                            String[] copy=copies.get(i);
                            db.protect(copy,row[0],flags);db.insertOnly(copy);
                            if(copy[1].equals("3")){
                                if(!due.get(i).isEmpty())db.execute("androidDetailSave",copy[0],"","0",due.get(i),"0","");
                                plan.save(db,copy[0],new TaskPlan());
                            }
                            db.execute("mobileAddMember",copy[0],group,""+(i+1),""+rule);
                        }
                    });
                }catch(RuntimeException e){ui.note("未创建重复事项，请检查原记录和日期。所有新增已回滚。");return;}
                a.refresh();ui.note("已新增 "+copies.size()+" 项安排");
            }));
    }
    private void manage(String[] row,String[] current){
        List<String> dates=new ArrayList<>();List<String> ids=new ArrayList<>();
        try(Cursor c=db.read("mobileMembers",current[0],"0")){
            while(c.moveToNext()){
                String[] member=LifeStore.fields(c);dates.add(ScheduleActions.describe(member)+
                    (member[8].equals("1")?"  ·  已完成":"")+(member[0].equals(row[0])?"  ·  当前":""));
                ids.add(member[0]);
            }
        }
        String revision=db.revision();
        ui.show(new AlertDialog.Builder(a).setTitle(RULES[Integer.parseInt(current[2])]+"  ·  "+dates.size()+" 项")
            .setItems(dates.toArray(new String[0]),(d,w)->a.openFoundEntry(ids.get(w),0))
            .setNegativeButton("关闭",null).setNeutralButton("解除系列",(d,w)->ui.show(new AlertDialog.Builder(a)
                .setTitle("解除这个系列？").setMessage("保留所有记录和提醒，以后这些事项分别调整。已移除的成员恢复后也会成为独立事项。")
                .setNegativeButton("取消",null).setPositiveButton("解除关联",(b,n)->{
                    try{db.atomic(()->{
                        if(!revision.equals(db.revision()))throw new TaskPlan.Changed();
                        db.execute("mobileEndSeries",current[0]);db.execute("mobileTouch");
                    });}catch(RuntimeException changed){ui.note("原安排已变更，请重新打开");return;}
                    a.refresh();ui.note("已解除系列，原安排都已保留");
                }))));
    }
}
