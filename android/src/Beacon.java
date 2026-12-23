package me.echodot.presence;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

public final class Beacon {
    static final int ABSENT=-2, CONNECTED=-1;
    static final int UPTIME=1, SCREEN=2, LOCK=4, CHARGE=16, FAST=32, LOW=64,
        LEFT=128, RIGHT=256, CASE=512, SYNC=1024, AUDIO=LEFT|RIGHT|CASE,
        POWER=CHARGE|FAST|LOW, ALL=UPTIME|SCREEN|LOCK|POWER|AUDIO|SYNC;
    // Net current into the battery in microamps, battery voltage in mV.
    static boolean fastRate(int microamps,int millivolts) {
        return microamps>0 && microamps<=30000000 && millivolts>=2000 && millivolts<=20000 &&
            (long)microamps*millivolts>=15000000000L;
    }
    static int partByCode(int code) {
        return code==0x010d?0:code==0x010e?1:-1;
    }
    static int partByText(String value) {
        if(value==null)return -1;
        switch(value.toLowerCase(java.util.Locale.ROOT)) {
            case "left":case "left bud":case "left ear":case "left earbud":case "left battery":
            case "左耳":case "左耳机":return 0;
            case "right":case "right bud":case "right ear":case "right earbud":case "right battery":
            case "右耳":case "右耳机":return 1;
            case "case":case "charging case":case "case battery":case "charging case battery":
            case "充电仓":case "充电盒":case "耳机盒":return 2;
            default:return -1;
        }
    }
    static final class Reading {
        int fields,locked=-1;
        long uptime=-1;
        String screen;
        boolean fast,sendPercent=true,away;
        String peer,alertKey,batteries;
        private String pct(int n){return n>=0 && n<=100?String.valueOf(n):"-";}
        String peerReport(boolean idle){
            int state="charging".equals(charge)?1:"full".equals(charge)?2:"plugged".equals(charge)?3:0;
            return pct(batteryPercent())+","+state+","+pct(headset)+","+pct(parts[0])+","+pct(parts[1])+","+pct(parts[2])+","+(idle?1:0);
        }
        final int[] parts={-1,-1,-1};
        boolean enabled(int field) {return (fields&field)!=0;}
        String details(boolean active) {
            StringBuilder v=new StringBuilder("v4");
            if(active) {
                if(enabled(UPTIME) && uptime>=0 && uptime<=999999999)v.append(";uptime=").append(uptime);
                if(enabled(SCREEN) && ("on".equals(screen)||"off".equals(screen)||"dim".equals(screen)))
                    v.append(";screen=").append(screen);
                if(enabled(LOCK) && (locked==1||locked==0))v.append(";locked=").append(locked);
                if(enabled(CHARGE) && charge!=null)v.append(";charge=").append(charge);
                if(enabled(LOW) && power!=null && Integer.parseInt(power.substring(0,power.indexOf(';')))<=20)
                    v.append(";low=1");
                if(enabled(FAST) && fast)v.append(";fast=1");
                String[] names={"left","right","case"};
                for(int i=0;i<3;i++)if(enabled(LEFT<<i) && parts[i]>=0 && parts[i]<=100)
                    v.append(';').append(names[i]).append('=').append(parts[i]);
            }
            if(enabled(SYNC))v.append(";sync=1");
            return v.toString();
        }
        private String power,charge;
        int batteryPercent(){return power==null?-1:Integer.parseInt(power.substring(0,power.indexOf(';')));}
        String chargeState(){return charge;}
        void clearPower() { power=null;charge=null;fast=false; }
        int headset=ABSENT;
        void power(int level,int scale,String state) {
            clearPower();
            if (!("battery".equals(state) || "charging".equals(state) || "plugged".equals(state)
                    || "full".equals(state) || "unknown".equals(state))) return;
            if (!"unknown".equals(state))charge=state;
            if (level<0 || scale<=0 || level>scale) return;
            int percent=(int)(100L*level/scale);
            if ("full".equals(state) && percent!=100) charge=state="plugged";
            power=percent+";"+state;
        }
        String summary() {
            String message=power==null || !sendPercent ? "" : "手机 "+power.substring(0,power.indexOf(';'))+"%";
            if (enabled(CHARGE) && "charging".equals(charge)) message+=message.isEmpty()?"充电中":" 充电中";
            if (headset>=CONNECTED && headset<=100)
                message+=(message.isEmpty() ? "" : " · ")+(headset==CONNECTED ? "耳机已连接" : "耳机 "+headset+"%");
            return message;
        }
    }
    private static final Pattern LABEL=Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} ._+#&()（）!·™®-]{0,47}");
    private static final Pattern BLOCKED=Pattern.compile("(?i)(?:\\s-\\s|www\\.|\\.(?:exe|apk|html?|pdf)$|[\\w-]+\\.(?:com|net|org|cn|io|online|dev)\\b)");
    private static final Pattern PLACEHOLDER=Pattern.compile(
        "(?i)(?:^|\\.)(?:example\\.(?:com|org|net)|example|invalid|test|localhost)$");
    static String label(String value) {
        if (value == null || value.length()>96) return "";
        String text=Normalizer.normalize(value.trim(), Normalizer.Form.NFC);
        return LABEL.matcher(text).matches() && !BLOCKED.matcher(text).find() ? text : "";
    }
    static String normalize(String value) {
        String url = value.trim().replaceFirst("/+$", "");
        if (url.isEmpty()) return "";
        if (!url.contains("://")) url = "https://" + url;
        if (url.length() > 253 || !url.matches("(?i)https://[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")) return "";
        String host=url.substring(8);
        return PLACEHOLDER.matcher(host).find() ? "" : "https://" + host;
    }

    static boolean validKey(String key) {
        return key.matches("[A-Za-z0-9_-]{24}");
    }

    static int post(String base, String key, boolean active) {
        return post(base,key,active,"");
    }

    static int post(String base, String key, boolean active, String app) {
        return post(base,key,active,app,null);
    }

    static int post(String base, String key, boolean active, String app, Reading reading) {
        base=normalize(base);
        if (base.isEmpty() || !validKey(key)) return -1;
        byte[] body=(active && (reading==null || !reading.away) ? label(app) : "").getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection)new URL(base + (active ? "/v1/heartbeat" : "/v1/offline")).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod("POST");
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("User-Agent", "EchoDot/0.10");
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            c.setRequestProperty("X-EchoDot-Details",reading==null?"v4":reading.details(active));
            if (active && reading!=null) {
                if(reading.alertKey!=null)c.setRequestProperty("X-EchoDot-Alerts",reading.alertKey);
                if(reading.away)c.setRequestProperty("X-EchoDot-Away","1");
                if(reading.peer!=null)c.setRequestProperty("X-EchoDot-Peer",reading.peer);
                if (reading.sendPercent && reading.power!=null)
                    c.setRequestProperty("X-EchoDot-Power",reading.power.substring(0,reading.power.indexOf(';'))+";unknown");
                if (reading.headset>=CONNECTED && reading.headset<=100)
                    c.setRequestProperty("X-EchoDot-Headset",reading.headset==CONNECTED ? "connected" : Integer.toString(reading.headset));
            }
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            try (java.io.OutputStream stream=c.getOutputStream()) {
                if (body.length>0) stream.write(body);
            }
            int status=c.getResponseCode();
            if(active && status==204 && reading!=null && reading.alertKey!=null)
                reading.batteries=c.getHeaderField("X-EchoDot-Batteries");
            return status;
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
