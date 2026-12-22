#pragma once
#include <windows.h>
#include <winver.h>
#include <wchar.h>

// Static product names only. Never request caption text, document names,
// command lines, browser data, screenshots or lists of other windows.
static const struct { const WCHAR *exe, *name; } aliases[] = {
    {L"chrome.exe",L"Google Chrome"}, {L"msedge.exe",L"Microsoft Edge"},
    {L"firefox.exe",L"Firefox"}, {L"brave.exe",L"Brave"},
    {L"opera.exe",L"Opera"}, {L"vivaldi.exe",L"Vivaldi"},
    {L"360se.exe",L"360 安全浏览器"}, {L"QQBrowser.exe",L"QQ 浏览器"},
    {L"Code.exe",L"Visual Studio Code"}, {L"Code - Insiders.exe",L"VS Code Insiders"},
    {L"devenv.exe",L"Visual Studio"}, {L"idea64.exe",L"IntelliJ IDEA"},
    {L"pycharm64.exe",L"PyCharm"}, {L"studio64.exe",L"Android Studio"},
    {L"Cursor.exe",L"Cursor"}, {L"Codex.exe",L"Codex"}, {L"ChatGPT.exe",L"ChatGPT"},
    {L"Weixin.exe",L"微信"}, {L"WeChat.exe",L"微信"}, {L"WeChatAppEx.exe",L"微信"},
    {L"QQ.exe",L"QQ"}, {L"TIM.exe",L"TIM"}, {L"DingTalk.exe",L"钉钉"},
    {L"Feishu.exe",L"飞书"}, {L"Telegram.exe",L"Telegram"}, {L"Discord.exe",L"Discord"},
    {L"cloudmusic.exe",L"网易云音乐"}, {L"QQMusic.exe",L"QQ 音乐"},
    {L"Spotify.exe",L"Spotify"}, {L"PotPlayerMini64.exe",L"PotPlayer"},
    {L"vlc.exe",L"VLC"}, {L"bilibili.exe",L"哔哩哔哩"},
    {L"steam.exe",L"Steam"}, {L"steamwebhelper.exe",L"Steam"},
    {L"YuanShen.exe",L"原神"}, {L"GenshinImpact.exe",L"原神"},
    {L"StarRail.exe",L"崩坏 星穹铁道"}, {L"ZenlessZoneZero.exe",L"绝区零"},
    {L"League of Legends.exe",L"英雄联盟"}, {L"LeagueClientUx.exe",L"英雄联盟"},
    {L"Unity.exe",L"Unity"}, {L"blender.exe",L"Blender"},
    {L"Photoshop.exe",L"Adobe Photoshop"}, {L"obs64.exe",L"OBS Studio"},
    {L"Notepad.exe",L"记事本"}, {L"notepad++.exe",L"Notepad++"},
    {L"explorer.exe",L"文件资源管理器"}, {L"mspaint.exe",L"画图"},
    {L"WindowsTerminal.exe",L"Windows 终端"}, {L"cmd.exe",L"命令提示符"},
    {L"powershell.exe",L"Windows PowerShell"}, {L"pwsh.exe",L"PowerShell"},
    {L"winword.exe",L"Microsoft Word"}, {L"excel.exe",L"Microsoft Excel"},
    {L"powerpnt.exe",L"Microsoft PowerPoint"}, {L"wps.exe",L"WPS Office"},
    {L"SystemSettings.exe",L"Windows 设置"}, {L"EchoDot.exe",L"EchoDot"},
    // Never guess an application from a generic host, a desktop or a lock screen.
    {L"LockApp.exe",L""}, {L"LogonUI.exe",L""}, {L"CredentialUIBroker.exe",L""},
    {L"ShellExperienceHost.exe",L""}, {L"SearchHost.exe",L""},
    {L"StartMenuExperienceHost.exe",L""}, {L"ApplicationFrameHost.exe",L""},
    {L"TextInputHost.exe",L""}, {L"msedgewebview2.exe",L""}, {L"rundll32.exe",L""}
};

static BOOL validProduct(const WCHAR *s) {
    size_t len = wcslen(s);
    if (len < 1 || len > 48 || s[len-1] == L' ' || wcsstr(s,L" - ") ||
        wcsstr(s,L"www.") || wcsstr(s,L".exe") || wcsstr(s,L".com")) return FALSE;
    for (size_t i=0;i<len;i++) {
        WORD kind;
        if (!GetStringTypeW(CT_CTYPE1,s+i,1,&kind)) return FALSE;
        if ((kind & (C1_ALPHA|C1_DIGIT)) || (i>0 && wcschr(L" ._+#&()（）!·™®-",s[i]))) continue;
        return FALSE;
    }
    return TRUE;
}

static void productName(const WCHAR *path, WCHAR out[49]) {
    out[0]=0;
    const WCHAR *exe=wcsrchr(path,L'\\');
    exe=exe ? exe+1 : path;
    for (size_t i=0;i<sizeof(aliases)/sizeof(aliases[0]);i++) {
        if (!_wcsicmp(exe,aliases[i].exe)) {
            lstrcpynW(out,aliases[i].name,49);
            return;
        }
    }
    // Never pass a raw executable filename or path to the network layer.
    if (path[0]==L'\\' || path[1]!=L':') return;
    DWORD ignored=0;
    DWORD length=GetFileVersionInfoSizeW(path,&ignored);
    if (!length || length>262144) return;
    void *buf=HeapAlloc(GetProcessHeap(),0,length);
    if (!buf) return;
    struct Translation {WORD language,codePage;} *lang=NULL;
    UINT bytes=0;
    if (GetFileVersionInfoW(path,0,length,buf) &&
        VerQueryValueW(buf,L"\\VarFileInfo\\Translation",(void**)&lang,&bytes)) {
        for (UINT i=0; i<bytes/sizeof(*lang); i++) {
            WCHAR field[72], *name=NULL;
            UINT chars=0;
            wsprintfW(field,L"\\StringFileInfo\\%04x%04x\\ProductName",lang[i].language,lang[i].codePage);
            if (VerQueryValueW(buf,field,(void**)&name,&chars) && chars>=2 && chars<=49 &&
                name[chars-1]==0 && validProduct(name)) {
                lstrcpynW(out,name,49);
                break;
            }
        }
    }
    HeapFree(GetProcessHeap(),0,buf);
}

static BOOL normalDesktop(void) {
    HDESK desktop=OpenInputDesktop(0,FALSE,DESKTOP_READOBJECTS);
    if (!desktop) return FALSE;
    WCHAR name[64]={0};
    DWORD bytes=0;
    BOOL regular=GetUserObjectInformationW(desktop,UOI_NAME,name,sizeof(name),&bytes) &&
        !_wcsicmp(name,L"Default");
    CloseDesktop(desktop);
    return regular;
}

static void foregroundApp(WCHAR out[49], WCHAR id[261]) {
    out[0]=0;
    if (!normalDesktop()) return;
    HWND focus=GetForegroundWindow();
    if (!focus || focus==GetShellWindow() || !IsWindowVisible(focus)) return;
    WCHAR cls[64]={0};
    if (!GetClassNameW(focus,cls,64) || !lstrcmpW(cls,L"Progman") || !lstrcmpW(cls,L"WorkerW") ||
        !lstrcmpW(cls,L"Shell_TrayWnd") || !lstrcmpW(cls,L"Shell_SecondaryTrayWnd")) return;
    DWORD pid=0;
    if (!GetWindowThreadProcessId(focus,&pid) || !pid) return;
    HANDLE handle=OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION,FALSE,pid);
    if (!handle) return;
    WCHAR path[1024]={0};
    DWORD count=1024;
    if (QueryFullProcessImageNameW(handle,0,path,&count) && count>2) {
        const WCHAR *base=wcsrchr(path,L'\\');
        if(base)lstrcpynW(id,base+1,261);
        productName(path,out);
    }
    CloseHandle(handle);
    SecureZeroMemory(path,sizeof(path));
    if (GetForegroundWindow()!=focus || !normalDesktop()) out[0]=0;
}
