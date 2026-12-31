package me.echodot.presence;

import org.json.*;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static me.echodot.presence.PrivateActivity.CHAT;

/** Local usage counter. Record daily totals only. No request body, credential, message ID or reply. */
final class ModelUsage {
    static final class Limited extends IllegalStateException {}
    static final class NeedPrice extends IllegalStateException {}
    private final LifeStore db;
    private final JournalActivity host;
    private final String day,month;
    private final LocalDate date;
    ModelUsage(LifeStore db,JournalActivity host){
        this.db=db;this.host=host;
        date=LocalDate.now();day=date.toString();month=date.withDayOfMonth(1).toString();
    }
    private static void check(boolean ok){if(!ok)throw new ProfileRoutes.Stale();}
    private static void line(StringBuilder out,String... values){
        out.append('\n');
        for(int i=0;i<values.length;i++){
            if(i>0)out.append('|');
            out.append(LifeWire.hex(values[i].getBytes(UTF_8)));
        }
    }
    private static String number(String s,int decimals){
        if(!s.matches("(0|[1-9][0-9]{0,5})(\\.[0-9]{1,"+decimals+"})?"))throw new IllegalArgumentException();
        return new BigDecimal(s).stripTrailingZeros().toPlainString();
    }
    private static String micros(String s){return new BigDecimal(number(s,2)).movePointRight(6).toBigIntegerExact().toString();}
    private String[] limits(String role){
        String[] cap=db.record("mobileModelLimit",role);
        return cap==null?new String[]{"0","0","0","0",""}:cap;
    }
    private String[] price(String id,String model){
        String[] result=db.record("mobileModelPrice",id,model);
        return result==null?new String[]{"","",""}:result;
    }
    private String binding(String rid){
        check(host.allowed(CHAT)&&rid.matches("[0-9a-f]{32}"));
        try{
            String raw=host.chatIndex();
            check(raw!=null);
            if(raw.isEmpty()){check(rid.equals(ReviewStore.ORIGINAL));return "";}
            JSONObject root=new JSONObject(raw);
            check(rid.equals(root.getString("active")));
            JSONArray roles=root.getJSONArray("roles");
            for(int i=0;i<roles.length();i++){
                JSONObject r=roles.getJSONObject(i);
                if(rid.equals(r.getString("id"))&&!r.optBoolean("archived"))return r.optString("profileId","");
            }
        }catch(JSONException ignored){}
        throw new ProfileRoutes.Stale();
    }
    private String[] profile(String id,String version){
        String[] row=db.record("androidPrivate",id);
        check(row!=null&&row[4].equals(version));return row;
    }
    private void describe(String[] args,StringBuilder out){
        // role, selected profile, profile revision, scope (preview/day/month)
        check(args.length==4&&args[3].matches("preview|day|month"));
        String rid=args[0],bound=binding(rid);
        prune();
        String[] rate={"","",""};
        if(!args[1].isEmpty()){
            String[] cfg=profile(args[1],args[2]);
            check(bound.isEmpty()?"1".equals(cfg[5]):bound.equals(args[1]));
            rate=price(args[1],cfg[2]);
        }
        line(out,limits(rid));
        line(out,rate);
        line(out,db.record("mobileModelUsed",rid,day,day));
        line(out,db.record("mobileModelUsed",rid,month,day));
        if(!args[3].equals("preview"))JournalActivity.rows(db,"mobileModelSplit",
            new String[]{rid,args[3].equals("day")?day:month,day},out);
    }
    private void prune(){db.execute("mobileModelPrune",date.withDayOfMonth(1).minusMonths(1).toString());}
    private void limit(String[] a){
        check(a.length==6&&a[1].matches("0|[1-9][0-9]{0,5}")&&a[2].matches("0|[1-9][0-9]{0,5}"));
        binding(a[0]);
        check(limits(a[0])[4].equals(a[5]));
        db.execute("mobileModelCap",a[0],a[1],a[2],micros(a[3]),micros(a[4]),RecordFiles.uid());
    }
    private void setPrice(String[] a){
        check(a.length==6);
        String[] cfg=profile(a[0],a[1]);
        check(a[2].equals(cfg[2])&&price(a[0],cfg[2])[2].equals(a[5]));
        if(a[3].isEmpty()&&a[4].isEmpty())db.execute("mobileModelRemovePrice",a[0],a[2]);
        else db.execute("mobileModelUpdatePrice",a[0],a[2],number(a[3],6),number(a[4],6),RecordFiles.uid());
    }
    private void star(String[] a){
        check(a.length==4&&a[3].matches("[01]"));
        String[] cfg=profile(a[0],a[1]);
        ProfileRoutes.endpoint(new String[]{cfg[0],cfg[1],a[2]});
        db.execute("1".equals(a[3])?"mobileModelStar":"mobileModelUnstar",a[0],a[2]);
    }
    static void forgetProfile(LifeStore db,String id){
        db.execute("mobileModelClearStars",id);db.execute("mobileModelClearPrice",id);
    }
    void dispatch(String op,String[] a,StringBuilder out){
        db.atomic(()->{
            check(host.allowed(CHAT));
            switch(op){
                case "modelStars":JournalActivity.rows(db,"mobileModelStars",new String[0],out);break;
                case "modelStar":star(a);break;
                case "modelStats":describe(a,out);break;
                case "modelLimit":limit(a);break;
                case "modelPrice":setPrice(a);break;
                case "modelWipe":
                    check(a.length==1);binding(a[0]);db.execute("mobileModelWipe",a[0]);break;
                default:throw new IllegalArgumentException();
            }
        });
    }
    private static boolean hit(String[] used,String calls,String money){
        long n=Long.parseLong(calls),max=Long.parseLong(money);
        return n>0&&Long.parseLong(used[0])>=n||max>0&&Long.parseLong(used[5])>=max;
    }
    // Reserve a request before the network is opened. Even a cancelled request may be billable.
    Ticket start(String[] a){
        check(a.length==10);
        String[] receipt={a[7],day,a[0],a[5]};
        Ticket[] result=new Ticket[1];
        db.atomic(()->{
            String role=a[7],bound=binding(role);
            check(bound.isEmpty()?a[2].equals("0"):bound.equals(a[0])&&a[2].equals("1"));
            ProfileRoutes.checkSend(profile(a[0],a[1]),Arrays.copyOf(a,7));
            String[] cap=limits(role),rate=price(a[0],a[5]);
            check(a[8].equals(cap[4])&&a[9].equals(rate[2]));
            if(hit(db.record("mobileModelUsed",role,day,day),cap[0],cap[2])||
                hit(db.record("mobileModelUsed",role,month,day),cap[1],cap[3]))throw new Limited();
            if(rate[0].isEmpty()&&(!cap[2].equals("0")||!cap[3].equals("0")))throw new NeedPrice();
            prune();
            db.execute("mobileModelStart",role,day,a[0],a[5],RecordFiles.uid());
            db.execute("mobileModelCount",receipt);
            result[0]=new Ticket(receipt,rate,db.record("mobileModelMarker",receipt)[0]);
        });
        return result[0];
    }
    private static long count(JSONObject obj,String field){
        Object value=obj.opt(field);
        if(!(value instanceof Integer||value instanceof Long))return -1;
        long n=((Number)value).longValue();
        return n>=0&&n<=100000000L?n:-1;
    }
    private static long extra(JSONObject obj,String field){
        if(!obj.has(field))return 0;
        long n=count(obj,field);
        if(n<0)throw new IllegalArgumentException();return n;
    }
    static final class Ticket {
        final String[] key,rate;
        final String marker;
        Ticket(String[] key,String[] rate,String marker){this.key=key;this.rate=rate;this.marker=marker;}
        void record(LifeStore db,String protocol,String raw){
            try{
                JSONObject data=new JSONObject(raw);
                JSONObject u=data.optJSONObject("gemini".equals(protocol)?"usageMetadata":"usage");
                if(u==null)return;
                long in,out;
                switch(protocol){
                    case "gemini":
                        in=count(u,"promptTokenCount");
                        out=count(u,"candidatesTokenCount");
                        if(out>=0)out+=extra(u,"thoughtsTokenCount");
                        break;
                    case "claude":
                        in=count(u,"input_tokens");
                        if(in>=0)in+=extra(u,"cache_creation_input_tokens")+extra(u,"cache_read_input_tokens");
                        out=count(u,"output_tokens");break;
                    default:
                        in=count(u,"prompt_tokens");out=count(u,"completion_tokens");
                }
                if(in<0||out<0||in+out>100000000L)return;
                boolean priced=!rate[0].isEmpty();
                BigDecimal fee=BigDecimal.ZERO;
                if(priced)fee=new BigDecimal(rate[0]).multiply(BigDecimal.valueOf(in))
                    .add(new BigDecimal(rate[1]).multiply(BigDecimal.valueOf(out)));
                db.execute("mobileModelFinish",""+in,""+out,priced?"1":"0",
                    fee.setScale(0,RoundingMode.HALF_UP).toPlainString(),key[0],key[1],key[2],key[3],marker);
            }catch(JSONException|RuntimeException ignored){} // Leave attempt unreported, still deliver the reply.
        }
    }
}
