package com.kooo.evcam.nav;

import android.content.Context;

import com.kooo.evcam.AppConfig;
import com.kooo.evcam.AppLog;
import com.kooo.evcam.R;
import com.kooo.evcam.trip.DestinationLink;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Smart EV Charging Stop Planner for 7xMod:
 * Queries Google Places API (New) {@code evChargeOptions} along the active route polyline,
 * filters stations by the driver's chosen minimum power in kW (e.g. 180+ kW for Zeekr 7X 800V),
 * and computes live arrival SoC %, estimated charging duration, and final destination SoC %.
 */
public final class EvChargerPlanner {

    private static final String TAG = "EvChargerPlanner";
    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");
    /** Preset kW choices offered in the UI; any custom integer (0..600) is also supported. */
    public static final int[] KW_PRESETS = {0, 60, 120, 180, 240, 300};

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();

    public static final class Station {
        public final DestinationLink.Place place;
        public final String address;
        public final int maxKw;
        public final int stalls;
        public final double kmAhead;
        public final boolean hasSocEstimate;
        public final int arriveSocPct;
        public final int chargeMinutes;
        public final int destSocAfterChargePct;
        public final boolean reachable;

        Station(DestinationLink.Place place, String address, int maxKw, int stalls, double kmAhead,
                boolean hasSocEstimate, int arriveSocPct, int chargeMinutes, int destSocAfterChargePct,
                boolean reachable) {
            this.place = place;
            this.address = address;
            this.maxKw = maxKw;
            this.stalls = stalls;
            this.kmAhead = kmAhead;
            this.hasSocEstimate = hasSocEstimate;
            this.arriveSocPct = arriveSocPct;
            this.chargeMinutes = chargeMinutes;
            this.destSocAfterChargePct = destSocAfterChargePct;
            this.reachable = reachable;
        }
    }

    public static final class PlanResult {
        public final List<Station> stations;
        public final boolean usedFallbackKw;
        public final String error;

        PlanResult(List<Station> stations, boolean usedFallbackKw, String error) {
            this.stations = stations;
            this.usedFallbackKw = usedFallbackKw;
            this.error = error;
        }
    }

    private EvChargerPlanner() {
    }

    public static String formatMinKw(Context context, int minKw) {
        if (minKw <= 0) {
            return context.getString(R.string.nav_ev_kw_all);
        }
        return context.getString(R.string.nav_ev_kw_unit, minKw);
    }

    /**
     * Searches EV charging stations along {@code route}, filtered by {@code minKw} (e.g. 180 kW+),
     * and calculates live SoC & charging duration from the Zeekr 7X's current battery % and range.
     * Blocking: call on a worker thread.
     */
    public static PlanResult findAlongRoute(Context context, NavRoute route, double movedMeters,
                                            Float batteryPct, Float rangeKm) {
        AppConfig cfg = new AppConfig(context);
        String key = cfg.getNavGoogleApiKey();
        if (key.isEmpty()) {
            return new PlanResult(Collections.emptyList(), false, "no_key");
        }
        if (route == null || route.pointCount() < 2) {
            return new PlanResult(Collections.emptyList(), false, "no_route");
        }

        int minKw = cfg.getNavEvMinKw();
        int packKwh = cfg.getNavEvPackKwh();
        int minArrivalPct = cfg.getNavEvMinArrivalPct();
        String encoded = GoogleNavApi.encodeRoutePolyline(route);
        String lang = GoogleNavApi.isThai(context) ? "th" : "en";

        try {
            JSONObject polyObj = new JSONObject().put("encodedPolyline", encoded);
            JSONObject alongObj = new JSONObject().put("polyline", polyObj);
            JSONObject payload = new JSONObject()
                    .put("textQuery", minKw >= 120 ? "DC fast EV charging station" : "EV charging station")
                    .put("includedType", "electric_vehicle_charging_station")
                    .put("languageCode", lang)
                    .put("regionCode", "TH")
                    .put("maxResultCount", 20)
                    .put("searchAlongRouteParameters", alongObj);

            Request req = new Request.Builder()
                    .url("https://places.googleapis.com/v1/places:searchText")
                    .addHeader("X-Goog-Api-Key", key)
                    .addHeader("X-Goog-FieldMask",
                            "places.displayName,places.formattedAddress,places.location,places.evChargeOptions")
                    .post(RequestBody.create(payload.toString(), JSON_MEDIA))
                    .build();

            try (Response r = CLIENT.newCall(req).execute()) {
                String txt = r.body() == null ? "" : r.body().string();
                if (!r.isSuccessful()) {
                    AppLog.w(TAG, "EV Places search HTTP " + r.code());
                    return new PlanResult(Collections.emptyList(), false, "HTTP " + r.code());
                }

                JSONArray places = new JSONObject(txt).optJSONArray("places");
                List<Station> all = new ArrayList<>();
                double totalRouteKm = route.meters / 1000.0;
                double movedKm = Math.max(0, movedMeters / 1000.0);
                boolean hasSoc = batteryPct != null && rangeKm != null && rangeKm > 5f && batteryPct > 1f;
                // km per 1% SoC based on the car's own live range figure
                double kmPerPct = hasSoc ? (rangeKm / batteryPct) : 4.8;

                for (int i = 0; places != null && i < places.length(); i++) {
                    JSONObject p = places.getJSONObject(i);
                    JSONObject loc = p.optJSONObject("location");
                    if (loc == null) {
                        continue;
                    }
                    double lat = loc.getDouble("latitude");
                    double lng = loc.getDouble("longitude");

                    // Project onto route to find how far ahead this charger is
                    double stationAlongKm = projectAlongKm(route, lat, lng);
                    double kmAhead = stationAlongKm - movedKm;
                    if (kmAhead < 1.0) {
                        continue; // behind the car
                    }

                    JSONObject dn = p.optJSONObject("displayName");
                    String name = dn == null ? "EV Charger" : dn.optString("text", "EV Charger");
                    String addr = p.optString("formattedAddress", "");

                    int[] ev = parseEvChargeOptions(p.optJSONObject("evChargeOptions"));
                    int maxKw = ev[0];
                    int stalls = ev[1];

                    int arriveSoc = 0;
                    int chargeMins = 0;
                    int destSoc = 0;
                    boolean reachable = true;

                    if (hasSoc) {
                        double pctUsedToCharger = kmAhead / kmPerPct;
                        arriveSoc = Math.round((float) (batteryPct - pctUsedToCharger));
                        reachable = arriveSoc >= 6;

                        double kmChargerToDest = Math.max(0, totalRouteKm - stationAlongKm);
                        double pctNeededAfter = (kmChargerToDest / kmPerPct) + Math.max(15, minArrivalPct);
                        int targetDepartSoc = (int) Math.min(85, Math.max(arriveSoc + 15, Math.ceil(pctNeededAfter)));
                        int addedPct = Math.max(0, targetDepartSoc - Math.max(0, arriveSoc));
                        double addedKwh = (addedPct / 100.0) * packKwh;
                        // Realistic average 800V DC curve (~78% of peak, capped at 320 kW average)
                        double avgKw = Math.max(22.0, Math.min(maxKw > 0 ? maxKw : 120, 340) * 0.78);
                        chargeMins = Math.max(5, (int) Math.round((addedKwh / avgKw) * 60.0));
                        destSoc = Math.max(0, (int) Math.round(targetDepartSoc - (kmChargerToDest / kmPerPct)));
                    }

                    all.add(new Station(new DestinationLink.Place(lat, lng, name), addr,
                            maxKw, stalls, kmAhead, hasSoc, arriveSoc, chargeMins, destSoc, reachable));
                }

                List<Station> filtered = new ArrayList<>();
                for (Station s : all) {
                    if (s.maxKw >= minKw) {
                        filtered.add(s);
                    }
                }

                boolean fallback = false;
                if (filtered.isEmpty() && !all.isEmpty() && minKw > 0) {
                    filtered.addAll(all);
                    fallback = true;
                }

                // Rank: reachable first, then closest to sweet-spot 15-35% arrival SoC (or highest kW)
                Collections.sort(filtered, (a, b) -> {
                    if (a.reachable != b.reachable) {
                        return a.reachable ? -1 : 1;
                    }
                    if (a.maxKw != b.maxKw && Math.abs(a.maxKw - b.maxKw) >= 60) {
                        return Integer.compare(b.maxKw, a.maxKw);
                    }
                    if (a.hasSocEstimate) {
                        int sweetA = Math.abs(a.arriveSocPct - 22);
                        int sweetB = Math.abs(b.arriveSocPct - 22);
                        return Integer.compare(sweetA, sweetB);
                    }
                    return Double.compare(a.kmAhead, b.kmAhead);
                });

                if (filtered.size() > 5) {
                    filtered = new ArrayList<>(filtered.subList(0, 5));
                }
                return new PlanResult(filtered, fallback, null);
            }
        } catch (Exception e) {
            AppLog.w(TAG, "EV charger search failed: " + e.getMessage());
            return new PlanResult(Collections.emptyList(), false, e.getMessage());
        }
    }

    private static int[] parseEvChargeOptions(JSONObject ev) {
        if (ev == null) {
            return new int[]{50, 2}; // conservative default when Google omits speed metadata
        }
        int totalStalls = Math.max(1, ev.optInt("connectorCount", 1));
        int bestCcs2Kw = 0;
        int bestAnyKw = 0;
        JSONArray aggs = ev.optJSONArray("connectorAggregation");
        for (int i = 0; aggs != null && i < aggs.length(); i++) {
            JSONObject a = aggs.optJSONObject(i);
            if (a == null) {
                continue;
            }
            int kw = (int) Math.round(a.optDouble("maxChargeRateKw", 0));
            String type = a.optString("type", "");
            if (kw > bestAnyKw) {
                bestAnyKw = kw;
            }
            if (type.contains("CCS_COMBO_2") && kw > bestCcs2Kw) {
                bestCcs2Kw = kw;
            }
        }
        int chosenKw = bestCcs2Kw > 0 ? bestCcs2Kw : (bestAnyKw > 0 ? bestAnyKw : 50);
        return new int[]{chosenKw, totalStalls};
    }

    private static double projectAlongKm(NavRoute route, double lat, double lng) {
        int n = route.pointCount();
        int step = Math.max(1, n / 200);
        double bestDist = Double.MAX_VALUE;
        int bestIdx = 0;
        for (int i = 0; i < n; i += step) {
            double d = Geo.meters(lat, lng, route.lat(i), route.lng(i));
            if (d < bestDist) {
                bestDist = d;
                bestIdx = i;
            }
        }
        return route.along[bestIdx] / 1000.0;
    }
}
