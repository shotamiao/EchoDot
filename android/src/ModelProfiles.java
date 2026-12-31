package me.echodot.presence;

import java.util.Arrays;
import java.util.UUID;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Android side of studio/model-profiles.js. Uses the original Keystore envelope. */
final class ModelProfiles {
    private final LifeStore db;
    private final JournalActivity host;
    ModelProfiles(LifeStore db,JournalActivity host){
        this.db=db;this.host=host;
        db.execute("androidProfilesInit");
        db.execute("androidMigrate");
    }
    private static String id(){return UUID.randomUUID().toString().replace("-","");}
    private String[] existing(String key,String revision){
        if(key.isEmpty()&&revision.isEmpty())return null;
        String[] row=db.record("androidPrivate",key);
        if(row==null||!revision.equals(row[4]))throw new ProfileRoutes.Stale();
        return row;
    }
    private byte[] credential(String[] old,String[] cfg,String typed)throws Exception{
        if(!typed.isEmpty()){
            if(!typed.matches("[!-~]{1,512}"))throw new SecurityException();
            return typed.getBytes(UTF_8);
        }
        ProfileRoutes.checkKeyScope(old,cfg);
        return JournalActivity.unseal(old);
    }
    private void save(String[] a)throws Exception{
        // ID, name, protocol, endpoint, model, optional key, shared stream flag, activate, revision.
        if(a.length!=9||a[1].trim().isEmpty()||a[1].length()>64||!a[7].matches("[01]"))throw new IllegalArgumentException();
        String[] cfg=Arrays.copyOfRange(a,2,5);
        ProfileRoutes.endpoint(cfg);
        String[] old=existing(a[0],a[8]);
        String key=old==null?id():a[0];
        byte[] secret=credential(old,cfg,a[5]);
        final String sealed;
        try{sealed=JournalActivity.seal(cfg,secret);}finally{Arrays.fill(secret,(byte)0);}
        db.atomic(()->{
            String[] latest=existing(a[0],a[8]);
            if(latest!=null){
                if(!latest[0].equals(cfg[0])||!latest[1].equals(cfg[1]))ModelUsage.forgetProfile(db,key);
                db.execute("androidDelete",key);
            }
            db.execute("androidInsert",key,a[1],cfg[0],cfg[1],cfg[2],sealed,id());
            if("1".equals(a[7])||latest!=null&&"1".equals(latest[5]))db.execute("androidUse",key);
        });
    }
    private void selectOrRemove(String[] a,boolean remove){
        if(a.length!=2||a[0].isEmpty())throw new IllegalArgumentException();
        db.atomic(()->{
            existing(a[0],a[1]);
            if(remove){
                ModelUsage.forgetProfile(db,a[0]);
                db.execute("androidUnset",a[0]);
                db.execute("androidDelete",a[0]);
            }else db.execute("androidUse",a[0]);
        });
    }
    private static String probe(String[] cfg){
        // cfg[2] passed ProfileRoutes.endpoint's model allowlist.
        if(cfg[0].equals("gemini"))return "{\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":\"Reply OK\"}]}]}";
        return "{\"model\":\""+cfg[2]+"\",\"messages\":[{\"role\":\"user\",\"content\":\"Reply OK\"}]"+
            (cfg[0].equals("claude")?",\"max_tokens\":16":"")+"}";
    }
    private String request(String op,String[] a)throws Exception{
        String[] cfg;
        String url,body;
        byte[] secret;
        if(op.equals("askProfile")){
            cfg=db.record("androidPrivate",a[0]);
            if(a.length!=10)throw new ProfileRoutes.Stale();
            ProfileRoutes.checkSend(cfg,Arrays.copyOf(a,7));
            url=ProfileRoutes.endpoint(cfg);
            body=a[6];
            if(!cfg[0].equals("gemini")&&!cfg[2].equals(new org.json.JSONObject(body).getString("model")))
                throw new ProfileRoutes.Stale();
            secret=JournalActivity.unseal(cfg);
        }else{
            if(a.length!=6)throw new IllegalArgumentException();
            boolean listing=op.equals("discover");
            cfg=Arrays.copyOfRange(a,1,4);
            if(listing&&cfg[1].contains("{model}"))cfg[2]="list";
            if(listing&&cfg[2].isEmpty())cfg[2]="list";
            url=listing?ProfileRoutes.models(cfg):ProfileRoutes.endpoint(cfg);
            body=listing?null:probe(cfg);
            secret=credential(existing(a[0],a[5]),cfg,a[4]);
        }
        try{
            ModelUsage.Ticket receipt=op.equals("askProfile")?new ModelUsage(db,host).start(a):null;
            String raw=host.request(url,cfg[0],secret,body);
            if(receipt!=null)receipt.record(db,cfg[0],raw);
            return raw;
        }
        finally{Arrays.fill(secret,(byte)0);}
    }
    void dispatch(String op,String[] a,StringBuilder out)throws Exception{
        switch(op){
            case "profiles":
                JournalActivity.rows(db,"androidProfiles",a,out);
                break;
            case "profileSave":save(a);break;
            case "profileUse":case "profileDelete":selectOrRemove(a,op.equals("profileDelete"));break;
            case "askProfile":case "probe":case "discover":
                out.append('\n').append(LifeWire.hex(request(op,a).getBytes(UTF_8)));break;
            default:throw new IllegalArgumentException();
        }
    }
}
