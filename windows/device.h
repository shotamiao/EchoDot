#pragma once
#include <windows.h>
#include <wincrypt.h>
#include <winhttp.h>
#include <wchar.h>
#include <stddef.h>
#include "power.h"

typedef struct {
    WCHAR host[256];
    WCHAR key[25];
    BOOL enabled;
    BOOL shareApp;
    BOOL sharePower;
    BOOL shareHeadset;
    DWORD fields;
} Device;
#ifdef ECHODOT_PREVIEW
#define APP_CONFIG L"EchoDotPresencePreview"
#else
#define APP_CONFIG L"EchoDotPresence"
#endif
static const WCHAR CONFIG[] = L"Software\\" APP_CONFIG;
static const WCHAR RUN[] = L"Software\\Microsoft\\Windows\\CurrentVersion\\Run";

static BOOL letter(WCHAR c) {
    return (c >= L'a' && c <= L'z') || (c >= L'A' && c <= L'Z') || (c >= L'0' && c <= L'9');
}

// A copied example must never become a destination for a bearer token.
static BOOL placeholderHost(const WCHAR *host) {
    static const WCHAR *blocked[] = {L"example.com", L"example.org", L"example.net",
        L"example", L"invalid", L"test", L"localhost"};
    size_t len = wcslen(host);
    for (size_t i=0;i<sizeof(blocked)/sizeof(blocked[0]);i++) {
        size_t n = wcslen(blocked[i]);
        if (len >= n && (len == n || host[len-n-1] == L'.') &&
            !_wcsicmp(host+len-n,blocked[i])) return TRUE;
    }
    return FALSE;
}

static BOOL parseHost(const WCHAR *raw, WCHAR *out) {
    while (*raw == L' ') raw++;
    if (!_wcsnicmp(raw, L"https://", 8)) raw += 8;
    size_t len = wcslen(raw);
    while (len && (raw[len-1] == L' ' || raw[len-1] == L'/')) len--;
    if (!len || len > 245 || raw[0] == L'.' || raw[len-1] == L'.') return FALSE;
    BOOL dot = FALSE;
    for (size_t i=0;i<len;++i) {
        if (raw[i] == L'.') {
            if (i && raw[i-1] == L'.') return FALSE;
            dot = TRUE;
        } else if (!letter(raw[i]) && raw[i] != L'-') return FALSE;
    }
    if (!dot) return FALSE;
    wmemcpy(out, raw, len);
    out[len] = 0;
    return !placeholderHost(out);
}

static BOOL validKey(const WCHAR *key) {
    if (wcslen(key) != 24) return FALSE;
    for (;*key;++key) if (!letter(*key) && *key != L'_' && *key != L'-') return FALSE;
    return TRUE;
}

static BOOL save(const Device *d) {
    DATA_BLOB src = {sizeof(*d), (BYTE*)d}, enc = {0};
    if (!CryptProtectData(&src,L"EchoDot",NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&enc)) return FALSE;
    LONG result = RegSetKeyValueW(HKEY_CURRENT_USER,CONFIG,L"Device",REG_BINARY,enc.pbData,enc.cbData);
    LocalFree(enc.pbData);
    return result == ERROR_SUCCESS;
}

static BOOL load(Device *d) {
    BYTE blob[4096];
    DWORD len = sizeof(blob);
    if (RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"Device",RRF_RT_REG_BINARY,NULL,blob,&len)) return FALSE;
    DATA_BLOB src = {len,blob}, clear = {0};
    if (!CryptUnprotectData(&src,NULL,NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&clear)) return FALSE;
    // Preserve prior configurations. New fields start disabled on upgrade.
    BOOL ok = clear.cbData == sizeof(*d) || clear.cbData == offsetof(Device,shareApp)
        || clear.cbData == offsetof(Device,sharePower) || clear.cbData == offsetof(Device,fields);
    SecureZeroMemory(d,sizeof(*d));
    if (ok) CopyMemory(d,clear.pbData,clear.cbData);
    d->fields &= ALL_FIELDS;
    d->shareApp = d->shareApp == TRUE;
    d->sharePower = d->sharePower == TRUE;
    d->shareHeadset = d->shareHeadset == TRUE;
    SecureZeroMemory(clear.pbData,clear.cbData);
    LocalFree(clear.pbData);
    WCHAR host[256];
    return ok && d->key[24] == 0 && d->host[255] == 0 && validKey(d->key)
        && parseHost(d->host,host) && !wcscmp(host,d->host);
}

static BOOL setAutorun(BOOL on) {
    if (!on) {
        LONG r = RegDeleteKeyValueW(HKEY_CURRENT_USER,RUN,APP_CONFIG);
        return r == ERROR_SUCCESS || r == ERROR_FILE_NOT_FOUND;
    }
    WCHAR path[MAX_PATH], cmd[MAX_PATH+32];
    DWORD n = GetModuleFileNameW(NULL,path,MAX_PATH);
    if (!n || n >= MAX_PATH) return FALSE;
    wsprintfW(cmd,L"\"%s\" /background",path);
    return !RegSetKeyValueW(HKEY_CURRENT_USER,RUN,APP_CONFIG,REG_SZ,cmd,(lstrlenW(cmd)+1)*sizeof(WCHAR));
}

static DWORD postWithAlerts(const Device *d, BOOL online, const WCHAR *app, const Reading *data,const WCHAR *secret,WCHAR *reply) {
    if (placeholderHost(d->host)) return 0;
    char body[192]={0};
    int length = 0;
    if (online && (!data || !data->away) && d->shareApp && app && *app && wcslen(app) <= 48)
        length = WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,app,(int)wcslen(app),body,sizeof(body),NULL,NULL);
    HINTERNET session = WinHttpOpen(L"EchoDot/0.10",WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
        WINHTTP_NO_PROXY_NAME,WINHTTP_NO_PROXY_BYPASS,0);
    if (!session) return 0;
    WinHttpSetTimeouts(session,4500,5000,5000,5000);
    DWORD code = 0, len = sizeof(code);
    HINTERNET connection = WinHttpConnect(session,d->host,INTERNET_DEFAULT_HTTPS_PORT,0);
    HINTERNET req = connection ? WinHttpOpenRequest(connection,L"POST",
        online ? L"/v1/heartbeat" : L"/v1/offline",NULL,WINHTTP_NO_REFERER,
        WINHTTP_DEFAULT_ACCEPT_TYPES,WINHTTP_FLAG_SECURE) : NULL;
    if (req) {
        DWORD policy = WINHTTP_OPTION_REDIRECT_POLICY_NEVER;
        WCHAR header[768],extra[256];
        wsprintfW(header,L"Authorization: Bearer %s\r\n",d->key);
        if (length) lstrcatW(header,L"Content-Type: text/plain; charset=utf-8\r\n");
        if(online && data && data->away)lstrcatW(header,L"X-EchoDot-Away: 1\r\n");
        if(online && data && data->peer){peerHeader(extra,data);lstrcatW(header,extra);}
        if(online && secret && *secret){
            swprintf(extra,256,L"X-EchoDot-Alerts: %ls\r\n",secret);wcscat(header,extra);
            SecureZeroMemory(extra,sizeof(extra));
        }
        detailsHeader(extra,d->fields,online,data);
        lstrcatW(header,extra);
        if (online && data && d->sharePower && wcschr(data->power,L';')) {
            swprintf(extra,256,L"X-EchoDot-Power: %d;unknown\r\n",_wtoi(data->power));
            lstrcatW(header,extra);
        }
        if (online && data && d->shareHeadset && data->headset>=HEADSET_UNKNOWN && data->headset<=100) {
            WCHAR value[12]=L"connected";
            if (data->headset>=0) swprintf(value,12,L"%d",data->headset);
            lstrcatW(header,L"X-EchoDot-Headset: ");
            lstrcatW(header,value);
            lstrcatW(header,L"\r\n");
        }
        if (WinHttpSetOption(req,WINHTTP_OPTION_REDIRECT_POLICY,&policy,sizeof(policy))
            && WinHttpSendRequest(req,header,(DWORD)-1,length ? body : NULL,length,length,0)
            && WinHttpReceiveResponse(req,NULL))
            WinHttpQueryHeaders(req,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,
                WINHTTP_HEADER_NAME_BY_INDEX,&code,&len,WINHTTP_NO_HEADER_INDEX);
        if(code==204 && online && secret && *secret && reply){
            DWORD bytes=8192*sizeof(WCHAR);
            if(!WinHttpQueryHeaders(req,WINHTTP_QUERY_CUSTOM,L"X-EchoDot-Batteries",reply,&bytes,NULL))reply[0]=0;
            reply[8191]=0;
        }
        SecureZeroMemory(header,sizeof(header));
        WinHttpCloseHandle(req);
    }
    if (connection) WinHttpCloseHandle(connection);
    WinHttpCloseHandle(session);
    SecureZeroMemory(body,sizeof(body));
    return code;
}

static DWORD postReading(const Device *d, BOOL online, const WCHAR *app, const Reading *data){
    return postWithAlerts(d,online,app,data,NULL,NULL);
}
static DWORD postLabel(const Device *d, BOOL online, const WCHAR *app) {
    return postReading(d,online,app,NULL);
}
