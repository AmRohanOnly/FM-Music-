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
  source: 'youtube_music' | 'online_itunes' | 'youtube_video' | 'catalog';
}

export interface SearchResponse {
  query: string;
  items: CatalogSearchItem[];
  totalResults: number;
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

/**
 * Port of com.fmmusic.client.network.InnerTubeCatalogClient.
 * Provides live online music search across online catalogs and YouTube.
 */
export class InnerTubeCatalogClient {
  async search(query: string): Promise<SearchResponse> {
    if (!query || !query.trim()) {
      throw new Error('Search query must not be blank.');
    }

    const trimmed = query.trim();

    // 1. Check if the query is a direct YouTube URL or Video ID
    const directVideoId = parseYouTubeVideoId(trimmed);
    if (directVideoId) {
      try {
        const oembedRes = await fetch(
          `https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=${directVideoId}&format=json`,
          { signal: AbortSignal.timeout(3500) }
        );
        if (oembedRes.ok) {
          const oembedData = await oembedRes.json();
          return {
            query: trimmed,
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
        }
      } catch {
        // Fall through
      }

      return {
        query: trimmed,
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

    // 2. Primary: Query our backend YouTube Music InnerTube Search (/api/search)
    // Returns authentic full-length songs with real videoId, artist, album, and exact track duration
    if (typeof window !== 'undefined') {
      try {
        const apiRes = await fetch(apiUrl(`/api/search?q=${encodeURIComponent(trimmed)}`), {
          signal: AbortSignal.timeout(7000),
        });
        if (apiRes.ok) {
          const apiData = await apiRes.json();
          if (Array.isArray(apiData.items) && apiData.items.length > 0) {
            const items: CatalogSearchItem[] = apiData.items.map((item: any) => ({
              id: item.id || `ytm_${item.youtubeId}`,
              youtubeId: item.youtubeId,
              title: item.title || trimmed,
              artist: item.artist || 'YouTube Music Artist',
              album: item.album || 'Single',
              type: 'song',
              duration: item.duration || '3:30',
              durationSeconds: item.durationSeconds || 210,
              thumbnailUrl:
                item.thumbnailUrl || `https://i.ytimg.com/vi/${item.youtubeId}/hqdefault.jpg`,
              source: 'youtube_music',
            }));
            return {
              query: trimmed,
              items,
              totalResults: items.length,
            };
          }
        }
      } catch {
        // Fall through to metadata search
      }
    }

    // 3. Fallback: iTunes metadata search (kept only as metadata fallback when backend is unreachable)
    try {
      const itunesUrl = `https://itunes.apple.com/search?term=${encodeURIComponent(
        trimmed
      )}&entity=song&limit=15`;
      const res = await fetch(itunesUrl, { signal: AbortSignal.timeout(4500) });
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

          return {
            query: trimmed,
            items,
            totalResults: items.length,
          };
        }
      }
    } catch {
      // Fallback
    }

    return {
      query: trimmed,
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
  private streamCache = new Map<string, StreamFormatInfo>();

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
    if (cached && cached.url && Date.now() < cached.expiresAt - 60_000) {
      return cached;
    }
    return null;
  }

  async resolveAlternateVideoId(
    title: string,
    artist: string,
    excludeVideoId?: string
  ): Promise<string | null> {
    if (typeof window === 'undefined') return null;
    try {
      const q = `${title} ${artist}`.trim();
      const res = await fetch(
        apiUrl(
          `/api/resolve-track?q=${encodeURIComponent(q)}&exclude=${encodeURIComponent(excludeVideoId || '')}`
        ),
        { signal: AbortSignal.timeout(5000) }
      );
      if (res.ok) {
        const data = await res.json();
        return data?.track?.youtubeId || null;
      }
    } catch {
      // ignore
    }
    return null;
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
    options?: { title?: string; artist?: string; duration?: number; refresh?: boolean }
  ): Promise<StreamFormatInfo> {
    const cleanId = videoId.trim();
    if (!cleanId) {
      throw new Error('Video ID is required for stream extraction.');
    }

    // 1. Check in-memory cache
    const cached = !options?.refresh ? this.streamCache.get(cleanId) : undefined;
    if (cached && !cached.requiresYouTubeEngine && Date.now() < cached.expiresAt - 60_000) {
      return cached;
    }

    // Ensure player code is preloaded
    if (!this.isPlayerCodePreloaded()) {
      await this.preloadPlayerCode().catch(() => {});
    }

    // 2. Query server-side /api/stream/:videoId proxy (bypasses browser CORS)
    if (typeof window !== 'undefined') {
      let serverFallback: StreamFormatInfo | null = null;
      try {
        const params = new URLSearchParams();
        if (options?.refresh) params.set('refresh', '1');
        if (options?.title) params.set('title', options.title);
        if (options?.artist) params.set('artist', options.artist);
        if (options?.duration && options.duration > 0) {
          params.set('duration', String(Math.round(options.duration)));
        }
        const qs = params.toString();
        const res = await fetch(
          apiUrl(`/api/stream/${encodeURIComponent(cleanId)}${qs ? `?${qs}` : ''}`),
          {
            signal: AbortSignal.timeout(9000),
          }
        );
        if (res.ok) {
          const data: StreamFormatInfo = await res.json();
          if (!data.requiresYouTubeEngine) {
            this.streamCache.set(cleanId, data);
            return data;
          }
          serverFallback = data;
        }
      } catch {
        // Fall through
      }

      // 2b. Browser CORS-friendly ad-free 320kbps fallback when edge/server stream extraction returns no direct audio
      const browserSaavn = await resolveAdFreeSaavnStream({
        videoId: cleanId,
        title: options?.title,
        artist: options?.artist,
        durationSec: options?.duration,
        browserOnly: true,
      }).catch(() => null);
      if (browserSaavn) {
        const result: StreamFormatInfo = {
          videoId: cleanId,
          url: browserSaavn.url,
          proxyUrl: '',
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
    try {
      const response = await fetch('https://music.youtube.com/youtubei/v1/player', {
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
        signal: AbortSignal.timeout(4500),
      });

      if (response.ok) {
        const data = await response.json();
        const adaptiveFormats = data?.streamingData?.adaptiveFormats || [];
        const audioFormats = adaptiveFormats
          .filter((f: any) => typeof f.mimeType === 'string' && f.mimeType.startsWith('audio/'))
          .sort((a: any, b: any) => (b.bitrate || 0) - (a.bitrate || 0));

        let resolvedAudioUrl: string | null = null;
        let chosenAudioFormat: any = null;

        for (const format of audioFormats) {
          if (typeof format.url === 'string' && format.url.length > 0) {
            resolvedAudioUrl = cipherDeobfuscator.deobfuscateNParameter(format.url);
            chosenAudioFormat = format;
            break;
          } else if (format.signatureCipher || format.cipher) {
            const cipherStr = format.signatureCipher || format.cipher;
            const deobfuscated = cipherDeobfuscator.deobfuscateCipherUrl(cipherStr);
            if (deobfuscated) {
              resolvedAudioUrl = deobfuscated;
              chosenAudioFormat = format;
              break;
            }
          }
        }

        if (resolvedAudioUrl && chosenAudioFormat) {
          const expiresIn = parseInt(data.streamingData?.expiresInSeconds || '21600', 10);
          const durationSec = parseInt(data.videoDetails?.lengthSeconds || '210', 10);
          const approxMs = chosenAudioFormat.approxDurationMs
            ? parseInt(chosenAudioFormat.approxDurationMs, 10)
            : durationSec * 1000;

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
      // Fall through to Piped
    }

    // 4. Fallback to Piped stream extraction API
    const pipedEndpoints = [
      `https://pipedapi.kavin.rocks/streams/${encodeURIComponent(cleanId)}`,
      `https://api.piped.video/streams/${encodeURIComponent(cleanId)}`,
      `https://pipedapi.tokhmi.xyz/streams/${encodeURIComponent(cleanId)}`,
    ];

    for (const endpoint of pipedEndpoints) {
      try {
        const res = await fetch(endpoint, { signal: AbortSignal.timeout(3500) });
        if (res.ok) {
          const json = await res.json();
          const audioStreams = json?.audioStreams;
          if (Array.isArray(audioStreams) && audioStreams.length > 0) {
            const bestStream = [...audioStreams].sort(
              (a, b) => (b.bitrate || 0) - (a.bitrate || 0)
            )[0];

            if (bestStream?.url) {
              const durationSec = typeof json.duration === 'number' ? json.duration : 210;
              const result: StreamFormatInfo = {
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
              };
              this.streamCache.set(cleanId, result);
              return result;
            }
          }
        }
      } catch {
        // Try next endpoint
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
  async searchOnlineTracks(query: string): Promise<any[]> {
    const res = await this.catalog.search(query);
    return res.items.map((item) => ({
      id: item.id,
      youtubeId: item.youtubeId,
      title: item.title,
      artist: item.artist,
      album: item.album || 'Online Discovery',
      vibe: 'Top hits' as const,
      duration: item.durationSeconds || 210,
      durationFormatted: item.duration || '3:30',
      thumbnail: item.thumbnailUrl,
      fallbackAudio: item.streamUrl || undefined,
      source: item.source,
      isOnlineTrack: true,
    }));
  }

  async fetchUpNextSuggestions(
    videoId: string,
    fallbackQuery = '',
    options: { mode?: 'upnext' | 'radio'; artist?: string; title?: string; vibe?: string; tuner?: string } = {}
  ): Promise<any[]> {
    const cleanId = videoId.trim();
    if (!cleanId) return [];
    if (typeof window !== 'undefined') {
      try {
        const params = new URLSearchParams();
        if (fallbackQuery) params.set('q', fallbackQuery);
        if (options.mode) params.set('mode', options.mode);
        if (options.artist) params.set('artist', options.artist);
        if (options.title) params.set('title', options.title);
        if (options.vibe) params.set('vibe', options.vibe);
        if (options.tuner && options.tuner !== 'all') params.set('tuner', options.tuner);

        const res = await fetch(
          apiUrl(`/api/suggestions/${encodeURIComponent(cleanId)}?${params.toString()}`),
          { signal: AbortSignal.timeout(8000) }
        );
        if (res.ok) {
          const data = await res.json();
          const tracks = Array.isArray(data?.tracks) ? data.tracks : [];
          return tracks.map((item: any) => ({
            id: String(item.id || `ytm_${item.youtubeId}`),
            youtubeId: String(item.youtubeId || ''),
            title: String(item.title || 'Unknown Title'),
            artist: String(item.artist || 'YouTube Music'),
            album: String(item.album || 'Up Next'),
            vibe: 'Top hits' as const,
            duration: Number(item.durationSeconds) || 210,
            durationFormatted: String(item.duration || '3:30'),
            thumbnail: String(item.thumbnailUrl || ''),
          }));
        }
      } catch {
        // Ignore network timeout
      }
    }
    return [];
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
    try {
      const params = new URLSearchParams();
      if (seedTrack.youtubeId) params.set('videoId', seedTrack.youtubeId);
      if (seedTrack.title) params.set('title', seedTrack.title);
      if (seedTrack.artist) params.set('artist', seedTrack.artist);
      if (seedTrack.vibe) params.set('vibe', seedTrack.vibe);
      if (tuner && tuner !== 'all') params.set('tuner', tuner);
      params.set('q', `${seedTrack.artist || ''} ${seedTrack.title || ''}`.trim());

      const res = await fetch(apiUrl(`/api/radio?${params.toString()}`), {
        signal: AbortSignal.timeout(9000),
      });
      if (res.ok) {
        const data = await res.json();
        const tracks = Array.isArray(data?.tracks) ? data.tracks : [];
        return tracks.map((item: any) => ({
          id: String(item.id || `ytm_${item.youtubeId}`),
          youtubeId: String(item.youtubeId || ''),
          title: String(item.title || 'Unknown Title'),
          artist: String(item.artist || 'YouTube Music'),
          album: String(item.album || 'Radio'),
          vibe: 'Top hits' as const,
          duration: Number(item.durationSeconds) || 210,
          durationFormatted: String(item.duration || '3:30'),
          thumbnail: String(item.thumbnailUrl || ''),
        }));
      }
    } catch {
      // Fallback to search if radio endpoint is busy
    }
    const q = `${seedTrack.artist || ''} ${seedTrack.title || ''} mix`.trim();
    if (q) {
      return this.searchOnlineTracks(q);
    }
    return [];
  }

  async fetchSearchSuggestions(query: string): Promise<string[]> {
    const clean = query.trim();
    if (!clean || typeof window === 'undefined') return [];
    try {
      const res = await fetch(apiUrl(`/api/search-suggestions?q=${encodeURIComponent(clean)}`), {
        signal: AbortSignal.timeout(3000),
      });
      if (res.ok) {
        const data = await res.json();
        if (Array.isArray(data?.suggestions)) {
          return data.suggestions.map((s: any) => String(s)).filter(Boolean);
        }
      }
    } catch {
      // Ignore autocomplete timeout
    }
    return [];
  }

  async browseArtist(name: string, browseId?: string): Promise<ArtistDetailResult> {
    const params = new URLSearchParams();
    if (name) params.set('name', name);
    if (browseId) params.set('id', browseId);
    const fallbackResult: ArtistDetailResult = {
      browseId: browseId || '',
      name: name || 'Artist',
      description: '',
      thumbnailUrl: '',
      topSongs: [],
      albums: [],
    };
    if (typeof window === 'undefined') return fallbackResult;
    try {
      const res = await fetch(apiUrl(`/api/browse/artist?${params.toString()}`), {
        signal: AbortSignal.timeout(9000),
      });
      if (res.ok) {
        const data = await res.json();
        const topSongs: CatalogSearchItem[] = Array.isArray(data?.topSongs)
          ? data.topSongs.map((item: any) => ({
              id: String(item.id || `ytm_${item.youtubeId}`),
              youtubeId: String(item.youtubeId || ''),
              title: String(item.title || 'Unknown Title'),
              artist: String(item.artist || name || 'Artist'),
              album: String(item.album || 'Top Song'),
              type: 'song' as const,
              duration: String(item.duration || '3:30'),
              durationSeconds: Number(item.durationSeconds) || 210,
              thumbnailUrl: String(item.thumbnailUrl || ''),
              source: 'youtube_music' as const,
            }))
          : [];
        return {
          browseId: String(data?.browseId || browseId || ''),
          name: String(data?.name || name || 'Artist'),
          description: String(data?.description || ''),
          thumbnailUrl: String(data?.thumbnailUrl || topSongs[0]?.thumbnailUrl || ''),
          topSongs,
          albums: Array.isArray(data?.albums) ? data.albums : [],
        };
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
  }

  async browseAlbum(title: string, artist: string, browseId?: string): Promise<AlbumDetailResult> {
    const params = new URLSearchParams();
    if (title) params.set('title', title);
    if (artist) params.set('artist', artist);
    if (browseId) params.set('id', browseId);
    const fallbackResult: AlbumDetailResult = {
      browseId: browseId || '',
      title: title || 'Album',
      artist: artist || 'Artist',
      subtitle: '',
      thumbnailUrl: '',
      tracks: [],
    };
    if (typeof window === 'undefined') return fallbackResult;
    try {
      const res = await fetch(apiUrl(`/api/browse/album?${params.toString()}`), {
        signal: AbortSignal.timeout(9000),
      });
      if (res.ok) {
        const data = await res.json();
        const tracks: CatalogSearchItem[] = Array.isArray(data?.tracks)
          ? data.tracks.map((item: any) => ({
              id: String(item.id || `ytm_${item.youtubeId}`),
              youtubeId: String(item.youtubeId || ''),
              title: String(item.title || 'Unknown Title'),
              artist: String(item.artist || artist || 'Artist'),
              album: String(item.album || title || 'Album'),
              type: 'song' as const,
              duration: String(item.duration || '3:30'),
              durationSeconds: Number(item.durationSeconds) || 210,
              thumbnailUrl: String(item.thumbnailUrl || ''),
              source: 'youtube_music' as const,
            }))
          : [];
        return {
          browseId: String(data?.browseId || browseId || ''),
          title: String(data?.title || title || 'Album'),
          artist: String(data?.artist || artist || 'Artist'),
          subtitle: String(data?.subtitle || ''),
          thumbnailUrl: String(data?.thumbnailUrl || tracks[0]?.thumbnailUrl || ''),
          tracks,
        };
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
  }

  async fetchRegionalCharts(region: string = 'ZZ'): Promise<{ region: string; label: string; tracks: any[] }> {
    const cleanRegion = ['ZZ', 'IN', 'US', 'GB'].includes(region.toUpperCase())
      ? region.toUpperCase()
      : 'ZZ';
    if (typeof window === 'undefined') {
      return { region: cleanRegion, label: 'Global', tracks: [] };
    }
    try {
      const res = await fetch(apiUrl(`/api/charts?region=${encodeURIComponent(cleanRegion)}`), {
        signal: AbortSignal.timeout(9000),
      });
      if (res.ok) {
        const data = await res.json();
        const tracks = Array.isArray(data?.tracks)
          ? data.tracks.map((item: any) => ({
              id: String(item.id || `ytm_${item.youtubeId}`),
              youtubeId: String(item.youtubeId || ''),
              title: String(item.title || 'Unknown Title'),
              artist: String(item.artist || 'Charts'),
              album: String(item.album || 'Charts'),
              vibe: 'Top hits' as const,
              duration: Number(item.durationSeconds) || 210,
              durationFormatted: String(item.duration || '3:30'),
              thumbnail: String(item.thumbnailUrl || ''),
              source: 'youtube_music',
              isOnlineTrack: true,
            }))
          : [];
        return {
          region: String(data?.region || cleanRegion),
          label: String(data?.label || 'Global'),
          tracks,
        };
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
    return { region: cleanRegion, label: cleanRegion, tracks: fallback };
  }

  close(): void {
    this.session.visitorData = null;
    this.visitorSession.isPublicBrowsingActive = false;
    this.visitorSession.statusMessage = 'Closed';
    this.streamCache.clear();
  }
}

export const musicNetworkClient = new MusicNetworkClient();

