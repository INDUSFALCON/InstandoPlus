import React, { useMemo } from 'react';
import {
  View,
  Text,
  StyleSheet,
  Modal,
  TouchableOpacity,
  ScrollView,
  Switch,
} from 'react-native';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import { APP_VERSION_LABEL } from '../constants/appInfo';

export default function SettingsModal({
  visible,
  onClose,
  onCheckPermission,
  onCheckUpdates,
}) {
  const { colors, mode, isDark, toggleTheme } = useTheme();
  const styles = useMemo(() => createStyles(colors), [colors]);

  return (
    <Modal
      visible={visible}
      animationType="slide"
      transparent={true}
      onRequestClose={onClose}
    >
      <View style={styles.overlay}>
        <View style={styles.modalCard}>
          {/* Header */}
          <View style={styles.header}>
            <Text style={styles.title}>InstandoPlus Settings & Info</Text>
            <TouchableOpacity onPress={onClose} style={styles.closeBtn}>
              <Text style={styles.closeText}>✕</Text>
            </TouchableOpacity>
          </View>

          <ScrollView style={styles.body} showsVerticalScrollIndicator={false}>
            {/* Appearance / theme */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>🎨 Appearance</Text>
              <View style={styles.themeRow}>
                <View style={styles.themeTextCol}>
                  <Text style={styles.themeLabel}>Dark Mode</Text>
                  <Text style={styles.themeHint}>
                    {isDark
                      ? 'Dark interface is active. Turn off for light mode.'
                      : 'Light interface is active. Turn on for dark mode.'}
                  </Text>
                </View>
                <Switch
                  value={isDark}
                  onValueChange={toggleTheme}
                  trackColor={{ false: colors.borderLight, true: colors.primary }}
                  thumbColor="#FFFFFF"
                  accessibilityLabel="Toggle dark mode"
                />
              </View>
              <View style={styles.themePreviewRow}>
                <TouchableOpacity
                  style={[
                    styles.themeChip,
                    mode === 'dark' && styles.themeChipActive,
                  ]}
                  onPress={() => mode !== 'dark' && toggleTheme()}
                  activeOpacity={0.75}
                >
                  <Text
                    style={[
                      styles.themeChipText,
                      mode === 'dark' && styles.themeChipTextActive,
                    ]}
                  >
                    🌙 Dark
                  </Text>
                </TouchableOpacity>
                <TouchableOpacity
                  style={[
                    styles.themeChip,
                    mode === 'light' && styles.themeChipActive,
                  ]}
                  onPress={() => mode !== 'light' && toggleTheme()}
                  activeOpacity={0.75}
                >
                  <Text
                    style={[
                      styles.themeChipText,
                      mode === 'light' && styles.themeChipTextActive,
                    ]}
                  >
                    ☀️ Light
                  </Text>
                </TouchableOpacity>
              </View>
            </View>

            {/* History controls & gestures */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>🧭 History & Gestures</Text>
              <Text style={styles.sectionText}>
                • Tap the <Text style={styles.highlight}>✕</Text> at the top-right of a history card
                to remove that card. Your downloaded file stays safe in your gallery.{'\n'}
                • <Text style={styles.highlight}>Tap and hold</Text> any download card to copy its
                original post or reel URL to the clipboard.{'\n'}
                • Use the red <Text style={styles.highlight}>Retry all failed</Text> button at the
                top of Download History to re-queue every failed download at once.{'\n'}
                • Use the green <Text style={styles.highlight}>Clear downloaded</Text> button
                beside it to remove only successfully downloaded cards after confirmation. Failed
                downloads stay in the list so you can retry them, and your downloaded files stay
                in the gallery.{'\n'}
                • Each card has Open, Share and Delete actions; failed cards have Retry and Delete.
              </Text>
            </View>

            {/* Share to Download workflow guide */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>⚡ Share-to-Download (Zero Click)</Text>
              <Text style={styles.sectionText}>
                1. Open Instagram and choose any Reel or Post.{'\n'}
                2. Tap Share and select InstandoPlus.{'\n'}
                3. Download begins instantly in the background.{'\n'}
                4. A notification shows progress and disappears when completed.{'\n'}
                5. Check your phone Gallery.
              </Text>
            </View>

            {/* Storage directory info */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>📁 Storage Location</Text>
              <Text style={styles.sectionText}>
                • All downloads: <Text style={styles.highlight}>DCIM/InstandoPlus/</Text>{'\n'}
                • Photos and videos are kept together in one folder.{'\n'}
                • Filename format:{' '}
                <Text style={styles.highlight}>username_M_D_YY_XXXXXX.ext</Text> using the download
                date, for example <Text style={styles.highlight}>aim9x_12_8_26_483920.mp4</Text>.{'\n'}
                • Photos keep their original aspect ratio (no 1:1 crop).{'\n'}
                All media is indexed into Android MediaStore so it appears immediately in Google
                Photos and your phone's Gallery app.
              </Text>
            </View>

            {/* Automatic updates */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>🔄 Automatic Updates</Text>
              <Text style={styles.sectionText}>
                InstandoPlus checks GitHub for a newer build when it launches, downloads the update
                automatically and then asks you to tap Install in the Android system prompt. Your
                downloads and history are kept.{'\n'}
                Installed build: <Text style={styles.highlight}>{APP_VERSION_LABEL}</Text>
              </Text>
              <TouchableOpacity
                style={styles.permissionBtn}
                onPress={onCheckUpdates}
                activeOpacity={0.7}
              >
                <Text style={styles.permissionBtnText}>Check for Updates</Text>
              </TouchableOpacity>
            </View>

            {/* Permissions */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>🔔 Notification Permission</Text>
              <Text style={styles.sectionText}>
                Android 13+ requires notification permission to display ongoing download progress bars and completion alerts.
              </Text>
              <TouchableOpacity
                style={styles.permissionBtn}
                onPress={onCheckPermission}
                activeOpacity={0.7}
              >
                <Text style={styles.permissionBtnText}>Request / Verify Permission</Text>
              </TouchableOpacity>
            </View>

            {/* Battery optimization */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>🔋 Background Execution</Text>
              <Text style={styles.sectionText}>
                InstandoPlus utilizes Android WorkManager. Downloads persist reliably even if
                InstandoPlus is removed from recent apps or the phone screen is locked.
              </Text>
            </View>

            {/* Privacy info */}
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>🔒 Privacy & Security</Text>
              <Text style={styles.sectionText}>
                • Only public Instagram Reels and photo/video posts are supported.{'\n'}
                • Stories, highlights and full-profile downloads were removed.{'\n'}
                • No login required — no account credentials are stored.{'\n'}
                • Download history and theme preference stay on this device.{'\n'}
                • No analytics, trackers or ads.{'\n'}
                • Personal use utility.{'\n'}
                • Installed build: <Text style={styles.highlight}>{APP_VERSION_LABEL}</Text>
              </Text>
            </View>
          </ScrollView>

          {/* Footer */}
          <TouchableOpacity style={styles.doneBtn} onPress={onClose} activeOpacity={0.8}>
            <Text style={styles.doneBtnText}>Close</Text>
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
      justifyContent: 'flex-end',
    },
    modalCard: {
      backgroundColor: colors.cardBackground,
      borderTopLeftRadius: spacing.borderRadiusXl,
      borderTopRightRadius: spacing.borderRadiusXl,
      borderWidth: 1,
      borderColor: colors.border,
      maxHeight: '85%',
      padding: spacing.xl,
    },
    header: {
      flexDirection: 'row',
      justifyContent: 'space-between',
      alignItems: 'center',
      marginBottom: spacing.lg,
    },
    title: {
      fontSize: 20,
      fontWeight: '800',
      color: colors.textPrimary,
    },
    closeBtn: {
      width: 32,
      height: 32,
      borderRadius: 16,
      backgroundColor: colors.cardBackgroundElevated,
      alignItems: 'center',
      justifyContent: 'center',
    },
    closeText: {
      color: colors.textSecondary,
      fontSize: 14,
      fontWeight: 'bold',
    },
    body: {
      marginBottom: spacing.lg,
    },
    section: {
      marginBottom: spacing.lg,
      backgroundColor: colors.inputBg,
      padding: spacing.md,
      borderRadius: spacing.borderRadiusMd,
      borderWidth: 1,
      borderColor: colors.border,
    },
    sectionTitle: {
      fontSize: 14,
      fontWeight: '700',
      color: colors.primaryLight,
      marginBottom: spacing.xs,
    },
    themeRow: {
      flexDirection: 'row',
      alignItems: 'center',
      justifyContent: 'space-between',
      marginTop: spacing.xs,
    },
    themeTextCol: {
      flex: 1,
      paddingRight: spacing.md,
    },
    themeLabel: {
      fontSize: 14,
      fontWeight: '700',
      color: colors.textPrimary,
    },
    themeHint: {
      fontSize: 11.5,
      color: colors.textSecondary,
      marginTop: 2,
      lineHeight: 16,
    },
    themePreviewRow: {
      flexDirection: 'row',
      marginTop: spacing.md,
    },
    themeChip: {
      flex: 1,
      alignItems: 'center',
      paddingVertical: 8,
      borderRadius: spacing.borderRadiusSm,
      borderWidth: 1,
      borderColor: colors.border,
      backgroundColor: colors.cardBackground,
      marginRight: spacing.sm,
    },
    themeChipActive: {
      borderColor: colors.primary,
      backgroundColor: colors.primaryMuted,
    },
    themeChipText: {
      fontSize: 12.5,
      fontWeight: '600',
      color: colors.textSecondary,
    },
    themeChipTextActive: {
      color: colors.primaryLight,
      fontWeight: '800',
    },
    sectionText: {
      fontSize: 12.5,
      color: colors.textSecondary,
      lineHeight: 18,
    },
    highlight: {
      color: colors.textPrimary,
      fontWeight: 'bold',
    },
    permissionBtn: {
      backgroundColor: colors.primaryMuted,
      borderWidth: 1,
      borderColor: colors.primary,
      paddingVertical: 8,
      paddingHorizontal: 12,
      borderRadius: spacing.borderRadiusSm,
      alignItems: 'center',
      marginTop: spacing.sm,
    },
    permissionBtnText: {
      color: colors.primaryLight,
      fontSize: 12.5,
      fontWeight: '700',
    },
    doneBtn: {
      backgroundColor: colors.primary,
      paddingVertical: 14,
      borderRadius: spacing.borderRadiusLg,
      alignItems: 'center',
    },
    doneBtnText: {
      color: '#FFFFFF',
      fontSize: 15,
      fontWeight: '700',
    },
  });
