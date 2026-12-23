#pragma once
#include <windowsx.h>
#include "glass.h"

static void place(int id,int x,int y,int w,int h){ui.items[id]=(Box){x,y,w,h};}
static void chooseDay(int age){
    view.age=age<0?0:age>=view.range?view.range-1:age;
    EnableWindow(GetDlgItem(window,ID_PREVIOUS),view.age<view.range-1);
    EnableWindow(GetDlgItem(window,ID_NEXT),view.age>0);
    WCHAR t[48],v[48],caption[124];
    calendar(t,view.age,TRUE);duration(v,view.book.seconds[view.age]);
    swprintf(caption,124,L"%ls  %ls，左右键选择日期",t,v);
    SetDlgItemTextW(window,ID_CHART,caption);
    repaint();
}
static void chartHit(int coordinate){
    float x=(float)coordinate/ui.scale+ui.items[ID_CHART].x;
    int index=(int)floorf((x-83)*view.range/402.f);
    int age=view.range-1-index;
    if(view.age!=age)chooseDay(age);
}
static LRESULT CALLBACK controlEvents(HWND c,UINT msg,WPARAM w,LPARAM l,UINT_PTR subclass,DWORD_PTR data){
    int id=(int)data;
    BOOL edit=editField(id);
    switch(msg){
    case WM_PAINT:case WM_PRINTCLIENT:
        if(ui.ready && edit && !GetWindowTextLengthW(c) && GetFocus()!=c){
            PAINTSTRUCT ps;
            HDC dc=msg==WM_PAINT?BeginPaint(c,&ps):(HDC)w;
            RECT area;GetClientRect(c,&area);
            if(dc){
                int saved=SaveDC(dc);
                FillRect(dc,&area,ui.fieldBrush);
                SetTextColor(dc,rgb(ui.sub));SetBkMode(dc,TRANSPARENT);
                SelectObject(dc,ui.editFont);
                DrawTextW(dc,(id==ID_HOST || id==ID_PEER_HOST)?L"https://status.example.com":id==ID_PEER_KEY?L"粘贴 43 位互联密钥":device.key[0]?L"已加密保存 · 同地址留空沿用":L"粘贴 24 位电脑密钥",
                    -1,&area,DT_LEFT|DT_SINGLELINE|DT_VCENTER|DT_NOPREFIX);
                RestoreDC(dc,saved);
            }
            if(msg==WM_PAINT)EndPaint(c,&ps);
            return 0;
        }
        if(ui.ready && !edit && ui.items[id].w){
            PAINTSTRUCT ps;
            HDC dc=msg==WM_PAINT?BeginPaint(c,&ps):(HDC)w;
            Box b=ui.items[id];
            if(dc)renderTo(dc,px(b.x),px(b.y),px(b.w),px(b.h));
            if(msg==WM_PAINT)EndPaint(c,&ps);
            return 0;
        }
        break;
    case WM_ERASEBKGND:if(!edit)return 1;break;
    case WM_MOUSEMOVE:
        if(!edit && ui.hover!=id){
            TRACKMOUSEEVENT track={sizeof(track),TME_LEAVE,c,0};
            TrackMouseEvent(&track);ui.hover=id;repaint();
        }
        if(id==ID_CHART && ui.pressed==id && (w&MK_LBUTTON))chartHit(GET_X_LPARAM(l));
        break;
    case WM_MOUSELEAVE:if(ui.hover==id){ui.hover=0;repaint();}break;
    case WM_LBUTTONDOWN:
        if(!edit){ui.pressed=id;repaint();}
        if(id==ID_CHART)chartHit(GET_X_LPARAM(l));
        break;
    case WM_LBUTTONUP:case WM_CAPTURECHANGED:
        if(ui.pressed==id){ui.pressed=0;repaint();}
        break;
    case WM_GETDLGCODE:
        if(id==ID_CHART)return DefSubclassProc(c,msg,w,l)|DLGC_WANTARROWS;
        break;
    case WM_KEYDOWN:
        if(id==ID_CHART){
            if(w==VK_LEFT || w==VK_RIGHT){chooseDay(view.age+(w==VK_LEFT?1:-1));return 0;}
            if(w==VK_HOME || w==VK_END){chooseDay(w==VK_HOME?view.range-1:0);return 0;}
        }
        break;
    case WM_SETFOCUS:case WM_KILLFOCUS:case WM_ENABLE:case WM_UPDATEUISTATE:
        if(edit)InvalidateRect(c,NULL,TRUE);
        repaint();break;
    case WM_SETCURSOR:
        if(!edit){SetCursor(LoadCursorW(NULL,IDC_HAND));return TRUE;}
        break;
    case WM_NCDESTROY:RemoveWindowSubclass(c,controlEvents,subclass);break;
    }
    return DefSubclassProc(c,msg,w,l);
}
static void layout(int page,BOOL focus){
    if(page!=4)clearPreview();
    ui.hover=ui.pressed=0;view.page=page;
    memset(ui.items,0,sizeof(ui.items));
    place(ID_HOME,197,18,92,40);place(ID_PUBLIC,289,18,120,40);place(ID_CONFIG,409,18,92,40);place(ID_PEERS,501,18,92,40);place(ID_TOOLS,593,18,92,40);
    place(ID_LIFE,699,18,71,40);
    place(ID_THEME,780,18,96,40);
    if(page==0){
        place(ID_CONNECT,746,95,100,40);place(ID_WEEK,352,272,68,36);place(ID_MONTH,420,272,68,36);
        place(ID_CHART,43,372,449,164);place(ID_PREVIOUS,402,552,39,40);place(ID_NEXT,446,552,39,40);
        place(ID_REREAD,817,269,40,42);
    }else if(page==1){
        place(ID_SMART,535,90,156,37);place(ID_UNSHARE,703,90,146,37);
        for(int i=0;i<6;i++)place(leftFields[i],41,249+i*43,384,43);
        for(int i=0;i<8;i++)place(rightFields[i],475,247+i*42+(i>=4?6:0),384,42);
    }else if(page==4){
        for(int i=0;i<FACE_COUNT;i++)place(ID_FACE_SUZU+i,48+i*75,409,70,86);
        place(previewPortrait?ID_APPLY_ICON:ID_PICK_ICON,48,514,177,48);
        place(previewPortrait?ID_CANCEL_ICON:ID_DEFAULT_ICON,241,514,177,48);
        EnableWindow(GetDlgItem(window,ID_DEFAULT_ICON),customPortrait!=NULL);
        place(ID_FLOAT,41,135,384,45);place(ID_DAILY,475,143,384,45);
        place(ID_IMPORT_PREF,482,514,177,48);place(ID_EXPORT_PREF,675,514,177,48);
        place(ID_CHECK_UPDATE,482,258,370,44);
    }else if(page==3){
        place(ID_ALLOW_PEER,41,136,384,44);
        place(ID_PEER_HOST,61,279,344,24);place(ID_PEER_KEY,61,377,344,24);
        place(ID_SPACE,48,439,136,46);place(ID_READ_PEER,192,439,135,46);place(ID_LOCK_PEER,335,439,83,46);
        place(ID_ALERTS,41,489,384,44);
        place(ID_PREV_PEER,482,539,105,40);place(ID_NEXT_PEER,747,539,105,40);
    }else{
        place(ID_HOST,61,260,344,24);place(ID_KEY,61,357,344,24);place(ID_SYNC,48,423,370,48);
        place(ID_AUTORUN,41,499,384,48);
        place(ID_RECORD,475,140,384,44);place(ID_CLEAR,482,307,370,44);
        place(ID_PROJECT,480,453,372,41);
        place(ID_HIDE,482,531,177,46);place(ID_EXIT,675,531,177,46);
    }
    for(HWND c=GetWindow(window,GW_CHILD);c;c=GetWindow(c,GW_HWNDNEXT)){
        int id=GetDlgCtrlID(c);
        if(id<=0 || id>=CONTROL_LIMIT)continue;
        Box s=ui.items[id];
        if(!s.w){ShowWindow(c,SW_HIDE);continue;}
        SetWindowPos(c,NULL,px(s.x),px(s.y),px(s.w),px(s.h),
            SWP_NOZORDER|SWP_NOACTIVATE|SWP_SHOWWINDOW|SWP_NOREDRAW);
    }
    if(focus)SetFocus(GetDlgItem(window,page==4?ID_TOOLS:page==3?ID_PEERS:ID_HOME+page));
    chooseDay(view.age);
    repaint();
}
static void appearance(void){
    DWORD light=1,n=sizeof(light);
    if(!view.theme)RegGetValueW(HKEY_CURRENT_USER,L"Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
        L"AppsUseLightTheme",RRF_RT_REG_DWORD,NULL,&light,&n);
    BOOL dark=view.theme==2 || (!view.theme && !light);
    palette(dark);
    COLORREF caption=rgb(tone(0xffd4f1f4,0xff1e344c));
    DwmSetWindowAttribute(window,20,&dark,sizeof(dark));
    DwmSetWindowAttribute(window,35,&caption,sizeof(caption));
    SetDlgItemTextW(window,ID_THEME,view.theme==1?L"浅色，切换深色":view.theme==2?L"深色，跟随系统":L"自动，切换浅色");
    repaint();
}
static void fitWindow(UINT dpi,const RECT *suggest){
    MONITORINFO mi={0};mi.cbSize=sizeof(mi);
    HMONITOR mon=suggest?MonitorFromRect(suggest,MONITOR_DEFAULTTONEAREST):
        MonitorFromWindow(window,MONITOR_DEFAULTTONEAREST);
    GetMonitorInfoW(mon,&mi);
    RECT desktop=mi.rcWork,whole={0};
    AdjustWindowRectExForDpi(&whole,(DWORD)GetWindowLongW(window,GWL_STYLE),FALSE,
        (DWORD)GetWindowLongW(window,GWL_EXSTYLE),dpi);
    int frameW=whole.right-whole.left,frameH=whole.bottom-whole.top;
    int sw=desktop.right-desktop.left,sh=desktop.bottom-desktop.top;
    float scale=fminf(dpi/96.f,fminf((sw-frameW-12.f)/WIDTH,(sh-frameH-12.f)/HEIGHT));
    ui.scale=fmaxf(scale,.65f);
    ui.width=px(WIDTH);ui.height=px(HEIGHT);
    int w=ui.width+frameW,h=ui.height+frameH;
    int x=suggest?suggest->left:desktop.left+(sw-w)/2,y=suggest?suggest->top:desktop.top+(sh-h)/2;
    if(x+w>desktop.right)x=desktop.right-w;
    if(y+h>desktop.bottom)y=desktop.bottom-h;
    releaseBuffer();
    SetWindowPos(window,NULL,x<desktop.left?desktop.left:x,y<desktop.top?desktop.top:y,
        w,h,SWP_NOZORDER|SWP_NOACTIVATE);
    HFONT old=ui.editFont;
    ui.editFont=CreateFontW(-px(15),0,0,0,FW_NORMAL,FALSE,FALSE,FALSE,DEFAULT_CHARSET,OUT_DEFAULT_PRECIS,
        CLIP_DEFAULT_PRECIS,CLEARTYPE_QUALITY,DEFAULT_PITCH,L"Microsoft YaHei UI");
    for(int i=ID_HOST;i<=ID_PEER_KEY;i++)if(editField(i))SendDlgItemMessageW(window,i,WM_SETFONT,(WPARAM)ui.editFont,FALSE);
    if(old)DeleteObject(old);
    layout(view.page,FALSE);
}
static void initUI(void){
    initPortrait();
    if(GdipCreateFontFamilyFromName(L"Microsoft YaHei UI",NULL,&ui.family)!=Ok)
        GdipGetGenericFontFamilySansSerif(&ui.family);
    GdipCreateStringFormat(StringFormatFlagsNoWrap|StringFormatFlagsNoClip,0,&ui.format);
    GdipSetStringFormatLineAlign(ui.format,StringAlignmentCenter);
    GdipSetStringFormatTrimming(ui.format,StringTrimmingEllipsisCharacter);
    for(HWND c=GetWindow(window,GW_CHILD);c;c=GetWindow(c,GW_HWNDNEXT)){
        int id=GetDlgCtrlID(c);
        if(id<=0 || id>=CONTROL_LIMIT)continue;
        if(editField(id)){
            SetWindowLongW(c,GWL_EXSTYLE,GetWindowLongW(c,GWL_EXSTYLE)&~WS_EX_CLIENTEDGE);
            SetWindowLongW(c,GWL_STYLE,GetWindowLongW(c,GWL_STYLE)&~WS_BORDER);
            SetWindowPos(c,NULL,0,0,0,0,SWP_NOSIZE|SWP_NOMOVE|SWP_NOZORDER|SWP_FRAMECHANGED|SWP_NOACTIVATE);
        }
        SetWindowSubclass(c,controlEvents,1,id);
    }
    appearance();fitWindow(GetDpiForWindow(window),NULL);
    ui.ready=TRUE;
    repaint();
}
