package com.kooo.evcam.home;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.kooo.evcam.AppConfig;
import com.kooo.evcam.MainActivity;
import com.kooo.evcam.R;
import com.kooo.evcam.input.MegaphoneService;
import com.kooo.evcam.input.ShortcutAction;
import com.kooo.evcam.input.ShortcutPerformer;
import com.kooo.evcam.overlay.OverlayCoordinator;
import com.kooo.evcam.recording.RecordingCoordinator;
import com.kooo.evcam.storage.AutoLock;
import com.kooo.evcam.telemetry.Signal;
import com.kooo.evcam.telemetry.Telemetry;
import com.kooo.evcam.telemetry.VehicleState;
import com.kooo.evcam.zeekr.HudDisplay;
import com.kooo.evcam.zeekr.SideViewPopupService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 7xMod redesigned Home screen:
 * Top live telemetry status bar, left Clock/Speed + Drive Recorder widgets,
 * and right organized dashboard: 4 Quick Controls, 2 wide Navigation & Parking cards,
 * and 4 category tabs filtering a spacious 3-column card grid for effortless in-car tapping.
 */
public class HomeFragment extends Fragment {

    public static final String TAG = "home";
    private static final long REFRESH_MS = 1_000L;
    private static final long PREVIEW_MS = 500L;

    private static final int TAB_POPULAR = 0;
    private static final int TAB_CAMERA = 1;
    private static final int TAB_CAR = 2;
    private static final int TAB_MEDIA = 3;

    private static final int WIDGETS_MIN_DP = 260;
    private static final int WIDGETS_MAX_DP = 390;
    private static final float WIDGETS_SHARE = 0.31f;

    /** Default Quick Control keys when the user has not customized them yet. */
    private static final List<String> DEFAULT_QUICK = Arrays.asList("hud", "mood", "blindspot", "automation");
    /** All commands offered in the Customize Quick Controls picker. */
    private static final String[] QUICK_CATALOG_KEYS = {
            "hud", "mood", "blindspot", "automation",
            "rear", "dim", "capture", "photo",
            "megaphone", "outside", "announce",
            "dash", "macro", "stargate", "eq", "airplay"
    };
    private static final int[] QUICK_CATALOG_TITLES = {
            R.string.home_card_hud_notice, R.string.home_card_mood_light,
            R.string.home_card_blind, R.string.automation_title,
            R.string.home_card_rear, R.string.home_rail_dim,
            R.string.home_card_capture, R.string.home_card_photo,
            R.string.home_rail_megaphone, R.string.home_card_outside_speaker,
            R.string.announce_title, R.string.home_card_dash_panel,
            R.string.macro_pad_title, R.string.home_rail_stargate,
            R.string.home_rail_eq, R.string.airplay_title
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Runnable> refreshers = new ArrayList<>();
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    private final Map<String, View> cardById = new HashMap<>();
    private final List<String> cardIds = new ArrayList<>();
    private final List<Integer> cardTitles = new ArrayList<>();
    private final List<Integer> cardIcons = new ArrayList<>();
    private int firstBetaCard;
    private int activeTab = TAB_POPULAR;

    private LinearLayout quickRow;
    private LinearLayout wideRow;
    private LinearLayout grid;
    private TextView[] tabViews;
    private TextView statusGear;
    private TextView statusBatt;
    private TextView statusMood;
    private TextView statusRight;
    private TextView statusTheme;
    private TextView brandTagline;
    private TextView quickEditBtn;
    private TextView speedPill;

    private AppConfig config;
    private TextView recState;
    private ImageView preview;
    private View previewWait;
    private Bitmap shownFrame;
    private com.google.android.material.button.MaterialButton recToggle;

    // RHD Split Cockpit (Map + Embedded Media + Bottom Dock)
    private LinearLayout splitContainer;
    private View mapPane;
    private View splitDivider;
    private View mediaPane;
    private View quickBody;
    private com.kooo.evcam.nav.EmbeddedNavMap embeddedMap;
    private TextView mapHudTitle;
    private TextView mapHudSub;
    private com.google.android.material.button.MaterialButton mapChargersChip;
    private com.google.android.material.button.MaterialButton mapExpandBtn;
    private boolean mapExpanded;
    private WebView mediaWebView;
    private FrameLayout mediaFullHolder;
    private View mediaFullView;
    private WebChromeClient.CustomViewCallback mediaFullCallback;
    private TextView mediaYoutubeBtn;
    private TextView mediaSpotifyBtn;
    private TextView mediaYtMusicBtn;
    private TextView mediaWebBtn;
    private TextView mediaPassengerBtn;
    private TextView split50Btn;
    private TextView split60Btn;
    private TextView split70Btn;
    private com.google.android.material.button.MaterialButton dockHomeBtn;
    private com.google.android.material.button.MaterialButton dockQuickBtn;
    private com.google.android.material.button.MaterialButton dockRearBtn;
    private com.google.android.material.button.MaterialButton dockDimBtn;
    private TextView tpmsValues;
    private boolean cockpitQuickMode;

    private final Runnable previewTick = new Runnable() {
        @Override
        public void run() {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).grabHomePreview(HomeFragment.this::showFrame);
            }
            handler.postDelayed(this, PREVIEW_MS);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        config = new AppConfig(requireContext());
        Telemetry.get().keepCore(requireContext().getApplicationContext());

        statusGear = view.findViewById(R.id.home_status_gear);
        statusBatt = view.findViewById(R.id.home_status_batt);
        statusMood = view.findViewById(R.id.home_status_mood);
        statusRight = view.findViewById(R.id.home_status_right);
        statusTheme = view.findViewById(R.id.home_status_theme);
        brandTagline = view.findViewById(R.id.home_brand_tagline);
        quickEditBtn = view.findViewById(R.id.home_quick_edit);
        speedPill = view.findViewById(R.id.home_speed_pill);
        statusTheme.setOnClickListener(v -> com.kooo.evcam.ui.AppAccent.showPicker(requireActivity(), () -> {
            updateTabs();
            refresh();
        }));
        view.findViewById(R.id.home_status_settings).setOnClickListener(
                v -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_recording"));

        recState = view.findViewById(R.id.home_rec_state);
        recToggle = view.findViewById(R.id.home_rec_toggle);
        recToggle.setOnClickListener(v -> {
            perform(ShortcutAction.RECORD);
            handler.postDelayed(this::refresh, 300);
        });
        view.findViewById(R.id.home_rec_open).setOnClickListener(v -> page(MainActivity.PAGE_CAMERA));
        preview = view.findViewById(R.id.home_rec_preview);
        previewWait = view.findViewById(R.id.home_rec_preview_wait);
        View previewFrame = view.findViewById(R.id.home_rec_preview_frame);
        previewFrame.setClipToOutline(true);
        previewFrame.setOnClickListener(v -> page(MainActivity.PAGE_CAMERA));
        View recCard = view.findViewById(R.id.home_rec_card);
        recCard.setOnClickListener(v -> page(MainActivity.PAGE_CAMERA));
        recCard.setOnLongClickListener(v -> {
            page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_recording");
            return true;
        });

        LinearLayout body = view.findViewById(R.id.home_body);
        if (config.isMenuOnRight()) {
            mirror(body);
        }

        quickRow = view.findViewById(R.id.home_quick_row);
        view.findViewById(R.id.home_quick_edit).setOnClickListener(v -> openQuickEditor());
        wideRow = view.findViewById(R.id.home_wide_row);
        grid = view.findViewById(R.id.home_grid);

        tabViews = new TextView[]{
                view.findViewById(R.id.tab_popular),
                view.findViewById(R.id.tab_camera),
                view.findViewById(R.id.tab_car),
                view.findViewById(R.id.tab_media)
        };
        for (int i = 0; i < tabViews.length; i++) {
            final int tabIdx = i;
            tabViews[i].setOnClickListener(v -> {
                activeTab = tabIdx;
                updateTabs();
                layoutCategoryGrid();
            });
        }

        View widgets = view.findViewById(R.id.home_widgets);
        body.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> sizeWidgets(widgets, r - l));

        buildDashboard();
        updateTabs();
        setupSplitCockpit(view);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (embeddedMap != null) {
            embeddedMap.start();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (embeddedMap != null) {
            embeddedMap.resume();
        }
        if (mediaWebView != null) {
            mediaWebView.onResume();
        }
        handler.post(tick);
        handler.post(previewTick);
    }

    @Override
    public void onPause() {
        super.onPause();
        if (embeddedMap != null) {
            embeddedMap.pause();
        }
        if (mediaWebView != null) {
            mediaWebView.onPause();
        }
        handler.removeCallbacks(tick);
        handler.removeCallbacks(previewTick);
    }

    @Override
    public void onStop() {
        super.onStop();
        if (embeddedMap != null) {
            embeddedMap.stop();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (embeddedMap != null) {
            embeddedMap.destroy();
            embeddedMap = null;
        }
        if (mediaWebView != null) {
            mediaWebView.destroy();
            mediaWebView = null;
        }
        if (preview != null) {
            preview.setImageDrawable(null);
        }
        if (shownFrame != null) {
            shownFrame.recycle();
            shownFrame = null;
        }
    }

    private void showFrame(Bitmap frame) {
        if (preview == null || !isAdded()) {
            frame.recycle();
            return;
        }
        preview.setImageBitmap(frame);
        previewWait.setVisibility(View.GONE);
        if (shownFrame != null) {
            shownFrame.recycle();
        }
        shownFrame = frame;
    }

    private void mirror(LinearLayout row) {
        List<View> columns = new ArrayList<>();
        for (int i = row.getChildCount() - 1; i >= 0; i--) {
            columns.add(row.getChildAt(i));
        }
        row.removeAllViews();
        int gap = dp(14);
        for (int i = 0; i < columns.size(); i++) {
            View column = columns.get(i);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) column.getLayoutParams();
            lp.setMarginStart(i == 0 ? 0 : gap);
            lp.setMarginEnd(0);
            row.addView(column, lp);
        }
    }

    // ---------------- Dashboard Construction ----------------

    private void buildDashboard() {
        refreshers.clear();
        cardById.clear();
        cardIds.clear();
        cardTitles.clear();
        cardIcons.clear();
        quickRow.removeAllViews();
        wideRow.removeAllViews();

        // 1. Customizable Quick Controls Section
        List<String> quickKeys = loadQuickKeys();
        int gap = dp(10);
        if (quickKeys.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(R.string.mod_quick_empty);
            empty.setTextAppearance(R.style.TextAppearance_Cam_Caption);
            empty.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_secondary));
            empty.setBackgroundResource(R.drawable.bg_mod_panel);
            empty.setGravity(android.view.Gravity.CENTER);
            int pad = dp(18);
            empty.setPadding(pad, pad, pad, pad);
            empty.setOnClickListener(v -> openQuickEditor());
            quickRow.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            int perRow = Math.min(4, Math.max(1, quickKeys.size()));
            int rowHeight = dp(146);
            for (int i = 0; i < quickKeys.size(); i += perRow) {
                LinearLayout row = new LinearLayout(requireContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < perRow; c++) {
                    int idx = i + c;
                    View cell = idx < quickKeys.size()
                            ? createQuickCard(quickKeys.get(idx))
                            : new View(requireContext());
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (c > 0) {
                        lp.setMarginStart(gap);
                    }
                    row.addView(cell, lp);
                }
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, rowHeight);
                if (i > 0) {
                    rowLp.topMargin = gap;
                }
                quickRow.addView(row, rowLp);
            }
        }

        // 2. Wide Highlight Row (Navigation + Where I Parked)
        int navSubRes = config.isNavGoogleMapEnabled()
                ? R.string.home_card_nav_sub_google : R.string.home_card_nav_sub;
        View navCard = makeCard(R.drawable.ic_navigation, R.string.nav_title, navSubRes,
                () -> startActivity(new Intent(requireContext(), com.kooo.evcam.nav.NavigationActivity.class)), null)
                .state(this::navLabel, () -> com.kooo.evcam.nav.TripLine.now(requireContext()) != null).view;

        View parkedCard = makeCard(R.drawable.ic_parking, R.string.home_card_parking,
                R.string.home_card_parking_sub, () -> perform(ShortcutAction.WHERE_PARKED),
                () -> com.kooo.evcam.parking.ParkingScanDialog.show(requireContext()))
                .pill(() -> getString(R.string.home_parking_auto, getString(
                                config.isParkingAutoEnabled() ? R.string.home_state_on : R.string.home_state_off)),
                        () -> config.isParkingAutoEnabled(), this::toggleParkingAuto).view;

        LinearLayout.LayoutParams wideLp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        LinearLayout.LayoutParams wideLp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        wideLp2.setMarginStart(gap);
        wideRow.addView(navCard, wideLp1);
        wideRow.addView(parkedCard, wideLp2);

        // 3. Register All Categorized Cards
        registerCard("capture", makeCard(R.drawable.ic_flash, R.string.home_card_capture,
                R.string.home_card_capture_sub, () -> perform(ShortcutAction.INSTANT_CAPTURE), this::openCaptures)
                .pill(() -> getString(R.string.home_capture_flash, getString(
                                AutoLock.flashEnabled(requireContext()) ? R.string.home_state_on : R.string.home_state_off)),
                        () -> AutoLock.flashEnabled(requireContext()), this::toggleFlash));

        registerCard("saved", makeCard(R.drawable.ic_play, R.string.rail_captures_list,
                R.string.home_card_saved_sub, this::openCaptures, null));

        registerCard("rear", makeCard(R.drawable.ic_rearview, R.string.home_card_rear,
                R.string.home_card_rear_sub, () -> perform(ShortcutAction.MIRROR),
                () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_rearview"))
                .onOff(() -> config.isRearViewEnabled()));

        registerCard("stargate", makeCard(R.drawable.ic_stargate, R.string.home_rail_stargate,
                R.string.mod_card_stargate_sub, () -> page(MainActivity.PAGE_STARGATE), null)
                .onOff(() -> com.kooo.evcam.light.StargateCurtain.isPlaying()
                        || com.kooo.evcam.light.StargateCurtain.isHolding()));

        registerCard("megaphone", makeCard(R.drawable.ic_megaphone, R.string.home_rail_megaphone,
                R.string.home_card_megaphone_sub, () -> perform(ShortcutAction.TOGGLE_SPEAK),
                () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_megaphone"))
                .onOff(MegaphoneService::isOpen));

        registerCard("remote", makeCard(R.drawable.ic_remote, R.string.home_card_remote,
                R.string.home_card_remote_sub, () -> page(MainActivity.PAGE_REMOTE), null));

        registerCard("photo", makeCard(R.drawable.ic_photo, R.string.home_card_photo,
                R.string.home_card_photo_sub, this::takePhotoHere,
                () -> startActivity(new Intent(requireContext(),
                        com.kooo.evcam.playback.PhotoPlaybackActivity.class))));

        registerCard("videos", makeCard(R.drawable.ic_video, R.string.home_card_videos,
                R.string.home_card_videos_sub, () -> startActivity(new Intent(requireContext(),
                        com.kooo.evcam.zeekr.TimelinePlayerActivity.class)), null));

        registerCard("drive", makeCard(R.drawable.ic_drive, R.string.home_card_drive,
                R.string.home_card_drive_sub, () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_drive"), null));

        registerCard("dash", makeCard(R.drawable.ic_dash_panel, R.string.home_card_dash_panel,
                R.string.home_card_dash_panel_sub,
                () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_floating"), null)
                .pill(() -> getString(config.isDashPanelEnabled() ? R.string.home_state_on : R.string.home_state_off),
                        () -> config.isDashPanelEnabled(), this::toggleDashPanel));

        registerCard("macro", makeCard(R.drawable.ic_macro_pad, R.string.macro_pad_title,
                R.string.home_card_macro_pad_sub,
                () -> startActivity(new Intent(requireContext(), com.kooo.evcam.input.MacroPadActivity.class)), null)
                .pill(() -> getString(config.isMacroPadEnabled() ? R.string.home_state_on : R.string.home_state_off),
                        () -> config.isMacroPadEnabled(), this::toggleMacroPad));

        registerCard("sticker", makeCard(R.drawable.ic_sticker, R.string.home_card_sticker,
                R.string.home_card_sticker_sub, () -> startActivity(new Intent(requireContext(),
                        com.kooo.evcam.input.StickerActivity.class)), null));

        registerCard("shortcuts", makeCard(R.drawable.ic_shortcut, R.string.home_card_shortcuts,
                R.string.home_card_shortcuts_sub, () -> startActivity(new Intent(requireContext(),
                        com.kooo.evcam.input.ShortcutListActivity.class)), null));

        registerCard("eq", makeCard(R.drawable.ic_eq, R.string.home_rail_eq,
                R.string.mod_card_eq_sub, () -> page(MainActivity.PAGE_EQ), null)
                .onOff(() -> new com.kooo.evcam.audio.CabinEqStore(requireContext()).enabled()));

        registerCard("airplay", makeCard(R.drawable.ic_airplay, R.string.airplay_title,
                R.string.mod_card_airplay_sub, () -> page(MainActivity.PAGE_AIRPLAY), null)
                .onOff(com.kooo.evcam.airplay.AirPlayService::isRunning));

        registerCard("outside", makeCard(R.drawable.ic_speaker, R.string.home_card_outside_speaker,
                R.string.home_card_outside_speaker_sub, () -> perform(ShortcutAction.OUTSIDE_SPEAKER),
                () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_megaphone"))
                .onOff(com.kooo.evcam.audio.OutsideSpeaker::isOn));

        registerCard("announce", makeCard(R.drawable.ic_announce, R.string.announce_title,
                R.string.home_card_announce_sub, () -> com.kooo.evcam.announce.AnnouncePicker.toggle(requireContext()),
                () -> startActivity(new Intent(requireContext(),
                        com.kooo.evcam.announce.AnnouncementsActivity.class))));

        firstBetaCard = cardIds.size();

        registerCard("obd", makeCard(R.drawable.ic_obd, R.string.obd_title, R.string.home_card_obd_sub,
                () -> startActivity(new Intent(requireContext(), com.kooo.evcam.obd.ObdActivity.class)), null));

        registerCard("browser", makeCard(R.drawable.ic_browser, R.string.browser_title, R.string.home_card_browser_sub,
                () -> com.kooo.evcam.browser.BrowserActivity.open(requireContext()),
                () -> com.kooo.evcam.browser.BrowserFloat.toggle(requireContext())));

        registerCard("customize", makeCard(R.drawable.ic_edit, R.string.home_edit_title,
                R.string.home_card_customize_sub, this::openCustomize, null));

        layoutCategoryGrid();
        refresh();
    }

    private List<String> loadQuickKeys() {
        String raw = config.getHomeQuickControls();
        if (raw == null) {
            return new ArrayList<>(DEFAULT_QUICK);
        }
        List<String> out = new ArrayList<>();
        if (!raw.trim().isEmpty()) {
            for (String part : raw.split(",")) {
                String k = part.trim();
                if (!k.isEmpty() && !out.contains(k)) {
                    out.add(k);
                }
            }
        }
        return out;
    }

    private View createQuickCard(String key) {
        switch (key) {
            case "hud":
                return makeCard(R.drawable.ic_hud, R.string.home_card_hud_notice,
                        R.string.home_card_hud_notice_sub, this::toggleHudNotices,
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_hud"))
                        .onOff(() -> config.isHudNotificationsEnabled()).view;
            case "mood":
                return makeCard(R.drawable.ic_light, R.string.home_card_mood_light,
                        R.string.home_card_mood_light_sub,
                        () -> startActivity(new Intent(requireContext(), com.kooo.evcam.light.MoodLightActivity.class)),
                        null)
                        .pill(() -> getString(config.isMoodLightOn() ? R.string.home_state_on : R.string.home_state_off),
                                () -> config.isMoodLightOn(),
                                () -> com.kooo.evcam.light.GearLight.toggle(requireContext())).view;
            case "blindspot":
                return makeCard(R.drawable.ic_blindspot, R.string.home_card_blind,
                        R.string.home_card_blind_sub, this::cycleBlindSpot,
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_side_mirror"))
                        .state(this::blindSpotText, () -> config.isSidePopupEnabled()).view;
            case "automation":
                return makeCard(R.drawable.ic_automation, R.string.automation_title,
                        R.string.home_card_automation_sub,
                        () -> startActivity(new Intent(requireContext(), com.kooo.evcam.automation.AutomationActivity.class)),
                        null)
                        .pill(() -> getString(config.isAutomationOn() ? R.string.home_state_on : R.string.home_state_off),
                                () -> config.isAutomationOn(), this::toggleAutomation).view;
            case "rear":
                return makeCard(R.drawable.ic_rearview, R.string.home_card_rear,
                        R.string.home_card_rear_sub, () -> perform(ShortcutAction.MIRROR),
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_rearview"))
                        .onOff(() -> config.isRearViewEnabled()).view;
            case "dim":
                return makeCard(R.drawable.ic_dim, R.string.home_rail_dim,
                        R.string.mod_card_dim_sub, () -> perform(ShortcutAction.DIM),
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_dim"))
                        .onOff(() -> config.isDimOverlayEnabled()).view;
            case "capture":
                return makeCard(R.drawable.ic_flash, R.string.home_card_capture,
                        R.string.home_card_capture_sub, () -> perform(ShortcutAction.INSTANT_CAPTURE),
                        this::openCaptures)
                        .pill(() -> getString(R.string.home_capture_flash, getString(
                                        AutoLock.flashEnabled(requireContext()) ? R.string.home_state_on : R.string.home_state_off)),
                                () -> AutoLock.flashEnabled(requireContext()), this::toggleFlash).view;
            case "photo":
                return makeCard(R.drawable.ic_photo, R.string.home_card_photo,
                        R.string.home_card_photo_sub, this::takePhotoHere,
                        () -> startActivity(new Intent(requireContext(),
                                com.kooo.evcam.playback.PhotoPlaybackActivity.class))).view;
            case "megaphone":
                return makeCard(R.drawable.ic_megaphone, R.string.home_rail_megaphone,
                        R.string.home_card_megaphone_sub, () -> perform(ShortcutAction.TOGGLE_SPEAK),
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_megaphone"))
                        .onOff(MegaphoneService::isOpen).view;
            case "outside":
                return makeCard(R.drawable.ic_speaker, R.string.home_card_outside_speaker,
                        R.string.home_card_outside_speaker_sub, () -> perform(ShortcutAction.OUTSIDE_SPEAKER),
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_megaphone"))
                        .onOff(com.kooo.evcam.audio.OutsideSpeaker::isOn).view;
            case "announce":
                return makeCard(R.drawable.ic_announce, R.string.announce_title,
                        R.string.home_card_announce_sub,
                        () -> com.kooo.evcam.announce.AnnouncePicker.toggle(requireContext()),
                        () -> startActivity(new Intent(requireContext(),
                                com.kooo.evcam.announce.AnnouncementsActivity.class))).view;
            case "dash":
                return makeCard(R.drawable.ic_dash_panel, R.string.home_card_dash_panel,
                        R.string.home_card_dash_panel_sub,
                        () -> page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_floating"), null)
                        .pill(() -> getString(config.isDashPanelEnabled() ? R.string.home_state_on : R.string.home_state_off),
                                () -> config.isDashPanelEnabled(), this::toggleDashPanel).view;
            case "macro":
                return makeCard(R.drawable.ic_macro_pad, R.string.macro_pad_title,
                        R.string.home_card_macro_pad_sub,
                        () -> startActivity(new Intent(requireContext(), com.kooo.evcam.input.MacroPadActivity.class)), null)
                        .pill(() -> getString(config.isMacroPadEnabled() ? R.string.home_state_on : R.string.home_state_off),
                                () -> config.isMacroPadEnabled(), this::toggleMacroPad).view;
            case "stargate":
                return makeCard(R.drawable.ic_stargate, R.string.home_rail_stargate,
                        R.string.mod_card_stargate_sub, () -> page(MainActivity.PAGE_STARGATE), null)
                        .onOff(() -> com.kooo.evcam.light.StargateCurtain.isPlaying()
                                || com.kooo.evcam.light.StargateCurtain.isHolding()).view;
            case "eq":
                return makeCard(R.drawable.ic_eq, R.string.home_rail_eq,
                        R.string.mod_card_eq_sub, () -> page(MainActivity.PAGE_EQ), null)
                        .onOff(() -> new com.kooo.evcam.audio.CabinEqStore(requireContext()).enabled()).view;
            case "airplay":
            default:
                return makeCard(R.drawable.ic_airplay, R.string.airplay_title,
                        R.string.mod_card_airplay_sub, () -> page(MainActivity.PAGE_AIRPLAY), null)
                        .onOff(com.kooo.evcam.airplay.AirPlayService::isRunning).view;
        }
    }

    private void openQuickEditor() {
        List<String> current = loadQuickKeys();
        CharSequence[] labels = new CharSequence[QUICK_CATALOG_KEYS.length];
        boolean[] checked = new boolean[QUICK_CATALOG_KEYS.length];
        for (int i = 0; i < QUICK_CATALOG_KEYS.length; i++) {
            labels[i] = getString(QUICK_CATALOG_TITLES[i]);
            checked[i] = current.contains(QUICK_CATALOG_KEYS[i]);
        }
        com.kooo.evcam.ui.CamDialogs.show(new com.google.android.material.dialog.MaterialAlertDialogBuilder(
                requireContext(), R.style.Theme_Cam_MaterialAlertDialog)
                .setTitle(R.string.mod_quick_edit_title)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setNeutralButton(R.string.mod_quick_reset, (dialog, which) -> {
                    config.setHomeQuickControls(null);
                    buildDashboard();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < QUICK_CATALOG_KEYS.length; i++) {
                        if (checked[i]) {
                            if (sb.length() > 0) {
                                sb.append(',');
                            }
                            sb.append(QUICK_CATALOG_KEYS[i]);
                        }
                    }
                    config.setHomeQuickControls(sb.toString());
                    buildDashboard();
                }));
    }

    private void registerCard(String key, Card card) {
        cardById.put(key, card.view);
    }

    private void updateTabs() {
        for (int i = 0; i < tabViews.length; i++) {
            boolean selected = i == activeTab;
            tabViews[i].setActivated(selected);
            tabViews[i].setBackground(com.kooo.evcam.ui.AppAccent.pillBackground(requireContext(), selected));
            tabViews[i].setTextColor(selected
                    ? com.kooo.evcam.ui.AppAccent.onPrimary(requireContext())
                    : ContextCompat.getColor(requireContext(), R.color.text_secondary));
        }
    }

    private List<String> keysForActiveTab() {
        switch (activeTab) {
            case TAB_CAMERA:
                return Arrays.asList("capture", "saved", "videos", "photo", "rear", "remote", "drive");
            case TAB_CAR:
                return Arrays.asList("stargate", "dash", "macro", "sticker", "shortcuts", "obd");
            case TAB_MEDIA:
                return Arrays.asList("eq", "airplay", "megaphone", "outside", "announce", "browser");
            case TAB_POPULAR:
            default:
                return Arrays.asList("capture", "saved", "rear", "stargate", "megaphone", "remote", "customize");
        }
    }

    private void layoutCategoryGrid() {
        if (grid == null || !isAdded()) {
            return;
        }
        Set<String> hidden = new HashSet<>(HomeCardOrder.parse(config.getHomeCardsHidden()));
        List<View> visible = new ArrayList<>();
        for (String key : keysForActiveTab()) {
            View v = cardById.get(key);
            if (v == null) {
                continue;
            }
            Object tag = v.getTag();
            if (!"customize".equals(key) && tag instanceof String && hidden.contains(tag)) {
                continue;
            }
            if (v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
            visible.add(v);
        }

        grid.removeAllViews();
        int columns = 3;
        int gap = dp(10);
        int rowHeight = dp(126);
        for (int i = 0; i < visible.size(); i += columns) {
            LinearLayout row = new LinearLayout(grid.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < columns; c++) {
                int idx = i + c;
                View cell = idx < visible.size() ? visible.get(idx) : new View(grid.getContext());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) {
                    lp.setMarginStart(gap);
                }
                row.addView(cell, lp);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, rowHeight);
            if (i > 0) {
                rowLp.topMargin = gap;
            }
            grid.addView(row, rowLp);
        }
    }

    private void sizeWidgets(View widgets, int pageWidth) {
        if (widgets == null || pageWidth <= 0) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int want = Math.round(Math.max(WIDGETS_MIN_DP * density,
                Math.min(WIDGETS_MAX_DP * density, pageWidth * WIDGETS_SHARE)));
        ViewGroup.LayoutParams lp = widgets.getLayoutParams();
        if (lp.width != want) {
            lp.width = want;
            widgets.post(() -> widgets.setLayoutParams(lp));
        }
    }

    private Card makeCard(int icon, int title, int sub, Runnable onTap, @Nullable Runnable onHold) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.item_home_card, grid, false);
        ((ImageView) view.findViewById(R.id.card_icon)).setImageResource(icon);
        ((TextView) view.findViewById(R.id.card_title)).setText(title);
        ((TextView) view.findViewById(R.id.card_sub)).setText(sub);
        String cardName = getResources().getResourceEntryName(title);
        view.setTag(cardName);
        view.setOnClickListener(v -> {
            com.kooo.evcam.analytics.Analytics.event("home_card", "card", cardName, "gesture", "tap");
            onTap.run();
            handler.postDelayed(this::refresh, 300);
        });
        if (onHold != null) {
            view.setOnLongClickListener(v -> {
                com.kooo.evcam.analytics.Analytics.event("home_card", "card", cardName, "gesture", "hold");
                onHold.run();
                return true;
            });
        }
        cardIds.add(cardName);
        cardTitles.add(title);
        cardIcons.add(icon);
        return new Card(view);
    }

    private final class Card {
        final View view;
        private final TextView state;

        Card(View view) {
            this.view = view;
            this.state = view.findViewById(R.id.card_state);
        }

        Card onOff(State on) {
            return state(() -> getString(on.get() ? R.string.home_state_on : R.string.home_state_off), on);
        }

        Card pill(Label label, State on, Runnable toggle) {
            state.setClickable(true);
            state.setFocusable(true);
            state.setBackgroundResource(R.drawable.bg_segment);
            int padH = dp(10);
            int padV = dp(3);
            state.setPadding(padH, padV, padH, padV);
            state.setOnClickListener(v -> {
                toggle.run();
                handler.postDelayed(HomeFragment.this::refresh, 300);
            });
            refreshers.add(() -> {
                boolean active = on.get();
                state.setText(label.get());
                state.setActivated(active);
                state.setBackground(com.kooo.evcam.ui.AppAccent.pillBackground(requireContext(), active));
                view.setActivated(active);
                view.setBackground(com.kooo.evcam.ui.AppAccent.cardBackground(requireContext(), active));
                state.setTextColor(active
                        ? com.kooo.evcam.ui.AppAccent.onPrimary(requireContext())
                        : ContextCompat.getColor(requireContext(), R.color.text_secondary));
            });
            return this;
        }

        Card state(Label label, State on) {
            refreshers.add(() -> {
                boolean active = on.get();
                state.setText(label.get());
                view.setActivated(active);
                view.setBackground(com.kooo.evcam.ui.AppAccent.cardBackground(requireContext(), active));
                state.setTextColor(active
                        ? com.kooo.evcam.ui.AppAccent.text(requireContext())
                        : ContextCompat.getColor(requireContext(), R.color.text_tertiary));
            });
            return this;
        }
    }

    private interface State {
        boolean get();
    }

    private interface Label {
        String get();
    }

    // ---------------- Refresh & Telemetry ----------------

    private void refresh() {
        if (!isAdded()) {
            return;
        }
        for (Runnable refresher : refreshers) {
            refresher.run();
        }
        Context context = requireContext();
        boolean rec = recording();
        recState.setText(rec ? R.string.home_rec_on : R.string.home_rec_off);
        recState.setTextColor(ContextCompat.getColor(context, rec ? R.color.recording_text : R.color.text_secondary));
        recToggle.setText(rec ? R.string.home_action_stop : R.string.home_action_start);
        int accentPrimary = com.kooo.evcam.ui.AppAccent.primary(context);
        int accentText = com.kooo.evcam.ui.AppAccent.text(context);
        recToggle.setBackgroundTintList(ColorStateList.valueOf(
                rec ? ContextCompat.getColor(context, R.color.recording) : accentPrimary));
        recToggle.setTextColor(rec
                ? ContextCompat.getColor(context, R.color.white)
                : com.kooo.evcam.ui.AppAccent.onPrimary(context));
        statusMood.setTextColor(accentText);
        statusTheme.setTextColor(accentText);
        brandTagline.setTextColor(accentText);
        quickEditBtn.setTextColor(accentText);
        updateTabs();

        // Top Vehicle Telemetry Status Strip & Speed Pill
        VehicleState vs = Telemetry.get().latest();
        String gear = (vs.gear == null || vs.gear.isEmpty()) ? "P" : vs.gear;
        statusGear.setText(getString(R.string.mod_status_gear, gear));

        Float batt = Telemetry.get().readings().number(Signal.BATTERY);
        if (batt != null) {
            statusBatt.setText(getString(R.string.mod_status_battery, Math.round(batt)));
            statusBatt.setVisibility(View.VISIBLE);
        } else {
            statusBatt.setVisibility(View.GONE);
        }

        String moodVal = getString(config.isMoodLightOn() ? R.string.home_state_on : R.string.home_state_off);
        statusMood.setText(getString(R.string.mod_status_mood, moodVal));

        String blindVal = blindSpotText();
        String autoVal = getString(config.isAutomationOn() ? R.string.home_state_on : R.string.home_state_off);
        statusRight.setText(getString(R.string.mod_status_blind, blindVal)
                + "  ·  " + getString(R.string.mod_status_auto, autoVal));

        int kmh = vs.speedKmh != null ? Math.max(0, Math.round(vs.speedKmh)) : 0;
        speedPill.setText(getString(R.string.mod_speed_unit, kmh));
    }

    // ---------------- Actions ----------------

    private void openCustomize() {
        int[] titles = new int[cardTitles.size()];
        int[] icons = new int[cardIcons.size()];
        for (int i = 0; i < titles.length; i++) {
            titles[i] = cardTitles.get(i);
            icons[i] = cardIcons.get(i);
        }
        startActivity(new Intent(requireContext(), HomeEditActivity.class)
                .putStringArrayListExtra(HomeEditActivity.EXTRA_IDS, new ArrayList<>(cardIds))
                .putExtra(HomeEditActivity.EXTRA_TITLES, titles)
                .putExtra(HomeEditActivity.EXTRA_ICONS, icons)
                .putExtra(HomeEditActivity.EXTRA_FIRST_BETA, firstBetaCard));
    }

    private String navLabel() {
        com.kooo.evcam.nav.TripLine trip = com.kooo.evcam.nav.TripLine.now(requireContext());
        return trip == null ? "" : trip.text;
    }

    private void toggleAutomation() {
        config.setAutomationOn(!config.isAutomationOn());
        com.kooo.evcam.automation.Automation.reload();
        refresh();
    }

    private void toggleMacroPad() {
        Context context = requireContext();
        if (!OverlayCoordinator.setMacroPadEnabled(context, !config.isMacroPadEnabled())) {
            com.kooo.evcam.ui.Notice.makeText(context, R.string.dash_panel_need_overlay,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void toggleDashPanel() {
        Context context = requireContext();
        if (!OverlayCoordinator.setDashPanelEnabled(context, !config.isDashPanelEnabled())) {
            com.kooo.evcam.ui.Notice.makeText(context, R.string.dash_panel_need_overlay,
                    Toast.LENGTH_LONG).show();
        }
    }

    private boolean recording() {
        Context context = getContext();
        return context != null && RecordingCoordinator.get(context).isRecordingOrResuming();
    }

    private void perform(ShortcutAction action) {
        ShortcutPerformer.perform(requireContext(), action.key, ShortcutPerformer.FROM_HOME, null);
    }

    private void takePhotoHere() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).takePhotoHere();
        }
    }

    private void page(String page) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).openPage(page);
        }
    }

    private void cycleBlindSpot() {
        Context context = requireContext();
        boolean hud = HudDisplay.find(context) != null;
        if (!config.isSidePopupEnabled()) {
            boolean screenOk = com.kooo.evcam.overlay.OverlayAccess.canDraw(context);
            boolean hudOk = hud && com.kooo.evcam.overlay.OverlayAccess.canDrawOnHud(context);
            setBlindSpotScreens(screenOk || !hudOk, hudOk && !screenOk);
            if (!OverlayCoordinator.setSidePopupEnabled(context, true)) {
                setBlindSpotScreens(false, false);
                com.kooo.evcam.ui.Notice.makeText(context, R.string.msg_need_overlay, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        boolean screen = config.isSidePopupOnScreen();
        boolean onHud = config.isSidePopupOnHud();
        if (hud && screen && !onHud) {
            setBlindSpotScreens(false, true);
        } else if (hud && !screen && onHud) {
            setBlindSpotScreens(true, true);
        } else {
            OverlayCoordinator.setSidePopupEnabled(context, false);
            return;
        }
        SideViewPopupService.applyConfig();
        SideViewPopupService.start(context);
    }

    private void setBlindSpotScreens(boolean screen, boolean hud) {
        config.setSidePopupOnScreen(screen);
        config.setSidePopupOnHud(hud);
    }

    private String blindSpotText() {
        if (!config.isSidePopupEnabled()) {
            return getString(R.string.home_state_off);
        }
        boolean screen = config.isSidePopupOnScreen();
        boolean hud = config.isSidePopupOnHud();
        return getString(screen && hud ? R.string.home_state_screen_hud
                : hud ? R.string.home_state_hud : R.string.home_state_screen);
    }

    private void openCaptures() {
        startActivity(new Intent(requireContext(), com.kooo.evcam.recording.InstantCapturesActivity.class));
    }

    private void toggleParkingAuto() {
        Context context = requireContext();
        config.setParkingAutoEnabled(!config.isParkingAutoEnabled());
        com.kooo.evcam.parking.WhereParked.get().settingsChanged(context);
    }

    private void toggleFlash() {
        Context context = requireContext();
        boolean on = !AutoLock.flashEnabled(context);
        if (on) {
            config.setFootageLockEnabled(true);
        }
        config.setFlashLockEnabled(on);
        AutoLock.get().settingsChanged(context);
    }

    private void toggleHudNotices() {
        Context context = requireContext();
        if (config.isHudNotificationsEnabled()) {
            config.setHudNotificationsEnabled(false);
            return;
        }
        if (HudDisplay.find(context) == null) {
            com.kooo.evcam.ui.Notice.makeText(context, R.string.msg_no_hud, Toast.LENGTH_SHORT).show();
            return;
        }
        config.setHudNotificationsEnabled(true);
        com.kooo.evcam.hud.HudNotice.post(context, getString(R.string.home_card_hud_notice),
                getString(R.string.home_state_on));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---- 7xMod Stitch RHD Split Cockpit (Resizable/Swappable Google Maps + Embedded Media) ----

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    private void setupSplitCockpit(View root) {
        splitContainer = root.findViewById(R.id.home_split_container);
        mapPane = root.findViewById(R.id.home_map_pane);
        splitDivider = root.findViewById(R.id.home_split_divider);
        mediaPane = root.findViewById(R.id.home_media_pane);
        quickBody = root.findViewById(R.id.home_body);

        mapHudTitle = root.findViewById(R.id.home_map_hud_title);
        mapHudSub = root.findViewById(R.id.home_map_hud_sub);
        mapChargersChip = root.findViewById(R.id.home_map_chip_chargers);
        FrameLayout mapHostBox = root.findViewById(R.id.home_map_host);
        mapPane.setClipToOutline(true);
        embeddedMap = new com.kooo.evcam.nav.EmbeddedNavMap(requireContext(), mapHostBox);

        View.OnClickListener openNav = v ->
                startActivity(new Intent(requireContext(), com.kooo.evcam.nav.NavigationActivity.class));
        mapExpandBtn = root.findViewById(R.id.home_map_fullscreen);
        mapExpandBtn.setOnClickListener(v -> toggleMapExpand());
        root.findViewById(R.id.home_map_chip_search).setOnClickListener(openNav);
        mapChargersChip.setOnClickListener(openNav);
        View pugevChip = root.findViewById(R.id.home_map_chip_pugev);
        if (pugevChip != null) {
            pugevChip.setOnClickListener(v -> openPugEv());
        }
        root.findViewById(R.id.home_map_recenter).setOnClickListener(v -> {
            if (embeddedMap != null) {
                embeddedMap.recenter();
            }
        });

        // Swap Map & Media sides (Left <-> Right)
        root.findViewById(R.id.home_split_swap).setOnClickListener(v -> {
            config.setHomeMapOnRight(!config.isHomeMapOnRight());
            applySplitOrderAndWeight();
        });

        // Draggable vertical divider handle to resize Map vs Media width (35%..78%)
        splitDivider.setOnTouchListener((v, e) -> {
            int totalW = splitContainer.getWidth();
            if (totalW <= 0) {
                return false;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE || e.getActionMasked() == MotionEvent.ACTION_UP) {
                int[] loc = new int[2];
                splitContainer.getLocationOnScreen(loc);
                float relX = e.getRawX() - loc[0];
                int pct = Math.round((relX / totalW) * 100f);
                if (config.isHomeMapOnRight()) {
                    pct = 100 - pct;
                }
                pct = Math.max(35, Math.min(78, pct));
                setSplitWeight(pct, e.getActionMasked() == MotionEvent.ACTION_UP);
            }
            return true;
        });

        // Quick split ratio buttons (50/50, 60/40, 70/30)
        split50Btn = root.findViewById(R.id.home_split_50);
        split60Btn = root.findViewById(R.id.home_split_60);
        split70Btn = root.findViewById(R.id.home_split_70);
        split50Btn.setOnClickListener(v -> setSplitWeight(50, true));
        split60Btn.setOnClickListener(v -> setSplitWeight(60, true));
        split70Btn.setOnClickListener(v -> setSplitWeight(70, true));

        // Embedded Media WebView (YouTube / Spotify / YT Music / Web — stays inside 7xMod while driving)
        mediaYoutubeBtn = root.findViewById(R.id.home_media_youtube);
        mediaSpotifyBtn = root.findViewById(R.id.home_media_spotify);
        mediaYtMusicBtn = root.findViewById(R.id.home_media_ytmusic);
        mediaWebBtn = root.findViewById(R.id.home_media_web);
        mediaPassengerBtn = root.findViewById(R.id.home_media_passenger);
        mediaWebView = root.findViewById(R.id.home_media_web_view);
        mediaFullHolder = root.findViewById(R.id.home_media_full_holder);

        setupMediaWebView();
        mediaYoutubeBtn.setOnClickListener(v -> selectMediaApp("youtube"));
        mediaSpotifyBtn.setOnClickListener(v -> selectMediaApp("spotify"));
        mediaYtMusicBtn.setOnClickListener(v -> selectMediaApp("ytmusic"));
        mediaWebBtn.setOnClickListener(v -> selectMediaApp("web"));
        root.findViewById(R.id.home_media_open_app).setOnClickListener(v ->
                com.kooo.evcam.browser.YouTubeApp.openInWindow(requireContext()));
        root.findViewById(R.id.home_media_back).setOnClickListener(v -> {
            if (mediaWebView != null && mediaWebView.canGoBack()) {
                mediaWebView.goBack();
            }
        });
        root.findViewById(R.id.home_media_reload).setOnClickListener(v -> {
            if (mediaWebView != null) {
                mediaWebView.reload();
            }
        });
        mediaPassengerBtn.setOnClickListener(v -> {
            config.setHomeMediaPassengerMode(!config.isHomeMediaPassengerMode());
            updatePassengerBadge();
        });

        // Persistent Bottom Cockpit Dock + TPMS
        dockHomeBtn = root.findViewById(R.id.home_dock_home);
        dockQuickBtn = root.findViewById(R.id.home_dock_quick);
        dockRearBtn = root.findViewById(R.id.home_dock_rear);
        dockDimBtn = root.findViewById(R.id.home_dock_dim);
        tpmsValues = root.findViewById(R.id.home_tpms_values);

        dockHomeBtn.setOnClickListener(v -> setCockpitQuickMode(false));
        dockQuickBtn.setOnClickListener(v -> setCockpitQuickMode(true));
        root.findViewById(R.id.home_dock_camera).setOnClickListener(v -> page(MainActivity.PAGE_CAMERA));
        dockRearBtn.setOnClickListener(v -> {
            perform(ShortcutAction.MIRROR);
            handler.postDelayed(this::refresh, 200);
        });
        dockDimBtn.setOnClickListener(v -> {
            perform(ShortcutAction.DIM);
            handler.postDelayed(this::refresh, 200);
        });
        root.findViewById(R.id.home_dock_stargate).setOnClickListener(v -> page(MainActivity.PAGE_STARGATE));
        root.findViewById(R.id.home_dock_settings).setOnClickListener(v ->
                page(MainActivity.PAGE_SETTINGS_PREFIX + "screen_recording"));

        applySplitOrderAndWeight();
        selectMediaApp(config.getHomeMediaApp());
        updatePassengerBadge();
        setCockpitQuickMode(false);
        refreshers.add(this::refreshCockpitHud);
        refreshCockpitHud();
    }

    private void openPugEv() {
        Context ctx = requireContext();
        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage("nuttapol.rou.pugev");
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            com.kooo.evcam.ui.Notice.makeText(ctx, R.string.cockpit_pugev_opening, Toast.LENGTH_SHORT).show();
            startActivity(launch);
            return;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx, R.style.Theme_Cam_MaterialAlertDialog)
                .setTitle(R.string.cockpit_pugev_install_title)
                .setMessage(R.string.cockpit_pugev_install_msg)
                .setPositiveButton(R.string.cockpit_pugev_btn_apk, (d, w) -> {
                    Intent view = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://apkcombo.com/pugev/nuttapol.rou.pugev/download/apk"));
                    startActivity(view);
                })
                .setNeutralButton(R.string.cockpit_pugev_btn_aurora, (d, w) -> {
                    Intent view = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://auroraoss.com/downloads/AuroraStore/"));
                    startActivity(view);
                })
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupMediaWebView() {
        WebSettings s = mediaWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(mediaWebView, true);

        mediaWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request == null ? null : request.getUrl();
                String scheme = uri == null ? "" : uri.getScheme();
                // Keep everything inside 7xMod WebView — never kick out to external apps while driving
                return !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
            }
        });
        mediaWebView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                if (request != null) {
                    request.grant(request.getResources());
                }
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (mediaFullView != null && mediaFullCallback != null) {
                    mediaFullCallback.onCustomViewHidden();
                }
                mediaFullView = view;
                mediaFullCallback = callback;
                mediaFullHolder.removeAllViews();
                mediaFullHolder.addView(view, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                mediaFullHolder.setVisibility(View.VISIBLE);
            }

            @Override
            public void onHideCustomView() {
                if (mediaFullView != null) {
                    mediaFullHolder.removeView(mediaFullView);
                    mediaFullView = null;
                }
                mediaFullHolder.setVisibility(View.GONE);
                if (mediaFullCallback != null) {
                    mediaFullCallback.onCustomViewHidden();
                    mediaFullCallback = null;
                }
            }
        });
    }

    private void selectMediaApp(String app) {
        config.setHomeMediaApp(app);
        String url;
        if ("spotify".equals(app)) {
            url = "https://open.spotify.com/";
        } else if ("ytmusic".equals(app)) {
            url = "https://music.youtube.com/";
        } else if ("web".equals(app)) {
            url = "https://www.google.com/";
        } else {
            url = "https://m.youtube.com/";
        }
        if (mediaWebView != null) {
            mediaWebView.loadUrl(url);
        }
        styleMediaChip(mediaYoutubeBtn, "youtube".equals(app));
        styleMediaChip(mediaSpotifyBtn, "spotify".equals(app));
        styleMediaChip(mediaYtMusicBtn, "ytmusic".equals(app));
        styleMediaChip(mediaWebBtn, "web".equals(app));
    }

    private void styleMediaChip(TextView tv, boolean active) {
        if (tv == null || !isAdded()) {
            return;
        }
        Context ctx = requireContext();
        tv.setBackground(com.kooo.evcam.ui.AppAccent.pillBackground(ctx, active));
        tv.setTextColor(active
                ? com.kooo.evcam.ui.AppAccent.onPrimary(ctx)
                : ContextCompat.getColor(ctx, R.color.text_secondary));
    }

    private void updatePassengerBadge() {
        if (mediaPassengerBtn == null || !isAdded()) {
            return;
        }
        boolean on = config.isHomeMediaPassengerMode();
        mediaPassengerBtn.setText(on ? R.string.cockpit_media_passenger_on : R.string.cockpit_media_passenger_off);
        mediaPassengerBtn.setTextColor(ContextCompat.getColor(requireContext(),
                on ? R.color.nav_time : R.color.text_secondary));
    }

    private void setSplitWeight(int mapPct, boolean save) {
        if (save) {
            config.setHomeMapWeightPercent(mapPct);
        }
        LinearLayout.LayoutParams mapLp = (LinearLayout.LayoutParams) mapPane.getLayoutParams();
        LinearLayout.LayoutParams medLp = (LinearLayout.LayoutParams) mediaPane.getLayoutParams();
        mapLp.weight = mapPct;
        medLp.weight = 100 - mapPct;
        mapPane.setLayoutParams(mapLp);
        mediaPane.setLayoutParams(medLp);
        styleMediaChip(split50Btn, Math.abs(mapPct - 50) <= 4);
        styleMediaChip(split60Btn, Math.abs(mapPct - 60) <= 4);
        styleMediaChip(split70Btn, Math.abs(mapPct - 70) <= 6);
    }

    private void toggleMapExpand() {
        mapExpanded = !mapExpanded;
        applyMapExpandState();
    }

    private void applyMapExpandState() {
        if (mapPane == null || mediaPane == null || splitDivider == null) {
            return;
        }
        splitDivider.setVisibility(mapExpanded ? View.GONE : View.VISIBLE);
        mediaPane.setVisibility(mapExpanded ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams mapLp = (LinearLayout.LayoutParams) mapPane.getLayoutParams();
        mapLp.weight = mapExpanded ? 100 : config.getHomeMapWeightPercent();
        mapPane.setLayoutParams(mapLp);
        if (mapExpandBtn != null) {
            mapExpandBtn.setIconResource(mapExpanded ? R.drawable.ic_collapse : R.drawable.ic_fullscreen);
        }
    }

    private void applySplitOrderAndWeight() {
        if (splitContainer == null) {
            return;
        }
        splitContainer.removeAllViews();
        if (config.isHomeMapOnRight()) {
            splitContainer.addView(mediaPane);
            splitContainer.addView(splitDivider);
            splitContainer.addView(mapPane);
        } else {
            splitContainer.addView(mapPane);
            splitContainer.addView(splitDivider);
            splitContainer.addView(mediaPane);
        }
        setSplitWeight(config.getHomeMapWeightPercent(), false);
        applyMapExpandState();
    }

    private void setCockpitQuickMode(boolean quick) {
        cockpitQuickMode = quick;
        if (splitContainer != null) {
            splitContainer.setVisibility(quick ? View.GONE : View.VISIBLE);
        }
        if (quickBody != null) {
            quickBody.setVisibility(quick ? View.VISIBLE : View.GONE);
        }
        if (isAdded()) {
            Context ctx = requireContext();
            int accent = com.kooo.evcam.ui.AppAccent.primary(ctx);
            int onAccent = com.kooo.evcam.ui.AppAccent.onPrimary(ctx);
            int sunken = ContextCompat.getColor(ctx, R.color.sunken);
            int text = ContextCompat.getColor(ctx, R.color.text_primary);
            styleDockButton(dockHomeBtn, !quick, accent, onAccent, sunken, text);
            styleDockButton(dockQuickBtn, quick, accent, onAccent, sunken, text);
        }
    }

    private void styleDockButton(com.google.android.material.button.MaterialButton btn, boolean active,
                                 int accent, int onAccent, int sunken, int text) {
        if (btn == null) {
            return;
        }
        btn.setBackgroundTintList(ColorStateList.valueOf(active ? accent : sunken));
        btn.setTextColor(active ? onAccent : text);
        btn.setIconTint(ColorStateList.valueOf(active ? onAccent : text));
    }

    private void refreshCockpitHud() {
        if (!isAdded() || mapHudTitle == null) {
            return;
        }
        Context ctx = requireContext();
        String kwLabel = com.kooo.evcam.nav.EvChargerPlanner.formatMinKw(ctx, config.getNavEvMinKw());
        mapChargersChip.setText(getString(R.string.cockpit_map_chargers, kwLabel));

        com.kooo.evcam.nav.Navigator.Snapshot snap = com.kooo.evcam.nav.Navigator.get().snapshot();
        if (snap.route != null && snap.destination != null) {
            double remM = snap.progress != null ? snap.progress.remainingMeters : snap.route.meters;
            double remS = snap.progress != null ? snap.progress.remainingSeconds : snap.route.seconds;
            mapHudTitle.setText(snap.destination.name.isEmpty()
                    ? getString(R.string.nav_title) : snap.destination.name);
            String batt = snap.battery != null ? (" · " + snap.battery.percent + "%") : "";
            mapHudSub.setText(Math.max(1, Math.round(remS / 60.0)) + " min · "
                    + String.format(java.util.Locale.US, "%.1f km", remM / 1000.0) + batt);
        } else {
            mapHudTitle.setText(R.string.cockpit_map_idle_title);
            mapHudSub.setText(R.string.cockpit_map_idle_sub);
        }

        if (tpmsValues != null) {
            tpmsValues.setText("36  36\n38  38");
        }
        int accent = com.kooo.evcam.ui.AppAccent.primary(ctx);
        int onAccent = com.kooo.evcam.ui.AppAccent.onPrimary(ctx);
        int sunken = ContextCompat.getColor(ctx, R.color.sunken);
        int text = ContextCompat.getColor(ctx, R.color.text_primary);
        styleDockButton(dockRearBtn, config.isRearViewEnabled(), accent, onAccent, sunken, text);
        styleDockButton(dockDimBtn, config.isDimOverlayEnabled(), accent, onAccent, sunken, text);
    }
}
