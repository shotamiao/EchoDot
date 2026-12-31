package me.echodot.presence;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Equivalent to windows/dashboard.h dashBatch, with the reviewed values in ChatVault. */
final class LifeAssistant {
    static final class Changed extends IllegalStateException {}

    static void dispatch(LifeStore db,ChatVault chats,String op,String[] args,StringBuilder out,String focused)throws Exception{
        if(args.length==0||args.length>18)throw new IllegalArgumentException();
        for(String id:args)if(!id.matches("[0-9a-f]{32}"))throw new IllegalArgumentException();
        db.execute("lifeReceipts");
        if(op.equals("lifeStates")){
            for(String id:args){
                String[] status=db.record("lifeStatus",id);
                if(status!=null)out.append('\n').append(LifeWire.hex(id.getBytes(UTF_8)))
                    .append('|').append(LifeWire.hex(status[0].getBytes(UTF_8)));
            }
            return;
        }
        if(args.length!=3)throw new IllegalArgumentException();
        // Only role, session and turn IDs cross the action bridge. Resolve them under
        // the vault lock so that deletion or a role change cannot race the transaction.
        synchronized(chats){
            String ticket=args[2];
            String[][] rows=reviewed(chats,args[0],args[1],ticket);
            JSONObject turn=new JSONObject(chats.read("t:"+args[0]+":"+args[1]+":"+ticket));
            JSONArray sources=turn.optJSONArray("sources");
            StringBuilder ids=new StringBuilder();
            for(String[] row:rows)ids.append(row[0]);
            db.atomic(()->{
                String[] status=db.record("lifeStatus",ticket);
                if(op.equals("lifeAdd")){
                    if(status!=null)throw new Changed();
                    db.execute("lifeClaim",ticket,ids.toString());
                    for(String[] row:rows){
                        if(sources!=null)for(int i=0;i<sources.length();i++)db.link(row[0],sources.optString(i));
                        db.execute("lifeInsert",row);
                    }
                }else{
                    if(!op.equals("lifeUndo")||status==null||!status[0].equals("saved")||
                       !status[1].equals(ids.toString()))throw new Changed();
                    db.execute("androidDetails");
                    for(String[] row:rows){
                        String[] expected=Arrays.copyOf(row,10);
                        expected[7]="";expected[8]="0";expected[9]="";
                        if(row[0].equals(focused)||!Arrays.equals(expected,db.one(row[0]))||db.flags(row[0])!=0||db.hasFiles(row[0])||db.hasNoteInfo(row[0])||TaskPlan.annotated(db,row[0])||db.record("androidAnnotated",row[0])!=null)throw new Changed();
                    }
                    for(String[] row:rows)db.execute("delete",row[0]);
                    db.execute("lifeRevoke",ticket);
                }
            });
        }
    }

    private static String[][] reviewed(ChatVault chats,String role,String thread,String ticket)throws Exception{
        JSONObject book=new JSONObject(chats.read("root"));
        if(!role.equals(book.getString("active")))throw new Changed();
        JSONArray roles=book.getJSONArray("roles");
        boolean allowed=false;
        for(int i=0;i<roles.length();i++){
            JSONObject r=roles.getJSONObject(i);
            if(role.equals(r.getString("id"))&&thread.equals(r.getString("current"))&&r.optBoolean("life")){
                allowed=true;break;
            }
        }
        if(!allowed)throw new Changed();
        JSONObject turn=new JSONObject(chats.read("t:"+role+":"+thread+":"+ticket));
        if(!ticket.equals(turn.getString("id"))||!"life".equals(turn.getString("kind"))||!turn.optBoolean("reviewed"))
            throw new Changed();
        JSONArray items=turn.getJSONArray("lifeRows");
        if(items.length()<1||items.length()>8)throw new IllegalArgumentException();
        String[][] rows=new String[items.length()][7];
        for(int i=0;i<rows.length;i++){
            JSONArray item=items.getJSONArray(i);
            if(item.length()!=7)throw new IllegalArgumentException();
            String[] r=rows[i];
            for(int j=0;j<7;j++){
                if(!(item.get(j) instanceof String))throw new IllegalArgumentException();
                r[j]=item.getString(j);
                if(r[j].indexOf(0)>=0||!UTF_8.newEncoder().canEncode(r[j]))throw new IllegalArgumentException();
            }
            if(!r[0].matches("[0-9a-f]{32}")||!r[1].matches("[036]")||r[2].trim().isEmpty()||
               r[2].length()>96||r[3].length()>1500)throw new IllegalArgumentException();
            if(!r[4].isEmpty())LocalDate.parse(r[4]);
            if(r[1].equals("6")&&(r[4].isEmpty()||r[5].isEmpty()||r[6].isEmpty()))throw new IllegalArgumentException();
            if(!r[5].isEmpty()){
                if(r[4].isEmpty())throw new IllegalArgumentException();
                LocalTime.parse(r[5]);
            }
            if(!r[6].isEmpty()&&(r[5].isEmpty()||!LocalTime.parse(r[6]).isAfter(LocalTime.parse(r[5]))))
                throw new IllegalArgumentException();
        }
        return rows;
    }
}
