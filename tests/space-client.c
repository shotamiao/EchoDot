// Test-only stdin bridge for the actual Windows transport, with no network.
#define UNICODE
#define _UNICODE
#define _WIN32_WINNT 0x0A00
#include <windows.h>
#include <winhttp.h>
#include <stdio.h>
#include "../windows/life-wire.h"
static DWORD local(const Wire *wire,const char *msg,char **reply,const char *auth){
    (void)wire;(void)auth;
    puts(msg);fflush(stdout);
    *reply=calloc(1,1024);
    if(!fgets(*reply,1024,stdin))return 0;
    (*reply)[strcspn(*reply,"\r\n")]=0;return 200;
}
int main(void){
    char code[640],header[300];Wire w={0};WCHAR p[49];
    for(int i=0;i<40;i++)if(!password9(p,32)||wcslen(p)!=32)return 2;
    if(login9("https://unit.invalid",L"Test!private9.Zebra_37+only","desktop",TRUE,TRUE,code,&w,local)!=200)return 3;
    char *sealed=wireCrypt(&w,1,"11111111111111111111111111111111","ABCDEF0123456789",TRUE);
    if(!sealed)return 4;
    char body[300];snprintf(body,sizeof body,"sync\n0\n11111111111111111111111111111111 %s",sealed);
    if(!sign9(&w,body,header))return 5;
    puts(header);puts(sealed);free(sealed);
    if(!sign9(&w,"ping 70 1",header))return 6;
    puts(header);return 0;
}
