package com.instando;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.instando.MediaResolver.MediaItem;

/**
 * Parses Instagram media payloads from the private web API, public HTML pages,
 * embeds and story/highlight endpoints.
 */
public final class InstagramParser {

    private InstagramParser() {}

    public static class StoryUser {
        public String username;
        public String profilePicUrl;
        public final List<MediaItem> items = new ArrayList<>();
    }

    public static class HighlightInfo {
        public String id;
        public String title;
        public String coverUrl;
        public int count;
    }

    // ---------------------------------------------------------------------
    // Basic helpers
    // ---------------------------------------------------------------------

    public static String str(JSONObject object, String key) {
        if (object == null || key == null || !object.has(key) || object.isNull(key)) return null;
        String value = object.optString(key, null);
        if (value == null || value.isEmpty() || "null".equals(value)) return null;
        return value;
    }

    public static String usernameFromNode(JSONObject node) {
        if (node == null) return null;
        JSONObject owner = node.optJSONObject("owner");
        if (owner != null) {
            String username = str(owner, "username");
            if (username != null) return username;
        }
        JSONObject user = node.optJSONObject("user");
        if (user != null) {
            String username = str(user, "username");
            if (username != null) return username;
        }
        return str(node, "username");
    }

    public static String shortcodeFromNode(JSONObject node) {
        if (node == null) return null;
        String code = str(node, "code");
        if (code != null) return code;
        return str(node, "shortcode");
    }

    public static String usernameFromHtml(String html) {
        if (html == null) return null;

        String[] patterns = new String[] {
                "\"owner\"\\s*:\\s*\\{[^{}]*?\"username\"\\s*:\\s*\"([A-Za-z0-9._]+)\"",
                "\"user\"\\s*:\\s*\\{[^{}]*?\"username\"\\s*:\\s*\"([A-Za-z0-9._]+)\"",
                "\"owner_username\"\\s*:\\s*\"([A-Za-z0-9._]+)\"",
                "\"author_name\"\\s*:\\s*\"([A-Za-z0-9._]+)\"",
                "\"profile_owner\"\\s*:\\s*\"([A-Za-z0-9._]+)\"",
                "content=\"[^\"]*\\(@([A-Za-z0-9._]+)\\)",
                "property=\"og:title\"\\s+content=\"([A-Za-z0-9._]+) on Instagram",
                "content=\"([A-Za-z0-9._]+) on Instagram[^\"]*\"\\s+property=\"og:title\"",
                "<title>\\s*([A-Za-z0-9._]+) on Instagram",
                "instagram\\.com/([A-Za-z0-9._]+)/\\?[^\"]*\"[^>]*>\\s*<img"
        };
        for (String pattern : patterns) {
            Matcher matcher = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return null;
    }

    public static String bestImage(JSONObject node) {
        if (node == null) return null;

        // 1) display_url is the original upload and keeps the photo's true
        //    aspect ratio (no 1:1 crop).
        String direct = str(node, "display_url");
        if (direct != null) return MediaResolver.cleanCdnImageUrl(direct);

        // 2) image_versions2 candidates - pick the largest, never blindly the
        //    first entry (ordering is not guaranteed).
        JSONObject imageVersions = node.optJSONObject("image_versions2");
        if (imageVersions != null) {
            String best = largestImageCandidate(imageVersions.optJSONArray("candidates"));
            if (best != null) return MediaResolver.cleanCdnImageUrl(best);
        }

        // 3) display_resources (GraphQL) - pick the largest config_width.
        JSONArray resources = node.optJSONArray("display_resources");
        if (resources != null && resources.length() > 0) {
            String best = largestImageCandidate(resources);
            if (best != null) return MediaResolver.cleanCdnImageUrl(best);
        }

        // 4) Last resort: thumbnails are often square-cropped, so strip the
        //    size/crop transform to recover the full frame.
        direct = str(node, "thumbnail_src");
        if (direct == null) direct = str(node, "thumbnail_url");
        if (direct != null) return MediaResolver.cleanCdnImageUrl(direct);

        return null;
    }

    /**
     * Returns the URL of the highest-resolution entry in a candidates/resources
     * array. Entries may expose width/height, config_width/config_height, or only
     * a URL; when no dimensions are present the last entry (Instagram's largest)
     * wins.
     */
    private static String largestImageCandidate(JSONArray array) {
        if (array == null || array.length() == 0) return null;

        String best = null;
        long bestArea = -1;

        for (int i = 0; i < array.length(); i++) {
            JSONObject candidate = array.optJSONObject(i);
            if (candidate == null) continue;

            String url = str(candidate, "url");
            if (url == null) url = str(candidate, "src");
            if (url == null) continue;

            long width = candidate.optLong("width", candidate.optLong("config_width", 0));
            long height = candidate.optLong("height", candidate.optLong("config_height", 0));
            long area = (width > 0 && height > 0) ? width * height : Math.max(width, height);

            if (best == null || area >= bestArea) {
                best = url;
                bestArea = area;
            }
        }
        return best;
    }

    public static String bestVideo(JSONObject node) {
        if (node == null) return null;

        JSONArray versions = node.optJSONArray("video_versions");
        if (versions != null && versions.length() > 0) {
            String url = str(versions.optJSONObject(0), "url");
            if (url != null) return MediaResolver.cleanCdnVideoUrl(url);
        }

        String direct = str(node, "video_url");
        if (direct != null) return MediaResolver.cleanCdnVideoUrl(direct);

        return null;
    }

    // ---------------------------------------------------------------------
    // Media nodes (feed, carousel, carousel children)
    // ---------------------------------------------------------------------

    public static List<MediaItem> parseMediaNode(JSONObject node, String usernameFallback, String shortcodeFallback, String mediaType) {
        List<MediaItem> items = new ArrayList<>();
        if (node == null) return items;

        String username = usernameFromNode(node);
        if (username == null) username = usernameFallback;

        String shortcode = shortcodeFromNode(node);
        if (shortcode == null) shortcode = shortcodeFallback;

        JSONArray carousel = node.optJSONArray("carousel_media");
        JSONArray children = carousel;

        if (children == null) {
            JSONObject sidecar = node.optJSONObject("edge_sidecar_to_children");
            if (sidecar != null) {
                children = sidecar.optJSONArray("edges");
            }
        }

        if (children != null && children.length() > 0) {
            int total = children.length();
            for (int i = 0; i < total; i++) {
                JSONObject child = children.optJSONObject(i);
                if (child != null && child.has("node")) {
                    child = child.optJSONObject("node");
                }
                MediaItem item = buildItem(child, username, shortcode, i + 1, total, mediaType);
                if (item != null) items.add(item);
            }
            return items;
        }

        MediaItem single = buildItem(node, username, shortcode, 1, 1, mediaType);
        if (single != null) items.add(single);
        return items;
    }

    private static MediaItem buildItem(JSONObject node, String username, String shortcode, int index, int total, String mediaType) {
        if (node == null) return null;

        String videoUrl = bestVideo(node);
        String imageUrl = bestImage(node);

        boolean videoFlag = videoUrl != null
                || node.optBoolean("is_video", false)
                || node.optInt("media_type", -1) == 2;

        String chosen = videoFlag ? videoUrl : imageUrl;
        if (chosen == null || chosen.isEmpty()) {
            return null;
        }

        String itemShortcode = shortcodeFromNode(node);
        if (itemShortcode == null) itemShortcode = shortcode;

        MediaItem item = new MediaItem();
        item.downloadUrl = chosen;
        item.thumbnailUrl = imageUrl;
        item.username = username;
        item.shortcode = itemShortcode;
        item.mediaType = mediaType != null ? mediaType : (videoFlag ? "video" : "image");
        item.mimeType = videoFlag ? "video/mp4" : "image/jpeg";
        item.index = index;
        item.total = total;
        item.suggestedFilename = FileNames.mediaName(
                username,
                itemShortcode,
                index,
                total,
                FileNames.extensionFor(item.mimeType, videoFlag)
        );
        return item;
    }

    // ---------------------------------------------------------------------
    // Public HTML / embed carousel extraction
    // ---------------------------------------------------------------------

    public static List<MediaItem> parseHtmlCarousel(String html, String shortcodeFallback, String mediaType) {
        List<MediaItem> items = new ArrayList<>();
        if (html == null) return items;

        String carouselRaw = extractJsonArray(html, "carousel_media");
        if (carouselRaw != null) {
            try {
                JSONArray array = new JSONArray(carouselRaw);
                int total = array.length();
                for (int i = 0; i < total; i++) {
                    MediaItem item = buildItem(array.optJSONObject(i), null, shortcodeFallback, i + 1, total, mediaType);
                    if (item != null) items.add(item);
                }
            } catch (Exception ignored) {}
        }

        if (items.isEmpty()) {
            String sidecarRaw = extractJsonObject(html, "edge_sidecar_to_children");
            if (sidecarRaw != null) {
                try {
                    JSONObject sidecar = new JSONObject(sidecarRaw);
                    JSONArray edges = sidecar.optJSONArray("edges");
                    if (edges != null && edges.length() > 0) {
                        int total = edges.length();
                        for (int i = 0; i < total; i++) {
                            JSONObject node = edges.optJSONObject(i) != null
                                    ? edges.optJSONObject(i).optJSONObject("node")
                                    : null;
                            MediaItem item = buildItem(node, null, shortcodeFallback, i + 1, total, mediaType);
                            if (item != null) items.add(item);
                        }
                    }
                } catch (Exception ignored) {}
            }
        }

        if (items.isEmpty()) {
            String mediaRaw = extractJsonObject(html, "shortcode_media");
            if (mediaRaw != null) {
                try {
                    JSONObject media = new JSONObject(mediaRaw);
                    String username = usernameFromNode(media);
                    String code = shortcodeFromNode(media);
                    if (code == null) code = shortcodeFallback;
                    items.addAll(parseMediaNode(media, username, code, mediaType));
                } catch (Exception ignored) {}
            }
        }

        return dedupe(items);
    }

    // ---------------------------------------------------------------------
    // Feed endpoints
    // ---------------------------------------------------------------------

    public static List<MediaItem> parseFeedItems(JSONObject root, String usernameFallback) {
        List<MediaItem> items = new ArrayList<>();
        if (root == null) return items;

        JSONArray array = root.optJSONArray("items");
        if (array == null) return items;

        for (int i = 0; i < array.length(); i++) {
            JSONObject node = array.optJSONObject(i);
            if (node == null) continue;
            String username = usernameFromNode(node);
            if (username == null) username = usernameFallback;
            String code = shortcodeFromNode(node);
            items.addAll(parseMediaNode(node, username, code, "post"));
        }
        return dedupe(items);
    }

    public static JSONArray timelineEdges(JSONObject timeline) {
        if (timeline == null) return null;
        return timeline.optJSONArray("edges");
    }

    public static JSONObject edgeNode(JSONArray edges, int index) {
        if (edges == null || index < 0 || index >= edges.length()) return null;
        JSONObject edge = edges.optJSONObject(index);
        return edge != null ? edge.optJSONObject("node") : null;
    }

    // ---------------------------------------------------------------------
    // Stories tray
    // ---------------------------------------------------------------------

    public static List<StoryUser> parseStoryTray(JSONObject root) {
        List<StoryUser> users = new ArrayList<>();
        if (root == null) return users;

        JSONArray tray = root.optJSONArray("tray");
        if (tray == null) return users;

        for (int i = 0; i < tray.length(); i++) {
            JSONObject entry = tray.optJSONObject(i);
            if (entry == null) continue;

            JSONObject userJson = entry.optJSONObject("user");
            String username = userJson != null ? str(userJson, "username") : null;
            if (username == null) continue;

            StoryUser user = new StoryUser();
            user.username = username;
            user.profilePicUrl = userJson != null ? str(userJson, "profile_pic_url") : null;

            JSONArray mediaItems = entry.optJSONArray("items");
            if (mediaItems != null) {
                for (int j = 0; j < mediaItems.length(); j++) {
                    JSONObject media = mediaItems.optJSONObject(j);
                    if (media == null) continue;
                    String mediaId = str(media, "id");
                    if (mediaId == null) mediaId = str(media, "pk");

                    List<MediaItem> parsed = parseMediaNode(media, username, mediaId, "story");
                    for (MediaItem item : parsed) {
                        item.mediaType = "story";
                        boolean isVideo = item.mimeType != null && item.mimeType.contains("video");
                        item.suggestedFilename = FileNames.storyName(
                                username,
                                mediaId,
                                FileNames.extensionFor(item.mimeType, isVideo)
                        );
                        user.items.add(item);
                    }
                }
            }

            if (!user.items.isEmpty()) {
                users.add(user);
            }
        }
        return users;
    }

    public static List<MediaItem> parseMediaInfo(JSONObject root, String usernameFallback) {
        List<MediaItem> items = new ArrayList<>();
        if (root == null) return items;

        JSONArray array = root.optJSONArray("items");
        if (array == null) return items;

        for (int i = 0; i < array.length(); i++) {
            JSONObject node = array.optJSONObject(i);
            if (node == null) continue;
            String username = usernameFromNode(node);
            if (username == null) username = usernameFallback;
            String mediaId = str(node, "id");
            if (mediaId == null) mediaId = str(node, "pk");

            List<MediaItem> parsed = parseMediaNode(node, username, mediaId, "story");
            for (MediaItem item : parsed) {
                item.mediaType = "story";
                boolean isVideo = item.mimeType != null && item.mimeType.contains("video");
                item.suggestedFilename = FileNames.storyName(
                        username,
                        mediaId,
                        FileNames.extensionFor(item.mimeType, isVideo)
                );
            }
            items.addAll(parsed);
        }
        return dedupe(items);
    }

    // ---------------------------------------------------------------------
    // Highlights
    // ---------------------------------------------------------------------

    public static List<HighlightInfo> parseHighlightTray(JSONObject root) {
        List<HighlightInfo> highlights = new ArrayList<>();
        if (root == null) return highlights;

        JSONArray tray = root.optJSONArray("tray");
        if (tray == null) return highlights;

        for (int i = 0; i < tray.length(); i++) {
            JSONObject entry = tray.optJSONObject(i);
            if (entry == null) continue;

            HighlightInfo info = new HighlightInfo();
            info.id = str(entry, "id");
            info.title = str(entry, "title");
            info.count = entry.optInt("media_count", 0);
            info.coverUrl = highlightCoverUrl(entry);

            if (info.id != null) {
                highlights.add(info);
            }
        }
        return highlights;
    }

    private static String highlightCoverUrl(JSONObject entry) {
        JSONObject cover = entry.optJSONObject("cover_media");
        if (cover != null) {
            String url = bestImage(cover);
            if (url != null) return url;

            JSONObject cropped = cover.optJSONObject("cropped_image_version");
            if (cropped != null) {
                String croppedUrl = str(cropped, "url");
                if (croppedUrl != null) return croppedUrl;
            }

            JSONObject media = cover.optJSONObject("media");
            if (media != null) {
                String mediaUrl = bestImage(media);
                if (mediaUrl != null) return mediaUrl;
            }
        }

        String direct = str(entry, "cover_image_url");
        if (direct != null) return direct;

        return null;
    }

    public static List<MediaItem> parseReelsMedia(JSONObject root, String usernameFallback, String highlightTitle, String highlightId) {
        List<MediaItem> collected = new ArrayList<>();
        if (root == null) return collected;

        JSONObject reels = root.optJSONObject("reels");
        if (reels == null) {
            return parseMediaInfo(root, usernameFallback);
        }

        JSONArray keys = reels.names();
        if (keys == null) return collected;

        for (int k = 0; k < keys.length(); k++) {
            String key = keys.optString(k);
            JSONObject reel = reels.optJSONObject(key);
            if (reel == null) continue;

            String username = usernameFromNode(reel);
            if (username == null) username = usernameFallback;
            String title = str(reel, "title");
            if (title == null) title = highlightTitle;

            JSONArray mediaItems = reel.optJSONArray("items");
            if (mediaItems == null) continue;

            for (int i = 0; i < mediaItems.length(); i++) {
                JSONObject media = mediaItems.optJSONObject(i);
                if (media == null) continue;
                String mediaId = str(media, "id");
                if (mediaId == null) mediaId = str(media, "pk");

                List<MediaItem> parsed = parseMediaNode(media, username, mediaId, "highlight");
                collected.addAll(parsed);
            }
        }

        int total = collected.size();
        for (int i = 0; i < total; i++) {
            MediaItem item = collected.get(i);
            item.mediaType = "highlight";
            boolean isVideo = item.mimeType != null && item.mimeType.contains("video");
            item.index = i + 1;
            item.total = total;
            item.suggestedFilename = FileNames.highlightName(
                    usernameFallback,
                    highlightTitle,
                    i + 1,
                    total,
                    FileNames.extensionFor(item.mimeType, isVideo)
            );
        }
        return dedupe(collected);
    }

    // ---------------------------------------------------------------------
    // JSON extraction from HTML
    // ---------------------------------------------------------------------

    public static String extractJsonObject(String html, String key) {
        return extractJsonValue(html, key, '{', '}');
    }

    public static String extractJsonArray(String html, String key) {
        return extractJsonValue(html, key, '[', ']');
    }

    private static String extractJsonValue(String html, String key, char open, char close) {
        if (html == null || key == null) return null;
        int keyIndex = html.indexOf("\"" + key + "\"");
        if (keyIndex < 0) return null;

        int colon = html.indexOf(':', keyIndex + key.length() + 2);
        if (colon < 0) return null;

        int start = html.indexOf(open, colon + 1);
        if (start < 0) return null;

        return balanced(html, start, open, close);
    }

    private static String balanced(String source, int start, char open, char close) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;

        for (int i = start; i < source.length(); i++) {
            char c = source.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }

            if (c == '"') {
                inString = true;
            } else if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return source.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private static List<MediaItem> dedupe(List<MediaItem> items) {
        List<MediaItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (MediaItem item : items) {
            if (item == null || item.downloadUrl == null) continue;
            if (seen.add(item.downloadUrl)) {
                result.add(item);
            }
        }
        return result;
    }
}
