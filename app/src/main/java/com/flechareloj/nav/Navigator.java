package com.flechareloj.nav;

/** Motor de navegacion: sin dependencias de Android (se puede probar en cualquier PC). */
final class Navigator {

    static final int K_MSG = 0, K_STRAIGHT = 1, K_LEFT = 2, K_RIGHT = 3, K_ARROWS = 4,
            K_UTURN = 5, K_ROUND = 6, K_OK = 7, K_OFF = 8, K_ARRIVE = 9;

    static final double FAR_M = 800;   // mas lejos que esto: flecha recta + distancia
    static final double OFF_M = 40;    // metros de la ruta para considerar "fuera"

    /** Lo que la pantalla debe dibujar. */
    static final class Display {
        int kind;
        double dist;
        int[] angles = new int[0];     // K_ARROWS: angulo de cada flecha
        boolean[] on = new boolean[0]; // K_ARROWS: cual es la correcta (verde)
        int exit;                      // K_ROUND
        int side;                      // -1 izq, 0, +1 der (para vibracion)
        int maneuverId = -1;
        String l1 = "", l2 = "";       // K_MSG
        int msgColor = 0xFFFFFFFF;
    }

    private Route route;
    private int segHint;
    private double progFix, lateral, speed, ageMs;
    private long recvMs;
    private int offCount;
    private boolean off, arrived, haveFix;
    private int curStep, maxStep;
    private long okUntil;

    boolean hasRoute() { return route != null; }
    boolean isOff() { return off; }
    boolean isArrived() { return arrived; }
    double progress() { return progFix; }
    double lateralM() { return lateral; }

    void setRoute(Route r) {
        route = r;
        segHint = 0;
        progFix = 0;
        lateral = 0;
        offCount = 0;
        off = false;
        arrived = false;
        haveFix = false;
        curStep = 0;
        maxStep = 0;
        okUntil = 0;
    }

    void clear() { route = null; }

    /** Llamar cada vez que llega una posicion NUEVA del telefono. */
    void onFix(double lat, double lon, double speedMs, double ageAtRecvMs, long recvTimeMs) {
        if (route == null || route.lat.length < 2) return;
        speed = speedMs;
        ageMs = ageAtRecvMs;
        recvMs = recvTimeMs;

        int n = route.lat.length;
        double mLat = 110574.0, mLon = 111320.0 * Math.cos(Math.toRadians(lat));
        int k0 = Math.min(segHint, n - 2);
        if (haveFix) {
            while (k0 > 0 && route.cum[k0] > progFix - 100) k0--;
        } else {
            k0 = 0;
        }
        double bestD = Double.MAX_VALUE, bestProg = progFix;
        int bestK = k0;
        for (int pass = 0; pass < 2; pass++) {
            int start = (pass == 0) ? k0 : 0;
            boolean full = (pass == 1);
            for (int k = start; k < n - 1; k++) {
                if (!full && haveFix && route.cum[k] > progFix + 800) break;
                double ax = (route.lon[k] - lon) * mLon, ay = (route.lat[k] - lat) * mLat;
                double bx = (route.lon[k + 1] - lon) * mLon, by = (route.lat[k + 1] - lat) * mLat;
                double dx = bx - ax, dy = by - ay;
                double len2 = dx * dx + dy * dy;
                double t = len2 < 1e-9 ? 0 : -(ax * dx + ay * dy) / len2;
                if (t < 0) t = 0;
                if (t > 1) t = 1;
                double px = ax + t * dx, py = ay + t * dy;
                double d = Math.hypot(px, py);
                if (d < bestD) {
                    bestD = d;
                    bestK = k;
                    bestProg = route.cum[k] + t * (route.cum[k + 1] - route.cum[k]);
                }
            }
            if (bestD <= 80 || !haveFix) break;
        }
        haveFix = true;
        segHint = bestK;
        progFix = bestProg;
        lateral = bestD;
        if (lateral > OFF_M) {
            offCount++;
            if (offCount >= 3) off = true;
        } else {
            offCount = 0;
            off = false;
        }
    }

    // ------------------------------------------------------------ display

    private static boolean isFiller(Route.Step s) {
        return s.type.equals("new name") || s.type.equals("continue")
                || s.type.equals("notification") || s.type.equals("depart");
    }

    private int nextReal(int i) {
        Route.Step[] st = route.steps;
        int j = i + 1;
        while (j < st.length - 1 && isFiller(st[j])) j++;
        return Math.min(j, st.length - 1);
    }

    private static int dirAngle(String d) {
        if (d == null) return 0;
        switch (d) {
            case "sharp left": return -120;
            case "left": return -75;
            case "slight left": return -35;
            case "slight right": return 35;
            case "right": return 75;
            case "sharp right": return 120;
            case "uturn": return 180;
            default: return 0;
        }
    }

    private static boolean turnLike(Route.Step s) {
        if (s.type.equals("roundabout") || s.type.equals("rotary")) return true;
        if (isFiller(s) || s.type.equals("arrive")) return false;
        return !(s.modifier.equals("straight") || s.modifier.isEmpty());
    }

    /** Dibujo que corresponde a una maniobra simple. */
    private static void fillManeuver(Display d, Route.Step s) {
        if (s.type.equals("roundabout") || s.type.equals("rotary")) {
            d.kind = K_ROUND;
            d.exit = s.exit;
            d.side = 0;
            return;
        }
        String m = s.modifier;
        if (m.equals("uturn")) { d.kind = K_UTURN; d.side = -1; return; }
        if (m.equals("left") || m.equals("sharp left")) { d.kind = K_LEFT; d.side = -1; return; }
        if (m.equals("right") || m.equals("sharp right")) { d.kind = K_RIGHT; d.side = 1; return; }
        d.kind = K_ARROWS;
        d.on = new boolean[]{true};
        if (m.equals("slight left")) { d.angles = new int[]{-40}; d.side = -1; }
        else if (m.equals("slight right")) { d.angles = new int[]{40}; d.side = 1; }
        else { d.angles = new int[]{0}; d.side = 0; }
    }

    private static boolean hasInactive(Route.Lane[] lanes) {
        boolean act = false, inact = false;
        for (Route.Lane l : lanes) { if (l.active) act = true; else inact = true; }
        return act && inact;
    }

    /** Devuelve null si no hay ruta. nowMs = SystemClock.uptimeMillis() (mismo reloj que recvMs). */
    Display display(long nowMs) {
        if (route == null || route.steps == null || route.steps.length < 2) return null;
        Display d = new Display();
        if (arrived) { d.kind = K_ARRIVE; return d; }
        if (off) { d.kind = K_OFF; return d; }

        double dt = Math.max(0, Math.min(6000, ageMs + (nowMs - recvMs)));
        double sp = Math.max(0, Math.min(speed, 45));
        double prog = Math.min(route.total, progFix + sp * dt / 1000.0);

        Route.Step[] st = route.steps;
        int i = curStep;
        while (i + 1 < st.length && prog >= st[i + 1].startAlong) i++;
        while (i > 0 && prog < st[i].startAlong) i--;
        if (i > curStep && i > maxStep) {
            maxStep = i;
            if (turnLike(st[i])) okUntil = nowMs + 1500;
        }
        curStep = i;
        if (nowMs < okUntil) { d.kind = K_OK; return d; }

        int j = nextReal(i);
        if (j <= i) { arrived = true; d.kind = K_ARRIVE; return d; }
        Route.Step nx = st[j];
        double dist = Math.max(0, nx.startAlong - prog);
        d.dist = dist;
        d.maneuverId = j;

        if (nx.type.equals("arrive")) {
            if (dist < 20) { arrived = true; d.kind = K_ARRIVE; d.dist = 0; return d; }
            d.kind = dist > FAR_M ? K_STRAIGHT : K_ARRIVE;
            return d;
        }
        if (dist > FAR_M) { d.kind = K_STRAIGHT; return d; }

        // carriles
        Route.Banner best = null;
        for (Route.Banner b : st[j - 1].banners) {
            if (b.distAlong >= dist && (best == null || b.distAlong < best.distAlong)) best = b;
        }
        if (best != null && best.lanes != null && hasInactive(best.lanes)) {
            Route.Lane[] ls = best.lanes;
            int first = 0;
            for (int q = 0; q < ls.length; q++) if (ls[q].active) { first = q; break; }
            int cnt = Math.min(5, ls.length);
            int start = Math.max(0, Math.min(first - 2, ls.length - cnt));
            d.kind = K_ARROWS;
            d.angles = new int[cnt];
            d.on = new boolean[cnt];
            for (int q = 0; q < cnt; q++) {
                Route.Lane l = ls[start + q];
                String dir = l.active && l.activeDir != null ? l.activeDir
                        : (l.dirs.length > 0 ? l.dirs[0] : "straight");
                d.angles[q] = dirAngle(dir);
                d.on[q] = l.active;
                if (l.active && d.side == 0 && Math.abs(d.angles[q]) > 20) d.side = d.angles[q] < 0 ? -1 : 1;
            }
            return d;
        }
        if (nx.type.equals("fork")) {
            boolean left = nx.modifier.contains("left");
            d.kind = K_ARROWS;
            d.angles = new int[]{-35, 35};
            d.on = new boolean[]{left, !left};
            d.side = left ? -1 : 1;
            return d;
        }
        fillManeuver(d, nx);
        return d;
    }
}
