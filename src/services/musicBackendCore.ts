import { cipherDeobfuscator } from './cipherDeobfuscator';
import { LyricsLanguageMode, transformLyricsLanguage } from './lyricsTransform';
import { resolveAdFreeSaavnStream } from './saavnStreamResolver';
import {
  extractSpotifyInfo,
  extractYouTubePlaylistId,
  ImportedTrackStub,
  parseRawPlaylistTextOrFile,
} from './playlistImportParser';

export const USER_AGENT =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

export const OFFICIAL_GITHUB_REPO = 'AmRohanOnly/FM-Music-';

export class BoundedLruCache<K, V> {
  private map = new Map<K, { value: V; insertedAt: number }>();

  constructor(private readonly maxEntries: number, private readonly ttlMs = 0) {}

  get(key: K): V | undefined {
    const entry = this.map.get(key);
    if (!entry) return undefined;
    if (this.ttlMs > 0 && Date.now() - entry.insertedAt > this.ttlMs) {
      this.map.delete(key);
      return undefined;
    }
    this.map.delete(key);
    this.map.set(key, entry);
    return entry.value;
  }

  has(key: K): boolean {
    return this.get(key) !== undefined;
  }

  set(key: K, value: V): this {
    if (this.map.has(key)) {
      this.map.delete(key);
    } else if (this.map.size >= this.maxEntries) {
      const oldestKey = this.map.keys().next().value;
      if (oldestKey !== undefined) {
        this.map.delete(oldestKey);
      }
    }
    this.map.set(key, { value, insertedAt: Date.now() });
    return this;
  }

  delete(key: K): boolean {
    return this.map.delete(key);
  }

  clear(): void {
    this.map.clear();
  }

  get size(): number {
    return this.map.size;
  }
}

export type SearchMode = 'songs' | 'youtube';
export type SuggestionSource = 'auto' | 'spotify' | 'ytm';
export type SpotifyMode = 'api' | 'public_embed' | 'none';

export interface SpotifyEnvConfig {
  clientId?: string;
  clientSecret?: string;
}

export interface ParsedMusicTrack {
  id: string;
  youtubeId: string;
  title: string;
  artist: string;
  album: string;
  duration: string;
  durationSeconds: number;
  thumbnailUrl: string;
  source: 'youtube_music' | 'youtube_video' | 'spotify_api' | 'spotify_embed';
  isSpotify?: boolean;
  spotifyId?: string;
  spotifyUri?: string;
  spotifyUrl?: string;
  spotifyPlaylist?: string;
}

export interface SuggestionsBundle {
  videoId?: string;
  source: SuggestionSource;
  resolvedSource: 'spotify_api' | 'spotify_embed' | 'youtube_music' | 'mixed';
  spotifyConfigured: boolean;
  spotifyMode: SpotifyMode;
  spotifyPlaylist?: string;
  tracks: ParsedMusicTrack[];
  spotifyTracks: ParsedMusicTrack[];
}

export interface ExtractedStreamEntry {
  videoId: string;
  url: string;
  mimeType: string;
  bitrate: number;
  audioQuality: string;
  itag?: number;
  contentLength?: string;
  approxDurationMs: number;
  loudnessDb?: number;
  source: string;
  isSigned: boolean;
  cipherDeobfuscated: boolean;
  directCorsSafe?: boolean;
  userAgent: string;
  expiresAt: number;
}

export interface ExtractStreamOptions {
  title?: string;
  artist?: string;
  durationSec?: number;
  excludeSources?: string[];
}

export interface ReleaseCatalogPayload {
  repo: string;
  tagName: string;
  version: string;
  publishedAt: string;
  releasePageUrl: string;
  platforms: {
    android: { url: string; fileName: string; sizeBytes: number };
    windows: { url: string; fileName: string; sizeBytes: number };
    macArm64: { dmgUrl: string; zipUrl: string; dmgFileName: string; sizeBytes: number };
    macX64: { dmgUrl: string; zipUrl: string; dmgFileName: string; sizeBytes: number };
    ios: { url: string; fileName: string; sizeBytes: number };
  };
}

export function extractGeniusLyricsContainers(html: string): string[] {
  const results: string[] = [];
  const openRegex = /<div\b[^>]*data-lyrics-container=(?:"true"|'true')[^>]*>/gi;
  const tagRegex = /<(\/?)div\b([^>]*)>/gi;

  let openMatch: RegExpExecArray | null;
  while ((openMatch = openRegex.exec(html)) !== null) {
    const contentStart = openMatch.index + openMatch[0].length;
    tagRegex.lastIndex = contentStart;
    let depth = 1;
    let endContentIdx = -1;
    let tagMatch: RegExpExecArray | null;

    while ((tagMatch = tagRegex.exec(html)) !== null) {
      const isClosing = tagMatch[1] === '/';
      const attrs = tagMatch[2] || '';
      const isSelfClosing = !isClosing && /\/\s*$/.test(attrs);
      if (isSelfClosing) continue;
      if (isClosing) {
        depth -= 1;
        if (depth === 0) {
          endContentIdx = tagMatch.index;
          break;
        }
      } else {
        depth += 1;
      }
    }

    if (endContentIdx >= contentStart) {
      results.push(html.slice(contentStart, endContentIdx));
      openRegex.lastIndex = endContentIdx + 6;
    }
  }
  return results;
}

export function parseDurationToSeconds(durationText: string): number {
  const parts = durationText
    .trim()
    .split(':')
    .map((p) => parseInt(p, 10));
  if (parts.some((n) => Number.isNaN(n) || n < 0)) return 210;
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  return 210;
}

export function upgradeThumbnailUrl(url: string, videoId: string): string {
  if (!url) return videoId ? `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg` : '';
  return url
    .replace(/w\d+-h\d+-l\d+-rj/, 'w544-h544-l90-rj')
    .replace(/=w\d+-h\d+/, '=w544-h544')
    .replace(/=s\d+/, '=s544');
}

const searchSuggestionCache = new BoundedLruCache<string, string[]>(150, 10 * 60_000);
const searchSuggestionInFlight = new Map<string, Promise<string[]>>();

export async function fetchYouTubeMusicSearchSuggestions(query: string): Promise<string[]> {
  const clean = query.trim();
  if (!clean) return [];
  const cacheKey = clean.toLowerCase();
  const cached = searchSuggestionCache.get(cacheKey);
  if (cached) {
    return cached;
  }

  const existing = searchSuggestionInFlight.get(cacheKey);
  if (existing) {
    return existing;
  }

  const task = (async (): Promise<string[]> => {
    try {
      const res = await fetch(
        'https://music.youtube.com/youtubei/v1/music/get_search_suggestions?prettyPrint=false',
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': USER_AGENT,
          },
          body: JSON.stringify({
            context: {
              client: {
                clientName: 'WEB_REMIX',
                clientVersion: '1.20240101.01.00',
                hl: 'en',
                gl: 'US',
              },
            },
            input: clean,
          }),
          signal: AbortSignal.timeout(3000),
        }
      );

      if (res.ok) {
        const data = (await res.json()) as any;
        const contents = data?.contents || [];
        const suggestions: string[] = [];
        const seen = new Set<string>();
        for (const sec of contents) {
          const items = sec?.searchSuggestionsSectionRenderer?.contents || [];
          for (const entry of items) {
            const runs =
              entry?.searchSuggestionRenderer?.suggestion?.runs ||
              entry?.historySuggestionRenderer?.suggestion?.runs ||
              [];
            const text = runs.map((r: { text?: string }) => r.text || '').join('').trim();
            if (text && !seen.has(text.toLowerCase())) {
              seen.add(text.toLowerCase());
              suggestions.push(text);
            }
            if (suggestions.length >= 8) break;
          }
          if (suggestions.length >= 8) break;
        }
        searchSuggestionCache.set(cacheKey, suggestions);
        return suggestions;
      }
    } catch {
      // ignore suggestion error
    }
    return [];
  })();

  searchSuggestionInFlight.set(cacheKey, task);
  try {
    return await task;
  } finally {
    searchSuggestionInFlight.delete(cacheKey);
  }
}

function collectInnerTubeNodes(root: any, targetKey: string, out: any[]): void {
  if (!root || typeof root !== 'object') return;
  if (Array.isArray(root)) {
    for (const item of root) collectInnerTubeNodes(item, targetKey, out);
    return;
  }
  if (root[targetKey]) {
    out.push(root[targetKey]);
  }
  for (const val of Object.values(root)) {
    if (val && typeof val === 'object') {
      collectInnerTubeNodes(val, targetKey, out);
    }
  }
}

function parseInnerTubeTrackItem(
  item: any,
  defaultArtist = 'YouTube Music Artist',
  defaultAlbum = 'Single'
): ParsedMusicTrack | null {
  if (!item) return null;
  const videoId: string | undefined =
    item?.playlistItemData?.videoId ||
    item?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer
      ?.playNavigationEndpoint?.watchEndpoint?.videoId;
  if (!videoId) return null;

  const flexCols = item?.flexColumns || [];
  const titleRuns = flexCols[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
  const title = titleRuns.map((r: { text?: string }) => r.text || '').join('').trim();
  if (!title) return null;

  const subRuns = flexCols[1]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
  const subText = subRuns.map((r: { text?: string }) => r.text || '').join('').trim();
  const segments = subText
    .split(' • ')
    .map((s: string) => s.trim())
    .filter(Boolean);

  let duration = '3:30';
  let durationSeconds = 210;
  const lastSeg = segments[segments.length - 1] || '';
  if (/^\d+:\d{2}(:\d{2})?$/.test(lastSeg)) {
    duration = lastSeg;
    durationSeconds = parseDurationToSeconds(lastSeg);
    segments.pop();
  }
  if (segments[0] && /^(Song|Video|Single|EP)$/i.test(segments[0])) {
    segments.shift();
  }

  const artist =
    segments[0] && !/^\d+[\d,.]*[KMB]? views?$/i.test(segments[0]) ? segments[0] : defaultArtist;
  const album = segments.length > 1 ? segments.slice(1).join(' • ') : defaultAlbum;
  const thumbs = item?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
  const rawThumb = thumbs[thumbs.length - 1]?.url || '';

  return {
    id: `ytm_${videoId}`,
    youtubeId: videoId,
    title,
    artist,
    album,
    duration,
    durationSeconds,
    thumbnailUrl: upgradeThumbnailUrl(rawThumb, videoId),
    source: 'youtube_music',
  };
}

async function resolveInnerTubeBrowseId(
  query: string,
  filterParams: string
): Promise<{ browseId: string; title: string; thumbnailUrl: string } | null> {
  try {
    const res = await fetch('https://music.youtube.com/youtubei/v1/search?prettyPrint=false', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': USER_AGENT,
      },
      body: JSON.stringify({
        context: {
          client: {
            clientName: 'WEB_REMIX',
            clientVersion: '1.20240101.01.00',
            hl: 'en',
            gl: 'US',
          },
        },
        query,
        params: filterParams,
      }),
      signal: AbortSignal.timeout(5000),
    });
    if (!res.ok) return null;
    const data = (await res.json()) as any;
    const listItems: any[] = [];
    collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', listItems);
    for (const item of listItems) {
      const browseId: string | undefined = item?.navigationEndpoint?.browseEndpoint?.browseId;
      if (!browseId) continue;
      const runs =
        item?.flexColumns?.[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
      const title = runs.map((r: { text?: string }) => r.text || '').join('').trim();
      const thumbs = item?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
      const rawThumb = thumbs[thumbs.length - 1]?.url || '';
      return {
        browseId,
        title: title || query,
        thumbnailUrl: rawThumb ? upgradeThumbnailUrl(rawThumb, '') : '',
      };
    }
  } catch {
    // ignore
  }
  return null;
}

export async function fetchYouTubeMusicArtistPage(artistName: string, explicitBrowseId?: string) {
  let browseId = explicitBrowseId;
  let resolvedThumb = '';
  let resolvedTitle = artistName || 'Artist';

  if (!browseId && artistName) {
    const resolved = await resolveInnerTubeBrowseId(artistName, 'EgWKAQIgAWoMEAMQBBAJEAoQBRAV');
    if (resolved) {
      browseId = resolved.browseId;
      resolvedTitle = resolved.title || resolvedTitle;
      resolvedThumb = resolved.thumbnailUrl || resolvedThumb;
    }
  }

  let description = '';
  const topSongs: ParsedMusicTrack[] = [];
  const albums: Array<{ title: string; subtitle: string; browseId: string; thumbnailUrl: string }> =
    [];
  const seenSongIds = new Set<string>();
  const seenAlbumIds = new Set<string>();

  if (browseId) {
    try {
      const res = await fetch('https://music.youtube.com/youtubei/v1/browse?prettyPrint=false', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': USER_AGENT,
        },
        body: JSON.stringify({
          context: {
            client: {
              clientName: 'WEB_REMIX',
              clientVersion: '1.20240101.01.00',
              hl: 'en',
              gl: 'US',
            },
          },
          browseId,
        }),
        signal: AbortSignal.timeout(6500),
      });

      if (res.ok) {
        const data = (await res.json()) as any;
        const header =
          data?.header?.musicImmersiveHeaderRenderer ||
          data?.header?.musicVisualHeaderRenderer ||
          data?.header?.musicHeaderRenderer;
        if (header) {
          const titleRuns = header?.title?.runs || [];
          const headerTitle = titleRuns.map((r: { text?: string }) => r.text || '').join('').trim();
          if (headerTitle) resolvedTitle = headerTitle;
          const descRuns =
            header?.description?.runs ||
            header?.subscriptionButton?.subscribeButtonRenderer?.subscriberCountText?.runs ||
            [];
          description = descRuns.map((r: { text?: string }) => r.text || '').join('').trim();
          const thumbs =
            header?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails ||
            header?.foregroundThumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails ||
            [];
          const rawThumb = thumbs[thumbs.length - 1]?.url || '';
          if (rawThumb) resolvedThumb = upgradeThumbnailUrl(rawThumb, '');
        }

        const songNodes: any[] = [];
        collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', songNodes);
        for (const node of songNodes) {
          const parsed = parseInnerTubeTrackItem(node, resolvedTitle, 'Top Song');
          if (parsed && !seenSongIds.has(parsed.youtubeId)) {
            seenSongIds.add(parsed.youtubeId);
            topSongs.push(parsed);
            if (topSongs.length >= 20) break;
          }
        }

        const cardNodes: any[] = [];
        collectInnerTubeNodes(data, 'musicTwoRowItemRenderer', cardNodes);
        for (const card of cardNodes) {
          const bId: string | undefined = card?.navigationEndpoint?.browseEndpoint?.browseId;
          if (!bId || seenAlbumIds.has(bId)) continue;
          const title = (card?.title?.runs || [])
            .map((r: { text?: string }) => r.text || '')
            .join('')
            .trim();
          if (!title) continue;
          const subtitle = (card?.subtitle?.runs || [])
            .map((r: { text?: string }) => r.text || '')
            .join('')
            .trim();
          const thumbs = card?.thumbnailRenderer?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
          const thumb = thumbs[thumbs.length - 1]?.url || '';
          seenAlbumIds.add(bId);
          albums.push({
            title,
            subtitle: subtitle || 'Album / Single',
            browseId: bId,
            thumbnailUrl: thumb ? upgradeThumbnailUrl(thumb, '') : '',
          });
          if (albums.length >= 14) break;
        }
      }
    } catch {
      // fallback below
    }
  }

  if (topSongs.length === 0 && resolvedTitle) {
    const fallback = await searchYouTubeMusic(resolvedTitle, 16);
    for (const t of fallback) {
      if (!seenSongIds.has(t.youtubeId)) {
        seenSongIds.add(t.youtubeId);
        topSongs.push(t);
      }
    }
    if (!resolvedThumb && topSongs[0]?.thumbnailUrl) {
      resolvedThumb = topSongs[0].thumbnailUrl;
    }
  }

  return {
    browseId: browseId || '',
    name: resolvedTitle,
    description: description || `${topSongs.length} top tracks`,
    thumbnailUrl: resolvedThumb,
    topSongs,
    albums,
  };
}

export async function fetchYouTubeMusicAlbumPage(
  albumTitle: string,
  artistName: string,
  explicitBrowseId?: string
) {
  let browseId = explicitBrowseId;
  let resolvedTitle = albumTitle || 'Album';
  const resolvedArtist = artistName || 'Artist';
  let resolvedThumb = '';
  let subtitle = '';

  if (!browseId && (albumTitle || artistName)) {
    const q = `${albumTitle} ${artistName}`.trim();
    const resolved = await resolveInnerTubeBrowseId(q, 'EgWKAQIYAWoMEAMQBBAJEAoQBRAV');
    if (resolved) {
      browseId = resolved.browseId;
      resolvedTitle = resolved.title || resolvedTitle;
      resolvedThumb = resolved.thumbnailUrl || resolvedThumb;
    }
  }

  const tracks: ParsedMusicTrack[] = [];
  const seen = new Set<string>();

  if (browseId) {
    try {
      const res = await fetch('https://music.youtube.com/youtubei/v1/browse?prettyPrint=false', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': USER_AGENT,
        },
        body: JSON.stringify({
          context: {
            client: {
              clientName: 'WEB_REMIX',
              clientVersion: '1.20240101.01.00',
              hl: 'en',
              gl: 'US',
            },
          },
          browseId,
        }),
        signal: AbortSignal.timeout(6500),
      });

      if (res.ok) {
        const data = (await res.json()) as any;
        const header =
          data?.header?.musicDetailHeaderRenderer ||
          data?.header?.musicResponsiveHeaderRenderer ||
          data?.contents?.twoColumnBrowseResultsRenderer?.tabs?.[0]?.tabRenderer?.content
            ?.sectionListRenderer?.contents?.[0]?.musicResponsiveHeaderRenderer;

        if (header) {
          const titleRuns = header?.title?.runs || [];
          const hTitle = titleRuns.map((r: { text?: string }) => r.text || '').join('').trim();
          if (hTitle) resolvedTitle = hTitle;
          const subRuns = header?.subtitle?.runs || header?.straplineTextOne?.runs || [];
          subtitle = subRuns.map((r: { text?: string }) => r.text || '').join('').trim();
          const thumbs =
            header?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails ||
            header?.thumbnail?.croppedSquareThumbnailRenderer?.thumbnail?.thumbnails ||
            [];
          const rawThumb = thumbs[thumbs.length - 1]?.url || '';
          if (rawThumb) resolvedThumb = upgradeThumbnailUrl(rawThumb, '');
        }

        const itemNodes: any[] = [];
        collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', itemNodes);
        for (const node of itemNodes) {
          const parsed = parseInnerTubeTrackItem(node, resolvedArtist, resolvedTitle);
          if (parsed && !seen.has(parsed.youtubeId)) {
            seen.add(parsed.youtubeId);
            tracks.push({
              ...parsed,
              album: resolvedTitle,
              thumbnailUrl: parsed.thumbnailUrl || resolvedThumb,
            });
          }
        }
      }
    } catch {
      // fallback below
    }
  }

  if (tracks.length === 0) {
    const q = `${albumTitle} ${artistName}`.trim();
    const fallback = await searchYouTubeMusic(q, 14);
    for (const t of fallback) {
      if (!seen.has(t.youtubeId)) {
        seen.add(t.youtubeId);
        tracks.push(t);
      }
    }
    if (!resolvedThumb && tracks[0]?.thumbnailUrl) {
      resolvedThumb = tracks[0].thumbnailUrl;
    }
  }

  return {
    browseId: browseId || '',
    title: resolvedTitle,
    artist: resolvedArtist,
    subtitle: subtitle || `${tracks.length} tracks`,
    thumbnailUrl: resolvedThumb,
    tracks,
  };
}

const chartsCache = new BoundedLruCache<string, ParsedMusicTrack[]>(12, 20 * 60_000);
const chartsInFlight = new Map<string, Promise<{ region: string; label: string; tracks: ParsedMusicTrack[] }>>();

const REGION_CHARTS_LABELS: Record<string, { label: string; fallbackQuery: string }> = {
  ZZ: { label: 'Global', fallbackQuery: 'global top 50 songs hits charts' },
  IN: { label: 'India', fallbackQuery: 'top 50 india hindi punjabi trending hits' },
  US: { label: 'United States', fallbackQuery: 'billboard hot 100 us top hits' },
  GB: { label: 'United Kingdom', fallbackQuery: 'uk top 40 official charts hits' },
};

export async function fetchRegionalCharts(
  regionInput?: string
): Promise<{ region: string; label: string; tracks: ParsedMusicTrack[] }> {
  const code = String(regionInput || 'ZZ').toUpperCase();
  const region = REGION_CHARTS_LABELS[code] ? code : 'ZZ';
  const info = REGION_CHARTS_LABELS[region];
  const cached = chartsCache.get(region);
  if (cached && cached.length > 0) {
    return { region, label: info.label, tracks: cached };
  }

  const existing = chartsInFlight.get(region);
  if (existing) {
    return existing;
  }

  const task = (async (): Promise<{ region: string; label: string; tracks: ParsedMusicTrack[] }> => {
    const tracks: ParsedMusicTrack[] = [];
    const seen = new Set<string>();
    const glCode = region === 'ZZ' ? 'US' : region;

    try {
      const visitorToken = await ensureVisitorToken();
      const res = await fetch('https://music.youtube.com/youtubei/v1/browse?prettyPrint=false', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': USER_AGENT,
          'X-YouTube-Client-Name': '67',
          'X-YouTube-Client-Version': '1.20260707.12.00',
          Origin: 'https://music.youtube.com',
          Referer: 'https://music.youtube.com/',
          ...(visitorToken ? { 'X-Goog-Visitor-Id': visitorToken } : {}),
        },
        body: JSON.stringify({
          context: {
            client: {
              clientName: 'WEB_REMIX',
              clientVersion: '1.20260707.12.00',
              hl: 'en',
              gl: glCode,
              ...(visitorToken ? { visitorData: visitorToken } : {}),
            },
          },
          browseId: 'FEmusic_charts',
        }),
        signal: AbortSignal.timeout(7000),
      });

      if (res.ok) {
        const data = (await res.json()) as any;
        const nodes: any[] = [];
        collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', nodes);
        for (const node of nodes) {
          const parsed = parseInnerTubeTrackItem(node, 'Charts', `${info.label} Charts`);
          if (parsed && !seen.has(parsed.youtubeId) && isLikelyMusicSongTrack(parsed)) {
            seen.add(parsed.youtubeId);
            tracks.push(parsed);
            if (tracks.length >= 24) break;
          }
        }
        if (tracks.length < 8) {
          const twoRowNodes: any[] = [];
          collectInnerTubeNodes(data, 'musicTwoRowItemRenderer', twoRowNodes);
          for (const card of twoRowNodes) {
            const vid = String(card?.navigationEndpoint?.watchEndpoint?.videoId || '').trim();
            const title = (card?.title?.runs || []).map((r: any) => r.text || '').join('').trim();
            if (!vid || !title || seen.has(vid)) continue;
            const subtitle = (card?.subtitle?.runs || [])
              .map((r: any) => r.text || '')
              .join('')
              .trim();
            const thumbs =
              card?.thumbnailRenderer?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
            const rawThumb = String(thumbs[thumbs.length - 1]?.url || '');
            const candidate: ParsedMusicTrack = {
              id: `ytm_${vid}`,
              youtubeId: vid,
              title,
              artist: subtitle || 'Top Charts',
              album: `${info.label} Charts`,
              duration: '3:30',
              durationSeconds: 210,
              thumbnailUrl: upgradeThumbnailUrl(rawThumb, vid),
              source: 'youtube_music',
            };
            if (!isLikelyMusicSongTrack(candidate)) continue;
            seen.add(vid);
            tracks.push(candidate);
            if (tracks.length >= 24) break;
          }
        }
      }
    } catch {
      // Fallback below
    }

    if (tracks.length < 6) {
      const fallback = await searchYouTubeMusic(info.fallbackQuery, 20);
      for (const item of fallback) {
        if (!seen.has(item.youtubeId)) {
          seen.add(item.youtubeId);
          tracks.push({
            ...item,
            album: item.album === 'Single' ? `${info.label} Charts` : item.album,
          });
          if (tracks.length >= 24) break;
        }
      }
    }

    if (tracks.length > 0) {
      chartsCache.set(region, tracks);
    }
    return { region, label: info.label, tracks };
  })();

  chartsInFlight.set(region, task);
  try {
    return await task;
  } finally {
    chartsInFlight.delete(region);
  }
}

export function normalizeSearchMode(raw?: string): SearchMode {
  const clean = String(raw || '').trim().toLowerCase();
  if (clean === 'youtube' || clean === 'video' || clean === 'videos' || clean === 'yt' || clean === 'all') {
    return 'youtube';
  }
  return 'songs';
}

export function normalizeSuggestionSource(raw?: string): SuggestionSource {
  const clean = String(raw || '').trim().toLowerCase();
  if (clean === 'spotify') return 'spotify';
  if (clean === 'ytm' || clean === 'youtube' || clean === 'youtube_music') return 'ytm';
  return 'auto';
}

export const MIN_FULL_SONG_DURATION_SEC = 90;
export const MAX_FULL_SONG_DURATION_SEC = 720; // 12 minutes

const NON_MUSIC_TITLE_RE =
  /(?:\b(?:podcast|full\s+podcast|vlog|reaction|interview|trailer|teaser|making\s+of|behind\s+the\s+scenes|full\s+episode|full\s+movie|whatsapp\s+status|status\s+video|status\s+version|tutorial|explained|unboxing|gameplay|walkthrough|news\s+update|press\s+conference|stand[\s-]?up\s+comedy|movie\s+review|book\s+summary)\b|#shorts\b|\byt\s*shorts\b)/i;

const SHORT_CLIP_TITLE_RE =
  /(?:\b(?:short\s+(?:clip|version|edit)|trending\s+(?:version|edit|reel|clip|audio)|reels?\s+(?:version|edit|audio|song|clip)|(?:insta(?:gram)?|tiktok|shorts?)\s+(?:version|edit|reel|clip)|(?:15|30|45|60)\s*s(?:ec(?:onds?)?)?|ringtone|dialogue\s+status|snippet|(?:song|audio|official)\s+promo|promo\s+(?:version|cut|teaser|video))\b|#shorts\b)/i;

export function isLikelyMusicSongTrack(
  track: Pick<ParsedMusicTrack, 'title' | 'artist' | 'durationSeconds'>,
  options: { minDurationSec?: number; maxDurationSec?: number } = {}
): boolean {
  const title = String(track.title || '').trim();
  if (!title) return false;
  const minDurationSec = options.minDurationSec ?? MIN_FULL_SONG_DURATION_SEC;
  const maxDurationSec = options.maxDurationSec ?? MAX_FULL_SONG_DURATION_SEC;
  const dur = Number(track.durationSeconds);
  if (Number.isFinite(dur) && dur > 0) {
    if (dur < minDurationSec || dur > maxDurationSec) return false;
  }
  if (NON_MUSIC_TITLE_RE.test(title) || SHORT_CLIP_TITLE_RE.test(title)) {
    return false;
  }
  return true;
}

export function extractPrimaryArtist(rawArtist: string): string {
  const clean = String(rawArtist || '')
    .replace(/\u00A0/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!clean) return '';
  const first = clean
    .split(/\s*(?:,|;|&|\bfeat\.?|\bft\.?|\bfeaturing\b|\bwith\b|\bx\b|×|\||•)\s*/i)[0]
    ?.trim();
  return (first || clean).toLowerCase();
}

export function normalizeSuggestionKey(
  rawTitle: string,
  rawArtist: string
): { normalizedTitle: string; primaryArtist: string; signature: string } {
  const strippedTitle = String(rawTitle || '')
    .toLowerCase()
    .replace(/\u00A0/g, ' ')
    .replace(
      /[\(\[\{]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric(?:s)?\s*video|visualizer|hd|4k|mv)|lyric(?:s)?(?:\s*video)?|audio(?:\s*only)?|visualizer|hd|hq|4k|remaster(?:ed)?(?:\s*\d{4})?|full\s*(?:song|video|audio)|from\s*["'“”]?[^)\]}]*|feat\.?[^)\]}]*|ft\.?[^)\]}]*)\s*[\)\]\}]/gi,
      ' '
    )
    .replace(
      /\s*[-–—|•]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric(?:s)?\s*video|visualizer|hd|4k|mv)|lyric(?:s)?(?:\s*video)?|audio(?:\s*only)?|visualizer|full\s*(?:song|video|audio)|remaster(?:ed)?(?:\s*\d{4})?)\s*$/gi,
      ' '
    )
    .replace(/\b(?:feat\.?|ft\.?|featuring)\s+[^-|•]+/gi, ' ')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  const primaryArtist = extractPrimaryArtist(rawArtist)
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  const signature = `${strippedTitle}|${primaryArtist}`;
  return { normalizedTitle: strippedTitle, primaryArtist, signature };
}

export function diversifySuggestionsByArtist<T extends { artist: string }>(
  tracks: T[],
  options: { maxPerArtist?: number } = {}
): T[] {
  if (tracks.length <= 2) return [...tracks];
  const maxPerArtist = Math.max(1, options.maxPerArtist ?? Math.max(2, Math.min(3, Math.ceil(tracks.length / 5))));
  const remaining = tracks.map((track, idx) => ({
    track,
    artistKey: extractPrimaryArtist(track.artist) || `__unknown_${idx}`,
  }));

  const ordered: T[] = [];
  const artistCounts = new Map<string, number>();
  let lastArtist = '';

  const pickNextIndex = (allowRepeatLast: boolean, respectCap: boolean): number => {
    for (let i = 0; i < remaining.length; i++) {
      const candidate = remaining[i];
      const count = artistCounts.get(candidate.artistKey) ?? 0;
      if (respectCap && count >= maxPerArtist) continue;
      if (!allowRepeatLast && candidate.artistKey === lastArtist) continue;
      return i;
    }
    return -1;
  };

  while (remaining.length > 0) {
    let idx = pickNextIndex(false, true);
    if (idx === -1) idx = pickNextIndex(true, true);
    if (idx === -1) break;
    const [picked] = remaining.splice(idx, 1);
    ordered.push(picked.track);
    artistCounts.set(picked.artistKey, (artistCounts.get(picked.artistKey) ?? 0) + 1);
    lastArtist = picked.artistKey;
  }

  // Only relax the per-artist cap if the entire candidate pool had fewer than 4
  // unique-capped tracks (e.g. a single-artist catalog search).
  const minFallbackFill = Math.min(tracks.length, 4);
  while (remaining.length > 0 && ordered.length < minFallbackFill) {
    let idx = pickNextIndex(false, false);
    if (idx === -1) idx = 0;
    const [picked] = remaining.splice(idx, 1);
    ordered.push(picked.track);
    lastArtist = picked.artistKey;
  }

  return ordered;
}

export function optimizeSuggestionTracks(
  tracks: ParsedMusicTrack[],
  options: {
    excludeIds?: Iterable<string>;
    excludeSignatures?: Iterable<string>;
    seedArtist?: string;
    tuner?: string;
    targetCount?: number;
    maxPerArtist?: number;
    minDurationSec?: number;
    maxDurationSec?: number;
  } = {}
): ParsedMusicTrack[] {
  const seenIds = new Set<string>();
  for (const id of options.excludeIds || []) {
    const clean = String(id || '').trim();
    if (clean) seenIds.add(clean);
  }
  const seenSignatures = new Set<string>();
  for (const sig of options.excludeSignatures || []) {
    const clean = String(sig || '').trim().toLowerCase();
    if (clean) seenSignatures.add(clean);
  }
  const seedArtistLower = extractPrimaryArtist(options.seedArtist || '');
  const tuner = String(options.tuner || 'all').trim().toLowerCase();
  const targetCount = Math.min(Math.max(options.targetCount ?? 20, 1), 40);

  const filtered: ParsedMusicTrack[] = [];
  for (const candidate of tracks) {
    if (!candidate || !candidate.title) continue;
    const vid = String(candidate.youtubeId || '').trim();
    const idKey = String(candidate.id || '').trim();
    if ((vid && seenIds.has(vid)) || (idKey && seenIds.has(idKey))) continue;
    if (
      !isLikelyMusicSongTrack(candidate, {
        minDurationSec: options.minDurationSec ?? MIN_FULL_SONG_DURATION_SEC,
        maxDurationSec: options.maxDurationSec ?? MAX_FULL_SONG_DURATION_SEC,
      })
    ) {
      continue;
    }
    const { normalizedTitle, primaryArtist, signature } = normalizeSuggestionKey(
      candidate.title,
      candidate.artist
    );
    if (!normalizedTitle || seenSignatures.has(signature)) continue;
    if (tuner === 'discover' && seedArtistLower && primaryArtist.includes(seedArtistLower)) {
      continue;
    }
    if (vid) seenIds.add(vid);
    if (idKey) seenIds.add(idKey);
    seenSignatures.add(signature);
    filtered.push(candidate);
  }

  const diversified = diversifySuggestionsByArtist(filtered, {
    maxPerArtist: options.maxPerArtist,
  });
  return diversified.slice(0, targetCount);
}

async function searchYouTubeVideos(
  query: string,
  limit = 20
): Promise<ParsedMusicTrack[]> {
  const results: ParsedMusicTrack[] = [];
  const seenIds = new Set<string>();

  try {
    const res = await fetch('https://www.youtube.com/youtubei/v1/search?prettyPrint=false', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': USER_AGENT,
      },
      body: JSON.stringify({
        context: {
          client: {
            clientName: 'WEB',
            clientVersion: '2.20240101.01.00',
            hl: 'en',
            gl: 'US',
          },
        },
        query,
      }),
      signal: AbortSignal.timeout(7500),
    });

    if (res.ok) {
      const data = (await res.json()) as any;
      const videoNodes: any[] = [];
      collectInnerTubeNodes(data, 'videoRenderer', videoNodes);
      for (const node of videoNodes) {
        const videoId = String(node?.videoId || '').trim();
        if (!videoId || seenIds.has(videoId)) continue;
        // Skip explicit /shorts/ entries only if tagged as reel
        const navUrl = String(
          node?.navigationEndpoint?.commandMetadata?.webCommandMetadata?.url || ''
        );
        if (navUrl.startsWith('/shorts/')) continue;

        const titleRuns = Array.isArray(node?.title?.runs) ? node.title.runs : [];
        const title =
          titleRuns.map((r: { text?: string }) => r.text || '').join('').trim() ||
          String(node?.title?.simpleText || '').trim();
        if (!title) continue;

        const ownerRuns = Array.isArray(node?.ownerText?.runs)
          ? node.ownerText.runs
          : Array.isArray(node?.longBylineText?.runs)
            ? node.longBylineText.runs
            : [];
        const artist =
          ownerRuns.map((r: { text?: string }) => r.text || '').join('').trim() || 'YouTube';

        const durText = String(node?.lengthText?.simpleText || '').trim();
        const hasDur = /^\d+:\d{2}(:\d{2})?$/.test(durText);
        const duration = hasDur ? durText : '3:30';
        const durationSeconds = hasDur ? parseDurationToSeconds(durText) : 210;

        const thumbs = Array.isArray(node?.thumbnail?.thumbnails)
          ? node.thumbnail.thumbnails
          : [];
        const rawThumb = String(thumbs[thumbs.length - 1]?.url || '');

        seenIds.add(videoId);
        results.push({
          id: `yt_${videoId}`,
          youtubeId: videoId,
          title,
          artist,
          album: 'YouTube',
          duration,
          durationSeconds,
          thumbnailUrl: rawThumb || `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`,
          source: 'youtube_video',
        });
        if (results.length >= limit) break;
      }
    }
  } catch {
    // Fall through to unfiltered YT Music search
  }

  return results;
}

export async function searchYouTubeMusic(
  query: string,
  limit = 20,
  mode: SearchMode = 'songs'
): Promise<ParsedMusicTrack[]> {
  const normalizedMode = normalizeSearchMode(mode);
  const results: ParsedMusicTrack[] = [];
  const seenIds = new Set<string>();

  if (normalizedMode === 'youtube') {
    const ytVideos = await searchYouTubeVideos(query, limit);
    for (const v of ytVideos) {
      if (!seenIds.has(v.youtubeId)) {
        seenIds.add(v.youtubeId);
        results.push(v);
        if (results.length >= limit) return results;
      }
    }
  }

  const runSearchRequest = async (withSongFilter: boolean) => {
    const res = await fetch('https://music.youtube.com/youtubei/v1/search?prettyPrint=false', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': USER_AGENT,
      },
      body: JSON.stringify({
        context: {
          client: {
            clientName: 'WEB_REMIX',
            clientVersion: '1.20240101.01.00',
            hl: 'en',
            gl: 'US',
          },
        },
        query,
        ...(withSongFilter ? { params: 'EgWKAQIIAWoMEAMQBBAJEAoQBRAV' } : {}),
      }),
      signal: AbortSignal.timeout(7500),
    });

    if (!res.ok) return;
    const data = (await res.json()) as any;
    const tabs = data?.contents?.tabbedSearchResultsRenderer?.tabs || [];
    const sections = tabs[0]?.tabRenderer?.content?.sectionListRenderer?.contents || [];

    const pushParsed = (item: any) => {
      const parsed = parseInnerTubeTrackItem(
        item,
        withSongFilter ? 'YouTube Music Artist' : 'YouTube Music',
        withSongFilter ? 'Single' : 'YouTube'
      );
      if (!parsed || seenIds.has(parsed.youtubeId)) return;
      if (normalizedMode === 'songs' && !isLikelyMusicSongTrack(parsed)) return;
      if (normalizedMode === 'youtube') {
        parsed.source = 'youtube_video';
      }
      seenIds.add(parsed.youtubeId);
      results.push(parsed);
    };

    for (const sec of sections) {
      const card = sec?.musicCardShelfRenderer;
      if (card) {
        const cardVid: string | undefined = card?.title?.runs?.[0]?.navigationEndpoint?.watchEndpoint?.videoId;
        const cardTitle = (card?.title?.runs || []).map((r: { text?: string }) => r.text || '').join('').trim();
        if (cardVid && cardTitle && !seenIds.has(cardVid)) {
          const subRuns = card?.subtitle?.runs || [];
          const subParts = subRuns.map((r: { text?: string }) => r.text || '').join('').split(' • ').map((s: string) => s.trim()).filter(Boolean);
          const filtered = subParts.filter((s: string) => !/^(Song|Video|Single|EP)$/i.test(s) && !/^\d+[\d,.]*[KMB]?\s*(views|plays)?$/i.test(s));
          const lastDur = filtered[filtered.length - 1] || '';
          const hasDur = /^\d+:\d{2}(:\d{2})?$/.test(lastDur);
          const duration = hasDur ? lastDur : '3:30';
          const durationSeconds = hasDur ? parseDurationToSeconds(lastDur) : 210;
          if (hasDur) filtered.pop();
          const thumbs = card?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
          const rawThumb = thumbs[thumbs.length - 1]?.url || '';
          const candidate: ParsedMusicTrack = {
            id: normalizedMode === 'youtube' ? `yt_${cardVid}` : `ytm_${cardVid}`,
            youtubeId: cardVid,
            title: cardTitle,
            artist: filtered[0] || 'YouTube Music Artist',
            album: filtered[1] || (normalizedMode === 'youtube' ? 'YouTube' : 'Single'),
            duration,
            durationSeconds,
            thumbnailUrl: upgradeThumbnailUrl(rawThumb, cardVid),
            source: normalizedMode === 'youtube' ? 'youtube_video' : 'youtube_music',
          };
          if (normalizedMode !== 'songs' || isLikelyMusicSongTrack(candidate)) {
            seenIds.add(cardVid);
            results.push(candidate);
            if (results.length >= limit) break;
          }
        }
        const cardContents = card?.contents || [];
        for (const cEntry of cardContents) {
          if (cEntry?.musicResponsiveListItemRenderer) {
            pushParsed(cEntry.musicResponsiveListItemRenderer);
            if (results.length >= limit) break;
          }
        }
        if (results.length >= limit) break;
      }

      const shelfContents = sec?.musicShelfRenderer?.contents || sec?.itemSectionRenderer?.contents || [];
      for (const entry of shelfContents) {
        const item = entry?.musicResponsiveListItemRenderer;
        if (!item) continue;
        pushParsed(item);
        if (results.length >= limit) break;
      }
      if (results.length >= limit) break;
    }

    if (results.length === 0) {
      const fallbackNodes: any[] = [];
      collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', fallbackNodes);
      for (const node of fallbackNodes) {
        pushParsed(node);
        if (results.length >= limit) break;
      }
    }
  };

  if (normalizedMode === 'songs') {
    try {
      await runSearchRequest(true);
    } catch {
      // Fall through
    }
  }

  if (results.length === 0) {
    try {
      await runSearchRequest(false);
    } catch {
      // ignore
    }
  }

  return results.slice(0, limit);
}

let cachedVisitorToken: string | null = null;
let visitorTokenFetchedAt = 0;
let visitorTokenInFlight: Promise<string | null> | null = null;

export function invalidateVisitorToken(): void {
  cachedVisitorToken = null;
  visitorTokenFetchedAt = 0;
}

export async function ensureVisitorToken(forceRefresh = false): Promise<string | null> {
  if (!forceRefresh && cachedVisitorToken && Date.now() - visitorTokenFetchedAt < 30 * 60_000) {
    return cachedVisitorToken;
  }
  if (!forceRefresh && visitorTokenInFlight) {
    return visitorTokenInFlight;
  }

  const task = (async () => {
    try {
      const res = await fetch('https://music.youtube.com/youtubei/v1/visitor_id?prettyPrint=false', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': USER_AGENT,
          'X-YouTube-Client-Name': '67',
          'X-YouTube-Client-Version': '1.20260707.12.00',
          Origin: 'https://music.youtube.com',
        },
        body: JSON.stringify({
          context: {
            client: {
              clientName: 'WEB_REMIX',
              clientVersion: '1.20260707.12.00',
              hl: 'en',
              gl: 'US',
            },
          },
        }),
        signal: AbortSignal.timeout(4500),
      });
      if (res.ok) {
        const json = (await res.json()) as { responseContext?: { visitorData?: string } };
        const vd = json?.responseContext?.visitorData?.trim();
        if (vd) {
          cachedVisitorToken = vd;
          visitorTokenFetchedAt = Date.now();
          return vd;
        }
      }
    } catch {
      // ignore
    }
    return cachedVisitorToken;
  })();

  visitorTokenInFlight = task;
  try {
    return await task;
  } finally {
    if (visitorTokenInFlight === task) {
      visitorTokenInFlight = null;
    }
  }
}

function collectPanelVideoRenderers(
  node: unknown,
  out: ParsedMusicTrack[],
  seenIds: Set<string>
): void {
  if (!node || typeof node !== 'object') return;
  if (Array.isArray(node)) {
    for (const item of node) {
      collectPanelVideoRenderers(item, out, seenIds);
    }
    return;
  }
  const obj = node as Record<string, any>;
  if (obj.playlistPanelVideoRenderer && typeof obj.playlistPanelVideoRenderer === 'object') {
    const r = obj.playlistPanelVideoRenderer;
    const videoId = String(r.videoId || '').trim();
    const title = String(r.title?.runs?.[0]?.text || '').trim();
    if (videoId && title && !seenIds.has(videoId)) {
      const bylineRuns = r.longBylineText?.runs || r.shortBylineText?.runs || [];
      const artist = String(bylineRuns[0]?.text || 'YouTube Music').trim();
      const rawAlbum = String(bylineRuns[2]?.text || '').trim();
      const album = rawAlbum && !/^\d{4}$/.test(rawAlbum) ? rawAlbum : 'Up Next';
      const rawDurRuns = Array.isArray(r.lengthText?.runs)
        ? r.lengthText.runs.map((part: { text?: string }) => part?.text || '').join('').trim()
        : '';
      const rawDurSimple = String(r.lengthText?.simpleText || '').trim();
      const durationText = rawDurRuns || rawDurSimple || '3:30';
      const durationSeconds = parseDurationToSeconds(durationText);
      const thumbs = Array.isArray(r.thumbnail?.thumbnails) ? r.thumbnail.thumbnails : [];
      const rawThumb = String(thumbs[thumbs.length - 1]?.url || '');
      seenIds.add(videoId);
      out.push({
        id: `ytm_${videoId}`,
        youtubeId: videoId,
        title,
        artist,
        album,
        duration: durationText,
        durationSeconds,
        thumbnailUrl: upgradeThumbnailUrl(rawThumb, videoId),
        source: 'youtube_music',
      });
    }
    return;
  }
  for (const val of Object.values(obj)) {
    collectPanelVideoRenderers(val, out, seenIds);
  }
}

const suggestionsCache = new BoundedLruCache<string, ParsedMusicTrack[]>(100, 15 * 60_000);
const suggestionsInFlight = new Map<string, Promise<ParsedMusicTrack[]>>();

export async function fetchUpNextSuggestions(
  videoId: string,
  fallbackQuery?: string,
  options: {
    targetCount?: number;
    artist?: string;
    title?: string;
    vibe?: string;
    tuner?: string;
    excludeIds?: string[];
  } = {}
): Promise<ParsedMusicTrack[]> {
  const cleanId = videoId.trim();
  const tuner = String(options.tuner || 'all').trim().toLowerCase() || 'all';
  const targetCount = Math.min(Math.max(options.targetCount ?? 20, 6), 30);
  const excludeIds = (options.excludeIds || [])
    .map((id) => String(id || '').trim())
    .filter(Boolean);
  const cacheKey = `${cleanId}::${tuner}::${targetCount}`;

  const finalize = (rawTracks: ParsedMusicTrack[]): ParsedMusicTrack[] =>
    optimizeSuggestionTracks(rawTracks, {
      excludeIds: cleanId ? [cleanId, ...excludeIds] : excludeIds,
      excludeSignatures:
        options.title && options.artist
          ? [normalizeSuggestionKey(options.title, options.artist).signature]
          : undefined,
      seedArtist: options.artist,
      tuner,
      targetCount,
    });

  if (cleanId && targetCount <= 20) {
    const cached = suggestionsCache.get(cacheKey);
    if (cached && cached.length > 0) {
      const filteredCached = finalize(cached);
      if (filteredCached.length >= Math.min(6, targetCount)) {
        return filteredCached;
      }
    }
  }

  const inFlightKey = `${cacheKey}::${(fallbackQuery || '').trim().toLowerCase()}::${(options.artist || '').trim().toLowerCase()}::${(options.title || '').trim().toLowerCase()}`;
  const existing = cleanId ? suggestionsInFlight.get(inFlightKey) : undefined;
  if (existing) {
    const res = await existing;
    return excludeIds.length > 0 ? finalize(res) : res;
  }

  const run = async (): Promise<ParsedMusicTrack[]> => {
    const rawCandidates: ParsedMusicTrack[] = [];
    const rawSeenIds = new Set<string>(cleanId ? [cleanId] : []);

    if (
      tuner !== 'chill' &&
      tuner !== 'upbeat' &&
      tuner !== 'deep_cuts' &&
      cleanId &&
      !cleanId.startsWith('local_') &&
      !cleanId.startsWith('uploaded_') &&
      !cleanId.startsWith('seed_')
    ) {
      const visitorToken = await ensureVisitorToken();
      try {
        const res = await fetch('https://music.youtube.com/youtubei/v1/next?prettyPrint=false', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': USER_AGENT,
            'X-YouTube-Client-Name': '67',
            'X-YouTube-Client-Version': '1.20260707.12.00',
            Origin: 'https://music.youtube.com',
            Referer: 'https://music.youtube.com/',
            ...(visitorToken ? { 'X-Goog-Visitor-Id': visitorToken } : {}),
          },
          body: JSON.stringify({
            context: {
              client: {
                clientName: 'WEB_REMIX',
                clientVersion: '1.20260707.12.00',
                hl: 'en',
                gl: 'US',
                ...(visitorToken ? { visitorData: visitorToken } : {}),
              },
            },
            videoId: cleanId,
            playlistId: `RDAMVM${cleanId}`,
            isAudioOnly: true,
            enablePersistentPlaylistPanel: true,
          }),
          signal: AbortSignal.timeout(6000),
        });

        if (res.ok) {
          const data = await res.json();
          const rawPanelTracks: ParsedMusicTrack[] = [];
          collectPanelVideoRenderers(data, rawPanelTracks, new Set(cleanId ? [cleanId] : []));
          for (const item of rawPanelTracks) {
            if (!rawSeenIds.has(item.youtubeId)) {
              rawSeenIds.add(item.youtubeId);
              rawCandidates.push(item);
            }
          }
        }
      } catch {
        // Fall through to enrichment
      }
    }

    let optimized = optimizeSuggestionTracks(rawCandidates, {
      excludeIds: cleanId ? [cleanId] : [],
      excludeSignatures:
        options.title && options.artist
          ? [normalizeSuggestionKey(options.title, options.artist).signature]
          : undefined,
      seedArtist: options.artist,
      tuner,
      targetCount: Math.max(targetCount, 20),
    });

    if (optimized.length < Math.min(tuner === 'all' ? 12 : targetCount, targetCount)) {
      const tunerQueries =
        tuner === 'familiar'
          ? [options.artist ? `${options.artist} top hits best songs` : '']
          : tuner === 'discover'
            ? [
                options.artist ? `artists similar to ${options.artist} songs` : '',
                options.title ? `${options.title} indie mix` : '',
              ]
            : tuner === 'deep_cuts'
              ? [options.artist ? `${options.artist} unplugged acoustic b-side live` : '']
              : tuner === 'chill'
                ? [options.artist ? `${options.artist} chill acoustic lofi mix` : 'chill acoustic lofi beats']
                : tuner === 'upbeat'
                  ? [
                      options.artist
                        ? `${options.artist} upbeat dance party remix`
                        : 'upbeat high energy pop dance hits',
                    ]
                  : [];
      const queryCandidates = [
        ...tunerQueries,
        options.artist && options.title ? `${options.artist} ${options.title} similar songs` : '',
        options.artist ? `${options.artist} mix songs` : '',
        fallbackQuery ? fallbackQuery.trim() : '',
        options.vibe && options.vibe !== 'Top hits' ? `${options.vibe} music mix` : '',
        'top trending songs mix',
      ].filter((q, idx, arr) => q.length >= 2 && arr.indexOf(q) === idx);

      for (const q of queryCandidates) {
        if (optimized.length >= Math.max(targetCount, 20)) break;
        try {
          const found = await searchYouTubeMusic(q, 18, 'songs');
          for (const item of found) {
            if (!rawSeenIds.has(item.youtubeId)) {
              rawSeenIds.add(item.youtubeId);
              rawCandidates.push(item);
            }
          }
          optimized = optimizeSuggestionTracks(rawCandidates, {
            excludeIds: cleanId ? [cleanId] : [],
            excludeSignatures:
              options.title && options.artist
                ? [normalizeSuggestionKey(options.title, options.artist).signature]
                : undefined,
            seedArtist: options.artist,
            tuner,
            targetCount: Math.max(targetCount, 20),
          });
        } catch {
          // Ignore
        }
      }
    }

    if (optimized.length > 0 && cleanId && !cleanId.startsWith('seed_')) {
      suggestionsCache.set(cacheKey, optimized);
    }
    return finalize(rawCandidates);
  };

  if (!cleanId) return run();
  const task = run();
  suggestionsInFlight.set(inFlightKey, task);
  try {
    return await task;
  } finally {
    suggestionsInFlight.delete(inFlightKey);
  }
}

function getDefaultSpotifyEnv(): SpotifyEnvConfig {
  const proc = (
    globalThis as { process?: { env?: Record<string, string | undefined> } }
  ).process;
  if (proc?.env) {
    return {
      clientId: proc.env.SPOTIFY_CLIENT_ID,
      clientSecret: proc.env.SPOTIFY_CLIENT_SECRET,
    };
  }
  return {};
}

export function isSpotifyApiConfigured(env?: SpotifyEnvConfig): boolean {
  const resolved = env || getDefaultSpotifyEnv();
  return Boolean(resolved.clientId?.trim() && resolved.clientSecret?.trim());
}

function encodeBase64(input: string): string {
  const bytes = new TextEncoder().encode(input);
  let binary = '';
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

let spotifyTokenCache: { key: string; token: string; expiresAt: number } | null = null;

async function getSpotifyClientToken(env: SpotifyEnvConfig): Promise<string | null> {
  const clientId = env.clientId?.trim() || '';
  const clientSecret = env.clientSecret?.trim() || '';
  if (!clientId || !clientSecret) return null;
  const cacheKey = `${clientId.slice(0, 6)}:${clientId.length}`;
  if (
    spotifyTokenCache &&
    spotifyTokenCache.key === cacheKey &&
    Date.now() < spotifyTokenCache.expiresAt - 30_000
  ) {
    return spotifyTokenCache.token;
  }

  try {
    const basic = encodeBase64(`${clientId}:${clientSecret}`);
    const res = await fetch('https://accounts.spotify.com/api/token', {
      method: 'POST',
      headers: {
        Authorization: `Basic ${basic}`,
        'Content-Type': 'application/x-www-form-urlencoded',
      },
      body: 'grant_type=client_credentials',
      signal: AbortSignal.timeout(5000),
    });
    if (!res.ok) return null;
    const data = (await res.json()) as { access_token?: string; expires_in?: number };
    const token = String(data?.access_token || '').trim();
    if (!token) return null;
    const expiresInSec = Number(data?.expires_in) || 3600;
    spotifyTokenCache = {
      key: cacheKey,
      token,
      expiresAt: Date.now() + expiresInSec * 1000,
    };
    return token;
  } catch {
    return null;
  }
}

interface SpotifyEditorialPlaylist {
  id: string;
  label: string;
  tags: string[];
}

// Verified public Spotify editorial playlists accessible via official open.spotify.com/embed/playlist/<id>
const SPOTIFY_EDITORIAL_PLAYLISTS: SpotifyEditorialPlaylist[] = [
  { id: '37i9dQZF1DX0XUfTFmNBRM', label: 'Hot Hits Hindi', tags: ['hindi', 'bollywood', 'arijit', 'pritam', 'shreya', 'sonu', 'kesariya', 'dilwale', 'rom', 'india', 'desh', 'tum', 'pyaar'] },
  { id: '37i9dQZF1DWXVJK4aT7pmk', label: 'Hot Hits Punjabi', tags: ['punjabi', 'diljit', 'ap dhillon', 'karan aujla', 'sidhu', 'shubh', 'bhangra', 'talwiinder'] },
  { id: '37i9dQZF1DX4WYpdgoIcn6', label: 'Chill Hits', tags: ['chill', 'calm', 'relax', 'acoustic', 'sleep', 'night', 'ambient', 'soft'] },
  { id: '37i9dQZF1DWWQRwui0ExPn', label: 'lofi beats', tags: ['lofi', 'lo-fi', 'study', 'focus', 'beats', 'instrumental'] },
  { id: '37i9dQZF1DWUa8ZRTfalHk', label: 'Pop Rising', tags: ['upbeat', 'party', 'dance', 'workout', 'gym', 'pop', 'energy', 'remix'] },
  { id: '37i9dQZF1DX5Ejj0EkURtP', label: 'All Out 2010s', tags: ['2010s', 'throwback', 'classic', 'retro', 'nostalgia', 'old'] },
  { id: '37i9dQZF1DXcBWIGoYBM5M', label: 'Today’s Top Hits', tags: ['global', 'hits', 'top', 'trending', 'all'] },
  { id: '37i9dQZEVXbMDoHDwVN2tF', label: 'Top 50 - Global', tags: ['global', 'chart', 'top', 'popular', 'all'] },
];

export function selectSpotifyEditorialPlaylists(context: {
  q?: string;
  artist?: string;
  title?: string;
  vibe?: string;
  tuner?: string;
}): SpotifyEditorialPlaylist[] {
  const haystack = `${context.q || ''} ${context.artist || ''} ${context.title || ''} ${context.vibe || ''} ${context.tuner || ''}`
    .toLowerCase()
    .trim();

  const scored = SPOTIFY_EDITORIAL_PLAYLISTS.map((pl) => {
    let score = 0;
    if (haystack) {
      for (const tag of pl.tags) {
        if (tag !== 'all' && haystack.includes(tag)) {
          score += tag.length >= 5 ? 3 : 2;
        }
      }
    }
    return { pl, score };
  });

  scored.sort((a, b) => b.score - a.score);
  const topMatched = scored.filter((s) => s.score > 0).map((s) => s.pl);
  if (topMatched.length >= 2) return topMatched.slice(0, 2);
  if (topMatched.length === 1) {
    const fallback = SPOTIFY_EDITORIAL_PLAYLISTS.find((p) => p.id !== topMatched[0].id && p.id === '37i9dQZF1DXcBWIGoYBM5M');
    return fallback ? [topMatched[0], fallback] : [topMatched[0]];
  }
  return [
    SPOTIFY_EDITORIAL_PLAYLISTS.find((p) => p.id === '37i9dQZF1DXcBWIGoYBM5M')!,
    SPOTIFY_EDITORIAL_PLAYLISTS.find((p) => p.id === '37i9dQZEVXbMDoHDwVN2tF')!,
  ];
}

function formatDurationMs(ms: number): { duration: string; durationSeconds: number } {
  const sec = Math.max(0, Math.round((Number(ms) || 210_000) / 1000));
  const mins = Math.floor(sec / 60);
  const rem = sec % 60;
  return {
    duration: `${mins}:${rem.toString().padStart(2, '0')}`,
    durationSeconds: sec,
  };
}

const spotifyEmbedCache = new BoundedLruCache<
  string,
  { name: string; coverUrl: string; tracks: ParsedMusicTrack[] }
>(16, 30 * 60_000);
const spotifyEmbedInFlight = new Map<
  string,
  Promise<{ name: string; coverUrl: string; tracks: ParsedMusicTrack[] } | null>
>();

export function clearSpotifyCaches(): void {
  spotifyEmbedCache.clear();
  spotifyEmbedInFlight.clear();
  spotifyTokenCache = null;
}

async function fetchSpotifyPublicEmbedPlaylist(
  playlistId: string,
  fallbackLabel: string
): Promise<{ name: string; coverUrl: string; tracks: ParsedMusicTrack[] } | null> {
  const cached = spotifyEmbedCache.get(playlistId);
  if (cached && cached.tracks.length > 0) return cached;

  const existing = spotifyEmbedInFlight.get(playlistId);
  if (existing) return existing;

  const task = (async () => {
    try {
      const res = await fetch(`https://open.spotify.com/embed/playlist/${encodeURIComponent(playlistId)}`, {
        headers: {
          'User-Agent': USER_AGENT,
          Accept: 'text/html,application/xhtml+xml',
        },
        signal: AbortSignal.timeout(6500),
      });
      if (!res.ok) return null;
      const html = await res.text();
      const nextMatch = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/i);
      if (!nextMatch) return null;
      const nextJson = JSON.parse(nextMatch[1]);
      const entity = nextJson?.props?.pageProps?.state?.data?.entity;
      const name = String(entity?.name || fallbackLabel).trim();
      const coverUrl = String(
        entity?.visualIdentity?.image?.[0]?.url ||
          entity?.coverArt?.sources?.[0]?.url ||
          ''
      ).trim();
      const rawList = Array.isArray(entity?.trackList) ? entity.trackList : [];
      const tracks: ParsedMusicTrack[] = [];

      for (const item of rawList) {
        const title = String(item?.title || '').trim();
        const artist = String(item?.subtitle || '').replace(/\u00A0/g, ' ').trim();
        if (!title) continue;
        const uri = String(item?.uri || '').trim();
        const idMatch = uri.match(/spotify:track:([A-Za-z0-9]+)/);
        const spotifyId = idMatch ? idMatch[1] : String(item?.uid || '').trim();
        const { duration, durationSeconds } = formatDurationMs(Number(item?.duration) || 210_000);
        tracks.push({
          id: spotifyId ? `sp_${spotifyId}` : `sp_${tracks.length}`,
          youtubeId: '',
          title,
          artist: artist || 'Spotify Artist',
          album: name,
          duration,
          durationSeconds,
          thumbnailUrl: coverUrl,
          source: 'spotify_embed',
          isSpotify: true,
          spotifyId: spotifyId || undefined,
          spotifyUri: uri || undefined,
          spotifyUrl: spotifyId ? `https://open.spotify.com/track/${spotifyId}` : undefined,
          spotifyPlaylist: name,
        });
      }

      if (tracks.length === 0) return null;
      const payload = { name, coverUrl, tracks };
      spotifyEmbedCache.set(playlistId, payload);
      return payload;
    } catch {
      return null;
    }
  })();

  spotifyEmbedInFlight.set(playlistId, task);
  try {
    return await task;
  } finally {
    spotifyEmbedInFlight.delete(playlistId);
  }
}

async function resolvePlayableYoutubeMatches(
  tracks: ParsedMusicTrack[],
  maxResolve = 6
): Promise<ParsedMusicTrack[]> {
  if (tracks.length === 0 || maxResolve <= 0) return tracks;
  const out = [...tracks];
  const targets = out.slice(0, Math.min(maxResolve, out.length));

  // Resolve top Spotify picks in parallel so desktop/Worker endpoints respond quickly (~1.5-2.5s)
  await Promise.all(
    targets.map(async (track, idx) => {
      if (track.youtubeId) return;
      try {
        const matches = await Promise.race([
          searchYouTubeMusic(`${track.title} ${track.artist}`.trim(), 2, 'songs'),
          new Promise<ParsedMusicTrack[]>((resolve) => setTimeout(() => resolve([]), 4500)),
        ]);
        const best = matches[0];
        if (best?.youtubeId) {
          out[idx] = {
            ...track,
            youtubeId: best.youtubeId,
            thumbnailUrl: best.thumbnailUrl || track.thumbnailUrl,
            duration: best.duration || track.duration,
            durationSeconds: best.durationSeconds || track.durationSeconds,
          };
        }
      } catch {
        // Keep Spotify track metadata even if YouTube match lookup times out
      }
    })
  );
  return out;
}

export interface SpotifySuggestionsResult {
  spotifyConfigured: boolean;
  spotifyMode: SpotifyMode;
  spotifyPlaylist?: string;
  tracks: ParsedMusicTrack[];
}

export async function fetchSpotifySuggestions(params: {
  q?: string;
  artist?: string;
  title?: string;
  vibe?: string;
  tuner?: string;
  excludeIds?: string[];
  targetCount?: number;
  resolvePlayableCount?: number;
  spotifyEnv?: SpotifyEnvConfig;
}): Promise<SpotifySuggestionsResult> {
  const env = params.spotifyEnv || getDefaultSpotifyEnv();
  const configured = isSpotifyApiConfigured(env);
  const targetCount = Math.min(Math.max(params.targetCount ?? 12, 4), 25);
  const seedQuery = `${params.artist || ''} ${params.title || ''} ${params.q || ''} ${params.vibe && params.vibe !== 'Top hits' ? params.vibe : ''}`.trim();

  // Tier 1: Official Spotify Web API when SPOTIFY_CLIENT_ID & SPOTIFY_CLIENT_SECRET are configured
  if (configured) {
    try {
      const token = await getSpotifyClientToken(env);
      if (token) {
        const searchQ = seedQuery || 'top hits';
        const apiUrl = `https://api.spotify.com/v1/search?q=${encodeURIComponent(searchQ)}&type=track&limit=${Math.min(targetCount * 2, 30)}`;
        const res = await fetch(apiUrl, {
          headers: { Authorization: `Bearer ${token}` },
          signal: AbortSignal.timeout(5500),
        });
        if (res.ok) {
          const data = (await res.json()) as any;
          const items = Array.isArray(data?.tracks?.items) ? data.tracks.items : [];
          const mapped: ParsedMusicTrack[] = [];
          for (const item of items) {
            const title = String(item?.name || '').trim();
            const spotifyId = String(item?.id || '').trim();
            if (!title || !spotifyId) continue;
            const artist = Array.isArray(item?.artists)
              ? item.artists.map((a: any) => a?.name).filter(Boolean).join(', ')
              : 'Spotify Artist';
            const images = Array.isArray(item?.album?.images) ? item.album.images : [];
            const cover = String(images[0]?.url || images[images.length - 1]?.url || '');
            const { duration, durationSeconds } = formatDurationMs(Number(item?.duration_ms) || 210_000);
            mapped.push({
              id: `sp_${spotifyId}`,
              youtubeId: '',
              title,
              artist: artist || 'Spotify Artist',
              album: String(item?.album?.name || 'Spotify'),
              duration,
              durationSeconds,
              thumbnailUrl: cover,
              source: 'spotify_api',
              isSpotify: true,
              spotifyId,
              spotifyUri: String(item?.uri || `spotify:track:${spotifyId}`),
              spotifyUrl: String(item?.external_urls?.spotify || `https://open.spotify.com/track/${spotifyId}`),
            });
          }

          const optimized = optimizeSuggestionTracks(mapped, {
            excludeIds: params.excludeIds,
            excludeSignatures:
              params.title && params.artist
                ? [normalizeSuggestionKey(params.title, params.artist).signature]
                : undefined,
            seedArtist: params.artist,
            tuner: params.tuner,
            targetCount,
          });
          if (optimized.length > 0) {
            const withPlayable = await resolvePlayableYoutubeMatches(
              optimized,
              params.resolvePlayableCount ?? 4
            );
            return {
              spotifyConfigured: true,
              spotifyMode: 'api',
              tracks: withPlayable,
            };
          }
        }
      }
    } catch {
      // Fall through cleanly to Tier 2 public embed playlists
    }
  }

  // Tier 2: Official public Spotify editorial embed playlists (HTTP 200, no login/bypass)
  const selectedPlaylists = selectSpotifyEditorialPlaylists({
    q: params.q,
    artist: params.artist,
    title: params.title,
    vibe: params.vibe,
    tuner: params.tuner,
  });

  const fetched = await Promise.all(
    selectedPlaylists.map((pl) => fetchSpotifyPublicEmbedPlaylist(pl.id, pl.label))
  );
  const validPlaylists = fetched.filter((p): p is NonNullable<typeof p> => Boolean(p && p.tracks.length > 0));
  if (validPlaylists.length === 0) {
    return {
      spotifyConfigured: configured,
      spotifyMode: 'none',
      tracks: [],
    };
  }

  const combined = validPlaylists.flatMap((p) => p.tracks);
  const seedTokens = seedQuery
    .toLowerCase()
    .split(/[^a-z0-9]+/)
    .filter((t) => t.length >= 3);

  const ranked =
    seedTokens.length > 0
      ? [...combined].sort((a, b) => {
          const hayA = `${a.title} ${a.artist}`.toLowerCase();
          const hayB = `${b.title} ${b.artist}`.toLowerCase();
          const scoreA = seedTokens.reduce((acc, tok) => acc + (hayA.includes(tok) ? 1 : 0), 0);
          const scoreB = seedTokens.reduce((acc, tok) => acc + (hayB.includes(tok) ? 1 : 0), 0);
          return scoreB - scoreA;
        })
      : combined;

  const optimized = optimizeSuggestionTracks(ranked, {
    excludeIds: params.excludeIds,
    excludeSignatures:
      params.title && params.artist
        ? [normalizeSuggestionKey(params.title, params.artist).signature]
        : undefined,
    seedArtist: params.artist,
    tuner: params.tuner,
    targetCount,
  });

  if (optimized.length === 0) {
    return {
      spotifyConfigured: configured,
      spotifyMode: 'none',
      tracks: [],
    };
  }

  const withPlayable = await resolvePlayableYoutubeMatches(
    optimized,
    params.resolvePlayableCount ?? 4
  );
  return {
    spotifyConfigured: configured,
    spotifyMode: 'public_embed',
    spotifyPlaylist: validPlaylists.map((p) => p.name).join(' · '),
    tracks: withPlayable,
  };
}

export async function fetchSuggestionsBundle(params: {
  videoId?: string;
  q?: string;
  artist?: string;
  title?: string;
  vibe?: string;
  tuner?: string;
  mode?: string;
  source?: string;
  excludeIds?: string[];
  limit?: number;
  spotifyEnv?: SpotifyEnvConfig;
}): Promise<SuggestionsBundle> {
  const source = normalizeSuggestionSource(params.source);
  const cleanId = String(params.videoId || '').trim();
  const targetCount = Math.min(Math.max(params.limit ?? (params.mode === 'radio' ? 24 : 20), 6), 30);
  const excludeIds = (params.excludeIds || [])
    .map((id) => String(id || '').trim())
    .filter(Boolean);
  const spotifyConfigured = isSpotifyApiConfigured(params.spotifyEnv);

  if (source === 'ytm') {
    const tracks = await fetchUpNextSuggestions(cleanId || `seed_${Date.now()}`, params.q || '', {
      targetCount,
      artist: params.artist,
      title: params.title,
      vibe: params.vibe,
      tuner: params.tuner,
      excludeIds,
    });
    return {
      videoId: cleanId || undefined,
      source,
      resolvedSource: 'youtube_music',
      spotifyConfigured,
      spotifyMode: 'none',
      tracks,
      spotifyTracks: [],
    };
  }

  if (source === 'spotify') {
    const sp = await fetchSpotifySuggestions({
      q: params.q,
      artist: params.artist,
      title: params.title,
      vibe: params.vibe,
      tuner: params.tuner,
      excludeIds,
      targetCount,
      resolvePlayableCount: Math.min(targetCount, 6),
      spotifyEnv: params.spotifyEnv,
    });
    if (sp.tracks.length > 0) {
      return {
        videoId: cleanId || undefined,
        source,
        resolvedSource: sp.spotifyMode === 'api' ? 'spotify_api' : 'spotify_embed',
        spotifyConfigured: sp.spotifyConfigured,
        spotifyMode: sp.spotifyMode,
        spotifyPlaylist: sp.spotifyPlaylist,
        tracks: sp.tracks,
        spotifyTracks: sp.tracks,
      };
    }

    // Honest fallback to YouTube Music (NEVER labeled as Spotify!)
    const fallbackTracks = await fetchUpNextSuggestions(
      cleanId || `seed_${Date.now()}`,
      params.q || `${params.artist || ''} ${params.title || ''}`.trim(),
      {
        targetCount,
        artist: params.artist,
        title: params.title,
        vibe: params.vibe,
        tuner: params.tuner,
        excludeIds,
      }
    );
    return {
      videoId: cleanId || undefined,
      source,
      resolvedSource: 'youtube_music',
      spotifyConfigured: sp.spotifyConfigured,
      spotifyMode: 'none',
      tracks: fallbackTracks,
      spotifyTracks: [],
    };
  }

  // source === 'auto': fetch optimized YouTube Music + Spotify suggestions in parallel
  const [ytmTracks, sp] = await Promise.all([
    fetchUpNextSuggestions(
      cleanId || `seed_${Date.now()}`,
      params.q || `${params.artist || ''} ${params.title || ''}`.trim(),
      {
        targetCount,
        artist: params.artist,
        title: params.title,
        vibe: params.vibe,
        tuner: params.tuner,
        excludeIds,
      }
    ),
    fetchSpotifySuggestions({
      q: params.q,
      artist: params.artist,
      title: params.title,
      vibe: params.vibe,
      tuner: params.tuner,
      excludeIds,
      targetCount: Math.min(targetCount, 12),
      resolvePlayableCount: 4,
      spotifyEnv: params.spotifyEnv,
    }),
  ]);

  const resolvedSource: SuggestionsBundle['resolvedSource'] =
    sp.tracks.length > 0 && ytmTracks.length > 0
      ? 'mixed'
      : sp.tracks.length > 0
        ? sp.spotifyMode === 'api'
          ? 'spotify_api'
          : 'spotify_embed'
        : 'youtube_music';

  return {
    videoId: cleanId || undefined,
    source,
    resolvedSource,
    spotifyConfigured: sp.spotifyConfigured,
    spotifyMode: sp.spotifyMode,
    spotifyPlaylist: sp.spotifyPlaylist,
    tracks: ytmTracks.length > 0 ? ytmTracks : sp.tracks,
    spotifyTracks: sp.tracks,
  };
}

interface CachedStreamRecord {
  entry: ExtractedStreamEntry;
  metaKey: string;
}

const serverStreamCache = new BoundedLruCache<string, CachedStreamRecord>(200, 0);
const streamExtractionInFlight = new Map<string, Promise<ExtractedStreamEntry | null>>();

function buildStreamEntryFromAdaptive(
  cleanId: string,
  data: any,
  source: string,
  userAgent: string,
  preferMp4: boolean
): ExtractedStreamEntry | null {
  const playabilityStatus = String(data?.playabilityStatus?.status || '').toUpperCase();
  if (playabilityStatus && playabilityStatus !== 'OK') {
    return null;
  }

  const adaptive = Array.isArray(data?.streamingData?.adaptiveFormats)
    ? data.streamingData.adaptiveFormats
    : [];
  const restrictedItags = new Set([139, 249, 599, 600]);
  const audioFormats = adaptive
    .filter((f: any) => typeof f?.mimeType === 'string' && f.mimeType.startsWith('audio/'))
    .sort((a: any, b: any) => {
      const aRestricted = restrictedItags.has(Number(a?.itag)) ? 1 : 0;
      const bRestricted = restrictedItags.has(Number(b?.itag)) ? 1 : 0;
      if (aRestricted !== bRestricted) return aRestricted - bRestricted;
      if (preferMp4) {
        const aMp4 = String(a.mimeType).includes('audio/mp4') ? 1 : 0;
        const bMp4 = String(b.mimeType).includes('audio/mp4') ? 1 : 0;
        if (aMp4 !== bMp4) return bMp4 - aMp4;
      }
      return (b.bitrate || 0) - (a.bitrate || 0);
    });

  const hasLoadedCipherOps = cipherDeobfuscator.getOperations().length > 0;

  for (const format of audioFormats) {
    let resolvedUrl: string | null = null;
    let cipherDeobfuscated = false;
    if (typeof format.url === 'string' && format.url.length > 0) {
      resolvedUrl = cipherDeobfuscator.deobfuscateNParameter(format.url);
    } else if (format.signatureCipher || format.cipher) {
      const rawCipher = String(format.signatureCipher || format.cipher);
      const cipherParams = new URLSearchParams(rawCipher);
      const hasEncryptedSig = Boolean(cipherParams.get('s'));
      if (!hasEncryptedSig || hasLoadedCipherOps) {
        const deobfuscated = cipherDeobfuscator.deobfuscateCipherUrl(rawCipher);
        if (deobfuscated && deobfuscated.startsWith('http')) {
          resolvedUrl = deobfuscated;
          cipherDeobfuscated = true;
        }
      }
    }
    if (resolvedUrl) {
      const parsedExpires = parseInt(data.streamingData?.expiresInSeconds || '21600', 10);
      const expiresIn = Number.isFinite(parsedExpires) && parsedExpires > 0 ? parsedExpires : 21600;
      const parsedDuration = parseInt(data.videoDetails?.lengthSeconds || '210', 10);
      const durationSec = Number.isFinite(parsedDuration) && parsedDuration > 0 ? parsedDuration : 210;
      const parsedApprox = format.approxDurationMs ? parseInt(format.approxDurationMs, 10) : NaN;
      const approxDurationMs =
        Number.isFinite(parsedApprox) && parsedApprox > 0 ? parsedApprox : durationSec * 1000;
      const rawLoudness =
        data?.playerConfig?.audioConfig?.loudnessDb ??
        data?.playerConfig?.audioConfig?.perceptualLoudnessDb ??
        format?.loudnessDb;
      const loudnessDb =
        typeof rawLoudness === 'number' && Number.isFinite(rawLoudness)
          ? rawLoudness
          : undefined;
      return {
        videoId: cleanId,
        url: resolvedUrl,
        mimeType: format.mimeType || 'audio/mp4; codecs="mp4a.40.2"',
        bitrate: format.bitrate || 128000,
        audioQuality: format.audioQuality || 'AUDIO_QUALITY_MEDIUM',
        itag: format.itag,
        contentLength: format.contentLength ? String(format.contentLength) : undefined,
        approxDurationMs,
        loudnessDb,
        source,
        isSigned: true,
        cipherDeobfuscated,
        userAgent,
        expiresAt: Date.now() + expiresIn * 1000,
      };
    }
  }
  return null;
}

export async function extractBestAudioStream(
  cleanId: string,
  forceRefresh = false,
  options: ExtractStreamOptions = {}
): Promise<ExtractedStreamEntry | null> {
  const excluded = new Set(
    (options.excludeSources || []).map((s) => String(s || '').trim()).filter(Boolean)
  );
  const normTitle = (options.title || '').trim().toLowerCase();
  const normArtist = (options.artist || '').trim().toLowerCase();
  const requestedMetaKey = normTitle || normArtist ? `${normTitle}::${normArtist}` : '';
  if (!forceRefresh) {
    const cachedRecord = serverStreamCache.get(cleanId);
    const cached = cachedRecord?.entry;
    const saavnMetaMismatch =
      cached?.source === 'saavn_adfree_320' &&
      requestedMetaKey !== '' &&
      cachedRecord?.metaKey !== requestedMetaKey;
    if (
      cached &&
      cached.url &&
      !excluded.has(cached.source) &&
      !saavnMetaMismatch &&
      Date.now() < cached.expiresAt - 60_000
    ) {
      return cached;
    }
  } else {
    const cachedRecord = serverStreamCache.get(cleanId);
    if (!cachedRecord || excluded.size === 0 || excluded.has(cachedRecord.entry.source)) {
      serverStreamCache.delete(cleanId);
    }
  }

  const excludedKey = [...excluded].sort().join(',');
  const inFlightKey = `${cleanId}::${requestedMetaKey}::${Math.round(options.durationSec || 0)}::${excludedKey}`;
  if (!forceRefresh) {
    const existing = streamExtractionInFlight.get(inFlightKey);
    if (existing) return existing;
  }

  const cacheStream = (entry: ExtractedStreamEntry) => {
    serverStreamCache.set(cleanId, { entry, metaKey: requestedMetaKey });
  };

  const buildSaavnEntry = (saavnMatch: NonNullable<Awaited<ReturnType<typeof resolveAdFreeSaavnStream>>>): ExtractedStreamEntry => ({
    videoId: cleanId,
    url: saavnMatch.url,
    mimeType: saavnMatch.mimeType,
    bitrate: saavnMatch.bitrate,
    audioQuality: saavnMatch.audioQuality,
    contentLength: saavnMatch.contentLength,
    approxDurationMs: saavnMatch.approxDurationMs,
    source: saavnMatch.source,
    isSigned: true,
    cipherDeobfuscated: true,
    directCorsSafe: true,
    userAgent: USER_AGENT,
    expiresAt: Date.now() + 21600 * 1000,
  });

  const runExtraction = async (): Promise<ExtractedStreamEntry | null> => {
    const withSoftCap = async <T>(promise: Promise<T | null>, ms: number): Promise<T | null> => {
      let timer: any;
      try {
        return await Promise.race([
          promise,
          new Promise<null>((resolve) => {
            timer = setTimeout(() => resolve(null), ms);
            if (typeof timer?.unref === 'function') timer.unref();
          }),
        ]);
      } finally {
        if (timer) clearTimeout(timer);
      }
    };

    // Stage 0: When track metadata is available, prefer high-confidence 320kbps ad-free CDN stream
    // with a 7.5s cap so dual-stack DNS/TLS never gets aborted mid-flight into slower fallbacks.
    if (options.title && !excluded.has('saavn_adfree_320')) {
      const strongSaavn = await withSoftCap(
        resolveAdFreeSaavnStream({
          videoId: cleanId,
          title: options.title,
          artist: options.artist,
          durationSec: options.durationSec,
          minScore: 64,
        }).catch(() => null),
        7500
      );
      if (strongSaavn) {
        const entry = buildSaavnEntry(strongSaavn);
        cacheStream(entry);
        return entry;
      }
    }

    if (!cipherDeobfuscator.getPreloadStatus().isPreloaded) {
      await cipherDeobfuscator.preloadPlayerCode().catch(() => {});
    }
    const visitorToken = await withSoftCap(ensureVisitorToken(), 2200);

    const innerTubeProfiles = [
      {
        label: 'innertube_visionos_01',
        endpoint: 'https://music.youtube.com/youtubei/v1/player?prettyPrint=false',
        origin: 'https://music.youtube.com',
        clientName: 'VISIONOS',
        clientVersion: '0.1',
        clientId: '101',
        userAgent:
          'Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15',
        extra: {
          osName: 'VISION_OS',
          osVersion: '1.3',
          deviceMake: 'Apple',
          deviceModel: 'RealityDevice14,1',
          platform: 'MOBILE',
        },
      },
      {
        label: 'innertube_visionos_102',
        endpoint: 'https://music.youtube.com/youtubei/v1/player?prettyPrint=false',
        origin: 'https://music.youtube.com',
        clientName: 'VISIONOS',
        clientVersion: '1.02',
        clientId: '101',
        userAgent:
          'Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15',
        extra: {
          osName: 'visionOS',
          osVersion: '26.5.23O471',
          deviceMake: 'Apple',
          deviceModel: 'RealityDevice17,1',
        },
      },
    ].filter((profile) => !excluded.has(profile.label));

    if (innerTubeProfiles.length > 0) {
      try {
        const fastEntry = await Promise.any(
          innerTubeProfiles.map(async (profile) => {
            const response = await fetch(profile.endpoint, {
              method: 'POST',
              headers: {
                'Content-Type': 'application/json',
                'User-Agent': profile.userAgent,
                'X-Goog-Api-Format-Version': '1',
                'X-YouTube-Client-Name': profile.clientId,
                'X-YouTube-Client-Version': profile.clientVersion,
                Origin: profile.origin,
                Referer: `${profile.origin}/`,
                ...(visitorToken ? { 'X-Goog-Visitor-Id': visitorToken } : {}),
              },
              body: JSON.stringify({
                context: {
                  client: {
                    clientName: profile.clientName,
                    clientVersion: profile.clientVersion,
                    hl: 'en',
                    gl: 'US',
                    ...profile.extra,
                    ...(visitorToken ? { visitorData: visitorToken } : {}),
                  },
                },
                videoId: cleanId,
                contentCheckOk: true,
                racyCheckOk: true,
              }),
              signal: AbortSignal.timeout(4500),
            });
            if (!response.ok) throw new Error(`HTTP ${response.status}`);
            const data = (await response.json()) as any;
            if (
              data?.playabilityStatus?.status === 'LOGIN_REQUIRED' ||
              String(data?.playabilityStatus?.reason || '').toLowerCase().includes('bot')
            ) {
              invalidateVisitorToken();
            }
            const entry = buildStreamEntryFromAdaptive(cleanId, data, profile.label, profile.userAgent, true);
            if (!entry) throw new Error('no_entry');
            return entry;
          })
        );
        if (fastEntry) {
          cacheStream(fastEntry);
          return fastEntry;
        }
      } catch {
        // Fall through to Saavn / IOS / WEB_REMIX / Piped
      }
    }

    // Fallback: Relaxed Saavn 320kbps match (uses YouTube oEmbed if title missing)
    if (!excluded.has('saavn_adfree_320')) {
      const saavnMatch = await withSoftCap(
        resolveAdFreeSaavnStream({
          videoId: cleanId,
          title: options.title,
          artist: options.artist,
          durationSec: options.durationSec,
          minScore: 42,
        }).catch(() => null),
        7500
      );
      if (saavnMatch) {
        const entry = buildSaavnEntry(saavnMatch);
        cacheStream(entry);
        return entry;
      }
    }

    // Native iOS InnerTube client (clean native headers without browser Origin/Referer or WEB_REMIX visitorData)
    if (!excluded.has('innertube_ios')) {
      try {
        const iosUa = 'com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)';
        const response = await fetch('https://www.youtube.com/youtubei/v1/player?prettyPrint=false', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': iosUa,
            'X-Goog-Api-Format-Version': '1',
            'X-YouTube-Client-Name': '5',
            'X-YouTube-Client-Version': '20.10.4',
          },
          body: JSON.stringify({
            context: {
              client: {
                clientName: 'IOS',
                clientVersion: '20.10.4',
                hl: 'en',
                gl: 'US',
                deviceMake: 'Apple',
                deviceModel: 'iPhone16,2',
                osName: 'iPhone',
                osVersion: '18.3.2.22D82',
              },
            },
            videoId: cleanId,
            contentCheckOk: true,
            racyCheckOk: true,
          }),
          signal: AbortSignal.timeout(5000),
        });
        if (response.ok) {
          const data = (await response.json()) as any;
          const entry = buildStreamEntryFromAdaptive(cleanId, data, 'innertube_ios', iosUa, true);
          if (entry) {
            cacheStream(entry);
            return entry;
          }
        }
      } catch {
        // Ignore
      }
    }

    // Fallback: WEB_REMIX
    if (!excluded.has('innertube_player')) {
      try {
        const response = await fetch('https://music.youtube.com/youtubei/v1/player?prettyPrint=false', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'User-Agent': USER_AGENT,
          },
          body: JSON.stringify({
            context: {
              client: {
                clientName: 'WEB_REMIX',
                clientVersion: '1.20240101.01.00',
                hl: 'en',
                gl: 'US',
              },
            },
            videoId: cleanId,
          }),
          signal: AbortSignal.timeout(4500),
        });

        if (response.ok) {
          const data = (await response.json()) as any;
          const entry = buildStreamEntryFromAdaptive(cleanId, data, 'innertube_player', USER_AGENT, false);
          if (entry) {
            cacheStream(entry);
            return entry;
          }
        }
      } catch {
        // Fall through to Piped
      }
    }

    if (!excluded.has('piped_api')) {
      const pipedEndpoints = [
        `https://pipedapi.kavin.rocks/streams/${encodeURIComponent(cleanId)}`,
        `https://pipedapi.adminforge.de/streams/${encodeURIComponent(cleanId)}`,
      ];

      try {
        const pipedEntry = await Promise.any(
          pipedEndpoints.map(async (endpoint) => {
            const r = await fetch(endpoint, { signal: AbortSignal.timeout(2800) });
            if (!r.ok) throw new Error(`HTTP ${r.status}`);
            const json = (await r.json()) as any;
            const audioStreams = json?.audioStreams;
            if (!Array.isArray(audioStreams) || audioStreams.length === 0) throw new Error('empty');
            const bestStream = [...audioStreams].sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0))[0];
            if (!bestStream?.url) throw new Error('no_url');
            const durationSec = typeof json.duration === 'number' && json.duration > 0 ? json.duration : 210;
            return {
              videoId: cleanId,
              url: bestStream.url,
              mimeType: bestStream.mimeType || 'audio/mp4',
              bitrate: bestStream.bitrate || 128000,
              audioQuality: bestStream.quality || 'HIGH',
              itag: bestStream.itag,
              contentLength: bestStream.contentLength ? String(bestStream.contentLength) : undefined,
              approxDurationMs: durationSec * 1000,
              source: 'piped_api',
              isSigned: true,
              cipherDeobfuscated: true,
              userAgent: USER_AGENT,
              expiresAt: Date.now() + 21600 * 1000,
            } satisfies ExtractedStreamEntry;
          })
        );
        if (pipedEntry) {
          cacheStream(pipedEntry);
          return pipedEntry;
        }
      } catch {
        // Public Piped instances unavailable
      }
    }

    return null;
  };

  if (forceRefresh) {
    return runExtraction();
  }

  const task = runExtraction();
  streamExtractionInFlight.set(inFlightKey, task);
  try {
    return await task;
  } finally {
    streamExtractionInFlight.delete(inFlightKey);
  }
}

export function buildBoundedForwardRangeHeader(
  rawRangeHeader: string | undefined,
  contentLength?: string,
  chunkCapBytes = 512 * 1024
): string | undefined {
  const rawRange = String(rawRangeHeader || '').trim();
  if (rawRange.startsWith('bytes=')) {
    const spec = rawRange.slice(6).split(',')[0]?.trim() || '';
    const dashIdx = spec.indexOf('-');
    if (dashIdx !== -1) {
      const startStr = spec.slice(0, dashIdx).trim();
      const endStr = spec.slice(dashIdx + 1).trim();
      const startByte = parseInt(startStr, 10);
      if (Number.isFinite(startByte) && startByte >= 0) {
        const requestedEnd = endStr ? parseInt(endStr, 10) : NaN;
        const totalKnown = contentLength ? parseInt(contentLength, 10) : NaN;
        let cappedEnd = Number.isFinite(requestedEnd)
          ? Math.min(requestedEnd, startByte + chunkCapBytes - 1)
          : startByte + chunkCapBytes - 1;
        if (Number.isFinite(totalKnown) && totalKnown > 0) {
          cappedEnd = Math.min(cappedEnd, totalKnown - 1);
        }
        if (cappedEnd >= startByte) {
          return `bytes=${startByte}-${cappedEnd}`;
        }
      }
    }
    return undefined;
  }

  if (contentLength) {
    const totalKnown = parseInt(contentLength, 10);
    if (Number.isFinite(totalKnown) && totalKnown > chunkCapBytes) {
      return `bytes=0-${chunkCapBytes - 1}`;
    }
  }
  return undefined;
}

export async function fetchLyricsBundle(params: {
  title: string;
  artist?: string;
  duration?: number;
  videoId?: string;
  provider?: string;
  lang?: string;
}) {
  const rawTitle = params.title.trim();
  const rawArtist = String(params.artist || '').trim();
  const duration = Number(params.duration || 0);
  const providerPref = String(params.provider || 'auto').toLowerCase();
  const videoId = String(params.videoId || '').trim();

  const cleanTitle = rawTitle
    .replace(/\(feat\.[^)]*\)/gi, '')
    .replace(/\(ft\.[^)]*\)/gi, '')
    .replace(/\(from[^)]*\)/gi, '')
    .replace(/\(official[^)]*\)/gi, '')
    .replace(/\[[^\]]*\]/g, '')
    .replace(/\s*-\s*(official|lyric|audio|video).*$/i, '')
    .trim();

  const GENERIC_ARTISTS = new Set([
    'song',
    'video',
    'single',
    'ep',
    'track',
    'album',
    'fm music',
    'fm music artist',
    'youtube music',
    'youtube music artist',
    'unknown artist',
    'various artists',
  ]);

  const cleanArtist = (() => {
    const primary = rawArtist
      .split(/,|&|\bft\.?\b|\bfeat\.?\b/i)[0]
      .replace(/\s*-\s*topic$/i, '')
      .trim();
    return GENERIC_ARTISTS.has(primary.toLowerCase()) ? '' : primary;
  })();

  const parseLrc = (lrcText: string): Array<{ time: number; text: string }> => {
    const lines: Array<{ time: number; text: string }> = [];
    for (const rawLine of lrcText.split(/\r?\n/)) {
      const match = rawLine.match(/^\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]\s*(.*)$/);
      if (!match) continue;
      const mins = parseInt(match[1], 10);
      const secs = parseInt(match[2], 10);
      const msPart = match[3] ? match[3].padEnd(3, '0').slice(0, 3) : '000';
      const time = mins * 60 + secs + parseInt(msPart, 10) / 1000;
      const text = match[4].trim();
      if (text) lines.push({ time, text });
    }
    return lines;
  };

  const pickBestLrclibEntry = (arr: any[]) => {
    const synced = arr.filter(
      (entry: any) => typeof entry?.syncedLyrics === 'string' && entry.syncedLyrics.trim()
    );
    if (synced.length > 0) {
      if (duration > 0) {
        synced.sort((a: any, b: any) => {
          const da = typeof a?.duration === 'number' ? Math.abs(a.duration - duration) : 9999;
          const db = typeof b?.duration === 'number' ? Math.abs(b.duration - duration) : 9999;
          return da - db;
        });
      }
      return synced[0];
    }
    return arr.find(
      (entry: any) => typeof entry?.plainLyrics === 'string' && entry.plainLyrics.trim()
    );
  };

  const toLyricsPayload = (item: any) => {
    if (!item) return null;
    const syncedLines = typeof item?.syncedLyrics === 'string' ? parseLrc(item.syncedLyrics) : [];
    const plainLines =
      typeof item?.plainLyrics === 'string'
        ? item.plainLyrics
            .split(/\r?\n/)
            .map((l: string) => l.trim())
            .filter(Boolean)
        : [];
    if (syncedLines.length === 0 && plainLines.length === 0) return null;
    return {
      found: true,
      provider: syncedLines.length > 0 ? 'LRCLIB (Synced)' : 'LRCLIB',
      syncedLines,
      plainLines: plainLines.length > 0 ? plainLines : syncedLines.map((l) => l.text),
    };
  };

  const tryLrclib = async () => {
    const headers = { 'User-Agent': 'FM-Music-Player/1.0 (https://github.com/fm-music)' };
    const targetTitle = cleanTitle || rawTitle;

    if (cleanArtist) {
      const getAttempts: URLSearchParams[] = [];
      if (duration > 0) {
        getAttempts.push(
          new URLSearchParams({
            track_name: targetTitle,
            artist_name: cleanArtist,
            duration: String(Math.round(duration)),
          })
        );
      }
      getAttempts.push(
        new URLSearchParams({
          track_name: targetTitle,
          artist_name: cleanArtist,
        })
      );

      for (const p of getAttempts) {
        try {
          const r = await fetch(`https://lrclib.net/api/get?${p.toString()}`, {
            headers,
            signal: AbortSignal.timeout(4500),
          });
          if (r.ok) {
            const payload = toLyricsPayload(await r.json());
            if (payload) return payload;
          }
        } catch {
          // continue
        }
      }

      try {
        const sp = new URLSearchParams({
          track_name: targetTitle,
          artist_name: cleanArtist,
        });
        const r = await fetch(`https://lrclib.net/api/search?${sp.toString()}`, {
          headers,
          signal: AbortSignal.timeout(4500),
        });
        if (r.ok) {
          const arr = await r.json();
          if (Array.isArray(arr) && arr.length > 0) {
            const payload = toLyricsPayload(pickBestLrclibEntry(arr));
            if (payload) return payload;
          }
        }
      } catch {
        // continue
      }
    }

    const queries = Array.from(
      new Set([`${targetTitle} ${cleanArtist}`.trim(), targetTitle].filter(Boolean))
    );
    for (const q of queries) {
      try {
        const r = await fetch(`https://lrclib.net/api/search?q=${encodeURIComponent(q)}`, {
          headers,
          signal: AbortSignal.timeout(4500),
        });
        if (r.ok) {
          const arr = await r.json();
          if (Array.isArray(arr) && arr.length > 0) {
            const payload = toLyricsPayload(pickBestLrclibEntry(arr));
            if (payload) return payload;
          }
        }
      } catch {
        // ignore
      }
    }

    return null;
  };

  const tryYouTubeMusicLyrics = async () => {
    if (!videoId || videoId.startsWith('dyn')) return null;
    try {
      const visitorToken = await ensureVisitorToken();
      const headers: Record<string, string> = {
        'Content-Type': 'application/json',
        'User-Agent': USER_AGENT,
        Origin: 'https://music.youtube.com',
        Referer: 'https://music.youtube.com/',
        ...(visitorToken ? { 'X-Goog-Visitor-Id': visitorToken } : {}),
      };
      const ctxBody = {
        context: {
          client: {
            clientName: 'WEB_REMIX',
            clientVersion: '1.20240101.01.00',
            hl: 'en',
            gl: 'IN',
            ...(visitorToken ? { visitorData: visitorToken } : {}),
          },
        },
      };
      const nextRes = await fetch('https://music.youtube.com/youtubei/v1/next?prettyPrint=false', {
        method: 'POST',
        headers,
        body: JSON.stringify({ ...ctxBody, videoId, isAudioOnly: true }),
        signal: AbortSignal.timeout(4500),
      });
      if (!nextRes.ok) return null;
      const nextData = (await nextRes.json()) as any;
      const tabs =
        nextData?.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer
          ?.watchNextTabbedResultsRenderer?.tabs || [];
      let lyricsBrowseId = '';
      for (const tab of tabs) {
        const bid = tab?.tabRenderer?.endpoint?.browseEndpoint?.browseId || '';
        const titleText = String(tab?.tabRenderer?.title || '').toLowerCase();
        if (bid.startsWith('MPLYt') || titleText === 'lyrics') {
          lyricsBrowseId = bid;
          break;
        }
      }
      if (!lyricsBrowseId) return null;

      const browseRes = await fetch('https://music.youtube.com/youtubei/v1/browse?prettyPrint=false', {
        method: 'POST',
        headers,
        body: JSON.stringify({ ...ctxBody, browseId: lyricsBrowseId }),
        signal: AbortSignal.timeout(4500),
      });
      if (!browseRes.ok) return null;
      const browseData = (await browseRes.json()) as any;
      const timedArrays: any[][] = [];
      collectInnerTubeNodes(browseData, 'timedLyricsData', timedArrays);
      for (const items of timedArrays) {
        if (!Array.isArray(items)) continue;
        const syncedLines = items
          .map((item: any) => ({
            time: Number(item?.cueRange?.startTimeMilliseconds || 0) / 1000,
            text: String(item?.lyricLine || '').trim(),
          }))
          .filter((l: any) => l.text && Number.isFinite(l.time));
        if (syncedLines.length > 0) {
          return {
            found: true,
            provider: 'YouTube Music (Synced)',
            syncedLines,
            plainLines: syncedLines.map((l: any) => l.text),
          };
        }
      }

      const descRuns =
        browseData?.contents?.sectionListRenderer?.contents?.[0]?.musicDescriptionShelfRenderer
          ?.description?.runs || [];
      const fullText = descRuns.map((r: any) => r?.text || '').join('').trim();
      const plainLines = fullText
        .split(/\r?\n/)
        .map((l: string) => l.trim())
        .filter(Boolean);
      if (plainLines.length >= 2) {
        return {
          found: true,
          provider: 'YouTube Music Official',
          syncedLines: [],
          plainLines,
        };
      }
    } catch {
      // ignore
    }
    return null;
  };

  const tryNeteaseLyrics = async () => {
    const targetTitle = cleanTitle || rawTitle;
    const q = `${targetTitle} ${cleanArtist}`.trim();
    if (!q) return null;
    try {
      const searchUrl = `https://music.163.com/api/search/get?s=${encodeURIComponent(q)}&type=1&limit=4`;
      const sr = await fetch(searchUrl, {
        headers: {
          'User-Agent': USER_AGENT,
          Referer: 'https://music.163.com/',
        },
        signal: AbortSignal.timeout(4500),
      });
      if (!sr.ok) return null;
      const sData = (await sr.json()) as any;
      const songs: any[] = sData?.result?.songs || [];
      for (const song of songs.slice(0, 3)) {
        const id = song?.id;
        if (!id) continue;
        const lr = await fetch(`https://music.163.com/api/song/lyric?id=${id}&lv=1&tv=-1`, {
          headers: {
            'User-Agent': USER_AGENT,
            Referer: 'https://music.163.com/',
          },
          signal: AbortSignal.timeout(4000),
        });
        if (!lr.ok) continue;
        const lData = (await lr.json()) as any;
        const rawLrc = String(lData?.lrc?.lyric || '').trim();
        if (!rawLrc) continue;
        const syncedLines = parseLrc(rawLrc);
        if (syncedLines.length >= 4) {
          return {
            found: true,
            provider: 'NetEase (Synced)',
            syncedLines,
            plainLines: syncedLines.map((l) => l.text),
          };
        }
        const plainLines = rawLrc
          .replace(/\[[^\]]*\]/g, '')
          .split(/\r?\n/)
          .map((l) => l.trim())
          .filter(Boolean);
        if (plainLines.length >= 4) {
          return {
            found: true,
            provider: 'NetEase',
            syncedLines: [],
            plainLines,
          };
        }
      }
    } catch {
      // ignore
    }
    return null;
  };

  const tryLyrist = async () => {
    const t = cleanTitle || rawTitle;
    if (!t) return null;
    try {
      const pathUrl = cleanArtist
        ? `https://lyrist.vercel.app/api/${encodeURIComponent(t)}/${encodeURIComponent(cleanArtist)}`
        : `https://lyrist.vercel.app/api/${encodeURIComponent(t)}`;
      const r = await fetch(pathUrl, { signal: AbortSignal.timeout(4500) });
      if (r.ok) {
        const data = (await r.json()) as any;
        if (typeof data?.lyrics === 'string' && data.lyrics.trim()) {
          const plainLines = data.lyrics
            .split(/\r?\n/)
            .map((l: string) => l.trim())
            .filter(Boolean);
          if (plainLines.length >= 3) {
            return { found: true, provider: 'Lyrist', syncedLines: [], plainLines };
          }
        }
      }
    } catch {
      // ignore
    }
    return null;
  };

  const tryLyricsOvh = async () => {
    if (!cleanArtist || !(cleanTitle || rawTitle)) return null;
    try {
      const url = `https://api.lyrics.ovh/v1/${encodeURIComponent(cleanArtist)}/${encodeURIComponent(
        cleanTitle || rawTitle
      )}`;
      const r = await fetch(url, { signal: AbortSignal.timeout(4500) });
      if (r.ok) {
        const data = (await r.json()) as any;
        if (typeof data?.lyrics === 'string' && data.lyrics.trim()) {
          const plainLines = data.lyrics
            .split(/\r?\n/)
            .map((l: string) => l.trim())
            .filter(Boolean);
          if (plainLines.length > 0) {
            return { found: true, provider: 'Lyrics.ovh', syncedLines: [], plainLines };
          }
        }
      }
    } catch {
      // ignore
    }
    return null;
  };

  const tryGenius = async () => {
    const q = `${cleanTitle || rawTitle} ${cleanArtist}`.trim();
    if (!q) return null;
    try {
      const sr = await fetch(`https://genius.com/api/search/song?q=${encodeURIComponent(q)}`, {
        headers: { 'User-Agent': USER_AGENT },
        signal: AbortSignal.timeout(4500),
      });
      if (!sr.ok) return null;
      const sJson = (await sr.json()) as any;
      const hit = sJson?.response?.sections?.[0]?.hits?.[0]?.result;
      const songUrl = String(hit?.url || '');
      if (!songUrl.startsWith('https://genius.com/')) return null;

      const pageRes = await fetch(songUrl, {
        headers: { 'User-Agent': USER_AGENT },
        signal: AbortSignal.timeout(5000),
      });
      if (!pageRes.ok) return null;
      const html = await pageRes.text();
      const blocks = extractGeniusLyricsContainers(html);
      if (blocks.length === 0) return null;

      const plainLines = blocks
        .join('\n')
        .replace(/<br\s*\/?>/gi, '\n')
        .replace(/<\/(?:div|p)>/gi, '\n')
        .replace(/<[^>]+>/g, '')
        .replace(/&amp;/g, '&')
        .replace(/&quot;/g, '"')
        .replace(/&#x27;/g, "'")
        .replace(/&#39;/g, "'")
        .replace(/&apos;/g, "'")
        .replace(/&nbsp;/g, ' ')
        .replace(/&lt;/g, '<')
        .replace(/&gt;/g, '>')
        .split(/\r?\n/)
        .map((l) => l.trim())
        .filter(Boolean);

      if (plainLines.length >= 3) {
        return { found: true, provider: 'Genius', syncedLines: [], plainLines };
      }
    } catch {
      // ignore
    }
    return null;
  };

  const langParam = String(params.lang || 'original').toLowerCase();
  const targetLang: LyricsLanguageMode =
    langParam === 'hinglish' || langParam === 'hindi' || langParam === 'english'
      ? langParam
      : 'original';

  const finishWithLanguage = async (basePayload: {
    found: boolean;
    provider: string;
    syncedLines: Array<{ time: number; text: string }>;
    plainLines: string[];
  }) => {
    if (!basePayload.found || targetLang === 'original') {
      return { ...basePayload, language: 'original' };
    }
    const transformed = await transformLyricsLanguage({
      syncedLines: basePayload.syncedLines,
      plainLines: basePayload.plainLines,
      lang: targetLang,
    });
    const langTag =
      targetLang === 'hinglish'
        ? 'Hinglish'
        : targetLang === 'hindi'
          ? 'Hindi'
          : 'English';
    return {
      found: true,
      provider: `${basePayload.provider} • ${langTag}`,
      language: transformed.appliedLang,
      syncedLines: transformed.syncedLines,
      plainLines: transformed.plainLines,
    };
  };

  if (providerPref === 'lyricsovh') {
    const ovh = await tryLyricsOvh();
    if (ovh) return finishWithLanguage(ovh);
    return { found: false, provider: 'Lyrics.ovh', syncedLines: [], plainLines: [] };
  }

  const tryLyricsPlus = async () => {
    const targetTitle = cleanTitle || rawTitle;
    if (!targetTitle) return null;
    try {
      const qs = new URLSearchParams({
        title: targetTitle,
        ...(cleanArtist ? { artist: cleanArtist } : {}),
        ...(duration > 0 ? { duration: String(Math.round(duration)) } : {}),
      });
      const r = await fetch(`https://lyricsplus.binimum.org/v2/lyrics/get?${qs.toString()}`, {
        headers: { 'User-Agent': 'FM-Music-Player/1.0 (https://github.com/fm-music)' },
        signal: AbortSignal.timeout(5500),
      });
      if (!r.ok) return null;
      const data: any = await r.json();
      const rawLines = Array.isArray(data?.lyrics) ? data.lyrics : [];
      if (rawLines.length === 0) return null;
      const syncedLines: Array<{
        time: number;
        text: string;
        words?: Array<{ time: number; endTime: number; text: string }>;
      }> = [];
      const plainLines: string[] = [];
      for (const entry of rawLines) {
        const text = String(entry?.text || '').trim();
        if (!text) continue;
        plainLines.push(text);
        const timeMs = Number(entry?.time);
        if (Number.isFinite(timeMs) && timeMs >= 0) {
          let words: Array<{ time: number; endTime: number; text: string }> | undefined;
          if (Array.isArray(entry?.syllabus) && entry.syllabus.length > 0) {
            const parsedWords = entry.syllabus
              .map((w: any) => {
                const wt = Number(w?.time);
                const wd = Number(w?.duration);
                const wtext = String(w?.text || '');
                if (!wtext.trim() || !Number.isFinite(wt) || wt < 0) return null;
                return {
                  time: wt / 1000,
                  endTime: (wt + (Number.isFinite(wd) && wd > 0 ? wd : 220)) / 1000,
                  text: wtext,
                };
              })
              .filter(Boolean) as Array<{ time: number; endTime: number; text: string }>;
            if (parsedWords.length > 0) {
              words = parsedWords;
            }
          }
          syncedLines.push({
            time: timeMs / 1000,
            text,
            ...(words ? { words } : {}),
          });
        }
      }
      if (syncedLines.length === 0 && plainLines.length === 0) return null;
      syncedLines.sort((a, b) => a.time - b.time);
      const upstream = String(data?.metadata?.source || '').trim();
      const label = upstream
        ? `LyricsPlus (${upstream})`
        : syncedLines.length > 0
          ? 'LyricsPlus (Synced)'
          : 'LyricsPlus';
      return {
        found: true,
        provider: label,
        syncedLines,
        plainLines: plainLines.length > 0 ? plainLines : syncedLines.map((l) => l.text),
      };
    } catch {
      return null;
    }
  };

  const lrc = await tryLrclib();
  if (lrc && lrc.syncedLines.length > 0) return finishWithLanguage(lrc);

  const lyricsPlus = providerPref !== 'lrclib' ? await tryLyricsPlus() : null;
  if (lyricsPlus && lyricsPlus.syncedLines.length > 0) return finishWithLanguage(lyricsPlus);

  const ytm = providerPref !== 'lrclib' ? await tryYouTubeMusicLyrics() : null;
  if (ytm && ytm.syncedLines.length > 0) return finishWithLanguage(ytm);

  const netease = providerPref !== 'lrclib' ? await tryNeteaseLyrics() : null;
  if (netease && netease.syncedLines.length > 0) return finishWithLanguage(netease);

  if (lrc) return finishWithLanguage(lrc);
  if (lyricsPlus) return finishWithLanguage(lyricsPlus);
  if (ytm) return finishWithLanguage(ytm);
  if (netease) return finishWithLanguage(netease);

  if (providerPref !== 'lrclib') {
    const lyrist = await tryLyrist();
    if (lyrist) return finishWithLanguage(lyrist);

    const ovh = await tryLyricsOvh();
    if (ovh) return finishWithLanguage(ovh);

    const genius = await tryGenius();
    if (genius) return finishWithLanguage(genius);
  }

  return { found: false, provider: 'None', syncedLines: [], plainLines: [] };
}

export function isAllowedArtworkUrl(rawUrl: string): { ok: true; url: URL } | { ok: false; status: number; error: string } {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return { ok: false, status: 400, error: 'Invalid URL' };
  }
  if (parsed.protocol !== 'https:') {
    return { ok: false, status: 400, error: 'Only HTTPS URLs allowed' };
  }
  const host = parsed.hostname.toLowerCase();
  const allowed =
    host === 'i.ytimg.com' ||
    host === 'img.youtube.com' ||
    host === 'yt3.ggpht.com' ||
    host.endsWith('.ytimg.com') ||
    host.endsWith('.googleusercontent.com');
  if (!allowed) {
    return { ok: false, status: 403, error: 'Artwork host not allowlisted' };
  }
  return { ok: true, url: parsed };
}

const releaseCatalogCache = new BoundedLruCache<string, ReleaseCatalogPayload>(4, 5 * 60 * 1000);
const releaseCatalogInFlight = new Map<string, Promise<ReleaseCatalogPayload>>();

export async function fetchReleaseCatalog(
  repo = OFFICIAL_GITHUB_REPO,
  fallbackVersion = '1.0.74'
): Promise<ReleaseCatalogPayload> {
  const cached = releaseCatalogCache.get(repo);
  if (cached) return cached;

  const existing = releaseCatalogInFlight.get(repo);
  if (existing) return existing;

  const task = (async (): Promise<ReleaseCatalogPayload> => {
    const fallbackReleasePage = `https://github.com/${repo}/releases/latest`;
    const buildFallbackPayload = (
      tagName = '',
      version = fallbackVersion,
      publishedAt = ''
    ): ReleaseCatalogPayload => ({
      repo,
      tagName: tagName || `v${version}`,
      version,
      publishedAt,
      releasePageUrl: tagName
        ? `https://github.com/${repo}/releases/tag/${tagName}`
        : fallbackReleasePage,
      platforms: {
        android: {
          url: `https://github.com/${repo}/releases/latest/download/FM-Music-latest.apk`,
          fileName: 'FM-Music-latest.apk',
          sizeBytes: 0,
        },
        windows: {
          url: `https://github.com/${repo}/releases/latest/download/FM-Music-Setup-latest.exe`,
          fileName: 'FM-Music-Setup-latest.exe',
          sizeBytes: 0,
        },
        macArm64: {
          dmgUrl: fallbackReleasePage,
          zipUrl: fallbackReleasePage,
          dmgFileName: 'FM-Music-macOS-arm64.dmg',
          sizeBytes: 0,
        },
        macX64: {
          dmgUrl: fallbackReleasePage,
          zipUrl: fallbackReleasePage,
          dmgFileName: 'FM-Music-macOS-x64.dmg',
          sizeBytes: 0,
        },
        ios: {
          url: `https://github.com/${repo}/releases/latest/download/FM-Music-iOS-latest.ipa`,
          fileName: 'FM-Music-iOS-latest.ipa',
          sizeBytes: 0,
        },
      },
    });

    try {
      const ghRes = await fetch(`https://api.github.com/repos/${repo}/releases/latest`, {
        headers: {
          Accept: 'application/vnd.github+json',
          'User-Agent': 'FM-Music-Website/1.0',
        },
        signal: AbortSignal.timeout(5500),
      });

      if (ghRes.ok) {
        const rel: any = await ghRes.json();
        const tag = String(rel?.tag_name || '');
        const version = tag.replace(/^v/i, '').trim() || fallbackVersion;
        const assets: Array<{ name?: string; browser_download_url?: string; size?: number }> =
          Array.isArray(rel?.assets) ? rel.assets : [];

        const findAsset = (pred: (name: string) => boolean) =>
          assets.find((a) => typeof a.name === 'string' && pred(a.name.toLowerCase())) || null;

        const apk =
          findAsset((n) => n === 'fm-music-latest.apk') || findAsset((n) => n.endsWith('.apk'));
        const win =
          findAsset((n) => n === 'fm-music-setup-latest.exe') ||
          findAsset((n) => n.includes('setup') && n.endsWith('.exe'));
        const macArmDmg = findAsset((n) => n.includes('arm64') && n.endsWith('.dmg'));
        const macArmZip = findAsset((n) => n.includes('arm64') && n.endsWith('.zip'));
        const macX64Dmg = findAsset((n) => n.includes('x64') && n.endsWith('.dmg'));
        const macX64Zip = findAsset((n) => n.includes('x64') && n.endsWith('.zip'));
        const ipa =
          findAsset((n) => n === 'fm-music-ios-latest.ipa') || findAsset((n) => n.endsWith('.ipa'));

        const payload: ReleaseCatalogPayload = {
          repo,
          tagName: tag || `v${version}`,
          version,
          publishedAt: String(rel?.published_at || ''),
          releasePageUrl: String(rel?.html_url || fallbackReleasePage),
          platforms: {
            android: {
              url:
                apk?.browser_download_url ||
                `https://github.com/${repo}/releases/latest/download/FM-Music-latest.apk`,
              fileName: apk?.name || 'FM-Music-latest.apk',
              sizeBytes: Number(apk?.size || 0),
            },
            windows: {
              url:
                win?.browser_download_url ||
                `https://github.com/${repo}/releases/latest/download/FM-Music-Setup-latest.exe`,
              fileName: win?.name || 'FM-Music-Setup-latest.exe',
              sizeBytes: Number(win?.size || 0),
            },
            macArm64: {
              dmgUrl:
                macArmDmg?.browser_download_url || String(rel?.html_url || fallbackReleasePage),
              zipUrl:
                macArmZip?.browser_download_url ||
                macArmDmg?.browser_download_url ||
                String(rel?.html_url || fallbackReleasePage),
              dmgFileName: macArmDmg?.name || `FM-Music-macOS-${version}-arm64.dmg`,
              sizeBytes: Number(macArmDmg?.size || macArmZip?.size || 0),
            },
            macX64: {
              dmgUrl: macX64Dmg?.browser_download_url || String(rel?.html_url || fallbackReleasePage),
              zipUrl:
                macX64Zip?.browser_download_url ||
                macX64Dmg?.browser_download_url ||
                String(rel?.html_url || fallbackReleasePage),
              dmgFileName: macX64Dmg?.name || `FM-Music-macOS-${version}-x64.dmg`,
              sizeBytes: Number(macX64Dmg?.size || macX64Zip?.size || 0),
            },
            ios: {
              url:
                ipa?.browser_download_url ||
                `https://github.com/${repo}/releases/latest/download/FM-Music-iOS-latest.ipa`,
              fileName: ipa?.name || 'FM-Music-iOS-latest.ipa',
              sizeBytes: Number(ipa?.size || 0),
            },
          },
        };
        releaseCatalogCache.set(repo, payload);
        return payload;
      }
    } catch {
      // fallback
    }

    try {
      const mRes = await fetch(
        `https://github.com/${repo}/releases/latest/download/update-manifest.json`,
        { signal: AbortSignal.timeout(4500) }
      );
      if (mRes.ok) {
        const mJson: any = await mRes.json();
        const ver = String(mJson?.versionName || fallbackVersion).replace(/^v/i, '').trim();
        const tag = String(mJson?.tagName || `v${ver}`);
        const payload = buildFallbackPayload(tag, ver, String(mJson?.publishedAt || ''));
        releaseCatalogCache.set(repo, payload);
        return payload;
      }
    } catch {}

    return buildFallbackPayload();
  })();

  releaseCatalogInFlight.set(repo, task);
  try {
    return await task;
  } finally {
    releaseCatalogInFlight.delete(repo);
  }
}

export async function checkGitHubAppUpdate(options: {
  rawRepo?: string;
  defaultRepo?: string;
  currentVersion?: string;
  targetPlatform?: string;
}) {
  const defaultRepo = (options.defaultRepo || OFFICIAL_GITHUB_REPO).trim();
  const rawRepo = String(options.rawRepo || defaultRepo).trim() || defaultRepo;
  const currentVersion = String(options.currentVersion || '1.0.0').trim() || '1.0.0';
  const targetPlatform = String(options.targetPlatform || '').trim().toLowerCase();

  const compareVersions = (remote: string, current: string): number => {
    const parse = (v: string) =>
      v
        .trim()
        .replace(/^(win|mac|ios)-/i, '')
        .replace(/^v/i, '')
        .split('-')[0]
        .split('.')
        .map((p) => {
          const m = p.match(/^\d+/);
          return m ? parseInt(m[0], 10) : 0;
        });
    const a = parse(remote);
    const b = parse(current);
    const len = Math.max(a.length, b.length, 3);
    for (let i = 0; i < len; i++) {
      const av = a[i] ?? 0;
      const bv = b[i] ?? 0;
      if (av > bv) return 1;
      if (av < bv) return -1;
    }
    return 0;
  };

  const sanitizedRepo = rawRepo
    .replace(/^https?:\/\/github\.com\//i, '')
    .replace(/^github\.com\//i, '')
    .replace(/\.git$/i, '')
    .replace(/^\/+|\/+$/g, '');
  const cleanRepo = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(sanitizedRepo)
    ? sanitizedRepo
    : defaultRepo;

  const packagesUrl = `https://github.com/${cleanRepo}?tab=packages`;
  const fallbackReleasePage = `https://github.com/${cleanRepo}/releases/latest`;

  if (targetPlatform !== 'windows' && targetPlatform !== 'macos') {
    try {
      const manifestUrl = `https://github.com/${cleanRepo}/releases/latest/download/update-manifest.json`;
      const mRes = await fetch(manifestUrl, {
        headers: {
          Accept: 'application/json',
          'Cache-Control': 'no-cache',
          'User-Agent': 'FM-Music-Updater/1.0',
        },
        signal: AbortSignal.timeout(5500),
      });
      if (mRes.ok) {
        const mJson: any = await mRes.json();
        const latestVersion = String(mJson?.versionName || '')
          .replace(/^win-/i, '')
          .replace(/^v/i, '')
          .trim();
        if (latestVersion) {
          const tagName = String(mJson?.tagName || `v${latestVersion}`);
          return {
            status: 200,
            body: {
              repo: cleanRepo,
              currentVersion,
              latestVersion,
              tagName,
              versionCode: typeof mJson?.versionCode === 'number' ? mJson.versionCode : null,
              updateAvailable: compareVersions(latestVersion, currentVersion) > 0,
              releaseTitle: `FM Music ${tagName}`,
              releaseNotes: String(mJson?.releaseNotes || '').trim(),
              apkDownloadUrl:
                mJson?.apkUrl ||
                `https://github.com/${cleanRepo}/releases/latest/download/FM-Music-latest.apk`,
              releasePageUrl: `https://github.com/${cleanRepo}/releases/tag/${tagName}`,
              packagesUrl,
              sizeBytes: Number(mJson?.sizeBytes || 0),
              publishedAt: String(mJson?.publishedAt || ''),
              mandatory: Boolean(mJson?.mandatory),
            },
          };
        }
      }
    } catch {
      // Fall through cleanly
    }
  }

  try {
    const apiUrl =
      targetPlatform === 'windows' || targetPlatform === 'macos'
        ? `https://api.github.com/repos/${cleanRepo}/releases?per_page=15`
        : `https://api.github.com/repos/${cleanRepo}/releases/latest`;
    const ghRes = await fetch(apiUrl, {
      headers: {
        Accept: 'application/vnd.github+json',
        'Cache-Control': 'no-cache',
        'User-Agent': 'FM-Music-Updater/1.0',
      },
      signal: AbortSignal.timeout(6000),
    });

    if (ghRes.status === 404) {
      return {
        status: 200,
        body: {
          repo: cleanRepo,
          currentVersion,
          latestVersion: currentVersion,
          tagName: '',
          versionCode: null,
          updateAvailable: false,
          releaseTitle: '',
          releaseNotes: '',
          apkDownloadUrl: null,
          releasePageUrl: fallbackReleasePage,
          packagesUrl,
          sizeBytes: 0,
          publishedAt: '',
          mandatory: false,
        },
      };
    }

    if (!ghRes.ok) {
      return { status: 502, body: { error: `Update check failed (HTTP ${ghRes.status})` } };
    }

    const rawPayload: any = await ghRes.json();
    const release: any =
      targetPlatform === 'windows' && Array.isArray(rawPayload)
        ? rawPayload.find((r: any) => {
            if (!r || r.draft) return false;
            const tag = String(r.tag_name || '').toLowerCase();
            const relAssets: Array<{ name?: string }> = Array.isArray(r.assets) ? r.assets : [];
            return (
              tag.startsWith('win-') ||
              relAssets.some((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe'))
            );
          }) || null
        : targetPlatform === 'macos' && Array.isArray(rawPayload)
          ? rawPayload.find((r: any) => {
              if (!r || r.draft) return false;
              const tag = String(r.tag_name || '').toLowerCase();
              const relAssets: Array<{ name?: string }> = Array.isArray(r.assets) ? r.assets : [];
              return (
                tag.startsWith('mac-') ||
                relAssets.some(
                  (a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg')
                )
              );
            }) || null
          : rawPayload;

    if (!release) {
      return {
        status: 200,
        body: {
          repo: cleanRepo,
          currentVersion,
          latestVersion: currentVersion,
          tagName: '',
          versionCode: null,
          updateAvailable: false,
          releaseTitle: '',
          releaseNotes: '',
          apkDownloadUrl: null,
          releasePageUrl: fallbackReleasePage,
          packagesUrl,
          sizeBytes: 0,
          publishedAt: '',
          mandatory: false,
        },
      };
    }

    const assets: Array<{ name?: string; browser_download_url?: string; size?: number }> =
      Array.isArray(release?.assets) ? release.assets : [];

    const installerAsset =
      targetPlatform === 'windows'
        ? assets.find(
            (a) =>
              typeof a.name === 'string' &&
              a.name.toLowerCase().includes('setup') &&
              a.name.toLowerCase().endsWith('.exe')
          ) ||
          assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe')) ||
          null
        : targetPlatform === 'macos'
          ? assets.find(
              (a) =>
                typeof a.name === 'string' &&
                a.name.toLowerCase().includes('arm64') &&
                a.name.toLowerCase().endsWith('.dmg')
            ) ||
            assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg')) ||
            assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.zip')) ||
            null
          : assets.find(
              (a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('-latest.apk')
            ) ||
            assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.apk')) ||
            null;

    const manifestAsset =
      assets.find(
        (a) => typeof a.name === 'string' && a.name.toLowerCase() === 'update-manifest.json'
      ) || null;

    let manifestData: {
      versionName?: string;
      versionCode?: number;
      releaseNotes?: string;
      apkUrl?: string;
      sizeBytes?: number;
      publishedAt?: string;
      mandatory?: boolean;
    } | null = null;

    if (manifestAsset?.browser_download_url) {
      try {
        const mRes = await fetch(manifestAsset.browser_download_url, {
          headers: { 'User-Agent': 'FM-Music-Updater/1.0' },
          signal: AbortSignal.timeout(4000),
        });
        if (mRes.ok) {
          manifestData = (await mRes.json()) as any;
        }
      } catch {
        // Optional
      }
    }

    const tagName = String(release?.tag_name || '');
    const latestVersion =
      targetPlatform === 'windows' || targetPlatform === 'macos'
        ? tagName.replace(/^(win|mac|ios)-/i, '').replace(/^v/i, '').trim() ||
          String(manifestData?.versionName || '').trim() ||
          currentVersion
        : String(manifestData?.versionName || '').trim() ||
          tagName.replace(/^(win|mac|ios)-/i, '').replace(/^v/i, '').trim() ||
          currentVersion;

    return {
      status: 200,
      body: {
        repo: cleanRepo,
        currentVersion,
        latestVersion,
        tagName,
        versionCode: typeof manifestData?.versionCode === 'number' ? manifestData.versionCode : null,
        updateAvailable: compareVersions(latestVersion, currentVersion) > 0,
        releaseTitle: String(release?.name || tagName || `v${latestVersion}`),
        releaseNotes: String(manifestData?.releaseNotes || release?.body || '').trim(),
        apkDownloadUrl:
          targetPlatform === 'windows' || targetPlatform === 'macos'
            ? installerAsset?.browser_download_url || null
            : manifestData?.apkUrl || installerAsset?.browser_download_url || null,
        releasePageUrl: String(release?.html_url || fallbackReleasePage),
        packagesUrl,
        sizeBytes:
          targetPlatform === 'windows' || targetPlatform === 'macos'
            ? Number(installerAsset?.size || 0)
            : Number(manifestData?.sizeBytes || installerAsset?.size || 0),
        publishedAt: String(manifestData?.publishedAt || release?.published_at || ''),
        mandatory: Boolean(manifestData?.mandatory),
      },
    };
  } catch (err: unknown) {
    const message = err instanceof Error ? err.message : 'Failed to query GitHub Releases';
    return { status: 502, body: { error: message } };
  }
}

export async function importExternalPlaylist(params: {
  url?: string;
  rawText?: string;
  name?: string;
  safeFetchWebUrl?: (rawUrl: string) => Promise<Response>;
}): Promise<{ status: number; body: Record<string, unknown> }> {
  const rawUrl = String(params.url || '').trim();
  const rawText = String(params.rawText || '').trim();
  const customName = String(params.name || '').trim();

  if (!rawUrl && !rawText) {
    return {
      status: 400,
      body: { error: 'Provide a Spotify/YouTube playlist URL or track list.' },
    };
  }

  let playlistName = customName || 'Imported Playlist';
  let sourcePlatform = 'Text List';
  let stubs: ImportedTrackStub[] = [];

  const spotify = rawUrl ? extractSpotifyInfo(rawUrl) : null;
  const ytListId = rawUrl ? extractYouTubePlaylistId(rawUrl) : null;

  if (spotify) {
    sourcePlatform = 'Spotify';
    try {
      const embedUrl = `https://open.spotify.com/embed/${spotify.type}/${spotify.id}`;
      const r = await fetch(embedUrl, {
        headers: {
          'User-Agent': USER_AGENT,
          Accept: 'text/html,application/xhtml+xml',
        },
        signal: AbortSignal.timeout(7000),
      });
      if (r.ok) {
        const html = await r.text();
        const nextMatch = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/i);
        if (nextMatch) {
          const nextJson = JSON.parse(nextMatch[1]);
          const entity = nextJson?.props?.pageProps?.state?.data?.entity;
          if (entity?.name && !customName) {
            playlistName = String(entity.name);
          }
          const trackList = Array.isArray(entity?.trackList) ? entity.trackList : [];
          if (trackList.length > 0) {
            stubs = trackList
              .map((item: any) => ({
                title: String(item?.title || '').trim(),
                artist: String(item?.subtitle || '').replace(/\u00A0/g, ' ').trim(),
                durationSec:
                  typeof item?.duration === 'number' ? Math.round(item.duration / 1000) : undefined,
              }))
              .filter((t: ImportedTrackStub) => Boolean(t.title));
          } else if (spotify.type === 'track' && entity?.title) {
            stubs = [
              {
                title: String(entity.title).trim(),
                artist: Array.isArray(entity.artists)
                  ? entity.artists.map((a: any) => a?.name).filter(Boolean).join(', ')
                  : String(entity.subtitle || ''),
              },
            ];
          }
        }
        if (stubs.length === 0) {
          const titleMatch = html.match(/<meta property="og:title" content="([^"]+)"/i);
          if (titleMatch && !customName) {
            playlistName = titleMatch[1].replace(/\s*\|\s*Spotify.*$/i, '').trim();
          }
        }
      }

      if (stubs.length === 0) {
        const webRes = await fetch(`https://open.spotify.com/${spotify.type}/${spotify.id}`, {
          headers: { 'User-Agent': USER_AGENT },
          signal: AbortSignal.timeout(7000),
        });
        if (webRes.ok) {
          const html = await webRes.text();
          const titleMatch = html.match(/<title>([^<]+)<\/title>/i);
          if (titleMatch && !customName) {
            playlistName =
              titleMatch[1].replace(/\s*[-|]\s*(?:playlist|Spotify).*$/i, '').trim() ||
              playlistName;
          }
          const trackMatches = Array.from(
            html.matchAll(
              /<meta name="music:song" content="https:\/\/open\.spotify\.com\/track\/([A-Za-z0-9]+)"/gi
            )
          );
          for (const m of trackMatches.slice(0, 30)) {
            const tRes = await fetch(
              `https://open.spotify.com/oembed?url=https://open.spotify.com/track/${m[1]}`,
              { signal: AbortSignal.timeout(3000) }
            ).catch(() => null);
            if (tRes && tRes.ok) {
              const td = (await tRes.json()) as any;
              if (td?.title) {
                stubs.push({ title: String(td.title).trim(), artist: '' });
              }
            }
          }
        }
      }
    } catch {
      // ignore
    }
  } else if (ytListId) {
    sourcePlatform = 'YouTube Music';
    try {
      const visitorToken = await ensureVisitorToken();
      const browseId = ytListId.startsWith('VL') ? ytListId : `VL${ytListId}`;
      const r = await fetch('https://music.youtube.com/youtubei/v1/browse?prettyPrint=false', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': USER_AGENT,
          Origin: 'https://music.youtube.com',
          Referer: 'https://music.youtube.com/',
          ...(visitorToken ? { 'X-Goog-Visitor-Id': visitorToken } : {}),
        },
        body: JSON.stringify({
          context: {
            client: {
              clientName: 'WEB_REMIX',
              clientVersion: '1.20240101.01.00',
              hl: 'en',
              gl: 'IN',
              ...(visitorToken ? { visitorData: visitorToken } : {}),
            },
          },
          browseId,
        }),
        signal: AbortSignal.timeout(7000),
      });
      if (r.ok) {
        const data = (await r.json()) as any;
        const headerTitle =
          data?.header?.musicResponsiveHeaderRenderer?.title?.runs?.[0]?.text ||
          data?.header?.musicDetailHeaderRenderer?.title?.runs?.[0]?.text;
        if (headerTitle && !customName) {
          playlistName = String(headerTitle);
        }

        const collected: ImportedTrackStub[] = [];
        const seenVid = new Set<string>();
        const walk = (node: any) => {
          if (!node || typeof node !== 'object') return;
          if (Array.isArray(node)) {
            for (const el of node) walk(el);
            return;
          }
          const mrl = node.musicResponsiveListItemRenderer;
          if (mrl) {
            const vid =
              mrl?.playlistItemData?.videoId ||
              mrl?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer
                ?.playNavigationEndpoint?.watchEndpoint?.videoId;
            const cols = mrl?.flexColumns || [];
            const title =
              cols?.[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs?.[0]?.text || '';
            const artistRuns =
              cols?.[1]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
            const artist =
              artistRuns.find((ru: any) => {
                const txt = String(ru?.text || '').trim();
                return txt && !['•', ',', '&', 'Song', 'Video'].includes(txt);
              })?.text || '';
            const thumbs = mrl?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
            const thumbUrl =
              thumbs[thumbs.length - 1]?.url ||
              (vid ? `https://i.ytimg.com/vi/${vid}/hqdefault.jpg` : '');
            if (title && (!vid || !seenVid.has(vid))) {
              if (vid) seenVid.add(vid);
              collected.push({
                title: String(title).trim(),
                artist: String(artist).trim(),
                youtubeId: vid ? String(vid) : undefined,
                thumbnailUrl: thumbUrl || undefined,
              });
            }
          }
          const pvr = node.playlistVideoRenderer;
          if (pvr && pvr.videoId && !seenVid.has(pvr.videoId)) {
            seenVid.add(pvr.videoId);
            const title = pvr?.title?.runs?.[0]?.text || '';
            const artist = pvr?.shortBylineText?.runs?.[0]?.text || '';
            if (title) {
              collected.push({
                title: String(title).trim(),
                artist: String(artist).trim(),
                youtubeId: String(pvr.videoId),
                thumbnailUrl: `https://i.ytimg.com/vi/${pvr.videoId}/hqdefault.jpg`,
              });
            }
          }
          for (const val of Object.values(node)) {
            if (val && typeof val === 'object') walk(val);
          }
        };
        walk(data);
        stubs = collected;
      }
    } catch {
      // ignore
    }
  } else if (rawUrl) {
    sourcePlatform = rawUrl.includes('music.apple.com') ? 'Apple Music' : 'Web Playlist';
    try {
      const fetchFn =
        params.safeFetchWebUrl ||
        (async (targetUrl: string) => {
          const parsed = new URL(targetUrl);
          if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
            throw new Error('Only HTTP(S) URLs are allowed.');
          }
          const host = parsed.hostname.toLowerCase();
          if (
            host === 'localhost' ||
            host === '127.0.0.1' ||
            host === '::1' ||
            host.endsWith('.local') ||
            /^10\./.test(host) ||
            /^192\.168\./.test(host) ||
            /^172\.(1[6-9]|2\d|3[01])\./.test(host) ||
            /^169\.254\./.test(host)
          ) {
            throw new Error('Blocked unsafe or private URL.');
          }
          return fetch(parsed.toString(), {
            headers: { 'User-Agent': USER_AGENT },
            signal: AbortSignal.timeout(7000),
          });
        });

      const r = await fetchFn(rawUrl);
      if (r.ok) {
        const html = await r.text();
        const titleMatch = html.match(/<title>([^<]+)<\/title>/i);
        if (titleMatch && !customName) {
          playlistName =
            titleMatch[1].replace(/\s*[-|•]\s*(Apple Music|YouTube Music|JioSaavn).*$/i, '').trim() ||
            playlistName;
        }
        const ldBlocks = Array.from(
          html.matchAll(/<script[^>]*type="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/gi)
        );
        for (const b of ldBlocks) {
          try {
            const obj = JSON.parse(b[1]);
            const list = Array.isArray(obj?.track)
              ? obj.track
              : Array.isArray(obj?.itemListElement)
                ? obj.itemListElement
                : [];
            for (const item of list) {
              const name = String(item?.name || item?.item?.name || '').trim();
              const artist = String(item?.byArtist?.name || item?.byArtist?.[0]?.name || '').trim();
              if (name) stubs.push({ title: name, artist });
            }
          } catch {
            // skip invalid block
          }
        }
      }
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Blocked unsafe or private URL.';
      if (message.toLowerCase().includes('blocked') || message.toLowerCase().includes('private')) {
        return { status: 403, body: { error: message } };
      }
    }
  } else if (rawText) {
    const parsed = parseRawPlaylistTextOrFile(rawText, playlistName);
    playlistName = customName || parsed.playlistName;
    sourcePlatform = parsed.sourcePlatform;
    stubs = parsed.tracks;
  }

  if (stubs.length === 0) {
    return {
      status: 400,
      body: {
        error:
          'Could not extract tracks from that link or text. Try pasting the track list ("Title - Artist") or Exportify CSV if the playlist is private.',
      },
    };
  }

  const maxResolve = Math.min(stubs.length, 45);
  const resolvedTracks: Array<{
    id: string;
    youtubeId: string;
    title: string;
    artist: string;
    album: string;
    vibe: string;
    duration: number;
    durationFormatted: string;
    thumbnail: string;
  }> = [];

  const concurrency = 5;
  for (let i = 0; i < stubs.length; i += concurrency) {
    const slice = stubs.slice(i, i + concurrency);
    const batchResults = await Promise.all(
      slice.map(async (stub, offset) => {
        const absIdx = i + offset;
        if (stub.youtubeId) {
          const sec = stub.durationSec || 210;
          const mins = Math.floor(sec / 60);
          const rem = sec % 60;
          return {
            id: `ytm_${stub.youtubeId}`,
            youtubeId: stub.youtubeId,
            title: stub.title,
            artist: stub.artist || 'YouTube Music',
            album: stub.album || playlistName,
            vibe: 'Top hits',
            duration: sec,
            durationFormatted: `${mins}:${rem.toString().padStart(2, '0')}`,
            thumbnail: stub.thumbnailUrl || `https://i.ytimg.com/vi/${stub.youtubeId}/hqdefault.jpg`,
          };
        }
        if (absIdx < maxResolve) {
          try {
            const matches = await searchYouTubeMusic(`${stub.title} ${stub.artist}`.trim(), 2);
            const best = matches[0];
            if (best) {
              return {
                id: best.id,
                youtubeId: best.youtubeId,
                title: stub.title || best.title,
                artist: stub.artist || best.artist,
                album: stub.album || best.album || playlistName,
                vibe: 'Top hits',
                duration: best.durationSeconds || stub.durationSec || 210,
                durationFormatted: best.duration || '3:30',
                thumbnail: best.thumbnailUrl,
              };
            }
          } catch {
            // fallback below
          }
        }
        const sec = stub.durationSec || 210;
        return {
          id: `imp_${Date.now()}_${absIdx}`,
          youtubeId: '',
          title: stub.title,
          artist: stub.artist || sourcePlatform,
          album: stub.album || playlistName,
          vibe: 'Top hits',
          duration: sec,
          durationFormatted: `${Math.floor(sec / 60)}:${(sec % 60).toString().padStart(2, '0')}`,
          thumbnail: stub.thumbnailUrl || '',
        };
      })
    );
    resolvedTracks.push(...batchResults);
  }

  return {
    status: 200,
    body: {
      found: true,
      playlistName,
      sourcePlatform,
      totalParsed: stubs.length,
      matchedCount: resolvedTracks.filter((t) => Boolean(t.youtubeId)).length,
      tracks: resolvedTracks,
    },
  };
}
