package com.cretaobd.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Locale;

/**
 * Draws the car screen: the same cluster as the phone's Drive page, but larger and with less on it, so one short
 * glance is enough. No scrolling, nothing moving except the readings themselves.
 */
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

    /** @param rpm eased engine speed, so the bar glides between readings; area is the part no button covers */
    void draw(Canvas c, RectF area, CarState s, float rpm, int view, boolean dark, String message, String detail) {
        palette(dark);
        c.drawColor(bg);
        float m = Math.min(area.width(), area.height()) * 0.04f;
        RectF a = new RectF(area.left + m, area.top + m, area.right - m, area.bottom - m);
        if (s == null || !s.connected || s.off) { message(c, a, message, detail); return; }
        if (!s.warn.isEmpty()) {
            float h = Math.min(a.height() * 0.14f, a.width() * 0.09f);
            RectF b = new RectF(a.left, a.bottom - h, a.right, a.bottom);
            box(c, b, bad, h * 0.25f);
            fit(c, s.warn, b.centerX(), b.centerY(), h * 0.46f, b.width() * 0.94f, dark ? bg : Color.WHITE, Paint.Align.CENTER, txt, true);
            a.bottom -= h + m * 0.7f;
        }
        boolean wide = a.width() > a.height() * 1.45f;
        RectF dial, side;
        if (wide) {
            float w = Math.min(a.width() * 0.56f, a.height() * 1.25f);
            dial = new RectF(a.left, a.top, a.left + w, a.bottom);
            side = new RectF(dial.right + m, a.top, a.right, a.bottom);
        } else {
            float h = Math.min(a.height() * 0.62f, a.width() * 0.86f);
            dial = new RectF(a.left, a.top, a.right, a.top + h);
            side = new RectF(a.left, dial.bottom + m * 0.5f, a.right, a.bottom);
        }
        dial(c, dial, s, rpm);
        tiles(c, side, s, view, m);
    }

    private void message(Canvas c, RectF a, String title, String detail) {
        float size = Math.min(a.height() * 0.12f, a.width() * 0.055f);
        fit(c, title, a.centerX(), a.centerY() - size * 0.8f, size, a.width() * 0.92f, text, Paint.Align.CENTER, txt, true);
        fit(c, detail, a.centerX(), a.centerY() + size * 0.6f, size * 0.62f, a.width() * 0.92f, muted, Paint.Align.CENTER, txt, false);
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
        String[] k, v; int[] col = {text, text, text, text};
        if (view == ENGINE) {
            k = new String[]{"Engine load", "Throttle", "Intake air", "Fault codes"};
            v = new String[]{n(s.load, 0, "%"), n(s.throttle, 0, "%"), n(s.air, 0, "°C"), s.codes == 0 ? "None" : String.valueOf(s.codes)};
            if (s.codes > 0) col[3] = bad;
        } else if (view == TRIP) {
            k = new String[]{"This trip", "Time", "Average", "Fuel cost"};
            v = s.hasTrip ? new String[]{n(s.tripKm, 1, " km"), s.tripMin + " min", n(s.tripKmpl, 1, " km/L"), s.tripCost.isEmpty() ? "–" : s.tripCost}
                    : new String[]{"–", "–", "–", "–"};
        } else {
            k = new String[]{s.tempName, "Battery", "Mileage now", "This trip"};
            v = new String[]{n(s.temp, 0, "°C"), n(s.volts, 1, " V"), n(s.kmplNow, 1, " km/L"), s.hasTrip ? n(s.tripKm, 1, " km") : "–"};
            col[0] = Float.isNaN(s.temp) ? text : s.temp >= s.tempHot ? bad : s.temp >= s.tempHot - 7 ? warn : s.temp >= s.tempWarm ? ok : text;
        }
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
    private static String n(float v, int dec, String unit) { return Float.isNaN(v) ? "–" : String.format(Locale.US, "%." + dec + "f%s", v, unit); }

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
