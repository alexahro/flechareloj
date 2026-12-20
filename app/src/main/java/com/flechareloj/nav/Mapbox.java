package com.flechareloj.nav;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Mapbox {
    private Mapbox() {}

    /** Calcula la ruta desde (lat,lon) hasta (dlat,dlon). course < 0 = desconocido. */
    static Route directions(Config cfg, double lat, double lon, double dlat, double dlon, double course) throws Exception {
        String base = String.format(Locale.US,
                "https://api.mapbox.com/directions/v5/mapbox/%s/%.6f,%.6f;%.6f,%.6f"
                        + "?steps=true&banner_instructions=true&roundabout_exits=true&geometries=polyline6"
                        + "&overview=false&language=es&access_token=%s",
                cfg.profile, lon, lat, dlon, dlat, URLEncoder.encode(cfg.mapbox, "UTF-8"));
        Http.Resp r = null;
        if (course >= 0) {
            r = Http.get(base + String.format(Locale.US, "&bearings=%d,90;", Math.round(course) % 360), null, 3000000);
            if (r.code != 200) r = null;   // si no le gusta el rumbo, reintenta sin el
        }
        if (r == null) r = Http.get(base, null, 3000000);
        if (r.code == 401) throw new Exception("Mapbox: token invalido");
        if (r.code == 422) throw new Exception("Mapbox: no hay ruta");
        if (r.code != 200) throw new Exception("Mapbox HTTP " + r.code);

        JSONObject root = new JSONObject(r.body);
        if (!"Ok".equals(root.optString("code"))) throw new Exception("Mapbox: " + root.optString("code"));
        JSONObject leg = root.getJSONArray("routes").getJSONObject(0).getJSONArray("legs").getJSONObject(0);
        JSONArray sj = leg.getJSONArray("steps");
        List<Route.Step> steps = new ArrayList<>();
        List<double[][]> geoms = new ArrayList<>();
        for (int i = 0; i < sj.length(); i++) {
            JSONObject o = sj.getJSONObject(i);
            JSONObject m = o.getJSONObject("maneuver");
            Route.Step s = new Route.Step();
            s.type = m.optString("type", "");
            s.modifier = m.optString("modifier", "");
            s.exit = m.optInt("exit", 0);
            JSONArray bj = o.optJSONArray("bannerInstructions");
            if (bj != null) {
                s.banners = new Route.Banner[bj.length()];
                for (int b = 0; b < bj.length(); b++) {
                    JSONObject bo = bj.getJSONObject(b);
                    Route.Banner bn = new Route.Banner();
                    bn.distAlong = bo.optDouble("distanceAlongGeometry", 0);
                    JSONObject sub = bo.optJSONObject("sub");
                    if (sub != null) {
                        JSONArray comps = sub.optJSONArray("components");
                        List<Route.Lane> lanes = new ArrayList<>();
                        if (comps != null) {
                            for (int q = 0; q < comps.length(); q++) {
                                JSONObject c = comps.getJSONObject(q);
                                if (!"lane".equals(c.optString("type"))) continue;
                                Route.Lane l = new Route.Lane();
                                l.active = c.optBoolean("active", false);
                                JSONArray da = c.optJSONArray("directions");
                                if (da != null) {
                                    l.dirs = new String[da.length()];
                                    for (int z = 0; z < da.length(); z++) l.dirs[z] = da.getString(z);
                                }
                                if (c.has("active_direction") && !c.isNull("active_direction")) {
                                    l.activeDir = c.getString("active_direction");
                                }
                                lanes.add(l);
                            }
                        }
                        if (!lanes.isEmpty()) bn.lanes = lanes.toArray(new Route.Lane[0]);
                    }
                    s.banners[b] = bn;
                }
            }
            steps.add(s);
            geoms.add(Geo.decode6(o.getString("geometry")));
        }
        if (steps.size() < 2) throw new Exception("Ruta muy corta");
        return Route.build(steps, geoms);
    }

    /** Busca un lugar por nombre cerca de (lat,lon). Devuelve {lat, lon}. */
    static double[] geocode(Config cfg, String text, double nearLat, double nearLon) throws Exception {
        String url = String.format(Locale.US,
                "https://api.mapbox.com/geocoding/v5/mapbox.places/%s.json?limit=1&proximity=%.5f,%.5f&access_token=%s",
                URLEncoder.encode(text, "UTF-8").replace("+", "%20"), nearLon, nearLat,
                URLEncoder.encode(cfg.mapbox, "UTF-8"));
        Http.Resp r = Http.get(url, null, 500000);
        if (r.code == 401) throw new Exception("Mapbox: token invalido");
        if (r.code != 200) throw new Exception("Busqueda HTTP " + r.code);
        JSONArray f = new JSONObject(r.body).optJSONArray("features");
        if (f == null || f.length() == 0) throw new Exception("No encontre el lugar");
        JSONArray c = f.getJSONObject(0).getJSONArray("center");
        return new double[]{c.getDouble(1), c.getDouble(0)};
    }
}
