package com.cretaobd.app;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The dashboard on the car's own display, as an Android Auto "parked app": a full-screen activity in the car's
 * launcher, which Android Auto closes when the car moves. Needs Android 15 on the phone.
 *
 * Android Auto lists apps made with the Car App Library only if they come from Google Play. Parked apps are covered
 * by its "Unknown sources" setting. It accepts only games as parked apps so far, hence appCategory in the manifest.
 *
 * It only shows readings that the phone app already has: there is no way to send anything to the car from here.
 */
public class CarActivity extends Activity {
    private static final String[] VIEWS = {"Gauges", "Engine", "Trip"};
    private static final long FRAME_MS = 100;

    private final TextView[] tabs = new TextView[VIEWS.length];
    private TextView open;
    private LinearLayout root;
    private Dash dash;
    private int view;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (saved != null) view = saved.getInt("view");
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(10), dp(16), 0);
        for (int i = 0; i < VIEWS.length; i++) {
            int n = i;
            tabs[i] = button(bar, VIEWS[i]);
            tabs[i].setOnClickListener(v -> { view = n; style(); });
        }
        open = button(bar, "Open on the phone");
        open.setOnClickListener(v -> openPhoneApp());
        dash = new Dash(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(bar, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        root.addView(dash, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        root.setOnApplyWindowInsetsListener((v, in) -> {       // keep clear of the car's own bars
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
            }
            return in;
        });
        setContentView(root);
        style();
    }

    @Override
    protected void onStart() {
        super.onStart();
        MainActivity.setCarShown(true);
        root.removeCallbacks(frame);
        frame.run();
    }
    @Override
    protected void onStop() {
        root.removeCallbacks(frame);
        MainActivity.setCarShown(false);
        super.onStop();
    }
    @Override
    protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("view", view); }
    @Override
    public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); style(); }     // day and night

    /** The phone app does the reading, so it has to be open. It belongs on the phone's display, not on the car's. */
    private void openPhoneApp() {
        try {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
        } catch (RuntimeException e) { Log.w("CretaOBD", "couldn't open the phone app", e); }
    }

    private boolean dark() { return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView button(LinearLayout bar, String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(20);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(56)); t.setMinWidth(dp(104));
        t.setPadding(dp(20), 0, dp(20), 0);
        t.setClickable(true); t.setFocusable(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        p.setMarginEnd(dp(10));
        bar.addView(t, p);
        return t;
    }

    private void style() {
        boolean dark = dark();
        int text = Color.parseColor(dark ? "#f5f0e1" : "#10201a"), bg = Color.parseColor(dark ? "#0a1f19" : "#eef2ee");
        root.setBackgroundColor(bg);
        for (int i = 0; i < tabs.length; i++) paint(tabs[i], i == view ? text : Color.parseColor(dark ? "#112e26" : "#ffffff"), i == view ? bg : text);
        paint(open, text, bg);
        dash.last = null;
        dash.invalidate();
    }
    private void paint(TextView t, int fill, int ink) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill); d.setCornerRadius(dp(14));
        t.setBackground(d);
        t.setTextColor(ink);
    }

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            root.postDelayed(this, FRAME_MS);
            boolean data = CarState.fresh() != null;
            for (TextView t : tabs) t.setVisibility(data ? View.VISIBLE : View.GONE);
            open.setVisibility(data || MainActivity.alive() ? View.GONE : View.VISIBLE);
            dash.step();
        }
    };

    static String[] message(CarState s) {
        if (s == null) return new String[]{"Open OBD Dashboard on your phone", "The gauges then appear here by themselves."};
        if (!s.connected) return new String[]{"Looking for the OBD adapter", "Check that it's plugged in and the ignition is on."};
        return new String[]{"Ignition is off", "The gauges come back when you switch it on."};
    }

    private final class Dash extends View {
        private final CarPainter painter = new CarPainter();
        private CarState last;
        private boolean blank;
        private float rpm;

        Dash(Context c) { super(c); }

        /** Redraw only when something changed. The revs glide to the new reading. */
        void step() {
            CarState s = CarState.fresh();
            float target = s == null || Float.isNaN(s.rpm) ? 0 : s.rpm;
            float next = Math.abs(target - rpm) < 15 ? target : rpm + (target - rpm) * 0.45f;
            if (s == last && next == rpm && blank == (s == null)) return;
            rpm = next; last = s; blank = s == null;
            invalidate();
        }
        @Override
        protected void onDraw(Canvas c) {
            CarState s = CarState.fresh();
            String[] m = message(s);
            painter.draw(c, new RectF(0, 0, getWidth(), getHeight()), s, rpm, view, dark(), m[0], m[1]);
        }
    }
}
