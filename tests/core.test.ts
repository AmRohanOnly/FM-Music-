import { after, before, describe, it } from 'node:test';
import assert from 'node:assert/strict';

import {
  extractSpotifyInfo,
  extractYouTubePlaylistId,
  formatPlaylistAsJson,
  formatPlaylistAsM3u8,
  parseRawPlaylistTextOrFile,
} from '../src/services/playlistImportParser';
import {
  decryptSaavnMediaUrl,
  evaluateSaavnArtistMatch,
  resolveAdFreeSaavnStream,
} from '../src/services/saavnStreamResolver';
import {
  BoundedLruCache,
  buildBoundedForwardRangeHeader,
  isAllowedArtworkUrl,
  parseDurationToSeconds,
  upgradeThumbnailUrl,
} from '../src/services/musicBackendCore';
import {
  BUILTIN_EQ_PROFILES,
  DEFAULT_EQUALIZER_CONFIG,
  clampEqDb,
  webAudioEqualizer,
} from '../src/services/webAudioEqualizer';
import { youtubeMusicSearchUrl } from '../src/services/musicNetworkClient';

class MemoryStorage implements Storage {
  private store = new Map<string, string>();
  get length(): number {
    return this.store.size;
  }
  clear(): void {
    this.store.clear();
  }
  getItem(key: string): string | null {
    return this.store.has(key) ? this.store.get(key)! : null;
  }
  key(index: number): string | null {
    return Array.from(this.store.keys())[index] ?? null;
  }
  removeItem(key: string): void {
    this.store.delete(key);
  }
  setItem(key: string, value: string): void {
    this.store.set(key, String(value));
  }
}

class FakeAudioElement {
  public src = '';
  public currentTime = 0;
  public duration = 220;
  public volume = 1;
  public muted = false;
  public playbackRate = 1;
  public paused = true;
  public ended = false;
  public readyState = 4;
  public error: { code: number } | null = null;
  public crossOrigin: string | null = null;
  public preload = 'auto';
  public playsInline = true;
  private listeners = new Map<string, Set<(ev?: any) => void>>();

  addEventListener(type: string, fn: (ev?: any) => void) {
    if (!this.listeners.has(type)) this.listeners.set(type, new Set());
    this.listeners.get(type)!.add(fn);
  }

  removeEventListener(type: string, fn: (ev?: any) => void) {
    this.listeners.get(type)?.delete(fn);
  }

  emit(type: string, ev: any = {}) {
    for (const fn of Array.from(this.listeners.get(type) || [])) {
      fn(ev);
    }
  }

  setAttribute(_k: string, _v: string) {}
  removeAttribute(k: string) {
    if (k === 'src') this.src = '';
  }
  load() {}

  async play() {
    this.paused = false;
    this.emit('play');
    this.emit('playing');
  }

  pause() {
    this.paused = true;
    this.emit('pause');
  }
}

// Local DES-ECB test cipher matching JioSaavn's fixed 8-byte key ('38346591') for roundtrip testing.
function encryptDesEcbBase64(plainText: string): string {
  const IP = [
    58, 50, 42, 34, 26, 18, 10, 2, 60, 52, 44, 36, 28, 20, 12, 4,
    62, 54, 46, 38, 30, 22, 14, 6, 64, 56, 48, 40, 32, 24, 16, 8,
    57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3,
    61, 53, 45, 37, 29, 21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7,
  ];
  const FP = [
    40, 8, 48, 16, 56, 24, 64, 32, 39, 7, 47, 15, 55, 23, 63, 31,
    38, 6, 46, 14, 54, 22, 62, 30, 37, 5, 45, 13, 53, 21, 61, 29,
    36, 4, 44, 12, 52, 20, 60, 28, 35, 3, 43, 11, 51, 19, 59, 27,
    34, 2, 42, 10, 50, 18, 58, 26, 33, 1, 41, 9, 49, 17, 57, 25,
  ];
  const EXP = [
    32, 1, 2, 3, 4, 5, 4, 5, 6, 7, 8, 9, 8, 9, 10, 11,
    12, 13, 12, 13, 14, 15, 16, 17, 16, 17, 18, 19, 20, 21, 20, 21,
    22, 23, 24, 25, 24, 25, 26, 27, 28, 29, 28, 29, 30, 31, 32, 1,
  ];
  const P = [
    16, 7, 20, 21, 29, 12, 28, 17, 1, 15, 23, 26, 5, 18, 31, 10,
    2, 8, 24, 14, 32, 27, 3, 9, 19, 13, 30, 6, 22, 11, 4, 25,
  ];
  const PC1 = [
    57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18,
    10, 2, 59, 51, 43, 35, 27, 19, 11, 3, 60, 52, 44, 36,
    63, 55, 47, 39, 31, 23, 15, 7, 62, 54, 46, 38, 30, 22,
    14, 6, 61, 53, 45, 37, 29, 21, 13, 5, 28, 20, 12, 4,
  ];
  const PC2 = [
    14, 17, 11, 24, 1, 5, 3, 28, 15, 6, 21, 10, 23, 19, 12, 4,
    26, 8, 16, 7, 27, 20, 13, 2, 41, 52, 31, 37, 47, 55, 30, 40,
    51, 45, 33, 48, 44, 49, 39, 56, 34, 53, 46, 42, 50, 36, 29, 32,
  ];
  const SHIFTS = [1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1];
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
  const perm = (bits: number[], t: number[]) => t.map((i) => bits[i - 1]);
  const b2b = (bytes: Uint8Array) =>
    Array.from(bytes).flatMap((x) => Array.from({ length: 8 }, (_, b) => (x >> (7 - b)) & 1));
  const bits2bytes = (bits: number[]) =>
    Uint8Array.from({ length: bits.length / 8 }, (_, i) =>
      bits.slice(i * 8, i * 8 + 8).reduce((acc, b) => (acc << 1) | b, 0)
    );

  const keyPerm = perm(b2b(new TextEncoder().encode('38346591')), PC1);
  let kL = keyPerm.slice(0, 28);
  let kR = keyPerm.slice(28);
  const subKeys = SHIFTS.map((s) => {
    kL = [...kL.slice(s), ...kL.slice(0, s)];
    kR = [...kR.slice(s), ...kR.slice(0, s)];
    return perm([...kL, ...kR], PC2);
  });

  const raw = new TextEncoder().encode(plainText);
  const padLen = 8 - (raw.length % 8);
  const padded = new Uint8Array(raw.length + padLen);
  padded.set(raw);
  padded.fill(padLen, raw.length);

  const out = new Uint8Array(padded.length);
  for (let off = 0; off < padded.length; off += 8) {
    const blk = perm(b2b(padded.slice(off, off + 8)), IP);
    let l = blk.slice(0, 32);
    let r = blk.slice(32);
    for (let round = 0; round < 16; round++) {
      const exp = perm(r, EXP).map((b, i) => b ^ subKeys[round][i]);
      const sOut: number[] = [];
      for (let i = 0; i < 8; i++) {
        const b = i * 6;
        const row = (exp[b] << 1) | exp[b + 5];
        const col = (exp[b + 1] << 3) | (exp[b + 2] << 2) | (exp[b + 3] << 1) | exp[b + 4];
        const val = SBOX[i][row * 16 + col];
        sOut.push((val >> 3) & 1, (val >> 2) & 1, (val >> 1) & 1, val & 1);
      }
      const f = perm(sOut, P);
      const nextR = l.map((b, i) => b ^ f[i]);
      l = r;
      r = nextR;
    }
    out.set(bits2bytes(perm([...r, ...l], FP)), off);
  }
  return Buffer.from(out).toString('base64');
}

describe('playlistImportParser', () => {
  it('roundtrips M3U8 exports preserving playlist title, metadata, and YouTube IDs', () => {
    const m3u8 = formatPlaylistAsM3u8('Late Night Drive', [
      {
        id: 'gerua-1',
        title: 'Gerua (From "Dilwale")',
        artist: 'Arijit Singh & Pritam',
        youtubeId: 'AEIVhBS6baE',
        duration: 345,
      },
      {
        id: 'yaar-2',
        title: 'Yaar Ka Sataya Hua Hai',
        artist: 'B Praak',
        youtubeId: '9xJ7u8Q2zKw',
        duration: 267,
      },
    ]);

    assert.match(m3u8, /^#EXTM3U/);
    assert.match(m3u8, /#PLAYLIST:Late Night Drive/);
    assert.match(m3u8, /https:\/\/music\.youtube\.com\/watch\?v=AEIVhBS6baE/);

    const parsed = parseRawPlaylistTextOrFile(m3u8, 'Fallback Name');
    assert.equal(parsed.playlistName, 'Late Night Drive');
    assert.equal(parsed.tracks.length, 2);
    assert.deepEqual(parsed.tracks[0], {
      title: 'Gerua (From "Dilwale")',
      artist: 'Arijit Singh & Pritam',
      durationSec: 345,
      youtubeId: 'AEIVhBS6baE',
    });
    assert.deepEqual(parsed.tracks[1], {
      title: 'Yaar Ka Sataya Hua Hai',
      artist: 'B Praak',
      durationSec: 267,
      youtubeId: '9xJ7u8Q2zKw',
    });
  });

  it('extracts youtu.be shortlinks in M3U8 files and roundtrips JSON playlist exports', () => {
    const rawM3u = `#EXTM3U
#EXTINF:214,Arijit Singh - Kesariya
https://youtu.be/BddP6PYo2gs?si=demo
`;
    const fromShort = parseRawPlaylistTextOrFile(rawM3u, 'Mix');
    assert.equal(fromShort.tracks.length, 1);
    assert.equal(fromShort.tracks[0].youtubeId, 'BddP6PYo2gs');
    assert.equal(fromShort.tracks[0].title, 'Kesariya');
    assert.equal(fromShort.tracks[0].artist, 'Arijit Singh');

    const jsonText = formatPlaylistAsJson('Focus Mode', [
      {
        id: 'focus-1',
        title: 'Midnight City',
        artist: 'M83',
        album: 'Hurry Up',
        duration: 243,
        youtubeId: 'dX3k_QDnzHE',
      },
    ]);
    const parsedJson = parseRawPlaylistTextOrFile(jsonText, 'Ignored');
    assert.equal(parsedJson.playlistName, 'Focus Mode');
    assert.equal(parsedJson.tracks.length, 1);
    assert.equal(parsedJson.tracks[0].title, 'Midnight City');
    assert.equal(parsedJson.tracks[0].artist, 'M83');
    assert.equal(parsedJson.tracks[0].durationSec, 243);
    assert.equal(parsedJson.tracks[0].youtubeId, 'dX3k_QDnzHE');
  });

  it('parses Spotify and YouTube Music playlist identifiers accurately', () => {
    assert.deepEqual(
      extractSpotifyInfo('https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=xyz'),
      { type: 'playlist', id: '37i9dQZF1DXcBWIGoYBM5M' }
    );
    assert.deepEqual(extractSpotifyInfo('https://open.spotify.com/album/4aawyAB9vmqN3uQ7FjRGTy'), {
      type: 'album',
      id: '4aawyAB9vmqN3uQ7FjRGTy',
    });
    assert.equal(extractSpotifyInfo('https://example.com/playlist/123'), null);

    assert.equal(
      extractYouTubePlaylistId('https://music.youtube.com/playlist?list=PL1234567890_abcDEF'),
      'PL1234567890_abcDEF'
    );
    assert.equal(extractYouTubePlaylistId('https://example.com/watch?v=123'), null);
    assert.equal(
      youtubeMusicSearchUrl('Tum Hi Ho Arijit'),
      'https://music.youtube.com/search?q=Tum+Hi+Ho+Arijit'
    );
  });
});

describe('saavnStreamResolver', () => {
  it('decrypts JioSaavn DES-ECB media URLs and upgrades bitrate safely', () => {
    const encrypted = encryptDesEcbBase64('http://aac.saavncdn.com/123/demo_song_96.mp4');
    assert.equal(
      decryptSaavnMediaUrl(encrypted, true),
      'https://aac.saavncdn.com/123/demo_song_320.mp4'
    );
    assert.equal(
      decryptSaavnMediaUrl(encrypted, false),
      'https://aac.saavncdn.com/123/demo_song_160.mp4'
    );

    const previewEncrypted = encryptDesEcbBase64('https://aac.saavncdn.com/123/demo_preview.mp4');
    assert.equal(decryptSaavnMediaUrl(previewEncrypted, true), null);
    assert.equal(decryptSaavnMediaUrl('not-valid-base64!', true), null);
  });

  it('resolves noisy Bollywood/YT track metadata to a verified ad-free stream using mocked fetch', async () => {
    const originalFetch = globalThis.fetch;
    globalThis.fetch = (async (input: string | URL | Request) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes('jiosaavn.com/api.php') || url.includes('saavn')) {
        if (url.includes('search/songs') || url.includes('search.getResults')) {
          return new Response(
            JSON.stringify({
              data: {
                results: [
                  {
                    name: 'Gerua (From "Dilwale")',
                    duration: 345,
                    primaryArtists: 'Arijit Singh, Antara Mitra, Pritam',
                    album: { name: 'Dilwale' },
                    downloadUrl: [
                      { quality: '96kbps', link: 'https://aac.saavncdn.com/001/gerua_96.mp4' },
                      { quality: '320kbps', link: 'https://aac.saavncdn.com/001/gerua_320.mp4' },
                    ],
                  },
                ],
              },
            }),
            { status: 200, headers: { 'content-type': 'application/json' } }
          );
        }
      }
      if (url.startsWith('https://aac.saavncdn.com/')) {
        return new Response(new Uint8Array([0, 1]), {
          status: 206,
          headers: { 'content-range': 'bytes 0-1/8388608', 'content-type': 'audio/mp4' },
        });
      }
      return new Response('', { status: 404 });
    }) as typeof fetch;

    try {
      const resolved = await resolveAdFreeSaavnStream({
        videoId: 'AEIVhBS6baE',
        title: 'Gerua (Full Video) | Shah Rukh Khan | Kajol | Dilwale | Sony Music India',
        artist: 'SonyMusicIndiaVEVO',
        durationSec: 345,
        browserOnly: true,
      });
      assert.ok(resolved, 'expected noisy Dilwale metadata to resolve cleanly');
      assert.equal(resolved.url, 'https://aac.saavncdn.com/001/gerua_320.mp4');
      assert.equal(resolved.bitrate, 320000);
      assert.equal(resolved.contentLength, '8388608');
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('recovers via official JioSaavn even when fastest mirror returns non-matching decoy songs (NYPD / Baggh-e SMG)', async () => {
    const originalFetch = globalThis.fetch;
    const encryptedNypd = encryptDesEcbBase64('http://aac.saavncdn.com/228/e63b61e4ddccd1a55b5b4fcc4280a05c_96.mp4');

    globalThis.fetch = (async (input: string | URL | Request) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes('saavn.sumit.co') || url.includes('vercel.app')) {
        // Return fast non-empty decoy result so Promise.any resolves with non-matching scores
        return new Response(
          JSON.stringify({
            data: {
              results: [
                {
                  name: 'Unrelated Cover Track',
                  duration: 180,
                  primaryArtists: 'Random Cover Artist',
                  downloadUrl: [{ quality: '320kbps', link: 'https://aac.saavncdn.com/999/decoy_320.mp4' }],
                },
              ],
            },
          }),
          { status: 200, headers: { 'content-type': 'application/json' } }
        );
      }
      if (url.includes('www.jiosaavn.com/api.php')) {
        // Simulate official JioSaavn answering slightly slower than mirrors
        await new Promise((r) => setTimeout(r, 35));
        return new Response(
          JSON.stringify({
            results: [
              {
                title: 'NYPD',
                subtitle: 'Baggh-e SMG, Farmaan SMG - F.A.T.H.E.R',
                more_info: {
                  '320kbps': 'true',
                  encrypted_media_url: encryptedNypd,
                  album: 'F.A.T.H.E.R',
                  duration: '169',
                  artistMap: {
                    primary_artists: [{ name: 'Baggh-e SMG' }, { name: 'Farmaan SMG' }],
                  },
                },
              },
            ],
          }),
          { status: 200, headers: { 'content-type': 'application/json' } }
        );
      }
      if (url.startsWith('https://aac.saavncdn.com/228/')) {
        return new Response(new Uint8Array([0, 1]), {
          status: 206,
          headers: { 'content-range': 'bytes 0-1/6859257', 'content-type': 'audio/mp4' },
        });
      }
      return new Response('', { status: 404 });
    }) as typeof fetch;

    try {
      const resolved = await resolveAdFreeSaavnStream({
        videoId: 'uplEN0YY7MM',
        title: 'NYPD',
        artist: 'Baggh-e SMG',
        durationSec: 210,
        browserOnly: false,
      });
      assert.ok(resolved, 'expected NYPD to fall back cleanly to parallel official JioSaavn');
      assert.equal(resolved.url, 'https://aac.saavncdn.com/228/e63b61e4ddccd1a55b5b4fcc4280a05c_320.mp4');
      assert.equal(resolved.bitrate, 320000);
      assert.equal(resolved.contentLength, '6859257');
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('rejects same-title songs by wrong artists (Boyfriend / Karan Aujla vs Diler Kharkiya) and accepts valid collaborations', async () => {
    assert.equal(evaluateSaavnArtistMatch('Karan Aujla', 'Diler Kharkiya').matched, false);
    assert.equal(evaluateSaavnArtistMatch('Karan Aujla', 'Karan Randhawa').matched, false);
    assert.equal(evaluateSaavnArtistMatch('Arijit Singh', 'Yo Yo Honey Singh').matched, false);
    assert.equal(evaluateSaavnArtistMatch('Drake', 'Drake Bell').matched, false);
    assert.equal(evaluateSaavnArtistMatch('Karan Aujla', '').matched, false);

    assert.equal(evaluateSaavnArtistMatch('Karan Aujla', 'Karan Aujla').matched, true);
    assert.equal(evaluateSaavnArtistMatch('Karan Aujla', 'Karan Aujla, Ikky').matched, true);
    assert.equal(evaluateSaavnArtistMatch('Baggh-e SMG', 'Baggh-e SMG, Farmaan SMG').matched, true);
    assert.equal(evaluateSaavnArtistMatch('Arijit Singh & Pritam', 'Arijit Singh, Antara Mitra, Pritam').matched, true);
    assert.equal(evaluateSaavnArtistMatch('Karan Aujla - Topic', 'Karan Aujla').matched, true);

    const originalFetch = globalThis.fetch;
    globalThis.fetch = (async (input: string | URL | Request) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes('saavn.sumit.co') || url.includes('vercel.app') || url.includes('jiosaavn.com/api.php')) {
        return new Response(
          JSON.stringify({
            data: {
              results: [
                {
                  name: 'Boyfriend',
                  duration: 148,
                  primaryArtists: 'Diler Kharkiya',
                  album: { name: 'Boyfriend' },
                  downloadUrl: [{ quality: '320kbps', link: 'https://aac.saavncdn.com/wrong/diler_boyfriend_320.mp4' }],
                },
              ],
            },
          }),
          { status: 200, headers: { 'content-type': 'application/json' } }
        );
      }
      if (url.startsWith('https://aac.saavncdn.com/')) {
        return new Response(new Uint8Array([0, 1]), {
          status: 206,
          headers: { 'content-range': 'bytes 0-1/5000000', 'content-type': 'audio/mp4' },
        });
      }
      return new Response('', { status: 404 });
    }) as typeof fetch;

    try {
      const resolved = await resolveAdFreeSaavnStream({
        videoId: 'karan-boyfriend-1',
        title: 'Boyfriend',
        artist: 'Karan Aujla',
        durationSec: 145,
        browserOnly: false,
        minScore: 42,
      });
      assert.equal(resolved, null, 'must never select Diler Kharkiya Boyfriend for Karan Aujla Boyfriend');
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('recovers Karan Aujla Boyfriend from official JioSaavn even when fast mirror returns Diler Kharkiya first, and prefers original over slowed/reverb', async () => {
    const originalFetch = globalThis.fetch;
    const encryptedKaranOrig = encryptDesEcbBase64('http://aac.saavncdn.com/777/karan_boyfriend_orig_96.mp4');
    const encryptedKaranSlowed = encryptDesEcbBase64('http://aac.saavncdn.com/777/karan_boyfriend_slowed_96.mp4');

    globalThis.fetch = (async (input: string | URL | Request) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes('saavn.sumit.co') || url.includes('vercel.app')) {
        return new Response(
          JSON.stringify({
            data: {
              results: [
                {
                  name: 'Boyfriend',
                  duration: 146,
                  primaryArtists: 'Diler Kharkiya',
                  album: { name: 'Boyfriend' },
                  downloadUrl: [{ quality: '320kbps', link: 'https://aac.saavncdn.com/wrong/diler_320.mp4' }],
                },
              ],
            },
          }),
          { status: 200, headers: { 'content-type': 'application/json' } }
        );
      }
      if (url.includes('www.jiosaavn.com/api.php')) {
        await new Promise((r) => setTimeout(r, 25));
        return new Response(
          JSON.stringify({
            results: [
              {
                title: 'Boyfriend (Slowed + Reverb)',
                subtitle: 'Karan Aujla - Boyfriend',
                more_info: {
                  '320kbps': 'true',
                  encrypted_media_url: encryptedKaranSlowed,
                  album: 'Boyfriend',
                  duration: '146',
                  artistMap: {
                    primary_artists: [{ name: 'Karan Aujla' }],
                  },
                },
              },
              {
                title: 'Boyfriend',
                subtitle: 'Karan Aujla, Ikky - Boyfriend',
                more_info: {
                  '320kbps': 'true',
                  encrypted_media_url: encryptedKaranOrig,
                  album: 'Boyfriend',
                  duration: '145',
                  artistMap: {
                    primary_artists: [{ name: 'Karan Aujla' }],
                    featured_artists: [{ name: 'Ikky' }],
                  },
                },
              },
            ],
          }),
          { status: 200, headers: { 'content-type': 'application/json' } }
        );
      }
      if (url.startsWith('https://aac.saavncdn.com/777/')) {
        return new Response(new Uint8Array([0, 1]), {
          status: 206,
          headers: { 'content-range': 'bytes 0-1/5800000', 'content-type': 'audio/mp4' },
        });
      }
      return new Response('', { status: 404 });
    }) as typeof fetch;

    try {
      const resolved = await resolveAdFreeSaavnStream({
        videoId: 'karan-boyfriend-2',
        title: 'Boyfriend',
        artist: 'Karan Aujla',
        durationSec: 145,
        browserOnly: false,
      });
      assert.ok(resolved, 'expected Karan Aujla Boyfriend from official JioSaavn');
      assert.equal(resolved.url, 'https://aac.saavncdn.com/777/karan_boyfriend_orig_320.mp4');
    } finally {
      globalThis.fetch = originalFetch;
    }
  });
});

describe('musicBackendCore utilities', () => {
  it('enforces LRU ordering and deterministic TTL expiry in BoundedLruCache', () => {
    const realNow = Date.now;
    let fakeNow = 1_000_000;
    Date.now = () => fakeNow;
    try {
      const cache = new BoundedLruCache<string, number>(2, 5000);
      cache.set('a', 1);
      cache.set('b', 2);
      assert.equal(cache.get('a'), 1); // Promotes 'a' so 'b' is oldest
      cache.set('c', 3);
      assert.equal(cache.get('b'), undefined);
      assert.equal(cache.get('a'), 1);
      assert.equal(cache.get('c'), 3);

      fakeNow += 6000;
      assert.equal(cache.get('a'), undefined);
      assert.equal(cache.has('c'), false);
    } finally {
      Date.now = realNow;
    }
  });

  it('caps large upstream Range requests and validates artwork allowlist', () => {
    assert.equal(buildBoundedForwardRangeHeader('bytes=0-', '5000000', 512 * 1024), 'bytes=0-524287');
    assert.equal(buildBoundedForwardRangeHeader('bytes=1000-2000', '5000000', 512 * 1024), 'bytes=1000-2000');
    assert.equal(buildBoundedForwardRangeHeader(undefined, '2000000', 512 * 1024), 'bytes=0-524287');
    assert.equal(buildBoundedForwardRangeHeader(undefined, '1024', 512 * 1024), undefined);

    assert.equal(parseDurationToSeconds('3:45'), 225);
    assert.equal(parseDurationToSeconds('1:02:03'), 3723);
    assert.equal(parseDurationToSeconds('invalid'), 210);

    assert.equal(
      upgradeThumbnailUrl('https://lh3.googleusercontent.com/abc=w120-h120-l90-rj', 'vid1'),
      'https://lh3.googleusercontent.com/abc=w544-h544-l90-rj'
    );
    assert.equal(upgradeThumbnailUrl('', 'vid1'), 'https://i.ytimg.com/vi/vid1/hqdefault.jpg');

    assert.equal(isAllowedArtworkUrl('https://i.ytimg.com/vi/abc/hqdefault.jpg').ok, true);
    assert.equal(isAllowedArtworkUrl('http://i.ytimg.com/vi/abc/hqdefault.jpg').ok, false);
    assert.equal(isAllowedArtworkUrl('https://127.0.0.1/secret.png').ok, false);
    assert.equal(isAllowedArtworkUrl('https://evil.example.com/art.jpg').ok, false);
  });
});

describe('webAudioEqualizer math & safety', () => {
  it('computes bounded frequency response curves and guards null audio elements', () => {
    assert.equal(clampEqDb(0), 0);
    assert.equal(clampEqDb(100), -clampEqDb(-100));
    assert.ok(BUILTIN_EQ_PROFILES.length >= 1);
    assert.equal(webAudioEqualizer.isAttachedTo(null), false);

    const flatCurve = webAudioEqualizer.computeFrequencyResponse(DEFAULT_EQUALIZER_CONFIG, 16);
    assert.equal(flatCurve.length, 16);
    for (let i = 0; i < flatCurve.length; i++) {
      const pt = flatCurve[i];
      assert.equal(Math.abs(pt.db) < 0.5, true);
      assert.ok(Number.isFinite(pt.hz) && pt.hz >= 19.9 && pt.hz <= 20000.1);
      if (i > 0) {
        assert.ok(pt.hz > flatCurve[i - 1].hz);
      }
    }

    const bassBoostCurve = webAudioEqualizer.computeFrequencyResponse(
      {
        ...DEFAULT_EQUALIZER_CONFIG,
        enabled: true,
        activeProfileId: 'bass-boost',
        bands: { bass: 6, mids: 0, treble: 0 },
      },
      16
    );
    assert.ok(bassBoostCurve[0].db > 2);
    assert.ok(bassBoostCurve[bassBoostCurve.length - 1].db < 1);
  });
});

describe('libraryStore, lyricsService, and inAppPlayerManager', () => {
  const storage = new MemoryStorage();
  const windowTarget = new EventTarget();
  const mockNavigator = { onLine: true, userAgent: 'node-test' };

  const origWindow = (globalThis as any).window;
  const origDocument = (globalThis as any).document;
  const origLocalStorage = (globalThis as any).localStorage;
  const origAudio = (globalThis as any).Audio;
  const origNavDesc = Object.getOwnPropertyDescriptor(globalThis, 'navigator');

  before(() => {
    const documentTarget = new EventTarget();
    (globalThis as any).localStorage = storage;
    (globalThis as any).Audio = FakeAudioElement;
    (globalThis as any).document = Object.assign(documentTarget, {
      visibilityState: 'visible',
      hidden: false,
      documentElement: {
        dataset: {},
        style: { setProperty() {} },
        classList: { add() {}, remove() {}, toggle() {} },
      },
      addEventListener: documentTarget.addEventListener.bind(documentTarget),
      removeEventListener: documentTarget.removeEventListener.bind(documentTarget),
      dispatchEvent: documentTarget.dispatchEvent.bind(documentTarget),
      createElement: () => new FakeAudioElement(),
    });
    (globalThis as any).window = Object.assign(windowTarget, {
      localStorage: storage,
      addEventListener: windowTarget.addEventListener.bind(windowTarget),
      removeEventListener: windowTarget.removeEventListener.bind(windowTarget),
      dispatchEvent: windowTarget.dispatchEvent.bind(windowTarget),
    });
    Object.defineProperty(globalThis, 'navigator', {
      value: mockNavigator,
      configurable: true,
    });
  });

  after(() => {
    (globalThis as any).window = origWindow;
    (globalThis as any).document = origDocument;
    (globalThis as any).localStorage = origLocalStorage;
    (globalThis as any).Audio = origAudio;
    if (origNavDesc) {
      Object.defineProperty(globalThis, 'navigator', origNavDesc);
    }
  });

  it('roundtrips backups, merges playlists without duplicates, and persists long-track resume', async () => {
    storage.clear();
    const store = await import('../src/services/libraryStore');
    store.runStorageMigrations();
    store.setStoredTheme('SOFT_CHARCOAL');
    assert.equal(store.getStoredTheme(), 'SOFT_CHARCOAL');

    // Legacy theme IDs migrate cleanly to Soft Themes
    assert.equal(store.mapLegacyThemeId('apple-liquid-glass'), 'SOFT_CHARCOAL');
    assert.equal(store.mapLegacyThemeId('ios-glass-light'), 'SOFT_MIST');
    assert.equal(store.mapLegacyThemeId('oled-dynamic'), 'AMOLED_SOFT');
    assert.equal(store.THEMES.length, 9);
    assert.equal(store.THEMES.some((t) => (t.id as string) === 'apple-liquid-glass'), false);

    const trackA = {
      id: 't-a',
      youtubeId: 'AEIVhBS6baE',
      title: 'Gerua',
      artist: 'Arijit Singh',
      vibe: 'Hindi hits' as const,
      duration: 345,
      durationFormatted: '5:45',
      thumbnail: 'https://i.ytimg.com/vi/AEIVhBS6baE/hqdefault.jpg',
    };
    const longPodcast = {
      ...trackA,
      id: 'pod-1',
      title: 'Deep Focus Session',
      duration: 1800,
      durationFormatted: '30:00',
      isPodcast: true,
    };

    // Short track < 10 min is ignored for resume unless podcast; < 12s ignored even on podcast
    assert.equal(store.saveResumePosition(trackA, 90, 345), false);
    assert.equal(store.saveResumePosition(longPodcast, 8, 1800), false);
    assert.equal(store.saveResumePosition(longPodcast, 240, 1800), true);
    assert.equal(store.loadResumePositions()['pod-1']?.positionSec, 240);

    const backup = store.buildBackupPayload({
      likedTracks: [trackA],
      playlists: [
        {
          id: 'pl-1',
          name: 'Road Trip',
          createdAt: 1000,
          updatedAt: 1000,
          tracks: [trackA],
        },
      ],
      downloadedTracks: [],
      theme: 'SOFT_CHARCOAL',
      listeningHistory: [trackA],
      playCounts: { 't-a': 3 },
    });

    const reparsed = store.parseBackupJson(JSON.stringify(backup));
    assert.equal(reparsed.likedTracks.length, 1);
    assert.equal(reparsed.playlists[0].name, 'Road Trip');
    assert.equal(reparsed.playCounts?.['t-a'], 3);
    assert.throws(() => store.parseBackupJson('{bad-json'));

    const merged = store.mergePlaylists(
      [{ id: 'pl-1', name: 'Road Trip', createdAt: 1, updatedAt: 1, tracks: [trackA] }],
      [{ id: 'pl-1', name: 'Road Trip Updated', createdAt: 1, updatedAt: 2, tracks: [trackA, longPodcast] }]
    );
    assert.equal(merged.length, 1);
    assert.equal(merged[0].name, 'Road Trip Updated');
    assert.equal(merged[0].tracks.length, 2);
  });

  it('supports cache bypass with forceRefresh and manual title/artist lookup in lyricsService', async () => {
    const lyricsMod = await import('../src/services/lyricsService');
    const originalFetch = globalThis.fetch;
    let callCount = 0;

    globalThis.fetch = (async (input: string | URL | Request) => {
      callCount += 1;
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      const parsed = new URL(url, 'http://127.0.0.1');
      const hasVideoId = Boolean(parsed.searchParams.get('videoId'));
      return new Response(
        JSON.stringify({
          found: true,
          provider: !hasVideoId && parsed.searchParams.get('title') === 'Custom Acoustic' ? 'LRCLIB (Manual)' : 'LRCLIB',
          syncedLines: [{ time: 12, text: `Call #${callCount}` }],
          plainLines: [`Call #${callCount}`],
        }),
        { status: 200, headers: { 'content-type': 'application/json' } }
      );
    }) as typeof fetch;

    try {
      const first = await lyricsMod.fetchTrackLyrics({
        title: 'Kesariya',
        artist: 'Arijit Singh',
        videoId: 'BddP6PYo2gs',
        forceRefresh: true,
      });
      assert.equal(first.syncedLines[0].text, 'Call #1');

      const cached = await lyricsMod.fetchTrackLyrics({
        title: 'Kesariya',
        artist: 'Arijit Singh',
        videoId: 'BddP6PYo2gs',
      });
      assert.equal(cached.syncedLines[0].text, 'Call #1');
      assert.equal(callCount, 1);

      const refreshed = await lyricsMod.fetchTrackLyrics({
        title: 'Kesariya',
        artist: 'Arijit Singh',
        videoId: 'BddP6PYo2gs',
        forceRefresh: true,
      });
      assert.equal(refreshed.syncedLines[0].text, 'Call #2');

      const manual = await lyricsMod.fetchTrackLyrics({
        title: 'Custom Acoustic',
        artist: 'Custom Artist',
        videoId: '',
        forceRefresh: true,
      });
      assert.equal(manual.provider, 'LRCLIB (Manual)');
      assert.equal(callCount, 3);
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('preserves playback position across mid-song network drops and restores cleanly without restarting at 0', async () => {
    storage.clear();
    mockNavigator.onLine = true;
    const { inAppPlayer, computeSmartTrackWeight } = await import('../src/services/inAppPlayerManager');

    assert.ok(
      computeSmartTrackWeight('fav', {
        favoriteTrackIds: new Set(['fav']),
        recentlySkipped: new Map(),
        recentHistory: [],
      }) > 1
    );

    const track = {
      id: 'net-test-1',
      youtubeId: '',
      title: 'Mid Song Drop',
      artist: 'FM Tester',
      vibe: 'Chill' as const,
      duration: 210,
      durationFormatted: '3:30',
      thumbnail: 'https://i.ytimg.com/vi/dX3k_QDnzHE/hqdefault.jpg',
      fallbackAudio: 'https://cdn.example.com/mid-song-drop.mp3',
    };

    try {
      inAppPlayer.setAdFreeOnly(true);
      inAppPlayer.playTrack(track, [track]);

      const activeAudio = (inAppPlayer as any).audioFallback as FakeAudioElement;
      assert.ok(activeAudio, 'expected FakeAudioElement to be created for fallbackAudio');

      activeAudio.currentTime = 87;
      activeAudio.emit('timeupdate');
      assert.equal(inAppPlayer.getState().currentTime, 87);

      // Simulate network drop mid-song
      mockNavigator.onLine = false;
      activeAudio.paused = true;
      activeAudio.error = { code: 2 };
      activeAudio.emit('error');

      const droppedState = inAppPlayer.getState();
      assert.equal(droppedState.currentTime, 87);
      assert.equal(droppedState.interruptedPositionSec, 87);
      assert.equal(droppedState.isReconnecting, true);

      // Simulate network restoration and retry
      mockNavigator.onLine = true;
      inAppPlayer.retryCurrentTrack();
      const resumedState = inAppPlayer.getState();
      const resumedAudio = (inAppPlayer as any).audioFallback as FakeAudioElement;
      assert.equal(resumedState.currentTrack?.id, track.id);
      assert.equal(resumedState.currentTime, 87);
      assert.equal(Math.round(resumedAudio.currentTime), 87);
      assert.equal(resumedState.isPlaying, true);
      assert.equal(resumedState.isReconnecting, false);
      assert.equal(resumedState.interruptedPositionSec, undefined);
    } finally {
      inAppPlayer.destroy();
    }
  });

  it('stays in loading/reconnecting state with auto-retry instead of showing ad-free error when network fails while navigator.onLine is true', async () => {
    storage.clear();
    mockNavigator.onLine = true;
    const { inAppPlayer } = await import('../src/services/inAppPlayerManager');

    const track = {
      id: 'peekaboo-test',
      youtubeId: 'peekaboo123',
      title: 'Peekaboo',
      artist: 'Apeksha Dandekar, Benny Dayal & Mandeep Sethi',
      vibe: 'Chill' as const,
      duration: 342,
      durationFormatted: '5:42',
      thumbnail: 'https://i.ytimg.com/vi/dX3k_QDnzHE/hqdefault.jpg',
    };

    try {
      inAppPlayer.setAdFreeOnly(true);
      (inAppPlayer as any).state.currentTrack = track;
      (inAppPlayer as any).state.queue = [track];
      (inAppPlayer as any).state.queueIndex = 0;
      (inAppPlayer as any).lastKnownActiveTrackId = track.id;
      (inAppPlayer as any).lastKnownActiveTimeSec = 197;

      // Simulate exhaustion of fetch attempts while browser still reports navigator.onLine === true
      (inAppPlayer as any).handleAdFreeStreamUnavailable(track, 197);

      const s = inAppPlayer.getState();
      assert.equal(s.errorMessage, null);
      assert.equal(s.isReconnecting, true);
      assert.equal(s.isBuffering, true);
      assert.equal(s.currentTime, 197);
      assert.equal(s.interruptedPositionSec, 197);
      assert.ok((inAppPlayer as any).autoRetryTimer, 'expected background auto-retry timer to be scheduled');

      inAppPlayer.pause();
      assert.equal((inAppPlayer as any).autoRetryTimer, null);
      assert.equal(inAppPlayer.getState().isReconnecting, false);
      assert.equal(inAppPlayer.getState().isBuffering, false);
    } finally {
      inAppPlayer.destroy();
    }
  });

  it('defaults to SOFT_CHARCOAL theme and parses LyricsPlus synced lines in fetchLyricsBundle', async () => {
    storage.clear();
    const {
      getStoredTheme,
      loadDislikedTrackIds,
      toggleDislikeTrack,
      isTrackDisliked,
      getCustomLyrics,
      saveCustomLyrics,
      clearCustomLyrics,
    } = await import('../src/services/libraryStore');
    assert.equal(getStoredTheme(), 'SOFT_CHARCOAL');

    // Dislike & custom lyrics storage roundtrip
    assert.deepEqual(loadDislikedTrackIds(), []);
    assert.equal(isTrackDisliked('trk-1'), false);
    assert.equal(toggleDislikeTrack('trk-1'), true);
    assert.equal(isTrackDisliked('trk-1'), true);
    assert.deepEqual(loadDislikedTrackIds(), ['trk-1']);
    assert.equal(toggleDislikeTrack('trk-1'), false);
    assert.equal(isTrackDisliked('trk-1'), false);

    assert.equal(getCustomLyrics('trk-1'), null);
    saveCustomLyrics('trk-1', '[00:05.00] Hello world');
    assert.equal(getCustomLyrics('trk-1'), '[00:05.00] Hello world');
    clearCustomLyrics('trk-1');
    assert.equal(getCustomLyrics('trk-1'), null);

    const { fetchLyricsBundle } = await import('../src/services/musicBackendCore');
    const originalFetch = globalThis.fetch;
    globalThis.fetch = (async (input: string | URL | Request) => {
      const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
      if (url.includes('lrclib.net')) {
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      }
      if (url.includes('lyricsplus.binimum.org/v2/lyrics/get')) {
        return new Response(
          JSON.stringify({
            metadata: { source: 'Apple' },
            lyrics: [
              { time: 9615, duration: 5000, text: 'First synced line' },
              { time: 20500, duration: 4000, text: 'Second synced line' },
            ],
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } }
        );
      }
      return new Response('{}', { status: 404 });
    }) as typeof fetch;
    try {
      const res = await fetchLyricsBundle({
        title: 'Demo Song',
        artist: 'Demo Artist',
        duration: 210,
      });
      assert.equal(res.found, true);
      assert.equal(res.provider, 'LyricsPlus (Apple)');
      assert.equal(res.syncedLines.length, 2);
      assert.equal(res.syncedLines[0].time, 9.615);
      assert.equal(res.syncedLines[1].text, 'Second synced line');
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('supports SponsorBlock skip target lookup, blocked tracks, followed artists, and taste Daily Mixes', async () => {
    storage.clear();
    const { findActiveSkipTarget } = await import('../src/services/sponsorBlock');
    const segs = [
      { startSec: 0, endSec: 11, category: 'intro' },
      { startSec: 90, endSec: 105, category: 'music_offtopic' },
    ];
    assert.equal(findActiveSkipTarget(segs, 4, 210), 11);
    assert.equal(findActiveSkipTarget(segs, 45, 210), null);
    assert.equal(findActiveSkipTarget(segs, 95, 210), 105);

    const lib = await import('../src/services/libraryStore');
    const tracks = [
      { id: 't1', youtubeId: 'yt1', title: 'Song One', artist: 'Arijit Singh', vibe: 'Chill' as const, duration: 200, durationFormatted: '3:20', thumbnail: '' },
      { id: 't2', youtubeId: 'yt2', title: 'Song Two', artist: 'Arijit Singh', vibe: 'Chill' as const, duration: 210, durationFormatted: '3:30', thumbnail: '' },
      { id: 't3', youtubeId: 'yt3', title: 'Song Three', artist: 'Shreya Ghoshal', vibe: 'Chill' as const, duration: 220, durationFormatted: '3:40', thumbnail: '' },
      { id: 't4', youtubeId: 'yt4', title: 'Blocked Song', artist: 'Spam Artist', vibe: 'Chill' as const, duration: 190, durationFormatted: '3:10', thumbnail: '' },
    ];
    lib.blockTrackId('t4');
    assert.equal(lib.isTrackBlocked(tracks[3]), true);
    assert.equal(lib.isTrackBlocked(tracks[0]), false);

    lib.toggleFollowArtist('Arijit Singh');
    assert.equal(lib.isArtistFollowed('Arijit Singh'), true);

    const mixes = lib.buildTasteDailyMixes(tracks, { t1: 5, t2: 4, t3: 2 }, [tracks[0]], lib.getFollowedArtists());
    assert.ok(mixes.length >= 2);
    assert.ok(!mixes.some((m) => m.tracks.some((t) => t.id === 't4')), 'blocked track must never appear in mixes');

    lib.unblockTrackId('t4');
    assert.equal(lib.isTrackBlocked(tracks[3]), false);
    lib.blockArtist(tracks[3].artist);
    assert.equal(lib.isTrackBlocked(tracks[3]), true);
    lib.clearAllBlockedTaste();
    assert.equal(lib.isTrackBlocked(tracks[3]), false);
    assert.deepEqual(lib.getBlockedArtists(), []);
    assert.deepEqual(lib.getBlockedTrackIds(), []);

    // Top listened artists exclude blocked/generic labels, respect limit (1..10), and never invent defaults
    assert.deepEqual(lib.getTopListenedArtists([], {}, [], 5, []), []);
    const manyTracks = Array.from({ length: 12 }, (_, idx) => ({
      id: `top_${idx}`,
      youtubeId: `yt_top_${idx}`,
      title: `Track ${idx}`,
      artist: idx === 11 ? 'T-Series' : `Singer ${idx + 1}`,
      album: 'Album',
      duration: '3:00',
      durationSeconds: 180,
      vibe: 'Pop',
      thumbnailUrl: '',
    }));
    const counts: Record<string, number> = { top_4: 20, top_1: 12, top_0: 5 };
    const topDefault = lib.getTopListenedArtists(manyTracks, counts, [manyTracks[1]], 5, ['Singer 2']);
    assert.equal(topDefault.length, 5);
    assert.equal(topDefault[0], 'Singer 5');
    assert.ok(!topDefault.includes('Singer 2'), 'blocked artist must be excluded');
    assert.ok(!topDefault.includes('T-Series'), 'generic label must be excluded');
    assert.equal(lib.getTopListenedArtists(manyTracks, counts, [], 10, []).length, 10);
    assert.equal(lib.getTopListenedArtists(manyTracks, counts, [], 25, []).length, 10);
  });

  it('triggers next-track pre-fetch and dual-deck overlap crossfade cleanly', async () => {
    storage.clear();
    mockNavigator.onLine = true;
    const { inAppPlayer } = await import('../src/services/inAppPlayerManager');
    const track1 = {
      id: 'cf-track-1',
      youtubeId: '',
      title: 'Crossfade Track One',
      artist: 'Artist One',
      vibe: 'Chill' as const,
      duration: 200,
      durationFormatted: '3:20',
      thumbnail: 'https://i.ytimg.com/vi/dX3k_QDnzHE/hqdefault.jpg',
      fallbackAudio: 'https://cdn.example.com/cf-1.mp3',
    };
    const track2 = {
      id: 'cf-track-2',
      youtubeId: '',
      title: 'Crossfade Track Two',
      artist: 'Artist Two',
      vibe: 'Chill' as const,
      duration: 210,
      durationFormatted: '3:30',
      thumbnail: 'https://i.ytimg.com/vi/AEIVhBS6baE/hqdefault.jpg',
      fallbackAudio: 'https://cdn.example.com/cf-2.mp3',
    };

    try {
      inAppPlayer.setCrossfadeSeconds(5);
      inAppPlayer.playTrack(track1, [track1, track2]);

      const deck1 = (inAppPlayer as any).audioFallback as FakeAudioElement;
      assert.ok(deck1, 'expected initial playback deck');
      deck1.duration = 200;

      // Enter pre-fetch window (~15s remaining)
      deck1.currentTime = 185;
      deck1.emit('timeupdate');
      assert.equal((inAppPlayer as any).prefetchedTrackId, track2.id);

      // Enter 5s crossfade overlap window (3s remaining)
      deck1.currentTime = 197;
      deck1.emit('timeupdate');

      const stateAfterFade = inAppPlayer.getState();
      assert.equal(stateAfterFade.currentTrack?.id, track2.id);
      assert.equal(stateAfterFade.isCrossfading, true);
      assert.equal((inAppPlayer as any).outgoingCrossfadeAudio, deck1);
      assert.notEqual((inAppPlayer as any).audioFallback, deck1);
    } finally {
      inAppPlayer.setCrossfadeSeconds(0);
      inAppPlayer.destroy();
    }
  });
});

describe('HTTP server API contract', () => {
  it('serves /api/health, /api/app-update/config, /api/handoff/state, and validates inputs without external calls', async () => {
    const prevPublicWeb = process.env.FM_PUBLIC_WEB;
    process.env.FM_PUBLIC_WEB = '1';
    const { startServer } = await import('../server');
    const started = await startServer({
      port: 0,
      host: '127.0.0.1',
      forceProdStatic: true,
    });
    const baseUrl = `http://127.0.0.1:${started.port}`;

    try {
      const healthRes = await fetch(`${baseUrl}/api/health`);
      assert.equal(healthRes.status, 200);
      const healthJson = (await healthRes.json()) as any;
      assert.equal(healthJson.ok, true);
      assert.equal(healthJson.service, 'fm-music-web');

      const cfgRes = await fetch(`${baseUrl}/api/app-update/config`);
      assert.equal(cfgRes.status, 200);
      const cfgJson = (await cfgRes.json()) as any;
      assert.equal(cfgJson.defaultRepo, 'AmRohanOnly/FM-Music-');
      assert.ok(typeof cfgJson.currentVersion === 'string' && cfgJson.currentVersion.length > 0);

      const emptySearchRes = await fetch(`${baseUrl}/api/search`);
      assert.equal(emptySearchRes.status, 400);

      const badArtMissing = await fetch(`${baseUrl}/api/artwork-proxy`);
      assert.equal(badArtMissing.status, 400);

      const badArtForbidden = await fetch(
        `${baseUrl}/api/artwork-proxy?url=${encodeURIComponent('https://evil.example.com/a.jpg')}`
      );
      assert.equal(badArtForbidden.status, 403);

      const ssrfImport = await fetch(`${baseUrl}/api/playlists/import`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ url: 'http://127.0.0.1:8080/internal-admin' }),
      });
      assert.notEqual(ssrfImport.status, 200);

      const handoffPost = await fetch(`${baseUrl}/api/handoff/state`, {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          positionSec: 42,
          isPlaying: true,
          track: { id: 'sync-1', title: 'Sync Track', artist: 'Tester' },
        }),
      });
      assert.equal(handoffPost.status, 200);

      const handoffGet = await fetch(`${baseUrl}/api/handoff/state`);
      assert.equal(handoffGet.status, 200);
      const handoffJson = (await handoffGet.json()) as any;
      assert.equal(handoffJson.track?.id, 'sync-1');
      assert.equal(handoffJson.positionSec, 42);
      assert.equal(handoffJson.isPlaying, true);
    } finally {
      started.server.closeAllConnections?.();
      await new Promise<void>((resolve) => started.server.close(() => resolve()));
      if (prevPublicWeb === undefined) {
        delete process.env.FM_PUBLIC_WEB;
      } else {
        process.env.FM_PUBLIC_WEB = prevPublicWeb;
      }
    }
  });
});
