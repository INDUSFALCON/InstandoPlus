import React, { useMemo } from 'react';
import { View, Text, StyleSheet, Modal, TouchableOpacity, ScrollView } from 'react-native';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import { APP_VERSION_LABEL } from '../constants/appInfo';

const CURRENT_CHANGES = [
  {
    icon: '🖼️',
    title: 'True full-resolution photos & carousels',
    text: 'Photo posts and every carousel slide now download at their original full resolution with the true aspect ratio. Fixed the bug that saved 150x150 thumbnails for carousels and 640x640 cropped images for single photos.',
  },
  {
    icon: '🎠',
    title: 'Full-res carousel extraction everywhere',
    text: 'The parser now reads full-resolution candidates from Instagram\'s Polaris carousel payloads, single-photo post data and the escaped embed context, preferring original images over resized or square-cropped renditions.',
  },
  {
    icon: '🛡️',
    title: 'No more cropped fallbacks',
    text: 'Cropped og:image previews and tiny thumbnail URLs are rejected as download sources. The SaveInsta fallback now reads anchors regardless of attribute order and picks only the largest quality option per photo, and the WebView fallback prefers full-resolution images.',
  },
  {
    icon: '⚡',
    title: 'Faster photo & carousel downloads',
    text: 'Photo carousels download slides in parallel (up to 8 at once inside one job) and prefer direct Instagram CDN links over the slower public gateway, so multi-photo posts finish much quicker.',
  },
  {
    icon: '⏳',
    title: 'One-at-a-time queue & reliable retries',
    text: 'Includes the strict one-active-job download queue with Waiting status, automatic retries with fresh-link recovery, preserved signed CDN URLs (no HTTP 403), the branded splash screen, OTA updates and the green Clear downloaded history button.',
  },
];

const PREVIOUS_FIXES = [
  {
    icon: '📐',
    title: 'No more 1:1 photo crop',
    text: 'Photos now download using the original full-aspect image instead of square thumbnails. Crop/resize transforms are stripped from CDN links.',
  },
  {
    icon: '🎬',
    title: 'Reels & posts only',
    text: 'Removed stories, highlights and full-profile download options to keep the app focused on Instagram Reels and photo/video posts.',
  },
  {
    icon: '📄',
    title: 'Username-based filenames',
    text: 'Downloads are saved as username_M_D_YY_XXXXXX.ext using the download date, for example aim9x_12_8_26_483920.mp4.',
  },
  {
    icon: '📦',
    title: 'Installs alongside Instando',
    text: 'InstandoPlus now uses its own package (com.instandoplus), so it no longer replaces the original Instando app.',
  },
];

function ChangeRow({ item, styles }) {
  return (
    <View style={styles.changeRow}>
      <View style={styles.changeIconWrap}>
        <Text style={styles.changeIcon}>{item.icon}</Text>
      </View>
      <View style={styles.changeTextCol}>
        <Text style={styles.changeTitle}>{item.title}</Text>
        <Text style={styles.changeText}>{item.text}</Text>
      </View>
    </View>
  );
}

export default function WhatsNewModal({ visible, onClose }) {
  const { colors } = useTheme();
  const styles = useMemo(() => createStyles(colors), [colors]);

  return (
    <Modal
      visible={visible}
      animationType="fade"
      transparent={true}
      onRequestClose={onClose}
    >
      <View style={styles.overlay}>
        <View style={styles.card}>
          <View style={styles.header}>
            <View style={styles.badge}>
              <Text style={styles.badgeText}>WHAT'S NEW · {APP_VERSION_LABEL}</Text>
            </View>
            <Text style={styles.title}>Welcome to InstandoPlus</Text>
            <Text style={styles.subtitle}>
              Here is what was fixed and improved in this version — scroll to read everything.
            </Text>
          </View>

          <ScrollView
            style={styles.scroll}
            contentContainerStyle={styles.scrollContent}
            showsVerticalScrollIndicator={true}
            persistentScrollbar={true}
          >
            <Text style={styles.sectionHeader}>✨ Fixed & added in this version</Text>
            {CURRENT_CHANGES.map(change => (
              <ChangeRow key={change.title} item={change} styles={styles} />
            ))}

            <Text style={styles.sectionHeader}>🛠️ Previously reported issues now solved</Text>
            {PREVIOUS_FIXES.map(change => (
              <ChangeRow key={change.title} item={change} styles={styles} />
            ))}

            <Text style={styles.footerNote}>
              Tip: Tap and hold a download card to copy its link. Use the ✕ on a card to clear it
              from history — your downloaded files stay safe in your gallery.
            </Text>
          </ScrollView>

          <TouchableOpacity style={styles.doneBtn} onPress={onClose} activeOpacity={0.8}>
            <Text style={styles.doneBtnText}>Got it</Text>
          </TouchableOpacity>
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
      maxHeight: '86%',
      backgroundColor: colors.cardBackground,
      borderRadius: spacing.borderRadiusXl,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.lg,
    },
    header: {
      marginBottom: spacing.sm,
    },
    badge: {
      alignSelf: 'flex-start',
      backgroundColor: colors.primaryMuted,
      borderRadius: 999,
      paddingHorizontal: 10,
      paddingVertical: 4,
      marginBottom: spacing.sm,
      borderWidth: 1,
      borderColor: colors.primary,
    },
    badgeText: {
      color: colors.primaryLight,
      fontSize: 10,
      fontWeight: '800',
      letterSpacing: 0.6,
    },
    title: {
      fontSize: 20,
      fontWeight: '800',
      color: colors.textPrimary,
    },
    subtitle: {
      fontSize: 12.5,
      color: colors.textSecondary,
      marginTop: 4,
      lineHeight: 18,
    },
    scroll: {
      marginTop: spacing.sm,
    },
    scrollContent: {
      paddingBottom: spacing.sm,
      paddingRight: 4,
    },
    sectionHeader: {
      fontSize: 13,
      fontWeight: '800',
      color: colors.textPrimary,
      marginTop: spacing.sm,
      marginBottom: spacing.sm,
      letterSpacing: 0.2,
    },
    changeRow: {
      flexDirection: 'row',
      backgroundColor: colors.inputBg,
      borderRadius: spacing.borderRadiusMd,
      borderWidth: 1,
      borderColor: colors.border,
      padding: spacing.sm,
      marginBottom: spacing.sm,
    },
    changeIconWrap: {
      width: 28,
      height: 28,
      borderRadius: 14,
      backgroundColor: colors.primaryMuted,
      alignItems: 'center',
      justifyContent: 'center',
      marginRight: spacing.sm,
    },
    changeIcon: {
      fontSize: 13,
      color: colors.primaryLight,
      fontWeight: '800',
    },
    changeTextCol: {
      flex: 1,
    },
    changeTitle: {
      fontSize: 13,
      fontWeight: '700',
      color: colors.textPrimary,
      marginBottom: 2,
    },
    changeText: {
      fontSize: 11.5,
      color: colors.textSecondary,
      lineHeight: 16.5,
    },
    footerNote: {
      fontSize: 11.5,
      color: colors.textMuted,
      lineHeight: 17,
      marginTop: spacing.xs,
      marginBottom: spacing.xs,
    },
    doneBtn: {
      backgroundColor: colors.primary,
      paddingVertical: 13,
      borderRadius: spacing.borderRadiusLg,
      alignItems: 'center',
      marginTop: spacing.md,
    },
    doneBtnText: {
      color: '#FFFFFF',
      fontSize: 15,
      fontWeight: '700',
    },
  });
