import React, { useMemo } from 'react';
import { View, Text, StyleSheet, Image, TouchableOpacity } from 'react-native';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import {
  formatStatus,
  formatBytes,
  formatJobType,
  formatItemProgress,
} from '../utils/formatters';

export default function DownloadProgress({ item, onRetry, onCancel }) {
  const { colors } = useTheme();
  const styles = useMemo(() => createStyles(colors), [colors]);

  if (!item) return null;

  const {
    id,
    filename,
    mediaType,
    jobType,
    username,
    status,
    progress = 0,
    fileSize,
    error,
    thumbnailUrl,
  } = item;

  const statusInfo = formatStatus(status);
  const normalizedProgress = Math.min(Math.max(progress, 0), 100);
  const isActive =
    status === 'WAITING' ||
    status === 'PROCESSING' ||
    status === 'RESOLVING' ||
    status === 'DOWNLOADING';
  const isRetryable = status === 'FAILED' || status === 'CANCELLED';
  const showBar = status !== 'FAILED' && status !== 'CANCELLED';
  const progressHint =
    status === 'WAITING'
      ? 'Waiting in queue…'
      : status === 'PROCESSING' || status === 'RESOLVING'
      ? 'Resolving media…'
      : status === 'DOWNLOADING'
      ? 'Downloading to Gallery...'
      : null;

  const label = formatJobType(
    jobType === 'media' && mediaType ? mediaType : jobType || mediaType
  );
  const displayType = jobType === 'media' && mediaType ? mediaType : jobType || mediaType;
  const itemProgress = formatItemProgress(item);

  return (
    <View style={styles.card}>
      <View style={styles.topRow}>
        <View style={styles.thumbnailContainer}>
          {thumbnailUrl ? (
            <Image source={{ uri: thumbnailUrl }} style={styles.thumbnail} />
          ) : (
            <View style={styles.fallbackThumbnail}>
              <Text style={styles.fallbackIcon}>
                {displayType === 'image' || displayType === 'profile_pic' ? '🖼️' : '🎬'}
              </Text>
            </View>
          )}
        </View>

        <View style={styles.detailsContainer}>
          <View style={styles.badgeRow}>
            <View style={styles.mediaBadge}>
              <Text style={styles.mediaBadgeText}>{label.toUpperCase()}</Text>
            </View>
            <View style={[styles.statusBadge, { borderColor: statusInfo.color }]}>
              <View style={[styles.statusDot, { backgroundColor: statusInfo.color }]} />
              <Text style={[styles.statusText, { color: statusInfo.color }]}>{statusInfo.label}</Text>
            </View>
          </View>

          <Text style={styles.filename} numberOfLines={1} ellipsizeMode="middle">
            {filename || (username ? `@${username}` : 'Fetching media details...')}
          </Text>

          {!!itemProgress && <Text style={styles.itemProgressText}>{itemProgress} files</Text>}

          {fileSize > 0 && <Text style={styles.fileSizeText}>{formatBytes(fileSize)}</Text>}
        </View>
      </View>

      {id && (
        <View style={styles.actionsRow}>
          {isActive && (
            <TouchableOpacity
              style={styles.secondaryBtn}
              onPress={() => onCancel && onCancel(id)}
              activeOpacity={0.7}
            >
              <Text style={styles.cancelText}>✕ Cancel</Text>
            </TouchableOpacity>
          )}
          {isRetryable && (
            <TouchableOpacity
              style={styles.secondaryBtn}
              onPress={() => onRetry && onRetry(id)}
              activeOpacity={0.7}
            >
              <Text style={styles.retryText}>↻ Retry</Text>
            </TouchableOpacity>
          )}
        </View>
      )}

      {showBar && (
        <View style={styles.progressSection}>
          <View style={styles.progressLabels}>
            <Text style={styles.progressPercentText}>{Math.round(normalizedProgress)}%</Text>
            {!!progressHint && (
              <Text style={styles.downloadingText}>{progressHint}</Text>
            )}
          </View>

          <View style={styles.progressBarTrack}>
            <View
              style={[
                styles.progressBarFill,
                {
                  width: `${normalizedProgress}%`,
                  backgroundColor:
                    status === 'COMPLETED'
                      ? colors.success
                      : status === 'PARTIAL'
                      ? colors.warning
                      : colors.progressBarFill,
                },
              ]}
            />
          </View>
        </View>
      )}

      {error && (
        <View style={styles.errorBox}>
          <View style={styles.errorRow}>
            <Text style={styles.errorIcon}>⚠️</Text>
            <Text style={styles.errorText}>{error}</Text>
          </View>
        </View>
      )}
    </View>
  );
}

const createStyles = colors =>
  StyleSheet.create({
    card: {
      backgroundColor: colors.cardBackground,
      borderRadius: spacing.borderRadiusLg,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.md,
      marginVertical: spacing.md,
    },
    topRow: {
      flexDirection: 'row',
      alignItems: 'center',
    },
    thumbnailContainer: {
      width: 54,
      height: 54,
      borderRadius: spacing.borderRadiusMd,
      overflow: 'hidden',
      backgroundColor: colors.inputBg,
      marginRight: spacing.md,
    },
    thumbnail: {
      width: '100%',
      height: '100%',
      resizeMode: 'cover',
    },
    fallbackThumbnail: {
      width: '100%',
      height: '100%',
      alignItems: 'center',
      justifyContent: 'center',
      backgroundColor: colors.cardBackgroundElevated,
    },
    fallbackIcon: {
      fontSize: 24,
    },
    detailsContainer: {
      flex: 1,
    },
    badgeRow: {
      flexDirection: 'row',
      alignItems: 'center',
      marginBottom: spacing.xs,
    },
    mediaBadge: {
      paddingHorizontal: 7,
      paddingVertical: 2,
      borderRadius: 4,
      marginRight: spacing.sm,
      backgroundColor: colors.primary,
    },
    mediaBadgeText: {
      color: '#FFFFFF',
      fontSize: 10,
      fontWeight: '800',
      letterSpacing: 0.5,
    },
    statusBadge: {
      flexDirection: 'row',
      alignItems: 'center',
      borderWidth: 1,
      paddingHorizontal: 8,
      paddingVertical: 1.5,
      borderRadius: 12,
    },
    statusDot: {
      width: 6,
      height: 6,
      borderRadius: 3,
      marginRight: 5,
    },
    statusText: {
      fontSize: 11,
      fontWeight: '600',
    },
    filename: {
      color: colors.textPrimary,
      fontSize: 13.5,
      fontWeight: '600',
    },
    itemProgressText: {
      color: colors.primaryLight,
      fontSize: 11.5,
      fontWeight: '600',
      marginTop: 2,
    },
    fileSizeText: {
      color: colors.textSecondary,
      fontSize: 11,
      marginTop: 2,
    },
    actionsRow: {
      flexDirection: 'row',
      justifyContent: 'flex-end',
      marginTop: spacing.sm,
    },
    secondaryBtn: {
      paddingVertical: 5,
      paddingHorizontal: 10,
      borderRadius: spacing.borderRadiusSm,
      borderWidth: 1,
      borderColor: colors.border,
      backgroundColor: colors.cardBackgroundElevated,
    },
    cancelText: {
      color: colors.error,
      fontSize: 12,
      fontWeight: '700',
    },
    retryText: {
      color: colors.primaryLight,
      fontSize: 12,
      fontWeight: '700',
    },
    progressSection: {
      marginTop: spacing.md,
    },
    progressLabels: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
      marginBottom: 6,
    },
    progressPercentText: {
      color: colors.textPrimary,
      fontSize: 13,
      fontWeight: '700',
    },
    downloadingText: {
      color: colors.textSecondary,
      fontSize: 11.5,
    },
    progressBarTrack: {
      height: 6,
      borderRadius: 3,
      backgroundColor: colors.progressBarBg,
      overflow: 'hidden',
    },
    progressBarFill: {
      height: '100%',
      borderRadius: 3,
    },
    errorBox: {
      backgroundColor: colors.errorMuted,
      borderWidth: 1,
      borderColor: colors.error,
      borderRadius: spacing.borderRadiusSm,
      padding: spacing.sm,
      marginTop: spacing.md,
    },
    errorRow: {
      flexDirection: 'row',
      alignItems: 'center',
    },
    errorIcon: {
      marginRight: spacing.sm,
      fontSize: 14,
    },
    errorText: {
      color: colors.error,
      fontSize: 12,
      fontWeight: '500',
      flex: 1,
    },
    connectBtn: {
      backgroundColor: colors.primary,
      marginTop: spacing.sm,
      paddingVertical: 7,
      paddingHorizontal: 12,
      borderRadius: spacing.borderRadiusSm,
      alignItems: 'center',
    },
    connectBtnText: {
      color: '#FFFFFF',
      fontSize: 12,
      fontWeight: '700',
    },
  });
