// Small allowlisted message protocol. The document cannot supply SQL, request
// headers or a destination different from the one bound to the saved key.
#define ST_MAX 2100000
#define ST_REPLY (WM_APP+124)
static HWND stWindow;
static ULONG stEpoch;
static WCHAR stEntry[33];
static void stSend(const WCHAR *data);

static WCHAR *stWide(const char *p){
    int n=MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,p,-1,NULL,0);
    WCHAR *s=n?calloc(n,sizeof *s):NULL;
    if(s)MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,p,-1,s,n);
    return s;
}
static char *stUtf(const WCHAR *p){
    int n=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,p,-1,NULL,0,NULL,NULL);
    char *s=n?malloc(n):NULL;
    if(s)WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,p,-1,s,n,NULL,NULL);
    return s;
}
static void stZero(void *p,size_t n){if(p){SecureZeroMemory(p,n);free(p);}}
static void stRespond(const char *id,const char *status){
    WCHAR r[48];swprintf(r,48,L"%hs\n%hs",id,status);stSend(r);
}
static const struct {const char *op,*key;int args,cols;} stCodes[]={
    {"month","studioMonth",2,7},{"day","studioDay",2,7},{"entry","studioEntry",1,4},
    {"habits","studioHabits",0,4},{"ticks","studioTicks",2,2},{"memory","studioMemory",0,2},
    {"public","studioPublic",0,4},{"notes","studioNotes",2,4},{"insert","studioInsert",6,0},
    {"check","studioCheck",3,0},{"uncheck","studioUncheck",2,0},{"archive","studioArchive",1,0},
    {"restore","studioRestore",1,0},{"forget","studioForget",0,0},
    {"edit","studioEdit",2,0},{"pin","studioPin",2,0},{"unpin","studioUnpin",1,0},{"clear","studioClear",0,0}
};
static BOOL stRows(const char *id,const char *sql,int n,int cols,const WCHAR **args){
    void *q=lifeQuery(sql,n,args);if(!q)return FALSE;
    char *buf=malloc(ST_MAX);if(!buf){ls.finish(q);return FALSE;}
    int state=0,pos=snprintf(buf,48,"%s\nok",id);
    BOOL valid=TRUE;
    while(valid && (state=ls.step(q))==100){
        for(int k=0;k<cols;k++){
            const char *s=ls.bytes(q,k);
            if(!s||pos+2*strlen(s)+3>=ST_MAX){valid=FALSE;break;}
            buf[pos++]=k?'|':'\n';wireHex(buf+pos,(BYTE*)s,strlen(s));pos+=2*(int)strlen(s);
        }
    }
    ls.finish(q);
    WCHAR *result=valid&&state==101?stWide(buf):NULL;stZero(buf,pos);
    if(!result)return FALSE;
    stSend(result);stZero(result,wcslen(result)*sizeof(WCHAR));return TRUE;
}
#include "dashboard.h"
static BOOL stDb(const char *id,const char *op,int n,const WCHAR **args){
    if(!strcmp(op,"batch")){
        if(!n||n%6||n>222||!lifeWrite("BEGIN IMMEDIATE",0,NULL))return FALSE;
        BOOL ok=TRUE;
        for(int i=0;i<n && ok;i+=6)ok=lifeWrite("studioInsert",6,args+i);
        if(ok && lifeWrite("COMMIT",0,NULL))return TRUE;
        lifeWrite("ROLLBACK",0,NULL);return FALSE;
    }
    for(size_t j=0;j<sizeof(stCodes)/sizeof(*stCodes);j++){
        if(strcmp(op,stCodes[j].op)||stCodes[j].args!=n)continue;
        if(!stCodes[j].cols)return lifeWrite(stCodes[j].key,n,args);
        return stRows(id,stCodes[j].key,n,stCodes[j].cols,args);
    }
    return FALSE;
}
typedef struct {
    HWND h;ULONG epoch;
    char id[12];WCHAR host[256],path[512],headers[850];
    INTERNET_PORT port;char *payload;
    WCHAR *response;BOOL stream,listing,probe;volatile LONG cancelled;
} StRequest;
#define ST_PART (WM_APP+132)
static StRequest *stCurrent;
static void stCancel(void){
    if(stCurrent)InterlockedExchange(&stCurrent->cancelled,1);
    stCurrent=NULL;
}
static BOOL stChunk(StRequest *j,char *data,DWORD count){
    char *packet=malloc(count*2+48);if(!packet)return FALSE;
    int n=sprintf(packet,"%s\npart\n",j->id);
    wireHex(packet+n,(BYTE*)data,count);
    WCHAR *text=stWide(packet);stZero(packet,count*2+48);
    if(!text)return FALSE;
    if(PostMessageW(j->h,ST_PART,j->epoch,(LPARAM)text))return TRUE;
    stZero(text,wcslen(text)*sizeof(WCHAR));return FALSE;
}
static void stFree(StRequest *job){
    if(job->payload)stZero(job->payload,strlen(job->payload));
    if(job->response)stZero(job->response,wcslen(job->response)*sizeof(WCHAR));
    stZero(job,sizeof *job);
}
static DWORD WINAPI stHttp(void *ptr){
    StRequest *j=ptr;
    DWORD redirect=WINHTTP_OPTION_REDIRECT_POLICY_NEVER,flags=WINHTTP_DISABLE_COOKIES|WINHTTP_DISABLE_AUTHENTICATION;
    HINTERNET s=WinHttpOpen(L"EchoDot/0.10",WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,NULL,NULL,0),conn=NULL,req=NULL;
    DWORD bytes=0,size=0,status=0,len=sizeof status;
    char *buf=NULL;
    if(!s||!WinHttpSetTimeouts(s,7000,10000,12000,65000))goto done;
    conn=WinHttpConnect(s,j->host,j->port,0);if(!conn)goto done;
    req=WinHttpOpenRequest(conn,j->listing?L"GET":L"POST",j->path,NULL,NULL,NULL,WINHTTP_FLAG_SECURE);
    if(!req||!WinHttpSetOption(req,WINHTTP_OPTION_REDIRECT_POLICY,&redirect,sizeof redirect)||
       !WinHttpSetOption(req,WINHTTP_OPTION_DISABLE_FEATURE,&flags,sizeof flags))goto done;
    size=(DWORD)strlen(j->payload);
    if(j->cancelled)goto done;
    if(!WinHttpSendRequest(req,j->headers,-1,j->listing?NULL:j->payload,size,size,0)||!WinHttpReceiveResponse(req,NULL)||
       !WinHttpQueryHeaders(req,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,NULL,&status,&len,NULL))goto done;
    if(status!=200){
        if(j->probe){WCHAR reply[48];swprintf(reply,48,L"%hs\nhttp%lu",j->id,status);j->response=_wcsdup(reply);}
        goto done;
    }
    buf=malloc(400001);if(!buf)goto done;
    if(j->stream){
        do{
            if(j->cancelled||!WinHttpReadData(req,buf,8192,&size)||j->cancelled)goto done;
            bytes+=size;
            if(bytes>4000000||(size&&!stChunk(j,buf,size)))goto done;
        }while(size);
        if(bytes){char ack[48];sprintf(ack,"%s\nok",j->id);j->response=stWide(ack);}
        goto done;
    }
    do{
        if(j->cancelled||!WinHttpReadData(req,buf+bytes,400001-bytes,&size))goto done;
        bytes+=size;if(bytes>400000)goto done;
    }while(size);
    if(bytes&&!memchr(buf,0,bytes)){
        char *reply=malloc(2*bytes+48);
        if(reply){int p=sprintf(reply,"%s\nok\n",j->id);wireHex(reply+p,(BYTE*)buf,bytes);
            j->response=stWide(reply);stZero(reply,2*bytes+48);}
    }
done:
    if(req)WinHttpCloseHandle(req);
    if(conn)WinHttpCloseHandle(conn);
    if(s)WinHttpCloseHandle(s);
    stZero(buf,400001);SecureZeroMemory(j->headers,sizeof j->headers);
    if(!PostMessageW(j->h,ST_REPLY,j->epoch,(LPARAM)j))stFree(j);
    return 0;
}
static BOOL stAddress(const WCHAR **a,StRequest *j){
    if(wcscmp(a[0],L"chat")&&wcscmp(a[0],L"claude")&&wcscmp(a[0],L"gemini"))return FALSE;
    if(wcsncmp(a[1],L"https://",8)||wcslen(a[1])>480||!*a[2]||wcslen(a[2])>120||
       wcsspn(a[2],L"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._/+:~-")!=wcslen(a[2]))return FALSE;
    WCHAR url[650];
    const WCHAR *slot=wcsstr(a[1],L"{model}");
    if(slot&&(wcscmp(a[0],L"gemini")||!wcschr(a[1]+8,L'/')||slot<wcschr(a[1]+8,L'/')))return FALSE;
    if(slot)swprintf(url,650,L"%.*ls%ls%ls",(int)(slot-a[1]),a[1],a[2],slot+7);
    else wcscpy(url,a[1]);
    if(wcslen(url)>480||wcsspn(url,L"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._/:+~-")!=wcslen(url))return FALSE;
    URL_COMPONENTS parts={0};parts.dwStructSize=sizeof parts;
    parts.dwHostNameLength=parts.dwUrlPathLength=(DWORD)-1;
    if(!WinHttpCrackUrl(url,0,0,&parts)||parts.nScheme!=INTERNET_SCHEME_HTTPS||!parts.dwHostNameLength||
        parts.dwHostNameLength>255||parts.dwUrlPathLength<2||parts.dwUrlPathLength>480)return FALSE;
    if(j){
        j->port=parts.nPort;
        wmemcpy(j->host,parts.lpszHostName,parts.dwHostNameLength);
        wmemcpy(j->path,parts.lpszUrlPath,parts.dwUrlPathLength);
    }
    return TRUE;
}
static BOOL stSaveKey(const WCHAR **a){
    if(!stAddress(a,NULL))return FALSE;
    WCHAR scope[660];
    swprintf(scope,660,L"%ls\n%ls\n%ls",a[0],a[1],a[2]);
    DATA_BLOB entropy={(DWORD)(wcslen(scope)*sizeof(WCHAR)),(BYTE*)scope},dst={0};
    {
        size_t n=wcslen(a[3]);if(!n||n>512)return FALSE;
        for(size_t i=0;i<n;i++)if(a[3][i]<33||a[3][i]>126)return FALSE;
        DATA_BLOB src={(DWORD)((n+1)*sizeof(WCHAR)),(BYTE*)a[3]};
        if(!CryptProtectData(&src,L"EchoDot Journal",&entropy,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&dst))return FALSE;
        char *hex=malloc(dst.cbData*2+1);if(hex)wireHex(hex,dst.pbData,dst.cbData);
        LocalFree(dst.pbData);if(!hex)return FALSE;
        WCHAR *sealed=stWide(hex);free(hex);if(!sealed)return FALSE;
        const WCHAR *args[]={a[0],a[1],a[2],sealed};
        BOOL ok=lifeWrite("studioConfig",4,args);free(sealed);return ok;
    }
}
#include "model-profiles.h"
static BOOL stSubmitRequest(StRequest *j){
    if(!j)return FALSE;
    HANDLE thread=!stCurrent&&j->payload?CreateThread(NULL,0,stHttp,j,0,NULL):NULL;
    if(!thread){stFree(j);return FALSE;}
    stCurrent=j;
    CloseHandle(thread);return TRUE;
}
static BOOL stProvider(const char *id,const WCHAR **a,BOOL sending,BOOL stream){
    if(stCurrent)return FALSE;
    if(!sending)return stSaveKey(a);
    WCHAR key[513]={0};
    if(!profileKey(NULL,a,key))return FALSE;
    StRequest *j=profileRequest(id,a,key,a[3]);
    SecureZeroMemory(key,sizeof key);
    if(j)j->stream=stream;
    return stSubmitRequest(j);
}
static void stMessage(const WCHAR *raw){
    if(wcslen(raw)>500000)return;
    char *data=stUtf(raw);if(!data)return;
    size_t length=strlen(data);
    char *p=strchr(data,'|');if(!p){free(data);return;}
    *p++=0;
    if(!*data||strlen(data)>9||strspn(data,"0123456789")!=strlen(data)){free(data);return;}
    char *op=p;const WCHAR *args[222];int n=0;
    BOOL ok=FALSE;
    while((p=strchr(p,'|'))!=NULL){
        *p++=0;char *end=strchr(p,'|');size_t len=end?(size_t)(end-p):strlen(p);
        if(n>=222 || len%2 || !wireBytes((BYTE*)p,p,len/2))goto finish;
        if(memchr(p,0,len/2))goto finish;
        char tmp=p[len/2];p[len/2]=0;args[n]=stWide(p);p[len/2]=tmp;
        if(!args[n])goto finish;
        n++;
        p+=len;
    }
    if(!strcmp(op,"profiles")&&!n){
        if(!profileInit()||!stRows(data,PROFILE_LIST,0,7,NULL))stRespond(data,"error");
        goto clean;
    }
    if(!strcmp(op,"profileSave")||!strcmp(op,"profileUse")||!strcmp(op,"profileDelete")){
        ok=profileChange(op,n,args);goto finish;
    }
    if((!strcmp(op,"probe")||!strcmp(op,"discover"))&&n==5){
        if(!stSubmitRequest(profileProbe(data,args,!strcmp(op,"discover"))))stRespond(data,"network");
        goto clean;
    }
    if(dashMode&&!strcmp(op,"stop")&&!n){stCancel();stRespond(data,"ok");goto clean;}
    if(dashMode&&!strcmp(op,"stream")&&n==4){
        if(wcscmp(args[0],L"chat")||!stProvider(data,args,TRUE,TRUE))stRespond(data,"network");
        goto clean;
    }
    if(dashMode && strcmp(op,"ask") && strcmp(op,"config") && strcmp(op,"public") && strcmp(op,"forget")){
        if(!dashCommand(data,op,n,args))stRespond(data,"error");
        goto clean;
    }
    if((!strcmp(op,"back")&&!n)||(!strcmp(op,"open")&&n==1&&wcslen(args[0])==32&&wcsspn(args[0],L"0123456789abcdef")==32)){
        if(n)wcscpy(stEntry,args[0]);
        PostMessageW(stWindow,WM_CLOSE,0,0);ok=TRUE;goto clean;
    }
    if(!strcmp(op,"ask")&&n==4){if(!stProvider(data,args,TRUE,FALSE))stRespond(data,"network");goto clean;}
    if(!strcmp(op,"config")&&n==4)ok=stProvider(data,args,FALSE,FALSE);
    else{
        ok=stDb(data,op,n,args);
        for(size_t j=0;j<sizeof(stCodes)/sizeof(*stCodes);j++)
            if(ok&&stCodes[j].cols&&!strcmp(op,stCodes[j].op))goto clean;
    }
finish:
    stRespond(data,ok?"ok":"error");
clean:
    for(int i=0;i<n;i++)stZero((void*)args[i],wcslen(args[i])*sizeof(WCHAR));
    stZero(data,length);
}
