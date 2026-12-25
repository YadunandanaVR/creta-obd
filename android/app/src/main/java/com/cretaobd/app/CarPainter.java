package com.cretaobd.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import java.util.List;
import java.util.Locale;

/** Draws the pictures for the car's display in the phone's theme: lit gauges with one big figure each, for one short glance. */
final class CarPainter {
    private static final float FROM = 140, SWEEP = 260;      // degrees, clockwise from 3 o'clock
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Typeface num = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface txt = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Context x;
    private final int bg, panel, track, text, muted, ok, warn, bad;
    private final boolean dark;

    /** @param theme the phone's colours: background, panel, track, text, muted, ok, warn, bad as rrggbb-rrggbb-... Anything else = emerald. */
    CarPainter(Context x, String theme) {
        this.x = x;
        int[] k = {0x0a1f19, 0x112e26, 0x2b5548, 0xf5f0e1, 0xa9c0b5, 0x7be3ac, 0xffb950, 0xff7466};
        if (theme != null && theme.matches("([0-9a-f]{6}-){7}[0-9a-f]{6}")) {
            String[] t = theme.split("-");
            for (int i = 0; i < 8; i++) k[i] = Integer.parseInt(t[i], 16);
        }
        for (int i = 0; i < 8; i++) k[i] |= 0xff000000;
        bg = k[0]; panel = k[1]; track = k[2]; text = k[3]; muted = k[4]; ok = k[5]; warn = k[6]; bad = k[7];
        dark = Color.luminance(bg) < 0.4f;
    }
    private int colour(String name, int other) { return "bad".equals(name) ? bad : "warn".equals(name) ? warn : "ok".equals(name) ? ok : other; }

    // ---------------------------------------------------------------- pictures
    /** One reading. part is 0 to 1, or NaN for a plain number; red marks where trouble starts (2 = never). */
    /* label: written on the gauge instead of the symbol. */
    void tile(Canvas c, float size, float part, float red, String value, String unit, String name, String icon, String label) {
        int col = colour(name, text);
        float mid = size / 2;
        base(c, size, size, name.isEmpty() ? muted : col, size * 0.5f);
        if (Float.isNaN(part)) {
            sign(c, icon, mid, size * 0.24f, size * 0.2f, name.isEmpty() ? muted : col);
            fit(c, value, mid, size * 0.54f, size * 0.36f, size * 0.86f, col, num);
            fit(c, unit, mid, size * (label.isEmpty() ? 0.8f : 0.735f), size * 0.12f, size * 0.84f, muted, txt);
            fit(c, label, mid, size * 0.885f, size * 0.105f, size * 0.88f, text, txt);
            return;
        }
        float r = size * 0.385f, cy = size * 0.515f;
        arc(c, mid, cy, r, size * 0.075f, part, red, col);
        fit(c, value, mid, cy - size * 0.015f, size * 0.31f, r * 1.5f, col, num);
        fit(c, unit, mid, cy + size * 0.19f, size * 0.1f, r * 1.1f, muted, txt);
        if (!label.isEmpty()) fit(c, label, mid, size * 0.885f, size * 0.105f, size * 0.88f, text, txt);
        else sign(c, icon, mid, size * 0.865f, size * 0.15f, name.isEmpty() ? muted : col);
    }

    /** A symbol on a lit disc, for full-width rows. */
    void glyph(Canvas c, float size, String icon, String name) {
        int col = colour(name, muted);
        float m = size / 2, r = size * 0.36f;
        base(c, size, size, col, m);
        p.setStyle(Paint.Style.FILL); p.setColor(alpha(col, name.isEmpty() ? 0.16f : 0.24f)); c.drawCircle(m, m, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * 0.016f); p.setColor(alpha(col, 0.6f)); c.drawCircle(m, m, r, p);
        sign(c, icon, m, m, size * 0.42f, name.isEmpty() ? text : col);
    }

    /** Up to four live gauges on one picture. */
    void view(Canvas c, float size, List<CarTile> cells) {
        c.drawColor(dark ? blend(bg, Color.BLACK, 0.55f) : track);
        float gap = size * 0.012f, s = (size - gap * 3) / 2;
        for (int i = 0; i < cells.size() && i < 4; i++) {
            CarTile t = cells.get(i);
            c.save();
            c.translate(gap + i % 2 * (s + gap), gap + i / 2 * (s + gap));
            Path clip = new Path();
            clip.addRoundRect(0, 0, s, s, s * 0.07f, s * 0.07f, Path.Direction.CW);
            c.clipPath(clip);
            tile(c, s, t.part, Float.isNaN(t.red) ? 2 : t.red, t.value, t.unit, t.colour, t.icon, t.title);
            c.restore();
        }
    }

    /** Up to three live readings, large enough for the car's small picture. */
    void table(Canvas c, float size, String title, List<CarTile> cells) {
        base(c, size, size, muted, size * 0.5f);
        fit(c, title, size / 2, size * 0.085f, size * 0.06f, size * 0.9f, muted, txt);
        float h = size * 0.273f, m = size * 0.03f;
        for (int i = 0; i < cells.size() && i < 3; i++) {
            CarTile t = cells.get(i);
            float y = size * 0.155f + i * h;
            p.setStyle(Paint.Style.FILL); p.setColor(alpha(track, dark ? 0.45f : 0.55f));
            c.drawRoundRect(m, y, size - m, y + h * 0.92f, h * 0.16f, h * 0.16f, p);
            left(c, t.title, size * 0.075f, y + h * 0.25f, size * 0.068f, size * 0.85f, muted, txt);
            left(c, t.shown(), size * 0.075f, y + h * 0.64f, size * 0.125f, size * 0.85f, text, num);
        }
    }

    /** Speed and revs, kept simple because the car shows this picture quite small. A warning adds a red frame. */
    void cover(Canvas c, float size, CarState s) {
        boolean over = s.rpm >= s.redline, alarm = !s.warn.isEmpty();
        base(c, size, size, alarm || over ? bad : ok, size * 0.4f);
        c.save();
        if (alarm) c.scale(0.92f, 0.92f, size / 2, size / 2);           // room for the frame
        float mid = size / 2, r = size * 0.41f, cy = size * 0.515f, w = size * 0.075f;
        arc(c, mid, cy, r, w, Float.isNaN(s.rpm) ? 0 : s.rpm / s.rpmMax, s.redline / s.rpmMax, over ? bad : text);
        int step = s.rpmMax > 10000 ? 2000 : 1000;
        for (int v = 0; v <= s.rpmMax; v += step) {
            double t = Math.toRadians(FROM + SWEEP * v / s.rpmMax);
            float tr = r - w * 1.25f;
            put(c, String.valueOf(v / 1000), mid + (float) Math.cos(t) * tr, cy + (float) Math.sin(t) * tr, size * 0.062f, v >= s.redline ? bad : muted, num);
        }
        fit(c, n(s.speed, 0, ""), mid, cy - size * 0.01f, size * 0.37f, r * 1.3f, text, num);
        put(c, "km/h", mid, cy + size * 0.215f, size * 0.085f, muted, txt);
        fit(c, Float.isNaN(s.rpm) ? "– rpm" : String.format(Locale.US, "%,d rpm", Math.round(s.rpm / 10) * 10), mid, size * 0.905f, size * 0.105f, size * 0.55f, over ? bad : text, num);
        c.restore();
        if (alarm) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * 0.03f); p.setColor(bad);
            c.drawRect(size * 0.015f, size * 0.015f, size * 0.985f, size * 0.985f, p);
        }
    }

    // ---------------------------------------------------------------- parts
    /** The panel: slightly lighter at the top, with a soft light behind the gauge. */
    private void base(Canvas c, float w, float h, int light, float cy) {
        p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK);
        p.setShader(new LinearGradient(0, 0, 0, h, blend(track, panel, dark ? 0.35f : 0f), dark ? bg : blend(bg, panel, 0.8f), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(new RadialGradient(w / 2, cy, w * 0.55f, alpha(light, dark ? 0.2f : 0.1f), alpha(light, 0), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    private void arc(Canvas c, float cx, float cy, float r, float w, float part, float red, int col) {
        RectF o = new RectF(cx - r, cy - r, cx + r, cy + r);
        part = Math.max(0, Math.min(1, part));
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(w); p.setColor(dark ? blend(muted, track, 0.14f) : track); c.drawArc(o, FROM, SWEEP, false, p);
        if (red > 0 && red < 1) {              // where it gets too much: a thin red line outside
            float g = r + w * 0.85f;
            p.setStrokeWidth(w * 0.22f); p.setColor(bad);
            c.drawArc(new RectF(cx - g, cy - g, cx + g, cy + g), FROM + SWEEP * red, SWEEP * (1 - red), false, p);
        }
        if (part <= 0.004f) return;
        if (dark) {                            // glow
            p.setStrokeWidth(w * 1.9f); p.setColor(alpha(col, 0.13f)); c.drawArc(o, FROM, SWEEP * part, false, p);
        }
        SweepGradient g = new SweepGradient(cx, cy, new int[]{blend(col, panel, 0.35f), col, col, blend(col, panel, 0.35f)}, new float[]{0, SWEEP * part / 360, 0.86f, 0.9f});
        Matrix m = new Matrix(); m.setRotate(FROM, cx, cy); g.setLocalMatrix(m);
        p.setStrokeWidth(w); p.setColor(Color.BLACK); p.setShader(g); c.drawArc(o, FROM, SWEEP * part, false, p); p.setShader(null);
        double t = Math.toRadians(FROM + SWEEP * part);
        p.setStyle(Paint.Style.FILL); p.setColor(dark ? bg : panel);
        c.drawCircle(cx + (float) Math.cos(t) * r, cy + (float) Math.sin(t) * r, w * 0.24f, p);
    }

    @SuppressLint("UseCompatLoadingForDrawables")
    private void sign(Canvas c, String icon, float cx, float cy, float size, int col) {
        int id = id(icon);
        if (id == 0) return;
        Drawable d = x.getDrawable(id).mutate();
        d.setTint(col);
        int h = Math.round(size / 2);
        c.save(); c.translate(cx, cy);
        d.setBounds(-h, -h, h, h); d.draw(c);
        c.restore();
    }
    static int id(String icon) {
        switch (icon) {
            case "drive": return R.drawable.ic_drive;
            case "health": return R.drawable.ic_health;
            case "trips": return R.drawable.ic_trips;
            case "more": return R.drawable.ic_more;
            case "list": return R.drawable.ic_list;
            case "car": return R.drawable.ic_car;
            case "temp": return R.drawable.ic_temp;
            case "battery": return R.drawable.ic_battery;
            case "leaf": return R.drawable.ic_leaf;
            case "fuel": return R.drawable.ic_fuel;
            case "engine": return R.drawable.ic_engine;
            case "pedal": return R.drawable.ic_pedal;
            case "air": return R.drawable.ic_air;
            case "sun": return R.drawable.ic_sun;
            case "ok": return R.drawable.ic_ok;
            case "warn": return R.drawable.ic_warn;
            case "bad": return R.drawable.ic_bad;
            case "info": return R.drawable.ic_info;
            case "coach": return R.drawable.ic_coach;
            case "bell": return R.drawable.ic_bell;
            case "clock": return R.drawable.ic_clock;
            case "money": return R.drawable.ic_money;
            case "test": return R.drawable.ic_test;
            case "cylinder": return R.drawable.ic_cylinder;
            case "score": return R.drawable.ic_score;
            case "calendar": return R.drawable.ic_calendar;
            default: return 0;
        }
    }

    static String n(float v, int dec, String unit) { return Float.isNaN(v) ? "–" : String.format(Locale.US, "%." + dec + "f%s", v, unit); }

    /** y is the middle of the line. */
    private void put(Canvas c, String t, float x, float y, float size, int color, Typeface f) {
        p.setStyle(Paint.Style.FILL); p.setTypeface(f); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(size); p.setColor(color);
        android.graphics.Rect b = new android.graphics.Rect();
        p.getTextBounds("0", 0, 1, b);
        c.drawText(t, x, y - b.exactCenterY(), p);
    }

    /** put(), shrunk until the text fits the width. */
    private void fit(Canvas c, String t, float x, float y, float size, float max, int color, Typeface f) {
        p.setTypeface(f); p.setTextSize(size);
        float w = p.measureText(t);
        put(c, t, x, y, w > max ? size * max / w : size, color, f);
    }

    private void left(Canvas c, String t, float x, float y, float size, float max, int color, Typeface f) {
        p.setStyle(Paint.Style.FILL); p.setTypeface(f); p.setTextSize(size); p.setColor(color);
        float w = p.measureText(t);
        if (w > max) p.setTextSize(size * Math.max(0.7f, max / w));
        if (p.measureText(t) > max) t = t.substring(0, p.breakText(t, true, max - p.measureText("…"), null)).trim() + "…";
        p.setTextAlign(Paint.Align.LEFT);
        android.graphics.Rect b = new android.graphics.Rect();
        p.getTextBounds("0", 0, 1, b);
        c.drawText(t, x, y - b.exactCenterY(), p);
    }

    private static int alpha(int c, float a) { return (c & 0xffffff) | Math.round(a * 255) << 24; }
    private static int blend(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * t + Color.red(b) * (1 - t)), Math.round(Color.green(a) * t + Color.green(b) * (1 - t)),
                Math.round(Color.blue(a) * t + Color.blue(b) * (1 - t)));
    }
}
