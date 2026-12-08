import express from 'express';
import path from 'path';
import fs from 'fs';
import os from 'os';
import crypto from 'crypto';
import dns from 'dns/promises';
import net from 'net';
import dgram from 'dgram';
import http from 'http';
import { once } from 'events';
import { fileURLToPath } from 'url';
import { Readable } from 'stream';
import type { Server } from 'http';
import { cipherDeobfuscator } from './src/services/cipherDeobfuscator.ts';
import { LyricsLanguageMode, transformLyricsLanguage } from './src/services/lyricsTransform.ts';
import {
  extractSpotifyInfo,
  extractYouTubePlaylistId,
  ImportedTrackStub,
  parseRawPlaylistTextOrFile,
} from './src/services/playlistImportParser.ts';

const currentDir =
  typeof __dirname !== 'undefined' && __dirname
    ? __dirname
    : path.dirname(fileURLToPath(import.meta.url));

function normalizeRemoteIp(raw?: string): string {
  const trimmed = String(raw || '').trim().split('%')[0];
  return trimmed.toLowerCase().startsWith('::ffff:') ? trimmed.slice(7) : trimmed;
}

class BoundedLruCache<K, V> {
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

function extractGeniusLyricsContainers(html: string): string[] {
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

function isLoopbackRequest(req: express.Request): boolean {
  const ip = normalizeRemoteIp(req.socket?.remoteAddress);
  return ip === '127.0.0.1' || ip === '::1';
}

function isLocalFsAllowed(req: express.Request): boolean {
  return process.env.FM_ALLOW_LAN_LOCAL_FILES === 'true' || isLoopbackRequest(req);
}

function canonicalizeExistingPath(rawPath: string): string | null {
  try {
    if (!rawPath || rawPath.includes('\0')) return null;
    const resolved = path.resolve(rawPath);
    if (!fs.existsSync(resolved)) return null;
    return fs.realpathSync(resolved);
  } catch {
    return null;
  }
}

function isPathContained(candidateCanon: string, dirCanon: string, allowEqual = false): boolean {
  const sep = path.sep;
  const normTarget = process.platform === 'win32' ? candidateCanon.toLowerCase() : candidateCanon;
  const normBase = (process.platform === 'win32' ? dirCanon.toLowerCase() : dirCanon).replace(/[\\/]+$/, '');
  if (!normBase) return false;
  if (allowEqual && normTarget.replace(/[\\/]+$/, '') === normBase) return true;
  const prefix = normBase.endsWith(sep) ? normBase : `${normBase}${sep}`;
  return normTarget.startsWith(prefix);
}

function isBlockedLocalFolder(canonFolder: string): boolean {
  const norm = (process.platform === 'win32' ? canonFolder.toLowerCase() : canonFolder).replace(/[\\/]+$/, '');
  const rootNorm = (process.platform === 'win32' ? path.parse(canonFolder).root.toLowerCase() : path.parse(canonFolder).root).replace(/[\\/]+$/, '');
  if (!norm || norm === rootNorm) return true;

  const sensitiveDirs = [
    '/etc',
    '/proc',
    '/sys',
    '/dev',
    '/boot',
    '/root',
    '/sbin',
    '/usr/sbin',
    '/var/run',
    '/bin',
    '/usr/bin',
    process.env.SystemRoot,
    process.env.WINDIR,
    process.env.ProgramFiles,
    process.env['ProgramFiles(x86)'],
    'C:\\Windows',
    'C:\\Program Files',
    'C:\\Program Files (x86)',
    'C:\\ProgramData',
  ].filter((d): d is string => Boolean(d && d.trim()));

  for (const rawDir of sensitiveDirs) {
    const resolved = canonicalizeExistingPath(rawDir) || path.resolve(rawDir);
    if (isPathContained(canonFolder, resolved, true)) {
      return true;
    }
  }
  return false;
}

function validateAndCanonicalizeFolder(rawPath: string): { ok: boolean; folder?: string; error?: string } {
  const trimmed = String(rawPath || '').trim();
  if (!trimmed || trimmed.includes('\0')) {
    return { ok: false, error: 'Invalid folder path.' };
  }
  const canon = canonicalizeExistingPath(trimmed);
  if (!canon) {
    return { ok: false, error: 'Folder path does not exist on this PC.' };
  }
  try {
    if (!fs.statSync(canon).isDirectory()) {
      return { ok: false, error: 'Selected path is not a directory.' };
    }
  } catch {
    return { ok: false, error: 'Unable to inspect selected directory.' };
  }
  if (isBlockedLocalFolder(canon)) {
    return { ok: false, error: 'Scanning filesystem roots or system folders is not allowed.' };
  }
  return { ok: true, folder: canon };
}

function isPrivateOrReservedIpv4(ip: string): boolean {
  const parts = ip.split('.').map((p) => Number(p));
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) return true;
  const [a, b, c] = parts;
  if (a === 0 || a === 10 || a === 127) return true;
  if (a === 100 && b >= 64 && b <= 127) return true;
  if (a === 169 && b === 254) return true;
  if (a === 172 && b >= 16 && b <= 31) return true;
  if (a === 192 && b === 0 && (c === 0 || c === 2)) return true;
  if (a === 192 && b === 168) return true;
  if (a === 198 && (b === 18 || b === 19)) return true;
  if (a === 198 && b === 51 && c === 100) return true;
  if (a === 203 && b === 0 && c === 113) return true;
  if (a >= 224) return true;
  return false;
}

function expandIpv6Words(rawIp: string): number[] | null {
  const ip = rawIp.toLowerCase();
  const halves = ip.split('::');
  if (halves.length > 2) return null;

  const parsePart = (part: string): number[] | null => {
    if (!part) return [];
    const tokens = part.split(':');
    const out: number[] = [];
    for (let i = 0; i < tokens.length; i++) {
      const tok = tokens[i];
      if (tok.includes('.')) {
        if (i !== tokens.length - 1 || net.isIP(tok) !== 4) return null;
        const oct = tok.split('.').map(Number);
        out.push((oct[0] << 8) | oct[1], (oct[2] << 8) | oct[3]);
      } else {
        if (!/^[0-9a-f]{1,4}$/.test(tok)) return null;
        out.push(parseInt(tok, 16));
      }
    }
    return out;
  };

  const left = parsePart(halves[0]);
  const right = halves.length === 2 ? parsePart(halves[1]) : [];
  if (!left || !right) return null;
  if (halves.length === 1) {
    return left.length === 8 ? left : null;
  }
  const missing = 8 - (left.length + right.length);
  if (missing < 1) return null;
  return [...left, ...new Array(missing).fill(0), ...right];
}

function isBlockedIpAddress(rawIp: string): boolean {
  const clean = String(rawIp || '').trim().replace(/^\[|\]$/g, '').split('%')[0];
  const ver = net.isIP(clean);
  if (ver === 4) return isPrivateOrReservedIpv4(clean);
  if (ver !== 6) return true;

  const w = expandIpv6Words(clean);
  if (!w || w.length !== 8) return true;
  const allZero = w.every((x) => x === 0);
  const isLoopback = w.slice(0, 7).every((x) => x === 0) && w[7] === 1;
  if (allZero || isLoopback) return true;
  if ((w[0] & 0xfe00) === 0xfc00) return true; // fc00::/7 ULA
  if ((w[0] & 0xffc0) === 0xfe80) return true; // fe80::/10 link-local
  if ((w[0] & 0xff00) === 0xff00) return true; // ff00::/8 multicast
  if (w[0] === 0x2001 && w[1] === 0x0db8) return true; // 2001:db8::/32 documentation

  const isV4Mapped = w.slice(0, 5).every((x) => x === 0) && w[5] === 0xffff;
  const isV4Compat = w.slice(0, 6).every((x) => x === 0);
  const isNat64 = w[0] === 0x0064 && w[1] === 0xff9b && w.slice(2, 6).every((x) => x === 0);
  if (isV4Mapped || isV4Compat || isNat64) {
    const v4 = `${w[6] >> 8}.${w[6] & 0xff}.${w[7] >> 8}.${w[7] & 0xff}`;
    return isPrivateOrReservedIpv4(v4);
  }
  return false;
}

class SsrfBlockedError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'SsrfBlockedError';
  }
}

async function validatePublicHttpUrl(rawUrl: string): Promise<URL> {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    throw new SsrfBlockedError('Invalid external URL.');
  }
  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
    throw new SsrfBlockedError('Unsupported URL scheme.');
  }
  if (parsed.username || parsed.password) {
    throw new SsrfBlockedError('URL credentials are not allowed.');
  }
  const host = parsed.hostname.replace(/^\[|\]$/g, '').toLowerCase();
  if (!host) {
    throw new SsrfBlockedError('Missing hostname.');
  }
  if (
    host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal') ||
    host.endsWith('.home.arpa') ||
    host.endsWith('.localdomain') ||
    (!host.includes('.') && net.isIP(host) === 0)
  ) {
    throw new SsrfBlockedError('Local or internal hostnames are not allowed.');
  }
  if (net.isIP(host) !== 0) {
    if (isBlockedIpAddress(host)) {
      throw new SsrfBlockedError('Private or internal IP addresses are not allowed.');
    }
    return parsed;
  }
  const records = await dns.lookup(host, { all: true }).catch(() => []);
  if (!records.length) {
    throw new SsrfBlockedError('Unable to resolve target hostname.');
  }
  for (const rec of records) {
    if (isBlockedIpAddress(rec.address)) {
      throw new SsrfBlockedError('Target resolves to a private or internal IP address.');
    }
  }
  return parsed;
}

async function safeExternalFetch(rawUrl: string, init: RequestInit = {}, maxRedirects = 5): Promise<Response> {
  let current = rawUrl;
  for (let hop = 0; hop <= maxRedirects; hop++) {
    const validated = await validatePublicHttpUrl(current);
    const resp = await fetch(validated.toString(), { ...init, redirect: 'manual' });
    if (resp.status >= 300 && resp.status < 400) {
      const loc = resp.headers.get('location');
      try {
        await resp.body?.cancel();
      } catch {
        // ignore
      }
      if (!loc) return resp;
      current = new URL(loc, validated).toString();
      continue;
    }
    return resp;
  }
  throw new SsrfBlockedError('Too many external redirects.');
}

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

const SEARCH_SUGGESTION_CACHE = new Map<string, { suggestions: string[]; cachedAt: number }>();

async function fetchYouTubeMusicSearchSuggestions(query: string): Promise<string[]> {
  const clean = query.trim();
  if (!clean) return [];
  const cacheKey = clean.toLowerCase();
  const cached = SEARCH_SUGGESTION_CACHE.get(cacheKey);
  if (cached && Date.now() - cached.cachedAt < 10 * 60 * 1000) {
    return cached.suggestions;
  }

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
      const data = await res.json();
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
      if (SEARCH_SUGGESTION_CACHE.size > 150) {
        const firstKey = SEARCH_SUGGESTION_CACHE.keys().next().value;
        if (firstKey) SEARCH_SUGGESTION_CACHE.delete(firstKey);
      }
      SEARCH_SUGGESTION_CACHE.set(cacheKey, { suggestions, cachedAt: Date.now() });
      return suggestions;
    }
  } catch {
    // ignore suggestion error
  }
  return [];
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

function parseInnerTubeTrackItem(item: any, defaultArtist = 'YouTube Music Artist', defaultAlbum = 'Single'): ParsedMusicTrack | null {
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

  const artist = segments[0] && !/^\d+[\d,.]*[KMB]? views?$/i.test(segments[0]) ? segments[0] : defaultArtist;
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

async function resolveInnerTubeBrowseId(query: string, filterParams: string): Promise<{ browseId: string; title: string; thumbnailUrl: string } | null> {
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
    const data = await res.json();
    const listItems: any[] = [];
    collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', listItems);
    for (const item of listItems) {
      const browseId: string | undefined = item?.navigationEndpoint?.browseEndpoint?.browseId;
      if (!browseId) continue;
      const runs = item?.flexColumns?.[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs || [];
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
    // ignore resolution error
  }
  return null;
}

async function fetchYouTubeMusicArtistPage(artistName: string, explicitBrowseId?: string) {
  let browseId = explicitBrowseId;
  let resolvedThumb = '';
  let resolvedTitle = artistName || 'Artist';

  if (!browseId && artistName) {
    // Filter params for Artists on YouTube Music
    const resolved = await resolveInnerTubeBrowseId(artistName, 'EgWKAQIgAWoMEAMQBBAJEAoQBRAV');
    if (resolved) {
      browseId = resolved.browseId;
      resolvedTitle = resolved.title || resolvedTitle;
      resolvedThumb = resolved.thumbnailUrl || resolvedThumb;
    }
  }

  let description = '';
  const topSongs: ParsedMusicTrack[] = [];
  const albums: Array<{ title: string; subtitle: string; browseId: string; thumbnailUrl: string }> = [];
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
        const data = await res.json();
        const header =
          data?.header?.musicImmersiveHeaderRenderer ||
          data?.header?.musicVisualHeaderRenderer ||
          data?.header?.musicHeaderRenderer;
        if (header) {
          const titleRuns = header?.title?.runs || [];
          const headerTitle = titleRuns.map((r: { text?: string }) => r.text || '').join('').trim();
          if (headerTitle) resolvedTitle = headerTitle;
          const descRuns = header?.description?.runs || header?.subscriptionButton?.subscribeButtonRenderer?.subscriberCountText?.runs || [];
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
          const title = (card?.title?.runs || []).map((r: { text?: string }) => r.text || '').join('').trim();
          if (!title) continue;
          const subtitle = (card?.subtitle?.runs || []).map((r: { text?: string }) => r.text || '').join('').trim();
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
      // Fallback below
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

async function fetchYouTubeMusicAlbumPage(albumTitle: string, artistName: string, explicitBrowseId?: string) {
  let browseId = explicitBrowseId;
  let resolvedTitle = albumTitle || 'Album';
  let resolvedArtist = artistName || 'Artist';
  let resolvedThumb = '';
  let subtitle = '';

  if (!browseId && (albumTitle || artistName)) {
    const q = `${albumTitle} ${artistName}`.trim();
    // Filter params for Albums on YouTube Music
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
        const data = await res.json();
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

const REGION_CHARTS_LABELS: Record<string, { label: string; fallbackQuery: string }> = {
  ZZ: { label: 'Global', fallbackQuery: 'global top 50 songs hits charts' },
  IN: { label: 'India', fallbackQuery: 'top 50 india hindi punjabi trending hits' },
  US: { label: 'United States', fallbackQuery: 'billboard hot 100 us top hits' },
  GB: { label: 'United Kingdom', fallbackQuery: 'uk top 40 official charts hits' },
};

async function fetchRegionalCharts(regionInput?: string): Promise<{ region: string; label: string; tracks: ParsedMusicTrack[] }> {
  const code = String(regionInput || 'ZZ').toUpperCase();
  const region = REGION_CHARTS_LABELS[code] ? code : 'ZZ';
  const info = REGION_CHARTS_LABELS[region];
  const cached = chartsCache.get(region);
  if (cached && cached.length > 0) {
    return { region, label: info.label, tracks: cached };
  }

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
      const data = await res.json();
      const nodes: any[] = [];
      collectInnerTubeNodes(data, 'musicResponsiveListItemRenderer', nodes);
      for (const node of nodes) {
        const parsed = parseInnerTubeTrackItem(node, 'Charts', `${info.label} Charts`);
        if (parsed && !seen.has(parsed.youtubeId)) {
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
          const subtitle = (card?.subtitle?.runs || []).map((r: any) => r.text || '').join('').trim();
          const thumbs = card?.thumbnailRenderer?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
          const rawThumb = String(thumbs[thumbs.length - 1]?.url || '');
          seen.add(vid);
          tracks.push({
            id: `ytm_${vid}`,
            youtubeId: vid,
            title,
            artist: subtitle || 'Top Charts',
            album: `${info.label} Charts`,
            duration: '3:30',
            durationSeconds: 210,
            thumbnailUrl: upgradeThumbnailUrl(rawThumb, vid),
            source: 'youtube_music',
          });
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
        tracks.push({ ...item, album: item.album === 'Single' ? `${info.label} Charts` : item.album });
        if (tracks.length >= 24) break;
      }
    }
  }

  if (tracks.length > 0) {
    chartsCache.set(region, tracks);
  }
  return { region, label: info.label, tracks };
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

const suggestionsCache = new BoundedLruCache<string, ParsedMusicTrack[]>(100, 15 * 60_000);

async function fetchUpNextSuggestions(
  videoId: string,
  fallbackQuery?: string,
  options: { targetCount?: number; artist?: string; title?: string; vibe?: string; tuner?: string } = {}
): Promise<ParsedMusicTrack[]> {
  const cleanId = videoId.trim();
  const tuner = String(options.tuner || 'all').trim().toLowerCase() || 'all';
  const targetCount = Math.min(Math.max(options.targetCount ?? 20, 6), 30);
  const cacheKey = `${cleanId}::${tuner}::${targetCount}`;
  if (cleanId && targetCount <= 20) {
    const cached = suggestionsCache.get(cacheKey);
    if (cached && cached.length > 0) return cached;
  }

  const tracks: ParsedMusicTrack[] = [];
  const seen = new Set<string>(cleanId ? [cleanId] : []);
  const seenSignatures = new Set<string>();
  const seedArtistLower = String(options.artist || '').trim().toLowerCase();
  const pushUnique = (candidate: ParsedMusicTrack) => {
    const vid = String(candidate.youtubeId || '').trim();
    const sig = `${candidate.title.toLowerCase().trim()}|${candidate.artist.toLowerCase().trim()}`;
    if (!candidate.title || (vid && seen.has(vid)) || seenSignatures.has(sig)) return;
    if (tuner === 'discover' && seedArtistLower && candidate.artist.toLowerCase().includes(seedArtistLower)) {
      return;
    }
    if (vid) seen.add(vid);
    seenSignatures.add(sig);
    tracks.push(candidate);
  };

  if (tuner !== 'chill' && tuner !== 'upbeat' && tuner !== 'deep_cuts' && cleanId && !cleanId.startsWith('local_') && !cleanId.startsWith('uploaded_')) {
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
          pushUnique(item);
        }
      }
    } catch {
      // Fall through to related search enrichment
    }
  }

  // Enrich with related artist/vibe/title or tuner-steered radio search
  if (tracks.length < Math.min(tuner === 'all' ? 12 : targetCount, targetCount)) {
    const tunerQueries =
      tuner === 'familiar'
        ? [options.artist ? `${options.artist} top hits best songs` : '']
        : tuner === 'discover'
        ? [options.artist ? `artists similar to ${options.artist} songs` : '', options.title ? `${options.title} indie mix` : '']
        : tuner === 'deep_cuts'
        ? [options.artist ? `${options.artist} unplugged acoustic b-side live` : '']
        : tuner === 'chill'
        ? [options.artist ? `${options.artist} chill acoustic lofi mix` : 'chill acoustic lofi beats']
        : tuner === 'upbeat'
        ? [options.artist ? `${options.artist} upbeat dance party remix` : 'upbeat high energy pop dance hits']
        : [];
    const queryCandidates = [
      ...tunerQueries,
      options.artist && options.title ? `${options.artist} ${options.title} similar songs` : '',
      options.artist ? `${options.artist} mix songs` : '',
      fallbackQuery ? fallbackQuery.trim() : '',
      options.vibe && options.vibe !== 'Top hits' ? `${options.vibe} music mix` : '',
    ].filter((q, idx, arr) => q.length >= 2 && arr.indexOf(q) === idx);

    for (const q of queryCandidates) {
      if (tracks.length >= targetCount) break;
      try {
        const found = await searchYouTubeMusic(q, 16);
        for (const item of found) {
          pushUnique(item);
          if (tracks.length >= targetCount) break;
        }
      } catch {
        // Ignore individual enrichment failures
      }
    }
  }

  const sliced = tracks.slice(0, targetCount);
  if (sliced.length > 0 && cleanId) {
    suggestionsCache.set(cacheKey, sliced);
  }
  return sliced;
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

const serverStreamCache = new BoundedLruCache<string, ExtractedStreamEntry>(200, 0);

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

  app.get('/api/health', (_req, res) => {
    return res.json({
      ok: true,
      service: 'fm-music-web',
      uptimeSec: Math.round(process.uptime()),
    });
  });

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

  app.get('/api/search-suggestions', async (req, res) => {
    const query = String(req.query.q || '').trim();
    if (!query) {
      return res.json({ query: '', suggestions: [] });
    }
    try {
      const suggestions = await fetchYouTubeMusicSearchSuggestions(query);
      return res.json({ query, suggestions });
    } catch {
      return res.json({ query, suggestions: [] });
    }
  });

  app.get('/api/browse/artist', async (req, res) => {
    const name = String(req.query.name || '').trim();
    const browseId = String(req.query.id || '').trim();
    if (!name && !browseId) {
      return res.status(400).json({ error: 'Artist name or browseId required' });
    }
    try {
      const result = await fetchYouTubeMusicArtistPage(name, browseId || undefined);
      return res.json(result);
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Unable to load artist';
      return res.status(500).json({ error: message });
    }
  });

  app.get('/api/browse/album', async (req, res) => {
    const title = String(req.query.title || '').trim();
    const artist = String(req.query.artist || '').trim();
    const browseId = String(req.query.id || '').trim();
    if (!title && !browseId) {
      return res.status(400).json({ error: 'Album title or browseId required' });
    }
    try {
      const result = await fetchYouTubeMusicAlbumPage(title, artist, browseId || undefined);
      return res.json(result);
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Unable to load album';
      return res.status(500).json({ error: message });
    }
  });

  // 2b. YouTube Music /next Up Next Suggestions & Start Radio Endpoints
  app.get('/api/suggestions/:videoId', async (req, res) => {
    const cleanId = String(req.params.videoId || '').trim();
    const q = String(req.query.q || '').trim();
    const artist = String(req.query.artist || '').trim();
    const title = String(req.query.title || '').trim();
    const vibe = String(req.query.vibe || '').trim();
    const mode = String(req.query.mode || '').trim();
    const tuner = String(req.query.tuner || 'all').trim();
    if (!cleanId) {
      return res.json({ tracks: [] });
    }
    try {
      const tracks = await fetchUpNextSuggestions(cleanId, q, {
        targetCount: mode === 'radio' ? 24 : 20,
        artist,
        title,
        vibe,
        tuner,
      });
      return res.json({ videoId: cleanId, tracks });
    } catch {
      return res.json({ videoId: cleanId, tracks: [] });
    }
  });

  app.get('/api/radio', async (req, res) => {
    const videoId = String(req.query.videoId || '').trim();
    const title = String(req.query.title || '').trim();
    const artist = String(req.query.artist || '').trim();
    const vibe = String(req.query.vibe || '').trim();
    const tuner = String(req.query.tuner || 'all').trim();
    const q = String(req.query.q || `${artist} ${title}`.trim()).trim();
    if (!videoId && !q) {
      return res.json({ tracks: [] });
    }
    try {
      const tracks = await fetchUpNextSuggestions(videoId || `seed_${Date.now()}`, q, {
        targetCount: 24,
        artist,
        title,
        vibe,
        tuner,
      });
      return res.json({ tracks });
    } catch {
      return res.json({ tracks: [] });
    }
  });

  app.get(['/api/charts', '/api/browse/charts'], async (req, res) => {
    try {
      const region = String(req.query.region || 'ZZ').trim();
      const chart = await fetchRegionalCharts(region);
      return res.json(chart);
    } catch {
      return res.json({ region: 'ZZ', label: 'Global', tracks: [] });
    }
  });

  // 2b. Wi-Fi Handoff & Queue Share LAN Bridge
  const FM_HANDOFF_CONFIG_FILE = path.join(os.homedir(), '.fm-music', 'handoff.json');
  const getLocalLanIps = (): string[] => {
    const nets = os.networkInterfaces();
    const ips: string[] = [];
    for (const ifaces of Object.values(nets)) {
      for (const iface of ifaces || []) {
        if (iface && !iface.internal && (iface.family === 'IPv4' || (iface.family as any) === 4)) {
          ips.push(iface.address);
        }
      }
    }
    return ips.sort((a, b) => {
      const score = (ip: string) => (ip.startsWith('192.168.') ? 0 : ip.startsWith('10.') ? 1 : 2);
      return score(a) - score(b);
    });
  };

  let handoffEnabled = true;
  try {
    if (fs.existsSync(FM_HANDOFF_CONFIG_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(FM_HANDOFF_CONFIG_FILE, 'utf8'));
      if (typeof parsed?.enabled === 'boolean') {
        handoffEnabled = parsed.enabled;
      }
    }
  } catch {}

  const saveHandoffConfig = (enabled: boolean) => {
    try {
      fs.mkdirSync(path.dirname(FM_HANDOFF_CONFIG_FILE), { recursive: true });
      fs.writeFileSync(FM_HANDOFF_CONFIG_FILE, JSON.stringify({ enabled }, null, 2), 'utf8');
    } catch {}
  };

  let lanServer: Server | null = null;
  let lanPort = 41337;
  let udpDiscoverySocket: dgram.Socket | null = null;
  let handoffSeq = 0;
  const handoffCommands: Array<{
    seq: number;
    kind: 'play' | 'playlists';
    track?: any;
    queue?: any[];
    positionSec?: number;
    playlists?: any[];
    sourceDevice?: string;
    receivedAt: number;
  }> = [];
  let publishedDesktopState: {
    track: any | null;
    queue: any[];
    positionSec: number;
    isPlaying: boolean;
    playlists: any[];
    deviceName: string;
    updatedAt: number;
  } = {
    track: null,
    queue: [],
    positionSec: 0,
    isPlaying: false,
    playlists: [],
    deviceName: os.hostname() || 'FM Music Desktop',
    updatedAt: Date.now(),
  };

  const stopLanHandoffBridge = async () => {
    if (udpDiscoverySocket) {
      try {
        udpDiscoverySocket.close();
      } catch {}
      udpDiscoverySocket = null;
    }
    if (lanServer) {
      const toClose = lanServer;
      lanServer = null;
      await new Promise<void>((resolve) => {
        try {
          toClose.close(() => resolve());
        } catch {
          resolve();
        }
      });
    }
  };

  const startLanHandoffBridge = async () => {
    if (lanServer) return;
    const tryListen = (p: number) =>
      new Promise<Server>((resolve, reject) => {
        const srv = http.createServer(app);
        srv.once('error', reject);
        srv.listen(p, '0.0.0.0', () => resolve(srv));
      });
    try {
      lanServer = await tryListen(41337).catch(() => tryListen(0));
      const addr = lanServer.address();
      if (addr && typeof addr === 'object') {
        lanPort = addr.port;
      }
    } catch {
      lanServer = null;
    }

    try {
      const sock = dgram.createSocket('udp4');
      sock.on('error', () => {});
      sock.on('message', (msg, rinfo) => {
        if (msg.toString('utf8').trim() === 'FM_MUSIC_DISCOVER') {
          const ips = getLocalLanIps();
          const infoPayload = Buffer.from(
            JSON.stringify({
              app: 'FM Music',
              deviceName: os.hostname() || 'FM Music Desktop',
              port: lanPort,
              ips,
              primaryUrl: ips[0] ? `http://${ips[0]}:${lanPort}` : '',
            }),
            'utf8'
          );
          sock.send(infoPayload, rinfo.port, rinfo.address, () => {});
        }
      });
      sock.bind(41338);
      udpDiscoverySocket = sock;
    } catch {
      udpDiscoverySocket = null;
    }
  };

  app.use('/api/handoff', (req, res, next) => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
    if (req.method === 'OPTIONS') {
      return res.sendStatus(204);
    }
    next();
  });

  app.get('/api/handoff/info', (_req, res) => {
    const ips = getLocalLanIps();
    const activePort = lanServer ? lanPort : port;
    return res.json({
      enabled: Boolean(lanServer),
      configuredEnabled: handoffEnabled,
      port: activePort,
      lanIps: ips,
      lanUrls: ips.map((ip) => `http://${ip}:${activePort}`),
      primaryUrl: ips[0] ? `http://${ips[0]}:${activePort}` : `http://127.0.0.1:${activePort}`,
      deviceName: os.hostname() || 'FM Music Desktop',
    });
  });

  app.post('/api/handoff/toggle', async (req, res) => {
    const wantEnabled = Boolean(req.body?.enabled);
    handoffEnabled = wantEnabled;
    saveHandoffConfig(wantEnabled);
    if (wantEnabled) {
      await startLanHandoffBridge();
    } else {
      await stopLanHandoffBridge();
    }
    const ips = getLocalLanIps();
    return res.json({
      enabled: Boolean(lanServer),
      port: lanPort,
      primaryUrl: ips[0] ? `http://${ips[0]}:${lanPort}` : '',
      deviceName: os.hostname() || 'FM Music Desktop',
    });
  });

  app.get('/api/handoff/state', (_req, res) => {
    return res.json(publishedDesktopState);
  });

  app.post('/api/handoff/state', (req, res) => {
    const body = req.body || {};
    publishedDesktopState = {
      track: body.track || null,
      queue: Array.isArray(body.queue) ? body.queue.slice(0, 60) : [],
      positionSec: Number(body.positionSec) || 0,
      isPlaying: Boolean(body.isPlaying),
      playlists: Array.isArray(body.playlists) ? body.playlists.slice(0, 40) : [],
      deviceName: os.hostname() || 'FM Music Desktop',
      updatedAt: Date.now(),
    };
    return res.json({ ok: true });
  });

  app.post('/api/handoff/play', (req, res) => {
    const body = req.body || {};
    if (!body.track && (!Array.isArray(body.queue) || body.queue.length === 0)) {
      return res.status(400).json({ error: 'Track or queue required' });
    }
    handoffSeq += 1;
    handoffCommands.push({
      seq: handoffSeq,
      kind: 'play',
      track: body.track || body.queue[0],
      queue: Array.isArray(body.queue) && body.queue.length > 0 ? body.queue : [body.track],
      positionSec: Number(body.positionSec) || 0,
      sourceDevice: String(body.sourceDevice || 'Phone').slice(0, 60),
      receivedAt: Date.now(),
    });
    if (handoffCommands.length > 20) handoffCommands.shift();
    return res.json({ ok: true, seq: handoffSeq, deviceName: os.hostname() || 'FM Music Desktop' });
  });

  app.post('/api/handoff/playlists', (req, res) => {
    const pls = Array.isArray(req.body?.playlists) ? req.body.playlists : [];
    if (pls.length === 0) {
      return res.status(400).json({ error: 'Playlists array required' });
    }
    handoffSeq += 1;
    handoffCommands.push({
      seq: handoffSeq,
      kind: 'playlists',
      playlists: pls,
      sourceDevice: String(req.body?.sourceDevice || 'Phone').slice(0, 60),
      receivedAt: Date.now(),
    });
    if (handoffCommands.length > 20) handoffCommands.shift();
    return res.json({ ok: true, seq: handoffSeq, count: pls.length });
  });

  app.get('/api/handoff/poll', (req, res) => {
    const after = Number(req.query.after || 0);
    return res.json({
      latestSeq: handoffSeq,
      commands: handoffCommands.filter((c) => c.seq > after),
    });
  });

  // 2c. Permanent Offline Downloads Outside Cache (%USERPROFILE%/Music/FM Music)
  const FM_DOWNLOADS_DIR = path.join(os.homedir(), 'Music', 'FM Music');
  const FM_DOWNLOADS_INDEX = path.join(FM_DOWNLOADS_DIR, '.fm-downloads.json');
  const FM_CONFIG_DIR = path.join(os.homedir(), '.fm-music');
  const FM_LOCAL_FOLDERS_FILE = path.join(FM_CONFIG_DIR, 'local-folders.json');
  const AUDIO_EXTENSIONS = new Set(['.mp3', '.m4a', '.aac', '.flac', '.wav', '.ogg', '.opus', '.wma']);

  interface StoredDownloadRecord {
    track: Record<string, any>;
    filePath: string;
    mimeType: string;
    sizeBytes: number;
    savedAt: string;
  }

  const ensureDownloadsDir = () => {
    fs.mkdirSync(FM_DOWNLOADS_DIR, { recursive: true });
  };

  const sanitizeFileName = (raw: string, fallback = 'Audio'): string => {
    const cleaned = String(raw || '')
      .replace(/[<>:"/\\|?*\x00-\x1f]/g, '_')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 72);
    return cleaned || fallback;
  };

  const readDownloadsIndex = (): StoredDownloadRecord[] => {
    try {
      if (!fs.existsSync(FM_DOWNLOADS_INDEX)) return [];
      const raw = JSON.parse(fs.readFileSync(FM_DOWNLOADS_INDEX, 'utf8'));
      if (!Array.isArray(raw)) return [];
      const valid: StoredDownloadRecord[] = [];
      let changed = false;
      for (const entry of raw) {
        if (entry?.track?.id && entry?.filePath && fs.existsSync(entry.filePath)) {
          valid.push(entry);
        } else {
          changed = true;
        }
      }
      if (changed) {
        writeDownloadsIndex(valid);
      }
      return valid;
    } catch {
      return [];
    }
  };

  const writeDownloadsIndex = (records: StoredDownloadRecord[]) => {
    ensureDownloadsDir();
    const tmpIndex = path.join(FM_DOWNLOADS_DIR, '.fm-downloads.json.tmp');
    fs.writeFileSync(tmpIndex, JSON.stringify(records, null, 2), 'utf8');
    fs.renameSync(tmpIndex, FM_DOWNLOADS_INDEX);
  };

  const getMimeForExt = (ext: string): string => {
    switch (ext.toLowerCase()) {
      case '.mp3':
        return 'audio/mpeg';
      case '.m4a':
      case '.aac':
        return 'audio/mp4';
      case '.webm':
        return 'audio/webm';
      case '.ogg':
      case '.opus':
        return 'audio/ogg';
      case '.flac':
        return 'audio/flac';
      case '.wav':
        return 'audio/wav';
      default:
        return 'audio/mp4';
    }
  };

  const streamDiskFileWithRange = (
    req: express.Request,
    res: express.Response,
    filePath: string,
    explicitMime?: string
  ) => {
    if (!fs.existsSync(filePath)) {
      return res.status(404).end();
    }
    const stat = fs.statSync(filePath);
    const total = stat.size;
    const ext = path.extname(filePath);
    const mime = explicitMime || getMimeForExt(ext);
    res.setHeader('Content-Type', mime);
    res.setHeader('Accept-Ranges', 'bytes');
    res.setHeader('Cache-Control', 'no-store');

    const rangeHeader = req.headers.range;
    if (typeof rangeHeader === 'string' && rangeHeader.startsWith('bytes=')) {
      const parts = rangeHeader.slice(6).split('-');
      const start = Math.max(0, parseInt(parts[0] || '0', 10) || 0);
      const parsedEnd = parts[1] ? parseInt(parts[1], 10) : total - 1;
      const end = Math.min(total - 1, Number.isFinite(parsedEnd) ? parsedEnd : total - 1);
      if (start > end || start >= total) {
        res.status(416);
        res.setHeader('Content-Range', `bytes */${total}`);
        return res.end();
      }
      res.status(206);
      res.setHeader('Content-Range', `bytes ${start}-${end}/${total}`);
      res.setHeader('Content-Length', String(end - start + 1));
      const rangeStream = fs.createReadStream(filePath, { start, end });
      rangeStream.on('error', () => {
        if (!res.headersSent) res.status(500).end();
        else res.end();
      });
      return rangeStream.pipe(res);
    }

    res.status(200);
    res.setHeader('Content-Length', String(total));
    const fullStream = fs.createReadStream(filePath);
    fullStream.on('error', () => {
      if (!res.headersSent) res.status(500).end();
      else res.end();
    });
    return fullStream.pipe(res);
  };

  const resolveDefaultLocalRoots = (): string[] => {
    const candidates = [
      path.join(os.homedir(), 'Music'),
      path.join(os.homedir(), 'Downloads'),
    ];
    return candidates.filter((dir) => {
      try {
        return fs.existsSync(dir) && fs.statSync(dir).isDirectory();
      } catch {
        return false;
      }
    });
  };

  const readLocalFoldersConfig = (): { selectedFolders: string[] } => {
    try {
      if (!fs.existsSync(FM_LOCAL_FOLDERS_FILE)) {
        return { selectedFolders: [] };
      }
      const parsed = JSON.parse(fs.readFileSync(FM_LOCAL_FOLDERS_FILE, 'utf8'));
      const list = Array.isArray(parsed?.selectedFolders)
        ? parsed.selectedFolders
            .map((p: unknown) => {
              const check = validateAndCanonicalizeFolder(String(p || ''));
              return check.ok && check.folder ? check.folder : '';
            })
            .filter(Boolean)
        : [];
      return { selectedFolders: Array.from(new Set<string>(list)) };
    } catch {
      return { selectedFolders: [] };
    }
  };

  const writeLocalFoldersConfig = (selectedFolders: string[]) => {
    fs.mkdirSync(FM_CONFIG_DIR, { recursive: true });
    const normalized = Array.from(
      new Set(
        selectedFolders
          .map((p) => {
            const check = validateAndCanonicalizeFolder(p);
            return check.ok && check.folder ? check.folder : '';
          })
          .filter(Boolean)
      )
    );
    fs.writeFileSync(
      FM_LOCAL_FOLDERS_FILE,
      JSON.stringify({ selectedFolders: normalized }, null, 2),
      'utf8'
    );
    return normalized;
  };

  const scanAudioCache = new BoundedLruCache<
    string,
    { ts: number; tracks: Array<Record<string, any>>; discoveredFolders: Array<{ path: string; name: string; trackCount: number }> }
  >(16, 30_000);
  const SKIPPED_DIR_NAMES = new Set([
    'node_modules',
    '$recycle.bin',
    'appdata',
    '.git',
    '.cache',
    '.venv',
    'venv',
    'build',
    'dist',
    'dist-server',
    'obj',
    'bin',
    'windows',
    'program files',
  ]);

  const computeLocalTrackId = (normalizedPathKey: string): string => {
    const hash = crypto.createHash('sha256').update(normalizedPathKey).digest('hex').slice(0, 24);
    return `local_${hash}`;
  };

  const computeLegacyLocalTrackId = (normalizedPathKey: string): string => {
    const legacyHash = Buffer.from(normalizedPathKey).toString('base64url').slice(0, 28);
    return `local_${legacyHash}`;
  };

  // Tracks legacy base64-prefix IDs -> unique canonical local file targets (null indicates collision/ambiguous).
  const legacyLocalIdMap = new BoundedLruCache<string, { id: string; filePath: string } | null>(5000, 0);
  const localIdToPathMap = new BoundedLruCache<string, string>(5000, 0);

  const registerLocalIdMappings = (normalizedPathKey: string, canonicalId: string, fullPath: string) => {
    localIdToPathMap.set(canonicalId, fullPath);
    const legacyId = computeLegacyLocalTrackId(normalizedPathKey);
    if (!legacyLocalIdMap.has(legacyId)) {
      legacyLocalIdMap.set(legacyId, { id: canonicalId, filePath: fullPath });
      return;
    }
    const existing = legacyLocalIdMap.get(legacyId);
    if (existing && existing.filePath.toLowerCase() !== normalizedPathKey) {
      legacyLocalIdMap.set(legacyId, null);
    }
  };

  const findDownloadRecordByTrackId = (records: StoredDownloadRecord[], rawTrackId: string): StoredDownloadRecord | undefined => {
    const trackId = String(rawTrackId || '').trim();
    if (!trackId) return undefined;
    const exact = records.find((r) => String(r.track?.id || '') === trackId);
    if (exact) return exact;

    if (trackId.startsWith('local_')) {
      const mapped = legacyLocalIdMap.get(trackId);
      if (mapped) {
        const byMapped = records.find(
          (r) =>
            String(r.track?.id || '') === mapped.id ||
            (r.filePath && path.resolve(r.filePath).toLowerCase() === mapped.filePath.toLowerCase())
        );
        if (byMapped) return byMapped;
      }

      const pathMatches = records.filter((r) => {
        const fp = String(r.filePath || r.track?.localFilePath || '').trim();
        if (!fp) return false;
        const normKey = path.resolve(fp).toLowerCase();
        return computeLocalTrackId(normKey) === trackId || computeLegacyLocalTrackId(normKey) === trackId;
      });
      if (pathMatches.length === 1) {
        return pathMatches[0];
      }
    }
    return undefined;
  };

  const scanAudioFoldersAsync = async (roots: string[], force = false) => {
    const cacheKey = roots.map((r) => path.resolve(r).toLowerCase()).sort().join('|');
    const cached = !force ? scanAudioCache.get(cacheKey) : null;
    if (cached && Date.now() - cached.ts < 30_000) {
      return { tracks: cached.tracks, discoveredFolders: cached.discoveredFolders };
    }

    const tracks: Array<Record<string, any>> = [];
    const seenFiles = new Set<string>();
    const folderCounts = new Map<string, { path: string; name: string; trackCount: number }>();
    const maxTracks = 1500;
    const downloadsRoot = path.join(os.homedir(), 'Downloads').toLowerCase();

    const walk = async (dir: string, depth: number, maxDepth: number): Promise<void> => {
      if (tracks.length >= maxTracks || depth > maxDepth) return;
      let entries: fs.Dirent[];
      try {
        entries = await fs.promises.readdir(dir, { withFileTypes: true });
      } catch {
        return;
      }
      for (const entry of entries) {
        if (tracks.length >= maxTracks) break;
        if (entry.name.startsWith('.')) continue;
        const lowerName = entry.name.toLowerCase();
        if (SKIPPED_DIR_NAMES.has(lowerName)) continue;

        const fullPath = path.resolve(dir, entry.name);
        if (entry.isDirectory()) {
          await walk(fullPath, depth + 1, maxDepth);
          continue;
        }
        if (!entry.isFile()) continue;
        const ext = path.extname(entry.name).toLowerCase();
        if (!AUDIO_EXTENSIONS.has(ext)) continue;
        const normKey = fullPath.toLowerCase();
        if (seenFiles.has(normKey)) continue;
        seenFiles.add(normKey);

        let stat: fs.Stats;
        try {
          stat = await fs.promises.stat(fullPath);
        } catch {
          continue;
        }
        if (stat.size < 4096) continue;

        const baseName = path.basename(entry.name, ext).replace(/\s*\[[A-Za-z0-9_-]{6,}\]\s*$/, '').trim();
        let artist = 'Local Audio';
        let title = baseName || entry.name;
        const splitIdx = baseName.indexOf(' - ');
        if (splitIdx > 0 && splitIdx < baseName.length - 3) {
          artist = baseName.slice(0, splitIdx).trim() || 'Local Audio';
          title = baseName.slice(splitIdx + 3).trim() || baseName;
        }

        const parentFolder = path.dirname(fullPath);
        const parentName = path.basename(parentFolder) || parentFolder;
        const canonicalId = computeLocalTrackId(normKey);
        registerLocalIdMappings(normKey, canonicalId, fullPath);

        const prevMeta = folderCounts.get(parentFolder.toLowerCase()) || {
          path: parentFolder,
          name: parentName,
          trackCount: 0,
        };
        prevMeta.trackCount += 1;
        folderCounts.set(parentFolder.toLowerCase(), prevMeta);

        tracks.push({
          id: canonicalId,
          youtubeId: '',
          title,
          artist,
          album: parentName,
          vibe: 'Local Device',
          duration: 210,
          durationFormatted: 'Local',
          thumbnail: '',
          fallbackAudio: `/api/local-audio?path=${encodeURIComponent(fullPath)}`,
          source: 'local_device',
          isOnlineTrack: false,
          localFilePath: fullPath,
          localFolderPath: parentFolder,
          localFolderName: parentName,
        });
      }
    };

    for (const root of roots) {
      const rootMaxDepth = path.resolve(root).toLowerCase() === downloadsRoot ? 3 : 4;
      await walk(root, 0, rootMaxDepth);
    }

    const discoveredFolders = Array.from(folderCounts.values()).sort((a, b) =>
      a.name.localeCompare(b.name)
    );
    scanAudioCache.set(cacheKey, { ts: Date.now(), tracks, discoveredFolders });
    return { tracks, discoveredFolders };
  };

  app.get('/api/downloads/info', (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.json({ directory: 'Cloud Web Stream', count: 0, totalBytes: 0 });
    }
    ensureDownloadsDir();
    const records = readDownloadsIndex();
    const totalBytes = records.reduce((acc, r) => acc + Number(r.sizeBytes || 0), 0);
    return res.json({
      directory: FM_DOWNLOADS_DIR,
      count: records.length,
      totalBytes,
    });
  });

  app.get('/api/downloads/list', (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.json({ directory: 'Cloud Web Stream', tracks: [] });
    }
    ensureDownloadsDir();
    const records = readDownloadsIndex();
    const tracks = records.map((r) => ({
      ...r.track,
      fallbackAudio: `/api/downloads/audio/${encodeURIComponent(String(r.track.id))}`,
      localFilePath: r.filePath,
    }));
    return res.json({
      directory: FM_DOWNLOADS_DIR,
      tracks,
    });
  });

  app.post('/api/downloads/save', async (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.status(403).json({ error: 'Offline file saving is only available on the local desktop app.' });
    }
    const track = req.body?.track;
    if (!track || !track.id) {
      return res.status(400).json({ error: 'Track metadata is required' });
    }
    ensureDownloadsDir();
    const records = readDownloadsIndex();
    const existing = records.find((r) => r.track?.id === track.id && fs.existsSync(r.filePath));
    if (existing) {
      return res.json({
        saved: true,
        directory: FM_DOWNLOADS_DIR,
        filePath: existing.filePath,
        sizeBytes: existing.sizeBytes,
        track: {
          ...existing.track,
          fallbackAudio: `/api/downloads/audio/${encodeURIComponent(String(existing.track.id))}`,
        },
      });
    }

    const ytId = String(track.youtubeId || track.id || '')
      .replace(/^ytm_/, '')
      .trim();
    let streamUrl = '';
    let streamUserAgent = USER_AGENT;
    let streamMime = 'audio/mp4';
    let totalExpectedBytes = 0;

    if (ytId && !String(track.id).startsWith('local_') && !String(track.id).startsWith('uploaded_')) {
      const entry = await extractBestAudioStream(ytId, true);
      if (entry?.url) {
        streamUrl = entry.url;
        streamUserAgent = entry.userAgent || USER_AGENT;
        streamMime = entry.mimeType || 'audio/mp4';
        totalExpectedBytes = parseInt(entry.contentLength || '0', 10) || 0;
      }
    }
    let usedFallbackUrl = false;
    if (!streamUrl && typeof track.fallbackAudio === 'string' && track.fallbackAudio.trim()) {
      const candidateFallback = track.fallbackAudio.trim();
      if (/^https?:\/\//i.test(candidateFallback)) {
        try {
          const validated = await validatePublicHttpUrl(candidateFallback);
          streamUrl = validated.toString();
          usedFallbackUrl = true;
        } catch (err: unknown) {
          const message = err instanceof Error ? err.message : 'Blocked unsafe fallback audio URL';
          return res.status(403).json({ error: message });
        }
      }
    }

    if (!streamUrl) {
      return res.status(422).json({ error: 'No downloadable audio stream found for this track' });
    }

    const cleanMime = streamMime.split(';')[0].trim().toLowerCase();
    const ext = cleanMime.includes('webm')
      ? 'webm'
      : cleanMime.includes('mpeg') || cleanMime.includes('mp3')
      ? 'mp3'
      : cleanMime.includes('ogg')
      ? 'ogg'
      : 'm4a';

    const baseFileName = `${sanitizeFileName(track.artist || 'Artist')} - ${sanitizeFileName(
      track.title || 'Song'
    )} [${sanitizeFileName(ytId || track.id, 'track')}].${ext}`;
    const targetPath = path.join(FM_DOWNLOADS_DIR, baseFileName);
    const tempPartPath = path.join(FM_DOWNLOADS_DIR, `.downloading_${sanitizeFileName(track.id)}.part`);

    try {
      const out = fs.createWriteStream(tempPartPath);
      const chunkSize = 1_500_000;
      let offset = 0;
      let resolvedMime = cleanMime || getMimeForExt(`.${ext}`);

      const fetchDownload = (url: string, init: RequestInit) =>
        usedFallbackUrl ? safeExternalFetch(url, init) : fetch(url, init);

      if (totalExpectedBytes > 0) {
        while (offset < totalExpectedBytes) {
          const end = Math.min(offset + chunkSize - 1, totalExpectedBytes - 1);
          let up = await fetchDownload(streamUrl, {
            headers: { 'User-Agent': streamUserAgent, Range: `bytes=${offset}-${end}` },
            signal: AbortSignal.timeout(20000),
          });
          if ((up.status === 403 || up.status === 410) && ytId) {
            const refreshed = await extractBestAudioStream(ytId, true);
            if (refreshed?.url) {
              streamUrl = refreshed.url;
              streamUserAgent = refreshed.userAgent || USER_AGENT;
              up = await fetchDownload(streamUrl, {
                headers: { 'User-Agent': streamUserAgent, Range: `bytes=${offset}-${end}` },
                signal: AbortSignal.timeout(20000),
              });
            }
          }
          if (!up.ok && up.status !== 206) {
            throw new Error(`Audio download failed (${up.status})`);
          }
          const buf = Buffer.from(await up.arrayBuffer());
          if (buf.length === 0) break;
          await new Promise<void>((resolve, reject) => {
            out.write(buf, (err) => (err ? reject(err) : resolve()));
          });
          offset += buf.length;
          if (up.status === 200) break;
        }
      } else {
        const up = await fetchDownload(streamUrl, {
          headers: { 'User-Agent': streamUserAgent },
          signal: AbortSignal.timeout(45000),
        });
        if (!up.ok && up.status !== 206) {
          throw new Error(`Audio download failed (${up.status})`);
        }
        const upType = up.headers.get('content-type');
        if (upType) resolvedMime = upType.split(';')[0].trim();
        const buf = Buffer.from(await up.arrayBuffer());
        await new Promise<void>((resolve, reject) => {
          out.write(buf, (err) => (err ? reject(err) : resolve()));
        });
      }

      await new Promise<void>((resolve) => out.end(resolve));
      const stat = fs.statSync(tempPartPath);
      if (stat.size < 4096) {
        fs.unlinkSync(tempPartPath);
        return res.status(502).json({ error: 'Downloaded audio file was empty' });
      }
      if (fs.existsSync(targetPath)) fs.unlinkSync(targetPath);
      fs.renameSync(tempPartPath, targetPath);

      const savedTrack = {
        ...track,
        fallbackAudio: `/api/downloads/audio/${encodeURIComponent(String(track.id))}`,
        localFilePath: targetPath,
      };
      const updated = [
        {
          track: savedTrack,
          filePath: targetPath,
          mimeType: resolvedMime,
          sizeBytes: stat.size,
          savedAt: new Date().toISOString(),
        },
        ...records.filter((r) => r.track?.id !== track.id),
      ];
      writeDownloadsIndex(updated);
      scanAudioCache.clear();

      return res.json({
        saved: true,
        directory: FM_DOWNLOADS_DIR,
        filePath: targetPath,
        sizeBytes: stat.size,
        track: savedTrack,
      });
    } catch (err: unknown) {
      if (fs.existsSync(tempPartPath)) {
        try {
          fs.unlinkSync(tempPartPath);
        } catch {
          // ignore
        }
      }
      const message = err instanceof Error ? err.message : 'Failed to save audio download';
      return res.status(502).json({ error: message });
    }
  });

  app.post('/api/downloads/remove', (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.status(403).json({ error: 'Local filesystem routes are restricted to localhost.' });
    }
    const trackId = String(req.body?.trackId || '').trim();
    if (!trackId) {
      return res.status(400).json({ error: 'trackId is required' });
    }
    const records = readDownloadsIndex();
    const target = findDownloadRecordByTrackId(records, trackId);
    if (target?.filePath && !String(target.filePath).includes('\0')) {
      const canonDlDir = canonicalizeExistingPath(FM_DOWNLOADS_DIR) || path.resolve(FM_DOWNLOADS_DIR);
      const canonTarget = canonicalizeExistingPath(target.filePath);
      if (canonTarget && isPathContained(canonTarget, canonDlDir, false) && fs.existsSync(canonTarget)) {
        try {
          fs.unlinkSync(canonTarget);
        } catch {
          // ignore
        }
      }
    }
    const remaining = target ? records.filter((r) => r !== target) : records;
    writeDownloadsIndex(remaining);
    scanAudioCache.clear();
    return res.json({ removed: true, directory: FM_DOWNLOADS_DIR, remainingCount: remaining.length });
  });

  app.get('/api/downloads/audio/:trackId', (req, res) => {
    const trackId = String(req.params.trackId || '').trim();
    const records = readDownloadsIndex();
    const entry = findDownloadRecordByTrackId(records, trackId);
    if (!entry) {
      return res.status(404).end();
    }
    return streamDiskFileWithRange(req, res, entry.filePath, entry.mimeType);
  });

  // 2d. Device Local Songs Auto-Scanner & Multi-Folder Manager
  app.get('/api/local-songs/scan', async (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.json({
        selectedFolders: [],
        defaultRoots: [],
        discoveredFolders: [],
        tracks: [],
      });
    }
    const force = String(req.query.force || '') === '1';
    const { selectedFolders } = readLocalFoldersConfig();
    const defaultRoots = resolveDefaultLocalRoots();
    const scanRoots = selectedFolders.length > 0 ? selectedFolders : defaultRoots;
    const scanResult = await scanAudioFoldersAsync(scanRoots, force);
    const discoveryResult =
      selectedFolders.length === 0
        ? scanResult
        : await scanAudioFoldersAsync(Array.from(new Set([...defaultRoots, ...selectedFolders])), force);
    return res.json({
      selectedFolders,
      defaultRoots,
      discoveredFolders: discoveryResult.discoveredFolders,
      tracks: scanResult.tracks,
    });
  });

  app.post('/api/local-songs/folders', async (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.status(403).json({ error: 'Local filesystem routes are restricted to localhost.' });
    }
    const { selectedFolders: current } = readLocalFoldersConfig();
    let next = [...current];
    if (Array.isArray(req.body?.selectedFolders)) {
      const validatedList: string[] = [];
      for (const rawEntry of req.body.selectedFolders) {
        const s = String(rawEntry || '').trim();
        if (!s) continue;
        const check = validateAndCanonicalizeFolder(s);
        if (!check.ok || !check.folder) {
          return res.status(400).json({ error: check.error || 'Invalid folder path.' });
        }
        validatedList.push(check.folder);
      }
      next = validatedList;
    } else if (req.body?.addFolder) {
      const check = validateAndCanonicalizeFolder(String(req.body.addFolder));
      if (!check.ok || !check.folder) {
        return res.status(400).json({ error: check.error || 'Invalid folder path.' });
      }
      const folderPath = check.folder;
      if (!next.some((p) => (process.platform === 'win32' ? p.toLowerCase() === folderPath.toLowerCase() : p === folderPath))) {
        next.push(folderPath);
      }
    } else if (req.body?.toggleFolder) {
      const rawToggle = String(req.body.toggleFolder).trim();
      const canonOrResolved = canonicalizeExistingPath(rawToggle) || path.resolve(rawToggle);
      const isExisting = next.some((p) =>
        process.platform === 'win32' ? p.toLowerCase() === canonOrResolved.toLowerCase() : p === canonOrResolved
      );
      if (isExisting) {
        next = next.filter((p) =>
          process.platform === 'win32' ? p.toLowerCase() !== canonOrResolved.toLowerCase() : p !== canonOrResolved
        );
      } else {
        const check = validateAndCanonicalizeFolder(rawToggle);
        if (!check.ok || !check.folder) {
          return res.status(400).json({ error: check.error || 'Invalid folder path.' });
        }
        next.push(check.folder);
      }
    } else if (req.body?.removeFolder) {
      const rawRemove = String(req.body.removeFolder).trim();
      const canonOrResolved = canonicalizeExistingPath(rawRemove) || path.resolve(rawRemove);
      next = next.filter((p) =>
        process.platform === 'win32' ? p.toLowerCase() !== canonOrResolved.toLowerCase() : p !== canonOrResolved
      );
    } else if (req.body?.clearAll) {
      next = [];
    }

    scanAudioCache.clear();
    const saved = writeLocalFoldersConfig(next);
    const defaultRoots = resolveDefaultLocalRoots();
    const scanRoots = saved.length > 0 ? saved : defaultRoots;
    const scanResult = await scanAudioFoldersAsync(scanRoots, true);
    const discoveryResult =
      saved.length === 0
        ? scanResult
        : await scanAudioFoldersAsync(Array.from(new Set([...defaultRoots, ...saved])), true);
    return res.json({
      selectedFolders: saved,
      defaultRoots,
      discoveredFolders: discoveryResult.discoveredFolders,
      tracks: scanResult.tracks,
    });
  });

  app.post('/api/local-songs/pick-folder', async (_req, res) => {
    if (process.platform !== 'win32' && process.platform !== 'darwin') {
      return res.status(501).json({ error: 'Native folder picker is only available on Windows and macOS desktop' });
    }
    try {
      const { execFile } = await import('node:child_process');
      let chosen = '';
      if (process.platform === 'win32') {
        const psScript = [
          'Add-Type -AssemblyName System.Windows.Forms',
          '$owner = New-Object System.Windows.Forms.Form',
          '$owner.TopMost = $true',
          '$d = New-Object System.Windows.Forms.FolderBrowserDialog',
          '$d.Description = "Select a music folder to scan in FM Music"',
          '$d.ShowNewFolderButton = $false',
          'if ($d.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output $d.SelectedPath }',
          '$owner.Dispose()',
        ].join('; ');

        chosen = await new Promise<string>((resolve, reject) => {
          execFile(
            'powershell.exe',
            ['-NoProfile', '-STA', '-Command', psScript],
            { timeout: 120_000, windowsHide: true },
            (err, stdout) => {
              if (err) reject(err);
              else resolve(String(stdout || '').trim());
            }
          );
        });
      } else {
        chosen = await new Promise<string>((resolve, reject) => {
          execFile(
            'osascript',
            ['-e', 'POSIX path of (choose folder with prompt "Select a music folder to scan in FM Music")'],
            { timeout: 120_000 },
            (err, stdout, stderr) => {
              if (err) {
                // AppleScript exits non-zero (-128) when user cancels dialog
                if (String(stderr || err.message || '').includes('-128')) {
                  resolve('');
                } else {
                  reject(err);
                }
              } else {
                resolve(String(stdout || '').trim().replace(/\/+$/, '') || '/');
              }
            }
          );
        });
      }

      if (!chosen) {
        return res.json({ cancelled: true });
      }
      scanAudioCache.clear();
      const normalizedPath = path.resolve(chosen);
      const { selectedFolders } = readLocalFoldersConfig();
      const merged = selectedFolders.some((p) => p.toLowerCase() === normalizedPath.toLowerCase())
        ? selectedFolders
        : [...selectedFolders, normalizedPath];
      const saved = writeLocalFoldersConfig(merged);
      const defaultRoots = resolveDefaultLocalRoots();
      const scanResult = await scanAudioFoldersAsync(saved.length > 0 ? saved : defaultRoots, true);
      const discoveryResult =
        saved.length === 0
          ? scanResult
          : await scanAudioFoldersAsync(Array.from(new Set([...defaultRoots, ...saved])), true);
      return res.json({
        cancelled: false,
        addedFolder: normalizedPath,
        selectedFolders: saved,
        defaultRoots,
        discoveredFolders: discoveryResult.discoveredFolders,
        tracks: scanResult.tracks,
      });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Folder picker failed';
      return res.status(500).json({ error: message });
    }
  });

  app.get('/api/local-audio', (req, res) => {
    if (!isLocalFsAllowed(req)) {
      return res.status(403).end();
    }
    let requestedPath = String(req.query.path || '').trim();
    if (!requestedPath) {
      const requestedId = String(req.query.id || '').trim();
      if (requestedId) {
        requestedPath =
          localIdToPathMap.get(requestedId) ||
          legacyLocalIdMap.get(requestedId)?.filePath ||
          '';
      }
    }
    if (!requestedPath || requestedPath.includes('\0')) return res.status(400).end();
    const canonTarget = canonicalizeExistingPath(requestedPath);
    if (!canonTarget) {
      return res.status(404).end();
    }
    try {
      if (!fs.statSync(canonTarget).isFile()) {
        return res.status(403).end();
      }
    } catch {
      return res.status(404).end();
    }
    const ext = path.extname(canonTarget).toLowerCase();
    if (!AUDIO_EXTENSIONS.has(ext)) {
      return res.status(403).end();
    }
    const { selectedFolders } = readLocalFoldersConfig();
    const allowedRoots = [...resolveDefaultLocalRoots(), ...selectedFolders]
      .map((r) => canonicalizeExistingPath(r))
      .filter((r): r is string => Boolean(r));
    const isInsideAllowed = allowedRoots.some((root) => isPathContained(canonTarget, root, false));
    if (!isInsideAllowed) {
      return res.status(403).end();
    }
    return streamDiskFileWithRange(req, res, canonTarget);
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
      nodeStream.on('error', () => {
        if (!nodeStream.destroyed) {
          nodeStream.destroy();
        }
        if (!res.headersSent) {
          res.status(502).end();
        } else if (!res.writableEnded) {
          res.end();
        }
      });
      res.on('close', () => {
        if (!nodeStream.destroyed) {
          nodeStream.destroy();
        }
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

    const tryYouTubeMusicLyrics = async () => {
      const videoId = String(req.query.videoId || '').trim();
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
        const nextData = await nextRes.json();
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
        const browseData = await browseRes.json();

        // Check timed lyrics renderer first (musicTimedLyricsRenderer)
        const strBrowse = JSON.stringify(browseData);
        const timedMatch = strBrowse.match(/"timedLyricsData":\s*(\[[\s\S]*?\])\s*(?:,|})/);
        if (timedMatch) {
          try {
            const items = JSON.parse(timedMatch[1]);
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
          } catch {
            // fall through to plain YTM lyrics
          }
        }

        const descRuns =
          browseData?.contents?.sectionListRenderer?.contents?.[0]
            ?.musicDescriptionShelfRenderer?.description?.runs || [];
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
        const sData = await sr.json();
        const songs: any[] = sData?.result?.songs || [];
        if (songs.length === 0) return null;

        for (const song of songs.slice(0, 3)) {
          const id = song?.id;
          if (!id) continue;
          const lr = await fetch(
            `https://music.163.com/api/song/lyric?id=${id}&lv=1&tv=-1`,
            {
              headers: {
                'User-Agent': USER_AGENT,
                Referer: 'https://music.163.com/',
              },
              signal: AbortSignal.timeout(4000),
            }
          );
          if (!lr.ok) continue;
          const lData = await lr.json();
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
          const data = await r.json();
          if (typeof data?.lyrics === 'string' && data.lyrics.trim()) {
            const plainLines = data.lyrics
              .split(/\r?\n/)
              .map((l: string) => l.trim())
              .filter(Boolean);
            if (plainLines.length >= 3) {
              return {
                found: true,
                provider: 'Lyrist',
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

    const tryGenius = async () => {
      const q = `${cleanTitle || rawTitle} ${cleanArtist}`.trim();
      if (!q) return null;
      try {
        const sr = await fetch(
          `https://genius.com/api/search/song?q=${encodeURIComponent(q)}`,
          {
            headers: { 'User-Agent': USER_AGENT },
            signal: AbortSignal.timeout(4500),
          }
        );
        if (!sr.ok) return null;
        const sJson = await sr.json();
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
          return {
            found: true,
            provider: 'Genius',
            syncedLines: [],
            plainLines,
          };
        }
      } catch {
        // ignore
      }
      return null;
    };

    const langParam = String(req.query.lang || 'original').toLowerCase();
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
        return res.json({ ...basePayload, language: 'original' });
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
      return res.json({
        found: true,
        provider: `${basePayload.provider} • ${langTag}`,
        language: transformed.appliedLang,
        syncedLines: transformed.syncedLines,
        plainLines: transformed.plainLines,
      });
    };

    if (providerPref === 'lyricsovh') {
      const ovh = await tryLyricsOvh();
      if (ovh) return finishWithLanguage(ovh);
      return res.json({ found: false, provider: 'Lyrics.ovh', syncedLines: [], plainLines: [] });
    }

    const lrc = await tryLrclib();
    if (lrc && lrc.syncedLines.length > 0) return finishWithLanguage(lrc);

    const ytm = providerPref !== 'lrclib' ? await tryYouTubeMusicLyrics() : null;
    if (ytm && ytm.syncedLines.length > 0) return finishWithLanguage(ytm);

    const netease = providerPref !== 'lrclib' ? await tryNeteaseLyrics() : null;
    if (netease && netease.syncedLines.length > 0) return finishWithLanguage(netease);

    if (lrc) return finishWithLanguage(lrc);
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

  // 7. Direct Latest-Release Update Check Endpoint (Rate-limit-free manifest primary, API fallback)
  app.get('/api/app-update', async (req, res) => {
    const defaultRepo = String(
      options.githubRepo || process.env.GITHUB_REPO || process.env.VITE_GITHUB_REPO || 'AmRohanOnly/FM-Music-'
    ).trim();
    const rawRepo = String(req.query.repo || defaultRepo).trim() || defaultRepo;
    const currentVersion = String(req.query.currentVersion || '1.0.0').trim() || '1.0.0';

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

    const cleanRepo = /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(
      rawRepo
        .replace(/^https?:\/\/github\.com\//i, '')
        .replace(/^github\.com\//i, '')
        .replace(/\.git$/i, '')
        .replace(/^\/+|\/+$/g, '')
    )
      ? rawRepo
          .replace(/^https?:\/\/github\.com\//i, '')
          .replace(/^github\.com\//i, '')
          .replace(/\.git$/i, '')
          .replace(/^\/+|\/+$/g, '')
      : defaultRepo;

    const packagesUrl = `https://github.com/${cleanRepo}?tab=packages`;
    const fallbackReleasePage = `https://github.com/${cleanRepo}/releases/latest`;
    const targetPlatform = String(req.query.target || '').trim().toLowerCase();

    // Primary: Direct rate-limit-free latest manifest (for Android)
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
            const releasePageUrl = `https://github.com/${cleanRepo}/releases/tag/${tagName}`;
            const updateAvailable = compareVersions(latestVersion, currentVersion) > 0;

            return res.json({
              repo: cleanRepo,
              currentVersion,
              latestVersion,
              tagName,
              versionCode: typeof mJson?.versionCode === 'number' ? mJson.versionCode : null,
              updateAvailable,
              releaseTitle: `FM Music ${tagName}`,
              releaseNotes: String(mJson?.releaseNotes || '').trim(),
              apkDownloadUrl:
                mJson?.apkUrl ||
                `https://github.com/${cleanRepo}/releases/latest/download/FM-Music-latest.apk`,
              releasePageUrl,
              packagesUrl,
              sizeBytes: Number(mJson?.sizeBytes || 0),
              publishedAt: String(mJson?.publishedAt || ''),
              mandatory: Boolean(mJson?.mandatory),
            });
          }
        }
      } catch {
        // Fall through cleanly to GitHub Releases API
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
          error: `Update check failed (HTTP ${ghRes.status})`,
        });
      }

      const rawPayload: any = await ghRes.json();
      const release: any =
        targetPlatform === 'windows' && Array.isArray(rawPayload)
          ? rawPayload.find((r: any) => {
              if (!r || r.draft) return false;
              const tag = String(r.tag_name || '').toLowerCase();
              const relAssets: Array<{ name?: string }> = Array.isArray(r.assets) ? r.assets : [];
              return tag.startsWith('win-') || relAssets.some((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe'));
            }) || null
          : targetPlatform === 'macos' && Array.isArray(rawPayload)
            ? rawPayload.find((r: any) => {
                if (!r || r.draft) return false;
                const tag = String(r.tag_name || '').toLowerCase();
                const relAssets: Array<{ name?: string }> = Array.isArray(r.assets) ? r.assets : [];
                return tag.startsWith('mac-') || relAssets.some((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg'));
              }) || null
            : rawPayload;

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
          : targetPlatform === 'macos'
            ? assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes('arm64') && a.name.toLowerCase().endsWith('.dmg')) ||
              assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg')) ||
              assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.zip')) ||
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
        targetPlatform === 'windows' || targetPlatform === 'macos'
          ? tagName.replace(/^(win|mac|ios)-/i, '').replace(/^v/i, '').trim() ||
            String(manifestData?.versionName || '').trim() ||
            currentVersion
          : String(manifestData?.versionName || '').trim() ||
            tagName.replace(/^(win|mac|ios)-/i, '').replace(/^v/i, '').trim() ||
            currentVersion;
      const versionCode = typeof manifestData?.versionCode === 'number' ? manifestData.versionCode : null;
      const apkDownloadUrl =
        targetPlatform === 'windows' || targetPlatform === 'macos'
          ? installerAsset?.browser_download_url || null
          : manifestData?.apkUrl || installerAsset?.browser_download_url || null;
      const sizeBytes =
        targetPlatform === 'windows' || targetPlatform === 'macos'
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

  const releaseCatalogCache = new BoundedLruCache<string, any>(4, 5 * 60 * 1000);

  app.get('/api/releases/catalog', async (_req, res) => {
    const repo = 'AmRohanOnly/FM-Music-';
    const cached = releaseCatalogCache.get(repo);
    if (cached) {
      return res.json(cached);
    }

    const fallbackReleasePage = `https://github.com/${repo}/releases/latest`;
    const buildFallbackPayload = (tagName = '', version = '1.0.72', publishedAt = '') => ({
      repo,
      tagName: tagName || `v${version}`,
      version,
      publishedAt,
      releasePageUrl: tagName ? `https://github.com/${repo}/releases/tag/${tagName}` : fallbackReleasePage,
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
        const version = tag.replace(/^v/i, '').trim() || '1.0.72';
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

        const payload = {
          repo,
          tagName: tag || `v${version}`,
          version,
          publishedAt: String(rel?.published_at || ''),
          releasePageUrl: String(rel?.html_url || fallbackReleasePage),
          platforms: {
            android: {
              url: apk?.browser_download_url || `https://github.com/${repo}/releases/latest/download/FM-Music-latest.apk`,
              fileName: apk?.name || 'FM-Music-latest.apk',
              sizeBytes: Number(apk?.size || 0),
            },
            windows: {
              url: win?.browser_download_url || `https://github.com/${repo}/releases/latest/download/FM-Music-Setup-latest.exe`,
              fileName: win?.name || 'FM-Music-Setup-latest.exe',
              sizeBytes: Number(win?.size || 0),
            },
            macArm64: {
              dmgUrl: macArmDmg?.browser_download_url || String(rel?.html_url || fallbackReleasePage),
              zipUrl: macArmZip?.browser_download_url || macArmDmg?.browser_download_url || String(rel?.html_url || fallbackReleasePage),
              dmgFileName: macArmDmg?.name || `FM-Music-macOS-${version}-arm64.dmg`,
              sizeBytes: Number(macArmDmg?.size || macArmZip?.size || 0),
            },
            macX64: {
              dmgUrl: macX64Dmg?.browser_download_url || String(rel?.html_url || fallbackReleasePage),
              zipUrl: macX64Zip?.browser_download_url || macX64Dmg?.browser_download_url || String(rel?.html_url || fallbackReleasePage),
              dmgFileName: macX64Dmg?.name || `FM-Music-macOS-${version}-x64.dmg`,
              sizeBytes: Number(macX64Dmg?.size || macX64Zip?.size || 0),
            },
            ios: {
              url: ipa?.browser_download_url || `https://github.com/${repo}/releases/latest/download/FM-Music-iOS-latest.ipa`,
              fileName: ipa?.name || 'FM-Music-iOS-latest.ipa',
              sizeBytes: Number(ipa?.size || 0),
            },
          },
        };
        releaseCatalogCache.set(repo, payload);
        return res.json(payload);
      }
    } catch {
      // Fall back to update-manifest.json or static latest URLs
    }

    try {
      const mRes = await fetch(`https://github.com/${repo}/releases/latest/download/update-manifest.json`, {
        signal: AbortSignal.timeout(4500),
      });
      if (mRes.ok) {
        const mJson: any = await mRes.json();
        const ver = String(mJson?.versionName || '1.0.72').replace(/^v/i, '').trim();
        const tag = String(mJson?.tagName || `v${ver}`);
        const payload = buildFallbackPayload(tag, ver, String(mJson?.publishedAt || ''));
        releaseCatalogCache.set(repo, payload);
        return res.json(payload);
      }
    } catch {}

    return res.json(buildFallbackPayload());
  });

  // 7. Playlist Importer (Spotify URL, YouTube Music URL, Apple Music URL, CSV/M3U/Text)
  app.post('/api/playlists/import', async (req, res) => {
    const rawUrl = String(req.body?.url || '').trim();
    const rawText = String(req.body?.rawText || '').trim();
    const customName = String(req.body?.name || '').trim();

    if (!rawUrl && !rawText) {
      return res.status(400).json({ error: 'Provide a Spotify/YouTube playlist URL or track list.' });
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
                  durationSec: typeof item?.duration === 'number' ? Math.round(item.duration / 1000) : undefined,
                }))
                .filter((t: ImportedTrackStub) => Boolean(t.title));
            } else if (spotify.type === 'track' && entity?.title) {
              stubs = [{
                title: String(entity.title).trim(),
                artist: Array.isArray(entity.artists)
                  ? entity.artists.map((a: any) => a?.name).filter(Boolean).join(', ')
                  : String(entity.subtitle || ''),
              }];
            }
          }

          if (stubs.length === 0) {
            const titleMatch = html.match(/<meta property="og:title" content="([^"]+)"/i);
            if (titleMatch && !customName) {
              playlistName = titleMatch[1].replace(/\s*\|\s*Spotify.*$/i, '').trim();
            }
          }
        }

        // Secondary fallback: open.spotify.com public HTML JSON-LD / track meta
        if (stubs.length === 0) {
          const webRes = await fetch(`https://open.spotify.com/${spotify.type}/${spotify.id}`, {
            headers: { 'User-Agent': USER_AGENT },
            signal: AbortSignal.timeout(7000),
          });
          if (webRes.ok) {
            const html = await webRes.text();
            const titleMatch = html.match(/<title>([^<]+)<\/title>/i);
            if (titleMatch && !customName) {
              playlistName = titleMatch[1].replace(/\s*[-|]\s*(?:playlist|Spotify).*$/i, '').trim() || playlistName;
            }
            const trackMatches = Array.from(
              html.matchAll(/<meta name="music:song" content="https:\/\/open\.spotify\.com\/track\/([A-Za-z0-9]+)"/gi)
            );
            for (const m of trackMatches.slice(0, 30)) {
              const tRes = await fetch(`https://open.spotify.com/oembed?url=https://open.spotify.com/track/${m[1]}`, {
                signal: AbortSignal.timeout(3000),
              }).catch(() => null);
              if (tRes && tRes.ok) {
                const td = await tRes.json();
                if (td?.title) {
                  stubs.push({ title: String(td.title).trim(), artist: '' });
                }
              }
            }
          }
        }
      } catch {
        // handled below if empty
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
          const data = await r.json();
          const headerTitle =
            data?.header?.musicResponsiveHeaderRenderer?.title?.runs?.[0]?.text ||
            data?.header?.musicDetailHeaderRenderer?.title?.runs?.[0]?.text;
          if (headerTitle && !customName) {
            playlistName = String(headerTitle);
          }

          const rawStr = JSON.stringify(data);
          // Collect musicResponsiveListItemRenderer or playlistVideoRenderer items via targeted traversal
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
              const artist = artistRuns.find((ru: any) => {
                const txt = String(ru?.text || '').trim();
                return txt && !['•', ',', '&', 'Song', 'Video'].includes(txt);
              })?.text || '';
              const thumbs = mrl?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails || [];
              const thumbUrl = thumbs[thumbs.length - 1]?.url || (vid ? `https://i.ytimg.com/vi/${vid}/hqdefault.jpg` : '');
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
          if (rawStr.length > 2) walk(data);
          stubs = collected;
        }
      } catch {
        // ignore
      }
    } else if (rawUrl && !spotify && !ytListId) {
      try {
        await validatePublicHttpUrl(rawUrl);
      } catch (err: unknown) {
        const message = err instanceof Error ? err.message : 'Blocked unsafe or private URL.';
        return res.status(403).json({ error: message });
      }
      sourcePlatform = rawUrl.includes('music.apple.com') ? 'Apple Music' : 'Web Playlist';
      try {
        const r = await safeExternalFetch(rawUrl, {
          headers: { 'User-Agent': USER_AGENT },
          signal: AbortSignal.timeout(7000),
        });
        if (r.ok) {
          const html = await r.text();
          const titleMatch = html.match(/<title>([^<]+)<\/title>/i);
          if (titleMatch && !customName) {
            playlistName = titleMatch[1].replace(/\s*[-|•]\s*(Apple Music|YouTube Music|JioSaavn).*$/i, '').trim() || playlistName;
          }
          const ldBlocks = Array.from(
            html.matchAll(/<script[^>]*type="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/gi)
          );
          for (const b of ldBlocks) {
            try {
              const obj = JSON.parse(b[1]);
              const list = Array.isArray(obj?.track) ? obj.track : Array.isArray(obj?.itemListElement) ? obj.itemListElement : [];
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
        if (err instanceof SsrfBlockedError) {
          return res.status(403).json({ error: err.message });
        }
        // ignore network errors cleanly
      }
    } else if (rawText) {
      const parsed = parseRawPlaylistTextOrFile(rawText, playlistName);
      playlistName = customName || parsed.playlistName;
      sourcePlatform = parsed.sourcePlatform;
      stubs = parsed.tracks;
    }

    if (stubs.length === 0) {
      return res.status(400).json({
        error: 'Could not extract tracks from that link or text. Try pasting the track list ("Title - Artist") or Exportify CSV if the playlist is private.',
      });
    }

    // Resolve tracks against InnerTube in small parallel batches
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
              // fall back to unresolved track stub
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

    return res.json({
      found: true,
      playlistName,
      sourcePlatform,
      totalParsed: stubs.length,
      matchedCount: resolvedTracks.filter((t) => Boolean(t.youtubeId)).length,
      tracks: resolvedTracks,
    });
  });

  // 8. Windows In-App Auto-Update Downloader (loopback only, PE signature checked)
  const winUpdateState: {
    phase: 'idle' | 'downloading' | 'verifying' | 'ready' | 'error';
    percent: number;
    downloadedBytes: number;
    totalBytes: number;
    installerPath: string;
    error: string;
  } = {
    phase: 'idle',
    percent: 0,
    downloadedBytes: 0,
    totalBytes: 0,
    installerPath: '',
    error: '',
  };

  let winUpdateInProgress = false;

  app.get('/api/app/install-windows-update/status', (_req, res) => {
    res.json(winUpdateState);
  });

  app.post('/api/app/install-windows-update', async (req, res) => {
    if (!isLoopbackRequest(req)) {
      return res.status(403).json({ error: 'Localhost only.' });
    }

    const rawUrl = String(req.body?.downloadUrl || '').trim();
    const expectedShaInput = String(req.body?.sha256 || '').trim().toLowerCase();
    const ver = String(req.body?.version || 'latest').replace(/[^0-9A-Za-z._-]/g, '');
    if (expectedShaInput && !/^[a-f0-9]{64}$/.test(expectedShaInput)) {
      return res.status(400).json({ error: 'Invalid SHA-256 checksum format.' });
    }

    let parsed: URL;
    try {
      parsed = new URL(rawUrl);
    } catch {
      return res.status(400).json({ error: 'Invalid installer download URL.' });
    }

    const isPinnedGithubReleaseUrl = (u: URL): boolean => {
      if (u.protocol !== 'https:') return false;
      const h = u.hostname.toLowerCase();
      return (
        h === 'github.com' &&
        /^\/amrohanonly\/fm-music-\/releases\/(download|latest\/download)\//i.test(u.pathname) &&
        !u.pathname.includes('..')
      );
    };
    const isAllowedReleaseRedirectHost = (u: URL): boolean => {
      if (u.protocol !== 'https:') return false;
      if (isPinnedGithubReleaseUrl(u)) return true;
      const h = u.hostname.toLowerCase();
      return (
        h === 'objects.githubusercontent.com' ||
        h === 'release-assets.githubusercontent.com' ||
        h === 'github-releases.githubusercontent.com'
      );
    };

    if (!isPinnedGithubReleaseUrl(parsed)) {
      return res.status(403).json({ error: 'Installer URL is not from the pinned AmRohanOnly/FM-Music- releases path.' });
    }

    if (process.platform !== 'win32') {
      return res.status(400).json({ error: 'In-app NSIS updater is only available on Windows.' });
    }

    if (winUpdateInProgress) {
      return res.status(409).json({ error: 'An update download is already in progress.' });
    }
    winUpdateInProgress = true;

    const fetchPinnedReleaseAsset = async (assetUrl: string, timeoutMs = 15000): Promise<Response> => {
      let current = assetUrl;
      for (let hop = 0; hop <= 6; hop++) {
        const u = new URL(current);
        const ok = hop === 0 ? isPinnedGithubReleaseUrl(u) : isAllowedReleaseRedirectHost(u);
        if (!ok) {
          throw new Error('Blocked unpinned redirect target for Windows installer.');
        }
        const resp = await fetch(u.toString(), {
          headers: { 'User-Agent': 'FM-Music-Updater/1.0' },
          redirect: 'manual',
          signal: AbortSignal.timeout(timeoutMs),
        });
        if (resp.status >= 300 && resp.status < 400) {
          const loc = resp.headers.get('location');
          try {
            await resp.body?.cancel();
          } catch {
            // ignore
          }
          if (!loc) return resp;
          current = new URL(loc, u).toString();
          continue;
        }
        return resp;
      }
      throw new Error('Too many redirects while fetching Windows release asset.');
    };

    let tempPartPathRef = '';
    let fileStream: fs.WriteStream | null = null;
    try {
      winUpdateState.phase = 'downloading';
      winUpdateState.percent = 0;
      winUpdateState.downloadedBytes = 0;
      winUpdateState.totalBytes = 0;
      winUpdateState.installerPath = '';
      winUpdateState.error = '';

      let expectedSha256 = expectedShaInput;
      if (!expectedSha256) {
        try {
          const shaRes = await fetchPinnedReleaseAsset(`${parsed.toString()}.sha256`, 8000);
          if (shaRes.ok) {
            const rawSha = (await shaRes.text()).trim().split(/\s+/)[0]?.toLowerCase() || '';
            if (!/^[a-f0-9]{64}$/.test(rawSha)) {
              throw new Error('Release checksum file is malformed.');
            }
            expectedSha256 = rawSha;
          }
        } catch (shaErr: unknown) {
          if (shaErr instanceof Error && shaErr.message.includes('malformed')) {
            throw shaErr;
          }
          // Companion .sha256 may not exist on older pre-Phase-3.1 releases
        }
      }

      const dlRes = await fetchPinnedReleaseAsset(parsed.toString(), 120000);
      if (!dlRes.ok || !dlRes.body) {
        throw new Error(`Installer download failed (HTTP ${dlRes.status})`);
      }

      const contentLen = Number(dlRes.headers.get('content-length') || 0);
      winUpdateState.totalBytes = Number.isFinite(contentLen) ? contentLen : 0;

      const updateDir = path.join(os.tmpdir(), 'FMMusicUpdate');
      fs.mkdirSync(updateDir, { recursive: true });
      const targetExe = path.join(updateDir, `FM-Music-Setup-${ver || 'latest'}.exe`);
      const tempPart = `${targetExe}.part`;
      tempPartPathRef = tempPart;

      fileStream = fs.createWriteStream(tempPart);
      let streamWriteError: unknown = null;
      fileStream.on('error', (err) => {
        streamWriteError = err;
      });

      const hash = crypto.createHash('sha256');
      const reader = dlRes.body.getReader();
      let received = 0;

      while (true) {
        if (streamWriteError) throw streamWriteError;
        const { done, value } = await reader.read();
        if (done) break;
        if (value && value.byteLength > 0) {
          const chunk = Buffer.from(value);
          hash.update(chunk);
          received += chunk.byteLength;
          if (!fileStream.write(chunk)) {
            await once(fileStream, 'drain');
          }
          winUpdateState.downloadedBytes = received;
          winUpdateState.percent =
            winUpdateState.totalBytes > 0
              ? Math.min(99, Math.round((received / winUpdateState.totalBytes) * 100))
              : 50;
        }
      }
      await new Promise<void>((resolve, reject) => {
        if (streamWriteError) return reject(streamWriteError);
        fileStream!.once('error', reject);
        fileStream!.end(() => resolve());
      });
      fileStream = null;

      winUpdateState.phase = 'verifying';
      const stat = fs.statSync(tempPart);
      if (stat.size < 4_000_000) {
        throw new Error('Downloaded installer appears truncated.');
      }
      const fd = fs.openSync(tempPart, 'r');
      const magic = Buffer.alloc(2);
      fs.readSync(fd, magic, 0, 2, 0);
      fs.closeSync(fd);
      if (magic[0] !== 0x4d || magic[1] !== 0x5a) {
        throw new Error('Downloaded file is not a valid Windows executable.');
      }
      if (expectedSha256) {
        const actualSha256 = hash.digest('hex').toLowerCase();
        if (actualSha256 !== expectedSha256) {
          throw new Error('Downloaded installer failed SHA-256 checksum verification.');
        }
      }

      if (fs.existsSync(targetExe)) fs.unlinkSync(targetExe);
      fs.renameSync(tempPart, targetExe);
      tempPartPathRef = '';

      winUpdateState.phase = 'ready';
      winUpdateState.percent = 100;
      winUpdateState.installerPath = targetExe;
      return res.json({ ready: true, installerPath: targetExe, sizeBytes: stat.size });
    } catch (err: unknown) {
      try {
        fileStream?.destroy();
      } catch {
        // ignore
      }
      try {
        if (tempPartPathRef && fs.existsSync(tempPartPathRef)) {
          fs.unlinkSync(tempPartPathRef);
        }
      } catch {
        // ignore
      }
      const msg = err instanceof Error ? err.message : 'Update download failed';
      winUpdateState.phase = 'error';
      winUpdateState.error = msg;
      return res.status(502).json({ error: msg });
    } finally {
      winUpdateInProgress = false;
    }
  });

  // Vite middleware in dev or static serving in production
  const isWebMode = process.argv.includes('--web');
  const isCloudEnv = Boolean(
    process.env.RENDER ||
      process.env.RAILWAY_ENVIRONMENT ||
      process.env.FLY_APP_NAME ||
      process.env.K_SERVICE ||
      process.env.FM_PUBLIC_WEB === '1'
  );
  const isProd =
    options.forceProdStatic ||
    isWebMode ||
    isCloudEnv ||
    process.env.FM_FORCE_STATIC === '1' ||
    process.env.NODE_ENV === 'production';

  const preferredDist =
    options.staticDistDir ||
    process.env.FM_STATIC_DIST_DIR ||
    path.join(currentDir, 'dist');
  const cwdDist = path.join(process.cwd(), 'dist');
  const distPath = fs.existsSync(preferredDist) ? preferredDist : cwdDist;

  if (!isProd) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else if (fs.existsSync(distPath)) {
    app.use(
      express.static(distPath, {
        setHeaders: (res, filePath) => {
          if (filePath.endsWith('sw.js')) {
            res.setHeader('Cache-Control', 'no-cache, no-store, must-revalidate');
          } else if (filePath.endsWith('.webmanifest')) {
            res.setHeader('Content-Type', 'application/manifest+json; charset=utf-8');
          }
        },
      })
    );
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
  const shouldExposeLan =
    isWebMode ||
    isCloudEnv ||
    (process.env.PORT !== undefined && process.env.PORT !== '');
  const listenHost = options.host || process.env.HOST || (shouldExposeLan ? '0.0.0.0' : '127.0.0.1');

  const server = await new Promise<Server>((resolve, reject) => {
    const s = app.listen(requestedPort, listenHost, () => {
      const addr = s.address();
      const boundPort = typeof addr === 'object' && addr ? addr.port : requestedPort;
      console.log(`FM Music server listening on http://${listenHost}:${boundPort}`);
      if (listenHost === '0.0.0.0' && !isCloudEnv) {
        const lanIps = getLocalLanIps();
        if (lanIps.length > 0) {
          console.log(`Open on iPhone / Mac (same Wi-Fi): http://${lanIps[0]}:${boundPort}`);
        }
      }
      resolve(s);
    });
    s.on('error', reject);
  });

  const addr = server.address();
  const port = typeof addr === 'object' && addr ? addr.port : requestedPort;
  if (handoffEnabled && !isCloudEnv) {
    startLanHandoffBridge().catch(() => {});
  }
  server.on('close', () => {
    stopLanHandoffBridge().catch(() => {});
  });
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
