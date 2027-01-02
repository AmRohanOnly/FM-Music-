import { Track } from '../data/musicCatalog';
import {
  EqualizerConfig,
  EqualizerProfile,
  DEFAULT_EQUALIZER_CONFIG,
  clampEqDb,
} from './webAudioEqualizer';

import {
  BaseThemeId as SoftBaseThemeId,
  SoftThemeCategory,
  SoftThemeDefinition,
  THEMES as SOFT_THEMES,
  ACCENT_PRESETS,
  applyThemeToDocument as softApplyThemeToDocument,
  loadStoredTheme as softLoadStoredTheme,
  mapLegacyThemeId as softMapLegacyThemeId,
  saveStoredTheme as softSaveStoredTheme,
} from './dynamicColorExtractor';

/* ==========================================================================
   Soft Themes Types & Interface Contracts (9 Soft Themes — Android Parity)
   ========================================================================== */

export type BaseThemeId = SoftBaseThemeId;

// Backward compatibility alias (includes read-only legacy bridge values for AppearancePage.tsx)
export type ThemeId = BaseThemeId | 'modern-light' | 'oled-dynamic';

export type AccentMode = 'preset' | 'custom' | 'dynamic';

export interface AccentConfig {
  mode: AccentMode;
  presetId?: string;
  customHex?: string;
}

export interface CuratedAccent {
  id: string;
  name: string;
  hex: string;
  rgb: [number, number, number];
  fg: string;
  orb1: string;
  orb2: string;
}

export interface ThemeConfig extends SoftThemeDefinition {
  category: SoftThemeCategory;
  colors: Record<string, string>;
}

/* ==========================================================================
   9 Curated Accent Colors
   ========================================================================== */

export const CURATED_ACCENTS: CuratedAccent[] = [
  {
    id: 'platinum',
    name: 'Liquid Platinum',
    hex: '#F5F5F7',
    rgb: [245, 245, 247],
    fg: '#0A0A0C',
    orb1: 'rgba(255, 255, 255, 0.08)',
    orb2: 'rgba(212, 212, 216, 0.06)',
  },
  {
    id: 'periwinkle',
    name: 'Ice Slate',
    hex: '#D4D4D8',
    rgb: [212, 212, 216],
    fg: '#0A0A0C',
    orb1: 'rgba(212, 212, 216, 0.12)',
    orb2: 'rgba(161, 161, 170, 0.08)',
  },
  {
    id: 'soft-lavender',
    name: 'Soft Lavender',
    hex: '#CFBDFE',
    rgb: [207, 189, 254],
    fg: '#120E1E',
    orb1: 'rgba(207, 189, 254, 0.14)',
    orb2: 'rgba(161, 161, 170, 0.08)',
  },
  {
    id: 'rose-quartz',
    name: 'Rose Quartz',
    hex: '#FFB4C8',
    rgb: [255, 180, 200],
    fg: '#1F0B12',
    orb1: 'rgba(255, 180, 200, 0.22)',
    orb2: 'rgba(255, 195, 158, 0.16)',
  },
  {
    id: 'sage-mint',
    name: 'Sage Mint',
    hex: '#9FE2BF',
    rgb: [159, 226, 191],
    fg: '#0A1A11',
    orb1: 'rgba(159, 226, 191, 0.20)',
    orb2: 'rgba(158, 219, 255, 0.16)',
  },
  {
    id: 'yt-red',
    name: 'YouTube Red',
    hex: '#FF0000',
    rgb: [255, 0, 0],
    fg: '#FFFFFF',
    orb1: 'rgba(255, 0, 0, 0.20)',
    orb2: 'rgba(255, 60, 60, 0.15)',
  },
  {
    id: 'electric-lime',
    name: 'Electric Lime',
    hex: '#B9F36A',
    rgb: [185, 243, 106],
    fg: '#0C1207',
    orb1: 'rgba(185, 243, 106, 0.18)',
    orb2: 'rgba(94, 129, 244, 0.15)',
  },
  {
    id: 'apple-azure',
    name: 'Apple Azure',
    hex: '#007AFF',
    rgb: [0, 122, 255],
    fg: '#FFFFFF',
    orb1: 'rgba(0, 122, 255, 0.22)',
    orb2: 'rgba(56, 189, 248, 0.18)',
  },
  {
    id: 'emerald-mint',
    name: 'Emerald Mint',
    hex: '#10B981',
    rgb: [16, 185, 129],
    fg: '#04160E',
    orb1: 'rgba(16, 185, 129, 0.20)',
    orb2: 'rgba(52, 211, 153, 0.16)',
  },
  {
    id: 'glacier-cyan',
    name: 'Glacier Cyan',
    hex: '#06B6D4',
    rgb: [6, 182, 212],
    fg: '#02141A',
    orb1: 'rgba(6, 182, 212, 0.20)',
    orb2: 'rgba(45, 212, 191, 0.16)',
  },
  {
    id: 'royal-purple',
    name: 'Royal Purple',
    hex: '#8B5CF6',
    rgb: [139, 92, 246],
    fg: '#FFFFFF',
    orb1: 'rgba(139, 92, 246, 0.22)',
    orb2: 'rgba(192, 132, 252, 0.16)',
  },
  {
    id: 'sunset-orange',
    name: 'Sunset Orange',
    hex: '#F97316',
    rgb: [249, 115, 22],
    fg: '#FFFFFF',
    orb1: 'rgba(249, 115, 22, 0.22)',
    orb2: 'rgba(251, 146, 60, 0.16)',
  },
  {
    id: 'velvet-rose',
    name: 'Velvet Rose',
    hex: '#FB7185',
    rgb: [251, 113, 133],
    fg: '#1C060B',
    orb1: 'rgba(251, 113, 133, 0.22)',
    orb2: 'rgba(244, 114, 182, 0.15)',
  },
  {
    id: 'amber-gold',
    name: 'Amber Gold',
    hex: '#FBBF24',
    rgb: [251, 191, 36],
    fg: '#1A1203',
    orb1: 'rgba(251, 191, 36, 0.22)',
    orb2: 'rgba(245, 158, 11, 0.16)',
  },
];

/* ==========================================================================
   WCAG AA Contrast & Color Utilities
   ========================================================================== */

export function hexToRgb(hex: string): { r: number; g: number; b: number } | null {
  if (!hex || typeof hex !== 'string') return null;
  const clean = hex.replace('#', '').trim();
  if (clean.length === 3) {
    const r = parseInt(clean[0] + clean[0], 16);
    const g = parseInt(clean[1] + clean[1], 16);
    const b = parseInt(clean[2] + clean[2], 16);
    if (isNaN(r) || isNaN(g) || isNaN(b)) return null;
    return { r, g, b };
  }
  if (clean.length === 6) {
    const r = parseInt(clean.substring(0, 2), 16);
    const g = parseInt(clean.substring(2, 4), 16);
    const b = parseInt(clean.substring(4, 6), 16);
    if (isNaN(r) || isNaN(g) || isNaN(b)) return null;
    return { r, g, b };
  }
  return null;
}

export function getRelativeLuminance(r: number, g: number, b: number): number {
  const [rs, gs, bs] = [r, g, b].map((val) => {
    const v = val / 255;
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * rs + 0.7152 * gs + 0.0722 * bs;
}

export function getContrastRatio(lum1: number, lum2: number): number {
  const lighter = Math.max(lum1, lum2);
  const darker = Math.min(lum1, lum2);
  return (lighter + 0.05) / (darker + 0.05);
}

export function getAccessibleFgColor(hex: string): string {
  const rgb = hexToRgb(hex);
  if (!rgb) return '#FFFFFF';
  const lum = getRelativeLuminance(rgb.r, rgb.g, rgb.b);
  const contrastWithWhite = getContrastRatio(1.0, lum);
  const contrastWithDark = getContrastRatio(lum, 0.015);
  return contrastWithDark >= contrastWithWhite ? '#0C1207' : '#FFFFFF';
}

/* ==========================================================================
   Base Theme Definitions (Delegated to 9 Soft Themes)
   ========================================================================== */

export const THEMES: ThemeConfig[] = SOFT_THEMES.map((t) => ({
  ...t,
  colors: t.vars,
}));

/* ==========================================================================
   Storage Keys
   ========================================================================== */

const STORAGE_KEYS = {
  THEME: 'fm_theme_id',
  ACCENT: 'fm_accent_config',
  LIKED_TRACKS: 'fm_liked_tracks',
  PLAYLISTS: 'fm_user_playlists',
  DOWNLOADED_IDS: 'fm_downloaded_ids',
  DOWNLOADED_TRACKS: 'fm_downloaded_tracks',
  CUSTOMIZATION: 'fm_player_customization',
  SEARCH_HISTORY: 'fm_search_history',
  LISTENING_HISTORY: 'fm_listening_history',
  PLAY_COUNTS: 'fm_play_counts',
  OLED_MIGRATED: 'fm_oled_v1_migrated',
  AMOLED_DEFAULT_MIGRATED: 'fm_amoled_default_v1',
  SCHEMA_VERSION: 'fm_storage_schema_v1',
};

const CURRENT_STORAGE_SCHEMA_VERSION = '2';

/* ==========================================================================
   Resilient Storage Helpers & IndexedDB Shadow Mirror
   ========================================================================== */

const IDB_NAME = 'fm_music_persistence_v1';
const IDB_STORE = 'kv';
let idbPromise: Promise<IDBDatabase | null> | null = null;

function openPersistenceDb(): Promise<IDBDatabase | null> {
  if (typeof window === 'undefined' || typeof indexedDB === 'undefined') {
    return Promise.resolve(null);
  }
  if (idbPromise) return idbPromise;
  idbPromise = new Promise((resolve) => {
    try {
      const req = indexedDB.open(IDB_NAME, 1);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(IDB_STORE)) {
          db.createObjectStore(IDB_STORE);
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
  return idbPromise;
}

function mirrorKeyToIdb(key: string, serializedValue: string): void {
  openPersistenceDb()
    .then((db) => {
      if (!db) return;
      try {
        const tx = db.transaction(IDB_STORE, 'readwrite');
        tx.objectStore(IDB_STORE).put(serializedValue, key);
      } catch {}
    })
    .catch(() => {});
}

function compactTrackForStorage(t: Track): Track {
  const { lyrics: _droppedLyrics, ...rest } = t;
  return rest;
}

function freeNonCriticalStorageForQuota(): void {
  try {
    const rawHist = localStorage.getItem(STORAGE_KEYS.LISTENING_HISTORY);
    if (rawHist) {
      const parsed = JSON.parse(rawHist);
      if (Array.isArray(parsed)) {
        const compacted = parsed.filter(isValidTrack).slice(0, 40).map((t) => compactTrackForStorage(normalizeTrack(t)));
        localStorage.setItem(STORAGE_KEYS.LISTENING_HISTORY, JSON.stringify(compacted));
      }
    }
  } catch {}
  try {
    const rawResume = localStorage.getItem(RESUME_POSITIONS_KEY);
    if (rawResume) {
      const parsed = JSON.parse(rawResume);
      if (parsed && typeof parsed === 'object') {
        const trimmed = Object.entries<any>(parsed)
          .filter(([, v]) => v?.track && isValidTrack(v.track))
          .sort(([, a], [, b]) => (Number(b?.updatedAt) || 0) - (Number(a?.updatedAt) || 0))
          .slice(0, 12)
          .map(([k, v]) => [k, { ...v, track: compactTrackForStorage(normalizeTrack(v.track)) }]);
        localStorage.setItem(RESUME_POSITIONS_KEY, JSON.stringify(Object.fromEntries(trimmed)));
      }
    }
  } catch {}
}

function safeSetStorageItem(key: string, value: string): boolean {
  if (typeof localStorage === 'undefined') return false;
  try {
    localStorage.setItem(key, value);
    mirrorKeyToIdb(key, value);
    return true;
  } catch {
    freeNonCriticalStorageForQuota();
    try {
      localStorage.setItem(key, value);
      mirrorKeyToIdb(key, value);
      return true;
    } catch {
      return false;
    }
  }
}

export function mapLegacyThemeId(raw: string | null | undefined): BaseThemeId {
  return softMapLegacyThemeId(raw);
}

export const normalizeThemeId = mapLegacyThemeId;

function normalizeLegacyThemeId(raw: string | null | undefined): BaseThemeId | null {
  if (!raw || typeof raw !== 'string') return null;
  return softMapLegacyThemeId(raw);
}

let hasRunStorageMigrations = false;

export function runStorageMigrations(): void {
  if (hasRunStorageMigrations || typeof window === 'undefined' || typeof localStorage === 'undefined') {
    return;
  }
  hasRunStorageMigrations = true;
  try {
    const rawTheme = localStorage.getItem(STORAGE_KEYS.THEME);
    if (rawTheme) {
      const migrated = softMapLegacyThemeId(rawTheme);
      if (migrated !== rawTheme) {
        localStorage.setItem(STORAGE_KEYS.THEME, migrated);
      }
      softSaveStoredTheme(migrated);
    }
    const curLyricsTheme = localStorage.getItem('fm_lyrics_theme_v1');
    if (!curLyricsTheme || curLyricsTheme === 'liquid-glass') {
      localStorage.setItem('fm_lyrics_theme_v1', 'amoled');
    }
    if (localStorage.getItem(STORAGE_KEYS.SCHEMA_VERSION) !== CURRENT_STORAGE_SCHEMA_VERSION) {
      localStorage.setItem(STORAGE_KEYS.SCHEMA_VERSION, CURRENT_STORAGE_SCHEMA_VERSION);
    }
  } catch {}
}

runStorageMigrations();

/* ==========================================================================
   Theme & Accent Persistence & Application Logic (Delegated to Soft Themes)
   ========================================================================== */

const DEFAULT_ACCENT_CONFIG: AccentConfig = {
  mode: 'dynamic',
  presetId: 'sage',
};

export function getStoredTheme(): BaseThemeId {
  try {
    runStorageMigrations();
    return softLoadStoredTheme();
  } catch {}
  return 'SOFT_CHARCOAL';
}

export function setStoredTheme(themeId: ThemeId | string): void {
  const safeId = softMapLegacyThemeId(themeId);
  softSaveStoredTheme(safeId);
  safeSetStorageItem(STORAGE_KEYS.THEME, safeId);
}

export const loadStoredTheme = getStoredTheme;
export const saveStoredTheme = setStoredTheme;

export function getStoredAccent(): AccentConfig {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.ACCENT);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object') {
        const mode: AccentMode = ['preset', 'custom', 'dynamic'].includes(parsed.mode)
          ? parsed.mode
          : 'dynamic';
        const resolvedPreset =
          typeof parsed.presetId === 'string' &&
          (ACCENT_PRESETS.some((a) => a.id === parsed.presetId) ||
            CURATED_ACCENTS.some((a) => a.id === parsed.presetId))
            ? parsed.presetId
            : 'sage';
        const customHex =
          typeof parsed.customHex === 'string' && hexToRgb(parsed.customHex)
            ? parsed.customHex
            : undefined;
        return {
          mode,
          presetId: resolvedPreset,
          customHex,
        };
      }
    }
  } catch {}
  return { ...DEFAULT_ACCENT_CONFIG };
}

export function setStoredAccent(accent: AccentConfig): void {
  safeSetStorageItem(STORAGE_KEYS.ACCENT, JSON.stringify(accent));
  if (typeof document !== 'undefined') {
    if (accent.mode === 'preset' && accent.presetId) {
      const found =
        ACCENT_PRESETS.find((a) => a.id === accent.presetId) ||
        CURATED_ACCENTS.find((a) => a.id === accent.presetId);
      if (found) applyAccentToDocument(found.hex);
    } else if (accent.mode === 'custom' && accent.customHex) {
      applyAccentToDocument(accent.customHex);
    }
  }
}

export function applyAccentToDocument(hex: string): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  const rgb = hexToRgb(hex) || { r: 184, g: 201, b: 169 };
  const fg = getAccessibleFgColor(hex);

  root.style.setProperty('--fm-accent', hex);
  root.style.setProperty('--fm-accent-fg', fg);
  root.style.setProperty('--fm-accent-rgb', `${rgb.r}, ${rgb.g}, ${rgb.b}`);
  root.style.setProperty('--fm-accent-subtle', `rgba(${rgb.r}, ${rgb.g}, ${rgb.b}, 0.16)`);
  root.style.setProperty('--fm-accent-border', `rgba(${rgb.r}, ${rgb.g}, ${rgb.b}, 0.40)`);
  root.style.setProperty('--fm-orb-1', `rgba(${rgb.r}, ${rgb.g}, ${rgb.b}, 0.20)`);
}

export function applyThemeToDocument(
  themeId: ThemeId | string,
  accentHexOverride?: string
): ThemeConfig {
  const safeId = softMapLegacyThemeId(themeId);
  let resolvedAccent = accentHexOverride;

  if (!resolvedAccent) {
    const storedAccent = getStoredAccent();
    if (storedAccent.mode === 'custom' && storedAccent.customHex) {
      resolvedAccent = storedAccent.customHex;
    } else if (storedAccent.mode === 'preset' && storedAccent.presetId) {
      const found =
        ACCENT_PRESETS.find((a) => a.id === storedAccent.presetId) ||
        CURATED_ACCENTS.find((a) => a.id === storedAccent.presetId);
      if (found) {
        resolvedAccent = found.hex;
      }
    }
  }

  const applied = softApplyThemeToDocument(safeId, resolvedAccent);
  return { ...applied, colors: applied.vars };
}

/* ==========================================================================
   Library, Playlists, and Player Customization (Existing Store Preserved)
   ========================================================================== */

export interface UserPlaylist {
  id: string;
  name: string;
  description?: string;
  createdAt: number;
  updatedAt: number;
  tracks: Track[];
}

// M3 Interface Contract Alias
export type Playlist = UserPlaylist;

export type GlassPreset = 'subtle' | 'balanced' | 'ultra-frost' | 'crystal';
export type ArtworkStyle = 'card' | 'vinyl' | 'glow';
export type LyricsProviderPreference = 'auto' | 'lrclib' | 'lyricsovh';
export type RadioTunerMode = 'all' | 'familiar' | 'discover' | 'deep_cuts' | 'chill' | 'upbeat';
export type ChartsRegionCode = 'ZZ' | 'IN' | 'US' | 'GB';
export type StartupTabMode = 'home' | 'search' | 'library';
export type LyricsFontScale = 'compact' | 'large' | 'xlarge';
export type LyricsAlignMode = 'left' | 'center';

export interface PlayerCustomization {
  crossfadeSeconds: number; // 0 - 12s
  playbackRate: number; // 0.75 | 1 | 1.25 | 1.5
  glassPreset: GlassPreset;
  glassBlurPx: number; // 8 - 40
  ambientOrbsEnabled: boolean;
  artworkStyle: ArtworkStyle;
  showVisualizer: boolean;
  lyricsProvider: LyricsProviderPreference;
  autoFetchLyrics: boolean;
  smartShuffleEnabled: boolean;
  dynamicColorEnabled: boolean;
  loudnessNormalization: boolean;
  chartsRegion: ChartsRegionCode;
  startupTab: StartupTabMode;
  showContinueListening: boolean;
  showPersonalMixes: boolean;
  showRegionalCharts: boolean;
  showMoodTiles: boolean;
  showSearchTopArtists: boolean;
  searchTopArtistsCount: number;
  lyricsFontScale: LyricsFontScale;
  lyricsAlign: LyricsAlignMode;
  lyricsOffsetMs: number;
  adFreeOnly: boolean;
  equalizer: EqualizerConfig;
}

export const DEFAULT_PLAYER_CUSTOMIZATION: PlayerCustomization = {
  crossfadeSeconds: 4,
  playbackRate: 1,
  glassPreset: 'balanced',
  glassBlurPx: 28,
  ambientOrbsEnabled: false,
  artworkStyle: 'card',
  showVisualizer: true,
  lyricsProvider: 'auto',
  autoFetchLyrics: true,
  smartShuffleEnabled: true,
  dynamicColorEnabled: true,
  loudnessNormalization: true,
  chartsRegion: 'ZZ',
  startupTab: 'home',
  showContinueListening: true,
  showPersonalMixes: true,
  showRegionalCharts: true,
  showMoodTiles: true,
  showSearchTopArtists: true,
  searchTopArtistsCount: 5,
  lyricsFontScale: 'large',
  lyricsAlign: 'left',
  lyricsOffsetMs: 0,
  adFreeOnly: true,
  equalizer: { ...DEFAULT_EQUALIZER_CONFIG },
};

export interface FmMusicBackup {
  version: number;
  app: string;
  exportedAt: string;
  likedTracks: Track[];
  playlists: UserPlaylist[];
  downloadedTracks: Track[];
  listeningHistory?: Track[];
  playCounts?: Record<string, number>;
  resumePositions?: Record<string, ResumeProgressEntry>;
  searchHistory?: string[];
  settings: {
    theme: BaseThemeId;
    accent?: AccentConfig;
    customization?: PlayerCustomization;
  };
}

export function loadPlayerCustomization(): PlayerCustomization {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.CUSTOMIZATION);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object') {
        return normalizeCustomization(parsed);
      }
    }
  } catch {}
  return { ...DEFAULT_PLAYER_CUSTOMIZATION };
}

export function savePlayerCustomization(custom: PlayerCustomization): void {
  const normalized = normalizeCustomization(custom);
  safeSetStorageItem(STORAGE_KEYS.CUSTOMIZATION, JSON.stringify(normalized));
  if (typeof window !== 'undefined' && typeof window.dispatchEvent === 'function') {
    try {
      window.dispatchEvent(new CustomEvent('fm:customization-updated', { detail: normalized }));
    } catch {}
  }
}

export function normalizeCustomization(raw: any): PlayerCustomization {
  const validPresets: GlassPreset[] = ['subtle', 'balanced', 'ultra-frost', 'crystal'];
  const validArt: ArtworkStyle[] = ['card', 'vinyl', 'glow'];
  const validLyrics: LyricsProviderPreference[] = ['auto', 'lrclib', 'lyricsovh'];
  const cf = Number(raw?.crossfadeSeconds);
  const rate = Number(raw?.playbackRate);
  const blur = Number(raw?.glassBlurPx);

  return {
    crossfadeSeconds:
      Number.isFinite(cf) && cf >= 0 && cf <= 12 ? Math.round(cf) : DEFAULT_PLAYER_CUSTOMIZATION.crossfadeSeconds,
    playbackRate:
      [0.75, 1, 1.25, 1.5].includes(rate) ? rate : DEFAULT_PLAYER_CUSTOMIZATION.playbackRate,
    glassPreset: validPresets.includes(raw?.glassPreset)
      ? raw.glassPreset
      : DEFAULT_PLAYER_CUSTOMIZATION.glassPreset,
    glassBlurPx:
      Number.isFinite(blur) && blur >= 8 && blur <= 40 ? Math.round(blur) : DEFAULT_PLAYER_CUSTOMIZATION.glassBlurPx,
    ambientOrbsEnabled:
      typeof raw?.ambientOrbsEnabled === 'boolean'
        ? raw.ambientOrbsEnabled
        : DEFAULT_PLAYER_CUSTOMIZATION.ambientOrbsEnabled,
    artworkStyle: validArt.includes(raw?.artworkStyle)
      ? raw.artworkStyle
      : DEFAULT_PLAYER_CUSTOMIZATION.artworkStyle,
    showVisualizer:
      typeof raw?.showVisualizer === 'boolean'
        ? raw.showVisualizer
        : DEFAULT_PLAYER_CUSTOMIZATION.showVisualizer,
    lyricsProvider: validLyrics.includes(raw?.lyricsProvider)
      ? raw.lyricsProvider
      : DEFAULT_PLAYER_CUSTOMIZATION.lyricsProvider,
    autoFetchLyrics:
      typeof raw?.autoFetchLyrics === 'boolean'
        ? raw.autoFetchLyrics
        : DEFAULT_PLAYER_CUSTOMIZATION.autoFetchLyrics,
    smartShuffleEnabled:
      typeof raw?.smartShuffleEnabled === 'boolean'
        ? raw.smartShuffleEnabled
        : DEFAULT_PLAYER_CUSTOMIZATION.smartShuffleEnabled,
    dynamicColorEnabled:
      typeof raw?.dynamicColorEnabled === 'boolean'
        ? raw.dynamicColorEnabled
        : DEFAULT_PLAYER_CUSTOMIZATION.dynamicColorEnabled,
    loudnessNormalization:
      typeof raw?.loudnessNormalization === 'boolean'
        ? raw.loudnessNormalization
        : DEFAULT_PLAYER_CUSTOMIZATION.loudnessNormalization,
    chartsRegion:
      (['ZZ', 'IN', 'US', 'GB'] as ChartsRegionCode[]).includes(raw?.chartsRegion)
        ? raw.chartsRegion
        : DEFAULT_PLAYER_CUSTOMIZATION.chartsRegion,
    startupTab:
      (['home', 'search', 'library'] as StartupTabMode[]).includes(raw?.startupTab)
        ? raw.startupTab
        : DEFAULT_PLAYER_CUSTOMIZATION.startupTab,
    showContinueListening:
      typeof raw?.showContinueListening === 'boolean'
        ? raw.showContinueListening
        : DEFAULT_PLAYER_CUSTOMIZATION.showContinueListening,
    showPersonalMixes:
      typeof raw?.showPersonalMixes === 'boolean'
        ? raw.showPersonalMixes
        : DEFAULT_PLAYER_CUSTOMIZATION.showPersonalMixes,
    showRegionalCharts:
      typeof raw?.showRegionalCharts === 'boolean'
        ? raw.showRegionalCharts
        : DEFAULT_PLAYER_CUSTOMIZATION.showRegionalCharts,
    showMoodTiles:
      typeof raw?.showMoodTiles === 'boolean'
        ? raw.showMoodTiles
        : DEFAULT_PLAYER_CUSTOMIZATION.showMoodTiles,
    showSearchTopArtists:
      typeof raw?.showSearchTopArtists === 'boolean'
        ? raw.showSearchTopArtists
        : DEFAULT_PLAYER_CUSTOMIZATION.showSearchTopArtists,
    searchTopArtistsCount:
      Number.isFinite(Number(raw?.searchTopArtistsCount))
        ? Math.max(1, Math.min(10, Math.round(Number(raw.searchTopArtistsCount))))
        : DEFAULT_PLAYER_CUSTOMIZATION.searchTopArtistsCount,
    lyricsFontScale:
      (['compact', 'large', 'xlarge'] as LyricsFontScale[]).includes(raw?.lyricsFontScale)
        ? raw.lyricsFontScale
        : DEFAULT_PLAYER_CUSTOMIZATION.lyricsFontScale,
    lyricsAlign:
      (['left', 'center'] as LyricsAlignMode[]).includes(raw?.lyricsAlign)
        ? raw.lyricsAlign
        : DEFAULT_PLAYER_CUSTOMIZATION.lyricsAlign,
    lyricsOffsetMs:
      Number.isFinite(Number(raw?.lyricsOffsetMs))
        ? Math.max(-2000, Math.min(2000, Math.round(Number(raw.lyricsOffsetMs) / 250) * 250))
        : DEFAULT_PLAYER_CUSTOMIZATION.lyricsOffsetMs,
    adFreeOnly:
      typeof raw?.adFreeOnly === 'boolean'
        ? raw.adFreeOnly
        : DEFAULT_PLAYER_CUSTOMIZATION.adFreeOnly,
    equalizer: normalizeEqualizerConfig(raw?.equalizer),
  };
}

export function normalizeEqualizerConfig(raw: any): EqualizerConfig {
  const seenProfileIds = new Set<string>();
  const customProfiles: EqualizerProfile[] = Array.isArray(raw?.customProfiles)
    ? raw.customProfiles
        .filter(
          (p: any) =>
            p &&
            typeof p.id === 'string' &&
            p.id.trim().length > 0 &&
            typeof p.name === 'string' &&
            p.bands &&
            typeof p.bands === 'object'
        )
        .filter((p: any) => {
          if (seenProfileIds.has(p.id)) return false;
          seenProfileIds.add(p.id);
          return true;
        })
        .map((p: any) => ({
          id: p.id,
          name: String(p.name).trim() || 'Custom Profile',
          bands: {
            bass: clampEqDb(Number(p.bands.bass)),
            mids: clampEqDb(Number(p.bands.mids)),
            treble: clampEqDb(Number(p.bands.treble)),
          },
        }))
    : [];

  return {
    enabled:
      typeof raw?.enabled === 'boolean' ? raw.enabled : DEFAULT_EQUALIZER_CONFIG.enabled,
    activeProfileId:
      typeof raw?.activeProfileId === 'string' && raw.activeProfileId.trim().length > 0
        ? raw.activeProfileId
        : DEFAULT_EQUALIZER_CONFIG.activeProfileId,
    bands: {
      bass: clampEqDb(Number(raw?.bands?.bass ?? DEFAULT_EQUALIZER_CONFIG.bands.bass)),
      mids: clampEqDb(Number(raw?.bands?.mids ?? DEFAULT_EQUALIZER_CONFIG.bands.mids)),
      treble: clampEqDb(Number(raw?.bands?.treble ?? DEFAULT_EQUALIZER_CONFIG.bands.treble)),
    },
    customProfiles,
  };
}

export function applyGlassCustomizationToDocument(custom: PlayerCustomization): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;

  const presetMap: Record<GlassPreset, { sat: string; orbOpacity: string; sheen: string }> = {
    subtle: { sat: '140%', orbOpacity: '0.6', sheen: '0.75' },
    balanced: { sat: '185%', orbOpacity: '1', sheen: '1' },
    'ultra-frost': { sat: '220%', orbOpacity: '1', sheen: '1.25' },
    crystal: { sat: '240%', orbOpacity: '0.9', sheen: '1.35' },
  };

  const preset = presetMap[custom.glassPreset] || presetMap.balanced;
  root.style.setProperty('--fm-glass-blur', `${custom.glassBlurPx}px`);
  root.style.setProperty('--fm-glass-sat', preset.sat);
  root.style.setProperty('--fm-orb-opacity', custom.ambientOrbsEnabled ? preset.orbOpacity : '0');
  root.style.setProperty('--fm-glass-sheen', preset.sheen);
}

export function loadLikedTracks(): Track[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.LIKED_TRACKS);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) {
        return dedupeTracksById(parsed.filter(isValidTrack).map(normalizeTrack));
      }
    }
  } catch {}
  return [];
}

export function saveLikedTracks(tracks: Track[]): void {
  const payload = JSON.stringify(tracks);
  if (!safeSetStorageItem(STORAGE_KEYS.LIKED_TRACKS, payload)) {
    safeSetStorageItem(
      STORAGE_KEYS.LIKED_TRACKS,
      JSON.stringify(tracks.map((t) => compactTrackForStorage(normalizeTrack(t))))
    );
  }
}

export function toggleLikedTrack(track: Track): boolean {
  const current = loadLikedTracks();
  const exists = current.some((t) => t.id === track.id);
  const updated = exists ? current.filter((t) => t.id !== track.id) : [track, ...current];
  saveLikedTracks(updated);
  return !exists;
}

export function isTrackLiked(trackId: string): boolean {
  const current = loadLikedTracks();
  return current.some((t) => t.id === trackId);
}

export function loadPlaylists(defaultPlaylists: UserPlaylist[] = []): UserPlaylist[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.PLAYLISTS);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) {
        const seenIds = new Set<string>();
        const cleaned: UserPlaylist[] = [];
        for (const pl of parsed) {
          if (!isValidPlaylist(pl)) continue;
          if (seenIds.has(pl.id)) continue;
          seenIds.add(pl.id);
          cleaned.push({
            id: pl.id,
            name: pl.name.trim() || 'Untitled Playlist',
            description: typeof pl.description === 'string' ? pl.description : undefined,
            createdAt: typeof pl.createdAt === 'number' && Number.isFinite(pl.createdAt) ? pl.createdAt : Date.now(),
            updatedAt: typeof pl.updatedAt === 'number' && Number.isFinite(pl.updatedAt) ? pl.updatedAt : Date.now(),
            tracks: dedupeTracksById(pl.tracks.filter(isValidTrack).map(normalizeTrack)),
          });
        }
        return cleaned;
      }
    }
  } catch {}
  return defaultPlaylists;
}

export function savePlaylists(playlists: UserPlaylist[]): void {
  const payload = JSON.stringify(playlists);
  if (!safeSetStorageItem(STORAGE_KEYS.PLAYLISTS, payload)) {
    const compacted = playlists.map((pl) => ({
      ...pl,
      tracks: pl.tracks.map((t) => compactTrackForStorage(normalizeTrack(t))),
    }));
    safeSetStorageItem(STORAGE_KEYS.PLAYLISTS, JSON.stringify(compacted));
  }
}

export function renamePlaylist(playlistId: string, newName: string): UserPlaylist[] {
  const current = loadPlaylists();
  const trimmed = newName.trim();
  const updated = current.map((pl) =>
    pl.id === playlistId
      ? { ...pl, name: trimmed || pl.name, updatedAt: Date.now() }
      : pl
  );
  savePlaylists(updated);
  return updated;
}

export function loadDownloadedTracks(fallbackCatalog: Track[]): Track[] {
  try {
    const rawTracks = localStorage.getItem(STORAGE_KEYS.DOWNLOADED_TRACKS);
    if (rawTracks) {
      const parsed = JSON.parse(rawTracks);
      if (Array.isArray(parsed)) {
        return dedupeTracksById(parsed.filter(isValidTrack).map(normalizeTrack));
      }
    }
  } catch {}
  try {
    const rawIds = localStorage.getItem(STORAGE_KEYS.DOWNLOADED_IDS);
    if (rawIds) {
      const parsedIds = JSON.parse(rawIds);
      if (Array.isArray(parsedIds)) {
        const idSet = new Set(parsedIds.filter((id): id is string => typeof id === 'string'));
        return fallbackCatalog.filter((t) => idSet.has(t.id));
      }
    }
  } catch {}
  return fallbackCatalog.filter((t) => ['hindi-1', 'chill-1', 'new-1'].includes(t.id));
}

export function formatStorageBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${Math.round(bytes)} B`;
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`;
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

export function saveDownloadedTracks(tracks: Track[]): void {
  const payload = JSON.stringify(tracks);
  const savedTracks =
    safeSetStorageItem(STORAGE_KEYS.DOWNLOADED_TRACKS, payload) ||
    safeSetStorageItem(
      STORAGE_KEYS.DOWNLOADED_TRACKS,
      JSON.stringify(tracks.map((t) => compactTrackForStorage(normalizeTrack(t))))
    );
  if (savedTracks) {
    safeSetStorageItem(STORAGE_KEYS.DOWNLOADED_IDS, JSON.stringify(tracks.map((t) => t.id)));
  }
}

function dedupeTracksById(tracks: Track[]): Track[] {
  const seen = new Set<string>();
  const out: Track[] = [];
  for (const t of tracks) {
    if (t?.id && !seen.has(t.id)) {
      seen.add(t.id);
      out.push(t);
    }
  }
  return out;
}

function isValidTrack(obj: any): obj is Track {
  return Boolean(
    obj &&
      typeof obj === 'object' &&
      typeof obj.id === 'string' &&
      obj.id.length > 0 &&
      typeof obj.title === 'string' &&
      (typeof obj.artist === 'string' || obj.artist === undefined || obj.artist === null) &&
      (typeof obj.youtubeId === 'string' || obj.youtubeId === undefined || obj.youtubeId === null)
  );
}

function isValidPlaylist(obj: any): obj is UserPlaylist {
  return Boolean(
    obj &&
      typeof obj === 'object' &&
      typeof obj.id === 'string' &&
      obj.id.length > 0 &&
      typeof obj.name === 'string' &&
      Array.isArray(obj.tracks)
  );
}

export function buildBackupPayload(params: {
  likedTracks: Track[];
  playlists: UserPlaylist[];
  downloadedTracks: Track[];
  theme: ThemeId;
  accent?: AccentConfig;
  customization?: PlayerCustomization;
  listeningHistory?: Track[];
  playCounts?: Record<string, number>;
  resumePositions?: Record<string, ResumeProgressEntry>;
  searchHistory?: string[];
}): FmMusicBackup {
  return {
    version: 3,
    app: 'FM Music',
    exportedAt: new Date().toISOString(),
    likedTracks: params.likedTracks,
    playlists: params.playlists,
    downloadedTracks: params.downloadedTracks,
    listeningHistory: params.listeningHistory ?? loadListeningHistory(),
    playCounts: params.playCounts ?? loadPlayCounts(),
    resumePositions: params.resumePositions ?? loadResumePositions(),
    searchHistory: params.searchHistory ?? loadSearchHistory(),
    settings: {
      theme: softMapLegacyThemeId(params.theme),
      accent: params.accent || getStoredAccent(),
      customization: params.customization,
    },
  };
}

export function downloadBackupFile(backup: FmMusicBackup): string {
  const json = JSON.stringify(backup, null, 2);
  const blob = new Blob([json], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const dateStamp = new Date().toISOString().slice(0, 10);
  const filename = `fm-music-backup-${dateStamp}.json`;

  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  document.body?.appendChild(anchor);
  anchor.click();
  if (anchor.parentNode) {
    anchor.parentNode.removeChild(anchor);
  }
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  return filename;
}

export function parseBackupJson(rawText: string): FmMusicBackup {
  let parsed: any;
  try {
    parsed = JSON.parse(rawText);
  } catch {
    throw new Error('Invalid JSON file. Please select a valid FM Music backup file.');
  }

  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new Error('Backup data is empty or malformed.');
  }

  const hasKnownArrays =
    Array.isArray(parsed.likedTracks) ||
    Array.isArray(parsed.playlists) ||
    Array.isArray(parsed.downloadedTracks) ||
    Boolean(parsed.settings && typeof parsed.settings === 'object');

  if (!hasKnownArrays) {
    throw new Error('Backup does not contain playlists, liked songs, or offline tracks.');
  }

  const likedTracks: Track[] = Array.isArray(parsed.likedTracks)
    ? dedupeTracksById(parsed.likedTracks.filter(isValidTrack).map(normalizeTrack))
    : [];

  const playlists: UserPlaylist[] = Array.isArray(parsed.playlists)
    ? parsed.playlists
        .filter(isValidPlaylist)
        .map((pl: any) => ({
          id: String(pl.id),
          name: String(pl.name).trim() || 'Imported Playlist',
          description: typeof pl.description === 'string' ? pl.description : undefined,
          createdAt: typeof pl.createdAt === 'number' && Number.isFinite(pl.createdAt) ? pl.createdAt : Date.now(),
          updatedAt: typeof pl.updatedAt === 'number' && Number.isFinite(pl.updatedAt) ? pl.updatedAt : Date.now(),
          tracks: Array.isArray(pl.tracks) ? dedupeTracksById(pl.tracks.filter(isValidTrack).map(normalizeTrack)) : [],
        }))
    : [];

  const downloadedTracks: Track[] = Array.isArray(parsed.downloadedTracks)
    ? dedupeTracksById(parsed.downloadedTracks.filter(isValidTrack).map(normalizeTrack))
    : [];

  const theme: BaseThemeId =
    normalizeLegacyThemeId(parsed?.settings?.theme) || 'SOFT_CHARCOAL';

  let accent: AccentConfig | undefined = undefined;
  if (parsed?.settings?.accent && typeof parsed.settings.accent === 'object') {
    const rawAcc = parsed.settings.accent;
    const mode: AccentMode = ['preset', 'custom', 'dynamic'].includes(rawAcc.mode)
      ? rawAcc.mode
      : 'preset';
    accent = {
      mode,
      presetId: typeof rawAcc.presetId === 'string' ? rawAcc.presetId : undefined,
      customHex: typeof rawAcc.customHex === 'string' && hexToRgb(rawAcc.customHex) ? rawAcc.customHex : undefined,
    };
  } else if (typeof parsed?.settings?.accentHex === 'string' && hexToRgb(parsed.settings.accentHex)) {
    const hexUpper = parsed.settings.accentHex.trim().toUpperCase();
    const matchedPreset = CURATED_ACCENTS.find((a) => a.hex.toUpperCase() === hexUpper);
    accent = matchedPreset
      ? { mode: 'preset', presetId: matchedPreset.id }
      : { mode: 'custom', customHex: hexUpper };
  }

  let customization: PlayerCustomization | undefined = undefined;
  if (parsed?.settings?.customization && typeof parsed.settings.customization === 'object') {
    customization = normalizeCustomization(parsed.settings.customization);
  } else if (
    parsed?.settings &&
    (typeof parsed.settings.crossfadeSeconds === 'number' ||
      typeof parsed.settings.playbackSpeed === 'number' ||
      typeof parsed.settings.dynamicColorEnabled === 'boolean')
  ) {
    customization = normalizeCustomization({
      ...DEFAULT_PLAYER_CUSTOMIZATION,
      ...(typeof parsed.settings.crossfadeSeconds === 'number'
        ? { crossfadeSeconds: parsed.settings.crossfadeSeconds }
        : {}),
      ...(typeof parsed.settings.playbackSpeed === 'number'
        ? { playbackRate: parsed.settings.playbackSpeed }
        : {}),
      ...(typeof parsed.settings.dynamicColorEnabled === 'boolean'
        ? { dynamicColorEnabled: parsed.settings.dynamicColorEnabled }
        : {}),
    });
  }

  const listeningHistory = Array.isArray(parsed.listeningHistory)
    ? dedupeTracksById(parsed.listeningHistory.filter(isValidTrack).map(normalizeTrack)).slice(0, 80)
    : undefined;

  let playCounts: Record<string, number> | undefined = undefined;
  if (parsed.playCounts && typeof parsed.playCounts === 'object' && !Array.isArray(parsed.playCounts)) {
    playCounts = sanitizePlayCounts(parsed.playCounts);
  }

  let resumePositions: Record<string, ResumeProgressEntry> | undefined = undefined;
  if (parsed.resumePositions && typeof parsed.resumePositions === 'object' && !Array.isArray(parsed.resumePositions)) {
    resumePositions = sanitizeResumePositionsMap(parsed.resumePositions);
  }

  const searchHistory = Array.isArray(parsed.searchHistory)
    ? parsed.searchHistory
        .filter((item: any): item is string => typeof item === 'string' && item.trim().length > 0)
        .slice(0, MAX_SEARCH_HISTORY)
    : undefined;

  return {
    version: Number(parsed.version) || 1,
    app: typeof parsed.app === 'string' ? parsed.app : 'FM Music',
    exportedAt: typeof parsed.exportedAt === 'string' ? parsed.exportedAt : new Date().toISOString(),
    likedTracks,
    playlists,
    downloadedTracks,
    listeningHistory,
    playCounts,
    resumePositions,
    searchHistory,
    settings: { theme, accent, customization },
  };
}

function formatDurationSeconds(sec: number): string {
  const safe = Math.max(1, Math.round(sec));
  const hrs = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const rem = safe % 60;
  if (hrs > 0) {
    return `${hrs}:${mins < 10 ? '0' : ''}${mins}:${rem < 10 ? '0' : ''}${rem}`;
  }
  return `${mins}:${rem < 10 ? '0' : ''}${rem}`;
}

function normalizeTrack(t: any): Track {
  const rawDuration =
    typeof t.duration === 'number' && Number.isFinite(t.duration) && t.duration > 0
      ? t.duration
      : typeof t.durationSeconds === 'number' && Number.isFinite(t.durationSeconds) && t.durationSeconds > 0
      ? t.durationSeconds
      : 210;
  const youtubeId = typeof t.youtubeId === 'string' ? t.youtubeId : '';
  const rawThumb =
    typeof t.thumbnail === 'string' && t.thumbnail
      ? t.thumbnail
      : typeof t.thumbnailUrl === 'string' && t.thumbnailUrl
      ? t.thumbnailUrl
      : youtubeId
      ? `https://i.ytimg.com/vi/${youtubeId}/hqdefault.jpg`
      : '';
  const fallbackAudio =
    typeof t.fallbackAudio === 'string' && t.fallbackAudio
      ? t.fallbackAudio
      : typeof t.streamUrl === 'string' && t.streamUrl
      ? t.streamUrl
      : undefined;

  return {
    id: String(t.id),
    youtubeId,
    title: String(t.title),
    artist: typeof t.artist === 'string' && t.artist.trim() ? t.artist : 'Unknown Artist',
    album: typeof t.album === 'string' && t.album.trim() ? t.album : 'FM Music',
    vibe: t.vibe || 'Top hits',
    duration: rawDuration,
    durationFormatted:
      typeof t.durationFormatted === 'string' && t.durationFormatted.trim()
        ? t.durationFormatted
        : formatDurationSeconds(rawDuration),
    thumbnail: rawThumb,
    ...(fallbackAudio ? { fallbackAudio } : {}),
    ...(Array.isArray(t.lyrics) ? { lyrics: t.lyrics } : {}),
    ...(t.isPodcast === true ? { isPodcast: true } : {}),
  };
}

export function mergeUniqueTracks(existing: Track[], incoming: Track[]): Track[] {
  const map = new Map<string, Track>();
  for (const t of existing) {
    map.set(t.id, t);
  }
  for (const t of incoming) {
    if (!map.has(t.id)) {
      map.set(t.id, t);
    }
  }
  return Array.from(map.values());
}

export function mergePlaylists(existing: UserPlaylist[], incoming: UserPlaylist[]): UserPlaylist[] {
  const map = new Map<string, UserPlaylist>();
  for (const pl of existing) {
    map.set(pl.id, pl);
  }
  for (const pl of incoming) {
    const prev = map.get(pl.id);
    if (prev) {
      map.set(pl.id, {
        ...prev,
        name: pl.name || prev.name,
        description: prev.description || pl.description,
        updatedAt: Date.now(),
        tracks: mergeUniqueTracks(prev.tracks, pl.tracks),
      });
    } else {
      map.set(pl.id, pl);
    }
  }
  return Array.from(map.values());
}

export const MAX_SEARCH_HISTORY = 5;

export function addSearchHistoryItem(
  existing: string[],
  query: string,
  limit = MAX_SEARCH_HISTORY
): string[] {
  const trimmed = query.trim();
  if (!trimmed) return existing.slice(0, limit);
  const lower = trimmed.toLowerCase();
  const filtered = existing.filter((item) => item.trim().toLowerCase() !== lower);
  return [trimmed, ...filtered].slice(0, limit);
}

export function removeSearchHistoryItem(existing: string[], query: string): string[] {
  const lower = query.trim().toLowerCase();
  return existing.filter((item) => item.trim().toLowerCase() !== lower);
}

export function loadSearchHistory(): string[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.SEARCH_HISTORY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) {
        return parsed
          .filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
          .slice(0, MAX_SEARCH_HISTORY);
      }
    }
  } catch {}
  return [];
}

export function saveSearchHistory(items: string[]): void {
  const sliced = items.slice(0, MAX_SEARCH_HISTORY);
  safeSetStorageItem(STORAGE_KEYS.SEARCH_HISTORY, JSON.stringify(sliced));
  if (typeof window !== 'undefined' && typeof window.dispatchEvent === 'function') {
    try {
      window.dispatchEvent(new CustomEvent('fm:search-history-updated', { detail: sliced }));
    } catch {}
  }
}

export function loadListeningHistory(): Track[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.LISTENING_HISTORY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) {
        return dedupeTracksById(parsed.filter(isValidTrack).map(normalizeTrack));
      }
    }
  } catch {}
  return [];
}

function sanitizePlayCounts(raw: Record<string, any>): Record<string, number> {
  const clean: Record<string, number> = {};
  for (const [k, v] of Object.entries(raw)) {
    const n = Number(v);
    if (typeof k === 'string' && k.length > 0 && Number.isFinite(n) && n >= 0) {
      clean[k] = Math.floor(n);
    }
  }
  return clean;
}

export function loadPlayCounts(): Record<string, number> {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.PLAY_COUNTS);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return sanitizePlayCounts(parsed);
      }
    }
  } catch {}
  return {};
}

export function clearListeningHistory(): void {
  safeSetStorageItem(STORAGE_KEYS.LISTENING_HISTORY, JSON.stringify([]));
}

export function restoreBackupProgressAndHistory(
  backup: FmMusicBackup,
  mode: 'merge' | 'replace'
): {
  listeningHistory: Track[];
  playCounts: Record<string, number>;
  resumePositions: Record<string, ResumeProgressEntry>;
  searchHistory: string[];
} {
  let nextHistory = loadListeningHistory();
  if (mode === 'replace') {
    nextHistory = Array.isArray(backup.listeningHistory)
      ? dedupeTracksById(backup.listeningHistory).slice(0, 80)
      : [];
    safeSetStorageItem(STORAGE_KEYS.LISTENING_HISTORY, JSON.stringify(nextHistory.map(compactTrackForStorage)));
  } else if (Array.isArray(backup.listeningHistory) && backup.listeningHistory.length > 0) {
    nextHistory = mergeUniqueTracks(nextHistory, backup.listeningHistory).slice(0, 80);
    safeSetStorageItem(STORAGE_KEYS.LISTENING_HISTORY, JSON.stringify(nextHistory.map(compactTrackForStorage)));
  }

  let nextPlayCounts = loadPlayCounts();
  if (mode === 'replace') {
    nextPlayCounts = backup.playCounts ? sanitizePlayCounts(backup.playCounts) : {};
    safeSetStorageItem(STORAGE_KEYS.PLAY_COUNTS, JSON.stringify(nextPlayCounts));
  } else if (backup.playCounts) {
    const incomingCounts = sanitizePlayCounts(backup.playCounts);
    for (const [id, count] of Object.entries(incomingCounts)) {
      nextPlayCounts[id] = Math.max(nextPlayCounts[id] || 0, count);
    }
    safeSetStorageItem(STORAGE_KEYS.PLAY_COUNTS, JSON.stringify(nextPlayCounts));
  }

  let nextResumeMap = loadResumePositions();
  if (mode === 'replace') {
    nextResumeMap = backup.resumePositions ? sanitizeResumePositionsMap(backup.resumePositions) : {};
    safeSetStorageItem(RESUME_POSITIONS_KEY, JSON.stringify(nextResumeMap));
  } else if (backup.resumePositions) {
    const incomingResume = sanitizeResumePositionsMap(backup.resumePositions);
    for (const [id, entry] of Object.entries(incomingResume)) {
      const prev = nextResumeMap[id];
      if (!prev || entry.updatedAt > prev.updatedAt) {
        nextResumeMap[id] = entry;
      }
    }
    const trimmed = Object.fromEntries(
      Object.entries(nextResumeMap)
        .sort(([, a], [, b]) => b.updatedAt - a.updatedAt)
        .slice(0, 20)
    );
    nextResumeMap = trimmed;
    safeSetStorageItem(RESUME_POSITIONS_KEY, JSON.stringify(trimmed));
  }

  let nextSearchHistory = loadSearchHistory();
  if (mode === 'replace') {
    nextSearchHistory = Array.isArray(backup.searchHistory)
      ? backup.searchHistory.slice(0, MAX_SEARCH_HISTORY)
      : [];
    saveSearchHistory(nextSearchHistory);
  } else if (Array.isArray(backup.searchHistory) && backup.searchHistory.length > 0) {
    for (const item of [...backup.searchHistory].reverse()) {
      nextSearchHistory = addSearchHistoryItem(nextSearchHistory, item);
    }
    saveSearchHistory(nextSearchHistory);
  }

  return {
    listeningHistory: nextHistory,
    playCounts: nextPlayCounts,
    resumePositions: nextResumeMap,
    searchHistory: nextSearchHistory,
  };
}

export function recordTrackPlayInStore(track: Track): {
  history: Track[];
  playCounts: Record<string, number>;
} {
  const compact = compactTrackForStorage(normalizeTrack(track));
  const prevHistory = loadListeningHistory().map(compactTrackForStorage);
  const nextHistory = [compact, ...prevHistory.filter((t) => t.id !== compact.id)].slice(0, 80);
  const counts = loadPlayCounts();
  counts[compact.id] = (counts[compact.id] || 0) + 1;
  safeSetStorageItem(STORAGE_KEYS.LISTENING_HISTORY, JSON.stringify(nextHistory));
  safeSetStorageItem(STORAGE_KEYS.PLAY_COUNTS, JSON.stringify(counts));
  return { history: nextHistory, playCounts: counts };
}

const RESUME_POSITIONS_KEY = 'fm_resume_positions_v1';

export interface ResumeProgressEntry {
  track: Track;
  positionSec: number;
  durationSec: number;
  updatedAt: number;
}

function sanitizeResumePositionsMap(raw: Record<string, any>): Record<string, ResumeProgressEntry> {
  const clean: Record<string, ResumeProgressEntry> = {};
  for (const [k, v] of Object.entries<any>(raw)) {
    if (!v || typeof v !== 'object' || !isValidTrack(v.track)) continue;
    const posSec =
      typeof v.positionSec === 'number' && Number.isFinite(v.positionSec)
        ? v.positionSec
        : typeof v.positionMs === 'number' && Number.isFinite(v.positionMs)
        ? v.positionMs / 1000
        : 0;
    const normTrack = compactTrackForStorage(normalizeTrack(v.track));
    const durSec =
      typeof v.durationSec === 'number' && Number.isFinite(v.durationSec) && v.durationSec > 0
        ? v.durationSec
        : typeof v.durationMs === 'number' && Number.isFinite(v.durationMs) && v.durationMs > 0
        ? Math.round(v.durationMs / 1000)
        : normTrack.duration;
    const updAt =
      typeof v.updatedAt === 'number' && Number.isFinite(v.updatedAt) ? v.updatedAt : Date.now();
    if (posSec > 10) {
      clean[k] = {
        track: normTrack,
        positionSec: Math.floor(posSec),
        durationSec: Math.round(durSec),
        updatedAt: updAt,
      };
    }
  }
  return clean;
}

export function loadResumePositions(): Record<string, ResumeProgressEntry> {
  try {
    const raw = localStorage.getItem(RESUME_POSITIONS_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return sanitizeResumePositionsMap(parsed);
      }
    }
  } catch {}
  return {};
}

export function listContinueListening(): ResumeProgressEntry[] {
  return Object.values(loadResumePositions()).sort((a, b) => b.updatedAt - a.updatedAt);
}

export function saveResumePosition(track: Track, positionSec: number, durationSec: number): boolean {
  if (!Number.isFinite(positionSec) || positionSec < 0) return false;
  const safeDur = Number.isFinite(durationSec) && durationSec > 0 ? durationSec : 0;
  const effectiveDur = Math.max(safeDur, track.duration || 0);
  if (!(effectiveDur >= 600 || track.isPodcast)) return false;

  const map = loadResumePositions();
  if (effectiveDur > 0 && positionSec >= effectiveDur - 15) {
    if (map[track.id]) {
      delete map[track.id];
      safeSetStorageItem(RESUME_POSITIONS_KEY, JSON.stringify(map));
      return true;
    }
    return false;
  }

  if (positionSec < 12) return false;
  map[track.id] = {
    track: compactTrackForStorage(normalizeTrack(track)),
    positionSec: Math.floor(positionSec),
    durationSec: Math.round(effectiveDur),
    updatedAt: Date.now(),
  };

  // Keep max 20 most recent unfinished long tracks
  const entries = Object.entries(map)
    .sort(([, a], [, b]) => b.updatedAt - a.updatedAt)
    .slice(0, 20);
  const trimmed = Object.fromEntries(entries);
  safeSetStorageItem(RESUME_POSITIONS_KEY, JSON.stringify(trimmed));
  return true;
}

export function clearResumePosition(trackId: string): void {
  const map = loadResumePositions();
  if (map[trackId]) {
    delete map[trackId];
    safeSetStorageItem(RESUME_POSITIONS_KEY, JSON.stringify(map));
  }
}

export interface SoundCapsuleSummary {
  totalPlays: number;
  totalListeningSeconds: number;
  uniqueTracks: number;
  topSongs: Array<{ track: Track; plays: number }>;
  topArtists: Array<{ artist: string; plays: number; thumbnail: string }>;
  topVibes: Array<{ vibe: string; plays: number }>;
}

export function computeSoundCapsule(
  history: Track[],
  playCounts: Record<string, number>,
  likedTracks: Track[]
): SoundCapsuleSummary {
  const trackMap = new Map<string, Track>();
  for (const t of [...history, ...likedTracks]) {
    if (!trackMap.has(t.id)) trackMap.set(t.id, t);
  }

  const artistCounts = new Map<string, { plays: number; thumbnail: string }>();
  const vibeCounts = new Map<string, number>();
  let totalPlays = 0;
  let totalListeningSeconds = 0;

  const scoredTracks: Array<{ track: Track; plays: number }> = [];
  for (const [id, track] of trackMap.entries()) {
    const plays = playCounts[id] ?? (history.some((h) => h.id === id) ? 1 : 0);
    if (plays <= 0) continue;
    totalPlays += plays;
    totalListeningSeconds += (track.duration || 210) * plays;
    scoredTracks.push({ track, plays });

    const artistKey = (track.artist || 'Unknown Artist').trim();
    const prevArtist = artistCounts.get(artistKey);
    artistCounts.set(artistKey, {
      plays: (prevArtist?.plays || 0) + plays,
      thumbnail: prevArtist?.thumbnail || track.thumbnail,
    });

    const vibeKey = track.isPodcast ? 'Podcasts' : track.vibe || 'Top hits';
    vibeCounts.set(vibeKey, (vibeCounts.get(vibeKey) || 0) + plays);
  }

  scoredTracks.sort((a, b) => b.plays - a.plays);
  const topArtists = Array.from(artistCounts.entries())
    .map(([artist, meta]) => ({ artist, plays: meta.plays, thumbnail: meta.thumbnail }))
    .sort((a, b) => b.plays - a.plays)
    .slice(0, 5);
  const topVibes = Array.from(vibeCounts.entries())
    .map(([vibe, plays]) => ({ vibe, plays }))
    .sort((a, b) => b.plays - a.plays)
    .slice(0, 4);

  return {
    totalPlays,
    totalListeningSeconds,
    uniqueTracks: scoredTracks.length,
    topSongs: scoredTracks.slice(0, 5),
    topArtists,
    topVibes,
  };
}

export function buildPersonalMixes(
  history: Track[],
  playCounts: Record<string, number>,
  likedTracks: Track[]
): { onRepeat: Track[]; forgottenFavorites: Track[] } {
  const byId = new Map<string, Track>();
  for (const t of [...history, ...likedTracks]) {
    if (!byId.has(t.id)) byId.set(t.id, t);
  }

  const onRepeat = Array.from(byId.values())
    .filter((t) => (playCounts[t.id] || 0) >= 2)
    .sort((a, b) => (playCounts[b.id] || 0) - (playCounts[a.id] || 0))
    .slice(0, 14);

  const recentTopIds = new Set(history.slice(0, 8).map((t) => t.id));
  const forgottenFromLikes = likedTracks.filter((t) => !recentTopIds.has(t.id));
  const forgottenFromOlderHistory = history.slice(12).filter((t) => !onRepeat.some((r) => r.id === t.id));
  const seen = new Set<string>();
  const forgottenFavorites = [...forgottenFromLikes, ...forgottenFromOlderHistory]
    .filter((t) => {
      if (seen.has(t.id)) return false;
      seen.add(t.id);
      return true;
    })
    .slice(0, 14);

  return { onRepeat, forgottenFavorites };
}

/* ==========================================================================
   Taste Controls: Not Interested / Blocked, Followed Artists, Auto-Sync & SponsorBlock
   ========================================================================== */

const BLOCKED_TRACKS_KEY = 'fm_blocked_tracks_v1';
const BLOCKED_ARTISTS_KEY = 'fm_blocked_artists_v1';
const FOLLOWED_ARTISTS_KEY = 'fm_followed_artists_v1';
const AUTOSYNC_PLAYLISTS_KEY = 'fm_autosync_playlists_v1';
const AUTOSYNC_WIFI_ONLY_KEY = 'fm_autosync_wifi_only_v1';
const SPONSORBLOCK_KEY = 'fm_sponsorblock_enabled_v1';

function readStringArrayKey(key: string): string[] {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter((v): v is string => typeof v === 'string' && v.trim().length > 0) : [];
  } catch {
    return [];
  }
}

function writeStringArrayKey(key: string, values: string[]): void {
  try {
    safeSetStorageItem(key, JSON.stringify(Array.from(new Set(values)).slice(0, 500)));
  } catch {}
}

function emitTasteChanged(): void {
  if (typeof window !== 'undefined' && typeof window.dispatchEvent === 'function') {
    try {
      window.dispatchEvent(new Event('fm:taste-changed'));
    } catch {}
  }
}

export function getBlockedTrackIds(): string[] {
  return readStringArrayKey(BLOCKED_TRACKS_KEY);
}

export function blockTrackId(trackId: string): string[] {
  const next = Array.from(new Set([...getBlockedTrackIds(), trackId.trim()].filter(Boolean)));
  writeStringArrayKey(BLOCKED_TRACKS_KEY, next);
  emitTasteChanged();
  return next;
}

export function unblockTrackId(trackId: string): string[] {
  const clean = trackId.trim();
  const next = getBlockedTrackIds().filter((id) => id !== clean);
  writeStringArrayKey(BLOCKED_TRACKS_KEY, next);
  emitTasteChanged();
  return next;
}

export function getBlockedArtists(): string[] {
  return readStringArrayKey(BLOCKED_ARTISTS_KEY);
}

export function blockArtist(artist: string): string[] {
  const norm = artist.trim().toLowerCase();
  if (!norm) return getBlockedArtists();
  const next = Array.from(new Set([...getBlockedArtists(), norm]));
  writeStringArrayKey(BLOCKED_ARTISTS_KEY, next);
  emitTasteChanged();
  return next;
}

export function unblockArtist(artist: string): string[] {
  const norm = artist.trim().toLowerCase();
  const next = getBlockedArtists().filter((a) => a !== norm);
  writeStringArrayKey(BLOCKED_ARTISTS_KEY, next);
  emitTasteChanged();
  return next;
}

export function clearAllBlockedTaste(): void {
  writeStringArrayKey(BLOCKED_TRACKS_KEY, []);
  writeStringArrayKey(BLOCKED_ARTISTS_KEY, []);
  emitTasteChanged();
}

export function isTrackBlocked(track: Pick<Track, 'id' | 'youtubeId' | 'artist'>): boolean {
  const blockedIds = new Set(getBlockedTrackIds());
  if (blockedIds.has(track.id) || (track.youtubeId && blockedIds.has(track.youtubeId))) {
    return true;
  }
  const blockedArtists = getBlockedArtists();
  if (blockedArtists.length === 0) return false;
  const artistLower = String(track.artist || '').toLowerCase();
  return blockedArtists.some((a) => a && artistLower.includes(a));
}

export function getFollowedArtists(): string[] {
  return readStringArrayKey(FOLLOWED_ARTISTS_KEY);
}

export function isArtistFollowed(artist: string): boolean {
  const target = artist.trim().toLowerCase();
  if (!target) return false;
  return getFollowedArtists().some((a) => a.toLowerCase() === target);
}

export function toggleFollowArtist(artist: string): string[] {
  const clean = artist.trim();
  if (!clean) return getFollowedArtists();
  const existing = getFollowedArtists();
  const exists = existing.some((a) => a.toLowerCase() === clean.toLowerCase());
  const next = exists
    ? existing.filter((a) => a.toLowerCase() !== clean.toLowerCase())
    : [clean, ...existing];
  writeStringArrayKey(FOLLOWED_ARTISTS_KEY, next);
  emitTasteChanged();
  return next;
}

export function getAutoSyncPlaylistIds(): string[] {
  return readStringArrayKey(AUTOSYNC_PLAYLISTS_KEY);
}

export function isPlaylistAutoSync(playlistId: string): boolean {
  return getAutoSyncPlaylistIds().includes(playlistId);
}

export function toggleAutoSyncPlaylist(playlistId: string): string[] {
  const clean = playlistId.trim();
  if (!clean) return getAutoSyncPlaylistIds();
  const existing = getAutoSyncPlaylistIds();
  const next = existing.includes(clean)
    ? existing.filter((id) => id !== clean)
    : [...existing, clean];
  writeStringArrayKey(AUTOSYNC_PLAYLISTS_KEY, next);
  return next;
}

export function getAutoSyncWifiOnly(): boolean {
  try {
    const raw = localStorage.getItem(AUTOSYNC_WIFI_ONLY_KEY);
    return raw !== '0';
  } catch {
    return true;
  }
}

export function setAutoSyncWifiOnly(wifiOnly: boolean): void {
  try {
    safeSetStorageItem(AUTOSYNC_WIFI_ONLY_KEY, wifiOnly ? '1' : '0');
  } catch {}
}

export function getSponsorBlockEnabled(): boolean {
  try {
    const raw = localStorage.getItem(SPONSORBLOCK_KEY);
    return raw !== '0';
  } catch {
    return true;
  }
}

export function setSponsorBlockEnabled(enabled: boolean): void {
  try {
    safeSetStorageItem(SPONSORBLOCK_KEY, enabled ? '1' : '0');
  } catch {}
}

export interface DailyMixSpec {
  id: string;
  title: string;
  subtitle: string;
  tracks: Track[];
}

/**
 * Generates up to 3 local taste-based Daily Mixes from listening history,
 * play counts, likes, and followed artists — filtering out blocked songs/artists.
 */
export function buildTasteDailyMixes(
  history: Track[],
  playCounts: Record<string, number>,
  likedTracks: Track[],
  followedArtists: string[] = []
): DailyMixSpec[] {
  const poolMap = new Map<string, Track>();
  for (const t of [...likedTracks, ...history]) {
    if (!t?.id || isTrackBlocked(t)) continue;
    if (!poolMap.has(t.id)) poolMap.set(t.id, t);
  }
  const pool = Array.from(poolMap.values());
  if (pool.length < 3) return [];

  const artistScores = new Map<string, number>();
  for (const t of pool) {
    const primary = String(t.artist || '').split(/,|&|\bfeat\.?\b|\bft\.?\b/i)[0].trim();
    if (!primary) continue;
    const score = (playCounts[t.id] || 1) + (likedTracks.some((l) => l.id === t.id) ? 3 : 0);
    artistScores.set(primary, (artistScores.get(primary) || 0) + score);
  }
  for (const f of followedArtists) {
    const key = f.trim();
    if (key) artistScores.set(key, (artistScores.get(key) || 0) + 5);
  }

  const rankedArtists = Array.from(artistScores.entries())
    .sort((a, b) => b[1] - a[1])
    .map(([name]) => name);

  const mixes: DailyMixSpec[] = [];
  if (rankedArtists.length > 0) {
    const topGroup = rankedArtists.slice(0, 3);
    const mix1Tracks = pool
      .filter((t) => topGroup.some((a) => t.artist.toLowerCase().includes(a.toLowerCase())))
      .slice(0, 18);
    if (mix1Tracks.length >= 2) {
      mixes.push({
        id: 'daily-mix-1',
        title: 'Daily Mix 1',
        subtitle: topGroup.join(', '),
        tracks: mix1Tracks,
      });
    }
  }

  const repeatTracks = [...pool]
    .sort((a, b) => (playCounts[b.id] || 0) - (playCounts[a.id] || 0))
    .slice(0, 18);
  if (repeatTracks.length >= 3) {
    mixes.push({
      id: 'daily-mix-2',
      title: 'Heavy Rotation',
      subtitle: 'Your most-played tracks',
      tracks: repeatTracks,
    });
  }

  const secondaryGroup = rankedArtists.slice(3, 7);
  if (secondaryGroup.length > 0) {
    const mix3Tracks = pool
      .filter((t) => secondaryGroup.some((a) => t.artist.toLowerCase().includes(a.toLowerCase())))
      .slice(0, 18);
    if (mix3Tracks.length >= 2) {
      mixes.push({
        id: 'daily-mix-3',
        title: 'Fresh Rotation',
        subtitle: secondaryGroup.slice(0, 3).join(', '),
        tracks: mix3Tracks,
      });
    }
  }

  return mixes.slice(0, 3);
}

const GENERIC_TOP_ARTIST_LABELS = new Set([
  'unknown',
  'unknown artist',
  'various artists',
  'fm music',
  'youtube music',
  'topic',
  't-series',
  'sony music india',
  'zee music company',
  'saregama music',
  'yrf',
  'tips official',
]);

/**
 * Returns the user's most-listened primary artists ranked by play count + likes,
 * excluding blocked artists and generic labels. Never falls back to hardcoded singers.
 */
export function getTopListenedArtists(
  history: Track[],
  playCounts: Record<string, number>,
  likedTracks: Track[],
  limit = 5,
  blockedArtists: string[] = getBlockedArtists()
): string[] {
  const safeLimit = Math.max(1, Math.min(10, Math.round(Number(limit) || 5)));
  const blockedNorm = blockedArtists.map((a) => a.trim().toLowerCase()).filter(Boolean);
  const likedIds = new Set(likedTracks.map((t) => t.id));
  const scores = new Map<string, { label: string; score: number }>();
  const seenTrackIds = new Set<string>();

  for (const track of [...history, ...likedTracks]) {
    if (!track?.id || seenTrackIds.has(track.id)) continue;
    seenTrackIds.add(track.id);
    const rawArtist = String(track.artist || '').trim();
    if (!rawArtist) continue;
    const primary = rawArtist
      .split(/\s*(?:,|&|\||\/|\bfeat\.?\b|\bft\.?\b|\bx\b)\s*/i)[0]
      .replace(/\s*-\s*topic$/i, '')
      .trim();
    const key = primary.toLowerCase();
    if (!key || key.length < 2 || GENERIC_TOP_ARTIST_LABELS.has(key)) continue;
    if (blockedNorm.some((b) => key === b || rawArtist.toLowerCase().includes(b))) continue;

    const plays = Math.max(1, Number(playCounts[track.id]) || 1);
    const bonus = likedIds.has(track.id) ? 2 : 0;
    const prev = scores.get(key);
    scores.set(key, {
      label: prev?.label || primary,
      score: (prev?.score || 0) + plays + bonus,
    });
  }

  return Array.from(scores.values())
    .sort((a, b) => b.score - a.score)
    .slice(0, safeLimit)
    .map((entry) => entry.label);
}

/* ==========================================================================
   Disliked Tracks & Custom LRC Lyrics Storage (Android Parity)
   ========================================================================== */

const DISLIKED_TRACKS_KEY = 'fm_disliked_track_ids_v1';
const CUSTOM_LYRICS_KEY = 'fm_custom_lyrics_v1';

export function loadDislikedTrackIds(): string[] {
  if (typeof localStorage === 'undefined') return [];
  return readStringArrayKey(DISLIKED_TRACKS_KEY);
}

export function isTrackDisliked(trackId: string): boolean {
  const clean = trackId.trim();
  if (!clean) return false;
  return loadDislikedTrackIds().includes(clean);
}

export function toggleDislikeTrack(trackId: string): boolean {
  const clean = trackId.trim();
  if (!clean) return false;
  const current = loadDislikedTrackIds();
  const exists = current.includes(clean);
  const next = exists ? current.filter((id) => id !== clean) : [clean, ...current];
  if (typeof localStorage !== 'undefined') {
    writeStringArrayKey(DISLIKED_TRACKS_KEY, next);
    emitTasteChanged();
  }
  return !exists;
}

function readCustomLyricsMap(): Record<string, string> {
  if (typeof localStorage === 'undefined') return {};
  try {
    const raw = localStorage.getItem(CUSTOM_LYRICS_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {};
    const out: Record<string, string> = {};
    for (const [k, v] of Object.entries(parsed)) {
      if (typeof v === 'string' && v.trim().length > 0) {
        out[k] = v;
      }
    }
    return out;
  } catch {
    return {};
  }
}

function writeCustomLyricsMap(map: Record<string, string>): void {
  if (typeof localStorage === 'undefined') return;
  safeSetStorageItem(CUSTOM_LYRICS_KEY, JSON.stringify(map));
}

export function getCustomLyrics(trackId: string): string | null {
  const clean = trackId.trim();
  if (!clean) return null;
  const map = readCustomLyricsMap();
  return typeof map[clean] === 'string' ? map[clean] : null;
}

export function saveCustomLyrics(trackId: string, lrc: string): void {
  const clean = trackId.trim();
  if (!clean) return;
  const map = readCustomLyricsMap();
  const normalized = String(lrc ?? '').replace(/\r\n/g, '\n').trim();
  if (!normalized) {
    delete map[clean];
  } else {
    map[clean] = normalized;
  }
  writeCustomLyricsMap(map);
}

export function clearCustomLyrics(trackId: string): void {
  const clean = trackId.trim();
  if (!clean) return;
  const map = readCustomLyricsMap();
  if (clean in map) {
    delete map[clean];
    writeCustomLyricsMap(map);
  }
}
