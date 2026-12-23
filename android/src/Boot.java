package me.echodot.presence;

import android.content.*;

public final class Boot extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        String a = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                || Intent.ACTION_TIME_CHANGED.equals(a) || Intent.ACTION_TIMEZONE_CHANGED.equals(a))
            LifeReminder.schedule(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences("device", 0);
        if ((Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a))
                && (prefs.getBoolean("enabled", false) || (prefs.getBoolean("space9",false)&&prefs.getBoolean("only9",false))) && prefs.getBoolean("boot", true)) {
            try {
                ctx.startForegroundService(new Intent(ctx, Pulse.class));
            } catch (IllegalStateException blocked) {
                // Some phones restrict auto-start. The activity offers manual restart.
            }
        }
    }
}
