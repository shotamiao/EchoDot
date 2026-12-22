#pragma once
#include <windows.h>
#include <bluetoothapis.h>
#include <setupapi.h>
#include <devpropdef.h>
#include <wchar.h>
#include <stdio.h>

// No local address, model or Bluetooth friendly name is part of a reading.
enum { HEADSET_NONE=-2, HEADSET_UNKNOWN=-1 };
typedef struct {
    WCHAR power[24];
    int headset, parts[3], screen, locked, idle, uptime;
    BOOL fast,away,peer;
    const WCHAR *charge;
} Reading;

static void mapPower(const SYSTEM_POWER_STATUS *s, Reading *out) {
    out->power[0]=0;
    out->charge=NULL;
    if (s->BatteryFlag!=255 && (s->BatteryFlag & 128)) {
        if (s->ACLineStatus==1) { wcscpy(out->power,L"ac");out->charge=L"ac"; }
        return;
    }
    BOOL charging=s->BatteryFlag!=255 && (s->BatteryFlag & 8);
    const WCHAR *state=charging ? L"charging" : s->ACLineStatus==0 ? L"battery" :
        s->ACLineStatus!=1 ? L"unknown" : s->BatteryLifePercent==100 ? L"full" : L"plugged";
    if(wcscmp(state,L"unknown"))out->charge=state;
    if(s->BatteryLifePercent>100)return;
    swprintf(out->power,24,L"%u;%ls",(unsigned)s->BatteryLifePercent,state);
}

static BOOL isHeadset(ULONG cod) {
    unsigned minor=GET_COD_MINOR(cod);
    return GET_COD_MAJOR(cod)==COD_MAJOR_AUDIO &&
        (minor==COD_AUDIO_MINOR_HEADSET || minor==COD_AUDIO_MINOR_HANDS_FREE ||
         minor==COD_AUDIO_MINOR_HEADSET_HANDS_FREE || minor==COD_AUDIO_MINOR_HEADPHONES);
}

// Require a complete Bluetooth address in a present PnP instance. Do not
// match by name or fall back to a different accessory's battery.
static BOOL belongsTo(const WCHAR *instance, const WCHAR *address) {
    const WCHAR *p=instance;
    while ((p=wcsstr(p,address))!=NULL) {
        if (p>instance && (p[-1]==L'_' || p[-1]==L'&' || p[-1]==L'\\') &&
            (!p[12] || p[12]==L'_' || p[12]==L'&' || p[12]==L'\\')) return TRUE;
        p++;
    }
    return FALSE;
}

#include "sensors.h"

static int headsetBattery(ULONGLONG value) {
    if (!value) return HEADSET_UNKNOWN;
    static const DEVPROPKEY properties[]={
        // Bluetooth battery property exposed by some Windows drivers.
        {{0x104ea319,0x6ee2,0x4701,{0xbd,0x47,0x8d,0xdb,0xf4,0x25,0xbb,0xe5}},2},
        // System.Devices.BatteryLife
        {{0x49cd1f76,0x5626,0x4b17,{0xa4,0xe8,0x18,0xb4,0xaa,0x1a,0x22,0x13}},10}
    };
    WCHAR address[13];
    swprintf(address,13,L"%012llX",value & 0xffffffffffffULL);
    HDEVINFO set=SetupDiGetClassDevsW(NULL,L"BTHENUM",NULL,DIGCF_PRESENT|DIGCF_ALLCLASSES);
    if (set==INVALID_HANDLE_VALUE) return HEADSET_UNKNOWN;
    SP_DEVINFO_DATA node={0};
    node.cbSize=sizeof(node);
    int battery=HEADSET_UNKNOWN;
    for (DWORD i=0;SetupDiEnumDeviceInfo(set,i,&node);i++) {
        WCHAR id[512];
        if (!SetupDiGetDeviceInstanceIdW(set,&node,id,512,NULL)) continue;
        CharUpperBuffW(id,(DWORD)wcslen(id));
        if (!belongsTo(id,address)) continue;
        for (unsigned j=0;j<sizeof(properties)/sizeof(properties[0]);j++) {
            DEVPROPTYPE type;
            DWORD n=0,raw=0;
            if (SetupDiGetDevicePropertyW(set,&node,&properties[j],&type,(PBYTE)&raw,
                                         sizeof(raw),&n,0) && raw<=100 &&
                ((type==DEVPROP_TYPE_BYTE && n==1) || (type==DEVPROP_TYPE_UINT32 && n==4))) {
                battery=(int)raw;
                break;
            }
        }
        if (battery>=0) break;
    }
    SetupDiDestroyDeviceInfoList(set);
    return battery;
}

static int connectedHeadset(int parts[3],DWORD fields) {
    BLUETOOTH_DEVICE_SEARCH_PARAMS search={0};
    search.dwSize=sizeof(search);
    search.fReturnConnected=TRUE;
    search.fIssueInquiry=FALSE;
    BLUETOOTH_DEVICE_INFO info={0};
    info.dwSize=sizeof(info);
    HBLUETOOTH_DEVICE_FIND find=BluetoothFindFirstDevice(&search,&info);
    if (!find) return HEADSET_NONE;
    int battery=HEADSET_NONE;
    do {
        if (!info.fConnected || !isHeadset(info.ulClassofDevice)) continue;
        battery=headsetBattery(info.Address.ullLong);
        if(fields&AUDIO_FIELDS)inspectInterfaces(info.Address.ullLong,parts,fields);
        break;
    } while (BluetoothFindNextDevice(find,&info));
    BluetoothFindDeviceClose(find);
    SecureZeroMemory(&info,sizeof(info));
    return battery;
}

static Reading sampleReading(BOOL power,BOOL headset,DWORD fields,int display,int lock) {
    Reading data={0};
    data.headset=HEADSET_NONE;
    data.parts[0]=data.parts[1]=data.parts[2]=-1;
    data.uptime=data.idle=-1;
    data.screen=display;
    data.locked=lock;
    if(fields&SHOW_UPTIME)data.uptime=(int)(GetTickCount64()/1000);
    if(fields&SHOW_IDLE) {
        LASTINPUTINFO last={sizeof(last),0};
        if(GetLastInputInfo(&last))data.idle=(int)((DWORD)(GetTickCount()-last.dwTime)/1000);
    }
    SYSTEM_POWER_STATUS s;
    if ((power || (fields&POWER_FIELDS)) && GetSystemPowerStatus(&s)) {
        mapPower(&s,&data);
        if((fields&SHOW_FAST) && s.BatteryFlag!=255 && (s.BatteryFlag&8))
            data.fast=inspectInterfaces(0,NULL,fields);
    }
    if (headset || (fields&AUDIO_FIELDS)) data.headset=connectedHeadset(data.parts,fields);
    return data;
}

static void peerHeader(WCHAR *out,const Reading *r){
    int levels[]={wcschr(r->power,L';')?_wtoi(r->power):-1,
        !r->charge || !wcscmp(r->charge,L"battery")?0:!wcscmp(r->charge,L"charging")?1:
        !wcscmp(r->charge,L"full")?2:3,r->headset,r->parts[0],r->parts[1],r->parts[2],!!r->away};
    wcscpy(out,L"X-EchoDot-Peer: ");
    for(int i=0;i<7;i++){
        if(i)wcscat(out,L",");
        if(levels[i]<0 || levels[i]>100)wcscat(out,L"-");
        else {WCHAR n[8];swprintf(n,8,L"%d",levels[i]);wcscat(out,n);}
    }
    wcscat(out,L"\r\n");
}

// All strings below are fixed tokens or bounded integers. Keep the wire
// format independent from the labels used by the local UI.
static void detailsHeader(WCHAR *out,DWORD f,BOOL online,const Reading *r) {
    wcscpy(out,L"X-EchoDot-Details: v4");
    if(online && r) {
        WCHAR temp[48];
        if((f&SHOW_UPTIME) && r->uptime>=0 && r->uptime<=999999999) {
            swprintf(temp,48,L";uptime=%d",r->uptime);wcscat(out,temp);
        }
        if((f&SHOW_SCREEN) && r->screen>=0 && r->screen<=2)
            wcscat(out,r->screen==0?L";screen=off":r->screen==1?L";screen=on":L";screen=dim");
        if((f&SHOW_LOCK) && (r->locked==0 || r->locked==1))wcscat(out,r->locked?L";locked=1":L";locked=0");
        if((f&SHOW_IDLE) && r->idle>=0 && r->idle<=999999999) {
            swprintf(temp,48,L";idle=%d",r->idle);wcscat(out,temp);
        }
        const WCHAR *state=wcschr(r->power,L';');
        if((f&SHOW_CHARGE) && r->charge) {
            wcscat(out,L";charge=");wcscat(out,r->charge);
        }
        if((f&SHOW_FAST) && r->fast)wcscat(out,L";fast=1");
        if((f&SHOW_LOW) && state && _wtoi(r->power)<=20)wcscat(out,L";low=1");
        static const WCHAR *names[]={L"left",L"right",L"case"};
        for(int i=0;i<3;i++)if((f&(SHOW_LEFT<<i)) && r->parts[i]>=0 && r->parts[i]<=100) {
            swprintf(temp,48,L";%ls=%d",names[i],r->parts[i]);wcscat(out,temp);
        }
    }
    if(f&SHOW_SYNC)wcscat(out,L";sync=1");
    wcscat(out,L"\r\n");
}
