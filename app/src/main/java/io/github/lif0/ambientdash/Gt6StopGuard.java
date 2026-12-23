package io.github.lif0.ambientdash;

import android.content.*;
import android.os.*;

/** Separate process with its own EventCenter binding. It can only request stop. */
public final class Gt6StopGuard extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        ResultReceiver callback = intent.getParcelableExtra("callback");
        if (callback == null) return;
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        new Thread(() -> {
            boolean sent = false;
            try (Gt6Link link = new Gt6Link(app)) {
                link.connect();
                long at = SystemClock.elapsedRealtime() + 3200;
                Bundle data = new Bundle();
                data.putLong("deadline", at);
                try {
                    callback.send(1, data);
                    SystemClock.sleep(Math.max(0, at - SystemClock.elapsedRealtime()));
                } finally {
                    link.mirror(false);
                    sent = true;
                }
            } catch (Exception ignored) {
                // Report failure to the controlling instrumentation.
            } finally {
                callback.send(sent ? 2 : 0, null);
                pending.finish();
            }
        }, "GT6 backup stop").start();
    }
}
