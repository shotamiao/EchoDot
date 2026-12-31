package me.echodot.presence;

import java.time.*;
import org.json.*;
import static me.echodot.presence.LifeReminder.FORMAT;
import static me.echodot.presence.PrivateActivity.*;
import static me.echodot.presence.ReviewStore.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Bridge between the private companion and the local reminder queue. */
final class CareRequests {
    private final JournalActivity host;
    private final LifeStore db;
    private final ChatVault vault;
    private final LocalDateTime now=LocalDateTime.now().withSecond(0).withNano(0);
    CareRequests(JournalActivity host,LifeStore db,ChatVault vault){this.host=host;this.db=db;this.vault=vault;}
    private static void require(boolean condition){if(!condition)throw new LifeAssistant.Changed();}
    private static void row(StringBuilder result,String... fields){
        result.append('\n');
        for(int i=0;i<fields.length;i++){
            if(i>0)result.append('|');
            result.append(LifeWire.hex(fields[i].getBytes(UTF_8)));
        }
    }
    private static boolean id(String value){return value.matches("[0-9a-f]{32}");}
    private static JSONObject find(JSONArray values,String key)throws JSONException{
        for(int i=0;i<values.length();i++){
            JSONObject item=values.getJSONObject(i);
            if(key.equals(item.getString("id")))return item;
        }
        return null;
    }
    private JSONObject root()throws JSONException{
        String raw=vault.visible("root",false);
        require(raw!=null);
        if(!raw.isEmpty())return new JSONObject(raw);
        JSONObject role=new JSONObject().put("id",ORIGINAL).put("life",true).put("sessions",new JSONArray());
        return new JSONObject().put("active",ORIGINAL).put("roles",new JSONArray().put(role));
    }
    private boolean validTurn(JSONObject role,String session,String turn)throws JSONException{
        if(session.isEmpty())return turn.isEmpty();
        JSONObject topic=find(role.getJSONArray("sessions"),session);
        if(topic==null)return false;
        if(turn.isEmpty())return true;
        JSONArray ids=topic.getJSONArray("ids");
        for(int i=0;i<ids.length();i++)if(turn.equals(ids.getString(i)))return true;
        return false;
    }
    void reconcile()throws JSONException{
        // Called after local role/session edits. Never read the vault from a background alarm.
        if(!host.allowed(CHAT))return;
        JSONObject root=root();
        JSONArray roles=root.getJSONArray("roles");
        for(String[] config:rows(db,"mobileCareRoles")){
            String rid=config[0];JSONObject role=find(roles,rid);
            if(role==null||role.optBoolean("archived")){
                db.atomic(()->{db.execute("mobileCareDisable",rid);db.execute("mobileCareReset",rid);});
                continue;
            }
            if(!role.optBoolean("life"))db.execute("mobileCareUnlink",rid);
            for(String[] f:rows(db,"mobileCareDue",rid))if(!validTurn(role,f[2],f[3]))db.execute("mobileCareRemove",f[0],rid);
        }
        LifeReminder.schedule(host,db);
    }
    private String[] config(String rid){
        String[] cfg=db.record("mobileCareConfig",rid);
        return cfg==null?CareClock.DEFAULT.clone():cfg;
    }
    private static boolean time(String s){return s.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]");}
    private void save(String[] a){
        require(a.length==8&&a[1].matches("[012]")&&a[2].matches("30|60|120|240|480")&&a[3].matches("[1-5]"));
        require((a[4].isEmpty()&&a[5].isEmpty())||(time(a[4])&&time(a[5])&&!a[4].equals(a[5])));
        require(a[6].isEmpty()||LocalDateTime.parse(a[6],FORMAT).format(FORMAT).equals(a[6]));
        require(time(a[7]));
        String[] old=config(a[0]);
        String today=now.toLocalDate().toString();
        // Enabling a greeting after its time must not create a catch-up notification.
        String seen=old[9];
        if("2".equals(a[1])&&(!"2".equals(old[0])||!old[6].equals(a[7]))&&!LocalTime.parse(a[7]).isAfter(now.toLocalTime()))seen=today;
        db.execute("mobileCareSave",a[0],a[1],a[2],a[3],a[4],a[5],a[6],a[7],old[7],old[8],seen);
        if("0".equals(a[1]))db.execute("mobileCareReset",a[0]);
        else if(!"2".equals(a[1]))db.execute("mobileCareDailyDrop",a[0]);
    }
    private void watch(String[] a,JSONObject role)throws JSONException{
        require(a.length==5);
        String rid=a[0],session=a[1],turn=a[2],event=a[3],stamp=a[4];
        if(!event.isEmpty()){
            require(host.allowed(NOTES|CHAT)&&role.optBoolean("life")&&id(event)&&session.isEmpty()&&turn.isEmpty());
        }else{
            require(id(session)&&id(turn)&&validTurn(role,session,turn));
            if(!session.equals(role.optString("current"))){
                String[] previous=db.record("mobileCareOne",rid,turn,"");
                require(previous!=null&&session.equals(db.record("mobileCareFind",previous[0])[2]));
            }
            JSONObject source=new JSONObject(vault.read("t:"+rid+":"+session+":"+turn));
            require("talk".equals(source.getString("kind"))&&turn.equals(source.getString("id")));
        }
        LocalDateTime due=LocalDateTime.parse(stamp,FORMAT);
        require(due.isAfter(now)&&due.format(FORMAT).equals(stamp));
        db.atomic(()->{
            require(!"0".equals(config(rid)[0]));
            if(!event.isEmpty()){
                String[] candidate=db.record("mobileCareEvent",event);
                require(host.allowed(CHAT|NOTES)&&candidate!=null&&stamp.equals(candidate[0]));
            }
            String[] old=db.record("mobileCareOne",rid,turn,event);
            if(old!=null)db.execute("mobileCareRemove",old[0],rid);
            require(rows(db,"mobileCareDue",rid).size()<100);
            db.execute("mobileCarePut",CareClock.PREFIX+RecordFiles.uid(),rid,session,turn,event,stamp);
        });
    }
    void dispatch(String op,String[] a,StringBuilder out)throws Exception{
        require(host.allowed(CHAT)&&a.length>=1);
        String rid=a[0];
        JSONObject root=root();
        if(op.equals("careOpen")){
            LifeReminder.schedule(host,db);
            String[] item=db.record("mobileCareFind",a[0]);
            require(item!=null&&"1".equals(item[6]));
            JSONObject role=find(root.getJSONArray("roles"),item[1]);
            require(role!=null&&!role.optBoolean("archived")&&(item[4].isEmpty()||role.optBoolean("life"))&&validTurn(role,item[2],item[3]));
            row(out,item);return;
        }
        require(id(rid)&&rid.equals(root.getString("active")));
        JSONObject role=find(root.getJSONArray("roles"),rid);
        require(role!=null&&!role.optBoolean("archived"));
        switch(op){
            case "careRead":
                LifeReminder.schedule(host,db);
                row(out,config(rid));row(out,db.record("state")[2]);
                for(String[] item:rows(db,"mobileCareDue",rid))row(out,item);
                return;
            case "careSource":
                require(a.length==3&&id(a[2])&&host.allowed(NOTES|CHAT)&&role.optBoolean("life"));
                String[] source=db.record("mobileCareSource",a[1],rid,a[2]);
                if(source!=null&&host.allowed(NOTES|CHAT))row(out,source);
                return;
            case "careEvents":
                require(a.length==2&&a[1].matches("[0-9]{1,7}")&&host.allowed(NOTES|CHAT)&&role.optBoolean("life"));
                JournalActivity.rows(db,"mobileCareEvents",new String[]{now.format(FORMAT),a[1]},out);return;
            case "careLive":
                require(a.length==3&&id(a[1]));
                if(CareClock.quiet()||"0".equals(config(rid)[0]))return;
                LifeReminder.schedule(host,db);
                String[] current=db.record("mobileCareVisible",rid,a[1],a[2]);
                if(current!=null&&(current[3].isEmpty()||role.optBoolean("life"))&&validTurn(role,current[1],current[2]))row(out,current);
                return;
            case "careSave":db.atomic(()->save(a));break;
            case "careWatch":watch(a,role);break;
            case "careRemove":
                require(a.length==2);
                db.execute("mobileCareRemove",a[1],rid);break;
            case "careAnswer":
                require(a.length==3&&id(a[1]));
                db.execute("mobileCareClearShown",rid,a[1],a[2]);break;
            case "careStop":
                require(a.length==3&&id(a[1]));
                db.atomic(()->{
                    if(a[2].isEmpty()){
                        db.execute("mobileCareDailyOff",rid);db.execute("mobileCareDailyDrop",rid);
                    }else{
                        String[] f=db.record("mobileCareFind",a[2]);
                        require(f!=null&&f[1].equals(rid)&&(f[2].isEmpty()||f[2].equals(a[1])));
                        if(f[2].isEmpty()&&f[4].isEmpty())db.execute("mobileCareDailyOff",rid);
                        db.execute("mobileCareRemove",f[0],rid);
                    }
                });break;
            default:throw new IllegalArgumentException();
        }
        LifeReminder.schedule(host,db);
    }
}
