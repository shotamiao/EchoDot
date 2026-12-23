#pragma once
#define PEER_RESULT (WM_APP+4)
#define PEER_TIMEOUT 6
typedef struct {WCHAR name[65],state[9],summary[124];BOOL android;} PeerRow;
typedef struct {int count,page,seconds;PeerRow rows[32];} Snapshot;
static Snapshot snapshot;
static BOOL peerBusy;
static unsigned peerVersion;
static const WCHAR *peerNote=L"输入互联密钥，按需查看最新状态。";

static BOOL decodePeers(WCHAR *raw,Snapshot *out){
    ZeroMemory(out,sizeof(*out));out->seconds=60;
    if(!wcscmp(raw,L"ED5"))return TRUE;
    if(wcsncmp(raw,L"ED5\n",4))return FALSE;
    WCHAR *line=raw+4;
    while(line){
        if(out->count>=32)return FALSE;
        WCHAR *next=wcschr(line,L'\n');
        if(next)*next++=0;
        WCHAR *f[5]={line};
        for(int i=1;i<5;i++){
            WCHAR *sep=wcschr(f[i-1],L'\t');if(!sep)return FALSE;
            *sep=0;f[i]=sep+1;
        }
        if(!*f[0] || wcslen(f[0])>64 || (wcscmp(f[1],L"windows") && wcscmp(f[1],L"android")) ||
            (wcscmp(f[2],L"未连接") && wcscmp(f[2],L"在线") && wcscmp(f[2],L"暂离")) ||
            !*f[3] || wcslen(f[3])>123 || !*f[4] || wcslen(f[4])>2 || f[4][wcsspn(f[4],L"0123456789")])return FALSE;
        for(int i=0;i<4;i++)for(WCHAR *p=f[i];*p;p++)if(*p<32 || (*p>=0x202a && *p<=0x202e))return FALSE;
        int ttl=_wtoi(f[4]);
        if(ttl>60 || (ttl==0)!=(!wcscmp(f[2],L"未连接")))return FALSE;
        if(ttl && ttl<out->seconds)out->seconds=ttl;
        PeerRow *row=&out->rows[out->count++];
        wcscpy(row->name,f[0]);wcscpy(row->state,f[2]);wcscpy(row->summary,f[3]);
        row->android=!wcscmp(f[1],L"android");
        line=next;
    }
    return TRUE;
}
typedef struct {unsigned version;WCHAR host[256],key[46];Snapshot data;} PeerJob;
static void freePeer(PeerJob *job){SecureZeroMemory(job,sizeof(*job));LocalFree(job);}
static DWORD WINAPI fetchPeers(void *arg){
    PeerJob *job=arg;
    HINTERNET session=WinHttpOpen(L"EchoDot/0.10",WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,NULL,NULL,0);
    if(session)WinHttpSetTimeouts(session,4500,5000,5000,5000);
    HINTERNET conn=session?WinHttpConnect(session,job->host,INTERNET_DEFAULT_HTTPS_PORT,0):NULL;
    HINTERNET req=conn?WinHttpOpenRequest(conn,L"GET",L"/v1/peers",NULL,NULL,NULL,
        WINHTTP_FLAG_SECURE|WINHTTP_FLAG_REFRESH):NULL;
    DWORD code=0,len=sizeof(code),deny=WINHTTP_OPTION_REDIRECT_POLICY_NEVER;
    WCHAR header[96];
    swprintf(header,96,L"Authorization: Bearer %ls\r\n",job->key);
    SecureZeroMemory(job->key,sizeof(job->key));
    if(req && WinHttpSetOption(req,WINHTTP_OPTION_REDIRECT_POLICY,&deny,sizeof(deny)) &&
        WinHttpSendRequest(req,header,(DWORD)-1,NULL,0,0,0) && WinHttpReceiveResponse(req,NULL))
        WinHttpQueryHeaders(req,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,NULL,&code,&len,NULL);
    SecureZeroMemory(header,sizeof(header));
    if(code==200){
        char bytes[16384];WCHAR raw[16385];DWORD used=0,n=0;
        code=0;
        while(used<sizeof(bytes) && WinHttpReadData(req,bytes+used,sizeof(bytes)-used,&n)){
            if(!n){
                int size=MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,bytes,used,raw,16384);
                raw[size]=0;
                if(size>0 && wcslen(raw)==(size_t)size && decodePeers(raw,&job->data))code=200;
                break;
            }
            used+=n;
        }
        SecureZeroMemory(bytes,sizeof(bytes));SecureZeroMemory(raw,sizeof(raw));
    }
    if(req)WinHttpCloseHandle(req);
    if(conn)WinHttpCloseHandle(conn);
    if(session)WinHttpCloseHandle(session);
    if(!PostMessageW(window,PEER_RESULT,code,(LPARAM)job))freePeer(job);
    return 0;
}
static void clearPeers(void){
    peerVersion++;KillTimer(window,PEER_TIMEOUT);
    SetDlgItemTextW(window,ID_PEER_KEY,L"");
    SecureZeroMemory(&snapshot,sizeof(snapshot));
    peerNote=L"输入互联密钥，按需查看最新状态。";
}
static void readPeers(void){
    if(peerBusy || view.page!=3)return;
    PeerJob *job=LocalAlloc(LPTR,sizeof(PeerJob));if(!job)return;
    WCHAR url[310];GetDlgItemTextW(window,ID_PEER_HOST,url,310);
    GetDlgItemTextW(window,ID_PEER_KEY,job->key,46);
    clearPeers();
    if(!parseHost(url,job->host))peerNote=L"请核对自己的 HTTPS 服务地址。";
    else if(wcslen(job->key)!=43 || job->key[wcsspn(job->key,L"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-")])
        peerNote=L"请输入独立的 43 位互联密钥。";
    else {
        job->version=peerVersion;
        HANDLE thread=CreateThread(NULL,0,fetchPeers,job,0,NULL);
        if(thread){
            CloseHandle(thread);peerBusy=TRUE;peerNote=L"正在读取…";
            EnableWindow(GetDlgItem(window,ID_READ_PEER),FALSE);return;
        }
        peerNote=L"无法开始读取。";
    }
    freePeer(job);
}
static void receivePeers(DWORD code,PeerJob *job){
    peerBusy=FALSE;EnableWindow(GetDlgItem(window,ID_READ_PEER),TRUE);
    if(job->version==peerVersion && view.page==3){
        if(code==200 && SetTimer(window,PEER_TIMEOUT,job->data.seconds*1000,NULL)){
            snapshot=job->data;peerNote=snapshot.count?L"当前快照 · 最多保留 60 秒":L"没有可查看的设备。";
        }else peerNote=code==401?L"互联密钥有误。":code==404?L"服务未启用互联。":L"无法读取，请检查网络或服务版本。";
    }
    freePeer(job);
}
