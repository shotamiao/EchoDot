// The dashboard can request named projections only. Keep reserved journal rows
// and unrelated records out of the WebView, including in the "edit" path.
#define DASH_SUM "SELECT coalesce(sum(day=?1),0),coalesce(sum(day=?1 AND done=1),0),coalesce(sum(day<>'' AND day<?1 AND done=0),0),coalesce(sum(day='' AND done=0),0) FROM entries WHERE kind=3"
static BOOL dashMode;
#define DASH_SHOW (WM_APP+130)
#define DASH_ROUTE (WM_APP+131)
static BOOL dashAllowed(const WCHAR **r){
    if(!r || wcslen(r[0])!=32 || wcsspn(r[0],L"0123456789abcdef")!=32 ||
#ifdef ECHODOT_FLUENT
       wcslen(r[1])!=1 || !wcschr(L"0123456",r[1][0]) || wcslen(r[2])>96 ||
#else
       wcslen(r[1])!=1 || !wcschr(L"01236",r[1][0]) || wcslen(r[2])>96 ||
#endif
       wcslen(r[3])>8192 || (r[1][0]==L'2'&&!wcsncmp(r[3],L"#ED10:",6)))return FALSE;
    return TRUE;
}
// Optimistic concurrency check covers all ten columns, including reminders
// and parent links. Reverting a change uses the same transaction in reverse.
static BOOL dashChangeRow(const WCHAR **old,const WCHAR **next){
    if((!old&&!next)||(old&&!dashAllowed(old))||(next&&!dashAllowed(next)))return FALSE;
    if(next&&old&&(wcscmp(old[0],next[0])||wcscmp(old[1],next[1])||wcscmp(old[7],next[7])))return FALSE;
    void *q=lifeQuery("one",1,old?old:next);
    BOOL ok=FALSE;
    if(q){
        ok=ls.step(q)==(old?100:101);
        if(old)for(int i=0;ok&&i<10;i++)ok=ls.col(q,i)&&!wcscmp(ls.col(q,i),old[i]);
        ls.finish(q);
    }
    return ok&&(next?lifeWrite("save",10,next):lifeWrite("delete",1,old));
}
static BOOL dashFinish(BOOL ok){
    if(ok&&lifeWrite("COMMIT",0,NULL)){
        if(window)lifeNext();
        return TRUE;
    }
    lifeWrite("ROLLBACK",0,NULL);return FALSE;
}
static BOOL dashMutate(const WCHAR **old,const WCHAR **next){
    return lifeWrite("BEGIN IMMEDIATE",0,NULL)&&dashFinish(dashChangeRow(old,next));
}
static BOOL dashDevice(const char *id){
#ifdef ECHODOT_DASH_DISK_TEST
    lifeWrite("CREATE TEMP TABLE IF NOT EXISTS ready(ok)",0,NULL);
#endif
    SYSTEM_POWER_STATUS power;
    Reading r={0};if(GetSystemPowerStatus(&power))mapPower(&power,&r);
    WCHAR online[8],theme[8],seconds[7][16],queued[16],conflicts[16];
    swprintf(online,8,L"%d",internet());
    swprintf(theme,8,L"%d",view.theme);
    swprintf(queued,16,L"%d",hasVault()?lifeNumber("state",3,NULL):-1);
    swprintf(conflicts,16,L"%d",lifeNumber("state",4,NULL));
    const WCHAR *a[]={online,r.power,theme,queued,conflicts,seconds[0],seconds[1],seconds[2],seconds[3],seconds[4],seconds[5],seconds[6]};
    int shift=localDay()-view.book.day;
    for(int i=0;i<7;i++)
        swprintf(seconds[i],16,L"%d",view.record&&i>=shift&&shift>=0?view.book.seconds[i-shift]:-1);
    return stRows(id,"SELECT ?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12",12,12,a);
}
#include "companion-store.h"
#include "fleet.h"

// A turn ID can create exactly one batch. The local receipt contains only IDs
// and timestamps. Keep the editable snapshot in the encrypted conversation.
static BOOL dashBatch(BOOL undo,int n,const WCHAR **v){
    if(n<13||n>83||(n-3)%10||!vaultId(v[1]))return FALSE;
    BOOL persistent=!!*v[0];
    if(persistent?(!vaultId(v[0])||!*v[2]||!vaultOpen()):!!*v[2])return FALSE;
    WCHAR ids[257]={0};
    for(int i=3;i<n;i+=10){
        const WCHAR **r=v+i;
        if(!dashAllowed(r)||!wcschr(L"0136",*r[1])||!*r[2]||wcslen(r[3])>1500||
           *r[7]||wcscmp(r[8],L"0")||(!*r[4]&&*r[9]))return FALSE;
        wcscat(ids,r[0]);
    }
    if(!lifeWrite("BEGIN IMMEDIATE",0,NULL))return FALSE;
    BOOL ok=lifeWrite("CREATE TABLE IF NOT EXISTS assistant_batches(ticket TEXT PRIMARY KEY,ids TEXT NOT NULL,created TEXT DEFAULT CURRENT_TIMESTAMP,undone TEXT)",0,NULL);
    const WCHAR *args[]={v[1],ids};
    if(ok&&undo){
        void *q=lifeQuery("SELECT 1 FROM assistant_batches WHERE ticket=? AND ids=? AND undone IS NULL",2,args);
        ok=q&&ls.step(q)==100;
        if(q)ls.finish(q);
        if(ok)ok=lifeWrite("UPDATE assistant_batches SET undone=CURRENT_TIMESTAMP WHERE ticket=?",1,args);
    }else if(ok)ok=lifeWrite("INSERT INTO assistant_batches(ticket,ids) VALUES(?,?)",2,args);
    for(int i=3;ok&&i<n;i+=10)
        ok=undo?dashChangeRow(v+i,NULL):dashChangeRow(NULL,v+i);
    if(ok&&persistent){
        // Update in place so acting on an older message never reorders the chat.
        void *q=lifeQuery("SELECT 1 FROM companion.items WHERE bucket=? AND k=?",2,v);
        ok=q&&ls.step(q)==100;
        if(q)ls.finish(q);
        if(ok)ok=vaultPut(v,TRUE);
    }
    return dashFinish(ok);
}
static BOOL dashCommand(const char *id,const char *op,int n,const WCHAR **a){
    if(!strncmp(op,"fleet",5))return fleetCommand(id,op,n,a);
    if(!strcmp(op,"vaultList")&&n==2)return vaultOpen()&&vaultList(id,a);
    if(!strcmp(op,"vaultSave")||!strcmp(op,"vaultDrop")){
        if(!vaultOpen())return FALSE;
        BOOL saved=!strcmp(op,"vaultSave")?(n==3&&vaultSave(a)):vaultDrop(a,n);
        if(saved)stRespond(id,"ok");
        return saved;
    }
#ifdef ECHODOT_FLUENT
    if(fluentCommand(id,op,n,a))return TRUE;
#endif
    static const struct {const char *op,*sql;int args,cols;} reads[]={
        {"totals",DASH_SUM,1,4},
        {"tasks","SELECT id,title,start,done,day FROM entries WHERE kind=3 AND day=? ORDER BY done,start='',start,rowid DESC LIMIT 41 OFFSET ?",2,5},
        {"agenda","SELECT id,title,start,end FROM entries WHERE kind=6 AND day=? ORDER BY start,end,rowid LIMIT 41 OFFSET ?",2,4},
        {"upcoming","SELECT title,start,end FROM entries WHERE kind=6 AND day=? AND end>? ORDER BY start,end LIMIT 1",2,3},
        {"notesToday","SELECT id,title,kind FROM studio_cards WHERE day=? AND kind IN(0,1,2) ORDER BY seq DESC LIMIT 41 OFFSET ?",2,3},
        {"getItem","SELECT * FROM entries WHERE id=? AND kind IN(0,1,2,3,6) AND NOT(kind=2 AND substr(body,1,6)='#ED10:')",1,10}
    };
    for(unsigned j=0;j<sizeof reads/sizeof *reads;j++)if(!strcmp(op,reads[j].op))
        return n==reads[j].args&&stRows(id,reads[j].sql,n,reads[j].cols,a);
    if(!strcmp(op,"device")&&!n)return dashDevice(id);
    if(!strcmp(op,"theme")&&n==1&&(!wcscmp(a[0],L"1")||!wcscmp(a[0],L"2"))){
        DWORD next=(DWORD)_wtoi(a[0]);
        if(!storeValue(L"Theme",REG_DWORD,&next,sizeof next))return FALSE;
        view.theme=(int)next;appearance();
        if(floating)InvalidateRect(floating,NULL,FALSE);
        stRespond(id,"ok");return TRUE;
    }
    if(!strcmp(op,"route")&&n==1){
        const WCHAR *routes[]={L"life",L"devices",L"settings",L"journal",L"peers"};
        for(int j=0;j<5;j++)if(!wcscmp(a[0],routes[j]))return PostMessageW(stWindow,DASH_ROUTE,j+1,0);
        return FALSE;
    }
    BOOL ok=FALSE;
    if(!strcmp(op,"createBatch")||!strcmp(op,"undoBatch"))ok=dashBatch(!strcmp(op,"undoBatch"),n,a);
    if(!strcmp(op,"newItem")&&n==10)ok=dashMutate(NULL,a);
    if(!strcmp(op,"editItem")&&n==20)ok=dashMutate(a,a+10);
    if(!strcmp(op,"removeItem")&&n==10)ok=dashMutate(a,NULL);
    if(ok)stRespond(id,"ok");
    return ok;
}
