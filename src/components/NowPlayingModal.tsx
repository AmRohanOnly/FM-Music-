import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown,
  Ban,
  Check,
  ChevronDown,
  Copy,
  Headphones,
  Heart,
  Languages,
  ListMusic,
  Loader2,
  MessageSquareQuote,
  MoreHorizontal,
  MoreVertical,
  Music,
  Pause,
  Pencil,
  Play,
  Radio,
  Repeat,
  Repeat1,
  Search,
  Share2,
  Shuffle,
  SkipBack,
  SkipForward,
  Sliders,
  ThumbsDown,
  Video,
  Volume1,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { formatAudioQualityLabel, inAppPlayer, InAppPlayerState } from '../services/inAppPlayerManager';
import {
  ArtworkStyle,
  LyricsAlignMode,
  LyricsFontScale,
  PlayerCustomization,
  blockArtist,
  clearCustomLyrics,
  getBlockedArtists,
  getCustomLyrics,
  isTrackDisliked,
  saveCustomLyrics,
  toggleDislikeTrack,
  unblockArtist,
} from '../services/libraryStore';
import { fetchTrackLyrics, LyricsLanguageMode, LyricsResult } from '../services/lyricsService';
import { DesktopLyricsEditor, formatLrcTimestamp } from './DesktopLyricsEditor';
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

const LYRICS_LANGUAGES: Array<{ id: LyricsLanguageMode; label: string }> = [
  { id: 'original', label: 'Original' },
  { id: 'hinglish', label: 'Hinglish' },
  { id: 'hindi', label: 'Hindi' },
  { id: 'english', label: 'English' },
];

const LYRICS_THEME_KEY = 'fm_lyrics_theme_v1';
const LYRICS_LANG_KEY = 'fm_lyrics_lang_v1';

function loadLyricsTheme(): LyricsThemeId {
  try {
    const raw = localStorage.getItem(LYRICS_THEME_KEY) as LyricsThemeId | null;
    if (raw && LYRICS_THEMES.some((t) => t.id === raw)) return raw;
  } catch {}
  return 'amoled';
}

function loadLyricsLang(): LyricsLanguageMode {
  try {
    const raw = localStorage.getItem(LYRICS_LANG_KEY) as LyricsLanguageMode | null;
    if (raw && LYRICS_LANGUAGES.some((l) => l.id === raw)) return raw;
  } catch {}
  return 'original';
}

interface SyncedDisplayLine {
  timeSec: number;
  text: string;
  words?: Array<{ time: number; endTime: number; text: string }>;
}

function formatTimeSec(totalSeconds: number): string {
  const s = Math.max(0, Math.floor(totalSeconds || 0));
  const mins = Math.floor(s / 60);
  const secs = s % 60;
  return `${mins}:${secs.toString().padStart(2, '0')}`;
}

function parseCustomLrc(rawLrc: string): LyricsResult {
  const lines = rawLrc.replace(/\r\n/g, '\n').split('\n');
  let offsetMs = 0;
  for (const raw of lines) {
    const offMatch = raw.trim().match(/^\[offset:\s*(-?\d+)\s*\]$/i);
    if (offMatch) {
      offsetMs = parseInt(offMatch[1], 10) || 0;
    }
  }

  const syncedLines: Array<{ time: number; text: string }> = [];
  const plainLines: string[] = [];
  const metaRe = /^\[(ti|ar|al|au|by|offset|length|re|ve|id|la|tool):.*\]$/i;
  const tagRe = /\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/g;

  for (const raw of lines) {
    const trimmed = raw.trim();
    if (!trimmed || metaRe.test(trimmed)) continue;
    const matches = Array.from(trimmed.matchAll(tagRe));
    if (matches.length > 0) {
      const content = trimmed.replace(tagRe, '').trim();
      for (const m of matches) {
        const mins = parseInt(m[1], 10);
        const secs = parseInt(m[2], 10);
        if (!Number.isFinite(mins) || !Number.isFinite(secs) || secs >= 60) continue;
        let fracMs = 0;
        if (m[3]) {
          if (m[3].length === 1) fracMs = parseInt(m[3], 10) * 100;
          else if (m[3].length === 2) fracMs = parseInt(m[3], 10) * 10;
          else fracMs = parseInt(m[3].slice(0, 3), 10);
        }
        const timeSec = Math.max(0, (mins * 60_000 + secs * 1000 + fracMs + offsetMs) / 1000);
        if (content) {
          syncedLines.push({ time: timeSec, text: content });
        }
      }
    } else if (!/^\[[a-z][a-z0-9\s\-/'&()]{0,36}\]$/i.test(trimmed)) {
      plainLines.push(trimmed);
    }
  }

  syncedLines.sort((a, b) => a.time - b.time);
  return {
    found: syncedLines.length > 0 || plainLines.length > 0,
    provider: 'Custom (Edited)',
    syncedLines,
    plainLines,
  };
}

function serializeLinesToLrc(lines: SyncedDisplayLine[], isSynced: boolean): string {
  if (lines.length === 0) return '';
  if (isSynced) {
    return lines
      .map((l) => `${formatLrcTimestamp(l.timeSec * 1000)} ${l.text}`)
      .join('\n');
  }
  return lines.map((l) => l.text).join('\n');
}

function ScallopedBufferingSpinner() {
  return (
    <svg
      viewBox="0 0 32 32"
      className="w-6 h-6 animate-spin motion-reduce:animate-none"
      aria-hidden="true"
    >
      <path
        fill="currentColor"
        opacity="0.28"
        d="M16 2.2c1.25 0 2.08 1.24 2.75 2.07.67.83 1.98.66 2.98 1.15s1.47 1.72 1.72 2.76c.25 1.04 1.48 1.54 2.13 2.38.65.84.5 2.15.27 3.2-.23 1.05.6 2.07.82 3.12.22 1.05-.5 2.15-1.15 2.99-.65.84-.36 2.11-.95 2.99-.59.88-1.8 1.38-2.63 2.04-.83.66-1.16 1.94-2.16 2.43-1 .49-2.22.02-3.28.02s-2.28.47-3.28-.02c-1-.49-1.33-1.77-2.16-2.43-.83-.66-2.04-1.16-2.63-2.04-.59-.88-.3-2.15-.95-2.99-.65-.84-1.37-1.94-1.15-2.99.22-1.05 1.05-2.07.82-3.12-.23-1.05-.38-2.36.27-3.2.65-.84 1.88-1.34 2.13-2.38.25-1.04.72-2.27 1.72-2.76 1-.49 2.31-.32 2.98-1.15.67-.83 1.5-2.07 2.75-2.07Z"
      />
      <circle
        cx="16"
        cy="16"
        r="9.5"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.4"
        strokeLinecap="round"
        strokeDasharray="17 44"
      />
    </svg>
  );
}

function buildFallbackSyncedLines(track: Track, totalDurationSec: number): SyncedDisplayLine[] {
  const safeDur = Math.max(totalDurationSec || track.duration || 180, 120);
  if (track.lyrics && track.lyrics.length > 0) {
    const introOffsetSec = Math.min(10, Math.round(safeDur * 0.06));
    const usableDur = Math.max(safeDur - introOffsetSec, 60);
    const step = Math.max(3.5, (usableDur * 0.88) / track.lyrics.length);
    return track.lyrics.map((text, idx) => ({
      timeSec: Math.min(safeDur - 1, Math.round(introOffsetSec + idx * step)),
      text,
    }));
  }
  return [];
}

interface NowPlayingModalProps {
  state: InAppPlayerState;
  isFavorite: boolean;
  eqActive: boolean;
  artworkStyle?: ArtworkStyle;
  showVisualizer?: boolean;
  lyricsFontScale?: LyricsFontScale;
  lyricsAlign?: LyricsAlignMode;
  lyricsOffsetMs?: number;
  toggleLyricsSignal?: number;
  onChangeLyricsPrefs?: (
    patch: Partial<Pick<PlayerCustomization, 'lyricsFontScale' | 'lyricsAlign' | 'lyricsOffsetMs'>>
  ) => void;
  onDismiss: () => void;
  onTogglePlay: () => void;
  onSeek: (seconds: number, isFinal?: boolean) => void;
  onNext: () => void;
  onPrev: () => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onStartRadio: () => void;
  onVolumeChange: (volume: number) => void;
  onToggleMute: () => void;
  onOpenEqualizer: () => void;
  onOpenQueue: () => void;
  onToggleFavorite: () => void;
  onShareTrack: (track: Track) => void;
  onOpenOverflowMenu: (track: Track) => void;
  onRetryTrack: () => void;
  onOpenArtist?: (artistName: string) => void;
}

type RecoveryAwarePlayerState = InAppPlayerState & {
  isReconnecting?: boolean;
  interruptedPositionSec?: number;
  reconnectAttempt?: number;
};

function isTopmostDialog(el: HTMLElement | null): boolean {
  if (!el || typeof document === 'undefined') return true;
  const dialogs = document.querySelectorAll('[role="dialog"][aria-modal="true"]');
  if (dialogs.length === 0) return true;
  return dialogs[dialogs.length - 1] === el;
}

async function copyTextWithFallback(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fall back to execCommand below on restricted origins
  }
  try {
    const area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.opacity = '0';
    document.body?.appendChild(area);
    area.select();
    const ok = document.execCommand('copy');
    if (area.parentNode) area.parentNode.removeChild(area);
    return ok;
  } catch {
    return false;
  }
}

export function NowPlayingModal({
  state,
  isFavorite,
  eqActive,
  artworkStyle = 'card',
  showVisualizer = true,
  lyricsFontScale = 'large',
  lyricsAlign = 'left',
  lyricsOffsetMs = 0,
  toggleLyricsSignal = 0,
  onChangeLyricsPrefs,
  onDismiss,
  onTogglePlay,
  onSeek,
  onNext,
  onPrev,
  onToggleShuffle,
  onCycleRepeat,
  onStartRadio,
  onVolumeChange,
  onToggleMute,
  onOpenEqualizer,
  onOpenQueue,
  onToggleFavorite,
  onShareTrack,
  onOpenOverflowMenu,
  onRetryTrack,
  onOpenArtist,
}: NowPlayingModalProps) {
  const recoveryState = state as RecoveryAwarePlayerState;
  const track = state.currentTrack;
  const [mediaMode, setMediaMode] = useState<'audio' | 'video'>('audio');
  const [showSyncedLyrics, setShowSyncedLyrics] = useState(false);
  const [showLyricsOptions, setShowLyricsOptions] = useState(false);
  const [lyricsRefreshTick, setLyricsRefreshTick] = useState(0);
  const [lyricsTheme, setLyricsTheme] = useState<LyricsThemeId>(() => loadLyricsTheme());
  const [lyricsLang, setLyricsLang] = useState<LyricsLanguageMode>(() => loadLyricsLang());
  const [lyricsLoading, setLyricsLoading] = useState(false);
  const [lyricsData, setLyricsData] = useState<LyricsResult | null>(null);
  const [manualLyricsQuery, setManualLyricsQuery] = useState<{
    trackId: string;
    title: string;
    artist: string;
  } | null>(null);
  const [lyricsTitleInput, setLyricsTitleInput] = useState('');
  const [lyricsArtistInput, setLyricsArtistInput] = useState('');
  const [copiedLyrics, setCopiedLyrics] = useState(false);
  const [autoScrollEnabled, setAutoScrollEnabled] = useState(true);
  const [showLyricsEditor, setShowLyricsEditor] = useState(false);
  const [customLyricsRev, setCustomLyricsRev] = useState(0);
  const [showTrackMenu, setShowTrackMenu] = useState(false);
  const [isDisliked, setIsDisliked] = useState(() => (track ? isTrackDisliked(track.id) : false));
  const [isArtistBlockedState, setIsArtistBlockedState] = useState(() => {
    if (!track?.artist) return false;
    const norm = track.artist.trim().toLowerCase();
    return getBlockedArtists().some((a) => a === norm || norm.includes(a));
  });
  const [isScrubbing, setIsScrubbing] = useState(false);
  const [scrubSec, setScrubSec] = useState(0);
  const [dragY, setDragY] = useState(0);
  const [isDraggingSheet, setIsDraggingSheet] = useState(false);
  const dialogRef = useRef<HTMLDivElement | null>(null);
  const activeLineRef = useRef<HTMLButtonElement | null>(null);
  const lyricsScrollRef = useRef<HTMLDivElement | null>(null);
  const trackMenuRef = useRef<HTMLDivElement | null>(null);
  const programmaticScrollTimerRef = useRef<number | null>(null);
  const isProgrammaticScrollRef = useRef(false);
  const pointerScrubRef = useRef(false);
  const copiedTimerRef = useRef<number | null>(null);
  const prevTrackIdRef = useRef<string | undefined>(track?.id);
  const lastPublishedTimeRef = useRef<number>(state.currentTime);

  const swipeRef = useRef<{
    active: boolean;
    dragging: boolean;
    startX: number;
    startY: number;
    startTime: number;
    lastY: number;
  }>({ active: false, dragging: false, startX: 0, startY: 0, startTime: 0, lastY: 0 });

  const beginSheetDrag = (clientX: number, clientY: number, target: HTMLElement | null, allowInteractiveParent: boolean) => {
    if (!target) return;
    if (target.closest('input, select, textarea')) return;
    if (!allowInteractiveParent && target.closest('button, a')) return;
    const scrollParent = target.closest('[data-lyrics-scroll="true"], [data-sheet-scroll="true"]') as HTMLElement | null;
    if (scrollParent && scrollParent.scrollTop > 2) return;
    swipeRef.current = {
      active: true,
      dragging: false,
      startX: clientX,
      startY: clientY,
      startTime: performance.now(),
      lastY: 0,
    };
  };

  const updateSheetDrag = (clientX: number, clientY: number) => {
    const st = swipeRef.current;
    if (!st.active) return false;
    const dx = clientX - st.startX;
    const dy = clientY - st.startY;
    if (!st.dragging) {
      if (dy > 10 && Math.abs(dy) > Math.abs(dx) * 1.25) {
        st.dragging = true;
        setIsDraggingSheet(true);
      } else if (Math.abs(dx) > 14 || dy < -10) {
        st.active = false;
        return false;
      } else {
        return false;
      }
    }
    const clamped = Math.max(0, dy);
    st.lastY = clamped;
    setDragY(clamped);
    return true;
  };

  const endSheetDrag = () => {
    const st = swipeRef.current;
    if (!st.active) return;
    const wasDragging = st.dragging;
    const delta = st.lastY;
    const elapsed = Math.max(1, performance.now() - st.startTime);
    const velocity = delta / elapsed; // px/ms
    swipeRef.current = { active: false, dragging: false, startX: 0, startY: 0, startTime: 0, lastY: 0 };
    setIsDraggingSheet(false);
    if (wasDragging && (delta > 110 || (velocity > 0.55 && delta > 42))) {
      setDragY(0);
      onDismiss();
    } else {
      setDragY(0);
    }
  };

  const startPointerDrag = (e: React.PointerEvent<HTMLElement>) => {
    if (e.pointerType === 'touch' || e.button !== 0) return;
    const target = e.target as HTMLElement | null;
    if (target?.closest('button, input, a')) return;
    beginSheetDrag(e.clientX, e.clientY, target, false);
    const onMove = (ev: PointerEvent) => {
      updateSheetDrag(ev.clientX, ev.clientY);
    };
    const onUp = () => {
      window.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
      window.removeEventListener('pointercancel', onUp);
      endSheetDrag();
    };
    window.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
    window.addEventListener('pointercancel', onUp);
  };

  useEffect(() => {
    const prevFocused = document.activeElement as HTMLElement | null;
    const container = dialogRef.current;
    if (container && !container.contains(prevFocused)) {
      container.focus({ preventScroll: true });
    }
    const onKey = (e: KeyboardEvent) => {
      if (!isTopmostDialog(dialogRef.current)) return;
      if (e.key === 'Escape') {
        if (showTrackMenu) {
          e.preventDefault();
          setShowTrackMenu(false);
          return;
        }
        e.preventDefault();
        onDismiss();
        return;
      }
      if (e.key === 'Tab' && container) {
        const focusables = Array.from(
          container.querySelectorAll<HTMLElement>(
            'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
          )
        ).filter((el) => el.offsetParent !== null || el === document.activeElement);
        if (focusables.length === 0) return;
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey && (document.activeElement === first || document.activeElement === container)) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };
    window.addEventListener('keydown', onKey);
    return () => {
      window.removeEventListener('keydown', onKey);
      if (prevFocused && prevFocused.isConnected && typeof prevFocused.focus === 'function') {
        prevFocused.focus({ preventScroll: true });
      }
    };
  }, [onDismiss, showTrackMenu]);

  useEffect(() => {
    const syncTaste = () => {
      if (!track) {
        setIsDisliked(false);
        setIsArtistBlockedState(false);
        return;
      }
      setIsDisliked(isTrackDisliked(track.id));
      const norm = String(track.artist || '').trim().toLowerCase();
      setIsArtistBlockedState(
        Boolean(norm) && getBlockedArtists().some((a) => a === norm || norm.includes(a))
      );
    };
    syncTaste();
    window.addEventListener('fm:taste-changed', syncTaste);
    return () => window.removeEventListener('fm:taste-changed', syncTaste);
  }, [track?.id, track?.artist]);

  useEffect(() => {
    if (!showTrackMenu) return;
    const onPointerDown = (e: MouseEvent) => {
      if (trackMenuRef.current && !trackMenuRef.current.contains(e.target as Node)) {
        setShowTrackMenu(false);
      }
    };
    window.addEventListener('mousedown', onPointerDown);
    return () => window.removeEventListener('mousedown', onPointerDown);
  }, [showTrackMenu]);

  useEffect(() => {
    return () => {
      if (copiedTimerRef.current !== null) {
        window.clearTimeout(copiedTimerRef.current);
      }
      if (programmaticScrollTimerRef.current !== null) {
        window.clearTimeout(programmaticScrollTimerRef.current);
      }
    };
  }, []);

  useEffect(() => {
    if (toggleLyricsSignal > 0) {
      setMediaMode('audio');
      setShowSyncedLyrics((v) => !v);
    }
  }, [toggleLyricsSignal]);

  const handleSelectLyricsTheme = (id: LyricsThemeId) => {
    setLyricsTheme(id);
    try {
      localStorage.setItem(LYRICS_THEME_KEY, id);
    } catch {}
  };

  const handleSelectLyricsLang = (langId: LyricsLanguageMode) => {
    setLyricsLang(langId);
    try {
      localStorage.setItem(LYRICS_LANG_KEY, langId);
    } catch {}
  };

  const [liveProgress, setLiveProgress] = useState<{ currentTime: number; duration: number }>({
    currentTime: Math.max(state.currentTime || 0, recoveryState.interruptedPositionSec || 0),
    duration: state.duration,
  });

  useEffect(() => {
    const initialPos = Math.max(state.currentTime || 0, recoveryState.interruptedPositionSec || 0);
    prevTrackIdRef.current = track?.id;
    lastPublishedTimeRef.current = state.currentTime;
    setLiveProgress({ currentTime: initialPos, duration: state.duration });
    return inAppPlayer.subscribeProgress((currentTime, duration) => {
      setLiveProgress((prev) => {
        const curState = inAppPlayer.getState() as RecoveryAwarePlayerState;
        const recovering = Boolean(curState.errorMessage || curState.isReconnecting);
        const preserved = Math.max(curState.currentTime || 0, curState.interruptedPositionSec || 0);
        if (recovering && currentTime <= 1 && (preserved > 2 || prev.currentTime > 2)) {
          return {
            currentTime: Math.max(preserved, prev.currentTime),
            duration: duration || prev.duration,
          };
        }
        return { currentTime, duration };
      });
    });
  }, [track?.id]);

  useEffect(() => {
    if (isScrubbing) return;
    const recovering = Boolean(state.errorMessage || recoveryState.isReconnecting);
    const preserved = Math.max(state.currentTime || 0, recoveryState.interruptedPositionSec || 0);
    const stateTimeChanged = state.currentTime !== lastPublishedTimeRef.current;
    lastPublishedTimeRef.current = state.currentTime;

    setLiveProgress((prev) => {
      if (track?.id !== prevTrackIdRef.current) {
        return { currentTime: preserved, duration: state.duration };
      }
      if (recovering && preserved > 2) {
        return {
          currentTime: Math.max(preserved, prev.currentTime),
          duration: state.duration || prev.duration,
        };
      }
      if (stateTimeChanged) {
        return {
          currentTime: state.currentTime,
          duration: state.duration || prev.duration,
        };
      }
      if (state.duration && state.duration !== prev.duration) {
        return { ...prev, duration: state.duration };
      }
      return prev;
    });
  }, [
    isScrubbing,
    recoveryState.interruptedPositionSec,
    recoveryState.isReconnecting,
    state.currentTime,
    state.duration,
    state.errorMessage,
    track?.id,
  ]);

  const effectiveDuration = Math.max(liveProgress.duration || state.duration || track?.duration || 210, 1);
  const displayTime = isScrubbing ? scrubSec : Math.min(liveProgress.currentTime, effectiveDuration);

  useEffect(() => {
    setLyricsData(null);
    setCopiedLyrics(false);
    setManualLyricsQuery(null);
    setAutoScrollEnabled(true);
    setShowLyricsEditor(false);
    setShowTrackMenu(false);
    setLyricsTitleInput(track?.title || '');
    setLyricsArtistInput(track?.artist || '');
  }, [track?.id]);

  useEffect(() => {
    if (!track || !showSyncedLyrics) return;
    const customLrc = getCustomLyrics(track.id);
    if (customLrc) {
      setLyricsLoading(false);
      setLyricsData(parseCustomLrc(customLrc));
      return;
    }
    let cancelled = false;
    setLyricsLoading(true);
    const activeOverride = manualLyricsQuery?.trackId === track.id ? manualLyricsQuery : null;
    fetchTrackLyrics({
      title: activeOverride ? activeOverride.title : track.title,
      artist: activeOverride ? activeOverride.artist : track.artist,
      videoId: activeOverride ? '' : track.youtubeId,
      duration: track.duration || Math.round(state.duration || 0),
      lang: lyricsLang,
      fallbackLyrics: activeOverride ? undefined : track.lyrics,
      forceRefresh: lyricsRefreshTick > 0 || Boolean(activeOverride),
    })
      .then((res) => {
        if (!cancelled) setLyricsData(res);
      })
      .finally(() => {
        if (!cancelled) setLyricsLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [track?.id, lyricsLang, showSyncedLyrics, lyricsRefreshTick, manualLyricsQuery, customLyricsRev]);

  const isTrueSynced = Boolean(lyricsData?.found && lyricsData.syncedLines.length > 0);

  const syncedLines = useMemo<SyncedDisplayLine[]>(() => {
    if (!track) return [];
    if (lyricsData?.found && lyricsData.syncedLines.length > 0) {
      return [...lyricsData.syncedLines]
        .map((l) => ({ timeSec: l.time, text: l.text, words: l.words }))
        .sort((a, b) => a.timeSec - b.timeSec);
    }
    if (lyricsData?.found && lyricsData.plainLines.length > 0) {
      const introOffsetSec = Math.min(10, Math.round(effectiveDuration * 0.06));
      const usableDur = Math.max(effectiveDuration - introOffsetSec, 60);
      const step = Math.max(3.5, (usableDur * 0.88) / lyricsData.plainLines.length);
      return lyricsData.plainLines.map((text, idx) => ({
        timeSec: Math.min(effectiveDuration - 1, Math.round(introOffsetSec + idx * step)),
        text,
      }));
    }
    return buildFallbackSyncedLines(track, effectiveDuration);
  }, [effectiveDuration, lyricsData, track]);

  const activeLineIdx = useMemo(() => {
    let idx = -1;
    const t = liveProgress.currentTime + 0.15 + lyricsOffsetMs / 1000;
    for (let i = 0; i < syncedLines.length; i++) {
      if (t >= syncedLines[i].timeSec) {
        idx = i;
      } else {
        break;
      }
    }
    return idx;
  }, [liveProgress.currentTime, lyricsOffsetMs, syncedLines]);

  const scrollToActiveLine = () => {
    if (activeLineIdx >= 0 && activeLineRef.current && lyricsScrollRef.current) {
      const container = lyricsScrollRef.current;
      const el = activeLineRef.current;
      const targetTop = Math.max(0, el.offsetTop - container.clientHeight / 2 + el.clientHeight / 2);
      isProgrammaticScrollRef.current = true;
      if (programmaticScrollTimerRef.current !== null) {
        window.clearTimeout(programmaticScrollTimerRef.current);
      }
      container.scrollTo({ top: targetTop, behavior: 'smooth' });
      programmaticScrollTimerRef.current = window.setTimeout(() => {
        isProgrammaticScrollRef.current = false;
      }, 500);
    }
  };

  useEffect(() => {
    if (!autoScrollEnabled) return;
    scrollToActiveLine();
  }, [activeLineIdx, showSyncedLyrics, autoScrollEnabled]);

  const handleLyricsUserScroll = () => {
    if (isProgrammaticScrollRef.current) return;
    const container = lyricsScrollRef.current;
    const el = activeLineRef.current;
    if (!container || !el) return;
    const targetTop = Math.max(0, el.offsetTop - container.clientHeight / 2 + el.clientHeight / 2);
    if (Math.abs(container.scrollTop - targetTop) > 48) {
      setAutoScrollEnabled(false);
    }
  };

  const handleResumeAutoScroll = () => {
    setAutoScrollEnabled(true);
    requestAnimationFrame(() => scrollToActiveLine());
  };

  if (!track) return null;

  const uniqueSugCount = state.suggestedTracks.filter(
    (s) => !state.queue.some((q) => q.id === s.id)
  ).length;
  const nextCount = state.queue.length + uniqueSugCount;
  const pct = Math.max(0, Math.min(100, (displayTime / effectiveDuration) * 100));

  const handleCopyLyrics = async () => {
    if (syncedLines.length === 0) return;
    const text = syncedLines.map((l) => l.text).join('\n');
    const ok = await copyTextWithFallback(text);
    if (ok) {
      setCopiedLyrics(true);
      if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
      copiedTimerRef.current = window.setTimeout(() => setCopiedLyrics(false), 1800);
    }
  };

  const handlePlayOrRetry = () => {
    if (!state.isPlaying && state.errorMessage && state.errorMessage !== 'Tap Play to start audio.') {
      onRetryTrack();
      return;
    }
    onTogglePlay();
  };

  const renderLyricsCard = (desktopSidePane: boolean) => (
    <div
      className={`w-full ${
        desktopSidePane ? 'h-full min-h-[320px] max-h-[calc(100vh-140px)]' : 'h-full min-h-[240px] max-h-[380px]'
      } rounded-[24px] p-4 md:p-5 flex flex-col gap-3 transition-colors ${
        lyricsTheme === 'liquid-glass'
          ? 'fm-liquid-glass'
          : lyricsTheme === 'amoled'
          ? 'bg-black border border-white/15'
          : lyricsTheme === 'editorial'
          ? 'bg-[#121014]/90 border border-white/10 font-serif'
          : lyricsTheme === 'karaoke'
          ? 'bg-black/45 border border-[var(--fm-accent-border)] backdrop-blur-xl'
          : 'bg-black/30 border border-white/10 backdrop-blur-lg'
      }`}
      style={
        lyricsTheme === 'ambient-glow'
          ? {
              boxShadow:
                'inset 0 0 48px rgba(var(--fm-accent-rgb), 0.14), 0 20px 50px rgba(0, 0, 0, 0.45)',
            }
          : undefined
      }
    >
      {/* Header & Lyrics Options */}
      <div className="flex flex-col gap-2 shrink-0">
        <div className="flex items-center justify-between gap-2 text-xs font-semibold">
          <div className="min-w-0 flex items-center gap-2">
            <span className="text-[var(--fm-np-accent)] truncate">
              {isTrueSynced ? 'Synced lyrics' : 'Lyrics'}
            </span>
            {lyricsLoading ? (
              <Loader2 className="w-3.5 h-3.5 animate-spin text-[var(--fm-np-accent)] shrink-0" />
            ) : lyricsData?.provider ? (
              <span className="text-white/55 font-normal truncate">· {lyricsData.provider}</span>
            ) : null}
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => setShowLyricsEditor(true)}
              title="Edit lyrics (LRC)"
              aria-label="Edit lyrics"
              className="h-7 px-2.5 rounded-full flex items-center gap-1 border text-[11px] font-medium bg-white/10 text-white/80 border-white/15 hover:bg-white/20 hover:text-white transition-colors cursor-pointer"
            >
              <Pencil className="w-3 h-3" />
              <span>Edit</span>
            </button>
            {syncedLines.length > 0 && (
              <button
                type="button"
                onClick={handleCopyLyrics}
                title={copiedLyrics ? 'Copied lyrics' : 'Copy lyrics'}
                aria-label="Copy lyrics"
                className={`h-7 px-2.5 rounded-full flex items-center gap-1 border text-[11px] font-medium transition-colors cursor-pointer ${
                  copiedLyrics
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                    : 'bg-white/10 text-white/80 border-white/15 hover:bg-white/20 hover:text-white'
                }`}
              >
                {copiedLyrics ? <Check className="w-3 h-3" /> : <Copy className="w-3 h-3" />}
                <span>{copiedLyrics ? 'Copied' : 'Copy'}</span>
              </button>
            )}
            <button
              type="button"
              onClick={() => setShowLyricsOptions((v) => !v)}
              title="Lyrics options & translation"
              aria-label="Lyrics options and translation"
              className={`w-7 h-7 rounded-full flex items-center justify-center border transition-colors cursor-pointer ${
                showLyricsOptions || lyricsLang !== 'original'
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                  : 'bg-white/10 text-white/75 border-white/15 hover:bg-white/20 hover:text-white'
              }`}
            >
              <MoreHorizontal className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={() => {
                setShowSyncedLyrics(false);
                setShowLyricsOptions(false);
              }}
              title="Hide lyrics"
              aria-label="Hide lyrics"
              className="w-7 h-7 rounded-full bg-white/10 border border-white/15 flex items-center justify-center text-white/75 hover:bg-white/20 hover:text-white transition-colors cursor-pointer"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>

        {showLyricsOptions && (
          <div className="rounded-2xl bg-black/60 border border-white/15 p-3 space-y-2.5 animate-fade-in">
            <div className="flex items-center justify-between gap-2">
              <span className="inline-flex items-center gap-1.5 text-[11px] font-semibold text-white/80">
                <Languages className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                Language
              </span>
              <button
                type="button"
                onClick={() => setLyricsRefreshTick((n) => n + 1)}
                className="px-2.5 py-1 rounded-full bg-white/10 text-[11px] font-semibold text-white/80 hover:bg-white/20 cursor-pointer transition-colors"
              >
                Refetch
              </button>
            </div>
            <div className="flex items-center gap-1.5 flex-wrap">
              {LYRICS_LANGUAGES.map((lItem) => {
                const active = lyricsLang === lItem.id;
                return (
                  <button
                    key={lItem.id}
                    type="button"
                    onClick={() => handleSelectLyricsLang(lItem.id)}
                    className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition-colors cursor-pointer ${
                      active
                        ? 'bg-white text-black border-white'
                        : 'bg-white/8 text-white/75 border-white/15 hover:bg-white/15 hover:text-white'
                    }`}
                  >
                    {lItem.label}
                  </button>
                );
              })}
            </div>
            <div className="flex items-center gap-1.5 flex-wrap pt-1.5 border-t border-white/10">
              {LYRICS_THEMES.map((themeItem) => {
                const activeTheme = lyricsTheme === themeItem.id;
                return (
                  <button
                    key={themeItem.id}
                    type="button"
                    onClick={() => handleSelectLyricsTheme(themeItem.id)}
                    className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition-colors cursor-pointer ${
                      activeTheme
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                        : 'bg-white/8 text-white/75 border-white/12 hover:bg-white/15 hover:text-white'
                    }`}
                  >
                    {themeItem.label}
                  </button>
                );
              })}
            </div>
            {onChangeLyricsPrefs && (
              <div className="pt-1.5 border-t border-white/10 space-y-2 text-[11px]">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex items-center gap-1">
                    {(['compact', 'large', 'xlarge'] as const).map((sz) => (
                      <button
                        key={sz}
                        type="button"
                        onClick={() => onChangeLyricsPrefs({ lyricsFontScale: sz })}
                        className={`px-2 py-0.5 rounded-full font-semibold capitalize cursor-pointer transition-colors ${
                          lyricsFontScale === sz
                            ? 'bg-white text-black'
                            : 'bg-white/10 text-white/75 hover:bg-white/20'
                        }`}
                      >
                        {sz === 'xlarge' ? 'XL' : sz}
                      </button>
                    ))}
                  </div>
                  <div className="flex items-center gap-1">
                    {(['left', 'center'] as const).map((al) => (
                      <button
                        key={al}
                        type="button"
                        onClick={() => onChangeLyricsPrefs({ lyricsAlign: al })}
                        className={`px-2 py-0.5 rounded-full font-semibold capitalize cursor-pointer transition-colors ${
                          lyricsAlign === al
                            ? 'bg-white text-black'
                            : 'bg-white/10 text-white/75 hover:bg-white/20'
                        }`}
                      >
                        {al}
                      </button>
                    ))}
                  </div>
                </div>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-white/75">
                    Sync offset:{' '}
                    <strong className="font-mono tabular-nums text-white">
                      {lyricsOffsetMs > 0
                        ? `+${(lyricsOffsetMs / 1000).toFixed(2)}s`
                        : `${(lyricsOffsetMs / 1000).toFixed(2)}s`}
                    </strong>
                  </span>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => onChangeLyricsPrefs({ lyricsOffsetMs: Math.max(-2000, lyricsOffsetMs - 250) })}
                      className="px-2 py-0.5 rounded-full bg-white/10 text-white hover:bg-white/20 cursor-pointer tabular-nums"
                    >
                      -0.25s
                    </button>
                    <button
                      type="button"
                      onClick={() => onChangeLyricsPrefs({ lyricsOffsetMs: 0 })}
                      className="px-2 py-0.5 rounded-full bg-white/10 text-white/80 hover:bg-white/20 cursor-pointer"
                    >
                      Reset
                    </button>
                    <button
                      type="button"
                      onClick={() => onChangeLyricsPrefs({ lyricsOffsetMs: Math.min(2000, lyricsOffsetMs + 250) })}
                      className="px-2 py-0.5 rounded-full bg-white/10 text-white hover:bg-white/20 cursor-pointer tabular-nums"
                    >
                      +0.25s
                    </button>
                  </div>
                </div>
              </div>
            )}
            <form
              onSubmit={(e) => {
                e.preventDefault();
                const qTitle = lyricsTitleInput.trim();
                if (!qTitle || !track) return;
                setManualLyricsQuery({
                  trackId: track.id,
                  title: qTitle,
                  artist: lyricsArtistInput.trim(),
                });
                setLyricsRefreshTick((n) => n + 1);
              }}
              className="pt-2 border-t border-white/10 flex flex-wrap items-center gap-1.5"
            >
              <input
                type="text"
                value={lyricsTitleInput}
                onChange={(e) => setLyricsTitleInput(e.target.value)}
                placeholder="Song title..."
                aria-label="Manual lyrics title"
                className="flex-1 min-w-[110px] rounded-lg bg-white/10 border border-white/15 px-2.5 py-1 text-[11px] text-white placeholder:text-white/45 focus:outline-none focus:border-white/40"
              />
              <input
                type="text"
                value={lyricsArtistInput}
                onChange={(e) => setLyricsArtistInput(e.target.value)}
                placeholder="Artist (optional)"
                aria-label="Manual lyrics artist"
                className="w-28 sm:w-32 rounded-lg bg-white/10 border border-white/15 px-2.5 py-1 text-[11px] text-white placeholder:text-white/45 focus:outline-none focus:border-white/40"
              />
              <button
                type="submit"
                aria-label="Search lyrics with custom query"
                className="px-2.5 py-1 rounded-lg bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-[11px] font-semibold flex items-center gap-1 cursor-pointer shrink-0"
              >
                <Search className="w-3 h-3" />
                <span>Find</span>
              </button>
            </form>
          </div>
        )}
      </div>

      {/* Scrollable Synced Lines + Floating Auto Scroll Pill */}
      <div className="relative flex-1 min-h-0 flex flex-col">
      <div
        ref={lyricsScrollRef}
        data-lyrics-scroll="true"
        onScroll={handleLyricsUserScroll}
        onWheel={() => {
          if (activeLineIdx >= 0) isProgrammaticScrollRef.current = false;
        }}
        onTouchMove={() => {
          if (activeLineIdx >= 0) isProgrammaticScrollRef.current = false;
        }}
        className="relative flex-1 min-h-0 overflow-y-auto overscroll-contain space-y-1.5 pr-1"
      >
        {lyricsLoading && syncedLines.length === 0 && (
          <div
            role="status"
            aria-label="Loading lyrics"
            className="h-full min-h-[200px] flex flex-col items-center justify-center gap-3.5 px-6 py-4"
          >
            {['w-3/5', 'w-4/5', 'w-2/3', 'w-5/6', 'w-1/2', 'w-3/4', 'w-2/5'].map((wCls, i) => (
              <div
                key={i}
                className={`${wCls} h-4 rounded-full bg-white/12 animate-pulse motion-reduce:animate-none`}
                style={{ animationDelay: `${i * 90}ms` }}
              />
            ))}
            <span className="text-[11px] font-medium text-white/50 mt-1">
              Searching synced lyrics...
            </span>
          </div>
        )}
        {!lyricsLoading && syncedLines.length === 0 && (
          <div className="h-full min-h-[160px] flex flex-col items-center justify-center text-center px-4">
            <div className="text-sm font-semibold text-white">Lyrics unavailable</div>
            <div className="text-xs text-white/55 mt-1">
              Open options above to search manually, refetch, or switch language
            </div>
            {!showLyricsOptions && (
              <button
                type="button"
                onClick={() => setShowLyricsOptions(true)}
                className="mt-3 px-3.5 py-1.5 rounded-full bg-white/12 border border-white/20 text-xs font-semibold text-white hover:bg-white/20 transition-colors cursor-pointer"
              >
                Search manually
              </button>
            )}
          </div>
        )}
        {activeLineIdx === -1 && syncedLines.length > 0 && (
          <div className={`px-3.5 py-2.5 flex items-center gap-2.5 text-xs font-medium text-[var(--fm-np-accent)] ${lyricsAlign === 'center' ? 'justify-center' : ''}`}>
            <span className="inline-flex items-center justify-center w-6 h-6 rounded-full bg-[var(--fm-np-accent)]/15 border border-[var(--fm-np-accent)]/30">
              <Music className={`w-3.5 h-3.5 ${state.isPlaying ? 'animate-pulse' : ''}`} />
            </span>
            <span className="inline-flex items-center gap-1" aria-label="Instrumental intro">
              <span className={`w-1.5 h-1.5 rounded-full bg-[var(--fm-np-accent)] ${state.isPlaying ? 'animate-bounce' : 'opacity-60'}`} style={{ animationDelay: '0ms' }} />
              <span className={`w-1.5 h-1.5 rounded-full bg-[var(--fm-np-accent)] ${state.isPlaying ? 'animate-bounce' : 'opacity-60'}`} style={{ animationDelay: '150ms' }} />
              <span className={`w-1.5 h-1.5 rounded-full bg-[var(--fm-np-accent)] ${state.isPlaying ? 'animate-bounce' : 'opacity-60'}`} style={{ animationDelay: '300ms' }} />
            </span>
            <span className="text-white/70">
              {isTrueSynced ? 'Instrumental intro' : 'Tap any line to jump'}
            </span>
          </div>
        )}

        {syncedLines.map((line, idx) => {
          const isCurrent = idx === activeLineIdx;
          const dist = activeLineIdx >= 0 ? Math.abs(idx - activeLineIdx) : idx + 1;
          const opacity = isCurrent ? 1 : dist === 1 ? 0.65 : 0.36;
          const nextLine = syncedLines[idx + 1];
          const gapSec = nextLine ? nextLine.timeSec - line.timeSec : 0;
          const adjustedPos = liveProgress.currentTime + 0.15 + lyricsOffsetMs / 1000;
          const showInstrumentalBreak = Boolean(
            isTrueSynced &&
            isCurrent &&
            nextLine &&
            gapSec >= 6 &&
            adjustedPos >= line.timeSec + 3.2 &&
            adjustedPos < nextLine.timeSec - 0.5
          );

          const activeContainerClass =
            lyricsTheme === 'karaoke'
              ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-lg'
              : lyricsTheme === 'liquid-glass'
              ? 'bg-white/15 border border-white/25 shadow-[inset_0_1px_0_rgba(255,255,255,0.35)]'
              : lyricsTheme === 'amoled'
              ? 'bg-white/12 border border-white/20'
              : lyricsTheme === 'editorial'
              ? 'border-l-2 border-[var(--fm-np-accent)] pl-3.5 bg-white/5'
              : 'bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)]';

          const activeTextClass =
            lyricsTheme === 'karaoke'
              ? `${lyricsFontScale === 'compact' ? 'text-[16px]' : lyricsFontScale === 'xlarge' ? 'text-[22px]' : 'text-[19px]'} font-bold text-[var(--fm-accent-fg)]`
              : lyricsTheme === 'editorial'
              ? `${lyricsFontScale === 'compact' ? 'text-[16px]' : lyricsFontScale === 'xlarge' ? 'text-[23px]' : 'text-[19px]'} font-semibold text-white`
              : `${lyricsFontScale === 'compact' ? 'text-[16px]' : lyricsFontScale === 'xlarge' ? 'text-[22px]' : 'text-[18px]'} font-semibold text-white`;
          const inactiveTextSize =
            lyricsFontScale === 'compact' ? 'text-[13px]' : lyricsFontScale === 'xlarge' ? 'text-[17px]' : 'text-[15px]';
          const seekTargetSec = Math.max(0, Math.min(effectiveDuration, line.timeSec - lyricsOffsetMs / 1000));

          return (
            <div key={`${line.timeSec}_${idx}`}>
            <button
              type="button"
              ref={isCurrent ? activeLineRef : undefined}
              aria-current={isCurrent ? 'true' : undefined}
              title={`Jump to ${formatTimeSec(seekTargetSec)}`}
              onClick={() => onSeek(seekTargetSec, true)}
              className={`w-full ${lyricsAlign === 'center' ? 'text-center justify-center' : 'text-left justify-between'} flex items-center gap-3 px-3.5 py-2 rounded-[14px] transition-colors cursor-pointer group ${
                isCurrent ? activeContainerClass : 'hover:bg-white/8 border border-transparent'
              }`}
            >
              <span
                style={{ opacity }}
                className={`leading-snug transition-opacity ${lyricsAlign === 'center' ? 'flex-1 text-center' : ''} ${
                  isCurrent
                    ? activeTextClass
                    : lyricsTheme === 'editorial'
                    ? `${inactiveTextSize} font-normal text-white`
                    : `${inactiveTextSize} font-medium text-white`
                }`}
              >
                {isCurrent && line.words && line.words.length > 0 ? (
                  <span className="inline">
                    {line.words.map((w, wi) => {
                      const wordActive = adjustedPos >= w.time;
                      const wordSinging = adjustedPos >= w.time && adjustedPos <= w.endTime + 0.15;
                      return (
                        <span
                          key={`${wi}_${w.time}`}
                          className={`transition-colors duration-100 ${
                            wordSinging
                              ? lyricsTheme === 'karaoke'
                                ? 'text-[var(--fm-accent-fg)] underline decoration-2 underline-offset-4'
                                : 'text-[var(--fm-np-accent)]'
                              : wordActive
                                ? lyricsTheme === 'karaoke'
                                  ? 'text-[var(--fm-accent-fg)]'
                                  : 'text-white'
                                : lyricsTheme === 'karaoke'
                                  ? 'text-[var(--fm-accent-fg)]/45'
                                  : 'text-white/45'
                          }`}
                        >
                          {w.text}
                        </span>
                      );
                    })}
                  </span>
                ) : (
                  line.text
                )}
              </span>
              {lyricsAlign !== 'center' && (
                <span
                  className={`text-[11px] font-mono tabular-nums shrink-0 ${
                    isCurrent
                      ? lyricsTheme === 'karaoke'
                        ? 'text-[var(--fm-accent-fg)]/80 font-semibold'
                        : 'text-[var(--fm-np-accent)] font-semibold'
                      : 'text-white/45 group-hover:text-white/75'
                  }`}
                >
                  {formatTimeSec(line.timeSec)}
                </span>
              )}
            </button>
            {showInstrumentalBreak && (
              <div
                aria-label="Instrumental break"
                className={`px-3.5 py-2 flex items-center gap-2 text-[var(--fm-np-accent)] ${lyricsAlign === 'center' ? 'justify-center' : ''}`}
              >
                <Music className={`w-4 h-4 ${state.isPlaying ? 'animate-pulse' : ''}`} />
                <span className="inline-flex items-center gap-1">
                  <span className={`w-1.5 h-1.5 rounded-full bg-[var(--fm-np-accent)] ${state.isPlaying ? 'animate-bounce' : 'opacity-60'}`} style={{ animationDelay: '0ms' }} />
                  <span className={`w-1.5 h-1.5 rounded-full bg-[var(--fm-np-accent)] ${state.isPlaying ? 'animate-bounce' : 'opacity-60'}`} style={{ animationDelay: '150ms' }} />
                  <span className={`w-1.5 h-1.5 rounded-full bg-[var(--fm-np-accent)] ${state.isPlaying ? 'animate-bounce' : 'opacity-60'}`} style={{ animationDelay: '300ms' }} />
                </span>
              </div>
            )}
          </div>
          );
        })}
      </div>
      {!autoScrollEnabled && syncedLines.length > 0 && (
        <button
          type="button"
          onClick={handleResumeAutoScroll}
          aria-label="Resume auto scroll to active lyric line"
          className="absolute bottom-3 left-1/2 -translate-x-1/2 z-10 px-3.5 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold shadow-lg flex items-center gap-1.5 hover:brightness-105 active:scale-95 transition-[transform,filter] cursor-pointer"
        >
          <ArrowDown className="w-3.5 h-3.5" />
          <span>Auto scroll</span>
        </button>
      )}
      </div>
    </div>
  );

  const isFramelessElectron =
    typeof window !== 'undefined' &&
    Boolean((window as any)?.fmDesktop?.isElectron) &&
    !(window as any)?.fmDesktop?.hasNativeTitleBar;

  const sheetScale = dragY > 0 ? Math.max(0.92, 1 - dragY / 2800) : 1;

  return (
    <div
      ref={dialogRef}
      tabIndex={-1}
      role="dialog"
      aria-modal="true"
      aria-label="Now playing"
      onTouchStart={(e) => {
        if (e.touches.length === 1) {
          beginSheetDrag(e.touches[0].clientX, e.touches[0].clientY, e.target as HTMLElement | null, false);
        }
      }}
      onTouchMove={(e) => {
        if (e.touches.length === 1) {
          updateSheetDrag(e.touches[0].clientX, e.touches[0].clientY);
        }
      }}
      onTouchEnd={() => endSheetDrag()}
      onTouchCancel={() => endSheetDrag()}
      onPointerDown={startPointerDrag}
      className="fm-np-sheet fixed inset-0 z-50 flex flex-col overflow-hidden bg-[#050507] text-white isolate touch-pan-y focus:outline-none"
      style={{
        backgroundColor: '#050507',
        transform: dragY > 0 ? `translate3d(0, ${dragY}px, 0) scale(${sheetScale})` : undefined,
        borderRadius: dragY > 4 ? '24px' : undefined,
        transition: isDraggingSheet ? 'none' : 'transform 220ms cubic-bezier(0.22, 1, 0.36, 1)',
      }}
    >
      {/* Solid Ambient Gradient Backdrop Layer (never lets Search/Home bleed behind Back to Home) */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 z-0"
        style={{
          background:
            'linear-gradient(160deg, rgba(var(--fm-accent-rgb, 245, 245, 247), 0.14) 0%, var(--fm-ambient-top, #0B0B0D) 30%, var(--fm-ambient-mid, #040405) 68%, #000000 100%)',
        }}
      />

      {isFramelessElectron && (
        <div
          aria-hidden="true"
          className="absolute inset-x-0 top-0 h-9 z-10"
          style={{ WebkitAppRegion: 'drag' } as any}
        />
      )}

      <div
        className={`relative z-20 ${
          isFramelessElectron ? 'pt-11' : 'pt-[max(0.75rem,env(safe-area-inset-top))] md:pt-4'
        } px-4 md:px-8 max-w-6xl w-full mx-auto flex flex-col h-full pb-[max(0.75rem,env(safe-area-inset-bottom))] md:pb-5`}
      >
        {/* Subtle Swipe-Down Drag Handle */}
        <div
          data-drag-handle="true"
          title="Swipe or drag down to minimize"
          style={{ WebkitAppRegion: 'no-drag' } as any}
          className="w-10 h-1 rounded-full bg-white/25 mx-auto mb-2 shrink-0 cursor-grab active:cursor-grabbing"
        />

        {/* 1. Pinned Top Bar */}
        <div className="shrink-0 flex items-center justify-between gap-2 sm:gap-3 pb-3">
          <button
            type="button"
            onClick={onDismiss}
            title="Back to Home (Esc)"
            aria-label="Minimize now playing"
            style={{ WebkitAppRegion: 'no-drag' } as any}
            className="flex items-center gap-1.5 px-3 sm:px-3.5 h-9 rounded-full bg-white/12 border border-white/15 text-xs font-semibold text-white hover:bg-white/20 transition-colors cursor-pointer shrink-0"
          >
            <ChevronDown className="w-4 h-4" />
            <span className="hidden sm:inline">Back to Home</span>
            <span className="sm:hidden">Back</span>
          </button>

          {/* Audio / Video Mode Switcher Pill */}
          <div
            className="flex items-center rounded-full bg-white/10 border border-white/10 p-1 shrink-0"
            style={{ WebkitAppRegion: 'no-drag' } as any}
          >
            <button
              type="button"
              onClick={() => setMediaMode('audio')}
              className={`flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-semibold transition-colors cursor-pointer ${
                mediaMode === 'audio'
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                  : 'text-white/75 hover:text-white'
              }`}
            >
              <Headphones className="w-3.5 h-3.5" />
              <span>Audio</span>
            </button>
            <button
              type="button"
              onClick={() => {
                setMediaMode('video');
                setShowSyncedLyrics(false);
              }}
              className={`flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-semibold transition-colors cursor-pointer ${
                mediaMode === 'video'
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                  : 'text-white/75 hover:text-white'
              }`}
            >
              <Video className="w-3.5 h-3.5" />
              <span>Video</span>
            </button>
          </div>

          <div ref={trackMenuRef} className="relative shrink-0" style={{ WebkitAppRegion: 'no-drag' } as any}>
            <button
              type="button"
              onClick={() => setShowTrackMenu((v) => !v)}
              aria-label="Track options"
              aria-haspopup="menu"
              aria-expanded={showTrackMenu}
              className="w-9 h-9 rounded-full bg-white/10 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 transition-colors cursor-pointer"
            >
              <MoreVertical className="w-4 h-4" />
            </button>

            {showTrackMenu && (
              <div
                role="menu"
                className="absolute right-0 top-11 z-40 w-56 rounded-2xl bg-[#16161A]/95 border border-white/15 backdrop-blur-xl shadow-2xl p-1.5 space-y-0.5 text-left"
              >
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    const nextDisliked = toggleDislikeTrack(track.id);
                    setIsDisliked(nextDisliked);
                    setShowTrackMenu(false);
                  }}
                  className="w-full px-3 py-2 rounded-xl text-xs font-medium text-white hover:bg-white/10 flex items-center gap-2.5 cursor-pointer transition-colors"
                >
                  <ThumbsDown
                    className={`w-4 h-4 shrink-0 ${
                      isDisliked ? 'text-rose-400 fill-current' : 'text-white/75'
                    }`}
                  />
                  <span>{isDisliked ? 'Remove dislike' : 'Dislike song'}</span>
                </button>
                {track.artist && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      if (isArtistBlockedState) {
                        unblockArtist(track.artist);
                        setIsArtistBlockedState(false);
                      } else {
                        blockArtist(track.artist);
                        setIsArtistBlockedState(true);
                      }
                      setShowTrackMenu(false);
                    }}
                    className="w-full px-3 py-2 rounded-xl text-xs font-medium text-white hover:bg-white/10 flex items-center gap-2.5 cursor-pointer transition-colors"
                  >
                    <Ban
                      className={`w-4 h-4 shrink-0 ${
                        isArtistBlockedState ? 'text-rose-400' : 'text-white/75'
                      }`}
                    />
                    <span className="truncate">
                      {isArtistBlockedState
                        ? `Unblock ${track.artist}`
                        : `Block ${track.artist}`}
                    </span>
                  </button>
                )}
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setShowTrackMenu(false);
                    setMediaMode('audio');
                    setShowSyncedLyrics(true);
                    setShowLyricsEditor(true);
                  }}
                  className="w-full px-3 py-2 rounded-xl text-xs font-medium text-white hover:bg-white/10 flex items-center gap-2.5 cursor-pointer transition-colors"
                >
                  <Pencil className="w-4 h-4 shrink-0 text-[var(--fm-np-accent)]" />
                  <span>Edit lyrics</span>
                </button>
                <div className="my-1 border-t border-white/10" />
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setShowTrackMenu(false);
                    onOpenOverflowMenu(track);
                  }}
                  className="w-full px-3 py-2 rounded-xl text-xs font-medium text-white/85 hover:bg-white/10 flex items-center gap-2.5 cursor-pointer transition-colors"
                >
                  <MoreHorizontal className="w-4 h-4 shrink-0 text-white/70" />
                  <span>More track options</span>
                </button>
              </div>
            )}
          </div>
        </div>

        {/* 2. Responsive Stage */}
        <div
          className={`flex-1 min-h-0 overflow-y-auto overscroll-contain grid gap-5 md:gap-8 items-center ${
            showSyncedLyrics
              ? 'grid-cols-1 md:grid-cols-[minmax(310px,430px)_1fr]'
              : 'grid-cols-1 max-w-xl w-full mx-auto'
          }`}
        >
          {/* Left Column: Bounded Artwork + Controls */}
          <div
            data-sheet-scroll="true"
            className="flex flex-col items-center justify-center w-full max-w-md max-h-full overflow-y-auto overscroll-contain no-scrollbar mx-auto py-1"
          >
            <div className="w-full flex items-center justify-center my-1">
              {showSyncedLyrics ? (
                <div className="w-full md:hidden">{renderLyricsCard(false)}</div>
              ) : null}

              {!showSyncedLyrics && mediaMode === 'video' ? (
                <div className="w-full max-w-[420px] rounded-[22px] overflow-hidden bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] shadow-2xl">
                  <div className="relative aspect-video w-full">
                    <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                    <div
                      className="absolute inset-0"
                      style={{
                        background:
                          'linear-gradient(180deg, rgba(0,0,0,0.08) 0%, rgba(0,0,0,0.78) 100%)',
                      }}
                    />
                    <span className="absolute top-3 left-3 px-2.5 py-1 rounded-full bg-black/70 text-[11px] font-medium text-white/90">
                      {state.isPlaying ? 'Audio cover' : 'Paused'}
                    </span>
                    <div className="absolute bottom-3 left-4 right-4 flex items-center justify-between gap-2 text-xs text-white/90">
                      <span className="truncate">{formatAudioQualityLabel(state.streamMimeType, state.streamBitrate)}</span>
                      <span className="text-white/60 shrink-0">{state.streamSource || 'Adaptive'}</span>
                    </div>
                  </div>
                </div>
              ) : !showSyncedLyrics ? (
                <div
                  className={`relative shrink-0 overflow-hidden transition-[border-radius,box-shadow] ${
                    artworkStyle === 'vinyl'
                      ? 'rounded-full border-4 border-white/20 shadow-[0_18px_50px_rgba(0,0,0,0.65)] animate-spin motion-reduce:animate-none'
                      : artworkStyle === 'glow'
                      ? 'rounded-[24px] border border-white/20 shadow-[0_18px_44px_rgba(var(--fm-accent-rgb),0.26)]'
                      : 'rounded-[22px] shadow-2xl border border-white/15'
                  }`}
                  style={{
                    width: 'min(272px, 30vh, 74vw)',
                    height: 'min(272px, 30vh, 74vw)',
                    animationDuration: artworkStyle === 'vinyl' ? '14s' : undefined,
                    animationPlayState: artworkStyle === 'vinyl' ? (state.isPlaying ? 'running' : 'paused') : undefined,
                  }}
                >
                  <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                  {artworkStyle === 'vinyl' && (
                    <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
                      <div className="w-12 h-12 rounded-full bg-black/80 border-2 border-white/30 flex items-center justify-center">
                        <div className="w-3 h-3 rounded-full bg-white/85" />
                      </div>
                    </div>
                  )}
                  {showVisualizer && state.isPlaying && artworkStyle !== 'vinyl' && (
                    <div
                      aria-hidden="true"
                      className="pointer-events-none absolute bottom-2.5 right-2.5 px-2 py-1 rounded-full bg-black/60 flex items-end gap-0.5 h-6"
                    >
                      <span className="w-0.5 bg-[var(--fm-accent)] anim-audio-bar-1 motion-reduce:animate-none rounded-full" />
                      <span className="w-0.5 bg-[var(--fm-accent)] anim-audio-bar-2 motion-reduce:animate-none rounded-full" />
                      <span className="w-0.5 bg-[var(--fm-accent)] anim-audio-bar-3 motion-reduce:animate-none rounded-full" />
                    </div>
                  )}
                </div>
              ) : (
                <div
                  className={`hidden md:block relative shrink-0 overflow-hidden transition-[border-radius,box-shadow] ${
                    artworkStyle === 'vinyl'
                      ? 'rounded-full border-4 border-white/20 shadow-[0_18px_50px_rgba(0,0,0,0.65)] animate-spin motion-reduce:animate-none'
                      : artworkStyle === 'glow'
                      ? 'rounded-[24px] border border-white/20 shadow-[0_18px_44px_rgba(var(--fm-accent-rgb),0.26)]'
                      : 'rounded-[22px] shadow-2xl border border-white/15'
                  }`}
                  style={{
                    width: 'min(320px, 38vh, 34vw)',
                    height: 'min(320px, 38vh, 34vw)',
                    animationDuration: artworkStyle === 'vinyl' ? '14s' : undefined,
                    animationPlayState: artworkStyle === 'vinyl' ? (state.isPlaying ? 'running' : 'paused') : undefined,
                  }}
                >
                  <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                  {artworkStyle === 'vinyl' && (
                    <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
                      <div className="w-12 h-12 rounded-full bg-black/80 border-2 border-white/30 flex items-center justify-center">
                        <div className="w-3 h-3 rounded-full bg-white/85" />
                      </div>
                    </div>
                  )}
                </div>
              )}
            </div>

            {state.errorMessage === 'Tap Play to start audio.' && !recoveryState.isReconnecting && (
              <div
                role="status"
                aria-live="polite"
                className="w-full my-2 rounded-[16px] bg-white/10 border border-white/20 px-4 py-2 flex items-center justify-between gap-3"
              >
                <span className="text-xs text-white/90 truncate">{state.errorMessage}</span>
                <button
                  type="button"
                  onClick={onRetryTrack}
                  className="shrink-0 px-3.5 py-1 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold cursor-pointer"
                >
                  Play
                </button>
              </div>
            )}

            {/* Track Info & Favorite / Share */}
            <div className="w-full flex items-center justify-between gap-3 my-2.5">
              <div className="min-w-0 flex-1">
                <div className="text-xl font-semibold text-white truncate">{track.title}</div>
                <button
                  type="button"
                  onClick={() => onOpenArtist?.(track.artist)}
                  className="text-sm text-white/65 hover:text-white hover:underline truncate block max-w-full text-left cursor-pointer"
                >
                  {track.artist}
                </button>
              </div>
              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="button"
                  onClick={() => onShareTrack(track)}
                  className="w-10 h-10 rounded-full bg-white/10 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 transition-colors cursor-pointer"
                  title="Share"
                  aria-label="Share track"
                >
                  <Share2 className="w-4 h-4" />
                </button>
                <button
                  type="button"
                  onClick={onToggleFavorite}
                  className={`w-10 h-10 rounded-full border flex items-center justify-center transition-colors cursor-pointer ${
                    isFavorite
                      ? 'bg-white/18 border-white/30 text-[var(--fm-np-accent)]'
                      : 'bg-white/10 border-white/10 text-white hover:bg-white/20'
                  }`}
                  title={isFavorite ? 'Remove from Liked' : 'Save to Liked'}
                  aria-label={isFavorite ? 'Remove from Liked' : 'Save to Liked'}
                >
                  <Heart className={`w-4 h-4 ${isFavorite ? 'fill-current' : ''}`} />
                </button>
              </div>
            </div>

            {/* Interactive Seekbar */}
            <div className="w-full mb-2.5">
              <input
                type="range"
                aria-label="Seek position"
                min={0}
                max={effectiveDuration}
                step={1}
                value={displayTime}
                onPointerDown={() => {
                  pointerScrubRef.current = true;
                  setIsScrubbing(true);
                }}
                onChange={(e) => {
                  const v = Number(e.target.value);
                  setScrubSec(v);
                  if (pointerScrubRef.current) {
                    onSeek(v, false);
                  } else {
                    onSeek(v, true);
                  }
                }}
                onPointerUp={(e) => {
                  if (!pointerScrubRef.current) return;
                  pointerScrubRef.current = false;
                  const v = Number((e.target as HTMLInputElement).value);
                  setIsScrubbing(false);
                  onSeek(v, true);
                }}
                onPointerCancel={() => {
                  pointerScrubRef.current = false;
                  setIsScrubbing(false);
                }}
                onBlur={() => {
                  if (pointerScrubRef.current) {
                    pointerScrubRef.current = false;
                    setIsScrubbing(false);
                    onSeek(scrubSec, true);
                  }
                }}
                className="w-full h-1.5 rounded-full appearance-none cursor-pointer bg-white/20 accent-[var(--fm-np-accent)]"
                style={{
                  background: `linear-gradient(to right, var(--fm-np-accent) ${pct}%, rgba(255,255,255,0.2) ${pct}%)`,
                }}
              />
              <div className="flex items-center justify-between text-xs font-mono tabular-nums text-white/65 mt-1.5">
                <span>{formatTimeSec(displayTime)}</span>
                <span>{formatTimeSec(effectiveDuration)}</span>
              </div>
            </div>

            {/* Playback Controls */}
            <div className="flex items-center justify-center gap-4 mb-2.5">
              <button
                type="button"
                onClick={onPrev}
                aria-label="Previous track"
                className="w-12 h-12 rounded-[16px] bg-white/12 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 active:scale-95 transition-[transform,background-color] cursor-pointer"
              >
                <SkipBack className="w-5 h-5 fill-current" />
              </button>

              <button
                type="button"
                onClick={handlePlayOrRetry}
                aria-label={
                  state.errorMessage && !state.isPlaying && state.errorMessage !== 'Tap Play to start audio.'
                    ? 'Retry playback'
                    : state.isPlaying
                    ? 'Pause'
                    : 'Play'
                }
                className="w-[84px] h-14 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-xl flex items-center justify-center hover:brightness-105 active:scale-95 transition-[transform,filter] cursor-pointer"
              >
                {state.isBuffering || recoveryState.isReconnecting ? (
                  <ScallopedBufferingSpinner />
                ) : state.isPlaying ? (
                  <Pause className="w-6 h-6 fill-current" />
                ) : (
                  <Play className="w-6 h-6 fill-current ml-0.5" />
                )}
              </button>

              <button
                type="button"
                onClick={onNext}
                aria-label="Next track"
                className="w-12 h-12 rounded-[16px] bg-white/12 border border-white/10 flex items-center justify-center text-white hover:bg-white/20 active:scale-95 transition-[transform,background-color] cursor-pointer"
              >
                <SkipForward className="w-5 h-5 fill-current" />
              </button>
            </div>

            {/* In-App Volume Control */}
            <div className="w-full max-w-sm mx-auto mb-2.5 px-3 py-1.5 rounded-[14px] bg-white/[0.06] border border-white/10 flex items-center gap-2.5">
              <button
                type="button"
                onClick={onToggleMute}
                title={state.isMuted ? 'Unmute' : 'Mute'}
                aria-label={state.isMuted ? 'Unmute' : 'Mute'}
                className="w-7 h-7 rounded-full flex items-center justify-center text-white/85 hover:bg-white/15 transition-colors cursor-pointer shrink-0"
              >
                {state.isMuted || state.volume === 0 ? (
                  <VolumeX className="w-4 h-4 text-[var(--fm-np-accent)]" />
                ) : state.volume < 50 ? (
                  <Volume1 className="w-4 h-4" />
                ) : (
                  <Volume2 className="w-4 h-4" />
                )}
              </button>
              <input
                type="range"
                min={0}
                max={100}
                value={state.isMuted ? 0 : state.volume}
                aria-label="Volume"
                onChange={(e) => onVolumeChange(Number(e.target.value))}
                className="flex-1 h-1.5 rounded-full appearance-none cursor-pointer bg-white/20 accent-[var(--fm-np-accent)]"
                style={{
                  background: `linear-gradient(to right, var(--fm-np-accent) ${state.isMuted ? 0 : state.volume}%, rgba(255,255,255,0.2) ${state.isMuted ? 0 : state.volume}%)`,
                }}
              />
              <span className="text-[11px] font-mono tabular-nums text-white/65 w-9 text-right shrink-0">
                {state.isMuted ? 0 : state.volume}%
              </span>
            </div>

            {/* Utility Row + Queue Pill */}
            <div className="flex items-center justify-between w-full max-w-sm mx-auto mb-2">
              <button
                type="button"
                onClick={onOpenEqualizer}
                title="Equalizer"
                aria-label="Equalizer"
                className={`w-10 h-10 rounded-[12px] border flex items-center justify-center transition-colors cursor-pointer ${
                  eqActive
                    ? 'bg-white/18 border-white/30 text-[var(--fm-np-accent)]'
                    : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
                }`}
              >
                <Sliders className="w-4 h-4" />
              </button>

              <button
                type="button"
                onClick={onStartRadio}
                title="Start Radio (Similar songs)"
                aria-label="Start Radio"
                className={`w-10 h-10 rounded-[12px] border flex items-center justify-center transition-colors cursor-pointer ${
                  state.isRadioActive
                    ? 'bg-white/18 border-white/30 text-[var(--fm-np-accent)]'
                    : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
                }`}
              >
                <Radio className="w-4 h-4" />
              </button>

              <button
                type="button"
                onClick={onToggleShuffle}
                title="Shuffle"
                aria-label="Shuffle"
                className={`w-10 h-10 rounded-[12px] border flex items-center justify-center transition-colors cursor-pointer ${
                  state.isShuffle
                    ? 'bg-white/18 border-white/30 text-[var(--fm-np-accent)]'
                    : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
                }`}
              >
                <Shuffle className="w-4 h-4" />
              </button>

              <button
                type="button"
                onClick={() => {
                  setMediaMode('audio');
                  setShowSyncedLyrics((v) => !v);
                }}
                title="Synced Lyrics"
                aria-label="Synced Lyrics"
                className={`w-10 h-10 rounded-[12px] border flex items-center justify-center transition-colors cursor-pointer ${
                  showSyncedLyrics
                    ? 'bg-white/18 border-white/30 text-[var(--fm-np-accent)]'
                    : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
                }`}
              >
                <MessageSquareQuote className="w-4 h-4" />
              </button>

              <button
                type="button"
                onClick={onCycleRepeat}
                title="Repeat"
                aria-label="Repeat mode"
                className={`w-10 h-10 rounded-[12px] border flex items-center justify-center transition-colors cursor-pointer ${
                  state.repeatMode !== 'off'
                    ? 'bg-white/18 border-white/30 text-[var(--fm-np-accent)]'
                    : 'bg-white/10 border-white/10 text-white/85 hover:bg-white/20'
                }`}
              >
                {state.repeatMode === 'one' ? (
                  <Repeat1 className="w-4 h-4" />
                ) : (
                  <Repeat className="w-4 h-4" />
                )}
              </button>
            </div>

            <button
              type="button"
              onClick={onOpenQueue}
              className="flex items-center gap-2 px-4 py-1.5 rounded-full bg-white/10 border border-white/10 text-xs font-medium text-white hover:bg-white/15 transition-colors cursor-pointer tabular-nums"
            >
              <ListMusic className="w-3.5 h-3.5 text-[var(--fm-np-accent)]" />
              <span>Queue ({nextCount})</span>
            </button>
          </div>

          {/* Right Column: Shown on Desktop ONLY When User Clicks the Lyrics Button */}
          {showSyncedLyrics && (
            <div className="hidden md:flex flex-col h-full min-h-0 justify-center">
              {renderLyricsCard(true)}
            </div>
          )}
        </div>
      </div>

      {showLyricsEditor && (
        <DesktopLyricsEditor
          trackTitle={track.title}
          trackArtist={track.artist}
          initialLrc={getCustomLyrics(track.id) ?? serializeLinesToLrc(syncedLines, isTrueSynced)}
          currentPositionMs={Math.round(Math.max(0, liveProgress.currentTime) * 1000)}
          hasCustomSaved={Boolean(getCustomLyrics(track.id))}
          onSave={(lrc) => {
            saveCustomLyrics(track.id, lrc);
            const saved = getCustomLyrics(track.id);
            if (saved) {
              setLyricsData(parseCustomLrc(saved));
            } else {
              setCustomLyricsRev((n) => n + 1);
            }
            setShowSyncedLyrics(true);
            setShowLyricsEditor(false);
          }}
          onRevert={() => {
            clearCustomLyrics(track.id);
            setLyricsData(null);
            setCustomLyricsRev((n) => n + 1);
            setLyricsRefreshTick((n) => n + 1);
            setShowLyricsEditor(false);
          }}
          onClose={() => setShowLyricsEditor(false)}
        />
      )}
    </div>
  );
}
