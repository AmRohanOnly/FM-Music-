import { useEffect, useRef, useState } from 'react';
import { ArrowUpLeft, Clock, Heart, Loader2, MoreVertical, Play, Search, X } from 'lucide-react';
import { Track } from '../data/musicCatalog';
import {
  addSearchHistoryItem,
  loadSearchHistory,
  removeSearchHistoryItem,
  saveSearchHistory,
} from '../services/libraryStore';
import { musicNetworkClient } from '../services/musicNetworkClient';
import { TrackArtwork } from './TrackArtwork';
import { SearchMode, SearchModeToggle } from './SearchModeToggle';
import {
  SpotifyMode,
  SuggestedPicksSection,
  TrackWithSource,
} from './SpotifySuggestionsSection';

const RECENT_SEARCH_TRACKS_KEY = 'fm_recent_search_tracks_v1';
const MAX_RECENT_SEARCH_TRACKS = 12;

function isValidSearchQuery(raw: string): boolean {
  const trimmed = raw.trim();
  if (trimmed.length < 2) return false;
  if (trimmed.startsWith('http://') || trimmed.startsWith('https://')) return false;
  return /[\p{L}\p{N}]/u.test(trimmed);
}

function loadRecentSearchTracks(): Track[] {
  if (typeof localStorage === 'undefined') return [];
  try {
    const raw = localStorage.getItem(RECENT_SEARCH_TRACKS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter(
        (t): t is Track =>
          Boolean(t) &&
          typeof t === 'object' &&
          typeof t.id === 'string' &&
          t.id.trim().length > 0 &&
          typeof t.title === 'string' &&
          t.title.trim().length > 0
      )
      .slice(0, MAX_RECENT_SEARCH_TRACKS);
  } catch {
    return [];
  }
}

function saveRecentSearchTracks(tracks: Track[]): void {
  if (typeof localStorage === 'undefined') return;
  try {
    if (tracks.length === 0) {
      localStorage.removeItem(RECENT_SEARCH_TRACKS_KEY);
      return;
    }
    const compact = tracks.slice(0, MAX_RECENT_SEARCH_TRACKS).map(({ lyrics: _l, ...rest }) => rest);
    localStorage.setItem(RECENT_SEARCH_TRACKS_KEY, JSON.stringify(compact));
  } catch {
    // ignore storage errors
  }
}

interface SearchViewProps {
  query: string;
  searchMode: SearchMode;
  isSearching: boolean;
  searchError: string | null;
  results: Track[];
  favoriteIds: Set<string>;
  activeTrackId?: string;
  focusSignal?: number;
  topArtists?: string[];
  showTopArtists?: boolean;
  spotifyTracks?: TrackWithSource[];
  spotifyConfigured?: boolean;
  spotifyMode?: SpotifyMode;
  spotifyPlaylist?: string;
  isLoadingSpotify?: boolean;
  onRefreshSpotify?: () => void;
  onQueryChange: (q: string) => void;
  onSearchModeChange: (mode: SearchMode) => void;
  onSubmitSearch: (q: string) => void;
  onClearQuery: () => void;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onEnqueueTrack?: (track: Track) => void;
  onToggleFavorite: (track: Track) => void;
  onOpenTrackOptions: (track: Track) => void;
}

export function SearchView({
  query,
  searchMode,
  isSearching,
  searchError,
  results,
  favoriteIds,
  activeTrackId,
  focusSignal,
  topArtists = [],
  showTopArtists = true,
  spotifyTracks = [],
  spotifyConfigured = false,
  spotifyMode = 'none',
  spotifyPlaylist,
  isLoadingSpotify = false,
  onRefreshSpotify,
  onQueryChange,
  onSearchModeChange,
  onSubmitSearch,
  onClearQuery,
  onPlayTrack,
  onEnqueueTrack,
  onToggleFavorite,
  onOpenTrackOptions,
}: SearchViewProps) {
  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [showSuggestions, setShowSuggestions] = useState(false);
  const [activeSuggestionIdx, setActiveSuggestionIdx] = useState(-1);
  const [recentSearches, setRecentSearches] = useState<string[]>(() =>
    loadSearchHistory().filter(isValidSearchQuery)
  );
  const [recentSearchTracks, setRecentSearchTracks] = useState<Track[]>(() =>
    loadRecentSearchTracks()
  );
  const searchBoxRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (focusSignal && focusSignal > 0 && typeof window !== 'undefined' && window.innerWidth < 768) {
      inputRef.current?.focus();
      inputRef.current?.select();
    }
  }, [focusSignal]);

  useEffect(() => {
    const syncHistory = () => setRecentSearches(loadSearchHistory().filter(isValidSearchQuery));
    const onStorage = (e: StorageEvent) => {
      if (e.key === 'fm_search_history') syncHistory();
      if (e.key === RECENT_SEARCH_TRACKS_KEY) {
        setRecentSearchTracks(loadRecentSearchTracks());
      }
    };
    window.addEventListener('fm:search-history-updated', syncHistory);
    window.addEventListener('storage', onStorage);
    return () => {
      window.removeEventListener('fm:search-history-updated', syncHistory);
      window.removeEventListener('storage', onStorage);
    };
  }, []);

  const recordSearch = (term: string) => {
    if (!isValidSearchQuery(term)) return;
    const trimmed = term.trim();
    setRecentSearches((prev) => {
      const next = addSearchHistoryItem(prev, trimmed);
      saveSearchHistory(next);
      return next;
    });
  };

  const recordRecentSearchTrack = (track: Track) => {
    if (!track || !track.id) return;
    setRecentSearchTracks((prev) => {
      const next = [track, ...prev.filter((t) => t.id !== track.id)].slice(
        0,
        MAX_RECENT_SEARCH_TRACKS
      );
      saveRecentSearchTracks(next);
      return next;
    });
  };

  const handleClearRecentSearchTracks = () => {
    setRecentSearchTracks([]);
    saveRecentSearchTracks([]);
  };

  const handleFillRecentQuery = (term: string) => {
    setShowSuggestions(false);
    setActiveSuggestionIdx(-1);
    onQueryChange(term);
    if (typeof window !== 'undefined' && window.innerWidth < 768) {
      inputRef.current?.focus();
    }
  };

  const handleRemoveRecentSearch = (term: string) => {
    setRecentSearches((prev) => {
      const next = removeSearchHistoryItem(prev, term);
      saveSearchHistory(next);
      return next;
    });
  };

  useEffect(() => {
    setActiveSuggestionIdx(-1);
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

  const visibleSuggestions = suggestions.slice(0, 6);
  const suggestionsOpen =
    showSuggestions && query.trim().length > 0 && visibleSuggestions.length > 0;

  return (
    <div className="h-full overflow-y-auto px-4 sm:px-6 md:px-8 pt-4 pb-[calc(13.5rem+env(safe-area-inset-bottom,0px))] md:pb-[calc(9.5rem+env(safe-area-inset-bottom,0px))]">
      <div className="max-w-[1440px] mx-auto">
        <div className="flex items-center justify-between gap-3 mb-4">
          <h1 className="text-2xl sm:text-[28px] font-semibold tracking-tight text-[var(--fm-text)]">
            Search
          </h1>
          <SearchModeToggle
            mode={searchMode}
            onChange={onSearchModeChange}
            size="sm"
            className="md:hidden"
          />
        </div>

        <div
          ref={searchBoxRef}
          className="md:hidden"
          onBlur={(e) => {
            if (!searchBoxRef.current?.contains(e.relatedTarget as Node | null)) {
              setShowSuggestions(false);
              setActiveSuggestionIdx(-1);
            }
          }}
        >
          {/* Search Bar */}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (suggestionsOpen && activeSuggestionIdx >= 0 && visibleSuggestions[activeSuggestionIdx]) {
                const chosen = visibleSuggestions[activeSuggestionIdx];
                setShowSuggestions(false);
                setActiveSuggestionIdx(-1);
                recordSearch(chosen);
                onQueryChange(chosen);
                onSubmitSearch(chosen);
                return;
              }
              setShowSuggestions(false);
              setActiveSuggestionIdx(-1);
              recordSearch(query);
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
              ref={inputRef}
              type="text"
              value={query}
              aria-label="Search songs, artists, podcasts or moods"
              aria-expanded={suggestionsOpen}
              aria-autocomplete="list"
              onFocus={() => setShowSuggestions(true)}
              onKeyDown={(e) => {
                if (e.key === 'ArrowDown' && suggestionsOpen) {
                  e.preventDefault();
                  setActiveSuggestionIdx((idx) => (idx + 1) % visibleSuggestions.length);
                } else if (e.key === 'ArrowUp' && suggestionsOpen) {
                  e.preventDefault();
                  setActiveSuggestionIdx((idx) =>
                    idx <= 0 ? visibleSuggestions.length - 1 : idx - 1
                  );
                } else if (e.key === 'Escape') {
                  if (suggestionsOpen) {
                    setShowSuggestions(false);
                    setActiveSuggestionIdx(-1);
                  } else if (query) {
                    setSuggestions([]);
                    onClearQuery();
                  }
                }
              }}
              onChange={(e) => {
                setShowSuggestions(true);
                onQueryChange(e.target.value);
              }}
              placeholder={
                searchMode === 'youtube'
                  ? 'Search videos, live, covers, remixes'
                  : 'Songs, artists, podcasts, or links'
              }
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
                    setActiveSuggestionIdx(-1);
                    onClearQuery();
                    inputRef.current?.focus();
                  }}
                  className="w-7 h-7 rounded-full bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center transition-colors cursor-pointer"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              )
            )}
          </form>

          {/* Live Search Autocomplete Suggestions */}
          {suggestionsOpen && (
            <div
              role="listbox"
              aria-label="Search suggestions"
              className="mb-4 rounded-2xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] divide-y divide-[var(--fm-glass-border)] overflow-hidden"
            >
              {visibleSuggestions.map((sug, idx) => (
                <button
                  key={sug}
                  type="button"
                  role="option"
                  aria-selected={idx === activeSuggestionIdx}
                  onClick={() => {
                    setShowSuggestions(false);
                    setActiveSuggestionIdx(-1);
                    recordSearch(sug);
                    onQueryChange(sug);
                    onSubmitSearch(sug);
                  }}
                  className={`w-full px-4 py-2.5 flex items-center gap-3 text-left text-[13px] font-medium text-[var(--fm-text)] transition-colors cursor-pointer ${
                    idx === activeSuggestionIdx
                      ? 'bg-[var(--fm-surface-hover)]'
                      : 'hover:bg-[var(--fm-surface-hover)]'
                  }`}
                >
                  <Search className="w-3.5 h-3.5 text-[var(--fm-text-muted)] shrink-0" />
                  <span className="truncate">{sug}</span>
                </button>
              ))}
            </div>
          )}
        </div>

        {/* From Recent Searches Playable Track Strip */}
        {!query.trim() && recentSearchTracks.length > 0 && (
          <div className="mb-4">
            <div className="flex items-center justify-between gap-2 mb-2">
              <span className="text-xs font-semibold text-[var(--fm-text-muted)]">
                From recent searches
              </span>
              <button
                type="button"
                aria-label="Clear tracks from recent searches"
                title="Clear recent search tracks"
                onClick={handleClearRecentSearchTracks}
                className="w-6 h-6 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
            <div className="flex items-stretch gap-2.5 overflow-x-auto pb-1 no-scrollbar">
              {recentSearchTracks.map((track) => {
                const isActive = track.id === activeTrackId;
                return (
                  <button
                    key={`rst_${track.id}`}
                    type="button"
                    onClick={() => onPlayTrack(track, recentSearchTracks)}
                    className={`group shrink-0 w-[124px] sm:w-[136px] p-2 rounded-2xl border text-left transition-colors cursor-pointer ${
                      isActive
                        ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent-border)]'
                        : 'bg-[var(--fm-surface-card)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
                    }`}
                  >
                    <div className="relative aspect-square w-full rounded-xl overflow-hidden mb-2">
                      <TrackArtwork
                        src={track.thumbnail}
                        alt={track.title}
                        className="w-full h-full rounded-xl"
                      />
                      <span
                        className={`absolute bottom-1.5 right-1.5 w-7 h-7 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shadow-sm transition-opacity ${
                          isActive ? 'opacity-100' : 'opacity-0 group-hover:opacity-100 group-focus-visible:opacity-100'
                        }`}
                      >
                        <Play className="w-3.5 h-3.5 fill-current ml-0.5" />
                      </span>
                    </div>
                    <div
                      className={`text-xs font-medium truncate ${
                        isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                      }`}
                    >
                      {track.title}
                    </div>
                    <div className="text-[11px] text-[var(--fm-text-muted)] truncate mt-0.5">
                      {track.artist || 'Unknown artist'}
                    </div>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        {/* Recent Searches */}
        {!query.trim() && recentSearches.length > 0 && (
          <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-2 no-scrollbar">
            <span className="text-[11px] font-medium text-[var(--fm-text-muted)] shrink-0">
              Recent
            </span>
            {recentSearches.map((item) => (
              <div
                key={`recent_${item}`}
                className="shrink-0 h-7 pl-2.5 pr-1 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center gap-1"
              >
                <button
                  type="button"
                  onClick={() => {
                    setShowSuggestions(false);
                    recordSearch(item);
                    onQueryChange(item);
                    onSubmitSearch(item);
                  }}
                  className="flex items-center gap-1.5 text-xs font-medium text-[var(--fm-text)] hover:text-[var(--fm-accent)] transition-colors cursor-pointer"
                >
                  <Clock className="w-3 h-3 text-[var(--fm-text-muted)] shrink-0" />
                  <span>{item}</span>
                </button>
                <button
                  type="button"
                  aria-label={`Fill "${item}" into search box`}
                  title={`Fill "${item}" into search box`}
                  onClick={() => handleFillRecentQuery(item)}
                  className="w-5 h-5 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-accent)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                >
                  <ArrowUpLeft className="w-3 h-3" />
                </button>
                <button
                  type="button"
                  aria-label={`Remove ${item} from recent searches`}
                  onClick={() => handleRemoveRecentSearch(item)}
                  className="w-5 h-5 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer"
                >
                  <X className="w-3 h-3" />
                </button>
              </div>
            ))}
          </div>
        )}

        {/* Dynamic Most-Listened Artists Chips (hidden when disabled or no listening history yet) */}
        {showTopArtists && topArtists.length > 0 && (
          <div className="flex items-center gap-2 overflow-x-auto pb-2 mb-5 no-scrollbar">
            {topArtists.map((chip) => {
              const active = query.trim().toLowerCase() === chip.toLowerCase();
              return (
                <button
                  key={chip}
                  type="button"
                  onClick={() => {
                    setShowSuggestions(false);
                    recordSearch(chip);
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
        )}

        {searchError && (
          <div className="rounded-xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 text-xs text-[var(--fm-text-muted)] mb-4">
            {searchError}
          </div>
        )}

        {/* Results Header */}
        <div className="flex items-center justify-between gap-3 mb-3">
          <h2 className="text-base font-semibold text-[var(--fm-text)] tabular-nums">
            {query.trim()
              ? searchMode === 'youtube'
                ? `Videos (${results.length})`
                : `Songs (${results.length})`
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
                : 'Type a track title, artist, or paste a music link'}
            </p>
          </div>
        )}

        {/* Results List */}
        <div className="space-y-1">
              {results.map((track) => {
            const isLiked = favoriteIds.has(track.id);
            const isActive = track.id === activeTrackId;
            const trackSource = (track as TrackWithSource).source;
            return (
              <div
                key={`srch_${track.id}`}
                role="button"
                tabIndex={0}
                onClick={() => {
                  if (query.trim()) {
                    recordSearch(query);
                    recordRecentSearchTrack(track);
                  }
                  onPlayTrack(track, [track]);
                }}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    if (query.trim()) {
                      recordSearch(query);
                      recordRecentSearchTrack(track);
                    }
                    onPlayTrack(track, [track]);
                  }
                }}
                className={`flex items-center gap-3 p-2 rounded-xl cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-[var(--fm-accent)]/50 ${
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
                    {searchMode === 'youtube' && trackSource === 'youtube_video' && (
                      <span className="shrink-0 px-1.5 py-0.5 rounded bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[10px] font-medium text-[var(--fm-text-muted)]">
                        Video
                      </span>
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

        {/* Spotify / Optimized Suggestions Shelf when browsing Search */}
        {!query.trim() && (isLoadingSpotify || spotifyTracks.length > 0) && (
          <div className="mt-7">
            <SuggestedPicksSection
              tracks={spotifyTracks}
              spotifyConfigured={spotifyConfigured}
              spotifyMode={spotifyMode}
              spotifyPlaylist={spotifyPlaylist}
              isLoading={isLoadingSpotify}
              activeTrackId={activeTrackId}
              onPlayTrack={onPlayTrack}
              onEnqueueTrack={onEnqueueTrack}
              onOpenTrackOptions={onOpenTrackOptions}
              onRefresh={onRefreshSpotify}
            />
          </div>
        )}
      </div>
    </div>
  );
}
