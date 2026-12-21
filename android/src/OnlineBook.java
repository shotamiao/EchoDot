package me.echodot.presence;

import java.util.Arrays;

// Paired with windows/local-history.h. Dates and daily totals are the only
// history. Current sample state is volatile across process restarts.
final class OnlineBook {
    int day;
    final int[] seconds=new int[30];
    private long wall,tick,through;
    private int state;

    OnlineBook(){reset();}
    void reset(){
        day=0;
        Arrays.fill(seconds,-1);
        wall=tick=through=0;
        state=-1;
    }

    void observe(long now,long elapsed,int network){
        if(now<=0 || elapsed<0 || network< -1 || network>1)return;
        int today=(int)((now+28800)/86400);
        int shift=today-day;
        if(shift>0){
            for(int i=29;i>=0;i--) seconds[i]=i<shift?-1:seconds[i-shift];
            day=today;
        }
        long dt=now-wall,mono=elapsed-tick;
        if(state==1 && dt>0 && dt<=660 && mono>=0 && Math.abs(dt-mono)<=3) {
            long a=Math.max(wall,through);
            while(a<now) {
                int d=(int)((a+28800)/86400);
                long end=Math.min(now,(d+1L)*86400-28800);
                int i=day-d;
                if(i>=0 && i<30)seconds[i]=Math.min(86400,Math.max(0,seconds[i])+(int)(end-a));
                a=end;
            }
        }
        if(network>=0 && day==today && seconds[0]<0)seconds[0]=0;
        through=Math.max(through,now);
        wall=now;
        tick=elapsed;
        state=network;
    }

    String encode(){
        StringBuilder s=new StringBuilder().append(day);
        for(int n:seconds)s.append(',').append(n);
        return s.toString();
    }

    void restore(String encoded,long now){
        reset();
        if(encoded==null || encoded.length()>220)return;
        String[] cells=encoded.split(",",-1);
        if(cells.length!=31)return;
        try{
            int date=Integer.parseInt(cells[0]);
            if(date<1 || date>(now+28800)/86400)return;
            day=date;
            for(int i=0;i<seconds.length;i++) {
                int n=Integer.parseInt(cells[i+1]);
                if(n< -1 || n>86400)throw new NumberFormatException();
                seconds[i]=n;
            }
        } catch(NumberFormatException bad){reset();}
    }
}
