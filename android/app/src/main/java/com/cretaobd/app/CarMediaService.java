package com.cretaobd.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser.MediaItem;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.media.MediaBrowserService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The readings on the car's own display while driving, through Android Auto.
 *
 * Android Auto shows apps from outside Google Play while driving only if they are media apps (with its "Unknown
 * sources" setting on). So the live gauge is the cover picture of what is "playing", and next/previous change the page.
 * No sound is played and audio focus is never requested, so music and directions carry on.
 *
 * It only shows readings that the phone app already has: there is no way to send anything to the car from here.
 */
public class CarMediaService extends MediaBrowserService {
    static final String ROOT = "root";
    static final String[] PAGES = {"Gauges", "Engine", "Trip"};
    private static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
    private static final long EVERY_MS = 1000;
    private static final int ART = 480;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final CarPainter painter = new CarPainter();
    private final Map<String, String> sent = new HashMap<>();      // lists the car has open, as last sent
    private MediaSession session;
    private boolean shown, playing;
    private int page;
    private String lastText = "";
    private int tick;

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "OBD Dashboard");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(page); }
            @Override public void onPlayFromMediaId(String id, Bundle b) { play(pageOf(id)); }
            @Override public void onPlayFromSearch(String q, Bundle b) { play(page); }
            @Override public void onSkipToNext() { play((page + 1) % PAGES.length); }
            @Override public void onSkipToPrevious() { play((page + PAGES.length - 1) % PAGES.length); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { pause(); }
        }, main);
        setSessionToken(session.getSessionToken());
        state();
        session.setActive(true);
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(refresh);
        if (shown) MainActivity.setCarShown(false);
        session.release();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- pages and lists
    @Override
    public BrowserRoot onGetRoot(String pkg, int uid, Bundle hints) {
        String[] owner = getPackageManager().getPackagesForUid(uid);
        return ANDROID_AUTO.equals(pkg) && owner != null && Arrays.asList(owner).contains(pkg) ? new BrowserRoot(ROOT, grid()) : null;
    }

    /** Ask for pictures side by side instead of a list. */
    private static Bundle grid() {
        Bundle b = new Bundle();
        b.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        b.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 2);
        b.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2);
        return b;
    }

    @Override
    public void onLoadChildren(String parent, Result<List<MediaItem>> result) {
        List<MediaItem> l = items(parent, CarState.fresh());
        if (!ROOT.equals(parent)) { sent.put(parent, text(l)); show(); }
        result.sendResult(l);
    }

    static List<MediaItem> items(String parent, CarState s) {
        List<MediaItem> l = new ArrayList<>();
        if (ROOT.equals(parent)) {
            for (String p : PAGES) l.add(item(p, p, null, null, MediaItem.FLAG_BROWSABLE));
            return l;
        }
        int page = pageOf(parent);
        if (!live(s)) {
            String[] m = message(s);
            l.add(item(PAGES[page] + "/0", m[0], m[1], CarTiles.number("OBD", "", ""), MediaItem.FLAG_PLAYABLE));
            return l;
        }
        if (!s.warn.isEmpty()) l.add(item(PAGES[page] + "/warn", s.warn, "Warning", CarTiles.alert(), MediaItem.FLAG_PLAYABLE));
        if (page == 0) l.add(item("Gauges/dial", CarPainter.n(s.speed, 0, " km/h"), rpm(s), CarTiles.dial(s), MediaItem.FLAG_PLAYABLE));
        String[][] t = CarPainter.values(s, page);
        Uri[] art = pictures(s, page);
        for (int i = 0; i < 4; i++) l.add(item(PAGES[page] + "/" + i, t[1][i], t[0][i], art[i], MediaItem.FLAG_PLAYABLE));
        return l;
    }

    private static Uri[] pictures(CarState s, int page) {
        float no = Float.NaN;
        if (page == 1) return new Uri[]{CarTiles.gauge(s.load, 0, 100, no, 0, "%", ""), CarTiles.gauge(s.throttle, 0, 100, no, 0, "%", ""),
                CarTiles.gauge(s.air, -10, 80, no, 0, "°C", ""), CarTiles.number(s.codes == 0 ? "OK" : String.valueOf(s.codes), s.codes == 0 ? "no codes" : s.codes == 1 ? "code" : "codes", s.codes == 0 ? "ok" : "bad")};
        if (page == 2) return new Uri[]{CarTiles.number(s.hasTrip ? CarPainter.n(s.tripKm, 1, "") : "–", "km", ""), CarTiles.number(s.hasTrip ? String.valueOf(s.tripMin) : "–", "min", ""),
                CarTiles.gauge(s.hasTrip ? s.tripKmpl : no, 0, 30, no, 1, "km/L", ""), CarTiles.number(s.tripCost.isEmpty() ? "–" : s.tripCost, "fuel", "")};
        String heat = Float.isNaN(s.temp) ? "" : s.temp >= s.tempHot ? "bad" : s.temp >= s.tempHot - 7 ? "warn" : s.temp >= s.tempWarm ? "ok" : "";
        return new Uri[]{CarTiles.gauge(s.temp, 0, s.tempHot + 18, s.tempHot, 0, "°C", heat), CarTiles.gauge(s.volts, 10, 16, no, 1, "V", ""),
                CarTiles.gauge(s.kmplNow, 0, 30, no, 1, "km/L", ""), CarTiles.number(s.hasTrip ? CarPainter.n(s.tripKm, 1, "") : "–", "km", "")};
    }

    private static MediaItem item(String id, String title, String sub, Uri art, int flag) {
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconUri(art)
                .setExtras(flag == MediaItem.FLAG_BROWSABLE ? grid() : null).build(), flag);
    }
    private static String text(List<MediaItem> l) {
        StringBuilder b = new StringBuilder();
        for (MediaItem i : l) b.append(i.getDescription().getTitle()).append('|').append(i.getDescription().getSubtitle()).append('\n');
        return b.toString();
    }
    static int pageOf(String id) {
        for (int i = 0; i < PAGES.length; i++) if (id != null && id.startsWith(PAGES[i])) return i;
        return 0;
    }

    // ---------------------------------------------------------------- the "now playing" screen
    private void play(int p) {
        page = p; playing = true; lastText = "";
        state();
        show();
        now();
    }
    private void pause() { playing = false; state(); }

    private void state() {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
                        | PlaybackState.ACTION_PLAY_FROM_SEARCH | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1 : 0).build());
    }

    /** The car is showing this app, so the phone has to keep reading, even while it's locked. */
    private void show() {
        if (!shown) { shown = true; MainActivity.setCarShown(true); }
        main.removeCallbacks(refresh);
        main.postDelayed(refresh, EVERY_MS);
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(this, EVERY_MS);
            if (playing) now();
            if (++tick % 2 != 0) return;
            CarState s = CarState.fresh();
            for (String parent : new ArrayList<>(sent.keySet())) {
                if (!text(items(parent, s)).equals(sent.get(parent))) notifyChildrenChanged(parent);
            }
        }
    };

    private void now() {
        CarState s = CarState.fresh();
        String[] t = lines(s, page);
        String all = String.join("\n", t) + page;
        if (all.equals(lastText)) return;
        lastText = all;
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, PAGES[page])
                .putString(MediaMetadata.METADATA_KEY_TITLE, t[0])
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t[1])
                .putString(MediaMetadata.METADATA_KEY_ALBUM, t[2])
                .putLong(MediaMetadata.METADATA_KEY_DURATION, -1)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover(painter, s, page)).build());
    }

    static Bitmap cover(CarPainter painter, CarState s, int page) {
        Bitmap b = Bitmap.createBitmap(ART, ART, Bitmap.Config.ARGB_8888);
        painter.cover(new Canvas(b), ART, live(s) ? s : null, page);
        return b;
    }

    /** Title, second line, third line. A warning always comes first. */
    static String[] lines(CarState s, int page) {
        if (!live(s)) { String[] m = message(s); return new String[]{m[0], m[1], ""}; }
        String[][] t = CarPainter.values(s, page);
        String a = t[0][0] + " " + t[1][0] + " · " + t[0][1] + " " + t[1][1], b = t[0][2] + " " + t[1][2] + " · " + t[0][3] + " " + t[1][3];
        String speed = CarPainter.n(s.speed, 0, " km/h") + " · " + rpm(s);
        if (!s.warn.isEmpty()) return new String[]{s.warn, speed, a};
        return page == 0 ? new String[]{speed, a, b} : new String[]{a, b, speed};
    }

    private static String rpm(CarState s) { return Float.isNaN(s.rpm) ? "– rpm" : String.format(Locale.US, "%,d rpm", Math.round(s.rpm / 10) * 10); }
    private static boolean live(CarState s) { return s != null && s.connected && !s.off; }

    static String[] message(CarState s) {
        if (s == null) return new String[]{"Open OBD Dashboard on your phone", "Only while parked. The readings then appear here."};
        if (!s.connected) return new String[]{"Looking for the OBD adapter", "Check that it's plugged in and the ignition is on."};
        return new String[]{"Ignition is off", "The readings come back when you switch it on."};
    }
}
