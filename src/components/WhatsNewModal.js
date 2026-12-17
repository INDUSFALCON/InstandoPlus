import React, { useMemo } from 'react';
import { View, Text, StyleSheet, Modal, TouchableOpacity, ScrollView } from 'react-native';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import { APP_VERSION_LABEL } from '../constants/appInfo';

const CURRENT_CHANGES = [
  {
    icon: '⚡',
    title: 'Faster photo & carousel downloads',
    text: 'Photo carousels now download slides in parallel (up to 8 at once inside one job) and prefer direct Instagram CDN links over the slower public gateway, so multi-photo posts finish much quicker.',
  },
  {
    icon: '🛠️',
    title: 'Fixed HTTP 403 on photo posts',
    text: 'Instagram CDN image links are signed. InstandoPlus now keeps those signed URLs intact instead of stripping resize parameters, which was making Instagram reject post photos with HTTP 403.',
  },
  {
    icon: '⏳',
    title: 'One-at-a-time download queue',
    text: 'Downloads now run strictly one active job at a time. Extra links you add stay safely in the queue and show "Waiting in queue…" until the current download finishes, fails or is cancelled.',
  },
  {
    icon: '🔄',
    title: 'More reliable downloads',
    text: 'Media resolution and individual slides retry automatically on transient failures. If a link is rejected or expires, the app fetches a fresh working link before giving up, and failed jobs never block the rest of the queue.',
  },
  {
    icon: '✨',
    title: 'Splash, OTA & history tools',
    text: 'Includes the full-screen InstandoPlus splash screen, automatic over-the-air updates with one-tap install, green Clear downloaded history button, real app icon in the header and light/dark themes.',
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
