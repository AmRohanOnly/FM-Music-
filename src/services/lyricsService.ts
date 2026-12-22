import { apiUrl } from './apiBase';
import { LyricsLanguageMode, romanizeIndicToHinglish } from './lyricsTransform';

export type { LyricsLanguageMode };

export interface LyricWord {
  time: number; // seconds
  endTime: number; // seconds
  text: string;
}

export interface SyncedLyricLine {
  time: number; // seconds
  text: string;
  words?: LyricWord[];
}

export interface LyricsResult {
  found: boolean;
  provider: string;
  language?: LyricsLanguageMode;
  syncedLines: SyncedLyricLine[];
  plainLines: string[];
}

const lyricsCache = new Map<string, LyricsResult>();

export async function fetchTrackLyrics(params: {
  title: string;
  artist: string;
  videoId?: string;
  duration?: number;
  provider?: 'auto' | 'lrclib' | 'lyricsovh';
  lang?: LyricsLanguageMode;
  fallbackLyrics?: string[];
  forceRefresh?: boolean;
}): Promise<LyricsResult> {
  const {
    title,
    artist,
    videoId = '',
    duration = 0,
    provider = 'auto',
    lang = 'original',
    fallbackLyrics,
    forceRefresh = false,
  } = params;
  const cacheKey = `${provider}::${lang}::${videoId}::${title.toLowerCase()}::${artist.toLowerCase()}`;
  const cached = !forceRefresh ? lyricsCache.get(cacheKey) : undefined;
  if (cached) return cached;

  try {
    const qs = new URLSearchParams({
      title,
      artist,
      duration: String(Math.round(duration)),
      provider,
      lang,
      ...(videoId ? { videoId } : {}),
    });
    const res = await fetch(apiUrl(`/api/lyrics?${qs.toString()}`), {
      signal: AbortSignal.timeout(12000),
    });
    if (res.ok) {
      const data: LyricsResult = await res.json();
      if (data.found && (data.syncedLines.length > 0 || data.plainLines.length > 0)) {
        lyricsCache.set(cacheKey, data);
        return data;
      }
    }
  } catch {
    // Fall back to embedded track lyrics
  }

  if (fallbackLyrics && fallbackLyrics.length > 0) {
    const transformed =
      lang === 'hinglish'
        ? fallbackLyrics.map(romanizeIndicToHinglish)
        : fallbackLyrics;
    return {
      found: true,
      provider: 'Built-in Preview',
      language: lang,
      syncedLines: [],
      plainLines: transformed,
    };
  }

  return {
    found: false,
    provider: 'None',
    language: lang,
    syncedLines: [],
    plainLines: [],
  };
}
