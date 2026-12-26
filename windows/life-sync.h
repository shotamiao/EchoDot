#define LIFE_EVENT (WM_APP+81)
#define LIFE_PUSH 808
typedef struct {
    Wire wire;
    LONG seq;
    int n,rounds;
    WCHAR ops[8][33];
    char *body,*reply;
    DWORD status;
    volatile LONG finished;
    BOOL ignore;
} LifeBatch;
static LifeBatch *flight;
static BOOL syncAgain;
static const WCHAR *syncNote;
static int lifeNumber(const char *name,int col,const WCHAR *arg){
    void *q=lifeQuery(name,arg?1:0,&arg);
    if(!q)return -1;
    int n=ls.step(q)==100&&ls.col(q,col)?_wtoi(ls.col(q,col)):-1;
    ls.finish(q);return n;
}
static BOOL hasVault(void){return lifeNumber("SELECT length(vault) FROM sync_state",0,NULL)==64;}
static BOOL hasAccess(void){return lifeNumber("linked",0,NULL)==1;}
static void lifeBadge(void){
    if(!lp)return;
    WCHAR s[50];int pending=lifeNumber("state",3,NULL),conflicts=lifeNumber("state",4,NULL);
    if(!hasVault())wcscpy(s,L"仅本机");
    else if(!hasAccess())wcscpy(s,L"已暂停");
    else if(flight)wcscpy(s,L"同步中");
    else if(syncNote)lstrcpynW(s,syncNote,50);
    else if(conflicts)swprintf(s,50,L"冲突 %d",conflicts);
    else if(pending)swprintf(s,50,L"待传 %d",pending);
    else wcscpy(s,L"已同步");
    lifeText(258,s);
}
static void lifeQueue(UINT ms){
    if(lp&&hasAccess()){SetTimer(lp->h,LIFE_PUSH,ms,NULL);lifeBadge();}
}
static BOOL save9(const char *code,const Wire *wire,BOOL sync){
    DATA_BLOB input={(DWORD)strlen(code)+1,(BYTE*)code},wrapped={0};
    if(!CryptProtectData(&input,L"EchoDot Life 8",NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&wrapped))return FALSE;
    DWORD len=0;BOOL ok=FALSE;
    WCHAR encoded[2048],vault[65];len=2048;
    if(!CryptBinaryToStringW(wrapped.pbData,wrapped.cbData,CRYPT_STRING_BASE64|CRYPT_STRING_NOCRLF,encoded,&len))goto done;
    MultiByteToWideChar(CP_UTF8,0,wire->vault,-1,vault,65);
    const WCHAR *v[]={vault},*secret[]={encoded};
    if(!lifeWrite("BEGIN IMMEDIATE",0,NULL))goto done;
    BOOL existing=hasVault();
    if((!wire->signedIn||lifeWrite("spacePut",1,secret))&&(!sync||((existing?lifeNumber("SELECT count(*) FROM sync_state WHERE vault=?",0,vault)==1:
        lifeWrite("pair",1,v)&&lifeWrite("includeAll",0,NULL))&&
        lifeWrite("remember",1,secret)))&&lifeWrite("COMMIT",0,NULL))ok=TRUE;
    else lifeWrite("ROLLBACK",0,NULL);
done:
    LocalFree(wrapped.pbData);SecureZeroMemory(encoded,sizeof encoded);return ok;
}
static BOOL lifePair(const char *code,const Wire *wire){return save9(code,wire,TRUE);}
static BOOL unlock9(Wire *wire,const char *name){
    void *q=lifeQuery(name,0,NULL);if(!q)return FALSE;
    BYTE encrypted[1600];DATA_BLOB src={sizeof encrypted,encrypted},dst={0};
    BOOL ok=ls.step(q)==100 && CryptStringToBinaryW(ls.col(q,0),0,CRYPT_STRING_BASE64,encrypted,&src.cbData,NULL,NULL);
    ls.finish(q);
    if(!ok||!CryptUnprotectData(&src,NULL,NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&dst))return FALSE;
    ok=dst.cbData && !dst.pbData[dst.cbData-1] && wireParse(wire,(char*)dst.pbData);
    SecureZeroMemory(dst.pbData,dst.cbData);LocalFree(dst.pbData);return ok;
}
static BOOL lifeUnlock(Wire *w){return unlock9(w,"credential");}
static void freeBatch(LifeBatch *b){
    if(!b)return;
    free(b->body);free(b->reply);SecureZeroMemory(b,sizeof *b);free(b);
}
static BOOL lifeBuild(LifeBatch *b){
    WCHAR vault[65];MultiByteToWideChar(CP_UTF8,0,b->wire.vault,-1,vault,65);
    if(lifeNumber("SELECT count(*) FROM sync_state WHERE vault=?",0,vault)!=1)return FALSE;
    b->seq=lifeNumber("state",1,NULL);
    if(b->seq<0 || b->seq>999999990)return FALSE;
    b->body=malloc(24);if(!b->body)return FALSE;
    int total=snprintf(b->body,24,"%ld",b->seq);
    void *q=lifeQuery("out",0,NULL);if(!q)return FALSE;
    int rc;
    while((rc=ls.step(q))==100 && b->n<8){
        const char *op=ls.bytes(q,0),*row=ls.bytes(q,1);
        if(!op||!row||strlen(op)!=32)break;
        char *sealed=wireCrypt(&b->wire,b->seq+b->n+1,op,row,TRUE);
        if(!sealed)break;
        int n=total+34+(int)strlen(sealed);
        char *tmp=n<=WIRE_LIMIT?realloc(b->body,n+1):NULL;
        if(!tmp){free(sealed);break;}
        b->body=tmp;snprintf(tmp+total,n-total+1,"\n%s %s",op,sealed);total=n;
        MultiByteToWideChar(CP_UTF8,0,op,-1,b->ops[b->n++],33);free(sealed);
    }
    ls.finish(q);return rc==101;
}
static BOOL lifeReceive(char *raw){
    size_t n=strlen(raw);
    if(n==64){
        BYTE bytes[32];WCHAR id[33];
        if(!wireBytes(bytes,raw,32))return FALSE;
        for(int i=0;i<32;i++){if(!bytes[i]||!strchr("0123456789abcdef",bytes[i]))return FALSE;id[i]=bytes[i];}
        id[32]=0;const WCHAR *args[]={id};return lifeWrite("receiveDelete",1,args);
    }
    if(n<65||n>65535||strspn(raw,"0123456789ABCDEFabcdef\t")!=n)return FALSE;
    char *row=malloc(n+2);WCHAR *fields=calloc(8500,sizeof(WCHAR));
    if(!row||!fields){free(row);free(fields);return FALSE;}
    memcpy(row,raw,n);row[n]='\n';row[n+1]=0;
    BOOL ok=lifeDecode(row,fields,"receive");
    SecureZeroMemory(fields,8500*sizeof(WCHAR));SecureZeroMemory(row,n+2);free(row);free(fields);return ok;
}
static BOOL lifeApply(LifeBatch *b){
    if(!b->reply||!lifeWrite("BEGIN IMMEDIATE",0,NULL))return FALSE;
    char expected[48];WCHAR final[16];
    const WCHAR *seq[]={final};
    LONG end=b->seq;
    if(lifeNumber("state",1,NULL)!=b->seq)goto fail;
    snprintf(expected,sizeof expected,"A %ld",b->seq+b->n);
    if(!strcmp(b->reply,expected)){
        for(int i=0;i<b->n;i++){
            const WCHAR *op[]={b->ops[i]};
            if(!lifeWrite("ack",1,op))goto fail;
        }
        end+=b->n;
    }else{
        char *p=strchr(b->reply,'\n');
        if(!p)goto fail;
        *p++=0;
        while(p && end-b->seq<8){
            char *next=strchr(p,'\n');if(next)*next++=0;
            if(strlen(p)<91||p[32]!=' '||strspn(p,"0123456789abcdef")!=32)goto fail;
            p[32]=0;WCHAR id[33];MultiByteToWideChar(CP_UTF8,0,p,-1,id,33);
            char *raw=wireCrypt(&b->wire,++end,p,p+33,FALSE);
            if(!raw)goto fail;
            const WCHAR *op[]={id};int own=lifeNumber("ours",0,id);
            BOOL ok=own==1?lifeWrite("ack",1,op):own==0&&lifeReceive(raw);
            SecureZeroMemory(raw,strlen(raw));free(raw);
            if(!ok)goto fail;
            p=next;
        }
        snprintf(expected,sizeof expected,"P %ld",end);
        if(p||strcmp(expected,b->reply))goto fail;
    }
    swprintf(final,16,L"%ld",end);
    if(lifeWrite("advance",1,seq)&&lifeWrite("COMMIT",0,NULL))return TRUE;
fail:
    lifeWrite("ROLLBACK",0,NULL);return FALSE;
}
static DWORD WINAPI lifeWorker(LPVOID ptr){
    LifeBatch *b=ptr;
    b->status=wireExchange(&b->wire,b->body,&b->reply);
    InterlockedExchange(&b->finished,1);
    PostMessageW(window,LIFE_EVENT,0,0);
    return 0;
}
static int syncRounds;
static void syncStart(void){
    if(!lp||!hasAccess())return;
    if(flight||lp->dirty||!IsWindowEnabled(lp->h)){syncAgain=TRUE;return;}
    syncAgain=FALSE;
    LifeBatch *b=calloc(1,sizeof *b);
    if(b&&lifeUnlock(&b->wire)&&lifeBuild(b)){
        b->rounds=syncRounds;syncRounds=0;
        HANDLE t=CreateThread(NULL,0,lifeWorker,b,0,NULL);
        if(t){CloseHandle(t);flight=b;syncNote=NULL;lifeBadge();return;}
    }
    freeBatch(b);syncNote=L"检查配对";lifeBadge();
}
static void syncFinish(void){
    LifeBatch *b=flight;
    if(!b||!InterlockedCompareExchange(&b->finished,0,0))return;
    flight=NULL;
    if(!lp||b->ignore){
        freeBatch(b);
        if(lp){lifeBadge();lifeQueue(600);}
        return;
    }
    if(!hasAccess()){freeBatch(b);lifeBadge();return;}
    BOOL pull=b->reply && b->reply[0]=='P';
    if(b->status!=200)syncNote=b->status==403?L"检查授权":b->status==409?L"检查存储":L"待重试";
    else if(pull && (lp->dirty || !IsWindowEnabled(lp->h))){syncAgain=TRUE;syncNote=L"等待同步";}
    else if(!lifeApply(b))syncNote=L"需检查";
    else{
        syncNote=NULL;
        if(pull){
            lifeNext();
#ifndef ECHODOT_FLUENT
            lifeList();
#endif
        }
        if(pull||syncAgain||lifeNumber("state",3,NULL)>0){
            if(b->rounds>=31)syncNote=L"待继续";
            else{syncRounds=b->rounds+1;lifeQueue(160);}
        }
    }
    freeBatch(b);lifeBadge();
}
static INT_PTR CALLBACK recoveryDialog(HWND h,UINT m,WPARAM w,LPARAM l){
    if(m==WM_INITDIALOG){
        SetWindowLongPtrW(h,DWLP_USER,l);SendDlgItemMessageW(h,268,EM_SETLIMITTEXT,64,0);return TRUE;
    }
    if(m==WM_COMMAND&&LOWORD(w)==IDOK){
        WCHAR text[65];char key[65];Wire *wire=(Wire*)GetWindowLongPtrW(h,DWLP_USER);
        GetDlgItemTextW(h,268,text,65);
        BOOL ok=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,text,-1,key,65,NULL,NULL)&&strlen(key)==64&&wireBytes(wire->key,key,32);
        SecureZeroMemory(text,sizeof text);SecureZeroMemory(key,sizeof key);
        if(ok)EndDialog(h,1);
        else MessageBoxW(h,L"恢复密钥格式错误",L"恢复",MB_ICONWARNING);
        return TRUE;
    }
    if(m==WM_CLOSE||(m==WM_COMMAND&&LOWORD(w)==IDCANCEL)){EndDialog(h,0);return TRUE;}
    return FALSE;
}
static INT_PTR CALLBACK pairDialog(HWND h,UINT m,WPARAM w,LPARAM l){
    (void)l;
    if(m==WM_INITDIALOG){
        SendDlgItemMessageW(h,260,EM_SETLIMITTEXT,368,0);return TRUE;
    }
    if(m==WM_COMMAND&&LOWORD(w)==IDOK){
        WCHAR input[370],prompt[600];char code[370];Wire wire={0};
        GetDlgItemTextW(h,260,input,370);
        BOOL ok=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,input,-1,code,sizeof code,NULL,NULL)&&wireParse(&wire,code);
        if(ok){
            swprintf(prompt,600,L"确认连接 https://%ls？\n\n本机已有 %d 条及后续记录将加密同步。初次配对默认关闭本机生活提醒，请在一台设备上开启。",wire.host,lifeNumber("count",0,NULL));
            if(MessageBoxW(h,prompt,L"确认开启私人同步",MB_YESNO|MB_DEFBUTTON2)==IDYES){
                if(lifePair(code,&wire)){SetDlgItemTextW(h,260,L"");EndDialog(h,1);}
                else MessageBoxW(h,L"配对失败，请检查资料库密钥与系统保护。",L"生活同步",MB_ICONWARNING);
            }
        }else MessageBoxW(h,L"请粘贴本机专用的完整配对串。",L"生活同步",MB_ICONWARNING);
        SecureZeroMemory(input,sizeof input);SecureZeroMemory(code,sizeof code);SecureZeroMemory(&wire,sizeof wire);
        return TRUE;
    }
    if(m==WM_CLOSE||(m==WM_COMMAND&&LOWORD(w)==IDCANCEL)){EndDialog(h,0);return TRUE;}
    return FALSE;
}
static INT_PTR CALLBACK binDialog(HWND h,UINT m,WPARAM w,LPARAM l){
    (void)l;
    if(m==WM_INITDIALOG){
        void *q=lifeQuery("bin",0,NULL);
        if(q){
            while(ls.step(q)==100){
                WCHAR label[140];swprintf(label,140,L"%ls  ·  %ls",!wcscmp(ls.col(q,1),L"conflict")?L"冲突":L"删除",ls.col(q,2));
                int i=(int)SendDlgItemMessageW(h,262,LB_ADDSTRING,0,(LPARAM)label);
                SendDlgItemMessageW(h,262,LB_SETITEMDATA,i,_wtoi(ls.col(q,0)));
            }
            ls.finish(q);
        }
        if(!SendDlgItemMessageW(h,262,LB_GETCOUNT,0,0)){
            SetDlgItemTextW(h,263,L"暂无冲突或已删除记录");EnableWindow(GetDlgItem(h,265),FALSE);EnableWindow(GetDlgItem(h,266),FALSE);
        }else{
            SendDlgItemMessageW(h,262,LB_SETCURSEL,0,0);SendMessageW(h,WM_COMMAND,MAKEWPARAM(262,LBN_SELCHANGE),0);
        }
        return TRUE;
    }
    if(m==WM_CLOSE||(m==WM_COMMAND&&LOWORD(w)==IDCANCEL)){EndDialog(h,0);return TRUE;}
    if(m!=WM_COMMAND)return FALSE;
    int id=LOWORD(w);
    int i=(int)SendDlgItemMessageW(h,262,LB_GETCURSEL,0,0);if(i<0)return FALSE;
    WCHAR ticket[22];swprintf(ticket,22,L"%d",(int)SendDlgItemMessageW(h,262,LB_GETITEMDATA,i,0));
    const WCHAR *a[]={ticket};
    if(id==262 && HIWORD(w)==LBN_SELCHANGE){
        void *q=lifeQuery("compare",1,a);
        if(q&&ls.step(q)==100)for(int j=0;j<=7;j+=7){
            WCHAR text[17300];
            if(!ls.col(q,j))wcscpy(text,L"已删除");
            else{
                int n=swprintf(text,17300,L"%ls\r\n%ls %ls %ls   %ls %ls\r\n\r\n",ls.col(q,j),ls.col(q,j+2),ls.col(q,j+3),ls.col(q,j+4),ls.col(q,j+5),_wtoi(ls.col(q,j+6))?L"已完成":L"");
                const WCHAR *s=ls.col(q,j+1);
                for(;n<17297&&*s;s++){if(*s=='\n')text[n++]='\r';text[n++]=*s;}text[n]=0;
            }
            SetDlgItemTextW(h,j?264:263,text);
        }
        if(q)ls.finish(q);
        return TRUE;
    }
    if(id==265||id==266){
        if(id==266&&MessageBoxW(h,L"永久清除这份本机副本？",L"回收站",MB_YESNO|MB_DEFBUTTON2)!=IDYES)return TRUE;
        if(lifeWrite(id==265?"recover":"purge",1,a))EndDialog(h,1);
        else MessageBoxW(h,L"恢复失败，请检查计划关联。",L"生活空间",MB_ICONWARNING);
        return TRUE;
    }
    return FALSE;
}
#include "space.h"
static void lifeSyncMenu(void){
    HMENU menu=CreatePopupMenu();if(!menu)return;
    BOOL paired=hasAccess(),bound=hasVault(),primary=lifeNumber("state",2,NULL)==1;
    WCHAR prompt[100];swprintf(prompt,100,L"待传 %d 条  ·  冲突 %d 条",lifeNumber("state",3,NULL),lifeNumber("state",4,NULL));
    AppendMenuW(menu,MF_DISABLED,9,prompt);
    BOOL account=spaceActive();
    if(account||!paired)AppendMenuW(menu,MF_STRING,7,account?L"我的设备…":L"登录私人空间…");
    if(paired){
        AppendMenuW(menu,MF_STRING,1,L"立即同步");
        if(!account)AppendMenuW(menu,MF_STRING,2,L"暂停并移除本机凭据");
    }else if(!account)AppendMenuW(menu,MF_STRING,3,L"旧版配对设备…");
    AppendMenuW(menu,MF_STRING,8,L"密码工具…");
    if(bound)AppendMenuW(menu,MF_STRING,4,primary?L"关闭本机生活提醒":L"在本机接收生活提醒");
    AppendMenuW(menu,MF_STRING,5,L"冲突与回收站…");
    if(bound&&!paired&&!account)AppendMenuW(menu,MF_STRING,6,L"解除资料库关联…");
    RECT r;GetWindowRect(GetDlgItem(lp->h,258),&r);
    int action=TrackPopupMenu(menu,TPM_RETURNCMD|TPM_NONOTIFY,r.left,r.top,0,lp->h,NULL);DestroyMenu(menu);
    if(!action)return;
    if(action==7){openSpace();return;}
    if(action==8){DialogBoxW(instance,MAKEINTRESOURCEW(278),lp->h,generator9);return;}
    if(action==1){
        if(lp->dirty){lifeText(L_INFO,L"请先保存当前记录");return;}
        syncRounds=0;lifeQueue(10);return;
    }
    if(action==2||action==6){
        if(!lifeConfirm(action==2?L"移除本机配对串，保留记录与待传队列。已发送的请求可能完成。恢复需重新配对。撤销访问请使用管理工具。":
            L"清除本机同步进度与待传队列？保留已有记录，重新配对可能产生冲突。"))return;
        if(!lifeWrite("BEGIN IMMEDIATE",0,NULL))return;
        if(!lifeWrite("forget",0,NULL)||(action==6&&(!lifeWrite("resetQueue",0,NULL)||!lifeWrite("resetVault",0,NULL)))||
            !lifeWrite("COMMIT",0,NULL)){lifeWrite("ROLLBACK",0,NULL);return;}
        if(flight)flight->ignore=TRUE;
        syncNote=NULL;KillTimer(lp->h,LIFE_PUSH);
    }else if(action==3){
        if(DialogBoxParamW(instance,MAKEINTRESOURCEW(259),lp->h,pairDialog,0)==1)lifeQueue(20);
    }else if(action==4){
        const WCHAR *args[]={primary?L"0":L"1"};
        lifeWrite("alarmRole",1,args);lifeText(L_INFO,primary?L"本机提醒已关闭":L"请关闭其他设备的提醒");
    }else if(action==5){
        if(lp->dirty){lifeText(L_INFO,L"请先保存当前记录");return;}
        if(DialogBoxParamW(instance,MAKEINTRESOURCEW(261),lp->h,binDialog,0)==1){
            lifeList();lifeQueue(1500);
        }
    }
    lifeNext();lifeBadge();
    if(syncAgain)lifeQueue(1000);
}
