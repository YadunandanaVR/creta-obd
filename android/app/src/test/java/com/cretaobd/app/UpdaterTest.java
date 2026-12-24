package com.cretaobd.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UpdaterTest {
    private static final String SHA = "9585da713d28ceb097ba04b8d7c14b634507bcd94808a6998aeae232e4e754f4";
    private static String release(String tag, String name, String url, String digest, long size) {
        return "{\"tag_name\":\"" + tag + "\",\"body\":\"New: Faster gauges\\r\\n\\r\\nMore text\",\"assets\":[{\"name\":\"" + name + "\",\"browser_download_url\":\"" + url
                + "\",\"digest\":\"" + digest + "\",\"size\":" + size + "}]}";
    }
    private static String url(String tag) { return "https://github.com/YadunandanaVR/creta-obd/releases/download/" + tag + "/creta-obd.apk"; }

    @Test
    public void readsARelease() throws Exception {
        Updater.Release r = Updater.parse(release("android-20", "creta-obd.apk", url("android-20"), "sha256:" + SHA, 2228651));
        assertNotNull(r);
        assertEquals(20, r.build); assertEquals(SHA, r.sha256); assertEquals("Faster gauges", r.notes);
    }

    @Test
    public void refusesAnythingUnexpected() throws Exception {
        String ok = url("android-20"), d = "sha256:" + SHA;
        assertNull(Updater.parse(release("v2", "creta-obd.apk", ok, d, 100)));
        assertNull(Updater.parse(release("android-20", "other.apk", ok, d, 100)));
        assertNull(Updater.parse(release("android-20", "creta-obd.apk", "https://example.com/creta-obd.apk", d, 100)));
        assertNull(Updater.parse(release("android-20", "creta-obd.apk", ok, "", 100)));                    // no checksum
        assertNull(Updater.parse(release("android-20", "creta-obd.apk", ok, d, 500L << 20)));              // absurd size
    }
}
