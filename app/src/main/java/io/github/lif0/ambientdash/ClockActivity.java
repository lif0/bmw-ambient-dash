package io.github.lif0.ambientdash;

import android.app.Activity;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;

public final class ClockActivity extends Activity {
    private ClockFace face;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        face = new ClockFace(this, this::finish);
        face.setKeepScreenOn(true);
        face.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(face);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("askedForShortcut", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedForShortcut", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // A late BOOT_COMPLETED must not reopen a clock the driver already dismissed.
        if (Build.VERSION.SDK_INT >= 24) {
            int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            getSharedPreferences("startup", MODE_PRIVATE).edit().putInt("opened_boot", boot).apply();
        }
        face.onResume();
        ShadeShortcut.show(this);
    }

    @Override
    protected void onPause() {
        face.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        face.dispose();
        super.onDestroy();
    }
}
