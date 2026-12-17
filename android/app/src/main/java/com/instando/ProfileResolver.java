package com.instando;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.instando.MediaResolver.MediaItem;

/**
 * Resolves public profile metadata, profile pictures and (when a session exists)
 * the complete profile feed.
 */
public final class ProfileResolver {

    private static final int MAX_PAGES = 40;
    private static final int MAX_POSTS = 600;
    private static final Set<String> RESERVED_PATHS = new HashSet<>();

    static {
        RESERVED_PATHS.add("p");
        RESERVED_PATHS.add("reel");
        RESERVED_PATHS.add("reels");
        RESERVED_PATHS.add("tv");
        RESERVED_PATHS.add("stories");
        RESERVED_PATHS.add("explore");
        RESERVED_PATHS.add("accounts");
        RESERVED_PATHS.add("account");
        RESERVED_PATHS.add("about");
        RESERVED_PATHS.add("developer");
        RESERVED_PATHS.add("legal");
        RESERVED_PATHS.add("directory");
        RESERVED_PATHS.add("web");
        RESERVED_PATHS.add("challenge");
        RESERVED_PATHS.add("emails");
        RESERVED_PATHS.add("session");
        RESERVED_PATHS.add("login");
        RESERVED_PATHS.add("signup");
        RESERVED_PATHS.add("direct");
        RESERVED_PATHS.add("settings");
        RESERVED_PATHS.add("privacy");
        RESERVED_PATHS.add("_u");
    }

    private ProfileResolver() {}

    public static class PostSummary {
        public String shortcode;
        public String thumbnailUrl;
        public String url;
        public boolean isVideo;
    }

    public static class ProfileData {
        public String username;
        public String fullName;
        public String biography;
        public String profilePicUrl;
        public String error;
        public boolean privateAccount;
        public boolean partial;
        public boolean loginRequired;
        public boolean rateLimited;
        public boolean transientError;
        public boolean loggedIn;
        public long userId = -1;
        public int postCount = -1;
        public String endCursor;
        public final List<MediaItem> items = new ArrayList<>();
        public final List<String> pendingShortcodes = new ArrayList<>();
        public final List<PostSummary> posts = new ArrayList<>();
    }

    public static String normalizeUsername(String input) {
        if (input == null) return null;
        String value = input.trim();
        if (value.isEmpty()) return null;

        // Accept full Instagram URLs with or without scheme.
        String lower = value.toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("www.") || lower.startsWith("instagram.com/")) {
            Matcher urlMatcher = Pattern.compile(
                    "^(?:https?://)?(?:www\\.)?instagram\\.com/(?:_u/)?([A-Za-z0-9._]+)",
                    Pattern.CASE_INSENSITIVE
            ).matcher(value);
            if (!urlMatcher.find()) return null;
            value = urlMatcher.group(1);
        }

        if (value.startsWith("@")) value = value.substring(1).trim();
        if (value.contains("/") || value.contains("?") || value.contains("#")) return null;

        if (RESERVED_PATHS.contains(value.toLowerCase(Locale.US))) return null;
        if (!value.matches("[A-Za-z0-9._]{1,30}")) return null;
        return value;
    }

    /**
     * Full profile lookup. Uses the authenticated web API when available and falls
     * back to the public page (first page of posts only).
     */
    public static ProfileData fetch(String usernameOrUrl) {
        ProfileData data = new ProfileData();
        String username = normalizeUsername(usernameOrUrl);
        if (username == null) {
            data.error = "Enter a valid Instagram username or profile link.";
            return data;
        }
        data.username = username;
        data.loggedIn = InstagramApi.hasSession();

        // web_profile_info returns the full profile (including the HD picture)
        // when a session exists. From many networks Instagram answers anonymous
        // requests with 429 or a login wall, which we detect explicitly below so
        // the UI can offer "Connect Instagram" instead of a misleading error.
        boolean parsedFromApi = false;
        InstagramApi.Result apiResult = InstagramApi.getJson(
                InstagramApi.BASE_URL + "/api/v1/users/web_profile_info/?username=" + InstagramApi.encode(username)
        );
        if (apiResult.isSuccessful()) {
            JSONObject root = InstagramApi.parseJson(apiResult.body);
            if (root != null) {
                parsedFromApi = parseUserRoot(root, data);
            }
        }
        if (apiResult.isRateLimited()) {
            data.rateLimited = true;
            if (!data.loggedIn) data.loginRequired = true;
        }

        if (!parsedFromApi || (data.posts.isEmpty() && data.items.isEmpty() && data.pendingShortcodes.isEmpty())) {
            parsePublicHtml(username, data);
        }

        // Attempt to page through the rest of the feed. This works with a session
        // and often for public accounts without one; if Instagram blocks it we
        // keep the first page and report a partial result.
        if (data.userId > 0 && data.postCount != 0 && !data.privateAccount) {
            paginateFeed(data);
        }

        boolean nothingFound = data.items.isEmpty() && data.pendingShortcodes.isEmpty() && data.posts.isEmpty();
        if (nothingFound) {
            if (data.privateAccount && !data.loggedIn) {
                data.loginRequired = true;
                data.error = "This profile is private. Connect Instagram to access accounts you follow.";
            } else if (data.loginRequired) {
                if (data.loggedIn) {
                    data.error = "Instagram is limiting profile requests right now. Please try again in a few minutes.";
                } else {
                    data.error = "Instagram now requires a login to list a profile's posts from this network. "
                            + "Connect Instagram, then retry. Reels and single posts still download without login.";
                }
            } else if (!data.loggedIn) {
                data.loginRequired = true;
                data.error = "Instagram did not expose this profile's posts. Connect Instagram to download this profile.";
            } else if (data.error == null) {
                data.error = "No public posts were found for this profile.";
            }
        }

        if (data.postCount > 0 && data.posts.size() < data.postCount) {
            data.partial = true;
            if (data.error == null) {
                data.error = "Downloaded " + data.posts.size() + " of " + data.postCount
                        + " posts. Connect Instagram to download the rest.";
            }
        } else if (data.postCount < 0 && !data.loggedIn && !data.posts.isEmpty()) {
            // Without a session Instagram usually exposes only the public preview,
            // so we cannot promise the full history.
            data.partial = true;
            if (data.error == null) {
                data.error = "Instagram exposed only the public preview without a login. "
                        + "Connect Instagram for the complete profile.";
            }
        }

        return data;
    }

    /**
     * Lightweight profile-picture lookup (does not paginate the feed).
     */
    public static ProfileData fetchProfilePicture(String usernameOrUrl) {
        ProfileData data = new ProfileData();
        String username = normalizeUsername(usernameOrUrl);
        if (username == null) {
            data.error = "Enter a valid Instagram username or profile link.";
            return data;
        }
        data.username = username;
        data.loggedIn = InstagramApi.hasSession();

        // Try the web API first; with a session it returns profile_pic_url_hd.
        InstagramApi.Result apiResult = InstagramApi.getJson(
                InstagramApi.BASE_URL + "/api/v1/users/web_profile_info/?username=" + InstagramApi.encode(username)
        );
        if (apiResult.isSuccessful()) {
            JSONObject root = InstagramApi.parseJson(apiResult.body);
            if (root != null) parseUserRoot(root, data);
        } else if (apiResult.isRateLimited()) {
            data.rateLimited = true;
            if (!data.loggedIn) data.loginRequired = true;
        }

        if (data.profilePicUrl == null) {
            InstagramApi.Result page = InstagramApi.getHtml(InstagramApi.BASE_URL + "/" + username + "/");
            if (page.isRateLimited()) {
                data.rateLimited = true;
                if (!data.loggedIn) {
                    data.loginRequired = true;
                    data.error = "Instagram requires a login to load profile pictures from this network. "
                            + "Connect Instagram, then retry.";
                } else {
                    data.error = "Instagram is rate-limiting requests. Try again in a few minutes.";
                }
            } else if (page.isSuccessful() && page.body != null && isLoginWall(page.body)) {
                data.loginRequired = true;
                if (!data.loggedIn) {
                    data.error = "Instagram requires a login to load this profile picture. "
                            + "Connect Instagram, then retry.";
                } else {
                    data.error = "Instagram did not return this profile picture. Try again later.";
                }
            } else if (page.isLoginRequired()) {
                data.loginRequired = true;
                data.error = "Instagram requires a session for this profile. Connect your account and retry.";
            } else if (page.isSuccessful() && page.body != null) {
                data.profilePicUrl = extractProfilePic(page.body);
                if (data.fullName == null) data.fullName = extractFullName(page.body);
                if (data.username == null) {
                    String found = InstagramParser.usernameFromHtml(page.body);
                    if (found != null) data.username = found;
                }
                data.privateAccount = page.body.contains("\"is_private\":true");
            } else {
                data.error = "Could not reach Instagram. Check your connection and retry.";
                data.transientError = true;
            }
        }

        if (data.profilePicUrl == null && data.error == null) {
            if (data.loginRequired) {
                data.error = "Instagram requires a login to load this profile picture. "
                        + "Connect Instagram, then retry.";
            } else {
                data.error = "No profile picture was found for @" + username + ".";
            }
        }
        return data;
    }

    public static long getUserId(String usernameOrUrl) {
        String username = normalizeUsername(usernameOrUrl);
        if (username == null) return -1;

        if (InstagramApi.hasSession()) {
            JSONObject root = InstagramApi.getJsonObject(
                    InstagramApi.BASE_URL + "/api/v1/users/web_profile_info/?username=" + InstagramApi.encode(username)
            );
            JSONObject user = userFromRoot(root);
            if (user != null && user.optLong("id", -1) > 0) {
                return user.optLong("id");
            }
            if (user != null) {
                String id = InstagramParser.str(user, "id");
                if (id != null) {
                    try {
                        return Long.parseLong(id);
                    } catch (Exception ignored) {}
                }
            }
        }

        InstagramApi.Result page = InstagramApi.getHtml(InstagramApi.BASE_URL + "/" + username + "/");
        if (!page.isSuccessful() || page.body == null) return -1;
        return extractUserId(page.body, username);
    }

    // ---------------------------------------------------------------------
    // API parsing
    // ---------------------------------------------------------------------

    private static JSONObject userFromRoot(JSONObject root) {
        if (root == null) return null;
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            JSONObject user = data.optJSONObject("user");
            if (user != null) return user;
        }
        return root.optJSONObject("user");
    }

    private static boolean parseUserRoot(JSONObject root, ProfileData data) {
        JSONObject user = userFromRoot(root);
        if (user == null) return false;

        String username = InstagramParser.str(user, "username");
        if (username != null) data.username = username;
        data.fullName = InstagramParser.str(user, "full_name");
        data.biography = InstagramParser.str(user, "biography");
        data.privateAccount = user.optBoolean("is_private", false);

        String pic = InstagramParser.str(user, "profile_pic_url_hd");
        if (!isRealProfilePictureUrl(pic)) pic = InstagramParser.str(user, "profile_pic_url");
        if (isRealProfilePictureUrl(pic)) {
            data.profilePicUrl = pic;
        }

        long id = user.optLong("id", -1);
        if (id <= 0) {
            String idStr = InstagramParser.str(user, "id");
            if (idStr != null) {
                try {
                    id = Long.parseLong(idStr);
                } catch (Exception ignored) {}
            }
        }
        data.userId = id;

        JSONObject timeline = user.optJSONObject("edge_owner_to_timeline_media");
        if (timeline != null) {
            data.postCount = timeline.optInt("count", -1);
            JSONObject pageInfo = timeline.optJSONObject("page_info");
            if (pageInfo != null) {
                data.endCursor = InstagramParser.str(pageInfo, "end_cursor");
            }
            JSONArray edges = timeline.optJSONArray("edges");
            if (edges != null) {
                for (int i = 0; i < edges.length(); i++) {
                    JSONObject node = InstagramParser.edgeNode(edges, i);
                    consumePostNode(node, data);
                }
            }
        }

        return true;
    }

    private static void paginateFeed(ProfileData data) {
        if (data.userId <= 0) return;

        String maxId = data.endCursor;
        Set<String> seenShortcodes = new HashSet<>();
        for (PostSummary post : data.posts) {
            if (post.shortcode != null) seenShortcodes.add(post.shortcode);
        }

        int emptyPages = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            if (data.posts.size() >= MAX_POSTS) {
                data.partial = true;
                if (data.error == null) {
                    data.error = "Profile is very large; download stopped at " + MAX_POSTS + " posts.";
                }
                return;
            }

            String url = InstagramApi.BASE_URL + "/api/v1/feed/user/" + data.userId + "/?count=12";
            if (maxId != null && !maxId.isEmpty()) {
                url += "&max_id=" + InstagramApi.encode(maxId);
            }

            InstagramApi.Result result = InstagramApi.getJson(url);
            if (!result.isSuccessful()) {
                data.partial = true;
                if (result.isRateLimited()) {
                    data.rateLimited = true;
                    data.error = "Instagram is rate-limiting profile requests. Try again later.";
                } else if (result.isLoginRequired()) {
                    data.loginRequired = true;
                    if (!data.loggedIn) {
                        data.error = "Instagram needs a login to load older posts. "
                                + "Connect Instagram for the complete profile.";
                    } else {
                        data.error = "Instagram requires you to reconnect your account.";
                    }
                } else if (result.networkError) {
                    data.transientError = true;
                    data.error = "Network error while loading the profile feed.";
                } else if (data.error == null) {
                    data.error = "Instagram stopped returning posts (HTTP " + result.code + ").";
                }
                return;
            }

            JSONObject root = InstagramApi.parseJson(result.body);
            if (root == null) {
                data.partial = true;
                if (data.error == null) data.error = "Instagram returned an unreadable feed response.";
                return;
            }

            JSONArray items = root.optJSONArray("items");
            int before = data.posts.size();
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject node = items.optJSONObject(i);
                    String code = InstagramParser.shortcodeFromNode(node);
                    if (code != null && !seenShortcodes.add(code)) continue;
                    consumePostNode(node, data);
                }
            }

            if (data.posts.size() == before) {
                emptyPages++;
                if (emptyPages >= 2) {
                    data.partial = true;
                    if (data.error == null) data.error = "Instagram returned no additional posts.";
                    return;
                }
            } else {
                emptyPages = 0;
            }

            boolean more = root.optBoolean("more_available", false);
            String next = InstagramParser.str(root, "next_max_id");
            if (!more || next == null || next.isEmpty()) {
                return;
            }
            maxId = next;
        }

        data.partial = true;
        if (data.error == null) {
            data.error = "Reached the profile download page limit.";
        }
    }

    private static void consumePostNode(JSONObject node, ProfileData data) {
        if (node == null) return;

        String code = InstagramParser.shortcodeFromNode(node);
        String username = InstagramParser.usernameFromNode(node);
        if (username == null) username = data.username;
        boolean isVideo = node.optBoolean("is_video", false) || node.optInt("media_type", -1) == 2;

        PostSummary summary = new PostSummary();
        summary.shortcode = code;
        summary.isVideo = isVideo;
        summary.thumbnailUrl = InstagramParser.bestImage(node);
        summary.url = code != null ? "https://www.instagram.com/p/" + code + "/" : null;
        if (code != null) data.posts.add(summary);

        List<MediaItem> parsed = InstagramParser.parseMediaNode(node, username, code, "post");
        if (!parsed.isEmpty()) {
            data.items.addAll(parsed);
        } else if (code != null) {
            data.pendingShortcodes.add(code);
        }

        if (isVideo && parsed.isEmpty() && code != null && !data.pendingShortcodes.contains(code)) {
            data.pendingShortcodes.add(code);
        }
    }

    // ---------------------------------------------------------------------
    // Public HTML fallback
    // ---------------------------------------------------------------------

    private static void parsePublicHtml(String username, ProfileData data) {
        InstagramApi.Result page = InstagramApi.getHtml(InstagramApi.BASE_URL + "/" + username + "/");
        if (page.isRateLimited()) {
            data.rateLimited = true;
            if (!data.loggedIn) {
                data.loginRequired = true;
                data.error = "Instagram now requires a login for profile downloads from this network. "
                        + "Connect Instagram, then retry.";
            } else if (data.error == null) {
                data.error = "Instagram is rate-limiting requests. Try again in a few minutes.";
            }
            return;
        }
        if (!page.isSuccessful() || page.body == null) {
            if (page.isLoginRequired()) {
                data.loginRequired = true;
                if (data.error == null) data.error = "Instagram requires a session for this profile.";
            } else if (page.networkError) {
                data.transientError = true;
                if (data.error == null) data.error = "Network error while loading the profile.";
            } else if (data.error == null) {
                data.error = "Instagram returned HTTP " + page.code + " for this profile.";
            }
            return;
        }

        String html = page.body;
        if (isLoginWall(html)) {
            data.loginRequired = true;
            if (!data.loggedIn) {
                data.error = "Instagram now requires a login to list a profile's posts from this network. "
                        + "Connect Instagram, then retry.";
            } else {
                data.rateLimited = true;
                data.error = "Instagram is limiting profile requests right now. Please try again in a few minutes.";
            }
            return;
        }
        data.privateAccount = data.privateAccount || html.contains("\"is_private\":true");

        if (data.profilePicUrl == null) {
            data.profilePicUrl = extractProfilePic(html);
        }
        if (data.fullName == null) {
            data.fullName = extractFullName(html);
        }
        if (data.biography == null) {
            data.biography = extractJsonString(html, "biography");
        }
        if (data.userId <= 0) {
            data.userId = extractUserId(html, username);
        }

        JSONObject timeline = null;
        String timelineRaw = InstagramParser.extractJsonObject(html, "edge_owner_to_timeline_media");
        if (timelineRaw != null) {
            try {
                timeline = new JSONObject(timelineRaw);
            } catch (Exception ignored) {}
        }

        Set<String> existingCodes = new HashSet<>();
        for (PostSummary post : data.posts) {
            if (post.shortcode != null) existingCodes.add(post.shortcode);
        }

        if (timeline != null) {
            int count = timeline.optInt("count", -1);
            if (count >= 0) data.postCount = count;

            JSONObject pageInfo = timeline.optJSONObject("page_info");
            if (pageInfo != null) {
                String cursor = InstagramParser.str(pageInfo, "end_cursor");
                if (cursor != null) data.endCursor = cursor;
            }

            JSONArray edges = timeline.optJSONArray("edges");
            if (edges != null) {
                for (int i = 0; i < edges.length(); i++) {
                    JSONObject node = InstagramParser.edgeNode(edges, i);
                    String code = InstagramParser.shortcodeFromNode(node);
                    if (code != null) {
                        if (!existingCodes.add(code)) continue;
                    }
                    consumePostNode(node, data);
                }
            }
        }

        if (data.posts.isEmpty()) {
            // Last resort: collect shortcodes from links in the page.
            Matcher matcher = Pattern.compile(
                    "instagram\\.com/(?:p|reel|tv)/([A-Za-z0-9_-]+)",
                    Pattern.CASE_INSENSITIVE
            ).matcher(html);
            while (matcher.find()) {
                String code = matcher.group(1);
                if (!existingCodes.add(code)) continue;

                PostSummary summary = new PostSummary();
                summary.shortcode = code;
                summary.url = "https://www.instagram.com/p/" + code + "/";
                data.posts.add(summary);
                data.pendingShortcodes.add(code);

                if (data.posts.size() >= 30) break;
            }
        }
    }

    private static String extractProfilePic(String html) {
        if (html == null) return null;

        String value = extractJsonString(html, "profile_pic_url_hd");
        if (value == null) value = extractJsonString(html, "profile_pic_url");
        if (value != null) {
            value = value.replace("\\/", "/").replace("\\u0026", "&");
            if (isRealProfilePictureUrl(value)) {
                return value;
            }
        }

        Matcher meta = Pattern.compile(
                "<meta\\s+property=[\"']og:image[\"']\\s+content=[\"']([^\"']+)[\"']",
                Pattern.CASE_INSENSITIVE
        ).matcher(html);
        if (meta.find()) {
            String url = meta.group(1).replace("&amp;", "&");
            if (isRealProfilePictureUrl(url)) {
                return url;
            }
        }

        return null;
    }

    /**
     * True for an actual Instagram CDN avatar. This rejects Instagram's generic
     * app icon (static.cdninstagram.com / rsrc.php) and the default grey avatar,
     * which used to be shown and downloaded as if it were the profile picture.
     */
    private static boolean isRealProfilePictureUrl(String value) {
        if (value == null || value.isEmpty()) return false;
        String url = value.replace("\\/", "/").replace("\\u0026", "&").toLowerCase(Locale.US);
        if (!(url.contains("cdninstagram.com") || url.contains("fbcdn.net"))) return false;
        if (url.contains("static.cdninstagram.com") || url.contains("rsrc.php")) return false;
        // Instagram's default silhouette avatar.
        if (url.contains("44884218_345707102882519")) return false;
        return url.contains("/v/") || url.contains("t51.") || url.contains("t52.") || url.contains("/o1/");
    }

    /**
     * Instagram serves a 200 "HTTP error page" that redirects to the login screen
     * (is_from_rle) when it refuses anonymous profile access. Treat it as a login
     * wall instead of "no posts".
     */
    private static boolean isLoginWall(String body) {
        if (body == null) return false;
        String lower = body.toLowerCase(Locale.US);
        if (lower.contains("is_from_rle")
                || lower.contains("httperrorpage")
                || lower.contains("\"require_login\":true")
                || lower.contains("\"spam\":true")) {
            return true;
        }
        // A real profile page still links to the login screen in its navigation,
        // so only treat the login link as a wall when no profile data is present.
        return lower.contains("/accounts/login/") && !lower.contains("profile_pic_url");
    }

    private static String extractFullName(String html) {
        if (html == null) return null;

        String fullName = extractJsonString(html, "full_name");
        if (fullName != null) return fullName;

        Matcher title = Pattern.compile(
                "<meta\\s+property=[\"']og:title[\"']\\s+content=[\"']([^\"']+)[\"']",
                Pattern.CASE_INSENSITIVE
        ).matcher(html);
        if (title.find()) {
            String content = title.group(1);
            int marker = content.indexOf(" (@");
            if (marker > 0) return content.substring(0, marker).trim();
        }

        return null;
    }

    private static long extractUserId(String html, String username) {
        if (html == null) return -1;

        String[] patterns = new String[] {
                "\"profile_id\"\\s*:\\s*\"?(\\d+)\"?",
                "\"user_id\"\\s*:\\s*\"?(\\d+)\"?",
                "\"id\"\\s*:\\s*\"(\\d+)\"[^}]*?\"username\"\\s*:\\s*\"" + Pattern.quote(username) + "\"",
                "\"username\"\\s*:\\s*\"" + Pattern.quote(username) + "\"[^}]*?\"id\"\\s*:\\s*\"(\\d+)\""
        };

        for (String pattern : patterns) {
            Matcher matcher = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
            if (matcher.find()) {
                try {
                    return Long.parseLong(matcher.group(1));
                } catch (Exception ignored) {}
            }
        }
        return -1;
    }

    private static String extractJsonString(String html, String key) {
        if (html == null) return null;
        Matcher matcher = Pattern.compile(
                "\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
                Pattern.DOTALL
        ).matcher(html);
        if (matcher.find()) {
            String value = matcher.group(1);
            return value.replace("\\/", "/").replace("\\u0026", "&").replace("\\\"", "\"");
        }
        return null;
    }
}
