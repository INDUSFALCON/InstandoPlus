package com.instando;

import android.webkit.CookieManager;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONObject;

/**
 * Small authenticated Instagram web client used by the profile/story/highlight features.
 *
 * It relies on the browser cookies stored by InstagramLoginActivity. No credentials are
 * stored by this class; it only forwards the existing session cookie.
 */
public final class InstagramApi {

    public static final String BASE_URL = "https://www.instagram.com";
    public static final String WEB_APP_ID = "936619743392459";

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();

    private InstagramApi() {}

    public static class Result {
        public int code = -1;
        public String body;
        public String finalUrl;
        public String error;
        public boolean networkError;

        public boolean isSuccessful() {
            return code >= 200 && code < 300 && body != null && !body.isEmpty();
        }

        public boolean isRateLimited() {
            return code == 429;
        }

        public boolean isLoginRequired() {
            if (code == 401 || code == 403) return true;
            if (body == null) return false;
            String lower = body.toLowerCase();
            return lower.contains("login_required")
                    || lower.contains("\"require_login\":true")
                    || lower.contains("/accounts/login/")
                    || (lower.contains("checkpoint") && lower.contains("login"));
        }
    }

    public static String cookies() {
        try {
            return CookieManager.getInstance().getCookie(BASE_URL);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean hasSession() {
        String cookie = cookies();
        return cookie != null && cookie.contains("sessionid=");
    }

    public static String cookieValue(String cookieHeader, String name) {
        if (cookieHeader == null || name == null) return null;
        String[] parts = cookieHeader.split(";");
        for (String part : parts) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq > 0 && trimmed.substring(0, eq).trim().equals(name)) {
                return trimmed.substring(eq + 1).trim();
            }
        }
        return null;
    }

    /**
     * Fetches an HTML page using the stored session (when present).
     */
    public static Result getHtml(String url) {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("User-Agent", MediaResolver.DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Site", "none")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Dest", "document");

        String cookie = cookies();
        if (cookie != null && !cookie.isEmpty()) {
            builder.header("Cookie", cookie);
        }
        return execute(builder.build());
    }

    /**
     * Fetches an Instagram JSON endpoint with the web app headers.
     */
    public static Result getJson(String url) {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("User-Agent", MediaResolver.DESKTOP_UA)
                .header("Accept", "*/*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("X-IG-App-ID", WEB_APP_ID)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", BASE_URL + "/")
                .header("Sec-Fetch-Site", "same-origin")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Dest", "empty");

        String cookie = cookies();
        if (cookie != null && !cookie.isEmpty()) {
            builder.header("Cookie", cookie);
            String csrf = cookieValue(cookie, "csrftoken");
            if (csrf != null && !csrf.isEmpty()) {
                builder.header("X-CSRFToken", csrf);
            }
        } else {
            // Anonymous web requests normally carry this claim; some Instagram
            // deployments reject requests without it.
            builder.header("X-IG-WWW-Claim", "0");
        }
        return execute(builder.build());
    }

    public static JSONObject getJsonObject(String url) {
        Result result = getJson(url);
        if (!result.isSuccessful()) return null;
        return parseJson(result.body);
    }

    public static JSONObject parseJson(String body) {
        if (body == null) return null;
        String clean = body.trim();
        if (clean.startsWith("for (;;);")) {
            clean = clean.substring(9).trim();
        }
        try {
            return new JSONObject(clean);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception ignored) {
            return value;
        }
    }

    public static String withQuery(String baseUrl, String name, String value) {
        HttpUrl parsed = HttpUrl.parse(baseUrl);
        if (parsed == null) return baseUrl;
        return parsed.newBuilder().addQueryParameter(name, value).build().toString();
    }

    private static Result execute(Request request) {
        Result result = new Result();
        try (Response response = CLIENT.newCall(request).execute()) {
            result.code = response.code();
            result.finalUrl = response.request().url().toString();
            ResponseBody body = response.body();
            result.body = body != null ? body.string() : "";
        } catch (IOException e) {
            result.networkError = true;
            result.error = e.getMessage();
        } catch (Exception e) {
            result.error = e.getMessage();
        }
        return result;
    }
}
