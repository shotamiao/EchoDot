package me.echodot.presence;

import java.io.IOException;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// Kept free of Android dependencies for protocol and alert tests on the JVM.
final class FleetData {
    final int id,level,age,limit,ttl;
    final String name,text;
    final boolean own,online,charging;
    FleetData(String line)throws IOException{
        if(!line.matches("[1-9]\\d{0,7} [a-z]{5,7} [01] (online|offline) (-|100|\\d{1,2}) [01-] (-1|\\d{1,9}) (100|\\d{1,2}) (-|(?:[0-9a-f]{2}){1,240})"))throw new IOException();
        String[] f=line.split(" ");
        int i=Arrays.asList(Space.TYPES).indexOf(f[1]);if(i<0)throw new IOException();
        ttl=i<2?420:150;id=Integer.parseInt(f[0]);name=Space.NAMES[i]+" "+id;
        own=f[2].equals("1");online=f[3].equals("online");
        level=f[4].equals("-")?-1:Integer.parseInt(f[4]);charging=f[5].equals("1");
        age=Integer.parseInt(f[6]);limit=Integer.parseInt(f[7]);
        text=f[8].equals("-")?"":new String(LifeWire.unhex(f[8]),UTF_8);
        if((level<0)!=f[5].equals("-")||!online&&level>=0||online&&(age<0||age>=ttl)||text.length()>80||text.matches("(?s).*[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}].*"))throw new IOException();
    }
    static List<FleetData> parse(String body)throws IOException{
        String[] lines=body.split("\n");
        if(!lines[0].equals("F1")||lines.length>33)throw new IOException();
        List<FleetData> rows=new ArrayList<>();int self=0;
        for(int i=1;i<lines.length;i++){
            FleetData row=new FleetData(lines[i]);if(row.own)self++;
            rows.add(row);
        }
        if(self!=1)throw new IOException();
        return rows;
    }
    boolean trigger(Map<Integer,Integer> states){
        if(own)return false;
        if(limit==0||level>=limit+5||level==100||!Integer.valueOf(limit).equals(states.get(id)))states.remove(id);
        if(limit==0||!online||charging||level<0||level>=limit||states.containsKey(id))return false;
        states.put(id,limit);return true;
    }
    String label(long elapsed){
        boolean fresh=online&&age+elapsed<ttl;
        String when=age<0?"尚未上报":age+elapsed<60?"刚刚更新":(age+elapsed)/60+" 分钟前";
        return name+(own?" · 本机":"")+"    "+(fresh?"在线":"离线")+
            (fresh&&level>=0?"   "+level+"%"+(charging?" · 已接电源":""):"")+"\n"+when+
            (limit==0?" · 提醒已关闭":" · 低于 "+limit+"% 提醒");
    }
}
