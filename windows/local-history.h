#pragma once
#include <string.h>
#include <stdlib.h>

// Only day and seconds are persisted. A sample cannot reach the uploader.
// Days are Beijing calendar days. -1 denotes no observation and 0 observed
// offline. Leave long gaps, sleep and discontinuous clocks uncredited.
typedef struct {
    int day, seconds[30];
    long long wall, tick, through;
    int state;
} LocalBook;
static void localReset(LocalBook *b) {
    memset(b,0,sizeof(*b));
    for(int i=0;i<30;i++) b->seconds[i]=-1;
    b->state=-1;
}

static void localObserve(LocalBook *b,long long wall,long long tick,int state) {
    if(wall<=0 || tick<0 || state< -1 || state>1)return;
    int today=(int)((wall+28800)/86400);
    int shift=today-b->day;
    if(shift>0){
        for(int i=29;i>=0;i--) b->seconds[i]=i<shift?-1:b->seconds[i-shift];
        b->day=today;
    }
    long long dt=wall-b->wall,mono=tick-b->tick;
    if(b->state==1 && dt>0 && dt<=660 && mono>=0 && llabs(dt-mono)<=3) {
        long long a=b->wall>b->through?b->wall:b->through;
        while(a<wall) {
            int d=(int)((a+28800)/86400);
            long long next=(d+1LL)*86400-28800;
            long long end=next<wall?next:wall;
            int i=b->day-d;
            if(i>=0 && i<30){
                int n=(b->seconds[i]<0?0:b->seconds[i])+(int)(end-a);
                b->seconds[i]=n>86400?86400:n;
            }
            a=end;
        }
    }
    if(state>=0 && b->day==today && b->seconds[0]<0)b->seconds[0]=0;
    if(wall>b->through)b->through=wall;
    b->wall=wall;
    b->tick=tick;
    b->state=state;
}
