package com.kooo.evcam.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kooo.evcam.AppConfig;
import com.kooo.evcam.R;

/**
 * Runtime accent color palette for 7xMod: lets the driver switch the app's primary accent color
 * (Zeekr Orange, Electric Cyan, Sport Blue, Emerald, Neon Violet, Racing Red, Champagne Gold)
 * immediately without rebuilding the app.
 */
public final class AppAccent {

    public static final class Palette {
        public final String key;
        public final int nameRes;
        public final int primary;
        public final int textDark;
        public final int textLight;
        public final int quietDark;
        public final int quietLight;

        Palette(String key, int nameRes, int primary, int textDark, int textLight, int quietDark, int quietLight) {
            this.key = key;
            this.nameRes = nameRes;
            this.primary = primary;
            this.textDark = textDark;
            this.textLight = textLight;
            this.quietDark = quietDark;
            this.quietLight = quietLight;
        }
    }

    public static final Palette[] ALL = {
            new Palette("orange", R.string.accent_orange, 0xFFD27A56, 0xFFFFB599, 0xFFFFB599, 0xFF4A2E23, 0xFF4A2E23),
            new Palette("cyan", R.string.accent_cyan, 0xFF06B6D4, 0xFF6DD8CD, 0xFF6DD8CD, 0xFF102E3A, 0xFF102E3A),
            new Palette("blue", R.string.accent_blue, 0xFF3B82F6, 0xFF60A5FA, 0xFF60A5FA, 0xFF172544, 0xFF172544),
            new Palette("emerald", R.string.accent_emerald, 0xFF10B981, 0xFF34D399, 0xFF34D399, 0xFF103126, 0xFF103126),
            new Palette("violet", R.string.accent_violet, 0xFF8B5CF6, 0xFFA78BFA, 0xFFA78BFA, 0xFF281B45, 0xFF281B45),
            new Palette("crimson", R.string.accent_crimson, 0xFFEF4444, 0xFFF87171, 0xFFF87171, 0xFF3A171A, 0xFF3A171A),
            new Palette("gold", R.string.accent_gold, 0xFFEAB308, 0xFFFACC15, 0xFFFACC15, 0xFF362B12, 0xFF362B12)
    };

    private AppAccent() {
    }

    public static Palette current(Context context) {
        String key = new AppConfig(context).getAppAccent();
        for (Palette p : ALL) {
            if (p.key.equals(key)) {
                return p;
            }
        }
        return ALL[0];
    }

    public static int primary(Context context) {
        return current(context).primary;
    }

    /** High-contrast foreground color (text/icon) on top of {@link #primary(Context)}. */
    public static int onPrimary(Context context) {
        int c = primary(context);
        double lum = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
        return lum > 0.52 ? 0xFF140B06 : Color.WHITE;
    }

    public static int text(Context context) {
        Palette p = current(context);
        return isNight(context) ? p.textDark : p.textLight;
    }

    public static int quiet(Context context) {
        Palette p = current(context);
        return isNight(context) ? p.quietDark : p.quietLight;
    }

    public static String currentName(Context context) {
        return context.getString(current(context).nameRes);
    }

    public static Drawable cardBackground(Context context, boolean active) {
        int surface = ContextCompat.getColor(context, R.color.surface);
        int deep = ContextCompat.getColor(context, R.color.preview_frame_background);
        GradientDrawable d = active
                ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{quiet(context), surface})
                : new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{surface, deep});
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(context.getResources().getDimension(R.dimen.corner_radius));
        if (active) {
            d.setStroke(dp(context, 2), primary(context));
        } else {
            d.setStroke(dp(context, 1), ContextCompat.getColor(context, R.color.line));
        }
        return d;
    }

    public static Drawable pillBackground(Context context, boolean active) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(context, 14));
        d.setColor(active ? primary(context) : Color.TRANSPARENT);
        return d;
    }

    public static Drawable railBackground(Context context, boolean active) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(context, 18));
        d.setColor(active ? primary(context) : Color.TRANSPARENT);
        return d;
    }

    /** Shows a clean color-palette picker dialog and notifies {@code onChanged} right after selection. */
    public static void showPicker(Activity activity, @Nullable Runnable onChanged) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        Palette active = current(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 18);
        list.setPadding(pad, dp(activity, 8), pad, dp(activity, 8));

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(
                activity, R.style.Theme_Cam_MaterialAlertDialog)
                .setTitle(R.string.pref_app_accent_title)
                .setView(list)
                .setNegativeButton(R.string.action_close, null);

        androidx.appcompat.app.AlertDialog dialog = builder.create();
        for (Palette p : ALL) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
            boolean isCurrent = p.key.equals(active.key);

            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setCornerRadius(dp(activity, 14));
            rowBg.setColor(isCurrent ? (isNight(activity) ? p.quietDark : p.quietLight)
                    : ContextCompat.getColor(activity, R.color.sunken));
            if (isCurrent) {
                rowBg.setStroke(dp(activity, 2), p.primary);
            }
            row.setBackground(rowBg);

            android.view.View dot = new android.view.View(activity);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(p.primary);
            dot.setBackground(dotBg);
            int dotSz = dp(activity, 26);
            row.addView(dot, new LinearLayout.LayoutParams(dotSz, dotSz));

            TextView label = new TextView(activity);
            label.setText(p.nameRes);
            label.setTextAppearance(R.style.TextAppearance_Cam_Body);
            label.setTextColor(ContextCompat.getColor(activity, R.color.text_primary));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginStart(dp(activity, 14));
            row.addView(label, lp);

            row.setOnClickListener(v -> {
                new AppConfig(activity).setAppAccent(p.key);
                dialog.dismiss();
                if (onChanged != null) {
                    onChanged.run();
                }
            });

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(activity, 8);
            list.addView(row, rowLp);
        }

        dialog.setOnShowListener(d -> CamDialogs.paintNow(dialog));
        dialog.show();
    }

    private static boolean isNight(Context context) {
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
