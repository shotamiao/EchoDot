// SQLite is supplied by Windows. Load it only while editing or checking a due reminder.
#include <shlobj.h>
#include <stdlib.h>
#include "life-wire.h"
static struct {
    HMODULE module;
    void *db;
    char *schema;
    int (__cdecl *open)(const char*,void**);
    int (__cdecl *close)(void*);
    int (__cdecl *prepare)(void*,const char*,int,void**,const char**);
    int (__cdecl *bind)(void*,int,const void*,int,void (*)(void*));
    int (__cdecl *step)(void*);
    int (__cdecl *finish)(void*);
    const WCHAR *(__cdecl *col)(void*,int);
    const char *(__cdecl *bytes)(void*,int);
} ls;
static void lifeClose(void){
    if(ls.db)ls.close(ls.db);
    if(ls.module)FreeLibrary(ls.module);
    free(ls.schema);memset(&ls,0,sizeof ls);
}
static void *lifeQuery(const char *key,int n,const WCHAR **args){
    char name[48];snprintf(name,sizeof name,"/*%s*/",key);
    const char *sql=strstr(ls.schema,name);
    if(sql)sql+=strlen(name);else sql=key;
    void *q=NULL;
    if(ls.prepare(ls.db,sql,(int)strcspn(sql,"\r\n"),&q,NULL)!=0 || !q)return NULL;
    for(int i=0;i<n;i++){
        if(ls.bind(q,i+1,args[i],-1,(void(*)(void*))-1)!=0){ls.finish(q);return NULL;}
    }
    return q;
}
static BOOL lifeWrite(const char *key,int n,const WCHAR **args){
    void *q=lifeQuery(key,n,args);
    if(!q)return FALSE;
    int result;
    do{result=ls.step(q);}while(result==100);
    return ls.finish(q)==0 && result==101;
}
static BOOL lifeOpen(const WCHAR *path){
    if(ls.db)return TRUE;
    ls.module=LoadLibraryExW(L"winsqlite3.dll",NULL,LOAD_LIBRARY_SEARCH_SYSTEM32);
    if(!ls.module)return FALSE;
#define LOAD_DB(member,name) do{FARPROC proc=GetProcAddress(ls.module,"sqlite3_" name);if(!proc)goto fail;memcpy(&ls.member,&proc,sizeof proc);}while(0)
    LOAD_DB(open,"open");LOAD_DB(close,"close");LOAD_DB(prepare,"prepare_v2");
    LOAD_DB(bind,"bind_text16");LOAD_DB(step,"step");LOAD_DB(finish,"finalize");
    LOAD_DB(col,"column_text16");LOAD_DB(bytes,"column_text");
#undef LOAD_DB
    HRSRC res=FindResourceW(instance,MAKEINTRESOURCEW(LIFE_SQL),RT_RCDATA);
    DWORD size=res?SizeofResource(instance,res):0;
    const void *raw=size?LockResource(LoadResource(instance,res)):NULL;
    if(!raw || !(ls.schema=calloc(size+1,1)))goto fail;
    memcpy(ls.schema,raw,size);
    char utf8[4*MAX_PATH];
    if(!WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,path,-1,utf8,sizeof utf8,NULL,NULL) || ls.open(utf8,&ls.db))goto fail;
    if(!lifeWrite("PRAGMA secure_delete=ON",0,NULL) || !lifeWrite("PRAGMA temp_store=MEMORY",0,NULL))goto fail;
    for(char *p=ls.schema;(p=strstr(p,"/*init"));p+=6)if(!lifeWrite(p,0,NULL))goto fail;
    return TRUE;
fail:
    lifeClose();return FALSE;
}
static BOOL lifeLocal(BOOL create){
    if(ls.db)return TRUE;
    WCHAR root[MAX_PATH],path[MAX_PATH];
    if(FAILED(SHGetFolderPathW(NULL,CSIDL_LOCAL_APPDATA,NULL,SHGFP_TYPE_CURRENT,root)) || wcslen(root)>MAX_PATH-55)return FALSE;
    swprintf(path,MAX_PATH,L"%ls\\%ls",root,APP_CONFIG);
    if(create && !CreateDirectoryW(path,NULL) && GetLastError()!=ERROR_ALREADY_EXISTS)return FALSE;
    wcscat(path,L"\\life-v1.db");
    if(!create && GetFileAttributesW(path)==INVALID_FILE_ATTRIBUTES)return FALSE;
    return lifeOpen(path);
}
static BOOL lifeBackupLine(FILE *f,const Wire *wire,const char *id,int n,const char *row){
    char *sealed=wire?wireCrypt(wire,n,id,row,TRUE):NULL;
    BOOL ok=(!wire||sealed)&&fprintf(f,"%s\n",wire?sealed:row)>0;
    free(sealed);return ok;
}
static BOOL lifeExport(FILE *f,const Wire *wire){
    char id[40]="backup:";BYTE nonce[16];
    if(wire){
        if(BCryptGenRandom(NULL,nonce,16,BCRYPT_USE_SYSTEM_PREFERRED_RNG))return FALSE;
        wireHex(id+7,nonce,16);fprintf(f,"EchoDot-Locked/1 %s\n",id+7);
    }else fputs("EchoDot-Life/1\n",f);
    void *q=lifeQuery("backup",0,NULL);if(!q)return FALSE;
    char *row=malloc(65537);int state=0,count=0;
    if(row)while((state=ls.step(q))==100){
        int len=0;
        for(int i=0;i<10;i++){
            const char *s=ls.bytes(q,i);
            if(!s||strlen(s)+len+1>=65536){state=0;break;}
            if(i)row[len++]='\t';
            strcpy(row+len,s);len+=(int)strlen(s);
        }
        if(!state||!lifeBackupLine(f,wire,id,count,row))break;
        count++;
    }
    ls.finish(q);
    if(row){SecureZeroMemory(row,65537);free(row);}
    char end[32];snprintf(end,sizeof end,"END %d",count);
    return state==101 && lifeBackupLine(f,wire,id,count,end) && !fflush(f) && !ferror(f);
}
static BOOL lifeBackup(FILE *f){return lifeExport(f,NULL);}
static int lifeDigit(char c){
    if(c>='0' && c<='9')return c-'0';
    if(c>='A' && c<='F')return c-'A'+10;
    if(c>='a' && c<='f')return c-'a'+10;
    return -1;
}
static BOOL lifeDecode(char *p,WCHAR *out,const char *command){
    static const int limits[]={32,1,96,8192,10,5,5,32,1,16};
    const WCHAR *args[10];
    for(int i=0;i<10;i++){
        char *end=strchr(p,i==9?'\n':'\t');
        if(!end || (end-p)%2 || (end-p)>limits[i]*6)return FALSE;
        int len=0;
        for(char *b=p;b<end;b+=2){
            int a=lifeDigit(b[0]),d=lifeDigit(b[1]);
            if(a<0 || d<0 || (!a && !d))return FALSE;
            p[len++]=(char)(16*a+d);
        }
        p[len]=0;
        int used=MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,p,-1,out,limits[i]+1);
        if(!used)return FALSE;
        args[i]=out;out+=used;p=end+1;
    }
    return lifeWrite(command,10,args);
}
static BOOL lifeImport(FILE *f,const Wire *wire){
    char *line=malloc(65540);WCHAR *out=calloc(8500,sizeof(WCHAR));BOOL ok=FALSE;
    char id[40]="backup:";char *sealed=wire?malloc(131132):NULL;
    if(!line || !out || !fgets(line,65540,f))goto end;
    if(wire){
        if(!sealed||strncmp(line,"EchoDot-Locked/1 ",17)||strspn(line+17,"0123456789abcdef")!=32||strcmp(line+49,"\n"))goto end;
        memcpy(id+7,line+17,32);
    }else if(strcmp(line,"EchoDot-Life/1\n"))goto end;
    if(!lifeWrite("BEGIN IMMEDIATE",0,NULL))goto end;
    if(!lifeWrite("mute",0,NULL))goto rollback;
    const int order[]={3,5,4,0,1,2,6};
    for(int i=0;i<7;i++){
        char sql[50];snprintf(sql,sizeof sql,"DELETE FROM entries WHERE kind=%d",order[i]);
        if(!lifeWrite(sql,0,NULL))goto rollback;
    }
    int count=0;
    while(fgets(wire?sealed:line,wire?131132:65540,f)){
        if(wire){
            char *nl=strchr(sealed,'\n');if(!nl)goto rollback;
            *nl=0;char *plain=wireCrypt(wire,count,id,sealed,FALSE);
            if(!plain)goto rollback;
            snprintf(line,65540,"%s\n",plain);SecureZeroMemory(plain,strlen(plain));free(plain);
        }
        if(!strncmp(line,"END ",4)){
            char footer[40];snprintf(footer,sizeof footer,"END %d\n",count);
            if(!count || strcmp(line,footer) || fgetc(f)!=EOF || ferror(f))goto rollback;
            void *q=lifeQuery("count",0,NULL);
            if(!q)goto rollback;
            BOOL match=ls.step(q)==100 && _wtoi(ls.col(q,0))==count;
            ls.finish(q);
            if(match && lifeWrite("unmute",0,NULL) && lifeWrite("COMMIT",0,NULL)){ok=TRUE;goto end;}
            goto rollback;
        }
        if(!lifeDecode(line,out,"save"))goto rollback;
        count++;
    }
rollback:
    lifeWrite("ROLLBACK",0,NULL);
end:
    if(out)SecureZeroMemory(out,8500*sizeof(WCHAR));
    if(line)SecureZeroMemory(line,65540);
    free(sealed);free(out);free(line);return ok;
}
static BOOL lifeRestore(FILE *f){return lifeImport(f,NULL);}
static WCHAR lifeDue[17];
static void lifeClock(WCHAR *now,int delta){
    SYSTEMTIME t;GetLocalTime(&t);
    if(delta){
        FILETIME f;SystemTimeToFileTime(&t,&f);
        ULARGE_INTEGER n={.LowPart=f.dwLowDateTime,.HighPart=f.dwHighDateTime};
        n.QuadPart+=(LONGLONG)delta*864000000000LL;
        f.dwLowDateTime=n.LowPart;f.dwHighDateTime=n.HighPart;FileTimeToSystemTime(&f,&t);
    }
    swprintf(now,24,L"%04d-%02d-%02d %02d:%02d",t.wYear,t.wMonth,t.wDay,t.wHour,t.wMinute);
}
#define LIFE_TIMER 707
static void lifeSchedule(void){
    if(!window)return;
    KillTimer(window,LIFE_TIMER);
    if(!lifeDue[0])return;
    struct tm t={0};
    t.tm_year=_wtoi(lifeDue)-1900;t.tm_mon=_wtoi(lifeDue+5)-1;t.tm_mday=_wtoi(lifeDue+8);
    t.tm_hour=_wtoi(lifeDue+11);t.tm_min=_wtoi(lifeDue+14);t.tm_isdst=-1;
    time_t at=mktime(&t),delay=at-time(NULL);
    // Re-evaluate distant reminders at most once a day. No timer without a reminder.
    SetTimer(window,LIFE_TIMER,delay>86400?86400000:delay>0?(UINT)delay*1000:1500,NULL);
}
static void lifeNext(void){
    void *q=lifeQuery("next",0,NULL);
    lifeDue[0]=0;
    if(q){
        if(ls.step(q)==100 && ls.col(q,0))lstrcpynW(lifeDue,ls.col(q,0),17);
        ls.finish(q);
    }
    lifeSchedule();
}
static void lifeTick(BOOL initial){
    BOOL opened=ls.db!=NULL;
    if(!initial && !lifeDue[0])return;
    WCHAR now[24];lifeClock(now,0);
    if(!initial && wcscmp(lifeDue,now)>0){lifeSchedule();return;}
    if(!lifeLocal(FALSE)){if(!initial)SetTimer(window,LIFE_TIMER,60000,NULL);return;}
    if(initial)lifeNext();
    if(lifeDue[0] && wcscmp(lifeDue,now)<=0 && hasIcon){
        NOTIFYICONDATAW n=tray;n.uFlags=NIF_INFO;n.dwInfoFlags=NIIF_INFO;
        wcscpy(n.szInfoTitle,L"EchoDot · 生活空间");wcscpy(n.szInfo,L"你有待查看的提醒");
        const WCHAR *args[]={now};
#ifdef ECHODOT_FLUENT
        if(!locked && currentLock()!=1 && fluentNotify(n.szInfoTitle,n.szInfo))lifeWrite("fire",1,args);
#else
        if(Shell_NotifyIconW(NIM_MODIFY,&n))lifeWrite("fire",1,args);
#endif
        lifeNext();
    }
    if(lifeDue[0] && wcscmp(lifeDue,now)<=0)SetTimer(window,LIFE_TIMER,60000,NULL);
    if(!opened)lifeClose();
}
