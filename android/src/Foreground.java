package me.echodot.presence;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;

// Runs on Pulse's single network worker. The only retained values are a
// cursor and one candidate app. No activity/component names are accessed.
final class Foreground {
    private int generation=-1;
    private long cursor;
    private String current;

    static boolean allowed(Context context) {
        try {
            AppOpsManager ops=context.getSystemService(AppOpsManager.class);
            return ops!=null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),context.getPackageName())==AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static boolean unlocked(Context context) {
        PowerManager power=context.getSystemService(PowerManager.class);
        KeyguardManager screen=context.getSystemService(KeyguardManager.class);
        return power!=null && screen!=null && power.isInteractive() &&
            !screen.isKeyguardLocked() && !screen.isDeviceLocked();
    }

    String localId(){return current==null?"":current;}

    private void clear() {
        current=null;
        cursor=0;
    }

    private static UsageEvents events(UsageStatsManager manager,long start,long end) {
        if (Build.VERSION.SDK_INT>=35) {
            return manager.queryEvents(new UsageEventsQuery.Builder(start,end)
                .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,UsageEvents.Event.KEYGUARD_SHOWN,
                    UsageEvents.Event.DEVICE_SHUTDOWN).build());
        }
        return manager.queryEvents(start,end);
    }

    String sample(Context context, boolean enabled, int version) {
        if (generation!=version) { clear();generation=version; }
        if (!enabled || !unlocked(context) || !allowed(context)) { clear();return ""; }
        try {
            long now=System.currentTimeMillis();
            if (cursor==0 || cursor>now || now-cursor>600000L) {
                clear();
                cursor=now-Math.min(SystemClock.elapsedRealtime(),600000L);
            }
            UsageStatsManager usage=context.getSystemService(UsageStatsManager.class);
            if (usage==null) { clear();return ""; }
            UsageEvents recent=events(usage,Math.max(0,cursor-1000L),now);
            if (recent==null) { clear();return ""; }
            UsageEvents.Event event=new UsageEvents.Event();
            while (recent.hasNextEvent() && recent.getNextEvent(event)) {
                int type=event.getEventType();
                // ACTIVITY_RESUMED and ACTIVITY_PAUSED are the same numeric
                // events as MOVE_TO_FOREGROUND / BACKGROUND on Android 8–9.
                if (type==UsageEvents.Event.ACTIVITY_RESUMED) current=event.getPackageName();
                else if (type==UsageEvents.Event.ACTIVITY_PAUSED && current!=null &&
                         current.equals(event.getPackageName())) current=null;
                else if (type==UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                         type==UsageEvents.Event.KEYGUARD_SHOWN ||
                         type==UsageEvents.Event.DEVICE_SHUTDOWN) current=null;
            }
            cursor=now;
            if (current==null || current.isEmpty() || current.equals("android") ||
                current.equals("com.android.systemui") || current.contains("launcher") ||
                current.equals("com.miui.home") || current.equals("com.huawei.android.launcher"))
                return "";
            PackageManager pm=context.getPackageManager();
            ApplicationInfo app=pm.getApplicationInfo(current,0);
            CharSequence display=pm.getApplicationLabel(app);
            if (display==null || !unlocked(context) || !allowed(context)) return "";
            String label=Beacon.label(display.toString());
            // Some devices substitute the package ID when no friendly label is available.
            return current.equalsIgnoreCase(label) ? "" : label;
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            clear();
            return "";
        }
    }
}
