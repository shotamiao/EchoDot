#pragma once
static const int minutesList[]={0,1,5,10,15,30};
static BOOL savePolicy(Policy *p){
    if(!storeValue(L"LocalPolicy5",REG_BINARY,p,sizeof(*p))){
        MessageBoxW(window,L"无法保存本机设置，仍使用原有规则。",title,MB_ICONWARNING);return FALSE;
    }
    policy=*p;
    return TRUE;
}
static void loadPolicy(void){
    DWORD n=sizeof(policy);Policy p={0};WCHAR temp[49];
    LONG error=RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"LocalPolicy5",RRF_RT_REG_BINARY,NULL,&p,&n);
    if(error==ERROR_FILE_NOT_FOUND || error==ERROR_PATH_NOT_FOUND)return;
    if(!error && n==sizeof(p) && p.mode>=0 && p.mode<4 && (p.peers==0 || p.peers==1) &&
        !p.rules[2048] && parsePolicy(p.rules,L"",temp)){
        for(size_t i=0;i<ARRAYSIZE(minutesList);i++)if(p.minutes==minutesList[i]){policy=p;return;}
    }
    policy.mode=3;
}
static void combo(HWND h,int id,const WCHAR **names,int count,int index){
    for(int i=0;i<count;i++)SendDlgItemMessageW(h,id,CB_ADDSTRING,0,(LPARAM)names[i]);
    SendDlgItemMessageW(h,id,CB_SETCURSEL,index,0);
}
static INT_PTR CALLBACK policyDialog(HWND h,UINT msg,WPARAM w,LPARAM l){
    (void)l;
    if(msg==WM_INITDIALOG){
        const WCHAR *modes[]={L"应用原名",L"智能分类",L"仅白名单",L"始终隐身"};
        const WCHAR *idle[]={L"关闭",L"1 分钟",L"5 分钟",L"10 分钟",L"15 分钟",L"30 分钟"};
        WCHAR state[60]=L"未开启";
        LONGLONG remaining=policy.until-time(NULL);
        if(remaining>0)swprintf(state,60,L"保持隐身（剩余约 %lld 分钟）",(remaining+59)/60);
        const WCHAR *timer[]={state,L"隐身 15 分钟",L"隐身 1 小时",L"隐身 3 小时",L"取消临时隐身"};
        int index=0;
        for(int i=0;i<6;i++)if(minutesList[i]==policy.minutes)index=i;
        combo(h,ID_MODE,modes,4,policy.mode);combo(h,ID_AWAY,idle,6,index);combo(h,ID_TIMER,timer,5,0);
        SendDlgItemMessageW(h,ID_RULES,EM_SETLIMITTEXT,2048,0);
        SendDlgItemMessageW(h,ID_SAMPLE,EM_SETLIMITTEXT,48,0);
        SetDlgItemTextW(h,ID_RULES,policy.rules);SetDlgItemTextW(h,ID_SAMPLE,L"Visual Studio Code");
        return TRUE;
    }
    if(msg!=WM_COMMAND)return FALSE;
    int id=LOWORD(w);
    if(id==IDCANCEL){EndDialog(h,IDCANCEL);return TRUE;}
    if(id!=IDOK && id!=ID_TRY)return FALSE;
    Policy p=policy;
    p.mode=(int)SendDlgItemMessageW(h,ID_MODE,CB_GETCURSEL,0,0);
    int index=(int)SendDlgItemMessageW(h,ID_AWAY,CB_GETCURSEL,0,0);
    int timer=(int)SendDlgItemMessageW(h,ID_TIMER,CB_GETCURSEL,0,0);
    if(index<0 || index>=6 || p.mode<0 || p.mode>=4 || timer<0 || timer>=5)return TRUE;
    p.minutes=minutesList[index];
    const int duration[]={0,900,3600,10800,0};
    if(timer)p.until=timer==4?0:time(NULL)+duration[timer];
    SecureZeroMemory(p.rules,sizeof(p.rules));
    GetDlgItemTextW(h,ID_RULES,p.rules,2049);
    WCHAR value[49]={0};
    if(!parsePolicy(p.rules,L"",value)){
        SetDlgItemTextW(h,ID_HINT,L"规则有误。请检查名称、等号、重复项和自定义文案。");return TRUE;
    }
    if(id==ID_TRY){
        GetDlgItemTextW(h,ID_SAMPLE,value,49);
        BOOL hidden=p.until>time(NULL) || policyDecide(value,L"",p.mode,p.rules);
        SetDlgItemTextW(h,ID_HINT,hidden?L"隐身，设备显示离线":*value?value:L"不显示应用");
    }else if(savePolicy(&p))EndDialog(h,IDOK);
    return TRUE;
}
