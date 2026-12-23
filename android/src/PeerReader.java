package me.echodot.presence;

import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

// User-initiated, read-only requests. No persisted tokens, background polls or redirects.
final class PeerReader {
    static String fetch(String host,String key){
        String base=Beacon.normalize(host);
        if(base.isEmpty() || !key.matches("[A-Za-z0-9_-]{43}"))return "请检查服务地址和 43 位互联只读密钥";
        HttpsURLConnection c=null;
        try{
            c=(HttpsURLConnection)new URL(base+"/v1/peers").openConnection();
            c.setConnectTimeout(5500);c.setReadTimeout(5500);
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setRequestProperty("Authorization","Bearer "+key);
            c.setRequestProperty("User-Agent","EchoDot/0.10");
            int code=c.getResponseCode();
            if(code==401)return "互联密钥无效";
            if(code==404)return "服务端尚未开启 v0.5 设备互联";
            if(code!=200)return "服务暂时不可用";
            try(InputStream in=c.getInputStream()){
                byte[] bytes=new byte[16385];
                int count=0;
                while(count<bytes.length){
                    int n=in.read(bytes,count,bytes.length-count);
                    if(n<0)break;
                    count+=n;
                }
                if(count<bytes.length){
                    String data=new String(bytes,0,count,StandardCharsets.UTF_8);
                    if(valid(data))return data;
                }
            }
            return "互联响应格式不正确";
        }catch(Exception ignored){return "未能连接服务，请检查网络";}
        finally{if(c!=null)c.disconnect();}
    }
    static boolean valid(String body){
        String[] rows=body.split("\n",-1);
        if(rows.length>33 || !rows[0].equals("ED5"))return false;
        for(int i=1;i<rows.length;i++){
            String[] f=rows[i].split("\t",-1);
            if(f.length!=5 || !f[0].matches("[\\p{L}\\p{M}\\p{N} ._+()（）·-]{1,24}") ||
                !f[1].matches("windows|android") || !f[2].matches("未连接|在线|暂离") ||
                !f[3].matches("[\\p{L}0-9% ·]{1,96}") || !f[4].matches("[0-9]|[1-5][0-9]|60") ||
                f[2].equals("未连接")!=f[4].equals("0"))return false;
        }
        return true;
    }
}
