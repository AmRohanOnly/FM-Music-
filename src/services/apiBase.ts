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
