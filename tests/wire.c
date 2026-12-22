#define UNICODE
#define _UNICODE
#define _WIN32_WINNT 0x0A00
#include <windows.h>
#include <winhttp.h>
#include <stdio.h>
#include "../windows/life-wire.h"
int main(void){
    Wire w={0};
    const char *op="44444444444444444444444444444444",*plain="74657374\tF09F8C8A";
    char bundle[360],vault[80],sealed[512],*out;
    snprintf(bundle,sizeof bundle,"https://unit.invalid|%064d|%064d",0,0);
    memset(strchr(bundle,'|')+1,'1',64);memset(strrchr(bundle,'|')+1,'2',64);
    if(!wireParse(&w,bundle))return 1;
    FILE *f=fopen(".build/wire-java.txt","rb");
    if(!f || fscanf(f,"%64s %500s",vault,sealed)!=2||strcmp(vault,w.vault))return 2;
    fclose(f);
    out=wireCrypt(&w,8,op,sealed,FALSE);
    if(!out||strcmp(out,plain))return 3;
    free(out);
    if(wireCrypt(&w,9,op,sealed,FALSE))return 4;
    out=wireCrypt(&w,8,op,plain,TRUE);if(!out)return 5;
    f=fopen(".build/wire-win.txt","wb");if(!f)return 6;
    fputs(out,f);fclose(f);free(out);
    puts("Android to Windows verified");return 0;
}
