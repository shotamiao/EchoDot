package me.echodot.presence;

import java.net.URI;

/** Validates the destination before resolving any saved credential. */
final class ProfileRoutes {
    static final class Stale extends SecurityException {}
    static final class NoList extends SecurityException {}

    // Private row: protocol, endpoint template, model, sealed key, revision, active.
    static void checkSend(String[] row,String[] args){
        if(args.length!=7||row==null||!row[4].equals(args[1])||
           !("1".equals(args[2])||"0".equals(args[2])&&"1".equals(row[5])))throw new Stale();
        for(int i=0;i<3;i++)if(!row[i].equals(args[i+3]))throw new Stale();
        endpoint(row);
    }
    static void checkKeyScope(String[] row,String[] next){
        if(row==null||!row[0].equals(next[0])||!row[1].equals(next[1]))throw new Stale();
    }
    static String endpoint(String[] cfg){
        String template=cfg[1],model=cfg[2];
        if(!cfg[0].matches("chat|claude|gemini")||!model.matches("[A-Za-z0-9._/+:~-]{1,120}")||
           !template.matches("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/.*")||
           (template.contains("{model}")&&!cfg[0].equals("gemini")))throw new SecurityException();
        // Gemini addresses the model in the path, never in the request body.
        if(cfg[0].equals("gemini")&&(template.contains("{model}")?
            template.indexOf("{model}")!=template.lastIndexOf("{model}"):
            !template.endsWith("/models/"+model+":generateContent")))throw new Stale();
        String url=template.replace("{model}",model);
        if(url.length()>480||!url.matches("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/[A-Za-z0-9._/:+~-]+"))
            throw new SecurityException();
        URI uri=URI.create(url);
        if(uri.getHost()==null||uri.getPort()==0||uri.getPort()>65535||
           !uri.normalize().equals(uri))throw new SecurityException();
        return url;
    }
    // Follow windows/model-profiles.h for standard paths. Never guess a custom route.
    static String models(String[] cfg){
        String url=endpoint(cfg);
        String suffix=cfg[0].equals("gemini")?"/models/"+cfg[2]+":generateContent":
            cfg[0].equals("claude")?"/messages":"/chat/completions";
        if(!url.endsWith(suffix))throw new NoList();
        return url.substring(0,url.length()-suffix.length())+"/models";
    }
}
