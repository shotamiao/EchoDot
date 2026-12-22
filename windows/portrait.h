#pragma once
#include <commdlg.h>

// Only the square pixels survive a restart. The original file is never needed again.
enum { PORTRAIT_SIDE=128, PORTRAIT_BYTES=PORTRAIT_SIDE*PORTRAIT_SIDE*4 };
static GpBitmap *defaultPortrait,*customPortrait,*previewPortrait;
static HICON personalIcon;
// Index zero follows the default. Keep previously saved presets at indices 1 to 3.
static const WCHAR *faceNames[]={L"小铃",L"橘铃狐",L"草莓兔",L"月音猫",L"薄荷猫"};
enum { FACE_COUNT=sizeof(faceNames)/sizeof(faceNames[0]) };
static GpBitmap *faces[FACE_COUNT];
static int activeIndex,previewIndex=-1;
static GpBitmap *faceBitmap(int i){
    if(i==0)return defaultPortrait;
    if(i<1 || i>=FACE_COUNT)return NULL;
    if(!faces[i]){
        HRSRC r=FindResourceW(instance,MAKEINTRESOURCEW(ID_FACE_SUZU+i),RT_RCDATA);
        if(!r)return NULL;
        BYTE *data=LockResource(LoadResource(instance,r));
        if(!data)return NULL;
        HICON icon=CreateIconFromResourceEx(data,SizeofResource(instance,r),TRUE,0x30000,128,128,0);
        if(icon){
            GdipCreateBitmapFromHICON(icon,&faces[i]);
            DestroyIcon(icon);
        }
    }
    return faces[i];
}
static void freePortrait(GpBitmap **image){
    if(*image)GdipDisposeImage((GpImage*)*image);
    *image=NULL;
}
static void clearPreview(void){
    freePortrait(&previewPortrait);previewIndex=-1;
}
static BOOL previewFace(int i){
    GpBitmap *bmp=faceBitmap(i),*copy=NULL;
    if(!bmp || GdipCloneImage((GpImage*)bmp,(GpImage**)&copy)!=Ok)return FALSE;
    clearPreview();previewPortrait=copy;previewIndex=i;
    return TRUE;
}
static void releasePortraits(void){
    for(int i=1;i<FACE_COUNT;i++)freePortrait(&faces[i]);
    freePortrait(&previewPortrait);freePortrait(&customPortrait);freePortrait(&defaultPortrait);
    if(personalIcon)DestroyIcon(personalIcon);
    personalIcon=NULL;
}
static void initPortrait(void){
    HICON cat=LoadImageW(instance,MAKEINTRESOURCEW(ID_ICON),IMAGE_ICON,256,256,0);
    if(cat){
        GdipCreateBitmapFromHICON(cat,&defaultPortrait);
        DestroyIcon(cat);
    }
}
static void paintFace(GpBitmap *bmp,float x,float y,float side){
    if(!bmp){symbol(BRAND,x,y,side,ui.accent);return;}
    GraphicsState saved;
    GdipSaveGraphics(ui.g,&saved);
    GpPath *mask=rounded(x,y,side,side,side*.27f);
    GdipSetClipPath(ui.g,mask,CombineModeIntersect);
    GdipSetInterpolationMode(ui.g,InterpolationModeHighQualityBicubic);
    GdipDrawImageRect(ui.g,(GpImage*)bmp,x,y,side,side);
    GdipRestoreGraphics(ui.g,saved);GdipDeletePath(mask);
}
static void drawPortrait(float x,float y,float side,BOOL preview){
    paintFace(preview && previewPortrait?previewPortrait:customPortrait?customPortrait:defaultPortrait,x,y,side);
}
static BOOL portraitPixels(GpBitmap *bmp,BYTE *bytes,BOOL write){
    GpRect area={0,0,PORTRAIT_SIDE,PORTRAIT_SIDE};
    BitmapData data={0};
    if(GdipBitmapLockBits(bmp,&area,write?ImageLockModeWrite:ImageLockModeRead,PixelFormat32bppARGB,&data)!=Ok)return FALSE;
    for(int y=0;y<PORTRAIT_SIDE;y++){
        BYTE *row=(BYTE*)data.Scan0+y*data.Stride,*buf=bytes+y*PORTRAIT_SIDE*4;
        if(write)memcpy(row,buf,PORTRAIT_SIDE*4);
        else memcpy(buf,row,PORTRAIT_SIDE*4);
    }
    return GdipBitmapUnlockBits(bmp,&data)==Ok;
}
static GpBitmap *emptyPortrait(void){
    GpBitmap *out=NULL;
    if(GdipCreateBitmapFromScan0(PORTRAIT_SIDE,PORTRAIT_SIDE,0,PixelFormat32bppARGB,NULL,&out)!=Ok)return NULL;
    return out;
}
static GpBitmap *portraitFromPixels(BYTE *bytes){
    GpBitmap *bmp=emptyPortrait();
    if(bmp && !portraitPixels(bmp,bytes,TRUE))freePortrait(&bmp);
    return bmp;
}
static void switchPortrait(GpBitmap *image,HICON icon){
    HICON old=personalIcon;
    personalIcon=icon;
    tray.hIcon=icon?icon:LoadIconW(instance,MAKEINTRESOURCEW(ID_ICON));
    SendMessageW(window,WM_SETICON,ICON_SMALL,(LPARAM)tray.hIcon);
    SendMessageW(window,WM_SETICON,ICON_BIG,(LPARAM)tray.hIcon);
    if(hasIcon)Shell_NotifyIconW(NIM_MODIFY,&tray);
    if(old)DestroyIcon(old);
    freePortrait(&customPortrait);
    customPortrait=image;activeIndex=image?-1:0;
    repaint();
}
static void loadPersonalIcon(void){
    BYTE bytes[PORTRAIT_BYTES];DWORD size=sizeof(bytes);
    if(RegGetValueW(HKEY_CURRENT_USER,CONFIG,L"Portrait6",RRF_RT_REG_BINARY,NULL,bytes,&size))return;
    GpBitmap *image=NULL;
    int index=-1;
    if(size==1 && bytes[0]>=1 && bytes[0]<FACE_COUNT){
        index=bytes[0];
        GpBitmap *face=faceBitmap(index);
        if(!face || GdipCloneImage((GpImage*)face,(GpImage**)&image)!=Ok)return;
    }else if(size==sizeof(bytes))image=portraitFromPixels(bytes);
    else return;
    HICON icon=NULL;
    if(image && GdipCreateHICONFromBitmap(image,&icon)==Ok){switchPortrait(image,icon);activeIndex=index;}
    else freePortrait(&image);
}
static BOOL applyPortrait(BOOL reset){
    if(reset || (previewPortrait && previewIndex==0)){
        LONG result=RegDeleteKeyValueW(HKEY_CURRENT_USER,CONFIG,L"Portrait6");
        if(result && result!=ERROR_FILE_NOT_FOUND)return FALSE;
        clearPreview();switchPortrait(NULL,NULL);
        return TRUE;
    }
    BYTE bytes[PORTRAIT_BYTES];
    HICON icon=NULL;
    if(!previewPortrait)return FALSE;
    DWORD length=sizeof(bytes);
    if(previewIndex>0){bytes[0]=(BYTE)previewIndex;length=1;}
    else if(!portraitPixels(previewPortrait,bytes,FALSE))return FALSE;
    if(GdipCreateHICONFromBitmap(previewPortrait,&icon)!=Ok)return FALSE;
    if(!storeValue(L"Portrait6",REG_BINARY,bytes,length)){DestroyIcon(icon);return FALSE;}
    switchPortrait(previewPortrait,icon);activeIndex=previewIndex;
    previewPortrait=NULL;previewIndex=-1;
    return TRUE;
}
static GpBitmap *cropPortrait(GpBitmap *src){
    GpImage *image=(GpImage*)src;
    UINT w=0,h=0;
    if(GdipGetImageWidth(image,&w)!=Ok || GdipGetImageHeight(image,&h)!=Ok ||
       !w || !h || w>16384 || h>16384 || (ULONGLONG)w*h>50000000)return NULL;
    UINT side=w<h?w:h;
    GpBitmap *out=emptyPortrait();GpGraphics *g=NULL;
    if(!out)return NULL;
    BOOL ok=GdipGetImageGraphicsContext((GpImage*)out,&g)==Ok &&
        GdipGraphicsClear(g,0xff0a5769)==Ok &&
        GdipSetInterpolationMode(g,InterpolationModeHighQualityBicubic)==Ok &&
        GdipDrawImageRectRectI(g,image,0,0,PORTRAIT_SIDE,PORTRAIT_SIDE,(w-side)/2,(h-side)/2,
                              side,side,UnitPixel,NULL,NULL,NULL)==Ok;
    if(g)GdipDeleteGraphics(g);
    if(!ok){freePortrait(&out);return NULL;}
    // Apply EXIF orientation to the small centered crop, not a full camera frame.
    UINT size=0;
    if(GdipGetPropertyItemSize(image,0x112,&size)==Ok && size>=sizeof(PropertyItem)+2 && size<=256){
        PropertyItem *p=malloc(size);
        if(p && GdipGetPropertyItem(image,0x112,size,p)==Ok && p->length==2 && p->type==3 && p->value){
            WORD direction=*(WORD*)p->value;
            static const RotateFlipType transform[]={RotateNoneFlipNone,RotateNoneFlipNone,RotateNoneFlipX,
                Rotate180FlipNone,RotateNoneFlipY,Rotate90FlipX,Rotate90FlipNone,Rotate270FlipX,Rotate270FlipNone};
            if(direction>=2 && direction<=8)GdipImageRotateFlip((GpImage*)out,transform[direction]);
        }
        free(p);
    }
    return out;
}
static GpBitmap *readPortrait(const WCHAR *path){
    WIN32_FILE_ATTRIBUTE_DATA info;
    if(!GetFileAttributesExW(path,GetFileExInfoStandard,&info) || info.nFileSizeHigh ||
        !info.nFileSizeLow || info.nFileSizeLow>32*1024*1024)return NULL;
    GpBitmap *source=NULL,*result=NULL;
    if(GdipCreateBitmapFromFile(path,&source)!=Ok)return NULL;
    GUID format;
    if(GdipGetImageRawFormat((GpImage*)source,&format)==Ok &&
       (IsEqualGUID(&format,&ImageFormatJPEG) || IsEqualGUID(&format,&ImageFormatPNG)))
        result=cropPortrait(source);
    freePortrait(&source);
    return result;
}
static void pickPortrait(void){
    WCHAR path[MAX_PATH]={0};
    OPENFILENAMEW dlg={0};dlg.lStructSize=sizeof(dlg);dlg.hwndOwner=window;
    dlg.lpstrTitle=L"选择 EchoDot 图标";dlg.lpstrFile=path;dlg.nMaxFile=MAX_PATH;
    dlg.lpstrFilter=L"PNG 或 JPEG 图片\0*.png;*.jpg;*.jpeg\0";
    dlg.Flags=OFN_FILEMUSTEXIST|OFN_PATHMUSTEXIST|OFN_NOCHANGEDIR|OFN_DONTADDTORECENT;
    if(!GetOpenFileNameW(&dlg) || locked || view.page!=4)return;
    clearPreview();previewPortrait=readPortrait(path);
    if(!previewPortrait)MessageBoxW(window,L"请使用 32 MB、5000 万像素以内的 PNG 或 JPEG 图片。",L"无法读取图标",MB_ICONWARNING);
}
