package me.echodot.presence;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static me.echodot.presence.ReviewStore.*;

/** Calendar rows are authoritative. The link keeps the ORIGINAL occurrence when a class moves. */
final class CourseStore {
    static final String[] DAYS={"周一","周二","周三","周四","周五","周六","周日"};
    static final int CLASS=0,HOMEWORK=1,EXAM=2;
    static LocalDate monday(LocalDate day){return day.minusDays(day.getDayOfWeek().getValue()-1);}
    static String id(){return LifeStore.fresh(0,"","")[0];}
    static String description(String room,String teacher){
        return room+(room.isEmpty()||teacher.isEmpty()?"":" · ")+teacher;
    }
    static String alarm(LocalDate day,int start,int lead){
        if(lead<0)return "";
        LocalDateTime time=day.atStartOfDay().plusMinutes(start-lead);
        return time.isAfter(LocalDateTime.now())?time.format(LifeReminder.FORMAT):"";
    }
    static final class Term {
        final String[] data;
        final String id,name;
        final LocalDate first,last;
        final int weeks;
        final boolean archived;
        Term(String[] r){
            data=r;id=r[0];name=r[1];first=LocalDate.parse(r[2]);weeks=Integer.parseInt(r[3]);
            last=first.plusWeeks(weeks).minusDays(1);archived="1".equals(r[4]);
        }
        int week(LocalDate d){return 1+(int)Math.floorDiv(ChronoUnit.DAYS.between(first,d),7L);}
        boolean includes(LocalDate day){return !day.isBefore(first)&&!day.isAfter(last);}
        int near(LocalDate day){return Math.max(1,Math.min(weeks,week(day)));}
        LocalDate start(int week){return first.plusWeeks(week-1);}
        String label(){return first.format(LONG)+" – "+last.format(last.getYear()==first.getYear()?SHORT:LONG)+" · "+weeks+" 周";}
        void check(LifeStore db){verify(data,db.record("mobileStudyTerm",id));}
        void archive(LifeStore db){db.atomic(()->{check(db);db.execute("mobileStudyArchive",archived?"0":"1",id);});}
        void remove(LifeStore db){db.atomic(()->{
            check(db);
            if(db.record("mobileStudyLinked",id)!=null)throw new RecordFiles.Changed();
            db.execute("mobileStudyRemoveCourses",id);db.execute("mobileStudyRemoveTerm",id);
        });}
    }
    static final class Course {
        final String[] data;
        final String id,name,room,teacher;
        Course(String[] r){data=r;id=r[0];name=r[2];room=r[3];teacher=r[4];}
        String detail(){return description(room,teacher);}
        void check(LifeStore db){verify(data,db.record("mobileStudyCourse",id));}
    }
    static final class Lesson {
        final String[] row,link;
        final Course course;
        final LocalDate day;
        final String due;
        final int style;
        Lesson(String[] full,Course course){
            this.course=course;row=Arrays.copyOf(full,10);link=Arrays.copyOfRange(full,10,16);
            style=Integer.parseInt(link[1]);due=full[16];
            String date=style==HOMEWORK&&!due.isEmpty()?due:row[4];
            day=date.isEmpty()?null:LocalDate.parse(date);
        }
        boolean moved(){return !row[4].equals(link[3])||!row[5].equals(link[4])||!row[6].equals(link[5]);}
        String time(){return row[5]+" – "+row[6];}
        String original(){return link[3]+"  "+link[4]+" – "+link[5];}
        void check(LifeStore db){
            course.check(db);verify(row,db.one(row[0]));verify(link,db.record("mobileStudySlot",row[0]));
            if(style==HOMEWORK&&!due.equals(deadline(db,row[0])))throw new RecordFiles.Changed();
        }
    }
    // Adapted from 壮飞's TimetableView, ScheduleSupport.splitSubjectWithDay (MIT,
    // licenses/TimetableView.txt). SQL already orders by actual start time.
    static List<List<Lesson>> split(List<Lesson> lessons,LocalDate first){
        List<List<Lesson>> days=new ArrayList<>(7);
        for(int i=0;i<7;i++)days.add(new ArrayList<>());
        LocalDate end=first.plusDays(7);
        for(Lesson lesson:lessons){
            if(lesson.day!=null&&!lesson.day.isBefore(first)&&lesson.day.isBefore(end))
                days.get(lesson.day.getDayOfWeek().getValue()-1).add(lesson);
        }
        return days;
    }
    static final class Book {
        final List<Term> terms=new ArrayList<>();
        final Map<String,Course> courses=new LinkedHashMap<>();
        final List<Lesson> items=new ArrayList<>();
        final Term term;
        final boolean linked;
        Book(LifeStore db,String selected,LocalDate day){
            Term pick=null;
            for(String[] r:rows(db,"mobileStudyTerms")){
                Term t=new Term(r);terms.add(t);
                if(t.id.equals(selected))pick=t;
                else if(pick==null||(!pick.id.equals(selected)&&!pick.includes(day)&&!t.archived&&t.includes(day)))pick=t;
            }
            term=pick;
            linked=term!=null&&db.record("mobileStudyLinked",term.id)!=null;
            if(term==null)return;
            for(String[] r:rows(db,"mobileStudyCourses",term.id))courses.put(r[0],new Course(r));
            for(String[] r:rows(db,"mobileStudyItems",term.id))items.add(new Lesson(r,courses.get(r[10])));
        }
        List<Lesson> forCourse(Course course){
            List<Lesson> list=new ArrayList<>();
            for(Lesson l:items)if(l.course==course)list.add(l);
            return list;
        }
        Course matching(String name,String room,String teacher){
            for(Course c:courses.values())if(c.name.equals(name)&&c.room.equals(room)&&c.teacher.equals(teacher))return c;
            return null;
        }
    }
    static final class Draft {
        final String[] row;
        final String conflict;
        final boolean duplicate;
        Draft(LifeStore db,Course c,String[] row,int style){
            this.row=row;
            duplicate=style==CLASS&&db.record("mobileStudySame",c.id,row[0],row[4],row[5],row[6])!=null;
            conflict=duplicate?"":AgendaMath.conflicts(db,row,Collections.emptySet());
        }
        void check(LifeStore db,Course c,int style){
            Draft updated=new Draft(db,c,row,style);
            if(updated.duplicate!=duplicate||!updated.conflict.equals(conflict)||
                (!row[9].isEmpty()&&!LocalDateTime.parse(row[9],LifeReminder.FORMAT).isAfter(LocalDateTime.now())))
                throw new RecordFiles.Changed();
        }
    }
    static final class Batch {
        final List<Draft> drafts=new ArrayList<>();
        final Term term;
        final Course course;
        final boolean create;
        int skipped,alarms,overlaps;
        Batch(LifeStore db,Book book,String name,String room,String teacher,Collection<LocalDate> dates,
              int start,int end,int lead){
            term=book.term;
            Course match=book.matching(name,room,teacher);
            create=match==null;
            course=create?new Course(new String[]{id(),term.id,name,room,teacher}):match;
            for(LocalDate day:new TreeSet<>(dates)){
                if(!term.includes(day))throw new RecordFiles.Changed();
                String[] r=LifeStore.fresh(6,day.toString(),"");
                r[2]=name;r[3]=course.detail();r[5]=AgendaMath.hhmm(start);r[6]=AgendaMath.hhmm(end);
                r[9]=alarm(day,start,lead);
                Draft d=new Draft(db,course,r,CLASS);drafts.add(d);
                if(d.duplicate){skipped++;continue;}
                if(!r[9].isEmpty())alarms++;
                if(!d.conflict.isEmpty())overlaps++;
            }
        }
        int count(){return drafts.size()-skipped;}
        void save(LifeStore db){
            db.atomic(()->{
                term.check(db);
                if(term.archived||count()==0)throw new RecordFiles.Changed();
                if(create){
                    if(db.record("mobileStudyMatch",term.id,course.name,course.room,course.teacher)!=null)
                        throw new RecordFiles.Changed();
                    db.execute("mobileStudyNewCourse",course.data);
                }else course.check(db);
                for(Draft d:drafts){
                    d.check(db,course,CLASS);
                    if(!d.duplicate)insert(db,term,course,d.row,CLASS);
                }
            });
        }
    }
    static String deadline(LifeStore db,String id){
        String[] detail=db.record("androidDetail",id);return detail==null?"":detail[2];
    }
    static void link(LifeStore db,Term term,Course course,String[] r,int style){
        String week=r[4].isEmpty()?"0":""+term.week(LocalDate.parse(r[4]));
        db.execute("mobileStudyLink",r[0],course.id,""+style,week,r[4],r[5],r[6]);
    }
    static void insert(LifeStore db,Term term,Course course,String[] r,int style){
        db.protect(r,"",3);db.insertOnly(r);
        if(style==HOMEWORK)db.execute("androidDetailSave",r[0],"","0",r[4],"0","");
        link(db,term,course,r,style);
    }
    static Draft move(LifeStore db,Lesson old,LocalDate day,int start,int end){
        String[] r=old.row.clone();r[4]=day.toString();r[5]=AgendaMath.hhmm(start);r[6]=AgendaMath.hhmm(end);
        r[9]=AgendaMath.shiftedAlarm(old.row,r);
        if(!r[9].isEmpty()&&!LocalDateTime.parse(r[9],LifeReminder.FORMAT).isAfter(LocalDateTime.now()))r[9]="";
        return new Draft(db,old.course,r,old.style);
    }
    static void update(LifeStore db,Term term,Lesson old,Draft next){
        db.atomic(()->{
            term.check(db);old.check(db);
            if(term.archived||old.style!=CLASS)throw new RecordFiles.Changed();
            if(next==null)db.execute("delete",old.row[0]);
            else{
                if(next.duplicate||!old.row[0].equals(next.row[0]))throw new RecordFiles.Changed();
                next.check(db,old.course,old.style);db.save(next.row);
            }
        });
    }
}
