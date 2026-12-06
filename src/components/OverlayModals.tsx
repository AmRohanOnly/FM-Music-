import { useEffect, useMemo, useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  Check,
  ChevronRight,
  Clock,
  CornerDownRight,
  Disc3,
  Download,
  FolderOpen,
  GripVertical,
  HardDrive,
  Heart,
  ListMusic,
  Loader2,
  MoreVertical,
  Play,
  Plus,
  Radio,
  Share2,
  Shuffle,
  User,
  X,
} from 'lucide-react';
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
  CURATED_ACCENTS,
  THEMES,
} from '../services/libraryStore';
import { BUILTIN_EQ_PROFILES, EqualizerConfig } from '../services/webAudioEqualizer';
import { AppUpdateCheckResult, canUseNativeWindowsUpdater, formatApkSize, WindowsUpdateInstallProgress } from '../services/appUpdateService';
import { TrackArtwork } from './TrackArtwork';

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
  return (
    <div
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-end sm:items-center justify-center p-0 sm:p-4"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full sm:max-w-lg max-h-[84vh] flex flex-col rounded-t-[24px] sm:rounded-[24px] fm-liquid-glass bg-[#0A0A0D]/85 shadow-2xl overflow-hidden"
      >
        <div className="px-5 py-4 border-b border-[var(--fm-glass-border)] flex items-center justify-between gap-3">
          <div className="min-w-0">
            <h3 className="text-lg font-bold text-[var(--fm-text)] truncate">{title}</h3>
            {subtitle && (
              <p className="text-xs text-[var(--fm-text-muted)] truncate">{subtitle}</p>
            )}
          </div>
          <div className="flex items-center gap-2">
            {rightSlot}
            <button
              onClick={onClose}
              className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-white"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>
        <div className="flex-1 overflow-y-auto p-5">{children}</div>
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
  onClearUpcoming,
  onPlaySuggestion,
  onEnqueueSuggestion,
  onToggleAutoplay,
  onClose,
}: {
  state: InAppPlayerState;
  onPlayQueueIndex: (index: number) => void;
  onRemoveQueueIndex: (index: number) => void;
  onMoveQueueItem?: (fromIndex: number, toIndex: number) => void;
  onClearUpcoming: () => void;
  onPlaySuggestion: (track: Track) => void;
  onEnqueueSuggestion: (track: Track) => void;
  onToggleAutoplay: () => void;
  onClose: () => void;
}) {
  const [dragFromIdx, setDragFromIdx] = useState<number | null>(null);
  const queueIds = useMemo(() => new Set(state.queue.map((t) => t.id)), [state.queue]);
  const queuedSuggested = useMemo(
    () => state.suggestedTracks.filter((t) => !queueIds.has(t.id)),
    [queueIds, state.suggestedTracks]
  );
  const hasUpcoming = state.queue.length - 1 > state.queueIndex;

  return (
    <ModalBackdrop
      title="Queue"
      onClose={onClose}
      rightSlot={
        <div className="flex items-center gap-1.5">
          {hasUpcoming && (
            <button
              onClick={onClearUpcoming}
              className="px-2.5 py-1 rounded-full text-xs font-semibold bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-white transition"
            >
              Clear
            </button>
          )}
          <button
            onClick={onToggleAutoplay}
            className={`px-3 py-1 rounded-full text-xs font-semibold border transition ${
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
      <div className="space-y-2">
        {state.queue.map((track, idx) => {
          const isCurrent = idx === state.queueIndex;
          const canMoveUp = !isCurrent && idx > 0 && idx - 1 !== state.queueIndex;
          const canMoveDown = !isCurrent && idx < state.queue.length - 1 && idx + 1 !== state.queueIndex;
          return (
            <div
              key={`q_${track.id}_${idx}`}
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
              className={`flex items-center gap-2.5 p-2.5 rounded-[14px] border cursor-pointer transition ${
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
                <div className="text-xs text-[var(--fm-text-muted)] truncate">
                  {track.artist} • {track.durationFormatted}
                </div>
              </div>
              {!isCurrent && (
                <div className="flex items-center gap-0.5 shrink-0">
                  {onMoveQueueItem && (
                    <>
                      <button
                        disabled={!canMoveUp}
                        onClick={(e) => {
                          e.stopPropagation();
                          if (canMoveUp) onMoveQueueItem(idx, idx - 1);
                        }}
                        title="Move up"
                        className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-white hover:bg-white/10 disabled:opacity-25 transition"
                      >
                        <ArrowUp className="w-3.5 h-3.5" />
                      </button>
                      <button
                        disabled={!canMoveDown}
                        onClick={(e) => {
                          e.stopPropagation();
                          if (canMoveDown) onMoveQueueItem(idx, idx + 1);
                        }}
                        title="Move down"
                        className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-white hover:bg-white/10 disabled:opacity-25 transition"
                      >
                        <ArrowDown className="w-3.5 h-3.5" />
                      </button>
                    </>
                  )}
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      onRemoveQueueIndex(idx);
                    }}
                    title="Remove from queue"
                    className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-white hover:bg-white/10 shrink-0 transition"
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
            onClick={() => onPlaySuggestion(sug)}
            className="flex items-center gap-3 p-2.5 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition"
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
              <div className="text-xs text-[var(--fm-text-muted)] truncate">
                {sug.artist} • {sug.durationFormatted}
              </div>
            </div>
            <button
              onClick={(e) => {
                e.stopPropagation();
                onEnqueueSuggestion(sug);
              }}
              className="shrink-0 px-2.5 py-1 rounded-full text-[11px] font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]"
            >
              + Queue
            </button>
          </div>
        ))}
      </div>
    </ModalBackdrop>
  );
}

export function ListeningHistoryModal({
  historyTracks,
  playCounts,
  onPlayTrack,
  onOpenTrackOptions,
  onClose,
}: {
  historyTracks: Track[];
  playCounts: Record<string, number>;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onOpenTrackOptions: (track: Track) => void;
  onClose: () => void;
}) {
  return (
    <ModalBackdrop
      title="Listening History"
      subtitle="Recently played sessions in chronological order"
      onClose={onClose}
    >
      {historyTracks.length === 0 ? (
        <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-5 text-sm text-[var(--fm-text-muted)]">
          Your listening history is empty. Play any song on Home or Search to populate it.
        </div>
      ) : (
        <div className="space-y-2">
          {historyTracks.map((track) => {
            const plays = playCounts[track.id] || 1;
            return (
              <div
                key={`hist_${track.id}`}
                onClick={() => {
                  onPlayTrack(track, [track]);
                  onClose();
                }}
                className="flex items-center gap-3 p-2.5 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition"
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
                    {track.artist} • {plays} plays
                  </div>
                </div>
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    onOpenTrackOptions(track);
                  }}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)]"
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
            ? 'Connected to Public Feed'
            : 'InnerTube Guest Radio'}
        </div>
        <div className="text-xs text-[var(--fm-text-muted)] mt-0.5">
          Client {sessionState.clientName} • {sessionState.statusMessage}
        </div>
        {currentTrack && (
          <button
            onClick={() => onShareTrack(currentTrack)}
            className="mt-3 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]"
          >
            Share Now Playing: {currentTrack.title}
          </button>
        )}
      </div>

      <h4 className="text-sm font-bold text-[var(--fm-text)] mb-2.5">
        Community Featured Rotation
      </h4>
      <div className="space-y-2">
        {tracks.slice(0, 8).map((track) => (
          <div
            key={`comm_${track.id}`}
            onClick={() => {
              onPlayTrack(track, [track]);
              onClose();
            }}
            className="flex items-center gap-3 p-2.5 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer"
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
                {track.artist} • {track.vibe}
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
  localTrackCount,
  localFolderCount,
  dynamicColorEnabled,
  themeName,
  eqProfileName,
  appVersion,
  updateResult,
  updateInstallProgress,
  isCheckingUpdate,
  onCheckUpdates,
  onInstallWindowsUpdate,
  onOpenReleaseDownload,
  onOpenLocalSongs,
  onToggleDynamicColor,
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
  localTrackCount?: number;
  localFolderCount?: number;
  dynamicColorEnabled: boolean;
  themeName: string;
  eqProfileName: string;
  appVersion: string;
  updateResult: AppUpdateCheckResult | null;
  updateInstallProgress?: WindowsUpdateInstallProgress | null;
  isCheckingUpdate: boolean;
  onCheckUpdates: () => void;
  onInstallWindowsUpdate?: (url: string, version: string) => void;
  onOpenReleaseDownload: (url: string) => void;
  onRefreshVisitorSession?: () => void;
  onOpenLocalSongs?: () => void;
  onToggleDynamicColor: (enabled: boolean) => void;
  onOpenThemeStudio: () => void;
  onOpenEqualizer: () => void;
  onOpenFullBackupSettings: () => void;
  onClose: () => void;
}) {
  return (
    <ModalBackdrop title="Settings" onClose={onClose}>
      <div className="space-y-3">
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
                Saved outside cache in: <span className="text-[var(--fm-text)] font-mono">{downloadsDirectory || 'Music\\FM Music'}</span>
              </div>
            </div>
          </div>
          {onOpenLocalSongs && (
            <button
              onClick={() => {
                onClose();
                onOpenLocalSongs();
              }}
              className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:brightness-110 transition"
            >
              <div className="flex items-center gap-2.5 min-w-0">
                <FolderOpen className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
                <div className="min-w-0">
                  <div className="text-sm font-medium text-[var(--fm-text)]">Local Songs & Folders</div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate">
                    {localTrackCount || 0} songs • {localFolderCount ? `${localFolderCount} selected folders` : 'Auto-scan Music & Downloads'}
                  </div>
                </div>
              </div>
              <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
            </button>
          )}
        </div>

        {/* 2. Statistics */}
        <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4">
          <div className="text-[15px] font-semibold text-[var(--fm-text)] mb-3">Statistics</div>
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
                <div className="text-base font-bold text-[var(--fm-accent)]">{val}</div>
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

          <button
            onClick={() => {
              onClose();
              onOpenThemeStudio();
            }}
            className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:brightness-110 transition"
          >
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">
                Themes & Fallback Accent
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                {themeName} • Palette Studio
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)]" />
          </button>

          <button
            onClick={() => {
              onClose();
              onOpenEqualizer();
            }}
            className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:brightness-110 transition"
          >
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">Audio Equalizer</div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Active profile: {eqProfileName}
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)]" />
          </button>

          <button
            onClick={() => {
              onClose();
              onOpenFullBackupSettings();
            }}
            className="w-full flex items-center justify-between rounded-[14px] bg-[var(--fm-bg-elevated)] px-3.5 py-2.5 text-left hover:brightness-110 transition"
          >
            <div>
              <div className="text-sm font-medium text-[var(--fm-text)]">
                Backup & Advanced Preferences
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Export playlists, crossfade & playback rate
              </div>
            </div>
            <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)]" />
          </button>
        </div>

        {/* 4. App Updates */}
        <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <div>
              <div className="text-[15px] font-semibold text-[var(--fm-text)]">
                App Updates (v{appVersion})
              </div>
              <div className="text-xs text-[var(--fm-text-muted)]">
                Automatically checks &amp; installs the newest release
              </div>
            </div>
            <button
              onClick={onCheckUpdates}
              disabled={isCheckingUpdate}
              className="px-4 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold disabled:opacity-60 shrink-0 cursor-pointer"
            >
              {isCheckingUpdate ? 'Checking...' : 'Check Latest'}
            </button>
          </div>
          {updateResult?.error && (
            <div className="text-xs text-rose-400">{updateResult.error}</div>
          )}
          {updateResult && !updateResult.error && (
            <div className="rounded-[14px] bg-[var(--fm-bg-elevated)] p-3 text-xs space-y-2">
              {updateResult.updateAvailable ? (
                <>
                  <div className="font-bold text-[var(--fm-accent)]">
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
                              : 'Installing silently & restarting...'}
                          </span>
                          <span>{updateInstallProgress.percent}%</span>
                        </div>
                        <div className="h-1.5 w-full rounded-full bg-white/10 overflow-hidden">
                          <div
                            className="h-full bg-[var(--fm-accent)] transition-all"
                            style={{ width: `${updateInstallProgress.percent}%` }}
                          />
                        </div>
                      </div>
                    )}
                  {updateInstallProgress?.phase === 'error' && updateInstallProgress.error && (
                    <div className="text-[11px] text-rose-400">{updateInstallProgress.error}</div>
                  )}
                  <div className="flex flex-wrap gap-2 pt-1">
                    {updateResult.apkDownloadUrl && (
                      <button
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
                        className="px-3.5 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-bold disabled:opacity-60 cursor-pointer"
                      >
                        {canUseNativeWindowsUpdater()
                          ? 'Update & Restart Now'
                          : 'Download Latest Installer'}
                      </button>
                    )}
                  </div>
                </>
              ) : (
                <div className="text-[var(--fm-text-muted)]">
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
      <div className="flex flex-wrap gap-2 mb-4">
        {BUILTIN_EQ_PROFILES.map((profile) => {
          const selected = config.activeProfileId === profile.id;
          return (
            <button
              key={profile.id}
              onClick={() =>
                onChangeConfig({
                  ...config,
                  enabled: true,
                  activeProfileId: profile.id,
                  bands: { ...profile.bands },
                })
              }
              className={`px-3.5 py-1.5 rounded-full text-xs font-semibold border transition ${
                selected
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                  : 'bg-[var(--fm-surface-card)] text-[var(--fm-text)] border-[var(--fm-glass-border)]'
              }`}
            >
              {profile.name}
            </button>
          );
        })}
      </div>

      <div className="rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 space-y-4">
        {(
          [
            ['bass', 'Bass (120Hz)'],
            ['mids', 'Mids (1kHz)'],
            ['treble', 'Treble (6kHz)'],
          ] as const
        ).map(([bandKey, label]) => {
          const val = config.bands[bandKey];
          return (
            <div key={bandKey} className="space-y-1">
              <div className="flex items-center justify-between text-xs">
                <span className="text-[var(--fm-text-muted)]">{label}</span>
                <span className="font-bold text-[var(--fm-accent)]">
                  {val >= 0 ? `+${val}` : val} dB
                </span>
              </div>
              <input
                type="range"
                min={-12}
                max={12}
                step={0.5}
                value={val}
                onChange={(e) =>
                  onChangeConfig({
                    ...config,
                    enabled: true,
                    activeProfileId: 'custom',
                    bands: {
                      ...config.bands,
                      [bandKey]: Number(e.target.value),
                    },
                  })
                }
                className="w-full accent-[var(--fm-accent)]"
              />
            </div>
          );
        })}
      </div>
    </ModalBackdrop>
  );
}

export function TrackOptionsModal({
  track,
  isFavorite,
  isDownloaded,
  sleepTimerRemainingSec,
  onPlayNow,
  onPlayNext,
  onAddToQueue,
  onStartRadio,
  onOpenQueue,
  onOpenSleepTimer,
  onToggleFavorite,
  onToggleDownload,
  onAddToPlaylist,
  onOpenArtist,
  onOpenAlbum,
  onShare,
  onClose,
}: {
  track: Track;
  isFavorite: boolean;
  isDownloaded: boolean;
  sleepTimerRemainingSec?: number | null;
  onPlayNow: () => void;
  onPlayNext: () => void;
  onAddToQueue: () => void;
  onStartRadio: () => void;
  onOpenQueue: () => void;
  onOpenSleepTimer: () => void;
  onToggleFavorite: () => void;
  onToggleDownload: () => void;
  onAddToPlaylist: () => void;
  onOpenArtist?: (artistName: string) => void;
  onOpenAlbum?: (albumTitle: string, artistName: string) => void;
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
            label: isDownloaded ? 'Remove from Downloads' : 'Download to Music\\FM Music',
            icon: <Download className="w-4 h-4 text-[var(--fm-text)]" />,
            action: onToggleDownload,
          },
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
    {
      label: 'Share track',
      icon: <Share2 className="w-4 h-4 text-[var(--fm-text)]" />,
      action: onShare,
    },
  ];

  return (
    <ModalBackdrop title={track.title} subtitle={`${track.artist} • ${track.durationFormatted}`} onClose={onClose}>
      <div className="space-y-2">
        {items.map((item) => (
          <button
            key={item.label}
            onClick={() => {
              item.action();
              onClose();
            }}
            className="w-full flex items-center gap-3 px-4 py-3 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] text-sm font-medium text-[var(--fm-text)] text-left transition"
          >
            {item.icon}
            <span>{item.label}</span>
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
  return (
    <ModalBackdrop title="Theme & Color Engine" onClose={onClose}>
      <div className="space-y-4">
        <label className="flex items-center justify-between rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3.5 cursor-pointer">
          <div>
            <div className="text-sm font-semibold text-[var(--fm-text)]">Dynamic Album Color</div>
            <div className="text-xs text-[var(--fm-text-muted)]">
              Extract pastel Material You accents from active art
            </div>
          </div>
          <input
            type="checkbox"
            checked={dynamicColorEnabled}
            onChange={(e) => onToggleDynamicColor(e.target.checked)}
            className="w-5 h-5 accent-[var(--fm-accent)]"
          />
        </label>

        <div>
          <div className="text-xs font-bold uppercase tracking-wider text-[var(--fm-text-muted)] mb-2">
            Surface Style
          </div>
          <div className="space-y-2 max-h-[250px] overflow-y-auto pr-1">
            {THEMES.map((t) => {
              const selected = t.id === currentThemeId;
              return (
                <button
                  key={t.id}
                  onClick={() => onSelectTheme(t.id)}
                  className={`w-full flex items-center justify-between rounded-[14px] px-3.5 py-2.5 border text-left transition ${
                    selected
                      ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)]'
                      : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)]'
                  }`}
                >
                  <div>
                    <div className="text-sm font-semibold text-[var(--fm-text)]">{t.name}</div>
                    <div className="text-[11px] text-[var(--fm-text-muted)]">{t.subtitle}</div>
                  </div>
                  {selected && <Check className="w-4 h-4 text-[var(--fm-accent)]" />}
                </button>
              );
            })}
          </div>
        </div>

        <div>
          <div className="text-xs font-bold uppercase tracking-wider text-[var(--fm-text-muted)] mb-2">
            Idle / Manual Accent
          </div>
          <div className="flex flex-wrap gap-2.5">
            {CURATED_ACCENTS.map((acc) => {
              const selected = accentConfig.presetId === acc.id;
              return (
                <button
                  key={acc.id}
                  onClick={() => onSelectAccent(acc.id, acc.hex)}
                  title={acc.name}
                  className={`w-9 h-9 rounded-full border-2 transition ${
                    selected ? 'border-white scale-110' : 'border-white/15'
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
          <div className="text-xs font-semibold text-[var(--fm-accent)] mb-2">
            Active: {Math.ceil(remainingSec / 60)} min remaining
          </div>
        )}
        {options.map((m) => (
          <button
            key={m}
            onClick={() => {
              onSetMinutes(m);
              onClose();
            }}
            className="w-full px-4 py-2.5 rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] text-sm text-[var(--fm-text)] text-left"
          >
            {m} minutes
          </button>
        ))}
        {remainingSec !== null && (
          <button
            onClick={() => {
              onCancel();
              onClose();
            }}
            className="w-full px-4 py-2.5 rounded-[14px] bg-rose-500/15 border border-rose-500/30 text-sm font-semibold text-rose-300"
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
          className="w-full rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
        />
        <div className="flex justify-end gap-2">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-full text-xs font-semibold text-[var(--fm-text-muted)]"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={!name.trim()}
            className="px-5 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold disabled:opacity-50"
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
      const res = await fetch('/api/playlists/import', {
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
          <label className="text-[11px] font-bold uppercase tracking-wider text-[var(--fm-text-muted)] block mb-1">
            Playlist Link (Spotify / YouTube / Apple Music)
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
          <label className="text-[11px] font-bold uppercase tracking-wider text-[var(--fm-text-muted)] block mb-1">
            Or Paste Song List / CSV / M3U
          </label>
          <textarea
            rows={4}
            value={textInput}
            onChange={(e) => setTextInput(e.target.value)}
            placeholder={'Kesariya - Arijit Singh\nSoftly - Karan Aujla'}
            className="w-full rounded-[14px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-3.5 py-2.5 text-xs text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
          />
          <label className="mt-1.5 inline-flex items-center gap-2 text-[11px] font-semibold text-[var(--fm-accent)] cursor-pointer hover:underline">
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
          <label className="text-[11px] font-bold uppercase tracking-wider text-[var(--fm-text-muted)] block mb-1">
            Playlist Name (Optional)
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
          <div className="rounded-[12px] bg-rose-500/15 border border-rose-500/35 px-3 py-2 text-xs text-rose-300">
            {errorMsg}
          </div>
        )}

        <div className="flex justify-end gap-2 pt-1">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-full text-xs font-semibold text-[var(--fm-text-muted)]"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isImporting}
            className="px-5 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold disabled:opacity-60 cursor-pointer"
          >
            {isImporting ? 'Importing & Matching...' : 'Import Playlist'}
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
            <div className="min-w-0 flex-1 space-y-2">
              <div className="text-base font-bold text-[var(--fm-text)] truncate">{headerTitle}</div>
              {headerSub && (
                <div className="text-xs text-[var(--fm-text-muted)] line-clamp-2">{headerSub}</div>
              )}
              {tracks.length > 0 && (
                <div className="flex items-center gap-2">
                  <button
                    onClick={() => onPlayTrack(tracks[0], tracks)}
                    className="px-4 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold inline-flex items-center gap-1.5 cursor-pointer"
                  >
                    <Play className="w-3.5 h-3.5 fill-current" />
                    Play All
                  </button>
                  <button
                    onClick={() => {
                      const mixed = [...tracks].sort(() => Math.random() - 0.5);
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
              <h4 className="text-xs font-bold uppercase tracking-wider text-[var(--fm-text-muted)]">
                Albums &amp; Singles
              </h4>
              <div className="flex gap-3 overflow-x-auto pb-1 no-scrollbar">
                {artistData.albums.map((alb) => (
                  <button
                    key={alb.browseId}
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
                      className="w-28 h-28 rounded-[12px] mb-1.5 group-hover:brightness-110 transition"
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
              <h4 className="text-xs font-bold uppercase tracking-wider text-[var(--fm-text-muted)]">
                {viewTarget.type === 'artist' ? 'Top Songs' : 'Tracks'}
              </h4>
              {tracks.map((t, i) => {
                const isActive = t.id === activeTrackId;
                return (
                  <div
                    key={`${t.id}_${i}`}
                    onClick={() => onPlayTrack(t, tracks)}
                    className="flex items-center gap-3 p-2 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer transition"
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
                      <div className="text-xs text-[var(--fm-text-muted)] truncate">
                        {t.artist} • {t.durationFormatted}
                      </div>
                    </div>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(t);
                      }}
                      className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)]"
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
