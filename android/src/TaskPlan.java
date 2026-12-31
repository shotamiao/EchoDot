package me.echodot.presence;

import android.database.Cursor;
import java.time.LocalDate;
import java.util.*;

/**
 * Local-only task details. The normal record remains the scheduling and completion authority.
 * suggestedMinutes and doneIntent adapted from Super Productivity, MIT.
 * Copyright (c) 2018 Johannes Millan. See licenses/super-productivity.txt and THIRD_PARTY.md.
 */
final class TaskPlan {
    static final String[] PRIORITIES={"无优先级","低优先级","中优先级","高优先级"};
    static final int MAX_STEPS=60,MAX_NEEDS=24;
    static final class Changed extends IllegalStateException {
        Changed(String message){super(message);}
        Changed(){this("待办已有变化，请重新打开后再试");}
    }
    static final class Step {
        final String text;final boolean done;
        Step(String text,boolean done){this.text=text;this.done=done;}
        @Override public boolean equals(Object o){
            if(!(o instanceof Step))return false;Step other=(Step)o;
            return done==other.done&&text.equals(other.text);
        }
        @Override public int hashCode(){return Objects.hash(text,done);}
    }
    static final class Need {
        final String id,title;
        final boolean done,missing;
        Need(String id,String title,String status){
            this.id=id;this.title=title==null?"前置待办已移除":title;
            done="1".equals(status);missing=title==null;
        }
    }
    int priority,estimate;
    boolean waiting;
    String follow="";
    final List<Step> steps=new ArrayList<>();
    final LinkedHashMap<String,Need> needs=new LinkedHashMap<>();
    TaskPlan copy(){
        TaskPlan p=new TaskPlan();
        p.priority=priority;p.estimate=estimate;p.waiting=waiting;p.follow=follow;
        p.steps.addAll(steps);p.needs.putAll(needs);return p;
    }
    boolean same(TaskPlan p){
        return priority==p.priority&&estimate==p.estimate&&waiting==p.waiting&&follow.equals(p.follow)&&
            steps.equals(p.steps)&&needs.keySet().equals(p.needs.keySet());
    }
    int completed(){int count=0;for(Step step:steps)if(step.done)count++;return count;}
    int blockers(Set<String> finishing){
        int total=0;
        for(Need n:needs.values())if(!n.done&&!finishing.contains(n.id))total++;
        return total;
    }
    String summary(){
        List<String> parts=new ArrayList<>();
        if(priority>0)parts.add(PRIORITIES[priority]);
        if(estimate>0)parts.add("预计 "+estimate+" 分钟");
        if(waiting)parts.add(follow.isEmpty()?"等待中":follow+" 跟进");
        if(!steps.isEmpty())parts.add("子任务 "+completed()+"/"+steps.size());
        int blockers=blockers(Collections.emptySet());
        if(!needs.isEmpty())parts.add(blockers==0?"前置已完成":blockers+" 项前置未完成");
        return String.join("  ·  ",parts);
    }
    static boolean annotated(LifeStore db,String id){return db.record("mobileHasTaskPlan",id)!=null||db.record("mobileSeries",id)!=null||db.record("mobileStudySlot",id)!=null;}
    static TaskPlan read(LifeStore db,String id){
        TaskPlan result=new TaskPlan();String[] row=db.record("mobilePlan",id);
        if(row!=null){
            result.priority=Integer.parseInt(row[0]);result.waiting=row[1].equals("1");
            result.follow=row[2];result.estimate=Integer.parseInt(row[3]);
        }
        try(Cursor c=db.read("mobileSteps",id)){
            while(c.moveToNext())result.steps.add(new Step(c.getString(0),c.getInt(1)!=0));
        }
        try(Cursor c=db.read("mobileRequirements",id)){
            while(c.moveToNext()){
                Need n=new Need(c.getString(0),c.getString(1),c.getString(2));
                result.needs.put(n.id,n);
            }
        }
        return result;
    }
    void verify(LifeStore db,String id){
        if(!same(read(db,id)))throw new Changed();
    }
    void storeFields(LifeStore db,String id){
        if(priority<0||priority>3||estimate<0||estimate>1440||!waiting&&!follow.isEmpty())throw new Changed();
        if(!follow.isEmpty()&&!LocalDate.parse(follow).toString().equals(follow))throw new Changed();
        if(priority==0&&!waiting&&estimate==0)db.execute("mobileClearPlan",id);
        else db.execute("mobileSetPlan",id,""+priority,waiting?"1":"0",follow,""+estimate);
        db.execute("mobileTouch");
    }
    // Runs inside the editor's transaction, after the main row has been saved.
    void save(LifeStore db,String id,TaskPlan previous){
        if(same(previous))return;
        previous.verify(db,id);
        if(db.record("mobileHasTask",id)==null||steps.size()>MAX_STEPS||needs.size()>MAX_NEEDS)throw new Changed();
        storeFields(db,id);
        if(!steps.equals(previous.steps)){
            db.execute("mobileClearSteps",id);int seq=0;
            for(Step s:steps){
                if(s.text.trim().isEmpty()||s.text.length()>160||s.text.indexOf(0)>=0||
                        !java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(s.text))throw new Changed("请检查子任务内容");
                db.execute("mobileAddStep",id,""+seq++,s.text,s.done?"1":"0");
            }
        }
        if(!needs.keySet().equals(previous.needs.keySet())){
            db.execute("mobileClearNeeds",id);
            for(Need n:needs.values()){
                if(!n.missing&&db.record("mobileHasTask",n.id)==null)throw new Changed("前置待办已移除，请重新选择");
                if(db.record("mobileWouldCycle",n.id,id)!=null)throw new Changed("两项待办不能互相等待，请移除循环依赖");
                db.execute("mobileNeed",id,n.id);
            }
        }
    }
    static void restore(LifeStore db,String ticket,String id){
        for(String name:new String[]{"mobilePlanRestore","mobileStepsRestore","mobileNeedsRestore","mobileNextRestore","mobileWorkRestore"})
            db.execute(name,id,"bin:"+ticket);
    }
    static long spent(LifeStore db,String id){return Long.parseLong(db.record("mobileTotalWork",id)[0]);}
    // Super Productivity getCountdownDurationForTask, adapted to minutes and SQLite millisecond totals.
    static int suggestedMinutes(int fallback,int estimate,long elapsed){
        long left=estimate*60000L-elapsed;
        if(left<=0)return fallback;
        return Math.min(fallback,(int)((left+59999L)/60000L));
    }
    // Super Productivity resolveDoneIntent, with a mixed selection only the open rows change.
    static boolean doneIntent(List<String[]> selection){
        for(String[] row:selection)if(!"1".equals(row[8]))return true;
        return false;
    }
    static String completionNotice(TaskPlan p,Set<String> finishing){
        List<String> lines=new ArrayList<>();
        if(p.waiting)lines.add("仍标记为等待中");
        int blocked=p.blockers(finishing);
        if(blocked>0)lines.add("前置待办还有 "+blocked+" 项未完成");
        if(p.completed()<p.steps.size())lines.add("子任务还有 "+(p.steps.size()-p.completed())+" 项未完成");
        return String.join("，",lines);
    }
    static String moveReminder(String[] row,String day){
        if(row[9].isEmpty()||row[4].isEmpty()||day.isEmpty())return row[9];
        long days=java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(row[4]),LocalDate.parse(day));
        LocalDate alarm=LocalDate.parse(row[9].substring(0,10)).plusDays(days);
        if(alarm.getYear()<0||alarm.getYear()>9999)throw new Changed("提醒时间超出支持范围");
        return alarm+row[9].substring(10);
    }
}
