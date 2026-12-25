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
import android.media.session.MediaController;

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

    @After
    public void clear() { CarState.latest = null; }

    @Test
    public void pictures() throws Exception {
        CarState[] s = {drive(), drive(), drive(), hot(), null};
        String[] name = {"gauges", "engine", "trip", "hot", "nophone"};
        for (int i = 0; i < s.length; i++) {
            Bitmap b = CarMediaService.cover(new CarPainter(), s[i], i < 3 ? i : 0);
            File d = new File("build/car-screens");
            d.mkdirs();
            try (FileOutputStream o = new FileOutputStream(new File(d, name[i] + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
    }

    @Test
    public void missingReadingsStayBlank() throws Exception {
        CarState s = new CarState("{\"connected\":true,\"rpm\":null,\"speed\":null,\"trip\":null,\"gear\":null}");
        assertTrue(Float.isNaN(s.rpm)); assertTrue(Float.isNaN(s.speed));
        assertEquals("", s.gear); assertFalse(s.hasTrip);
        assertEquals("– · – rpm", CarMediaService.lines(s, 0)[0]);
        CarMediaService.cover(new CarPainter(), s, 2);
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
        assertEquals(3, CarMediaService.items(CarMediaService.ROOT, null).size());
        List<MediaItem> g = CarMediaService.items("Gauges", drive());
        assertEquals("68 km/h", g.get(0).getDescription().getTitle());
        assertEquals("2,140 rpm", g.get(1).getDescription().getTitle());
        assertEquals("89°C", g.get(2).getDescription().getTitle());
        assertEquals("Warning", CarMediaService.items("Trip", hot()).get(0).getDescription().getSubtitle());
        assertEquals("Open OBD Dashboard on your phone", CarMediaService.items("Engine", null).get(0).getDescription().getTitle());
    }

    @Test
    public void nowPlayingFollowsTheCar() throws Exception {
        CarMediaService m = Robolectric.buildService(CarMediaService.class).create().get();
        MediaController c = new MediaController(m, m.getSessionToken());
        MediaController.TransportControls t = c.getTransportControls();
        assertNotNull(t);
        CarState.latest = drive();
        assertEquals("68 km/h · 2,140 rpm", CarMediaService.lines(CarState.fresh(), 0)[0]);
        assertEquals("Engine is too hot. Stop safely and switch it off.", CarMediaService.lines(hot(), 1)[0]);
        assertEquals(1, CarMediaService.pageOf("Engine/2"));
        assertNull(m.onGetRoot("some.other.app", 12345, null));      // only Android Auto may read the car's data
    }

    @Test
    public void androidAutoCanFindIt() {
        Context c = ApplicationProvider.getApplicationContext();
        assertEquals(1, c.getPackageManager().queryIntentServices(new Intent("android.media.browse.MediaBrowserService").setPackage(c.getPackageName()), 0).size());
    }
}
