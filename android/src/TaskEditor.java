package me.echodot.presence;

import android.app.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.*;

/** Collapsed for quick entry. All changes remain in this draft until the record is saved. */
final class TaskEditor {
    private final LifeActivity a;
    private final LifeStore db;
    private final Glass g;
    private final String id;
    private final TaskPlan initial,plan;
    private final long spent;
    private boolean expanded;
    final LinearLayout panel;
    TaskEditor(LifeActivity host,LifeStore db,Glass glass,String owner,boolean task){
        a=host;this.db=db;g=glass;id=owner;
        initial=task?TaskPlan.read(db,id):new TaskPlan();plan=initial.copy();
        spent=task?TaskPlan.spent(db,id):0;
        panel=box(false);panel.setBackground(g.fill(g.soft,17,0));panel.setVisibility(task?View.VISIBLE:View.GONE);
        render();
    }
    boolean dirty(){return !plan.same(initial);}
    void save(LifeStore db){plan.save(db,id,initial);}
    private LinearLayout box(boolean horizontal){
        LinearLayout b=new LinearLayout(a);b.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal)b.setGravity(Gravity.CENTER_VERTICAL);return b;
    }
    private TextView text(String s,int size,int color,boolean emphasis){
        TextView t=new TextView(a);t.setText(s);t.setTextColor(color);t.setTextSize(size);
        if(emphasis)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);t.setLineSpacing(0,1.06f);
        return t;
    }
    private void separate(LinearLayout list){
        if(list.getChildCount()==0)return;
        View v=new View(a);v.setBackgroundColor(g.rule);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,g.dp(.6f)));p.leftMargin=g.dp(14);
        list.addView(v,p);
    }
    private LinearLayout line(LinearLayout into,String title,String detail,Runnable action){
        separate(into);
        LinearLayout line=box(true),labels=box(false);
        line.setMinimumHeight(g.dp(52));line.setBackground(g.touch(0,14));
        line.setPadding(g.dp(14),g.dp(11),g.dp(14),g.dp(11));
        line.setOnClickListener(v->{if(a.accessible())action.run();});line.setFocusable(true);
        labels.addView(text(title,16,g.ink,true),-1,-2);
        if(!detail.isEmpty()){
            TextView info=text(detail,14,g.secondary,false);info.setPadding(0,g.dp(3),0,0);labels.addView(info,-1,-2);
        }
        line.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        ImageView next=new ImageView(a);next.setImageDrawable(g.icon("next",16,g.secondary));next.setPadding(g.dp(8),0,0,0);line.addView(next,-2,-2);
        into.addView(line,-1,-2);return line;
    }
    private void hint(String s){
        TextView caption=text(s,14,g.secondary,false);caption.setPadding(g.dp(14),g.dp(12),g.dp(14),g.dp(9));panel.addView(caption,-1,-2);
    }
    private AlertDialog show(AlertDialog.Builder builder){
        AlertDialog d=builder.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    private void render(){
        panel.removeAllViews();String detail=plan.summary();
        line(panel,expanded?"收起任务安排":"任务安排",detail.isEmpty()?"优先级、估时、子任务和前置待办":detail,()->{expanded=!expanded;render();});
        if(!expanded)return;
        line(panel,"优先级",TaskPlan.PRIORITIES[plan.priority],()->show(new AlertDialog.Builder(a).setTitle("优先级")
            .setSingleChoiceItems(TaskPlan.PRIORITIES,plan.priority,(d,i)->{d.dismiss();plan.priority=i;render();}).setNegativeButton("取消",null)));
        String estimate=plan.estimate==0?"未设置":"预计 "+plan.estimate+" 分钟";
        if(spent>0)estimate+="  ·  已专注 "+((spent+59999)/60000)+" 分钟";
        line(panel,"预计用时",estimate,this::estimate);
        line(panel,"等待与跟进",!plan.waiting?(plan.blockers(Collections.emptySet())==0?"可执行":"等待前置完成"):plan.follow.isEmpty()?"等待中，未定日期":"等待中  ·  "+plan.follow+" 跟进",this::waiting);
        hint("子任务  "+plan.completed()+" / "+plan.steps.size());
        for(int i=0;i<plan.steps.size();i++){
            int index=i;TaskPlan.Step step=plan.steps.get(index);
            LinearLayout row=box(true);panel.addView(row,-1,-2);
            CheckBox check=new CheckBox(a);check.setText(step.text);check.setTextColor(step.done?g.secondary:g.ink);check.setTextSize(16);
            check.setChecked(step.done);check.setMinHeight(g.dp(48));check.setPadding(g.dp(6),g.dp(5),g.dp(6),g.dp(5));
            if(step.done)check.setPaintFlags(check.getPaintFlags()|android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            check.setOnClickListener(v->{plan.steps.set(index,new TaskPlan.Step(step.text,check.isChecked()));render();});
            row.addView(check,new LinearLayout.LayoutParams(0,-2,1));
            TextView change=text("编辑",15,g.accent,false);change.setContentDescription("编辑子任务 "+step.text);
            change.setGravity(Gravity.CENTER);change.setBackground(g.touch(0,13));change.setOnClickListener(v->step(index));
            row.addView(change,g.dp(60),g.dp(48));
        }
        if(plan.steps.size()<TaskPlan.MAX_STEPS)line(panel,"添加子任务","可一次粘贴多行",()->step(-1));
        hint("前置待办  ·  需要先完成的事项");
        for(TaskPlan.Need need:plan.needs.values()){
            line(panel,need.title,need.missing?"未关联，点按移除依赖":need.done?"已完成":"等待完成",()->show(new AlertDialog.Builder(a)
                .setTitle("移除前置关系？").setMessage(need.title+"\n只移除关系，保留原待办。")
                .setNegativeButton("取消",null).setPositiveButton("移除",(d,i)->{plan.needs.remove(need.id);render();})));
        }
        if(plan.needs.size()<TaskPlan.MAX_NEEDS)line(panel,"添加前置待办","按标题搜索",()->requirements("",0));
        List<String> later=new ArrayList<>();
        try(Cursor c=db.read("mobileNextTasks",id)){
            while(c.moveToNext())if(c.getInt(2)==0)later.add(c.getString(1));
        }
        if(!later.isEmpty())hint("等这项完成的待办\n"+String.join("\n",later));
        hint("安排和专注时长只保存在这台手机上。跟进日会显示在“今天”，系统提醒需另设。");
    }
    private EditText input(String hint,String value){
        EditText e=new EditText(a);e.setTextSize(17);e.setTextColor(g.ink);e.setHintTextColor(g.secondary);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);e.setHint(hint);e.setText(value);
        e.setPadding(g.dp(20),g.dp(10),g.dp(20),g.dp(10));e.setMinHeight(g.dp(52));
        e.setSelection(e.length());return e;
    }
    private void estimate(){
        EditText minutes=input("1 至 1440 分钟",plan.estimate==0?"":""+plan.estimate);
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER);minutes.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        AlertDialog d=show(new AlertDialog.Builder(a).setTitle("预计用时（分钟）").setView(minutes).setNegativeButton("取消",null)
            .setNeutralButton("清除",(dlg,w)->{plan.estimate=0;render();}).setPositiveButton("完成",null));
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int n=0;try{n=Integer.parseInt(minutes.getText().toString());}catch(NumberFormatException ignored){}
            if(n<1||n>1440){minutes.setError("请输入 1 至 1440 之间的分钟数");return;}
            plan.estimate=n;d.dismiss();render();
        });
    }
    private void waiting(){
        show(new AlertDialog.Builder(a).setTitle("等待与跟进")
            .setItems(new String[]{"恢复可执行","等待，暂不定日期","明天跟进","选择跟进日期"},(d,i)->{
                if(i==3){
                    a.pick(plan.follow.isEmpty()?LocalDate.now().plusDays(1):LocalDate.parse(plan.follow),day->{
                        plan.waiting=true;plan.follow=day;render();
                    });return;
                }
                plan.waiting=i!=0;plan.follow=i==2?LocalDate.now().plusDays(1).toString():"";render();
            }).setNegativeButton("取消",null));
    }
    private void step(int index){
        boolean add=index<0;
        EditText edit=input(add?"每行一项":"子任务名称",add?"":plan.steps.get(index).text);
        edit.setSingleLine(!add);if(add){edit.setMinLines(2);edit.setMaxLines(6);}
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(add?"添加子任务":"编辑子任务").setView(edit)
            .setNegativeButton("取消",null).setPositiveButton("完成",null);
        if(!add)builder.setNeutralButton("移除",(d,w)->{plan.steps.remove(index);render();});
        AlertDialog d=show(builder);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            List<String> items=new ArrayList<>();
            for(String raw:edit.getText().toString().split("\\r?\\n")){
                String s=raw.trim();
                if(s.length()>160){edit.setError("每项最多 160 个字符");return;}
                if(!s.isEmpty())items.add(s);
            }
            if(items.isEmpty()){edit.setError("写下要做的事");return;}
            if(add){
                if(items.size()+plan.steps.size()>TaskPlan.MAX_STEPS){edit.setError("最多 60 项，请分成多条待办");return;}
                for(String s:items)plan.steps.add(new TaskPlan.Step(s,false));
            }else plan.steps.set(index,new TaskPlan.Step(items.get(0),plan.steps.get(index).done));
            d.dismiss();render();
        });
    }
    private void requirements(String term,int offset){
        LinearLayout content=box(false);EditText search=input("搜索待办标题",term);search.setSingleLine();
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        content.addView(search,-1,-2);
        ListView list=new ListView(a);content.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        List<String[]> rows=new ArrayList<>();List<String> labels=new ArrayList<>();
        try(Cursor c=db.read("mobileEligibleTask",id,term,""+offset)){
            while(c.moveToNext()){
                String[] row=LifeStore.fields(c);rows.add(row);
                if(rows.size()<=30)labels.add((plan.needs.containsKey(row[0])?"已选择  ":"1".equals(row[3])?"已完成  ":"")+row[1]+
                    (row[2].isEmpty()?"":"\n"+row[2]));
            }
        }
        if(labels.isEmpty())labels.add("没有符合条件的其他待办");
        if(offset>0)labels.add("上一页");
        if(rows.size()>30)labels.add("下一页");
        list.setAdapter(new ArrayAdapter<String>(a,android.R.layout.simple_list_item_1,labels){
            @Override public View getView(int i,View convert,ViewGroup into){
                TextView t=(TextView)super.getView(i,convert,into);t.setTextColor(g.ink);
                t.setTextSize(16);t.setSingleLine(false);t.setMinHeight(g.dp(52));return t;
            }
        });
        AlertDialog d=show(new AlertDialog.Builder(a).setTitle("添加前置待办").setView(content)
            .setNegativeButton("取消",null).setPositiveButton("搜索",null));
        d.getWindow().setLayout(-1,Math.round(a.getResources().getDisplayMetrics().heightPixels*.76f));
        Runnable query=()->{d.dismiss();requirements(search.getText().toString().trim(),0);};
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->query.run());
        search.setOnEditorActionListener((v,action,event)->{if(action!=EditorInfo.IME_ACTION_SEARCH)return false;query.run();return true;});
        list.setOnItemClickListener((p,v,n,k)->{
            if(n>=Math.min(30,rows.size())){
                if(rows.isEmpty()&&n==0)return;
                d.dismiss();requirements(term,offset+(labels.get(n).equals("上一页")?-30:30));return;
            }
            String[] r=rows.get(n);
            if(plan.needs.containsKey(r[0])){search.setError("已经添加过这项前置待办");return;}
            if(db.record("mobileWouldCycle",r[0],id)!=null){search.setError("这项待办也依赖当前任务，不能互相等待");return;}
            plan.needs.put(r[0],new TaskPlan.Need(r[0],r[1],r[3]));d.dismiss();render();
        });
    }
}
