package io.github.lif0.ambientdash;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;

/** Shares the pending selection between the activity and the screen saver. */
final class WidgetSelection {
    private static WidgetSelection instance;
    private final SharedPreferences preferences;
    private final Map<String, Integer> pending = new HashMap<>();
    private final Handler worker;
    private final Runnable write = this::save;
    private long deadline;

    static synchronized WidgetSelection get(Context context) {
        if (instance == null) instance = new WidgetSelection(context.getApplicationContext());
        return instance;
    }

    private WidgetSelection(Context context) {
        preferences = context.getSharedPreferences("widget_selection", Context.MODE_PRIVATE);
        HandlerThread thread = new HandlerThread("Widget preferences");
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    synchronized int read(String deck, int legacy) {
        Integer recent = pending.get(deck);
        if (recent != null) return recent;
        if (preferences.contains(deck)) return preferences.getInt(deck, 0);
        if (legacy >= 0) select(deck, legacy);
        return legacy < 0 ? 0 : legacy;
    }

    synchronized void select(String deck, int index) {
        if (!(("timeDeck".equals(deck) || "screen".equals(deck)) && index >= 0 && index < 3)
                && !("dateDeck".equals(deck) && index >= 0 && index < 2)) return;
        pending.put(deck, index);
        deadline = SystemClock.uptimeMillis() + 5000;
        worker.removeCallbacks(write);
        worker.postAtTime(write, deadline);
    }

    private synchronized void save() {
        if (SystemClock.uptimeMillis() < deadline || pending.isEmpty()) return;
        SharedPreferences.Editor editor = preferences.edit();
        for (Map.Entry<String, Integer> entry : pending.entrySet()) {
            editor.putInt(entry.getKey(), entry.getValue());
        }
        if (editor.commit()) {
            pending.clear();
        } else {
            Log.w("BMW Screen", "Could not save widget selection, retrying");
            worker.postDelayed(write, 5000);
        }
    }
}
