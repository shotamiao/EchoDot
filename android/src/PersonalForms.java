package me.echodot.presence;

import android.app.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.function.*;
import static me.echodot.presence.ReviewStore.*;

/** In-place, private form controls. Changing a picker never recreates the text fields. */
final class PersonalForms {
    final ReviewHub hub;
    final LibraryActivity a;
    final Glass g;
    PersonalForms(ReviewHub hub){this.hub=hub;a=hub.a;g=hub.g;}
    final class Editor {
        BooleanSupplier dirty=()->false;
        Editor(String title,Runnable back){a.page(title,()->hub.leave(dirty.getAsBoolean(),back));}
    }
    void afterReminder(boolean scheduled,Runnable done){
        if(!scheduled||LifeReminder.notificationsEnabled(a)){done.run();return;}
        AlertDialog d=a.show(new AlertDialog.Builder(a).setTitle("提醒已存入通知中心")
            .setMessage("当前通知已关闭，到时只能在应用内查看。可以前往通知设置检查生活提醒和系统权限。")
            .setNegativeButton("知道了",null).setPositiveButton("通知设置",(dialog,which)->{
                if(!a.ready())return;
                a.setResult(Activity.RESULT_OK,new android.content.Intent().putExtra("noticeSettings",true));a.finish();
            }));
        d.setOnDismissListener(dialog->{if(!a.isFinishing()&&!a.isDestroyed())a.whenAccessible(done);});
    }
    static String value(EditText e){return e.getText().toString().trim();}
    EditText line(LinearLayout group,String label,String hint,String initial,int max){
        a.divide(group);
        TextView title=a.add(group,a.text(label,14,g.secondary,false),11);
        title.setPadding(g.dp(15),0,g.dp(15),0);
        EditText e=hub.field(group,hint,initial,max,1);
        e.setSingleLine(true);e.setId(View.generateViewId());title.setLabelFor(e.getId());
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        return e;
    }
    EditText number(LinearLayout group,String label,String hint,String initial,int max,boolean decimal){
        EditText e=line(group,label,hint,initial,max);
        e.setInputType(InputType.TYPE_CLASS_NUMBER|(decimal?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        return e;
    }
    final class Option {
        final String name;
        final TextView text;
        final LinearLayout row;
        Option(LinearLayout group,String name,String value,Runnable click){
            this.name=name;a.divide(group);row=a.add(group,a.box(true),0);row.setMinimumHeight(g.dp(54));
            row.setBackground(g.touch(0,13));row.setOnClickListener(v->{if(a.ready())click.run();});
            row.setFocusable(true);a.pad(row,15,11);
            a.flex(row,a.text(name,16,g.ink,false));
            text=a.flex(row,a.text(value,16,g.accent,true));text.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            set(value);
        }
        void set(String value){text.setText(value);row.setContentDescription(name+"，"+value);}
    }
    final class Choice {
        final String[] options;
        final Option button;
        int index;
        IntConsumer changed;
        Choice(LinearLayout group,String name,String[] labels,int selected){
            index=selected;options=labels;
            button=new Option(group,name,labels[index],()->a.choose(name,options,index,this::set));
        }
        void set(int at){index=at;button.set(options[at]);if(changed!=null)changed.accept(at);}
    }
    final class DateField {
        final Option button;
        final boolean week;
        LocalDate date;
        Consumer<LocalDate> changed;
        DateField(LinearLayout group,String name,LocalDate initial,boolean monday){
            week=monday;date=initial;
            button=new Option(group,name,format(),()->pickDate(date==null?LocalDate.now():date,this::set));
        }
        String format(){return date==null?"选择日期":date.format(LONG);}
        void set(LocalDate d){
            date=week&&d!=null?CourseStore.monday(d):d;
            button.set(format());if(changed!=null)changed.accept(date);
        }
    }
    final class TimeField {
        final Option button;
        int minutes;
        TimeField(LinearLayout group,String name,int initial){
            minutes=initial;
            button=new Option(group,name,AgendaMath.hhmm(initial),()->pickTime(minutes,this::set));
        }
        void set(int value){minutes=value;button.set(AgendaMath.hhmm(value));}
    }
    void pickDate(LocalDate date,Consumer<LocalDate> result){
        DatePickerDialog dialog=new DatePickerDialog(a,(v,y,m,d)->{
            if(a.ready())result.accept(LocalDate.of(y,m+1,d));
        },date.getYear(),date.getMonthValue()-1,date.getDayOfMonth());
        a.secure(dialog);
    }
    void pickTime(int minutes,IntConsumer result){
        a.secure(new TimePickerDialog(a,(view,h,m)->{
            if(a.ready())result.accept(h*60+m);
        },minutes/60,minutes%60,true));
    }
    void switcher(String caption,boolean previous,boolean next,String unit,IntConsumer step,Runnable pick){
        LinearLayout line=a.add(a.body,a.box(true),8);
        for(int dir:new int[]{-1,1}){
            if(dir==1)a.flex(line,a.action(caption,pick));
            boolean enabled=dir<0?previous:next;
            TextView arrow=a.action("",()->step.accept(dir));
            arrow.setCompoundDrawablesWithIntrinsicBounds(g.icon(dir<0?"back":"next",20,enabled?g.accent:g.secondary),null,null,null);
            arrow.setContentDescription((dir<0?"上一":"下一")+unit);
            arrow.setEnabled(enabled);arrow.setAlpha(enabled?1f:.35f);line.addView(arrow,-2,-2);
        }
    }
    void save(String label,boolean alarms,Consumer<LifeStore> change,Runnable done){
        a.work(label,db->{
            change.accept(db);
            if(alarms)try{LifeReminder.schedule(a,db);}catch(RuntimeException ignored){return false;}
            return true;
        },ok->{
            a.setResult(Activity.RESULT_OK);
            if(!ok)a.message("已保存。提醒未能刷新，请重新打开通知中心。");
            done.run();
        });
    }
}
