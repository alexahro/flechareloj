package com.flechareloj.nav;

import java.net.URI;

/** Convierte un link compartido de Google Maps en coordenadas de destino. */
final class LinkResolver {
    private LinkResolver() {}

    /** Devuelve {lat, lon}. Lanza Exception con un mensaje corto si no puede. */
    static double[] resolve(String text, Config cfg, double nearLat, double nearLon) throws Exception {
        if (text == null) throw new Exception("Link vacio");
        double[] direct = LinkParser.coords(text.trim());
        if (direct != null && LinkParser.firstUrl(text) == null) return direct;

        String url = LinkParser.firstUrl(text);
        if (url == null) throw new Exception("No hay link en el texto");

        double[] c = LinkParser.coords(url);
        if (c != null) return c;

        String finalUrl = url;
        String body = "";
        if (url.startsWith("http")) {
            for (int hop = 0; hop < 8; hop++) {
                Http.Resp r = Http.get(finalUrl, null, 400000);
                if (r.code >= 300 && r.code < 400 && r.location != null) {
                    finalUrl = URI.create(finalUrl).resolve(r.location).toString();
                    c = LinkParser.coords(finalUrl);
                    if (c != null) return c;
                    continue;
                }
                body = r.body;
                break;
            }
        }
        c = LinkParser.coords(finalUrl);
        if (c != null) return c;
        c = LinkParser.coords(body);
        if (c != null) return c;

        String place = LinkParser.placeText(finalUrl);
        if (place == null) place = LinkParser.placeText(url);
        if (place != null && !place.isEmpty()) return Mapbox.geocode(cfg, place, nearLat, nearLon);
        throw new Exception("No pude leer el link");
    }
}
