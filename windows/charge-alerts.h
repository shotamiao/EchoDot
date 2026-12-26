#pragma once
static ULONGLONG nextAlert;
static BOOL alerts;
typedef struct {WCHAR host[256],token[46];} AlertKey;
static struct {WCHAR id[33];int state;} levels[32];
static void notifyUser(const WCHAR *caption,const WCHAR *body){
    if(!hasIcon || locked || currentLock()==1)return;
#ifdef ECHODOT_FLUENT
    fluentNotify(caption,body);
    return;
#endif
    NOTIFYICONDATAW info=tray;
    info.uFlags=NIF_INFO|NIF_REALTIME;info.dwInfoFlags=NIIF_INFO|NIIF_RESPECT_QUIET_TIME;
    lstrcpynW(info.szInfoTitle,caption,64);lstrcpynW(info.szInfo,body,256);
    Shell_NotifyIconW(NIM_MODIFY,&info);
}
static BOOL validAlertKey(const WCHAR *key){
    return wcslen(key)==43 && wcsspn(key,L"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-")==43;
}
static BOOL bindAlerts(const WCHAR *host,const WCHAR *key){
    AlertKey data={0};wcscpy(data.host,host);wcscpy(data.token,key);
    DATA_BLOB src={sizeof(data),(BYTE*)&data},out={0};
    BOOL ok=CryptProtectData(&src,L"EchoDot batteries",NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&out);
    SecureZeroMemory(&data,sizeof(data));
    if(!ok)return FALSE;
    ok=storeValue(L"PrivateAlerts",REG_BINARY,out.pbData,out.cbData);
    LocalFree(out.pbData);return ok;
}
static BOOL readAlertKey(const WCHAR *host,WCHAR *value){
    BYTE buf[2048];DWORD size=sizeof(buf);
    if(RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"PrivateAlerts",RRF_RT_REG_BINARY,NULL,buf,&size))return FALSE;
    DATA_BLOB in={size,buf},out={0};
    if(!CryptUnprotectData(&in,NULL,NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&out))return FALSE;
    AlertKey *p=(AlertKey*)out.pbData;
    BOOL ok=out.cbData==sizeof(*p) && !p->host[255] && !p->token[45] && !_wcsicmp(p->host,host) && validAlertKey(p->token);
    if(ok)wcscpy(value,p->token);
    SecureZeroMemory(out.pbData,out.cbData);LocalFree(out.pbData);return ok;
}
static void forgetAlerts(void){
    LONG status=RegDeleteKeyValueW(HKEY_CURRENT_USER,CONFIG,L"PrivateAlerts");
    alerts=FALSE;nextAlert=0;ZeroMemory(levels,sizeof(levels));
    alertNote=status==ERROR_SUCCESS || status==ERROR_FILE_NOT_FOUND?L"低电量 ≤ 20% 或充满时提醒。":L"删除失败，请检查注册表写入权限。";
    CheckDlgButton(window,ID_ALERTS,BST_UNCHECKED);InterlockedIncrement(&privacyVersion);
}
static void changeAlerts(void){
    if(IsDlgButtonChecked(window,ID_ALERTS)!=BST_CHECKED){forgetAlerts();repaint();return;}
    CheckDlgButton(window,ID_ALERTS,BST_UNCHECKED);
    WCHAR host[256],url[310],token[46]={0};
    GetDlgItemTextW(window,ID_PEER_HOST,url,310);
    if(!device.enabled || exiting || pausing || !parseHost(url,host) || _wcsicmp(device.host,host)){
        alertNote=L"请开启同步，并使用相同的服务地址。";repaint();return;
    }
    GetDlgItemTextW(window,ID_PEER_KEY,token,46);
    if(!validAlertKey(token)){alertNote=L"请先填写互联只读密钥。";repaint();SecureZeroMemory(token,sizeof(token));return;}
    clearPeers();
    WCHAR prompt[480];
    swprintf(prompt,480,L"用 Windows 加密保存互联密钥，随同步发送给\nhttps://%ls\n当其他设备电量不高于 20%% 或充满时提醒。关闭提醒会删除密钥。",host);
    if(MessageBoxW(window,prompt,L"开启跨设备电量提醒？",MB_OKCANCEL|MB_ICONQUESTION)==IDOK &&
       device.enabled && !pausing && !_wcsicmp(host,device.host)){
        alerts=bindAlerts(host,token);
        CheckDlgButton(window,ID_ALERTS,alerts?BST_CHECKED:BST_UNCHECKED);
        nextAlert=0;alertNote=alerts?L"随下次同步检查电量。":L"系统加密失败，提醒未开启。";
    }
    SecureZeroMemory(token,sizeof(token));repaint();
}
static void processLevels(WCHAR *raw){
    if(wcsncmp(raw,L"ED6",3) || (raw[3] && raw[3]!=L';')){
        alertNote=L"未收到提醒数据，请检查 v0.6 服务与密钥。";return;
    }
    alertNote=raw[3]?L"已检查其他设备 · 低电量或充满时提醒。":L"暂时没有其他设备的有效电量。";
    if(locked || currentLock()==1 || !raw[3])return;
    WCHAR *p=raw+4,msg[256]={0};
    for(int j=0;j<32 && p;j++){
        WCHAR *row=p;p=wcschr(row,L';');if(p)*p++=0;
        WCHAR *pct=wcschr(row,L',');if(!pct)continue;*pct++=0;
        WCHAR *charge=wcschr(pct,L',');if(!charge)continue;*charge++=0;
        WCHAR *encoded=wcschr(charge,L',');if(!encoded)continue;*encoded++=0;
        if(!*row || wcslen(row)>32 || row[wcsspn(row,L"abcdefghijklmnopqrstuvwxyz0123456789_-")] ||
           !*pct || wcslen(pct)>3 || pct[wcsspn(pct,L"0123456789")] || wcslen(charge)!=1 || *charge<'0'||*charge>'3')continue;
        char buf[96];DWORD n=sizeof(buf);WCHAR name[50]={0};
        if(!CryptStringToBinaryW(encoded,0,CRYPT_STRING_HEXRAW,(BYTE*)buf,&n,NULL,NULL) ||
            !MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,buf,n,name,49) || wcspbrk(name,L"\n\r\t"))continue;
        for(int i=0;i<32;i++)if(!levels[i].id[0] || !wcscmp(row,levels[i].id)){
            wcscpy(levels[i].id,row);
            int event=batteryEvent(&levels[i].state,_wtoi(pct),*charge-'0');
            if(event && wcslen(msg)<185){
                WCHAR line[70];
                if(event==1)swprintf(line,70,L"%ls 仅剩 %ls%%",name,pct);
                else swprintf(line,70,L"%ls 已充满",name);
                if(*msg)wcscat(msg,L"\n");
                wcscat(msg,line);
            }
            break;
        }
    }
    if(*msg)notifyUser(L"EchoDot · 电量提醒",msg);
}
