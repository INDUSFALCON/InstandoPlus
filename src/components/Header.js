import React, { useMemo } from 'react';
import { View, Text, StyleSheet, TouchableOpacity, Image } from 'react-native';
import { useTheme } from '../theme/ThemeContext';
import { spacing } from '../theme/spacing';
import { APP_VERSION_LABEL } from '../constants/appInfo';

export default function Header({ onOpenSettings }) {
  const { colors } = useTheme();
  const styles = useMemo(() => createStyles(colors), [colors]);

  return (
    <View style={styles.container}>
      <View style={styles.leftContainer}>
        {/* InstandoPlus app icon */}
        <View style={styles.iconContainer}>
          <Image
            source={require('../assets/app-icon.png')}
            style={styles.appIcon}
            accessibilityLabel="InstandoPlus app icon"
          />
        </View>

        <View style={styles.textContainer}>
          <Text style={styles.appName}>InstandoPlus</Text>
          <Text style={styles.subtitle}>Instagram Media Downloader · {APP_VERSION_LABEL}</Text>
        </View>
      </View>

      {/* Settings / Info Button */}
      <TouchableOpacity
        style={styles.settingsButton}
        onPress={onOpenSettings}
        activeOpacity={0.7}
        accessibilityLabel="Settings and Information"
      >
        <Text style={styles.settingsIcon}>⚙</Text>
      </TouchableOpacity>
    </View>
  );
}

const createStyles = colors =>
  StyleSheet.create({
    container: {
      flexDirection: 'row',
      alignItems: 'center',
      justifyContent: 'space-between',
      paddingHorizontal: spacing.lg,
      paddingTop: spacing.md,
      paddingBottom: spacing.lg,
      borderBottomWidth: 1,
      borderBottomColor: colors.border,
      backgroundColor: colors.background,
    },
    leftContainer: {
      flexDirection: 'row',
      alignItems: 'center',
      flex: 1,
    },
    iconContainer: {
      width: 44,
      height: 44,
      borderRadius: spacing.borderRadiusMd,
      overflow: 'hidden',
      alignItems: 'center',
      justifyContent: 'center',
      marginRight: spacing.md,
      backgroundColor: '#0B1020',
    },
    appIcon: {
      width: '100%',
      height: '100%',
      resizeMode: 'cover',
    },
    textContainer: {
      justifyContent: 'center',
      flexShrink: 1,
    },
    appName: {
      fontSize: 22,
      fontWeight: '800',
      color: colors.textPrimary,
      letterSpacing: 0.5,
    },
    subtitle: {
      fontSize: 12,
      fontWeight: '500',
      color: colors.textSecondary,
      marginTop: 1,
    },
    settingsButton: {
      width: 40,
      height: 40,
      borderRadius: spacing.borderRadiusMd,
      backgroundColor: colors.cardBackground,
      borderWidth: 1,
      borderColor: colors.border,
      alignItems: 'center',
      justifyContent: 'center',
    },
    settingsIcon: {
      fontSize: 18,
      color: colors.textSecondary,
    },
  });
