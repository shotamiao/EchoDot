package me.echodot.presence;
import java.io.*;
import java.util.*;
public class FleetClient {
    public static void main(String[] args)throws Exception{
        BufferedReader input=new BufferedReader(new InputStreamReader(System.in));
        String code=Space.login("https://devices.shotamiao.online","Test!private9.Zebra_37+only".toCharArray(),"phone",false,true,(host,body)->{
            System.out.println(body);return input.readLine();
        });
        String[] fields=code.split("\\|");
        System.out.println(Space.sign(fields[1],fields[3],"fleet 14 0"));
        String snapshot=new String(Base64.getDecoder().decode(input.readLine()),"UTF-8");
        List<FleetData> rows=FleetData.parse(snapshot);
        if(!rows.get(1).text.equals("充电")||!rows.get(1).own||rows.get(0).level!=70||!rows.get(0).charging)throw new AssertionError();
        Map<Integer,Integer> flags=new HashMap<>();
        if(rows.get(1).trigger(flags))throw new AssertionError();
        FleetData low=new FleetData("2 phone 0 online 14 0 0 25 -");
        if(!low.trigger(flags)||low.trigger(flags)||!low.label(421).contains("离线"))throw new AssertionError();
        if(new FleetData("2 phone 0 online 30 1 0 25 -").trigger(flags)||!low.trigger(flags))throw new AssertionError();
        if(new FleetData("3 tablet 0 online 12 1 0 20 -").trigger(flags))throw new AssertionError();
        System.out.println("OK");
    }
}
