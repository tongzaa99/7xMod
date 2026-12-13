package com.kooo.evcam.home;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.kooo.evcam.AppConfig;
import com.kooo.evcam.MainActivity;
import com.kooo.evcam.R;
import com.kooo.evcam.input.ShortcutAction;
import com.kooo.evcam.input.ShortcutPerformer;
import com.kooo.evcam.ui.AppAccent;

/**
 * Binds the shared Stitch RHD Bottom Cockpit Dock ({@code view_cockpit_dock.xml}) across
 * Camera, Stargate, and subpages so every screen keeps the exact same centered navigation dock
 * and compact 4-wheel TPMS indicator.
 */
public final class CockpitDock {

    private CockpitDock() {
    }

    public static void bind(View root, Activity activity, String activePage) {
        if (root == null || activity == null) {
            return;
        }
        View dock = root.findViewById(R.id.cockpit_bottom_dock);
        if (dock == null) {
            return;
        }

        Context ctx = activity;
        AppConfig cfg = new AppConfig(ctx);
        int accent = AppAccent.primary(ctx);
        int onAccent = ContextCompat.getColor(ctx, R.color.on_energy);
        int sunken = ContextCompat.getColor(ctx, R.color.sunken);
        int text = ContextCompat.getColor(ctx, R.color.text_primary);

        MaterialButton btnHome = dock.findViewById(R.id.dock_btn_home);
        MaterialButton btnQuick = dock.findViewById(R.id.dock_btn_quick);
        MaterialButton btnCamera = dock.findViewById(R.id.dock_btn_camera);
        MaterialButton btnRear = dock.findViewById(R.id.dock_btn_rear);
        MaterialButton btnDim = dock.findViewById(R.id.dock_btn_dim);
        MaterialButton btnStargate = dock.findViewById(R.id.dock_btn_stargate);
        MaterialButton btnSettings = dock.findViewById(R.id.dock_btn_settings);
        TextView tpms = dock.findViewById(R.id.dock_tpms_values);

        if (tpms != null) {
            tpms.setText("36 · 36 / 38 · 38");
        }

        style(btnHome, "home".equals(activePage), accent, onAccent, sunken, text);
        style(btnQuick, "quick".equals(activePage), accent, onAccent, sunken, text);
        style(btnCamera, "camera".equals(activePage), accent, onAccent, sunken, text);
        style(btnRear, cfg.isRearViewEnabled(), accent, onAccent, sunken, text);
        style(btnDim, cfg.isDimOverlayEnabled(), accent, onAccent, sunken, text);
        style(btnStargate, "stargate".equals(activePage), accent, onAccent, sunken, text);
        style(btnSettings, "settings".equals(activePage), accent, onAccent, sunken, text);

        if (btnHome != null) {
            btnHome.setOnClickListener(v -> open(activity, MainActivity.PAGE_HOME));
        }
        if (btnQuick != null) {
            btnQuick.setOnClickListener(v -> open(activity, MainActivity.PAGE_HOME));
        }
        if (btnCamera != null) {
            btnCamera.setOnClickListener(v -> open(activity, MainActivity.PAGE_CAMERA));
        }
        if (btnRear != null) {
            btnRear.setOnClickListener(v -> {
                ShortcutPerformer.perform(ctx, ShortcutAction.MIRROR.key, ShortcutPerformer.FROM_HOME, null);
                style(btnRear, cfg.isRearViewEnabled(), accent, onAccent, sunken, text);
            });
        }
        if (btnDim != null) {
            btnDim.setOnClickListener(v -> {
                ShortcutPerformer.perform(ctx, ShortcutAction.DIM.key, ShortcutPerformer.FROM_HOME, null);
                style(btnDim, cfg.isDimOverlayEnabled(), accent, onAccent, sunken, text);
            });
        }
        if (btnStargate != null) {
            btnStargate.setOnClickListener(v -> open(activity, MainActivity.PAGE_STARGATE));
        }
        if (btnSettings != null) {
            btnSettings.setOnClickListener(v -> open(activity, MainActivity.PAGE_SETTINGS_PREFIX + "screen_recording"));
        }
    }

    private static void open(Activity activity, String page) {
        if (activity instanceof MainActivity) {
            ((MainActivity) activity).openPage(page);
        }
    }

    private static void style(MaterialButton btn, boolean active,
                              int accent, int onAccent, int sunken, int text) {
        if (btn == null) {
            return;
        }
        btn.setBackgroundTintList(ColorStateList.valueOf(active ? accent : sunken));
        btn.setTextColor(active ? onAccent : text);
        btn.setIconTint(ColorStateList.valueOf(active ? onAccent : text));
    }
}
