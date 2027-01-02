import { apiUrl } from './apiBase';

export interface RgbColor {
  r: number;
  g: number;
  b: number;
}

export interface HslColor {
  h: number; // 0..360
  s: number; // 0..1
  l: number; // 0..1
}

export interface DynamicPalette {
  accentHex: string;
  accentFgHex: string;
  accentRgb: string;
  miniBgHex: string;
  ambientTopHex: string;
  ambientMidHex: string;
  orb1Rgba: string;
  orb2Rgba: string;
  swatches: string[];
}

export function clampByte(val: number): number {
  if (!Number.isFinite(val)) return 0;
  return Math.max(0, Math.min(255, Math.round(val)));
}

export function rgbToHex({ r, g, b }: RgbColor): string {
  const toHex = (n: number) => clampByte(n).toString(16).padStart(2, '0');
  return `#${toHex(r)}${toHex(g)}${toHex(b)}`;
}

export function rgbToHsl(r: number, g: number, b: number): HslColor {
  const rn = clampByte(r) / 255;
  const gn = clampByte(g) / 255;
  const bn = clampByte(b) / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;

  if (max === min) {
    return { h: 0, s: 0, l };
  }

  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);

  let h = 0;
  switch (max) {
    case rn:
      h = (gn - bn) / d + (gn < bn ? 6 : 0);
      break;
    case gn:
      h = (bn - rn) / d + 2;
      break;
    case bn:
      h = (rn - gn) / d + 4;
      break;
  }
  h *= 60;

  return { h, s, l };
}

export function hslToRgb(h: number, s: number, l: number): RgbColor {
  const hue = ((h % 360) + 360) % 360;
  const sat = Math.max(0, Math.min(1, s));
  const lig = Math.max(0, Math.min(1, l));

  if (sat === 0) {
    const v = clampByte(lig * 255);
    return { r: v, g: v, b: v };
  }

  const q = lig < 0.5 ? lig * (1 + sat) : lig + sat - lig * sat;
  const p = 2 * lig - q;
  const hueToChannel = (t: number) => {
    let tn = t;
    if (tn < 0) tn += 1;
    if (tn > 1) tn -= 1;
    if (tn < 1 / 6) return p + (q - p) * 6 * tn;
    if (tn < 1 / 2) return q;
    if (tn < 2 / 3) return p + (q - p) * (2 / 3 - tn) * 6;
    return p;
  };

  const hNorm = hue / 360;
  return {
    r: clampByte(hueToChannel(hNorm + 1 / 3) * 255),
    g: clampByte(hueToChannel(hNorm) * 255),
    b: clampByte(hueToChannel(hNorm - 1 / 3) * 255),
  };
}

export function getRelativeLuminance({ r, g, b }: RgbColor): number {
  const toLinear = (c: number) => {
    const s = clampByte(c) / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  };
  return 0.2126 * toLinear(r) + 0.7152 * toLinear(g) + 0.0722 * toLinear(b);
}

export function getContrastRatio(a: RgbColor, b: RgbColor): number {
  const la = getRelativeLuminance(a);
  const lb = getRelativeLuminance(b);
  const lighter = Math.max(la, lb);
  const darker = Math.min(la, lb);
  return (lighter + 0.05) / (darker + 0.05);
}

/**
 * Adjusts a dominant RGB color so it maintains WCAG AA contrast against the active theme surface
 * and chooses an accessible foreground text color (`--fm-accent-fg`).
 */
export function buildAccessiblePalette(
  primary: RgbColor,
  secondary: RgbColor,
  isLightTheme: boolean
): DynamicPalette {
  const hsl = rgbToHsl(primary.r, primary.g, primary.b);

  // Preserve neutral monochrome covers gracefully, otherwise keep vivid saturation
  const isMonochrome = hsl.s < 0.1;
  const targetSat = isMonochrome
    ? 0.08
    : isLightTheme
    ? Math.max(0.50, Math.min(0.84, hsl.s))
    : Math.max(0.28, Math.min(0.62, hsl.s));

  let targetLight = isLightTheme
    ? Math.max(0.32, Math.min(0.46, hsl.l))
    : Math.max(0.68, Math.min(0.84, hsl.l));

  const referenceBg: RgbColor = isLightTheme
    ? { r: 234, g: 240, b: 248 }
    : { r: 16, g: 16, b: 20 };

  let adapted = hslToRgb(hsl.h, targetSat, targetLight);

  for (let i = 0; i < 12; i++) {
    if (getContrastRatio(adapted, referenceBg) >= 4.5) break;
    targetLight = isLightTheme
      ? Math.max(0.22, targetLight - 0.03)
      : Math.min(0.88, targetLight + 0.03);
    adapted = hslToRgb(hsl.h, targetSat, targetLight);
  }

  const darkFg: RgbColor = { r: 14, g: 17, b: 27 };
  const lightFg: RgbColor = { r: 255, g: 255, b: 255 };
  const fg =
    getContrastRatio(adapted, darkFg) >= getContrastRatio(adapted, lightFg)
      ? darkFg
      : lightFg;

  const secHsl = rgbToHsl(secondary.r, secondary.g, secondary.b);
  const adaptedSecondary = hslToRgb(
    secHsl.s < 0.08 ? (hsl.h + 42) % 360 : secHsl.h,
    Math.max(0.35, Math.min(0.75, secHsl.s < 0.08 ? 0.5 : secHsl.s)),
    isLightTheme ? 0.52 : 0.64
  );

  const miniBgRgb: RgbColor = isLightTheme
    ? {
        r: clampByte(255 * 0.90 + adapted.r * 0.10),
        g: clampByte(255 * 0.90 + adapted.g * 0.10),
        b: clampByte(255 * 0.90 + adapted.b * 0.10),
      }
    : {
        r: clampByte(20 * 0.85 + adapted.r * 0.15),
        g: clampByte(20 * 0.85 + adapted.g * 0.15),
        b: clampByte(24 * 0.85 + adapted.b * 0.15),
      };

  const ambientTopRgb = hslToRgb(hsl.h, Math.min(0.55, Math.max(0.22, hsl.s)), 0.19);
  const ambientMidRgb = hslToRgb(hsl.h, Math.min(0.45, Math.max(0.16, hsl.s)), 0.09);

  return {
    accentHex: rgbToHex(adapted),
    accentFgHex: rgbToHex(fg),
    accentRgb: `${adapted.r}, ${adapted.g}, ${adapted.b}`,
    miniBgHex: rgbToHex(miniBgRgb),
    ambientTopHex: rgbToHex(ambientTopRgb),
    ambientMidHex: rgbToHex(ambientMidRgb),
    orb1Rgba: `rgba(${adapted.r}, ${adapted.g}, ${adapted.b}, 0.22)`,
    orb2Rgba: `rgba(${adaptedSecondary.r}, ${adaptedSecondary.g}, ${adaptedSecondary.b}, 0.17)`,
    swatches: [rgbToHex(primary), rgbToHex(adapted), rgbToHex(adaptedSecondary)],
  };
}

/**
 * Extracts dominant + secondary vibrant colors from an RGBA Uint8ClampedArray/number[] buffer
 * using vibrancy-weighted hue histogram quantization.
 */
export function extractDominantPaletteFromPixels(
  rgba: Uint8ClampedArray | number[],
  isLightTheme: boolean
): DynamicPalette | null {
  if (!rgba || rgba.length < 4) return null;

  const HUE_BINS = 24; // 15 deg per bucket
  const buckets = Array.from({ length: HUE_BINS }, () => ({
    weightSum: 0,
    rSum: 0,
    gSum: 0,
    bSum: 0,
  }));

  let fallbackWeight = 0;
  let fallbackR = 0;
  let fallbackG = 0;
  let fallbackB = 0;

  for (let i = 0; i + 3 < rgba.length; i += 4) {
    const r = rgba[i];
    const g = rgba[i + 1];
    const b = rgba[i + 2];
    const a = rgba[i + 3];
    if (a < 128) continue;

    const { h, s, l } = rgbToHsl(r, g, b);

    // Keep mild fallback average for monochrome/desaturated covers
    if (l > 0.08 && l < 0.92) {
      fallbackWeight += 1;
      fallbackR += r;
      fallbackG += g;
      fallbackB += b;
    }

    // Skip near-black, near-white, or washed-out neutral pixels for vibrant dominant pick
    if (l < 0.1 || l > 0.9 || s < 0.16) continue;

    // Favor mid-luminance and higher saturation pixels
    const luminanceFactor = 1 - Math.abs(l - 0.52) * 1.3;
    const weight = (0.35 + s * 2.2) * Math.max(0.2, luminanceFactor);
    const binIdx = Math.floor((h % 360) / (360 / HUE_BINS));
    const bucket = buckets[binIdx];
    bucket.weightSum += weight;
    bucket.rSum += r * weight;
    bucket.gSum += g * weight;
    bucket.bSum += b * weight;
  }

  const ranked = buckets
    .map((b, idx) => ({ ...b, idx }))
    .filter((b) => b.weightSum > 0)
    .sort((a, b) => b.weightSum - a.weightSum);

  let primary: RgbColor;
  let secondary: RgbColor;

  if (ranked.length > 0) {
    const top = ranked[0];
    primary = {
      r: top.rSum / top.weightSum,
      g: top.gSum / top.weightSum,
      b: top.bSum / top.weightSum,
    };

    // Pick a secondary hue bin at least 2 bins (~30 deg) away for rich dual-orb contrast
    const distinctSecond = ranked.find((b) => {
      const diff = Math.abs(b.idx - top.idx);
      const wrapDiff = Math.min(diff, HUE_BINS - diff);
      return wrapDiff >= 2;
    });

    if (distinctSecond) {
      secondary = {
        r: distinctSecond.rSum / distinctSecond.weightSum,
        g: distinctSecond.gSum / distinctSecond.weightSum,
        b: distinctSecond.bSum / distinctSecond.weightSum,
      };
    } else {
      const pHsl = rgbToHsl(primary.r, primary.g, primary.b);
      secondary = hslToRgb((pHsl.h + 45) % 360, pHsl.s, pHsl.l);
    }
  } else if (fallbackWeight > 0) {
    primary = {
      r: fallbackR / fallbackWeight,
      g: fallbackG / fallbackWeight,
      b: fallbackB / fallbackWeight,
    };
    secondary = primary;
  } else {
    return null;
  }

  return buildAccessiblePalette(primary, secondary, isLightTheme);
}

// Cache raw pixel extraction results per image URL + theme polarity
const paletteCache = new Map<string, DynamicPalette | null>();

function resolveCanvasReadableUrl(imageUrl: string): string {
  if (!imageUrl) return '';
  if (imageUrl.startsWith('/') || imageUrl.startsWith('data:') || imageUrl.startsWith('blob:')) {
    return imageUrl;
  }
  try {
    const parsed = new URL(imageUrl);
    if (typeof window !== 'undefined' && parsed.origin === window.location.origin) {
      return imageUrl;
    }
    if (parsed.protocol === 'https:') {
      return apiUrl(`/api/artwork-proxy?url=${encodeURIComponent(imageUrl)}`);
    }
  } catch {
    return imageUrl;
  }
  return imageUrl;
}

export async function extractArtworkPalette(
  imageUrl: string,
  isLightTheme: boolean
): Promise<DynamicPalette | null> {
  if (!imageUrl || typeof document === 'undefined') return null;

  const cacheKey = `${isLightTheme ? 'L' : 'D'}:${imageUrl}`;
  if (paletteCache.has(cacheKey)) {
    return paletteCache.get(cacheKey) || null;
  }

  const targetUrl = resolveCanvasReadableUrl(imageUrl);
  if (!targetUrl) return null;

  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.referrerPolicy = 'no-referrer';

    const finish = (palette: DynamicPalette | null) => {
      if (paletteCache.size > 80) {
        const firstKey = paletteCache.keys().next().value;
        if (firstKey) paletteCache.delete(firstKey);
      }
      paletteCache.set(cacheKey, palette);
      resolve(palette);
    };

    img.onload = () => {
      try {
        const canvas = document.createElement('canvas');
        const size = 48;
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext('2d', { willReadFrequently: true });
        if (!ctx) {
          finish(null);
          return;
        }
        ctx.drawImage(img, 0, 0, size, size);
        const imageData = ctx.getImageData(0, 0, size, size);
        const palette = extractDominantPaletteFromPixels(imageData.data, isLightTheme);
        finish(palette);
      } catch {
        finish(null);
      }
    };

    img.onerror = () => finish(null);
    img.src = targetUrl;
  });
}

export function applyDynamicPaletteToDocument(palette: DynamicPalette): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  root.style.setProperty('--fm-accent', palette.accentHex);
  root.style.setProperty('--fm-accent-fg', palette.accentFgHex);
  root.style.setProperty('--fm-accent-rgb', palette.accentRgb);
  root.style.setProperty('--fm-accent-subtle', `rgba(${palette.accentRgb}, 0.18)`);
  root.style.setProperty('--fm-accent-border', `rgba(${palette.accentRgb}, 0.42)`);
  root.style.setProperty('--fm-player-bg', palette.miniBgHex);
  root.style.setProperty('--fm-ambient-top', palette.ambientTopHex);
  root.style.setProperty('--fm-ambient-mid', palette.ambientMidHex);
  root.style.setProperty('--fm-orb-1', palette.orb1Rgba);
  root.style.setProperty('--fm-orb-2', palette.orb2Rgba);

  const bgColor = getComputedStyle(root).getPropertyValue('--fm-bg').trim() || '#141416';
  const fmDesktop = (window as any)?.fmDesktop;
  if (fmDesktop?.updateTitleBar) {
    fmDesktop.updateTitleBar(bgColor, palette.accentHex).catch(() => {});
  }
}

/* ==========================================================================
   Soft Themes (9) & Soft Accent Presets (8) — Android v1.0.115 Parity
   ========================================================================== */

export type BaseThemeId =
  | 'SOFT_CHARCOAL'
  | 'SOFT_COCOA'
  | 'SOFT_SLATE'
  | 'AMOLED_SOFT'
  | 'SOFT_CREAM'
  | 'SOFT_SAGE'
  | 'SOFT_LAVENDER'
  | 'SOFT_ROSE'
  | 'SOFT_MIST';

export type SoftThemeCategory = 'soft-dark' | 'soft-light';

export interface AccentPreset {
  id: string;
  name: string;
  hex: string;
  rgb: string;
  fg: string;
}

export interface SoftThemeDefinition {
  id: BaseThemeId;
  name: string;
  subtitle: string;
  category: SoftThemeCategory;
  isLight: boolean;
  bg: string;
  surface: string;
  accent: string;
  previewSwatches: [string, string, string];
  vars: Record<string, string>;
}

const SOFT_THEME_STORAGE_KEY = 'fm_soft_theme_id';
const LEGACY_THEME_STORAGE_KEY = 'fm_theme_id';

export const ACCENT_PRESETS: AccentPreset[] = [
  { id: 'sage', name: 'Sage', hex: '#9AB38C', rgb: '154, 179, 140', fg: '#11170E' },
  { id: 'sand', name: 'Sand', hex: '#D4B499', rgb: '212, 180, 153', fg: '#1C150F' },
  { id: 'mist', name: 'Mist', hex: '#A3BDD4', rgb: '163, 189, 212', fg: '#0F1820' },
  { id: 'lavender', name: 'Lavender', hex: '#B8A8D8', rgb: '184, 168, 216', fg: '#171222' },
  { id: 'rose', name: 'Rose', hex: '#D4A1A8', rgb: '212, 161, 168', fg: '#211013' },
  { id: 'terracotta', name: 'Terracotta', hex: '#C9927A', rgb: '201, 146, 122', fg: '#1F120C' },
  { id: 'moss', name: 'Moss', hex: '#7E9A74', rgb: '126, 154, 116', fg: '#0E160B' },
  { id: 'neutral', name: 'Neutral', hex: '#C8C8CE', rgb: '200, 200, 206', fg: '#121215' },
];

function buildSoftThemeVars(params: {
  isLight: boolean;
  bg: string;
  surface: string;
  elevated: string;
  hover: string;
  headerBg: string;
  sidebarBg: string;
  playerBg: string;
  text: string;
  muted: string;
  accent: string;
  accentFg: string;
  accentRgb: string;
  border: string;
  highlight: string;
  ambientTop: string;
  ambientMid: string;
  inputBg: string;
}): Record<string, string> {
  const {
    isLight,
    bg,
    surface,
    elevated,
    hover,
    headerBg,
    sidebarBg,
    playerBg,
    text,
    muted,
    accent,
    accentFg,
    accentRgb,
    border,
    highlight,
    ambientTop,
    ambientMid,
    inputBg,
  } = params;

  return {
    '--fm-bg': bg,
    '--fm-bg-elevated': elevated,
    '--fm-surface-card': surface,
    '--fm-surface-hover': hover,
    '--fm-header-bg': headerBg,
    '--fm-sidebar-bg': sidebarBg,
    '--fm-sidebar-border': border,
    '--fm-player-bg': playerBg,
    '--fm-text': text,
    '--fm-text-muted': muted,
    '--fm-accent': accent,
    '--fm-accent-fg': accentFg,
    '--fm-accent-rgb': accentRgb,
    '--fm-accent-subtle': `rgba(${accentRgb}, ${isLight ? '0.14' : '0.16'})`,
    '--fm-accent-border': `rgba(${accentRgb}, ${isLight ? '0.36' : '0.40'})`,
    '--fm-ambient-top': ambientTop,
    '--fm-ambient-mid': ambientMid,
    '--fm-glass': surface,
    '--fm-glass-strong': elevated,
    '--fm-glass-border': border,
    '--fm-glass-highlight': highlight,
    '--fm-glass-blur': '12px',
    '--fm-glass-sat': '105%',
    '--fm-glass-sheen': '0.3',
    '--fm-orb-1': 'rgba(255, 255, 255, 0.0)',
    '--fm-orb-2': 'rgba(255, 255, 255, 0.0)',
    '--fm-orb-opacity': '0',
    '--fm-input-bg': inputBg,
    '--fm-chip-bg': surface,
    '--fm-chip-text': text,
    '--fm-chip-border': border,
  };
}

export const THEMES: SoftThemeDefinition[] = [
  // Soft Dark (4)
  {
    id: 'SOFT_CHARCOAL',
    name: 'Soft Charcoal',
    subtitle: 'Warm matte charcoal with muted sage accent',
    category: 'soft-dark',
    isLight: false,
    bg: '#141416',
    surface: '#1D1D21',
    accent: '#B8C9A9',
    previewSwatches: ['#141416', '#1D1D21', '#B8C9A9'],
    vars: buildSoftThemeVars({
      isLight: false,
      bg: '#141416',
      surface: '#1D1D21',
      elevated: '#242429',
      hover: '#2A2A30',
      headerBg: 'rgba(20, 20, 22, 0.94)',
      sidebarBg: 'rgba(22, 22, 26, 0.98)',
      playerBg: '#1D1D21',
      text: '#EDEDE8',
      muted: '#A1A19C',
      accent: '#B8C9A9',
      accentFg: '#141911',
      accentRgb: '184, 201, 169',
      border: 'rgba(255, 255, 255, 0.08)',
      highlight: 'rgba(255, 255, 255, 0.09)',
      ambientTop: '#1D1D21',
      ambientMid: '#141416',
      inputBg: '#1B1B1F',
    }),
  },
  {
    id: 'SOFT_COCOA',
    name: 'Soft Cocoa',
    subtitle: 'Cozy espresso dark with warm sand accent',
    category: 'soft-dark',
    isLight: false,
    bg: '#181413',
    surface: '#231D1B',
    accent: '#D4B499',
    previewSwatches: ['#181413', '#231D1B', '#D4B499'],
    vars: buildSoftThemeVars({
      isLight: false,
      bg: '#181413',
      surface: '#231D1B',
      elevated: '#2B2421',
      hover: '#332B28',
      headerBg: 'rgba(24, 20, 19, 0.94)',
      sidebarBg: 'rgba(27, 22, 21, 0.98)',
      playerBg: '#231D1B',
      text: '#F0E8E2',
      muted: '#AE9E94',
      accent: '#D4B499',
      accentFg: '#1C150F',
      accentRgb: '212, 180, 153',
      border: 'rgba(240, 224, 210, 0.09)',
      highlight: 'rgba(240, 224, 210, 0.10)',
      ambientTop: '#231D1B',
      ambientMid: '#181413',
      inputBg: '#201A18',
    }),
  },
  {
    id: 'SOFT_SLATE',
    name: 'Soft Slate',
    subtitle: 'Calm blue-gray dark with soft mist accent',
    category: 'soft-dark',
    isLight: false,
    bg: '#12151A',
    surface: '#1B2028',
    accent: '#A3BDD4',
    previewSwatches: ['#12151A', '#1B2028', '#A3BDD4'],
    vars: buildSoftThemeVars({
      isLight: false,
      bg: '#12151A',
      surface: '#1B2028',
      elevated: '#222833',
      hover: '#2A313E',
      headerBg: 'rgba(18, 21, 26, 0.94)',
      sidebarBg: 'rgba(20, 24, 30, 0.98)',
      playerBg: '#1B2028',
      text: '#E9EEF4',
      muted: '#96A3B3',
      accent: '#A3BDD4',
      accentFg: '#0F1820',
      accentRgb: '163, 189, 212',
      border: 'rgba(210, 225, 245, 0.09)',
      highlight: 'rgba(210, 225, 245, 0.10)',
      ambientTop: '#1B2028',
      ambientMid: '#12151A',
      inputBg: '#181D24',
    }),
  },
  {
    id: 'AMOLED_SOFT',
    name: 'AMOLED Soft',
    subtitle: 'True black canvas with gentle neutral silver accent',
    category: 'soft-dark',
    isLight: false,
    bg: '#000000',
    surface: '#111113',
    accent: '#C8C8CE',
    previewSwatches: ['#000000', '#111113', '#C8C8CE'],
    vars: buildSoftThemeVars({
      isLight: false,
      bg: '#000000',
      surface: '#111113',
      elevated: '#18181B',
      hover: '#222226',
      headerBg: 'rgba(0, 0, 0, 0.94)',
      sidebarBg: 'rgba(9, 9, 11, 0.98)',
      playerBg: '#111113',
      text: '#F2F2F4',
      muted: '#9E9EA6',
      accent: '#C8C8CE',
      accentFg: '#111113',
      accentRgb: '200, 200, 206',
      border: 'rgba(255, 255, 255, 0.09)',
      highlight: 'rgba(255, 255, 255, 0.10)',
      ambientTop: '#111113',
      ambientMid: '#000000',
      inputBg: '#111113',
    }),
  },
  // Soft Light (5)
  {
    id: 'SOFT_CREAM',
    name: 'Soft Cream',
    subtitle: 'Warm paper daylight with earthy moss accent',
    category: 'soft-light',
    isLight: true,
    bg: '#F6F4EE',
    surface: '#ECE8DF',
    accent: '#5D734F',
    previewSwatches: ['#F6F4EE', '#ECE8DF', '#5D734F'],
    vars: buildSoftThemeVars({
      isLight: true,
      bg: '#F6F4EE',
      surface: '#ECE8DF',
      elevated: '#FFFFFF',
      hover: '#E3DED3',
      headerBg: 'rgba(246, 244, 238, 0.94)',
      sidebarBg: 'rgba(242, 239, 231, 0.98)',
      playerBg: '#ECE8DF',
      text: '#262420',
      muted: '#625E55',
      accent: '#5D734F',
      accentFg: '#FFFFFF',
      accentRgb: '93, 115, 79',
      border: 'rgba(38, 36, 32, 0.10)',
      highlight: 'rgba(255, 255, 255, 0.65)',
      ambientTop: '#ECE8DF',
      ambientMid: '#F6F4EE',
      inputBg: '#ECE8DF',
    }),
  },
  {
    id: 'SOFT_SAGE',
    name: 'Soft Sage',
    subtitle: 'Restful botanical tint with deep forest accent',
    category: 'soft-light',
    isLight: true,
    bg: '#EFF3EE',
    surface: '#E3EAE1',
    accent: '#3E6B52',
    previewSwatches: ['#EFF3EE', '#E3EAE1', '#3E6B52'],
    vars: buildSoftThemeVars({
      isLight: true,
      bg: '#EFF3EE',
      surface: '#E3EAE1',
      elevated: '#FAFDF9',
      hover: '#D8E2D5',
      headerBg: 'rgba(239, 243, 238, 0.94)',
      sidebarBg: 'rgba(233, 239, 231, 0.98)',
      playerBg: '#E3EAE1',
      text: '#1C251F',
      muted: '#536358',
      accent: '#3E6B52',
      accentFg: '#FFFFFF',
      accentRgb: '62, 107, 82',
      border: 'rgba(28, 37, 31, 0.10)',
      highlight: 'rgba(255, 255, 255, 0.65)',
      ambientTop: '#E3EAE1',
      ambientMid: '#EFF3EE',
      inputBg: '#E3EAE1',
    }),
  },
  {
    id: 'SOFT_LAVENDER',
    name: 'Soft Lavender',
    subtitle: 'Dusty lilac paper with muted plum accent',
    category: 'soft-light',
    isLight: true,
    bg: '#F3F0F7',
    surface: '#E8E3F0',
    accent: '#6B5491',
    previewSwatches: ['#F3F0F7', '#E8E3F0', '#6B5491'],
    vars: buildSoftThemeVars({
      isLight: true,
      bg: '#F3F0F7',
      surface: '#E8E3F0',
      elevated: '#FCFAFF',
      hover: '#DDD6E8',
      headerBg: 'rgba(243, 240, 247, 0.94)',
      sidebarBg: 'rgba(238, 234, 244, 0.98)',
      playerBg: '#E8E3F0',
      text: '#231E2E',
      muted: '#5E566E',
      accent: '#6B5491',
      accentFg: '#FFFFFF',
      accentRgb: '107, 84, 145',
      border: 'rgba(35, 30, 46, 0.10)',
      highlight: 'rgba(255, 255, 255, 0.65)',
      ambientTop: '#E8E3F0',
      ambientMid: '#F3F0F7',
      inputBg: '#E8E3F0',
    }),
  },
  {
    id: 'SOFT_ROSE',
    name: 'Soft Rose',
    subtitle: 'Muted blush daylight with dusty rosewood accent',
    category: 'soft-light',
    isLight: true,
    bg: '#F8F0F0',
    surface: '#EFE4E4',
    accent: '#8F515B',
    previewSwatches: ['#F8F0F0', '#EFE4E4', '#8F515B'],
    vars: buildSoftThemeVars({
      isLight: true,
      bg: '#F8F0F0',
      surface: '#EFE4E4',
      elevated: '#FFFAFA',
      hover: '#E6D8D8',
      headerBg: 'rgba(248, 240, 240, 0.94)',
      sidebarBg: 'rgba(244, 234, 234, 0.98)',
      playerBg: '#EFE4E4',
      text: '#2B1F21',
      muted: '#6B5659',
      accent: '#8F515B',
      accentFg: '#FFFFFF',
      accentRgb: '143, 81, 91',
      border: 'rgba(43, 31, 33, 0.10)',
      highlight: 'rgba(255, 255, 255, 0.65)',
      ambientTop: '#EFE4E4',
      ambientMid: '#F8F0F0',
      inputBg: '#EFE4E4',
    }),
  },
  {
    id: 'SOFT_MIST',
    name: 'Soft Mist',
    subtitle: 'Airy cool daylight with slate blue accent',
    category: 'soft-light',
    isLight: true,
    bg: '#EEF3F7',
    surface: '#E2EAF1',
    accent: '#446684',
    previewSwatches: ['#EEF3F7', '#E2EAF1', '#446684'],
    vars: buildSoftThemeVars({
      isLight: true,
      bg: '#EEF3F7',
      surface: '#E2EAF1',
      elevated: '#F9FCFF',
      hover: '#D6E1EB',
      headerBg: 'rgba(238, 243, 247, 0.94)',
      sidebarBg: 'rgba(232, 239, 245, 0.98)',
      playerBg: '#E2EAF1',
      text: '#1B242C',
      muted: '#526270',
      accent: '#446684',
      accentFg: '#FFFFFF',
      accentRgb: '68, 102, 132',
      border: 'rgba(27, 36, 44, 0.10)',
      highlight: 'rgba(255, 255, 255, 0.65)',
      ambientTop: '#E2EAF1',
      ambientMid: '#EEF3F7',
      inputBg: '#E2EAF1',
    }),
  },
];

const LEGACY_THEME_MAP: Record<string, BaseThemeId> = {
  'apple-liquid-glass': 'SOFT_CHARCOAL',
  LIQUID_GLASS: 'SOFT_CHARCOAL',
  'yt-dark': 'SOFT_CHARCOAL',
  YT_DARK: 'SOFT_CHARCOAL',
  'ios-glass-dark': 'SOFT_CHARCOAL',
  IOS_GLASS_DARK: 'SOFT_CHARCOAL',
  'midnight-lime': 'SOFT_CHARCOAL',
  MIDNIGHT_LIME: 'SOFT_CHARCOAL',
  'oled-dynamic': 'AMOLED_SOFT',
  OLED_DYNAMIC: 'AMOLED_SOFT',
  amoled: 'AMOLED_SOFT',
  'amber-vinyl': 'SOFT_COCOA',
  AMBER_VINYL: 'SOFT_COCOA',
  'obsidian-rose': 'SOFT_COCOA',
  OBSIDIAN_ROSE: 'SOFT_COCOA',
  'aurora-cyan': 'SOFT_SLATE',
  AURORA_CYAN: 'SOFT_SLATE',
  'ios-glass-light': 'SOFT_MIST',
  IOS_GLASS_LIGHT: 'SOFT_MIST',
  'ios-frost': 'SOFT_MIST',
  'modern-light': 'SOFT_CREAM',
  MODERN_LIGHT: 'SOFT_CREAM',
  'clean-light': 'SOFT_CREAM',
};

export function mapLegacyThemeId(raw: string | null | undefined): BaseThemeId {
  if (!raw || typeof raw !== 'string') return 'SOFT_CHARCOAL';
  const trimmed = raw.trim();
  if (THEMES.some((t) => t.id === trimmed)) return trimmed as BaseThemeId;
  return LEGACY_THEME_MAP[trimmed] || 'SOFT_CHARCOAL';
}

export function loadStoredTheme(): BaseThemeId {
  if (typeof localStorage === 'undefined') return 'SOFT_CHARCOAL';
  try {
    const softRaw = localStorage.getItem(SOFT_THEME_STORAGE_KEY);
    if (softRaw) return mapLegacyThemeId(softRaw);
    const legacyRaw = localStorage.getItem(LEGACY_THEME_STORAGE_KEY);
    if (legacyRaw) return mapLegacyThemeId(legacyRaw);
  } catch {
    return 'SOFT_CHARCOAL';
  }
  return 'SOFT_CHARCOAL';
}

export function saveStoredTheme(themeId: BaseThemeId): void {
  const safeId = mapLegacyThemeId(themeId);
  if (typeof localStorage === 'undefined') return;
  try {
    localStorage.setItem(SOFT_THEME_STORAGE_KEY, safeId);
  } catch {
    // ignore storage errors
  }
}

function parseHexToRgb(hex: string): RgbColor | null {
  const clean = hex.replace('#', '').trim();
  if (clean.length === 3) {
    const r = parseInt(clean[0] + clean[0], 16);
    const g = parseInt(clean[1] + clean[1], 16);
    const b = parseInt(clean[2] + clean[2], 16);
    if ([r, g, b].some((n) => Number.isNaN(n))) return null;
    return { r, g, b };
  }
  if (clean.length === 6) {
    const r = parseInt(clean.slice(0, 2), 16);
    const g = parseInt(clean.slice(2, 4), 16);
    const b = parseInt(clean.slice(4, 6), 16);
    if ([r, g, b].some((n) => Number.isNaN(n))) return null;
    return { r, g, b };
  }
  return null;
}

export function applyThemeToDocument(
  themeId: BaseThemeId | string,
  accentHexOverride?: string
): SoftThemeDefinition {
  const resolvedId = mapLegacyThemeId(themeId);
  const theme = THEMES.find((t) => t.id === resolvedId) || THEMES[0];

  if (typeof document !== 'undefined') {
    const root = document.documentElement;
    root.setAttribute('data-theme', theme.id);

    Object.entries(theme.vars).forEach(([key, value]) => {
      root.style.setProperty(key, value);
    });

    let activeAccentHex = theme.accent;
    if (accentHexOverride) {
      const rgb = parseHexToRgb(accentHexOverride);
      if (rgb) {
        const darkFg: RgbColor = { r: 20, g: 20, b: 22 };
        const lightFg: RgbColor = { r: 255, g: 255, b: 255 };
        const fg =
          getContrastRatio(rgb, darkFg) >= getContrastRatio(rgb, lightFg)
            ? '#141416'
            : '#FFFFFF';
        const rgbStr = `${rgb.r}, ${rgb.g}, ${rgb.b}`;
        activeAccentHex = accentHexOverride;
        root.style.setProperty('--fm-accent', accentHexOverride);
        root.style.setProperty('--fm-accent-fg', fg);
        root.style.setProperty('--fm-accent-rgb', rgbStr);
        root.style.setProperty(
          '--fm-accent-subtle',
          `rgba(${rgbStr}, ${theme.isLight ? '0.14' : '0.16'})`
        );
        root.style.setProperty(
          '--fm-accent-border',
          `rgba(${rgbStr}, ${theme.isLight ? '0.36' : '0.40'})`
        );
      }
    }

    if (theme.isLight) {
      root.classList.remove('dark');
      root.classList.add('light');
    } else {
      root.classList.remove('light');
      root.classList.add('dark');
    }

    const fmDesktop = (window as any)?.fmDesktop;
    if (fmDesktop?.updateTitleBar) {
      fmDesktop.updateTitleBar(theme.bg, activeAccentHex).catch(() => {});
    }
  }

  return theme;
}
