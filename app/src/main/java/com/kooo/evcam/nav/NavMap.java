package com.kooo.evcam.nav;

import android.content.Context;

import com.kooo.evcam.BuildConfig;

import org.maplibre.android.MapLibre;
import org.maplibre.android.maps.MapLibreMapOptions;
import org.maplibre.android.module.http.HttpRequestUtil;

import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * The map engine, MapLibre, built into the app: draws Google Maps when the user supplies a Google
 * Maps API key, and falls back to free OpenStreetMap vector tiles (zero API key required) so every
 * head unit has a working map out of the box, with or without Play services.
 */
final class NavMap {

    private static final String FREE_STYLE_LIGHT = "https://tiles.openfreemap.org/styles/liberty";
    private static final String FREE_STYLE_DARK = "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json";
    /**
     * How much bigger than the map's own size it is drawn, everything together (roads, lanes,
     * buildings, labels, the route). A head unit is far wider in dp than a phone, so at 1 the same
     * map reads small and distant; this brings it to a phone map's proportions.
     */
    static final float SCALE = 1.6f;
    private static boolean started;
    private static Context appContext;

    private NavMap() {
    }

    /** Before the first map. */
    static void start(Context context) {
        appContext = context.getApplicationContext();
        if (started) {
            return;
        }
        started = true;
        MapLibre.getInstance(appContext);
        HttpRequestUtil.setOkHttpClient(new OkHttpClient.Builder().addInterceptor(NavMap::withKey).build());
        // its logs carry the URLs, and the URLs the key
        HttpRequestUtil.setLogEnabled(false);
        HttpRequestUtil.setPrintRequestUrlOnFailure(false);
    }

    /** Texture mode: the map clips to rounded windows and stays under the views over it. */
    static MapLibreMapOptions options(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        return MapLibreMapOptions.createFromAttributes(context).textureMode(true).pixelRatio(density * SCALE);
    }

    static String styleUrl(boolean dark) {
        return dark ? FREE_STYLE_DARK : FREE_STYLE_LIGHT;
    }

    /** Pass-through interceptor (no TomTom key needed; Google tiles use their own session key). */
    static Response withKey(Interceptor.Chain chain) throws IOException {
        return chain.proceed(chain.request());
    }
}
