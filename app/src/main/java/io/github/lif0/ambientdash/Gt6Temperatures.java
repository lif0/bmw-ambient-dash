package io.github.lif0.ambientdash;

import android.Manifest;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** One session shared by both vehicle pages. No file output or permission grant. */
final class Gt6Temperatures {
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private final Context app;
    private Session session;
    private boolean attempted;
    volatile boolean speedPanel;

    Gt6Temperatures(Context app) { this.app = app; }

    synchronized Gt6Sample.Reading read(long now) {
        if (!attempted) {
            attempted = true;
            if (Build.VERSION.SDK_INT == 33 && "GT6-CAR".equals(Build.MODEL)
                    && app.checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED) {
                session = new Session();
                session.lastPoll = now;
                session.start();
            }
        }
        if (session == null) return null;
        session.lastPoll = now;
        return session.data.read(now);
    }

    synchronized void stop() {
        attempted = false;
        if (session != null) {
            session.cancelled = true;
            session.data.close();
            session = null;
        }
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private final class Session extends Thread {
        final Gt6Sample data = new Gt6Sample();
        volatile long lastPoll;
        volatile boolean cancelled;

        Session() { super("GT6 temperatures"); }

        boolean visible() {
            return !cancelled && !data.failed() && now() - lastPoll < 1500;
        }

        boolean waitUntil(long time) throws InterruptedException {
            while (visible()) {
                long delay = time - now();
                if (delay <= 0) return true;
                Thread.sleep(Math.min(delay, 100));
            }
            return false;
        }

        private boolean claimTrial() {
            if (!speedPanel) return false;
            try {
                app.getPackageManager().getServiceInfo(new ComponentName(app, Gt6SpeedGuard.class), 0);
            } catch (PackageManager.NameNotFoundException normalBuild) {
                return false;
            }
            SharedPreferences prefs = app.getSharedPreferences("speed_trial", Context.MODE_PRIVATE);
            return !prefs.getBoolean("used", false) && prefs.edit().putBoolean("used", true).commit();
        }

        @Override public void run() {
            // A previous page may still be waiting for its backup stop.
            if (!BUSY.compareAndSet(false, true)) return;
            Process log = null;
            try (Gt6Link link = new Gt6Link(app)) {
                link.connect();
                if (!visible()) return;
                // The verified OEM EventCenter runs under android.uid.system.
                log = new ProcessBuilder("/system/bin/logcat", "-b", "main", "-v", "epoch",
                        "--uid=1000", "-T", "1", "-s", "SerialPortData:D").start();
                Process child = log;
                new Thread(() -> receive(child), "GT6 receive").start();
                long limit = now() + 30000;
                while (visible() && !data.ready(now()) && now() < limit) Thread.sleep(100);
                while (visible() && data.ready(now())) {
                    if (claimTrial()) {
                        if (!speedTrial(link) || !waitUntil(now() + Gt6Sample.INTERVAL)) return;
                        continue;
                    }
                    long next = now() + Gt6Sample.INTERVAL;
                    if (!measure(link) || !waitUntil(next)) return;
                }
            } catch (Exception ignored) {
                // Refused log access, unsupported firmware and disconnects leave the OEM gauges intact.
            } finally {
                data.close();
                if (log != null) log.destroy();
                BUSY.set(false);
            }
        }

        private boolean speedTrial(Gt6Link link) throws Exception {
            link.checkRecorderOff();
            Guard guard = new Guard();
            app.startService(new Intent(app, Gt6SpeedGuard.class).putExtra("callback", guard));
            if (!guard.armed.await(3, TimeUnit.SECONDS) || guard.pulse == null) return false;
            try {
                link.checkRecorderOff();
                long start = now();
                if (!visible() || !speedPanel || guard.deadline - start < 1000 || !data.armTrial(start)) return false;
                try {
                    link.mirror(true);
                    long nextPulse = start, checkAt = start + 1000;
                    while (visible() && speedPanel && guard.done.getCount() != 0) {
                        long t = now();
                        if (t - start >= Gt6Speed.LIMIT_MS || t - guard.lastAck > 800 ||
                                (t - start >= 1100 && !data.trialHealthy(t))) break;
                        if (t >= nextPulse) {
                            Bundle ping = new Bundle();
                            ping.putLong("time", t);
                            guard.pulse.send(1, ping);
                            nextPulse = t + 250;
                        }
                        if (t >= checkAt) {
                            link.checkRecorderOff();
                            checkAt = t + 1000;
                        }
                        Thread.sleep(40);
                    }
                } finally {
                    link.mirror(false);
                }
            } finally {
                guard.pulse.send(0, null);
                guard.done.await(4, TimeUnit.SECONDS);
            }
            return guard.sent && visible() && data.completed(now());
        }

        private void receive(Process log) {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(log.getInputStream()))) {
                String line;
                while (!cancelled && (line = input.readLine()) != null) {
                    data.line(line, System.currentTimeMillis(), now());
                }
            } catch (IOException ignored) {
                // Closing the page also closes the pipe.
            } finally {
                data.close();
            }
        }

        private boolean measure(Gt6Link link) throws Exception {
            link.checkRecorderOff();
            if (!visible() || !data.ready(now())) return false;
            Guard guard = new Guard();
            app.sendBroadcast(new Intent(app, Gt6StopGuard.class).putExtra("callback", guard)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
            if (!guard.armed.await(3, TimeUnit.SECONDS)) return false;
            try {
                link.checkRecorderOff();
                if (!visible() || guard.deadline - now() < 2400 || !data.arm(now())) return false;
                try {
                    link.mirror(true);
                    waitUntil(now() + 1600);
                } finally {
                    link.mirror(false);
                }
            } finally {
                guard.done.await(5, TimeUnit.SECONDS);
            }
            // Never repeat a sample after missing data or an unconfirmed stop.
            return guard.sent && visible() && data.completed(now());
        }
    }

    private static final class Guard extends ResultReceiver {
        final CountDownLatch armed = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(1);
        volatile long deadline;
        volatile long lastAck;
        volatile ResultReceiver pulse;
        volatile boolean sent;
        Guard() { super(null); }

        @Override protected void onReceiveResult(int code, Bundle data) {
            if (code == 1) {
                deadline = data.getLong("deadline");
                pulse = data.getParcelable("pulse");
                lastAck = deadline - Gt6Speed.LEASE_MS;
                armed.countDown();
            } else if (code == 3) {
                lastAck = data.getLong("time");
            } else {
                sent = code == 2;
                done.countDown();
            }
        }
    }
}
