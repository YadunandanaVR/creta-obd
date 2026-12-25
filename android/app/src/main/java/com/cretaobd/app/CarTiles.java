package com.cretaobd.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/**
 * The gauge pictures in the car's lists. Android Auto fetches pictures by address, so the address holds everything
 * that is drawn: a new reading is a new picture, and the same reading comes from Android Auto's own cache. Nothing is
 * looked up here, so another app that opens an address learns nothing about the car.
 */
public class CarTiles extends ContentProvider {
    static final String AUTHORITY = "com.cretaobd.app.car";
    static final int SIZE = 320;

    /** The speed and rev dial. */
    static Uri dial(CarState s) {
        Uri.Builder b = address("dial").appendQueryParameter("m", String.valueOf(Math.round(s.rpmMax))).appendQueryParameter("l", String.valueOf(Math.round(s.redline)))
                .appendQueryParameter("g", s.gear);
        if (!s.warn.isEmpty()) b.appendQueryParameter("w", "1");
        if (!Float.isNaN(s.speed)) b.appendQueryParameter("s", String.valueOf(Math.round(s.speed)));
        if (!Float.isNaN(s.rpm)) b.appendQueryParameter("r", String.valueOf(Math.round(s.rpm / 50) * 50));
        return b.build();
    }
    static Uri of(CarTile t) {
        if ("icon".equals(t.kind)) return icon(t.value, t.colour);
        Uri.Builder b = address("tile").appendQueryParameter("v", t.value).appendQueryParameter("u", t.unit).appendQueryParameter("c", t.colour);
        if (!Float.isNaN(t.part)) b.appendQueryParameter("p", String.format(Locale.US, "%.2f", Math.max(0, Math.min(1, t.part))));
        if (!Float.isNaN(t.red)) b.appendQueryParameter("z", String.format(Locale.US, "%.2f", t.red));
        return b.build();
    }
    static Uri number(String value, String unit, String colour) {
        return address("tile").appendQueryParameter("v", value).appendQueryParameter("u", unit).appendQueryParameter("c", colour).build();
    }
    /** A sign: ok, ! or x. */
    static Uri icon(String sign, String colour) { return address("icon").appendQueryParameter("v", sign).appendQueryParameter("c", colour).build(); }
    private static Uri.Builder address(String kind) { return new Uri.Builder().scheme("content").authority(AUTHORITY).path(kind).appendQueryParameter("k", CarTile.theme); }

    static Bitmap draw(Uri u, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        CarPainter p = new CarPainter(u.getQueryParameter("k"));
        String kind = u.getLastPathSegment();
        if ("dial".equals(kind)) {
            try {
                p.cover(c, size, new CarState(new JSONObject().put("connected", true).put("rpmMax", f(u, "m", 8000)).put("redline", f(u, "l", 6500)).put("gear", s(u, "g"))
                        .put("speed", u.getQueryParameter("s") == null ? JSONObject.NULL : f(u, "s", 0)).put("warn", s(u, "w"))
                        .put("rpm", u.getQueryParameter("r") == null ? JSONObject.NULL : f(u, "r", 0)).toString()));
            } catch (JSONException e) { p.icon(c, size, "!", "bad"); }
        } else if ("icon".equals(kind)) p.icon(c, size, s(u, "v"), s(u, "c"));
        else p.tile(c, size, f(u, "p", Float.NaN), f(u, "z", 2), s(u, "v"), s(u, "u"), s(u, "c"));
        return b;
    }
    private static String s(Uri u, String k) {
        String v = u.getQueryParameter(k);
        return v == null ? "" : v.length() > 16 ? v.substring(0, 16) : v;
    }
    private static float f(Uri u, String k, float none) {
        try {
            float v = Float.parseFloat(s(u, k));
            return Float.isNaN(v) || Math.abs(v) > 30000 ? none : v;
        } catch (NumberFormatException e) { return none; }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return "image/png"; }
    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("read only");
        return openPipeHelper(u, "image/png", null, draw(u, SIZE), (out, uri, type, opts, b) -> {
            try (OutputStream o = new FileOutputStream(out.getFileDescriptor())) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
            catch (IOException ignored) { }          // the car no longer wants it
        });
    }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
