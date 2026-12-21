#include "device.h"
#include "foreground.h"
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
static const WCHAR title[] = L"EchoDot v0.3  ·  电脑在线状态";
static const WCHAR project[] = L"https://github.com/shotamiao/EchoDot";
static HWND window;
static NOTIFYICONDATAW tray;
static UINT taskbarCreated;
static HFONT headline;
static Device device;
static BOOL busy, pausing, exiting, hasIcon, background;
static BOOL locked, sessionEvents, pending;
static HINSTANCE instance;

typedef struct { Device copy; BOOL online; Reading reading; } Request;
static Request request;

static void status(const WCHAR *state, const WCHAR *info) {
    SetDlgItemTextW(window, ID_STATUS, state);
    SetDlgItemTextW(window, ID_INFO, info);
    wsprintfW(tray.szTip,L"EchoDot · %s\n%s",state,info);
    if (hasIcon) Shell_NotifyIconW(NIM_MODIFY,&tray);
}

static void controls(void) {
    BOOL editable = !device.enabled && !pausing;
    EnableWindow(GetDlgItem(window,ID_HOST),editable);
    EnableWindow(GetDlgItem(window,ID_KEY),editable);
    EnableWindow(GetDlgItem(window,ID_SHARE),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_POWER),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_HEADSET),!pausing && !exiting);
    EnableWindow(GetDlgItem(window,ID_SYNC),!pausing && !exiting);
    SetDlgItemTextW(window,ID_SYNC,pausing ? L"正在暂停…" :
        device.enabled ? L"暂停同步" : L"保存并开始同步");
}

static DWORD WINAPI sendThread(void *param) {
    Request *r = param;
    WCHAR label[49]={0};
    if (r->online && r->copy.shareApp) foregroundApp(label);
    r->reading=sampleReading(r->online && r->copy.sharePower,r->online && r->copy.shareHeadset);
    DWORD code = postReading(&r->copy,r->online,label,&r->reading);
    if (label[0] && code==400) code=postReading(&r->copy,TRUE,NULL,&r->reading);
    if (r->online && code==400 && (r->copy.sharePower || r->copy.shareHeadset)) {
        r->reading=sampleReading(FALSE,FALSE);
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
    busy = TRUE;
    request.copy = device;
    if (locked) request.copy.shareApp=FALSE;
    request.online = online;
    HANDLE thread = CreateThread(NULL,0,sendThread,&request,0,NULL);
    if (thread) CloseHandle(thread);
    else {
        SecureZeroMemory(&request.copy,sizeof(Device));
        PostMessageW(window,RESPONSE,0,online);
    }
}

static void start(void) {
    controls();
    status(L"正在连接",L"等待网站确认…");
    SetTimer(window,REFRESH,60000,NULL);
    sendSignal(TRUE);
}

static void stop(BOOL quit) {
    if (exiting) return;
    exiting = quit;
    KillTimer(window,REFRESH);
    KillTimer(window,AFTER_HIDE);
    KillTimer(window,POWER_CHANGED);
    SetDlgItemTextW(window,ID_READING,L"");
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
    if (!validKey(key)) {
        MessageBoxW(window,L"请粘贴分配给这台电脑的 24 位密钥。",L"检查电脑密钥",MB_ICONINFORMATION);
        SetFocus(GetDlgItem(window,ID_KEY));
        return;
    }
    lstrcpyW(temp.key,key);
    temp.enabled = TRUE;
    temp.shareApp = IsDlgButtonChecked(window,ID_SHARE)==BST_CHECKED;
    temp.sharePower = IsDlgButtonChecked(window,ID_POWER)==BST_CHECKED;
    temp.shareHeadset = IsDlgButtonChecked(window,ID_HEADSET)==BST_CHECKED;
    if (!save(&temp)) {
        MessageBoxW(window,L"保存失败，请确认可以写入当前用户配置。",L"EchoDot",MB_ICONWARNING);
        return;
    }
    device = temp;
    SecureZeroMemory(&temp,sizeof(temp));
    SecureZeroMemory(key,sizeof(key));
    start();
}

static void showReading(const Reading *r) {
    WCHAR text[96]={0}, value[24]={0};
    if (device.sharePower && r->power[0]) {
        if (!wcscmp(r->power,L"ac")) wcscpy(text,L"外接电源");
        else {
            const WCHAR *state=wcschr(r->power,L';');
            swprintf(text,96,L"电脑 %d%%%ls",_wtoi(r->power),
                !wcscmp(state,L";charging") ? L" 充电中" : !wcscmp(state,L";full") ? L" 已充满" :
                !wcscmp(state,L";plugged") ? L" 已接电源" : L"");
        }
    }
    if (device.shareHeadset && r->headset>=HEADSET_UNKNOWN) {
        if (text[0]) wcscat(text,L"   ·   ");
        if (r->headset==HEADSET_UNKNOWN) wcscat(text,L"耳机已连接");
        else { swprintf(value,24,L"耳机 %d%%",r->headset); wcscat(text,value); }
    }
    SetDlgItemTextW(window,ID_READING,text);
}

static void handleResponse(DWORD code, BOOL online) {
    busy = FALSE;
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
    if (code!=204) SetDlgItemTextW(window,ID_READING,L"");
    if (code == 204) {
        showReading(&request.reading);
        SYSTEMTIME t;
        GetLocalTime(&t);
        wsprintfW(line,L"上次同步  %02u:%02u:%02u  ·  %s",t.wHour,t.wMinute,t.wSecond,
            device.shareApp && !locked ? L"应用分享已开启" :
            device.sharePower || device.shareHeadset ? L"设备状态已同步" : L"仅分享在线状态");
        status(L"电脑在线",line);
    } else if (code == 401) status(L"密钥有误",L"请暂停后检查本机密钥。");
    else if (code == 0) status(L"暂未连通",L"请检查网络和地址，一分钟后重试。");
    else {
        wsprintfW(line,L"服务返回 %lu，请检查服务配置。",code);
        status(L"同步失败",line);
    }
}

static void showMenu(void) {
    HMENU menu = CreatePopupMenu();
    AppendMenuW(menu,MF_STRING,ID_SETTINGS,L"打开 EchoDot");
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

static INT_PTR CALLBACK dialog(HWND h,UINT msg,WPARAM w,LPARAM l) {
    if (msg == taskbarCreated && msg) {
        hasIcon = Shell_NotifyIconW(NIM_ADD,&tray);
        if (!hasIcon) openSettings();
        return TRUE;
    }
    switch (msg) {
    case WM_INITDIALOG: {
        window = h;
        sessionEvents=WTSRegisterSessionNotification(h,NOTIFY_FOR_THIS_SESSION);
        HICON icon = LoadIconW(instance,MAKEINTRESOURCEW(ID_ICON));
        SendMessageW(h, WM_SETICON,ICON_SMALL,(LPARAM)icon);
        SendMessageW(h, WM_SETICON,ICON_BIG,(LPARAM)icon);
        LOGFONTW font = {0};
        GetObjectW((HFONT)SendDlgItemMessageW(h,ID_STATUS,WM_GETFONT,0,0),sizeof(font),&font);
        font.lfHeight = font.lfHeight*13/10;
        font.lfWeight = FW_BOLD;
        headline = CreateFontIndirectW(&font);
        SendDlgItemMessageW(h,ID_STATUS,WM_SETFONT,(WPARAM)headline,TRUE);
        SendDlgItemMessageW(h,ID_HOST,EM_SETCUEBANNER,TRUE,(LPARAM)L"https://status.example.com");
        SendDlgItemMessageW(h,ID_KEY,EM_SETCUEBANNER,TRUE,(LPARAM)L"粘贴电脑密钥");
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
        if (!RegGetValueW(HKEY_CURRENT_USER,RUN,APP_CONFIG,RRF_RT_REG_SZ,NULL,NULL,NULL))
            CheckDlgButton(h,ID_AUTORUN,BST_CHECKED);
        if (load(&device)) {
            WCHAR address[270];
            wsprintfW(address,L"https://%s",device.host);
            SetDlgItemTextW(h,ID_HOST,address);
            SetDlgItemTextW(h,ID_KEY,device.key);
            CheckDlgButton(h,ID_SHARE,device.shareApp ? BST_CHECKED : BST_UNCHECKED);
            CheckDlgButton(h,ID_POWER,device.sharePower ? BST_CHECKED : BST_UNCHECKED);
            CheckDlgButton(h,ID_HEADSET,device.shareHeadset ? BST_CHECKED : BST_UNCHECKED);
            if (device.enabled) start();
            else status(L"已暂停",L"点击下方按钮即可恢复同步。");
        } else {
            SecureZeroMemory(&device,sizeof(device));
            // Keep the example in the hint only, never in the saved configuration.
            SetDlgItemTextW(h,ID_HOST,L"");
            background = FALSE;
        }
        if (!background || !hasIcon) ShowWindow(h,SW_SHOW);
        return TRUE;
    }
    case WM_COMMAND:
        switch (LOWORD(w)) {
        case ID_SETTINGS: openSettings(); break;
        case ID_PROJECT:
            if ((INT_PTR)ShellExecuteW(h,L"open",project,NULL,NULL,SW_SHOWNORMAL)<=32)
                MessageBoxW(h,project,L"EchoDot · 开发者 shotamiao",MB_ICONINFORMATION);
            break;
        case ID_SYNC: toggle(); break;
        case ID_EXIT: stop(TRUE); break;
        case ID_POWER: case ID_HEADSET: {
            if (pausing || exiting) break;
            BOOL *option=LOWORD(w)==ID_POWER ? &device.sharePower : &device.shareHeadset;
            *option=IsDlgButtonChecked(h,LOWORD(w))==BST_CHECKED;
            if (device.host[0] && !save(&device)) {
                *option=FALSE;
                CheckDlgButton(h,LOWORD(w),BST_UNCHECKED);
                MessageBoxW(h,L"无法保存设置，本次运行已关闭该项分享。",L"EchoDot",MB_ICONWARNING);
            }
            SetDlgItemTextW(h,ID_READING,L"");
            if (device.enabled) sendSignal(TRUE);
            break;
        }
        case ID_SHARE: {
            if (pausing || exiting) break;
            BOOL on=IsDlgButtonChecked(h,ID_SHARE)==BST_CHECKED;
            if (on && !device.shareApp) {
                if (MessageBoxW(h,L"访客将看到当前应用的名称，例如“微信”或“Google Chrome”。\n不上传标题、网址、文件名或聊天内容。可随时取消勾选。",L"公开应用名",MB_OKCANCEL|MB_ICONINFORMATION)!=IDOK) {
                    CheckDlgButton(h,ID_SHARE,BST_UNCHECKED);
                    break;
                }
            }
            device.shareApp=on;
            if (device.host[0] && !save(&device)) {
                device.shareApp=FALSE;
                CheckDlgButton(h,ID_SHARE,BST_UNCHECKED);
                MessageBoxW(h,L"分享设置未能保存，本次运行已停止分享应用名。请检查用户权限。",L"EchoDot",MB_ICONWARNING);
            }
            if (device.enabled) sendSignal(TRUE);
            break;
        }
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
        return TRUE;
    case TRAY_EVENT:
        if (l == WM_RBUTTONUP) showMenu();
        if (l == WM_LBUTTONUP) openSettings();
        return TRUE;
    case RESPONSE: handleResponse((DWORD)w,(BOOL)l); return TRUE;
    case WM_WTSSESSION_CHANGE:
        if (w==WTS_SESSION_LOCK || w==WTS_SESSION_UNLOCK ||
            w==WTS_CONSOLE_DISCONNECT || w==WTS_REMOTE_DISCONNECT ||
            w==WTS_CONSOLE_CONNECT || w==WTS_REMOTE_CONNECT) {
            locked=w==WTS_SESSION_LOCK || w==WTS_CONSOLE_DISCONNECT || w==WTS_REMOTE_DISCONNECT;
            if (device.enabled && device.shareApp && !pausing && !exiting) sendSignal(TRUE);
        }
        return TRUE;
    case WM_TIMER:
        if (w == POWER_CHANGED) {
            KillTimer(h,POWER_CHANGED);
            if (device.enabled && device.sharePower && !pausing && !exiting) sendSignal(TRUE);
        }
        if (w == AFTER_HIDE) {
            KillTimer(h,AFTER_HIDE);
            if (device.enabled && device.shareApp && !locked && !pausing && !exiting) sendSignal(TRUE);
        }
        if (w == REFRESH && device.enabled && !pausing) sendSignal(TRUE);
        if (w == EXIT_LIMIT) DestroyWindow(h);
        return TRUE;
    case WM_SHOWWINDOW:
        if (!w && device.enabled && device.shareApp && !pausing && !exiting)
            SetTimer(h,AFTER_HIDE,5500,NULL);
        return FALSE;
    case WM_POWERBROADCAST:
        if (w == PBT_APMRESUMEAUTOMATIC && device.enabled && !pausing) sendSignal(TRUE);
        if (w==PBT_APMPOWERSTATUSCHANGE && device.enabled && device.sharePower && !pausing)
            SetTimer(h,POWER_CHANGED,2500,NULL);
        return FALSE;
    case WM_SYSCOMMAND:
        if ((w & 0xfff0) == SC_MINIMIZE && hasIcon) { ShowWindow(h,SW_HIDE); return TRUE; }
        return FALSE;
    case WM_CLOSE:
        if (hasIcon) ShowWindow(h,SW_HIDE);
        else stop(TRUE);
        return TRUE;
    case WM_DESTROY:
        if (sessionEvents) WTSUnRegisterSessionNotification(h);
        Shell_NotifyIconW(NIM_DELETE,&tray);
        if (headline) DeleteObject(headline);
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
        if (other && !background) { window=other; openSettings(); }
        CloseHandle(mutex);
        return 0;
    }
    taskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");
    INITCOMMONCONTROLSEX init = {sizeof(init),ICC_STANDARD_CLASSES};
    InitCommonControlsEx(&init);
    HWND h = CreateDialogW(inst,MAKEINTRESOURCEW(ID_DIALOG),NULL,dialog);
    if (!h) return 1;
    MSG msg;
    while (GetMessageW(&msg,NULL,0,0)>0) {
        if (!IsDialogMessageW(h,&msg)) { TranslateMessage(&msg); DispatchMessageW(&msg); }
    }
    if (mutex) CloseHandle(mutex);
    return 0;
}
