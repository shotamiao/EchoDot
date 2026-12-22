#pragma once
#include <windows.h>
#include <wchar.h>
#include "foreground.h"

typedef struct {
    int mode,minutes;
    BOOL peers;
    LONGLONG until;
    WCHAR rules[2049];
} Policy;
static const WCHAR *privateWords[]={
    L"银行",L"网银",L"信用卡",L"支付",L"理财",L"证券",L"钱包",L"密码",L"保险箱",L"身份验证",L"验证器",L"口令",L"密钥",L"医疗",L"健康",L"银行家",L"政务",L"税务",L"社保",L"Bank",L"Alipay",L"Wallet",L"PayPal",L"WeChatPay",L"KeePass",L"Bitwarden",L"1Password",L"LastPass",L"Dashlane",L"Enpass",L"Password",L"Authy",L"Authenticator",L"Authy",L"Aegis",L"Proton Pass",L"ProtonPass",L"Vault",L"Credential",L"Google Auth",L"OneAuth",L"Yubico",L"SafeInCloud",L"Token2",L"Microsoft Auth",L"com.azure.authenticator",L"authenticator2",L"com.eg.android.AlipayGphone",L"com.icbc",L"com.chinamworld",L"com.cmbchina"
};
static const struct Category{const WCHAR *title,*names;} categories[]={
    {L"正在写代码",L"Visual Studio Code|VS Code Insiders|Visual Studio|Cursor|Codex|IntelliJ IDEA|PyCharm|Android Studio|Acode|GitHub|Unity|Windows 终端|PowerShell|Termux|Notepad++"},
    {L"正在浏览网页",L"Chrome|Google Chrome|Edge|Microsoft Edge|Firefox|Brave|Opera|Vivaldi|360 安全浏览器|QQ 浏览器|浏览器|小米浏览器|华为浏览器|Via|夸克|三星浏览器"},
    {L"正在聊天",L"微信|WeChat|QQ|TIM|钉钉|飞书|Telegram|Discord|WhatsApp|Signal|Messages|信息|微信分身|企业微信"},
    {L"正在听音乐",L"Spotify|网易云音乐|QQ 音乐|QQ音乐|酷狗音乐|Apple Music|YouTube Music|酷我音乐"},
    {L"正在看视频",L"PotPlayer|VLC|哔哩哔哩|bilibili|YouTube|腾讯视频|爱奇艺|抖音|优酷|快手"},
    {L"正在玩游戏",L"Steam|原神|崩坏 星穹铁道|绝区零|英雄联盟|王者荣耀|和平精英|Minecraft|我的世界|星穹铁道|崩坏：星穹铁道"},
    {L"正在创作",L"Adobe Photoshop|Photoshop|画图|Blender|OBS Studio|剪映|醒图|相机|Canva|Figma|Krita"},
    {L"正在办公",L"Microsoft Word|Microsoft Excel|Microsoft PowerPoint|WPS Office|WPS|Notion|备忘录|记事本|石墨文档|OneNote"},
    {L"正在阅读",L"微信读书|Kindle|阅读|番茄免费小说|掌阅|阅读器"}
};
static BOOL matchesWord(const WCHAR *value,const WCHAR *word){
    size_t n=wcslen(word);
    for(;*value;value++)if(!_wcsnicmp(value,word,n))return TRUE;
    return FALSE;
}
static WCHAR *trimRule(WCHAR *s){
    while(*s==L' '||*s==L'\t')s++;
    size_t n=wcslen(s);
    while(n && wcschr(L" \t\r",s[n-1]))s[--n]=0;
    return s;
}
static BOOL parsePolicy(const WCHAR *rules,const WCHAR *name,WCHAR action[49]){
    WCHAR copy[2049],*seen[40];int count=0;
    if(wcslen(rules)>2048)return FALSE;
    wcscpy(copy,rules);action[0]=0;
    WCHAR *line=copy;
    while(line){
        WCHAR *next=wcschr(line,L'\n');
        if(next)*next++=0;
        WCHAR *key=trimRule(line);
        line=next;
        if(!*key)continue;
        WCHAR *value=wcschr(key,L'=');
        if(!value || count==40)return FALSE;
        *value++=0;key=trimRule(key);value=trimRule(value);
        if(!*key || wcslen(key)>48 || wcschr(key,L'\r'))return FALSE;
        for(int i=0;i<count;i++)if(!_wcsicmp(key,seen[i]))return FALSE;
        seen[count++]=key;
        if(wcscmp(value,L"原名") && wcscmp(value,L"分类") && wcscmp(value,L"隐藏") && wcscmp(value,L"隐身") &&
           (wcsncmp(value,L"正在",2) || !value[2] || wcslen(value)>20 || wcspbrk(value,L" .") || !validProduct(value)))return FALSE;
        if(!_wcsicmp(key,name))wcscpy(action,value);
    }
    return TRUE;
}
// Return TRUE for an invisible device, otherwise return the safe label in place.
static BOOL policyDecide(WCHAR name[49],const WCHAR *id,int mode,const WCHAR *rules){
    WCHAR action[49]={0};
    if(mode==3){name[0]=0;return TRUE;}
    if(!*name || !parsePolicy(rules,name,action)){name[0]=0;return FALSE;}
    if(!wcscmp(action,L"隐身")){name[0]=0;return TRUE;}
    for(size_t i=0;i<ARRAYSIZE(privateWords);i++)
        if(matchesWord(name,privateWords[i]) || matchesWord(id,privateWords[i])){name[0]=0;return FALSE;}
    if(!wcscmp(action,L"隐藏") || (!*action && mode==2)){name[0]=0;return FALSE;}
    if(!wcscmp(action,L"原名") || (!*action && mode==0))return FALSE;
    if(!wcsncmp(action,L"正在",2)){wcscpy(name,action);return FALSE;}
    for(size_t i=0;i<ARRAYSIZE(categories);i++){
        const WCHAR *word=categories[i].names;
        while(*word){
            size_t n=wcscspn(word,L"|");
            if(wcslen(name)==n && !_wcsnicmp(word,name,n)){wcscpy(name,categories[i].title);return FALSE;}
            word+=n;if(*word)word++;
        }
    }
    name[0]=0;return FALSE;
}
static BOOL awayAfter(int minutes,int idle){return minutes>0 && idle>=minutes*60;}
