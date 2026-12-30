package me.echodot.presence;

import android.database.Cursor;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Calendar math independent of the view. Dates and clock times use the local life database format. */
final class AgendaMath {
    // Adapted from Calendar's MonthData.kt (MIT), Copyright (c) 2019 Kizito Nwose.
    // See licenses/kizitonwose-calendar.txt. Weeks start Monday throughout EchoDot.
    static List<LocalDate> grid(YearMonth month,boolean sixWeeks){
        LocalDate start=month.atDay(1);
        int leading=start.getDayOfWeek().getValue()-1,days=leading+month.lengthOfMonth();
        int trailing=(7-days%7)%7;
        if(sixWeeks)trailing+=(6-(days+trailing)/7)*7;
        List<LocalDate> dates=new ArrayList<>();
        for(int i=-leading;i<month.lengthOfMonth()+trailing;i++)dates.add(start.plusDays(i));
        return dates;
    }
    static int minutes(String time){LocalTime t=LocalTime.parse(time);return t.getHour()*60+t.getMinute();}
    static String hhmm(long minute){
        if(minute<0||minute>=1440)throw new TaskPlan.Changed("时间超出当天范围");
        return String.format(Locale.ROOT,"%02d:%02d",minute/60,minute%60);
    }
    static String length(int minutes){
        if(minutes<60)return minutes+" 分钟";
        return minutes/60+" 小时"+(minutes%60==0?"":" "+minutes%60+" 分钟");
    }
    static final class Slot {
        final int start,end;
        Slot(int start,int end){this.start=start;this.end=end;}
        int duration(){return end-start;}
        String label(){return hhmm(start)+" – "+hhmm(end);}
    }
    static boolean timed(String[] row){
        return (row[1].equals("3")||row[1].equals("6"))&&!row[4].isEmpty()&&!row[5].isEmpty()&&!row[6].isEmpty()
            &&row[6].compareTo(row[5])>0&&row[8].equals("0");
    }
    static boolean overlaps(String[] a,String[] b){
        return timed(a)&&timed(b)&&a[4].equals(b[4])&&a[5].compareTo(b[6])<0&&b[5].compareTo(a[6])<0;
    }
    static boolean timeChanged(String[] before,String[] after){
        return !before[4].equals(after[4])||!before[5].equals(after[5])||!before[6].equals(after[6]);
    }
    static String conflicts(LifeStore db,String[] candidate,Set<String> replacing){
        if(!timed(candidate))return "";
        List<String> lines=new ArrayList<>();int count=0;
        try(Cursor c=db.read("mobileConflicts",candidate[0],candidate[4],candidate[5],candidate[6])){
            while(c.moveToNext()){
                if(replacing.contains(c.getString(0)))continue;
                if(++count<=3)lines.add(c.getString(1)+" – "+c.getString(2)+"  "+c.getString(3));
            }
        }
        if(count==0)return "";
        return "与 "+count+" 项安排重叠\n"+String.join("\n",lines);
    }
    static String shiftedAlarm(String[] before,String[] next){
        if(before[9].isEmpty()||before[4].isEmpty()||next[4].isEmpty())return before[9];
        if(before[5].isEmpty()||next[5].isEmpty())return TaskPlan.moveReminder(before,next[4]);
        long shift=ChronoUnit.MINUTES.between(LocalDateTime.parse(before[4]+"T"+before[5]),LocalDateTime.parse(next[4]+"T"+next[5]));
        LocalDateTime reminder=LocalDateTime.parse(before[9],LifeReminder.FORMAT).plusMinutes(shift);
        if(reminder.getYear()<1||reminder.getYear()>9999)throw new TaskPlan.Changed("移动后提醒超出日期范围");
        return reminder.format(LifeReminder.FORMAT);
    }
    static Day current(android.content.Context context,LifeStore db,LocalDate day){
        android.content.SharedPreferences p=context.getSharedPreferences("calendar_window",0);
        return new Day(db,day,p.getInt("from",540),p.getInt("to",1260),LocalDateTime.now());
    }
    static Slot recheck(android.content.Context context,LifeStore db,LocalDate date,Slot old){
        if(date.isBefore(LocalDate.now()))return null;
        for(Slot fresh:current(context,db,date).gaps){
            int start=Math.max(old.start,fresh.start),end=Math.min(old.end,fresh.end);
            if(start<end)return new Slot(start,end);
        }
        return null;
    }
    static final class Day {
        final List<String[]> rows=new ArrayList<>();
        final List<Slot> gaps=new ArrayList<>();
        final Set<String> conflicts=new HashSet<>();
        final int begin,until;
        int free,needed,unestimated;
        Day(LifeStore db,LocalDate date,int start,int end,LocalDateTime now){
            int first=start;
            if(date.equals(now.toLocalDate()))first=Math.max(first,now.getHour()*60+now.getMinute()+(now.getSecond()>0?1:0));
            begin=Math.min(first,end);until=end;
            List<UsageSpan> busy=new ArrayList<>();
            List<int[]> workload=new ArrayList<>();
            boolean[] assignedMinute=new boolean[1440];
            String day=date.toString();String[] furthest=null;
            try(Cursor cursor=db.read("mobileDayEntries",day)){
                while(cursor.moveToNext()){
                    String[] r=LifeStore.fields(cursor);rows.add(r);
                    if(!day.equals(r[4])||!"0".equals(r[8]))continue;
                    int assigned=0,availableFrom=0,availableTo=0;
                    if(timed(r)){
                        if(furthest!=null&&overlaps(r,furthest)){
                            conflicts.add(furthest[0]);conflicts.add(r[0]);
                        }
                        if(furthest==null||r[6].compareTo(furthest[6])>0)furthest=r;
                        int from=Math.max(begin,minutes(r[5])),to=Math.min(end,minutes(r[6]));
                        if(to>from){
                            busy.add(new UsageSpan(from,to));assigned=to-from;availableFrom=from;availableTo=to;
                            if(r[1].equals("6"))Arrays.fill(assignedMinute,from,to,true);
                        }
                    }
                    if(!"3".equals(r[1])||"1".equals(r[11])||!"0".equals(r[15]))continue;
                    int estimate=Integer.parseInt(r[13]);
                    if(estimate==0&&assigned==0){unestimated++;continue;}
                    long left=estimate*60000L-Long.parseLong(r[14]);
                    if(left>0)workload.add(new int[]{availableFrom,availableTo,(int)((left+59999)/60000)});
                }
            }
            // Reserve fixed events first. Credit a minute against at most one outstanding estimate.
            workload.sort(Comparator.comparingInt(t->t[1]));
            for(int[] task:workload){
                int outstanding=task[2];
                for(int minute=task[0];minute<task[1]&&outstanding>0;minute++){
                    if(!assignedMinute[minute]){assignedMinute[minute]=true;outstanding--;}
                }
                needed+=outstanding;
            }
            int cursor=begin;
            // Reuse the same interval union as the local app-usage report, in minutes.
            for(UsageSpan span:UsageSpan.merge(busy)){
                gap(cursor,(int)span.start);cursor=(int)span.end;
            }
            gap(cursor,end);
        }
        private void gap(int from,int to){if(to>from){free+=to-from;gaps.add(new Slot(from,to));}}
    }
}
