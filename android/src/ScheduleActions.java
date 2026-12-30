package me.echodot.presence;

import android.app.*;
import android.database.Cursor;
import android.widget.Toast;
import android.view.WindowManager;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.*;

/** Calendar actions share the same conflict review as edits made from Today and search. */
final class ScheduleActions {
    final LifeActivity a;
    final LifeStore db;
    ScheduleActions(LifeActivity host,LifeStore store){a=host;db=store;}
    AlertDialog show(AlertDialog.Builder b){
        AlertDialog d=b.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    void note(String text){if(a.accessible())Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    static boolean supports(String[] row){return row!=null&&("3".equals(row[1])||"6".equals(row[1]));}
    private static LocalDate date(String[] row,LocalDate fallback){return row[4].isEmpty()?fallback:LocalDate.parse(row[4]);}
    void options(String id,LocalDate day){
        String[] row=db.one(id);
        if(!supports(row)){note("原安排已变更");a.refresh();return;}
        boolean repeating=db.record("mobileSeries",id)!=null;
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        labels.add("打开详情");actions.add(()->a.openFoundEntry(id,0));
        if(!row[8].equals("1")){
            labels.add("改期");actions.add(()->a.pick(date(row,day),s->move(id,LocalDate.parse(s),null)));
            labels.add("选择当天空档");actions.add(()->available(id,day));
            labels.add("调整起止时间");actions.add(()->a.time(row[5],s->a.time(row[6].isEmpty()?s:row[6],e->{
                if(s.compareTo(e)>=0){note("结束时间需要晚于开始时间");return;}
                String[] next=row.clone();next[4]=date(row,day).toString();next[5]=s;next[6]=e;propose(row,next);
            })));
            if("3".equals(row[1])&&!row[5].isEmpty()){
                labels.add("清除占用时段");actions.add(()->{String[] next=row.clone();next[5]=next[6]="";propose(row,next);});
            }
        }
        if(repeating||!row[4].isEmpty()&&row[8].equals("0")){
            labels.add(repeating?"管理重复系列":"设为重复事项");actions.add(()->new RepeatSeries(this).menu(row));
        }
        if(repeating&&"0".equals(row[8])){
            labels.add("跳过安排");actions.add(()->remove(row,true,a::refresh));
        }
        labels.add("移到回收站");actions.add(()->remove(row,false,a::refresh));
        show(new AlertDialog.Builder(a).setTitle(row[2]).setItems(labels.toArray(new String[0]),(d,w)->{
            if(a.accessible())actions.get(w).run();
        }).setNegativeButton("取消",null));
    }
    private void available(String id,LocalDate date){
        if(date.isBefore(LocalDate.now())){note("请在今天或以后的日期选择空档");return;}
        List<AgendaMath.Slot> gaps=AgendaMath.current(a,db,date).gaps;
        if(gaps.isEmpty()){note("当日范围内没有剩余空档");return;}
        String[] labels=new String[gaps.size()];
        for(int i=0;i<gaps.size();i++)labels[i]=gaps.get(i).label()+"  ·  "+AgendaMath.length(gaps.get(i).duration());
        show(new AlertDialog.Builder(a).setTitle(date+" 的空档").setItems(labels,(d,w)->move(id,date,gaps.get(w)))
            .setNegativeButton("取消",null));
    }
    void move(String id,LocalDate target,AgendaMath.Slot original){
        AgendaMath.Slot slot=original==null?null:AgendaMath.recheck(a,db,target,original);
        if(original!=null&&slot==null){note("空档已经变化，请重新选择");a.refresh();return;}
        String[] row=db.one(id);
        if(!supports(row)||!"0".equals(row[8])){note("待办或日程已变更，请重新打开");a.refresh();return;}
        String[] next=row.clone();next[4]=target.toString();
        if(slot!=null){
            int length;
            if(AgendaMath.timed(row))length=AgendaMath.minutes(row[6])-AgendaMath.minutes(row[5]);
            else{
                int estimate=TaskPlan.read(db,id).estimate;
                long remain=estimate*60000L-TaskPlan.spent(db,id);
                length=remain<=0?25:(int)((remain+59999)/60000);
            }
            next[5]=AgendaMath.hhmm(slot.start);next[6]=AgendaMath.hhmm(Math.min(slot.end,slot.start+length));
            if(length>slot.duration()){
                show(new AlertDialog.Builder(a).setTitle("这个空档放不下整项安排")
                    .setMessage("原时长 "+AgendaMath.length(length)+"，空档只有 "+AgendaMath.length(slot.duration())+"。可只安排这段时间，任务估时保持不变。")
                    .setNegativeButton("返回",null).setPositiveButton("按空档预览",(d,i)->propose(row,next,slot)));return;
            }
        }
        propose(row,next,slot);
    }
    private void propose(String[] before,String[] next){propose(before,next,null);}
    private void propose(String[] before,String[] next,AgendaMath.Slot slot){
        if(!AgendaMath.timeChanged(before,next)){note("日期和时间没有变化");return;}
        review(before,next,true,false,null,apply->{
            if(!a.accessible())return;
            if(slot!=null){
                AgendaMath.Slot updated=AgendaMath.recheck(a,db,LocalDate.parse(next[4]),slot);
                if(updated==null||updated.start>AgendaMath.minutes(next[5])||updated.end<AgendaMath.minutes(next[6])){
                    note("确认期间空档已变化，请重新选择");a.refresh();return;
                }
            }
            try{db.atomic(()->{apply.accept(db);db.save(next);});}
            catch(TaskPlan.Changed changed){note(changed.getMessage());return;}
            catch(RuntimeException error){note("未能调整排期，原记录已保留");return;}
            a.scheduleMoved(LocalDate.parse(next[4]));
        });
    }
    void reviewEditor(String[] before,String[] next,boolean exists,String due,Consumer<Consumer<LifeStore>> ready){
        if(exists&&"3".equals(before[1])&&"3".equals(next[1])&&next[4].isEmpty()&&!before[4].isEmpty()
            &&db.record("mobileSeries",before[0])!=null){
            String revision=db.revision();
            show(new AlertDialog.Builder(a).setTitle("取消本次排期？")
                .setMessage("本次会成为独立的未排期待办，其他成员保留原重复关系。")
                .setNegativeButton("取消",null).setPositiveButton("解除本次并保存",(d,w)->ready.accept(store->{
                    if(!revision.equals(store.revision()))throw new TaskPlan.Changed();
                    store.execute("mobileLeaveSeries",before[0]);
                })));return;
        }
        String[] details=exists?db.record("androidDetail",before[0]):null;
        boolean dueChanged=!due.equals(details==null?"":details[2]);
        if(!supports(next)||exists&&!dueChanged&&!AgendaMath.timeChanged(before,next)&&next[1].equals(before[1])){
            ready.accept(store->{});return;
        }
        review(before,next,exists,true,due,ready);
    }
    private static final class Change {
        final String[] old,next;
        final String alarm;
        Change(String[] before,String[] after,boolean adjust){
            old=before;next=after;alarm=adjust?AgendaMath.shiftedAlarm(before,after):after[9];
        }
    }
    void scope(String[] row,String action,Consumer<List<String[]>> ready){
        String[] series=db.record("mobileSeries",row[0]);
        if(series==null){ready.accept(Collections.singletonList(row));return;}
        show(new AlertDialog.Builder(a).setTitle(action+"的范围")
            .setItems(new String[]{"仅这一次","这次及以后","整个系列"},(d,w)->{
                if(!a.accessible())return;
                if(!Arrays.equals(series,db.record("mobileSeries",row[0]))){note("重复关系已变化，请重新选择");return;}
                List<String[]> rows=new ArrayList<>();
                if(w==0)rows.add(row);
                else try(Cursor c=db.read("mobileMembers",series[0],w==1?series[1]:"0")){
                    while(c.moveToNext())rows.add(LifeStore.fields(c));
                }
                ready.accept(rows);
            }).setNegativeButton("取消",null));
    }
    private void review(String[] before,String[] next,boolean exists,boolean editor,String due,Consumer<Consumer<LifeStore>> ready){
        Consumer<List<String[]>> prepare=members->{
            if(!a.accessible())return;
            String version=db.revision();
            if(exists&&!Arrays.equals(before,db.one(before[0]))){note("安排已有变化，请重新打开");return;}
            List<Change> changes=new ArrayList<>();
            try{
                changes.add(new Change(before,next,!editor));
                for(String[] row:members){
                    if(row[0].equals(before[0])||row[8].equals("1"))continue;
                    if(before[4].isEmpty()||next[4].isEmpty())throw new TaskPlan.Changed("取消日期时只能修改本次，请重新选择");
                    String[] copy=row.clone();
                    long delta=ChronoUnit.DAYS.between(LocalDate.parse(before[4]),LocalDate.parse(next[4]));
                    copy[4]=LocalDate.parse(row[4]).plusDays(delta).toString();
                    if(copy[4].length()!=10)throw new TaskPlan.Changed("日期超出可用范围");
                    if(!before[5].equals(next[5])||!before[6].equals(next[6])){copy[5]=next[5];copy[6]=next[6];}
                    changes.add(new Change(row,copy,true));
                }
                confirm(changes,version,editor,due,ready);
            }catch(TaskPlan.Changed change){note(change.getMessage());}
            catch(DateTimeException invalid){note("请检查日期和时间");}
        };
        if(!exists||!before[1].equals(next[1])||next[4].isEmpty()||!AgendaMath.timeChanged(before,next))prepare.accept(Collections.singletonList(before));
        else scope(before,"调整排期",prepare);
    }
    static String describe(String[] r){
        return r[4]+(r[5].isEmpty()?"":"  "+r[5])+(r[6].isEmpty()?"":" – "+r[6]);
    }
    private void confirm(List<Change> changes,String revision,boolean editor,String due,Consumer<Consumer<LifeStore>> ready){
        Set<String> ids=new HashSet<>();
        for(Change c:changes)ids.add(c.old[0]);
        List<String> lines=new ArrayList<>();boolean adjust=false,warn=false;
        for(Change c:changes){
            StringBuilder info=new StringBuilder(describe(c.next));
            if(!c.next[9].equals(c.alarm)){info.append("\n可移动提醒至 ").append(c.alarm);adjust=true;}
            String overlaps=AgendaMath.conflicts(db,c.next,ids);
            if(!overlaps.isEmpty()){info.append('\n').append(overlaps);warn=true;}
            for(Change other:changes)if(c!=other&&AgendaMath.overlaps(c.next,other.next)){
                info.append("\n与本次调整中的另一项重叠");warn=true;break;
            }
            if("3".equals(c.next[1])){
                String[] detail=db.record("androidDetail",c.next[0]);
                String deadline=c==changes.get(0)&&due!=null?due:detail==null?"":detail[2];
                if(!deadline.isEmpty()&&deadline.compareTo(c.next[4])<0){info.append("\n晚于截止日 ").append(deadline);warn=true;}
            }
            lines.add(info.toString());
        }
        Consumer<Boolean> proceed=moveAlarms->{
            if(!a.accessible())return;
            if(moveAlarms)for(Change c:changes)c.next[9]=c.alarm;
            ready.accept(store->{
                if(!revision.equals(store.revision()))throw new TaskPlan.Changed("预览后内容有变化，请重新确认");
                // The caller saves the editor's first row and all local attachments in the same transaction.
                for(int i=1;i<changes.size();i++)store.save(changes.get(i).next);
            });
        };
        if(editor&&changes.size()==1&&!warn){proceed.accept(false);return;}
        String summary=changes.size()+" 项安排"+(changes.size()>1?"。只联动排期和提醒，已完成的其他待办保留原状。":"。")+
            (editor?"本次提醒以编辑页为准。":"截止日与跟进日不变。");
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(warn?"请核对排期冲突":"确认调整排期？")
            .setMessage(summary+"\n\n"+String.join("\n\n",lines)).setNegativeButton("取消",null);
        if(adjust)b.setNeutralButton("保留提醒",(d,w)->proceed.accept(false));
        b.setPositiveButton(adjust?"一起移动":warn?"仍然保存":"确认调整",(d,w)->proceed.accept(true));
        show(b);
    }
    void remove(String[] row,boolean skip,Runnable after){
        scope(row,skip?"跳过":"删除",members->{
            if(!a.accessible())return;
            String revision=db.revision();List<String[]> work=new ArrayList<>();List<String> dates=new ArrayList<>();
            String active=a.getSharedPreferences("life_focus",0).getString("task","");
            for(String[] item:members){
                if(skip&&"1".equals(item[8]))continue;
                if(item[0].equals(active)){note("选中范围包含正在计时的待办，请先结束计时");return;}
                work.add(item);dates.add(describe(item)+"  "+item[2]);
            }
            if(work.isEmpty()){note("没有可更改的事项");return;}
            show(new AlertDialog.Builder(a).setTitle((skip?"跳过 ":"移至回收站  ")+work.size()+" 项？")
                .setMessage("这些安排及其提醒将移出当前日历，可在回收站逐条恢复。"+(skip?"已完成项会保留。":"")+"\n\n"+String.join("\n",dates))
                .setNegativeButton("取消",null).setPositiveButton(skip?"确认跳过":"移至回收站",(d,w)->{
                    try{db.atomic(()->{
                        if(!revision.equals(db.revision()))throw new TaskPlan.Changed();
                        for(String[] item:work){
                            if(!Arrays.equals(item,db.one(item[0])))throw new TaskPlan.Changed();
                            db.execute("delete",item[0]);if(skip)db.execute("mobileSkip",item[0]);
                        }
                    });}catch(RuntimeException changed){note("记录已有变化，未移除任何一项");return;}
                    after.run();
                }));
        });
    }
}
