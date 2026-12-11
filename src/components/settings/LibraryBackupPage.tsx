import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  AlertCircle,
  Check,
  CheckCircle2,
  Copy,
  Database,
  Download,
  FileJson,
  HardDrive,
  Heart,
  ListMusic,
  Trash2,
  Upload,
} from 'lucide-react';
import { Track } from '../../data/musicCatalog';
import { isNativeAppShell } from '../../services/apiBase';
import {
  AccentConfig,
  buildBackupPayload,
  downloadBackupFile,
  FmMusicBackup,
  loadSearchHistory,
  parseBackupJson,
  PlayerCustomization,
  saveSearchHistory,
  ThemeId,
  UserPlaylist,
} from '../../services/libraryStore';
import { deleteOfflineAudioBlob, listOfflineAudioTrackIds } from '../../services/offlineAudioStore';
import { formatStorageBytes, SettingsCard, SettingsSectionHeader } from './SettingsPrimitives';
import { RestoreMode } from './types';

interface LibraryBackupPageProps {
  currentTheme: ThemeId;
  accentConfig: AccentConfig;
  customization: PlayerCustomization;
  likedTracks: Track[];
  playlists: UserPlaylist[];
  downloadedTracks: Track[];
  onRestoreBackup: (backup: FmMusicBackup, mode: RestoreMode) => void;
  onNotify: (message: string) => void;
  downloadsDirectory?: string;
  offlineTrackCount?: number;
  offlineStorageBytes?: number;
  onClearCache?: () => void | Promise<void>;
  highlightedSectionId?: string | null;
}

export function LibraryBackupPage({
  currentTheme,
  accentConfig,
  customization,
  likedTracks,
  playlists,
  downloadedTracks,
  onRestoreBackup,
  onNotify,
  downloadsDirectory,
  offlineTrackCount,
  offlineStorageBytes,
  onClearCache,
  highlightedSectionId,
}: LibraryBackupPageProps) {
  const [restoreMode, setRestoreMode] = useState<RestoreMode>('merge');
  const [pasteInput, setPasteInput] = useState('');
  const [showPasteArea, setShowPasteArea] = useState(false);
  const [pendingBackup, setPendingBackup] = useState<FmMusicBackup | null>(null);
  const [pendingSourceLabel, setPendingSourceLabel] = useState<string>('');
  const [backupError, setBackupError] = useState<string | null>(null);
  const [backupSuccess, setBackupSuccess] = useState<string | null>(null);
  const [copiedJson, setCopiedJson] = useState(false);

  const [blobIds, setBlobIds] = useState<Set<string>>(() => new Set());
  const [estimatedUsageBytes, setEstimatedUsageBytes] = useState<number | null>(null);
  const [confirmClearStep, setConfirmClearStep] = useState<'idle' | 'cache' | 'orphans'>('idle');
  const [isClearingCache, setIsClearingCache] = useState(false);
  const [searchHistoryCount, setSearchHistoryCount] = useState<number>(
    () => loadSearchHistory().length
  );

  const fileInputRef = useRef<HTMLInputElement>(null);
  const copiedTimerRef = useRef<number | null>(null);

  const refreshStorageStats = useCallback(async () => {
    try {
      const ids = await listOfflineAudioTrackIds();
      setBlobIds(ids);
    } catch {
      setBlobIds(new Set());
    }
    if (
      offlineStorageBytes === undefined &&
      typeof navigator !== 'undefined' &&
      navigator.storage?.estimate
    ) {
      try {
        const est = await navigator.storage.estimate();
        if (typeof est?.usage === 'number' && Number.isFinite(est.usage)) {
          setEstimatedUsageBytes(est.usage);
        }
      } catch {
        // ignore storage estimate errors
      }
    }
    setSearchHistoryCount(loadSearchHistory().length);
  }, [offlineStorageBytes]);

  useEffect(() => {
    void refreshStorageStats();
  }, [refreshStorageStats, downloadedTracks.length]);

  useEffect(() => {
    return () => {
      if (copiedTimerRef.current !== null) {
        window.clearTimeout(copiedTimerRef.current);
      }
    };
  }, []);

  const totalPlaylistTracks = playlists.reduce((acc, pl) => acc + pl.tracks.length, 0);
  const effectiveOfflineCount = offlineTrackCount ?? downloadedTracks.length;

  const savedIdSet = new Set(downloadedTracks.map((t) => t.id));
  const orphanedBlobIds = Array.from(blobIds).filter((id) => !savedIdSet.has(id));

  const isLocalHost =
    typeof window !== 'undefined' &&
    (isNativeAppShell() || ['127.0.0.1', 'localhost'].includes(window.location.hostname.toLowerCase()));
  const resolvedDirectory =
    downloadsDirectory || (isLocalHost ? 'Music\\FM Music' : 'Browser IndexedDB Storage');
  const displayBytes = offlineStorageBytes ?? estimatedUsageBytes;

  const getPayload = () =>
    buildBackupPayload({
      likedTracks,
      playlists,
      downloadedTracks,
      theme: currentTheme,
      accent: accentConfig,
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
    } catch (err: unknown) {
      setBackupError(err instanceof Error ? err.message : 'Failed to export backup file.');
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
      setBackupError('Clipboard permission unavailable. Use "Export (.json)" instead.');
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
    } catch (err: unknown) {
      setPendingBackup(null);
      setBackupError(err instanceof Error ? err.message : 'Could not read backup file.');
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
    } catch (err: unknown) {
      setPendingBackup(null);
      setBackupError(err instanceof Error ? err.message : 'Invalid JSON backup text.');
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

  const handleExecuteClearCache = async () => {
    setIsClearingCache(true);
    try {
      if (onClearCache) {
        await onClearCache();
        onNotify('Cache cleared');
      } else if (confirmClearStep === 'orphans') {
        for (const id of orphanedBlobIds) {
          await deleteOfflineAudioBlob(id);
        }
        onNotify(`Cleaned ${orphanedBlobIds.length} orphaned offline audio files`);
      }
      await refreshStorageStats();
    } catch {
      onNotify('Could not complete cache cleanup');
    } finally {
      setIsClearingCache(false);
      setConfirmClearStep('idle');
    }
  };

  return (
    <div className="space-y-4">
      {/* Library & Offline Storage Summary */}
      <SettingsCard
        id="settings-sec-library-summary"
        highlighted={highlightedSectionId === 'library-summary'}
        className="space-y-4"
      >
        <SettingsSectionHeader
          icon={Database}
          title="Library & offline storage"
          description="Saved collections, offline audio cache footprint, and safe cleanup"
        />

        <div className="grid grid-cols-3 gap-2.5">
          <div className="p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)]">
            <div className="flex items-center gap-1.5 text-[var(--fm-accent)] text-xs font-medium">
              <Heart className="w-3.5 h-3.5 shrink-0" />
              <span>Liked</span>
            </div>
            <p className="text-xl font-semibold tabular-nums text-[var(--fm-text)] mt-1">
              {likedTracks.length}
            </p>
          </div>

          <div className="p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)]">
            <div className="flex items-center gap-1.5 text-[var(--fm-accent)] text-xs font-medium">
              <ListMusic className="w-3.5 h-3.5 shrink-0" />
              <span>Playlists</span>
            </div>
            <p className="text-xl font-semibold tabular-nums text-[var(--fm-text)] mt-1">
              {playlists.length}
              <span className="text-xs font-normal text-[var(--fm-text-muted)] ml-1">
                ({totalPlaylistTracks})
              </span>
            </p>
          </div>

          <div className="p-3 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)]">
            <div className="flex items-center gap-1.5 text-[var(--fm-accent)] text-xs font-medium">
              <HardDrive className="w-3.5 h-3.5 shrink-0" />
              <span>Offline</span>
            </div>
            <p className="text-xl font-semibold tabular-nums text-[var(--fm-text)] mt-1">
              {effectiveOfflineCount}
            </p>
          </div>
        </div>

        {/* Storage & Safe Cache Details */}
        <div className="rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] p-3.5 space-y-2.5 text-xs">
          <div className="flex items-center justify-between gap-2">
            <span className="text-[var(--fm-text-muted)]">Storage location</span>
            <span className="font-mono text-[var(--fm-text)] truncate max-w-[65%]" title={resolvedDirectory}>
              {resolvedDirectory}
            </span>
          </div>

          <div className="flex items-center justify-between gap-2">
            <span className="text-[var(--fm-text-muted)]">Browser audio blobs</span>
            <span className="font-mono tabular-nums text-[var(--fm-text)]">
              {blobIds.size} cached
              {orphanedBlobIds.length > 0 ? ` (${orphanedBlobIds.length} orphaned)` : ''}
            </span>
          </div>

          {displayBytes !== null && displayBytes !== undefined && (
            <div className="flex items-center justify-between gap-2">
              <span className="text-[var(--fm-text-muted)]">
                {offlineStorageBytes !== undefined ? 'Offline storage used' : 'Estimated origin storage'}
              </span>
              <span className="font-mono tabular-nums text-[var(--fm-text)]">
                {formatStorageBytes(displayBytes)}
              </span>
            </div>
          )}

          {/* Safe Cache Actions */}
          <div className="pt-2 border-t border-[var(--fm-glass-border)] flex flex-wrap items-center justify-between gap-2">
            {confirmClearStep === 'idle' ? (
              <>
                <span className="text-[11px] text-[var(--fm-text-muted)]">
                  Liked songs, playlists, and themes are preserved.
                </span>
                <div className="flex flex-wrap items-center gap-2">
                  {searchHistoryCount > 0 && (
                    <button
                      type="button"
                      onClick={() => {
                        saveSearchHistory([]);
                        setSearchHistoryCount(0);
                        onNotify('Recent search history cleared');
                      }}
                      className="min-h-8 px-3 rounded-lg liquid-glass-button text-xs font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer"
                    >
                      Clear searches ({searchHistoryCount})
                    </button>
                  )}

                  {onClearCache ? (
                    <button
                      type="button"
                      onClick={() => setConfirmClearStep('cache')}
                      className="min-h-8 px-3 rounded-lg liquid-glass-button text-xs font-semibold text-[var(--fm-text)] inline-flex items-center gap-1.5 cursor-pointer"
                    >
                      <Trash2 className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                      <span>Clear cache</span>
                    </button>
                  ) : orphanedBlobIds.length > 0 ? (
                    <button
                      type="button"
                      onClick={() => setConfirmClearStep('orphans')}
                      className="min-h-8 px-3 rounded-lg liquid-glass-button text-xs font-semibold text-[var(--fm-text)] inline-flex items-center gap-1.5 cursor-pointer"
                    >
                      <Trash2 className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                      <span>Remove orphaned ({orphanedBlobIds.length})</span>
                    </button>
                  ) : null}
                </div>
              </>
            ) : (
              <div className="w-full flex flex-wrap items-center justify-between gap-2">
                <span className="text-xs font-medium text-[var(--fm-text)]">
                  {confirmClearStep === 'cache'
                    ? 'Clear cached audio files and temporary data?'
                    : `Remove ${orphanedBlobIds.length} unused audio blob${orphanedBlobIds.length === 1 ? '' : 's'}?`}
                </span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={isClearingCache}
                    onClick={() => setConfirmClearStep('idle')}
                    className="min-h-8 px-3 rounded-lg liquid-glass-button text-xs font-medium cursor-pointer"
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    disabled={isClearingCache}
                    onClick={() => void handleExecuteClearCache()}
                    className="min-h-8 px-3 rounded-lg bg-rose-600 text-white text-xs font-semibold cursor-pointer disabled:opacity-50"
                  >
                    {isClearingCache ? 'Clearing...' : 'Confirm'}
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      </SettingsCard>

      {/* Status Alerts */}
      {backupError && (
        <div
          role="alert"
          className="p-3.5 rounded-2xl bg-rose-500/12 border border-rose-500/35 flex items-start gap-2.5 text-xs"
        >
          <AlertCircle className="w-4 h-4 text-rose-600 dark:text-rose-400 shrink-0 mt-0.5" />
          <span className="text-[var(--fm-text)]">{backupError}</span>
        </div>
      )}

      {backupSuccess && (
        <div
          role="status"
          className="p-3.5 rounded-2xl bg-emerald-500/12 border border-emerald-500/35 flex items-start gap-2.5 text-xs"
        >
          <CheckCircle2 className="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0 mt-0.5" />
          <span className="text-[var(--fm-text)]">{backupSuccess}</span>
        </div>
      )}

      {/* Export Backup */}
      <SettingsCard
        id="settings-sec-library-export"
        highlighted={highlightedSectionId === 'library-export'}
        className="space-y-3"
      >
        <SettingsSectionHeader
          icon={FileJson}
          title="Export backup"
          description="Save playlists, liked songs, offline track metadata, themes, and equalizer settings as JSON"
        />

        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={handleExportDownload}
            className="min-h-11 px-4 py-2.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm flex items-center gap-2 cursor-pointer shadow-xs hover:opacity-95 transition-opacity"
          >
            <Download className="w-4 h-4" />
            <span>Export (.json)</span>
          </button>
          <button
            type="button"
            onClick={handleCopyBackup}
            className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button text-xs sm:text-sm font-semibold text-[var(--fm-text)] flex items-center gap-2 cursor-pointer"
          >
            {copiedJson ? (
              <Check className="w-4 h-4 text-[var(--fm-accent)]" />
            ) : (
              <Copy className="w-4 h-4" />
            )}
            <span>{copiedJson ? 'Copied' : 'Copy JSON'}</span>
          </button>
        </div>
      </SettingsCard>

      {/* Import Backup */}
      <SettingsCard
        id="settings-sec-library-import"
        highlighted={highlightedSectionId === 'library-import'}
        className="space-y-3.5"
      >
        <SettingsSectionHeader
          icon={Upload}
          title="Import & restore backup"
          description="Restore from a previously exported FM Music JSON file or pasted JSON data"
        />

        {/* Merge vs Replace Mode */}
        <div className="space-y-1.5">
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-xs font-medium text-[var(--fm-text-muted)]">Restore mode:</span>
            <div className="p-1 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] flex items-center gap-1">
              <button
                type="button"
                onClick={() => setRestoreMode('merge')}
                aria-pressed={restoreMode === 'merge'}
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
                aria-pressed={restoreMode === 'replace'}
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
          <p className="text-[11px] text-[var(--fm-text-muted)]">
            {restoreMode === 'merge'
              ? 'Merge combines incoming playlists and liked tracks with your current library without deleting existing items.'
              : 'Replace overwrites your current liked tracks, playlists, and offline track list with the backup contents.'}
          </p>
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
            className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button font-semibold text-xs sm:text-sm text-[var(--fm-text)] flex items-center gap-2 cursor-pointer"
          >
            <Upload className="w-4 h-4 text-[var(--fm-accent)]" />
            <span>Choose file (.json)</span>
          </button>
          <button
            type="button"
            onClick={() => setShowPasteArea((prev) => !prev)}
            className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button text-xs sm:text-sm font-semibold text-[var(--fm-text)] cursor-pointer"
          >
            {showPasteArea ? 'Hide paste box' : 'Paste JSON'}
          </button>
        </div>

        {showPasteArea && (
          <div className="space-y-2 pt-1">
            <textarea
              aria-label="Paste FM Music JSON backup"
              value={pasteInput}
              onChange={(e) => setPasteInput(e.target.value)}
              rows={4}
              placeholder="Paste FM Music JSON backup"
              className="w-full p-3 rounded-xl bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] text-xs font-mono text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/60 focus:border-[var(--fm-accent)]"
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
          <div className="p-3.5 rounded-2xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-accent)]/50 space-y-2.5">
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
      </SettingsCard>
    </div>
  );
}
