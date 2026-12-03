import { StyleSheet, View } from 'react-native';

type IconProps = {
  size?: number;
  color: string;
};

/**
 * Crisp, zero-dependency geometric icon set rendered with pure React Native views.
 * Eliminates OEM emoji / Unicode glyph inconsistency across vivo, Xiaomi, Pixel, etc.
 */

export function ComposeIcon({ size = 18, color }: IconProps) {
  const box = Math.round(size * 0.78);
  const stroke = Math.max(1.5, size * 0.1);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.composeBox,
          {
            width: box,
            height: box,
            borderRadius: Math.round(size * 0.2),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      />
      <View
        style={[
          styles.abs,
          {
            width: Math.round(size * 0.56),
            height: stroke,
            borderRadius: stroke,
            backgroundColor: color,
            transform: [{ translateX: size * 0.08 }, { translateY: -size * 0.08 }, { rotate: '-45deg' }],
          },
        ]}
      />
    </View>
  );
}

export function ChevronIcon({
  size = 12,
  color,
  direction = 'right',
}: IconProps & { direction?: 'right' | 'down' | 'up' | 'left' }) {
  const dim = Math.round(size * 0.54);
  const stroke = Math.max(1.6, size * 0.14);
  const rot =
    direction === 'right'
      ? '45deg'
      : direction === 'down'
        ? '135deg'
        : direction === 'left'
          ? '225deg'
          : '-45deg';
  const shiftY = direction === 'down' ? -size * 0.1 : direction === 'up' ? size * 0.1 : 0;
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={{
          width: dim,
          height: dim,
          borderTopWidth: stroke,
          borderRightWidth: stroke,
          borderColor: color,
          transform: [{ translateY: shiftY }, { rotate: rot }],
        }}
      />
    </View>
  );
}

export function BackArrowIcon({ size = 18, color }: IconProps) {
  const stroke = Math.max(1.75, size * 0.1);
  const head = Math.round(size * 0.42);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={{
          width: Math.round(size * 0.68),
          height: stroke,
          borderRadius: stroke,
          backgroundColor: color,
        }}
      />
      <View
        style={[
          styles.abs,
          {
            left: Math.round(size * 0.2),
            width: head,
            height: head,
            borderBottomWidth: stroke,
            borderLeftWidth: stroke,
            borderColor: color,
            transform: [{ rotate: '45deg' }],
          },
        ]}
      />
    </View>
  );
}

export function CloseIcon({ size = 14, color }: IconProps) {
  const stroke = Math.max(1.7, size * 0.13);
  const len = Math.round(size * 0.84);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.abs,
          {
            width: len,
            height: stroke,
            borderRadius: stroke,
            backgroundColor: color,
            transform: [{ rotate: '45deg' }],
          },
        ]}
      />
      <View
        style={[
          styles.abs,
          {
            width: len,
            height: stroke,
            borderRadius: stroke,
            backgroundColor: color,
            transform: [{ rotate: '-45deg' }],
          },
        ]}
      />
    </View>
  );
}

export function CheckIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.9, size * 0.13);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={{
          width: Math.round(size * 0.62),
          height: Math.round(size * 0.34),
          borderLeftWidth: stroke,
          borderBottomWidth: stroke,
          borderColor: color,
          transform: [{ translateY: -size * 0.08 }, { rotate: '-45deg' }],
        }}
      />
    </View>
  );
}

export function PlusIcon({ size = 18, color }: IconProps) {
  const stroke = Math.max(1.8, size * 0.1);
  const len = Math.round(size * 0.72);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View style={[styles.abs, { width: len, height: stroke, borderRadius: stroke, backgroundColor: color }]} />
      <View style={[styles.abs, { width: stroke, height: len, borderRadius: stroke, backgroundColor: color }]} />
    </View>
  );
}

export function SendArrowIcon({ size = 18, color }: IconProps) {
  const stroke = Math.max(2, size * 0.11);
  const head = Math.round(size * 0.42);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={{
          width: stroke,
          height: Math.round(size * 0.64),
          borderRadius: stroke,
          backgroundColor: color,
        }}
      />
      <View
        style={[
          styles.abs,
          {
            top: Math.round(size * 0.2),
            width: head,
            height: head,
            borderTopWidth: stroke,
            borderLeftWidth: stroke,
            borderColor: color,
            transform: [{ rotate: '45deg' }],
          },
        ]}
      />
    </View>
  );
}

export function LockIcon({ size = 15, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.11);
  const shackleW = Math.round(size * 0.48);
  const shackleH = Math.round(size * 0.38);
  const bodyW = Math.round(size * 0.74);
  const bodyH = Math.round(size * 0.48);
  return (
    <View style={[styles.colCenter, { width: size, height: size }]}>
      <View
        style={[
          styles.noBottomOverlap,
          {
            width: shackleW,
            height: shackleH,
            borderTopLeftRadius: shackleW / 2,
            borderTopRightRadius: shackleW / 2,
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      />
      <View
        style={[
          styles.center,
          {
            width: bodyW,
            height: bodyH,
            borderRadius: Math.round(size * 0.16),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      >
        <View style={{ width: stroke, height: stroke * 1.4, borderRadius: stroke, backgroundColor: color }} />
      </View>
    </View>
  );
}

export function ShieldIcon({ size = 15, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.11);
  const w = Math.round(size * 0.74);
  const h = Math.round(size * 0.84);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.center,
          {
            width: w,
            height: h,
            borderTopLeftRadius: Math.round(size * 0.16),
            borderTopRightRadius: Math.round(size * 0.16),
            borderBottomLeftRadius: Math.round(w * 0.56),
            borderBottomRightRadius: Math.round(w * 0.56),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      >
        <View
          style={{
            width: Math.round(size * 0.3),
            height: Math.round(size * 0.18),
            borderLeftWidth: stroke * 0.9,
            borderBottomWidth: stroke * 0.9,
            borderColor: color,
            transform: [{ translateY: -1 }, { rotate: '-45deg' }],
          }}
        />
      </View>
    </View>
  );
}

export function BoltIcon({ size = 15, color }: IconProps) {
  const w = Math.round(size * 0.32);
  const h = Math.round(size * 0.48);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.triangleSidesTransparent,
          {
            borderBottomWidth: h,
            borderLeftWidth: w,
            borderRightWidth: Math.round(w * 0.25),
            borderBottomColor: color,
            transform: [{ translateX: -size * 0.05 }, { translateY: size * 0.05 }],
          },
        ]}
      />
      <View
        style={[
          styles.triangleSidesTransparent,
          {
            borderTopWidth: h,
            borderRightWidth: w,
            borderLeftWidth: Math.round(w * 0.25),
            borderTopColor: color,
            transform: [{ translateX: size * 0.05 }, { translateY: -size * 0.05 }],
          },
        ]}
      />
    </View>
  );
}

export function PhoneScreenIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.1);
  const w = Math.round(size * 0.62);
  const h = Math.round(size * 0.88);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.phoneBody,
          {
            width: w,
            height: h,
            borderRadius: Math.round(size * 0.18),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      >
        <View
          style={[
            styles.radius2,
            {
              width: Math.round(w * 0.42),
              height: Math.max(1.5, stroke * 0.9),
              backgroundColor: color,
              marginBottom: Math.round(size * 0.1),
            },
          ]}
        />
      </View>
    </View>
  );
}

export function FolderIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.1);
  const w = Math.round(size * 0.84);
  const h = Math.round(size * 0.6);
  return (
    <View style={[styles.colCenter, { width: size, height: size }]}>
      <View
        style={[
          styles.folderTab,
          {
            marginLeft: Math.round((size - w) / 2),
            width: Math.round(w * 0.44),
            height: Math.round(size * 0.16),
            borderTopLeftRadius: Math.round(size * 0.1),
            borderTopRightRadius: Math.round(size * 0.1),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      />
      <View
        style={[
          styles.folderBody,
          {
            width: w,
            height: h,
            borderRadius: Math.round(size * 0.14),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      />
    </View>
  );
}

export function SparkleIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.6, size * 0.11);
  const d = Math.round(size * 0.62);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={{
          width: d,
          height: d,
          borderRadius: Math.round(d * 0.2),
          borderWidth: stroke,
          borderColor: color,
          transform: [{ rotate: '45deg' }],
        }}
      />
      <View
        style={[
          styles.abs,
          {
            width: Math.round(size * 0.2),
            height: Math.round(size * 0.2),
            borderRadius: size,
            backgroundColor: color,
          },
        ]}
      />
    </View>
  );
}

export function AppGridIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.4, size * 0.1);
  const tile = Math.round(size * 0.34);
  const gap = Math.max(2, Math.round(size * 0.12));
  const radius = Math.round(size * 0.1);
  return (
    <View style={[styles.center, { width: size, height: size, gap }]}>
      <View style={[styles.row, { gap }]}>
        <View style={{ width: tile, height: tile, borderRadius: radius, borderWidth: stroke, borderColor: color }} />
        <View style={{ width: tile, height: tile, borderRadius: radius, borderWidth: stroke, borderColor: color }} />
      </View>
      <View style={[styles.row, { gap }]}>
        <View style={{ width: tile, height: tile, borderRadius: radius, borderWidth: stroke, borderColor: color }} />
        <View style={{ width: tile, height: tile, borderRadius: radius, borderWidth: stroke, borderColor: color }} />
      </View>
    </View>
  );
}

export function MemoryIcon({ size = 15, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.1);
  const r = Math.round(size * 0.72);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.center,
          {
            width: r,
            height: r,
            borderRadius: r / 2,
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      >
        <View
          style={{
            width: Math.round(r * 0.36),
            height: Math.round(r * 0.36),
            borderRadius: r,
            backgroundColor: color,
          }}
        />
      </View>
    </View>
  );
}

export function SlidersIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.1);
  const lineW = Math.round(size * 0.8);
  const knob = Math.round(size * 0.24);
  return (
    <View style={[styles.colCenter, { width: size, height: size, gap: Math.round(size * 0.24) }]}>
      <View style={[styles.center, { width: lineW, height: knob }]}>
        <View style={{ width: lineW, height: stroke, borderRadius: stroke, backgroundColor: color }} />
        <View
          style={[
            styles.abs,
            {
              left: Math.round(lineW * 0.18),
              width: knob,
              height: knob,
              borderRadius: knob / 2,
              backgroundColor: color,
            },
          ]}
        />
      </View>
      <View style={[styles.center, { width: lineW, height: knob }]}>
        <View style={{ width: lineW, height: stroke, borderRadius: stroke, backgroundColor: color }} />
        <View
          style={[
            styles.abs,
            {
              right: Math.round(lineW * 0.18),
              width: knob,
              height: knob,
              borderRadius: knob / 2,
              backgroundColor: color,
            },
          ]}
        />
      </View>
    </View>
  );
}

export function CopyIcon({ size = 14, color }: IconProps) {
  const stroke = Math.max(1.4, size * 0.1);
  const box = Math.round(size * 0.62);
  const r = Math.round(size * 0.14);
  return (
    <View style={{ width: size, height: size }}>
      <View
        style={[
          styles.abs,
          styles.copyBack,
          {
            width: box,
            height: box,
            borderRadius: r,
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      />
      <View
        style={[
          styles.abs,
          styles.copyFront,
          {
            width: box,
            height: box,
            borderRadius: r,
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      />
    </View>
  );
}

export function HomeIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.6, size * 0.1);
  const roof = Math.round(size * 0.52);
  const wallW = Math.round(size * 0.62);
  const wallH = Math.round(size * 0.42);
  return (
    <View style={[styles.colCenter, { width: size, height: size }]}>
      <View
        style={{
          width: roof,
          height: roof,
          borderTopWidth: stroke,
          borderLeftWidth: stroke,
          borderColor: color,
          transform: [{ translateY: Math.round(size * 0.16) }, { rotate: '45deg' }],
        }}
      />
      <View
        style={{
          width: wallW,
          height: wallH,
          borderLeftWidth: stroke,
          borderRightWidth: stroke,
          borderBottomWidth: stroke,
          borderBottomLeftRadius: Math.round(size * 0.12),
          borderBottomRightRadius: Math.round(size * 0.12),
          borderColor: color,
          marginTop: -Math.round(size * 0.14),
        }}
      />
    </View>
  );
}

export function KeyboardIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.1);
  const w = Math.round(size * 0.88);
  const h = Math.round(size * 0.62);
  const dot = Math.max(2, Math.round(size * 0.12));
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.colCenter,
          styles.gap2,
          {
            width: w,
            height: h,
            borderRadius: Math.round(size * 0.16),
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      >
        <View style={[styles.row, styles.gap25]}>
          <View style={[styles.radius1, { width: dot, height: dot, backgroundColor: color }]} />
          <View style={[styles.radius1, { width: dot, height: dot, backgroundColor: color }]} />
          <View style={[styles.radius1, { width: dot, height: dot, backgroundColor: color }]} />
        </View>
        <View
          style={[
            styles.radius1,
            { width: Math.round(w * 0.48), height: Math.max(1.5, stroke * 0.9), backgroundColor: color },
          ]}
        />
      </View>
    </View>
  );
}

export function RefreshIcon({ size = 15, color }: IconProps) {
  const stroke = Math.max(1.6, size * 0.11);
  const r = Math.round(size * 0.74);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.refreshArc,
          {
            width: r,
            height: r,
            borderRadius: r / 2,
            borderWidth: stroke,
            borderColor: color,
            transform: [{ rotate: '-20deg' }],
          },
        ]}
      />
      <View
        style={[
          styles.abs,
          {
            top: Math.round(size * 0.16),
            right: Math.round(size * 0.14),
            width: Math.round(size * 0.24),
            height: Math.round(size * 0.24),
            borderTopWidth: stroke,
            borderRightWidth: stroke,
            borderColor: color,
            transform: [{ rotate: '15deg' }],
          },
        ]}
      />
    </View>
  );
}

export function InfoIcon({ size = 16, color }: IconProps) {
  const stroke = Math.max(1.5, size * 0.1);
  const r = Math.round(size * 0.82);
  return (
    <View style={[styles.center, { width: size, height: size }]}>
      <View
        style={[
          styles.colCenter,
          styles.gap2,
          {
            width: r,
            height: r,
            borderRadius: r / 2,
            borderWidth: stroke,
            borderColor: color,
          },
        ]}
      >
        <View style={{ width: stroke, height: stroke, borderRadius: stroke, backgroundColor: color }} />
        <View style={{ width: stroke, height: Math.round(r * 0.34), borderRadius: stroke, backgroundColor: color }} />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  center: { alignItems: 'center', justifyContent: 'center' },
  colCenter: { flexDirection: 'column', alignItems: 'center', justifyContent: 'center' },
  row: { flexDirection: 'row', alignItems: 'center' },
  abs: { position: 'absolute' },
  phoneBody: { alignItems: 'center', justifyContent: 'flex-end' },
  composeBox: { borderTopColor: 'transparent', borderRightColor: 'transparent' },
  noBottomOverlap: { borderBottomWidth: 0, marginBottom: -1 },
  triangleSidesTransparent: {
    width: 0,
    height: 0,
    borderLeftColor: 'transparent',
    borderRightColor: 'transparent',
  },
  radius1: { borderRadius: 1 },
  radius2: { borderRadius: 2 },
  folderTab: { alignSelf: 'flex-start', borderBottomWidth: 0, marginBottom: -1 },
  folderBody: { borderTopLeftRadius: 0 },
  copyBack: { top: 1, left: 1, opacity: 0.55 },
  copyFront: { bottom: 1, right: 1 },
  gap2: { gap: 2 },
  gap25: { gap: 2.5 },
  refreshArc: { borderRightColor: 'transparent' },
});
