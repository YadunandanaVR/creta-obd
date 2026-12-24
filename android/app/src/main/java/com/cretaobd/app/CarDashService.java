package com.cretaobd.app;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.car.app.AppManager;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.validation.HostValidator;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

/**
 * The dashboard on the car's own display through Android Auto.
 *
 * Android Auto gives navigation apps a surface to draw on, which is what live gauges need, so the service is declared
 * as one. It never starts navigation, so Google Maps keeps guiding. It only shows readings that the phone app
 * already has: there is no way to send anything to the car from here.
 */
public class CarDashService extends CarAppService {
    @NonNull
    @Override
    public HostValidator createHostValidator() {       // only Google's own car hosts may connect
        return new HostValidator.Builder(getApplicationContext())
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build();
    }

    @NonNull
    @Override
    @SuppressWarnings("deprecation")
    public Session onCreateSession() { return new DashSession(); }

    static class DashSession extends Session {
        private DashScreen screen;
        @NonNull
        @Override
        public Screen onCreateScreen(@NonNull Intent intent) { return screen = new DashScreen(getCarContext()); }
        @Override
        public void onCarConfigurationChanged(@NonNull Configuration c) { if (screen != null) screen.redraw(); }
    }

    static class DashScreen extends Screen implements SurfaceCallback, DefaultLifecycleObserver {
        private static final String[] VIEWS = {"Gauges", "Engine", "Trip"};
        private static final long FRAME_MS = 100;

        private final Handler main = new Handler(Looper.getMainLooper());
        private final CarPainter painter = new CarPainter();
        private Surface surface;
        private int width, height;
        private final Rect stable = new Rect();
        private int view;
        private float rpm;
        private CarState drawn;
        private boolean dirty = true, started, noData = true;

        DashScreen(CarContext c) {
            super(c);
            getLifecycle().addObserver(this);
        }

        // ------------------------------------------------------------ lifecycle
        @Override
        public void onCreate(@NonNull LifecycleOwner o) {
            getCarContext().getCarService(AppManager.class).setSurfaceCallback(this);
            if (!MainActivity.alive()) openPhoneApp();
        }
        @Override
        public void onStart(@NonNull LifecycleOwner o) {
            started = true;
            MainActivity.setCarShown(true);
            redraw();
            main.removeCallbacks(frame);
            main.post(frame);
        }
        @Override
        public void onStop(@NonNull LifecycleOwner o) {
            started = false;
            main.removeCallbacks(frame);
            MainActivity.setCarShown(false);
        }

        /** The phone app does the reading, so it has to be open. Android may refuse to open it by itself on a locked phone. */
        private void openPhoneApp() {
            try {
                getCarContext().startActivity(new Intent(getCarContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) { Log.w("CretaOBD", "couldn't open the phone app", e); }
        }

        // ------------------------------------------------------------ buttons
        @NonNull
        @Override
        public Template onGetTemplate() {
            ActionStrip.Builder s = new ActionStrip.Builder();
            if (noData) s.addAction(new Action.Builder().setTitle("Start").setOnClickListener(this::openPhoneApp).build());
            else {
                int next = (view + 1) % VIEWS.length;
                s.addAction(new Action.Builder().setTitle(VIEWS[next]).setOnClickListener(() -> { view = next; redraw(); invalidate(); }).build());
            }
            return new NavigationTemplate.Builder().setActionStrip(s.build()).build();
        }

        // ------------------------------------------------------------ drawing
        @Override
        public void onSurfaceAvailable(@NonNull SurfaceContainer c) {
            surface = c.getSurface(); width = c.getWidth(); height = c.getHeight();
            redraw();
        }
        @Override
        public void onSurfaceDestroyed(@NonNull SurfaceContainer c) { surface = null; }
        @Override
        public void onStableAreaChanged(@NonNull Rect r) { stable.set(r); redraw(); }

        void redraw() { dirty = true; }

        private final Runnable frame = new Runnable() {
            @Override
            public void run() {
                if (!started) return;
                main.postDelayed(this, FRAME_MS);
                CarState s = CarState.fresh();
                if ((s == null) != noData) { noData = s == null; dirty = true; invalidate(); }
                float target = s == null || Float.isNaN(s.rpm) ? 0 : s.rpm;
                float next = Math.abs(target - rpm) < 15 ? target : rpm + (target - rpm) * 0.45f;
                if (!dirty && s == drawn && next == rpm) return;
                rpm = next;
                if (paint(s)) { drawn = s; dirty = false; }
            }
        };

        private boolean paint(CarState s) {
            Surface f = surface;
            if (f == null || !f.isValid()) return false;
            Canvas c = null;
            try {
                c = f.lockHardwareCanvas();
                String[] m = message(s);
                painter.draw(c, area(c), s, rpm, view, getCarContext().isDarkMode(), m[0], m[1]);
                return true;
            } catch (RuntimeException e) {         // the car took the surface away in the middle of a frame
                Log.w("CretaOBD", "car frame", e);
                return false;
            } finally {
                if (c != null) try { f.unlockCanvasAndPost(c); } catch (RuntimeException ignored) { }
            }
        }

        private RectF area(Canvas c) {
            Rect r = new Rect(0, 0, width > 0 ? width : c.getWidth(), height > 0 ? height : c.getHeight());
            Rect safe = new Rect(stable);
            return new RectF(!stable.isEmpty() && safe.intersect(r) ? safe : r);
        }

        static String[] message(CarState s) {
            if (s == null) return new String[]{"Open OBD Dashboard on your phone", "Do this before you drive off. The gauges appear here by themselves."};
            if (!s.connected) return new String[]{"Looking for the OBD adapter", "Check that it's plugged in and the ignition is on."};
            return new String[]{"Ignition is off", "The gauges come back when you switch it on."};
        }
    }
}
