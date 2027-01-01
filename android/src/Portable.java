package me.echodot.presence;

final class Portable {
    static final int VERSION_MAJOR=0,VERSION_MINOR=15;
    final int theme,range,mode;
    final String rules;
    Portable(int theme,int range,int mode,String rules){
        this.theme=theme;this.range=range;this.mode=mode;this.rules=rules;
    }
    String encode(){
        return "EchoDot/6|"+theme+"|"+range+"|"+mode+"\n"+rules.replace("\r\n","\n");
    }
    static Portable decode(String raw){
        if(raw==null || raw.length()>2200)return null;
        String[] parts=raw.replace("\r\n","\n").split("\n",2);
        if(parts.length!=2 || !parts[0].matches("EchoDot/6\\|[012]\\|(7|30)\\|[0-3]"))return null;
        String rules=parts[1];
        if(rules.replace("\n","\r\n").length()>2048 || AppPolicy.parse(rules)==null)return null;
        for(int i=0;i<rules.length();i++)if(rules.charAt(i)<32 && rules.charAt(i)!='\n')return null;
        String[] h=parts[0].split("\\|");
        return new Portable(Integer.parseInt(h[1]),Integer.parseInt(h[2]),Integer.parseInt(h[3]),rules);
    }
    static int event(int[] state,int level,int charge){
        if(level<0||level>100||charge<0||charge>3)return 0;
        int old=state[0];
        if(level==100||charge==2)state[0]=2;
        else if(level<=20 && charge==0)state[0]=1;
        else if((old==1 && level>=25) || (old==2 && level<=95))state[0]=0;
        return old==state[0]?0:state[0];
    }
    static boolean newer(String tag){
        if(tag==null || !tag.matches("v(0|[1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})"))return false;
        String[] parts=tag.substring(1).split("\\.");
        int major=Integer.parseInt(parts[0]),minor=Integer.parseInt(parts[1]);
        return major>VERSION_MAJOR || major==VERSION_MAJOR && minor>VERSION_MINOR;
    }
}
