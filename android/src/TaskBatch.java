package me.echodot.presence;

import android.app.*;
import android.database.Cursor;
import android.view.WindowManager;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.*;

/** Review a single filtered page, then commit all accepted changes in one transaction. */
final class TaskBatch {
    private final LifeActivity host;
    private final LifeStore db;
    private final String revision;
    private final List<String[]> page=new ArrayList<>(),selected=new ArrayList<>();
    private boolean[] checked;
    private final Supplier<String> focused;
    private final Consumer<TaskBatch> completed;
    private String title,after;
    private final Set<String> newlyCompleted=new HashSet<>();
    private final List<Change> changes=new ArrayList<>();
    private final class Change {
        final String[] before,next,notice,oldDetails,details;
        final TaskPlan prior,plan;
        final int flags;
        String[] noticeAfter;
        String blocked="";
        Change(String[] row){
            before=row;next=row.clone();flags=db.flags(row[0]);
            notice=db.record("mobileTaskNotice",row[0]);oldDetails=db.record("androidDetail",row[0]);
            details=oldDetails==null?new String[]{"","0","","0",""}:oldDetails.clone();
            prior=TaskPlan.read(db,row[0]);plan=prior.copy();
        }
        boolean dueChanged(){return !details[2].equals(oldDetails==null?"":oldDetails[2]);}
        boolean changed(){return !Arrays.equals(before,next)||dueChanged()||!plan.same(prior);}
        void commit(boolean undo){
            String[] row=undo?before:next;
            if(db.flags(row[0])!=flags||!Arrays.equals(undo?next:before,db.one(row[0])))throw new TaskPlan.Changed();
            if(!Arrays.equals(before,next)){
                if(!row[7].isEmpty()&&(db.flags(row[7])&~flags)!=0)throw new TaskPlan.Changed("里程碑的访问限制已变更");
                if(!before[8].equals(next[8])&&row[0].equals(focused.get()))throw new TaskPlan.Changed("这项待办正在专注，请结束后再试");
                if(undo&&!Arrays.equals(noticeAfter,db.record("mobileTaskNotice",row[0])))throw new TaskPlan.Changed("提醒状态已更新，为避免覆盖，本次未撤销");
                db.save(row);
                if(undo){
                    if(notice==null)db.execute("mobileRemove",row[0]);
                    else db.execute("mobileRestoreNotice",notice);
                }else noticeAfter=db.record("mobileTaskNotice",row[0]);
            }
            if(dueChanged()){
                String[] d=undo?oldDetails:details;
                if(d==null)db.execute("mobileClearDetail",row[0]);
                else db.execute("androidDetailSave",row[0],d[0],d[1],d[2],d[3],d[4]);
            }
            if(!plan.same(prior))(undo?prior:plan).storeFields(db,row[0]);
        }
    }
    TaskBatch(LifeActivity host,LifeStore db,Supplier<String> focused,Consumer<TaskBatch> completed){
        this.host=host;this.db=db;this.focused=focused;this.completed=completed;
        revision=db.revision();
    }
    private void note(String text){if(host.accessible())Toast.makeText(host,text,Toast.LENGTH_LONG).show();}
    private AlertDialog open(AlertDialog.Builder builder){
        AlertDialog d=builder.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();return d;
    }
    private boolean fresh(){
        if(!host.accessible())return false;
        if(db.revision().equals(revision))return true;
        note("列表已更新，请重新选择");host.refresh();return false;
    }
    void choose(String filter,int offset){
        try(Cursor c=db.read("mobileTaskPage",filter,LocalDate.now().toString(),""+offset)){
            while(page.size()<40&&c.moveToNext()){
                String[] row=db.one(c.getString(0));if(row!=null)page.add(row);
            }
        }
        if(page.isEmpty()){note("本页没有待办");return;}
        checked=new boolean[page.size()];selection();
    }
    void optionsFor(String[] row,int action){
        selected.add(row);
        if(action==0)priority();else waitState();
    }
    private void selection(){
        if(!fresh())return;
        String[] labels=new String[page.size()];
        for(int i=0;i<labels.length;i++){
            String[] r=page.get(i);String status=r[8].equals("1")?"已完成":r[4].isEmpty()?"未排期":r[4];
            labels[i]=r[2]+"\n"+status+(r[0].equals(focused.get())?"  ·  专注中":"");
        }
        AlertDialog dialog=open(new AlertDialog.Builder(host).setTitle("选择本页待办")
            .setMultiChoiceItems(labels,checked,(d,i,b)->{checked[i]=b;update((AlertDialog)d);})
            .setNeutralButton("全选本页",null).setNegativeButton("取消",null).setPositiveButton("继续",null));
        update(dialog);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            boolean all=total()==checked.length;
            for(int i=0;i<checked.length;i++){checked[i]=!all;dialog.getListView().setItemChecked(i,!all);}
            update(dialog);
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!fresh()){dialog.dismiss();return;}
            selected.clear();
            for(int i=0;i<page.size();i++)if(checked[i])selected.add(page.get(i));
            dialog.dismiss();operations();
        });
    }
    private int total(){int n=0;for(boolean b:checked)if(b)n++;return n;}
    private void update(AlertDialog d){
        int n=total();
        d.setTitle("本页待办  "+n+" / "+checked.length);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(n>0);
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setText(n==checked.length?"清空选择":"全选本页");
    }
    private void operations(){
        if(!fresh()||selected.isEmpty())return;
        boolean finish=TaskPlan.doneIntent(selected);
        open(new AlertDialog.Builder(host).setTitle("已选 "+selected.size()+" 项待办")
            .setItems(new String[]{finish?"完成未完成项":"恢复为未完成","安排日期","顺延一天","移动到里程碑","优先级","等待与跟进","截止日"},
                (d,i)->{
                    switch(i){
                        case 0:changeDone(finish);break;
                        case 1:host.pick(LocalDate.now(),this::schedule);break;
                        case 2:schedule("");break;
                        case 3:milestones();break;
                        case 4:priority();break;
                        case 5:waitState();break;
                        case 6:deadline();break;
                    }
                }).setNeutralButton("重新选择",(d,w)->selection()).setNegativeButton("取消",null));
    }
    private void changeDone(boolean done){
        Set<String> finishing=new HashSet<>();
        if(done)for(String[] row:selected)if(!focused.get().equals(row[0]))finishing.add(row[0]);
        preview(done?"完成待办":"恢复待办","不改变子任务和前置待办的状态。",c->{
            if(c.before[0].equals(focused.get())){c.blocked="正在专注";return "";}
            c.next[8]=done?"1":"0";
            return done?TaskPlan.completionNotice(c.prior,finishing):"";
        });
    }
    private void schedule(String date){
        boolean alarm=false;
        for(String[] r:selected)if(!r[4].isEmpty()&&!r[9].isEmpty()&&!r[4].equals(date)){alarm=true;break;}
        if(!alarm){schedule(date,false);return;}
        open(new AlertDialog.Builder(host).setTitle("跟随计划日期移动提醒？")
            .setMessage("按各自相差天数调整。未排期的待办保留原提醒。截止日和跟进日保持不变。")
            .setNegativeButton("取消",null).setNeutralButton("保留原提醒",(d,w)->schedule(date,false))
            .setPositiveButton("一起移动",(d,w)->schedule(date,true)));
    }
    private void schedule(String date,boolean alarms){
        preview(date.isEmpty()?"各自顺延一天":"安排到 "+date,"截止日和跟进日保持不变。"+(alarms?"随日期移动已有提醒。":"保留现有提醒。"),c->{
            String[] r=c.before;
            c.next[4]=date.isEmpty()?(r[4].isEmpty()?LocalDate.now():LocalDate.parse(r[4])).plusDays(1).toString():date;
            if(c.next[4].length()!=10)throw new TaskPlan.Changed("顺延日期超出范围");
            if(alarms)c.next[9]=TaskPlan.moveReminder(r,c.next[4]);
            return c.next[4]+(c.next[9].equals(r[9])?"":"  ·  提醒 "+c.next[9])+
                (!c.details[2].isEmpty()&&c.next[4].compareTo(c.details[2])>0?"  ·  晚于截止日":"");
        });
    }
    private void milestones(){
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        ids.add("");labels.add("移出里程碑，作为独立待办");
        try(Cursor c=db.read("mobileMilestones")){
            while(c.moveToNext()){ids.add(c.getString(0));labels.add(c.getString(2)+"  /  "+c.getString(1));}
        }
        open(new AlertDialog.Builder(host).setTitle("选择里程碑").setItems(labels.toArray(new String[0]),(d,w)->{
            String dest=ids.get(w);
            preview("移动待办",labels.get(w)+"\n保留原有日期、提醒和隐私限制。",c->{
                if((db.flags(dest)&~c.flags)!=0){c.blocked="目标限制更严格，请先调整待办权限";return "";}
                c.next[7]=dest;return "";
            });
        }).setNegativeButton("取消",null));
    }
    private void priority(){
        open(new AlertDialog.Builder(host).setTitle("设置优先级").setItems(TaskPlan.PRIORITIES,(d,w)->
            preview(TaskPlan.PRIORITIES[w],"按优先级调整可执行待办的顺序。",c->{c.plan.priority=w;return "";}))
            .setNegativeButton("取消",null));
    }
    private void waitState(){
        open(new AlertDialog.Builder(host).setTitle("等待与跟进")
            .setItems(new String[]{"取消等待","等待，暂不定日期","明天跟进","选择跟进日期"},(d,w)->{
                if(w==3){host.pick(LocalDate.now().plusDays(1),day->waiting(true,day));return;}
                waiting(w!=0,w==2?LocalDate.now().plusDays(1).toString():"");
            }).setNegativeButton("取消",null));
    }
    private void waiting(boolean waiting,String follow){
        preview(!waiting?"取消等待":follow.isEmpty()?"标记为等待中":follow+" 跟进",
            "保留计划日期、截止日和提醒。跟进事项会显示在“今天”，不会自动创建系统通知。",c->{
                if(c.before[8].equals("1")&&waiting){c.blocked="已完成";return "";}
                c.plan.waiting=waiting;c.plan.follow=follow;
                return !waiting&&c.plan.blockers(Collections.emptySet())>0?"仍有前置未完成":"";
            });
    }
    private void deadline(){
        open(new AlertDialog.Builder(host).setTitle("截止日")
            .setItems(new String[]{"设置截止日","清除截止日"},(d,w)->{
                if(w==0)host.pick(LocalDate.now(),this::deadline);else deadline("");
            }).setNegativeButton("取消",null));
    }
    private void deadline(String day){
        preview(day.isEmpty()?"清除截止日":"截止于 "+day,"不改变计划日期、提醒或跟进日。",c->{
            c.details[2]=day;
            return !day.isEmpty()&&c.before[4].compareTo(day)>0?"计划日期晚于截止日":"";
        });
    }
    private void preview(String action,String explanation,Function<Change,String> edit){
        if(!fresh())return;
        title=action;changes.clear();List<String> lines=new ArrayList<>(),skips=new ArrayList<>();
        try{
            for(String[] row:selected){
                Change c=new Change(row);
                String description=edit.apply(c);
                if(!c.blocked.isEmpty()){skips.add(row[2]+"  ·  "+c.blocked);continue;}
                if(!c.changed()){skips.add(row[2]+"  ·  无变化");continue;}
                changes.add(c);lines.add(row[2]+(description.isEmpty()?"":"\n"+description));
            }
        }catch(TaskPlan.Changed changed){note(changed.getMessage());return;}
        catch(RuntimeException e){note("无法读取这批待办，请重新选择");return;}
        Set<String> moving=new HashSet<>();
        for(Change c:changes)if(AgendaMath.timeChanged(c.before,c.next))moving.add(c.before[0]);
        for(int index=0;index<changes.size();index++){
            Change c=changes.get(index);
            if(!moving.contains(c.before[0]))continue;
            String caution=AgendaMath.conflicts(db,c.next,moving);
            for(Change other:changes)if(other!=c&&moving.contains(other.before[0])&&AgendaMath.overlaps(c.next,other.next)){
                caution+=(caution.isEmpty()?"":"\n")+"和同批的“"+other.next[2]+"”时段重叠";break;
            }
            if(db.record("mobileSeries",c.before[0])!=null)caution+=(caution.isEmpty()?"":"\n")+"重复安排只移动选中项";
            if(!caution.isEmpty())lines.set(index,lines.get(index)+"\n"+caution);
        }
        String message=explanation+"\n\n将更改 "+changes.size()+" 项，跳过 "+skips.size()+" 项";
        if(!lines.isEmpty())message+="\n\n"+String.join("\n\n",lines);
        if(!skips.isEmpty())message+="\n\n跳过\n"+String.join("\n",skips);
        AlertDialog.Builder builder=new AlertDialog.Builder(host).setTitle(title).setMessage(message).setNegativeButton("取消",null);
        if(checked!=null)builder.setNeutralButton("返回选择",(d,w)->operations());
        if(!changes.isEmpty())builder.setPositiveButton("确认更改",(d,w)->commit());
        open(builder);
    }
    private void commit(){
        if(!fresh())return;
        try{
            db.atomic(()->{
                if(!db.revision().equals(revision))throw new TaskPlan.Changed();
                for(Change change:changes)change.commit(false);
                newlyCompleted.clear();
                for(Change change:changes)if("0".equals(change.before[8])&&"1".equals(change.next[8])){
                    String goal=ReviewStore.taskFinished(db,change.next[0]);
                    if(goal!=null)newlyCompleted.add(goal);
                }
                after=db.revision();
            });
        }catch(TaskPlan.Changed changed){note(changed.getMessage());return;}
        catch(RuntimeException failed){note("未能保存，本批待办均未更改");return;}
        completed.accept(this);
    }
    String receipt(){return title+"  ·  "+changes.size()+" 项";}
    boolean undo(){
        if(after==null||!host.accessible())return false;
        try{
            db.atomic(()->{
                if(!after.equals(db.revision()))throw new TaskPlan.Changed("本机资料已更新，未覆盖后续修改");
                for(Change item:changes)item.commit(true);
                for(String goal:newlyCompleted)ReviewStore.undoFinished(db,goal);
                db.execute("mobileTouch");
            });
        }catch(TaskPlan.Changed changed){note(changed.getMessage());return false;}
        catch(RuntimeException failed){note("无法撤销，当前待办已全部保留");return false;}
        after=null;note("已撤销本批更改");return true;
    }
}
