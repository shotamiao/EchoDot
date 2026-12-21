#pragma once
#include <winioctl.h>
#include <poclass.h>
#include <bluetoothleapis.h>

enum {
    SHOW_UPTIME=1, SHOW_SCREEN=2, SHOW_LOCK=4, SHOW_IDLE=8, SHOW_CHARGE=16,
    SHOW_FAST=32, SHOW_LOW=64, SHOW_LEFT=128, SHOW_RIGHT=256, SHOW_CASE=512,
    SHOW_SYNC=1024, ALL_FIELDS=2047,
    AUDIO_FIELDS=SHOW_LEFT|SHOW_RIGHT|SHOW_CASE, POWER_FIELDS=SHOW_CHARGE|SHOW_FAST|SHOW_LOW
};

// Rates are net battery flow, not charger specifications. Reject drivers
// reporting relative units. No serials, model names, or rates leave the PC.
static BOOL fastRate(LONG rate) { return rate>=45000 && rate<=1000000; }

static BOOL fastBattery(HANDLE h) {
    DWORD wait=0, tag=0, n=0;
    if (!DeviceIoControl(h,IOCTL_BATTERY_QUERY_TAG,&wait,sizeof(wait),&tag,sizeof(tag),&n,NULL)
        || n!=sizeof(tag) || !tag) return FALSE;
    BATTERY_QUERY_INFORMATION query={0};
    query.BatteryTag=tag;
    query.InformationLevel=BatteryInformation;
    BATTERY_INFORMATION info={0};
    if (!DeviceIoControl(h,IOCTL_BATTERY_QUERY_INFORMATION,&query,sizeof(query),&info,sizeof(info),&n,NULL)
        || n!=sizeof(info) || !(info.Capabilities&BATTERY_SYSTEM_BATTERY)
        || (info.Capabilities&BATTERY_CAPACITY_RELATIVE)) return FALSE;
    BATTERY_WAIT_STATUS request={0};
    request.BatteryTag=tag;
    BATTERY_STATUS result={0};
    return DeviceIoControl(h,IOCTL_BATTERY_QUERY_STATUS,&request,sizeof(request),&result,sizeof(result),&n,NULL)
        && n==sizeof(result) && (result.PowerState&BATTERY_CHARGING) && fastRate(result.Rate);
}

static int partByCode(unsigned code) {
    // Bluetooth SIG characteristic presentation format namespace 1.
    return code==0x010d?0:code==0x010e?1:-1;
}
static int partByText(const char *text) {
    static const char *labels[3][8]={
        {"left","left earbud","left bud","left ear","left battery","左耳","左耳机",NULL},
        {"right","right earbud","right bud","right ear","right battery","右耳","右耳机",NULL},
        {"case","charging case","case battery","charging case battery","充电盒","充电仓","耳机盒",NULL}
    };
    for (int i=0;i<3;i++) for (int j=0;labels[i][j];j++)
        if (!_stricmp(text,labels[i][j])) return i;
    return -1;
}

static BOOL shortUuid(BTH_LE_UUID value, USHORT id) {
    if(value.IsShortUuid)return value.Value.ShortUuid==id;
    const GUID standard={id,0,0x1000,{0x80,0,0,0x80,0x5f,0x9b,0x34,0xfb}};
    return !memcmp(&standard,&value.Value.LongUuid,sizeof(standard));
}

// Read only Battery Service descriptors on the peer already selected by
// connectedHeadset. A custom descriptor, instance order, or "external"
// battery is not evidence of a charging case.
static int batteryPart(HANDLE h,BTH_LE_GATT_CHARACTERISTIC *c) {
    BTH_LE_GATT_DESCRIPTOR desc[12];
    USHORT count=0;
    if (BluetoothGATTGetDescriptors(h,c,12,desc,&count,0)!=S_OK || count>12)return -1;
    int part=-1;
    for(USHORT k=0;k<count;k++) {
        BTH_LE_GATT_DESCRIPTOR *d=desc+k;
        if(d->DescriptorType!=CharacteristicFormat && d->DescriptorType!=CharacteristicUserDescription)continue;
        union { BTH_LE_GATT_DESCRIPTOR_VALUE value; BYTE buffer[512]; } tmp={0};
        USHORT n=0;
        if (BluetoothGATTGetDescriptorValue(h,d,sizeof(tmp),&tmp.value,&n,0)!=S_OK || n>sizeof(tmp))continue;
        int candidate=-1;
        if (d->DescriptorType==CharacteristicFormat && tmp.value.CharacteristicFormat.NameSpace==1) {
            BTH_LE_UUID code=tmp.value.CharacteristicFormat.Description;
            if(code.IsShortUuid)candidate=partByCode(code.Value.ShortUuid);
        } else if (d->DescriptorType==CharacteristicUserDescription && tmp.value.DataSize>0 &&
                   tmp.value.DataSize<64 && !memchr(tmp.value.Data,0,tmp.value.DataSize)) {
            char label[64]={0};
            memcpy(label,tmp.value.Data,tmp.value.DataSize);
            candidate=partByText(label);
        }
        if(candidate>=0 && part>=0 && candidate!=part)return -1;
        if(candidate>=0)part=candidate;
    }
    return part;
}

static void batteryParts(HANDLE h,int parts[3],DWORD fields) {
    BTH_LE_GATT_SERVICE services[48];
    USHORT count=0;
    if(BluetoothGATTGetServices(h,48,services,&count,0)!=S_OK || count>48)return;
    for(USHORT i=0;i<count;i++) {
        if(!shortUuid(services[i].ServiceUuid,0x180f))continue;
        BTH_LE_GATT_CHARACTERISTIC chars[16];
        USHORT size=0;
        if(BluetoothGATTGetCharacteristics(h,services+i,16,chars,&size,0)!=S_OK || size>16)continue;
        for(USHORT j=0;j<size;j++) {
            if(!chars[j].IsReadable || !shortUuid(chars[j].CharacteristicUuid,0x2a19))continue;
            int part=batteryPart(h,chars+j);
            if(part<0 || !(fields&(SHOW_LEFT<<part)))continue;
            union { BTH_LE_GATT_CHARACTERISTIC_VALUE value; BYTE bytes[32]; } sample={0};
            USHORT n=0;
            if(BluetoothGATTGetCharacteristicValue(h,chars+j,sizeof(sample),&sample.value,&n,0)==S_OK
               && sample.value.DataSize==1 && sample.value.Data[0]<=100)
                parts[part]=parts[part]==-1?sample.value.Data[0]:-2;
        }
    }
}

// Enumerating present interfaces does not scan for nearby Bluetooth devices.
// The optional Bluetooth path is restricted to the selected connected headset.
static BOOL inspectInterfaces(ULONGLONG address, int parts[3],DWORD fields) {
    static const GUID battery={0x72631e54,0x78a4,0x11d0,{0xbc,0xf7,0,0xaa,0,0xb7,0xb3,0x2a}};
    static const GUID ble={0x781aee18,0x7733,0x4ce4,{0xad,0xd0,0x91,0xf4,0x1c,0x67,0xb5,0x92}};
    const GUID *type=parts?&ble:&battery;
    WCHAR match[13];
    if(parts) {
        if(!address)return FALSE;
        swprintf(match,13,L"%012llX",address&0xffffffffffffULL);
    }
    BOOL fast=FALSE;
    HDEVINFO set=SetupDiGetClassDevsW(type,NULL,NULL,DIGCF_DEVICEINTERFACE|DIGCF_PRESENT);
    if(set==INVALID_HANDLE_VALUE)return FALSE;
    SP_DEVICE_INTERFACE_DATA iface={0};
    iface.cbSize=sizeof(iface);
    for(DWORD i=0;i<128 && SetupDiEnumDeviceInterfaces(set,NULL,type,i,&iface);i++) {
        union { SP_DEVICE_INTERFACE_DETAIL_DATA_W data; BYTE buf[2048]; } path={0};
        SP_DEVINFO_DATA node={0};
        node.cbSize=sizeof(node);
        path.data.cbSize=sizeof(path.data);
        if(!SetupDiGetDeviceInterfaceDetailW(set,&iface,&path.data,sizeof(path),NULL,&node))continue;
        if(parts) {
            WCHAR id[512];
            if(!SetupDiGetDeviceInstanceIdW(set,&node,id,512,NULL))continue;
            CharUpperBuffW(id,(DWORD)wcslen(id));
            if(!belongsTo(id,match))continue;
        }
        HANDLE h=CreateFileW(path.data.DevicePath,GENERIC_READ,FILE_SHARE_READ|FILE_SHARE_WRITE,
                             NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL);
        if(h==INVALID_HANDLE_VALUE)continue;
        if(parts)batteryParts(h,parts,fields);
        else fast=fastBattery(h);
        CloseHandle(h);
        if(fast || parts)break;
    }
    SetupDiDestroyDeviceInfoList(set);
    return fast;
}
