import React, { useEffect, useRef, useState } from 'react';
import { apiUrl } from '../services/apiBase';
import {
  X,
  Palette,
  Download,
  Upload,
  Copy,
  Check,
  Heart,
  ListMusic,
  HardDrive,
  SlidersHorizontal,
  ShieldCheck,
  AlertCircle,
  CheckCircle2,
  FileJson,
  Sun,
  Moon,
  Layers,
  Gauge,
  Disc3,
  AudioWaveform,
  FileText,
  Clock,
  Sliders,
  Shuffle,
  Smartphone,
  RefreshCw,
} from 'lucide-react';
import {
  AppUpdateCheckResult,
  CURRENT_APP_VERSION,
  formatApkSize,
} from '../services/appUpdateService';
import { EqualizerPanel } from './EqualizerPanel';
import { Track } from '../data/musicCatalog';
import {
  THEMES,
  ThemeId,
  CURATED_ACCENTS,
  AccentConfig,
  getStoredAccent,
  setStoredAccent,
  UserPlaylist,
  FmMusicBackup,
  PlayerCustomization,
  GlassPreset,
  ArtworkStyle,
  LyricsProviderPreference,
  buildBackupPayload,
  downloadBackupFile,
  parseBackupJson,
} from '../services/libraryStore';

export type RestoreMode = 'merge' | 'replace';

interface SettingsModalProps {
  isOpen: boolean;
  onClose: () => void;
  currentTheme: ThemeId;
  onSelectTheme: (themeId: ThemeId) => void;
  customization: PlayerCustomization;
  onUpdateCustomization: (patch: Partial<PlayerCustomization>) => void;
  sleepTimerRemainingSec: number | null;
  sleepAtTrackEnd: boolean;
  onSetSleepTimer: (minutes: number | null) => void;
  onSetSleepAtTrackEnd: (enabled: boolean) => void;
  skippedTrackCount: number;
  onResetSkipHistory: () => void;
  dynamicAccentHex?: string | null;
  likedTracks: Track[];
  playlists: UserPlaylist[];
  downloadedTracks: Track[];
  onRestoreBackup: (backup: FmMusicBackup, mode: RestoreMode) => void;
  onOpenDiagnostics: () => void;
  onNotify: (message: string) => void;
  updateCheckResult: AppUpdateCheckResult | null;
  updateCheckError: string | null;
  isCheckingUpdate: boolean;
  onCheckForUpdates: (repoOverride?: string) => void;
  onOpenUpdatePrompt: () => void;
}

function formatCountdown(totalSec: number): string {
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${m}:${s < 10 ? '0' : ''}${s}`;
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
}: SettingsModalProps) {
  const [activeTab, setActiveTab] = useState<'themes' | 'player' | 'eq' | 'backup' | 'apk'>('themes');
  const [accentConfig, setAccentConfig] = useState<AccentConfig>(() => getStoredAccent());
  const [restoreMode, setRestoreMode] = useState<RestoreMode>('merge');
  const [pasteInput, setPasteInput] = useState('');
  const [showPasteArea, setShowPasteArea] = useState(false);
  const [pendingBackup, setPendingBackup] = useState<FmMusicBackup | null>(null);
  const [pendingSourceLabel, setPendingSourceLabel] = useState<string>('');
  const [backupError, setBackupError] = useState<string | null>(null);
  const [backupSuccess, setBackupSuccess] = useState<string | null>(null);
  const [copiedJson, setCopiedJson] = useState(false);
  const [customSleepMin, setCustomSleepMin] = useState('');

  const fileInputRef = useRef<HTMLInputElement>(null);
  const copiedTimerRef = useRef<number | null>(null);

  useEffect(() => {
    if (!isOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [isOpen, onClose]);

  useEffect(() => {
    return () => {
      if (copiedTimerRef.current !== null) {
        window.clearTimeout(copiedTimerRef.current);
      }
    };
  }, []);

  if (!isOpen) return null;

  const totalPlaylistTracks = playlists.reduce((acc, pl) => acc + pl.tracks.length, 0);

  const getPayload = () =>
    buildBackupPayload({
      likedTracks,
      playlists,
      downloadedTracks,
      theme: currentTheme,
      customization,
    });

  const handleExportDownload = () => {
    setBackupError(null);
    try {
      const payload = getPayload();
      const filename = downloadBackupFile(payload);
      const msg = `Exported backup to ${filename}`;
      setBackupSuccess(msg);
      onNotify(msg);
    } catch (err: any) {
      setBackupError(err?.message || 'Failed to export backup file.');
    }
  };

  const handleCopyBackup = async () => {
    setBackupError(null);
    try {
      const payload = getPayload();
      const json = JSON.stringify(payload, null, 2);
      await navigator.clipboard.writeText(json);
      setCopiedJson(true);
      setBackupSuccess('Backup JSON copied to clipboard.');
      onNotify('Backup JSON copied to clipboard');
      if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
      copiedTimerRef.current = window.setTimeout(() => setCopiedJson(false), 2500);
    } catch {
      setBackupError('Clipboard permission unavailable. Please use "Export Backup (.json)" instead.');
    }
  };

  const handleFileChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setBackupError(null);
    setBackupSuccess(null);

    try {
      const text = await file.text();
      const parsed = parseBackupJson(text);
      setPendingBackup(parsed);
      setPendingSourceLabel(file.name);
    } catch (err: any) {
      setPendingBackup(null);
      setBackupError(err?.message || 'Could not read backup file.');
    } finally {
      e.target.value = '';
    }
  };

  const handleParsePastedJson = () => {
    setBackupError(null);
    setBackupSuccess(null);
    if (!pasteInput.trim()) {
      setBackupError('Paste your FM Music backup JSON first.');
      return;
    }
    try {
      const parsed = parseBackupJson(pasteInput);
      setPendingBackup(parsed);
      setPendingSourceLabel('Pasted JSON');
    } catch (err: any) {
      setPendingBackup(null);
      setBackupError(err?.message || 'Invalid JSON backup text.');
    }
  };

  const handleConfirmRestore = () => {
    if (!pendingBackup) return;
    onRestoreBackup(pendingBackup, restoreMode);
    const summary = `${
      restoreMode === 'merge' ? 'Merged' : 'Restored'
    } ${pendingBackup.likedTracks.length} liked songs, ${pendingBackup.playlists.length} playlists, and ${pendingBackup.downloadedTracks.length} offline tracks.`;
    setBackupSuccess(summary);
    setPendingBackup(null);
    setPasteInput('');
    setShowPasteArea(false);
  };

  const GLASS_PRESETS: Array<{ id: GlassPreset; label: string; blur: number }> = [
    { id: 'subtle', label: 'Subtle', blur: 12 },
    { id: 'balanced', label: 'Balanced', blur: 24 },
    { id: 'ultra-frost', label: 'Ultra Frost', blur: 34 },
    { id: 'crystal', label: 'Clear Crystal', blur: 18 },
  ];

  const ARTWORK_STYLES: Array<{ id: ArtworkStyle; label: string }> = [
    { id: 'card', label: 'Card' },
    { id: 'vinyl', label: 'Vinyl' },
    { id: 'glow', label: 'Ambient' },
  ];

  const LYRICS_PROVIDERS: Array<{ id: LyricsProviderPreference; label: string; desc: string }> = [
    { id: 'auto', label: 'Auto (LRCLIB + Lyrics.ovh)', desc: 'Synced timestamps first, plain lyrics fallback' },
    { id: 'lrclib', label: 'LRCLIB Synced', desc: 'Time-synced and plain lyrics' },
    { id: 'lyricsovh', label: 'Lyrics.ovh', desc: 'Standard plain-text lookup' },
  ];

  const parsedCustomSleep = parseInt(customSleepMin, 10);
  const customSleepValid = Number.isFinite(parsedCustomSleep) && parsedCustomSleep >= 1 && parsedCustomSleep <= 480;

  return (
    <div
      className="fixed inset-0 z-50 bg-black/70 flex items-end sm:items-center justify-center p-0 sm:p-4 animate-fade-in"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-label="Settings"
        onClick={(e) => e.stopPropagation()}
        className="liquid-glass-strong w-full sm:max-w-2xl rounded-t-3xl sm:rounded-3xl p-5 pb-[max(1.25rem,env(safe-area-inset-bottom))] sm:p-6 text-[var(--fm-text)] animate-scale-in max-h-[90vh] flex flex-col"
      >
        {/* Modal Header */}
        <div className="flex items-center justify-between gap-3 pb-4 border-b border-[var(--fm-glass-border)]">
          <div className="min-w-0">
            <h2 className="text-lg sm:text-xl font-semibold tracking-tight">Settings</h2>
            <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 truncate">
              Appearance, playback, equalizer, and backups
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="w-10 h-10 rounded-full liquid-glass-button flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer shrink-0"
            aria-label="Close settings"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Navigation Tabs */}
        <div className="mt-4 p-1 rounded-2xl liquid-glass grid grid-cols-5 gap-1 shrink-0">
          <button
            type="button"
            onClick={() => setActiveTab('themes')}
            className={`min-h-11 px-1.5 py-1.5 sm:py-0 rounded-xl text-[11px] sm:text-xs font-semibold flex flex-col sm:flex-row items-center justify-center gap-0.5 sm:gap-1.5 transition-colors cursor-pointer ${
              activeTab === 'themes'
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-sm'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            <Palette className="w-3.5 h-3.5 shrink-0" />
            <span className="truncate">Themes</span>
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('player')}
            className={`min-h-11 px-1.5 py-1.5 sm:py-0 rounded-xl text-[11px] sm:text-xs font-semibold flex flex-col sm:flex-row items-center justify-center gap-0.5 sm:gap-1.5 transition-colors cursor-pointer ${
              activeTab === 'player'
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-sm'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            <SlidersHorizontal className="w-3.5 h-3.5 shrink-0" />
            <span className="truncate">Player</span>
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('eq')}
            className={`min-h-11 px-1.5 py-1.5 sm:py-0 rounded-xl text-[11px] sm:text-xs font-semibold flex flex-col sm:flex-row items-center justify-center gap-0.5 sm:gap-1.5 transition-colors cursor-pointer ${
              activeTab === 'eq'
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-sm'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            <Sliders className="w-3.5 h-3.5 shrink-0" />
            <span className="truncate">EQ</span>
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('backup')}
            className={`min-h-11 px-1.5 py-1.5 sm:py-0 rounded-xl text-[11px] sm:text-xs font-semibold flex flex-col sm:flex-row items-center justify-center gap-0.5 sm:gap-1.5 transition-colors cursor-pointer ${
              activeTab === 'backup'
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-sm'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            <FileJson className="w-3.5 h-3.5 shrink-0" />
            <span className="truncate">Backup</span>
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('apk')}
            className={`min-h-11 px-1.5 py-1.5 sm:py-0 rounded-xl text-[11px] sm:text-xs font-semibold flex flex-col sm:flex-row items-center justify-center gap-0.5 sm:gap-1.5 transition-colors cursor-pointer relative ${
              activeTab === 'apk'
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-sm'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            <Smartphone className="w-3.5 h-3.5 shrink-0" />
            <span className="truncate">APK</span>
            {updateCheckResult?.updateAvailable && activeTab !== 'apk' && (
              <span className="w-2 h-2 rounded-full bg-[var(--fm-accent)] absolute top-1.5 right-1.5 sm:top-2 sm:right-2" />
            )}
          </button>
        </div>

        {/* Scrollable Content */}
        <div className="mt-4 flex-1 min-h-0 overflow-y-auto overscroll-contain space-y-4 pr-1 pb-2">
          {activeTab === 'themes' && (
            <div className="space-y-5">
              {/* Theme Picker */}
              <div className="space-y-3">
                <div className="flex items-center justify-between">
                  <h3 className="text-xs font-semibold text-[var(--fm-text-muted)]">
                    Color themes
                  </h3>
                  <span className="text-xs tabular-nums text-[var(--fm-text-muted)]">{THEMES.length} themes</span>
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  {THEMES.map((theme) => {
                    const isActive = theme.id === currentTheme;
                    return (
                      <button
                        key={theme.id}
                        type="button"
                        onClick={() => onSelectTheme(theme.id)}
                        className={`p-4 rounded-2xl text-left transition-colors cursor-pointer flex flex-col justify-between gap-3 ${
                          isActive
                            ? 'liquid-glass ring-2 ring-[var(--fm-accent)]'
                            : 'liquid-glass-button'
                        }`}
                      >
                        <div className="flex items-start justify-between gap-2">
                          <div className="flex items-center gap-2">
                            <div className="flex items-center -space-x-1.5">
                              {theme.previewSwatches.map((swatch, idx) => (
                                <span
                                  key={idx}
                                  style={{ backgroundColor: swatch }}
                                  className="w-5 h-5 rounded-full border border-white/30 shadow-xs"
                                />
                              ))}
                            </div>
                            <span className="text-xs font-medium text-[var(--fm-text-muted)] flex items-center gap-1">
                              {theme.isLight ? <Sun className="w-3.5 h-3.5" /> : <Moon className="w-3.5 h-3.5" />}
                              {theme.isLight ? 'Light' : 'Dark'}
                            </span>
                          </div>
                          {isActive && (
                            <span className="w-6 h-6 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shrink-0">
                              <Check className="w-3.5 h-3.5" />
                            </span>
                          )}
                        </div>

                        <div>
                          <h4 className="text-sm font-semibold text-[var(--fm-text)]">{theme.name}</h4>
                          <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-snug">
                            {theme.subtitle}
                          </p>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Accent Color Palette */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <Palette className="w-4 h-4 text-[var(--fm-accent)]" />
                    <h4 className="text-sm font-semibold">Accent color</h4>
                  </div>
                  <span className="text-xs text-[var(--fm-text-muted)] font-medium capitalize">
                    {accentConfig.mode === 'preset' ? accentConfig.presetId?.replace('-', ' ') : accentConfig.mode}
                  </span>
                </div>

                <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-5 gap-2">
                  {CURATED_ACCENTS.map((accent) => {
                    const isSelected = accentConfig.mode === 'preset' && accentConfig.presetId === accent.id;
                    return (
                      <button
                        key={accent.id}
                        type="button"
                        onClick={() => {
                          const newConfig: AccentConfig = { mode: 'preset', presetId: accent.id };
                          setAccentConfig(newConfig);
                          setStoredAccent(newConfig);
                          onNotify(`Accent color updated to ${accent.name}`);
                        }}
                        className={`p-2.5 rounded-xl border flex items-center gap-2 transition-colors cursor-pointer ${
                          isSelected
                            ? 'border-[var(--fm-accent)] bg-[var(--fm-accent-subtle)] ring-1 ring-[var(--fm-accent)]'
                            : 'border-[var(--fm-glass-border)] bg-[var(--fm-glass)] hover:bg-[var(--fm-surface-hover)]'
                        }`}
                      >
                        <span
                          style={{ backgroundColor: accent.hex }}
                          className="w-4 h-4 rounded-full border border-white/40 shrink-0 shadow-xs"
                        />
                        <span className="text-xs font-medium truncate text-[var(--fm-text)]">{accent.name}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Dynamic Color from Track Artwork */}
              <div className="liquid-glass rounded-2xl p-4 flex items-center justify-between gap-3">
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span
                      style={{ backgroundColor: dynamicAccentHex || 'var(--fm-accent)' }}
                      className="w-3.5 h-3.5 rounded-full border border-white/30 shrink-0"
                    />
                    <h4 className="text-sm font-semibold">Dynamic color</h4>
                  </div>
                  <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-snug">
                    Adapts accent color to the active track artwork
                    {customization.dynamicColorEnabled && dynamicAccentHex ? ` · ${dynamicAccentHex.toUpperCase()}` : ''}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() =>
                    onUpdateCustomization({ dynamicColorEnabled: !customization.dynamicColorEnabled })
                  }
                  className={`min-h-10 px-4 rounded-xl text-xs font-semibold shrink-0 cursor-pointer transition-colors ${
                    customization.dynamicColorEnabled
                      ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                      : 'liquid-glass-button text-[var(--fm-text-muted)]'
                  }`}
                >
                  {customization.dynamicColorEnabled ? 'On' : 'Off'}
                </button>
              </div>

              {/* Liquid Glass Effect Customizer */}
              <div className="liquid-glass rounded-2xl p-4 space-y-4">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <Layers className="w-4 h-4 text-[var(--fm-accent)]" />
                    <h4 className="text-sm font-semibold">Glass surface</h4>
                  </div>
                  <span className="text-xs font-mono tabular-nums text-[var(--fm-accent)]">
                    {customization.glassBlurPx}px blur
                  </span>
                </div>

                {/* Presets */}
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  {GLASS_PRESETS.map((preset) => {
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
                        className={`min-h-10 px-3 py-2 rounded-xl text-xs font-semibold transition-colors cursor-pointer ${
                          active
                            ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                            : 'liquid-glass-button text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                        }`}
                      >
                        {preset.label}
                      </button>
                    );
                  })}
                </div>

                {/* Blur Depth Slider */}
                <div className="space-y-1.5">
                  <div className="flex items-center justify-between text-xs text-[var(--fm-text-muted)]">
                    <span>Blur depth</span>
                    <span className="font-mono tabular-nums">{customization.glassBlurPx}px</span>
                  </div>
                  <input
                    type="range"
                    aria-label="Glass blur depth"
                    min={8}
                    max={40}
                    step={2}
                    value={customization.glassBlurPx}
                    onChange={(e) => onUpdateCustomization({ glassBlurPx: Number(e.target.value) })}
                    className="w-full fm-range"
                  />
                </div>

                {/* Ambient Backdrop Toggle */}
                <div className="flex items-center justify-between gap-3 pt-1">
                  <div>
                    <p className="text-xs sm:text-sm font-semibold">Ambient backdrop</p>
                    <p className="text-xs text-[var(--fm-text-muted)]">
                      Soft color wash behind frosted panels
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateCustomization({ ambientOrbsEnabled: !customization.ambientOrbsEnabled })
                    }
                    className={`min-h-9 px-3.5 rounded-full text-xs font-semibold cursor-pointer transition-colors shrink-0 ${
                      customization.ambientOrbsEnabled
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {customization.ambientOrbsEnabled ? 'On' : 'Off'}
                  </button>
                </div>
              </div>
            </div>
          )}

          {activeTab === 'player' && (
            <div className="space-y-4">
              {/* Crossfade */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    <AudioWaveform className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
                    <div className="min-w-0">
                      <h4 className="text-sm font-semibold">Crossfade</h4>
                      <p className="text-xs text-[var(--fm-text-muted)]">
                        Blend transitions between consecutive tracks
                      </p>
                    </div>
                  </div>
                  <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)] shrink-0">
                    {customization.crossfadeSeconds === 0 ? 'Off' : `${customization.crossfadeSeconds}s`}
                  </span>
                </div>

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
                  {[0, 3, 6, 9, 12].map((sec) => (
                    <button
                      key={sec}
                      type="button"
                      onClick={() => onUpdateCustomization({ crossfadeSeconds: sec })}
                      className={`min-h-9 px-3 rounded-xl text-xs font-semibold tabular-nums cursor-pointer transition-colors ${
                        customization.crossfadeSeconds === sec
                          ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                          : 'liquid-glass-button text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                      }`}
                    >
                      {sec === 0 ? 'Off' : `${sec}s`}
                    </button>
                  ))}
                </div>
              </div>

              {/* Sleep Timer */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    <Clock className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
                    <div className="min-w-0">
                      <h4 className="text-sm font-semibold">Sleep timer</h4>
                      <p className="text-xs text-[var(--fm-text-muted)]">
                        Pause playback after a set duration
                      </p>
                    </div>
                  </div>
                  <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)] shrink-0">
                    {sleepAtTrackEnd
                      ? 'End of song'
                      : sleepTimerRemainingSec
                      ? formatCountdown(sleepTimerRemainingSec)
                      : 'Off'}
                  </span>
                </div>

                <div className="flex items-center gap-2 flex-wrap">
                  <button
                    type="button"
                    onClick={() => {
                      onSetSleepTimer(null);
                      onSetSleepAtTrackEnd(false);
                    }}
                    className={`min-h-9 px-3 rounded-xl text-xs font-semibold cursor-pointer transition-colors ${
                      !sleepTimerRemainingSec && !sleepAtTrackEnd
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    Off
                  </button>
                  {[10, 15, 30, 45, 60].map((min) => (
                    <button
                      key={min}
                      type="button"
                      onClick={() => onSetSleepTimer(min)}
                      className="min-h-9 px-3 rounded-xl liquid-glass-button text-xs font-semibold tabular-nums text-[var(--fm-text)] hover:border-[var(--fm-accent)] cursor-pointer"
                    >
                      {min}m
                    </button>
                  ))}
                  <button
                    type="button"
                    onClick={() => onSetSleepAtTrackEnd(!sleepAtTrackEnd)}
                    className={`min-h-9 px-3 rounded-xl text-xs font-semibold cursor-pointer transition-colors ${
                      sleepAtTrackEnd
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    End of song
                  </button>
                </div>

                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    if (customSleepValid) {
                      onSetSleepTimer(parsedCustomSleep);
                      setCustomSleepMin('');
                    }
                  }}
                  className="flex items-center gap-2 pt-1"
                >
                  <input
                    type="number"
                    min={1}
                    max={480}
                    value={customSleepMin}
                    onChange={(e) => setCustomSleepMin(e.target.value)}
                    placeholder="Custom minutes (1–480)"
                    className="flex-1 min-w-0 h-10 px-3 rounded-xl liquid-glass-input text-xs text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/60 focus:outline-none focus:border-[var(--fm-accent)]"
                  />
                  <button
                    type="submit"
                    disabled={!customSleepValid}
                    className="h-10 px-3.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs disabled:opacity-40 cursor-pointer shrink-0"
                  >
                    Set
                  </button>
                </form>
              </div>

              {/* Playback Speed & Appearance Customization */}
              <div className="liquid-glass rounded-2xl p-4 space-y-4">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5">
                  <div className="flex items-center gap-2">
                    <Gauge className="w-4 h-4 text-[var(--fm-accent)]" />
                    <h4 className="text-sm font-semibold">Playback speed</h4>
                  </div>
                  <div className="flex items-center gap-1.5">
                    {[0.75, 1, 1.25, 1.5].map((rate) => (
                      <button
                        key={rate}
                        type="button"
                        onClick={() => onUpdateCustomization({ playbackRate: rate })}
                        className={`min-h-9 px-2.5 rounded-xl text-xs font-semibold tabular-nums cursor-pointer transition-colors ${
                          customization.playbackRate === rate
                            ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                            : 'liquid-glass-button text-[var(--fm-text-muted)]'
                        }`}
                      >
                        {rate}×
                      </button>
                    ))}
                  </div>
                </div>

                <div className="space-y-2 pt-3 border-t border-[var(--fm-glass-border)]">
                  <div className="flex items-center gap-2">
                    <Disc3 className="w-4 h-4 text-[var(--fm-accent)]" />
                    <h4 className="text-sm font-semibold">Now playing artwork</h4>
                  </div>
                  <div className="grid grid-cols-3 gap-2">
                    {ARTWORK_STYLES.map((style) => (
                      <button
                        key={style.id}
                        type="button"
                        onClick={() => onUpdateCustomization({ artworkStyle: style.id })}
                        className={`min-h-10 px-3 py-2 rounded-xl text-xs font-semibold cursor-pointer transition-colors ${
                          customization.artworkStyle === style.id
                            ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                            : 'liquid-glass-button text-[var(--fm-text-muted)]'
                        }`}
                      >
                        {style.label}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="flex items-center justify-between gap-3 pt-3 border-t border-[var(--fm-glass-border)]">
                  <div>
                    <p className="text-sm font-semibold">Visualizer bars</p>
                    <p className="text-xs text-[var(--fm-text-muted)]">
                      Show playback level indicator on cover art
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateCustomization({ showVisualizer: !customization.showVisualizer })
                    }
                    className={`min-h-9 px-3.5 rounded-full text-xs font-semibold cursor-pointer shrink-0 transition-colors ${
                      customization.showVisualizer
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {customization.showVisualizer ? 'Visible' : 'Hidden'}
                  </button>
                </div>

                {/* Smart Shuffle */}
                <div className="pt-3 border-t border-[var(--fm-glass-border)] space-y-2">
                  <div className="flex items-center justify-between gap-3">
                    <div className="flex items-start gap-2">
                      <Shuffle className="w-4 h-4 text-[var(--fm-accent)] shrink-0 mt-0.5" />
                      <div>
                        <p className="text-sm font-semibold">Smart shuffle</p>
                        <p className="text-xs text-[var(--fm-text-muted)]">
                          Weights liked songs higher (3.2×) and lowers recently skipped tracks
                        </p>
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() =>
                        onUpdateCustomization({ smartShuffleEnabled: !customization.smartShuffleEnabled })
                      }
                      className={`min-h-9 px-3.5 rounded-full text-xs font-semibold cursor-pointer shrink-0 transition-colors ${
                        customization.smartShuffleEnabled
                          ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                          : 'liquid-glass-button text-[var(--fm-text-muted)]'
                      }`}
                    >
                      {customization.smartShuffleEnabled ? 'Smart' : 'Standard'}
                    </button>
                  </div>
                  {skippedTrackCount > 0 && (
                    <div className="flex items-center justify-between text-xs text-[var(--fm-text-muted)] pl-6">
                      <span className="tabular-nums">
                        {skippedTrackCount} recently skipped {skippedTrackCount === 1 ? 'track' : 'tracks'} weighted lower
                      </span>
                      <button
                        type="button"
                        onClick={onResetSkipHistory}
                        className="text-[var(--fm-accent)] hover:underline font-semibold cursor-pointer"
                      >
                        Reset skips
                      </button>
                    </div>
                  )}
                </div>

                {/* Loudness Normalization */}
                <div className="flex items-center justify-between gap-3 pt-3 border-t border-[var(--fm-glass-border)]">
                  <div>
                    <p className="text-sm font-semibold">Volume normalization</p>
                    <p className="text-xs text-[var(--fm-text-muted)]">
                      Keep perceived loudness balanced across tracks
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateCustomization({
                        loudnessNormalization: !customization.loudnessNormalization,
                      })
                    }
                    className={`min-h-9 px-3.5 rounded-full text-xs font-semibold cursor-pointer shrink-0 transition-colors ${
                      customization.loudnessNormalization
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {customization.loudnessNormalization ? 'On' : 'Off'}
                  </button>
                </div>

                {/* Ad-Free Web Audio Only */}
                <div className="flex items-center justify-between gap-3 pt-3 border-t border-[var(--fm-glass-border)]">
                  <div className="flex items-start gap-2">
                    <ShieldCheck className="w-4 h-4 text-[var(--fm-accent)] shrink-0 mt-0.5" />
                    <div>
                      <p className="text-sm font-semibold">Direct audio streams only</p>
                      <p className="text-xs text-[var(--fm-text-muted)]">
                        Use ad-free audio engines and block video embed fallbacks
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateCustomization({
                        adFreeOnly: !customization.adFreeOnly,
                      })
                    }
                    className={`min-h-9 px-3.5 rounded-full text-xs font-semibold cursor-pointer shrink-0 transition-colors ${
                      customization.adFreeOnly
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {customization.adFreeOnly ? 'Protected' : 'Allow embeds'}
                  </button>
                </div>
              </div>

              {/* Home Layout & Startup Customization */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div>
                  <h4 className="text-sm font-semibold">Home &amp; startup</h4>
                  <p className="text-xs text-[var(--fm-text-muted)]">
                    Default launch tab and visible Home sections
                  </p>
                </div>

                <div className="grid grid-cols-3 gap-2">
                  {(
                    [
                      { id: 'home', label: 'Home' },
                      { id: 'search', label: 'Search' },
                      { id: 'library', label: 'Library' },
                    ] as const
                  ).map((tab) => {
                    const active = customization.startupTab === tab.id;
                    return (
                      <button
                        key={tab.id}
                        type="button"
                        onClick={() => onUpdateCustomization({ startupTab: tab.id })}
                        className={`min-h-9 px-3 rounded-xl text-xs font-semibold cursor-pointer transition-colors ${
                          active
                            ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                            : 'liquid-glass-button text-[var(--fm-text-muted)]'
                        }`}
                      >
                        {tab.label}
                      </button>
                    );
                  })}
                </div>

                <div className="grid grid-cols-2 gap-2 pt-1">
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
                        onClick={() => onUpdateCustomization({ [item.key]: !enabled })}
                        className={`min-h-9 px-3 py-2 rounded-xl text-xs font-medium flex items-center justify-between gap-2 cursor-pointer transition-colors text-left ${
                          enabled
                            ? 'bg-[var(--fm-accent-subtle)] text-[var(--fm-accent)] border border-[var(--fm-accent-border)]'
                            : 'liquid-glass-button text-[var(--fm-text-muted)]'
                        }`}
                      >
                        <span className="truncate">{item.label}</span>
                        <span className="shrink-0">{enabled ? 'On' : 'Off'}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Desktop Keyboard Shortcuts */}
              <div className="liquid-glass rounded-2xl p-4 space-y-2.5">
                <h4 className="text-sm font-semibold">Keyboard shortcuts</h4>
                <div className="grid grid-cols-2 sm:grid-cols-3 gap-2 text-xs text-[var(--fm-text-muted)]">
                  {[
                    ['Space', 'Play / Pause'],
                    ['N / P', 'Next / Prev'],
                    ['← / →', 'Seek ±5s'],
                    ['↑ / ↓', 'Volume ±5%'],
                    ['L', 'Like track'],
                    ['Y', 'Lyrics'],
                    ['Q', 'Queue'],
                    ['S / R', 'Shuffle / Repeat'],
                    ['Ctrl+F', 'Search'],
                  ].map(([keyCap, action]) => (
                    <div key={keyCap} className="flex items-center gap-2 min-w-0">
                      <kbd className="px-1.5 py-0.5 rounded-md bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] font-mono text-[11px] text-[var(--fm-text)] shrink-0">
                        {keyCap}
                      </kbd>
                      <span className="truncate">{action}</span>
                    </div>
                  ))}
                </div>
              </div>

              {/* Lyrics Provider Customization */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <FileText className="w-4 h-4 text-[var(--fm-accent)]" />
                    <div>
                      <h4 className="text-sm font-semibold">Lyrics provider</h4>
                      <p className="text-xs text-[var(--fm-text-muted)]">
                        Built-in lookup sources
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() =>
                      onUpdateCustomization({ autoFetchLyrics: !customization.autoFetchLyrics })
                    }
                    className={`min-h-9 px-3 rounded-full text-xs font-semibold cursor-pointer shrink-0 transition-colors ${
                      customization.autoFetchLyrics
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'liquid-glass-button text-[var(--fm-text-muted)]'
                    }`}
                  >
                    Auto-fetch: {customization.autoFetchLyrics ? 'On' : 'Off'}
                  </button>
                </div>

                <div className="space-y-2">
                  {LYRICS_PROVIDERS.map((prov) => {
                    const active = customization.lyricsProvider === prov.id;
                    return (
                      <button
                        key={prov.id}
                        type="button"
                        onClick={() => onUpdateCustomization({ lyricsProvider: prov.id })}
                        className={`w-full p-3 rounded-xl text-left flex items-center justify-between gap-2 cursor-pointer transition-colors ${
                          active
                            ? 'liquid-glass ring-2 ring-[var(--fm-accent)]'
                            : 'liquid-glass-button'
                        }`}
                      >
                        <div className="min-w-0">
                          <p className="text-xs sm:text-sm font-semibold">{prov.label}</p>
                          <p className="text-xs text-[var(--fm-text-muted)]">{prov.desc}</p>
                        </div>
                        {active && (
                          <span className="w-6 h-6 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shrink-0">
                            <Check className="w-3.5 h-3.5" />
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Diagnostics Link */}
              <div className="liquid-glass rounded-2xl p-4 flex items-center justify-between gap-3">
                <div className="min-w-0">
                  <h4 className="text-sm font-semibold">Diagnostics</h4>
                  <p className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                    Inspect session tokens, stream engine, and EQ status
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    onClose();
                    onOpenDiagnostics();
                  }}
                  className="min-h-10 px-3.5 py-2 rounded-xl liquid-glass-button text-xs font-semibold flex items-center gap-1.5 cursor-pointer shrink-0"
                >
                  <ShieldCheck className="w-4 h-4 text-[var(--fm-accent)]" />
                  <span>Open</span>
                </button>
              </div>
            </div>
          )}

          {activeTab === 'eq' && (
            <EqualizerPanel
              config={customization.equalizer}
              onChange={(eq) => onUpdateCustomization({ equalizer: eq })}
              onNotify={onNotify}
            />
          )}

          {activeTab === 'backup' && (
            <div className="space-y-4">
              {/* Library Snapshot */}
              <div className="liquid-glass rounded-2xl p-4">
                <h3 className="text-xs font-semibold text-[var(--fm-text-muted)] mb-3">
                  Library summary
                </h3>
                <div className="grid grid-cols-3 gap-2.5">
                  <div className="p-3 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)]">
                    <div className="flex items-center gap-1.5 text-[var(--fm-accent)] text-xs font-medium">
                      <Heart className="w-3.5 h-3.5" />
                      <span>Liked</span>
                    </div>
                    <p className="text-xl font-semibold tabular-nums mt-1">{likedTracks.length}</p>
                  </div>
                  <div className="p-3 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)]">
                    <div className="flex items-center gap-1.5 text-[var(--fm-accent)] text-xs font-medium">
                      <ListMusic className="w-3.5 h-3.5" />
                      <span>Playlists</span>
                    </div>
                    <p className="text-xl font-semibold tabular-nums mt-1">
                      {playlists.length}
                      <span className="text-xs font-normal text-[var(--fm-text-muted)] ml-1">
                        ({totalPlaylistTracks})
                      </span>
                    </p>
                  </div>
                  <div className="p-3 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)]">
                    <div className="flex items-center gap-1.5 text-[var(--fm-accent)] text-xs font-medium">
                      <HardDrive className="w-3.5 h-3.5" />
                      <span>Offline</span>
                    </div>
                    <p className="text-xl font-semibold tabular-nums mt-1">{downloadedTracks.length}</p>
                  </div>
                </div>
              </div>

              {/* Status Alerts */}
              {backupError && (
                <div className="p-3.5 rounded-2xl bg-red-500/15 border border-red-500/35 flex items-start gap-2.5 text-xs">
                  <AlertCircle className="w-4 h-4 text-red-400 shrink-0 mt-0.5" />
                  <span className="text-[var(--fm-text)]">{backupError}</span>
                </div>
              )}

              {backupSuccess && (
                <div className="p-3.5 rounded-2xl bg-emerald-500/15 border border-emerald-500/35 flex items-start gap-2.5 text-xs">
                  <CheckCircle2 className="w-4 h-4 text-[var(--fm-accent)] shrink-0 mt-0.5" />
                  <span className="text-[var(--fm-text)]">{backupSuccess}</span>
                </div>
              )}

              {/* Export Backup */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div>
                  <h4 className="text-sm font-semibold">Export backup</h4>
                  <p className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                    Save playlists, liked tracks, offline library, themes, and settings as JSON
                  </p>
                </div>
                <div className="flex flex-wrap items-center gap-2.5">
                  <button
                    type="button"
                    onClick={handleExportDownload}
                    className="min-h-11 px-4 py-2.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm flex items-center gap-2 cursor-pointer shadow-sm hover:opacity-95 transition-opacity"
                  >
                    <Download className="w-4 h-4" />
                    <span>Export (.json)</span>
                  </button>
                  <button
                    type="button"
                    onClick={handleCopyBackup}
                    className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button text-xs sm:text-sm font-semibold flex items-center gap-2 cursor-pointer"
                  >
                    {copiedJson ? <Check className="w-4 h-4 text-[var(--fm-accent)]" /> : <Copy className="w-4 h-4" />}
                    <span>{copiedJson ? 'Copied' : 'Copy JSON'}</span>
                  </button>
                </div>
              </div>

              {/* Import Backup */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div>
                  <h4 className="text-sm font-semibold">Import backup</h4>
                  <p className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                    Restore from an exported JSON file or pasted backup data
                  </p>
                </div>

                {/* Merge vs Replace Mode */}
                <div className="flex items-center gap-2">
                  <span className="text-xs font-medium text-[var(--fm-text-muted)]">Restore mode:</span>
                  <div className="p-1 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => setRestoreMode('merge')}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
                        restoreMode === 'merge'
                          ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                          : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                      }`}
                    >
                      Merge
                    </button>
                    <button
                      type="button"
                      onClick={() => setRestoreMode('replace')}
                      className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-colors cursor-pointer ${
                        restoreMode === 'replace'
                          ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                          : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
                      }`}
                    >
                      Replace
                    </button>
                  </div>
                </div>

                <input
                  ref={fileInputRef}
                  type="file"
                  accept=".json,application/json"
                  onChange={handleFileChange}
                  className="hidden"
                />

                <div className="flex flex-wrap items-center gap-2.5">
                  <button
                    type="button"
                    onClick={() => fileInputRef.current?.click()}
                    className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button font-semibold text-xs sm:text-sm flex items-center gap-2 cursor-pointer"
                  >
                    <Upload className="w-4 h-4 text-[var(--fm-accent)]" />
                    <span>Choose file (.json)</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => setShowPasteArea((prev) => !prev)}
                    className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button text-xs sm:text-sm font-semibold cursor-pointer"
                  >
                    {showPasteArea ? 'Hide paste box' : 'Paste JSON'}
                  </button>
                </div>

                {showPasteArea && (
                  <div className="space-y-2 pt-1">
                    <textarea
                      value={pasteInput}
                      onChange={(e) => setPasteInput(e.target.value)}
                      rows={4}
                      placeholder="Paste FM Music JSON backup"
                      className="w-full p-3 rounded-xl liquid-glass-input text-xs font-mono text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/60 focus:outline-none focus:border-[var(--fm-accent)]"
                    />
                    <button
                      type="button"
                      onClick={handleParsePastedJson}
                      className="min-h-10 px-4 py-2 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs cursor-pointer"
                    >
                      Validate JSON
                    </button>
                  </div>
                )}

                {pendingBackup && (
                  <div className="p-3.5 rounded-2xl bg-[var(--fm-input-bg)] border border-[var(--fm-accent)]/50 space-y-2.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs font-semibold text-[var(--fm-accent)] truncate">
                        Ready to {restoreMode === 'merge' ? 'merge' : 'replace'} ({pendingSourceLabel})
                      </span>
                      <button
                        type="button"
                        onClick={() => setPendingBackup(null)}
                        className="text-xs text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer shrink-0"
                      >
                        Cancel
                      </button>
                    </div>
                    <p className="text-xs text-[var(--fm-text-muted)] tabular-nums">
                      Contains <strong className="text-[var(--fm-text)]">{pendingBackup.likedTracks.length}</strong> liked songs,{' '}
                      <strong className="text-[var(--fm-text)]">{pendingBackup.playlists.length}</strong> playlists, and{' '}
                      <strong className="text-[var(--fm-text)]">{pendingBackup.downloadedTracks.length}</strong> offline tracks
                      {pendingBackup.exportedAt ? ` (exported ${pendingBackup.exportedAt.slice(0, 10)})` : ''}.
                    </p>
                    <button
                      type="button"
                      onClick={handleConfirmRestore}
                      className="min-h-11 w-full rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm cursor-pointer"
                    >
                      {restoreMode === 'merge' ? 'Confirm merge' : 'Confirm replace'}
                    </button>
                  </div>
                )}
              </div>
            </div>
          )}

          {activeTab === 'apk' && (
            <div className="space-y-4">
              {/* Direct Android APK Download */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div className="flex items-start justify-between gap-3">
                  <div className="flex items-start gap-2.5 min-w-0">
                    <Smartphone className="w-5 h-5 text-[var(--fm-accent)] shrink-0 mt-0.5" />
                    <div className="min-w-0">
                      <h3 className="text-sm font-semibold">FM Music for Android (.apk)</h3>
                      <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-relaxed">
                        Offline playback, lock-screen controls, and local folder scanning.
                      </p>
                    </div>
                  </div>
                  <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)] shrink-0">
                    v{CURRENT_APP_VERSION}
                  </span>
                </div>

                <div className="flex flex-wrap items-center gap-2.5 pt-1">
                  <a
                    href={apiUrl('/api/download-apk')}
                    download="FM-Music-Android.apk"
                    onClick={() => onNotify('Downloading FM-Music-Android.apk...')}
                    className="min-h-11 px-4 py-2.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm inline-flex items-center gap-2 shadow-sm hover:opacity-95 transition-opacity"
                  >
                    <Download className="w-4 h-4 shrink-0" />
                    <span>Download Android APK</span>
                  </a>
                </div>
              </div>

              {/* Automatic Latest Version Checker */}
              <div className="liquid-glass rounded-2xl p-4 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <h4 className="text-sm font-semibold">App updates</h4>
                    <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-relaxed">
                      Check GitHub releases for newer builds.
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => onCheckForUpdates()}
                    disabled={isCheckingUpdate}
                    className="min-h-10 px-4 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 shrink-0"
                  >
                    <RefreshCw className={`w-4 h-4 ${isCheckingUpdate ? 'animate-spin' : ''}`} />
                    <span>{isCheckingUpdate ? 'Checking' : 'Check latest'}</span>
                  </button>
                </div>

                {updateCheckError && (
                  <div className="p-3 rounded-xl bg-red-500/15 border border-red-500/35 flex items-start gap-2 text-xs">
                    <AlertCircle className="w-4 h-4 text-red-400 shrink-0 mt-0.5" />
                    <span>{updateCheckError}</span>
                  </div>
                )}

                {updateCheckResult && !updateCheckError && (
                  <div className="p-3.5 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] space-y-2.5 text-xs">
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-semibold text-[var(--fm-text)] tabular-nums">
                        {updateCheckResult.updateAvailable
                          ? `Update available: v${updateCheckResult.latestVersion}`
                          : updateCheckResult.tagName
                          ? `Up to date (v${updateCheckResult.latestVersion})`
                          : `Installed: v${CURRENT_APP_VERSION}`}
                      </span>
                      {updateCheckResult.sizeBytes > 0 && (
                        <span className="font-mono tabular-nums text-[var(--fm-text-muted)]">
                          {formatApkSize(updateCheckResult.sizeBytes)}
                        </span>
                      )}
                    </div>

                    {updateCheckResult.updateAvailable && (
                      <div className="flex flex-wrap items-center gap-2 pt-1">
                        <button
                          type="button"
                          onClick={onOpenUpdatePrompt}
                          className="min-h-10 px-3.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs cursor-pointer"
                        >
                          Update to latest
                        </button>
                        {updateCheckResult.apkDownloadUrl && (
                          <a
                            href={updateCheckResult.apkDownloadUrl}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="min-h-10 px-3.5 rounded-xl liquid-glass-button font-semibold text-xs inline-flex items-center gap-1.5"
                          >
                            <Download className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                            <span>Latest build</span>
                          </a>
                        )}
                      </div>
                    )}
                  </div>
                )}
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
