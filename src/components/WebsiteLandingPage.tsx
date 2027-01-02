import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowRight,
  Calendar,
  Check,
  ChevronRight,
  Compass,
  Copy,
  Download,
  ExternalLink,
  HardDrive,
  Laptop,
  MessageSquareText,
  Monitor,
  Play,
  Radio,
  ShieldCheck,
  Sliders,
  Smartphone,
  Tag,
  Terminal,
  Wifi,
} from 'lucide-react';
import {
  apiUrl,
  detectVisitorPlatform,
  getBasePathPrefix,
  isWebPlayerAllowedForDevice,
  publicAssetUrl,
  type VisitorPlatform,
} from '../services/apiBase';
import {
  CURRENT_APP_VERSION,
  formatApkSize,
  OFFICIAL_GITHUB_REPO,
} from '../services/appUpdateService';

export type { VisitorPlatform };

interface ReleaseCatalogPayload {
  repo: string;
  tagName: string;
  version: string;
  publishedAt: string;
  releasePageUrl: string;
  platforms: {
    android: { url: string; fileName: string; sizeBytes: number };
    windows: { url: string; fileName: string; sizeBytes: number };
    macArm64: { dmgUrl: string; zipUrl: string; dmgFileName: string; sizeBytes: number };
    macX64: { dmgUrl: string; zipUrl: string; dmgFileName: string; sizeBytes: number };
    ios: { url: string; fileName: string; sizeBytes: number };
  };
}

export interface WebsiteLandingPageProps {
  isDesktopShell?: boolean;
  isInstalledPwa?: boolean;
  hasNativeInstallPrompt?: boolean;
  onTriggerInstallShortcut: () => void;
  onEnterPlayer: () => void;
}

const DEFAULT_RELEASE_PAGE = `https://github.com/${OFFICIAL_GITHUB_REPO}/releases/latest`;
const DEFAULT_RELEASE_DOWNLOAD = `https://github.com/${OFFICIAL_GITHUB_REPO}/releases/latest/download`;

const FALLBACK_CATALOG: ReleaseCatalogPayload = {
  repo: OFFICIAL_GITHUB_REPO,
  tagName: `v${CURRENT_APP_VERSION}`,
  version: CURRENT_APP_VERSION,
  publishedAt: '',
  releasePageUrl: DEFAULT_RELEASE_PAGE,
  platforms: {
    android: {
      url: `${DEFAULT_RELEASE_DOWNLOAD}/FM-Music-latest.apk`,
      fileName: 'FM-Music-latest.apk',
      sizeBytes: 0,
    },
    windows: {
      url: `${DEFAULT_RELEASE_DOWNLOAD}/FM-Music-Setup-latest.exe`,
      fileName: 'FM-Music-Setup-latest.exe',
      sizeBytes: 0,
    },
    macArm64: {
      dmgUrl: DEFAULT_RELEASE_PAGE,
      zipUrl: DEFAULT_RELEASE_PAGE,
      dmgFileName: 'FM-Music-macOS-arm64.dmg',
      sizeBytes: 0,
    },
    macX64: {
      dmgUrl: DEFAULT_RELEASE_PAGE,
      zipUrl: DEFAULT_RELEASE_PAGE,
      dmgFileName: 'FM-Music-macOS-x64.dmg',
      sizeBytes: 0,
    },
    ios: {
      url: `${DEFAULT_RELEASE_DOWNLOAD}/FM-Music-iOS-latest.ipa`,
      fileName: 'FM-Music-iOS-latest.ipa',
      sizeBytes: 0,
    },
  },
};

interface ReleaseHighlight {
  title: string;
  detail: string;
}

const FALLBACK_RELEASE_HIGHLIGHTS: readonly ReleaseHighlight[] = [
  {
    title: 'Soft Themes',
    detail: 'Refined Soft Charcoal and muted translucent surfaces tuned for comfortable long listening sessions.',
  },
  {
    title: 'Connected Track Menu',
    detail: 'Streamlined overflow menu linking queue controls, instant radio, artist and album navigation, and library actions.',
  },
  {
    title: 'Shimmer Lyrics & Auto scroll',
    detail: 'Smooth shimmer line highlighting paired with responsive `Auto scroll` that follows playback timing.',
  },
  {
    title: 'Scalloped Buffering Spinner',
    detail: 'Subtle scalloped loading indicator for cleaner feedback while resolving streams and seeking.',
  },
  {
    title: 'Lyrics Editor',
    detail: 'Paste, edit, fine-tune timestamps, and save custom synced lyrics right inside the player.',
  },
  {
    title: 'Transition Editor',
    detail: 'Customize crossfade behavior and smooth song-to-song transitions to match your listening flow.',
  },
  {
    title: 'Home Screen Widgets',
    detail: 'Glanceable Android home screen widgets featuring album art and instant playback controls.',
  },
  {
    title: 'Full JSON Backup',
    detail: 'Export and restore playlists, likes, listening history, EQ profiles, and settings as one portable file.',
  },
];

function stripInlineMarkdown(text: string): string {
  return text
    .replace(/\[([^\]]+)\]\((https?:\/\/[^)]+)\)/g, '$1')
    .replace(/\*\*([^*]+)\*\*/g, '$1')
    .replace(/__([^_]+)__/g, '$1')
    .replace(/(^|\s)\*([^*]+)\*(?=\s|$|[.,;:!?])/g, '$1$2')
    .replace(/^#+\s+/, '')
    .trim();
}

function parseReleaseHighlights(rawBody: string): ReleaseHighlight[] {
  if (!rawBody || !rawBody.trim()) return [];
  const lines = rawBody.split(/\r?\n/);
  const bulletCandidates: string[] = [];
  const proseCandidates: string[] = [];
  const seen = new Set<string>();

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line) continue;
    if (/^(?:---+|\*\*\*+|<!--|```|\|)/.test(line)) continue;
    if (/^#{1,6}\s*(downloads?|assets?|checksums?|sha-?256|full changelog|install(?:ation)?|verification)\b/i.test(line)) {
      continue;
    }
    if (/^#{1,6}\s/.test(line)) continue;
    if (/^(sha-?256|checksum|full changelog:|https?:\/\/\S+$)/i.test(line)) continue;
    if (/\.(apk|exe|dmg|ipa|zip)\b.*(mb|kb|bytes|sha)/i.test(line)) continue;

    const bulletMatch = line.match(/^(?:[-*•+]|\d+\.)\s+(.+)$/);
    if (bulletMatch) {
      const cleaned = stripInlineMarkdown(bulletMatch[1]);
      if (cleaned.length >= 6 && !/^https?:\/\//i.test(cleaned)) {
        const key = cleaned.toLowerCase();
        if (!seen.has(key)) {
          seen.add(key);
          bulletCandidates.push(cleaned);
        }
      }
      continue;
    }

    const cleaned = stripInlineMarkdown(line);
    if (cleaned.length >= 16 && !/^https?:\/\//i.test(cleaned)) {
      const key = cleaned.toLowerCase();
      if (!seen.has(key)) {
        seen.add(key);
        proseCandidates.push(cleaned);
      }
    }
  }

  const chosen = bulletCandidates.length > 0 ? bulletCandidates : proseCandidates;
  return chosen.slice(0, 8).map((entry) => {
    const splitMatch = entry.match(/^([^:—–]{2,42}?)\s*[:—–]\s+(.+)$/);
    if (splitMatch) {
      return {
        title: splitMatch[1].trim(),
        detail: splitMatch[2].trim(),
      };
    }
    return {
      title: '',
      detail: entry,
    };
  });
}

function renderInlineCodeText(text: string): React.ReactNode {
  const parts = text.split(/(`[^`]+`)/g);
  if (parts.length === 1) return text;
  return parts.map((part, idx) => {
    if (part.startsWith('`') && part.endsWith('`') && part.length > 2) {
      return (
        <code
          key={idx}
          className="rounded border border-white/10 bg-[#18181D] px-1.5 py-0.5 font-mono text-[11px] text-[#E4E4E7]"
        >
          {part.slice(1, -1)}
        </code>
      );
    }
    return <React.Fragment key={idx}>{part}</React.Fragment>;
  });
}

const CAPABILITIES = [
  {
    icon: Sliders,
    title: 'Cross-Platform Audio Engine',
    detail:
      '3-band WebAudio equalizer, volume normalization, configurable crossfade, and background playback across Android, Windows, Mac, and iPhone.',
  },
  {
    icon: MessageSquareText,
    title: 'Synced Lyrics & Word Timing',
    detail:
      'Live LRCLIB synced lyrics with selectable typography, alignment, sync offset controls, and dedicated full-screen lyrics view kept closed until you ask for it.',
  },
  {
    icon: Compass,
    title: 'On Repeat & Resume Memory',
    detail:
      'Speed Dial shortcuts, On Repeat and Forgotten Favorites smart shelves, and automatic playback position resume for mixes and long sessions.',
  },
  {
    icon: Radio,
    title: 'Regional Charts & Radio Tuner',
    detail:
      'Browse regional trending feeds, genre hubs, mood radio presets, and multi-seed instant radio queues built from your current track.',
  },
  {
    icon: Wifi,
    title: 'Wi-Fi Queue Handoff',
    detail:
      'Move an active listening session between phone and computer on your local network without signing into third-party cloud accounts.',
  },
  {
    icon: HardDrive,
    title: 'Offline Downloads & Local Backup',
    detail:
      'Save tracks locally for offline playback and export or restore your playlists, likes, settings, and EQ presets as portable JSON backups.',
  },
] as const;

async function copyTextSafe(text: string): Promise<boolean> {
  try {
    if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fall through to execCommand fallback
  }
  if (typeof document === 'undefined') return false;
  try {
    const el = document.createElement('textarea');
    el.value = text;
    el.setAttribute('readonly', '');
    el.style.position = 'fixed';
    el.style.opacity = '0';
    document.body.appendChild(el);
    el.select();
    const ok = document.execCommand('copy');
    document.body.removeChild(el);
    return ok;
  } catch {
    return false;
  }
}

export const WebsiteLandingPage: React.FC<WebsiteLandingPageProps> = ({
  isDesktopShell = false,
  isInstalledPwa = false,
  hasNativeInstallPrompt = false,
  onTriggerInstallShortcut,
  onEnterPlayer,
}) => {
  const [catalog, setCatalog] = useState<ReleaseCatalogPayload>(FALLBACK_CATALOG);
  const [catalogLoaded, setCatalogLoaded] = useState(false);
  const [releaseBody, setReleaseBody] = useState('');
  const [hasLiveReleaseNotes, setHasLiveReleaseNotes] = useState(false);
  const [macArch, setMacArch] = useState<'arm64' | 'x64'>('arm64');
  const [macGuideTab, setMacGuideTab] = useState<'shortcut' | 'dmg'>('shortcut');
  const [iosGuideTab, setIosGuideTab] = useState<'shortcut' | 'ipa'>('shortcut');
  const [copiedLink, setCopiedLink] = useState(false);
  const [copiedGatekeeperCmd, setCopiedGatekeeperCmd] = useState(false);
  const linkTimerRef = useRef<number | null>(null);
  const gatekeeperTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (linkTimerRef.current !== null) window.clearTimeout(linkTimerRef.current);
      if (gatekeeperTimerRef.current !== null) window.clearTimeout(gatekeeperTimerRef.current);
    };
  }, []);

  const detectedPlatform = useMemo(() => detectVisitorPlatform(), []);
  const canUseWebPlayer = useMemo(
    () => isDesktopShell || isWebPlayerAllowedForDevice(),
    [isDesktopShell]
  );

  useEffect(() => {
    let active = true;
    const controller = new AbortController();

    const applyReleaseNotesBody = (rawBody: unknown) => {
      if (!active || typeof rawBody !== 'string' || !rawBody.trim()) return;
      setReleaseBody(rawBody);
      setHasLiveReleaseNotes(true);
    };

    const fetchLatestReleaseNotes = async (repoName: string) => {
      try {
        const ghRes = await fetch(
          `https://api.github.com/repos/${repoName}/releases/latest`,
          { signal: controller.signal }
        );
        if (!ghRes.ok) return;
        const latestRel: any = await ghRes.json();
        if (!active || !latestRel) return;
        applyReleaseNotesBody(latestRel.body);
        setCatalog((prev) => ({
          ...prev,
          tagName: String(latestRel.tag_name || prev.tagName),
          version:
            String(latestRel.tag_name || '')
              .replace(/^(win|mac|macos|android|ios)-/i, '')
              .replace(/^v/i, '')
              .trim() || prev.version,
          publishedAt: prev.publishedAt || String(latestRel.published_at || ''),
          releasePageUrl: String(latestRel.html_url || prev.releasePageUrl),
        }));
      } catch {
        // Fallback highlights remain displayed
      }
    };

    const applyGithubReleaseFallback = async () => {
      try {
        const ghRes = await fetch(
          `https://api.github.com/repos/${OFFICIAL_GITHUB_REPO}/releases/latest`,
          { signal: controller.signal }
        );
        const latestRel: any = ghRes.ok ? await ghRes.json() : null;
        if (latestRel?.body) {
          applyReleaseNotesBody(latestRel.body);
        }

        let allReleases: any[] = latestRel ? [latestRel] : [];
        const hasAsset = (rel: any, pred: (name: string) => boolean) =>
          Array.isArray(rel?.assets) &&
          rel.assets.some((a: any) => typeof a?.name === 'string' && pred(a.name.toLowerCase()));

        const needsPerPlatformLookup =
          !latestRel ||
          !hasAsset(latestRel, (n) => n.endsWith('.exe')) ||
          !hasAsset(latestRel, (n) => n.endsWith('.dmg')) ||
          !hasAsset(latestRel, (n) => n.endsWith('.ipa'));

        if (needsPerPlatformLookup) {
          const listRes = await fetch(
            `https://api.github.com/repos/${OFFICIAL_GITHUB_REPO}/releases?per_page=15`,
            { signal: controller.signal }
          ).catch(() => null);
          if (listRes?.ok) {
            const listJson = await listRes.json().catch(() => null);
            if (Array.isArray(listJson)) {
              const nonDraft = listJson.filter((r: any) => r && !r.draft);
              if (nonDraft.length > 0) {
                allReleases = latestRel
                  ? [latestRel, ...nonDraft.filter((r: any) => r?.id !== latestRel?.id)]
                  : nonDraft;
              }
            }
          }
        }

        if (allReleases.length === 0) return;

        const findAcross = (pred: (name: string) => boolean) => {
          for (const rel of allReleases) {
            const assets: Array<{ name?: string; browser_download_url?: string; size?: number }> =
              Array.isArray(rel?.assets) ? rel.assets : [];
            const hit = assets.find((a) => typeof a.name === 'string' && pred(a.name.toLowerCase()));
            if (hit) return { asset: hit, rel };
          }
          return null;
        };

        const primaryRel = latestRel || allReleases[0];
        const tag = String(primaryRel?.tag_name || '');
        const ver = tag.replace(/^(win|mac|macos|android|ios)-/i, '').replace(/^v/i, '').trim();

        const apkHit =
          findAcross((n) => n === 'fm-music-latest.apk') || findAcross((n) => n.endsWith('.apk'));
        const winHit =
          findAcross((n) => n === 'fm-music-setup-latest.exe') ||
          findAcross((n) => n.includes('setup') && n.endsWith('.exe')) ||
          findAcross((n) => n.endsWith('.exe'));
        const macArmDmgHit = findAcross((n) => n.includes('arm64') && n.endsWith('.dmg'));
        const macArmZipHit = findAcross((n) => n.includes('arm64') && n.endsWith('.zip'));
        const macX64DmgHit = findAcross((n) => n.includes('x64') && n.endsWith('.dmg'));
        const macX64ZipHit = findAcross((n) => n.includes('x64') && n.endsWith('.zip'));
        const anyMacDmgHit = macArmDmgHit || macX64DmgHit || findAcross((n) => n.endsWith('.dmg'));
        const ipaHit =
          findAcross((n) => n === 'fm-music-ios-latest.ipa') || findAcross((n) => n.endsWith('.ipa'));

        if (!active) return;
        setCatalog((prev) => ({
          repo: OFFICIAL_GITHUB_REPO,
          tagName: tag || prev.tagName,
          version: ver || prev.version,
          publishedAt: String(primaryRel?.published_at || prev.publishedAt),
          releasePageUrl: String(primaryRel?.html_url || prev.releasePageUrl),
          platforms: {
            android: {
              url: apkHit?.asset.browser_download_url || prev.platforms.android.url,
              fileName: apkHit?.asset.name || prev.platforms.android.fileName,
              sizeBytes: Number(apkHit?.asset.size || prev.platforms.android.sizeBytes),
            },
            windows: {
              url: winHit?.asset.browser_download_url || prev.platforms.windows.url,
              fileName: winHit?.asset.name || prev.platforms.windows.fileName,
              sizeBytes: Number(winHit?.asset.size || prev.platforms.windows.sizeBytes),
            },
            macArm64: {
              dmgUrl:
                macArmDmgHit?.asset.browser_download_url ||
                anyMacDmgHit?.asset.browser_download_url ||
                String(macArmDmgHit?.rel?.html_url || primaryRel?.html_url || prev.platforms.macArm64.dmgUrl),
              zipUrl:
                macArmZipHit?.asset.browser_download_url ||
                macArmDmgHit?.asset.browser_download_url ||
                String(macArmDmgHit?.rel?.html_url || primaryRel?.html_url || prev.platforms.macArm64.zipUrl),
              dmgFileName: macArmDmgHit?.asset.name || prev.platforms.macArm64.dmgFileName,
              sizeBytes: Number(
                macArmDmgHit?.asset.size || macArmZipHit?.asset.size || prev.platforms.macArm64.sizeBytes
              ),
            },
            macX64: {
              dmgUrl:
                macX64DmgHit?.asset.browser_download_url ||
                anyMacDmgHit?.asset.browser_download_url ||
                String(macX64DmgHit?.rel?.html_url || primaryRel?.html_url || prev.platforms.macX64.dmgUrl),
              zipUrl:
                macX64ZipHit?.asset.browser_download_url ||
                macX64DmgHit?.asset.browser_download_url ||
                String(macX64DmgHit?.rel?.html_url || primaryRel?.html_url || prev.platforms.macX64.zipUrl),
              dmgFileName: macX64DmgHit?.asset.name || prev.platforms.macX64.dmgFileName,
              sizeBytes: Number(
                macX64DmgHit?.asset.size || macX64ZipHit?.asset.size || prev.platforms.macX64.sizeBytes
              ),
            },
            ios: {
              url: ipaHit?.asset.browser_download_url || prev.platforms.ios.url,
              fileName: ipaHit?.asset.name || prev.platforms.ios.fileName,
              sizeBytes: Number(ipaHit?.asset.size || prev.platforms.ios.sizeBytes),
            },
          },
        }));
        setCatalogLoaded(true);
      } catch {
        // Static latest URLs remain valid
      }
    };

    fetch(apiUrl('/api/releases/catalog'), { signal: controller.signal })
      .then(async (res) => {
        if (!res.ok) return null;
        return (await res.json()) as Partial<ReleaseCatalogPayload>;
      })
      .then((data) => {
        if (!active) return;
        if (!data || !data.platforms) {
          applyGithubReleaseFallback();
          return;
        }
        setCatalog((prev) => ({
          repo: data.repo || prev.repo,
          tagName: data.tagName || prev.tagName,
          version: data.version || prev.version,
          publishedAt: data.publishedAt || prev.publishedAt,
          releasePageUrl: data.releasePageUrl || prev.releasePageUrl,
          platforms: {
            android: { ...prev.platforms.android, ...data.platforms?.android },
            windows: { ...prev.platforms.windows, ...data.platforms?.windows },
            macArm64: { ...prev.platforms.macArm64, ...data.platforms?.macArm64 },
            macX64: { ...prev.platforms.macX64, ...data.platforms?.macX64 },
            ios: { ...prev.platforms.ios, ...data.platforms?.ios },
          },
        }));
        setCatalogLoaded(true);
        void fetchLatestReleaseNotes(data.repo || OFFICIAL_GITHUB_REPO);
      })
      .catch(() => {
        applyGithubReleaseFallback();
      });

    return () => {
      active = false;
      controller.abort();
    };
  }, []);

  const handleCopyShareLink = async () => {
    const basePrefix = getBasePathPrefix();
    const normalizedPath = basePrefix ? `${basePrefix}/` : '/';
    const shareUrl =
      typeof window !== 'undefined'
        ? `${window.location.origin}${normalizedPath}`
        : normalizedPath;
    if (await copyTextSafe(shareUrl)) {
      setCopiedLink(true);
      if (linkTimerRef.current !== null) window.clearTimeout(linkTimerRef.current);
      linkTimerRef.current = window.setTimeout(() => setCopiedLink(false), 2200);
    }
  };

  const handleCopyGatekeeperCommand = async () => {
    if (await copyTextSafe('xattr -cr "/Applications/FM Music.app"')) {
      setCopiedGatekeeperCmd(true);
      if (gatekeeperTimerRef.current !== null) window.clearTimeout(gatekeeperTimerRef.current);
      gatekeeperTimerRef.current = window.setTimeout(() => setCopiedGatekeeperCmd(false), 2200);
    }
  };

  const selectedMacAsset = macArch === 'arm64' ? catalog.platforms.macArm64 : catalog.platforms.macX64;

  const parsedReleaseHighlights = useMemo(
    () => parseReleaseHighlights(releaseBody),
    [releaseBody]
  );
  const displayHighlights =
    parsedReleaseHighlights.length > 0 ? parsedReleaseHighlights : FALLBACK_RELEASE_HIGHLIGHTS;
  const usingLiveHighlights = hasLiveReleaseNotes && parsedReleaseHighlights.length > 0;

  const formattedReleaseDate = useMemo(() => {
    if (!catalog.publishedAt) return '';
    const d = new Date(catalog.publishedAt);
    if (Number.isNaN(d.getTime())) return '';
    return d.toLocaleDateString(undefined, {
      month: 'short',
      day: 'numeric',
      year: 'numeric',
    });
  }, [catalog.publishedAt]);

  const formatSizeLabel = (sizeBytes: number): string => {
    if (!sizeBytes || sizeBytes <= 0) return 'Latest build';
    return formatApkSize(sizeBytes);
  };

  return (
    <div className="min-h-screen w-full overflow-x-hidden bg-[#070709] text-[#F5F5F7] selection:bg-white/20 selection:text-white">
      {/* Top Navigation */}
      <header className="sticky top-0 z-40 border-b border-white/[0.08] bg-[#070709]/90 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between gap-4 px-5 py-3.5 sm:px-8">
          <div className="flex items-center gap-3">
            <img
              src={publicAssetUrl('icon-192.png')}
              alt="FM Music"
              className="h-8 w-8 rounded-lg border border-white/10 object-cover"
            />
            <div className="flex items-baseline gap-2.5">
              <span className="text-[15px] font-semibold tracking-tight text-[#F5F5F7]">
                FM Music
              </span>
              <span className="hidden text-xs font-medium tabular-nums text-[#8E8E98] sm:inline">
                {catalog.tagName}
              </span>
            </div>
          </div>

          <nav className="hidden items-center gap-6 text-sm text-[#A1A1AA] md:flex">
            <a href="#downloads" className="transition-colors hover:text-[#F5F5F7]">
              Downloads
            </a>
            <a href="#whats-new" className="transition-colors hover:text-[#F5F5F7]">
              What&apos;s New
            </a>
            <a href="#guides" className="transition-colors hover:text-[#F5F5F7]">
              Mac &amp; iPhone Setup
            </a>
            <a href="#features" className="transition-colors hover:text-[#F5F5F7]">
              Capabilities
            </a>
          </nav>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={handleCopyShareLink}
              className="inline-flex items-center gap-1.5 rounded-lg border border-white/10 bg-[#111114] px-3 py-2 text-xs font-medium text-[#D4D4D8] transition-colors hover:border-white/20 hover:text-white cursor-pointer whitespace-nowrap"
            >
              {copiedLink ? (
                <>
                  <Check className="h-3.5 w-3.5 text-emerald-400" />
                  <span>Copied Link</span>
                </>
              ) : (
                <>
                  <Copy className="h-3.5 w-3.5 text-[#8E8E98]" />
                  <span className="hidden sm:inline">Copy Site Link</span>
                  <span className="sm:hidden">Share</span>
                </>
              )}
            </button>

            {canUseWebPlayer ? (
              <button
                type="button"
                onClick={onEnterPlayer}
                className="inline-flex items-center gap-1.5 rounded-lg bg-[#F5F5F7] px-3.5 py-2 text-xs font-semibold text-[#070709] transition-colors hover:bg-white cursor-pointer whitespace-nowrap"
              >
                <Play className="h-3.5 w-3.5 fill-current" />
                <span>{isDesktopShell ? 'Back to Player' : 'Open Web Player'}</span>
              </button>
            ) : detectedPlatform === 'android' ? (
              <a
                href={catalog.platforms.android.url}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-1.5 rounded-lg bg-[#F5F5F7] px-3.5 py-2 text-xs font-semibold text-[#070709] transition-colors hover:bg-white whitespace-nowrap"
              >
                <Download className="h-3.5 w-3.5" />
                <span>Download APK</span>
              </a>
            ) : detectedPlatform === 'windows' ? (
              <a
                href={catalog.platforms.windows.url}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-1.5 rounded-lg bg-[#F5F5F7] px-3.5 py-2 text-xs font-semibold text-[#070709] transition-colors hover:bg-white whitespace-nowrap"
              >
                <Download className="h-3.5 w-3.5" />
                <span>Download Windows App</span>
              </a>
            ) : (
              <a
                href="#downloads"
                className="inline-flex items-center gap-1.5 rounded-lg bg-[#F5F5F7] px-3.5 py-2 text-xs font-semibold text-[#070709] transition-colors hover:bg-white whitespace-nowrap"
              >
                <Download className="h-3.5 w-3.5" />
                <span>Get FM Music</span>
              </a>
            )}
          </div>
        </div>
      </header>

      <main>
        {/* Asymmetric Hero Section */}
        <section className="mx-auto max-w-6xl px-5 pb-16 pt-12 sm:px-8 sm:pt-16 lg:pb-24 lg:pt-20">
          <div className="grid grid-cols-1 items-center gap-12 lg:grid-cols-12">
            {/* Left Copy & Actions */}
            <div className="lg:col-span-6">
              <div className="mb-5 inline-flex flex-wrap items-center gap-2 rounded-full border border-white/10 bg-[#111114] px-3 py-1 text-xs text-[#A1A1AA]">
                <span className="font-medium tabular-nums text-[#F5F5F7]">
                  Release {catalog.tagName}
                </span>
                <span className="text-white/20">/</span>
                <span>Android, Windows, Mac &amp; iPhone</span>
                {catalogLoaded && catalog.publishedAt && !Number.isNaN(new Date(catalog.publishedAt).getTime()) && (
                  <>
                    <span className="text-white/20">/</span>
                    <span className="tabular-nums text-[#8E8E98]">
                      {new Date(catalog.publishedAt).toLocaleDateString(undefined, {
                        month: 'short',
                        day: 'numeric',
                      })}
                    </span>
                  </>
                )}
              </div>

              <h1 className="text-3xl font-semibold tracking-tight text-[#F5F5F7] sm:text-5xl sm:leading-[1.08]">
                Listen across every device, keep your library local
              </h1>

              <p className="mt-5 max-w-xl text-base leading-relaxed text-[#A1A1AA]">
                Install the native app on Android and Windows, or stream on Mac and iPhone via
                Safari with Home Screen and Dock shortcuts—ad-free audio, synced lyrics, 3-band EQ,
                and portable JSON backups.
              </p>

              {!canUseWebPlayer && (
                <div className="mt-5 rounded-xl border border-white/12 bg-[#111114] px-4 py-3 text-xs leading-relaxed text-[#D4D4D8]">
                  <span className="font-semibold text-[#F5F5F7]">
                    {detectedPlatform === 'android'
                      ? 'Android Phone Detected — Native App Required: '
                      : detectedPlatform === 'windows'
                      ? 'Windows PC Detected — Native Desktop App Recommended: '
                      : 'App Download Portal: '}
                  </span>
                  <span className="text-[#A1A1AA]">
                    {detectedPlatform === 'android'
                      ? 'Browser web playback is disabled on phones. Download and install the Android APK below for ad-free playback, lock-screen controls, and offline storage.'
                      : 'The Web Player service is reserved for Mac & iPhone/iPad users. Download the native installer for your device below.'}
                  </span>
                </div>
              )}

              <div className="mt-7 flex flex-wrap items-center gap-3">
                {canUseWebPlayer ? (
                  <>
                    <button
                      type="button"
                      onClick={onEnterPlayer}
                      className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-5 py-3 text-sm font-semibold text-[#070709] transition-colors hover:bg-white cursor-pointer"
                    >
                      <Play className="h-4 w-4 fill-current" />
                      <span>{isDesktopShell ? 'Return to Music Player' : 'Open Web Player'}</span>
                    </button>

                    <a
                      href="#downloads"
                      className="inline-flex items-center gap-2 rounded-xl border border-white/12 bg-[#111114] px-5 py-3 text-sm font-medium text-[#F5F5F7] transition-colors hover:border-white/25 hover:bg-[#17171C]"
                    >
                      <Download className="h-4 w-4 text-[#A1A1AA]" />
                      <span>All Device Downloads</span>
                    </a>

                    {!isDesktopShell && (
                      <button
                        type="button"
                        onClick={onTriggerInstallShortcut}
                        className="inline-flex items-center gap-1.5 px-2 py-2 text-sm font-medium text-[#A1A1AA] transition-colors hover:text-[#F5F5F7] cursor-pointer"
                      >
                        <span>
                          {isInstalledPwa
                            ? 'Shortcut installed'
                            : hasNativeInstallPrompt
                            ? 'Install browser app'
                            : 'Mac / iPhone shortcut guide'}
                        </span>
                        <ChevronRight className="h-4 w-4" />
                      </button>
                    )}
                  </>
                ) : detectedPlatform === 'android' ? (
                  <>
                    <a
                      href={catalog.platforms.android.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-5 py-3 text-sm font-semibold text-[#070709] transition-colors hover:bg-white"
                    >
                      <Download className="h-4 w-4" />
                      <span>Download Android APK</span>
                    </a>
                    <a
                      href="#downloads"
                      className="inline-flex items-center gap-2 rounded-xl border border-white/12 bg-[#111114] px-5 py-3 text-sm font-medium text-[#F5F5F7] transition-colors hover:border-white/25 hover:bg-[#17171C]"
                    >
                      <span>Install Instructions</span>
                    </a>
                  </>
                ) : detectedPlatform === 'windows' ? (
                  <>
                    <a
                      href={catalog.platforms.windows.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-5 py-3 text-sm font-semibold text-[#070709] transition-colors hover:bg-white"
                    >
                      <Download className="h-4 w-4" />
                      <span>Download Windows Setup (.exe)</span>
                    </a>
                    <a
                      href="#downloads"
                      className="inline-flex items-center gap-2 rounded-xl border border-white/12 bg-[#111114] px-5 py-3 text-sm font-medium text-[#F5F5F7] transition-colors hover:border-white/25 hover:bg-[#17171C]"
                    >
                      <span>All Platforms</span>
                    </a>
                  </>
                ) : (
                  <a
                    href="#downloads"
                    className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-5 py-3 text-sm font-semibold text-[#070709] transition-colors hover:bg-white"
                  >
                    <Download className="h-4 w-4" />
                    <span>Download Native Apps</span>
                  </a>
                )}
              </div>

              <div className="mt-8 grid grid-cols-3 gap-3 sm:gap-4 border-t border-white/[0.08] pt-6">
                <div>
                  <div className="text-base sm:text-lg font-semibold tabular-nums text-[#F5F5F7]">4 Platforms</div>
                  <div className="mt-0.5 text-xs text-[#8E8E98]">Android, Win, Mac, iOS</div>
                </div>
                <div>
                  <div className="text-base sm:text-lg font-semibold tabular-nums text-[#F5F5F7]">3-Band EQ</div>
                  <div className="mt-0.5 text-xs text-[#8E8E98]">Normalize, Crossfade</div>
                </div>
                <div>
                  <div className="text-base sm:text-lg font-semibold tabular-nums text-[#F5F5F7]">Zero Lock-In</div>
                  <div className="mt-0.5 text-xs text-[#8E8E98]">Local JSON Backup</div>
                </div>
              </div>
            </div>

            {/* Right Realistic Product Surface Preview */}
            <div className="lg:col-span-6">
              <div className="rounded-2xl border border-white/[0.1] bg-[#111114] p-4 shadow-2xl sm:p-5">
                {/* Mock Window Chrome */}
                <div className="mb-4 flex items-center justify-between border-b border-white/[0.06] pb-3">
                  <div className="flex items-center gap-1.5">
                    <span className="h-2.5 w-2.5 rounded-full bg-white/15" />
                    <span className="h-2.5 w-2.5 rounded-full bg-white/15" />
                    <span className="h-2.5 w-2.5 rounded-full bg-white/15" />
                  </div>
                  <span className="text-[11px] font-medium text-[#8E8E98]">
                    FM Music — Studio Player
                  </span>
                  <span className="rounded border border-white/10 px-1.5 py-0.5 text-[10px] font-medium tabular-nums text-[#A1A1AA]">
                    {catalog.tagName}
                  </span>
                </div>

                {/* Speed Dial + Now Playing Split Preview */}
                <div className="grid grid-cols-1 gap-4 sm:grid-cols-12">
                  {/* Vinyl Now Playing Card */}
                  <div className="rounded-xl border border-white/[0.08] bg-[#0B0B0E] p-4 sm:col-span-7">
                    <div className="flex items-center justify-between text-[11px] text-[#8E8E98]">
                      <span>Now Playing</span>
                      <span className="tabular-nums">EQ Flat · Crossfade 4s</span>
                    </div>

                    <div className="mt-4 flex items-center gap-4">
                      <div className="relative flex h-20 w-20 shrink-0 items-center justify-center rounded-full border border-white/15 bg-[#18181D]">
                        <div className="h-7 w-7 rounded-full border border-white/20 bg-[#070709]" />
                      </div>
                      <div className="min-w-0">
                        <div className="truncate text-sm font-semibold text-[#F5F5F7]">
                          Midnight Session
                        </div>
                        <div className="mt-0.5 truncate text-xs text-[#A1A1AA]">
                          Adaptive Mix · 256 kbps Opus
                        </div>
                        <div className="mt-3 flex items-center gap-2">
                          <span className="rounded bg-white/10 px-2 py-0.5 text-[10px] font-medium text-[#F5F5F7]">
                            On Repeat
                          </span>
                          <span className="rounded border border-white/10 px-2 py-0.5 text-[10px] text-[#A1A1AA]">
                            Offline Ready
                          </span>
                        </div>
                      </div>
                    </div>

                    {/* Progress bar */}
                    <div className="mt-5">
                      <div className="h-1.5 w-full overflow-hidden rounded-full bg-white/10">
                        <div className="h-full w-2/3 rounded-full bg-[#F5F5F7]" />
                      </div>
                      <div className="mt-1.5 flex justify-between text-[11px] tabular-nums text-[#8E8E98]">
                        <span>2:14</span>
                        <span>3:28</span>
                      </div>
                    </div>
                  </div>

                  {/* Synced Lyrics + Keyboard Shortcuts Panel */}
                  <div className="flex flex-col justify-between rounded-xl border border-white/[0.08] bg-[#0B0B0E] p-4 sm:col-span-5">
                    <div>
                      <div className="flex items-center justify-between text-[11px] text-[#8E8E98]">
                        <span>LRCLIB Sync</span>
                        <span>Tap Y</span>
                      </div>
                      <div className="mt-3 space-y-2 text-xs leading-relaxed">
                        <p className="text-[#71717A]">Signals across the room tonight</p>
                        <p className="font-medium text-[#F5F5F7]">
                          Holding every frame in time
                        </p>
                        <p className="text-[#71717A]">Fade the noise out down the line</p>
                      </div>
                    </div>

                    <div className="mt-5 border-t border-white/[0.06] pt-3">
                      <div className="text-[11px] font-medium text-[#71717A]">
                        Desktop hotkeys
                      </div>
                      <div className="mt-2 flex flex-wrap gap-1.5 text-[11px] text-[#A1A1AA]">
                        <kbd className="rounded border border-white/12 bg-[#16161B] px-1.5 py-0.5 font-mono text-[10px] text-[#F5F5F7]">
                          Space
                        </kbd>
                        <kbd className="rounded border border-white/12 bg-[#16161B] px-1.5 py-0.5 font-mono text-[10px] text-[#F5F5F7]">
                          N
                        </kbd>
                        <kbd className="rounded border border-white/12 bg-[#16161B] px-1.5 py-0.5 font-mono text-[10px] text-[#F5F5F7]">
                          Y
                        </kbd>
                        <kbd className="rounded border border-white/12 bg-[#16161B] px-1.5 py-0.5 font-mono text-[10px] text-[#F5F5F7]">
                          /
                        </kbd>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* Multi-Platform Downloads & Mac/iPhone Instructions */}
        <section
          id="downloads"
          className="border-t border-white/[0.08] bg-[#0A0A0D] py-16 sm:py-20"
        >
          <div className="mx-auto max-w-6xl px-5 sm:px-8">
            <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-end">
              <div>
                <h2 className="text-2xl font-semibold tracking-tight text-[#F5F5F7] sm:text-3xl">
                  Download FM Music for your device
                </h2>
                <p className="mt-2 max-w-2xl text-sm text-[#A1A1AA]">
                  Native installers for Android and Windows PC, plus both an instant Web App
                  Shortcut (recommended for smooth updates and background Lock Screen controls) and
                  native packages for Mac and iPhone.
                </p>
              </div>
              <a
                href={catalog.releasePageUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex items-center gap-1.5 text-xs font-medium text-[#A1A1AA] transition-colors hover:text-[#F5F5F7]"
              >
                <span>All GitHub releases ({catalog.tagName})</span>
                <ExternalLink className="h-3.5 w-3.5" />
              </a>
            </div>

            <div id="guides" className="mt-10 grid grid-cols-1 gap-5 lg:grid-cols-2">
              {/* 1. ANDROID CARD */}
              <div className="flex flex-col justify-between rounded-2xl border border-white/[0.09] bg-[#111114] p-6">
                <div>
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-center gap-3">
                      <div className="flex h-10 w-10 items-center justify-center rounded-xl border border-white/10 bg-[#18181C]">
                        <Smartphone className="h-5 w-5 text-[#F5F5F7]" />
                      </div>
                      <div>
                        <div className="flex items-center gap-2">
                          <h3 className="text-base font-semibold text-[#F5F5F7]">Android</h3>
                          {detectedPlatform === 'android' && (
                            <span className="rounded bg-white/12 px-2 py-0.5 text-[10px] font-medium text-[#F5F5F7]">
                              Detected
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-[#8E8E98]">
                          Signed APK · Android 8.0 and newer
                        </p>
                      </div>
                    </div>
                    <span className="text-xs font-medium tabular-nums text-[#A1A1AA]">
                      {formatSizeLabel(catalog.platforms.android.sizeBytes)}
                    </span>
                  </div>

                  <ul className="mt-5 space-y-2 text-xs leading-relaxed text-[#A1A1AA]">
                    <li className="flex items-start gap-2">
                      <span className="mt-0.5 font-mono text-[#71717A]">01</span>
                      <span>
                        Download <code className="text-[#D4D4D8]">{catalog.platforms.android.fileName}</code> directly to your phone.
                      </span>
                    </li>
                    <li className="flex items-start gap-2">
                      <span className="mt-0.5 font-mono text-[#71717A]">02</span>
                      <span>
                        Open the downloaded file and allow your browser to install apps from unknown sources if Android prompts you.
                      </span>
                    </li>
                    <li className="flex items-start gap-2">
                      <span className="mt-0.5 font-mono text-[#71717A]">03</span>
                      <span>
                        Includes native audio service, full-screen swipe lyrics, EQ, crossfade, offline cache, and in-app updater.
                      </span>
                    </li>
                  </ul>
                </div>

                <div className="mt-6 flex flex-wrap items-center gap-3 border-t border-white/[0.06] pt-4">
                  <a
                    href={catalog.platforms.android.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-4 py-2.5 text-xs font-semibold text-[#070709] transition-colors hover:bg-white"
                  >
                    <Download className="h-3.5 w-3.5" />
                    <span>Download Android APK</span>
                  </a>
                  <span className="text-xs tabular-nums text-[#71717A]">
                    {catalog.tagName} · Signed
                  </span>
                </div>
              </div>

              {/* 2. WINDOWS PC CARD */}
              <div className="flex flex-col justify-between rounded-2xl border border-white/[0.09] bg-[#111114] p-6">
                <div>
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-center gap-3">
                      <div className="flex h-10 w-10 items-center justify-center rounded-xl border border-white/10 bg-[#18181C]">
                        <Monitor className="h-5 w-5 text-[#F5F5F7]" />
                      </div>
                      <div>
                        <div className="flex items-center gap-2">
                          <h3 className="text-base font-semibold text-[#F5F5F7]">Windows PC</h3>
                          {detectedPlatform === 'windows' && (
                            <span className="rounded bg-white/12 px-2 py-0.5 text-[10px] font-medium text-[#F5F5F7]">
                              Detected
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-[#8E8E98]">
                          Lightweight Setup EXE · Windows 10 &amp; 11 (x64)
                        </p>
                      </div>
                    </div>
                    <span className="text-xs font-medium tabular-nums text-[#A1A1AA]">
                      {formatSizeLabel(catalog.platforms.windows.sizeBytes)}
                    </span>
                  </div>

                  <ul className="mt-5 space-y-2 text-xs leading-relaxed text-[#A1A1AA]">
                    <li className="flex items-start gap-2">
                      <span className="mt-0.5 font-mono text-[#71717A]">01</span>
                      <span>
                        Download <code className="text-[#D4D4D8]">{catalog.platforms.windows.fileName}</code> and run the installer.
                      </span>
                    </li>
                    <li className="flex items-start gap-2">
                      <span className="mt-0.5 font-mono text-[#71717A]">02</span>
                      <span>
                        If Windows SmartScreen shows a warning on first launch, click{' '}
                        <strong className="font-medium text-[#F5F5F7]">More info</strong> then{' '}
                        <strong className="font-medium text-[#F5F5F7]">Run anyway</strong>.
                      </span>
                    </li>
                    <li className="flex items-start gap-2">
                      <span className="mt-0.5 font-mono text-[#71717A]">03</span>
                      <span>
                        Includes local playback engine, media keys, mini-player mode, EQ, and portable local JSON backups.
                      </span>
                    </li>
                  </ul>
                </div>

                <div className="mt-6 flex flex-wrap items-center gap-3 border-t border-white/[0.06] pt-4">
                  <a
                    href={catalog.platforms.windows.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-4 py-2.5 text-xs font-semibold text-[#070709] transition-colors hover:bg-white"
                  >
                    <Download className="h-3.5 w-3.5" />
                    <span>Download Windows Setup</span>
                  </a>
                  <span className="text-xs tabular-nums text-[#71717A]">
                    {catalog.tagName} · Installer
                  </span>
                </div>
              </div>

              {/* 3. MAC CARD (Web Dock Shortcut + Native DMG with Gatekeeper Steps) */}
              <div className="flex flex-col justify-between rounded-2xl border border-white/[0.09] bg-[#111114] p-6">
                <div>
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-center gap-3">
                      <div className="flex h-10 w-10 items-center justify-center rounded-xl border border-white/10 bg-[#18181C]">
                        <Laptop className="h-5 w-5 text-[#F5F5F7]" />
                      </div>
                      <div>
                        <div className="flex items-center gap-2">
                          <h3 className="text-base font-semibold text-[#F5F5F7]">macOS</h3>
                          {detectedPlatform === 'mac' && (
                            <span className="rounded bg-white/12 px-2 py-0.5 text-[10px] font-medium text-[#F5F5F7]">
                              Detected
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-[#8E8E98]">
                          Safari Dock App Shortcut (Recommended) or Universal / Silicon DMG
                        </p>
                      </div>
                    </div>
                  </div>

                  {/* Mode Switcher */}
                  <div className="mt-4 flex flex-wrap sm:inline-flex gap-1 rounded-lg border border-white/10 bg-[#0B0B0E] p-1 text-xs">
                    <button
                      type="button"
                      aria-pressed={macGuideTab === 'shortcut'}
                      onClick={() => setMacGuideTab('shortcut')}
                      className={`rounded-md px-3 py-1.5 font-medium transition-colors cursor-pointer ${
                        macGuideTab === 'shortcut'
                          ? 'bg-white/12 text-[#F5F5F7]'
                          : 'text-[#8E8E98] hover:text-[#D4D4D8]'
                      }`}
                    >
                      1. Dock Shortcut
                    </button>
                    <button
                      type="button"
                      aria-pressed={macGuideTab === 'dmg'}
                      onClick={() => setMacGuideTab('dmg')}
                      className={`rounded-md px-3 py-1.5 font-medium transition-colors cursor-pointer ${
                        macGuideTab === 'dmg'
                          ? 'bg-white/12 text-[#F5F5F7]'
                          : 'text-[#8E8E98] hover:text-[#D4D4D8]'
                      }`}
                    >
                      2. Native DMG
                    </button>
                  </div>

                  {macGuideTab === 'shortcut' ? (
                    <div className="mt-4 space-y-2.5 text-xs leading-relaxed text-[#A1A1AA]">
                      <div className="rounded-xl border border-white/[0.06] bg-[#0B0B0E] p-3.5">
                        <div className="font-medium text-[#F5F5F7]">
                          Why Shortcut works best on Mac:
                        </div>
                        <p className="mt-1 text-[#8E8E98]">
                          No Gatekeeper warnings, stays in your Dock as an isolated app window with
                          Now Playing media keys, and updates automatically.
                        </p>
                      </div>
                      <ol className="space-y-2">
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">01</span>
                          <span>
                            Open the FM Music Web Player in{' '}
                            <strong className="font-medium text-[#F5F5F7]">Safari</strong> (macOS
                            Sonoma 14+ or newer) or Google Chrome.
                          </span>
                        </li>
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">02</span>
                          <span>
                            In Safari, click{' '}
                            <strong className="font-medium text-[#F5F5F7]">
                              File &rarr; Add to Dock&hellip;
                            </strong>{' '}
                            (or the Share button &rarr; Add to Dock). In Chrome, click the Install
                            icon in the address bar.
                          </span>
                        </li>
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">03</span>
                          <span>
                            Launch FM Music anytime from Spotlight or your Mac Dock as a standalone
                            app window.
                          </span>
                        </li>
                      </ol>
                    </div>
                  ) : (
                    <div className="mt-4 space-y-3 text-xs leading-relaxed text-[#A1A1AA]">
                      {/* Silicon vs Intel Toggle */}
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="inline-flex rounded-lg border border-white/10 bg-[#0B0B0E] p-0.5">
                          <button
                            type="button"
                            aria-pressed={macArch === 'arm64'}
                            onClick={() => setMacArch('arm64')}
                            className={`rounded-md px-2.5 py-1 text-[11px] font-medium cursor-pointer ${
                              macArch === 'arm64'
                                ? 'bg-white/12 text-[#F5F5F7]'
                                : 'text-[#8E8E98] hover:text-[#D4D4D8]'
                            }`}
                          >
                            Apple Silicon (M1-M4)
                          </button>
                          <button
                            type="button"
                            aria-pressed={macArch === 'x64'}
                            onClick={() => setMacArch('x64')}
                            className={`rounded-md px-2.5 py-1 text-[11px] font-medium cursor-pointer ${
                              macArch === 'x64' ? 'bg-white/12 text-[#F5F5F7]' : 'text-[#8E8E98] hover:text-[#D4D4D8]'
                            }`}
                          >
                            Intel Mac (x64)
                          </button>
                        </div>
                        <span className="tabular-nums text-[#8E8E98]">
                          {formatSizeLabel(selectedMacAsset.sizeBytes)}
                        </span>
                      </div>

                      <div className="rounded-xl border border-amber-500/20 bg-amber-500/[0.06] p-3">
                        <div className="flex items-center gap-1.5 font-medium text-amber-200">
                          <ShieldCheck className="h-3.5 w-3.5 shrink-0" />
                          <span>Opening an unsigned Mac app (Gatekeeper):</span>
                        </div>
                        <p className="mt-1 text-[11px] text-[#D4D4D8]">
                          Drag <strong>FM Music.app</strong> into Applications, then Control-click
                          the app &rarr; <strong>Open</strong>, or open{' '}
                          <strong>System Settings &rarr; Privacy &amp; Security &rarr; Open Anyway</strong>.
                        </p>
                        <div className="mt-2 flex items-center justify-between gap-2 rounded-lg border border-white/10 bg-[#070709] px-2.5 py-1.5">
                          <code className="flex min-w-0 flex-1 items-center gap-1.5 truncate font-mono text-[11px] text-[#D4D4D8]">
                            <Terminal className="h-3 w-3 shrink-0 text-[#8E8E98]" />
                            <span className="truncate">xattr -cr &quot;/Applications/FM Music.app&quot;</span>
                          </code>
                          <button
                            type="button"
                            onClick={handleCopyGatekeeperCommand}
                            className="shrink-0 text-[11px] font-medium text-[#A1A1AA] hover:text-white cursor-pointer"
                          >
                            {copiedGatekeeperCmd ? 'Copied' : 'Copy'}
                          </button>
                        </div>
                      </div>
                    </div>
                  )}
                </div>

                <div className="mt-6 flex flex-wrap items-center gap-3 border-t border-white/[0.06] pt-4">
                  {macGuideTab === 'shortcut' ? (
                    canUseWebPlayer ? (
                      <>
                        <button
                          type="button"
                          onClick={onEnterPlayer}
                          className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-4 py-2.5 text-xs font-semibold text-[#070709] transition-colors hover:bg-white cursor-pointer"
                        >
                          <Play className="h-3.5 w-3.5 fill-current" />
                          <span>Open Player to Add to Dock</span>
                        </button>
                        {!isDesktopShell && (
                          <button
                            type="button"
                            onClick={onTriggerInstallShortcut}
                            className="inline-flex items-center gap-1.5 rounded-xl border border-white/10 bg-[#18181C] px-3.5 py-2.5 text-xs font-medium text-[#D4D4D8] transition-colors hover:border-white/20 hover:text-white cursor-pointer"
                          >
                            <span>Show Mac Dock Steps</span>
                          </button>
                        )}
                      </>
                    ) : (
                      <span className="inline-flex items-center gap-2 rounded-xl border border-white/10 bg-[#18181C] px-4 py-2.5 text-xs font-medium text-[#8E8E98]">
                        Open this page in Safari on macOS to Add to Dock
                      </span>
                    )
                  ) : (
                    <>
                      <a
                        href={selectedMacAsset.dmgUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-4 py-2.5 text-xs font-semibold text-[#070709] transition-colors hover:bg-white"
                      >
                        <Download className="h-3.5 w-3.5" />
                        <span>
                          Download {macArch === 'arm64' ? 'Silicon DMG' : 'Intel DMG'}
                        </span>
                      </a>
                      <a
                        href={selectedMacAsset.zipUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="inline-flex items-center gap-1.5 rounded-xl border border-white/10 bg-[#18181C] px-3.5 py-2.5 text-xs font-medium text-[#D4D4D8] transition-colors hover:border-white/20 hover:text-white"
                      >
                        <span>ZIP Archive</span>
                      </a>
                    </>
                  )}
                </div>
              </div>

              {/* 4. IPHONE & IPAD CARD (Safari Home Screen Shortcut + Unsigned IPA) */}
              <div className="flex flex-col justify-between rounded-2xl border border-white/[0.09] bg-[#111114] p-6">
                <div>
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-center gap-3">
                      <div className="flex h-10 w-10 items-center justify-center rounded-xl border border-white/10 bg-[#18181C]">
                        <Smartphone className="h-5 w-5 text-[#F5F5F7]" />
                      </div>
                      <div>
                        <div className="flex items-center gap-2">
                          <h3 className="text-base font-semibold text-[#F5F5F7]">
                            iPhone &amp; iPad
                          </h3>
                          {detectedPlatform === 'ios' && (
                            <span className="rounded bg-white/12 px-2 py-0.5 text-[10px] font-medium text-[#F5F5F7]">
                              Detected
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-[#8E8E98]">
                          Safari Home Screen App (Recommended) or Unsigned IPA
                        </p>
                      </div>
                    </div>
                  </div>

                  {/* Mode Switcher */}
                  <div className="mt-4 flex flex-wrap sm:inline-flex gap-1 rounded-lg border border-white/10 bg-[#0B0B0E] p-1 text-xs">
                    <button
                      type="button"
                      aria-pressed={iosGuideTab === 'shortcut'}
                      onClick={() => setIosGuideTab('shortcut')}
                      className={`rounded-md px-3 py-1.5 font-medium transition-colors cursor-pointer ${
                        iosGuideTab === 'shortcut'
                          ? 'bg-white/12 text-[#F5F5F7]'
                          : 'text-[#8E8E98] hover:text-[#D4D4D8]'
                      }`}
                    >
                      1. Home Screen App
                    </button>
                    <button
                      type="button"
                      aria-pressed={iosGuideTab === 'ipa'}
                      onClick={() => setIosGuideTab('ipa')}
                      className={`rounded-md px-3 py-1.5 font-medium transition-colors cursor-pointer ${
                        iosGuideTab === 'ipa'
                          ? 'bg-white/12 text-[#F5F5F7]'
                          : 'text-[#8E8E98] hover:text-[#D4D4D8]'
                      }`}
                    >
                      2. Sideload IPA
                    </button>
                  </div>

                  {iosGuideTab === 'shortcut' ? (
                    <div className="mt-4 space-y-2.5 text-xs leading-relaxed text-[#A1A1AA]">
                      <div className="rounded-xl border border-white/[0.06] bg-[#0B0B0E] p-3.5">
                        <div className="font-medium text-[#F5F5F7]">
                          Runs full-screen with Lock Screen controls:
                        </div>
                        <p className="mt-1 text-[#8E8E98]">
                          No 7-day certificate expiry, no computer required, background audio
                          controls via MediaSession, and instant updates.
                        </p>
                      </div>
                      <ol className="space-y-2">
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">01</span>
                          <span>
                            Tap{' '}
                            <strong className="font-medium text-[#F5F5F7]">Open Web Player</strong>{' '}
                            below using{' '}
                            <strong className="font-medium text-[#F5F5F7]">Safari</strong> on your
                            iPhone or iPad (must be Safari, not Chrome).
                          </span>
                        </li>
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">02</span>
                          <span>
                            Tap the <strong className="font-medium text-[#F5F5F7]">Share</strong>{' '}
                            button at the bottom bar, scroll down, and select{' '}
                            <strong className="font-medium text-[#F5F5F7]">
                              Add to Home Screen
                            </strong>
                            .
                          </span>
                        </li>
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">03</span>
                          <span>
                            Tap <strong className="font-medium text-[#F5F5F7]">Add</strong>, then
                            open FM Music from your Home Screen icon for full-screen app playback.
                          </span>
                        </li>
                      </ol>
                    </div>
                  ) : (
                    <div className="mt-4 space-y-2.5 text-xs leading-relaxed text-[#A1A1AA]">
                      <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                        <span className="font-medium text-[#D4D4D8] truncate min-w-0">
                          {catalog.platforms.ios.fileName}
                        </span>
                        <span className="tabular-nums text-[#8E8E98] shrink-0">
                          {formatSizeLabel(catalog.platforms.ios.sizeBytes)}
                        </span>
                      </div>
                      <ol className="space-y-2">
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">01</span>
                          <span>
                            Download the unsigned <code className="text-[#D4D4D8]">.ipa</code>{' '}
                            package below on your computer or iPhone.
                          </span>
                        </li>
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">02</span>
                          <span>
                            Sign and install it with{' '}
                            <strong className="font-medium text-[#F5F5F7]">SideStore</strong>,{' '}
                            <strong className="font-medium text-[#F5F5F7]">AltStore</strong>, or{' '}
                            <strong className="font-medium text-[#F5F5F7]">Sideloadly</strong> using
                            your Apple ID.
                          </span>
                        </li>
                        <li className="flex items-start gap-2">
                          <span className="mt-0.5 font-mono text-[#71717A]">03</span>
                          <span>
                            Enable Developer Mode and trust your certificate under{' '}
                            <strong className="font-medium text-[#F5F5F7]">
                              Settings &rarr; General &rarr; VPN &amp; Device Management
                            </strong>
                            .
                          </span>
                        </li>
                      </ol>
                    </div>
                  )}
                </div>

                <div className="mt-6 flex flex-wrap items-center gap-3 border-t border-white/[0.06] pt-4">
                  {iosGuideTab === 'shortcut' ? (
                    canUseWebPlayer ? (
                      <>
                        <button
                          type="button"
                          onClick={onEnterPlayer}
                          className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-4 py-2.5 text-xs font-semibold text-[#070709] transition-colors hover:bg-white cursor-pointer"
                        >
                          <Play className="h-3.5 w-3.5 fill-current" />
                          <span>Open Safari Web Player</span>
                        </button>
                        {!isDesktopShell && (
                          <button
                            type="button"
                            onClick={onTriggerInstallShortcut}
                            className="inline-flex items-center gap-1.5 rounded-xl border border-white/10 bg-[#18181C] px-3.5 py-2.5 text-xs font-medium text-[#D4D4D8] transition-colors hover:border-white/20 hover:text-white cursor-pointer"
                          >
                            <span>Show iPhone Steps</span>
                          </button>
                        )}
                      </>
                    ) : (
                      <span className="inline-flex items-center gap-2 rounded-xl border border-white/10 bg-[#18181C] px-4 py-2.5 text-xs font-medium text-[#8E8E98]">
                        Open this page in Safari on iPhone or iPad to stream
                      </span>
                    )
                  ) : (
                    <a
                      href={catalog.platforms.ios.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-2 rounded-xl bg-[#F5F5F7] px-4 py-2.5 text-xs font-semibold text-[#070709] transition-colors hover:bg-white"
                    >
                      <Download className="h-3.5 w-3.5" />
                      <span>Download Unsigned iOS IPA</span>
                    </a>
                  )}
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* What's New / Latest Release */}
        <section
          id="whats-new"
          className="border-t border-white/[0.08] bg-[#070709] py-14 sm:py-16"
        >
          <div className="mx-auto max-w-6xl px-5 sm:px-8">
            <div className="rounded-2xl border border-white/[0.09] bg-[#111114] p-6 sm:p-8">
              <div className="flex flex-col justify-between gap-4 border-b border-white/[0.06] pb-5 sm:flex-row sm:items-end">
                <div>
                  <div className="mb-2.5 flex flex-wrap items-center gap-2 text-xs">
                    <span className="inline-flex items-center gap-1.5 rounded-full border border-white/12 bg-[#18181D] px-2.5 py-0.5 font-medium tabular-nums text-[#F5F5F7]">
                      <Tag className="h-3 w-3 text-[#A1A1AA]" />
                      {catalog.tagName}
                    </span>
                    {formattedReleaseDate && (
                      <span className="inline-flex items-center gap-1.5 tabular-nums text-[#8E8E98]">
                        <Calendar className="h-3 w-3" />
                        {formattedReleaseDate}
                      </span>
                    )}
                    <span className="rounded-full border border-white/[0.08] bg-[#0B0B0E] px-2.5 py-0.5 text-[11px] text-[#A1A1AA]">
                      {usingLiveHighlights ? 'Live Release Notes' : 'Release Highlights'}
                    </span>
                  </div>
                  <h2 className="text-xl font-semibold tracking-tight text-[#F5F5F7] sm:text-2xl">
                    What&apos;s New / Latest Release
                  </h2>
                  <p className="mt-1.5 max-w-2xl text-xs leading-relaxed text-[#A1A1AA] sm:text-sm">
                    {usingLiveHighlights
                      ? `Latest changelog notes synced from GitHub for ${catalog.tagName}.`
                      : `Key updates shipped in FM Music ${catalog.tagName} across themes, lyrics, transitions, widgets, and backups.`}
                  </p>
                </div>

                <a
                  href={catalog.releasePageUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex shrink-0 items-center gap-1.5 self-start rounded-lg border border-white/10 bg-[#18181D] px-3.5 py-2 text-xs font-medium text-[#D4D4D8] transition-colors hover:border-white/20 hover:text-white sm:self-auto"
                >
                  <span>Full GitHub Release</span>
                  <ExternalLink className="h-3.5 w-3.5 text-[#8E8E98]" />
                </a>
              </div>

              <ul className="mt-5 grid grid-cols-1 gap-3 sm:grid-cols-2">
                {displayHighlights.map((item, idx) => (
                  <li
                    key={`${item.title || 'item'}-${idx}`}
                    className="flex items-start gap-2.5 rounded-xl border border-white/[0.06] bg-[#0B0B0E] px-3.5 py-3"
                  >
                    <Check className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[#A1A1AA]" />
                    <div className="min-w-0 text-xs leading-relaxed text-[#A1A1AA]">
                      {item.title ? (
                        <>
                          <span className="font-semibold text-[#F5F5F7]">
                            {renderInlineCodeText(item.title)}
                          </span>
                          <span className="text-[#71717A]"> — </span>
                          <span>{renderInlineCodeText(item.detail)}</span>
                        </>
                      ) : (
                        <span className="text-[#D4D4D8]">
                          {renderInlineCodeText(item.detail)}
                        </span>
                      )}
                    </div>
                  </li>
                ))}
              </ul>

              <div className="mt-5 flex flex-wrap items-center justify-between gap-3 border-t border-white/[0.06] pt-4">
                <div className="flex flex-wrap items-center gap-2.5">
                  <a
                    href={catalog.platforms.android.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-1.5 rounded-lg bg-[#F5F5F7] px-3.5 py-2 text-xs font-semibold text-[#070709] transition-colors hover:bg-white"
                  >
                    <Download className="h-3.5 w-3.5" />
                    <span>Android APK</span>
                  </a>
                  <a
                    href={catalog.platforms.windows.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-1.5 rounded-lg border border-white/12 bg-[#18181D] px-3.5 py-2 text-xs font-medium text-[#F5F5F7] transition-colors hover:border-white/25 hover:bg-[#1E1E24]"
                  >
                    <Download className="h-3.5 w-3.5 text-[#A1A1AA]" />
                    <span>Windows Setup (.exe)</span>
                  </a>
                </div>
                <span className="text-xs tabular-nums text-[#71717A]">
                  {catalog.tagName} · Direct from GitHub Releases
                </span>
              </div>
            </div>
          </div>
        </section>

        {/* Capabilities Grid */}
        <section id="features" className="border-t border-white/[0.08] py-16 sm:py-20">
          <div className="mx-auto max-w-6xl px-5 sm:px-8">
            <div className="max-w-2xl">
              <h2 className="text-2xl font-semibold tracking-tight text-[#F5F5F7] sm:text-3xl">
                Consistent features across mobile, desktop, and web
              </h2>
              <p className="mt-2 text-sm text-[#A1A1AA]">
                Everything you configure — equalizer curves, lyrics presentation, custom accents,
                and saved libraries — stays portable.
              </p>
            </div>

            <div className="mt-10 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {CAPABILITIES.map((item) => {
                const Icon = item.icon;
                return (
                  <div
                    key={item.title}
                    className="rounded-2xl border border-white/[0.08] bg-[#111114] p-5"
                  >
                    <div className="mb-3.5 flex h-9 w-9 items-center justify-center rounded-lg border border-white/10 bg-[#18181C]">
                      <Icon className="h-4 w-4 text-[#F5F5F7]" />
                    </div>
                    <h3 className="text-sm font-semibold text-[#F5F5F7]">{item.title}</h3>
                    <p className="mt-1.5 text-xs leading-relaxed text-[#8E8E98]">{item.detail}</p>
                  </div>
                );
              })}
            </div>
          </div>
        </section>
      </main>

      {/* Footer */}
      <footer className="border-t border-white/[0.08] bg-[#070709] py-8">
        <div className="mx-auto flex max-w-6xl flex-col items-start justify-between gap-4 px-5 text-xs text-[#8E8E98] sm:flex-row sm:items-center sm:px-8">
          <div className="flex items-center gap-2.5">
            <img
              src={publicAssetUrl('icon-192.png')}
              alt="FM Music"
              className="h-5 w-5 rounded border border-white/10"
            />
            <span className="font-medium text-[#D4D4D8]">FM Music</span>
            <span className="text-white/20">·</span>
            <span className="tabular-nums">{catalog.tagName}</span>
          </div>

          <div className="flex flex-wrap items-center gap-5">
            <a
              href={`https://github.com/${catalog.repo}`}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 transition-colors hover:text-[#F5F5F7]"
            >
              <span>GitHub Repository</span>
              <ExternalLink className="h-3 w-3" />
            </a>
            {canUseWebPlayer && (
              <button
                type="button"
                onClick={onEnterPlayer}
                className="inline-flex items-center gap-1 font-medium text-[#F5F5F7] transition-colors hover:text-white cursor-pointer"
              >
                <span>Launch Web Player</span>
                <ArrowRight className="h-3 w-3" />
              </button>
            )}
          </div>
        </div>
      </footer>
    </div>
  );
};
