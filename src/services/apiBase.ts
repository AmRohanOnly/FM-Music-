const rawApiBase =
  typeof import.meta !== 'undefined' && (import.meta as any).env?.VITE_API_BASE
    ? String((import.meta as any).env.VITE_API_BASE).trim().replace(/\/+$/, '')
    : '';

const rawBaseUrl =
  typeof import.meta !== 'undefined' && (import.meta as any).env?.BASE_URL
    ? String((import.meta as any).env.BASE_URL)
    : '/';

export function getApiBase(): string {
  return rawApiBase;
}

export function apiUrl(path: string): string {
  if (!path) return path;
  if (/^https?:\/\//i.test(path)) return path;
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;
  return rawApiBase ? `${rawApiBase}${normalizedPath}` : normalizedPath;
}

export function isApiOriginUrl(rawUrl: string): boolean {
  if (!rawUrl || !rawApiBase) return false;
  try {
    const parsedTarget = new URL(rawUrl);
    const parsedApi = new URL(rawApiBase);
    return parsedTarget.origin === parsedApi.origin;
  } catch {
    return false;
  }
}

export function getBasePathPrefix(): string {
  if (!rawBaseUrl || rawBaseUrl === '/') return '';
  return `/${rawBaseUrl.replace(/^\/+|\/+$/g, '')}`;
}

export function publicAssetUrl(relativePath: string): string {
  const cleanRel = relativePath.replace(/^\/+/, '');
  const prefix = getBasePathPrefix();
  return prefix ? `${prefix}/${cleanRel}` : `/${cleanRel}`;
}

export type VisitorPlatform = 'android' | 'windows' | 'mac' | 'ios' | 'unknown';

export function detectVisitorPlatform(): VisitorPlatform {
  if (typeof navigator === 'undefined') return 'unknown';
  const ua = navigator.userAgent || '';
  const platform = (navigator.platform || '').toLowerCase();
  const maxTouchPoints = navigator.maxTouchPoints || 0;

  if (/android/i.test(ua)) return 'android';
  if (/iphone|ipad|ipod/i.test(ua) || (platform.includes('mac') && maxTouchPoints > 1)) {
    return 'ios';
  }
  if (/mac/i.test(ua) || platform.includes('mac')) return 'mac';
  if (/win/i.test(ua) || platform.includes('win')) return 'windows';
  return 'unknown';
}

export function isNativeAppShell(): boolean {
  if (typeof window === 'undefined') return false;
  return (
    Boolean((window as any)?.fmDesktop?.isElectron) ||
    Boolean((window as any)?.Capacitor?.isNativePlatform?.()) ||
    window.location.protocol.startsWith('file')
  );
}

/**
 * Browser Web Player access is enabled exclusively for macOS and iPhone/iPad
 * (plus native Electron / Capacitor desktop & mobile shells).
 */
export function isWebPlayerAllowedForDevice(): boolean {
  if (isNativeAppShell()) return true;
  const plat = detectVisitorPlatform();
  return plat === 'mac' || plat === 'ios';
}
