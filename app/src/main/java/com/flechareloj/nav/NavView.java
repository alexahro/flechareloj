package com.flechareloj.nav;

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

/**
 * Fase 1: pantalla de navegacion en modo DEMO (sin GPS todavia).
 * Sirve para probar diseno, giro de pantalla y modo "mi postura" en el reloj.
 */
public class NavView extends View implements SensorEventListener {

    static final int ST_STRAIGHT = 0, ST_LEFT = 1, ST_RIGHT = 2, ST_FORK = 3,
            ST_OK = 4, ST_OFF = 5, ST_ARRIVE = 6;
    static final long LOOP_MS = 42000;
    static final long CAL_WAIT_MS = 5000, CAL_MEASURE_MS = 1000;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final SharedPreferences prefs;
    private final Vibrator vib;
    private final SensorManager sm;
    private final GestureDetector gd;
    private final long t0 = SystemClock.uptimeMillis();

    private float rotation;          // grados que se gira el dibujo
    private int state = ST_STRAIGHT, lastState = -1;
    private float dist = 0;
    private int forkCorrect = 1;     // 0 izq, 1 centro, 2 der

    private boolean menuOpen = false;
    private final RectF[] btn = new RectF[6];
    private final String[] btnLabel = new String[6];

    private boolean calibrating = false;
    private long calStart;
    private float sumX, sumY;
    private int sumN;
    private String msg = null;
    private long msgUntil = 0;

    public NavView(Context ctx) {
        super(ctx);
        prefs = ctx.getSharedPreferences("flecha", Context.MODE_PRIVATE);
        rotation = prefs.getFloat("rotation", 0f);
        vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        for (int i = 0; i < 6; i++) btn[i] = new RectF();
        gd = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public void onLongPress(MotionEvent e) {
                if (calibrating) return;
                menuOpen = !menuOpen;
                buzz(new long[]{0, 40});
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (menuOpen) menuTap(e.getX(), e.getY());
                return true;
            }
        });
        setKeepScreenOn(true);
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
        btnLabel[0] = "GIRAR 90\u00B0";
        btnLabel[1] = "- 15\u00B0";
        btnLabel[2] = "+ 15\u00B0";
        btnLabel[3] = "MI POSTURA";
        btnLabel[4] = "RESET " + Math.round(rotation) + "\u00B0";
        btnLabel[5] = "CERRAR";
    }

    private void menuTap(float x, float y) {
        for (int i = 0; i < 6; i++) {
            if (btn[i].contains(x, y)) {
                switch (i) {
                    case 0: aplicarRotacion(rotation + 90); break;
                    case 1: aplicarRotacion(rotation - 15); break;
                    case 2: aplicarRotacion(rotation + 15); break;
                    case 3: startCalibration(); break;
                    case 4: aplicarRotacion(0); break;
                    case 5: menuOpen = false; break;
                }
                buzz(new long[]{0, 25});
                return;
            }
        }
    }

    private void aplicarRotacion(float r) {
        rotation = ((r + 180f) % 360f + 360f) % 360f - 180f;
        prefs.edit().putFloat("rotation", rotation).apply();
    }

    // --------------------------------------------------------- calibracion

    private void startCalibration() {
        Sensor acc = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc == null) {
            showMsg("Sin sensor.\nUsa 90\u00B0 y 15\u00B0");
            menuOpen = false;
            return;
        }
        menuOpen = false;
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
                // (ax, ay) = "arriba del mundo" en ejes de pantalla.
                // Se gira el dibujo para que su "arriba" coincida.
                aplicarRotacion((float) Math.toDegrees(Math.atan2(ax, ay)));
                showMsg("Listo");
                buzz(new long[]{0, 300});
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (sm != null) sm.unregisterListener(this);
    }

    private void showMsg(String m) { msg = m; msgUntil = SystemClock.uptimeMillis() + 3000; }

    private void buzz(long[] pattern) {
        if (vib != null && vib.hasVibrator()) {
            vib.vibrate(VibrationEffect.createWaveform(pattern, -1));
        }
    }

    // ---------------------------------------------------------------- demo

    private void updateDemo(long t) {
        float s = t / 1000f;
        if (s < 6)          { state = ST_STRAIGHT; dist = 12000 - (s / 6f) * 11000; }
        else if (s < 16)    { state = ST_LEFT;     dist = 300 * (1 - (s - 6) / 10f); }
        else if (s < 17.5f) { state = ST_OK; }
        else if (s < 25)    { state = ST_FORK;     dist = 400 * (1 - (s - 17.5f) / 7.5f); }
        else if (s < 27)    { state = ST_OK; }
        else if (s < 33)    { state = ST_RIGHT;    dist = 200 * (1 - (s - 27) / 6f); }
        else if (s < 36)    { state = ST_OFF; }
        else                { state = ST_ARRIVE; }

        if (state != lastState) {
            lastState = state;
            switch (state) {
                case ST_LEFT:  buzz(new long[]{0, 80, 80, 80}); break;          // 2 cortas
                case ST_RIGHT: buzz(new long[]{0, 350}); break;                 // 1 larga
                case ST_FORK:  buzz(new long[]{0, 150}); break;
                case ST_OK:    buzz(new long[]{0, 60}); break;
                case ST_OFF:   buzz(new long[]{0, 200, 100, 200, 100, 200}); break;
                case ST_ARRIVE: buzz(new long[]{0, 600}); break;
                default: break;
            }
        }
    }

    // --------------------------------------------------------------- dibujo

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        int w = getWidth(), h = getHeight();
        updateDemo((now - t0) % LOOP_MS);

        int bg = Color.BLACK;
        if (state == ST_OK) bg = Color.rgb(0, 200, 70);
        if (state == ST_OFF) bg = ((now / 350) % 2 == 0) ? Color.rgb(210, 0, 0) : Color.rgb(90, 0, 0);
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
            drawScene(c, L);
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
        p.setColor(Color.argb(220, 0, 0, 0));
        c.drawRect(0, h * 0.3f, w, h * 0.7f, p);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        p.setTextSize(S * 0.11f);
        String[] lines = m.split("\n");
        float y = h / 2f - (lines.length - 1) * S * 0.07f;
        for (String l : lines) { c.drawText(l, w / 2f, y + S * 0.04f, p); y += S * 0.14f; }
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
            p.setColor(Color.rgb(0, 220, 90));
            p.setTextSize(S * 0.16f);
            c.drawText("Midiendo...", w / 2f, h * 0.7f, p);
        }
        p.setFakeBoldText(false);
    }

    private void drawMenu(Canvas c) {
        for (int i = 0; i < 6; i++) {
            RectF r = btn[i];
            p.setStyle(Paint.Style.FILL);
            p.setColor(i == 3 ? Color.rgb(0, 120, 60) : (i == 5 ? Color.rgb(120, 30, 30) : Color.rgb(50, 50, 60)));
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
        if (tw > maxW) p.setTextSize(maxSize * maxW / tw);
    }

    private int colorForDist(float d) {
        if (d > 150) return Color.WHITE;
        if (d > 60) return Color.rgb(255, 210, 0);
        return Color.rgb(0, 230, 90);
    }

    private String fmt(float d) {
        if (d >= 10000) return Math.round(d / 1000f) + " km";
        if (d >= 1000) return String.format("%.1f km", d / 1000f);
        return Math.max(0, Math.round(d)) + " m";
    }

    // Origen en el centro; el cuadrado util mide L x L.
    private void drawScene(Canvas c, float L) {
        switch (state) {
            case ST_STRAIGHT:
                drawStraight(c, 0, -0.12f * L, 0.62f * L, 0, Color.WHITE);
                drawDist(c, L, Color.WHITE);
                break;
            case ST_LEFT:
                drawTurn(c, 0, -0.12f * L, 0.62f * L, false, colorForDist(dist));
                drawDist(c, L, colorForDist(dist));
                break;
            case ST_RIGHT:
                drawTurn(c, 0, -0.12f * L, 0.62f * L, true, colorForDist(dist));
                drawDist(c, L, colorForDist(dist));
                break;
            case ST_FORK: {
                int[] ang = {-40, 0, 40};
                float[] xs = {-0.32f * L, 0, 0.32f * L};
                for (int i = 0; i < 3; i++) {
                    int col = (i == forkCorrect) ? Color.rgb(0, 230, 90) : Color.rgb(90, 90, 90);
                    drawStraight(c, xs[i], -0.12f * L, 0.42f * L, ang[i], col);
                }
                drawDist(c, L, colorForDist(dist));
                break;
            }
            case ST_OK:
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
            case ST_OFF:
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
            case ST_ARRIVE:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.1f * L);
                p.setColor(Color.rgb(0, 230, 90));
                c.drawCircle(0, -0.12f * L, 0.26f * L, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0, -0.12f * L, 0.12f * L, p);
                p.setTextAlign(Paint.Align.CENTER);
                p.setFakeBoldText(true);
                fitText("LLEGASTE", 0.92f * L, 0.2f * L);
                c.drawText("LLEGASTE", 0, 0.42f * L, p);
                p.setFakeBoldText(false);
                break;
        }
    }

    private void drawDist(Canvas c, float L, int color) {
        String s = fmt(dist);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        fitText(s, 0.94f * L, 0.3f * L);
        c.drawText(s, 0, 0.45f * L, p);
        p.setFakeBoldText(false);
    }

    /** Flecha recta apuntando arriba, girada angle grados. */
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

    /** Flecha de giro de 90 grados (izquierda o derecha). */
    private void drawTurn(Canvas c, float cx, float cy, float size, boolean right, int color) {
        c.save();
        c.translate(cx, cy);
        if (right) c.scale(-1f, 1f);
        // tallo: sube y dobla a la izquierda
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
        // punta
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(-0.55f * size, -0.1f * size);
        path.lineTo(-0.15f * size, -0.45f * size);
        path.lineTo(-0.15f * size, 0.25f * size);
        path.close();
        c.drawPath(path, p);
        c.restore();
    }
}
