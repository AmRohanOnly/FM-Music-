import { useEffect, useMemo, useState } from 'react';
import {
  Heart,
  Home,
  Library,
  ListMusic,
  Loader2,
  Pause,
  Play,
  Search,
} from 'lucide-react';
import { CURATED_CATALOG, Track, searchCatalog } from './data/musicCatalog';
import { inAppPlayer, InAppPlayerState } from './services/inAppPlayerManager';
import { musicNetworkClient, VisitorSessionState } from './services/musicNetworkClient';
import {
  AccentConfig,
  BaseThemeId,
  FmMusicBackup,
  PlayerCustomization,
  THEMES,
  UserPlaylist,
  applyGlassCustomizationToDocument,
  applyThemeToDocument,
  getStoredAccent,
  loadDownloadedTracks,
  loadLikedTracks,
  loadListeningHistory,
  loadPlayCounts,
  loadPlayerCustomization,
  loadPlaylists,
  loadStoredTheme,
  mergePlaylists,
  mergeUniqueTracks,
  renamePlaylist,
  saveDownloadedTracks,
  saveLikedTracks,
  savePlayerCustomization,
  savePlaylists,
  saveStoredTheme,
  setStoredAccent,
} from './services/libraryStore';
import {
  applyDynamicPaletteToDocument,
  extractArtworkPalette,
} from './services/dynamicColorExtractor';
import {
  AppUpdateCheckResult,
  CURRENT_APP_VERSION,
  WindowsUpdateInstallProgress,
  canUseNativeWindowsUpdater,
  checkAppUpdate,
  fetchDefaultUpdateRepo,
  installWindowsUpdateInApp,
  loadStoredGithubRepo,
  saveStoredGithubRepo,
} from './services/appUpdateService';
import { BUILTIN_EQ_PROFILES } from './services/webAudioEqualizer';
import { TrackArtwork } from './components/TrackArtwork';
import { HomeView } from './components/HomeView';
import { LibraryView } from './components/LibraryView';
import { SearchView } from './components/SearchView';
import { NowPlayingModal } from './components/NowPlayingModal';
import {
  CommunityModal,
  CreatePlaylistModal,
  EqualizerModal,
  ImportPlaylistModal,
  ListeningHistoryModal,
  ProfileSettingsModal,
  SleepTimerModal,
  ThemeStudioModal,
  TrackOptionsModal,
  UpNextQueueModal,
} from './components/OverlayModals';
import { PlaylistPickerModal } from './components/PlaylistPickerModal';
import { PlaylistRenameModal } from './components/PlaylistRenameModal';
import { RestoreMode, SettingsModal } from './components/SettingsModal';

type NavTab = 'home' | 'search' | 'library';

export function App() {
  const isElectron =
    typeof window !== 'undefined' && Boolean((window as any)?.fmDesktop?.isElectron);
  const hasNativeTitleBar =
    typeof window !== 'undefined' && Boolean((window as any)?.fmDesktop?.hasNativeTitleBar);

  const [playerState, setPlayerState] = useState<InAppPlayerState>(() => inAppPlayer.getState());
  const [sessionState, setSessionState] = useState<VisitorSessionState>(() =>
    musicNetworkClient.getVisitorSession()
  );

  const [currentTab, setCurrentTab] = useState<NavTab>('home');
  const [themeId, setThemeId] = useState<BaseThemeId>(() => loadStoredTheme());
  const [accentConfig, setAccentConfig] = useState<AccentConfig>(() => getStoredAccent());
  const [customization, setCustomization] = useState<PlayerCustomization>(() =>
    loadPlayerCustomization()
  );

  const [likedTracks, setLikedTracks] = useState<Track[]>(() => loadLikedTracks());
  const [playlists, setPlaylists] = useState<UserPlaylist[]>(() => loadPlaylists());
  const [downloadedTracks, setDownloadedTracks] = useState<Track[]>(() =>
    loadDownloadedTracks(CURATED_CATALOG)
  );
  const [listeningHistory, setListeningHistory] = useState<Track[]>(() => loadListeningHistory());
  const [playCounts, setPlayCounts] = useState<Record<string, number>>(() => loadPlayCounts());

  // Home mood & Search state
  const [selectedMood, setSelectedMood] = useState<string | null>(null);
  const [moodTracks, setMoodTracks] = useState<Track[]>([]);
  const [isLoadingMood, setIsLoadingMood] = useState(false);

  const [searchQuery, setSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<Track[]>(CURATED_CATALOG);
  const [isSearching, setIsSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);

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

  const [optionsTrack, setOptionsTrack] = useState<Track | null>(null);
  const [playlistPickerTrack, setPlaylistPickerTrack] = useState<Track | null>(null);
  const [renameTarget, setRenameTarget] = useState<UserPlaylist | null>(null);
  const [toastMsg, setToastMsg] = useState<string | null>(null);

  // Updates
  const [githubRepo, setGithubRepo] = useState<string>(() =>
    loadStoredGithubRepo() || 'AmRohanOnly/FM-Music-'
  );
  const [updateResult, setUpdateResult] = useState<AppUpdateCheckResult | null>(null);
  const [updateError, setUpdateError] = useState<string | null>(null);
  const [isCheckingUpdate, setIsCheckingUpdate] = useState(false);
  const [updateInstallProgress, setUpdateInstallProgress] =
    useState<WindowsUpdateInstallProgress | null>(null);
  const [dismissedUpdateBanner, setDismissedUpdateBanner] = useState(false);
  const [dynamicAccentHex, setDynamicAccentHex] = useState<string | null>(null);

  const showToast = (msg: string) => {
    setToastMsg(msg);
  };

  useEffect(() => {
    if (!toastMsg) return;
    const t = setTimeout(() => setToastMsg(null), 2600);
    return () => clearTimeout(t);
  }, [toastMsg]);

  // Subscribe to player engine + history
  useEffect(() => {
    const unsubPlayer = inAppPlayer.subscribe(setPlayerState);
    const unsubHist = inAppPlayer.onHistoryUpdated(() => {
      setListeningHistory(loadListeningHistory());
      setPlayCounts(loadPlayCounts());
    });
    return () => {
      unsubPlayer();
      unsubHist();
    };
  }, []);

  // Desktop keyboard shortcuts
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const isTyping =
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.isContentEditable);
      if (isTyping) return;

      if (e.code === 'Space') {
        e.preventDefault();
        inAppPlayer.togglePlayPause();
      } else if (e.code === 'ArrowRight' && playerState.currentTrack) {
        inAppPlayer.seekTo(playerState.currentTime + 5, true);
      } else if (e.code === 'ArrowLeft' && playerState.currentTrack) {
        inAppPlayer.seekTo(Math.max(0, playerState.currentTime - 5), true);
      } else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        setCurrentTab('search');
      } else if (e.key.toLowerCase() === 'm') {
        inAppPlayer.toggleMute();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [playerState.currentTrack, playerState.currentTime]);

  // Apply base theme & glass customization + Dynamic Palette Extraction
  useEffect(() => {
    const theme = applyThemeToDocument(themeId);
    applyGlassCustomizationToDocument(customization);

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

  // Initialize update repo config & silent background check
  useEffect(() => {
    let mounted = true;
    fetchDefaultUpdateRepo().then((def) => {
      if (!mounted) return;
      const activeRepo = def || loadStoredGithubRepo() || 'AmRohanOnly/FM-Music-';
      setGithubRepo(activeRepo);
      checkAppUpdate(activeRepo, CURRENT_APP_VERSION)
        .then((res) => {
          if (mounted) setUpdateResult(res);
        })
        .catch(() => {});
    });
    return () => {
      mounted = false;
    };
  }, []);

  // Home Mood filter live InnerTube fetch
  useEffect(() => {
    if (!selectedMood) {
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
    const local = searchCatalog(selectedMood);
    setMoodTracks(local.length > 0 ? local : CURATED_CATALOG);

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
  }, [selectedMood]);

  // Search query live InnerTube fetch
  useEffect(() => {
    const trimmed = searchQuery.trim();
    if (!trimmed) {
      setSearchResults(CURATED_CATALOG);
      setIsSearching(false);
      setSearchError(null);
      return;
    }

    let cancelled = false;
    setIsSearching(true);
    setSearchError(null);
    const localMatches = searchCatalog(trimmed);
    setSearchResults(localMatches);

    const timer = setTimeout(() => {
      musicNetworkClient
        .searchOnlineTracks(trimmed)
        .then((remote) => {
          if (!cancelled && remote.length > 0) {
            setSearchResults(remote);
          }
        })
        .catch((err) => {
          if (!cancelled && localMatches.length === 0) {
            setSearchError(err instanceof Error ? err.message : 'Unable to fetch results.');
          }
        })
        .finally(() => {
          if (!cancelled) setIsSearching(false);
        });
    }, 320);

    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [searchQuery]);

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
      ...allPlaylistTracks,
      ...searchResults,
      ...CURATED_CATALOG,
    ]) {
      if (!map.has(t.id)) map.set(t.id, t);
    }
    return Array.from(map.values());
  }, [downloadedTracks, likedTracks, listeningHistory, playlists, searchResults]);

  const handleToggleFavorite = (track: Track) => {
    setLikedTracks((prev) => {
      const exists = prev.some((t) => t.id === track.id);
      const next = exists ? prev.filter((t) => t.id !== track.id) : [track, ...prev];
      saveLikedTracks(next);
      return next;
    });
  };

  const handleToggleDownload = (track: Track) => {
    setDownloadedTracks((prev) => {
      const exists = prev.some((t) => t.id === track.id);
      const next = exists ? prev.filter((t) => t.id !== track.id) : [track, ...prev];
      saveDownloadedTracks(next);
      showToast(exists ? 'Removed from offline library' : 'Saved to Downloaded');
      return next;
    });
  };

  const handleCreatePlaylist = (name: string, initialTrack?: Track) => {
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
  };

  const handleImportPlaylistComplete = (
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
  };

  const handleInstallWindowsUpdate = (downloadUrl: string, version: string) => {
    installWindowsUpdateInApp(downloadUrl, version, setUpdateInstallProgress).catch((e) => {
      showToast(e instanceof Error ? e.message : 'Update installation failed');
    });
  };

  const handleToggleTrackInPlaylist = (playlistId: string, track: Track) => {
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
  };

  const handleUpdateCustomization = (patch: Partial<PlayerCustomization>) => {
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
      return next;
    });
  };

  const handleShareTrack = async (track: Track) => {
    const vid = track.youtubeId || track.id;
    const url = vid ? `https://music.youtube.com/watch?v=${vid}` : '';
    const text = `Listening to "${track.title}" by ${track.artist} on FM Music${url ? `\n${url}` : ''}`;
    try {
      if (navigator.clipboard) {
        await navigator.clipboard.writeText(text);
        showToast('Track link copied to clipboard');
      }
    } catch {
      showToast(track.title);
    }
  };

  const handleOpenExternal = (url: string) => {
    if (!url) return;
    const desktop = (window as any)?.fmDesktop;
    if (desktop?.openExternal) {
      desktop.openExternal(url);
    } else {
      window.open(url, '_blank', 'noopener,noreferrer');
    }
  };

  const handleCheckUpdates = (repoOverride?: string) => {
    const target = repoOverride || githubRepo || 'AmRohanOnly/FM-Music-';
    setIsCheckingUpdate(true);
    setUpdateError(null);
    checkAppUpdate(target, CURRENT_APP_VERSION)
      .then((res) => setUpdateResult(res))
      .catch((e) => setUpdateError(e instanceof Error ? e.message : 'Update check failed'))
      .finally(() => setIsCheckingUpdate(false));
  };

  const activeThemeSpec = THEMES.find((t) => t.id === themeId) || THEMES[0];
  const activeEqName =
    BUILTIN_EQ_PROFILES.find((p) => p.id === customization.equalizer.activeProfileId)?.name ||
    'Custom';

  const progressPct =
    playerState.duration > 0
      ? Math.max(0, Math.min(100, (playerState.currentTime / playerState.duration) * 100))
      : 0;

  return (
    <div className="relative h-screen w-screen overflow-hidden flex flex-col bg-[var(--fm-bg)] text-[var(--fm-text)] select-none">
      {/* Ambient Liquid Mesh Orbs */}
      <div
        aria-hidden="true"
        className="pointer-events-none fixed inset-0 overflow-hidden z-0 transition-opacity duration-500"
        style={{ opacity: customization.ambientOrbsEnabled ? 'var(--fm-orb-opacity, 0.55)' : 0 }}
      >
        <div
          className="fm-orb-animate absolute -top-28 -left-24 w-[420px] h-[420px] rounded-full blur-[96px]"
          style={{ background: 'radial-gradient(circle, var(--fm-orb-1) 0%, transparent 72%)' }}
        />
        <div
          className="fm-orb-animate absolute -bottom-32 -right-24 w-[460px] h-[460px] rounded-full blur-[110px]"
          style={{
            background: 'radial-gradient(circle, var(--fm-orb-2) 0%, transparent 72%)',
            animationDelay: '-7s',
          }}
        />
      </div>

      {/* Custom Windows Electron Drag Bar (hidden when native Win32 dark titlebar is used) */}
      {isElectron && !hasNativeTitleBar && (
        <div
          className="relative z-10 h-9 shrink-0 px-4 flex items-center gap-2 border-b border-[var(--fm-glass-border)] bg-black/80 backdrop-blur-md"
          style={{ WebkitAppRegion: 'drag' } as any}
        >
          <img src="/app-icon.svg" alt="" className="w-4 h-4 rounded" />
          <span className="text-[11px] font-bold tracking-wide text-[var(--fm-text-muted)]">
            FM Music
          </span>
        </div>
      )}

      {/* Main Content Area */}
      <main className="relative z-10 flex-1 min-h-0 overflow-hidden">
        {currentTab === 'home' && (
          <HomeView
            catalogTracks={CURATED_CATALOG}
            favoriteTracks={likedTracks}
            listeningHistory={listeningHistory}
            suggestedTracks={playerState.suggestedTracks}
            currentTrack={playerState.currentTrack}
            isPlaying={playerState.isPlaying}
            autoplayEnabled={playerState.autoplayEnabled}
            selectedMood={selectedMood}
            moodTracks={moodTracks}
            isLoadingMood={isLoadingMood}
            updateAvailable={Boolean(updateResult?.updateAvailable)}
            onSelectMood={setSelectedMood}
            onPlayTrack={(track, queue) => inAppPlayer.playTrack(track, queue)}
            onEnqueueTrack={(track) => inAppPlayer.enqueueTrack(track)}
            onToggleAutoplay={() => inAppPlayer.toggleAutoplay()}
            onShuffleMix={(pool) => {
              const source = pool.length > 0 ? pool : CURATED_CATALOG;
              const mix = [...source].sort(() => Math.random() - 0.5);
              if (mix.length > 0) {
                inAppPlayer.setShuffleMode('smart');
                inAppPlayer.playTrack(mix[0], mix);
              }
            }}
            onOpenNowPlaying={() => setShowNowPlaying(true)}
            onOpenImportPlaylist={() => setShowImportPlaylist(true)}
            onOpenTrackOptions={setOptionsTrack}
            onOpenHistory={() => setShowHistory(true)}
            onOpenCommunity={() => setShowCommunity(true)}
            onOpenProfile={() => setShowProfile(true)}
            onRunMoodSearch={(q) => {
              setSearchQuery(q);
              setCurrentTab('search');
            }}
          />
        )}

        {currentTab === 'search' && (
          <SearchView
            query={searchQuery}
            isSearching={isSearching}
            searchError={searchError}
            results={searchResults}
            favoriteIds={favoriteIds}
            activeTrackId={playerState.currentTrack?.id}
            onQueryChange={setSearchQuery}
            onSubmitSearch={setSearchQuery}
            onClearQuery={() => setSearchQuery('')}
            onPlayTrack={(track, queue) => inAppPlayer.playTrack(track, queue)}
            onToggleFavorite={handleToggleFavorite}
            onOpenTrackOptions={setOptionsTrack}
          />
        )}

        {currentTab === 'library' && (
          <LibraryView
            allKnownTracks={allKnownTracks}
            favoriteTracks={likedTracks}
            downloadedTracks={downloadedTracks}
            listeningHistory={listeningHistory}
            playCounts={playCounts}
            userPlaylists={playlists}
            activeTrackId={playerState.currentTrack?.id}
            onPlayTrack={(track, queue) => inAppPlayer.playTrack(track, queue)}
            onOpenTrackOptions={setOptionsTrack}
            onCreatePlaylistClick={() => setShowCreatePlaylist(true)}
            onImportPlaylistClick={() => setShowImportPlaylist(true)}
            onRenamePlaylistClick={setRenameTarget}
            onDeletePlaylistClick={(pl) => {
              setPlaylists((prev) => {
                const next = prev.filter((x) => x.id !== pl.id);
                savePlaylists(next);
                return next;
              });
              showToast(`Deleted "${pl.name}"`);
            }}
            onOpenProfileClick={() => setShowProfile(true)}
          />
        )}
      </main>

      {/* Bottom Dock: Floating Mini-Player + 3-Tab Material 3 / Liquid Glass Navigation */}
      <div
        className={`relative z-10 shrink-0 ${
          themeId === 'apple-liquid-glass' ? 'bg-transparent' : 'bg-[var(--fm-bg)]'
        }`}
      >
        {playerState.currentTrack && (
          <div className="px-3 md:px-6 pb-1.5">
            <div
              onClick={() => setShowNowPlaying(true)}
              className={`rounded-[22px] border border-[var(--fm-glass-border)] shadow-2xl overflow-hidden cursor-pointer transition ${
                themeId === 'apple-liquid-glass' ? 'fm-liquid-glass' : 'glass-surface'
              }`}
              style={
                themeId === 'apple-liquid-glass'
                  ? undefined
                  : { backgroundColor: 'var(--fm-player-bg)' }
              }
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
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      setShowQueue(true);
                    }}
                    title="Up Next Queue"
                    className="w-9 h-9 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-white hover:bg-white/10 transition"
                  >
                    <ListMusic className="w-[18px] h-[18px]" />
                  </button>

                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      handleToggleFavorite(playerState.currentTrack!);
                    }}
                    title="Favorite"
                    className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-white/10 transition"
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
                    onClick={(e) => {
                      e.stopPropagation();
                      inAppPlayer.togglePlayPause();
                    }}
                    className="w-9 h-9 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shadow ml-1 hover:brightness-105 transition"
                  >
                    {playerState.isBuffering ? (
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
              <div className="h-[2.5px] w-full bg-white/10">
                <div
                  className="h-full bg-[var(--fm-accent)] transition-[width] duration-300"
                  style={{ width: `${progressPct}%` }}
                />
              </div>
            </div>
          </div>
        )}

        {/* Material 3 / Liquid Glass 3-Tab Bottom Navigation Bar */}
        <nav
          className={
            themeId === 'apple-liquid-glass'
              ? 'mx-3 md:mx-6 mb-2.5 rounded-[24px] fm-liquid-glass px-4 py-2 flex items-center justify-around'
              : 'border-t border-[var(--fm-glass-border)] bg-[var(--fm-header-bg)] backdrop-blur-xl px-4 py-2 flex items-center justify-around'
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
            return (
              <button
                key={id}
                onClick={() => setCurrentTab(id)}
                className="flex flex-col items-center gap-1 flex-1 max-w-[140px] py-0.5 group"
              >
                <div
                  className={`w-16 h-8 rounded-full flex items-center justify-center transition ${
                    selected
                      ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]'
                      : 'text-[var(--fm-text-muted)] group-hover:text-white'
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
        <NowPlayingModal
          state={playerState}
          isFavorite={favoriteIds.has(playerState.currentTrack.id)}
          eqActive={customization.equalizer.activeProfileId !== 'flat'}
          onDismiss={() => setShowNowPlaying(false)}
          onTogglePlay={() => inAppPlayer.togglePlayPause()}
          onSeek={(sec, isFinal = true) => inAppPlayer.seekTo(sec, isFinal)}
          onNext={() => inAppPlayer.next()}
          onPrev={() => inAppPlayer.prev()}
          onToggleShuffle={() => inAppPlayer.toggleShuffle()}
          onCycleRepeat={() => inAppPlayer.cycleRepeatMode()}
          onOpenSleepTimer={() => setShowSleepTimer(true)}
          onOpenEqualizer={() => setShowEqualizer(true)}
          onOpenQueue={() => setShowQueue(true)}
          onToggleFavorite={() => handleToggleFavorite(playerState.currentTrack!)}
          onShareTrack={handleShareTrack}
          onOpenOverflowMenu={setOptionsTrack}
          onRetryTrack={() => inAppPlayer.retryCurrentTrack()}
        />
      )}

      {showQueue && (
        <UpNextQueueModal
          state={playerState}
          onPlayQueueIndex={(idx) => {
            const target = playerState.queue[idx];
            if (target) inAppPlayer.playTrack(target, playerState.queue);
          }}
          onPlaySuggestion={(t) => inAppPlayer.playSuggestedTrack(t)}
          onEnqueueSuggestion={(t) => inAppPlayer.enqueueTrack(t)}
          onToggleAutoplay={() => inAppPlayer.toggleAutoplay()}
          onClose={() => setShowQueue(false)}
        />
      )}

      {showHistory && (
        <ListeningHistoryModal
          historyTracks={listeningHistory}
          playCounts={playCounts}
          onPlayTrack={(t, q) => inAppPlayer.playTrack(t, q)}
          onOpenTrackOptions={setOptionsTrack}
          onClose={() => setShowHistory(false)}
        />
      )}

      {showCommunity && (
        <CommunityModal
          tracks={[...playerState.suggestedTracks, ...CURATED_CATALOG]}
          currentTrack={playerState.currentTrack}
          sessionState={sessionState}
          onPlayTrack={(t, q) => inAppPlayer.playTrack(t, q)}
          onShareTrack={handleShareTrack}
          onClose={() => setShowCommunity(false)}
        />
      )}

      {showProfile && (
        <ProfileSettingsModal
          sessionState={sessionState}
          historyCount={listeningHistory.length}
          totalPlays={Object.values(playCounts).reduce((a, b) => a + b, 0)}
          favoriteCount={likedTracks.length}
          downloadCount={downloadedTracks.length}
          dynamicColorEnabled={customization.dynamicColorEnabled}
          themeName={activeThemeSpec.name}
          eqProfileName={activeEqName}
          appVersion={CURRENT_APP_VERSION}
          updateResult={updateResult}
          updateInstallProgress={updateInstallProgress}
          isCheckingUpdate={isCheckingUpdate}
          githubRepo={githubRepo}
          onSaveGithubRepo={(r) => {
            saveStoredGithubRepo(r);
            setGithubRepo(r);
          }}
          onCheckUpdates={() => handleCheckUpdates()}
          onInstallWindowsUpdate={handleInstallWindowsUpdate}
          onOpenReleaseDownload={handleOpenExternal}
          onRefreshVisitorSession={() => setSessionState(musicNetworkClient.startVisitorSession())}
          onToggleDynamicColor={(enabled) =>
            handleUpdateCustomization({ dynamicColorEnabled: enabled })
          }
          onOpenThemeStudio={() => setShowThemeStudio(true)}
          onOpenEqualizer={() => setShowEqualizer(true)}
          onOpenFullBackupSettings={() => setShowBackupSettings(true)}
          onClose={() => setShowProfile(false)}
        />
      )}

      {showEqualizer && (
        <EqualizerModal
          config={customization.equalizer}
          onChangeConfig={(eq) => handleUpdateCustomization({ equalizer: eq })}
          onClose={() => setShowEqualizer(false)}
        />
      )}

      {optionsTrack && (
        <TrackOptionsModal
          track={optionsTrack}
          isFavorite={favoriteIds.has(optionsTrack.id)}
          isDownloaded={downloadedIds.has(optionsTrack.id)}
          onPlayNow={() => inAppPlayer.playTrack(optionsTrack, [optionsTrack])}
          onAddToQueue={() => {
            inAppPlayer.enqueueTrack(optionsTrack);
            showToast(`Added "${optionsTrack.title}" to queue`);
          }}
          onToggleFavorite={() => handleToggleFavorite(optionsTrack)}
          onToggleDownload={() => handleToggleDownload(optionsTrack)}
          onAddToPlaylist={() => setPlaylistPickerTrack(optionsTrack)}
          onShare={() => handleShareTrack(optionsTrack)}
          onClose={() => setOptionsTrack(null)}
        />
      )}

      {showThemeStudio && (
        <ThemeStudioModal
          currentThemeId={themeId}
          accentConfig={accentConfig}
          dynamicColorEnabled={customization.dynamicColorEnabled}
          onToggleDynamicColor={(enabled) =>
            handleUpdateCustomization({ dynamicColorEnabled: enabled })
          }
          onSelectTheme={(id) => {
            setThemeId(id);
            saveStoredTheme(id);
            applyThemeToDocument(id);
          }}
          onSelectAccent={(presetId) => {
            const nextAcc: AccentConfig = { mode: 'preset', presetId };
            setAccentConfig(nextAcc);
            setStoredAccent(nextAcc);
            handleUpdateCustomization({ dynamicColorEnabled: false });
          }}
          onClose={() => setShowThemeStudio(false)}
        />
      )}

      {showSleepTimer && (
        <SleepTimerModal
          remainingSec={playerState.sleepTimerRemainingSec}
          onSetMinutes={(mins) => {
            inAppPlayer.setSleepTimer(mins);
            showToast(`Sleep timer set for ${mins} minutes`);
          }}
          onCancel={() => inAppPlayer.setSleepTimer(null)}
          onClose={() => setShowSleepTimer(false)}
        />
      )}

      {showCreatePlaylist && (
        <CreatePlaylistModal
          onCreate={(name) => handleCreatePlaylist(name)}
          onClose={() => setShowCreatePlaylist(false)}
        />
      )}

      {showImportPlaylist && (
        <ImportPlaylistModal
          onImportComplete={handleImportPlaylistComplete}
          onClose={() => setShowImportPlaylist(false)}
        />
      )}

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

      <PlaylistRenameModal
        isOpen={Boolean(renameTarget)}
        onClose={() => setRenameTarget(null)}
        playlistId={renameTarget?.id || ''}
        currentName={renameTarget?.name || ''}
        onRename={(id, newName) => {
          setPlaylists(renamePlaylist(id, newName));
        }}
      />

      <SettingsModal
        isOpen={showBackupSettings}
        onClose={() => setShowBackupSettings(false)}
        currentTheme={themeId}
        onSelectTheme={(id) => {
          setThemeId(id);
          saveStoredTheme(id);
          applyThemeToDocument(id);
        }}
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
          }
          showToast('Backup restored');
        }}
        onOpenDiagnostics={() => {}}
        onNotify={showToast}
        githubRepo={githubRepo}
        onSaveGithubRepo={(r) => {
          saveStoredGithubRepo(r);
          setGithubRepo(r);
        }}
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

      {updateResult?.updateAvailable && !dismissedUpdateBanner && canUseNativeWindowsUpdater() && (
        <div className="fixed top-4 right-4 z-[55] max-w-xs rounded-[18px] fm-liquid-glass border border-[var(--fm-accent-border)] p-3.5 shadow-2xl space-y-2">
          <div className="flex items-start justify-between gap-2">
            <div>
              <div className="text-xs font-bold text-[var(--fm-accent)]">
                FM Music v{updateResult.latestVersion} Ready
              </div>
              <div className="text-[11px] text-[var(--fm-text-muted)]">
                1-click silent update without browser downloads
              </div>
            </div>
            <button
              onClick={() => setDismissedUpdateBanner(true)}
              className="text-xs text-[var(--fm-text-muted)] hover:text-white px-1"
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
              <div className="h-1.5 w-full rounded-full bg-white/10 overflow-hidden">
                <div
                  className="h-full bg-[var(--fm-accent)] transition-all"
                  style={{ width: `${updateInstallProgress.percent}%` }}
                />
              </div>
            </div>
          ) : (
            updateResult.apkDownloadUrl && (
              <button
                onClick={() =>
                  handleInstallWindowsUpdate(
                    updateResult.apkDownloadUrl!,
                    updateResult.latestVersion
                  )
                }
                className="w-full py-1.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold hover:brightness-105 transition cursor-pointer"
              >
                Update & Restart Now
              </button>
            )
          )}
        </div>
      )}

      {toastMsg && (
        <div className="fixed top-12 left-1/2 -translate-x-1/2 z-[60] px-4 py-2 rounded-full bg-[var(--fm-surface-hover)] border border-[var(--fm-glass-border)] text-xs font-semibold text-[var(--fm-text)] shadow-xl">
          {toastMsg}
        </div>
      )}
    </div>
  );
}

export default App;
