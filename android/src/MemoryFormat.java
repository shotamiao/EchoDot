package me.echodot.presence;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** EchoDot.memory v1, compatible with fluent/chat_memory_io.py. No role or source pointers. */
final class MemoryFormat {
    static final int MAX=4*1024*1024,LIMIT=1000;
    static final String FORMAT="EchoDot.memory";
    static final String[] dates={"at","updated_at","renewed_at"};
    static final List<String> categories=Arrays.asList("未分类","偏好","进行中的项目","重要决定","生活背景","共同经历","人物与关系","约定与未来事项","日常琐事");
    static final class Invalid extends IllegalArgumentException {Invalid(String why){super(why);}}
    static void check(boolean ok,String why){if(!ok)throw new Invalid(why);}
    private static String text(JSONObject obj,String key,int max)throws JSONException{
        Object value=obj.opt(key);
        if(value==null&&key.equals("topic"))return "";
        check(value instanceof String,"记忆文字格式不正确。");
        String s=(String)value;
        check(s.codePointCount(0,s.length())<=max&&s.indexOf(0)<0&&UTF_8.newEncoder().canEncode(s),
            key.equals("topic")?"关键词最多 100 个字。":"记忆最多 600 个字，内容须为有效文字。");
        return s.trim();
    }
    static JSONObject portable(JSONObject in)throws JSONException{
        String content=text(in,"text",600),topic=text(in,"topic",100);
        Object category=in.has("category")?in.get("category"):"未分类";
        Object pinned=in.has("pinned")?in.get("pinned"):false;
        check(!content.isEmpty()&&categories.contains(category)&&pinned instanceof Boolean,"记忆内容、分类或固定状态无效。");
        JSONObject out=new JSONObject().put("text",content).put("topic",topic).put("category",category).put("pinned",pinned);
        for(String key:dates)if(in.has(key)){
            Object value=in.get(key);
            check(value instanceof Integer||value instanceof Long,"记忆时间格式不正确。");
            long at=((Number)value).longValue();
            check(at>=0&&at<=253402214400000L,"记忆时间超出范围。");
            out.put(key,at);
        }
        return out;
    }
    private static String word(JsonReader in)throws IOException{
        check(in.peek()==JsonToken.STRING,"需要文字字段。");return in.nextString();
    }
    private static long integer(JsonReader in)throws IOException{
        check(in.peek()==JsonToken.NUMBER,"需要整数字段。");
        String raw=in.nextString();
        check(raw.matches("0|[1-9][0-9]{0,14}"),"仅允许有效的整数。");
        return Long.parseLong(raw);
    }
    private static String unique(JsonReader in,Set<String> fields)throws IOException{
        String key=in.nextName();check(fields.add(key),"文件里有重复字段。");return key;
    }
    private static JSONObject one(JsonReader in)throws IOException,JSONException{
        Set<String> seen=new HashSet<>();
        JSONObject item=new JSONObject();
        in.beginObject();
        while(in.hasNext()){
            String k=unique(in,seen);
            switch(k){
                case "text":case "topic":case "category":item.put(k,word(in));break;
                case "pinned":item.put(k,in.nextBoolean());break;
                case "at":case "updated_at":case "renewed_at":item.put(k,integer(in));break;
                default:throw new Invalid("文件包含不支持的字段。");
            }
        }
        in.endObject();return portable(item);
    }
    static JSONArray read(InputStream stream)throws Exception{
        check(stream!=null,"无法打开所选文件。");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buffer=new byte[16384];int n;
        while((n=stream.read(buffer))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            check(bytes.size()+n<=MAX,"文件超过 4 MB，请拆分后导入。");
            bytes.write(buffer,0,n);
        }
        String text=UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        if(text.startsWith("\ufeff"))text=text.substring(1);
        try(JsonReader in=new JsonReader(new StringReader(text))){
            in.setLenient(false);
            Set<String> seen=new HashSet<>();
            JSONArray items=new JSONArray();
            in.beginObject();
            while(in.hasNext()){
                String k=unique(in,seen);
                switch(k){
                    case "format":check(FORMAT.equals(word(in)),"请使用 EchoDot 记忆文件。");break;
                    case "version":check(integer(in)==1,"不支持这个记忆文件版本。");break;
                    case "items":
                        in.beginArray();
                        while(in.hasNext()){
                            check(items.length()<LIMIT,"每次最多导入 1000 条。");
                            try{items.put(one(in));}
                            catch(Invalid e){throw new Invalid("第 "+(items.length()+1)+" 条无效。"+e.getMessage());}
                        }
                        in.endArray();break;
                    default:throw new Invalid("文件包含不支持的字段。");
                }
            }
            in.endObject();
            check(seen.size()==3&&items.length()>0&&in.peek()==JsonToken.END_DOCUMENT,"记忆文件为空或格式不完整。");
            return items;
        }
    }
    static byte[] encode(JSONArray rows)throws JSONException{
        check(rows.length()>0&&rows.length()<=LIMIT,"每次可导出 1 至 1000 条。");
        JSONArray list=new JSONArray();
        for(int i=0;i<rows.length();i++)list.put(portable(rows.getJSONObject(i)));
        JSONObject doc=new JSONObject().put("format",FORMAT).put("version",1).put("items",list);
        byte[] bytes=doc.toString().getBytes(UTF_8);
        check(bytes.length<=MAX,"导出超过 4 MB，请减少选择。");
        return bytes;
    }
}
