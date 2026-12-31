package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.widget.*;
import java.time.LocalDate;
import static me.echodot.presence.HabitSchedule.*;

final class HabitForm {
    private final HabitTracker tracker;
    private final ReviewHub hub;
    private final LibraryActivity a;
    private final Habit original;
    private final Rule initial;
    private final String title;
    private LocalDate start;
    private int mask,interval;
    private boolean local=true;
    private EditText name;
    private TextView frequency,date;

    HabitForm(HabitTracker tracker,Habit item){
        this.tracker=tracker;hub=tracker.hub;a=hub.a;original=item;
        title=item==null?"":item.name;
        start=item==null?tracker.snapshot().today:item.start;
        initial=item==null?new Rule(start,127,1,0):item.rule(tracker.snapshot().today);
        mask=initial.mask;interval=initial.interval;
    }
    private boolean changed(){
        return !title.contentEquals(name.getText())||frequencyChanged()||
            (original==null&&(!local||!start.equals(tracker.snapshot().today)));
    }
    private boolean frequencyChanged(){return mask!=initial.mask||interval!=initial.interval;}
    private Rule current(){
        LocalDate anchor=original==null?start:frequencyChanged()?tracker.snapshot().today:initial.anchor;
        return new Rule(anchor,mask,interval,initial.pause);
    }
    void open(){
        a.page(original==null?"新建习惯":"编辑习惯",()->hub.leave(changed(),tracker::cancel));
        a.heading("习惯名称");
        name=hub.field(a.group(),"比如，睡前读十分钟",title,48,1);
        name.setSingleLine(true);
        a.heading("打卡安排");
        LinearLayout schedule=a.group();
        frequency=a.add(schedule,a.action(current().label(),this::choose),0);
        frequency.setContentDescription("频率，"+current().label());
        if(original==null){
            a.divide(schedule);
            date=a.add(schedule,a.action("从 "+start+" 开始",()->hub.pick(start,d->{
                start=d;date.setText("从 "+start+" 开始");
            })),0);
            a.toggle(a.group(),"仅保存在这台手机",local,on->local=on);
            a.hint("关闭后，习惯名称和完成打卡可随生活资料同步。频率、暂停和跳过只留在此手机。");
        }else{
            a.hint("修改频率从今天起生效，不重算过去。已有打卡会保留。");
            if(initial.pause==1)a.hint("当前已暂停。保存后仍需手动恢复打卡。");
        }
        a.mainAction(original==null?"保存习惯":"保存修改",true,this::save);
    }
    private void choose(){
        int index=interval>1?4:mask==127?0:mask==31?1:mask==96?2:3;
        a.choose("打卡频率",new String[]{"每天","周一至周五","周末","选择每周的日期","每隔固定天数"},index,i->{
            if(i<3)apply(new int[]{127,31,96}[i],1);
            else if(i==3)weekdays();
            else spacing();
        });
    }
    private void weekdays(){
        String[] labels=new String[7];boolean[] checked=new boolean[7];
        for(int i=0;i<7;i++){labels[i]="周"+WEEK.charAt(i);checked[i]=(mask&(1<<i))!=0;}
        AlertDialog dialog=a.show(new AlertDialog.Builder(a).setTitle("每周打卡日")
            .setMultiChoiceItems(labels,checked,(d,i,on)->checked[i]=on)
            .setNegativeButton("取消",null).setPositiveButton("完成",null));
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            int days=0;for(int i=0;i<7;i++)if(checked[i])days|=1<<i;
            if(days==0){a.message("请至少选一天");return;}
            dialog.dismiss();apply(days,1);
        });
    }
    private void spacing(){
        NumberPicker days=new NumberPicker(a);days.setMinValue(2);days.setMaxValue(365);
        days.setWrapSelectorWheel(false);days.setValue(Math.max(interval,2));days.setSaveEnabled(false);
        a.show(new AlertDialog.Builder(a).setTitle("每几天一次").setView(days).setNegativeButton("取消",null)
            .setPositiveButton("完成",(dialog,n)->{days.clearFocus();apply(127,days.getValue());}));
    }
    private void apply(int newMask,int spacing){
        mask=newMask;interval=spacing;frequency.setText(current().label());
        frequency.setContentDescription("频率，"+current().label());
    }
    private void save(){
        String value=name.getText().toString().trim();
        if(value.isEmpty()||value.indexOf(0)>=0){name.setError("请填写习惯名称");name.requestFocus();return;}
        Rule rule=current();name.setEnabled(false);
        a.work("正在保存习惯",db->{
            if(original==null)return HabitSchedule.create(db,value,start,rule,local?1:0);
            tracker.snapshot().edit(db,original,value,rule);
            return original.id;
        },id->{a.message("习惯已保存");tracker.saved(id);},()->name.setEnabled(true));
    }
}
