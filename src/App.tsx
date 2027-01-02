import { Suspense, lazy, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Heart,
  Home,
  Library,
  ListMusic,
  Loader2,
  Pause,
  Play,
  Search,
  Volume1,
  Volume2,
  VolumeX,
} from 'lucide-react';
import { Track } from './data/musicCatalog';
import { inAppPlayer, InAppPlayerState } from './services/inAppPlayerManager';
import { musicNetworkClient, VisitorSessionState } from './services/musicNetworkClient';
import {
  clearOrphanedOfflineBlobs,
  deleteOfflineAudioBlob,
  downloadTrackOfflineInBrowser,
  exportOfflineAudioTrack,
  getOfflineAudioStorageSummary,
} from './services/offlineAudioStore';
import {
  AccentConfig,
  BaseThemeId,
  ChartsRegionCode,
  FmMusicBackup,
  PlayerCustomization,
  ResumeProgressEntry,
  THEMES,
  UserPlaylist,
  applyGlassCustomizationToDocument,
  applyThemeToDocument,
  blockArtist,
  blockTrackId,
  buildPersonalMixes,
  buildTasteDailyMixes,
  clearListeningHistory,
  clearResumePosition,
  computeSoundCapsule,
  formatStorageBytes,
  getFollowedArtists,
  getTopListenedArtists,
  getStoredAccent,
  isArtistFollowed,
  toggleFollowArtist,
  listContinueListening,
  loadDownloadedTracks,
  loadLikedTracks,
  loadListeningHistory,
  loadPlayCounts,
  loadPlayerCustomization,
  loadPlaylists,
  loadStoredTheme,
  mergePlaylists,
  mergeUniqueTracks,
  normalizeCustomization,
  renamePlaylist,
  restoreBackupProgressAndHistory,
  saveDownloadedTracks,
  saveLikedTracks,
  savePlayerCustomization,
  savePlaylists,
  saveStoredTheme,
  setStoredAccent,
} from './services/libraryStore';
import {
  applyDynamicPaletteToDocument,
  applyThemeToDocument as applySoftThemeToDocument,
  extractArtworkPalette,
  loadStoredTheme as loadSoftStoredTheme,
} from './services/dynamicColorExtractor';
import {
  AppUpdateCheckResult,
  CURRENT_APP_VERSION,
  OFFICIAL_GITHUB_REPO,
  WindowsUpdateInstallProgress,
  canUseNativeWindowsUpdater,
  checkAppUpdate,
  installWindowsUpdateInApp,
} from './services/appUpdateService';
import { BUILTIN_EQ_PROFILES, webAudioEqualizer } from './services/webAudioEqualizer';
import { TrackArtwork } from './components/TrackArtwork';
import { HomeView } from './components/HomeView';
import { DiscoveredLocalFolder, LibraryView } from './components/LibraryView';
import { SearchView } from './components/SearchView';
import { DesktopNavSidebar } from './components/DesktopNavSidebar';
import { DesktopTopHeader } from './components/DesktopTopHeader';
import { DirectSponsorBanner } from './components/DirectSponsorBanner';
import type { SearchMode } from './components/SearchModeToggle';
import type { SpotifyMode, TrackWithSource } from './components/SpotifySuggestionsSection';
import {
  fetchSuggestionsWithSpotify,
  searchTracksWithMode,
} from './components/searchSuggestionsClient';
import type { RestoreMode } from './components/SettingsModal';
import type { RadioTunerMode } from './services/libraryStore';
import {
  apiUrl,
  getBasePathPrefix,
  isNativeAppShell,
  isWebPlayerAllowedForDevice,
  publicAssetUrl,
} from './services/apiBase';

type OverlayModalsModule = typeof import('./components/OverlayModals');
const loadOverlayModals = () => import('./components/OverlayModals');
function lazyOverlay<K extends keyof OverlayModalsModule>(key: K) {
  return lazy(async () => {
    const mod = await loadOverlayModals();
    return { default: mod[key] as OverlayModalsModule[K] };
  });
}

const WebsiteLandingPage = lazy(() =>
  import('./components/WebsiteLandingPage').then((m) => ({ default: m.WebsiteLandingPage }))
);
const NowPlayingModal = lazy(() =>
  import('./components/NowPlayingModal').then((m) => ({ default: m.NowPlayingModal }))
);
type SettingsModalExtraProps = {
  initialPage?:
    | 'appearance'
    | 'playback'
    | 'equalizer'
    | 'timers'
    | 'library'
    | 'updates'
    | 'tools';
  onOpenHandoff?: () => void;
  onOpenLocalMusic?: () => void;
  onOpenSoundCapsule?: () => void;
  onOpenWebsite?: () => void;
  downloadsDirectory?: string;
  offlineTrackCount?: number;
  offlineStorageBytes?: number;
  localTrackCount?: number;
  localFolderCount?: number;
  onClearCache?: () => void | Promise<void>;
  radioTuner?: RadioTunerMode;
  onSelectRadioTuner?: (tuner: RadioTunerMode) => void;
};

const SettingsModal = lazy(() =>
  import('./components/SettingsModal').then((m) => ({ default: m.SettingsModal }))
) as unknown as React.ComponentType<
  React.ComponentProps<typeof import('./components/SettingsModal').SettingsModal> &
    SettingsModalExtraProps
>;
const PlaylistPickerModal = lazy(() =>
  import('./components/PlaylistPickerModal').then((m) => ({ default: m.PlaylistPickerModal }))
);
const PlaylistRenameModal = lazy(() =>
  import('./components/PlaylistRenameModal').then((m) => ({ default: m.PlaylistRenameModal }))
);

const ArtistAlbumModal = lazyOverlay('ArtistAlbumModal');
const CommunityModal = lazyOverlay('CommunityModal');
const CreatePlaylistModal = lazyOverlay('CreatePlaylistModal');
const EqualizerModal = lazyOverlay('EqualizerModal');
const ImportPlaylistModal = lazyOverlay('ImportPlaylistModal');
const InstallShortcutModal = lazyOverlay('InstallShortcutModal');
const ListeningHistoryModal = lazyOverlay('ListeningHistoryModal');
const ProfileSettingsModal = lazyOverlay('ProfileSettingsModal');
const SleepTimerModal = lazyOverlay('SleepTimerModal');
const SoundCapsuleModal = lazyOverlay('SoundCapsuleModal');
const ThemeStudioModal = lazyOverlay('ThemeStudioModal');
const TrackOptionsModal = lazyOverlay('TrackOptionsModal');
const UpNextQueueModal = lazyOverlay('UpNextQueueModal');
const WifiHandoffModal = lazyOverlay('WifiHandoffModal');

const WEBSITE_PATHS = new Set(['/', '/welcome', '/download', '/downloads', '/site']);
const PLAYER_PATHS = new Set(['/player', '/app', '/listen']);
const isWebsiteLocation = (): boolean => {
  if (typeof window === 'undefined') return false;
  const basePrefix = getBasePathPrefix().toLowerCase();
  let rawPath = window.location.pathname.replace(/\/+$/, '').toLowerCase();
  if (basePrefix && rawPath.startsWith(basePrefix)) {
    rawPath = rawPath.slice(basePrefix.length) || '/';
  }
  const hash = window.location.hash.toLowerCase();

  // Only Mac & iPhone/iPad web users (or native app shells) can enter the Web Player
  if (!isWebPlayerAllowedForDevice()) {
    return true;
  }

  if (PLAYER_PATHS.has(rawPath) || hash === '#/player' || hash === '#/app') {
    return false;
  }
  if (WEBSITE_PATHS.has(rawPath) && rawPath !== '/') {
    return true;
  }
  if (hash === '#/welcome' || hash === '#/download') {
    return true;
  }
  const isNativeOrStandalone =
    isNativeAppShell() ||
    window.matchMedia?.('(display-mode: standalone)')?.matches ||
    (window.navigator as any)?.standalone === true ||
    window.location.search.includes('source=pwa');
  if (isNativeOrStandalone) {
    return false;
  }
  return true;
};

type NavTab = 'home' | 'search' | 'library';

function RouteLoadingFallback() {
  return (
    <div className="min-h-screen w-screen bg-[var(--fm-bg)] flex items-center justify-center">
      <Loader2 className="w-6 h-6 animate-spin text-[var(--fm-text-muted)]" />
    </div>
  );
}

function ModalLoadingFallback() {
  return (
    <div className="fixed inset-0 z-50 bg-black/35 backdrop-blur-xs flex items-center justify-center pointer-events-none">
      <Loader2 className="w-6 h-6 animate-spin text-white/75" />
    </div>
  );
}

function MiniPlayerProgressBar() {
  const [progress, setProgress] = useState<{ currentTime: number; duration: number }>(() => {
    const s = inAppPlayer.getState();
    return { currentTime: s.currentTime, duration: s.duration };
  });

  useEffect(() => {
    return inAppPlayer.subscribeProgress((currentTime, duration) => {
      setProgress({ currentTime, duration });
    });
  }, []);

  const pct =
    progress.duration > 0
      ? Math.max(0, Math.min(100, (progress.currentTime / progress.duration) * 100))
      : 0;

  return (
    <div className="h-[2px] w-full bg-[var(--fm-text)]/12">
      <div
        className="h-full bg-[var(--fm-accent)] transition-[width] duration-200"
        style={{ width: `${pct}%` }}
      />
    </div>
  );
}

export function App() {
  const isElectron =
    typeof window !== 'undefined' && Boolean((window as any)?.fmDesktop?.isElectron);
  const hasNativeTitleBar =
    typeof window !== 'undefined' && Boolean((window as any)?.fmDesktop?.hasNativeTitleBar);

  const [playerState, setPlayerState] = useState<InAppPlayerState>(() => inAppPlayer.getState());
  const [sessionState] = useState<VisitorSessionState>(() =>
    musicNetworkClient.getVisitorSession()
  );

  const [customization, setCustomization] = useState<PlayerCustomization>(() =>
    loadPlayerCustomization()
  );
  const [currentTab, setCurrentTab] = useState<NavTab>(() => loadPlayerCustomization().startupTab);
  const [themeId, setThemeId] = useState<BaseThemeId>(() => loadStoredTheme());
  const [accentConfig, setAccentConfig] = useState<AccentConfig>(() => getStoredAccent());
  const [lyricsShortcutTick, setLyricsShortcutTick] = useState(0);
  const [searchFocusTick, setSearchFocusTick] = useState(0);

  const [likedTracks, setLikedTracks] = useState<Track[]>(() => loadLikedTracks());
  const [playlists, setPlaylists] = useState<UserPlaylist[]>(() => loadPlaylists());
  const [downloadedTracks, setDownloadedTracks] = useState<Track[]>(() =>
    loadDownloadedTracks([])
  );
  const [offlineSummary, setOfflineSummary] = useState<{
    totalBytes: number;
    sizesById: Record<string, number>;
    orphanedCount: number;
    orphanedBytes: number;
  }>({ totalBytes: 0, sizesById: {}, orphanedCount: 0, orphanedBytes: 0 });
  const isLocalBackendHost = useMemo(() => {
    if (typeof window === 'undefined') return false;
    const host = window.location.hostname.toLowerCase();
    return isNativeAppShell() || host === '127.0.0.1' || host === 'localhost';
  }, []);

  const [downloadsDirectory, setDownloadsDirectory] = useState<string>(() =>
    typeof window !== 'undefined' &&
    !(isNativeAppShell() || ['127.0.0.1', 'localhost'].includes(window.location.hostname.toLowerCase()))
      ? 'Offline Browser Storage'
      : 'Music\\FM Music'
  );
  const [localTracks, setLocalTracks] = useState<Track[]>([]);
  const [discoveredLocalFolders, setDiscoveredLocalFolders] = useState<DiscoveredLocalFolder[]>([]);
  const [selectedLocalFolders, setSelectedLocalFolders] = useState<string[]>([]);
  const [isScanningLocal, setIsScanningLocal] = useState(false);
  const [localScanError, setLocalScanError] = useState<string | null>(null);
  const [openLocalTrigger, setOpenLocalTrigger] = useState(0);
  const [listeningHistory, setListeningHistory] = useState<Track[]>(() => loadListeningHistory());
  const [playCounts, setPlayCounts] = useState<Record<string, number>>(() => loadPlayCounts());
  const [continueListening, setContinueListening] = useState<ResumeProgressEntry[]>(() =>
    listContinueListening()
  );

  // Home live discovery, mood & Search state (zero hardcoded defaults)
  const [homeDiscoveryTracks, setHomeDiscoveryTracks] = useState<Track[]>([]);
  const [isLoadingHomeDiscovery, setIsLoadingHomeDiscovery] = useState(true);
  const [regionalCharts, setRegionalCharts] = useState<Track[]>([]);
  const [isLoadingCharts, setIsLoadingCharts] = useState(false);
  const [selectedMood, setSelectedMood] = useState<string | null>(null);
  const [moodTracks, setMoodTracks] = useState<Track[]>([]);
  const [isLoadingMood, setIsLoadingMood] = useState(false);

  const [searchQuery, setSearchQuery] = useState('');
  const [searchMode, setSearchMode] = useState<SearchMode>('songs');
  const [searchResults, setSearchResults] = useState<Track[]>([]);
  const [isSearching, setIsSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const immediateSearchRef = useRef(false);

  // Desktop auto-hiding left sidebar state (default collapsed/auto-hide)
  const [isSidebarOpen, setIsSidebarOpen] = useState(false);
  const [isSidebarPinned, setIsSidebarPinned] = useState(false);

  // Spotify / optimized suggestions state
  const [spotifyBundle, setSpotifyBundle] = useState<{
    tracks: TrackWithSource[];
    spotifyConfigured: boolean;
    spotifyMode: SpotifyMode;
    spotifyPlaylist?: string;
    hasLoaded: boolean;
  }>({
    tracks: [],
    spotifyConfigured: false,
    spotifyMode: 'none',
    hasLoaded: false,
  });
  const [isLoadingSpotify, setIsLoadingSpotify] = useState(false);
  const spotifyLoadedKeyRef = useRef('');

  // Modals / Sheets
  const [showNowPlaying, setShowNowPlaying] = useState(false);
  const [showQueue, setShowQueue] = useState(false);
  const [showHistory, setShowHistory] = useState(false);
  const [showCommunity, setShowCommunity] = useState(false);
  const [showProfile, setShowProfile] = useState(false);
  const [showEqualizer, setShowEqualizer] = useState(false);
  const [showThemeStudio, setShowThemeStudio] = useState(false);
  const [showSleepTimer, setShowSleepTimer] = useState(false);
  const [showCreatePlaylist, setShowCreatePlaylist] = useState(false);
  const [showImportPlaylist, setShowImportPlaylist] = useState(false);
  const [showBackupSettings, setShowBackupSettings] = useState(false);
  const [showSoundCapsule, setShowSoundCapsule] = useState(false);
  const [showHandoff, setShowHandoff] = useState(false);
  const [showInstallShortcut, setShowInstallShortcut] = useState(false);
  const [deferredInstallPrompt, setDeferredInstallPrompt] = useState<any>(null);
  const [isInstalledPwa, setIsInstalledPwa] = useState<boolean>(() => {
    if (typeof window === 'undefined') return false;
    return (
      window.matchMedia?.('(display-mode: standalone)')?.matches ||
      (window.navigator as any)?.standalone === true
    );
  });
  const [isWebsiteRoute, setIsWebsiteRoute] = useState<boolean>(() => isWebsiteLocation());
  const [showDiagnostics, setShowDiagnostics] = useState(false);

  const [optionsTrack, setOptionsTrack] = useState<Track | null>(null);
  const [playlistPickerTrack, setPlaylistPickerTrack] = useState<Track | null>(null);
  const [renameTarget, setRenameTarget] = useState<UserPlaylist | null>(null);
  const [browseTarget, setBrowseTarget] = useState<
    | { type: 'artist'; name: string; browseId?: string }
    | { type: 'album'; title: string; artist: string; browseId?: string }
    | null
  >(null);
  const [isDownloadingPlaylist, setIsDownloadingPlaylist] = useState(false);
  const [miniDragX, setMiniDragX] = useState(0);
  const miniSwipeRef = useRef<{ active: boolean; dragging: boolean; startX: number; startY: number; lastX: number }>({
    active: false,
    dragging: false,
    startX: 0,
    startY: 0,
    lastX: 0,
  });
  const didSwipeMiniRef = useRef(false);
  const miniSwipeTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const playerBootstrappedRef = useRef(false);
  const initialDownloadedTracksRef = useRef(downloadedTracks);
  const homeLoadedRef = useRef(false);
  const handoffUnsupportedRef = useRef(false);
  const lastUpdateCheckAtRef = useRef(0);
  const [toastMsg, setToastMsg] = useState<string | null>(null);

  // Updates
  const [updateResult, setUpdateResult] = useState<AppUpdateCheckResult | null>(null);
  const [updateError, setUpdateError] = useState<string | null>(null);
  const [isCheckingUpdate, setIsCheckingUpdate] = useState(false);
  const [updateInstallProgress, setUpdateInstallProgress] =
    useState<WindowsUpdateInstallProgress | null>(null);
  const [dismissedUpdateBanner, setDismissedUpdateBanner] = useState(false);
  const [dynamicAccentHex, setDynamicAccentHex] = useState<string | null>(null);

  const showToast = useCallback((msg: string) => {
    setToastMsg(msg);
  }, []);

  useEffect(() => {
    if (!toastMsg) return;
    const t = setTimeout(() => setToastMsg(null), 2600);
    return () => clearTimeout(t);
  }, [toastMsg]);

  useEffect(() => {
    return () => {
      if (miniSwipeTimerRef.current) {
        clearTimeout(miniSwipeTimerRef.current);
      }
    };
  }, []);

  const applyLocalScanPayload = useCallback((data: any) => {
    if (Array.isArray(data?.selectedFolders)) setSelectedLocalFolders(data.selectedFolders);
    if (Array.isArray(data?.discoveredFolders)) setDiscoveredLocalFolders(data.discoveredFolders);
    if (Array.isArray(data?.tracks)) setLocalTracks(data.tracks);
  }, []);

  const refreshLocalSongs = useCallback(async () => {
    setIsScanningLocal(true);
    setLocalScanError(null);
    try {
      const res = await fetch('/api/local-songs/scan', { signal: AbortSignal.timeout(10000) });
      if (res.ok) {
        applyLocalScanPayload(await res.json());
      }
    } catch {
      // Ignore if backend unavailable
    } finally {
      setIsScanningLocal(false);
    }
  }, [applyLocalScanPayload]);

  const refreshOfflineStorageSummary = useCallback(
    async (tracksSnapshot: Track[]) => {
      try {
        const activeIds = new Set(tracksSnapshot.map((t) => t.id));
        const idbSummary = await getOfflineAudioStorageSummary();
        let orphanedCount = 0;
        let orphanedBytes = 0;
        for (const id of idbSummary.trackIds) {
          if (!activeIds.has(id)) {
            orphanedCount += 1;
            orphanedBytes += idbSummary.sizesById[id] || 0;
          }
        }

        if (isLocalBackendHost) {
          let localBytes = 0;
          try {
            const res = await fetch(apiUrl('/api/downloads/info'), {
              signal: AbortSignal.timeout(4000),
            });
            if (res.ok) {
              const info = await res.json();
              localBytes = Number(info?.totalBytes || 0) || 0;
            }
          } catch {
            // ignore offline info error
          }
          setOfflineSummary({
            totalBytes: localBytes + idbSummary.totalBytes,
            sizesById: idbSummary.sizesById,
            orphanedCount,
            orphanedBytes,
          });
          return;
        }

        setOfflineSummary({
          totalBytes: idbSummary.totalBytes,
          sizesById: idbSummary.sizesById,
          orphanedCount,
          orphanedBytes,
        });
      } catch {
        // ignore storage inspection failure
      }
    },
    [isLocalBackendHost]
  );

  useEffect(() => {
    if (isWebsiteRoute || playerBootstrappedRef.current) return;
    playerBootstrappedRef.current = true;
    refreshLocalSongs();
    if (isLocalBackendHost) {
      fetch(apiUrl('/api/downloads/list'), { signal: AbortSignal.timeout(6000) })
        .then(async (res) => {
          if (!res.ok) return;
          const data = await res.json();
          if (typeof data?.directory === 'string' && data.directory) {
            setDownloadsDirectory(data.directory);
          }
          if (Array.isArray(data?.tracks)) {
            setDownloadedTracks(data.tracks);
            saveDownloadedTracks(data.tracks);
            void refreshOfflineStorageSummary(data.tracks);
            return;
          }
          void refreshOfflineStorageSummary(initialDownloadedTracksRef.current);
        })
        .catch(() => {
          void refreshOfflineStorageSummary(initialDownloadedTracksRef.current);
        });
    } else {
      void refreshOfflineStorageSummary(initialDownloadedTracksRef.current);
    }
  }, [isLocalBackendHost, isWebsiteRoute, refreshLocalSongs, refreshOfflineStorageSummary]);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    const onBeforeInstall = (e: Event) => {
      e.preventDefault();
      setDeferredInstallPrompt(e);
    };
    const onAppInstalled = () => {
      setDeferredInstallPrompt(null);
      setIsInstalledPwa(true);
    };
    window.addEventListener('beforeinstallprompt', onBeforeInstall);
    window.addEventListener('appinstalled', onAppInstalled);
    return () => {
      window.removeEventListener('beforeinstallprompt', onBeforeInstall);
      window.removeEventListener('appinstalled', onAppInstalled);
    };
  }, []);

  const handleTriggerNativeInstall = useCallback(async () => {
    if (!deferredInstallPrompt?.prompt) {
      setShowInstallShortcut(true);
      return;
    }
    try {
      await deferredInstallPrompt.prompt();
      const choice = await deferredInstallPrompt.userChoice;
      if (choice?.outcome === 'accepted') {
        setIsInstalledPwa(true);
        setDeferredInstallPrompt(null);
      }
    } catch {}
  }, [deferredInstallPrompt]);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    const basePrefix = getBasePathPrefix().toLowerCase();
    let rawPath = window.location.pathname.replace(/\/+$/, '').toLowerCase();
    if (basePrefix && rawPath.startsWith(basePrefix)) {
      rawPath = rawPath.slice(basePrefix.length) || '/';
    }
    const hash = window.location.hash.toLowerCase();
    if (
      (PLAYER_PATHS.has(rawPath) || hash.startsWith('#/player') || hash.startsWith('#/app')) &&
      !isWebPlayerAllowedForDevice()
    ) {
      try {
        window.history.replaceState({}, '', getBasePathPrefix() || '/');
      } catch {}
    }
    const onPopState = () => setIsWebsiteRoute(isWebsiteLocation());
    window.addEventListener('popstate', onPopState);
    window.addEventListener('hashchange', onPopState);
    return () => {
      window.removeEventListener('popstate', onPopState);
      window.removeEventListener('hashchange', onPopState);
    };
  }, []);

  const navigateToWebsite = useCallback((open: boolean) => {
    if (!open && !isWebPlayerAllowedForDevice()) {
      setToastMsg('Web Player is only available on Mac & iPhone/iPad. Download the native app below.');
      return;
    }
    if (typeof window !== 'undefined' && !window.location.protocol.startsWith('file')) {
      const basePrefix = getBasePathPrefix();
      const targetUrl = open ? (basePrefix || '/') : `${basePrefix}/player`;
      if (window.location.pathname !== targetUrl) {
        try {
          window.history.pushState({}, '', targetUrl);
        } catch {}
      }
      window.scrollTo({ top: 0, behavior: 'auto' });
    }
    setIsWebsiteRoute(open);
  }, []);

  // Subscribe to player engine + history
  useEffect(() => {
    const unsubPlayer = inAppPlayer.subscribe(setPlayerState);
    const unsubHist = inAppPlayer.onHistoryUpdated(() => {
      setListeningHistory(loadListeningHistory());
      setPlayCounts(loadPlayCounts());
    });
    const unsubResume = inAppPlayer.onResumeUpdated(() => {
      setContinueListening(listContinueListening());
    });
    return () => {
      unsubPlayer();
      unsubHist();
      unsubResume();
    };
  }, []);

  const shortcutActionRef = useRef<((key: string, shiftKey: boolean) => void) | null>(null);

  // Desktop keyboard shortcuts (active in player only so website scrolling stays natural)
  useEffect(() => {
    if (isWebsiteRoute) return;
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const isTyping =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable ||
          Boolean(target.closest?.('input, textarea, select, [contenteditable=""], [contenteditable="true"]')));
      if (isTyping) return;

      if ((e.ctrlKey || e.metaKey) && !e.altKey) {
        const keyLower = e.key.toLowerCase();
        if (keyLower === 'f' || keyLower === 'k') {
          e.preventDefault();
          setCurrentTab('search');
          setSearchFocusTick((n) => n + 1);
          return;
        }
        if (e.code === 'ArrowRight') {
          e.preventDefault();
          inAppPlayer.next();
          return;
        }
        if (e.code === 'ArrowLeft') {
          e.preventDefault();
          inAppPlayer.prev();
          return;
        }
        if (keyLower === 'm') {
          e.preventDefault();
          inAppPlayer.toggleMute();
          return;
        }
      }

      if (e.ctrlKey || e.metaKey || e.altKey) {
        return;
      }

      const cur = inAppPlayer.getState();
      const lower = e.key.toLowerCase();
      if (e.code === 'Space') {
        if (target?.closest?.('button, a, [role="button"], summary')) {
          return;
        }
        e.preventDefault();
        if (!cur.isPlaying && cur.errorMessage && cur.errorMessage !== 'Tap Play to start audio.') {
          inAppPlayer.retryCurrentTrack();
        } else {
          inAppPlayer.togglePlayPause();
        }
      } else if (e.code === 'ArrowRight' && cur.currentTrack) {
        inAppPlayer.seekTo(cur.currentTime + 5, true);
      } else if (e.code === 'ArrowLeft' && cur.currentTrack) {
        inAppPlayer.seekTo(Math.max(0, cur.currentTime - 5), true);
      } else if (e.code === 'ArrowUp' && cur.currentTrack) {
        e.preventDefault();
        inAppPlayer.setVolume(Math.min(100, cur.volume + 5));
      } else if (e.code === 'ArrowDown' && cur.currentTrack) {
        e.preventDefault();
        inAppPlayer.setVolume(Math.max(0, cur.volume - 5));
      } else if (lower === 'm') {
        inAppPlayer.toggleMute();
      } else if (lower === 'n') {
        inAppPlayer.next();
      } else if (lower === 'p') {
        inAppPlayer.prev();
      } else if (lower === 's') {
        inAppPlayer.toggleShuffle();
      } else if (lower === 'r') {
        inAppPlayer.cycleRepeatMode();
      } else {
        shortcutActionRef.current?.(lower, e.shiftKey);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isWebsiteRoute]);

  useEffect(() => {
    if (!showDiagnostics) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        setShowDiagnostics(false);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [showDiagnostics]);

  // Apply base theme & soft customization variables
  useEffect(() => {
    applyThemeToDocument(themeId);
    applyGlassCustomizationToDocument(customization);
    applySoftThemeToDocument(loadSoftStoredTheme());
  }, [
    themeId,
    accentConfig,
    customization.dynamicColorEnabled,
    customization.glassPreset,
    customization.glassBlurPx,
    customization.ambientOrbsEnabled,
  ]);

  // Dynamic Artwork Palette Extraction
  useEffect(() => {
    const theme = THEMES.find((t) => t.id === themeId) || THEMES[0];
    const activeThumb = playerState.currentTrack?.thumbnail;
    if (!customization.dynamicColorEnabled || !activeThumb) {
      setDynamicAccentHex(null);
      return;
    }

    let cancelled = false;
    extractArtworkPalette(activeThumb, theme.isLight).then((pal) => {
      if (cancelled || !pal) return;
      applyDynamicPaletteToDocument(pal);
      setDynamicAccentHex(pal.accentHex);
    });

    return () => {
      cancelled = true;
    };
  }, [themeId, accentConfig, customization.dynamicColorEnabled, playerState.currentTrack?.thumbnail]);

  // Keep player favorite weights synced
  useEffect(() => {
    inAppPlayer.setFavoriteTrackIds(new Set(likedTracks.map((t) => t.id)));
  }, [likedTracks]);

  // Live Home & Discovery feed on player mount
  useEffect(() => {
    if (isWebsiteRoute || homeLoadedRef.current) return;
    let cancelled = false;
    setIsLoadingHomeDiscovery(true);
    musicNetworkClient
      .searchOnlineTracks('trending music hits')
      .then((tracks) => {
        if (cancelled) return;
        const clean = tracks.filter((t) => Boolean(t.youtubeId || t.fallbackAudio));
        homeLoadedRef.current = true;
        setHomeDiscoveryTracks(clean);
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setIsLoadingHomeDiscovery(false);
      });
    return () => {
      cancelled = true;
    };
  }, [isWebsiteRoute]);

  // Live Regional Charts fetch when region selector changes
  useEffect(() => {
    if (isWebsiteRoute) return;
    let cancelled = false;
    setIsLoadingCharts(true);
    musicNetworkClient
      .fetchRegionalCharts(customization.chartsRegion)
      .then((res) => {
        if (!cancelled) {
          setRegionalCharts(res.tracks || []);
        }
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setIsLoadingCharts(false);
      });
    return () => {
      cancelled = true;
    };
  }, [isWebsiteRoute, customization.chartsRegion]);

  // Publish playback state + listen for incoming Wi-Fi Handoff commands from phone
  const lastHandoffSeqRef = useRef(0);
  useEffect(() => {
    if (isWebsiteRoute || handoffUnsupportedRef.current) return;
    const syncState = () => {
      if (handoffUnsupportedRef.current) return;
      fetch('/api/handoff/state', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          track: playerState.currentTrack,
          queue: playerState.queue,
          positionSec: Math.round(playerState.currentTime),
          isPlaying: playerState.isPlaying,
          playlists,
        }),
      })
        .then((r) => {
          if (r.status === 404 || r.status === 501) {
            handoffUnsupportedRef.current = true;
          }
        })
        .catch(() => {});
    };
    const t = setTimeout(syncState, 500);
    return () => clearTimeout(t);
  }, [isWebsiteRoute, playerState.currentTrack, playerState.queue, playerState.isPlaying, playlists]);

  useEffect(() => {
    if (isWebsiteRoute || handoffUnsupportedRef.current) return;
    let cancelled = false;
    let timerId: ReturnType<typeof setTimeout> | null = null;

    const scheduleNext = (delayMs: number) => {
      if (cancelled || handoffUnsupportedRef.current) return;
      if (timerId) clearTimeout(timerId);
      timerId = setTimeout(pollOnce, delayMs);
    };

    const pollOnce = async () => {
      if (cancelled || handoffUnsupportedRef.current) return;
      if (typeof document !== 'undefined' && document.hidden) {
        scheduleNext(8000);
        return;
      }
      try {
        const res = await fetch(`/api/handoff/poll?after=${lastHandoffSeqRef.current}`, {
          signal: AbortSignal.timeout(2500),
        });
        if (res.status === 404 || res.status === 501) {
          handoffUnsupportedRef.current = true;
          return;
        }
        if (res.ok) {
          const data = await res.json();
          if (data && Array.isArray(data.commands) && data.commands.length > 0) {
            for (const cmd of data.commands) {
              if (typeof cmd.seq === 'number' && cmd.seq > lastHandoffSeqRef.current) {
                lastHandoffSeqRef.current = cmd.seq;
              }
              if (cmd.kind === 'play' && cmd.track) {
                const incomingQ =
                  Array.isArray(cmd.queue) && cmd.queue.length > 0 ? cmd.queue : [cmd.track];
                inAppPlayer.playTrack(cmd.track, incomingQ, false, Number(cmd.positionSec) || 0);
                showToast(`Playing handoff from ${cmd.sourceDevice || 'Phone'}`);
              } else if (cmd.kind === 'playlists' && Array.isArray(cmd.playlists)) {
                setPlaylists((prev) => {
                  const merged = mergePlaylists(prev, cmd.playlists);
                  savePlaylists(merged);
                  return merged;
                });
                showToast(`Synced playlists from ${cmd.sourceDevice || 'Phone'}`);
              }
            }
          }
        }
      } catch {
        // Ignore transient poll errors
      }
      scheduleNext(2600);
    };

    const onVisibilityChange = () => {
      if (!document.hidden && !cancelled && !handoffUnsupportedRef.current) {
        scheduleNext(150);
      }
    };
    document.addEventListener('visibilitychange', onVisibilityChange);
    scheduleNext(2600);

    return () => {
      cancelled = true;
      if (timerId) clearTimeout(timerId);
      document.removeEventListener('visibilitychange', onVisibilityChange);
    };
  }, [isWebsiteRoute, showToast]);

  // Silent background check directly against latest release
  useEffect(() => {
    if (isWebsiteRoute || lastUpdateCheckAtRef.current > 0) return;
    let mounted = true;
    lastUpdateCheckAtRef.current = Date.now();
    checkAppUpdate(OFFICIAL_GITHUB_REPO, CURRENT_APP_VERSION)
      .then((res) => {
        if (mounted) setUpdateResult(res);
      })
      .catch(() => {});
    return () => {
      mounted = false;
    };
  }, [isWebsiteRoute]);

  const handleCheckUpdates = useCallback((repoOverride?: string) => {
    const target = repoOverride || OFFICIAL_GITHUB_REPO;
    lastUpdateCheckAtRef.current = Date.now();
    setIsCheckingUpdate(true);
    setUpdateError(null);
    checkAppUpdate(target, CURRENT_APP_VERSION)
      .then((res) => setUpdateResult(res))
      .catch((e) => setUpdateError(e instanceof Error ? e.message : 'Update check failed'))
      .finally(() => setIsCheckingUpdate(false));
  }, []);

  // Refresh latest version when Profile & Updates opens (throttled to 60s)
  useEffect(() => {
    if (
      showProfile &&
      !isCheckingUpdate &&
      Date.now() - lastUpdateCheckAtRef.current > 60_000
    ) {
      handleCheckUpdates();
    }
  }, [showProfile, isCheckingUpdate, handleCheckUpdates]);

  // Home Mood filter live InnerTube fetch
  useEffect(() => {
    if (isWebsiteRoute || !selectedMood) {
      setMoodTracks([]);
      setIsLoadingMood(false);
      return;
    }

    let cancelled = false;
    setIsLoadingMood(true);
    const moodQueryMap: Record<string, string> = {
      Podcasts: 'trending music podcast conversation',
      'Feel good': 'feel good upbeat pop hits',
      Relax: 'chill relax acoustic lofi',
      Romance: 'romantic Hindi melodies',
      Energize: 'workout high energy hits',
      Commute: 'drive commute playlist mix',
      Gaming: 'gaming electronic phonk bass',
      Party: 'party dance club anthems',
    };
    const q = moodQueryMap[selectedMood] || `${selectedMood} music`;
    setMoodTracks([]);

    musicNetworkClient
      .searchOnlineTracks(q)
      .then((remote) => {
        if (!cancelled && remote.length > 0) {
          setMoodTracks(remote);
        }
      })
      .catch(() => {})
      .finally(() => {
        if (!cancelled) setIsLoadingMood(false);
      });

    return () => {
      cancelled = true;
    };
  }, [isWebsiteRoute, selectedMood]);

  // Sync empty search view with home discovery without disturbing active queries
  useEffect(() => {
    if (!searchQuery.trim()) {
      setSearchResults(homeDiscoveryTracks);
      setIsSearching(false);
      setSearchError(null);
    }
  }, [searchQuery, homeDiscoveryTracks]);

  // Search query live InnerTube / YouTube fetch respecting active SearchMode
  useEffect(() => {
    if (isWebsiteRoute) return;
    const trimmed = searchQuery.trim();
    if (!trimmed) return;

    let cancelled = false;
    setIsSearching(true);
    setSearchError(null);
    setSearchResults([]);

    const delayMs = immediateSearchRef.current ? 0 : 320;
    immediateSearchRef.current = false;

    const timer = setTimeout(() => {
      searchTracksWithMode(trimmed, searchMode)
        .then((remote) => {
          if (!cancelled) {
            setSearchResults(remote);
          }
        })
        .catch((err) => {
          if (!cancelled) {
            setSearchError(err instanceof Error ? err.message : 'Unable to fetch results.');
          }
        })
        .finally(() => {
          if (!cancelled) setIsSearching(false);
        });
    }, delayMs);

    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [isWebsiteRoute, searchQuery, searchMode]);

  const handleSearchModeChange = useCallback((nextMode: SearchMode) => {
    setSearchMode((prev) => {
      if (prev === nextMode) return prev;
      immediateSearchRef.current = true;
      return nextMode;
    });
  }, []);

  const loadSpotifySuggestions = useCallback(
    async (force = false) => {
      if (isWebsiteRoute) return;
      const seedTrack = playerState.currentTrack;
      const key = seedTrack?.id || 'home_discovery';
      if (!force && spotifyLoadedKeyRef.current === key) return;
      spotifyLoadedKeyRef.current = key;

      setIsLoadingSpotify(true);
      try {
        const bundle = await fetchSuggestionsWithSpotify({
          videoId: seedTrack?.youtubeId || undefined,
          q: seedTrack ? `${seedTrack.artist} ${seedTrack.title}`.trim() : 'trending music',
          artist: seedTrack?.artist,
          title: seedTrack?.title,
          vibe: seedTrack?.vibe,
          source: 'spotify',
          limit: 12,
        });
        const displayTracks =
          bundle.spotifyTracks.length > 0 ? bundle.spotifyTracks : bundle.tracks;
        setSpotifyBundle({
          tracks: displayTracks,
          spotifyConfigured: bundle.spotifyConfigured,
          spotifyMode: bundle.spotifyTracks.length > 0 ? bundle.spotifyMode : 'none',
          spotifyPlaylist: bundle.spotifyPlaylist,
          hasLoaded: true,
        });
      } catch {
        setSpotifyBundle((prev) => ({ ...prev, hasLoaded: true }));
      } finally {
        setIsLoadingSpotify(false);
      }
    },
    [isWebsiteRoute, playerState.currentTrack]
  );

  useEffect(() => {
    if (isWebsiteRoute) return;
    const t = setTimeout(() => {
      void loadSpotifySuggestions(false);
    }, 350);
    return () => clearTimeout(t);
  }, [isWebsiteRoute, playerState.currentTrack?.id, loadSpotifySuggestions]);

  const favoriteIds = useMemo(() => new Set(likedTracks.map((t) => t.id)), [likedTracks]);
  const downloadedIds = useMemo(
    () => new Set(downloadedTracks.map((t) => t.id)),
    [downloadedTracks]
  );

  const allKnownTracks = useMemo(() => {
    const map = new Map<string, Track>();
    const allPlaylistTracks = playlists.flatMap((p) => p.tracks);
    for (const t of [
      ...listeningHistory,
      ...likedTracks,
      ...downloadedTracks,
      ...localTracks,
      ...allPlaylistTracks,
    ]) {
      if (!map.has(t.id)) map.set(t.id, t);
    }
    return Array.from(map.values());
  }, [downloadedTracks, likedTracks, listeningHistory, localTracks, playlists]);

  const handleToggleFavorite = useCallback((track: Track) => {
    setLikedTracks((prev) => {
      const exists = prev.some((t) => t.id === track.id);
      const next = exists ? prev.filter((t) => t.id !== track.id) : [track, ...prev];
      saveLikedTracks(next);
      return next;
    });
  }, []);

  const handleToggleDownload = useCallback(async (track: Track) => {
    const exists = downloadedIds.has(track.id);
    if (exists) {
      const remaining = downloadedTracks.filter((t) => t.id !== track.id);
      setDownloadedTracks(remaining);
      saveDownloadedTracks(remaining);
      await deleteOfflineAudioBlob(track.id);
      void refreshOfflineStorageSummary(remaining);
      if (isLocalBackendHost) {
        showToast('Removed from Music\\FM Music');
        fetch(apiUrl('/api/downloads/remove'), {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ trackId: track.id }),
        })
          .then(() => {
            void refreshOfflineStorageSummary(remaining);
          })
          .catch(() => {});
      } else {
        showToast('Removed from offline library');
      }
      return;
    }

    showToast(`Downloading "${track.title}"...`);
    if (isLocalBackendHost) {
      try {
        const res = await fetch(apiUrl('/api/downloads/save'), {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ track }),
        });
        if (res.ok) {
          const data = await res.json();
          if (typeof data?.directory === 'string' && data.directory) {
            setDownloadsDirectory(data.directory);
          }
          const savedTrack: Track = data?.track || track;
          const next = [savedTrack, ...downloadedTracks.filter((t) => t.id !== savedTrack.id)];
          setDownloadedTracks(next);
          saveDownloadedTracks(next);
          void refreshOfflineStorageSummary(next);
          showToast(`Saved in ${data?.directory || downloadsDirectory}`);
          return;
        }
        if (res.status !== 403 && res.status !== 404 && res.status !== 405 && res.status !== 501) {
          const errJson = await res.json().catch(() => null);
          showToast(errJson?.error || 'Could not download audio file');
          return;
        }
      } catch {
        // Fall through to browser offline download below
      }
    }

    const offlineResult = await downloadTrackOfflineInBrowser(track);
    if (offlineResult.ok) {
      const next = [track, ...downloadedTracks.filter((t) => t.id !== track.id)];
      setDownloadedTracks(next);
      saveDownloadedTracks(next);
      void refreshOfflineStorageSummary(next);
      showToast('Saved for offline playback');
    } else {
      showToast(offlineResult.error || 'Could not download ad-free audio');
    }
  }, [downloadedIds, downloadedTracks, downloadsDirectory, isLocalBackendHost, refreshOfflineStorageSummary, showToast]);

  const handleClearOrphanedOffline = useCallback(async () => {
    const { removedCount, freedBytes } = await clearOrphanedOfflineBlobs(downloadedIds);
    await refreshOfflineStorageSummary(downloadedTracks);
    if (removedCount > 0) {
      showToast(`Cleaned ${removedCount} orphaned ${removedCount === 1 ? 'file' : 'files'} (${formatStorageBytes(freedBytes)})`);
    } else {
      showToast('Offline cache is already clean');
    }
  }, [downloadedIds, downloadedTracks, refreshOfflineStorageSummary, showToast]);

  const handleClearCache = useCallback(async () => {
    const { removedCount, freedBytes } = await clearOrphanedOfflineBlobs(downloadedIds);
    await refreshOfflineStorageSummary(downloadedTracks);
    if (typeof window !== 'undefined' && 'caches' in window) {
      try {
        const keys = await window.caches.keys();
        await Promise.all(
          keys
            .filter((k) => !k.startsWith('fm-music-shell-'))
            .map((k) => window.caches.delete(k))
        );
      } catch {
        // ignore cache API errors
      }
    }
    showToast(
      removedCount > 0
        ? `Cleared cache (${formatStorageBytes(freedBytes)} freed)`
        : 'Temporary cache cleared'
    );
  }, [downloadedIds, downloadedTracks, refreshOfflineStorageSummary, showToast]);

  const handleExportOfflineTrack = useCallback(
    async (track: Track) => {
      const res = await exportOfflineAudioTrack(track);
      if (res.ok) {
        showToast(`Saved ${res.filename || 'audio file'}`);
      } else {
        showToast(res.error || 'Could not export audio file');
      }
    },
    [showToast]
  );

  const handleDownloadAllTracks = useCallback(async (tracks: Track[]) => {
    if (isDownloadingPlaylist) return;
    const missing = tracks.filter(
      (t) =>
        !downloadedIds.has(t.id) &&
        !t.id.startsWith('local_') &&
        !t.fallbackAudio?.startsWith('/api/local-audio')
    );
    if (missing.length === 0) {
      showToast('All songs are already downloaded');
      return;
    }
    setIsDownloadingPlaylist(true);
    let savedCount = 0;
    let latestDownloaded = downloadedTracks;
    try {
      for (const track of missing) {
        let trackSaved = false;
        if (isLocalBackendHost) {
          try {
            const res = await fetch(apiUrl('/api/downloads/save'), {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify({ track }),
            });
            if (res.ok) {
              const data = await res.json();
              const savedTrack: Track = data?.track || track;
              latestDownloaded = [savedTrack, ...latestDownloaded.filter((x) => x.id !== savedTrack.id)];
              setDownloadedTracks(latestDownloaded);
              saveDownloadedTracks(latestDownloaded);
              trackSaved = true;
            }
          } catch {
            // Fall through to browser offline download
          }
        }
        if (!trackSaved) {
          const offlineRes = await downloadTrackOfflineInBrowser(track);
          if (offlineRes.ok) {
            latestDownloaded = [track, ...latestDownloaded.filter((x) => x.id !== track.id)];
            setDownloadedTracks(latestDownloaded);
            saveDownloadedTracks(latestDownloaded);
            trackSaved = true;
          }
        }
        if (trackSaved) {
          savedCount++;
        }
      }
      void refreshOfflineStorageSummary(latestDownloaded);
      showToast(
        savedCount > 0
          ? `Downloaded ${savedCount} of ${missing.length} songs`
          : 'Unable to download playlist tracks'
      );
    } finally {
      setIsDownloadingPlaylist(false);
    }
  }, [downloadedIds, downloadedTracks, isDownloadingPlaylist, isLocalBackendHost, refreshOfflineStorageSummary, showToast]);

  const updateLocalFoldersOnServer = useCallback(async (body: Record<string, any>) => {
    setIsScanningLocal(true);
    setLocalScanError(null);
    try {
      const res = await fetch('/api/local-songs/folders', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
      const data = await res.json();
      if (!res.ok) {
        setLocalScanError(data?.error || 'Could not update folder filter');
        return;
      }
      applyLocalScanPayload(data);
    } catch {
      setLocalScanError('Could not scan device folders');
    } finally {
      setIsScanningLocal(false);
    }
  }, [applyLocalScanPayload]);

  const handleAddLocalFolderNative = useCallback(async () => {
    setIsScanningLocal(true);
    setLocalScanError(null);
    try {
      const res = await fetch('/api/local-songs/pick-folder', { method: 'POST' });
      const data = await res.json();
      if (res.ok && !data?.cancelled && data?.addedFolder) {
        applyLocalScanPayload(data);
        showToast(`Added folder: ${data.addedFolder}`);
      } else if (!res.ok) {
        setLocalScanError(data?.error || 'Use Enter Path to add a folder');
      }
    } catch {
      setLocalScanError('Folder picker failed; use Enter Path instead');
    } finally {
      setIsScanningLocal(false);
    }
  }, [applyLocalScanPayload, showToast]);

  const handleStartRadio = useCallback(async (seedTrack?: Track) => {
    const seed = seedTrack || inAppPlayer.getState().currentTrack;
    if (!seed) return;
    showToast(`Starting radio based on "${seed.title}"...`);
    const count = await inAppPlayer.startRadio(seed);
    showToast(count > 0 ? `Radio ready • ${count} related songs queued` : 'Could not load related songs');
  }, [showToast]);

  const handleCreatePlaylist = useCallback((name: string, initialTrack?: Track) => {
    const now = Date.now();
    const pl: UserPlaylist = {
      id: `pl_${now}_${Math.random().toString(36).slice(2, 6)}`,
      name,
      createdAt: now,
      updatedAt: now,
      tracks: initialTrack ? [initialTrack] : [],
    };
    setPlaylists((prev) => {
      const next = [pl, ...prev];
      savePlaylists(next);
      return next;
    });
    showToast(`Created "${name}"`);
  }, [showToast]);

  const handleImportPlaylistComplete = useCallback((
    playlistName: string,
    importedTracks: Track[],
    sourcePlatform: string
  ) => {
    const now = Date.now();
    const pl: UserPlaylist = {
      id: `pl_${now}_${Math.random().toString(36).slice(2, 6)}`,
      name: playlistName,
      createdAt: now,
      updatedAt: now,
      tracks: importedTracks,
    };
    setPlaylists((prev) => {
      const next = [pl, ...prev];
      savePlaylists(next);
      return next;
    });
    setCurrentTab('library');
    showToast(`Imported "${playlistName}" (${importedTracks.length} from ${sourcePlatform})`);
  }, [showToast]);

  const handleInstallWindowsUpdate = useCallback((downloadUrl: string, version: string) => {
    installWindowsUpdateInApp(downloadUrl, version, setUpdateInstallProgress).catch((e) => {
      showToast(e instanceof Error ? e.message : 'Update installation failed');
    });
  }, [showToast]);

  const handleToggleTrackInPlaylist = useCallback((playlistId: string, track: Track) => {
    setPlaylists((prev) => {
      const next = prev.map((pl) => {
        if (pl.id !== playlistId) return pl;
        const exists = pl.tracks.some((t) => t.id === track.id);
        return {
          ...pl,
          updatedAt: Date.now(),
          tracks: exists ? pl.tracks.filter((t) => t.id !== track.id) : [...pl.tracks, track],
        };
      });
      savePlaylists(next);
      return next;
    });
  }, []);

  const handleUpdateCustomization = useCallback((patch: Partial<PlayerCustomization>) => {
    setCustomization((prev) => {
      const next = { ...prev, ...patch };
      savePlayerCustomization(next);
      if (patch.equalizer) {
        inAppPlayer.setEqualizerConfig(patch.equalizer);
      }
      if (typeof patch.playbackRate === 'number') {
        inAppPlayer.setPlaybackRate(patch.playbackRate);
      }
      if (typeof patch.crossfadeSeconds === 'number') {
        inAppPlayer.setCrossfadeSeconds(patch.crossfadeSeconds);
      }
      if (typeof patch.smartShuffleEnabled === 'boolean') {
        inAppPlayer.setSmartShufflePreferred(patch.smartShuffleEnabled);
      }
      if (typeof patch.loudnessNormalization === 'boolean') {
        inAppPlayer.setLoudnessNormalization(patch.loudnessNormalization);
      }
      if (typeof patch.adFreeOnly === 'boolean') {
        inAppPlayer.setAdFreeOnly(patch.adFreeOnly);
      }
      return next;
    });
  }, []);

  const handleShareTrack = useCallback(async (track: Track) => {
    const extTrack = track as Track & { source?: string };
    const isLocalTrack =
      extTrack.source === 'local_device' ||
      track.id.startsWith('local_') ||
      track.id.startsWith('uploaded_') ||
      (!track.youtubeId && Boolean(track.fallbackAudio?.startsWith('/api/local-audio')));
    const vid = isLocalTrack ? '' : (track.youtubeId || track.id);
    const url = vid ? `https://music.youtube.com/watch?v=${vid}` : '';
    const text = isLocalTrack
      ? `Listening to "${track.title}" by ${track.artist} (Local Audio) on FM Music`
      : `Listening to "${track.title}" by ${track.artist} on FM Music${url ? `\n${url}` : ''}`;
    try {
      if (navigator.clipboard) {
        await navigator.clipboard.writeText(text);
        showToast(isLocalTrack ? 'Track details copied to clipboard' : 'Track link copied to clipboard');
      }
    } catch {
      showToast(track.title);
    }
  }, [showToast]);

  const handleOpenExternal = useCallback((url: string) => {
    if (!url) return;
    const desktop = (window as any)?.fmDesktop;
    if (desktop?.openExternal) {
      desktop.openExternal(url);
    } else {
      window.open(url, '_blank', 'noopener,noreferrer');
    }
  }, []);

  const handleSelectTheme = useCallback((id: BaseThemeId) => {
    setThemeId(id);
    saveStoredTheme(id);
  }, []);

  const handlePlayTrack = useCallback((track: Track, queue?: Track[]) => {
    inAppPlayer.playTrack(track, queue);
  }, []);

  const handleEnqueueTrack = useCallback((track: Track) => {
    inAppPlayer.enqueueTrack(track);
  }, []);

  const handleResumeTrack = useCallback((entry: ResumeProgressEntry) => {
    inAppPlayer.playTrack(entry.track, [entry.track], false, entry.positionSec);
  }, []);

  const handleDismissContinue = useCallback((trackId: string) => {
    clearResumePosition(trackId);
    setContinueListening(listContinueListening());
  }, []);

  const handleSaveQueueAsPlaylist = useCallback(
    (queueTracks: Track[], name: string) => {
      const seen = new Set<string>();
      const uniqueTracks = queueTracks.filter((t) => {
        if (!t?.id || seen.has(t.id)) return false;
        seen.add(t.id);
        return true;
      });
      if (uniqueTracks.length === 0) return;
      const now = Date.now();
      const trimmed = name.trim() || 'Queue Mix';
      const pl: UserPlaylist = {
        id: `pl_${now}_${Math.random().toString(36).slice(2, 6)}`,
        name: trimmed,
        createdAt: now,
        updatedAt: now,
        tracks: uniqueTracks,
      };
      setPlaylists((prev) => {
        const next = [pl, ...prev];
        savePlaylists(next);
        return next;
      });
      showToast(`Saved "${trimmed}" (${uniqueTracks.length} ${uniqueTracks.length === 1 ? 'song' : 'songs'})`);
    },
    [showToast]
  );

  const handleClearHistory = useCallback(() => {
    clearListeningHistory();
    setListeningHistory([]);
    showToast('Listening history cleared');
  }, [showToast]);

  const handleTogglePlayOrRetry = useCallback(() => {
    const s = inAppPlayer.getState();
    if (!s.isPlaying && s.errorMessage && s.errorMessage !== 'Tap Play to start audio.') {
      inAppPlayer.retryCurrentTrack();
      return;
    }
    inAppPlayer.togglePlayPause();
  }, []);

  const handleShuffleMix = useCallback((pool: Track[]) => {
    const source = pool.length > 0 ? pool : homeDiscoveryTracks;
    const mix = [...source];
    for (let i = mix.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [mix[i], mix[j]] = [mix[j], mix[i]];
    }
    if (mix.length > 0) {
      inAppPlayer.setShuffleMode('smart');
      inAppPlayer.playTrack(mix[0], mix);
    } else {
      setCurrentTab('search');
      setSearchFocusTick((n) => n + 1);
    }
  }, [homeDiscoveryTracks]);

  const handleDeletePlaylist = useCallback((pl: UserPlaylist) => {
    setPlaylists((prev) => {
      const next = prev.filter((x) => x.id !== pl.id);
      savePlaylists(next);
      return next;
    });
    showToast(`Deleted "${pl.name}"`);
  }, [showToast]);

  const [followedArtists, setFollowedArtists] = useState<string[]>(() => getFollowedArtists());
  const [tasteRevision, setTasteRevision] = useState(0);
  useEffect(() => {
    const syncTaste = () => {
      setFollowedArtists(getFollowedArtists());
      setTasteRevision((n) => n + 1);
    };
    window.addEventListener('fm:taste-changed', syncTaste);
    return () => window.removeEventListener('fm:taste-changed', syncTaste);
  }, []);
  const personalMixes = useMemo(
    () => buildPersonalMixes(listeningHistory, playCounts, likedTracks),
    [likedTracks, listeningHistory, playCounts]
  );
  const dailyMixes = useMemo(
    () => buildTasteDailyMixes(listeningHistory, playCounts, likedTracks, followedArtists),
    [likedTracks, listeningHistory, playCounts, followedArtists, tasteRevision]
  );
  const topSearchArtists = useMemo(
    () =>
      getTopListenedArtists(
        listeningHistory,
        playCounts,
        likedTracks,
        customization.searchTopArtistsCount
      ),
    [listeningHistory, playCounts, likedTracks, customization.searchTopArtistsCount, tasteRevision]
  );
  const soundCapsule = useMemo(
    () => computeSoundCapsule(listeningHistory, playCounts, likedTracks),
    [likedTracks, listeningHistory, playCounts]
  );
  const totalPlays = useMemo(
    () => Object.values(playCounts).reduce((a, b) => a + b, 0),
    [playCounts]
  );
  const communityTracks = useMemo(
    () => [...playerState.suggestedTracks, ...homeDiscoveryTracks, ...listeningHistory],
    [playerState.suggestedTracks, homeDiscoveryTracks, listeningHistory]
  );

  const activeThemeSpec = useMemo(
    () => THEMES.find((t) => t.id === themeId) || THEMES[0],
    [themeId]
  );
  const eqConfig = customization.equalizer;
  const activeEqName = useMemo(() => {
    if (!eqConfig.enabled) return 'Off';
    const allEqProfiles = [...BUILTIN_EQ_PROFILES, ...(eqConfig.customProfiles || [])];
    return allEqProfiles.find((p) => p.id === eqConfig.activeProfileId)?.name || 'Custom';
  }, [eqConfig.enabled, eqConfig.activeProfileId, eqConfig.customProfiles]);

  const eqActive = useMemo(
    () =>
      eqConfig.enabled &&
      (eqConfig.activeProfileId !== 'flat' ||
        Math.abs(eqConfig.bands.bass) > 0.05 ||
        Math.abs(eqConfig.bands.mids) > 0.05 ||
        Math.abs(eqConfig.bands.treble) > 0.05),
    [eqConfig.enabled, eqConfig.activeProfileId, eqConfig.bands.bass, eqConfig.bands.mids, eqConfig.bands.treble]
  );

  shortcutActionRef.current = (key: string) => {
    if (key === 'l' && playerState.currentTrack) {
      handleToggleFavorite(playerState.currentTrack);
    } else if (key === 'q') {
      setShowQueue((v) => !v);
    } else if (key === 'y' && playerState.currentTrack) {
      if (!showNowPlaying) {
        setShowNowPlaying(true);
      }
      setLyricsShortcutTick((t) => t + 1);
    }
  };

  if (isWebsiteRoute) {
    return (
      <>
        <Suspense fallback={<RouteLoadingFallback />}>
          <WebsiteLandingPage
            isDesktopShell={isElectron}
            isInstalledPwa={isInstalledPwa}
            hasNativeInstallPrompt={Boolean(deferredInstallPrompt)}
            onTriggerInstallShortcut={handleTriggerNativeInstall}
            onEnterPlayer={() => navigateToWebsite(false)}
          />
        </Suspense>
        {showInstallShortcut && (
          <Suspense fallback={<ModalLoadingFallback />}>
            <InstallShortcutModal
              hasNativeInstallPrompt={Boolean(deferredInstallPrompt)}
              onTriggerNativeInstall={handleTriggerNativeInstall}
              onClose={() => setShowInstallShortcut(false)}
            />
          </Suspense>
        )}
        {toastMsg && (
          <div className="fixed top-6 left-1/2 -translate-x-1/2 z-[60] max-w-[calc(100vw-2rem)] text-center px-4 py-2 rounded-full bg-[var(--fm-surface-hover)] border border-[var(--fm-glass-border)] text-xs font-semibold text-[var(--fm-text)] shadow-lg">
            {toastMsg}
          </div>
        )}
      </>
    );
  }

  return (
    <div className="relative fm-app-shell w-screen overflow-hidden flex flex-col bg-[var(--fm-bg)] text-[var(--fm-text)] select-none">
      {/* Calm Artwork Top Tint (Liquid Glass) or Legacy Theme Orbs */}
      {themeId === 'apple-liquid-glass' ? (
        playerState.currentTrack && dynamicAccentHex ? (
          <div
            aria-hidden="true"
            className="pointer-events-none fixed inset-x-0 top-0 h-[40vh] z-0 transition-opacity duration-500"
            style={{
              background:
                'linear-gradient(180deg, rgba(var(--fm-accent-rgb), 0.14) 0%, rgba(var(--fm-accent-rgb), 0.03) 50%, transparent 100%)',
            }}
          />
        ) : null
      ) : customization.ambientOrbsEnabled && themeId !== 'oled-dynamic' ? (
        <div
          aria-hidden="true"
          className="pointer-events-none fixed inset-0 overflow-hidden z-0"
          style={{ opacity: 'var(--fm-orb-opacity, 0)' }}
        >
          <div
            className="fm-orb-animate absolute -top-24 -left-20 w-[380px] h-[380px] rounded-full"
            style={{ background: 'radial-gradient(circle, var(--fm-orb-1) 0%, transparent 68%)' }}
          />
          <div
            className="fm-orb-animate absolute -bottom-28 -right-20 w-[400px] h-[400px] rounded-full"
            style={{
              background: 'radial-gradient(circle, var(--fm-orb-2) 0%, transparent 68%)',
              animationDelay: '-7s',
            }}
          />
        </div>
      ) : null}

      {/* Custom Desktop Drag Bar (offset for macOS traffic lights, hidden when native Win32 dark titlebar is used) */}
      {isElectron && !hasNativeTitleBar && (
        <div
          className={`relative z-40 h-9 shrink-0 ${
            (window as any)?.fmDesktop?.platform === 'darwin' ? 'pl-20 pr-4' : 'px-4'
          } flex items-center gap-2 border-b border-[var(--fm-glass-border)] bg-[var(--fm-header-bg)] backdrop-blur-md`}
          style={{ WebkitAppRegion: 'drag' } as any}
        >
          <img src={publicAssetUrl('app-icon.svg')} alt="" className="w-4 h-4 rounded" />
          <span className="text-[11px] font-bold tracking-wide text-[var(--fm-text-muted)]">
            FM Music
          </span>
        </div>
      )}

      {/* Auto-hiding PC Desktop Left Navigation Sidebar (hidden during fullscreen Now Playing) */}
      {!(showNowPlaying && playerState.currentTrack) && (
        <DesktopNavSidebar
          currentTab={currentTab}
          isPinned={isSidebarPinned}
          isOpen={isSidebarOpen}
          hasCurrentTrack={Boolean(playerState.currentTrack)}
          queueCount={playerState.queue.length}
          updateAvailable={Boolean(updateResult?.updateAvailable)}
          topOffsetPx={isElectron && !hasNativeTitleBar ? 36 : 0}
          onOpenChange={setIsSidebarOpen}
          onTogglePin={() => {
            setIsSidebarPinned((prev) => {
              const next = !prev;
              if (!next) setIsSidebarOpen(true);
              return next;
            });
          }}
          onSelectTab={setCurrentTab}
          onFocusSearch={() => setSearchFocusTick((n) => n + 1)}
          onOpenQueue={() => setShowQueue(true)}
          onOpenHistory={() => setShowHistory(true)}
          onOpenCommunity={() => setShowCommunity(true)}
          onOpenSoundCapsule={() => setShowSoundCapsule(true)}
          onOpenImportPlaylist={() => setShowImportPlaylist(true)}
          onOpenEqualizer={() => setShowEqualizer(true)}
          onOpenProfile={() => setShowProfile(true)}
          onInstallApp={!isElectron && !isInstalledPwa ? handleTriggerNativeInstall : undefined}
        />
      )}

      {/* Main Content Area (shifts smoothly only when desktop sidebar is pinned) */}
      <div
        className={`relative z-10 flex-1 min-h-0 flex flex-col overflow-hidden transition-[padding] duration-200 ${
          isSidebarPinned && !(showNowPlaying && playerState.currentTrack) ? 'md:pl-[232px]' : ''
        }`}
      >
        {/* Persistent PC Desktop Header with always-available Search Bar (hidden during fullscreen Now Playing) */}
        {!(showNowPlaying && playerState.currentTrack) && (
          <DesktopTopHeader
            query={searchQuery}
            searchMode={searchMode}
            isSearching={isSearching}
            isSearchTabActive={currentTab === 'search'}
            isSidebarPinned={isSidebarPinned}
            isSidebarOpen={isSidebarOpen}
            updateAvailable={Boolean(updateResult?.updateAvailable)}
            focusSignal={searchFocusTick}
            onQueryChange={(q) => {
              setSearchQuery(q);
              if (q.trim() && currentTab !== 'search') {
                setCurrentTab('search');
              }
            }}
            onSearchModeChange={handleSearchModeChange}
            onSubmitSearch={(q) => {
              setSearchQuery(q);
              immediateSearchRef.current = true;
              if (currentTab !== 'search') {
                setCurrentTab('search');
              }
            }}
            onClearQuery={() => setSearchQuery('')}
            onToggleSidebar={() => {
              if (isSidebarPinned) {
                setIsSidebarPinned(false);
                setIsSidebarOpen(false);
              } else {
                setIsSidebarOpen((o) => !o);
              }
            }}
            onOpenHistory={() => setShowHistory(true)}
            onOpenProfile={() => setShowProfile(true)}
          />
        )}

      <main className={`relative flex-1 min-h-0 flex flex-col overflow-hidden ${!isElectron ? 'fm-safe-top md:pt-0' : ''}`}>
        {!(showNowPlaying && playerState.currentTrack) && <DirectSponsorBanner />}
        <div className="relative flex-1 min-h-0 overflow-hidden">
          {currentTab === 'home' && (
          <HomeView
            catalogTracks={homeDiscoveryTracks}
            isLoadingHome={isLoadingHomeDiscovery}
            favoriteTracks={likedTracks}
            listeningHistory={listeningHistory}
            suggestedTracks={playerState.suggestedTracks}
            spotifyTracks={spotifyBundle.tracks}
            spotifyConfigured={spotifyBundle.spotifyConfigured}
            spotifyMode={spotifyBundle.spotifyMode}
            spotifyPlaylist={spotifyBundle.spotifyPlaylist}
            isLoadingSpotify={isLoadingSpotify || !spotifyBundle.hasLoaded}
            onRefreshSpotify={() => void loadSpotifySuggestions(true)}
            hasDesktopHeader={!(showNowPlaying && playerState.currentTrack)}
            continueListening={continueListening}
            onRepeatTracks={personalMixes.onRepeat}
            forgottenFavorites={personalMixes.forgottenFavorites}
            dailyMixes={dailyMixes}
            followedArtists={followedArtists}
            chartsRegion={customization.chartsRegion}
            regionalCharts={regionalCharts}
            isLoadingCharts={isLoadingCharts}
            showContinueListening={customization.showContinueListening}
            showPersonalMixes={customization.showPersonalMixes}
            showRegionalCharts={customization.showRegionalCharts}
            showMoodTiles={customization.showMoodTiles}
            onSelectChartsRegion={(region: ChartsRegionCode) =>
              handleUpdateCustomization({ chartsRegion: region })
            }
            onResumeTrack={handleResumeTrack}
            onDismissContinue={handleDismissContinue}
            currentTrack={playerState.currentTrack}
            isPlaying={playerState.isPlaying}
            autoplayEnabled={playerState.autoplayEnabled}
            selectedMood={selectedMood}
            moodTracks={moodTracks}
            isLoadingMood={isLoadingMood}
            updateAvailable={Boolean(updateResult?.updateAvailable)}
            onSelectMood={setSelectedMood}
            onPlayTrack={handlePlayTrack}
            onEnqueueTrack={handleEnqueueTrack}
            onToggleAutoplay={() => inAppPlayer.toggleAutoplay()}
            onShuffleMix={handleShuffleMix}
            onOpenNowPlaying={() => setShowNowPlaying(true)}
            onOpenImportPlaylist={() => setShowImportPlaylist(true)}
            onFocusSearch={() => {
              setCurrentTab('search');
              setSearchFocusTick((n) => n + 1);
            }}
            onOpenTrackOptions={setOptionsTrack}
            onOpenHistory={() => setShowHistory(true)}
            onOpenCommunity={() => setShowCommunity(true)}
            onOpenProfile={() => setShowProfile(true)}
            onInstallApp={!isElectron && !isInstalledPwa ? handleTriggerNativeInstall : undefined}
            onRunMoodSearch={(q) => {
              setSearchQuery(q);
              setCurrentTab('search');
            }}
          />
        )}

        {currentTab === 'search' && (
          <SearchView
            query={searchQuery}
            searchMode={searchMode}
            isSearching={isSearching}
            searchError={searchError}
            results={searchResults}
            favoriteIds={favoriteIds}
            activeTrackId={playerState.currentTrack?.id}
            focusSignal={searchFocusTick}
            topArtists={topSearchArtists}
            showTopArtists={customization.showSearchTopArtists}
            spotifyTracks={spotifyBundle.tracks}
            spotifyConfigured={spotifyBundle.spotifyConfigured}
            spotifyMode={spotifyBundle.spotifyMode}
            spotifyPlaylist={spotifyBundle.spotifyPlaylist}
            isLoadingSpotify={isLoadingSpotify}
            onRefreshSpotify={() => void loadSpotifySuggestions(true)}
            onQueryChange={setSearchQuery}
            onSearchModeChange={handleSearchModeChange}
            onSubmitSearch={(q) => {
              immediateSearchRef.current = true;
              setSearchQuery(q);
            }}
            onClearQuery={() => setSearchQuery('')}
            onPlayTrack={handlePlayTrack}
            onEnqueueTrack={handleEnqueueTrack}
            onToggleFavorite={handleToggleFavorite}
            onOpenTrackOptions={setOptionsTrack}
          />
        )}

        {currentTab === 'library' && (
          <LibraryView
            allKnownTracks={allKnownTracks}
            favoriteTracks={likedTracks}
            downloadedTracks={downloadedTracks}
            downloadsDirectory={downloadsDirectory}
            localTracks={localTracks}
            discoveredLocalFolders={discoveredLocalFolders}
            selectedLocalFolders={selectedLocalFolders}
            isScanningLocal={isScanningLocal}
            localScanError={localScanError}
            openLocalTrigger={openLocalTrigger}
            listeningHistory={listeningHistory}
            playCounts={playCounts}
            userPlaylists={playlists}
            activeTrackId={playerState.currentTrack?.id}
            onPlayTrack={handlePlayTrack}
            onOpenTrackOptions={setOptionsTrack}
            onCreatePlaylistClick={() => setShowCreatePlaylist(true)}
            onImportPlaylistClick={() => setShowImportPlaylist(true)}
            onRenamePlaylistClick={setRenameTarget}
            onDeletePlaylistClick={handleDeletePlaylist}
            onOpenProfileClick={() => setShowProfile(true)}
            onRescanLocalMusic={refreshLocalSongs}
            onToggleLocalFolder={(folderPath) => updateLocalFoldersOnServer({ toggleFolder: folderPath })}
            onClearLocalFolders={() => updateLocalFoldersOnServer({ clearAll: true })}
            onAddLocalFolderNative={handleAddLocalFolderNative}
            onAddLocalFolderManual={(folderPath) => updateLocalFoldersOnServer({ addFolder: folderPath })}
            onRemoveLocalFolder={(folderPath) => updateLocalFoldersOnServer({ removeFolder: folderPath })}
            downloadedIds={downloadedIds}
            isDownloadingPlaylist={isDownloadingPlaylist}
            onDownloadAllTracks={handleDownloadAllTracks}
            offlineStorageBytes={offlineSummary.totalBytes}
            offlineTrackSizes={offlineSummary.sizesById}
            orphanedOfflineCount={offlineSummary.orphanedCount}
            orphanedOfflineBytes={offlineSummary.orphanedBytes}
            isLocalBackendHost={isLocalBackendHost}
            onClearOrphanedOffline={handleClearOrphanedOffline}
            onExportOfflineTrack={handleExportOfflineTrack}
            onClearHistory={handleClearHistory}
          />
        )}
        </div>
      </main>
      </div>

      {/* Subtle bottom fade behind floating Liquid Glass mini-player */}
      {themeId === 'apple-liquid-glass' && playerState.currentTrack && !(showNowPlaying && playerState.currentTrack) && (
        <div
          aria-hidden="true"
          className={`fm-bottom-fade pointer-events-none fixed right-0 bottom-0 h-28 z-[15] left-0 transition-[left] duration-200 ${
            isSidebarPinned ? 'md:left-[232px]' : ''
          }`}
        />
      )}

      {/* Bottom Dock: Floating Liquid Glass Mini-Player + Stadium Pill Navigation */}
      <div
        className={
          themeId === 'apple-liquid-glass'
            ? `pointer-events-none fixed inset-x-0 bottom-0 z-20 px-3 md:px-6 pb-3 fm-safe-bottom flex flex-col items-center gap-2 transition-[padding] duration-200 ${
                isSidebarPinned && !(showNowPlaying && playerState.currentTrack) ? 'md:pl-[256px]' : ''
              }`
            : `relative z-20 shrink-0 bg-[var(--fm-bg)] fm-safe-bottom transition-[padding] duration-200 ${
                isSidebarPinned && !(showNowPlaying && playerState.currentTrack) ? 'md:pl-[232px]' : ''
              }`
        }
      >
        {playerState.currentTrack && (
          <div
            className={
              themeId === 'apple-liquid-glass'
                ? 'pointer-events-auto w-full max-w-[540px]'
                : 'px-3 md:px-6 pb-1.5'
            }
          >
            <div
              onTouchStart={(e) => {
                if (e.touches.length !== 1) return;
                const t = e.target as HTMLElement | null;
                if (t?.closest('input, button')) return;
                miniSwipeRef.current = {
                  active: true,
                  dragging: false,
                  startX: e.touches[0].clientX,
                  startY: e.touches[0].clientY,
                  lastX: 0,
                };
                didSwipeMiniRef.current = false;
              }}
              onTouchMove={(e) => {
                const st = miniSwipeRef.current;
                if (!st.active || e.touches.length !== 1) return;
                const dx = e.touches[0].clientX - st.startX;
                const dy = e.touches[0].clientY - st.startY;
                if (!st.dragging) {
                  if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.3) {
                    st.dragging = true;
                    didSwipeMiniRef.current = true;
                  } else if (Math.abs(dy) > 12) {
                    st.active = false;
                    return;
                  } else {
                    return;
                  }
                }
                const clamped = Math.max(-110, Math.min(110, dx));
                st.lastX = clamped;
                setMiniDragX(clamped);
              }}
              onTouchEnd={() => {
                const st = miniSwipeRef.current;
                if (!st.active) return;
                const dx = st.lastX;
                const wasDragging = st.dragging;
                miniSwipeRef.current = { active: false, dragging: false, startX: 0, startY: 0, lastX: 0 };
                setMiniDragX(0);
                if (wasDragging && dx <= -52) {
                  inAppPlayer.next();
                } else if (wasDragging && dx >= 52) {
                  inAppPlayer.prev();
                }
                if (wasDragging) {
                  if (miniSwipeTimerRef.current) clearTimeout(miniSwipeTimerRef.current);
                  miniSwipeTimerRef.current = setTimeout(() => {
                    didSwipeMiniRef.current = false;
                  }, 120);
                }
              }}
              onClick={() => {
                if (!didSwipeMiniRef.current) {
                  setShowNowPlaying(true);
                }
              }}
              className={`rounded-[22px] shadow-lg overflow-hidden cursor-pointer transition ${
                themeId === 'apple-liquid-glass'
                  ? 'fm-liquid-capsule'
                  : 'glass-surface border border-[var(--fm-glass-border)]'
              }`}
              style={{
                ...(themeId === 'apple-liquid-glass'
                  ? undefined
                  : { backgroundColor: 'var(--fm-player-bg)' }),
                transform: miniDragX !== 0 ? `translate3d(${miniDragX}px, 0, 0)` : undefined,
                transition: miniDragX !== 0 ? 'none' : 'transform 220ms cubic-bezier(0.22, 1, 0.36, 1)',
              }}
            >
              <div className="flex items-center gap-3 px-3 py-2">
                <TrackArtwork
                  src={playerState.currentTrack.thumbnail}
                  alt={playerState.currentTrack.title}
                  className="w-11 h-11 rounded-[12px] shrink-0"
                />
                <div className="flex-1 min-w-0">
                  <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                    {playerState.currentTrack.title}
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate">
                    {playerState.currentTrack.artist}
                  </div>
                </div>

                <div className="flex items-center gap-1 shrink-0">
                  <div
                    onClick={(e) => e.stopPropagation()}
                    className="hidden sm:flex items-center gap-1.5 mr-1.5 px-2 py-1 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)]"
                  >
                    <button
                      type="button"
                      onClick={() => inAppPlayer.toggleMute()}
                      aria-label={playerState.isMuted ? 'Unmute' : 'Mute'}
                      title={playerState.isMuted ? 'Unmute' : 'Mute'}
                      className="w-6 h-6 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] transition-colors cursor-pointer"
                    >
                      {playerState.isMuted || playerState.volume === 0 ? (
                        <VolumeX className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                      ) : playerState.volume < 50 ? (
                        <Volume1 className="w-3.5 h-3.5" />
                      ) : (
                        <Volume2 className="w-3.5 h-3.5" />
                      )}
                    </button>
                    <input
                      type="range"
                      min={0}
                      max={100}
                      value={playerState.isMuted ? 0 : playerState.volume}
                      aria-label="Mini player volume"
                      onChange={(e) => inAppPlayer.setVolume(Number(e.target.value))}
                      className="w-16 h-1 rounded-full appearance-none cursor-pointer bg-[var(--fm-text)]/18 accent-[var(--fm-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--fm-accent)]/50"
                    />
                  </div>

                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      setShowQueue(true);
                    }}
                    aria-label="Open queue"
                    title="Queue"
                    className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                  >
                    <ListMusic className="w-[18px] h-[18px]" />
                  </button>

                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      handleToggleFavorite(playerState.currentTrack!);
                    }}
                    aria-label={favoriteIds.has(playerState.currentTrack.id) ? 'Remove from Liked' : 'Save to Liked'}
                    title="Favorite"
                    className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                  >
                    <Heart
                      className={`w-[18px] h-[18px] ${
                        favoriteIds.has(playerState.currentTrack.id)
                          ? 'text-[var(--fm-accent)] fill-[var(--fm-accent)]'
                          : 'text-[var(--fm-text-muted)]'
                      }`}
                    />
                  </button>

                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      handleTogglePlayOrRetry();
                    }}
                    aria-label={
                      !playerState.isPlaying && playerState.errorMessage && playerState.errorMessage !== 'Tap Play to start audio.'
                        ? 'Retry playback'
                        : playerState.isPlaying
                        ? 'Pause'
                        : 'Play'
                    }
                    className="w-9 h-9 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shadow ml-1 hover:brightness-105 transition-[filter] cursor-pointer"
                  >
                    {playerState.isBuffering || (playerState as InAppPlayerState & { isReconnecting?: boolean }).isReconnecting ? (
                      <Loader2 className="w-4 h-4 animate-spin" />
                    ) : playerState.isPlaying ? (
                      <Pause className="w-4 h-4 fill-current" />
                    ) : (
                      <Play className="w-4 h-4 fill-current ml-0.5" />
                    )}
                  </button>
                </div>
              </div>

              {/* Thin bottom progress bar */}
              <MiniPlayerProgressBar />
            </div>
          </div>
        )}

        {/* Material 3 / iOS 26 Liquid Glass Stadium Navigation Pill (mobile only; desktop uses auto-hiding left sidebar) */}
        <nav
          className={
            themeId === 'apple-liquid-glass'
              ? 'md:hidden pointer-events-auto w-full max-w-[440px] rounded-full fm-liquid-capsule p-1.5 flex items-center justify-between gap-1'
              : 'md:hidden border-t border-[var(--fm-glass-border)] bg-[var(--fm-header-bg)] backdrop-blur-xl px-4 py-2 flex items-center justify-around'
          }
        >
          {(
            [
              { id: 'home', label: 'Home', Icon: Home },
              { id: 'search', label: 'Search', Icon: Search },
              { id: 'library', label: 'Library', Icon: Library },
            ] as const
          ).map(({ id, label, Icon }) => {
            const selected = currentTab === id;
            if (themeId === 'apple-liquid-glass') {
              return (
                <button
                  key={id}
                  onClick={() => setCurrentTab(id)}
                  className={`flex-1 py-1.5 px-3 rounded-full flex flex-col items-center justify-center gap-0.5 transition cursor-pointer ${
                    selected
                      ? 'fm-liquid-pill-active text-white'
                      : 'text-white/65 hover:text-white hover:bg-white/[0.06]'
                  }`}
                >
                  <Icon className={`w-5 h-5 ${selected ? 'stroke-[2.25]' : ''}`} />
                  <span
                    className={`text-[11px] leading-tight ${
                      selected ? 'font-semibold text-white' : 'font-medium'
                    }`}
                  >
                    {label}
                  </span>
                </button>
              );
            }
            return (
              <button
                key={id}
                onClick={() => setCurrentTab(id)}
                className="flex flex-col items-center gap-1 flex-1 max-w-[140px] py-0.5 group cursor-pointer"
              >
                <div
                  className={`w-16 h-8 rounded-full flex items-center justify-center transition-colors ${
                    selected
                      ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]'
                      : 'text-[var(--fm-text-muted)] group-hover:text-[var(--fm-text)]'
                  }`}
                >
                  <Icon className="w-5 h-5" />
                </div>
                <span
                  className={`text-xs ${
                    selected
                      ? 'font-bold text-[var(--fm-text)]'
                      : 'font-medium text-[var(--fm-text-muted)]'
                  }`}
                >
                  {label}
                </span>
              </button>
            );
          })}
        </nav>
      </div>

      {/* Full-Screen Now Playing Sheet */}
      {showNowPlaying && playerState.currentTrack && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <NowPlayingModal
            state={playerState}
            isFavorite={favoriteIds.has(playerState.currentTrack.id)}
            eqActive={eqActive}
            artworkStyle={customization.artworkStyle}
            showVisualizer={customization.showVisualizer}
            lyricsFontScale={customization.lyricsFontScale}
            lyricsAlign={customization.lyricsAlign}
            lyricsOffsetMs={customization.lyricsOffsetMs}
            toggleLyricsSignal={lyricsShortcutTick}
            onChangeLyricsPrefs={handleUpdateCustomization}
            onDismiss={() => setShowNowPlaying(false)}
            onTogglePlay={handleTogglePlayOrRetry}
            onSeek={(sec, isFinal = true) => inAppPlayer.seekTo(sec, isFinal)}
            onNext={() => inAppPlayer.next()}
            onPrev={() => inAppPlayer.prev()}
            onToggleShuffle={() => inAppPlayer.toggleShuffle()}
            onCycleRepeat={() => inAppPlayer.cycleRepeatMode()}
            onStartRadio={() => handleStartRadio(playerState.currentTrack!)}
            onVolumeChange={(vol) => inAppPlayer.setVolume(vol)}
            onToggleMute={() => inAppPlayer.toggleMute()}
            onOpenEqualizer={() => setShowEqualizer(true)}
            onOpenQueue={() => setShowQueue(true)}
            onToggleFavorite={() => handleToggleFavorite(playerState.currentTrack!)}
            onShareTrack={handleShareTrack}
            onOpenOverflowMenu={setOptionsTrack}
            onRetryTrack={() => inAppPlayer.retryCurrentTrack()}
            onOpenArtist={(artistName) => setBrowseTarget({ type: 'artist', name: artistName })}
          />
        </Suspense>
      )}

      {showQueue && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <UpNextQueueModal
            state={playerState}
            onPlayQueueIndex={(idx) => {
              const target = playerState.queue[idx];
              if (target) inAppPlayer.playTrack(target);
            }}
            onRemoveQueueIndex={(idx) => inAppPlayer.removeFromQueue(idx)}
            onMoveQueueItem={(fromIdx, toIdx) => inAppPlayer.moveQueueItem(fromIdx, toIdx)}
            onSelectRadioTuner={(tuner) => inAppPlayer.setRadioTuner(tuner)}
            onClearUpcoming={() => {
              inAppPlayer.clearUpcomingQueue();
              showToast('Cleared upcoming queue');
            }}
            onSaveQueueAsPlaylist={handleSaveQueueAsPlaylist}
            onPlaySuggestion={(t) => inAppPlayer.playSuggestedTrack(t)}
            onEnqueueSuggestion={handleEnqueueTrack}
            onToggleAutoplay={() => inAppPlayer.toggleAutoplay()}
            onClose={() => setShowQueue(false)}
          />
        </Suspense>
      )}

      {showHistory && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <ListeningHistoryModal
            historyTracks={listeningHistory}
            playCounts={playCounts}
            onPlayTrack={handlePlayTrack}
            onOpenTrackOptions={setOptionsTrack}
            onOpenSoundCapsule={() => setShowSoundCapsule(true)}
            onClearHistory={handleClearHistory}
            onClose={() => setShowHistory(false)}
          />
        </Suspense>
      )}

      {showCommunity && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <CommunityModal
            tracks={communityTracks}
            currentTrack={playerState.currentTrack}
            sessionState={sessionState}
            onPlayTrack={handlePlayTrack}
            onShareTrack={handleShareTrack}
            onClose={() => setShowCommunity(false)}
          />
        </Suspense>
      )}

      {showProfile && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <ProfileSettingsModal
            sessionState={sessionState}
            historyCount={listeningHistory.length}
            totalPlays={totalPlays}
            favoriteCount={likedTracks.length}
            downloadCount={downloadedTracks.length}
            downloadsDirectory={downloadsDirectory}
            offlineStorageBytes={offlineSummary.totalBytes}
            orphanedOfflineCount={offlineSummary.orphanedCount}
            onClearOrphanedOffline={handleClearOrphanedOffline}
            localTrackCount={localTracks.length}
            localFolderCount={selectedLocalFolders.length}
            dynamicColorEnabled={customization.dynamicColorEnabled}
            loudnessNormalization={customization.loudnessNormalization}
            themeName={activeThemeSpec.name}
            eqProfileName={activeEqName}
            appVersion={CURRENT_APP_VERSION}
            isDesktopShell={isElectron}
            isInstalledPwa={isInstalledPwa}
            hasNativeInstallPrompt={Boolean(deferredInstallPrompt)}
            updateResult={updateResult}
            updateInstallProgress={updateInstallProgress}
            isCheckingUpdate={isCheckingUpdate}
            onCheckUpdates={() => handleCheckUpdates()}
            onInstallWindowsUpdate={handleInstallWindowsUpdate}
            onOpenReleaseDownload={handleOpenExternal}
            onOpenInstallShortcut={() => setShowInstallShortcut(true)}
            onOpenWebsite={() => {
              setShowProfile(false);
              navigateToWebsite(true);
            }}
            onOpenLocalSongs={() => {
              setShowProfile(false);
              setCurrentTab('library');
              setOpenLocalTrigger((n) => n + 1);
            }}
            onToggleDynamicColor={(enabled) =>
              handleUpdateCustomization({ dynamicColorEnabled: enabled })
            }
            onToggleLoudnessNormalization={(enabled) =>
              handleUpdateCustomization({ loudnessNormalization: enabled })
            }
            onOpenSoundCapsule={() => setShowSoundCapsule(true)}
            onOpenHandoff={() => setShowHandoff(true)}
            onOpenThemeStudio={() => setShowThemeStudio(true)}
            onOpenEqualizer={() => setShowEqualizer(true)}
            onOpenFullBackupSettings={() => setShowBackupSettings(true)}
            onClose={() => setShowProfile(false)}
          />
        </Suspense>
      )}

      {showEqualizer && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <EqualizerModal
            config={customization.equalizer}
            onChangeConfig={(eq) => handleUpdateCustomization({ equalizer: eq })}
            onClose={() => setShowEqualizer(false)}
          />
        </Suspense>
      )}

      {showInstallShortcut && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <InstallShortcutModal
            hasNativeInstallPrompt={Boolean(deferredInstallPrompt)}
            onTriggerNativeInstall={handleTriggerNativeInstall}
            onClose={() => setShowInstallShortcut(false)}
          />
        </Suspense>
      )}

      {optionsTrack && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <TrackOptionsModal
            track={optionsTrack}
            isFavorite={favoriteIds.has(optionsTrack.id)}
            isDownloaded={downloadedIds.has(optionsTrack.id)}
            downloadsLabel={
              isLocalBackendHost ? `Download to ${downloadsDirectory}` : 'Save for offline playback'
            }
            sleepTimerRemainingSec={playerState.sleepTimerRemainingSec}
            onPlayNow={() => inAppPlayer.playTrack(optionsTrack, [optionsTrack])}
            onPlayNext={() => {
              inAppPlayer.playNext(optionsTrack);
              showToast(`"${optionsTrack.title}" will play next`);
            }}
            onAddToQueue={() => {
              inAppPlayer.enqueueTrack(optionsTrack);
              showToast(`Added "${optionsTrack.title}" to queue`);
            }}
            onStartRadio={() => handleStartRadio(optionsTrack)}
            onOpenQueue={() => setShowQueue(true)}
            onOpenSleepTimer={() => setShowSleepTimer(true)}
            onToggleFavorite={() => handleToggleFavorite(optionsTrack)}
            onToggleDownload={() => handleToggleDownload(optionsTrack)}
            onExportOfflineTrack={() => handleExportOfflineTrack(optionsTrack)}
            onAddToPlaylist={() => setPlaylistPickerTrack(optionsTrack)}
            onOpenArtist={(artistName) => setBrowseTarget({ type: 'artist', name: artistName })}
            onOpenAlbum={(albumTitle, artistName) =>
              setBrowseTarget({ type: 'album', title: albumTitle, artist: artistName })
            }
            isArtistFollowed={isArtistFollowed(optionsTrack.artist)}
            onToggleFollowArtist={(artistName) => {
              const next = toggleFollowArtist(artistName);
              setFollowedArtists(next);
              const nowFollowing = next.some((a) => a.toLowerCase() === artistName.trim().toLowerCase());
              showToast(nowFollowing ? `Following ${artistName}` : `Unfollowed ${artistName}`);
            }}
            onNotInterestedTrack={() => {
              blockTrackId(optionsTrack.id);
              setTasteRevision((n) => n + 1);
              showToast(`Hidden "${optionsTrack.title}" from suggestions`);
            }}
            onBlockArtist={(artistName) => {
              blockArtist(artistName);
              setTasteRevision((n) => n + 1);
              showToast(`Won't recommend ${artistName}`);
            }}
            onShare={() => handleShareTrack(optionsTrack)}
            onClose={() => setOptionsTrack(null)}
          />
        </Suspense>
      )}

      {browseTarget && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <ArtistAlbumModal
            target={browseTarget}
            activeTrackId={playerState.currentTrack?.id}
            onPlayTrack={handlePlayTrack}
            onOpenTrackOptions={setOptionsTrack}
            onClose={() => setBrowseTarget(null)}
          />
        </Suspense>
      )}

      {showThemeStudio && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <ThemeStudioModal
            currentThemeId={themeId}
            accentConfig={accentConfig}
            dynamicColorEnabled={customization.dynamicColorEnabled}
            onToggleDynamicColor={(enabled) =>
              handleUpdateCustomization({ dynamicColorEnabled: enabled })
            }
            onSelectTheme={handleSelectTheme}
            onSelectAccent={(presetId) => {
              const nextAcc: AccentConfig = { mode: 'preset', presetId };
              setAccentConfig(nextAcc);
              setStoredAccent(nextAcc);
              handleUpdateCustomization({ dynamicColorEnabled: false });
            }}
            onClose={() => setShowThemeStudio(false)}
          />
        </Suspense>
      )}

      {showSleepTimer && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <SleepTimerModal
            remainingSec={playerState.sleepTimerRemainingSec}
            onSetMinutes={(mins) => {
              inAppPlayer.setSleepTimer(mins);
              showToast(`Sleep timer set for ${mins} minutes`);
            }}
            onCancel={() => inAppPlayer.setSleepTimer(null)}
            onClose={() => setShowSleepTimer(false)}
          />
        </Suspense>
      )}

      {showCreatePlaylist && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <CreatePlaylistModal
            onCreate={(name) => handleCreatePlaylist(name)}
            onClose={() => setShowCreatePlaylist(false)}
          />
        </Suspense>
      )}

      {showImportPlaylist && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <ImportPlaylistModal
            onImportComplete={handleImportPlaylistComplete}
            onClose={() => setShowImportPlaylist(false)}
          />
        </Suspense>
      )}

      {playlistPickerTrack && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <PlaylistPickerModal
            track={playlistPickerTrack}
            playlists={playlists}
            onClose={() => setPlaylistPickerTrack(null)}
            onToggleTrackInPlaylist={handleToggleTrackInPlaylist}
            onCreatePlaylistWithTrack={(name, track) => {
              handleCreatePlaylist(name, track);
              setPlaylistPickerTrack(null);
            }}
          />
        </Suspense>
      )}

      {renameTarget && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <PlaylistRenameModal
            isOpen={Boolean(renameTarget)}
            onClose={() => setRenameTarget(null)}
            playlistId={renameTarget.id}
            currentName={renameTarget.name}
            onRename={(id, newName) => {
              setPlaylists(renamePlaylist(id, newName));
            }}
          />
        </Suspense>
      )}

      {showSoundCapsule && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <SoundCapsuleModal
            capsule={soundCapsule}
            onPlayTrack={handlePlayTrack}
            onOpenArtist={(artistName) => setBrowseTarget({ type: 'artist', name: artistName })}
            onClose={() => setShowSoundCapsule(false)}
          />
        </Suspense>
      )}

      {showHandoff && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <WifiHandoffModal
            currentTrack={playerState.currentTrack}
            queue={playerState.queue}
            playlists={playlists}
            onPullPlay={(t, q, pos) => inAppPlayer.playTrack(t, q, false, pos)}
            onMergePlaylists={(incoming) => {
              setPlaylists((prev) => {
                const merged = mergePlaylists(prev, incoming);
                savePlaylists(merged);
                return merged;
              });
            }}
            onNotify={showToast}
            onClose={() => setShowHandoff(false)}
          />
        </Suspense>
      )}

      {showBackupSettings && (
        <Suspense fallback={<ModalLoadingFallback />}>
          <SettingsModal
            isOpen={showBackupSettings}
            onClose={() => setShowBackupSettings(false)}
            currentTheme={themeId}
            onSelectTheme={handleSelectTheme}
            customization={customization}
            onUpdateCustomization={handleUpdateCustomization}
            sleepTimerRemainingSec={playerState.sleepTimerRemainingSec}
            sleepAtTrackEnd={playerState.sleepAtTrackEnd}
            onSetSleepTimer={(mins) => inAppPlayer.setSleepTimer(mins)}
            onSetSleepAtTrackEnd={(en) => inAppPlayer.setSleepAtTrackEnd(en)}
            skippedTrackCount={playerState.skippedTrackCount}
            onResetSkipHistory={() => inAppPlayer.resetSkipHistory()}
            dynamicAccentHex={dynamicAccentHex}
            likedTracks={likedTracks}
            playlists={playlists}
            downloadedTracks={downloadedTracks}
            onRestoreBackup={(backup: FmMusicBackup, mode: RestoreMode) => {
              if (mode === 'replace') {
                setLikedTracks(backup.likedTracks);
                setPlaylists(backup.playlists);
                setDownloadedTracks(backup.downloadedTracks);
                saveLikedTracks(backup.likedTracks);
                savePlaylists(backup.playlists);
                saveDownloadedTracks(backup.downloadedTracks);
                void refreshOfflineStorageSummary(backup.downloadedTracks);
              } else {
                const mLiked = mergeUniqueTracks(likedTracks, backup.likedTracks);
                const mPlaylists = mergePlaylists(playlists, backup.playlists);
                const mDownloads = mergeUniqueTracks(downloadedTracks, backup.downloadedTracks);
                setLikedTracks(mLiked);
                setPlaylists(mPlaylists);
                setDownloadedTracks(mDownloads);
                saveLikedTracks(mLiked);
                savePlaylists(mPlaylists);
                saveDownloadedTracks(mDownloads);
                void refreshOfflineStorageSummary(mDownloads);
              }

              const restoredExtras = restoreBackupProgressAndHistory(backup, mode);
              setListeningHistory(restoredExtras.listeningHistory);
              setPlayCounts(restoredExtras.playCounts);
              setContinueListening(listContinueListening());

              if (backup.settings) {
                if (backup.settings.theme && THEMES.some((t) => t.id === backup.settings.theme)) {
                  setThemeId(backup.settings.theme);
                  saveStoredTheme(backup.settings.theme);
                }
                if (backup.settings.accent) {
                  const rawAcc = backup.settings.accent;
                  const safeMode: AccentConfig['mode'] =
                    rawAcc.mode === 'preset' || rawAcc.mode === 'custom' || rawAcc.mode === 'dynamic'
                      ? rawAcc.mode
                      : 'dynamic';
                  const nextAcc: AccentConfig = {
                    mode: safeMode,
                    presetId: typeof rawAcc.presetId === 'string' ? rawAcc.presetId : undefined,
                    customHex: typeof rawAcc.customHex === 'string' ? rawAcc.customHex : undefined,
                  };
                  setAccentConfig(nextAcc);
                  setStoredAccent(nextAcc);
                }
                if (backup.settings.customization) {
                  const normalized = normalizeCustomization(backup.settings.customization);
                  setCustomization(normalized);
                  savePlayerCustomization(normalized);
                  inAppPlayer.setEqualizerConfig(normalized.equalizer);
                  inAppPlayer.setPlaybackRate(normalized.playbackRate);
                  inAppPlayer.setCrossfadeSeconds(normalized.crossfadeSeconds);
                  inAppPlayer.setSmartShufflePreferred(normalized.smartShuffleEnabled);
                  inAppPlayer.setLoudnessNormalization(normalized.loudnessNormalization);
                  inAppPlayer.setAdFreeOnly(normalized.adFreeOnly);
                }
              }
              showToast('Backup restored');
            }}
            onOpenDiagnostics={() => setShowDiagnostics(true)}
            onOpenHandoff={() => {
              setShowBackupSettings(false);
              setShowHandoff(true);
            }}
            onOpenLocalMusic={() => {
              setShowBackupSettings(false);
              setCurrentTab('library');
              setOpenLocalTrigger((n) => n + 1);
            }}
            onOpenSoundCapsule={() => {
              setShowBackupSettings(false);
              setShowSoundCapsule(true);
            }}
            onOpenWebsite={() => {
              setShowBackupSettings(false);
              navigateToWebsite(true);
            }}
            downloadsDirectory={downloadsDirectory}
            offlineTrackCount={downloadedTracks.length}
            offlineStorageBytes={offlineSummary.totalBytes}
            localTrackCount={localTracks.length}
            localFolderCount={selectedLocalFolders.length}
            onClearCache={handleClearCache}
            radioTuner={playerState.radioTuner}
            onSelectRadioTuner={(tuner) => inAppPlayer.setRadioTuner(tuner)}
            onNotify={showToast}
            updateCheckResult={updateResult}
            updateCheckError={updateError}
            isCheckingUpdate={isCheckingUpdate}
            onCheckForUpdates={handleCheckUpdates}
            onOpenUpdatePrompt={() => {
              if (updateResult?.apkDownloadUrl) {
                if (canUseNativeWindowsUpdater()) {
                  handleInstallWindowsUpdate(updateResult.apkDownloadUrl, updateResult.latestVersion);
                } else {
                  handleOpenExternal(updateResult.apkDownloadUrl);
                }
              }
            }}
          />
        </Suspense>
      )}

      {updateResult?.updateAvailable && !dismissedUpdateBanner && canUseNativeWindowsUpdater() && (
        <div
          className={`fixed right-4 z-[55] max-w-xs rounded-[18px] fm-liquid-glass border border-[var(--fm-accent-border)] p-3.5 shadow-xl space-y-2 ${
            isElectron && !hasNativeTitleBar
              ? 'top-12'
              : 'top-[max(1rem,env(safe-area-inset-top,0px))]'
          }`}
        >
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="text-xs font-bold text-[var(--fm-accent)]">
                FM Music v{updateResult.latestVersion}
              </div>
              <div className="text-[11px] text-[var(--fm-text-muted)]">
                Update available for desktop
              </div>
            </div>
            <button
              type="button"
              onClick={() => setDismissedUpdateBanner(true)}
              className="text-xs text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] px-1 cursor-pointer"
              aria-label="Dismiss update banner"
              title="Dismiss"
            >
              ✕
            </button>
          </div>
          {updateInstallProgress &&
          (updateInstallProgress.phase === 'downloading' ||
            updateInstallProgress.phase === 'verifying' ||
            updateInstallProgress.phase === 'installing') ? (
            <div className="space-y-1">
              <div className="text-[11px] text-[var(--fm-text)]">
                {updateInstallProgress.phase === 'downloading'
                  ? `Downloading... ${updateInstallProgress.percent}%`
                  : updateInstallProgress.phase === 'verifying'
                  ? 'Verifying...'
                  : 'Installing & restarting...'}
              </div>
              <div className="h-1.5 w-full rounded-full bg-[var(--fm-glass-border)] overflow-hidden">
                <div
                  className="h-full bg-[var(--fm-accent)] transition-[width]"
                  style={{ width: `${updateInstallProgress.percent}%` }}
                />
              </div>
            </div>
          ) : (
            updateResult.apkDownloadUrl && (
              <button
                type="button"
                onClick={() =>
                  handleInstallWindowsUpdate(
                    updateResult.apkDownloadUrl!,
                    updateResult.latestVersion
                  )
                }
                className="w-full py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold hover:brightness-105 transition-[filter] cursor-pointer"
              >
                Update & Restart
              </button>
            )
          )}
        </div>
      )}

      {showDiagnostics && (() => {
        const visitor = musicNetworkClient.getVisitorSession();
        const preload = musicNetworkClient.getPlayerCodePreloadStatus();
        const eqStat = webAudioEqualizer.getStatus();
        return (
          <div
            onClick={() => setShowDiagnostics(false)}
            className="fixed inset-0 z-[58] bg-black/75 flex items-center justify-center p-4"
          >
            <div
              role="dialog"
              aria-modal="true"
              aria-label="Streaming and session diagnostics"
              onClick={(e) => e.stopPropagation()}
              className="w-full max-w-md rounded-3xl liquid-glass-strong border border-[var(--fm-glass-border)] p-5 space-y-4 shadow-xl text-[var(--fm-text)]"
            >
              <div className="flex items-center justify-between">
                <div>
                  <h3 className="text-base font-bold text-[var(--fm-text)]">Streaming &amp; Session Diagnostics</h3>
                  <p className="text-xs text-[var(--fm-text-muted)]">Audio engine, session, and equalizer status</p>
                </div>
                <button
                  type="button"
                  onClick={() => setShowDiagnostics(false)}
                  className="px-3 py-1 rounded-full liquid-glass-button text-xs font-semibold cursor-pointer"
                >
                  Close
                </button>
              </div>
              <div className="space-y-2 text-xs">
                <div className="rounded-xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3 space-y-1">
                  <div className="font-semibold text-[var(--fm-accent)]">Visitor Session</div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>Initialized</span>
                    <span className="text-[var(--fm-text)] font-mono">{visitor.isInitialized ? 'Yes' : 'No'}</span>
                  </div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>Visitor ID</span>
                    <span className="text-[var(--fm-text)] font-mono">{visitor.visitorData || 'None'}</span>
                  </div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>Client</span>
                    <span className="text-[var(--fm-text)] font-mono">{visitor.clientName}</span>
                  </div>
                </div>
                <div className="rounded-xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3 space-y-1">
                  <div className="font-semibold text-[var(--fm-accent)]">Stream &amp; Equalizer</div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>Engine</span>
                    <span className="text-[var(--fm-text)] font-mono">{playerState.streamEngine}</span>
                  </div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>Source</span>
                    <span className="text-[var(--fm-text)] font-mono">{playerState.streamSource || 'Idle'}</span>
                  </div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>AudioContext</span>
                    <span className="text-[var(--fm-text)] font-mono">{eqStat.contextState}</span>
                  </div>
                  <div className="flex justify-between text-[var(--fm-text-muted)]">
                    <span>Player Ops Loaded</span>
                    <span className="text-[var(--fm-text)] font-mono">{preload.operationsCount}</span>
                  </div>
                </div>
              </div>
            </div>
          </div>
        );
      })()}

      {toastMsg && (
        <div
          role="status"
          aria-live="polite"
          className="fixed top-[max(3rem,calc(env(safe-area-inset-top,0px)+1rem))] left-1/2 -translate-x-1/2 z-[60] max-w-[calc(100vw-2rem)] text-center px-4 py-2 rounded-full bg-[var(--fm-surface-hover)] border border-[var(--fm-glass-border)] text-xs font-semibold text-[var(--fm-text)] shadow-lg"
        >
          {toastMsg}
        </div>
      )}
    </div>
  );
}

export default App;
