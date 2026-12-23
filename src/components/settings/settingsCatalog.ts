import { CURRENT_APP_VERSION } from '../../services/appUpdateService';
import { PlayerCustomization, THEMES, ThemeId } from '../../services/libraryStore';
import { BUILTIN_EQ_PROFILES } from '../../services/webAudioEqualizer';
import { SettingsCategoryGroup, SettingsPageConfig, SettingsPageId, SettingsSearchEntry } from './types';

export const SETTINGS_GROUP_LABELS: Record<SettingsCategoryGroup, string> = {
  personalize: 'Personalize',
  audio: 'Audio & Playback',
  system: 'Data & System',
};

export const SETTINGS_PAGES: SettingsPageConfig[] = [
  {
    id: 'appearance',
    label: 'Appearance & Visuals',
    shortLabel: 'Appearance',
    description: 'Color themes, accent palette, dynamic art colors, glass surfaces, and Home layout',
    group: 'personalize',
  },
  {
    id: 'playback',
    label: 'Playback & Audio',
    shortLabel: 'Playback',
    description: 'Ad-free audio streams, volume normalization, crossfade, speed, radio tuner, and lyrics',
    group: 'audio',
  },
  {
    id: 'equalizer',
    label: 'Equalizer & Soundstage',
    shortLabel: 'Equalizer',
    description: '3-band graphic EQ curve, sound profiles, custom presets, and acoustic guide',
    group: 'audio',
  },
  {
    id: 'timers',
    label: 'Timer & Shortcuts',
    shortLabel: 'Timer & Keys',
    description: 'Sleep timer countdown, end-of-track stop, and keyboard shortcuts reference',
    group: 'personalize',
  },
  {
    id: 'library',
    label: 'Library, Offline & Backups',
    shortLabel: 'Library & Backups',
    description: 'Offline storage insights, safe cache cleanup, and JSON backup export or restore',
    group: 'system',
  },
  {
    id: 'updates',
    label: 'Updates & App Info',
    shortLabel: 'Updates & Info',
    description: 'Check releases, download Android APK, and view platform build details',
    group: 'system',
  },
  {
    id: 'tools',
    label: 'Tools & Diagnostics',
    shortLabel: 'Tools & Health',
    description: 'Session diagnostics, local music folders, Wi-Fi handoff, and listening stats',
    group: 'system',
  },
];

export const SETTINGS_SEARCH_INDEX: SettingsSearchEntry[] = [
  {
    id: 'search-themes',
    pageId: 'appearance',
    sectionId: 'appearance-themes',
    title: 'Color themes',
    subtitle: 'Dark, OLED, Liquid Glass, and Daylight themes',
    keywords: ['theme', 'dark', 'light', 'oled', 'liquid glass', 'daylight', 'appearance'],
  },
  {
    id: 'search-accent',
    pageId: 'appearance',
    sectionId: 'appearance-accent',
    title: 'Accent color & dynamic matching',
    subtitle: 'Curated swatches, custom hex color, and cover-art color extraction',
    keywords: ['accent', 'color', 'hex', 'dynamic', 'artwork', 'material you', 'palette'],
  },
  {
    id: 'search-glass',
    pageId: 'appearance',
    sectionId: 'appearance-glass',
    title: 'Glass surface & blur depth',
    subtitle: 'Frosted presets, blur radius slider, and ambient backdrop',
    keywords: ['glass', 'blur', 'frost', 'crystal', 'ambient', 'backdrop', 'transparency'],
  },
  {
    id: 'search-artwork',
    pageId: 'appearance',
    sectionId: 'appearance-visuals',
    title: 'Now playing artwork & visualizer',
    subtitle: 'Card, Vinyl, or Ambient artwork style and cover visualizer bars',
    keywords: ['artwork', 'vinyl', 'card', 'visualizer', 'cover', 'now playing'],
  },
  {
    id: 'search-home',
    pageId: 'appearance',
    sectionId: 'appearance-home',
    title: 'Home layout, charts region & startup tab',
    subtitle: 'Default launch tab, regional charts, and visible Home sections',
    keywords: ['home', 'startup', 'tab', 'region', 'charts', 'india', 'global', 'mood', 'mixes'],
  },
  {
    id: 'search-adfree',
    pageId: 'playback',
    sectionId: 'playback-protection',
    title: 'Direct audio streams only',
    subtitle: 'Ad-free audio stream protection and video embed blocking',
    keywords: ['ad', 'ad-free', 'direct', 'embed', 'youtube', 'protection', 'stream'],
  },
  {
    id: 'search-normalization',
    pageId: 'playback',
    sectionId: 'playback-loudness',
    title: 'Volume normalization',
    subtitle: 'Keep perceived loudness balanced across tracks',
    keywords: ['volume', 'loudness', 'normalization', 'gain', 'limiter', 'balance'],
  },
  {
    id: 'search-crossfade',
    pageId: 'playback',
    sectionId: 'playback-crossfade',
    title: 'Crossfade',
    subtitle: 'Smooth transition duration between consecutive songs (0–12s)',
    keywords: ['crossfade', 'fade', 'blend', 'transition', 'gapless'],
  },
  {
    id: 'search-speed',
    pageId: 'playback',
    sectionId: 'playback-speed',
    title: 'Playback speed',
    subtitle: 'Adjust playback tempo (0.75× to 1.5×)',
    keywords: ['speed', 'rate', 'tempo', 'fast', 'slow', 'podcast'],
  },
  {
    id: 'search-smart-shuffle',
    pageId: 'playback',
    sectionId: 'playback-shuffle',
    title: 'Smart shuffle & skip history',
    subtitle: 'Favor liked songs and reduce recently skipped tracks',
    keywords: ['shuffle', 'smart', 'skip', 'reset', 'weight', 'queue'],
  },
  {
    id: 'search-radio-tuner',
    pageId: 'playback',
    sectionId: 'playback-radio',
    title: 'Radio tuner presets',
    subtitle: 'Switch between All, Familiar, Discover, Deep Cuts, Chill, and Upbeat',
    keywords: ['radio', 'tuner', 'familiar', 'discover', 'deep cuts', 'chill', 'upbeat', 'autoplay'],
  },
  {
    id: 'search-lyrics',
    pageId: 'playback',
    sectionId: 'playback-lyrics',
    title: 'Lyrics provider & display',
    subtitle: 'LRCLIB synced lyrics, Lyrics.ovh, auto-fetch, size, and alignment',
    keywords: ['lyrics', 'lrclib', 'lyrics.ovh', 'synced', 'font', 'align', 'auto-fetch'],
  },
  {
    id: 'search-eq',
    pageId: 'equalizer',
    sectionId: 'equalizer-panel',
    title: '3-band equalizer & profiles',
    subtitle: 'Bass, mids, treble sliders, frequency curve, and custom presets',
    keywords: ['eq', 'equalizer', 'bass', 'mids', 'treble', 'hz', 'khz', 'frequency', 'soundstage'],
  },
  {
    id: 'search-eq-guide',
    pageId: 'equalizer',
    sectionId: 'equalizer-guide',
    title: 'Acoustic & soundstage guide',
    subtitle: 'Filter frequencies, limiter headroom, and direct stream notes',
    keywords: ['acoustic', 'soundstage', 'limiter', 'filter', 'headroom', 'audio'],
  },
  {
    id: 'search-sleep',
    pageId: 'timers',
    sectionId: 'timers-sleep',
    title: 'Sleep timer',
    subtitle: 'Presets, end-of-song stop, and custom minute countdown',
    keywords: ['sleep', 'timer', 'countdown', 'bedtime', 'stop', 'minutes'],
  },
  {
    id: 'search-shortcuts',
    pageId: 'timers',
    sectionId: 'timers-shortcuts',
    title: 'Keyboard shortcuts',
    subtitle: 'Full desktop hotkeys for playback, volume, lyrics, queue, and search',
    keywords: ['keyboard', 'shortcut', 'hotkey', 'kbd', 'space', 'ctrl+k', 'ctrl+f', 'seek'],
  },
  {
    id: 'search-offline-storage',
    pageId: 'library',
    sectionId: 'library-summary',
    title: 'Offline storage & cache management',
    subtitle: 'Saved songs count, browser storage usage, and safe cache cleanup',
    keywords: ['offline', 'storage', 'cache', 'indexeddb', 'disk', 'clear', 'downloads'],
  },
  {
    id: 'search-export-backup',
    pageId: 'library',
    sectionId: 'library-export',
    title: 'Export JSON backup',
    subtitle: 'Download or copy playlists, liked songs, offline list, and settings',
    keywords: ['export', 'backup', 'json', 'copy', 'save', 'playlists'],
  },
  {
    id: 'search-import-backup',
    pageId: 'library',
    sectionId: 'library-import',
    title: 'Import & restore backup',
    subtitle: 'Merge or replace library data from a JSON file or pasted text',
    keywords: ['import', 'restore', 'merge', 'replace', 'json', 'upload'],
  },
  {
    id: 'search-updates',
    pageId: 'updates',
    sectionId: 'updates-checker',
    title: 'Check for app updates',
    subtitle: 'Compare current version with GitHub releases and install updates',
    keywords: ['update', 'release', 'version', 'upgrade', 'changelog', 'github'],
  },
  {
    id: 'search-apk',
    pageId: 'updates',
    sectionId: 'updates-android',
    title: 'Android APK & companion downloads',
    subtitle: 'Download FM Music for Android and open platform installers',
    keywords: ['apk', 'android', 'download', 'mobile', 'installer', 'app'],
  },
  {
    id: 'search-about',
    pageId: 'updates',
    sectionId: 'updates-about',
    title: 'Build & platform status',
    subtitle: 'App version, detected platform, audio engine, and storage engine',
    keywords: ['about', 'info', 'version', 'platform', 'build', 'runtime'],
  },
  {
    id: 'search-diagnostics',
    pageId: 'tools',
    sectionId: 'tools-diagnostics',
    title: 'Streaming & session diagnostics',
    subtitle: 'Inspect visitor token, client preload, and WebAudio EQ status',
    keywords: ['diagnostics', 'session', 'token', 'debug', 'health', 'stream'],
  },
  {
    id: 'search-local-music',
    pageId: 'tools',
    sectionId: 'tools-local',
    title: 'Device music scan & folder',
    subtitle: 'Local audio folders and desktop downloads directory',
    keywords: ['local', 'folder', 'scan', 'device', 'music', 'directory', 'files'],
  },
  {
    id: 'search-handoff',
    pageId: 'tools',
    sectionId: 'tools-handoff',
    title: 'Wi-Fi Handoff (LAN)',
    subtitle: 'Beam playback and sync playlists over your local network',
    keywords: ['wifi', 'wi-fi', 'handoff', 'lan', 'beam', 'sync', 'phone', 'desktop'],
  },
];

export function searchSettingsIndex(rawQuery: string): SettingsSearchEntry[] {
  const q = rawQuery.trim().toLowerCase();
  if (!q) return [];
  const terms = q.split(/\s+/).filter(Boolean);

  const scored: Array<{ entry: SettingsSearchEntry; score: number }> = [];
  for (const entry of SETTINGS_SEARCH_INDEX) {
    const titleLower = entry.title.toLowerCase();
    const subLower = entry.subtitle.toLowerCase();
    const keywordsLower = entry.keywords.join(' ').toLowerCase();
    const haystack = `${titleLower} ${subLower} ${keywordsLower}`;

    const matchesAll = terms.every((term) => haystack.includes(term));
    if (!matchesAll) continue;

    let score = 0;
    if (titleLower.startsWith(q)) score += 100;
    else if (titleLower.includes(q)) score += 60;
    if (entry.keywords.some((kw) => kw === q)) score += 50;
    if (subLower.includes(q)) score += 25;
    score += terms.reduce((acc, term) => acc + (titleLower.includes(term) ? 12 : 4), 0);

    scored.push({ entry, score });
  }

  scored.sort((a, b) => b.score - a.score);
  return scored.map((s) => s.entry);
}

export function formatCountdownClock(totalSec: number): string {
  const clamped = Math.max(0, Math.floor(totalSec));
  const m = Math.floor(clamped / 60);
  const s = clamped % 60;
  return `${m}:${s < 10 ? '0' : ''}${s}`;
}

export function getSettingsPageSummary(params: {
  pageId: SettingsPageId;
  currentTheme: ThemeId;
  customization: PlayerCustomization;
  sleepTimerRemainingSec: number | null;
  sleepAtTrackEnd: boolean;
  likedCount: number;
  offlineCount: number;
  updateAvailable: boolean;
}): string {
  const {
    pageId,
    currentTheme,
    customization,
    sleepTimerRemainingSec,
    sleepAtTrackEnd,
    likedCount,
    offlineCount,
    updateAvailable,
  } = params;

  switch (pageId) {
    case 'appearance': {
      const theme = THEMES.find((t) => t.id === currentTheme);
      return theme ? theme.name : 'Theme';
    }
    case 'playback': {
      const cf = customization.crossfadeSeconds === 0 ? 'No fade' : `${customization.crossfadeSeconds}s fade`;
      return `${cf} · ${customization.playbackRate}×`;
    }
    case 'equalizer': {
      if (!customization.equalizer.enabled) return 'Bypassed';
      const custom = customization.equalizer.customProfiles || [];
      const found = [...BUILTIN_EQ_PROFILES, ...custom].find(
        (p) => p.id === customization.equalizer.activeProfileId
      );
      return found ? found.name : 'Custom';
    }
    case 'timers': {
      if (sleepAtTrackEnd) return 'End of song';
      if (sleepTimerRemainingSec && sleepTimerRemainingSec > 0) {
        return formatCountdownClock(sleepTimerRemainingSec);
      }
      return 'Timer off';
    }
    case 'library':
      return `${likedCount} liked · ${offlineCount} offline`;
    case 'updates':
      return updateAvailable ? 'Update ready' : `v${CURRENT_APP_VERSION}`;
    case 'tools':
      return 'Diagnostics & LAN';
  }
}
