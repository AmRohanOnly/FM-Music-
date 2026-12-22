import { apiUrl } from '../services/apiBase';
import { musicNetworkClient } from '../services/musicNetworkClient';
import type { SearchMode } from './SearchModeToggle';
import type { SpotifyMode, TrackWithSource } from './SpotifySuggestionsSection';

export interface SuggestionsBundle {
  videoId?: string;
  source: 'auto' | 'spotify' | 'ytm';
  resolvedSource: 'spotify_api' | 'spotify_embed' | 'youtube_music' | 'mixed';
  spotifyConfigured: boolean;
  spotifyMode: SpotifyMode;
  spotifyPlaylist?: string;
  tracks: TrackWithSource[];
  spotifyTracks: TrackWithSource[];
}

function mapRawTrackItem(item: any, defaultAlbum: string, defaultSource?: string): TrackWithSource {
  const youtubeId = String(item?.youtubeId || '');
  const durationSec = Number(item?.durationSeconds ?? item?.duration) || 210;
  const mins = Math.floor(durationSec / 60);
  const secs = Math.floor(durationSec % 60);
  const durationFormatted =
    typeof item?.durationFormatted === 'string' && item.durationFormatted
      ? item.durationFormatted
      : typeof item?.duration === 'string' && item.duration.includes(':')
        ? item.duration
        : `${mins}:${secs < 10 ? '0' : ''}${secs}`;

  const rawSource = item?.source ? String(item.source) : defaultSource;
  const isSpotify =
    item?.isSpotify === true ||
    rawSource === 'spotify_api' ||
    rawSource === 'spotify_embed' ||
    rawSource === 'spotify';

  return {
    id: String(item?.id || (youtubeId ? `ytm_${youtubeId}` : `sp_${item?.spotifyId || item?.title || Math.random()}`)),
    youtubeId,
    title: String(item?.title || 'Unknown Title'),
    artist: String(item?.artist || 'Unknown Artist'),
    album: String(item?.album || defaultAlbum),
    vibe: 'Top hits',
    duration: durationSec,
    durationFormatted,
    thumbnail: String(item?.thumbnail || item?.thumbnailUrl || ''),
    fallbackAudio: item?.fallbackAudio || item?.streamUrl || undefined,
    source: rawSource,
    isSpotify: item?.isSpotify === false ? false : isSpotify,
    spotifyUrl: item?.spotifyUrl ? String(item.spotifyUrl) : undefined,
    spotifyPlaylist: item?.spotifyPlaylist ? String(item.spotifyPlaylist) : undefined,
  };
}

type ExtendedNetworkClient = typeof musicNetworkClient & {
  searchOnlineTracks: (query: string, options?: { mode?: SearchMode; limit?: number }) => Promise<any[]>;
  fetchSpotifySuggestions?: (params?: {
    q?: string;
    artist?: string;
    title?: string;
    vibe?: string;
    tuner?: string;
    excludeIds?: string[];
    limit?: number;
  }) => Promise<any>;
  fetchSuggestionsBundle?: (params: {
    videoId?: string;
    q?: string;
    artist?: string;
    title?: string;
    vibe?: string;
    tuner?: string;
    source?: 'auto' | 'spotify' | 'ytm';
    mode?: 'upnext' | 'radio';
    excludeIds?: string[];
    limit?: number;
  }) => Promise<any>;
};

const clientExt = musicNetworkClient as ExtendedNetworkClient;

/**
 * Runs search respecting SearchMode ('songs' | 'youtube').
 * Works seamlessly both standalone and when merged with @backend-search-rec's updated client.
 */
export async function searchTracksWithMode(
  query: string,
  mode: SearchMode,
  limit?: number
): Promise<TrackWithSource[]> {
  const trimmed = query.trim();
  if (!trimmed) return [];

  // For direct URLs/video IDs or when client supports options, prefer client method for 'songs'
  if (mode === 'songs' && !limit) {
    try {
      const items = await clientExt.searchOnlineTracks(trimmed, { mode: 'songs' });
      return Array.isArray(items)
        ? items.map((item) => mapRawTrackItem(item, 'Online Discovery', 'youtube_music'))
        : [];
    } catch {
      return [];
    }
  }

  // Explicitly pass mode to backend /api/search so 'youtube' mode never gets silently dropped
  if (typeof window !== 'undefined') {
    try {
      const params = new URLSearchParams({ q: trimmed, mode });
      if (limit && limit > 0) params.set('limit', String(limit));
      const res = await fetch(apiUrl(`/api/search?${params.toString()}`), {
        signal: AbortSignal.timeout(8000),
      });
      if (res.ok) {
        const data = await res.json();
        const rawItems = Array.isArray(data?.items) ? data.items : [];
        if (rawItems.length > 0) {
          const fallbackSrc = mode === 'youtube' ? 'youtube_video' : 'youtube_music';
          return rawItems.map((item: any) =>
            mapRawTrackItem(
              item,
              mode === 'youtube' ? 'YouTube Video' : 'Online Discovery',
              fallbackSrc
            )
          );
        }
      }
    } catch {
      // Fall through to musicNetworkClient
    }
  }

  const items = await clientExt.searchOnlineTracks(trimmed, { mode, limit });
  return Array.isArray(items)
    ? items.map((item) =>
        mapRawTrackItem(item, mode === 'youtube' ? 'YouTube Video' : 'Online Discovery')
      )
    : [];
}

/**
 * Fetches optimized & Spotify-sourced suggestions using @backend-search-rec's contract,
 * with safe fallback when the backend doesn't return optional Spotify fields yet.
 */
export async function fetchSuggestionsWithSpotify(params: {
  videoId?: string;
  q?: string;
  artist?: string;
  title?: string;
  vibe?: string;
  tuner?: string;
  source?: 'auto' | 'spotify' | 'ytm';
  excludeIds?: string[];
  limit?: number;
} = {}): Promise<SuggestionsBundle> {
  const requestedSource = params.source || 'auto';
  const fallbackEmpty: SuggestionsBundle = {
    source: requestedSource,
    resolvedSource: 'youtube_music',
    spotifyConfigured: false,
    spotifyMode: 'none',
    tracks: [],
    spotifyTracks: [],
  };

  if (typeof window === 'undefined') return fallbackEmpty;

  try {
    let raw: any = null;
    if (requestedSource === 'spotify' && typeof clientExt.fetchSpotifySuggestions === 'function') {
      raw = await clientExt.fetchSpotifySuggestions({
        q: params.q,
        artist: params.artist,
        title: params.title,
        vibe: params.vibe,
        tuner: params.tuner,
        excludeIds: params.excludeIds,
        limit: params.limit,
      });
    } else if (typeof clientExt.fetchSuggestionsBundle === 'function') {
      raw = await clientExt.fetchSuggestionsBundle({
        videoId: params.videoId,
        q: params.q,
        artist: params.artist,
        title: params.title,
        vibe: params.vibe,
        tuner: params.tuner,
        source: requestedSource,
        excludeIds: params.excludeIds,
        limit: params.limit,
      });
    } else {
      const qs = new URLSearchParams();
      if (params.videoId) qs.set('videoId', params.videoId);
      if (params.q) qs.set('q', params.q);
      if (params.artist) qs.set('artist', params.artist);
      if (params.title) qs.set('title', params.title);
      if (params.vibe) qs.set('vibe', params.vibe);
      if (params.tuner && params.tuner !== 'all') qs.set('tuner', params.tuner);
      qs.set('source', requestedSource);
      if (params.excludeIds && params.excludeIds.length > 0) {
        qs.set('exclude', params.excludeIds.join(','));
      }
      if (params.limit && params.limit > 0) {
        qs.set('limit', String(params.limit));
      }
      const res = await fetch(apiUrl(`/api/suggestions?${qs.toString()}`), {
        signal: AbortSignal.timeout(15000),
      });
      if (!res.ok) return fallbackEmpty;
      raw = await res.json();
    }

    if (!raw || typeof raw !== 'object') return fallbackEmpty;

    const tracks = Array.isArray(raw.tracks)
      ? raw.tracks.map((item: any) => mapRawTrackItem(item, 'Suggested Next'))
      : [];
    const spotifyTracks = Array.isArray(raw.spotifyTracks)
      ? raw.spotifyTracks
          .map((item: any) => mapRawTrackItem(item, raw.spotifyPlaylist || 'Spotify'))
          .filter(
            (t: TrackWithSource) =>
              t.isSpotify === true ||
              t.source === 'spotify_api' ||
              t.source === 'spotify_embed'
          )
      : [];

    const spotifyMode: SpotifyMode =
      raw.spotifyMode === 'api' || raw.spotifyMode === 'public_embed' || raw.spotifyMode === 'none'
        ? raw.spotifyMode
        : spotifyTracks.length > 0
          ? raw.spotifyConfigured
            ? 'api'
            : 'public_embed'
          : 'none';

    const resolvedSource =
      raw.resolvedSource === 'spotify_api' ||
      raw.resolvedSource === 'spotify_embed' ||
      raw.resolvedSource === 'youtube_music' ||
      raw.resolvedSource === 'mixed'
        ? raw.resolvedSource
        : spotifyMode === 'api'
          ? 'spotify_api'
          : spotifyMode === 'public_embed'
            ? 'spotify_embed'
            : 'youtube_music';

    return {
      videoId: typeof raw.videoId === 'string' ? raw.videoId : params.videoId,
      source: requestedSource,
      resolvedSource,
      spotifyConfigured: Boolean(raw.spotifyConfigured),
      spotifyMode,
      spotifyPlaylist: typeof raw.spotifyPlaylist === 'string' ? raw.spotifyPlaylist : undefined,
      tracks,
      spotifyTracks,
    };
  } catch {
    return fallbackEmpty;
  }
}
