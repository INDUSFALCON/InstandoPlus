package com.instando;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Invisible native Share Receiver Activity.
 * Intercepts ACTION_SEND intents directly from Instagram or other apps,
 * schedules background work via Android WorkManager, displays a quick toast,
 * and immediately finishes without ever launching the React Native UI.
 */
public class ShareReceiverActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            handleIncomingIntent(getIntent());
        } catch (Exception e) {
            Toast.makeText(this, "InstandoPlus: " + (e.getMessage() != null ? e.getMessage() : "Error processing share link"), Toast.LENGTH_SHORT).show();
        } finally {
            // Must finish immediately to return user seamlessly to Instagram
            finish();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        try {
            handleIncomingIntent(intent);
        } catch (Exception e) {
            Toast.makeText(this, "InstandoPlus: " + (e.getMessage() != null ? e.getMessage() : "Error processing share link"), Toast.LENGTH_SHORT).show();
        } finally {
            finish();
        }
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;

        String action = intent.getAction();
        String type = intent.getType();

        if (Intent.ACTION_SEND.equals(action) && type != null && type.startsWith("text/")) {
            String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (sharedText == null || sharedText.trim().isEmpty()) {
                // Check if text was passed in ClipData
                if (intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
                    CharSequence clipText = intent.getClipData().getItemAt(0).getText();
                    if (clipText != null) {
                        sharedText = clipText.toString();
                    }
                }
            }

            if (sharedText == null || sharedText.trim().isEmpty()) {
                Toast.makeText(this, "InstandoPlus: No link received.", Toast.LENGTH_SHORT).show();
                return;
            }

            // Extract valid web URL from text (removes surrounding caption, user tags, etc.)
            String extractedUrl = MediaResolver.extractUrl(sharedText);
            if (extractedUrl == null) {
                Toast.makeText(this, "InstandoPlus: No valid web link found in shared content.", Toast.LENGTH_SHORT).show();
                return;
            }

            // Normalize URL (stripping tracking query parameters like ?igsh=...)
            String normalizedUrl = MediaResolver.normalizeUrl(extractedUrl);

            // Check if already active/downloading to prevent accidental duplicates
            if (isDuplicateActive(normalizedUrl)) {
                Toast.makeText(this, "InstandoPlus: This download is already in progress.", Toast.LENGTH_SHORT).show();
                return;
            }

            // Generate unique download ID
            String downloadId = "inst_share_" + System.currentTimeMillis() + "_" + Math.abs(normalizedUrl.hashCode() % 10000);

            // Only Instagram Reels and photo/video posts are supported. Profile,
            // story and highlight downloads have been removed from the product.
            java.util.regex.Matcher mediaMatcher = java.util.regex.Pattern.compile(
                    "instagram\\.com/(?:reel|reels|p|tv|share/reel|share/p)/[A-Za-z0-9_-]+",
                    java.util.regex.Pattern.CASE_INSENSITIVE
            ).matcher(normalizedUrl);
            java.util.regex.Matcher directMediaMatcher = java.util.regex.Pattern.compile(
                    "\\.(mp4|m4v|webm|jpg|jpeg|png|webp)(\\?.*)?$",
                    java.util.regex.Pattern.CASE_INSENSITIVE
            ).matcher(normalizedUrl);

            if (!mediaMatcher.find() && !directMediaMatcher.find()) {
                Toast.makeText(
                        this,
                        "InstandoPlus: Only Instagram reels and photo posts can be downloaded.",
                        Toast.LENGTH_LONG
                ).show();
                return;
            }

            String mediaType = normalizedUrl.contains("/reel") ? "reel" : "post";

            // Enqueue native background download worker via WorkManager
            DownloadManagerModule.enqueueNativeDownload(
                    getApplicationContext(),
                    downloadId,
                    normalizedUrl,
                    mediaType
            );

            // Immediate user feedback: brief Toast
            Toast.makeText(this, "InstandoPlus: Download started...", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Checks if this URL is currently in progress in the native download store.
     */
    private boolean isDuplicateActive(String url) {
        try {
            JSONArray array = DownloadStore.getAll(this);

            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String origUrl = obj.optString("originalUrl");
                String status = obj.optString("status");
                if (url.equalsIgnoreCase(origUrl)) {
                    if ("PROCESSING".equals(status) || "RESOLVING".equals(status)
                            || "DOWNLOADING".equals(status) || "WAITING".equals(status)) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {}
        return false;
    }
}
