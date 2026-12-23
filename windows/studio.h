#include <WebView2.h>
#include "studio-data.h"
static ICoreWebView2Controller *stController;
static ICoreWebView2 *stView;
static BOOL stLoaded;
static void stSend(const WCHAR *data){
    if(stView)ICoreWebView2_PostWebMessageAsString(stView,data);
}
static void stBounds(void){
    RECT r;
    if(stController&&GetClientRect(stWindow,&r))ICoreWebView2Controller_put_Bounds(stController,r);
}
static void stError(void){
#ifdef ECHODOT_JOURNAL_TEST
    fprintf(stderr,"startup error\n");
#endif
    if(dashMode && stWindow){PostMessageW(stWindow,DASH_ROUTE,6,0);return;}
    if(stWindow)SetDlgItemTextW(stWindow,100,L"无法打开小铃手帐。请确认系统已安装 Microsoft Edge WebView2 运行时。");
}
// Callbacks carry a window generation. Late creation callbacks cannot attach
// to another life window. The offline document never registers host objects.
#define ST_CB(N,T,A,B) \
 typedef struct {T iface;LONG refs;ULONG epoch;} N##Callback; \
 static HRESULT WINAPI N##Query(T *self,REFIID iid,void **out){ \
   if(!out){return E_POINTER;} *out=NULL; \
   if(!IsEqualIID(iid,&IID_IUnknown)&&!IsEqualIID(iid,&IID_##T))return E_NOINTERFACE; \
   *out=self;self->lpVtbl->AddRef(self);return S_OK;} \
 static ULONG WINAPI N##Add(T *self){return InterlockedIncrement(&((N##Callback*)self)->refs);} \
 static ULONG WINAPI N##Release(T *self){LONG n=InterlockedDecrement(&((N##Callback*)self)->refs);if(!n)free(self);return n;} \
 static HRESULT WINAPI N##Invoke(T*,A,B); \
 static T##Vtbl N##Table={N##Query,N##Add,N##Release,N##Invoke}; \
 static T *N##New(void){N##Callback *cb=calloc(1,sizeof *cb);if(cb){cb->iface.lpVtbl=&N##Table;cb->refs=1;cb->epoch=stEpoch;}return (T*)cb;} \
 static HRESULT WINAPI N##Invoke(T *self,A a,B b)
ST_CB(stMsg,ICoreWebView2WebMessageReceivedEventHandler,ICoreWebView2*,ICoreWebView2WebMessageReceivedEventArgs*){
    if(!stWindow||((stMsgCallback*)self)->epoch!=stEpoch||a!=stView)return S_OK;
    LPWSTR origin=NULL,data=NULL;
    if(SUCCEEDED(ICoreWebView2WebMessageReceivedEventArgs_get_Source(b,&origin))&&origin&&!wcscmp(origin,L"about:blank")&&
       SUCCEEDED(ICoreWebView2WebMessageReceivedEventArgs_TryGetWebMessageAsString(b,&data))&&data)stMessage(data);
    CoTaskMemFree(origin);CoTaskMemFree(data);return S_OK;
}
ST_CB(stNav,ICoreWebView2NavigationStartingEventHandler,ICoreWebView2*,ICoreWebView2NavigationStartingEventArgs*){
    LPWSTR url=NULL;
    if(!stWindow||((stNavCallback*)self)->epoch!=stEpoch||a!=stView||stLoaded||
       FAILED(ICoreWebView2NavigationStartingEventArgs_get_Uri(b,&url))||!url||(wcscmp(url,L"about:blank")&&wcsncmp(url,L"data:text/html;charset=utf-8;base64,",36)))
        ICoreWebView2NavigationStartingEventArgs_put_Cancel(b,TRUE);
    else stLoaded=TRUE;
    CoTaskMemFree(url);return S_OK;
}
ST_CB(stPopup,ICoreWebView2NewWindowRequestedEventHandler,ICoreWebView2*,ICoreWebView2NewWindowRequestedEventArgs*){
    (void)self;(void)a;ICoreWebView2NewWindowRequestedEventArgs_put_Handled(b,TRUE);return S_OK;
}
#define ST_REGISTER(Event,N,T) do {T *handler=N##New();if(!handler)goto failed; \
    HRESULT hr=ICoreWebView2_add_##Event(stView,handler,&token);handler->lpVtbl->Release(handler);if(FAILED(hr))goto failed;}while(0)
ST_CB(stReady,ICoreWebView2CreateCoreWebView2ControllerCompletedHandler,HRESULT,ICoreWebView2Controller*){
    if(!stWindow||((stReadyCallback*)self)->epoch!=stEpoch)return S_OK;
    if(FAILED(a)||!b)goto failed;
    stController=b;ICoreWebView2Controller_AddRef(b);
    if(FAILED(ICoreWebView2Controller_get_CoreWebView2(b,&stView)))goto failed;
    ICoreWebView2Settings *prefs=NULL;
    if(FAILED(ICoreWebView2_get_Settings(stView,&prefs)))goto failed;
    ICoreWebView2Settings_put_AreDevToolsEnabled(prefs,FALSE);
    ICoreWebView2Settings_put_AreDefaultContextMenusEnabled(prefs,FALSE);
    ICoreWebView2Settings_put_AreHostObjectsAllowed(prefs,FALSE);
    ICoreWebView2Settings_put_AreDefaultScriptDialogsEnabled(prefs,FALSE);
    ICoreWebView2Settings_put_IsStatusBarEnabled(prefs,FALSE);
    ICoreWebView2Settings4 *privacy=NULL;
    if(SUCCEEDED(ICoreWebView2Settings_QueryInterface(prefs,&IID_ICoreWebView2Settings4,(void**)&privacy))){
        ICoreWebView2Settings4_put_IsPasswordAutosaveEnabled(privacy,FALSE);
        ICoreWebView2Settings4_put_IsGeneralAutofillEnabled(privacy,FALSE);
        ICoreWebView2Settings4_Release(privacy);
    }
    ICoreWebView2Settings_Release(prefs);
    EventRegistrationToken token;
    ST_REGISTER(NavigationStarting,stNav,ICoreWebView2NavigationStartingEventHandler);
    ST_REGISTER(NewWindowRequested,stPopup,ICoreWebView2NewWindowRequestedEventHandler);
    ST_REGISTER(WebMessageReceived,stMsg,ICoreWebView2WebMessageReceivedEventHandler);
    HRSRC r=FindResourceW(instance,MAKEINTRESOURCEW(dashMode?DASH_HTML:ST_HTML),RT_RCDATA);
    DWORD len=r?SizeofResource(instance,r):0;
    void *bytes=len?LockResource(LoadResource(instance,r)):NULL;
    char *doc=bytes?calloc(len+1,1):NULL;if(!doc)goto failed;
    memcpy(doc,bytes,len);WCHAR *page=stWide(doc);free(doc);if(!page)goto failed;
    stBounds();
    HRESULT hr=ICoreWebView2_NavigateToString(stView,page);free(page);
    if(FAILED(hr))goto failed;
    ShowWindow(GetDlgItem(stWindow,100),SW_HIDE);
    ICoreWebView2Controller_put_IsVisible(b,TRUE);
    ICoreWebView2Controller_MoveFocus(b,COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
    return S_OK;
failed:stError();return S_OK;
}
ST_CB(stCreated,ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler,HRESULT,ICoreWebView2Environment*){
    if(!stWindow||((stCreatedCallback*)self)->epoch!=stEpoch)return S_OK;
    ICoreWebView2CreateCoreWebView2ControllerCompletedHandler *handler=stReadyNew();
    if(!handler||FAILED(a)||!b||FAILED(ICoreWebView2Environment_CreateCoreWebView2Controller(b,stWindow,handler)))stError();
    if(handler)handler->lpVtbl->Release(handler);
    return S_OK;
}
#undef ST_REGISTER
#undef ST_CB
// Use only the byte-for-byte identical signed loader embedded during build.
static HMODULE stLoader(const WCHAR *dir){
    static HMODULE module;
    if(module)return module;
    WCHAR path[MAX_PATH];swprintf(path,MAX_PATH,L"%ls\\WebView2Loader-2903.dll",dir);
    HRSRC r=FindResourceW(instance,MAKEINTRESOURCEW(ST_LOADER),RT_RCDATA);
    DWORD len=r?SizeofResource(instance,r):0,n=0;
    BYTE *bytes=len?LockResource(LoadResource(instance,r)):NULL;
    if(!bytes)return NULL;
    HANDLE f=CreateFileW(path,GENERIC_WRITE,0,NULL,CREATE_NEW,FILE_ATTRIBUTE_NORMAL,NULL);
    if(f!=INVALID_HANDLE_VALUE){
        BOOL ok=WriteFile(f,bytes,len,&n,NULL);CloseHandle(f);
        if(!ok||n!=len)return NULL;
    }
    f=CreateFileW(path,GENERIC_READ,FILE_SHARE_READ,NULL,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,NULL);
    if(f==INVALID_HANDLE_VALUE)return NULL;
    BYTE *copy=malloc(len);
    if(copy&&GetFileSize(f,NULL)==len&&ReadFile(f,copy,len,&n,NULL)&&n==len&&!memcmp(copy,bytes,len))
        module=LoadLibraryExW(path,NULL,LOAD_LIBRARY_SEARCH_SYSTEM32|LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR);
    free(copy);CloseHandle(f);return module;
}
static BOOL stStart(void){
    WCHAR base[MAX_PATH],dir[MAX_PATH],profile[MAX_PATH];
#ifdef ECHODOT_JOURNAL_TEST
    if(!GetCurrentDirectoryW(MAX_PATH,base)||wcslen(base)>MAX_PATH-85)return FALSE;
#else
    if(FAILED(SHGetFolderPathW(NULL,CSIDL_LOCAL_APPDATA,NULL,SHGFP_TYPE_CURRENT,base))||wcslen(base)>MAX_PATH-85)return FALSE;
#endif
    swprintf(dir,MAX_PATH,L"%ls\\%ls",base,APP_CONFIG);
    if(!CreateDirectoryW(dir,NULL)&&GetLastError()!=ERROR_ALREADY_EXISTS)return FALSE;
    swprintf(profile,MAX_PATH,L"%ls\\JournalView",dir);
    HMODULE loader=stLoader(dir);if(!loader)return FALSE;
    FARPROC proc=GetProcAddress(loader,"CreateCoreWebView2EnvironmentWithOptions");
    if(!proc)return FALSE;
    HRESULT (STDAPICALLTYPE *create)(PCWSTR,PCWSTR,ICoreWebView2EnvironmentOptions*,ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler*);
    memcpy(&create,&proc,sizeof proc);
    ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *handler=stCreatedNew();
    if(!handler)return FALSE;
    HRESULT hr=create(NULL,profile,NULL,handler);
    handler->lpVtbl->Release(handler);return SUCCEEDED(hr);
}
static INT_PTR CALLBACK studioDialog(HWND h,UINT msg,WPARAM w,LPARAM l){
    switch(msg){
    case WM_INITDIALOG:{
        dashMode=(l==DASH_HTML);
        if(dashMode){
            SetWindowTextW(h,L"回响 EchoDot  ·  今天与陪伴");
            SetDlgItemTextW(h,100,L"正在打开本机空间…");
            SendMessageW(h,WM_SETICON,ICON_BIG,(LPARAM)LoadIconW(instance,MAKEINTRESOURCEW(ID_ICON)));
        }
        stEpoch++;stWindow=h;stLoaded=FALSE;*stEntry=0;
        RECT work={0};SystemParametersInfoW(SPI_GETWORKAREA,0,&work,0);
        int width=min(work.right-work.left,MulDiv(dashMode?1320:1070,GetDpiForWindow(h),96));
        int height=min(work.bottom-work.top,MulDiv(dashMode?920:770,GetDpiForWindow(h),96));
        SetWindowPos(h,NULL,work.left+(work.right-work.left-width)/2,work.top+(work.bottom-work.top-height)/2,width,height,SWP_NOZORDER);
        if(!stStart())stError();
        return TRUE;
    }
    case WM_SIZE:stBounds();return TRUE;
    case WM_GETMINMAXINFO:((MINMAXINFO*)l)->ptMinTrackSize=(POINT){365,430};return TRUE;
    case ST_PART:{
        WCHAR *text=(WCHAR*)l;
        if(w==stEpoch)stSend(text);
        stZero(text,wcslen(text)*sizeof(WCHAR));return TRUE;
    }
    case ST_REPLY:{
        StRequest *job=(StRequest*)l;
        if(job==stCurrent)stCurrent=NULL;
        if(w==stEpoch){if(job->response)stSend(job->response);else stRespond(job->id,"network");}
        stFree(job);return TRUE;
    }
    case DASH_ROUTE:if(dashMode)EndDialog(h,(INT_PTR)w);return TRUE;
    case WM_CLOSE:EndDialog(h,0);return TRUE;
    case WM_COMMAND:if(LOWORD(w)==IDCANCEL){EndDialog(h,0);return TRUE;}break;
    case WM_DESTROY:
        stCancel();dashMode=FALSE;stWindow=NULL;stEpoch++;
        if(stController)ICoreWebView2Controller_Close(stController);
        if(stView)ICoreWebView2_Release(stView);
        if(stController)ICoreWebView2Controller_Release(stController);
        stController=NULL;stView=NULL;return TRUE;
    }
    return FALSE;
}
