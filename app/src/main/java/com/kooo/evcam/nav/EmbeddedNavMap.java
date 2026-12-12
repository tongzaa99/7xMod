package com.kooo.evcam.nav;

import android.content.Context;
import android.view.ViewGroup;

import com.kooo.evcam.AppLog;

/**
 * Lifecycle-safe live Google Maps / MapLibre host for embedding directly inside the 7xMod
 * split-screen Home cockpit. Supports dynamic width resizing (TextureView mode) and live
 * Navigator telemetry/route updates.
 */
public final class EmbeddedNavMap implements Navigator.Listener {

    private static final String TAG = "EmbeddedNavMap";

    private final Context context;
    private final ViewGroup container;
    private MapHost mapHost;
    private NavMapPainter painter;
    private boolean started;
    private boolean resumed;
    private boolean destroyed;

    public EmbeddedNavMap(Context context, ViewGroup container) {
        this.context = context;
        this.container = container;
        attach();
    }

    private void attach() {
        if (destroyed || !Navigator.hasKey()) {
            return;
        }
        try {
            mapHost = new MapHost(context, container, map -> {
                if (destroyed || mapHost == null) {
                    return;
                }
                if (painter != null) {
                    painter.release();
                }
                painter = new NavMapPainter(context, map, mapHost.view(), 0, 0);
                painter.following = true;
                map.setCompassEnabled(false);
                map.addOnGestureMove(() -> {
                    if (painter != null) {
                        painter.following = false;
                    }
                });
                painter.draw(Navigator.get().snapshot());
            });
            if (started) {
                mapHost.start();
            }
            if (resumed) {
                mapHost.resume();
            }
        } catch (RuntimeException e) {
            AppLog.w(TAG, "embedded map failed: " + e.getMessage());
        }
    }

    public boolean isAttached() {
        return mapHost != null;
    }

    public void reload() {
        if (destroyed) {
            return;
        }
        if (painter != null) {
            painter.release();
            painter = null;
        }
        if (mapHost != null) {
            mapHost.destroy();
            mapHost = null;
        }
        container.removeAllViews();
        attach();
    }

    public void recenter() {
        if (painter != null) {
            painter.following = true;
            painter.recenter(Navigator.get().snapshot());
        }
    }

    public void start() {
        started = true;
        Navigator.get().attach(context);
        Navigator.get().addListener(this);
        if (mapHost == null && Navigator.hasKey()) {
            attach();
        }
        if (mapHost != null) {
            mapHost.start();
        }
    }

    public void resume() {
        resumed = true;
        if (mapHost != null) {
            mapHost.resume();
        }
    }

    public void pause() {
        resumed = false;
        if (mapHost != null) {
            mapHost.pause();
        }
    }

    public void stop() {
        started = false;
        if (mapHost != null) {
            mapHost.stop();
        }
        Navigator.get().removeListener(this);
        Navigator.get().detach();
    }

    public void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        stop();
        if (painter != null) {
            painter.release();
            painter = null;
        }
        if (mapHost != null) {
            mapHost.destroy();
            mapHost = null;
        }
    }

    @Override
    public void onNavChanged(Navigator.Snapshot s) {
        if (painter != null) {
            painter.draw(s);
        }
    }
}
