import {
  AlertCircle,
  Download,
  ExternalLink,
  Globe,
  Info,
  RefreshCw,
  Smartphone,
} from 'lucide-react';
import { apiUrl, detectVisitorPlatform, isNativeAppShell } from '../../services/apiBase';
import {
  AppUpdateCheckResult,
  CURRENT_APP_VERSION,
  formatApkSize,
} from '../../services/appUpdateService';
import { webAudioEqualizer } from '../../services/webAudioEqualizer';
import { SettingsCard, SettingsSectionHeader } from './SettingsPrimitives';

interface UpdatesInfoPageProps {
  updateCheckResult: AppUpdateCheckResult | null;
  updateCheckError: string | null;
  isCheckingUpdate: boolean;
  onCheckForUpdates: (repoOverride?: string) => void;
  onOpenUpdatePrompt: () => void;
  onOpenWebsite?: () => void;
  onClose: () => void;
  onNotify: (message: string) => void;
  highlightedSectionId?: string | null;
}

const PLATFORM_LABELS: Record<string, string> = {
  windows: 'Windows',
  mac: 'macOS',
  ios: 'iOS / iPadOS',
  android: 'Android',
  unknown: 'Web Browser',
};

export function UpdatesInfoPage({
  updateCheckResult,
  updateCheckError,
  isCheckingUpdate,
  onCheckForUpdates,
  onOpenUpdatePrompt,
  onOpenWebsite,
  onClose,
  onNotify,
  highlightedSectionId,
}: UpdatesInfoPageProps) {
  const platformKey = detectVisitorPlatform();
  const isNative = isNativeAppShell();
  const eqStatus = webAudioEqualizer.getStatus();

  return (
    <div className="space-y-4">
      {/* App Updates Checker */}
      <SettingsCard
        id="settings-sec-updates-checker"
        highlighted={highlightedSectionId === 'updates-checker'}
        className="space-y-3.5"
      >
        <div className="flex flex-wrap items-center justify-between gap-3">
          <SettingsSectionHeader
            icon={RefreshCw}
            title="App updates"
            description="Check GitHub releases for newer desktop or mobile builds"
          />
          <div className="flex items-center gap-2 shrink-0">
            <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)]">
              v{CURRENT_APP_VERSION}
            </span>
            <button
              type="button"
              onClick={() => onCheckForUpdates()}
              disabled={isCheckingUpdate}
              className="min-h-10 px-4 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50"
            >
              <RefreshCw className={`w-4 h-4 ${isCheckingUpdate ? 'animate-spin' : ''}`} />
              <span>{isCheckingUpdate ? 'Checking' : 'Check latest'}</span>
            </button>
          </div>
        </div>

        {updateCheckError && (
          <div
            role="alert"
            className="p-3 rounded-xl bg-rose-500/12 border border-rose-500/35 flex items-start gap-2 text-xs"
          >
            <AlertCircle className="w-4 h-4 text-rose-600 dark:text-rose-400 shrink-0 mt-0.5" />
            <span className="text-[var(--fm-text)]">{updateCheckError}</span>
          </div>
        )}

        {updateCheckResult && !updateCheckError && (
          <div className="p-3.5 rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] space-y-2.5 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-semibold text-[var(--fm-text)] tabular-nums">
                {updateCheckResult.updateAvailable
                  ? `Update available: v${updateCheckResult.latestVersion}`
                  : updateCheckResult.tagName
                    ? `Up to date (v${updateCheckResult.latestVersion})`
                    : `Installed: v${CURRENT_APP_VERSION}`}
              </span>
              <div className="flex items-center gap-2 font-mono tabular-nums text-[var(--fm-text-muted)]">
                {updateCheckResult.publishedAt && (
                  <span>{updateCheckResult.publishedAt.slice(0, 10)}</span>
                )}
                {updateCheckResult.sizeBytes > 0 && (
                  <span>{formatApkSize(updateCheckResult.sizeBytes)}</span>
                )}
              </div>
            </div>

            {updateCheckResult.releaseNotes && (
              <div className="p-2.5 rounded-lg bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] text-[11px] text-[var(--fm-text-muted)] whitespace-pre-wrap max-h-32 overflow-y-auto leading-relaxed">
                {updateCheckResult.releaseNotes}
              </div>
            )}

            <div className="flex flex-wrap items-center gap-2 pt-0.5">
              {updateCheckResult.updateAvailable && (
                <button
                  type="button"
                  onClick={onOpenUpdatePrompt}
                  className="min-h-10 px-3.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs cursor-pointer"
                >
                  Update to latest
                </button>
              )}
              {updateCheckResult.updateAvailable && updateCheckResult.apkDownloadUrl && (
                <a
                  href={updateCheckResult.apkDownloadUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="min-h-10 px-3.5 rounded-xl liquid-glass-button font-semibold text-xs text-[var(--fm-text)] inline-flex items-center gap-1.5"
                >
                  <Download className="w-3.5 h-3.5 text-[var(--fm-accent)]" />
                  <span>Direct download</span>
                </a>
              )}
              {updateCheckResult.releasePageUrl && (
                <a
                  href={updateCheckResult.releasePageUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="min-h-10 px-3 rounded-xl liquid-glass-button font-medium text-xs text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] inline-flex items-center gap-1.5"
                >
                  <ExternalLink className="w-3.5 h-3.5" />
                  <span>Release notes</span>
                </a>
              )}
            </div>
          </div>
        )}
      </SettingsCard>

      {/* Android APK & Downloads Portal */}
      <SettingsCard
        id="settings-sec-updates-android"
        highlighted={highlightedSectionId === 'updates-android'}
        className="space-y-3"
      >
        <SettingsSectionHeader
          icon={Smartphone}
          title="FM Music for Android & Companion Apps"
          description="Install on Android for offline downloads, lock-screen controls, and local music scanning."
          rightSlot={
            <span className="text-xs font-mono font-semibold tabular-nums text-[var(--fm-accent)]">
              v{CURRENT_APP_VERSION}
            </span>
          }
        />

        <div className="flex flex-wrap items-center gap-2.5">
          <a
            href={apiUrl('/api/download-apk')}
            download="FM-Music-Android.apk"
            onClick={() => onNotify('Downloading FM-Music-Android.apk...')}
            className="min-h-11 px-4 py-2.5 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm inline-flex items-center gap-2 shadow-xs hover:opacity-95 transition-opacity"
          >
            <Download className="w-4 h-4 shrink-0" />
            <span>Download Android APK</span>
          </a>

          {onOpenWebsite && (
            <button
              type="button"
              onClick={() => {
                onClose();
                onOpenWebsite();
              }}
              className="min-h-11 px-4 py-2.5 rounded-xl liquid-glass-button text-xs sm:text-sm font-semibold text-[var(--fm-text)] inline-flex items-center gap-2 cursor-pointer"
            >
              <Globe className="w-4 h-4 text-[var(--fm-accent)] shrink-0" />
              <span>All platform installers</span>
            </button>
          )}
        </div>
      </SettingsCard>

      {/* Build & Platform Status */}
      <SettingsCard
        id="settings-sec-updates-about"
        highlighted={highlightedSectionId === 'updates-about'}
        className="space-y-3"
      >
        <SettingsSectionHeader
          icon={Info}
          title="Build & platform status"
          description="Runtime environment and persistence engine details"
        />

        <div className="rounded-xl bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] divide-y divide-[var(--fm-glass-border)] text-xs">
          {[
            ['App version', `v${CURRENT_APP_VERSION}`],
            ['Environment', isNative ? 'Native Desktop Shell' : 'Web / PWA Player'],
            ['Detected OS', PLATFORM_LABELS[platformKey] || 'Web Browser'],
            [
              'Audio EQ engine',
              eqStatus.supported ? `WebAudio (${eqStatus.contextState})` : 'Standard Audio',
            ],
            ['Backup schema', 'FM Music JSON v3'],
          ].map(([label, val]) => (
            <div key={label} className="flex items-center justify-between gap-3 px-3.5 py-2.5">
              <span className="text-[var(--fm-text-muted)]">{label}</span>
              <span className="font-mono text-[var(--fm-text)] tabular-nums text-right">{val}</span>
            </div>
          ))}
        </div>
      </SettingsCard>
    </div>
  );
}
