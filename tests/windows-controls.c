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
    VERIFY(GetDlgItem(window,ID_LIFE));
    VERIFY(lifeOpen(L":memory:"));
    const WCHAR *entry[]={L"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",L"0",L"本机",L"测试\n原文",L"2026-08-15",L"",L"",L"",L"0",L""};
    VERIFY(lifeWrite("save",10,entry));
    void *row=lifeQuery("one",1,entry);
    VERIFY(row && ls.step(row)==100 && !wcscmp(ls.col(row,3),entry[3]));
    ls.finish(row);
    FILE *lifeFile=tmpfile();
    VERIFY(lifeFile && lifeBackup(lifeFile));
    rewind(lifeFile);
    VERIFY(lifeWrite("delete",1,entry) && lifeRestore(lifeFile));
    fclose(lifeFile);
    row=lifeQuery("one",1,entry);
    VERIFY(row && ls.step(row)==100 && !wcscmp(ls.col(row,3),entry[3]));
    ls.finish(row);
    HWND journal=CreateDialogW(instance,MAKEINTRESOURCEW(LIFE_DIALOG),window,lifeProc);
    VERIFY(journal && lp && !IsWindowVisible(journal));
    SendMessageW(journal,WM_COMMAND,LIFE_NAV+2,0);
    VERIFY(lp->tab==2 && lp->kind==1 && !lp->details);
    SendMessageW(journal,WM_COMMAND,LIFE_DETAILS,0);
    VERIFY(lp->details && (GetWindowLongW(GetDlgItem(journal,L_DATE),GWL_STYLE)&WS_VISIBLE));
    lifeSend(L_BODY,EM_REPLACESEL,TRUE,(LPARAM)L"离线日记");
    VERIFY(lp->dirty);
    SendMessageW(journal,WM_COMMAND,L_SAVE,0);
    VERIFY(lp->count==1 && lp->edit && !lp->dirty && !wcscmp(lp->cards[0].title,L"离线日记"));
    SendMessageW(journal,WM_COMMAND,L_ADD,0);
    VERIFY(!lp->edit && !GetWindowTextLengthW(GetDlgItem(journal,L_BODY)));
    DestroyWindow(journal);lifeClose();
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
    layout(4,FALSE);VERIFY(ui.items[ID_FLOAT].w && ui.items[ID_CHECK_UPDATE].w);
    VERIFY(!ui.items[ID_PEER_KEY].w && !ui.items[ID_KEY].w);
    VERIFY(defaultPortrait && !customPortrait && ui.items[ID_PICK_ICON].w);
    VERIFY(!ui.items[ID_APPLY_ICON].w && !IsWindowEnabled(GetDlgItem(window,ID_DEFAULT_ICON)));
    for(int i=0;i<5;i++){
        VERIFY(ui.items[ID_FACE_SUZU+i].w && faceBitmap(i));
        VERIFY(previewFace(i) && previewPortrait && previewIndex==i && !customPortrait);
    }
    layout(0,FALSE);VERIFY(!previewPortrait && activeIndex==0);
    layout(4,FALSE);
    previewPortrait=cropPortrait(defaultPortrait);
    VERIFY(previewPortrait && !customPortrait);
    BYTE pixels[PORTRAIT_BYTES];
    VERIFY(portraitPixels(previewPortrait,pixels,FALSE));
    GpBitmap *copy=portraitFromPixels(pixels);
    VERIFY(copy);
    ARGB a=0,b=0;
    VERIFY(GdipBitmapGetPixel(copy,25,70,&a)==Ok && GdipBitmapGetPixel(previewPortrait,25,70,&b)==Ok);
    VERIFY(a==b && (a>>24)==255);
    GdipDisposeImage((GpImage*)copy);
    layout(4,FALSE);VERIFY(ui.items[ID_APPLY_ICON].w && !ui.items[ID_PICK_ICON].w);
    layout(0,FALSE);VERIFY(!previewPortrait && !customPortrait);
    layout(4,FALSE);
    Release rel={0};
    #define RELEASE_SAMPLE(tag) "{\"tag_name\":\"" tag "\",\"draft\":false,\"prerelease\":false,\"assets\":[{\"name\":\"EchoDot.exe\",\"uploader\":{\"id\":1},\"size\":3,\"digest\":\"sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\",\"browser_download_url\":\"https://github.com/shotamiao/EchoDot/releases/download/" tag "/EchoDot.exe\"}]}"
    VERIFY(metadata(RELEASE_SAMPLE("v0.11"),&rel)==0);
    const char info[]=RELEASE_SAMPLE(TEST_NEXT_TAG);
    #undef RELEASE_SAMPLE
    VERIFY(metadata(info,&rel)==1 && rel.size==3 && fileMatches((BYTE*)"abc",3,rel.sha));
    VERIFY(!fileMatches((BYTE*)"ABC",3,rel.sha));
    VERIFY(metadata("{}", &rel)<0);
    WNDCLASSW wc={0};wc.lpfnWndProc=deskProc;wc.hInstance=instance;wc.lpszClassName=L"EchoDotTestDesk";
    VERIFY(RegisterClassW(&wc));
    HWND small=CreateWindowExW(WS_EX_TOOLWINDOW|WS_EX_TOPMOST|WS_EX_NOACTIVATE,wc.lpszClassName,L"",WS_POPUP,0,0,298,88,NULL,NULL,instance,NULL);
    VERIFY(small);resizeDesk(small);
    VERIFY(GetWindowLongW(small,GWL_EXSTYLE)&WS_EX_TOPMOST);
    SendMessageW(small,WM_PAINT,0,0);
    DestroyWindow(small);
    HDC dc=GetDC(window);
    for(int pass=0;pass<2;pass++){
        palette(pass);view.theme=pass?2:1;
        for(int page=0;page<5;page++){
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
