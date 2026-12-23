package me.echodot.presence;
import java.io.*;
public class SpaceClient {
    public static void main(String[] args)throws Exception{
        for(int n:new int[]{24,32,48})for(int i=0;i<50;i++){
            String s=Space.generate(n);
            if(s.length()!=n||!s.matches(".*[0-9].*")||!s.matches(".*[A-Z].*")||!s.matches(".*[a-z].*")||!s.matches(".*[^a-zA-Z0-9].*"))throw new AssertionError();
        }
        BufferedReader input=new BufferedReader(new InputStreamReader(System.in));
        String code=Space.login("https://unit.invalid","Test!private9.Zebra_37+only".toCharArray(),"phone",true,true,(origin,body)->{
            System.out.println(body);return input.readLine();
        });
        LifeWire wire=new LifeWire(code);
        String[] fields=code.split("\\|");
        System.out.println(Space.sign(fields[1],fields[3],"sync\n0"));
        if(!wire.open(1,"1".repeat(32),input.readLine()).equals("ABCDEF0123456789"))throw new AssertionError();
        System.out.println(Space.sign(fields[1],fields[3],"list"));
        System.out.println(Space.sign(fields[1],fields[3],"logout"));
        System.out.println(Space.sign(fields[1],fields[3],"list"));
    }
}
