package me.echodot.presence;
import java.io.*;
import java.net.URL;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import javax.net.ssl.HttpsURLConnection;
import static java.nio.charset.StandardCharsets.US_ASCII;

final class LifeWire {
    final String host,vault;
    String deviceKey;
    boolean power;
    private final String token;
    private final java.security.Key key;
    private LifeWire(java.security.Key local){key=local;host=vault=token="";}
    static LifeWire localBackup(java.security.Key key){return new LifeWire(key);}
    static final int LIMIT=1060000;
    LifeWire(byte[] recovery){
        if(recovery.length!=32)throw new IllegalArgumentException();
        key=new SecretKeySpec(recovery,"AES");host=vault=token="";
    }
    LifeWire(String code)throws GeneralSecurityException{
        String[] p=code.split("\\|",-1);
        if((p.length!=3&&p.length!=5)||p[0].length()>238||!p[0].matches("https://[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}")||
            !p[1].matches("[a-f0-9]{64}")||!p[2].matches("[a-f0-9]{64}")||p[1].equals(p[2]))throw new IllegalArgumentException();
        if(p.length==5){
            if(!p[3].matches("[a-f0-9]{64,1024}")||!p[4].matches("[01]"))throw new IllegalArgumentException();
            deviceKey=p[3];power=p[4].equals("1");
        }
        host=p[0];token=p[1];key=new SecretKeySpec(unhex(p[2]),"AES");
        vault=hex(MessageDigest.getInstance("SHA-256").digest(p[2].getBytes(US_ASCII)));
    }
    static String hex(byte[] data){
        char[] out=new char[data.length*2];int i=0;
        for(byte b:data){out[i++]=Character.forDigit((b>>4)&15,16);out[i++]=Character.forDigit(b&15,16);}
        return new String(out);
    }
    static byte[] unhex(String s){
        if((s.length()&1)!=0)throw new IllegalArgumentException();
        byte[] b=new byte[s.length()/2];
        for(int i=0;i<b.length;i++){
            int a=Character.digit(s.charAt(i*2),16),d=Character.digit(s.charAt(i*2+1),16);
            if(a<0||d<0)throw new IllegalArgumentException();
            b[i]=(byte)(a*16+d);
        }
        return b;
    }
    private byte[] aad(long seq,String op){return ("ED8\n"+seq+"\n"+op).getBytes(US_ASCII);}
    String seal(long seq,String op,String text)throws GeneralSecurityException{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);c.updateAAD(aad(seq,op));
        if(c.getIV().length!=12)throw new GeneralSecurityException();
        return hex(c.getIV())+hex(c.doFinal(text.getBytes(US_ASCII)));
    }
    String open(long seq,String op,String text)throws GeneralSecurityException{
        if(text.length()<58||text.length()>131128)throw new GeneralSecurityException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        byte[] raw=unhex(text);
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,raw,0,12));c.updateAAD(aad(seq,op));
        return new String(c.doFinal(raw,12,raw.length-12),US_ASCII);
    }
    String exchange(String body)throws Exception{
        if(deviceKey!=null)return signed("sync\n"+body);
        return post(host,body,"Bearer "+token,vault);
    }
    String signed(String body)throws Exception{
        if(deviceKey==null)throw new SecurityException();
        return post(host,body,Space.sign(token,deviceKey,body),null);
    }
    static String post(String host,String body,String authorization,String vault)throws IOException{
        HttpsURLConnection conn=(HttpsURLConnection)new URL(host+(vault==null?"/api/space":"/api/sync")).openConnection();
        try{
            conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);conn.setConnectTimeout(7000);conn.setReadTimeout(13000);
            conn.setRequestMethod("POST");conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type","text/plain");if(authorization!=null)conn.setRequestProperty("Authorization",authorization);
            if(vault!=null)conn.setRequestProperty("X-Echo-Vault",vault);
            conn.setFixedLengthStreamingMode(body.length());
            try(OutputStream out=conn.getOutputStream()){out.write(body.getBytes(US_ASCII));}
            int code=conn.getResponseCode();
            if(code==429)throw new IOException("rate");
            if(code==403||code==409)throw new SecurityException();
            if(code!=200)throw new IOException();
            try(InputStream in=conn.getInputStream()){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] block=new byte[8192];int n;
                while((n=in.read(block))!=-1){if(n+bytes.size()>LIMIT)throw new IOException();bytes.write(block,0,n);}
                return new String(bytes.toByteArray(),US_ASCII);
            }
        }finally{conn.disconnect();}
    }
}
