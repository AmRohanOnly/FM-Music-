import { Disc3, FolderOpen, HardDrive, ShieldCheck, Wifi } from 'lucide-react';
import { isNativeAppShell } from '../../services/apiBase';
import { musicNetworkClient } from '../../services/musicNetworkClient';
import { webAudioEqualizer } from '../../services/webAudioEqualizer';
import { SettingsCard, SettingsSectionHeader } from './SettingsPrimitives';

interface ToolsDiagnosticsPageProps {
  onClose: () => void;
  onOpenDiagnostics?: () => void;
  onOpenHandoff?: () => void;
  onOpenLocalMusic?: () => void;
  onOpenSoundCapsule?: () => void;
  downloadsDirectory?: string;
  localTrackCount?: number;
  localFolderCount?: number;
  highlightedSectionId?: string | null;
}

export function ToolsDiagnosticsPage({
  onClose,
  onOpenDiagnostics,
  onOpenHandoff,
  onOpenLocalMusic,
  onOpenSoundCapsule,
  downloadsDirectory,
  localTrackCount,
  localFolderCount,
  highlightedSectionId,
}: ToolsDiagnosticsPageProps) {
  const visitor = musicNetworkClient.getVisitorSession();
  const preload = musicNetworkClient.getPlayerCodePreloadStatus();
  const eqStat = webAudioEqualizer.getStatus();

  const isLocalHost =
    typeof window !== 'undefined' &&
    (isNativeAppShell() || ['127.0.0.1', 'localhost'].includes(window.location.hostname.toLowerCase()));
  const resolvedDir =
    downloadsDirectory || (isLocalHost ? 'Music\\FM Music' : 'Browser IndexedDB Storage');

  return (
    <div className="space-y-4">
      {/* Streaming & Session Diagnostics */}
      <SettingsCard
        id="settings-sec-tools-diagnostics"
        highlighted={highlightedSectionId === 'tools-diagnostics'}
        className="space-y-3"
      >
        <div className="flex flex-wrap items-start justify-between gap-3">
          <SettingsSectionHeader
            icon={ShieldCheck}
            title="Audio & session diagnostics"
            description="Inspect visitor session tokens, stream extraction state, and WebAudio EQ pipeline"
          />
          {onOpenDiagnostics && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenDiagnostics();
              }}
              className="min-h-10 px-3.5 py-2 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold flex items-center gap-1.5 cursor-pointer shrink-0"
            >
              <ShieldCheck className="w-4 h-4" />
              <span>Open inspector</span>
            </button>
          )}
        </div>

        <div className="rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] divide-y divide-[var(--fm-glass-border)] text-xs">
          <div className="flex items-center justify-between gap-3 px-3.5 py-2">
            <span className="text-[var(--fm-text-muted)]">Visitor session</span>
            <span className="font-mono text-[var(--fm-text)]">
              {visitor.isInitialized ? `Ready (${visitor.clientName})` : 'Initializing'}
            </span>
          </div>
          <div className="flex items-center justify-between gap-3 px-3.5 py-2">
            <span className="text-[var(--fm-text-muted)]">Stream cipher preload</span>
            <span className="font-mono text-[var(--fm-text)] tabular-nums">
              {preload.isPreloaded ? `Ready (${preload.operationsCount} ops)` : 'On-demand'}
            </span>
          </div>
          <div className="flex items-center justify-between gap-3 px-3.5 py-2">
            <span className="text-[var(--fm-text-muted)]">WebAudio EQ context</span>
            <span className="font-mono text-[var(--fm-text)]">
              {eqStat.supported ? eqStat.contextState : 'Unavailable'}
            </span>
          </div>
        </div>
      </SettingsCard>

      {/* Device Music Scan & Desktop Folder */}
      <SettingsCard
        id="settings-sec-tools-local"
        highlighted={highlightedSectionId === 'tools-local'}
        className="space-y-3"
      >
        <div className="flex flex-wrap items-start justify-between gap-3">
          <SettingsSectionHeader
            icon={FolderOpen}
            title="Device music scan & folder"
            description="Manage local audio folders and view where offline desktop downloads are stored"
          />
          {onOpenLocalMusic && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenLocalMusic();
              }}
              className="min-h-10 px-3.5 py-2 rounded-xl liquid-glass-button text-xs font-semibold text-[var(--fm-text)] flex items-center gap-1.5 cursor-pointer shrink-0"
            >
              <FolderOpen className="w-4 h-4 text-[var(--fm-accent)]" />
              <span>Open local library</span>
            </button>
          )}
        </div>

        <div className="rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] p-3 space-y-1.5 text-xs">
          <div className="flex items-center justify-between gap-2">
            <span className="text-[var(--fm-text-muted)] inline-flex items-center gap-1.5">
              <HardDrive className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
              Downloads folder
            </span>
            <span className="font-mono text-[var(--fm-text)] truncate max-w-[60%]" title={resolvedDir}>
              {resolvedDir}
            </span>
          </div>
          {localTrackCount !== undefined && (
            <div className="flex items-center justify-between gap-2">
              <span className="text-[var(--fm-text-muted)]">Scanned local tracks</span>
              <span className="font-mono tabular-nums text-[var(--fm-text)]">
                {localTrackCount} tracks
                {localFolderCount !== undefined && localFolderCount > 0
                  ? ` · ${localFolderCount} folders`
                  : ''}
              </span>
            </div>
          )}
          <p className="text-[11px] text-[var(--fm-text-muted)] pt-1 leading-relaxed">
            Desktop mode scans your Music and Downloads directories for MP3, M4A, FLAC, and WAV files automatically.
          </p>
        </div>
      </SettingsCard>

      {/* Wi-Fi Handoff (LAN) */}
      <SettingsCard
        id="settings-sec-tools-handoff"
        highlighted={highlightedSectionId === 'tools-handoff'}
        className="space-y-3"
      >
        <div className="flex flex-wrap items-start justify-between gap-3">
          <SettingsSectionHeader
            icon={Wifi}
            title="Wi-Fi Handoff (LAN)"
            description="Beam the active track, queue, and playlists to another phone or computer on the same Wi-Fi network"
          />
          {onOpenHandoff ? (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenHandoff();
              }}
              className="min-h-10 px-3.5 py-2 rounded-xl liquid-glass-button text-xs font-semibold text-[var(--fm-text)] flex items-center gap-1.5 cursor-pointer shrink-0"
            >
              <Wifi className="w-4 h-4 text-[var(--fm-accent)]" />
              <span>Open handoff</span>
            </button>
          ) : (
            <span className="text-[11px] font-medium px-2.5 py-1 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-[var(--fm-text-muted)] shrink-0">
              LAN server tool
            </span>
          )}
        </div>
      </SettingsCard>

      {/* Sound Capsule */}
      {onOpenSoundCapsule && (
        <SettingsCard className="space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <SettingsSectionHeader
              icon={Disc3}
              title="Sound Capsule"
              description="View top songs, favorite artists, and listening time summary"
            />
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenSoundCapsule();
              }}
              className="min-h-10 px-3.5 py-2 rounded-xl liquid-glass-button text-xs font-semibold text-[var(--fm-text)] flex items-center gap-1.5 cursor-pointer shrink-0"
            >
              <Disc3 className="w-4 h-4 text-[var(--fm-accent)]" />
              <span>View stats</span>
            </button>
          </div>
        </SettingsCard>
      )}
    </div>
  );
}
