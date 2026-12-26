// Separate from entries, backup and life sync. Values are protected with
// Windows user DPAPI, bound to their bucket and key. No cleartext title index.
static BOOL vaultId(const WCHAR *s){
    return wcslen(s)==32 && wcsspn(s,L"0123456789abcdef")==32;
}
static BOOL vaultGroup(const WCHAR *s){
    return vaultId(s)||!wcscmp(s,L"prefs")||!wcscmp(s,L"memory");
}
static BOOL vaultOpen(void){
    if(lifeNumber("SELECT count(*) FROM companion.sqlite_master WHERE name='items'",0,NULL)==1)return TRUE;
#if defined(ECHODOT_DASH_DISK_TEST)
    const WCHAR *path=L"fixture-companion.db";
#elif defined(ECHODOT_JOURNAL_TEST)
    const WCHAR *path=L":memory:";
#else
    WCHAR root[MAX_PATH],path[MAX_PATH];
    if(FAILED(SHGetFolderPathW(NULL,CSIDL_LOCAL_APPDATA,NULL,SHGFP_TYPE_CURRENT,root))||wcslen(root)>MAX_PATH-65)return FALSE;
    swprintf(path,MAX_PATH,L"%ls\\%ls\\companion-v1.db",root,APP_CONFIG);
#endif
    const WCHAR *arg[]={path};
#if defined(ECHODOT_FLUENT) && !defined(ECHODOT_DASH_DISK_TEST)
    if(fixture)arg[0]=L":memory:";
#endif
    if(!lifeWrite("ATTACH DATABASE ? AS companion",1,arg))return FALSE;
    if(lifeWrite("PRAGMA companion.secure_delete=ON",0,NULL)&&
       lifeWrite("CREATE TABLE IF NOT EXISTS companion.items(seq INTEGER PRIMARY KEY AUTOINCREMENT,bucket TEXT NOT NULL,k TEXT NOT NULL,payload TEXT NOT NULL,UNIQUE(bucket,k))",0,NULL)&&
       lifeWrite("CREATE INDEX IF NOT EXISTS companion.timeline ON items(bucket,seq)",0,NULL))return TRUE;
    lifeWrite("DETACH DATABASE companion",0,NULL);return FALSE;
}
static DATA_BLOB vaultBinding(WCHAR *text,const WCHAR **v){
    int n=swprintf(text,96,L"EchoDot:companion:1:%ls:%ls",v[0],v[1]);
    return (DATA_BLOB){(DWORD)(n*sizeof(WCHAR)),(BYTE*)text};
}
static BOOL vaultPut(const WCHAR **v,BOOL update){
    if(!vaultGroup(v[0])||!vaultId(v[1])||!*v[2])return FALSE;
    char *value=stUtf(v[2]);if(!value)return FALSE;
    WCHAR text[96];DATA_BLOB entropy=vaultBinding(text,v),out={0};
    DATA_BLOB input={(DWORD)strlen(value)+1,(BYTE*)value};
    BOOL ok=input.cbData<=90000&&CryptProtectData(&input,L"EchoDot Companion",&entropy,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&out);
    stZero(value,input.cbData);if(!ok)return FALSE;
    char *hex=malloc(out.cbData*2+1);
    if(hex)wireHex(hex,out.pbData,out.cbData);
    LocalFree(out.pbData);
    WCHAR *cipher=hex?stWide(hex):NULL;free(hex);
    if(!cipher)return FALSE;
    const WCHAR *args[]={v[0],v[1],cipher};
    ok=lifeWrite(update?"UPDATE companion.items SET payload=?3 WHERE bucket=?1 AND k=?2":
        "INSERT OR REPLACE INTO companion.items(bucket,k,payload) VALUES(?,?,?)",3,args);
    free(cipher);return ok;
}
static BOOL vaultSave(const WCHAR **v){return vaultPut(v,FALSE);}
static char *vaultRead(const char *cipher,const WCHAR **v){
    if(!cipher||!vaultGroup(v[0])||!vaultId(v[1]))return NULL;
    size_t n=strlen(cipher);if(!n||(n%2)||n>200000)return NULL;
    WCHAR text[96];DATA_BLOB entropy=vaultBinding(text,v),out={0},in={(DWORD)(n/2),malloc(n/2)};
    BOOL ok=in.pbData&&wireBytes(in.pbData,cipher,n/2)&&CryptUnprotectData(&in,NULL,&entropy,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&out);
    free(in.pbData);if(!ok)return NULL;
    char *result=NULL;
    if(out.cbData>1&&out.cbData<=90000&&!out.pbData[out.cbData-1]&&!memchr(out.pbData,0,out.cbData-1)){
        result=malloc(out.cbData);if(result)memcpy(result,out.pbData,out.cbData);
    }
    SecureZeroMemory(out.pbData,out.cbData);LocalFree(out.pbData);return result;
}
static BOOL vaultDrop(const WCHAR **v,int n){
    if(n==1&&vaultId(v[0]))return lifeWrite("DELETE FROM companion.items WHERE bucket=?",1,v);
    return n==2&&vaultGroup(v[0])&&vaultId(v[1])&&lifeWrite("DELETE FROM companion.items WHERE bucket=? AND k=?",2,v);
}
// Return eight rows per page, newest first. A cursor never puts the whole
// conversation history in the browser or a model request.
static BOOL vaultList(const char *id,const WCHAR **a){
    BOOL history=!wcscmp(a[0],L"history");
    if(!history&&!vaultGroup(a[0]))return FALSE;
    const char *sql=history?
      "SELECT seq,bucket,k,payload FROM companion.items WHERE seq IN(SELECT max(seq) FROM companion.items WHERE length(bucket)=32 GROUP BY bucket) AND seq<CAST(? AS INTEGER) ORDER BY seq DESC LIMIT 8":
      "SELECT seq,bucket,k,payload FROM companion.items WHERE bucket=? AND seq<CAST(? AS INTEGER) ORDER BY seq DESC LIMIT 8";
    void *q=lifeQuery(sql,history?1:2,history?a+1:a);if(!q)return FALSE;
    char *buf=malloc(ST_MAX);if(!buf){ls.finish(q);return FALSE;}
    int state=0,pos=sprintf(buf,"%s\nok",id);BOOL ok=TRUE;
    while(ok&&(state=ls.step(q))==100){
        const WCHAR *keys[]={ls.col(q,1),ls.col(q,2)};
        if(!keys[0]||!keys[1]){ok=FALSE;break;}
        char *plain=vaultRead(ls.bytes(q,3),keys);
        if(!plain){ok=FALSE;break;}
        for(int k=0;k<4;k++){
            const char *s=k==3?plain:ls.bytes(q,k);
            if(!s||pos+strlen(s)*2+3>=ST_MAX){ok=FALSE;break;}
            buf[pos++]=k?'|':'\n';wireHex(buf+pos,(BYTE*)s,strlen(s));pos+=(int)strlen(s)*2;
        }
        stZero(plain,strlen(plain));
    }
    ls.finish(q);
    WCHAR *result=ok&&state==101?stWide(buf):NULL;stZero(buf,pos);
    if(!result)return FALSE;
    stSend(result);stZero(result,wcslen(result)*sizeof(WCHAR));return TRUE;
}
