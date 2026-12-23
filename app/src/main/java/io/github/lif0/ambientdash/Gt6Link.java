package io.github.lif0.ambientdash;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class Gt6Link implements ServiceConnection, AutoCloseable {
    private static final String OEM = "com.szchoiceway.eventcenter";
    private static final String DESCRIPTOR = OEM + ".IEventService";
    private final Context app;
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile IBinder binder;
    private boolean bound;
    public Gt6Link(Context app) { this.app = app; }
    public void checkRecorderOff() {
        Uri uri = Uri.parse("content://com.szchoiceway.eventcenter.SysVarProvider/SysVar");
        try (Cursor c = app.getContentResolver().query(uri, new String[]{"keyvalue"},
                "keyname=?", new String[]{"KSW_COLLECT_CAN_DATA_SWITCH_INDEX"}, null)) {
            if (c == null || c.getCount() != 1 || !c.moveToFirst()
                    || !"0".equals(c.getString(c.getColumnIndexOrThrow("keyvalue"))))
                throw new IllegalStateException("recorder state");
        }
    }
    public void connect() throws Exception {
        if (!"GT6-CAR".equals(Build.MODEL)
                || !"QCOM-665-GT6-EAU-T16.00.050-userdebug-20260912.155629".equals(Build.DISPLAY)
                || !"1.0-2026-09-11:09-46".equals(app.getPackageManager().getPackageInfo(OEM, 0).versionName))
            throw new IllegalStateException("version " + Build.MODEL + " " + Build.DISPLAY + " "
                    + app.getPackageManager().getPackageInfo(OEM, 0).versionName);
        checkRecorderOff();
        bound = app.bindService(new Intent().setClassName(OEM, OEM + ".EventService"), this, 0);
        if (!bound || !ready.await(1800, TimeUnit.MILLISECONDS)
                || !DESCRIPTOR.equals(binder.getInterfaceDescriptor()))
            throw new IllegalStateException("no EventCenter");
    }
    @Override public void onServiceConnected(ComponentName name, IBinder service) {
        binder = service;
        ready.countDown();
    }
    @Override public void onServiceDisconnected(ComponentName name) { binder = null; }
    @Override public void close() { if (bound) app.unbindService(this); }
    // Only the two GT6 diagnostic mirror states used by EventCenter. No user payloads.
    public void mirror(boolean enabled) throws RemoteException {
        IBinder service = binder;
        if (service == null) throw new IllegalStateException("disconnected");
        Parcel request = Parcel.obtain(), reply = Parcel.obtain();
        try {
            request.writeInterfaceToken(DESCRIPTOR);
            byte state = (byte)(enabled ? 1 : 0);
            request.writeByteArray(new byte[]{(byte)0xf2, 0, 0x70, 3, 0x0f, state, state});
            if (!service.transact(119, request, reply, 0)) throw new IllegalStateException("unsupported");
            reply.readException();
        } finally {
            reply.recycle();
            request.recycle();
        }
    }
}
