package com.flechareloj.nav;

import java.util.List;

/** Ruta ya calculada: geometria continua + pasos (maniobras). */
final class Route {
    static final class Lane {
        boolean active;
        String[] dirs = new String[0];
        String activeDir;
    }

    static final class Banner {
        double distAlong;   // se muestra cuando falta esto o menos para terminar el paso
        Lane[] lanes;       // null si no hay carriles
    }

    static final class Step {
        String type = "", modifier = "";
        int exit;
        double dist;        // largo del paso
        double startAlong;  // metros desde el inicio de la ruta
        int startIdx;
        Banner[] banners = new Banner[0];
    }

    double[] lat, lon, cum;
    Step[] steps;
    double total;

    /** Une las geometrias de cada paso en una sola linea. geoms.get(i) = [n][2] {lat, lon}. */
    static Route build(List<Step> steps, List<double[][]> geoms) {
        java.util.ArrayList<double[]> pts = new java.util.ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            double[][] g = geoms.get(i);
            Step s = steps.get(i);
            if (pts.isEmpty()) {
                s.startIdx = 0;
                for (double[] q : g) pts.add(q);
            } else {
                s.startIdx = pts.size() - 1;
                for (int j = 1; j < g.length; j++) pts.add(g[j]);
            }
        }
        Route r = new Route();
        int n = pts.size();
        r.lat = new double[n];
        r.lon = new double[n];
        r.cum = new double[n];
        for (int k = 0; k < n; k++) {
            r.lat[k] = pts.get(k)[0];
            r.lon[k] = pts.get(k)[1];
            if (k > 0) r.cum[k] = r.cum[k - 1] + Geo.haversine(r.lat[k - 1], r.lon[k - 1], r.lat[k], r.lon[k]);
        }
        r.total = n > 0 ? r.cum[n - 1] : 0;
        r.steps = steps.toArray(new Step[0]);
        for (int i = 0; i < r.steps.length; i++) {
            Step s = r.steps[i];
            s.startAlong = r.cum[Math.min(s.startIdx, n - 1)];
        }
        for (int i = 0; i < r.steps.length; i++) {
            double end = (i + 1 < r.steps.length) ? r.steps[i + 1].startAlong : r.total;
            r.steps[i].dist = Math.max(0, end - r.steps[i].startAlong);
        }
        return r;
    }
}
