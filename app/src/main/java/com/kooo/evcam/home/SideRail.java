package com.kooo.evcam.home;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.kooo.evcam.AppConfig;
import com.kooo.evcam.MainActivity;
import com.kooo.evcam.R;
import com.kooo.evcam.input.ShortcutAction;
import com.kooo.evcam.input.ShortcutPerformer;
import com.kooo.evcam.recording.RecordingCoordinator;

import java.util.ArrayList;
import java.util.List;

/**
 * 7xMod slim categorized control rail: clean tall pill container with large touch targets
 * (Home, Camera/Rec, Rear mirror, Dim, Stargate, Media/EQ) and Settings anchored at the bottom.
 */
public class SideRail extends LinearLayout {

    private static final long REFRESH_MS = 1_000L;
    private static final int TAG_WRAPPED = R.id.side_rail;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Runnable> refreshers = new ArrayList<>();
    private final AppConfig config;
    private final LinearLayout inner;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    private interface State {
        boolean get();
    }

    public SideRail(Context context) {
        super(context);
        config = new AppConfig(context);
        setId(R.id.side_rail);
        setOrientation(VERTICAL);
        int pad = dp(14);
        setPadding(pad, pad, 0, pad);

        inner = new LinearLayout(context);
        inner.setOrientation(VERTICAL);
        inner.setBackgroundResource(R.drawable.bg_mod_panel);
        int innerPad = dp(8);
        inner.setPadding(innerPad, innerPad, innerPad, innerPad);
        addView(inner, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        build();
    }

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                wrap(activity);
            }

            @Override
            public void onActivityCreated(@NonNull Activity a, @Nullable Bundle b) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity a) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity a) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity a, @Nullable Bundle b) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity a) {
            }
        });
    }

    public interface Bare {
    }

    private static void wrap(Activity activity) {
        if (activity instanceof Bare) {
            return;
        }
        if (!activity.getPackageName().equals(activity.getApplicationContext().getPackageName())
                || !activity.getClass().getName().startsWith("com.kooo.evcam.")) {
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null || content.getChildCount() != 1 || content.getTag(TAG_WRAPPED) != null) {
            return;
        }
        content.setTag(TAG_WRAPPED, Boolean.TRUE);
        View page = content.getChildAt(0);
        content.removeView(page);
        android.widget.FrameLayout row = new android.widget.FrameLayout(activity);
        row.setBackgroundColor(ContextCompat.getColor(activity, R.color.bg));
        SideRail rail = new SideRail(activity);
        int railWidth = rail.dp(106 + 14);
        boolean right = new AppConfig(activity).isMenuOnRight();
        if (right) {
            rail.setPadding(0, rail.dp(14), rail.dp(14), rail.dp(14));
        }
        android.widget.FrameLayout.LayoutParams pageLp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (right) {
            pageLp.rightMargin = railWidth;
        } else {
            pageLp.leftMargin = railWidth;
        }
        android.widget.FrameLayout.LayoutParams railLp = new android.widget.FrameLayout.LayoutParams(
                railWidth, ViewGroup.LayoutParams.MATCH_PARENT,
                right ? android.view.Gravity.END : android.view.Gravity.START);
        row.addView(page, pageLp);
        row.addView(rail, railLp);
        content.addView(row, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        handler.post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private void build() {
        // Core 7xMod slim navigation + in-car safety quick toggles
        add(R.drawable.ic_home, R.string.nav_home, this::goHome, this::onHome, false);
        add(R.drawable.ic_camera, R.string.mod_rail_camera,
                () -> open(MainActivity.PAGE_CAMERA), this::recording, true);
        add(R.drawable.ic_rearview, R.string.home_rail_rear,
                () -> perform(ShortcutAction.MIRROR), config::isRearViewEnabled, false);
        add(R.drawable.ic_dim, R.string.home_rail_dim,
                () -> perform(ShortcutAction.DIM), config::isDimOverlayEnabled, false);
        add(R.drawable.ic_stargate, R.string.home_rail_stargate,
                () -> open(MainActivity.PAGE_STARGATE),
                () -> com.kooo.evcam.light.StargateCurtain.isPlaying()
                        || com.kooo.evcam.light.StargateCurtain.isHolding(), false);
        add(R.drawable.ic_eq, R.string.mod_rail_media,
                () -> open(MainActivity.PAGE_EQ),
                () -> new com.kooo.evcam.audio.CabinEqStore(getContext()).enabled(), false);

        // Flexible spacer pushes Settings cleanly to the bottom (matching 7xMod mockup)
        View spacer = new View(getContext());
        inner.addView(spacer, new LayoutParams(1, 0, 1f));

        add(R.drawable.ic_settings, R.string.home_rail_settings,
                () -> open(MainActivity.PAGE_SETTINGS_PREFIX + "screen_recording"), null, false);
    }

    private void add(int icon, int label, Runnable onTap, @Nullable State on, boolean recordingColor) {
        View cell = LayoutInflater.from(getContext()).inflate(R.layout.item_home_rail, inner, false);
        ImageView image = cell.findViewById(R.id.rail_icon);
        TextView text = cell.findViewById(R.id.rail_label);
        image.setImageResource(icon);
        text.setText(label);
        int idleColor = ContextCompat.getColor(getContext(), R.color.text_secondary);
        image.setImageTintList(ColorStateList.valueOf(idleColor));
        text.setTextColor(idleColor);
        cell.setContentDescription(getContext().getString(label));
        cell.setOnClickListener(v -> {
            onTap.run();
            handler.postDelayed(this::refresh, 300);
        });
        inner.addView(cell);
        if (on == null) {
            return;
        }
        refreshers.add(() -> {
            boolean active = on.get();
            if (recordingColor) {
                cell.setBackgroundResource(active ? R.drawable.bg_home_rail_recording : R.drawable.bg_mod_rail_item);
            } else {
                cell.setActivated(active);
                cell.setBackground(com.kooo.evcam.ui.AppAccent.railBackground(getContext(), active));
            }
            int color = ContextCompat.getColor(getContext(),
                    active ? R.color.on_energy : R.color.text_secondary);
            image.setImageTintList(ColorStateList.valueOf(color));
            text.setTextColor(color);
        });
    }

    private void refresh() {
        for (Runnable refresher : refreshers) {
            refresher.run();
        }
    }

    private boolean onHome() {
        return getContext() instanceof MainActivity && ((MainActivity) getContext()).isHomeShown();
    }

    private boolean recording() {
        return RecordingCoordinator.get(getContext()).isRecordingOrResuming();
    }

    private void perform(ShortcutAction action) {
        ShortcutPerformer.perform(getContext(), action.key, ShortcutPerformer.FROM_RAIL, null);
    }

    private void goHome() {
        open(MainActivity.PAGE_HOME);
    }

    private void open(String page) {
        Context context = getContext();
        if (context instanceof MainActivity) {
            ((MainActivity) context).openPage(page);
            return;
        }
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_OPEN_PAGE, page);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        context.startActivity(intent);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
