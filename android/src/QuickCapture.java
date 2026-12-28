package me.echodot.presence;

import java.util.ArrayList;
import java.util.List;

final class QuickCapture {
    private static final java.util.regex.Pattern EDGES=java.util.regex.Pattern.compile("^[\\s\\p{Z}\uFEFF]+|[\\s\\p{Z}\uFEFF]+$");
    // Ported from Mindwtr splitQuickAddBulkLines (AGPL-3.0-only).
    // See THIRD_PARTY.md and licenses/Mindwtr.txt. Keep paragraphs together.
    static List<String> lines(String input){
        String normalized=input.replace("\r\n","\n").replace('\r','\n');
        List<String> lines=new ArrayList<>();
        for(String line:normalized.split("\n")){
            String trimmed=EDGES.matcher(line).replaceAll("");
            if(!trimmed.isEmpty())lines.add(trimmed);
        }
        if(!lines.isEmpty()&&java.util.regex.Pattern.compile("\n[ \t]*\n").matcher(normalized).find()){
            String paragraph=String.join(" ",lines);
            lines.clear();lines.add(paragraph);
        }
        return lines;
    }
    static String title(String text){
        if(text.length()<=96)return text;
        return text.substring(0,Character.isHighSurrogate(text.charAt(95))?95:96);
    }
}
