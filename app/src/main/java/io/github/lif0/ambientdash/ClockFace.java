package io.github.lif0.ambientdash;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Date;

final class ClockFace extends WebView {
    // A stable origin lets the activity and the dream share the selected widgets.
    private static final String ORIGIN = "https://appassets.androidplatform.net/";
    private final VehicleData vehicle;
    private volatile boolean foreground;
    private volatile boolean panelVisible;

    ClockFace(Context context, Runnable closeScreen) {
        super(context);
        vehicle = new VehicleData(context, () -> {
            // The receiver runs on the main thread. Wake the existing poll only
            // on a change, so the next 125 ms tick doesn't delay speed or P.
            if (panelVisible && foreground) {
                evaluateJavascript("if (typeof refreshVehicle === 'function') refreshVehicle()", null);
            }
        });
        setBackgroundColor(0xff191c20);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);

        WebSettings settings = getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
        settings.setUseWideViewPort(true);
        setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return true;
            }
        });
        addJavascriptInterface(new ClockActions(closeScreen), "BMWScreen");
        loadDataWithBaseURL(ORIGIN, readDashboard(context), "text/html", "UTF-8", ORIGIN);
    }

    private static String readDashboard(Context context) {
        try (Reader reader = new InputStreamReader(context.getAssets().open("takt.html"),
                StandardCharsets.UTF_8)) {
            StringBuilder page = new StringBuilder();
            char[] buffer = new char[8192];
            int length;
            while ((length = reader.read(buffer)) != -1) {
                page.append(buffer, 0, length);
            }
            return page.toString();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load the bundled dashboard", e);
        }
    }

    public final class ClockActions {
        private final Runnable closeScreen;
        private final WidgetSelection widgets = WidgetSelection.get(getContext());

        ClockActions(Runnable closeScreen) {
            this.closeScreen = closeScreen;
        }

        @JavascriptInterface
        public void close() {
            post(closeScreen);
        }

        @JavascriptInterface
        public int readWidget(String deck, int legacy) {
            return widgets.read(deck, legacy);
        }

        @JavascriptInterface
        public void selectWidget(String deck, int index) {
            widgets.select(deck, index);
        }

        @JavascriptInterface
        public String vehicleData(boolean speedPanel) {
            panelVisible = true;
            return vehicle.read(foreground, speedPanel);
        }

        @JavascriptInterface
        public void leavePanel() {
            panelVisible = false;
            vehicle.leavePanel();
        }

        @JavascriptInterface
        public boolean waitingForTime() {
            // After an RTC reset Android sets the clock to the firmware build date
            // during boot. As both clocks advance, the estimated boot date stays put.
            return "GT6-CAR".equals(Build.MODEL)
                    && System.currentTimeMillis() - SystemClock.elapsedRealtime() <= Build.TIME;
        }

        @JavascriptInterface
        public String hijriDate(long epochMillis) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null;
            android.icu.util.ULocale locale =
                    android.icu.util.ULocale.forLanguageTag("ru-RU-u-ca-islamic-umalqura");
            android.icu.text.SimpleDateFormat format =
                    new android.icu.text.SimpleDateFormat("d MMMM", locale);
            format.setTimeZone(android.icu.util.TimeZone.getTimeZone("GMT+03:00"));
            return format.format(new Date(epochMillis));
        }
    }

    @Override public void onResume() {
        super.onResume();
        foreground = getContext() instanceof ClockActivity;
    }

    @Override public void onPause() {
        foreground = false;
        vehicle.leavePanel();
        super.onPause();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (vehicle == null) return;
        if (visibility == VISIBLE) vehicle.start();
        else vehicle.stop();
    }

    void dispose() {
        vehicle.stop();
        removeJavascriptInterface("BMWScreen");
        if (getParent() instanceof ViewGroup) {
            ((ViewGroup) getParent()).removeView(this);
        }
        destroy();
    }
}
