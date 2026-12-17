package com.instando;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MediaResolver {

    public enum Status {
        SUCCESS,
        UNSUPPORTED,
        PRIVATE_OR_RESTRICTED,
        RATE_LIMITED,
        NETWORK_ERROR,
        FAILED
    }

    public static class MediaItem {
        public String downloadUrl;
        public String mediaType; // reel, post, video, image, story, highlight
        public String mimeType;
        public String suggestedFilename;
        public String thumbnailUrl;
        public String username;
        public String shortcode;
        public int index;
        public int total;
    }

    public static class MediaResult {
        public Status status = Status.FAILED;
        public String downloadUrl;
        public String mediaType; // "reel", "post", "video", "image"
        public String mimeType;
        public String suggestedFilename;
        public String thumbnailUrl;
        public String errorMessage;
        public boolean isDirect;
        public String username;
        public String shortcode;
        public boolean partial;
        public boolean hasCarousel;
        public boolean loginRequired;
        public boolean transientError;
        public final List<MediaItem> items = new ArrayList<>();
    }

    private static final Pattern URL_PATTERN = Pattern.compile("(https?://[^\\s<>\"'{}|\\\\^`]+)", Pattern.CASE_INSENSITIVE);
    // Matches /p/CODE, /reel/CODE and also /<username>/reel/CODE (shared links
    // sometimes include the author handle in the path).
    private static final Pattern IG_PATTERN = Pattern.compile(
            "https?://(?:www\\.)?instagram\\.com/(?:([A-Za-z0-9._]+)/)?(?:reel|reels|p|tv|share/reel|share/p)/([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DIRECT_MEDIA_PATTERN = Pattern.compile("\\.(mp4|m4v|webm|jpg|jpeg|png|webp)(\\?.*)?$", Pattern.CASE_INSENSITIVE);

    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();

    // Desktop Chrome user-agent ensures Instagram does NOT redirect to the mobile app or mobile login wall
    public static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    public static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    // shortcode -> author username, so filenames always get the "<username>_" prefix.
    private static final Map<String, String> USERNAME_CACHE = new ConcurrentHashMap<>();

    // JavaScript hook injected into the headless WebView to intercept client-side GraphQL and JSON payloads
    private static final String HOOK_SCRIPT =
            "(function() {" +
            "  if (window.__instando_hooked) return;" +
            "  window.__instando_hooked = true;" +
            "  try {" +
            "    var origFetch = window.fetch;" +
            "    if (origFetch) {" +
            "      window.fetch = async function() {" +
            "        var res = await origFetch.apply(this, arguments);" +
            "        try {" +
            "          var clone = res.clone();" +
            "          var text = await clone.text();" +
            "          if (text.indexOf('video_versions') !== -1 || text.indexOf('video_url') !== -1 || text.indexOf('cdninstagram') !== -1) {" +
            "            var m = text.match(/https?:\\\\/\\\\/[^\"'\\s]*?(?:cdninstagram|fbcdn)[^\"'\\s]*?\\.mp4[^\"'\\s]*/);" +
            "            if (m) {" +
            "              var clean = m[0].replace(/\\\\u0026/g, '&').replace(/\\\\\\//g, '/');" +
            "              console.log('INSTANDO_V:' + clean);" +
            "            }" +
            "            var m2 = text.match(/\"video_url\"\\s*:\\s*\"([^\"]+)\"/);" +
            "            if (m2) {" +
            "              var clean2 = m2[1].replace(/\\\\u0026/g, '&').replace(/\\\\\\//g, '/');" +
            "              console.log('INSTANDO_V:' + clean2);" +
            "            }" +
            "          }" +
            "        } catch(e) {}" +
            "        return res;" +
            "      };" +
            "    }" +
            "  } catch(e) {}" +
            "})();";

    // Periodic DOM inspector to trigger playback, click unmute/play, and extract video sources
    private static final String EXTRACT_DOM_SCRIPT =
            "(function() {" +
            "  try {" +
            "    var v = document.querySelector('video');" +
            "    if (v) {" +
            "      try { v.muted = true; v.play(); } catch(e) {}" +
            "      if (v.src && v.src.indexOf('http') === 0) return 'V:' + v.src;" +
            "      if (v.currentSrc && v.currentSrc.indexOf('http') === 0) return 'V:' + v.currentSrc;" +
            "    }" +
            "    var src = document.querySelector('video source');" +
            "    if (src && src.src && src.src.indexOf('http') === 0) return 'V:' + src.src;" +
            "    var btns = document.querySelectorAll('button, [role=\"button\"], svg');" +
            "    for (var i = 0; i < btns.length; i++) {" +
            "      var aria = (btns[i].getAttribute('aria-label') || '').toLowerCase();" +
            "      if (aria.indexOf('play') !== -1 || aria.indexOf('unmute') !== -1) {" +
            "        try { btns[i].click(); } catch(e) {}" +
            "      }" +
            "    }" +
            "    var metaV = document.querySelector('meta[property=\"og:video\"], meta[property=\"og:video:secure_url\"]');" +
            "    if (metaV && metaV.content) return 'V:' + metaV.content;" +
            "    function scoreUrl(u) {" +
            "      var score = 0;" +
            "      var m = /[?&]stp=([^&#]+)/.exec(u);" +
            "      if (m) {" +
            "        var v = m[1];" +
            "        if (v.indexOf('c') === 0 || v.indexOf('_s') !== -1 || v.indexOf('s') === 0) score = -5000000;" +
            "        else if (v.indexOf('_p') !== -1 || v.indexOf('p') === 0) score = 1000000;" +
            "        else score = 3000000;" +
            "      } else {" +
            "        if (/\\/s\\d{1,5}x\\d{1,5}\\//.test(u)) score = -5000000;" +
            "        else if (/\\/p\\d{1,5}x\\d{1,5}\\//.test(u)) score = 1000000;" +
            "        else score = 3000000;" +
            "      }" +
            "      var dm = /[_\\/]([sp])(\\d{1,5})x(\\d{1,5})/.exec(u);" +
            "      if (dm) score += Math.min(parseInt(dm[2], 10), parseInt(dm[3], 10));" +
            "      return score;" +
            "    }" +
            "    var best = null, bestScore = -1e15;" +
            "    var imgs = document.querySelectorAll('img');" +
            "    for (var k = 0; k < imgs.length; k++) {" +
            "      var src = imgs[k].currentSrc || imgs[k].src || imgs[k].getAttribute('src') || '';" +
            "      if (!src || src.indexOf('http') !== 0) continue;" +
            "      if (src.indexOf('static.cdninstagram.com') !== -1 || src.indexOf('rsrc.php') !== -1) continue;" +
            "      if (src.indexOf('cdninstagram') === -1 && src.indexOf('fbcdn') === -1) continue;" +
            "      var sc = scoreUrl(src);" +
            "      var cls = String(imgs[k].className || '');" +
            "      if (cls.indexOf('EmbeddedMediaImage') !== -1) sc += 500000;" +
            "      if (sc > bestScore) { bestScore = sc; best = src; }" +
            "    }" +
            "    var metaI = document.querySelector('meta[property=\"og:image\"]');" +
            "    if (metaI && metaI.content && metaI.content.indexOf('static.cdninstagram.com') === -1) {" +
            "      var ms = scoreUrl(metaI.content);" +
            "      if (!best || ms > bestScore) { best = metaI.content; bestScore = ms; }" +
            "    }" +
            "    if (best) return 'I:' + best;" +
            "  } catch(e) {}" +
            "  return null;" +
            "})()";

    /**
     * Extracts the first URL from shared text (stripping surrounding caption text).
     */
    public static String extractUrl(String text) {
        if (text == null) return null;
        Matcher matcher = URL_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return null;
    }

    /**
     * Cleans tracking parameters (e.g. ?igsh=..., utm_source=...)
     */
    public static String normalizeUrl(String url) {
        if (url == null) return null;
        String clean = url.trim();
        if (clean.contains("instagram.com")) {
            int qIndex = clean.indexOf('?');
            if (qIndex != -1) {
                clean = clean.substring(0, qIndex);
            }
            if (clean.endsWith("/")) {
                clean = clean.substring(0, clean.length() - 1);
            }
        }
        return clean;
    }

    /**
     * Backward compatible resolve without context.
     */
    public static MediaResult resolve(String rawUrl) {
        return resolve(rawUrl, null);
    }

    /**
     * Multi-tier Zero-Login Media Resolver:
     * 1. Direct media URL check.
     * 2. Authenticated API query (if Instagram session cookie is already stored).
     * 3. Zero-login direct HTML/Embed scraper with Desktop UA and expanded regexes.
     * 4. Native Android Headless Chromium WebView Sniffer (zero-login on-device browser rendering).
     */
    public static MediaResult resolve(String rawUrl, Context context) {
        MediaResult result = new MediaResult();
        String extracted = extractUrl(rawUrl);
        if (extracted == null) {
            result.status = Status.UNSUPPORTED;
            result.errorMessage = "No valid URL found in the input.";
            return result;
        }

        String normalized = normalizeUrl(extracted);

        // 1. Check if it's already a direct media link
        Matcher directMatcher = DIRECT_MEDIA_PATTERN.matcher(normalized);
        if (directMatcher.find()) {
            String ext = directMatcher.group(1).toLowerCase();
            boolean isVideo = ext.equals("mp4") || ext.equals("m4v") || ext.equals("webm");

            String directUrl = isVideo ? cleanCdnVideoUrl(normalized) : cleanCdnImageUrl(normalized);

            result.status = Status.SUCCESS;
            result.downloadUrl = directUrl;
            result.mediaType = isVideo ? "video" : "image";
            result.mimeType = isVideo ? "video/mp4" : "image/jpeg";
            result.suggestedFilename = "instando_" + System.currentTimeMillis() + "." + (isVideo ? "mp4" : "jpg");
            result.thumbnailUrl = isVideo ? null : directUrl;
            result.isDirect = true;

            MediaItem item = new MediaItem();
            item.downloadUrl = directUrl;
            item.mediaType = result.mediaType;
            item.mimeType = result.mimeType;
            item.suggestedFilename = result.suggestedFilename;
            item.thumbnailUrl = result.thumbnailUrl;
            item.index = 1;
            item.total = 1;
            result.items.add(item);
            return result;
        }

        // 2. Validate Instagram URL
        Matcher igMatcher = IG_PATTERN.matcher(normalized);
        if (!igMatcher.find()) {
            result.status = Status.UNSUPPORTED;
            result.errorMessage = "Unsupported link. Please share a public Instagram Reel or Post.";
            return result;
        }

        String shortcode = igMatcher.group(2);
        String urlUsername = sanitizePathUsername(igMatcher.group(1));
        if (urlUsername != null) {
            USERNAME_CACHE.put(shortcode, urlUsername);
        }
        boolean isReel = normalized.contains("/reel");
        result.mediaType = isReel ? "reel" : "post";
        result.isDirect = false;

        // Retrieve stored Instagram session cookies if user previously connected their account
        String cookies = null;
        try {
            cookies = CookieManager.getInstance().getCookie("https://www.instagram.com");
        } catch (Exception ignored) {}

        boolean hasSession = cookies != null && cookies.contains("sessionid");

        // --- LAYER 1: Authenticated API query (if user optionally connected account) ---
        if (hasSession) {
            MediaResult authResult = resolveViaAuthenticatedApi(shortcode, normalized, isReel, cookies);
            if (authResult.status == Status.SUCCESS && !authResult.items.isEmpty()) {
                return finalizeResult(authResult, shortcode, cookies, normalized);
            }
        }

        // --- LAYER 2: Zero-Login Scraper (Desktop UA + Embed + Regex) ---
        // Direct Instagram CDN URLs are preferred over the public gateway because
        // the gateway proxies every slide through its own server and adds several
        // seconds of latency per photo (especially slow for carousels).
        MediaResult scraperResult = resolveViaScraper(normalized, shortcode, isReel, cookies);
        boolean scraperComplete = scraperResult.status == Status.SUCCESS
                && !scraperResult.items.isEmpty()
                && !(scraperResult.hasCarousel && scraperResult.items.size() <= 1);
        if (scraperComplete) {
            return finalizeResult(scraperResult, shortcode, cookies, normalized);
        }

        // --- LAYER 3: Zero-Login Public Gateway (SaveInsta fallback) ---
        MediaResult gatewayResult = resolveViaSaveInsta(normalized, shortcode, isReel);
        if (gatewayResult.status == Status.SUCCESS && !gatewayResult.items.isEmpty()) {
            return finalizeResult(gatewayResult, shortcode, cookies, normalized);
        }

        // --- LAYER 4: Native Android Headless Chromium WebView Sniffer ---
        if (context != null) {
            MediaResult webViewResult = resolveViaHeadlessWebView(normalized, shortcode, isReel, context);
            if (webViewResult.status == Status.SUCCESS && !webViewResult.items.isEmpty()) {
                return finalizeResult(webViewResult, shortcode, cookies, normalized);
            }
        }

        // If the scraper found at least one direct item (e.g. an incomplete
        // carousel) and every other layer failed, use what we have.
        if (scraperResult.status == Status.SUCCESS && !scraperResult.items.isEmpty()) {
            return finalizeResult(scraperResult, shortcode, cookies, normalized);
        }

        // --- Failure reporting with actionable guidance ---
        result.status = Status.FAILED;
        result.shortcode = shortcode;
        result.loginRequired = !hasSession;
        if (!hasSession) {
            result.errorMessage = "Could not extract media stream. Please verify that this Reel or Post is public.";
        } else {
            result.errorMessage = "Could not extract media stream. The post may be restricted or deleted.";
        }
        return result;
    }

    /**
     * Resolves a post directly through the public gateway. Used when a direct
     * CDN URL was rejected (expired/blocked) and a fresh gateway link is needed.
     */
    public static MediaResult resolveViaGatewayOnly(String rawUrl) {
        MediaResult result = new MediaResult();
        result.status = Status.FAILED;
        try {
            String extracted = extractUrl(rawUrl);
            if (extracted == null) return result;
            String normalized = normalizeUrl(extracted);
            Matcher igMatcher = IG_PATTERN.matcher(normalized);
            if (!igMatcher.find()) return result;

            String shortcode = igMatcher.group(2);
            boolean isReel = normalized.contains("/reel");
            String cookies = null;
            try {
                cookies = CookieManager.getInstance().getCookie("https://www.instagram.com");
            } catch (Exception ignored) {}

            MediaResult gateway = resolveViaSaveInsta(normalized, shortcode, isReel);
            if (gateway.status == Status.SUCCESS && !gateway.items.isEmpty()) {
                return finalizeResult(gateway, shortcode, cookies, normalized);
            }
        } catch (Exception ignored) {}
        return result;
    }

    /**
     * Resolves a single Instagram post URL (share intent / manual input).
     */
    public static MediaResult resolvePost(String rawUrl, Context context) {
        return resolve(rawUrl, context);
    }

    /**
     * Adds the username to the result (when missing) and applies consistent filenames.
     */
    private static MediaResult finalizeResult(MediaResult result, String shortcode, String cookies, String normalizedUrl) {
        if (result.shortcode == null) result.shortcode = shortcode;
        if (result.username == null || result.username.isEmpty()) {
            result.username = fetchUsername(shortcode, cookies, normalizedUrl);
        }

        renameItems(result, shortcode);

        MediaItem first = result.items.isEmpty() ? null : result.items.get(0);
        if (first != null) {
            result.downloadUrl = first.downloadUrl;
            result.mediaType = result.mediaType != null ? result.mediaType : first.mediaType;
            result.mimeType = first.mimeType;
            result.suggestedFilename = first.suggestedFilename;
            result.thumbnailUrl = first.thumbnailUrl;
        }
        return result;
    }

    private static void renameItems(MediaResult result, String shortcode) {
        int total = result.items.size();
        for (int i = 0; i < total; i++) {
            MediaItem item = result.items.get(i);
            if (item.shortcode == null) item.shortcode = shortcode;
            item.index = i + 1;
            item.total = total;
            if (item.mediaType == null) item.mediaType = result.mediaType;

            boolean isVideo = item.mimeType != null && item.mimeType.toLowerCase(Locale.US).contains("video");
            String extension = FileNames.extensionFor(item.mimeType, isVideo);
            item.suggestedFilename = FileNames.mediaName(
                    result.username,
                    item.shortcode,
                    item.index,
                    total,
                    extension
            );
        }
    }

    /**
     * Best-effort username lookup. Instagram's oEmbed endpoint still works
     * anonymously even when profile/post pages are login-walled, so it is the
     * primary source; the embed page and public HTML are fallbacks.
     */
    private static String fetchUsername(String shortcode, String cookies, String normalizedUrl) {
        if (shortcode == null) return null;

        String cached = USERNAME_CACHE.get(shortcode);
        if (cached != null) return cached;

        String username = fetchUsernameFromOembed(shortcode);
        if (username == null) {
            username = fetchUsernameFromHtml(shortcode, cookies, normalizedUrl);
        }
        if (username != null) {
            USERNAME_CACHE.put(shortcode, username);
        }
        return username;
    }

    private static final Set<String> RESERVED_HANDLES = new HashSet<>(Arrays.asList(
            "p", "reel", "reels", "tv", "share", "explore", "stories", "accounts",
            "direct", "about", "legal", "developer", "api", "graphql", "emails",
            "challenge", "directory", "web", "session", "static", "video", "download",
            "en", "www", "instagram", "saveinsta"
    ));

    private static boolean isLikelyUsername(String candidate) {
        if (candidate == null) return false;
        String clean = candidate.trim();
        if (clean.startsWith("@")) clean = clean.substring(1);
        if (clean.length() < 2 || clean.length() > 30) return false;
        if (!clean.matches("[A-Za-z0-9._]+")) return false;
        if (clean.startsWith(".") || clean.endsWith(".")) return false;
        return !RESERVED_HANDLES.contains(clean.toLowerCase(Locale.US));
    }

    private static String sanitizePathUsername(String candidate) {
        return isLikelyUsername(candidate) ? candidate.trim().replaceFirst("^@", "") : null;
    }

    /**
     * SaveInsta's response HTML often embeds the author handle in a profile
     * link, @mention or caption metadata. Extract it so the filename does not
     * fall back to "instagram_".
     */
    private static String usernameFromGatewayHtml(String html) {
        if (html == null || html.isEmpty()) return null;

        String direct = InstagramParser.usernameFromHtml(html);
        if (direct != null && isLikelyUsername(direct)) return direct;

        Matcher mAt = Pattern.compile("(?<![A-Za-z0-9._])@([A-Za-z0-9._]{2,30})").matcher(html);
        while (mAt.find()) {
            if (isLikelyUsername(mAt.group(1))) return mAt.group(1);
        }

        Matcher mProfile = Pattern.compile("instagram\\.com/([A-Za-z0-9._]{2,30})/?[\"'\\s<]").matcher(html);
        while (mProfile.find()) {
            if (isLikelyUsername(mProfile.group(1))) return mProfile.group(1);
        }
        return null;
    }

    private static String fetchUsernameFromOembed(String shortcode) {
        String[] postUrls = new String[] {
                "https://www.instagram.com/reel/" + shortcode + "/",
                "https://www.instagram.com/p/" + shortcode + "/"
        };
        for (String postUrl : postUrls) {
            try {
                String oembedUrl = "https://www.instagram.com/api/v1/oembed/?url="
                        + URLEncoder.encode(postUrl, "UTF-8");
                Request request = new Request.Builder()
                        .url(oembedUrl)
                        .header("User-Agent", DESKTOP_UA)
                        .header("Accept", "*/*")
                        .build();
                try (Response response = HTTP_CLIENT.newCall(request).execute()) {
                    if (!response.isSuccessful() || response.body() == null) continue;
                    JSONObject object = new JSONObject(response.body().string());
                    String authorUrl = InstagramParser.str(object, "author_url");
                    if (authorUrl != null) {
                        Matcher matcher = Pattern.compile("instagram\\.com/([A-Za-z0-9._]+)").matcher(authorUrl);
                        if (matcher.find() && isLikelyUsername(matcher.group(1))) return matcher.group(1);
                    }
                    String author = InstagramParser.str(object, "author_name");
                    if (author != null && isLikelyUsername(author)) return author;
                    String title = InstagramParser.str(object, "title");
                    if (title != null) {
                        Matcher titleMatcher = Pattern.compile("^\\s*([A-Za-z0-9._]{2,30})\\s+on Instagram").matcher(title);
                        if (titleMatcher.find() && isLikelyUsername(titleMatcher.group(1))) {
                            return titleMatcher.group(1);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static String fetchUsernameFromHtml(String shortcode, String cookies, String normalizedUrl) {
        String[] urls = new String[] {
                "https://www.instagram.com/p/" + shortcode + "/embed/captioned/",
                "https://www.instagram.com/reel/" + shortcode + "/embed/captioned/",
                "https://www.instagram.com/p/" + shortcode + "/",
                normalizedUrl
        };
        for (String url : urls) {
            if (url == null) continue;
            try {
                Request.Builder builder = new Request.Builder()
                        .url(url)
                        .header("User-Agent", DESKTOP_UA)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "en-US,en;q=0.9");
                if (cookies != null && !cookies.isEmpty()) {
                    builder.header("Cookie", cookies);
                }
                try (Response response = HTTP_CLIENT.newCall(builder.build()).execute()) {
                    if (!response.isSuccessful() || response.body() == null) continue;
                    String html = response.body().string();
                    String username = InstagramParser.usernameFromHtml(html);
                    if (username != null && isLikelyUsername(username)) return username;
                    username = usernameFromGatewayHtml(html);
                    if (username != null) return username;
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * Layer 1: Authenticated Instagram web API query with session cookies.
     */
    private static MediaResult resolveViaAuthenticatedApi(String shortcode, String normalizedUrl, boolean isReel, String cookies) {
        MediaResult result = new MediaResult();
        result.mediaType = isReel ? "reel" : "post";

        String apiUrl = "https://www.instagram.com/p/" + shortcode + "/?__a=1&__d=dis";

        Request request = new Request.Builder()
                .url(apiUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "*/*")
                .header("X-IG-App-ID", "936619743392459")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Cookie", cookies)
                .header("Referer", normalizedUrl)
                .build();

        try (Response response = HTTP_CLIENT.newCall(request).execute()) {
            if (response.isSuccessful() && response.body() != null) {
                String bodyStr = response.body().string();
                if (bodyStr.startsWith("for (;;);")) {
                    bodyStr = bodyStr.substring(9).trim();
                }

                JSONObject root = new JSONObject(bodyStr);
                JSONObject mediaObj = null;

                if (root.has("graphql") && root.getJSONObject("graphql").has("shortcode_media")) {
                    mediaObj = root.getJSONObject("graphql").getJSONObject("shortcode_media");
                } else if (root.has("items")) {
                    JSONArray items = root.getJSONArray("items");
                    if (items.length() > 0) {
                        mediaObj = items.getJSONObject(0);
                    }
                }

                if (mediaObj != null) {
                    return parseInstagramMediaJson(mediaObj, shortcode, isReel);
                }
            }
        } catch (Exception ignored) {}

        result.status = Status.FAILED;
        return result;
    }

    /**
     * Layer 2: Zero-Login Public Gateway (SaveInsta).
     * Resolves public Instagram Reels and Posts without requiring user login.
     */
    private static MediaResult resolveViaSaveInsta(String igUrl, String shortcode, boolean isReel) {
        MediaResult result = new MediaResult();
        result.mediaType = isReel ? "reel" : "post";

        String targetUrl = igUrl.endsWith("/") ? igUrl : (igUrl + "/");

        try {
            // Step 1: Fetch tokens from SaveInsta page
            Request pageReq = new Request.Builder()
                    .url("https://saveinsta.to/en1/video")
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .build();

            String kExp = null;
            String kToken = null;
            try (Response pageRes = HTTP_CLIENT.newCall(pageReq).execute()) {
                if (!pageRes.isSuccessful() || pageRes.body() == null) {
                    result.status = Status.FAILED;
                    return result;
                }
                String pageHtml = pageRes.body().string();
                Matcher mExp = Pattern.compile("k_exp\\s*=\\s*\"([^\"]+)\"").matcher(pageHtml);
                Matcher mTok = Pattern.compile("k_token\\s*=\\s*\"([^\"]+)\"").matcher(pageHtml);
                if (mExp.find()) kExp = mExp.group(1);
                if (mTok.find()) kToken = mTok.group(1);
            }

            if (kExp == null || kToken == null) {
                result.status = Status.FAILED;
                return result;
            }

            // Step 2: Obtain verification token via /api/userverify
            RequestBody verifyBody = new FormBody.Builder()
                    .add("url", targetUrl)
                    .build();
            Request verifyReq = new Request.Builder()
                    .url("https://saveinsta.to/api/userverify")
                    .post(verifyBody)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Origin", "https://saveinsta.to")
                    .header("Referer", "https://saveinsta.to/en1/video")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .build();

            String cfToken = "";
            try (Response verifyRes = HTTP_CLIENT.newCall(verifyReq).execute()) {
                if (verifyRes.isSuccessful() && verifyRes.body() != null) {
                    JSONObject vj = new JSONObject(verifyRes.body().string());
                    cfToken = vj.optString("token", "");
                }
            }

            if (cfToken.isEmpty()) {
                result.status = Status.FAILED;
                return result;
            }

            // Step 3: Query /api/ajaxSearch
            RequestBody searchBody = new FormBody.Builder()
                    .add("k_exp", kExp)
                    .add("k_token", kToken)
                    .add("q", targetUrl)
                    .add("t", "media")
                    .add("lang", "en")
                    .add("v", "v2")
                    .add("cftoken", cfToken)
                    .build();

            Request searchReq = new Request.Builder()
                    .url("https://saveinsta.to/api/ajaxSearch")
                    .post(searchBody)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Origin", "https://saveinsta.to")
                    .header("Referer", "https://saveinsta.to/en1/video")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .build();

            try (Response searchRes = HTTP_CLIENT.newCall(searchReq).execute()) {
                if (!searchRes.isSuccessful() || searchRes.body() == null) {
                    result.status = Status.FAILED;
                    return result;
                }
                JSONObject sj = new JSONObject(searchRes.body().string());
                if (!"ok".equalsIgnoreCase(sj.optString("status"))) {
                    result.status = Status.FAILED;
                    return result;
                }

                String html = sj.optString("data", "");
                if (html.isEmpty()) {
                    result.status = Status.FAILED;
                    return result;
                }

                // Extract thumbnail
                String thumbUrl = null;
                Matcher mThumb = Pattern.compile("<img[^>]+src=\"(https?://[^\"]+)\"").matcher(html);
                if (mThumb.find()) {
                    thumbUrl = decodeHtml(mThumb.group(1));
                }

                List<MediaItem> found = new ArrayList<>();
                Set<String> seen = new HashSet<>();

                // Collect every explicit download link regardless of attribute
                // order (href may come before or after title/class).
                Matcher mAnchor = Pattern.compile("<a\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
                while (mAnchor.find()) {
                    String tag = mAnchor.group();
                    String href = extractAttribute(tag, "href");
                    if (href == null) continue;
                    href = decodeHtml(href.trim());
                    if (!href.startsWith("http://") && !href.startsWith("https://")) continue;

                    String title = extractAttribute(tag, "title");
                    String titleLower = title != null ? title.toLowerCase(Locale.US) : "";
                    if (titleLower.contains("download")) {
                        boolean isVideo = titleLower.contains("video");
                        if (isVideo) {
                            addFoundItem(found, seen, href, true, isReel, thumbUrl);
                        } else if (titleLower.contains("image") || titleLower.contains("photo") || titleLower.contains("picture")) {
                            addFoundItem(found, seen, href, false, isReel, thumbUrl != null ? thumbUrl : href);
                        }
                    }
                }

                // Fallback: photo quality <select> groups. Each slide exposes
                // every rendition (original, square crops, 150x150); choose only
                // the highest-quality option per group.
                if (found.isEmpty()) {
                    Matcher mSelect = Pattern.compile("<select\\b[^>]*>([\\s\\S]*?)</select>", Pattern.CASE_INSENSITIVE).matcher(html);
                    while (mSelect.find()) {
                        String block = mSelect.group(1);
                        Matcher mOption = Pattern.compile("<option\\b([^>]*)>([\\s\\S]*?)</option>", Pattern.CASE_INSENSITIVE).matcher(block);
                        String bestUrl = null;
                        long bestScore = Long.MIN_VALUE;
                        while (mOption.find()) {
                            String value = extractAttribute(mOption.group(1), "value");
                            if (value == null) continue;
                            value = decodeHtml(value.trim());
                            if (!value.startsWith("http://") && !value.startsWith("https://")) continue;
                            String label = mOption.group(2).replaceAll("<[^>]+>", " ").trim();
                            long score = optionQualityScore(label, value);
                            if (score > bestScore) {
                                bestScore = score;
                                bestUrl = value;
                            }
                        }
                        if (bestUrl != null) {
                            addFoundItem(found, seen, bestUrl, false, isReel, thumbUrl != null ? thumbUrl : bestUrl);
                        }
                    }
                }

                // Fallback: any snapcdn download link.
                if (found.isEmpty()) {
                    Matcher mSnap = Pattern.compile("<a\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
                    while (mSnap.find()) {
                        String tag = mSnap.group();
                        String href = extractAttribute(tag, "href");
                        if (href == null) continue;
                        href = decodeHtml(href.trim());
                        if (!href.contains("dl.snapcdn.app/")) continue;
                        String title = extractAttribute(tag, "title");
                        String titleLower = title != null ? title.toLowerCase(Locale.US) : "";
                        boolean hasVideo = titleLower.contains("video") || (isReel && !titleLower.contains("image") && !titleLower.contains("photo"));
                        addFoundItem(found, seen, href, hasVideo, isReel, thumbUrl);
                    }
                }

                if (!found.isEmpty()) {
                    result.status = Status.SUCCESS;
                    result.mediaType = isReel ? "reel" : "post";
                    result.shortcode = shortcode;
                    String gatewayUser = usernameFromGatewayHtml(html);
                    if (gatewayUser != null) result.username = gatewayUser;
                    result.items.addAll(found);
                    return result;
                }
            }
        } catch (Exception ignored) {}

        result.status = Status.FAILED;
        return result;
    }

    /**
     * Layer 3: Parses direct HTML and embed pages with Desktop UA.
     */
    private static MediaResult resolveViaScraper(String igUrl, String shortcode, boolean isReel, String cookies) {
        MediaResult result = new MediaResult();
        result.mediaType = isReel ? "reel" : "post";

        // Try both direct page and embed URL
        String[] targetUrls = new String[] {
                "https://www.instagram.com/p/" + shortcode + "/embed/captioned/",
                igUrl
        };

        for (String urlToFetch : targetUrls) {
            Request.Builder reqBuilder = new Request.Builder()
                    .url(urlToFetch)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Sec-Fetch-Site", "none")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Dest", "document");

            if (cookies != null && !cookies.isEmpty()) {
                reqBuilder.header("Cookie", cookies);
            }

            try (Response response = HTTP_CLIENT.newCall(reqBuilder.build()).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    continue;
                }

                String html = response.body().string();
                if (html.isEmpty()) {
                    continue;
                }

                // 0. Full carousel JSON embedded in the page / embed payload.
                //    Use the parsed node for every post (single photos included)
                //    so we keep the original-aspect display_url instead of the
                //    square og:image fallback. Reels stay on the video paths below.
                List<MediaItem> carouselItems = InstagramParser.parseHtmlCarousel(html, shortcode, isReel ? "reel" : "post");
                boolean htmlHasCarousel = looksLikeCarouselHtml(html);
                if (!carouselItems.isEmpty() && (!isReel || carouselItems.size() > 1)) {
                    boolean incompleteCarousel = htmlHasCarousel && carouselItems.size() <= 1;
                    if (!incompleteCarousel) {
                        result.status = Status.SUCCESS;
                        result.mediaType = isReel ? "reel" : "post";
                        result.shortcode = shortcode;
                        result.username = InstagramParser.usernameFromHtml(html);
                        result.hasCarousel = carouselItems.size() > 1 || htmlHasCarousel;
                        result.items.addAll(carouselItems);
                        return result;
                    }

                    // The page advertises a carousel but we only extracted one
                    // slide from this URL. Keep it as a fallback and try the next
                    // target URL (full post page) before falling back to gateway.
                    if (result.status != Status.SUCCESS) {
                        result.status = Status.SUCCESS;
                        result.mediaType = isReel ? "reel" : "post";
                        result.shortcode = shortcode;
                        result.username = InstagramParser.usernameFromHtml(html);
                        result.hasCarousel = true;
                        result.items.addAll(carouselItems);
                    }
                    continue;
                }

                if (result.username == null) {
                    result.username = InstagramParser.usernameFromHtml(html);
                }

                // 1. Check for video_versions JSON array
                Pattern pVideoVersions = Pattern.compile("\"video_versions\"\\s*:\\s*\\[\\s*\\{[^}]*?\"url\"\\s*:\\s*\"([^\"]+)\"");
                Matcher mVideoVersions = pVideoVersions.matcher(html);
                if (mVideoVersions.find()) {
                    String videoUrl = cleanCdnVideoUrl(unescapeJsonUrl(mVideoVersions.group(1)));
                    return createScraperResult(videoUrl, shortcode, true, isReel, extractMetaTag(html, "og:image"), html);
                }

                // 2. Check for "video_url" key
                Pattern pVideoUrl = Pattern.compile("\"video_url\"\\s*:\\s*\"([^\"]+)\"");
                Matcher mVideoUrl = pVideoUrl.matcher(html);
                if (mVideoUrl.find()) {
                    String videoUrl = cleanCdnVideoUrl(unescapeJsonUrl(mVideoUrl.group(1)));
                    return createScraperResult(videoUrl, shortcode, true, isReel, extractMetaTag(html, "og:image"), html);
                }

                // 3. Direct CDN mp4 regex
                Pattern pMp4 = Pattern.compile("(https?:\\\\?/\\\\?/[^\"'\\s]*?(?:cdninstagram|fbcdn)[^\"'\\s]*?\\.mp4[^\"'\\s]*)");
                Matcher mMp4 = pMp4.matcher(html);
                if (mMp4.find()) {
                    String videoUrl = cleanCdnVideoUrl(unescapeJsonUrl(mMp4.group(1)));
                    return createScraperResult(videoUrl, shortcode, true, isReel, extractMetaTag(html, "og:image"), html);
                }

                // 4. OpenGraph video tag
                String ogVideo = extractMetaTag(html, "og:video");
                if (ogVideo == null) ogVideo = extractMetaTag(html, "og:video:secure_url");
                String ogImage = extractMetaTag(html, "og:image");

                if (ogVideo != null && !ogVideo.isEmpty()) {
                    return createScraperResult(cleanCdnVideoUrl(decodeHtml(ogVideo)), shortcode, true, isReel, ogImage, html);
                }

                // 5. Embedded JSON display_url (original, uncropped photo)
                if (!isReel) {
                    Matcher mDisplayUrl = Pattern.compile("\"display_url\"\\s*:\\s*\"([^\"]+)\"").matcher(html);
                    if (mDisplayUrl.find()) {
                        String img = decodeHtml(unescapeJsonUrl(mDisplayUrl.group(1)));
                        if (img != null && !img.isEmpty() && !img.contains("static.cdninstagram.com")) {
                            return createScraperResult(img, shortcode, false, false, ogImage, html);
                        }
                    }
                }

                // 6. OpenGraph image (if photo post). og:image is usually a
                //    cropped 640x640 rendition; only accept it when it looks
                //    like a full/proportional image, otherwise let the gateway
                //    or WebView layers obtain the original.
                if (!isReel && ogImage != null && !ogImage.isEmpty() && !ogImage.contains("static.cdninstagram.com")) {
                    String decodedOg = decodeHtml(ogImage);
                    if (!isCroppedOrLowResImage(decodedOg)) {
                        return createScraperResult(decodedOg, shortcode, false, false, ogImage, html);
                    }
                }

                // 6. JSON-LD contentUrl
                Pattern jsonLdVideo = Pattern.compile("\"contentUrl\"\\s*:\\s*\"([^\"]+)\"");
                Matcher mContent = jsonLdVideo.matcher(html);
                if (mContent.find()) {
                    String streamUrl = cleanCdnVideoUrl(unescapeJsonUrl(mContent.group(1)));
                    return createScraperResult(streamUrl, shortcode, true, isReel, ogImage, html);
                }

            } catch (Exception ignored) {}
        }

        result.status = Status.FAILED;
        return result;
    }

    /**
     * Layer 3: Headless Chromium WebView Sniffer.
     * Executes genuine device Chromium with Desktop UA, enabling zero-login playback and sniffing
     * both network streams and client-side GraphQL responses via JavaScript hooks.
     */
    private static MediaResult resolveViaHeadlessWebView(final String url, final String shortcode, final boolean isReel, final Context context) {
        final MediaResult result = new MediaResult();
        result.mediaType = isReel ? "reel" : "post";

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> capturedVideoUrl = new AtomicReference<>(null);
        final AtomicReference<String> capturedImageUrl = new AtomicReference<>(null);
        final AtomicBoolean finished = new AtomicBoolean(false);

        Handler mainHandler = new Handler(Looper.getMainLooper());
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    final WebView webView = new WebView(context.getApplicationContext());
                    // Measure and layout so Chromium calculates viewport and IntersectionObservers
                    webView.layout(0, 0, 1080, 1920);

                    WebSettings settings = webView.getSettings();
                    settings.setJavaScriptEnabled(true);
                    settings.setDomStorageEnabled(true);
                    settings.setDatabaseEnabled(true);
                    settings.setMediaPlaybackRequiresUserGesture(false);
                    settings.setUserAgentString(DESKTOP_UA);
                    settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
                    settings.setCacheMode(WebSettings.LOAD_DEFAULT);

                    // WebChromeClient captures our injected console logs
                    webView.setWebChromeClient(new WebChromeClient() {
                        @Override
                        public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                            if (consoleMessage != null && consoleMessage.message() != null) {
                                String msg = consoleMessage.message();
                                if (msg.startsWith("INSTANDO_V:")) {
                                    String raw = msg.substring(11).trim();
                                    String cleaned = cleanCdnVideoUrl(raw);
                                    if (cleaned != null && !cleaned.isEmpty() && capturedVideoUrl.get() == null) {
                                        capturedVideoUrl.set(cleaned);
                                        finished.set(true);
                                        latch.countDown();
                                        return true;
                                    }
                                } else if (msg.startsWith("INSTANDO_I:")) {
                                    String raw = msg.substring(11).trim();
                                    if (raw != null && !raw.isEmpty() && !raw.contains("static.cdninstagram.com")) {
                                        capturedImageUrl.set(raw);
                                        if (!isReel && capturedVideoUrl.get() == null) {
                                            finished.set(true);
                                            latch.countDown();
                                        }
                                        return true;
                                    }
                                }
                            }
                            return super.onConsoleMessage(consoleMessage);
                        }
                    });

                    webView.setWebViewClient(new WebViewClient() {
                        @Override
                        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                            if (request != null && request.getUrl() != null) {
                                String reqUrl = request.getUrl().toString();
                                if (isMediaStreamUrl(reqUrl) && capturedVideoUrl.get() == null) {
                                    String cleaned = cleanCdnVideoUrl(reqUrl);
                                    capturedVideoUrl.set(cleaned);
                                    finished.set(true);
                                    latch.countDown();
                                } else if (!isReel && isImageUrl(reqUrl)) {
                                    // Keep the best (least cropped / largest) image
                                    // request; the page loads thumbnails first.
                                    String cleanImage = cleanCdnImageUrl(reqUrl);
                                    if (imageQualityScore(cleanImage) > imageQualityScore(capturedImageUrl.get())) {
                                        capturedImageUrl.set(cleanImage);
                                    }
                                    if (imageQualityScore(cleanImage) >= IMAGE_TIER_PROPORTIONAL && !finished.get()) {
                                        finished.set(true);
                                        latch.countDown();
                                    }
                                }
                            }
                            return super.shouldInterceptRequest(view, request);
                        }

                        @Override
                        public void onPageStarted(WebView view, String pageUrl, Bitmap favicon) {
                            super.onPageStarted(view, pageUrl, favicon);
                            view.evaluateJavascript(HOOK_SCRIPT, null);
                        }

                        @Override
                        public void onPageFinished(final WebView view, String pageUrl) {
                            super.onPageFinished(view, pageUrl);
                            view.evaluateJavascript(HOOK_SCRIPT, null);
                            view.evaluateJavascript(EXTRACT_DOM_SCRIPT, new ValueCallback<String>() {
                                @Override
                                public void onReceiveValue(String value) {
                                    handleDomResult(value, isReel, capturedVideoUrl, capturedImageUrl, latch, finished);
                                }
                            });
                        }
                    });

                    // Load Desktop Reel URL (or Post URL)
                    String targetUrl = isReel ? ("https://www.instagram.com/reel/" + shortcode + "/") : ("https://www.instagram.com/p/" + shortcode + "/");
                    webView.loadUrl(targetUrl);

                    // Periodic polling runnable to catch delayed playback and DOM mutations
                    final Runnable poller = new Runnable() {
                        @Override
                        public void run() {
                            if (finished.get() || capturedVideoUrl.get() != null) {
                                return;
                            }
                            try {
                                webView.evaluateJavascript(HOOK_SCRIPT, null);
                                webView.evaluateJavascript(EXTRACT_DOM_SCRIPT, new ValueCallback<String>() {
                                    @Override
                                    public void onReceiveValue(String value) {
                                        handleDomResult(value, isReel, capturedVideoUrl, capturedImageUrl, latch, finished);
                                    }
                                });
                            } catch (Exception ignored) {}

                            if (!finished.get()) {
                                mainHandler.postDelayed(this, 800);
                            }
                        }
                    };
                    mainHandler.postDelayed(poller, 800);

                    // Fallback to embed URL if not captured after 6 seconds
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (!finished.get() && capturedVideoUrl.get() == null) {
                                webView.loadUrl("https://www.instagram.com/p/" + shortcode + "/embed/captioned/");
                            }
                        }
                    }, 6000);

                    // Post a safety cleanup task on the main handler after 14 seconds
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                finished.set(true);
                                webView.stopLoading();
                                webView.destroy();
                            } catch (Exception ignored) {}
                            latch.countDown();
                        }
                    }, 14000);

                } catch (Exception e) {
                    latch.countDown();
                }
            }
        });

        try {
            // Wait up to 14 seconds for zero-login media capture
            latch.await(14, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {}

        String finalVideo = capturedVideoUrl.get();
        if (finalVideo != null && !finalVideo.isEmpty()) {
            return createSuccessResult(finalVideo, shortcode, true, isReel, capturedImageUrl.get());
        }

        String finalImage = cleanCdnImageUrl(capturedImageUrl.get());
        if (!isReel && finalImage != null && !finalImage.isEmpty()) {
            return createSuccessResult(finalImage, shortcode, false, false, finalImage);
        }

        result.status = Status.FAILED;
        return result;
    }

    private static void handleDomResult(String value, boolean isReel, AtomicReference<String> capturedVideoUrl, AtomicReference<String> capturedImageUrl, CountDownLatch latch, AtomicBoolean finished) {
        if (value != null && !value.equals("null") && !value.equals("\"\"") && value.length() > 6) {
            String clean = value.replace("\"", "").trim();
            if (clean.startsWith("V:http")) {
                capturedVideoUrl.set(cleanCdnVideoUrl(clean.substring(2)));
                finished.set(true);
                latch.countDown();
            } else if (clean.startsWith("I:http")) {
                String candidate = cleanCdnImageUrl(clean.substring(2));
                if (imageQualityScore(candidate) > imageQualityScore(capturedImageUrl.get())) {
                    capturedImageUrl.set(candidate);
                }
                if (!isReel && imageQualityScore(candidate) >= IMAGE_TIER_PROPORTIONAL) {
                    finished.set(true);
                    latch.countDown();
                }
            }
        }
    }

    private static boolean isMediaStreamUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        if (lower.contains(".mp4") || lower.contains(".m4v") || lower.contains(".webm")) {
            return true;
        }
        if ((lower.contains("cdninstagram.com") || lower.contains("fbcdn.net")) &&
                (lower.contains("/t50.") || lower.contains("/t16/") || lower.contains("/o1/v/") || lower.contains("/v/t50") || lower.contains("/v/t16") || lower.contains("bytestart="))) {
            return true;
        }
        return false;
    }

    private static boolean isImageUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        if (lower.contains("static.cdninstagram.com") || lower.contains("rsrc.php")) {
            return false;
        }
        if (lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".webp") || lower.contains(".png")) {
            return true;
        }
        return (lower.contains("cdninstagram.com") || lower.contains("fbcdn.net")) &&
                (lower.contains("/e35/") || lower.contains("/e15/") || lower.contains("/t51.")
                        || lower.contains("/s150x150/") || lower.contains("/s240x240/")
                        || lower.contains("/s320x320/") || lower.contains("/s640x640/")
                        || lower.contains("/s1080x1080/") || lower.contains("/p1080x1080/"));
    }

    /**
     * Strips partial-byte range queries (bytestart/byteend) so the direct CDN URL returns the entire video.
     */
    public static String cleanCdnVideoUrl(String url) {
        if (url == null) return null;
        return url.replaceAll("([&?])bytestart=\\d+", "$1")
                .replaceAll("([&?])byteend=\\d+", "$1")
                .replace("?&", "?")
                .replaceAll("&+", "&")
                .replaceAll("[?&]$", "");
    }

    /**
     * Returns a CDN image URL without modifying its signed query/path.
     *
     * Instagram/Facebook CDN URLs are signed: even removing a resize hint such
     * as stp=dst-jpg_e35_tt6 or a /s1080x1080/ path segment invalidates the
     * signature and the CDN answers HTTP 403. The original URLs already point
     * to the full-size image, so keep them intact.
     */
    public static String cleanCdnImageUrl(String url) {
        if (url == null || url.isEmpty()) return url;
        return url.replace("&amp;", "&").trim();
    }

    private static final int IMAGE_TIER_ORIGINAL = 3_000_000;
    private static final int IMAGE_TIER_PROPORTIONAL = 1_000_000;
    private static final int IMAGE_TIER_CROPPED = -5_000_000;

    /**
     * Quality score for a candidate Instagram CDN image URL. Higher is better.
     *
     * Instagram's signed stp= transform encodes the rendition:
     *   stp=dst-jpg_e35_tt6               -> original, full resolution (best)
     *   stp=dst-jpg_e35_p720x720_tt6      -> proportional resize, uncropped
     *   stp=dst-jpg_e35_s640x640_tt6      -> square crop
     *   stp=c0.135.1080.1080a_dst-jpg...  -> explicit crop (worst)
     * The URL path can also carry /sNNNxNNN/ (square crop) or /pNNNxNNN/
     * (proportional) legacy markers. Explicit width/height metadata is handled
     * by the callers as a tie-breaker.
     */
    public static int imageQualityScore(String url) {
        if (url == null || url.isEmpty()) return Integer.MIN_VALUE / 2;
        String lower = url.toLowerCase(Locale.US);
        if (lower.contains("static.cdninstagram.com") || lower.contains("rsrc.php")) {
            return Integer.MIN_VALUE / 2;
        }

        boolean cropped = false;
        int tier = 0;
        boolean hasStp = false;

        Matcher stp = Pattern.compile("[?&]stp=([^&#]+)").matcher(lower);
        if (stp.find()) {
            hasStp = true;
            String val = stp.group(1);
            if (val.startsWith("c")) {
                cropped = true;
            } else if (val.startsWith("s") || val.contains("_s")) {
                // Square crop rendition.
                cropped = true;
            } else if (val.startsWith("p") || val.contains("_p")) {
                // Proportional (uncropped) resize.
                tier = 1;
            } else {
                // No size marker: the original/full-resolution image.
                tier = 2;
            }
        }

        if (!hasStp) {
            Matcher legacy = Pattern.compile("/([sp])(\\d{2,5})x(\\d{2,5})/").matcher(lower);
            if (legacy.find()) {
                if ("s".equals(legacy.group(1))) {
                    cropped = true;
                } else {
                    tier = 1;
                }
            } else {
                tier = 2;
            }
        }

        int dimScore = 0;
        Matcher dims = Pattern.compile("[_/]([sp])(\\d{1,5})x(\\d{1,5})(?=[_/&.]|$)").matcher(lower);
        while (dims.find()) {
            int w = Integer.parseInt(dims.group(2));
            int h = Integer.parseInt(dims.group(3));
            dimScore = Math.max(dimScore, Math.min(w, h));
        }

        int base;
        if (cropped) {
            base = IMAGE_TIER_CROPPED;
        } else if (tier == 2) {
            base = IMAGE_TIER_ORIGINAL;
        } else if (tier == 1) {
            base = IMAGE_TIER_PROPORTIONAL;
        } else {
            base = 0;
        }
        return base + dimScore;
    }

    /**
     * True when a URL points to a cropped or thumbnail-sized rendition that
     * should not be downloaded or accepted as the final image.
     */
    public static boolean isCroppedOrLowResImage(String url) {
        if (url == null || url.isEmpty()) return true;
        return imageQualityScore(url) < 0;
    }

    private static String extractAttribute(String tag, String attr) {
        if (tag == null || attr == null) return null;
        Matcher m = Pattern.compile("\\b" + Pattern.quote(attr) + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE).matcher(tag);
        if (m.find()) {
            return m.group(1) != null ? m.group(1) : m.group(2);
        }
        return null;
    }

    private static long optionQualityScore(String label, String value) {
        long score = imageQualityScore(value);
        String lower = label != null ? label.toLowerCase(Locale.US) : "";
        if (lower.contains("original") || lower.contains("full") || lower.contains("high") || lower.contains("hd")) {
            score += 100_000_000L;
        }
        Matcher dims = Pattern.compile("(\\d{2,5})\\s*[x×*]\\s*(\\d{2,5})").matcher(lower);
        if (dims.find()) {
            long w = Long.parseLong(dims.group(1));
            long h = Long.parseLong(dims.group(2));
            score += Math.min(50_000_000L, (w * h) / 4);
        } else {
            Matcher p = Pattern.compile("(\\d{3,4})\\s*p\\b").matcher(lower);
            if (p.find()) {
                score += Long.parseLong(p.group(1)) * 1000L;
            }
        }
        return score;
    }

    private static MediaResult parseInstagramMediaJson(JSONObject mediaObj, String shortcode, boolean isReel) {
        MediaResult res = new MediaResult();
        res.mediaType = isReel ? "reel" : "post";
        res.shortcode = shortcode;

        String username = InstagramParser.usernameFromNode(mediaObj);
        res.username = username;

        List<MediaItem> parsed = InstagramParser.parseMediaNode(mediaObj, username, shortcode, isReel ? "reel" : "post");
        if (parsed.isEmpty()) {
            res.status = Status.FAILED;
            return res;
        }

        res.status = Status.SUCCESS;
        res.items.addAll(parsed);
        return res;
    }

    private static void addFoundItem(List<MediaItem> items, Set<String> seen, String url, boolean isVideo, boolean isReel, String thumbnail) {
        if (url == null || url.isEmpty()) return;
        String clean = isVideo ? cleanCdnVideoUrl(url) : cleanCdnImageUrl(url);
        if (clean == null || clean.isEmpty() || !seen.add(clean)) return;

        MediaItem item = new MediaItem();
        item.downloadUrl = clean;
        item.mediaType = isVideo ? (isReel ? "reel" : "video") : "image";
        item.mimeType = isVideo ? "video/mp4" : "image/jpeg";
        item.thumbnailUrl = cleanCdnImageUrl(thumbnail);
        item.index = items.size() + 1;
        item.total = 1;
        item.suggestedFilename = "instando_" + System.currentTimeMillis() + (isVideo ? ".mp4" : ".jpg");
        items.add(item);
    }

    private static boolean looksLikeCarouselHtml(String html) {
        if (html == null) return false;
        return html.contains("\"carousel_media\"")
                || html.contains("\\\"carousel_media\\\"")
                || html.contains("\"edge_sidecar_to_children\"")
                || html.contains("\\\"edge_sidecar_to_children\\\"");
    }

    private static MediaResult createScraperResult(String downloadUrl, String shortcode, boolean isVideo,
                                                   boolean isReel, String thumb, String html) {
        MediaResult result = createSuccessResult(downloadUrl, shortcode, isVideo, isReel, thumb);
        result.hasCarousel = looksLikeCarouselHtml(html);
        return result;
    }

    private static MediaResult createSuccessResult(String downloadUrl, String shortcode, boolean isVideo, boolean isReel, String thumb) {
        String finalUrl = isVideo ? cleanCdnVideoUrl(downloadUrl) : cleanCdnImageUrl(downloadUrl);
        String finalThumb = cleanCdnImageUrl(thumb);

        MediaResult result = new MediaResult();
        result.status = Status.SUCCESS;
        result.downloadUrl = finalUrl;
        result.mediaType = isVideo ? (isReel ? "reel" : "video") : "image";
        result.mimeType = isVideo ? "video/mp4" : "image/jpeg";
        result.suggestedFilename = "instando_" + (shortcode != null ? shortcode : System.currentTimeMillis()) + (isVideo ? ".mp4" : ".jpg");
        result.thumbnailUrl = finalThumb;
        result.shortcode = shortcode;

        MediaItem item = new MediaItem();
        item.downloadUrl = finalUrl;
        item.mediaType = result.mediaType;
        item.mimeType = result.mimeType;
        item.thumbnailUrl = finalThumb;
        item.shortcode = shortcode;
        item.index = 1;
        item.total = 1;
        item.suggestedFilename = result.suggestedFilename;
        result.items.add(item);

        return result;
    }

    /**
     * Adds a parsed item while keeping the legacy single-item fields in sync.
     */
    public static void addItem(MediaResult result, MediaItem item) {
        if (result == null || item == null || item.downloadUrl == null || item.downloadUrl.isEmpty()) return;
        result.items.add(item);
        if (result.downloadUrl == null) {
            result.downloadUrl = item.downloadUrl;
            result.mediaType = item.mediaType;
            result.mimeType = item.mimeType;
            result.suggestedFilename = item.suggestedFilename;
            result.thumbnailUrl = item.thumbnailUrl;
        }
    }

    private static String extractMetaTag(String html, String property) {
        Pattern pattern = Pattern.compile("<meta\\s+property=[\"']" + Pattern.quote(property) + "[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
        Matcher matcher = pattern.matcher(html);
        if (matcher.find()) {
            return matcher.group(1);
        }
        Pattern reverse = Pattern.compile("<meta\\s+content=[\"']([^\"']+)[\"']\\s+property=[\"']" + Pattern.quote(property) + "[\"']", Pattern.CASE_INSENSITIVE);
        Matcher reverseMatcher = reverse.matcher(html);
        if (reverseMatcher.find()) {
            return reverseMatcher.group(1);
        }
        return null;
    }

    private static String unescapeJsonUrl(String s) {
        if (s == null) return null;
        return s.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&");
    }

    private static String decodeHtml(String s) {
        if (s == null) return null;
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("\\u0026", "&")
                .replace("\\/", "/");
    }
}
