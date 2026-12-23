#define ECHODOT_JOURNAL_TEST
#define wWinMain UnusedMain
#include "../windows/app.c"
#undef wWinMain
int main(void){
    instance=GetModuleHandleW(NULL);
    if(FAILED(CoInitializeEx(NULL,COINIT_APARTMENTTHREADED))||!lifeOpen(L":memory:"))return 1;
    HWND h=CreateDialogW(instance,MAKEINTRESOURCEW(ST_DIALOG),NULL,studioDialog);
    if(!h||IsWindowVisible(h))return 2;
    BOOL ran=FALSE,pass=FALSE;
    ULONGLONG until=GetTickCount64()+9500;
    while(GetTickCount64()<until){
        MSG m;
        while(PeekMessageW(&m,NULL,0,0,PM_REMOVE)){TranslateMessage(&m);DispatchMessageW(&m);}
        if(stView&&stLoaded&&!ran){
            ran=TRUE;
            ICoreWebView2_ExecuteScript(stView,
                L"let poll=setInterval(async()=>{if(!document.querySelector('.grid button'))return;clearInterval(poll);"
                L"await rpc('insert',uuid(),1,'测试','中文正文',today(),'');"
                L"await rpc('pin',uuid(),'已选');let memory=await rpc('memory');if(memory[0][1]!=='已选')return;"
                L"await rpc('config','chat','https://example.com/v1/chat/completions','example','only-a-temporary-test');"
                L"if((await rpc('public'))[0].join().includes('temporary'))return;"
                L"await go('ai');await go('habit');await go('review');"
                L"if((await rpc('month',today(),today()))[0][1]==='1')await rpc('insert',uuid(),2,'passed','','','');},120)",NULL);
        }
        if(lifeNumber("count",0,NULL)==3){pass=TRUE;break;}
        Sleep(15);
    }
    printf("controller=%d navigated=%d records=%d provider=%d\n",stView!=NULL,stLoaded,lifeNumber("count",0,NULL),lifeNumber("SELECT count(*) FROM studio_keys",0,NULL));
    DestroyWindow(h);lifeClose();CoUninitialize();
    return pass?0:3;
}
