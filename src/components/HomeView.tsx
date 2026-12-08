import { useMemo, useState } from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Clock,
  Dices,
  Disc3,
  Globe,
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
import { ChartsRegionCode, ResumeProgressEntry } from '../services/libraryStore';
import { TrackArtwork } from './TrackArtwork';

const HOME_MOOD_FILTERS = [
  'Podcasts',
  'Feel good',
  'Relax',
  'Romance',
  'Energize',
  'Commute',
  'Gaming',
  'Party',
];

const MOOD_GENRE_TILES = [
  { title: 'Hindi Hits', query: 'Arijit Singh Hindi hits', color: '#FF8AA1' },
  { title: 'Feel good', query: 'feel good upbeat pop', color: '#FFCA7A' },
  { title: 'Chill Vibes', query: 'chill lofi beats', color: '#8BE8CB' },
  { title: 'Romance', query: 'romantic Bollywood songs', color: '#F6A5C0' },
  { title: 'Energize', query: 'workout phonk energize', color: '#9EE77A' },
  { title: 'Podcasts', query: 'music podcast episode', color: '#9EDBFF' },
  { title: 'Punjabi Pulse', query: 'Punjabi hits Karan Aujla', color: '#FFA87D' },
  { title: 'Focus', query: 'deep focus ambient instrumental', color: '#A1A1AA' },
  { title: 'Late Night', query: 'late night midnight slow', color: '#CBB2FE' },
  { title: 'Indie Gems', query: 'indie acoustic warm', color: '#7AD9D1' },
  { title: 'Commute', query: 'drive commute synthwave', color: '#EBD97A' },
  { title: 'Party', query: 'party dance club mix', color: '#FF7A90' },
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
  continueListening?: ResumeProgressEntry[];
  onRepeatTracks?: Track[];
  forgottenFavorites?: Track[];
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
  continueListening = [],
  onRepeatTracks = [],
  forgottenFavorites = [],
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
      if (!map.has(t.id)) map.set(t.id, t);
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
    <div className="relative h-full overflow-y-auto px-5 md:px-8 pt-3 pb-44">
      {/* Top Header Bar */}
      <div className="flex items-center justify-between mb-4">
        <h1 className="text-[28px] font-extrabold tracking-tight text-[var(--fm-text)]">Home</h1>
        <div className="flex items-center gap-2.5">
          {onInstallApp && (
            <button
              onClick={onInstallApp}
              title="Install FM Music Shortcut"
              className="h-10 px-3.5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold flex items-center gap-1.5 shadow cursor-pointer hover:brightness-105 transition"
            >
              <Smartphone className="w-3.5 h-3.5" />
              <span>Install App</span>
            </button>
          )}
          <button
            onClick={onOpenHistory}
            title="Listening History"
            className="w-10 h-10 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition"
          >
            <History className="w-[18px] h-[18px]" />
          </button>
          <button
            onClick={onOpenCommunity}
            title="Community & Live Picks"
            className="w-10 h-10 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition"
          >
            <Users className="w-[18px] h-[18px]" />
          </button>
          <button
            onClick={onOpenProfile}
            title="Profile & Settings"
            className="relative w-10 h-10 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition"
          >
            <User className="w-[18px] h-[18px]" />
            {updateAvailable && (
              <span className="absolute top-1.5 right-1.5 w-2 h-2 rounded-full bg-[var(--fm-accent)]" />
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
              onClick={() => onSelectMood(isSelected ? null : mood)}
              className={`shrink-0 px-4 py-2 rounded-full text-[13px] font-medium border transition ${
                isSelected
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)] font-semibold'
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
        <div className="mb-5 rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 flex items-center justify-between gap-4">
          <div className="min-w-0">
            <div className="text-[15px] font-semibold text-[var(--fm-text)] truncate">
              {selectedMood} Mix
            </div>
            <div className="text-xs text-[var(--fm-text-muted)]">
              {isLoadingMood
                ? 'Loading tracks...'
                : `${quickPicks.length} tracks ready`}
            </div>
          </div>
          {isLoadingMood ? (
            <div className="w-5 h-5 rounded-full border-2 border-[var(--fm-accent)] border-t-transparent animate-spin" />
          ) : (
            <button
              onClick={() => onShuffleMix(quickPicks)}
              className="shrink-0 px-3.5 py-1.5 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] hover:brightness-110 transition"
            >
              Play Mix
            </button>
          )}
        </div>
      )}

      {/* Dynamic Hero Spotlight (Desktop & Active Session) */}
      <section
        className="mb-7 rounded-[24px] p-4 md:p-5 glass-surface relative overflow-hidden"
        style={{
          background: currentTrack
            ? 'linear-gradient(125deg, rgba(var(--fm-accent-rgb), 0.16) 0%, rgba(255,255,255,0.04) 55%, rgba(0,0,0,0.45) 100%)'
            : 'linear-gradient(125deg, rgba(255,255,255,0.07) 0%, rgba(255,255,255,0.025) 60%, rgba(0,0,0,0.40) 100%)',
        }}
      >
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
          <div className="flex items-center gap-4 min-w-0">
            {currentTrack ? (
              <div className="w-16 h-16 md:w-20 md:h-20 rounded-[18px] overflow-hidden shrink-0 border border-white/20 shadow-xl">
                <TrackArtwork src={currentTrack.thumbnail} alt={currentTrack.title} className="w-full h-full" />
              </div>
            ) : (
              <div className="w-16 h-16 md:w-20 md:h-20 rounded-[18px] bg-white/[0.08] border border-white/20 flex items-center justify-center shrink-0">
                <Disc3 className="w-8 h-8 text-[var(--fm-text)]" />
              </div>
            )}
            <div className="min-w-0">
              <div className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-white/10 text-[10px] font-bold uppercase tracking-wider text-[var(--fm-accent)] mb-1">
                <span>{currentTrack ? (isPlaying ? 'Now Playing Live' : 'Paused') : 'FM Music'}</span>
              </div>
              <div className="text-lg md:text-2xl font-extrabold text-[var(--fm-text)] truncate">
                {currentTrack ? currentTrack.title : 'Start your library'}
              </div>
              <div className="text-xs md:text-sm text-[var(--fm-text-muted)] truncate">
                {currentTrack
                  ? currentTrack.artist
                  : 'Search YouTube Music, read synced lyrics, or import from Spotify'}
              </div>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 shrink-0">
            {currentTrack && (
              <button
                onClick={onOpenNowPlaying}
                className="px-4 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-bold shadow hover:brightness-105 transition"
              >
                Open Stage
              </button>
            )}
            <button
              onClick={() => onShuffleMix(combinedPool)}
              className="px-4 py-2 rounded-full bg-white/12 border border-white/15 text-xs font-semibold text-[var(--fm-text)] hover:bg-white/20 transition flex items-center gap-1.5"
            >
              <Shuffle className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
              <span>Shuffle Mix</span>
            </button>
            <button
              onClick={onOpenImportPlaylist}
              className="px-4 py-2 rounded-full bg-white/10 border border-white/15 text-xs font-semibold text-[var(--fm-text)] hover:bg-white/20 transition flex items-center gap-1.5"
            >
              <Plus className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
              <span>Import Spotify / YT</span>
            </button>
          </div>
        </div>
      </section>

      {/* Speed Dial Section */}
      {combinedPool.length > 0 ? (
        <section className="mb-7">
          <div className="flex items-center justify-between mb-3">
            <div>
              <h2 className="text-xl font-bold text-[var(--fm-text)]">Speed dial</h2>
              <p className="text-xs text-[var(--fm-text-muted)]">
                {listeningHistory.length > 0 ? 'Recently played' : 'Trending now'}
              </p>
            </div>
          <div className="flex items-center gap-1.5">
            {speedDialPages.length > 1 && (
              <>
                <button
                  onClick={() =>
                    setSpeedDialPage(
                      (safeSpeedPage - 1 + speedDialPages.length) % speedDialPages.length
                    )
                  }
                  className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] transition"
                >
                  <ChevronLeft className="w-4 h-4" />
                </button>
                <button
                  onClick={() => setSpeedDialPage((safeSpeedPage + 1) % speedDialPages.length)}
                  className="w-8 h-8 rounded-full bg-[var(--fm-accent-subtle)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-accent)] transition"
                >
                  <ChevronRight className="w-4 h-4" />
                </button>
              </>
            )}
          </div>
        </div>

        <div className="grid grid-cols-3 sm:grid-cols-3 md:grid-cols-5 lg:grid-cols-9 gap-2.5 sm:gap-3">
          {activeSpeedSlots.map((slot, idx) => {
            if (slot.kind === 'randomize') {
              return (
                <button
                  key={`sd_rand_${idx}`}
                  onClick={() => onShuffleMix(combinedPool)}
                  className="relative aspect-square rounded-[18px] overflow-hidden border flex flex-col items-center justify-center gap-1.5 transition hover:scale-[1.02]"
                  style={{
                    background:
                      'linear-gradient(135deg, rgba(var(--fm-accent-rgb), 0.28), var(--fm-bg-elevated))',
                    borderColor: 'rgba(var(--fm-accent-rgb), 0.45)',
                  }}
                >
                  <Dices className="w-7 h-7 text-[var(--fm-accent)]" />
                  <span className="text-[11px] font-semibold text-[var(--fm-text)]">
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
                onClick={() => onPlayTrack(t, [t])}
                className={`group relative aspect-square rounded-[18px] overflow-hidden cursor-pointer bg-[var(--fm-surface-card)] border transition hover:scale-[1.015] ${
                  isActive
                    ? 'border-2 border-[var(--fm-accent)]'
                    : 'border-[var(--fm-glass-border)]'
                }`}
              >
                <TrackArtwork src={t.thumbnail} alt={t.title} className="w-full h-full" />
                <div
                  className="absolute inset-0 pointer-events-none"
                  style={{
                    background:
                      'linear-gradient(180deg, rgba(0,0,0,0.12) 0%, rgba(0,0,0,0.22) 45%, rgba(0,0,0,0.88) 100%)',
                  }}
                />
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    onOpenTrackOptions(t);
                  }}
                  title="Track options"
                  className="absolute top-2 left-2 w-6 h-6 rounded-full bg-black/50 flex items-center justify-center text-white/85 hover:text-white"
                >
                  <Disc3
                    className={`w-3.5 h-3.5 ${isActive ? 'text-[var(--fm-accent)]' : 'text-white/85'}`}
                  />
                </button>
                <div className="absolute bottom-2 left-2.5 right-2.5 text-left">
                  <div className="text-[12px] font-semibold text-white leading-tight line-clamp-2">
                    {t.title}
                  </div>
                </div>
              </div>
            );
          })}
        </div>

        {/* Pager Dots */}
        {speedDialPages.length > 1 && (
          <div className="flex items-center justify-center gap-1.5 mt-3">
            {speedDialPages.map((_, i) => (
              <button
                key={i}
                onClick={() => setSpeedDialPage(i)}
                className={`h-1.5 rounded-full transition-all ${
                  i === safeSpeedPage
                    ? 'w-5 bg-[var(--fm-accent)]'
                    : 'w-1.5 bg-[var(--fm-text-muted)]/40'
                }`}
              />
            ))}
          </div>
        )}
      </section>
      ) : (
        <section className="mb-7 rounded-[20px] glass-surface p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <h2 className="text-base font-bold text-[var(--fm-text)]">
              {isLoadingHome ? 'Loading live music...' : 'No recent tracks yet'}
            </h2>
            <p className="text-xs text-[var(--fm-text-muted)] mt-1">
              {isLoadingHome
                ? 'Fetching live tracks from YouTube Music.'
                : 'Search for any song or artist, pick a mood station, or import your Spotify playlist.'}
            </p>
          </div>
          {!isLoadingHome && (
            <div className="flex items-center gap-2 shrink-0">
              {onFocusSearch && (
                <button
                  onClick={onFocusSearch}
                  className="px-4 py-2 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold cursor-pointer"
                >
                  Search music
                </button>
              )}
            </div>
          )}
        </section>
      )}

      {/* Recommended Next (YT Up Next Integration) */}
      {suggestedTracks.length > 0 && (
        <section className="mb-7">
          <div className="flex items-center justify-between mb-3">
            <div className="min-w-0">
              <h2 className="text-xl font-bold text-[var(--fm-text)]">Recommended Next</h2>
              <p className="text-xs text-[var(--fm-text-muted)] truncate">
                Based on {currentTrack?.title || 'your mix'}
              </p>
            </div>
            <button
              onClick={onToggleAutoplay}
              className={`px-3 py-1 rounded-full text-[11px] font-semibold border transition ${
                autoplayEnabled
                  ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] border-[var(--fm-accent-border)]'
                  : 'bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] border-[var(--fm-glass-border)]'
              }`}
            >
              {autoplayEnabled ? 'Autoplay On' : 'Autoplay Off'}
            </button>
          </div>
          <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
            {suggestedTracks.map((track) => {
              const isPlayingThis = currentTrack?.id === track.id;
              return (
                <div
                  key={`rec_${track.id}`}
                  onClick={() => onPlayTrack(track, [track])}
                  className="w-[148px] shrink-0 cursor-pointer group"
                >
                  <div
                    className={`relative w-[148px] h-[148px] rounded-[18px] overflow-hidden border ${
                      isPlayingThis
                        ? 'border-2 border-[var(--fm-accent)]'
                        : 'border-[var(--fm-glass-border)]'
                    }`}
                  >
                    <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center opacity-0 group-hover:opacity-100 transition"
                    >
                      <MoreVertical className="w-3.5 h-3.5" />
                    </button>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onEnqueueTrack(track);
                      }}
                      title="Add to queue"
                      className="absolute bottom-2 right-2 w-7 h-7 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shadow"
                    >
                      <Plus className="w-4 h-4" />
                    </button>
                  </div>
                  <div
                    className={`mt-2 text-sm font-semibold line-clamp-2 leading-snug ${
                      isPlayingThis ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                    }`}
                  >
                    {track.title}
                  </div>
                  <div className="text-xs text-[var(--fm-text-muted)] truncate">{track.artist}</div>
                </div>
              );
            })}
          </div>
        </section>
      )}

      {/* Continue Listening (Long Mix & Podcast Resume Memory) */}
      {showContinueListening && continueListening.length > 0 && (
        <section className="mb-7">
          <div className="flex items-center justify-between mb-3">
            <div>
              <h2 className="text-xl font-bold text-[var(--fm-text)]">Continue listening</h2>
              <p className="text-xs text-[var(--fm-text-muted)]">Pick up right where you paused</p>
            </div>
          </div>
          <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
            {continueListening.map((entry) => {
              const pct =
                entry.durationSec > 0
                  ? Math.min(98, Math.max(4, Math.round((entry.positionSec / entry.durationSec) * 100)))
                  : 15;
              const remMin = Math.max(1, Math.round((entry.durationSec - entry.positionSec) / 60));
              return (
                <div
                  key={`cont_${entry.track.id}`}
                  onClick={() =>
                    onResumeTrack
                      ? onResumeTrack(entry)
                      : onPlayTrack(entry.track, [entry.track])
                  }
                  className="w-[238px] shrink-0 rounded-[18px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] p-3 cursor-pointer transition group"
                >
                  <div className="flex items-center gap-3">
                    <TrackArtwork
                      src={entry.track.thumbnail}
                      alt={entry.track.title}
                      className="w-12 h-12 rounded-[10px] shrink-0"
                    />
                    <div className="flex-1 min-w-0">
                      <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                        {entry.track.title}
                      </div>
                      <div className="flex items-center gap-1 text-[11px] text-[var(--fm-accent)] truncate">
                        <Clock className="w-3 h-3 shrink-0" />
                        <span>{remMin}m left</span>
                      </div>
                    </div>
                    {onDismissContinue && (
                      <button
                        onClick={(e) => {
                          e.stopPropagation();
                          onDismissContinue(entry.track.id);
                        }}
                        title="Dismiss"
                        className="w-6 h-6 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-white opacity-70 hover:opacity-100"
                      >
                        <X className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>
                  <div className="mt-2.5 h-1.5 w-full rounded-full bg-white/10 overflow-hidden">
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
        <section className="mb-7">
          <div className="flex items-center justify-between mb-3">
            <div>
              <h2 className="text-xl font-bold text-[var(--fm-text)]">On repeat</h2>
              <p className="text-xs text-[var(--fm-text-muted)]">Your most replayed tracks</p>
            </div>
            <button
              onClick={() => onPlayTrack(onRepeatTracks[0], onRepeatTracks)}
              className="px-3 py-1 rounded-full text-[11px] font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]"
            >
              Play mix
            </button>
          </div>
          <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
            {onRepeatTracks.map((track) => (
              <div
                key={`rep_${track.id}`}
                onClick={() => onPlayTrack(track, onRepeatTracks)}
                className="w-[144px] shrink-0 cursor-pointer group"
              >
                <div className="relative w-[144px] h-[144px] rounded-[18px] overflow-hidden border border-[var(--fm-glass-border)]">
                  <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      onOpenTrackOptions(track);
                    }}
                    className="absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center opacity-0 group-hover:opacity-100 transition"
                  >
                    <MoreVertical className="w-3.5 h-3.5" />
                  </button>
                </div>
                <div className="mt-2 text-sm font-semibold text-[var(--fm-text)] truncate">{track.title}</div>
                <div className="text-xs text-[var(--fm-text-muted)] truncate">{track.artist}</div>
              </div>
            ))}
          </div>
        </section>
      )}

      {showPersonalMixes && forgottenFavorites.length > 0 && (
        <section className="mb-7">
          <div className="flex items-center justify-between mb-3">
            <div>
              <h2 className="text-xl font-bold text-[var(--fm-text)]">Forgotten favorites</h2>
              <p className="text-xs text-[var(--fm-text-muted)]">Liked &amp; older picks to revisit</p>
            </div>
            <button
              onClick={() => onShuffleMix(forgottenFavorites)}
              className="px-3 py-1 rounded-full text-[11px] font-semibold bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[var(--fm-text)]"
            >
              Shuffle
            </button>
          </div>
          <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
            {forgottenFavorites.map((track) => (
              <div
                key={`fg_${track.id}`}
                onClick={() => onPlayTrack(track, forgottenFavorites)}
                className="w-[144px] shrink-0 cursor-pointer group"
              >
                <div className="relative w-[144px] h-[144px] rounded-[18px] overflow-hidden border border-[var(--fm-glass-border)]">
                  <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                </div>
                <div className="mt-2 text-sm font-semibold text-[var(--fm-text)] truncate">{track.title}</div>
                <div className="text-xs text-[var(--fm-text-muted)] truncate">{track.artist}</div>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Quick Picks */}
      {quickPicks.length > 0 && (
      <section className="mb-7">
        <div className="flex items-center justify-between mb-3">
          <div>
            <h2 className="text-xl font-bold text-[var(--fm-text)]">
              {selectedMood ? `${selectedMood} Picks` : 'Quick Picks'}
            </h2>
            <p className="text-xs text-[var(--fm-text-muted)]">
              Live tracks ready to play
            </p>
          </div>
          <button
            onClick={() => {
              const first = quickPicks[0];
              if (first) onPlayTrack(first, quickPicks);
            }}
            className="w-8 h-8 rounded-full bg-[var(--fm-accent-subtle)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-accent)]"
          >
            <ChevronRight className="w-4 h-4" />
          </button>
        </div>

        <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
          {quickPicks.map((track) => {
            const isPlayingThis = currentTrack?.id === track.id;
            return (
              <div
                key={`qp_${track.id}`}
                onClick={() => onPlayTrack(track, [track])}
                className="w-[152px] shrink-0 cursor-pointer group"
              >
                <div
                  className={`relative w-[152px] h-[152px] rounded-[18px] overflow-hidden border ${
                    isPlayingThis
                      ? 'border-2 border-[var(--fm-accent)]'
                      : 'border-[var(--fm-glass-border)]'
                  }`}
                >
                  <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
                  <button
                    onClick={(e) => {
                      e.stopPropagation();
                      onOpenTrackOptions(track);
                    }}
                    className="absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center opacity-0 group-hover:opacity-100 transition"
                  >
                    <MoreVertical className="w-3.5 h-3.5" />
                  </button>
                </div>
                <div
                  className={`mt-2 text-sm font-semibold line-clamp-2 leading-snug ${
                    isPlayingThis ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                  }`}
                >
                  {track.title}
                </div>
                <div className="text-xs text-[var(--fm-text-muted)] truncate">{track.artist}</div>
              </div>
            );
          })}
        </div>
      </section>
      )}

      {/* Live Regional Charts */}
      {showRegionalCharts && (combinedPool.length > 0 || regionalCharts.length > 0) && (
      <section className="mb-7">
        <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
          <div>
            <h2 className="text-xl font-bold text-[var(--fm-text)] flex items-center gap-2">
              <Globe className="w-4 h-4 text-[var(--fm-accent)]" />
              <span>Charts &amp; Trending</span>
            </h2>
            <p className="text-xs text-[var(--fm-text-muted)]">
              {isLoadingCharts ? 'Loading regional top charts...' : 'Live top songs by region'}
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
                onClick={() => {
                  setTrendingPage(0);
                  onSelectChartsRegion?.(code);
                }}
                className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition cursor-pointer ${
                  chartsRegion === code
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                    : 'bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] border-[var(--fm-glass-border)] hover:text-[var(--fm-text)]'
                }`}
              >
                {label}
              </button>
            ))}
            {trendingPages.length > 1 && (
              <button
                onClick={() => setTrendingPage((safeTrendingPage + 1) % trendingPages.length)}
                className="w-8 h-8 rounded-full bg-[var(--fm-accent-subtle)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-accent)]"
              >
                <ChevronRight className="w-4 h-4" />
              </button>
            )}
          </div>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-3">
          {(trendingPages[safeTrendingPage] || []).length > 0 && (
            <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-2">
              {(trendingPages[safeTrendingPage] || []).map((track) => {
                const isActive = currentTrack?.id === track.id;
                return (
                  <div
                    key={`tr_${track.id}`}
                    onClick={() => onPlayTrack(track, [track])}
                    className="flex items-center gap-3 px-2.5 py-2 rounded-[14px] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition"
                  >
                    <TrackArtwork
                      src={track.thumbnail}
                      alt={track.title}
                      className="w-14 h-14 rounded-[12px] shrink-0"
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
                        {track.artist} • {track.isPodcast ? 'Episode' : track.vibe} •{' '}
                        {track.durationFormatted}
                      </div>
                    </div>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]"
                    >
                      <MoreVertical className="w-4 h-4" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}

          {trendingPages.length > 1 && (
            <div className="rounded-[20px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-2 hidden lg:block">
              {(trendingPages[(safeTrendingPage + 1) % trendingPages.length] || []).map((track) => {
                const isActive = currentTrack?.id === track.id;
                return (
                  <div
                    key={`tr2_${track.id}`}
                    onClick={() => onPlayTrack(track, [track])}
                    className="flex items-center gap-3 px-2.5 py-2 rounded-[14px] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition"
                  >
                    <TrackArtwork
                      src={track.thumbnail}
                      alt={track.title}
                      className="w-14 h-14 rounded-[12px] shrink-0"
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
                        {track.artist} • {track.isPodcast ? 'Episode' : track.vibe} •{' '}
                        {track.durationFormatted}
                      </div>
                    </div>
                    <button
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]"
                    >
                      <MoreVertical className="w-4 h-4" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </section>
      )}

      {/* Moods & Genres Grid */}
      {showMoodTiles && (
      <section className="mb-6">
        <div className="flex items-center justify-between mb-3">
          <div>
            <h2 className="text-xl font-bold text-[var(--fm-text)]">Moods & genres</h2>
            <p className="text-xs text-[var(--fm-text-muted)]">
              Browse by mood
            </p>
          </div>
          <button
            onClick={() => onShuffleMix(combinedPool)}
            className="w-8 h-8 rounded-full bg-[var(--fm-accent-subtle)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-accent)]"
          >
            <ChevronRight className="w-4 h-4" />
          </button>
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-2.5">
          {MOOD_GENRE_TILES.map((tile) => (
            <button
              key={tile.title}
              onClick={() => onRunMoodSearch(tile.query)}
              className="h-[52px] rounded-[14px] overflow-hidden bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center text-left transition"
            >
              <span
                className="w-1.5 h-full shrink-0"
                style={{ backgroundColor: tile.color }}
              />
              <span className="px-3 text-[13px] font-semibold text-[var(--fm-text)] truncate">
                {tile.title}
              </span>
            </button>
          ))}
        </div>
      </section>
      )}

      {/* Floating Liquid Glass Shuffle Button */}
      <button
        onClick={() => onShuffleMix(combinedPool)}
        title="Shuffle mix"
        className={`fixed ${
          currentTrack ? 'bottom-[168px]' : 'bottom-[94px]'
        } right-5 md:right-8 z-30 w-13 h-13 rounded-full fm-liquid-capsule text-white flex items-center justify-center hover:scale-105 active:scale-95 transition-all cursor-pointer`}
      >
        <Shuffle className="w-5 h-5" />
      </button>
    </div>
  );
}
