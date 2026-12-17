package com.instando;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.webkit.CookieManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import com.facebook.react.bridge.ActivityEventListener;
import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.BaseActivityEventListener;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;
import com.facebook.react.bridge.WritableArray;
import com.facebook.react.bridge.WritableMap;
import com.facebook.react.modules.core.DeviceEventManagerModule;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.instando.MediaResolver.MediaItem;

public class DownloadManagerModule extends ReactContextBaseJavaModule {
    public static final String NAME = "DownloadManagerModule";
    private static final int REQUEST_CODE_INSTAGRAM_LOGIN = 9871;
    private static final String DOWNLOAD_QUEUE_NAME = "instando_download_queue_v1";
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static ReactApplicationContext reactContextStatic;
    private Promise loginPromise;

    private final ActivityEventListener activityEventListener = new BaseActivityEventListener() {
        @Override
        public void onActivityResult(Activity activity, int requestCode, int resultCode, Intent intent) {
            if (requestCode == REQUEST_CODE_INSTAGRAM_LOGIN) {
                if (loginPromise != null) {
                    if (resultCode == Activity.RESULT_OK) {
                        loginPromise.resolve(true);
                    } else {
                        String cookies = CookieManager.getInstance().getCookie("https://www.instagram.com");
                        boolean loggedIn = cookies != null && cookies.contains("sessionid");
                        loginPromise.resolve(loggedIn);
                    }
                    loginPromise = null;
                }
            }
        }
    };

    public DownloadManagerModule(ReactApplicationContext reactContext) {
        super(reactContext);
        reactContextStatic = reactContext;
        reactContext.addActivityEventListener(activityEventListener);
    }

    @NonNull
    @Override
    public String getName() {
        return NAME;
    }

    // ---------------------------------------------------------------------
    // Enqueue methods
    // ---------------------------------------------------------------------

    @ReactMethod
    public void enqueueDownload(String downloadId, String url, String mediaType, Promise promise) {
        try {
            enqueueMedia(getReactApplicationContext(), downloadId, url, mediaType);
            promise.resolve(queuedMap(downloadId, url, mediaType));
        } catch (Exception e) {
            promise.reject("ENQUEUE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void enqueueProfileDownload(String downloadId, String usernameOrUrl, Promise promise) {
        try {
            enqueueProfile(getReactApplicationContext(), downloadId, usernameOrUrl);
            promise.resolve(queuedMap(downloadId, usernameOrUrl, DownloadWorker.JOB_PROFILE));
        } catch (Exception e) {
            promise.reject("ENQUEUE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void enqueueProfilePictureDownload(String downloadId, String usernameOrUrl, Promise promise) {
        try {
            enqueueProfilePicture(getReactApplicationContext(), downloadId, usernameOrUrl);
            promise.resolve(queuedMap(downloadId, usernameOrUrl, DownloadWorker.JOB_PROFILE_PICTURE));
        } catch (Exception e) {
            promise.reject("ENQUEUE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void enqueueStoryDownload(String downloadId, String storyUrl, String username,
                                     @Nullable String itemsJson, Promise promise) {
        try {
            enqueueStory(getReactApplicationContext(), downloadId, storyUrl, username, itemsJson);
            promise.resolve(queuedMap(downloadId, storyUrl, DownloadWorker.JOB_STORY));
        } catch (Exception e) {
            promise.reject("ENQUEUE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void enqueueHighlightDownload(String downloadId, String username, String highlightId,
                                         String highlightName, @Nullable String itemsJson, Promise promise) {
        try {
            enqueueHighlight(getReactApplicationContext(), downloadId, username, highlightId, highlightName, itemsJson);
            promise.resolve(queuedMap(downloadId, highlightId, DownloadWorker.JOB_HIGHLIGHT));
        } catch (Exception e) {
            promise.reject("ENQUEUE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void enqueueItems(String downloadId, String itemsJson, String jobType, String username,
                             String highlightName, Promise promise) {
        try {
            if (itemsJson == null) throw new Exception("No media items supplied.");
            new JSONArray(itemsJson); // Validate early
            enqueueItemsInternal(getReactApplicationContext(), downloadId, itemsJson, jobType, username, highlightName);
            promise.resolve(queuedMap(downloadId, null, jobType));
        } catch (Exception e) {
            promise.reject("ENQUEUE_ERROR", e.getMessage());
        }
    }

    // ---------------------------------------------------------------------
    // Static helpers (also used by ShareReceiverActivity)
    // ---------------------------------------------------------------------

    public static void enqueueNativeDownload(Context context, String downloadId, String url, String mediaType) {
        enqueueMedia(context, downloadId, url, mediaType);
    }

    public static void enqueueMedia(Context context, String downloadId, String url, String mediaType) {
        Data.Builder builder = baseData(downloadId, url, DownloadWorker.JOB_MEDIA);
        if (mediaType != null) builder.putString(DownloadWorker.KEY_MEDIA_TYPE, mediaType);
        enqueue(context, downloadId, builder.build(), "media_" + safeKey(url));
    }

    public static void enqueueProfile(Context context, String downloadId, String usernameOrUrl) {
        Data.Builder builder = baseData(downloadId, usernameOrUrl, DownloadWorker.JOB_PROFILE)
                .putString(DownloadWorker.KEY_MEDIA_TYPE, DownloadWorker.JOB_PROFILE);
        if (usernameOrUrl != null) builder.putString(DownloadWorker.KEY_USERNAME, usernameOrUrl);
        enqueue(context, downloadId, builder.build(),
                "profile_" + safeKey(ProfileResolver.normalizeUsername(usernameOrUrl)));
    }

    public static void enqueueProfilePicture(Context context, String downloadId, String usernameOrUrl) {
        Data.Builder builder = baseData(downloadId, usernameOrUrl, DownloadWorker.JOB_PROFILE_PICTURE)
                .putString(DownloadWorker.KEY_MEDIA_TYPE, DownloadWorker.JOB_PROFILE_PICTURE);
        if (usernameOrUrl != null) builder.putString(DownloadWorker.KEY_USERNAME, usernameOrUrl);
        enqueue(context, downloadId, builder.build(),
                "pfp_" + safeKey(ProfileResolver.normalizeUsername(usernameOrUrl)));
    }

    public static void enqueueStory(Context context, String downloadId, String storyUrl,
                                    String username, @Nullable String itemsJson) {
        Data.Builder builder = baseData(downloadId, storyUrl, DownloadWorker.JOB_STORY)
                .putString(DownloadWorker.KEY_MEDIA_TYPE, DownloadWorker.JOB_STORY);
        if (username != null) builder.putString(DownloadWorker.KEY_USERNAME, username);
        if (itemsJson != null) builder.putString(DownloadWorker.KEY_ITEMS_JSON, itemsJson);
        enqueue(context, downloadId, builder.build(),
                "story_" + safeKey(storyUrl != null ? storyUrl : downloadId));
    }

    public static void enqueueHighlight(Context context, String downloadId, String username,
                                        String highlightId, String highlightName, @Nullable String itemsJson) {
        Data.Builder builder = baseData(downloadId, highlightId, DownloadWorker.JOB_HIGHLIGHT)
                .putString(DownloadWorker.KEY_MEDIA_TYPE, DownloadWorker.JOB_HIGHLIGHT);
        if (username != null) builder.putString(DownloadWorker.KEY_USERNAME, username);
        if (highlightId != null) builder.putString(DownloadWorker.KEY_HIGHLIGHT_ID, highlightId);
        if (highlightName != null) builder.putString(DownloadWorker.KEY_HIGHLIGHT_NAME, highlightName);
        if (itemsJson != null) builder.putString(DownloadWorker.KEY_ITEMS_JSON, itemsJson);
        enqueue(context, downloadId, builder.build(), "highlight_" + safeKey(highlightId));
    }

    public static void enqueueItemsInternal(Context context, String downloadId, String itemsJson,
                                            String jobType, String username, String highlightName) {
        Data.Builder builder = baseData(downloadId, null, jobType)
                .putString(DownloadWorker.KEY_MEDIA_TYPE, jobType)
                .putString(DownloadWorker.KEY_ITEMS_JSON, itemsJson);
        if (username != null) builder.putString(DownloadWorker.KEY_USERNAME, username);
        if (highlightName != null) builder.putString(DownloadWorker.KEY_HIGHLIGHT_NAME, highlightName);
        enqueue(context, downloadId, builder.build(), "items_" + downloadId);
    }

    private static Data.Builder baseData(String downloadId, String url, String jobType) {
        Data.Builder builder = new Data.Builder()
                .putString(DownloadWorker.KEY_DOWNLOAD_ID, downloadId)
                .putString(DownloadWorker.KEY_JOB_TYPE, jobType);
        if (url != null) {
            builder.putString(DownloadWorker.KEY_URL, url);
        }
        return builder;
    }

    private static void enqueue(Context context, String downloadId, Data data, String uniqueKey) {
        // Every queued job gets a unique request token. A retried job gets a new
        // token so its stale queued WorkRequest silently skips itself instead of
        // downloading the same media twice.
        String requestId = downloadId + "_" + UUID.randomUUID();

        Data requestData = new Data.Builder()
                .putAll(data)
                .putString(DownloadWorker.KEY_REQUEST_ID, requestId)
                .build();

        OneTimeWorkRequest workRequest = new OneTimeWorkRequest.Builder(DownloadWorker.class)
                .setInputData(requestData)
                // No network constraint: downloadSingle already retries transient
                // network failures and the queue must not get stuck behind a
                // transient connectivity state.
                .addTag("instando_download")
                .addTag(downloadId)
                .build();

        // Persist the queue metadata immediately so retries and duplicate checks
        // work even before this job reaches the front of the queue. This must be
        // written before scheduling the worker so the worker never sees a stale
        // or missing record (and can never overwrite a fast job's final status).
        try {
            JSONObject initial = new JSONObject();
            put(initial, "originalUrl", data.getString(DownloadWorker.KEY_URL));
            put(initial, "jobType", data.getString(DownloadWorker.KEY_JOB_TYPE));
            String mediaType = data.getString(DownloadWorker.KEY_MEDIA_TYPE);
            String jobType = data.getString(DownloadWorker.KEY_JOB_TYPE);
            put(initial, "mediaType", mediaType != null ? mediaType : jobType);
            put(initial, "username", data.getString(DownloadWorker.KEY_USERNAME));
            put(initial, "itemsJson", data.getString(DownloadWorker.KEY_ITEMS_JSON));
            put(initial, "highlightId", data.getString(DownloadWorker.KEY_HIGHLIGHT_ID));
            put(initial, "highlightName", data.getString(DownloadWorker.KEY_HIGHLIGHT_NAME));
            put(initial, "mediaId", data.getString(DownloadWorker.KEY_MEDIA_ID));
            put(initial, "pendingRequestId", requestId);
            put(initial, "status", "WAITING");
            put(initial, "progress", 0);
            put(initial, "completedItems", 0);
            put(initial, "currentItem", 0);
            put(initial, "error", null);
            DownloadStore.upsert(context, downloadId, initial);
        } catch (Exception ignored) {}

        // A single unique WorkManager chain guarantees strictly one active
        // download job at a time. Other downloads stay WAITING in the queue until
        // the currently running job finishes/fails/cancels. APPEND_OR_REPLACE
        // restarts the chain automatically if a previous chain was cancelled or
        // failed, so the queue can never get permanently stuck.
        WorkManager.getInstance(context).enqueueUniqueWork(
                DOWNLOAD_QUEUE_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                workRequest
        );
    }

    private static void put(JSONObject object, String key, Object value) {
        try {
            object.put(key, value == null ? JSONObject.NULL : value);
        } catch (Exception ignored) {}
    }

    private static String safeKey(String value) {
        if (value == null) return "unknown";
        return value.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "_");
    }

    private static WritableMap queuedMap(String id, String url, String mediaType) {
        WritableMap map = Arguments.createMap();
        map.putString("id", id);
        map.putString("status", "ENQUEUED");
        if (url != null) map.putString("url", url);
        if (mediaType != null) map.putString("mediaType", mediaType);
        return map;
    }

    // ---------------------------------------------------------------------
    // Retry / cancel
    // ---------------------------------------------------------------------

    @ReactMethod
    public void retryDownload(String downloadId, Promise promise) {
        EXECUTOR.execute(() -> {
            try {
                Context context = getReactApplicationContext();
                JSONObject record = DownloadStore.get(context, downloadId);
                if (record == null) {
                    promise.reject("NOT_FOUND", "That download is no longer in the history.");
                    return;
                }

                String url = record.optString("originalUrl", null);
                String jobType = record.optString("jobType", null);
                String mediaType = record.optString("mediaType", DownloadWorker.JOB_MEDIA);
                String username = emptyToNull(record.optString("username", null));
                String highlightId = emptyToNull(record.optString("highlightId", null));
                String highlightName = emptyToNull(record.optString("highlightName", null));
                String itemsJson = emptyToNull(record.optString("itemsJson", null));

                if (jobType == null || jobType.isEmpty()) {
                    if (DownloadWorker.JOB_PROFILE.equals(mediaType)) jobType = DownloadWorker.JOB_PROFILE;
                    else if (DownloadWorker.JOB_STORY.equals(mediaType)) jobType = DownloadWorker.JOB_STORY;
                    else if (DownloadWorker.JOB_HIGHLIGHT.equals(mediaType)) jobType = DownloadWorker.JOB_HIGHLIGHT;
                    else jobType = DownloadWorker.JOB_MEDIA;
                }

                // Reset the persisted record and notify the UI BEFORE scheduling the
                // worker. Scheduling first raced with fast workers: the post-enqueue
                // reset could overwrite PROCESSING / DOWNLOADING / COMPLETED and leave
                // the card stuck at "Waiting" even though the download had finished.
                JSONObject update = new JSONObject();
                update.put("status", "WAITING");
                update.put("progress", 0);
                update.put("completedItems", 0);
                update.put("currentItem", 0);
                update.put("error", JSONObject.NULL);
                update.put("partial", JSONObject.NULL);
                update.put("fileUri", JSONObject.NULL);
                update.put("filename", JSONObject.NULL);
                update.put("thumbnailUrl", JSONObject.NULL);
                DownloadStore.upsert(context, downloadId, update);
                broadcastStatusChange(downloadId, "WAITING", null, null, null, jobType, null);

                try {
                    if (DownloadWorker.JOB_PROFILE.equals(jobType)) {
                        enqueueProfile(context, downloadId, username != null ? username : url);
                    } else if (DownloadWorker.JOB_PROFILE_PICTURE.equals(jobType)) {
                        enqueueProfilePicture(context, downloadId, username != null ? username : url);
                    } else if (DownloadWorker.JOB_STORY.equals(jobType)) {
                        enqueueStory(context, downloadId, url, username, itemsJson);
                    } else if (DownloadWorker.JOB_HIGHLIGHT.equals(jobType)) {
                        enqueueHighlight(context, downloadId, username, highlightId, highlightName, itemsJson);
                    } else if (DownloadWorker.JOB_ITEMS.equals(jobType) && itemsJson != null) {
                        enqueueItemsInternal(context, downloadId, itemsJson, jobType, username, highlightName);
                    } else {
                        enqueueMedia(context, downloadId, url, mediaType);
                    }
                } catch (Exception enqueueError) {
                    String message = enqueueError.getMessage() != null
                            ? enqueueError.getMessage()
                            : "Failed to queue download.";
                    JSONObject failedUpdate = new JSONObject();
                    failedUpdate.put("status", "FAILED");
                    failedUpdate.put("error", message);
                    DownloadStore.upsert(context, downloadId, failedUpdate);
                    broadcastStatusChange(downloadId, "FAILED", null, null, null, jobType, message);
                    promise.reject("RETRY_ERROR", message);
                    return;
                }

                promise.resolve(true);
            } catch (Exception e) {
                promise.reject("RETRY_ERROR", e.getMessage());
            }
        });
    }

    @ReactMethod
    public void cancelDownload(String downloadId, Promise promise) {
        try {
            Context context = getReactApplicationContext();
            // Do NOT cancel the WorkManager chain here: that would also cancel
            // every queued download behind this one. Instead mark this record
            // CANCELLED. The active worker checks this flag while streaming and
            // stops within a few KB; queued work requests skip themselves when
            // they reach the front of the queue.
            JSONObject update = new JSONObject();
            update.put("status", "CANCELLED");
            update.put("error", "Cancelled");
            DownloadStore.upsert(context, downloadId, update);

            broadcastStatusChange(downloadId, "CANCELLED", null, null, null, null, "Cancelled");
            promise.resolve(true);
        } catch (Exception e) {
            promise.reject("CANCEL_ERROR", e.getMessage());
        }
    }

    // ---------------------------------------------------------------------
    // Browsing (runs off the UI thread)
    // ---------------------------------------------------------------------

    @ReactMethod
    public void fetchProfile(String usernameOrUrl, Promise promise) {
        EXECUTOR.execute(() -> {
            try {
                ProfileResolver.ProfileData data = ProfileResolver.fetch(usernameOrUrl);
                WritableMap map = Arguments.createMap();
                map.putString("username", data.username);
                map.putString("fullName", data.fullName != null ? data.fullName : "");
                map.putString("biography", data.biography != null ? data.biography : "");
                map.putString("profilePicUrl", data.profilePicUrl);
                map.putBoolean("isPrivate", data.privateAccount);
                map.putBoolean("partial", data.partial);
                map.putBoolean("loginRequired", data.loginRequired);
                map.putBoolean("rateLimited", data.rateLimited);
                map.putBoolean("loggedIn", data.loggedIn);
                map.putInt("postCount", data.postCount);
                map.putInt("downloadableCount", data.items.size() + data.pendingShortcodes.size());
                if (data.error != null) map.putString("error", data.error);

                WritableArray posts = Arguments.createArray();
                int limit = Math.min(data.posts.size(), 30);
                for (int i = 0; i < limit; i++) {
                    ProfileResolver.PostSummary post = data.posts.get(i);
                    WritableMap pm = Arguments.createMap();
                    if (post.shortcode != null) pm.putString("shortcode", post.shortcode);
                    if (post.url != null) pm.putString("url", post.url);
                    if (post.thumbnailUrl != null) pm.putString("thumbnailUrl", post.thumbnailUrl);
                    pm.putBoolean("isVideo", post.isVideo);
                    posts.pushMap(pm);
                }
                map.putArray("posts", posts);
                promise.resolve(map);
            } catch (Exception e) {
                promise.reject("PROFILE_ERROR", e.getMessage());
            }
        });
    }

    @ReactMethod
    public void fetchProfilePicture(String usernameOrUrl, Promise promise) {
        EXECUTOR.execute(() -> {
            try {
                ProfileResolver.ProfileData data = ProfileResolver.fetchProfilePicture(usernameOrUrl);
                WritableMap map = Arguments.createMap();
                map.putString("username", data.username);
                map.putString("fullName", data.fullName != null ? data.fullName : "");
                map.putString("profilePicUrl", data.profilePicUrl);
                map.putBoolean("loginRequired", data.loginRequired);
                map.putBoolean("rateLimited", data.rateLimited);
                if (data.error != null) map.putString("error", data.error);
                promise.resolve(map);
            } catch (Exception e) {
                promise.reject("PROFILE_PICTURE_ERROR", e.getMessage());
            }
        });
    }

    @ReactMethod
    public void fetchStories(Promise promise) {
        EXECUTOR.execute(() -> {
            try {
                StoryResolver.Result<List<InstagramParser.StoryUser>> result = StoryResolver.fetchStories();
                WritableMap map = Arguments.createMap();
                map.putBoolean("loggedIn", InstagramApi.hasSession());
                map.putBoolean("loginRequired", result.loginRequired);
                if (result.error != null) map.putString("error", result.error);

                WritableArray users = Arguments.createArray();
                if (result.data != null) {
                    for (InstagramParser.StoryUser user : result.data) {
                        WritableMap um = Arguments.createMap();
                        um.putString("username", user.username);
                        if (user.profilePicUrl != null) um.putString("profilePicUrl", user.profilePicUrl);
                        um.putInt("count", user.items.size());
                        um.putArray("items", itemsToArray(user.items));
                        users.pushMap(um);
                    }
                }
                map.putArray("users", users);
                promise.resolve(map);
            } catch (Exception e) {
                promise.reject("STORIES_ERROR", e.getMessage());
            }
        });
    }

    @ReactMethod
    public void fetchHighlights(String usernameOrUrl, Promise promise) {
        EXECUTOR.execute(() -> {
            try {
                StoryResolver.Result<List<InstagramParser.HighlightInfo>> result = StoryResolver.fetchHighlights(usernameOrUrl);
                WritableMap map = Arguments.createMap();
                map.putBoolean("loggedIn", InstagramApi.hasSession());
                map.putBoolean("loginRequired", result.loginRequired);
                if (result.error != null) map.putString("error", result.error);

                WritableArray highlights = Arguments.createArray();
                if (result.data != null) {
                    for (InstagramParser.HighlightInfo info : result.data) {
                        WritableMap hm = Arguments.createMap();
                        hm.putString("id", info.id);
                        hm.putString("title", info.title != null ? info.title : "Highlight");
                        hm.putInt("count", info.count);
                        if (info.coverUrl != null) hm.putString("coverUrl", info.coverUrl);
                        highlights.pushMap(hm);
                    }
                }
                map.putArray("highlights", highlights);
                promise.resolve(map);
            } catch (Exception e) {
                promise.reject("HIGHLIGHTS_ERROR", e.getMessage());
            }
        });
    }

    @ReactMethod
    public void fetchHighlightItems(String username, String highlightId, String highlightName, Promise promise) {
        EXECUTOR.execute(() -> {
            try {
                StoryResolver.Result<List<MediaItem>> result = StoryResolver.fetchHighlight(
                        highlightId, highlightName, username);
                WritableMap map = Arguments.createMap();
                map.putBoolean("loginRequired", result.loginRequired);
                if (result.error != null) map.putString("error", result.error);
                map.putArray("items", itemsToArray(result.data));
                promise.resolve(map);
            } catch (Exception e) {
                promise.reject("HIGHLIGHT_ITEMS_ERROR", e.getMessage());
            }
        });
    }

    private static WritableArray itemsToArray(List<MediaItem> items) {
        WritableArray array = Arguments.createArray();
        if (items == null) return array;
        for (MediaItem item : items) {
            WritableMap map = Arguments.createMap();
            map.putString("url", item.downloadUrl);
            map.putString("mediaType", item.mediaType != null ? item.mediaType : "image");
            map.putString("mimeType", item.mimeType != null ? item.mimeType : "image/jpeg");
            map.putBoolean("isVideo", item.mimeType != null && item.mimeType.contains("video"));
            if (item.suggestedFilename != null) map.putString("filename", item.suggestedFilename);
            if (item.thumbnailUrl != null) map.putString("thumbnailUrl", item.thumbnailUrl);
            if (item.shortcode != null) map.putString("shortcode", item.shortcode);
            array.pushMap(map);
        }
        return array;
    }

    // ---------------------------------------------------------------------
    // Existing history / file / session API
    // ---------------------------------------------------------------------

    @ReactMethod
    public void getAllDownloads(Promise promise) {
        try {
            JSONArray array = DownloadStore.getAll(getReactApplicationContext());
            WritableArray writableArray = Arguments.createArray();
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                writableArray.pushMap(jsonToWritableMap(obj));
            }
            promise.resolve(writableArray);
        } catch (Exception e) {
            promise.reject("FETCH_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void deleteDownload(String downloadId, Promise promise) {
        try {
            DownloadStore.remove(getReactApplicationContext(), downloadId);
            promise.resolve(true);
        } catch (Exception e) {
            promise.reject("DELETE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void openFile(String fileUri, String mimeType, Promise promise) {
        try {
            promise.resolve(MediaStoreHelper.openFile(getReactApplicationContext(), fileUri, mimeType));
        } catch (Exception e) {
            promise.reject("OPEN_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void shareFile(String fileUri, String mimeType, Promise promise) {
        try {
            promise.resolve(MediaStoreHelper.shareFile(getReactApplicationContext(), fileUri, mimeType));
        } catch (Exception e) {
            promise.reject("SHARE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void deleteFile(String fileUri, Promise promise) {
        try {
            promise.resolve(MediaStoreHelper.deleteFile(getReactApplicationContext(), fileUri));
        } catch (Exception e) {
            promise.reject("DELETE_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void isInstagramLoggedIn(Promise promise) {
        try {
            promise.resolve(InstagramApi.hasSession());
        } catch (Exception e) {
            promise.resolve(false);
        }
    }

    @ReactMethod
    public void openInstagramLogin(Promise promise) {
        Activity currentActivity = getCurrentActivity();
        if (currentActivity == null) {
            promise.reject("ACTIVITY_NULL", "Cannot open Instagram login: activity is null");
            return;
        }

        try {
            this.loginPromise = promise;
            Intent intent = new Intent(currentActivity, InstagramLoginActivity.class);
            currentActivity.startActivityForResult(intent, REQUEST_CODE_INSTAGRAM_LOGIN);
        } catch (Exception e) {
            this.loginPromise = null;
            promise.reject("LOGIN_OPEN_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void logoutInstagram(Promise promise) {
        try {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
            promise.resolve(true);
        } catch (Exception e) {
            promise.reject("LOGOUT_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void addListener(String eventName) {}

    @ReactMethod
    public void removeListeners(double count) {}

    // ---------------------------------------------------------------------
    // Events
    // ---------------------------------------------------------------------

    public static void broadcastProgress(String id, int progress, long bytesDownloaded, long totalBytes, String status) {
        broadcastProgress(id, progress, bytesDownloaded, totalBytes, status, 0, 0, null);
    }

    public static void broadcastProgress(String id, int progress, long bytesDownloaded, long totalBytes,
                                         String status, int currentItem, int totalItems, String filename) {
        if (reactContextStatic == null || !reactContextStatic.hasActiveReactInstance()) return;
        try {
            WritableMap params = Arguments.createMap();
            params.putString("id", id);
            params.putInt("progress", progress);
            params.putDouble("bytesDownloaded", bytesDownloaded);
            params.putDouble("totalBytes", totalBytes);
            params.putString("status", status);
            if (totalItems > 0) {
                params.putInt("currentItem", currentItem);
                params.putInt("totalItems", totalItems);
            }
            if (filename != null) params.putString("filename", filename);

            reactContextStatic.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter.class)
                    .emit("onDownloadProgress", params);
        } catch (Exception ignored) {}
    }

    public static void broadcastStatusChange(String id, String status, @Nullable String fileUri,
                                             @Nullable String filename, @Nullable String thumbnailUrl,
                                             @Nullable String mediaType, @Nullable String error) {
        if (reactContextStatic == null || !reactContextStatic.hasActiveReactInstance()) return;
        try {
            WritableMap params = Arguments.createMap();
            params.putString("id", id);
            params.putString("status", status);
            if (fileUri != null) params.putString("fileUri", fileUri);
            if (filename != null) params.putString("filename", filename);
            if (thumbnailUrl != null) params.putString("thumbnailUrl", thumbnailUrl);
            if (mediaType != null) params.putString("mediaType", mediaType);
            if (error != null) params.putString("error", error);

            reactContextStatic.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter.class)
                    .emit("onDownloadStatusChanged", params);
        } catch (Exception ignored) {}
    }

    public static void broadcastDownloadQueued(String id, String url, String mediaType) {
        if (reactContextStatic == null || !reactContextStatic.hasActiveReactInstance()) return;
        try {
            WritableMap params = Arguments.createMap();
            params.putString("id", id);
            if (url != null) params.putString("url", url);
            if (mediaType != null) params.putString("mediaType", mediaType);

            reactContextStatic.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter.class)
                    .emit("onDownloadQueued", params);
        } catch (Exception ignored) {}
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() || "null".equals(value) ? null : value;
    }

    private static WritableMap jsonToWritableMap(JSONObject jsonObject) {
        WritableMap map = Arguments.createMap();
        Iterator<String> iterator = jsonObject.keys();
        while (iterator.hasNext()) {
            String key = iterator.next();
            Object value = jsonObject.opt(key);
            if (value instanceof Boolean) {
                map.putBoolean(key, (Boolean) value);
            } else if (value instanceof Integer) {
                map.putInt(key, (Integer) value);
            } else if (value instanceof Long || value instanceof Double) {
                map.putDouble(key, ((Number) value).doubleValue());
            } else if (value instanceof String) {
                map.putString(key, (String) value);
            } else if (value instanceof JSONArray) {
                // Download records do not use nested arrays today; keep a safe fallback.
                map.putString(key, value.toString());
            } else if (value == JSONObject.NULL) {
                map.putNull(key);
            }
        }
        return map;
    }
}
