# InstandoPlus 📥

> React Native & Native Android Instagram Reels / Photos Downloader

**InstandoPlus** is a personal-use Android app that downloads public Instagram **Reels** and **photo / video posts** straight to your phone's gallery — either from a pasted link or from the Android share sheet.

- **Version:** v3.7 (build 13)
- **Package:** `com.instandoplus` (installs alongside the original `com.instando` Instando app)
- **Storage:** `DCIM/InstandoPlus/`

> Only Instagram **Reels** and **photo / video posts** (plus direct media links) are supported. Stories, highlights, profile pictures and full-profile downloads were removed.

---

## ✨ What's New in v3.7

| Feature | Details |
|---|---|
| **True full-resolution photos & carousels** | Photo posts and every carousel slide now save at their original full resolution and aspect ratio. Fixed the candidate-selection bug that saved 150x150 thumbnails for carousels and 640x640 cropped images for single photos. |
| **Full-res carousel extraction everywhere** | Parses full-resolution candidates from Instagram's Polaris carousel payloads, single-photo post nodes and the escaped embed `contextJSON`, preferring original images over proportional, square-cropped or cropped renditions. |
| **No cropped fallbacks** | Rejects cropped `og:image` previews and tiny thumbnails as download sources. The SaveInsta fallback reads download anchors regardless of attribute order and picks only the largest quality option per photo, and the WebView fallback prefers full-resolution images. |
| **Faster photo & carousel downloads** | Photo carousel slides download in parallel (up to 8 at once within one job) and the resolver prefers direct Instagram CDN links over the slower public gateway, so multi-photo posts finish much faster. |
| **Fixed HTTP 403 on photo posts** | Instagram CDN image URLs are signed. InstandoPlus now preserves the signed URL (including `stp=...` resize hints) instead of stripping parameters, which previously made Instagram reject post photos with HTTP 403. |
| **One-at-a-time download queue** | A single WorkManager chain guarantees strictly one active download job at a time. Additional links stay queued and display **Waiting in queue…** until the active job finishes, fails or is cancelled. |
| **More reliable downloads** | Resolution and individual slides retry automatically on transient failures, expired/rejected links are refreshed (with a fresh public-gateway link fallback), and failed jobs never block the rest of the queue. |
| **Splash screen** | Opening the app shows a dedicated full-screen branded splash screen (dark blue/purple gradient, InstandoPlus icon and wordmark, tagline, animated loading bar) for about 2 seconds before the Home screen opens. A matching native launch screen (Android 12+ system splash and pre-Android 12 launch drawable) avoids any white flash, and the Home screen is not mounted until the splash finishes. |
| **Automatic updates (OTA)** | On launch the app checks `update.json` on GitHub for a newer `versionCode`, downloads the APK automatically with progress, verifies its SHA-256, and shows a one-tap **Install update** prompt that opens Android's system installer. A **Check for Updates** button also lives in Settings. |
| **Clear downloaded cards** | A green **"Clear downloaded"** button sits next to Retry all failed in the Downloads tab. It clears only successfully downloaded cards from history (with confirmation), keeps failed downloads so they can be retried, and never deletes the actual downloaded files in your gallery. |
| **App icon in header** | The Home header now shows the real InstandoPlus launcher icon instead of the old placeholder glyph. |
| **Updated Settings & Info** | The in-app info section documents the history controls (✕ remove, long-press copy, retry-all-failed, Clear downloaded), gestures, filename rules, theme toggle and privacy details. |
| **Remove history cards** | Tap the **✕** in the top-right corner of a history card to remove it from the list. The downloaded file stays in your gallery. |
| **Long-press to copy link** | Tap and hold any download card to copy that post/reel URL back to the clipboard. |
| **Retry all failed** | A red **"Retry all failed"** button appears at the top of the Downloads tab whenever failed/cancelled downloads exist. |
| **First-launch changelog** | A scrollable "What's New" dialog appears once per app version (persisted in AsyncStorage). |
| **Light & dark mode** | Switch the whole UI between dark and light themes from **Settings → Appearance**. The choice is saved on-device. |
| **Reliable username filenames** | Stronger uploader detection from oEmbed, embed pages, page HTML, profile links and gateway responses. |

### Previously fixed

- **Full-frame photos (no 1:1 crop)** — photos use the original-aspect `display_url` (or the largest candidate). Instagram's signed CDN image URLs are kept intact (including `stp=...` resize hints), because stripping them invalidates the signature and makes Instagram return HTTP 403.
- **Username-based filenames** — files are saved as `{username}_{month}_{day}_{year}_{6-digit-random}.{ext}` using the download date, e.g. `aim9x_12_8_26_483920.mp4`. The `instagram_...` prefix is only used when the uploader handle cannot be resolved.
- **Unique package** — `com.instandoplus` lets InstandoPlus install alongside the original Instando app.
- **New launcher icon** — navy background, gradient frame, white download arrow/tray; includes adaptive icons for all densities.

---

## 🌟 User Flows

### 1. Share-to-Download (zero click)
1. Open Instagram and select any public Reel or Post.
2. Tap **Share** and choose **InstandoPlus**.
3. `ShareReceiverActivity` receives the link and starts a **WorkManager** background download immediately.
4. The app UI does not open; an ongoing notification shows progress.
5. The file is published to **MediaStore** under `DCIM/InstandoPlus/`, so it appears right away in Gallery / Google Photos.
6. A toast/notification confirms completion.

### 2. Manual Download
1. Open InstandoPlus.
2. Paste an Instagram link (or tap **Paste** to read the clipboard).
3. Tap **Download Now**.
4. Watch real-time status and progress in the **Current Status** card (cancel or retry from there).
5. Manage finished items: **Open**, **Share**, or **Delete** (deletes the file and record).

### 3. History Management (Downloads tab)
- **✕ (top-right of card):** remove the card from history only — the file stays in the gallery.
- **Tap and hold card:** copy the original post/reel URL.
- **Retry all failed:** red CTA at the top of the Downloads tab re-queues every failed/cancelled item.
- **Clear downloaded:** green CTA next to it removes only successfully downloaded cards (COMPLETED / PARTIAL) from history after confirmation. Failed/cancelled and active downloads stay in the list, and the actual files stay in the gallery.
- **Per-card actions:** Open / Share / Delete for finished items, Retry / Delete for failed items, Cancel for active items.

### 4. Automatic Updates (OTA)
1. On launch, InstandoPlus fetches `update.json` from the `main` branch and compares its `versionCode` with the installed APK.
2. If a newer build exists, the update APK is downloaded automatically into the app cache while a progress dialog is shown.
3. The downloaded file is verified against the manifest's SHA-256 hash.
4. Tap **Install update** — Android opens its standard install/update prompt (the first time, you may need to allow *Install unknown apps* for InstandoPlus).
5. The APK is signed with the same key and a higher `versionCode`, so it upgrades in place and keeps all downloads/history.
6. You can also trigger a manual check from **Settings → Automatic Updates → Check for Updates**.

### 5. Settings & Info
- **Appearance:** Dark mode switch + Dark / Light chips.
- **Automatic Updates:** shows the installed build and a **Check for Updates** button.
- Share-to-download guide, storage location, notification permission request, background execution info, privacy info and current build label.
- **First-launch dialog:** shows what's new and which known issues were fixed (once per version).

---

## 🏗️ Technology Stack

| Component | Technology / Implementation |
|---|---|
| **Framework** | React Native CLI 0.88.1, React 19 |
| **Language** | JavaScript (ES6+) + Java / Kotlin (Android native) |
| **Android Target** | `compileSdk`/`targetSdk` 37, `minSdk` 24 |
| **UI** | React Native StyleSheet with a dynamic light/dark theme (`ThemeContext`) |
| **Background Processing** | Android WorkManager (`androidx.work:work-runtime`) |
| **Share Receiver** | Native `ACTION_SEND` (`ShareReceiverActivity`) |
| **HTTP Engine** | OkHttp 4 |
| **Media Resolution** | Multi-layer native resolver in `MediaResolver.java`: direct links → optional authenticated API → HTML/embed scraper → SaveInsta public gateway fallback → headless WebView sniffer; signed CDN URLs are preserved |
| **Storage & Gallery** | Android MediaStore / Scoped Storage (`DCIM/InstandoPlus/`) |
| **OTA Updates** | GitHub Releases + `update.json` manifest; native `UpdateManagerModule` (OkHttp download, SHA-256 check, FileProvider installer intent) |
| **Persistence** | AsyncStorage (UI history, theme, seen-version) + SharedPreferences (`DownloadStore`) native sync |
| **Clipboard** | `@react-native-clipboard/clipboard` |

---

## 📁 Project Structure

```
InstandoPlus/
|-- src/
|   |-- components/
|   |   |-- Header.js             # Brand logo, title, version label, settings button
|   |   |-- SplashScreen.js       # Dedicated full-screen brand splash shown for ~2s before HomeScreen
|   |   |-- UrlInput.js           # Input with Paste & Clear buttons
|   |   |-- DownloadButton.js     # Primary download button with loading state
|   |   |-- DownloadProgress.js   # Active download card with progress bar
|   |   |-- DownloadItem.js       # History card: ✕ remove, long-press copy, Open/Share/Delete/Retry
|   |   |-- SettingsModal.js      # Appearance toggle, updates, tips, storage, permissions, privacy
|   |   |-- WhatsNewModal.js      # Scrollable first-launch / per-version changelog dialog
|   |   |-- UpdateModal.js        # OTA download progress + one-tap install prompt
|   |
|   |-- screens/
|   |   |-- HomeScreen.js         # Home & Downloads tabs, retry-all & clear-downloaded CTAs, modals wiring
|   |
|   |-- services/
|   |   |-- DownloadService.js    # NativeEventEmitter bridge, enqueue/retry/cancel, history remove, retry-all, clear downloaded
|   |   |-- UpdateService.js      # Update manifest check, APK download progress, installer bridge
|   |   |-- MediaResolver.js      # JS helper mirror of link validation
|   |   |-- StorageService.js     # Native open / share / delete file bridges
|   |
|   |-- database/
|   |   |-- DownloadDatabase.js   # AsyncStorage history with native sync / merge
|   |
|   |-- utils/
|   |   |-- urlValidator.js       # Reels/posts/direct-link extraction & validation
|   |   |-- formatters.js         # Bytes, dates, status & job-type formatters
|   |
|   |-- constants/
|   |   |-- appInfo.js            # App version/build label (kept in sync with Gradle)
|   |
|   |-- theme/
|       |-- colors.js             # Dark & light palettes
|       |-- ThemeContext.js       # Theme provider, AsyncStorage persistence, toggleTheme()
|       |-- spacing.js            # Radii, margins, padding standards
|
|-- android/app/src/main/java/com/instando/
|   |-- ShareReceiverActivity.java   # Invisible share-sheet entry point
|   |-- DownloadWorker.java          # WorkManager queued downloader (one job at a time, parallel carousel slides, retries)
|   |-- DownloadManagerModule.java   # React Native NativeModule bridge
|   |-- UpdateManagerModule.java    # OTA APK download, SHA-256 verify, installer intent
|   |-- DownloadManagerPackage.java  # ReactPackage registration
|   |-- DownloadStore.java           # SharedPreferences native history
|   |-- MediaResolver.java           # Native HTTP resolution engine; preserves signed CDN URLs
|   |-- InstagramParser.java         # Parses media JSON/HTML, picks best image, username extraction
|   |-- FileNames.java               # Filename & folder rules
|   |-- MediaStoreHelper.java        # Scoped Storage MediaStore publisher
|   |-- NotificationHelper.java      # Android 13+ notification channel
|   |-- InstagramApi.java            # Optional Instagram session helpers
|   |-- ProfileResolver.java         # Dormant profile code (not reachable from UI)
|   |-- StoryResolver.java           # Dormant story/highlight code (not reachable from UI)
|   |-- InstagramLoginActivity.java  # Dormant login UI (not reachable from UI)
|   |-- MainActivity.kt / MainApplication.kt  # Launch theme switches to AppTheme once RN starts
|   |-- res/drawable*/splash_logo.png         # Native launch splash icon (all densities)
|
|-- .github/workflows/build-apk.yml  # CI: builds debug + release APKs, publishes tags as GitHub Releases
|-- update.json                      # OTA manifest: latest versionCode, APK URL, SHA-256, notes
|-- App.js                           # SplashScreen first (~2s) -> HomeScreen (not mounted during splash)
|-- README.md
```

---

## 📝 Filename & Storage Rules

- **Folder:** all downloads are saved to `DCIM/InstandoPlus/` and indexed in MediaStore so they show up in the Gallery app.
- **Filename:** `{username}_{month}_{day}_{year}_{6-digit-random}.{ext}` using the **download date** with no zero-padding, e.g. `aim9x_12_8_26_483920.mp4`.
- **Fallback:** `instagram_{date}_{random}.{ext}` only if the uploader username cannot be resolved from any source.
- **Extension:** `mp4` for videos, otherwise derived from MIME type (`jpg`, `png`, `webp`, `gif`).

---

## 📦 Build & Run

### Prerequisites
- Node.js 20+ and npm
- JDK 17
- Android SDK with platform tools, platforms 35/37 and matching build-tools (`ANDROID_HOME` / `ANDROID_SDK_ROOT` set)

### Option A — GitHub Actions (cloud)
The workflow at `.github/workflows/build-apk.yml` runs on every push to `main` (and can be triggered manually from the **Actions** tab). It builds a debug APK and a best-effort release APK and uploads them as workflow artifacts.

### Option B — Local build
```bash
npm install

# Debug build + install on a connected device
npm run android

# Release build
cd android
./gradlew :app:assembleRelease --no-daemon
```
The APK is generated at `android/app/build/outputs/apk/release/app-release.apk`.

> The current release build is signed with the project's debug keystore (`android/app/debug.keystore`) for personal distribution. Only the source is tracked in git; `*.apk` files are ignored.

### Configuring GitHub Actions to publish OTA releases
1. Bump `versionCode`/`versionName` in `android/app/build.gradle`, `src/constants/appInfo.js` and `update.json`.
2. Commit, push to `main`, then create and push a tag:
   ```bash
   git tag v3.7-build13
   git push origin v3.7-build13
   ```
3. The workflow triggers on tags `v*`, builds the release APK, uploads it to the GitHub Release as `InstandoPlus.apk`, and the stable URL `releases/latest/download/InstandoPlus.apk` serves the newest build.
4. Put the new APK's SHA-256 in `update.json` (and commit it) so the app verifies the download before installing.
5. Keep the same signing key and an increasing `versionCode`; Android rejects updates signed with a different key.

### Tests & lint
```bash
npm test
npm run lint
```

---

## 🔒 Privacy & Notes

- **No login required:** Reels and posts download anonymously. Login UI, stories, highlights and full-profile downloads were removed; their native code remains dormant and unreachable.
- **On-device history:** download history, theme choice and seen-version flag are stored locally (AsyncStorage + SharedPreferences).
- **No analytics or ads:** no trackers, telemetry, or advertising SDKs.
- **Network:** the app talks to Instagram/public endpoints and the SaveInsta public gateway to resolve media, and checks `raw.githubusercontent.com` for the update manifest plus GitHub Releases for APKs. Download availability depends on public access and gateway status.
- **Personal use:** intended solely for personal archiving of content you are allowed to download.
