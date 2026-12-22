package me.echodot.presence;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.*;
import java.util.Collections;

final class AppPortrait {
    static final int SIDE=192;
    static final String[] NAMES={"小铃","橘铃狐","草莓兔","月音猫","薄荷猫"};
    private static final int[] FACES={R.drawable.echo_suzu,R.drawable.echo_fox,R.drawable.echo_bunny,R.drawable.echo_night,R.drawable.echo_cat};
    static Bitmap face(Context c,int id){
        return BitmapFactory.decodeResource(c.getResources(),FACES[id]);
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("portrait",Context.MODE_PRIVATE);}
    private static int preset(Context c){
        int id=prefs(c).getInt("face",0);
        return id>=0 && id<FACES.length?id:0;
    }
    static int selected(Context c){return custom(c)?-1:preset(c);}
    static boolean choose(Context c,int id){
        if(id<0 || id>=FACES.length || !prefs(c).edit().putInt("face",id).commit())return false;
        file(c).delete();
        return !custom(c);
    }
    private static final String ID="echodot.custom.home";
    private static AtomicFile file(Context c){
        return new AtomicFile(new File(c.getFilesDir(),"portrait-v1.png"));
    }
    static boolean custom(Context c){return file(c).getBaseFile().exists();}
    static Bitmap read(Context c){
        try(FileInputStream in=file(c).openRead()){
            Bitmap bitmap=BitmapFactory.decodeStream(in);
            if(bitmap!=null && bitmap.getWidth()==SIDE && bitmap.getHeight()==SIDE)return bitmap;
        }catch(IOException ignored){}
        return face(c,preset(c));
    }
    static Bitmap crop(Bitmap source,int orientation){
        int w=source.getWidth(),h=source.getHeight();
        Bitmap dest=Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(dest);canvas.drawColor(0xff0a5769);
        canvas.translate(SIDE/2f,SIDE/2f);
        switch(orientation){
            case 2:canvas.scale(-1,1);break;
            case 3:canvas.rotate(180);break;
            case 4:canvas.scale(1,-1);break;
            case 5:canvas.rotate(90);canvas.scale(1,-1);break;
            case 6:canvas.rotate(90);break;
            case 7:canvas.rotate(90);canvas.scale(-1,1);break;
            case 8:canvas.rotate(-90);break;
        }
        float scale=(float)SIDE/Math.min(w,h);
        canvas.drawBitmap(source,null,new RectF(-w*scale/2,-h*scale/2,w*scale/2,h*scale/2),
            new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));
        return dest;
    }
    // Decode a bounded sample from the selected document. Never retain URI access.
    static Bitmap decode(Context c,Uri uri)throws IOException{
        if(!"content".equals(uri.getScheme()))throw new IOException();
        BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
        ContentResolver resolver=c.getContentResolver();
        try(InputStream in=resolver.openInputStream(uri)){BitmapFactory.decodeStream(in,null,opt);}
        int w=opt.outWidth,h=opt.outHeight;
        if(w<=0 || h<=0 || (long)w*h>50000000L || Math.max(w,h)>16384 ||
            !("image/png".equals(opt.outMimeType)||"image/jpeg".equals(opt.outMimeType)))throw new IOException();
        int orientation=1;
        if("image/jpeg".equals(opt.outMimeType))try(InputStream in=resolver.openInputStream(uri)){
            if(in!=null)orientation=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
        }catch(IOException ignored){}
        opt.inJustDecodeBounds=false;opt.inSampleSize=1;
        while(Math.max(w,h)/opt.inSampleSize>1024)opt.inSampleSize*=2;
        try(InputStream in=resolver.openInputStream(uri)){
            Bitmap src=BitmapFactory.decodeStream(in,null,opt);
            if(src==null)throw new IOException();
            try{return crop(src,orientation);}finally{src.recycle();}
        }
    }
    static Bitmap rounded(Bitmap image,int size){
        Bitmap result=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(result);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        BitmapShader shader=new BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        Matrix m=new Matrix();m.setScale((float)size/image.getWidth(),(float)size/image.getHeight());
        shader.setLocalMatrix(m);p.setShader(shader);
        c.drawRoundRect(0,0,size,size,size*.28f,size*.28f,p);
        return result;
    }
    static boolean save(Context c,Bitmap picture){
        AtomicFile target=file(c);
        if(picture==null)return choose(c,0);
        if(picture.getWidth()!=SIDE || picture.getHeight()!=SIDE)return false;
        FileOutputStream out=null;
        try{
            out=target.startWrite();
            if(!picture.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException();
            target.finishWrite(out);return true;
        }catch(IOException|RuntimeException error){if(out!=null)target.failWrite(out);return false;}
    }
    private static ShortcutInfo shortcut(Context c){
        return new ShortcutInfo.Builder(c,ID).setShortLabel("EchoDot")
            .setIcon(Icon.createWithBitmap(rounded(read(c),SIDE)))
            .setIntent(new Intent(c,MainActivity.class).setAction(Intent.ACTION_MAIN)).build();
    }
    static boolean pin(Activity a){
        try{
            ShortcutManager manager=a.getSystemService(ShortcutManager.class);
            if(manager==null || !manager.isRequestPinShortcutSupported())return false;
            return manager.requestPinShortcut(shortcut(a),null);
        }catch(RuntimeException denied){return false;}
    }
    static void refresh(Context c){
        DeskWidget.refresh(c,true);
        try{
            ShortcutManager manager=c.getSystemService(ShortcutManager.class);
            if(manager!=null)for(ShortcutInfo entry:manager.getPinnedShortcuts()){
                if(entry.getId().equals(ID)){
                    manager.updateShortcuts(Collections.singletonList(shortcut(c)));break;
                }
            }
        }catch(RuntimeException ignored){}
    }
}
