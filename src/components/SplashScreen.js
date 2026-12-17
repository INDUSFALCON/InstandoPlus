import React, { useEffect, useMemo, useRef } from 'react';
import {
  Animated,
  Easing,
  Image,
  StatusBar,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { APP_VERSION_LABEL } from '../constants/appInfo';

const DISPLAY_HOLD_MS = 600;
const FADE_DURATION_MS = 280;
const LOADER_WIDTH = 88;

/**
 * Dedicated full-screen splash screen.
 *
 * App.js renders this INSTEAD of HomeScreen, so the app UI is not mounted and
 * cannot show through behind it. After the intro animation + ~2s hold, the
 * splash fades out and App swaps to HomeScreen.
 */
export default function SplashScreen({ onFinish }) {
  const insets = useSafeAreaInsets();
  const overlayOpacity = useRef(new Animated.Value(1)).current;
  const logoOpacity = useRef(new Animated.Value(0)).current;
  const logoScale = useRef(new Animated.Value(0.9)).current;
  const textOpacity = useRef(new Animated.Value(0)).current;
  const textTranslateY = useRef(new Animated.Value(10)).current;
  const loaderProgress = useRef(new Animated.Value(0)).current;
  const finishedRef = useRef(false);
  const onFinishRef = useRef(onFinish);

  useEffect(() => {
    onFinishRef.current = onFinish;
  }, [onFinish]);

  useEffect(() => {
    const intro = Animated.sequence([
      Animated.parallel([
        Animated.timing(logoOpacity, {
          toValue: 1,
          duration: 320,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.spring(logoScale, {
          toValue: 1,
          friction: 7,
          tension: 60,
          useNativeDriver: true,
        }),
        Animated.sequence([
          Animated.delay(120),
          Animated.parallel([
            Animated.timing(textOpacity, {
              toValue: 1,
              duration: 260,
              easing: Easing.out(Easing.quad),
              useNativeDriver: true,
            }),
            Animated.timing(textTranslateY, {
              toValue: 0,
              duration: 260,
              easing: Easing.out(Easing.cubic),
              useNativeDriver: true,
            }),
          ]),
        ]),
        Animated.sequence([
          Animated.delay(180),
          Animated.timing(loaderProgress, {
            toValue: 1,
            duration: 1000,
            easing: Easing.inOut(Easing.cubic),
            useNativeDriver: false,
          }),
        ]),
      ]),
      Animated.delay(DISPLAY_HOLD_MS),
      Animated.timing(overlayOpacity, {
        toValue: 0,
        duration: FADE_DURATION_MS,
        easing: Easing.inOut(Easing.quad),
        useNativeDriver: true,
      }),
    ]);

    intro.start(({ finished }) => {
      if (finished && !finishedRef.current) {
        finishedRef.current = true;
        if (onFinishRef.current) {
          onFinishRef.current();
        }
      }
    });

    return () => {
      intro.stop();
    };
  }, [
    loaderProgress,
    logoOpacity,
    logoScale,
    overlayOpacity,
    textOpacity,
    textTranslateY,
  ]);

  const styles = useMemo(() => createStyles(insets), [insets]);

  const loaderWidth = loaderProgress.interpolate({
    inputRange: [0, 1],
    outputRange: [0, LOADER_WIDTH],
  });

  return (
    <Animated.View
      style={[styles.root, { opacity: overlayOpacity }]}
      accessibilityLabel="InstandoPlus splash screen"
    >
      <StatusBar barStyle="light-content" backgroundColor="#0B0F1A" />

      <Image
        source={require('../assets/splash-bg.png')}
        style={styles.bgImage}
        resizeMode="cover"
      />

      {/* Logo is centred in the screen, matching the native launch icon. */}
      <View style={styles.logoAnchor} pointerEvents="none">
        <Animated.View
          style={[
            styles.logoShadow,
            { opacity: logoOpacity, transform: [{ scale: logoScale }] },
          ]}
        >
          <Image
            source={require('../assets/app-icon.png')}
            style={styles.logo}
            accessibilityLabel="InstandoPlus app icon"
          />
        </Animated.View>
      </View>

      <Animated.View
        style={[
          styles.textBlock,
          {
            opacity: textOpacity,
            transform: [{ translateY: textTranslateY }],
          },
        ]}
        pointerEvents="none"
      >
        <View style={styles.wordmarkRow}>
          <Text style={styles.brandWhite}>Instando</Text>
          <Text style={styles.brandAccent}>Plus</Text>
        </View>
        <Text style={styles.tagline}>INSTAGRAM MEDIA DOWNLOADER</Text>
      </Animated.View>

      <View style={styles.bottomArea} pointerEvents="none">
        <View style={styles.loaderTrack}>
          <Animated.View style={[styles.loaderFill, { width: loaderWidth }]} />
        </View>
        <Text style={styles.versionText}>{APP_VERSION_LABEL}</Text>
      </View>
    </Animated.View>
  );
}

const createStyles = insets =>
  StyleSheet.create({
    root: {
      flex: 1,
      backgroundColor: '#0B0F1A',
      overflow: 'hidden',
    },
    bgImage: {
      position: 'absolute',
      top: 0,
      left: 0,
      width: '100%',
      height: '100%',
    },
    logoAnchor: {
      position: 'absolute',
      top: 0,
      left: 0,
      right: 0,
      bottom: 0,
      alignItems: 'center',
      justifyContent: 'center',
    },
    logoShadow: {
      width: 116,
      height: 116,
      borderRadius: 27,
      backgroundColor: '#0B0F1A',
      shadowColor: '#3B82F6',
      shadowOffset: { width: 0, height: 10 },
      shadowOpacity: 0.4,
      shadowRadius: 20,
      elevation: 16,
    },
    logo: {
      width: '100%',
      height: '100%',
      borderRadius: 27,
      resizeMode: 'contain',
    },
    textBlock: {
      position: 'absolute',
      top: '50%',
      left: 0,
      right: 0,
      marginTop: 82,
      alignItems: 'center',
    },
    wordmarkRow: {
      flexDirection: 'row',
      alignItems: 'center',
      justifyContent: 'center',
    },
    brandWhite: {
      color: '#FFFFFF',
      fontSize: 38,
      fontWeight: '800',
      letterSpacing: 0.2,
    },
    brandAccent: {
      color: '#E1306C',
      fontSize: 38,
      fontWeight: '800',
      letterSpacing: 0.2,
    },
    tagline: {
      color: '#8B95AA',
      fontSize: 11,
      fontWeight: '700',
      letterSpacing: 1.8,
      marginTop: 12,
    },
    bottomArea: {
      position: 'absolute',
      left: 0,
      right: 0,
      bottom: Math.max(insets.bottom + 20, 34),
      alignItems: 'center',
    },
    loaderTrack: {
      width: LOADER_WIDTH,
      height: 3,
      borderRadius: 1.5,
      backgroundColor: 'rgba(255, 255, 255, 0.10)',
      overflow: 'hidden',
      marginBottom: 14,
    },
    loaderFill: {
      height: 3,
      borderRadius: 1.5,
      backgroundColor: '#E1306C',
    },
    versionText: {
      color: '#5B6478',
      fontSize: 11,
      fontWeight: '600',
      letterSpacing: 0.5,
    },
  });
