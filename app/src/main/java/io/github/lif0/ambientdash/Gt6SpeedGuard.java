package io.github.lif0.ambientdash;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ResultReceiver;
import android.os.SystemClock;

/** Only registered in the speed trial APK. Separate process, stop-only,
 * independent deadline even if the UI process dies or its main thread hangs. */
public final class Gt6SpeedGuard extends Service {
    private boolean running;
    private volatile long last;
    private volatile boolean released;
    private volatile ResultReceiver controller;
    private final ResultReceiver pulse = new ResultReceiver(null) {
        @Override protected void onReceiveResult(int code, Bundle data) {
            if (code == 0) released = true;
            else if (data != null) {
                long t = data.getLong("time", -1);
                long now = SystemClock.elapsedRealtime();
                if (!released && t > last && t <= now && now - t < 400 && now - last < Gt6Speed.LEASE_MS) {
                    last = t;
                    controller.send(3, data);
                }
            }
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (running) return START_NOT_STICKY;
        ResultReceiver callback = intent == null ? null : intent.getParcelableExtra("callback");
        if (callback == null) { stopSelf(); return START_NOT_STICKY; }
        running = true;
        new Thread(() -> watch(callback), "GT6 speed backup stop").start();
        return START_NOT_STICKY;
    }

    private void watch(ResultReceiver callback) {
        boolean stopped = false;
        try (Gt6Link link = new Gt6Link(getApplicationContext())) {
            link.connect();
            long start = SystemClock.elapsedRealtime();
            last = start;
            controller = callback;
            Bundle info = new Bundle();
            info.putLong("deadline", start + Gt6Speed.LEASE_MS);
            info.putParcelable("pulse", pulse);
            try {
                callback.send(1, info);
                while (!released && Gt6Speed.leased(start, last, SystemClock.elapsedRealtime())) {
                    SystemClock.sleep(50);
                }
            } finally {
                link.mirror(false);
                stopped = true;
            }
        } catch (Exception ignored) {
            // The controller will not repeat an unconfirmed trial.
        } finally {
            callback.send(stopped ? 2 : 0, null);
            stopSelf();
        }
    }
}
