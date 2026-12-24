import express from 'express';
import path from 'path';
import fs from 'fs';
import os from 'os';
import crypto from 'crypto';
import dnsSync from 'dns';
import dns from 'dns/promises';
import net from 'net';
import dgram from 'dgram';
import http from 'http';
import { once } from 'events';
import { fileURLToPath } from 'url';
import { Readable } from 'stream';
import type { Server } from 'http';
import {
  BoundedLruCache,
  buildBoundedForwardRangeHeader,
  checkGitHubAppUpdate,
  extractBestAudioStream,
  type ExtractedStreamEntry,
  fetchLyricsBundle,
  fetchRegionalCharts,
  fetchReleaseCatalog,
  fetchSuggestionsBundle,
  fetchUpNextSuggestions,
  fetchYouTubeMusicAlbumPage,
  fetchYouTubeMusicArtistPage,
  fetchYouTubeMusicSearchSuggestions,
  importExternalPlaylist,
  isAllowedArtworkUrl,
  normalizeSearchMode,
  searchYouTubeMusic,
  USER_AGENT,
} from './src/services/musicBackendCore.ts';
import { evaluateSaavnArtistMatch, isGenericChannelOrLabel } from './src/services/saavnStreamResolver.ts';

// Dual-stack ISPs frequently stall on IPv6 before falling back to IPv4 on Windows PCs.
// Preferring IPv4 first while keeping autoSelectFamily(true) prevents 3-6s fetch/stream stalls.
try {
  if (typeof dnsSync.setDefaultResultOrder === 'function') {
    dnsSync.setDefaultResultOrder('ipv4first');
  }
  if (typeof (net as any).setDefaultAutoSelectFamily === 'function') {
    (net as any).setDefaultAutoSelectFamily(true);
  }
  if (typeof (net as any).setDefaultAutoSelectFamilyAttemptTimeout === 'function') {
    (net as any).setDefaultAutoSelectFamilyAttemptTimeout(1200);
  }
} catch {
  // ignore on older Node runtimes
}

const currentDir =
  typeof __dirname !== 'undefined' && __dirname
    ? __dirname
    : path.dirname(fileURLToPath(import.meta.url));

const repoSearchRoots = Array.from(
  new Set([currentDir, path.resolve(currentDir, '..'), process.cwd()])
);

function findRepoFile(relativeCandidates: string[]): string | undefined {
  for (const rel of relativeCandidates) {
    for (const root of repoSearchRoots) {
      const candidate = path.join(root, rel);
      if (fs.existsSync(candidate)) {
        return candidate;
      }
    }
  }
  return undefined;
}

function readPackageVersion(): string {
  try {
    const pkgPath = findRepoFile(['package.json']);
    if (pkgPath) {
      const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
      if (typeof pkg?.version === 'string' && pkg.version.trim()) {
        return pkg.version.trim();
      }
    }
  } catch {
    // ignore invalid package.json
  }
  return '1.0.0';
}

function normalizeRemoteIp(raw?: string): string {
  const trimmed = String(raw || '').trim().split('%')[0];
  return trimmed.toLowerCase().startsWith('::ffff:') ? trimmed.slice(7) : trimmed;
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

  // 1. Live YouTube Music Full-Length Song Search & Broad YouTube Video Search
  app.get('/api/search', async (req, res) => {
    const query = String(req.query.q || '').trim();
    const mode = normalizeSearchMode(String(req.query.mode || 'songs'));
    if (!query) {
      return res.status(400).json({ error: 'Search query is required' });
    }

    try {
      const items = await searchYouTubeMusic(query, 20, mode);
      return res.json({
        query,
        mode,
        totalResults: items.length,
        items,
      });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Search failed';
      return res.status(500).json({ error: message, mode, items: [] });
    }
  });

  // 2. Resolve an embeddable alternate YouTube video ID for a song title + artist
  app.get('/api/resolve-track', async (req, res) => {
    const query = String(req.query.q || '').trim();
    const excludeRaw = String(req.query.exclude || '').trim();
    const excludeSet = new Set(
      excludeRaw
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean)
    );
    if (!query) {
      return res.status(400).json({ error: 'Query is required' });
    }

    try {
      const items = await searchYouTubeMusic(query, 10);
      const candidates: typeof items = [];
      for (const item of items) {
        if (!item.youtubeId || excludeSet.has(item.youtubeId)) continue;
        try {
          const oe = await fetch(
            `https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=${encodeURIComponent(item.youtubeId)}&format=json`,
            { signal: AbortSignal.timeout(2500) }
          );
          const ok = oe.ok;
          try {
            await oe.body?.cancel();
          } catch {
            // ignore
          }
          if (ok) {
            candidates.push(item);
            if (candidates.length >= 4) break;
          }
        } catch {
          // try next candidate
        }
      }
      if (candidates.length > 0) {
        return res.json({ found: true, track: candidates[0], candidates });
      }
      const fallback = items.filter((it) => it.youtubeId && !excludeSet.has(it.youtubeId));
      return res.json({ found: false, track: fallback[0] || items[0] || null, candidates: fallback.slice(0, 4) });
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

  const parseExcludeIds = (raw: unknown): string[] =>
    String(raw || '')
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);

  // 2b. Optimized Up Next & Spotify Suggestions Endpoints
  app.get('/api/suggestions', async (req, res) => {
    const videoId = String(req.query.videoId || '').trim();
    const q = String(req.query.q || '').trim();
    const artist = String(req.query.artist || '').trim();
    const title = String(req.query.title || '').trim();
    const vibe = String(req.query.vibe || '').trim();
    const mode = String(req.query.mode || '').trim();
    const tuner = String(req.query.tuner || 'all').trim();
    const source = String(req.query.source || 'auto').trim();
    const limit = Number(req.query.limit || 0) || undefined;
    const excludeIds = parseExcludeIds(req.query.exclude);
    try {
      const bundle = await fetchSuggestionsBundle({
        videoId,
        q,
        artist,
        title,
        vibe,
        mode,
        tuner,
        source,
        excludeIds,
        limit,
      });
      return res.json(bundle);
    } catch {
      return res.json({
        source: source === 'spotify' ? 'spotify' : source === 'ytm' ? 'ytm' : 'auto',
        resolvedSource: 'youtube_music',
        spotifyConfigured: Boolean(process.env.SPOTIFY_CLIENT_ID && process.env.SPOTIFY_CLIENT_SECRET),
        spotifyMode: 'none',
        tracks: [],
        spotifyTracks: [],
      });
    }
  });

  app.get('/api/suggestions/:videoId', async (req, res) => {
    const cleanId = String(req.params.videoId || '').trim();
    const q = String(req.query.q || '').trim();
    const artist = String(req.query.artist || '').trim();
    const title = String(req.query.title || '').trim();
    const vibe = String(req.query.vibe || '').trim();
    const mode = String(req.query.mode || '').trim();
    const tuner = String(req.query.tuner || 'all').trim();
    const source = String(req.query.source || 'auto').trim();
    const limit = Number(req.query.limit || 0) || undefined;
    const excludeIds = parseExcludeIds(req.query.exclude);
    if (!cleanId) {
      return res.json({
        source: 'auto',
        resolvedSource: 'youtube_music',
        spotifyConfigured: Boolean(process.env.SPOTIFY_CLIENT_ID && process.env.SPOTIFY_CLIENT_SECRET),
        spotifyMode: 'none',
        tracks: [],
        spotifyTracks: [],
      });
    }
    try {
      const bundle = await fetchSuggestionsBundle({
        videoId: cleanId,
        q,
        artist,
        title,
        vibe,
        mode,
        tuner,
        source,
        excludeIds,
        limit,
      });
      return res.json(bundle);
    } catch {
      return res.json({
        videoId: cleanId,
        source: source === 'spotify' ? 'spotify' : source === 'ytm' ? 'ytm' : 'auto',
        resolvedSource: 'youtube_music',
        spotifyConfigured: Boolean(process.env.SPOTIFY_CLIENT_ID && process.env.SPOTIFY_CLIENT_SECRET),
        spotifyMode: 'none',
        tracks: [],
        spotifyTracks: [],
      });
    }
  });

  app.get('/api/radio', async (req, res) => {
    const videoId = String(req.query.videoId || '').trim();
    const title = String(req.query.title || '').trim();
    const artist = String(req.query.artist || '').trim();
    const vibe = String(req.query.vibe || '').trim();
    const tuner = String(req.query.tuner || 'all').trim();
    const excludeIds = parseExcludeIds(req.query.exclude);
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
        excludeIds,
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

  const readRawDownloadsIndex = (): StoredDownloadRecord[] => {
    try {
      if (!fs.existsSync(FM_DOWNLOADS_INDEX)) return [];
      const raw = JSON.parse(fs.readFileSync(FM_DOWNLOADS_INDEX, 'utf8'));
      if (!Array.isArray(raw)) return [];
      return raw.filter(
        (entry): entry is StoredDownloadRecord =>
          Boolean(entry?.track?.id && typeof entry.filePath === 'string' && entry.filePath.trim())
      );
    } catch {
      return [];
    }
  };

  const readDownloadsIndex = (): StoredDownloadRecord[] => {
    return readRawDownloadsIndex().filter((entry) => fs.existsSync(entry.filePath));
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
    const records = readRawDownloadsIndex();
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

    const isLocalTrackId =
      String(track.id).startsWith('local_') || String(track.id).startsWith('uploaded_');
    let ytId = String(track.youtubeId || track.id || '')
      .replace(/^ytm_/, '')
      .trim();
    const trackMetaOpts = {
      title: typeof track.title === 'string' ? track.title : undefined,
      artist: typeof track.artist === 'string' ? track.artist : undefined,
      durationSec: Number(track.duration) || undefined,
    };

    if (!ytId && !isLocalTrackId && trackMetaOpts.title) {
      const searched = await searchYouTubeMusic(
        `${trackMetaOpts.title} ${trackMetaOpts.artist || ''}`.trim(),
        3
      ).catch(() => []);
      if (searched[0]?.youtubeId) {
        ytId = searched[0].youtubeId;
      }
    }

    let validatedFallbackUrl = '';
    if (typeof track.fallbackAudio === 'string' && track.fallbackAudio.trim()) {
      const candidateFallback = track.fallbackAudio.trim();
      if (/^https?:\/\//i.test(candidateFallback)) {
        try {
          const validated = await validatePublicHttpUrl(candidateFallback);
          validatedFallbackUrl = validated.toString();
        } catch (err: unknown) {
          const message = err instanceof Error ? err.message : 'Blocked unsafe fallback audio URL';
          return res.status(403).json({ error: message });
        }
      }
    }

    interface DownloadCandidate {
      url: string;
      userAgent: string;
      mimeType: string;
      totalExpectedBytes: number;
      isFallbackUrl: boolean;
      sourceLabel: string;
      refreshFn?: () => Promise<ExtractedStreamEntry | null>;
    }

    const downloadStreamToTempFile = async (
      candidate: DownloadCandidate,
      tempPartPath: string
    ): Promise<{ sizeBytes: number; resolvedMime: string }> => {
      const cleanMime = candidate.mimeType.split(';')[0].trim().toLowerCase();
      let resolvedMime =
        cleanMime ||
        getMimeForExt(
          cleanMime.includes('webm')
            ? '.webm'
            : cleanMime.includes('mpeg') || cleanMime.includes('mp3')
            ? '.mp3'
            : cleanMime.includes('ogg')
            ? '.ogg'
            : '.m4a'
        );

      const fetchDownload = (url: string, init: RequestInit) =>
        candidate.isFallbackUrl ? safeExternalFetch(url, init) : fetch(url, init);

      if (fs.existsSync(tempPartPath)) {
        try {
          fs.unlinkSync(tempPartPath);
        } catch {}
      }

      const out = fs.createWriteStream(tempPartPath);
      const chunkSize = 1_500_000;
      let streamUrl = candidate.url;
      let streamUserAgent = candidate.userAgent || USER_AGENT;

      try {
        if (candidate.totalExpectedBytes > 0) {
          let offset = 0;
          while (offset < candidate.totalExpectedBytes) {
            const end = Math.min(offset + chunkSize - 1, candidate.totalExpectedBytes - 1);
            let up: globalThis.Response | null = null;
            for (let chunkTry = 0; chunkTry < 2; chunkTry++) {
              try {
                const attemptRes = await fetchDownload(streamUrl, {
                  headers: { 'User-Agent': streamUserAgent, Range: `bytes=${offset}-${end}` },
                  signal: AbortSignal.timeout(15000),
                });
                if (attemptRes.ok || attemptRes.status === 206) {
                  up = attemptRes;
                  break;
                }
                if ((attemptRes.status === 403 || attemptRes.status === 410) && candidate.refreshFn && chunkTry === 0) {
                  const refreshed = await candidate.refreshFn();
                  if (refreshed?.url && refreshed.source === candidate.sourceLabel) {
                    streamUrl = refreshed.url;
                    streamUserAgent = refreshed.userAgent || USER_AGENT;
                    continue;
                  }
                }
                if (attemptRes.status >= 500 && chunkTry === 0) continue;
                throw new Error(`Audio download failed (${attemptRes.status})`);
              } catch (err) {
                if (chunkTry === 1) throw err;
              }
            }
            if (!up || (!up.ok && up.status !== 206)) {
              throw new Error(`Audio download failed (${up?.status || 502})`);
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
          throw new Error('Downloaded audio file was empty');
        }
        return { sizeBytes: stat.size, resolvedMime };
      } catch (err) {
        try {
          out.destroy();
        } catch {}
        if (fs.existsSync(tempPartPath)) {
          try {
            fs.unlinkSync(tempPartPath);
          } catch {}
        }
        throw err;
      }
    };

    const tempPartPath = path.join(FM_DOWNLOADS_DIR, `.downloading_${sanitizeFileName(track.id)}.part`);
    const videoIdCandidates: string[] = ytId && !isLocalTrackId ? [ytId] : [];
    const excludedSources: string[] = [];
    let completedDownload: { sizeBytes: number; resolvedMime: string; usedYtId: string } | null = null;
    let lastDownloadErr: unknown = null;

    if (videoIdCandidates.length > 0 && trackMetaOpts.title) {
      const altSearch = await searchYouTubeMusic(
        `${trackMetaOpts.title} ${trackMetaOpts.artist || ''}`.trim(),
        4
      ).catch(() => []);
      for (const alt of altSearch) {
        if (!alt.youtubeId || videoIdCandidates.includes(alt.youtubeId)) continue;
        if (
          trackMetaOpts.artist &&
          !isGenericChannelOrLabel(trackMetaOpts.artist) &&
          !evaluateSaavnArtistMatch(trackMetaOpts.artist, alt.artist || '').matched
        ) {
          continue;
        }
        videoIdCandidates.push(alt.youtubeId);
        break;
      }
    }

    for (const candidateYtId of videoIdCandidates) {
      const localExcluded = [...excludedSources];
      for (let attempt = 0; attempt < 5; attempt++) {
        const entry = await extractBestAudioStream(candidateYtId, true, {
          ...trackMetaOpts,
          excludeSources: localExcluded,
        });
        if (!entry?.url) break;
        try {
          const downloaded = await downloadStreamToTempFile(
            {
              url: entry.url,
              userAgent: entry.userAgent || USER_AGENT,
              mimeType: entry.mimeType || 'audio/mp4',
              totalExpectedBytes: parseInt(entry.contentLength || '0', 10) || 0,
              isFallbackUrl: false,
              sourceLabel: entry.source,
              refreshFn: () =>
                extractBestAudioStream(candidateYtId, true, {
                  ...trackMetaOpts,
                  excludeSources: localExcluded,
                }),
            },
            tempPartPath
          );
          completedDownload = { ...downloaded, usedYtId: candidateYtId };
          break;
        } catch (err) {
          lastDownloadErr = err;
          if (entry.source && !localExcluded.includes(entry.source)) {
            localExcluded.push(entry.source);
          } else {
            break;
          }
        }
      }
      if (completedDownload) break;
    }

    if (!completedDownload && validatedFallbackUrl) {
      try {
        const downloaded = await downloadStreamToTempFile(
          {
            url: validatedFallbackUrl,
            userAgent: USER_AGENT,
            mimeType: 'audio/mp4',
            totalExpectedBytes: 0,
            isFallbackUrl: true,
            sourceLabel: 'fallback_url',
          },
          tempPartPath
        );
        completedDownload = { ...downloaded, usedYtId: ytId };
      } catch (err) {
        lastDownloadErr = err;
      }
    }

    if (!completedDownload) {
      const errMsg =
        lastDownloadErr instanceof Error && lastDownloadErr.message
          ? lastDownloadErr.message
          : 'No downloadable ad-free audio stream found for this track';
      return res.status(lastDownloadErr ? 502 : 422).json({ error: errMsg });
    }

    const cleanFinalMime = completedDownload.resolvedMime.toLowerCase();
    const ext = cleanFinalMime.includes('webm')
      ? 'webm'
      : cleanFinalMime.includes('mpeg') || cleanFinalMime.includes('mp3')
      ? 'mp3'
      : cleanFinalMime.includes('ogg')
      ? 'ogg'
      : 'm4a';

    const baseFileName = `${sanitizeFileName(track.artist || 'Artist')} - ${sanitizeFileName(
      track.title || 'Song'
    )} [${sanitizeFileName(completedDownload.usedYtId || track.id, 'track')}].${ext}`;
    const targetPath = path.join(FM_DOWNLOADS_DIR, baseFileName);

    try {
      if (fs.existsSync(targetPath)) fs.unlinkSync(targetPath);
      fs.renameSync(tempPartPath, targetPath);

      const savedTrack = {
        ...track,
        youtubeId: track.youtubeId || completedDownload.usedYtId || undefined,
        fallbackAudio: `/api/downloads/audio/${encodeURIComponent(String(track.id))}`,
        localFilePath: targetPath,
      };
      const updated = [
        {
          track: savedTrack,
          filePath: targetPath,
          mimeType: completedDownload.resolvedMime,
          sizeBytes: completedDownload.sizeBytes,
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
        sizeBytes: completedDownload.sizeBytes,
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
    const records = readRawDownloadsIndex();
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
    const rawExclude = typeof req.query.exclude === 'string' ? req.query.exclude : '';
    const excludeSources = rawExclude
      ? rawExclude.split(',').map((s) => s.trim()).filter(Boolean)
      : [];
    const parsedDuration = Number(req.query.duration || 0);
    const streamOpts = {
      title: typeof req.query.title === 'string' ? req.query.title.trim() || undefined : undefined,
      artist: typeof req.query.artist === 'string' ? req.query.artist.trim() || undefined : undefined,
      durationSec: Number.isFinite(parsedDuration) && parsedDuration > 0 ? parsedDuration : undefined,
      excludeSources,
    };
    const entry = await extractBestAudioStream(cleanId, forceRefresh, streamOpts);
    if (entry) {
      const proxyParams = new URLSearchParams();
      if (streamOpts.title) proxyParams.set('title', streamOpts.title);
      if (streamOpts.artist) proxyParams.set('artist', streamOpts.artist);
      if (streamOpts.durationSec) proxyParams.set('duration', String(streamOpts.durationSec));
      if (excludeSources.length > 0) proxyParams.set('exclude', excludeSources.join(','));
      const proxyQs = proxyParams.toString();
      return res.json({
        videoId: entry.videoId,
        url: entry.url,
        proxyUrl: `/api/audio-proxy/${encodeURIComponent(entry.videoId)}${proxyQs ? `?${proxyQs}` : ''}`,
        mimeType: entry.mimeType,
        bitrate: entry.bitrate,
        audioQuality: entry.audioQuality,
        itag: entry.itag,
        contentLength: entry.contentLength,
        expiresInSeconds: Math.max(60, Math.round((entry.expiresAt - Date.now()) / 1000)),
        approxDurationMs: entry.approxDurationMs,
        ...(typeof entry.loudnessDb === 'number' ? { loudnessDb: entry.loudnessDb } : {}),
        source: entry.source,
        isSigned: entry.isSigned,
        cipherDeobfuscated: entry.cipherDeobfuscated,
        directCorsSafe: Boolean(entry.directCorsSafe),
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

    const rawExclude = typeof req.query.exclude === 'string' ? req.query.exclude : '';
    const excludeSources = rawExclude
      ? rawExclude.split(',').map((s) => s.trim()).filter(Boolean)
      : [];
    const parsedDuration = Number(req.query.duration || 0);
    const streamOpts = {
      title: typeof req.query.title === 'string' ? req.query.title.trim() || undefined : undefined,
      artist: typeof req.query.artist === 'string' ? req.query.artist.trim() || undefined : undefined,
      durationSec: Number.isFinite(parsedDuration) && parsedDuration > 0 ? parsedDuration : undefined,
    };

    const rawReqRange = typeof req.headers.range === 'string' ? req.headers.range : undefined;
    const performUpstreamFetch = async (target: ExtractedStreamEntry) => {
      const forwardRangeHeader = buildBoundedForwardRangeHeader(rawReqRange, target.contentLength);
      const headers: Record<string, string> = {
        'User-Agent': target.userAgent,
      };
      if (forwardRangeHeader) {
        headers.Range = forwardRangeHeader;
      }
      return fetch(target.url, { headers, signal: AbortSignal.timeout(10000) });
    };

    let lastStatus = 502;
    for (let attempt = 0; attempt < 5; attempt++) {
      const entry = await extractBestAudioStream(cleanId, attempt > 0 || excludeSources.length > 0, {
        ...streamOpts,
        excludeSources,
      });
      if (!entry) {
        if (attempt === 0) {
          return res.status(404).json({ error: 'Stream unavailable' });
        }
        break;
      }

      try {
        const upstream = await performUpstreamFetch(entry);
        if (upstream.ok || upstream.status === 206) {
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
        }
        lastStatus = upstream.status;
        try {
          await upstream.body?.cancel();
        } catch {
          // ignore
        }
      } catch {
        lastStatus = 502;
      }

      if (entry.source && !excludeSources.includes(entry.source)) {
        excludeSources.push(entry.source);
      } else {
        break;
      }
    }

    if (!res.headersSent) {
      return res.status(lastStatus).end();
    }
    return;
  });

  // 4. Lyrics Provider Endpoint (LRCLIB synced + plain, Lyrics.ovh fallback, optional Genius)
  app.get('/api/lyrics', async (req, res) => {
    const title = String(req.query.title || '').trim();
    if (!title) {
      return res.status(400).json({ found: false, error: 'title is required', syncedLines: [], plainLines: [] });
    }
    const payload = await fetchLyricsBundle({
      title,
      artist: String(req.query.artist || ''),
      duration: Number(req.query.duration || 0),
      videoId: String(req.query.videoId || ''),
      provider: String(req.query.provider || 'auto'),
      lang: String(req.query.lang || 'original'),
    });
    return res.json(payload);
  });

  // 5. Same-origin Artwork Image Proxy for CORS-safe Canvas Dynamic Color Extraction
  app.get('/api/artwork-proxy', async (req, res) => {
    const rawUrl = String(req.query.url || '').trim();
    if (!rawUrl) {
      return res.status(400).json({ error: 'url is required' });
    }
    const allowed = isAllowedArtworkUrl(rawUrl);
    if (!allowed.ok) {
      return res.status(allowed.status).json({ error: allowed.error });
    }

    try {
      const upstream = await fetch(allowed.url.toString(), {
        headers: { 'User-Agent': USER_AGENT },
        signal: AbortSignal.timeout(4500),
      });
      if (!upstream.ok) {
        try {
          await upstream.body?.cancel();
        } catch {
          // ignore
        }
        return res.status(upstream.status).end();
      }
      const contentType = upstream.headers.get('content-type') || 'image/jpeg';
      if (!contentType.startsWith('image/')) {
        try {
          await upstream.body?.cancel();
        } catch {
          // ignore
        }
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

  const resolvedDefaultAppVersion =
    String(options.appVersion || process.env.FM_APP_VERSION || readPackageVersion()).trim() || '1.0.0';

  const apkRelativeCandidates = [
    path.join('app', 'build', 'outputs', 'apk', 'release', 'app-release.apk'),
    path.join('dist-apk', 'FM-Music-latest.apk'),
    path.join('.build-outputs', 'app-debug.apk'),
    path.join('app', 'build', 'outputs', 'apk', 'debug', 'app-debug.apk'),
  ];
  const manifestRelativeCandidates = [
    path.join('dist-apk', 'update-manifest.json'),
    path.join('.build-outputs', 'update-manifest.json'),
  ];

  let cachedApkHash: { path: string; mtimeMs: number; size: number; sha256: string } | null = null;
  const getFileSha256Hex = (filePath: string, stat: fs.Stats): string => {
    if (
      cachedApkHash &&
      cachedApkHash.path === filePath &&
      cachedApkHash.mtimeMs === stat.mtimeMs &&
      cachedApkHash.size === stat.size
    ) {
      return cachedApkHash.sha256;
    }
    const hash = crypto.createHash('sha256');
    const fd = fs.openSync(filePath, 'r');
    try {
      const buf = Buffer.allocUnsafe(64 * 1024);
      let bytesRead = 0;
      while ((bytesRead = fs.readSync(fd, buf, 0, buf.length, null)) > 0) {
        hash.update(buf.subarray(0, bytesRead));
      }
    } finally {
      fs.closeSync(fd);
    }
    const digest = hash.digest('hex').toLowerCase();
    cachedApkHash = { path: filePath, mtimeMs: stat.mtimeMs, size: stat.size, sha256: digest };
    return digest;
  };

  const parseFallbackVersionCode = (ver: string): number => {
    const envCode = Number(process.env.FM_VERSION_CODE || 0);
    if (Number.isInteger(envCode) && envCode > 0) return envCode;
    const parts = ver.replace(/^v/i, '').split('.').map((n) => parseInt(n, 10));
    if (parts.length >= 3 && Number.isFinite(parts[2]) && parts[2] > 0) {
      return parts[2];
    }
    return 1;
  };

  // 6. Serve local Android APK directly for testing & sideloading
  app.get('/api/download-apk', (_req, res) => {
    const apkPath = findRepoFile(apkRelativeCandidates);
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
    const existingManifest = findRepoFile(manifestRelativeCandidates);
    if (existingManifest) {
      try {
        const parsed = JSON.parse(fs.readFileSync(existingManifest, 'utf8'));
        const versionName =
          String(parsed?.versionName || resolvedDefaultAppVersion)
            .replace(/^v/i, '')
            .trim() || resolvedDefaultAppVersion;
        const versionCode =
          typeof parsed?.versionCode === 'number' && parsed.versionCode > 0
            ? parsed.versionCode
            : parseFallbackVersionCode(versionName);
        let sha256 = typeof parsed?.sha256 === 'string' ? parsed.sha256.trim().toLowerCase() : '';
        let sizeBytes = Number(parsed?.sizeBytes || 0);
        if (!/^[a-f0-9]{64}$/.test(sha256)) {
          const fallbackApk = findRepoFile(apkRelativeCandidates);
          if (fallbackApk) {
            const stat = fs.statSync(fallbackApk);
            sha256 = getFileSha256Hex(fallbackApk, stat);
            if (!sizeBytes) sizeBytes = stat.size;
          }
        }
        res.setHeader('Cache-Control', 'no-cache');
        return res.json({
          ...parsed,
          versionName,
          versionCode,
          tagName: String(parsed?.tagName || `v${versionName}`),
          ...(sha256 ? { sha256 } : {}),
          ...(sizeBytes ? { sizeBytes } : {}),
        });
      } catch {
        // fallback below
      }
    }

    const apkPath = findRepoFile(apkRelativeCandidates);
    if (!apkPath) {
      return res.status(404).json({
        error: 'No local APK or update-manifest.json found.',
      });
    }
    const stat = fs.statSync(apkPath);
    const sha256 = getFileSha256Hex(apkPath, stat);
    const proto = String(req.headers['x-forwarded-proto'] || req.protocol || 'https').split(',')[0].trim();
    const host = req.get('host') || 'localhost:3000';
    const versionName = resolvedDefaultAppVersion;
    const versionCode = parseFallbackVersionCode(versionName);

    res.setHeader('Cache-Control', 'no-cache');
    return res.json({
      appName: 'FM Music',
      packageId: 'com.fmmusic.client',
      versionCode,
      versionName,
      tagName: `v${versionName}`,
      apkUrl: `${proto}://${host}/api/download-apk`,
      sha256,
      sizeBytes: stat.size,
      publishedAt: stat.mtime.toISOString(),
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
      currentVersion: resolvedDefaultAppVersion,
    });
  });

  // 7. Direct Latest-Release Update Check Endpoint (Rate-limit-free manifest primary, API fallback)
  app.get('/api/app-update', async (req, res) => {
    const defaultRepo = String(
      options.githubRepo || process.env.GITHUB_REPO || process.env.VITE_GITHUB_REPO || 'AmRohanOnly/FM-Music-'
    ).trim();
    const out = await checkGitHubAppUpdate({
      rawRepo: String(req.query.repo || defaultRepo),
      defaultRepo,
      currentVersion: String(req.query.currentVersion || resolvedDefaultAppVersion),
      targetPlatform: String(req.query.target || ''),
    });
    return res.status(out.status).json(out.body);
  });

  app.get('/api/releases/catalog', async (_req, res) => {
    const defaultRepo = String(
      options.githubRepo || process.env.GITHUB_REPO || process.env.VITE_GITHUB_REPO || 'AmRohanOnly/FM-Music-'
    ).trim();
    const catalog = await fetchReleaseCatalog(defaultRepo, resolvedDefaultAppVersion);
    return res.json(catalog);
  });

  // 7. Playlist Importer (Spotify URL, YouTube Music URL, Apple Music URL, CSV/M3U/Text)
  app.post('/api/playlists/import', async (req, res) => {
    const out = await importExternalPlaylist({
      url: typeof req.body?.url === 'string' ? req.body.url : '',
      rawText: typeof req.body?.rawText === 'string' ? req.body.rawText : '',
      name: typeof req.body?.name === 'string' ? req.body.name : '',
      safeFetchWebUrl: async (targetUrl: string) => {
        await validatePublicHttpUrl(targetUrl);
        return safeExternalFetch(targetUrl, {
          headers: { 'User-Agent': USER_AGENT },
          signal: AbortSignal.timeout(7000),
        });
      },
    });
    return res.status(out.status).json(out.body);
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
        /^\/amrohanonly\/(fm-music-|fmmusic)\/releases\/(download|latest\/download)\//i.test(u.pathname) &&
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
        }
      }

      const allowUnverified = process.env.FM_ALLOW_UNVERIFIED_WINDOWS_UPDATE === 'true';
      if (!expectedSha256 && !allowUnverified) {
        throw new Error('Release SHA-256 checksum (.sha256) is missing or unavailable; aborting update for safety.');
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
