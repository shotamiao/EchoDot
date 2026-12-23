#define SPACE_TICK 910
static BOOL spaceActive(void){return lifeNumber("SELECT count(*) FROM space_device",0,NULL)==1;}
static const WCHAR *spaceKind(const char *kind){
    if(!strcmp(kind,"phone"))return L"手机";
    if(!strcmp(kind,"tablet"))return L"平板";
    if(!strcmp(kind,"desktop"))return L"台式机";
    if(!strcmp(kind,"laptop"))return L"笔记本";
    return L"Windows 电脑";
}
static DWORD spacePing(Wire *wire){
    char data[32]="ping - -",*reply=NULL;
    SYSTEM_POWER_STATUS s;
    if(wire->power&&GetSystemPowerStatus(&s)&&s.BatteryLifePercent<=100&&s.BatteryFlag<128)
        snprintf(data,sizeof data,"ping %u %d",(unsigned)s.BatteryLifePercent,!!(s.BatteryFlag&8));
    DWORD rc=signed9(wire,data,&reply);free(reply);return rc;
}
static volatile LONG reporting9;
static DWORD WINAPI spaceReport(void *ptr){
    Wire *w=ptr;spacePing(w);SecureZeroMemory(w,sizeof *w);free(w);InterlockedExchange(&reporting9,0);return 0;
}
static BOOL reportAllowed(void){
    return !exiting&&policy.mode!=3&&policy.until<=time(NULL);
}
static void spaceTick(void){
    static ULONGLONG next;
    ULONGLONG now=GetTickCount64();if(now<next)return;
    next=now+90000;
    BOOL opened=ls.db!=NULL;
    if(!lifeLocal(FALSE)){KillTimer(window,SPACE_TICK);return;}
    if(spaceActive()){
        SetTimer(window,SPACE_TICK,91000,NULL);
        if(reportAllowed()&&InterlockedCompareExchange(&reporting9,1,0)==0){
            Wire *w=calloc(1,sizeof *w);HANDLE t=NULL;
            if(w&&unlock9(w,"spaceGet"))t=CreateThread(NULL,0,spaceReport,w,0,NULL);
            if(t)CloseHandle(t);
            else{if(w)SecureZeroMemory(w,sizeof *w);free(w);InterlockedExchange(&reporting9,0);}
        }
    }else KillTimer(window,SPACE_TICK);
    if(!opened)lifeClose();
}
static void protect9(HWND h){
    SetWindowDisplayAffinity(h,0x11);
}
static void mask9(HWND h,BOOL mask){
    SendDlgItemMessageW(h,282,EM_SETPASSWORDCHAR,mask?0x25cf:0,0);
    InvalidateRect(GetDlgItem(h,282),NULL,TRUE);
}
static INT_PTR CALLBACK generator9(HWND h,UINT m,WPARAM w,LPARAM l){
    (void)l;
    if(m==WM_INITDIALOG){
        protect9(h);
        const WCHAR *opts[]={L"24 位",L"32 位",L"48 位"};
        for(int i=0;i<3;i++)SendDlgItemMessageW(h,279,CB_ADDSTRING,0,(LPARAM)opts[i]);
        SendDlgItemMessageW(h,279,CB_SETCURSEL,1,0);
        SendMessageW(h,WM_COMMAND,280,0);return TRUE;
    }
    if(m==WM_TIMER|| (m==WM_ACTIVATE&&LOWORD(w)==WA_INACTIVE)){
        mask9(h,TRUE);
        if(m==WM_TIMER){KillTimer(h,w);if(w==2)SetDlgItemTextW(h,282,L"");}
        return TRUE;
    }
    if(m==WM_COMMAND&&LOWORD(w)==280){
        int index=(int)SendDlgItemMessageW(h,279,CB_GETCURSEL,0,0);
        WCHAR p[49]={0};mask9(h,TRUE);KillTimer(h,1);
        BOOL ok=password9(p,index==0?24:index==2?48:32);
        SetDlgItemTextW(h,282,ok?p:L"");SecureZeroMemory(p,sizeof p);
        SetTimer(h,2,120000,NULL);return TRUE;
    }
    if(m==WM_COMMAND&&LOWORD(w)==281){
        BOOL mask=SendDlgItemMessageW(h,282,EM_GETPASSWORDCHAR,0,0)==0;
        mask9(h,mask);SetTimer(h,1,15000,NULL);return TRUE;
    }
    if(m==WM_CLOSE||(m==WM_COMMAND&&LOWORD(w)==IDCANCEL)){SetDlgItemTextW(h,282,L"");EndDialog(h,0);return TRUE;}
    return FALSE;
}
typedef struct {
    Wire wire;
    HANDLE thread;
    int mode;
    DWORD status;
    BOOL sync,battery,report;
    char origin[240],code[640],*reply;
    const char *kind;
    WCHAR password[258];
} SpaceJob;
static DWORD WINAPI work9(void *ptr){
    SpaceJob *j=ptr;
    if(j->mode==1){
        j->status=login9(j->origin,j->password,j->kind,j->sync,j->battery,j->code,&j->wire,wirePost);
        SecureZeroMemory(j->password,sizeof j->password);
    }else if(j->mode==2){
        if(j->report)spacePing(&j->wire);
        j->status=signed9(&j->wire,"list",&j->reply);
    }else j->status=signed9(&j->wire,"logout",&j->reply);
    return 0;
}
static BOOL showSpaceRows(HWND h,char *reply){
    if(!reply||strncmp(reply,"ED9\n",4))return FALSE;
    WCHAR list[4608]={0};int used=0;
    for(char *s=reply+4;s;){
        char *next=strchr(s,'\n');if(next)*next++=0;
        char kind[10],status[9],level[5],charge[3],age[15];
        unsigned num;
        if(used>4400||sscanf(s,"%9[a-z] %9u %8[a-z] %4[0-9-] %2[01-] %14[0-9-]",kind,&num,status,level,charge,age)!=6)return FALSE;
        BOOL on=!strcmp(status,"online");
        used+=swprintf(list+used,160,L"%ls %u    ·    %ls",spaceKind(kind),num,on?L"在线":L"离线");
        if(on&&level[0]!='-')used+=swprintf(list+used,100,L"    %hs%% %ls",level,*charge=='1'?L"充电中":L"");
        if(*age!='-'){
            long seconds=atol(age);
            used+=swprintf(list+used,100,L"    %ld %ls前更新",seconds>=3600?seconds/3600:seconds>=60?seconds/60:seconds,seconds>=3600?L"小时":seconds>=60?L"分钟":L"秒");
        }
        wcscpy(list+used,L"\r\n\r\n");used+=4;s=next;
    }
    SetDlgItemTextW(h,285,list);return TRUE;
}
static void loginControls(HWND h,BOOL enable){
    const int ids[]={IDOK,IDCANCEL,271,272,273,274,275,276,286};
    for(size_t i=0;i<sizeof ids/sizeof ids[0];i++)EnableWindow(GetDlgItem(h,ids[i]),enable);
}
static INT_PTR CALLBACK account9(HWND h,UINT m,WPARAM w,LPARAM l){
    SpaceJob *j=(SpaceJob*)GetWindowLongPtrW(h,DWLP_USER);
    if(m==WM_INITDIALOG){
        j=(SpaceJob*)l;SetWindowLongPtrW(h,DWLP_USER,l);protect9(h);
        if(j->mode==2){PostMessageW(h,WM_COMMAND,IDOK,0);return TRUE;}
        SendDlgItemMessageW(h,271,EM_SETLIMITTEXT,238,0);
        SendDlgItemMessageW(h,273,EM_SETLIMITTEXT,257,0);
        const WCHAR *types[]={L"Windows 电脑",L"台式机",L"笔记本"};
        for(int i=0;i<3;i++)SendDlgItemMessageW(h,274,CB_ADDSTRING,0,(LPARAM)types[i]);
        SYSTEM_POWER_STATUS s;
        int type=GetSystemPowerStatus(&s)&&s.BatteryFlag!=255?((s.BatteryFlag&128)?1:2):0;
        SendDlgItemMessageW(h,274,CB_SETCURSEL,type,0);
        WCHAR text[96];swprintf(text,96,L"同步本机已有 %d 条及后续生活记录",lifeNumber("count",0,NULL));
        SetDlgItemTextW(h,275,text);
        return TRUE;
    }
    if(!j)return FALSE;
    if(m==WM_TIMER&&w==7&&j->thread){
        if(WaitForSingleObject(j->thread,0)!=WAIT_OBJECT_0)return TRUE;
        KillTimer(h,7);CloseHandle(j->thread);j->thread=NULL;loginControls(h,TRUE);
        if(j->mode==3){
            if(!lifeWrite("BEGIN IMMEDIATE",0,NULL)||!lifeWrite("spaceOut",0,NULL)||!lifeWrite("forget",0,NULL)||!lifeWrite("COMMIT",0,NULL)){
                lifeWrite("ROLLBACK",0,NULL);MessageBoxW(h,L"本机移除失败，请重试。",title,MB_ICONWARNING);return TRUE;
            }
            if(flight)flight->ignore=TRUE;
            KillTimer(window,SPACE_TICK);
            if(j->status!=200)MessageBoxW(h,L"已移除本机登录。网络请求未完成，请在管理端撤销旧设备。",title,MB_ICONINFORMATION);
            EndDialog(h,2);return TRUE;
        }
        int info=j->mode==1?277:285;
        if(j->status!=200){
            SetDlgItemTextW(h,info,j->status==403?L"请核对密码、授权与系统时间。":j->status==429?L"尝试次数过多，请稍后再试。":
                j->status==409?L"请检查设备数量或存储。":L"连接失败，请核对私人服务地址与网络。");
        }else if(j->mode==1){
            if(save9(j->code,&j->wire,j->sync)){EndDialog(h,1);return TRUE;}
            SetDlgItemTextW(h,277,L"请检查本机系统保护与原资料库关联。未保存登录。");
        }else if(!showSpaceRows(h,j->reply))SetDlgItemTextW(h,285,L"无法显示设备列表。");
        free(j->reply);j->reply=NULL;
        return TRUE;
    }
    if(j->thread)return m==WM_CLOSE||m==WM_COMMAND;
    if(m==WM_CLOSE||(m==WM_COMMAND&&LOWORD(w)==IDCANCEL)){EndDialog(h,0);return TRUE;}
    if(m!=WM_COMMAND)return FALSE;
    if(LOWORD(w)==272){DialogBoxW(instance,MAKEINTRESOURCEW(278),h,generator9);return TRUE;}
    if(LOWORD(w)!=IDOK&&LOWORD(w)!=286)return FALSE;
    j->mode=GetDlgItem(h,271)?1:LOWORD(w)==286?3:2;
    if(j->mode==1){
        WCHAR host[240];GetDlgItemTextW(h,271,host,240);
        WCHAR checked[256];
        if(!parseHost(host,checked)||wcslen(checked)>230){SetDlgItemTextW(h,277,L"请输入自己的私人服务 HTTPS 根地址。");return TRUE;}
        swprintf(host,240,L"https://%ls",checked);
        CharLowerBuffW(host,(DWORD)wcslen(host));
        int len=GetDlgItemTextW(h,273,j->password,258);
        int chars=0;for(int i=0;i<len;i++)if(!IS_LOW_SURROGATE(j->password[i]))chars++;
        if(chars<20||chars>128||!WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,host,-1,j->origin,240,NULL,NULL)){
            SetDlgItemTextW(h,277,L"请输入 HTTPS 根地址与 20 至 128 字符的已有个人密码。");return TRUE;
        }
        int type=(int)SendDlgItemMessageW(h,274,CB_GETCURSEL,0,0);
        j->kind=type==1?"desktop":type==2?"laptop":"windows";
        j->sync=IsDlgButtonChecked(h,275)==BST_CHECKED;
        j->battery=IsDlgButtonChecked(h,276)==BST_CHECKED;
        SetDlgItemTextW(h,273,L"");SetDlgItemTextW(h,277,L"正在验证设备…");
    }else{
        if(j->mode==3&&MessageBoxW(h,L"移除本机凭据，保留本机资料与待传队列。已发请求可能完成。",L"退出登录",MB_YESNO|MB_DEFBUTTON2)!=IDYES)return TRUE;
        if(!unlock9(&j->wire,"spaceGet")){
            if(j->mode==3){j->status=0;j->thread=CreateEventW(NULL,TRUE,TRUE,NULL);SetTimer(h,7,80,NULL);}
            else SetDlgItemTextW(h,285,L"无法读取本机凭据，请退出后重新登录。");
            return TRUE;
        }
        j->report=reportAllowed();SetDlgItemTextW(h,285,L"正在连接私人空间…");
    }
    j->thread=CreateThread(NULL,0,work9,j,0,NULL);
    if(j->thread){loginControls(h,FALSE);SetTimer(h,7,100,NULL);}
    else SetDlgItemTextW(h,j->mode==1?277:285,L"暂时无法连接。");
    return TRUE;
}
static void openSpace(void){
    BOOL opened=ls.db!=NULL;if(!lifeLocal(TRUE))return;
    HWND owner=lp?lp->h:window;
    if(hasAccess()&&!spaceActive())MessageBoxW(owner,L"请先在生活空间暂停旧版同步。",title,MB_ICONINFORMATION);
    else{
        for(int i=0;i<2;i++){
            SpaceJob job={0};job.mode=spaceActive()?2:1;
            INT_PTR result=DialogBoxParamW(instance,MAKEINTRESOURCEW(job.mode==1?270:283),owner,account9,(LPARAM)&job);
            if(job.thread){WaitForSingleObject(job.thread,INFINITE);CloseHandle(job.thread);}
            free(job.reply);SecureZeroMemory(&job,sizeof job);
            if(result!=1)break;
            SetTimer(window,SPACE_TICK,91000,NULL);
            if(lp)lifeQueue(400);
        }
    }
    lifeNext();lifeBadge();
    if(!opened)lifeClose();
}
