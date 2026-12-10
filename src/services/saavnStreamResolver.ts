/**
 * Ad-free 320kbps AAC/MP4 stream resolver using JioSaavn catalog lookup and
 * pure-TypeScript DES-ECB media URL decryption (compatible with Workers, Node, and Browsers).
 */

const SAAVN_DES_KEY = '38346591';
const SAAVN_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

// prettier-ignore
const IP = [
  58, 50, 42, 34, 26, 18, 10, 2, 60, 52, 44, 36, 28, 20, 12, 4,
  62, 54, 46, 38, 30, 22, 14, 6, 64, 56, 48, 40, 32, 24, 16, 8,
  57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
  61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7,
];
// prettier-ignore
const FP = [
  40, 8, 48, 16, 56, 24, 64, 32, 39, 7, 47, 15, 55, 23, 63, 31,
  38, 6, 46, 14, 54, 22, 62, 30, 37, 5, 45, 13, 53, 21, 61, 29,
  36, 4, 44, 12, 52, 20, 60, 28, 35, 3, 43, 11, 51, 19, 59, 27,
  34, 2, 42, 10, 50, 18, 58, 26, 33, 1, 41, 9, 49, 17, 57, 25,
];
// prettier-ignore
const EXP = [
  32, 1, 2, 3, 4, 5, 4, 5, 6, 7, 8, 9, 8, 9, 10, 11,
  12, 13, 12, 13, 14, 15, 16, 17, 16, 17, 18, 19, 20, 21, 20, 21,
  22, 23, 24, 25, 24, 25, 26, 27, 28, 29, 28, 29, 30, 31, 32, 1,
];
// prettier-ignore
const PERM_P = [
  16, 7, 20, 21, 29, 12, 28, 17, 1, 15, 23, 26, 5, 18, 31, 10,
  2, 8, 24, 14, 32, 27, 3, 9, 19, 13, 30, 6, 22, 11, 4, 25,
];
// prettier-ignore
const PC1 = [
  57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18,
  10, 2, 59, 51, 43, 35, 27, 19, 11, 3, 60, 52, 44, 36,
  63, 55, 47, 39, 31, 23, 15, 7, 62, 54, 46, 38, 30, 22,
  14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 28, 20, 12, 4,
];
// prettier-ignore
const PC2 = [
  14, 17, 11, 24, 1, 5, 3, 28, 15, 6, 21, 10, 23, 19, 12, 4,
  26, 8, 16, 7, 27, 20, 13, 2, 41, 52, 31, 37, 47, 55, 30, 40,
  51, 45, 33, 48, 44, 49, 39, 56, 34, 53, 46, 42, 50, 36, 29, 32,
];
const KEY_SHIFTS = [1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1];
// prettier-ignore
const SBOX = [
  [14,4,13,1,2,15,11,8,3,10,6,12,5,9,0,7,0,15,7,4,14,2,13,1,10,6,12,11,9,5,3,8,4,1,14,8,13,6,2,11,15,12,9,7,3,10,5,0,15,12,8,2,4,9,1,7,5,11,3,14,10,0,6,13],
  [15,1,8,14,6,11,3,4,9,7,2,13,12,0,5,10,3,13,4,7,15,2,8,14,12,0,1,10,6,9,11,5,0,14,7,11,10,4,13,1,5,8,12,6,9,3,2,15,13,8,10,1,3,15,4,2,11,6,7,12,0,5,14,9],
  [10,0,9,14,6,3,15,5,1,13,12,7,11,4,2,8,13,7,0,9,3,4,6,10,2,8,5,14,12,11,15,1,13,6,4,9,8,15,3,0,11,1,2,12,5,10,14,7,1,10,13,0,6,9,8,7,4,15,14,3,11,5,2,12],
  [7,13,14,3,0,6,9,10,1,2,8,5,11,12,4,15,13,8,11,5,6,15,0,3,4,7,2,12,1,10,14,9,10,6,9,0,12,11,7,13,15,1,3,14,5,2,8,4,3,15,0,6,10,1,13,8,9,4,5,11,12,7,2,14],
  [2,12,4,1,7,10,11,6,8,5,3,15,13,0,14,9,14,11,2,12,4,7,13,1,5,0,15,10,3,9,8,6,4,2,1,11,10,13,7,8,15,9,12,5,6,3,0,14,11,8,12,7,1,14,2,13,6,15,0,9,10,4,5,3],
  [12,1,10,15,9,2,6,8,0,13,3,4,14,7,5,11,10,15,4,2,7,12,9,5,6,1,13,14,0,11,3,8,9,14,15,5,2,8,12,3,7,0,4,10,1,13,11,6,4,3,2,12,9,5,15,10,11,14,1,7,6,0,8,13],
  [4,11,2,14,15,0,8,13,3,12,9,7,5,10,6,1,13,0,11,7,4,9,1,10,14,3,5,12,2,15,8,6,1,4,11,13,12,3,7,14,10,15,6,8,0,5,9,2,6,11,13,8,1,4,10,7,9,5,0,15,14,2,3,12],
  [13,2,8,4,6,15,11,1,10,9,3,14,5,0,12,7,1,15,13,8,10,3,7,4,12,5,6,11,0,14,9,2,7,11,4,1,9,12,14,2,0,6,10,13,15,3,5,8,2,1,14,7,4,10,8,13,15,12,9,0,3,5,6,11],
];

let cachedDecryptRoundKeys: number[][] | null = null;

function permuteBits(bits: number[], table: number[]): number[] {
  return table.map((idx) => bits[idx - 1]);
}

function bytesToBits(bytes: Uint8Array): number[] {
  const out: number[] = [];
  for (let i = 0; i < bytes.length; i++) {
    const x = bytes[i];
    for (let bit = 7; bit >= 0; bit--) {
      out.push((x >> bit) & 1);
    }
  }
  return out;
}

function bitsToBytes(bits: number[]): Uint8Array {
  const out = new Uint8Array(bits.length / 8);
  for (let i = 0; i < out.length; i++) {
    let v = 0;
    for (let j = 0; j < 8; j++) {
      v = (v << 1) | bits[i * 8 + j];
    }
    out[i] = v;
  }
  return out;
}

function getDecryptRoundKeys(): number[][] {
  if (cachedDecryptRoundKeys) return cachedDecryptRoundKeys;
  const keyBytes = new TextEncoder().encode(SAAVN_DES_KEY);
  const permuted = permuteBits(bytesToBits(keyBytes), PC1);
  let left = permuted.slice(0, 28);
  let right = permuted.slice(28);
  const subKeys: number[][] = [];
  for (const shift of KEY_SHIFTS) {
    left = [...left.slice(shift), ...left.slice(0, shift)];
    right = [...right.slice(shift), ...right.slice(0, shift)];
    subKeys.push(permuteBits([...left, ...right], PC2));
  }
  cachedDecryptRoundKeys = subKeys.reverse();
  return cachedDecryptRoundKeys;
}

/**
 * Decrypts JioSaavn's DES-ECB encoded `encrypted_media_url` string.
 */
export function decryptSaavnMediaUrl(encryptedBase64: string, prefer320kbps: boolean): string | null {
  try {
    const cleanB64 = String(encryptedBase64 || '').trim();
    if (!cleanB64) return null;
    const roundKeys = getDecryptRoundKeys();
    const binaryStr = atob(cleanB64);
    if (!binaryStr || binaryStr.length % 8 !== 0) return null;

    const raw = new Uint8Array(binaryStr.length);
    for (let i = 0; i < binaryStr.length; i++) {
      raw[i] = binaryStr.charCodeAt(i);
    }

    const out = new Uint8Array(raw.length);
    for (let off = 0; off < raw.length; off += 8) {
      const blk = permuteBits(bytesToBits(raw.slice(off, off + 8)), IP);
      let left = blk.slice(0, 32);
      let right = blk.slice(32);

      for (let r = 0; r < 16; r++) {
        const expanded = permuteBits(right, EXP).map((b, i) => b ^ roundKeys[r][i]);
        const sboxOut: number[] = [];
        for (let i = 0; i < 8; i++) {
          const base = i * 6;
          const row = (expanded[base] << 1) | expanded[base + 5];
          const col =
            (expanded[base + 1] << 3) |
            (expanded[base + 2] << 2) |
            (expanded[base + 3] << 1) |
            expanded[base + 4];
          const val = SBOX[i][row * 16 + col];
          sboxOut.push((val >> 3) & 1, (val >> 2) & 1, (val >> 1) & 1, val & 1);
        }
        const f = permuteBits(sboxOut, PERM_P);
        const nextRight = left.map((b, i) => b ^ f[i]);
        left = right;
        right = nextRight;
      }

      out.set(bitsToBytes(permuteBits([...right, ...left], FP)), off);
    }

    const pad = out[out.length - 1];
    const unpadded = pad >= 1 && pad <= 8 ? out.slice(0, out.length - pad) : out;
    let url = new TextDecoder().decode(unpadded).trim().replace(/^http:\/\//i, 'https://');
    if (!url.startsWith('https://') || url.includes('_preview')) {
      return null;
    }

    if (prefer320kbps) {
      url = url.replace(/_96\.mp4(\?|$)/i, '_320.mp4$1');
    } else {
      url = url.replace(/_96\.mp4(\?|$)/i, '_160.mp4$1');
    }
    return url;
  } catch {
    return null;
  }
}

export interface SaavnResolvedStream {
  videoId: string;
  url: string;
  mimeType: string;
  bitrate: number;
  audioQuality: string;
  contentLength?: string;
  approxDurationMs: number;
  source: string;
}

interface NormalizedCandidate {
  title: string;
  artists: string;
  durationSec: number;
  candidateUrls: Array<{ url: string; bitrate: number; quality: string }>;
}

function decodeHtmlEntities(raw: string): string {
  return String(raw || '')
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .replace(/&#0?39;/g, "'")
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>');
}

function createTimeoutSignal(ms: number): AbortSignal {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), ms);
  // Node timers expose unref; browsers ignore
  if (typeof (timer as any)?.unref === 'function') {
    (timer as any).unref();
  }
  return controller.signal;
}

function normalizeMatchText(raw: string): string {
  return decodeHtmlEntities(raw)
    .toLowerCase()
    .replace(/\((?:feat|ft)\.?[^)]*\)?/gi, ' ')
    .replace(/\((?:from|official|lyric|lyrics|audio|video|full song|slowed|reverb)[^)]*\)?/gi, ' ')
    .replace(/\[[^\]]*\]?/g, ' ')
    .replace(/\b-\s*topic\b/gi, ' ')
    .replace(/\b(?:official\s+(?:music\s+)?video|lyric\s+video|full\s+audio|audio\s+song)\b/gi, ' ')
    .replace(/[^\p{L}\p{N}\s]/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function tokenizeWords(normalized: string): Set<string> {
  const stop = new Set(['the', 'and', 'feat', 'ft', 'from', 'with', 'song', 'video', 'official', 'audio']);
  return new Set(
    normalized
      .split(' ')
      .map((w) => w.trim())
      .filter((w) => w.length >= 2 && !stop.has(w))
  );
}

function scoreCandidate(
  expectedTitle: string,
  expectedArtist: string,
  expectedDurationSec: number,
  cand: NormalizedCandidate,
  minScore = 42
): number {
  const candDur = cand.durationSec;
  if (candDur > 0 && candDur < 35) return -1;
  const maxDurationDelta = expectedDurationSec > 40 ? Math.max(95, Math.round(expectedDurationSec * 0.45)) : 0;
  if (expectedDurationSec > 40 && candDur > 0 && Math.abs(candDur - expectedDurationSec) > maxDurationDelta) {
    return -1;
  }

  const normExpectedTitle = normalizeMatchText(expectedTitle);
  const normCandTitle = normalizeMatchText(cand.title);
  if (!normExpectedTitle || !normCandTitle) return -1;

  let score = 0;
  if (normExpectedTitle === normCandTitle) {
    score += 60;
  } else if (
    normExpectedTitle.includes(normCandTitle) ||
    normCandTitle.includes(normExpectedTitle)
  ) {
    score += 42;
  } else {
    const aTokens = tokenizeWords(normExpectedTitle);
    const bTokens = tokenizeWords(normCandTitle);
    if (aTokens.size === 0 || bTokens.size === 0) return -1;
    let hits = 0;
    for (const tok of aTokens) {
      if (bTokens.has(tok)) hits += 1;
    }
    const overlap = hits / Math.max(aTokens.size, 1);
    if (overlap < 0.5) return -1;
    score += Math.round(overlap * 38);
  }

  const normExpectedArtist = normalizeMatchText(expectedArtist);
  const normCandArtists = normalizeMatchText(cand.artists);
  if (normExpectedArtist && normCandArtists) {
    const artistTokens = tokenizeWords(normExpectedArtist);
    const candTokens = tokenizeWords(normCandArtists);
    let artistHits = 0;
    for (const tok of artistTokens) {
      if (candTokens.has(tok) || normCandArtists.includes(tok)) {
        artistHits += 1;
      }
    }
    if (artistHits > 0) {
      score += 22;
    } else if (normExpectedArtist.includes(normCandArtists) || normCandArtists.includes(normExpectedArtist)) {
      score += 18;
    }
  }

  if (expectedDurationSec > 30 && candDur > 0) {
    const diff = Math.abs(candDur - expectedDurationSec);
    if (diff <= 10) score += 20;
    else if (diff <= 25) score += 12;
    else if (diff <= 50) score += 4;
    else if (diff > 65) score -= 10;
  }

  return score >= minScore ? score : -1;
}

async function resolveVideoMetadataOembed(videoId: string): Promise<{ title: string; artist: string } | null> {
  try {
    const url = `https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=${encodeURIComponent(
      videoId
    )}&format=json`;
    const res = await fetch(url, { signal: AbortSignal.timeout(2500) });
    if (!res.ok) return null;
    const json = (await res.json()) as { title?: string; author_name?: string };
    const rawTitle = String(json?.title || '').trim();
    const rawAuthor = String(json?.author_name || '')
      .replace(/\s*-\s*Topic$/i, '')
      .trim();
    if (!rawTitle) return null;

    // Often YouTube titles look like "Artist - Song Title (Official Video)"
    const dashParts = rawTitle.split(/\s+[-–—]\s+/);
    if (dashParts.length >= 2) {
      return {
        title: dashParts.slice(1).join(' - ').trim(),
        artist: rawAuthor || dashParts[0].trim(),
      };
    }
    return { title: rawTitle, artist: rawAuthor };
  } catch {
    return null;
  }
}

async function verifyStreamCandidateUrl(
  candidateUrls: Array<{ url: string; bitrate: number; quality: string }>,
  browserOnly = false
): Promise<{ url: string; bitrate: number; quality: string; contentLength?: string } | null> {
  const baseHeaders = !browserOnly ? { 'User-Agent': SAAVN_UA } : undefined;
  for (const option of candidateUrls) {
    try {
      const head = await fetch(option.url, {
        method: 'HEAD',
        ...(baseHeaders ? { headers: baseHeaders } : {}),
        signal: createTimeoutSignal(2500),
      });
      if (head.ok) {
        const len = head.headers.get('content-length') || undefined;
        return { ...option, contentLength: len };
      }
    } catch {
      // Fall through to tiny range probe
    }
    try {
      const probe = await fetch(option.url, {
        method: 'GET',
        headers: { ...(baseHeaders || {}), Range: 'bytes=0-1' },
        signal: createTimeoutSignal(2500),
      });
      if (probe.ok || probe.status === 206) {
        const cr = probe.headers.get('content-range') || '';
        const total = cr.includes('/') ? cr.split('/').pop()?.trim() : undefined;
        const len = total && /^\d+$/.test(total) ? total : probe.headers.get('content-length') || undefined;
        try {
          await probe.body?.cancel();
        } catch {}
        return { ...option, contentLength: len };
      }
    } catch {
      // Try lower bitrate variant
    }
  }
  return null;
}

async function querySaavnCandidates(
  searchQuery: string,
  browserOnly: boolean
): Promise<NormalizedCandidate[]> {
  const candidates: NormalizedCandidate[] = [];

  // 1. Official JioSaavn v4 search API + pure-TS DES decryption (server/Worker only)
  if (!browserOnly) {
    try {
      const apiUrl = `https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=6&p=1&q=${encodeURIComponent(
        searchQuery
      )}`;
      const res = await fetch(apiUrl, {
        headers: { 'User-Agent': SAAVN_UA, Accept: 'application/json' },
        signal: createTimeoutSignal(3500),
      });
      if (res.ok) {
        const json = (await res.json()) as any;
        const results = Array.isArray(json?.results) ? json.results : [];
        for (const item of results) {
          const enc = String(item?.more_info?.encrypted_media_url || '').trim();
          if (!enc) continue;
          const can320 = item?.more_info?.['320kbps'] === 'true' || item?.more_info?.['320kbps'] === true;
          const urls: Array<{ url: string; bitrate: number; quality: string }> = [];
          if (can320) {
            const u320 = decryptSaavnMediaUrl(enc, true);
            if (u320) urls.push({ url: u320, bitrate: 320000, quality: 'AUDIO_QUALITY_HIGH' });
          }
          const u160 = decryptSaavnMediaUrl(enc, false);
          if (u160 && !urls.some((x) => x.url === u160)) {
            urls.push({ url: u160, bitrate: 160000, quality: 'AUDIO_QUALITY_MEDIUM' });
          }
          if (urls.length === 0) continue;

          const artistList = Array.isArray(item?.more_info?.artistMap?.primary_artists)
            ? item.more_info.artistMap.primary_artists.map((a: any) => a?.name || '').filter(Boolean).join(', ')
            : String(item?.subtitle || '');

          candidates.push({
            title: String(item?.title || item?.song || ''),
            artists: artistList,
            durationSec: Number(item?.more_info?.duration || 0),
            candidateUrls: urls,
          });
        }
      }
    } catch {
      // Fall through to mirror
    }
  }

  // 2. Fallback public JioSaavn JSON mirror if official search yielded nothing or in browser
  if (candidates.length === 0) {
    try {
      const mirrorUrl = `https://jiosaavn-api-privatecvc2.vercel.app/search/songs?query=${encodeURIComponent(
        searchQuery
      )}&limit=6`;
      const res = await fetch(mirrorUrl, { signal: createTimeoutSignal(3500) });
      if (res.ok) {
        const json = (await res.json()) as any;
        const results = Array.isArray(json?.data?.results) ? json.data.results : [];
        for (const item of results) {
          const dls = Array.isArray(item?.downloadUrl) ? item.downloadUrl : [];
          const urls = [...dls]
            .reverse()
            .filter((d: any) => typeof d?.link === 'string' && d.link.startsWith('http'))
            .slice(0, 2)
            .map((d: any) => {
              const q = String(d.quality || '');
              const kbps = parseInt(q, 10) || 160;
              return {
                url: String(d.link).replace(/^http:\/\//i, 'https://'),
                bitrate: kbps * 1000,
                quality: kbps >= 320 ? 'AUDIO_QUALITY_HIGH' : 'AUDIO_QUALITY_MEDIUM',
              };
            });
          if (urls.length === 0) continue;
          candidates.push({
            title: String(item?.name || ''),
            artists: String(item?.primaryArtists || ''),
            durationSec: Number(item?.duration || 0),
            candidateUrls: urls,
          });
        }
      }
    } catch {
      // Ignore
    }
  }

  return candidates;
}

/**
 * Resolves an ad-free 320kbps full-length audio stream matching a track's title/artist.
 */
export async function resolveAdFreeSaavnStream(params: {
  videoId: string;
  title?: string;
  artist?: string;
  durationSec?: number;
  browserOnly?: boolean;
  minScore?: number;
}): Promise<SaavnResolvedStream | null> {
  let title = String(params.title || '').trim();
  let artist = String(params.artist || '').trim();
  const minScore = typeof params.minScore === 'number' ? params.minScore : 42;

  if (!title && params.videoId) {
    const meta = await resolveVideoMetadataOembed(params.videoId);
    if (meta) {
      title = meta.title;
      artist = artist || meta.artist;
    }
  }

  const cleanTitle = normalizeMatchText(title);
  if (!cleanTitle) return null;

  const cleanArtist = normalizeMatchText(artist);
  const query = cleanArtist && !cleanTitle.includes(cleanArtist)
    ? `${cleanTitle} ${cleanArtist.split(' ').slice(0, 2).join(' ')}`
    : cleanTitle;
  const expectedDur = Number(params.durationSec || 0);
  const browserOnly = Boolean(params.browserOnly);

  let candidates = await querySaavnCandidates(query, browserOnly);
  let ranked = candidates
    .map((c) => ({ cand: c, score: scoreCandidate(title, artist, expectedDur, c, minScore) }))
    .filter((x) => x.score > 0)
    .sort((a, b) => b.score - a.score);

  // If title+artist query missed, retry title-only query cleanly (trimmed to top 6 words)
  if (ranked.length === 0 && query !== cleanTitle) {
    const titleQuery = cleanTitle.split(' ').slice(0, 6).join(' ');
    candidates = await querySaavnCandidates(titleQuery, browserOnly);
    ranked = candidates
      .map((c) => ({ cand: c, score: scoreCandidate(title, artist, expectedDur, c, minScore) }))
      .filter((x) => x.score > 0)
      .sort((a, b) => b.score - a.score);
  }

  if (ranked.length === 0) return null;

  for (const best of ranked.slice(0, 2)) {
    const verified = await verifyStreamCandidateUrl(best.cand.candidateUrls, browserOnly);
    if (verified) {
      return {
        videoId: params.videoId,
        url: verified.url,
        mimeType: 'audio/mp4; codecs="mp4a.40.2"',
        bitrate: verified.bitrate,
        audioQuality: verified.quality,
        contentLength: verified.contentLength,
        approxDurationMs:
          best.cand.durationSec > 0 ? best.cand.durationSec * 1000 : expectedDur > 0 ? expectedDur * 1000 : 210_000,
        source: 'saavn_adfree_320',
      };
    }
  }

  return null;
}
