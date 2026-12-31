package me.echodot.presence;

import android.app.*;
import android.content.res.ColorStateList;
import android.widget.*;
import java.time.LocalDate;
import static me.echodot.presence.ReviewStore.*;

/** Local archive affects only the Android goal list, never a child task or its reminder. */
final class GoalShelf {
    private final ReviewHub hub;
    private final LibraryActivity a;
    private final Glass g;
    private final Runnable parent;
    private boolean archived;
    private int pos,y;
    GoalShelf(ReviewHub hub,Runnable back){this.hub=hub;parent=back;a=hub.a;g=a.g;}
    void show(int page){
        pos=page;
        a.work("正在读取目标",db->rows(db,"mobileReviewGoals",archived?"1":"0",""+pos),items->{
            if(items.isEmpty()&&pos>0){show(pos-PAGE);return;}
            a.page("目标进度",parent);
            a.segments(new String[]{"我的目标","已归档"},archived?1:0,i->{archived=i==1;y=0;show(0);});
            if(items.isEmpty())a.hint(archived?"这里还没有归档的目标。":"在计划里添加目标，再用里程碑和待办拆解它。");
            else{
                LinearLayout group=a.group();
                for(int i=0;i<Math.min(items.size(),PAGE);i++){
                    String[] item=items.get(i);
                    a.row(group,null,item[1],progress(item)+(item[4].isEmpty()?"":"  ·  "+item[4]+" 实现"),()->{
                        y=a.readingPosition();details(item);
                    });
                }
                a.hint(archived?"归档只收起这台手机目标列表里的项目，待办和提醒照常。":"手机上勾完最后一项待办时会记下首次实现日期。旧目标可手动补记。");
            }
            a.pages(pos,items.size()>PAGE,PAGE,n->{y=0;show(n);});
            if(y>0){a.restorePosition(y);y=0;}
        },()->{
            a.page("目标进度",parent);a.mainAction("重试",true,()->show(pos));
        });
    }
    private String progress(String[] item){
        return "0".equals(item[2])?"还没有待办":item[3]+"/"+item[2]+" 项完成";
    }
    private void details(String[] item){
        String id=item[0],old=item[4];
        a.work("正在整理下一步",db->rows(db,"mobileGoalNext",id),next->{
            a.page(archived?"已归档目标":"目标进度",()->show(pos));
            TextView title=a.add(a.body,a.text(item[1],24,g.ink,true),6);a.pad(title,8,6);
            int total=Integer.parseInt(item[2]),done=Integer.parseInt(item[3]);
            if(total>0){
                ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
                bar.setMax(total);bar.setProgress(done);bar.setProgressTintList(ColorStateList.valueOf(g.accent));
                bar.setContentDescription(progress(item));a.add(a.body,bar,10);a.pad(bar,9,0);
            }
            a.hint(progress(item)+(total==0?"":"  ·  "+Math.round(100d*done/total)+"%"));
            if(!next.isEmpty()){
                a.heading("下一步");LinearLayout list=a.group();
                for(String[] row:next)a.row(list,null,row[1],row[2],()->a.finishWith(row[0]));
            }
            if(total>0)a.row(a.group(),"check","查看全部待办","共 "+total+" 项，包含已完成的待办",()->tasks(item,0));
            LinearLayout group=a.group();
            a.row(group,"file","编辑目标",null,()->a.finishWith(id));
            a.row(group,"clock",old.isEmpty()?"补记实现日期":"首次实现于 "+old,"不改变待办状态",
                ()->hub.pick(old.isEmpty()?hub.day:parse(old),d->saveDate(item,d.toString())));
            if(!old.isEmpty())a.row(group,null,"清除实现日期",null,()->a.confirm("清除实现日期？","进度与待办会保留。","清除",()->saveDate(item,"")));
            if(archived)a.hint(item[5]+" 在本机归档");
            a.mainAction(archived?"恢复目标":"归档目标",true,()->{
                if(archived)archive(item);
                else a.confirm("归档这个目标？","在此手机的目标列表中收起，可随时恢复。相关待办和提醒将保留。","归档",()->archive(item));
            });
        });
    }
    private void tasks(String[] item,int position){
        a.work("正在读取待办",db->rows(db,"mobileGoalTasks",item[0],""+position),tasks->{
            a.page("全部待办",()->details(item));
            a.heading(item[1]);
            if(tasks.isEmpty())a.hint("这一页没有待办。");
            else{
                LinearLayout list=a.group();
                for(int i=0;i<Math.min(PAGE,tasks.size());i++){
                    String[] task=tasks.get(i);
                    boolean done="1".equals(task[3]);
                    a.row(list,done?"check":null,task[1],(done?"已完成":"待完成")+(task[2].isEmpty()?"":"  ·  "+task[2]),()->a.finishWith(task[0]));
                }
            }
            a.pages(position,tasks.size()>PAGE,PAGE,next->tasks(item,next));
        });
    }
    private void saveDate(String[] item,String date){
        String id=item[0];
        a.work("正在保存实现日期",db->{
            db.atomic(()->{
                if(db.record("mobileReviewGoal",id)==null)throw new RecordFiles.Changed();
                String[] m=db.record("mobileMoment",id);
                if(!item[4].equals(m==null?"":m[0]))throw new RecordFiles.Changed();
                saveMoment(db,id,date,m!=null&&"1".equals(m[1]));db.execute("mobileTouch");
            });return true;
        },ok->{
            a.setResult(Activity.RESULT_OK);item[4]=date;details(item);
        });
    }
    private void archive(String[] item){
        a.work("正在更新目标",db->{
            String id=item[0];
            db.atomic(()->{
                String[] row=db.one(id);
                if(row==null||!"4".equals(row[1])||!item[1].equals(row[2])||archived!=(db.record("mobileGoalArchived",id)!=null))throw new RecordFiles.Changed();
                if(archived)db.execute("mobileGoalUnarchive",id);else db.execute("mobileGoalArchive",id,LocalDate.now().toString());
                db.execute("mobileTouch");
            });return true;
        },ok->{a.setResult(Activity.RESULT_OK);a.message(archived?"已移回我的目标":"目标已归档");show(pos);});
    }
}
