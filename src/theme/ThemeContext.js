import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from 'react';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { colors as darkColors, lightColors } from './colors';

const THEME_STORAGE_KEY = '@instando_theme_mode';

const ThemeContext = createContext({
  mode: 'dark',
  isDark: true,
  colors: darkColors,
  setMode: () => {},
  toggleTheme: () => {},
  ready: false,
});

export function ThemeProvider({ children }) {
  const [mode, setModeState] = useState('dark');
  const [ready, setReady] = useState(false);

  useEffect(() => {
    let mounted = true;
    AsyncStorage.getItem(THEME_STORAGE_KEY)
      .then(saved => {
        if (!mounted) return;
        if (saved === 'light' || saved === 'dark') {
          setModeState(saved);
        }
      })
      .catch(() => {})
      .finally(() => {
        if (mounted) setReady(true);
      });
    return () => {
      mounted = false;
    };
  }, []);

  const setMode = useCallback(next => {
    if (next !== 'light' && next !== 'dark') return;
    setModeState(next);
    AsyncStorage.setItem(THEME_STORAGE_KEY, next).catch(() => {});
  }, []);

  const toggleTheme = useCallback(() => {
    setModeState(prev => {
      const next = prev === 'dark' ? 'light' : 'dark';
      AsyncStorage.setItem(THEME_STORAGE_KEY, next).catch(() => {});
      return next;
    });
  }, []);

  const value = useMemo(
    () => ({
      mode,
      isDark: mode === 'dark',
      colors: mode === 'light' ? lightColors : darkColors,
      setMode,
      toggleTheme,
      ready,
    }),
    [mode, setMode, toggleTheme, ready]
  );

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme() {
  return useContext(ThemeContext);
}
