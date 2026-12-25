package com.cretaobd.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Locale;

/** Draws the pictures for the car's display: the same dial as the phone's Drive page, with less on it, for one short glance. */
final class CarPainter {
    static final int GAUGES = 0, ENGINE = 1, TRIP = 2;

    private static final float A0 = 158, SWEEP = 224;      // degrees, clockwise from 3 o'clock
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface num = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface txt = Typeface.create("sans-serif", Typeface.NORMAL);
    private int bg, panel, track, text, muted, ok, warn, bad;

    private void palette(boolean dark) {
        bg = Color.parseColor(dark ? "#0a1f19" : "#eef2ee"); panel = Color.parseColor(dark ? "#112e26" : "#ffffff");
        track = Color.parseColor(dark ? "#1f473c" : "#d3ddd7"); text = Color.parseColor(dark ? "#f5f0e1" : "#10201a");
        muted = Color.parseColor(dark ? "#a9c0b5" : "#4d6359"); ok = Color.parseColor(dark ? "#7be3ac" : "#0c7c43");
        warn = Color.parseColor(dark ? "#ffb950" : "#955b00"); bad = Color.parseColor(dark ? "#ff7466" : "#c42233");
    }

    /** A square picture for the car: the dial, or four large readings. A warning turns the frame red. */
    void cover(Canvas c, float size, CarState s, int view) {
        palette(true);
        c.drawColor(bg);
        float m = size * 0.05f;
        RectF a = new RectF(m, m, size - m, size - m);
        if (s == null) { fit(c, "OBD", size / 2, size / 2, size * 0.3f, a.width(), muted, Paint.Align.CENTER, num, true); return; }
        if (view == GAUGES) dial(c, a, s, Float.isNaN(s.rpm) ? 0 : s.rpm); else tiles(c, a, s, view, m * 0.7f);
        if (!s.warn.isEmpty()) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(m * 0.8f); p.setColor(bad);
            c.drawRect(m * 0.4f, m * 0.4f, size - m * 0.4f, size - m * 0.4f, p);
        }
    }

    /** One reading as a small round gauge. part is 0 to 1, or NaN for a plain number; red marks where trouble starts (2 = never). */
    void tile(Canvas c, float size, float part, float red, String value, String unit, String colour) {
        palette(true);
        c.drawColor(panel);
        int col = "bad".equals(colour) ? bad : "warn".equals(colour) ? warn : "ok".equals(colour) ? ok : text;
        float mid = size / 2;
        if (Float.isNaN(part)) {
            fit(c, value, mid, size * 0.46f, size * 0.34f, size * 0.84f, col, Paint.Align.CENTER, num, true);
            put(c, unit, mid, size * 0.72f, size * 0.11f, muted, Paint.Align.CENTER, txt);
            return;
        }
        float w = size * 0.085f, r = size * 0.39f, cy = size * 0.53f;
        RectF o = new RectF(mid - r, cy - r, mid + r, cy + r);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(track); c.drawArc(o, 135, 270, false, p);
        if (red < 1) { p.setColor(blend(bad, track, 0.5f)); c.drawArc(o, 135 + 270 * red, 270 * (1 - red), false, p); }
        if (part > 0) { p.setColor(col); c.drawArc(o, 135, 270 * Math.min(1, part), false, p); }
        fit(c, value, mid, cy - size * 0.02f, size * 0.27f, r * 1.55f, col, Paint.Align.CENTER, num, true);
        put(c, unit, mid, cy + size * 0.19f, size * 0.1f, muted, Paint.Align.CENTER, txt);
    }

    /** A warning sign. */
    void alert(Canvas c, float size) {
        palette(true);
        c.drawColor(bad);
        put(c, "!", size / 2, size * 0.5f, size * 0.7f, bg, Paint.Align.CENTER, num);
    }

    /** The four readings of a page: names, then values. */
    static String[][] values(CarState s, int view) {
        if (view == ENGINE) return new String[][]{{"Engine load", "Throttle", "Intake air", "Fault codes"},
                {n(s.load, 0, "%"), n(s.throttle, 0, "%"), n(s.air, 0, "°C"), s.codes == 0 ? "None" : String.valueOf(s.codes)}};
        if (view == TRIP) return new String[][]{{"This trip", "Time", "Average", "Fuel cost"}, s.hasTrip
                ? new String[]{n(s.tripKm, 1, " km"), s.tripMin + " min", n(s.tripKmpl, 1, " km/L"), s.tripCost.isEmpty() ? "–" : s.tripCost}
                : new String[]{"–", "–", "–", "–"}};
        return new String[][]{{s.tempName, "Battery", "Mileage now", "This trip"},
                {n(s.temp, 0, "°C"), n(s.volts, 1, " V"), n(s.kmplNow, 1, " km/L"), s.hasTrip ? n(s.tripKm, 1, " km") : "–"}};
    }

    private void dial(Canvas c, RectF b, CarState s, float rpm) {
        // The arc spans 1 radius up and sin(22°) = 0.37 radius down; keep the stroke inside the box.
        float w = Math.min(b.width() / 2f, b.height() / 1.45f) * 0.15f;
        float r = Math.min(b.width() / 2f, b.height() / 1.45f) - w * 0.55f;
        float cx = b.centerX(), cy = b.top + (b.height() - r * 1.40f) / 2f + r;
        RectF o = new RectF(cx - r, cy - r, cx + r, cy + r);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(track); c.drawArc(o, A0, SWEEP, false, p);
        float red = Math.min(1, s.redline / s.rpmMax);
        p.setColor(blend(bad, track, 0.5f)); c.drawArc(o, A0 + SWEEP * red, SWEEP * (1 - red), false, p);
        boolean over = rpm >= s.redline;
        if (rpm > 0) { p.setColor(over ? bad : text); c.drawArc(o, A0, SWEEP * Math.min(1, rpm / s.rpmMax), false, p); }
        int step = s.rpmMax > 10000 ? 2000 : 1000;
        for (int v = 0; v <= s.rpmMax; v += step) {
            double t = Math.toRadians(A0 + SWEEP * v / s.rpmMax);
            float cos = (float) Math.cos(t), sin = (float) Math.sin(t);
            if (v > 0 && v < s.rpmMax) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2, r * 0.018f)); p.setColor(bg);
                c.drawLine(cx + cos * (r - w * 0.55f), cy + sin * (r - w * 0.55f), cx + cos * (r + w * 0.55f), cy + sin * (r + w * 0.55f), p);
            }
            float tr = r - w * 1.12f;
            put(c, String.valueOf(v / 1000), cx + cos * tr, cy + sin * tr, r * 0.115f, v >= s.redline ? bad : muted, Paint.Align.CENTER, num);
        }
        put(c, Float.isNaN(s.speed) ? "–" : String.valueOf(Math.round(s.speed)), cx, cy - r * 0.10f, r * 0.72f, text, Paint.Align.CENTER, num);
        put(c, "km/h", cx, cy + r * 0.27f, r * 0.13f, muted, Paint.Align.CENTER, txt);
        if (!s.gear.isEmpty()) put(c, "Gear " + s.gear, cx, cy - r * 0.56f, r * 0.15f, text, Paint.Align.CENTER, num);
        if (!Float.isNaN(s.rpm)) fit(c, String.format(Locale.US, "%,d rpm", Math.round(s.rpm)), cx, cy + r * 0.44f, r * 0.15f, r * 0.9f, over ? bad : text, Paint.Align.CENTER, num, true);
    }

    private void tiles(Canvas c, RectF b, CarState s, int view, float gap) {
        String[][] t4 = values(s, view);
        String[] k = t4[0], v = t4[1];
        int[] col = {text, text, text, text};
        if (view == ENGINE && s.codes > 0) col[3] = bad;
        float w = (b.width() - gap) / 2, h = (b.height() - gap) / 2;
        for (int i = 0; i < 4; i++) {
            float x = b.left + (i % 2) * (w + gap), y = b.top + (i / 2) * (h + gap);
            RectF t = new RectF(x, y, x + w, y + h);
            box(c, t, panel, Math.min(w, h) * 0.12f);
            float in = w * 0.09f, vs = Math.min(h * 0.36f, w * 0.30f);
            fit(c, k[i], x + in, y + h * 0.29f, Math.min(h * 0.17f, w * 0.13f), w - in * 2, muted, Paint.Align.LEFT, txt, false);
            fit(c, v[i], x + in, y + h * 0.64f, vs, w - in * 2, col[i], Paint.Align.LEFT, num, true);
        }
    }

    // ---------------------------------------------------------------- helpers
    static String n(float v, int dec, String unit) { return Float.isNaN(v) ? "–" : String.format(Locale.US, "%." + dec + "f%s", v, unit); }

    private void box(Canvas c, RectF r, int color, float radius) {
        p.setStyle(Paint.Style.FILL); p.setColor(color); c.drawRoundRect(r, radius, radius, p);
    }

    private void put(Canvas c, String t, float x, float y, float size, int color, Paint.Align al, Typeface f) {
        p.setStyle(Paint.Style.FILL); p.setTypeface(f); p.setTextAlign(al); p.setTextSize(size); p.setColor(color);
        c.drawText(t, x, y - (p.ascent() + p.descent()) / 2, p);       // y = middle of the line
    }

    /** put(), shrunk until the text fits the width. */
    private void fit(Canvas c, String t, float x, float y, float size, float max, int color, Paint.Align al, Typeface f, boolean bold) {
        p.setTypeface(f); p.setTextSize(size); p.setFakeBoldText(bold && f == txt);
        float w = p.measureText(t);
        put(c, t, x, y, w > max ? size * max / w : size, color, al, f);
        p.setFakeBoldText(false);
    }

    private static int blend(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * t + Color.red(b) * (1 - t)), Math.round(Color.green(a) * t + Color.green(b) * (1 - t)),
                Math.round(Color.blue(a) * t + Color.blue(b) * (1 - t)));
    }
}
