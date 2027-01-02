#define COBJMACROS
#include "device.h"
#include "portable.h"
#include <stdio.h>
#include <wtsapi32.h>
#include <shellapi.h>
#include <commctrl.h>
#include "resource.h"

#define TRAY_EVENT (WM_APP+1)
#define RESPONSE   (WM_APP+2)
#define REFRESH    1
#define EXIT_LIMIT 2
#define AFTER_HIDE 3
#define POWER_CHANGED 4
static const WCHAR title[] = L"EchoDot v0.16  ·  电脑在线状态";
static const WCHAR project[] = L"https://github.com/shotamiao/EchoDot";
static HWND window,floating;
static const WCHAR *alertNote=L"低电量 ≤ 20% 或充满时提醒。";
static const WCHAR *updateNote=L"EchoDot v0.16  ·  正式版通道";
static NOTIFYICONDATAW tray;
static UINT taskbarCreated;
static Device device;
static BOOL busy, pausing, exiting, hasIcon, background;
static BOOL locked, sessionEvents, pending,hiddenAck;
static int displayState=-1,lockState=-1;
static volatile LONG privacyVersion;
static HPOWERNOTIFY displayListener;
static const GUID displayGuid={0x2b84c20e,0xad23,0x4ddf,{0x93,0xdb,0x05,0xff,0xbd,0x7e,0xfc,0xa5}};
static int currentLock(void) {
    LPWSTR raw=NULL;
    DWORD bytes=0;
    if(!WTSQuerySessionInformationW(WTS_CURRENT_SERVER_HANDLE,WTS_CURRENT_SESSION,WTSSessionInfoEx,&raw,&bytes))return -1;
    int result=-1;
    WTSINFOEXW *info=(WTSINFOEXW*)raw;
    if(info && bytes>=sizeof(*info) && info->Level==1) {
        DWORD state=info->Data.WTSInfoExLevel1.SessionFlags;
        if(state==WTS_SESSIONSTATE_LOCK || state==WTS_SESSIONSTATE_UNLOCK)
            result=state==WTS_SESSIONSTATE_LOCK;
    }
    WTSFreeMemory(raw);
    return result;
}
static HINSTANCE instance;

static Policy policy={.mode=1};
typedef struct { BOOL query;WCHAR batteries[8192];Device copy; Policy prefs; BOOL online,hidden,alreadyHidden,skipped; Reading reading; int display,lock; LONG version; } Request;
static Request request;
#include "monitor.h"
#include "peers.h"
#include "policy-dialog.h"
#include "layout.h"
#ifndef ECHODOT_FLUENT
static void updateChecks(void);
#include "desktop.h"
#endif
#include "charge-alerts.h"
#ifndef ECHODOT_FLUENT
#include "updates.h"
#endif
#include "life.h"

#ifndef ECHODOT_FLUENT
static void status(const WCHAR *state, const WCHAR *info) {
    lstrcpynW(syncTitle,state,64);
    lstrcpynW(syncMessage,info,136);
    repaint();
    swprintf(tray.szTip,128,L"EchoDot · %.32ls\n%.78ls",state,info);
    if (hasIcon) Shell_NotifyIconW(NIM_MODIFY,&tray);
}

static void controls(void) {
    BOOL editable = !device.enabled && !pausing;
    EnableWindow(GetDlgItem(window,ID_HOST),editable);
    EnableWindow(GetDlgItem(window,ID_KEY),editable);
    EnableWindow(GetDlgItem(window,ID_UNSHARE),!pausing && !exiting);
    for(int id=ID_UPTIME;id<=ID_LAST_SYNC;id++)EnableWindow(GetDlgItem(window,id),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_SHARE),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_POWER),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_HEADSET),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_SYNC),!pausing && !exiting);
    SetDlgItemTextW(window,ID_SYNC,pausing ? L"正在暂停…" :
        device.enabled ? L"暂停同步" : L"保存并开始同步");
}

static DWORD WINAPI sendThread(void *param) {
    Request *r = param;
    WCHAR label[49]={0},id[261]={0};
    Policy *p=&r->prefs;
    r->hidden=r->online && (p->mode==3 || p->until>time(NULL));
    BOOL active=r->online && !r->hidden;
    DWORD need=r->copy.fields | (p->peers?AUDIO_FIELDS:0) | (p->minutes?SHOW_IDLE:0);
    r->reading=sampleReading(active && (p->peers || r->copy.sharePower),
        active && (p->peers || r->copy.shareHeadset),active?need:0,r->display,r->lock);
    if(active && (r->copy.shareApp || (r->copy.fields&SHOW_LOCK))){
        int latest=currentLock();
        if(latest>=0)r->reading.locked=latest;
        if(r->copy.shareApp && r->display!=0 && r->reading.locked==0){
            foregroundApp(label,id);
            r->hidden=policyDecide(label,id,p->mode,p->rules);
        }
    }
    if(r->hidden)r->copy.fields=0;
    r->reading.away=active && !r->hidden && awayAfter(p->minutes,r->reading.idle);
    r->reading.peer=active && !r->hidden && p->peers;
    if(r->hidden || r->reading.away)label[0]=0;
    SecureZeroMemory(id,sizeof(id));
    SecureZeroMemory(p,sizeof(*p));
    WCHAR secret[46]={0};
    if(r->query && !r->hidden)readAlertKey(r->copy.host,secret);
    DWORD code = 0;
    r->skipped=r->hidden && r->alreadyHidden;
    if(r->skipped)code=204;
    else if(!r->online || r->version==InterlockedCompareExchange(&privacyVersion,0,0))
        code=postWithAlerts(&r->copy,r->online && !r->hidden,label,&r->reading,secret,r->batteries);
    SecureZeroMemory(secret,sizeof(secret));
    if (label[0] && code==400 && r->version==InterlockedCompareExchange(&privacyVersion,0,0))
        code=postReading(&r->copy,TRUE,NULL,&r->reading);
    if (r->online && !r->hidden && code==400 && r->version==InterlockedCompareExchange(&privacyVersion,0,0) &&
        (r->copy.sharePower || r->copy.shareHeadset || r->copy.fields)) {
        r->reading=sampleReading(FALSE,FALSE,0,-1,-1);
        code=postLabel(&r->copy,TRUE,NULL);
    }
    SecureZeroMemory(label,sizeof(label));
    SecureZeroMemory(&r->copy,sizeof(Device));
    PostMessageW(window, RESPONSE, code, r->online);
    return 0;
}

static void sendSignal(BOOL online) {
    if (busy) { if (online) pending=TRUE; return; }
    pending=FALSE;
    // Once offline is acknowledged, global invisibility needs no further sampling.
    if(online && hiddenAck && (policy.mode==3 || policy.until>time(NULL))){
        status(L"已隐身",L"保持离线，未分享应用或电量。");return;
    }
    request.query=online && alerts && GetTickCount64()>=nextAlert;
    request.batteries[0]=0;
    request.alreadyHidden=hiddenAck;
    request.skipped=request.hidden=FALSE;
    busy = TRUE;
    request.version=InterlockedCompareExchange(&privacyVersion,0,0);
    request.copy = device;
    request.prefs=policy;
    request.display=displayState;
    request.lock=lockState;
    if(online && (device.fields&SHOW_LOCK || device.shareApp)) {
        int current=currentLock();
        if(current>=0)request.lock=current;
    }
    if (locked || request.lock==1) request.copy.shareApp=FALSE;
    request.online = online;
    HANDLE thread = CreateThread(NULL,0,sendThread,&request,0,NULL);
    if (thread) CloseHandle(thread);
    else {
        SecureZeroMemory(&request.copy,sizeof(Device));
        PostMessageW(window,RESPONSE,0,online);
    }
}

static void start(void) {
    hiddenAck=FALSE;
    controls();
    status(L"正在连接",L"等待网站确认…");
    SetTimer(window,REFRESH,60000,NULL);
    sendSignal(TRUE);
}

static void stop(BOOL quit) {
    if (exiting) return;
    InterlockedIncrement(&privacyVersion);
    exiting = quit;
    KillTimer(window,REFRESH);
    KillTimer(window,AFTER_HIDE);
    KillTimer(window,POWER_CHANGED);
    if (quit) {
        ShowWindow(window,SW_HIDE);
        if (!device.enabled && !pausing) { DestroyWindow(window); return; }
        SetTimer(window,EXIT_LIMIT,6000,NULL);
    } else {
        device.enabled = FALSE;
        if (!save(&device))
            MessageBoxW(window,L"暂停状态保存失败，请检查 Windows 用户权限。",L"EchoDot",MB_ICONWARNING);
    }
    if (pausing) return;
    pausing = TRUE;
    controls();
    status(L"正在暂停",L"正在通知网站…");
    if (!busy) sendSignal(FALSE);
}

static void toggle(void) {
    if (pausing || exiting) return;
    if (device.enabled) { stop(FALSE); return; }
    WCHAR raw[320],key[80];
    GetDlgItemTextW(window,ID_HOST,raw,320);
    GetDlgItemTextW(window,ID_KEY,key,80);
    Device temp = {0};
    if (!parseHost(raw,temp.host)) {
        MessageBoxW(window,L"请填写你部署的 HTTPS 根地址，不含路径或端口。示例域名不能用于同步。",L"检查地址",MB_ICONINFORMATION);
        SetFocus(GetDlgItem(window,ID_HOST));
        return;
    }
    if(!key[0]&&!_wcsicmp(temp.host,device.host))lstrcpynW(key,device.key,80);
    if (!validKey(key)) {
        MessageBoxW(window,L"请粘贴分配给这台电脑的 24 位密钥。",L"检查电脑密钥",MB_ICONINFORMATION);
        SetFocus(GetDlgItem(window,ID_KEY));
        return;
    }
    lstrcpyW(temp.key,key);
    temp.enabled = TRUE;
    temp.fields=device.fields;
    temp.shareApp = IsDlgButtonChecked(window,ID_SHARE)==BST_CHECKED;
    temp.sharePower = IsDlgButtonChecked(window,ID_POWER)==BST_CHECKED;
    temp.shareHeadset = IsDlgButtonChecked(window,ID_HEADSET)==BST_CHECKED;
    if (!save(&temp)) {
        MessageBoxW(window,L"保存失败，请确认可以写入当前用户配置。",L"EchoDot",MB_ICONWARNING);
        return;
    }
    if(_wcsicmp(temp.host,device.host) || wcscmp(temp.key,device.key))saveSuccess(FALSE);
    if(alerts && _wcsicmp(device.host,temp.host))forgetAlerts();
    device = temp;
    SetDlgItemTextW(window,ID_KEY,L"");
    SecureZeroMemory(&temp,sizeof(temp));
    SecureZeroMemory(key,sizeof(key));
    start();
}

static void handleResponse(DWORD code, BOOL online) {
    busy = FALSE;
    if(code==204 && request.query && !request.hidden && alerts && request.version==privacyVersion){
        nextAlert=GetTickCount64()+240000;
        processLevels(request.batteries);
    }
    SecureZeroMemory(request.batteries,sizeof(request.batteries));
    hiddenAck=online && request.hidden && code==204;
    if(code==204 && !request.skipped)saveSuccess(TRUE);
    if (pausing) {
        if (online) { sendSignal(FALSE); return; }
        if (exiting) { DestroyWindow(window); return; }
        pausing = FALSE;
        controls();
        status(L"已暂停", code == 204 ? L"已通知网站这台电脑离线。" : L"未送达，网站将在心跳过期后更新。");
        return;
    }
    if (pending && device.enabled) { sendSignal(TRUE); return; }
    WCHAR line[96];
    if (code == 204) {
        SYSTEMTIME t;
        GetLocalTime(&t);
        wsprintfW(line,L"上次同步  %02u:%02u:%02u  ·  %s",t.wHour,t.wMinute,t.wSecond,
            device.shareApp && !locked ? L"应用分享已开启" :
            device.sharePower || device.shareHeadset || device.fields ? L"设备状态已同步" : L"仅分享在线状态");
        if(request.hidden)status(L"已隐身",L"已发送离线通知，未分享应用或电量。");
        else status(request.reading.away?L"暂离":L"电脑在线",line);
    } else if (code == 401) status(L"密钥有误",L"请暂停后检查本机密钥。");
    else if (code == 0) status(L"暂未连通",L"请检查网络和地址，一分钟后重试。");
    else {
        wsprintfW(line,L"服务返回 %lu，请检查服务配置。",code);
        status(L"同步失败",line);
    }
}

static void showMenu(void) {
    HMENU menu = CreatePopupMenu();
    AppendMenuW(menu,MF_STRING,ID_TODAY,L"今天与陪伴");
    AppendMenuW(menu,MF_STRING,ID_SETTINGS,L"设备与设置");
    AppendMenuW(menu,MF_STRING|(floating?MF_CHECKED:0),ID_FLOAT,L"桌面悬浮窗");
    AppendMenuW(menu,MF_STRING,ID_PROJECT,L"开发者 shotamiao · GitHub 项目");
    if (device.host[0]) AppendMenuW(menu,MF_STRING|(pausing?MF_GRAYED:0),ID_SYNC,
        device.enabled ? L"暂停同步" : L"恢复同步");
    AppendMenuW(menu,MF_SEPARATOR,0,NULL);
    AppendMenuW(menu,MF_STRING,ID_EXIT,L"退出并离线");
    POINT p;
    GetCursorPos(&p);
    SetForegroundWindow(window);
    TrackPopupMenu(menu,TPM_RIGHTBUTTON,p.x,p.y,0,window,NULL);
    DestroyMenu(menu);
    PostMessageW(window,WM_NULL,0,0);
}

static void openSettings(void) {
    if (exiting) return;
    ShowWindow(window,SW_RESTORE);
    SetForegroundWindow(window);
}

static void updateChecks(void){
    CheckDlgButton(window,ID_ALLOW_PEER,policy.peers?BST_CHECKED:BST_UNCHECKED);
    CheckDlgButton(window,ID_SHARE,device.shareApp?BST_CHECKED:BST_UNCHECKED);
    CheckDlgButton(window,ID_POWER,device.sharePower?BST_CHECKED:BST_UNCHECKED);
    CheckDlgButton(window,ID_HEADSET,device.shareHeadset?BST_CHECKED:BST_UNCHECKED);
    for(int id=ID_UPTIME;id<=ID_LAST_SYNC;id++)
        CheckDlgButton(window,id,device.fields&(1u<<(id-ID_UPTIME))?BST_CHECKED:BST_UNCHECKED);
    CheckDlgButton(window,ID_RECORD,view.record?BST_CHECKED:BST_UNCHECKED);
    repaint();
}
static void applySharing(void){
    InterlockedIncrement(&privacyVersion);
    if(device.host[0] && !save(&device)){
        device.fields=0;device.shareApp=device.shareHeadset=device.sharePower=FALSE;
        MessageBoxW(window,L"无法保存。已为本次运行关闭全部可选分享，重启前请再次确认设置。",L"EchoDot",MB_ICONWARNING);
    }
    updateChecks();
    if(device.enabled && !exiting && !pausing)sendSignal(TRUE);
}
static void changeSharing(int id){
    if(pausing || exiting){updateChecks();return;}
    BOOL on=IsDlgButtonChecked(window,id)==BST_CHECKED;
    if(id==ID_SHARE){
        if(on && !device.shareApp && MessageBoxW(window,
            L"解锁时按本机规则分享应用。默认仅显示已识别的类别，可改为原名或白名单。\n不上传标题、网址、文件名或聊天内容。",L"公开应用名",MB_OKCANCEL|MB_ICONINFORMATION)!=IDOK){
            updateChecks();return;
        }
        device.shareApp=on;
    }else if(id==ID_HEADSET)device.shareHeadset=on;
    else if(id==ID_POWER)device.sharePower=on;
    else if(id>=ID_UPTIME && id<=ID_LAST_SYNC){
        DWORD bit=1u<<(id-ID_UPTIME);
        if(on)device.fields|=bit;else device.fields&=~bit;
    }else return;
    applySharing();
}
static void changeRecording(void){
    BOOL on=IsDlgButtonChecked(window,ID_RECORD)==BST_CHECKED;
    DWORD flag=on;
    if(!storeValue(L"RecordLocal",REG_DWORD,&flag,sizeof(flag))){
        updateChecks();
        MessageBoxW(window,L"设置保存失败，记录状态未变。",L"EchoDot",MB_ICONWARNING);return;
    }
    if(!on)observeLocal(-1,TRUE);
    view.record=on;
    localRefresh(TRUE,FALSE);updateChecks();
}
static void clearHistory(void){
    if(MessageBoxW(window,L"永久删除这台电脑上的每日联网时长？\n网站记录和同步设置不受影响。",
        L"清除本机统计",MB_OKCANCEL|MB_DEFBUTTON2|MB_ICONQUESTION)!=IDOK)return;
    LocalBook old=view.book;
    localReset(&view.book);view.changed=TRUE;
    observeLocal(view.record?view.connected:-1,TRUE);
    if(view.changed){
        view.book=old;
        MessageBoxW(window,L"清除失败，请检查 Windows 用户权限。",L"EchoDot",MB_ICONWARNING);
    }else MessageBoxW(window,L"本机统计已清除。",L"EchoDot",MB_ICONINFORMATION);
    chooseDay(0);
}
static void changePage(int page){
    if(view.page==3 && page!=3)clearPeers();
    if(page==3 && view.page!=3){
        WCHAR url[310];GetDlgItemTextW(window,ID_HOST,url,310);
        SetDlgItemTextW(window,ID_PEER_HOST,url);
    }
    layout(page,TRUE);
    localRefresh(IsWindowVisible(window),FALSE);
}

// The old device window remains the tray/message owner. Foreground launches
// enter the dashboard. A missing runtime always leaves native controls available.
static BOOL returnToday;
static void showToday(void){
    if(exiting)return;
    if(stWindow || lp || !IsWindowEnabled(window)){
        HWND active=GetLastActivePopup(window);
        if(IsIconic(active))ShowWindow(active,SW_RESTORE);
        SetForegroundWindow(active);return;
    }
    if(!lifeLocal(TRUE)){openSettings();MessageBoxW(window,L"无法打开本机生活库，请检查目录权限。",title,MB_ICONERROR);return;}
    returnToday=FALSE;
    if(hasIcon)ShowWindow(window,SW_HIDE);
    INT_PTR dest=0;
    for(;;){
        dest=DialogBoxParamW(instance,MAKEINTRESOURCEW(ST_DIALOG),window,studioDialog,DASH_HTML);
        if(dest==1)DialogBoxParamW(instance,MAKEINTRESOURCEW(LIFE_DIALOG),window,lifeProc,0);
        else if(dest==4)DialogBoxParamW(instance,MAKEINTRESOURCEW(ST_DIALOG),window,studioDialog,0);
        else break;
        if(exiting)break;
    }
    lifeNext();lifeClose();
    if(!exiting && (dest!=0||!hasIcon)){
        returnToday=dest==2||dest==3||dest==5;
        openSettings();
        changePage(dest==3?2:dest==5?3:0);
        if(dest<0||dest==6)MessageBoxW(window,L"无法加载生活仪表盘。请检查 Edge WebView2 运行时，可继续使用「生活」。",title,MB_ICONWARNING);
    }
}
static INT_PTR CALLBACK dialog(HWND h,UINT msg,WPARAM w,LPARAM l) {
    if (msg == taskbarCreated && msg) {
        hasIcon = Shell_NotifyIconW(NIM_ADD,&tray);
        if (!hasIcon) openSettings();
        return TRUE;
    }
    switch (msg) {
    case FLEET_EVENT:fleetComplete((FleetJob*)l);return TRUE;
    case DASH_SHOW:showToday();return TRUE;
    case WM_INITDIALOG: {
        window = h;
        sessionEvents=WTSRegisterSessionNotification(h,NOTIFY_FOR_THIS_SESSION);
        lockState=currentLock();
        locked=lockState==1;
        displayListener=RegisterPowerSettingNotification(h,&displayGuid,DEVICE_NOTIFY_WINDOW_HANDLE);
        HICON icon = LoadIconW(instance,MAKEINTRESOURCEW(ID_ICON));
        SendMessageW(h, WM_SETICON,ICON_SMALL,(LPARAM)icon);
        SendMessageW(h, WM_SETICON,ICON_BIG,(LPARAM)icon);
        loadLocal();loadPolicy();
        SendDlgItemMessageW(h,ID_PEER_HOST,EM_SETLIMITTEXT,300,0);
        SendDlgItemMessageW(h,ID_PEER_KEY,EM_SETLIMITTEXT,45,0);
        SendDlgItemMessageW(h,ID_HOST,EM_SETLIMITTEXT,300,0);
        SendDlgItemMessageW(h,ID_KEY,EM_SETLIMITTEXT,70,0);
        tray.cbSize = sizeof(tray);
        tray.hWnd = h;
        tray.uID = 1;
        tray.uFlags = NIF_MESSAGE|NIF_ICON|NIF_TIP;
        tray.uCallbackMessage = TRAY_EVENT;
        tray.hIcon = icon;
        lstrcpyW(tray.szTip,L"EchoDot");
        hasIcon = Shell_NotifyIconW(NIM_ADD,&tray);
        lifeTick(TRUE);spaceTick();fleetInit();
        if (!RegGetValueW(HKEY_CURRENT_USER,RUN,APP_CONFIG,RRF_RT_REG_SZ,NULL,NULL,NULL))
            CheckDlgButton(h,ID_AUTORUN,BST_CHECKED);
        alerts=!RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"PrivateAlerts",RRF_RT_REG_BINARY,NULL,NULL,NULL);
        CheckDlgButton(h,ID_ALERTS,alerts?BST_CHECKED:BST_UNCHECKED);
        CheckDlgButton(h,ID_DAILY,preference(L"DailyUpdate",1)?BST_CHECKED:BST_UNCHECKED);
        if (load(&device)) {
            WCHAR address[270];
            wsprintfW(address,L"https://%s",device.host);
            SetDlgItemTextW(h,ID_HOST,address);
            SetDlgItemTextW(h,ID_KEY,L"");
            if (device.enabled) start();
            else status(L"已暂停",L"点击下方按钮即可恢复同步。");
        } else {
            SecureZeroMemory(&device,sizeof(device));
            SetDlgItemTextW(h,ID_HOST,L"");
        }
        updateChecks();controls();initUI();loadPersonalIcon();
        if(preference(L"DesktopWindow",0))setDesk(TRUE);
        SetTimer(h,DAILY_CHECK,3600000,NULL);
        checkRelease(FALSE,NULL);
        localRefresh(FALSE,FALSE);
        if(!background)PostMessageW(h,DASH_SHOW,0,0);
        else if(!hasIcon)ShowWindow(h,SW_SHOW);
        return TRUE;
    }
    case WM_PAINT: {
        PAINTSTRUCT ps;HDC dc=BeginPaint(h,&ps);
        if(view.page==2 || view.page==3){
            int first=view.page==2?ID_HOST:ID_PEER_HOST;
            for(int i=first;i<=first+1;i++){
                Box b=ui.items[i];
                ExcludeClipRect(dc,px(b.x),px(b.y),px(b.x)+px(b.w),px(b.y)+px(b.h));
            }
        }
        renderTo(dc,0,0,ui.width,ui.height);
        EndPaint(h,&ps);
        return TRUE;
    }
    case WM_ERASEBKGND:return TRUE;
    case WM_PRINTCLIENT:renderTo((HDC)w,0,0,ui.width,ui.height);return TRUE;
    case WM_CTLCOLOREDIT:case WM_CTLCOLORSTATIC:
        if(l && editField(GetDlgCtrlID((HWND)l))){
            SetTextColor((HDC)w,rgb(ui.ink));SetBkColor((HDC)w,rgb(ui.field));
            return (INT_PTR)ui.fieldBrush;
        }
        return FALSE;
    case WM_DPICHANGED:if(ui.ready)fitWindow(HIWORD(w),(RECT*)l);return TRUE;
    case WM_SETTINGCHANGE:case WM_THEMECHANGED:
        if(ui.ready){appearance();if(floating)InvalidateRect(floating,NULL,FALSE);}
        return FALSE;
    case UPDATE_DONE:finishRelease((Release*)l);return TRUE;
    case PEER_RESULT:receivePeers((DWORD)w,(PeerJob*)l);repaint();return TRUE;
    case LIFE_EVENT:syncFinish();return TRUE;
    case LOCAL_RESULT:finishAccessory();repaint();return TRUE;
    case WM_COMMAND: {
        int id=LOWORD(w);
        if(id>=ID_UPTIME && id<=ID_LAST_SYNC){changeSharing(id);return TRUE;}
        switch(id){
        case ID_HOME:case ID_PUBLIC:case ID_CONFIG:changePage(id-ID_HOME);break;
        case ID_PEERS:changePage(3);break;
        case ID_TOOLS:changePage(4);break;
        case ID_FACE_SUZU:case ID_FACE_CAT:case ID_FACE_FOX:case ID_FACE_BUNNY:case ID_FACE_NIGHT:
            if(view.page!=4 || locked)break;
            if(!previewFace(id-ID_FACE_SUZU)){
                MessageBoxW(h,L"无法读取内置图标。",L"EchoDot",MB_ICONWARNING);break;
            }
            layout(4,FALSE);
            SetFocus(GetDlgItem(h,id));
            break;
        case ID_PICK_ICON:case ID_DEFAULT_ICON:case ID_APPLY_ICON:case ID_CANCEL_ICON:
            if(view.page!=4 || !ui.items[id].w || locked)break;
            if(id==ID_PICK_ICON)pickPortrait();
            else if(id==ID_CANCEL_ICON)clearPreview();
            else{
                if(id==ID_DEFAULT_ICON && (!customPortrait || MessageBoxW(h,activeIndex<0?L"恢复小铃并删除本机自选缩略图？":L"恢复小铃图标？",
                    L"恢复默认图标",MB_YESNO|MB_ICONQUESTION|MB_DEFBUTTON2)!=IDYES))break;
                if(!applyPortrait(id==ID_DEFAULT_ICON))
                    MessageBoxW(h,L"原图标已保留，请重试。",L"未能更改图标",MB_ICONWARNING);
            }
            layout(view.page,FALSE);
            if(view.page==4)SetFocus(GetDlgItem(h,previewPortrait?ID_APPLY_ICON:ID_PICK_ICON));
            break;
        case ID_FLOAT:{
            setDesk(!floating);DWORD on=floating!=NULL;
            storeValue(L"DesktopWindow",REG_DWORD,&on,sizeof(on));break;
        }
        case ID_DAILY:{
            DWORD on=IsDlgButtonChecked(h,id)==BST_CHECKED;
            if(storeValue(L"DailyUpdate",REG_DWORD,&on,sizeof(on))){if(on)checkRelease(FALSE,NULL);}
            else CheckDlgButton(h,id,on?BST_UNCHECKED:BST_CHECKED);
            break;
        }
        case ID_ALERTS:changeAlerts();break;
        case ID_CHECK_UPDATE:checkRelease(TRUE,NULL);break;
        case ID_IMPORT_PREF:case ID_EXPORT_PREF:transferPrefs(id==ID_EXPORT_PREF);break;
        case ID_SMART:
            if(!pausing && !exiting && DialogBoxW(instance,MAKEINTRESOURCEW(ID_POLICY_DIALOG),h,policyDialog)==IDOK){
                applySharing();repaint();
            }
            break;
        case ID_ALLOW_PEER:{
            Policy p=policy;p.peers=IsDlgButtonChecked(h,id)==BST_CHECKED;
            if(!pausing && !exiting && (!p.peers || MessageBoxW(h,
                L"随网站心跳发送电量、供电、耳机电量和已开启的暂离状态。持有互联密钥的人可以读取这些数据。请仅连接自己的服务。",
                L"启用私有互联",MB_OKCANCEL|MB_ICONINFORMATION)==IDOK) && savePolicy(&p))applySharing();
            updateChecks();repaint();break;
        }
        case ID_READ_PEER:readPeers();repaint();break;
        case ID_LOCK_PEER:clearPeers();repaint();break;
        case ID_PREV_PEER:if(snapshot.page>0)snapshot.page--;repaint();break;
        case ID_NEXT_PEER:if((snapshot.page+1)*5<snapshot.count)snapshot.page++;repaint();break;
        case ID_CONNECT:changePage(2);break;
        case ID_LIFE:openLife();break;
        case ID_SPACE:openSpace();break;
        case ID_THEME:
            view.theme=(view.theme+1)%3;
            storeValue(L"Theme",REG_DWORD,&view.theme,sizeof(view.theme));appearance();
            if(floating)InvalidateRect(floating,NULL,FALSE);
            break;
        case ID_WEEK:case ID_MONTH:
            view.range=id==ID_WEEK?7:30;
            storeValue(L"LocalRange",REG_DWORD,&view.range,sizeof(view.range));
            chooseDay(view.age);break;
        case ID_PREVIOUS:chooseDay(view.age+1);break;
        case ID_NEXT:chooseDay(view.age-1);break;
        case ID_CHART:break;
        case ID_REREAD:localRefresh(TRUE,TRUE);repaint();break;
        case ID_SHARE:case ID_POWER:case ID_HEADSET:changeSharing(id);break;
        case ID_UNSHARE:
            if(!pausing && !exiting && MessageBoxW(h,L"关闭本机全部可选分享及私有互联读数？\n保留基础在线状态和最近 24 小时的在线记录。",
                L"关闭分享",MB_OKCANCEL|MB_ICONQUESTION)==IDOK){
                Policy p=policy;p.minutes=0;p.peers=FALSE;
                if(!savePolicy(&p))break;
                device.fields=0;device.shareApp=device.sharePower=device.shareHeadset=FALSE;applySharing();
            }
            break;
        case ID_RECORD:changeRecording();break;
        case ID_CLEAR:clearHistory();break;
        case ID_TODAY:PostMessageW(h,DASH_SHOW,0,0);break;
        case ID_SETTINGS: openSettings(); break;
        case ID_PROJECT:
            if ((INT_PTR)ShellExecuteW(h,L"open",project,NULL,NULL,SW_SHOWNORMAL)<=32)
                MessageBoxW(h,project,L"EchoDot · 开发者 shotamiao",MB_ICONINFORMATION);
            break;
        case ID_SYNC: toggle(); break;
        case ID_EXIT: stop(TRUE); break;
        case ID_AUTORUN: {
            BOOL on = IsDlgButtonChecked(h,ID_AUTORUN)==BST_CHECKED;
            if (!setAutorun(on)) {
                CheckDlgButton(h,ID_AUTORUN,on?BST_UNCHECKED:BST_CHECKED);
                MessageBoxW(h,L"无法更改登录启动设置。",L"EchoDot",MB_ICONWARNING);
            }
            break;
        }
        case ID_HIDE: case IDCANCEL: SendMessageW(h,WM_CLOSE,0,0); break;
        default: return FALSE;
        }
        repaint();
        return TRUE;
    }
    case TRAY_EVENT:
        if (l == WM_RBUTTONUP) showMenu();
        if (l == WM_LBUTTONUP) PostMessageW(h,DASH_SHOW,0,0);
        if (l == NIN_BALLOONUSERCLICK){openSettings();changePage(4);}
        return TRUE;
    case RESPONSE: handleResponse((DWORD)w,(BOOL)l); return TRUE;
    case WM_WTSSESSION_CHANGE:
        if (w==WTS_SESSION_LOCK || w==WTS_SESSION_UNLOCK ||
            w==WTS_CONSOLE_DISCONNECT || w==WTS_REMOTE_DISCONNECT ||
            w==WTS_CONSOLE_CONNECT || w==WTS_REMOTE_CONNECT) {
            locked=w==WTS_SESSION_LOCK || w==WTS_CONSOLE_DISCONNECT || w==WTS_REMOTE_DISCONNECT;
            if(floating)ShowWindow(floating,locked?SW_HIDE:SW_SHOWNOACTIVATE);
            if(locked){clearPeers();if(previewPortrait){clearPreview();layout(view.page,FALSE);}repaint();}
            lockState=(w==WTS_SESSION_LOCK || w==WTS_SESSION_UNLOCK)?(w==WTS_SESSION_LOCK):currentLock();
            if (device.enabled && (device.shareApp || (device.fields&SHOW_LOCK)) && !pausing && !exiting) {
                InterlockedIncrement(&privacyVersion);
                sendSignal(TRUE);
            }
        }
        return TRUE;
    case WM_TIMER:
        if(w==FLEET_TIMER){if(fleetJoined)fleetStart(NULL,NULL);return TRUE;}
        if(w==SPACE_TICK){spaceTick();return TRUE;}
        if(w==DAILY_CHECK){checkRelease(FALSE,NULL);return TRUE;}
        if(w==PEER_TIMEOUT){clearPeers();peerNote=L"快照已过期，请重新读取。";repaint();return TRUE;}
        if(w==LIFE_TIMER){lifeTick(FALSE);return TRUE;}
        if(w==LOCAL_TICK){
            BOOL shown=IsWindowVisible(h) && !IsIconic(h);
            int previousLink=view.connected;
            localRefresh(shown,FALSE);
            if(lp && previousLink!=1 && view.connected==1)lifeQueue(1500);
            if(shown && view.page==0)chooseDay(view.age);
            if(shown && view.page==4)repaint();
            if(shown && view.page==1 && policy.until>0 && policy.until<=time(NULL)){policy.until=0;repaint();}
            return TRUE;
        }
        if (w == POWER_CHANGED) {
            KillTimer(h,POWER_CHANGED);
            if (device.enabled && (policy.peers || device.sharePower || (device.fields&(POWER_FIELDS|SHOW_SCREEN))) && !pausing && !exiting) sendSignal(TRUE);
        }
        if (w == AFTER_HIDE) {
            KillTimer(h,AFTER_HIDE);
            if (device.enabled && device.shareApp && !locked && !pausing && !exiting) sendSignal(TRUE);
        }
        if (w == REFRESH && device.enabled && !pausing) sendSignal(TRUE);
        if (w == EXIT_LIMIT) DestroyWindow(h);
        return TRUE;
    case WM_SHOWWINDOW:
        if(!w)clearPeers();
        if(!w && previewPortrait){clearPreview();layout(view.page,FALSE);}
        if(ui.ready && !exiting){
            localRefresh((BOOL)w,(BOOL)w);
            if(w)repaint();else releaseBuffer();
        }
        if (!w && device.enabled && device.shareApp && !pausing && !exiting)
            SetTimer(h,AFTER_HIDE,5500,NULL);
        return FALSE;
    case WM_TIMECHANGE:lifeTick(FALSE);return FALSE;
    case WM_POWERBROADCAST:
        if(w==PBT_APMSUSPEND){
            clearPeers();repaint();view.asleep=TRUE;
            KillTimer(h,LOCAL_TICK);
            if(view.record)observeLocal(-1,TRUE);
        }
        if(w==PBT_APMRESUMEAUTOMATIC || w==PBT_APMRESUMESUSPEND){
            view.asleep=FALSE;
            lifeTick(FALSE);
            localRefresh(IsWindowVisible(h),TRUE);repaint();
        }
        if (w==PBT_POWERSETTINGCHANGE && l) {
            POWERBROADCAST_SETTING *event=(POWERBROADCAST_SETTING*)l;
            if(!memcmp(&event->PowerSetting,&displayGuid,sizeof(displayGuid)) && event->DataLength==sizeof(DWORD)) {
                DWORD state;
                memcpy(&state,event->Data,sizeof(state));
                int previous=displayState;
                displayState=state<=2?(int)state:-1;
                if(device.enabled && previous!=displayState && !pausing && !exiting &&
                   (device.shareApp || (device.fields&SHOW_SCREEN))) {
                    InterlockedIncrement(&privacyVersion);
                    sendSignal(TRUE);
                }
                return TRUE;
            }
        }
        if (w == PBT_APMRESUMEAUTOMATIC && device.enabled && !pausing) sendSignal(TRUE);
        if (w==PBT_APMPOWERSTATUSCHANGE && device.enabled && (policy.peers || device.sharePower || (device.fields&POWER_FIELDS)) && !pausing)
            SetTimer(h,POWER_CHANGED,2500,NULL);
        return FALSE;
    case WM_SYSCOMMAND:
        if ((w & 0xfff0) == SC_MINIMIZE && hasIcon) { ShowWindow(h,SW_HIDE); return TRUE; }
        return FALSE;
    case WM_CLOSE:
        if(returnToday&&!exiting){
            returnToday=FALSE;PostMessageW(h,DASH_SHOW,0,0);
        }else if (hasIcon) ShowWindow(h,SW_HIDE);
        else stop(TRUE);
        return TRUE;
    case WM_DESTROY:
        if(floating){DestroyWindow(floating);floating=NULL;}
        if(displayListener)UnregisterPowerSettingNotification(displayListener);
        if (sessionEvents) WTSUnRegisterSessionNotification(h);
        Shell_NotifyIconW(NIM_DELETE,&tray);
        releaseLocal();releaseUI();
        PostQuitMessage(0);
        return TRUE;
    }
    return FALSE;
}

int WINAPI wWinMain(HINSTANCE inst,HINSTANCE prev,LPWSTR args,int show) {
    (void)prev; (void)show;
    instance = inst;
    background = !lstrcmpiW(args,L"/background");
#ifdef ECHODOT_PREVIEW
    HANDLE mutex = CreateMutexW(NULL,FALSE,L"Local\\EchoDotPersonalPresence_preview");
#else
    HANDLE mutex = CreateMutexW(NULL,FALSE,L"Local\\EchoDotPersonalPresence_v1");
#endif
    if (mutex && GetLastError() == ERROR_ALREADY_EXISTS) {
        HWND other = FindWindowW(L"#32770",title);
        if (other && !background) { DWORD pid=0;GetWindowThreadProcessId(other,&pid);AllowSetForegroundWindow(pid);PostMessageW(other,DASH_SHOW,0,0); }
        CloseHandle(mutex);
        return 0;
    }
    HRESULT com=CoInitializeEx(NULL,COINIT_APARTMENTTHREADED);
    GdiplusStartupInput input={0};input.GdiplusVersion=1;
    ULONG_PTR gdip=0;
    if(GdiplusStartup(&gdip,&input,NULL)!=Ok)return 1;
    taskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");
    INITCOMMONCONTROLSEX init = {sizeof(init),ICC_STANDARD_CLASSES};
    InitCommonControlsEx(&init);
    HWND h = CreateDialogW(inst,MAKEINTRESOURCEW(ID_DIALOG),NULL,dialog);
    if (!h) return 1;
    MSG msg;
    while (GetMessageW(&msg,NULL,0,0)>0) {
        if (!IsDialogMessageW(h,&msg)) { TranslateMessage(&msg); DispatchMessageW(&msg); }
    }
    GdiplusShutdown(gdip);
    if(SUCCEEDED(com))CoUninitialize();
    if (mutex) CloseHandle(mutex);
    if(restartPath[0] && (INT_PTR)ShellExecuteW(NULL,L"open",restartPath,NULL,NULL,SW_SHOWNORMAL)<=32)
        MessageBoxW(NULL,L"请从原目录手动打开新版 EchoDot。",title,MB_ICONINFORMATION);
    return 0;
}
#endif
