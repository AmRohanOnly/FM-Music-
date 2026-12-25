import { afterEach, describe, it } from 'node:test';
import assert from 'node:assert/strict';

import {
  clearSpotifyCaches,
  diversifySuggestionsByArtist,
  extractPrimaryArtist,
  fetchSpotifySuggestions,
  fetchSuggestionsBundle,
  isLikelyMusicSongTrack,
  isSpotifyApiConfigured,
  normalizeSearchMode,
  normalizeSuggestionKey,
  normalizeSuggestionSource,
  optimizeSuggestionTracks,
  type ParsedMusicTrack,
  searchYouTubeMusic,
  selectSpotifyEditorialPlaylists,
} from '../src/services/musicBackendCore';
import worker from '../worker/index';

const realFetch = globalThis.fetch;

afterEach(() => {
  globalThis.fetch = realFetch;
  clearSpotifyCaches();
});

function makeTrack(
  id: string,
  title: string,
  artist: string,
  durationSeconds = 210,
  source: ParsedMusicTrack['source'] = 'youtube_music'
): ParsedMusicTrack {
  return {
    id: `ytm_${id}`,
    youtubeId: id,
    title,
    artist,
    album: 'Test Album',
    duration: `${Math.floor(durationSeconds / 60)}:${String(durationSeconds % 60).padStart(2, '0')}`,
    durationSeconds,
    thumbnailUrl: `https://i.ytimg.com/vi/${id}/hqdefault.jpg`,
    source,
  };
}

function makeYtmSearchResponse(items: Array<{ videoId: string; title: string; subtitle: string }>) {
  return new Response(
    JSON.stringify({
      contents: {
        tabbedSearchResultsRenderer: {
          tabs: [
            {
              tabRenderer: {
                content: {
                  sectionListRenderer: {
                    contents: [
                      {
                        musicShelfRenderer: {
                          contents: items.map((it) => ({
                            musicResponsiveListItemRenderer: {
                              playlistItemData: { videoId: it.videoId },
                              flexColumns: [
                                {
                                  musicResponsiveListItemFlexColumnRenderer: {
                                    text: { runs: [{ text: it.title }] },
                                  },
                                },
                                {
                                  musicResponsiveListItemFlexColumnRenderer: {
                                    text: { runs: [{ text: it.subtitle }] },
                                  },
                                },
                              ],
                              thumbnail: {
                                musicThumbnailRenderer: {
                                  thumbnail: {
                                    thumbnails: [
                                      { url: `https://i.ytimg.com/vi/${it.videoId}/hqdefault.jpg` },
                                    ],
                                  },
                                },
                              },
                            },
                          })),
                        },
                      },
                    ],
                  },
                },
              },
            },
          ],
        },
      },
    }),
    { status: 200, headers: { 'Content-Type': 'application/json' } }
  );
}

function makeSpotifyEmbedHtml(
  playlistName: string,
  tracks: Array<{ id: string; title: string; subtitle: string; durationMs: number }>
): string {
  const nextData = {
    props: {
      pageProps: {
        state: {
          data: {
            entity: {
              name: playlistName,
              visualIdentity: {
                image: [{ url: 'https://image-cdn-ak.spotifycdn.com/image/testcover' }],
              },
              trackList: tracks.map((t) => ({
                uri: `spotify:track:${t.id}`,
                uid: t.id,
                title: t.title,
                subtitle: t.subtitle,
                duration: t.durationMs,
              })),
            },
          },
        },
      },
    },
  };
  return `<!DOCTYPE html><html><head><script id="__NEXT_DATA__" type="application/json">${JSON.stringify(
    nextData
  )}</script></head><body></body></html>`;
}

describe('search mode & suggestion optimization helpers', () => {
  it('normalizes search modes and suggestion sources safely', () => {
    assert.equal(normalizeSearchMode(undefined), 'songs');
    assert.equal(normalizeSearchMode('songs'), 'songs');
    assert.equal(normalizeSearchMode('invalid'), 'songs');
    assert.equal(normalizeSearchMode('youtube'), 'youtube');
    assert.equal(normalizeSearchMode('VIDEOS'), 'youtube');
    assert.equal(normalizeSearchMode('all'), 'youtube');

    assert.equal(normalizeSuggestionSource(undefined), 'auto');
    assert.equal(normalizeSuggestionSource('spotify'), 'spotify');
    assert.equal(normalizeSuggestionSource('ytm'), 'ytm');
    assert.equal(normalizeSuggestionSource('youtube_music'), 'ytm');
  });

  it('filters non-music junk, shorts/reels/trending clips (<90s), and long clips (>12m) in songs mode', () => {
    assert.equal(isLikelyMusicSongTrack(makeTrack('1', 'Kesariya', 'Arijit Singh', 268)), true);
    assert.equal(isLikelyMusicSongTrack(makeTrack('1b', 'Short Full Song', 'Artist', 90)), true);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2', 'Kesariya Hook', 'Arijit Singh', 28)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2b', 'Wakhra Swag (Trending Version)', 'Navv Inder', 60)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2c', 'Wakhra Swag (Trending Version)', 'Navv Inder', 180)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2d', 'Song Clip', 'Artist', 75)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2e', 'Hit Song (Reels Version)', 'Artist', 120)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2f', 'Hit Song (Short Version)', 'Artist', 150)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2g', 'Hit Song 60 Sec', 'Artist', 120)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('2h', 'Hit Song Snippet', 'Artist', 110)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('3', 'Full Jukebox Non Stop', 'Various', 2400)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('4', 'Arijit Singh Full Podcast Episode', 'Host', 300)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('5', 'Song Reaction Video', 'Reactor', 240)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('6', 'Viral Clip #shorts', 'Creator', 60)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('7', 'New Movie Official Trailer', 'Studio', 180)), false);
    assert.equal(isLikelyMusicSongTrack(makeTrack('8', 'Romantic WhatsApp Status', 'Editz', 60)), false);
  });

  it('normalizes title + primary artist for deduplication', () => {
    assert.equal(extractPrimaryArtist('Arijit Singh, Pritam & Amitabh'), 'arijit singh');
    assert.equal(extractPrimaryArtist('The Weeknd feat. Daft Punk'), 'the weeknd');
    assert.equal(extractPrimaryArtist('Sachin-Jigar ft. Ed Sheeran'), 'sachin-jigar');

    const a = normalizeSuggestionKey('Kesariya (Official Video) [From "Brahmastra"]', 'Arijit Singh, Pritam');
    const b = normalizeSuggestionKey('Kesariya - Lyric Video', 'Arijit Singh & Amitabh');
    assert.equal(a.signature, b.signature);
    assert.equal(a.primaryArtist, 'arijit singh');
    assert.equal(a.normalizedTitle, 'kesariya');
  });

  it('deduplicates, removes excluded/junk tracks, and prevents single-artist runs', () => {
    const raw: ParsedMusicTrack[] = [
      makeTrack('played1', 'Already Played', 'Artist A', 210),
      makeTrack('short1', 'Short Teaser', 'Artist B', 25),
      makeTrack('long1', '1 Hour Mix', 'Artist C', 3600),
      makeTrack('junk1', 'Behind The Scenes Vlog', 'Artist D', 240),
      makeTrack('a1', 'Song One (Official Audio)', 'Artist A', 200),
      makeTrack('a1_dup', 'Song One (Lyric Video)', 'Artist A, Guest', 205),
      makeTrack('a2', 'Song Two', 'Artist A', 210),
      makeTrack('a3', 'Song Three', 'Artist A', 220),
      makeTrack('a4', 'Song Four', 'Artist A', 215),
      makeTrack('a5', 'Song Five', 'Artist A', 230),
      makeTrack('a6', 'Song Six', 'Artist A', 205),
      makeTrack('b1', 'Beta One', 'Artist B', 195),
      makeTrack('c1', 'Gamma One', 'Artist C', 240),
      makeTrack('d1', 'Delta One', 'Artist D', 225),
      makeTrack('e1', 'Epsilon One', 'Artist E', 210),
      makeTrack('f1', 'Zeta One', 'Artist F', 200),
    ];

    const optimized = optimizeSuggestionTracks(raw, {
      excludeIds: ['played1'],
      targetCount: 12,
    });

    const ids = optimized.map((t) => t.youtubeId);
    assert.equal(ids.includes('played1'), false);
    assert.equal(ids.includes('short1'), false);
    assert.equal(ids.includes('long1'), false);
    assert.equal(ids.includes('junk1'), false);
    assert.equal(ids.includes('a1_dup'), false);

    // Check no consecutive repeats when diverse artists exist
    for (let i = 1; i < optimized.length; i++) {
      assert.notEqual(
        extractPrimaryArtist(optimized[i].artist),
        extractPrimaryArtist(optimized[i - 1].artist),
        `expected artist diversity at index ${i}`
      );
    }

    // Check no artist exceeds max cap
    const artistACount = optimized.filter((t) => extractPrimaryArtist(t.artist) === 'artist a').length;
    assert.ok(artistACount <= 3, `expected Artist A <= 3, got ${artistACount}`);

    // Also test diversifySuggestionsByArtist directly with 6 consecutive same-artist entries
    const direct = diversifySuggestionsByArtist([
      makeTrack('x1', 'X1', 'Solo', 200),
      makeTrack('x2', 'X2', 'Solo', 200),
      makeTrack('x3', 'X3', 'Solo', 200),
      makeTrack('x4', 'X4', 'Solo', 200),
      makeTrack('x5', 'X5', 'Solo', 200),
      makeTrack('x6', 'X6', 'Solo', 200),
      makeTrack('y1', 'Y1', 'Other', 200),
      makeTrack('z1', 'Z1', 'Third', 200),
    ]);
    assert.notEqual(direct[0].artist, direct[1].artist);
    assert.ok(direct.filter((t) => t.artist === 'Solo').length <= 3);
  });

  it('excludes seed artist when tuner=discover', () => {
    const raw = [
      makeTrack('a1', 'Same Artist Song', 'Arijit Singh', 210),
      makeTrack('b1', 'Different Artist Song', 'Mohit Chauhan', 215),
    ];
    const optimized = optimizeSuggestionTracks(raw, {
      seedArtist: 'Arijit Singh',
      tuner: 'discover',
    });
    assert.deepEqual(
      optimized.map((t) => t.youtubeId),
      ['b1']
    );
  });
});

describe('searchYouTubeMusic mode switching', () => {
  it('uses songs filter params and drops non-music entries in songs mode', async () => {
    let capturedBody: any = null;
    let capturedUrl = '';
    globalThis.fetch = async (input: any, init?: any) => {
      capturedUrl = String(input);
      capturedBody = init?.body ? JSON.parse(String(init.body)) : null;
      return makeYtmSearchResponse([
        { videoId: 'song1111111', title: 'Tum Hi Ho', subtitle: 'Song • Arijit Singh • Aashiqui 2 • 4:22' },
        { videoId: 'pod22222222', title: 'Music Podcast Episode 5', subtitle: 'Video • Host • 45:10' },
        { videoId: 'sht33333333', title: 'Quick Hook', subtitle: 'Video • Singer • 0:29' },
      ]);
    };

    const items = await searchYouTubeMusic('Tum Hi Ho', 10, 'songs');
    assert.match(capturedUrl, /music\.youtube\.com\/youtubei\/v1\/search/);
    assert.equal(capturedBody.params, 'EgWKAQIIAWoMEAMQBBAJEAoQBRAV');
    assert.deepEqual(
      items.map((i) => i.youtubeId),
      ['song1111111']
    );
    assert.equal(items[0].source, 'youtube_music');
  });

  it('searches broad YouTube videos without songs-only restriction in youtube mode', async () => {
    const calledUrls: string[] = [];
    globalThis.fetch = async (input: any) => {
      const url = String(input);
      calledUrls.push(url);
      if (url.includes('www.youtube.com/youtubei/v1/search')) {
        return new Response(
          JSON.stringify({
            contents: {
              twoColumnSearchResultsRenderer: {
                primaryContents: {
                  sectionListRenderer: {
                    contents: [
                      {
                        itemSectionRenderer: {
                          contents: [
                            {
                              videoRenderer: {
                                videoId: 'live1111111',
                                title: { runs: [{ text: 'Kesariya Live Concert Arena 4K' }] },
                                ownerText: { runs: [{ text: 'Live Concerts' }] },
                                lengthText: { simpleText: '14:30' },
                                thumbnail: {
                                  thumbnails: [{ url: 'https://i.ytimg.com/vi/live1111111/hqdefault.jpg' }],
                                },
                              },
                            },
                            {
                              videoRenderer: {
                                videoId: 'cov22222222',
                                title: { runs: [{ text: 'Kesariya Acoustic Cover' }] },
                                ownerText: { runs: [{ text: 'Indie Singer' }] },
                                lengthText: { simpleText: '3:55' },
                                thumbnail: {
                                  thumbnails: [{ url: 'https://i.ytimg.com/vi/cov22222222/hqdefault.jpg' }],
                                },
                              },
                            },
                            {
                              videoRenderer: {
                                videoId: 'shortskip01',
                                title: { runs: [{ text: 'Ignored Short' }] },
                                navigationEndpoint: {
                                  commandMetadata: { webCommandMetadata: { url: '/shorts/shortskip01' } },
                                },
                              },
                            },
                          ],
                        },
                      },
                    ],
                  },
                },
              },
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } }
        );
      }
      throw new Error(`Unexpected fetch: ${url}`);
    };

    const items = await searchYouTubeMusic('Kesariya live cover', 10, 'youtube');
    assert.ok(calledUrls.some((u) => u.includes('www.youtube.com/youtubei/v1/search')));
    assert.deepEqual(
      items.map((i) => i.youtubeId),
      ['live1111111', 'cov22222222']
    );
    assert.equal(items[0].source, 'youtube_video');
    assert.equal(items[0].durationSeconds, 870);
  });
});

describe('Spotify suggestions adapter & worker routes', () => {
  it('selects context-relevant Spotify editorial playlists and detects API credentials', () => {
    assert.equal(isSpotifyApiConfigured({}), false);
    assert.equal(isSpotifyApiConfigured({ clientId: 'id-only' }), false);
    assert.equal(isSpotifyApiConfigured({ clientId: 'cid', clientSecret: 'csec' }), true);

    const hindi = selectSpotifyEditorialPlaylists({ artist: 'Arijit Singh', vibe: 'Hindi' });
    assert.equal(hindi[0].label, 'Hot Hits Hindi');

    const chill = selectSpotifyEditorialPlaylists({ vibe: 'chill lofi' });
    assert.equal(chill[0].label, 'Chill Hits');
  });

  it('uses official Spotify Web API when env credentials are provided', async () => {
    globalThis.fetch = async (input: any) => {
      const url = String(input);
      if (url.includes('accounts.spotify.com/api/token')) {
        return new Response(JSON.stringify({ access_token: 'fake-token', expires_in: 3600 }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        });
      }
      if (url.includes('api.spotify.com/v1/search')) {
        return new Response(
          JSON.stringify({
            tracks: {
              items: [
                {
                  id: 'spApi1',
                  name: 'Blinding Lights',
                  uri: 'spotify:track:spApi1',
                  duration_ms: 200040,
                  external_urls: { spotify: 'https://open.spotify.com/track/spApi1' },
                  artists: [{ name: 'The Weeknd' }],
                  album: { name: 'After Hours', images: [{ url: 'https://i.scdn.co/image/cover1' }] },
                },
                {
                  id: 'spApi2',
                  name: 'Levitating',
                  uri: 'spotify:track:spApi2',
                  duration_ms: 203000,
                  external_urls: { spotify: 'https://open.spotify.com/track/spApi2' },
                  artists: [{ name: 'Dua Lipa' }],
                  album: { name: 'Future Nostalgia', images: [{ url: 'https://i.scdn.co/image/cover2' }] },
                },
              ],
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } }
        );
      }
      if (url.includes('music.youtube.com/youtubei/v1/search')) {
        return makeYtmSearchResponse([
          { videoId: 'ytMatch1111', title: 'Blinding Lights', subtitle: 'Song • The Weeknd • 3:20' },
        ]);
      }
      throw new Error(`Unexpected fetch: ${url}`);
    };

    const res = await fetchSpotifySuggestions({
      q: 'pop hits',
      targetCount: 4,
      resolvePlayableCount: 2,
      spotifyEnv: { clientId: 'test-client-id', clientSecret: 'test-client-secret' },
    });

    assert.equal(res.spotifyConfigured, true);
    assert.equal(res.spotifyMode, 'api');
    assert.equal(res.tracks.length, 2);
    assert.equal(res.tracks[0].source, 'spotify_api');
    assert.equal(res.tracks[0].isSpotify, true);
    assert.equal(res.tracks[0].youtubeId, 'ytMatch1111');
  });

  it('uses public Spotify embed playlists honestly when API credentials are absent', async () => {
    globalThis.fetch = async (input: any) => {
      const url = String(input);
      if (url.includes('open.spotify.com/embed/playlist/')) {
        return new Response(
          makeSpotifyEmbedHtml('Hot Hits Hindi Test', [
            { id: 'spEmb1', title: 'Chaleya', subtitle: 'Anirudh Ravichander, Arijit Singh', durationMs: 200000 },
            { id: 'spEmb2', title: 'O Maahi', subtitle: 'Pritam, Arijit Singh', durationMs: 233000 },
            { id: 'spEmb3', title: 'Short Clip', subtitle: 'Artist Z', durationMs: 20000 },
          ]),
          { status: 200, headers: { 'Content-Type': 'text/html' } }
        );
      }
      if (url.includes('music.youtube.com/youtubei/v1/search')) {
        return makeYtmSearchResponse([
          { videoId: 'ytEmb111111', title: 'Chaleya', subtitle: 'Song • Anirudh Ravichander • 3:20' },
        ]);
      }
      throw new Error(`Unexpected fetch: ${url}`);
    };

    const bundle = await fetchSuggestionsBundle({
      q: 'hindi bollywood hits',
      source: 'spotify',
      limit: 6,
      spotifyEnv: {},
    });

    assert.equal(bundle.spotifyConfigured, false);
    assert.equal(bundle.spotifyMode, 'public_embed');
    assert.equal(bundle.resolvedSource, 'spotify_embed');
    assert.equal(bundle.spotifyTracks.length, 2);
    assert.equal(bundle.spotifyTracks[0].source, 'spotify_embed');
    assert.equal(bundle.spotifyTracks[0].isSpotify, true);
    assert.ok(bundle.spotifyTracks.every((t) => t.title !== 'Short Clip'));
  });

  it('falls back honestly to youtube_music without fake Spotify labels when Spotify fails', async () => {
    globalThis.fetch = async (input: any) => {
      const url = String(input);
      if (url.includes('open.spotify.com/embed/playlist/')) {
        return new Response('Service Unavailable', { status: 503 });
      }
      if (url.includes('music.youtube.com/youtubei/v1/search')) {
        return makeYtmSearchResponse([
          { videoId: 'ytFall11111', title: 'Fallback Song 1', subtitle: 'Song • Artist Alpha • 3:40' },
          { videoId: 'ytFall22222', title: 'Fallback Song 2', subtitle: 'Song • Artist Beta • 3:15' },
        ]);
      }
      if (url.includes('music.youtube.com/youtubei/v1/visitor_id')) {
        return new Response(JSON.stringify({ responseContext: { visitorData: 'vd_test' } }), { status: 200 });
      }
      throw new Error(`Unexpected fetch: ${url}`);
    };

    const bundle = await fetchSuggestionsBundle({
      q: 'retro disco classics',
      source: 'spotify',
      limit: 6,
      spotifyEnv: {},
    });

    assert.equal(bundle.spotifyMode, 'none');
    assert.equal(bundle.resolvedSource, 'youtube_music');
    assert.equal(bundle.spotifyTracks.length, 0);
    assert.ok(bundle.tracks.length >= 2);
    assert.ok(bundle.tracks.every((t) => t.source === 'youtube_music' && !t.isSpotify));
  });

  it('handles worker /api/search?mode=youtube and /api/suggestions routes cleanly', async () => {
    globalThis.fetch = async (input: any) => {
      const url = String(input);
      if (url.includes('www.youtube.com/youtubei/v1/search')) {
        return new Response(
          JSON.stringify({
            videoRenderer: {
              videoId: 'wrkVid11111',
              title: { runs: [{ text: 'Live Acoustic Session' }] },
              ownerText: { runs: [{ text: 'Studio Live' }] },
              lengthText: { simpleText: '6:12' },
              thumbnail: { thumbnails: [{ url: 'https://i.ytimg.com/vi/wrkVid11111/hqdefault.jpg' }] },
            },
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } }
        );
      }
      if (url.includes('open.spotify.com/embed/playlist/')) {
        return new Response(
          makeSpotifyEmbedHtml('Today’s Top Hits', [
            { id: 'wrkSp1', title: 'Track One', subtitle: 'Artist One', durationMs: 210000 },
            { id: 'wrkSp2', title: 'Track Two', subtitle: 'Artist Two', durationMs: 195000 },
          ]),
          { status: 200, headers: { 'Content-Type': 'text/html' } }
        );
      }
      if (url.includes('music.youtube.com/youtubei/v1/search')) {
        return makeYtmSearchResponse([
          { videoId: 'wrkYtm11111', title: 'Track One', subtitle: 'Song • Artist One • 3:30' },
        ]);
      }
      return new Response('{}', { status: 200 });
    };

    const searchRes = await worker.fetch(
      new Request('https://example.workers.dev/api/search?q=acoustic&mode=youtube'),
      {}
    );
    assert.equal(searchRes.status, 200);
    const searchJson = (await searchRes.json()) as any;
    assert.equal(searchJson.mode, 'youtube');
    assert.equal(searchJson.items[0].source, 'youtube_video');

    const sugRes = await worker.fetch(
      new Request('https://example.workers.dev/api/suggestions?source=ytm&q=chill&exclude=wrkYtm11111'),
      {}
    );
    assert.equal(sugRes.status, 200);
    const sugJson = (await sugRes.json()) as any;
    assert.equal(sugJson.source, 'ytm');
    assert.equal(sugJson.spotifyMode, 'none');
    assert.deepEqual(sugJson.spotifyTracks, []);
    assert.ok(Array.isArray(sugJson.tracks));
    assert.ok(sugJson.tracks.every((t: any) => t.youtubeId !== 'wrkYtm11111'));
  });
});
