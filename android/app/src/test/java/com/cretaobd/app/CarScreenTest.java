package com.cretaobd.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;

import android.content.Intent;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;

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

    private void shot(String name, int w, int h, RectF area, CarState s, int view, boolean dark) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        String[] m = CarActivity.message(s);
        new CarPainter().draw(new Canvas(b), area, s, s == null || Float.isNaN(s.rpm) ? 0 : s.rpm, view, dark, m[0], m[1]);
        File d = new File("build/car-screens");
        d.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(d, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test
    public void pictures() throws Exception {
        RectF wide = new RectF(0, 100, 1920, 720), std = new RectF(0, 80, 800, 480), split = new RectF(0, 80, 560, 720);
        shot("wide-drive", 1920, 720, wide, drive(), CarPainter.GAUGES, true);
        shot("wide-engine", 1920, 720, wide, drive(), CarPainter.ENGINE, true);
        shot("wide-trip-day", 1920, 720, wide, drive(), CarPainter.TRIP, false);
        shot("wide-hot", 1920, 720, wide, hot(), CarPainter.GAUGES, true);
        shot("wide-hot-day", 1920, 720, wide, hot(), CarPainter.ENGINE, false);
        shot("small-drive", 800, 480, std, drive(), CarPainter.GAUGES, true);
        shot("split-drive", 560, 720, split, drive(), CarPainter.GAUGES, true);
        shot("wide-nophone", 1920, 720, wide, null, CarPainter.GAUGES, true);
    }

    @Test
    public void missingReadingsStayBlank() throws Exception {
        CarState s = new CarState("{\"connected\":true,\"rpm\":null,\"speed\":null,\"trip\":null,\"gear\":null}");
        assertTrue(Float.isNaN(s.rpm)); assertTrue(Float.isNaN(s.speed));
        assertEquals("", s.gear); assertFalse(s.hasTrip);
        shot("wide-blank", 1920, 720, new RectF(0, 100, 1920, 720), s, CarPainter.TRIP, true);
    }

    @Test
    public void oldReadingsAreDropped() throws Exception {
        CarState.latest = drive();
        assertEquals(CarState.latest, CarState.fresh());
        ShadowSystemClock.advanceBy(Duration.ofMillis(CarState.STALE_MS + 1));
        assertNull(CarState.fresh());
    }

    private void screen(String name, CarState s, int tab) throws Exception {
        CarState.latest = s;
        try (ActivityController<CarActivity> c = Robolectric.buildActivity(CarActivity.class).setup()) {
            View v = c.get().findViewById(android.R.id.content);
            if (tab >= 0) {
                java.util.ArrayList<View> found = new java.util.ArrayList<>();
                v.findViewsWithText(found, new String[]{"Gauges", "Engine", "Trip"}[tab], View.FIND_VIEWS_WITH_TEXT);
                found.get(0).performClick();
            }
            org.robolectric.shadows.ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
            Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            File d = new File("build/car-screens");
            d.mkdirs();
            try (FileOutputStream o = new FileOutputStream(new File(d, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        } finally { CarState.latest = null; }
    }

    @Test
    @Config(sdk = 34, qualifiers = "w1280dp-h480dp-land-night-mdpi")
    public void wholeScreen() throws Exception {
        screen("app-drive", drive(), 0);
        screen("app-engine", hot(), 1);
        screen("app-nophone", null, -1);
    }

    @Test
    public void androidAutoCanFindTheCarScreen() {
        android.content.Context c = ApplicationProvider.getApplicationContext();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.CAR_LAUNCHER").setPackage(c.getPackageName());
        assertEquals(1, c.getPackageManager().queryIntentActivities(i, 0).size());
        assertEquals(android.content.pm.ApplicationInfo.CATEGORY_GAME, c.getApplicationInfo().category);
    }
}
