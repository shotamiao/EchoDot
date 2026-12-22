#pragma once
#include <commdlg.h>

static void openSettings(void);
static void resizeDesk(HWND h){
    int dpi=GetDpiForWindow(h);
    int w=MulDiv(298,dpi,96),height=MulDiv(88,dpi,96),r=MulDiv(40,dpi,96);
    SetWindowPos(h,HWND_TOPMOST,0,0,w,height,SWP_NOMOVE|SWP_NOACTIVATE);
    SetWindowRgn(h,CreateRoundRectRgn(0,0,w+1,height+1,r,r),TRUE);
}
static LRESULT CALLBACK deskProc(HWND h,UINT m,WPARAM w,LPARAM l){
    switch(m){
        case WM_ERASEBKGND:return TRUE;
        case WM_PAINT:{
            PAINTSTRUCT ps;HDC dc=BeginPaint(h,&ps);
            float scale=GetDpiForWindow(h)/96.f;
            GdipCreateFromHDC(dc,&ui.g);
            GdipSetPageUnit(ui.g,UnitPixel);
            GdipSetSmoothingMode(ui.g,SmoothingModeAntiAlias);
            GdipSetTextRenderingHint(ui.g,TextRenderingHintAntiAliasGridFit);
            GdipScaleWorldTransform(ui.g,scale,scale,MatrixOrderPrepend);
            GdipGraphicsClear(ui.g,tone(0xfff3fbff,0xff14283a));
            compactStatus(0,0,view.connected,view.reading.power,view.record?view.book.seconds[0]:-1);
            GdipDeleteGraphics(ui.g);ui.g=NULL;EndPaint(h,&ps);return 0;
        }
        case WM_DPICHANGED:resizeDesk(h);return 0;
        case WM_LBUTTONDBLCLK:case WM_NCLBUTTONDBLCLK:openSettings();return 0;
        case WM_LBUTTONDOWN:
            ReleaseCapture();SendMessageW(h,WM_NCLBUTTONDOWN,HTCAPTION,l);return 0;
        case WM_EXITSIZEMOVE:{
            RECT r;GetWindowRect(h,&r);
            POINT p={r.left,r.top};storeValue(L"DeskPosition",REG_BINARY,&p,sizeof(p));return 0;
        }
        case WM_CLOSE:case WM_RBUTTONUP:
            PostMessageW(window,WM_COMMAND,ID_FLOAT,0);return 0;
    }
    return DefWindowProcW(h,m,w,l);
}
static void setDesk(BOOL enabled){
    if(enabled && !floating){
        WNDCLASSW wc={0};wc.style=CS_DBLCLKS;wc.lpfnWndProc=deskProc;wc.hInstance=instance;
        wc.lpszClassName=L"EchoDotDesktop6";wc.hCursor=LoadCursorW(NULL,IDC_SIZEALL);RegisterClassW(&wc);
        POINT p={0};DWORD n=sizeof(p);RECT work;SystemParametersInfoW(SPI_GETWORKAREA,0,&work,0);
        if(RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"DeskPosition",RRF_RT_REG_BINARY,NULL,&p,&n) || !MonitorFromPoint(p,MONITOR_DEFAULTTONULL)){
            p.x=work.right-px(322);p.y=work.top+px(28);
        }
        MONITORINFO mi={0};mi.cbSize=sizeof(mi);
        GetMonitorInfoW(MonitorFromPoint(p,MONITOR_DEFAULTTOPRIMARY),&mi);
        floating=CreateWindowExW(WS_EX_TOOLWINDOW|WS_EX_TOPMOST|WS_EX_NOACTIVATE,wc.lpszClassName,L"EchoDot · 桌面速览",
            WS_POPUP,p.x,p.y,298,88,NULL,NULL,instance,NULL);
        if(floating){
            resizeDesk(floating);
            RECT r;GetWindowRect(floating,&r);
            SetWindowPos(floating,HWND_TOPMOST,max(mi.rcWork.left,min(p.x,mi.rcWork.right-r.right+r.left)),
                max(mi.rcWork.top,min(p.y,mi.rcWork.bottom-r.bottom+r.top)),0,0,SWP_NOSIZE|SWP_NOACTIVATE);
            if(!locked)ShowWindow(floating,SW_SHOWNOACTIVATE);
        }
    }else if(!enabled && floating){DestroyWindow(floating);floating=NULL;}
    CheckDlgButton(window,ID_FLOAT,floating?BST_CHECKED:BST_UNCHECKED);
    localRefresh(IsWindowVisible(window),FALSE);repaint();
}
static void transferPrefs(BOOL saveFile){
    if(!saveFile && (device.enabled || pausing || busy)){
        MessageBoxW(window,L"请先暂停网站同步，再导入通用配置。",title,MB_ICONINFORMATION);return;
    }
    if(saveFile && MessageBoxW(window,L"配置包含应用规则与名称。请仅保存到可信位置。",L"导出通用配置",MB_OKCANCEL)!=IDOK)return;
    WCHAR file[MAX_PATH]=L"EchoDot-settings.txt";
    OPENFILENAMEW dialog={0};dialog.lStructSize=sizeof(dialog);dialog.hwndOwner=window;
    dialog.lpstrFile=file;dialog.nMaxFile=MAX_PATH;dialog.lpstrDefExt=L"txt";
    dialog.lpstrFilter=L"EchoDot 配置 (*.txt)\0*.txt\0\0";
    dialog.Flags=OFN_NOCHANGEDIR|OFN_PATHMUSTEXIST|OFN_HIDEREADONLY|OFN_DONTADDTORECENT|
        (saveFile?OFN_OVERWRITEPROMPT:OFN_FILEMUSTEXIST);
    if(!(saveFile?GetSaveFileNameW(&dialog):GetOpenFileNameW(&dialog)))return;
    Portable p={0};WCHAR raw[2200];char buf[8193];DWORD n=0;BOOL ok=FALSE;
    if(saveFile){
        p.theme=view.theme;p.range=view.range;p.mode=policy.mode;wcscpy(p.rules,policy.rules);
        encodeSettings(&p,raw);
        int len=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,raw,-1,buf,sizeof(buf),NULL,NULL)-1;
        if(len<1 || !decodeSettings(raw,&p))goto fail;
        HANDLE h=CreateFileW(file,GENERIC_WRITE,0,NULL,CREATE_ALWAYS,FILE_ATTRIBUTE_NORMAL,NULL);
        if(h==INVALID_HANDLE_VALUE)goto fail;
        ok=WriteFile(h,buf,len,&n,NULL) && n==(DWORD)len;CloseHandle(h);
        if(!ok)goto fail;
    }else{
        HANDLE h=CreateFileW(file,GENERIC_READ,FILE_SHARE_READ,NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL);
        if(h==INVALID_HANDLE_VALUE)goto fail;
        ok=ReadFile(h,buf,sizeof(buf),&n,NULL);CloseHandle(h);
        if(!ok || n>=sizeof(buf) || memchr(buf,0,n))goto fail;
        int count=MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,buf,n,raw,2199);
        raw[count]=0;if(!count || !decodeSettings(raw,&p))goto fail;
        const WCHAR *modes[]={L"应用原名",L"智能分类",L"仅白名单",L"始终隐身"};
        const WCHAR *themes[]={L"自动",L"浅色",L"深色"};
        WCHAR text[2300];
        swprintf(text,2300,L"%ls主题  ·  %d 天  ·  %ls\n导入后会关闭应用分享，保留本机密钥、暂离设置与历史。\n\n%ls",
            themes[p.theme],p.range,modes[p.mode],*p.rules?p.rules:L"无应用规则");
        if(MessageBoxW(window,text,L"确认覆盖通用配置？",MB_OKCANCEL|MB_ICONQUESTION)!=IDOK)return;
        if(device.enabled || pausing || busy)return;
        Policy next=policy;next.mode=p.mode;SecureZeroMemory(next.rules,sizeof(next.rules));wcscpy(next.rules,p.rules);
        Device copy=device;copy.shareApp=FALSE;
        if(device.host[0] && !save(&copy))goto fail;
        device.shareApp=FALSE;updateChecks();
        if(!savePolicy(&next) || !storeValue(L"Theme",REG_DWORD,&p.theme,sizeof(int)) ||
           !storeValue(L"LocalRange",REG_DWORD,&p.range,sizeof(int)))goto fail;
        view.theme=p.theme;view.range=p.range;view.age=0;appearance();
    }
    MessageBoxW(window,saveFile?L"已导出通用配置。":L"已导入，应用分享已关闭。",title,MB_OK);return;
fail:
    MessageBoxW(window,L"配置格式有误或读写失败，请检查文件与权限。",title,MB_ICONWARNING);
}
