import { useState } from 'react';
import {
  AudioWaveform,
  Check,
  FileText,
  Gauge,
  Radio,
  ShieldCheck,
  Shuffle,
  Volume2,
} from 'lucide-react';
import {
  getAutoSyncWifiOnly,
  getSponsorBlockEnabled,
  LyricsAlignMode,
  LyricsFontScale,
  LyricsProviderPreference,
  PlayerCustomization,
  RadioTunerMode,
  setAutoSyncWifiOnly,
  setSponsorBlockEnabled,
} from '../../services/libraryStore';
import { SettingsCard, SettingsSectionHeader, SettingsToggleRow } from './SettingsPrimitives';

interface PlaybackPageProps {
  customization: PlayerCustomization;
  onUpdateCustomization: (patch: Partial<PlayerCustomization>) => void;
  skippedTrackCount: number;
  onResetSkipHistory: () => void;
  radioTuner: RadioTunerMode;
  onSelectRadioTuner: (tuner: RadioTunerMode) => void;
  onNotify: (message: string) => void;
  highlightedSectionId?: string | null;
}

const LYRICS_PROVIDERS: Array<{ id: LyricsProviderPreference; label: string; desc: string }> = [
  {
    id: 'auto',
    label: 'Auto (LRCLIB + Lyrics.ovh)',
    desc: 'Time-synced LRC timestamps first, plain lyrics fallback',
  },
  { id: 'lrclib', label: 'LRCLIB Synced', desc: 'Time-synced and plain lyrics' },
  { id: 'lyricsovh', label: 'Lyrics.ovh', desc: 'Standard plain-text lookup' },
];

const RADIO_TUNER_MODES: Array<{ id: RadioTunerMode; label: string; desc: string }> = [
  { id: 'all', label: 'All', desc: 'Balanced mix of related tracks' },
  { id: 'familiar', label: 'Familiar', desc: 'Top hits from the seed artist' },
  { id: 'discover', label: 'Discover', desc: 'Similar artists outside the seed' },
  { id: 'deep_cuts', label: 'Deep Cuts', desc: 'Acoustic, live, and lesser-known cuts' },
  { id: 'chill', label: 'Chill', desc: 'Relaxed lofi and acoustic vibes' },
  { id: 'upbeat', label: 'Upbeat', desc: 'High-energy dance and remixes' },
];

const PLAYBACK_RATES = [0.75, 1, 1.25, 1.5] as const;
const CROSSFADE_PRESETS = [0, 3, 6, 9, 12] as const;

export function PlaybackPage({
  customization,
  onUpdateCustomization,
  skippedTrackCount,
  onResetSkipHistory,
  radioTuner,
  onSelectRadioTuner,
  onNotify,
  highlightedSectionId,
}: PlaybackPageProps) {
  const [sponsorBlockOn, setSponsorBlockOn] = useState<boolean>(() => getSponsorBlockEnabled());
  const [autoSyncWifiOnly, setAutoSyncWifiOnlyState] = useState<boolean>(() => getAutoSyncWifiOnly());

  return (
    <div className="space-y-4">
      {/* Ad-Free Audio Only Protection */}
      <SettingsCard
        id="settings-sec-playback-protection"
        highlighted={highlightedSectionId === 'playback-protection'}
      >
        <SettingsToggleRow
          icon={ShieldCheck}
          title="Direct audio streams only"
          statusLabel={customization.adFreeOnly ? 'Protected' : 'Allow embeds'}
          description="Route playback exclusively through ad-free audio streams and block video embed fallbacks."
          checked={customization.adFreeOnly}
          onChange={(enabled) => {
            onUpdateCustomization({ adFreeOnly: enabled });
            onNotify(enabled ? 'Ad-free direct audio protection enabled' : 'Embed fallbacks allowed');
          }}
        />
      </SettingsCard>

      {/* Loudness Normalization */}
      <SettingsCard
        id="settings-sec-playback-loudness"
        highlighted={highlightedSectionId === 'playback-loudness'}
      >
        <SettingsToggleRow
          icon={Volume2}
          title="Loudness normalization"
          description="Smooth out perceived volume differences between tracks using loudnessDb gain leveling and the WebAudio compressor."
          checked={customization.loudnessNormalization}
          onChange={(enabled) => onUpdateCustomization({ loudnessNormalization: enabled })}
        />
      </SettingsCard>

      {/* SponsorBlock Non-Music Skip */}
      <SettingsCard id="settings-sec-playback-sponsorblock">
        <SettingsToggleRow
          icon={ShieldCheck}
          title="Skip non-music segments"
          description="Automatically skip spoken intros, outros, and off-topic segments on music videos using SponsorBlock."
          checked={sponsorBlockOn}
          onChange={(enabled) => {
            setSponsorBlockEnabled(enabled);
            setSponsorBlockOn(enabled);
          }}
        />
      </SettingsCard>

      {/* Offline Auto-Sync Policy */}
      <SettingsCard id="settings-sec-playback-autosync">
        <SettingsToggleRow
          icon={Check}
          title="Auto-sync offline on Wi-Fi only"
          description="Only download synced playlists and liked songs when connected over Wi-Fi to save mobile data."
          checked={autoSyncWifiOnly}
          onChange={(enabled) => {
            setAutoSyncWifiOnly(enabled);
            setAutoSyncWifiOnlyState(enabled);
          }}
        />
      </SettingsCard>

      {/* Crossfade */}
      <SettingsCard
        id="settings-sec-playback-crossfade"
        highlighted={highlightedSectionId === 'playback-crossfade'}
        className="space-y-3.5"
      >
        <SettingsSectionHeader
          icon={AudioWaveform}
          title="Crossfade"
          description="Blend transitions smoothly between consecutive direct-audio tracks"
          rightSlot={
            <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)]">
              {customization.crossfadeSeconds === 0 ? 'Off' : `${customization.crossfadeSeconds}s`}
            </span>
          }
        />

        <input
          type="range"
          aria-label="Crossfade seconds"
          min={0}
          max={12}
          step={1}
          value={customization.crossfadeSeconds}
          onChange={(e) => onUpdateCustomization({ crossfadeSeconds: Number(e.target.value) })}
          className="w-full fm-range"
        />

        <div className="flex items-center gap-2 flex-wrap">
          {CROSSFADE_PRESETS.map((sec) => {
            const active = customization.crossfadeSeconds === sec;
            return (
              <button
                key={sec}
                type="button"
                onClick={() => onUpdateCustomization({ crossfadeSeconds: sec })}
                aria-pressed={active}
                className={`min-h-9 px-3 rounded-xl text-xs font-semibold tabular-nums cursor-pointer transition-colors border ${
                  active
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                    : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                }`}
              >
                {sec === 0 ? 'Off' : `${sec}s`}
              </button>
            );
          })}
        </div>
      </SettingsCard>

      {/* Playback Speed */}
      <SettingsCard
        id="settings-sec-playback-speed"
        highlighted={highlightedSectionId === 'playback-speed'}
        className="space-y-3"
      >
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <SettingsSectionHeader
            icon={Gauge}
            title="Playback speed"
            description="Adjust tempo for songs or long-form mixes and podcasts"
          />
          <div className="flex items-center gap-1.5 shrink-0">
            {PLAYBACK_RATES.map((rate) => {
              const active = customization.playbackRate === rate;
              return (
                <button
                  key={rate}
                  type="button"
                  onClick={() => onUpdateCustomization({ playbackRate: rate })}
                  aria-pressed={active}
                  className={`min-h-9 px-3 rounded-xl text-xs font-semibold tabular-nums cursor-pointer transition-colors border ${
                    active
                      ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                      : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                  }`}
                >
                  {rate}×
                </button>
              );
            })}
          </div>
        </div>
      </SettingsCard>

      {/* Smart Shuffle */}
      <SettingsCard
        id="settings-sec-playback-shuffle"
        highlighted={highlightedSectionId === 'playback-shuffle'}
        className="space-y-3"
      >
        <SettingsToggleRow
          icon={Shuffle}
          title="Smart shuffle"
          statusLabel={customization.smartShuffleEnabled ? 'Weighted (3.2×)' : 'Standard'}
          description="Prioritizes liked songs (3.2× weight) and lowers recently skipped tracks for 30 minutes."
          checked={customization.smartShuffleEnabled}
          onChange={(enabled) => onUpdateCustomization({ smartShuffleEnabled: enabled })}
        />

        {skippedTrackCount > 0 && (
          <div className="flex items-center justify-between gap-2 text-xs text-[var(--fm-text-muted)] pt-2.5 border-t border-[var(--fm-glass-border)]">
            <span className="tabular-nums">
              {skippedTrackCount} recently skipped {skippedTrackCount === 1 ? 'track' : 'tracks'} weighted lower
            </span>
            <button
              type="button"
              onClick={() => {
                onResetSkipHistory();
                onNotify('Smart shuffle skip history reset');
              }}
              className="text-[var(--fm-accent)] hover:underline font-semibold cursor-pointer shrink-0"
            >
              Reset skips
            </button>
          </div>
        )}
      </SettingsCard>

      {/* Radio Tuner Presets */}
      <SettingsCard
        id="settings-sec-playback-radio"
        highlighted={highlightedSectionId === 'playback-radio'}
        className="space-y-3"
      >
        <SettingsSectionHeader
          icon={Radio}
          title="Radio tuner presets"
          description="Shape how Up Next and Autoplay Radio pick upcoming recommendations"
        />

        <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
          {RADIO_TUNER_MODES.map((mode) => {
            const active = radioTuner === mode.id;
            return (
              <button
                key={mode.id}
                type="button"
                onClick={() => {
                  onSelectRadioTuner(mode.id);
                  onNotify(`Radio tuner set to ${mode.label}`);
                }}
                aria-pressed={active}
                className={`p-3 rounded-xl border text-left transition-colors cursor-pointer ${
                  active
                    ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent)] ring-1 ring-[var(--fm-accent)]'
                    : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
                }`}
              >
                <div className="flex items-center justify-between gap-1">
                  <span className="text-xs font-semibold text-[var(--fm-text)]">{mode.label}</span>
                  {active && <Check className="w-3.5 h-3.5 text-[var(--fm-accent)] shrink-0" />}
                </div>
                <p className="text-[11px] text-[var(--fm-text-muted)] mt-0.5 leading-snug">
                  {mode.desc}
                </p>
              </button>
            );
          })}
        </div>
      </SettingsCard>

      {/* Lyrics Provider & Display */}
      <SettingsCard
        id="settings-sec-playback-lyrics"
        highlighted={highlightedSectionId === 'playback-lyrics'}
        className="space-y-3.5"
      >
        <SettingsSectionHeader
          icon={FileText}
          title="Lyrics lookup & display"
          description="Choose built-in lyrics sources and synced viewer typography"
        />

        <div className="p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)]">
          <SettingsToggleRow
            title="Auto-fetch lyrics"
            description="Automatically look up lyrics when opening Now Playing"
            checked={customization.autoFetchLyrics}
            onChange={(enabled) => onUpdateCustomization({ autoFetchLyrics: enabled })}
          />
        </div>

        <div className="space-y-2">
          {LYRICS_PROVIDERS.map((prov) => {
            const active = customization.lyricsProvider === prov.id;
            return (
              <button
                key={prov.id}
                type="button"
                onClick={() => onUpdateCustomization({ lyricsProvider: prov.id })}
                aria-pressed={active}
                className={`w-full p-3 rounded-xl border text-left flex items-center justify-between gap-2 cursor-pointer transition-colors ${
                  active
                    ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent)] ring-1 ring-[var(--fm-accent)]'
                    : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
                }`}
              >
                <div className="min-w-0">
                  <p className="text-xs sm:text-sm font-semibold text-[var(--fm-text)]">{prov.label}</p>
                  <p className="text-xs text-[var(--fm-text-muted)]">{prov.desc}</p>
                </div>
                {active && (
                  <span className="w-5 h-5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shrink-0">
                    <Check className="w-3 h-3" />
                  </span>
                )}
              </button>
            );
          })}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2 border-t border-[var(--fm-glass-border)]">
          <div className="space-y-1.5">
            <div className="text-xs font-medium text-[var(--fm-text-muted)]">Lyrics text size</div>
            <div className="grid grid-cols-3 gap-1.5">
              {(
                [
                  { id: 'compact', label: 'Compact' },
                  { id: 'large', label: 'Large' },
                  { id: 'xlarge', label: 'XL' },
                ] as Array<{ id: LyricsFontScale; label: string }>
              ).map((sz) => {
                const active = customization.lyricsFontScale === sz.id;
                return (
                  <button
                    key={sz.id}
                    type="button"
                    onClick={() => onUpdateCustomization({ lyricsFontScale: sz.id })}
                    aria-pressed={active}
                    className={`min-h-9 rounded-xl text-xs font-semibold cursor-pointer transition-colors border ${
                      active
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                        : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {sz.label}
                  </button>
                );
              })}
            </div>
          </div>

          <div className="space-y-1.5">
            <div className="text-xs font-medium text-[var(--fm-text-muted)]">Lyrics alignment</div>
            <div className="grid grid-cols-2 gap-1.5">
              {(
                [
                  { id: 'left', label: 'Left' },
                  { id: 'center', label: 'Center' },
                ] as Array<{ id: LyricsAlignMode; label: string }>
              ).map((al) => {
                const active = customization.lyricsAlign === al.id;
                return (
                  <button
                    key={al.id}
                    type="button"
                    onClick={() => onUpdateCustomization({ lyricsAlign: al.id })}
                    aria-pressed={active}
                    className={`min-h-9 rounded-xl text-xs font-semibold cursor-pointer transition-colors border ${
                      active
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                        : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {al.label}
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      </SettingsCard>
    </div>
  );
}
