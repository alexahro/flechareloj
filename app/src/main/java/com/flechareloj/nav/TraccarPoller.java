package com.flechareloj.nav;

import org.json.JSONArray;
import org.json.JSONObject;

import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

/** Pregunta cada ~1.5 s al servidor Traccar donde esta el iPhone. */
final class TraccarPoller extends Thread {

    static final class Fix {
        long id;
        double lat, lon, speedMs, course;
        double ageAtRecvMs;   // antiguedad de la posicion cuando llego al reloj
        long recvMs;          // SystemClock.uptimeMillis() cuando llego
    }

    volatile Fix fix;
    volatile String err = "";
    volatile boolean running = true;
    private final Config cfg;

    TraccarPoller(Config c) {
        cfg = c;
        setDaemon(true);
    }

    @Override public void run() {
        long devId = -1;
        String lastCfg = "";
        while (running) {
            try {
                if (!cfg.ok()) { err = ""; Thread.sleep(1500); continue; }
                String sig = cfg.server + cfg.user + cfg.pass + cfg.device;
                if (!sig.equals(lastCfg)) { lastCfg = sig; devId = -1; fix = null; }
                String auth = cfg.user + ":" + cfg.pass;
                if (devId < 0) {
                    Http.Resp r = Http.get(cfg.server + "/api/devices?uniqueId=" + java.net.URLEncoder.encode(cfg.device, "UTF-8"), auth, 200000);
                    if (r.code == 401) { err = "Traccar: correo/clave mal"; Thread.sleep(3000); continue; }
                    if (r.code != 200) { err = "Traccar HTTP " + r.code; Thread.sleep(3000); continue; }
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() == 0) { err = "Falta crear dispositivo en Traccar"; Thread.sleep(3000); continue; }
                    devId = a.getJSONObject(0).getLong("id");
                }
                Http.Resp r = Http.get(cfg.server + "/api/positions?deviceId=" + devId, auth, 200000);
                if (r.code == 401) { err = "Traccar: correo/clave mal"; devId = -1; Thread.sleep(3000); continue; }
                if (r.code != 200) { err = "Traccar HTTP " + r.code; Thread.sleep(2500); continue; }
                JSONArray arr = new JSONArray(r.body);
                if (arr.length() == 0) {
                    err = "iPhone aun no envio posicion";
                } else {
                    err = "";
                    JSONObject o = arr.getJSONObject(arr.length() - 1);
                    long pid = o.optLong("id", 0);
                    Fix cur = fix;
                    if (cur == null || cur.id != pid) {
                        Fix f = new Fix();
                        f.id = pid;
                        f.lat = o.getDouble("latitude");
                        f.lon = o.getDouble("longitude");
                        f.speedMs = o.optDouble("speed", 0) * 0.514444;
                        f.course = o.optDouble("course", 0);
                        long fixMs = parseTime(o.optString("fixTime", ""));
                        double age = (r.dateMs > 0 && fixMs > 0) ? (r.dateMs - fixMs) : 1500;
                        f.ageAtRecvMs = Math.max(0, Math.min(15000, age));
                        f.recvMs = SystemClock.uptimeMillis();
                        fix = f;
                    }
                }
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                err = "Sin internet? " + e.getClass().getSimpleName();
                try { Thread.sleep(3000); } catch (InterruptedException ie) { return; }
            }
        }
    }

    /** "2026-12-19T10:00:00.000+00:00" -> ms (UTC). */
    static long parseTime(String s) {
        try {
            if (s.length() < 19) return 0;
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long ms = f.parse(s.substring(0, 19)).getTime();
            if (s.length() >= 23 && s.charAt(19) == '.') ms += Integer.parseInt(s.substring(20, 23));
            return ms;
        } catch (Exception e) {
            return 0;
        }
    }
}
