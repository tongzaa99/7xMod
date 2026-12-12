package com.kooo.evcam.nav;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.kooo.evcam.AppConfig;
import com.kooo.evcam.R;
import com.kooo.evcam.trip.Trip;

/**
 * The navigation settings, wired to {@link AppConfig}: the same box in the full screen's dialog and
 * in the floating panel ({@link NavFloatSettings}). What only the full screen can do stays there.
 */
public final class NavSettings {

    /** Where the box is shown: what to redraw when a setting changes. */
    interface Host {
        void hudChanged();

        void schemeChanged(int scheme);

        void carColorChanged();

        default void mapProviderChanged() {
        }

        default void evFilterChanged() {
        }

        /** Null where they can't open: Place on the HUD, Set up iPhone and the HUD preview need the full screen. */
        default Runnable hudPlacer() {
            return null;
        }

        default Runnable phoneSetup() {
            return null;
        }
    }

    private NavSettings() {
    }

    static View build(Context context, Host host) {
        AppConfig config = new AppConfig(context);
        View box = LayoutInflater.from(context).inflate(R.layout.dialog_nav_settings, null);
        SwitchMaterial hud = box.findViewById(R.id.nav_hud_switch);
        hud.setChecked(config.isNavHudEnabled());
        hud.setOnCheckedChangeListener((b, on) -> {
            config.setNavHudEnabled(on);
            Navigator.get().relayoutHud();
            host.hudChanged();
        });
        SwitchMaterial hudMap = box.findViewById(R.id.nav_hud_map_switch);
        hudMap.setChecked(config.isNavHudMapEnabled());
        hudMap.setOnCheckedChangeListener((b, on) -> {
            config.setNavHudMapEnabled(on);
            Navigator.get().relayoutHud();
        });

        SwitchMaterial google = box.findViewById(R.id.nav_google_map_switch);
        TextView googleHint = box.findViewById(R.id.nav_google_map_hint);
        google.setChecked(config.isNavGoogleMapEnabled());
        googleHint.setText(googleHintText(context, config));
        google.setOnCheckedChangeListener((b, on) -> {
            config.setNavGoogleMapEnabled(on);
            if (on) {
                // turned back on: try Google's map again, even with the version it failed with
                config.setNavGoogleMapBrokenVersion(0);
            }
            googleHint.setText(googleHintText(context, config));
            host.mapProviderChanged();
        });

        View apiKeyBtn = box.findViewById(R.id.nav_api_key_button);
        if (context instanceof Activity) {
            apiKeyBtn.setOnClickListener(v -> showApiKeyDialog(context, config, () -> {
                googleHint.setText(googleHintText(context, config));
                host.mapProviderChanged();
            }));
        } else {
            apiKeyBtn.setVisibility(View.GONE);
        }

        MaterialButtonToggleGroup scheme = box.findViewById(R.id.nav_scheme_group);
        int[] schemeIds = {R.id.nav_scheme_auto, R.id.nav_scheme_light, R.id.nav_scheme_dark, R.id.nav_scheme_space};
        scheme.check(schemeIds[config.getNavMapScheme()]);
        scheme.addOnButtonCheckedListener((group, id, checked) -> {
            if (!checked) {
                return;
            }
            int chosen = id == R.id.nav_scheme_light ? AppConfig.NAV_MAP_LIGHT
                    : id == R.id.nav_scheme_dark ? AppConfig.NAV_MAP_DARK
                    : id == R.id.nav_scheme_space ? AppConfig.NAV_MAP_SPACE : AppConfig.NAV_MAP_AUTO;
            config.setNavMapScheme(chosen);
            host.schemeChanged(chosen);
        });
        buildSwatches(context, config, box.findViewById(R.id.nav_car_swatches), host);

        SwitchMaterial preview = box.findViewById(R.id.nav_hud_preview_switch);
        preview.setChecked(config.isNavHudPreviewEnabled());
        preview.setOnCheckedChangeListener((b, on) -> {
            config.setNavHudPreviewEnabled(on);
            host.hudChanged();
        });

        // Smart EV & Charging settings
        MaterialButtonToggleGroup packGroup = box.findViewById(R.id.nav_ev_pack_group);
        packGroup.check(config.getNavEvPackKwh() <= 80 ? R.id.nav_ev_pack_75 : R.id.nav_ev_pack_100);
        packGroup.addOnButtonCheckedListener((group, id, checked) -> {
            if (!checked) {
                return;
            }
            config.setNavEvPackKwh(id == R.id.nav_ev_pack_75 ? 75 : 100);
            host.evFilterChanged();
        });

        TextView kwTitle = box.findViewById(R.id.nav_ev_min_kw_title);
        LinearLayout kwChips = box.findViewById(R.id.nav_ev_kw_chips);
        buildKwChips(context, config, kwTitle, kwChips, host);

        TextView arrivalHint = box.findViewById(R.id.nav_ev_arrival_hint);
        arrivalHint.setText(context.getString(R.string.nav_ev_min_arrival_label, config.getNavEvMinArrivalPct()));

        SwitchMaterial share = box.findViewById(R.id.nav_share_switch);
        share.setChecked(config.isNavShareEnabled());
        share.setOnCheckedChangeListener((b, on) -> {
            config.setNavShareEnabled(on);
            // the receiver runs for Navigation too: start or stop it
            Trip.get().apply(context);
        });

        Runnable placer = host.hudPlacer();
        Runnable phone = host.phoneSetup();
        wire(box.findViewById(R.id.nav_hud_adjust), placer);
        wire(box.findViewById(R.id.nav_phone_setup), phone);
        if (placer == null) {
            preview.setVisibility(View.GONE);
        }
        return box;
    }

    private static int googleHintText(Context context, AppConfig config) {
        if (!config.isNavGoogleMapEnabled()) {
            return R.string.nav_google_map_off;
        }
        if (MapHost.wantGoogle(context)) {
            return R.string.nav_google_map_on;
        }
        if (GoogleNavApi.useGoogle(context)) {
            return R.string.nav_google_tiles_on;
        }
        return MapHost.googleBroken(context) ? R.string.nav_google_map_broken : R.string.nav_google_map_missing;
    }

    public static void showApiKeyDialog(Context context, AppConfig config, Runnable onSaved) {
        float d = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * d);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        TextView hint = new TextView(context);
        hint.setText(R.string.nav_api_key_hint);
        hint.setTextAppearance(R.style.TextAppearance_Cam_Caption);
        hint.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        box.addView(hint);

        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setText(config.getNavGoogleApiKey());
        input.setHint(R.string.nav_api_key_title);
        input.setTextAppearance(R.style.TextAppearance_Cam_Body);
        input.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        input.setHintTextColor(ContextCompat.getColor(context, R.color.text_hint));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(10 * d);
        box.addView(input, lp);

        new MaterialAlertDialogBuilder(context, R.style.Theme_Cam_MaterialAlertDialog)
                .setTitle(R.string.nav_api_key_title)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (dlg, which) -> {
                    String entered = input.getText().toString().trim();
                    config.setNavGoogleApiKey(entered);
                    if (!entered.isEmpty()) {
                        config.setNavGoogleMapEnabled(true);
                    }
                    Toast.makeText(context, R.string.nav_api_key_saved, Toast.LENGTH_SHORT).show();
                    if (onSaved != null) {
                        onSaved.run();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    public static void showCustomKwDialog(Context context, AppConfig config, Runnable onSaved) {
        float d = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * d);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        TextView hint = new TextView(context);
        hint.setText(R.string.nav_ev_kw_custom_hint);
        hint.setTextAppearance(R.style.TextAppearance_Cam_Caption);
        hint.setTextColor(ContextCompat.getColor(context, R.color.text_secondary));
        box.addView(hint);

        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        int cur = config.getNavEvMinKw();
        input.setText(cur > 0 ? String.valueOf(cur) : "180");
        input.setSelection(input.getText().length());
        input.setTextAppearance(R.style.TextAppearance_Cam_Title);
        input.setTextColor(ContextCompat.getColor(context, R.color.text_primary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(10 * d);
        box.addView(input, lp);

        new MaterialAlertDialogBuilder(context, R.style.Theme_Cam_MaterialAlertDialog)
                .setTitle(R.string.nav_ev_kw_custom_title)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (dlg, which) -> {
                    String raw = input.getText().toString().trim();
                    int val = 180;
                    try {
                        val = Integer.parseInt(raw);
                    } catch (NumberFormatException ignored) {
                    }
                    config.setNavEvMinKw(val);
                    if (onSaved != null) {
                        onSaved.run();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void buildKwChips(Context context, AppConfig config, TextView title,
                                     LinearLayout row, Host host) {
        int current = config.getNavEvMinKw();
        title.setText(context.getString(R.string.nav_ev_min_kw_label,
                EvChargerPlanner.formatMinKw(context, current)));
        float d = context.getResources().getDisplayMetrics().density;
        row.removeAllViews();

        boolean matchedPreset = false;
        for (int preset : EvChargerPlanner.KW_PRESETS) {
            boolean chosen = current == preset;
            if (chosen) {
                matchedPreset = true;
            }
            String label = EvChargerPlanner.formatMinKw(context, preset);
            row.addView(makeKwChip(context, label, chosen, d, () -> {
                config.setNavEvMinKw(preset);
                buildKwChips(context, config, title, row, host);
                host.evFilterChanged();
            }));
        }

        if (context instanceof Activity) {
            boolean customChosen = !matchedPreset && current > 0;
            String customLabel = customChosen
                    ? EvChargerPlanner.formatMinKw(context, current)
                    : context.getString(R.string.nav_ev_kw_custom);
            row.addView(makeKwChip(context, customLabel, customChosen, d, () ->
                    showCustomKwDialog(context, config, () -> {
                        buildKwChips(context, config, title, row, host);
                        host.evFilterChanged();
                    })));
        }
    }

    private static View makeKwChip(Context context, String label, boolean chosen, float d, Runnable onTap) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextAppearance(R.style.TextAppearance_Cam_Body);
        chip.setGravity(Gravity.CENTER);
        int padH = Math.round(16 * d);
        chip.setPadding(padH, 0, padH, 0);
        chip.setTextColor(ContextCompat.getColor(context, chosen ? R.color.energy_text : R.color.text_primary));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(24 * d);
        bg.setColor(ContextCompat.getColor(context, chosen ? R.color.energy_quiet : R.color.sunken));
        bg.setStroke(Math.round((chosen ? 2 : 1) * d),
                ContextCompat.getColor(context, chosen ? R.color.energy : R.color.line));
        chip.setBackground(bg);
        chip.setOnClickListener(v -> onTap.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Math.round(48 * d));
        lp.setMarginEnd(Math.round(8 * d));
        chip.setLayoutParams(lp);
        return chip;
    }

    private static void wire(View button, Runnable action) {
        if (action == null) {
            button.setVisibility(View.GONE);
        } else {
            button.setOnClickListener(v -> action.run());
        }
    }

    /** The car colour as four round swatches with their names; the chosen one has an orange ring. */
    private static void buildSwatches(Context context, AppConfig config, LinearLayout row, Host host) {
        int[] names = {R.string.nav_car_forest_green, R.string.nav_car_silver, R.string.nav_car_black,
                R.string.nav_car_white};
        float d = context.getResources().getDisplayMetrics().density;
        row.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            int index = i;
            CarIcon.Color color = CarIcon.Color.of(i);
            LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            int pad = Math.round(6 * d);
            cell.setPadding(pad, pad, pad, pad);
            View dot = new View(context);
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColors(new int[] {color.light, color.edge});
            fill.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            fill.setGradientRadius(28 * d);
            boolean chosen = config.getNavCarColor() == i;
            fill.setStroke(Math.round((chosen ? 4 : 1) * d), chosen ? ContextCompat.getColor(context, R.color.energy)
                    : ContextCompat.getColor(context, R.color.line));
            dot.setBackground(fill);
            int size = Math.round(48 * d);
            cell.addView(dot, new LinearLayout.LayoutParams(size, size));
            TextView name = new TextView(context);
            name.setText(names[i]);
            name.setTextAppearance(R.style.TextAppearance_Cam_Caption);
            name.setTextColor(ContextCompat.getColor(context, chosen ? R.color.text_primary : R.color.text_secondary));
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, Math.round(4 * d), 0, 0);
            cell.addView(name);
            TypedValue ripple = new TypedValue();
            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
            cell.setBackgroundResource(ripple.resourceId);
            cell.setContentDescription(context.getString(names[i]));
            cell.setOnClickListener(v -> {
                config.setNavCarColor(index);
                buildSwatches(context, config, row, host);
                host.carColorChanged();
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        }
    }
}
