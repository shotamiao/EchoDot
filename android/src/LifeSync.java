package me.echodot.presence;

import android.database.Cursor;
import android.security.keystore.*;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.US_ASCII;

// The local wrapping key never leaves Android Keystore. Only the sealed pairing
// string is stored alongside the cursor, outside the portable settings and ED1.
final class LifeSync {
    private static final String ALIAS="EchoDot.private.life.8";
    private static Key wrapper(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return store.getKey(ALIAS,null);
        if(!create)throw new GeneralSecurityException();
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return gen.generateKey();
    }
    static void pair(LifeStore db,String code)throws Exception{pair(db,code,true);}
    static void pair(LifeStore db,String code,boolean sync)throws Exception{
        LifeWire wire=new LifeWire(code);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,wrapper(true));
        String sealed=LifeWire.hex(c.getIV())+LifeWire.hex(c.doFinal(code.getBytes(US_ASCII)));
        db.atomic(()->{
            if(wire.deviceKey!=null)db.execute("spacePut",sealed);
            if(!sync)return;
            String prior=db.record("state")[0];
            if(prior.isEmpty()){db.execute("pair",wire.vault);db.execute("includeAll");}
            else if(!prior.equals(wire.vault))throw new SecurityException();
            db.execute("remember",sealed);
        });
    }
    static LifeWire unlock(String sealed)throws Exception{
        byte[] raw=LifeWire.unhex(sealed);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,wrapper(false),new GCMParameterSpec(128,raw,0,12));
        byte[] decoded=c.doFinal(raw,12,raw.length-12);
        try{return new LifeWire(new String(decoded,US_ASCII));}finally{Arrays.fill(decoded,(byte)0);}
    }
    static void disconnect(LifeStore db,boolean reset){
        db.atomic(()->{
            db.execute("forget");db.execute("spaceOut");
            if(reset){db.execute("resetQueue");db.execute("resetVault");}
        });
        try{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);k.deleteEntry(ALIAS);}catch(Exception ignored){}
    }
    static final class Batch {
        final long cursor;
        final List<String> sent=new ArrayList<>(),ops=new ArrayList<>(),events=new ArrayList<>();
        final LifeWire wire;
        final String body;
        boolean pull;
        Batch(LifeStore db,LifeWire w)throws Exception{
            wire=w;
            String[] state=db.record("state");
            if(!state[0].equals(w.vault))throw new SecurityException();
            cursor=Long.parseLong(state[1]);
            StringBuilder text=new StringBuilder(state[1]);
            try(Cursor c=db.read("out")){
                while(c.moveToNext()){
                    String op=c.getString(0);sent.add(op);
                    text.append('\n').append(op).append(' ').append(w.seal(cursor+sent.size(),op,c.getString(1)));
                }
            }
            body=text.toString();
        }
        void parse(String response)throws Exception{
            if(response.equals("A "+(cursor+sent.size())))return;
            String[] lines=response.split("\n",-1);
            if(lines.length<2||lines.length>9||!lines[0].equals("P "+(cursor+lines.length-1)))throw new IOException();
            pull=true;
            for(int i=1;i<lines.length;i++){
                String line=lines[i],op=line.substring(0,32);
                if(!op.matches("[0-9a-f]{32}")||line.charAt(32)!=' '||ops.contains(op))throw new IOException();
                ops.add(op);events.add(wire.open(cursor+i,op,line.substring(33)));
            }
        }
        void apply(LifeStore db){
            db.atomic(()->{
                String[] state=db.record("state");
                if(!state[0].equals(wire.vault)||Long.parseLong(state[1])!=cursor)throw new SecurityException();
                if(!pull)for(String op:sent)db.execute("ack",op);
                else for(int i=0;i<ops.size();i++){
                    String op=ops.get(i);
                    if(db.record("ours",op)[0].equals("1"))db.execute("ack",op);
                    else try{db.receive(events.get(i));}catch(IOException e){throw new IllegalStateException();}
                }
                db.execute("advance",""+(cursor+(pull?ops.size():sent.size())));
            });
        }
    }
    static Batch send(LifeStore db,String sealed)throws Exception{
        Batch b=new Batch(db,unlock(sealed));
        b.parse(b.wire.exchange(b.body));return b;
    }
}
