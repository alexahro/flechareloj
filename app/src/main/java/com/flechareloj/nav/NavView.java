package com.flechareloj.nav;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

public class NavView extends View implements SensorEventListener {

    static final long LOOP_MS = 42000;
    static final long CAL_WAIT_MS = 5000, CAL_MEASURE_MS = 1000;
    static final int GREEN = Color.rgb(0, 230, 90);

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final SharedPreferences prefs;
    private final Vibrator vib;
    private final SensorManager sm;
    private final GestureDetector gd;
    private final Controller ctl;
    private final Context ctx;
    private final long t0 = SystemClock.uptimeMillis();

    private float rotation;
    private boolean demo;

    private int lastKind = -1, lastManeuver = -2;
    private boolean cued;

    private boolean menuOpen = false;
    private int menuPage = 0;
    private final RectF[] btn = new RectF[6];
    private final String[] btnLabel = new String[6];

    private boolean calibrating = false;
    private long calStart;
    private float sumX, sumY;
    private int sumN;
    private String msg = null;
    private long msgUntil = 0;

    public NavView(Context c) {
        super(c);
        ctx = c;
        prefs = c.getSharedPreferences("flecha", Context.MODE_PRIVATE);
        rotation = prefs.getFloat("rotation", 0f);
        demo = prefs.getBoolean("demo", false);
        vib = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        ctl = new Controller(c);
        for (int i = 0; i < 6; i++) btn[i] = new RectF();
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public void onLongPress(MotionEvent e) {
                if (calibrating) return;
                menuOpen = !menuOpen;
                menuPage = 0;
                buzz(new long[]{0, 40});
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (menuOpen) menuTap(e.getX(), e.getY());
                return true;
            }
        });
        setKeepScreenOn(true);
    }

    /** Link o texto recibido desde otra app (WhatsApp, etc.). */
    public void receiveText(String text) {
        demo = false;
        prefs.edit().putBoolean("demo", false).apply();
        showMsg("Link recibido");
        ctl.setDestinationFromText(text);
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return gd.onTouchEvent(e); }

    // ---------------------------------------------------------------- menu

    private void layoutMenu(int w, int h) {
        float m = Math.min(w, h) * 0.04f;
        float cw = (w - 3 * m) / 2f, ch = (h - 4 * m) / 3f;
        for (int i = 0; i < 6; i++) {
            int col = i % 2, row = i / 2;
            float l = m + col * (cw + m), t = m + row * (ch + m);
            btn[i].set(l, t, l + cw, t + ch);
        }
        if (menuPage == 0) {
            btnLabel[0] = "GIRAR 90\u00B0";
            btnLabel[1] = "- 15\u00B0";
            btnLabel[2] = "+ 15\u00B0";
            btnLabel[3] = "MI POSTURA";
            btnLabel[4] = "RESET " + Math.round(rotation) + "\u00B0";
            btnLabel[5] = "MAS >";
        } else {
            btnLabel[0] = "PEGAR CONFIG";
            btnLabel[1] = "PEGAR DESTINO";
            btnLabel[2] = "DETENER RUTA";
            btnLabel[3] = ctl.cfg.profileLabel();
            btnLabel[4] = "DEMO: " + (demo ? "SI" : "NO");
            btnLabel[5] = "< VOLVER";
        }
    }

    private String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cd = cm == null ? null : cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0) return "";
            CharSequence t = cd.getItemAt(0).coerceToText(ctx);
            return t == null ? "" : t.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private void menuTap(float x, float y) {
        for (int i = 0; i < 6; i++) {
            if (!btn[i].contains(x, y)) continue;
            buzz(new long[]{0, 25});
            if (menuPage == 0) {
                switch (i) {
                    case 0: applyRotation(rotation + 90); break;
                    case 1: applyRotation(rotation - 15); break;
                    case 2: applyRotation(rotation + 15); break;
                    case 3: startCalibration(); break;
                    case 4: applyRotation(0); break;
                    case 5: menuPage = 1; break;
                }
            } else {
                switch (i) {
                    case 0:
                        showMsg(ctl.pasteConfig(clipboardText()));
                        menuOpen = false;
                        break;
                    case 1:
                        String t = clipboardText();
                        if (t.trim().isEmpty()) { showMsg("Portapapeles\nvacio"); }
                        else { setDemo(false); ctl.setDestinationFromText(t); showMsg("Buscando destino"); }
                        menuOpen = false;
                        break;
                    case 2:
                        ctl.clearRoute();
                        showMsg("Ruta detenida");
                        menuOpen = false;
                        break;
                    case 3:
                        ctl.changeProfile();
                        break;
                    case 4:
                        setDemo(!demo);
                        break;
                    case 5: menuPage = 0; break;
                }
            }
            return;
        }
    }

    private void setDemo(boolean v) {
        demo = v;
        prefs.edit().putBoolean("demo", v).apply();
    }

    private void applyRotation(float r) {
        rotation = ((r + 180f) % 360f + 360f) % 360f - 180f;
        prefs.edit().putFloat("rotation", rotation).apply();
    }

    // --------------------------------------------------------- calibracion

    private void startCalibration() {
        Sensor acc = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        menuOpen = false;
        if (acc == null) {
            showMsg("Sin sensor.\nUsa 90\u00B0 y 15\u00B0");
            return;
        }
        calibrating = true;
        calStart = SystemClock.uptimeMillis();
        sumX = sumY = 0;
        sumN = 0;
        sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override public void onSensorChanged(SensorEvent ev) {
        if (!calibrating) return;
        long el = SystemClock.uptimeMillis() - calStart;
        if (el >= CAL_WAIT_MS && el < CAL_WAIT_MS + CAL_MEASURE_MS) {
            sumX += ev.values[0];
            sumY += ev.values[1];
            sumN++;
        } else if (el >= CAL_WAIT_MS + CAL_MEASURE_MS) {
            calibrating = false;
            sm.unregisterListener(this);
            if (sumN == 0) { showMsg("Sin datos.\nReintenta"); return; }
            float ax = sumX / sumN, ay = sumY / sumN;
            double mag = Math.hypot(ax, ay);
            if (mag < 2.5) {
                showMsg("Reloj muy plano.\nInclinalo o usa \u00B115\u00B0");
                buzz(new long[]{0, 120, 80, 120});
            } else {
                applyRotation((float) Math.toDegrees(Math.atan2(ax, ay)));
                showMsg("Listo");
                buzz(new long[]{0, 300});
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (sm != null) sm.unregisterListener(this);
        ctl.stop();
    }

    private void showMsg(String m) { msg = m; msgUntil = SystemClock.uptimeMillis() + 3000; }

    private void buzz(long[] pattern) {
        if (vib != null && vib.hasVibrator()) {
            vib.vibrate(VibrationEffect.createWaveform(pattern, -1));
        }
    }

    // ---------------------------------------------------------------- demo

    private Navigator.Display demoDisplay(long t) {
        Navigator.Display d = new Navigator.Display();
        float s = t / 1000f;
        if (s < 6) { d.kind = Navigator.K_STRAIGHT; d.dist = 12000 - (s / 6f) * 11000; }
        else if (s < 16) { d.kind = Navigator.K_LEFT; d.side = -1; d.maneuverId = 1; d.dist = 300 * (1 - (s - 6) / 10f); }
        else if (s < 17.5f) { d.kind = Navigator.K_OK; }
        else if (s < 25) {
            d.kind = Navigator.K_ARROWS; d.maneuverId = 2; d.dist = 400 * (1 - (s - 17.5f) / 7.5f);
            d.angles = new int[]{-75, 0, 75};
            d.on = new boolean[]{false, true, false};
        }
        else if (s < 27) { d.kind = Navigator.K_OK; }
        else if (s < 33) { d.kind = Navigator.K_RIGHT; d.side = 1; d.maneuverId = 3; d.dist = 200 * (1 - (s - 27) / 6f); }
        else if (s < 36) { d.kind = Navigator.K_OFF; }
        else { d.kind = Navigator.K_ARRIVE; }
        return d;
    }

    // --------------------------------------------------------------- dibujo

    private void cueFor(Navigator.Display d) {
        switch (d.kind) {
            case Navigator.K_OK: buzz(new long[]{0, 60}); break;
            case Navigator.K_OFF: buzz(new long[]{0, 200, 100, 200, 100, 200}); break;
            case Navigator.K_ARRIVE: buzz(new long[]{0, 600}); break;
            case Navigator.K_LEFT: case Navigator.K_RIGHT: case Navigator.K_ARROWS:
            case Navigator.K_UTURN: case Navigator.K_ROUND:
                if (d.side < 0) buzz(new long[]{0, 80, 80, 80});
                else if (d.side > 0) buzz(new long[]{0, 350});
                else buzz(new long[]{0, 150});
                break;
            default: break;
        }
    }

    private boolean isManeuverKind(int k) {
        return k == Navigator.K_LEFT || k == Navigator.K_RIGHT || k == Navigator.K_ARROWS
                || k == Navigator.K_UTURN || k == Navigator.K_ROUND;
    }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        int w = getWidth(), h = getHeight();
        Navigator.Display d = demo ? demoDisplay((now - t0) % LOOP_MS) : ctl.compute(now);

        if (d.kind != lastKind) {
            lastKind = d.kind;
            cueFor(d);
        }
        if (isManeuverKind(d.kind)) {
            if (d.maneuverId != lastManeuver) { lastManeuver = d.maneuverId; cued = false; }
            if (!cued && d.dist > 0 && d.dist <= 200) { cued = true; cueFor(d); }
        }

        int bg = Color.BLACK;
        if (d.kind == Navigator.K_OK) bg = Color.rgb(0, 200, 70);
        if (d.kind == Navigator.K_OFF) bg = ((now / 350) % 2 == 0) ? Color.rgb(210, 0, 0) : Color.rgb(90, 0, 0);
        c.drawColor(bg);

        if (menuOpen) {
            layoutMenu(w, h);
            drawMenu(c);
        } else if (calibrating) {
            c.drawColor(Color.BLACK);
            drawCalibration(c, w, h, now);
        } else {
            float S = Math.min(w, h);
            double th = Math.toRadians(rotation);
            float k = (float) (Math.abs(Math.cos(th)) + Math.abs(Math.sin(th)));
            float L = S / k * 0.96f;
            c.save();
            c.translate(w / 2f, h / 2f);
            c.rotate(rotation);
            drawScene(c, L, d);
            c.restore();
            if (now - t0 < 6000) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.GRAY);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(S * 0.07f);
                c.drawText("Manten pulsado = ajustes", w / 2f, h - S * 0.03f, p);
            }
            if (msg != null && now < msgUntil) drawBanner(c, w, h, msg);
        }
        postInvalidateOnAnimation();
    }

    private void drawBanner(Canvas c, int w, int h, String m) {
        float S = Math.min(w, h);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(230, 0, 0, 0));
        c.drawRect(0, h * 0.3f, w, h * 0.7f, p);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        String[] lines = m.split("\n");
        float y = h / 2f - (lines.length - 1) * S * 0.07f;
        for (String l : lines) {
            fitText(l, w * 0.94f, S * 0.11f);
            c.drawText(l, w / 2f, y + S * 0.04f, p);
            y += S * 0.14f;
        }
        p.setFakeBoldText(false);
    }

    private void drawCalibration(Canvas c, int w, int h, long now) {
        long el = now - calStart;
        float S = Math.min(w, h);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        p.setColor(Color.WHITE);
        p.setTextSize(S * 0.1f);
        c.drawText("Pon el brazo", w / 2f, h * 0.22f, p);
        c.drawText("como al manejar", w / 2f, h * 0.34f, p);
        if (el < CAL_WAIT_MS) {
            p.setColor(Color.YELLOW);
            p.setTextSize(S * 0.4f);
            c.drawText(String.valueOf((CAL_WAIT_MS - el + 999) / 1000), w / 2f, h * 0.75f, p);
        } else {
            p.setColor(GREEN);
            p.setTextSize(S * 0.16f);
            c.drawText("Midiendo...", w / 2f, h * 0.7f, p);
        }
        p.setFakeBoldText(false);
    }

    private void drawMenu(Canvas c) {
        for (int i = 0; i < 6; i++) {
            RectF r = btn[i];
            p.setStyle(Paint.Style.FILL);
            int col = Color.rgb(50, 50, 60);
            if (menuPage == 0 && i == 3) col = Color.rgb(0, 120, 60);
            if (menuPage == 1 && i == 2) col = Color.rgb(120, 30, 30);
            if (menuPage == 1 && (i == 0 || i == 1)) col = Color.rgb(0, 90, 150);
            p.setColor(col);
            c.drawRoundRect(r, r.height() * 0.2f, r.height() * 0.2f, p);
            p.setColor(Color.WHITE);
            p.setFakeBoldText(true);
            p.setTextAlign(Paint.Align.CENTER);
            fitText(btnLabel[i], r.width() * 0.88f, r.height() * 0.4f);
            c.drawText(btnLabel[i], r.centerX(), r.centerY() + p.getTextSize() * 0.35f, p);
        }
        p.setFakeBoldText(false);
    }

    private void fitText(String s, float maxW, float maxSize) {
        p.setTextSize(maxSize);
        float tw = p.measureText(s);
        if (tw > maxW && tw > 0) p.setTextSize(maxSize * maxW / tw);
    }

    private int colorForDist(double d) {
        if (d > 150) return Color.WHITE;
        if (d > 60) return Color.rgb(255, 210, 0);
        return GREEN;
    }

    private String fmt(double d) {
        if (d >= 10000) return Math.round(d / 1000.0) + " km";
        if (d >= 1000) return String.format("%.1f km", d / 1000.0);
        return Math.max(0, Math.round(d)) + " m";
    }

    private void drawScene(Canvas c, float L, Navigator.Display d) {
        float ay = -0.12f * L;
        switch (d.kind) {
            case Navigator.K_MSG: {
                p.setStyle(Paint.Style.FILL);
                p.setTextAlign(Paint.Align.CENTER);
                p.setFakeBoldText(true);
                p.setColor(d.msgColor);
                fitText(d.l1, 0.94f * L, 0.2f * L);
                c.drawText(d.l1, 0, d.l2.isEmpty() ? 0.07f * L : -0.18f * L, p);
                if (!d.l2.isEmpty()) {
                    p.setColor(Color.WHITE);
                    String[] ls = d.l2.split("\n");
                    for (int i = 0; i < ls.length && i < 3; i++) {
                        fitText(ls[i], 0.94f * L, 0.1f * L);
                        c.drawText(ls[i], 0, 0.02f * L + i * 0.14f * L, p);
                    }
                }
                p.setFakeBoldText(false);
                break;
            }
            case Navigator.K_STRAIGHT:
                drawStraight(c, 0, ay, 0.62f * L, 0, Color.WHITE);
                drawDist(c, L, d.dist, Color.WHITE);
                break;
            case Navigator.K_LEFT:
            case Navigator.K_RIGHT:
                drawTurn(c, 0, ay, 0.62f * L, d.kind == Navigator.K_RIGHT, colorForDist(d.dist));
                drawDist(c, L, d.dist, colorForDist(d.dist));
                break;
            case Navigator.K_ARROWS: {
                int n = d.angles.length;
                float spacing = 0.94f * L / Math.max(1, n);
                float size = n == 1 ? 0.62f * L : Math.min(0.5f * L, spacing * 1.1f);
                for (int i = 0; i < n; i++) {
                    float x = (i - (n - 1) / 2f) * spacing;
                    int col = n == 1 ? colorForDist(d.dist) : (d.on[i] ? GREEN : Color.rgb(95, 95, 95));
                    drawStraight(c, x, ay, size, d.angles[i], col);
                }
                drawDist(c, L, d.dist, colorForDist(d.dist));
                break;
            }
            case Navigator.K_UTURN:
                drawUturn(c, 0, ay, 0.62f * L, colorForDist(d.dist));
                drawDist(c, L, d.dist, colorForDist(d.dist));
                break;
            case Navigator.K_ROUND: {
                int col = colorForDist(d.dist);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.07f * L);
                p.setColor(col);
                c.drawCircle(0, ay, 0.27f * L, p);
                p.setStyle(Paint.Style.FILL);
                p.setTextAlign(Paint.Align.CENTER);
                p.setFakeBoldText(true);
                String ex = d.exit > 0 ? String.valueOf(d.exit) : "\u2191";
                p.setTextSize(0.36f * L);
                c.drawText(ex, 0, ay + 0.13f * L, p);
                p.setFakeBoldText(false);
                drawDist(c, L, d.dist, col);
                break;
            }
            case Navigator.K_OK:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(0.14f * L);
                p.setColor(Color.BLACK);
                path.reset();
                path.moveTo(-0.28f * L, 0.02f * L);
                path.lineTo(-0.08f * L, 0.22f * L);
                path.lineTo(0.3f * L, -0.2f * L);
                c.drawPath(path, p);
                break;
            case Navigator.K_OFF:
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.WHITE);
                p.setTextAlign(Paint.Align.CENTER);
                p.setFakeBoldText(true);
                p.setTextSize(0.7f * L);
                c.drawText("!", 0, 0.12f * L, p);
                fitText("FUERA DE RUTA", 0.92f * L, 0.14f * L);
                c.drawText("FUERA DE RUTA", 0, 0.4f * L, p);
                p.setFakeBoldText(false);
                break;
            case Navigator.K_ARRIVE:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.1f * L);
                p.setColor(GREEN);
                c.drawCircle(0, ay, 0.26f * L, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0, ay, 0.12f * L, p);
                if (d.dist > 1) {
                    drawDist(c, L, d.dist, colorForDist(d.dist));
                } else {
                    p.setTextAlign(Paint.Align.CENTER);
                    p.setFakeBoldText(true);
                    fitText("LLEGASTE", 0.92f * L, 0.2f * L);
                    c.drawText("LLEGASTE", 0, 0.42f * L, p);
                    p.setFakeBoldText(false);
                }
                break;
            default:
                break;
        }
    }

    private void drawDist(Canvas c, float L, double dist, int color) {
        String s = fmt(dist);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        fitText(s, 0.94f * L, 0.3f * L);
        c.drawText(s, 0, 0.45f * L, p);
        p.setFakeBoldText(false);
    }

    private void drawStraight(Canvas c, float cx, float cy, float size, float angle, int color) {
        c.save();
        c.translate(cx, cy);
        c.rotate(angle);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        path.reset();
        path.moveTo(0, -0.5f * size);
        path.lineTo(0.42f * size, 0f);
        path.lineTo(0.15f * size, 0f);
        path.lineTo(0.15f * size, 0.5f * size);
        path.lineTo(-0.15f * size, 0.5f * size);
        path.lineTo(-0.15f * size, 0f);
        path.lineTo(-0.42f * size, 0f);
        path.close();
        c.drawPath(path, p);
        c.restore();
    }

    private void drawTurn(Canvas c, float cx, float cy, float size, boolean right, int color) {
        c.save();
        c.translate(cx, cy);
        if (right) c.scale(-1f, 1f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(0.2f * size);
        p.setColor(color);
        path.reset();
        path.moveTo(0.15f * size, 0.5f * size);
        path.lineTo(0.15f * size, -0.1f * size);
        path.lineTo(-0.2f * size, -0.1f * size);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(-0.55f * size, -0.1f * size);
        path.lineTo(-0.15f * size, -0.45f * size);
        path.lineTo(-0.15f * size, 0.25f * size);
        path.close();
        c.drawPath(path, p);
        c.restore();
    }

    private void drawUturn(Canvas c, float cx, float cy, float size, int color) {
        c.save();
        c.translate(cx, cy);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(0.18f * size);
        p.setColor(color);
        path.reset();
        path.moveTo(0.22f * size, 0.5f * size);
        path.lineTo(0.22f * size, -0.2f * size);
        path.arcTo(new RectF(-0.22f * size, -0.64f * size, 0.22f * size, -0.2f * size), 0, -180);
        path.lineTo(-0.22f * size, 0.12f * size);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(-0.22f * size, 0.52f * size);
        path.lineTo(-0.5f * size, 0.1f * size);
        path.lineTo(0.06f * size, 0.1f * size);
        path.close();
        c.drawPath(path, p);
        c.restore();
    }
}
