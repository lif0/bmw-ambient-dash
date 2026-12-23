package io.github.lif0.ambientdash;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

public final class ShadeShortcut extends BroadcastReceiver {
    private static final String CHANNEL = "dashboard_shortcut";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) onBoot(context);
    }

    static void onBoot(Context context) {
        show(context);
        SharedPreferences startup = context.getSharedPreferences("startup", Context.MODE_PRIVATE);
        if (!startup.getBoolean("open_clock", true) || !Settings.canDrawOverlays(context)) return;
        if (Build.VERSION.SDK_INT >= 24) {
            int boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            if (boot >= 0 && startup.getInt("opened_boot", -1) == boot) return;
        }
        context.startActivity(launchIntent(context));
    }

    private static Intent launchIntent(Context context) {
        return new Intent(context, ClockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    static void show(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    context.getString(R.string.shortcut_channel), NotificationManager.IMPORTANCE_DEFAULT);
            channel.setSound(null, null);
            manager.createNotificationChannel(channel);
            builder = new Notification.Builder(context, CHANNEL);
        } else {
            builder = new Notification.Builder(context);
        }
        builder.setSmallIcon(R.drawable.ic_clock_tile)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.shortcut_open))
                .setContentIntent(PendingIntent.getActivity(context, 0, launchIntent(context),
                        PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false);
        manager.notify(1, builder.build());
    }
}
