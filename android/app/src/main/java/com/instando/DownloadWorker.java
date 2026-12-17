package com.instando;

import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Data;
import androidx.work.ForegroundInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.instando.MediaResolver.MediaItem;

public class DownloadWorker extends Worker {

    public static final String KEY_DOWNLOAD_ID = "download_id";
    public static final String KEY_URL = "url";
    public static final String KEY_MEDIA_TYPE = "media_type";
    public static final String KEY_JOB_TYPE = "job_type";
    public static final String KEY_USERNAME = "username";
    public static final String KEY_HIGHLIGHT_ID = "highlight_id";
    public static final String KEY_HIGHLIGHT_NAME = "highlight_name";
    public static final String KEY_MEDIA_ID = "media_id";
    public static final String KEY_ITEMS_JSON = "items_json";

    public static final String JOB_MEDIA = "media";
    public static final String JOB_PROFILE = "profile";
    public static final String JOB_PROFILE_PICTURE = "profile_pic";
    public static final String JOB_STORY = "story";
    public static final String JOB_HIGHLIGHT = "highlight";
    public static final String JOB_ITEMS = "items";

    public static final String PREFS_NAME = DownloadStore.PREFS_NAME;
    public static final String PREF_KEY_ITEMS = DownloadStore.PREF_KEY_ITEMS;

    private final Context context;
    private final NotificationHelper notificationHelper;
    private final OkHttpClient httpClient;

    public DownloadWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
        this.context = context.getApplicationContext();
        this.notificationHelper = new NotificationHelper(this.context);
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .followRedirects(true)
                .build();
    }

    @NonNull
    @Override
    public Result doWork() {
        String downloadId = getInputData().getString(KEY_DOWNLOAD_ID);
        String rawUrl = getInputData().getString(KEY_URL);
        String mediaType = getInputData().getString(KEY_MEDIA_TYPE);
        String jobType = getInputData().getString(KEY_JOB_TYPE);
        String inputUsername = getInputData().getString(KEY_USERNAME);
        String highlightId = getInputData().getString(KEY_HIGHLIGHT_ID);
        String highlightName = getInputData().getString(KEY_HIGHLIGHT_NAME);
        String mediaId = getInputData().getString(KEY_MEDIA_ID);
        String itemsJson = getInputData().getString(KEY_ITEMS_JSON);

        if (downloadId == null) {
            downloadId = "inst_" + System.currentTimeMillis();
        }
        if (jobType == null || jobType.isEmpty()) {
            jobType = JOB_MEDIA;
        }

        final String id = downloadId;
        int notificationId = NotificationHelper.getNotificationIdForDownload(id);

        JSONObject initial = new JSONObject();
        put(initial, "originalUrl", rawUrl);
        put(initial, "mediaType", mediaType != null ? mediaType : jobType);
        put(initial, "jobType", jobType);
        put(initial, "username", inputUsername);
        put(initial, "itemsJson", itemsJson);
        put(initial, "highlightId", highlightId);
        put(initial, "highlightName", highlightName);
        put(initial, "mediaId", mediaId);
        put(initial, "status", "PROCESSING");
        put(initial, "progress", 0);
        put(initial, "error", null);

        DownloadStore.upsert(context, id, initial);
        DownloadManagerModule.broadcastStatusChange(id, "PROCESSING", null, null, null,
                mediaType != null ? mediaType : jobType, null);

        try {
            NotificationCompat.Builder notifBuilder = notificationHelper.createProgressNotificationBuilder(
                    "Resolving media...", 0, jobType, 0, 0);
            ForegroundInfo foregroundInfo;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                foregroundInfo = new ForegroundInfo(
                        notificationId,
                        notifBuilder.build(),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                );
            } else {
                foregroundInfo = new ForegroundInfo(notificationId, notifBuilder.build());
            }
            setForegroundAsync(foregroundInfo);
        } catch (Exception ignored) {
            // Some foreground restrictions may apply; continue as a normal worker.
        }

        // -----------------------------------------------------------------
        // Resolve the job into a list of concrete media items
        // -----------------------------------------------------------------
        Job job = new Job();
        job.jobType = jobType;

        try {
            resolveJob(job, jobType, rawUrl, inputUsername, highlightId, highlightName, mediaId, itemsJson);
        } catch (Exception e) {
            job.error = "Could not resolve media: " + safeMessage(e);
            job.transientError = e instanceof IOException;
        }

        if (job.items.isEmpty()) {
            String error = job.error != null ? job.error : "No downloadable media was found.";
            failJob(id, rawUrl, jobType, job.username, error, job.loginRequired, job.transientError, notificationId);
            if (job.transientError && getRunAttemptCount() < 2) {
                return Result.retry();
            }
            return Result.failure(new Data.Builder().putString("error", error).build());
        }

        // -----------------------------------------------------------------
        // Download every item
        // -----------------------------------------------------------------
        int total = job.items.size();
        JSONObject resolvedUpdate = new JSONObject();
        put(resolvedUpdate, "status", "DOWNLOADING");
        put(resolvedUpdate, "totalItems", total);
        put(resolvedUpdate, "completedItems", 0);
        put(resolvedUpdate, "username", job.username);
        DownloadStore.upsert(context, id, resolvedUpdate);
        DownloadManagerModule.broadcastStatusChange(id, "DOWNLOADING", null, null,
                job.items.get(0).thumbnailUrl, jobType, null);

        String subPath = FileNames.storageSubPath(JOB_PROFILE.equals(jobType), job.username, highlightName);

        int completed = 0;
        int failed = 0;
        String lastError = null;
        String firstFileUri = null;
        String firstFilename = null;
        String firstThumbnail = null;
        boolean transientFailure = false;

        for (int i = 0; i < total; i++) {
            if (isStopped()) {
                notificationHelper.dismissNotification(notificationId);
                return Result.failure();
            }

            MediaItem item = job.items.get(i);
            if (item.suggestedFilename == null || item.suggestedFilename.isEmpty()) {
                boolean isVideo = item.mimeType != null && item.mimeType.contains("video");
                item.suggestedFilename = FileNames.mediaName(
                        job.username,
                        item.shortcode,
                        i + 1,
                        total,
                        FileNames.extensionFor(item.mimeType, isVideo)
                );
            }

            JSONObject itemUpdate = new JSONObject();
            put(itemUpdate, "status", "DOWNLOADING");
            put(itemUpdate, "currentItem", i + 1);
            put(itemUpdate, "totalItems", total);
            put(itemUpdate, "filename", item.suggestedFilename);
            put(itemUpdate, "thumbnailUrl", item.thumbnailUrl);
            DownloadStore.upsert(context, id, itemUpdate);
            DownloadManagerModule.broadcastStatusChange(id, "DOWNLOADING", null, item.suggestedFilename,
                    item.thumbnailUrl, jobType, null);

            try {
                String fileUri = downloadSingle(
                        id,
                        item,
                        i + 1,
                        total,
                        subPath,
                        notificationId,
                        jobType
                );

                completed++;
                if (firstFileUri == null) {
                    firstFileUri = fileUri;
                    firstFilename = item.suggestedFilename;
                    firstThumbnail = item.thumbnailUrl;
                }

                JSONObject successUpdate = new JSONObject();
                int overall = (int) ((completed * 100.0) / total);
                put(successUpdate, "progress", overall);
                put(successUpdate, "completedItems", completed);
                put(successUpdate, "fileUri", firstFileUri);
                put(successUpdate, "filename", firstFilename);
                put(successUpdate, "thumbnailUrl", firstThumbnail);
                put(successUpdate, "error", null);
                DownloadStore.upsert(context, id, successUpdate);
                DownloadManagerModule.broadcastProgress(id, overall, 0, 0, "DOWNLOADING");

            } catch (ItemFailure failure) {
                failed++;
                lastError = failure.getMessage();
                transientFailure = transientFailure || failure.transientError;

                JSONObject failureUpdate = new JSONObject();
                put(failureUpdate, "error", lastError);
                DownloadStore.upsert(context, id, failureUpdate);

                if (failure.transientError && completed == 0 && getRunAttemptCount() < 2) {
                    // Retry the whole job with WorkManager backoff.
                    JSONObject retryUpdate = new JSONObject();
                    put(retryUpdate, "status", "WAITING");
                    put(retryUpdate, "error", lastError);
                    DownloadStore.upsert(context, id, retryUpdate);
                    DownloadManagerModule.broadcastStatusChange(id, "WAITING", null, null,
                            null, jobType, lastError);
                    notificationHelper.dismissNotification(notificationId);
                    return Result.retry();
                }
            } catch (Exception e) {
                failed++;
                lastError = safeMessage(e);
            }
        }

        if (isStopped()) {
            notificationHelper.dismissNotification(notificationId);
            return Result.failure();
        }

        notificationHelper.dismissNotification(notificationId);

        JSONObject finalUpdate = new JSONObject();
        put(finalUpdate, "totalItems", total);
        put(finalUpdate, "completedItems", completed);
        put(finalUpdate, "currentItem", total);
        put(finalUpdate, "fileUri", firstFileUri);
        put(finalUpdate, "filename", firstFilename);
        put(finalUpdate, "thumbnailUrl", firstThumbnail);

        if (completed == 0) {
            String error = lastError != null ? lastError : "Download failed.";
            put(finalUpdate, "status", "FAILED");
            put(finalUpdate, "progress", 0);
            put(finalUpdate, "error", error);
            DownloadStore.upsert(context, id, finalUpdate);
            DownloadManagerModule.broadcastStatusChange(id, "FAILED", null, null, null, jobType, error);
            notificationHelper.showFailureNotification(notificationId, firstFilename, error);
            notificationHelper.showToast("InstandoPlus: Download failed - " + shortError(error));
            if (transientFailure && getRunAttemptCount() < 2) {
                return Result.retry();
            }
            return Result.failure(new Data.Builder().putString("error", error).build());
        }

        if (failed > 0) {
            String error = "Downloaded " + completed + " of " + total + " files."
                    + (lastError != null ? " Last error: " + lastError : "");
            put(finalUpdate, "status", "PARTIAL");
            put(finalUpdate, "progress", 100);
            put(finalUpdate, "partial", true);
            put(finalUpdate, "error", error);
            DownloadStore.upsert(context, id, finalUpdate);
            DownloadManagerModule.broadcastStatusChange(id, "PARTIAL", firstFileUri, firstFilename,
                    firstThumbnail, jobType, error);
            notificationHelper.showPartialNotification(notificationId, completed, total, lastError);
            notificationHelper.showToast("InstandoPlus: " + completed + " of " + total + " files downloaded");
            return Result.success();
        }

        if (job.partial) {
            String error = job.error != null ? job.error
                    : "Only the publicly available part of this profile could be downloaded.";
            put(finalUpdate, "status", "PARTIAL");
            put(finalUpdate, "progress", 100);
            put(finalUpdate, "partial", true);
            put(finalUpdate, "error", error);
            DownloadStore.upsert(context, id, finalUpdate);
            DownloadManagerModule.broadcastStatusChange(id, "PARTIAL", firstFileUri, firstFilename,
                    firstThumbnail, jobType, error);
            notificationHelper.showPartialNotification(notificationId, completed, total, error);
            notificationHelper.showToast("InstandoPlus: " + completed + " files downloaded (partial profile)");
            return Result.success();
        }

        put(finalUpdate, "status", "COMPLETED");
        put(finalUpdate, "progress", 100);
        put(finalUpdate, "error", null);
        DownloadStore.upsert(context, id, finalUpdate);
        DownloadManagerModule.broadcastStatusChange(id, "COMPLETED", firstFileUri, firstFilename,
                firstThumbnail, jobType, null);
        notificationHelper.showSuccessToast(total > 1 ? total + " files downloaded successfully!" : null);

        return Result.success();
    }

    // ---------------------------------------------------------------------
    // Job resolution
    // ---------------------------------------------------------------------

    private static class Job {
        String jobType;
        String username;
        String error;
        boolean loginRequired;
        boolean transientError;
        boolean partial;
        final List<MediaItem> items = new ArrayList<>();
    }

    private void resolveJob(Job job, String jobType, String rawUrl, String inputUsername,
                            String highlightId, String highlightName, String mediaId, String itemsJson) throws Exception {

        if (JOB_ITEMS.equals(jobType)) {
            job.username = inputUsername;
            job.items.addAll(parseItemsJson(itemsJson, inputUsername));
            if (job.items.isEmpty()) job.error = "No media items were provided.";
            return;
        }

        if (JOB_PROFILE.equals(jobType)) {
            ProfileResolver.ProfileData data = ProfileResolver.fetch(inputUsername != null ? inputUsername : rawUrl);
            job.username = data.username;
            job.loginRequired = data.loginRequired;
            job.transientError = data.transientError;

            if (data.privateAccount && !data.loggedIn) {
                job.error = "This profile is private. Connect Instagram to download accounts you follow.";
                return;
            }

            // A full-profile download is only the profile's posts/reels. The
            // profile picture is a separate manual action (profile_pic job), so we
            // never fall back to downloading a single blurry profile picture here.
            job.items.addAll(data.items);

            // Posts whose direct media URL was not embedded in the public page.
            int resolved = 0;
            for (String shortcode : data.pendingShortcodes) {
                if (isStopped() || resolved >= 60) break;
                MediaResolver.MediaResult post = MediaResolver.resolve(
                        "https://www.instagram.com/p/" + shortcode + "/", context);
                if (post.status == MediaResolver.Status.SUCCESS && !post.items.isEmpty()) {
                    for (MediaItem item : post.items) {
                        item.shortcode = shortcode;
                        item.username = data.username;
                        job.items.add(item);
                    }
                }
                resolved++;
            }

            applyProfileFilenames(job.items, data.username);

            if (job.items.isEmpty()) {
                job.error = data.error != null ? data.error
                        : "No downloadable posts were found for this profile. "
                        + "Connect Instagram if Instagram is hiding the feed.";
            } else {
                job.partial = data.partial;
                if (data.error != null) {
                    job.error = data.error;
                }
            }
            return;
        }

        if (JOB_PROFILE_PICTURE.equals(jobType)) {
            ProfileResolver.ProfileData data = ProfileResolver.fetchProfilePicture(
                    inputUsername != null ? inputUsername : rawUrl);
            job.username = data.username;
            job.loginRequired = data.loginRequired;
            job.transientError = data.transientError;
            if (data.profilePicUrl == null) {
                job.error = data.error != null ? data.error : "Profile picture not found.";
                return;
            }
            MediaItem pic = new MediaItem();
            pic.downloadUrl = data.profilePicUrl;
            pic.mimeType = "image/jpeg";
            pic.mediaType = "profile_pic";
            pic.username = data.username;
            pic.thumbnailUrl = data.profilePicUrl;
            pic.suggestedFilename = FileNames.profilePictureName(data.username);
            job.items.add(pic);
            return;
        }

        if (JOB_STORY.equals(jobType)) {
            if (itemsJson != null && !itemsJson.isEmpty() && !"[]".equals(itemsJson)) {
                job.username = inputUsername;
                job.items.addAll(parseItemsJson(itemsJson, inputUsername));
                return;
            }

            StoryResolver.Result<MediaItem> result = StoryResolver.resolveStory(
                    rawUrl != null ? rawUrl : mediaId, inputUsername);
            job.loginRequired = result.loginRequired;
            job.transientError = result.transientError;
            job.username = inputUsername;
            if (result.data == null) {
                job.error = result.error != null ? result.error : "Story media could not be resolved.";
                return;
            }
            job.username = result.data.username != null ? result.data.username : inputUsername;
            job.items.add(result.data);
            return;
        }

        if (JOB_HIGHLIGHT.equals(jobType)) {
            if (itemsJson != null && !itemsJson.isEmpty() && !"[]".equals(itemsJson)) {
                job.username = inputUsername;
                job.items.addAll(parseItemsJson(itemsJson, inputUsername));
                return;
            }

            StoryResolver.Result<List<MediaItem>> result = StoryResolver.fetchHighlight(
                    highlightId, highlightName, inputUsername);
            job.loginRequired = result.loginRequired;
            job.transientError = result.transientError;
            job.username = inputUsername;
            if (result.data == null || result.data.isEmpty()) {
                job.error = result.error != null ? result.error : "Highlight media could not be resolved.";
                return;
            }
            job.items.addAll(result.data);
            return;
        }

        // Default: a single Reel/Post/direct URL.
        MediaResolver.MediaResult resolved = MediaResolver.resolve(rawUrl, context);
        job.username = resolved.username;
        job.loginRequired = resolved.loginRequired;
        job.transientError = resolved.transientError;
        if (resolved.status != MediaResolver.Status.SUCCESS || resolved.items.isEmpty()) {
            job.error = resolved.errorMessage != null ? resolved.errorMessage
                    : "Could not extract downloadable media stream.";
            return;
        }
        job.items.addAll(resolved.items);
    }

    // ---------------------------------------------------------------------
    // Downloading one item
    // ---------------------------------------------------------------------

    private static class ItemFailure extends Exception {
        final boolean transientError;

        ItemFailure(String message, boolean transientError) {
            super(message);
            this.transientError = transientError;
        }
    }

    private String downloadSingle(String downloadId, MediaItem item, int itemIndex, int total,
                                  String subPath, int notificationId, String jobType) throws Exception {

        MediaStoreHelper.MediaSaveTarget saveTarget = null;
        try {
            Request request = new Request.Builder()
                    .url(item.downloadUrl)
                    .header("User-Agent", MediaResolver.DESKTOP_UA)
                    .header("Accept", "*/*")
                    .header("Referer", InstagramApi.BASE_URL + "/")
                    .build();

            Response response = httpClient.newCall(request).execute();
            if (!response.isSuccessful()) {
                boolean transientError = response.code() >= 500 || response.code() == 408 || response.code() == 429;
                String error = response.code() == 401 || response.code() == 403
                        ? "Instagram rejected the media request (HTTP " + response.code() + ")."
                        : "HTTP error " + response.code() + " during media download";
                throw new ItemFailure(error, transientError);
            }

            ResponseBody body = response.body();
            if (body == null) {
                throw new ItemFailure("Empty response body received", true);
            }

            String contentType = body.contentType() != null ? body.contentType().toString() : "";
            if (contentType.toLowerCase().contains("text/html")) {
                notificationHelper.dismissNotification(notificationId);
                throw new ItemFailure("Instagram returned a login page instead of media. Connect your account and retry.", false);
            }

            boolean isVideo = "video".equalsIgnoreCase(item.mediaType)
                    || "reel".equalsIgnoreCase(item.mediaType)
                    || item.mimeType != null && item.mimeType.contains("video");

            saveTarget = MediaStoreHelper.prepareMediaFile(
                    context,
                    item.suggestedFilename,
                    item.mimeType,
                    isVideo,
                    subPath
            );

            InputStream inputStream = body.byteStream();
            OutputStream outputStream = saveTarget.outputStream;

            long totalBytes = body.contentLength();
            byte[] buffer = new byte[8192];
            long bytesDownloaded = 0;
            int read;
            int lastProgress = -1;

            while ((read = inputStream.read(buffer)) != -1) {
                if (isStopped()) {
                    MediaStoreHelper.discardPendingMediaFile(context, saveTarget);
                    notificationHelper.dismissNotification(notificationId);
                    throw new ItemFailure("Cancelled", false);
                }

                outputStream.write(buffer, 0, read);
                bytesDownloaded += read;

                if (totalBytes > 0) {
                    int itemPercent = (int) ((bytesDownloaded * 100) / totalBytes);
                    if (itemPercent != lastProgress) {
                        lastProgress = itemPercent;
                        int overall = (int) (((itemIndex - 1) * 100.0 + itemPercent) / total);
                        notificationHelper.updateProgressNotification(
                                notificationId,
                                item.suggestedFilename,
                                overall,
                                itemIndex,
                                total,
                                jobType
                        );
                        DownloadManagerModule.broadcastProgress(downloadId, overall, bytesDownloaded, totalBytes,
                                "DOWNLOADING", itemIndex, total, item.suggestedFilename);
                    }
                }
            }

            outputStream.flush();
            outputStream.close();
            inputStream.close();

            if (bytesDownloaded == 0) {
                MediaStoreHelper.discardPendingMediaFile(context, saveTarget);
                throw new ItemFailure("Downloaded file was empty", true);
            }

            MediaStoreHelper.publishMediaFile(context, saveTarget);

            String fileUri = saveTarget.contentUri != null ? saveTarget.contentUri.toString() : "";

            int overall = (int) ((itemIndex * 100.0) / total);
            notificationHelper.updateProgressNotification(
                    notificationId,
                    item.suggestedFilename,
                    overall,
                    itemIndex,
                    total,
                    jobType
            );

            return fileUri;

        } catch (ItemFailure failure) {
            if (saveTarget != null) {
                MediaStoreHelper.discardPendingMediaFile(context, saveTarget);
            }
            throw failure;
        } catch (IOException e) {
            if (saveTarget != null) {
                MediaStoreHelper.discardPendingMediaFile(context, saveTarget);
            }
            throw new ItemFailure("Download failed: " + safeMessage(e), true);
        } catch (Exception e) {
            if (saveTarget != null) {
                MediaStoreHelper.discardPendingMediaFile(context, saveTarget);
            }
            throw new ItemFailure("Download failed: " + safeMessage(e), false);
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private List<MediaItem> parseItemsJson(String itemsJson, String username) {
        List<MediaItem> items = new ArrayList<>();
        if (itemsJson == null) return items;

        try {
            JSONArray array = new JSONArray(itemsJson);
            int total = array.length();
            Set<String> seen = new HashSet<>();

            for (int i = 0; i < total; i++) {
                JSONObject node = array.optJSONObject(i);
                if (node == null) continue;

                String url = node.optString("url", null);
                if (url == null) url = node.optString("downloadUrl", null);
                if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) continue;
                if (!seen.add(url)) continue;

                String mime = node.optString("mimeType", "image/jpeg");
                boolean isVideo = node.optBoolean("isVideo", false) || mime.contains("video");
                String filename = node.optString("filename", null);
                if (filename == null) filename = node.optString("suggestedFilename", null);

                MediaItem item = new MediaItem();
                item.downloadUrl = MediaResolver.cleanCdnVideoUrl(url);
                item.mimeType = isVideo ? "video/mp4" : mime;
                item.mediaType = node.optString("mediaType", isVideo ? "video" : "image");
                item.username = username;
                item.thumbnailUrl = node.optString("thumbnailUrl", null);
                item.shortcode = node.optString("shortcode", null);
                item.index = i + 1;
                item.total = total;
                item.suggestedFilename = filename != null && !filename.isEmpty()
                        ? filename.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_")
                        : FileNames.mediaName(
                        username,
                        item.shortcode,
                        i + 1,
                        total,
                        FileNames.extensionFor(item.mimeType, isVideo)
                );
                items.add(item);
            }
        } catch (Exception ignored) {}

        return items;
    }

    /**
     * Applies profile-wide carousel numbering based on each post's shortcode.
     */
    private void applyProfileFilenames(List<MediaItem> items, String username) {
        Map<String, Integer> totals = new HashMap<>();
        for (MediaItem item : items) {
            String key = item.shortcode != null ? item.shortcode : "profile";
            Integer current = totals.get(key);
            totals.put(key, current == null ? 1 : current + 1);
        }

        Map<String, Integer> seen = new HashMap<>();
        for (MediaItem item : items) {
            String key = item.shortcode != null ? item.shortcode : "profile";
            Integer total = totals.get(key);
            Integer index = seen.get(key);
            int next = index == null ? 1 : index + 1;
            seen.put(key, next);

            boolean isVideo = item.mimeType != null && item.mimeType.contains("video");
            if (item.mediaType != null && item.mediaType.equals("profile_pic")) {
                item.suggestedFilename = FileNames.profilePictureName(username);
                continue;
            }
            if (item.suggestedFilename != null && item.suggestedFilename.contains("_profile_picture")) {
                continue;
            }

            item.suggestedFilename = FileNames.mediaName(
                    username,
                    item.shortcode,
                    next,
                    total != null ? total : 1,
                    FileNames.extensionFor(item.mimeType, isVideo)
            );
        }
    }

    private void failJob(String id, String rawUrl, String jobType, String username,
                         String error, boolean loginRequired, boolean transientError, int notificationId) {
        JSONObject update = new JSONObject();
        put(update, "originalUrl", rawUrl);
        put(update, "mediaType", jobType);
        put(update, "jobType", jobType);
        put(update, "username", username);
        put(update, "status", "FAILED");
        put(update, "progress", 0);
        put(update, "error", error);
        put(update, "loginRequired", loginRequired);
        DownloadStore.upsert(context, id, update);

        DownloadManagerModule.broadcastStatusChange(id, "FAILED", null, null, null, jobType, error);
        notificationHelper.showFailureNotification(notificationId, null, error);
        notificationHelper.showToast("InstandoPlus: " + shortError(error));
    }

    private static String shortError(String error) {
        if (error == null) return "Download failed";
        return error.length() > 120 ? error.substring(0, 117) + "..." : error;
    }

    private static String safeMessage(Throwable throwable) {
        if (throwable == null || throwable.getMessage() == null) return "Unknown error";
        return throwable.getMessage();
    }

    private static void put(JSONObject object, String key, Object value) {
        try {
            object.put(key, value == null ? JSONObject.NULL : value);
        } catch (Exception ignored) {}
    }

    @Override
    public void onStopped() {
        try {
            String id = getInputData().getString(KEY_DOWNLOAD_ID);
            if (id != null) {
                JSONObject update = new JSONObject();
                put(update, "status", "CANCELLED");
                put(update, "error", "Cancelled");
                DownloadStore.upsert(context, id, update);
                DownloadManagerModule.broadcastStatusChange(id, "CANCELLED", null, null, null,
                        getInputData().getString(KEY_JOB_TYPE), "Cancelled");
                notificationHelper.dismissNotification(NotificationHelper.getNotificationIdForDownload(id));
            }
        } catch (Exception ignored) {}
        super.onStopped();
    }
}
