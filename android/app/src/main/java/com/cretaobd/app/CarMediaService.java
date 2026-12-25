package com.cretaobd.app;

import android.content.Context;
import android.content.Intent;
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
import android.view.KeyEvent;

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
    static final String DIAL = "dial", MOVING = "vdial";
    private static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
    /**
     * The text of the large view follows each reading. Its picture doesn't: Android Auto also fills the screen behind it
     * with a blurred copy, so every new picture shows as a flicker. Pictures therefore only change in steps, and are sent
     * by address, so an unchanged one isn't loaded again. Only the "Moving dial" tile draws a new one each time.
     *
     * A list is different: Android Auto can only load it again as a whole, which
     * shows as a blink. So the page sends figures for the lists only in clear steps (hold() in car.js), and a list is
     * sent again only when something really changed and has stayed that way for a moment.
     */
    private static final long EVERY_MS = 1000, LARGE_MS = 400, SETTLE_MS = 3000;
    private static final int ART = 640;
    private static volatile CarMediaService current;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService draw = Executors.newSingleThreadExecutor();      // pictures, away from the phone app's own screen
    private final Map<String, String> sent = new HashMap<>();      // lists the car has open, as last sent
    private final Map<String, String> next = new HashMap<>();      // what a list will change to, and since when
    private final Map<String, Long> since = new HashMap<>();
    private final Map<String, String> urgent = new HashMap<>();    // the warning a list was sent with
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
            @Override public void onCustomAction(String a, Bundle b) { play("next".equals(a) ? step(now, 1) : a); }
            /** The buttons on the steering wheel, also without next and previous buttons on the screen. */
            @Override public boolean onMediaButtonEvent(Intent i) {
                KeyEvent e = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                int k = e == null ? 0 : e.getKeyCode();
                if (k != KeyEvent.KEYCODE_MEDIA_NEXT && k != KeyEvent.KEYCODE_MEDIA_PREVIOUS) return super.onMediaButtonEvent(i);
                if (e.getAction() == KeyEvent.ACTION_DOWN) play(step(now, k == KeyEvent.KEYCODE_MEDIA_NEXT ? 1 : -1));
                return true;
            }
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
        CarState s = CarState.fresh();
        List<MediaItem> l = items(parent, s);
        if (!ROOT.equals(parent)) { sent.put(parent, text(l)); next.remove(parent); urgent.put(parent, urgency(parent, s)); show(); }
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
        for (CarTile t : page.items) l.add(item(t.id, t.title, t.sub, t.row || t.symbol() ? CarTiles.glyph(t.icon, t.colour) : CarTiles.of(t), t.folder(), t.group, t.row));
        if (l.isEmpty()) l.add(item(DIAL, "Nothing here yet", "It fills up as you drive.", CarTiles.glyph("info", ""), false, "", true));
        return l;
    }

    private static MediaItem item(String id, String title, String sub, Uri art, boolean folder, String group, boolean row) {
        Bundle b = style(group, row);
        if (folder) b.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1);
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconUri(art).setExtras(b).build(),
                folder ? MediaItem.FLAG_BROWSABLE : MediaItem.FLAG_PLAYABLE);
    }
    /** Changes to this can't wait: a warning, or readings starting or stopping. */
    private static String urgency(String parent, CarState s) { return live(s) + "/" + (CarTile.find(CarTile.pages, parent) != null) + "/" + (s == null ? "" : s.warn); }
    static String text(List<MediaItem> l) {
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

    /** Android Auto always draws its player around a media app. Its own music buttons are left out, and these go in their place. */
    static PlaybackState buttons(boolean playing) {
        return new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH)
                .addCustomAction(DIAL, "Speed", R.drawable.ic_drive)
                .addCustomAction("vengine", "Engine", R.drawable.ic_engine)
                .addCustomAction("vtrip", "Trip", R.drawable.ic_trips)
                .addCustomAction("next", "Next reading", R.drawable.ic_next)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1 : 0).build();
    }
    private void state() { session.setPlaybackState(buttons(playing)); }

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
            List<MediaItem> l = items(parent, s);
            String is = text(l), u = urgency(parent, s);
            if (is.equals(sent.get(parent))) { next.remove(parent); continue; }
            if (!is.equals(next.get(parent))) { next.put(parent, is); since.put(parent, t); }
            if (u.equals(urgent.get(parent)) && t - since.get(parent) < SETTLE_MS) continue;
            sent.put(parent, is); urgent.put(parent, u);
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
        boolean moving = MOVING.equals(now) && live(s);
        Uri pic = moving ? null : picture(s, t);
        String id = now, all = String.join("\n", x) + (moving ? s.look() + CarTile.theme : pic);
        if (all.equals(lastText)) return;
        lastText = all;
        draw.execute(() -> {
            Bitmap art = moving ? dialArt(this, s) : null;
            if (!moving) CarTiles.ready(this, pic);
            main.post(() -> {
                if (current != this || !all.equals(lastText)) return;           // something newer is on its way
                MediaMetadata.Builder b = new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id)
                        .putString(MediaMetadata.METADATA_KEY_TITLE, x[0])
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, x[1])
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, x[2])
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, -1);
                if (moving) b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
                else b.putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, pic.toString());
                session.setMetadata(b.build());
            });
        });
    }

    /** The large picture: gauges that move in steps, or a symbol. */
    static Uri picture(CarState s, CarTile t) {
        if (dial(t) && !live(s)) return CarTiles.glyph("car", "");
        if (t != null && !t.pics.isEmpty()) return CarTiles.view(t.pics, dial(t) && !s.warn.isEmpty());
        if (t == null || t.symbol()) return CarTiles.glyph(t == null ? "drive" : t.icon, "");
        return CarTiles.of(t);
    }
    static Bitmap dialArt(Context c, CarState s) {
        Bitmap b = Bitmap.createBitmap(ART, ART, Bitmap.Config.ARGB_8888);
        new CarPainter(c, CarTile.theme).cover(new Canvas(b), ART, s);
        return b;
    }

    private static boolean dial(CarTile t) { return t == null || "speed".equals(t.kind); }

    /** Title, second line, third line. A warning always comes first, and the speed is always there. */
    static String[] lines(CarState s, CarTile t) {
        if (!live(s)) {
            String[] m = message(s);
            return dial(t) ? new String[]{m[0], m[1], ""} : new String[]{t.headline(), t.sub, m[0]};
        }
        String speed = CarPainter.n(s.speed, 0, " km/h") + " · " + rpm(s);
        String more = s.tempName + " " + CarPainter.n(s.temp, 0, "°C") + " · Battery " + CarPainter.n(s.volts, 1, " V");
        if (!s.warn.isEmpty()) return new String[]{s.warn, speed, more};
        if (dial(t)) return new String[]{CarPainter.n(s.speed, 0, " km/h"), rpm(s) + (s.gear.isEmpty() ? "" : " · Gear " + s.gear), more};
        if (t.cells.isEmpty()) return new String[]{t.headline(), t.sub, speed};
        // the figures of a view also in words: the player's text is larger than its picture
        String[] l = {"", "", speed};
        int half = t.cells.size() < 3 ? 1 : t.symbol() && !"table".equals(t.kind) ? 2 : 1;
        for (int i = 0; i < t.cells.size(); i++) { int k = i < half ? 0 : 1; l[k] += (l[k].isEmpty() ? "" : " · ") + t.cells.get(i).headline(); }
        if (l[1].isEmpty()) l[1] = t.sub;
        return l;
    }

    private static String rpm(CarState s) { return Float.isNaN(s.rpm) ? "– rpm" : String.format(Locale.US, "%,d rpm", Math.round(s.rpm / 50) * 50); }
    private static boolean live(CarState s) { return s != null && s.connected && !s.off; }

    static String[] message(CarState s) {
        if (s == null) return new String[]{"Open OBD Dashboard on your phone", "Only while parked. The readings then appear here."};
        if (!s.connected) return new String[]{"Looking for the OBD adapter", "Check that it's plugged in and the ignition is on."};
        return new String[]{"Ignition is off", "The readings come back when you switch it on."};
    }
}
