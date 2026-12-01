import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ChevronDown,
  Clock,
  Headphones,
  Heart,
  ListMusic,
  Loader2,
  MessageSquareQuote,
  MoreVertical,
  Pause,
  Play,
  Repeat,
  Repeat1,
  Share2,
  Shuffle,
  SkipBack,
  SkipForward,
  Sliders,
  Video,
} from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { formatAudioQualityLabel, InAppPlayerState } from '../services/inAppPlayerManager';
import { fetchTrackLyrics, LyricsResult } from '../services/lyricsService';
import { TrackArtwork } from './TrackArtwork';

type LyricsThemeId = 'liquid-glass' | 'ambient-glow' | 'karaoke' | 'amoled' | 'editorial';

interface LyricsThemeSpec {
  id: LyricsThemeId;
  label: string;
}

const LYRICS_THEMES: LyricsThemeSpec[] = [
  { id: 'liquid-glass', label: 'Liquid Glass' },
  { id: 'ambient-glow', label: 'Ambient Glow' },
  { id: 'karaoke', label: 'Karaoke' },
  { id: 'amoled', label: 'AMOLED' },
  { id: 'editorial', label: 'Editorial' },
];

const LYRICS_THEME_KEY = 'fm_lyrics_theme_v1';

function loadLyricsTheme(): LyricsThemeId {
  try {
    const raw = localStorage.getItem(LYRICS_THEME_KEY) as LyricsThemeId | null;
    if (raw && LYRICS_THEMES.some((t) => t.id === raw)) return raw;
  } catch {}
  return 'liquid-glass';
}

interface SyncedDisplayLine {
  timeSec: number;
  text: string;
}

function formatTimeSec(totalSeconds: number): string {
  const s = Math.max(0, Math.floor(totalSeconds || 0));
  const mins = Math.floor(s / 60);
  const secs = s % 60;
  return `${mins}:${secs.toString().padStart(2, '0')}`;
}

function buildFallbackSyncedLines(track: Track, totalDurationSec: number): SyncedDisplayLine[] {
  const safeDur = Math.max(totalDurationSec || track.duration || 180, 120);
  if (track.lyrics && track.lyrics.length > 0) {
    const step = Math.max(3.5, (safeDur * 0.88) / track.lyrics.length);
    return track.lyrics.map((text, idx) => ({
      timeSec: Math.min(safeDur - 1, Math.round(idx * step)),
      text,
    }));
  }
  const vibe = track.vibe || 'Curated';
  const cues: Array<[number, string]> = [
    [0.0, `♪  ${track.title}`],
    [0.06, `${track.artist}  •  ${vibe}`],
    [0.14, '[Intro]  Atmospheric opening & percussion groove'],
    [0.24, '[Verse 1]  Vocals enter over the main chord progression'],
    [0.36, '[Pre-Chorus]  Harmony swells & sub-bass lifts'],
    [0.47, '[Chorus]  Hook drop — full arrangement peak'],
    [0.59, '[Verse 2]  Rhythmic cadence & layered backing textures'],
    [0.71, '[Bridge]  Stripped-back ambient breakdown'],
    [0.82, '[Final Chorus]  Climax refrain with dynamic accents'],
    [0.92, '[Outro]  Clean decay into ending bars'],
  ];
  return cues.map(([pct, text]) => ({
    timeSec: Math.round(safeDur * pct),
    text,
  }));
}

interface NowPlayingModalProps {
  state: InAppPlayerState;
  isFavorite: boolean;
  eqActive: boolean;
  onDismiss: () => void;
  onTogglePlay: () => void;
  onSeek: (seconds: number, isFinal?: boolean) => void;
  onNext: () => void;
  onPrev: () => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onOpenSleepTimer: () => void;
  onOpenEqualizer: () => void;
  onOpenQueue: () => void;
  onToggleFavorite: () => void;
  onShareTrack: (track: Track) => void;
  onOpenOverflowMenu: (track: Track) => void;
  onRetryTrack: () => void;
}

export function NowPlayingModal({
  state,
  isFavorite,
  eqActive,
  onDismiss,
  onTogglePlay,
  onSeek,
  onNext,
  onPrev,
  onToggleShuffle,
  onCycleRepeat,
  onOpenSleepTimer,
  onOpenEqualizer,
  onOpenQueue,
  onToggleFavorite,
  onShareTrack,
  onOpenOverflowMenu,
  onRetryTrack,
}: NowPlayingModalProps) {
  const track = state.currentTrack;
  const [mediaMode, setMediaMode] = useState<'audio' | 'video'>('audio');
  const [showSyncedLyrics, setShowSyncedLyrics] = useState(false);
  const [lyricsTheme, setLyricsTheme] = useState<LyricsThemeId>(() => loadLyricsTheme());
  const [lyricsData, setLyricsData] = useState<LyricsResult | null>(null);
  const [isScrubbing, setIsScrubbing] = useState(false);
  const [scrubSec, setScrubSec] = useState(0);
  const activeLineRef = useRef<HTMLButtonElement | null>(null);

  const handleSelectLyricsTheme = (id: LyricsThemeId) => {
    setLyricsTheme(id);
    try {
      localStorage.setItem(LYRICS_THEME_KEY, id);
    } catch {}
  };

  const effectiveDuration = Math.max(state.duration || track?.duration || 210, 1);
  const displayTime = isScrubbing ? scrubSec : Math.min(state.currentTime, effectiveDuration);

  useEffect(() => {
    if (!track) return;
    let cancelled = false;
    setLyricsData(null);
    fetchTrackLyrics({
      title: track.title,
      artist: track.artist,
      duration: track.duration || Math.round(state.duration || 0),
      fallbackLyrics: track.lyrics,
    }).then((res) => {
      if (!cancelled) setLyricsData(res);
    });
    return () => {
      cancelled = true;
    };
  }, [track?.id]);

  const isTrueSynced = Boolean(lyricsData?.found && lyricsData.syncedLines.length > 0);

  const syncedLines = useMemo<SyncedDisplayLine[]>(() => {
    if (!track) return [];
    if (lyricsData?.found && lyricsData.syncedLines.length > 0) {
      return [...lyricsData.syncedLines]
        .map((l) => ({ timeSec: l.time, text: l.text }))
        .sort((a, b) => a.timeSec - b.timeSec);
    }
    if (lyricsData?.found && lyricsData.plainLines.length > 0) {
      const step = Math.max(3.5, (effectiveDuration * 0.88) / lyricsData.plainLines.length);
      return lyricsData.plainLines.map((text, idx) => ({
        timeSec: Math.min(effectiveDuration - 1, Math.round(idx * step)),
        text,
      }));
    }
    return buildFallbackSyncedLines(track, effectiveDuration);
  }, [effectiveDuration, lyricsData, track]);

  const activeLineIdx = useMemo(() => {
    let idx = -1;
    const t = state.currentTime + 0.15;
    for (let i = 0; i < syncedLines.length; i++) {
      if (t >= syncedLines[i].timeSec) {
        idx = i;
      } else {
        break;
      }
    }
    return idx;
  }, [state.currentTime, syncedLines]);

  useEffect(() => {
    if (showSyncedLyrics && activeLineIdx >= 0 && activeLineRef.current) {
      activeLineRef.current.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }, [activeLineIdx, showSyncedLyrics]);

  if (!track) return null;

  const uniqueSugCount = state.suggestedTracks.filter(
    (s) => !state.queue.some((q) => q.id === s.id)
  ).length;
  const nextCount = state.queue.length + uniqueSugCount;
  const pct = Math.max(0, Math.min(100, (displayTime / effectiveDuration) * 100));

  return (
    <div
      className="fixed inset-0 z-50 flex flex-col justify-between overflow-hidden"
      style={{
        background:
          'linear-gradient(180deg, var(--fm-ambient-top, #161A2C) 0%, var(--fm-ambient-mid, #090A10) 46%, #000000 100%)',
      }}
    >
      {/* Safe top inset only when custom frameless title bar overlaps content */}
      <div
        className={`${
          typeof window !== 'undefined' &&
          Boolean((window as any)?.fmDesktop?.isElectron) &&
          !(window as any)?.fmDesktop?.hasNativeTitleBar
            ? 'pt-10'
            : 'pt-5'
        } px-6 md:px-10 max-w-2xl w-full mx-auto flex flex-col h-full pb-5`}
      >
        {/* 1. Top Bar */}
        <div className="flex items-center justify-between">
          <button
            onClick={onDismiss}
            className="w-10 h-10 rounded-full bg-white/10 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 transition"
          >
            <ChevronDown className="w-5 h-5" />
          </button>

          {/* Audio / Video Mode Switcher Pill */}
          <div className="flex items-center rounded-full bg-white/10 border border-white/10 p-1">
            <button
              onClick={() => setMediaMode('audio')}
              className={`flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-semibold transition ${
                mediaMode === 'audio'
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                  : 'text-white/75 hover:text-white'
              }`}
            >
              <Headphones className="w-3.5 h-3.5" />
              Audio
            </button>
            <button
              onClick={() => {
                setMediaMode('video');
                setShowSyncedLyrics(false);
              }}
              className={`flex items-center gap-1.5 px-3.5 py-1.5 rounded-full text-xs font-semibold transition ${
                mediaMode === 'video'
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                  : 'text-white/75 hover:text-white'
              }`}
            >
              <Video className="w-3.5 h-3.5" />
              Video
            </button>
          </div>

          <button
            onClick={() => onOpenOverflowMenu(track)}
            className="w-10 h-10 rounded-full bg-white/10 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 transition"
          >
            <MoreVertical className="w-[18px] h-[18px]" />
          </button>
        </div>

        {/* 2. Centerpiece Artwork <-> Interactive Synced Lyrics */}
        <div className="flex-1 min-h-0 flex items-center justify-center my-5">
          {showSyncedLyrics ? (
            <div
              className={`w-full h-full max-h-[430px] rounded-[24px] p-4 md:p-5 flex flex-col gap-3 transition-all ${
                lyricsTheme === 'liquid-glass'
                  ? 'fm-liquid-glass'
                  : lyricsTheme === 'amoled'
                  ? 'bg-black border border-white/15'
                  : lyricsTheme === 'editorial'
                  ? 'bg-[#121014]/90 border border-white/10 font-serif'
                  : lyricsTheme === 'karaoke'
                  ? 'bg-black/45 border border-[var(--fm-accent-border)] backdrop-blur-2xl'
                  : 'bg-black/30 border border-white/10 backdrop-blur-xl'
              }`}
              style={
                lyricsTheme === 'ambient-glow'
                  ? {
                      boxShadow:
                        'inset 0 0 60px rgba(var(--fm-accent-rgb), 0.16), 0 24px 60px rgba(0, 0, 0, 0.45)',
                    }
                  : undefined
              }
            >
              {/* Header + Lyrics Theme Picker */}
              <div className="flex flex-col gap-2 shrink-0">
                <div className="flex items-center justify-between text-[11px] font-semibold">
                  <span className="text-[var(--fm-accent)]">
                    {isTrueSynced ? 'Time-synced • Tap line to seek' : 'Auto-timed • Tap line to seek'}
                  </span>
                  {lyricsData?.provider && (
                    <span className="text-white/60">{lyricsData.provider}</span>
                  )}
                </div>

                <div className="flex items-center gap-1.5 overflow-x-auto scrollbar-none pb-0.5">
                  {LYRICS_THEMES.map((themeItem) => {
                    const activeTheme = lyricsTheme === themeItem.id;
                    return (
                      <button
                        key={themeItem.id}
                        type="button"
                        onClick={() => handleSelectLyricsTheme(themeItem.id)}
                        className={`shrink-0 px-3 py-1 rounded-full text-[11px] font-semibold border transition ${
                          activeTheme
                            ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent shadow-sm'
                            : 'bg-white/8 text-white/75 border-white/12 hover:bg-white/15 hover:text-white'
                        }`}
                      >
                        {themeItem.label}
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Scrollable Lines */}
              <div className="flex-1 min-h-0 overflow-y-auto space-y-2 pr-1">
                {activeLineIdx === -1 && syncedLines.length > 0 && (
                  <div className="px-3 py-1.5 text-xs font-medium tracking-widest text-[var(--fm-accent)]/80">
                    • • •  Instrumental intro
                  </div>
                )}

                {syncedLines.map((line, idx) => {
                  const isCurrent = idx === activeLineIdx;
                  const dist = activeLineIdx >= 0 ? Math.abs(idx - activeLineIdx) : idx + 1;
                  const opacity = isCurrent ? 1 : dist === 1 ? 0.62 : 0.34;

                  const activeContainerClass =
                    lyricsTheme === 'karaoke'
                      ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-lg'
                      : lyricsTheme === 'liquid-glass'
                      ? 'bg-white/14 border border-white/25 shadow-[inset_0_1px_0_rgba(255,255,255,0.35)]'
                      : lyricsTheme === 'amoled'
                      ? 'bg-white/10 border border-white/20'
                      : lyricsTheme === 'editorial'
                      ? 'border-l-2 border-[var(--fm-accent)] pl-3.5 bg-white/5'
                      : 'bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)]';

                  const activeTextClass =
                    lyricsTheme === 'karaoke'
                      ? 'text-[19px] font-extrabold text-[var(--fm-accent-fg)]'
                      : lyricsTheme === 'editorial'
                      ? 'text-[20px] font-bold text-white tracking-wide'
                      : 'text-[19px] font-bold text-white';

                  return (
                    <button
                      key={`${line.timeSec}_${idx}`}
                      ref={isCurrent ? activeLineRef : undefined}
                      onClick={() => onSeek(line.timeSec, true)}
                      className={`w-full text-left flex items-center justify-between gap-3 px-3.5 py-2.5 rounded-[14px] transition-all ${
                        isCurrent ? activeContainerClass : 'hover:bg-white/5 border border-transparent'
                      }`}
                    >
                      <span
                        style={{ opacity }}
                        className={`leading-snug transition-all ${
                          isCurrent
                            ? activeTextClass
                            : lyricsTheme === 'editorial'
                            ? 'text-[16px] font-normal text-white'
                            : 'text-[15px] font-medium text-white'
                        }`}
                      >
                        {line.text}
                      </span>
                      <span
                        className={`text-[11px] shrink-0 ${
                          isCurrent
                            ? lyricsTheme === 'karaoke'
                              ? 'text-[var(--fm-accent-fg)]/80 font-bold'
                              : 'text-[var(--fm-accent)] font-semibold'
                            : 'text-white/40'
                        }`}
                      >
                        {formatTimeSec(line.timeSec)}
                      </span>
                    </button>
                  );
                })}
              </div>
            </div>
          ) : mediaMode === 'video' ? (
            <div className="w-full max-w-[460px] rounded-[22px] overflow-hidden bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] shadow-2xl">
              <div className="relative aspect-video w-full">
                <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                <div
                  className="absolute inset-0"
                  style={{
                    background:
                      'linear-gradient(180deg, rgba(0,0,0,0.08) 0%, rgba(0,0,0,0.78) 100%)',
                  }}
                />
                <span className="absolute top-3 left-3 px-3 py-1 rounded-full bg-black/70 text-[10px] font-bold tracking-wider text-[var(--fm-accent)]">
                  {state.isPlaying ? 'AUDIO-VIDEO SYNC' : 'VIDEO PAUSED'}
                </span>
                <div className="absolute bottom-3 left-4 right-4 flex items-center justify-between text-xs text-white/90">
                  <span>{formatAudioQualityLabel(state.streamMimeType, state.streamBitrate)}</span>
                  <span className="text-white/60">{state.streamSource || 'Adaptive'}</span>
                </div>
              </div>
            </div>
          ) : (
            <div className="w-full max-w-[330px] md:max-w-[360px] aspect-square rounded-[22px] overflow-hidden shadow-2xl border border-white/10">
              <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
            </div>
          )}
        </div>

        {/* Inline Error Recovery Banner */}
        {state.errorMessage && (
          <div className="mb-3 rounded-[16px] bg-rose-500/20 border border-rose-500/40 px-4 py-2.5 flex items-center justify-between gap-3">
            <span className="text-xs text-white truncate">{state.errorMessage}</span>
            <button
              onClick={onRetryTrack}
              className="shrink-0 px-3 py-1 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold"
            >
              Retry
            </button>
          </div>
        )}

        {/* 3. Track Title, Artist + Share & Favorite Pills */}
        <div className="flex items-center justify-between gap-4 mb-4">
          <div className="min-w-0 flex-1">
            <div className="text-[22px] font-bold text-white truncate">{track.title}</div>
            <div className="text-[15px] text-[var(--fm-text-muted)] truncate mt-0.5">
              {track.artist}
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              onClick={() => onShareTrack(track)}
              className="px-3.5 py-2.5 rounded-full bg-white/10 border border-white/10 text-white hover:bg-white/20 transition"
              title="Share"
            >
              <Share2 className="w-[18px] h-[18px]" />
            </button>
            <button
              onClick={onToggleFavorite}
              className={`px-4 py-2.5 rounded-full border transition ${
                isFavorite
                  ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                  : 'bg-white/10 border-white/10 text-white hover:bg-white/20'
              }`}
              title="Favorite"
            >
              <Heart className={`w-[18px] h-[18px] ${isFavorite ? 'fill-current' : ''}`} />
            </button>
          </div>
        </div>

        {/* 4. Interactive Seekbar */}
        <div className="mb-4">
          <div className="relative flex items-center">
            <input
              type="range"
              min={0}
              max={effectiveDuration}
              step={1}
              value={displayTime}
              onMouseDown={() => setIsScrubbing(true)}
              onTouchStart={() => setIsScrubbing(true)}
              onChange={(e) => {
                const v = Number(e.target.value);
                setScrubSec(v);
                setIsScrubbing(true);
                onSeek(v, false);
              }}
              onMouseUp={(e) => {
                const v = Number((e.target as HTMLInputElement).value);
                setIsScrubbing(false);
                onSeek(v, true);
              }}
              onTouchEnd={(e) => {
                const v = Number((e.target as HTMLInputElement).value);
                setIsScrubbing(false);
                onSeek(v, true);
              }}
              className="w-full h-1.5 rounded-full appearance-none cursor-pointer bg-white/20 accent-[var(--fm-accent)]"
              style={{
                background: `linear-gradient(to right, var(--fm-accent) ${pct}%, rgba(255,255,255,0.2) ${pct}%)`,
              }}
            />
          </div>
          <div className="flex items-center justify-between text-xs text-[var(--fm-text-muted)] mt-1.5">
            <span>{formatTimeSec(displayTime)}</span>
            <span>{formatTimeSec(effectiveDuration)}</span>
          </div>
        </div>

        {/* 5. Expressive Hero Playback Controls */}
        <div className="flex items-center justify-center gap-5 mb-5">
          <button
            onClick={onPrev}
            className="w-14 h-14 rounded-[18px] bg-white/12 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 active:scale-95 transition"
          >
            <SkipBack className="w-6 h-6 fill-current" />
          </button>

          <button
            onClick={onTogglePlay}
            className="w-[92px] h-16 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-xl flex items-center justify-center hover:brightness-105 active:scale-95 transition"
          >
            {state.isBuffering ? (
              <Loader2 className="w-6 h-6 animate-spin" />
            ) : state.isPlaying ? (
              <Pause className="w-7 h-7 fill-current" />
            ) : (
              <Play className="w-7 h-7 fill-current ml-0.5" />
            )}
          </button>

          <button
            onClick={onNext}
            className="w-14 h-14 rounded-[18px] bg-white/12 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 active:scale-95 transition"
          >
            <SkipForward className="w-6 h-6 fill-current" />
          </button>
        </div>

        {/* 6. Utility Row + Up Next Pill */}
        <div className="flex items-center justify-between max-w-md w-full mx-auto mb-3">
          <button
            onClick={onOpenEqualizer}
            title="Equalizer"
            className={`w-11 h-11 rounded-[14px] border flex items-center justify-center transition ${
              eqActive
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
            }`}
          >
            <Sliders className="w-5 h-5" />
          </button>

          <button
            onClick={onOpenSleepTimer}
            title="Sleep Timer"
            className={`w-11 h-11 rounded-[14px] border flex items-center justify-center transition ${
              state.sleepTimerRemainingSec !== null
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
            }`}
          >
            <Clock className="w-5 h-5" />
          </button>

          <button
            onClick={onToggleShuffle}
            title="Shuffle"
            className={`w-11 h-11 rounded-[14px] border flex items-center justify-center transition ${
              state.isShuffle
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
            }`}
          >
            <Shuffle className="w-5 h-5" />
          </button>

          <button
            onClick={() => setShowSyncedLyrics((v) => !v)}
            title="Synced Lyrics"
            className={`w-11 h-11 rounded-[14px] border flex items-center justify-center transition ${
              showSyncedLyrics
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
            }`}
          >
            <MessageSquareQuote className="w-5 h-5" />
          </button>

          <button
            onClick={onCycleRepeat}
            title="Repeat"
            className={`w-11 h-11 rounded-[14px] border flex items-center justify-center transition ${
              state.repeatMode !== 'off'
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
            }`}
          >
            {state.repeatMode === 'one' ? (
              <Repeat1 className="w-5 h-5" />
            ) : (
              <Repeat className="w-5 h-5" />
            )}
          </button>
        </div>

        <div className="flex justify-center">
          <button
            onClick={onOpenQueue}
            className="flex items-center gap-2 px-4 py-1.5 rounded-full bg-white/10 border border-white/10 text-xs font-medium text-[var(--fm-text)] hover:bg-white/15 transition"
          >
            <ListMusic className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
            <span>Up Next ({nextCount})</span>
          </button>
        </div>
      </div>
    </div>
  );
}
