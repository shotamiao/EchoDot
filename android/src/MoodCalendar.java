package me.echodot.presence;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import static me.echodot.presence.ReviewStore.*;

/** Manual daily ratings. Missing days never become zeroes or lines in a graph. */
final class MoodCalendar {
    private final ReviewHub hub;
    private final LibraryActivity a;
    private final Glass g;
    private int duration,offset,position;
    private LocalDate previous;
    MoodCalendar(ReviewHub hub){
        this.hub=hub;a=hub.a;g=a.g;
        duration=hub.prefs.getInt("trend",7)==30?30:7;
    }
    void load(){
        LocalDate date=hub.day;
        if(!date.equals(previous)){offset=0;position=0;}
        previous=date;
        a.work("正在读取心情",db->new Mood(db,date,duration,offset),this::draw,()->hub.readFailed(this::load));
    }
    private void draw(Mood data){
        hub.page();
        LocalDate day=data.date;
        YearMonth month=YearMonth.from(day);
        hub.dateBar(day.getYear()+"年"+day.getMonthValue()+"月",day.minusMonths(1),month.plusMonths(1).atDay(1),"个月");
        calendar(data,month);
        LinearLayout line=a.add(a.body,a.box(true),9);a.pad(line,9,0);
        TextView title=a.flex(line,a.text(day.format(SHORT),19,g.ink,true));title.setMinHeight(g.dp(48));
        if(!day.equals(LocalDate.now()))line.addView(a.action("今天",()->hub.select(LocalDate.now())),-2,-2);
        android.content.res.Configuration cfg=a.getResources().getConfiguration();
        if(cfg.screenWidthDp<376||cfg.fontScale>1.15f)
            line.addView(a.action("按日选择",()->dayList(data,month)),-2,-2);
        if(data.saved!=null){
            int score=Integer.parseInt(data.saved[0]);
            LinearLayout group=a.group();
            String note=data.saved[1]+(data.saved[1].isEmpty()||data.saved[2].isEmpty()?"":"\n")+data.saved[2];
            a.row(group,null,score+" 分  ·  "+FEELING[score],note,()->new Editor(data).show());
            if(!data.id().isEmpty()){
                if(data.available())a.row(group,"file",data.letter[2],"关联日记",()->a.finishWith(data.id()));
                else a.row(group,null,"关联日记暂不可用","可重新选择当天的日记",()->new Editor(data).show());
            }
        }else a.hint("还没有打分。");
        a.mainAction(data.saved==null?"记录心情":"编辑心情",true,()->new Editor(data).show());
        if(!data.diaries.isEmpty()){
            a.heading("当日日记");
            LinearLayout group=a.group();
            for(int i=0;i<Math.min(PAGE,data.diaries.size());i++){
                String[] r=data.diaries.get(i);
                a.row(group,null,r[1],r[2].isEmpty()?"":"心情标签  ·  "+r[2],()->a.finishWith(r[0]));
            }
        }
        a.pages(offset,data.diaries.size()>PAGE,PAGE,n->{position=a.readingPosition();offset=n;load();});
        trend(data);
        if(position>0){a.restorePosition(position);position=0;}
    }
    private void dayList(Mood data,YearMonth month){
        List<String> names=new ArrayList<>();
        for(int i=1;i<=month.lengthOfMonth();i++){
            LocalDate date=month.atDay(i);if(date.isAfter(LocalDate.now()))break;
            String score=data.scores.get(date.toString());
            names.add(date.format(SHORT)+"  ·  "+(score==null?"未打分":score+" 分"));
        }
        a.choose("选择日期",names.toArray(new String[0]),data.date.getDayOfMonth()-1,n->hub.select(month.atDay(n+1)));
    }
    private void calendar(Mood data,YearMonth month){
        LinearLayout sheet=a.group();a.pad(sheet,4,8);
        LinearLayout week=a.add(sheet,a.box(true),0);
        for(char day:"一二三四五六日".toCharArray()){
            TextView text=a.flex(week,a.text(""+day,13,g.secondary,false));
            text.setGravity(Gravity.CENTER);a.pad(text,0,4);
        }
        for(LocalDate date:AgendaMath.grid(month,false)){
            if(date.getDayOfWeek()==DayOfWeek.MONDAY)week=a.add(sheet,a.box(true),1);
            if(!YearMonth.from(date).equals(month)){a.flex(week,new android.widget.Space(a));continue;}
            boolean selected=date.equals(data.date),future=date.isAfter(LocalDate.now());
            String score=data.scores.get(date.toString());
            LinearLayout col=a.flex(week,a.box(false));col.setGravity(Gravity.CENTER);col.setMinimumHeight(g.dp(48));
            TextView label=a.add(col,a.text(""+date.getDayOfMonth(),15,
                selected?g.buttonText:date.equals(LocalDate.now())?g.accent:g.ink,selected||date.equals(LocalDate.now())),0);
            label.setGravity(Gravity.CENTER);
            TextView value=a.add(col,a.text(score==null?"":score+"分",12,selected?g.buttonText:g.accent,true),0);
            value.setGravity(Gravity.CENTER);
            label.setAutoSizeTextTypeUniformWithConfiguration(12,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            value.setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            value.setMaxLines(1);label.setMaxLines(1);
            col.setContentDescription(date.format(LONG)+(future?"，尚未到达":score==null?"，未打分":"，"+score+" 分"));
            col.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            col.setSelected(selected);
            if(future){col.setAlpha(.34f);col.setEnabled(false);continue;}
            col.setFocusable(true);col.setBackground(g.touch(selected?g.button:score==null?0:g.quiet,12));
            col.setOnClickListener(v->{if(a.ready()&&!date.equals(data.date))hub.select(date);});
        }
    }
    private void trend(Mood data){
        Trend trend=data.trend;
        a.heading("截至 "+data.date.format(SHORT)+" 的变化");
        a.segments(new String[]{"近 7 天","近 30 天"},duration==7?0:1,n->{
            position=a.readingPosition();
            duration=n==0?7:30;hub.prefs.edit().putInt("trend",duration).apply();load();
        });
        if(trend.count==0){a.hint(trend.summary());return;}
        LinearLayout group=a.group();
        TextView summary=a.add(group,a.text(trend.summary(),17,g.ink,true),0);a.pad(summary,15,12);
        Chart chart=new Chart(trend);group.addView(chart,-1,Math.max(g.dp(128),(int)(chart.tick*7)));
        LinearLayout axis=a.add(group,a.box(true),0);a.pad(axis,15,2);
        a.flex(axis,a.text(cap(trend.start).format(SHORT),13,g.secondary,false));
        axis.addView(a.text(data.date.format(SHORT),13,g.secondary,false),-2,-2);
        a.row(group,null,"每天的分数","4–5 分 "+trend.high+" 天  ·  3 分 "+(trend.count-trend.low-trend.high)+" 天  ·  1–2 分 "+trend.low+" 天",
            ()->details(trend));
        if(!trend.common.isEmpty())a.row(group,null,"常见原因",trend.top(),null);
    }
    private void details(Trend trend){
        List<LocalDate> days=new ArrayList<>();List<String> names=new ArrayList<>();
        for(int i=trend.scores.length-1;i>=0;i--){
            int rating=trend.scores[i];if(rating==0)continue;
            LocalDate date=trend.start.plusDays(i);days.add(date);
            names.add(date.format(SHORT)+"  ·  "+rating+" 分  "+FEELING[rating]);
        }
        a.show(new AlertDialog.Builder(a).setTitle("已打分的日期").setItems(names.toArray(new String[0]),
            (d,index)->hub.select(days.get(index))).setNegativeButton("关闭",null));
    }
    private final class Chart extends View {
        final Trend data;
        final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
        final float tick=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,12,a.getResources().getDisplayMetrics());
        Chart(Trend trend){
            super(a);data=trend;setContentDescription(trend.summary()+"。选择每天的分数查看各日期。");
        }
        @Override protected void onDraw(Canvas c){
            float top=Math.max(g.dp(11),tick),x=g.dp(23)+tick,height=getHeight()-2*top,width=getWidth()-x-g.dp(18);
            if(width<=0)return;
            line.setTextSize(tick);line.setStrokeCap(Paint.Cap.ROUND);line.setStrokeWidth(Math.max(g.dp(.6f),1));
            for(int i=1;i<=5;i++){
                float y=top+(5-i)*height/4;
                line.setColor(g.secondary);c.drawText(""+i,g.dp(14),y+tick/3,line);
                line.setColor(g.rule);c.drawLine(x,y,x+width,y,line);
            }
            line.setColor(g.accent);line.setStrokeWidth(g.dp(2));
            boolean joined=false;float lastX=0,lastY=0;
            for(int i=0;i<data.scores.length;i++){
                int value=data.scores[i];
                if(value==0){joined=false;continue;}
                float px=x+i*width/(data.scores.length-1),py=top+(5-value)*height/4;
                if(joined)c.drawLine(lastX,lastY,px,py,line);
                c.drawCircle(px,py,g.dp(data.scores.length==7?4.5f:3),line);
                lastX=px;lastY=py;joined=true;
            }
        }
    }
    private final class Editor {
        final Mood data;
        final String initialTags,initialNote;
        final int initialScore;
        String entry;
        EditText note,tags;
        int score;
        final TextView[] buttons=new TextView[5];
        TextView summary,link;
        Editor(Mood data){
            this.data=data;entry=data.id();score=initialScore=data.saved==null?0:Integer.parseInt(data.saved[0]);
            initialTags=data.saved==null?"":data.saved[1];initialNote=data.saved==null?"":data.saved[2];
        }
        void show(){
            a.page(data.saved==null?"记录心情":"编辑心情",()->hub.leave(
                score!=initialScore||!initialTags.contentEquals(tags.getText())||!initialNote.contentEquals(note.getText())||!entry.equals(data.id()),MoodCalendar.this::load));
            a.heading(data.date.format(LONG));
            LinearLayout choice=a.group();a.pad(choice,6,6);
            summary=a.add(choice,a.text("",17,g.ink,true),0);a.pad(summary,10,9);
            LinearLayout row=a.add(choice,a.box(true),0);
            for(int i=0;i<5;i++){
                final int value=i+1;
                buttons[i]=a.flex(row,a.action(""+value,()->{score=value;paint();}));
                buttons[i].setContentDescription(value+" 分，"+FEELING[value]);buttons[i].setTextSize(20);
            }
            LinearLayout range=a.add(choice,a.box(true),2);a.pad(range,12,4);
            a.flex(range,a.text(FEELING[1],14,g.secondary,false));
            range.addView(a.text(FEELING[5],14,g.secondary,false),-2,-2);
            a.heading("原因");
            tags=hub.field(a.group(),"如 工作，睡眠，朋友",initialTags,220,1);
            a.hint("选填，空格或逗号分隔，最多 8 个。");
            a.heading("想留下的话");
            note=hub.field(a.group(),"可以只写一句",initialNote,512,4);
            link=a.add(a.body,a.action("",()->pickDiary(0)),12);
            link.setText(data.id().isEmpty()?"关联当日日记":data.available()?"已关联  ·  "+data.letter[2]:"更换或解除原关联");
            if(data.saved!=null)hub.danger("删除这次评分","当天的原因和备注也会清除，日记保留。","删除",()->write(0,"","",""));
            paint();
        }
        private void paint(){
            for(int i=0;i<buttons.length;i++){
                boolean picked=score==i+1;
                buttons[i].setSelected(picked);buttons[i].setTextColor(picked?g.buttonText:g.accent);
                buttons[i].setBackground(g.touch(picked?g.button:0,13));
            }
            summary.setText(score==0?"这一天过得怎么样？":score+" 分  ·  "+FEELING[score]);
            a.mainAction("保存心情",score>0,()->{
                try{write(score,reasons(tags.getText().toString()),note.getText().toString(),entry);}
                catch(IllegalArgumentException invalid){tags.setError(invalid.getMessage());tags.requestFocus();}
            });
        }
        private void pickDiary(int pos){
            a.work("正在读取日记",db->rows(db,"mobileMoodLetters",data.date.toString(),""+pos),diaries->{
                if(diaries.isEmpty()&&entry.isEmpty()){a.message("这一天还没有日记");return;}
                List<String> choices=new ArrayList<>();choices.add("不关联日记");int selected=entry.isEmpty()?0:-1;
                for(int i=0;i<Math.min(PAGE,diaries.size());i++){
                    String[] r=diaries.get(i);if(r[0].equals(entry))selected=i+1;choices.add(r[1]);
                }
                AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle("关联当日日记")
                    .setSingleChoiceItems(choices.toArray(new String[0]),selected,(dialog,which)->{
                        dialog.dismiss();entry=which==0?"":diaries.get(which-1)[0];
                        link.setText(which==0?"关联当日日记":"已关联  ·  "+choices.get(which));
                    }).setNegativeButton("取消",null);
                if(pos>0)builder.setNeutralButton("上一页",(d,w)->pickDiary(pos-PAGE));
                if(diaries.size()>PAGE)builder.setPositiveButton("下一页",(d,w)->pickDiary(pos+PAGE));
                a.show(builder);
            });
        }
        private void write(int value,String reasons,String message,String source){
            note.setEnabled(false);tags.setEnabled(false);
            a.work(value==0?"正在删除":"正在保存",db->{data.save(db,value,reasons,message,source);return true;},
                ok->{a.message(value==0?"已删除评分":"已保存心情");load();},
                ()->{note.setEnabled(true);tags.setEnabled(true);});
        }
    }
}
