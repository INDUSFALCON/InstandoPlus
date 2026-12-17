import { NativeModules, NativeEventEmitter } from 'react-native';

/**
 * Manifest refreshed from the GitHub main branch. Bump versionCode (and
 * apkUrl/sha256) when publishing a new release.
 */
export const UPDATE_MANIFEST_URL =
  'https://raw.githubusercontent.com/INDUSFALCON/InstandoPlus/main/update.json';

let appVersionCode = null;

function getManager() {
  return NativeModules.UpdateManager || null;
}

export function isUpdateSupported() {
  const manager = getManager();
  return !!(manager && manager.downloadApk && manager.installApk);
}

async function getCurrentVersionCode() {
  if (appVersionCode != null) {
    return appVersionCode;
  }
  const manager = getManager();
  if (!manager || !manager.getVersionCode) {
    return null;
  }
  const code = await manager.getVersionCode();
  appVersionCode = Number(code);
  return appVersionCode;
}

/**
 * Fetches update.json and returns it only when its versionCode is newer than
 * the installed APK. Returns null when up to date or when the check fails.
 */
export async function checkForUpdate() {
  if (!isUpdateSupported() || typeof fetch !== 'function') {
    return null;
  }

  const controller = typeof AbortController === 'function' ? new AbortController() : null;
  const timer = controller ? setTimeout(() => controller.abort(), 15000) : null;
  let response;
  try {
    response = await fetch(`${UPDATE_MANIFEST_URL}?t=${Date.now()}`, {
      cache: 'no-store',
      signal: controller ? controller.signal : undefined,
    });
  } finally {
    if (timer) clearTimeout(timer);
  }

  if (!response || !response.ok) {
    throw new Error('Update server is unavailable.');
  }

  const info = await response.json();
  if (!info || typeof info.apkUrl !== 'string' || !info.apkUrl.startsWith('https://')) {
    throw new Error('Invalid update manifest.');
  }

  const currentCode = await getCurrentVersionCode();
  if (currentCode == null) {
    return null;
  }

  const latestCode = Number(info.versionCode);
  if (!Number.isFinite(latestCode) || latestCode <= currentCode) {
    return null;
  }

  return info;
}

/**
 * Downloads the APK into the app cache and verifies its SHA-256. Progress is
 * reported through onProgress({ progress, downloaded, total }).
 */
export function downloadUpdate(info, onProgress) {
  const manager = getManager();
  if (!manager || !manager.downloadApk) {
    return Promise.reject(new Error('Update manager is unavailable.'));
  }

  return new Promise((resolve, reject) => {
    let subscription = null;
    if (typeof onProgress === 'function') {
      // Native side emits through RCTDeviceEventEmitter; no native module
      // argument is needed here.
      const emitter = new NativeEventEmitter();
      subscription = emitter.addListener('UpdateProgress', event => {
        if (event) {
          onProgress(event);
        }
      });
    }

    manager
      .downloadApk(info.apkUrl, info.sha256 || '')
      .then(result => {
        if (subscription) subscription.remove();
        resolve(result);
      })
      .catch(error => {
        if (subscription) subscription.remove();
        reject(error);
      });
  });
}

export async function canInstallPackages() {
  const manager = getManager();
  if (!manager || !manager.canInstallPackages) {
    return true;
  }
  return manager.canInstallPackages();
}

/**
 * Opens the system installer. If the user has not allowed "Install unknown
 * apps" yet, opens that setting and resolves { needsPermission: true }.
 */
export async function installUpdate() {
  const manager = getManager();
  if (!manager || !manager.installApk) {
    throw new Error('Update manager is unavailable.');
  }
  return manager.installApk();
}
