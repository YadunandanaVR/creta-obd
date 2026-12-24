package com.cretaobd.app;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Updates the app from its own GitHub releases, and from nowhere else: the address is fixed here and can't be set by
 * the page. A download must match the size and SHA-256 that GitHub lists, and be this app with a higher build number.
 * Android itself then refuses it unless it's signed with the same key as the installed app.
 *
 * Android asks before the first update. After that the app counts as its own installer, and Android 12 and newer
 * lets it update without asking. It never does that while a trip, the adapter or the car screen is in use.
 */
final class Updater {
    static final String REPO = "YadunandanaVR/creta-obd";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String FILES = "https://github.com/" + REPO + "/releases/download/";
    private static final long MAX_BYTES = 100L << 20, CHECK_EVERY = 6 * 3600 * 1000L;

    /** What a release offers. */
    static final class Release {
        final int build; final String url, sha256, notes; final long size;
        Release(int build, String url, String sha256, long size, String notes) {
            this.build = build; this.url = url; this.sha256 = sha256; this.size = size; this.notes = notes;
        }
    }

    @SuppressLint("StaticFieldLeak")          // application context
    private static Updater one;
    static synchronized Updater get(Context c) { return one == null ? one = new Updater(c.getApplicationContext()) : one; }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    /** idle, checking, current, available, downloading, ready, installing, error */
    private volatile String state = "idle";
    private volatile String error = "";
    private volatile int percent;
    private volatile Release release;

    private Updater(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("updates", Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- state for the page
    String json() {
        Release r = release;
        try {
            return new JSONObject().put("state", state).put("build", build()).put("latest", r == null ? 0 : r.build)
                    .put("notes", r == null ? "" : r.notes).put("mb", r == null ? 0 : Math.round(r.size / 104857.6) / 10.0)
                    .put("percent", percent).put("error", error).put("auto", auto()).put("allowed", allowed())
                    .put("silent", silent()).put("checked", prefs.getLong("checked", 0)).toString();
        } catch (JSONException e) { return "{}"; }
    }
    boolean auto() { return prefs.getBoolean("auto", true); }
    void setAuto(boolean on) { prefs.edit().putBoolean("auto", on).apply(); changed(); }
    boolean ready() { return "ready".equals(state); }
    private boolean busy() { return "checking".equals(state) || "downloading".equals(state) || "installing".equals(state); }

    private void set(String s) { state = s; changed(); }
    void fail(String why) { error = why; Log.w("CretaOBD", "update: " + why); set("error"); }
    private void changed() { MainActivity.updateChanged(); }

    @SuppressWarnings("deprecation")
    int build() {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode; }
        catch (PackageManager.NameNotFoundException e) { return 0; }
    }
    /** The user has allowed this app to install apps (Android's "Install unknown apps" switch). */
    boolean allowed() { return ctx.getPackageManager().canRequestPackageInstalls(); }
    /** Android will install without asking: the app installed itself last time. */
    boolean silent() {
        if (Build.VERSION.SDK_INT < 31 || !allowed()) return false;
        try { return ctx.getPackageName().equals(ctx.getPackageManager().getInstallSourceInfo(ctx.getPackageName()).getInstallingPackageName()); }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    // ---------------------------------------------------------------- check and download
    /** When the app opens: look for an update now and then, and fetch it on Wi-Fi. */
    void autoRun() {
        if (!auto() || busy() || ready()) return;
        long since = System.currentTimeMillis() - prefs.getLong("checked", 0);
        if (since >= 0 && since < CHECK_EVERY && !"available".equals(state)) return;
        ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
        check(cm != null && !cm.isActiveNetworkMetered(), true);
    }

    /** @param quiet a failed background check isn't worth a message */
    void check(boolean thenDownload, boolean quiet) {
        if (busy()) return;
        error = "";
        set("checking");
        work.execute(() -> {
            try {
                Release r = parse(fetch());
                prefs.edit().putLong("checked", System.currentTimeMillis()).apply();
                release = r;
                if (r == null || r.build <= build()) { file().delete(); set("current"); return; }
                if (file().length() == r.size && r.sha256.equals(sha(file())) && isNewer(file())) { set("ready"); return; }
                set("available");
            } catch (Exception e) {
                if (quiet) { Log.i("CretaOBD", "update check failed", e); set("idle"); }
                else fail("Couldn't check for updates. Is the phone online?");
                return;
            }
            if (thenDownload) load();
        });
    }

    void download() {
        if (busy() || release == null) return;
        set("downloading");
        work.execute(this::load);
    }

    private void load() {
        Release r = release;
        percent = 0; error = "";
        set("downloading");
        File part = new File(ctx.getCacheDir(), "update.part");
        try {
            HttpURLConnection h = open(r.url);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long n = 0;
            try (InputStream in = h.getInputStream(); OutputStream out = new DigestOutputStream(new FileOutputStream(part), md)) {
                byte[] b = new byte[65536];
                for (int k; (k = in.read(b)) > 0; ) {
                    out.write(b, 0, k);
                    if ((n += k) > r.size) throw new IOException("larger than listed");
                    int p = (int) (n * 100 / r.size);
                    if (p >= percent + 5) { percent = p; changed(); }
                }
            } finally { h.disconnect(); }
            if (n != r.size || !hex(md.digest()).equals(r.sha256)) throw new IOException("damaged download");
            if (!isNewer(part)) throw new IOException("not a newer version of this app");
            file().delete();
            if (!part.renameTo(file())) throw new IOException("couldn't save");
            set("ready");
        } catch (Exception e) {
            part.delete();
            fail("The download didn't finish (" + e.getMessage() + "). Try again.");
        }
    }

    private File file() { return new File(ctx.getCacheDir(), "update.apk"); }

    @SuppressWarnings("deprecation")
    private boolean isNewer(File f) {
        PackageInfo p = ctx.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
        return p != null && ctx.getPackageName().equals(p.packageName) && p.versionCode > build();
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "OBD-Dashboard");
        if (h.getResponseCode() != 200) { int c = h.getResponseCode(); h.disconnect(); throw new IOException("HTTP " + c); }
        return h;
    }
    private static String fetch() throws IOException {
        HttpURLConnection h = open(API);
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int k; (k = in.read(b)) > 0; ) { o.write(b, 0, k); if (o.size() > 1 << 20) throw new IOException("answer too long"); }
            return o.toString("UTF-8");
        } finally { h.disconnect(); }
    }

    /** null if the newest release has no usable app in it. */
    static Release parse(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        String tag = o.optString("tag_name");
        if (!tag.matches("android-\\d{1,9}")) return null;
        String notes = "";
        for (String line : o.optString("body").split("\\r?\\n")) if (line.startsWith("New: ")) notes = line.substring(5).trim();
        JSONArray a = o.optJSONArray("assets");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject f = a.getJSONObject(i);
            String url = f.optString("browser_download_url"), dig = f.optString("digest");
            long size = f.optLong("size");
            if ("creta-obd.apk".equals(f.optString("name")) && url.equals(FILES + tag + "/creta-obd.apk")
                    && dig.matches("sha256:[0-9a-f]{64}") && size > 0 && size <= MAX_BYTES)
                return new Release(Integer.parseInt(tag.substring(8)), url, dig.substring(7), size, notes);
        }
        return null;
    }

    private static String sha(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) { byte[] b = new byte[65536]; for (int k; (k = in.read(b)) > 0; ) md.update(b, 0, k); }
        return hex(md.digest());
    }
    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    // ---------------------------------------------------------------- install
    void install() {
        if (!ready()) return;
        set("installing");
        work.execute(() -> {
            PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                for (PackageInstaller.SessionInfo s : pi.getMySessions()) pi.abandonSession(s.getSessionId());
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(ctx.getPackageName());
                p.setSize(file().length());
                if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                id = pi.createSession(p);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    try (InputStream in = new FileInputStream(file()); OutputStream out = s.openWrite("app", 0, file().length())) {
                        byte[] b = new byte[65536];
                        for (int k; (k = in.read(b)) > 0; ) out.write(b, 0, k);
                        s.fsync(out);
                    }
                    int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    s.commit(PendingIntent.getBroadcast(ctx, id, new Intent(ctx, UpdateReceiver.class), f).getIntentSender());
                }
            } catch (Exception e) {
                if (id >= 0) try { pi.abandonSession(id); } catch (RuntimeException ignored) { }
                fail("Android didn't accept the update (" + e.getMessage() + ").");
            }
        });
    }

    /** Android's answer, through UpdateReceiver. On success the app has already been restarted by then. */
    void result(int status, Intent confirm, String message) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (confirm == null || !MainActivity.confirmUpdate(confirm)) set("ready");      // not on screen: ask next time
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            file().delete();
            set("current");
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) set("ready");           // the user said no
        else if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
            fail("This copy of the app has an older signature. Save a backup, uninstall it and install the new version once by hand.");
        else if (status == PackageInstaller.STATUS_FAILURE_STORAGE) fail("Not enough free space on the phone.");
        else fail("Android didn't install the update (" + message + ").");
    }
}
