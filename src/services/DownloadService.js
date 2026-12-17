import { NativeModules, NativeEventEmitter, Platform, PermissionsAndroid } from 'react-native';
import DownloadDatabase, {
  DownloadStatus,
  JobType,
  isActiveStatus,
} from '../database/DownloadDatabase';
import { validateUrl } from '../utils/urlValidator';

const { DownloadManagerModule } = NativeModules;
const eventEmitter = DownloadManagerModule
  ? new NativeEventEmitter(DownloadManagerModule)
  : null;

function newDownloadId(prefix = 'inst') {
  return `${prefix}_${Date.now()}_${Math.random().toString(36).substring(2, 6)}`;
}

class DownloadService {
  constructor() {
    this.listeners = new Set();
    this.setupNativeListeners();
  }

  /**
   * Listens to real-time events emitted by native Android DownloadWorker / DownloadManagerModule
   */
  setupNativeListeners() {
    if (!eventEmitter) return;

    eventEmitter.addListener('onDownloadProgress', event => {
      this.handleProgressUpdate(event);
    });

    eventEmitter.addListener('onDownloadStatusChanged', event => {
      this.handleStatusUpdate(event);
    });

    eventEmitter.addListener('onDownloadQueued', event => {
      this.handleQueuedUpdate(event);
    });
  }

  /**
   * Request Android 13+ POST_NOTIFICATIONS permission
   */
  async requestNotificationPermission() {
    if (Platform.OS !== 'android') return true;
    if (Platform.Version >= 33) {
      try {
        const granted = await PermissionsAndroid.request(
          PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS,
          {
            title: 'Notification Permission',
            message:
              'InstandoPlus requires notification permission to show background download progress and completion alerts.',
            buttonPositive: 'Allow',
            buttonNegative: 'Deny',
          }
        );
        return granted === PermissionsAndroid.RESULTS.GRANTED;
      } catch (err) {
        console.warn('Notification permission error:', err);
        return false;
      }
    }
    return true;
  }

  async handleProgressUpdate(event) {
    if (!event || !event.id) return;

    const updates = {
      progress: typeof event.progress === 'number' ? event.progress : 0,
      status: event.status || DownloadStatus.DOWNLOADING,
      fileSize: event.totalBytes || 0,
    };
    if (typeof event.currentItem === 'number') updates.currentItem = event.currentItem;
    if (typeof event.totalItems === 'number') updates.totalItems = event.totalItems;
    if (event.filename) updates.filename = event.filename;

    await DownloadDatabase.updateDownload(event.id, updates);
    this.notifyListeners({ type: 'PROGRESS', data: event });
  }

  async handleStatusUpdate(event) {
    if (!event || !event.id) return;

    const finished =
      event.status === DownloadStatus.COMPLETED ||
      event.status === DownloadStatus.PARTIAL;

    const updates = {
      status: event.status,
      error: event.error || null,
      fileUri: event.fileUri || null,
      filename: event.filename || null,
      thumbnailUrl: event.thumbnailUrl || null,
      partial: event.status === DownloadStatus.PARTIAL,
      completedAt: finished ? Date.now() : null,
    };

    const jobTypes = ['media', 'profile', 'profile_pic', 'story', 'highlight', 'items'];
    const rawType = event.mediaType;

    if (event.jobType) {
      updates.jobType = event.jobType;
    } else if (rawType && jobTypes.includes(rawType)) {
      updates.jobType = rawType;
    }

    // The native bridge reuses `mediaType` for the job type on some status
    // events. Only accept it when it is a concrete media kind, otherwise keep
    // the more specific value already stored (e.g. reel/post).
    if (rawType && !jobTypes.includes(rawType)) {
      updates.mediaType = rawType;
    }

    if (event.username) updates.username = event.username;
    if (typeof event.totalItems === 'number') updates.totalItems = event.totalItems;
    if (typeof event.completedItems === 'number') updates.completedItems = event.completedItems;

    await DownloadDatabase.updateDownload(event.id, updates);
    this.notifyListeners({ type: 'STATUS_CHANGE', data: event });
  }

  async handleQueuedUpdate(event) {
    if (!event || !event.id) return;

    const existing = await DownloadDatabase.getDownloadById(event.id);
    if (existing) {
      await DownloadDatabase.updateDownload(event.id, {
        status: DownloadStatus.WAITING,
        mediaType: event.mediaType || existing.mediaType,
      });
    } else {
      await DownloadDatabase.saveDownload({
        id: event.id,
        originalUrl: event.url,
        status: DownloadStatus.WAITING,
        mediaType: event.mediaType || 'reel',
        jobType: event.jobType || event.mediaType || JobType.MEDIA,
        filename: event.filename || '',
        createdAt: Date.now(),
        progress: 0,
      });
    }
    this.notifyListeners({ type: 'QUEUED', data: event });
  }

  async _findActive(url, jobType) {
    const list = await DownloadDatabase.getDownloads();
    return (
      list.find(
        item =>
          item.originalUrl === url &&
          (!jobType || item.jobType === jobType) &&
          isActiveStatus(item.status)
      ) || null
    );
  }

  async _createRecord({ downloadId, url, jobType, mediaType, username, totalItems = 0 }) {
    return DownloadDatabase.saveDownload({
      id: downloadId,
      originalUrl: url,
      mediaType: mediaType || jobType,
      jobType,
      username: username || null,
      status: DownloadStatus.WAITING,
      progress: 0,
      totalItems,
      completedItems: 0,
      currentItem: 0,
      createdAt: Date.now(),
    });
  }

  async _markFailed(downloadId, error) {
    await DownloadDatabase.updateDownload(downloadId, {
      status: DownloadStatus.FAILED,
      error: error?.message || 'Failed to schedule native download worker',
    });
  }

  _requireModule(method) {
    if (!DownloadManagerModule || typeof DownloadManagerModule[method] !== 'function') {
      throw new Error('Native download engine is unavailable on this build.');
    }
    return DownloadManagerModule[method].bind(DownloadManagerModule);
  }

  // -------------------------------------------------------------------
  // General link enqueue (routes by link type)
  // -------------------------------------------------------------------

  /**
   * Enqueues a download from any supported link: reel, post, profile,
   * story, highlight or direct media URL.
   */
  async enqueueDownload(rawUrl) {
    const validation = validateUrl(rawUrl);
    if (!validation.isValid) {
      throw new Error(validation.error || 'Invalid URL');
    }

    switch (validation.kind) {
      case 'profile':
        return this.enqueueProfile(validation.url, validation.username);
      case 'story':
        return this.enqueueStory(validation.url, validation.username, null);
      case 'highlight':
        return this.enqueueHighlight(null, validation.highlightId, null, null);
      default:
        return this.enqueueMedia(validation.url, validation.mediaType);
    }
  }

  async enqueueMedia(url, mediaType) {
    const existing = await this._findActive(url, JobType.MEDIA);
    if (existing) {
      return {
        isDuplicate: true,
        downloadId: existing.id,
        item: existing,
        message: 'This download is already in progress.',
      };
    }

    const downloadId = newDownloadId('inst');
    const record = await this._createRecord({
      downloadId,
      url,
      jobType: JobType.MEDIA,
      mediaType: mediaType || 'reel',
    });

    try {
      const enqueue = this._requireModule('enqueueDownload');
      const nativeResult = await enqueue(downloadId, url, mediaType || 'reel');
      return { isDuplicate: false, downloadId, item: record, nativeResult };
    } catch (nativeErr) {
      await this._markFailed(downloadId, nativeErr);
      throw nativeErr;
    }
  }

  // -------------------------------------------------------------------
  // Profile / profile picture
  // -------------------------------------------------------------------

  async enqueueProfile(usernameOrUrl, username) {
    const existing = await this._findActive(usernameOrUrl, JobType.PROFILE);
    if (existing) {
      return {
        isDuplicate: true,
        downloadId: existing.id,
        item: existing,
        message: 'This profile is already being downloaded.',
      };
    }

    const downloadId = newDownloadId('profile');
    const record = await this._createRecord({
      downloadId,
      url: usernameOrUrl,
      jobType: JobType.PROFILE,
      mediaType: JobType.PROFILE,
      username,
    });

    try {
      const enqueue = this._requireModule('enqueueProfileDownload');
      const nativeResult = await enqueue(downloadId, usernameOrUrl);
      return { isDuplicate: false, downloadId, item: record, nativeResult };
    } catch (nativeErr) {
      await this._markFailed(downloadId, nativeErr);
      throw nativeErr;
    }
  }

  async enqueueProfilePicture(usernameOrUrl, username) {
    const existing = await this._findActive(usernameOrUrl, JobType.PROFILE_PICTURE);
    if (existing) {
      return {
        isDuplicate: true,
        downloadId: existing.id,
        item: existing,
        message: 'This profile picture is already downloading.',
      };
    }

    const downloadId = newDownloadId('pfp');
    const record = await this._createRecord({
      downloadId,
      url: usernameOrUrl,
      jobType: JobType.PROFILE_PICTURE,
      mediaType: JobType.PROFILE_PICTURE,
      username,
      totalItems: 1,
    });

    try {
      const enqueue = this._requireModule('enqueueProfilePictureDownload');
      const nativeResult = await enqueue(downloadId, usernameOrUrl);
      return { isDuplicate: false, downloadId, item: record, nativeResult };
    } catch (nativeErr) {
      await this._markFailed(downloadId, nativeErr);
      throw nativeErr;
    }
  }

  // -------------------------------------------------------------------
  // Stories / highlights
  // -------------------------------------------------------------------

  async enqueueStory(storyUrl, username, itemsJson, totalItems = 0) {
    const key = storyUrl || `story_${Date.now()}`;
    const existing = await this._findActive(key, JobType.STORY);
    if (existing) {
      return {
        isDuplicate: true,
        downloadId: existing.id,
        item: existing,
        message: 'This story is already downloading.',
      };
    }

    const downloadId = newDownloadId('story');
    const record = await this._createRecord({
      downloadId,
      url: key,
      jobType: JobType.STORY,
      mediaType: JobType.STORY,
      username,
      totalItems,
    });

    try {
      const enqueue = this._requireModule('enqueueStoryDownload');
      const nativeResult = await enqueue(downloadId, storyUrl, username, itemsJson);
      return { isDuplicate: false, downloadId, item: record, nativeResult };
    } catch (nativeErr) {
      await this._markFailed(downloadId, nativeErr);
      throw nativeErr;
    }
  }

  async enqueueHighlight(username, highlightId, highlightName, itemsJson, totalItems = 0) {
    const existing = await this._findActive(
      highlightId || highlightName || username,
      JobType.HIGHLIGHT
    );
    if (existing) {
      return {
        isDuplicate: true,
        downloadId: existing.id,
        item: existing,
        message: 'This highlight is already downloading.',
      };
    }

    const downloadId = newDownloadId('highlight');
    const record = await this._createRecord({
      downloadId,
      url: highlightId || highlightName || username,
      jobType: JobType.HIGHLIGHT,
      mediaType: JobType.HIGHLIGHT,
      username,
      totalItems,
    });

    try {
      const enqueue = this._requireModule('enqueueHighlightDownload');
      const nativeResult = await enqueue(
        downloadId,
        username,
        highlightId,
        highlightName,
        itemsJson
      );
      return { isDuplicate: false, downloadId, item: record, nativeResult };
    } catch (nativeErr) {
      await this._markFailed(downloadId, nativeErr);
      throw nativeErr;
    }
  }

  /**
   * Downloads already-resolved media items (stories/highlight grids).
   */
  async enqueueItems(itemsJson, jobType, username, highlightName, totalItems = 0) {
    const downloadId = newDownloadId(jobType || 'items');
    const record = await this._createRecord({
      downloadId,
      url: `${jobType || 'items'}://${username || 'instagram'}/${Date.now()}`,
      jobType: jobType || JobType.ITEMS,
      mediaType: jobType || JobType.ITEMS,
      username,
      totalItems,
    });

    try {
      const enqueue = this._requireModule('enqueueItems');
      const nativeResult = await enqueue(
        downloadId,
        itemsJson,
        jobType || JobType.ITEMS,
        username,
        highlightName
      );
      return { isDuplicate: false, downloadId, item: record, nativeResult };
    } catch (nativeErr) {
      await this._markFailed(downloadId, nativeErr);
      throw nativeErr;
    }
  }

  // -------------------------------------------------------------------
  // Retry / cancel
  // -------------------------------------------------------------------

  async retryDownload(downloadId) {
    const retry = this._requireModule('retryDownload');
    const result = await retry(downloadId);

    // Native already reset the persisted record to WAITING (and emitted the
    // event) before scheduling. Pull native state instead of force-writing
    // WAITING here, otherwise a fast worker could already be DOWNLOADING or
    // COMPLETED and we would overwrite that progress.
    try {
      await this.syncHistory();
    } catch (e) {
      console.warn('Failed to sync retried download:', e);
    }

    return result;
  }

  async cancelDownload(downloadId) {
    const cancel = this._requireModule('cancelDownload');
    const result = await cancel(downloadId);

    await DownloadDatabase.updateDownload(downloadId, {
      status: DownloadStatus.CANCELLED,
      error: 'Cancelled',
    });

    return result;
  }

  // -------------------------------------------------------------------
  // History management
  // -------------------------------------------------------------------

  /**
   * Removes a download record from both JS and native history without
   * touching the downloaded file on disk. Active jobs are cancelled first so
   * the native worker cannot re-create the record.
   */
  async removeFromHistory(downloadId) {
    const item = await DownloadDatabase.getDownloadById(downloadId);
    if (item && isActiveStatus(item.status)) {
      try {
        await this.cancelDownload(downloadId);
      } catch (e) {
        console.warn('Cancel before remove failed:', e);
      }
    }

    if (DownloadManagerModule && typeof DownloadManagerModule.deleteDownload === 'function') {
      try {
        await DownloadManagerModule.deleteDownload(downloadId);
      } catch (e) {
        console.warn('Native history delete failed:', e);
      }
    }

    return DownloadDatabase.deleteDownload(downloadId);
  }

  /**
   * Retries every FAILED / CANCELLED download in history.
   */
  async retryAllFailed() {
    const list = await DownloadDatabase.getDownloads();
    const failed = list.filter(
      d => d.status === DownloadStatus.FAILED || d.status === DownloadStatus.CANCELLED
    );

    let succeeded = 0;
    const errors = [];
    for (const item of failed) {
      try {
        await this.retryDownload(item.id);
        succeeded += 1;
      } catch (e) {
        errors.push({ id: item.id, message: e.message || 'Retry failed' });
      }
    }

    return {
      total: failed.length,
      succeeded,
      failed: errors.length,
      errors,
    };
  }

  /**
   * Clears only successfully downloaded cards (COMPLETED / PARTIAL) from
   * history (JS + native). Failed, cancelled and active downloads stay in the
   * list, and downloaded files on disk are left untouched.
   */
  async clearAllHistory() {
    const list = await DownloadDatabase.getDownloads();
    const clearable = list.filter(
      d =>
        d.status === DownloadStatus.COMPLETED || d.status === DownloadStatus.PARTIAL
    );
    let cleared = 0;
    for (const item of clearable) {
      try {
        await this.removeFromHistory(item.id);
        cleared += 1;
      } catch (e) {
        console.warn('Failed to clear history item:', e);
      }
    }
    return { total: clearable.length, cleared };
  }

  // -------------------------------------------------------------------
  // Browsing APIs
  // -------------------------------------------------------------------

  async fetchProfile(usernameOrUrl) {
    const fetch = this._requireModule('fetchProfile');
    return fetch(usernameOrUrl);
  }

  async fetchProfilePicture(usernameOrUrl) {
    const fetch = this._requireModule('fetchProfilePicture');
    return fetch(usernameOrUrl);
  }

  async fetchStories() {
    const fetch = this._requireModule('fetchStories');
    return fetch();
  }

  async fetchHighlights(usernameOrUrl) {
    const fetch = this._requireModule('fetchHighlights');
    return fetch(usernameOrUrl);
  }

  async fetchHighlightItems(username, highlightId, highlightName) {
    const fetch = this._requireModule('fetchHighlightItems');
    return fetch(username, highlightId, highlightName);
  }

  // -------------------------------------------------------------------
  // History / session
  // -------------------------------------------------------------------

  /**
   * Synchronizes history with native storage (background downloads done while app was killed)
   */
  async syncHistory() {
    try {
      if (DownloadManagerModule && DownloadManagerModule.getAllDownloads) {
        const nativeList = await DownloadManagerModule.getAllDownloads();
        if (Array.isArray(nativeList)) {
          return await DownloadDatabase.mergeNativeDownloads(nativeList);
        }
      }
    } catch (e) {
      console.warn('Error syncing with native downloads:', e);
    }
    return await DownloadDatabase.getDownloads();
  }

  /**
   * Checks if an active Instagram session exists in CookieManager
   */
  async isInstagramLoggedIn() {
    if (DownloadManagerModule && DownloadManagerModule.isInstagramLoggedIn) {
      try {
        return await DownloadManagerModule.isInstagramLoggedIn();
      } catch (e) {
        return false;
      }
    }
    return false;
  }

  /**
   * Opens native Instagram web login activity
   */
  async openInstagramLogin() {
    if (DownloadManagerModule && DownloadManagerModule.openInstagramLogin) {
      return await DownloadManagerModule.openInstagramLogin();
    }
    return false;
  }

  /**
   * Clears Instagram session cookies
   */
  async logoutInstagram() {
    if (DownloadManagerModule && DownloadManagerModule.logoutInstagram) {
      return await DownloadManagerModule.logoutInstagram();
    }
    return true;
  }

  subscribe(listener) {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  notifyListeners(event) {
    this.listeners.forEach(listener => {
      try {
        listener(event);
      } catch (e) {
        console.warn('Listener error in DownloadService:', e);
      }
    });
  }
}

export default new DownloadService();
