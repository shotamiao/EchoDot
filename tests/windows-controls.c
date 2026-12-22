// Exercise the native controls in an isolated, hidden dialog. The main dialog never
// calls the production procedure, loads a profile, or starts the tray app.
#define wWinMain EchoDotUnusedMain
#include "../windows/app.c"
#undef wWinMain

static INT_PTR CALLBACK inert(HWND h,UINT m,WPARAM w,LPARAM l) {
    if(m==WM_CTLCOLOREDIT || m==WM_CTLCOLORSTATIC)return dialog(h,m,w,l);
    return FALSE;
}

static const struct { int id; DWORD flag; const WCHAR *attribute; } fields[]={
    {ID_UPTIME,SHOW_UPTIME,L"uptime=61"}, {ID_SCREEN,SHOW_SCREEN,L"screen=off"},
    {ID_LOCK,SHOW_LOCK,L"locked=1"}, {ID_IDLE,SHOW_IDLE,L"idle=29"},
    {ID_CHARGE,SHOW_CHARGE,L"charge=charging"}, {ID_FAST,SHOW_FAST,L"fast=1"},
    {ID_LOW,SHOW_LOW,L"low=1"}, {ID_LEFT,SHOW_LEFT,L"left=0"},
    {ID_RIGHT,SHOW_RIGHT,L"right=93"}, {ID_CASE,SHOW_CASE,L"case=50"},
    {ID_LAST_SYNC,SHOW_SYNC,L"sync=1"}
};
#define VERIFY(expr) do{if(!(expr)){fprintf(stderr,"control check failed on line %d\n",__LINE__);return 1;}}while(0)
static int checkControls(void) {
    instance=GetModuleHandleW(NULL);
    INITCOMMONCONTROLSEX init={sizeof(init),ICC_STANDARD_CLASSES};
    InitCommonControlsEx(&init);
    window=CreateDialogW(instance,MAKEINTRESOURCEW(ID_DIALOG),NULL,inert);
    VERIFY(window && !IsWindowVisible(window) && GetDlgItem(window,ID_PUBLIC));
    VERIFY(!device.fields && !device.enabled && !device.host[0]);
    VERIFY((GetWindowLongW(GetDlgItem(window,ID_KEY),GWL_STYLE)&ES_PASSWORD)!=0);
    localReset(&view.book);
    view.record=TRUE;
    view.range=7;
    view.theme=1;
    view.book.day=localDay();
    view.connected=-1;
    updateChecks();
    initUI();
    VERIFY(ui.ready && ui.width>0 && ui.height>0);
    VERIFY(ui.items[ID_KEY].w==0 && ui.items[ID_CHART].w>0);
    VERIFY(IsDlgButtonChecked(window,ID_RECORD)==BST_CHECKED);
    VERIFY(!IsWindowEnabled(GetDlgItem(window,ID_NEXT)));
    chooseDay(29);
    VERIFY(view.age==6 && !IsWindowEnabled(GetDlgItem(window,ID_PREVIOUS)));
    view.range=30;
    chartHit(px(40));
    VERIFY(view.age==29);
    chartHit(px(436));
    VERIFY(view.age==0);
    SendDlgItemMessageW(window,ID_CHART,WM_KEYDOWN,VK_LEFT,0);
    VERIFY(view.age==1);
    layout(1,FALSE);
    VERIFY(ui.items[ID_CHART].w==0 && ui.items[ID_SHARE].w>0);
    VERIFY(!device.shareApp && !device.sharePower && !device.shareHeadset);
    Reading reading={0};
    reading.uptime=61; reading.idle=29; reading.locked=1; reading.screen=0;
    reading.parts[0]=0; reading.parts[1]=93; reading.parts[2]=50;
    SYSTEM_POWER_STATUS power={0};power.BatteryLifePercent=20;power.BatteryFlag=8;
    mapPower(&power,&reading);reading.fast=TRUE;
    for(int choice=0;choice<11;choice++) {
        for(int k=0;k<11;k++){
            int id=fields[k].id;
            VERIFY(GetDlgItem(window,id) && ui.items[id].w>0);
            VERIFY(IsDlgButtonChecked(window,id)==BST_UNCHECKED);
        }
        int id=fields[choice].id;
        CheckDlgButton(window,id,BST_CHECKED);
        VERIFY(dialog(window,WM_COMMAND,id,0));
        VERIFY(device.fields==fields[choice].flag);
        WCHAR actual[256],expected[256];
        detailsHeader(actual,device.fields,TRUE,&reading);
        swprintf(expected,256,L"X-EchoDot-Details: v4;%ls\r\n",fields[choice].attribute);
        VERIFY(!wcscmp(actual,expected));
        detailsHeader(actual,device.fields,FALSE,&reading);
        VERIFY(!wcscmp(actual,device.fields==SHOW_SYNC?expected:L"X-EchoDot-Details: v4\r\n"));
        CheckDlgButton(window,id,BST_UNCHECKED);
        VERIFY(dialog(window,WM_COMMAND,id,0) && !device.fields);
    }
    VERIFY(!device.fields && !busy && !device.host[0]);
    layout(2,FALSE);
    VERIFY(ui.items[ID_KEY].w>0 && ui.items[ID_UPTIME].w==0);
    VERIFY(GetWindowTextLengthW(GetDlgItem(window,ID_KEY))==0);
    SetDlgItemTextW(window,ID_HOST,L"https://status.example.com");
    SetDlgItemTextW(window,ID_KEY,L"example");
    layout(0,FALSE);layout(2,FALSE);
    VERIFY(GetWindowTextLengthW(GetDlgItem(window,ID_KEY))==7);
    VERIFY(!device.enabled && !device.host[0]);
    SetDlgItemTextW(window,ID_HOST,L"");SetDlgItemTextW(window,ID_KEY,L"");
    layout(3,FALSE);
    VERIFY(ui.items[ID_PEER_KEY].w && !ui.items[ID_KEY].w);
    VERIFY(GetWindowLongW(GetDlgItem(window,ID_PEER_KEY),GWL_STYLE)&ES_PASSWORD);
    WCHAR valid[]=L"ED5\n电脑\twindows\t在线\t75%\t55\n手机\tandroid\t未连接\t暂无实时读数\t0";
    WCHAR invalid[]=L"ED5\n手机\tandroid\t暂离\t32%\t61";
    VERIFY(!decodePeers(invalid,&snapshot));
    VERIFY(decodePeers(valid,&snapshot) && snapshot.count==2 && snapshot.seconds==55);
    SetDlgItemTextW(window,ID_PEER_KEY,L"example");
    clearPeers();
    VERIFY(!snapshot.count && !GetWindowTextLengthW(GetDlgItem(window,ID_PEER_KEY)));
    HDC dc=GetDC(window);
    for(int pass=0;pass<2;pass++){
        palette(pass);view.theme=pass?2:1;
        for(int page=0;page<4;page++){
            layout(page,FALSE);
            renderTo(dc,0,0,ui.width,ui.height);
            VERIFY(!ui.dirty && ui.bitmap);
            VERIFY(GetPixel(ui.buffer,10,10)!=CLR_INVALID);
            VERIFY(GetPixel(ui.buffer,10,10)!=GetPixel(ui.buffer,ui.width/2,ui.height/2));
        }
    }
    ReleaseDC(window,dc);
    return 0;
}
#ifndef ECHODOT_CAPTURE
int wmain(void){
    GdiplusStartupInput opts={0};opts.GdiplusVersion=1;
    ULONG_PTR token=0;
    VERIFY(GdiplusStartup(&token,&opts,NULL)==Ok);
    int result=checkControls();
    releaseUI();
    if(window)DestroyWindow(window);
    GdiplusShutdown(token);
    if(!result)puts("passed");
    return result;
}
#endif
