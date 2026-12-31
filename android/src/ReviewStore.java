package me.echodot.presence;

import android.database.Cursor;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Private collections live outside entries. No ED1, generic export, Studio or model reads. */
final class ReviewStore {
    static final int PAGE=30;
    static final String[] INTERVAL={"日","周","月","年"};
    static final String[] FEELING={"","很难受","不太好","一般","还不错","很好"};
    static final String[] FILTERS={"随记与日记","待办","目标与里程碑","日程","习惯","心情"};
    static final String[] KINDS={"012","3","45","6","7","8"};
    static final String ORIGINAL="00000000000000000000000000000000";
    static final DateTimeFormatter SHORT=DateTimeFormatter.ofPattern("M月d日",Locale.CHINA);
    static final DateTimeFormatter LONG=DateTimeFormatter.ofPattern("yyyy年M月d日",Locale.CHINA);
    static final LocalDate MIN=LocalDate.of(1,1,1);
    static LocalDate parse(String value){
        try{LocalDate d=LocalDate.parse(value);return d.isBefore(MIN)?MIN:d;}
        catch(Exception e){return LocalDate.now();}
    }
    static LocalDate cap(LocalDate d){
        return d.isBefore(MIN)?MIN:d.isAfter(LocalDate.now())?LocalDate.now():d;
    }
    static String limited(String value,int chars){
        String line=value.trim().replaceAll("\\s+"," ");
        return line.length()<=chars?line:line.substring(0,line.offsetByCodePoints(0,Math.min(chars,line.codePointCount(0,line.length()))))+"…";
    }
    static List<String[]> rows(LifeStore db,String key,String... args){
        List<String[]> out=new ArrayList<>();
        try(Cursor c=db.read(key,args)){while(c.moveToNext())out.add(LifeStore.fields(c));}
        return out;
    }
    static void verify(String[] displayed,String[] stored){
        if(!Arrays.equals(displayed,stored))throw new RecordFiles.Changed();
    }
    static final class Period {
        final LocalDate start,end;
        final String grain,label;
        Period(int key,LocalDate date){
            grain=String.valueOf(key);
            switch(key){
                case 0:start=end=date;label=start.format(LONG);break;
                case 1:start=date.minusDays(date.getDayOfWeek().getValue()-1);end=start.plusDays(6);
                    label=start.format(LONG)+" – "+end.format(start.getYear()==end.getYear()?SHORT:LONG);break;
                case 2:start=date.withDayOfMonth(1);end=date.withDayOfMonth(date.lengthOfMonth());
                    label=date.getYear()+"年"+date.getMonthValue()+"月";break;
                case 3:start=date.withDayOfYear(1);end=date.withDayOfYear(date.lengthOfYear());
                    label=date.getYear()+"年";break;
                default:throw new IllegalArgumentException();
            }
        }
        String[] read(LifeStore db){return db.record("mobileReview",grain,start.toString());}
        void write(LifeStore db,String[] old,String body,boolean complete){
            db.atomic(()->{
                verify(old,read(db));
                if(body==null)db.execute("mobileReviewDelete",grain,start.toString());
                else{
                    if(body.trim().isEmpty()||body.length()>8192||body.indexOf(0)>=0)throw new IllegalArgumentException();
                    db.execute("mobileReviewSave",grain,start.toString(),body,complete?"1":"0");
                }
                db.execute("mobileTouch");
            });
        }
    }
    static final class Journal {
        final Period span;
        final List<String[]> days;
        final String[] review;
        Journal(LifeStore db,Period span,int selected,int offset){
            this.span=span;
            StringBuilder kinds=new StringBuilder();
            for(int i=0;i<KINDS.length;i++)if((selected&(1<<i))!=0)kinds.append(KINDS[i]);
            days=rows(db,"mobileReviewDays",span.start.toString(),span.end.toString(),kinds.toString(),""+offset);
            review=span.read(db);
        }
    }
    static String reasons(String input){
        Set<String> unique=new LinkedHashSet<>();
        for(String token:input.trim().split("[\\s,，、；;]+")){
            if(token.isEmpty())continue;
            if(token.length()>20||token.indexOf(0)>=0)throw new IllegalArgumentException("每个原因最多 20 个字符");
            unique.add(token);
        }
        if(unique.size()>8)throw new IllegalArgumentException("最多填写 8 个原因");
        return String.join(" ",unique);
    }
    // Adapted from Pixy's getTagsDistributionData and daily mood grouping.
    // Copyright (c) 2022 mrzmyr, MIT. See licenses/pixy.txt.
    static final class Trend {
        final LocalDate start;
        final int[] scores;
        final List<Map.Entry<String,Integer>> common;
        int count,sum,low,high;
        Trend(List<String[]> days,LocalDate end,int duration){
            start=end.minusDays(duration-1);scores=new int[duration];
            Map<String,Integer> tags=new LinkedHashMap<>();
            for(String[] day:days){
                LocalDate d=parse(day[0]);
                if(d.isBefore(start)||d.isAfter(end))continue;
                int score=Integer.parseInt(day[1]);
                scores[(int)(d.toEpochDay()-start.toEpochDay())]=score;
                count++;sum+=score;
                if(score<3)low++;
                if(score>3)high++;
                for(String tag:day[2].split(" "))if(!tag.isEmpty())tags.put(tag,tags.getOrDefault(tag,0)+1);
            }
            common=new ArrayList<>(tags.entrySet());
            common.sort((x,y)->Integer.compare(y.getValue(),x.getValue()));
        }
        String summary(){
            return count==0?"这段时间没有打分":count+" 天有记录，平均 "+String.format(Locale.CHINA,"%.1f",sum/(double)count)+" 分";
        }
        String top(){
            List<String> list=new ArrayList<>();
            for(int i=0;i<Math.min(common.size(),3);i++){
                Map.Entry<String,Integer> tag=common.get(i);
                list.add(tag.getKey()+" "+tag.getValue()+" 天");
            }
            return String.join("  ·  ",list);
        }
    }
    static final class Mood {
        final String[] saved,letter;
        final List<String[]> diaries;
        final Map<String,String> scores=new HashMap<>();
        final Trend trend;
        final LocalDate date;
        Mood(LifeStore db,LocalDate day,int duration,int offset){
            date=day;
            saved=db.record("mobileMood",day.toString());
            letter=saved==null||saved[3].isEmpty()?null:db.one(saved[3]);
            diaries=rows(db,"mobileMoodLetters",day.toString(),""+offset);
            LocalDate from=day.withDayOfMonth(1),since=day.minusDays(duration-1);
            List<String[]> days=rows(db,"mobileMoodDays",cap(from.isBefore(since)?from:since).toString(),day.withDayOfMonth(day.lengthOfMonth()).toString());
            for(String[] d:days)scores.put(d[0],d[1]);
            trend=new Trend(days,day,duration);
        }
        String id(){return saved==null?"":saved[3];}
        boolean available(){return letter!=null&&"1".equals(letter[1])&&date.toString().equals(letter[4]);}
        void save(LifeStore db,int score,String tags,String note,String entry){
            db.atomic(()->{
                String day=date.toString();verify(saved,db.record("mobileMood",day));
                if(score==0)db.execute("mobileMoodDelete",day);
                else{
                    if(!entry.isEmpty()&&(!entry.equals(id())||available())){
                        String[] next=db.one(entry);
                        if(next==null||!"1".equals(next[1])||!day.equals(next[4]))throw new RecordFiles.Changed();
                    }
                    if(note.length()>512||note.indexOf(0)>=0)throw new IllegalArgumentException();
                    db.execute("mobileMoodSave",day,""+score,reasons(tags),note,entry);
                }
                db.execute("mobileTouch");
            });
        }
    }
    static void saveMoment(LifeStore db,String id,String when,boolean hidden){
        if(when.isEmpty()&&!hidden)db.execute("mobileMomentClear",id);
        else db.execute("mobileMomentSave",id,when,hidden?"1":"0");
    }
    static boolean complete(String[] goal){return goal!=null&&!"0".equals(goal[0])&&goal[0].equals(goal[1]);}
    // Only explicit local task completions can create a first completion date.
    // Keep that historical date when another task is added; batch undo removes newly created dates.
    static String taskFinished(LifeStore db,String task){
        String[] parent=db.record("mobileReviewGoalOf",task);
        if(parent==null||!complete(db.record("mobileReviewGoal",parent[0])))return null;
        String[] item=db.record("mobileMoment",parent[0]);
        if(item!=null&&!item[0].isEmpty())return null;
        saveMoment(db,parent[0],LocalDate.now().toString(),item!=null&&"1".equals(item[1]));
        return parent[0];
    }
    static void undoFinished(LifeStore db,String goal){
        String[] item=db.record("mobileMoment",goal);
        if(item==null)throw new RecordFiles.Changed();
        saveMoment(db,goal,"","1".equals(item[1]));
    }
}
