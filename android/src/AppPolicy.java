package me.echodot.presence;

import java.util.Locale;
import java.util.HashMap;

// No Android dependencies. Never return package ids or save observed names.
final class AppPolicy {
    private static final String[] sensitive="银行|网银|信用卡|支付|理财|证券|钱包|密码|保险箱|身份验证|验证器|口令|密钥|医疗|健康|银行家|政务|税务|社保|Bank|Alipay|Wallet|PayPal|WeChatPay|KeePass|Bitwarden|1Password|LastPass|Dashlane|Enpass|Password|Authy|Authenticator|Authy|Aegis|Proton Pass|ProtonPass|Vault|Credential|Google Auth|OneAuth|Yubico|SafeInCloud|Token2|Microsoft Auth|com.azure.authenticator|authenticator2|com.eg.android.AlipayGphone|com.icbc|com.chinamworld|com.cmbchina".toLowerCase(Locale.ROOT).split("\\|");
    private static final String[][] categories={
        {"正在写代码","Visual Studio Code|VS Code Insiders|Visual Studio|Cursor|Codex|IntelliJ IDEA|PyCharm|Android Studio|Acode|GitHub|Unity|Windows 终端|PowerShell|Termux|Notepad++"},
        {"正在浏览网页","Chrome|Google Chrome|Edge|Microsoft Edge|Firefox|Brave|Opera|Vivaldi|360 安全浏览器|QQ 浏览器|浏览器|小米浏览器|华为浏览器|Via|夸克|三星浏览器"},
        {"正在聊天","微信|WeChat|QQ|TIM|钉钉|飞书|Telegram|Discord|WhatsApp|Signal|Messages|信息|微信分身|企业微信"},
        {"正在听音乐","Spotify|网易云音乐|QQ 音乐|QQ音乐|酷狗音乐|Apple Music|YouTube Music|酷我音乐"},
        {"正在看视频","PotPlayer|VLC|哔哩哔哩|bilibili|YouTube|腾讯视频|爱奇艺|抖音|优酷|快手"},
        {"正在玩游戏","Steam|原神|崩坏 星穹铁道|绝区零|英雄联盟|王者荣耀|和平精英|Minecraft|我的世界|星穹铁道|崩坏：星穹铁道"},
        {"正在创作","Adobe Photoshop|Photoshop|画图|Blender|OBS Studio|剪映|醒图|相机|Canva|Figma|Krita"},
        {"正在办公","Microsoft Word|Microsoft Excel|Microsoft PowerPoint|WPS Office|WPS|Notion|备忘录|记事本|石墨文档|OneNote"},
        {"正在阅读","微信读书|Kindle|阅读|番茄免费小说|掌阅|阅读器"}
    };
    private static String fold(String s){return s.toLowerCase(Locale.ROOT);}
    static HashMap<String,String> parse(String rules){
        HashMap<String,String> result=new HashMap<>();
        if(rules.length()>2048)return null;
        for(String line:rules.split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            int split=line.indexOf('=');
            if(split<=0)return null;
            String name=line.substring(0,split).trim(),action=line.substring(split+1).trim();
            if(name.length()>48 || name.isEmpty() || name.indexOf('\r')>=0 ||
               !(action.equals("原名")||action.equals("分类")||action.equals("隐藏")||action.equals("隐身")||
                (action.startsWith("正在") && action.length()>2 && action.length()<=20 && action.equals(Beacon.label(action)) &&
                 !action.contains(".") && !action.contains(" "))))return null;
            if(result.put(fold(name),action)!=null || result.size()>40)return null;
        }
        return result;
    }
    // null means send only an offline transition. Empty means suppress the label.
    static String decide(String name,String id,int mode,String rules){
        if(mode==3)return null;
        HashMap<String,String> parsed=parse(rules);
        if(parsed==null||name==null||name.isEmpty())return "";
        String action=parsed.get(fold(name));
        if("隐身".equals(action))return null;
        String input=fold(name+" "+id);
        for(String word:sensitive)if(input.contains(word))return "";
        if("隐藏".equals(action))return "";
        if(action==null && mode==2)return "";
        if("原名".equals(action) || (action==null && mode==0))return Beacon.label(name);
        if(action!=null && action.startsWith("正在"))return action;
        for(String[] pair:categories)
            for(String item:pair[1].split("\\|"))if(item.equalsIgnoreCase(name))return pair[0];
        return "";
    }
    static boolean away(int minutes,long elapsed){
        return minutes>0 && elapsed>=minutes*60000L;
    }
}
