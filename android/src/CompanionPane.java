package me.echodot.presence;

import static me.echodot.presence.PrivateActivity.*;
import android.content.Intent;
import android.database.Cursor;
import android.os.*;
import android.view.*;
import android.webkit.*;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.*;
import java.util.concurrent.*;
import java.security.KeyStore;
import android.security.keystore.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.UTF_8;

/** A single, lazily created child of the private shell. Neither the page nor its data
 * is put in a Bundle. Only the bundled offline document receives the native bridge. */
final class CompanionPane {
    private static final String ORIGIN="https://journal.invalid/",ALIAS="EchoDot.Journal.Provider.10";
    final LifeActivity host;
    private final android.widget.FrameLayout container;
    private volatile WebView web;
    private ChatVault chats;
    private ChatText documents;
    private MemoryBridge memory;
    private boolean ready,foreground;
    private volatile boolean selected;
    private volatile int exposed=CHAT;
    private String destination="",argument="";
    private final Runnable refreshCare=()->{
        if(interactive()&&ready)web.evaluateJavascript("if(window.refreshCare)window.refreshCare()",null);
    };
    CompanionPane(LifeActivity host,android.widget.FrameLayout container){
        this.host=host;this.container=container;
    }
    int scope(){return exposed;}
    boolean allowed(int mask){return !stopped&&host.allowed(mask|CHAT);}
    private boolean interactive(){return selected&&foreground&&!stopped&&web!=null&&host.accessible()&&allowed(exposed);}
    void require(int mask,Runnable action,Runnable denied){
        if(!interactive()){denied.run();return;}
        host.requireModules(mask|CHAT,()->{
            if(!selected||stopped){denied.run();return;}
            exposed|=mask;action.run();
        },denied);
    }
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean stopped;
    // A slow provider must never serialize vault reads, the back action or local edits.
    private final ExecutorService network=Executors.newFixedThreadPool(2);
    private final ConcurrentMap<String,Call> requests=new ConcurrentHashMap<>();
    private final ThreadLocal<Call> current=new ThreadLocal<>();
    private final class Call implements Runnable {
        final String id,raw;
        final WebView owner;
        volatile boolean cancelled;
        volatile HttpsURLConnection connection;
        Call(WebView owner,String id,String raw){this.owner=owner;this.id=id;this.raw=raw;}
        void cancel(){
            cancelled=true;
            HttpsURLConnection opened=connection;
            if(opened!=null)new Thread(opened::disconnect,"EchoDot-close").start();
        }
        @Override public void run(){
            current.set(this);
            try{if(!cancelled&&!stopped)dispatch(owner,raw);}
            finally{current.remove();requests.remove(id,this);}
        }
    }

    static int reviewMask(String key){
        if(key==null)return 0;
        if(key.matches("entry:[0-9a-f]{32}"))return NOTES;
        if(key.matches("memory:[0-9a-f]{32}:[0-9a-f]{32}"))return MEMORY;
        return 0;
    }
    // A link is consumed exactly once. A plain tab selection never changes the thread.
    void select(String kind,String value){
        if(stopped)return;
        selected=true;
        if("review".equals(kind))exposed|=reviewMask(value);
        if(!kind.isEmpty()){destination=kind;argument=value;}
        if(web==null&&container.getChildCount()==0)mount();
        resume();
    }
    private void mount(){
        try{
            if(chats==null){
                chats=new ChatVault(host.getApplicationContext());
                documents=new ChatText(host,chats,worker);
                memory=new MemoryBridge(this,chats,worker);
            }
            WebView view=new WebView(host);
            web=view;web.setSaveEnabled(false);
            web.setBackgroundColor(host.shellGlass().base);
            web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            WebSettings s=web.getSettings();
            s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setBlockNetworkLoads(true);
            s.setDomStorageEnabled(false);s.setCacheMode(WebSettings.LOAD_NO_CACHE);
            s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);
            s.setJavaScriptEnabled(true);
            web.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}
                @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){
                    return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
                }
                @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap b){
                    if(v==web&&!ORIGIN.equals(url)&&!"about:blank".equals(url)){
                        v.stopLoading();unavailable(v);
                    }
                }
                @Override public void onPageFinished(WebView v,String url){
                    if(v!=web||!ORIGIN.equals(url)||stopped)return;
                    ready=true;
                    if(interactive()){foregroundJs(true);deliver();}
                    else foregroundJs(false);
                }
                @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                    if(v==web)unavailable(v);
                    return true;
                }
            });
            web.addJavascriptInterface(new Port(view),"Journal");
            container.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));
            try(InputStream in=host.getResources().openRawResource(R.raw.studio)){
                web.loadDataWithBaseURL(ORIGIN,readText(in,1000000),"text/html","UTF-8",ORIGIN);
            }
        }catch(Exception e){unavailable(web);}
    }
    private void unavailable(WebView failed){
        if(stopped||web!=failed)return;
        discardWeb();
        android.widget.TextView retry=new android.widget.TextView(host);
        retry.setText("陪伴页暂时无法打开\n请检查系统 WebView，轻点重试");
        retry.setGravity(Gravity.CENTER);retry.setTextSize(16);
        retry.setTextColor(host.shellGlass().accent);
        retry.setOnClickListener(v->{
            if(!host.accessible()||!selected||!allowed(exposed))return;
            container.removeView(retry);mount();resume();
        });
        container.addView(retry,new android.widget.FrameLayout.LayoutParams(-1,-1));
    }
    private void discardWeb(){
        ready=false;foreground=false;LifeReminder.unlistenCare(refreshCare);
        WebView old=web;web=null;
        for(Call call:requests.values())call.cancel();
        requests.clear();
        if(old!=null){
            container.removeView(old);old.destroy();
        }
    }
    private void deliver(){
        if(!ready||!interactive()||destination.isEmpty())return;
        String kind=destination,value=argument;
        destination=argument="";
        web.evaluateJavascript("window.shellTarget&&window.shellTarget("+
            org.json.JSONObject.quote(kind)+","+org.json.JSONObject.quote(value)+")",null);
    }
    private void foregroundJs(boolean shown){
        if(ready&&web!=null)web.evaluateJavascript("window.shellVisibility&&shellVisibility("+
            shown+","+host.shellGlass().dark+")",null);
    }
    void themeChanged(){
        if(web!=null){web.setBackgroundColor(host.shellGlass().base);foregroundJs(interactive());}
    }
    void hide(){
        selected=false;
        destination=argument="";
        pause();
        if(web!=null)web.clearFocus();
    }
    void pause(){
        if(!foreground)return;
        foreground=false;LifeReminder.unlistenCare(refreshCare);
        if(web!=null){foregroundJs(false);web.onPause();}
    }
    void resume(){
        if(!selected||stopped||web==null||!allowed(exposed))return;
        if(!foreground){
            foreground=true;web.onResume();LifeReminder.listenCare(refreshCare);
            foregroundJs(true);refreshCare.run();
        }
        deliver();
    }
    void back(){
        if(!interactive()||!ready){host.leaveCompanion("");return;}
        web.evaluateJavascript("window.studioBack?studioBack():Journal.post('0|back')",null);
    }
    void result(int req,int code,Intent data){
        if(documents!=null)documents.result(req,code,data);
        if(memory!=null)memory.result(req,code,data);
    }
    void destroy(){
        if(stopped)return;
        pause();stopped=true;LifeReminder.unlistenCare(refreshCare);CareClock.quiet(this,0);worker.shutdownNow();
        discardWeb();network.shutdownNow();
        if(chats!=null)chats.close();
    }
    static String readText(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream stream=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){
            if(stream.size()+n>limit)throw new IOException();
            stream.write(buf,0,n);
        }
        return new String(stream.toByteArray(),UTF_8);
    }
    String chatIndex(){return !stopped&&allowed(CHAT)?chats.visible("root",false):null;}
    void memoryResult(String ticket,String error,String body){
        if(stopped||web==null||!allowed(CHAT))return;
        String callback="window.memoryAnswer("+org.json.JSONObject.quote(ticket)+","+
            org.json.JSONObject.quote(error)+","+org.json.JSONObject.quote(body)+")";
        web.evaluateJavascript(callback,null);
    }
    private final class Port {
        private final WebView owner;
        Port(WebView view){owner=view;}
        private boolean live(){return !stopped&&owner==web;}
        @JavascriptInterface public boolean supportsMemoryCenter(){return true;}
        @JavascriptInterface public void memoryRequest(String ticket,String op,String role,String revision,String input){
            if(live())host.runOnUiThread(()->{
                if(live()&&interactive())memory.begin(ticket,op,role,revision,input);
            });
        }
        @JavascriptInterface public void enterPrivacy(){
            host.runOnUiThread(()->{if(live()&&interactive())host.enterShield();});
        }
        @JavascriptInterface public void chatText(String op,String role,String session,String turn,String revision){
            if(live())host.runOnUiThread(()->{if(live()&&interactive())documents.begin(op,role,session,turn,revision);});
        }
        @JavascriptInterface public boolean openChat(){return true;}
        @JavascriptInterface public boolean inShell(){return true;}
        @JavascriptInterface public boolean darkTheme(){return host.shellGlass().dark;}
        @JavascriptInterface public boolean supportsCare(){return true;}
        @JavascriptInterface public void quietUntil(String timestamp){
            if(!live()||timestamp==null||!timestamp.matches("[0-9]{1,14}"))return;
            if(CareClock.quiet(CompanionPane.this,Long.parseLong(timestamp))){
                try{worker.execute(()->LifeReminder.schedule(host.getApplicationContext()));}
                catch(RejectedExecutionException ignored){}
            }
        }
        @JavascriptInterface public void reconcileCare(){
            if(!live()||!allowed(CHAT))return;
            try{worker.execute(()->{
                if(!live()||!allowed(CHAT))return;
                try(LifeStore db=new LifeStore(host.getApplicationContext())){
                    new CareRequests(host,db,chats).reconcile();
                }catch(Exception ignored){} // Never roll back a successful vault edit.
            });}catch(RejectedExecutionException ignored){}
        }
        @JavascriptInterface public boolean supportsModelTools(){return true;}
        @JavascriptInterface public boolean supportsProfiles(){return true;}
        @JavascriptInterface public boolean supportsLife(){return true;}
        @JavascriptInterface public boolean hasModuleLock(){return configured(host)!=0;}
        @JavascriptInterface public String chatRead(String key){return !live()||!allowed(CHAT)?null:chats.visible(key,false);}
        @JavascriptInterface public boolean chatWrite(String revision,String changes){
            return live()&&allowed(CHAT)&&chats.saveVisible(revision,changes,false);
        }
        @JavascriptInterface public void cancelRequest(String id){
            if(id==null)return;
            Call call=requests.get(id);
            if(call!=null)call.cancel();
        }
        @JavascriptInterface public void post(String raw){
            if(!live()||raw==null||raw.length()>500000)return;
            if(raw.equals("0|back")){
                host.runOnUiThread(()->{if(live()&&interactive())host.leaveCompanion("");});
                return;
            }
            int sep=raw.indexOf('|'),end=raw.indexOf('|',sep+1);
            if(sep>0&&sep<=9&&end>sep&&raw.substring(sep+1,end).matches("askProfile|probe|discover")){
                String id=raw.substring(0,sep);
                if(!id.matches("[0-9]{1,9}"))return;
                Call call=new Call(owner,id,raw);
                if(requests.putIfAbsent(id,call)!=null)return;
                try{network.execute(call);}catch(RejectedExecutionException closed){requests.remove(id,call);}
                return;
            }
            try{worker.execute(()->dispatch(owner,raw));}catch(RejectedExecutionException ignored){}
        }
    }
    private void dispatch(WebView owner,String raw){
        if(owner!=web||stopped)return;
        String[] parts=raw.split("\\|",-1);
        if(parts.length<2||!parts[0].matches("[0-9]{1,9}")||parts.length>261||stopped)return;
        String op=parts[1],status="ok";
        StringBuilder result=new StringBuilder();
        try(LifeStore db=new LifeStore(host.getApplicationContext())){
            String[] a=new String[parts.length-2];
            for(int i=0;i<a.length;i++){
                a[i]=new String(LifeWire.unhex(parts[i+2]),UTF_8);
                if(a[i].indexOf(0)>=0)throw new IllegalArgumentException();
            }
            if(op.equals("unlock")&&a.length==1){
                int scope="memory".equals(a[0])?MEMORY:"chat".equals(a[0])?CHAT:"notes".equals(a[0])?NOTES:0;
                if(scope==0)throw new IllegalArgumentException();
                host.runOnUiThread(()->{
                    if(!stopped&&owner==web)require(scope,()->answer(owner,parts[0],"ok"),()->answer(owner,parts[0],"locked"));
                });return;
            }
            // All memory operations must be scoped to an active role by MemoryBridge.
            if(op.matches("pin|edit|unpin|clear|memory"))throw new IllegalArgumentException();
            int needed=op.matches("month|day|goals|notes|entry|habits|check|ticks|uncheck|archive|restore|insert|batch|derived")?NOTES:
                op.equals("back")||op.equals("open")?0:CHAT;
            if(!allowed(needed)){answer(owner,parts[0],"locked");return;}
            if(op.equals("back")||op.equals("open")){
                String id=op.equals("open")?a[0]:"";
                if(!id.isEmpty()&&!id.matches("[0-9a-f]{32}"))throw new IllegalArgumentException();
                if(!parts[0].equals("0"))answer(owner,parts[0],"ok");
                host.runOnUiThread(()->{if(owner==web&&interactive())host.leaveCompanion(id);});return;
            }
            if(op.startsWith("care")){
                new CareRequests(host,db,chats).dispatch(op,a,result);
            }else if(op.matches("lifeStates|lifeAdd|lifeUndo")){
                LifeAssistant.dispatch(db,chats,op,a,result,host.getSharedPreferences("life_focus",0).getString("task",""));
            }else if(op.matches("modelStars|modelStar|modelStats|modelLimit|modelPrice|modelWipe")){
                new ModelUsage(db,this).dispatch(op,a,result);
            }else if(op.matches("profiles|profileSave|profileUse|profileDelete|askProfile|probe|discover")){
                new ModelProfiles(db,this).dispatch(op,a,result);
            }else local(db,op,a,result);
            if(op.matches("lifeAdd|lifeUndo|insert|batch|derived|archive|restore|check|uncheck"))
                host.runOnUiThread(()->{if(!stopped)host.companionChanged();});
        }catch(ProfileRoutes.Stale e){status="stale";}
        catch(ModelUsage.Limited e){status="limit";}
        catch(ModelUsage.NeedPrice e){status="rate";}
        catch(LifeAssistant.Changed e){status="changed";}
        catch(ProfileRoutes.NoList e){status="listing";}
        catch(HttpFailure e){status="http"+e.code;}
        catch(Exception e){status=op.matches("askProfile|probe|discover")?"network":"error";}
        if(!status.equals("ok"))result.setLength(0);
        if(current.get()==null||!current.get().cancelled)answer(owner,parts[0],status+result);
    }
    private void answer(WebView owner,String serial,String body){
        final String js="answer("+org.json.JSONObject.quote(serial+"\n"+body)+")";
        host.runOnUiThread(()->{if(!stopped&&owner==web&&allowed(CHAT))owner.evaluateJavascript(js,null);});
    }
    static void local(LifeStore db,String op,String[] a,StringBuilder result){
        if(op.equals("derived")){
            if(a.length<7||a.length%6!=1||!a[0].matches("(?:[0-9a-f]{32}){1,128}"))throw new IllegalArgumentException();
            db.atomic(()->{
                for(int i=1;i<a.length;i+=6){
                    for(int j=0;j<a[0].length();j+=32)db.link(a[i],a[0].substring(j,j+32));
                    if(db.flags(a[i+5])!=0)throw new LifeAssistant.Changed();
                    db.execute("studioInsert",Arrays.copyOfRange(a,i,i+6));
                }
            });return;
        }
        if(op.equals("batch")||op.equals("insert")){
            if(a.length==0||a.length%6!=0||a.length>258||op.equals("insert")&&a.length!=6)throw new IllegalArgumentException();
            db.atomic(()->{
                for(int i=0;i<a.length;i+=6){
                    if(db.flags(a[i+5])!=0)throw new LifeAssistant.Changed();
                    db.execute("studioInsert",Arrays.copyOfRange(a,i,i+6));
                }
            });return;
        }
        final boolean write;
        switch(op){
            case "public":case "memory":case "entry":case "month":case "day":case "habits":case "ticks":case "notes":case "goals":write=false;break;
            case "pin":case "edit":case "unpin":case "clear":case "check":case "uncheck":case "archive":case "restore":write=true;break;
            default:throw new IllegalArgumentException();
        }
        String name="studio"+Character.toUpperCase(op.charAt(0))+op.substring(1);
        if(write){db.execute(name,a);return;}
        rows(db,name,a,result);
    }
    static void rows(LifeStore db,String name,String[] a,StringBuilder result){
        try(Cursor c=db.read(name,a)){
            while(c.moveToNext()){
                result.append('\n');
                for(int j=0;j<c.getColumnCount();j++){
                    if(j>0)result.append('|');
                    result.append(LifeWire.hex(c.getString(j).getBytes(UTF_8)));
                }
                if(result.length()>2000000)throw new IllegalArgumentException();
            }
        }
    }
    static synchronized java.security.Key wrapper(String alias,boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(alias))return ks.getKey(alias,null);
        if(!create)throw new SecurityException();
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static byte[] scope(String[] cfg){return (cfg[0]+"\n"+cfg[1]+"\n"+cfg[2]).getBytes(UTF_8);}
    static String seal(String[] a,byte[] secret)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,wrapper(ALIAS,true));
        c.updateAAD(scope(a));return LifeWire.hex(c.getIV())+LifeWire.hex(c.doFinal(secret));
    }
    static byte[] unseal(String[] cfg)throws Exception{
        byte[] b=LifeWire.unhex(cfg[3]);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,wrapper(ALIAS,false),new GCMParameterSpec(128,b,0,12));cipher.updateAAD(scope(cfg));
        return cipher.doFinal(b,12,b.length-12);
    }
    private static final class HttpFailure extends IOException{
        final int code;
        HttpFailure(int code){this.code=code;}
    }
    String request(String address,String protocol,byte[] secret,String payload)throws Exception{
        URL url=new URL(address);
        Call call=current.get();
        if(stopped||call==null||call.cancelled||!allowed(CHAT))throw new IOException();
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();call.connection=c;
        try{
            if(stopped||call.cancelled)throw new IOException();
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(65000);
            c.setRequestMethod(payload==null?"GET":"POST");
            String key=new String(secret,UTF_8);
            if(protocol.equals("chat"))c.setRequestProperty("Authorization","Bearer "+key);
            else if(protocol.equals("claude")){c.setRequestProperty("x-api-key",key);c.setRequestProperty("anthropic-version","2023-06-01");}
            else c.setRequestProperty("x-goog-api-key",key);
            if(payload!=null){
                c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
                byte[] data=payload.getBytes(UTF_8);c.setFixedLengthStreamingMode(data.length);
                try(OutputStream out=c.getOutputStream()){
                    if(stopped||call.cancelled||!allowed(CHAT))throw new IOException();
                    out.write(data);
                }
            }
            int code=c.getResponseCode();
            if(code!=200)throw new HttpFailure(code);
            try(InputStream in=c.getInputStream()){
                String response=readText(in,400000);
                if(key.length()>=8&&response.contains(key))throw new IOException();
                return response;
            }
        }finally{call.connection=null;c.disconnect();}
    }
}
