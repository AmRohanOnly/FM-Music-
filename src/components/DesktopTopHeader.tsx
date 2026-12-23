import { useEffect, useRef, useState } from 'react';
import { History, Loader2, Menu, Search, User, X } from 'lucide-react';
import { publicAssetUrl } from '../services/apiBase';
import { musicNetworkClient } from '../services/musicNetworkClient';
import {
  addSearchHistoryItem,
  loadSearchHistory,
  saveSearchHistory,
} from '../services/libraryStore';
import { SearchMode, SearchModeToggle } from './SearchModeToggle';

interface DesktopTopHeaderProps {
  query: string;
  searchMode: SearchMode;
  isSearching: boolean;
  isSearchTabActive: boolean;
  isSidebarPinned: boolean;
  isSidebarOpen: boolean;
  updateAvailable: boolean;
  focusSignal?: number;
  onQueryChange: (q: string) => void;
  onSearchModeChange: (mode: SearchMode) => void;
  onSubmitSearch: (q: string) => void;
  onClearQuery: () => void;
  onToggleSidebar: () => void;
  onOpenHistory: () => void;
  onOpenProfile: () => void;
}

export function DesktopTopHeader({
  query,
  searchMode,
  isSearching,
  isSearchTabActive,
  isSidebarPinned,
  isSidebarOpen,
  updateAvailable,
  focusSignal,
  onQueryChange,
  onSearchModeChange,
  onSubmitSearch,
  onClearQuery,
  onToggleSidebar,
  onOpenHistory,
  onOpenProfile,
}: DesktopTopHeaderProps) {
  const [isFocused, setIsFocused] = useState(false);
  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [activeIdx, setActiveIdx] = useState(-1);
  const containerRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (focusSignal && focusSignal > 0 && !isSearchTabActive) {
      inputRef.current?.focus();
      inputRef.current?.select();
    }
  }, [focusSignal, isSearchTabActive]);

  useEffect(() => {
    setActiveIdx(-1);
    const trimmed = query.trim();
    if (!isFocused || isSearchTabActive || !trimmed || /^https?:\/\//i.test(trimmed)) {
      setSuggestions([]);
      return;
    }
    let cancelled = false;
    const timer = setTimeout(() => {
      musicNetworkClient
        .fetchSearchSuggestions(trimmed)
        .then((items) => {
          if (!cancelled && Array.isArray(items)) {
            setSuggestions(items.slice(0, 6));
          }
        })
        .catch(() => {});
    }, 170);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [query, isFocused, isSearchTabActive]);

  const recordSearch = (term: string) => {
    const trimmed = term.trim();
    if (!trimmed || /^https?:\/\//i.test(trimmed)) return;
    const next = addSearchHistoryItem(loadSearchHistory(), trimmed);
    saveSearchHistory(next);
  };

  // Search mode switcher is ONLY shown when user opens/focuses the search UI
  const showModeToggle = isFocused || isSearchTabActive;
  const showDropdown =
    isFocused && !isSearchTabActive && query.trim().length > 0 && suggestions.length > 0;

  const isMac =
    typeof navigator !== 'undefined' &&
    /mac|iphone|ipad|ipod/i.test(navigator.platform || navigator.userAgent || '');
  const shortcutLabel = isMac ? '⌘K' : 'Ctrl K';
  const shortcutTitle = isMac ? 'Search (⌘K or ⌘F)' : 'Search (Ctrl+K or Ctrl+F)';

  return (
    <header className="hidden md:flex relative z-20 h-14 shrink-0 px-4 lg:px-6 items-center justify-between gap-2.5 lg:gap-4 border-b border-[var(--fm-glass-border)] bg-[var(--fm-header-bg)] backdrop-blur-xl">
      {/* Left: Menu trigger + Brand */}
      <div className="flex items-center gap-2.5 shrink-0 min-w-0">
        <button
          type="button"
          onClick={onToggleSidebar}
          aria-label={isSidebarPinned || isSidebarOpen ? 'Hide navigation sidebar' : 'Open navigation sidebar'}
          title={isSidebarPinned ? 'Unpin sidebar' : 'Toggle menu'}
          className={`w-9 h-9 rounded-full flex items-center justify-center transition-colors cursor-pointer shrink-0 ${
            isSidebarPinned || isSidebarOpen
              ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]'
              : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)]'
          }`}
        >
          <Menu className="w-[18px] h-[18px]" />
        </button>
        {!isSidebarPinned && (
          <div className="flex items-center gap-2 shrink-0">
            <img
              src={publicAssetUrl('app-icon.svg')}
              alt=""
              className="w-5 h-5 rounded-md shrink-0"
            />
            <span className="hidden lg:inline text-sm font-semibold tracking-tight text-[var(--fm-text)]">
              FM Music
            </span>
          </div>
        )}
      </div>

      {/* Center: Persistent search bar + contextual mode toggle */}
      <div
        ref={containerRef}
        onBlur={(e) => {
          if (!containerRef.current?.contains(e.relatedTarget as Node | null)) {
            setIsFocused(false);
            setActiveIdx(-1);
          }
        }}
        className="relative flex-1 max-w-2xl flex items-center gap-2.5 min-w-0"
      >
        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (showDropdown && activeIdx >= 0 && suggestions[activeIdx]) {
              const chosen = suggestions[activeIdx];
              recordSearch(chosen);
              setSuggestions([]);
              setActiveIdx(-1);
              onQueryChange(chosen);
              onSubmitSearch(chosen);
              return;
            }
            recordSearch(query);
            setSuggestions([]);
            setActiveIdx(-1);
            onSubmitSearch(query);
          }}
          className={`flex-1 min-w-0 h-9 rounded-full bg-[var(--fm-input-bg)] border px-3.5 flex items-center gap-2.5 transition-colors ${
            isFocused || (isSearchTabActive && query.trim())
              ? 'border-[var(--fm-accent-border)]'
              : 'border-[var(--fm-glass-border)] hover:border-[var(--fm-text-muted)]/35'
          }`}
        >
          <Search
            className={`w-4 h-4 shrink-0 transition-colors ${
              isFocused || query.trim() ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text-muted)]'
            }`}
          />
          <input
            ref={inputRef}
            type="text"
            value={query}
            aria-label="Search songs, artists, or YouTube links"
            aria-expanded={showDropdown}
            aria-autocomplete="list"
            placeholder={
              searchMode === 'youtube'
                ? 'Search YouTube videos, live, covers...'
                : 'Search songs, artists, or links'
            }
            onFocus={() => setIsFocused(true)}
            onChange={(e) => {
              setIsFocused(true);
              onQueryChange(e.target.value);
            }}
            onKeyDown={(e) => {
              if (e.key === 'ArrowDown' && showDropdown) {
                e.preventDefault();
                setActiveIdx((idx) => (idx + 1) % suggestions.length);
              } else if (e.key === 'ArrowUp' && showDropdown) {
                e.preventDefault();
                setActiveIdx((idx) => (idx <= 0 ? suggestions.length - 1 : idx - 1));
              } else if (e.key === 'Escape') {
                if (showDropdown) {
                  setSuggestions([]);
                  setActiveIdx(-1);
                } else if (query) {
                  onClearQuery();
                } else {
                  setIsFocused(false);
                  inputRef.current?.blur();
                }
              }
            }}
            className="flex-1 min-w-0 bg-transparent text-sm text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)] focus:outline-none"
          />
          {isSearching ? (
            <Loader2 className="w-3.5 h-3.5 animate-spin text-[var(--fm-accent)] shrink-0" />
          ) : query ? (
            <button
              type="button"
              aria-label="Clear search"
              title="Clear search"
              onMouseDown={(e) => e.preventDefault()}
              onClick={() => {
                setSuggestions([]);
                setActiveIdx(-1);
                onClearQuery();
                inputRef.current?.focus();
              }}
              className="w-5 h-5 rounded-full bg-[var(--fm-surface-card)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center transition-colors cursor-pointer shrink-0"
            >
              <X className="w-3 h-3" />
            </button>
          ) : (
            !isFocused && (
              <kbd
                title={shortcutTitle}
                className="hidden lg:inline-flex items-center px-1.5 py-0.5 rounded-md bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[10px] font-medium text-[var(--fm-text-muted)] shrink-0 tracking-tight"
              >
                {shortcutLabel}
              </kbd>
            )
          )}
        </form>

        {/* Contextual Songs Only | YouTube toggle (hidden when search is closed/idle) */}
        {showModeToggle && (
          <SearchModeToggle
            mode={searchMode}
            onChange={onSearchModeChange}
            size="sm"
          />
        )}

        {/* Autocomplete dropdown when searching from Home/Library */}
        {showDropdown && (
          <div
            role="listbox"
            aria-label="Search suggestions"
            className="absolute left-0 right-0 top-[calc(100%+8px)] rounded-2xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] shadow-2xl divide-y divide-[var(--fm-glass-border)] overflow-hidden z-40"
          >
            {suggestions.map((sug, idx) => (
              <button
                key={sug}
                type="button"
                role="option"
                aria-selected={idx === activeIdx}
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => {
                  recordSearch(sug);
                  setSuggestions([]);
                  setActiveIdx(-1);
                  onQueryChange(sug);
                  onSubmitSearch(sug);
                }}
                className={`w-full px-4 py-2.5 flex items-center gap-3 text-left text-[13px] font-medium text-[var(--fm-text)] transition-colors cursor-pointer ${
                  idx === activeIdx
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

      {/* Right: Quick icons */}
      <div className="flex items-center gap-1.5 shrink-0">
        <button
          type="button"
          onClick={onOpenHistory}
          aria-label="Listening history"
          title="Listening history"
          className="w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition-colors cursor-pointer"
        >
          <History className="w-[17px] h-[17px]" />
        </button>
        <button
          type="button"
          onClick={onOpenProfile}
          aria-label="Profile and settings"
          title="Profile and settings"
          className="relative w-9 h-9 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] flex items-center justify-center text-[var(--fm-text)] transition-colors cursor-pointer"
        >
          <User className="w-[17px] h-[17px]" />
          {updateAvailable && (
            <span
              aria-label="Update available"
              className="absolute top-1.5 right-1.5 w-2 h-2 rounded-full bg-[var(--fm-accent)]"
            />
          )}
        </button>
      </div>
    </header>
  );
}
