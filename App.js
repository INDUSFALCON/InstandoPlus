import React, { useCallback, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import HomeScreen from './src/screens/HomeScreen';
import SplashScreen from './src/components/SplashScreen';
import { ThemeProvider } from './src/theme/ThemeContext';

export default function App() {
  const [splashVisible, setSplashVisible] = useState(true);
  const handleSplashFinish = useCallback(() => setSplashVisible(false), []);

  return (
    <SafeAreaProvider>
      <ThemeProvider>
        <View style={styles.root}>
          {splashVisible ? (
            // Dedicated splash screen only — HomeScreen is not mounted yet.
            <SplashScreen onFinish={handleSplashFinish} />
          ) : (
            <HomeScreen />
          )}
        </View>
      </ThemeProvider>
    </SafeAreaProvider>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
    backgroundColor: '#0B0F1A',
  },
});
