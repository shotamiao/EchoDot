package me.echodot.presence;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;
import org.json.*;
import java.util.function.BiConsumer;
import static me.echodot.presence.PrivateActivity.*;
import static me.echodot.presence.ReviewStore.*;

/** Ignore undated entries. Device status and communication history are never sources. */
final class ReviewMoments {
    private final ReviewHub hub;
    private final LibraryActivity a;
    private final Glass g;
    ReviewMoments(ReviewHub hub){this.hub=hub;a=hub.a;g=a.g;}
    private void check(int mask){if(!a.allowed(mask))throw new RecordFiles.Changed();}
    private void send(String target){
        a.setResult(Activity.RESULT_OK,new Intent().putExtra("reviewTarget",target));a.finish();
    }
    void load(boolean hidden,int offset){
        if(a.allowed(MEDIA))a.requireModules(MEDIA,()->load(hidden,offset,true));
        else load(hidden,offset,false);
    }
    private void load(boolean hidden,int offset,boolean photos){
        LocalDate day=hub.day;
        a.work("正在整理往事",db->{
            check(NOTES|(photos?MEDIA:0));
            return rows(db,"mobileMoments",day.toString().substring(5),day.withDayOfYear(1).toString(),
                photos?"1":"0",hidden?"1":"0",""+offset);
        },items->{
            if(hidden)a.page("已隐藏的往事",hub::settings);
            else{
                hub.page();
                hub.dateBar(day.format(LONG),day.minusDays(1),day.plusDays(1),"日");
                LinearLayout actions=hub.actions();
                actions.addView(a.action("共同回忆",()->memories(false,0,hub.returnHere())),-2,-2);
            }
            if(!photos)a.row(a.group(),"lock","解锁后查看照片",null,()->a.requireModules(MEDIA,()->load(hidden,0)));
            LinearLayout group=null;String prior="";
            for(int i=0;i<Math.min(items.size(),PAGE);i++){
                String[] r=items.get(i);
                LocalDate date=parse(r[4]);
                String label=hidden?(r[4].isEmpty()?"无日期":date.format(LONG)):date.getYear()+"年";
                if(!label.equals(prior)){a.heading(label);group=a.group();prior=label;}
                String detail=LifeStore.TYPES[Integer.parseInt(r[1])];
                if(!"0".equals(r[5]))detail+="  ·  "+r[5]+" 张照片";
                if(!r[3].trim().isEmpty())detail+="\n"+limited(r[3],56);
                a.row(group,"0".equals(r[5])?null:"image",r[2],detail,
                    ()->inspect(r,photos,()->load(hidden,offset)));
            }
            if(items.isEmpty())a.hint(hidden?"这里还没有隐藏的记录。":"往年的 "+day.format(SHORT)+" 没有可回看的往事。");
            a.pages(offset,items.size()>PAGE,PAGE,n->load(hidden,n));
            if(!hidden)a.row(a.group(),"check","补记目标实现日期",null,()->hub.goals(0));
        },()->hub.readFailed(()->load(hidden,offset)));
    }
    private static final class Detail {
        String[] row,meta;boolean canShare;
        List<RecordFiles.Item> images=Collections.emptyList();
    }
    private void inspect(String[] shown,boolean photos,Runnable back){
        String id=shown[0];
        a.work("正在读取原记录",db->{
            check(NOTES|(photos?MEDIA:0));
            Detail info=new Detail();
            info.row=db.one(id);info.meta=db.record("mobileMoment",id);
            if(info.row==null||!info.row[1].equals(shown[1])||!info.row[2].equals(shown[2])||
                db.record("mobilePlainEntry",id)==null||!shown[6].equals(info.meta==null?"0":info.meta[1]))throw new RecordFiles.Changed();
            info.canShare=db.record("mobileAllowedEntry",id)!=null;
            if(photos)info.images=RecordFiles.list(db,id,RecordFiles.IMAGES);
            return info;
        },info->{
            a.page("1".equals(shown[6])?"隐藏的往事":"那年今日",back);
            boolean hidden="1".equals(shown[6]);
            String when=info.meta==null?"":info.meta[0];
            a.heading(!when.isEmpty()?"目标实现于 "+when:info.row[4].isEmpty()?"未设日期":info.row[4]);
            TextView title=a.add(a.body,a.text(info.row[2],24,g.ink,true),6);a.pad(title,8,3);
            if(!info.row[3].isEmpty()){
                TextView body=a.add(a.body,a.text(info.row[3],17,g.ink,false),6);
                if(Integer.parseInt(info.row[1])<=2)body.setText(NoteFormat.render(info.row[3],g));
                body.setLineSpacing(0,1.25f);a.pad(body,8,4);
            }
            if(!info.images.isEmpty()){
                a.heading("照片");LinearLayout gallery=a.group();
                for(int i=0;i<info.images.size();i++){
                    final int index=i;
                    a.row(gallery,"image",info.images.get(i).name,null,()->picture(info.images,index,()->inspect(shown,photos,back)));
                }
            }
            LinearLayout actions=a.group();
            a.row(actions,"file","打开原记录",null,()->a.finishWith(id));
            Runnable toggle=()->a.work("正在保存显示设置",db->{
                db.atomic(()->{
                    verify(info.row,db.one(id));verify(info.meta,db.record("mobileMoment",id));
                    saveMoment(db,id,when,!hidden);db.execute("mobileTouch");
                });return true;
            },ok->{a.message(hidden?"已恢复显示":"可在回顾设置里恢复显示");back.run();});
            a.row(actions,null,hidden?"恢复显示":"在那年今日隐藏","原记录会保留",toggle);
            if(!hidden&&info.canShare)a.mainAction("只选这条去聊",true,()->send("entry:"+id));
            else if(!info.canShare)a.hint("这条记录有隐私限制，只能在本机回看。");
        });
    }
    private void picture(List<RecordFiles.Item> files,int index,Runnable back){
        RecordFiles.Item file=files.get(index);
        a.work("正在读取图片",db->{
            check(MEDIA|NOTES);
            String[] row=db.record("mobileFile",file.id);
            if(row==null||!"1".equals(row[6])||!file.owner.equals(row[5])||db.record("mobilePlainEntry",file.owner)==null)
                throw new RecordFiles.Changed();
            Bitmap image=file.thumbnail(db);
            if(image==null)throw new RecordFiles.Problem("这张照片暂时无法预览。");
            return image;
        },image->{
            a.page("照片  "+(index+1)+" / "+files.size(),back);
            ImageView picture=a.add(a.body,new ImageView(a),8);
            picture.setAdjustViewBounds(true);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setContentDescription(file.name);picture.setImageBitmap(image);
            a.hint(file.name);
            if(files.size()>1){
                LinearLayout line=a.add(a.body,a.box(true),8);
                if(index>0)a.flex(line,a.action("上一张",()->picture(files,index-1,back)));
                if(index+1<files.size())a.flex(line,a.action("下一张",()->picture(files,index+1,back)));
            }
        });
    }
    private static final class Book {
        String role=ORIGINAL,name="小铃";
        final Map<String,String> entries=new LinkedHashMap<>();
        final Map<String,String[]> dates=new HashMap<>();
    }
    private Book readBook(LifeStore db)throws Exception{
        check(CHAT|NOTES|MEMORY);
        Book book=new Book();
        ChatVault vault=new ChatVault(a.getApplicationContext());
        String raw;
        try{raw=vault.visible("root",true);}finally{vault.close();}
        if(raw==null)throw new RecordFiles.Problem("暂时无法解锁当前角色的资料。");
        if(!raw.isEmpty()){
            JSONObject root=new JSONObject(raw);book.role=root.getString("active");
            JSONArray roles=root.getJSONArray("roles");
            JSONObject active=null;
            for(int i=0;i<roles.length();i++){
                JSONObject role=roles.getJSONObject(i);
                if(book.role.equals(role.getString("id"))&&!role.optBoolean("archived")){active=role;break;}
            }
            if(active==null||!book.role.matches("[0-9a-f]{32}"))throw new RecordFiles.Changed();
            book.name=active.getString("name");
            if(!ORIGINAL.equals(book.role)){
                JSONArray entries=active.getJSONArray("memories");
                for(int i=0;i<entries.length();i++){
                    JSONArray memory=entries.getJSONArray(i);
                    book.entries.put(memory.getString(0),memory.getString(1));
                }
            }
        }
        if(ORIGINAL.equals(book.role))for(String[] r:rows(db,"studioMemory"))book.entries.put(r[0],r[1]);
        for(String[] r:rows(db,"mobileMemoryDays",book.role))book.dates.put(r[0],r);
        check(CHAT|NOTES|MEMORY);return book;
    }
    void memories(boolean manage,int pos,Runnable back){
        a.requireModules(CHAT|MEMORY,()->a.work("正在读取当前角色的记忆",this::readBook,book->{
            a.page(manage?"管理共同回忆":"共同回忆",back);
            String md=hub.day.toString().substring(5);
            List<String> ids=new ArrayList<>();
            for(String id:book.entries.keySet()){
                String[] mark=book.dates.get(id);
                if(manage||(mark!=null&&"0".equals(mark[2])&&mark[1].endsWith("-"+md)&&parse(mark[1]).getYear()<hub.day.getYear()))ids.add(id);
            }
            ids.sort((x,y)->date(book,y).compareTo(date(book,x)));
            a.heading(book.name+(manage?" 的记忆":"  ·  "+hub.day.format(SHORT)));
            if(manage)a.hint("选择一条记忆，标出实际发生的日期。只有同一角色能在往年同日看到它。");
            if(ids.isEmpty())a.hint(manage?"还没有保存记忆。":"往年这一天还没有标过日期的共同回忆。");
            else{
                LinearLayout group=a.group();
                for(int i=pos;i<Math.min(pos+PAGE,ids.size());i++){
                    String id=ids.get(i);String[] mark=book.dates.get(id);
                    a.row(group,null,limited(book.entries.get(id),76),mark==null?"标注日期":mark[1]+("1".equals(mark[2])?"  ·  已隐藏":""),
                        ()->memory(book,id,manage,()->memories(manage,Math.min(pos,(ids.size()-1)/PAGE*PAGE),back)));
                }
            }
            a.pages(pos,ids.size()>pos+PAGE,PAGE,n->memories(manage,n,back));
            if(!manage)a.mainAction("管理共同回忆",true,()->memories(true,0,()->memories(false,0,back)));
        }));
    }
    private String date(Book book,String id){String[] row=book.dates.get(id);return row==null?"":row[1];}
    private void memory(Book book,String id,boolean manage,Runnable back){
        String[] mark=book.dates.get(id);
        boolean hidden=mark!=null&&"1".equals(mark[2]);
        a.page(book.name+" 的记忆",back);
        a.heading(mark==null?"还没有标注日期":mark[1]);
        TextView text=a.add(a.body,a.text(book.entries.get(id),19,g.ink,false),8);a.pad(text,10,6);
        BiConsumer<String,Boolean> write=(date,hide)->a.work("正在保存回忆设置",db->{
            Book latest=readBook(db);
            if(!book.role.equals(latest.role)||!book.entries.get(id).equals(latest.entries.get(id)))throw new RecordFiles.Changed();
            db.atomic(()->{
                verify(mark,db.record("mobileMemoryMark",book.role,id));
                if(date.isEmpty())db.execute("mobileMemoryUnmark",book.role,id);
                else db.execute("mobileMemoryDate",book.role,id,date,hide?"1":"0");
            });
            return true;
        },ok->back.run());
        LinearLayout group=a.group();
        a.row(group,"clock",mark==null?"标注日期":"修改日期",null,
            ()->hub.pick(mark==null?hub.day:parse(mark[1]),day->write.accept(day.toString(),hidden)));
        if(mark!=null){
            a.row(group,null,hidden?"恢复显示":"在那年今日隐藏",null,()->write.accept(mark[1],!hidden));
            if(manage)a.row(group,null,"清除日期","保留角色记忆",()->write.accept("",false));
        }
        if(!hidden&&!manage)a.mainAction("只选这条去聊",true,()->send("memory:"+book.role+":"+id));
    }
}
