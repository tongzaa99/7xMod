package com.kooo.evcam.light;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.kooo.evcam.AppLog;
import com.kooo.evcam.R;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD;

/**
 * Local Wi-Fi HTTP server for the Stargate Phone QR Studio.
 * Serves {@code assets/stargate_phone.html} and receives 230x8 pixel drawings or converted photos
 * from the phone browser, painting them straight onto the Zeekr 7X Stargate light curtain or
 * saving them into {@link StargateDesigns}.
 */
public final class StargatePhoneServer extends NanoHTTPD {

    private static final String TAG = "StargatePhoneServer";
    private static final int AUTO_PORT = 0;
    private static final SecureRandom RANDOM = new SecureRandom();

    public interface Listener {
        /** Called on the main thread whenever the phone plays, saves, or stops a design. */
        void onEvent(String statusLine, boolean designsChanged);
    }

    private final Context app;
    private final String token;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;

    public StargatePhoneServer(Context context, Listener listener) {
        super(AUTO_PORT);
        this.app = context.getApplicationContext();
        this.token = randomToken();
        this.listener = listener;
    }

    public String urlFor(String host) {
        if (host == null || host.isEmpty()) {
            return null;
        }
        return String.format(Locale.US, "http://%s:%d/s/%s", host, getListeningPort(), token);
    }

    private static String randomToken() {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b));
        }
        return sb.toString();
    }

    @Override
    public Response serve(IHTTPSession session) {
        String uri = session.getUri() == null ? "" : session.getUri();
        if (Method.GET.equals(session.getMethod()) && uri.equals("/s/" + token)) {
            return serveStudioHtml();
        }
        if (Method.POST.equals(session.getMethod())) {
            String prefix = "/api/" + token + "/";
            if (uri.startsWith(prefix)) {
                String action = uri.substring(prefix.length());
                return handleApi(action, session);
            }
        }
        return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found");
    }

    private Response serveStudioHtml() {
        try (InputStream in = app.getAssets().open("stargate_phone.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8",
                    out.toString(StandardCharsets.UTF_8.name()));
        } catch (IOException e) {
            AppLog.e(TAG, "Cannot read stargate_phone.html asset", e);
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Asset missing");
        }
    }

    private Response handleApi(String action, IHTTPSession session) {
        try {
            Map<String, String> files = new HashMap<>();
            session.parseBody(files);
            String raw = files.get("postData");
            JSONObject body = (raw != null && !raw.isEmpty()) ? new JSONObject(raw) : new JSONObject();

            if ("stop".equals(action)) {
                main.post(() -> {
                    StargateCurtain.forget(app);
                    notifyUi(app.getString(R.string.stargate_qr_received_stop), false);
                });
                return jsonOk("stopped");
            }

            String dots = body.optString("dots", "");
            int expected = StargateFrame.WIDTH * StargateFrame.HEIGHT;
            if (dots.length() != expected) {
                return jsonError("Invalid frame length: " + dots.length());
            }
            StargateFrame frame = StargateFrame.load(dots);
            StargateAnimation anim = StargateAnimation.still(frame);
            String name = body.optString("name", "").trim();
            if (name.isEmpty()) {
                name = app.getString(R.string.stargate_qr_default_name);
            }
            final String finalName = name;

            if ("save".equals(action)) {
                boolean alsoPlay = body.optBoolean("play", true);
                main.post(() -> {
                    StargateDesigns.save(app, finalName, anim);
                    if (alsoPlay) {
                        StargateCurtain.paint(app, anim, (ok, line) ->
                                notifyUi(app.getString(R.string.stargate_qr_received_save, finalName), true));
                    } else {
                        notifyUi(app.getString(R.string.stargate_qr_received_save, finalName), true);
                    }
                });
                return jsonOk("saved");
            }

            if ("play".equals(action)) {
                main.post(() -> StargateCurtain.paint(app, anim, (ok, line) ->
                        notifyUi(ok ? app.getString(R.string.stargate_qr_received_play, finalName) : line, false)));
                return jsonOk("sent");
            }

            return jsonError("Unknown action");
        } catch (Exception e) {
            AppLog.e(TAG, "Stargate phone API error", e);
            return jsonError(e.getMessage() == null ? "error" : e.getMessage());
        }
    }

    private void notifyUi(String line, boolean designsChanged) {
        if (listener != null) {
            listener.onEvent(line, designsChanged);
        }
    }

    private static Response jsonOk(String message) {
        try {
            String s = new JSONObject().put("ok", true).put("message", message).toString();
            return newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", s);
        } catch (Exception e) {
            return newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}");
        }
    }

    private static Response jsonError(String message) {
        try {
            String s = new JSONObject().put("ok", false).put("message", message).toString();
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json; charset=utf-8", s);
        } catch (Exception e) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", "{\"ok\":false}");
        }
    }
}
