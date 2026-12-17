import React, { useState, useEffect, useCallback, useMemo, useRef } from 'react';
import {
  View,
  Text,
  StyleSheet,
  ScrollView,
  StatusBar,
  Alert,
  AppState,
  RefreshControl,
  TouchableOpacity,
  Platform,
  ToastAndroid,
} from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';
import Header from '../components/Header';
import UrlInput from '../components/UrlInput';
import DownloadButton from '../components/DownloadButton';
import DownloadProgress from '../components/DownloadProgress';
import DownloadItem from '../components/DownloadItem';
import SettingsModal from '../components/SettingsModal';
import WhatsNewModal from '../components/WhatsNewModal';
import UpdateModal from '../components/UpdateModal';
import DownloadService from '../services/DownloadService';
import * as UpdateService from '../services/UpdateService';
import DownloadDatabase, { isActiveStatus } from '../database/DownloadDatabase';
import StorageService from '../services/StorageService';
import { validateUrl } from '../utils/urlValidator';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import { APP_VERSION } from '../constants/appInfo';

const SEEN_VERSION_KEY = '@instando_seen_version';

const TABS = [
  { key: 'home', label: 'Home', icon: '🏠' },
  { key: 'downloads', label: 'Downloads', icon: '📥' },
];

const ACTIVE_STATUS_PRIORITY = {
  DOWNLOADING: 5,
  RESOLVING: 4,
  PROCESSING: 3,
  WAITING: 2,
};

/**
 * One download runs at a time; the rest wait in the queue. Prefer the job that
 * is actually downloading for the "Current Status" card so queued jobs show
 * their Waiting state in the history list instead of hiding the active one.
 */
function pickActiveDownload(list) {
  let best = null;
  let bestPriority = -1;
  for (const item of list) {
    if (!item || !isActiveStatus(item.status)) continue;
    const priority = ACTIVE_STATUS_PRIORITY[item.status] || 1;
    if (priority > bestPriority) {
      best = item;
      bestPriority = priority;
    }
  }
  return best;
}

function mimeFor(mediaType, filename) {
  if (filename) {
    if (/\.(mp4|m4v|webm|mov)$/i.test(filename)) return 'video/*';
    if (/\.(jpg|jpeg|png|webp|gif)$/i.test(filename)) return 'image/*';
  }
  return mediaType === 'image' || mediaType === 'profile_pic' ? 'image/*' : 'video/*';
}

export default function HomeScreen() {
  const insets = useSafeAreaInsets();
  const { colors, isDark } = useTheme();
  const styles = useMemo(() => createStyles(colors), [colors]);

  const [url, setUrl] = useState('');
  const [loading, setLoading] = useState(false);
  const [activeDownload, setActiveDownload] = useState(null);
  const [recentDownloads, setRecentDownloads] = useState([]);
  const [refreshing, setRefreshing] = useState(false);
  const [activeTab, setActiveTab] = useState('home');
  const [settingsVisible, setSettingsVisible] = useState(false);
  const [whatsNewVisible, setWhatsNewVisible] = useState(false);
  const [retryingAll, setRetryingAll] = useState(false);
  const [clearingAll, setClearingAll] = useState(false);

  // Auto-update (OTA) state
  const [updateInfo, setUpdateInfo] = useState(null);
  const [updateVisible, setUpdateVisible] = useState(false);
  const [updateStatus, setUpdateStatus] = useState('idle');
  const [updateProgress, setUpdateProgress] = useState({ progress: 0, downloaded: 0, total: 0 });
  const [updateError, setUpdateError] = useState('');
  const updateCheckedRef = useRef(false);
  const updateInfoRef = useRef(null);
  const updateStatusRef = useRef('idle');
  const updateDownloadSeqRef = useRef(0);

  const showToast = useCallback(message => {
    if (Platform.OS === 'android' && ToastAndroid) {
      ToastAndroid.show(message, ToastAndroid.SHORT);
    } else {
      Alert.alert('InstandoPlus', message);
    }
  }, []);

  const setUpdateStatusSafe = useCallback(status => {
    updateStatusRef.current = status;
    setUpdateStatus(status);
  }, []);

  const loadHistory = useCallback(async () => {
    try {
      const list = await DownloadService.syncHistory();
      setRecentDownloads(list);

      setActiveDownload(prev => {
        const active = pickActiveDownload(list);
        if (active) return active;
        if (prev) return list.find(d => d.id === prev.id) || null;
        return null;
      });

      const stillActive = list.some(d => isActiveStatus(d.status));
      if (!stillActive) setLoading(false);
    } catch (e) {
      console.warn('Failed to load history:', e);
    }
  }, []);

  useEffect(() => {
    loadHistory();

    DownloadService.requestNotificationPermission();

    const unsubscribe = DownloadService.subscribe(event => {
      if (event && event.type === 'PROGRESS') {
        if (event.data && event.data.id) {
          DownloadDatabase.getDownloadById(event.data.id).then(item => {
            if (item) setActiveDownload(item);
          });
        }
        return;
      }
      loadHistory();
    });

    return () => unsubscribe();
  }, [loadHistory]);

  // First-launch / new-version changelog dialog
  useEffect(() => {
    let mounted = true;
    AsyncStorage.getItem(SEEN_VERSION_KEY)
      .then(seen => {
        if (mounted && seen !== APP_VERSION) {
          setWhatsNewVisible(true);
        }
      })
      .catch(() => {});
    return () => {
      mounted = false;
    };
  }, []);

  const handleCloseWhatsNew = async () => {
    setWhatsNewVisible(false);
    try {
      await AsyncStorage.setItem(SEEN_VERSION_KEY, APP_VERSION);
    } catch (e) {
      console.warn('Failed to save seen version:', e);
    }
  };

  // ------------------------------------------------------------------
  // Automatic update (OTA): check on launch -> auto-download ->
  // one-tap Android installer prompt.
  // ------------------------------------------------------------------
  const beginUpdateDownload = useCallback(async info => {
    if (!info) return;
    const seq = updateDownloadSeqRef.current + 1;
    updateDownloadSeqRef.current = seq;
    updateInfoRef.current = info;
    setUpdateInfo(info);
    setUpdateError('');
    setUpdateProgress({ progress: 0, downloaded: 0, total: 0 });
    setUpdateStatusSafe('downloading');
    setUpdateVisible(true);

    try {
      await UpdateService.downloadUpdate(info, event => {
        if (updateDownloadSeqRef.current !== seq) return;
        setUpdateProgress({
          progress: typeof event.progress === 'number' ? event.progress : -1,
          downloaded: event.downloaded || 0,
          total: event.total || 0,
        });
      });
      if (updateDownloadSeqRef.current !== seq) return;
      setUpdateStatusSafe('ready');
    } catch (e) {
      if (updateDownloadSeqRef.current !== seq) return;
      setUpdateError(e?.message || 'Could not download the update.');
      setUpdateStatusSafe('error');
    }
  }, [setUpdateStatusSafe]);

  const checkForUpdates = useCallback(
    async ({ manual = false } = {}) => {
      if (!UpdateService.isUpdateSupported()) {
        if (manual) showToast('Updates are not available in this build');
        return;
      }
      if (updateInfoRef.current) {
        if (manual) {
          setUpdateVisible(true);
        }
        return;
      }
      if (updateCheckedRef.current && !manual) {
        return;
      }
      updateCheckedRef.current = true;
      if (manual) {
        showToast('Checking for updates...');
      }
      try {
        const info = await UpdateService.checkForUpdate();
        if (!info) {
          if (manual) showToast('InstandoPlus is up to date');
          return;
        }
        await beginUpdateDownload(info);
      } catch (e) {
        if (manual) {
          showToast(e?.message || 'Could not check for updates');
        }
      }
    },
    [beginUpdateDownload, showToast]
  );

  const handleRetryUpdateDownload = useCallback(() => {
    const info = updateInfoRef.current;
    if (info) {
      beginUpdateDownload(info);
    }
  }, [beginUpdateDownload]);

  const handleInstallUpdate = useCallback(async () => {
    if (updateStatusRef.current === 'installing') return;
    setUpdateError('');
    setUpdateStatusSafe('installing');
    try {
      const result = await UpdateService.installUpdate();
      if (result && result.needsPermission) {
        setUpdateStatusSafe('permission');
      } else {
        setUpdateStatusSafe('ready');
      }
    } catch (e) {
      setUpdateError(e?.message || 'Could not start the installer.');
      setUpdateStatusSafe('error');
    }
  }, [setUpdateStatusSafe]);

  const handleCloseUpdate = useCallback(() => {
    if (updateStatusRef.current === 'downloading' || updateStatusRef.current === 'installing') {
      return;
    }
    setUpdateVisible(false);
  }, []);

  const handleCheckUpdatesFromSettings = useCallback(() => {
    setSettingsVisible(false);
    setTimeout(() => {
      checkForUpdates({ manual: true });
    }, 300);
  }, [checkForUpdates]);

  // Auto-check for a newer build shortly after the app opens.
  useEffect(() => {
    if (!UpdateService.isUpdateSupported()) return undefined;
    const timer = setTimeout(() => {
      checkForUpdates({ manual: false });
    }, 1500);
    return () => clearTimeout(timer);
  }, [checkForUpdates]);

  // After returning from the "Install unknown apps" settings screen, retry
  // the installer automatically if permission was granted.
  useEffect(() => {
    const subscription = AppState.addEventListener('change', async nextState => {
      if (nextState !== 'active' || updateStatusRef.current !== 'permission') {
        return;
      }
      try {
        const allowed = await UpdateService.canInstallPackages();
        if (!allowed) return;
        setUpdateStatusSafe('installing');
        const result = await UpdateService.installUpdate();
        setUpdateStatusSafe(result && result.needsPermission ? 'permission' : 'ready');
      } catch (e) {
        setUpdateError(e?.message || 'Could not start the installer.');
        setUpdateStatusSafe('error');
      }
    });
    return () => subscription.remove();
  }, [setUpdateStatusSafe]);

  const onRefresh = async () => {
    setRefreshing(true);
    await loadHistory();
    setRefreshing(false);
  };

  const handleClearUrl = () => setUrl('');

  const handleStartDownload = async () => {
    const trimmed = url.trim();
    if (!trimmed) {
      Alert.alert('Empty URL', 'Please paste or enter an Instagram link.');
      return;
    }

    const validation = validateUrl(trimmed);
    if (!validation.isValid) {
      Alert.alert('Invalid Link', validation.error || 'Please provide a valid Instagram link.');
      return;
    }

    setLoading(true);
    try {
      const res = await DownloadService.enqueueDownload(trimmed);

      if (res.isDuplicate) {
        Alert.alert('Download In Progress', res.message);
        setActiveDownload(res.item);
        setLoading(false);
        return;
      }

      setActiveDownload(res.item);
      setUrl('');

      await loadHistory();
    } catch (err) {
      Alert.alert('Download Error', err.message || 'Failed to start download.');
      setLoading(false);
    }
  };

  const handleOpenFile = async (fileUri, mediaType, filename) => {
    await StorageService.openFile(fileUri, mimeFor(mediaType, filename));
  };

  const handleShareFile = async (fileUri, mediaType, filename) => {
    await StorageService.shareFile(fileUri, mimeFor(mediaType, filename));
  };

  const handleDeleteFile = async (id, fileUri) => {
    await StorageService.deleteFile(fileUri);
    await DownloadService.removeFromHistory(id);
    if (activeDownload && activeDownload.id === id) {
      setActiveDownload(null);
    }
    await loadHistory();
  };

  const handleRemoveFromHistory = async id => {
    await DownloadService.removeFromHistory(id);
    if (activeDownload && activeDownload.id === id) {
      setActiveDownload(null);
    }
    await loadHistory();
  };

  const handleRetry = async id => {
    try {
      await DownloadService.retryDownload(id);
      const item = await DownloadDatabase.getDownloadById(id);
      if (item) setActiveDownload(item);
      await loadHistory();
    } catch (e) {
      Alert.alert('Retry failed', e.message || 'Could not retry this download.');
    }
  };

  const handleRetryAllFailed = async () => {
    if (retryingAll) return;
    setRetryingAll(true);
    try {
      const result = await DownloadService.retryAllFailed();
      await loadHistory();
      if (result.total === 0) {
        showToast('No failed downloads to retry');
      } else if (result.failed > 0) {
        Alert.alert(
          'Retry finished',
          `${result.succeeded} of ${result.total} failed downloads were queued again.`
        );
      } else {
        showToast(`Retrying ${result.succeeded} failed download${result.succeeded === 1 ? '' : 's'}`);
      }
    } catch (e) {
      Alert.alert('Retry failed', e.message || 'Could not retry failed downloads.');
    } finally {
      setRetryingAll(false);
    }
  };

  const handleClearAll = () => {
    if (clearingAll || retryingAll || clearableCount === 0) return;
    Alert.alert(
      'Clear downloaded cards?',
      `Remove ${clearableCount} successfully downloaded card${clearableCount === 1 ? '' : 's'} from history? Failed downloads are kept so you can retry them, and your downloaded files stay safe in your gallery.`,
      [
        { text: 'Cancel', style: 'cancel' },
        {
          text: 'Clear',
          style: 'destructive',
          onPress: async () => {
            setClearingAll(true);
            try {
              const result = await DownloadService.clearAllHistory();
              await loadHistory();
              showToast(
                `Cleared ${result.cleared} downloaded card${result.cleared === 1 ? '' : 's'}`
              );
            } catch (e) {
              Alert.alert('Clear failed', e.message || 'Could not clear download history.');
            } finally {
              setClearingAll(false);
            }
          },
        },
      ]
    );
  };

  const handleCancel = async id => {
    try {
      await DownloadService.cancelDownload(id);
      await loadHistory();
    } catch (e) {
      Alert.alert('Cancel failed', e.message || 'Could not cancel this download.');
    }
  };

  const failedCount = useMemo(
    () =>
      recentDownloads.filter(d => d.status === 'FAILED' || d.status === 'CANCELLED').length,
    [recentDownloads]
  );

  const clearableCount = useMemo(
    () =>
      recentDownloads.filter(d => d.status === 'COMPLETED' || d.status === 'PARTIAL').length,
    [recentDownloads]
  );

  const renderItem = item => (
    <DownloadItem
      key={item.id}
      item={item}
      onOpen={handleOpenFile}
      onShare={handleShareFile}
      onDelete={handleDeleteFile}
      onRemove={handleRemoveFromHistory}
      onRetry={handleRetry}
      onCancel={handleCancel}
    />
  );

  const renderHomeContent = () => (
    <ScrollView
      style={styles.container}
      contentContainerStyle={styles.scrollContent}
      showsVerticalScrollIndicator={false}
      refreshControl={
        <RefreshControl
          refreshing={refreshing}
          onRefresh={onRefresh}
          tintColor={colors.primaryLight}
          colors={[colors.primaryLight]}
        />
      }
    >
      <View style={styles.sectionCard}>
        <Text style={styles.sectionTitle}>Download Reels & Photos</Text>
        <Text style={styles.sectionSubtitle}>
          Paste an Instagram Reel or Post link. Photos and videos download straight to your gallery,
          named with the uploader's username.
        </Text>

        <UrlInput
          value={url}
          onChangeText={setUrl}
          onPaste={setUrl}
          onClear={handleClearUrl}
          disabled={loading}
          placeholder="Paste an Instagram reel or post link..."
        />

        <DownloadButton
          onPress={handleStartDownload}
          loading={loading}
          disabled={!url.trim()}
          title="Download Now"
        />
      </View>

      {activeDownload && (
        <View style={styles.activeSection}>
          <Text style={styles.subSectionHeader}>Current Status</Text>
          <DownloadProgress
            item={activeDownload}
            onRetry={handleRetry}
            onCancel={handleCancel}
          />
        </View>
      )}

      <View style={styles.recentSection}>
        <View style={styles.recentHeaderRow}>
          <Text style={styles.subSectionHeader}>Recent Downloads</Text>
          {recentDownloads.length > 0 && (
            <TouchableOpacity onPress={() => setActiveTab('downloads')}>
              <Text style={styles.viewAllText}>View All ({recentDownloads.length})</Text>
            </TouchableOpacity>
          )}
        </View>

        {recentDownloads.length === 0 ? (
          <View style={styles.emptyContainer}>
            <Text style={styles.emptyIcon}>📥</Text>
            <Text style={styles.emptyTitle}>No downloads yet</Text>
            <Text style={styles.emptySubtitle}>
              Paste a link above or share any Instagram Reel to InstandoPlus
            </Text>
          </View>
        ) : (
          recentDownloads.slice(0, 5).map(item => renderItem(item))
        )}
      </View>
    </ScrollView>
  );

  const renderDownloadsContent = () => (
    <ScrollView
      style={styles.container}
      contentContainerStyle={styles.scrollContent}
      showsVerticalScrollIndicator={false}
      refreshControl={
        <RefreshControl
          refreshing={refreshing}
          onRefresh={onRefresh}
          tintColor={colors.primaryLight}
          colors={[colors.primaryLight]}
        />
      }
    >
      {(failedCount > 0 || clearableCount > 0) && (
        <View style={styles.historyActionsRow}>
          {failedCount > 0 && (
            <TouchableOpacity
              style={[
                styles.historyActionBtn,
                styles.retryAllBtn,
                retryingAll && styles.actionBtnDisabled,
              ]}
              onPress={handleRetryAllFailed}
              disabled={retryingAll || clearingAll}
              activeOpacity={0.85}
              accessibilityLabel="Retry all failed downloads"
            >
              <Text
                style={styles.historyActionText}
                numberOfLines={1}
                adjustsFontSizeToFit
                minimumFontScale={0.75}
              >
                {retryingAll
                  ? 'Retrying...'
                  : `↻ Retry all failed (${failedCount})`}
              </Text>
            </TouchableOpacity>
          )}

          {clearableCount > 0 && (
            <TouchableOpacity
              style={[
                styles.historyActionBtn,
                styles.clearAllBtn,
                clearingAll && styles.actionBtnDisabled,
              ]}
              onPress={handleClearAll}
              disabled={clearingAll || retryingAll}
              activeOpacity={0.85}
              accessibilityLabel="Clear downloaded history cards"
            >
              <Text
                style={styles.historyActionText}
                numberOfLines={1}
                adjustsFontSizeToFit
                minimumFontScale={0.75}
              >
                {clearingAll ? 'Clearing...' : `🗑 Clear downloaded (${clearableCount})`}
              </Text>
            </TouchableOpacity>
          )}
        </View>
      )}

      <View style={styles.downloadsHeader}>
        <Text style={styles.subSectionHeader}>All Downloads ({recentDownloads.length})</Text>
      </View>

      {recentDownloads.length === 0 ? (
        <View style={styles.emptyContainer}>
          <Text style={styles.emptyIcon}>📂</Text>
          <Text style={styles.emptyTitle}>No downloads saved</Text>
          <Text style={styles.emptySubtitle}>Completed downloads will appear here.</Text>
        </View>
      ) : (
        recentDownloads.map(item => renderItem(item))
      )}
    </ScrollView>
  );

  const renderActiveScreen = () => {
    switch (activeTab) {
      case 'downloads':
        return renderDownloadsContent();
      default:
        return renderHomeContent();
    }
  };

  return (
    <SafeAreaView style={styles.safeArea} edges={['top', 'left', 'right']}>
      <StatusBar
        barStyle={isDark ? 'light-content' : 'dark-content'}
        backgroundColor={colors.background}
      />
      <Header onOpenSettings={() => setSettingsVisible(true)} />

      <View style={styles.screenContainer}>{renderActiveScreen()}</View>

      <View style={[styles.bottomNav, { paddingBottom: Math.max(insets.bottom, 6) }]}>
        {TABS.map(tab => {
          const active = activeTab === tab.key;
          return (
            <TouchableOpacity
              key={tab.key}
              style={[styles.navItem, active && styles.navItemActive]}
              onPress={() => setActiveTab(tab.key)}
              activeOpacity={0.7}
            >
              <Text style={[styles.navIcon, active && styles.navIconActive]}>{tab.icon}</Text>
              <Text style={[styles.navLabel, active && styles.navLabelActive]}>{tab.label}</Text>
            </TouchableOpacity>
          );
        })}
      </View>

      <SettingsModal
        visible={settingsVisible}
        onClose={() => setSettingsVisible(false)}
        onCheckPermission={DownloadService.requestNotificationPermission}
        onCheckUpdates={handleCheckUpdatesFromSettings}
      />

      <WhatsNewModal visible={whatsNewVisible} onClose={handleCloseWhatsNew} />

      <UpdateModal
        visible={updateVisible}
        info={updateInfo}
        status={updateStatus}
        progress={updateProgress}
        error={updateError}
        onInstall={handleInstallUpdate}
        onRetry={handleRetryUpdateDownload}
        onClose={handleCloseUpdate}
      />
    </SafeAreaView>
  );
}

const createStyles = colors =>
  StyleSheet.create({
    safeArea: {
      flex: 1,
      backgroundColor: colors.background,
    },
    screenContainer: {
      flex: 1,
    },
    container: {
      flex: 1,
      backgroundColor: colors.background,
    },
    scrollContent: {
      padding: spacing.lg,
      paddingBottom: spacing.xxl,
    },
    sectionCard: {
      backgroundColor: colors.cardBackground,
      borderRadius: spacing.borderRadiusXl,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.lg,
      marginBottom: spacing.xl,
    },
    sectionTitle: {
      fontSize: 18,
      fontWeight: '800',
      color: colors.textPrimary,
    },
    sectionSubtitle: {
      fontSize: 12.5,
      color: colors.textSecondary,
      marginTop: 3,
      marginBottom: spacing.sm,
      lineHeight: 18,
    },
    activeSection: {
      marginBottom: spacing.xl,
    },
    recentSection: {
      marginBottom: spacing.xl,
    },
    historyActionsRow: {
      flexDirection: 'row',
      gap: spacing.sm,
      marginBottom: spacing.md,
    },
    historyActionBtn: {
      flex: 1,
      borderRadius: spacing.borderRadiusLg,
      paddingVertical: 12,
      paddingHorizontal: 10,
      alignItems: 'center',
      justifyContent: 'center',
      shadowOffset: { width: 0, height: 3 },
      shadowOpacity: 0.25,
      shadowRadius: 6,
      elevation: 3,
    },
    retryAllBtn: {
      backgroundColor: colors.error,
      shadowColor: colors.error,
    },
    clearAllBtn: {
      backgroundColor: colors.success,
      shadowColor: colors.success,
    },
    actionBtnDisabled: {
      opacity: 0.65,
    },
    historyActionText: {
      color: '#FFFFFF',
      fontSize: 13,
      fontWeight: '800',
      letterSpacing: 0.2,
    },
    downloadsHeader: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
      marginBottom: spacing.md,
    },
    recentHeaderRow: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
      marginBottom: spacing.md,
    },
    subSectionHeader: {
      fontSize: 16,
      fontWeight: '700',
      color: colors.textPrimary,
      letterSpacing: 0.3,
    },
    viewAllText: {
      fontSize: 13,
      fontWeight: '600',
      color: colors.primaryLight,
    },
    emptyContainer: {
      backgroundColor: colors.cardBackground,
      borderRadius: spacing.borderRadiusLg,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.xxl,
      alignItems: 'center',
      justifyContent: 'center',
      marginTop: spacing.sm,
    },
    emptyIcon: {
      fontSize: 36,
      marginBottom: spacing.sm,
    },
    emptyTitle: {
      fontSize: 15,
      fontWeight: '700',
      color: colors.textPrimary,
    },
    emptySubtitle: {
      fontSize: 12,
      color: colors.textSecondary,
      textAlign: 'center',
      marginTop: 4,
      lineHeight: 18,
      maxWidth: 240,
    },
    bottomNav: {
      flexDirection: 'row',
      alignItems: 'center',
      justifyContent: 'space-around',
      paddingTop: 6,
      backgroundColor: colors.cardBackground,
      borderTopWidth: 1,
      borderTopColor: colors.border,
    },
    navItem: {
      flex: 1,
      alignItems: 'center',
      justifyContent: 'center',
      paddingVertical: 6,
      marginHorizontal: 2,
      borderRadius: spacing.borderRadiusMd,
    },
    navItemActive: {
      backgroundColor: colors.primaryMuted,
    },
    navIcon: {
      fontSize: 16,
      opacity: 0.7,
    },
    navIconActive: {
      opacity: 1,
    },
    navLabel: {
      fontSize: 10,
      fontWeight: '600',
      color: colors.textSecondary,
      marginTop: 2,
    },
    navLabelActive: {
      color: colors.primaryLight,
      fontWeight: '700',
    },
  });
