#define ECHODOT_JOURNAL_TEST
#define wWinMain UnusedMain
#include "../windows/app.c"
#undef wWinMain
#define CHECK(x) do{if(!(x)){fprintf(stderr,"failed line %d\n",__LINE__);return 1;}}while(0)
int main(void){
    instance=GetModuleHandleW(NULL);
    CHECK(lifeOpen(L":memory:"));
    const WCHAR *a[]={L"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",L"3",L"练习",L"说明",L"2026-12-23",L"10:30",L"",L"",L"0",L""};
    const WCHAR *b[]={a[0],L"3",L"改名",a[3],a[4],a[5],L"",L"",L"1",L""};
    CHECK(dashMutate(NULL,a));
    CHECK(!dashMutate(NULL,a));
    CHECK(dashMutate(a,b));
    CHECK(!dashMutate(a,NULL));
    CHECK(dashMutate(b,a));
    CHECK(dashMutate(a,NULL));
    CHECK(!dashMutate(a,NULL));
    CHECK(dashMutate(NULL,a));
    for(int i=0;i<46;i++)CHECK(lifeWrite("INSERT INTO entries SELECT lower(hex(randomblob(16))),3,'测试','','2026-12-23','','','',1,''",0,NULL));
    CHECK(lifeWrite("INSERT INTO entries SELECT lower(hex(randomblob(16))),3,'未排期','','','','','',0,''",0,NULL));
    CHECK(lifeWrite("INSERT INTO entries SELECT lower(hex(randomblob(16))),3,'逾期','','2026-12-22','','','',0,''",0,NULL));
    CHECK(lifeNumber(DASH_SUM,0,a[4])==47 && lifeNumber(DASH_SUM,1,a[4])==46);
    CHECK(lifeNumber(DASH_SUM,2,a[4])==1 && lifeNumber(DASH_SUM,3,a[4])==1);
    const WCHAR *special[]={a[0],L"2",a[2],L"#ED10:habit",a[4],L"",L"",L"",L"0",L""};
    CHECK(!dashMutate(a,special));
    CHECK(lifeNumber("count",0,NULL)==49);
    const WCHAR *old[]={L"chat",L"https://example.org/v1/chat/completions",L"one",L"test-token"};
    CHECK(stProvider("1",old,FALSE,FALSE));
    CHECK(profileInit()&&profileInit());
    CHECK(lifeNumber("SELECT count(*) FROM model_profiles",0,NULL)==1);
    const WCHAR *second[]={L"",L"备用",old[0],old[1],old[2],L"second-token",L"0"};
    CHECK(profileChange("profileSave",7,second));
    CHECK(!profileChange("profileSave",7,second));
    CHECK(lifeNumber("SELECT count(*) FROM model_profiles",0,NULL)==2);
    void *ids=lifeQuery("SELECT id FROM model_profiles ORDER BY rowid",0,NULL);
    WCHAR first[33],next[33],key[513]={0};
    CHECK(ids&&ls.step(ids)==100);wcscpy(first,ls.col(ids,0));
    CHECK(ls.step(ids)==100);wcscpy(next,ls.col(ids,0));ls.finish(ids);
    const WCHAR *edit[]={first,L"首选",old[0],old[1],L"two",L"",L"1"};
    CHECK(profileChange("profileSave",7,edit));
    CHECK(profileKey(NULL,edit+2,key)&&!wcscmp(key,old[3]));
    edit[3]=L"https://other.example/v1/chat/completions";
    CHECK(!profileChange("profileSave",7,edit));
    CHECK(!profileKey(first,edit+2,key));
    CHECK(!profileKey(NULL,old,key));
    CHECK(profileChange("profileUse",1,(const WCHAR*[]){next}));
    CHECK(profileKey(NULL,old,key)&&!wcscmp(key,second[5]));
    StRequest *probe=profileProbe("1",(const WCHAR*[]){first,old[0],old[1],L"",L""},TRUE);
    CHECK(probe&&probe->listing&&!wcscmp(probe->path,L"/v1/models")&&!*probe->payload);
    CHECK(wcsstr(probe->headers,L"Bearer test-token"));stFree(probe);
    probe=profileProbe("2",(const WCHAR*[]){L"",old[0],old[1],L"unsaved",L"dummy"},FALSE);
    CHECK(probe&&!probe->listing&&strstr(probe->payload,"unsaved")&&strstr(probe->payload,"Reply OK"));stFree(probe);
    CHECK(profileChange("profileDelete",1,(const WCHAR*[]){first}));
    CHECK(profileKey(NULL,old,key));
    CHECK(!profileChange("profileUse",1,(const WCHAR*[]){first}));
    CHECK(profileChange("profileDelete",1,(const WCHAR*[]){next}));
    CHECK(profileInit()&&!lifeNumber("SELECT count(*) FROM model_profiles",0,NULL));
    CHECK(!profileKey(NULL,old,key));
    puts("model profiles: migration, DPAPI, switch, rollback, probe, removal OK");
    CHECK(vaultOpen());
    const WCHAR *v[]={L"memory",a[0],L"模拟偏好"};
    CHECK(vaultSave(v));
    CHECK(lifeNumber("SELECT count(*) FROM companion.items WHERE payload LIKE '%模拟偏好%'",0,NULL)==0);
    CHECK(lifeNumber("count",0,NULL)==49);
    void *q=lifeQuery("SELECT payload FROM companion.items",0,NULL);
    CHECK(q&&ls.step(q)==100);
    char *plain=vaultRead(ls.bytes(q,0),v);
    CHECK(plain&&!strcmp(plain,"模拟偏好"));
    free(plain);ls.finish(q);
    CHECK(vaultDrop(v,2));
    CHECK(lifeNumber("SELECT count(*) FROM companion.items",0,NULL)==0);
    const WCHAR *batch[]={L"",L"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",L"",
        L"11111111111111111111111111111111",L"0",L"学习线代",L"40 分钟",a[4],L"",L"",L"",L"0",L"",
        L"22222222222222222222222222222222",L"3",L"复习",L"",a[4],L"20:00",L"",L"",L"0",L"2026-12-23 20:00",
        L"33333333333333333333333333333333",L"6",L"会议",L"",a[4],L"14:00",L"13:00",L"",L"0",L""};
    CHECK(!dashBatch(FALSE,33,batch)&&lifeNumber("count",0,NULL)==49);
    batch[29]=L"15:00";
    batch[24]=L"4";CHECK(!dashBatch(FALSE,33,batch));
    batch[24]=L"6";
    CHECK(dashBatch(FALSE,33,batch)&&lifeNumber("count",0,NULL)==52);
    CHECK(!dashBatch(FALSE,33,batch));
    CHECK(!dashBatch(TRUE,23,batch));
    CHECK(lifeWrite("UPDATE entries SET title='已编辑' WHERE id=?",1,batch+23));
    CHECK(!dashBatch(TRUE,33,batch)&&lifeNumber("count",0,NULL)==52);
    CHECK(lifeWrite("UPDATE entries SET title='会议' WHERE id=?",1,batch+23));
    CHECK(dashBatch(TRUE,33,batch)&&lifeNumber("count",0,NULL)==49);
    CHECK(!dashBatch(TRUE,33,batch)&&!dashBatch(FALSE,33,batch));
    batch[1]=L"cccccccccccccccccccccccccccccccc";batch[3]=a[0];
    CHECK(!dashBatch(FALSE,13,batch));
    CHECK(lifeNumber("SELECT count(*) FROM entries WHERE title='练习'",0,NULL)==1);
    puts("assistant SQLite: atomic mixed batch, invalid date range, duplicate, stale undo and replay OK");
    FleetWatch watch={0};
    CHECK(!fleetLow(&watch,1,20,0,20));
    CHECK(!fleetLow(&watch,1,19,1,20));
    CHECK(fleetLow(&watch,1,19,0,20));
    CHECK(!fleetLow(&watch,1,18,0,20));
    CHECK(!fleetLow(&watch,1,25,1,20));
    CHECK(fleetLow(&watch,1,18,0,20));
    CHECK(!fleetLow(&watch,1,0,0,0));
    CHECK(fleetLow(&watch,2,34,0,35));
    CHECK(fleetParse("F1\n1 laptop 1 online 80 1 0 0 -\n2 phone 0 online 14 0 0 25 e58585e794b5",FALSE));
    CHECK(!fleetParse("F1\n1 laptop 1 online 101 1 0 0 -",FALSE));
    CHECK(!fleetParse("F1\n2 phone 0 offline 12 0 460 20 -",FALSE));
    puts("fleet: threshold, charging, hysteresis, disabled and malformed snapshots OK");
    lifeClose();
    puts("dashboard SQLite: guarded writes, undo, duplicate, reserved kinds and full totals OK");
    return 0;
}
