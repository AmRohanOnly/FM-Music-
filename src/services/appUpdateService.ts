import { apiUrl } from './apiBase';

const desktopVer =
  typeof window !== 'undefined' && (window as any)?.fmDesktop?.appVersion
    ? String((window as any).fmDesktop.appVersion)
    : '1.0.0';

export const CURRENT_APP_VERSION = desktopVer;

const rawEnvRepo =
  typeof import.meta !== 'undefined' && (import.meta as any).env?.VITE_GITHUB_REPO
    ? String((import.meta as any).env.VITE_GITHUB_REPO)
    : '';

export const OFFICIAL_GITHUB_REPO = 'AmRohanOnly/FM-Music-';
export const DEFAULT_GITHUB_REPO = sanitizeGithubRepoEarly(rawEnvRepo) || OFFICIAL_GITHUB_REPO;

function sanitizeGithubRepoEarly(raw: string): string {
  const cleaned = raw
    .trim()
    .replace(/^https?:\/\/github\.com\//i, '')
    .replace(/^github\.com\//i, '')
    .replace(/\.git$/i, '')
    .replace(/^\/+|\/+$/g, '');
  const parts = cleaned.split('/').filter(Boolean);
  if (parts.length < 2) return '';
  const owner = parts[0].replace(/[^A-Za-z0-9_.-]/g, '');
  const repo = parts[1].replace(/[^A-Za-z0-9_.-]/g, '');
  return owner && repo ? `${owner}/${repo}` : '';
}

const STORAGE_KEY_GITHUB_REPO = 'fm_music_github_repo';
const STORAGE_KEY_SKIPPED_TAG = 'fm_music_skipped_release_tag';
const STORAGE_KEY_LAST_CHECK_AT = 'fm_music_last_update_check_at';

export interface AppUpdateCheckResult {
  repo: string;
  currentVersion: string;
  latestVersion: string;
  tagName: string;
  versionCode: number | null;
  updateAvailable: boolean;
  releaseTitle: string;
  releaseNotes: string;
  apkDownloadUrl: string | null;
  releasePageUrl: string;
  packagesUrl: string;
  sizeBytes: number;
  publishedAt: string;
  mandatory?: boolean;
  error?: string;
}

export function isDirectManifestUrl(raw: string): boolean {
  const lower = raw.trim().toLowerCase();
  return lower.startsWith('https://') && !lower.startsWith('https://github.com/');
}

export function sanitizeGithubRepo(raw: string): string {
  const trimmed = raw.trim();
  if (isDirectManifestUrl(trimmed)) return trimmed;

  const cleaned = trimmed
    .replace(/^https?:\/\/github\.com\//i, '')
    .replace(/^github\.com\//i, '')
    .replace(/\.git$/i, '')
    .replace(/^\/+|\/+$/g, '');

  const parts = cleaned.split('/').filter(Boolean);
  if (parts.length < 2) return '';
  const owner = parts[0].replace(/[^A-Za-z0-9_.-]/g, '');
  const repo = parts[1].replace(/[^A-Za-z0-9_.-]/g, '');
  if (!owner || !repo) return '';
  return `${owner}/${repo}`;
}

export function compareSemver(remoteVersion: string, currentVersion: string): number {
  const parse = (v: string): number[] =>
    v
      .trim()
      .replace(/^(win|mac|ios)-/i, '')
      .replace(/^v/i, '')
      .split('-')[0]
      .split('.')
      .map((part) => {
        const match = part.match(/^\d+/);
        return match ? parseInt(match[0], 10) : 0;
      });

  const a = parse(remoteVersion);
  const b = parse(currentVersion);
  const maxLen = Math.max(a.length, b.length, 3);
  for (let i = 0; i < maxLen; i++) {
    const av = a[i] ?? 0;
    const bv = b[i] ?? 0;
    if (av > bv) return 1;
    if (av < bv) return -1;
  }
  return 0;
}

export function formatApkSize(bytes: number): string {
  if (!bytes || bytes <= 0) return 'Release build';
  const mb = bytes / (1024 * 1024);
  return `${mb.toFixed(1)} MB`;
}

export function loadStoredGithubRepo(): string {
  try {
    const raw = localStorage.getItem(STORAGE_KEY_GITHUB_REPO);
    const cleaned = raw ? sanitizeGithubRepo(raw) : '';
    if (cleaned) return cleaned;
  } catch {
    // ignore storage errors
  }
  return DEFAULT_GITHUB_REPO || OFFICIAL_GITHUB_REPO;
}

export function saveStoredGithubRepo(repo: string): void {
  try {
    const cleaned = sanitizeGithubRepo(repo);
    if (!cleaned) {
      localStorage.removeItem(STORAGE_KEY_GITHUB_REPO);
    } else {
      localStorage.setItem(STORAGE_KEY_GITHUB_REPO, cleaned);
    }
  } catch {
    // ignore storage errors
  }
}

export function loadSkippedReleaseTag(): string {
  try {
    return localStorage.getItem(STORAGE_KEY_SKIPPED_TAG) || '';
  } catch {
    return '';
  }
}

export function saveSkippedReleaseTag(tagName: string): void {
  try {
    if (tagName) {
      localStorage.setItem(STORAGE_KEY_SKIPPED_TAG, tagName);
    } else {
      localStorage.removeItem(STORAGE_KEY_SKIPPED_TAG);
    }
  } catch {
    // ignore
  }
}

export function shouldRunAutoUpdateCheck(cooldownMs = 15 * 60 * 1000): boolean {
  try {
    const raw = localStorage.getItem(STORAGE_KEY_LAST_CHECK_AT);
    if (!raw) return true;
    const last = parseInt(raw, 10);
    if (Number.isNaN(last)) return true;
    return Date.now() - last >= cooldownMs;
  } catch {
    return true;
  }
}

export function markAutoUpdateChecked(timestampMs = Date.now()): void {
  try {
    localStorage.setItem(STORAGE_KEY_LAST_CHECK_AT, String(timestampMs));
  } catch {
    // ignore
  }
}

export async function fetchDefaultUpdateRepo(): Promise<string> {
  try {
    const res = await fetch(apiUrl('/api/app-update/config'), {
      signal: AbortSignal.timeout(3000),
    });
    if (!res.ok) return '';
    const data = await res.json();
    return sanitizeGithubRepo(String(data?.defaultRepo || ''));
  } catch {
    return '';
  }
}

function getDesktopPlatformTarget(): 'windows' | 'macos' | 'android' {
  if (typeof window === 'undefined') return 'android';
  const fmDesktop = (window as any)?.fmDesktop;
  if (!fmDesktop?.isElectron) return 'android';
  return fmDesktop.platform === 'darwin' ? 'macos' : 'windows';
}

export function evaluateGithubReleasePayload(
  release: {
    tag_name?: string;
    name?: string;
    body?: string;
    html_url?: string;
    published_at?: string;
    assets?: Array<{ name?: string; browser_download_url?: string; size?: number }>;
  },
  repo: string,
  currentVersion = CURRENT_APP_VERSION
): AppUpdateCheckResult {
  const tagName = String(release?.tag_name || '').trim();
  const latestVersion = tagName.replace(/^(win|mac|ios)-/i, '').replace(/^v/i, '').trim() || currentVersion;
  const assets = Array.isArray(release?.assets) ? release.assets : [];

  const target = getDesktopPlatformTarget();
  const apkAsset =
    target === 'windows'
      ? assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes('setup') && a.name.toLowerCase().endsWith('.exe')) ||
        assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe')) ||
        null
      : target === 'macos'
        ? assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes('arm64') && a.name.toLowerCase().endsWith('.dmg')) ||
          assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg')) ||
          assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.zip')) ||
          null
        : assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('-latest.apk')) ||
          assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.apk')) ||
          null;

  return {
    repo,
    currentVersion,
    latestVersion,
    tagName,
    versionCode: null,
    updateAvailable: tagName.length > 0 && compareSemver(tagName, currentVersion) > 0,
    releaseTitle: String(release?.name || tagName || `v${latestVersion}`),
    releaseNotes: String(release?.body || '').trim(),
    apkDownloadUrl: apkAsset?.browser_download_url || null,
    releasePageUrl: String(release?.html_url || `https://github.com/${repo}/releases`),
    packagesUrl: `https://github.com/${repo}?tab=packages`,
    sizeBytes: Number(apkAsset?.size || 0),
    publishedAt: String(release?.published_at || ''),
    mandatory: false,
  };
}

async function fetchGithubReleaseDirect(
  repo: string,
  currentVersion: string
): Promise<AppUpdateCheckResult> {
  const target = getDesktopPlatformTarget();
  const isDesktop = target === 'windows' || target === 'macos';
  const apiUrl = isDesktop
    ? `https://api.github.com/repos/${repo}/releases?per_page=15`
    : `https://api.github.com/repos/${repo}/releases/latest`;
  const ghRes = await fetch(apiUrl, {
    headers: { Accept: 'application/vnd.github+json' },
    signal: AbortSignal.timeout(7000),
  });

  if (ghRes.status === 404) {
    return {
      repo,
      currentVersion,
      latestVersion: currentVersion,
      tagName: '',
      versionCode: null,
      updateAvailable: false,
      releaseTitle: '',
      releaseNotes: '',
      apkDownloadUrl: null,
      releasePageUrl: `https://github.com/${repo}/releases`,
      packagesUrl: `https://github.com/${repo}?tab=packages`,
      sizeBytes: 0,
      publishedAt: '',
      mandatory: false,
    };
  }

  if (!ghRes.ok) {
    throw new Error(`GitHub Releases API returned HTTP ${ghRes.status}`);
  }

  const rawPayload = await ghRes.json();
  const release =
    isDesktop && Array.isArray(rawPayload)
      ? rawPayload.find((r: any) => {
          if (!r || r.draft) return false;
          const tag = String(r.tag_name || '').toLowerCase();
          const relAssets: Array<{ name?: string }> = Array.isArray(r.assets) ? r.assets : [];
          if (target === 'macos') {
            return tag.startsWith('mac-') || relAssets.some((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg'));
          }
          return (
            tag.startsWith('win-') ||
            relAssets.some((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe'))
          );
        }) || null
      : rawPayload;
  if (!release) {
    return {
      repo,
      currentVersion,
      latestVersion: currentVersion,
      tagName: '',
      versionCode: null,
      updateAvailable: false,
      releaseTitle: '',
      releaseNotes: '',
      apkDownloadUrl: null,
      releasePageUrl: `https://github.com/${repo}/releases`,
      packagesUrl: `https://github.com/${repo}?tab=packages`,
      sizeBytes: 0,
      publishedAt: '',
      mandatory: false,
    };
  }
  return evaluateGithubReleasePayload(release, repo, currentVersion);
}

async function fetchLatestManifestDirect(
  repo: string,
  currentVersion: string,
  target: 'windows' | 'macos' | 'android'
): Promise<AppUpdateCheckResult | null> {
  if (target !== 'android') {
    return null;
  }
  try {
    const res = await fetch(`https://github.com/${repo}/releases/latest/download/update-manifest.json`, {
      headers: { Accept: 'application/json' },
      cache: 'no-store',
      signal: AbortSignal.timeout(6000),
    });
    if (!res.ok) return null;
    const m: any = await res.json();
    const latestVersion = String(m?.versionName || '').replace(/^(win|mac|ios)-/i, '').replace(/^v/i, '').trim();
    if (!latestVersion) return null;
    const tagName = String(m?.tagName || `v${latestVersion}`);
    return {
      repo,
      currentVersion,
      latestVersion,
      tagName,
      versionCode: typeof m?.versionCode === 'number' ? m.versionCode : null,
      updateAvailable: compareSemver(tagName, currentVersion) > 0,
      releaseTitle: `FM Music ${tagName}`,
      releaseNotes: String(m?.releaseNotes || '').trim(),
      apkDownloadUrl: String(m?.apkUrl || `https://github.com/${repo}/releases/latest/download/FM-Music-latest.apk`),
      releasePageUrl: `https://github.com/${repo}/releases/tag/${tagName}`,
      packagesUrl: `https://github.com/${repo}?tab=packages`,
      sizeBytes: Number(m?.sizeBytes || 0),
      publishedAt: String(m?.publishedAt || ''),
      mandatory: Boolean(m?.mandatory),
    };
  } catch {
    return null;
  }
}

export async function checkAppUpdate(
  repoInput: string = OFFICIAL_GITHUB_REPO,
  currentVersion = CURRENT_APP_VERSION
): Promise<AppUpdateCheckResult> {
  const repo = sanitizeGithubRepo(repoInput) || OFFICIAL_GITHUB_REPO;

  const target = getDesktopPlatformTarget();
  const params = new URLSearchParams({
    repo,
    currentVersion,
    ...(target !== 'android' ? { target } : {}),
  });

  try {
    const response = await fetch(apiUrl(`/api/app-update?${params.toString()}`), {
      cache: 'no-store',
      signal: AbortSignal.timeout(8000),
    });

    const data = await response.json();
    if (!response.ok) {
      throw new Error(data?.error || `Update check failed (${response.status})`);
    }
    markAutoUpdateChecked();
    return data as AppUpdateCheckResult;
  } catch {
    const manifestDirect = await fetchLatestManifestDirect(repo, currentVersion, target);
    if (manifestDirect) {
      markAutoUpdateChecked();
      return manifestDirect;
    }
    const directResult = await fetchGithubReleaseDirect(repo, currentVersion);
    markAutoUpdateChecked();
    return directResult;
  }
}

export interface WindowsUpdateInstallProgress {
  phase: 'idle' | 'downloading' | 'verifying' | 'ready' | 'installing' | 'error';
  percent: number;
  downloadedBytes: number;
  totalBytes: number;
  error?: string;
}

export function canUseNativeWindowsUpdater(): boolean {
  if (typeof window === 'undefined') return false;
  const d = (window as any)?.fmDesktop;
  return Boolean(d?.hasNativeUpdater && typeof d?.runInstaller === 'function');
}

export async function installWindowsUpdateInApp(
  downloadUrl: string,
  version: string,
  onProgress?: (p: WindowsUpdateInstallProgress) => void
): Promise<boolean> {
  const desktop = (window as any)?.fmDesktop;
  if (!desktop?.runInstaller) {
    if (desktop?.openExternal) {
      desktop.openExternal(downloadUrl);
    } else {
      window.open(downloadUrl, '_blank', 'noopener,noreferrer');
    }
    return false;
  }

  onProgress?.({ phase: 'downloading', percent: 2, downloadedBytes: 0, totalBytes: 0 });
  const poller = setInterval(async () => {
    try {
      const sr = await fetch('/api/app/install-windows-update/status');
      if (sr.ok) {
        const st = await sr.json();
        onProgress?.({
          phase: st.phase || 'downloading',
          percent: Number(st.percent || 0),
          downloadedBytes: Number(st.downloadedBytes || 0),
          totalBytes: Number(st.totalBytes || 0),
          error: st.error || undefined,
        });
      }
    } catch {
      // ignore poll hiccup
    }
  }, 260);

  try {
    const res = await fetch('/api/app/install-windows-update', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ downloadUrl, version }),
    });
    const data = await res.json();
    if (!res.ok || !data?.ready || !data?.installerPath) {
      throw new Error(data?.error || 'Update download failed');
    }
    onProgress?.({
      phase: 'installing',
      percent: 100,
      downloadedBytes: Number(data.sizeBytes || 0),
      totalBytes: Number(data.sizeBytes || 0),
    });
    await desktop.runInstaller(String(data.installerPath));
    return true;
  } catch (err: any) {
    onProgress?.({
      phase: 'error',
      percent: 0,
      downloadedBytes: 0,
      totalBytes: 0,
      error: err?.message || 'Unable to install update',
    });
    throw err;
  } finally {
    clearInterval(poller);
  }
}
