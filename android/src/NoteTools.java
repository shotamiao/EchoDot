package me.echodot.presence;

import android.app.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Writing tools belong to the original editor and never publish an independent copy. */
final class NoteTools {
    private static final String[] NAMES={"今天的三件事","会议纪要","随手记","旅行日记"};
    private static final String[] BODIES={
        "## {{日期}}  {{星期}}\n\n### 今天发生了什么\n\n\n### 想记住的一刻\n\n\n### 明天想做的事\n- [ ] ",
        "## 会议纪要\n{{日期}}  {{时间}}\n\n### 讨论\n- \n\n### 决定\n- \n\n### 下一步\n- [ ] ",
        "## 想法\n\n\n## 可以试试\n- [ ] ",
        "## {{日期}}  在哪里\n\n\n### 途中所见\n\n\n### 想再去的地方\n- "
    };
    private final LifeActivity a;
    private final LifeStore db;
    private final Glass g;
    private final String id;
    private final EditText title,body,day;
    private final TextView tags;
    private List<String> initial;
    private List<String> current=new ArrayList<>();
    final LinearLayout panel;
    NoteTools(LifeActivity host,LifeStore store,Glass glass,String owner,EditText title,EditText body,EditText day){
        a=host;db=store;g=glass;id=owner;this.title=title;this.body=body;this.day=day;
        panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);panel.setVisibility(View.GONE);
        LinearLayout strip=new LinearLayout(a);strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setBackground(g.fill(g.soft,14,0));panel.addView(strip,-1,-2);
        for(TextView action:new TextView[]{button("模板",this::templates),button("格式",this::format),button("预览",this::preview)})
            strip.addView(action,new LinearLayout.LayoutParams(0,-2,1));
        tags=button("添加标签",this::tags);tags.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        tags.setPadding(0,g.dp(5),0,g.dp(5));tags.setTextSize(15);panel.addView(tags,-1,-2);
    }
    private TextView button(String label,Runnable action){
        TextView t=new TextView(a);t.setText(label);t.setTextSize(16);t.setTextColor(g.accent);
        t.setGravity(Gravity.CENTER);t.setMinHeight(g.dp(48));t.setBackground(g.touch(0,12));
        t.setOnClickListener(v->a.requireModules(PrivateActivity.NOTES,()->{ensure();action.run();}));
        return t;
    }
    void visible(boolean note){
        panel.setVisibility(note?View.VISIBLE:View.GONE);
        if(note&&a.allowed(PrivateActivity.NOTES))ensure();
    }
    private void ensure(){
        if(initial==null){initial=labels(db,id);current=new ArrayList<>(initial);}
        tags.setText(current.isEmpty()?"添加标签":"#"+String.join("   #",current));
    }
    static List<String> labels(LifeStore db,String id){
        List<String> result=new ArrayList<>();
        try(Cursor c=db.read("mobileTags",id)){while(c.moveToNext())result.add(c.getString(0));}
        return result;
    }
    boolean dirty(){return initial!=null&&!initial.equals(current);}
    void save(LifeStore db){
        if(!dirty())return;
        if(!a.allowed(PrivateActivity.NOTES)||!initial.equals(labels(db,id)))throw new TaskPlan.Changed("标签已更新，请重新打开记录");
        db.execute("mobileTagDelete",id);for(String name:current)db.execute("mobileTagAdd",id,name);
    }
    private AlertDialog show(AlertDialog.Builder b){
        AlertDialog d=b.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    private void message(String s){if(a.accessible())Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    private EditText field(String label,String value,int limit,boolean multiline){
        EditText e=new EditText(a);e.setHint(label);e.setTextSize(16);e.setTextColor(g.ink);e.setHintTextColor(g.secondary);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});e.setSingleLine(!multiline);
        e.setMinHeight(g.dp(52));e.setPadding(g.dp(16),g.dp(8),g.dp(16),g.dp(8));e.setText(value);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);return e;
    }
    private void tags(){
        EditText edit=field("用空格或逗号分开",String.join(" ",current),420,true);
        edit.setMinLines(2);edit.setMaxLines(5);
        List<String> suggestions=new ArrayList<>();
        try(Cursor cursor=db.read("mobileAllTags")){
            while(cursor.moveToNext()&&suggestions.size()<24)suggestions.add(cursor.getString(0));
        }
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("本机标签").setView(edit)
            .setMessage("最多 12 个，每个不超过 24 个字符。清空输入可移除全部。")
            .setNegativeButton("取消",null).setPositiveButton("完成",null);
        if(!suggestions.isEmpty())b.setNeutralButton("常用标签",null);
        AlertDialog d=show(b);
        if(!suggestions.isEmpty())d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->
            show(new AlertDialog.Builder(a).setTitle("添加常用标签")
                .setItems(suggestions.toArray(new String[0]),(dlg,w)->{edit.append(" "+suggestions.get(w));})
                .setNegativeButton("取消",null)));
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            List<String> result=new ArrayList<>();Set<String> seen=new HashSet<>();
            for(String name:edit.getText().toString().split("[\\s,，、#＃　]+")){
                if(name.isEmpty()||!seen.add(name.toLowerCase(Locale.ROOT)))continue;
                if(name.length()>24||name.indexOf(0)>=0||!java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(name)){
                    edit.setError("请检查标签文字，单个最多 24 个字符");return;
                }
                result.add(name);
            }
            if(result.size()>12){edit.setError("每条记录最多 12 个标签");return;}
            current=result;ensure();d.dismiss();
        });
    }
    private void format(){
        String[] names={"一级标题","二级标题","粗体","斜体","删除线","项目列表","待办清单","引用","行内代码","代码段"};
        String[] left={"# ","## ","**","*","~~","- ","- [ ] ","> ","\u0060","\u0060\u0060\u0060\n"};
        String[] right={"","","**","*","~~","","","","\u0060","\n\u0060\u0060\u0060"};
        show(new AlertDialog.Builder(a).setTitle("Markdown 格式").setItems(names,(d,w)->{
            int start=Math.max(0,Math.min(body.getSelectionStart(),body.getSelectionEnd()));
            int end=Math.max(start,Math.max(body.getSelectionStart(),body.getSelectionEnd()));
            Editable text=body.getText();String selected=text.subSequence(start,end).toString();
            if(right[w].isEmpty()){
                while(start>0&&text.charAt(start-1)!='\n')start--;
                selected=text.subSequence(start,end).toString().replace("\n","\n"+left[w]);
            }
            String replacement=left[w]+selected+right[w];
            if(text.length()+replacement.length()-(end-start)>8192){message("正文放不下这个格式");return;}
            text.replace(start,end,replacement);body.requestFocus();
            int pos=start+left[w].length();
            if(!right[w].isEmpty())body.setSelection(pos,pos+selected.length());else body.setSelection(pos+selected.length());
        }).setNegativeButton("取消",null));
    }
    private void preview(){
        ScrollView scroll=new ScrollView(a);TextView page=new TextView(a);
        page.setTextSize(17);page.setTextColor(g.ink);page.setLineSpacing(g.dp(4),1.12f);
        page.setPadding(g.dp(20),g.dp(16),g.dp(20),g.dp(20));page.setTextIsSelectable(true);
        page.setText(body.length()==0?"正文还是空的":NoteFormat.render(body.getText().toString(),g));scroll.addView(page);
        show(new AlertDialog.Builder(a).setTitle(title.length()==0?"本机预览":title.getText().toString()).setView(scroll)
            .setPositiveButton("继续编辑",null));
    }
    private void templates(){
        List<String> names=new ArrayList<>(Arrays.asList(NAMES)),ids=new ArrayList<>();
        try(Cursor c=db.read("mobileTemplates")){while(c.moveToNext()){ids.add(c.getString(0));names.add(c.getString(1));}}
        names.add("新建本机模板");
        show(new AlertDialog.Builder(a).setTitle("插入模板").setItems(names.toArray(new String[0]),(d,w)->{
            if(w<NAMES.length){insert(BODIES[w]);return;}
            if(w==names.size()-1){writeTemplate(null,"","");return;}
            String key=ids.get(w-NAMES.length);String[] value=db.record("mobileTemplate",key);if(value==null)return;
            show(new AlertDialog.Builder(a).setTitle(value[0]).setMessage(value[1])
                .setNegativeButton("取消",null).setNeutralButton("编辑",(b,i)->writeTemplate(key,value[0],value[1]))
                .setPositiveButton("插入",(b,i)->insert(value[1])));
        }).setNegativeButton("取消",null));
    }
    private void insert(String template){
        LocalDate stamp=LocalDate.now();try{stamp=LocalDate.parse(day.getText().toString());}catch(DateTimeException ignored){}
        String value=template.replace("{{日期}}",stamp.toString()).replace("{{星期}}",stamp.format(DateTimeFormatter.ofPattern("EEEE",Locale.CHINA)))
            .replace("{{时间}}",LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT)));
        int pos=body.getSelectionEnd()<0?body.length():Math.max(body.getSelectionStart(),body.getSelectionEnd());
        if(pos>0&&body.getText().charAt(pos-1)!='\n')value="\n\n"+value;
        if(pos<body.length()&&body.getText().charAt(pos)!='\n')value+="\n\n";
        if(body.length()+value.length()>8192){message("正文剩余空间不足，未插入模板");return;}
        body.getText().insert(pos,value);body.requestFocus();body.setSelection(pos+value.length());
    }
    private void writeTemplate(String key,String name,String text){
        ScrollView scroll=new ScrollView(a);LinearLayout form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);scroll.addView(form);
        EditText label=field("模板名称",name,40,false),draft=field("模板正文",text,4096,true);
        draft.setMinLines(4);draft.setMaxLines(10);draft.setGravity(Gravity.TOP|Gravity.START);
        form.addView(label,-1,-2);form.addView(draft,-1,-2);
        TextView tip=new TextView(a);tip.setText("可用 {{日期}}、{{星期}}、{{时间}}。模板单独保存在本机。插入的正文会采用目标记录的权限。");
        tip.setTextSize(14);tip.setTextColor(g.secondary);tip.setPadding(g.dp(16),g.dp(6),g.dp(16),g.dp(12));form.addView(tip,-1,-2);
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(key==null?"新建本机模板":"编辑本机模板")
            .setView(scroll).setNegativeButton("取消",null).setPositiveButton("保存",null);
        if(key!=null)b.setNeutralButton("删除",null);
        AlertDialog d=show(b);
        if(key!=null)d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->show(new AlertDialog.Builder(a)
            .setTitle("删除这个模板？").setMessage("已写入记录的文字会保留。").setNegativeButton("取消",null)
            .setPositiveButton("删除",(dialog,w)->{
                try{db.execute("mobileRemoveTemplate",key);d.dismiss();message("已删除模板");}
                catch(RuntimeException e){message("未能删除模板");}
            })));
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String title=label.getText().toString().trim(),value=draft.getText().toString();
            if(title.isEmpty()||title.indexOf(0)>=0){label.setError("请填写模板名称");return;}
            if(value.trim().isEmpty()||value.indexOf(0)>=0){draft.setError("请填写模板正文");return;}
            try{
                if(key==null)try(Cursor c=db.read("mobileTemplates")){
                    if(c.getCount()>=40){label.setError("最多保存 40 个模板，请先整理已有模板");return;}
                }
                db.execute("mobileSetTemplate",key==null?RecordFiles.uid():key,title,value);
                d.dismiss();templates();
            }catch(RuntimeException error){message("未能保存模板，草稿已保留");}
        });
    }
}
