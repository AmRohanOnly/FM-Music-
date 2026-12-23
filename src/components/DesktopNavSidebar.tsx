import { useEffect, useRef } from 'react';
import {
  BarChart3,
  History,
  Home,
  Library,
  ListMusic,
  Pin,
  PinOff,
  Plus,
  Search,
  Settings,
  SlidersHorizontal,
  Smartphone,
  Users,
} from 'lucide-react';
import { publicAssetUrl } from '../services/apiBase';

export type DesktopNavTab = 'home' | 'search' | 'library';

interface DesktopNavSidebarProps {
  currentTab: DesktopNavTab;
  isPinned: boolean;
  isOpen: boolean;
  hasCurrentTrack?: boolean;
  queueCount: number;
  updateAvailable: boolean;
  topOffsetPx: number;
  onOpenChange: (open: boolean) => void;
  onTogglePin: () => void;
  onSelectTab: (tab: DesktopNavTab) => void;
  onFocusSearch: () => void;
  onOpenQueue: () => void;
  onOpenHistory: () => void;
  onOpenCommunity: () => void;
  onOpenSoundCapsule: () => void;
  onOpenImportPlaylist: () => void;
  onOpenEqualizer: () => void;
  onOpenProfile: () => void;
  onInstallApp?: () => void;
}

export function DesktopNavSidebar({
  currentTab,
  isPinned,
  isOpen,
  hasCurrentTrack: _hasCurrentTrack,
  queueCount,
  updateAvailable,
  topOffsetPx,
  onOpenChange,
  onTogglePin,
  onSelectTab,
  onFocusSearch,
  onOpenQueue,
  onOpenHistory,
  onOpenCommunity,
  onOpenSoundCapsule,
  onOpenImportPlaylist,
  onOpenEqualizer,
  onOpenProfile,
  onInstallApp,
}: DesktopNavSidebarProps) {
  const closeTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const sidebarRef = useRef<HTMLElement>(null);

  const cancelClose = () => {
    if (closeTimerRef.current) {
      clearTimeout(closeTimerRef.current);
      closeTimerRef.current = null;
    }
  };

  const scheduleClose = () => {
    if (isPinned) return;
    cancelClose();
    closeTimerRef.current = setTimeout(() => {
      onOpenChange(false);
    }, 180);
  };

  useEffect(() => {
    return () => cancelClose();
  }, []);

  const visible = isPinned || isOpen;

  const primaryItems: Array<{
    id: DesktopNavTab;
    label: string;
    Icon: typeof Home;
    onClick: () => void;
  }> = [
    { id: 'home', label: 'Home', Icon: Home, onClick: () => onSelectTab('home') },
    {
      id: 'search',
      label: 'Search',
      Icon: Search,
      onClick: () => {
        onSelectTab('search');
        onFocusSearch();
      },
    },
    { id: 'library', label: 'Library', Icon: Library, onClick: () => onSelectTab('library') },
  ];

  const utilityItems: Array<{
    label: string;
    Icon: typeof History;
    badge?: number | boolean;
    onClick: () => void;
  }> = [
    { label: 'Queue', Icon: ListMusic, badge: queueCount > 0 ? queueCount : undefined, onClick: onOpenQueue },
    { label: 'History', Icon: History, onClick: onOpenHistory },
    { label: 'Community', Icon: Users, onClick: onOpenCommunity },
    { label: 'Sound Capsule', Icon: BarChart3, onClick: onOpenSoundCapsule },
    { label: 'Import Playlist', Icon: Plus, onClick: onOpenImportPlaylist },
    { label: 'Equalizer', Icon: SlidersHorizontal, onClick: onOpenEqualizer },
  ];

  return (
    <div className="hidden md:block">
      {/* Left-edge hover & keyboard trigger zone (visible only while sidebar is collapsed) */}
      {!visible && (
        <div
          onMouseEnter={() => {
            cancelClose();
            onOpenChange(true);
          }}
          style={{ top: topOffsetPx, bottom: 0 }}
          className="fixed left-0 z-[35] w-4 flex items-center justify-start group cursor-pointer"
        >
          <button
            type="button"
            aria-label="Open navigation sidebar"
            title="Hover or click to open menu"
            onFocus={() => {
              cancelClose();
              onOpenChange(true);
            }}
            onClick={() => {
              cancelClose();
              onOpenChange(true);
            }}
            className="w-4 h-28 flex items-center justify-center focus:outline-none cursor-pointer"
          >
            <span className="fm-sidebar-edge-handle w-1 h-12 rounded-full bg-[var(--fm-text-muted)]/35 group-hover:bg-[var(--fm-accent)] group-hover:h-16 group-focus-within:bg-[var(--fm-accent)] group-focus-within:h-16" />
          </button>
        </div>
      )}

      {/* Subtle click-to-dismiss backdrop scrim while auto-hide overlay drawer is open */}
      {!isPinned && visible && (
        <div
          aria-hidden="true"
          onClick={() => {
            cancelClose();
            onOpenChange(false);
          }}
          style={{ top: topOffsetPx, bottom: 0 }}
          className="fm-sidebar-scrim fixed inset-x-0 z-[32] bg-black/45 backdrop-blur-[1.5px]"
        />
      )}

      {/* Auto-hiding left navigation drawer / pinned rail */}
      <aside
        ref={sidebarRef}
        aria-label="Primary navigation"
        aria-hidden={!visible}
        data-open={visible ? 'true' : 'false'}
        data-pinned={isPinned ? 'true' : 'false'}
        onMouseEnter={() => {
          cancelClose();
          if (!isPinned) onOpenChange(true);
        }}
        onMouseLeave={scheduleClose}
        onFocusCapture={() => {
          cancelClose();
          if (!isPinned) onOpenChange(true);
        }}
        onBlurCapture={(e) => {
          if (isPinned) return;
          if (!sidebarRef.current?.contains(e.relatedTarget as Node | null)) {
            scheduleClose();
          }
        }}
        onKeyDown={(e) => {
          if (e.key === 'Escape' && !isPinned && visible) {
            e.stopPropagation();
            cancelClose();
            onOpenChange(false);
          }
        }}
        style={{ top: topOffsetPx, bottom: 0 }}
        className={`fm-desktop-sidebar fixed left-0 z-[35] w-[232px] flex flex-col border-r border-[var(--fm-sidebar-border,var(--fm-glass-border))] bg-[var(--fm-sidebar-bg,var(--fm-bg-elevated))] backdrop-blur-2xl ${
          visible
            ? `translate-x-0 ${isPinned ? 'shadow-none' : 'shadow-2xl shadow-black/60'}`
            : '-translate-x-full pointer-events-none'
        }`}
      >
        {/* Sidebar Header */}
        <div className="h-14 px-3.5 flex items-center justify-between gap-2 border-b border-[var(--fm-sidebar-border,var(--fm-glass-border))] shrink-0">
          <div className="flex items-center gap-2.5 min-w-0">
            <img
              src={publicAssetUrl('app-icon.svg')}
              alt=""
              className="w-6 h-6 rounded-lg shrink-0"
            />
            <span className="text-sm font-semibold tracking-tight text-[var(--fm-text)] truncate">
              FM Music
            </span>
          </div>
          <button
            type="button"
            tabIndex={visible ? 0 : -1}
            onClick={onTogglePin}
            aria-label={isPinned ? 'Unpin sidebar (auto-hide)' : 'Pin sidebar open'}
            title={isPinned ? 'Unpin sidebar (auto-hide)' : 'Pin sidebar open'}
            className={`w-7 h-7 rounded-full flex items-center justify-center transition-colors cursor-pointer shrink-0 ${
              isPinned
                ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)]'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)]'
            }`}
          >
            {isPinned ? <PinOff className="w-3.5 h-3.5" /> : <Pin className="w-3.5 h-3.5" />}
          </button>
        </div>

        {/* Navigation Links */}
        <div className="flex-1 min-h-0 overflow-y-auto px-2.5 py-3 space-y-5">
          <div className="space-y-1">
            {primaryItems.map(({ id, label, Icon, onClick }) => {
              const active = currentTab === id;
              return (
                <button
                  key={id}
                  type="button"
                  tabIndex={visible ? 0 : -1}
                  aria-current={active ? 'page' : undefined}
                  onClick={() => {
                    onClick();
                    if (!isPinned) onOpenChange(false);
                  }}
                  className={`w-full h-10 px-3 rounded-xl flex items-center gap-3 text-sm transition-colors cursor-pointer ${
                    active
                      ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] font-semibold'
                      : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] font-medium'
                  }`}
                >
                  <Icon className="w-[18px] h-[18px] shrink-0" />
                  <span className="truncate">{label}</span>
                </button>
              );
            })}
          </div>

          <div className="border-t border-[var(--fm-sidebar-border,var(--fm-glass-border))] pt-3 space-y-0.5">
            <div className="px-3 pb-1.5 text-[11px] font-medium text-[var(--fm-text-muted)]">
              Shortcuts
            </div>
            {utilityItems.map(({ label, Icon, badge, onClick }) => (
              <button
                key={label}
                type="button"
                tabIndex={visible ? 0 : -1}
                onClick={() => {
                  onClick();
                  if (!isPinned) onOpenChange(false);
                }}
                className="w-full h-9 px-3 rounded-xl flex items-center gap-3 text-[13px] font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-[color,background-color,box-shadow] cursor-pointer"
              >
                <Icon className="w-4 h-4 shrink-0" />
                <span className="flex-1 text-left truncate">{label}</span>
                {typeof badge === 'number' && badge > 0 && (
                  <span className="px-1.5 py-0.5 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[10px] font-semibold text-[var(--fm-text)] tabular-nums">
                    {badge}
                  </span>
                )}
              </button>
            ))}
          </div>
        </div>

        {/* Bottom Actions */}
        <div className="p-2.5 pb-[max(0.75rem,env(safe-area-inset-bottom,0px))] border-t border-[var(--fm-sidebar-border,var(--fm-glass-border))] space-y-1 shrink-0">
          {onInstallApp && (
            <button
              type="button"
              tabIndex={visible ? 0 : -1}
              onClick={() => {
                onInstallApp();
                if (!isPinned) onOpenChange(false);
              }}
              className="w-full h-9 px-3 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold flex items-center justify-center gap-2 hover:brightness-105 transition-[filter] cursor-pointer"
            >
              <Smartphone className="w-3.5 h-3.5" />
              <span>Install App</span>
            </button>
          )}
          <button
            type="button"
            tabIndex={visible ? 0 : -1}
            onClick={() => {
              onOpenProfile();
              if (!isPinned) onOpenChange(false);
            }}
            className="w-full h-9 px-3 rounded-xl flex items-center gap-3 text-[13px] font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-[color,background-color,box-shadow] cursor-pointer"
          >
            <Settings className="w-4 h-4 shrink-0" />
            <span className="flex-1 text-left truncate">Settings</span>
            {updateAvailable && (
              <span
                aria-label="Update available"
                className="w-2 h-2 rounded-full bg-[var(--fm-accent)] shrink-0"
              />
            )}
          </button>
        </div>
      </aside>
    </div>
  );
}
