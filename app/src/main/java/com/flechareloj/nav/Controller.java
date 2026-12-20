package com.flechareloj.nav;

import android.content.Context;
import android.os.SystemClock;

/** Une GPS del iPhone + destino + ruta + motor de navegacion. */
final class Controller {
    final Config cfg;
    final TraccarPoller poller;
    final Navigator nav = new Navigator();

    private volatile Route pending;
    private volatile String status = "";        // "" | texto de progreso | "!" + error
    private volatile boolean routing;
    private volatile boolean hasDest;
    private volatile double destLat, destLon;
    private volatile long lastRerouteMs;
    private TraccarPoller.Fix lastFed;

    Controller(Context ctx) {
        cfg = new Config(ctx);
        poller = new TraccarPoller(cfg);
        poller.start();
    }

    void stop() { poller.running = false; poller.interrupt(); }

    // ---------------------------------------------------------- entradas

    String pasteConfig(String text) {
        int n = cfg.paste(text);
        return n == 0 ? "No encontre datos\nen el portapapeles" : "Config guardada\n(" + n + " datos)";
    }

    void clearRoute() {
        hasDest = false;
        pending = null;
        nav.clear();
        status = "";
    }

    void changeProfile() {
        cfg.nextProfile();
        if (hasDest) requestRoute();
    }

    void setDestinationFromText(final String text) {
        if (!cfg.ok()) { status = "!Falta config"; return; }
        status = "Buscando destino";
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    TraccarPoller.Fix f = waitFix(15000);
                    double nl = f != null ? f.lat : 0, no = f != null ? f.lon : 0;
                    double[] p = LinkResolver.resolve(text, cfg, nl, no);
                    destLat = p[0];
                    destLon = p[1];
                    hasDest = true;
                    nav.clear();
                    requestRouteBlocking();
                } catch (Exception e) {
                    status = "!" + shortMsg(e);
                }
            }
        }).start();
    }

    // -------------------------------------------------------------- rutas

    private void requestRoute() {
        new Thread(new Runnable() {
            @Override public void run() { requestRouteBlocking(); }
        }).start();
    }

    private void requestRouteBlocking() {
        if (routing || !hasDest) return;
        routing = true;
        lastRerouteMs = SystemClock.uptimeMillis();
        try {
            status = "Calculando ruta";
            TraccarPoller.Fix f = waitFix(20000);
            if (f == null) throw new Exception("Sin GPS del iPhone");
            double course = f.speedMs > 3 ? f.course : -1;
            pending = Mapbox.directions(cfg, f.lat, f.lon, destLat, destLon, course);
            status = "";
        } catch (Exception e) {
            status = "!" + shortMsg(e);
        } finally {
            routing = false;
        }
    }

    private TraccarPoller.Fix waitFix(long maxMs) throws InterruptedException {
        long end = SystemClock.uptimeMillis() + maxMs;
        while (poller.fix == null && SystemClock.uptimeMillis() < end) Thread.sleep(300);
        return poller.fix;
    }

    private static String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        if (e instanceof java.io.IOException) m = "Sin internet";
        return m.length() > 60 ? m.substring(0, 60) : m;
    }

    // ------------------------------------------------------------ pantalla

    private static Navigator.Display msg(String l1, String l2, int color) {
        Navigator.Display d = new Navigator.Display();
        d.kind = Navigator.K_MSG;
        d.l1 = l1;
        d.l2 = l2;
        d.msgColor = color;
        return d;
    }

    /** Se llama en cada cuadro de pantalla. */
    Navigator.Display compute(long now) {
        final int WHITE = 0xFFFFFFFF, YEL = 0xFFFFD200, RED = 0xFFFF4040, GRN = 0xFF00E65A;
        if (!cfg.ok()) return msg("FALTA CONFIG", "Menu > MAS >\nPEGAR CONFIG", YEL);

        Route p = pending;
        if (p != null) {
            pending = null;
            nav.setRoute(p);
            lastFed = null;
        }
        TraccarPoller.Fix f = poller.fix;
        if (f == null) {
            String e = poller.err;
            return msg("SIN GPS", e.isEmpty() ? "del iPhone" : e, e.isEmpty() ? YEL : RED);
        }
        if (nav.hasRoute()) {
            if (f != lastFed) {
                lastFed = f;
                nav.onFix(f.lat, f.lon, f.speedMs, f.ageAtRecvMs, f.recvMs);
            }
            if (nav.isOff() && hasDest && !routing && now - lastRerouteMs > 8000) requestRoute();
            if (now - f.recvMs > 30000 && f.speedMs > 2 && !nav.isArrived()) {
                return msg("SIN GPS", "iPhone sin senal", RED);
            }
            Navigator.Display d = nav.display(now);
            if (d != null) return d;
        }
        String s = status;
        if (s.startsWith("!")) return msg("ERROR", s.substring(1), RED);
        if (!s.isEmpty()) return msg(s.toUpperCase(), "", GRN);
        if (hasDest) return msg("CALCULANDO", "", GRN);
        return msg("SIN DESTINO", "Toca un link de\nGoogle Maps", WHITE);
    }
}
