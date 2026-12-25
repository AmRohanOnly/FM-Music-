import { apiUrl, isApiOriginUrl } from './apiBase';
import { Track } from '../data/musicCatalog';
import { musicNetworkClient, StreamFormatInfo } from './musicNetworkClient';
import { getOfflineAudioPlaybackUrl } from './offlineAudioStore';
import {
  getSponsorBlockEnabled,
  isTrackBlocked,
  loadPlayerCustomization,
  loadLikedTracks,
  loadResumePositions,
  PlayerCustomization,
  RadioTunerMode,
  recordTrackPlayInStore,
  saveResumePosition,
} from './libraryStore';
import {
  fetchSponsorSkipSegments,
  findActiveSkipTarget,
  SponsorSkipSegment,
} from './sponsorBlock';
import { webAudioEqualizer, EqualizerConfig } from './webAudioEqualizer';

declare global {
  interface Window {
    YT: any;
    onYouTubeIframeAPIReady: (() => void) | undefined;
  }
}

export type ShuffleMode = 'off' | 'standard' | 'smart';

export interface SkipRecord {
  count: number;
  lastSkippedAt: number;
}

export interface SmartShuffleContext {
  favoriteTrackIds: Set<string>;
  recentlySkipped: Map<string, SkipRecord>;
  recentHistory: string[];
  now?: number;
}

/**
 * Computes a weighted selection score for Smart Shuffle:
 * - Favorites receive a strong positive boost (3.2x)
 * - Recently skipped tracks receive an exponential penalty (0.22^count, recovering over 30m)
 * - Very recently played tracks receive a cooldown penalty (0.2x) to keep variety high
 */
export function computeSmartTrackWeight(
  trackId: string,
  ctx: SmartShuffleContext
): number {
  const now = ctx.now ?? Date.now();
  let weight = 1.0;

  if (ctx.favoriteTrackIds.has(trackId)) {
    weight *= 3.2;
  }

  const skipInfo = ctx.recentlySkipped.get(trackId);
  if (skipInfo && skipInfo.count > 0) {
    const elapsedMinutes = Math.max(0, (now - skipInfo.lastSkippedAt) / 60_000);
    // Skip penalty is strongest within 30 minutes and recovers smoothly afterwards
    const recencyFactor = Math.max(0, 1 - elapsedMinutes / 30);
    const rawPenalty = Math.pow(0.22, Math.min(skipInfo.count, 3));
    const effectiveMultiplier = 1 - recencyFactor * (1 - rawPenalty);
    weight *= effectiveMultiplier;
  }

  const recentLen = ctx.recentHistory.length;
  if (recentLen > 0) {
    const idx = ctx.recentHistory.lastIndexOf(trackId);
    if (idx !== -1 && recentLen - idx <= 3) {
      weight *= 0.2;
    }
  }

  return Math.max(0.03, weight);
}

/**
 * Picks a candidate track index using weighted roulette-wheel selection.
 */
export function pickSmartShuffleCandidate(
  queue: Track[],
  currentTrackId: string | undefined,
  ctx: SmartShuffleContext,
  rng: () => number = Math.random
): number {
  if (queue.length === 0) return -1;
  if (queue.length === 1) return 0;

  const candidates: Array<{ index: number; weight: number }> = [];
  for (let i = 0; i < queue.length; i++) {
    const track = queue[i];
    if (track.id === currentTrackId) continue;
    candidates.push({
      index: i,
      weight: computeSmartTrackWeight(track.id, ctx),
    });
  }

  if (candidates.length === 0) return 0;

  const totalWeight = candidates.reduce((sum, c) => sum + c.weight, 0);
  let target = rng() * totalWeight;
  for (const candidate of candidates) {
    target -= candidate.weight;
    if (target <= 0) {
      return candidate.index;
    }
  }
  return candidates[candidates.length - 1].index;
}

/**
 * Formats raw MIME/codec strings (e.g. 'audio/webm; codecs="opus"', 'audio/mp4; codecs="mp4a.40.2"')
 * and bitrate in bps into a concise, transparent audio quality label (e.g. '160 kbps · Opus').
 */
export function formatAudioQualityLabel(
  mimeType?: string,
  bitrate?: number,
  fallbackLabel = 'Adaptive Stream'
): string {
  const kbps = typeof bitrate === 'number' && bitrate > 0 ? Math.round(bitrate / 1000) : null;
  let codec = '';

  if (typeof mimeType === 'string' && mimeType.trim()) {
    const lower = mimeType.toLowerCase();
    if (lower.includes('opus')) {
      codec = 'Opus';
    } else if (lower.includes('mp4a') || lower.includes('aac')) {
      codec = 'AAC';
    } else if (lower.includes('flac')) {
      codec = 'FLAC';
    } else if (lower.includes('mpeg') || lower.includes('mp3')) {
      codec = 'MP3';
    } else if (lower.includes('vorbis')) {
      codec = 'Vorbis';
    } else if (lower.includes('webm')) {
      codec = 'WebM Audio';
    } else if (lower.includes('mp4')) {
      codec = 'M4A / AAC';
    } else {
      const sub = lower.split(';')[0]?.split('/')[1]?.trim();
      if (sub) codec = sub.toUpperCase();
    }
  }

  if (kbps && codec) return `${kbps} kbps · ${codec}`;
  if (kbps) return `${kbps} kbps`;
  if (codec) return codec;
  return fallbackLabel;
}

export interface InAppPlayerState {
  currentTrack: Track | null;
  queue: Track[];
  queueIndex: number;
  suggestedTracks: Track[];
  isLoadingSuggestions: boolean;
  autoplayEnabled: boolean;
  errorMessage: string | null;
  isPlaying: boolean;
  isBuffering: boolean;
  currentTime: number;
  duration: number;
  volume: number;
  isMuted: boolean;
  isRadioActive: boolean;
  radioTuner: RadioTunerMode;
  isShuffle: boolean;
  shuffleMode: ShuffleMode;
  skippedTrackCount: number;
  repeatMode: 'off' | 'all' | 'one';
  crossfadeSeconds: number;
  isCrossfading: boolean;
  playbackRate: number;
  sleepTimerEndAt: number | null;
  sleepTimerRemainingSec: number | null;
  sleepAtTrackEnd: boolean;
  streamEngine: 'local_audio' | 'youtube_iframe';
  streamSource?: string;
  streamBitrate?: number;
  streamMimeType?: string;
  isSignedStream: boolean;
  extractedStreamUrl?: string;
  isReconnecting?: boolean;
  interruptedPositionSec?: number;
}

type PlayerStateListener = (state: InAppPlayerState) => void;

const MIN_RECOMMENDED_FULL_SONG_SEC = 90;
const SHORT_CLIP_RECOMMENDATION_TITLE_RE =
  /(?:\b(?:short\s+(?:clip|version|edit)|trending\s+(?:version|edit|reel|clip|audio)|reels?\s+(?:version|edit|audio|song|clip)|(?:insta(?:gram)?|tiktok|shorts?)\s+(?:version|edit|reel|clip)|status\s+(?:video|version)|whatsapp\s+status|dialogue\s+status|(?:15|30|45|60)\s*s(?:ec(?:onds?)?)?|ringtone|snippet|teaser|trailer|(?:song|audio|official)\s+promo|promo\s+(?:version|cut|teaser|video))\b|#shorts\b|\byt\s*shorts\b)/i;

function isFullSongRecommendation(track: Track | null | undefined): boolean {
  if (!track || !track.title) return false;
  if (SHORT_CLIP_RECOMMENDATION_TITLE_RE.test(track.title)) return false;
  const dur = Number(track.duration);
  if (Number.isFinite(dur) && dur > 0 && dur < MIN_RECOMMENDED_FULL_SONG_SEC) return false;
  return true;
}

class InAppPlayerManager {
  private ytPlayer: any = null;
  private ytReady = false;
  private pendingYouTubeTrack: { track: Track; startSeconds: number } | null = null;
  private failedVideoIds = new Set<string>();
  private audioFallback: HTMLAudioElement | null = null;
  private currentMode: 'youtube' | 'audio' = 'youtube';
  private containerId = 'fm-yt-hidden-player';
  private listeners = new Set<PlayerStateListener>();
  private progressInterval: any = null;
  private sleepInterval: any = null;
  private fadeInterval: any = null;
  private outgoingCrossfadeAudio: HTMLAudioElement | null = null;
  private outgoingCrossfadeInterval: any = null;
  private activeExtractionRequestId = 0;
  private crossfadeTriggeredForTrackId: string | null = null;
  private prefetchedTrackId: string | null = null;
  private preselectedNextTrack: { forTrackId: string; track: Track } | null = null;
  private favoriteTrackIds = new Set<string>();
  private recentlySkipped = new Map<string, SkipRecord>();
  private recentHistory: string[] = [];
  private smartShufflePreferred = true;
  private adFreeOnly = true;
  private pendingFallbackProxyUrl: string | null = null;
  private failedSourcesForTrack = new Set<string>();
  private streamRecoveryCount = 0;
  private isRecoveringStream = false;
  private isSeeking = false;
  private seekDebounceTimeout: any = null;
  private seekGeneration = 0;
  private radioRequestId = 0;
  private endedAutoplayRequestId = 0;
  private ytApiRequested = false;
  private unshuffledQueue: Track[] | null = null;
  private lifecycleCleanup: (() => void) | null = null;
  private lastKnownActiveTimeSec = 0;
  private lastKnownActiveTrackId: string | null = null;
  private lastActiveWasPlaying = false;
  private pendingNetworkResume: {
    track: Track;
    queue: Track[];
    resumeSec: number;
    wasPlaying: boolean;
  } | null = null;
  private networkResumeTimer: any = null;
  private autoRetryTimer: any = null;
  private autoRetryAttempt = 0;
  private preloadNextAudio: HTMLAudioElement | null = null;
  private preloadedNextUrl = '';
  private currentLoudnessGain = 1;
  private loudnessNormEnabled = true;
  private sponsorSegments: SponsorSkipSegment[] = [];
  private sponsorSegmentsVideoId = '';
  private lastSponsorSkipAt = 0;
  private pendingSeekAttempts = 0;
  private audioLoadSeq = 0;
  private awaitingSrcAssignment = false;
  private awaitingMetadataLoadSeq = 0;

  private state: InAppPlayerState = {
    currentTrack: null,
    queue: [],
    queueIndex: -1,
    suggestedTracks: [],
    isLoadingSuggestions: false,
    autoplayEnabled: true,
    errorMessage: null,
    isPlaying: false,
    isBuffering: false,
    currentTime: 0,
    duration: 0,
    volume: 80,
    isMuted: false,
    isRadioActive: false,
    radioTuner: 'all',
    isShuffle: false,
    shuffleMode: 'off',
    skippedTrackCount: 0,
    repeatMode: 'off',
    crossfadeSeconds: 4,
    isCrossfading: false,
    playbackRate: 1,
    sleepTimerEndAt: null,
    sleepTimerRemainingSec: null,
    sleepAtTrackEnd: false,
    streamEngine: 'local_audio',
    streamSource: undefined,
    streamBitrate: undefined,
    streamMimeType: undefined,
    isSignedStream: false,
    extractedStreamUrl: undefined,
    isReconnecting: false,
    interruptedPositionSec: undefined,
  };

  private historyListeners = new Set<() => void>();
  private resumeListeners = new Set<() => void>();
  private progressListeners = new Set<(currentTime: number, duration: number) => void>();
  private lastProgressEmitAt = 0;
  private lastResumeSaveAt = 0;
  private pendingInitialSeekSec = 0;
  private suggestionsRequestId = 0;

  constructor() {
    if (typeof window !== 'undefined') {
      const savedCustom = loadPlayerCustomization();
      this.state.crossfadeSeconds = savedCustom.crossfadeSeconds;
      this.state.playbackRate = savedCustom.playbackRate;
      this.smartShufflePreferred = savedCustom.smartShuffleEnabled;
      this.adFreeOnly = savedCustom.adFreeOnly;
      webAudioEqualizer.setLoudnessNormalization(savedCustom.loudnessNormalization);
      try {
        const rawVol = localStorage.getItem('fm_player_volume_v1');
        if (rawVol !== null) {
          const savedVol = Number(rawVol);
          if (Number.isFinite(savedVol) && savedVol >= 0 && savedVol <= 100) {
            this.state.volume = Math.round(savedVol);
          }
        }
        this.state.isMuted = localStorage.getItem('fm_player_muted_v1') === '1';
      } catch {}
      this.favoriteTrackIds = new Set(loadLikedTracks().map((t) => t.id));
      webAudioEqualizer.applyConfig(savedCustom.equalizer);
      this.initAudioFallback();
      if (!this.adFreeOnly) {
        this.initYouTubeApi();
      }
      this.initMediaSessionHandlers();
      this.startProgressTracker();
      this.startSleepTimerLoop();
      let prevVol = this.state.volume;
      let prevMuted = this.state.isMuted;
      this.listeners.add((s) => {
        if (s.volume !== prevVol || s.isMuted !== prevMuted) {
          prevVol = s.volume;
          prevMuted = s.isMuted;
          this.persistVolumeState(s.volume, s.isMuted);
        }
      });

      const onFlush = () => {
        this.flushPersistence();
      };
      const onVisibilityChange = () => {
        if (typeof document !== 'undefined' && document.visibilityState === 'hidden') {
          this.flushPersistence();
        }
      };
      const onCustomizationUpdated = (e: Event) => {
        const detail = (e as CustomEvent<PlayerCustomization>)?.detail;
        this.applyCustomizationSync(detail || loadPlayerCustomization());
      };
      const onStorage = (e: StorageEvent) => {
        if (e.key === 'fm_player_customization') {
          this.applyCustomizationSync(loadPlayerCustomization());
        } else if (e.key === 'fm_liked_tracks') {
          this.favoriteTrackIds = new Set(loadLikedTracks().map((t) => t.id));
        }
      };

      const onOffline = () => {
        const track = this.state.currentTrack;
        if (!track || this.isLocalOrOfflineTrack(track)) return;
        const resumeSec = this.getPreservedTrackPositionSec(track.id, this.audioFallback);
        this.lastKnownActiveTrackId = track.id;
        this.lastKnownActiveTimeSec = resumeSec;
        this.persistCurrentTrackResume(true);
        // Do not tear down or mark error while buffered audio is still actively playing smoothly.
        if (this.isAudioActivelyPlayingFromBuffer()) {
          return;
        }
        if (this.state.isPlaying || this.state.isBuffering || this.lastActiveWasPlaying) {
          this.markConnectionLostWaiting(track, resumeSec);
        }
      };
      const onOnline = () => {
        this.scheduleNetworkResume();
      };

      window.addEventListener('pagehide', onFlush);
      window.addEventListener('beforeunload', onFlush);
      window.addEventListener('fm:before-update-restart', onFlush);
      window.addEventListener('fm:customization-updated', onCustomizationUpdated);
      window.addEventListener('storage', onStorage);
      window.addEventListener('offline', onOffline);
      window.addEventListener('online', onOnline);
      if (typeof document !== 'undefined') {
        document.addEventListener('visibilitychange', onVisibilityChange);
      }

      this.lifecycleCleanup = () => {
        window.removeEventListener('pagehide', onFlush);
        window.removeEventListener('beforeunload', onFlush);
        window.removeEventListener('fm:before-update-restart', onFlush);
        window.removeEventListener('fm:customization-updated', onCustomizationUpdated);
        window.removeEventListener('storage', onStorage);
        window.removeEventListener('offline', onOffline);
        window.removeEventListener('online', onOnline);
        if (typeof document !== 'undefined') {
          document.removeEventListener('visibilitychange', onVisibilityChange);
        }
      };
    }
  }

  private persistVolumeState(volume: number, isMuted: boolean) {
    try {
      localStorage.setItem('fm_player_volume_v1', String(volume));
      localStorage.setItem('fm_player_muted_v1', isMuted ? '1' : '0');
    } catch {}
  }

  private applyCustomizationSync(custom: PlayerCustomization) {
    this.setCrossfadeSeconds(custom.crossfadeSeconds);
    this.setPlaybackRate(custom.playbackRate);
    this.setSmartShufflePreferred(custom.smartShuffleEnabled);
    this.setAdFreeOnly(custom.adFreeOnly);
    this.setLoudnessNormalization(custom.loudnessNormalization);
    this.setEqualizerConfig(custom.equalizer);
  }

  public flushPersistence() {
    this.persistCurrentTrackResume(true);
    this.persistVolumeState(this.state.volume, this.state.isMuted);
  }

  private initMediaSessionHandlers() {
    if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.setActionHandler('play', () => this.resume());
      navigator.mediaSession.setActionHandler('pause', () => this.pause());
      navigator.mediaSession.setActionHandler('previoustrack', () => this.prev());
      navigator.mediaSession.setActionHandler('nexttrack', () => this.next());
      navigator.mediaSession.setActionHandler('seekto', (details) => {
        if (typeof details.seekTime === 'number') {
          this.seekTo(details.seekTime, true);
        }
      });
    } catch {
      // Ignore unsupported handler
    }
  }

  private syncOsMediaSession(track: Track) {
    if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
    try {
      const MediaMetadataCtor = (window as any).MediaMetadata;
      if (MediaMetadataCtor) {
        navigator.mediaSession.metadata = new MediaMetadataCtor({
          title: track.title,
          artist: track.artist,
          album: track.album || 'FM Music',
          artwork: track.thumbnail
            ? [
                { src: track.thumbnail, sizes: '544x544', type: 'image/jpeg' },
              ]
            : [],
        });
      }
      navigator.mediaSession.playbackState = this.state.isPlaying ? 'playing' : 'paused';
    } catch {
      // Ignore MediaSession errors
    }
  }

  public onHistoryUpdated(listener: () => void): () => void {
    this.historyListeners.add(listener);
    return () => {
      this.historyListeners.delete(listener);
    };
  }

  private isCorsSafeAudioUrl(srcUrl: string): boolean {
    if (!srcUrl) return false;
    const trimmed = srcUrl.trim();
    if (trimmed.startsWith('/') || trimmed.startsWith('blob:') || trimmed.startsWith('data:')) {
      return true;
    }
    if (typeof window === 'undefined') return false;
    try {
      const parsed = new URL(trimmed, window.location.origin);
      const host = parsed.hostname.toLowerCase();
      return (
        parsed.origin === window.location.origin ||
        isApiOriginUrl(parsed.toString()) ||
        host.endsWith('.saavncdn.com')
      );
    } catch {
      return false;
    }
  }

  private isLocalOrOfflineTrack(track: Track): boolean {
    return (
      this.state.streamSource === 'Saved Offline' ||
      Boolean(this.state.extractedStreamUrl?.startsWith('blob:')) ||
      track.id.startsWith('local_') ||
      track.id.startsWith('uploaded_')
    );
  }

  private isAudioActivelyPlayingFromBuffer(): boolean {
    const audio = this.audioFallback;
    return Boolean(
      this.currentMode === 'audio' &&
        audio &&
        audio.src &&
        !audio.error &&
        !audio.paused &&
        audio.readyState >= 3 &&
        !this.isRecoveringStream &&
        !this.state.errorMessage
    );
  }

  private clearAutoRetryTimer(resetAttempt = false) {
    if (this.autoRetryTimer) {
      clearTimeout(this.autoRetryTimer);
      this.autoRetryTimer = null;
    }
    if (resetAttempt) {
      this.autoRetryAttempt = 0;
    }
  }

  private scheduleAutoReconnect(track: Track, resumeSec: number) {
    this.clearAutoRetryTimer(false);
    const delaySteps = [2500, 4000, 6000, 10000, 15000];
    const delayMs = delaySteps[Math.min(this.autoRetryAttempt, delaySteps.length - 1)];
    this.autoRetryAttempt += 1;
    this.autoRetryTimer = setTimeout(() => {
      this.autoRetryTimer = null;
      if (this.state.currentTrack?.id !== track.id) return;
      if (!this.lastActiveWasPlaying && !this.pendingNetworkResume) return;
      if (this.isAudioActivelyPlayingFromBuffer()) {
        this.pendingNetworkResume = null;
        this.clearAutoRetryTimer(true);
        this.state.isReconnecting = false;
        this.state.isBuffering = false;
        this.state.errorMessage = null;
        this.state.interruptedPositionSec = undefined;
        this.publish();
        return;
      }
      if (typeof navigator !== 'undefined' && navigator.onLine === false) {
        // Stay in loading state and re-check gently until connectivity returns
        this.scheduleAutoReconnect(track, resumeSec);
        return;
      }
      const latestResumeSec = Math.max(
        resumeSec,
        this.getPreservedTrackPositionSec(track.id, this.audioFallback)
      );
      this.failedSourcesForTrack.clear();
      this.streamRecoveryCount = 0;
      this.isRecoveringStream = false;
      this.pendingNetworkResume = null;
      this.playTrack(track, [...this.state.queue], false, latestResumeSec, { isRecovery: true });
    }, delayMs);
    (this.autoRetryTimer as any)?.unref?.();
  }

  private markConnectionLostWaiting(track: Track, resumeSec: number) {
    const safeSec = Math.max(0, Math.floor(resumeSec));
    this.lastKnownActiveTrackId = track.id;
    this.lastKnownActiveTimeSec = safeSec;
    this.pendingNetworkResume = {
      track,
      queue: [...this.state.queue],
      resumeSec: safeSec,
      wasPlaying: true,
    };
    this.state.currentTime = safeSec;
    this.state.interruptedPositionSec = safeSec > 0 ? safeSec : undefined;
    this.state.isPlaying = false;
    this.state.isBuffering = true;
    this.state.isReconnecting = true;
    this.state.errorMessage = null;
    this.persistCurrentTrackResume(true);
    this.scheduleAutoReconnect(track, safeSec);
    this.publish();
  }

  private assignAudioSourceSafely(audio: HTMLAudioElement, srcUrl: string) {
    const loadSeq = ++this.audioLoadSeq;
    try {
      audio.pause();
      if (audio.src) {
        audio.removeAttribute('src');
        audio.load();
      }
    } catch {}
    (audio as any).__fmLoadSeq = loadSeq;
    this.awaitingSrcAssignment = false;
    this.awaitingMetadataLoadSeq = this.pendingInitialSeekSec > 2 ? loadSeq : 0;
    audio.src = srcUrl;
    audio.playbackRate = this.state.playbackRate;
  }

  private getPreservedTrackPositionSec(trackId?: string, audio?: HTMLAudioElement | null): number {
    const sameTrackPending =
      trackId && this.pendingNetworkResume?.track.id === trackId
        ? this.pendingNetworkResume.resumeSec
        : 0;
    const sameTrackLast =
      trackId && this.lastKnownActiveTrackId === trackId ? this.lastKnownActiveTimeSec : 0;
    const sameTrackState =
      trackId && this.state.currentTrack?.id === trackId ? this.state.currentTime : 0;
    const sameTrackInterrupted =
      trackId && this.state.currentTrack?.id === trackId ? this.state.interruptedPositionSec || 0 : 0;
    const rawAudioCur = audio && !Number.isNaN(audio.currentTime) ? audio.currentTime : 0;
    return Math.max(
      0,
      Math.floor(Math.max(sameTrackPending, sameTrackLast, sameTrackState, sameTrackInterrupted, rawAudioCur, 0))
    );
  }

  private scheduleNetworkResume() {
    if (this.networkResumeTimer) {
      clearTimeout(this.networkResumeTimer);
      this.networkResumeTimer = null;
    }
    this.networkResumeTimer = setTimeout(() => {
      this.networkResumeTimer = null;
      if (typeof navigator !== 'undefined' && navigator.onLine === false) return;
      if (this.isAudioActivelyPlayingFromBuffer()) {
        this.pendingNetworkResume = null;
        this.state.isReconnecting = false;
        this.state.interruptedPositionSec = undefined;
        this.publish();
        return;
      }
      let pending = this.pendingNetworkResume;
      if (
        !pending &&
        this.state.currentTrack &&
        ((this.state.errorMessage && this.state.errorMessage !== 'Tap Play to start audio.') ||
          this.audioFallback?.error ||
          (!this.audioFallback?.src && this.lastActiveWasPlaying))
      ) {
        const track = this.state.currentTrack;
        pending = {
          track,
          queue: [...this.state.queue],
          resumeSec: this.getPreservedTrackPositionSec(track.id, this.audioFallback),
          wasPlaying: true,
        };
      }
      if (!pending) return;
      if (this.state.currentTrack?.id !== pending.track.id) {
        this.pendingNetworkResume = null;
        return;
      }
      const latestResumeSec = Math.max(
        pending.resumeSec,
        this.getPreservedTrackPositionSec(pending.track.id, this.audioFallback)
      );
      this.pendingNetworkResume = null;
      this.clearAutoRetryTimer(true);
      this.failedSourcesForTrack.clear();
      this.streamRecoveryCount = 0;
      this.isRecoveringStream = false;
      this.lastActiveWasPlaying = true;
      this.state.isReconnecting = true;
      this.state.errorMessage = null;
      this.publish();
      this.playTrack(pending.track, pending.queue, false, latestResumeSec, { isRecovery: true });
    }, 400);
  }

  private tryApplyPendingSeek(audio: HTMLAudioElement, allowClearAtLoadedMetadata = false) {
    if (this.audioFallback !== audio || this.currentMode !== 'audio') return;
    if (this.awaitingSrcAssignment || this.awaitingMetadataLoadSeq !== 0) return;
    const target = this.pendingInitialSeekSec;
    if (target <= 2) {
      this.pendingInitialSeekSec = 0;
      this.pendingSeekAttempts = 0;
      return;
    }
    const mediaDur = audio.duration;
    const clampedTarget =
      typeof mediaDur === 'number' && Number.isFinite(mediaDur) && mediaDur > 5
        ? Math.max(0, Math.min(target, mediaDur - 1.5))
        : target;
    if (clampedTarget <= 2) {
      this.pendingInitialSeekSec = 0;
      this.pendingSeekAttempts = 0;
      return;
    }
    if (Math.abs(audio.currentTime - clampedTarget) <= 2.2) {
      if (allowClearAtLoadedMetadata || audio.readyState >= 2) {
        this.pendingInitialSeekSec = 0;
        this.pendingSeekAttempts = 0;
      }
      this.state.currentTime = audio.currentTime;
      if (this.state.currentTrack) {
        this.lastKnownActiveTrackId = this.state.currentTrack.id;
        this.lastKnownActiveTimeSec = audio.currentTime;
      }
      return;
    }
    if (audio.seeking) {
      this.state.currentTime = clampedTarget;
      return;
    }
    if (this.pendingSeekAttempts >= 8) {
      this.pendingInitialSeekSec = 0;
      this.pendingSeekAttempts = 0;
      return;
    }
    this.pendingSeekAttempts += 1;
    this.state.currentTime = clampedTarget;
    try {
      audio.currentTime = clampedTarget;
    } catch {}
    // Keep pendingInitialSeekSec intact until readyState >= 3 confirms audio.currentTime landed near clampedTarget
    if (audio.readyState >= 3 && Math.abs(audio.currentTime - clampedTarget) <= 2.2) {
      this.pendingInitialSeekSec = 0;
      this.pendingSeekAttempts = 0;
      this.state.currentTime = audio.currentTime;
    }
  }

  private bindAudioFallbackElement(audio: HTMLAudioElement) {
    audio.addEventListener('play', () => {
      if (this.audioFallback !== audio) return;
      this.state.isPlaying = true;
      this.state.isBuffering = false;
      this.state.isReconnecting = false;
      this.state.errorMessage = null;
      this.clearAutoRetryTimer(true);
      this.lastActiveWasPlaying = true;
      audio.playbackRate = this.state.playbackRate;
      if (this.state.currentTrack) {
        this.syncOsMediaSession(this.state.currentTrack);
      }
      this.publish();
    });
    const clearAwaitingMetadataIfReady = () => {
      if (
        !this.awaitingSrcAssignment &&
        this.awaitingMetadataLoadSeq !== 0 &&
        (audio as any).__fmLoadSeq === this.audioLoadSeq &&
        audio.readyState >= 1
      ) {
        this.awaitingMetadataLoadSeq = 0;
      }
    };
    audio.addEventListener('pause', () => {
      if (this.audioFallback !== audio) return;
      if (this.currentMode === 'audio') {
        this.state.isPlaying = false;
        if (!this.isRecoveringStream && !this.awaitingSrcAssignment && !audio.error && this.pendingInitialSeekSec <= 2) {
          this.persistCurrentTrackResume(true);
        }
        if (this.state.currentTrack) {
          this.syncOsMediaSession(this.state.currentTrack);
        }
        this.publish();
      }
    });
    audio.addEventListener('loadedmetadata', () => {
      if (this.audioFallback !== audio) return;
      if ((audio as any).__fmLoadSeq === this.audioLoadSeq) {
        this.awaitingMetadataLoadSeq = 0;
      }
      this.tryApplyPendingSeek(audio, false);
    });
    audio.addEventListener('loadeddata', () => {
      if (this.audioFallback !== audio) return;
      clearAwaitingMetadataIfReady();
      this.tryApplyPendingSeek(audio, false);
    });
    audio.addEventListener('canplay', () => {
      if (this.audioFallback !== audio) return;
      clearAwaitingMetadataIfReady();
      this.tryApplyPendingSeek(audio, true);
    });
    audio.addEventListener('seeked', () => {
      if (this.audioFallback !== audio) return;
      if (!this.awaitingSrcAssignment && this.awaitingMetadataLoadSeq === 0 && this.currentMode === 'audio' && this.pendingInitialSeekSec > 2) {
        if (Math.abs(audio.currentTime - this.pendingInitialSeekSec) <= 2.5) {
          this.pendingInitialSeekSec = 0;
          this.pendingSeekAttempts = 0;
          this.state.currentTime = audio.currentTime;
          if (this.state.currentTrack) {
            this.lastKnownActiveTrackId = this.state.currentTrack.id;
            this.lastKnownActiveTimeSec = audio.currentTime;
          }
        }
      }
    });
    audio.addEventListener('error', () => {
      if (this.audioFallback !== audio) return;
      if (this.currentMode === 'audio' && this.state.currentTrack) {
        void this.recoverAudioPlayback(audio, this.state.currentTrack);
      }
    });
    audio.addEventListener('ended', () => {
      if (this.audioFallback !== audio) return;
      if (this.currentMode === 'audio') {
        this.handleTrackEnded();
      }
    });
    audio.addEventListener('timeupdate', () => {
      if (this.audioFallback !== audio || this.isSeeking) return;
      if (this.currentMode === 'audio') {
        if (this.awaitingSrcAssignment || this.awaitingMetadataLoadSeq !== 0) {
          return;
        }
        if (this.pendingInitialSeekSec > 2) {
          this.tryApplyPendingSeek(audio, true);
          this.publishProgress();
          return;
        }
        if (!this.isRecoveringStream) {
          this.state.currentTime = audio.currentTime;
          if (audio.currentTime > 0.5 && this.state.currentTrack) {
            this.lastKnownActiveTrackId = this.state.currentTrack.id;
            this.lastKnownActiveTimeSec = audio.currentTime;
            if (!audio.paused && audio.readyState >= 3 && !audio.error) {
              this.state.interruptedPositionSec = undefined;
              this.state.isReconnecting = false;
              this.pendingNetworkResume = null;
            }
          }
        }
        const knownDuration = this.state.currentTrack?.duration || 0;
        const mediaDuration = audio.duration;
        if (typeof mediaDuration === 'number' && !isNaN(mediaDuration) && mediaDuration > 45) {
          this.state.duration = mediaDuration;
        } else if (knownDuration > 0) {
          this.state.duration = knownDuration;
        } else if (typeof mediaDuration === 'number' && !isNaN(mediaDuration) && mediaDuration > 0) {
          this.state.duration = mediaDuration;
        }
        this.evaluateCrossfadeWindow();
        this.maybeSkipSponsorSegment(audio);
        this.maybePrefetchNextTrack();
        this.publishProgress();
      }
    });
    const handleBufferWait = () => {
      if (this.audioFallback !== audio || this.currentMode !== 'audio') return;
      if (
        !this.isRecoveringStream &&
        !this.awaitingSrcAssignment &&
        this.awaitingMetadataLoadSeq === 0 &&
        !this.isSeeking &&
        !audio.seeking &&
        audio.readyState < 3 &&
        typeof navigator !== 'undefined' &&
        navigator.onLine === false &&
        this.state.currentTrack &&
        !this.isLocalOrOfflineTrack(this.state.currentTrack)
      ) {
        const resumeSec = this.getPreservedTrackPositionSec(this.state.currentTrack.id, audio);
        this.markConnectionLostWaiting(this.state.currentTrack, resumeSec);
        return;
      }
      this.state.isBuffering = true;
      this.publish();
    };
    audio.addEventListener('waiting', handleBufferWait);
    audio.addEventListener('stalled', handleBufferWait);
    audio.addEventListener('playing', () => {
      if (this.audioFallback !== audio) return;
      if (this.currentMode === 'audio') {
        this.tryApplyPendingSeek(audio, true);
        this.state.isBuffering = false;
        this.state.isReconnecting = false;
        this.state.errorMessage = null;
        this.state.interruptedPositionSec = undefined;
        this.pendingNetworkResume = null;
        this.clearAutoRetryTimer(true);
        this.lastActiveWasPlaying = true;
        this.publish();
      }
    });
  }

  private isIosWebKit(): boolean {
    if (typeof navigator === 'undefined') return false;
    return (
      /iPad|iPhone|iPod/i.test(navigator.userAgent || '') ||
      (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
    );
  }

  private prepareAudioElementForUrl(srcUrl: string): HTMLAudioElement {
    const corsSafe = this.isCorsSafeAudioUrl(srcUrl);
    if (!this.audioFallback || (!corsSafe && webAudioEqualizer.isAttachedTo(this.audioFallback))) {
      if (this.audioFallback) {
        try {
          this.audioFallback.pause();
          this.audioFallback.removeAttribute('src');
          this.audioFallback.load();
        } catch {}
      }
      const nextAudio = new Audio();
      nextAudio.preload = 'auto';
      (nextAudio as any).playsInline = true;
      nextAudio.setAttribute?.('playsinline', 'true');
      this.bindAudioFallbackElement(nextAudio);
      this.audioFallback = nextAudio;
    }

    const audio = this.audioFallback;
    audio.preload = 'auto';
    (audio as any).playsInline = true;
    if (corsSafe && !this.isIosWebKit()) {
      audio.crossOrigin = 'anonymous';
      // Lazily bind WebAudio EQ on non-iOS browsers (iOS Safari suspends AudioContext on lock screen)
      webAudioEqualizer.attachAudioElement(audio);
      webAudioEqualizer.resumeIfSuspended().catch(() => {});
    } else {
      audio.removeAttribute('crossorigin');
    }

    audio.muted = this.state.isMuted || this.state.volume === 0;
    audio.volume = this.state.isMuted ? 0 : this.state.volume / 100;
    audio.playbackRate = this.state.playbackRate;
    return audio;
  }

  private initAudioFallback() {
    this.audioFallback = new Audio();
    this.audioFallback.preload = 'auto';
    (this.audioFallback as any).playsInline = true;
    this.audioFallback.setAttribute?.('playsinline', 'true');
    // Defer AudioContext creation and crossOrigin assignment until an actual playback gesture loads a URL.
    this.bindAudioFallbackElement(this.audioFallback);
  }

  private initYouTubeApi() {
    if (typeof window === 'undefined' || typeof document === 'undefined') return;
    if (window.YT && window.YT.Player) {
      if (!this.ytPlayer) {
        this.createYouTubePlayer();
      }
      return;
    }
    if (this.ytApiRequested) return;
    this.ytApiRequested = true;

    const prevReady = window.onYouTubeIframeAPIReady;
    window.onYouTubeIframeAPIReady = () => {
      if (prevReady) prevReady();
      this.createYouTubePlayer();
    };

    if (!document.getElementById('yt-iframe-api-script')) {
      const tag = document.createElement('script');
      tag.id = 'yt-iframe-api-script';
      tag.src = 'https://www.youtube.com/iframe_api';
      const firstScriptTag = document.getElementsByTagName('script')[0];
      if (firstScriptTag?.parentNode) {
        firstScriptTag.parentNode.insertBefore(tag, firstScriptTag);
      } else {
        document.head?.appendChild(tag);
      }
    }
  }

  private createYouTubePlayer() {
    let container = document.getElementById(this.containerId);
    if (!container) {
      container = document.createElement('div');
      container.id = this.containerId;
      container.style.position = 'fixed';
      container.style.bottom = '80px';
      container.style.right = '0px';
      container.style.width = '200px';
      container.style.height = '200px';
      container.style.opacity = '0.001';
      container.style.pointerEvents = 'none';
      container.style.zIndex = '0';
      document.body.appendChild(container);
    }

    try {
      this.ytPlayer = new window.YT.Player(this.containerId, {
        height: '200',
        width: '200',
        videoId: '',
        playerVars: {
          autoplay: 1,
          controls: 0,
          disablekb: 1,
          fs: 0,
          rel: 0,
          playsinline: 1,
          enablejsapi: 1,
          origin: window.location.origin,
        },
        events: {
          onReady: () => {
            this.ytReady = true;
            this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
            try {
              this.ytPlayer.setPlaybackRate?.(this.state.playbackRate);
            } catch {}
            if (this.pendingYouTubeTrack) {
              const pending = this.pendingYouTubeTrack;
              this.pendingYouTubeTrack = null;
              this.playViaYouTubeIframe(pending.track, pending.startSeconds);
            }
          },
          onStateChange: (event: any) => {
            if (this.currentMode !== 'youtube') return;
            const state = event.data;
            if (state === 1) {
              this.state.isPlaying = true;
              this.state.isBuffering = false;
              const dur = this.ytPlayer.getDuration?.();
              if (typeof dur === 'number' && !isNaN(dur) && dur > 0) {
                this.state.duration = dur;
              }
              try {
                this.ytPlayer.setPlaybackRate?.(this.state.playbackRate);
              } catch {}
              this.publish();
            } else if (state === 2) {
              this.state.isPlaying = false;
              this.state.isBuffering = false;
              this.publish();
            } else if (state === 3) {
              this.state.isBuffering = true;
              this.publish();
            } else if (state === 0) {
              this.handleTrackEnded();
            }
          },
          onError: async () => {
            const track = this.state.currentTrack;
            if (track?.youtubeId && !this.failedVideoIds.has(track.youtubeId)) {
              this.failedVideoIds.add(track.youtubeId);
              const altId = await musicNetworkClient.resolveAlternateVideoId(
                track.title,
                track.artist,
                track.youtubeId
              );
              if (altId && !this.failedVideoIds.has(altId) && this.state.currentTrack?.id === track.id) {
                const updatedTrack = { ...track, youtubeId: altId };
                this.state.currentTrack = updatedTrack;
                this.playViaYouTubeIframe(updatedTrack, this.state.currentTime);
                return;
              }
            }

            if (track?.fallbackAudio) {
              this.currentMode = 'audio';
              const audio = this.prepareAudioElementForUrl(track.fallbackAudio);
              this.assignAudioSourceSafely(audio, track.fallbackAudio);
              audio.play().catch(() => {});
            } else {
              this.state.isBuffering = false;
              this.state.isPlaying = false;
              this.publish();
            }
          },
        },
      });
    } catch {
      // Ignored, will fallback gracefully
    }
  }

  private maybeSkipSponsorSegment(audio: HTMLAudioElement) {
    if (!getSponsorBlockEnabled() || this.sponsorSegments.length === 0) return;
    if (this.currentMode !== 'audio' || audio.paused || this.isSeeking) return;
    const now = Date.now();
    if (now - this.lastSponsorSkipAt < 1800) return;
    const targetSec = findActiveSkipTarget(
      this.sponsorSegments,
      audio.currentTime,
      this.state.duration || audio.duration || 0
    );
    if (targetSec !== null && targetSec > audio.currentTime + 0.5) {
      this.lastSponsorSkipAt = now;
      try {
        audio.currentTime = targetSec;
        this.state.currentTime = targetSec;
      } catch {}
    }
  }

  private applyEffectiveVolume(volPercent: number) {
    const clamped = Math.max(0, Math.min(100, volPercent));
    const normFactor = this.loudnessNormEnabled ? this.currentLoudnessGain : 1;
    const effective = Math.max(0, Math.min(100, clamped * normFactor));
    if (this.ytPlayer && this.ytReady) {
      try {
        if (effective === 0) {
          this.ytPlayer.setVolume?.(0);
        } else {
          this.ytPlayer.unMute?.();
          this.ytPlayer.setVolume?.(effective);
        }
      } catch {}
    }
    if (this.audioFallback) {
      this.audioFallback.muted = effective === 0;
      this.audioFallback.volume = effective / 100;
    }
  }

  private updateLoudnessGain(loudnessDb?: number) {
    if (typeof loudnessDb === 'number' && Number.isFinite(loudnessDb)) {
      const linear = Math.pow(10, (-14 - loudnessDb) / 20);
      this.currentLoudnessGain = Math.max(0.45, Math.min(1, linear));
    } else {
      this.currentLoudnessGain = 1;
    }
    this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
  }

  private clearActiveFade() {
    if (this.fadeInterval) {
      clearInterval(this.fadeInterval);
      this.fadeInterval = null;
    }
    if (this.state.isCrossfading && !this.outgoingCrossfadeInterval) {
      this.state.isCrossfading = false;
    }
  }

  private clearOutgoingCrossfadeDeck() {
    if (this.outgoingCrossfadeInterval) {
      clearInterval(this.outgoingCrossfadeInterval);
      this.outgoingCrossfadeInterval = null;
    }
    if (this.outgoingCrossfadeAudio) {
      const deck = this.outgoingCrossfadeAudio;
      this.outgoingCrossfadeAudio = null;
      try {
        deck.pause();
        deck.removeAttribute('src');
        deck.load();
      } catch {}
    }
    if (!this.fadeInterval && this.state.isCrossfading) {
      this.state.isCrossfading = false;
    }
  }

  private startOutgoingCrossfadeDeck(outgoing: HTMLAudioElement, durationMs: number) {
    this.clearOutgoingCrossfadeDeck();
    this.outgoingCrossfadeAudio = outgoing;
    const initialVol = this.state.isMuted
      ? 0
      : Math.max(0, Math.min(1, outgoing.volume || this.state.volume / 100));
    if (initialVol <= 0.01 || durationMs <= 150) {
      this.clearOutgoingCrossfadeDeck();
      return;
    }
    const steps = 18;
    const stepMs = Math.max(45, Math.round(durationMs / steps));
    let step = 0;
    this.state.isCrossfading = true;

    this.outgoingCrossfadeInterval = setInterval(() => {
      step += 1;
      const ratio = Math.max(0, 1 - step / steps);
      try {
        outgoing.volume = this.state.isMuted ? 0 : initialVol * ratio;
      } catch {}
      if (step >= steps) {
        this.clearOutgoingCrossfadeDeck();
        this.publish();
      }
    }, stepMs);
  }

  private fadeInIncoming(durationMs: number) {
    this.clearActiveFade();
    if (this.state.isMuted || this.state.volume <= 0 || durationMs <= 0) {
      this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
      return;
    }

    const targetVol = this.state.volume;
    const steps = 16;
    const stepMs = Math.max(50, Math.round(durationMs / steps));
    let step = 0;

    this.state.isCrossfading = true;
    this.applyEffectiveVolume(Math.max(4, Math.round(targetVol * 0.1)));

    this.fadeInterval = setInterval(() => {
      step += 1;
      const ratio = Math.min(1, step / steps);
      this.applyEffectiveVolume(Math.round(targetVol * ratio));
      if (ratio >= 1) {
        this.clearActiveFade();
        this.publish();
      }
    }, stepMs);
  }

  private getNextAutoCandidate(): Track | null {
    const cur = this.state.currentTrack;
    if (!cur || this.state.sleepAtTrackEnd || this.state.repeatMode === 'one') {
      return null;
    }
    if (this.preselectedNextTrack?.forTrackId === cur.id) {
      return this.preselectedNextTrack.track;
    }

    const q = this.state.queue;
    let chosen: Track | null = null;
    if (this.state.shuffleMode === 'smart' && q.length > 1) {
      if (this.state.queueIndex < q.length - 1 || this.state.repeatMode === 'all') {
        const chosenIdx = pickSmartShuffleCandidate(q, cur.id, {
          favoriteTrackIds: this.favoriteTrackIds,
          recentlySkipped: this.recentlySkipped,
          recentHistory: this.recentHistory,
        });
        if (chosenIdx >= 0) {
          chosen = q[chosenIdx];
        }
      }
    }
    if (!chosen && this.state.queueIndex >= 0 && this.state.queueIndex < q.length - 1) {
      chosen = q[this.state.queueIndex + 1];
    }
    if (!chosen && this.state.autoplayEnabled && this.state.suggestedTracks.length > 0 && this.state.repeatMode !== 'all') {
      chosen = this.state.suggestedTracks.find((t) => !isTrackBlocked(t)) || this.state.suggestedTracks[0];
    }
    if (!chosen && this.state.repeatMode === 'all' && q.length > 0) {
      chosen = q[(this.state.queueIndex + 1) % q.length] || null;
    }

    if (chosen) {
      this.preselectedNextTrack = { forTrackId: cur.id, track: chosen };
    }
    return chosen;
  }

  private maybePrefetchNextTrack() {
    const cur = this.state.currentTrack;
    if (!cur || !this.state.isPlaying) return;
    if (typeof navigator !== 'undefined' && navigator.onLine === false) return;
    const dur = this.state.duration || cur.duration || 0;
    const remaining = dur - this.state.currentTime;
    if (dur <= 18 || this.state.currentTime < 5 || remaining > 24 || remaining <= 0.5) {
      return;
    }

    const upcoming = this.getNextAutoCandidate();
    if (!upcoming || this.prefetchedTrackId === upcoming.id) return;
    this.prefetchedTrackId = upcoming.id;

    if (upcoming.fallbackAudio || this.isLocalOrOfflineTrack(upcoming)) {
      return;
    }

    void getOfflineAudioPlaybackUrl(upcoming.id)
      .then((offlineEntry) => {
        if (offlineEntry?.url) return;
        const warmUrl = (info?: StreamFormatInfo | null) => {
          if (!info || typeof Audio === 'undefined') return;
          const { primaryUrl } = this.resolveDirectAudioChoice(info);
          if (!primaryUrl || primaryUrl === this.preloadedNextUrl) return;
          this.preloadedNextUrl = primaryUrl;
          try {
            if (!this.preloadNextAudio) {
              this.preloadNextAudio = new Audio();
            }
            this.preloadNextAudio.preload = 'auto';
            this.preloadNextAudio.src = primaryUrl;
            this.preloadNextAudio.load();
          } catch {}
        };
        if (upcoming.youtubeId) {
          return musicNetworkClient
            .extractPlayerStreamUrl(upcoming.youtubeId, {
              title: upcoming.title,
              artist: upcoming.artist,
              duration: upcoming.duration,
            })
            .then(warmUrl)
            .catch(() => {});
        }
        return musicNetworkClient
          .resolveAlternateVideoId(upcoming.title, upcoming.artist)
          .then((resolvedId) => {
            if (resolvedId) {
              return musicNetworkClient
                .extractPlayerStreamUrl(resolvedId, {
                  title: upcoming.title,
                  artist: upcoming.artist,
                  duration: upcoming.duration,
                })
                .then(warmUrl)
                .catch(() => {});
            }
          })
          .catch(() => {});
      })
      .catch(() => {});
  }

  private evaluateCrossfadeWindow() {
    const cf = this.state.crossfadeSeconds;
    const track = this.state.currentTrack;
    if (
      !track ||
      !this.state.isPlaying ||
      cf <= 0 ||
      this.state.sleepAtTrackEnd ||
      this.state.repeatMode === 'one' ||
      this.state.queue.length <= 1 ||
      this.state.duration < cf + 6
    ) {
      return;
    }

    const upcoming = this.getNextAutoCandidate();
    if (!upcoming || upcoming.id === track.id) {
      return;
    }

    const remaining = this.state.duration - this.state.currentTime;
    if (remaining <= cf && remaining > 0) {
      if (this.currentMode === 'audio' && this.audioFallback && !this.audioFallback.paused) {
        if (this.crossfadeTriggeredForTrackId !== track.id && remaining > 0.35) {
          this.crossfadeTriggeredForTrackId = track.id;
          const overlapMs = Math.max(900, Math.round(Math.min(cf, remaining) * 1000));
          const outgoing = this.audioFallback;
          // Detach active reference so bindAudioFallbackElement ignores old deck events while it blends out
          this.audioFallback = null;
          this.startOutgoingCrossfadeDeck(outgoing, overlapMs);
          this.recordTrackCompleted(track.id);
          this.next(true, true, upcoming, overlapMs);
        }
        return;
      }

      if (remaining <= 0.65 && this.crossfadeTriggeredForTrackId !== track.id) {
        this.crossfadeTriggeredForTrackId = track.id;
        this.state.isCrossfading = true;
        this.recordTrackCompleted(track.id);
        this.next(true, true, upcoming);
      } else if (remaining > 0.65 && this.crossfadeTriggeredForTrackId !== track.id) {
        this.state.isCrossfading = true;
        const ratio = Math.max(0.05, remaining / cf);
        const target = this.state.isMuted ? 0 : this.state.volume;
        this.applyEffectiveVolume(Math.round(target * ratio));
      }
    }
  }

  private startProgressTracker() {
    this.progressInterval = setInterval(() => {
      if (this.isSeeking) {
        return;
      }
      if (
        this.currentMode === 'youtube' &&
        this.ytPlayer &&
        this.ytReady &&
        (this.state.isPlaying || this.state.isBuffering)
      ) {
        try {
          const cur = this.ytPlayer.getCurrentTime?.();
          const dur = this.ytPlayer.getDuration?.();
          if (typeof cur === 'number' && !isNaN(cur)) {
            this.state.currentTime = cur;
            if (cur > 0.5 && this.state.currentTrack) {
              this.lastKnownActiveTrackId = this.state.currentTrack.id;
              this.lastKnownActiveTimeSec = cur;
            }
          }
          if (typeof dur === 'number' && !isNaN(dur) && dur > 0) {
            this.state.duration = dur;
          } else if (this.state.currentTrack) {
            this.state.duration = this.state.currentTrack.duration;
          }
          this.evaluateCrossfadeWindow();
          this.maybePrefetchNextTrack();
          this.publishProgress();
        } catch {
          // ignore
        }
      }
    }, 350);
  }

  private startSleepTimerLoop() {
    this.sleepInterval = setInterval(() => {
      if (!this.state.sleepTimerEndAt) return;
      const msLeft = this.state.sleepTimerEndAt - Date.now();
      if (msLeft <= 0) {
        this.state.sleepTimerEndAt = null;
        this.state.sleepTimerRemainingSec = null;
        this.clearActiveFade();
        this.pause();
        this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
        this.publish();
        return;
      }

      const secLeft = Math.ceil(msLeft / 1000);
      this.state.sleepTimerRemainingSec = secLeft;

      // Gentle 5-second fade out before pausing
      if (secLeft <= 5 && this.state.isPlaying && !this.state.isMuted) {
        const fadeRatio = Math.max(0.1, msLeft / 5000);
        this.applyEffectiveVolume(Math.round(this.state.volume * fadeRatio));
      }
      this.publish();
    }, 1000);
  }

  public subscribe(listener: PlayerStateListener): () => void {
    this.listeners.add(listener);
    listener(this.getState());
    return () => {
      this.listeners.delete(listener);
    };
  }

  public subscribeProgress(listener: (currentTime: number, duration: number) => void): () => void {
    this.progressListeners.add(listener);
    listener(this.state.currentTime, this.state.duration);
    return () => {
      this.progressListeners.delete(listener);
    };
  }

  private publishProgress(force = false) {
    if (this.progressListeners.size === 0) return;
    const now = Date.now();
    if (!force && now - this.lastProgressEmitAt < 250) return;
    this.lastProgressEmitAt = now;
    if (this.state.isPlaying && now - this.lastResumeSaveAt >= 4500) {
      this.lastResumeSaveAt = now;
      this.persistCurrentTrackResume(false);
    }
    const cur = this.state.currentTime;
    const dur = this.state.duration;
    this.progressListeners.forEach((fn) => {
      try {
        fn(cur, dur);
      } catch {}
    });
  }

  public getState(): InAppPlayerState {
    return { ...this.state };
  }

  private publish() {
    const s = this.getState();
    this.listeners.forEach((fn) => {
      try {
        fn(s);
      } catch {}
    });
    this.publishProgress(true);
  }

  private shuffleQueueKeepingCurrent(current: Track | null, source: Track[]): { queue: Track[]; queueIndex: number } {
    if (source.length <= 1) {
      return {
        queue: [...source],
        queueIndex: current ? Math.max(0, source.findIndex((t) => t.id === current.id)) : source.length > 0 ? 0 : -1,
      };
    }
    const anchor = current && source.some((t) => t.id === current.id) ? current : source[0];
    const rest = source.filter((t) => t.id !== anchor.id);
    for (let i = rest.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      const tmp = rest[i];
      rest[i] = rest[j];
      rest[j] = tmp;
    }
    return {
      queue: [anchor, ...rest],
      queueIndex: 0,
    };
  }

  public onResumeUpdated(listener: () => void): () => void {
    this.resumeListeners.add(listener);
    return () => {
      this.resumeListeners.delete(listener);
    };
  }

  private persistCurrentTrackResume(force: boolean) {
    const track = this.state.currentTrack;
    if (!track) return;
    const changed = saveResumePosition(track, this.state.currentTime, this.state.duration);
    if (changed || force) {
      this.resumeListeners.forEach((fn) => fn());
    }
  }

  public setAdFreeOnly(enabled: boolean) {
    this.adFreeOnly = enabled;
    if (!enabled && typeof window !== 'undefined' && !this.ytPlayer) {
      this.initYouTubeApi();
    }
  }

  private resolveDirectAudioChoice(streamInfo: StreamFormatInfo): {
    primaryUrl: string;
    backupProxyUrl: string | null;
  } {
    if (streamInfo.url && streamInfo.directCorsSafe && !streamInfo.requiresYouTubeEngine) {
      return {
        primaryUrl: streamInfo.url,
        backupProxyUrl: streamInfo.proxyUrl ? apiUrl(streamInfo.proxyUrl) : null,
      };
    }
    if (streamInfo.proxyUrl && !streamInfo.requiresYouTubeEngine) {
      return {
        primaryUrl: apiUrl(streamInfo.proxyUrl),
        backupProxyUrl: null,
      };
    }
    return { primaryUrl: '', backupProxyUrl: null };
  }

  private async recoverAudioPlayback(audio: HTMLAudioElement, track: Track): Promise<void> {
    if (this.audioFallback !== audio || this.state.currentTrack?.id !== track.id) return;
    if (this.isRecoveringStream) return;
    this.isRecoveringStream = true;
    const expectedReqId = this.activeExtractionRequestId;
    const resumeSec = this.getPreservedTrackPositionSec(track.id, audio);
    this.lastKnownActiveTrackId = track.id;
    this.lastKnownActiveTimeSec = resumeSec;
    this.state.currentTime = resumeSec;
    this.state.interruptedPositionSec = resumeSec > 0 ? resumeSec : undefined;
    this.state.isReconnecting = true;
    this.state.isBuffering = true;
    this.state.errorMessage = null;
    this.awaitingSrcAssignment = resumeSec > 2;
    this.awaitingMetadataLoadSeq = 0;
    this.publish();
    try {
      const isOffline = typeof navigator !== 'undefined' && navigator.onLine === false;
      if (isOffline) {
        this.awaitingSrcAssignment = false;
        this.markConnectionLostWaiting(track, resumeSec);
        return;
      }

      const currentSource = String(this.state.streamSource || '').trim();
      // Keep the active source eligible on the first recovery pass (handles brief TCP/CDN drops
      // without locking out a healthy 320kbps stream like saavn_adfree_320).
      if (currentSource && this.streamRecoveryCount >= 1) {
        this.failedSourcesForTrack.add(currentSource);
      }

      const playRecoveredUrl = async (
        nextUrl: string,
        sourceLabel: string,
        mimeType: string,
        bitrate?: number,
        backupProxyUrl?: string | null
      ): Promise<boolean> => {
        if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
          return true;
        }
        this.pendingFallbackProxyUrl =
          backupProxyUrl && backupProxyUrl !== nextUrl ? backupProxyUrl : null;
        this.pendingInitialSeekSec = resumeSec > 2 ? resumeSec : 0;
        this.pendingSeekAttempts = 0;
        this.state.currentTime = resumeSec;
        this.state.streamSource = sourceLabel;
        this.state.streamBitrate = bitrate || 160000;
        this.state.streamMimeType = mimeType;
        this.state.extractedStreamUrl = nextUrl;
        this.state.errorMessage = null;
        const prepared = this.prepareAudioElementForUrl(nextUrl);
        this.assignAudioSourceSafely(prepared, nextUrl);
        this.publish();
        try {
          await prepared.play();
          this.pendingNetworkResume = null;
          this.state.isReconnecting = false;
          this.state.interruptedPositionSec = undefined;
          return true;
        } catch (err: any) {
          if (err?.name === 'AbortError') return true;
          if (err?.name === 'NotAllowedError') {
            this.state.isPlaying = false;
            this.state.isBuffering = false;
            this.state.isReconnecting = false;
            this.state.errorMessage = 'Tap Play to start audio.';
            this.publish();
            return true;
          }
          return false;
        }
      };

      if (this.pendingFallbackProxyUrl) {
        const nextProxy = this.pendingFallbackProxyUrl;
        this.pendingFallbackProxyUrl = null;
        const ok = await playRecoveredUrl(
          nextProxy,
          currentSource || 'Stream Proxy',
          this.state.streamMimeType || 'audio/mp4',
          this.state.streamBitrate
        );
        if (ok) return;
      }

      const triedAltIds = track.youtubeId ? [track.youtubeId] : [];
      while (this.streamRecoveryCount < 4) {
        if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
          return;
        }
        if (typeof navigator !== 'undefined' && navigator.onLine === false) {
          break;
        }
        this.streamRecoveryCount += 1;
        if (this.streamRecoveryCount > 1) {
          await new Promise((r) => setTimeout(r, 350 * this.streamRecoveryCount));
          if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
            return;
          }
        }
        const excludedList = [...this.failedSourcesForTrack];

        if (track.youtubeId) {
          const refreshed = await musicNetworkClient
            .extractPlayerStreamUrl(track.youtubeId, {
              title: track.title,
              artist: track.artist,
              duration: track.duration,
              refresh: true,
              excludeSources: excludedList,
            })
            .catch(() => null);
          if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
            return;
          }
          if (refreshed) {
            const { primaryUrl, backupProxyUrl } = this.resolveDirectAudioChoice(refreshed);
            const sourceFresh = !this.failedSourcesForTrack.has(refreshed.source);
            if (primaryUrl && (sourceFresh || primaryUrl !== audio.src)) {
              const ok = await playRecoveredUrl(
                primaryUrl,
                refreshed.source,
                refreshed.mimeType || 'audio/mp4',
                refreshed.bitrate,
                backupProxyUrl
              );
              if (ok) return;
            }
            if (refreshed.source) {
              this.failedSourcesForTrack.add(refreshed.source);
            }
          }
        }

        const altIds = await musicNetworkClient
          .resolveAlternateVideoIds(track.title, track.artist, triedAltIds)
          .catch(() => []);
        if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
          return;
        }
        for (const altId of altIds.slice(0, 2)) {
          if (!altId || triedAltIds.includes(altId)) continue;
          triedAltIds.push(altId);
          const altStream = await musicNetworkClient
            .extractPlayerStreamUrl(altId, {
              title: track.title,
              artist: track.artist,
              duration: track.duration,
              refresh: true,
              excludeSources: [...this.failedSourcesForTrack],
            })
            .catch(() => null);
          if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
            return;
          }
          if (altStream) {
            const { primaryUrl, backupProxyUrl } = this.resolveDirectAudioChoice(altStream);
            if (primaryUrl) {
              const ok = await playRecoveredUrl(
                primaryUrl,
                altStream.source,
                altStream.mimeType || 'audio/mp4',
                altStream.bitrate,
                backupProxyUrl
              );
              if (ok) return;
            }
          }
        }
      }

      if (
        this.activeExtractionRequestId === expectedReqId &&
        this.state.currentTrack?.id === track.id &&
        !this.failedSourcesForTrack.has('saavn_adfree_320') &&
        (typeof navigator === 'undefined' || navigator.onLine !== false)
      ) {
        const directSaavn = await musicNetworkClient
          .resolveDirectSaavnFallback({
            videoId: track.youtubeId || track.id,
            title: track.title,
            artist: track.artist,
            duration: track.duration,
            minScore: 40,
          })
          .catch(() => null);
        if (this.activeExtractionRequestId !== expectedReqId || this.state.currentTrack?.id !== track.id) {
          return;
        }
        if (directSaavn) {
          const { primaryUrl, backupProxyUrl } = this.resolveDirectAudioChoice(directSaavn);
          if (primaryUrl) {
            const ok = await playRecoveredUrl(
              primaryUrl,
              directSaavn.source,
              directSaavn.mimeType || 'audio/mp4',
              directSaavn.bitrate,
              backupProxyUrl
            );
            if (ok) return;
          }
        }
      }

      if (this.activeExtractionRequestId === expectedReqId && this.state.currentTrack?.id === track.id) {
        this.pendingNetworkResume = {
          track,
          queue: [...this.state.queue],
          resumeSec,
          wasPlaying: true,
        };
        this.handleAdFreeStreamUnavailable(track, resumeSec);
      }
    } finally {
      this.awaitingSrcAssignment = false;
      this.isRecoveringStream = false;
    }
  }

  private handleAdFreeStreamUnavailable(track: Track, startSec = 0) {
    this.awaitingSrcAssignment = false;
    this.awaitingMetadataLoadSeq = 0;
    const preservedSec = Math.max(
      0,
      Math.floor(Math.max(startSec, this.lastKnownActiveTrackId === track.id ? this.lastKnownActiveTimeSec : 0))
    );
    if (!this.adFreeOnly && track.youtubeId) {
      this.clearAutoRetryTimer(true);
      this.state.isReconnecting = false;
      this.state.interruptedPositionSec = undefined;
      this.playViaYouTubeIframe(track, preservedSec);
      return;
    }
    this.lastKnownActiveTrackId = track.id;
    this.lastKnownActiveTimeSec = preservedSec;
    this.state.currentTime = preservedSec;
    this.state.interruptedPositionSec = preservedSec > 0 ? preservedSec : undefined;
    this.state.isPlaying = false;
    // Stay in loading / reconnecting state instead of showing an error banner,
    // and auto-retry in the background so playback resumes seamlessly at the saved position.
    this.state.isBuffering = true;
    this.state.isReconnecting = true;
    this.state.errorMessage = null;
    this.pendingNetworkResume = {
      track,
      queue: [...this.state.queue],
      resumeSec: preservedSec,
      wasPlaying: true,
    };
    this.persistCurrentTrackResume(true);
    this.scheduleAutoReconnect(track, preservedSec);
    this.publish();
  }

  public setLoudnessNormalization(enabled: boolean) {
    this.loudnessNormEnabled = enabled;
    webAudioEqualizer.setLoudnessNormalization(enabled);
    this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
  }

  public playTrack(
    track: Track,
    newQueue?: Track[],
    withFadeIn = false,
    initialTimeSec?: number,
    options?: { isRecovery?: boolean; keepOutgoingCrossfade?: boolean; crossfadeDurationMs?: number }
  ) {
    const isRecovery = Boolean(options?.isRecovery);
    if (!isRecovery) {
      this.persistCurrentTrackResume(false);
    }
    this.clearActiveFade();
    if (!options?.keepOutgoingCrossfade) {
      this.clearOutgoingCrossfadeDeck();
    }
    this.crossfadeTriggeredForTrackId = null;
    this.prefetchedTrackId = null;
    this.preselectedNextTrack = null;
    this.radioRequestId += 1;
    this.endedAutoplayRequestId += 1;
    this.isSeeking = false;
    const knownDuration =
      isRecovery && this.state.currentTrack?.id === track.id
        ? Math.max(track.duration || 0, this.state.duration || 0)
        : track.duration || 0;
    const hasExplicitInitialTime = typeof initialTimeSec === 'number' && Number.isFinite(initialTimeSec);
    let startSec = 0;
    if (hasExplicitInitialTime) {
      const clamped =
        knownDuration > 5
          ? Math.min(Math.max(0, initialTimeSec as number), Math.max(0, knownDuration - 2))
          : Math.max(0, initialTimeSec as number);
      startSec = Math.floor(clamped);
    } else {
      const savedResumeSec = loadResumePositions()[track.id]?.positionSec || 0;
      startSec =
        savedResumeSec > 10 && (!track.duration || savedResumeSec < track.duration - 15)
          ? savedResumeSec
          : 0;
    }
    this.pendingInitialSeekSec = startSec;
    this.pendingSeekAttempts = 0;
    // Protect pendingInitialSeekSec against timeupdate/canplay from the OLD audio element while extracting & swapping src
    this.awaitingSrcAssignment = true;
    this.awaitingMetadataLoadSeq = 0;
    if (this.currentMode === 'audio' && this.audioFallback) {
      try {
        this.audioFallback.pause();
      } catch {}
    }
    this.lastKnownActiveTrackId = track.id;
    this.lastKnownActiveTimeSec = startSec;
    this.lastActiveWasPlaying = true;
    if (!isRecovery) {
      this.pendingNetworkResume = null;
      this.clearAutoRetryTimer(true);
      this.state.isReconnecting = false;
      this.state.interruptedPositionSec = undefined;
    } else {
      this.clearAutoRetryTimer(false);
      this.state.isReconnecting = true;
      this.state.interruptedPositionSec = startSec > 0 ? startSec : undefined;
    }
    if (this.seekDebounceTimeout) {
      clearTimeout(this.seekDebounceTimeout);
      this.seekDebounceTimeout = null;
    }

    if (newQueue) {
      this.unshuffledQueue = [...newQueue];
      if (this.state.shuffleMode === 'standard' && newQueue.length > 1) {
        const shuffled = this.shuffleQueueKeepingCurrent(track, newQueue);
        this.state.queue = shuffled.queue;
        this.state.queueIndex = shuffled.queueIndex;
      } else {
        this.state.queue = [...newQueue];
        this.state.queueIndex = Math.max(0, newQueue.findIndex((t) => t.id === track.id));
      }
    } else if (!this.state.queue.some((t) => t.id === track.id)) {
      this.state.queue = [track];
      this.state.queueIndex = 0;
      this.unshuffledQueue = [track];
    } else {
      this.state.queueIndex = this.state.queue.findIndex((t) => t.id === track.id);
    }

    this.state.currentTrack = track;
    this.state.currentTime = startSec;
    this.state.duration = isRecovery ? Math.max(this.state.duration || 0, track.duration || 0) : track.duration;
    this.state.isBuffering = true;
    this.state.errorMessage = null;
    this.sponsorSegments = [];
    this.sponsorSegmentsVideoId = '';
    if (track.youtubeId && getSponsorBlockEnabled()) {
      const targetVid = track.youtubeId;
      this.sponsorSegmentsVideoId = targetVid;
      void fetchSponsorSkipSegments(targetVid).then((segs) => {
        if (this.sponsorSegmentsVideoId === targetVid && this.state.currentTrack?.id === track.id) {
          this.sponsorSegments = segs;
        }
      });
    }
    this.currentLoudnessGain = 1;
    if (!isRecovery) {
      this.state.streamBitrate = undefined;
      this.state.streamMimeType = undefined;
      this.state.extractedStreamUrl = undefined;
    }
    this.pendingFallbackProxyUrl = null;
    this.failedSourcesForTrack = new Set<string>();
    this.streamRecoveryCount = 0;
    this.isRecoveringStream = false;
    if (!isRecovery) {
      this.recentHistory.push(track.id);
      if (this.recentHistory.length > 12) {
        this.recentHistory.shift();
      }

      recordTrackPlayInStore(track);
      this.historyListeners.forEach((fn) => fn());
    }
    this.syncOsMediaSession(track);
    this.publish();

    if (withFadeIn && (options?.crossfadeDurationMs || this.state.crossfadeSeconds > 0)) {
      const fadeMs =
        options?.crossfadeDurationMs && options.crossfadeDurationMs > 0
          ? options.crossfadeDurationMs
          : Math.min(this.state.crossfadeSeconds, 4) * 1000;
      this.fadeInIncoming(fadeMs);
    } else {
      this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
    }

    // Load YouTube Up Next suggestions in background (skip redundant refetch on mid-song recovery)
    if (!isRecovery || this.state.suggestedTracks.length === 0) {
      this.loadUpNextSuggestions(track);
    }

    const currentRequestId = ++this.activeExtractionRequestId;
    const playDirectAudioUrl = (
      srcUrl: string,
      sourceLabel: string,
      mimeType: string,
      bitrate?: number,
      fallbackProxyUrl?: string | null
    ) => {
      this.currentMode = 'audio';
      if (this.ytPlayer && this.ytReady) {
        try {
          this.ytPlayer.pauseVideo?.();
        } catch {}
      }
      this.pendingFallbackProxyUrl =
        fallbackProxyUrl && fallbackProxyUrl !== srcUrl ? fallbackProxyUrl : null;
      const audio = this.prepareAudioElementForUrl(srcUrl);
      this.state.streamEngine = 'local_audio';
      this.state.streamSource = sourceLabel;
      this.state.streamBitrate = bitrate || 160000;
      this.state.streamMimeType = mimeType;
      this.state.isSignedStream = true;
      this.state.extractedStreamUrl = srcUrl;
      this.assignAudioSourceSafely(audio, srcUrl);
      audio.play().catch((err) => {
        if (this.activeExtractionRequestId !== currentRequestId) return;
        if (err && err.name === 'AbortError') return;
        if (err && err.name === 'NotAllowedError') {
          this.state.isPlaying = false;
          this.state.isBuffering = false;
          this.state.isReconnecting = false;
          this.state.errorMessage = 'Tap Play to start audio.';
          this.publish();
          return;
        }
        if (this.pendingFallbackProxyUrl) {
          const proxySrc = this.pendingFallbackProxyUrl;
          this.pendingFallbackProxyUrl = null;
          this.state.extractedStreamUrl = proxySrc;
          const prepared = this.prepareAudioElementForUrl(proxySrc);
          this.assignAudioSourceSafely(prepared, proxySrc);
          prepared.play().catch((proxyErr) => {
            if (this.activeExtractionRequestId !== currentRequestId) return;
            if (proxyErr && proxyErr.name === 'AbortError') return;
            if (proxyErr && proxyErr.name === 'NotAllowedError') {
              this.state.isPlaying = false;
              this.state.isBuffering = false;
              this.state.isReconnecting = false;
              this.state.errorMessage = 'Tap Play to start audio.';
              this.publish();
              return;
            }
            void this.recoverAudioPlayback(prepared, track);
          });
          return;
        }
        void this.recoverAudioPlayback(audio, track);
      });
      this.publish();
    };

    if (track.fallbackAudio) {
      playDirectAudioUrl(
        track.fallbackAudio,
        'Direct Audio Stream',
        track.fallbackAudio.toLowerCase().endsWith('.mp3') ? 'audio/mpeg' : 'audio/mp4',
        320000
      );
      return;
    }

    const tryAlternateIdsAndSaavn = async (
      initialExcludeIds: string[],
      targetTrack: Track
    ): Promise<boolean> => {
      const altIds = await musicNetworkClient
        .resolveAlternateVideoIds(targetTrack.title, targetTrack.artist, initialExcludeIds)
        .catch(() => []);
      if (this.activeExtractionRequestId !== currentRequestId) return true;
      for (const altId of altIds.slice(0, 3)) {
        const altStream = await musicNetworkClient
          .extractPlayerStreamUrl(altId, {
            title: targetTrack.title,
            artist: targetTrack.artist,
            duration: targetTrack.duration,
          })
          .catch(() => null);
        if (this.activeExtractionRequestId !== currentRequestId) return true;
        if (altStream) {
          const altChoice = this.resolveDirectAudioChoice(altStream);
          if (altChoice.primaryUrl) {
            playDirectAudioUrl(
              altChoice.primaryUrl,
              altStream.source,
              altStream.mimeType || 'audio/mp4',
              altStream.bitrate,
              altChoice.backupProxyUrl
            );
            return true;
          }
        }
      }
      const directSaavn = await musicNetworkClient
        .resolveDirectSaavnFallback({
          videoId: targetTrack.youtubeId || targetTrack.id,
          title: targetTrack.title,
          artist: targetTrack.artist,
          duration: targetTrack.duration,
          minScore: 40,
        })
        .catch(() => null);
      if (this.activeExtractionRequestId !== currentRequestId) return true;
      if (directSaavn) {
        const saavnChoice = this.resolveDirectAudioChoice(directSaavn);
        if (saavnChoice.primaryUrl) {
          playDirectAudioUrl(
            saavnChoice.primaryUrl,
            directSaavn.source,
            directSaavn.mimeType || 'audio/mp4',
            directSaavn.bitrate,
            saavnChoice.backupProxyUrl
          );
          return true;
        }
      }
      return false;
    };

    const startRemoteExtraction = () => {
      if (track.youtubeId) {
        musicNetworkClient
          .extractPlayerStreamUrl(track.youtubeId, {
            title: track.title,
            artist: track.artist,
            duration: track.duration,
            refresh: isRecovery,
          })
          .then(async (streamInfo: StreamFormatInfo) => {
            if (this.activeExtractionRequestId !== currentRequestId) return;
            if (streamInfo.approxDurationMs && streamInfo.approxDurationMs > 30000) {
              const streamSec = Math.round(streamInfo.approxDurationMs / 1000);
              if (streamSec > this.state.duration) {
                this.state.duration = streamSec;
              }
            }

            const { primaryUrl, backupProxyUrl } = this.resolveDirectAudioChoice(streamInfo);
            if (primaryUrl) {
              this.updateLoudnessGain(streamInfo.loudnessDb);
              playDirectAudioUrl(
                primaryUrl,
                streamInfo.source,
                streamInfo.mimeType || 'audio/mp4',
                streamInfo.bitrate,
                backupProxyUrl
              );
            } else if (!this.adFreeOnly) {
              this.state.streamBitrate = streamInfo.bitrate;
              this.state.streamMimeType = streamInfo.mimeType;
              this.state.isSignedStream = streamInfo.isSigned;
              this.state.extractedStreamUrl = streamInfo.url || `youtube://watch?v=${track.youtubeId}`;
              this.playViaYouTubeIframe(track, startSec);
            } else {
              const recovered = await tryAlternateIdsAndSaavn([track.youtubeId], track);
              if (!recovered && this.activeExtractionRequestId === currentRequestId) {
                this.handleAdFreeStreamUnavailable(track, startSec);
              }
            }
          })
          .catch(async () => {
            if (this.activeExtractionRequestId !== currentRequestId) return;
            const recovered = await tryAlternateIdsAndSaavn([track.youtubeId], track);
            if (!recovered && this.activeExtractionRequestId === currentRequestId) {
              this.handleAdFreeStreamUnavailable(track, startSec);
            }
          });
        return;
      }

      // Track arrived without a youtubeId: try direct Saavn 320kbps or resolve YouTube Music ID
      void (async () => {
        const directSaavn = await musicNetworkClient
          .resolveDirectSaavnFallback({
            videoId: track.id,
            title: track.title,
            artist: track.artist,
            duration: track.duration,
            minScore: 42,
          })
          .catch(() => null);
        if (this.activeExtractionRequestId !== currentRequestId) return;
        if (directSaavn) {
          const saavnChoice = this.resolveDirectAudioChoice(directSaavn);
          if (saavnChoice.primaryUrl) {
            playDirectAudioUrl(
              saavnChoice.primaryUrl,
              directSaavn.source,
              directSaavn.mimeType || 'audio/mp4',
              directSaavn.bitrate,
              saavnChoice.backupProxyUrl
            );
            return;
          }
        }

        const resolvedIds = await musicNetworkClient
          .resolveAlternateVideoIds(track.title, track.artist)
          .catch(() => []);
        if (this.activeExtractionRequestId !== currentRequestId) return;
        const resolvedId = resolvedIds[0];
        if (resolvedId) {
          const updatedTrack = { ...track, youtubeId: resolvedId };
          this.state.currentTrack = updatedTrack;
          this.state.queue = this.state.queue.map((t) => (t.id === track.id ? updatedTrack : t));
          if (this.unshuffledQueue) {
            this.unshuffledQueue = this.unshuffledQueue.map((t) => (t.id === track.id ? updatedTrack : t));
          }
          const streamInfo = await musicNetworkClient
            .extractPlayerStreamUrl(resolvedId, {
              title: updatedTrack.title,
              artist: updatedTrack.artist,
              duration: updatedTrack.duration,
              refresh: isRecovery,
            })
            .catch(() => null);
          if (this.activeExtractionRequestId !== currentRequestId) return;
          if (streamInfo) {
            const { primaryUrl, backupProxyUrl } = this.resolveDirectAudioChoice(streamInfo);
            if (primaryUrl) {
              this.updateLoudnessGain(streamInfo.loudnessDb);
              playDirectAudioUrl(
                primaryUrl,
                streamInfo.source,
                streamInfo.mimeType || 'audio/mp4',
                streamInfo.bitrate,
                backupProxyUrl
              );
              return;
            }
            if (!this.adFreeOnly) {
              this.playViaYouTubeIframe(updatedTrack, startSec);
              return;
            }
          }
          const recovered = await tryAlternateIdsAndSaavn([resolvedId], updatedTrack);
          if (!recovered && this.activeExtractionRequestId === currentRequestId) {
            this.handleAdFreeStreamUnavailable(updatedTrack, startSec);
          }
          return;
        }
        if (this.activeExtractionRequestId === currentRequestId) {
          this.handleAdFreeStreamUnavailable(track, startSec);
        }
      })();
    };

    // Check IndexedDB offline storage (for Web / macOS / iOS downloaded songs) before streaming online
    void getOfflineAudioPlaybackUrl(track.id)
      .then((offlineEntry) => {
        if (this.activeExtractionRequestId !== currentRequestId) return;
        if (offlineEntry?.url) {
          playDirectAudioUrl(
            offlineEntry.url,
            'Saved Offline',
            offlineEntry.mimeType || 'audio/mp4',
            320000
          );
          return;
        }
        startRemoteExtraction();
      })
      .catch(() => {
        if (this.activeExtractionRequestId === currentRequestId) {
          startRemoteExtraction();
        }
      });
  }

  private loadUpNextSuggestions(seedTrack: Track) {
    const reqId = ++this.suggestionsRequestId;
    this.state.isLoadingSuggestions = true;
    this.publish();

    const vid = seedTrack.youtubeId || seedTrack.id;
    musicNetworkClient
      .fetchUpNextSuggestions(vid, `${seedTrack.title} ${seedTrack.artist}`, {
        artist: seedTrack.artist,
        title: seedTrack.title,
        vibe: seedTrack.vibe,
        tuner: this.state.radioTuner,
      })
      .then((tracks: Track[]) => {
        if (this.suggestionsRequestId !== reqId) return;
        const queuedIds = new Set(this.state.queue.map((t) => t.youtubeId || t.id));
        const currentVid = seedTrack.youtubeId || seedTrack.id;
        this.state.suggestedTracks = tracks.filter((t) => {
          const candVid = t.youtubeId || t.id;
          return (
            t.id !== seedTrack.id &&
            candVid !== currentVid &&
            !queuedIds.has(candVid) &&
            isFullSongRecommendation(t)
          );
        });
        this.state.isLoadingSuggestions = false;
        this.publish();
      })
      .catch(() => {
        if (this.suggestionsRequestId !== reqId) return;
        this.state.isLoadingSuggestions = false;
        this.publish();
      });
  }

  public playNext(track: Track) {
    if (this.state.queue.length === 0 || !this.state.currentTrack) {
      this.playTrack(track, [track]);
      return;
    }
    const currentId = this.state.currentTrack.id;
    if (track.id === currentId) return;
    const filtered = this.state.queue.filter((t) => t.id !== track.id);
    const activeIdx = Math.max(0, filtered.findIndex((t) => t.id === currentId));
    const nextQueue = [...filtered];
    nextQueue.splice(Math.min(activeIdx + 1, nextQueue.length), 0, track);
    this.state.queue = nextQueue;
    this.state.queueIndex = activeIdx;
    if (this.unshuffledQueue) {
      const origFiltered = this.unshuffledQueue.filter((t) => t.id !== track.id);
      const origIdx = Math.max(0, origFiltered.findIndex((t) => t.id === currentId));
      origFiltered.splice(Math.min(origIdx + 1, origFiltered.length), 0, track);
      this.unshuffledQueue = origFiltered;
    }
    this.state.suggestedTracks = this.state.suggestedTracks.filter((t) => t.id !== track.id);
    this.publish();
  }

  public enqueueTrack(track: Track) {
    if (this.state.queue.length === 0) {
      this.playTrack(track, [track]);
      return;
    }
    if (!this.state.queue.some((t) => t.id === track.id)) {
      this.state.queue = [...this.state.queue, track];
    }
    if (this.unshuffledQueue && !this.unshuffledQueue.some((t) => t.id === track.id)) {
      this.unshuffledQueue = [...this.unshuffledQueue, track];
    }
    this.state.suggestedTracks = this.state.suggestedTracks.filter((t) => t.id !== track.id);
    this.publish();
  }

  public removeFromQueue(index: number) {
    if (index < 0 || index >= this.state.queue.length) return;
    if (index === this.state.queueIndex) return;
    const removed = this.state.queue[index];
    const nextQueue = [...this.state.queue];
    nextQueue.splice(index, 1);
    const nextIdx = index < this.state.queueIndex ? Math.max(0, this.state.queueIndex - 1) : this.state.queueIndex;
    this.state.queue = nextQueue;
    this.state.queueIndex = nextIdx;
    if (this.unshuffledQueue && removed) {
      this.unshuffledQueue = this.unshuffledQueue.filter((t) => t.id !== removed.id);
    }
    this.publish();
  }

  public moveQueueItem(fromIndex: number, toIndex: number) {
    const q = this.state.queue;
    if (
      fromIndex < 0 ||
      toIndex < 0 ||
      fromIndex >= q.length ||
      toIndex >= q.length ||
      fromIndex === toIndex ||
      fromIndex === this.state.queueIndex
    ) {
      return;
    }
    const currentId = this.state.currentTrack?.id;
    const nextQueue = [...q];
    const [moved] = nextQueue.splice(fromIndex, 1);
    nextQueue.splice(toIndex, 0, moved);
    this.state.queue = nextQueue;
    if (currentId) {
      const updatedIdx = nextQueue.findIndex((t) => t.id === currentId);
      if (updatedIdx >= 0) {
        this.state.queueIndex = updatedIdx;
      }
    }
    this.publish();
  }

  public clearUpcomingQueue() {
    if (this.state.queue.length === 0 || this.state.queueIndex < 0) {
      this.state.suggestedTracks = [];
      this.state.isRadioActive = false;
      this.unshuffledQueue = null;
      this.publish();
      return;
    }
    const keepHead = this.state.queue.slice(0, this.state.queueIndex + 1);
    this.state.queue = keepHead;
    this.unshuffledQueue = [...keepHead];
    this.state.suggestedTracks = [];
    this.state.isRadioActive = false;
    this.publish();
  }

  public async startRadio(seedTrack?: Track): Promise<number> {
    const seed = seedTrack || this.state.currentTrack;
    if (!seed) return 0;

    const alreadyPlayingSeed = this.state.currentTrack?.id === seed.id;
    if (!alreadyPlayingSeed) {
      this.playTrack(seed, [seed]);
    }
    const reqId = ++this.radioRequestId;
    this.state.isLoadingSuggestions = true;
    this.state.isRadioActive = true;
    this.publish();

    try {
      const related = await musicNetworkClient.fetchRadioTracks(seed, this.state.radioTuner);
      if (this.radioRequestId !== reqId) {
        return 0;
      }
      const cleanRelated = (related || []).filter(
        (item: Track) =>
          item &&
          item.id !== seed.id &&
          item.youtubeId !== seed.youtubeId &&
          isFullSongRecommendation(item)
      );

      if (cleanRelated.length > 0) {
        const activeTrack = this.state.currentTrack || seed;
        const baseQueue = alreadyPlayingSeed
          ? this.state.queue.slice(0, Math.max(0, this.state.queueIndex) + 1)
          : [activeTrack];
        const existingIds = new Set(baseQueue.map((t) => t.id));
        const uniqueRadio = cleanRelated.filter((t: Track) => !existingIds.has(t.id));

        const combinedQueue = [...baseQueue, ...uniqueRadio];
        this.unshuffledQueue = combinedQueue;
        if (this.state.shuffleMode === 'standard' && combinedQueue.length > 1) {
          const restShuffled = this.shuffleQueueKeepingCurrent(activeTrack, [activeTrack, ...uniqueRadio]).queue.slice(1);
          this.state.queue = [...baseQueue, ...restShuffled];
        } else {
          this.state.queue = combinedQueue;
        }
        this.state.queueIndex = Math.max(0, baseQueue.length - 1);
        this.state.suggestedTracks = uniqueRadio;
        this.state.autoplayEnabled = true;
        this.state.isRadioActive = true;
        this.state.isLoadingSuggestions = false;
        this.publish();
        return uniqueRadio.length;
      }
    } catch {
      // ignore radio network error
    }

    if (this.radioRequestId === reqId) {
      this.state.isLoadingSuggestions = false;
      this.publish();
    }
    return 0;
  }

  public playSuggestedTrack(
    track: Track,
    withFadeIn = false,
    options?: { keepOutgoingCrossfade?: boolean; crossfadeDurationMs?: number }
  ) {
    const q = [...this.state.queue];
    if (!q.some((t) => t.id === track.id)) {
      const insertIdx = Math.max(0, Math.min(this.state.queueIndex + 1, q.length));
      q.splice(insertIdx, 0, track);
    }
    this.state.suggestedTracks = this.state.suggestedTracks.filter((t) => t.id !== track.id);
    this.playTrack(track, q, withFadeIn, undefined, options);
  }

  public setRadioTuner(tuner: RadioTunerMode) {
    if (this.state.radioTuner === tuner) return;
    this.state.radioTuner = tuner;
    this.publish();
    const cur = this.state.currentTrack;
    if (cur) {
      if (this.state.isRadioActive) {
        this.startRadio(cur).catch(() => {});
      } else {
        this.loadUpNextSuggestions(cur);
      }
    }
  }

  public toggleAutoplay() {
    this.state.autoplayEnabled = !this.state.autoplayEnabled;
    this.publish();
  }

  public retryCurrentTrack() {
    const track = this.state.currentTrack;
    if (!track) return;
    const resumeSec = this.getPreservedTrackPositionSec(track.id, this.audioFallback);
    this.pendingNetworkResume = null;
    this.clearAutoRetryTimer(true);
    this.failedSourcesForTrack.clear();
    this.streamRecoveryCount = 0;
    this.isRecoveringStream = false;
    this.lastActiveWasPlaying = true;
    this.playTrack(track, this.state.queue, false, resumeSec, { isRecovery: true });
  }

  private playViaYouTubeIframe(track: Track, startSeconds: number = 0) {
    if (this.adFreeOnly) {
      this.state.isBuffering = false;
      this.state.isPlaying = false;
      this.state.errorMessage = 'YouTube embed blocked by Ad-Free Audio Only setting.';
      this.publish();
      return;
    }
    if (!this.ytPlayer && typeof window !== 'undefined') {
      this.initYouTubeApi();
    }
    if (!track.youtubeId) {
      if (track.fallbackAudio) {
        this.currentMode = 'audio';
        const audio = this.prepareAudioElementForUrl(track.fallbackAudio);
        this.assignAudioSourceSafely(audio, track.fallbackAudio);
        audio.play().catch(() => {});
      }
      return;
    }

    this.awaitingSrcAssignment = false;
    this.awaitingMetadataLoadSeq = 0;
    this.currentMode = 'youtube';
    if (this.audioFallback) {
      this.audioFallback.pause();
    }

    this.state.streamEngine = 'youtube_iframe';
    this.state.streamSource = 'YouTube Full-Length Stream';
    this.state.isSignedStream = true;

    if (this.ytReady && this.ytPlayer && this.ytPlayer.loadVideoById) {
      this.pendingYouTubeTrack = null;
      try {
        this.ytPlayer.loadVideoById({
          videoId: track.youtubeId,
          startSeconds: Math.floor(startSeconds),
        });
        this.ytPlayer.playVideo();
        this.ytPlayer.setPlaybackRate?.(this.state.playbackRate);
        this.state.isPlaying = true;
        this.publish();
      } catch {
        if (track.fallbackAudio && this.audioFallback) {
          this.currentMode = 'audio';
          this.assignAudioSourceSafely(this.audioFallback, track.fallbackAudio);
          this.audioFallback.play().catch(() => {});
        }
      }
    } else {
      this.pendingYouTubeTrack = { track, startSeconds };
      this.state.isBuffering = true;
      this.publish();
    }
  }

  public setCrossfadeSeconds(seconds: number) {
    const clamped = Math.max(0, Math.min(12, Math.round(seconds)));
    this.state.crossfadeSeconds = clamped;
    this.publish();
  }

  public setPlaybackRate(rate: number) {
    const allowed = [0.75, 1, 1.25, 1.5];
    const nextRate = allowed.includes(rate) ? rate : 1;
    this.state.playbackRate = nextRate;
    if (this.ytPlayer && this.ytReady) {
      try {
        this.ytPlayer.setPlaybackRate?.(nextRate);
      } catch {}
    }
    if (this.audioFallback) {
      this.audioFallback.playbackRate = nextRate;
    }
    this.publish();
  }

  public setSleepTimer(minutes: number | null) {
    this.state.sleepAtTrackEnd = false;
    if (!minutes || minutes <= 0) {
      this.state.sleepTimerEndAt = null;
      this.state.sleepTimerRemainingSec = null;
      this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
    } else {
      const endAt = Date.now() + minutes * 60 * 1000;
      this.state.sleepTimerEndAt = endAt;
      this.state.sleepTimerRemainingSec = minutes * 60;
    }
    this.publish();
  }

  public setSleepAtTrackEnd(enabled: boolean) {
    if (enabled) {
      this.state.sleepTimerEndAt = null;
      this.state.sleepTimerRemainingSec = null;
    }
    this.state.sleepAtTrackEnd = enabled;
    this.publish();
  }

  public togglePlayPause() {
    if (this.state.isPlaying) {
      this.pause();
    } else {
      this.resume();
    }
  }

  public pause() {
    this.endedAutoplayRequestId += 1;
    this.lastActiveWasPlaying = false;
    this.pendingNetworkResume = null;
    this.clearAutoRetryTimer(true);
    if (this.networkResumeTimer) {
      clearTimeout(this.networkResumeTimer);
      this.networkResumeTimer = null;
    }
    this.state.isReconnecting = false;
    this.state.isBuffering = false;
    this.state.errorMessage = null;
    this.state.interruptedPositionSec = undefined;
    this.clearActiveFade();
    this.clearOutgoingCrossfadeDeck();
    if (this.currentMode === 'youtube' && this.ytPlayer && this.ytReady) {
      try {
        this.ytPlayer.pauseVideo?.();
      } catch {}
    } else if (this.audioFallback) {
      this.audioFallback.pause();
    }
    this.state.isPlaying = false;
    this.persistCurrentTrackResume(true);
    this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
    this.publish();
  }

  public resume() {
    if (!this.state.currentTrack) return;
    this.endedAutoplayRequestId += 1;
    this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);

    if (this.currentMode === 'youtube') {
      if (this.ytPlayer && this.ytReady) {
        try {
          this.ytPlayer.playVideo?.();
          this.state.isPlaying = true;
          this.lastActiveWasPlaying = true;
          this.publish();
          return;
        } catch {}
      } else {
        this.playViaYouTubeIframe(this.state.currentTrack, this.state.currentTime);
        return;
      }
    }

    if (
      this.pendingNetworkResume ||
      (this.state.errorMessage && this.state.errorMessage !== 'Tap Play to start audio.') ||
      this.audioFallback?.error ||
      !this.audioFallback?.src
    ) {
      this.retryCurrentTrack();
      return;
    }

    if (this.audioFallback && this.audioFallback.src) {
      if (this.isCorsSafeAudioUrl(this.audioFallback.src)) {
        webAudioEqualizer.resumeIfSuspended().catch(() => {});
      }
      this.lastActiveWasPlaying = true;
      this.state.errorMessage = null;
      this.state.isPlaying = true;
      this.audioFallback.play().catch((err: any) => {
        if (err?.name === 'AbortError') return;
        if (err?.name === 'NotAllowedError') {
          this.state.isPlaying = false;
          this.state.errorMessage = 'Tap Play to start audio.';
          this.publish();
          return;
        }
        if (this.audioFallback && this.state.currentTrack) {
          void this.recoverAudioPlayback(this.audioFallback, this.state.currentTrack);
        }
      });
      this.publish();
    }
  }

  public seekTo(seconds: number, isFinal: boolean = true) {
    if (!Number.isFinite(seconds)) return;
    this.endedAutoplayRequestId += 1;
    this.clearActiveFade();
    this.clearOutgoingCrossfadeDeck();
    this.crossfadeTriggeredForTrackId = null;
    this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);

    const maxDuration = this.state.duration > 0 ? this.state.duration : (this.state.currentTrack?.duration || 300);
    const targetSeconds = Math.max(0, Math.min(seconds, maxDuration));
    this.state.currentTime = targetSeconds;
    if (this.state.currentTrack) {
      this.lastKnownActiveTrackId = this.state.currentTrack.id;
      this.lastKnownActiveTimeSec = targetSeconds;
      if (this.pendingNetworkResume?.track.id === this.state.currentTrack.id) {
        this.pendingNetworkResume.resumeSec = Math.floor(targetSeconds);
      }
      if (this.state.interruptedPositionSec !== undefined) {
        this.state.interruptedPositionSec = Math.floor(targetSeconds);
      }
    }
    if (isFinal) {
      const waitingForAudioLoad =
        this.currentMode === 'audio' &&
        (this.awaitingSrcAssignment ||
          this.awaitingMetadataLoadSeq !== 0 ||
          !this.audioFallback?.src ||
          this.audioFallback.readyState < 1);
      this.pendingInitialSeekSec = waitingForAudioLoad && targetSeconds > 2 ? targetSeconds : 0;
      this.pendingSeekAttempts = 0;
    }

    const mySeekGen = ++this.seekGeneration;
    this.isSeeking = true;
    if (this.seekDebounceTimeout) {
      clearTimeout(this.seekDebounceTimeout);
      this.seekDebounceTimeout = null;
    }

    if (isFinal) {
      let appliedSeek = false;
      if (this.currentMode === 'youtube' && this.ytPlayer && this.ytReady) {
        try {
          this.ytPlayer.seekTo?.(targetSeconds, true);
          appliedSeek = true;
        } catch {}
      } else if (this.audioFallback && this.audioFallback.src) {
        try {
          this.audioFallback.currentTime = targetSeconds;
          appliedSeek = true;
        } catch {}
      }
      if (!appliedSeek) {
        this.isSeeking = false;
      } else {
        this.seekDebounceTimeout = setTimeout(() => {
          if (this.seekGeneration === mySeekGen) {
            this.isSeeking = false;
            this.seekDebounceTimeout = null;
          }
        }, 700);
      }
    } else {
      // Safety fallback so aborted/unreleased scrubs never leave progress frozen
      this.seekDebounceTimeout = setTimeout(() => {
        if (this.seekGeneration === mySeekGen) {
          this.isSeeking = false;
          this.seekDebounceTimeout = null;
        }
      }, 2500);
    }
    this.publish();
  }

  public setEqualizerConfig(config: EqualizerConfig) {
    webAudioEqualizer.applyConfig(config);
  }

  public setFavoriteTrackIds(ids: Set<string>) {
    this.favoriteTrackIds = new Set(ids);
  }

  public setSmartShufflePreferred(enabled: boolean) {
    this.smartShufflePreferred = enabled;
    if (this.state.isShuffle) {
      this.setShuffleMode(enabled ? 'smart' : 'standard');
    }
  }

  public setShuffleMode(mode: ShuffleMode) {
    const prevMode = this.state.shuffleMode;
    this.state.shuffleMode = mode;
    this.state.isShuffle = mode !== 'off';
    if (mode === 'smart') this.smartShufflePreferred = true;
    if (mode === 'standard') this.smartShufflePreferred = false;

    if (mode === 'standard') {
      if (this.state.queue.length > 1) {
        if (!this.unshuffledQueue || prevMode !== 'standard') {
          this.unshuffledQueue = [...this.state.queue];
        }
        const shuffled = this.shuffleQueueKeepingCurrent(this.state.currentTrack, this.state.queue);
        this.state.queue = shuffled.queue;
        this.state.queueIndex = shuffled.queueIndex;
      }
    } else if (this.unshuffledQueue) {
      const restored = [...this.unshuffledQueue];
      this.state.queue = restored;
      this.state.queueIndex = this.state.currentTrack
        ? Math.max(0, restored.findIndex((t) => t.id === this.state.currentTrack!.id))
        : restored.length > 0
          ? 0
          : -1;
      this.unshuffledQueue = null;
    }

    this.publish();
  }

  public toggleShuffle() {
    if (this.state.shuffleMode === 'off') {
      this.setShuffleMode(this.smartShufflePreferred ? 'smart' : 'standard');
    } else {
      this.setShuffleMode('off');
    }
  }

  public cycleShuffleMode() {
    const order: ShuffleMode[] = ['off', 'smart', 'standard'];
    const idx = order.indexOf(this.state.shuffleMode);
    this.setShuffleMode(order[(idx + 1) % order.length]);
  }

  public resetSkipHistory() {
    this.recentlySkipped.clear();
    this.state.skippedTrackCount = 0;
    this.publish();
  }

  private recordTrackSkip(trackId: string) {
    const prev = this.recentlySkipped.get(trackId);
    this.recentlySkipped.set(trackId, {
      count: (prev?.count || 0) + 1,
      lastSkippedAt: Date.now(),
    });
    this.state.skippedTrackCount = this.recentlySkipped.size;
  }

  private recordTrackCompleted(trackId: string) {
    if (this.recentlySkipped.has(trackId)) {
      this.recentlySkipped.delete(trackId);
      this.state.skippedTrackCount = this.recentlySkipped.size;
    }
  }

  public cycleRepeatMode() {
    const order: Array<'off' | 'all' | 'one'> = ['off', 'all', 'one'];
    const idx = order.indexOf(this.state.repeatMode);
    this.state.repeatMode = order[(idx + 1) % order.length];
    this.publish();
  }

  public next(
    withFadeIn = false,
    isAutoAdvance = false,
    preselectedTrack?: Track,
    crossfadeDurationMs?: number
  ) {
    const playOpts = crossfadeDurationMs
      ? { keepOutgoingCrossfade: true, crossfadeDurationMs }
      : undefined;

    if (preselectedTrack) {
      if (this.state.queue.some((t) => t.id === preselectedTrack.id)) {
        this.playTrack(preselectedTrack, undefined, withFadeIn, undefined, playOpts);
      } else {
        this.playSuggestedTrack(preselectedTrack, withFadeIn, playOpts);
      }
      return;
    }

    if (this.state.queue.length === 0) {
      if (this.state.suggestedTracks.length > 0) {
        this.playSuggestedTrack(this.state.suggestedTracks[0], withFadeIn, playOpts);
      }
      return;
    }

    // Record skip penalty when user manually skips before track nears completion
    if (!isAutoAdvance && this.state.currentTrack) {
      const dur = this.state.duration || this.state.currentTrack.duration || 0;
      const threshold = dur > 0 ? Math.min(60, dur * 0.75) : 45;
      if (this.state.currentTime < threshold) {
        this.recordTrackSkip(this.state.currentTrack.id);
      }
    }

    if (this.state.shuffleMode === 'smart' && this.state.queue.length > 1) {
      if (this.state.queueIndex < this.state.queue.length - 1 || this.state.repeatMode === 'all' || isAutoAdvance) {
        const chosenIdx = pickSmartShuffleCandidate(
          this.state.queue,
          this.state.currentTrack?.id,
          {
            favoriteTrackIds: this.favoriteTrackIds,
            recentlySkipped: this.recentlySkipped,
            recentHistory: this.recentHistory,
          }
        );
        if (chosenIdx >= 0) {
          this.playTrack(this.state.queue[chosenIdx], undefined, withFadeIn, undefined, playOpts);
          return;
        }
      }
    }

    if (this.state.queueIndex >= 0 && this.state.queueIndex < this.state.queue.length - 1) {
      this.playTrack(this.state.queue[this.state.queueIndex + 1], undefined, withFadeIn, undefined, playOpts);
      return;
    }

    if (
      this.state.autoplayEnabled &&
      this.state.suggestedTracks.length > 0 &&
      this.state.repeatMode !== 'all'
    ) {
      this.playSuggestedTrack(this.state.suggestedTracks[0], withFadeIn, playOpts);
      return;
    }

    const nextIdx = (this.state.queueIndex + 1) % this.state.queue.length;
    const nextTrack = this.state.queue[nextIdx];
    this.playTrack(nextTrack, undefined, withFadeIn, undefined, playOpts);
  }

  public prev() {
    if (this.state.queue.length === 0) return;
    if (this.state.currentTime > 3) {
      this.seekTo(0);
      return;
    }
    const prevIdx = (this.state.queueIndex - 1 + this.state.queue.length) % this.state.queue.length;
    const prevTrack = this.state.queue[prevIdx];
    this.playTrack(prevTrack);
  }

  public setVolume(vol: number) {
    this.clearActiveFade();
    this.clearOutgoingCrossfadeDeck();
    const clamped = Math.max(0, Math.min(100, Math.round(vol)));
    this.state.volume = clamped;
    this.state.isMuted = clamped === 0;
    this.applyEffectiveVolume(clamped);
    this.publish();
  }

  public toggleMute() {
    this.clearActiveFade();
    this.clearOutgoingCrossfadeDeck();
    if (this.state.isMuted) {
      const restoredVol = this.state.volume > 0 ? this.state.volume : 80;
      this.state.volume = restoredVol;
      this.state.isMuted = false;
      this.applyEffectiveVolume(restoredVol);
    } else {
      this.state.isMuted = true;
      this.applyEffectiveVolume(0);
    }
    this.publish();
  }

  private handleTrackEnded() {
    const fullDuration = this.state.currentTrack?.duration || this.state.duration || 0;
    const mediaDur =
      this.audioFallback &&
      typeof this.audioFallback.duration === 'number' &&
      Number.isFinite(this.audioFallback.duration) &&
      this.audioFallback.duration > 30
        ? this.audioFallback.duration
        : 0;
    const authoritativeDur = mediaDur || fullDuration;
    const preservedTime = this.state.currentTrack
      ? this.getPreservedTrackPositionSec(this.state.currentTrack.id, this.audioFallback)
      : this.state.currentTime;

    if (
      this.currentMode === 'audio' &&
      this.audioFallback &&
      this.state.currentTrack &&
      authoritativeDur > 35 &&
      preservedTime > 5 &&
      preservedTime < authoritativeDur - 10
    ) {
      if (!this.adFreeOnly && this.state.currentTrack.youtubeId && typeof navigator !== 'undefined' && navigator.onLine !== false) {
        this.playViaYouTubeIframe(this.state.currentTrack, Math.floor(preservedTime));
        return;
      }
      void this.recoverAudioPlayback(this.audioFallback, this.state.currentTrack);
      return;
    }
    this.lastActiveWasPlaying = false;
    this.pendingNetworkResume = null;
    this.state.isReconnecting = false;
    this.state.interruptedPositionSec = undefined;

    if (this.state.currentTrack) {
      this.recordTrackCompleted(this.state.currentTrack.id);
    }

    if (this.state.sleepAtTrackEnd) {
      this.state.sleepAtTrackEnd = false;
      this.state.isPlaying = false;
      this.state.currentTime = 0;
      this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
      this.publish();
      return;
    }

    if (this.state.repeatMode === 'one' && this.state.currentTrack) {
      this.seekTo(0, true);
      this.resume();
    } else if (
      this.state.repeatMode === 'all' ||
      this.state.queueIndex < this.state.queue.length - 1 ||
      (this.state.shuffleMode === 'smart' && this.state.queue.length > 1) ||
      (this.state.autoplayEnabled && this.state.suggestedTracks.length > 0)
    ) {
      this.next(false, true);
    } else if ((this.state.autoplayEnabled || this.state.isRadioActive) && this.state.currentTrack) {
      const endedTrack = this.state.currentTrack;
      const reqId = this.activeExtractionRequestId;
      const autoplayReqId = ++this.endedAutoplayRequestId;
      musicNetworkClient
        .fetchUpNextSuggestions(
          endedTrack.youtubeId || endedTrack.id,
          `${endedTrack.title} ${endedTrack.artist}`,
          {
            artist: endedTrack.artist,
            title: endedTrack.title,
            vibe: endedTrack.vibe,
            tuner: this.state.radioTuner,
            excludeIds: this.state.queue.map((t) => t.youtubeId || t.id).filter(Boolean),
          }
        )
        .then((fetched) => {
          if (
            this.endedAutoplayRequestId !== autoplayReqId ||
            this.activeExtractionRequestId !== reqId ||
            this.state.currentTrack?.id !== endedTrack.id
          ) {
            return;
          }
          const queuedIds = new Set(this.state.queue.map((t) => t.id));
          const fresh = fetched.filter(
            (t) => t && !queuedIds.has(t.id) && isFullSongRecommendation(t)
          );
          if (fresh.length > 0) {
            this.state.suggestedTracks = fresh.slice(1);
            this.playSuggestedTrack(fresh[0]);
          } else {
            this.state.isPlaying = false;
            this.state.currentTime = 0;
            this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
            this.publish();
          }
        })
        .catch(() => {
          if (
            this.endedAutoplayRequestId === autoplayReqId &&
            this.activeExtractionRequestId === reqId &&
            this.state.currentTrack?.id === endedTrack.id
          ) {
            this.state.isPlaying = false;
            this.state.currentTime = 0;
            this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
            this.publish();
          }
        });
    } else {
      this.state.isPlaying = false;
      this.state.currentTime = 0;
      this.applyEffectiveVolume(this.state.isMuted ? 0 : this.state.volume);
      this.publish();
    }
  }

  public destroy() {
    this.flushPersistence();
    if (this.lifecycleCleanup) {
      this.lifecycleCleanup();
      this.lifecycleCleanup = null;
    }
    if (this.progressInterval) clearInterval(this.progressInterval);
    if (this.sleepInterval) clearInterval(this.sleepInterval);
    if (this.seekDebounceTimeout) clearTimeout(this.seekDebounceTimeout);
    if (this.networkResumeTimer) clearTimeout(this.networkResumeTimer);
    this.clearAutoRetryTimer(true);
    if (this.preloadNextAudio) {
      try {
        this.preloadNextAudio.removeAttribute('src');
        this.preloadNextAudio.load();
      } catch {}
      this.preloadNextAudio = null;
      this.preloadedNextUrl = '';
    }
    this.clearActiveFade();
    this.clearOutgoingCrossfadeDeck();
    if (this.audioFallback) {
      this.audioFallback.pause();
      this.audioFallback = null;
    }
    this.listeners.clear();
    this.progressListeners.clear();
  }
}

export const inAppPlayer = new InAppPlayerManager();
