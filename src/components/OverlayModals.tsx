import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  Check,
  ChevronRight,
  Clock,
  Copy,
  CornerDownRight,
  Disc3,
  Download,
  FileDown,
  FolderOpen,
  Globe,
  GripVertical,
  HardDrive,
  Heart,
  ListMusic,
  ListPlus,
  Loader2,
  MoreVertical,
  Play,
  Plus,
  Radio,
  Share2,
  Shuffle,
  Smartphone,
  Trash2,
  User,
  Wifi,
  X,
} from 'lucide-react';
import { apiUrl, publicAssetUrl } from '../services/apiBase';
import { Track } from '../data/musicCatalog';
import {
  AlbumDetailResult,
  ArtistDetailResult,
  musicNetworkClient,
  VisitorSessionState,
} from '../services/musicNetworkClient';
import { InAppPlayerState } from '../services/inAppPlayerManager';
import {
  AccentConfig,
  BaseThemeId,
  RadioTunerMode,
  SoundCapsuleSummary,
  THEMES,
  formatStorageBytes,
} from '../services/libraryStore';
import { ACCENT_PRESETS } from '../services/dynamicColorExtractor';
import { EqualizerConfig } from '../services/webAudioEqualizer';
import { AppUpdateCheckResult, canUseNativeWindowsUpdater, formatApkSize, WindowsUpdateInstallProgress } from '../services/appUpdateService';
import { EqualizerPanel } from './EqualizerPanel';
import { TrackArtwork } from './TrackArtwork';
import { SpotifyBadge, TrackWithSource, isSpotifyTrack } from './SpotifySuggestionsSection';

async function fetchWithTimeout(input: string, init: RequestInit & { timeoutMs?: number } = {}): Promise<Response> {
  const { timeoutMs = 5000, ...rest } = init;
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(input, { ...rest, signal: controller.signal });
  } finally {
    window.clearTimeout(timer);
  }
}

function isTopmostModalDialog(el: HTMLElement | null): boolean {
  if (!el || typeof document === 'undefined') return true;
  const dialogs = document.querySelectorAll('[role="dialog"][aria-modal="true"]');
  if (dialogs.length === 0) return true;
  return dialogs[dialogs.length - 1] === el;
}

function ModalBackdrop({
  title,
  subtitle,
  onClose,
  rightSlot,
  children,
}: {
  title: string;
  subtitle?: string;
  onClose: () => void;
  rightSlot?: React.ReactNode;
  children: React.ReactNode;
}) {
  const dialogRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const prevFocused = document.activeElement as HTMLElement | null;
    const container = dialogRef.current;
    if (container && !container.contains(prevFocused)) {
      container.focus({ preventScroll: true });
    }
    const onKey = (e: KeyboardEvent) => {
      if (!isTopmostModalDialog(dialogRef.current)) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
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
  }, [onClose]);

  return (
    <div
      className="fixed inset-0 z-50 bg-black/70 flex items-end sm:items-center justify-center p-0 sm:p-4 animate-fade-in"
      onClick={onClose}
    >
      <div
        ref={dialogRef}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(e) => e.stopPropagation()}
        className="w-full sm:max-w-lg max-h-[86vh] flex flex-col rounded-t-[24px] sm:rounded-[24px] liquid-glass-strong text-[var(--fm-text)] shadow-2xl overflow-hidden animate-scale-in focus:outline-none"
      >
        <div className="px-5 py-4 border-b border-[var(--fm-glass-border)] flex items-center justify-between gap-3 shrink-0">
          <div className="min-w-0">
            <h3 className="text-base sm:text-lg font-semibold text-[var(--fm-text)] truncate">{title}</h3>
            {subtitle && (
              <p className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5">{subtitle}</p>
            )}
          </div>
          <div className="flex items-center gap-2 shrink-0">
            {rightSlot}
            <button
              type="button"
              onClick={onClose}
              aria-label={`Close ${title}`}
              className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] transition-colors cursor-pointer"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>
        <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain p-5 pb-[max(1.25rem,env(safe-area-inset-bottom))] sm:pb-5">
          {children}
        </div>
      </div>
    </div>
  );
}

/**
 * Unified Up Next Queue: shows active/manually queued tracks + YouTube suggested tracks
 * together in one seamless list WITHOUT any "YT Suggested Next" section header line.
 */
export function UpNextQueueModal({
  state,
  onPlayQueueIndex,
  onRemoveQueueIndex,
  onMoveQueueItem,
  onSelectRadioTuner,
  onClearUpcoming,
  onSaveQueueAsPlaylist,
  onPlaySuggestion,
  onEnqueueSuggestion,
  onToggleAutoplay,
  onClose,
}: {
  state: InAppPlayerState;
  onPlayQueueIndex: (index: number) => void;
  onRemoveQueueIndex: (index: number) => void;
  onMoveQueueItem?: (fromIndex: number, toIndex: number) => void;
  onSelectRadioTuner?: (tuner: RadioTunerMode) => void;
  onClearUpcoming: () => void;
  onSaveQueueAsPlaylist?: (tracks: Track[], name: string) => void;
  onPlaySuggestion: (track: Track) => void;
  onEnqueueSuggestion: (track: Track) => void;
  onToggleAutoplay: () => void;
  onClose: () => void;
}) {
  const [dragFromIdx, setDragFromIdx] = useState<number | null>(null);
  const [showSaveForm, setShowSaveForm] = useState(false);
  const [playlistTitle, setPlaylistTitle] = useState('');
  const queueIds = useMemo(() => new Set(state.queue.map((t) => t.id)), [state.queue]);
  const queuedSuggested = useMemo(
    () => state.suggestedTracks.filter((t) => !queueIds.has(t.id)),
    [queueIds, state.suggestedTracks]
  );
  const hasUpcoming = state.queue.length - 1 > state.queueIndex;
  const totalCount = state.queue.length + queuedSuggested.length;
  const tunerModes: Array<[RadioTunerMode, string]> = [
    ['all', 'All'],
    ['familiar', 'Familiar'],
    ['discover', 'Discover'],
    ['deep_cuts', 'Deep Cuts'],
    ['chill', 'Chill'],
    ['upbeat', 'Upbeat'],
  ];

  const openSaveForm = () => {
    const baseName = state.currentTrack?.title
      ? `${state.currentTrack.title} Mix`
      : `Queue Mix (${state.queue.length})`;
    setPlaylistTitle(baseName.slice(0, 60));
    setShowSaveForm(true);
  };

  return (
    <ModalBackdrop
      title="Queue"
      subtitle={totalCount > 0 ? `${totalCount} ${totalCount === 1 ? 'track' : 'tracks'}` : undefined}
      onClose={onClose}
      rightSlot={
        <div className="flex items-center gap-1.5">
          {state.queue.length > 0 && onSaveQueueAsPlaylist && (
            <button
              type="button"
              onClick={() => (showSaveForm ? setShowSaveForm(false) : openSaveForm())}
              title="Save queue as playlist"
              className="px-2.5 py-1 rounded-full text-xs font-semibold bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] flex items-center gap-1 transition-colors cursor-pointer"
            >
              <ListPlus className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
              <span className="hidden sm:inline">Save</span>
            </button>
          )}
          {hasUpcoming && (
            <button
              type="button"
              onClick={onClearUpcoming}
              className="px-2.5 py-1 rounded-full text-xs font-semibold bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] transition-colors cursor-pointer"
            >
              Clear
            </button>
          )}
          <button
            type="button"
            onClick={onToggleAutoplay}
            className={`px-3 py-1 rounded-full text-xs font-semibold border transition-colors cursor-pointer ${
              state.autoplayEnabled
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)]'
            }`}
          >
            {state.autoplayEnabled ? 'Autoplay On' : 'Autoplay Off'}
          </button>
        </div>
      }
    >
      {showSaveForm && state.queue.length > 0 && onSaveQueueAsPlaylist && (
        <form
          onSubmit={(e) => {
            e.preventDefault();
            const trimmed = playlistTitle.trim();
            if (!trimmed) return;
            onSaveQueueAsPlaylist(state.queue, trimmed);
            setShowSaveForm(false);
          }}
          className="mb-3 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-accent-border)] p-3 space-y-2.5 animate-fade-in"
        >
          <div className="text-xs font-semibold text-[var(--fm-text)] tabular-nums">
            Save {state.queue.length} queued {state.queue.length === 1 ? 'track' : 'tracks'} as playlist
          </div>
          <div className="flex items-center gap-2">
            <input
              autoFocus
              type="text"
              value={playlistTitle}
              onChange={(e) => setPlaylistTitle(e.target.value)}
              placeholder="Playlist name"
              maxLength={60}
              className="flex-1 min-w-0 h-9 px-3 rounded-xl liquid-glass-input text-xs text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
            />
            <button
              type="button"
              onClick={() => setShowSaveForm(false)}
              className="h-9 px-3 rounded-xl text-xs font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!playlistTitle.trim()}
              className="h-9 px-3.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold disabled:opacity-40 cursor-pointer"
            >
              Save
            </button>
          </div>
        </form>
      )}

      {onSelectRadioTuner && (
        <div className="flex items-center gap-1.5 overflow-x-auto pb-2.5 mb-2 no-scrollbar">
          {tunerModes.map(([id, label]) => {
            const active = state.radioTuner === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => onSelectRadioTuner(id)}
                className={`shrink-0 px-3 py-1 rounded-full text-xs font-semibold border transition-colors cursor-pointer ${
                  active
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                    : 'bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] border-[var(--fm-glass-border)] hover:text-[var(--fm-text)]'
                }`}
              >
                {label}
              </button>
            );
          })}
        </div>
      )}
      {totalCount === 0 ? (
        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-5 text-center">
          <div className="text-sm font-semibold text-[var(--fm-text)]">Your queue is empty</div>
          <div className="text-xs text-[var(--fm-text-muted)] mt-1">
            Play any track, album, or radio mix to line up upcoming songs
          </div>
        </div>
      ) : (
      <div className="space-y-2">
        {state.queue.map((track, idx) => {
          const isCurrent = idx === state.queueIndex;
          const canMoveUp = !isCurrent && idx > 0 && idx - 1 !== state.queueIndex;
          const canMoveDown = !isCurrent && idx < state.queue.length - 1 && idx + 1 !== state.queueIndex;
          return (
            <div
              key={`q_${track.id}_${idx}`}
              role="button"
              tabIndex={0}
              draggable={!isCurrent && Boolean(onMoveQueueItem)}
              onDragStart={() => setDragFromIdx(idx)}
              onDragOver={(e) => {
                if (dragFromIdx !== null && !isCurrent) e.preventDefault();
              }}
              onDrop={() => {
                if (dragFromIdx !== null && !isCurrent && dragFromIdx !== idx) {
                  onMoveQueueItem?.(dragFromIdx, idx);
                }
                setDragFromIdx(null);
              }}
              onDragEnd={() => setDragFromIdx(null)}
              onClick={() => onPlayQueueIndex(idx)}
              onKeyDown={(e) => {
                if (e.target !== e.currentTarget) return;
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault();
                  onPlayQueueIndex(idx);
                }
              }}
              className={`flex items-center gap-2.5 p-2.5 rounded-[14px] border cursor-pointer transition-colors ${
                isCurrent
                  ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)]'
                  : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
              }`}
            >
              {!isCurrent && onMoveQueueItem && (
                <GripVertical className="w-3.5 h-3.5 text-[var(--fm-text-muted)] shrink-0 cursor-grab" />
              )}
              <TrackArtwork
                src={track.thumbnail}
                alt={track.title}
                className="w-11 h-11 rounded-[10px] shrink-0"
              />
              <div className="flex-1 min-w-0">
                <div
                  className={`text-sm font-semibold truncate ${
                    isCurrent ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                  }`}
                >
                  {track.title}
                </div>
                <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums">
                  {track.artist} · {track.durationFormatted}
                </div>
              </div>
              {!isCurrent && (
                <div className="flex items-center gap-0.5 shrink-0">
                  {onMoveQueueItem && (
                    <>
                      <button
                        type="button"
                        disabled={!canMoveUp}
                        onClick={(e) => {
                          e.stopPropagation();
                          if (canMoveUp) onMoveQueueItem(idx, idx - 1);
                        }}
                        title="Move up"
                        aria-label={`Move ${track.title} up`}
                        className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] disabled:opacity-25 transition-colors cursor-pointer"
                      >
                        <ArrowUp className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        disabled={!canMoveDown}
                        onClick={(e) => {
                          e.stopPropagation();
                          if (canMoveDown) onMoveQueueItem(idx, idx + 1);
                        }}
                        title="Move down"
                        aria-label={`Move ${track.title} down`}
                        className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] disabled:opacity-25 transition-colors cursor-pointer"
                      >
                        <ArrowDown className="w-3.5 h-3.5" />
                      </button>
                    </>
                  )}
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      onRemoveQueueIndex(idx);
                    }}
                    title="Remove from queue"
                    aria-label={`Remove ${track.title} from queue`}
                    className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] shrink-0 transition-colors cursor-pointer"
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}
            </div>
          );
        })}

        {queuedSuggested.map((sug) => (
          <div
            key={`qs_${sug.id}`}
            role="button"
            tabIndex={0}
            onClick={() => onPlaySuggestion(sug)}
            onKeyDown={(e) => {
              if (e.target !== e.currentTarget) return;
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                onPlaySuggestion(sug);
              }
            }}
            className="flex items-center gap-3 p-2.5 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
          >
            <TrackArtwork
              src={sug.thumbnail}
              alt={sug.title}
              className="w-11 h-11 rounded-[10px] shrink-0"
            />
            <div className="flex-1 min-w-0">
              <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                {sug.title}
              </div>
              <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums flex items-center gap-1.5">
                <span className="truncate">{sug.artist} · {sug.durationFormatted}</span>
                {isSpotifyTrack(sug as TrackWithSource) && <SpotifyBadge compact />}
              </div>
            </div>
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onEnqueueSuggestion(sug);
              }}
              className="shrink-0 px-2.5 py-1 rounded-full text-[11px] font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] cursor-pointer"
            >
              + Queue
            </button>
          </div>
        ))}
      </div>
      )}
    </ModalBackdrop>
  );
}

export function ListeningHistoryModal({
  historyTracks,
  playCounts,
  onPlayTrack,
  onOpenTrackOptions,
  onOpenSoundCapsule,
  onClearHistory,
  onClose,
}: {
  historyTracks: Track[];
  playCounts: Record<string, number>;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onOpenTrackOptions: (track: Track) => void;
  onOpenSoundCapsule?: () => void;
  onClearHistory?: () => void;
  onClose: () => void;
}) {
  const [confirmClear, setConfirmClear] = useState(false);

  return (
    <ModalBackdrop
      title="Listening history"
      subtitle="Recently played"
      rightSlot={
        <div className="flex items-center gap-1.5">
          {historyTracks.length > 0 && onClearHistory && !confirmClear && (
            <button
              type="button"
              onClick={() => setConfirmClear(true)}
              title="Clear listening history"
              className="px-2.5 py-1 rounded-full text-xs font-semibold bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-rose-500 dark:hover:text-rose-400 flex items-center gap-1 transition-colors cursor-pointer"
            >
              <Trash2 className="w-3.5 h-3.5" />
              <span className="hidden sm:inline">Clear</span>
            </button>
          )}
          {onOpenSoundCapsule && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenSoundCapsule();
              }}
              className="px-3 py-1 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)] text-[var(--fm-accent)] flex items-center gap-1.5 cursor-pointer"
            >
              <Disc3 className="w-3.5 h-3.5" />
              <span>Sound Capsule</span>
            </button>
          )}
        </div>
      }
      onClose={onClose}
    >
      {confirmClear && historyTracks.length > 0 && onClearHistory && (
        <div className="mb-3 rounded-[16px] bg-rose-500/10 border border-rose-500/30 p-3.5 space-y-2.5 animate-fade-in">
          <div className="text-xs font-medium text-[var(--fm-text)]">
            Clear all {historyTracks.length} {historyTracks.length === 1 ? 'track' : 'tracks'} from listening history? Your liked songs and playlists will not be affected.
          </div>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setConfirmClear(false)}
              className="px-3 py-1.5 rounded-full text-xs font-medium bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={() => {
                onClearHistory();
                setConfirmClear(false);
              }}
              className="px-3.5 py-1.5 rounded-full text-xs font-semibold bg-rose-600 text-white hover:bg-rose-500 cursor-pointer"
            >
              Clear history
            </button>
          </div>
        </div>
      )}

      {historyTracks.length === 0 ? (
        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-5 text-sm text-[var(--fm-text-muted)]">
          No listening history yet. Play a track to start recording sessions.
        </div>
      ) : (
        <div className="space-y-2">
          {historyTracks.map((track) => {
            const plays = playCounts[track.id] || 1;
            return (
              <div
                key={`hist_${track.id}`}
                role="button"
                tabIndex={0}
                onClick={() => {
                  onPlayTrack(track, [track]);
                  onClose();
                }}
                onKeyDown={(e) => {
                  if (e.target !== e.currentTarget) return;
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    onPlayTrack(track, [track]);
                    onClose();
                  }
                }}
                className="flex items-center gap-3 p-2.5 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
              >
                <TrackArtwork
                  src={track.thumbnail}
                  alt={track.title}
                  className="w-12 h-12 rounded-[12px] shrink-0"
                />
                <div className="flex-1 min-w-0">
                  <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                    {track.title}
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums">
                    {track.artist} · {plays} {plays === 1 ? 'play' : 'plays'}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    onOpenTrackOptions(track);
                  }}
                  aria-label={`Options for ${track.title}`}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
                >
                  <MoreVertical className="w-4 h-4" />
                </button>
              </div>
            );
          })}
        </div>
      )}
    </ModalBackdrop>
  );
}

export function CommunityModal({
  tracks,
  currentTrack,
  sessionState,
  onPlayTrack,
  onShareTrack,
  onClose,
}: {
  tracks: Track[];
  currentTrack: Track | null;
  sessionState: VisitorSessionState;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onShareTrack: (track: Track) => void;
  onClose: () => void;
}) {
  return (
    <ModalBackdrop title="Community & Live Picks" onClose={onClose}>
      <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 mb-4">
        <div className="text-sm font-semibold text-[var(--fm-accent)]">
          {sessionState.isPublicBrowsingActive
            ? 'Connected to public feed'
            : 'InnerTube guest radio'}
        </div>
        <div className="text-xs text-[var(--fm-text-muted)] mt-0.5">
          Client {sessionState.clientName} · {sessionState.statusMessage}
        </div>
        {currentTrack && (
          <button
            type="button"
            onClick={() => onShareTrack(currentTrack)}
            className="mt-3 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] cursor-pointer"
          >
            Share now playing: {currentTrack.title}
          </button>
        )}
      </div>

      <h4 className="text-sm font-semibold text-[var(--fm-text)] mb-2.5">
        Featured rotation
      </h4>
      <div className="space-y-2">
        {tracks.slice(0, 8).map((track) => (
          <div
            key={`comm_${track.id}`}
            onClick={() => {
              onPlayTrack(track, [track]);
              onClose();
            }}
            className="flex items-center gap-3 p-2.5 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
          >
            <TrackArtwork
              src={track.thumbnail}
              alt={track.title}
              className="w-12 h-12 rounded-[12px] shrink-0"
            />
            <div className="flex-1 min-w-0">
              <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                {track.title}
              </div>
              <div className="text-xs text-[var(--fm-text-muted)] truncate">
                {track.artist} · {track.vibe}
              </div>
            </div>
            <Play className="w-4 h-4 text-[var(--fm-accent)] fill-current shrink-0" />
          </div>
        ))}
      </div>
    </ModalBackdrop>
  );
}

export function ProfileSettingsModal({
  historyCount,
  totalPlays,
  favoriteCount,
  downloadCount,
  downloadsDirectory,
  offlineStorageBytes,
  orphanedOfflineCount = 0,
  onClearOrphanedOffline,
  localTrackCount,
  localFolderCount,
  dynamicColorEnabled,
  loudnessNormalization = true,
  themeName,
  eqProfileName,
  appVersion,
  isDesktopShell = false,
  isInstalledPwa = false,
  hasNativeInstallPrompt = false,
  updateResult,
  updateInstallProgress,
  isCheckingUpdate,
  onCheckUpdates,
  onInstallWindowsUpdate,
  onOpenReleaseDownload,
  onOpenInstallShortcut,
  onOpenWebsite,
  onOpenLocalSongs,
  onToggleDynamicColor,
  onToggleLoudnessNormalization,
  onOpenSoundCapsule,
  onOpenHandoff,
  onOpenThemeStudio,
  onOpenEqualizer,
  onOpenFullBackupSettings,
  onClose,
}: {
  sessionState?: VisitorSessionState;
  historyCount: number;
  totalPlays: number;
  favoriteCount: number;
  downloadCount: number;
  downloadsDirectory?: string;
  offlineStorageBytes?: number;
  orphanedOfflineCount?: number;
  onClearOrphanedOffline?: () => void;
  localTrackCount?: number;
  localFolderCount?: number;
  dynamicColorEnabled: boolean;
  loudnessNormalization?: boolean;
  themeName: string;
  eqProfileName: string;
  appVersion: string;
  isDesktopShell?: boolean;
  isInstalledPwa?: boolean;
  hasNativeInstallPrompt?: boolean;
  updateResult: AppUpdateCheckResult | null;
  updateInstallProgress?: WindowsUpdateInstallProgress | null;
  isCheckingUpdate: boolean;
  onCheckUpdates: () => void;
  onInstallWindowsUpdate?: (url: string, version: string) => void;
  onOpenReleaseDownload: (url: string) => void;
  onOpenInstallShortcut?: () => void;
  onOpenWebsite?: () => void;
  onRefreshVisitorSession?: () => void;
  onOpenLocalSongs?: () => void;
  onToggleDynamicColor: (enabled: boolean) => void;
  onToggleLoudnessNormalization?: (enabled: boolean) => void;
  onOpenSoundCapsule?: () => void;
  onOpenHandoff?: () => void;
  onOpenThemeStudio: () => void;
  onOpenEqualizer: () => void;
  onOpenFullBackupSettings: () => void;
  onClose: () => void;
}) {
  return (
    <ModalBackdrop title="Settings" onClose={onClose}>
      <div className="space-y-3">
        {/* 0. App Shortcut (iPhone & Mac Web App Install) */}
        {!isDesktopShell && (
          <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 flex items-center justify-between gap-3">
            <div className="flex items-start gap-3 min-w-0">
              <div className="w-10 h-10 rounded-full bg-[var(--fm-accent-subtle)] flex items-center justify-center text-[var(--fm-accent)] shrink-0">
                <Smartphone className="w-4 h-4" />
              </div>
              <div className="min-w-0">
                <div className="text-sm font-semibold text-[var(--fm-text)]">
                  {isInstalledPwa ? 'App Shortcut Active' : 'Install as App Shortcut'}
                </div>
                <div className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                  {isInstalledPwa
                    ? 'Running in full-screen standalone app mode'
                    : hasNativeInstallPrompt
                    ? 'Add FM Music to your Mac / desktop dock with 1 click'
                    : 'Add FM Music to iPhone Home Screen or Mac Dock for native app feel'}
                </div>
              </div>
            </div>
            {!isInstalledPwa && onOpenInstallShortcut && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenInstallShortcut();
                }}
                className="px-3.5 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold shrink-0 cursor-pointer"
              >
                {hasNativeInstallPrompt ? 'Install' : 'How to Add'}
              </button>
            )}
          </div>
        )}

        {/* 0b. Promotional Website & Multi-Platform Download Portal */}
        {onOpenWebsite && (
          <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 flex items-center justify-between gap-3">
            <div className="flex items-start gap-3 min-w-0">
              <div className="w-10 h-10 rounded-full bg-[var(--fm-accent-subtle)] flex items-center justify-center text-[var(--fm-accent)] shrink-0">
                <Globe className="w-4 h-4" />
              </div>
              <div className="min-w-0">
                <div className="text-sm font-semibold text-[var(--fm-text)]">
                  Website &amp; All Downloads
                </div>
                <div className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                  Android, Windows, Mac, and iPhone installers and setup steps
                </div>
              </div>
            </div>
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenWebsite();
              }}
              className="px-3.5 py-1.5 rounded-full liquid-glass-button text-xs font-semibold text-[var(--fm-text)] shrink-0 cursor-pointer"
            >
              Open Site
            </button>
          </div>
        )}

        {/* 1. Storage & Local Songs */}
        <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-2.5">
          <div className="flex items-start gap-3">
            <div className="w-10 h-10 rounded-full bg-[var(--fm-accent-subtle)] flex items-center justify-center text-[var(--fm-accent)] shrink-0">
              <HardDrive className="w-4 h-4" />
            </div>
            <div className="flex-1 min-w-0">
              <div className="text-sm font-semibold text-[var(--fm-text)]">
                Downloaded Songs Storage
              </div>
              <div className="text-xs text-[var(--fm-text-muted)] break-all mt-0.5">
                Location: <span className="text-[var(--fm-text)] font-mono">{downloadsDirectory || 'Music\\FM Music'}</span>
                {typeof offlineStorageBytes === 'number' && offlineStorageBytes > 0 && (
                  <span className="tabular-nums"> · {formatStorageBytes(offlineStorageBytes)} used</span>
                )}
              </div>
            </div>
          </div>
          {orphanedOfflineCount > 0 && onClearOrphanedOffline && (
            <div className="flex items-center justify-between gap-2 rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2 text-xs">
              <span className="text-[var(--fm-text-muted)] tabular-nums">
                {orphanedOfflineCount} orphaned offline {orphanedOfflineCount === 1 ? 'file' : 'files'}
              </span>
              <button
                type="button"
                onClick={onClearOrphanedOffline}
                className="px-2.5 py-1 rounded-full bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] font-semibold cursor-pointer"
              >
                Clean up
              </button>
            </div>
          )}
          {onOpenLocalSongs && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenLocalSongs();
              }}
              className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
            >
              <div className="flex items-center gap-2.5 min-w-0">
                <FolderOpen className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
                <div className="min-w-0">
                  <div className="text-sm font-medium text-[var(--fm-text)]">Local Songs &amp; Folders</div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums">
                    {localTrackCount || 0} songs · {localFolderCount ? `${localFolderCount} selected folders` : 'Auto-scan Music & Downloads'}
                  </div>
                </div>
              </div>
              <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
            </button>
          )}
        </div>

        {/* 2. Statistics & Sound Capsule */}
        <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4">
          <div className="flex items-center justify-between mb-3">
            <div className="text-[15px] font-semibold text-[var(--fm-text)]">Statistics</div>
            {onOpenSoundCapsule && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenSoundCapsule();
                }}
                className="px-3 py-1 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)] text-[var(--fm-accent)] flex items-center gap-1.5 cursor-pointer"
              >
                <Disc3 className="w-3.5 h-3.5" />
                <span>Sound Capsule</span>
              </button>
            )}
          </div>
          <div className="grid grid-cols-4 gap-2">
            {[
              ['Plays', totalPlays],
              ['History', historyCount],
              ['Liked', favoriteCount],
              ['Saved', downloadCount],
            ].map(([label, val]) => (
              <div
                key={String(label)}
                className="rounded-[14px] bg-[var(--fm-bg-elevated)] p-2.5 text-center"
              >
                <div className="text-base font-semibold tabular-nums text-[var(--fm-accent)]">{val}</div>
                <div className="text-[11px] text-[var(--fm-text-muted)]">{label}</div>
              </div>
            ))}
          </div>
        </div>

        {/* 3. Integrations & Personalization */}
        <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-2.5">
          <div className="text-[15px] font-semibold text-[var(--fm-text)]">
            Integrations & Personalization
          </div>

          <label className="flex items-center justify-between gap-3 cursor-pointer py-1">
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">
                Dynamic Album-Art Colors
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Adaptive Material You accents from active cover
              </div>
            </div>
            <input
              type="checkbox"
              checked={dynamicColorEnabled}
              onChange={(e) => onToggleDynamicColor(e.target.checked)}
              className="w-5 h-5 accent-[var(--fm-accent)]"
            />
          </label>

          {onToggleLoudnessNormalization && (
            <label className="flex items-center justify-between gap-3 cursor-pointer py-1">
              <div>
                <div className="text-sm font-medium text-[var(--fm-text)]">
                  Volume Normalization
                </div>
                <div className="text-xs text-[var(--fm-text-muted)]">
                  Balance perceived loudness smoothly across tracks
                </div>
              </div>
              <input
                type="checkbox"
                checked={loudnessNormalization}
                onChange={(e) => onToggleLoudnessNormalization(e.target.checked)}
                className="w-5 h-5 accent-[var(--fm-accent)]"
              />
            </label>
          )}

          {onOpenHandoff && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenHandoff();
              }}
              className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
            >
              <div className="flex items-center gap-2.5">
                <Wifi className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
                <div>
                  <div className="text-sm font-medium text-[var(--fm-text)]">Wi-Fi Handoff (LAN)</div>
                  <div className="text-xs text-[var(--fm-text-muted)]">
                    Beam playback and sync playlists on local Wi-Fi
                  </div>
                </div>
              </div>
              <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
            </button>
          )}

          <button
            type="button"
            onClick={() => {
              onClose();
              onOpenThemeStudio();
            }}
            className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
          >
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">
                Themes &amp; Accent
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                {themeName} · Palette Studio
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
          </button>

          <button
            type="button"
            onClick={() => {
              onClose();
              onOpenEqualizer();
            }}
            className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
          >
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">Audio Equalizer</div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Active profile: {eqProfileName}
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
          </button>

          <button
            type="button"
            onClick={() => {
              onClose();
              onOpenFullBackupSettings();
            }}
            className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
          >
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">
                Backup &amp; Advanced Preferences
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Export playlists, crossfade, and playback speed
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
          </button>
        </div>

        {/* 4. App Updates */}
        <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <div>
              <div className="text-[15px] font-semibold text-[var(--fm-text)] tabular-nums">
                App Updates (v{appVersion})
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Check GitHub releases for newer builds
              </div>
            </div>
            <button
              type="button"
              onClick={onCheckUpdates}
              disabled={isCheckingUpdate}
              className="px-4 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold disabled:opacity-60 shrink-0 cursor-pointer"
            >
              {isCheckingUpdate ? 'Checking...' : 'Check Latest'}
            </button>
          </div>
          {updateResult?.error && (
            <div className="text-xs text-rose-500">{updateResult.error}</div>
          )}
          {updateResult && !updateResult.error && (
            <div className="rounded-[14px] bg-[var(--fm-bg-elevated)] p-3 text-xs space-y-2">
              {updateResult.updateAvailable ? (
                <>
                  <div className="font-semibold text-[var(--fm-accent)] tabular-nums">
                    Latest Available: v{updateResult.latestVersion} (
                    {formatApkSize(updateResult.sizeBytes)})
                  </div>
                  {updateInstallProgress &&
                    (updateInstallProgress.phase === 'downloading' ||
                      updateInstallProgress.phase === 'verifying' ||
                      updateInstallProgress.phase === 'installing') && (
                      <div className="space-y-1.5">
                        <div className="flex items-center justify-between text-[11px] text-[var(--fm-text-muted)]">
                          <span>
                            {updateInstallProgress.phase === 'downloading'
                              ? 'Downloading update...'
                              : updateInstallProgress.phase === 'verifying'
                              ? 'Verifying installer...'
                              : 'Installing & restarting...'}
                          </span>
                          <span className="tabular-nums">{updateInstallProgress.percent}%</span>
                        </div>
                        <div className="h-1.5 w-full rounded-full bg-[var(--fm-glass-border)] overflow-hidden">
                          <div
                            className="h-full bg-[var(--fm-accent)] transition-[width]"
                            style={{ width: `${updateInstallProgress.percent}%` }}
                          />
                        </div>
                      </div>
                    )}
                  {updateInstallProgress?.phase === 'error' && updateInstallProgress.error && (
                    <div className="text-[11px] text-rose-500">{updateInstallProgress.error}</div>
                  )}
                  <div className="flex flex-wrap gap-2 pt-1">
                    {updateResult.apkDownloadUrl && (
                      <button
                        type="button"
                        disabled={
                          updateInstallProgress?.phase === 'downloading' ||
                          updateInstallProgress?.phase === 'verifying' ||
                          updateInstallProgress?.phase === 'installing'
                        }
                        onClick={() => {
                          if (canUseNativeWindowsUpdater() && onInstallWindowsUpdate) {
                            onInstallWindowsUpdate(
                              updateResult.apkDownloadUrl!,
                              updateResult.latestVersion
                            );
                          } else {
                            onOpenReleaseDownload(updateResult.apkDownloadUrl!);
                          }
                        }}
                        className="px-3.5 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold disabled:opacity-60 cursor-pointer"
                      >
                        {canUseNativeWindowsUpdater()
                          ? 'Update & Restart Now'
                          : 'Download Latest Installer'}
                      </button>
                    )}
                  </div>
                </>
              ) : (
                <div className="text-[var(--fm-text-muted)] tabular-nums">
                  Up to date on v{appVersion}.
                </div>
              )}
            </div>
          )}
        </div>
      </div>
    </ModalBackdrop>
  );
}

export function InstallShortcutModal({
  hasNativeInstallPrompt,
  onTriggerNativeInstall,
  onClose,
}: {
  hasNativeInstallPrompt: boolean;
  onTriggerNativeInstall: () => void;
  onClose: () => void;
}) {
  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : '';
  const isIos = /iPad|iPhone|iPod/i.test(ua) || (typeof navigator !== 'undefined' && navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const isMac = /Macintosh|Mac OS X/i.test(ua) && !isIos;

  return (
    <ModalBackdrop title="Install FM Music Shortcut" onClose={onClose}>
      <div className="space-y-3 text-sm">
        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 flex items-center gap-3">
          <img src={publicAssetUrl('icon-180.png')} alt="FM Music" className="w-12 h-12 rounded-2xl shadow-lg shrink-0" />
          <div>
            <div className="font-semibold text-[var(--fm-text)]">FM Music App Shortcut</div>
            <div className="text-xs text-[var(--fm-text-muted)]">
              Standalone window with media controls and automatic updates.
            </div>
          </div>
        </div>

        {hasNativeInstallPrompt && (
          <button
            type="button"
            onClick={() => {
              onTriggerNativeInstall();
              onClose();
            }}
            className="w-full py-3 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-sm cursor-pointer hover:brightness-105 transition"
          >
            Install FM Music Shortcut
          </button>
        )}

        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-2.5">
          <div className="text-xs font-semibold text-[var(--fm-accent)]">
            {isIos ? 'iPhone / iPad (Safari)' : isMac ? 'MacBook / iMac (Safari or Chrome)' : 'Quick install guide'}
          </div>

          {isIos ? (
            <ol className="text-xs text-[var(--fm-text-muted)] space-y-2 list-decimal list-inside">
              <li>Open this page in <strong className="text-[var(--fm-text)]">Safari</strong> on your iPhone.</li>
              <li>Tap the <strong className="text-[var(--fm-text)]">Share</strong> button at the bottom bar.</li>
              <li>Scroll down and tap <strong className="text-[var(--fm-text)]">Add to Home Screen</strong> → <strong className="text-[var(--fm-text)]">Add</strong>.</li>
            </ol>
          ) : isMac ? (
            <ol className="text-xs text-[var(--fm-text-muted)] space-y-2 list-decimal list-inside">
              <li>In <strong className="text-[var(--fm-text)]">Safari</strong>: click <strong className="text-[var(--fm-text)]">File → Add to Dock…</strong> (or Share → Add to Dock).</li>
              <li>In <strong className="text-[var(--fm-text)]">Chrome / Brave / Edge</strong>: click the Install App icon in the address bar.</li>
              <li>Launch FM Music from your Mac Dock or Spotlight.</li>
            </ol>
          ) : (
            <ol className="text-xs text-[var(--fm-text-muted)] space-y-2 list-decimal list-inside">
              <li><strong className="text-[var(--fm-text)]">iPhone Safari:</strong> Share button → Add to Home Screen.</li>
              <li><strong className="text-[var(--fm-text)]">Mac Safari:</strong> File → Add to Dock.</li>
              <li><strong className="text-[var(--fm-text)]">Chrome / Edge:</strong> Click Install App in the address bar.</li>
            </ol>
          )}
        </div>
      </div>
    </ModalBackdrop>
  );
}

export function EqualizerModal({
  config,
  onChangeConfig,
  onClose,
}: {
  config: EqualizerConfig;
  onChangeConfig: (cfg: EqualizerConfig) => void;
  onClose: () => void;
}) {
  return (
    <ModalBackdrop title="Audio Equalizer" onClose={onClose}>
      <EqualizerPanel config={config} onChange={onChangeConfig} />
    </ModalBackdrop>
  );
}

export function TrackOptionsModal({
  track,
  isFavorite,
  isDownloaded,
  downloadsLabel,
  sleepTimerRemainingSec,
  onPlayNow,
  onPlayNext,
  onAddToQueue,
  onStartRadio,
  onOpenQueue,
  onOpenSleepTimer,
  onToggleFavorite,
  onToggleDownload,
  onExportOfflineTrack,
  onAddToPlaylist,
  onOpenArtist,
  onOpenAlbum,
  isArtistFollowed,
  onToggleFollowArtist,
  onNotInterestedTrack,
  onBlockArtist,
  onShare,
  onClose,
}: {
  track: Track;
  isFavorite: boolean;
  isDownloaded: boolean;
  downloadsLabel?: string;
  sleepTimerRemainingSec?: number | null;
  onPlayNow: () => void;
  onPlayNext: () => void;
  onAddToQueue: () => void;
  onStartRadio: () => void;
  onOpenQueue: () => void;
  onOpenSleepTimer: () => void;
  onToggleFavorite: () => void;
  onToggleDownload: () => void;
  onExportOfflineTrack?: () => void;
  onAddToPlaylist: () => void;
  onOpenArtist?: (artistName: string) => void;
  onOpenAlbum?: (albumTitle: string, artistName: string) => void;
  isArtistFollowed?: boolean;
  onToggleFollowArtist?: (artistName: string) => void;
  onNotInterestedTrack?: () => void;
  onBlockArtist?: (artistName: string) => void;
  onShare: () => void;
  onClose: () => void;
}) {
  const sleepLabel =
    sleepTimerRemainingSec && sleepTimerRemainingSec > 0
      ? `Sleep timer (${Math.max(1, Math.ceil(sleepTimerRemainingSec / 60))}m left)`
      : 'Sleep timer';
  const isLocalTrack =
    track.id.startsWith('local_') || Boolean(track.fallbackAudio?.startsWith('/api/local-audio'));

  const items = [
    {
      label: 'Play now',
      icon: <Play className="w-4 h-4 text-[var(--fm-accent)]" />,
      action: onPlayNow,
    },
    {
      label: 'Play next',
      icon: <CornerDownRight className="w-4 h-4 text-[var(--fm-text)]" />,
      action: onPlayNext,
    },
    {
      label: 'Add to queue',
      icon: <Plus className="w-4 h-4 text-[var(--fm-text)]" />,
      action: onAddToQueue,
    },
    {
      label: 'Start radio (similar songs)',
      icon: <Radio className="w-4 h-4 text-[var(--fm-accent)]" />,
      action: onStartRadio,
    },
    {
      label: 'View queue',
      icon: <ListMusic className="w-4 h-4 text-[var(--fm-text)]" />,
      action: onOpenQueue,
    },
    {
      label: sleepLabel,
      icon: (
        <Clock
          className={`w-4 h-4 ${
            sleepTimerRemainingSec && sleepTimerRemainingSec > 0
              ? 'text-[var(--fm-accent)]'
              : 'text-[var(--fm-text)]'
          }`}
        />
      ),
      action: onOpenSleepTimer,
    },
    {
      label: isFavorite ? 'Remove from Liked' : 'Save to Liked',
      icon: (
        <Heart
          className={`w-4 h-4 text-[var(--fm-accent)] ${isFavorite ? 'fill-current' : ''}`}
        />
      ),
      action: onToggleFavorite,
    },
    ...(!isLocalTrack
      ? [
          {
            label: isDownloaded
              ? 'Remove from Downloads'
              : downloadsLabel || 'Save for offline playback',
            icon: <Download className="w-4 h-4 text-[var(--fm-text)]" />,
            action: onToggleDownload,
          },
          ...(isDownloaded && onExportOfflineTrack
            ? [
                {
                  label: 'Save audio file (.m4a)',
                  icon: <FileDown className="w-4 h-4 text-[var(--fm-accent)]" />,
                  action: onExportOfflineTrack,
                },
              ]
            : []),
        ]
      : []),
    {
      label: 'Add to playlist',
      icon: <Plus className="w-4 h-4 text-[var(--fm-text)]" />,
      action: onAddToPlaylist,
    },
    ...(onOpenArtist && track.artist
      ? [
          {
            label: `Go to Artist (${track.artist})`,
            icon: <User className="w-4 h-4 text-[var(--fm-accent)]" />,
            action: () => onOpenArtist(track.artist),
          },
        ]
      : []),
    ...(onOpenAlbum && track.album && track.album !== 'Single' && track.album !== 'FM Music'
      ? [
          {
            label: `View Album (${track.album})`,
            icon: <Disc3 className="w-4 h-4 text-[var(--fm-text)]" />,
            action: () => onOpenAlbum(track.album || '', track.artist),
          },
        ]
      : []),
    ...(onToggleFollowArtist && track.artist
      ? [
          {
            label: isArtistFollowed ? `Following ${track.artist}` : `Follow ${track.artist}`,
            icon: <User className={`w-4 h-4 ${isArtistFollowed ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'}`} />,
            action: () => onToggleFollowArtist(track.artist),
          },
        ]
      : []),
    ...(onNotInterestedTrack
      ? [
          {
            label: 'Not interested in this song',
            icon: <X className="w-4 h-4 text-[var(--fm-text-muted)]" />,
            action: onNotInterestedTrack,
          },
        ]
      : []),
    ...(onBlockArtist && track.artist
      ? [
          {
            label: `Don't recommend ${track.artist}`,
            icon: <X className="w-4 h-4 text-[var(--fm-text-muted)]" />,
            action: () => onBlockArtist(track.artist),
          },
        ]
      : []),
    {
      label: 'Share track',
      icon: <Share2 className="w-4 h-4 text-[var(--fm-text)]" />,
      action: onShare,
    },
  ];

  return (
    <ModalBackdrop title={track.title} subtitle={`${track.artist} · ${track.durationFormatted}`} onClose={onClose}>
      <div className="space-y-2">
        {items.map((item) => (
          <button
            key={item.label}
            type="button"
            onClick={() => {
              item.action();
              onClose();
            }}
            className="w-full flex items-center gap-3 px-4 py-3 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] text-sm font-medium text-[var(--fm-text)] text-left transition-colors cursor-pointer"
          >
            <span className="shrink-0">{item.icon}</span>
            <span className="truncate">{item.label}</span>
          </button>
        ))}
      </div>
    </ModalBackdrop>
  );
}

export function ThemeStudioModal({
  currentThemeId,
  accentConfig,
  dynamicColorEnabled,
  onToggleDynamicColor,
  onSelectTheme,
  onSelectAccent,
  onClose,
}: {
  currentThemeId: BaseThemeId;
  accentConfig: AccentConfig;
  dynamicColorEnabled: boolean;
  onToggleDynamicColor: (enabled: boolean) => void;
  onSelectTheme: (id: BaseThemeId) => void;
  onSelectAccent: (presetId: string, hex: string) => void;
  onClose: () => void;
}) {
  const softDarkThemes = THEMES.filter((t) => t.category === 'soft-dark');
  const softLightThemes = THEMES.filter((t) => t.category === 'soft-light');

  const renderThemeGroup = (label: string, list: typeof THEMES) => (
    <div className="space-y-2">
      <div className="text-[11px] font-semibold uppercase tracking-wide text-[var(--fm-text-muted)]">
        {label} ({list.length})
      </div>
      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
        {list.map((t) => {
          const selected = t.id === currentThemeId;
          return (
            <button
              key={t.id}
              type="button"
              onClick={() => onSelectTheme(t.id)}
              aria-pressed={selected}
              className={`w-full flex items-center justify-between gap-2 rounded-[14px] px-3 py-2.5 border text-left transition-colors cursor-pointer ${
                selected
                  ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)]'
                  : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
              }`}
            >
              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <span className="flex items-center -space-x-1 shrink-0">
                    {t.previewSwatches.map((hex, i) => (
                      <span
                        key={i}
                        className="w-3 h-3 rounded-full ring-1 ring-black/20 dark:ring-white/25"
                        style={{ backgroundColor: hex }}
                      />
                    ))}
                  </span>
                  <span className="text-sm font-semibold text-[var(--fm-text)] truncate">
                    {t.name}
                  </span>
                </div>
                <div className="text-[11px] text-[var(--fm-text-muted)] truncate mt-0.5">
                  {t.subtitle}
                </div>
              </div>
              {selected && <Check className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />}
            </button>
          );
        })}
      </div>
    </div>
  );

  return (
    <ModalBackdrop title="Theme & Color Engine" onClose={onClose}>
      <div className="space-y-4">
        <label className="flex items-center justify-between gap-3 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3.5 cursor-pointer">
          <div>
            <div className="text-sm font-semibold text-[var(--fm-text)]">Dynamic album color</div>
            <div className="text-xs text-[var(--fm-text-muted)]">
              Adapt accent color from active cover art
            </div>
          </div>
          <input
            type="checkbox"
            checked={dynamicColorEnabled}
            onChange={(e) => onToggleDynamicColor(e.target.checked)}
            className="w-5 h-5 accent-[var(--fm-accent)]"
          />
        </label>

        <div className="space-y-3 max-h-[300px] overflow-y-auto pr-1">
          {renderThemeGroup('Soft Dark', softDarkThemes)}
          {renderThemeGroup('Soft Light', softLightThemes)}
        </div>

        <div>
          <div className="text-xs font-semibold text-[var(--fm-text-muted)] mb-2">
            Soft accent tones
          </div>
          <div className="flex flex-wrap gap-2.5">
            {ACCENT_PRESETS.map((acc) => {
              const selected =
                !dynamicColorEnabled &&
                (accentConfig.presetId === acc.id ||
                  (accentConfig.customHex || '').toUpperCase() === acc.hex.toUpperCase());
              return (
                <button
                  key={acc.id}
                  type="button"
                  onClick={() => onSelectAccent(acc.id, acc.hex)}
                  title={acc.name}
                  aria-label={`Select ${acc.name} accent`}
                  aria-pressed={selected}
                  className={`w-9 h-9 rounded-full border-2 transition-[border-color,transform] cursor-pointer ${
                    selected
                      ? 'border-[var(--fm-text)] ring-2 ring-[var(--fm-accent)]'
                      : 'border-[var(--fm-glass-border)]'
                  }`}
                  style={{ backgroundColor: acc.hex }}
                />
              );
            })}
          </div>
        </div>
      </div>
    </ModalBackdrop>
  );
}

export function SleepTimerModal({
  remainingSec,
  onSetMinutes,
  onCancel,
  onClose,
}: {
  remainingSec: number | null;
  onSetMinutes: (mins: number) => void;
  onCancel: () => void;
  onClose: () => void;
}) {
  const options = [10, 20, 30, 45, 60];
  return (
    <ModalBackdrop title="Sleep Timer" onClose={onClose}>
      <div className="space-y-2">
        {remainingSec !== null && (
          <div className="text-xs font-semibold text-[var(--fm-accent)] tabular-nums mb-2">
            Active: {Math.ceil(remainingSec / 60)} min remaining
          </div>
        )}
        {options.map((m) => (
          <button
            key={m}
            type="button"
            onClick={() => {
              onSetMinutes(m);
              onClose();
            }}
            className="w-full px-4 py-2.5 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] text-sm text-[var(--fm-text)] text-left tabular-nums transition-colors cursor-pointer"
          >
            {m} minutes
          </button>
        ))}
        {remainingSec !== null && (
          <button
            type="button"
            onClick={() => {
              onCancel();
              onClose();
            }}
            className="w-full px-4 py-2.5 rounded-[14px] bg-rose-500/15 border border-rose-500/35 text-sm font-semibold text-rose-500 cursor-pointer"
          >
            Turn off timer
          </button>
        )}
      </div>
    </ModalBackdrop>
  );
}

export function CreatePlaylistModal({
  onCreate,
  onClose,
}: {
  onCreate: (name: string) => void;
  onClose: () => void;
}) {
  const [name, setName] = useState('');
  return (
    <ModalBackdrop title="New playlist" onClose={onClose}>
      <form
        onSubmit={(e) => {
          e.preventDefault();
          const trimmed = name.trim();
          if (trimmed) {
            onCreate(trimmed);
            onClose();
          }
        }}
        className="space-y-3"
      >
        <input
          autoFocus
          type="text"
          value={name}
          onChange={(e) => setName(e.target.value)}
          placeholder="Playlist name"
          maxLength={60}
          className="w-full rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
        />
        <div className="flex justify-end gap-2">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-full text-xs font-semibold text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={!name.trim()}
            className="px-5 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold disabled:opacity-40 cursor-pointer"
          >
            Create
          </button>
        </div>
      </form>
    </ModalBackdrop>
  );
}

export function ImportPlaylistModal({
  onImportComplete,
  onClose,
}: {
  onImportComplete: (playlistName: string, tracks: Track[], sourcePlatform: string) => void;
  onClose: () => void;
}) {
  const [urlInput, setUrlInput] = useState('');
  const [textInput, setTextInput] = useState('');
  const [customName, setCustomName] = useState('');
  const [isImporting, setIsImporting] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const content = await file.text();
      setTextInput(content);
      if (!customName.trim()) {
        setCustomName(file.name.replace(/\.(csv|m3u8?|txt|json)$/i, ''));
      }
      setErrorMsg(null);
    } catch {
      setErrorMsg('Unable to read selected file.');
    } finally {
      e.target.value = '';
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!urlInput.trim() && !textInput.trim()) {
      setErrorMsg('Paste a Spotify / YouTube / Apple Music playlist link or upload a CSV / M3U / song list.');
      return;
    }
    setIsImporting(true);
    setErrorMsg(null);
    try {
      const res = await fetch(apiUrl('/api/playlists/import'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          url: urlInput.trim(),
          rawText: textInput.trim(),
          name: customName.trim(),
        }),
      });
      const data = await res.json();
      if (!res.ok || !Array.isArray(data?.tracks) || data.tracks.length === 0) {
        throw new Error(data?.error || 'No playable tracks could be extracted.');
      }
      onImportComplete(
        String(data.playlistName || customName.trim() || 'Imported Playlist'),
        data.tracks as Track[],
        String(data.sourcePlatform || 'External App')
      );
      onClose();
    } catch (err: any) {
      setErrorMsg(err?.message || 'Playlist import failed.');
    } finally {
      setIsImporting(false);
    }
  };

  return (
    <ModalBackdrop
      title="Import Playlist"
      subtitle="Spotify, YouTube Music, Apple Music, Exportify CSV, M3U, or text list"
      onClose={onClose}
    >
      <form onSubmit={handleSubmit} className="space-y-3">
        <div>
          <label className="text-xs font-medium text-[var(--fm-text-muted)] block mb-1">
            Playlist link (Spotify, YouTube, Apple Music)
          </label>
          <input
            type="url"
            value={urlInput}
            onChange={(e) => setUrlInput(e.target.value)}
            placeholder="https://open.spotify.com/playlist/..."
            className="w-full rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-3.5 py-2.5 text-xs text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
          />
        </div>

        <div>
          <label className="text-xs font-medium text-[var(--fm-text-muted)] block mb-1">
            Or paste song list, CSV, or M3U
          </label>
          <textarea
            rows={4}
            value={textInput}
            onChange={(e) => setTextInput(e.target.value)}
            placeholder={'Kesariya - Arijit Singh\nSoftly - Karan Aujla'}
            className="w-full rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-3.5 py-2.5 text-xs text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
          />
          <label className="mt-1.5 inline-flex items-center gap-2 text-xs font-semibold text-[var(--fm-accent)] cursor-pointer hover:underline">
            <span>Upload .csv / .m3u / .txt / .json file</span>
            <input
              type="file"
              accept=".csv,.m3u,.m3u8,.txt,.json"
              onChange={handleFileUpload}
              className="hidden"
            />
          </label>
        </div>

        <div>
          <label className="text-xs font-medium text-[var(--fm-text-muted)] block mb-1">
            Playlist name (optional)
          </label>
          <input
            type="text"
            value={customName}
            onChange={(e) => setCustomName(e.target.value)}
            placeholder="Auto-detected from link"
            className="w-full rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-3.5 py-2 text-xs text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
          />
        </div>

        {errorMsg && (
          <div className="rounded-[12px] bg-red-500/15 border border-red-500/35 px-3 py-2 text-xs text-[var(--fm-text)]">
            {errorMsg}
          </div>
        )}

        <div className="flex justify-end gap-2 pt-1">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-full text-xs font-semibold text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isImporting}
            className="px-5 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold disabled:opacity-60 cursor-pointer"
          >
            {isImporting ? 'Importing...' : 'Import Playlist'}
          </button>
        </div>
      </form>
    </ModalBackdrop>
  );
}

export function ArtistAlbumModal({
  target,
  activeTrackId,
  onPlayTrack,
  onOpenTrackOptions,
  onClose,
}: {
  target:
    | { type: 'artist'; name: string; browseId?: string }
    | { type: 'album'; title: string; artist: string; browseId?: string };
  activeTrackId?: string;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onOpenTrackOptions: (track: Track) => void;
  onClose: () => void;
}) {
  const [viewTarget, setViewTarget] = useState(target);
  const [loading, setLoading] = useState(true);
  const [artistData, setArtistData] = useState<ArtistDetailResult | null>(null);
  const [albumData, setAlbumData] = useState<AlbumDetailResult | null>(null);

  useEffect(() => {
    setViewTarget(target);
  }, [target]);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    if (viewTarget.type === 'artist') {
      setAlbumData(null);
      musicNetworkClient
        .browseArtist(viewTarget.name, viewTarget.browseId)
        .then((res) => {
          if (!cancelled) setArtistData(res);
        })
        .finally(() => {
          if (!cancelled) setLoading(false);
        });
    } else {
      setArtistData(null);
      musicNetworkClient
        .browseAlbum(viewTarget.title, viewTarget.artist, viewTarget.browseId)
        .then((res) => {
          if (!cancelled) setAlbumData(res);
        })
        .finally(() => {
          if (!cancelled) setLoading(false);
        });
    }
    return () => {
      cancelled = true;
    };
  }, [viewTarget]);

  const toTrack = (item: ArtistDetailResult['topSongs'][number]): Track => ({
    id: item.id,
    title: item.title,
    artist: item.artist,
    album: item.album || 'Single',
    vibe: 'Top hits',
    duration: item.durationSeconds,
    durationFormatted:
      item.duration ||
      (item.durationSeconds > 0
        ? `${Math.floor(item.durationSeconds / 60)}:${String(Math.floor(item.durationSeconds % 60)).padStart(2, '0')}`
        : '0:00'),
    youtubeId: item.youtubeId,
    lyrics: [],
    thumbnail: item.thumbnailUrl,
  });

  const tracks = useMemo(() => {
    const raw = viewTarget.type === 'artist' ? artistData?.topSongs || [] : albumData?.tracks || [];
    return raw.map(toTrack);
  }, [albumData, artistData, viewTarget.type]);

  const headerTitle =
    viewTarget.type === 'artist'
      ? artistData?.name || viewTarget.name
      : albumData?.title || viewTarget.title;
  const headerSub =
    viewTarget.type === 'artist'
      ? artistData?.description || 'Artist'
      : albumData?.subtitle || viewTarget.artist;
  const heroThumb =
    viewTarget.type === 'artist' ? artistData?.thumbnailUrl : albumData?.thumbnailUrl;

  return (
    <ModalBackdrop title={headerTitle} subtitle={headerSub} onClose={onClose}>
      {loading ? (
        <div className="py-12 flex flex-col items-center gap-3 text-xs text-[var(--fm-text-muted)]">
          <Loader2 className="w-6 h-6 animate-spin text-[var(--fm-accent)]" />
          <span>Loading {viewTarget.type === 'artist' ? 'artist catalog' : 'album tracks'}...</span>
        </div>
      ) : (
        <div className="space-y-5">
          <div className="flex items-center gap-4">
            <TrackArtwork
              src={heroThumb || tracks[0]?.thumbnail || ''}
              alt={headerTitle}
              className={`w-20 h-20 shrink-0 ${
                viewTarget.type === 'artist' ? 'rounded-full' : 'rounded-[16px]'
              }`}
            />
            <div className="min-w-0 flex-1 space-y-2.5">
              <div className="text-xs text-[var(--fm-text-muted)] tabular-nums">
                {tracks.length} {tracks.length === 1 ? 'track' : 'tracks'}
                {viewTarget.type === 'artist' && artistData?.albums?.length
                  ? ` · ${artistData.albums.length} ${artistData.albums.length === 1 ? 'release' : 'releases'}`
                  : ''}
              </div>
              {tracks.length > 0 && (
                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    onClick={() => onPlayTrack(tracks[0], tracks)}
                    className="px-4 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold inline-flex items-center gap-1.5 cursor-pointer"
                  >
                    <Play className="w-3.5 h-3.5 fill-current" />
                    Play All
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      const mixed = [...tracks];
                      for (let i = mixed.length - 1; i > 0; i--) {
                        const j = Math.floor(Math.random() * (i + 1));
                        [mixed[i], mixed[j]] = [mixed[j], mixed[i]];
                      }
                      if (mixed[0]) onPlayTrack(mixed[0], mixed);
                    }}
                    className="px-3.5 py-1.5 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-xs font-semibold text-[var(--fm-text)] inline-flex items-center gap-1.5 cursor-pointer"
                  >
                    <Shuffle className="w-3.5 h-3.5" />
                    Shuffle
                  </button>
                </div>
              )}
            </div>
          </div>

          {viewTarget.type === 'artist' && artistData && artistData.albums.length > 0 && (
            <div className="space-y-2">
              <h4 className="text-xs font-semibold text-[var(--fm-text-muted)]">
                Albums &amp; singles
              </h4>
              <div className="flex gap-3 overflow-x-auto pb-1 no-scrollbar">
                {artistData.albums.map((alb) => (
                  <button
                    key={alb.browseId}
                    type="button"
                    onClick={() =>
                      setViewTarget({
                        type: 'album',
                        title: alb.title,
                        artist: artistData.name,
                        browseId: alb.browseId,
                      })
                    }
                    className="w-28 shrink-0 text-left group cursor-pointer"
                  >
                    <TrackArtwork
                      src={alb.thumbnailUrl}
                      alt={alb.title}
                      className="w-28 h-28 rounded-[12px] mb-1.5 group-hover:brightness-110 transition-[filter]"
                    />
                    <div className="text-xs font-semibold text-[var(--fm-text)] truncate">
                      {alb.title}
                    </div>
                    <div className="text-[11px] text-[var(--fm-text-muted)] truncate">
                      {alb.subtitle}
                    </div>
                  </button>
                ))}
              </div>
            </div>
          )}

          {tracks.length > 0 && (
            <div className="space-y-1.5">
              <h4 className="text-xs font-semibold text-[var(--fm-text-muted)]">
                {viewTarget.type === 'artist' ? 'Top songs' : 'Tracks'}
              </h4>
              {tracks.map((t, i) => {
                const isActive = t.id === activeTrackId;
                return (
                  <div
                    key={`${t.id}_${i}`}
                    onClick={() => onPlayTrack(t, tracks)}
                    className="flex items-center gap-3 p-2 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer transition-colors"
                  >
                    <TrackArtwork
                      src={t.thumbnail}
                      alt={t.title}
                      className="w-11 h-11 rounded-[10px] shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div
                        className={`text-sm font-semibold truncate ${
                          isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                        }`}
                      >
                        {t.title}
                      </div>
                      <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums">
                        {t.artist} · {t.durationFormatted}
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(t);
                      }}
                      aria-label={`Options for ${t.title}`}
                      className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
                    >
                      <MoreVertical className="w-4 h-4" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </ModalBackdrop>
  );
}

export function SoundCapsuleModal({
  capsule,
  onPlayTrack,
  onOpenArtist,
  onClose,
}: {
  capsule: SoundCapsuleSummary;
  onPlayTrack: (track: Track, queue?: Track[]) => void;
  onOpenArtist: (artistName: string) => void;
  onClose: () => void;
}) {
  const totalMins = Math.max(0, Math.round(capsule.totalListeningSeconds / 60));
  const hrs = Math.floor(totalMins / 60);
  const mins = totalMins % 60;
  const formattedTime = hrs > 0 ? `${hrs}h ${mins}m` : `${mins}m`;

  return (
    <ModalBackdrop
      title="Sound Capsule"
      subtitle="Local listening summary"
      onClose={onClose}
    >
      <div className="space-y-5">
        <div className="grid grid-cols-3 gap-2.5">
          <div className="rounded-[18px] bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)] p-3 text-center">
            <div className="text-xl font-semibold tabular-nums text-[var(--fm-accent)]">{formattedTime}</div>
            <div className="text-[11px] text-[var(--fm-text-muted)]">Listening time</div>
          </div>
          <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3 text-center">
            <div className="text-xl font-semibold tabular-nums text-[var(--fm-text)]">{capsule.totalPlays}</div>
            <div className="text-[11px] text-[var(--fm-text-muted)]">Total plays</div>
          </div>
          <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3 text-center">
            <div className="text-xl font-semibold tabular-nums text-[var(--fm-text)]">{capsule.uniqueTracks}</div>
            <div className="text-[11px] text-[var(--fm-text-muted)]">Tracks played</div>
          </div>
        </div>

        {capsule.topVibes.length > 0 && (
          <div className="flex flex-wrap gap-2">
            {capsule.topVibes.map((v) => (
              <span
                key={v.vibe}
                className="px-3 py-1 rounded-full text-xs font-medium tabular-nums bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)]"
              >
                {v.vibe} · {v.plays} {v.plays === 1 ? 'play' : 'plays'}
              </span>
            ))}
          </div>
        )}

        {capsule.topArtists.length > 0 && (
          <div className="space-y-2">
            <h4 className="text-xs font-semibold text-[var(--fm-text-muted)]">
              Top artists
            </h4>
            <div className="space-y-1.5">
              {capsule.topArtists.map((a, idx) => (
                <button
                  key={a.artist}
                  type="button"
                  onClick={() => {
                    onClose();
                    onOpenArtist(a.artist);
                  }}
                  className="w-full flex items-center gap-3 p-2.5 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] text-left transition-colors cursor-pointer"
                >
                  <span className="w-5 text-xs font-semibold tabular-nums text-[var(--fm-accent)] text-center">
                    #{idx + 1}
                  </span>
                  <TrackArtwork src={a.thumbnail} alt={a.artist} className="w-10 h-10 rounded-full shrink-0" />
                  <div className="flex-1 min-w-0">
                    <div className="text-sm font-semibold text-[var(--fm-text)] truncate">{a.artist}</div>
                    <div className="text-xs text-[var(--fm-text-muted)] tabular-nums">{a.plays} {a.plays === 1 ? 'play' : 'plays'}</div>
                  </div>
                  <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
                </button>
              ))}
            </div>
          </div>
        )}

        {capsule.topSongs.length > 0 && (
          <div className="space-y-2">
            <h4 className="text-xs font-semibold text-[var(--fm-text-muted)]">
              Top songs
            </h4>
            <div className="space-y-1.5">
              {capsule.topSongs.map(({ track, plays }, idx) => (
                <div
                  key={track.id}
                  onClick={() => {
                    onPlayTrack(track, capsule.topSongs.map((s) => s.track));
                    onClose();
                  }}
                  className="flex items-center gap-3 p-2.5 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
                >
                  <span className="w-5 text-xs font-semibold tabular-nums text-[var(--fm-accent)] text-center">
                    #{idx + 1}
                  </span>
                  <TrackArtwork src={track.thumbnail} alt={track.title} className="w-10 h-10 rounded-[10px] shrink-0" />
                  <div className="flex-1 min-w-0">
                    <div className="text-sm font-semibold text-[var(--fm-text)] truncate">{track.title}</div>
                    <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums">
                      {track.artist} · {plays} {plays === 1 ? 'play' : 'plays'}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}

        {capsule.topSongs.length === 0 && (
          <div className="rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-5 text-sm text-[var(--fm-text-muted)] text-center">
            Play songs in FM Music to build your local Sound Capsule.
          </div>
        )}
      </div>
    </ModalBackdrop>
  );
}

export function WifiHandoffModal({
  currentTrack,
  queue,
  playlists,
  onPullPlay,
  onMergePlaylists,
  onNotify,
  onClose,
}: {
  currentTrack: Track | null;
  queue: Track[];
  playlists: any[];
  onPullPlay: (track: Track, queue: Track[], positionSec: number) => void;
  onMergePlaylists: (incoming: any[]) => void;
  onNotify: (msg: string) => void;
  onClose: () => void;
}) {
  const [info, setInfo] = useState<{
    enabled: boolean;
    port: number;
    lanUrls: string[];
    primaryUrl: string;
    deviceName: string;
  } | null>(null);
  const [copiedUrl, setCopiedUrl] = useState(false);
  const copiedTimerRef = useRef<number | null>(null);
  const [peerUrl, setPeerUrl] = useState(() => {
    try {
      return localStorage.getItem('fm_handoff_peer_url_v1') || '';
    } catch {
      return '';
    }
  });
  const [busy, setBusy] = useState(false);

  const loadInfo = () => {
    fetchWithTimeout('/api/handoff/info', { timeoutMs: 4000 })
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => {
        if (data) setInfo(data);
      })
      .catch(() => {});
  };

  useEffect(() => {
    loadInfo();
    return () => {
      if (copiedTimerRef.current !== null) {
        window.clearTimeout(copiedTimerRef.current);
      }
    };
  }, []);

  const normalizedPeer = useMemo(() => {
    const raw = peerUrl.trim().replace(/\/+$/, '');
    if (!raw) return '';
    if (raw.startsWith('http://') || raw.startsWith('https://')) return raw;
    return raw.includes(':') ? `http://${raw}` : `http://${raw}:41337`;
  }, [peerUrl]);

  const toggleReceiver = async () => {
    const next = !(info?.enabled ?? true);
    try {
      const res = await fetchWithTimeout('/api/handoff/toggle', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ enabled: next }),
        timeoutMs: 4000,
      });
      if (res.ok) {
        loadInfo();
        onNotify(next ? 'Wi-Fi Handoff receiver enabled' : 'Wi-Fi Handoff receiver paused');
      } else {
        onNotify('Could not update Wi-Fi receiver');
      }
    } catch {
      onNotify('Could not update Wi-Fi receiver');
    }
  };

  const sendToPeer = async (kind: 'play' | 'playlists') => {
    if (!normalizedPeer) {
      onNotify('Enter the target FM Music LAN URL first');
      return;
    }
    try {
      localStorage.setItem('fm_handoff_peer_url_v1', normalizedPeer);
    } catch {}
    setBusy(true);
    try {
      const endpoint = kind === 'play' ? `${normalizedPeer}/api/handoff/play` : `${normalizedPeer}/api/handoff/playlists`;
      const body =
        kind === 'play'
          ? { track: currentTrack, queue, positionSec: 0, sourceDevice: info?.deviceName || 'FM Music Desktop' }
          : { playlists, sourceDevice: info?.deviceName || 'FM Music Desktop' };
      const res = await fetchWithTimeout(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
        timeoutMs: 6000,
      });
      if (res.ok) {
        onNotify(kind === 'play' ? 'Sent playback to device' : 'Sent playlists over Wi-Fi');
      } else {
        onNotify('Target device rejected handoff');
      }
    } catch {
      onNotify('Could not reach device on local Wi-Fi');
    } finally {
      setBusy(false);
    }
  };

  const pullFromPeer = async () => {
    if (!normalizedPeer) {
      onNotify('Enter the target FM Music LAN URL first');
      return;
    }
    try {
      localStorage.setItem('fm_handoff_peer_url_v1', normalizedPeer);
    } catch {}
    setBusy(true);
    try {
      const res = await fetchWithTimeout(`${normalizedPeer}/api/handoff/state`, { timeoutMs: 6000 });
      if (!res.ok) {
        onNotify('Peer device returned an error');
        return;
      }
      const data = await res.json();
      if (data?.track) {
        onPullPlay(data.track, Array.isArray(data.queue) && data.queue.length > 0 ? data.queue : [data.track], Number(data.positionSec) || 0);
        onNotify(`Pulled playback from ${data.deviceName || 'peer'}`);
      } else if (!Array.isArray(data?.playlists) || data.playlists.length === 0) {
        onNotify('Nothing playing on peer device');
      }
      if (Array.isArray(data?.playlists) && data.playlists.length > 0) {
        onMergePlaylists(data.playlists);
      }
    } catch {
      onNotify('Could not reach peer device');
    } finally {
      setBusy(false);
    }
  };

  const copyLocalUrl = async (url: string) => {
    try {
      if (navigator.clipboard?.writeText && window.isSecureContext) {
        await navigator.clipboard.writeText(url);
      } else {
        const el = document.createElement('textarea');
        el.value = url;
        el.setAttribute('readonly', '');
        el.style.position = 'fixed';
        el.style.opacity = '0';
        document.body.appendChild(el);
        el.select();
        const copied = document.execCommand('copy');
        el.remove();
        if (!copied) throw new Error('copy_failed');
      }
      setCopiedUrl(true);
      if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
      copiedTimerRef.current = window.setTimeout(() => setCopiedUrl(false), 1800);
    } catch {
      onNotify('Copy unavailable on this browser');
    }
  };

  return (
    <ModalBackdrop
      title="Wi-Fi Handoff (LAN)"
      subtitle="Share live playback and playlists on local Wi-Fi"
      onClose={onClose}
    >
      <div className="space-y-4">
        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-3">
          <div className="flex items-center justify-between gap-2">
            <div>
              <div className="text-sm font-semibold text-[var(--fm-text)]">
                This device ({info?.deviceName || 'Desktop'})
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                {info?.enabled ? 'Listening on local Wi-Fi' : 'Receiver paused'}
              </div>
            </div>
            <button
              type="button"
              onClick={toggleReceiver}
              className={`px-3.5 py-1.5 rounded-full text-xs font-semibold cursor-pointer ${
                info?.enabled
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                  : 'bg-[var(--fm-bg-elevated)] text-[var(--fm-text-muted)]'
              }`}
            >
              {info?.enabled ? 'Active' : 'Off'}
            </button>
          </div>

          {info?.enabled && info.primaryUrl && (
            <div className="flex items-center gap-2 rounded-[14px] bg-[var(--fm-bg-elevated)] px-3 py-2.5">
              <span className="flex-1 text-xs font-mono text-[var(--fm-accent)] select-all truncate">
                {info.primaryUrl}
              </span>
              <button
                type="button"
                onClick={() => copyLocalUrl(info.primaryUrl)}
                className="px-2.5 py-1 rounded-full liquid-glass-button text-xs font-semibold text-[var(--fm-text)] flex items-center gap-1 cursor-pointer shrink-0"
              >
                {copiedUrl ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
                <span>{copiedUrl ? 'Copied' : 'Copy'}</span>
              </button>
            </div>
          )}
        </div>

        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-3">
          <div className="text-sm font-semibold text-[var(--fm-text)]">Connect to peer device</div>
          <input
            type="text"
            value={peerUrl}
            onChange={(e) => setPeerUrl(e.target.value)}
            placeholder="http://192.168.1.42:41337"
            className="w-full h-10 px-3 rounded-xl liquid-glass-input text-xs font-mono text-[var(--fm-text)]"
          />
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              disabled={busy || !currentTrack}
              onClick={() => sendToPeer('play')}
              className="px-3.5 py-2 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold disabled:opacity-40 cursor-pointer"
            >
              Beam track &amp; queue
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={pullFromPeer}
              className="px-3.5 py-2 rounded-xl liquid-glass-button text-xs font-semibold text-[var(--fm-text)] disabled:opacity-40 cursor-pointer"
            >
              Pull from device
            </button>
            <button
              type="button"
              disabled={busy || playlists.length === 0}
              onClick={() => sendToPeer('playlists')}
              className="px-3.5 py-2 rounded-xl liquid-glass-button text-xs font-semibold text-[var(--fm-text)] disabled:opacity-40 cursor-pointer"
            >
              Send playlists ({playlists.length})
            </button>
          </div>
        </div>
      </div>
    </ModalBackdrop>
  );
}
