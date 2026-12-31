package me.echodot.presence;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.widget.Toast;
import java.util.*;

/** Short-lived receiver. Keep the sender's temporary grant only until the private editor closes. */
public final class ShareInboxActivity extends PrivateActivity {
    private boolean launched;
    @Override protected int initialModules(){return NOTES|MEDIA;}
    @Override protected void onCreate(Bundle state){
        boolean ignore=shielding(this)||state!=null;
        if(ignore)setIntent(new Intent());
        super.onCreate(state);
        if(ignore)finish();
    }
    @Override protected void createPrivate(Bundle state){}
    private static String plain(Intent source,String key,int limit){
        CharSequence raw=source.getCharSequenceExtra(key);
        if(raw==null)return "";
        if(raw.length()>limit)throw new IllegalArgumentException();
        String value=raw.toString();
        if(value.indexOf(0)>=0||value.length()>limit||!java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(value))
            throw new IllegalArgumentException();
        return value;
    }
    private void accept(Set<Uri> output,Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null||
            uri.getAuthority().equals(getPackageName()+".update")||uri.toString().length()>4096||
            checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                !=PackageManager.PERMISSION_GRANTED)throw new IllegalArgumentException();
        output.add(uri);
        if(output.size()>RecordFiles.MAX_COUNT)throw new IllegalArgumentException();
    }
    @SuppressWarnings("deprecation")
    private Intent draft(Intent source){
        boolean multiple=Intent.ACTION_SEND_MULTIPLE.equals(source.getAction());
        if(!multiple&&!Intent.ACTION_SEND.equals(source.getAction()))throw new IllegalArgumentException();
        Set<Uri> uris=new LinkedHashSet<>();
        if(source.hasExtra(Intent.EXTRA_STREAM)){
            if(multiple){
                ArrayList<Uri> files=Build.VERSION.SDK_INT>=34?source.getParcelableArrayListExtra(Intent.EXTRA_STREAM,Uri.class)
                    :source.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if(files==null||files.size()>RecordFiles.MAX_COUNT)throw new IllegalArgumentException();
                for(Uri file:files)accept(uris,file);
            }else{
                Uri file=Build.VERSION.SDK_INT>=34?source.getParcelableExtra(Intent.EXTRA_STREAM,Uri.class)
                    :source.getParcelableExtra(Intent.EXTRA_STREAM);
                accept(uris,file);
            }
        }
        ClipData clip=source.getClipData();
        if(clip!=null){
            if(clip.getItemCount()>RecordFiles.MAX_COUNT)throw new IllegalArgumentException();
            for(int i=0;i<clip.getItemCount();i++){
                Uri item=clip.getItemAt(i).getUri();if(item!=null)accept(uris,item);
            }
        }
        if(uris.isEmpty())throw new IllegalArgumentException();
        // Do not forward an external Intent, action, component, ClipData, paths or grant flags.
        return new Intent(this,LifeActivity.class).putParcelableArrayListExtra("sharedFiles",new ArrayList<>(uris))
            .putExtra("sharedCaption",plain(source,Intent.EXTRA_TEXT,8192))
            .putExtra("sharedSubject",plain(source,Intent.EXTRA_SUBJECT,96));
    }
    @Override protected void resumePrivate(){
        if(launched||isFinishing())return;
        launched=true;
        try{
            Intent clean=draft(getIntent());setIntent(new Intent());startActivityForResult(clean,90);
        }catch(RuntimeException invalid){
            Toast.makeText(this,"未能读取分享。请一次选择最多 16 个已授权的文件，或在记录里手动添加。",Toast.LENGTH_LONG).show();
            finish();
        }
    }
    @Override protected void resultPrivate(int request,int result,Intent data){if(request==90)finish();}
}
