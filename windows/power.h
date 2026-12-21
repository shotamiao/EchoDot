#pragma once
#include <windows.h>
#include <bluetoothapis.h>
#include <setupapi.h>
#include <devpropdef.h>
#include <wchar.h>
#include <stdio.h>

// No local address, model or Bluetooth friendly name is part of a reading.
enum { HEADSET_NONE=-2, HEADSET_UNKNOWN=-1 };
typedef struct { WCHAR power[24]; int headset; } Reading;

static void mapPower(const SYSTEM_POWER_STATUS *s, Reading *out) {
    out->power[0]=0;
    if (s->BatteryFlag!=255 && (s->BatteryFlag & 128)) {
        if (s->ACLineStatus==1) wcscpy(out->power,L"ac");
        return;
    }
    if (s->BatteryLifePercent>100) return;
    BOOL charging=s->BatteryFlag!=255 && (s->BatteryFlag & 8);
    const WCHAR *state=charging ? L"charging" : s->ACLineStatus==0 ? L"battery" :
        s->ACLineStatus!=1 ? L"unknown" : s->BatteryLifePercent==100 ? L"full" : L"plugged";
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

static int connectedHeadset(void) {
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
        if (battery>=0) break;
    } while (BluetoothFindNextDevice(find,&info));
    BluetoothFindDeviceClose(find);
    SecureZeroMemory(&info,sizeof(info));
    return battery;
}

static Reading sampleReading(BOOL power, BOOL headset) {
    Reading data={{0},HEADSET_NONE};
    SYSTEM_POWER_STATUS s;
    if (power && GetSystemPowerStatus(&s)) mapPower(&s,&data);
    if (headset) data.headset=connectedHeadset();
    return data;
}
