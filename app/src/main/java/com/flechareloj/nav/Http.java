package com.flechareloj.nav;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class Http {
    private Http() {}

    static final class Resp {
        int code;
        String body = "";
        long dateMs;       // cabecera Date del servidor (reloj del servidor)
        String location;   // para redirecciones
    }

    /** GET sin seguir redirecciones. basicAuth = "usuario:clave" o null. */
    static Resp get(String url, String basicAuth, int maxBody) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(7000);
        c.setReadTimeout(9000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
        c.setRequestProperty("Accept-Language", "es");
        if (basicAuth != null) {
            String enc = android.util.Base64.encodeToString(basicAuth.getBytes("UTF-8"), android.util.Base64.NO_WRAP);
            c.setRequestProperty("Authorization", "Basic " + enc);
        }
        try {
            Resp r = new Resp();
            r.code = c.getResponseCode();
            r.dateMs = c.getHeaderFieldDate("Date", 0);
            r.location = c.getHeaderField("Location");
            InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && bo.size() < maxBody) bo.write(buf, 0, n);
                in.close();
                r.body = bo.toString("UTF-8");
            }
            return r;
        } finally {
            c.disconnect();
        }
    }
}
