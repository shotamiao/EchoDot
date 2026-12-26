// Only the data services are linked. The Qt event loop dispatches native replies.
#define ECHODOT_FLUENT
#include <windows.h>
static BOOL fixture;
typedef void (*Reply)(const WCHAR *);
typedef int (*Notice)(const WCHAR *,const WCHAR *);
static Reply receive;
static Notice fluentNotify;
static BOOL fluentCommand(const char *,const char *,int,const WCHAR **);
#include "../windows/app.c"

static void stSend(const WCHAR *data){if(receive)receive(data);}
static BOOL fluentCommand(const char *id,const char *op,int n,const WCHAR **a){
    // A pinned role must not change the global model or borrow its credentials.
    if(!strcmp(op,"askProfile")||!strcmp(op,"streamProfile")){
        BOOL stream=!strcmp(op,"streamProfile");
        if(fixture||stCurrent||n!=5||!vaultId(a[0])||(stream&&wcscmp(a[1],L"chat")))return FALSE;
        void *q=lifeQuery("SELECT 1 FROM model_profiles WHERE id=? AND provider=? AND endpoint=? AND model=?",4,a);
        BOOL match=q&&ls.step(q)==100;
        if(q)ls.finish(q);
        if(!match)return FALSE;
        WCHAR key[513]={0};
        if(!profileKey(a[0],a+1,key))return FALSE;
        StRequest *j=profileRequest(id,a+1,key,a[4]);
        SecureZeroMemory(key,sizeof key);
        if(j)j->stream=stream;
        return stSubmitRequest(j);
    }
    // Preserve seq when changing an older turn. Title copies and the turn itself
    // must change together, including when deleting the first question.
    if(!strncmp(op,"chat",4)){
        BOOL ok=FALSE;
        if(!strcmp(op,"chatBegin")&&n==1&&vaultId(a[0])&&vaultOpen()){
            if(!lifeWrite("SAVEPOINT chat_edit",0,NULL))return FALSE;
            if(stRows(id,"SELECT k FROM companion.items WHERE bucket=? ORDER BY seq LIMIT 1",1,1,a))return TRUE;
            lifeWrite("ROLLBACK TO chat_edit",0,NULL);
            lifeWrite("RELEASE chat_edit",0,NULL);
            return FALSE;
        }
        if(!strcmp(op,"chatUpdate")&&n==3&&vaultId(a[0])&&vaultId(a[1])){
            void *q=lifeQuery("SELECT 1 FROM companion.items WHERE bucket=? AND k=?",2,a);
            ok=q&&ls.step(q)==100;
            if(q)ls.finish(q);
            if(ok)ok=vaultPut(a,TRUE);
        }
        if(!strcmp(op,"chatCommit")&&!n)ok=lifeWrite("RELEASE chat_edit",0,NULL);
        if(!strcmp(op,"chatAbort")&&!n)ok=lifeWrite("ROLLBACK TO chat_edit",0,NULL)&&lifeWrite("RELEASE chat_edit",0,NULL);
        if(ok)stRespond(id,"ok");
        return ok;
    }
    static const struct {const char *name,*sql;int args,cols;} query[]={
        {"record","SELECT * FROM entries WHERE id=? AND NOT(kind=2 AND substr(body,1,6)='#ED10:')",1,10},
        {"cards","SELECT id,kind,title,day,start,end,done,alarm,substr(body,1,80) FROM entries "
          "WHERE instr(?1,cast(kind AS text)) AND NOT(kind=2 AND substr(body,1,6)='#ED10:') "
          "AND (?2='*' OR day=?2) AND (?3='' OR instr(lower(title||char(10)||body),lower(?3))) "
          "AND (?4='*' OR done=?4) ORDER BY done,day='',CASE WHEN kind<3 THEN day END DESC,day,start='',start,rowid DESC LIMIT 41 OFFSET ?5",5,9},
        {"parents","SELECT id,title FROM entries WHERE kind=? ORDER BY rowid DESC",1,2},
        {"bin","bin",0,5},{"habits","studioHabits",0,4},{"ticks","studioTicks",2,2}
    };
    for(size_t i=0;i<ARRAYSIZE(query);i++)
        if(!strcmp(op,query[i].name)&&n==query[i].args)return stRows(id,query[i].sql,n,query[i].cols,a);
    BOOL ok=FALSE;
    if(n==1&&!strcmp(op,"recover"))ok=lifeWrite("recover",1,a);
    if(n==2&&!strcmp(op,"habit")&&vaultId(a[0])&&*a[1]){
        WCHAR day[24];lifeClock(day,0);day[10]=0;
        const WCHAR *args[]={a[0],L"2",a[1],L"#ED10:habit",day,L""};
        ok=lifeWrite("studioInsert",6,args);
    }
    if(n==3&&!strcmp(op,"check")&&vaultId(a[0])&&vaultId(a[1])){
        WCHAR day[24];lifeClock(day,0);day[10]=0;
        ok=!wcscmp(day,a[2])&&lifeWrite(
            "INSERT INTO entries SELECT ?1,2,title,'#ED10:check:'||id,?3,'','','',0,'' "
            "FROM entries WHERE id=?2 AND kind=2 AND body='#ED10:habit' AND day<=?3 "
            "AND NOT EXISTS(SELECT 1 FROM entries WHERE kind=2 AND body='#ED10:check:'||?2 AND day=?3)",3,a);
    }
    if(n==2&&!strcmp(op,"uncheck"))ok=lifeWrite("studioUncheck",2,a);
    if(n==1&&!strcmp(op,"archive"))ok=lifeWrite("studioArchive",1,a);
    if(n==1&&!strcmp(op,"restore"))ok=lifeWrite("studioRestore",1,a);
    if(!n&&!strcmp(op,"local")){
        const WCHAR *args[]={view.record?L"1":L"0",hasAccess()?L"1":L"0",flight?L"同步中":syncNote?syncNote:L""};
        return stRows(id,"SELECT ?1,?2,?3",3,3,args);
    }
    if(!fixture&&n==1&&!strcmp(op,"recording")){
        DWORD value=!wcscmp(a[0],L"1");
        ok=storeValue(L"RecordLocal",REG_DWORD,&value,sizeof value);
        if(ok){observeLocal(-1,TRUE);view.record=value;}
    }
    if(!n&&!strcmp(op,"privacy")){
        const WCHAR *state[]={reportAllowed()?L"0":L"1"};
        return stRows(id,"SELECT ?1",1,1,state);
    }
    if(!fixture&&n==1&&!strcmp(op,"privateMode")){
        Policy next=policy;
        if(!wcscmp(a[0],L"0")){
            next.until=0;
            if(next.mode==3)next.mode=1;
        }else next.until=time(NULL)+3600;
        ok=storeValue(L"LocalPolicy5",REG_BINARY,&next,sizeof next);
        if(ok){
            policy=next;InterlockedIncrement(&privacyVersion);
            free(fleetSnapshot);fleetSnapshot=NULL;
            fleetStatus=L"";
            if(fleetJoined&&reportAllowed())fleetStart(NULL,NULL);
        }
    }
    if(!fixture&&!n&&!strcmp(op,"syncNow")&&hasAccess()){syncStart();ok=TRUE;}
    if(ok){lifeNext();stRespond(id,"ok");}
    return ok;
}

static LRESULT CALLBACK events(HWND h,UINT m,WPARAM w,LPARAM l){
    switch(m){
    case ST_PART:{
        WCHAR *s=(WCHAR*)l;
        if(w==stEpoch)stSend(s);
        stZero(s,wcslen(s)*sizeof(WCHAR));return 0;
    }
    case ST_REPLY:{
        StRequest *job=(StRequest*)l;
        if(job==stCurrent)stCurrent=NULL;
        if(w==stEpoch){
            if(job->response)stSend(job->response);
            else stRespond(job->id,"network");
        }
        stFree(job);return 0;
    }
    case FLEET_EVENT:fleetComplete((FleetJob*)l);return 0;
    case LIFE_EVENT:syncFinish();return 0;
    case WM_WTSSESSION_CHANGE:
        locked=currentLock()==1;
        InterlockedIncrement(&privacyVersion);return 0;
    case WM_TIMER:
        if(fixture)return 0;
        if(w==FLEET_TIMER&&fleetJoined)fleetStart(NULL,NULL);
        if(w==LIFE_TIMER)lifeTick(FALSE);
        if(w==LIFE_PUSH){KillTimer(h,LIFE_PUSH);syncStart();}
        if(w==LOCAL_TICK){locked=currentLock()==1;if(view.record)observeLocal(internet(),FALSE);}
        return 0;
    }
    return DefWindowProcW(h,m,w,l);
}
#define EXPORT __declspec(dllexport)
static LifePage headless;
EXPORT int beginEcho(int testing,Reply reply,Notice notify){
    fixture=testing;receive=reply;fluentNotify=notify;
    GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS|GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
        (LPCWSTR)&beginEcho,&instance);
    WNDCLASSW cls={0};cls.hInstance=instance;cls.lpfnWndProc=events;cls.lpszClassName=L"EchoDot.Fluent.Events";
    if(!RegisterClassW(&cls))return 0;
    window=stWindow=CreateWindowW(cls.lpszClassName,L"",0,0,0,0,0,HWND_MESSAGE,NULL,instance,NULL);
    if(!window||!(fixture?lifeOpen(L":memory:"):lifeLocal(TRUE)))return 0;
    dashMode=TRUE;stEpoch++;
    if(!fixture){
        lp=&headless;lp->h=window;
        loadLocal();loadPolicy();locked=currentLock()==1;
        WTSRegisterSessionNotification(window,NOTIFY_FOR_THIS_SESSION);
        hasIcon=TRUE;lifeTick(TRUE);fleetInit();
        SetTimer(window,LOCAL_TICK,15000,NULL);
        if(view.record)observeLocal(internet(),FALSE);
    }
    return 1;
}
EXPORT void command(const WCHAR *raw){stMessage(raw);}
EXPORT int backup(const WCHAR *path,int restore,const WCHAR *recovery){
    if(restore&&(hasVault()||flight))return FALSE;
    Wire wire={0};
    BOOL secure=!restore&&hasAccess(),ok=FALSE;
    if(secure&&!lifeUnlock(&wire))goto finish;
    FILE *f=_wfopen(path,restore?L"rb":L"wbx");
    if(!f)goto finish;
    if(restore){
        char header[60],key[65];
        secure=fgets(header,sizeof header,f)&&!strncmp(header,"EchoDot-Locked/1 ",17);
        rewind(f);
        if(secure&&(!WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,recovery,-1,key,65,NULL,NULL)
            ||strlen(key)!=64||!wireBytes(wire.key,key,32))){
            SecureZeroMemory(key,sizeof key);fclose(f);return 2;
        }
        SecureZeroMemory(key,sizeof key);
        ok=lifeImport(f,secure?&wire:NULL);
    }else ok=lifeExport(f,secure?&wire:NULL);
    if(fclose(f))ok=FALSE;
    if(ok&&restore)lifeNext();
finish:
    SecureZeroMemory(&wire,sizeof wire);
    return ok;
}
EXPORT void endEcho(void){
    exiting=TRUE;stCancel();stEpoch++;
    if(!fixture){
        if(view.record)observeLocal(-1,TRUE);
        WTSUnRegisterSessionNotification(window);
    }
    if(view.network)view.network->lpVtbl->Release(view.network);
    DestroyWindow(window);lifeClose();receive=NULL;
}
