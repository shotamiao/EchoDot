#define ECHODOT_JOURNAL_TEST
#define ECHODOT_DASH_DISK_TEST
#define wWinMain UnusedMain
#include "../windows/app.c"
#undef wWinMain
int main(int argc,char **argv){
    BOOL reopen=argc==2&&!strcmp(argv[1],"reopen");
    instance=GetModuleHandleW(NULL);
    if(FAILED(CoInitializeEx(NULL,COINIT_APARTMENTTHREADED))||!lifeOpen(L"fixture-life.db"))return 1;
    HWND h=CreateDialogParamW(instance,MAKEINTRESOURCEW(ST_DIALOG),NULL,studioDialog,DASH_HTML);
    if(!h||IsWindowVisible(h))return 2;
    BOOL ran=FALSE,pass=FALSE;
    int target=reopen?3:5;
    ULONGLONG until=GetTickCount64()+18000;
    while(GetTickCount64()<until){
        MSG m;
        while(PeekMessageW(&m,NULL,0,0,PM_REMOVE)){TranslateMessage(&m);DispatchMessageW(&m);}
        if(stView&&stLoaded&&!ran&&lifeNumber("SELECT count(*) FROM sqlite_temp_master WHERE name='ready'",0,NULL)==1){
            ran=TRUE;
            ICoreWebView2_ExecuteScript(stView,reopen?
              L"(async()=>{await switchPage('chat');const m=await allMemory();"
              L"if(m.length!==1||m[0].value.text!=='模拟偏好'||turns.length!==2||turns[0].reply!=='模拟回答')return;"
              L"if(prefs.name!=='测试助手')return;"
              L"await connection();if(val('service')!=='qwen'||val('model')!=='qwen-plus'||val('secret'))return;"
              L"const [cfg]=await rpc('public');if(cfg.length!==4||cfg[3]!=='1'||cfg[1]!=='https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions')return;"
              L"const profiles=await rpc('profiles');if(profiles.length!==2||profiles.some(r=>r.length!==7||r.includes('test-fixture-only')))return;"
              L"if(modelProfiles.current(profiles)[0]!==val('profile'))return;closeDialog();"
              L"const t=turns[1];if(t.plan.state!=='saved'||t.plan.rows.length!==3)return;"
              L"await commitPlan(t,selected,t.plan.rows,true);if(t.plan.state!=='undone'||$('#count').textContent!=='1 / 1')return;"
              L"await rpc('newItem',uid(),'0','恢复通过','',dayKey(new Date()),'','','','0','');})();":
              L"let testPoll=setInterval(async()=>{if(!document.querySelector('#device .dev'))return;clearInterval(testPoll);"
              L"const row=[uid(),'3','中文测试','内容',dayKey(new Date()),'','','','0',''];"
              L"await rpc('newItem',...row);await refreshHome();if(!$('#tasks input'))return;"
              L"const current=await record(row[0]);current[8]='1';await apply(row,current);"
              L"if($('#count').textContent!=='1 / 1')return;"
              L"await switchPage('chat');await savePrefs({name:'测试助手'});"
              L"const form=modelConnections.form(null);const service=form.root.querySelector('select');"
              L"service.value='qwen';service.onchange();form.root.querySelector('input[type=password]').value='test-fixture-only';"
              L"await rpc('config',...form.read());const [[original]]=await rpc('profiles');"
              L"await rpc('profileSave','','测试二','chat','https://example.org/v1/chat/completions','model-two','dummy','0');"
              L"const alt=modelProfiles.current(await rpc('profiles'));if(alt[4]!=='model-two'||alt[5]!=='0')return;"
              L"await rpc('profileUse',original);"
              L"await savePrivate('memory',uid(),{text:'模拟偏好'});"
              L"await saveTurn({id:uid(),text:'模拟问题',reply:'模拟回答',at:Date.now()});"
              L"const day=row[4],t={id:uid(),text:'记笔记、复习并开会',assistant:true,at:Date.now(),status:'',...parsePlan(JSON.stringify({items:["
              L"{kind:'task',title:'复习',day},{kind:'note',title:'学习笔记',day},{kind:'event',title:'开会',day,start:'14:00',end:'15:00'}]}))};"
              L"await saveTurn(t);turns.push(t);showThread();reviewPlan(t,selected);if(!dlg.open||!$('.plan-list'))return;"
              L"await dlg.querySelector('.action').onclick({preventDefault(){}});"
              L"if(t.plan.state!=='saved'||$('#count').textContent!=='1 / 2'||!$('#notesToday').textContent.includes('学习笔记')||!$('#agenda').textContent.includes('开会'))return;"
              L"await rpc('newItem',uid(),'0','标记','',row[4],'','','','0','');},100)",NULL);
        }
        if(lifeNumber("count",0,NULL)==target){pass=TRUE;break;}
        Sleep(15);
    }
    printf("controller=%d navigated=%d testRows=%d\n",stView!=NULL,stLoaded,lifeNumber("count",0,NULL));
    DestroyWindow(h);lifeClose();CoUninitialize();
    return pass?0:3;
}
