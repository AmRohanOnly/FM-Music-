import { useState } from 'react';
import { Clock, Keyboard } from 'lucide-react';
import { formatCountdownClock } from './settingsCatalog';
import { SettingsCard, SettingsSectionHeader } from './SettingsPrimitives';

interface TimersShortcutsPageProps {
  sleepTimerRemainingSec: number | null;
  sleepAtTrackEnd: boolean;
  onSetSleepTimer: (minutes: number | null) => void;
  onSetSleepAtTrackEnd: (enabled: boolean) => void;
  onNotify: (message: string) => void;
  highlightedSectionId?: string | null;
}

const SLEEP_PRESET_MINUTES = [10, 15, 30, 45, 60] as const;

const SHORTCUT_GROUPS: Array<{
  title: string;
  items: Array<{ keys: string[]; action: string }>;
}> = [
  {
    title: 'Playback & Audio',
    items: [
      { keys: ['Space'], action: 'Play / Pause' },
      { keys: ['N'], action: 'Next track' },
      { keys: ['P'], action: 'Previous track' },
      { keys: ['←', '→'], action: 'Seek backward / forward 5s' },
      { keys: ['↑', '↓'], action: 'Volume up / down 5%' },
      { keys: ['M'], action: 'Mute / Unmute' },
    ],
  },
  {
    title: 'Queue, Likes & Views',
    items: [
      { keys: ['S'], action: 'Toggle Shuffle' },
      { keys: ['R'], action: 'Cycle Repeat mode' },
      { keys: ['L'], action: 'Like / Unlike current song' },
      { keys: ['Y'], action: 'Open Now Playing Lyrics' },
      { keys: ['Q'], action: 'Toggle Up Next Queue' },
      { keys: ['Ctrl+K', 'Ctrl+F'], action: 'Jump to Search (⌘K / ⌘F on Mac)' },
      { keys: ['Esc'], action: 'Close dialog or go Back on mobile' },
    ],
  },
];

export function TimersShortcutsPage({
  sleepTimerRemainingSec,
  sleepAtTrackEnd,
  onSetSleepTimer,
  onSetSleepAtTrackEnd,
  onNotify,
  highlightedSectionId,
}: TimersShortcutsPageProps) {
  const [customSleepMin, setCustomSleepMin] = useState('');

  const parsedCustomSleep = parseInt(customSleepMin, 10);
  const customSleepValid =
    Number.isFinite(parsedCustomSleep) && parsedCustomSleep >= 1 && parsedCustomSleep <= 480;

  const isTimerOff = !sleepTimerRemainingSec && !sleepAtTrackEnd;

  return (
    <div className="space-y-4">
      {/* Sleep Timer */}
      <SettingsCard
        id="settings-sec-timers-sleep"
        highlighted={highlightedSectionId === 'timers-sleep'}
        className="space-y-3.5"
      >
        <SettingsSectionHeader
          icon={Clock}
          title="Sleep timer"
          description="Automatically fade out and pause playback after a set duration or when the current track finishes"
          rightSlot={
            <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)]">
              {sleepAtTrackEnd
                ? 'End of song'
                : sleepTimerRemainingSec
                  ? formatCountdownClock(sleepTimerRemainingSec)
                  : 'Off'}
            </span>
          }
        />

        <div className="flex items-center gap-2 flex-wrap">
          <button
            type="button"
            onClick={() => {
              onSetSleepTimer(null);
              onSetSleepAtTrackEnd(false);
              onNotify('Sleep timer cleared');
            }}
            aria-pressed={isTimerOff}
            className={`min-h-10 px-3.5 rounded-xl text-xs font-semibold cursor-pointer transition-colors border ${
              isTimerOff
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            Off
          </button>

          {SLEEP_PRESET_MINUTES.map((min) => (
            <button
              key={min}
              type="button"
              onClick={() => {
                onSetSleepAtTrackEnd(false);
                onSetSleepTimer(min);
                onNotify(`Sleep timer set for ${min} minutes`);
              }}
              className="min-h-10 px-3.5 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] hover:border-[var(--fm-accent)]/60 text-xs font-semibold tabular-nums text-[var(--fm-text)] cursor-pointer transition-colors"
            >
              {min}m
            </button>
          ))}

          <button
            type="button"
            onClick={() => {
              const next = !sleepAtTrackEnd;
              if (next) onSetSleepTimer(null);
              onSetSleepAtTrackEnd(next);
              onNotify(next ? 'Playback will pause after this track' : 'End-of-track stop cleared');
            }}
            aria-pressed={sleepAtTrackEnd}
            className={`min-h-10 px-3.5 rounded-xl text-xs font-semibold cursor-pointer transition-colors border ${
              sleepAtTrackEnd
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            End of song
          </button>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (customSleepValid) {
              onSetSleepAtTrackEnd(false);
              onSetSleepTimer(parsedCustomSleep);
              onNotify(`Sleep timer set for ${parsedCustomSleep} minutes`);
              setCustomSleepMin('');
            }
          }}
          className="flex items-center gap-2 pt-1"
        >
          <input
            type="number"
            min={1}
            max={480}
            aria-label="Custom sleep timer minutes"
            value={customSleepMin}
            onChange={(e) => setCustomSleepMin(e.target.value)}
            placeholder="Custom minutes (1–480)"
            className="flex-1 min-w-0 h-10 px-3 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] text-xs text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/60 focus:border-[var(--fm-accent)]"
          />
          <button
            type="submit"
            disabled={!customSleepValid}
            className="h-10 px-4 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs disabled:opacity-40 cursor-pointer shrink-0"
          >
            Set timer
          </button>
        </form>
      </SettingsCard>

      {/* Keyboard Shortcuts Reference */}
      <SettingsCard
        id="settings-sec-timers-shortcuts"
        highlighted={highlightedSectionId === 'timers-shortcuts'}
        className="space-y-4"
      >
        <SettingsSectionHeader
          icon={Keyboard}
          title="Keyboard shortcuts"
          description="Active in the player when focus is outside text inputs"
        />

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          {SHORTCUT_GROUPS.map((group) => (
            <div key={group.title} className="space-y-2">
              <div className="text-xs font-semibold text-[var(--fm-text-muted)]">{group.title}</div>
              <div className="rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] divide-y divide-[var(--fm-glass-border)]">
                {group.items.map((shortcut) => (
                  <div
                    key={shortcut.action}
                    className="flex items-center justify-between gap-3 px-3 py-2 text-xs"
                  >
                    <span className="text-[var(--fm-text-muted)] truncate">{shortcut.action}</span>
                    <div className="flex items-center gap-1 shrink-0">
                      {shortcut.keys.map((keyCap) => (
                        <kbd
                          key={keyCap}
                          className="px-1.5 py-0.5 rounded-md bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] font-mono text-[11px] font-medium text-[var(--fm-text)] shadow-2xs"
                        >
                          {keyCap}
                        </kbd>
                      ))}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          ))}
        </div>
      </SettingsCard>
    </div>
  );
}
