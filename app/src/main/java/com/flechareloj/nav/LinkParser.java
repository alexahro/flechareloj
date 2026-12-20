package com.flechareloj.nav;

import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Saca coordenadas o nombre de lugar de un link de Google Maps. Sin dependencias de Android. */
final class LinkParser {
    private LinkParser() {}

    private static final String N = "(-?\\d{1,3}\\.\\d+)";
    private static final Pattern P_PIN = Pattern.compile("!3d" + N + "!4d" + N);
    private static final Pattern P_QUERY = Pattern.compile("[?&](?:destination|daddr|q|query|ll)=" + N + "\\s*,\\s*" + N);
    private static final Pattern P_AT = Pattern.compile("@" + N + "," + N);
    private static final Pattern P_GEO = Pattern.compile("geo:" + N + "," + N);
    private static final Pattern P_PLAIN = Pattern.compile("^\\s*" + N + "\\s*,\\s*" + N + "\\s*$");
    private static final Pattern P_URL = Pattern.compile("(https?://[^\\s]+|geo:[^\\s]+)");

    static String firstUrl(String text) {
        if (text == null) return null;
        Matcher m = P_URL.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String dec(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    /** {lat, lon} o null. */
    static double[] coords(String raw) {
        if (raw == null) return null;
        String s = dec(raw);
        Matcher m = P_PLAIN.matcher(s);
        if (m.find()) return ll(m);
        m = P_PIN.matcher(s);
        if (m.find()) return ll(m);
        m = P_GEO.matcher(s);
        if (m.find()) {
            double[] c = ll(m);
            if (Math.abs(c[0]) > 0.0001 || Math.abs(c[1]) > 0.0001) return c;
        }
        m = P_QUERY.matcher(s);
        if (m.find()) return ll(m);
        m = P_AT.matcher(s);
        if (m.find()) return ll(m);
        return null;
    }

    private static double[] ll(Matcher m) {
        return new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))};
    }

    /** Nombre de lugar para buscar por texto, o null. */
    static String placeText(String raw) {
        if (raw == null) return null;
        Matcher m = Pattern.compile("/maps/place/([^/@?]+)").matcher(raw);
        if (m.find()) return dec(m.group(1).replace('+', ' ')).trim();
        m = Pattern.compile("[?&](?:q|query|destination|daddr)=([^&]+)").matcher(raw);
        if (m.find()) return dec(m.group(1).replace('+', ' ')).trim();
        return null;
    }
}
