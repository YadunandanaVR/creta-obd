package com.cretaobd.app;

import android.content.Context;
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
import android.os.SystemClock;
import android.service.media.MediaBrowserService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The readings on the car's own display while driving, through Android Auto.
 *
 * Android Auto shows apps from outside Google Play while driving only if they are media apps (with its "Unknown
 * sources" setting on). So the live gauge is the cover picture of what is "playing", and next/previous go through the tiles.
 * No sound is played and audio focus is never requested, so music and directions carry on.
 *
 * It only shows readings that the phone app already has: there is no way to send anything to the car from here.
 */
public class CarMediaService extends MediaBrowserService {
    static final String ROOT = "root";
    static final String[] PAGES = {"Drive", "Health", "Trips", "More"};
    static final String DIAL = "dial";
    private static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
    /** The large view follows each reading; lists are fetched again as a whole by the car, so they change less often. */
    private static final long EVERY_MS = 1000, LARGE_MS = 400, DRIVE_MS = 1500, LIST_MS = 4000;
    private static final int ART = 640;
    private static volatile CarMediaService current;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService draw = Executors.newSingleThreadExecutor();      // pictures, away from the phone app's own screen
    private final Map<String, String> sent = new HashMap<>();      // lists the car has open, as last sent
    private final Map<String, Long> sentAt = new HashMap<>();
    private MediaSession session;
    private boolean shown, playing;
    private String now = DIAL;           // the tile shown large
    private volatile String lastText = "";
    private long largeAt;
    private boolean asked;

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "OBD Dashboard");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(now); }
            @Override public void onPlayFromMediaId(String id, Bundle b) { play(id); }
            @Override public void onPlayFromSearch(String q, Bundle b) { play(DIAL); }
            @Override public void onSkipToNext() { play(step(now, 1)); }
            @Override public void onSkipToPrevious() { play(step(now, -1)); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { pause(); }
        }, main);
        setSessionToken(session.getSessionToken());
        state();
        session.setActive(true);
        current = this;
    }

    @Override
    public void onDestroy() {
        current = null;
        main.removeCallbacksAndMessages(null);
        draw.shutdown();
        if (shown) MainActivity.setCarShown(false);
        session.release();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- pages and lists
    @Override
    public BrowserRoot onGetRoot(String pkg, int uid, Bundle hints) {
        String[] owner = getPackageManager().getPackagesForUid(uid);
        return ANDROID_AUTO.equals(pkg) && owner != null && Arrays.asList(owner).contains(pkg) ? new BrowserRoot(ROOT, style(null, false)) : null;
    }

    /** Picture tiles side by side or full-width rows, under a heading. */
    private static Bundle style(String group, boolean row) {
        Bundle b = new Bundle();
        int s = row ? 1 : 2;
        b.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        b.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", s);
        b.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", s);
        if (group != null) b.putInt("android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT", s);
        if (group != null && !group.isEmpty()) b.putString("android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT", group);
        return b;
    }

    @Override
    public void onLoadChildren(String parent, Result<List<MediaItem>> result) {
        List<MediaItem> l = items(parent, CarState.fresh());
        if (!ROOT.equals(parent)) { sent.put(parent, text(l)); sentAt.put(parent, SystemClock.elapsedRealtime()); show(); }
        result.sendResult(l);
    }

    static List<MediaItem> items(String parent, CarState s) {
        List<MediaItem> l = new ArrayList<>();
        if (ROOT.equals(parent)) {
            for (String p : PAGES) {
                boolean row = !PAGES[0].equals(p);
                l.add(new MediaItem(new MediaDescription.Builder().setMediaId(p).setTitle(p).setExtras(style(null, row))
                        .setIconUri(Uri.parse("android.resource://com.cretaobd.app/drawable/ic_" + p.toLowerCase(Locale.ROOT))).build(), MediaItem.FLAG_BROWSABLE));
            }
            return l;
        }
        CarTile page = CarTile.find(CarTile.pages, parent);
        boolean drive = PAGES[0].equals(parent);
        if (page == null || (drive && !live(s))) {         // the other pages are useful without a connection too
            String[] m = page == null && live(s) ? new String[]{"Loading", "The readings appear here in a moment."} : message(s);
            l.add(item(DIAL, m[0], m[1], CarTiles.glyph("car", ""), false, "", true));
            return l;
        }
        if (drive && !s.warn.isEmpty()) l.add(item(DIAL + "/warn", s.warn, "Warning", CarTiles.glyph("warn", "bad"), false, "", true));
        for (CarTile t : page.items) l.add(item(t.id, t.title, t.sub, t.row ? CarTiles.glyph(t.icon, t.colour) : large(s, t), t.folder(), t.group, t.row));
        if (l.isEmpty()) l.add(item(DIAL, "Nothing here yet", "It fills up as you drive.", CarTiles.glyph("info", ""), false, "", true));
        return l;
    }

    private static MediaItem item(String id, String title, String sub, Uri art, boolean folder, String group, boolean row) {
        Bundle b = style(group, row);
        if (folder) b.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1);
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconUri(art).setExtras(b).build(),
                folder ? MediaItem.FLAG_BROWSABLE : MediaItem.FLAG_PLAYABLE);
    }
    /** Speed and revs come straight from the latest reading, the rest from the last page. */
    private static Uri large(CarState s, CarTile t) {
        return live(s) && "speed".equals(t.kind) ? CarTiles.speed(s) : live(s) && "rpm".equals(t.kind) ? CarTiles.rpm(s) : CarTiles.of(t);
    }
    private static String text(List<MediaItem> l) {
        StringBuilder b = new StringBuilder();
        for (MediaItem i : l) b.append(i.getDescription().getTitle()).append('|').append(i.getDescription().getSubtitle()).append('|').append(i.getDescription().getIconUri()).append('\n');
        return b.toString();
    }
    /** The next or previous tile in the same list, going round. Folders are left out. */
    static String step(String id, int by) {
        List<CarTile> all = CarTile.around(CarTile.pages, id), l = new ArrayList<>();
        if (all != null) for (CarTile t : all) if (!t.folder()) l.add(t);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return l.get((i + by + l.size()) % l.size()).id;
        return DIAL;
    }

    // ---------------------------------------------------------------- the "now playing" screen
    private void play(String id) {
        now = id == null || CarTile.find(CarTile.pages, id) == null ? DIAL : id;
        playing = true; lastText = "";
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

    /** New readings came in from the phone. */
    static void fresh() {
        CarMediaService m = current;
        if (m != null) m.main.post(m::update);
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(this, EVERY_MS);
            update();
        }
    };

    private void update() {
        if (!shown) return;
        long t = SystemClock.elapsedRealtime();
        if (playing) {
            if (t - largeAt >= LARGE_MS) now();
            else if (!asked) { asked = true; main.postDelayed(() -> { asked = false; now(); }, LARGE_MS - (t - largeAt)); }
        }
        CarState s = CarState.fresh();
        for (String parent : new ArrayList<>(sent.keySet())) {
            Long at = sentAt.get(parent);
            if (at != null && t - at < (PAGES[0].equals(parent) ? DRIVE_MS : LIST_MS)) continue;
            List<MediaItem> l = items(parent, s);
            if (text(l).equals(sent.get(parent))) continue;
            sentAt.put(parent, t);
            // draw first, then tell the car: it finds the new pictures ready and doesn't show empty tiles
            draw.execute(() -> {
                for (MediaItem i : l) CarTiles.ready(this, i.getDescription().getIconUri());
                main.post(() -> { if (current == this) notifyChildrenChanged(parent); });
            });
        }
    }

    private void now() {
        largeAt = SystemClock.elapsedRealtime();
        CarState s = CarState.fresh();
        CarTile t = CarTile.find(CarTile.pages, now);
        String[] x = lines(s, t);
        String id = now, all = String.join("\n", x) + (dial(t) && live(s) ? s.look() : large(s, t == null ? CarTile.NONE : t));
        if (all.equals(lastText)) return;
        lastText = all;
        draw.execute(() -> {
            Bitmap art = art(this, s, t);
            main.post(() -> {
                if (current != this || !all.equals(lastText)) return;           // something newer is on its way
                session.setMetadata(new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id)
                        .putString(MediaMetadata.METADATA_KEY_TITLE, x[0])
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, x[1])
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, x[2])
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, -1)
                        .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art).build());
            });
        });
    }

    /** The large picture: the whole instrument for speed, one gauge for any other tile. */
    static Bitmap art(Context c, CarState s, CarTile t) {
        if (!dial(t)) return CarTiles.draw(c, large(s, t), ART);
        if (!live(s)) return CarTiles.draw(c, CarTiles.glyph("car", ""), ART);
        Bitmap b = Bitmap.createBitmap(ART, ART, Bitmap.Config.ARGB_8888);
        new CarPainter(c, CarTile.theme).cover(new Canvas(b), ART, s);
        return b;
    }

    private static boolean dial(CarTile t) { return t == null || DIAL.equals(t.id); }

    /** Title, second line, third line. A warning always comes first, and the speed is always there. */
    static String[] lines(CarState s, CarTile t) {
        if (!live(s)) {
            String[] m = message(s);
            return dial(t) ? new String[]{m[0], m[1], ""} : new String[]{t.headline(), t.sub, m[0]};
        }
        String speed = CarPainter.n(s.speed, 0, " km/h") + " · " + rpm(s);
        String more = s.tempName + " " + CarPainter.n(s.temp, 0, "°C") + " · Battery " + CarPainter.n(s.volts, 1, " V");
        if (!s.warn.isEmpty()) return new String[]{s.warn, speed, more};
        return dial(t) ? new String[]{speed, more, s.hasTrip ? "This trip " + CarPainter.n(s.tripKm, 1, " km") : ""} : new String[]{t.headline(), t.sub, speed};
    }

    private static String rpm(CarState s) { return Float.isNaN(s.rpm) ? "– rpm" : String.format(Locale.US, "%,d rpm", Math.round(s.rpm / 10) * 10); }
    private static boolean live(CarState s) { return s != null && s.connected && !s.off; }

    static String[] message(CarState s) {
        if (s == null) return new String[]{"Open OBD Dashboard on your phone", "Only while parked. The readings then appear here."};
        if (!s.connected) return new String[]{"Looking for the OBD adapter", "Check that it's plugged in and the ignition is on."};
        return new String[]{"Ignition is off", "The readings come back when you switch it on."};
    }
}
