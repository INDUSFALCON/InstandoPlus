import React, { useMemo } from 'react';
import {
  View,
  Text,
  StyleSheet,
  Image,
  TouchableOpacity,
  Pressable,
  Alert,
  Platform,
  ToastAndroid,
} from 'react-native';
import Clipboard from '@react-native-clipboard/clipboard';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import {
  formatBytes,
  formatDate,
  formatStatus,
  formatItemProgress,
  formatJobType,
} from '../utils/formatters';

export default function DownloadItem({
  item,
  onOpen,
  onShare,
  onDelete,
  onRemove,
  onRetry,
  onCancel,
}) {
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
    fileSize,
    createdAt,
    thumbnailUrl,
    fileUri,
    originalUrl,
  } = item;

  const statusInfo = formatStatus(status);
  const isFinished = status === 'COMPLETED' || status === 'PARTIAL';
  const isActive =
    status === 'WAITING' ||
    status === 'PROCESSING' ||
    status === 'RESOLVING' ||
    status === 'DOWNLOADING';
  const isRetryable = status === 'FAILED' || status === 'CANCELLED';

  const label = formatJobType(
    jobType === 'media' && mediaType ? mediaType : jobType || mediaType
  );
  const displayType = jobType === 'media' && mediaType ? mediaType : jobType || mediaType;
  const itemProgress = formatItemProgress(item);

  const showToast = message => {
    if (Platform.OS === 'android' && ToastAndroid) {
      ToastAndroid.show(message, ToastAndroid.SHORT);
    } else {
      Alert.alert('InstandoPlus', message);
    }
  };

  const handleLongPress = () => {
    const url = originalUrl || '';
    if (!url) {
      showToast('No link saved for this download');
      return;
    }
    try {
      Clipboard.setString(url);
      showToast('Link copied to clipboard');
    } catch (e) {
      showToast('Could not copy link');
    }
  };

  const handleDelete = () => {
    Alert.alert(
      'Delete Download',
      `Are you sure you want to delete "${filename || 'this item'}"?`,
      [
        { text: 'Cancel', style: 'cancel' },
        { text: 'Delete', style: 'destructive', onPress: () => onDelete(id, fileUri) },
      ]
    );
  };

  const handleRemove = () => {
    if (onRemove) {
      onRemove(id);
      showToast('Removed from history');
    }
  };

  const getBadgeColor = type => {
    switch (type) {
      case 'reel':
        return colors.badgeReel;
      case 'post':
      case 'image':
      case 'profile_pic':
        return colors.badgeImage;
      case 'profile':
      case 'story':
        return colors.primary;
      case 'highlight':
        return colors.accent;
      default:
        return colors.badgeVideo;
    }
  };

  return (
    <Pressable
      style={styles.card}
      onLongPress={handleLongPress}
      delayLongPress={350}
    >
      {onRemove && (
        <TouchableOpacity
          style={styles.removeBtn}
          onPress={handleRemove}
          activeOpacity={0.7}
          hitSlop={{ top: 8, bottom: 8, left: 8, right: 8 }}
          accessibilityLabel="Remove from history"
        >
          <Text style={styles.removeText}>✕</Text>
        </TouchableOpacity>
      )}

      <View style={styles.contentRow}>
        <TouchableOpacity
          style={styles.thumbnailWrapper}
          onPress={() => isFinished && onOpen(fileUri, mediaType, filename)}
          disabled={!isFinished}
          activeOpacity={0.8}
        >
          {thumbnailUrl ? (
            <Image source={{ uri: thumbnailUrl }} style={styles.thumbnail} />
          ) : (
            <View style={styles.fallbackThumbnail}>
              <Text style={styles.fallbackEmoji}>
                {displayType === 'image' || displayType === 'profile_pic' ? '🖼️' : '🎬'}
              </Text>
            </View>
          )}
          {isFinished && (
            <View style={styles.playOverlay}>
              <Text style={styles.playIcon}>▶</Text>
            </View>
          )}
        </TouchableOpacity>

        <View style={styles.infoCol}>
          <View style={styles.headerRow}>
            <View style={[styles.typeBadge, { backgroundColor: getBadgeColor(displayType) }]}>
              <Text style={styles.typeText}>{label.toUpperCase()}</Text>
            </View>
            <Text style={styles.dateText}>{formatDate(createdAt)}</Text>
          </View>

          <Text style={styles.filename} numberOfLines={1} ellipsizeMode="middle">
            {filename || (username ? `@${username}` : 'Media file')}
          </Text>

          {!!username && !!filename && (
            <Text style={styles.usernameText} numberOfLines={1}>
              @{username}
            </Text>
          )}

          <View style={styles.metaRow}>
            {fileSize > 0 && <Text style={styles.metaText}>{formatBytes(fileSize)}</Text>}
            {!!itemProgress && <Text style={styles.metaText}>{itemProgress} files</Text>}
            <View style={[styles.statusTag, { borderColor: statusInfo.color }]}>
              <View style={[styles.statusDot, { backgroundColor: statusInfo.color }]} />
              <Text style={[styles.statusLabel, { color: statusInfo.color }]}>
                {statusInfo.label}
              </Text>
            </View>
          </View>
        </View>
      </View>

      {!!item.error && (status === 'FAILED' || status === 'CANCELLED' || status === 'PARTIAL') && (
        <Text style={styles.errorText} numberOfLines={2}>
          {item.error}
        </Text>
      )}

      {isFinished && (
        <View style={styles.actionsBar}>
          <TouchableOpacity
            style={styles.actionBtn}
            onPress={() => onOpen(fileUri, mediaType, filename)}
            activeOpacity={0.7}
          >
            <Text style={styles.actionIcon}>👁</Text>
            <Text style={styles.actionText}>Open</Text>
          </TouchableOpacity>

          <TouchableOpacity
            style={styles.actionBtn}
            onPress={() => onShare(fileUri, mediaType, filename)}
            activeOpacity={0.7}
          >
            <Text style={styles.actionIcon}>↗</Text>
            <Text style={styles.actionText}>Share</Text>
          </TouchableOpacity>

          <TouchableOpacity
            style={[styles.actionBtn, styles.deleteBtn]}
            onPress={handleDelete}
            activeOpacity={0.7}
          >
            <Text style={[styles.actionIcon, styles.deleteText]}>🗑</Text>
            <Text style={[styles.actionText, styles.deleteText]}>Delete</Text>
          </TouchableOpacity>
        </View>
      )}

      {isActive && (
        <View style={styles.actionsBar}>
          <TouchableOpacity
            style={styles.actionBtn}
            onPress={() => onCancel && onCancel(id)}
            activeOpacity={0.7}
          >
            <Text style={[styles.actionIcon, styles.deleteText]}>✕</Text>
            <Text style={[styles.actionText, styles.deleteText]}>Cancel</Text>
          </TouchableOpacity>
        </View>
      )}

      {isRetryable && (
        <View style={styles.actionsBar}>
          <TouchableOpacity
            style={styles.actionBtn}
            onPress={() => onRetry && onRetry(id)}
            activeOpacity={0.7}
          >
            <Text style={styles.actionIcon}>↻</Text>
            <Text style={styles.actionText}>Retry</Text>
          </TouchableOpacity>

          <TouchableOpacity
            style={[styles.actionBtn, styles.deleteBtn]}
            onPress={handleDelete}
            activeOpacity={0.7}
          >
            <Text style={[styles.actionIcon, styles.deleteText]}>🗑</Text>
            <Text style={[styles.actionText, styles.deleteText]}>Delete</Text>
          </TouchableOpacity>
        </View>
      )}
    </Pressable>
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
      marginBottom: spacing.md,
      position: 'relative',
    },
    removeBtn: {
      position: 'absolute',
      top: 6,
      right: 6,
      zIndex: 2,
      width: 24,
      height: 24,
      borderRadius: 12,
      backgroundColor: colors.cardBackgroundElevated,
      borderWidth: 1,
      borderColor: colors.border,
      alignItems: 'center',
      justifyContent: 'center',
    },
    removeText: {
      color: colors.textSecondary,
      fontSize: 11,
      fontWeight: '800',
      lineHeight: 13,
    },
    contentRow: {
      flexDirection: 'row',
    },
    thumbnailWrapper: {
      width: 60,
      height: 60,
      borderRadius: spacing.borderRadiusMd,
      overflow: 'hidden',
      backgroundColor: colors.inputBg,
      position: 'relative',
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
    fallbackEmoji: {
      fontSize: 26,
    },
    playOverlay: {
      position: 'absolute',
      bottom: 3,
      right: 3,
      backgroundColor: 'rgba(0,0,0,0.6)',
      borderRadius: 8,
      paddingHorizontal: 4,
      paddingVertical: 1,
    },
    playIcon: {
      color: '#FFFFFF',
      fontSize: 8,
    },
    infoCol: {
      flex: 1,
      justifyContent: 'center',
      paddingRight: 22,
    },
    headerRow: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
      marginBottom: 4,
    },
    typeBadge: {
      paddingHorizontal: 6,
      paddingVertical: 1.5,
      borderRadius: 4,
    },
    typeText: {
      color: '#FFFFFF',
      fontSize: 9.5,
      fontWeight: '800',
      letterSpacing: 0.5,
    },
    dateText: {
      color: colors.textMuted,
      fontSize: 11,
    },
    filename: {
      color: colors.textPrimary,
      fontSize: 13.5,
      fontWeight: '600',
      marginBottom: 2,
    },
    usernameText: {
      color: colors.textMuted,
      fontSize: 11,
      marginBottom: 3,
    },
    metaRow: {
      flexDirection: 'row',
      alignItems: 'center',
      flexWrap: 'wrap',
    },
    metaText: {
      color: colors.textSecondary,
      fontSize: 11.5,
      marginRight: spacing.md,
    },
    statusTag: {
      flexDirection: 'row',
      alignItems: 'center',
      borderWidth: 1,
      borderRadius: 10,
      paddingHorizontal: 6,
      paddingVertical: 1,
    },
    statusDot: {
      width: 5,
      height: 5,
      borderRadius: 2.5,
      marginRight: 4,
    },
    statusLabel: {
      fontSize: 10,
      fontWeight: '600',
    },
    errorText: {
      color: colors.error,
      fontSize: 11.5,
      marginTop: spacing.sm,
      lineHeight: 16,
    },
    actionsBar: {
      flexDirection: 'row',
      justifyContent: 'space-around',
      borderTopWidth: 1,
      borderTopColor: colors.border,
      marginTop: spacing.md,
      paddingTop: spacing.sm,
    },
    actionBtn: {
      flexDirection: 'row',
      alignItems: 'center',
      paddingVertical: 4,
      paddingHorizontal: 12,
    },
    actionIcon: {
      fontSize: 13,
      marginRight: 5,
      color: colors.textSecondary,
    },
    actionText: {
      color: colors.textSecondary,
      fontSize: 12,
      fontWeight: '600',
    },
    deleteBtn: {},
    deleteText: {
      color: colors.error,
    },
  });
