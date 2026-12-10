package com.kooo.evcam.light;

import android.app.Activity;
import android.graphics.Bitmap;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.kooo.evcam.AppLog;
import com.kooo.evcam.R;
import com.kooo.evcam.share.LocalNetwork;
import com.kooo.evcam.share.QrCode;

import java.util.List;

/**
 * Displays a QR code for the local {@link StargatePhoneServer} so the driver or passenger can scan
 * with a phone to upload a photo or draw pixel art and beam it directly to the Zeekr 7X Stargate
 * front light curtain over local Wi-Fi/hotspot.
 */
public final class StargatePhoneQr {

    private static final String TAG = "StargatePhoneQr";
    private static final int QR_SIZE_PX = 400;

    private StargatePhoneQr() {
    }

    public static void show(Activity activity, @Nullable Runnable onUpdated) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        List<LocalNetwork.Endpoint> endpoints = LocalNetwork.enumerate();
        if (endpoints.isEmpty()) {
            com.kooo.evcam.ui.CamDialogs.show(new MaterialAlertDialogBuilder(activity, R.style.Theme_Cam_MaterialAlertDialog)
                    .setTitle(R.string.share_phone_need_hotspot_title)
                    .setMessage(activity.getString(R.string.share_phone_need_hotspot_msg)
                            + "\n\n" + activity.getString(R.string.share_phone_network_hint))
                    .setPositiveButton(R.string.action_got_it, null));
            return;
        }
        new Presenter(activity, endpoints, onUpdated).start();
    }

    private static final class Presenter {
        private final Activity activity;
        private final List<LocalNetwork.Endpoint> endpoints;
        @Nullable
        private final Runnable onUpdated;
        private StargatePhoneServer server;
        private int index;
        private ImageView qrImage;
        private TextView addressText;
        private TextView liveStatus;

        Presenter(Activity activity, List<LocalNetwork.Endpoint> endpoints, @Nullable Runnable onUpdated) {
            this.activity = activity;
            this.endpoints = endpoints;
            this.onUpdated = onUpdated;
        }

        void start() {
            server = new StargatePhoneServer(activity, (statusLine, designsChanged) -> {
                if (liveStatus != null) {
                    liveStatus.setText(statusLine);
                }
                if (onUpdated != null) {
                    onUpdated.run();
                }
            });
            try {
                server.start();
            } catch (Exception e) {
                AppLog.e(TAG, "Cannot start StargatePhoneServer", e);
                com.kooo.evcam.ui.Notice.makeText(activity,
                        activity.getString(R.string.stargate_qr_failed), Toast.LENGTH_LONG).show();
                return;
            }
            showDialog();
        }

        private void showDialog() {
            int pad = dp(20);
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(pad, pad, pad, pad);
            root.setGravity(Gravity.CENTER_HORIZONTAL);

            qrImage = new ImageView(activity);
            LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(QR_SIZE_PX, QR_SIZE_PX);
            qrLp.gravity = Gravity.CENTER_HORIZONTAL;
            qrImage.setLayoutParams(qrLp);
            root.addView(qrImage);

            liveStatus = text(activity.getString(R.string.stargate_qr_waiting), R.dimen.text_body, false);
            liveStatus.setTextColor(ContextCompat.getColor(activity, R.color.energy_text));
            root.addView(liveStatus);

            root.addView(text(activity.getString(R.string.stargate_qr_steps), R.dimen.text_caption, false));

            addressText = text("", R.dimen.text_caption, true);
            root.addView(addressText);

            root.addView(text(activity.getString(R.string.stargate_qr_keep_open), R.dimen.text_caption, true));

            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(
                    activity, R.style.Theme_Cam_MaterialAlertDialog)
                    .setTitle(R.string.stargate_qr_title)
                    .setView(root)
                    .setPositiveButton(R.string.action_close, null)
                    .setOnDismissListener(d -> stop());

            if (endpoints.size() > 1) {
                builder.setNeutralButton(R.string.share_phone_switch_address, null);
            }

            AlertDialog dialog = builder.create();
            dialog.setOnShowListener(d -> {
                com.kooo.evcam.ui.CamDialogs.paintNow(dialog);
                if (endpoints.size() > 1) {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                        index = (index + 1) % endpoints.size();
                        render();
                    });
                }
            });
            dialog.show();
            render();
        }

        private void render() {
            LocalNetwork.Endpoint ep = endpoints.get(index);
            String url = server.urlFor(ep.address);
            Bitmap qr = QrCode.encode(url, QR_SIZE_PX);
            qrImage.setImageBitmap(qr);
            addressText.setText(activity.getString(R.string.stargate_qr_address, url == null ? "" : url));
            AppLog.i(TAG, "Stargate Phone QR ready at " + url + " (" + ep.interfaceName + ")");
        }

        private void stop() {
            if (server != null) {
                try {
                    server.stop();
                } catch (Exception e) {
                    AppLog.w(TAG, "Error stopping StargatePhoneServer: " + e);
                }
            }
        }

        private TextView text(String content, int sizeDimen, boolean secondary) {
            TextView tv = new TextView(activity);
            tv.setText(content);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, activity.getResources().getDimension(sizeDimen));
            tv.setTextColor(ContextCompat.getColor(activity,
                    secondary ? R.color.text_secondary : R.color.text_primary));
            tv.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            tv.setLayoutParams(lp);
            return tv;
        }

        private int dp(int value) {
            return Math.round(value * activity.getResources().getDisplayMetrics().density);
        }
    }
}
