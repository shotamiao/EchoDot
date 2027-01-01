package me.echodot.presence;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static me.echodot.presence.ReviewStore.*;

/** The private ledger never writes entries, AI context, notifications or outgoing changes. */
final class LedgerStore {
    static final String[] KINDS={"支出","收入"};
    static final String[][] DEFAULTS={{"餐饮","交通","购物","居家","学习","娱乐","健康","其他"},{"工资","奖金","兼职","退款","其他"}};
    static String fresh(){return UUID.randomUUID().toString().replace("-","");}
    // Adapted from Actual Budget, util.ts amountToInteger / integerToAmount and integerToCurrencyWithDecimal.
    // MIT, Copyright James Long. Keep decimal conversion exact and reject sub-cent input.
    static long cents(String text){
        String plain=text.trim().replace('。','.').replace('．','.');
        if(!plain.matches("(?:[0-9]{1,10}(?:[.][0-9]{0,2})?|[.][0-9]{1,2})"))return -1;
        try{return new BigDecimal(plain).movePointRight(2).longValueExact();}catch(ArithmeticException bad){return -1;}
    }
    static String decimal(long value){return BigDecimal.valueOf(value,2).toPlainString();}
    static String money(long value){
        String number=String.format(Locale.ROOT,value%100==0?"%,.0f":"%,.2f",BigDecimal.valueOf(value,2).abs());
        return (value<0?"−":"")+"¥"+number;
    }
    static String label(YearMonth month){return month.getYear()+" 年 "+month.getMonthValue()+" 月";}
    static final class Item {
        final String[] data;
        final String id,category,note;
        final LocalDate day;
        final int kind;
        final long amount;
        final boolean removed;
        Item(String[] r){
            data=r;id=r[0];day=LocalDate.parse(r[1]);kind=Integer.parseInt(r[2]);amount=Long.parseLong(r[3]);
            category=r[4];note=r[5];removed="1".equals(r[6]);
        }
        String signed(){return (kind==0?"−":"+")+money(amount);}
        void check(LifeStore db){verify(data,db.record("mobileCashRow",id));}
        void trash(LifeStore db,boolean erase){
            db.atomic(()->{
                check(db);
                if(erase&&removed)db.execute("mobileCashErase",id);
                else db.execute("mobileCashTrash",removed?"0":"1",id);
            });
        }
    }
    static final class Group {
        final String category;
        final int kind,count;
        final long amount;
        Group(String[] row){
            kind=Integer.parseInt(row[0]);category=row[1];amount=Long.parseLong(row[2]);count=Integer.parseInt(row[3]);
        }
    }
    static final class Limit {
        final String[] data;
        final String category;
        final int threshold;
        final long amount,spent;
        Limit(String[] row,long used){
            data=row;category=row[0];threshold=Integer.parseInt(row[2]);amount=Long.parseLong(row[1]);spent=used;
        }
        String name(){return category.isEmpty()?"月总预算":category;}
        boolean warning(){return spent>=(amount*threshold+99)/100;}
        int percent(){return spent>=amount?100:(int)(spent*100/amount);}
        String status(){
            if(spent>amount)return "超出 "+money(spent-amount);
            if(spent==amount)return "已用完";
            return (warning()?"已达预警线  ·  ":"")+"剩余 "+money(amount-spent);
        }
    }
    static final class Month {
        final YearMonth month;
        final List<Group> groups=new ArrayList<>();
        final Map<String,Limit> limits=new LinkedHashMap<>();
        final Map<String,Long> expenses=new HashMap<>();
        final List<List<String>> categories=new ArrayList<>();
        final List<Item> items=new ArrayList<>();
        final long[] totals=new long[2];
        final boolean more;
        Month(LifeStore db,YearMonth m,String kind,String category,String query,int offset,boolean trash){
            month=m;String start=m.atDay(1).toString(),end=m.atEndOfMonth().toString();
            for(String[] row:rows(db,"mobileCashGroups",start,end)){
                Group g=new Group(row);groups.add(g);totals[g.kind]=Math.addExact(totals[g.kind],g.amount);
                if(g.kind==0)expenses.put(g.category,g.amount);
            }
            expenses.put("",totals[0]);
            for(String[] row:rows(db,"mobileCashLimits",m.toString())){
                Limit l=new Limit(row,expenses.getOrDefault(row[0],0L));limits.put(l.category,l);
            }
            for(int k=0;k<2;k++){
                Set<String> names=new LinkedHashSet<>();
                for(String[] r:rows(db,"mobileCashCategories",""+k))names.add(r[0]);
                if(k==0)names.addAll(limits.keySet());
                names.addAll(Arrays.asList(DEFAULTS[k]));names.remove("");
                categories.add(new ArrayList<>(names));
            }
            List<String[]> page=rows(db,"mobileCashRows",trash?"1":"0",start,end,kind,category,query,""+offset);
            more=page.size()>PAGE;
            for(int i=0;i<Math.min(page.size(),PAGE);i++)items.add(new Item(page.get(i)));
        }
        void limit(LifeStore db,String name,long amount,int threshold){
            Limit old=limits.get(name);
            db.atomic(()->{
                verify(old==null?null:old.data,db.record("mobileCashLimit",month.toString(),name));
                if(amount==0)db.execute("mobileCashDropLimit",month.toString(),name);
                else db.execute("mobileCashSetLimit",month.toString(),name,""+amount,""+threshold);
            });
        }
        String warnings(String category){
            List<String> notices=new ArrayList<>();
            for(Limit l:limits.values())if(l.warning()&&(l.category.isEmpty()||l.category.equals(category)))
                notices.add(l.name()+"  ·  "+l.status());
            return String.join("\n",notices);
        }
    }
    static void save(LifeStore db,Item old,LocalDate day,int kind,long amount,String category,String note){
        db.atomic(()->{
            if(day==null||category.isEmpty()||category.length()>24||note.length()>160||amount<1)throw new RecordFiles.Changed();
            if(old==null)db.execute("mobileCashNew",fresh(),day.toString(),""+kind,""+amount,category,note);
            else{
                old.check(db);if(old.removed)throw new RecordFiles.Changed();
                db.execute("mobileCashUpdate",day.toString(),""+kind,""+amount,category,note,old.id);
            }
        });
    }
}
