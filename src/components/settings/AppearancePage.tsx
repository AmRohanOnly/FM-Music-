import { useEffect, useState } from 'react';
import { Check, Disc3, Home, Layers, Moon, Palette, Sun } from 'lucide-react';
import {
  ACCENT_PRESETS,
  applyThemeToDocument,
  BaseThemeId as SoftThemeId,
  loadStoredTheme as loadStoredSoftTheme,
  saveStoredTheme as saveStoredSoftTheme,
  SoftThemeDefinition,
  THEMES as SOFT_THEMES,
} from '../../services/dynamicColorExtractor';
import {
  AccentConfig,
  ArtworkStyle,
  ChartsRegionCode,
  GlassPreset,
  PlayerCustomization,
  setStoredAccent,
  StartupTabMode,
  THEMES as LEGACY_THEMES,
  ThemeId,
} from '../../services/libraryStore';
import { SettingsCard, SettingsSectionHeader, SettingsToggleRow } from './SettingsPrimitives';

interface AppearancePageProps {
  currentTheme: ThemeId;
  onSelectTheme: (themeId: ThemeId) => void;
  accentConfig: AccentConfig;
  onAccentConfigChange: (next: AccentConfig) => void;
  customization: PlayerCustomization;
  onUpdateCustomization: (patch: Partial<PlayerCustomization>) => void;
  dynamicAccentHex?: string | null;
  onNotify: (message: string) => void;
  highlightedSectionId?: string | null;
}

const SURFACE_PRESETS: Array<{ id: GlassPreset; label: string; blur: number }> = [
  { id: 'subtle', label: 'Matte', blur: 8 },
  { id: 'balanced', label: 'Soft', blur: 12 },
  { id: 'ultra-frost', label: 'Diffused', blur: 20 },
  { id: 'crystal', label: 'Clear', blur: 16 },
];

const ARTWORK_STYLES: Array<{ id: ArtworkStyle; label: string; hint: string }> = [
  { id: 'card', label: 'Card', hint: 'Crisp square frame' },
  { id: 'vinyl', label: 'Vinyl', hint: 'Rotating disc platter' },
  { id: 'glow', label: 'Ambient', hint: 'Soft cover tint halo' },
];

const STARTUP_TABS: Array<{ id: StartupTabMode; label: string }> = [
  { id: 'home', label: 'Home' },
  { id: 'search', label: 'Search' },
  { id: 'library', label: 'Library' },
];

const CHARTS_REGIONS: Array<{ id: ChartsRegionCode; label: string }> = [
  { id: 'ZZ', label: 'Global' },
  { id: 'IN', label: 'India' },
  { id: 'US', label: 'US' },
  { id: 'GB', label: 'UK' },
];

const SOFT_DARK_THEMES = SOFT_THEMES.filter((t) => t.category === 'soft-dark');
const SOFT_LIGHT_THEMES = SOFT_THEMES.filter((t) => t.category === 'soft-light');

export function AppearancePage({
  currentTheme,
  onSelectTheme,
  accentConfig,
  onAccentConfigChange,
  customization,
  onUpdateCustomization,
  dynamicAccentHex,
  onNotify,
  highlightedSectionId,
}: AppearancePageProps) {
  const [themeFilter, setThemeFilter] = useState<'all' | 'soft-dark' | 'soft-light'>('all');
  const [selectedSoftTheme, setSelectedSoftTheme] = useState<SoftThemeId>(() =>
    loadStoredSoftTheme()
  );

  const activeManualAccentHex = customization.dynamicColorEnabled
    ? dynamicAccentHex || undefined
    : accentConfig.mode === 'custom' && accentConfig.customHex
      ? accentConfig.customHex
      : undefined;

  useEffect(() => {
    const id = requestAnimationFrame(() => {
      applyThemeToDocument(selectedSoftTheme, activeManualAccentHex);
    });
    return () => cancelAnimationFrame(id);
  }, [selectedSoftTheme, activeManualAccentHex, currentTheme]);

  const handlePickSoftTheme = (theme: SoftThemeDefinition) => {
    setSelectedSoftTheme(theme.id);
    saveStoredSoftTheme(theme.id);

    const parentTheme = LEGACY_THEMES.find((t) => t.id === currentTheme);
    if (parentTheme && parentTheme.isLight !== theme.isLight) {
      onSelectTheme(theme.isLight ? 'modern-light' : 'oled-dynamic');
    }

    applyThemeToDocument(theme.id, activeManualAccentHex);
    requestAnimationFrame(() => {
      applyThemeToDocument(theme.id, activeManualAccentHex);
    });
    onNotify(`Theme set to ${theme.name}`);
  };

  const matchedPreset = ACCENT_PRESETS.find(
    (p) => p.hex.toUpperCase() === (accentConfig.customHex || '').toUpperCase()
  );

  const activeAccentLabel = customization.dynamicColorEnabled
    ? dynamicAccentHex
      ? `Dynamic (${dynamicAccentHex.toUpperCase()})`
      : 'Dynamic'
    : accentConfig.mode === 'custom' && accentConfig.customHex
      ? matchedPreset
        ? matchedPreset.name
        : `Custom (${accentConfig.customHex.toUpperCase()})`
      : 'Theme default';

  const applyManualAccent = (nextConfig: AccentConfig, label: string) => {
    onAccentConfigChange(nextConfig);
    setStoredAccent(nextConfig);
    if (customization.dynamicColorEnabled) {
      onUpdateCustomization({ dynamicColorEnabled: false });
    }
    const overrideHex = nextConfig.mode === 'custom' ? nextConfig.customHex : undefined;
    applyThemeToDocument(selectedSoftTheme, overrideHex);
    requestAnimationFrame(() => {
      applyThemeToDocument(selectedSoftTheme, overrideHex);
    });
    onNotify(label);
  };

  const currentPickerHex =
    accentConfig.mode === 'custom' && accentConfig.customHex
      ? accentConfig.customHex
      : SOFT_THEMES.find((t) => t.id === selectedSoftTheme)?.accent || '#B8C9A9';

  const renderThemeGrid = (themes: SoftThemeDefinition[]) => (
    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
      {themes.map((theme) => {
        const isActive = theme.id === selectedSoftTheme;
        return (
          <button
            key={theme.id}
            type="button"
            onClick={() => handlePickSoftTheme(theme)}
            aria-pressed={isActive}
            className={`p-3.5 rounded-2xl border text-left transition-colors cursor-pointer flex flex-col justify-between gap-2.5 ${
              isActive
                ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent)] ring-1 ring-[var(--fm-accent)]'
                : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)]'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <div className="flex items-center -space-x-1.5">
                  {theme.previewSwatches.map((swatch, idx) => (
                    <span
                      key={idx}
                      style={{ backgroundColor: swatch }}
                      className="w-4 h-4 rounded-full ring-1 ring-black/20 dark:ring-white/20 shadow-xs"
                    />
                  ))}
                </div>
                <span className="text-[11px] font-medium text-[var(--fm-text-muted)] flex items-center gap-1">
                  {theme.isLight ? <Sun className="w-3 h-3" /> : <Moon className="w-3 h-3" />}
                  {theme.isLight ? 'Soft Light' : 'Soft Dark'}
                </span>
              </div>
              {isActive && (
                <span className="w-5 h-5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shrink-0">
                  <Check className="w-3 h-3" />
                </span>
              )}
            </div>

            <div>
              <div className="text-sm font-semibold text-[var(--fm-text)]">{theme.name}</div>
              <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-snug line-clamp-2">
                {theme.subtitle}
              </p>
            </div>
          </button>
        );
      })}
    </div>
  );

  return (
    <div className="space-y-4">
      {/* Soft Themes Gallery */}
      <SettingsCard
        id="settings-sec-appearance-themes"
        highlighted={highlightedSectionId === 'appearance-themes'}
        className="space-y-4"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <SettingsSectionHeader
            icon={Sun}
            title="Soft themes"
            description="Calm matte dark and daylight palettes tuned for long listening"
          />
          <div className="p-1 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] flex items-center gap-1">
            {(
              [
                { id: 'all', label: `All (${SOFT_THEMES.length})` },
                { id: 'soft-dark', label: `Soft Dark (${SOFT_DARK_THEMES.length})` },
                { id: 'soft-light', label: `Soft Light (${SOFT_LIGHT_THEMES.length})` },
              ] as const
            ).map((opt) => (
              <button
                key={opt.id}
                type="button"
                onClick={() => setThemeFilter(opt.id)}
                className={`px-2.5 py-1 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
                  themeFilter === opt.id
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                    : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>

        {(themeFilter === 'all' || themeFilter === 'soft-dark') && (
          <div className="space-y-2.5">
            <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--fm-text-muted)]">
              <Moon className="w-3.5 h-3.5" />
              <span>Soft Dark</span>
            </div>
            {renderThemeGrid(SOFT_DARK_THEMES)}
          </div>
        )}

        {(themeFilter === 'all' || themeFilter === 'soft-light') && (
          <div className="space-y-2.5">
            <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--fm-text-muted)]">
              <Sun className="w-3.5 h-3.5" />
              <span>Soft Light</span>
            </div>
            {renderThemeGrid(SOFT_LIGHT_THEMES)}
          </div>
        )}
      </SettingsCard>

      {/* Soft Accent Palette & Dynamic Artwork Matching */}
      <SettingsCard
        id="settings-sec-appearance-accent"
        highlighted={highlightedSectionId === 'appearance-accent'}
        className="space-y-3.5"
      >
        <SettingsSectionHeader
          icon={Palette}
          title="Accent color & dynamic matching"
          description="Eight muted tones for controls, progress bars, and active states"
          rightSlot={
            <span className="text-xs font-medium text-[var(--fm-text-muted)] tabular-nums">
              {activeAccentLabel}
            </span>
          }
        />

        <div className="p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)]">
          <SettingsToggleRow
            title="Match track artwork color"
            description={
              customization.dynamicColorEnabled && dynamicAccentHex
                ? `Adapting accent from active cover · ${dynamicAccentHex.toUpperCase()}`
                : 'Automatically sample accent color from the currently playing cover art'
            }
            checked={customization.dynamicColorEnabled}
            onChange={(enabled) => onUpdateCustomization({ dynamicColorEnabled: enabled })}
          />
        </div>

        <div className="space-y-2">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-medium text-[var(--fm-text-muted)]">
              Soft accent tones (disables artwork override)
            </span>
            <label className="inline-flex items-center gap-2 text-xs font-medium text-[var(--fm-text)] cursor-pointer">
              <span className="text-[var(--fm-text-muted)]">Custom</span>
              <input
                type="color"
                aria-label="Pick custom accent color"
                value={currentPickerHex}
                onChange={(e) => {
                  const hex = e.target.value.toUpperCase();
                  applyManualAccent({ mode: 'custom', customHex: hex }, `Custom accent ${hex}`);
                }}
                className="w-7 h-7 rounded-lg border border-[var(--fm-glass-border)] bg-transparent cursor-pointer p-0.5"
              />
            </label>
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
            {ACCENT_PRESETS.map((accent) => {
              const isSelected =
                !customization.dynamicColorEnabled &&
                accentConfig.mode === 'custom' &&
                (accentConfig.customHex || '').toUpperCase() === accent.hex.toUpperCase();
              return (
                <button
                  key={accent.id}
                  type="button"
                  onClick={() =>
                    applyManualAccent(
                      { mode: 'custom', customHex: accent.hex },
                      `Accent updated to ${accent.name}`
                    )
                  }
                  aria-pressed={isSelected}
                  className={`p-2.5 rounded-xl border flex items-center gap-2 transition-colors cursor-pointer ${
                    isSelected
                      ? 'border-[var(--fm-accent)] bg-[var(--fm-accent-subtle)] ring-1 ring-[var(--fm-accent)]'
                      : 'border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] hover:bg-[var(--fm-surface-hover)]'
                  }`}
                >
                  <span
                    style={{ backgroundColor: accent.hex }}
                    className="w-4 h-4 rounded-full ring-1 ring-black/20 dark:ring-white/25 shrink-0"
                  />
                  <span className="text-xs font-medium truncate text-[var(--fm-text)]">
                    {accent.name}
                  </span>
                </button>
              );
            })}
          </div>
        </div>
      </SettingsCard>

      {/* Surface & Backdrop Controls */}
      <SettingsCard
        id="settings-sec-appearance-glass"
        highlighted={highlightedSectionId === 'appearance-glass'}
        className="space-y-4"
      >
        <SettingsSectionHeader
          icon={Layers}
          title="Surface & backdrop controls"
          description="Tune panel softness and subtle backdrop blur depth"
          rightSlot={
            <span className="text-xs font-mono tabular-nums text-[var(--fm-accent)]">
              {customization.glassBlurPx}px blur
            </span>
          }
        />

        <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
          {SURFACE_PRESETS.map((preset) => {
            const active = customization.glassPreset === preset.id;
            return (
              <button
                key={preset.id}
                type="button"
                onClick={() =>
                  onUpdateCustomization({
                    glassPreset: preset.id,
                    glassBlurPx: preset.blur,
                  })
                }
                aria-pressed={active}
                className={`min-h-10 px-3 py-2 rounded-xl text-xs font-semibold transition-colors cursor-pointer border ${
                  active
                    ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                    : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)]'
                }`}
              >
                {preset.label}
              </button>
            );
          })}
        </div>

        <div className="space-y-1.5">
          <div className="flex items-center justify-between text-xs text-[var(--fm-text-muted)]">
            <label htmlFor="fm-glass-blur-slider">Blur depth</label>
            <span className="font-mono tabular-nums text-[var(--fm-text)]">
              {customization.glassBlurPx}px
            </span>
          </div>
          <input
            id="fm-glass-blur-slider"
            type="range"
            min={8}
            max={40}
            step={2}
            value={customization.glassBlurPx}
            onChange={(e) => onUpdateCustomization({ glassBlurPx: Number(e.target.value) })}
            className="w-full fm-range"
          />
        </div>

        <SettingsToggleRow
          bordered
          title="Ambient backdrop wash"
          description="Soft ambient tint behind translucent panels"
          checked={customization.ambientOrbsEnabled}
          onChange={(enabled) => onUpdateCustomization({ ambientOrbsEnabled: enabled })}
        />
      </SettingsCard>

      {/* Now Playing Visuals */}
      <SettingsCard
        id="settings-sec-appearance-visuals"
        highlighted={highlightedSectionId === 'appearance-visuals'}
        className="space-y-3.5"
      >
        <SettingsSectionHeader
          icon={Disc3}
          title="Now playing visuals"
          description="Customize cover art presentation and playback bars"
        />

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
          {ARTWORK_STYLES.map((style) => {
            const active = customization.artworkStyle === style.id;
            return (
              <button
                key={style.id}
                type="button"
                onClick={() => onUpdateCustomization({ artworkStyle: style.id })}
                aria-pressed={active}
                className={`p-3 rounded-xl border text-left transition-colors cursor-pointer ${
                  active
                    ? 'bg-[var(--fm-accent-subtle)] border-[var(--fm-accent)] text-[var(--fm-text)]'
                    : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                }`}
              >
                <div className="text-xs font-semibold text-[var(--fm-text)]">{style.label}</div>
                <div className="text-[11px] text-[var(--fm-text-muted)] mt-0.5">{style.hint}</div>
              </button>
            );
          })}
        </div>

        <SettingsToggleRow
          bordered
          title="Visualizer bars"
          description="Show subtle playback level indicator on cover art"
          checked={customization.showVisualizer}
          onChange={(enabled) => onUpdateCustomization({ showVisualizer: enabled })}
        />
      </SettingsCard>

      {/* Home Layout & Startup */}
      <SettingsCard
        id="settings-sec-appearance-home"
        highlighted={highlightedSectionId === 'appearance-home'}
        className="space-y-4"
      >
        <SettingsSectionHeader
          icon={Home}
          title="Home layout & startup"
          description="Default launch destination, charts region, and visible Home sections"
        />

        <div className="space-y-2">
          <div className="text-xs font-medium text-[var(--fm-text-muted)]">Launch tab</div>
          <div className="grid grid-cols-3 gap-2">
            {STARTUP_TABS.map((tab) => {
              const active = customization.startupTab === tab.id;
              return (
                <button
                  key={tab.id}
                  type="button"
                  onClick={() => onUpdateCustomization({ startupTab: tab.id })}
                  aria-pressed={active}
                  className={`min-h-10 px-3 rounded-xl text-xs font-semibold cursor-pointer transition-colors border ${
                    active
                      ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                      : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                  }`}
                >
                  {tab.label}
                </button>
              );
            })}
          </div>
        </div>

        <div className="space-y-2 pt-2 border-t border-[var(--fm-glass-border)]">
          <div className="text-xs font-medium text-[var(--fm-text-muted)]">Regional charts</div>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
            {CHARTS_REGIONS.map((region) => {
              const active = customization.chartsRegion === region.id;
              return (
                <button
                  key={region.id}
                  type="button"
                  onClick={() => onUpdateCustomization({ chartsRegion: region.id })}
                  aria-pressed={active}
                  className={`min-h-9 px-3 rounded-xl text-xs font-semibold cursor-pointer transition-colors border ${
                    active
                      ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] border-transparent'
                      : 'bg-[var(--fm-bg-elevated)] border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                  }`}
                >
                  {region.label}
                </button>
              );
            })}
          </div>
        </div>

        <div className="space-y-2 pt-2 border-t border-[var(--fm-glass-border)]">
          <div className="text-xs font-medium text-[var(--fm-text-muted)]">Visible Home sections</div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
            {(
              [
                { key: 'showContinueListening', label: 'Continue Listening' },
                { key: 'showPersonalMixes', label: 'Personal Mixes' },
                { key: 'showRegionalCharts', label: 'Live Charts' },
                { key: 'showMoodTiles', label: 'Mood Tiles' },
              ] as const
            ).map((item) => {
              const enabled = customization[item.key];
              return (
                <button
                  key={item.key}
                  type="button"
                  role="switch"
                  aria-checked={enabled}
                  onClick={() => onUpdateCustomization({ [item.key]: !enabled })}
                  className={`min-h-10 px-3 py-2 rounded-xl text-xs font-medium flex items-center justify-between gap-2 cursor-pointer transition-colors text-left border ${
                    enabled
                      ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-text)] border-[var(--fm-accent-border)]'
                      : 'bg-[var(--fm-bg-elevated)] text-[var(--fm-text-muted)] border-[var(--fm-glass-border)] hover:text-[var(--fm-text)]'
                  }`}
                >
                  <span className="truncate">{item.label}</span>
                  <span
                    className={`shrink-0 text-[11px] font-semibold ${
                      enabled ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {enabled ? 'Shown' : 'Hidden'}
                  </span>
                </button>
              );
            })}
          </div>
        </div>

        <div className="space-y-3 pt-2 border-t border-[var(--fm-glass-border)]">
          <SettingsToggleRow
            title="Top artists in Search"
            description="Show quick chips for the singers you listen to most instead of default suggestions."
            checked={customization.showSearchTopArtists}
            onChange={(enabled) => onUpdateCustomization({ showSearchTopArtists: enabled })}
          />
          {customization.showSearchTopArtists && (
            <div className="space-y-2 p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)]">
              <div className="flex items-center justify-between gap-2 text-xs">
                <span className="font-medium text-[var(--fm-text-muted)]">Number of artists shown</span>
                <span className="font-mono font-semibold tabular-nums text-[var(--fm-accent)]">
                  {customization.searchTopArtistsCount} / 10
                </span>
              </div>
              <input
                type="range"
                aria-label="Number of top artists in Search"
                min={1}
                max={10}
                step={1}
                value={customization.searchTopArtistsCount}
                onChange={(e) =>
                  onUpdateCustomization({ searchTopArtistsCount: Number(e.target.value) })
                }
                className="w-full fm-range"
              />
            </div>
          )}
        </div>
      </SettingsCard>
    </div>
  );
}
