package com.cretaobd.app;

import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

/** The latest readings from the dashboard, for the car screen. Replaced as a whole, never changed. */
final class CarState {
    /** No news from the dashboard for this long: don't keep showing old numbers. */
    static final long STALE_MS = 4000;
    static volatile CarState latest;

    final long at = SystemClock.elapsedRealtime();
    final boolean connected, off, demo;
    final float rpm, speed, rpmMax, redline, speedMax, temp, tempHot, tempWarm, volts, load, throttle, air, kmplNow;   // NaN = no reading
    final String name, gear, tempName, warn;
    final int codes;
    final boolean hasTrip;
    final float tripKm, tripKmpl;
    final int tripMin;
    final String tripCost;

    CarState(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        connected = o.optBoolean("connected"); off = o.optBoolean("off"); demo = o.optBoolean("demo");
        rpm = f(o, "rpm"); speed = f(o, "speed"); temp = f(o, "temp"); volts = f(o, "volts");
        load = f(o, "load"); throttle = f(o, "throttle"); air = f(o, "air"); kmplNow = f(o, "kmplNow");
        rpmMax = (float) Math.max(1000, o.optDouble("rpmMax", 8000)); redline = (float) o.optDouble("redline", 6500);
        speedMax = (float) Math.max(60, o.optDouble("speedMax", 220));
        tempHot = (float) o.optDouble("tempHot", 112); tempWarm = (float) o.optDouble("tempWarm", 70);
        name = s(o, "name"); gear = s(o, "gear"); tempName = s(o, "tempName"); warn = s(o, "warn");
        codes = o.optInt("codes");
        JSONObject t = o.optJSONObject("trip");
        hasTrip = t != null;
        tripKm = t == null ? Float.NaN : f(t, "km"); tripKmpl = t == null ? Float.NaN : f(t, "kmpl");
        tripMin = t == null ? 0 : t.optInt("min"); tripCost = t == null ? "" : s(t, "cost");
    }

    private static float f(JSONObject o, String k) { return o.isNull(k) ? Float.NaN : (float) o.optDouble(k); }
    private static String s(JSONObject o, String k) { return o.isNull(k) ? "" : o.optString(k); }

    /** Everything the large picture shows, rounded as it is drawn. */
    String look() {
        return Math.round(speed) + "/" + Math.round(rpm / 20) + "/" + Math.round(temp) + "/" + Math.round(volts * 10) + "/" + Math.round(kmplNow * 10) + "/" + Math.round(tripKm * 10)
                + "/" + gear + "/" + warn + CarTile.theme;
    }

    static CarState fresh() {
        CarState s = latest;
        return s != null && SystemClock.elapsedRealtime() - s.at < STALE_MS ? s : null;
    }
}
