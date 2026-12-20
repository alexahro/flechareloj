package com.flechareloj.nav;

import java.util.ArrayList;

final class Geo {
    private Geo() {}

    static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Decodifica polyline de Mapbox (precision 6). Devuelve [n][2] = {lat, lon}. */
    static double[][] decode6(String s) {
        ArrayList<double[]> out = new ArrayList<>();
        int idx = 0, lat = 0, lng = 0;
        while (idx < s.length()) {
            int b, shift = 0, result = 0;
            do {
                b = s.charAt(idx++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20 && idx < s.length());
            lat += ((result & 1) != 0) ? ~(result >> 1) : (result >> 1);
            shift = 0;
            result = 0;
            do {
                b = s.charAt(idx++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20 && idx < s.length());
            lng += ((result & 1) != 0) ? ~(result >> 1) : (result >> 1);
            out.add(new double[]{lat / 1e6, lng / 1e6});
        }
        return out.toArray(new double[0][]);
    }
}
