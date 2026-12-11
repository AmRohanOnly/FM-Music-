import React, { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import {
  ArrowRight,
  ChevronLeft,
  ChevronRight,
  Clock,
  HardDrive,
  Palette,
  Search,
  Sliders,
  SlidersHorizontal,
  Smartphone,
  Wrench,
  X,
} from 'lucide-react';
import { inAppPlayer } from '../services/inAppPlayerManager';
import {
  AccentConfig,
  getStoredAccent,
  RadioTunerMode,
} from '../services/libraryStore';
import { AppearancePage } from './settings/AppearancePage';
import { EqualizerPage } from './settings/EqualizerPage';
import { LibraryBackupPage } from './settings/LibraryBackupPage';
import { PlaybackPage } from './settings/PlaybackPage';
import {
  getSettingsPageSummary,
  searchSettingsIndex,
  SETTINGS_GROUP_LABELS,
  SETTINGS_PAGES,
} from './settings/settingsCatalog';
import { TimersShortcutsPage } from './settings/TimersShortcutsPage';
import { ToolsDiagnosticsPage } from './settings/ToolsDiagnosticsPage';
import {
  RestoreMode,
  SettingsCategoryGroup,
  SettingsModalProps,
  SettingsPageId,
  SettingsSectionHighlight,
} from './settings/types';
import { UpdatesInfoPage } from './settings/UpdatesInfoPage';

export type { RestoreMode, SettingsModalProps, SettingsPageId };

const PAGE_ICONS: Record<SettingsPageId, React.ComponentType<{ className?: string }>> = {
  appearance: Palette,
  playback: SlidersHorizontal,
  equalizer: Sliders,
  timers: Clock,
  library: HardDrive,
  updates: Smartphone,
  tools: Wrench,
};

const GROUPS_ORDER: SettingsCategoryGroup[] = ['personalize', 'audio', 'system'];

function useIsDesktopSettingsLayout(): boolean {
  const [isDesktop, setIsDesktop] = useState<boolean>(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return true;
    }
    return window.matchMedia('(min-width: 768px)').matches;
  });

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return;
    const mql = window.matchMedia('(min-width: 768px)');
    setIsDesktop(mql.matches);
    const onChange = (e: MediaQueryListEvent) => setIsDesktop(e.matches);
    if (typeof mql.addEventListener === 'function') {
      mql.addEventListener('change', onChange);
      return () => mql.removeEventListener('change', onChange);
    }
    mql.addListener(onChange);
    return () => mql.removeListener(onChange);
  }, []);

  return isDesktop;
}

export function SettingsModal({
  isOpen,
  onClose,
  currentTheme,
  onSelectTheme,
  customization,
  onUpdateCustomization,
  sleepTimerRemainingSec,
  sleepAtTrackEnd,
  onSetSleepTimer,
  onSetSleepAtTrackEnd,
  skippedTrackCount,
  onResetSkipHistory,
  dynamicAccentHex,
  likedTracks,
  playlists,
  downloadedTracks,
  onRestoreBackup,
  onOpenDiagnostics,
  onNotify,
  updateCheckResult,
  updateCheckError,
  isCheckingUpdate,
  onCheckForUpdates,
  onOpenUpdatePrompt,
  initialPage,
  onOpenHandoff,
  onOpenLocalMusic,
  onOpenSoundCapsule,
  onOpenWebsite,
  downloadsDirectory,
  offlineTrackCount,
  offlineStorageBytes,
  localTrackCount,
  localFolderCount,
  onClearCache,
  radioTuner: radioTunerProp,
  onSelectRadioTuner: onSelectRadioTunerProp,
}: SettingsModalProps) {
  const isDesktop = useIsDesktopSettingsLayout();
  const [activePage, setActivePage] = useState<SettingsPageId>(initialPage || 'appearance');
  const [mobileView, setMobileView] = useState<'directory' | 'page'>(
    initialPage ? 'page' : 'directory'
  );
  const [searchQuery, setSearchQuery] = useState('');
  const [accentConfig, setAccentConfig] = useState<AccentConfig>(() => getStoredAccent());
  const [playerRadioTuner, setPlayerRadioTuner] = useState<RadioTunerMode>(
    () => inAppPlayer.getState().radioTuner
  );
  const [highlightedSection, setHighlightedSection] =
    useState<SettingsSectionHighlight | null>(null);

  const titleId = useId();
  const baseTabId = useId();
  const contentScrollRef = useRef<HTMLDivElement>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const tabButtonRefs = useRef<Partial<Record<SettingsPageId, HTMLButtonElement | null>>>({});
  const wasOpenRef = useRef(false);

  // Sync open transition state (without clobbering state while already open)
  useEffect(() => {
    if (isOpen && !wasOpenRef.current) {
      setSearchQuery('');
      setHighlightedSection(null);
      setAccentConfig(getStoredAccent());
      setPlayerRadioTuner(inAppPlayer.getState().radioTuner);
      if (initialPage) {
        setActivePage(initialPage);
        setMobileView('page');
      } else {
        setMobileView('directory');
      }
    }
    wasOpenRef.current = isOpen;
  }, [isOpen, initialPage]);

  // Keep live radioTuner synced when App.tsx doesn't pass explicit prop
  useEffect(() => {
    if (!isOpen || radioTunerProp !== undefined) return;
    setPlayerRadioTuner(inAppPlayer.getState().radioTuner);
    return inAppPlayer.subscribe((state) => {
      setPlayerRadioTuner(state.radioTuner);
    });
  }, [isOpen, radioTunerProp]);

  // Escape behavior: mobile subpage -> back to directory; directory or desktop -> close
  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        if (!isDesktop && mobileView === 'page') {
          setMobileView('directory');
          return;
        }
        onClose();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isOpen, isDesktop, mobileView, onClose]);

  // Smooth scroll & temporary highlight when jumping from search
  useEffect(() => {
    if (!isOpen || !highlightedSection) return;
    if (!isDesktop && mobileView !== 'page') return;

    const rafId = window.requestAnimationFrame(() => {
      const targetEl = document.getElementById(`settings-sec-${highlightedSection.sectionId}`);
      if (targetEl) {
        targetEl.scrollIntoView({ behavior: 'smooth', block: 'start' });
      }
    });
    const timer = window.setTimeout(() => {
      setHighlightedSection(null);
    }, 1800);

    return () => {
      window.cancelAnimationFrame(rafId);
      window.clearTimeout(timer);
    };
  }, [isOpen, highlightedSection, activePage, isDesktop, mobileView]);

  const effectiveRadioTuner = radioTunerProp ?? playerRadioTuner;
  const handleSelectRadioTuner = useCallback(
    (tuner: RadioTunerMode) => {
      if (onSelectRadioTunerProp) {
        onSelectRadioTunerProp(tuner);
      } else {
        inAppPlayer.setRadioTuner(tuner);
        setPlayerRadioTuner(tuner);
      }
    },
    [onSelectRadioTunerProp]
  );

  const searchResults = useMemo(() => searchSettingsIndex(searchQuery), [searchQuery]);
  const hasSearchQuery = searchQuery.trim().length > 0;

  const selectPage = useCallback((pageId: SettingsPageId, fromMobileDirectory = false) => {
    setActivePage(pageId);
    setSearchQuery('');
    setHighlightedSection(null);
    if (fromMobileDirectory) {
      setMobileView('page');
    }
    window.requestAnimationFrame(() => {
      contentScrollRef.current?.scrollTo({ top: 0 });
    });
  }, []);

  const jumpToSearchResult = useCallback(
    (pageId: SettingsPageId, sectionId: string) => {
      setActivePage(pageId);
      setMobileView('page');
      setSearchQuery('');
      setHighlightedSection({ sectionId, nonce: Date.now() });
    },
    []
  );

  const handleRailKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    const idx = SETTINGS_PAGES.findIndex((p) => p.id === activePage);
    if (idx < 0) return;
    let nextIdx: number | null = null;
    if (e.key === 'ArrowDown') {
      nextIdx = (idx + 1) % SETTINGS_PAGES.length;
    } else if (e.key === 'ArrowUp') {
      nextIdx = (idx - 1 + SETTINGS_PAGES.length) % SETTINGS_PAGES.length;
    } else if (e.key === 'Home') {
      nextIdx = 0;
    } else if (e.key === 'End') {
      nextIdx = SETTINGS_PAGES.length - 1;
    }
    if (nextIdx !== null) {
      e.preventDefault();
      const targetPage = SETTINGS_PAGES[nextIdx];
      selectPage(targetPage.id);
      tabButtonRefs.current[targetPage.id]?.focus();
    }
  };

  if (!isOpen) return null;

  const activePageConfig =
    SETTINGS_PAGES.find((p) => p.id === activePage) || SETTINGS_PAGES[0];
  const ActivePageIcon = PAGE_ICONS[activePageConfig.id];
  const effectiveOfflineCount = offlineTrackCount ?? downloadedTracks.length;
  const updateAvailable = Boolean(updateCheckResult?.updateAvailable);
  const highlightedSectionId = highlightedSection?.sectionId ?? null;

  const pageSummaries = (pageId: SettingsPageId) =>
    getSettingsPageSummary({
      pageId,
      currentTheme,
      customization,
      sleepTimerRemainingSec,
      sleepAtTrackEnd,
      likedCount: likedTracks.length,
      offlineCount: effectiveOfflineCount,
      updateAvailable,
    });

  const renderActivePageBody = () => {
    switch (activePage) {
      case 'appearance':
        return (
          <AppearancePage
            currentTheme={currentTheme}
            onSelectTheme={onSelectTheme}
            accentConfig={accentConfig}
            onAccentConfigChange={setAccentConfig}
            customization={customization}
            onUpdateCustomization={onUpdateCustomization}
            dynamicAccentHex={dynamicAccentHex}
            onNotify={onNotify}
            highlightedSectionId={highlightedSectionId}
          />
        );
      case 'playback':
        return (
          <PlaybackPage
            customization={customization}
            onUpdateCustomization={onUpdateCustomization}
            skippedTrackCount={skippedTrackCount}
            onResetSkipHistory={onResetSkipHistory}
            radioTuner={effectiveRadioTuner}
            onSelectRadioTuner={handleSelectRadioTuner}
            onNotify={onNotify}
            highlightedSectionId={highlightedSectionId}
          />
        );
      case 'equalizer':
        return (
          <EqualizerPage
            customization={customization}
            onUpdateCustomization={onUpdateCustomization}
            onNotify={onNotify}
            highlightedSectionId={highlightedSectionId}
          />
        );
      case 'timers':
        return (
          <TimersShortcutsPage
            sleepTimerRemainingSec={sleepTimerRemainingSec}
            sleepAtTrackEnd={sleepAtTrackEnd}
            onSetSleepTimer={onSetSleepTimer}
            onSetSleepAtTrackEnd={onSetSleepAtTrackEnd}
            onNotify={onNotify}
            highlightedSectionId={highlightedSectionId}
          />
        );
      case 'library':
        return (
          <LibraryBackupPage
            currentTheme={currentTheme}
            accentConfig={accentConfig}
            customization={customization}
            likedTracks={likedTracks}
            playlists={playlists}
            downloadedTracks={downloadedTracks}
            onRestoreBackup={onRestoreBackup}
            onNotify={onNotify}
            downloadsDirectory={downloadsDirectory}
            offlineTrackCount={offlineTrackCount}
            offlineStorageBytes={offlineStorageBytes}
            onClearCache={onClearCache}
            highlightedSectionId={highlightedSectionId}
          />
        );
      case 'updates':
        return (
          <UpdatesInfoPage
            updateCheckResult={updateCheckResult}
            updateCheckError={updateCheckError}
            isCheckingUpdate={isCheckingUpdate}
            onCheckForUpdates={onCheckForUpdates}
            onOpenUpdatePrompt={onOpenUpdatePrompt}
            onOpenWebsite={onOpenWebsite}
            onClose={onClose}
            onNotify={onNotify}
            highlightedSectionId={highlightedSectionId}
          />
        );
      case 'tools':
        return (
          <ToolsDiagnosticsPage
            onClose={onClose}
            onOpenDiagnostics={onOpenDiagnostics}
            onOpenHandoff={onOpenHandoff}
            onOpenLocalMusic={onOpenLocalMusic}
            onOpenSoundCapsule={onOpenSoundCapsule}
            downloadsDirectory={downloadsDirectory}
            localTrackCount={localTrackCount}
            localFolderCount={localFolderCount}
            highlightedSectionId={highlightedSectionId}
          />
        );
    }
  };

  const renderSearchResultsList = () => (
    <div className="space-y-2.5">
      <div className="flex items-center justify-between gap-2 px-0.5">
        <span className="text-xs font-medium text-[var(--fm-text-muted)] tabular-nums">
          {searchResults.length} {searchResults.length === 1 ? 'matching setting' : 'matching settings'}
        </span>
        <button
          type="button"
          onClick={() => setSearchQuery('')}
          className="text-xs font-semibold text-[var(--fm-accent)] hover:underline cursor-pointer"
        >
          Clear search
        </button>
      </div>

      {searchResults.length === 0 ? (
        <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-6 text-center space-y-2">
          <p className="text-sm font-semibold text-[var(--fm-text)]">
            No settings match &ldquo;{searchQuery.trim()}&rdquo;
          </p>
          <p className="text-xs text-[var(--fm-text-muted)]">
            Try searching for theme, crossfade, equalizer, sleep, backup, or shortcuts.
          </p>
        </div>
      ) : (
        <div className="space-y-2">
          {searchResults.map((entry) => {
            const targetPage = SETTINGS_PAGES.find((p) => p.id === entry.pageId);
            const EntryIcon = PAGE_ICONS[entry.pageId];
            return (
              <button
                key={entry.id}
                type="button"
                onClick={() => jumpToSearchResult(entry.pageId, entry.sectionId)}
                className="w-full p-3.5 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] hover:border-[var(--fm-accent-border)] text-left flex items-center justify-between gap-3 transition-colors cursor-pointer"
              >
                <div className="flex items-start gap-3 min-w-0">
                  <div className="w-8 h-8 rounded-xl bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] flex items-center justify-center shrink-0 mt-0.5">
                    <EntryIcon className="w-4 h-4" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[var(--fm-text)] truncate">
                      {entry.title}
                    </div>
                    <p className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5">
                      {entry.subtitle}
                    </p>
                    {targetPage && (
                      <span className="inline-block text-[11px] font-medium text-[var(--fm-accent)] mt-1">
                        {targetPage.label}
                      </span>
                    )}
                  </div>
                </div>
                <ArrowRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
              </button>
            );
          })}
        </div>
      )}
    </div>
  );

  const renderSearchField = (placeholder = 'Search settings...') => (
    <div className="relative flex items-center">
      <Search className="w-4 h-4 text-[var(--fm-text-muted)] absolute left-3 pointer-events-none" />
      <input
        ref={searchInputRef}
        type="search"
        value={searchQuery}
        onChange={(e) => setSearchQuery(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' && searchResults.length > 0) {
            e.preventDefault();
            jumpToSearchResult(searchResults[0].pageId, searchResults[0].sectionId);
          }
        }}
        placeholder={placeholder}
        aria-label="Search settings"
        className="w-full h-10 pl-9 pr-8 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] text-xs sm:text-sm text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/65 focus:border-[var(--fm-accent)]"
      />
      {hasSearchQuery && (
        <button
          type="button"
          onClick={() => setSearchQuery('')}
          aria-label="Clear settings search"
          className="w-6 h-6 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] absolute right-2 cursor-pointer"
        >
          <X className="w-3.5 h-3.5" />
        </button>
      )}
    </div>
  );

  return (
    <div
      className="fixed inset-0 z-50 bg-black/70 flex items-end md:items-center justify-center p-0 md:p-4 animate-fade-in"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        onClick={(e) => e.stopPropagation()}
        className="liquid-glass-strong w-full h-[92dvh] max-h-[92dvh] md:w-full md:max-w-4xl lg:max-w-[940px] md:h-[min(86vh,720px)] md:max-h-[86vh] rounded-t-3xl md:rounded-3xl text-[var(--fm-text)] animate-scale-in flex flex-col overflow-hidden"
      >
        {/* Top Header */}
        <header className="px-4 py-3.5 md:px-6 md:py-4 border-b border-[var(--fm-glass-border)] flex items-center justify-between gap-3 shrink-0">
          {!isDesktop && mobileView === 'page' ? (
            <div className="flex items-center gap-2 min-w-0">
              <button
                type="button"
                onClick={() => setMobileView('directory')}
                aria-label="Back to Settings directory"
                className="min-h-10 pl-2 pr-3 rounded-xl liquid-glass-button inline-flex items-center gap-1 text-xs font-semibold text-[var(--fm-text)] cursor-pointer shrink-0"
              >
                <ChevronLeft className="w-4 h-4" />
                <span>Settings</span>
              </button>
              <h2 id={titleId} className="text-base font-semibold tracking-tight truncate">
                {activePageConfig.label}
              </h2>
            </div>
          ) : (
            <div className="flex items-center gap-2 min-w-0">
              {isDesktop ? (
                <nav aria-label="Settings breadcrumb" className="flex items-center gap-2 min-w-0">
                  <button
                    type="button"
                    onClick={() => setSearchQuery('')}
                    className={`text-base lg:text-lg font-semibold tracking-tight ${
                      hasSearchQuery
                        ? 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer'
                        : 'text-[var(--fm-text)]'
                    }`}
                    id={titleId}
                  >
                    Settings
                  </button>
                  <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
                  <span className="text-sm font-medium text-[var(--fm-text-muted)] truncate flex items-center gap-1.5">
                    {hasSearchQuery ? (
                      'Search results'
                    ) : (
                      <>
                        <ActivePageIcon className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
                        <span className="text-[var(--fm-text)] truncate">{activePageConfig.label}</span>
                      </>
                    )}
                  </span>
                </nav>
              ) : (
                <div className="min-w-0">
                  <h2 id={titleId} className="text-lg font-semibold tracking-tight">
                    Settings
                  </h2>
                  <p className="text-xs text-[var(--fm-text-muted)] truncate">
                    {SETTINGS_PAGES.length} categories · Preferences &amp; tools
                  </p>
                </div>
              )}
            </div>
          )}

          <div className="flex items-center gap-2.5 shrink-0">
            {isDesktop && <div className="w-60 lg:w-72">{renderSearchField()}</div>}
            <button
              type="button"
              onClick={onClose}
              className="w-10 h-10 rounded-full liquid-glass-button flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer shrink-0"
              aria-label="Close settings"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </header>

        {/* Main Workspace Body */}
        {isDesktop ? (
          <div className="flex-1 min-h-0 flex overflow-hidden">
            {/* Desktop Left Navigation Rail */}
            <aside className="w-60 lg:w-64 shrink-0 border-r border-[var(--fm-glass-border)] overflow-y-auto overscroll-contain p-3 space-y-4">
              <div
                role="tablist"
                aria-orientation="vertical"
                aria-label="Settings pages"
                onKeyDown={handleRailKeyDown}
                className="space-y-4"
              >
                {GROUPS_ORDER.map((group) => {
                  const groupPages = SETTINGS_PAGES.filter((p) => p.group === group);
                  return (
                    <div key={group} className="space-y-1">
                      <div className="px-2.5 pb-1 text-xs font-medium text-[var(--fm-text-muted)]">
                        {SETTINGS_GROUP_LABELS[group]}
                      </div>
                      {groupPages.map((page) => {
                        const PageIcon = PAGE_ICONS[page.id];
                        const isSelected = !hasSearchQuery && activePage === page.id;
                        const tabId = `${baseTabId}-tab-${page.id}`;
                        const panelId = `${baseTabId}-panel-${page.id}`;
                        const showUpdateDot = page.id === 'updates' && updateAvailable;

                        return (
                          <button
                            key={page.id}
                            ref={(el) => {
                              tabButtonRefs.current[page.id] = el;
                            }}
                            id={tabId}
                            role="tab"
                            type="button"
                            aria-selected={isSelected}
                            aria-controls={panelId}
                            tabIndex={isSelected || (hasSearchQuery && page.id === activePage) ? 0 : -1}
                            onClick={() => selectPage(page.id)}
                            className={`w-full px-3 py-2.5 rounded-xl text-left flex items-center gap-2.5 transition-colors cursor-pointer relative ${
                              isSelected
                                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-xs'
                                : 'text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)]'
                            }`}
                          >
                            <PageIcon
                              className={`w-4 h-4 shrink-0 ${
                                isSelected ? 'text-[var(--fm-accent-fg)]' : 'text-[var(--fm-accent)]'
                              }`}
                            />
                            <div className="min-w-0 flex-1">
                              <div className="text-xs font-semibold truncate">{page.label}</div>
                              <div
                                className={`text-[11px] truncate tabular-nums ${
                                  isSelected
                                    ? 'text-[var(--fm-accent-fg)]/80'
                                    : 'text-[var(--fm-text-muted)]'
                                }`}
                              >
                                {pageSummaries(page.id)}
                              </div>
                            </div>
                            {showUpdateDot && !isSelected && (
                              <span
                                aria-label="Update available"
                                className="w-2 h-2 rounded-full bg-[var(--fm-accent)] shrink-0"
                              />
                            )}
                          </button>
                        );
                      })}
                    </div>
                  );
                })}
              </div>
            </aside>

            {/* Desktop Right Content Pane */}
            <div
              ref={contentScrollRef}
              className="flex-1 min-w-0 overflow-y-auto overscroll-contain p-5 lg:p-6 pb-8"
            >
              {hasSearchQuery ? (
                renderSearchResultsList()
              ) : (
                <div
                  role="tabpanel"
                  id={`${baseTabId}-panel-${activePage}`}
                  aria-labelledby={`${baseTabId}-tab-${activePage}`}
                  tabIndex={0}
                  className="space-y-4 focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--fm-accent)] rounded-2xl"
                >
                  <div className="pb-1">
                    <h3 className="text-base font-semibold text-[var(--fm-text)]">
                      {activePageConfig.label}
                    </h3>
                    <p className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                      {activePageConfig.description}
                    </p>
                  </div>
                  {renderActivePageBody()}
                </div>
              )}
            </div>
          </div>
        ) : (
          /* Mobile Directory & Drill-In Full Pages */
          <div
            ref={contentScrollRef}
            className="flex-1 min-h-0 overflow-y-auto overscroll-contain p-4 pb-[max(1.25rem,env(safe-area-inset-bottom))]"
          >
            {mobileView === 'directory' ? (
              <div className="space-y-4">
                {renderSearchField('Search all settings...')}

                {hasSearchQuery ? (
                  renderSearchResultsList()
                ) : (
                  <div className="space-y-4">
                    {GROUPS_ORDER.map((group) => {
                      const groupPages = SETTINGS_PAGES.filter((p) => p.group === group);
                      return (
                        <div key={group} className="space-y-2">
                          <div className="px-1 text-xs font-medium text-[var(--fm-text-muted)]">
                            {SETTINGS_GROUP_LABELS[group]}
                          </div>
                          <div className="space-y-2">
                            {groupPages.map((page) => {
                              const PageIcon = PAGE_ICONS[page.id];
                              const showUpdateDot = page.id === 'updates' && updateAvailable;
                              return (
                                <button
                                  key={page.id}
                                  type="button"
                                  onClick={() => selectPage(page.id, true)}
                                  className="w-full min-h-[64px] p-3.5 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] text-left flex items-center justify-between gap-3 transition-colors cursor-pointer"
                                >
                                  <div className="flex items-center gap-3 min-w-0">
                                    <div className="w-10 h-10 rounded-xl bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)]/40 text-[var(--fm-accent)] flex items-center justify-center shrink-0">
                                      <PageIcon className="w-5 h-5" />
                                    </div>
                                    <div className="min-w-0">
                                      <div className="flex items-center gap-2">
                                        <span className="text-sm font-semibold text-[var(--fm-text)] truncate">
                                          {page.label}
                                        </span>
                                        {showUpdateDot && (
                                          <span
                                            aria-label="Update available"
                                            className="w-2 h-2 rounded-full bg-[var(--fm-accent)] shrink-0"
                                          />
                                        )}
                                      </div>
                                      <div className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5 tabular-nums">
                                        {pageSummaries(page.id)}
                                      </div>
                                    </div>
                                  </div>
                                  <ChevronRight className="w-4 h-4 text-[var(--fm-text-muted)] shrink-0" />
                                </button>
                              );
                            })}
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>
            ) : (
              <div className="space-y-4">
                <p className="text-xs text-[var(--fm-text-muted)] leading-relaxed">
                  {activePageConfig.description}
                </p>
                {renderActivePageBody()}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
