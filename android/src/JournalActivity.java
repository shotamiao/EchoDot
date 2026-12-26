package me.echodot.presence;

import android.app.Activity;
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

/** One bundled, offline document. It can only submit the operations listed here. */
public final class JournalActivity extends Activity {
    private static final String ORIGIN="https://journal.invalid/",ALIAS="EchoDot.Journal.Provider.10";
    private WebView web;
    // The calling LifeActivity owns this in-process draft. No bundle of conversation text.
    static final class Session extends Binder { volatile String state=""; }
    private Session session;
    private boolean companion;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean stopped;
    private volatile HttpsURLConnection active;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        Bundle extras=getIntent().getExtras();
        if(extras!=null && extras.getBinder("session") instanceof Session)
            session=(Session)extras.getBinder("session");
        companion=getIntent().getBooleanExtra("companion",false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        try{
            web=new WebView(this);web.setSaveEnabled(false);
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
                    if(!ORIGIN.equals(url)&&!"about:blank".equals(url)){v.stopLoading();finish();}
                }
            });
            web.addJavascriptInterface(new Port(),"Journal");
            android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
            frame.addView(web);
            frame.setOnApplyWindowInsetsListener((v,i)->{
                v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
                return i;
            });
            setContentView(frame);
            try(InputStream in=getResources().openRawResource(R.raw.studio)){
                web.loadDataWithBaseURL(ORIGIN,readText(in,1000000),"text/html","UTF-8",ORIGIN);
            }
        }catch(Exception e){
            android.widget.Toast.makeText(this,"请检查系统 WebView 组件。",android.widget.Toast.LENGTH_LONG).show();finish();
        }
    }
    @Override public void onBackPressed(){if(web!=null)web.evaluateJavascript("window.studioBack?studioBack():Journal.post('0|back')",null);else finish();}
    @Override public void onDestroy(){
        stopped=true;worker.shutdownNow();
        HttpsURLConnection c=active;if(c!=null)new Thread(c::disconnect).start();
        if(web!=null){web.removeJavascriptInterface("Journal");web.stopLoading();web.destroy();web=null;}
        super.onDestroy();
    }
    static String readText(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream stream=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){
            if(stream.size()+n>limit)throw new IOException();
            stream.write(buf,0,n);
        }
        return new String(stream.toByteArray(),UTF_8);
    }
    private final class Port {
        @JavascriptInterface public boolean openChat(){return companion;}
        @JavascriptInterface public String resumeChat(){return session==null?"":session.state;}
        @JavascriptInterface public void keepChat(String json){
            if(!stopped && session!=null && json!=null && json.length()<=160000)session.state=json;
        }
        @JavascriptInterface public void post(String raw){
            if(stopped||raw==null||raw.length()>500000)return;
            try{worker.execute(()->dispatch(raw));}catch(RejectedExecutionException ignored){}
        }
    }
    private void dispatch(String raw){
        String[] parts=raw.split("\\|",-1);
        if(parts.length<2||!parts[0].matches("[0-9]{1,9}")||parts.length>224||stopped)return;
        String op=parts[1],status="ok";
        StringBuilder result=new StringBuilder();
        try(LifeStore db=new LifeStore(getApplicationContext())){
            String[] a=new String[parts.length-2];
            for(int i=0;i<a.length;i++){
                a[i]=new String(LifeWire.unhex(parts[i+2]),UTF_8);
                if(a[i].indexOf(0)>=0)throw new IllegalArgumentException();
            }
            if(op.equals("back")||op.equals("open")){
                String id=op.equals("open")?a[0]:"";
                if(!id.isEmpty()&&!id.matches("[0-9a-f]{32}"))throw new IllegalArgumentException();
                runOnUiThread(()->{setResult(RESULT_OK,new Intent().putExtra("entry",id));finish();});return;
            }
            if(op.equals("ask")){
                String[] cfg=db.record("studioPrivate");
                if(a.length!=4||cfg==null||!a[0].equals(cfg[0])||!a[1].equals(cfg[1])||!a[2].equals(cfg[2]))throw new SecurityException();
                result.append('\n').append(LifeWire.hex(send(cfg,a[3]).getBytes(UTF_8)));
            }else if(op.equals("config")){
                if(a.length!=4||!a[3].matches("[!-~]{1,512}"))throw new SecurityException();
                endpoint(a);db.execute("studioConfig",a[0],a[1],a[2],seal(a));
            }else local(db,op,a,result);
        }catch(Exception e){status="ask".equals(op)?"network":"error";result.setLength(0);}
        final String js="answer("+org.json.JSONObject.quote(parts[0]+"\n"+status+result)+")";
        runOnUiThread(()->{if(!stopped&&web!=null)web.evaluateJavascript(js,null);});
    }
    static void local(LifeStore db,String op,String[] a,StringBuilder result){
        if(op.equals("batch")||op.equals("insert")){
            if(a.length==0||a.length%6!=0||a.length>222||op.equals("insert")&&a.length!=6)throw new IllegalArgumentException();
            db.atomic(()->{
                for(int i=0;i<a.length;i+=6)db.execute("studioInsert",Arrays.copyOfRange(a,i,i+6));
            });return;
        }
        final boolean write;
        switch(op){
            case "public":case "memory":case "entry":case "month":case "day":case "habits":case "ticks":case "notes":write=false;break;
            case "pin":case "edit":case "unpin":case "clear":case "forget":case "check":case "uncheck":case "archive":case "restore":write=true;break;
            default:throw new IllegalArgumentException();
        }
        String name="studio"+Character.toUpperCase(op.charAt(0))+op.substring(1);
        if(write){db.execute(name,a);return;}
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
    private static String endpoint(String[] a)throws Exception{
        String url=a[1].replace("{model}",a[2]);
        if(!a[0].matches("chat|claude|gemini")||!a[2].matches("[A-Za-z0-9._/+:~-]{1,120}")||
            !url.matches("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/[A-Za-z0-9._/:+~-]+")||url.length()>480)throw new SecurityException();
        return url;
    }
    private static java.security.Key wrapper(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return ks.getKey(ALIAS,null);
        if(!create)throw new SecurityException();
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static byte[] scope(String[] cfg){return (cfg[0]+"\n"+cfg[1]+"\n"+cfg[2]).getBytes(UTF_8);}
    private static String seal(String[] a)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,wrapper(true));
        c.updateAAD(scope(a));return LifeWire.hex(c.getIV())+LifeWire.hex(c.doFinal(a[3].getBytes(UTF_8)));
    }
    private String send(String[] cfg,String payload)throws Exception{
        URL url=new URL(endpoint(cfg));
        byte[] b=LifeWire.unhex(cfg[3]);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,wrapper(false),new GCMParameterSpec(128,b,0,12));cipher.updateAAD(scope(cfg));
        byte[] secret=cipher.doFinal(b,12,b.length-12);
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();active=c;
        try{
            if(stopped)throw new IOException();
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(65000);
            c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
            String key=new String(secret,UTF_8);
            if(cfg[0].equals("chat"))c.setRequestProperty("Authorization","Bearer "+key);
            else if(cfg[0].equals("claude")){c.setRequestProperty("x-api-key",key);c.setRequestProperty("anthropic-version","2023-06-01");}
            else c.setRequestProperty("x-goog-api-key",key);
            byte[] data=payload.getBytes(UTF_8);c.setFixedLengthStreamingMode(data.length);
            try(OutputStream out=c.getOutputStream()){out.write(data);}
            if(c.getResponseCode()!=200)throw new IOException();
            try(InputStream in=c.getInputStream()){return readText(in,400000);}
        }finally{Arrays.fill(secret,(byte)0);c.disconnect();active=null;}
    }
}
