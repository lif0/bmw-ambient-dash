package io.github.lif0.gt6trial;

import android.app.Instrumentation;
import io.github.lif0.ambientdash.Gt6Link;
import io.github.lif0.ambientdash.Gt6StopGuard;
import android.content.*;
import android.os.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Self-targeted, one-shot test on the verified GT6. No launcher, storage or CAN TX. */
public final class Trial extends Instrumentation {
    private String mode;
    @Override public void onCreate(Bundle args) {
        mode = args.getString("mode", "check");
        start();
    }

    private final CountDownLatch armed = new CountDownLatch(1);
    private final CountDownLatch done = new CountDownLatch(1);
    private volatile long deadline;
    private volatile boolean backupSent;

    private final ResultReceiver callback = new ResultReceiver(null) {
        @Override public void onReceiveResult(int code, Bundle data) {
            if (code == 1) {
                deadline = data.getLong("deadline");
                armed.countDown();
            } else {
                backupSent = code == 2;
                done.countDown();
            }
        }
    };

    @Override public void onStart() {
        Bundle report = new Bundle();
        Context app = getTargetContext().getApplicationContext();
        boolean sample = "sample".equals(mode);
        boolean primarySent = false;
        try (Gt6Link link = new Gt6Link(app)) {
            link.connect();
            if ("check".equals(mode)) {
                report.putString("result", "verified");
            } else if (sample || "stop".equals(mode)) {
                app.sendBroadcast(new Intent(app, Gt6StopGuard.class).putExtra("callback", callback)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
                if (!armed.await(3, TimeUnit.SECONDS)) throw new IllegalStateException("guard unavailable");
                try {
                    if (sample) {
                        link.checkRecorderOff();
                        if (deadline - SystemClock.elapsedRealtime() < 2400)
                            throw new IllegalStateException("guard too late");
                        link.mirror(true);
                        SystemClock.sleep(1600);
                    }
                } finally {
                    link.mirror(false);
                    primarySent = true;
                }
                if (!done.await(5, TimeUnit.SECONDS) || !backupSent)
                    throw new IllegalStateException("backup not confirmed");
                report.putString("result", sample ? "sample_complete" : "stop_complete");
            } else throw new IllegalArgumentException("bad mode");
        } catch (Exception e) {
            report.putString("result", "failed " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        report.putBoolean("primary_stop", primarySent);
        report.putBoolean("guard_stop", backupSent);
        finish(0, report);
    }
}

