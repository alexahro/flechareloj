package com.flechareloj.nav;

import android.content.Context;
import android.content.SharedPreferences;

/** Datos de conexion (se pegan desde el portapapeles, para no escribir en el reloj). */
final class Config {
    volatile String mapbox = "", server = "", user = "", pass = "", device = "";
    volatile String profile = "driving"; // driving | cycling | walking
    private final SharedPreferences p;

    Config(Context c) {
        p = c.getSharedPreferences("flecha_cfg", Context.MODE_PRIVATE);
        load();
    }

    void load() {
        mapbox = p.getString("mapbox", "");
        server = p.getString("server", "");
        user = p.getString("user", "");
        pass = p.getString("pass", "");
        device = p.getString("device", "");
        profile = p.getString("profile", "driving");
    }

    void save() {
        p.edit().putString("mapbox", mapbox).putString("server", server).putString("user", user)
                .putString("pass", pass).putString("device", device).putString("profile", profile).apply();
    }

    boolean ok() {
        return !mapbox.isEmpty() && !server.isEmpty() && !user.isEmpty() && !pass.isEmpty() && !device.isEmpty();
    }

    /** Lee lineas "clave=valor". Devuelve cuantos datos reconocio. */
    int paste(String text) {
        if (text == null) return 0;
        int n = 0;
        for (String raw : text.split("\\r?\\n")) {
            int eq = raw.indexOf('=');
            if (eq < 1) continue;
            String k = raw.substring(0, eq).trim().toLowerCase();
            String v = raw.substring(eq + 1).trim();
            if (v.isEmpty()) continue;
            switch (k) {
                case "mapbox": mapbox = v; n++; break;
                case "servidor":
                    while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
                    server = v; n++; break;
                case "correo": user = v; n++; break;
                case "clave": pass = v; n++; break;
                case "dispositivo": device = v; n++; break;
                default: break;
            }
        }
        if (n > 0) save();
        return n;
    }

    String profileLabel() {
        if (profile.equals("cycling")) return "BICI";
        if (profile.equals("walking")) return "A PIE";
        return "MOTO/AUTO";
    }

    void nextProfile() {
        profile = profile.equals("driving") ? "cycling" : (profile.equals("cycling") ? "walking" : "driving");
        save();
    }
}
