import { useEffect, useRef, useState } from 'react';
import { Heart, Loader2, MoreVertical, Search, X } from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { musicNetworkClient } from '../services/musicNetworkClient';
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
  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [showSuggestions, setShowSuggestions] = useState(false);
  const searchBoxRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const trimmed = query.trim();
    if (!trimmed || trimmed.startsWith('http://') || trimmed.startsWith('https://')) {
      setSuggestions([]);
      return;
    }
    let cancelled = false;
    const timer = setTimeout(() => {
      musicNetworkClient
        .fetchSearchSuggestions(trimmed)
        .then((items) => {
          if (!cancelled && Array.isArray(items)) {
            setSuggestions(items);
          }
        })
        .catch(() => {});
    }, 170);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [query]);

  return (
    <div className="h-full overflow-y-auto px-4 sm:px-6 md:px-8 pt-4 pb-44">
      <div className="max-w-[1440px] mx-auto">
        <h1 className="text-2xl sm:text-[28px] font-semibold tracking-tight text-[var(--fm-text)] mb-4">
          Search
        </h1>

        <div
          ref={searchBoxRef}
          onBlur={(e) => {
            if (!searchBoxRef.current?.contains(e.relatedTarget as Node | null)) {
              setShowSuggestions(false);
            }
          }}
        >
          {/* Search Bar */}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              setShowSuggestions(false);
              onSubmitSearch(query);
            }}
            className={`flex items-center gap-3 rounded-full bg-[var(--fm-input-bg)] border px-4 py-2.5 mb-3 transition-colors ${
              query.trim()
                ? 'border-[var(--fm-accent-border)]'
                : 'border-[var(--fm-glass-border)] focus-within:border-[var(--fm-accent-border)]'
            }`}
          >
            <Search
              className={`w-4 h-4 shrink-0 transition-colors ${
                query.trim() ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text-muted)]'
              }`}
            />
            <input
              type="text"
              value={query}
              aria-label="Search songs, artists, podcasts or moods"
              onFocus={() => setShowSuggestions(true)}
              onKeyDown={(e) => {
                if (e.key === 'Escape') {
                  setShowSuggestions(false);
                }
              }}
              onChange={(e) => {
                setShowSuggestions(true);
                onQueryChange(e.target.value);
              }}
              placeholder="Songs, artists, podcasts, or links"
              className="flex-1 min-w-0 bg-transparent text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none"
            />
            {isSearching ? (
              <Loader2 className="w-4 h-4 animate-spin text-[var(--fm-accent)] shrink-0" />
            ) : (
              query && (
                <button
                  type="button"
                  aria-label="Clear search"
                  title="Clear search"
                  onClick={() => {
                    setSuggestions([]);
                    setShowSuggestions(false);
                    onClearQuery();
                  }}
                  className="w-7 h-7 rounded-full bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center transition-colors cursor-pointer"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              )
            )}
          </form>

          {/* Live Search Autocomplete Suggestions */}
          {showSuggestions && query.trim().length > 0 && suggestions.length > 0 && (
            <div className="mb-4 rounded-2xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] divide-y divide-[var(--fm-glass-border)] overflow-hidden">
              {suggestions.slice(0, 6).map((sug) => (
                <button
                  key={sug}
                  type="button"
                  onClick={() => {
                    setShowSuggestions(false);
                    onQueryChange(sug);
                    onSubmitSearch(sug);
                  }}
                  className="w-full px-4 py-2.5 flex items-center gap-3 text-left text-[13px] font-medium text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                >
                  <Search className="w-3.5 h-3.5 text-[var(--fm-text-muted)] shrink-0" />
                  <span className="truncate">{sug}</span>
                </button>
              ))}
            </div>
          )}
        </div>

        {/* Quick Discovery Chips */}
        <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-5 no-scrollbar">
          {TRENDING_SEARCH_CHIPS.map((chip) => {
            const active = query.trim().toLowerCase() === chip.toLowerCase();
            return (
              <button
                key={chip}
                type="button"
                onClick={() => {
                  setShowSuggestions(false);
                  onQueryChange(chip);
                  onSubmitSearch(chip);
                }}
                className={`shrink-0 h-8 px-3.5 rounded-full text-xs font-medium border transition-colors cursor-pointer ${
                  active
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-[var(--fm-accent)]'
                    : 'bg-[var(--fm-surface-card)] text-[var(--fm-text)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
                }`}
              >
                {chip}
              </button>
            );
          })}
        </div>

        {searchError && (
          <div className="rounded-xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 text-xs text-[var(--fm-text-muted)] mb-4">
            {searchError}
          </div>
        )}

        {/* Results Header */}
        <div className="flex items-center justify-between gap-3 mb-3">
          <h2 className="text-base font-semibold text-[var(--fm-text)] tabular-nums">
            {query.trim()
              ? `Results (${results.length})`
              : results.length > 0
                ? 'Trending now'
                : 'Discover'}
          </h2>
          {results.length > 0 && (
            <button
              type="button"
              onClick={() => onPlayTrack(results[0], results)}
              className="h-8 px-3.5 rounded-full text-xs font-medium bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
            >
              Play all
            </button>
          )}
        </div>

        {/* Loading Skeleton */}
        {isSearching && results.length === 0 && (
          <div className="space-y-1.5" aria-busy="true" aria-label="Searching tracks">
            {[0, 1, 2, 3, 4].map((idx) => (
              <div
                key={idx}
                className="flex items-center gap-3 p-2 rounded-xl bg-[var(--fm-surface-card)]/60"
              >
                <div className="w-12 h-12 rounded-[10px] bg-[var(--fm-bg-elevated)] shrink-0" />
                <div className="flex-1 min-w-0 space-y-2">
                  <div className="h-3.5 w-2/5 rounded bg-[var(--fm-bg-elevated)]" />
                  <div className="h-3 w-1/4 rounded bg-[var(--fm-bg-elevated)]" />
                </div>
              </div>
            ))}
          </div>
        )}

        {/* Empty State */}
        {results.length === 0 && !isSearching && !searchError && (
          <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-5 mb-4">
            <div className="text-sm font-semibold text-[var(--fm-text)]">
              {query.trim() ? 'No matching tracks found' : 'Search any song or artist'}
            </div>
            <p className="text-xs text-[var(--fm-text-muted)] mt-1">
              {query.trim()
                ? 'Try a different spelling or choose one of the suggestions above'
                : 'Type a track title, artist, or paste a YouTube Music link'}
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
                  aria-label={isLiked ? `Remove ${track.title} from favorites` : `Add ${track.title} to favorites`}
                  title={isLiked ? 'Remove from favorites' : 'Add to favorites'}
                  onClick={(e) => {
                    e.stopPropagation();
                    onToggleFavorite(track);
                  }}
                  className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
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
      </div>
    </div>
  );
}
