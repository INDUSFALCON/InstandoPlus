package com.instando;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * Central filename and folder naming rules.
 *
 * Generic downloads live in InstandoPlus/.
 * Only the "full profile" job creates a per-username sub folder.
 */
public final class FileNames {

    public static final String ROOT_FOLDER = "InstandoPlus";

    private static final Random RANDOM = new Random();

    private FileNames() {}

    /**
     * Removes characters that are illegal on Android file systems and collapses separators.
     */
    public static String sanitize(String value, String fallback) {
        if (value == null) return fallback;
        String cleaned = value.trim();
        if (cleaned.isEmpty()) return fallback;

        cleaned = cleaned.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_");
        cleaned = cleaned.replaceAll("\\s+", "_");
        cleaned = cleaned.replaceAll("_+", "_");
        cleaned = cleaned.replaceAll("^_+|_+$", "");

        if (cleaned.isEmpty()) return fallback;
        if (cleaned.length() > 80) {
            cleaned = cleaned.substring(0, 80);
        }
        return cleaned;
    }

    public static String sanitizeUsername(String username) {
        if (username == null) return null;
        String clean = username.trim();
        if (clean.startsWith("@")) clean = clean.substring(1);
        return sanitize(clean, null);
    }

    public static String extensionFor(String mimeType, boolean isVideo) {
        if (isVideo) return "mp4";
        if (mimeType != null) {
            String mime = mimeType.toLowerCase(Locale.US);
            if (mime.contains("png")) return "png";
            if (mime.contains("webp")) return "webp";
            if (mime.contains("gif")) return "gif";
        }
        return "jpg";
    }

    /**
     * Username-prefixed media filename:
     * <username>_<month>_<day>_<year>_<6 random digits>.<ext>
     * e.g. aim9x_12_8_26_483920.mp4
     *
     * The shortcode/index/total parameters are kept for existing call sites; the
     * new naming scheme only needs the uploader and the extension.
     */
    public static String mediaName(String username, String shortcode, int index, int total, String extension) {
        String user = sanitizeUsername(username);
        if (user == null) user = "instagram";

        String date = new SimpleDateFormat("M_d_yy", Locale.US).format(new Date());
        int random = 100000 + RANDOM.nextInt(900000);

        return user + "_" + date + "_" + random + "." + extension;
    }

    public static String storyName(String username, String mediaId, String extension) {
        String user = sanitizeUsername(username);
        String id = sanitize(mediaId, String.valueOf(System.currentTimeMillis()));
        return (user != null ? user + "_" : "instando_") + "story_" + id + "." + extension;
    }

    public static String highlightName(String username, String highlightTitle, int index, int total, String extension) {
        String user = sanitizeUsername(username);
        String title = sanitize(highlightTitle, "highlight");
        StringBuilder builder = new StringBuilder();
        if (user != null) builder.append(user).append('_');
        builder.append("highlight_").append(title);
        if (total > 1) {
            builder.append('_').append(String.format(Locale.US, "%02d", Math.max(1, index)));
        }
        return builder.append('.').append(extension).toString();
    }

    public static String profilePictureName(String username) {
        String user = sanitizeUsername(username);
        return (user != null ? user : "instagram") + "_profile_picture.jpg";
    }

    /**
     * Path relative to the public DCIM/ root. Images and videos share the same
     * InstandoPlus folder; only full-profile jobs get their own username folder.
     *
     * @param profileFolder true only for the full-profile job
     * @param highlightName optional highlight folder (used when a profile job downloads highlights)
     */
    public static String storageSubPath(boolean profileFolder, String username, String highlightName) {
        if (!profileFolder) {
            return ROOT_FOLDER;
        }

        String user = sanitizeUsername(username);
        if (user == null) {
            return ROOT_FOLDER;
        }

        String path = ROOT_FOLDER + "/" + user;
        String highlight = sanitize(highlightName, null);
        if (highlight != null) {
            path += "/Highlights/" + highlight;
        }
        return path;
    }
}
