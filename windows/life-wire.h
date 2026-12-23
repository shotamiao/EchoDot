#include <bcrypt.h>
#include <stdlib.h>
#include <string.h>
#define WIRE_LIMIT 1060000
typedef struct {WCHAR host[240]; char token[65],vault[65]; BYTE key[32],signing[104];BOOL signedIn,power;} Wire;
static void wireHex(char *s,BYTE *p,size_t n){
    const char digits[]="0123456789abcdef";
    for(size_t i=0;i<n;i++){*s++=digits[p[i]>>4];*s++=digits[p[i]&15];}
    *s=0;
}
static BOOL wireBytes(BYTE *p,const char *s,size_t n){
    const char *digits="0123456789abcdef";
    for(size_t i=0;i<n;i++){
        const char *a=strchr(digits,*s++),*b=strchr(digits,*s++);
        if(!a||!b||!*a||!*b)return FALSE;
        p[i]=(BYTE)((a-digits)*16+(b-digits));
    }
    return TRUE;
}
static BOOL wireParse(Wire *w,const char *code){
    const char *end=strchr(code,'|');
    if(!end||end-code<12||end-code>238||strncmp(code,"https://",8)||(strlen(end)!=130&&strlen(end)!=341)||end[65]!='|')return FALSE;
    w->signedIn=strlen(end)==341;
    if(w->signedIn){
        if(end[130]!='|'||end[339]!='|'||(end[340]!='0'&&end[340]!='1')||!wireBytes(w->signing,end+131,104))return FALSE;
        w->power=end[340]=='1';
    }
    size_t n=(size_t)(end-code-8);
    if(strspn(code+8,"abcdefghijklmnopqrstuvwxyz0123456789-.")!=n||code[8]=='-'||code[8]=='.')return FALSE;
    const char *dot=strrchr(code+8,'.');
    if(!dot||end-dot<3||(size_t)(end-dot-1)!=strspn(dot+1,"abcdefghijklmnopqrstuvwxyz"))return FALSE;
    if(strspn(end+1,"0123456789abcdef")!=64||!wireBytes(w->key,end+66,32)||!strncmp(end+1,end+66,64))return FALSE;
    if(!MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,code+8,(int)n,w->host,239))return FALSE;
    w->host[n]=0;memcpy(w->token,end+1,64);w->token[64]=0;
    BCRYPT_ALG_HANDLE alg=NULL;BYTE hash[32];
    if(BCryptOpenAlgorithmProvider(&alg,BCRYPT_SHA256_ALGORITHM,NULL,0))return FALSE;
    NTSTATUS rc=BCryptHash(alg,NULL,0,(PUCHAR)end+66,64,hash,32);
    BCryptCloseAlgorithmProvider(alg,0);if(rc)return FALSE;
    wireHex(w->vault,hash,32);return TRUE;
}
static char *wireCrypt(const Wire *w,LONG seq,const char *op,const char *s,BOOL seal){
    size_t len=strlen(s);
    if(!len||len>(seal?65536:131128)||(!seal&&(len<58||len%2)))return NULL;
    ULONG n=seal?(ULONG)len:(ULONG)(len/2-28),outLen=0;
    BYTE *raw=malloc(n+28);char *plain=NULL,*result=NULL;
    BCRYPT_ALG_HANDLE alg=NULL;BCRYPT_KEY_HANDLE key=NULL;
    char aad[90];int count=snprintf(aad,sizeof aad,"ED8\n%ld\n%s",seq,op);
    if(!raw||count<0||count>=(int)sizeof aad)goto done;
    if(BCryptOpenAlgorithmProvider(&alg,BCRYPT_AES_ALGORITHM,NULL,0)||
       BCryptSetProperty(alg,BCRYPT_CHAINING_MODE,(PUCHAR)BCRYPT_CHAIN_MODE_GCM,sizeof BCRYPT_CHAIN_MODE_GCM,0)||
       BCryptGenerateSymmetricKey(alg,&key,NULL,0,(PUCHAR)w->key,32,0))goto done;
    BCRYPT_AUTHENTICATED_CIPHER_MODE_INFO a;BCRYPT_INIT_AUTH_MODE_INFO(a);
    a.pbNonce=raw;a.cbNonce=12;a.pbTag=raw+12+n;a.cbTag=16;
    a.pbAuthData=(PUCHAR)aad;a.cbAuthData=count;
    if(seal){
        if(BCryptGenRandom(NULL,raw,12,BCRYPT_USE_SYSTEM_PREFERRED_RNG)||
          BCryptEncrypt(key,(PUCHAR)s,n,&a,NULL,0,raw+12,n,&outLen,0)||outLen!=n)goto done;
        result=malloc(2*(n+28)+1);
        if(result)wireHex(result,raw,n+28);
    }else{
        plain=calloc(n+1,1);
        if(!plain||!wireBytes(raw,s,n+28)||BCryptDecrypt(key,raw+12,n,&a,NULL,0,(BYTE*)plain,n,&outLen,0)||
            outLen!=n||strlen(plain)!=n)goto done;
        result=plain;plain=NULL;
    }
done:
    if(key)BCryptDestroyKey(key);
    if(alg)BCryptCloseAlgorithmProvider(alg,0);
    if(plain){SecureZeroMemory(plain,n);free(plain);}
    free(raw);return result;
}
static DWORD wirePost(const Wire *w,const char *body,char **reply,const char *auth){
    DWORD status=0,limit=WINHTTP_OPTION_REDIRECT_POLICY_NEVER,bytes=0,n=sizeof status;
    HINTERNET session=WinHttpOpen(L"EchoDot-Life/0.10",WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,NULL,NULL,0),conn=NULL,req=NULL;
    WCHAR headers[512];char *buf=NULL;
    if(!session)return 0;
    WinHttpSetTimeouts(session,6000,7000,10000,13000);
    conn=WinHttpConnect(session,w->host,443,0);if(!conn)goto done;
    req=WinHttpOpenRequest(conn,L"POST",auth?L"/api/space":L"/api/sync",NULL,NULL,NULL,WINHTTP_FLAG_SECURE);
    if(!req||!WinHttpSetOption(req,WINHTTP_OPTION_REDIRECT_POLICY,&limit,sizeof limit))goto done;
    if(auth&&*auth)swprintf(headers,512,L"Content-Type: text/plain\r\nAuthorization: %hs\r\n",auth);
    else if(auth)wcscpy(headers,L"Content-Type: text/plain\r\n");
    else swprintf(headers,512,L"Content-Type: text/plain\r\nAuthorization: Bearer %hs\r\nX-Echo-Vault: %hs\r\n",w->token,w->vault);
    DWORD len=(DWORD)strlen(body);
    if(!WinHttpSendRequest(req,headers,-1L,(void*)body,len,len,0)||!WinHttpReceiveResponse(req,NULL)||
        !WinHttpQueryHeaders(req,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,NULL,&status,&n,NULL)||status!=200)goto done;
    status=0;buf=malloc(WIRE_LIMIT+2);if(!buf)goto done;
    do{
        if(!WinHttpReadData(req,buf+bytes,WIRE_LIMIT+1-bytes,&n))goto done;
        bytes+=n;if(bytes>WIRE_LIMIT)goto done;
    }while(n);
    if(memchr(buf,0,bytes))goto done;
    buf[bytes]=0;*reply=buf;buf=NULL;status=200;
done:
    SecureZeroMemory(headers,sizeof headers);free(buf);
    if(req)WinHttpCloseHandle(req);
    if(conn)WinHttpCloseHandle(conn);
    WinHttpCloseHandle(session);return status;
}

#include "space-wire.h"
