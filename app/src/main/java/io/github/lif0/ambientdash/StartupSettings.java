package io.github.lif0.ambientdash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

public final class StartupSettings extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Автозапуск BMW Screen")
                .setOnCancelListener(ignored -> finish());
        if (Settings.canDrawOverlays(this)) {
            dialog.setMessage("Открывать часы и календарь после включения магнитолы?")
                    .setPositiveButton("Включить", (ignored, which) -> choose(true))
                    .setNegativeButton("Выключить", (ignored, which) -> choose(false));
        } else {
            dialog.setMessage("Разреши BMW Screen доступ «Поверх других приложений», затем снова открой настройки автозапуска.")
                    .setPositiveButton("Открыть доступ", (ignored, which) -> {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                        finish();
                    })
                    .setNegativeButton("Отмена", (ignored, which) -> finish());
        }
        dialog.show();
    }

    private void choose(boolean enabled) {
        if (enabled) {
            getPackageManager().setComponentEnabledSetting(new ComponentName(this, ShadeShortcut.class),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        }
        getSharedPreferences("startup", MODE_PRIVATE).edit().putBoolean("open_clock", enabled).apply();
        finish();
    }
}
