package io.github.lif0.ambientdash;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

/** Read the GT6 EventCenter feed without replacing the OEM dashboard's single callback. */
final class VehicleData extends BroadcastReceiver {
    private static final String ACTION = "com.szchoiceway.eventcenter.EventUtils.ZXW_SENDBROADCAST8902MOD";
    private static final String KEY = ACTION + "_";
    private static final String ALERT = "com.szchoiceway.ACTION_TXZ_VOICE__BROADCAST";
    private static final String GEAR = "ZXW_ACTION_GEAR_TYPE_CHANGE";
    private static final Uri SYSVAR = Uri.parse("content://com.szchoiceway.eventcenter.SysVarProvider/SysVar");
    private final Context context;
    private final DashboardRefresh refresh;
    private final Gt6Temperatures temperatures;
    private final Runnable speedChanged;
    private boolean registered;
    private JSONObject gauges, switches;
    private long gaugeTime, doorTime, fuelTime;
    private boolean doorOpen, lowFuel;
    private int generation;

    VehicleData(Context context, Runnable speedChanged) {
        this.context = context.getApplicationContext();
        this.speedChanged = speedChanged;
        refresh = new DashboardRefresh(this.context);
        temperatures = new Gt6Temperatures(this.context);
    }

    synchronized void start() {
        if (registered || !"GT6-CAR".equals(Build.MODEL)) return;
        // Only accept senders with this system permission. BMW Screen never requests it.
        String senderPermission = "android.permission.INJECT_EVENTS";
        IntentFilter filter = new IntentFilter(ACTION);
        filter.addAction(ALERT);
        filter.addAction(GEAR);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(this, filter, senderPermission, null, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(this, filter, senderPermission, null);
            }
            registered = true;
            refresh.start();
            int current = ++generation;
            new Thread(() -> readSwitches(current), "GT6 indicators").start();
        } catch (SecurityException e) {
            Log.w("BMW Screen", "GT6 data unavailable", e);
        }
    }

    // Changes to the lights, parking brake and belt can be minutes apart.
    // Seed these from EventCenter until the first live 0x10 message.
    private void readSwitches(int current) {
        String[] keys = {"KESAIWEI_RECORD_BELT", "KESAIWEI_RECORD_PARK", "KSW_DATA_SMALL_LIGHT_ON"};
        JSONObject data = new JSONObject();
        try (Cursor cursor = context.getContentResolver().query(SYSVAR, null,
                "keyname IN (?,?,?)", keys, null)) {
            if (cursor == null) return;
            int name = cursor.getColumnIndexOrThrow("keyname");
            int value = cursor.getColumnIndexOrThrow("keyvalue");
            while (cursor.moveToNext()) {
                String key = cursor.getString(name), raw = cursor.getString(value);
                if (!"1".equals(raw) && !"0".equals(raw)) continue;
                boolean on = "1".equals(raw);
                if (keys[0].equals(key)) data.put("belt", on);
                if (keys[1].equals(key)) data.put("brake", on);
                if (keys[2].equals(key)) data.put("lights", on);
            }
            synchronized (this) {
                if (registered && generation == current && switches == null) switches = data;
            }
        } catch (RuntimeException | JSONException e) {
            Log.w("BMW Screen", "GT6 indicator snapshot unavailable", e);
        }
    }

    synchronized void stop() {
        temperatures.stop();
        refresh.stop();
        if (registered) context.unregisterReceiver(this);
        registered = false;
        switches = null;
        doorOpen = lowFuel = false;
    }

    @Override public synchronized void onReceive(Context ignored, Intent intent) {
        if (!registered) return;
        JSONObject data = new JSONObject();
        try {
            if (GEAR.equals(intent.getAction())) {
                refresh.gearChanged(intent.getIntExtra(GEAR + "_EXTRA", -1));
                speedChanged.run();
                return;
            }
            if (ALERT.equals(intent.getAction())) {
                String name = intent.getStringExtra(ALERT + "_KEY");
                int value = intent.getIntExtra(ALERT + "_VALUE", -1);
                if (value != 0 && value != 1) return;
                if ("door".equals(name)) {
                    doorOpen = value == 1;
                    doorTime = SystemClock.elapsedRealtime();
                } else if ("oil".equals(name)) {
                    lowFuel = value == 1;
                    fuelTime = SystemClock.elapsedRealtime();
                }
                return;
            }
            if (!ACTION.equals(intent.getAction())) return;
            switch (intent.getIntExtra(KEY + "EXTRA", -1)) {
                case 0x19:
                    // The speed and range fields are metric even when GT6 appends "mile".
                    data.put("speed", intent.getIntExtra(KEY + "ShunShiSuDu", -1));
                    data.put("rpm", intent.getIntExtra(KEY + "fadongjizhuansu", -1));
                    data.put("fuel", intent.getStringExtra(KEY + "youLiang"));
                    data.put("range", intent.getStringExtra(KEY + "xushilicheng"));
                    data.put("temperature", intent.getStringExtra(KEY + "huanjinwendu"));
                    boolean changed = gauges == null || gauges.optInt("speed") != data.optInt("speed");
                    gauges = data;
                    gaugeTime = SystemClock.elapsedRealtime();
                    if (changed) speedChanged.run();
                    break;
                case 0x10:
                    flag(data, intent, "belt", "anquandai");
                    flag(data, intent, "brake", "shousha");
                    flag(data, intent, "lights", "dadeng");
                    switches = data;
                    break;
            }
        } catch (JSONException | RuntimeException e) {
            Log.w("BMW Screen", "Invalid GT6 message", e);
        }
    }

    private static void flag(JSONObject data, Intent intent, String name, String suffix)
            throws JSONException {
        if (intent.hasExtra(KEY + suffix)) data.put(name, intent.getBooleanExtra(KEY + suffix, false));
    }

    // Called on the WebView bridge thread. Never persist telemetry across sessions.
    synchronized void leavePanel() {
        temperatures.stop();
    }

    synchronized String read(boolean foreground, boolean speedPanel) {
        long now = SystemClock.elapsedRealtime();
        if (registered && (gauges == null || now - gaugeTime >= 1000)) refresh.request();
        try {
            JSONObject result = new JSONObject();
            String gear = registered ? refresh.gear() : null;
            if (registered && foreground) {
                temperatures.speedPanel = speedPanel;
                Gt6Sample.Reading sample = temperatures.read(now);
                if (sample != null) {
                    if (speedPanel && "D".equals(gear) && sample.liveSpeed != null && gauges != null &&
                            now - gaugeTime < 1200 && gauges.optInt("speed", 0) > 0) {
                        result.put("liveSpeed", sample.liveSpeed);
                    }
                    result.put("coolantC", sample.coolantC);
                    result.put("oilC", sample.oilC);
                    result.put("doorMask", sample.doorMask);
                    result.put("distanceKm", sample.distanceKm);
                    result.put("batteryMv", sample.batteryMv);
                }
            }
            if (registered) result.put("gear", gear);
            if (gauges != null) {
                result.put("gauges", gauges);
                result.put("age", (now - gaugeTime) / 1000);
            }
            result.put("switches", switches);
            if (doorOpen && now - doorTime < 70000) result.put("doorOpen", true);
            if (lowFuel && now - fuelTime < 70000) result.put("lowFuel", true);
            return result.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }
}
