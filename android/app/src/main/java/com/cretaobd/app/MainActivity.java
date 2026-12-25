package com.cretaobd.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.Context;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.UUID;

/**
 * Creta OBD: shows the bundled dashboard (assets/www) in a WebView and gives it a classic
 * Bluetooth serial link to the paired ELM327 adapter through the "AndroidBT" JavaScript bridge.
 *
 * The bridge only moves bytes. All OBD logic, including the read-only command guard and the
 * user-confirmed "clear codes" flow, lives in obd-engine.js, the same code as the website.
 */
public class MainActivity extends Activity {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final String HOST = "appassets.androidplatform.net";

    private static final int REQ_LOCATION = 2;
    private static final int REQ_FILE = 3;
    private static final int REQ_NOTIFY = 4;

    // ---------------------------------------------------------------- recording with the phone locked
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean background;      // the dashboard asked to stay alive (RecorderService)
    private boolean visible = true;

    // ---------------------------------------------------------------- gauges on the car display (CarMediaService)
    private static MainActivity current;      // main thread only
    private static boolean carShown;
    static boolean alive() { return current != null; }
    /** The car screen opened or closed. While it's open the page must keep reading, even with the phone locked. */
    static void setCarShown(boolean on) {
        carShown = on;
        if (current != null) { current.keepAwake(); current.js("window.__carShown && window.__carShown(" + on + ")"); }
    }

    // ---------------------------------------------------------------- app updates (Updater)
    static void updateChanged() {
        new Handler(Looper.getMainLooper()).post(() -> { if (current != null) current.js("window.__upd && window.__upd()"); });
    }
    /** Show Android's "update this app?" question. Only possible while the app is on screen. */
    static boolean confirmUpdate(Intent i) {
        if (current == null || !current.visible) return false;
        try { current.startActivity(i); return true; } catch (RuntimeException e) { return false; }
    }
    /** Nobody is using the app and nothing is being recorded: a good moment to replace it. */
    private final Runnable quietUpdate = () -> {
        Updater u = Updater.get(this);
        if (!visible && !awake() && this.socket == null && this.fileCallback == null && u.auto() && u.ready() && u.silent()) u.install();
    };

    private boolean awake() { return background || carShown; }
    private void keepAwake() {
        main.removeCallbacks(ticker);
        if (awake()) main.post(ticker);
        if (web != null) web.sync();
    }

    /**
     * While recording, the page isn't told that the window went away. Otherwise the WebView slows its timers down
     * and may freeze the page entirely. The dashboard learns about it through __appVisible and stops drawing.
     */
    private class PageView extends WebView {
        private int real = View.VISIBLE;
        PageView(Context c) { super(c); }
        @Override
        protected void onWindowVisibilityChanged(int v) {
            real = v;
            super.onWindowVisibilityChanged(awake() ? View.VISIBLE : v);
        }
        void sync() { super.onWindowVisibilityChanged(awake() ? View.VISIBLE : real); }
    }

    /** JavaScript timers aren't dependable with the screen off, so the app itself supplies the clock. */
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!awake()) return;
            if (!visible) js("window.__bgTick && window.__bgTick()");
            main.postDelayed(this, 500);
        }
    };

    private void setBackground(boolean on) {
        if (background != on) {
            background = on;
            keepAwake();
        }
        if (on) {
            String err = RecorderService.start(this);
            if (!err.isEmpty() && !RecorderService.running) log("Native: background recording refused (" + err + ")");
        } else RecorderService.stop(this);
    }

    // Android shows one permission dialog at a time and silently drops a second request, so queue them.
    private final ArrayDeque<Runnable> permQueue = new ArrayDeque<>();
    private boolean permBusy;
    private void askPermission(String[] p, int code) {
        runOnUiThread(() -> { permQueue.add(() -> requestPermissions(p, code)); nextPermission(); });
    }
    private void nextPermission() {
        if (permBusy || permQueue.isEmpty()) return;
        permBusy = true;
        permQueue.poll().run();
    }

    // Trip route: read by the app, because a web page gets no location once the screen is off.
    private boolean wantGps;
    private final LocationListener gps = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            js(String.format(Locale.US, "window.__btGps && window.__btGps(%.6f,%.6f,%.0f,%d)",
                    l.getLatitude(), l.getLongitude(), l.hasAccuracy() ? l.getAccuracy() : 999f, l.getTime()));
        }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
        @SuppressWarnings("deprecation") @Override public void onStatusChanged(String p, int s, Bundle b) { }
    };
    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    private void beginGps() {
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null || !wantGps || !hasLocation()) return;
        lm.removeUpdates(gps);
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (!lm.getAllProviders().contains(p)) continue;
                lm.requestLocationUpdates(p, 3000, 10, gps, Looper.getMainLooper());
                return;
            } catch (SecurityException | IllegalArgumentException e) { log("Native: " + p + " location refused"); }   // approximate only: try network
        }
    }
    private void endGps() {
        wantGps = false;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm != null) lm.removeUpdates(gps);
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        js("window.__appVisible && window.__appVisible(true)");
        main.removeCallbacks(quietUpdate);
        Updater.get(this).autoRun();
        updateChanged();            // the "install unknown apps" switch may have changed
    }
    @Override
    protected void onStop() {
        visible = false;
        js("window.__appVisible && window.__appVisible(false)");
        main.postDelayed(quietUpdate, 8000);
        super.onStop();
    }
    private ValueCallback<Uri[]> fileCallback;

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        }
    }
    private String geoOrigin;
    private GeolocationPermissions.Callback geoCallback;
    private PageView web;
    private FrameLayout root;
    private int barColor = 0xFF0A1F19;
    private volatile BluetoothSocket socket;
    private volatile OutputStream out;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        RecorderService.onStop = () -> { js("window.__bgStop && window.__bgStop()"); setBackground(false); };
        web = new PageView(this);
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);   // keep the page's process with the screen off
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        web.setWebViewClient(new WebViewClient() {
            // Android killed the page's process: reload instead of crashing. The page resumes the open trip.
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail d) {
                closeSocket();
                if (view == web) { root.removeView(view); web = null; }
                view.destroy();
                recreate();
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                // links to other sites (e.g. GitHub) open in the browser, not inside the app
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });
        s.setGeolocationEnabled(true);
        web.setWebChromeClient(new WebChromeClient() {
            // "Restore from backup": let the page pick a JSON file
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try { startActivityForResult(params.createIntent(), REQ_FILE); }
                catch (Exception e) { fileCallback = null; return false; }
                return true;
            }
            // trip routes: the page asks for location -> ask Android for permission once, then answer the page
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (hasLocation()) {
                    callback.invoke(origin, true, false);
                } else {
                    geoOrigin = origin; geoCallback = callback;
                    askPermission(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
                }
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidBT");

        // Android 15 draws apps edge-to-edge, under the status and navigation bars.
        // Pad the content by the system-bar insets so the dashboard header isn't hidden behind the clock.
        root = new FrameLayout(this);
        root.setBackgroundColor(barColor);
        web.setBackgroundColor(barColor);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = in.left; t = in.top; r = in.right; b = in.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft(); t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight(); b = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return insets;
        });
        setContentView(root);
        applyBarColor(barColor);
        web.loadUrl("https://" + HOST + "/assets/www/index.html");
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else if (awake()) moveTaskToBack(true);     // leaving the screen must not end the recording
        else super.onBackPressed();
    }

    /** Colour behind the status/navigation bars, matching the dashboard theme; picks dark or light bar icons. */
    @SuppressWarnings("deprecation")
    private void applyBarColor(int color) {
        barColor = color;
        if (root != null) root.setBackgroundColor(color);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT < 35) { w.setStatusBarColor(color); w.setNavigationBarColor(color); }
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        boolean light = (r * 299 + g * 587 + b * 114) / 1000 > 150;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(light ? mask : 0, mask);
            }
        } else {
            int f = w.getDecorView().getSystemUiVisibility();
            f = light ? (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            w.getDecorView().setSystemUiVisibility(f);
        }
    }

    private void js(final String code) {
        main.post(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    private void log(String msg) {
        js("window.__btLog && window.__btLog(" + JSONObject.quote(msg) + ")");
    }

    private boolean hasPermission() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        permBusy = false;
        main.post(this::nextPermission);
        boolean ok = false;
        for (int r : results) ok |= r == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_LOCATION) {
            if (geoCallback != null) geoCallback.invoke(geoOrigin, ok, false);
            geoCallback = null;
            if (ok) { beginGps(); if (background) RecorderService.start(this); }   // adds the location type to the service
            return;
        }
        if (code == REQ_NOTIFY) return;       // recording works either way, only the notification is hidden
        js("window.__btPerm && window.__btPerm(" + ok + ")");
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    /** Methods callable from JavaScript as window.AndroidBT.* */
    class Bridge {
        @JavascriptInterface
        public String listPaired() {
            if (!hasPermission()) {
                askPermission(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
                return "{\"error\":\"PERMISSION\"}";
            }
            BluetoothAdapter a = adapter();
            if (a == null) return "{\"error\":\"NO_BT\"}";
            try {
                if (!a.isEnabled()) return "{\"error\":\"BT_OFF\"}";
                JSONArray arr = new JSONArray();
                for (BluetoothDevice d : a.getBondedDevices()) {
                    JSONObject o = new JSONObject();
                    o.put("name", d.getName() == null ? "" : d.getName());
                    o.put("address", d.getAddress());
                    arr.put(o);
                }
                return "{\"devices\":" + arr + "}";
            } catch (SecurityException | JSONException e) {
                return "{\"error\":" + JSONObject.quote(e.toString()) + "}";
            }
        }

        @JavascriptInterface
        public void connect(final String address) {
            new Thread(() -> {
                String err = "";
                try { openSocket(address); } catch (Exception e) { err = e.getClass().getSimpleName() + ": " + e.getMessage(); }
                js("window.__btConnected && window.__btConnected(" + JSONObject.quote(err) + ")");
            }, "bt-connect").start();
        }

        @JavascriptInterface
        public void write(String data) {
            OutputStream o = out;
            if (o == null) return;
            try {
                o.write(data.getBytes(StandardCharsets.ISO_8859_1));
                o.flush();
            } catch (IOException e) {
                closeSocket();
                js("window.__btClosed && window.__btClosed(" + JSONObject.quote("write failed: " + e.getMessage()) + ")");
            }
        }

        @JavascriptInterface
        public void disconnect() { closeSocket(); }

        @JavascriptInterface
        public String version() { return "5"; }

        @JavascriptInterface
        public String updateState() { return Updater.get(MainActivity.this).json(); }
        @JavascriptInterface
        public void setAutoUpdate(boolean on) { Updater.get(MainActivity.this).setAuto(on); }
        /** The user tapped a button on the update screen. */
        @JavascriptInterface
        public void updateAction(String what) {
            Updater u = Updater.get(MainActivity.this);
            switch (what) {
                case "check": u.check(false, false); break;
                case "download": u.download(); break;
                case "install": u.install(); break;
                case "allow":
                    runOnUiThread(() -> {
                        try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); }
                        catch (Exception e) { u.fail("Open Android Settings and search for \"Install unknown apps\"."); }
                    });
                    break;
                default:
            }
        }

        /** Readings for the car screen (car.js), a few times a second. */
        @JavascriptInterface
        public void carData(String json) {
            try { CarState.latest = new CarState(json); CarMediaService.fresh(); } catch (JSONException ignored) { }
        }

        /** The car screen's pages and the phone's theme (car.js). */
        @JavascriptInterface
        public void carPages(String json) {
            try { CarTile.accept(json); CarMediaService.fresh(); } catch (JSONException ignored) { }
        }

        @JavascriptInterface
        public boolean carShown() { return carShown; }

        /** Keep running with the screen off. Call while the app is on screen (Android refuses it from the background). */
        @JavascriptInterface
        public void startBackground() {
            if (Build.VERSION.SDK_INT >= 33 && !background && !getPreferences(MODE_PRIVATE).getBoolean("askedNotify", false)
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("askedNotify", true).apply();
                askPermission(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
            }
            runOnUiThread(() -> setBackground(true));
        }

        @JavascriptInterface
        public void stopBackground() { runOnUiThread(() -> setBackground(false)); }

        /** Notification text. Must be called regularly: it also renews the wake lock. */
        @JavascriptInterface
        public void updateBackground(String text) { RecorderService.update(text); }

        /** "running", "off" or "blocked" (service refused), then whether Android may still restrict the app. */
        @JavascriptInterface
        public String backgroundState() {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            boolean free = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
            return "{\"running\":" + RecorderService.running + ",\"wanted\":" + background + ",\"unrestricted\":" + free + "}";
        }

        /** Android's own yes/no dialog for "let this app always run in the background". Opened only by the user's tap. */
        @JavascriptInterface
        public void askUnrestricted() {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void startGps() {
            runOnUiThread(() -> {
                wantGps = true;
                if (hasLocation()) beginGps();
                else if (visible) askPermission(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            });
        }

        @JavascriptInterface
        public void stopGps() { runOnUiThread(MainActivity.this::endGps); }

        /** Save text (CSV / JSON report) to the app cache and open Android's share sheet (Drive, Gmail, WhatsApp, Files…). */
        @JavascriptInterface
        public void shareFile(String name, String mime, String content) {
            try {
                File dir = new File(getCacheDir(), "exports");
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("cannot create export folder");
                File f = new File(dir, name.replaceAll("[^A-Za-z0-9._-]", "_"));
                try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(content.getBytes(StandardCharsets.UTF_8)); }
                Uri uri = FileProvider.getUriForFile(MainActivity.this, "com.cretaobd.app.files", f);
                Intent send = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                        .putExtra(Intent.EXTRA_SUBJECT, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> startActivity(Intent.createChooser(send, "Save or share " + name)));
            } catch (Exception e) {
                js("window.toast && toast(" + JSONObject.quote("Export failed: " + e.getMessage()) + ")");
            }
        }

        /** Print the page (the report view) — Android's print dialog also offers "Save as PDF". */
        @JavascriptInterface
        public void printPage(final String jobName) {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                if (pm != null && web != null) pm.print(jobName, web.createPrintDocumentAdapter(jobName), new PrintAttributes.Builder().build());
            });
        }

        /** Theme colour from the dashboard, e.g. "#0b0f14" */
        @JavascriptInterface
        public void setBarColor(final String hex) {
            try {
                final int c = Color.parseColor(hex.trim());
                runOnUiThread(() -> { applyBarColor(c); if (web != null) web.setBackgroundColor(c); });
            } catch (IllegalArgumentException ignored) { }
        }
    }

    /**
     * Cheap ELM327 clones often reject the standard secure SPP socket, so try three ways,
     * the same fallbacks native OBD apps use: secure SPP, insecure SPP, then RFCOMM channel 1 directly.
     */
    private void openSocket(String address) throws Exception {
        closeSocket();
        BluetoothAdapter a = adapter();
        if (a == null) throw new IOException("No Bluetooth adapter");
        try { a.cancelDiscovery(); } catch (SecurityException ignored) { }
        BluetoothDevice d = a.getRemoteDevice(address);
        String[] names = {"secure SPP", "insecure SPP", "RFCOMM channel 1"};
        Exception last = null;
        for (int i = 0; i < 3; i++) {
            BluetoothSocket s = null;
            try {
                log("Native: trying " + names[i] + "…");
                if (i == 0) s = d.createRfcommSocketToServiceRecord(SPP);
                else if (i == 1) s = d.createInsecureRfcommSocketToServiceRecord(SPP);
                else {
                    Method m = d.getClass().getMethod("createRfcommSocket", int.class);
                    s = (BluetoothSocket) m.invoke(d, 1);
                }
                s.connect();
                socket = s;
                out = s.getOutputStream();
                log("Native: connected using " + names[i]);
                startReader(s, s.getInputStream());
                return;
            } catch (Exception e) {
                last = e;
                log("Native: " + names[i] + " failed (" + e.getMessage() + ")");
                if (s != null) try { s.close(); } catch (IOException ignored) { }
            }
        }
        throw last;
    }

    private void startReader(final BluetoothSocket mine, final InputStream in) {
        new Thread(() -> {
            byte[] buf = new byte[1024];
            try {
                while (socket == mine) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    if (n > 0) {
                        String chunk = new String(buf, 0, n, StandardCharsets.ISO_8859_1);
                        js("window.__btData && window.__btData(" + JSONObject.quote(chunk) + ")");
                    }
                }
            } catch (IOException ignored) { }
            if (socket == mine) {        // an older reader ending late must not close the new connection
                closeSocket();
                js("window.__btClosed && window.__btClosed('Bluetooth link lost')");
            }
        }, "bt-reader").start();
    }

    private void closeSocket() {
        BluetoothSocket s = socket;
        socket = null;
        out = null;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
    }

    @Override
    protected void onDestroy() {
        if (current == this) { current = null; CarState.latest = null; }
        closeSocket();
        main.removeCallbacks(ticker);
        main.removeCallbacks(quietUpdate);
        endGps();
        RecorderService.onStop = isChangingConfigurations() ? RecorderService.onStop : null;
        if (!isChangingConfigurations()) RecorderService.stop(this);
        background = false;
        if (web != null) { WebView w = web; web = null; w.destroy(); }
        super.onDestroy();
    }
}
