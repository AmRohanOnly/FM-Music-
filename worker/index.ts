import {
  buildBoundedForwardRangeHeader,
  checkGitHubAppUpdate,
  extractBestAudioStream,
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
  isSpotifyApiConfigured,
  normalizeSearchMode,
  OFFICIAL_GITHUB_REPO,
  searchYouTubeMusic,
  USER_AGENT,
} from '../src/services/musicBackendCore';

const FALLBACK_APP_VERSION = '1.0.0';

interface AssetsBinding {
  fetch(request: Request | string, init?: RequestInit): Promise<Response>;
}

interface WorkerEnv {
  ASSETS?: AssetsBinding;
  GITHUB_REPO?: string;
  FM_APP_VERSION?: string;
  PAGES_ORIGIN?: string;
  SPOTIFY_CLIENT_ID?: string;
  SPOTIFY_CLIENT_SECRET?: string;
  SPONSOR_BANNER_JSON?: string;
}

type SponsorBannerResponse =
  | { enabled: false }
  | {
      enabled: true;
      title: string;
      subtitle?: string;
      imageUrl?: string;
      ctaLabel?: string;
      targetUrl: string;
    };

function isValidHttpsUrl(value: unknown): value is string {
  if (typeof value !== 'string') return false;
  const trimmed = value.trim();
  if (!trimmed.startsWith('https://')) return false;
  try {
    return new URL(trimmed).protocol === 'https:';
  } catch {
    return false;
  }
}

function parseSponsorBannerConfig(raw?: string): SponsorBannerResponse {
  if (typeof raw !== 'string') return { enabled: false };
  const trimmed = raw.trim();
  if (!trimmed) return { enabled: false };
  try {
    const parsed = JSON.parse(trimmed) as Record<string, unknown> | null;
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { enabled: false };
    }
    if (parsed.enabled !== true) {
      return { enabled: false };
    }
    const title = typeof parsed.title === 'string' ? parsed.title.trim() : '';
    const targetUrl = typeof parsed.targetUrl === 'string' ? parsed.targetUrl.trim() : '';
    if (!title || !isValidHttpsUrl(targetUrl)) {
      return { enabled: false };
    }
    const subtitle =
      typeof parsed.subtitle === 'string' && parsed.subtitle.trim()
        ? parsed.subtitle.trim()
        : undefined;
    const imageUrl = isValidHttpsUrl(parsed.imageUrl) ? parsed.imageUrl.trim() : undefined;
    const ctaLabel =
      typeof parsed.ctaLabel === 'string' && parsed.ctaLabel.trim()
        ? parsed.ctaLabel.trim()
        : undefined;
    return {
      enabled: true,
      title,
      subtitle,
      imageUrl,
      ctaLabel,
      targetUrl,
    };
  } catch {
    return { enabled: false };
  }
}

const CORS_HEADERS: Record<string, string> = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type, Range, Authorization',
  'Access-Control-Expose-Headers': 'Content-Range, Content-Length, Accept-Ranges',
};

function jsonResponse(
  data: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {}
): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

function getParam(url: URL, key: string, fallback = ''): string {
  return (url.searchParams.get(key) ?? fallback).trim();
}

function safeDecodePathSegment(raw: string): string | null {
  try {
    return decodeURIComponent(raw).trim();
  } catch {
    return null;
  }
}

async function handleApiRequest(request: Request, env: WorkerEnv): Promise<Response> {
  if (request.method === 'OPTIONS') {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }

  const url = new URL(request.url);
  const path = url.pathname;
  const defaultRepo = (env.GITHUB_REPO || OFFICIAL_GITHUB_REPO).trim();
  const appVersion = (env.FM_APP_VERSION || FALLBACK_APP_VERSION).trim();

  if (path === '/api/health') {
    return jsonResponse({
      ok: true,
      service: 'fm-music-cloudflare-worker',
      timestamp: new Date().toISOString(),
    });
  }

  if (path === '/api/search') {
    const query = getParam(url, 'q');
    const mode = normalizeSearchMode(getParam(url, 'mode', 'songs'));
    if (!query) {
      return jsonResponse({ error: 'Search query is required' }, 400);
    }
    try {
      const items = await searchYouTubeMusic(query, 20, mode);
      return jsonResponse({ query, mode, totalResults: items.length, items });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Search failed';
      return jsonResponse({ error: message, mode, items: [] }, 500);
    }
  }

  if (path === '/api/resolve-track') {
    const query = getParam(url, 'q');
    const excludeRaw = getParam(url, 'exclude');
    const excludeSet = new Set(
      excludeRaw
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean)
    );
    if (!query) {
      return jsonResponse({ error: 'Query is required' }, 400);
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
          // try next
        }
      }
      if (candidates.length > 0) {
        return jsonResponse({ found: true, track: candidates[0], candidates });
      }
      const fallback = items.filter((it) => it.youtubeId && !excludeSet.has(it.youtubeId));
      return jsonResponse({ found: false, track: fallback[0] || items[0] || null, candidates: fallback.slice(0, 4) });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Resolve failed';
      return jsonResponse({ found: false, error: message }, 500);
    }
  }

  if (path === '/api/search-suggestions') {
    const query = getParam(url, 'q');
    if (!query) {
      return jsonResponse({ query: '', suggestions: [] });
    }
    try {
      const suggestions = await fetchYouTubeMusicSearchSuggestions(query);
      return jsonResponse({ query, suggestions });
    } catch {
      return jsonResponse({ query, suggestions: [] });
    }
  }

  if (path === '/api/browse/artist') {
    const name = getParam(url, 'name');
    const browseId = getParam(url, 'id');
    if (!name && !browseId) {
      return jsonResponse({ error: 'Artist name or browseId required' }, 400);
    }
    try {
      const result = await fetchYouTubeMusicArtistPage(name, browseId || undefined);
      return jsonResponse(result);
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Unable to load artist';
      return jsonResponse({ error: message }, 500);
    }
  }

  if (path === '/api/browse/album') {
    const title = getParam(url, 'title');
    const artist = getParam(url, 'artist');
    const browseId = getParam(url, 'id');
    if (!title && !browseId) {
      return jsonResponse({ error: 'Album title or browseId required' }, 400);
    }
    try {
      const result = await fetchYouTubeMusicAlbumPage(title, artist, browseId || undefined);
      return jsonResponse(result);
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Unable to load album';
      return jsonResponse({ error: message }, 500);
    }
  }

  const parseExcludeIds = (raw: string): string[] =>
    raw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);

  const spotifyEnv = {
    clientId: env.SPOTIFY_CLIENT_ID,
    clientSecret: env.SPOTIFY_CLIENT_SECRET,
  };

  if (path === '/api/suggestions') {
    const source = getParam(url, 'source', 'auto');
    const limit = Number(getParam(url, 'limit', '0')) || undefined;
    try {
      const bundle = await fetchSuggestionsBundle({
        videoId: getParam(url, 'videoId'),
        q: getParam(url, 'q'),
        artist: getParam(url, 'artist'),
        title: getParam(url, 'title'),
        vibe: getParam(url, 'vibe'),
        mode: getParam(url, 'mode'),
        tuner: getParam(url, 'tuner', 'all'),
        source,
        excludeIds: parseExcludeIds(getParam(url, 'exclude')),
        limit,
        spotifyEnv,
      });
      return jsonResponse(bundle);
    } catch {
      return jsonResponse({
        source: source === 'spotify' ? 'spotify' : source === 'ytm' ? 'ytm' : 'auto',
        resolvedSource: 'youtube_music',
        spotifyConfigured: isSpotifyApiConfigured(spotifyEnv),
        spotifyMode: 'none',
        tracks: [],
        spotifyTracks: [],
      });
    }
  }

  if (path.startsWith('/api/suggestions/')) {
    const cleanId = safeDecodePathSegment(path.slice('/api/suggestions/'.length));
    const source = getParam(url, 'source', 'auto');
    const limit = Number(getParam(url, 'limit', '0')) || undefined;
    if (!cleanId) {
      return jsonResponse({
        source: 'auto',
        resolvedSource: 'youtube_music',
        spotifyConfigured: isSpotifyApiConfigured(spotifyEnv),
        spotifyMode: 'none',
        tracks: [],
        spotifyTracks: [],
      });
    }
    const mode = getParam(url, 'mode');
    try {
      const bundle = await fetchSuggestionsBundle({
        videoId: cleanId,
        q: getParam(url, 'q'),
        artist: getParam(url, 'artist'),
        title: getParam(url, 'title'),
        vibe: getParam(url, 'vibe'),
        mode,
        tuner: getParam(url, 'tuner', 'all'),
        source,
        excludeIds: parseExcludeIds(getParam(url, 'exclude')),
        limit,
        spotifyEnv,
      });
      return jsonResponse(bundle);
    } catch {
      return jsonResponse({
        videoId: cleanId,
        source: source === 'spotify' ? 'spotify' : source === 'ytm' ? 'ytm' : 'auto',
        resolvedSource: 'youtube_music',
        spotifyConfigured: isSpotifyApiConfigured(spotifyEnv),
        spotifyMode: 'none',
        tracks: [],
        spotifyTracks: [],
      });
    }
  }

  if (path === '/api/radio') {
    const videoId = getParam(url, 'videoId');
    const title = getParam(url, 'title');
    const artist = getParam(url, 'artist');
    const vibe = getParam(url, 'vibe');
    const tuner = getParam(url, 'tuner', 'all');
    const excludeIds = parseExcludeIds(getParam(url, 'exclude'));
    const q = getParam(url, 'q', `${artist} ${title}`.trim());
    if (!videoId && !q) {
      return jsonResponse({ tracks: [] });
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
      return jsonResponse({ tracks });
    } catch {
      return jsonResponse({ tracks: [] });
    }
  }

  if (path === '/api/charts' || path === '/api/browse/charts') {
    try {
      const chart = await fetchRegionalCharts(getParam(url, 'region', 'ZZ'));
      return jsonResponse(chart);
    } catch {
      return jsonResponse({ region: 'ZZ', label: 'Global', tracks: [] });
    }
  }

  if (path.startsWith('/api/stream/')) {
    const cleanId = safeDecodePathSegment(path.slice('/api/stream/'.length));
    if (!cleanId) {
      return jsonResponse({ error: 'videoId is required' }, 400);
    }
    const forceRefresh = getParam(url, 'refresh') === '1';
    const rawExclude = getParam(url, 'exclude');
    const excludeSources = rawExclude
      ? rawExclude.split(',').map((s) => s.trim()).filter(Boolean)
      : [];
    const parsedDuration = Number(getParam(url, 'duration', '0'));
    const streamOpts = {
      title: getParam(url, 'title') || undefined,
      artist: getParam(url, 'artist') || undefined,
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
      return jsonResponse({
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

    return jsonResponse({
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
  }

  if (path.startsWith('/api/audio-proxy/')) {
    const cleanId = safeDecodePathSegment(path.slice('/api/audio-proxy/'.length));
    if (!cleanId) {
      return new Response(null, { status: 400, headers: CORS_HEADERS });
    }
    const rawExclude = getParam(url, 'exclude');
    const excludeSources = rawExclude
      ? rawExclude.split(',').map((s) => s.trim()).filter(Boolean)
      : [];
    const parsedDuration = Number(getParam(url, 'duration', '0'));
    const streamOpts = {
      title: getParam(url, 'title') || undefined,
      artist: getParam(url, 'artist') || undefined,
      durationSec: Number.isFinite(parsedDuration) && parsedDuration > 0 ? parsedDuration : undefined,
    };

    const rawReqRange = request.headers.get('range') || undefined;
    const performUpstreamFetch = (target: NonNullable<Awaited<ReturnType<typeof extractBestAudioStream>>>) => {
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
          return jsonResponse({ error: 'Stream unavailable' }, 404);
        }
        break;
      }

      try {
        const upstream = await performUpstreamFetch(entry);
        if (upstream.ok || upstream.status === 206) {
          const headers = new Headers(CORS_HEADERS);
          headers.set(
            'Content-Type',
            upstream.headers.get('content-type') || entry.mimeType.split(';')[0] || 'audio/mp4'
          );
          headers.set('Accept-Ranges', 'bytes');
          headers.set('Cache-Control', 'no-store');
          const contentRange = upstream.headers.get('content-range');
          if (contentRange) headers.set('Content-Range', contentRange);
          const contentLength = upstream.headers.get('content-length');
          if (contentLength) headers.set('Content-Length', contentLength);

          return new Response(upstream.body, {
            status: upstream.status,
            headers,
          });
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

    return new Response(null, { status: lastStatus, headers: CORS_HEADERS });
  }

  if (path === '/api/lyrics') {
    const title = getParam(url, 'title');
    if (!title) {
      return jsonResponse(
        { found: false, error: 'title is required', syncedLines: [], plainLines: [] },
        400
      );
    }
    const result = await fetchLyricsBundle({
      title,
      artist: getParam(url, 'artist'),
      duration: Number(getParam(url, 'duration', '0')),
      videoId: getParam(url, 'videoId'),
      provider: getParam(url, 'provider', 'auto'),
      lang: getParam(url, 'lang', 'original'),
    });
    return jsonResponse(result);
  }

  if (path === '/api/artwork-proxy') {
    const rawUrl = getParam(url, 'url');
    if (!rawUrl) {
      return jsonResponse({ error: 'url is required' }, 400);
    }
    const allowed = isAllowedArtworkUrl(rawUrl);
    if (!allowed.ok) {
      return jsonResponse({ error: allowed.error }, allowed.status);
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
        return new Response(null, { status: upstream.status, headers: CORS_HEADERS });
      }
      const contentType = upstream.headers.get('content-type') || 'image/jpeg';
      if (!contentType.startsWith('image/')) {
        try {
          await upstream.body?.cancel();
        } catch {
          // ignore
        }
        return jsonResponse({ error: 'Unsupported media type' }, 415);
      }
      const headers = new Headers(CORS_HEADERS);
      headers.set('Content-Type', contentType);
      headers.set('Cache-Control', 'public, max-age=3600');
      return new Response(upstream.body, { status: 200, headers });
    } catch {
      return new Response(null, { status: 502, headers: CORS_HEADERS });
    }
  }

  if (path === '/api/app-update/config') {
    return jsonResponse({
      defaultRepo,
      currentVersion: appVersion,
    });
  }

  if (path === '/api/app-update') {
    const res = await checkGitHubAppUpdate({
      rawRepo: getParam(url, 'repo', defaultRepo),
      defaultRepo,
      currentVersion: getParam(url, 'currentVersion', appVersion),
      targetPlatform: getParam(url, 'target'),
    });
    return jsonResponse(res.body, res.status);
  }

  if (path === '/api/releases/catalog') {
    const catalog = await fetchReleaseCatalog(defaultRepo, appVersion);
    return jsonResponse(catalog);
  }

  if (path === '/api/sponsor-banner' && request.method === 'GET') {
    const payload = parseSponsorBannerConfig(env.SPONSOR_BANNER_JSON);
    return jsonResponse(payload, 200, { 'Cache-Control': 'public, max-age=300' });
  }

  if (path === '/api/download-apk') {
    return Response.redirect(
      `https://github.com/${defaultRepo}/releases/latest/download/FM-Music-latest.apk`,
      302
    );
  }

  if (path === '/api/update-manifest.json') {
    return Response.redirect(
      `https://github.com/${defaultRepo}/releases/latest/download/update-manifest.json`,
      302
    );
  }

  if (path === '/api/playlists/import' && request.method === 'POST') {
    try {
      const body = (await request.json().catch(() => ({}))) as {
        url?: string;
        rawText?: string;
        name?: string;
      };
      const result = await importExternalPlaylist({
        url: body?.url,
        rawText: body?.rawText,
        name: body?.name,
      });
      return jsonResponse(result.body, result.status);
    } catch {
      return jsonResponse({ error: 'Invalid JSON request body.' }, 400);
    }
  }

  return jsonResponse({ error: 'Not found' }, 404);
}

function renderPortalFallbackHtml(pagesBase: string, origin: string): string {
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>FM Music — Multi-Platform Music Player &amp; Downloads</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #070709; color: #f5f5f7; line-height: 1.5; }
    a { color: inherit; text-decoration: none; }
    .wrap { max-width: 1080px; margin: 0 auto; padding: 0 20px; }
    header { border-bottom: 1px solid rgba(255,255,255,.08); padding: 14px 0; position: sticky; top: 0; background: rgba(7,7,9,.9); backdrop-filter: blur(10px); }
    .nav { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
    .brand { font-weight: 600; font-size: 15px; display: flex; align-items: center; gap: 10px; }
    .tag { font-size: 12px; color: #8e8e98; font-variant-numeric: tabular-nums; }
    .btn { display: inline-flex; align-items: center; gap: 8px; padding: 10px 16px; border-radius: 10px; font-size: 13px; font-weight: 600; cursor: pointer; border: 1px solid transparent; }
    .btn-primary { background: #f5f5f7; color: #070709; }
    .btn-secondary { background: #111114; color: #f5f5f7; border-color: rgba(255,255,255,.12); }
    .hero { padding: 56px 0 40px; border-bottom: 1px solid rgba(255,255,255,.08); }
    .pill { display: inline-block; font-size: 12px; color: #a1a1aa; background: #111114; border: 1px solid rgba(255,255,255,.1); border-radius: 999px; padding: 4px 12px; margin-bottom: 18px; }
    h1 { font-size: clamp(28px, 4vw, 44px); line-height: 1.1; margin: 0 0 16px; letter-spacing: -0.02em; max-width: 720px; }
    .lead { color: #a1a1aa; max-width: 620px; font-size: 15px; margin: 0 0 26px; }
    .actions { display: flex; flex-wrap: wrap; gap: 12px; }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); gap: 18px; padding: 40px 0; }
    .card { background: #111114; border: 1px solid rgba(255,255,255,.09); border-radius: 16px; padding: 22px; display: flex; flex-direction: column; justify-content: space-between; gap: 16px; }
    .card h2 { margin: 0 0 4px; font-size: 17px; }
    .sub { color: #8e8e98; font-size: 12px; margin: 0 0 14px; }
    .steps { margin: 0; padding-left: 18px; color: #a1a1aa; font-size: 13px; }
    .steps li { margin-bottom: 8px; }
    code { background: #070709; border: 1px solid rgba(255,255,255,.1); padding: 2px 6px; border-radius: 6px; font-size: 12px; color: #e4e4e7; }
    .note { background: #0b0b0e; border: 1px solid rgba(255,255,255,.08); border-radius: 10px; padding: 10px 12px; font-size: 12px; color: #a1a1aa; margin-bottom: 12px; }
    footer { border-top: 1px solid rgba(255,255,255,.08); padding: 24px 0; font-size: 12px; color: #8e8e98; display: flex; justify-content: space-between; flex-wrap: wrap; gap: 12px; }
  </style>
</head>
<body>
  <header>
    <div class="wrap nav">
      <div class="brand">
        <span>FM Music</span>
        <span class="tag" id="verTag">Latest Release</span>
      </div>
      <div class="actions">
        <a class="btn btn-secondary" href="https://github.com/AmRohanOnly/FM-Music-/releases/latest" target="_blank" rel="noopener noreferrer">GitHub Releases</a>
        <a class="btn btn-primary apple-only-player" href="${pagesBase}/player">Open Web Player</a>
      </div>
    </div>
  </header>
  <main class="wrap">
    <section class="hero">
      <div class="pill" id="heroPill">Android APK · Windows EXE · Mac &amp; iPhone Web App</div>
      <h1>A high-craft music player built for every screen you listen on.</h1>
      <p class="lead">Download the native app on Android or Windows PC, or stream on Mac &amp; iPhone via Safari with one-tap Dock and Home Screen shortcuts—ad-free audio, 10-band EQ, synced lyrics, and local backups.</p>
      <div class="actions">
        <a id="heroPrimaryBtn" class="btn btn-primary" href="${pagesBase}/player">Open Web Player</a>
        <a class="btn btn-secondary" href="#downloads">Download Apps &amp; Shortcuts</a>
      </div>
    </section>
    <section id="downloads" class="grid">
      <article class="card">
        <div>
          <h2>Android</h2>
          <p class="sub" id="androidMeta">Signed APK · Android 8.0+</p>
          <ol class="steps">
            <li>Download the signed APK package directly to your Android phone.</li>
            <li>Open the downloaded file and permit installation when prompted.</li>
            <li>Includes native background audio, swipe lyrics, EQ, crossfade, and offline cache.</li>
          </ol>
        </div>
        <div class="actions">
          <a id="androidBtn" class="btn btn-primary" href="https://github.com/AmRohanOnly/FM-Music-/releases/latest/download/FM-Music-latest.apk" target="_blank" rel="noopener noreferrer">Download Android APK</a>
        </div>
      </article>
      <article class="card">
        <div>
          <h2>Windows PC</h2>
          <p class="sub" id="winMeta">Lightweight Setup EXE · Windows 10 &amp; 11</p>
          <ol class="steps">
            <li>Download and run the lightweight NSIS installer.</li>
            <li>If Windows SmartScreen warns on first run, click <strong>More info</strong> &rarr; <strong>Run anyway</strong>.</li>
            <li>Or open the Web Player in Edge/Chrome and click Install App Shortcut.</li>
          </ol>
        </div>
        <div class="actions">
          <a id="winBtn" class="btn btn-primary" href="https://github.com/AmRohanOnly/FM-Music-/releases/latest/download/FM-Music-Setup-latest.exe" target="_blank" rel="noopener noreferrer">Download Windows Setup</a>
        </div>
      </article>
      <article class="card">
        <div>
          <h2>macOS</h2>
          <p class="sub" id="macMeta">Dock Shortcut (Recommended) or Unsigned DMG</p>
          <div class="note"><strong>Fastest:</strong> Open the Web Player in Safari (Sonoma 14+) and choose <strong>File &rarr; Add to Dock&hellip;</strong></div>
          <ol class="steps">
            <li>Or download the Apple Silicon (arm64) or Intel (x64) DMG below and drag <strong>FM Music.app</strong> to Applications.</li>
            <li>For unsigned Gatekeeper prompt: Control-click &rarr; Open, or run <code>xattr -cr "/Applications/FM Music.app"</code>.</li>
          </ol>
        </div>
        <div class="actions">
          <a id="macArmBtn" class="btn btn-primary" href="https://github.com/AmRohanOnly/FM-Music-/releases/latest" target="_blank" rel="noopener noreferrer">Silicon DMG</a>
          <a id="macX64Btn" class="btn btn-secondary" href="https://github.com/AmRohanOnly/FM-Music-/releases/latest" target="_blank" rel="noopener noreferrer">Intel DMG</a>
        </div>
      </article>
      <article class="card">
        <div>
          <h2>iPhone &amp; iPad</h2>
          <p class="sub" id="iosMeta">Safari Home Screen App (Recommended) or Unsigned IPA</p>
          <div class="note"><strong>No PC / No 7-day expiry:</strong> Open the Web Player in <strong>Safari</strong>, tap <strong>Share</strong> &rarr; <strong>Add to Home Screen</strong> for full-screen Lock Screen controls.</div>
          <ol class="steps">
            <li>Or download the unsigned IPA package and sign it via <strong>SideStore</strong>, <strong>AltStore</strong>, or <strong>Sideloadly</strong>.</li>
            <li>Trust your developer profile under <strong>Settings &rarr; General &rarr; VPN &amp; Device Management</strong>.</li>
          </ol>
        </div>
        <div class="actions">
          <a class="btn btn-primary" href="${pagesBase}/player">Open Safari Web Player</a>
          <a id="iosBtn" class="btn btn-secondary" href="https://github.com/AmRohanOnly/FM-Music-/releases/latest/download/FM-Music-iOS-latest.ipa" target="_blank" rel="noopener noreferrer">Download Unsigned IPA</a>
        </div>
      </article>
    </section>
    <footer>
      <span>FM Music Edge Portal · API powered by ${origin}</span>
      <a href="https://github.com/AmRohanOnly/FM-Music-" target="_blank" rel="noopener noreferrer">github.com/AmRohanOnly/FM-Music-</a>
    </footer>
  </main>
  <script>
    (function(){
      var ua = navigator.userAgent || '';
      var isAndroid = /android/i.test(ua);
      var isWin = /win/i.test(ua);
      var isApple = /iphone|ipad|ipod|macintosh|mac os/i.test(ua) && !isAndroid;
      if (!isApple) {
        var hdrBtn = document.querySelector('.apple-only-player');
        if (hdrBtn) {
          hdrBtn.textContent = isAndroid ? 'Download APK' : isWin ? 'Download Windows App' : 'Get Apps';
          hdrBtn.href = '#downloads';
        }
        var heroBtn = document.getElementById('heroPrimaryBtn');
        if (heroBtn) {
          heroBtn.textContent = isAndroid ? 'Download Android APK' : isWin ? 'Download Windows Setup' : 'Download Native Apps';
          heroBtn.href = '#downloads';
        }
      }
    })();
    fetch('${origin}/api/releases/catalog').then(r => r.ok ? r.json() : null).then(d => {
      if (!d || !d.platforms) return;
      document.getElementById('verTag').textContent = d.tagName || ('v' + d.version);
      document.getElementById('heroPill').textContent = 'Release ' + (d.tagName || d.version) + ' · Android, Windows, macOS & iPhone';
      const fmt = b => !b ? 'Latest build' : (b > 1048576 ? (b / 1048576).toFixed(1) + ' MB' : Math.round(b / 1024) + ' KB');
      if (d.platforms.android) { document.getElementById('androidBtn').href = d.platforms.android.url; document.getElementById('androidMeta').textContent = d.platforms.android.fileName + ' · ' + fmt(d.platforms.android.sizeBytes); }
      if (d.platforms.windows) { document.getElementById('winBtn').href = d.platforms.windows.url; document.getElementById('winMeta').textContent = d.platforms.windows.fileName + ' · ' + fmt(d.platforms.windows.sizeBytes); }
      if (d.platforms.macArm64) { document.getElementById('macArmBtn').href = d.platforms.macArm64.dmgUrl; document.getElementById('macMeta').textContent = 'Dock Shortcut or DMG (' + fmt(d.platforms.macArm64.sizeBytes) + ')'; }
      if (d.platforms.macX64) { document.getElementById('macX64Btn').href = d.platforms.macX64.dmgUrl; }
      if (d.platforms.ios) { document.getElementById('iosBtn').href = d.platforms.ios.url; document.getElementById('iosMeta').textContent = 'Safari Shortcut or ' + d.platforms.ios.fileName + ' (' + fmt(d.platforms.ios.sizeBytes) + ')'; }
      var ua = navigator.userAgent || '';
      if (/android/i.test(ua) && d.platforms.android) { var h = document.getElementById('heroPrimaryBtn'); if (h) h.href = d.platforms.android.url; }
      else if (/win/i.test(ua) && d.platforms.windows) { var h2 = document.getElementById('heroPrimaryBtn'); if (h2) h2.href = d.platforms.windows.url; }
    }).catch(() => {});
  </script>
</body>
</html>`;
}

export default {
  async fetch(request: Request, env: WorkerEnv): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname.startsWith('/api/')) {
      return handleApiRequest(request, env);
    }

    if (!env.ASSETS) {
      const pagesBase = (env.PAGES_ORIGIN || 'https://fmmusic.pages.dev').replace(/\/+$/, '');
      const cleanPath = url.pathname.replace(/\/+$/, '').toLowerCase();
      const ua = request.headers.get('user-agent') || '';
      const isAppleClient = /iphone|ipad|ipod|macintosh|mac os/i.test(ua) && !/android/i.test(ua);
      const isPlayerPath =
        isAppleClient && (cleanPath === '/player' || cleanPath === '/app' || cleanPath === '/listen');
      try {
        const probe = await fetch(`${pagesBase}/`, { method: 'HEAD', signal: AbortSignal.timeout(2500) });
        if (probe.ok) {
          return Response.redirect(isPlayerPath ? `${pagesBase}/player` : `${pagesBase}/`, 302);
        }
      } catch {
        // GitHub Pages not enabled yet; serve built-in portal page instead of 404
      }
      return new Response(renderPortalFallbackHtml(pagesBase, url.origin), {
        status: 200,
        headers: {
          'Content-Type': 'text/html; charset=utf-8',
          'Cache-Control': 'public, max-age=120',
        },
      });
    }

    const assetResponse = await env.ASSETS.fetch(request);
    if (url.pathname.endsWith('sw.js')) {
      const headers = new Headers(assetResponse.headers);
      headers.set('Cache-Control', 'no-cache, no-store, must-revalidate');
      return new Response(assetResponse.body, {
        status: assetResponse.status,
        headers,
      });
    }
    if (url.pathname.endsWith('.webmanifest')) {
      const headers = new Headers(assetResponse.headers);
      headers.set('Content-Type', 'application/manifest+json; charset=utf-8');
      return new Response(assetResponse.body, {
        status: assetResponse.status,
        headers,
      });
    }
    return assetResponse;
  },
};
