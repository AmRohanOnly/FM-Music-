import { Heart, Loader2, MoreVertical, Search, X } from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { TrackArtwork } from './TrackArtwork';

const TRENDING_SEARCH_CHIPS = [
  'Arijit Singh',
  'Karan Aujla',
  'Shubh',
  'Diljit Dosanjh',
  'Lo-Fi Hindi',
  'AP Dhillon',
  'Workout Beats',
  'Acoustic Indie',
];

interface SearchViewProps {
  query: string;
  isSearching: boolean;
  searchError: string | null;
  results: Track[];
  favoriteIds: Set<string>;
  activeTrackId?: string;
  onQueryChange: (q: string) => void;
  onSubmitSearch: (q: string) => void;
  onClearQuery: () => void;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onToggleFavorite: (track: Track) => void;
  onOpenTrackOptions: (track: Track) => void;
}

export function SearchView({
  query,
  isSearching,
  searchError,
  results,
  favoriteIds,
  activeTrackId,
  onQueryChange,
  onSubmitSearch,
  onClearQuery,
  onPlayTrack,
  onToggleFavorite,
  onOpenTrackOptions,
}: SearchViewProps) {
  return (
    <div className="h-full overflow-y-auto px-5 md:px-8 pt-3 pb-44">
      <h1 className="text-[28px] font-extrabold tracking-tight text-[var(--fm-text)] mb-3">
        Search
      </h1>

      {/* Pill Search Bar */}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          onSubmitSearch(query);
        }}
        className={`flex items-center gap-3 rounded-full bg-[var(--fm-surface-card)] border px-4 py-3 mb-4 transition ${
          query.trim()
            ? 'border-[var(--fm-accent-border)]'
            : 'border-[var(--fm-glass-border)]'
        }`}
      >
        <Search className="w-5 h-5 text-[var(--fm-accent)] shrink-0" />
        <input
          type="text"
          value={query}
          onChange={(e) => onQueryChange(e.target.value)}
          placeholder="Songs, artists, podcasts or moods"
          className="flex-1 bg-transparent text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none"
        />
        {isSearching ? (
          <Loader2 className="w-4 h-4 animate-spin text-[var(--fm-accent)] shrink-0" />
        ) : (
          query && (
            <button
              type="button"
              onClick={onClearQuery}
              className="w-6 h-6 rounded-full bg-[var(--fm-bg-elevated)] text-[var(--fm-text)] flex items-center justify-center hover:brightness-125"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          )
        )}
      </form>

      {/* Quick Discovery Chips */}
      <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-4 no-scrollbar">
        {TRENDING_SEARCH_CHIPS.map((chip) => {
          const active = query.toLowerCase() === chip.toLowerCase();
          return (
            <button
              key={chip}
              onClick={() => {
                onQueryChange(chip);
                onSubmitSearch(chip);
              }}
              className={`shrink-0 px-3.5 py-1.5 rounded-full text-xs font-medium border transition ${
                active
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)] font-semibold'
                  : 'bg-[var(--fm-surface-card)] text-[var(--fm-text)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
              }`}
            >
              {chip}
            </button>
          );
        })}
      </div>

      {searchError && (
        <div className="rounded-[16px] bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-3.5 text-xs text-[var(--fm-text-muted)] mb-4">
          {searchError}
        </div>
      )}

      {/* Results Header */}
      <div className="flex items-center justify-between mb-2">
        <h2 className="text-[17px] font-bold text-[var(--fm-text)]">
          {query.trim()
            ? `Results (${results.length})`
            : results.length > 0
              ? 'Trending now'
              : 'Discover'}
        </h2>
        {results.length > 0 && (
          <button
            onClick={() => onPlayTrack(results[0], results)}
            className="px-3 py-1.5 rounded-full text-xs font-semibold bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] hover:brightness-110 transition cursor-pointer"
          >
            Play all
          </button>
        )}
      </div>

      {results.length === 0 && !isSearching && !searchError && (
        <div className="rounded-[20px] glass-surface p-5 mb-4">
          <div className="text-[15px] font-semibold text-[var(--fm-text)]">
            {query.trim() ? 'No matching tracks found' : 'Search any song or artist'}
          </div>
          <p className="text-xs text-[var(--fm-text-muted)] mt-1">
            {query.trim()
              ? 'Try another title or click one of the trending artists above.'
              : 'Type a track title, artist, mood, or paste a YouTube Music link.'}
          </p>
        </div>
      )}

      {/* Results List */}
      <div className="space-y-1">
        {results.map((track) => {
          const isLiked = favoriteIds.has(track.id);
          const isActive = track.id === activeTrackId;
          return (
            <div
              key={`srch_${track.id}`}
              onClick={() => onPlayTrack(track, [track])}
              className="flex items-center gap-3 p-2 rounded-[14px] hover:bg-[var(--fm-surface-card)] cursor-pointer transition"
            >
              <TrackArtwork
                src={track.thumbnail}
                alt={track.title}
                className="w-14 h-14 rounded-[12px] shrink-0"
              />
              <div className="flex-1 min-w-0">
                <div
                  className={`text-[15px] font-semibold truncate ${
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
                  onToggleFavorite(track);
                }}
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-white/5"
              >
                <Heart
                  className={`w-[18px] h-[18px] ${
                    isLiked
                      ? 'text-[var(--fm-accent)] fill-[var(--fm-accent)]'
                      : 'text-[var(--fm-text-muted)]'
                  }`}
                />
              </button>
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
    </div>
  );
}
