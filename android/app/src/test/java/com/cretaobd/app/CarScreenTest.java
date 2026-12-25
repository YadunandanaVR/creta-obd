package com.cretaobd.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.browse.MediaBrowser.MediaItem;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class CarScreenTest {
    private static final String BASE = "\"connected\":true,\"off\":false,\"name\":\"Test\",\"rpmMax\":8000,\"redline\":6500,\"tempName\":\"Coolant\",\"tempHot\":112,\"tempWarm\":70,"
            + "\"volts\":14.4,\"load\":42.3,\"throttle\":23.5,\"air\":31,\"kmplNow\":16.4,\"trip\":{\"km\":18.62,\"min\":34,\"kmpl\":14.8,\"cost\":\"₹126\"},";
    private static CarState drive() throws Exception { return new CarState("{" + BASE + "\"rpm\":2140,\"speed\":68,\"gear\":4,\"temp\":89,\"codes\":0,\"warn\":\"\"}"); }
    private static CarState hot() throws Exception {
        return new CarState("{" + BASE + "\"rpm\":6830,\"speed\":124,\"gear\":3,\"temp\":116,\"codes\":2,\"warn\":\"Engine is too hot. Stop safely and switch it off.\"}");
    }

    private static final String EMERALD = "0a1f19-112e26-2b5548-f5f0e1-a9c0b5-7be3ac-ffb950-ff7466", KITT = "000000-0a0606-2c0f0f-ffe4e1-b0706a-39e07a-ffb020-ff2020",
            LIGHT = "eef2f6-ffffff-d5dde6-0f1720-5b6b7d-0c7c43-955b00-d4263a";
    private static String g(String id, String t, String i, String s, String v, String u, double p, String c, String more) {
        return "{'id':'" + id + "','k':'gauge','t':'" + t + "','i':'" + i + "','s':'" + s + "','v':'" + v + "','u':'" + u + "','p':" + p + ",'c':'" + c + "'" + more + "}";
    }
    private static String r(String id, String t, String s, String i, String c, String g) {
        return "{'id':'" + id + "','k':'icon','row':1,'t':'" + t + "','s':'" + s + "','i':'" + i + "','c':'" + c + "','g':'" + g + "'}";
    }
    /** What carPages() in car.js sends. */
    private static void pages(String theme) throws Exception { pages(theme, "", ""); }
    private static void pages(String theme, String from, String to) throws Exception {
        CarTile.accept(("{'theme':'" + theme + "','pages':[{'id':'Drive','t':'Drive','k':'folder','items':[{'id':'dial','k':'speed','t':'Speed','s':'Speed, revs, gear','i':'drive','pics':[" + g("a", "Coolant", "temp", "", "90", "°C", 0.692, "ok", ",'z':0.862") + "," + g("b", "Battery", "battery", "", "14.4", "V", 0.733, "ok", "") + "," + g("c", "Fuel", "fuel", "", "45", "%", 0.45, "", "") + ",{'k':'number','t':'Distance','i':'trips','v':'18','u':'km'}]},"
                + "{'id':'vengine','k':'view','t':'Engine','s':'Four live gauges','i':'engine','cells':[" + g("a", "Coolant", "temp", "", "89", "°C", 0.685, "ok", ",'z':0.862") + "," + g("b", "Battery", "battery", "", "14.4", "V", 0.733, "ok", "") + ","
                + g("c", "Engine load", "engine", "", "42", "%", 0.42, "", "") + ",{'k':'number','t':'Distance','i':'trips','v':'18.6','u':'km'}],'pics':[" + g("a", "Coolant", "temp", "", "90", "°C", 0.692, "ok", ",'z':0.862") + "," + g("b", "Battery", "battery", "", "14.4", "V", 0.733, "ok", "") + "," + g("c", "Fuel", "fuel", "", "45", "%", 0.45, "", "") + ",{'k':'number','t':'Distance','i':'trips','v':'18','u':'km'}]},"
                + g("temp", "Coolant", "temp", "Normal", "89", "°C", 0.685, "ok", ",'z':0.862") + "," + g("volts", "Battery", "battery", "Charging", "14.4", "V", 0.733, "ok", "") + ","
                + g("now", "Mileage now", "leaf", "Economical", "16.4", "km/L", 0.547, "ok", "") + ",{'id':'tripkm','k':'number','t':'This trip','i':'trips','s':'34 minutes','v':'18.6','u':'km'},"
                + g("fuel", "Fuel", "fuel", "Fill up soon", "9", "%", 0.09, "warn", "") + "," + g("throttle", "Throttle", "pedal", "Accelerator", "0", "%", 0, "", "") + "]},"
                + "{'id':'Health','t':'Health','k':'folder','items':[" + r("mil", "Check-engine light is on", "See Health on the phone when parked", "engine", "bad", "Needs attention") + ","
                + r("dtcP0171", "P0171: System too lean (Bank 1)", "Attention. Vacuum leak", "warn", "warn", "Needs attention") + "," + g("mon", "Self-tests", "test", "Still running", "7", "of 9", 0.778, "warn", ",'g':'Tests'") + ","
                + r("chk1", "Coolant temperature", "89 °C.", "ok", "ok", "All good") + "]},"
                + "{'id':'Trips','t':'Trips','k':'folder','items':[{'id':'tcost','k':'number','t':'Fuel cost','i':'money','s':'This trip','v':'₹126','u':'','g':'This trip'}," + g("tscore", "Driving", "score", "Good", "82", "/100", 0.82, "ok", ",'g':'This trip'") + ","
                + r("trip1", "18.6 km in 34 minutes", "24 Dec, 14.8 km/L", "trips", "", "Past trips") + "]},"
                + "{'id':'More','t':'More','k':'folder','items':[{'id':'live','k':'folder','row':1,'t':'All live data','s':'34 readings','i':'list','items':[" + "{'id':'lt1','k':'table','row':1,'t':'Fuel & Air, 1 of 2','s':'Air flow','i':'fuel','cells':[{'t':'Barometric pressure','v':'94','u':'kPa'},{'t':'Short-term fuel trim of bank 1','v':'-5.5','u':'%'},{'t':'Fuel system status','v':'Closed loop','u':''}]}" + "]},"
                + "{'id':'vdial','k':'speed','t':'Moving dial','i':'drive'},{'id':'coach','k':'folder','row':1,'t':'Driving coach','s':'Tips','i':'coach','items':[]}," + r("car", "Hyundai Creta", "Connected", "car", "", "") + "]}]}").replace(from, to).replace('\'', '"'));
    }

    @After
    public void clear() { CarState.latest = null; CarTile.pages = java.util.Collections.emptyList(); CarTile.theme = ""; }

    private static void save(String name, Bitmap b) throws Exception {
        File d = new File("build/car-screens");
        d.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(d, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    /** Roughly how Android Auto lays a page out beside the map: three tiles across, or full-width rows, with headings. */
    private static Bitmap page(String tab, CarState s, boolean night) throws Exception {
        Context x = ApplicationProvider.getApplicationContext();
        int w = 1040, gap = 24, cell = (w - gap * 4) / 3, y = gap;
        Bitmap b = Bitmap.createBitmap(w, 1500, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(night ? 0xff101316 : 0xfff2f3f7);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        String head = "";
        int col = 0;
        for (MediaItem i : CarMediaService.items(tab, s)) {
            android.os.Bundle e = i.getDescription().getExtras();
            boolean row = e.getInt("android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT") == 1;
            String g = e.getString("android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT", "");
            if ((row || !g.equals(head)) && col > 0) { col = 0; y += cell + 110; }
            p.setColor(night ? 0xffe8eaed : 0xff202124);
            if (!g.equals(head)) { head = g; p.setTextSize(30); c.drawText(g, gap, y + 34, p); y += 58; }
            assertEquals("image/jpeg", x.getContentResolver().getType(i.getDescription().getIconUri()));
            Bitmap art = CarTiles.draw(x, i.getDescription().getIconUri(), CarTiles.SIZE);
            int size = row ? 104 : cell, left = gap + col * (cell + gap);
            c.save();
            Path clip = new Path(); clip.addRoundRect(left, y, left + size, y + size, size * 0.09f, size * 0.09f, Path.Direction.CW); c.clipPath(clip);
            c.drawBitmap(art, null, new RectF(left, y, left + size, y + size), p);
            c.restore();
            float tx = row ? left + size + 28 : left, ty = row ? y + 44 : y + size + 40;
            p.setTextSize(32); c.drawText(String.valueOf(i.getDescription().getTitle()), tx, ty, p);
            p.setAlpha(170); p.setTextSize(28); c.drawText(String.valueOf(i.getDescription().getSubtitle()), tx, ty + 38, p); p.setAlpha(255);
            if (row) y += size + 20; else if (++col == 3) { col = 0; y += cell + 110; }
        }
        return b;
    }

    private static Bitmap large(Context x, CarState s, String id) { return CarTiles.draw(x, CarMediaService.picture(s, CarTile.find(CarTile.pages, id)), 640); }

    @Test
    public void pictures() throws Exception {
        Context x = ApplicationProvider.getApplicationContext();
        pages(EMERALD);
        for (String t : CarMediaService.PAGES) save("page-" + t, page(t, drive(), true));
        save("page-Drive-day", page("Drive", drive(), false));
        save("page-Drive-hot", page("Drive", hot(), true));
        Bitmap six = Bitmap.createBitmap(1950, 640, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(six);
        c.drawBitmap(large(x, drive(), "dial"), 0, 0, null);
        c.drawBitmap(large(x, hot(), "dial"), 655, 0, null);
        c.drawBitmap(CarMediaService.dialArt(x, drive()), 1310, 0, null);
        save("table", large(x, drive(), "lt1"));
        save("large", six);
        pages(KITT); save("page-Drive-kitt", page("Drive", drive(), true));
        save("large-kitt", large(x, drive(), "dial"));
        pages(LIGHT); save("page-Drive-light", page("Drive", drive(), false));
        save("large-light", large(x, drive(), "dial"));
        for (String bad : new String[]{"/tile?p=x&v=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&z=1e99&k=nonsense", "/tile?p=1e99&z=-4", "/view?g=x&g=%3A%2F&g=content%3A%2F%2Fa%2Fb%3Fv%3D1&g=&g=1", "/glyph?i=../x", "/dial"})
            CarTiles.draw(x, android.net.Uri.parse("content://" + CarTiles.AUTHORITY + bad), 320);
    }

    /** The first picture is drawn, the next request for it has to come from memory. */
    @Test
    public void picturesAreKept() {
        Context x = ApplicationProvider.getApplicationContext();
        android.net.Uri u = CarTiles.glyph("ok", "ok");
        byte[] a = CarTiles.ready(x, u);
        assertTrue(a.length > 1000);
        assertSame(a, CarTiles.ready(x, CarTiles.glyph("ok", "ok")));
    }

    @Test
    public void everySymbolExists() throws Exception {
        String js = new String(java.nio.file.Files.readAllBytes(new File("../../car.js").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        for (String n : "drive health trips more list car temp battery leaf fuel engine pedal air sun ok warn bad info coach bell clock money test cylinder score calendar".split(" "))
            assertTrue(n, CarPainter.id(n) != 0);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:gauge|number)\\(\"\\w+\", \"[^\"]+\", \"(\\w+)\"").matcher(js);
        int n = 0;
        while (m.find()) { n++; assertTrue(m.group(1), CarPainter.id(m.group(1)) != 0); }
        assertTrue("found " + n, n > 10);
    }

    @Test
    public void missingReadingsStayBlank() throws Exception {
        CarState s = new CarState("{\"connected\":true,\"rpm\":null,\"speed\":null,\"trip\":null,\"gear\":null}");
        assertTrue(Float.isNaN(s.rpm)); assertTrue(Float.isNaN(s.speed));
        assertEquals("", s.gear); assertFalse(s.hasTrip);
        assertEquals("–", CarMediaService.lines(s, null)[0]);
        assertEquals("– rpm", CarMediaService.lines(s, null)[1]);
    }

    @Test
    public void oldReadingsAreDropped() throws Exception {
        CarState.latest = drive();
        assertEquals(CarState.latest, CarState.fresh());
        ShadowSystemClock.advanceBy(Duration.ofMillis(CarState.STALE_MS + 1));
        assertNull(CarState.fresh());
    }

    @Test
    public void lists() throws Exception {
        List<MediaItem> tabs = CarMediaService.items(CarMediaService.ROOT, null);
        assertEquals(4, tabs.size());
        for (MediaItem i : tabs) assertNotNull(ApplicationProvider.getApplicationContext().getContentResolver().openInputStream(i.getDescription().getIconUri()));
        assertEquals("Loading", CarMediaService.items("Drive", drive()).get(0).getDescription().getTitle());
        pages(EMERALD);
        List<MediaItem> g = CarMediaService.items("Drive", drive());
        assertEquals(8, g.size());
        assertEquals("Speed", g.get(0).getDescription().getTitle());
        assertEquals("Warning", CarMediaService.items("Drive", hot()).get(0).getDescription().getSubtitle());
        assertEquals("Open OBD Dashboard on your phone", CarMediaService.items("Drive", null).get(0).getDescription().getTitle());
        assertTrue(CarMediaService.items("More", null).get(0).isBrowsable());
        assertEquals("Fuel & Air, 1 of 2", CarMediaService.items("live", drive()).get(0).getDescription().getTitle());
        assertEquals("Nothing here yet", CarMediaService.items("coach", drive()).get(0).getDescription().getTitle());
    }

    /** The car reloads a whole list when anything in it changes, so other figures must not change the list. */
    @Test
    public void figuresDontChangeAList() throws Exception {
        pages(EMERALD);
        CarState a = drive(), b = new CarState("{" + BASE + "\"rpm\":3340,\"speed\":81,\"gear\":5,\"temp\":90,\"codes\":0,\"warn\":\"\"}");
        String before = CarMediaService.text(CarMediaService.items("Drive", a)), text = CarMediaService.lines(a, CarTile.find(CarTile.pages, "vengine"))[1];
        android.net.Uri dial = CarMediaService.picture(a, CarTile.find(CarTile.pages, "dial")), engine = CarMediaService.picture(a, CarTile.find(CarTile.pages, "vengine"));
        pages(EMERALD, "'v':'42'", "'v':'55'");       // engine load is only in the large view
        assertEquals(before, CarMediaService.text(CarMediaService.items("Drive", b)));
        assertFalse(text.equals(CarMediaService.lines(b, CarTile.find(CarTile.pages, "vengine"))[1]));       // the text does follow
        // a new picture flickers behind everything, so other figures must not change it either, but a warning must
        assertEquals(dial, CarMediaService.picture(b, CarTile.find(CarTile.pages, "dial")));
        assertEquals(engine, CarMediaService.picture(b, CarTile.find(CarTile.pages, "vengine")));
        assertFalse(dial.equals(CarMediaService.picture(hot(), CarTile.find(CarTile.pages, "dial"))));
        assertFalse(before.equals(CarMediaService.text(CarMediaService.items("Drive", hot()))));
    }

    @Test
    public void largeView() throws Exception {
        pages(EMERALD);
        assertEquals("68 km/h", CarMediaService.lines(drive(), null)[0]);
        assertEquals("2,150 rpm · Gear 4", CarMediaService.lines(drive(), null)[1]);
        assertEquals("Coolant 89 °C · Battery 14.4 V", CarMediaService.lines(drive(), CarTile.find(CarTile.pages, "vengine"))[0]);
        assertEquals("Engine load 42% · Distance 18.6 km", CarMediaService.lines(drive(), CarTile.find(CarTile.pages, "vengine"))[1]);
        assertEquals(4, CarMediaService.buttons(true).getCustomActions().size());
        assertEquals("Coolant 89 °C", CarMediaService.lines(drive(), CarTile.find(CarTile.pages, "temp"))[0]);
        assertEquals("68 km/h · 2,150 rpm", CarMediaService.lines(drive(), CarTile.find(CarTile.pages, "temp"))[2]);
        assertEquals("Engine is too hot. Stop safely and switch it off.", CarMediaService.lines(hot(), CarTile.find(CarTile.pages, "temp"))[0]);
        assertEquals("vengine", CarMediaService.step("dial", 1));
        assertEquals("throttle", CarMediaService.step("dial", -1));
        assertEquals("vdial", CarMediaService.step("car", 1));         // folders are skipped
        assertEquals("dial", CarMediaService.step("gone", 1));
    }

    @Test
    public void onlyAndroidAutoMayRead() {
        CarMediaService m = Robolectric.buildService(CarMediaService.class).create().get();
        assertNotNull(m.getSessionToken());
        assertNull(m.onGetRoot("some.other.app", 12345, null));
    }

    @Test
    public void androidAutoCanFindIt() {
        Context c = ApplicationProvider.getApplicationContext();
        assertEquals(1, c.getPackageManager().queryIntentServices(new Intent("android.media.browse.MediaBrowserService").setPackage(c.getPackageName()), 0).size());
    }
}
