package me.echodot.presence;

import java.time.*;
import java.util.*;
import static me.echodot.presence.ReviewStore.*;

/** Habit entries and positive ticks retain the existing shared format.
 * Rules, pauses and skips stay local and do not change historical check-ins. */
final class HabitSchedule {
    static final int DUE=0,DONE=1,SKIPPED=2,FREE=3,PAUSED=4,OUTSIDE=5;
    static final String[] LABEL={"未记录","已完成","已跳过","休息日","已暂停","不在范围"};
    static final String WEEK="一二三四五六日";
    static final class Rule {
        final LocalDate anchor;
        final int mask,interval,pause;
        Rule(LocalDate anchor,int mask,int interval,int pause){
            this.anchor=anchor;this.mask=mask;this.interval=interval;this.pause=pause;
        }
        boolean planned(LocalDate d){
            return pause==0&&(mask&(1<<(d.getDayOfWeek().getValue()-1)))!=0&&
                (d.toEpochDay()-anchor.toEpochDay())%interval==0;
        }
        Rule pause(int value){return new Rule(anchor,mask,interval,value);}
        String label(){
            if(interval>1)return "每 "+interval+" 天";
            if(mask==127)return "每天";
            if(mask==31)return "周一至周五";
            if(mask==96)return "周末";
            List<String> days=new ArrayList<>();
            for(int i=0;i<7;i++)if((mask&(1<<i))!=0)days.add("周"+WEEK.charAt(i));
            return String.join("、",days);
        }
        void write(LifeStore db,String id,LocalDate day){
            db.execute("mobileHabitRuleSave",id,day.toString(),""+mask,""+interval,anchor.toString(),""+pause);
        }
    }
    static final class Habit {
        final String id,name;
        final LocalDate start;
        final boolean archived;
        final TreeMap<LocalDate,Rule> rules=new TreeMap<>();
        final Set<LocalDate> done=new HashSet<>(),skips=new HashSet<>();
        Habit(String[] row){
            id=row[0];name=row[1];start=parse(row[2]);archived="1".equals(row[3]);
            rules.put(start,new Rule(start,127,1,0));
        }
        Rule rule(LocalDate date){
            Map.Entry<LocalDate,Rule> e=rules.floorEntry(date);
            return e==null?rules.firstEntry().getValue():e.getValue();
        }
        int state(LocalDate date){
            if(date.isAfter(LocalDate.now())||date.isBefore(start))return OUTSIDE;
            if(done.contains(date))return DONE;
            if(skips.contains(date))return SKIPPED;
            Rule plan=rule(date);
            return plan.pause!=0?PAUSED:plan.planned(date)?DUE:FREE;
        }
    }
    final String revision;
    final LocalDate today=LocalDate.now();
    final Map<String,Habit> items=new LinkedHashMap<>();
    HabitSchedule(LifeStore db,LocalDate from,LocalDate to){
        revision=db.revision();
        for(String[] row:rows(db,"mobileHabits")){
            Habit h=new Habit(row);items.put(h.id,h);
        }
        for(String[] row:rows(db,"mobileHabitRules")){
            Habit habit=items.get(row[0]);if(habit==null)continue;
            habit.rules.put(parse(row[1]),new Rule(parse(row[4]),Integer.parseInt(row[2]),Integer.parseInt(row[3]),Integer.parseInt(row[5])));
        }
        for(String[] row:rows(db,"mobileHabitTicks",from.toString(),to.toString())){
            Habit h=items.get(row[0]);if(h!=null)h.done.add(parse(row[1]));
        }
        for(String[] row:rows(db,"mobileHabitSkips",from.toString(),to.toString())){
            Habit h=items.get(row[0]);if(h!=null)h.skips.add(parse(row[1]));
        }
        check(db);
    }
    private void check(LifeStore db){
        if(!revision.equals(db.revision())||!today.equals(LocalDate.now()))throw new RecordFiles.Changed();
    }
    void mark(LifeStore db,Habit habit,LocalDate date,int next){
        db.atomic(()->{
            check(db);
            int old=habit.state(date);
            if(habit.archived||old>SKIPPED||next<DUE||next>SKIPPED||date.isAfter(today))throw new RecordFiles.Changed();
            String id=habit.id,day=date.toString();
            if(old==next)return;
            db.execute("mobileHabitClear",id,day);
            if(old==DONE)db.execute("studioUncheck",id,day);
            if(next==DONE){
                String tick=LifeStore.fresh(2,day,"")[0];
                db.execute("studioCheck",tick,id,day);
                String[] row=db.one(tick);
                if(row==null)throw new RecordFiles.Changed();
                db.protect(row,id,db.flags(id));
            }else if(next==SKIPPED)db.execute("mobileHabitSkip",id,day);
            db.execute("mobileTouch");
        });
    }
    static String create(LifeStore db,String name,LocalDate start,Rule rule,int privacy){
        if(name.trim().isEmpty()||name.length()>48||start.isAfter(LocalDate.now()))throw new IllegalArgumentException();
        String[] habit=LifeStore.fresh(2,start.toString(),"");habit[2]=name.trim();habit[3]="#ED10:habit";
        db.atomic(()->{
            db.protect(habit,"",privacy);
            db.insertOnly(habit);
            rule.write(db,habit[0],start);
        });
        return habit[0];
    }
    void edit(LifeStore db,Habit item,String name,Rule rule){
        db.atomic(()->{
            check(db);
            String[] row=db.one(item.id);
            if(row==null||!row[3].equals(item.archived?"#ED10:archive":"#ED10:habit"))throw new RecordFiles.Changed();
            if(!name.equals(row[2])){
                row[2]=name;
                db.save(row);
            }
            if((rule.pause==2)!=item.archived)db.execute(item.archived?"studioRestore":"studioArchive",item.id);
            rule.write(db,item.id,today);
            db.execute("mobileTouch");
        });
    }
    // Port of fillHoles + groupByWeeks, react-activity-calendar. Weeks start Monday.
    // Copyright (c) 2021 Jonathan Gruber (MIT). See licenses/react-activity-calendar.txt.
    static List<LocalDate[]> weeks(LocalDate from,LocalDate to){
        LocalDate monday=from.minusDays(from.getDayOfWeek().getValue()-1);
        int padding=(int)(from.toEpochDay()-monday.toEpochDay());
        int days=(int)(to.toEpochDay()-from.toEpochDay())+1;
        int count=(padding+days+6)/7;
        List<LocalDate[]> result=new ArrayList<>();
        for(int i=0;i<count;i++)result.add(new LocalDate[7]);
        for(int d=0;d<days;d++)result.get((d+padding)/7)[(d+padding)%7]=from.plusDays(d);
        return result;
    }
}
