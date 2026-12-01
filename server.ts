import express from 'express';
import path from 'path';
import fs from 'fs';
import { fileURLToPath } from 'url';
import { Readable } from 'stream';
import type { Server } from 'http';
import { cipherDeobfuscator } from './src/services/cipherDeobfuscator.ts';

const currentDir =
  typeof __dirname !== 'undefined' && __dirname
    ? __dirname
    : path.dirname(fileURLToPath(import.meta.url));

const USER_AGENT =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

interface ParsedMusicTrack {
  id: string;
  youtubeId: string;
  title: string;
  artist: string;
  album: string;
  duration: string;
  durationSeconds: number;
  thumbnailUrl: string;
  source: 'youtube_music' | 'youtube_video';
}

function parseDurationToSeconds(durationText: string): number {
  const parts = durationText
    .trim()
    .split(':')
    .map((p) => parseInt(p, 10));
  if (parts.some((n) => Number.isNaN(n))) return 210;
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  return 210;
}

function upgradeThumbnailUrl(url: string, videoId: string): string {
  if (!url) return `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`;
  return url
    .replace(/w\d+-h\d+-l\d+-rj/, 'w544-h544-l90-rj')
    .replace(/=w\d+-h\d+/, '=w544-h544')
    .replace(/=s\d+/, '=s544');
}

async function searchYouTubeMusic(query: string, limit = 20): Promise<ParsedMusicTrack[]> {
  const results: ParsedMusicTrack[] = [];
  const seenIds = new Set<string>();

  // 1. Primary: YouTube Music InnerTube Search (Songs filter: EgWKAQIIAWoMEAMQBBAJEAoQBRAV)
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
        params: 'EgWKAQIIAWoMEAMQBBAJEAoQBRAV',
      }),
      signal: AbortSignal.timeout(6000),
    });

    if (res.ok) {
      const data = await res.json();
      const tabs = data?.contents?.tabbedSearchResultsRenderer?.tabs || [];
      const sections = tabs[0]?.tabRenderer?.content?.sectionListRenderer?.contents || [];

      for (const sec of sections) {
        const shelfContents = sec?.musicShelfRenderer?.contents || [];
        for (const entry of shelfContents) {
          const item = entry?.musicResponsiveListItemRenderer;
          if (!item) continue;

          const videoId: string | undefined =
            item?.playlistItemData?.videoId ||
            item?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer
              ?.playNavigationEndpoint?.watchEndpoint?.videoId;

          if (!videoId || seenIds.has(videoId)) continue;

          const flexCols = item?.flexColumns || [];
          const titleRuns = flexCols[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
          const title = titleRuns.map((r: { text?: string }) => r.text || '').join('').trim();
          if (!title) continue;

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

          // Remove leading "Song" / "Video" badge if present
          if (segments[0] && /^(Song|Video|Single|EP)$/i.test(segments[0])) {
            segments.shift();
          }

          const artist = segments[0] || 'YouTube Music Artist';
          const album = segments.length > 1 ? segments.slice(1).join(' • ') : 'Single';

          const thumbs = item?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
          const rawThumb = thumbs[thumbs.length - 1]?.url || '';
          const thumbnailUrl = upgradeThumbnailUrl(rawThumb, videoId);

          seenIds.add(videoId);
          results.push({
            id: `ytm_${videoId}`,
            youtubeId: videoId,
            title,
            artist,
            album,
            duration,
            durationSeconds,
            thumbnailUrl,
            source: 'youtube_music',
          });

          if (results.length >= limit) break;
        }
        if (results.length >= limit) break;
      }
    }
  } catch {
    // Fall through to general YouTube search
  }

  // 2. Fallback: General YouTube Music search without Songs filter (covers podcasts/covers/remixes)
  if (results.length === 0) {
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
        }),
        signal: AbortSignal.timeout(6000),
      });

      if (res.ok) {
        const data = await res.json();
        const tabs = data?.contents?.tabbedSearchResultsRenderer?.tabs || [];
        const sections = tabs[0]?.tabRenderer?.content?.sectionListRenderer?.contents || [];

        for (const sec of sections) {
          const shelfContents = sec?.musicShelfRenderer?.contents || [];
          for (const entry of shelfContents) {
            const item = entry?.musicResponsiveListItemRenderer;
            if (!item) continue;
            const videoId: string | undefined =
              item?.playlistItemData?.videoId ||
              item?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer
                ?.playNavigationEndpoint?.watchEndpoint?.videoId;
            if (!videoId || seenIds.has(videoId)) continue;

            const flexCols = item?.flexColumns || [];
            const title = (flexCols[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [])
              .map((r: { text?: string }) => r.text || '')
              .join('')
              .trim();
            if (!title) continue;

            const subText = (flexCols[1]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [])
              .map((r: { text?: string }) => r.text || '')
              .join('')
              .trim();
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

            const thumbs = item?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
            const rawThumb = thumbs[thumbs.length - 1]?.url || '';
            seenIds.add(videoId);
            results.push({
              id: `ytm_${videoId}`,
              youtubeId: videoId,
              title,
              artist: segments[0] || 'YouTube Music',
              album: segments.slice(1).join(' • ') || 'YouTube Music',
              duration,
              durationSeconds,
              thumbnailUrl: upgradeThumbnailUrl(rawThumb, videoId),
              source: 'youtube_music',
            });
            if (results.length >= limit) break;
          }
          if (results.length >= limit) break;
        }
      }
    } catch {
      // ignore
    }
  }

  return results;
}

let cachedVisitorToken: string | null = null;
let visitorTokenFetchedAt = 0;

async function ensureVisitorToken(): Promise<string | null> {
  if (cachedVisitorToken && Date.now() - visitorTokenFetchedAt < 30 * 60_000) {
    return cachedVisitorToken;
  }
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
}

function collectPanelVideoRenderers(node: unknown, out: ParsedMusicTrack[], seenIds: Set<string>): void {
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
      const durationText = String(r.lengthText?.runs?.[0]?.text || '3:30').trim();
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

const suggestionsCache = new Map<string, ParsedMusicTrack[]>();

async function fetchUpNextSuggestions(videoId: string, fallbackQuery?: string): Promise<ParsedMusicTrack[]> {
  const cleanId = videoId.trim();
  if (!cleanId) return [];
  const cached = suggestionsCache.get(cleanId);
  if (cached && cached.length > 0) return cached;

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
      const tracks: ParsedMusicTrack[] = [];
      const seen = new Set<string>([cleanId]);
      collectPanelVideoRenderers(data, tracks, seen);
      if (tracks.length > 0) {
        const sliced = tracks.slice(0, 20);
        suggestionsCache.set(cleanId, sliced);
        return sliced;
      }
    }
  } catch {
    // Fall through to search fallback
  }

  if (fallbackQuery && fallbackQuery.trim()) {
    const searchItems = await searchYouTubeMusic(fallbackQuery.trim(), 12);
    const filtered = searchItems.filter((t) => t.youtubeId !== cleanId);
    if (filtered.length > 0) {
      suggestionsCache.set(cleanId, filtered);
      return filtered;
    }
  }

  return [];
}

interface ExtractedStreamEntry {
  videoId: string;
  url: string;
  mimeType: string;
  bitrate: number;
  audioQuality: string;
  itag?: number;
  contentLength?: string;
  approxDurationMs: number;
  source: string;
  isSigned: boolean;
  cipherDeobfuscated: boolean;
  userAgent: string;
  expiresAt: number;
}

const serverStreamCache = new Map<string, ExtractedStreamEntry>();

async function extractBestAudioStream(
  cleanId: string,
  forceRefresh = false
): Promise<ExtractedStreamEntry | null> {
  if (!forceRefresh) {
    const cached = serverStreamCache.get(cleanId);
    if (cached && cached.url && Date.now() < cached.expiresAt - 60_000) {
      return cached;
    }
  }
  serverStreamCache.delete(cleanId);

  if (!cipherDeobfuscator.getPreloadStatus().isPreloaded) {
    await cipherDeobfuscator.preloadPlayerCode().catch(() => {});
  }
  const visitorToken = await ensureVisitorToken();

  const visionProfiles = [
    {
      label: 'innertube_visionos_01',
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
  ];

  for (const profile of visionProfiles) {
    try {
      const response = await fetch('https://music.youtube.com/youtubei/v1/player?prettyPrint=false', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'User-Agent': profile.userAgent,
          'X-Goog-Api-Format-Version': '1',
          'X-YouTube-Client-Name': profile.clientId,
          'X-YouTube-Client-Version': profile.clientVersion,
          Origin: 'https://music.youtube.com',
          Referer: 'https://music.youtube.com/',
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
        signal: AbortSignal.timeout(5500),
      });

      if (response.ok) {
        const data = (await response.json()) as any;
        const adaptive = Array.isArray(data?.streamingData?.adaptiveFormats)
          ? data.streamingData.adaptiveFormats
          : [];
        const audioFormats = adaptive
          .filter((f: any) => typeof f?.mimeType === 'string' && f.mimeType.startsWith('audio/'))
          .sort((a: any, b: any) => {
            const aMp4 = String(a.mimeType).includes('audio/mp4') ? 1 : 0;
            const bMp4 = String(b.mimeType).includes('audio/mp4') ? 1 : 0;
            if (aMp4 !== bMp4) return bMp4 - aMp4;
            return (b.bitrate || 0) - (a.bitrate || 0);
          });

        for (const format of audioFormats) {
          let resolvedUrl: string | null = null;
          let cipherDeobfuscated = false;
          if (typeof format.url === 'string' && format.url.length > 0) {
            resolvedUrl = cipherDeobfuscator.deobfuscateNParameter(format.url);
          } else if (format.signatureCipher || format.cipher) {
            resolvedUrl = cipherDeobfuscator.deobfuscateCipherUrl(format.signatureCipher || format.cipher);
            cipherDeobfuscated = true;
          }
          if (resolvedUrl) {
            const expiresIn = parseInt(data.streamingData?.expiresInSeconds || '21600', 10);
            const durationSec = parseInt(data.videoDetails?.lengthSeconds || '210', 10);
            const approxDurationMs = format.approxDurationMs
              ? parseInt(format.approxDurationMs, 10)
              : durationSec * 1000;
            const entry: ExtractedStreamEntry = {
              videoId: cleanId,
              url: resolvedUrl,
              mimeType: format.mimeType || 'audio/mp4; codecs="mp4a.40.2"',
              bitrate: format.bitrate || 128000,
              audioQuality: format.audioQuality || 'AUDIO_QUALITY_MEDIUM',
              itag: format.itag,
              contentLength: format.contentLength ? String(format.contentLength) : undefined,
              approxDurationMs,
              source: profile.label,
              isSigned: true,
              cipherDeobfuscated,
              userAgent: profile.userAgent,
              expiresAt: Date.now() + expiresIn * 1000,
            };
            serverStreamCache.set(cleanId, entry);
            return entry;
          }
        }
      }
    } catch {
      // Try next profile
    }
  }

  // Fallback: WEB_REMIX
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
      const adaptiveFormats = data?.streamingData?.adaptiveFormats || [];
      const audioFormats = adaptiveFormats
        .filter((f: { mimeType?: string }) => typeof f.mimeType === 'string' && f.mimeType.startsWith('audio/'))
        .sort((a: { bitrate?: number }, b: { bitrate?: number }) => (b.bitrate || 0) - (a.bitrate || 0));

      for (const format of audioFormats) {
        let resolvedAudioUrl: string | null = null;
        let cipherDeobfuscated = false;

        if (typeof format.url === 'string' && format.url.length > 0) {
          resolvedAudioUrl = cipherDeobfuscator.deobfuscateNParameter(format.url);
        } else if (format.signatureCipher || format.cipher) {
          const cipherStr = format.signatureCipher || format.cipher;
          resolvedAudioUrl = cipherDeobfuscator.deobfuscateCipherUrl(cipherStr);
          cipherDeobfuscated = true;
        }

        if (resolvedAudioUrl) {
          const expiresIn = parseInt(data.streamingData?.expiresInSeconds || '21600', 10);
          const durationSec = parseInt(data.videoDetails?.lengthSeconds || '210', 10);
          const approxDurationMs = format.approxDurationMs
            ? parseInt(format.approxDurationMs, 10)
            : durationSec * 1000;
          const entry: ExtractedStreamEntry = {
            videoId: cleanId,
            url: resolvedAudioUrl,
            mimeType: format.mimeType || 'audio/mp4; codecs="mp4a.40.2"',
            bitrate: format.bitrate || 128000,
            audioQuality: format.audioQuality || 'AUDIO_QUALITY_MEDIUM',
            itag: format.itag,
            contentLength: format.contentLength ? String(format.contentLength) : undefined,
            approxDurationMs,
            source: 'innertube_player',
            isSigned: true,
            cipherDeobfuscated,
            userAgent: USER_AGENT,
            expiresAt: Date.now() + expiresIn * 1000,
          };
          serverStreamCache.set(cleanId, entry);
          return entry;
        }
      }
    }
  } catch {
    // Fall through to Piped
  }

  // Fallback: Piped API
  const pipedEndpoints = [
    `https://pipedapi.kavin.rocks/streams/${encodeURIComponent(cleanId)}`,
    `https://api.piped.video/streams/${encodeURIComponent(cleanId)}`,
    `https://pipedapi.tokhmi.xyz/streams/${encodeURIComponent(cleanId)}`,
  ];

  for (const endpoint of pipedEndpoints) {
    try {
      const r = await fetch(endpoint, { signal: AbortSignal.timeout(3000) });
      if (r.ok) {
        const json = (await r.json()) as any;
        const audioStreams = json?.audioStreams;
        if (Array.isArray(audioStreams) && audioStreams.length > 0) {
          const bestStream = [...audioStreams].sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0))[0];
          if (bestStream?.url) {
            const durationSec = typeof json.duration === 'number' ? json.duration : 210;
            const entry: ExtractedStreamEntry = {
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
            };
            serverStreamCache.set(cleanId, entry);
            return entry;
          }
        }
      }
    } catch {
      // Try next
    }
  }

  return null;
}

export interface StartServerOptions {
  port?: number;
  host?: string;
  staticDistDir?: string;
  forceProdStatic?: boolean;
  githubRepo?: string;
  appVersion?: string;
}

export async function startServer(
  options: StartServerOptions = {}
): Promise<{ app: express.Express; server: Server; port: number }> {
  const app = express();
  app.use(express.json());

  // 1. Live YouTube Music Full-Length Song Search
  app.get('/api/search', async (req, res) => {
    const query = String(req.query.q || '').trim();
    if (!query) {
      return res.status(400).json({ error: 'Search query is required' });
    }

    try {
      const items = await searchYouTubeMusic(query, 20);
      return res.json({
        query,
        totalResults: items.length,
        items,
      });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Search failed';
      return res.status(500).json({ error: message, items: [] });
    }
  });

  // 2. Resolve an embeddable alternate YouTube video ID for a song title + artist
  app.get('/api/resolve-track', async (req, res) => {
    const query = String(req.query.q || '').trim();
    const exclude = String(req.query.exclude || '').trim();
    if (!query) {
      return res.status(400).json({ error: 'Query is required' });
    }

    try {
      const items = await searchYouTubeMusic(query, 8);
      for (const item of items) {
        if (item.youtubeId === exclude) continue;
        try {
          const oe = await fetch(
            `https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=${item.youtubeId}&format=json`,
            { signal: AbortSignal.timeout(2500) }
          );
          if (oe.ok) {
            return res.json({ found: true, track: item });
          }
        } catch {
          // try next candidate
        }
      }
      return res.json({ found: false, track: items[0] || null });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Resolve failed';
      return res.status(500).json({ found: false, error: message });
    }
  });

  // 2b. YouTube Music /next Up Next Suggestions Endpoint
  app.get('/api/suggestions/:videoId', async (req, res) => {
    const cleanId = String(req.params.videoId || '').trim();
    const q = String(req.query.q || '').trim();
    if (!cleanId) {
      return res.json({ tracks: [] });
    }
    try {
      const tracks = await fetchUpNextSuggestions(cleanId, q);
      return res.json({ videoId: cleanId, tracks });
    } catch {
      return res.json({ videoId: cleanId, tracks: [] });
    }
  });

  // 3. Server-side InnerTube / VISIONOS / Piped player stream extractor
  app.get('/api/stream/:videoId', async (req, res) => {
    const cleanId = String(req.params.videoId || '').trim();
    if (!cleanId) {
      return res.status(400).json({ error: 'videoId is required' });
    }

    const forceRefresh = req.query.refresh === '1';
    const entry = await extractBestAudioStream(cleanId, forceRefresh);
    if (entry) {
      return res.json({
        videoId: entry.videoId,
        url: entry.url,
        proxyUrl: `/api/audio-proxy/${encodeURIComponent(entry.videoId)}`,
        mimeType: entry.mimeType,
        bitrate: entry.bitrate,
        audioQuality: entry.audioQuality,
        itag: entry.itag,
        contentLength: entry.contentLength,
        expiresInSeconds: Math.max(60, Math.round((entry.expiresAt - Date.now()) / 1000)),
        approxDurationMs: entry.approxDurationMs,
        source: entry.source,
        isSigned: entry.isSigned,
        cipherDeobfuscated: entry.cipherDeobfuscated,
        expiresAt: entry.expiresAt,
      });
    }

    return res.json({
      videoId: cleanId,
      url: '',
      proxyUrl: '',
      mimeType: 'audio/mp4; codecs="mp4a.40.2"',
      bitrate: 160000,
      audioQuality: 'AUDIO_QUALITY_HIGH',
      expiresInSeconds: 21600,
      source: 'youtube_full_stream',
      isSigned: true,
      cipherDeobfuscated: true,
      requiresYouTubeEngine: true,
      expiresAt: Date.now() + 21600 * 1000,
    });
  });

  // 3b. Local CORS-free Bounded-Range Audio Stream Proxy (matches Android 403 cutoff bypass + unlocks Web Audio EQ)
  app.get('/api/audio-proxy/:videoId', async (req, res) => {
    const cleanId = String(req.params.videoId || '').trim();
    if (!cleanId) {
      return res.status(400).end();
    }

    let entry = await extractBestAudioStream(cleanId, false);
    if (!entry) {
      return res.status(404).json({ error: 'Stream unavailable' });
    }

    const rawRange = String(req.headers.range || '').trim();
    const chunkCapBytes = 512 * 1024;
    let forwardRangeHeader: string | undefined;

    if (rawRange.startsWith('bytes=')) {
      const spec = rawRange.slice(6).split(',')[0]?.trim() || '';
      const dashIdx = spec.indexOf('-');
      if (dashIdx !== -1) {
        const startStr = spec.slice(0, dashIdx).trim();
        const endStr = spec.slice(dashIdx + 1).trim();
        const startByte = parseInt(startStr, 10);
        if (Number.isFinite(startByte) && startByte >= 0) {
          const requestedEnd = endStr ? parseInt(endStr, 10) : NaN;
          const totalKnown = entry.contentLength ? parseInt(entry.contentLength, 10) : NaN;
          let cappedEnd = Number.isFinite(requestedEnd)
            ? Math.min(requestedEnd, startByte + chunkCapBytes - 1)
            : startByte + chunkCapBytes - 1;
          if (Number.isFinite(totalKnown) && totalKnown > 0) {
            cappedEnd = Math.min(cappedEnd, totalKnown - 1);
          }
          if (cappedEnd >= startByte) {
            forwardRangeHeader = `bytes=${startByte}-${cappedEnd}`;
          }
        }
      }
    } else if (entry.contentLength) {
      const totalKnown = parseInt(entry.contentLength, 10);
      if (Number.isFinite(totalKnown) && totalKnown > chunkCapBytes) {
        forwardRangeHeader = `bytes=0-${chunkCapBytes - 1}`;
      }
    }

    const performUpstreamFetch = async (target: ExtractedStreamEntry) => {
      const headers: Record<string, string> = {
        'User-Agent': target.userAgent,
      };
      if (forwardRangeHeader) {
        headers.Range = forwardRangeHeader;
      }
      return fetch(target.url, { headers, signal: AbortSignal.timeout(12000) });
    };

    try {
      let upstream = await performUpstreamFetch(entry);
      if (upstream.status === 403 || upstream.status === 410) {
        const refreshed = await extractBestAudioStream(cleanId, true);
        if (refreshed) {
          entry = refreshed;
          upstream = await performUpstreamFetch(entry);
        }
      }

      if (!upstream.ok && upstream.status !== 206) {
        return res.status(upstream.status).end();
      }

      res.status(upstream.status);
      const contentType = upstream.headers.get('content-type') || entry.mimeType.split(';')[0] || 'audio/mp4';
      res.setHeader('Content-Type', contentType);
      res.setHeader('Accept-Ranges', 'bytes');
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('Access-Control-Allow-Origin', '*');

      const contentRange = upstream.headers.get('content-range');
      if (contentRange) res.setHeader('Content-Range', contentRange);

      const contentLength = upstream.headers.get('content-length');
      if (contentLength) res.setHeader('Content-Length', contentLength);

      if (!upstream.body) {
        return res.end();
      }

      const nodeStream = Readable.fromWeb(upstream.body as any);
      res.on('close', () => {
        nodeStream.destroy();
      });
      nodeStream.pipe(res);
      return;
    } catch {
      return res.status(502).end();
    }
  });

  // 4. Lyrics Provider Endpoint (LRCLIB synced + plain, Lyrics.ovh fallback, optional Genius)
  app.get('/api/lyrics', async (req, res) => {
    const rawTitle = String(req.query.title || '').trim();
    const rawArtist = String(req.query.artist || '').trim();
    const duration = Number(req.query.duration || 0);
    const providerPref = String(req.query.provider || 'auto').toLowerCase();

    if (!rawTitle) {
      return res.status(400).json({ found: false, error: 'title is required', syncedLines: [], plainLines: [] });
    }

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
      return arr.find((entry: any) => typeof entry?.plainLyrics === 'string' && entry.plainLyrics.trim());
    };

    const toLyricsPayload = (item: any) => {
      if (!item) return null;
      const syncedLines = typeof item?.syncedLyrics === 'string' ? parseLrc(item.syncedLyrics) : [];
      const plainLines =
        typeof item?.plainLyrics === 'string'
          ? item.plainLyrics.split(/\r?\n/).map((l: string) => l.trim()).filter(Boolean)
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

      // 1. Direct /api/get (first with duration, then without duration for MV offsets)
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

        for (const params of getAttempts) {
          try {
            const r = await fetch(`https://lrclib.net/api/get?${params.toString()}`, {
              headers,
              signal: AbortSignal.timeout(4500),
            });
            if (r.ok) {
              const payload = toLyricsPayload(await r.json());
              if (payload) return payload;
            }
          } catch {
            // continue to next attempt
          }
        }

        // 2. Structured field search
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
          // fall through to generic search
        }
      }

      // 3. Fuzzy /api/search with artist+title, then title-only fallback
      const queries = Array.from(
        new Set(
          [
            `${targetTitle} ${cleanArtist}`.trim(),
            targetTitle,
          ].filter(Boolean)
        )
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

    const tryLyricsOvh = async () => {
      if (!cleanArtist || !(cleanTitle || rawTitle)) return null;
      try {
        const url = `https://api.lyrics.ovh/v1/${encodeURIComponent(cleanArtist)}/${encodeURIComponent(
          cleanTitle || rawTitle
        )}`;
        const r = await fetch(url, { signal: AbortSignal.timeout(4500) });
        if (r.ok) {
          const data = await r.json();
          if (typeof data?.lyrics === 'string' && data.lyrics.trim()) {
            const plainLines = data.lyrics
              .split(/\r?\n/)
              .map((l: string) => l.trim())
              .filter(Boolean);
            if (plainLines.length > 0) {
              return {
                found: true,
                provider: 'Lyrics.ovh',
                syncedLines: [],
                plainLines,
              };
            }
          }
        }
      } catch {
        // ignore
      }
      return null;
    };

    if (providerPref === 'lyricsovh') {
      const ovh = await tryLyricsOvh();
      if (ovh) return res.json(ovh);
      return res.json({ found: false, provider: 'Lyrics.ovh', syncedLines: [], plainLines: [] });
    }

    const lrc = await tryLrclib();
    if (lrc) return res.json(lrc);

    if (providerPref !== 'lrclib') {
      const ovh = await tryLyricsOvh();
      if (ovh) return res.json(ovh);
    }

    return res.json({ found: false, provider: 'None', syncedLines: [], plainLines: [] });
  });

  // 5. Same-origin Artwork Image Proxy for CORS-safe Canvas Dynamic Color Extraction
  app.get('/api/artwork-proxy', async (req, res) => {
    const rawUrl = String(req.query.url || '').trim();
    if (!rawUrl) {
      return res.status(400).json({ error: 'url is required' });
    }

    let parsed: URL;
    try {
      parsed = new URL(rawUrl);
    } catch {
      return res.status(400).json({ error: 'Invalid URL' });
    }

    if (parsed.protocol !== 'https:') {
      return res.status(400).json({ error: 'Only HTTPS URLs allowed' });
    }

    const host = parsed.hostname.toLowerCase();
    const isAllowedHost =
      host === 'i.ytimg.com' ||
      host === 'img.youtube.com' ||
      host === 'yt3.ggpht.com' ||
      host.endsWith('.ytimg.com') ||
      host.endsWith('.googleusercontent.com');

    if (!isAllowedHost) {
      return res.status(403).json({ error: 'Artwork host not allowlisted' });
    }

    try {
      const upstream = await fetch(parsed.toString(), {
        headers: { 'User-Agent': USER_AGENT },
        signal: AbortSignal.timeout(4500),
      });
      if (!upstream.ok) {
        return res.status(upstream.status).end();
      }
      const contentType = upstream.headers.get('content-type') || 'image/jpeg';
      if (!contentType.startsWith('image/')) {
        return res.status(415).json({ error: 'Unsupported media type' });
      }
      const buffer = Buffer.from(await upstream.arrayBuffer());
      res.setHeader('Content-Type', contentType);
      res.setHeader('Cache-Control', 'public, max-age=3600');
      res.setHeader('Access-Control-Allow-Origin', '*');
      return res.send(buffer);
    } catch {
      return res.status(502).end();
    }
  });

  // 6. Serve local Android APK directly for testing & sideloading
  app.get('/api/download-apk', (_req, res) => {
    const candidates = [
      path.join(currentDir, 'app', 'build', 'outputs', 'apk', 'release', 'app-release.apk'),
      path.join(currentDir, '.build-outputs', 'app-debug.apk'),
      path.join(currentDir, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk'),
    ];
    const apkPath = candidates.find((p) => fs.existsSync(p));
    if (!apkPath) {
      return res.status(404).json({
        error: 'Built APK not found locally. Push to GitHub to build via GitHub Actions.',
      });
    }

    const stat = fs.statSync(apkPath);
    res.setHeader('Content-Type', 'application/vnd.android.package-archive');
    res.setHeader('Content-Disposition', 'attachment; filename="FM-Music-Android.apk"');
    res.setHeader('Content-Length', String(stat.size));
    res.setHeader('Cache-Control', 'no-cache');
    return res.sendFile(apkPath, { dotfiles: 'allow' });
  });

  // 6b. Self-Hosted Android APK Update Manifest Feed
  app.get('/api/update-manifest.json', (req, res) => {
    const manifestCandidates = [
      path.join(currentDir, 'dist-apk', 'update-manifest.json'),
      path.join(currentDir, '.build-outputs', 'update-manifest.json'),
    ];
    const existingManifest = manifestCandidates.find((p) => fs.existsSync(p));
    if (existingManifest) {
      try {
        const parsed = JSON.parse(fs.readFileSync(existingManifest, 'utf8'));
        res.setHeader('Cache-Control', 'no-cache');
        return res.json(parsed);
      } catch {
        // fallback below
      }
    }

    const apkCandidates = [
      path.join(currentDir, 'app', 'build', 'outputs', 'apk', 'release', 'app-release.apk'),
      path.join(currentDir, '.build-outputs', 'app-debug.apk'),
      path.join(currentDir, 'app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk'),
    ];
    const apkPath = apkCandidates.find((p) => fs.existsSync(p));
    const stat = apkPath ? fs.statSync(apkPath) : null;
    const proto = String(req.headers['x-forwarded-proto'] || req.protocol || 'https').split(',')[0].trim();
    const host = req.get('host') || 'localhost:3000';

    res.setHeader('Cache-Control', 'no-cache');
    return res.json({
      appName: 'FM Music',
      packageId: 'com.fmmusic.client',
      versionCode: 1,
      versionName: '1.0.0',
      tagName: 'v1.0.0',
      apkUrl: `${proto}://${host}/api/download-apk`,
      sizeBytes: stat ? stat.size : 0,
      publishedAt: stat ? stat.mtime.toISOString() : new Date().toISOString(),
      releaseNotes: 'FM Music Android release build.',
      mandatory: false,
    });
  });

  // 6c. Automated Update Config Endpoint
  app.get('/api/app-update/config', (_req, res) => {
    const defaultRepo = String(
      options.githubRepo || process.env.GITHUB_REPO || process.env.VITE_GITHUB_REPO || 'AmRohanOnly/FM-Music-'
    ).trim();
    return res.json({
      defaultRepo,
      currentVersion: options.appVersion || process.env.FM_APP_VERSION || '1.0.0',
    });
  });

  // 7. GitHub Releases / Packages & Direct Manifest Auto-Update Check Endpoint
  app.get('/api/app-update', async (req, res) => {
    const rawRepo = String(
      req.query.repo || process.env.GITHUB_REPO || process.env.VITE_GITHUB_REPO || ''
    ).trim();
    const currentVersion = String(req.query.currentVersion || '1.0.0').trim() || '1.0.0';

    const compareVersions = (remote: string, current: string): number => {
      const parse = (v: string) =>
        v
          .trim()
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

    // Support direct https://.../update-manifest.json self-hosted feed URLs
    const lowerRaw = rawRepo.toLowerCase();
    if (lowerRaw.startsWith('https://') && !lowerRaw.startsWith('https://github.com/')) {
      try {
        const mRes = await fetch(rawRepo, {
          headers: { Accept: 'application/json', 'User-Agent': 'FM-Music-Updater/1.0' },
          signal: AbortSignal.timeout(6000),
        });
        if (!mRes.ok) {
          return res.status(502).json({ error: `Manifest URL returned HTTP ${mRes.status}` });
        }
        const mJson = await mRes.json();
        const latestVersion = String(mJson?.versionName || currentVersion).replace(/^v/i, '').trim();
        const tagName = String(mJson?.tagName || `v${latestVersion}`);
        return res.json({
          repo: rawRepo,
          currentVersion,
          latestVersion,
          tagName,
          versionCode: typeof mJson?.versionCode === 'number' ? mJson.versionCode : null,
          updateAvailable: compareVersions(latestVersion, currentVersion) > 0,
          releaseTitle: `FM Music ${tagName}`,
          releaseNotes: String(mJson?.releaseNotes || '').trim(),
          apkDownloadUrl: mJson?.apkUrl || null,
          releasePageUrl: rawRepo,
          packagesUrl: rawRepo,
          sizeBytes: Number(mJson?.sizeBytes || 0),
          publishedAt: String(mJson?.publishedAt || ''),
          mandatory: Boolean(mJson?.mandatory),
        });
      } catch (err: unknown) {
        const message = err instanceof Error ? err.message : 'Failed to fetch update manifest URL';
        return res.status(502).json({ error: message });
      }
    }

    const cleanRepo = rawRepo
      .replace(/^https?:\/\/github\.com\//i, '')
      .replace(/^github\.com\//i, '')
      .replace(/\.git$/i, '')
      .replace(/^\/+|\/+$/g, '');

    if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(cleanRepo)) {
      return res.status(400).json({ error: 'Enter owner/repo or a direct https://.../update-manifest.json URL.' });
    }

    const packagesUrl = `https://github.com/${cleanRepo}?tab=packages`;
    const fallbackReleasePage = `https://github.com/${cleanRepo}/releases`;

    const targetPlatform = String(req.query.target || '').trim().toLowerCase();

    try {
      const apiUrl =
        targetPlatform === 'windows'
          ? `https://api.github.com/repos/${cleanRepo}/releases?per_page=15`
          : `https://api.github.com/repos/${cleanRepo}/releases/latest`;
      const ghRes = await fetch(apiUrl, {
        headers: {
          Accept: 'application/vnd.github+json',
          'User-Agent': 'FM-Music-Updater/1.0',
        },
        signal: AbortSignal.timeout(6000),
      });

      if (ghRes.status === 404) {
        return res.json({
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
        });
      }

      if (!ghRes.ok) {
        return res.status(502).json({
          error: `GitHub API returned status ${ghRes.status}`,
        });
      }

      const rawJson = await ghRes.json();
      const release =
        targetPlatform === 'windows' && Array.isArray(rawJson)
          ? rawJson.find(
              (r: any) =>
                String(r?.tag_name || '').toLowerCase().startsWith('win-') ||
                (Array.isArray(r?.assets) &&
                  r.assets.some((a: any) => typeof a?.name === 'string' && a.name.toLowerCase().endsWith('.exe')))
            ) || null
          : rawJson;

      if (!release) {
        return res.json({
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
        });
      }

      const assets: Array<{ name?: string; browser_download_url?: string; size?: number }> =
        Array.isArray(release?.assets) ? release.assets : [];

      const installerAsset =
        targetPlatform === 'windows'
          ? assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes('setup') && a.name.toLowerCase().endsWith('.exe')) ||
            assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe')) ||
            null
          : assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('-latest.apk')) ||
            assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.apk')) ||
            null;

      const manifestAsset =
        assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase() === 'update-manifest.json') ||
        null;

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
            manifestData = await mRes.json();
          }
        } catch {
          // Optional manifest fallback
        }
      }

      const tagName = String(release?.tag_name || '');
      const latestVersion =
        targetPlatform === 'windows'
          ? tagName.replace(/^win-/i, '').replace(/^v/i, '').trim() ||
            String(manifestData?.versionName || '').trim() ||
            currentVersion
          : String(manifestData?.versionName || '').trim() ||
            tagName.replace(/^win-/i, '').replace(/^v/i, '').trim() ||
            currentVersion;
      const versionCode = typeof manifestData?.versionCode === 'number' ? manifestData.versionCode : null;
      const apkDownloadUrl =
        targetPlatform === 'windows'
          ? installerAsset?.browser_download_url || null
          : manifestData?.apkUrl || installerAsset?.browser_download_url || null;
      const sizeBytes =
        targetPlatform === 'windows'
          ? Number(installerAsset?.size || 0)
          : Number(manifestData?.sizeBytes || installerAsset?.size || 0);
      const releaseNotes = String(manifestData?.releaseNotes || release?.body || '').trim();
      const publishedAt = String(manifestData?.publishedAt || release?.published_at || '');
      const releasePageUrl = String(release?.html_url || fallbackReleasePage);
      const releaseTitle = String(release?.name || tagName || `v${latestVersion}`);

      const updateAvailable = compareVersions(latestVersion, currentVersion) > 0;

      return res.json({
        repo: cleanRepo,
        currentVersion,
        latestVersion,
        tagName,
        versionCode,
        updateAvailable,
        releaseTitle,
        releaseNotes,
        apkDownloadUrl,
        releasePageUrl,
        packagesUrl,
        sizeBytes,
        publishedAt,
        mandatory: Boolean(manifestData?.mandatory),
      });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Failed to query GitHub Releases';
      return res.status(502).json({ error: message });
    }
  });

  // Vite middleware in dev or static serving in production
  const isProd =
    options.forceProdStatic ||
    process.env.FM_FORCE_STATIC === '1' ||
    process.env.NODE_ENV === 'production';
  const distPath =
    options.staticDistDir ||
    process.env.FM_STATIC_DIST_DIR ||
    path.join(currentDir, 'dist');

  if (!isProd) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else if (fs.existsSync(distPath)) {
    app.use(express.static(distPath));
    app.get('/{*splat}', (_req, res) => {
      res.sendFile(path.join(distPath, 'index.html'));
    });
  }

  const portArgIdx = process.argv.indexOf('--port');
  const cliPort = portArgIdx !== -1 ? Number(process.argv[portArgIdx + 1]) : NaN;
  const requestedPort =
    options.port !== undefined
      ? options.port
      : Number.isFinite(cliPort) && cliPort >= 0 && portArgIdx !== -1
        ? cliPort
        : process.env.PORT !== undefined && process.env.PORT !== ''
          ? Number(process.env.PORT)
          : 3000;
  const listenHost = options.host || process.env.HOST || '0.0.0.0';

  const server = await new Promise<Server>((resolve, reject) => {
    const s = app.listen(requestedPort, listenHost, () => {
      const addr = s.address();
      const boundPort = typeof addr === 'object' && addr ? addr.port : requestedPort;
      console.log(`FM Music server listening on http://${listenHost}:${boundPort}`);
      resolve(s);
    });
    s.on('error', reject);
  });

  const addr = server.address();
  const port = typeof addr === 'object' && addr ? addr.port : requestedPort;
  return { app, server, port };
}

const isDirectServerCli =
  typeof process !== 'undefined' &&
  Array.isArray(process.argv) &&
  Boolean(process.argv[1]) &&
  /[\\/]server\.(ts|js|mjs|cjs)$/.test(process.argv[1]);

if (isDirectServerCli) {
  startServer().catch((err) => {
    console.error('Failed to start FM Music server:', err);
    process.exit(1);
  });
}
