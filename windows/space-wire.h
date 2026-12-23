#include <time.h>
static BOOL password9(WCHAR *out,int n){
    const WCHAR abc[]=L"ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#$%+-_";
    BYTE bytes[48];if(n!=24&&n!=32&&n!=48)return FALSE;
    int mask;
    do{
        mask=0;
        if(BCryptGenRandom(NULL,bytes,n,BCRYPT_USE_SYSTEM_PREFERRED_RNG))return FALSE;
        for(int i=0;i<n;i++){
            int p=bytes[i]&63;mask|=p<24?1:p<48?2:p<56?4:8;out[i]=abc[p];
        }
    }while(mask!=15);
    out[n]=0;SecureZeroMemory(bytes,sizeof bytes);return TRUE;
}
static BOOL digest9(BYTE *out,const BYTE *key,const char *text,size_t size){
    BCRYPT_ALG_HANDLE h=NULL;
    if(BCryptOpenAlgorithmProvider(&h,BCRYPT_SHA256_ALGORITHM,NULL,key?BCRYPT_ALG_HANDLE_HMAC_FLAG:0))return FALSE;
    NTSTATUS r=BCryptHash(h,(BYTE*)key,key?32:0,(BYTE*)text,(ULONG)size,out,32);
    BCryptCloseAlgorithmProvider(h,0);return r==0;
}
static BOOL derive9(const char *origin,const char *salt,const WCHAR *pw,BYTE *root){
    BCRYPT_ALG_HANDLE h=NULL;BYTE mix[280];char password[1028];BOOL ok=FALSE;
    if(strlen(origin)>238||strlen(salt)<64||!wireBytes(mix,salt,32))return FALSE;
    size_t n=strlen(origin);memcpy(mix+32,origin,n);
    int count=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,pw,-1,password,sizeof password,NULL,NULL);
    if(count>1&&!BCryptOpenAlgorithmProvider(&h,BCRYPT_SHA256_ALGORITHM,NULL,BCRYPT_ALG_HANDLE_HMAC_FLAG)){
        ok=BCryptDeriveKeyPBKDF2(h,(BYTE*)password,count-1,mix,(ULONG)n+32,600000,root,32,0)==0;
        BCryptCloseAlgorithmProvider(h,0);
    }
    SecureZeroMemory(password,sizeof password);return ok;
}
static BOOL create9(BYTE *blob){
    BCRYPT_ALG_HANDLE h=NULL;BCRYPT_KEY_HANDLE k=NULL;ULONG n=0;
    if(BCryptOpenAlgorithmProvider(&h,BCRYPT_ECDSA_P256_ALGORITHM,NULL,0))return FALSE;
    BOOL ok=!BCryptGenerateKeyPair(h,&k,256,0)&&!BCryptFinalizeKeyPair(k,0)&&
        !BCryptExportKey(k,NULL,BCRYPT_ECCPRIVATE_BLOB,blob,104,&n,0)&&n==104;
    if(k)BCryptDestroyKey(k);
    BCryptCloseAlgorithmProvider(h,0);return ok;
}
static BOOL sign9(const Wire *w,const char *body,char *header){
    BCRYPT_ALG_HANDLE h=NULL;BCRYPT_KEY_HANDLE k=NULL;
    BYTE nonce[16],hash[32],sig[64];char hex[129];ULONG n=0;
    if(BCryptGenRandom(NULL,nonce,16,BCRYPT_USE_SYSTEM_PREFERRED_RNG))return FALSE;
    wireHex(hex,nonce,16);
    size_t cap=strlen(body)+80;
    char *msg=malloc(cap);if(!msg)return FALSE;
    int len=snprintf(msg,cap,"ED9 %lld %s\n%s",(long long)time(NULL),hex,body);
    BOOL ok=len>0&&(size_t)len<cap&&digest9(hash,NULL,msg,len)&&
        !BCryptOpenAlgorithmProvider(&h,BCRYPT_ECDSA_P256_ALGORITHM,NULL,0)&&
        !BCryptImportKeyPair(h,NULL,BCRYPT_ECCPRIVATE_BLOB,&k,(BYTE*)w->signing,104,0)&&
        !BCryptSignHash(k,NULL,hash,32,sig,64,&n,0)&&n==64;
    if(ok){
        *strchr(msg,'\n')=0;wireHex(hex,sig,64);
        snprintf(header,300,"ED9 %s %s %s",w->token,msg+4,hex);
    }
    if(k)BCryptDestroyKey(k);
    if(h)BCryptCloseAlgorithmProvider(h,0);
    free(msg);return ok;
}
static DWORD signed9(const Wire *w,const char *body,char **reply){
    char header[300];
    if(!w->signedIn||!sign9(w,body,header))return 0;
    return wirePost(w,body,reply,header);
}
static DWORD wireExchange(const Wire *w,char *body,char **reply){
    if(!w->signedIn)return wirePost(w,body,reply,NULL);
    size_t n=strlen(body)+6;char *request=malloc(n);if(!request)return 0;
    snprintf(request,n,"sync\n%s",body);
    DWORD r=signed9(w,request,reply);
    free(request);return r;
}
typedef DWORD (*SpacePost)(const Wire*,const char*,char**,const char*);
static DWORD login9(const char *origin,const WCHAR *pw,const char *kind,BOOL sync,BOOL battery,
                    char *code,Wire *w,SpacePost post){
    BYTE root[32],auth[32],mac[32],blob[104],id[32];char pub[129],identity[65],privateHex[209];
    char msg[240],req[340],proof[65];Wire wrap={0};
    char *hello=NULL,*response=NULL,*opened=NULL;DWORD result=0;
    size_t n=strlen(origin);
    if(n<12||n>238||strncmp(origin,"https://",8)||
        strspn(origin+8,"abcdefghijklmnopqrstuvwxyz0123456789-.")!=n-8||
        !strchr(origin+8,'.')||!MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,origin+8,-1,w->host,240))return 0;
    result=post(w,"hello",&hello,"");
    if(result!=200)goto end;
    result=0;
    if(!hello||strlen(hello)!=129||strspn(hello,"0123456789abcdef")!=64||hello[64]!=' '||
        strspn(hello+65,"0123456789abcdef")!=64||!derive9(origin,hello,pw,root)||
        !digest9(auth,root,"auth",4)||!digest9(wrap.key,root,"wrap",4)||!create9(blob)||
        !digest9(id,NULL,(char*)blob+8,64))goto end;
    wireHex(pub,blob+8,64);wireHex(identity,id,32);wireHex(privateHex,blob,104);
    snprintf(msg,sizeof msg,"%s %s %s%s",hello+65,kind,pub,sync?"":" view");
    if(!digest9(mac,auth,msg,strlen(msg)))goto end;
    wireHex(proof,mac,32);snprintf(req,sizeof req,"login %s %s",msg,proof);
    result=post(w,req,&response,"");
    if(result!=200)goto end;
    result=0;
    if(!response||strlen(response)!=(sync?314:131)||strncmp(response,identity,64)||response[64]!=' ')goto end;
    char *vault=strchr(response+65,' ');if(!vault||strlen(vault)!=65)goto end;
    *vault++=0;
    if(sync){
        opened=wireCrypt(&wrap,0,"password",response+65,FALSE);
        if(!opened||strlen(opened)!=64)goto end;
    }
    snprintf(code,640,"%s|%s|%s|%s|%d",origin,identity,sync?opened:
        "0000000000000000000000000000000000000000000000000000000000000000",privateHex,battery?1:0);
    if(wireParse(w,code)&&(!sync||!strcmp(vault,w->vault)))result=200;
end:
    if(opened){SecureZeroMemory(opened,strlen(opened));free(opened);}
    free(response);free(hello);
    SecureZeroMemory(privateHex,sizeof privateHex);SecureZeroMemory(blob,sizeof blob);
    SecureZeroMemory(root,sizeof root);SecureZeroMemory(auth,sizeof auth);SecureZeroMemory(&wrap,sizeof wrap);
    return result;
}
