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
  gradient: string;
}

const SMART_CARDS: SmartCollectionSpec[] = [
  {
    id: 'liked',
    title: 'Liked',
    subtitlePrefix: 'Favorite songs',
    gradient: 'linear-gradient(135deg, #DA4B8F 0%, #962564 55%, #4A1337 100%)',
  },
  {
    id: 'downloaded',
    title: 'Downloaded',
    subtitlePrefix: 'Music\\FM Music',
    gradient: 'linear-gradient(135deg, #E78D3D 0%, #B55618 55%, #5C2609 100%)',
  },
  {
    id: 'local',
    title: 'Local Songs',
    subtitlePrefix: 'Device folders',
    gradient: 'linear-gradient(135deg, #2FA97C 0%, #177858 55%, #093B2D 100%)',
  },
  {
    id: 'top100',
    title: 'My top 100',
    subtitlePrefix: 'Your top songs',
    gradient: 'linear-gradient(135deg, #56C96C 0%, #289045 55%, #0E4723 100%)',
  },
  {
    id: 'cached',
    title: 'Cached',
    subtitlePrefix: 'Recent streams',
    gradient: 'linear-gradient(135deg, #34B8BE 0%, #1A7B8A 55%, #0B3E4A 100%)',
  },
  {
    id: 'uploaded',
    title: 'Uploaded',
    subtitlePrefix: 'Your uploaded songs',
    gradient: 'linear-gradient(135deg, #517EFF 0%, #2C4CC2 55%, #132563 100%)',
  },
];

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
      if (!map.has(t.id)) map.set(t.id, t);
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
            t.title.toLowerCase().includes(q) ||
            t.artist.toLowerCase().includes(q) ||
            (t.album || '').toLowerCase().includes(q)
        )
      : allKnownTracks;
    if (sortOrder === 'Title A–Z') {
      return [...filtered].sort((a, b) => a.title.localeCompare(b.title));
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
    const headerBg = activeSmartSpec
      ? activeSmartSpec.gradient
      : 'linear-gradient(180deg, rgba(var(--fm-accent-rgb), 0.35) 0%, #000000 100%)';

    const discoveredMap = new Map(
      discoveredLocalFolders.map((f) => [f.path.toLowerCase(), f])
    );

    return (
      <div className="h-full overflow-y-auto pb-36">
        <div className="px-5 md:px-8 pt-4 pb-6" style={{ background: headerBg }}>
          <div className="flex items-center justify-between mb-4">
            <button
              onClick={() => {
                setActiveSmartId(null);
                setActivePlaylistId(null);
              }}
              className="w-10 h-10 rounded-full bg-black/50 border border-white/15 flex items-center justify-center text-white hover:bg-black/70 transition"
            >
              <ArrowLeft className="w-5 h-5" />
            </button>
            {activePlaylist && (
              <button
                onClick={() => onRenamePlaylistClick(activePlaylist)}
                className="px-4 py-1.5 rounded-full text-xs font-semibold bg-black/50 border border-white/15 text-white hover:bg-black/70 transition"
              >
                Rename
              </button>
            )}
          </div>

          <h1 className="text-3xl font-extrabold text-white">{title}</h1>
          <p className="text-sm text-white/80 mt-1">{tracks.length} tracks</p>
          {activeSmartSpec?.id === 'downloaded' && (
            <p className="text-xs text-white/85 mt-1 font-mono break-all">
              Saved outside cache in: {downloadsDirectory}
            </p>
          )}
          {activeSmartSpec?.id === 'local' && (
            <p className="text-xs text-white/85 mt-1">
              {selectedLocalFolders.length === 0
                ? 'Auto-scanning Music & Downloads on this device'
                : `Scanning ${selectedLocalFolders.length} selected folder${selectedLocalFolders.length > 1 ? 's' : ''}`}
            </p>
          )}

          <div className="flex items-center gap-2.5 flex-wrap mt-4">
            <button
              onClick={() => {
                if (tracks.length > 0) onPlayTrack(tracks[0], tracks);
              }}
              className="flex items-center gap-2 px-5 py-2.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-sm font-bold shadow hover:brightness-105 transition cursor-pointer"
            >
              <Play className="w-4 h-4 fill-current" />
              Play all
            </button>
            <button
              onClick={() => {
                if (tracks.length > 0) {
                  const shuffled = [...tracks].sort(() => Math.random() - 0.5);
                  onPlayTrack(shuffled[0], shuffled);
                }
              }}
              className="flex items-center gap-2 px-5 py-2.5 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] text-sm font-semibold hover:bg-[var(--fm-surface-hover)] transition cursor-pointer"
            >
              <Shuffle className="w-4 h-4" />
              Shuffle
            </button>
            {onDownloadAllTracks && activeSmartSpec?.id !== 'downloaded' && activeSmartSpec?.id !== 'local' && tracks.length > 0 && (() => {
              const onlineTracks = tracks.filter(
                (t) => !t.id.startsWith('local_') && !t.fallbackAudio?.startsWith('/api/local-audio')
              );
              const remainingCount = onlineTracks.filter((t) => !downloadedIds?.has(t.id)).length;
              if (onlineTracks.length === 0) return null;
              return (
                <button
                  disabled={isDownloadingPlaylist || remainingCount === 0}
                  onClick={() => onDownloadAllTracks(onlineTracks)}
                  className="flex items-center gap-2 px-4 py-2.5 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] text-sm font-semibold hover:bg-[var(--fm-surface-hover)] disabled:opacity-60 transition cursor-pointer"
                >
                  <Download className="w-4 h-4 text-[var(--fm-accent)]" />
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

        <div className="px-5 md:px-8 pt-3">
          {activeSmartSpec?.id === 'local' && (
            <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-4 mb-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <div className="text-sm font-bold text-[var(--fm-text)] flex items-center gap-2">
                    <FolderOpen className="w-4 h-4 text-[var(--fm-accent)]" />
                    <span>Music Folders</span>
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                    Select one or more folders, or keep All Folders for automatic scan.
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    onClick={onAddLocalFolderNative}
                    className="px-3 py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold inline-flex items-center gap-1.5 cursor-pointer"
                  >
                    <FolderPlus className="w-3.5 h-3.5" />
                    <span>Add Folder</span>
                  </button>
                  <button
                    onClick={() => setShowManualFolderInput((v) => !v)}
                    className="px-3 py-1.5 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-xs font-semibold text-[var(--fm-text)] cursor-pointer"
                  >
                    Enter Path
                  </button>
                  <button
                    onClick={onRescanLocalMusic}
                    disabled={isScanningLocal}
                    className="w-8 h-8 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text)] cursor-pointer"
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
                    onChange={(e) => setManualFolderPath(e.target.value)}
                    placeholder="e.g. D:\\Music\\Hindi Hits"
                    className="flex-1 rounded-full bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] px-3.5 py-2 text-xs text-[var(--fm-text)] focus:outline-none focus:border-[var(--fm-accent)]"
                  />
                  <button
                    type="submit"
                    className="px-4 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold"
                  >
                    Add
                  </button>
                </form>
              )}

              {localScanError && (
                <div className="text-xs text-red-400">{localScanError}</div>
              )}

              <div className="flex flex-wrap items-center gap-1.5">
                <button
                  onClick={onClearLocalFolders}
                  className={`px-3 py-1.5 rounded-full text-xs font-semibold border transition cursor-pointer ${
                    selectedLocalFolders.length === 0
                      ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                      : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)]'
                  }`}
                >
                  All Folders (Auto)
                </button>
                {discoveredLocalFolders.map((folder) => {
                  const active = selectedLocalFolders.some(
                    (f) => f.toLowerCase() === folder.path.toLowerCase()
                  );
                  return (
                    <button
                      key={folder.path}
                      onClick={() => onToggleLocalFolder(folder.path)}
                      title={folder.path}
                      className={`px-3 py-1.5 rounded-full text-xs font-medium border transition inline-flex items-center gap-1.5 cursor-pointer ${
                        active
                          ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                          : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text)]'
                      }`}
                    >
                      <Folder className="w-3 h-3" />
                      <span>{folder.name} ({folder.trackCount})</span>
                    </button>
                  );
                })}
                {selectedLocalFolders
                  .filter((p) => !discoveredMap.has(p.toLowerCase()))
                  .map((customPath) => (
                    <span
                      key={customPath}
                      className="px-3 py-1.5 rounded-full text-xs font-medium bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)] text-[var(--fm-accent)] inline-flex items-center gap-1.5"
                    >
                      <span>{customPath}</span>
                      <button
                        onClick={() => onRemoveLocalFolder(customPath)}
                        className="hover:text-white cursor-pointer"
                      >
                        <X className="w-3 h-3" />
                      </button>
                    </span>
                  ))}
              </div>
            </div>
          )}

          {tracks.length === 0 ? (
            <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
              <div className="text-sm font-semibold text-[var(--fm-text)]">
                No songs in {title} yet
              </div>
              <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                {activeSmartSpec?.id === 'local'
                  ? 'Tap Add Folder to select folders containing MP3, M4A, FLAC, WAV, or OGG files.'
                  : 'Songs matching this collection will appear here automatically.'}
              </div>
            </div>
          ) : (
            <div className="space-y-1">
              {tracks.map((track) => {
                const isActive = track.id === activeTrackId;
                return (
                  <div
                    key={`det_${title}_${track.id}`}
                    onClick={() => onPlayTrack(track, [track])}
                    className="flex items-center gap-3 p-2.5 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer transition"
                  >
                    <TrackArtwork
                      src={track.thumbnail}
                      alt={track.title}
                      className="w-[52px] h-[52px] rounded-[12px] shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div
                        className={`text-sm font-semibold truncate ${
                          isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                        }`}
                      >
                        {track.title}
                      </div>
                      <div className="text-xs text-[var(--fm-text-muted)] truncate">
                        {track.artist} • {track.durationFormatted}
                      </div>
                    </div>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]"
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
    <div className="relative h-full overflow-y-auto px-5 md:px-8 pt-3 pb-36">
      {/* Header */}
      <div className="flex items-center justify-between mb-4">
        <h1 className="text-[28px] font-extrabold tracking-tight text-[var(--fm-text)]">
          Library
        </h1>
        <button
          onClick={onOpenProfileClick}
          className="w-10 h-10 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition"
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
              onClick={() => setSelectedFilter(isSelected ? null : pill)}
              className={`shrink-0 px-4 py-2 rounded-full text-[13px] font-medium border transition ${
                isSelected
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)] font-semibold'
                  : 'bg-[var(--fm-surface-card)] text-[var(--fm-text)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
              }`}
            >
              {pill}
            </button>
          );
        })}
      </div>

      {/* Sort / Search / List-Grid Sub-bar */}
      <div className="flex items-center justify-between mb-4">
        <button
          onClick={() => {
            const orders: SortOrder[] = ['Date added', 'Title A–Z', 'Most played'];
            setSortOrder(orders[(orders.indexOf(sortOrder) + 1) % orders.length]);
          }}
          className="flex items-center gap-1.5 text-[13px] font-semibold text-[var(--fm-text)] hover:text-[var(--fm-accent)] transition"
        >
          <span>{sortOrder}</span>
          <ArrowDown className="w-4 h-4 text-[var(--fm-accent)]" />
        </button>

        <div className="flex items-center gap-2">
          <button
            onClick={() => {
              setShowInlineSearch((v) => !v);
              if (showInlineSearch) setInlineQuery('');
            }}
            className={`w-8 h-8 rounded-full border flex items-center justify-center transition ${
              showInlineSearch
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)] text-[var(--fm-accent)]'
                : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)] text-[var(--fm-text)]'
            }`}
          >
            <Search className="w-4 h-4" />
          </button>
          <button
            onClick={() => setIsGridView((v) => !v)}
            className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition"
          >
            {isGridView ? <List className="w-4 h-4" /> : <LayoutGrid className="w-4 h-4" />}
          </button>
        </div>
      </div>

      {showInlineSearch && (
        <div className="mb-4">
          <input
            type="text"
            value={inlineQuery}
            onChange={(e) => setInlineQuery(e.target.value)}
            placeholder="Filter your library..."
            className="w-full rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-accent-border)] px-4 py-2.5 text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none"
          />
        </div>
      )}

      {/* Smart Auto-Playlist Bento Cards */}
      {(selectedFilter === null || selectedFilter === 'Playlists') && (
        <div className="mb-7">
          <div className="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-6 gap-3 mb-6">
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
                  onClick={() => setActiveSmartId(card.id)}
                  className="relative aspect-[1.15] rounded-[22px] overflow-hidden border border-white/15 p-3.5 text-left flex flex-col justify-between group hover:scale-[1.02] transition"
                  style={{ background: card.gradient }}
                >
                  {/* Custom Fluid Wave Vector Overlay */}
                  <svg
                    viewBox="0 0 200 180"
                    className="absolute inset-0 w-full h-full pointer-events-none"
                    preserveAspectRatio="none"
                  >
                    <path
                      d="M0 105 C 55 65, 125 140, 200 80 L200 180 L0 180 Z"
                      fill="rgba(255,255,255,0.16)"
                    />
                    <path
                      d="M0 135 C 70 165, 145 95, 200 125 L200 180 L0 180 Z"
                      fill="rgba(0,0,0,0.14)"
                    />
                    <circle cx="172" cy="28" r="46" fill="rgba(255,255,255,0.12)" />
                  </svg>

                  <div className="relative z-10 w-11 h-11 rounded-[14px] bg-black/25 flex items-center justify-center text-white">
                    {card.id === 'liked' && <Heart className="w-6 h-6 fill-current" />}
                    {card.id === 'downloaded' && <Download className="w-6 h-6" />}
                    {card.id === 'local' && <Folder className="w-6 h-6" />}
                    {card.id === 'top100' && <BarChart3 className="w-6 h-6" />}
                    {card.id === 'cached' && <RefreshCw className="w-6 h-6" />}
                    {card.id === 'uploaded' && <CloudUpload className="w-6 h-6" />}
                  </div>

                  <div className="relative z-10">
                    <div className="text-[17px] font-bold text-white leading-tight">
                      {card.title}
                    </div>
                    <div className="text-xs text-white/85 truncate mt-0.5">
                      {card.subtitlePrefix} • {count}
                    </div>
                  </div>
                </button>
              );
            })}
          </div>

          {userPlaylists.length > 0 && (
            <div>
              <h2 className="text-lg font-bold text-[var(--fm-text)] mb-2.5">Your playlists</h2>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                {userPlaylists.map((pl) => (
                  <div
                    key={pl.id}
                    onClick={() => setActivePlaylistId(pl.id)}
                    className="flex items-center gap-3 p-3 rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition"
                  >
                    <TrackArtwork
                      src={pl.tracks[0]?.thumbnail}
                      alt={pl.name}
                      className="w-[54px] h-[54px] rounded-[12px] shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div className="text-[15px] font-semibold text-[var(--fm-text)] truncate">
                        {pl.name}
                      </div>
                      <div className="text-xs text-[var(--fm-text-muted)]">
                        {pl.tracks.length} songs
                      </div>
                    </div>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onRenamePlaylistClick(pl);
                      }}
                      className="px-3 py-1 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]"
                    >
                      Edit
                    </button>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onDeletePlaylistClick(pl);
                      }}
                      className="px-2 py-1 text-xs text-[var(--fm-text-muted)] hover:text-rose-400"
                    >
                      Remove
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      {/* Filtered Content Views */}
      {selectedFilter === 'Artists' ? (
        <div className="space-y-1.5">
          {Object.entries(
            sortedTracks.reduce<Record<string, Track[]>>((acc, t) => {
              (acc[t.artist] ||= []).push(t);
              return acc;
            }, {})
          ).map(([artist, tracks]) => (
            <div
              key={artist}
              onClick={() => onPlayTrack(tracks[0], tracks)}
              className="flex items-center gap-3.5 p-2.5 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer"
            >
              <TrackArtwork
                src={tracks[0]?.thumbnail}
                alt={artist}
                className="w-14 h-14 rounded-[16px] shrink-0"
              />
              <div className="flex-1 min-w-0">
                <div className="text-[15px] font-semibold text-[var(--fm-text)] truncate">
                  {artist}
                </div>
                <div className="text-xs text-[var(--fm-text-muted)]">{tracks.length} tracks</div>
              </div>
              <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)]" />
            </div>
          ))}
        </div>
      ) : selectedFilter === 'Albums' ? (
        <div className="space-y-1.5">
          {Object.entries(
            sortedTracks.reduce<Record<string, Track[]>>((acc, t) => {
              const alb = t.album || 'Singles';
              (acc[alb] ||= []).push(t);
              return acc;
            }, {})
          ).map(([alb, tracks]) => (
            <div
              key={alb}
              onClick={() => onPlayTrack(tracks[0], tracks)}
              className="flex items-center gap-3.5 p-2.5 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer"
            >
              <TrackArtwork
                src={tracks[0]?.thumbnail}
                alt={alb}
                className="w-14 h-14 rounded-[16px] shrink-0"
              />
              <div className="flex-1 min-w-0">
                <div className="text-[15px] font-semibold text-[var(--fm-text)] truncate">{alb}</div>
                <div className="text-xs text-[var(--fm-text-muted)]">
                  {tracks[0]?.artist} • {tracks.length} tracks
                </div>
              </div>
              <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)]" />
            </div>
          ))}
        </div>
      ) : selectedFilter === 'Podcasts' ? (
        (() => {
          const podTracks = sortedTracks.filter((t) => t.isPodcast);
          if (podTracks.length === 0) {
            return (
              <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center">
                <div className="text-sm font-semibold text-[var(--fm-text)]">
                  No saved podcast episodes yet
                </div>
                <div className="text-xs text-[var(--fm-text-muted)] mt-1">
                  Explore Podcasts on the Home mood bar or Search to play episodes.
                </div>
              </div>
            );
          }
          return (
            <div className="space-y-1">
              {podTracks.map((track) => (
                <div
                  key={`pod_${track.id}`}
                  onClick={() => onPlayTrack(track, [track])}
                  className="flex items-center gap-3 p-2.5 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer"
                >
                  <TrackArtwork
                    src={track.thumbnail}
                    alt={track.title}
                    className="w-14 h-14 rounded-[12px] shrink-0"
                  />
                  <div className="flex-1 min-w-0">
                    <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                      {track.title}
                    </div>
                    <div className="text-xs text-[var(--fm-text-muted)] truncate">
                      {track.artist} • {track.durationFormatted}
                    </div>
                  </div>
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      onOpenTrackOptions(track);
                    }}
                    className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)]"
                  >
                    <MoreVertical className="w-4 h-4" />
                  </button>
                </div>
              ))}
            </div>
          );
        })()
      ) : selectedFilter !== 'Playlists' ? (
        <div>
          <h2 className="text-lg font-bold text-[var(--fm-text)] mb-2.5">
            {selectedFilter === 'Tracks'
              ? `All Tracks (${sortedTracks.length})`
              : 'Recent & Saved Tracks'}
          </h2>
          {isGridView ? (
            <div className="grid grid-cols-2 sm:grid-cols-4 md:grid-cols-5 gap-3">
              {sortedTracks.map((track) => (
                <div
                  key={`lib_g_${track.id}`}
                  onClick={() => onPlayTrack(track, [track])}
                  className="cursor-pointer group"
                >
                  <TrackArtwork
                    src={track.thumbnail}
                    alt={track.title}
                    className="w-full aspect-square rounded-[16px] border border-[var(--fm-glass-border)]"
                  />
                  <div
                    className={`mt-1.5 text-[13px] font-semibold truncate ${
                      track.id === activeTrackId ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                    }`}
                  >
                    {track.title}
                  </div>
                  <div className="text-[11px] text-[var(--fm-text-muted)] truncate">
                    {track.artist}
                  </div>
                </div>
              ))}
            </div>
          ) : (
            <div className="space-y-1">
              {sortedTracks.map((track) => (
                <div
                  key={`lib_t_${track.id}`}
                  onClick={() => onPlayTrack(track, [track])}
                  className="flex items-center gap-3 p-2 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer transition"
                >
                  <TrackArtwork
                    src={track.thumbnail}
                    alt={track.title}
                    className="w-[54px] h-[54px] rounded-[12px] shrink-0"
                  />
                  <div className="flex-1 min-w-0">
                    <div
                      className={`text-sm font-semibold truncate ${
                        track.id === activeTrackId
                          ? 'text-[var(--fm-accent)]'
                          : 'text-[var(--fm-text)]'
                      }`}
                    >
                      {track.title}
                    </div>
                    <div className="text-xs text-[var(--fm-text-muted)] truncate">
                      {track.artist} • {track.durationFormatted}
                    </div>
                  </div>
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      onOpenTrackOptions(track);
                    }}
                    className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]"
                  >
                    <MoreVertical className="w-4 h-4" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </div>
      ) : null}

      {/* Floating Import & New playlist Pills */}
      <div
        className={`fixed ${
          activeTrackId ? 'bottom-[168px]' : 'bottom-[94px]'
        } right-5 md:right-8 z-30 flex items-center gap-2.5 transition-all`}
      >
        <button
          onClick={onImportPlaylistClick}
          className="flex items-center gap-2 px-4 py-3 rounded-full fm-liquid-capsule text-[var(--fm-text)] text-[13px] font-bold hover:brightness-110 active:scale-95 transition cursor-pointer"
        >
          <Download className="w-4 h-4 text-[var(--fm-accent)]" />
          <span>Import Spotify / YT</span>
        </button>
        <button
          onClick={onCreatePlaylistClick}
          className="flex items-center gap-2 px-4 py-3 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-[13px] font-bold shadow-xl border border-white/15 hover:scale-105 active:scale-95 transition cursor-pointer"
        >
          <Plus className="w-4 h-4" />
          <span>New playlist</span>
        </button>
      </div>
    </div>
  );
}
