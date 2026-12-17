package com.instando;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import androidx.core.app.NotificationCompat;

public class NotificationHelper {
    public static final String CHANNEL_ID = "instando_plus_downloads";
    public static final String CHANNEL_NAME = "InstandoPlus Downloads";
    private static final int NOTIFICATION_BASE_ID = 2000;

    private final Context context;
    private final NotificationManager notificationManager;
    private long lastProgressUpdateTime = 0;

    public NotificationHelper(Context context) {
        this.context = context.getApplicationContext();
        this.notificationManager = (NotificationManager) this.context.getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Progress and status notifications for InstandoPlus media downloads");
            channel.enableVibration(false);
            channel.setShowBadge(false);
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }

    /**
     * Tapping any InstandoPlus notification opens the app so the user can see the
     * result, connect Instagram, or retry a failed profile download.
     */
    private PendingIntent openAppIntent() {
        try {
            Intent intent = new Intent(context, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            return PendingIntent.getActivity(context, 0, intent, flags);
        } catch (Exception e) {
            return null;
        }
    }

    public NotificationCompat.Builder createProgressNotificationBuilder(String filename, int progress) {
        return createProgressNotificationBuilder(filename, progress, null, 0, 0);
    }

    public NotificationCompat.Builder createProgressNotificationBuilder(String filename, int progress,
                                                                         String jobType, int currentItem, int totalItems) {
        String title = "InstandoPlus: Downloading " + jobLabel(jobType);
        String contentText = (filename != null && !filename.isEmpty()) ? filename : "Downloading...";
        if (totalItems > 1) {
            contentText = currentItem + "/" + totalItems + " \u2022 " + contentText;
        }
        contentText += " (" + progress + "%)";

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(false)
                .setPriority(NotificationCompat.PRIORITY_LOW);

        PendingIntent openApp = openAppIntent();
        if (openApp != null) builder.setContentIntent(openApp);

        if (progress >= 0 && progress <= 100) {
            builder.setProgress(100, progress, false);
        } else {
            builder.setProgress(100, 0, true);
        }

        return builder;
    }

    public void updateProgressNotification(int notificationId, String filename, int progress) {
        updateProgressNotification(notificationId, filename, progress, 0, 0, null);
    }

    public void updateProgressNotification(int notificationId, String filename, int progress,
                                           int currentItem, int totalItems, String jobType) {
        long now = System.currentTimeMillis();
        // Throttle updates to at most once every 350ms to prevent notification spam
        if (now - lastProgressUpdateTime < 350 && progress < 100 && progress > 0) {
            return;
        }
        lastProgressUpdateTime = now;

        if (notificationManager != null) {
            try {
                notificationManager.notify(notificationId,
                        createProgressNotificationBuilder(filename, progress, jobType, currentItem, totalItems).build());
            } catch (Exception e) {
                // Ignore if notifications restricted
            }
        }
    }

    private static String jobLabel(String jobType) {
        if (jobType == null) return "media";
        switch (jobType) {
            case DownloadWorker.JOB_PROFILE:
                return "profile";
            case DownloadWorker.JOB_PROFILE_PICTURE:
                return "profile picture";
            case DownloadWorker.JOB_STORY:
                return "story";
            case DownloadWorker.JOB_HIGHLIGHT:
                return "highlight";
            default:
                return "media";
        }
    }

    public void dismissNotification(int notificationId) {
        if (notificationManager != null) {
            try {
                notificationManager.cancel(notificationId);
            } catch (Exception ignored) {}
        }
    }

    public void showSuccessToast() {
        showSuccessToast(null);
    }

    public void showSuccessToast(final String message) {
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Toast.makeText(context,
                        message != null ? "InstandoPlus: " + message : "Downloaded successfully!",
                        Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
        });
    }

    public void showToast(final String message) {
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
        });
    }

    public void showFailureNotification(int notificationId, String filename, String errorMessage) {
        dismissNotification(notificationId);
        
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("InstandoPlus: Download Failed")
                .setContentText(errorMessage != null ? errorMessage : "Could not download media")
                .setStyle(new NotificationCompat.BigTextStyle().bigText(errorMessage != null ? errorMessage : "Could not download media"))
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);

        PendingIntent openApp = openAppIntent();
        if (openApp != null) builder.setContentIntent(openApp);

        if (notificationManager != null) {
            try {
                notificationManager.notify(notificationId, builder.build());
            } catch (Exception ignored) {}
        }
    }

    public void showPartialNotification(int notificationId, int completed, int total, String errorMessage) {
        dismissNotification(notificationId);

        String summary = completed + " of " + total + " files downloaded";
        String detail = errorMessage != null ? summary + "\n" + errorMessage : summary;

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("InstandoPlus: Partially completed")
                .setContentText(summary)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(detail))
                .setOngoing(false)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);

        PendingIntent openApp = openAppIntent();
        if (openApp != null) builder.setContentIntent(openApp);

        if (notificationManager != null) {
            try {
                notificationManager.notify(notificationId, builder.build());
            } catch (Exception ignored) {}
        }
    }

    public static int getNotificationIdForDownload(String downloadId) {
        if (downloadId == null) return NOTIFICATION_BASE_ID;
        return NOTIFICATION_BASE_ID + Math.abs(downloadId.hashCode() % 5000);
    }
}
