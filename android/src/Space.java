package me.echodot.presence;

import java.io.*;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;

// Common transport. Registration is local to the private service. Never send
// the password, key-encryption key, recovery key or device private key.
final class Space {
    static final String[] TYPES={"phone","tablet","windows","desktop","laptop"};
    static final String[] NAMES={"手机","平板","Windows 电脑","台式机","笔记本"};
    static final SecureRandom RNG=new SecureRandom();
    static String generate(int n){
        if(n!=24&&n!=32&&n!=48)throw new IllegalArgumentException();
        String abc="ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#$%+-_";
        for(;;){
            StringBuilder s=new StringBuilder();int groups=0;
            for(int i=0;i<n;i++){
                int p=RNG.nextInt(64);groups|=p<24?1:p<48?2:p<56?4:8;
                s.append(abc.charAt(p));
            }
            if(groups==15)return s.toString();
        }
    }
    static byte[] mac(byte[] key,String text)throws GeneralSecurityException{
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));
        return m.doFinal(text.getBytes(US_ASCII));
    }
    static byte[] master(String host,String salt,char[] password)throws Exception{
        byte[] address=host.getBytes(US_ASCII);
        byte[] raw=Arrays.copyOf(LifeWire.unhex(salt),32+address.length);
        System.arraycopy(address,0,raw,32,address.length);
        PBEKeySpec k=new PBEKeySpec(password,raw,600000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(k).getEncoded();}
        finally{k.clearPassword();}
    }
    interface Post {String request(String host,String body)throws Exception;}
    static String login(String host,char[] password,String kind,boolean sync,boolean power,Post post)throws Exception{
        byte[] root=null;
        try{
            if(!host.matches("https://[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}")||host.length()>238||
               !Arrays.asList(TYPES).contains(kind))throw new IllegalArgumentException();
            String hello=post.request(host,"hello");
            if(!hello.matches("[0-9a-f]{64} [0-9a-f]{64}"))throw new IOException();
            root=master(host,hello.substring(0,64),password);
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));KeyPair pair=gen.generateKeyPair();
            ECPublicKey pk=(ECPublicKey)pair.getPublic();
            String pub=String.format(Locale.ROOT,"%064x%064x",pk.getW().getAffineX(),pk.getW().getAffineY());
            String request=hello.substring(65)+" "+kind+" "+pub+(sync?"":" view");
            String data=post.request(host,"login "+request+" "+LifeWire.hex(mac(mac(root,"auth"),request)));
            String[] reply=data.split(" ",-1);
            if(reply.length!=3||!reply[0].equals(LifeWire.hex(MessageDigest.getInstance("SHA-256").digest(LifeWire.unhex(pub)))))throw new IOException();
            String key=sync?new LifeWire(mac(root,"wrap")).open(0,"password",reply[1]):LifeWire.hex(new byte[32]);
            String code=host+"|"+reply[0]+"|"+key+"|"+LifeWire.hex(pair.getPrivate().getEncoded())+"|"+(power?"1":"0");
            LifeWire check=new LifeWire(code);
            if(sync&&!check.vault.equals(reply[2]))throw new SecurityException();
            return code;
        }finally{Arrays.fill(password,'\0');if(root!=null)Arrays.fill(root,(byte)0);}
    }
    static String sign(String id,String privateHex,String body)throws Exception{
        byte[] random=new byte[16];RNG.nextBytes(random);
        String meta=System.currentTimeMillis()/1000+" "+LifeWire.hex(random);
        byte[] priv=LifeWire.unhex(privateHex);
        try{
            Signature sig=Signature.getInstance("SHA256withECDSA");
            sig.initSign(KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(priv)));
            sig.update(("ED9 "+meta+"\n").getBytes(US_ASCII));sig.update(body.getBytes(US_ASCII));
            return "ED9 "+id+" "+meta+" "+LifeWire.hex(sig.sign());
        }finally{Arrays.fill(priv,(byte)0);}
    }
    static String display(String body)throws IOException{
        String[] lines=body.split("\n");
        if(!lines[0].equals("ED9")||lines.length>33)throw new IOException();
        StringBuilder out=new StringBuilder();
        for(int i=1;i<lines.length;i++){
            String[] a=lines[i].split(" ");
            if(a.length!=6||!lines[i].matches("[a-z]+ [0-9]+ (online|offline) [-0-9]+ [01-] [-0-9]+"))throw new IOException();
            int j=Arrays.asList(TYPES).indexOf(a[0]);if(j<0)throw new IOException();
            out.append(NAMES[j]).append(" ").append(a[1]).append("   ·   ").append(a[2].equals("online")?"在线":"离线");
            if(!a[3].equals("-"))out.append("    ").append(a[3]).append("%").append(a[4].equals("1")?" 充电中":"");
            if(!a[5].equals("-")){
                long sec=Long.parseLong(a[5]);
                out.append("\n").append(sec<60?"刚刚":sec<3600?sec/60+" 分钟前":sec<86400?sec/3600+" 小时前":sec/86400+" 天前").append("更新");
            }
            out.append("\n\n");
        }
        return out.toString().trim();
    }
}
