package me.echodot.presence;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final String PROJECT = "https://github.com/shotamiao/EchoDot";
    private static final int DARK = 0xff172e2a, GRAY = 0xff546763, TEAL = 0xff00685d;
    private SharedPreferences prefs;
    private EditText url, key;
    private Button action;
    private CheckBox share, power, headset;
    private boolean waitingForAccess;
    private TextView status, detail, privacy;
    private LinearLayout body, panel;
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable bg(int color, int radius, int line) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (line != 0) shape.setStroke(dp(1), line);
        return shape;
    }

    private void add(LinearLayout parent, View view, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(margin);
        parent.addView(view, p);
    }

    private TextView label(LinearLayout parent, String text, int size, int color, int margin) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(dp(2), 1f);
        add(parent, v, margin);
        return v;
    }

    private EditText field(String hint, boolean secret) {
        EditText v = new EditText(this);
        v.setHint(hint);
        v.setHintTextColor(0xff788784);
        v.setTextColor(DARK);
        v.setTextSize(15);
        v.setSingleLine(true);
        v.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD :
            InputType.TYPE_TEXT_VARIATION_URI) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        v.setSaveEnabled(false);
        v.setBackground(bg(Color.WHITE, 12, 0xffcddbd6));
        v.setPadding(dp(14),dp(14),dp(14),dp(14));
        v.setMinHeight(dp(52));
        add(body, v, 8);
        return v;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("device", 0);
        ScrollView page = new ScrollView(this);
        page.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        page.addView(body, new ScrollView.LayoutParams(-1,-2));
        body.setPadding(dp(24),dp(24),dp(24),dp(32));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            page.setOnApplyWindowInsetsListener((v,insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                int h = Math.max(0, (getResources().getDisplayMetrics().widthPixels - dp(540))/2);
                v.setPadding(i.left+h,i.top,i.right+h,i.bottom);
                return insets;
            });
        }
        TextView header = label(body, "EchoDot v0.3", 25, DARK, 0);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.logo, 0, 0, 0);
        header.setCompoundDrawablePadding(dp(12));
        header.setGravity(Gravity.CENTER_VERTICAL);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20),dp(18),dp(20),dp(18));
        add(body, panel, 22);
        status = label(panel, "", 20, DARK, 0);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        detail = label(panel, "", 14, GRAY, 6);

        label(body, "服务地址", 14, DARK, 26);
        url = field("https://status.example.com", false);
        url.setText(prefs.getString("url",""));
        label(body, "本机密钥  ·  每台设备单独配置", 14, DARK, 18);
        key = field("粘贴分配给这台手机的密钥", true);
        key.setText(prefs.getString("key",""));
        share=new CheckBox(this);
        share.setText("  在状态页公开当前应用名");
        share.setTextSize(15);
        share.setTextColor(DARK);
        share.setMinHeight(dp(48));
        share.setSaveEnabled(false);
        share.setOnClickListener(v -> changeShare());
        add(body,share,14);
        privacy=label(body,"",13,GRAY,0);
        privacy.setPadding(dp(8),0,dp(4),dp(4));
        power=option("公开手机电量和充电状态");
        power.setOnClickListener(v->saveChoice("power",power.isChecked()));
        headset=option("公开蓝牙耳机连接状态和可用电量");
        headset.setOnClickListener(v->{
            if (!headset.isChecked() || DevicePower.allowed(this)) {
                saveChoice("headset",headset.isChecked());
                return;
            }
            headset.setChecked(false);
            if (Build.VERSION.SDK_INT>=31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},2);
        });
        label(body,"只读取已连接的蓝牙耳机，不上传名称和地址。部分耳机仅能显示已连接。电量随心跳更新，锁屏后也可同步。",13,GRAY,0);
        CheckBox boot = new CheckBox(this);
        boot.setText("  开机解锁后自动恢复同步");
        boot.setTextSize(15);
        boot.setTextColor(DARK);
        boot.setMinHeight(dp(48));
        boot.setChecked(prefs.getBoolean("boot",true));
        boot.setOnCheckedChangeListener((v,on) -> prefs.edit().putBoolean("boot",on).apply());
        add(body,boot,12);
        action = new Button(this);
        action.setTextSize(16);
        action.setMinHeight(dp(54));
        action.setOnClickListener(v -> toggle());
        add(body, action, 12);
        label(body, "公开页会显示最后在线时间和最近 24 小时的在线时段。锁屏隐藏应用名，深度休眠可能延迟更新。", 13, GRAY, 18);
        Button project = new Button(this, null, android.R.attr.borderlessButtonStyle);
        project.setAllCaps(false);
        project.setText("开发者 shotamiao  ·  GitHub 项目 ↗");
        project.setTextColor(TEAL);
        project.setTextSize(14);
        project.setMinHeight(dp(48));
        project.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(PROJECT)));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                TextView link = new TextView(this);
                link.setText(PROJECT);
                link.setTextIsSelectable(true);
                link.setPadding(dp(24), dp(16), dp(24), dp(8));
                new AlertDialog.Builder(this).setTitle("EchoDot · 开发者 shotamiao")
                    .setView(link).setPositiveButton("关闭", null).show();
            }
        });
        add(body, project, 8);
        setContentView(page);
        if (state != null) {
            url.setText(state.getString("draft", url.getText().toString()));
            waitingForAccess=state.getBoolean("waitingForAccess");
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("draft",url.getText().toString());
        state.putBoolean("waitingForAccess",waitingForAccess);
    }

    @Override protected void onResume() {
        super.onResume();
        Pulse.listener = this::render;
        if (waitingForAccess) {
            waitingForAccess=false;
            boolean granted=Foreground.allowed(this);
            saveShare(granted);
            if (!granted) Toast.makeText(this,"未获得权限，应用名分享已关闭。",Toast.LENGTH_LONG).show();
        } else if (prefs.getBoolean("share",false) && !Foreground.allowed(this)) {
            saveShare(false);
        }
        if (prefs.getBoolean("headset",false) && !DevicePower.allowed(this)) saveChoice("headset",false);
        render();
    }

    @Override protected void onPause() {
        Pulse.listener = null;
        if (Pulse.active && !Pulse.stopping && prefs.getBoolean("share",false)) {
            try { startService(new Intent(this,Pulse.class).setAction(Pulse.LEAVE)); }
            catch (IllegalStateException ignored) { /* The periodic update still runs. */ }
        }
        super.onPause();
    }

    private void render() {
        boolean running = Pulse.active || Pulse.stopping;
        status.setText(Pulse.status);
        detail.setText(Pulse.detail);
        panel.setBackground(bg(Pulse.active ? 0xffd9f4e8 : 0xffe5ecea, 18, 0));
        action.setEnabled(!Pulse.stopping);
        action.setText(Pulse.stopping ? "正在暂停…" : running ? "暂停同步" : "保存并开始同步");
        action.setTextColor(running ? TEAL : Color.WHITE);
        action.setBackground(bg(running ? 0xffe0ede9 : TEAL, 14, 0));
        url.setEnabled(!running);
        key.setEnabled(!running);
        share.setEnabled(!Pulse.stopping);
        power.setEnabled(!Pulse.stopping);
        headset.setEnabled(!Pulse.stopping);
        power.setChecked(prefs.getBoolean("power",false));
        headset.setChecked(prefs.getBoolean("headset",false) && DevicePower.allowed(this));
        boolean sharing=prefs.getBoolean("share",false);
        share.setChecked(sharing);
        privacy.setText(sharing ? "解锁时约每分钟更新应用名。取消勾选可停止分享。" :
            "可选。开启后需允许使用情况访问，只分享应用名称，不读取聊天、网页或屏幕内容。");
    }

    private CheckBox option(String caption) {
        CheckBox box=new CheckBox(this);
        box.setText("  "+caption);
        box.setTextSize(15);
        box.setTextColor(DARK);
        box.setMinHeight(dp(48));
        box.setSaveEnabled(false);
        add(body,box,4);
        return box;
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if (request!=2) return;
        boolean granted=results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED && DevicePower.allowed(this);
        saveChoice("headset",granted);
        if (!granted) Toast.makeText(this,"未获得附近设备权限，已关闭耳机分享。",Toast.LENGTH_LONG).show();
    }

    private void saveShare(boolean enabled) { saveChoice("share",enabled); }

    private void saveChoice(String setting,boolean enabled) {
        prefs.edit().putBoolean(setting,enabled).apply();
        if (Pulse.active && !Pulse.stopping) {
            startService(new Intent(this,Pulse.class).setAction(Pulse.CHANGE));
        }
        render();
    }

    private void changeShare() {
        if (!share.isChecked()) { saveShare(false);return; }
        share.setChecked(false);
        boolean allowed=Foreground.allowed(this);
        new AlertDialog.Builder(this)
            .setTitle("公开当前应用名")
            .setMessage("访客将看到前台应用的名称，例如“微信”或“Chrome”。不会上传聊天内容、网址或页面标题。锁屏时隐藏应用名，时间轴只记录在线时段。"+
                (allowed ? "" : "\n\n请在系统的使用情况访问设置中找到「EchoDot」并允许访问，然后返回。"))
            .setNegativeButton("取消",null)
            .setPositiveButton(allowed ? "开启分享" : "前往设置",(dialog,which)->{
                if (Foreground.allowed(this)) {saveShare(true);return;}
                waitingForAccess=true;
                try {
                    startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,
                        android.net.Uri.fromParts("package",getPackageName(),null)));
                } catch (ActivityNotFoundException | SecurityException e) {
                    try { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
                    catch (ActivityNotFoundException | SecurityException missing) {
                        waitingForAccess=false;
                        Toast.makeText(this,"请在系统设置中手动允许「EchoDot」访问使用情况。",Toast.LENGTH_LONG).show();
                    }
                }
            }).show();
    }

    private void toggle() {
        if (Pulse.stopping) return;
        Intent i = new Intent(this, Pulse.class);
        if (Pulse.active) {
            startService(i.setAction(Pulse.PAUSE));
            action.setEnabled(false);
            return;
        }
        String base = Beacon.normalize(url.getText().toString());
        String token = key.getText().toString().trim();
        if (base.isEmpty()) { url.setError("请填写自己部署的 HTTPS 根地址，不能使用示例域名、端口或路径"); url.requestFocus(); return; }
        if (!Beacon.validKey(token)) { key.setError("请仅粘贴等号后的 24 位手机密钥"); key.requestFocus(); return; }
        url.setText(base);
        key.setText(token);
        prefs.edit().putString("url",base).putString("key",token).putBoolean("enabled",true).apply();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(key.getWindowToken(),0);
        action.setEnabled(false);
        startForegroundService(i);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);
        }
    }
}
