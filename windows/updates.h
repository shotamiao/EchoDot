#pragma once
#define UPDATE_DONE (WM_APP+7)
#define DAILY_CHECK 7
typedef struct {char tag[16],sha[65];DWORD size;BOOL manual,download; BYTE *data;int result;} Release;
static BOOL updating;
static WCHAR updateText[164];
static WCHAR restartPath[MAX_PATH];
// Read only stable tags and the fixed Windows asset in the GitHub Releases API.
static const char *property(const char *json,const char *key,const char *end){
    const char *s=strstr(json,key);
    if(!s || s>=end)return NULL;
    s+=strlen(key);s+=strspn(s," \r\n\t");
    if(*s!=':')return NULL;
    s++;s+=strspn(s," \r\n\t");return s<end?s:NULL;
}
static int metadata(const char *raw,Release *r){
    const char *end=raw+strlen(raw);
    const char *draft=property(raw,"\"draft\"",end),*preview=property(raw,"\"prerelease\"",end);
    const char *tag=property(raw,"\"tag_name\"",end),*assets=property(raw,"\"assets\"",end);
    if(!draft || !preview || strncmp(draft,"false",5) || strncmp(preview,"false",5) ||
       !assets || *assets!='[' || !tag || *tag++!='"')return -1;
    size_t n=strcspn(tag,"\"");
    if(n<4 || n>=sizeof(r->tag) || tag[n]!='"')return -1;
    memcpy(r->tag,tag,n);r->tag[n]=0;
    if(!newer(r->tag))return 0;
    char expected[160];snprintf(expected,sizeof(expected),"\"https://github.com/shotamiao/EchoDot/releases/download/%s/EchoDot.exe\"",r->tag);
    const char *obj=NULL;int depth=0;
    for(const char *p=assets+1;p<end;p++){
        if(*p=='"'){
            for(p++;p<end && *p!='"';p++)if(*p=='\\' && p+1<end)p++;
            if(p>=end)return -1;
        }else if(*p=='{'){if(!depth++)obj=p;}
        else if(*p==']' && !depth)break;
        else if(*p=='}' && depth && !--depth){
            const char *url=property(obj,"\"browser_download_url\"",p);
            if(!url || strncmp(url,expected,strlen(expected)))continue;
            const char *size=property(obj,"\"size\"",p),*digest=property(obj,"\"digest\"",p);
            if(!size || !digest || strncmp(digest,"\"sha256:",8))return -1;
            digest+=8;
            if(strspn(digest,"0123456789abcdef")!=64 || digest[64]!='"')return -1;
            memcpy(r->sha,digest,64);r->sha[64]=0;
            r->size=strtoul(size,NULL,10);
            return r->size && r->size<=8388608?1:-1;
        }
    }
    return -1;
}
static BOOL fileMatches(const BYTE *data,DWORD size,const char *expected){
    HCRYPTPROV prov=0;HCRYPTHASH h=0;BYTE bytes[32];DWORD n=32;
    if(!CryptAcquireContextW(&prov,NULL,NULL,PROV_RSA_AES,CRYPT_VERIFYCONTEXT))return FALSE;
    BOOL ok=CryptCreateHash(prov,CALG_SHA_256,0,0,&h) && CryptHashData(h,data,size,0) &&
        CryptGetHashParam(h,HP_HASHVAL,bytes,&n,0) && n==32;
    if(ok){
        char str[65];
        for(int i=0;i<32;i++)snprintf(str+2*i,3,"%02x",bytes[i]);
        ok=!strcmp(str,expected);
    }
    if(h)CryptDestroyHash(h);
    CryptReleaseContext(prov,0);return ok;
}
static BOOL getRelease(Release *r){
    WCHAR path[8192]=L"/repos/shotamiao/EchoDot/releases/latest";
    const WCHAR *host=L"api.github.com";
    if(r->download){
        host=L"github.com";
        swprintf(path,8192,L"/shotamiao/EchoDot/releases/download/%hs/EchoDot.exe",r->tag);
    }
    DWORD cap=r->download?r->size:262144;
    r->data=LocalAlloc(LPTR,cap+2);
    if(!r->data)return FALSE;
    HINTERNET session=WinHttpOpen(L"EchoDot-Update",WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,NULL,NULL,0);
    if(!session)return FALSE;
    WinHttpSetTimeouts(session,6000,7000,7000,12000);
    BOOL ok=FALSE;
    for(int j=0;j<4;j++){
        HINTERNET conn=WinHttpConnect(session,host,INTERNET_DEFAULT_HTTPS_PORT,0);
        HINTERNET req=conn?WinHttpOpenRequest(conn,L"GET",path,NULL,NULL,NULL,WINHTTP_FLAG_SECURE|WINHTTP_FLAG_REFRESH):NULL;
        DWORD code=0,len=sizeof(code),deny=WINHTTP_OPTION_REDIRECT_POLICY_NEVER;
        BOOL follow=FALSE;
        if(req && WinHttpSetOption(req,WINHTTP_OPTION_REDIRECT_POLICY,&deny,sizeof(deny)) &&
            WinHttpSendRequest(req,NULL,0,NULL,0,0,0) && WinHttpReceiveResponse(req,NULL))
            WinHttpQueryHeaders(req,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,NULL,&code,&len,NULL);
        if(code==200){
            DWORD used=0,n=0;
            while(used<=cap && WinHttpReadData(req,r->data+used,cap+1-used,&n)){
                if(!n){
                    ok=r->download?(used==r->size && used>2 && r->data[0]=='M' && r->data[1]=='Z' && fileMatches(r->data,used,r->sha)):
                        (used>0 && !memchr(r->data,0,used));
                    break;
                }
                used+=n;
            }
        }else if(r->download && code>=300 && code<=399){
            DWORD bytes=sizeof(path);
            const WCHAR *prefix=L"https://release-assets.githubusercontent.com/";
            if(WinHttpQueryHeaders(req,WINHTTP_QUERY_LOCATION,NULL,path,&bytes,NULL) && !wcsncmp(path,prefix,wcslen(prefix))){
                WCHAR *start=path+wcslen(prefix)-1;
                memmove(path,start,(wcslen(start)+1)*sizeof(WCHAR));
                host=L"release-assets.githubusercontent.com";follow=TRUE;
            }
        }
        if(req)WinHttpCloseHandle(req);
        if(conn)WinHttpCloseHandle(conn);
        if(!follow)break;
    }
    WinHttpCloseHandle(session);return ok;
}
static void freeRelease(Release *r){if(r->data)LocalFree(r->data);LocalFree(r);}
static DWORD WINAPI updateWorker(void *arg){
    Release *r=arg;
    r->result=!getRelease(r)?-1:r->download?2:metadata((char*)r->data,r);
    if(!PostMessageW(window,UPDATE_DONE,0,(LPARAM)r))freeRelease(r);
    return 0;
}
static void checkRelease(BOOL manual,const Release *prior){
    if(exiting || updating)return;
    DWORD now=(DWORD)time(NULL),last=preference(L"UpdateTime",0);
    if(!manual && (!preference(L"DailyUpdate",1) || (now>=last && now-last<86400) || internet()!=1))return;
    Release *r=LocalAlloc(LPTR,sizeof(Release));if(!r)return;
    if(prior){*r=*prior;r->data=NULL;r->download=TRUE;}
    r->manual=manual;
    HANDLE thread=CreateThread(NULL,0,updateWorker,r,0,NULL);
    if(!thread){freeRelease(r);return;}
    CloseHandle(thread);updating=TRUE;
    if(!prior)storeValue(L"UpdateTime",REG_DWORD,&now,sizeof(now));
    updateNote=prior?L"正在下载并校验…":L"正在检查 GitHub 正式版…";
    EnableWindow(GetDlgItem(window,ID_CHECK_UPDATE),FALSE);repaint();
}
// The running portable EXE can be renamed. Never replace an existing backup.
static BOOL installRelease(Release *r){
    WCHAR original[MAX_PATH],temp[MAX_PATH],backup[MAX_PATH];
    DWORD n=GetModuleFileNameW(NULL,original,MAX_PATH);
    if(!n || n>MAX_PATH-42 || !fileMatches(r->data,r->size,r->sha))return FALSE;
    swprintf(temp,MAX_PATH,L"%ls.%lu.new",original,GetCurrentProcessId());
    swprintf(backup,MAX_PATH,L"%ls.v0.10.bak",original);
    HANDLE h=CreateFileW(temp,GENERIC_WRITE,0,NULL,CREATE_NEW,FILE_ATTRIBUTE_NORMAL,NULL);
    if(h==INVALID_HANDLE_VALUE)return FALSE;
    DWORD written=0;
    BOOL ok=WriteFile(h,r->data,r->size,&written,NULL) && written==r->size && FlushFileBuffers(h);
    CloseHandle(h);
    if(!ok || !MoveFileW(original,backup)){DeleteFileW(temp);return FALSE;}
    if(!MoveFileW(temp,original)){MoveFileW(backup,original);DeleteFileW(temp);return FALSE;}
    wcscpy(restartPath,original);return TRUE;
}
static void stop(BOOL quit);
static void finishRelease(Release *r){
    updating=FALSE;EnableWindow(GetDlgItem(window,ID_CHECK_UPDATE),TRUE);
    if(exiting){freeRelease(r);return;}
    WCHAR prompt[300];
    if(r->result<0)updateNote=L"无法连接或校验失败，请稍后重试。";
    else if(!r->result)updateNote=L"当前已是最新版本  ·  v0.10";
    else if(r->result==1){
        swprintf(updateText,164,L"发现 %hs  ·  点击检查更新可下载",r->tag);updateNote=updateText;
        if(!r->manual)notifyUser(L"EchoDot · 发现新版本",L"请在「工具」中检查并确认下载。");
        else{
            swprintf(prompt,300,L"从 GitHub 下载 EchoDot %hs（%lu KB）？\n校验后将再次询问是否安装。",r->tag,(r->size+1023)/1024);
            if(MessageBoxW(window,prompt,title,MB_YESNO|MB_DEFBUTTON2|MB_ICONQUESTION)==IDYES)checkRelease(TRUE,r);
        }
    }else{
        updateNote=L"文件校验通过，等待安装确认。";
        swprintf(prompt,300,L"已核对 GitHub 的 SHA-256。安装 EchoDot %hs 并重启？\n当前程序将保留为 .v0.10.bak 备份。",r->tag);
        if(MessageBoxW(window,prompt,title,MB_YESNO|MB_DEFBUTTON2|MB_ICONQUESTION)==IDYES){
            if(installRelease(r)){freeRelease(r);stop(TRUE);return;}
            updateNote=L"安装失败，请检查目录权限及同名备份。";
        }else updateNote=L"已取消安装，下载内容已丢弃。";
    }
    repaint();freeRelease(r);
}
