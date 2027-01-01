#pragma once
#include "policy.h"
#include <string.h>
typedef struct {int theme,range,mode; WCHAR rules[2049];} Portable;
static void encodeSettings(const Portable *p,WCHAR out[2200]){
    swprintf(out,2200,L"EchoDot/6|%d|%d|%d\n",p->theme,p->range,p->mode);
    WCHAR *end=out+wcslen(out);
    for(const WCHAR *c=p->rules;*c;c++)if(*c!=L'\r')*end++=*c;
    *end=0;
}
static BOOL decodeSettings(const WCHAR *in,Portable *out){
    if(wcsncmp(in,L"EchoDot/6|",10))return FALSE;
    const WCHAR *s=in+10;
    if(*s<L'0'||*s>L'2'||s[1]!=L'|')return FALSE;
    out->theme=*s-L'0';s+=2;
    if(!wcsncmp(s,L"30|",3)){s+=3;out->range=30;}
    else if(!wcsncmp(s,L"7|",2)){s+=2;out->range=7;}
    else return FALSE;
    if(*s<L'0'||*s>L'3')return FALSE;
    out->mode=*s++-L'0';
    if(*s==L'\r')s++;
    if(*s++!=L'\n')return FALSE;
    int n=0;
    while(*s){
        if(*s==L'\r'){if(s[1]!=L'\n')return FALSE;s++;}
        if(*s<32 && *s!=L'\n')return FALSE;
        if(*s==L'\n'){if(n>=2047)return FALSE;out->rules[n++]=L'\r';}
        if(n>=2048)return FALSE;
        out->rules[n++]=*s++;
    }
    out->rules[n]=0;
    WCHAR value[49];return parsePolicy(out->rules,L"",value);
}
static int batteryEvent(int *state,int level,int charge){
    if(level<0 || level>100 || charge<0 || charge>3)return 0;
    int previous=*state;
    if(level==100 || charge==2)*state=2;
    else if(level<=20 && charge==0)*state=1;
    else if((previous==1 && level>=25) || (previous==2 && level<=95))*state=0;
    return previous==*state?0:*state;
}
static BOOL newer(const char *tag){
    const int versionMajor=0,versionMinor=15;
    if(*tag++!='v')return FALSE;
    int part[2]={0};
    for(int i=0;i<2;i++){
        size_t len=strspn(tag,"0123456789");
        if(!len || len>4 || (len>1 && *tag=='0'))return FALSE;
        while(len--)part[i]=part[i]*10+*tag++-'0';
        if(!i && *tag++!='.')return FALSE;
    }
    return !*tag && (part[0]>versionMajor || (part[0]==versionMajor && part[1]>versionMinor));
}
