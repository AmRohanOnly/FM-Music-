import { apiUrl } from './apiBase';
import {
  cipherDeobfuscator,
  PlayerCodePreloadResult,
  CipherTransformOp,
} from './cipherDeobfuscator';
import { resolveAdFreeSaavnStream } from './saavnStreamResolver';

export { cipherDeobfuscator };
export type { PlayerCodePreloadResult, CipherTransformOp };

/**
 * Formats a YouTube Music search URL matching the Android implementation
 * and test cases in MusicSearchTest.
 */
export function youtubeMusicSearchUrl(query: string): string {
  const trimmed = query.trim();
  const encoded = encodeURIComponent(trimmed).replace(/%20/g, '+');
  return `https://music.youtube.com/search?q=${encoded}`;
}

export type SearchMode = 'songs' | 'youtube';
export type SuggestionSource = 'auto' | 'spotify' | 'ytm';

export interface SearchOptions {
  mode?: SearchMode;
  limit?: number;
}

export interface CatalogSearchItem {
  id: string;
  youtubeId: string;
  title: string;
  artist: string;
  album?: string;
  type: 'song' | 'album' | 'artist' | 'playlist';
  duration?: string;
  durationSeconds: number;
  thumbnailUrl: string;
  streamUrl?: string;
  source: 'youtube_music' | 'online_itunes' | 'youtube_video' | 'catalog' | 'spotify_api' | 'spotify_embed';
  isSpotify?: boolean;
  spotifyId?: string;
  spotifyUri?: string;
  spotifyUrl?: string;
  spotifyPlaylist?: string;
}

export interface SearchResponse {
  query: string;
  mode?: SearchMode;
  items: CatalogSearchItem[];
  totalResults: number;
}

export interface SuggestionsBundleResult {
  videoId?: string;
  source: SuggestionSource;
  resolvedSource: 'spotify_api' | 'spotify_embed' | 'youtube_music' | 'mixed';
  spotifyConfigured: boolean;
  spotifyMode: 'api' | 'public_embed' | 'none';
  spotifyPlaylist?: string;
  tracks: any[];
  spotifyTracks: any[];
}

/**
 * Parses a YouTube video ID from various YouTube URL formats or bare IDs.
 */
export function parseYouTubeVideoId(input: string): string | null {
  const trimmed = input.trim();
  // 11 character bare video ID
  if (/^[a-zA-Z0-9_-]{11}$/.test(trimmed)) {
    return trimmed;
  }
  // youtu.be/ID
  const shortMatch = trimmed.match(/youtu\.be\/([a-zA-Z0-9_-]{11})/);
  if (shortMatch) return shortMatch[1];
  // youtube.com/watch?v=ID or music.youtube.com/watch?v=ID
  const watchMatch = trimmed.match(/[?&]v=([a-zA-Z0-9_-]{11})/);
  if (watchMatch) return watchMatch[1];
  // youtube.com/embed/ID
  const embedMatch = trimmed.match(/youtube\.com\/embed\/([a-zA-Z0-9_-]{11})/);
  if (embedMatch) return embedMatch[1];

  return null;
}

async function fetchWithTimeout(
  url: string,
  init: RequestInit,
  ms: number
): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), ms);
  if (typeof (timer as any)?.unref === 'function') {
    (timer as any).unref();
  }
  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

class BoundedTtlCache<K, V> {
  private map = new Map<K, { value: V; insertedAt: number }>();

  constructor(private readonly maxEntries: number, private readonly ttlMs: number) {}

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

  set(key: K, value: V): void {
    if (this.map.has(key)) {
      this.map.delete(key);
    } else if (this.map.size >= this.maxEntries) {
      const oldest = this.map.keys().next().value;
      if (oldest !== undefined) this.map.delete(oldest);
    }
    this.map.set(key, { value, insertedAt: Date.now() });
  }

  delete(key: K): void {
    this.map.delete(key);
  }

  clear(): void {
    this.map.clear();
  }
}

function mapApiTrackItem(item: any, defaultAlbum: string) {
  const source = String(item?.source || 'youtube_music');
  const isSpotify = Boolean(item?.isSpotify || source === 'spotify_api' || source === 'spotify_embed');
  return {
    id: String(item.id || (item.youtubeId ? `ytm_${item.youtubeId}` : `sp_${item.spotifyId || Date.now()}`)),
    youtubeId: String(item.youtubeId || ''),
    title: String(item.title || 'Unknown Title'),
    artist: String(item.artist || (isSpotify ? 'Spotify Artist' : 'YouTube Music')),
    album: String(item.album || defaultAlbum),
    vibe: 'Top hits' as const,
    duration: Number(item.durationSeconds) || 210,
    durationFormatted: String(item.duration || '3:30'),
    thumbnail: String(item.thumbnailUrl || ''),
    source,
    isSpotify,
    spotifyId: item.spotifyId ? String(item.spotifyId) : undefined,
    spotifyUri: item.spotifyUri ? String(item.spotifyUri) : undefined,
    spotifyUrl: item.spotifyUrl ? String(item.spotifyUrl) : undefined,
    spotifyPlaylist: item.spotifyPlaylist ? String(item.spotifyPlaylist) : undefined,
    isOnlineTrack: true,
  };
}

function mapCatalogTrackItem(
  item: any,
  fallbackArtist: string,
  fallbackAlbum: string
): CatalogSearchItem {
  return {
    id: String(item.id || `ytm_${item.youtubeId}`),
    youtubeId: String(item.youtubeId || ''),
    title: String(item.title || 'Unknown Title'),
    artist: String(item.artist || fallbackArtist),
    album: String(item.album || fallbackAlbum),
    type: 'song' as const,
    duration: String(item.duration || '3:30'),
    durationSeconds: Number(item.durationSeconds) || 210,
    thumbnailUrl: String(item.thumbnailUrl || ''),
    source: 'youtube_music' as const,
  };
}

/**
 * Port of com.fmmusic.client.network.InnerTubeCatalogClient.
 * Provides live online music search across online catalogs and YouTube.
 */
export class InnerTubeCatalogClient {
  private searchCache = new BoundedTtlCache<string, SearchResponse>(50, 2 * 60_000);
  private inFlightSearches = new Map<string, Promise<SearchResponse>>();

  clearCache(): void {
    this.searchCache.clear();
    this.inFlightSearches.clear();
  }

  async search(query: string, options: SearchOptions = {}): Promise<SearchResponse> {
    if (!query || !query.trim()) {
      throw new Error('Search query must not be blank.');
    }

    const trimmed = query.trim();
    const mode: SearchMode = options.mode === 'youtube' ? 'youtube' : 'songs';
    const cacheKey = `${mode}::${trimmed.toLowerCase()}`;
    const cached = this.searchCache.get(cacheKey);
    if (cached) {
      return cached;
    }

    const existing = this.inFlightSearches.get(cacheKey);
    if (existing) {
      return existing;
    }

    const task = this.executeSearch(trimmed, cacheKey, mode, options.limit);
    this.inFlightSearches.set(cacheKey, task);
    try {
      return await task;
    } finally {
      this.inFlightSearches.delete(cacheKey);
    }
  }

  private async executeSearch(
    trimmed: string,
    cacheKey: string,
    mode: SearchMode = 'songs',
    limit?: number
  ): Promise<SearchResponse> {
    // 1. Check if the query is a direct YouTube URL or Video ID
    const directVideoId = parseYouTubeVideoId(trimmed);
    if (directVideoId) {
      try {
        const oembedRes = await fetchWithTimeout(
          `https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=${directVideoId}&format=json`,
          {},
          3500
        );
        if (oembedRes.ok) {
          const oembedData = await oembedRes.json();
          const resPayload: SearchResponse = {
            query: trimmed,
            mode,
            totalResults: 1,
            items: [
              {
                id: `yt_${directVideoId}`,
                youtubeId: directVideoId,
                title: oembedData.title || 'YouTube Video Track',
                artist: oembedData.author_name || 'YouTube Creator',
                album: 'YouTube Stream',
                type: 'song',
                duration: '3:30',
                durationSeconds: 210,
                thumbnailUrl:
                  oembedData.thumbnail_url ||
                  `https://i.ytimg.com/vi/${directVideoId}/hqdefault.jpg`,
                source: 'youtube_video',
              },
            ],
          };
          this.searchCache.set(cacheKey, resPayload);
          return resPayload;
        }
      } catch {
        // Fall through
      }

      return {
        query: trimmed,
        mode,
        totalResults: 1,
        items: [
          {
            id: `yt_${directVideoId}`,
            youtubeId: directVideoId,
            title: `YouTube Video (${directVideoId})`,
            artist: 'YouTube Media',
            album: 'YouTube Stream',
            type: 'song',
            duration: '3:30',
            durationSeconds: 210,
            thumbnailUrl: `https://i.ytimg.com/vi/${directVideoId}/hqdefault.jpg`,
            source: 'youtube_video',
          },
        ],
      };
    }

    // 2. Primary: Query our backend YouTube Music / YouTube Search (/api/search?q=...&mode=...)
    if (typeof window !== 'undefined') {
      try {
        const searchParams = new URLSearchParams({ q: trimmed, mode });
        const apiRes = await fetchWithTimeout(
          apiUrl(`/api/search?${searchParams.toString()}`),
          {},
          7500
        );
        if (apiRes.ok) {
          const apiData = await apiRes.json();
          if (Array.isArray(apiData.items) && apiData.items.length > 0) {
            const rawItems: CatalogSearchItem[] = apiData.items.map((item: any) => ({
              id: item.id || `${mode === 'youtube' ? 'yt' : 'ytm'}_${item.youtubeId}`,
              youtubeId: item.youtubeId,
              title: item.title || trimmed,
              artist: item.artist || (mode === 'youtube' ? 'YouTube' : 'YouTube Music Artist'),
              album: item.album || (mode === 'youtube' ? 'YouTube' : 'Single'),
              type: 'song',
              duration: item.duration || '3:30',
              durationSeconds: item.durationSeconds || 210,
              thumbnailUrl:
                item.thumbnailUrl || `https://i.ytimg.com/vi/${item.youtubeId}/hqdefault.jpg`,
              source:
                item.source === 'youtube_video'
                  ? 'youtube_video'
                  : mode === 'youtube'
                    ? 'youtube_video'
                    : 'youtube_music',
            }));
            const items = limit && limit > 0 ? rawItems.slice(0, limit) : rawItems;
            const resPayload: SearchResponse = {
              query: trimmed,
              mode: apiData.mode === 'youtube' ? 'youtube' : mode,
              items,
              totalResults: items.length,
            };
            this.searchCache.set(cacheKey, resPayload);
            return resPayload;
          }
        }
      } catch {
        // Fall through to metadata search
      }
    }

    // 3. Fallback: iTunes metadata search (only for songs mode when backend is unreachable)
    if (mode === 'songs') {
      try {
        const itunesUrl = `https://itunes.apple.com/search?term=${encodeURIComponent(
          trimmed
        )}&entity=song&limit=15`;
        const res = await fetchWithTimeout(itunesUrl, {}, 4500);
        if (res.ok) {
          const data = await res.json();
          if (Array.isArray(data.results) && data.results.length > 0) {
            const items: CatalogSearchItem[] = data.results.map((song: any, idx: number) => {
              const durationSec = Math.round((song.trackTimeMillis || 210000) / 1000);
              const mins = Math.floor(durationSec / 60);
              const secs = durationSec % 60;
              const durationFormatted = `${mins}:${secs < 10 ? '0' : ''}${secs}`;
              const artworkHighRes = (song.artworkUrl100 || '').replace('100x100bb.jpg', '600x600bb.jpg');

              return {
                id: `online_song_${song.trackId || idx}`,
                youtubeId: '',
                title: song.trackName || trimmed,
                artist: song.artistName || 'Various Artists',
                album: song.collectionName || 'Single',
                type: 'song',
                duration: durationFormatted,
                durationSeconds: durationSec,
                thumbnailUrl: artworkHighRes || song.artworkUrl100 || '',
                streamUrl: song.previewUrl,
                source: 'online_itunes',
              };
            });

            const resPayload: SearchResponse = {
              query: trimmed,
              mode,
              items: limit && limit > 0 ? items.slice(0, limit) : items,
              totalResults: limit && limit > 0 ? Math.min(items.length, limit) : items.length,
            };
            this.searchCache.set(cacheKey, resPayload);
            return resPayload;
          }
        }
      } catch {
        // Fallback
      }
    }

    return {
      query: trimmed,
      mode,
      items: [],
      totalResults: 0,
    };
  }
}

export interface VisitorSessionState {
  isInitialized: boolean;
  visitorData: string | null;
  clientName: string;
  clientVersion: string;
  isPublicBrowsingActive: boolean;
  startTimestamp: number;
  statusMessage: string;
}

export interface SessionSnapshot {
  visitorData: string | null;
  cookie: string | null;
  sapisid: string | null;
  authUser: string;
  useLoginForBrowse: boolean;
}

/**
 * Port of com.fmmusic.client.network.MusicNetworkClient.
 * Initializes the InnerTube client and starts a visitor session for public music browsing.
 */
export interface StreamFormatInfo {
  videoId: string;
  url: string;
  proxyUrl?: string;
  mimeType: string;
  bitrate: number;
  audioQuality?: string;
  itag?: number;
  contentLength?: string;
  expiresInSeconds?: number;
  approxDurationMs?: number;
  loudnessDb?: number;
  source:
    | 'innertube_player'
    | 'innertube_visionos_01'
    | 'innertube_visionos_102'
    | 'innertube_ios'
    | 'saavn_adfree_320'
    | 'piped_api'
    | 'youtube_full_stream'
    | 'licensed_stream';
  isSigned: boolean;
  expiresAt: number;
  cipherDeobfuscated?: boolean;
  directCorsSafe?: boolean;
  requiresYouTubeEngine?: boolean;
}

export interface BrowseCardItem {
  title: string;
  subtitle: string;
  browseId: string;
  thumbnailUrl: string;
}

export interface ArtistDetailResult {
  browseId: string;
  name: string;
  description: string;
  thumbnailUrl: string;
  topSongs: CatalogSearchItem[];
  albums: BrowseCardItem[];
}

export interface AlbumDetailResult {
  browseId: string;
  title: string;
  artist: string;
  subtitle: string;
  thumbnailUrl: string;
  tracks: CatalogSearchItem[];
}

export class MusicNetworkClient {
  readonly catalog: InnerTubeCatalogClient;
  private session: SessionSnapshot;
  private visitorSession: VisitorSessionState;
  private streamCache = new BoundedTtlCache<string, StreamFormatInfo>(150, 0);
  private streamInFlight = new Map<string, Promise<StreamFormatInfo>>();
  private upNextInFlight = new Map<string, Promise<any[]>>();
  private radioInFlight = new Map<string, Promise<any[]>>();
  private suggestionsCache = new BoundedTtlCache<string, string[]>(80, 3 * 60_000);
  private suggestionsInFlight = new Map<string, Promise<string[]>>();
  private artistCache = new BoundedTtlCache<string, ArtistDetailResult>(30, 5 * 60_000);
  private artistInFlight = new Map<string, Promise<ArtistDetailResult>>();
  private albumCache = new BoundedTtlCache<string, AlbumDetailResult>(30, 5 * 60_000);
  private albumInFlight = new Map<string, Promise<AlbumDetailResult>>();
  private chartsCache = new BoundedTtlCache<string, { region: string; label: string; tracks: any[] }>(
    8,
    5 * 60_000
  );
  private chartsInFlight = new Map<string, Promise<{ region: string; label: string; tracks: any[] }>>();

  constructor() {
    this.catalog = new InnerTubeCatalogClient();
    this.session = {
      visitorData: null,
      cookie: null,
      sapisid: null,
      authUser: '0',
      useLoginForBrowse: false,
    };
    this.visitorSession = {
      isInitialized: false,
      visitorData: null,
      clientName: 'WEB_REMIX',
      clientVersion: '1.20240101.01.00',
      isPublicBrowsingActive: false,
      startTimestamp: 0,
      statusMessage: 'Uninitialized',
    };
  }

  /**
   * Initializes the InnerTube client and starts a visitor session for public music browsing.
   */
  startVisitorSession(): VisitorSessionState {
    const visitorData = 'Cgt' + Math.random().toString(36).substring(2, 12).toUpperCase();
    this.session = {
      visitorData,
      cookie: null,
      sapisid: null,
      authUser: '0',
      useLoginForBrowse: false,
    };
    this.visitorSession = {
      isInitialized: true,
      visitorData,
      clientName: 'WEB_REMIX',
      clientVersion: '1.20240101.01.00',
      isPublicBrowsingActive: true,
      startTimestamp: Date.now(),
      statusMessage: 'Visitor session active for public music browsing',
    };
    // Proactively preload player code for cipher deobfuscation
    this.preloadPlayerCode().catch(() => {});

    return { ...this.visitorSession };
  }

  /**
   * Preloads the YouTube web player JavaScript code and parses cipher deobfuscation
   * routines (swap, splice, reverse, and n-transform) ahead of stream playback requests.
   */
  async preloadPlayerCode(playerUrl?: string): Promise<PlayerCodePreloadResult> {
    return cipherDeobfuscator.preloadPlayerCode(playerUrl);
  }

  isPlayerCodePreloaded(): boolean {
    return cipherDeobfuscator.getPreloadStatus().isPreloaded;
  }

  getPlayerCodePreloadStatus(): PlayerCodePreloadResult {
    return cipherDeobfuscator.getPreloadStatus();
  }

  deobfuscateCipherUrl(cipherOrUrl: string): string {
    return cipherDeobfuscator.deobfuscateCipherUrl(cipherOrUrl);
  }

  async initializePublicSession(): Promise<boolean> {
    const session = this.startVisitorSession();
    return session.isPublicBrowsingActive && !!session.visitorData;
  }

  getVisitorSession(): VisitorSessionState {
    if (!this.visitorSession.isInitialized) {
      return this.startVisitorSession();
    }
    return { ...this.visitorSession };
  }

  getSessionSnapshot(): SessionSnapshot {
    return { ...this.session };
  }

  getCachedStream(videoId: string): StreamFormatInfo | null {
    const cleanId = videoId.trim();
    const cached = this.streamCache.get(cleanId);
    if (!cached) return null;
    if (cached.url && Number.isFinite(cached.expiresAt) && Date.now() < cached.expiresAt - 60_000) {
      return cached;
    }
    if (Date.now() >= cached.expiresAt - 60_000) {
      this.streamCache.delete(cleanId);
    }
    return null;
  }

  async resolveAlternateVideoIds(
    title: string,
    artist: string,
    excludeVideoIds: string[] = []
  ): Promise<string[]> {
    if (typeof window === 'undefined') return [];
    const excludeSet = new Set(excludeVideoIds.map((id) => String(id || '').trim()).filter(Boolean));
    try {
      const q = `${title} ${artist}`.trim();
      if (!q) return [];
      const res = await fetchWithTimeout(
        apiUrl(
          `/api/resolve-track?q=${encodeURIComponent(q)}&exclude=${encodeURIComponent([...excludeSet].join(','))}`
        ),
        {},
        5500
      );
      if (res.ok) {
        const data = await res.json();
        const ids: string[] = [];
        const candidates = Array.isArray(data?.candidates) ? data.candidates : [];
        for (const cand of candidates) {
          const id = String(cand?.youtubeId || '').trim();
          if (id && !excludeSet.has(id) && !ids.includes(id)) {
            ids.push(id);
          }
        }
        const singleId = String(data?.track?.youtubeId || '').trim();
        if (singleId && !excludeSet.has(singleId) && !ids.includes(singleId)) {
          ids.push(singleId);
        }
        return ids;
      }
    } catch {
      // ignore
    }
    return [];
  }

  async resolveAlternateVideoId(
    title: string,
    artist: string,
    excludeVideoId?: string
  ): Promise<string | null> {
    const ids = await this.resolveAlternateVideoIds(
      title,
      artist,
      excludeVideoId ? [excludeVideoId] : []
    );
    return ids[0] || null;
  }

  async resolveDirectSaavnFallback(params: {
    videoId?: string;
    title?: string;
    artist?: string;
    duration?: number;
    minScore?: number;
  }): Promise<StreamFormatInfo | null> {
    const browserOnly = typeof window !== 'undefined';
    const saavn = await resolveAdFreeSaavnStream({
      videoId: String(params.videoId || '').trim(),
      title: params.title,
      artist: params.artist,
      durationSec: params.duration,
      browserOnly,
      minScore: params.minScore ?? 42,
    }).catch(() => null);
    if (!saavn) return null;
    const result: StreamFormatInfo = {
      videoId: String(params.videoId || '').trim() || `saavn_${Date.now()}`,
      url: saavn.url,
      proxyUrl: '',
      mimeType: saavn.mimeType,
      bitrate: saavn.bitrate,
      audioQuality: saavn.audioQuality,
      contentLength: saavn.contentLength,
      expiresInSeconds: 21600,
      approxDurationMs: saavn.approxDurationMs,
      source: 'saavn_adfree_320',
      isSigned: true,
      cipherDeobfuscated: true,
      directCorsSafe: true,
      expiresAt: Date.now() + 21600 * 1000,
    };
    if (params.videoId) {
      this.streamCache.set(params.videoId.trim(), result);
    }
    return result;
  }

  /**
   * Extracts signed stream URLs from the player endpoint for a given video ID,
   * preferring high-fidelity audio adaptive formats (128-160kbps AAC/Opus).
   * Automatically resolves signature ciphers via preloadPlayerCode deobfuscator.
   * Uses server-side InnerTube / Piped extraction proxy in browser to avoid CORS,
   * and delegates to full-length YouTube player engine when direct audio streams require login.
   */
  async extractPlayerStreamUrl(
    videoId: string,
    options?: {
      title?: string;
      artist?: string;
      duration?: number;
      refresh?: boolean;
      excludeSources?: string[];
    }
  ): Promise<StreamFormatInfo> {
    const cleanId = videoId.trim();
    if (!cleanId) {
      throw new Error('Video ID is required for stream extraction.');
    }

    const excluded = new Set(
      (options?.excludeSources || []).map((s) => String(s || '').trim()).filter(Boolean)
    );

    // 1. Check in-memory cache
    if (options?.refresh || excluded.size > 0) {
      const existingCached = this.streamCache.get(cleanId);
      if (options?.refresh || (existingCached && excluded.has(existingCached.source))) {
        this.streamCache.delete(cleanId);
      }
    } else {
      const cached = this.streamCache.get(cleanId);
      if (
        cached &&
        !cached.requiresYouTubeEngine &&
        !excluded.has(cached.source) &&
        Number.isFinite(cached.expiresAt) &&
        Date.now() < cached.expiresAt - 60_000
      ) {
        return cached;
      }
      const existing = this.streamInFlight.get(cleanId);
      if (existing) {
        return existing;
      }
    }

    const task = this.executeExtractPlayerStreamUrl(cleanId, options);
    if (!options?.refresh && excluded.size === 0) {
      this.streamInFlight.set(cleanId, task);
    }
    try {
      return await task;
    } finally {
      if (!options?.refresh && excluded.size === 0) {
        this.streamInFlight.delete(cleanId);
      }
    }
  }

  private async executeExtractPlayerStreamUrl(
    cleanId: string,
    options?: {
      title?: string;
      artist?: string;
      duration?: number;
      refresh?: boolean;
      excludeSources?: string[];
    }
  ): Promise<StreamFormatInfo> {
    const excluded = new Set(
      (options?.excludeSources || []).map((s) => String(s || '').trim()).filter(Boolean)
    );

    // Ensure player code is preloaded
    if (!this.isPlayerCodePreloaded()) {
      await this.preloadPlayerCode().catch(() => {});
    }

    const tryBrowserSaavnFallback = async (
      minScore = 42,
      includeProxyBackup = false
    ): Promise<StreamFormatInfo | null> => {
      if (excluded.has('saavn_adfree_320')) return null;
      const browserSaavn = await resolveAdFreeSaavnStream({
        videoId: cleanId,
        title: options?.title,
        artist: options?.artist,
        durationSec: options?.duration,
        browserOnly: true,
        minScore,
      }).catch(() => null);
      if (!browserSaavn) return null;
      let proxyUrl = '';
      if (includeProxyBackup) {
        const proxyParams = new URLSearchParams();
        if (options?.title) proxyParams.set('title', options.title);
        if (options?.artist) proxyParams.set('artist', options.artist);
        if (options?.duration && options.duration > 0) {
          proxyParams.set('duration', String(Math.round(options.duration)));
        }
        if (excluded.size > 0) {
          proxyParams.set('exclude', [...excluded].join(','));
        }
        const proxyQs = proxyParams.toString();
        proxyUrl = `/api/audio-proxy/${encodeURIComponent(cleanId)}${proxyQs ? `?${proxyQs}` : ''}`;
      }
      const result: StreamFormatInfo = {
        videoId: cleanId,
        url: browserSaavn.url,
        proxyUrl,
        mimeType: browserSaavn.mimeType,
        bitrate: browserSaavn.bitrate,
        audioQuality: browserSaavn.audioQuality,
        contentLength: browserSaavn.contentLength,
        expiresInSeconds: 21600,
        approxDurationMs: browserSaavn.approxDurationMs,
        source: 'saavn_adfree_320',
        isSigned: true,
        cipherDeobfuscated: true,
        directCorsSafe: true,
        expiresAt: Date.now() + 21600 * 1000,
      };
      this.streamCache.set(cleanId, result);
      return result;
    };

    // 2. Query server-side /api/stream/:videoId proxy (bypasses browser CORS)
    if (typeof window !== 'undefined') {
      // On mid-stream recovery / excluded retry, check CORS-safe Saavn 320kbps first so we
      // recover instantaneously even if a remote Worker only has failing googlevideo edges.
      if ((options?.refresh || excluded.size > 0) && !excluded.has('saavn_adfree_320')) {
        const directRecovery = await tryBrowserSaavnFallback(42, true);
        if (directRecovery) {
          return directRecovery;
        }
      }

      let serverFallback: StreamFormatInfo | null = null;
      let serverSucceeded = false;
      try {
        const params = new URLSearchParams();
        if (options?.refresh) params.set('refresh', '1');
        if (options?.title) params.set('title', options.title);
        if (options?.artist) params.set('artist', options.artist);
        if (options?.duration && options.duration > 0) {
          params.set('duration', String(Math.round(options.duration)));
        }
        if (excluded.size > 0) {
          params.set('exclude', [...excluded].join(','));
        }
        const qs = params.toString();
        const res = await fetchWithTimeout(
          apiUrl(`/api/stream/${encodeURIComponent(cleanId)}${qs ? `?${qs}` : ''}`),
          {},
          18000
        );
        if (res.ok) {
          const data: StreamFormatInfo = await res.json();
          if (!data.requiresYouTubeEngine && (data.url || data.proxyUrl) && !excluded.has(data.source)) {
            this.streamCache.set(cleanId, data);
            return data;
          }
          serverSucceeded = true;
          if (!excluded.has(data.source)) {
            serverFallback = data;
          }
        }
      } catch {
        // Fall through
      }

      // 2b. Browser CORS-friendly ad-free 320kbps fallback when edge/server stream extraction returns no direct audio
      const browserSaavn = await tryBrowserSaavnFallback(42, !serverSucceeded);
      if (browserSaavn) {
        return browserSaavn;
      }

      if (serverFallback) {
        return serverFallback;
      }
    }

    if (!this.visitorSession.isInitialized) {
      this.startVisitorSession();
    }
    const visitorData = this.session.visitorData || this.visitorSession.visitorData;

    // 3. Direct InnerTube player attempt (for server/Node environment)
    if (!excluded.has('innertube_player')) {
      try {
        const response = await fetchWithTimeout(
          'https://music.youtube.com/youtubei/v1/player',
          {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'X-Goog-Visitor-Id': visitorData || '',
            },
            body: JSON.stringify({
              context: {
                client: {
                  clientName: 'WEB_REMIX',
                  clientVersion: '1.20240101.01.00',
                  hl: 'en',
                  gl: 'US',
                  visitorData: visitorData || undefined,
                },
              },
              videoId: cleanId,
            }),
          },
          5000
        );

        if (response.ok) {
          const data = await response.json();
          const playability = String(data?.playabilityStatus?.status || '').toUpperCase();
          const adaptiveFormats = playability === 'OK' || !playability ? (data?.streamingData?.adaptiveFormats || []) : [];
          const audioFormats = adaptiveFormats
            .filter((f: any) => typeof f.mimeType === 'string' && f.mimeType.startsWith('audio/'))
            .sort((a: any, b: any) => (b.bitrate || 0) - (a.bitrate || 0));

          const hasCipherOps = cipherDeobfuscator.getOperations().length > 0;
          let resolvedAudioUrl: string | null = null;
          let chosenAudioFormat: any = null;

          for (const format of audioFormats) {
            if (typeof format.url === 'string' && format.url.length > 0) {
              resolvedAudioUrl = cipherDeobfuscator.deobfuscateNParameter(format.url);
              chosenAudioFormat = format;
              break;
            } else if (format.signatureCipher || format.cipher) {
              const cipherStr = String(format.signatureCipher || format.cipher);
              const hasSig = Boolean(new URLSearchParams(cipherStr).get('s'));
              if (!hasSig || hasCipherOps) {
                const deobfuscated = cipherDeobfuscator.deobfuscateCipherUrl(cipherStr);
                if (deobfuscated && deobfuscated.startsWith('http')) {
                  resolvedAudioUrl = deobfuscated;
                  chosenAudioFormat = format;
                  break;
                }
              }
            }
          }

          if (resolvedAudioUrl && chosenAudioFormat) {
            const parsedExpires = parseInt(data.streamingData?.expiresInSeconds || '21600', 10);
            const expiresIn = Number.isFinite(parsedExpires) && parsedExpires > 0 ? parsedExpires : 21600;
            const parsedDuration = parseInt(data.videoDetails?.lengthSeconds || '210', 10);
            const durationSec = Number.isFinite(parsedDuration) && parsedDuration > 0 ? parsedDuration : 210;
            const parsedApprox = chosenAudioFormat.approxDurationMs
              ? parseInt(chosenAudioFormat.approxDurationMs, 10)
              : NaN;
            const approxMs =
              Number.isFinite(parsedApprox) && parsedApprox > 0 ? parsedApprox : durationSec * 1000;

            const result: StreamFormatInfo = {
              videoId: cleanId,
              url: resolvedAudioUrl,
              mimeType: chosenAudioFormat.mimeType || 'audio/mp4; codecs="mp4a.40.2"',
              bitrate: chosenAudioFormat.bitrate || 128000,
              audioQuality: chosenAudioFormat.audioQuality || 'AUDIO_QUALITY_MEDIUM',
              itag: chosenAudioFormat.itag,
              contentLength: chosenAudioFormat.contentLength,
              expiresInSeconds: expiresIn,
              approxDurationMs: approxMs,
              source: 'innertube_player',
              isSigned: true,
              cipherDeobfuscated: !!(chosenAudioFormat.signatureCipher || chosenAudioFormat.cipher),
              expiresAt: Date.now() + expiresIn * 1000,
            };
            this.streamCache.set(cleanId, result);
            return result;
          }
        }
      } catch {
        // Fall through to Saavn / Piped
      }
    }

    if (typeof window === 'undefined' && !excluded.has('saavn_adfree_320')) {
      const nodeSaavn = await this.resolveDirectSaavnFallback({
        videoId: cleanId,
        title: options?.title,
        artist: options?.artist,
        duration: options?.duration,
        minScore: 42,
      });
      if (nodeSaavn) {
        return nodeSaavn;
      }
    }

    // 4. Fallback to Piped stream extraction API
    if (!excluded.has('piped_api')) {
      const pipedEndpoints = [
        `https://pipedapi.kavin.rocks/streams/${encodeURIComponent(cleanId)}`,
        `https://pipedapi.adminforge.de/streams/${encodeURIComponent(cleanId)}`,
      ];

      try {
        const pipedResult = await Promise.any(
          pipedEndpoints.map(async (endpoint) => {
            const res = await fetchWithTimeout(endpoint, {}, 3000);
            if (!res.ok) throw new Error(`HTTP ${res.status}`);
            const json = await res.json();
            const audioStreams = json?.audioStreams;
            if (!Array.isArray(audioStreams) || audioStreams.length === 0) throw new Error('empty');
            const bestStream = [...audioStreams].sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0))[0];
            if (!bestStream?.url) throw new Error('no_url');
            const durationSec = typeof json.duration === 'number' ? json.duration : 210;
            return {
              videoId: cleanId,
              url: bestStream.url,
              mimeType: bestStream.mimeType || 'audio/mp4',
              bitrate: bestStream.bitrate || 128000,
              audioQuality: bestStream.quality || 'HIGH',
              itag: bestStream.itag,
              contentLength: bestStream.contentLength ? String(bestStream.contentLength) : undefined,
              expiresInSeconds: 21600,
              approxDurationMs: durationSec * 1000,
              source: 'piped_api',
              isSigned: true,
              cipherDeobfuscated: true,
              expiresAt: Date.now() + 21600 * 1000,
            } satisfies StreamFormatInfo;
          })
        );
        if (pipedResult) {
          this.streamCache.set(cleanId, pipedResult);
          return pipedResult;
        }
      } catch {
        // Fall through to full-length YouTube directive
      }
    }

    // 5. Full-length YouTube client playback directive (never substitute a 30s preview/freesound decoy!)
    const fullLengthDirective: StreamFormatInfo = {
      videoId: cleanId,
      url: '',
      mimeType: 'audio/mp4; codecs="mp4a.40.2"',
      bitrate: 160000,
      audioQuality: 'AUDIO_QUALITY_HIGH',
      expiresInSeconds: 21600,
      source: 'youtube_full_stream',
      isSigned: true,
      cipherDeobfuscated: true,
      requiresYouTubeEngine: true,
      expiresAt: Date.now() + 21600 * 1000,
    };
    this.streamCache.set(cleanId, fullLengthDirective);
    return fullLengthDirective;
  }

  /**
   * Search for online tracks and transform them directly into Track models.
   */
  async searchOnlineTracks(query: string, options?: SearchOptions): Promise<any[]> {
    const res = await this.catalog.search(query, options);
    return res.items.map((item) => ({
      id: item.id,
      youtubeId: item.youtubeId,
      title: item.title,
      artist: item.artist,
      album: item.album || (options?.mode === 'youtube' ? 'YouTube' : 'Online Discovery'),
      vibe: 'Top hits' as const,
      duration: item.durationSeconds || 210,
      durationFormatted: item.duration || '3:30',
      thumbnail: item.thumbnailUrl,
      fallbackAudio: item.streamUrl || undefined,
      source: item.source,
      isOnlineTrack: true,
    }));
  }

  async fetchSuggestionsBundle(
    options: {
      videoId?: string;
      q?: string;
      artist?: string;
      title?: string;
      vibe?: string;
      tuner?: string;
      source?: SuggestionSource;
      mode?: 'upnext' | 'radio';
      excludeIds?: string[];
      limit?: number;
    } = {}
  ): Promise<SuggestionsBundleResult> {
    const source: SuggestionSource =
      options.source === 'spotify' ? 'spotify' : options.source === 'ytm' ? 'ytm' : 'auto';
    const empty: SuggestionsBundleResult = {
      videoId: options.videoId?.trim() || undefined,
      source,
      resolvedSource: 'youtube_music',
      spotifyConfigured: false,
      spotifyMode: 'none',
      tracks: [],
      spotifyTracks: [],
    };
    if (typeof window === 'undefined') return empty;

    const params = new URLSearchParams();
    if (options.q) params.set('q', options.q);
    if (options.mode) params.set('mode', options.mode);
    if (options.artist) params.set('artist', options.artist);
    if (options.title) params.set('title', options.title);
    if (options.vibe) params.set('vibe', options.vibe);
    if (options.tuner && options.tuner !== 'all') params.set('tuner', options.tuner);
    if (source !== 'auto') params.set('source', source);
    if (options.limit && options.limit > 0) params.set('limit', String(options.limit));
    if (options.excludeIds && options.excludeIds.length > 0) {
      params.set('exclude', options.excludeIds.filter(Boolean).join(','));
    }

    const cleanId = options.videoId?.trim();
    const endpoint = cleanId
      ? `/api/suggestions/${encodeURIComponent(cleanId)}?${params.toString()}`
      : `/api/suggestions?${params.toString()}`;

    const candidates: string[] = [apiUrl(endpoint)];
    const workerRelayEndpoint = `https://fm-music.amrohanonly.workers.dev${endpoint}`;
    if (source === 'spotify' && !candidates[0].startsWith('https://fm-music.amrohanonly.workers.dev')) {
      candidates.push(workerRelayEndpoint);
    }

    let bestNonSpotify: SuggestionsBundleResult | null = null;
    for (const targetUrl of candidates) {
      try {
        const res = await fetchWithTimeout(targetUrl, {}, 15000);
        if (!res.ok) continue;
        const data = await res.json();
        const rawTracks = Array.isArray(data?.tracks) ? data.tracks : [];
        const rawSpotify = Array.isArray(data?.spotifyTracks) ? data.spotifyTracks : [];
        const mappedTracks = rawTracks.map((item: any) => mapApiTrackItem(item, 'Up Next'));
        const mappedSpotify = rawSpotify
          .filter((item: any) => item?.isSpotify !== false)
          .map((item: any) =>
            mapApiTrackItem({ ...item, isSpotify: true }, item?.spotifyPlaylist || 'Spotify Picks')
          );
        const result: SuggestionsBundleResult = {
          videoId: data?.videoId ? String(data.videoId) : cleanId || undefined,
          source: data?.source === 'spotify' ? 'spotify' : data?.source === 'ytm' ? 'ytm' : source,
          resolvedSource:
            data?.resolvedSource === 'spotify_api' ||
            data?.resolvedSource === 'spotify_embed' ||
            data?.resolvedSource === 'mixed'
              ? data.resolvedSource
              : 'youtube_music',
          spotifyConfigured: Boolean(data?.spotifyConfigured),
          spotifyMode:
            data?.spotifyMode === 'api' || data?.spotifyMode === 'public_embed'
              ? data.spotifyMode
              : 'none',
          spotifyPlaylist: data?.spotifyPlaylist ? String(data.spotifyPlaylist) : undefined,
          tracks: mappedTracks,
          spotifyTracks: mappedSpotify,
        };
        if (mappedSpotify.length > 0 || source !== 'spotify') {
          return result;
        }
        if (!bestNonSpotify && mappedTracks.length > 0) {
          bestNonSpotify = result;
        }
      } catch {
        // Try next candidate (e.g., Cloudflare Worker relay if local PC ISP blocked Spotify)
      }
    }
    return bestNonSpotify || empty;
  }

  async fetchSpotifySuggestions(
    options: {
      q?: string;
      artist?: string;
      title?: string;
      vibe?: string;
      tuner?: string;
      excludeIds?: string[];
      limit?: number;
    } = {}
  ): Promise<SuggestionsBundleResult> {
    return this.fetchSuggestionsBundle({ ...options, source: 'spotify' });
  }

  async fetchUpNextSuggestions(
    videoId: string,
    fallbackQuery = '',
    options: {
      mode?: 'upnext' | 'radio';
      artist?: string;
      title?: string;
      vibe?: string;
      tuner?: string;
      excludeIds?: string[];
    } = {}
  ): Promise<any[]> {
    const cleanId = videoId.trim();
    if (!cleanId || typeof window === 'undefined') return [];

    const params = new URLSearchParams();
    if (fallbackQuery) params.set('q', fallbackQuery);
    if (options.mode) params.set('mode', options.mode);
    if (options.artist) params.set('artist', options.artist);
    if (options.title) params.set('title', options.title);
    if (options.vibe) params.set('vibe', options.vibe);
    if (options.tuner && options.tuner !== 'all') params.set('tuner', options.tuner);
    if (options.excludeIds && options.excludeIds.length > 0) {
      params.set('exclude', options.excludeIds.filter(Boolean).join(','));
    }

    const requestKey = `${cleanId}::${params.toString()}`;
    const existing = this.upNextInFlight.get(requestKey);
    if (existing) return existing;

    const task = (async () => {
      try {
        const res = await fetchWithTimeout(
          apiUrl(`/api/suggestions/${encodeURIComponent(cleanId)}?${params.toString()}`),
          {},
          8000
        );
        if (res.ok) {
          const data = await res.json();
          const tracks = Array.isArray(data?.tracks) ? data.tracks : [];
          return tracks.map((item: any) => mapApiTrackItem(item, 'Up Next'));
        }
      } catch {
        // Ignore network timeout
      }
      return [];
    })();

    this.upNextInFlight.set(requestKey, task);
    try {
      return await task;
    } finally {
      this.upNextInFlight.delete(requestKey);
    }
  }

  async fetchRadioTracks(
    seedTrack: {
      id?: string;
      youtubeId?: string;
      title?: string;
      artist?: string;
      vibe?: string;
    },
    tuner = 'all'
  ): Promise<any[]> {
    if (typeof window === 'undefined') return [];
    const params = new URLSearchParams();
    if (seedTrack.youtubeId) params.set('videoId', seedTrack.youtubeId);
    if (seedTrack.title) params.set('title', seedTrack.title);
    if (seedTrack.artist) params.set('artist', seedTrack.artist);
    if (seedTrack.vibe) params.set('vibe', seedTrack.vibe);
    if (tuner && tuner !== 'all') params.set('tuner', tuner);
    params.set('q', `${seedTrack.artist || ''} ${seedTrack.title || ''}`.trim());

    const requestKey = params.toString();
    const existing = this.radioInFlight.get(requestKey);
    if (existing) return existing;

    const task = (async () => {
      try {
        const res = await fetchWithTimeout(apiUrl(`/api/radio?${requestKey}`), {}, 9000);
        if (res.ok) {
          const data = await res.json();
          const tracks = Array.isArray(data?.tracks) ? data.tracks : [];
          return tracks.map((item: any) => mapApiTrackItem(item, 'Radio'));
        }
      } catch {
        // Fallback to search if radio endpoint is busy
      }
      const q = `${seedTrack.artist || ''} ${seedTrack.title || ''} mix`.trim();
      if (q) {
        return this.searchOnlineTracks(q, { mode: 'songs' });
      }
      return [];
    })();

    this.radioInFlight.set(requestKey, task);
    try {
      return await task;
    } finally {
      this.radioInFlight.delete(requestKey);
    }
  }

  async fetchSearchSuggestions(query: string): Promise<string[]> {
    const clean = query.trim();
    if (!clean || typeof window === 'undefined') return [];
    const cacheKey = clean.toLowerCase();
    const cached = this.suggestionsCache.get(cacheKey);
    if (cached) return cached;

    const existing = this.suggestionsInFlight.get(cacheKey);
    if (existing) return existing;

    const task = (async () => {
      try {
        const res = await fetchWithTimeout(apiUrl(`/api/search-suggestions?q=${encodeURIComponent(clean)}`), {}, 3000);
        if (res.ok) {
          const data = await res.json();
          if (Array.isArray(data?.suggestions)) {
            const suggestions = data.suggestions.map((s: any) => String(s)).filter(Boolean);
            this.suggestionsCache.set(cacheKey, suggestions);
            return suggestions;
          }
        }
      } catch {
        // Ignore autocomplete timeout
      }
      return [];
    })();

    this.suggestionsInFlight.set(cacheKey, task);
    try {
      return await task;
    } finally {
      this.suggestionsInFlight.delete(cacheKey);
    }
  }

  async browseArtist(name: string, browseId?: string): Promise<ArtistDetailResult> {
    const fallbackResult: ArtistDetailResult = {
      browseId: browseId || '',
      name: name || 'Artist',
      description: '',
      thumbnailUrl: '',
      topSongs: [],
      albums: [],
    };
    if (typeof window === 'undefined') return fallbackResult;

    const params = new URLSearchParams();
    if (name) params.set('name', name);
    if (browseId) params.set('id', browseId);
    const cacheKey = `${(browseId || '').trim()}::${name.trim().toLowerCase()}`;
    const cached = this.artistCache.get(cacheKey);
    if (cached) return cached;

    const existing = this.artistInFlight.get(cacheKey);
    if (existing) return existing;

    const task = (async (): Promise<ArtistDetailResult> => {
      try {
        const res = await fetchWithTimeout(apiUrl(`/api/browse/artist?${params.toString()}`), {}, 9000);
        if (res.ok) {
          const data = await res.json();
          const topSongs: CatalogSearchItem[] = Array.isArray(data?.topSongs)
            ? data.topSongs.map((item: any) => mapCatalogTrackItem(item, name || 'Artist', 'Top Song'))
            : [];
          const result: ArtistDetailResult = {
            browseId: String(data?.browseId || browseId || ''),
            name: String(data?.name || name || 'Artist'),
            description: String(data?.description || ''),
            thumbnailUrl: String(data?.thumbnailUrl || topSongs[0]?.thumbnailUrl || ''),
            topSongs,
            albums: Array.isArray(data?.albums) ? data.albums : [],
          };
          if (result.topSongs.length > 0 || result.albums.length > 0) {
            this.artistCache.set(cacheKey, result);
          }
          return result;
        }
      } catch {
        // Fallback via searchOnlineTracks
      }
      const searchRes = await this.searchOnlineTracks(name);
      return {
        ...fallbackResult,
        topSongs: searchRes.map((t) => ({
          id: t.id,
          youtubeId: t.youtubeId,
          title: t.title,
          artist: t.artist,
          album: t.album,
          type: 'song',
          duration: t.durationFormatted,
          durationSeconds: t.duration,
          thumbnailUrl: t.thumbnail,
          source: 'youtube_music',
        })),
      };
    })();

    this.artistInFlight.set(cacheKey, task);
    try {
      return await task;
    } finally {
      this.artistInFlight.delete(cacheKey);
    }
  }

  async browseAlbum(title: string, artist: string, browseId?: string): Promise<AlbumDetailResult> {
    const fallbackResult: AlbumDetailResult = {
      browseId: browseId || '',
      title: title || 'Album',
      artist: artist || 'Artist',
      subtitle: '',
      thumbnailUrl: '',
      tracks: [],
    };
    if (typeof window === 'undefined') return fallbackResult;

    const params = new URLSearchParams();
    if (title) params.set('title', title);
    if (artist) params.set('artist', artist);
    if (browseId) params.set('id', browseId);
    const cacheKey = `${(browseId || '').trim()}::${title.trim().toLowerCase()}::${artist.trim().toLowerCase()}`;
    const cached = this.albumCache.get(cacheKey);
    if (cached) return cached;

    const existing = this.albumInFlight.get(cacheKey);
    if (existing) return existing;

    const task = (async (): Promise<AlbumDetailResult> => {
      try {
        const res = await fetchWithTimeout(apiUrl(`/api/browse/album?${params.toString()}`), {}, 9000);
        if (res.ok) {
          const data = await res.json();
          const tracks: CatalogSearchItem[] = Array.isArray(data?.tracks)
            ? data.tracks.map((item: any) =>
                mapCatalogTrackItem(item, artist || 'Artist', title || 'Album')
              )
            : [];
          const result: AlbumDetailResult = {
            browseId: String(data?.browseId || browseId || ''),
            title: String(data?.title || title || 'Album'),
            artist: String(data?.artist || artist || 'Artist'),
            subtitle: String(data?.subtitle || ''),
            thumbnailUrl: String(data?.thumbnailUrl || tracks[0]?.thumbnailUrl || ''),
            tracks,
          };
          if (result.tracks.length > 0) {
            this.albumCache.set(cacheKey, result);
          }
          return result;
        }
      } catch {
        // Fallback below
      }
      const searchRes = await this.searchOnlineTracks(`${title} ${artist}`.trim());
      return {
        ...fallbackResult,
        tracks: searchRes.map((t) => ({
          id: t.id,
          youtubeId: t.youtubeId,
          title: t.title,
          artist: t.artist,
          album: t.album,
          type: 'song',
          duration: t.durationFormatted,
          durationSeconds: t.duration,
          thumbnailUrl: t.thumbnail,
          source: 'youtube_music',
        })),
      };
    })();

    this.albumInFlight.set(cacheKey, task);
    try {
      return await task;
    } finally {
      this.albumInFlight.delete(cacheKey);
    }
  }

  async fetchRegionalCharts(region: string = 'ZZ'): Promise<{ region: string; label: string; tracks: any[] }> {
    const cleanRegion = ['ZZ', 'IN', 'US', 'GB'].includes(region.toUpperCase())
      ? region.toUpperCase()
      : 'ZZ';
    if (typeof window === 'undefined') {
      return { region: cleanRegion, label: 'Global', tracks: [] };
    }

    const cached = this.chartsCache.get(cleanRegion);
    if (cached) return cached;

    const existing = this.chartsInFlight.get(cleanRegion);
    if (existing) return existing;

    const task = (async () => {
      try {
        const res = await fetchWithTimeout(apiUrl(`/api/charts?region=${encodeURIComponent(cleanRegion)}`), {}, 9000);
        if (res.ok) {
          const data = await res.json();
          const tracks = Array.isArray(data?.tracks)
            ? data.tracks.map((item: any) => ({
                ...mapApiTrackItem(item, 'Charts'),
                artist: String(item.artist || 'Charts'),
                source: 'youtube_music',
                isOnlineTrack: true,
              }))
            : [];
          const result = {
            region: String(data?.region || cleanRegion),
            label: String(data?.label || 'Global'),
            tracks,
          };
          if (tracks.length > 0) {
            this.chartsCache.set(cleanRegion, result);
          }
          return result;
        }
      } catch {
        // Fallback below
      }
      const query =
        cleanRegion === 'IN'
          ? 'top 50 india hindi punjabi charts'
          : cleanRegion === 'US'
          ? 'us top 50 hits billboard'
          : cleanRegion === 'GB'
          ? 'uk top 40 official charts'
          : 'global top 50 music hits';
      const fallback = await this.searchOnlineTracks(query);
      const result = { region: cleanRegion, label: cleanRegion, tracks: fallback };
      if (fallback.length > 0) {
        this.chartsCache.set(cleanRegion, result);
      }
      return result;
    })();

    this.chartsInFlight.set(cleanRegion, task);
    try {
      return await task;
    } finally {
      this.chartsInFlight.delete(cleanRegion);
    }
  }

  close(): void {
    this.session.visitorData = null;
    this.visitorSession.isPublicBrowsingActive = false;
    this.visitorSession.statusMessage = 'Closed';
    this.streamCache.clear();
    this.streamInFlight.clear();
    this.upNextInFlight.clear();
    this.radioInFlight.clear();
    this.suggestionsCache.clear();
    this.suggestionsInFlight.clear();
    this.artistCache.clear();
    this.artistInFlight.clear();
    this.albumCache.clear();
    this.albumInFlight.clear();
    this.chartsCache.clear();
    this.chartsInFlight.clear();
    this.catalog.clearCache();
  }
}

export const musicNetworkClient = new MusicNetworkClient();

