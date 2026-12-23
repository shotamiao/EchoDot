// Device-only login and snapshots. Independent of both public and life credentials.
#define FLEET_ORIGIN "https://devices.shotamiao.online"
#define FLEET_EVENT (WM_APP+140)
#define FLEET_TIMER 918
typedef struct {int id,limit;BOOL low;} FleetWatch;
static FleetWatch fleetStates[32];
static BOOL fleetLow(FleetWatch *w,int id,int level,int plugged,int limit){
    if(w->id!=id||w->limit!=limit)*w=(FleetWatch){id,limit,FALSE};
    if(!limit||level<0||level>100)return FALSE;
    if(level>=limit+5||level==100)w->low=FALSE;
    if(plugged||level>=limit||w->low)return FALSE;
    w->low=TRUE;return TRUE;
}
static BOOL fleetParse(const char *raw,BOOL announce){
    if(!raw||strncmp(raw,"F1\n",3)||strlen(raw)>20000)return FALSE;
    const char *p=raw+3;int count=0,self=0;
    FleetWatch next[32]={0};WCHAR msg[256]={0};
    while(*p){
        char kind[10],state[9],pct[5],charge[2],hex[481];int id,own,age,limit,n=0;
        if(count==32||sscanf(p,"%8d %9[a-z] %1d %8[a-z] %4[0-9-] %1[01-] %10d %3d %480[0-9a-f-]%n",
          &id,kind,&own,state,pct,charge,&age,&limit,hex,&n)!=9||!n||(p[n]&&p[n]!='\n')||
          id<1||own>1||limit<0||limit>100||age< -1)return FALSE;
        p+=n;if(*p)p++;
        BOOL online=!strcmp(state,"online");
        if(!online&&strcmp(state,"offline"))return FALSE;
        if(strcmp(kind,"phone")&&strcmp(kind,"tablet")&&strcmp(kind,"desktop")&&strcmp(kind,"laptop")&&strcmp(kind,"windows"))return FALSE;
        self+=own;
        int level=-1;
        if(strcmp(pct,"-")){
            if(!online||strspn(pct,"0123456789")!=strlen(pct)||atoi(pct)>100||*charge=='-')return FALSE;
            level=atoi(pct);
        }else if(*charge!='-')return FALSE;
        WCHAR text[81]=L"请及时充电";
        if(strcmp(hex,"-")){
            size_t length=strlen(hex);BYTE bytes[241]={0};
            if(length%2||!wireBytes(bytes,hex,length/2)||memchr(bytes,0,length/2)||
              !MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,(char*)bytes,-1,text,81)||wcspbrk(text,L"\r\n\t"))return FALSE;
        }
        FleetWatch *w=next+count++;
        for(int i=0;i<32;i++)if(fleetStates[i].id==id)*w=fleetStates[i];
        if(!own&&announce&&fleetLow(w,id,level,*charge!='0',limit)){
            WCHAR line[128];swprintf(line,128,L"%ls %d · %d%%  %ls",spaceKind(kind),id,level,text);
            if(wcslen(msg)+wcslen(line)<255){if(*msg)wcscat(msg,L"\n");wcscat(msg,line);}
            else w->low=FALSE;
        }
    }
    if(self!=1)return FALSE;
    if(announce){memcpy(fleetStates,next,sizeof next);if(*msg)notifyUser(L"EchoDot · 设备低电量",msg);}
    return TRUE;
}
typedef struct {
    Wire wire;WCHAR password[258];char code[640],body[540],*response;
    BOOL join,leave,stored;DWORD status;LONG generation;
} FleetJob;
static BOOL fleetBusy,fleetReceive,fleetJoined;
static ULONGLONG fleetTime;
static WCHAR *fleetSnapshot;
static const WCHAR *fleetStatus=L"";
static BOOL fleetStore(const char *code){
    DATA_BLOB in={(DWORD)strlen(code)+1,(BYTE*)code},out={0};
    if(!CryptProtectData(&in,L"EchoDot devices",NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&out))return FALSE;
    BOOL ok=storeValue(L"FleetIdentity",REG_BINARY,out.pbData,out.cbData);
    LocalFree(out.pbData);return ok;
}
static BOOL fleetLoad(Wire *wire){
    BYTE buf[2048];DATA_BLOB in={sizeof buf,buf},out={0};
    if(RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"FleetIdentity",RRF_RT_REG_BINARY,NULL,buf,&in.cbData)||
       !CryptUnprotectData(&in,NULL,NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&out))return FALSE;
    BOOL ok=out.cbData&&!out.pbData[out.cbData-1]&&!strncmp((char*)out.pbData,FLEET_ORIGIN "|",sizeof(FLEET_ORIGIN))&&
       wireParse(wire,(char*)out.pbData)&&wire->signedIn;
    SecureZeroMemory(out.pbData,out.cbData);LocalFree(out.pbData);return ok;
}
static void fleetFree(FleetJob *j){free(j->response);stZero(j,sizeof *j);}
static DWORD WINAPI fleetWorker(void *ptr){
    FleetJob *j=ptr;SYSTEM_POWER_STATUS s={0};
    BOOL battery=GetSystemPowerStatus(&s)&&s.BatteryFlag<128;
    if(j->join){
        j->status=login9(FLEET_ORIGIN,j->password,battery?"laptop":"desktop",FALSE,TRUE,j->code,&j->wire,wirePost);
        SecureZeroMemory(j->password,sizeof j->password);
        if(j->status!=200)goto done;
        if(!fleetStore(j->code)){
            signed9(&j->wire,"logout",&j->response);j->status=500;goto done;
        }
        j->stored=TRUE;
    }
    if(!j->leave&&j->generation!=InterlockedCompareExchange(&privacyVersion,0,0)){j->status=0;goto done;}
    if(!*j->body){
        strcpy(j->body,"fleet - -");
        if(battery&&s.BatteryLifePercent<=100)
            snprintf(j->body,sizeof j->body,"fleet %u %d",(unsigned)s.BatteryLifePercent,!!(s.BatteryFlag&8)||s.ACLineStatus==1);
    }
    j->status=signed9(&j->wire,j->body,&j->response);
done:
    if(!PostMessageW(window,FLEET_EVENT,0,(LPARAM)j))fleetFree(j);
    return 0;
}
static void fleetComplete(FleetJob *j){
    fleetBusy=FALSE;
    if(j->stored)fleetJoined=TRUE;
    if(j->leave||j->status!=200){
        if(j->leave&&j->status==200)fleetStatus=L"已退出";
        else if(j->leave)fleetStatus=L"本机已退出，远端未确认移除";
        else if(j->status==403)fleetStatus=j->join&&!j->stored?L"密码不正确或登录已过期":L"设备授权失效，请退出后重新加入";
        else if(j->status==409)fleetStatus=L"设备数量已满或设备已移除";
        else if(j->status==429)fleetStatus=L"请求过多，请稍后再试";
        else fleetStatus=L"同步失败，请检查设备服务、时间与网络";
        free(fleetSnapshot);fleetSnapshot=NULL;
    }else if(reportAllowed()&&fleetParse(j->response,fleetReceive&&!locked&&currentLock()!=1)){
        free(fleetSnapshot);fleetSnapshot=stWide(j->response);fleetTime=GetTickCount64();
        fleetStatus=!strncmp(j->body,"rule ",5)?L"提醒设置已同步":L"已同步";
    }else{free(fleetSnapshot);fleetSnapshot=NULL;fleetStatus=L"未获得有效设备状态";}
    fleetFree(j);
}
static BOOL fleetStart(const WCHAR *password,const char *body){
    BOOL leave=body&&!strcmp(body,"logout");
    if(fleetBusy||(!leave&&!reportAllowed())||fleetJoined==!!password)return FALSE;
    FleetJob *j=calloc(1,sizeof *j);if(!j)return FALSE;
    j->generation=privacyVersion;j->leave=leave;
    if(password){
        if(!*password||wcslen(password)>256){fleetFree(j);return FALSE;}
        j->join=TRUE;wcscpy(j->password,password);
    }else if(!fleetLoad(&j->wire)){
        fleetFree(j);fleetStatus=L"本机凭据不可用，请退出并重新加入";
        if(!leave)return FALSE;
        j=NULL;
    }
    if(leave){
        LONG r=RegDeleteKeyValueW(HKEY_CURRENT_USER,CONFIG,L"FleetIdentity");
        if(r!=ERROR_SUCCESS&&r!=ERROR_FILE_NOT_FOUND){if(j)fleetFree(j);return FALSE;}
        fleetJoined=FALSE;free(fleetSnapshot);fleetSnapshot=NULL;ZeroMemory(fleetStates,sizeof fleetStates);
        if(!j)return TRUE;
    }
    if(body)strcpy(j->body,body);
    HANDLE h=CreateThread(NULL,0,fleetWorker,j,0,NULL);
    if(!h){fleetFree(j);return FALSE;}
    CloseHandle(h);fleetBusy=TRUE;return TRUE;
}
static void fleetInit(void){
    DWORD size=0,value=0,len=sizeof value;
    fleetJoined=!RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"FleetIdentity",RRF_RT_REG_BINARY,NULL,NULL,&size);
    fleetReceive=!RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"FleetNotify",RRF_RT_REG_DWORD,NULL,&value,&len)&&value==1;
    SetTimer(window,FLEET_TIMER,90000,NULL);
    if(fleetJoined)fleetStart(NULL,NULL);
}
static BOOL fleetCommand(const char *id,const char *op,int n,const WCHAR **a){
    BOOL ok=FALSE;
    if(!strcmp(op,"fleet")&&!n){
        WCHAR age[32];swprintf(age,32,L"%llu",(GetTickCount64()-fleetTime)/1000);
        BOOL visible=reportAllowed()&&!locked;
        const WCHAR *v[]={fleetJoined?L"1":L"0",fleetReceive?L"1":L"0",fleetBusy?L"1":L"0",
          visible?fleetStatus:L"隐身或锁定中",visible&&fleetSnapshot?fleetSnapshot:L"",age};
        return stRows(id,"SELECT ?1,?2,?3,?4,?5,?6",6,6,v);
    }
    if(!strcmp(op,"fleetJoin")&&n==1)ok=fleetStart(a[0],NULL);
    if(!strcmp(op,"fleetRefresh")&&!n)ok=fleetStart(NULL,NULL);
    if(!strcmp(op,"fleetLeave")&&!n)ok=fleetStart(NULL,"logout");
    if(!strcmp(op,"fleetNotify")&&n==1){
        DWORD value=!wcscmp(a[0],L"1");
        ok=storeValue(L"FleetNotify",REG_DWORD,&value,sizeof value);
        if(ok){fleetReceive=value;ZeroMemory(fleetStates,sizeof fleetStates);}
    }
    if(!strcmp(op,"fleetRule")&&n==3&&*a[0]&&*a[1]&&wcslen(a[0])<=8&&wcslen(a[1])<=3&&
        !a[0][wcsspn(a[0],L"0123456789")]&&!a[1][wcsspn(a[1],L"0123456789")]&&_wtoi(a[1])<=100&&wcslen(a[2])<=80){
        char *s=stUtf(a[2]),hex[481]="-",body[540];
        if(s&&strlen(s)<=240){
            if(*s)wireHex(hex,(BYTE*)s,strlen(s));
            snprintf(body,sizeof body,"rule %d %d %s",_wtoi(a[0]),_wtoi(a[1]),hex);
            ok=fleetStart(NULL,body);
        }
        free(s);
    }
    if(ok)stRespond(id,"ok");
    return ok;
}
