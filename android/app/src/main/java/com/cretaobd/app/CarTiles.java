package com.cretaobd.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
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
    private static final String TYPE = "image/jpeg";
    /** Ready-made pictures, so that the car gets them at once. */
    private static final LruCache<String, byte[]> READY = new LruCache<>(120);

    /** The large picture of a tile, also used for the tiles in a grid. */
    static Uri of(CarTile t) {
        if ("icon".equals(t.kind)) return glyph(t.icon, t.colour);
        return gauge(t.part, t.red, t.value, t.unit, t.colour, t.icon);
    }
    static Uri gauge(float part, float red, String value, String unit, String colour, String icon) {
        Uri.Builder b = address("tile").appendQueryParameter("v", value).appendQueryParameter("u", unit).appendQueryParameter("c", colour).appendQueryParameter("i", icon);
        if (!Float.isNaN(part)) b.appendQueryParameter("p", String.format(Locale.US, "%.2f", Math.max(0, Math.min(1, part))));
        if (!Float.isNaN(red)) b.appendQueryParameter("z", String.format(Locale.US, "%.2f", red));
        return b.build();
    }
    static Uri speed(CarState s) {
        return gauge(Float.isNaN(s.speed) ? 0 : s.speed / s.speedMax, Float.NaN, CarPainter.n(s.speed, 0, ""), "km/h", s.warn.isEmpty() ? "" : "bad", "drive");
    }
    static Uri rpm(CarState s) {
        float r = Float.isNaN(s.rpm) ? 0 : Math.round(s.rpm / 50) * 50;
        return gauge(r / s.rpmMax, s.redline / s.rpmMax, Float.isNaN(s.rpm) ? "–" : String.format(Locale.US, "%,d", (int) r), "rpm", r >= s.redline ? "bad" : "", "engine");
    }
    /** Just a symbol. */
    static Uri glyph(String icon, String colour) { return address("glyph").appendQueryParameter("i", icon).appendQueryParameter("c", colour).build(); }
    private static Uri.Builder address(String kind) { return new Uri.Builder().scheme("content").authority(AUTHORITY).path(kind).appendQueryParameter("k", CarTile.theme); }

    static Bitmap draw(Context x, Uri u, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        CarPainter p = new CarPainter(x, u.getQueryParameter("k"));
        if ("glyph".equals(u.getLastPathSegment())) p.glyph(c, size, s(u, "i"), s(u, "c"));
        else p.tile(c, size, f(u, "p", Float.NaN), f(u, "z", 2), s(u, "v"), s(u, "u"), s(u, "c"), s(u, "i"));
        return b;
    }
    static byte[] ready(Context x, Uri u) {
        String k = u.toString();
        byte[] d = READY.get(k);
        if (d == null) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(24000);
            Bitmap b = draw(x, u, SIZE);
            b.compress(Bitmap.CompressFormat.JPEG, 94, o);
            b.recycle();
            READY.put(k, d = o.toByteArray());
        }
        return d;
    }

    private static String s(Uri u, String k) {
        String v = u.getQueryParameter(k);
        return v == null ? "" : v.length() > 16 ? v.substring(0, 16) : v;
    }
    private static float f(Uri u, String k, float none) {
        try { float v = Float.parseFloat(u.getQueryParameter(k)); return Float.isInfinite(v) ? none : v; }
        catch (RuntimeException e) { return none; }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { return TYPE; }
    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("read only");
        return openPipeHelper(u, TYPE, null, ready(getContext(), u), (out, uri, type, opts, d) -> {
            try (OutputStream o = new FileOutputStream(out.getFileDescriptor())) { o.write(d); }
            catch (IOException ignored) { }          // the car no longer wants it
        });
    }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
