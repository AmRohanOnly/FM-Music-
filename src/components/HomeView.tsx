import { useMemo, useState } from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Clock,
  Dices,
  Disc3,
  History,
  MoreVertical,
  Plus,
  Shuffle,
  Smartphone,
  User,
  Users,
  X,
} from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { ChartsRegionCode, DailyMixSpec, ResumeProgressEntry } from '../services/libraryStore';
import { TrackArtwork } from './TrackArtwork';
import {
  SpotifyBadge,
  SpotifyMode,
  SuggestedPicksSection,
  TrackWithSource,
  isSpotifyTrack,
} from './SpotifySuggestionsSection';

const HOME_MOOD_FILTERS = [
  'Energize',
  'Chill',
  'Workout',
  'Focus',
  'Party',
  'Commute',
  'Feel good',
  'Romance',
];

const MOOD_GENRE_TILES = [
  { title: 'Hindi Hits', query: 'Arijit Singh Hindi hits', color: '#E06D85' },
  { title: 'Feel good', query: 'feel good upbeat pop', color: '#E0A95B' },
  { title: 'Chill Vibes', query: 'chill lofi beats', color: '#5DBB9E' },
  { title: 'Romance', query: 'romantic Bollywood songs', color: '#D882A3' },
  { title: 'Energize', query: 'workout phonk energize', color: '#78BE5B' },
  { title: 'Podcasts', query: 'music podcast episode', color: '#6FB5DB' },
  { title: 'Punjabi Pulse', query: 'Punjabi hits Karan Aujla', color: '#DF8B64' },
  { title: 'Focus', query: 'deep focus ambient instrumental', color: '#8E8E93' },
  { title: 'Late Night', query: 'late night midnight slow', color: '#9D88D9' },
  { title: 'Indie Gems', query: 'indie acoustic warm', color: '#5AB6AF' },
  { title: 'Commute', query: 'drive commute synthwave', color: '#C9B85B' },
  { title: 'Party', query: 'party dance club mix', color: '#DF6478' },
];

type SpeedDialSlot =
  | { kind: 'track'; track: Track }
  | { kind: 'randomize' };

interface HomeViewProps {
  catalogTracks: Track[];
  isLoadingHome?: boolean;
  favoriteTracks: Track[];
  listeningHistory: Track[];
  suggestedTracks: Track[];
  spotifyTracks?: TrackWithSource[];
  spotifyConfigured?: boolean;
  spotifyMode?: SpotifyMode;
  spotifyPlaylist?: string;
  isLoadingSpotify?: boolean;
  onRefreshSpotify?: () => void;
  hasDesktopHeader?: boolean;
  continueListening?: ResumeProgressEntry[];
  onRepeatTracks?: Track[];
  forgottenFavorites?: Track[];
  dailyMixes?: DailyMixSpec[];
  followedArtists?: string[];
  chartsRegion?: ChartsRegionCode;
  regionalCharts?: Track[];
  isLoadingCharts?: boolean;
  showContinueListening?: boolean;
  showPersonalMixes?: boolean;
  showRegionalCharts?: boolean;
  showMoodTiles?: boolean;
  onSelectChartsRegion?: (region: ChartsRegionCode) => void;
  onResumeTrack?: (entry: ResumeProgressEntry) => void;
  onDismissContinue?: (trackId: string) => void;
  currentTrack: Track | null;
  isPlaying: boolean;
  autoplayEnabled: boolean;
  selectedMood: string | null;
  moodTracks: Track[];
  isLoadingMood: boolean;
  updateAvailable: boolean;
  onSelectMood: (mood: string | null) => void;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onEnqueueTrack: (track: Track) => void;
  onToggleAutoplay: () => void;
  onShuffleMix: (pool: Track[]) => void;
  onOpenNowPlaying: () => void;
  onOpenImportPlaylist: () => void;
  onFocusSearch?: () => void;
  onOpenTrackOptions: (track: Track) => void;
  onOpenHistory: () => void;
  onOpenCommunity: () => void;
  onOpenProfile: () => void;
  onInstallApp?: () => void;
  onRunMoodSearch: (query: string) => void;
}

export function HomeView({
  catalogTracks,
  isLoadingHome = false,
  favoriteTracks,
  listeningHistory,
  suggestedTracks,
  spotifyTracks = [],
  spotifyConfigured = false,
  spotifyMode = 'none',
  spotifyPlaylist,
  isLoadingSpotify = false,
  onRefreshSpotify,
  hasDesktopHeader = false,
  continueListening = [],
  onRepeatTracks = [],
  forgottenFavorites = [],
  dailyMixes = [],
  followedArtists = [],
  chartsRegion = 'ZZ',
  regionalCharts = [],
  isLoadingCharts = false,
  showContinueListening = true,
  showPersonalMixes = true,
  showRegionalCharts = true,
  showMoodTiles = true,
  onSelectChartsRegion,
  onResumeTrack,
  onDismissContinue,
  currentTrack,
  isPlaying,
  autoplayEnabled,
  selectedMood,
  moodTracks,
  isLoadingMood,
  updateAvailable,
  onSelectMood,
  onPlayTrack,
  onEnqueueTrack,
  onToggleAutoplay,
  onShuffleMix,
  onOpenNowPlaying,
  onOpenImportPlaylist,
  onFocusSearch,
  onOpenTrackOptions,
  onOpenHistory,
  onOpenCommunity,
  onOpenProfile,
  onInstallApp,
  onRunMoodSearch,
}: HomeViewProps) {
  const [speedDialPage, setSpeedDialPage] = useState(0);
  const [trendingPage, setTrendingPage] = useState(0);

  const combinedPool = useMemo(() => {
    const map = new Map<string, Track>();
    for (const t of [...listeningHistory, ...favoriteTracks, ...suggestedTracks, ...catalogTracks]) {
      if (t && t.id && !map.has(t.id)) map.set(t.id, t);
    }
    return Array.from(map.values());
  }, [catalogTracks, favoriteTracks, listeningHistory, suggestedTracks]);

  const speedDialPages = useMemo(() => {
    const p1Tracks = combinedPool.slice(0, 8);
    const p1: SpeedDialSlot[] = [
      ...p1Tracks.map((track): SpeedDialSlot => ({ kind: 'track', track })),
      { kind: 'randomize' },
    ];
    const remaining = combinedPool.slice(8);
    const pages: SpeedDialSlot[][] = [p1];
    for (let i = 0; i < remaining.length && pages.length < 3; i += 9) {
      pages.push(remaining.slice(i, i + 9).map((track) => ({ kind: 'track', track })));
    }
    return pages;
  }, [combinedPool]);

  const safeSpeedPage = Math.min(speedDialPage, Math.max(0, speedDialPages.length - 1));
  const activeSpeedSlots = speedDialPages[safeSpeedPage] || [];

  const quickPicks = useMemo(() => {
    if (selectedMood && moodTracks.length > 0) return moodTracks;
    return catalogTracks;
  }, [catalogTracks, moodTracks, selectedMood]);

  const trendingPages = useMemo(() => {
    const chartSource = regionalCharts.length > 0 ? regionalCharts : combinedPool;
    const base =
      selectedMood === 'Podcasts' && moodTracks.length > 0
        ? moodTracks
        : Array.from(
            new Map(
              [...chartSource, ...combinedPool.filter((t) => t.isPodcast)].map((t) => [t.id, t])
            ).values()
          );
    const limited = base.slice(0, 12);
    const chunks: Track[][] = [];
    for (let i = 0; i < limited.length; i += 3) {
      chunks.push(limited.slice(i, i + 3));
    }
    return chunks.length > 0 ? chunks : [[]];
  }, [combinedPool, moodTracks, regionalCharts, selectedMood]);

  const safeTrendingPage = Math.min(trendingPage, Math.max(0, trendingPages.length - 1));

  return (
    <div className="relative h-full overflow-y-auto px-4 sm:px-6 md:px-8 pt-4 pb-[calc(13.5rem+env(safe-area-inset-bottom,0px))] md:pb-[calc(9.5rem+env(safe-area-inset-bottom,0px))]">
      <div className="max-w-[1440px] mx-auto">
        {/* Top Header Bar */}
        <div className="flex items-center justify-between gap-3 mb-4">
          <h1 className="text-2xl sm:text-[28px] font-semibold tracking-tight text-[var(--fm-text)]">
            Home
          </h1>
          <div className={`flex items-center gap-2 shrink-0 ${hasDesktopHeader ? 'md:hidden' : ''}`}>
            {onInstallApp && (
              <button
                type="button"
                onClick={onInstallApp}
                title="Install FM Music Shortcut"
                className="h-9 px-3.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold flex items-center gap-1.5 cursor-pointer hover:brightness-105 transition-[filter]"
              >
                <Smartphone className="w-3.5 h-3.5" />
                <span>Install</span>
              </button>
            )}
            <button
              type="button"
              onClick={onOpenHistory}
              aria-label="Listening history"
              title="Listening history"
              className="w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition-colors cursor-pointer"
            >
              <History className="w-[18px] h-[18px]" />
            </button>
            <button
              type="button"
              onClick={onOpenCommunity}
              aria-label="Community picks"
              title="Community picks"
              className="w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition-colors cursor-pointer"
            >
              <Users className="w-[18px] h-[18px]" />
            </button>
            <button
              type="button"
              onClick={onOpenProfile}
              aria-label="Profile and settings"
              title="Profile and settings"
              className="relative w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition-colors cursor-pointer"
            >
              <User className="w-[18px] h-[18px]" />
              {updateAvailable && (
                <span
                  aria-label="Update available"
                  className="absolute top-1 right-1 w-2 h-2 rounded-full bg-[var(--fm-accent)]"
                />
              )}
            </button>
          </div>
        </div>

        {/* Horizontal Mood / Genre Pills */}
        <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-5 no-scrollbar">
          {HOME_MOOD_FILTERS.map((mood) => {
            const isSelected = selectedMood === mood;
            return (
              <button
                key={mood}
                type="button"
                onClick={() => onSelectMood(isSelected ? null : mood)}
                className={`shrink-0 h-8 px-3.5 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                  isSelected
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                    : 'bg-[var(--fm-surface-card)] text-[var(--fm-text)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
                }`}
              >
                {mood}
              </button>
            );
          })}
        </div>

        {/* Active Mood Banner */}
        {selectedMood && (
          <div className="mb-6 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 flex items-center justify-between gap-4">
            <div className="min-w-0">
              <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                {selectedMood} mix
              </div>
              <div className="text-xs text-[var(--fm-text-muted)] tabular-nums">
                {isLoadingMood ? 'Loading tracks...' : `${quickPicks.length} tracks`}
              </div>
            </div>
            {isLoadingMood ? (
              <div className="w-4 h-4 rounded-full border-2 border-[var(--fm-accent)] border-t-transparent animate-spin shrink-0" />
            ) : (
              <button
                type="button"
                onClick={() => onShuffleMix(quickPicks)}
                className="shrink-0 h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
              >
                Play mix
              </button>
            )}
          </div>
        )}

        {/* Spotlight Panel */}
        <section className="mb-7 rounded-2xl p-4 sm:p-5 bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)]">
          <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
            <div className="flex items-center gap-4 min-w-0">
              {currentTrack ? (
                <div className="w-16 h-16 md:w-[72px] md:h-[72px] rounded-xl overflow-hidden shrink-0 border border-[var(--fm-glass-border)]">
                  <TrackArtwork
                    src={currentTrack.thumbnail}
                    alt={currentTrack.title}
                    className="w-full h-full"
                  />
                </div>
              ) : (
                <div className="w-16 h-16 md:w-[72px] md:h-[72px] rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] flex items-center justify-center shrink-0">
                  <Disc3 className="w-7 h-7 text-[var(--fm-text-muted)]" />
                </div>
              )}
              <div className="min-w-0">
                <div className="flex items-center gap-1.5 text-xs font-medium text-[var(--fm-text-muted)] mb-0.5">
                  {currentTrack && isPlaying && (
                    <span className="w-1.5 h-1.5 rounded-full bg-[var(--fm-accent)] shrink-0" />
                  )}
                  <span>
                    {currentTrack ? (isPlaying ? 'Now playing' : 'Paused') : 'Ready to play'}
                  </span>
                </div>
                <div className="text-lg sm:text-xl font-semibold tracking-tight text-[var(--fm-text)] truncate">
                  {currentTrack ? currentTrack.title : 'Start your session'}
                </div>
                <div className="text-xs sm:text-[13px] text-[var(--fm-text-muted)] truncate mt-0.5">
                  {currentTrack
                    ? currentTrack.artist || 'Unknown artist'
                    : 'Play from your library, search tracks, or import a playlist'}
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-2 shrink-0">
              {currentTrack && (
                <button
                  type="button"
                  onClick={onOpenNowPlaying}
                  className="h-9 px-4 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold hover:brightness-105 transition-[filter] cursor-pointer"
                >
                  Open player
                </button>
              )}
              <button
                type="button"
                onClick={() => onShuffleMix(combinedPool)}
                className="h-9 px-3.5 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-xs font-medium text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors flex items-center gap-1.5 cursor-pointer"
              >
                <Shuffle className="w-3.5 h-3.5 text-[var(--fm-text-muted)]" />
                <span>Shuffle</span>
              </button>
              <button
                type="button"
                onClick={onOpenImportPlaylist}
                className="h-9 px-3.5 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-xs font-medium text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors flex items-center gap-1.5 cursor-pointer"
              >
                <Plus className="w-3.5 h-3.5 text-[var(--fm-text-muted)]" />
                <span>Import playlist</span>
              </button>
            </div>
          </div>
        </section>

        {/* Speed Dial Section */}
        {combinedPool.length > 0 ? (
          <section className="mb-8">
            <div className="flex items-center justify-between gap-3 mb-3">
              <div>
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                  Speed dial
                </h2>
                <p className="text-xs text-[var(--fm-text-muted)]">
                  {listeningHistory.length > 0 ? 'Recently played' : 'Trending now'}
                </p>
              </div>
              {speedDialPages.length > 1 && (
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    aria-label="Previous speed dial page"
                    onClick={() =>
                      setSpeedDialPage(
                        (safeSpeedPage - 1 + speedDialPages.length) % speedDialPages.length
                      )
                    }
                    className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                  >
                    <ChevronLeft className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    aria-label="Next speed dial page"
                    onClick={() => setSpeedDialPage((safeSpeedPage + 1) % speedDialPages.length)}
                    className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                  >
                    <ChevronRight className="w-4 h-4" />
                  </button>
                </div>
              )}
            </div>

            <div className="grid grid-cols-3 lg:grid-cols-9 gap-2.5 sm:gap-3">
              {activeSpeedSlots.map((slot, idx) => {
                if (slot.kind === 'randomize') {
                  return (
                    <button
                      key={`sd_rand_${idx}`}
                      type="button"
                      onClick={() => onShuffleMix(combinedPool)}
                      className="relative aspect-square rounded-2xl overflow-hidden bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex flex-col items-center justify-center gap-1.5 transition-colors cursor-pointer"
                    >
                      <Dices className="w-6 h-6 text-[var(--fm-accent)]" />
                      <span className="text-[11px] font-medium text-[var(--fm-text)]">
                        Shuffle mix
                      </span>
                    </button>
                  );
                }

                const t = slot.track;
                const isActive = currentTrack?.id === t.id;
                return (
                  <div
                    key={`sd_${t.id}_${idx}`}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(t, [t])}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(t, [t]);
                      }
                    }}
                    className={`group relative aspect-square rounded-2xl overflow-hidden cursor-pointer bg-[var(--fm-surface-card)] border transition-colors ${
                      isActive
                        ? 'border-2 border-[var(--fm-accent)]'
                        : 'border-[var(--fm-glass-border)] hover:border-[var(--fm-accent-border)]'
                    }`}
                  >
                    <TrackArtwork src={t.thumbnail} alt={t.title} className="w-full h-full" />
                    <div
                      className="absolute inset-0 pointer-events-none"
                      style={{
                        background:
                          'linear-gradient(180deg, rgba(0,0,0,0.08) 0%, rgba(0,0,0,0.18) 45%, rgba(0,0,0,0.82) 100%)',
                      }}
                    />
                    <button
                      type="button"
                      aria-label={`Options for ${t.title}`}
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(t);
                      }}
                      title="Track options"
                      className="fm-hover-reveal absolute top-1.5 right-1.5 w-7 h-7 rounded-full bg-black/55 flex items-center justify-center text-white/85 hover:text-white transition-opacity cursor-pointer"
                    >
                      <MoreVertical className="w-3.5 h-3.5" />
                    </button>
                    <div className="absolute bottom-2 left-2.5 right-2.5 text-left">
                      <div className="text-xs font-medium text-white leading-tight line-clamp-2">
                        {t.title}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>

            {speedDialPages.length > 1 && (
              <div className="flex items-center justify-center gap-1.5 mt-3">
                {speedDialPages.map((_, i) => (
                  <button
                    key={i}
                    type="button"
                    aria-label={`Speed dial page ${i + 1}`}
                    onClick={() => setSpeedDialPage(i)}
                    className={`h-1.5 rounded-full transition-[width,background-color] cursor-pointer ${
                      i === safeSpeedPage
                        ? 'w-5 bg-[var(--fm-accent)]'
                        : 'w-1.5 bg-[var(--fm-text-muted)]/35 hover:bg-[var(--fm-text-muted)]/60'
                    }`}
                  />
                ))}
              </div>
            )}
          </section>
        ) : isLoadingHome ? (
          <section className="mb-8" aria-busy="true" aria-label="Loading tracks">
            <div className="mb-3">
              <div className="h-5 w-28 rounded bg-[var(--fm-surface-card)]" />
              <div className="h-3 w-24 rounded bg-[var(--fm-surface-card)] mt-1.5" />
            </div>
            <div className="grid grid-cols-3 lg:grid-cols-9 gap-2.5 sm:gap-3">
              {Array.from({ length: 9 }).map((_, idx) => (
                <div
                  key={idx}
                  className="aspect-square rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)]"
                />
              ))}
            </div>
          </section>
        ) : (
          <section className="mb-8 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
            <div>
              <h2 className="text-base font-semibold text-[var(--fm-text)]">No recent tracks yet</h2>
              <p className="text-xs text-[var(--fm-text-muted)] mt-1">
                Search for a song or artist, pick a mood, or import a playlist
              </p>
            </div>
            {onFocusSearch && (
              <button
                type="button"
                onClick={onFocusSearch}
                className="h-9 px-4 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold cursor-pointer shrink-0"
              >
                Search music
              </button>
            )}
          </section>
        )}

        {/* Quick Picks (4-row swipeable YouTube Music-style grid) */}
        {combinedPool.length >= 4 && (
          <section className="mb-8">
            <div className="flex items-center justify-between gap-3 mb-3">
              <div>
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                  Quick picks
                </h2>
                <p className="text-xs text-[var(--fm-text-muted)]">
                  Tap to start instant radio
                </p>
              </div>
              {followedArtists.length > 0 && (
                <div className="hidden sm:flex items-center gap-1.5 overflow-hidden">
                  {followedArtists.slice(0, 3).map((artist) => (
                    <button
                      key={`fa_${artist}`}
                      type="button"
                      onClick={() => onRunMoodSearch(artist)}
                      className="px-2.5 py-1 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[11px] font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:border-[var(--fm-accent-border)] transition-colors cursor-pointer truncate max-w-[120px]"
                    >
                      {artist}
                    </button>
                  ))}
                </div>
              )}
            </div>
            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar snap-x snap-mandatory">
              {Array.from({ length: Math.ceil(Math.min(combinedPool.length, 16) / 4) }).map((_, colIdx) => {
                const colTracks = combinedPool.slice(colIdx * 4, colIdx * 4 + 4);
                return (
                  <div
                    key={`qp_col_${colIdx}`}
                    className="w-[290px] sm:w-[320px] shrink-0 snap-start flex flex-col gap-1.5"
                  >
                    {colTracks.map((t) => {
                      const isActive = currentTrack?.id === t.id;
                      return (
                        <div
                          key={`qp_${t.id}`}
                          role="button"
                          tabIndex={0}
                          onClick={() => onPlayTrack(t, combinedPool)}
                          onKeyDown={(e) => {
                            if (e.key === 'Enter' || e.key === ' ') {
                              e.preventDefault();
                              onPlayTrack(t, combinedPool);
                            }
                          }}
                          className={`group flex items-center gap-3 p-1.5 rounded-xl cursor-pointer transition-colors ${
                            isActive
                              ? 'bg-[var(--fm-accent-subtle)]'
                              : 'hover:bg-[var(--fm-surface-card)]'
                          }`}
                        >
                          <TrackArtwork
                            src={t.thumbnail}
                            alt={t.title}
                            className="w-11 h-11 rounded-lg shrink-0"
                          />
                          <div className="flex-1 min-w-0">
                            <div
                              className={`text-sm font-medium truncate ${
                                isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                              }`}
                            >
                              {t.title}
                            </div>
                            <div className="text-xs text-[var(--fm-text-muted)] truncate">
                              {t.artist}
                            </div>
                          </div>
                          <button
                            type="button"
                            aria-label={`Options for ${t.title}`}
                            onClick={(e) => {
                              e.stopPropagation();
                              onOpenTrackOptions(t);
                            }}
                            className="fm-hover-reveal w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer shrink-0"
                          >
                            <MoreVertical className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      );
                    })}
                  </div>
                );
              })}
            </div>
          </section>
        )}

        {/* Daily Mixes */}
        {showPersonalMixes && dailyMixes.length > 0 && (
          <section className="mb-8">
            <div className="mb-3">
              <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                Made for you
              </h2>
              <p className="text-xs text-[var(--fm-text-muted)]">
                Daily mixes shaped by your listening
              </p>
            </div>
            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
              {dailyMixes.map((mix) => (
                <div
                  key={mix.id}
                  role="button"
                  tabIndex={0}
                  onClick={() => onPlayTrack(mix.tracks[0], mix.tracks)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      onPlayTrack(mix.tracks[0], mix.tracks);
                    }
                  }}
                  className="w-[164px] shrink-0 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] p-2.5 cursor-pointer transition-colors"
                >
                  <div className="relative aspect-square rounded-xl overflow-hidden bg-[var(--fm-bg-elevated)] mb-2">
                    <TrackArtwork
                      src={mix.tracks[0]?.thumbnail || ''}
                      alt={mix.title}
                      className="w-full h-full"
                    />
                  </div>
                  <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                    {mix.title}
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5">
                    {mix.subtitle}
                  </div>
                </div>
              ))}
            </div>
          </section>
        )}

        {/* Recommended Next */}
        {suggestedTracks.length > 0 && (
          <section className="mb-8">
            <div className="flex items-center justify-between gap-3 mb-3">
              <div className="min-w-0">
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                  Recommended next
                </h2>
                <p className="text-xs text-[var(--fm-text-muted)] truncate">
                  Based on {currentTrack?.title || 'your mix'}
                </p>
              </div>
              <button
                type="button"
                onClick={onToggleAutoplay}
                className={`shrink-0 h-8 px-3 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                  autoplayEnabled
                    ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] border-[var(--fm-accent-border)]'
                    : 'bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] border-[var(--fm-glass-border)] hover:text-[var(--fm-text)]'
                }`}
              >
                {autoplayEnabled ? 'Autoplay on' : 'Autoplay off'}
              </button>
            </div>
            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
              {suggestedTracks.map((track) => {
                const isPlayingThis = currentTrack?.id === track.id;
                return (
                  <div
                    key={`rec_${track.id}`}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(track, [track])}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(track, [track]);
                      }
                    }}
                    className="w-[148px] shrink-0 cursor-pointer group"
                  >
                    <div
                      className={`relative w-[148px] h-[148px] rounded-2xl overflow-hidden border ${
                        isPlayingThis
                          ? 'border-2 border-[var(--fm-accent)]'
                          : 'border-[var(--fm-glass-border)]'
                      }`}
                    >
                      <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                      <button
                        type="button"
                        aria-label={`Options for ${track.title}`}
                        title="Track options"
                        onClick={(e) => {
                          e.stopPropagation();
                          onOpenTrackOptions(track);
                        }}
                        className="fm-hover-reveal absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center transition-opacity cursor-pointer"
                      >
                        <MoreVertical className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        aria-label={`Add ${track.title} to queue`}
                        onClick={(e) => {
                          e.stopPropagation();
                          onEnqueueTrack(track);
                        }}
                        title="Add to queue"
                        className="absolute bottom-2 right-2 w-7 h-7 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shadow-sm hover:brightness-105 cursor-pointer"
                      >
                        <Plus className="w-4 h-4" />
                      </button>
                    </div>
                    <div
                      className={`mt-2 text-sm font-medium line-clamp-2 leading-snug ${
                        isPlayingThis ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                      }`}
                    >
                      {track.title}
                    </div>
                    <div className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5 flex items-center gap-1.5">
                      <span className="truncate">{track.artist || 'Unknown artist'}</span>
                      {isSpotifyTrack(track as TrackWithSource) && <SpotifyBadge compact />}
                    </div>
                  </div>
                );
              })}
            </div>
          </section>
        )}

        {/* Spotify / Optimized Picks */}
        {(isLoadingSpotify || spotifyTracks.length > 0 || (!spotifyConfigured && spotifyMode === 'none')) && (
          <SuggestedPicksSection
            tracks={spotifyTracks}
            spotifyConfigured={spotifyConfigured}
            spotifyMode={spotifyMode}
            spotifyPlaylist={spotifyPlaylist}
            isLoading={isLoadingSpotify}
            activeTrackId={currentTrack?.id}
            onPlayTrack={onPlayTrack}
            onEnqueueTrack={onEnqueueTrack}
            onOpenTrackOptions={onOpenTrackOptions}
            onRefresh={onRefreshSpotify}
          />
        )}

        {/* Continue Listening */}
        {showContinueListening && continueListening.length > 0 && (
          <section className="mb-8">
            <div className="flex items-center justify-between mb-3">
              <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                Continue listening
              </h2>
            </div>
            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
              {continueListening.map((entry) => {
                const hasDuration = Number.isFinite(entry.durationSec) && entry.durationSec > 0;
                const pct = hasDuration
                  ? Math.min(98, Math.max(4, Math.round((entry.positionSec / entry.durationSec) * 100)))
                  : 15;
                const remMin = hasDuration
                  ? Math.max(1, Math.round((entry.durationSec - entry.positionSec) / 60))
                  : 0;
                return (
                  <div
                    key={`cont_${entry.track.id}`}
                    role="button"
                    tabIndex={0}
                    onClick={() =>
                      onResumeTrack
                        ? onResumeTrack(entry)
                        : onPlayTrack(entry.track, [entry.track])
                    }
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        if (onResumeTrack) onResumeTrack(entry);
                        else onPlayTrack(entry.track, [entry.track]);
                      }
                    }}
                    className="w-[240px] shrink-0 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] p-3 cursor-pointer transition-colors group"
                  >
                    <div className="flex items-center gap-3">
                      <TrackArtwork
                        src={entry.track.thumbnail}
                        alt={entry.track.title}
                        className="w-12 h-12 rounded-[10px] shrink-0"
                      />
                      <div className="flex-1 min-w-0">
                        <div className="text-sm font-medium text-[var(--fm-text)] truncate">
                          {entry.track.title}
                        </div>
                        <div className="flex items-center gap-1 text-[11px] text-[var(--fm-accent)] truncate tabular-nums mt-0.5">
                          <Clock className="w-3 h-3 shrink-0" />
                          <span>{hasDuration ? `${remMin}m left` : 'Resume'}</span>
                        </div>
                      </div>
                      {onDismissContinue && (
                        <button
                          type="button"
                          aria-label={`Dismiss ${entry.track.title}`}
                          onClick={(e) => {
                            e.stopPropagation();
                            onDismissContinue(entry.track.id);
                          }}
                          title="Dismiss"
                          className="w-7 h-7 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-card)] transition-colors cursor-pointer shrink-0"
                        >
                          <X className="w-3.5 h-3.5" />
                        </button>
                      )}
                    </div>
                    <div className="mt-2.5 h-1.5 w-full rounded-full bg-[var(--fm-glass-border)] overflow-hidden">
                      <div className="h-full bg-[var(--fm-accent)]" style={{ width: `${pct}%` }} />
                    </div>
                  </div>
                );
              })}
            </div>
          </section>
        )}

        {/* Personal Mixes: On Repeat & Forgotten Favorites */}
        {showPersonalMixes && onRepeatTracks.length > 0 && (
          <section className="mb-8">
            <div className="flex items-center justify-between gap-3 mb-3">
              <div>
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                  On repeat
                </h2>
                <p className="text-xs text-[var(--fm-text-muted)]">Most replayed tracks</p>
              </div>
              <button
                type="button"
                onClick={() => onPlayTrack(onRepeatTracks[0], onRepeatTracks)}
                className="h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
              >
                Play mix
              </button>
            </div>
            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
              {onRepeatTracks.map((track) => (
                <div
                  key={`rep_${track.id}`}
                  role="button"
                  tabIndex={0}
                  onClick={() => onPlayTrack(track, onRepeatTracks)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      onPlayTrack(track, onRepeatTracks);
                    }
                  }}
                  className="w-[144px] shrink-0 cursor-pointer group"
                >
                  <div className="relative w-[144px] h-[144px] rounded-2xl overflow-hidden border border-[var(--fm-glass-border)]">
                    <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                    <button
                      type="button"
                      aria-label={`Options for ${track.title}`}
                      title="Track options"
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="fm-hover-reveal absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center transition-opacity cursor-pointer"
                    >
                      <MoreVertical className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  <div className="mt-2 text-sm font-medium text-[var(--fm-text)] truncate">
                    {track.title}
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate">
                    {track.artist || 'Unknown artist'}
                  </div>
                </div>
              ))}
            </div>
          </section>
        )}

        {showPersonalMixes && forgottenFavorites.length > 0 && (
          <section className="mb-8">
            <div className="flex items-center justify-between gap-3 mb-3">
              <div>
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                  Forgotten favorites
                </h2>
                <p className="text-xs text-[var(--fm-text-muted)]">Liked picks to revisit</p>
              </div>
              <button
                type="button"
                onClick={() => onShuffleMix(forgottenFavorites)}
                className="h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
              >
                Shuffle
              </button>
            </div>
            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
              {forgottenFavorites.map((track) => (
                <div
                  key={`fg_${track.id}`}
                  role="button"
                  tabIndex={0}
                  onClick={() => onPlayTrack(track, forgottenFavorites)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter' || e.key === ' ') {
                      e.preventDefault();
                      onPlayTrack(track, forgottenFavorites);
                    }
                  }}
                  className="w-[144px] shrink-0 cursor-pointer group"
                >
                  <div className="relative w-[144px] h-[144px] rounded-2xl overflow-hidden border border-[var(--fm-glass-border)]">
                    <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                    <button
                      type="button"
                      aria-label={`Options for ${track.title}`}
                      title="Track options"
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="fm-hover-reveal absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center transition-opacity cursor-pointer"
                    >
                      <MoreVertical className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  <div className="mt-2 text-sm font-medium text-[var(--fm-text)] truncate">
                    {track.title}
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate">
                    {track.artist || 'Unknown artist'}
                  </div>
                </div>
              ))}
            </div>
          </section>
        )}

        {/* Quick Picks */}
        {quickPicks.length > 0 && (
          <section className="mb-8">
            <div className="flex items-center justify-between gap-3 mb-3">
              <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                {selectedMood ? `${selectedMood} picks` : 'Quick picks'}
              </h2>
              <button
                type="button"
                onClick={() => {
                  const first = quickPicks[0];
                  if (first) onPlayTrack(first, quickPicks);
                }}
                className="h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
              >
                Play all
              </button>
            </div>

            <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
              {quickPicks.map((track) => {
                const isPlayingThis = currentTrack?.id === track.id;
                return (
                  <div
                    key={`qp_${track.id}`}
                    role="button"
                    tabIndex={0}
                    onClick={() => onPlayTrack(track, [track])}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault();
                        onPlayTrack(track, [track]);
                      }
                    }}
                    className="w-[152px] shrink-0 cursor-pointer group"
                  >
                    <div
                      className={`relative w-[152px] h-[152px] rounded-2xl overflow-hidden border ${
                        isPlayingThis
                          ? 'border-2 border-[var(--fm-accent)]'
                          : 'border-[var(--fm-glass-border)]'
                      }`}
                    >
                      <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                      <button
                        type="button"
                        aria-label={`Options for ${track.title}`}
                        title="Track options"
                        onClick={(e) => {
                          e.stopPropagation();
                          onOpenTrackOptions(track);
                        }}
                        className="fm-hover-reveal absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center transition-opacity cursor-pointer"
                      >
                        <MoreVertical className="w-3.5 h-3.5" />
                      </button>
                    </div>
                    <div
                      className={`mt-2 text-sm font-medium line-clamp-2 leading-snug ${
                        isPlayingThis ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                      }`}
                    >
                      {track.title}
                    </div>
                    <div className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5">
                      {track.artist || 'Unknown artist'}
                    </div>
                  </div>
                );
              })}
            </div>
          </section>
        )}

        {/* Regional Charts */}
        {showRegionalCharts && (combinedPool.length > 0 || regionalCharts.length > 0) && (
          <section className="mb-8">
            <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
              <div>
                <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                  Charts &amp; trending
                </h2>
                <p className="text-xs text-[var(--fm-text-muted)]">
                  {isLoadingCharts ? 'Loading regional charts...' : 'Top tracks by region'}
                </p>
              </div>
              <div className="flex items-center gap-1.5 flex-wrap">
                {(
                  [
                    ['ZZ', 'Global'],
                    ['IN', 'India'],
                    ['US', 'US'],
                    ['GB', 'UK'],
                  ] as const
                ).map(([code, label]) => (
                  <button
                    key={code}
                    type="button"
                    onClick={() => {
                      setTrendingPage(0);
                      onSelectChartsRegion?.(code);
                    }}
                    className={`h-7 px-3 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                      chartsRegion === code
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                        : 'bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] border-[var(--fm-glass-border)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)]'
                    }`}
                  >
                    {label}
                  </button>
                ))}
                {trendingPages.length > 1 && (
                  <button
                    type="button"
                    aria-label="Next charts page"
                    onClick={() => setTrendingPage((safeTrendingPage + 1) % trendingPages.length)}
                    className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                  >
                    <ChevronRight className="w-4 h-4" />
                  </button>
                )}
              </div>
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-3">
              {(trendingPages[safeTrendingPage] || []).length > 0 && (
                <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-2">
                  {(trendingPages[safeTrendingPage] || []).map((track) => {
                    const isActive = currentTrack?.id === track.id;
                    return (
                      <div
                        key={`tr_${track.id}`}
                        role="button"
                        tabIndex={0}
                        onClick={() => onPlayTrack(track, [track])}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            onPlayTrack(track, [track]);
                          }
                        }}
                        className="flex items-center gap-3 px-2.5 py-2 rounded-xl hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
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
                            {track.isPodcast && <span className="shrink-0">· Episode</span>}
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
                          className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-card)] transition-colors cursor-pointer shrink-0"
                        >
                          <MoreVertical className="w-4 h-4" />
                        </button>
                      </div>
                    );
                  })}
                </div>
              )}

              {trendingPages.length > 1 && (
                <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-2 hidden lg:block">
                  {(trendingPages[(safeTrendingPage + 1) % trendingPages.length] || []).map(
                    (track) => {
                      const isActive = currentTrack?.id === track.id;
                      return (
                        <div
                          key={`tr2_${track.id}`}
                          role="button"
                          tabIndex={0}
                          onClick={() => onPlayTrack(track, [track])}
                          onKeyDown={(e) => {
                            if (e.key === 'Enter' || e.key === ' ') {
                              e.preventDefault();
                              onPlayTrack(track, [track]);
                            }
                          }}
                          className="flex items-center gap-3 px-2.5 py-2 rounded-xl hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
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
                              {track.isPodcast && <span className="shrink-0">· Episode</span>}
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
                            className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-card)] transition-colors cursor-pointer shrink-0"
                          >
                            <MoreVertical className="w-4 h-4" />
                          </button>
                        </div>
                      );
                    }
                  )}
                </div>
              )}
            </div>
          </section>
        )}

        {/* Moods & Genres Grid */}
        {showMoodTiles && (
          <section className="mb-6">
            <div className="flex items-center justify-between gap-3 mb-3">
              <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)]">
                Moods &amp; genres
              </h2>
              <button
                type="button"
                onClick={() => onShuffleMix(combinedPool)}
                className="h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
              >
                Shuffle
              </button>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-2.5">
              {MOOD_GENRE_TILES.map((tile) => (
                <button
                  key={tile.title}
                  type="button"
                  onClick={() => onRunMoodSearch(tile.query)}
                  className="h-12 rounded-xl overflow-hidden bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center text-left transition-colors cursor-pointer"
                >
                  <span
                    className="w-1.5 h-full shrink-0"
                    style={{ backgroundColor: tile.color }}
                  />
                  <span className="px-3 text-[13px] font-medium text-[var(--fm-text)] truncate">
                    {tile.title}
                  </span>
                </button>
              ))}
            </div>
          </section>
        )}
      </div>

      {/* Floating Liquid Glass Shuffle Button */}
      <button
        type="button"
        onClick={() => onShuffleMix(combinedPool)}
        aria-label="Shuffle mix"
        title="Shuffle mix"
        className={`fixed right-4 sm:right-6 md:right-8 z-30 w-12 h-12 rounded-full fm-liquid-capsule text-[var(--fm-text)] flex items-center justify-center hover:brightness-105 active:scale-95 transition-[bottom,transform,filter] cursor-pointer ${
          currentTrack
            ? 'bottom-[calc(162px+env(safe-area-inset-bottom,0px))] md:bottom-[calc(100px+env(safe-area-inset-bottom,0px))]'
            : 'bottom-[calc(90px+env(safe-area-inset-bottom,0px))] md:bottom-[calc(28px+env(safe-area-inset-bottom,0px))]'
        }`}
      >
        <Shuffle className="w-5 h-5" />
      </button>
    </div>
  );
}
