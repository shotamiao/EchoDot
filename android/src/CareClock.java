package me.echodot.presence;

import android.app.NotificationManager;
import android.content.Context;
import java.time.*;
import java.util.*;
import static me.echodot.presence.LifeReminder.FORMAT;

/** Local opt-in care scheduler adapted from fluent/chat_care.py.
 * This path knows IDs and times, never chat text, role names or model credentials. */
final class CareClock {
    static final String PREFIX="checkin:";
    static final String[] DEFAULT={"0","120","2","22:00","08:00","","19:00","","0",""};
    // The quiet timer belongs to the current screens. Keep only time ranges,
    // with no activity references, while an inexact alarm could still arrive.
    private static final Map<JournalActivity,long[]> quiet=new WeakHashMap<>();
    private static final List<long[]> recent=new ArrayList<>();
    private static void prune(long now){
        recent.removeIf(span->span[1]<now-31*60000L);
    }
    static synchronized boolean quiet(JournalActivity owner,long until){
        long now=System.currentTimeMillis();
        prune(now);
        long[] previous=quiet.remove(owner);
        if(previous!=null)previous[1]=Math.min(now,previous[1]);
        if(until>now){
            long[] span={now,until};
            quiet.put(owner,span);recent.add(span);
        }
        return previous!=null||until>now;
    }
    static synchronized boolean quiet(){
        long now=System.currentTimeMillis();
        prune(now);
        for(long[] span:quiet.values())if(span[1]>now)return true;
        return false;
    }
    private static synchronized boolean quietAt(LocalDateTime at){
        long due=at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        for(long[] span:recent)if(due>=span[0]&&due<span[1])return true;
        return false;
    }
    private final Context app;
    private final LifeStore db;
    private final LocalDateTime now;
    private final String today;
    private final boolean active,system;
    private LocalDateTime next;
    private CareClock(Context app,LifeStore db,LocalDateTime now){
        this.app=app;this.db=db;this.now=now;today=now.toLocalDate().toString();
        active="1".equals(db.record("state")[2])&&!PrivateActivity.shielding(app)&&!quiet();
        system=LifeReminder.prefs(app).getBoolean("push",true)&&app.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    static LocalDateTime schedule(Context app,LifeStore db,LocalDateTime now){
        CareClock clock=new CareClock(app,db,now.withSecond(0).withNano(0));
        db.atomic(()->{
            for(String[] r:ReviewStore.rows(db,"mobileCareRoles"))clock.role(r);
            db.execute("mobileCareClearNotices");
        });
        return clock.next;
    }
    private void earlier(LocalDateTime t){
        if(t.isAfter(now)&&(next==null||t.isBefore(next)))next=t;
    }
    private boolean muted(String[] r,LocalDateTime at){
        if(!active||quietAt(at)||LifeReminder.quietUntil(app,at)!=null)return true;
        if(!r[6].isEmpty()&&r[6].compareTo(at.format(FORMAT))>0)return true;
        if(r[4].isEmpty())return false;
        LocalTime start=LocalTime.parse(r[4]),end=LocalTime.parse(r[5]),time=at.toLocalTime();
        return start.isBefore(end)?!time.isBefore(start)&&time.isBefore(end):!time.isBefore(start)||time.isBefore(end);
    }
    private boolean eligible(String[] r,LocalDateTime due){
        if(!due.toLocalDate().equals(now.toLocalDate())||due.plusMinutes(30).isBefore(now)||muted(r,due)||muted(r,now))return false;
        if(!r[8].isEmpty()){
            LocalDateTime last=LocalDateTime.parse(r[8],FORMAT);
            if(last.plusMinutes(Integer.parseInt(r[2])).isAfter(now))return false;
            if(r[8].startsWith(today)&&Integer.parseInt(r[9])>=Integer.parseInt(r[3]))return false;
        }
        return true;
    }
    private void deliver(String[] r,String id,LocalDateTime due){
        String at=now.format(FORMAT);
        int used=r[8].startsWith(today)?Integer.parseInt(r[9])+1:1;
        r[8]=at;r[9]=String.valueOf(used);
        db.execute("mobileCareCount",r[8],r[9],r[0]);
        db.execute("mobileCareShow",id);
        db.execute("mobileExtra",id,due.format(FORMAT),system?"1":"4",today);
        earlier(expiration(due));
    }
    private LocalDateTime expiration(LocalDateTime due){
        LocalDateTime end=due.toLocalDate().plusDays(1).atStartOfDay();
        return due.plusHours(6).isBefore(end)?due.plusHours(6):end;
    }
    // r = role, level, gap, quota, sleep, wake, pause, daily, last, used, seen
    private void role(String[] r){
        for(String[] item:ReviewStore.rows(db,"mobileCareScheduled",r[0])){
            String id=item[0];
            if(!item[4].isEmpty()){
                if(item[7]==null||item[7].isEmpty()){db.execute("mobileCareRemove",id,r[0]);continue;}
                if(!item[7].equals(item[5])){
                    // A moved appointment invalidates its previous check-in, never its own alarm.
                    db.execute("mobileRemove",id);db.execute("mobileCareMove",item[7],id);
                    item[5]=item[7];item[6]="0";
                }
            }
            LocalDateTime due=LocalDateTime.parse(item[5],FORMAT);
            if("1".equals(item[6])){
                if(muted(r,now)||!now.isBefore(expiration(due)))db.execute("mobileCareRemove",id,r[0]);
                else earlier(expiration(due));
            }else if(due.isAfter(now))earlier(due);
            else if(eligible(r,due))deliver(r,id,due);
            else db.execute("mobileCareRemove",id,r[0]);
        }
        if(!"2".equals(r[1]))return;
        LocalDateTime planned=now.toLocalDate().atTime(LocalTime.parse(r[7]));
        if(!planned.isAfter(now)&&!today.equals(r[10])){
            db.execute("mobileCareSeen",today,r[0]);
            if(eligible(r,planned)){
                String id=PREFIX+RecordFiles.uid();
                db.execute("mobileCareDailyDrop",r[0]);
                db.execute("mobileCarePut",id,r[0],"","","",planned.format(FORMAT));
                deliver(r,id,planned);
            }
        }
        earlier(planned.isAfter(now)&&!today.equals(r[10])?planned:planned.plusDays(1));
    }
}
