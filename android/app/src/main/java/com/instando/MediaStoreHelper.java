package com.instando;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MediaStoreHelper {

    public static class MediaSaveTarget {
        public Uri contentUri;
        public OutputStream outputStream;
        public String relativePath;
        public String finalFilename;
        public boolean isScopedStorage;
        public File legacyFile;
    }

    /**
     * Default generic InstandoPlus folder.
     */
    public static MediaSaveTarget prepareMediaFile(Context context, String filename, String mimeType, boolean isVideo) throws Exception {
        return prepareMediaFile(context, filename, mimeType, isVideo, FileNames.ROOT_FOLDER);
    }

    /**
     * Prepares an OutputStream in Scoped Storage (MediaStore) for saving downloaded media.
     * Sets IS_PENDING = 1 while downloading.
     *
     * All media (images and videos) share a single DCIM/InstandoPlus folder so the
     * gallery shows one album. Full profile jobs pass a "InstandoPlus/username"
     * sub-path and therefore get their own folder.
     *
     * @param subPath path relative to DCIM/, for example "InstandoPlus/username"
     */
    public static MediaSaveTarget prepareMediaFile(Context context, String filename, String mimeType, boolean isVideo, String subPath) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        MediaSaveTarget target = new MediaSaveTarget();

        String safeSubPath = sanitizeSubPath(subPath);
        String requestedName = sanitizeFilename(filename, isVideo ? "mp4" : "jpg");
        target.finalFilename = makeUniqueFilename(context, requestedName, safeSubPath, isVideo);
        target.relativePath = safeSubPath;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            target.isScopedStorage = true;
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, target.finalFilename);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType != null ? mimeType : (isVideo ? "video/mp4" : "image/jpeg"));

            String directory = Environment.DIRECTORY_DCIM + "/" + safeSubPath;
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, directory);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri collectionUri = isVideo
                    ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);

            Uri uri = resolver.insert(collectionUri, values);
            if (uri == null) {
                throw new Exception("Unable to create MediaStore entry for " + target.finalFilename);
            }

            target.contentUri = uri;
            target.outputStream = resolver.openOutputStream(uri);
            if (target.outputStream == null) {
                throw new Exception("Unable to open output stream for MediaStore Uri " + uri);
            }
        } else {
            // Legacy storage for Android 9 and lower
            target.isScopedStorage = false;
            File publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
            File targetDir = new File(publicDir, safeSubPath);
            if (!targetDir.exists()) {
                targetDir.mkdirs();
            }

            File targetFile = new File(targetDir, target.finalFilename);
            target.legacyFile = targetFile;
            target.outputStream = new FileOutputStream(targetFile);
            target.contentUri = Uri.fromFile(targetFile);
        }

        return target;
    }

    /**
     * Publishes the file in MediaStore by releasing IS_PENDING = 0.
     */
    public static void publishMediaFile(Context context, MediaSaveTarget target) {
        if (target == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && target.contentUri != null) {
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                context.getContentResolver().update(target.contentUri, values, null, null);
            } catch (Exception e) {
                // Ignore if update fails
            }
        } else if (target.legacyFile != null) {
            // Trigger media scanner on legacy devices
            try {
                Intent mediaScanIntent = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE);
                mediaScanIntent.setData(Uri.fromFile(target.legacyFile));
                context.sendBroadcast(mediaScanIntent);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Cleans up pending/partial file on download failure.
     */
    public static void discardPendingMediaFile(Context context, MediaSaveTarget target) {
        if (target == null) return;
        try {
            if (target.outputStream != null) {
                target.outputStream.close();
            }
        } catch (Exception ignored) {}

        try {
            if (target.isScopedStorage && target.contentUri != null) {
                context.getContentResolver().delete(target.contentUri, null, null);
            } else if (target.legacyFile != null && target.legacyFile.exists()) {
                target.legacyFile.delete();
            }
        } catch (Exception ignored) {}
    }

    private static String sanitizeSubPath(String subPath) {
        if (subPath == null || subPath.trim().isEmpty()) {
            return FileNames.ROOT_FOLDER;
        }

        StringBuilder builder = new StringBuilder();
        String[] segments = subPath.replace('\\', '/').split("/");
        for (String segment : segments) {
            String clean = FileNames.sanitize(segment, null);
            if (clean == null) continue;
            if (builder.length() > 0) builder.append('/');
            builder.append(clean);
        }
        return builder.length() > 0 ? builder.toString() : FileNames.ROOT_FOLDER;
    }

    private static String sanitizeFilename(String name, String extension) {
        if (name == null || name.trim().isEmpty()) {
            return "instando_" + System.currentTimeMillis() + "." + extension;
        }
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_").trim();
        return clean.isEmpty() ? "instando_" + System.currentTimeMillis() + "." + extension : clean;
    }

    /**
     * Generates a collision-safe filename without destroying the readable username/shortcode format.
     */
    private static String makeUniqueFilename(Context context, String name, String subPath, boolean isVideo) {
        String base = name;
        String extension = "";

        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }

        String candidate = name;
        int counter = 1;
        while (existsInStorage(context, candidate, subPath, isVideo)) {
            candidate = base + "_" + counter + extension;
            counter++;
            if (counter > 9999) {
                candidate = base + "_" + System.currentTimeMillis() + extension;
                break;
            }
        }
        return candidate;
    }

    private static boolean existsInStorage(Context context, String displayName, String subPath, boolean isVideo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Cursor cursor = null;
            try {
                Uri collection = isVideo
                        ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);

                String directory = Environment.DIRECTORY_DCIM + "/";
                String selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                        + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
                String[] args = new String[] { displayName, directory + subPath + "%" };

                cursor = context.getContentResolver().query(
                        collection,
                        new String[] { MediaStore.MediaColumns._ID },
                        selection,
                        args,
                        null
                );
                return cursor != null && cursor.moveToFirst();
            } catch (Exception ignored) {
                return false;
            } finally {
                if (cursor != null) {
                    try {
                        cursor.close();
                    } catch (Exception ignored) {}
                }
            }
        }

        try {
            File publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
            return new File(new File(publicDir, subPath), displayName).exists();
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Launches an Intent to view the downloaded file.
     */
    public static boolean openFile(Context context, String fileUriStr, String mimeType) {
        try {
            Uri uri = Uri.parse(fileUriStr);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mimeType != null ? mimeType : "*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Launches a share sheet Intent for the downloaded file.
     */
    public static boolean shareFile(Context context, String fileUriStr, String mimeType) {
        try {
            Uri uri = Uri.parse(fileUriStr);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(mimeType != null ? mimeType : "*/*");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent, "Share media via");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Deletes the media file from device storage or MediaStore.
     */
    public static boolean deleteFile(Context context, String fileUriStr) {
        if (fileUriStr == null) return false;
        try {
            Uri uri = Uri.parse(fileUriStr);
            if ("content".equalsIgnoreCase(uri.getScheme())) {
                int deleted = context.getContentResolver().delete(uri, null, null);
                return deleted > 0;
            } else if ("file".equalsIgnoreCase(uri.getScheme())) {
                File file = new File(uri.getPath());
                return file.exists() && file.delete();
            }
        } catch (Exception ignored) {}
        return false;
    }
}
