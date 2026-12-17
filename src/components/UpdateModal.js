import React, { useMemo } from 'react';
import {
  View,
  Text,
  StyleSheet,
  Modal,
  TouchableOpacity,
  ActivityIndicator,
} from 'react-native';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import { formatBytes } from '../utils/formatters';

export default function UpdateModal({
  visible,
  info,
  status,
  progress,
  error,
  onInstall,
  onRetry,
  onClose,
}) {
  const { colors } = useTheme();
  const styles = useMemo(() => createStyles(colors), [colors]);

  if (!info) {
    return null;
  }

  const versionLabel = info.versionName
    ? `v${info.versionName}${info.versionCode ? ` (build ${info.versionCode})` : ''}`
    : `build ${info.versionCode}`;

  const percent =
    progress && typeof progress.progress === 'number' && progress.progress >= 0
      ? Math.min(100, Math.max(0, progress.progress))
      : null;

  const handleRequestClose = () => {
    if (status === 'downloading' || status === 'installing') {
      return;
    }
    onClose();
  };

  return (
    <Modal
      visible={visible}
      animationType="fade"
      transparent={true}
      onRequestClose={handleRequestClose}
    >
      <View style={styles.overlay}>
        <View style={styles.card}>
          <View style={styles.headerRow}>
            <View style={styles.badge}>
              <Text style={styles.badgeText}>SOFTWARE UPDATE</Text>
            </View>
            {status !== 'downloading' && status !== 'installing' && (
              <TouchableOpacity
                style={styles.closeBtn}
                onPress={onClose}
                accessibilityLabel="Close update dialog"
              >
                <Text style={styles.closeText}>✕</Text>
              </TouchableOpacity>
            )}
          </View>

          <Text style={styles.title}>
            {status === 'ready' || status === 'permission' || status === 'installing'
              ? 'Update ready to install'
              : 'Update available'}
          </Text>
          <Text style={styles.versionText}>InstandoPlus {versionLabel}</Text>

          {!!info.notes && <Text style={styles.notes}>{info.notes}</Text>}

          {status === 'downloading' && (
            <View style={styles.statusBox}>
              <View style={styles.statusRow}>
                <ActivityIndicator size="small" color={colors.primaryLight} />
                <Text style={styles.statusText}>Downloading update…</Text>
              </View>
              <View style={styles.progressTrack}>
                <View
                  style={[
                    styles.progressFill,
                    { width: percent == null ? '35%' : `${percent}%` },
                  ]}
                />
              </View>
              <Text style={styles.progressText}>
                {percent != null
                  ? `${percent}%${
                      progress && progress.total > 0
                        ? ` · ${formatBytes(progress.downloaded)} / ${formatBytes(progress.total)}`
                        : ''
                    }`
                  : progress && progress.downloaded > 0
                    ? formatBytes(progress.downloaded)
                    : 'Starting download…'}
              </Text>
            </View>
          )}

          {status === 'installing' && (
            <View style={styles.statusBox}>
              <View style={styles.statusRow}>
                <ActivityIndicator size="small" color={colors.primaryLight} />
                <Text style={styles.statusText}>Opening the Android installer…</Text>
              </View>
            </View>
          )}

          {status === 'ready' && (
            <View style={styles.successBox}>
              <Text style={styles.successText}>
                Download complete and verified. Tap Install update to open the Android system
                installer prompt.
              </Text>
            </View>
          )}

          {status === 'permission' && (
            <View style={styles.warningBox}>
              <Text style={styles.warningText}>
                Allow “Install unknown apps” for InstandoPlus on the settings screen, then tap
                Retry install. Android will show its install prompt.
              </Text>
            </View>
          )}

          {status === 'error' && (
            <View style={styles.errorBox}>
              <Text style={styles.errorText}>{error || 'The update could not be completed.'}</Text>
            </View>
          )}

          {status === 'ready' || status === 'permission' ? (
            <TouchableOpacity
              style={styles.primaryBtn}
              onPress={onInstall}
              activeOpacity={0.85}
              accessibilityLabel="Install update"
            >
              <Text style={styles.primaryBtnText}>
                {status === 'permission' ? 'Retry install' : 'Install update'}
              </Text>
            </TouchableOpacity>
          ) : null}

          {status === 'error' ? (
            <TouchableOpacity
              style={styles.primaryBtn}
              onPress={onRetry}
              activeOpacity={0.85}
              accessibilityLabel="Retry update download"
            >
              <Text style={styles.primaryBtnText}>Retry download</Text>
            </TouchableOpacity>
          ) : null}

          {status === 'downloading' ? (
            <Text style={styles.hintText}>Please keep InstandoPlus open while updating.</Text>
          ) : (
            <TouchableOpacity style={styles.secondaryBtn} onPress={onClose} activeOpacity={0.75}>
              <Text style={styles.secondaryBtnText}>Later</Text>
            </TouchableOpacity>
          )}
        </View>
      </View>
    </Modal>
  );
}

const createStyles = colors =>
  StyleSheet.create({
    overlay: {
      flex: 1,
      backgroundColor: colors.overlay,
      justifyContent: 'center',
      alignItems: 'center',
      padding: spacing.lg,
    },
    card: {
      width: '100%',
      backgroundColor: colors.cardBackground,
      borderRadius: spacing.borderRadiusXl,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.xl,
    },
    headerRow: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
      marginBottom: spacing.sm,
    },
    badge: {
      alignSelf: 'flex-start',
      backgroundColor: colors.primaryMuted,
      borderRadius: 999,
      paddingHorizontal: 10,
      paddingVertical: 4,
      borderWidth: 1,
      borderColor: colors.primary,
    },
    badgeText: {
      color: colors.primaryLight,
      fontSize: 10,
      fontWeight: '800',
      letterSpacing: 0.6,
    },
    closeBtn: {
      width: 30,
      height: 30,
      borderRadius: 15,
      backgroundColor: colors.cardBackgroundElevated,
      alignItems: 'center',
      justifyContent: 'center',
    },
    closeText: {
      color: colors.textSecondary,
      fontSize: 13,
      fontWeight: 'bold',
    },
    title: {
      fontSize: 19,
      fontWeight: '800',
      color: colors.textPrimary,
    },
    versionText: {
      fontSize: 13.5,
      fontWeight: '700',
      color: colors.primaryLight,
      marginTop: 4,
    },
    notes: {
      fontSize: 12.5,
      color: colors.textSecondary,
      lineHeight: 18,
      marginTop: spacing.md,
    },
    statusBox: {
      marginTop: spacing.lg,
      backgroundColor: colors.inputBg,
      borderRadius: spacing.borderRadiusMd,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.md,
    },
    statusRow: {
      flexDirection: 'row',
      alignItems: 'center',
    },
    statusText: {
      fontSize: 12.5,
      fontWeight: '600',
      color: colors.textPrimary,
      marginLeft: spacing.sm,
    },
    progressTrack: {
      height: 8,
      borderRadius: 4,
      backgroundColor: colors.progressBarBg,
      overflow: 'hidden',
      marginTop: spacing.md,
    },
    progressFill: {
      height: '100%',
      borderRadius: 4,
      backgroundColor: colors.progressBarFill,
    },
    progressText: {
      fontSize: 11.5,
      color: colors.textSecondary,
      marginTop: spacing.xs,
    },
    successBox: {
      marginTop: spacing.lg,
      backgroundColor: colors.successMuted,
      borderRadius: spacing.borderRadiusMd,
      borderWidth: 1,
      borderColor: colors.success,
      padding: spacing.md,
    },
    successText: {
      fontSize: 12,
      color: colors.textPrimary,
      lineHeight: 17,
    },
    warningBox: {
      marginTop: spacing.lg,
      backgroundColor: colors.warningMuted,
      borderRadius: spacing.borderRadiusMd,
      borderWidth: 1,
      borderColor: colors.warning,
      padding: spacing.md,
    },
    warningText: {
      fontSize: 12,
      color: colors.textPrimary,
      lineHeight: 17,
    },
    errorBox: {
      marginTop: spacing.lg,
      backgroundColor: colors.errorMuted,
      borderRadius: spacing.borderRadiusMd,
      borderWidth: 1,
      borderColor: colors.error,
      padding: spacing.md,
    },
    errorText: {
      fontSize: 12,
      color: colors.textPrimary,
      lineHeight: 17,
    },
    primaryBtn: {
      backgroundColor: colors.primary,
      paddingVertical: 13,
      borderRadius: spacing.borderRadiusLg,
      alignItems: 'center',
      marginTop: spacing.lg,
    },
    primaryBtnText: {
      color: '#FFFFFF',
      fontSize: 14.5,
      fontWeight: '800',
    },
    secondaryBtn: {
      paddingVertical: 12,
      alignItems: 'center',
      marginTop: spacing.sm,
    },
    secondaryBtnText: {
      color: colors.textSecondary,
      fontSize: 13,
      fontWeight: '600',
    },
    hintText: {
      fontSize: 11.5,
      color: colors.textMuted,
      textAlign: 'center',
      marginTop: spacing.md,
    },
  });
