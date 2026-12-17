package com.instando;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.instando.MediaResolver.MediaItem;

/**
 * Story and highlight access. These endpoints always require an Instagram session;
 * when no session is available the UI receives an explicit login-required result.
 */
public final class StoryResolver {

    private StoryResolver() {}

    public static class Result<T> {
        public T data;
        public String error;
        public boolean loginRequired;
        public boolean rateLimited;
        public boolean transientError;

        public static <T> Result<T> loginRequired(String message) {
            Result<T> result = new Result<>();
            result.loginRequired = true;
            result.error = message;
            return result;
        }
    }

    public static Result<List<InstagramParser.StoryUser>> fetchStories() {
        Result<List<InstagramParser.StoryUser>> result = new Result<>();
        if (!InstagramApi.hasSession()) {
            return Result.loginRequired(
                    "Stories are only available through an Instagram session. Connect your account to browse them."
            );
        }

        InstagramApi.Result response = InstagramApi.getJson(InstagramApi.BASE_URL + "/api/v1/feed/reels_tray/");
        if (!response.isSuccessful()) {
            fillError(result, response);
            return result;
        }

        JSONObject root = InstagramApi.parseJson(response.body);
        List<InstagramParser.StoryUser> users = InstagramParser.parseStoryTray(root);
        result.data = users;
        if (users.isEmpty()) {
            result.error = "No active stories were returned. Instagram may be limiting this request.";
        }
        return result;
    }

    public static Result<List<InstagramParser.HighlightInfo>> fetchHighlights(String usernameOrUrl) {
        Result<List<InstagramParser.HighlightInfo>> result = new Result<>();
        if (!InstagramApi.hasSession()) {
            return Result.loginRequired(
                    "Highlights require an Instagram session. Connect your account, then load them again."
            );
        }

        long userId = ProfileResolver.getUserId(usernameOrUrl);
        if (userId <= 0) {
            result.error = "Could not resolve that profile. Check the username and your connection.";
            return result;
        }

        String url = InstagramApi.BASE_URL + "/api/v1/highlights/" + userId + "/highlights_tray/";
        InstagramApi.Result response = InstagramApi.getJson(url);
        if (response.code == 404) {
            result.data = new ArrayList<>();
            result.error = "This profile has no highlights.";
            return result;
        }
        if (!response.isSuccessful()) {
            fillError(result, response);
            return result;
        }

        JSONObject root = InstagramApi.parseJson(response.body);
        List<InstagramParser.HighlightInfo> highlights = InstagramParser.parseHighlightTray(root);
        result.data = highlights;
        if (highlights.isEmpty() && result.error == null) {
            result.error = "This profile has no highlights.";
        }
        return result;
    }

    public static Result<List<MediaItem>> fetchHighlight(String highlightId, String highlightTitle, String username) {
        Result<List<MediaItem>> result = new Result<>();
        if (!InstagramApi.hasSession()) {
            return Result.loginRequired(
                    "Highlights require an Instagram session. Connect your account, then try again."
            );
        }
        if (highlightId == null || highlightId.isEmpty()) {
            result.error = "Invalid highlight reference.";
            return result;
        }

        String reelId = "highlight:" + highlightId;
        String url = InstagramApi.withQuery(
                InstagramApi.BASE_URL + "/api/v1/feed/reels_media/",
                "reel_ids",
                reelId
        );

        InstagramApi.Result response = InstagramApi.getJson(url);
        if (!response.isSuccessful()) {
            fillError(result, response);
            return result;
        }

        JSONObject root = InstagramApi.parseJson(response.body);
        List<MediaItem> items = InstagramParser.parseReelsMedia(root, username, highlightTitle, highlightId);
        result.data = items;
        if (items.isEmpty() && result.error == null) {
            result.error = "This highlight has no downloadable media.";
        }
        return result;
    }

    public static Result<MediaItem> resolveStory(String storyUrlOrId, String usernameFallback) {
        Result<MediaItem> result = new Result<>();
        if (!InstagramApi.hasSession()) {
            return Result.loginRequired(
                    "Stories require an Instagram session. Connect your account, then share the story again."
            );
        }

        String username = usernameFallback;
        String mediaId = null;

        if (storyUrlOrId != null) {
            Matcher matcher = Pattern.compile(
                    "instagram\\.com/stories/([A-Za-z0-9._]+)/(\\d+)",
                    Pattern.CASE_INSENSITIVE
            ).matcher(storyUrlOrId);
            if (matcher.find()) {
                username = matcher.group(1);
                mediaId = matcher.group(2);
            } else if (storyUrlOrId.matches("\\d+")) {
                mediaId = storyUrlOrId;
            }
        }

        if (mediaId == null) {
            result.error = "Could not find a story ID in that link.";
            return result;
        }

        InstagramApi.Result response = InstagramApi.getJson(
                InstagramApi.BASE_URL + "/api/v1/media/" + mediaId + "/info/"
        );
        if (!response.isSuccessful()) {
            if (response.code == 404) {
                result.error = "This story has expired or is no longer available.";
            } else {
                fillError(result, response);
            }
            return result;
        }

        JSONObject root = InstagramApi.parseJson(response.body);
        List<MediaItem> items = InstagramParser.parseMediaInfo(root, username);
        if (items.isEmpty()) {
            result.error = "This story has no downloadable media.";
            return result;
        }

        MediaItem item = items.get(0);
        if (item.username == null || item.username.isEmpty()) item.username = username;
        result.data = item;
        return result;
    }

    private static void fillError(Result<?> result, InstagramApi.Result response) {
        if (response.isLoginRequired()) {
            result.loginRequired = true;
            result.error = "Instagram rejected the session. Disconnect and connect your account again.";
        } else if (response.isRateLimited()) {
            result.rateLimited = true;
            result.error = "Instagram is rate-limiting requests. Try again in a few minutes.";
        } else if (response.networkError) {
            result.transientError = true;
            result.error = "Network error while contacting Instagram.";
        } else {
            result.error = "Instagram returned HTTP " + response.code + ".";
        }
    }
}
