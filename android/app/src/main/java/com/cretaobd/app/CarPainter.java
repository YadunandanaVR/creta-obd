package com.cretaobd.app;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.Locale;

/** Draws the pictures for the car's display: the same dial as the phone's Drive page, with less on it, for one short glance. */
final class CarPainter {
    private static final float A0 = 158, SWEEP = 224;      // degrees, clockwise from 3 o'clock
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface num = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface txt = Typeface.create("sans-serif", Typeface.NORMAL);
    private int bg, panel, track, text, muted, ok, warn, bad;

    /** @param theme the phone's colours: background, panel, track, text, muted, ok, warn, bad as rrggbb-rrggbb-... Anything else = emerald. */
    CarPainter(String theme) {
        int[] k = {0x0a1f19, 0x112e26, 0x1f473c, 0xf5f0e1, 0xa9c0b5, 0x7be3ac, 0xffb950, 0xff7466};
        if (theme != null && theme.matches("([0-9a-f]{6}-){7}[0-9a-f]{6}")) {
            String[] t = theme.split("-");
            for (int i = 0; i < 8; i++) k[i] = Integer.parseInt(t[i], 16);
        }
        for (int i = 0; i < 8; i++) k[i] |= 0xff000000;
        bg = k[0]; panel = k[1]; track = k[2]; text = k[3]; muted = k[4]; ok = k[5]; warn = k[6]; bad = k[7];
    }
    private int colour(String name, int other) { return "bad".equals(name) ? bad : "warn".equals(name) ? warn : "ok".equals(name) ? ok : other; }

    /** The speed and rev dial. A warning puts a red frame around it. */
    void cover(Canvas c, float size, CarState s) {
        c.drawColor(bg);
        float m = size * 0.05f;
        dial(c, new RectF(m, m, size - m, size - m), s, Float.isNaN(s.rpm) ? 0 : s.rpm);
        if (!s.warn.isEmpty()) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(m * 0.8f); p.setColor(bad);
            c.drawRect(m * 0.4f, m * 0.4f, size - m * 0.4f, size - m * 0.4f, p);
        }
    }

    /** One reading as a small round gauge. part is 0 to 1, or NaN for a plain number; red marks where trouble starts (2 = never). */
    void tile(Canvas c, float size, float part, float red, String value, String unit, String name) {
        c.drawColor(panel);
        int col = colour(name, text);
        float mid = size / 2;
        if (Float.isNaN(part)) {
            fit(c, value, mid, size * (unit.isEmpty() ? 0.5f : 0.46f), size * 0.34f, size * 0.84f, col, Paint.Align.CENTER, num, true);
            fit(c, unit, mid, size * 0.72f, size * 0.11f, size * 0.84f, muted, Paint.Align.CENTER, txt, false);
            return;
        }
        float w = size * 0.085f, r = size * 0.39f, cy = size * 0.53f;
        RectF o = new RectF(mid - r, cy - r, mid + r, cy + r);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(track); c.drawArc(o, 135, 270, false, p);
        if (red < 1) { p.setColor(blend(bad, track, 0.5f)); c.drawArc(o, 135 + 270 * red, 270 * (1 - red), false, p); }
        if (part > 0) { p.setColor(col); c.drawArc(o, 135, 270 * Math.min(1, part), false, p); }
        fit(c, value, mid, cy - size * 0.02f, size * 0.27f, r * 1.55f, col, Paint.Align.CENTER, num, true);
        fit(c, unit, mid, cy + size * 0.19f, size * 0.1f, r * 1.3f, muted, Paint.Align.CENTER, txt, false);
    }

    /** A round sign with a tick, a cross, or the text itself. */
    void icon(Canvas c, float size, String sign, String name) {
        c.drawColor(panel);
        float m = size / 2, r = size * 0.32f;
        p.setStyle(Paint.Style.FILL); p.setColor(colour(name, track)); c.drawCircle(m, m, r, p);
        int ink = name.isEmpty() ? text : bg;
        if ("ok".equals(sign) || "x".equals(sign)) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * 0.06f); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(ink);
            float a = r * 0.42f;
            if ("ok".equals(sign)) {
                c.drawLine(m - a * 1.1f, m + a * 0.05f, m - a * 0.3f, m + a * 0.85f, p);
                c.drawLine(m - a * 0.3f, m + a * 0.85f, m + a * 1.15f, m - a * 0.75f, p);
            } else { c.drawLine(m - a, m - a, m + a, m + a, p); c.drawLine(m - a, m + a, m + a, m - a, p); }
        } else fit(c, sign, m, m, r * 1.15f, r * 1.5f, ink, Paint.Align.CENTER, num, true);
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

    // ---------------------------------------------------------------- helpers
    static String n(float v, int dec, String unit) { return Float.isNaN(v) ? "–" : String.format(Locale.US, "%." + dec + "f%s", v, unit); }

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
