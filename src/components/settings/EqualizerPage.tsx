import { AudioLines, Sliders } from 'lucide-react';
import { PlayerCustomization } from '../../services/libraryStore';
import { webAudioEqualizer } from '../../services/webAudioEqualizer';
import { EqualizerPanel } from '../EqualizerPanel';
import { SettingsCard, SettingsSectionHeader } from './SettingsPrimitives';

interface EqualizerPageProps {
  customization: PlayerCustomization;
  onUpdateCustomization: (patch: Partial<PlayerCustomization>) => void;
  onNotify: (message: string) => void;
  highlightedSectionId?: string | null;
}

const ACOUSTIC_BANDS = [
  {
    band: '120 Hz',
    role: 'Low shelf (Bass)',
    tip: 'Adds warmth, sub weight, and kick punch. Keep +2 to +5 dB for balanced headphones.',
  },
  {
    band: '1.0 kHz',
    role: 'Peaking (Mids)',
    tip: 'Controls vocal intimacy, guitars, and snare presence. +2 to +4 dB sharpens vocals.',
  },
  {
    band: '6.0 kHz',
    role: 'High shelf (Treble)',
    tip: 'Brings out cymbals, breath, and acoustic sparkle without harsh sibilance.',
  },
];

export function EqualizerPage({
  customization,
  onUpdateCustomization,
  onNotify,
  highlightedSectionId,
}: EqualizerPageProps) {
  const eqStatus = webAudioEqualizer.getStatus();

  return (
    <div className="space-y-4">
      <div
        id="settings-sec-equalizer-panel"
        className={`rounded-2xl transition-[box-shadow] duration-300 ${
          highlightedSectionId === 'equalizer-panel'
            ? 'ring-2 ring-[var(--fm-accent)]/55 p-0.5'
            : ''
        }`}
      >
        <EqualizerPanel
          config={customization.equalizer}
          onChange={(eq) => onUpdateCustomization({ equalizer: eq })}
          onNotify={onNotify}
        />
      </div>

      {/* Acoustic & Soundstage Guide */}
      <SettingsCard
        id="settings-sec-equalizer-guide"
        highlighted={highlightedSectionId === 'equalizer-guide'}
        className="space-y-3"
      >
        <SettingsSectionHeader
          icon={AudioLines}
          title="Acoustic & soundstage guide"
          description="How the 3-band WebAudio filter chain shapes direct playback"
          rightSlot={
            <span className="inline-flex items-center gap-1 text-[11px] font-mono text-[var(--fm-text-muted)]">
              <Sliders className="w-3 h-3 text-[var(--fm-accent)]" />
              {eqStatus.supported ? eqStatus.contextState : 'unsupported'}
            </span>
          }
        />

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
          {ACOUSTIC_BANDS.map((item) => (
            <div
              key={item.band}
              className="p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] space-y-1"
            >
              <div className="flex items-center justify-between gap-1">
                <span className="text-xs font-semibold text-[var(--fm-text)]">{item.role}</span>
                <span className="text-[11px] font-mono text-[var(--fm-accent)]">{item.band}</span>
              </div>
              <p className="text-[11px] text-[var(--fm-text-muted)] leading-relaxed">{item.tip}</p>
            </div>
          ))}
        </div>

        <p className="text-xs text-[var(--fm-text-muted)] leading-relaxed">
          All presets pass through a soft dynamics limiter to prevent digital clipping on large boosts, and automatically apply across offline and direct-stream tracks.
        </p>
      </SettingsCard>
    </div>
  );
}
