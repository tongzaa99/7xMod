package com.kooo.evcam.nav;

import android.content.Context;

import com.kooo.evcam.AppConfig;
import com.kooo.evcam.AppLog;
import com.kooo.evcam.trip.DestinationLink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * GMS-free Google Maps integration for 7xMod:
 * 1) Map Tiles API v1 session -> MapLibre style JSON (renders official Google Roadmap + Live Traffic
 *    in light or dark mode without needing Google Play services or microG on the head unit).
 * 2) Routes API v2 -> turn-by-turn {@link NavRoute} with live traffic speed intervals.
 * 3) Places API (New) -> Thai/English place search biased around the car.
 */
public final class GoogleNavApi {

    private static final String TAG = "GoogleNavApi";
    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();

    private static String cachedKey = "";
    private static String lightSession;
    private static long lightExpiryMs;
    private static String darkSession;
    private static long darkExpiryMs;

    private GoogleNavApi() {
    }

    public static String apiKey(Context context) {
        return new AppConfig(context).getNavGoogleApiKey();
    }

    public static boolean hasKey(Context context) {
        return !apiKey(context).isEmpty();
    }

    /** Use Google for routing, search, and GMS-free tiles whenever enabled and a Google key exists (or TomTom key is empty). */
    public static boolean useGoogle(Context context) {
        AppConfig cfg = new AppConfig(context);
        String gKey = cfg.getNavGoogleApiKey();
        if (gKey.isEmpty()) {
            return false;
        }
        return cfg.isNavGoogleMapEnabled() || cfg.getNavTomTomApiKey().isEmpty();
    }

    // ================================================================= GMS-Free MapLibre Tiles

    /**
     * Builds a MapLibre Style v8 JSON string backed by Google Map Tiles API v1 (roadmap + live traffic),
     * falling back to Carto raster tiles if the Map Tiles API has not been enabled on the key yet.
     */
    public static String buildMapLibreStyleJson(Context context, boolean dark) {
        String key = apiKey(context);
        String lang = isThai(context) ? "th" : "en";
        String tileUrl = null;
        if (!key.isEmpty()) {
            String session = getOrCreateTileSession(key, lang, dark);
            if (session != null && !session.isEmpty()) {
                tileUrl = "https://tile.googleapis.com/v1/2dtiles/{z}/{x}/{y}?session="
                        + session + "&key=" + key;
            }
        }
        if (tileUrl == null) {
            tileUrl = dark
                    ? "https://basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png"
                    : "https://basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png";
        }
        try {
            JSONObject rasterSource = new JSONObject()
                    .put("type", "raster")
                    .put("tiles", new JSONArray().put(tileUrl))
                    .put("tileSize", 256);
            JSONObject sources = new JSONObject().put("google-tiles", rasterSource);
            JSONObject layer = new JSONObject()
                    .put("id", "google-tiles-layer")
                    .put("type", "raster")
                    .put("source", "google-tiles")
                    .put("minzoom", 0)
                    .put("maxzoom", 22);
            return new JSONObject()
                    .put("version", 8)
                    .put("sources", sources)
                    .put("layers", new JSONArray().put(layer))
                    .toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static synchronized String getOrCreateTileSession(String key, String lang, boolean dark) {
        long now = System.currentTimeMillis();
        if (!key.equals(cachedKey)) {
            cachedKey = key;
            lightSession = null;
            darkSession = null;
        }
        if (dark && darkSession != null && now < darkExpiryMs) {
            return darkSession;
        }
        if (!dark && lightSession != null && now < lightExpiryMs) {
            return lightSession;
        }
        try {
            JSONObject payload = new JSONObject()
                    .put("mapType", "roadmap")
                    .put("language", lang)
                    .put("region", "TH")
                    .put("layerTypes", new JSONArray().put("layerRoadmap").put("layerTraffic"));
            if (dark) {
                payload.put("styles", darkMapStyles());
            }
            Request req = new Request.Builder()
                    .url("https://tile.googleapis.com/v1/createSession?key=" + key)
                    .post(RequestBody.create(payload.toString(), JSON_MEDIA))
                    .build();
            try (Response r = CLIENT.newCall(req).execute()) {
                ResponseBody b = r.body();
                String txt = b == null ? "" : b.string();
                if (!r.isSuccessful()) {
                    AppLog.w(TAG, "Map Tiles session HTTP " + r.code());
                    return null;
                }
                JSONObject res = new JSONObject(txt);
                String session = res.optString("session", "");
                long expirySec = res.optLong("expiry", 0);
                long expMs = expirySec > 0 ? expirySec * 1000L - 60_000L : now + 3600_000L;
                if (dark) {
                    darkSession = session;
                    darkExpiryMs = expMs;
                } else {
                    lightSession = session;
                    lightExpiryMs = expMs;
                }
                return session;
            }
        } catch (Exception e) {
            AppLog.w(TAG, "Map Tiles session failed: " + e.getMessage());
            return null;
        }
    }

    private static JSONArray darkMapStyles() throws JSONException {
        return new JSONArray()
                .put(styleRule(null, "geometry", "#131822"))
                .put(styleRule(null, "labels.text.fill", "#9aa5b4"))
                .put(styleRule(null, "labels.text.stroke", "#131822"))
                .put(styleRule("road", "geometry", "#242e3d"))
                .put(styleRule("road.highway", "geometry", "#303e52"))
                .put(styleRule("water", "geometry", "#0b111a"));
    }

    private static JSONObject styleRule(String feature, String element, String color) throws JSONException {
        JSONObject o = new JSONObject();
        if (feature != null) {
            o.put("featureType", feature);
        }
        o.put("elementType", element);
        o.put("stylers", new JSONArray().put(new JSONObject().put("color", color)));
        return o;
    }

    // ================================================================= Routes API v2

    public static List<NavRoute> routes(Context context, double fromLat, double fromLng, Double heading,
                                        double toLat, double toLng, boolean alternatives) throws TomTomApi.Failure {
        String key = apiKey(context);
        if (key.isEmpty()) {
            throw new TomTomApi.Failure("no key");
        }
        String lang = isThai(context) ? "th" : "en-US";
        try {
            JSONObject originLoc = new JSONObject().put("latLng",
                    new JSONObject().put("latitude", fromLat).put("longitude", fromLng));
            if (heading != null) {
                originLoc.put("heading", ((int) Math.round(heading) % 360 + 360) % 360);
            }
            JSONObject destLoc = new JSONObject().put("latLng",
                    new JSONObject().put("latitude", toLat).put("longitude", toLng));

            JSONObject body = new JSONObject()
                    .put("origin", new JSONObject().put("location", originLoc))
                    .put("destination", new JSONObject().put("location", destLoc))
                    .put("travelMode", "DRIVE")
                    .put("routingPreference", "TRAFFIC_AWARE_OPTIMAL")
                    .put("computeAlternativeRoutes", alternatives)
                    .put("languageCode", lang)
                    .put("units", "METRIC")
                    .put("extraComputations", new JSONArray().put("TRAFFIC_ON_POLYLINE"));

            Request req = new Request.Builder()
                    .url("https://routes.googleapis.com/directions/v2:computeRoutes")
                    .addHeader("X-Goog-Api-Key", key)
                    .addHeader("X-Goog-FieldMask",
                            "routes.duration,routes.staticDuration,routes.distanceMeters,routes.description,"
                                    + "routes.routeLabels,routes.polyline.encodedPolyline,"
                                    + "routes.travelAdvisory.speedReadingIntervals,"
                                    + "routes.legs.steps.distanceMeters,routes.legs.steps.staticDuration,"
                                    + "routes.legs.steps.polyline.encodedPolyline,routes.legs.steps.navigationInstruction")
                    .post(RequestBody.create(body.toString(), JSON_MEDIA))
                    .build();

            try (Response r = CLIENT.newCall(req).execute()) {
                String text = r.body() == null ? "" : r.body().string();
                if (!r.isSuccessful()) {
                    throw new TomTomApi.Failure("HTTP " + r.code());
                }
                return parseRoutes(text);
            }
        } catch (IOException e) {
            throw new TomTomApi.Failure("offline");
        } catch (JSONException e) {
            throw new TomTomApi.Failure("unreadable route: " + e.getMessage());
        }
    }

    private static List<NavRoute> parseRoutes(String json) throws JSONException {
        List<NavRoute> out = new ArrayList<>();
        JSONArray arr = new JSONObject(json).optJSONArray("routes");
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject r = arr.getJSONObject(i);
            NavRoute parsed = parseOneRoute(r, i == 0);
            if (parsed != null) {
                out.add(parsed);
            }
        }
        return out;
    }

    private static NavRoute parseOneRoute(JSONObject r, boolean first) throws JSONException {
        boolean best = first;
        JSONArray labels = r.optJSONArray("routeLabels");
        if (labels != null) {
            for (int i = 0; i < labels.length(); i++) {
                if ("DEFAULT_ROUTE".equals(labels.optString(i))) {
                    best = true;
                }
            }
        }
        double durSec = parseDurationSeconds(r.optString("duration", "0s"));
        double staticSec = parseDurationSeconds(r.optString("staticDuration", "0s"));
        NavRoute.Builder b = new NavRoute.Builder()
                .label(r.optString("description", ""), best)
                .duration(durSec, staticSec > 0 ? staticSec : durSec);

        JSONArray legs = r.optJSONArray("legs");
        if (legs != null) {
            for (int l = 0; l < legs.length(); l++) {
                JSONArray steps = legs.getJSONObject(l).optJSONArray("steps");
                if (steps == null) {
                    continue;
                }
                for (int s = 0; s < steps.length(); s++) {
                    JSONObject step = steps.getJSONObject(s);
                    JSONObject poly = step.optJSONObject("polyline");
                    double[] pts = poly == null ? new double[0] : decodePolyline(poly.optString("encodedPolyline", ""));
                    if (pts.length < 4) {
                        continue;
                    }
                    JSONObject navInst = step.optJSONObject("navigationInstruction");
                    Maneuver m = navInst == null ? Maneuver.STRAIGHT : Maneuver.of(navInst.optString("maneuver", ""));
                    String inst = navInst == null ? "" : navInst.optString("instructions", "").replace("\n", " ");
                    double meters = step.optDouble("distanceMeters", 0);
                    double stepSec = parseDurationSeconds(step.optString("staticDuration", "0s"));
                    b.step(m, inst, meters, stepSec, pts);
                }
            }
        }

        // Traffic intervals along overall polyline
        JSONObject fullPoly = r.optJSONObject("polyline");
        JSONObject advisory = r.optJSONObject("travelAdvisory");
        if (fullPoly != null && advisory != null) {
            double[] allPts = decodePolyline(fullPoly.optString("encodedPolyline", ""));
            int count = allPts.length / 2;
            if (count > 1) {
                double[] along = new double[count];
                for (int i = 1; i < count; i++) {
                    along[i] = along[i - 1] + Geo.meters(allPts[2 * i - 2], allPts[2 * i - 1], allPts[2 * i], allPts[2 * i + 1]);
                }
                JSONArray intervals = advisory.optJSONArray("speedReadingIntervals");
                for (int k = 0; intervals != null && k < intervals.length(); k++) {
                    JSONObject iv = intervals.getJSONObject(k);
                    String speed = iv.optString("speed", "NORMAL");
                    byte level = "TRAFFIC_JAM".equals(speed) ? NavRoute.JAM
                            : "SLOW".equals(speed) ? NavRoute.SLOW : NavRoute.FREE;
                    int sIdx = Math.max(0, Math.min(count - 1, iv.optInt("startPolylinePointIndex", 0)));
                    int eIdx = Math.max(0, Math.min(count - 1, iv.optInt("endPolylinePointIndex", 0)));
                    if (level != NavRoute.FREE && eIdx > sIdx) {
                        b.traffic(along[sIdx], along[eIdx], level);
                    }
                }
            }
        }
        return b.build();
    }

    private static double parseDurationSeconds(String s) {
        if (s == null || !s.endsWith("s")) {
            return 0;
        }
        try {
            return Double.parseDouble(s.substring(0, s.length() - 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ================================================================= Places API (New) Search

    public static List<TomTomJson.Found> search(Context context, String query, Double lat, Double lng)
            throws TomTomApi.Failure {
        String key = apiKey(context);
        if (key.isEmpty()) {
            throw new TomTomApi.Failure("no key");
        }
        String lang = isThai(context) ? "th" : "en";
        try {
            JSONObject payload = new JSONObject()
                    .put("textQuery", query)
                    .put("languageCode", lang)
                    .put("regionCode", "TH")
                    .put("maxResultCount", 8);
            if (lat != null && lng != null) {
                JSONObject circle = new JSONObject()
                        .put("center", new JSONObject().put("latitude", lat).put("longitude", lng))
                        .put("radius", 50000.0);
                payload.put("locationBias", new JSONObject().put("circle", circle));
            }
            Request req = new Request.Builder()
                    .url("https://places.googleapis.com/v1/places:searchText")
                    .addHeader("X-Goog-Api-Key", key)
                    .addHeader("X-Goog-FieldMask", "places.displayName,places.formattedAddress,places.location")
                    .post(RequestBody.create(payload.toString(), JSON_MEDIA))
                    .build();
            try (Response r = CLIENT.newCall(req).execute()) {
                String text = r.body() == null ? "" : r.body().string();
                if (!r.isSuccessful()) {
                    throw new TomTomApi.Failure("HTTP " + r.code());
                }
                List<TomTomJson.Found> out = new ArrayList<>();
                JSONArray places = new JSONObject(text).optJSONArray("places");
                for (int i = 0; places != null && i < places.length(); i++) {
                    JSONObject p = places.getJSONObject(i);
                    JSONObject loc = p.optJSONObject("location");
                    if (loc == null) {
                        continue;
                    }
                    JSONObject dn = p.optJSONObject("displayName");
                    String name = dn == null ? "" : dn.optString("text", "");
                    String addr = p.optString("formattedAddress", "");
                    out.add(new TomTomJson.Found(
                            new DestinationLink.Place(loc.getDouble("latitude"), loc.getDouble("longitude"), name),
                            addr));
                }
                return out;
            }
        } catch (IOException e) {
            throw new TomTomApi.Failure("offline");
        } catch (JSONException e) {
            throw new TomTomApi.Failure("unreadable search: " + e.getMessage());
        }
    }

    // ================================================================= Polyline Codec

    public static double[] decodePolyline(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return new double[0];
        }
        List<Double> coords = new ArrayList<>();
        int index = 0, len = encoded.length();
        int lat = 0, lng = 0;
        while (index < len) {
            int b, shift = 0, result = 0;
            do {
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20 && index < len);
            int dlat = ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));
            lat += dlat;

            shift = 0;
            result = 0;
            do {
                if (index >= len) break;
                b = encoded.charAt(index++) - 63;
                result |= (b & 0x1f) << shift;
                shift += 5;
            } while (b >= 0x20 && index < len);
            int dlng = ((result & 1) != 0 ? ~(result >> 1) : (result >> 1));
            lng += dlng;

            coords.add(lat / 1E5);
            coords.add(lng / 1E5);
        }
        double[] out = new double[coords.size()];
        for (int i = 0; i < coords.size(); i++) {
            out[i] = coords.get(i);
        }
        return out;
    }

    /** Encodes a {@link NavRoute}'s coordinates (subsampled to <= 250 vertices) for Search Along Route. */
    public static String encodeRoutePolyline(NavRoute route) {
        int total = route.pointCount();
        if (total == 0) {
            return "";
        }
        int step = Math.max(1, total / 240);
        StringBuilder sb = new StringBuilder();
        long prevLat = 0, prevLng = 0;
        for (int i = 0; i < total; i += step) {
            long lat = Math.round(route.lat(i) * 1e5);
            long lng = Math.round(route.lng(i) * 1e5);
            encodeSigned(lat - prevLat, sb);
            encodeSigned(lng - prevLng, sb);
            prevLat = lat;
            prevLng = lng;
        }
        if ((total - 1) % step != 0) {
            long lat = Math.round(route.lat(total - 1) * 1e5);
            long lng = Math.round(route.lng(total - 1) * 1e5);
            encodeSigned(lat - prevLat, sb);
            encodeSigned(lng - prevLng, sb);
        }
        return sb.toString();
    }

    private static void encodeSigned(long v, StringBuilder sb) {
        long s = v < 0 ? ~(v << 1) : (v << 1);
        while (s >= 0x20) {
            sb.append((char) ((0x20 | (s & 0x1f)) + 63));
            s >>= 5;
        }
        sb.append((char) (s + 63));
    }

    static boolean isThai(Context context) {
        String lang = context.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return "th".equals(Locale.forLanguageTag(lang).getLanguage()) || "th".equals(lang);
    }
}
