import {
  buildBoundedForwardRangeHeader,
  checkGitHubAppUpdate,
  extractBestAudioStream,
  fetchLyricsBundle,
  fetchRegionalCharts,
  fetchReleaseCatalog,
  fetchUpNextSuggestions,
  fetchYouTubeMusicAlbumPage,
  fetchYouTubeMusicArtistPage,
  fetchYouTubeMusicSearchSuggestions,
  importExternalPlaylist,
  isAllowedArtworkUrl,
  OFFICIAL_GITHUB_REPO,
  searchYouTubeMusic,
  USER_AGENT,
} from '../src/services/musicBackendCore';

const FALLBACK_APP_VERSION = '1.0.74';

interface AssetsBinding {
  fetch(request: Request | string, init?: RequestInit): Promise<Response>;
}

interface WorkerEnv {
  ASSETS?: AssetsBinding;
  GITHUB_REPO?: string;
  FM_APP_VERSION?: string;
  PAGES_ORIGIN?: string;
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
    if (!query) {
      return jsonResponse({ error: 'Search query is required' }, 400);
    }
    try {
      const items = await searchYouTubeMusic(query, 20);
      return jsonResponse({ query, totalResults: items.length, items });
    } catch (err: unknown) {
      const message = err instanceof Error ? err.message : 'Search failed';
      return jsonResponse({ error: message, items: [] }, 500);
    }
  }

  if (path === '/api/resolve-track') {
    const query = getParam(url, 'q');
    const exclude = getParam(url, 'exclude');
    if (!query) {
      return jsonResponse({ error: 'Query is required' }, 400);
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
            return jsonResponse({ found: true, track: item });
          }
        } catch {
          // try next
        }
      }
      return jsonResponse({ found: false, track: items[0] || null });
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

  if (path.startsWith('/api/suggestions/')) {
    const cleanId = decodeURIComponent(path.slice('/api/suggestions/'.length)).trim();
    if (!cleanId) {
      return jsonResponse({ tracks: [] });
    }
    const mode = getParam(url, 'mode');
    try {
      const tracks = await fetchUpNextSuggestions(cleanId, getParam(url, 'q'), {
        targetCount: mode === 'radio' ? 24 : 20,
        artist: getParam(url, 'artist'),
        title: getParam(url, 'title'),
        vibe: getParam(url, 'vibe'),
        tuner: getParam(url, 'tuner', 'all'),
      });
      return jsonResponse({ videoId: cleanId, tracks });
    } catch {
      return jsonResponse({ videoId: cleanId, tracks: [] });
    }
  }

  if (path === '/api/radio') {
    const videoId = getParam(url, 'videoId');
    const title = getParam(url, 'title');
    const artist = getParam(url, 'artist');
    const vibe = getParam(url, 'vibe');
    const tuner = getParam(url, 'tuner', 'all');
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
    const cleanId = decodeURIComponent(path.slice('/api/stream/'.length)).trim();
    if (!cleanId) {
      return jsonResponse({ error: 'videoId is required' }, 400);
    }
    const forceRefresh = getParam(url, 'refresh') === '1';
    const entry = await extractBestAudioStream(cleanId, forceRefresh);
    if (entry) {
      return jsonResponse({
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
    const cleanId = decodeURIComponent(path.slice('/api/audio-proxy/'.length)).trim();
    if (!cleanId) {
      return new Response(null, { status: 400, headers: CORS_HEADERS });
    }

    let entry = await extractBestAudioStream(cleanId, false);
    if (!entry) {
      return jsonResponse({ error: 'Stream unavailable' }, 404);
    }

    const forwardRangeHeader = buildBoundedForwardRangeHeader(
      request.headers.get('range') || undefined,
      entry.contentLength
    );

    const performUpstreamFetch = (target: typeof entry) => {
      const headers: Record<string, string> = {
        'User-Agent': target!.userAgent,
      };
      if (forwardRangeHeader) {
        headers.Range = forwardRangeHeader;
      }
      return fetch(target!.url, { headers, signal: AbortSignal.timeout(12000) });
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
        return new Response(null, { status: upstream.status, headers: CORS_HEADERS });
      }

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
    } catch {
      return new Response(null, { status: 502, headers: CORS_HEADERS });
    }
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
        return new Response(null, { status: upstream.status, headers: CORS_HEADERS });
      }
      const contentType = upstream.headers.get('content-type') || 'image/jpeg';
      if (!contentType.startsWith('image/')) {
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

export default {
  async fetch(request: Request, env: WorkerEnv): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname.startsWith('/api/')) {
      return handleApiRequest(request, env);
    }

    if (!env.ASSETS) {
      const pagesBase = (env.PAGES_ORIGIN || 'https://amrohanonly.github.io/FM-Music-').replace(/\/+$/, '');
      const cleanPath = url.pathname.replace(/\/+$/, '').toLowerCase();
      if (cleanPath === '/welcome' || cleanPath === '/download' || cleanPath === '/downloads' || cleanPath === '/site') {
        return Response.redirect(`${pagesBase}/welcome`, 302);
      }
      return Response.redirect(`${pagesBase}/`, 302);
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
