#pragma once
#include <gdiplus.h>
#include <dwmapi.h>
#include <math.h>

// Original vector artwork. GDI+ paints a cached, DPI-scaled native surface;
// all actionable hit targets are real dialog buttons and password edits.
enum { WIDTH=900, HEIGHT=626 };
enum { LEFT_ALIGN=0, CENTER_ALIGN=1, RIGHT_ALIGN=2 };
typedef struct {int x,y,w,h;} Box;
static struct Interface {
    BOOL dark,dirty,ready;
    int hover,pressed;
    float scale;
    int width,height;
    HDC buffer;
    HBITMAP bitmap,oldBitmap;
    HFONT editFont;
    HBRUSH fieldBrush;
    GpGraphics *g;
    GpFontFamily *family;
    GpFont *fonts[48][2];
    GpStringFormat *format;
    ARGB ink,sub,accent,green,warning,edge,rule,soft,quiet,solid,contrast,field;
    Box items[CONTROL_LIMIT];
} ui;
static WCHAR syncTitle[64]=L"尚未连接",syncMessage[136]=L"可选。留空也能查看本机数据。";

static BOOL editField(int id){return id==ID_KEY || id==ID_HOST || id==ID_PEER_KEY || id==ID_PEER_HOST;}
static int px(float x){return (int)(x*ui.scale+.5f);}
static ARGB tone(ARGB light,ARGB dark){return ui.dark?dark:light;}
static COLORREF rgb(ARGB a){return RGB(a>>16,(a>>8)&255,a&255);}
static void palette(BOOL dark){
    ui.dark=dark;
    ui.ink=tone(0xff142a41,0xfff0f8ff);
    ui.sub=tone(0xff486176,0xffb1c8df);
    ui.accent=tone(0xff085f92,0xff8ddaff);
    ui.green=tone(0xff006654,0xff70ebc7);
    ui.warning=tone(0xff973d22,0xffffbc97);
    ui.edge=tone(0xf9ffffff,0x53accfe9);
    ui.rule=tone(0x2434577c,0x30bbd8ff);
    ui.soft=tone(0xcaffffff,0x92355070);
    ui.quiet=tone(0x1548678a,0x2e53bce5);
    ui.solid=tone(0xff105e8c,0xff99dbff);
    ui.contrast=tone(0xffffffff,0xff052436);
    ui.field=tone(0xfff5faff,0xff233c54);
    if(ui.fieldBrush)DeleteObject(ui.fieldBrush);
    ui.fieldBrush=CreateSolidBrush(rgb(ui.field));
}
static void releaseBuffer(void){
    if(ui.buffer){
        SelectObject(ui.buffer,ui.oldBitmap);
        DeleteObject(ui.bitmap);
        DeleteDC(ui.buffer);
        ui.buffer=NULL;
    }
}
static void releasePortraits(void);
static void releaseUI(void){
    releasePortraits();
    ui.ready=FALSE;
    releaseBuffer();
    if(ui.editFont)DeleteObject(ui.editFont);
    if(ui.fieldBrush)DeleteObject(ui.fieldBrush);
    for(int i=1;i<48;i++)for(int j=0;j<2;j++)if(ui.fonts[i][j])GdipDeleteFont(ui.fonts[i][j]);
    if(ui.family)GdipDeleteFontFamily(ui.family);
    if(ui.format)GdipDeleteStringFormat(ui.format);
    memset(&ui,0,sizeof(ui));
}
static void repaint(void){
    ui.dirty=TRUE;
    if(ui.ready)InvalidateRect(window,NULL,FALSE);
}
static GpBrush *brush(ARGB color){
    GpSolidFill *b=NULL;
    GdipCreateSolidFill(color,&b);
    return (GpBrush*)b;
}
static GpPen *pen(ARGB color,float width){
    GpPen *p=NULL;
    GdipCreatePen1(color,width,UnitPixel,&p);
    GdipSetPenLineCap197819(p,LineCapRound,LineCapRound,DashCapRound);
    GdipSetPenLineJoin(p,LineJoinRound);
    return p;
}
static void line(float x,float y,float u,float v,ARGB color,float sw){
    GpPen *p=pen(color,sw);
    GdipDrawLine(ui.g,p,x,y,u,v);GdipDeletePen(p);
}
static void dot(float x,float y,float r,ARGB color){
    GpBrush *b=brush(color);GdipFillEllipse(ui.g,b,x-r,y-r,r*2,r*2);GdipDeleteBrush(b);
}
static GpPath *rounded(float x,float y,float w,float h,float r){
    GpPath *path=NULL;
    GdipCreatePath(FillModeAlternate,&path);
    float d=fminf(fminf(w,h),r*2);
    GdipAddPathArc(path,x,y,d,d,180,90);GdipAddPathArc(path,x+w-d,y,d,d,270,90);
    GdipAddPathArc(path,x+w-d,y+h-d,d,d,0,90);GdipAddPathArc(path,x,y+h-d,d,d,90,90);
    GdipClosePathFigure(path);
    return path;
}
static void outline(GpPath *shape,ARGB color,float sw){
    if(!color)return;
    GpPen *p=pen(color,sw);GdipDrawPath(ui.g,p,shape);GdipDeletePen(p);
}
static void rect(float x,float y,float w,float h,float r,ARGB color,ARGB edge,float sw){
    GpPath *p=rounded(x,y,w,h,r);
    if(color){
        GpBrush *b=brush(color);GdipFillPath(ui.g,b,p);GdipDeleteBrush(b);
    }
    outline(p,edge,sw);
    GdipDeletePath(p);
}
static GpBrush *fade(float x,float y,float w,float h,ARGB a,ARGB b){
    GpPointF from={x,y},to={x+w,y+h};
    GpLineGradient *out=NULL;
    GdipCreateLineBrush(&from,&to,a,b,WrapModeTileFlipXY,&out);
    return (GpBrush*)out;
}
static void glow(float x,float y,float rx,float ry,ARGB color){
    GpPath *path=NULL;
    GdipCreatePath(FillModeAlternate,&path);
    GdipAddPathEllipse(path,x-rx,y-ry,2*rx,2*ry);
    GpPathGradient *b=NULL;
    GdipCreatePathGradientFromPath(path,&b);
    GdipSetPathGradientCenterColor(b,color);
    INT count=1;ARGB zero=color&0xffffff;
    GdipSetPathGradientSurroundColorsWithCount(b,&zero,&count);
    GdipFillPath(ui.g,(GpBrush*)b,path);
    GdipDeleteBrush((GpBrush*)b);
    GdipDeletePath(path);
}
static void words(const WCHAR *s,int x,int y,int w,int h,int size,int bold,ARGB color,int align){
    if(!s || !*s)return;
    GpFont **f=&ui.fonts[size][bold];
    if(!*f)GdipCreateFont(ui.family,(float)size,bold?FontStyleBold:FontStyleRegular,UnitPixel,f);
    GdipSetStringFormatAlign(ui.format,(StringAlignment)align);
    GpRectF box={(float)x,(float)y,(float)w,(float)h};
    GpBrush *b=brush(color);
    GdipDrawString(ui.g,s,-1,*f,&box,ui.format,b);
    GdipDeleteBrush(b);
}
static void label(const WCHAR *s,int x,int y,int w,int h,int size,ARGB color){
    words(s,x,y,w,h,size,0,color,LEFT_ALIGN);
}
static void heading(const WCHAR *s,int x,int y,int w){
    words(s,x,y,w,34,19,1,ui.ink,LEFT_ALIGN);
}
static void waves(void){
    for(int i=0;i<42;i++){
        float a=i/41.f;
        ARGB color=i%12==0?tone(0xcaffffff,0xbde2fdff):
            i<21?tone(0x7921adbd,0x785bedec):tone(0x766470dd,0x859e93ff);
        GpBrush *b=fade(245,0,490,0,color&0xffffff,color);
        GpPen *p=NULL;GdipCreatePen2(b,i%12==0?1.7f:.9f,UnitPixel,&p);
        GpPointF points[]={{246,205-20*a},{358,214-26*a},{403,91+89*a},{530,150+26*a},
            {657,209-37*a},{692,256-35*a},{795,179-13*a},{898,102+9*a},{901,107+44*a},{956,139+20*a}};
        GdipDrawBeziers(ui.g,p,points,10);
        GdipDeletePen(p);GdipDeleteBrush(b);
    }
}
static void panel(float x,float y,float w,float h,BOOL hero){
    float r=hero?24:21;
    rect(x+1,y+4,w-2,h,r,tone(0x09306090,0x18040918),0,0);
    GpPath *p=rounded(x,y,w,h,r);
    GpBrush *b=fade(x,y,w,h,hero?tone(0xf8f6fffe,0xf01b404e):tone(0xe6ffffff,0xe9223a50),
        hero?tone(0xbbd4e3ff,0xcf20325a):tone(0xaaffffff,0xd218293d));
    GdipFillPath(ui.g,b,p);GdipDeleteBrush(b);
    if(hero){
        GraphicsState save;
        GdipSaveGraphics(ui.g,&save);
        GdipSetClipPath(ui.g,p,CombineModeIntersect);
        glow(584,147,323,175,tone(0xaa89eeff,0x742095ab));
        glow(842,209,230,185,tone(0xada9acff,0x925645b6));
        waves();
        GdipRestoreGraphics(ui.g,save);
    }
    outline(p,ui.edge,1);
    GdipDeletePath(p);
}

enum Symbol { BRAND=1,DESKTOP,SHIELD,SETTINGS,CLOCK,LOCKED,BATTERY,AUDIO,CLOUD,BACK,NEXT,REFRESH_ICON,SUN,MOON,AUTO,OVERVIEW,IDLE };
static void symbol(int kind,float x,float y,float size,ARGB color){
    GraphicsState save;
    GdipSaveGraphics(ui.g,&save);
    GdipTranslateWorldTransform(ui.g,x,y,MatrixOrderPrepend);
    GdipScaleWorldTransform(ui.g,size/24,size/24,MatrixOrderPrepend);
    GpPen *p=pen(color,1.85f);
    switch(kind){
    case BRAND:
        dot(12,12,11.6f,tone(0xff087c89,0xff7deddf));
        color=tone(0xffffffff,0xff103449);
        GdipSetPenColor(p,color);
        GdipDrawArc(ui.g,p,5.3f,5.3f,13.4f,13.4f,0,270);
        dot(12,12,2.35f,color);dot(17.3f,6.7f,1.95f,color);break;
    case DESKTOP:
        rect(2,4,20,13,2,0,color,1.8f);GdipDrawLine(ui.g,p,12,17,12,20);
        GdipDrawLine(ui.g,p,8,20,16,20);break;
    case SHIELD:{
        GpPointF pts[]={{12,2},{20,5},{20,11},{19,15},{16,19},{12,22},{8,19},{5,15},{4,11},{4,5}};
        GdipDrawPolygon(ui.g,p,pts,10);
        GdipDrawLine(ui.g,p,8.5f,11.5f,11,14);GdipDrawLine(ui.g,p,11,14,15.7f,9.4f);break;}
    case SETTINGS:
        GdipDrawLine(ui.g,p,3,7,7,7);GdipDrawEllipse(ui.g,p,7,4,6,6);GdipDrawLine(ui.g,p,13,7,21,7);
        GdipDrawLine(ui.g,p,3,17,12,17);GdipDrawEllipse(ui.g,p,12,14,6,6);GdipDrawLine(ui.g,p,18,17,21,17);break;
    case CLOCK:case IDLE:
        GdipDrawEllipse(ui.g,p,3,3,18,18);
        if(kind==CLOCK){
            GdipDrawLine(ui.g,p,12,7,12,12);GdipDrawLine(ui.g,p,12,12,16,14);
        }else{
            GdipDrawLine(ui.g,p,10,9,10,15);GdipDrawLine(ui.g,p,14,9,14,15);
        } break;
    case LOCKED:
        rect(4.5f,10,15,11,2,0,color,1.8f);GdipDrawArc(ui.g,p,7.5f,2,9,11,180,180);
        GdipDrawLine(ui.g,p,7.5f,7.5f,7.5f,10);GdipDrawLine(ui.g,p,16.5f,7.5f,16.5f,10);GdipDrawLine(ui.g,p,12,14,12,16.5f);break;
    case BATTERY:
        rect(2,6,17,12,2,0,color,1.8f);GdipDrawLine(ui.g,p,22,10,22,14);
        rect(4.8f,8.8f,7,6.4f,1,color,0,0);break;
    case AUDIO:
        GdipDrawArc(ui.g,p,3,3,18,18,180,180);
        rect(3,12,5,8,2,0,color,1.8f);rect(16,12,5,8,2,0,color,1.8f);break;
    case CLOUD:{
        GpPointF pts[]={{7,19},{0,19},{0,10},{5.5f,9.5f},{7,2},{17,2},{18.5f,10},{24,11},{23,19},{17,19}};
        GdipDrawBeziers(ui.g,p,pts,10);GdipDrawLine(ui.g,p,7,19,17,19);break;}
    case BACK:case NEXT:{
        int d=kind==BACK?-3:3;
        GdipDrawLine(ui.g,p,12-d,6,12+d,12);GdipDrawLine(ui.g,p,12+d,12,12-d,18);break;}
    case REFRESH_ICON:
        GdipDrawArc(ui.g,p,4,4,16,16,-40,294);
        GdipDrawLine(ui.g,p,18,2,18,7);GdipDrawLine(ui.g,p,18,7,13,7);break;
    case SUN:
        GdipDrawEllipse(ui.g,p,8,8,8,8);
        for(int i=0;i<8;i++){
            float dx=cosf(i*.78539816f),dy=sinf(i*.78539816f);
            GdipDrawLine(ui.g,p,12+dx*8,12+dy*8,12+dx*10,12+dy*10);
        }
        break;
    case MOON:{
        GpPointF pts[]={{10,3},{7,11},{13,17},{21,14},{18,26},{1,22},{3,10},{4,5},{7,3},{10,3}};
        GdipDrawBeziers(ui.g,p,pts,10);break;}
    case AUTO:{
        GdipDrawEllipse(ui.g,p,3,3,18,18);GpBrush *b=brush(color);
        GdipFillPie(ui.g,b,3,3,18,18,90,180);GdipDeleteBrush(b);break;}
    case OVERVIEW:
        GdipDrawLine(ui.g,p,4,19,4,11);GdipDrawLine(ui.g,p,12,19,12,4);GdipDrawLine(ui.g,p,20,19,20,8);break;
    }
    GdipDeletePen(p);GdipRestoreGraphics(ui.g,save);
}

static BOOL focused(int id){
    HWND control=GetDlgItem(window,id);
    if(!control || GetFocus()!=control)return FALSE;
    return editField(id) || !(SendMessageW(window,WM_QUERYUISTATE,0,0)&UISF_HIDEFOCUS);
}
static void backdrop(int id,ARGB bg,float radius){
    Box s=ui.items[id];
    BOOL hot=ui.hover==id && IsWindowEnabled(GetDlgItem(window,id));
    if(bg || focused(id))rect(s.x,s.y,s.w,s.h,radius,bg,focused(id)?ui.accent:0,1.6f);
    if(hot)rect(s.x,s.y,s.w,s.h,radius,ui.pressed==id?ui.rule:ui.quiet,0,0);
}
static void button(int id,ARGB bg,ARGB fg,int size,int icon){
    Box s=ui.items[id];
    BOOL active=IsWindowEnabled(GetDlgItem(window,id));
    if(!active)fg=(fg&0xffffff)|0x66000000;
    backdrop(id,bg,s.h>40?14:s.h/2);
    if(icon){symbol(icon,s.x+(s.w-20)/2,s.y+(s.h-20)/2,20,fg);return;}
    WCHAR caption[80];GetDlgItemTextW(window,id,caption,80);
    words(caption,s.x,s.y,s.w,s.h,size,1,fg,CENTER_ALIGN);
}
static void option(int id){
    Box s=ui.items[id];WCHAR caption[80];GetDlgItemTextW(window,id,caption,80);
    BOOL on=IsDlgButtonChecked(window,id)==BST_CHECKED;
    BOOL enabled=IsWindowEnabled(GetDlgItem(window,id));
    backdrop(id,0,12);
    label(caption,s.x+8,s.y,s.w-64,s.h,15,enabled?ui.ink:ui.sub);
    float x=s.x+s.w-51,y=s.y+s.h/2;
    rect(x,y-11,42,22,11,on?ui.solid:tone(0xffc4d2df,0xff465e75),0,0);
    dot(x+(on?31:11),y,8,on?ui.contrast:tone(0xffffffff,0xffd3e2ee));
}
#include "portrait.h"
static void banner(void){
    drawPortrait(28,20,37,FALSE);
    words(L"EchoDot",73,14,154,46,25,1,ui.ink,LEFT_ALIGN);
    rect(193,14,496,48,24,ui.soft,ui.edge,1);
    static const int icons[]={OVERVIEW,SHIELD,SETTINGS,CLOUD,DESKTOP};
    for(int i=0;i<5;i++){
        int id=i==4?ID_TOOLS:i==3?ID_PEERS:i+ID_HOME;Box s=ui.items[id];
        BOOL on=i==view.page;ARGB color=on?ui.accent:ui.sub;
        WCHAR t[24];GetDlgItemTextW(window,id,t,24);
        backdrop(id,on?ui.quiet:0,20);
        int offset=i==1?12:15;
        symbol(icons[i],s.x+offset,s.y+10,19,color);
        words(t,s.x+offset+26,s.y,s.w-offset-26,40,15,on,color,LEFT_ALIGN);
    }
    backdrop(ID_LIFE,ui.soft,20);
    words(L"生活",718,18,46,40,15,1,ui.accent,LEFT_ALIGN);
    backdrop(ID_THEME,ui.soft,20);
    symbol(view.theme==1?SUN:view.theme==2?MOON:AUTO,797,28,20,ui.accent);
    words(view.theme==1?L"浅色":view.theme==2?L"深色":L"自动",824,18,49,40,14,1,ui.accent,LEFT_ALIGN);
}

static void duration(WCHAR *s,int seconds){
    if(seconds<0)wcscpy(s,L"暂无记录");
    else if(seconds==0)wcscpy(s,L"0 分钟");
    else if(seconds<60)swprintf(s,48,L"%d 秒",seconds);
    else if(seconds<3600)swprintf(s,48,L"%d 分钟",seconds/60);
    else swprintf(s,48,L"%d 小时 %d 分",seconds/3600,seconds/60%60);
}
static void calendar(WCHAR *s,int days,BOOL detail){
    static const WCHAR *names[]={L"周日",L"周一",L"周二",L"周三",L"周四",L"周五",L"周六"};
    time_t t=(time_t)(view.book.day-days)*86400;
    struct tm d;
    if(gmtime_s(&d,&t)){s[0]=0;return;}
    if(detail)swprintf(s,48,L"%d/%d   %ls",d.tm_mon+1,d.tm_mday,days?names[d.tm_wday]:L"今天");
    else if(view.range==7)wcscpy(s,days?names[d.tm_wday]:L"今天");
    else swprintf(s,48,L"%d/%d",d.tm_mon+1,d.tm_mday);
}
static void hero(void){
    panel(24,78,852,158,TRUE);
    symbol(DESKTOP,48,97,23,ui.accent);
    words(L"这台电脑",78,91,82,34,16,1,ui.ink,LEFT_ALIGN);
    ARGB color=view.connected==1?ui.green:ui.sub;
    rect(161,94,91,28,14,ui.soft,0,0);
    dot(178,108,4,color);
    words(view.connected==1?L"已联网":view.connected==0?L"未联网":L"未知",191,94,57,28,13,1,color,LEFT_ALIGN);
    label(view.record?L"今日在线":L"今日在线   ·   已暂停",49,135,244,23,14,ui.sub);
    int sec=view.book.seconds[0];
    if(sec<0)words(L"暂无记录",47,159,224,58,29,1,ui.ink,LEFT_ALIGN);
    else if(sec<60){
        WCHAR num[24];swprintf(num,24,L"%d",sec);
        words(num,44,152,76,67,46,1,ui.ink,LEFT_ALIGN);
        words(L"秒",sec<10?80:107,173,50,36,18,1,ui.sub,LEFT_ALIGN);
    }
    else{
        int hour=sec/3600,minute=sec/60%60;
        WCHAR num[24];
        swprintf(num,24,L"%d",hour);
        words(num,44,152,76,67,46,1,ui.ink,LEFT_ALIGN);
        int ax=hour<10?80:107;
        words(L"小时",ax,173,50,36,18,1,ui.sub,LEFT_ALIGN);
        swprintf(num,24,L"%02d",minute);
        words(num,ax+42,152,78,67,46,1,ui.ink,LEFT_ALIGN);
        words(L"分",ax+105,173,36,36,18,1,ui.sub,LEFT_ALIGN);
    }
    const WCHAR *state=device.enabled||pausing?syncTitle:device.host[0]?L"已暂停网站同步":
        view.record?L"仅在本机记录":L"未连接网站";
    rect(588,92,268,46,23,tone(0xccffffff,0xd81b3049),ui.edge,.9f);
    symbol(CLOUD,604,105,20,ui.sub);
    words(state,632,92,114,46,14,0,ui.sub,LEFT_ALIGN);
    backdrop(ID_CONNECT,0,19);
    words(device.host[0]?L"管理同步":L"连接网站",752,94,72,42,14,1,ui.accent,CENTER_ALIGN);
    symbol(NEXT,822,106,17,ui.accent);
}
static void statistics(void){
    panel(24,252,486,352,FALSE);
    heading(L"在线统计",47,273,150);
    rect(350,270,140,40,20,ui.quiet,0,0);
    button(ID_WEEK,view.range==7?ui.soft:0,view.range==7?ui.accent:ui.sub,14,0);
    button(ID_MONTH,view.range==30?ui.soft:0,view.range==30?ui.accent:ui.sub,14,0);
    int max=6,n=0,total=0,count=view.range;
    for(int i=0;i<count;i++){
        int v=view.book.seconds[i];if(v<0)continue;
        total+=v;++n;
        if(v>max*3600)max=((v+21599)/21600)*6;
    }
    WCHAR s[112],t[48];
    duration(t,total);swprintf(s,112,L"累计 %ls",t);
    words(n?s:L"暂无记录",47,314,433,31,18,1,ui.ink,LEFT_ALIGN);
    duration(t,n?total/n:0);swprintf(s,112,L"日均 %ls    ·    已记录 %d 天",t,n);
    label(n?s:view.record?L"联网后将开始累计":L"可在设置中开启本机统计",47,345,440,21,13,ui.sub);
    const int top=387,bottom=502,left=83,right=485;
    float interval=(float)(right-left)/count;
    for(int i=0;i<3;i++){
        int y=top+(bottom-top)*i/2;
        line(left,y,right,y,ui.rule,.8f);
        swprintf(s,112,L"%dh",max*(2-i)/2);
        label(s,46,y-12,36,24,12,ui.sub);
    }
    GpBrush *normal=fade(0,top,0,bottom-top,tone(0xff50bace,0xff7de0d8),tone(0xff3c8cb5,0xff3fa6c5));
    GpBrush *active=fade(0,top,0,bottom-top,ui.accent,tone(0xff14467b,0xff6eb5ff));
    for(int i=0;i<count;i++){
        int age=count-1-i,value=view.book.seconds[age];
        BOOL on=age==view.age;
        float x=left+(i+.5f)*interval,w=count==7?26:7.6f;
        float y=bottom-fmaxf(3,value*(bottom-top)/(max*3600.f));
        rect(x-w/2,top,w,bottom-top,w/2,ui.quiet,0,0);
        if(value>0){
            GpPath *bar=rounded(x-w/2,y,w,bottom-y,w/2);
            GdipFillPath(ui.g,on?active:normal,bar);GdipDeletePath(bar);
        }else rect(x-w/2,y,w,bottom-y,2,value<0?ui.rule:ui.sub,0,0);
        if(on)dot(x,y-5,2.8f,ui.accent);
        if(count==7 || i==0 || i==7 || i==14 || i==21 || i==29){
            calendar(t,age,FALSE);
            int x0=(int)x-24;
            words(t,x0>446?446:x0,506,48,25,13,on,on?ui.accent:ui.sub,CENTER_ALIGN);
        }
    }
    GdipDeleteBrush(normal);GdipDeleteBrush(active);
    if(focused(ID_CHART))backdrop(ID_CHART,0,10);
    line(48,544,486,544,ui.rule,1);
    calendar(t,view.age,TRUE);label(t,47,551,158,41,14,ui.sub);
    duration(t,view.book.seconds[view.age]);
    words(t,178,551,211,41,15,1,ui.accent,RIGHT_ALIGN);
    button(ID_PREVIOUS,0,ui.accent,14,BACK);
    button(ID_NEXT,0,ui.accent,14,NEXT);
}
static void formatReadings(WCHAR values[7][88],BOOL *low){
    Reading *r=&view.reading;
    *low=FALSE;
    if(!r->power[0])wcscpy(values[0],L"无读数");
    else if(!wcscmp(r->power,L"ac"))wcscpy(values[0],L"外接电源");
    else {
        int level=_wtoi(r->power);*low=level<=20;
        const WCHAR *state=r->charge?r->charge:L"";
        swprintf(values[0],88,L"%d%%%ls%ls",level,*low?L" · 低电量":L"",
            !wcscmp(state,L"charging")?(r->fast?L" · 快充估算":L" · 充电中"):
            !wcscmp(state,L"full")?L" · 已充满":!wcscmp(state,L"plugged")?L" · 已接电源":
            !wcscmp(state,L"battery")?L" · 使用电池":L"");
    }
    duration(values[1],r->uptime);
    wcscpy(values[2],r->screen<0?L"未知":r->screen==1?L"亮屏":r->screen==2?L"已调暗":L"熄屏");
    wcscpy(values[3],r->locked<0?L"未知":r->locked==0?L"已解锁":L"已锁定");
    if(r->idle>=0 && r->idle<5)wcscpy(values[4],L"使用中");else duration(values[4],r->idle);
    WCHAR *s=values[5];
    *s=0;
    for(int i=0;i<3;i++)if(r->parts[i]>=0 && r->parts[i]<=100){
        WCHAR part[24];swprintf(part,24,L"%ls%lc %d%%",s[0]?L" · ":L"",L"左右盒"[i],r->parts[i]);wcscat(s,part);
    }
    if(!s[0]){
        if(r->headset>=0)swprintf(s,88,L"%d%%",r->headset);
        else wcscpy(s,r->headset==HEADSET_UNKNOWN?L"已连接":view.busy?L"正在读取…":L"未检测到");
    }
    time_t last=(time_t)view.success;
    struct tm d;
    if(last && !localtime_s(&d,&last))wcsftime(values[6],88,L"%m/%d %H:%M:%S",&d);
    else wcscpy(values[6],L"暂无记录");
}
static void details(void){
    panel(526,252,350,352,FALSE);
    heading(L"设备详情",548,273,165);
    button(ID_REREAD,0,ui.accent,14,REFRESH_ICON);
    const WCHAR *names[]={L"供电状态",L"开机时长",L"屏幕状态",L"锁屏状态",L"空闲时间",L"蓝牙耳机",L"最近成功同步"};
    const int icons[]={BATTERY,CLOCK,DESKTOP,LOCKED,IDLE,AUDIO,CLOUD};
    WCHAR values[7][88];BOOL low;formatReadings(values,&low);
    for(int i=0;i<7;i++){
        int y=315+i*39;
        if(i)line(549,y,854,y,ui.rule,.85f);
        symbol(icons[i],549,y+10,19,ui.sub);
        label(names[i],577,y,104,39,14,ui.sub);
        int tx=i==6?678:641;
        words(values[i],tx,y,854-tx,39,wcslen(values[i])>17?13:14,1,i==0&&low?ui.warning:ui.ink,RIGHT_ALIGN);
    }
}

static const int leftFields[]={ID_SHARE,ID_UPTIME,ID_SCREEN,ID_LOCK,ID_IDLE,ID_LAST_SYNC};
static const int rightFields[]={ID_POWER,ID_CHARGE,ID_FAST,ID_LOW,ID_HEADSET,ID_LEFT,ID_RIGHT,ID_CASE};
static void titleRow(int x,int y,int icon,const WCHAR *s){
    symbol(icon,x,y+6,22,ui.accent);
    heading(s,x+30,y,284);
}
static void sharePage(void){
    panel(24,78,852,98,FALSE);
    titleRow(48,93,SHIELD,L"公开范围");
    int count=!!policy.minutes+!!device.shareApp+!!device.shareHeadset+!!device.sharePower;
    for(DWORD n=device.fields;n;n>>=1)count+=n&1;
    WCHAR s[44];swprintf(s,44,L"已选择 %d / 15 项",count);
    words(s,183,93,224,34,14,1,ui.accent,LEFT_ALIGN);
    label(L"同步后，访客可见在线状态、最后在线和 24 小时时间轴。以下选项随下一次同步更新。",48,129,682,28,14,ui.sub);
    button(ID_SMART,ui.solid,ui.contrast,14,0);
    button(ID_UNSHARE,ui.quiet,ui.accent,14,0);
    panel(24,192,418,412,FALSE);panel(458,192,418,412,FALSE);
    titleRow(48,209,DESKTOP,L"使用状态");
    titleRow(482,209,BATTERY,L"供电与耳机");
    for(int i=0;i<6;i++)option(leftFields[i]);
    line(48,514,418,514,ui.rule,1);
    const WCHAR *modes[]={L"应用原名",L"智能分类",L"仅白名单",L"始终隐身"};
    WCHAR note[75],delay[30]=L"自动暂离关闭";
    if(policy.minutes)swprintf(delay,30,L"%d 分钟后暂离",policy.minutes);
    swprintf(note,75,L"%ls  ·  %ls",policy.until>time(NULL)?L"临时隐身":modes[policy.mode],delay);
    label(note,48,526,379,25,14,ui.accent);
    label(L"本机的 7 天和 30 天统计始终保存在这台电脑上。",48,553,379,25,13,ui.sub);
    for(int i=0;i<8;i++)option(rightFields[i]);
    line(482,418,852,418,ui.rule,.8f);
}
static void peerPage(void){
    panel(24,78,418,526,FALSE);panel(458,78,418,526,FALSE);
    titleRow(48,98,SHIELD,L"私有互联");
    option(ID_ALLOW_PEER);
    label(L"随网站同步发送，含供电、耳机电量和已启用的暂离。",49,181,370,28,13,ui.sub);
    line(48,218,418,218,ui.rule,1);
    for(int i=0;i<2;i++){
        int id=i?ID_PEER_KEY:ID_PEER_HOST;Box b=ui.items[id];
        label(i?L"互联只读密钥":L"服务地址",49,b.y-47,350,28,14,ui.ink);
        rect(48,b.y-12,370,48,12,ui.field,focused(id)?ui.accent:ui.rule,focused(id)?1.6f:1);
    }
    button(ID_SPACE,ui.solid,ui.contrast,15,0);
    button(ID_READ_PEER,ui.quiet,ui.accent,15,0);
    button(ID_LOCK_PEER,ui.quiet,ui.accent,15,0);
    option(ID_ALERTS);
    label(L"仅开启提醒后加密保存密钥。关闭后删除。",49,534,370,23,13,ui.sub);
    label(alertNote,49,559,370,23,13,ui.accent);
    titleRow(482,98,DESKTOP,L"我的设备");
    label(peerNote,482,136,370,25,14,ui.accent);
    if(!snapshot.count){
        symbol(CLOUD,641,280,52,ui.accent);
        words(L"暂无快照",482,348,370,34,19,1,ui.ink,CENTER_ALIGN);
        words(L"可查看多台电脑和手机的最近一次同步",482,388,370,26,14,0,ui.sub,CENTER_ALIGN);
        return;
    }
    for(int i=0;i<5 && i+snapshot.page*5<snapshot.count;i++){
        PeerRow *row=&snapshot.rows[i+snapshot.page*5];int y=177+i*69;
        words(row->name,482,y,225,27,16,1,ui.ink,LEFT_ALIGN);
        WCHAR state[30];swprintf(state,30,L"%ls · %ls",row->android?L"Android":L"Windows",row->state);
        words(state,710,y,142,27,13,0,ui.accent,RIGHT_ALIGN);
        label(row->summary,482,y+28,370,23,13,ui.sub);
        line(482,y+59,852,y+59,ui.rule,1);
    }
    WCHAR pos[28];swprintf(pos,28,L"%d / %d",snapshot.page+1,(snapshot.count+4)/5);
    words(pos,590,539,154,40,14,1,ui.sub,CENTER_ALIGN);
    button(ID_PREV_PEER,ui.quiet,snapshot.page?ui.accent:ui.sub,14,0);
    button(ID_NEXT_PEER,ui.quiet,(snapshot.page+1)*5<snapshot.count?ui.accent:ui.sub,14,0);
}
static void compactStatus(int x,int y,int connected,const WCHAR *power,int seconds){
    rect(x,y,298,88,20,tone(0xfff3fbff,0xff14283a),ui.edge,1);
    dot(x+23,y+28,5,connected==1?ui.green:ui.sub);
    words(connected==1?L"已联网":connected==0?L"未联网":L"网络未知",x+38,y+10,128,35,18,1,ui.ink,LEFT_ALIGN);
    WCHAR value[48],elapsed[48],caption[88];
    if(wcschr(power,L';'))swprintf(value,48,L"%d%%",_wtoi(power));
    else wcscpy(value,!wcscmp(power,L"ac")?L"外接电源":L"—");
    words(value,x+155,y+10,123,34,20,1,ui.accent,RIGHT_ALIGN);
    duration(elapsed,seconds);
    swprintf(caption,88,L"今日  %ls",elapsed);
    label(seconds<0?L"本机时长未记录":caption,x+18,y+46,195,29,13,ui.sub);
    if(wcsstr(power,L";charging"))words(L"充电中",x+196,y+46,82,29,13,0,ui.sub,RIGHT_ALIGN);
}
static void toolsPage(void){
    panel(24,78,418,248,FALSE);panel(24,342,418,262,FALSE);
    panel(458,78,418,248,FALSE);panel(458,342,418,262,FALSE);
    titleRow(48,98,DESKTOP,L"桌面速览");
    option(ID_FLOAT);
    compactStatus(84,186,view.connected,view.reading.power,view.record?view.book.seconds[0]:-1);
    label(L"拖动移位，双击打开，右键关闭。锁屏时自动隐藏。",49,282,370,26,14,ui.sub);
    int index=previewPortrait?previewIndex:activeIndex;
    drawPortrait(48,354,44,TRUE);
    words(index<0?L"自定义图标":faceNames[index],104,360,116,32,18,1,ui.ink,LEFT_ALIGN);
    const WCHAR *hint=!previewPortrait?L"窗口与系统托盘":activeIndex<0 && index>=0?
        L"应用后删除自选缩略图":L"预览中 · 确认后生效";
    words(hint,218,360,200,32,13,0,ui.sub,RIGHT_ALIGN);
    for(int i=0;i<FACE_COUNT;i++){
        int id=ID_FACE_SUZU+i;Box area=ui.items[id];
        BOOL chosen=index==i;
        backdrop(id,chosen?ui.quiet:0,14);
        if(chosen)rect(area.x,area.y,area.w,area.h,14,0,ui.accent,1.5f);
        paintFace(faceBitmap(i),area.x+(area.w-50)/2,area.y+7,50);
        words(faceNames[i],area.x,area.y+59,area.w,23,13,chosen,chosen?ui.accent:ui.sub,CENTER_ALIGN);
    }
    button(previewPortrait?ID_APPLY_ICON:ID_PICK_ICON,ui.solid,ui.contrast,15,0);
    button(previewPortrait?ID_CANCEL_ICON:ID_DEFAULT_ICON,ui.quiet,ui.accent,14,0);
    titleRow(482,98,CLOUD,L"版本更新");
    option(ID_DAILY);
    label(updateNote,482,190,370,25,14,ui.accent);
    label(L"下载前询问，校验通过后再次确认安装。",482,218,370,24,13,ui.sub);
    button(ID_CHECK_UPDATE,ui.solid,ui.contrast,15,0);
    titleRow(482,364,SHIELD,L"配置迁移");
    label(L"迁移主题、统计范围、应用级别与规则。",482,411,370,26,14,ui.ink);
    label(L"不含密钥、服务地址或在线历史。",482,440,370,26,14,ui.sub);
    label(L"暂停同步后可导入。应用分享将关闭。",482,469,370,25,13,ui.sub);
    button(ID_IMPORT_PREF,ui.quiet,ui.accent,14,0);button(ID_EXPORT_PREF,ui.quiet,ui.accent,14,0);
}
static void settingsPage(void){
    panel(24,78,418,526,FALSE);panel(458,78,418,298,FALSE);panel(458,392,418,212,FALSE);
    titleRow(48,98,CLOUD,L"网站同步");
    words(syncTitle,49,143,360,28,16,1,ui.accent,LEFT_ALIGN);
    label(syncMessage,49,172,369,28,13,ui.sub);
    for(int i=0;i<2;i++){
        int id=i?ID_KEY:ID_HOST;
        Box b=ui.items[id];
        label(i?L"本机密钥":L"服务地址",49,b.y-45,346,28,14,ui.ink);
        rect(48,b.y-12,370,48,12,ui.field,focused(id)?ui.accent:ui.rule,focused(id)?1.6f:1);
    }
    button(ID_SYNC,device.enabled?ui.quiet:ui.solid,device.enabled?ui.accent:ui.contrast,15,0);
    line(48,490,418,490,ui.rule,1);
    option(ID_AUTORUN);
    label(L"最小化或关闭窗口后，客户端会继续在托盘中运行。",49,556,369,25,13,ui.sub);

    titleRow(482,98,CLOCK,L"本机统计");
    option(ID_RECORD);
    label(L"按北京时间保存最近 30 天的每日联网秒数。",482,195,371,25,14,ui.sub);
    label(L"未运行、休眠或网络状态未知时不补算。",482,222,371,25,14,ui.sub);
    label(L"清除仅影响这台电脑的统计，网站数据保持不变。",482,249,371,25,14,ui.sub);
    line(482,290,852,290,ui.rule,1);
    button(ID_CLEAR,ui.quiet,ui.warning,14,0);
    drawPortrait(482,414,30,FALSE);
    heading(L"EchoDot v0.10",522,411,245);
    button(ID_PROJECT,0,ui.accent,14,0);
    line(482,507,852,507,ui.rule,1);
    button(ID_HIDE,ui.quiet,ui.accent,14,0);
    button(ID_EXIT,ui.quiet,ui.sub,14,0);
}
static void renderScene(void){
    GdipCreateFromHDC(ui.buffer,&ui.g);
    GdipSetPageUnit(ui.g,UnitPixel);
    GdipSetSmoothingMode(ui.g,SmoothingModeAntiAlias);
    GdipSetTextRenderingHint(ui.g,TextRenderingHintAntiAliasGridFit);
    GdipScaleWorldTransform(ui.g,ui.scale,ui.scale,MatrixOrderPrepend);
    GdipGraphicsClear(ui.g,tone(0xffedf4fb,0xff0c1726));
    glow(40,56,505,410,tone(0xaf8ee7e4,0xa02f6684));
    glow(829,126,437,394,tone(0xc0b5c9ff,0x8849569c));
    glow(185,612,523,371,tone(0xa6d1caff,0x8059378e));
    banner();
    if(view.page==0){hero();statistics();details();}
    else if(view.page==1)sharePage();else if(view.page==3)peerPage();else if(view.page==4)toolsPage();else settingsPage();
    GdipDeleteGraphics(ui.g);ui.g=NULL;
    ui.dirty=FALSE;
}
static void renderTo(HDC dc,int x,int y,int w,int h){
    if(!ui.ready)return;
    if(!ui.buffer){
        ui.buffer=CreateCompatibleDC(dc);
        ui.bitmap=CreateCompatibleBitmap(dc,ui.width,ui.height);
        ui.oldBitmap=(HBITMAP)SelectObject(ui.buffer,ui.bitmap);ui.dirty=TRUE;
    }
    if(ui.dirty)renderScene();
    BitBlt(dc,0,0,w,h,ui.buffer,x,y,SRCCOPY);
}
