package com.cretaobd.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;

import androidx.car.app.model.ActionStrip;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.testing.TestCarContext;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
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
        String[] m = CarDashService.DashScreen.message(s);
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

    @Test
    public void onlyButtonWithoutThePhoneIsStart() {
        TestCarContext c = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext());
        NavigationTemplate t = (NavigationTemplate) new CarDashService.DashScreen(c).onGetTemplate();
        ActionStrip strip = t.getActionStrip();
        assertEquals(1, strip.getActions().size());
        assertEquals("Start", strip.getActions().get(0) instanceof androidx.car.app.model.Action
                ? ((androidx.car.app.model.Action) strip.getActions().get(0)).getTitle().toString() : "");
    }
}
