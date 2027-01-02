import React, { useEffect, useState } from 'react';
import { ExternalLink } from 'lucide-react';
import { apiUrl } from '../services/apiBase';

interface SponsorBannerPayload {
  enabled: boolean;
  title?: string;
  subtitle?: string;
  imageUrl?: string;
  ctaLabel?: string;
  targetUrl?: string;
}

function isSafeHttpsUrl(raw?: string): raw is string {
  if (!raw || typeof raw !== 'string') return false;
  const trimmed = raw.trim();
  if (!trimmed.startsWith('https://')) return false;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

function resolveSponsorEndpoint(): string {
  const custom =
    typeof import.meta !== 'undefined' && (import.meta as any).env?.VITE_SPONSOR_BANNER_URL
      ? String((import.meta as any).env.VITE_SPONSOR_BANNER_URL).trim()
      : '';
  if (custom) return custom;
  return apiUrl('/api/sponsor-banner');
}

export const DirectSponsorBanner: React.FC = () => {
  const [banner, setBanner] = useState<SponsorBannerPayload | null>(null);
  const [imageFailed, setImageFailed] = useState(false);

  useEffect(() => {
    const endpoint = resolveSponsorEndpoint();
    if (!endpoint) return;

    const controller = new AbortController();
    let cancelled = false;

    fetch(endpoint, { signal: controller.signal })
      .then((res) => {
        if (!res.ok) return null;
        return res.json();
      })
      .then((data: unknown) => {
        if (cancelled || !data || typeof data !== 'object') return;
        const payload = data as SponsorBannerPayload;
        if (!payload.enabled || !isSafeHttpsUrl(payload.targetUrl)) {
          setBanner(null);
          return;
        }
        const title = typeof payload.title === 'string' ? payload.title.trim() : '';
        const subtitle = typeof payload.subtitle === 'string' ? payload.subtitle.trim() : '';
        if (!title && !subtitle) {
          setBanner(null);
          return;
        }
        setImageFailed(false);
        setBanner({
          enabled: true,
          title,
          subtitle,
          imageUrl: isSafeHttpsUrl(payload.imageUrl) ? payload.imageUrl.trim() : undefined,
          ctaLabel:
            typeof payload.ctaLabel === 'string' && payload.ctaLabel.trim()
              ? payload.ctaLabel.trim()
              : 'Learn more',
          targetUrl: payload.targetUrl.trim(),
        });
      })
      .catch(() => {
        // Silent fail — never spam console or render empty space
        if (!cancelled) setBanner(null);
      });

    return () => {
      cancelled = true;
      controller.abort();
    };
  }, []);

  if (!banner || !banner.enabled || !isSafeHttpsUrl(banner.targetUrl)) {
    return null;
  }

  return (
    <a
      href={banner.targetUrl}
      target="_blank"
      rel="noopener noreferrer"
      className="group flex items-center gap-3 rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] hover:bg-[var(--fm-surface-hover)] px-3.5 py-2.5 transition-colors no-underline"
    >
      {banner.imageUrl && !imageFailed && (
        <img
          src={banner.imageUrl}
          alt={banner.title || 'Sponsored'}
          loading="lazy"
          decoding="async"
          referrerPolicy="no-referrer"
          onError={() => setImageFailed(true)}
          className="w-10 h-10 rounded-xl object-cover shrink-0 bg-[var(--fm-bg-elevated)]"
        />
      )}

      <div className="flex-1 min-w-0">
        <div className="flex items-center gap-2 min-w-0">
          <span className="shrink-0 px-1.5 py-0.5 rounded-md bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-[10px] font-semibold uppercase tracking-wide text-[var(--fm-text-muted)]">
            Sponsored
          </span>
          {banner.title && (
            <span className="text-xs font-semibold text-[var(--fm-text)] truncate">
              {banner.title}
            </span>
          )}
        </div>
        {banner.subtitle && (
          <p className="text-[11px] text-[var(--fm-text-muted)] truncate mt-0.5">
            {banner.subtitle}
          </p>
        )}
      </div>

      <span className="shrink-0 inline-flex items-center gap-1 h-7 px-3 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-[11px] font-semibold transition-opacity group-hover:opacity-90">
        <span>{banner.ctaLabel || 'Learn more'}</span>
        <ExternalLink className="w-3 h-3" aria-hidden="true" />
      </span>
    </a>
  );
};
