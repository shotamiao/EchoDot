package me.echodot.presence;
import java.nio.file.*;
public class LifeWireTest {
    public static void main(String[] args)throws Exception{
        String token="1".repeat(64),key="2".repeat(64),op="4".repeat(32);
        LifeWire w=new LifeWire("https://unit.invalid|"+token+"|"+key);
        String text="74657374\tF09F8C8A";
        String sealed=w.seal(8,op,text);
        if(!w.open(8,op,sealed).equals(text)||sealed.contains(text))throw new AssertionError();
        try{w.open(9,op,sealed);throw new AssertionError();}catch(java.security.GeneralSecurityException ok){}
        try{w.open(8,op,sealed.substring(0,30)+"00ff"+sealed.substring(34));throw new AssertionError();}catch(java.security.GeneralSecurityException ok){}
        for(String bad:new String[]{"http://unit.invalid","https://user@unit.invalid","https://unit.invalid/path","https://unit.invalid?x"}){
            try{new LifeWire(bad+"|"+token+"|"+key);throw new AssertionError();}catch(IllegalArgumentException ok){}
        }
        if(args.length>0){
            String other=Files.readString(Path.of(args[0])).trim();
            if(!w.open(8,op,other).equals(text))throw new AssertionError();
        }
        Files.writeString(Path.of(".build/wire-java.txt"),w.vault+"\n"+sealed);
        System.out.println("Wire format and authenticated data verified");
    }
}
