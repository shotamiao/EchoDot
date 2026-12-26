#include "life-store.h"
#include <commdlg.h>

static const WCHAR *lifeNames[]={L"收件箱",L"日记",L"备忘",L"待办",L"目标",L"里程碑",L"日程"};
static const WCHAR *lifeTabs[]={L"今天",L"收件箱",L"日记",L"备忘",L"待办",L"计划",L"日程"};
typedef struct {
    WCHAR id[33],title[97],meta[160],brief[91];
    int kind;
} LifeCard;
typedef struct {
    HWND h;
    HBRUSH paper,field,rail;
    HFONT heading,normal,small,bold,large,content;
    int hover;
    BOOL details;
    int tab,day,offset,kind,done,count,selected;
    BOOL edit,dirty,loading;
    WCHAR parent[33],id[33],query[97],parents[201][33];
    LifeCard cards[40];
} LifePage;
static LifePage *lp;
static void lifeText(int id,const WCHAR *text){SetDlgItemTextW(lp->h,id,text);}
static LRESULT lifeSend(int id,UINT msg,WPARAM w,LPARAM l){return SendDlgItemMessageW(lp->h,id,msg,w,l);}
enum { LIFE_NAV=240, LIFE_FILES=247, LIFE_TYPE=248, LIFE_DETAILS=249 };
static COLORREF lifeColor(ARGB light,ARGB dark){return rgb(tone(light,dark));}
#define J_INK lifeColor(0xff213c38,0xffeff7f2)
#define J_MUTED lifeColor(0xff526a65,0xffacc0bb)
#define J_TEAL lifeColor(0xff166b60,0xff8ae2ca)
#define J_RAIL lifeColor(0xffe8f2ed,0xff182d2b)
#define J_LIST lifeColor(0xfff7f9f6,0xff1d2627)
#define J_PAGE lifeColor(0xfffffefa,0xff131c1e)
#define J_WASH lifeColor(0xffd4ebe2,0xff2a4944)
#define J_LINE lifeColor(0xffdde8e3,0xff334442)
static HFONT lifeFont(HWND h,int size,int weight){
    return CreateFontW(-MulDiv(size,GetDpiForWindow(h),96),0,0,0,weight,0,0,0,DEFAULT_CHARSET,0,0,CLEARTYPE_QUALITY,0,L"Microsoft YaHei UI");
}
static RECT lifeRect(int a,int b,int x,int y){
    RECT r={a,b,x,y};MapDialogRect(lp->h,&r);return r;
}
static void lifeShow(int id,BOOL show){ShowWindow(GetDlgItem(lp->h,id),show?SW_SHOWNA:SW_HIDE);}
static void lifeScroll(void){
    HWND edit=GetDlgItem(lp->h,L_BODY);
    RECT r;GetClientRect(edit,&r);
    HDC dc=GetDC(edit);HGDIOBJ old=SelectObject(dc,lp->content);
    TEXTMETRICW metric;GetTextMetricsW(dc,&metric);SelectObject(dc,old);ReleaseDC(edit,dc);
    BOOL need=(int)lifeSend(L_BODY,EM_GETLINECOUNT,0,0)*metric.tmHeight>r.bottom;
    if(need!=!!(GetWindowLongW(edit,GWL_STYLE)&WS_VSCROLL))ShowScrollBar(edit,SB_VERT,need);
}
static void lifeDetails(BOOL on){
    lp->details=on;
    int kind=(int)lifeSend(L_KIND,CB_GETCURSEL,0,0);
    const int ids[]={L_DATE,L_START,L_END,L_ALARM,250,251,252,253,254,255};
    for(int i=0;i<10;i++)lifeShow(ids[i],on);
    lifeShow(L_PARENT,on&&(kind==3||kind==5));lifeShow(L_LBL,on&&(kind==3||kind==5));
    RECT body=lifeRect(285,80,524,on?144:247);
    MoveWindow(GetDlgItem(lp->h,L_BODY),body.left,body.top,body.right-body.left,body.bottom-body.top,TRUE);
    lifeScroll();
    WCHAR date[12],time[7],alarm[18],s[70];
    GetDlgItemTextW(lp->h,L_DATE,date,12);GetDlgItemTextW(lp->h,L_START,time,7);GetDlgItemTextW(lp->h,L_ALARM,alarm,18);
    swprintf(s,70,L"%ls %ls%ls",date[0]?date:L"日期与提醒",time,*alarm?L"   有提醒":L"");
    lifeText(LIFE_DETAILS,on?L"收起安排":s);
    lifeText(LIFE_TYPE,lifeNames[kind<0?0:kind]);
    InvalidateRect(lp->h,NULL,TRUE);
}
static INT_PTR CALLBACK lifeCalendar(HWND h,UINT msg,WPARAM w,LPARAM l){
    (void)l;
    if(msg==WM_INITDIALOG){
        WCHAR s[11];GetDlgItemTextW(lp->h,L_DATE,s,11);
        if(wcslen(s)==10){
            SYSTEMTIME when={0};when.wYear=(WORD)_wtoi(s);when.wMonth=(WORD)_wtoi(s+5);when.wDay=(WORD)_wtoi(s+8);
            MonthCal_SetCurSel(GetDlgItem(h,257),&when);
        }
        return TRUE;
    }
    if(msg==WM_COMMAND && LOWORD(w)==IDOK){
        SYSTEMTIME when={0};WCHAR s[16];
        if(MonthCal_GetCurSel(GetDlgItem(h,257),&when)){
            swprintf(s,16,L"%04d-%02d-%02d",when.wYear,when.wMonth,when.wDay);
            lifeText(L_DATE,s);
        }
        EndDialog(h,1);return TRUE;
    }
    if(msg==WM_CLOSE || (msg==WM_COMMAND && LOWORD(w)==IDCANCEL)){EndDialog(h,0);return TRUE;}
    return FALSE;
}
static int lifeMenu(int button,BOOL files){
    HMENU menu=CreatePopupMenu();if(!menu)return 0;
    int selected=(int)lifeSend(L_KIND,CB_GETCURSEL,0,0);
    if(files){
        AppendMenuW(menu,MF_STRING,L_OUT,L"导出本机备份…");
        AppendMenuW(menu,MF_STRING,L_IN,L"从备份恢复…");
    }else for(int i=0;i<7;i++)AppendMenuW(menu,MF_STRING|(selected==i?MF_CHECKED:0),i+1,lifeNames[i]);
    RECT r;GetWindowRect(GetDlgItem(lp->h,button),&r);
    int which=TrackPopupMenu(menu,TPM_RETURNCMD|TPM_NONOTIFY,r.left,r.bottom,0,lp->h,NULL);
    DestroyMenu(menu);return which;
}
static BOOL lifeConfirm(const WCHAR *msg){
    return MessageBoxW(lp->h,msg,L"生活空间",MB_ICONWARNING|MB_YESNO|MB_DEFBUTTON2)==IDYES;
}
static BOOL lifeLeave(void){return !lp->dirty || lifeConfirm(L"放弃尚未保存的编辑？");}
static void lifeParents(int kind,const WCHAR *current){
    BOOL active=kind==3 || kind==5;
    EnableWindow(GetDlgItem(lp->h,L_PARENT),active);
    lifeSend(L_PARENT,CB_RESETCONTENT,0,0);
    lifeSend(L_PARENT,CB_ADDSTRING,0,(LPARAM)(kind==3?L"独立待办 · 可选里程碑":kind==5?L"请选择所属目标":L"无需关联"));
    int chosen=0;
    if(active){
        const WCHAR *args[]={kind==3?L"5":L"4",current};
        void *q=lifeQuery("parents",2,args);
        if(q){
            while(ls.step(q)==100){
                int i=(int)lifeSend(L_PARENT,CB_ADDSTRING,0,(LPARAM)ls.col(q,1));
                if(i>0 && i<=200){
                    lstrcpynW(lp->parents[i],ls.col(q,0),33);
                    if(!wcscmp(current,lp->parents[i]))chosen=i;
                }
            }
            ls.finish(q);
        }
    }
    lifeSend(L_PARENT,CB_SETCURSEL,chosen,0);
}
static const int lifeFields[]={0,0,L_TITLE,L_BODY,L_DATE,L_START,L_END,0,0,L_ALARM};
static void lifeForm(const WCHAR *id,BOOL copy){
    lp->loading=TRUE;
    const WCHAR *args[]={id};void *q=id?lifeQuery("one",1,args):NULL;
    BOOL found=q && ls.step(q)==100;
    int k=lp->tab==6?6:lp->tab==5?4:lp->tab?lp->tab-1:0;
    if(lp->parent[0]){
        const WCHAR *p[]={lp->parent};void *a=lifeQuery("one",1,p);
        if(a){if(ls.step(a)==100)k=_wtoi(ls.col(a,1))==4?5:3;ls.finish(a);}
    }
    if(found)k=copy?3:_wtoi(ls.col(q,1));
    lp->edit=found && !copy;lp->kind=k;
    lp->done=lp->edit?_wtoi(ls.col(q,8)):0;
    lstrcpynW(lp->id,lp->edit?id:L"",33);
    WCHAR today[24];lifeClock(today,lp->tab?0:lp->day);today[10]=0;
    lifeSend(L_KIND,CB_SETCURSEL,k,0);
    for(int i=2;i<10;i++)if(lifeFields[i]){
        const WCHAR *value=lp->edit || (found && i<4)?ls.col(q,i):
            i==4 && (!lp->tab || k<=1 || k==6 || copy)?today:L"";
        if(i==3){
            WCHAR body[16385];int n=0;
            for(int j=0;value[j] && n<16383;j++){
                if(value[j]=='\n' && (!j || value[j-1]!='\r'))body[n++]='\r';
                body[n++]=value[j];
            }
            body[n]=0;lifeText(L_BODY,body);SecureZeroMemory(body,sizeof body);
        }else lifeText(lifeFields[i],value);
    }
    lifeParents(k,lp->edit?ls.col(q,7):lp->parent);
    if(q)ls.finish(q);
    EnableWindow(GetDlgItem(lp->h,L_TOGGLE),lp->edit && k==3);
    EnableWindow(GetDlgItem(lp->h,L_COPY),lp->edit && k<3);
    EnableWindow(GetDlgItem(lp->h,L_DEL),lp->edit);
    EnableWindow(GetDlgItem(lp->h,L_OPEN),lp->edit && (k==4||k==5));
    lifeText(L_TOGGLE,lp->done?L"撤销完成":L"完成");
    lifeShow(L_TOGGLE,lp->edit && k==3);
    lifeShow(L_COPY,lp->edit && k<3);
    lifeShow(L_DEL,lp->edit);
    lifeShow(L_OPEN,lp->edit && (k==4||k==5));
    lifeDetails(!lp->edit && (k==5 || k==6 || (k==3&&lp->parent[0])));
    lifeText(L_INFO,copy?L"原文已保留":lp->edit?L"仅本机保存":L"Ctrl + S  保存");
    lp->dirty=copy;lp->loading=FALSE;
}
static void lifeList(void){
    WCHAR day[24],today[24],offset[16],type[4],label[128];
    lifeClock(day,lp->day);lifeClock(today,0);day[10]=today[10]=0;
    swprintf(offset,16,L"%d",lp->offset);
    swprintf(type,4,L"%d",lp->tab==6?6:lp->tab-1);
    BOOL find=lp->query[0]!=0,dates=!find&&!lp->tab;
    const WCHAR *args[]={find?lp->query:dates?day:lp->tab==5?lp->parent:type,dates?today:offset,offset};
    void *q=lifeQuery(find?"search":dates?"today":lp->tab==5?"children":"kind",dates?3:2,args);
    lifeSend(L_LIST,LB_RESETCONTENT,0,0);lp->count=0;lp->selected=-1;
    BOOL more=FALSE;
    if(q){
        while(ls.step(q)==100){
            if(lp->count==40){more=TRUE;break;}
            LifeCard *c=&lp->cards[lp->count++];
            lstrcpynW(c->id,ls.col(q,0),33);lstrcpynW(c->title,ls.col(q,2),97);
            int k=_wtoi(ls.col(q,1));c->kind=k;
            lstrcpynW(c->brief,ls.col(q,3),91);
            for(int j=0;c->brief[j];j++)if(c->brief[j]<32)c->brief[j]=' ';
            if(!wcscmp(c->brief,c->title))c->brief[0]=0;
            const WCHAR *d=ls.col(q,4),*start=ls.col(q,5),*end=ls.col(q,6);
            if(k==4 || k==5)swprintf(c->meta,160,L"%ls   ·   %ls / %ls 已完成",lifeNames[k],ls.col(q,11),ls.col(q,10));
            else swprintf(c->meta,160,L"%ls%ls   %ls %ls%ls%ls%ls",lifeNames[k],
                _wtoi(ls.col(q,8))?L"  ✓":k==3&&*d&&wcscmp(d,today)<0?L"  逾期":L"",
                dates&&!wcscmp(day,d)?L"":d,start,*end?L" – ":L"",end,*ls.col(q,9)?L"  ·  提醒":L"");
            lifeSend(L_LIST,LB_ADDSTRING,0,(LPARAM)c->title);
        }
        ls.finish(q);
    }
    if(!lp->count)lifeSend(L_LIST,LB_ADDSTRING,0,(LPARAM)L"暂无记录");
    if(find)swprintf(label,128,L"搜索  ·  %.96ls",lp->query);
    else if(dates)swprintf(label,128,L"%ls%ls",lp->day?L"":L"今天   ",day);
    else if(lp->parent[0]){
        const WCHAR *a[]={lp->parent};q=lifeQuery("one",1,a);
        lstrcpynW(label,q&&ls.step(q)==100?ls.col(q,2):L"计划",128);if(q)ls.finish(q);
    }else swprintf(label,128,L"%ls   ·   第 %d 页",lifeTabs[lp->tab],lp->offset/40+1);
    if(!find&&!dates&&!lp->parent[0]&&!lp->offset)lstrcpynW(label,lifeTabs[lp->tab],128);
    if(dates)swprintf(label,128,L"%d 月 %d 日%ls",_wtoi(day+5),_wtoi(day+8),lp->day?L"":L"   今天");
    lifeText(L_WHEN,label);
    lifeShow(L_LEFT,dates);lifeShow(L_RIGHT,dates);
    lifeShow(L_PREV,lp->offset>0);lifeShow(L_NEXT,more);lifeShow(L_UP,find||lp->parent[0]);
    for(int i=0;i<7;i++)InvalidateRect(GetDlgItem(lp->h,LIFE_NAV+i),NULL,TRUE);
    EnableWindow(GetDlgItem(lp->h,L_LEFT),dates);EnableWindow(GetDlgItem(lp->h,L_RIGHT),dates);
    EnableWindow(GetDlgItem(lp->h,L_PREV),lp->offset>0);EnableWindow(GetDlgItem(lp->h,L_NEXT),more);
    EnableWindow(GetDlgItem(lp->h,L_UP),find || lp->parent[0]);
    lifeForm(NULL,FALSE);
}
#include "life-sync.h"
static void lifeSaved(const WCHAR *msg){
    lifeNext();lp->offset=0;lifeList();lifeText(L_INFO,msg);lifeQueue(1800);lifeBadge();
}
#ifdef ECHODOT_FLUENT
#include "studio-data.h"
#else
#include "studio.h"
#endif
static void lifeSave(void){
    WCHAR titleText[97],body[16385],date[11],start[6],end[6],alarm[17],kind[4],id[33];
    int k=(int)lifeSend(L_KIND,CB_GETCURSEL,0,0),p=(int)lifeSend(L_PARENT,CB_GETCURSEL,0,0);
    swprintf(kind,4,L"%d",k);
    GetDlgItemTextW(lp->h,L_TITLE,titleText,97);GetDlgItemTextW(lp->h,L_BODY,body,16385);
    int n=0;
    for(int j=0;body[j];j++)if(body[j]!='\r'||body[j+1]!='\n')body[n++]=body[j];
    body[n]=0;
    if(!titleText[0] && k<3){
        int i=0,used=0;
        while(body[i] && body[i]<=L' ')i++;
        for(int chars=0;chars<32 && body[i] && body[i]!=L'\n' && body[i]!=L'\r';chars++){
            if(IS_HIGH_SURROGATE(body[i]) && IS_LOW_SURROGATE(body[i+1]))titleText[used++]=body[i++];
            titleText[used++]=body[i++];
        }
        titleText[used]=0;
    }
    if(!titleText[0] || n>8192){lifeText(L_INFO,!titleText[0]?L"请填写标题或正文":L"正文最多 8192 个字符");return;}
    GetDlgItemTextW(lp->h,L_DATE,date,11);GetDlgItemTextW(lp->h,L_START,start,6);
    GetDlgItemTextW(lp->h,L_END,end,6);GetDlgItemTextW(lp->h,L_ALARM,alarm,17);
    if(lp->edit)wcscpy(id,lp->id);
    else{
        GUID guid;if(FAILED(CoCreateGuid(&guid)))return;
        for(int i=0;i<16;i++)swprintf(id+i*2,3,L"%02x",((BYTE*)&guid)[i]);
    }
    if(k<=1&&!date[0]){WCHAR now[24];lifeClock(now,0);lstrcpynW(date,now,11);}
    const WCHAR *args[]={id,kind,titleText,body,date,start,end,p>0&&p<=200?lp->parents[p]:L"",lp->done&&k==3?L"1":L"0",alarm};
    BOOL ok=lifeWrite("save",10,args);SecureZeroMemory(body,sizeof body);
    if(ok){
        DWORD first=0,last=0;
        lifeSend(L_BODY,EM_GETSEL,(WPARAM)&first,(LPARAM)&last);
        lifeNext();lifeList();
        for(int i=0;i<lp->count;i++)if(!wcscmp(lp->cards[i].id,id)){
            lp->selected=i;lifeSend(L_LIST,LB_SETCURSEL,i,0);break;
        }
        lifeForm(id,FALSE);
        lifeSend(L_BODY,EM_SETSEL,first,last);
        lifeSend(L_BODY,EM_SCROLLCARET,0,0);
        lifeText(L_INFO,L"已保存在本机");lifeQueue(1800);lifeBadge();
    }
    else{
        lifeDetails(TRUE);
        MessageBoxW(lp->h,L"请检查日期、起止时间和所属计划。含下级的计划不可改为其他类型。",L"未能保存",MB_ICONWARNING);
    }
}
static void lifeTransfer(BOOL output){
    if(!output&&hasVault()){MessageBoxW(lp->h,L"恢复备份前，请先暂停同步并解除资料库关联。",L"本机备份",MB_ICONINFORMATION);return;}
    BOOL encrypted=output&&hasAccess();
    if((!output && !lifeLeave()) || !lifeConfirm(output?encrypted?L"用资料库恢复密钥加密备份。请离线保管恢复密钥。继续？":L"备份包含全部私人正文，文件未加密。仅保存至可信的本机文件夹。继续？":
        L"恢复将替换全部生活资料。请先备份当前记录，只使用可信文件。继续？"))return;
    WCHAR path[MAX_PATH]=L"";
    if(output)wcscpy(path,L"EchoDot.edlife");
    OPENFILENAMEW of={0};of.lStructSize=sizeof of;of.hwndOwner=lp->h;
    of.lpstrFilter=L"EchoDot 生活备份\0*.edlife\0";of.lpstrFile=path;of.nMaxFile=MAX_PATH;of.lpstrDefExt=L"edlife";
    of.Flags=OFN_NOCHANGEDIR|OFN_DONTADDTORECENT|OFN_PATHMUSTEXIST|(output?OFN_OVERWRITEPROMPT:OFN_FILEMUSTEXIST);
    if(!(output?GetSaveFileNameW(&of):GetOpenFileNameW(&of)))return;
    if(wcslen(path)<8 || _wcsicmp(path+wcslen(path)-7,L".edlife")){lifeText(L_INFO,L"请选择 .edlife 备份文件");return;}
    Wire wire={0};
    if(encrypted&&!lifeUnlock(&wire)){lifeText(L_INFO,L"无法读取配对密钥");return;}
    FILE *f=_wfopen(path,output?L"wb":L"rb");
    if(f&&!output){
        char head[60];encrypted=fgets(head,sizeof head,f)&&!strncmp(head,"EchoDot-Locked/1 ",17);rewind(f);
        if(encrypted&&DialogBoxParamW(instance,MAKEINTRESOURCEW(267),lp->h,recoveryDialog,(LPARAM)&wire)!=1){
            SecureZeroMemory(&wire,sizeof wire);fclose(f);return;
        }
    }
    BOOL ok=f && (output?(encrypted?lifeExport(f,&wire):lifeBackup(f)):(encrypted?lifeImport(f,&wire):lifeRestore(f)));
    SecureZeroMemory(&wire,sizeof wire);
    if(f && fclose(f))ok=FALSE;
    if(!ok)lifeText(L_INFO,L"失败，请检查文件和空间");
    else if(output)lifeText(L_INFO,encrypted?L"已导出加密备份":L"已导出未加密备份");
    else{
        lp->parent[0]=lp->query[0]=0;lifeText(L_SEARCH,L"");lifeSaved(L"已从备份恢复本机生活资料。");
    }
}
static void lifeFill(HDC dc,RECT r,COLORREF color,int radius){
    SetDCBrushColor(dc,color);
    if(!radius){FillRect(dc,&r,GetStockObject(DC_BRUSH));return;}
    SelectObject(dc,GetStockObject(NULL_PEN));SelectObject(dc,GetStockObject(DC_BRUSH));
    RoundRect(dc,r.left,r.top,r.right,r.bottom,radius,radius);
}
static void lifeBackground(HDC dc){
    int saved=SaveDC(dc);
    RECT r;GetClientRect(lp->h,&r);lifeFill(dc,r,J_PAGE,0);
    lifeFill(dc,lifeRect(0,0,94,291),J_RAIL,0);
    lifeFill(dc,lifeRect(94,0,269,291),J_LIST,0);
    RECT rule=lifeRect(269,0,270,291);rule.right=rule.left+1;lifeFill(dc,rule,J_LINE,0);
    rule=lifeRect(285,73,524,74);rule.bottom=rule.top+1;lifeFill(dc,rule,J_LINE,0);
    rule=lifeRect(285,253,524,254);rule.bottom=rule.top+1;lifeFill(dc,rule,J_LINE,0);
    RECT search=lifeRect(104,37,257,58);lifeFill(dc,search,J_LINE,20);InflateRect(&search,-1,-1);lifeFill(dc,search,J_PAGE,19);
    // Small landscape at the foot of the navigation rail.
    RECT art=lifeRect(0,255,94,290);
    GpGraphics *gr=NULL;
    if(GdipCreateFromHDC(dc,&gr)==Ok){
        GdipSetSmoothingMode(gr,SmoothingModeAntiAlias);
        GdipTranslateWorldTransform(gr,0,(REAL)art.top,MatrixOrderAppend);
        GdipScaleWorldTransform(gr,art.right/180.f,(art.bottom-art.top)/70.f,MatrixOrderPrepend);
        GpSolidFill *fill=NULL;
        GdipCreateSolidFill(tone(0xffffb474,0xffffdfad),&fill);
        GdipFillEllipse(gr,(GpBrush*)fill,112,5,31,31);
        for(int i=0;i<3;i++){
            GpPath *p=NULL;GdipCreatePath(FillModeAlternate,&p);
            GdipSetSolidFillColor(fill,i==0?tone(0xffc0dcd2,0xff446465):i==1?tone(0xff83b6ac,0xff28494d):tone(0xff437f79,0xff102027));
            if(!i)GdipAddPathBezier(p,0,41,52,43,113,4,180,27);
            if(i==1)GdipAddPathBezier(p,0,21,61,5,85,85,180,28);
            if(i==2)GdipAddPathBezier(p,0,57,80,82,120,28,180,42);
            GdipAddPathLine(p,180,74,0,74);GdipClosePathFigure(p);GdipFillPath(gr,(GpBrush*)fill,p);GdipDeletePath(p);
        }
        for(int i=0;i<5;i++){
            REAL x=119+i*13,h=14+(i*11)%23;
            for(int j=0;j<3;j++){
                REAL y=49-h+j*4;
                GpPointF tri[]={{x,y},{x-h*.23f,y+h*.8f},{x+h*.23f,y+h*.8f}};
                GdipFillPolygon(gr,(GpBrush*)fill,tri,3,FillModeAlternate);
            }
        }
        GdipDeleteBrush((GpBrush*)fill);GdipDeleteGraphics(gr);
    }
    RestoreDC(dc,saved);
}
static void lifeMark(HDC dc,int icon,RECT r,COLORREF color){
    GpGraphics *g=NULL;if(GdipCreateFromHDC(dc,&g)!=Ok)return;
    GdipSetSmoothingMode(g,SmoothingModeAntiAlias);
    float size=(r.bottom-r.top)*.48f;
    GdipTranslateWorldTransform(g,(REAL)r.left,(r.top+r.bottom-size)/2,MatrixOrderAppend);
    GdipScaleWorldTransform(g,size/24,size/24,MatrixOrderPrepend);
    GpPen *p=NULL;GdipCreatePen1(0xff000000 | (GetRValue(color)<<16) | (GetGValue(color)<<8) | GetBValue(color),1.8f,UnitPixel,&p);
#define J_STROKE(a,b,x,y) GdipDrawLine(g,p,a,b,x,y)
    switch(icon){
    case 0:GdipDrawRectangle(g,p,3,5,18,16);J_STROKE(3,10,21,10);J_STROKE(8,2,8,7);J_STROKE(16,2,16,7);break;
    case 1:GdipDrawRectangle(g,p,3,5,18,15);J_STROKE(3,12,9,12);J_STROKE(9,12,9,15);J_STROKE(9,15,15,15);J_STROKE(15,15,15,12);J_STROKE(15,12,21,12);break;
    case 2:GdipDrawRectangle(g,p,4,3,16,18);J_STROKE(8,3,8,21);J_STROKE(12,8,17,8);break;
    case 3:GdipDrawRectangle(g,p,4,3,16,18);J_STROKE(8,9,16,9);J_STROKE(8,14,13,14);break;
    case 4:GdipDrawEllipse(g,p,3,3,18,18);J_STROKE(7,12,11,16);J_STROKE(11,16,17,8);break;
    case 5:GdipDrawEllipse(g,p,3,3,18,18);GdipDrawEllipse(g,p,7,7,10,10);J_STROKE(12,12,21,3);break;
    case 6:GdipDrawEllipse(g,p,3,3,18,18);J_STROKE(12,6,12,12);J_STROKE(12,12,16,14);break;
    case 7:J_STROKE(3,12,21,12);J_STROKE(12,3,12,21);break;
    case 8:J_STROKE(15,4,7,12);J_STROKE(7,12,15,20);break;
    case 9:J_STROKE(9,4,17,12);J_STROKE(17,12,9,20);break;
    case 10:J_STROKE(5,9,12,16);J_STROKE(12,16,19,9);break;
    case 11:GdipDrawEllipse(g,p,3,3,14,14);J_STROKE(15,15,21,21);break;
    }
#undef J_STROKE
    GdipDeletePen(p);GdipDeleteGraphics(g);
}
static BOOL lifePaint(DRAWITEMSTRUCT *d){
    HDC dc=d->hDC;RECT r=d->rcItem;int saved=SaveDC(dc);int id=d->CtlID;
    SetBkMode(dc,TRANSPARENT);
    UINT style=DT_SINGLELINE|DT_VCENTER|DT_NOPREFIX|DT_END_ELLIPSIS;
    if(id==L_LIST){
        BOOL chosen=d->itemState&ODS_SELECTED;
        lifeFill(dc,r,J_LIST,0);
        int unit=(r.bottom-r.top)/10;
        InflateRect(&r,-1,-unit/2);
        if(chosen)lifeFill(dc,r,J_WASH,unit*3);
        if(d->itemID!=(UINT)-1){
            LifeCard *c=d->itemID<(UINT)lp->count?&lp->cards[d->itemID]:NULL;
            r.left+=unit*3/2;r.right-=unit;
            int top=r.top,h=r.bottom-r.top;
            RECT part=r;part.top=top+h/15;part.bottom=top+h/3;
            COLORREF hue=c&&c->kind==1?lifeColor(0xff9e542e,0xffffb389):c&&(c->kind==2||c->kind==6)?lifeColor(0xff625593,0xffc8bbff):J_TEAL;
            SetTextColor(dc,hue);SelectObject(dc,lp->small);
            DrawTextW(dc,c?c->meta:L"暂无记录",-1,&part,style);
            part.top=top+h/3;part.bottom=top+h*2/3;
            SelectObject(dc,lp->bold);SetTextColor(dc,J_INK);
            DrawTextW(dc,c?c->title:L"写下第一条记录",-1,&part,style);
            if(c && c->brief[0]){
                part.top=top+h*2/3;part.bottom=top+h*19/20;
                SelectObject(dc,lp->small);SetTextColor(dc,J_MUTED);DrawTextW(dc,c->brief,-1,&part,style);
            }
        }
    }else{
        WCHAR s[80];GetWindowTextW(d->hwndItem,s,80);
        BOOL nav=id>=LIFE_NAV&&id<LIFE_FILES,rail=nav||id==L_ADD||id==LIFE_FILES||id==258||id==ST_OPEN;
        BOOL middle=id==L_LEFT||id==L_RIGHT||id==L_UP||id==L_OPEN||id==L_PREV||id==L_NEXT;
        BOOL on=nav&&id-LIFE_NAV==lp->tab,primary=id==L_SAVE||id==L_ADD;
        BOOL hover=lp->hover==id;
        lifeFill(dc,r,rail?J_RAIL:middle?J_LIST:J_PAGE,0);
        COLORREF color=primary?J_PAGE:on||id==L_TOGGLE||id==L_COPY||id==ST_OPEN||id==LIFE_TYPE?J_TEAL:id==L_DEL?lifeColor(0xff994139,0xffffa8a2):J_MUTED;
        if(primary||on||hover||id==LIFE_TYPE||d->itemState&ODS_SELECTED)
            lifeFill(dc,r,primary?J_TEAL:on||hover||d->itemState&ODS_SELECTED?J_WASH:J_RAIL,(r.bottom-r.top)/2);
        if(id==L_LEFT||id==L_RIGHT||id==L_FIND||id==254){
            r.left+=(int)((r.right-r.left-(r.bottom-r.top)*.48f)/2);
            lifeMark(dc,id==L_LEFT?8:id==L_RIGHT?9:id==254?0:11,r,color);
        }else{
            int h=r.bottom-r.top;
            if(nav||id==L_ADD){r.left+=h/3;lifeMark(dc,nav?id-LIFE_NAV:7,r,color);r.left+=h*4/5;}
            else if(id==LIFE_TYPE || id==LIFE_DETAILS){
                RECT arrow=r;arrow.left=r.right-h*2/3;lifeMark(dc,10,arrow,color);r.right-=h*2/3;style|=DT_CENTER;
            }else style|=DT_CENTER;
            SelectObject(dc,primary||on?lp->bold:nav?lp->normal:lp->small);
            SetTextColor(dc,color);DrawTextW(dc,s,-1,&r,style);
        }
    }
    if((d->itemState&ODS_FOCUS) && !(d->itemState&ODS_NOFOCUSRECT))DrawFocusRect(dc,&r);
    RestoreDC(dc,saved);return TRUE;
}
static LRESULT CALLBACK lifeKeys(HWND c,UINT msg,WPARAM w,LPARAM l,UINT_PTR sub,DWORD_PTR ref){
    (void)ref;
    if(!lp)return DefSubclassProc(c,msg,w,l);
    int cid=GetDlgCtrlID(c);
    if((msg==WM_PAINT || msg==WM_PRINTCLIENT) && (cid==L_SEARCH||cid==L_BODY||cid==L_TITLE) && !GetWindowTextLengthW(c)){
        LRESULT result=DefSubclassProc(c,msg,w,l);
        HDC dc=w?(HDC)w:GetDC(c);int saved=SaveDC(dc);
        RECT r;GetClientRect(c,&r);r.left+=3;
        SetBkMode(dc,TRANSPARENT);SetTextColor(dc,J_MUTED);
        SelectObject(dc,(HFONT)SendMessageW(c,WM_GETFONT,0,0));
        int k=(int)lifeSend(L_KIND,CB_GETCURSEL,0,0);
        DrawTextW(dc,cid==L_SEARCH?L"搜索全部记录":cid==L_BODY?L"写下此刻的想法…":k<3?L"标题（选填）":L"标题",-1,&r,DT_NOPREFIX|DT_SINGLELINE|DT_TOP);
        RestoreDC(dc,saved);if(!w)ReleaseDC(c,dc);
        return result;
    }
    if(msg==WM_KEYDOWN && (GetKeyState(VK_CONTROL)&0x8000)){
        if(w=='S'||w=='N'){SendMessageW(lp->h,WM_COMMAND,w=='S'?L_SAVE:L_ADD,0);return 0;}
        if(w=='F'){SetFocus(GetDlgItem(lp->h,L_SEARCH));lifeSend(L_SEARCH,EM_SETSEL,0,-1);return 0;}
    }
    if(msg==WM_MOUSEMOVE && lp && lp->hover!=GetDlgCtrlID(c)){
        TRACKMOUSEEVENT e={sizeof(e),TME_LEAVE,c,0};TrackMouseEvent(&e);
        lp->hover=GetDlgCtrlID(c);InvalidateRect(c,NULL,FALSE);
    }
    if(msg==WM_MOUSELEAVE && lp){lp->hover=0;InvalidateRect(c,NULL,FALSE);}
    if(msg==WM_NCDESTROY)RemoveWindowSubclass(c,lifeKeys,sub);
    return DefSubclassProc(c,msg,w,l);
}
static INT_PTR CALLBACK lifeProc(HWND h,UINT msg,WPARAM w,LPARAM l){
    if(msg==WM_INITDIALOG){
        lp=calloc(1,sizeof *lp);if(!lp){EndDialog(h,0);return TRUE;}
        lp->h=h;lp->paper=CreateSolidBrush(J_PAGE);lp->rail=CreateSolidBrush(J_RAIL);lp->field=CreateSolidBrush(J_LIST);
        lp->heading=lifeFont(h,19,FW_BOLD);lp->normal=lifeFont(h,14,FW_NORMAL);
        lp->small=lifeFont(h,13,FW_NORMAL);lp->bold=lifeFont(h,15,FW_BOLD);
        lp->large=lifeFont(h,23,FW_BOLD);lp->content=lifeFont(h,16,FW_NORMAL);
        for(HWND c=GetWindow(h,GW_CHILD);c;c=GetWindow(c,GW_HWNDNEXT)){
            int id=GetDlgCtrlID(c);
            HFONT font=id==L_TITLE?lp->large:id==L_BODY?lp->content:id==L_HEAD?lp->heading:id==L_WHEN?lp->bold:lp->small;
            SendMessageW(c,WM_SETFONT,(WPARAM)font,FALSE);
            SetWindowSubclass(c,lifeKeys,1,0);
        }
        lifeShow(L_KIND,FALSE);lifeShow(L_TAB,FALSE);
        ShowScrollBar(GetDlgItem(h,L_BODY),SB_VERT,FALSE);
        lifeSend(L_LIST,LB_SETITEMHEIGHT,0,MulDiv(81,GetDpiForWindow(h),96));
        for(int i=0;i<7;i++){
            lifeSend(L_TAB,CB_ADDSTRING,0,(LPARAM)lifeTabs[i]);lifeSend(L_KIND,CB_ADDSTRING,0,(LPARAM)lifeNames[i]);
        }
        lifeSend(L_TAB,CB_SETCURSEL,0,0);
        const int ids[]={L_TITLE,L_BODY,L_SEARCH,L_DATE,L_START,L_END,L_ALARM};
        const int limits[]={96,16384,96,10,5,5,16};
        const WCHAR *hints[]={L"标题 · 随手记可留空",L"写下此刻的想法…",L"标题或正文",L"YYYY-MM-DD",L"HH:mm",L"HH:mm",L"YYYY-MM-DD HH:mm"};
        for(int i=0;i<7;i++){
            lifeSend(ids[i],EM_SETLIMITTEXT,limits[i],0);
            if(i>=3)lifeSend(ids[i],EM_SETCUEBANNER,TRUE,(LPARAM)hints[i]);
        }
        lifeList();syncNote=NULL;syncAgain=FALSE;syncRounds=0;lifeBadge();lifeQueue(650);SetFocus(GetDlgItem(h,L_BODY));return FALSE;
    }
    if(!lp)return FALSE;
    if(msg==WM_TIMER&&w==LIFE_PUSH){KillTimer(h,LIFE_PUSH);syncStart();return TRUE;}
    if(msg==WM_ACTIVATE && LOWORD(w)!=WA_INACTIVE && syncAgain)lifeQueue(500);
    if(msg==WM_ERASEBKGND){lifeBackground((HDC)w);return TRUE;}
    if(msg==WM_CTLCOLORDLG)return (INT_PTR)lp->paper;
    if(msg==WM_CTLCOLORSTATIC || msg==WM_CTLCOLOREDIT || msg==WM_CTLCOLORLISTBOX){
        int id=GetDlgCtrlID((HWND)l);
        BOOL rail=id==L_HEAD,list=id==L_WHEN||id==L_LIST;
        SetTextColor((HDC)w,id==L_INFO?J_MUTED:J_INK);
        SetBkColor((HDC)w,rail?J_RAIL:list?J_LIST:J_PAGE);
        return (INT_PTR)(rail?lp->rail:list?lp->field:lp->paper);
    }
    if(msg==WM_DRAWITEM)return lifePaint((DRAWITEMSTRUCT*)l);
    if(msg==WM_DESTROY){
        if(flight)flight->ignore=TRUE;
        KillTimer(h,LIFE_PUSH);
        DeleteObject(lp->rail);DeleteObject(lp->bold);DeleteObject(lp->normal);DeleteObject(lp->large);
        DeleteObject(lp->small);DeleteObject(lp->content);
        DeleteObject(lp->heading);DeleteObject(lp->paper);DeleteObject(lp->field);
        SecureZeroMemory(lp,sizeof *lp);free(lp);lp=NULL;return TRUE;
    }
    if(msg==WM_CLOSE){if(lifeLeave())EndDialog(h,0);return TRUE;}
    if(msg!=WM_COMMAND || lp->loading)return FALSE;
    int id=LOWORD(w),action=HIWORD(w);
    if(id>=LIFE_NAV && id<LIFE_FILES){
        lifeSend(L_TAB,CB_SETCURSEL,id-LIFE_NAV,0);id=L_TAB;action=CBN_SELCHANGE;
    }
    if(id==258){lifeSyncMenu();return TRUE;}
    if(id==ST_OPEN){
        if(lp->dirty){lifeText(L_INFO,L"请先保存修改再打开手帐");return TRUE;}
        *stEntry=0;
#ifndef ECHODOT_FLUENT
        DialogBoxParamW(instance,MAKEINTRESOURCEW(ST_DIALOG),h,studioDialog,0);
#endif
        lifeSaved(L"手帐已更新");
        if(*stEntry)lifeForm(stEntry,FALSE);
        return TRUE;
    }
    if(id==254){
        INITCOMMONCONTROLSEX init={sizeof init,ICC_DATE_CLASSES};
        InitCommonControlsEx(&init);DialogBoxParamW(instance,MAKEINTRESOURCEW(256),h,lifeCalendar,0);
        return TRUE;
    }
    if(id==255){
        WCHAR date[11],time[6],reminder[20];GetDlgItemTextW(h,L_DATE,date,11);GetDlgItemTextW(h,L_START,time,6);
        if(wcslen(date)!=10||wcslen(time)!=5){lifeText(L_INFO,L"请先填日期和开始时间");return TRUE;}
        swprintf(reminder,20,L"%ls %ls",date,time);lifeText(L_ALARM,reminder);return TRUE;
    }
    if(id==LIFE_FILES){id=lifeMenu(id,TRUE);if(!id)return TRUE;}
    if(id==LIFE_DETAILS){lifeDetails(!lp->details);return TRUE;}
    if(id==LIFE_TYPE){
        int which=lifeMenu(id,FALSE);
        if(which && which-1!=lifeSend(L_KIND,CB_GETCURSEL,0,0)){
            lifeSend(L_KIND,CB_SETCURSEL,which-1,0);lp->dirty=TRUE;lifeParents(which-1,lp->parent);
            lifeDetails(which==4||which==6||which==7);
        }
        return TRUE;
    }
    if(id==IDCANCEL){SendMessageW(h,WM_CLOSE,0,0);return TRUE;}
    if(id==IDOK)id=GetFocus()==GetDlgItem(h,L_SEARCH)?L_FIND:L_SAVE;
    if(id>=L_TITLE && id<=L_ALARM && id!=L_PARENT){
        if(action==EN_CHANGE){if(id==L_BODY)lifeScroll();lp->dirty=TRUE;lifeText(L_INFO,L"未保存   ·   Ctrl + S");}
        return FALSE;
    }
    if(id==L_KIND || id==L_PARENT){
        if(action==CBN_SELCHANGE){
            lp->dirty=TRUE;
            if(id==L_KIND)lifeParents((int)lifeSend(L_KIND,CB_GETCURSEL,0,0),lp->parent);
        }
        return TRUE;
    }
    if(id==L_TAB && action!=CBN_SELCHANGE)return FALSE;
    if(id==L_LIST){
        if(action==LBN_DBLCLK && lp->edit && (lp->kind==4||lp->kind==5))id=L_OPEN;
        else if(action!=LBN_SELCHANGE)return FALSE;
    }
    if(id==L_SAVE){lifeSave();return TRUE;}
    if(id==L_OUT||id==L_IN){lifeTransfer(id==L_OUT);return TRUE;}
    if(id<L_TAB||id>L_UP||id==L_SEARCH)return FALSE;
    if(!lifeLeave()){
        lifeSend(L_TAB,CB_SETCURSEL,lp->tab,0);lifeSend(L_LIST,LB_SETCURSEL,lp->selected,0);return TRUE;
    }
    const WCHAR *args[]={lp->id};
    switch(id){
    case L_LIST:{
        int i=(int)lifeSend(L_LIST,LB_GETCURSEL,0,0);
        if(i>=0 && i<lp->count){lp->selected=i;lifeForm(lp->cards[i].id,FALSE);}
        return TRUE;
    }
    case L_TAB:
        lp->tab=(int)lifeSend(L_TAB,CB_GETCURSEL,0,0);lp->day=0;
        lp->parent[0]=lp->query[0]=0;lifeText(L_SEARCH,L"");break;
    case L_LEFT:case L_RIGHT:lp->day+=id==L_LEFT?-1:1;break;
    case L_FIND:GetDlgItemTextW(h,L_SEARCH,lp->query,97);break;
    case L_PREV:case L_NEXT:lp->offset+=id==L_PREV?-40:40;lifeList();return TRUE;
    case L_ADD:case L_COPY:
        lp->selected=-1;lifeSend(L_LIST,LB_SETCURSEL,-1,0);
        lifeForm(id==L_COPY?lp->id:NULL,id==L_COPY);SetFocus(GetDlgItem(h,lp->kind<3?L_BODY:L_TITLE));return TRUE;
    case L_OPEN:
        wcscpy(lp->parent,lp->id);lp->tab=5;lp->query[0]=0;
        lifeText(L_SEARCH,L"");lifeSend(L_TAB,CB_SETCURSEL,5,0);break;
    case L_UP:
        if(lp->query[0]){lp->query[0]=0;lifeText(L_SEARCH,L"");}
        else{
            const WCHAR *a[]={lp->parent};void *q=lifeQuery("one",1,a);
            if(q){if(ls.step(q)==100)lstrcpynW(lp->parent,ls.col(q,7),33);ls.finish(q);}
        }
        break;
    case L_DEL:case L_TOGGLE:
        if(id==L_DEL&&!lifeConfirm(L"永久删除这条记录？"))return TRUE;
        if(lifeWrite(id==L_DEL?"delete":"toggle",1,args))lifeSaved(id==L_DEL?L"已删除":L"待办已更新");
        else lifeText(L_INFO,L"操作失败，请先移走下级内容。");
        return TRUE;
    default:return FALSE;
    }
    lp->offset=0;lifeList();if(syncAgain)lifeQueue(600);return TRUE;
}
static void openLife(void){
    if(!lifeLocal(TRUE)){MessageBoxW(window,L"无法打开本机资料，请检查系统 SQLite 组件及目录权限。",L"生活空间",MB_ICONERROR);return;}
    DialogBoxParamW(instance,MAKEINTRESOURCEW(LIFE_DIALOG),window,lifeProc,0);
    lifeNext();lifeClose();
}
