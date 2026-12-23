// studio_keys remains the selected connection, including for older clients.
// Each DPAPI encryption has its own randomized ciphertext, even for identical accounts.
#define PROFILE_LIST "SELECT p.id,p.name,p.provider,p.endpoint,p.model,p.stream,EXISTS(SELECT 1 FROM studio_keys k WHERE k.sealed=p.sealed) FROM model_profiles p ORDER BY p.rowid"
static BOOL profileInit(void){
    return lifeWrite("CREATE TABLE IF NOT EXISTS model_profiles(id TEXT PRIMARY KEY,name TEXT UNIQUE COLLATE NOCASE,provider TEXT,endpoint TEXT,model TEXT,sealed TEXT UNIQUE,stream TEXT)",0,NULL)
        && lifeWrite("INSERT INTO model_profiles SELECT lower(hex(randomblob(16))),'原有连接 · '||lower(hex(randomblob(3))),provider,endpoint,model,sealed,'' FROM studio_keys k WHERE k.sealed<>'' AND NOT EXISTS(SELECT 1 FROM model_profiles p WHERE p.sealed=k.sealed)",0,NULL);
}
// Sending requires an exact active tuple. Editing or testing may reuse a saved
// key only for the same profile, protocol and endpoint. Never expose it to JS.
static BOOL profileKey(const WCHAR *id,const WCHAR **a,WCHAR *key){
    if(id&&!vaultId(id))return FALSE;
    void *q=id?lifeQuery("SELECT provider,endpoint,model,sealed FROM model_profiles WHERE id=?",1,&id):lifeQuery("studioPrivate",0,NULL);
    if(!q)return FALSE;
    BOOL valid=ls.step(q)==100;
    for(int i=0;i<(id?2:3)&&valid;i++)valid=ls.col(q,i)&&!wcscmp(a[i],ls.col(q,i));
    WCHAR scope[660]={0};
    if(valid&&ls.col(q,2))swprintf(scope,660,L"%ls\n%ls\n%ls",a[0],a[1],ls.col(q,2));
    BYTE buf[4096];
    const char *raw=valid?ls.bytes(q,3):NULL;
    size_t n=raw?strlen(raw):0;
    valid=n&&!(n%2)&&n<=sizeof(buf)*2&&wireBytes(buf,raw,n/2);
    ls.finish(q);
    DATA_BLOB src={(DWORD)(n/2),buf},entropy={(DWORD)(wcslen(scope)*sizeof(WCHAR)),(BYTE*)scope},dst={0};
    if(!valid||!CryptUnprotectData(&src,NULL,&entropy,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&dst))return FALSE;
    valid=dst.cbData>=4&&dst.cbData<=1026&&!(dst.cbData%2)&&!((WCHAR*)dst.pbData)[dst.cbData/2-1];
    if(valid)memcpy(key,dst.pbData,dst.cbData);
    SecureZeroMemory(dst.pbData,dst.cbData);LocalFree(dst.pbData);
    return valid;
}
static BOOL profileChange(const char *op,int n,const WCHAR **v){
    BOOL save=!strcmp(op,"profileSave"),ok=FALSE;
    if(stCurrent||n!=(save?7:1)||!profileInit()||!lifeWrite("BEGIN IMMEDIATE",0,NULL))return FALSE;
    if(*v[0]){
        void *q=vaultId(v[0])?lifeQuery("SELECT 1 FROM model_profiles WHERE id=?",1,v):NULL;
        if(!q)goto done;
        BOOL found=ls.step(q)==100;ls.finish(q);
        if(!found)goto done;
    }else if(!save)goto done;
    if(save){
        if(!*v[1]||wcslen(v[1])>64||wcspbrk(v[1],L"\r\n\t")||(wcscmp(v[6],L"0")&&wcscmp(v[6],L"1")))goto done;
        WCHAR key[513]={0};
        if(!*v[5]&&!profileKey(v[0],v+2,key))goto done;
        const WCHAR *fields[]={v[2],v[3],v[4],*v[5]?v[5]:key};
        BOOL stored=stSaveKey(fields);
        SecureZeroMemory(key,sizeof key);
        if(!stored)goto done;
        const WCHAR *args[]={v[0],v[1],v[6]};
        ok=lifeWrite("DELETE FROM model_profiles WHERE id=?",1,v)
          && lifeWrite("INSERT INTO model_profiles SELECT coalesce(nullif(?,''),lower(hex(randomblob(16)))),?,provider,endpoint,model,sealed,? FROM studio_keys",3,args);
    }else if(!strcmp(op,"profileUse")){
        ok=lifeWrite("INSERT OR REPLACE INTO studio_keys SELECT 1,provider,endpoint,model,sealed FROM model_profiles WHERE id=?",1,v);
    }else if(!strcmp(op,"profileDelete")){
        ok=lifeWrite("DELETE FROM studio_keys WHERE sealed=(SELECT sealed FROM model_profiles WHERE id=?)",1,v)
          && lifeWrite("DELETE FROM model_profiles WHERE id=?",1,v);
    }
done:
    if(ok&&lifeWrite("COMMIT",0,NULL))return TRUE;
    lifeWrite("ROLLBACK",0,NULL);return FALSE;
}
static StRequest *profileRequest(const char *id,const WCHAR **a,const WCHAR *key,const WCHAR *body){
    if(!*key||wcslen(key)>512)return NULL;
    for(const WCHAR *s=key;*s;s++)if(*s<33||*s>126)return NULL;
    StRequest *j=calloc(1,sizeof *j);
    if(!j)return NULL;
    if(!stAddress(a,j)){stFree(j);return NULL;}
    j->h=stWindow;j->epoch=stEpoch;strcpy(j->id,id);
    const WCHAR *header=!wcscmp(a[0],L"chat")?L"Authorization: Bearer ":!wcscmp(a[0],L"claude")?
        L"anthropic-version: 2023-06-01\r\nx-api-key: ":L"x-goog-api-key: ";
    swprintf(j->headers,850,L"Content-Type: application/json\r\n%ls%ls\r\n",header,key);
    j->payload=stUtf(body);
    return j;
}
static StRequest *profileProbe(const char *id,const WCHAR **v,BOOL listing){
    const WCHAR *a[]={v[1],v[2],listing?L"list":v[3]};
    if(!stAddress(a,NULL))return NULL;
    WCHAR key[513]={0},body[512]={0};
    if(!*v[4]&&!profileKey(v[0],a,key))return NULL;
    if(!listing){
        if(!wcscmp(a[0],L"gemini"))wcscpy(body,L"{\"contents\":[{\"parts\":[{\"text\":\"Reply OK\"}]}]}");
        else swprintf(body,512,L"{\"model\":\"%ls\",%ls\"messages\":[{\"role\":\"user\",\"content\":\"Reply OK\"}]}",
            a[2],!wcscmp(a[0],L"claude")?L"\"max_tokens\":64,":L"");
    }
    StRequest *j=profileRequest(id,a,*v[4]?v[4]:key,body);
    SecureZeroMemory(key,sizeof key);
    if(!j)return NULL;
    j->probe=TRUE;j->listing=listing;
    if(listing){
        WCHAR *suffix=wcsstr(j->path,L"/chat/completions");
        if(!suffix||wcscmp(suffix,L"/chat/completions"))suffix=wcsrchr(j->path,L'/');
        if(!suffix){stFree(j);return NULL;}
        if(!wcscmp(a[0],L"gemini")&&wcsstr(j->path,L"/models/"))suffix=wcsstr(j->path,L"/models/");
        wcscpy(suffix,L"/models");
    }
    return j;
}
