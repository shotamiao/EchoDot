package me.echodot.presence;

import android.graphics.Typeface;
import android.text.*;
import android.text.style.*;
import java.util.regex.*;

/** Local Markdown subset for reading a draft. No HTML, link resolver or network resources. */
final class NoteFormat {
    private static final Pattern heading=Pattern.compile("^(#{1,6})\\s+(.+)$");
    private static final Pattern item=Pattern.compile("^[-*+]\\s+\\[([ xX])\\]\\s*(.*)$");
    private static final Pattern inline=Pattern.compile("(\\*\\*|~~|\u0060|\\*)([^*~\u0060\\n]+?)\\1");
    private static void span(SpannableStringBuilder out,Object style,int start){
        if(out.length()>start)out.setSpan(style,start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    static CharSequence render(String markdown,Glass g){
        SpannableStringBuilder out=new SpannableStringBuilder();boolean code=false,first=true;
        for(String line:markdown.replace("\r\n","\n").split("\n",-1)){
            if(line.startsWith("\u0060\u0060\u0060")){code=!code;continue;}
            if(!first)out.append('\n');first=false;int start=out.length();
            if(code){
                out.append(line);span(out,new TypefaceSpan("monospace"),start);
                span(out,new BackgroundColorSpan(g.quiet),start);continue;
            }
            Matcher header=heading.matcher(line),check=item.matcher(line);
            if(header.matches()){
                format(out,header.group(2),g);span(out,new StyleSpan(Typeface.BOLD),start);
                span(out,new RelativeSizeSpan(Math.max(1.04f,1.55f-header.group(1).length()*.13f)),start);
            }else if(check.matches()){
                boolean done=!" ".equals(check.group(1));
                out.append(done?"☑  ":"☐  ");format(out,check.group(2),g);
                if(done)span(out,new ForegroundColorSpan(g.secondary),start);
            }else if(line.startsWith("> ")){
                out.append("  ");format(out,line.substring(2),g);
                span(out,new QuoteSpan(g.accent),start);span(out,new ForegroundColorSpan(g.secondary),start);
            }else if(line.startsWith("- ")||line.startsWith("* ")||line.startsWith("+ ")){
                out.append("•  ");format(out,line.substring(2),g);
            }else format(out,line,g);
        }
        return out;
    }
    private static void format(SpannableStringBuilder out,String s,Glass g){
        Matcher matcher=inline.matcher(s);int cursor=0;
        while(matcher.find()){
            out.append(s,cursor,matcher.start());int pos=out.length();
            out.append(matcher.group(2));cursor=matcher.end();
            switch(matcher.group(1)){
                case "**":span(out,new StyleSpan(Typeface.BOLD),pos);break;
                case "*":span(out,new StyleSpan(Typeface.ITALIC),pos);break;
                case "~~":span(out,new StrikethroughSpan(),pos);break;
                default:span(out,new TypefaceSpan("monospace"),pos);span(out,new BackgroundColorSpan(g.quiet),pos);
            }
        }
        out.append(s,cursor,s.length());
    }
}
