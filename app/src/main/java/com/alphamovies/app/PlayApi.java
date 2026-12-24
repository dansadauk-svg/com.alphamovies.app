package com.alphamovies.app;

import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

/** Same-site WordPress session, not a second login. No purchase data goes through JavaScript. */
final class PlayApi {
    private static final String ENDPOINT = AppConfig.WEBSITE_URL + "wp-admin/admin-ajax.php";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean closed;

    interface Callback { void result(JSONObject data, String error); }

    void close() {
        closed = true;
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    void session(Callback callback) {
        send(null, null, callback);
    }

    void verify(String nonce, String purchaseToken, Callback callback) {
        send(nonce, purchaseToken, callback);
    }

    private void send(String nonce, String token, Callback callback) {
        if (closed || !AlphaPlayBilling.enabledInBuild()) return;
        String cookies = CookieManager.getInstance().getCookie(ENDPOINT);
        if (cookies == null || cookies.isEmpty()) {
            callback.result(null, "login");
            return;
        }
        worker.execute(() -> {
            try {
                String body = token == null ? "action=alphaplay_session"
                        : "action=alphaplay_verify&nonce=" + URLEncoder.encode(nonce, "UTF-8")
                        + "&token=" + URLEncoder.encode(token, "UTF-8");
                JSONObject response = post(cookies, body);
                JSONObject data = response.getJSONObject("data");
                boolean ok = response.optBoolean("success");
                if (ok && token == null && ((data.optBoolean("enabled") && !data.optString("account").matches("[a-f0-9]{64}"))
                        || data.optString("nonce").isEmpty())) throw new IllegalStateException();
                finish(callback, ok ? data : null, ok ? null : data.optString("reason", "retry"));
            } catch (Exception ignored) {
                finish(callback, null, "retry");
            }
        });
    }

    private void finish(Callback callback, JSONObject data, String error) {
        if (!closed) main.post(() -> { if (!closed) callback.result(data, error); });
    }

    private static JSONObject post(String cookies, String body) throws Exception {
        HttpsURLConnection conn = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
        try {
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(45000);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("X-Alpha-Play", "1");
            conn.setRequestProperty("User-Agent", Distribution.AGENT + BuildConfig.VERSION_NAME);
            conn.setRequestProperty("Cookie", cookies);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) { out.write(bytes); }
            int status = conn.getResponseCode();
            if (status >= 300 && status < 400) throw new IllegalStateException();
            try (InputStream in = status < 300 ? conn.getInputStream() : conn.getErrorStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] piece = new byte[2048];
                int count;
                while ((count = in.read(piece)) != -1) {
                    if (buffer.size() + count > 32768) throw new IllegalStateException();
                    buffer.write(piece, 0, count);
                }
                JSONObject result = new JSONObject(buffer.toString("UTF-8"));
                if (status >= 400 && result.optBoolean("success")) throw new IllegalStateException();
                return result;
            }
        } finally {
            conn.disconnect();
        }
    }
}
