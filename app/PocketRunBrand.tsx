import { useEffect, useRef } from 'react';
import { Animated, Image, StyleSheet, View } from 'react-native';

const POCKETRUN_LOGO_LIGHT = require('./assets/pocketrun_logo.png');
const POCKETRUN_LOGO_DARK = require('./assets/pocketrun_logo_dark.png');

/**
 * PocketRun Logo B2 ("双屏星轨"):
 * Airy pearl-ice squircle (soft sapphire-slate in dark mode) housing two bold overlapping
 * tilted phone screens bridged by a luminous 4-point AI star.
 */
export function PocketRunLogo({
  size = 64,
  dark = false,
}: {
  size?: number;
  dark?: boolean;
}) {
  const radius = Math.round(size * 0.245);
  return (
    <View
      accessibilityLabel="PocketRun 标志"
      style={[
        styles.logoShell,
        dark ? styles.logoShellDark : styles.logoShellLight,
        {
          width: size,
          height: size,
          borderRadius: radius,
        },
      ]}
    >
      <Image
        source={dark ? POCKETRUN_LOGO_DARK : POCKETRUN_LOGO_LIGHT}
        resizeMode="cover"
        style={[
          styles.logoImage,
          {
            width: size,
            height: size,
            borderRadius: radius,
          },
        ]}
      />
    </View>
  );
}

/**
 * Gemini-inspired ethereal pale ice-blue atmospheric wash rendered ONLY on the Welcome empty state.
 * Stacked soft progressive horizontal strips avoid any visible curved edge without extra native deps.
 */
export function WelcomeAtmosphere({ dark }: { dark: boolean }) {
  const bands = dark
    ? [
        styles.bandD1,
        styles.bandD2,
        styles.bandD3,
        styles.bandD4,
        styles.bandD5,
        styles.bandD6,
        styles.bandD7,
        styles.bandD8,
      ]
    : [
        styles.bandL1,
        styles.bandL2,
        styles.bandL3,
        styles.bandL4,
        styles.bandL5,
        styles.bandL6,
        styles.bandL7,
        styles.bandL8,
      ];
  return (
    <View pointerEvents="none" style={styles.atmosphereWrap}>
      {bands.map((bandStyle, idx) => (
        <View key={idx} style={[styles.atmosphereBand, bandStyle]} />
      ))}
    </View>
  );
}

/** Subtle low-frequency breathing dot for active Agent execution. */
export function PulseDot({ color }: { color: string }) {
  const opacity = useRef(new Animated.Value(0.35)).current;

  useEffect(() => {
    const loop = Animated.loop(
      Animated.sequence([
        Animated.timing(opacity, {
          toValue: 1,
          duration: 900,
          useNativeDriver: true,
        }),
        Animated.timing(opacity, {
          toValue: 0.35,
          duration: 900,
          useNativeDriver: true,
        }),
      ]),
    );
    loop.start();
    return () => loop.stop();
  }, [opacity]);

  return (
    <View style={[styles.pulseHalo, { backgroundColor: `${color}26` }]}>
      <Animated.View
        style={[styles.pulseCore, { backgroundColor: color, opacity }]}
      />
    </View>
  );
}

/** Minimal geometric two-line menu icon matching Gemini/ChatGPT mobile. */
export function MenuIcon({ color }: { color: string }) {
  return (
    <View style={styles.menuIconWrap}>
      <View style={[styles.menuLineLong, { backgroundColor: color }]} />
      <View style={[styles.menuLineShort, { backgroundColor: color }]} />
    </View>
  );
}

const styles = StyleSheet.create({
  logoShell: {
    alignItems: 'center',
    justifyContent: 'center',
    shadowColor: '#1E40AF',
    shadowOpacity: 0.14,
    shadowRadius: 16,
    shadowOffset: { width: 0, height: 6 },
    elevation: 4,
  },
  logoShellLight: {
    backgroundColor: '#F5F9FF',
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: 'rgba(37, 99, 235, 0.12)',
  },
  logoShellDark: {
    backgroundColor: '#152340',
    borderWidth: StyleSheet.hairlineWidth,
    borderColor: 'rgba(147, 197, 253, 0.22)',
  },
  logoImage: {
    overflow: 'hidden',
  },
  bandL1: { backgroundColor: 'rgba(226, 238, 254, 0.06)' },
  bandL2: { backgroundColor: 'rgba(226, 238, 254, 0.13)' },
  bandL3: { backgroundColor: 'rgba(224, 237, 254, 0.21)' },
  bandL4: { backgroundColor: 'rgba(221, 236, 254, 0.30)' },
  bandL5: { backgroundColor: 'rgba(218, 234, 254, 0.40)' },
  bandL6: { backgroundColor: 'rgba(214, 232, 254, 0.50)' },
  bandL7: { backgroundColor: 'rgba(210, 229, 254, 0.60)' },
  bandL8: { backgroundColor: 'rgba(206, 227, 254, 0.70)' },
  bandD1: { backgroundColor: 'rgba(30, 58, 108, 0.03)' },
  bandD2: { backgroundColor: 'rgba(30, 58, 108, 0.07)' },
  bandD3: { backgroundColor: 'rgba(30, 58, 108, 0.11)' },
  bandD4: { backgroundColor: 'rgba(30, 58, 108, 0.16)' },
  bandD5: { backgroundColor: 'rgba(30, 58, 108, 0.21)' },
  bandD6: { backgroundColor: 'rgba(30, 58, 108, 0.27)' },
  bandD7: { backgroundColor: 'rgba(30, 58, 108, 0.33)' },
  bandD8: { backgroundColor: 'rgba(30, 58, 108, 0.39)' },
  atmosphereWrap: {
    position: 'absolute',
    left: 0,
    right: 0,
    bottom: 0,
    height: 272,
    flexDirection: 'column',
  },
  atmosphereBand: {
    flex: 1,
  },
  pulseHalo: {
    width: 18,
    height: 18,
    borderRadius: 9,
    alignItems: 'center',
    justifyContent: 'center',
  },
  pulseCore: {
    width: 8,
    height: 8,
    borderRadius: 4,
  },
  menuIconWrap: {
    width: 18,
    gap: 5,
    alignItems: 'flex-start',
  },
  menuLineLong: {
    width: 18,
    height: 1.8,
    borderRadius: 1,
  },
  menuLineShort: {
    width: 12,
    height: 1.8,
    borderRadius: 1,
  },
});
