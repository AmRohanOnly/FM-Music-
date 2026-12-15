import React, { useId, useMemo, useState } from 'react';
import { Sliders, Plus, Trash2, RotateCcw, Check } from 'lucide-react';
import {
  BUILTIN_EQ_PROFILES,
  EqualizerConfig,
  EqualizerProfile,
  clampEqDb,
  webAudioEqualizer,
} from '../services/webAudioEqualizer';

interface EqualizerPanelProps {
  config: EqualizerConfig;
  onChange: (next: EqualizerConfig) => void;
  onNotify?: (msg: string) => void;
}

function formatDb(db: number): string {
  if (db === 0) return '0 dB';
  return `${db > 0 ? '+' : ''}${db % 1 === 0 ? db.toFixed(0) : db.toFixed(1)} dB`;
}

export function EqualizerPanel({ config, onChange, onNotify }: EqualizerPanelProps) {
  const [profileName, setProfileName] = useState('');
  const gradId = useId();
  const customProfiles = config.customProfiles || [];

  const allProfiles: EqualizerProfile[] = useMemo(
    () => [...BUILTIN_EQ_PROFILES, ...customProfiles],
    [customProfiles]
  );

  const responsePoints = useMemo(
    () => webAudioEqualizer.computeFrequencyResponse(config, 44),
    [config]
  );

  // Build SVG path for logarithmic 20Hz..20kHz curve (-14dB..+14dB)
  const { linePath, areaPath } = useMemo(() => {
    const width = 320;
    const height = 96;
    const minDb = -14;
    const maxDb = 14;
    const denom = Math.max(1, responsePoints.length - 1);

    const coords = responsePoints.map((pt, i) => {
      const x = (i / denom) * width;
      const normY = (pt.db - minDb) / (maxDb - minDb);
      const y = height - normY * height;
      return { x, y };
    });

    const line = coords
      .map((c, i) => `${i === 0 ? 'M' : 'L'} ${c.x.toFixed(1)} ${c.y.toFixed(1)}`)
      .join(' ');
    const area = coords.length > 0 ? `${line} L ${width} ${height / 2} L 0 ${height / 2} Z` : '';
    return { linePath: line, areaPath: area };
  }, [responsePoints]);

  const updateBand = (band: 'bass' | 'mids' | 'treble', value: number) => {
    webAudioEqualizer.resumeIfSuspended().catch(() => {});
    const clamped = clampEqDb(value);
    onChange({
      ...config,
      enabled: true,
      activeProfileId: 'custom-manual',
      bands: {
        ...config.bands,
        [band]: clamped,
      },
    });
  };

  const applyProfile = (profile: EqualizerProfile) => {
    webAudioEqualizer.resumeIfSuspended().catch(() => {});
    onChange({
      ...config,
      enabled: true,
      activeProfileId: profile.id,
      bands: { ...profile.bands },
    });
    onNotify?.(`Equalizer profile: ${profile.name}`);
  };

  const handleSaveCustomProfile = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = profileName.trim();
    if (!trimmed) return;
    const existing = customProfiles.find(
      (p) => p.name.toLowerCase() === trimmed.toLowerCase()
    );
    const savedProfile: EqualizerProfile = existing
      ? { ...existing, name: trimmed, bands: { ...config.bands } }
      : {
          id: `eq_custom_${Date.now()}`,
          name: trimmed,
          bands: { ...config.bands },
        };
    const nextCustomProfiles = existing
      ? customProfiles.map((p) => (p.id === existing.id ? savedProfile : p))
      : [...customProfiles, savedProfile];
    onChange({
      ...config,
      enabled: true,
      activeProfileId: savedProfile.id,
      customProfiles: nextCustomProfiles,
    });
    setProfileName('');
    onNotify?.(
      existing ? `Updated sound profile "${trimmed}"` : `Saved sound profile "${trimmed}"`
    );
  };

  const handleDeleteCustomProfile = (id: string) => {
    const nextProfiles = customProfiles.filter((p) => p.id !== id);
    onChange({
      ...config,
      activeProfileId: config.activeProfileId === id ? 'flat' : config.activeProfileId,
      customProfiles: nextProfiles,
    });
  };

  const handleResetFlat = () => {
    onChange({
      ...config,
      enabled: true,
      activeProfileId: 'flat',
      bands: { bass: 0, mids: 0, treble: 0 },
    });
    onNotify?.('Equalizer reset to Flat');
  };

  const isFlat =
    Math.abs(config.bands.bass) < 0.05 &&
    Math.abs(config.bands.mids) < 0.05 &&
    Math.abs(config.bands.treble) < 0.05;
  const peakBand = [config.bands.bass, config.bands.mids, config.bands.treble].reduce(
    (best, cur) => (Math.abs(cur) > Math.abs(best) ? cur : best),
    0
  );
  const eqGainSummary = !config.enabled
    ? 'Bypassed'
    : isFlat
    ? 'Flat · 0 dB'
    : `Peak ${formatDb(peakBand)}`;

  const eqStatus = webAudioEqualizer.getStatus();

  return (
    <div className="space-y-4">
      {/* Header & Enable Toggle */}
      <div className="liquid-glass rounded-2xl p-4 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5 min-w-0">
            <Sliders className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
            <div className="min-w-0">
              <div className="flex items-center gap-2">
                <h4 className="text-sm font-semibold">Equalizer</h4>
                <span className="text-[11px] font-mono tabular-nums px-2 py-0.5 rounded-full bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] text-[var(--fm-text-muted)]">
                  {eqGainSummary}
                </span>
              </div>
              <p className="text-xs text-[var(--fm-text-muted)]">
                3-band filter · 120 Hz, 1 kHz, 6 kHz
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              disabled={isFlat && config.activeProfileId === 'flat' && config.enabled}
              onClick={handleResetFlat}
              className="min-h-9 px-2.5 rounded-xl liquid-glass-button text-xs font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] disabled:opacity-40 disabled:cursor-default flex items-center gap-1.5 cursor-pointer transition-opacity"
              title="Reset all bands to 0 dB"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              <span>Reset</span>
            </button>
            <button
              type="button"
              aria-pressed={config.enabled}
              onClick={() => {
                webAudioEqualizer.resumeIfSuspended().catch(() => {});
                onChange({ ...config, enabled: !config.enabled });
              }}
              className={`min-h-9 px-3.5 rounded-full text-xs font-semibold cursor-pointer transition-colors ${
                config.enabled
                  ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                  : 'liquid-glass-button text-[var(--fm-text-muted)]'
              }`}
            >
              {config.enabled ? 'On' : 'Bypassed'}
            </button>
          </div>
        </div>

        {/* Live Frequency Response Curve (Web Audio BiquadFilterNode) */}
        <div
          className={`p-3 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] transition-opacity ${
            config.enabled ? 'opacity-100' : 'opacity-55'
          }`}
        >
          <svg viewBox="0 0 320 96" className="w-full h-24 overflow-visible" aria-hidden="true">
            <defs>
              <linearGradient id={gradId} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stopColor="var(--fm-accent)" stopOpacity="0.28" />
                <stop offset="100%" stopColor="var(--fm-accent)" stopOpacity="0.02" />
              </linearGradient>
            </defs>
            {/* +6 dB, 0 dB, -6 dB reference lines */}
            <line
              x1="0"
              y1="27.4"
              x2="320"
              y2="27.4"
              stroke="var(--fm-glass-border)"
              strokeDasharray="2 4"
              strokeWidth="0.75"
              opacity="0.6"
            />
            <line
              x1="0"
              y1="48"
              x2="320"
              y2="48"
              stroke="var(--fm-glass-border)"
              strokeDasharray="4 4"
              strokeWidth="1"
            />
            <line
              x1="0"
              y1="68.6"
              x2="320"
              y2="68.6"
              stroke="var(--fm-glass-border)"
              strokeDasharray="2 4"
              strokeWidth="0.75"
              opacity="0.6"
            />
            {areaPath && <path d={areaPath} fill={`url(#${gradId})`} />}
            {linePath && (
              <path
                d={linePath}
                fill="none"
                stroke={config.enabled ? 'var(--fm-accent)' : 'var(--fm-text-muted)'}
                strokeWidth="2.5"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
            )}
          </svg>
          <div className="flex justify-between text-[11px] font-mono tabular-nums text-[var(--fm-text-muted)] mt-1.5">
            <span>20 Hz</span>
            <span>120 Hz</span>
            <span>1 kHz</span>
            <span>6 kHz</span>
            <span>20 kHz</span>
          </div>
        </div>

        {/* Bass, Mids, Treble Frequency Band Sliders */}
        <div className="space-y-3 pt-1">
          {[
            { key: 'bass' as const, label: 'Bass', sub: '120 Hz lowshelf', val: config.bands.bass },
            { key: 'mids' as const, label: 'Mids', sub: '1.0 kHz peaking', val: config.bands.mids },
            { key: 'treble' as const, label: 'Treble', sub: '6.0 kHz highshelf', val: config.bands.treble },
          ].map((band) => {
            const nonZero = Math.abs(band.val) >= 0.05;
            return (
              <div key={band.key} className="space-y-1.5">
                <div className="flex items-center justify-between text-xs gap-2">
                  <div>
                    <span className="font-semibold">{band.label}</span>
                    <span className="text-[var(--fm-text-muted)] ml-1.5">{band.sub}</span>
                  </div>
                  <button
                    type="button"
                    disabled={!nonZero}
                    onClick={() => updateBand(band.key, 0)}
                    title={nonZero ? `Reset ${band.label} to 0 dB` : `${band.label} at 0 dB`}
                    aria-label={nonZero ? `Reset ${band.label} gain from ${formatDb(band.val)} to 0 dB` : `${band.label} gain 0 dB`}
                    className={`font-mono font-semibold tabular-nums min-w-[54px] text-right transition-colors ${
                      nonZero
                        ? 'text-[var(--fm-accent)] hover:underline cursor-pointer'
                        : 'text-[var(--fm-text-muted)] cursor-default'
                    }`}
                  >
                    {formatDb(band.val)}
                  </button>
                </div>
                <input
                  type="range"
                  min={-12}
                  max={12}
                  step={0.5}
                  value={band.val}
                  onChange={(e) => updateBand(band.key, Number(e.target.value))}
                  onDoubleClick={() => updateBand(band.key, 0)}
                  className="w-full fm-range"
                  aria-label={`${band.label} gain`}
                />
              </div>
            );
          })}
        </div>
      </div>

      {/* Sound Profiles (Built-in + User Saved Custom Profiles) */}
      <div className="liquid-glass rounded-2xl p-4 space-y-3">
        <div className="flex items-center justify-between">
          <h4 className="text-sm font-semibold">Profiles</h4>
          <span className="text-xs text-[var(--fm-text-muted)] tabular-nums">
            {allProfiles.length}
          </span>
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
          {allProfiles.map((profile) => {
            const isActive = config.enabled && config.activeProfileId === profile.id;
            return (
              <div
                key={profile.id}
                className={`rounded-xl flex items-center justify-between transition-colors ${
                  isActive
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold'
                    : 'liquid-glass-button text-[var(--fm-text)]'
                }`}
              >
                <button
                  type="button"
                  aria-pressed={isActive}
                  onClick={() => applyProfile(profile)}
                  className="flex-1 min-w-0 min-h-10 px-3 py-2 text-left text-xs truncate cursor-pointer flex items-center gap-1.5 rounded-xl"
                >
                  {isActive && <Check className="w-3.5 h-3.5 shrink-0" />}
                  <span className="truncate">{profile.name}</span>
                </button>
                {!profile.isBuiltIn && (
                  <button
                    type="button"
                    onClick={() => handleDeleteCustomProfile(profile.id)}
                    className={`w-8 h-8 mr-1 rounded-lg flex items-center justify-center shrink-0 cursor-pointer transition-colors ${
                      isActive
                        ? 'hover:bg-black/15 text-[var(--fm-accent-fg)]'
                        : 'hover:bg-red-500/20 text-[var(--fm-text-muted)] hover:text-red-400'
                    }`}
                    title={`Delete ${profile.name}`}
                    aria-label={`Delete ${profile.name}`}
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                )}
              </div>
            );
          })}
        </div>

        {/* Save Current Curve as Custom Sound Profile */}
        <form onSubmit={handleSaveCustomProfile} className="flex items-center gap-2 pt-1">
          <input
            type="text"
            value={profileName}
            onChange={(e) => setProfileName(e.target.value)}
            placeholder="Custom profile name"
            aria-label="Custom equalizer profile name"
            maxLength={40}
            className="flex-1 min-w-0 h-10 px-3 rounded-xl liquid-glass-input text-xs text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/60 focus-visible:outline-2 focus-visible:outline-[var(--fm-accent)] focus:border-[var(--fm-accent)]"
          />
          <button
            type="submit"
            disabled={!profileName.trim()}
            className="h-10 px-3.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs flex items-center gap-1 disabled:opacity-40 cursor-pointer shrink-0 transition-opacity"
          >
            <Plus className="w-3.5 h-3.5" />
            <span>Save</span>
          </button>
        </form>

        <p className="text-xs text-[var(--fm-text-muted)] leading-relaxed">
          Web Audio: {eqStatus.supported ? `${eqStatus.contextState} · 3 filters + limiter` : 'Not supported'}. Applies to direct audio streams; embedded YouTube frames are isolated by the browser.
        </p>
      </div>
    </div>
  );
}
