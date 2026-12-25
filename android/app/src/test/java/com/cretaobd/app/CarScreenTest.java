package com.cretaobd.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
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
    /** What carPages() in car.js sends. */
    private static void pages(String theme) throws Exception {
        CarTile.accept(("{'theme':'" + theme + "','pages':[{'id':'Drive','t':'Drive','k':'folder','items':[{'id':'dial','k':'dial'},"
                + "{'id':'temp','s':'Coolant','k':'gauge','v':'89','u':'°C','t':'89 °C','p':0.685,'z':0.862,'c':'ok'},{'id':'volts','s':'Battery','k':'gauge','v':'14.4','u':'V','t':'14.4 V','p':0.733},"
                + "{'id':'now','s':'Mileage now','k':'gauge','v':'16.4','u':'km/L','t':'16.4 km/L','p':0.547},{'id':'tripkm','s':'This trip','k':'number','v':'18.6','u':'km','t':'18.6 km','c':''}]},"
                + "{'id':'Health','t':'Health','k':'folder','items':[{'id':'mil','k':'icon','t':'Check-engine light is on','s':'Look at Health on the phone when parked','v':'x','c':'bad'},"
                + "{'id':'dtcP0171','k':'icon','t':'P0171: System too lean (Bank 1)','s':'Attention. Vacuum/intake leak','v':'!','c':'warn'},{'id':'chk1','k':'icon','t':'Coolant temperature','s':'89 °C.','v':'ok','c':'ok'},"
                + "{'id':'mon','s':'Self-tests ready','k':'gauge','v':'7','u':'of 9','t':'7 of 9','p':0.778,'c':'warn'},{'id':'idle','s':'Idle smoothness','k':'number','v':'±12','u':'rpm','t':'Smooth','c':'ok'}]},"
                + "{'id':'Trips','t':'Trips','k':'folder','items':[{'id':'tcost','s':'Fuel cost','k':'number','v':'₹126','u':'1.2 L','t':'₹126','c':''},{'id':'tscore','s':'Driving: Good','k':'gauge','v':'82','u':'/100','t':'82 /100','p':0.82,'c':'ok'},"
                + "{'id':'trip1','s':'24 Dec, 34 min, 14.8 km/L','k':'number','v':'18.6','u':'km','t':'18.6 km','c':''}]},"
                + "{'id':'More','t':'More','k':'folder','items':[{'id':'live','k':'folder','t':'All live data','s':'34 readings','v':'34','items':[{'id':'l33','s':'Barometric pressure','k':'number','v':'94','u':'kPa','t':'94 kPa','c':''}]},"
                + "{'id':'coach','k':'folder','t':'Driving coach','s':'Tips','v':'–','items':[]},{'id':'car','k':'icon','t':'Hyundai Creta','s':'Connected','v':'i','c':''}]}]}").replace('\'', '"'));
    }

    @After
    public void clear() { CarState.latest = null; CarTile.pages = java.util.Collections.emptyList(); CarTile.theme = ""; }

    private static void save(String name, Bitmap b) throws Exception {
        File d = new File("build/car-screens");
        d.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(d, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    /** Every tile, drawn from its address the way Android Auto gets it, on one sheet: a row per list, then other themes. */
    @Test
    public void tiles() throws Exception {
        android.content.ContentResolver r = ApplicationProvider.getApplicationContext().getContentResolver();
        List<List<MediaItem>> rows = new java.util.ArrayList<>();
        pages(EMERALD);
        for (String p : CarMediaService.PAGES) rows.add(CarMediaService.items(p, drive()));
        rows.add(CarMediaService.items("Drive", hot()));
        pages(KITT); rows.add(CarMediaService.items("Drive", drive())); rows.add(CarMediaService.items("Health", drive()));
        pages(LIGHT); rows.add(CarMediaService.items("Drive", drive()));
        int cell = CarTiles.SIZE + 20;
        Bitmap sheet = Bitmap.createBitmap(cell * 6, cell * rows.size(), Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(sheet);
        c.drawColor(0xfff2f4f8);
        for (int y = 0; y < rows.size(); y++) for (int x = 0; x < rows.get(y).size(); x++) {
            android.net.Uri u = rows.get(y).get(x).getDescription().getIconUri();
            assertEquals("image/png", r.getType(u));
            c.drawBitmap(CarTiles.draw(u, CarTiles.SIZE), x * cell + 10, y * cell + 10, null);
        }
        save("tiles", sheet);
        CarTiles.draw(android.net.Uri.parse("content://" + CarTiles.AUTHORITY + "/tile?p=x&v=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa&z=1e99&k=nonsense"), 320);
        CarTiles.draw(android.net.Uri.parse("content://" + CarTiles.AUTHORITY + "/dial?m=-5&r=9e9"), 320);
    }

    @Test
    public void missingReadingsStayBlank() throws Exception {
        CarState s = new CarState("{\"connected\":true,\"rpm\":null,\"speed\":null,\"trip\":null,\"gear\":null}");
        assertTrue(Float.isNaN(s.rpm)); assertTrue(Float.isNaN(s.speed));
        assertEquals("", s.gear); assertFalse(s.hasTrip);
        assertEquals("– · – rpm", CarMediaService.lines(s, null)[0]);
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
        assertEquals(4, CarMediaService.items(CarMediaService.ROOT, null).size());
        assertEquals("Loading", CarMediaService.items("Drive", drive()).get(0).getDescription().getTitle());
        pages(EMERALD);
        List<MediaItem> g = CarMediaService.items("Drive", drive());
        assertEquals(5, g.size());
        assertEquals("68 km/h", g.get(0).getDescription().getTitle());
        assertEquals("89 °C", g.get(1).getDescription().getTitle());
        assertEquals("Warning", CarMediaService.items("Drive", hot()).get(0).getDescription().getSubtitle());
        assertEquals("Open OBD Dashboard on your phone", CarMediaService.items("Drive", null).get(0).getDescription().getTitle());
        assertTrue(CarMediaService.items("More", null).get(0).isBrowsable());
        assertEquals("94 kPa", CarMediaService.items("live", drive()).get(0).getDescription().getTitle());
        assertEquals("Nothing here yet", CarMediaService.items("coach", drive()).get(0).getDescription().getTitle());
    }

    @Test
    public void largeView() throws Exception {
        pages(EMERALD);
        assertEquals("68 km/h · 2,140 rpm", CarMediaService.lines(drive(), null)[0]);
        assertEquals("89 °C", CarMediaService.lines(drive(), CarTile.find(CarTile.pages, "temp"))[0]);
        assertEquals("68 km/h · 2,140 rpm", CarMediaService.lines(drive(), CarTile.find(CarTile.pages, "temp"))[2]);
        assertEquals("Engine is too hot. Stop safely and switch it off.", CarMediaService.lines(hot(), CarTile.find(CarTile.pages, "temp"))[0]);
        assertEquals("temp", CarMediaService.step("dial", 1));
        assertEquals("tripkm", CarMediaService.step("dial", -1));
        assertEquals("car", CarMediaService.step("car", 1));         // folders are skipped
        assertEquals("dial", CarMediaService.step("gone", 1));
        save("large", CarTiles.draw(CarMediaService.cover(drive(), null), 480));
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
