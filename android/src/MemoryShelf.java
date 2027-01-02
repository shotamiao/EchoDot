package me.echodot.presence;

import java.util.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static me.echodot.presence.PrivateActivity.*;
import static me.echodot.presence.ReviewStore.*;
import static me.echodot.presence.MemoryFormat.check;

/** One editor per private journal. Life memories keep their ED1 payload. Other roles retain
 * their encrypted [id, text] entries with optional local metadata at index 2. */
final class MemoryShelf {
    private final PrivateActivity host;
    private final ChatVault vault;
    private String token="",snapshot="";
    private static final String[] local={"topic","category","pinned","at","updated_at","renewed_at","tag",
        "origin","session","turn","part","share"};
    MemoryShelf(PrivateActivity host,ChatVault vault){this.host=host;this.vault=vault;}
    private static void require(boolean condition){if(!condition)throw new RecordFiles.Changed();}
    private static final class Book {
        JSONObject root,active;
        final Map<String,JSONObject> roles=new LinkedHashMap<>(),owned=new LinkedHashMap<>();
        final JSONArray choices=new JSONArray(),shared=new JSONArray();
        final String owner;
        final long revision;
        Book(String owner,long revision){this.owner=owner;this.revision=revision;}
    }
    private void guard(){
        require(host.allowed(CHAT|MEMORY)&&!Thread.currentThread().isInterrupted());
    }
    private static boolean has(JSONArray ids,String id)throws JSONException{
        if(ids!=null)for(int i=0;i<ids.length();i++)if(id.equals(ids.getString(i)))return true;
        return false;
    }
    private static JSONObject details(JSONObject m)throws JSONException{
        JSONObject out=new JSONObject();
        for(String k:local)if(m.has(k))out.put(k,m.get(k));
        return out;
    }
    private static void add(Book book,String role,String id,String text,JSONObject meta)throws JSONException{
        boolean self=role.equals(book.owner);
        if(!self&&(!book.roles.containsKey(role)||!has(meta.optJSONArray("share"),book.owner)))return;
        JSONObject row=details(meta);
        row.put("id",id).put("text",text).put("category",meta.optString("category","未分类"))
            .put("topic",meta.optString("topic","")).put("pinned",meta.optBoolean("pinned"))
            .put("origin",meta.optString("origin","legacy"));
        if(self){
            require(!book.owned.containsKey(id));
            book.owned.put(id,row);
        }else{
            // The recipient never gets a pointer to someone else's chat, nor the list of recipients.
            for(String key:new String[]{"session","turn","part","share"})row.remove(key);
            row.put("origin","shared").put("owner",role).put("sender",book.roles.get(role).getString("name"));
            book.shared.put(row);
        }
    }
    private Book load(LifeStore db,String rid,long revision)throws JSONException{
        guard();
        Book book=new Book(rid,revision);
        String raw=vault.read("root");require(raw!=null);
        if(raw.isEmpty()){
            JSONObject original=new JSONObject().put("id",ORIGINAL).put("name","小铃").put("sessions",new JSONArray()).put("memories",new JSONArray());
            book.root=new JSONObject().put("active",ORIGINAL).put("revision",0).put("roles",new JSONArray().put(original));
        }else book.root=new JSONObject(raw);
        require(rid.equals(book.root.getString("active"))&&revision==book.root.getLong("revision"));
        JSONArray roles=book.root.getJSONArray("roles");
        for(int i=0;i<roles.length();i++){
            JSONObject role=roles.getJSONObject(i);
            if(role.optBoolean("archived"))continue;
            String id=role.getString("id");
            book.roles.put(id,role);
            if(rid.equals(id))book.active=role;
            else book.choices.put(new JSONObject().put("id",id).put("name",role.getString("name")));
        }
        require(book.active!=null);
        for(String[] row:rows(db,"mobileMemoryList"))add(book,ORIGINAL,row[0],row[1],new JSONObject(row[2]));
        for(Map.Entry<String,JSONObject> owner:book.roles.entrySet()){
            if(ORIGINAL.equals(owner.getKey()))continue;
            JSONArray list=owner.getValue().getJSONArray("memories");
            for(int i=0;i<list.length();i++){
                JSONArray row=list.getJSONArray(i);
                add(book,owner.getKey(),row.getString(0),row.getString(1),row.length()>2?row.getJSONObject(2):new JSONObject());
            }
        }
        guard();return book;
    }
    // Retain only a transient comparison value between UI operations, never a second database.
    private static String signature(Book book){
        java.security.MessageDigest digest=RecordFiles.digest();
        digest.update(book.owner.getBytes(UTF_8));
        for(JSONObject item:book.owned.values()){
            digest.update((byte)0);digest.update(item.toString().getBytes(UTF_8));
        }
        return LifeWire.hex(digest.digest());
    }
    private void expected(Book book,String base){
        require(!base.isEmpty()&&base.equals(token)&&snapshot.equals(signature(book)));
    }
    JSONObject view(LifeStore db,String rid,long version)throws JSONException{
        Book book=load(db,rid,version);
        JSONArray items=new JSONArray();
        for(JSONObject m:book.owned.values())items.put(m);
        for(int i=0;i<book.shared.length();i++)items.put(book.shared.get(i));
        token=RecordFiles.uid();snapshot=signature(book);
        return new JSONObject().put("base",token).put("items",items).put("roles",book.choices);
    }
    void validate(LifeStore db,String rid,long version,String base)throws JSONException{
        expected(load(db,rid,version),base);
    }
    byte[] pack(LifeStore db,String rid,long version,JSONObject input)throws JSONException{
        Book book=load(db,rid,version);
        expected(book,input.getString("base"));
        JSONArray ids=input.getJSONArray("ids"),selected=new JSONArray();
        Set<String> used=new HashSet<>();
        for(int i=0;i<ids.length();i++){
            String id=ids.getString(i);
            require(used.add(id)&&book.owned.containsKey(id));
            selected.put(book.owned.get(id));
        }
        guard();return MemoryFormat.encode(selected);
    }
    private void source(Book book,JSONObject request,JSONObject m)throws JSONException{
        String session=request.getString("session"),turn=request.getString("turn"),part=request.getString("part");
        require(session.equals(book.active.optString("current"))&&part.matches("question|reply"));
        JSONArray topics=book.active.getJSONArray("sessions");
        boolean found=false;
        for(int i=0;i<topics.length();i++){
            JSONObject t=topics.getJSONObject(i);
            if(t.getString("id").equals(session)){found=has(t.getJSONArray("ids"),turn);break;}
        }
        require(found);
        JSONObject item=new JSONObject(vault.read("t:"+book.owner+":"+session+":"+turn));
        JSONArray refs=item.optJSONArray("sources");
        require(turn.equals(item.getString("id"))&&"talk".equals(item.getString("kind"))&&
            !item.optBoolean("privateContext")&&(!item.has("sources")||refs!=null&&refs.length()==0));
        m.put("origin","chat").put("session",session).put("turn",turn).put("part",part);
    }
    private static JSONArray recipients(Book book,JSONArray selected)throws JSONException{
        Set<String> used=new HashSet<>();JSONArray share=new JSONArray();
        for(int i=0;i<selected.length();i++){
            String target=selected.getString(i);
            require(!book.owner.equals(target)&&book.roles.containsKey(target)&&used.add(target));
            share.put(target);
        }
        return share;
    }
    private JSONObject mutate(Book book,JSONObject old,JSONObject action)throws JSONException{
        String op=action.getString("op");
        long now=System.currentTimeMillis();
        JSONObject m;
        switch(op){
            case "share":
                require(old!=null);
                m=new JSONObject(old.toString()).put("share",recipients(book,action.getJSONArray("share")));
                break;
            case "renew":
                require(old!=null);
                m=new JSONObject(old.toString()).put("renewed_at",now);
                break;
            case "pin":
                require(old!=null);
                m=new JSONObject(old.toString()).put("pinned",!old.getBoolean("pinned"));
                break;
            case "save":
                m=MemoryFormat.portable(action.getJSONObject("item"));
                m.put("at",old==null?now:old.optLong("at",now)).put("updated_at",now);
                m.remove("renewed_at");
                if(old==null){
                    m.put("origin","manual");
                    if(action.has("session"))source(book,action,m);
                }else{
                    // Editing shared content is a new grant decision, not permission to send a revision.
                    for(String k:new String[]{"origin","session","turn","part"})if(old.has(k))m.put(k,old.get(k));
                }
                break;
            case "import":
                m=MemoryFormat.portable(action.getJSONObject("item"));
                if(!m.has("at"))m.put("at",now);
                m.put("origin","import");
                break;
            default:throw new RecordFiles.Changed();
        }
        return m.put("tag",RecordFiles.uid());
    }
    private void excludeSource(Book book,JSONObject m,JSONObject writes)throws JSONException{
        if(!"chat".equals(m.optString("origin")))return;
        String session=m.optString("session"),turn=m.optString("turn");
        JSONArray topics=book.active.getJSONArray("sessions");
        for(int i=0;i<topics.length();i++){
            JSONObject t=topics.getJSONObject(i);
            if(!session.equals(t.getString("id"))||!has(t.getJSONArray("ids"),turn))continue;
            String key="t:"+book.owner+":"+session+":"+turn;
            JSONObject item=new JSONObject(vault.read(key));
            require(turn.equals(item.getString("id")));
            JSONObject context=t.optJSONObject("context");if(context==null)context=new JSONObject();
            t.put("context",context.put("version",RecordFiles.uid()));
            writes.put(key,item.put("contextNote",""));
            return;
        }
    }
    private JSONObject commit(LifeStore db,String rid,long version,JSONObject request)throws JSONException{
        Book book=load(db,rid,version);
        expected(book,request.getString("base"));
        JSONArray actions=request.getJSONArray("actions");
        check(actions.length()>0&&actions.length()<=MemoryFormat.LIMIT,"一次可修改 1 至 1000 条记忆。");
        boolean original=ORIGINAL.equals(rid);
        Set<String> touched=new HashSet<>();
        List<String> added=new ArrayList<>();
        JSONObject writes=new JSONObject();
        for(int i=0;i<actions.length();i++){
            guard();
            JSONObject action=actions.getJSONObject(i);
            String id=action.optString("id","");
            boolean insert=id.isEmpty();
            if(insert)id=RecordFiles.uid();
            JSONObject before=book.owned.get(id);
            require(touched.add(id)&&insert==(before==null));
            if(before!=null&&action.optBoolean("exclude")&&action.getString("op").matches("forget|save|import"))
                excludeSource(book,before,writes);
            if("forget".equals(action.getString("op"))){
                require(before!=null);
                book.owned.remove(id);
                if(original){
                    db.execute("studioUnpin",id);
                    db.execute("mobileMemoryForgetMeta",id);
                }else db.execute("mobileMemoryUnmark",rid,id);
                continue;
            }
            JSONObject after=mutate(book,before,action).put("id",id);
            String text=after.getString("text");
            if(original){
                if(insert)db.execute("studioPin",id,text);
                else if(!text.equals(before.getString("text")))db.execute("studioEdit",id,text);
                db.execute("mobileMemorySet",id,details(after).toString());
            }
            if(insert)added.add(id);
            book.owned.put(id,after);
        }
        guard();
        if(original){
            // Nested activity windows can change the active role while a sheet is open.
            String live=vault.visible("root",false);
            require(live!=null&&(live.isEmpty()?version==0:new JSONObject(live).getLong("revision")==version));
        }else{
            JSONArray list=new JSONArray();
            // Keep the existing order of unchanged entries and put this batch first.
            for(String id:added)list.put(entry(book.owned.remove(id)));
            for(JSONObject m:book.owned.values())list.put(entry(m));
            book.active.put("memories",list);
        }
        if(!original||writes.length()>0){
            book.root.put("revision",version+1);
            if(!added.isEmpty()&&!original)check(book.root.toString().getBytes(UTF_8).length<=950000,
                "当前角色资料较大，请减少导入量或先导出整理。");
            guard();
            require(vault.write(Long.toString(version),writes.put("root",book.root).toString()));
        }
        token=snapshot="";
        return new JSONObject().put("revision",book.root.getLong("revision")).put("count",actions.length());
    }
    private static JSONArray entry(JSONObject m)throws JSONException{
        return new JSONArray().put(m.getString("id")).put(m.getString("text")).put(details(m));
    }
    JSONObject apply(LifeStore db,String rid,long version,JSONObject input){
        JSONObject[] result=new JSONObject[1];
        db.atomic(()->{
            try{result[0]=commit(db,rid,version,input);}
            catch(JSONException malformed){throw new RecordFiles.Changed();}
        });
        return result[0];
    }
}
