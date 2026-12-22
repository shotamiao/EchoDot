#pragma once
#include <time.h>
#include <objbase.h>
#include <netlistmgr.h>
#include "local-history.h"

// The network indicator is independent of the website, and never needs a
// signed-in profile. Only calendar totals and local UI choices are stored.
#define LOCAL_TICK 5
#define LOCAL_RESULT (WM_APP+3)
static struct LocalView {
    LocalBook book;
    Reading reading;
    INetworkListManager *network;
    int connected,theme,range,age,page;
    BOOL record,busy,changed,asleep;
    ULONGLONG saved,sampled;
    unsigned long long success;
} view;
static int localDay(void){return (int)((time(NULL)+28800)/86400);}
static DWORD preference(const WCHAR *name,DWORD other){
    DWORD value=0,n=sizeof(value);
    return RegGetValueW(HKEY_CURRENT_USER,CONFIG,name,RRF_RT_REG_DWORD,NULL,&value,&n)==ERROR_SUCCESS?value:other;
}
static BOOL storeValue(const WCHAR *name,DWORD type,const void *buf,DWORD n){
    return RegSetKeyValueW(HKEY_CURRENT_USER,CONFIG,name,type,buf,n)==ERROR_SUCCESS;
}
static void saveSuccess(BOOL success){
    view.success=success?(unsigned long long)time(NULL):0;
    storeValue(L"LastSuccess",REG_QWORD,&view.success,sizeof(view.success));
}
static BOOL saveTotals(void){
    if(!view.changed)return TRUE;
    int data[31];
    data[0]=view.book.day;
    memcpy(data+1,view.book.seconds,sizeof(view.book.seconds));
    if(!storeValue(L"DailyOnline",REG_BINARY,data,sizeof(data)))return FALSE;
    view.saved=GetTickCount64();view.changed=FALSE;
    return TRUE;
}
static void loadLocal(void){
    localReset(&view.book);
    view.record=preference(L"RecordLocal",1)!=0;
    view.range=preference(L"LocalRange",7)==30?30:7;
    DWORD theme=preference(L"Theme",0);
    view.theme=theme>2?0:(int)theme;
    view.connected=-1;
    view.reading.headset=HEADSET_NONE;view.reading.screen=view.reading.locked=-1;
    for(int i=0;i<3;i++)view.reading.parts[i]=-1;
    DWORD n=sizeof(view.success);
    if(RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"LastSuccess",RRF_RT_REG_QWORD,NULL,&view.success,&n)!=ERROR_SUCCESS
        || view.success>(unsigned long long)time(NULL))view.success=0;
    int data[31];n=sizeof(data);
    if(RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"DailyOnline",RRF_RT_REG_BINARY,NULL,data,&n)!=ERROR_SUCCESS
        || n!=sizeof(data) || data[0]<=0 || data[0]>localDay())return;
    for(int i=1;i<=30;i++)if(data[i]<-1 || data[i]>86400)return;
    view.book.day=data[0];
    memcpy(view.book.seconds,data+1,sizeof(view.book.seconds));
}
static int internet(void){
    static const GUID manager={0xdcb00c01,0x570f,0x4a9b,{0x8d,0x69,0x19,0x9f,0xdb,0xa5,0x72,0x3b}};
    static const GUID iid={0xdcb00000,0x570f,0x4a9b,{0x8d,0x69,0x19,0x9f,0xdb,0xa5,0x72,0x3b}};
    if(!view.network && FAILED(CoCreateInstance(&manager,NULL,CLSCTX_ALL,&iid,(void**)&view.network)))return -1;
    VARIANT_BOOL connected=VARIANT_FALSE;
    if(FAILED(view.network->lpVtbl->IsConnectedToInternet(view.network,&connected))){
        view.network->lpVtbl->Release(view.network);view.network=NULL;return -1;
    }
    return connected==VARIANT_TRUE?1:0;
}
static void observeLocal(int state,BOOL flush){
    int day=view.book.day,previous=view.book.seconds[0];
    ULONGLONG tick=GetTickCount64();
    localObserve(&view.book,(long long)time(NULL),(long long)(tick/1000),state);
    if(day!=view.book.day || previous!=view.book.seconds[0])view.changed=TRUE;
    if(flush || tick-view.saved>=60000 || day!=view.book.day)saveTotals();
}

// The optional driver query must never delay painting or a heart-beat.
// It owns a separate result slot and receives no Device or credentials.
static Reading accessory;
static DWORD WINAPI readAccessory(void *arg){
    HWND h=(HWND)arg;
    accessory=sampleReading(TRUE,TRUE,SHOW_FAST|AUDIO_FIELDS,-1,-1);
    PostMessageW(h,LOCAL_RESULT,0,0);
    return 0;
}
static void finishAccessory(void){
    view.reading.headset=accessory.headset;
    memcpy(view.reading.parts,accessory.parts,sizeof(accessory.parts));
    view.reading.fast=accessory.fast && view.reading.charge && !wcscmp(view.reading.charge,L"charging");
    view.busy=FALSE;
}
static void localReadings(BOOL force){
    int lock=currentLock();
    Reading now=sampleReading(TRUE,FALSE,SHOW_IDLE|SHOW_UPTIME,displayState,lock<0?lockState:lock);
    now.headset=view.reading.headset;
    memcpy(now.parts,view.reading.parts,sizeof(now.parts));
    now.fast=view.reading.fast && now.charge && !wcscmp(now.charge,L"charging");
    view.reading=now;
    ULONGLONG ticks=GetTickCount64();
    if(!view.busy && (force || !view.sampled || ticks-view.sampled>=60000)){
        HANDLE worker=CreateThread(NULL,0,readAccessory,window,0,NULL);
        if(worker){view.busy=TRUE;view.sampled=ticks;CloseHandle(worker);}
    }
}
static void localRefresh(BOOL visible,BOOL force){
    KillTimer(window,LOCAL_TICK);
    if(view.asleep || exiting)return;
    if(visible || view.record || floating){
        int old=view.connected;
        view.connected=internet();
        if(view.record || view.book.day!=localDay())
            observeLocal(view.record?view.connected:-1,force || view.connected!=old);
        if(visible && view.page==0)localReadings(force);
        else if(floating || (visible && view.page==4)){
            SYSTEM_POWER_STATUS power;
            if(GetSystemPowerStatus(&power))mapPower(&power,&view.reading);
            else view.reading.power[0]=0;
        }
        if(floating)InvalidateRect(floating,NULL,FALSE);
        SetTimer(window,LOCAL_TICK,visible && view.page==0?5000:30000,NULL);
    }
}
static void releaseLocal(void){
    if(view.record)observeLocal(-1,TRUE);
    if(view.network){view.network->lpVtbl->Release(view.network);view.network=NULL;}
}
