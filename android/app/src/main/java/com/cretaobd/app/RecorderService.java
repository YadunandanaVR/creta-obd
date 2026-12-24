package com.cretaobd.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.ServiceCompat;

/**
 * Keeps trip recording alive while the phone is locked or another app is on screen.
 *
 * Without a foreground service Android suspends the app soon after the screen goes off, which stops the
 * Bluetooth stream. This service shows the "recording" notification and holds a partial wake lock (CPU on,
 * screen off). It does no OBD work itself: the dashboard keeps doing that in MainActivity's WebView.
 *
 * The wake lock expires by itself unless the dashboard keeps reporting in, so a hung page can't drain the battery.
 */
public class RecorderService extends Service {
    static final String ACTION_STOP = "com.cretaobd.app.STOP_RECORDING";
    private static final String CHANNEL = "recording";
    private static final int ID = 1;
    private static final long WAKE_MS = 5 * 60 * 1000L;

    /** Called on the main thread when the user taps Stop in the notification. */
    static volatile Runnable onStop;
    static volatile boolean running;
    private static volatile String text = "Connected to the car";
    private static volatile RecorderService self;

    private PowerManager.WakeLock wake;

    /** Start, or refresh the service types after a permission was granted. Returns "" or the reason it was refused. */
    static String start(Context c) {
        try {
            c.startForegroundService(new Intent(c, RecorderService.class));
            return "";
        } catch (RuntimeException e) {          // Android 12+: refused while the app is in the background
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, RecorderService.class));
    }

    /** New notification text; also proves the dashboard is alive, which renews the wake lock. */
    static void update(String t) {
        text = t;
        RecorderService s = self;
        if (s == null || !running) return;
        s.holdWake();
        s.getSystemService(NotificationManager.class).notify(ID, s.build());
    }

    @Override
    public void onCreate() {
        super.onCreate();
        self = this;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Trip recording", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shown while the app stays connected to the car with the screen off");
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cretaobd:recording");
        wake.setReferenceCounted(false);
    }

    private void holdWake() {
        try { wake.acquire(WAKE_MS); } catch (RuntimeException e) { Log.w("CretaOBD", "wake lock", e); }
    }

    private boolean granted(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Runnable r = onStop;
            if (r != null) r.run();
            stopSelf();
            return START_NOT_STICKY;
        }
        int device = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        boolean gps = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION);
        try {
            ServiceCompat.startForeground(this, ID, build(), gps ? device | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : device);
        } catch (RuntimeException first) {      // e.g. location not allowed right now: record without the route
            Log.w("CretaOBD", "foreground with location refused", first);
            try {
                ServiceCompat.startForeground(this, ID, build(), device);
            } catch (RuntimeException second) {
                Log.e("CretaOBD", "foreground refused", second);
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        running = true;
        holdWake();
        return START_NOT_STICKY;
    }

    private Notification build() {
        int f = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), f);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, RecorderService.class).setAction(ACTION_STOP), f);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("OBD Dashboard")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build());
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }

    @Override
    public void onDestroy() {
        running = false;
        self = null;
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
