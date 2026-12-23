package io.github.lif0.ambientdash;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.UserManager;

/** GT6 EventService disables receivers registered for BOOT_COMPLETED. */
public final class EarlyStartup extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            ShadeShortcut.show(app);
            return;
        }
        if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(intent.getAction())
                || Build.VERSION.SDK_INT < 24 || !"GT6-CAR".equals(Build.MODEL)) return;

        // Wait for credential storage before reading startup preferences or opening WebView.
        BroadcastReceiver unlocked = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                app.unregisterReceiver(this);
                ShadeShortcut.onBoot(app);
            }
        };
        app.registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
        // The user may already be unlocked when the early broadcast arrives.
        if (app.getSystemService(UserManager.class).isUserUnlocked()) {
            app.unregisterReceiver(unlocked);
            ShadeShortcut.onBoot(app);
        }
    }
}
