package me.echodot.presence;
public final class ProfileRoutesTest {
    private static void blocked(Runnable action){
        try{action.run();}catch(SecurityException e){return;}
        throw new AssertionError("unexpectedly accepted");
    }
    public static void main(String[] args){
        String root="https://a.invalid:8443/proxy/v1";
        String[] row={"chat",root+"/chat/completions","same","sealed","v1","1"};
        String[] chat={"a","v1","0","chat",row[1],"same","{}"};
        ProfileRoutes.checkSend(row,chat);
        assert ProfileRoutes.models(row).equals(root+"/models");
        assert ProfileRoutes.models(new String[]{"claude",root+"/messages","x"}).equals(root+"/models");
        assert ProfileRoutes.models(new String[]{"gemini",root+"/models/{model}:generateContent","x"}).equals(root+"/models");
        blocked(()->ProfileRoutes.models(new String[]{"chat",root+"/custom","x"}));
        blocked(()->ProfileRoutes.endpoint(new String[]{"gemini","https://{model}.invalid/x","other"}));
        blocked(()->ProfileRoutes.endpoint(new String[]{"chat",root+"/../admin","x"}));
        blocked(()->ProfileRoutes.endpoint(new String[]{"chat","http://a.invalid/user","x"}));
        blocked(()->ProfileRoutes.endpoint(new String[]{"chat",root+"/a?key=1","x"}));
        blocked(()->ProfileRoutes.checkSend(null,chat));
        row[5]="0";blocked(()->ProfileRoutes.checkSend(row,chat));
        chat[2]="1";ProfileRoutes.checkSend(row,chat);
        chat[1]="v2";blocked(()->ProfileRoutes.checkSend(row,chat));
        chat[1]="v1";chat[4]=root+"/other";blocked(()->ProfileRoutes.checkSend(row,chat));
        blocked(()->ProfileRoutes.checkKeyScope(row,new String[]{"claude",row[1],row[2]}));
        blocked(()->ProfileRoutes.checkKeyScope(row,new String[]{"chat",root+"/other",row[2]}));
        ProfileRoutes.checkKeyScope(row,new String[]{"chat",row[1],"different"});
        System.out.println("Native route, revision, key scope and discovery checks OK");
    }
}
