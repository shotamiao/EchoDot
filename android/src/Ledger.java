package me.echodot.presence;

import android.app.*;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import static me.echodot.presence.LedgerStore.*;
import static me.echodot.presence.ReviewStore.LONG;
import static me.echodot.presence.ReviewStore.PAGE;
import static me.echodot.presence.ReviewStore.SHORT;
import static me.echodot.presence.ReviewStore.limited;
import static me.echodot.presence.ReviewStore.parse;
import static me.echodot.presence.PersonalForms.value;

/** No amounts on the public home, widgets, search index or system notification surface. */
final class Ledger {
    final ReviewHub hub;
    final LibraryActivity a;
    final Glass g;
    final PersonalForms form;
    YearMonth month;
    LocalDate selectedDay;
    Month book;
    int tab,offset;
    String filter="",category="",query="";
    boolean trash;
    private Runnable previous;
    Ledger(ReviewHub host){
        hub=host;a=host.a;g=host.g;form=new PersonalForms(host);
        selectedDay=parse(a.getIntent().getStringExtra("day"));month=YearMonth.from(selectedDay);
    }
    void open(){read(null);}
    void read(String warn){read(warn,this::show);}
    private void read(String warn,Runnable display){
        if(book==null)a.page("账本",a::finish);
        a.work("读取本机账本",db->new Month(db,month,filter,category,query,offset,trash),b->{
            book=b;
            if(offset>0&&b.items.isEmpty()){offset=Math.max(0,offset-PAGE);read(warn,display);return;}
            display.run();
            if(warn!=null){
                String notice=b.warnings(warn);
                if(!notice.isEmpty())a.show(new AlertDialog.Builder(a).setTitle(label(month)+"预算提醒")
                    .setMessage(notice).setNegativeButton("知道了",null)
                    .setPositiveButton("查看预算",(d,i)->{if(a.ready())select(2);}));
            }
        },()->{
            book=null;a.page("账本",a::finish);
            a.hint("暂时无法读取这个月的记录。重新读取后再查看合计。");
            a.mainAction("重新读取",true,this::open);
        });
    }
    // Save only navigation state. Read amounts again on return so edits and removals are reflected.
    private Runnable remember(Runnable display){
        int section=tab,start=offset,y=a.readingPosition();
        String kind=filter,group=category,words=query;
        Runnable parent=previous;LocalDate day=selectedDay;
        return ()->{
            tab=section;offset=start;filter=kind;category=group;query=words;previous=parent;
            trash=false;selectedDay=day;month=YearMonth.from(day);
            read(null,()->{display.run();a.restorePosition(y);});
        };
    }
    private Runnable back(){
        if(previous!=null)return previous;
        if(trash||filtered())return ()->select(0);
        return a::finish;
    }
    void clear(){offset=0;filter="";category="";query="";trash=false;previous=null;}
    void select(int index){clear();tab=index;open();}
    void enter(LocalDate day){clear();selectedDay=day;month=YearMonth.from(day);open();}
    private void changeMonth(int step){
        YearMonth next=month.plusMonths(step);
        enter(next.equals(YearMonth.now())?LocalDate.now():next.atDay(Math.min(selectedDay.getDayOfMonth(),next.lengthOfMonth())));
    }
    boolean filtered(){return !filter.isEmpty()||!category.isEmpty()||!query.isEmpty();}
    void show(){
        if(trash){a.page("账本回收站",back());a.hint("包含所有月份已移除的收支。恢复后重新计入原月份。");entries();return;}
        a.page("账本",back());
        a.headerAction("账本管理","settings",this::settings);
        form.switcher(label(month),month.getYear()>1||month.getMonthValue()>1,month.getYear()<9999||month.getMonthValue()<12,
            "个月",this::changeMonth,()->form.pickDate(selectedDay,this::enter));
        if(!month.equals(YearMonth.now()))a.add(a.body,a.action("回到本月",()->enter(LocalDate.now())),0);
        a.segments(new String[]{"明细","分类","预算"},tab,this::select);
        if(tab==0){summary();searchBar();entries();}
        else if(tab==1){summary();groups();}
        else budgets();
        if(tab!=2)a.mainAction("记一笔",true,()->edit(null,this::show));
        else a.mainAction("设置预算",true,this::chooseBudget);
    }
    private void summary(){
        LinearLayout panel=a.group();a.pad(panel,16,15);
        a.add(panel,a.text("本月支出",14,g.secondary,true),0);
        a.add(panel,a.text(money(book.totals[0]),30,g.ink,true),3);
        LinearLayout line=a.add(panel,a.box(true),12);
        amountColumn(line,"收入",book.totals[1]);amountColumn(line,"结余",book.totals[1]-book.totals[0]);
        Limit total=book.limits.get("");
        if(total!=null)budgetBar(panel,total);
        int alerts=0;for(Limit l:book.limits.values())if(!l.category.isEmpty()&&l.warning())alerts++;
        if(alerts>0){
            TextView alert=a.add(panel,a.action(alerts+" 个分类达到预警线",()->select(2)),6);
            alert.setTextColor(g.warning);
        }
    }
    private void amountColumn(LinearLayout line,String title,long cents){
        LinearLayout column=a.flex(line,a.box(false));
        a.add(column,a.text(title,14,g.secondary,false),0);
        a.add(column,a.text(money(cents),17,cents<0?g.warning:g.ink,true),3);
    }
    private void budgetBar(LinearLayout into,Limit l){
        ProgressBar progress=a.add(into,new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal),11);
        progress.setMax(100);progress.setProgress(l.percent());
        progress.setProgressTintList(ColorStateList.valueOf(l.warning()?g.warning:g.accent));
        String description=l.name()+"，预算 "+money(l.amount)+"，已支出 "+money(l.spent)+"，"+l.status();
        progress.setContentDescription(description);
        if(android.os.Build.VERSION.SDK_INT>=30)progress.setStateDescription(l.status());
        a.add(into,a.text(l.status()+"  ·  预算 "+money(l.amount),14,l.warning()?g.warning:g.secondary,false),5);
    }
    private void searchBar(){
        LinearLayout bar=a.add(a.body,a.box(true),6);
        String which=filter.isEmpty()?"全部收支":KINDS[Integer.parseInt(filter)];
        TextView title=a.flex(bar,a.action(which+(category.isEmpty()?"":"  ·  "+category),()->a.choose(
            "收支类型",new String[]{"全部收支","支出","收入"},filter.isEmpty()?0:Integer.parseInt(filter)+1,
            at->{filter=at==0?"":""+(at-1);category="";offset=0;open();})));
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        bar.addView(a.action("查找",this::find),-2,-2);
        if(filtered())bar.addView(a.action("清除",()->select(0)),-2,-2);
        if(!query.isEmpty())a.hint("本月匹配「"+query+"」的明细。上方为整月合计。");
        else if(filtered())a.hint("下方为筛选结果，上方为整月合计。");
    }
    private void find(){
        LinearLayout body=a.box(false);a.pad(body,12,0);
        EditText words=form.line(body,"查找本月收支","类别或备注",query,80);
        a.show(new AlertDialog.Builder(a).setView(body).setNegativeButton("返回",null)
            .setPositiveButton("查找",(d,w)->{if(a.ready()){query=value(words);offset=0;open();}}));
    }
    private void entries(){
        if(book.items.isEmpty()){
            a.hint(trash?"回收站为空。":filtered()?"没有匹配的记录。":"这个月还没记账。轻点「记一笔」开始记录。");
            return;
        }
        LocalDate last=null;LinearLayout group=null;
        for(Item item:book.items){
            if(!item.day.equals(last)){
                a.heading(item.day.equals(LocalDate.now())?"今天":item.day.format(trash?LONG:SHORT));
                group=a.group();last=item.day;
            }
            a.divide(group);
            LinearLayout line=a.add(group,a.box(true),0);line.setMinimumHeight(g.dp(58));
            line.setFocusable(true);line.setBackground(g.touch(0,14));a.pad(line,15,12);
            LinearLayout left=a.flex(line,a.box(false));
            a.add(left,a.text(item.category,17,g.ink,false),0);
            if(!item.note.isEmpty())a.add(left,a.text(limited(item.note,36),14,g.secondary,false),3);
            TextView money=a.flex(line,a.text(item.signed(),17,item.kind==1?g.accent:g.ink,true));
            money.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            line.setContentDescription(item.category+"，"+KINDS[item.kind]+" "+decimal(item.amount)+" 元，"+item.note);
            line.setOnClickListener(v->{if(a.ready()){if(trash)deleted(item);else edit(item,this::show);}});
        }
        a.pages(offset,book.more,PAGE,pos->{offset=pos;open();});
    }
    private void groups(){
        if(book.groups.isEmpty()){a.hint("开始记账后，在这里看每类收支的金额和占比。");return;}
        int prev=-1;LinearLayout group=null;
        for(Group g:book.groups){
            if(g.kind!=prev){a.heading(KINDS[g.kind]+"分类");group=a.group();prev=g.kind;}
            long share=Math.round(100d*g.amount/book.totals[g.kind]);
            a.row(group,null,g.category+"  ·  "+money(g.amount),g.count+" 笔  ·  占"+KINDS[g.kind]+" "+share+"%",()->{
                Runnable source=remember(this::show);
                clear();previous=source;filter=""+g.kind;category=g.category;tab=0;open();
            });
        }
    }
    private void budgets(){
        if(book.limits.isEmpty())a.hint("这个月还没有预算。设置总额或按分类设置，记账时达到预警线会在这里提醒。");
        for(Limit limit:book.limits.values()){
            LinearLayout panel=a.group();
            a.row(panel,null,limit.name(),"已支出 "+money(limit.spent)+"  ·  "+limit.threshold+"% 提醒",()->budget(limit.category));
            LinearLayout footer=a.add(panel,a.box(false),0);a.pad(footer,15,12);budgetBar(footer,limit);
        }
        a.hint("预算按自然月分别设置。只统计支出，不扣减收入。提醒仅在账本内显示。");
    }
    private void chooseBudget(){
        List<String> names=book.categories.get(0);
        List<String> choices=new ArrayList<>();choices.add("月总预算");choices.add("新增支出分类");choices.addAll(names);
        a.choose("设置"+label(month)+"预算",choices.toArray(new String[0]),-1,index->{
            if(index==1)custom("",this::budget);
            else budget(index==0?"":names.get(index-2));
        });
    }
    private EditText amountField(LinearLayout into,String label,String initial,boolean decimal){
        // Request a numeric keyboard without silently dropping a sign, separator or pasted digits.
        EditText field=form.line(into,label,decimal?"0.00":"1 到 100",initial,64);
        field.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER|
            (decimal?android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        return field;
    }
    private void budget(String name){
        Limit old=book.limits.get(name);
        PersonalForms.Editor editor=form.new Editor("预算设置",this::show);
        a.heading(label(month)+"  ·  "+(name.isEmpty()?"月总预算":name));
        String original=old==null?"":decimal(old.amount),initial=old==null?"80":""+old.threshold;
        LinearLayout area=a.group();
        EditText money=amountField(area,"预算金额（元）",original,true);
        EditText alert=amountField(area,"预警比例（%）",initial,false);
        editor.dirty=()->!original.equals(value(money))||!initial.equals(value(alert));
        long used=book.expenses.getOrDefault(name,0L);
        a.hint("这个月已支出 "+money(used)+"。达到设置的比例后，新增或修改相关支出时会提醒。");
        if(old!=null)hub.danger("删除这项预算","删除后保留收支记录和其他预算。","删除",()->
            form.save("删除预算",false,db->book.limit(db,name,0,0),this::open));
        a.mainAction("保存预算",true,()->{
            long amount=cents(value(money));int p;
            try{p=Integer.parseInt(value(alert));}catch(NumberFormatException bad){p=-1;}
            if(amount<=0){money.setError("请填写正数，最多 10 位整数和 2 位小数");return;}
            if(p<1||p>100){alert.setError("请填写 1 到 100 的整数");return;}
            int threshold=p;
            form.save("保存预算",false,db->book.limit(db,name,amount,threshold),()->read(name));
        });
    }
    private void custom(String current,java.util.function.Consumer<String> chosen){
        LinearLayout area=a.box(false);a.pad(area,12,0);
        EditText field=form.line(area,"分类名称","例如 旅行",current,24);
        AlertDialog dialog=a.show(new AlertDialog.Builder(a).setView(area).setNegativeButton("返回",null).setPositiveButton("使用",null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!a.ready())return;
            String name=value(field);
            if(name.isEmpty()||"月总预算".equals(name)){field.setError("请填写其他分类名");return;}
            dialog.dismiss();chosen.accept(name);
        });
    }
    private final class Category {
        final PersonalForms.Option button;
        String name;
        int kind;
        Category(LinearLayout into,int initial,String value){
            kind=initial;name=value;
            button=form.new Option(into,"分类",name,this::choose);
        }
        void set(String s){name=s;button.set(s);}
        void type(int type){if(type==kind)return;kind=type;set(book.categories.get(type).get(0));}
        void choose(){
            List<String> options=new ArrayList<>(book.categories.get(kind));
            if(!options.contains(name))options.add(0,name);
            options.add("自定义分类…");
            a.choose("选择"+KINDS[kind]+"分类",options.toArray(new String[0]),options.indexOf(name),
                i->{if(i+1==options.size())custom("",this::set);else set(options.get(i));});
        }
    }
    private void edit(Item old,Runnable parent){
        PersonalForms.Editor editor=form.new Editor(old==null?"记一笔":"编辑记录",parent);
        int k=old!=null?old.kind:filter.equals("1")?1:0;
        String initial=old==null?"":decimal(old.amount);
        String note=old==null?"":old.note,cat=old==null?(category.isEmpty()?book.categories.get(k).get(0):category):old.category;
        LocalDate d=old==null?selectedDay:old.day;
        LinearLayout panel=a.group();
        EditText amount=amountField(panel,"金额（元）",initial,true);amount.setTextSize(28);
        PersonalForms.Choice type=form.new Choice(panel,"类型",KINDS,k);
        Category selected=new Category(panel,k,cat);type.changed=selected::type;
        PersonalForms.DateField day=form.new DateField(panel,"入账日期",d,false);
        EditText text=form.line(a.group(),"备注","可选",note,160);
        editor.dirty=()->!initial.equals(value(amount))||!note.equals(value(text))||!day.date.equals(d)||
            type.index!=k||!cat.equals(selected.name);
        a.hint("按人民币元记录，保留到分。账本只存本机，不会加入聊天、同步或普通备份。");
        if(old!=null)hub.danger("移到回收站","这笔"+KINDS[k]+"将不计入合计，可在账本管理中恢复。","移除",
            ()->form.save("移除记录",false,db->old.trash(db,false),this::open));
        a.mainAction("保存",true,()->{
            long cost=cents(value(amount));
            if(cost<=0){amount.setError("请填写正数，最多 10 位整数和 2 位小数");return;}
            int kind=type.index;String label=selected.name,notes=value(text);LocalDate date=day.date;
            form.save("保存账本",false,db->LedgerStore.save(db,old,date,kind,cost,label,notes),
                ()->{clear();selectedDay=date;month=YearMonth.from(date);tab=0;read(kind==0?label:null);});
        });
    }
    private void settings(){settings(a.readingPosition());}
    private void settings(int sourceY){
        a.page("账本管理",()->{show();a.restorePosition(sourceY);});
        a.row(a.group(),"clock","回收站","查看所有月份移除的收支",()->{
            Runnable source=remember(()->settings(sourceY));
            clear();previous=source;trash=true;tab=0;open();
        });
        a.heading("隐私");
        a.row(a.group(),"lock","单独锁定财务与账本","选择「财务与账本」并验证手机锁屏凭据",a::moduleSettings);
        a.hint("收支和预算不会出现在桌面组件、系统通知或 AI 上下文。仅保存在这台手机，清除应用数据或卸载会丢失账本。");
    }
    private void deleted(Item item){
        a.page("已移除的记录",this::show);
        a.row(a.group(),null,item.category+"  ·  "+item.signed(),item.day.format(LONG)+"\n"+item.note,null,0);
        hub.danger("彻底删除","这笔收支将永久移除，无法恢复。","彻底删除",
            ()->form.save("删除记录",false,db->item.trash(db,true),this::open));
        a.mainAction("恢复到原月份",true,()->form.save("恢复记录",false,db->item.trash(db,false),()->{
            clear();selectedDay=item.day;month=YearMonth.from(item.day);read(item.kind==0?item.category:null);
        }));
    }
}
