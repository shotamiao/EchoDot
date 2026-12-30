package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.function.*;
import static me.echodot.presence.RecordExchange.*;

/** Review first. The file chooser never commits an import. */
final class RecordTransfer implements AutoCloseable {
    private static final int OPEN=91,CREATE=92,PAGE=24;
    private static final String[] MODES={"导出","导入"};
    private final LibraryActivity a;
    private final Glass g;
    private final Scope scope=new Scope();
    private Book input;
    private Batch batch;
    private RecordPackage.Export output;
    private boolean importing,onlyHere=true;
    private int offset,filter;
    private String[] receipt;
    private String filename="";
    private TextView summary,limits,omissions,hiddenSelection;
    private final List<Runnable> updates=new ArrayList<>();
    RecordTransfer(LibraryActivity host){a=host;g=a.g;}
    public void close(){
        if(input!=null)input.close();
        input=null;batch=null;output=null;filename="";updates.clear();
    }
    void start(){
        settings();
        a.work("正在读取导入历史",db->{
            String version=db.revision();String[] info=db.record("mobileImportReceipt");
            return new String[]{info[0],info[1],version};
        },info->{receipt=info;settings();});
    }
    private void leave(){
        if(input==null){a.finish();return;}
        a.confirm("放弃这份文件的预览？","不会导入任何内容，临时副本会被清理。","放弃预览",()->{close();a.finish();});
    }
    private void settings(){
        batch=null;output=null;updates.clear();
        a.page("记录导入与导出",this::leave);
        a.segments(MODES,importing?1:0,index->{
            Runnable change=()->{close();importing=index==1;scope.files=RecordFiles.NONE;onlyHere=true;settings();};
            if(input!=null)a.confirm("切换到导出？","将清理当前文件的临时副本。","切换",change);else change.run();
        });
        if(importing){
            a.heading("来源");
            int fileCount=0;if(input!=null)for(Entry e:input.rows)fileCount+=e.files.size();
            a.row(a.group(),"file",input==null?"选择记录文件":filename,
                input==null?"支持回响导出的 JSON 或 ZIP":input.rows.size()+" 条可读记录  ·  "+fileCount+" 个附件  ·  点按更换",this::open);
            if(input==null)a.hint("这里只能导入普通记录。加密备份请到“同步、备份与回收站”恢复。");
            if(input!=null&&input.invalid!=0)a.hint(input.invalid+" 条记录不符合格式，已排除。");
        }
        a.heading("选择范围");
        LinearLayout group=a.group();
        List<String> kinds=new ArrayList<>();
        for(int i=0;i<scope.types.length;i++)if(scope.types[i])kinds.add(LifeStore.TYPES[i]);
        a.row(group,null,"记录类型",kinds.size()==scope.types.length?"全部七类":kinds.isEmpty()?"未选择":String.join("、",kinds),this::chooseTypes);
        String from=scope.from.isEmpty()?"不限":scope.from,to=scope.to.isEmpty()?"不限":scope.to;
        a.row(group,null,"记录日期",scope.from.isEmpty()&&scope.to.isEmpty()?"所有日期":from+" 至 "+to,this::range);
        a.toggle(group,"包含无日期记录",scope.undated,b->scope.undated=b);
        a.row(group,"attach","附件范围",RecordFiles.MODES[scope.files],()->a.choose("附件范围",RecordFiles.MODES,scope.files,i->{scope.files=i;settings();}));
        a.hint("按记录日期筛选，起止日都包含在内。有上级的记录需连同上级一起选择。");
        if(importing){
            LinearLayout privacy=a.group();
            TextView note=a.hint(privacyHint());
            note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            a.toggle(privacy,"新增记录仅存本机",onlyHere,b->{onlyHere=b;note.setText(privacyHint());});
        }else{
            a.hint("不导出受限记录、聊天、记忆、习惯和提醒。文件没有加密，请保存在可信位置。");
        }
        if(receipt!=null&&!"0".equals(receipt[0])){
            a.heading("上次导入");
            a.row(a.group(),"refresh","撤销导入的 "+receipt[0]+" 条记录",receipt[1].replace('T',' '),this::undo);
        }
        boolean valid=!kinds.isEmpty()&&(scope.from.isEmpty()||scope.to.isEmpty()||scope.from.compareTo(scope.to)<=0);
        if(!valid)a.hint(kinds.isEmpty()?"请至少选一种记录类型。":"结束日期不能早于开始日期。").setTextColor(g.warning);
        boolean pick=importing&&input==null;
        a.mainAction(pick?"选择文件":importing?"预览导入":"预览导出",valid,pick?this::open:this::prepare);
    }
    private String privacyHint(){
        return onlyHere?"仅本机记录不参与同步、导出、备份或 AI 引用。附件只保存在手机上。":
            "新增记录将按默认权限保存，可能参与同步、导出、备份和 AI 引用。附件仍只保存在手机上。";
    }
    private void chooseTypes(){
        boolean[] choices=scope.types.clone();
        a.show(new AlertDialog.Builder(a).setTitle("记录类型")
            .setMultiChoiceItems(LifeStore.TYPES,choices,(d,i,yes)->choices[i]=yes)
            .setNeutralButton("全部",(d,w)->{Arrays.fill(scope.types,true);settings();})
            .setNegativeButton("取消",null).setPositiveButton("完成",(d,w)->{
                System.arraycopy(choices,0,scope.types,0,choices.length);settings();
            }));
    }
    private void range(){
        String[] ranges={"最近 7 天","最近 30 天","设置开始日期","设置结束日期","不限日期"};
        a.show(new AlertDialog.Builder(a).setTitle("记录日期").setItems(ranges,(d,w)->{
            if(w==2||w==3){date(w==2);return;}
            LocalDate today=LocalDate.now();
            scope.from=w==4?"":today.minusDays(w==0?6:29).toString();
            scope.to=w==4?"":today.toString();scope.undated=w==4;settings();
        }).setNegativeButton("取消",null));
    }
    private void date(boolean from){
        String value=from?scope.from:scope.to;
        LocalDate day=value.isEmpty()?LocalDate.now():LocalDate.parse(value);
        DatePickerDialog picker=new DatePickerDialog(a,(v,y,m,d)->{
            String date=LocalDate.of(y,m+1,d).toString();
            if(from)scope.from=date;else scope.to=date;
            settings();
        },day.getYear(),day.getMonthValue()-1,day.getDayOfMonth());
        picker.setButton(DialogInterface.BUTTON_NEUTRAL,"清除",(d,w)->{if(from)scope.from="";else scope.to="";settings();});
        a.secure(picker);
    }
    private void open(){
        a.pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"),OPEN);
    }
    private static final class Source implements AutoCloseable {
        final Book book;final String title;
        Source(Book book,String title){this.book=book;this.title=title;}
        public void close(){book.close();}
    }
    void result(int request,int result,Intent data){
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null){output=null;return;}
        Uri uri=data.getData();ContentResolver cr=a.getContentResolver();
        if(request==OPEN){
            a.work("正在检查文件和附件",db->{
                RecordFiles.checkUri(uri);
                String title=RecordFiles.title(cr,uri);
                try(InputStream in=cr.openInputStream(uri)){return new Source(RecordPackage.read(a,in),title);}
            },source->{
                close();importing=true;input=source.book;filename=source.title;settings();
            });
        }else if(request==CREATE){
            RecordPackage.Export ready=output;output=null;
            Batch confirmed=batch;
            if(ready==null||confirmed==null||confirmed.incoming){a.message("预览已失效，请重新选择导出范围");return;}
            a.work("正在写入记录文件",db->{
                RecordFiles.checkUri(uri);
                confirmed.requireCurrent(db);
                if(!a.allowed(PrivateActivity.NOTES|PrivateActivity.ARCHIVE|PrivateActivity.MEDIA))throw new RecordFiles.Changed();
                RecordFiles.writeCreated(cr,uri,out->ready.write(db,out));
                return new Count(confirmed);
            },count->{settings();a.message("已导出 "+count.selected+" 条记录"+files(count));});
        }
    }
    private void prepare(){
        if(importing&&input==null){open();return;}
        Book source=input;
        a.work(importing?"正在对照本机记录":"正在筛选可导出记录",db->plan(db,scope,source),result->{
            batch=result;filter=offset=0;preview();
        });
    }
    private void undo(){
        String[] previous=receipt;
        a.confirm("撤销上次导入？","这 "+previous[0]+" 条记录会移入回收站，附件会保留在“未关联”中。若有改动或新关联，将保留整批。已发送的副本无法收回。","撤销导入",()->
            a.work("正在核对并撤销",db->{
                RecordExchange.undo(db,previous[2],a.getSharedPreferences("life_focus",0).getString("task",""));
                return previous[0];
            },n->{receipt=null;a.setResult(Activity.RESULT_OK);settings();a.message("已将 "+n+" 条记录移入回收站");},()->{
                // A stale receipt must not be retried without a fresh review.
                receipt=null;settings();
            }));
    }
    private boolean inFilter(Entry e){
        return filter==0||filter==1&&e.conflict||filter==2&&e.duplicate||filter==3&&!e.selectable();
    }
    private String outsideFilter(){
        if(filter==0)return "";
        int hidden=0;
        for(Entry e:batch.rows)if(!inFilter(e)&&e.selected())hidden++;
        return hidden==0?"":"另有 "+hidden+" 条已选记录在当前筛选外，计入本次"+(importing?"导入":"导出")+"。";
    }
    private void preview(){
        a.page(importing?"预览导入":"预览导出",this::settings);
        updates.clear();
        Count count=new Count(batch);
        summary=a.add(a.body,a.text("",23,g.ink,true),2);a.pad(summary,8,1);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        List<String> reasons=new ArrayList<>();
        if(batch.hidden>0)reasons.add("受限 "+batch.hidden);
        if(batch.invalid>0)reasons.add("格式异常 "+batch.invalid);
        if(batch.filtered>0)reasons.add("范围外 "+batch.filtered);
        if(count.duplicates>0)reasons.add("重复 "+count.duplicates);
        if(count.conflicts>0)reasons.add("同名 "+count.conflicts);
        if(!reasons.isEmpty())a.hint(String.join("  ·  ",reasons));
        if(importing)a.hint("重复项自动跳过。同名项需手动勾选为新副本，不会覆盖原记录。"+(onlyHere?"新增内容仅存本机。":"新增内容按默认权限保存。"));
        hiddenSelection=a.hint("");hiddenSelection.setTextColor(g.accent);
        omissions=a.hint("");omissions.setTextColor(g.warning);
        limits=a.hint("");limits.setTextColor(g.warning);
        if(!batch.rows.isEmpty()){
            LinearLayout tools=a.add(a.body,a.box(true),6);
            String[] names={"全部","同名","重复","无法选取"};
            a.flex(tools,a.action(names[filter]+"  ▾",()->a.choose("筛选预览",names,filter,n->{filter=n;offset=0;preview();})));
            a.flex(tools,a.action(importing?"推荐选择":"全选",()->{
                for(Entry row:batch.rows)if(inFilter(row))row.checked=row.selectable()&&(!importing||!row.conflict&&!row.duplicate);
                update();
            }));
            a.flex(tools,a.action("清空",()->{for(Entry row:batch.rows)if(inFilter(row))row.checked=false;update();}));
        }
        List<Entry> rows=new ArrayList<>();
        for(Entry e:batch.rows)if(inFilter(e))rows.add(e);
        if(rows.isEmpty())a.hint(filter==0?"没有符合条件的记录，返回后可以调整日期或类型。":"此分类没有记录。");
        else{
            a.hint("点按记录查看详情。批量选择只影响当前筛选的所有页，下级随上级选择。");
            LinearLayout list=a.group();
            for(int i=offset;i<Math.min(offset+PAGE,rows.size());i++)entry(list,rows.get(i));
            a.pages(offset,offset+PAGE<rows.size(),PAGE,next->{offset=next;preview();});
        }
        update();
    }
    private void entry(LinearLayout list,Entry e){
        a.divide(list);
        LinearLayout line=a.add(list,a.box(true),0);
        CheckBox check=new CheckBox(a);check.setMinHeight(g.dp(52));check.setMinWidth(g.dp(48));check.setGravity(Gravity.CENTER);
        check.setContentDescription((e.conflict&&importing?"另存一份 ":"选择 ")+e.row[2]);line.addView(check,-2,-2);
        LinearLayout labels=a.flex(line,a.box(false));
        labels.setBackground(g.touch(0,12));a.pad(labels,4,11);labels.setMinimumHeight(g.dp(52));
        TextView title=a.add(labels,a.text(e.row[2],16,g.ink,true),0);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        TextView info=a.add(labels,a.text("",14,g.secondary,false),3);
        labels.setOnClickListener(v->details(e));
        labels.setFocusable(true);
        ImageView detail=new ImageView(a);detail.setImageDrawable(g.icon("next",15,g.secondary));a.pad(detail,10,0);
        line.addView(detail,-2,-2);line.setOnClickListener(v->details(e));
        check.setOnClickListener(v->{e.checked=check.isChecked();update();});
        updates.add(()->{
            check.setEnabled(e.selectable()&&!e.depends());check.setChecked(e.selected());
            info.setText(LifeStore.TYPES[e.kind()]+(e.row[4].isEmpty()?"":"  ·  "+e.row[4])+
                (e.files.isEmpty()?"":"  ·  "+e.files.size()+" 个附件")+"  ·  "+e.reason(importing));
            info.setTextColor(!e.blocked.isEmpty()||e.conflict&&!e.selected()?g.warning:g.secondary);
        });
    }
    private void details(Entry e){
        List<String> lines=new ArrayList<>();
        lines.add(LifeStore.TYPES[e.kind()]+"  ·  "+e.reason(importing));
        if(!e.row[4].isEmpty())lines.add(e.row[4]+"  "+e.row[5]+(e.row[6].isEmpty()?"":" – "+e.row[6]));
        if(e.parent!=null&&e.blocked.isEmpty())lines.add("上级  "+e.parent.row[2]);
        if(!e.meta[0].isEmpty())lines.add("截止  "+e.meta[0]);
        if(e.kind()==3)lines.add(e.row[8].equals("1")?"已完成":"未完成");
        if(!e.row[3].isEmpty())lines.add(e.row[3]);
        if(e.omitted>0)lines.add("另有 "+e.omitted+" 个范围外的附件");
        for(RecordFiles.Item f:e.files)lines.add(f.name+"  ·  "+RecordFiles.size(f.bytes));
        if(!e.comparison.isEmpty())lines.add(e.comparison);
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle(e.row[2]).setMessage(String.join("\n\n",lines)).setNegativeButton("关闭",null);
        if(e.selectable()&&!e.depends())dialog.setPositiveButton(e.checked?"取消选择":importing&&e.conflict?"另存为副本":"选择",
            (d,w)->{e.checked=!e.checked;update();});
        a.show(dialog);
    }
    private static String files(Count c){return c.files==0?"":"  ·  "+c.files+" 个附件  ·  "+RecordFiles.size(c.bytes);}
    private void update(){
        for(Runnable run:updates)run.run();
        Count count=new Count(batch);
        summary.setText("已选 "+count.selected+" 条  ·  跳过 "+count.skipped+" 条"+files(count));
        String hidden=outsideFilter();
        hiddenSelection.setText(hidden);hiddenSelection.setVisibility(hidden.isEmpty()?View.GONE:View.VISIBLE);
        omissions.setVisibility(count.omitted==0?View.GONE:View.VISIBLE);
        omissions.setText("已选记录中有 "+count.omitted+" 个附件不在范围内。可返回调整附件范围。");
        limits.setText(count.fits()?"":"所选附件超过 256 个或 48 MB，请减少选择。");
        limits.setVisibility(count.fits()?View.GONE:View.VISIBLE);
        a.mainAction(importing?"导入 "+count.selected+" 条":"导出 "+(count.files==0?"JSON":"ZIP"),count.selected>0&&count.fits(),()->confirm(count));
    }
    private void confirm(Count count){
        String selected=count.selected+" 条记录"+files(count);
        String omitted=outsideFilter()+(count.omitted==0?"":"\n本次不包含 "+count.omitted+" 个范围外的附件。");
        Batch confirmed=batch;
        if(importing){
            String notice=onlyHere?"仅存本机，不同步、不导出、不提供给 AI。":"按默认权限保存，可能参与同步、备份和 AI 引用。";
            if(receipt!=null&&!"0".equals(receipt[0]))notice+="\n本次成功后只能撤销这一批。";
            final boolean local=onlyHere;
            a.confirm("导入 "+selected+"？",notice+omitted+"\n不会覆盖原记录或创建提醒。","确认导入",()->
                a.work("正在保存记录",db->{
                    if(!a.allowed(PrivateActivity.NOTES|PrivateActivity.ARCHIVE|PrivateActivity.MEDIA))throw new RecordFiles.Changed();
                    confirmed.add(db,local);return count.selected;
                },n->{
                    close();a.setResult(Activity.RESULT_OK);a.message("已新增 "+n+" 条记录，可撤销上次导入");start();
                }));
        }else{
            a.confirm("导出 "+selected+"？","导出文件未加密，任何拿到文件的人都能读取。"+
                (count.files>0?"附件保留原始内容，照片可能含拍摄地点。":"")+"请选择可信的本机位置。"+omitted,"选择位置",()->
                a.work("正在生成记录清单",db->new RecordPackage.Export(db,confirmed),ready->{
                    output=ready;
                    a.pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(ready.zip()?"application/zip":"application/json")
                        .putExtra(Intent.EXTRA_TITLE,"EchoDot-"+LocalDate.now()+(ready.zip()?".zip":".json")),CREATE);
                }));
        }
    }
}
