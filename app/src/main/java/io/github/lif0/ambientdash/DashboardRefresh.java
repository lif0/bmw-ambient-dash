package io.github.lif0.ambientdash;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Request the same instrument snapshot as Dashboard on the verified GT6 EventCenter build. */
final class DashboardRefresh implements ServiceConnection {
    private static final String PACKAGE = "com.szchoiceway.eventcenter";
    private static final String DESCRIPTOR = PACKAGE + ".IEventService";
    private static final String VERSION = "1.0-2026-09-11:09-46";
    private static final int SEND_MCU_DATA_KSW = 119;
    private static final int GET_GEAR_TYPE = 154;
    private static final String[] GEARS = {"P", "N", "D", "R"};
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final Context context;
    private boolean bound;
    private volatile IBinder service;
    private volatile boolean failed;
    private long lastRequest;
    private boolean pending;
    private String currentGear;
    private int gearRevision;
    private long nextGearRead;
    private boolean readingGear;

    DashboardRefresh(Context context) {
        this.context = context;
    }

    void start() {
        if (bound || failed) return;
        try {
            // OEM transactions are not stable across firmware versions.
            if (!VERSION.equals(context.getPackageManager().getPackageInfo(PACKAGE, 0).versionName)) return;
            Intent intent = new Intent().setClassName(PACKAGE, PACKAGE + ".EventService");
            bound = context.bindService(intent, this, 0);
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            Log.w("BMW Screen", "Passive GT6 feed only", e);
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (bound) service = binder;
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        service = null;
        gearChanged(-1);
    }

    void stop() {
        service = null;
        gearChanged(-1);
        if (bound) context.unbindService(this);
        bound = false;
    }

    synchronized void gearChanged(int value) {
        gearRevision++;
        currentGear = value >= 0 && value < GEARS.length ? GEARS[value] : null;
        nextGearRead = 0;
    }

    // The change broadcast is not sticky. Seed from EventCenter and recover missed events.
    synchronized String gear() {
        IBinder binder = service;
        long now = SystemClock.elapsedRealtime();
        if (binder != null && !readingGear && now >= nextGearRead) {
            int revision = gearRevision;
            nextGearRead = now + 1000;
            readingGear = true;
            WORKER.execute(() -> readGear(binder, revision));
        }
        return currentGear;
    }

    private void readGear(IBinder binder, int revision) {
        Parcel request = Parcel.obtain(), reply = Parcel.obtain();
        int value = -1;
        try {
            if (binder != service || !DESCRIPTOR.equals(binder.getInterfaceDescriptor())) return;
            request.writeInterfaceToken(DESCRIPTOR);
            if (binder.transact(GET_GEAR_TYPE, request, reply, 0)) {
                reply.readException();
                value = reply.readInt();
            }
        } catch (RemoteException | RuntimeException e) {
            Log.w("BMW Screen", "GT6 gear unavailable", e);
        } finally {
            request.recycle();
            reply.recycle();
            synchronized (this) {
                readingGear = false;
                if (binder == service && revision == gearRevision) {
                    currentGear = value >= 0 && value < GEARS.length ? GEARS[value] : null;
                }
            }
        }
    }

    // Only the visible instrument page calls this, and only between spontaneous updates.
    synchronized void request() {
        IBinder binder = service;
        long now = SystemClock.elapsedRealtime();
        if (binder == null || failed || pending || now - lastRequest < 1000) return;
        pending = true;
        lastRequest = now;
        WORKER.execute(() -> {
            Parcel request = Parcel.obtain(), reply = Parcel.obtain();
            try {
                if (binder != service || !DESCRIPTOR.equals(binder.getInterfaceDescriptor())) return;
                request.writeInterfaceToken(DESCRIPTOR);
                // Fixed GT6 instrument query. No parameters from WebView or calls to sendCanbusData.
                request.writeByteArray(new byte[]{(byte) 0xf2, 0, 0x68, 2, 5, 0});
                if (binder.transact(SEND_MCU_DATA_KSW, request, reply, 0)) reply.readException();
                else failed = true;
            } catch (RemoteException | RuntimeException e) {
                failed = true;
                Log.w("BMW Screen", "GT6 refresh unavailable, using broadcasts", e);
            } finally {
                request.recycle();
                reply.recycle();
                synchronized (DashboardRefresh.this) { pending = false; }
            }
        });
    }
}
