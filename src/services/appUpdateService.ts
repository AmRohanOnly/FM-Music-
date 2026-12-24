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
  const trimmed = raw.trim();
  if (!trimmed.toLowerCase().startsWith('https://')) return false;
  try {
    const parsed = new URL(trimmed);
    const host = parsed.hostname.toLowerCase();
    return parsed.protocol === 'https:' && host !== 'github.com' && host !== 'www.github.com';
  } catch {
    return false;
  }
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

function createTimeoutSignal(ms: number): { signal?: AbortSignal; cleanup: () => void } {
  if (typeof AbortSignal !== 'undefined' && typeof (AbortSignal as any).timeout === 'function') {
    return { signal: (AbortSignal as any).timeout(ms), cleanup: () => {} };
  }
  if (typeof AbortController !== 'undefined') {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), ms);
    return { signal: controller.signal, cleanup: () => clearTimeout(timer) };
  }
  return { signal: undefined, cleanup: () => {} };
}

export function compareSemver(remoteVersion: string, currentVersion: string): number {
  const splitVer = (v: string): { nums: number[]; pre: string[] } => {
    const stripped = v
      .trim()
      .replace(/^(win|mac|macos|android|ios)-/i, '')
      .replace(/^v/i, '');
    const dashIdx = stripped.indexOf('-');
    const core = dashIdx >= 0 ? stripped.slice(0, dashIdx) : stripped;
    const preRaw = dashIdx >= 0 ? stripped.slice(dashIdx + 1).trim() : '';
    const nums = core.split('.').map((part) => {
      const match = part.match(/^\d+/);
      return match ? parseInt(match[0], 10) : 0;
    });
    const pre = preRaw ? preRaw.split('.').filter(Boolean) : [];
    return { nums, pre };
  };

  const a = splitVer(remoteVersion);
  const b = splitVer(currentVersion);
  const maxLen = Math.max(a.nums.length, b.nums.length, 3);
  for (let i = 0; i < maxLen; i++) {
    const av = a.nums[i] ?? 0;
    const bv = b.nums[i] ?? 0;
    if (av > bv) return 1;
    if (av < bv) return -1;
  }

  // SemVer: stable release (no prerelease) is newer than a prerelease of the same core version
  if (a.pre.length === 0 && b.pre.length === 0) return 0;
  if (a.pre.length === 0) return 1;
  if (b.pre.length === 0) return -1;

  const maxPre = Math.max(a.pre.length, b.pre.length);
  for (let i = 0; i < maxPre; i++) {
    const ap = a.pre[i];
    const bp = b.pre[i];
    if (ap === undefined) return -1;
    if (bp === undefined) return 1;
    const aNum = /^\d+$/.test(ap) ? parseInt(ap, 10) : null;
    const bNum = /^\d+$/.test(bp) ? parseInt(bp, 10) : null;
    if (aNum !== null && bNum !== null) {
      if (aNum > bNum) return 1;
      if (aNum < bNum) return -1;
    } else if (aNum !== null) {
      return -1;
    } else if (bNum !== null) {
      return 1;
    } else if (ap !== bp) {
      return ap > bp ? 1 : -1;
    }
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
  const timeout = createTimeoutSignal(3000);
  try {
    const res = await fetch(apiUrl('/api/app-update/config'), {
      signal: timeout.signal,
    });
    if (!res.ok) return '';
    const data = await res.json();
    return sanitizeGithubRepo(String(data?.defaultRepo || ''));
  } catch {
    return '';
  } finally {
    timeout.cleanup();
  }
}

function getDesktopPlatformTarget(): 'windows' | 'macos' | 'android' {
  if (typeof window === 'undefined') return 'android';
  const fmDesktop = (window as any)?.fmDesktop;
  if (!fmDesktop?.isElectron) return 'android';
  return fmDesktop.platform === 'darwin' ? 'macos' : 'windows';
}

function getDesktopMacArch(): 'arm64' | 'x64' {
  if (typeof window === 'undefined') return 'arm64';
  const arch = String((window as any)?.fmDesktop?.arch || '').toLowerCase();
  return arch === 'x64' ? 'x64' : 'arm64';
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
  const latestVersion =
    tagName.replace(/^(win|mac|macos|android|ios)-/i, '').replace(/^v/i, '').trim() || currentVersion;
  const assets = Array.isArray(release?.assets) ? release.assets : [];

  const target = getDesktopPlatformTarget();
  const preferredMacArch = getDesktopMacArch();
  const apkAsset =
    target === 'windows'
      ? assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes('setup') && a.name.toLowerCase().endsWith('.exe')) ||
        assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.exe')) ||
        null
      : target === 'macos'
        ? assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes(preferredMacArch) && a.name.toLowerCase().endsWith('.dmg')) ||
          assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().endsWith('.dmg')) ||
          assets.find((a) => typeof a.name === 'string' && a.name.toLowerCase().includes(preferredMacArch) && a.name.toLowerCase().endsWith('.zip')) ||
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
  const ghApiUrl = isDesktop
    ? `https://api.github.com/repos/${repo}/releases?per_page=30`
    : `https://api.github.com/repos/${repo}/releases/latest`;
  const timeout = createTimeoutSignal(7000);
  let ghRes: Response;
  try {
    ghRes = await fetch(ghApiUrl, {
      headers: { Accept: 'application/vnd.github+json' },
      signal: timeout.signal,
    });
  } finally {
    timeout.cleanup();
  }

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
  const matchesDesktopTarget = (r: any) => {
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
  };
  const pickBestDesktopRelease = (releases: any[]) => {
    const stable = releases.filter((r) => !r?.prerelease && matchesDesktopTarget(r));
    const pool = stable.length > 0 ? stable : releases.filter(matchesDesktopTarget);
    if (pool.length === 0) return null;
    return pool.reduce((best, cur) =>
      compareSemver(String(cur?.tag_name || ''), String(best?.tag_name || '')) > 0 ? cur : best
    );
  };
  const release =
    isDesktop && Array.isArray(rawPayload)
      ? pickBestDesktopRelease(rawPayload)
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
  const directUrl = isDirectManifestUrl(repo);
  if (target !== 'android' && !directUrl) {
    return null;
  }
  const manifestUrl = directUrl
    ? repo
    : `https://github.com/${repo}/releases/latest/download/update-manifest.json`;
  const timeout = createTimeoutSignal(6000);
  try {
    const res = await fetch(manifestUrl, {
      headers: { Accept: 'application/json' },
      cache: 'no-store',
      signal: timeout.signal,
    });
    if (!res.ok) return null;
    const m: any = await res.json();
    const latestVersion = String(m?.versionName || '')
      .replace(/^(win|mac|macos|android|ios)-/i, '')
      .replace(/^v/i, '')
      .trim();
    if (!latestVersion) return null;
    const tagName = String(m?.tagName || `v${latestVersion}`);
    const parsedSize = Number(m?.sizeBytes || 0);
    return {
      repo,
      currentVersion,
      latestVersion,
      tagName,
      versionCode: typeof m?.versionCode === 'number' ? m.versionCode : null,
      updateAvailable:
        compareSemver(latestVersion, currentVersion) > 0 ||
        compareSemver(tagName, currentVersion) > 0,
      releaseTitle: `FM Music ${tagName}`,
      releaseNotes: String(m?.releaseNotes || '').trim(),
      apkDownloadUrl: String(
        m?.apkUrl ||
          (directUrl
            ? ''
            : `https://github.com/${repo}/releases/latest/download/FM-Music-latest.apk`)
      ) || null,
      releasePageUrl: directUrl ? repo : `https://github.com/${repo}/releases/tag/${tagName}`,
      packagesUrl: directUrl ? repo : `https://github.com/${repo}?tab=packages`,
      sizeBytes: Number.isFinite(parsedSize) && parsedSize > 0 ? parsedSize : 0,
      publishedAt: String(m?.publishedAt || ''),
      mandatory: Boolean(m?.mandatory),
    };
  } catch {
    return null;
  } finally {
    timeout.cleanup();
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

  const timeout = createTimeoutSignal(8000);
  try {
    const response = await fetch(apiUrl(`/api/app-update?${params.toString()}`), {
      cache: 'no-store',
      signal: timeout.signal,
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
    if (isDirectManifestUrl(repo)) {
      throw new Error('Unable to reach custom update manifest.');
    }
    const directResult = await fetchGithubReleaseDirect(repo, currentVersion);
    markAutoUpdateChecked();
    return directResult;
  } finally {
    timeout.cleanup();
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

let windowsInstallInFlight = false;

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

  if (windowsInstallInFlight) {
    throw new Error('An update installation is already in progress.');
  }
  windowsInstallInFlight = true;

  onProgress?.({ phase: 'downloading', percent: 2, downloadedBytes: 0, totalBytes: 0 });
  let pollInFlight = false;
  const poller = setInterval(async () => {
    if (pollInFlight) return;
    pollInFlight = true;
    const pollTimeout = createTimeoutSignal(2000);
    try {
      const sr = await fetch(apiUrl('/api/app/install-windows-update/status'), {
        cache: 'no-store',
        signal: pollTimeout.signal,
      });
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
    } finally {
      pollTimeout.cleanup();
      pollInFlight = false;
    }
  }, 260);

  const installTimeout = createTimeoutSignal(180_000);
  try {
    const res = await fetch(apiUrl('/api/app/install-windows-update'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ downloadUrl, version }),
      signal: installTimeout.signal,
    });
    const data = await res.json().catch(() => null);
    if (!res.ok || !data?.ready || !data?.installerPath) {
      throw new Error(data?.error || `Update download failed (HTTP ${res.status})`);
    }
    clearInterval(poller);
    onProgress?.({
      phase: 'installing',
      percent: 100,
      downloadedBytes: Number(data.sizeBytes || 0),
      totalBytes: Number(data.sizeBytes || 0),
    });
    if (typeof window !== 'undefined' && typeof window.dispatchEvent === 'function') {
      try {
        window.dispatchEvent(new CustomEvent('fm:before-update-restart'));
      } catch {}
    }
    const launched = await desktop.runInstaller(String(data.installerPath));
    if (launched === false) {
      throw new Error('Unable to launch Windows update installer.');
    }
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
    installTimeout.cleanup();
    clearInterval(poller);
    windowsInstallInFlight = false;
  }
}
