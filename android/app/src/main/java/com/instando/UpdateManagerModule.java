package com.instando;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;
import com.facebook.react.bridge.WritableMap;
import com.facebook.react.modules.core.DeviceEventManagerModule;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Full-APK over-the-air update helper.
 *
 * Downloads the latest release APK into the app cache, verifies its SHA-256
 * and launches Android's package installer through our FileProvider. Android
 * always asks the user to confirm the install/update prompt; it cannot be
 * fully silent without device-owner privileges.
 */
public class UpdateManagerModule extends ReactContextBaseJavaModule {
    public static final String NAME = "UpdateManager";
    private static final String APK_FILE_NAME = "InstandoPlus.apk";
    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final String EVENT_PROGRESS = "UpdateProgress";

    private final Object clientLock = new Object();
    private Handler mainHandler;
    private OkHttpClient httpClient;
    private final AtomicBoolean downloading = new AtomicBoolean(false);
    private volatile Call currentCall;

    public UpdateManagerModule(ReactApplicationContext reactContext) {
        super(reactContext);
    }

    private Handler mainHandler() {
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
        return mainHandler;
    }

    private OkHttpClient httpClient() {
        if (httpClient == null) {
            synchronized (clientLock) {
                if (httpClient == null) {
                    httpClient = new OkHttpClient.Builder()
                            .connectTimeout(20, TimeUnit.SECONDS)
                            .readTimeout(60, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return httpClient;
    }

    @NonNull
    @Override
    public String getName() {
        return NAME;
    }

    private File updatesDir() {
        File dir = new File(getReactApplicationContext().getCacheDir(), "updates");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private File apkFile() {
        return new File(updatesDir(), APK_FILE_NAME);
    }

    @ReactMethod
    public void getVersionCode(Promise promise) {
        try {
            ReactApplicationContext ctx = getReactApplicationContext();
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode()
                    : info.versionCode;
            promise.resolve((double) code);
        } catch (Exception e) {
            promise.reject("VERSION_ERROR", e.getMessage());
        }
    }

    @ReactMethod
    public void canInstallPackages(Promise promise) {
        promise.resolve(canRequestPackageInstalls());
    }

    private boolean canRequestPackageInstalls() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return getReactApplicationContext()
                    .getPackageManager()
                    .canRequestPackageInstalls();
        }
        return true;
    }

    @ReactMethod
    public void downloadApk(String url, String expectedSha256, Promise promise) {
        if (url == null || !url.startsWith("https://")) {
            promise.reject("UPDATE_URL", "Update URL must use HTTPS.");
            return;
        }
        if (!downloading.compareAndSet(false, true)) {
            promise.reject("UPDATE_BUSY", "An update download is already in progress.");
            return;
        }

        final File target = apkFile();
        final File temp = new File(updatesDir(), APK_FILE_NAME + ".part");
        if (temp.exists()) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
        }

        Request request;
        try {
            request = new Request.Builder()
                    .url(url)
                    .header("User-Agent", "InstandoPlus")
                    .build();
        } catch (Exception e) {
            downloading.set(false);
            promise.reject("UPDATE_URL", e.getMessage());
            return;
        }

        currentCall = httpClient().newCall(request);
        currentCall.enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                downloading.set(false);
                currentCall = null;
                if (temp.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
                postReject(
                        promise,
                        "UPDATE_DOWNLOAD",
                        e.getMessage() != null ? e.getMessage() : "Could not download the update."
                );
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try (ResponseBody body = response.body()) {
                    if (!response.isSuccessful() || body == null) {
                        throw new IOException("Server returned HTTP " + response.code());
                    }

                    long total = body.contentLength();
                    try (InputStream in = body.byteStream();
                         FileOutputStream out = new FileOutputStream(temp)) {
                        byte[] buffer = new byte[16 * 1024];
                        long downloaded = 0;
                        long lastEmit = 0L;
                        int lastProgress = Integer.MIN_VALUE;
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            out.write(buffer, 0, read);
                            downloaded += read;
                            long now = System.currentTimeMillis();
                            int progress = total > 0
                                    ? (int) Math.min(100L, (downloaded * 100L) / total)
                                    : -1;
                            if (progress != lastProgress && (now - lastEmit >= 120 || progress == 100)) {
                                lastProgress = progress;
                                lastEmit = now;
                                emitProgress(progress, downloaded, total);
                            }
                        }
                        out.flush();
                    }

                    String actualSha = sha256(temp);
                    String expected = expectedSha256 != null
                            ? expectedSha256.trim().toLowerCase(Locale.US)
                            : "";
                    if (!expected.isEmpty() && !expected.equals(actualSha)) {
                        //noinspection ResultOfMethodCallIgnored
                        temp.delete();
                        throw new IOException("Downloaded update failed the integrity check.");
                    }

                    if (target.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        target.delete();
                    }
                    if (!temp.renameTo(target)) {
                        throw new IOException("Could not finalize the downloaded update.");
                    }

                    final long finalSize = target.length();
                    emitProgress(100, finalSize, finalSize);

                    WritableMap result = Arguments.createMap();
                    result.putString("path", target.getAbsolutePath());
                    result.putString("sha256", actualSha);
                    result.putDouble("size", finalSize);
                    mainHandler().post(() -> promise.resolve(result));
                } catch (Exception e) {
                    if (temp.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        temp.delete();
                    }
                    postReject(
                            promise,
                            "UPDATE_DOWNLOAD",
                            e.getMessage() != null ? e.getMessage() : "Could not download the update."
                    );
                } finally {
                    downloading.set(false);
                    currentCall = null;
                }
            }
        });
    }

    @ReactMethod
    public void installApk(Promise promise) {
        try {
            ReactApplicationContext ctx = getReactApplicationContext();
            File apk = apkFile();
            if (!apk.exists() || apk.length() == 0) {
                promise.reject(
                        "UPDATE_MISSING",
                        "No downloaded update found. Please download it again."
                );
                return;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !canRequestPackageInstalls()) {
                Intent settingsIntent = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName())
                );
                Activity activity = getCurrentActivity();
                if (activity != null) {
                    activity.startActivity(settingsIntent);
                } else {
                    settingsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(settingsIntent);
                }
                WritableMap result = Arguments.createMap();
                result.putBoolean("needsPermission", true);
                promise.resolve(result);
                return;
            }

            Uri apkUri = FileProvider.getUriForFile(
                    ctx,
                    ctx.getPackageName() + ".fileprovider",
                    apk
            );
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(apkUri, APK_MIME);
            intent.setClipData(ClipData.newRawUri("apk", apkUri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Activity activity = getCurrentActivity();
            if (activity != null) {
                activity.startActivity(intent);
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            }

            WritableMap result = Arguments.createMap();
            result.putBoolean("needsPermission", false);
            promise.resolve(result);
        } catch (Exception e) {
            promise.reject(
                    "UPDATE_INSTALL",
                    e.getMessage() != null ? e.getMessage() : "Could not start the installer."
            );
        }
    }

    private void emitProgress(int progress, long downloaded, long total) {
        WritableMap params = Arguments.createMap();
        params.putInt("progress", progress);
        params.putDouble("downloaded", downloaded);
        params.putDouble("total", total);
        mainHandler().post(() -> {
            ReactApplicationContext ctx = getReactApplicationContext();
            if (!ctx.hasActiveReactInstance()) {
                return;
            }
            ctx.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter.class)
                    .emit(EVENT_PROGRESS, params);
        });
    }

    private void postReject(Promise promise, String code, String message) {
        mainHandler().post(() -> promise.reject(code, message));
    }

    @ReactMethod
    public void addListener(String eventName) {
        // Kept for NativeEventEmitter compatibility.
    }

    @ReactMethod
    public void removeListeners(double count) {
        // Kept for NativeEventEmitter compatibility.
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        byte[] hash = digest.digest();
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(String.format(Locale.US, "%02x", b));
        }
        return hex.toString();
    }
}
