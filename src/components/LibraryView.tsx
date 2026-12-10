import { useEffect, useMemo, useState } from 'react';
import {
  ArrowDown,
  ArrowLeft,
  BarChart3,
  ChevronRight,
  CloudUpload,
  Download,
  Folder,
  FolderOpen,
  FolderPlus,
  Heart,
  LayoutGrid,
  List,
  MoreVertical,
  Play,
  Plus,
  RefreshCw,
  Search,
  Shuffle,
  User,
  X,
} from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { UserPlaylist } from '../services/libraryStore';
import { TrackArtwork } from './TrackArtwork';

export interface DiscoveredLocalFolder {
  path: string;
  name: string;
  trackCount: number;
}

const LIBRARY_FILTER_OPTIONS = ['Tracks', 'Playlists', 'Artists', 'Albums', 'Podcasts'] as const;
type SortOrder = 'Date added' | 'Title A–Z' | 'Most played';

interface SmartCollectionSpec {
  id: 'liked' | 'downloaded' | 'local' | 'top100' | 'cached' | 'uploaded';
  title: string;
  subtitlePrefix: string;
  tint: string;
}

const SMART_CARDS: SmartCollectionSpec[] = [
  {
    id: 'liked',
    title: 'Liked',
    subtitlePrefix: 'Favorites',
    tint: '#E11D48',
  },
  {
    id: 'downloaded',
    title: 'Downloaded',
    subtitlePrefix: 'Offline files',
    tint: '#D97706',
  },
  {
    id: 'local',
    title: 'Local songs',
    subtitlePrefix: 'Device folders',
    tint: '#059669',
  },
  {
    id: 'top100',
    title: 'My top 100',
    subtitlePrefix: 'Most played',
    tint: '#16A34A',
  },
  {
    id: 'cached',
    title: 'Cached',
    subtitlePrefix: 'Recent streams',
    tint: '#0284C7',
  },
  {
    id: 'uploaded',
    title: 'Uploaded',
    subtitlePrefix: 'Custom files',
    tint: '#4F46E5',
  },
];

function shuffleTracks(list: Track[]): Track[] {
  const arr = [...list];
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [arr[i], arr[j]] = [arr[j], arr[i]];
  }
  return arr;
}

interface LibraryViewProps {
  allKnownTracks: Track[];
  favoriteTracks: Track[];
  downloadedTracks: Track[];
  downloadsDirectory: string;
  localTracks: Track[];
  discoveredLocalFolders: DiscoveredLocalFolder[];
  selectedLocalFolders: string[];
  isScanningLocal: boolean;
  localScanError?: string | null;
  openLocalTrigger?: number;
  listeningHistory: Track[];
  playCounts: Record<string, number>;
  userPlaylists: UserPlaylist[];
  activeTrackId?: string;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onOpenTrackOptions: (track: Track) => void;
  onCreatePlaylistClick: () => void;
  onImportPlaylistClick: () => void;
  onRenamePlaylistClick: (playlist: UserPlaylist) => void;
  onDeletePlaylistClick: (playlist: UserPlaylist) => void;
  onOpenProfileClick: () => void;
  onRescanLocalMusic: () => void;
  onToggleLocalFolder: (folderPath: string) => void;
  onClearLocalFolders: () => void;
  onAddLocalFolderNative: () => void;
  onAddLocalFolderManual: (folderPath: string) => void;
  onRemoveLocalFolder: (folderPath: string) => void;
  downloadedIds?: Set<string>;
  isDownloadingPlaylist?: boolean;
  onDownloadAllTracks?: (tracks: Track[]) => void;
}

export function LibraryView({
  allKnownTracks,
  favoriteTracks,
  downloadedTracks,
  downloadsDirectory,
  localTracks,
  discoveredLocalFolders,
  selectedLocalFolders,
  isScanningLocal,
  localScanError,
  openLocalTrigger,
  listeningHistory,
  playCounts,
  userPlaylists,
  activeTrackId,
  onPlayTrack,
  onOpenTrackOptions,
  onCreatePlaylistClick,
  onImportPlaylistClick,
  onRenamePlaylistClick,
  onDeletePlaylistClick,
  onOpenProfileClick,
  onRescanLocalMusic,
  onToggleLocalFolder,
  onClearLocalFolders,
  onAddLocalFolderNative,
  onAddLocalFolderManual,
  onRemoveLocalFolder,
  downloadedIds,
  isDownloadingPlaylist = false,
  onDownloadAllTracks,
}: LibraryViewProps) {
  const [selectedFilter, setSelectedFilter] = useState<string | null>(null);
  const [sortOrder, setSortOrder] = useState<SortOrder>('Date added');
  const [isGridView, setIsGridView] = useState(false);
  const [showInlineSearch, setShowInlineSearch] = useState(false);
  const [inlineQuery, setInlineQuery] = useState('');
  const [activeSmartId, setActiveSmartId] = useState<SmartCollectionSpec['id'] | null>(null);
  const [activePlaylistId, setActivePlaylistId] = useState<string | null>(null);
  const [showManualFolderInput, setShowManualFolderInput] = useState(false);
  const [manualFolderPath, setManualFolderPath] = useState('');

  useEffect(() => {
    if (openLocalTrigger && openLocalTrigger > 0) {
      setActivePlaylistId(null);
      setActiveSmartId('local');
    }
  }, [openLocalTrigger]);

  const top100Tracks = useMemo(() => {
    const ranked = [...allKnownTracks].sort(
      (a, b) => (playCounts[b.id] || 0) - (playCounts[a.id] || 0)
    );
    const map = new Map<string, Track>();
    for (const t of [...listeningHistory, ...ranked]) {
      if (t && t.id && !map.has(t.id)) map.set(t.id, t);
    }
    return Array.from(map.values()).slice(0, 100);
  }, [allKnownTracks, listeningHistory, playCounts]);

  const cachedTracks = useMemo(() => {
    return listeningHistory;
  }, [listeningHistory]);

  const uploadedTracks = useMemo(() => {
    return allKnownTracks.filter((t) => t.id.startsWith('uploaded_'));
  }, [allKnownTracks]);

  const sortedTracks = useMemo(() => {
    const q = inlineQuery.trim().toLowerCase();
    const filtered = q
      ? allKnownTracks.filter(
          (t) =>
            (t.title || '').toLowerCase().includes(q) ||
            (t.artist || '').toLowerCase().includes(q) ||
            (t.album || '').toLowerCase().includes(q)
        )
      : allKnownTracks;
    if (sortOrder === 'Title A–Z') {
      return [...filtered].sort((a, b) => (a.title || '').localeCompare(b.title || ''));
    }
    if (sortOrder === 'Most played') {
      return [...filtered].sort((a, b) => (playCounts[b.id] || 0) - (playCounts[a.id] || 0));
    }
    return filtered;
  }, [allKnownTracks, inlineQuery, playCounts, sortOrder]);

  const activeSmartSpec = SMART_CARDS.find((c) => c.id === activeSmartId) || null;
  const activePlaylist = userPlaylists.find((p) => p.id === activePlaylistId) || null;

  if (activeSmartSpec || activePlaylist) {
    const tracks = activeSmartSpec
      ? activeSmartSpec.id === 'liked'
        ? favoriteTracks
        : activeSmartSpec.id === 'downloaded'
        ? downloadedTracks
        : activeSmartSpec.id === 'local'
        ? localTracks
        : activeSmartSpec.id === 'top100'
        ? top100Tracks
        : activeSmartSpec.id === 'cached'
        ? cachedTracks
        : uploadedTracks
      : activePlaylist!.tracks;

    const title = activeSmartSpec ? activeSmartSpec.title : activePlaylist!.name;

    const discoveredMap = new Map(
      discoveredLocalFolders.map((f) => [f.path.toLowerCase(), f])
    );

    return (
      <div className="h-full overflow-y-auto pb-40">
        <div className="bg-[var(--fm-bg-elevated)] border-b border-[var(--fm-glass-border)]">
          <div className="max-w-[1440px] mx-auto px-4 sm:px-6 md:px-8 pt-4 pb-6">
            <div className="flex items-center justify-between gap-3 mb-4">
              <button
                type="button"
                aria-label="Back to library"
                onClick={() => {
                  setActiveSmartId(null);
                  setActivePlaylistId(null);
                }}
                className="w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
              >
                <ArrowLeft className="w-4 h-4" />
              </button>
              {activePlaylist && (
                <button
                  type="button"
                  onClick={() => onRenamePlaylistClick(activePlaylist)}
                  className="h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                >
                  Rename
                </button>
              )}
            </div>

            <h1 className="text-2xl sm:text-3xl font-semibold tracking-tight text-[var(--fm-text)]">
              {title}
            </h1>
            <p className="text-xs sm:text-sm text-[var(--fm-text-muted)] mt-1 tabular-nums">
              {tracks.length} {tracks.length === 1 ? 'track' : 'tracks'}
            </p>
            {activeSmartSpec?.id === 'downloaded' && (
              <p className="text-xs text-[var(--fm-text-muted)] mt-1 font-mono break-all">
                Saved in {downloadsDirectory}
              </p>
            )}
            {activeSmartSpec?.id === 'local' && (
              <p className="text-xs text-[var(--fm-text-muted)] mt-1">
                {selectedLocalFolders.length === 0
                  ? 'Scanning Music & Downloads on this device'
                  : `Scanning ${selectedLocalFolders.length} selected ${selectedLocalFolders.length === 1 ? 'folder' : 'folders'}`}
              </p>
            )}

            <div className="flex items-center gap-2 flex-wrap mt-4">
              <button
                type="button"
                disabled={tracks.length === 0}
                onClick={() => {
                  if (tracks.length > 0) onPlayTrack(tracks[0], tracks);
                }}
                className="h-9 flex items-center gap-2 px-4 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold hover:brightness-105 disabled:opacity-45 transition-[filter] cursor-pointer"
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                <span>Play all</span>
              </button>
              <button
                type="button"
                disabled={tracks.length === 0}
                onClick={() => {
                  if (tracks.length > 0) {
                    const shuffled = shuffleTracks(tracks);
                    onPlayTrack(shuffled[0], shuffled);
                  }
                }}
                className="h-9 flex items-center gap-2 px-4 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] text-xs font-medium hover:bg-[var(--fm-surface-hover)] disabled:opacity-45 transition-colors cursor-pointer"
              >
                <Shuffle className="w-3.5 h-3.5" />
                <span>Shuffle</span>
              </button>
              {onDownloadAllTracks &&
                activeSmartSpec?.id !== 'downloaded' &&
                activeSmartSpec?.id !== 'local' &&
                tracks.length > 0 &&
                (() => {
                  const onlineTracks = tracks.filter(
                    (t) =>
                      !t.id.startsWith('local_') &&
                      !t.fallbackAudio?.startsWith('/api/local-audio')
                  );
                  const remainingCount = onlineTracks.filter(
                    (t) => !downloadedIds?.has(t.id)
                  ).length;
                  if (onlineTracks.length === 0) return null;
                  return (
                    <button
                      type="button"
                      disabled={isDownloadingPlaylist || remainingCount === 0}
                      onClick={() => onDownloadAllTracks(onlineTracks)}
                      className="h-9 flex items-center gap-2 px-4 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] text-xs font-medium hover:bg-[var(--fm-surface-hover)] disabled:opacity-55 transition-colors cursor-pointer tabular-nums"
                    >
                      <Download className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                      <span>
                        {isDownloadingPlaylist
                          ? 'Downloading...'
                          : remainingCount === 0
                          ? 'Downloaded'
                          : `Download all (${remainingCount})`}
                      </span>
                    </button>
                  );
                })()}
            </div>
          </div>
        </div>

        <div className="max-w-[1440px] mx-auto px-4 sm:px-6 md:px-8 pt-4">
          {activeSmartSpec?.id === 'local' && (
            <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 mb-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <div className="text-sm font-semibold text-[var(--fm-text)] flex items-center gap-2">
                    <FolderOpen className="w-4 h-4 text-[var(--fm-accent)]" />
                    <span>Music folders</span>
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                    Select folders to include, or keep All folders for automatic scan
                  </div>
                </div>
                <div className="flex items-center gap-2 flex-wrap">
                  <button
                    type="button"
                    onClick={onAddLocalFolderNative}
                    className="h-8 px-3 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold inline-flex items-center gap-1.5 cursor-pointer"
                  >
                    <FolderPlus className="w-3.5 h-3.5" />
                    <span>Add folder</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => setShowManualFolderInput((v) => !v)}
                    className="h-8 px-3 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-xs font-medium text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                  >
                    Enter path
                  </button>
                  <button
                    type="button"
                    aria-label="Rescan device folders"
                    onClick={onRescanLocalMusic}
                    disabled={isScanningLocal}
                    className="w-8 h-8 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                    title="Rescan device folders"
                  >
                    <RefreshCw className={`w-3.5 h-3.5 ${isScanningLocal ? 'animate-spin' : ''}`} />
                  </button>
                </div>
              </div>

              {showManualFolderInput && (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const cleaned = manualFolderPath.trim();
                    if (!cleaned) return;
                    onAddLocalFolderManual(cleaned);
                    setManualFolderPath('');
                    setShowManualFolderInput(false);
                  }}
                  className="flex items-center gap-2"
                >
                  <input
                    type="text"
                    value={manualFolderPath}
                    aria-label="Folder path"
                    onChange={(e) => setManualFolderPath(e.target.value)}
                    placeholder="e.g. D:\\Music\\Hindi Hits"
                    className="flex-1 min-w-0 rounded-full bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] px-3.5 py-2 text-xs text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none focus:border-[var(--fm-accent)]"
                  />
                  <button
                    type="submit"
                    className="h-8 px-4 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold cursor-pointer shrink-0"
                  >
                    Add
                  </button>
                </form>
              )}

              {localScanError && (
                <div className="text-xs text-rose-400">{localScanError}</div>
              )}

              <div className="flex flex-wrap items-center gap-1.5">
                <button
                  type="button"
                  onClick={onClearLocalFolders}
                  className={`h-8 px-3 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                    selectedLocalFolders.length === 0
                      ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                      : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                  }`}
                >
                  All folders (Auto)
                </button>
                {discoveredLocalFolders.map((folder) => {
                  const active = selectedLocalFolders.some(
                    (f) => f.toLowerCase() === folder.path.toLowerCase()
                  );
                  return (
                    <button
                      key={folder.path}
                      type="button"
                      onClick={() => onToggleLocalFolder(folder.path)}
                      title={folder.path}
                      className={`h-8 px-3 rounded-full text-xs font-medium border transition-colors inline-flex items-center gap-1.5 cursor-pointer tabular-nums ${
                        active
                          ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                          : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)]'
                      }`}
                    >
                      <Folder className="w-3 h-3 shrink-0" />
                      <span>
                        {folder.name} ({folder.trackCount})
                      </span>
                    </button>
                  );
                })}
                {selectedLocalFolders
                  .filter((p) => !discoveredMap.has(p.toLowerCase()))
                  .map((customPath) => (
                    <span
                      key={customPath}
                      className="h-8 px-3 rounded-full text-xs font-medium bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)] text-[var(--fm-accent)] inline-flex items-center gap-1.5"
                    >
                      <span className="truncate max-w-[200px]">{customPath}</span>
                      <button
                        type="button"
                        aria-label={`Remove folder ${customPath}`}
                        onClick={() => onRemoveLocalFolder(customPath)}
                        className="hover:text-[var(--fm-text)] cursor-pointer"
                      >
                        <X className="w-3 h-3" />
                      </button>
                    </span>
                  ))}
              </div>
            </div>
          )}

          {tracks.length === 0 ? (
            <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
              <div className="text-sm font-semibold text-[var(--fm-text)]">
                No tracks in {title}
              </div>
              <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                {activeSmartSpec?.id === 'local'
                  ? 'Tap Add folder to select folders containing MP3, M4A, FLAC, WAV, or OGG files'
                  : 'Matching tracks will appear here automatically'}
              </div>
            </div>
          ) : (
            <div className="space-y-1">
              {tracks.map((track) => {
                const isActive = track.id === activeTrackId;
                return (
                  <div
                    key={`det_${title}_${track.id}`}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(track, [track])}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(track, [track]);
                      }
                    }}
                    className={`flex items-center gap-3 p-2 rounded-xl cursor-pointer transition-colors ${
                      isActive
                        ? 'bg-[var(--fm-surface-hover)]'
                        : 'hover:bg-[var(--fm-surface-card)]'
                    }`}
                  >
                    <TrackArtwork
                      src={track.thumbnail}
                      alt={track.title}
                      className="w-12 h-12 rounded-[10px] shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div
                        className={`text-sm font-medium truncate ${
                          isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                        }`}
                      >
                        {track.title}
                      </div>
                      <div className="text-xs text-[var(--fm-text-muted)] truncate flex items-center gap-1.5">
                        <span className="truncate">{track.artist || 'Unknown artist'}</span>
                        {track.durationFormatted && (
                          <span className="shrink-0 tabular-nums">· {track.durationFormatted}</span>
                        )}
                      </div>
                    </div>
                    <button
                      type="button"
                      aria-label={`Options for ${track.title}`}
                      title="Track options"
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
                    >
                      <MoreVertical className="w-4 h-4" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </div>
    );
  }

  return (
    <div className="relative h-full overflow-y-auto px-4 sm:px-6 md:px-8 pt-4 pb-44">
      <div className="max-w-[1440px] mx-auto">
        {/* Header */}
        <div className="flex items-center justify-between gap-3 mb-4">
          <h1 className="text-2xl sm:text-[28px] font-semibold tracking-tight text-[var(--fm-text)]">
            Library
          </h1>
          <button
            type="button"
            aria-label="Profile and settings"
            title="Profile and settings"
            onClick={onOpenProfileClick}
            className="w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition-colors cursor-pointer"
          >
            <User className="w-[18px] h-[18px]" />
          </button>
        </div>

        {/* Filter Pills */}
        <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-3 no-scrollbar">
          {LIBRARY_FILTER_OPTIONS.map((pill) => {
            const isSelected = selectedFilter === pill;
            return (
              <button
                key={pill}
                type="button"
                onClick={() => setSelectedFilter(isSelected ? null : pill)}
                className={`shrink-0 h-8 px-3.5 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                  isSelected
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                    : 'bg-[var(--fm-surface-card)] text-[var(--fm-text)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
                }`}
              >
                {pill}
              </button>
            );
          })}
        </div>

        {/* Sort / Search / List-Grid Sub-bar */}
        <div className="flex items-center justify-between gap-3 mb-4">
          <button
            type="button"
            onClick={() => {
              const orders: SortOrder[] = ['Date added', 'Title A–Z', 'Most played'];
              setSortOrder(orders[(orders.indexOf(sortOrder) + 1) % orders.length]);
            }}
            className="flex items-center gap-1.5 text-xs font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] transition-colors cursor-pointer"
          >
            <ArrowDown className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
            <span>{sortOrder}</span>
          </button>

          <div className="flex items-center gap-2">
            <button
              type="button"
              aria-label="Filter library"
              title="Filter library"
              onClick={() => {
                setShowInlineSearch((v) => !v);
                if (showInlineSearch) setInlineQuery('');
              }}
              className={`w-8 h-8 rounded-full border flex items-center justify-center transition-colors cursor-pointer ${
                showInlineSearch
                  ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                  : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
              }`}
            >
              <Search className="w-4 h-4" />
            </button>
            <button
              type="button"
              aria-label={isGridView ? 'Switch to list view' : 'Switch to grid view'}
              title={isGridView ? 'List view' : 'Grid view'}
              onClick={() => setIsGridView((v) => !v)}
              className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
            >
              {isGridView ? <List className="w-4 h-4" /> : <LayoutGrid className="w-4 h-4" />}
            </button>
          </div>
        </div>

        {showInlineSearch && (
          <div className="relative mb-4">
            <input
              type="text"
              value={inlineQuery}
              aria-label="Filter your library"
              onChange={(e) => setInlineQuery(e.target.value)}
              placeholder="Filter tracks, artists, or albums"
              className="w-full rounded-full bg-[var(--fm-input-bg)] border border-[var(--fm-accent-border)] pl-4 pr-10 py-2 text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none"
            />
            {inlineQuery && (
              <button
                type="button"
                aria-label="Clear filter"
                onClick={() => setInlineQuery('')}
                className="absolute right-2.5 top-1/2 -translate-y-1/2 w-6 h-6 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
        )}

        {/* Smart Collections & User Playlists */}
        {(selectedFilter === null || selectedFilter === 'Playlists') && (
          <div className="mb-8">
            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-2.5 sm:gap-3 mb-6">
              {SMART_CARDS.map((card) => {
                const count =
                  card.id === 'liked'
                    ? favoriteTracks.length
                    : card.id === 'downloaded'
                    ? downloadedTracks.length
                    : card.id === 'local'
                    ? localTracks.length
                    : card.id === 'top100'
                    ? top100Tracks.length
                    : card.id === 'cached'
                    ? cachedTracks.length
                    : uploadedTracks.length;

                return (
                  <button
                    key={card.id}
                    type="button"
                    onClick={() => setActiveSmartId(card.id)}
                    className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] p-3.5 text-left flex flex-col justify-between gap-4 transition-colors cursor-pointer"
                  >
                    <div
                      className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
                      style={{
                        backgroundColor: `${card.tint}22`,
                        color: card.tint,
                      }}
                    >
                      {card.id === 'liked' && <Heart className="w-[18px] h-[18px] fill-current" />}
                      {card.id === 'downloaded' && <Download className="w-[18px] h-[18px]" />}
                      {card.id === 'local' && <Folder className="w-[18px] h-[18px]" />}
                      {card.id === 'top100' && <BarChart3 className="w-[18px] h-[18px]" />}
                      {card.id === 'cached' && <RefreshCw className="w-[18px] h-[18px]" />}
                      {card.id === 'uploaded' && <CloudUpload className="w-[18px] h-[18px]" />}
                    </div>

                    <div className="min-w-0">
                      <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                        {card.title}
                      </div>
                      <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums mt-0.5">
                        {card.subtitlePrefix} · {count}
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>

            {userPlaylists.length > 0 ? (
              <div>
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)] mb-3">
                  Your playlists
                </h2>
                <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                  {userPlaylists.map((pl) => (
                    <div
                      key={pl.id}
                      role="button"
                      tabIndex={0}
                      onClick={() => setActivePlaylistId(pl.id)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          setActivePlaylistId(pl.id);
                        }
                      }}
                      className="flex items-center gap-3 p-2.5 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
                    >
                      <TrackArtwork
                        src={pl.tracks[0]?.thumbnail}
                        alt={pl.name}
                        className="w-12 h-12 rounded-[10px] shrink-0"
                      />
                      <div className="flex-1 min-w-0">
                        <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                          {pl.name}
                        </div>
                        <div className="text-xs text-[var(--fm-text-muted)] tabular-nums">
                          {pl.tracks.length} {pl.tracks.length === 1 ? 'song' : 'songs'}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onRenamePlaylistClick(pl);
                        }}
                        className="h-7 px-3 rounded-full text-xs font-medium bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
                      >
                        Edit
                      </button>
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onDeletePlaylistClick(pl);
                        }}
                        className="h-7 px-2.5 rounded-full text-xs font-medium text-[var(--fm-text-muted)] hover:text-rose-400 transition-colors cursor-pointer shrink-0"
                      >
                        Remove
                      </button>
                    </div>
                  ))}
                </div>
              </div>
            ) : selectedFilter === 'Playlists' ? (
              <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
                <div className="text-sm font-semibold text-[var(--fm-text)]">No custom playlists yet</div>
                <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                  Create a new playlist or import one from Spotify or YouTube
                </div>
              </div>
            ) : null}
          </div>
        )}

        {/* Filtered Content Views */}
        {selectedFilter === 'Artists' ? (
          (() => {
            const artistEntries = Object.entries(
              sortedTracks.reduce<Record<string, Track[]>>((acc, t) => {
                const name = t.artist?.trim() || 'Unknown artist';
                (acc[name] ||= []).push(t);
                return acc;
              }, {})
            );
            if (artistEntries.length === 0) {
              return (
                <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
                  <div className="text-sm font-semibold text-[var(--fm-text)]">No artists found</div>
                  <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                    {inlineQuery.trim()
                      ? 'Try clearing your library filter'
                      : 'Artists from played and saved tracks will appear here'}
                  </div>
                </div>
              );
            }
            return (
              <div className="space-y-1">
                {artistEntries.map(([artist, tracks]) => (
                  <div
                    key={artist}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(tracks[0], tracks)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(tracks[0], tracks);
                      }
                    }}
                    className="flex items-center gap-3 p-2 rounded-xl hover:bg-[var(--fm-surface-card)] cursor-pointer transition-colors"
                  >
                    <TrackArtwork
                      src={tracks[0]?.thumbnail}
                      alt={artist}
                      className="w-12 h-12 rounded-full shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div className="text-sm font-medium text-[var(--fm-text)] truncate">
                        {artist}
                      </div>
                      <div className="text-xs text-[var(--fm-text-muted)] tabular-nums">
                        {tracks.length} {tracks.length === 1 ? 'track' : 'tracks'}
                      </div>
                    </div>
                    <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
                  </div>
                ))}
              </div>
            );
          })()
        ) : selectedFilter === 'Albums' ? (
          (() => {
            const albumEntries = Object.entries(
              sortedTracks.reduce<Record<string, Track[]>>((acc, t) => {
                const alb = t.album?.trim() || 'Singles';
                (acc[alb] ||= []).push(t);
                return acc;
              }, {})
            );
            if (albumEntries.length === 0) {
              return (
                <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
                  <div className="text-sm font-semibold text-[var(--fm-text)]">No albums found</div>
                  <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                    {inlineQuery.trim()
                      ? 'Try clearing your library filter'
                      : 'Albums from played and saved tracks will appear here'}
                  </div>
                </div>
              );
            }
            return (
              <div className="space-y-1">
                {albumEntries.map(([alb, tracks]) => (
                  <div
                    key={alb}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(tracks[0], tracks)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(tracks[0], tracks);
                      }
                    }}
                    className="flex items-center gap-3 p-2 rounded-xl hover:bg-[var(--fm-surface-card)] cursor-pointer transition-colors"
                  >
                    <TrackArtwork
                      src={tracks[0]?.thumbnail}
                      alt={alb}
                      className="w-12 h-12 rounded-[10px] shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div className="text-sm font-medium text-[var(--fm-text)] truncate">{alb}</div>
                      <div className="text-xs text-[var(--fm-text-muted)] truncate tabular-nums">
                        {tracks[0]?.artist || 'Unknown artist'} · {tracks.length}{' '}
                        {tracks.length === 1 ? 'track' : 'tracks'}
                      </div>
                    </div>
                    <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
                  </div>
                ))}
              </div>
            );
          })()
        ) : selectedFilter === 'Podcasts' ? (
          (() => {
            const podTracks = sortedTracks.filter((t) => t.isPodcast);
            if (podTracks.length === 0) {
              return (
                <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
                  <div className="text-sm font-semibold text-[var(--fm-text)]">
                    No saved podcast episodes yet
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                    Explore Podcasts from Home or Search to save episodes here
                  </div>
                </div>
              );
            }
            return (
              <div className="space-y-1">
                {podTracks.map((track) => {
                  const isActive = track.id === activeTrackId;
                  return (
                    <div
                      key={`pod_${track.id}`}
                      role="button"
                      tabIndex={0}
                      onClick={() => onPlayTrack(track, [track])}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          onPlayTrack(track, [track]);
                        }
                      }}
                      className={`flex items-center gap-3 p-2 rounded-xl cursor-pointer transition-colors ${
                        isActive
                          ? 'bg-[var(--fm-surface-hover)]'
                          : 'hover:bg-[var(--fm-surface-card)]'
                      }`}
                    >
                      <TrackArtwork
                        src={track.thumbnail}
                        alt={track.title}
                        className="w-12 h-12 rounded-[10px] shrink-0"
                      />
                      <div className="flex-1 min-w-0">
                        <div
                          className={`text-sm font-medium truncate ${
                            isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                          }`}
                        >
                          {track.title}
                        </div>
                        <div className="text-xs text-[var(--fm-text-muted)] truncate flex items-center gap-1.5">
                          <span className="truncate">{track.artist || 'Unknown artist'}</span>
                          {track.durationFormatted && (
                            <span className="shrink-0 tabular-nums">
                              · {track.durationFormatted}
                            </span>
                          )}
                        </div>
                      </div>
                      <button
                        type="button"
                        aria-label={`Options for ${track.title}`}
                        title="Track options"
                        onClick={(e) => {
                          e.stopPropagation();
                          onOpenTrackOptions(track);
                        }}
                        className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
                      >
                        <MoreVertical className="w-4 h-4" />
                      </button>
                    </div>
                  );
                })}
              </div>
            );
          })()
        ) : selectedFilter !== 'Playlists' ? (
          <div>
            <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)] mb-3 tabular-nums">
              {selectedFilter === 'Tracks'
                ? `All tracks (${sortedTracks.length})`
                : 'Recent & saved tracks'}
            </h2>
            {sortedTracks.length === 0 ? (
              <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
                <div className="text-sm font-semibold text-[var(--fm-text)]">
                  {inlineQuery.trim() ? 'No matching tracks' : 'Your library is empty'}
                </div>
                <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                  {inlineQuery.trim()
                    ? 'Try a different search filter'
                    : 'Play, like, or download songs to build your library'}
                </div>
              </div>
            ) : isGridView ? (
              <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3">
                {sortedTracks.map((track) => (
                  <div
                    key={`lib_g_${track.id}`}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(track, [track])}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(track, [track]);
                      }
                    }}
                    className="cursor-pointer group"
                  >
                    <TrackArtwork
                      src={track.thumbnail}
                      alt={track.title}
                      className="w-full aspect-square rounded-2xl border border-[var(--fm-glass-border)]"
                    />
                    <div
                      className={`mt-1.5 text-[13px] font-medium truncate ${
                        track.id === activeTrackId
                          ? 'text-[var(--fm-accent)]'
                          : 'text-[var(--fm-text)]'
                      }`}
                    >
                      {track.title}
                    </div>
                    <div className="text-xs text-[var(--fm-text-muted)] truncate">
                      {track.artist || 'Unknown artist'}
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <div className="space-y-1">
                {sortedTracks.map((track) => {
                  const isActive = track.id === activeTrackId;
                  return (
                    <div
                      key={`lib_t_${track.id}`}
                      role="button"
                      tabIndex={0}
                      onClick={() => onPlayTrack(track, [track])}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          onPlayTrack(track, [track]);
                        }
                      }}
                      className={`flex items-center gap-3 p-2 rounded-xl cursor-pointer transition-colors ${
                        isActive
                          ? 'bg-[var(--fm-surface-hover)]'
                          : 'hover:bg-[var(--fm-surface-card)]'
                      }`}
                    >
                      <TrackArtwork
                        src={track.thumbnail}
                        alt={track.title}
                        className="w-12 h-12 rounded-[10px] shrink-0"
                      />
                      <div className="flex-1 min-w-0">
                        <div
                          className={`text-sm font-medium truncate ${
                            isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                          }`}
                        >
                          {track.title}
                        </div>
                        <div className="text-xs text-[var(--fm-text-muted)] truncate flex items-center gap-1.5">
                          <span className="truncate">{track.artist || 'Unknown artist'}</span>
                          {track.durationFormatted && (
                            <span className="shrink-0 tabular-nums">
                              · {track.durationFormatted}
                            </span>
                          )}
                        </div>
                      </div>
                      <button
                        type="button"
                        aria-label={`Options for ${track.title}`}
                        title="Track options"
                        onClick={(e) => {
                          e.stopPropagation();
                          onOpenTrackOptions(track);
                        }}
                        className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
                      >
                        <MoreVertical className="w-4 h-4" />
                      </button>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        ) : null}
      </div>

      {/* Floating Import & New playlist Pills */}
      <div
        style={{
          bottom: activeTrackId
            ? 'calc(162px + env(safe-area-inset-bottom, 0px))'
            : 'calc(90px + env(safe-area-inset-bottom, 0px))',
        }}
        className="fixed right-4 sm:right-6 md:right-8 z-30 flex items-center gap-2 transition-[bottom]"
      >
        <button
          type="button"
          onClick={onImportPlaylistClick}
          className="h-10 flex items-center gap-1.5 px-3.5 sm:px-4 rounded-full fm-liquid-capsule text-[var(--fm-text)] text-xs sm:text-[13px] font-semibold hover:brightness-105 active:scale-95 transition-[transform,filter] cursor-pointer"
        >
          <Download className="w-3.5 h-3.5 text-[var(--fm-accent)] shrink-0" />
          <span className="sm:hidden">Import</span>
          <span className="hidden sm:inline">Import playlist</span>
        </button>
        <button
          type="button"
          onClick={onCreatePlaylistClick}
          className="h-10 flex items-center gap-1.5 px-3.5 sm:px-4 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs sm:text-[13px] font-semibold shadow-lg hover:brightness-105 active:scale-95 transition-[transform,filter] cursor-pointer"
        >
          <Plus className="w-4 h-4 shrink-0" />
          <span>New playlist</span>
        </button>
      </div>
    </div>
  );
}
